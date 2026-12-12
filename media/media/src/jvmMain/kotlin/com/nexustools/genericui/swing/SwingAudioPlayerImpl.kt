package com.nexustools.genericui.swing

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.enums.media.AudioCodec
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.swing.SwingMediaExtensionProvider
import com.nexustools.genericui.ext.media.vlc.VlcConfiguration
import com.nexustools.genericui.ext.media.vlc.VlcPlatformCapabilities
import com.nexustools.genericui.nativeimpl.media.AudioPlayerNativeImpl
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceResolver
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.io.KNodeReadable
import com.sun.jna.Pointer
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.base.callback.AudioCallbackAdapter
import uk.co.caprica.vlcj.player.component.AudioPlayerComponent
import uk.co.caprica.vlcj.player.component.MediaPlayerSpecs
import java.lang.ref.Cleaner
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Java Swing [AudioPlayerNativeImpl] backed by `libvlcj` ([AudioPlayerComponent]).
 */
class SwingAudioPlayerImpl : AudioPlayerNativeImpl {

    private class NativeVlcResources : Runnable {
        @Volatile var vlcjFactory: MediaPlayerFactory? = null
        @Volatile var vlcjAudioComponent: AudioPlayerComponent? = null
        @Volatile var analyzerTapComponent: AudioPlayerComponent? = null
        @Volatile var eventListener: MediaPlayerEventAdapter? = null
        @Volatile var analyzerAudioCallback: AudioCallbackAdapter? = null
        @Volatile var activeCallbackMedia: KNodeReadableVlcCallbackMedia? = null
        private val released = AtomicBoolean(false)

        override fun run() {
            if (!released.compareAndSet(false, true)) return
            val comp = vlcjAudioComponent
            val mp = try { comp?.mediaPlayer() } catch (_: Throwable) { null }
            eventListener?.let { listener ->
                try { mp?.events()?.removeMediaPlayerEventListener(listener) } catch (_: Throwable) {}
            }
            eventListener = null
            val tap = analyzerTapComponent
            analyzerTapComponent = null
            analyzerAudioCallback = null
            try { tap?.mediaPlayer()?.controls()?.stop() } catch (_: Throwable) {}
            try { tap?.release() } catch (_: Throwable) {}
            val cbMedia = activeCallbackMedia
            cbMedia?.signalAbort()
            try { mp?.controls()?.stop() } catch (_: Throwable) {}
            activeCallbackMedia = null
            cbMedia?.closeStream()
            vlcjAudioComponent = null
            try { comp?.release() } catch (_: Throwable) {}
            val factory = vlcjFactory
            vlcjFactory = null
            try { factory?.release() } catch (_: Throwable) {}
        }
    }

    private companion object {
        val cleaner: Cleaner = Cleaner.create()
    }

    private val selfRef = WeakReference(this)
    private val nativeResources = NativeVlcResources()
    private val cleanable: Cleaner.Cleanable = cleaner.register(this, nativeResources)
    private val initialConfig: VlcConfiguration = MediaExtension.vlcConfiguration
    @Volatile
    private var vlcjInitialized: Boolean = false

    private val vlcjPlayer: MediaPlayer?
        get() = nativeResources.vlcjAudioComponent?.mediaPlayer()

    private var currentSourceUrl: String = ""
    private var isSingleUseReadableStream: Boolean = false
    private var sourceGeneration: Long = 0L
    private var currentSecFallback: Double = 0.0
    private var useFallbackForCurrentSource: Boolean = false
    private var playingFallback: Boolean = false
    private var volumeVal: Float = 1.0f
    private var keepScreenOnState: Boolean = true
    private var preloadModeState: MediaPreloadMode = MediaPreloadMode.AUTO
    private var adaptivePreloadBufferingEnabledState: Boolean = true
    @Volatile
    private var nativePlayerDisposed: Boolean = false
    override val isDisposed: Boolean
        get() = nativePlayerDisposed
    private var lastAppliedAudioOutputModule: String = ""
    private var lastAppliedAudioDeviceId: String = ""
    private var attachedAnalyzer: AudioAnalyzer? = null
    private var timeUpdateListener: ((Double) -> Unit)? = null
    private var durationChangedListener: ((Double) -> Unit)? = null
    private var bufferedRangesChangedListener: ((List<Pair<Double, Double>>) -> Unit)? = null
    private var endedListener: (() -> Unit)? = null
    private var errorListener: ((String) -> Unit)? = null
    private var playingStateChangedListener: ((Boolean) -> Unit)? = null
    private var mediaReadyListener: (() -> Unit)? = null
    private var mediaReady: Boolean = false

