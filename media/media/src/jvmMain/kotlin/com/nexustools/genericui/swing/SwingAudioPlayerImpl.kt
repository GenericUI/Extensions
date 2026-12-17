package com.nexustools.genericui.swing

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.swing.SwingMediaExtensionProvider
import com.nexustools.genericui.ext.media.vlc.VlcConfiguration
import com.nexustools.genericui.ext.media.vlc.VlcPlatformCapabilities
import com.nexustools.genericui.nativeimpl.media.AudioPlayerNativeImpl
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceResolver
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.io.KNodeReadable
import com.nexustools.knode.modules.stream.KNodeStream
import com.sun.jna.Pointer
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.base.callback.AudioCallbackAdapter
import uk.co.caprica.vlcj.player.component.AudioPlayerComponent
import uk.co.caprica.vlcj.player.component.MediaPlayerSpecs
import java.lang.ref.Cleaner
import java.lang.ref.WeakReference
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.Volatile

private val catchLogger = NullLogger("genericui:media")

/**
 * Java Swing [AudioPlayerNativeImpl] backed by `libvlcj` ([AudioPlayerComponent]) using serial
 * off-EDT command execution and event-driven `MediaPlayerEventAdapter` state updates.
 */
internal class SwingAudioPlayerImpl : AudioPlayerNativeImpl {

    private class NativeVlcResources : Runnable {
        @Volatile var vlcjFactory: MediaPlayerFactory? = null
        @Volatile var vlcjAudioComponent: AudioPlayerComponent? = null
        @Volatile var analyzerTapComponent: AudioPlayerComponent? = null
        @Volatile var eventListener: MediaPlayerEventAdapter? = null
        @Volatile var analyzerAudioCallback: AudioCallbackAdapter? = null
        @Volatile var activeCallbackMedia: SwingManagedCallbackMedia? = null
        @Volatile var pendingCallbackMedia: SwingManagedCallbackMedia? = null
        private val released = AtomicBoolean(false)

        override fun run() {
            if (!released.compareAndSet(false, true)) return
            val pendingCb = pendingCallbackMedia
            pendingCallbackMedia = null
            pendingCb?.signalAbort()
            pendingCb?.closeStream()

            val comp = vlcjAudioComponent
            val mp = try { comp?.mediaPlayer() } catch (caughtEx1: Throwable) { if (caughtEx1 is CancellationException) throw caughtEx1; if (caughtEx1 is Error) throw caughtEx1; catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}"); null }
            eventListener?.let { listener ->
                try { mp?.events()?.removeMediaPlayerEventListener(listener) } catch (caughtEx2: Throwable) { if (caughtEx2 is CancellationException) throw caughtEx2; if (caughtEx2 is Error) throw caughtEx2; catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}") }
            }
            eventListener = null
            val tap = analyzerTapComponent
            analyzerTapComponent = null
            analyzerAudioCallback = null
            try { tap?.mediaPlayer()?.controls()?.stop() } catch (caughtEx3: Throwable) { if (caughtEx3 is CancellationException) throw caughtEx3; if (caughtEx3 is Error) throw caughtEx3; catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}") }
            try { tap?.release() } catch (caughtEx4: Throwable) { if (caughtEx4 is CancellationException) throw caughtEx4; if (caughtEx4 is Error) throw caughtEx4; catchLogger.debug("Recovered exception: ${caughtEx4.message ?: caughtEx4}") }
            val cbMedia = activeCallbackMedia
            cbMedia?.signalAbort()
            try { mp?.controls()?.stop() } catch (caughtEx5: Throwable) { if (caughtEx5 is CancellationException) throw caughtEx5; if (caughtEx5 is Error) throw caughtEx5; catchLogger.debug("Recovered exception: ${caughtEx5.message ?: caughtEx5}") }
            activeCallbackMedia = null
            cbMedia?.closeStream()
            vlcjAudioComponent = null
            try { comp?.release() } catch (caughtEx6: Throwable) { if (caughtEx6 is CancellationException) throw caughtEx6; if (caughtEx6 is Error) throw caughtEx6; catchLogger.debug("Recovered exception: ${caughtEx6.message ?: caughtEx6}") }
            val factory = vlcjFactory
            vlcjFactory = null
            try { factory?.release() } catch (caughtEx7: Throwable) { if (caughtEx7 is CancellationException) throw caughtEx7; if (caughtEx7 is Error) throw caughtEx7; catchLogger.debug("Recovered exception: ${caughtEx7.message ?: caughtEx7}") }
        }
    }

    private companion object {
        val cleaner: Cleaner = Cleaner.create()
    }