    internal fun applyVlcConfiguration(config: VlcConfiguration) {
        if (nativePlayerDisposed) return
        val player = vlcjPlayer ?: return
        val (nextModule, nextDeviceId) = SwingMediaExtensionProvider.applyAudioConfiguration(
            mediaPlayer = player,
            config = config,
            previousModule = lastAppliedAudioOutputModule,
            previousDeviceId = lastAppliedAudioDeviceId
        )
        lastAppliedAudioOutputModule = nextModule
        lastAppliedAudioDeviceId = nextDeviceId
    }

    private val mediaPlayerEventListener: MediaPlayerEventAdapter = object : MediaPlayerEventAdapter() {
        override fun playing(mediaPlayer: MediaPlayer) { handleVlcjPlaying() }
        override fun paused(mediaPlayer: MediaPlayer) { handleVlcjPaused() }
        override fun stopped(mediaPlayer: MediaPlayer) { handleVlcjStopped() }
        override fun mediaPlayerReady(mediaPlayer: MediaPlayer) { handleVlcjMediaPlayerReady() }
        override fun lengthChanged(mediaPlayer: MediaPlayer, newLength: Long) { handleVlcjLengthChanged(newLength) }
        override fun timeChanged(mediaPlayer: MediaPlayer, newTime: Long) { handleVlcjTimeChanged(newTime) }
        override fun finished(mediaPlayer: MediaPlayer) { handleVlcjFinished() }
        override fun error(mediaPlayer: MediaPlayer) { handleVlcjError() }
    }

    internal fun handleVlcjPlaying() {
        playingFallback = true
        playingStateChangedListener?.invoke(true)
    }

    internal fun handleVlcjPaused() {
        playingFallback = false
        playingStateChangedListener?.invoke(false)
    }

    internal fun handleVlcjStopped() {
        playingFallback = false
        playingStateChangedListener?.invoke(false)
    }

    internal fun handleVlcjMediaPlayerReady() {
        if (!mediaReady) {
            mediaReady = true
            mediaReadyListener?.invoke()
        }
    }

    internal fun handleVlcjLengthChanged(newLength: Long) {
        if (newLength > 0L) {
            durationChangedListener?.invoke(newLength / 1000.0)
        }
    }

    internal fun handleVlcjTimeChanged(newTime: Long) {
        val sec = newTime / 1000.0
        currentSecFallback = sec
        timeUpdateListener?.invoke(sec)
    }

    internal fun handleVlcjFinished() {
        playingFallback = false
        playingStateChangedListener?.invoke(false)
        endedListener?.invoke()
    }

    internal fun handleVlcjError() {
        playingFallback = false
        playingStateChangedListener?.invoke(false)
        errorListener?.invoke("vlcj audio playback error")
    }

    internal fun handleAnalyzerPcmBytesForTests(bytes: ByteArray, sampleCount: Int) {
        val analyzer = attachedAnalyzer ?: return
        val byteCount = (sampleCount * 4).coerceIn(0, 65536).coerceAtMost(bytes.size)
        if (byteCount > 0) {
            analyzer.pushPcmS16Le(
                bytes = bytes,
                byteCount = byteCount,
                channels = 2,
                volumeScale = volumeVal
            )
        }
    }

    init {
        SwingMediaExtensionProvider.registerAudioPlayer(this)
    }

    private fun ensureVlcjInitialized() {
        if (nativePlayerDisposed || vlcjInitialized) return
        vlcjInitialized = true
        val activeConfig = MediaExtension.vlcConfiguration
        val factory = SwingMediaExtensionProvider.createMediaPlayerFactorySafely(
            VlcPlatformCapabilities.mergeLibVlcArgs(
                baseArgs = listOf("--quiet", "--intf=dummy", "--no-video"),
                config = activeConfig,
                includeVideoOptions = false,
                allowWindowVoutFlag = false
            )
        )
        val comp = factory?.let { f ->
            try {
                MediaPlayerSpecs.audioPlayerSpec()
                    .withFactory(f)
                    .audioPlayer()
            } catch (_: Throwable) {
                null
            }
        }
        nativeResources.vlcjFactory = factory
        nativeResources.vlcjAudioComponent = comp
        if (comp != null) {
            applyVlcConfiguration(activeConfig)
            nativeResources.eventListener = mediaPlayerEventListener
            comp.mediaPlayer()?.events()?.addMediaPlayerEventListener(mediaPlayerEventListener)
        }
    }

    private fun ensureAnalyzerTapPlayer(): MediaPlayer? {
        if (attachedAnalyzer == null || isSingleUseReadableStream || useFallbackForCurrentSource || nativePlayerDisposed) return null
        val existing = nativeResources.analyzerTapComponent?.mediaPlayer()
        if (existing != null) return existing
        val comp = try { AudioPlayerComponent() } catch (_: Throwable) { null } ?: return null
        val mp = comp.mediaPlayer()
        val callback = nativeResources.analyzerAudioCallback ?: object : AudioCallbackAdapter() {
            override fun play(mediaPlayer: MediaPlayer, samples: Pointer, sampleCount: Int, pts: Long) {
                val self = selfRef.get() ?: return
                val analyzer = self.attachedAnalyzer ?: return
                val byteCount = (sampleCount * 4).coerceIn(0, 65536)
                if (byteCount > 0) {
                    val bytes = samples.getByteArray(0L, byteCount)
                    self.handleAnalyzerPcmBytesForTests(bytes, sampleCount)
                }
            }
        }.also { nativeResources.analyzerAudioCallback = it }
        try {
            mp.audio().callback("S16N", 44100, 2, callback)
        } catch (_: Throwable) {
        }
        nativeResources.analyzerTapComponent = comp
        return mp
    }

    private fun syncAnalyzerTapMedia(url: String, seekOffsetSeconds: Double) {
        if (attachedAnalyzer == null || isSingleUseReadableStream || url.isBlank() || useFallbackForCurrentSource) return
        val tapPlayer = ensureAnalyzerTapPlayer() ?: return
        val options = if (seekOffsetSeconds > 0.0) {
            arrayOf(":no-video", ":start-time=$seekOffsetSeconds")
        } else {
            arrayOf(":no-video")
        }
        try { tapPlayer.media().prepare(url, *options) } catch (_: Throwable) {}
    }

    private fun releasePinnedCallbackMediaAfterStop() {
        val prev = nativeResources.activeCallbackMedia ?: return
        prev.signalAbort()
        try { vlcjPlayer?.controls()?.stop() } catch (_: Throwable) {}
        nativeResources.activeCallbackMedia = null
        prev.closeStream()
    }

    override fun setSource(url: String, options: MediaSourceOptions) {
        sourceGeneration += 1L
        isSingleUseReadableStream = false
        releasePinnedCallbackMediaAfterStop()
        val resolved = MediaExtension.resolveMediaSource(url, options)
        val effectiveUrl = resolved.resolvedUrl.orEmpty()
        val effectiveOptions = resolved.options
        val effectiveSeek = effectiveOptions.seekOffsetSeconds.coerceAtLeast(0.0)
        currentSourceUrl = effectiveUrl
        currentSecFallback = effectiveSeek
        playingFallback = false
        mediaReady = false
        val isSyntheticOrData = effectiveUrl.isNotBlank() && (
            effectiveUrl.startsWith("data:", ignoreCase = true) ||
                effectiveUrl.startsWith("synth:", ignoreCase = true)
            )
        if (!isSyntheticOrData && effectiveUrl.isNotBlank()) {
            ensureVlcjInitialized()
        }
        useFallbackForCurrentSource = effectiveUrl.isNotBlank() && (isSyntheticOrData || vlcjPlayer == null)
        effectiveOptions.durationOverrideSeconds?.let { dur ->
            durationChangedListener?.invoke(dur)
        }
        if (useFallbackForCurrentSource) {
            try { vlcjPlayer?.controls()?.stop() } catch (_: Throwable) {}
            try { nativeResources.analyzerTapComponent?.mediaPlayer()?.controls()?.stop() } catch (_: Throwable) {}
            mediaReady = true
            mediaReadyListener?.invoke()
            return
        }
        val config = MediaExtension.vlcConfiguration
        val vlcSeek = if (effectiveOptions.timelineOriginIsSeekOffset) 0.0 else effectiveSeek
        val vlcOptions = VlcPlatformCapabilities.buildMediaOptions(
            config = config,
            seekOffsetSeconds = vlcSeek,
            includeVideoOptions = false,
            allowWindowVoutOption = false
        ).toTypedArray()
        applyVlcConfiguration(config)
        if (effectiveUrl.isNotBlank()) {
            vlcjPlayer?.media()?.prepare(effectiveUrl, *vlcOptions)
            if (attachedAnalyzer != null) {
                syncAnalyzerTapMedia(effectiveUrl, vlcSeek)
            }
        }
        if (url.isNotBlank()) {
            mediaReady = true
            mediaReadyListener?.invoke()
        }
    }