    private val commandExecutor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "VlcjAudioPlayer").apply { isDaemon = true }
    }
    private val sessionGeneration = AtomicLong(0L)
    @Volatile private var workerArmedGeneration: Long = 0L
    private val resourceResolveGeneration = AtomicLong(0L)
    private val disposedFlag = AtomicBoolean(false)

    internal fun armedGenerationForTest(): Long = workerArmedGeneration
    internal fun sessionGenerationForTest(): Long = sessionGeneration.get()
    internal fun eventAdapterForTest(): MediaPlayerEventAdapter = mediaPlayerEventListener
    internal fun mediaPlayerForTest(): MediaPlayer? = nativeResources.vlcjAudioComponent?.mediaPlayer()
    internal fun flushCommandQueueForTest() {
        val latch = java.util.concurrent.CountDownLatch(1)
        commandExecutor.execute { latch.countDown() }
        latch.await(3L, TimeUnit.SECONDS)
    }
    internal fun blockWorkerForTest(gate: java.util.concurrent.CountDownLatch): java.util.concurrent.CountDownLatch {
        val entered = java.util.concurrent.CountDownLatch(1)
        commandExecutor.execute {
            entered.countDown()
            gate.await(5L, TimeUnit.SECONDS)
        }
        return entered
    }
    override val isDisposed: Boolean
        get() = disposedFlag.get()

    private val selfRef = WeakReference(this)
    private val nativeResources = NativeVlcResources()
    private val cleanable: Cleaner.Cleanable = cleaner.register(this, nativeResources)
    private var analyzerLoadedUrl: String? = null

    @Volatile private var currentSourceUrl: String = ""
    @Volatile private var isSingleUseReadableStream: Boolean = false
    @Volatile private var currentSecState: Double = 0.0
    @Volatile private var durationSecState: Double = 0.0
    @Volatile private var durationSecOverride: Double? = null
    @Volatile private var playingIntent: Boolean = false
    @Volatile private var volumeVal: Float = 1.0f
    @Volatile private var keepScreenOnState: Boolean = true
    @Volatile private var preloadModeState: MediaPreloadMode = MediaPreloadMode.AUTO
    @Volatile private var adaptivePreloadBufferingEnabledState: Boolean = true
    private var lastAppliedAudioOutputModule: String = ""
    private var lastAppliedAudioDeviceId: String = ""
    @Volatile private var attachedAnalyzer: AudioAnalyzer? = null

    @Volatile private var timeUpdateListener: ((Double) -> Unit)? = null
    @Volatile private var durationChangedListener: ((Double) -> Unit)? = null
    @Volatile private var bufferedRangesChangedListener: ((List<Pair<Double, Double>>) -> Unit)? = null
    @Volatile private var endedListener: (() -> Unit)? = null
    @Volatile private var errorListener: ((String) -> Unit)? = null
    @Volatile private var playingStateChangedListener: ((Boolean) -> Unit)? = null
    @Volatile private var mediaReadyListener: (() -> Unit)? = null
    @Volatile private var mediaReady: Boolean = false

    init {
        SwingMediaExtensionProvider.registerAudioPlayer(this)
    }

    private fun enqueueCommand(expectedGen: Long = sessionGeneration.get(), block: () -> Unit) {
        if (disposedFlag.get()) return
        commandExecutor.execute {
            if (disposedFlag.get() || expectedGen != sessionGeneration.get()) return@execute
            block()
        }
    }

    private fun dispatchLogic(
        expectedGen: Long = sessionGeneration.get(),
        block: () -> Unit
    ) {
        if (disposedFlag.get() || expectedGen != sessionGeneration.get()) return
        GenericUiThreading.runOnLogic {
            if (!disposedFlag.get() && expectedGen == sessionGeneration.get()) {
                block()
            }
        }
    }

    private inline fun enqueueArmedEvent(crossinline block: (armedGen: Long) -> Unit) {
        if (disposedFlag.get()) return
        val armedGen = workerArmedGeneration
        if (armedGen == 0L || armedGen != sessionGeneration.get()) return
        enqueueCommand(armedGen) {
            if (armedGen != workerArmedGeneration) return@enqueueCommand
            block(armedGen)
        }
    }

    private val mediaPlayerEventListener: MediaPlayerEventAdapter = object : MediaPlayerEventAdapter() {
        override fun playing(mediaPlayer: MediaPlayer) {
            enqueueArmedEvent { gen -> dispatchLogic(gen) { handleVlcjPlaying() } }
        }

        override fun paused(mediaPlayer: MediaPlayer) {
            enqueueArmedEvent { gen -> dispatchLogic(gen) { handleVlcjPaused() } }
        }

        override fun stopped(mediaPlayer: MediaPlayer) {
            enqueueArmedEvent { gen -> dispatchLogic(gen) { handleVlcjStopped() } }
        }

        override fun mediaPlayerReady(mediaPlayer: MediaPlayer) {
            enqueueArmedEvent { gen -> dispatchLogic(gen) { handleVlcjMediaPlayerReady() } }
        }

        override fun lengthChanged(mediaPlayer: MediaPlayer, newLength: Long) {
            enqueueArmedEvent { gen -> dispatchLogic(gen) { handleVlcjLengthChanged(newLength) } }
        }

        override fun timeChanged(mediaPlayer: MediaPlayer, newTime: Long) {
            enqueueArmedEvent { gen -> dispatchLogic(gen) { handleVlcjTimeChanged(newTime) } }
        }

        override fun buffering(mediaPlayer: MediaPlayer, newCache: Float) {
            enqueueArmedEvent { gen ->
                val dur = durationSecOverride ?: durationSecState
                if (dur > 0.0) {
                    val endSec = dur * (newCache.coerceIn(0f, 100f) / 100.0)
                    dispatchLogic(gen) { bufferedRangesChangedListener?.invoke(listOf(0.0 to endSec)) }
                }
            }
        }

        override fun finished(mediaPlayer: MediaPlayer) {
            enqueueArmedEvent { gen -> dispatchLogic(gen) { handleVlcjFinished() } }
        }

        override fun error(mediaPlayer: MediaPlayer) {
            enqueueArmedEvent { gen -> dispatchLogic(gen) { handleVlcjError() } }
        }
    }

    internal fun handleVlcjPlaying() {
        mediaReady = true
        playingStateChangedListener?.invoke(true)
    }

    internal fun handleVlcjPaused() {
        playingStateChangedListener?.invoke(false)
    }

    internal fun handleVlcjStopped() {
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
            val dur = newLength / 1000.0
            durationSecState = dur
            if (durationSecOverride == null) {
                durationChangedListener?.invoke(dur)
            }
        }
    }

    internal fun handleVlcjTimeChanged(newTime: Long) {
        if (newTime >= 0L) {
            val sec = newTime / 1000.0
            currentSecState = sec
            timeUpdateListener?.invoke(sec)
        }
    }

    internal fun handleVlcjFinished() {
        playingIntent = false
        playingStateChangedListener?.invoke(false)
        endedListener?.invoke()
    }

    internal fun handleVlcjError() {
        playingIntent = false
        playingStateChangedListener?.invoke(false)
        errorListener?.invoke("vlcj audio playback error")
    }

    internal fun handleAnalyzerPcmBytes(bytes: ByteArray, sampleCount: Int) {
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

    private fun ensureVlcjAudioOnWorker(config: VlcConfiguration): MediaPlayer? {
        nativeResources.vlcjAudioComponent?.mediaPlayer()?.let { return it }
        val factory = SwingMediaExtensionProvider.createMediaPlayerFactorySafely(
            VlcPlatformCapabilities.mergeLibVlcArgs(
                baseArgs = listOf("--quiet", "--intf=dummy", "--no-video"),
                config = config,
                includeVideoOptions = false,
                allowWindowVoutFlag = false
            )
        ) ?: return null
        val component = try {
            MediaPlayerSpecs.audioPlayerSpec()
                .withFactory(factory)
                .audioPlayer()
        } catch (caughtEx8: Throwable) {
            if (caughtEx8 is CancellationException) throw caughtEx8
            if (caughtEx8 is Error) throw caughtEx8
            catchLogger.debug("Recovered exception: ${caughtEx8.message ?: caughtEx8}")
            try { factory.release() } catch (caughtEx9: Throwable) { if (caughtEx9 is CancellationException) throw caughtEx9; if (caughtEx9 is Error) throw caughtEx9; catchLogger.debug("Recovered exception: ${caughtEx9.message ?: caughtEx9}") }
            return null
        }
        nativeResources.vlcjFactory = factory
        nativeResources.vlcjAudioComponent = component
        val player = component.mediaPlayer()
        applyAudioConfigurationOnWorker(player, config)
        player.audio().setVolume((volumeVal * 100f).toInt())
        nativeResources.eventListener = mediaPlayerEventListener
        player.events().addMediaPlayerEventListener(mediaPlayerEventListener)
        return player
    }

    private fun applyAudioConfigurationOnWorker(player: MediaPlayer, config: VlcConfiguration) {
        val (nextModule, nextDeviceId) = SwingMediaExtensionProvider.applyAudioConfiguration(
            mediaPlayer = player,
            config = config,
            previousModule = lastAppliedAudioOutputModule,
            previousDeviceId = lastAppliedAudioDeviceId
        )
        lastAppliedAudioOutputModule = nextModule
        lastAppliedAudioDeviceId = nextDeviceId
    }

    internal fun applyVlcConfiguration(config: VlcConfiguration) {
        if (disposedFlag.get()) return
        val gen = sessionGeneration.get()
        enqueueCommand(gen) {
            val player = nativeResources.vlcjAudioComponent?.mediaPlayer() ?: return@enqueueCommand
            applyAudioConfigurationOnWorker(player, config)
        }
    }

    private fun ensureAnalyzerTapPlayerOnWorker(): MediaPlayer? {
        if (attachedAnalyzer == null || isSingleUseReadableStream || disposedFlag.get()) {
            return null
        }
        nativeResources.analyzerTapComponent?.mediaPlayer()?.let { return it }
        val comp = try { AudioPlayerComponent() } catch (caughtEx10: Throwable) { if (caughtEx10 is CancellationException) throw caughtEx10; if (caughtEx10 is Error) throw caughtEx10; catchLogger.debug("Recovered exception: ${caughtEx10.message ?: caughtEx10}"); null } ?: return null
        val mp = comp.mediaPlayer()
        val callback = nativeResources.analyzerAudioCallback ?: object : AudioCallbackAdapter() {
            override fun play(mediaPlayer: MediaPlayer, samples: Pointer, sampleCount: Int, pts: Long) {
                val self = selfRef.get() ?: return
                val byteCount = (sampleCount * 4).coerceIn(0, 65536)
                if (byteCount > 0) {
                    val bytes = samples.getByteArray(0L, byteCount)
                    self.handleAnalyzerPcmBytes(bytes, sampleCount)
                }
            }
        }.also { nativeResources.analyzerAudioCallback = it }
        try {
            mp.audio().callback("S16N", 44100, 2, callback)
        } catch (caughtEx11: Throwable) {
            if (caughtEx11 is CancellationException) throw caughtEx11
            if (caughtEx11 is Error) throw caughtEx11
            catchLogger.debug("Recovered exception: ${caughtEx11.message ?: caughtEx11}")
        }
        nativeResources.analyzerTapComponent = comp
        return mp
    }

    private fun syncAnalyzerTapMediaOnWorker(url: String, seekOffsetSeconds: Double) {
        if (attachedAnalyzer == null || isSingleUseReadableStream || url.isBlank()) return
        val tapPlayer = ensureAnalyzerTapPlayerOnWorker() ?: return
        val options = if (seekOffsetSeconds > 0.0) {
            arrayOf(":no-video", ":start-time=$seekOffsetSeconds")
        } else {
            arrayOf(":no-video")
        }
        try { tapPlayer.media().prepare(url, *options) } catch (caughtEx12: Throwable) { if (caughtEx12 is CancellationException) throw caughtEx12; if (caughtEx12 is Error) throw caughtEx12; catchLogger.debug("Recovered exception: ${caughtEx12.message ?: caughtEx12}") }
        analyzerLoadedUrl = url
    }

    private fun discardPendingCallbackMedia() {
        val pending = nativeResources.pendingCallbackMedia ?: return
        nativeResources.pendingCallbackMedia = null
        pending.signalAbort()
        pending.closeStream()
    }

    private fun releasePinnedCallbackMediaOnWorker() {
        val prev = nativeResources.activeCallbackMedia ?: return
        prev.signalAbort()
        workerArmedGeneration = 0L
        try { nativeResources.vlcjAudioComponent?.mediaPlayer()?.controls()?.stop() } catch (caughtEx13: Throwable) { if (caughtEx13 is CancellationException) throw caughtEx13; if (caughtEx13 is Error) throw caughtEx13; catchLogger.debug("Recovered exception: ${caughtEx13.message ?: caughtEx13}") }
        nativeResources.activeCallbackMedia = null
        prev.closeStream()
    }

    override fun setSource(url: String, options: MediaSourceOptions) {
        if (disposedFlag.get()) return
        resourceResolveGeneration.incrementAndGet()
        val gen = sessionGeneration.incrementAndGet()
        discardPendingCallbackMedia()
        isSingleUseReadableStream = false

        val resolved = MediaExtension.resolveMediaSource(url, options)
        val effectiveUrl = resolved.resolvedUrl.orEmpty()
        val effectiveOptions = resolved.options
        val initialSeek = effectiveOptions.seekOffsetSeconds.coerceAtLeast(0.0)
        val effectiveDur = effectiveOptions.durationOverrideSeconds

        currentSourceUrl = effectiveUrl
        currentSecState = initialSeek
        durationSecOverride = effectiveDur
        durationSecState = effectiveDur ?: 0.0
        playingIntent = false

        val runtimeAvailable = SwingMediaExtensionProvider.isLibVlcRuntimeAvailable()
        if (!runtimeAvailable && effectiveUrl.isNotBlank()) {
            mediaReady = false
            enqueueCommand(gen) {
                workerArmedGeneration = 0L
                releasePinnedCallbackMediaOnWorker()
                try { nativeResources.vlcjAudioComponent?.mediaPlayer()?.controls()?.stop() } catch (caughtEx14: Throwable) { if (caughtEx14 is CancellationException) throw caughtEx14; if (caughtEx14 is Error) throw caughtEx14; catchLogger.debug("Recovered exception: ${caughtEx14.message ?: caughtEx14}") }
                try { nativeResources.analyzerTapComponent?.mediaPlayer()?.controls()?.stop() } catch (caughtEx15: Throwable) { if (caughtEx15 is CancellationException) throw caughtEx15; if (caughtEx15 is Error) throw caughtEx15; catchLogger.debug("Recovered exception: ${caughtEx15.message ?: caughtEx15}") }
            }
            errorListener?.invoke("libvlcj runtime is unavailable for Swing audio playback")
            return
        }

        if (effectiveUrl.startsWith("data:", ignoreCase = true)) {
            val bytes = DataUrlCodec.decodeBytes(effectiveUrl)
            if (bytes != null) {
                openCallbackMedia(
                    callbackMedia = ByteArrayVlcCallbackMedia(bytes),
                    isSingleUse = false,
                    options = effectiveOptions
                )
            } else {
                mediaReady = false
                errorListener?.invoke("Invalid data URL audio media source")
            }
            return
        }

        if (effectiveUrl.startsWith("synth:", ignoreCase = true)) {
            mediaReady = false
            enqueueCommand(gen) {
                workerArmedGeneration = 0L
                releasePinnedCallbackMediaOnWorker()
                try { nativeResources.vlcjAudioComponent?.mediaPlayer()?.controls()?.stop() } catch (caughtEx16: Throwable) { if (caughtEx16 is CancellationException) throw caughtEx16; if (caughtEx16 is Error) throw caughtEx16; catchLogger.debug("Recovered exception: ${caughtEx16.message ?: caughtEx16}") }
                try { nativeResources.analyzerTapComponent?.mediaPlayer()?.controls()?.stop() } catch (caughtEx17: Throwable) { if (caughtEx17 is CancellationException) throw caughtEx17; if (caughtEx17 is Error) throw caughtEx17; catchLogger.debug("Recovered exception: ${caughtEx17.message ?: caughtEx17}") }
            }
            errorListener?.invoke("Synthetic synth:// URLs are unsupported in SwingAudioPlayerImpl")
            return
        }

        mediaReady = url.isNotBlank() && (resolved.resolvedUrl == null || effectiveDur != null || effectiveUrl.isNotBlank())

        effectiveDur?.let { dur ->
            durationChangedListener?.invoke(dur)
        }

        val config = MediaExtension.vlcConfiguration
        val vlcSeek = if (effectiveOptions.timelineOriginIsSeekOffset) 0.0 else initialSeek
        val hasAnalyzer = attachedAnalyzer != null
        enqueueCommand(gen) {
            workerArmedGeneration = 0L
            releasePinnedCallbackMediaOnWorker()
            if (effectiveUrl.isBlank()) {
                try { nativeResources.vlcjAudioComponent?.mediaPlayer()?.controls()?.stop() } catch (caughtEx18: Throwable) { if (caughtEx18 is CancellationException) throw caughtEx18; if (caughtEx18 is Error) throw caughtEx18; catchLogger.debug("Recovered exception: ${caughtEx18.message ?: caughtEx18}") }
                try { nativeResources.analyzerTapComponent?.mediaPlayer()?.controls()?.stop() } catch (caughtEx19: Throwable) { if (caughtEx19 is CancellationException) throw caughtEx19; if (caughtEx19 is Error) throw caughtEx19; catchLogger.debug("Recovered exception: ${caughtEx19.message ?: caughtEx19}") }
                return@enqueueCommand
            }
            val player = ensureVlcjAudioOnWorker(config) ?: return@enqueueCommand
            workerArmedGeneration = 0L
            try { player.controls().stop() } catch (caughtEx32: Throwable) { if (caughtEx32 is CancellationException) throw caughtEx32; if (caughtEx32 is Error) throw caughtEx32; catchLogger.debug("Recovered exception: ${caughtEx32.message ?: caughtEx32}") }
            val vlcOptions = VlcPlatformCapabilities.buildMediaOptions(
                config = config,
                seekOffsetSeconds = vlcSeek,
                includeVideoOptions = false,
                allowWindowVoutOption = false,
                includeHttpReconnect = VlcPlatformCapabilities.isRemoteUrl(effectiveUrl)
            ).toTypedArray()
            applyAudioConfigurationOnWorker(player, config)
            workerArmedGeneration = gen
            val prepared = player.media().prepare(effectiveUrl, *vlcOptions)
            if (!prepared) {
                workerArmedGeneration = 0L
            }
            if (hasAnalyzer) {
                syncAnalyzerTapMediaOnWorker(effectiveUrl, vlcSeek)
            }
        }
        if (mediaReady) {
            mediaReadyListener?.invoke()
        }
    }

    override fun setSourceResource(resId: ResourceID, options: MediaSourceOptions) {
        if (disposedFlag.get()) return
        val resolvedUrl = ResourceResolver.getUrl(resId)
        if (resolvedUrl.startsWith("file://", ignoreCase = true)) {
            setSource(resolvedUrl, options)
            return
        }
        val resolveGen = resourceResolveGeneration.incrementAndGet()
        GenericUiThreading.runOnLogicAsync {
            if (disposedFlag.get() || resolveGen != resourceResolveGeneration.get()) return@runOnLogicAsync
            val readable = if (resId.type.isReadable) ResourceResolver.openReadable(resId) else null
            if (readable != null) {
                if (disposedFlag.get() || resolveGen != resourceResolveGeneration.get()) {
                    try { readable.close() } catch (caughtEx20: Throwable) { if (caughtEx20 is CancellationException) throw caughtEx20; if (caughtEx20 is Error) throw caughtEx20; catchLogger.debug("Recovered exception: ${caughtEx20.message ?: caughtEx20}") }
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
        if (disposedFlag.get()) {
            try { readable.close() } catch (caughtEx21: Throwable) { if (caughtEx21 is CancellationException) throw caughtEx21; if (caughtEx21 is Error) throw caughtEx21; catchLogger.debug("Recovered exception: ${caughtEx21.message ?: caughtEx21}") }
            return
        }
        val runtimeAvailable = SwingMediaExtensionProvider.isLibVlcRuntimeAvailable()
        if (!runtimeAvailable) {
            try { readable.close() } catch (caughtEx22: Throwable) { if (caughtEx22 is CancellationException) throw caughtEx22; if (caughtEx22 is Error) throw caughtEx22; catchLogger.debug("Recovered exception: ${caughtEx22.message ?: caughtEx22}") }
        }
        openCallbackMedia(
            callbackMedia = KNodeReadableVlcCallbackMedia(
                readable = readable,
                contentLength = contentLength
            ),
            isSingleUse = true,
            options = options
        )
    }

    private fun openCallbackMedia(
        callbackMedia: SwingManagedCallbackMedia,
        isSingleUse: Boolean,
        options: MediaSourceOptions
    ) {
        if (disposedFlag.get()) {
            callbackMedia.signalAbort()
            callbackMedia.closeStream()
            return
        }
        resourceResolveGeneration.incrementAndGet()
        val gen = sessionGeneration.incrementAndGet()
        discardPendingCallbackMedia()
        isSingleUseReadableStream = isSingleUse
        playingIntent = false

        val effectiveSeek = options.seekOffsetSeconds.coerceAtLeast(0.0)
        val effectiveDur = options.durationOverrideSeconds
        currentSourceUrl = ""
        currentSecState = effectiveSeek
        durationSecOverride = effectiveDur
        durationSecState = effectiveDur ?: 0.0

        val runtimeAvailable = SwingMediaExtensionProvider.isLibVlcRuntimeAvailable()
        if (!runtimeAvailable) {
            callbackMedia.signalAbort()
            callbackMedia.closeStream()
            mediaReady = false
            enqueueCommand(gen) {
                workerArmedGeneration = 0L
                releasePinnedCallbackMediaOnWorker()
                try { nativeResources.analyzerTapComponent?.mediaPlayer()?.controls()?.stop() } catch (caughtEx23: Throwable) { if (caughtEx23 is CancellationException) throw caughtEx23; if (caughtEx23 is Error) throw caughtEx23; catchLogger.debug("Recovered exception: ${caughtEx23.message ?: caughtEx23}") }
            }
            errorListener?.invoke("libvlcj runtime is unavailable for Swing audio readable playback")
            return
        }

        nativeResources.pendingCallbackMedia = callbackMedia
        mediaReady = true
        effectiveDur?.let { durationChangedListener?.invoke(it) }

        val config = MediaExtension.vlcConfiguration
        val vlcSeek = if (options.timelineOriginIsSeekOffset) 0.0 else effectiveSeek
        enqueueCommand(gen) {
            workerArmedGeneration = 0L
            releasePinnedCallbackMediaOnWorker()
            try { nativeResources.analyzerTapComponent?.mediaPlayer()?.controls()?.stop() } catch (caughtEx24: Throwable) { if (caughtEx24 is CancellationException) throw caughtEx24; if (caughtEx24 is Error) throw caughtEx24; catchLogger.debug("Recovered exception: ${caughtEx24.message ?: caughtEx24}") }
            if (nativeResources.pendingCallbackMedia !== callbackMedia) {
                callbackMedia.signalAbort()
                callbackMedia.closeStream()
                return@enqueueCommand
            }
            nativeResources.pendingCallbackMedia = null
            val player = ensureVlcjAudioOnWorker(config)
            if (player == null) {
                callbackMedia.signalAbort()
                callbackMedia.closeStream()
                mediaReady = false
                dispatchLogic(gen) { errorListener?.invoke("vlcj failed initializing audio player for callback media stream") }
                return@enqueueCommand
            }
            workerArmedGeneration = 0L
            try { player.controls().stop() } catch (caughtEx33: Throwable) { if (caughtEx33 is CancellationException) throw caughtEx33; if (caughtEx33 is Error) throw caughtEx33; catchLogger.debug("Recovered exception: ${caughtEx33.message ?: caughtEx33}") }
            val vlcOptions = VlcPlatformCapabilities.buildMediaOptions(
                config = config,
                seekOffsetSeconds = vlcSeek,
                includeVideoOptions = false,
                allowWindowVoutOption = false,
                includeHttpReconnect = false
            ).toTypedArray()
            applyAudioConfigurationOnWorker(player, config)
            nativeResources.activeCallbackMedia = callbackMedia
            workerArmedGeneration = gen
            val prepared = player.media().prepare(callbackMedia, *vlcOptions)
            if (!prepared) {
                workerArmedGeneration = 0L
                releasePinnedCallbackMediaOnWorker()
                dispatchLogic(gen) { errorListener?.invoke("vlcj audio failed to prepare callback media stream") }
            }
        }
        mediaReadyListener?.invoke()
    }

    override fun play() {
        if (disposedFlag.get()) return
        val wasPlaying = playingIntent
        playingIntent = true
        if (!wasPlaying) {
            playingStateChangedListener?.invoke(true)
        }
        val url = currentSourceUrl
        val isStream = isSingleUseReadableStream
        if (url.isBlank() && !isStream && nativeResources.activeCallbackMedia == null && nativeResources.pendingCallbackMedia == null) return
        val gen = sessionGeneration.get()
        val hasAnalyzer = attachedAnalyzer != null
        val resumeOffset = currentSecState.coerceAtLeast(0.0)
        enqueueCommand(gen) {
            val player = nativeResources.vlcjAudioComponent?.mediaPlayer()
                ?: ensureVlcjAudioOnWorker(MediaExtension.vlcConfiguration)
            if (player != null) {
                workerArmedGeneration = gen
                player.controls().play()
            }
            if (hasAnalyzer && !isStream && url.isNotBlank()) {
                if (analyzerLoadedUrl != url || nativeResources.analyzerTapComponent == null) {
                    syncAnalyzerTapMediaOnWorker(url, resumeOffset)
                }
                try { nativeResources.analyzerTapComponent?.mediaPlayer()?.controls()?.play() } catch (caughtEx25: Throwable) { if (caughtEx25 is CancellationException) throw caughtEx25; if (caughtEx25 is Error) throw caughtEx25; catchLogger.debug("Recovered exception: ${caughtEx25.message ?: caughtEx25}") }
            }
        }
    }

    override fun pause() {
        if (disposedFlag.get()) return
        val wasPlaying = playingIntent
        playingIntent = false
        if (wasPlaying) {
            playingStateChangedListener?.invoke(false)
        }
        val gen = sessionGeneration.get()
        enqueueCommand(gen) {
            nativeResources.vlcjAudioComponent?.mediaPlayer()?.controls()?.setPause(true)
            try { nativeResources.analyzerTapComponent?.mediaPlayer()?.controls()?.setPause(true) } catch (caughtEx26: Throwable) { if (caughtEx26 is CancellationException) throw caughtEx26; if (caughtEx26 is Error) throw caughtEx26; catchLogger.debug("Recovered exception: ${caughtEx26.message ?: caughtEx26}") }
        }
    }

    override fun stop() {
        if (disposedFlag.get()) return
        val wasPlaying = playingIntent
        playingIntent = false
        currentSecState = 0.0
        if (wasPlaying) {
            playingStateChangedListener?.invoke(false)
        }
        val gen = sessionGeneration.get()
        enqueueCommand(gen) {
            workerArmedGeneration = 0L
            nativeResources.vlcjAudioComponent?.mediaPlayer()?.controls()?.stop()
            try { nativeResources.analyzerTapComponent?.mediaPlayer()?.controls()?.stop() } catch (caughtEx27: Throwable) { if (caughtEx27 is CancellationException) throw caughtEx27; if (caughtEx27 is Error) throw caughtEx27; catchLogger.debug("Recovered exception: ${caughtEx27.message ?: caughtEx27}") }
        }
    }

    override fun seekTo(seconds: Double) {
        if (disposedFlag.get()) return
        val clamped = seconds.coerceAtLeast(0.0)
        currentSecState = clamped
        timeUpdateListener?.invoke(clamped)
        val gen = sessionGeneration.get()
        val targetMs = (clamped * 1000.0).toLong()
        enqueueCommand(gen) {
            nativeResources.vlcjAudioComponent?.mediaPlayer()?.controls()?.setTime(targetMs)
            try { nativeResources.analyzerTapComponent?.mediaPlayer()?.controls()?.setTime(targetMs) } catch (caughtEx28: Throwable) { if (caughtEx28 is CancellationException) throw caughtEx28; if (caughtEx28 is Error) throw caughtEx28; catchLogger.debug("Recovered exception: ${caughtEx28.message ?: caughtEx28}") }
        }
    }

    override fun getCurrentTimeSeconds(): Double = currentSecState

    override fun getDurationSeconds(): Double =
        durationSecOverride ?: durationSecState

    override fun isPlaying(): Boolean = !disposedFlag.get() && playingIntent

    override fun setVolume(volume: Float) {
        volumeVal = volume.coerceIn(0f, 2f)
        val gen = sessionGeneration.get()
        val pct = (volumeVal * 100f).toInt()
        enqueueCommand(gen) {
            nativeResources.vlcjAudioComponent?.mediaPlayer()?.audio()?.setVolume(pct)
        }
    }

    override fun getVolume(): Float = volumeVal

    override fun attachAudioAnalyzer(analyzer: AudioAnalyzer?) {
        attachedAnalyzer = analyzer
        val gen = sessionGeneration.get()
        val url = currentSourceUrl
        val isStream = isSingleUseReadableStream
        val offset = currentSecState.coerceAtLeast(0.0)
        val shouldPlay = isPlaying()
        enqueueCommand(gen) {
            if (analyzer != null && !isStream && url.isNotBlank()) {
                syncAnalyzerTapMediaOnWorker(url, offset)
                if (shouldPlay) {
                    try { nativeResources.analyzerTapComponent?.mediaPlayer()?.controls()?.play() } catch (caughtEx29: Throwable) { if (caughtEx29 is CancellationException) throw caughtEx29; if (caughtEx29 is Error) throw caughtEx29; catchLogger.debug("Recovered exception: ${caughtEx29.message ?: caughtEx29}") }
                }
            } else if (analyzer == null) {
                try { nativeResources.analyzerTapComponent?.mediaPlayer()?.controls()?.stop() } catch (caughtEx30: Throwable) { if (caughtEx30 is CancellationException) throw caughtEx30; if (caughtEx30 is Error) throw caughtEx30; catchLogger.debug("Recovered exception: ${caughtEx30.message ?: caughtEx30}") }
            }
        }
    }

    override fun setOnTimeUpdate(listener: ((Double) -> Unit)?) { timeUpdateListener = listener }
    override fun setOnDurationChanged(listener: ((Double) -> Unit)?) { durationChangedListener = listener }
    override fun setOnBufferedRangesChanged(listener: ((List<Pair<Double, Double>>) -> Unit)?) {
        bufferedRangesChangedListener = listener
    }
    override fun setOnEnded(listener: (() -> Unit)?) { endedListener = listener }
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
        if (!disposedFlag.compareAndSet(false, true)) return
        resourceResolveGeneration.incrementAndGet()
        sessionGeneration.incrementAndGet()
        SwingMediaExtensionProvider.unregisterAudioPlayer(this)
        playingIntent = false

        timeUpdateListener = null
        durationChangedListener = null
        bufferedRangesChangedListener = null
        endedListener = null
        errorListener = null
        playingStateChangedListener = null
        mediaReadyListener = null
        attachedAnalyzer = null

        val cleanupFuture = commandExecutor.submit {
            workerArmedGeneration = 0L
            cleanable.clean()
        }
        commandExecutor.shutdown()
        if (!javax.swing.SwingUtilities.isEventDispatchThread()) {
            try {
                cleanupFuture.get(3, TimeUnit.SECONDS)
            } catch (caughtEx31: Throwable) {
                if (caughtEx31 is CancellationException) throw caughtEx31
                if (caughtEx31 is Error) throw caughtEx31
                catchLogger.debug("Recovered exception: ${caughtEx31.message ?: caughtEx31}")
            }
        } else {
            // Ensure pending/active callback streams are closed promptly even on EDT
            discardPendingCallbackMedia()
            nativeResources.activeCallbackMedia?.let { cb ->
                cb.signalAbort()
                cb.closeStream()
            }
        }
    }
}