    override fun setSourceResource(resId: ResourceID, options: MediaSourceOptions) {
        val resolvedUrl = ResourceResolver.getUrl(resId)
        if (resolvedUrl.startsWith("file://", ignoreCase = true)) {
            setSource(resolvedUrl, options)
            return
        }
        val gen = ++sourceGeneration
        GenericUiThreading.runOnLogicAsync {
            if (nativePlayerDisposed || gen != sourceGeneration) return@runOnLogicAsync
            val readable = if (resId.type.isReadable) ResourceResolver.openReadable(resId) else null
            if (readable != null) {
                if (nativePlayerDisposed || gen != sourceGeneration) {
                    try { readable.close() } catch (_: Throwable) {}
                    return@runOnLogicAsync
                }
                setSourceReadable(readable, mimeType = null, contentLength = null, options = options)
            } else if (resolvedUrl.isNotBlank()) {
                setSource(resolvedUrl, options)
            } else {
                errorListener?.invoke("Resource audio unavailable: ${resId.canonicalRelativePath}")
            }
        }
    }

    override fun setSourceReadable(
        readable: KNodeReadable,
        mimeType: String?,
        contentLength: Long?,
        options: MediaSourceOptions
    ) {
        sourceGeneration += 1L
        isSingleUseReadableStream = true
        playingFallback = false
        mediaReady = false
        releasePinnedCallbackMediaAfterStop()
        try { nativeResources.analyzerTapComponent?.mediaPlayer()?.controls()?.stop() } catch (_: Throwable) {}

        val effectiveSeek = options.seekOffsetSeconds.coerceAtLeast(0.0)
        currentSourceUrl = ""
        currentSecFallback = effectiveSeek
        options.durationOverrideSeconds?.let { dur ->
            durationChangedListener?.invoke(dur)
        }

        ensureVlcjInitialized()
        useFallbackForCurrentSource = (vlcjPlayer == null)
        if (useFallbackForCurrentSource) {
            try { readable.close() } catch (_: Throwable) {}
            mediaReady = true
            mediaReadyListener?.invoke()
            return
        }

        val config = MediaExtension.vlcConfiguration
        val vlcSeek = if (options.timelineOriginIsSeekOffset) 0.0 else effectiveSeek
        val vlcOptions = VlcPlatformCapabilities.buildMediaOptions(
            config = config,
            seekOffsetSeconds = vlcSeek,
            includeVideoOptions = false,
            allowWindowVoutOption = false
        ).toTypedArray()
        applyVlcConfiguration(config)

        val callbackMedia = KNodeReadableVlcCallbackMedia(
            readable = readable,
            contentLength = contentLength
        )
        nativeResources.activeCallbackMedia = callbackMedia
        val prepared = vlcjPlayer?.media()?.prepare(callbackMedia, *vlcOptions) ?: false
        if (!prepared) {
            releasePinnedCallbackMediaAfterStop()
            errorListener?.invoke("vlcj audio failed to prepare KNodeReadable stream")
            return
        }
        mediaReady = true
        mediaReadyListener?.invoke()
    }

    override fun play() {
        playingFallback = true
        if (!useFallbackForCurrentSource) {
            vlcjPlayer?.controls()?.play()
            if (attachedAnalyzer != null && !isSingleUseReadableStream && currentSourceUrl.isNotBlank()) {
                ensureAnalyzerTapPlayer()?.controls()?.play()
            }
        }
        playingStateChangedListener?.invoke(true)
    }

    override fun pause() {
        playingFallback = false
        if (!useFallbackForCurrentSource) {
            vlcjPlayer?.controls()?.setPause(true)
            nativeResources.analyzerTapComponent?.mediaPlayer()?.controls()?.setPause(true)
        }
        playingStateChangedListener?.invoke(false)
    }

    override fun stop() {
        playingFallback = false
        currentSecFallback = 0.0
        if (!useFallbackForCurrentSource) {
            vlcjPlayer?.controls()?.stop()
            nativeResources.analyzerTapComponent?.mediaPlayer()?.controls()?.stop()
        }
        playingStateChangedListener?.invoke(false)
    }

    override fun seekTo(seconds: Double) {
        val clamped = seconds.coerceAtLeast(0.0)
        currentSecFallback = clamped
        if (!useFallbackForCurrentSource) {
            val targetMs = (clamped * 1000.0).toLong()
            vlcjPlayer?.controls()?.setTime(targetMs)
            nativeResources.analyzerTapComponent?.mediaPlayer()?.controls()?.setTime(targetMs)
        }
        timeUpdateListener?.invoke(clamped)
    }

    override fun getCurrentTimeSeconds(): Double {
        if (useFallbackForCurrentSource) {
            return currentSecFallback
        }
        val t = vlcjPlayer?.status()?.time() ?: -1L
        return if (t >= 0L) t / 1000.0 else currentSecFallback
    }

    override fun getDurationSeconds(): Double {
        if (useFallbackForCurrentSource) {
            return 0.0
        }
        val len = vlcjPlayer?.status()?.length() ?: -1L
        return if (len > 0L) len / 1000.0 else 0.0
    }

    override fun isPlaying(): Boolean =
        !nativePlayerDisposed && (playingFallback || (!useFallbackForCurrentSource && vlcjPlayer?.status()?.isPlaying == true))

    override fun setVolume(volume: Float) {
        volumeVal = volume.coerceIn(0f, 2f)
        if (!useFallbackForCurrentSource) {
            vlcjPlayer?.audio()?.setVolume((volumeVal * 100f).toInt())
        }
    }

    override fun getVolume(): Float = volumeVal

    override fun attachAudioAnalyzer(analyzer: AudioAnalyzer?) {
        attachedAnalyzer = analyzer
        if (useFallbackForCurrentSource) {
            return
        }
        if (analyzer != null && !isSingleUseReadableStream && currentSourceUrl.isNotBlank()) {
            val offset = getCurrentTimeSeconds().coerceAtLeast(0.0)
            syncAnalyzerTapMedia(currentSourceUrl, offset)
            if (isPlaying()) {
                ensureAnalyzerTapPlayer()?.controls()?.play()
            }
        } else if (analyzer == null) {
            nativeResources.analyzerTapComponent?.mediaPlayer()?.controls()?.stop()
        }
    }

    override fun setOnTimeUpdate(listener: ((Double) -> Unit)?) { timeUpdateListener = listener }
    override fun setOnDurationChanged(listener: ((Double) -> Unit)?) { durationChangedListener = listener }
    override fun setOnBufferedRangesChanged(listener: ((List<Pair<Double, Double>>) -> Unit)?) {
        bufferedRangesChangedListener = listener
    }
    override fun setOnEnded(listener: ((() -> Unit))?) { endedListener = listener }
    override fun setOnError(listener: ((String) -> Unit)?) { errorListener = listener }
    override fun setOnPlayingStateChanged(listener: ((Boolean) -> Unit)?) { playingStateChangedListener = listener }
    override fun setKeepScreenOn(keepScreenOn: Boolean) {
        keepScreenOnState = keepScreenOn
    }
    override fun isKeepScreenOn(): Boolean = keepScreenOnState
    override fun setPreloadMode(mode: MediaPreloadMode) { preloadModeState = mode }
    override fun getPreloadMode(): MediaPreloadMode = preloadModeState
    override fun setAdaptivePreloadBufferingEnabled(enabled: Boolean) { adaptivePreloadBufferingEnabledState = enabled }
    override fun isAdaptivePreloadBufferingEnabled(): Boolean = adaptivePreloadBufferingEnabledState
    override fun setOnMediaReady(listener: (() -> Unit)?) {
        mediaReadyListener = listener
        if (mediaReady) listener?.invoke()
    }
    override fun isMediaReady(): Boolean = mediaReady

    override fun dispose() {
        nativePlayerDisposed = true
        SwingMediaExtensionProvider.unregisterAudioPlayer(this)
        playingFallback = false
        cleanable.clean()
    }
}
