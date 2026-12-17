package com.nexustools.genericui.android

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import android.media.MediaPlayer
import android.media.audiofx.Visualizer
import android.net.Uri
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.nativeimpl.media.AudioPlayerNativeImpl
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceResolver
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.io.KNodeReadable
import kotlin.math.roundToLong

private val catchLogger = NullLogger("genericui:media")

/**
 * Android `android.media.MediaPlayer` + `android.media.audiofx.Visualizer` implementation of [AudioPlayerNativeImpl].
 */
@OptIn(UnstableApi::class)
internal class AndroidAudioPlayerImpl : AudioPlayerNativeImpl {
    private var sourceUrl: String = ""
    @Volatile
    private var currentPositionSeconds: Double = 0.0
    @Volatile
    private var durationSeconds: Double = 0.0
    @Volatile
    private var playing: Boolean = false
    private var volume: Float = 1f
    private var keepScreenOnState: Boolean = true
    @Volatile
    private var nativePlayerDisposed: Boolean = false
    private var sourceGeneration: Long = 0L
    private var hasDurationOverride: Boolean = false
    private var analyzer: AudioAnalyzer? = null
    private var mediaPlayer: MediaPlayer? = null
    private var activeExoPlayer: ExoPlayer? = null
    private var activeExoListener: Player.Listener? = null
    private var activeReadableDataSource: KNodeReadableDataSource? = null
    private var visualizer: Visualizer? = null
    private var onTimeUpdate: ((Double) -> Unit)? = null
    private var onDurationChanged: ((Double) -> Unit)? = null
    private var onBufferedRangesChanged: ((List<Pair<Double, Double>>) -> Unit)? = null
    private var onEnded: (() -> Unit)? = null
    private var onError: ((String) -> Unit)? = null
    private var onPlayingStateChanged: ((Boolean) -> Unit)? = null
    private var onMediaReady: (() -> Unit)? = null
    private var mediaReady: Boolean = false

    private fun attachVisualizerIfPossible(explicitSessionId: Int = -1) {
        val activeAnalyzer = analyzer ?: run {
            releaseVisualizer()
            return
        }
        val sessionId = when {
            explicitSessionId > 0 -> explicitSessionId
            activeExoPlayer != null -> try { activeExoPlayer?.audioSessionId ?: 0 } catch (caughtEx1: Throwable) { if (caughtEx1 is CancellationException) throw caughtEx1; if (caughtEx1 is Error) throw caughtEx1; catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}"); 0 }
            mediaPlayer != null -> try { mediaPlayer?.audioSessionId ?: 0 } catch (caughtEx2: Throwable) { if (caughtEx2 is CancellationException) throw caughtEx2; if (caughtEx2 is Error) throw caughtEx2; catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}"); 0 }
            else -> 0
        }
        if (sessionId <= 0) return
        try {
            releaseVisualizer()
            val viz = Visualizer(sessionId)
            val range = Visualizer.getCaptureSizeRange()
            val targetSize = activeAnalyzer.fftSize.coerceIn(range[0], range[1])
            viz.captureSize = targetSize
            viz.setDataCaptureListener(
                object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(
                        visualizer: Visualizer?,
                        waveform: ByteArray?,
                        samplingRate: Int
                    ) {
                        val wf = waveform ?: return
                        if (wf.isEmpty()) return
                        val floats = FloatArray(wf.size) { i ->
                            val u = wf[i].toInt() and 0xFF
                            ((u - 128) / 128f).coerceIn(-1f, 1f)
                        }
                        analyzer?.pushPcmSamples(floats, channels = 1)
                    }

                    override fun onFftDataCapture(
                        visualizer: Visualizer?,
                        fft: ByteArray?,
                        samplingRate: Int
                    ) {
                    }
                },
                Visualizer.getMaxCaptureRate() / 2,
                true,
                false
            )
            viz.enabled = true
            visualizer = viz
        } catch (caughtEx3: Throwable) {
            if (caughtEx3 is CancellationException) throw caughtEx3
            if (caughtEx3 is Error) throw caughtEx3
            catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}")
        }
    }

    private fun releaseVisualizer() {
        try {
            visualizer?.enabled = false
            visualizer?.release()
        } catch (caughtEx4: Throwable) {
            if (caughtEx4 is CancellationException) throw caughtEx4
            if (caughtEx4 is Error) throw caughtEx4
            catchLogger.debug("Recovered exception: ${caughtEx4.message ?: caughtEx4}")
        }
        visualizer = null
    }

    private fun releaseExoPlayer() {
        val old = activeExoPlayer
        activeExoPlayer = null
        val oldListener = activeExoListener
        activeExoListener = null
        if (old != null) {
            if (oldListener != null) {
                try { old.removeListener(oldListener) } catch (caughtEx5: Throwable) { if (caughtEx5 is CancellationException) throw caughtEx5; if (caughtEx5 is Error) throw caughtEx5; catchLogger.debug("Recovered exception: ${caughtEx5.message ?: caughtEx5}") }
            }
            try { old.stop() } catch (caughtEx6: Throwable) { if (caughtEx6 is CancellationException) throw caughtEx6; if (caughtEx6 is Error) throw caughtEx6; catchLogger.debug("Recovered exception: ${caughtEx6.message ?: caughtEx6}") }
            try { old.release() } catch (caughtEx7: Throwable) { if (caughtEx7 is CancellationException) throw caughtEx7; if (caughtEx7 is Error) throw caughtEx7; catchLogger.debug("Recovered exception: ${caughtEx7.message ?: caughtEx7}") }
        }
        val ds = activeReadableDataSource
        activeReadableDataSource = null
        ds?.releaseStream()
    }

    private fun dispatchCallback(block: () -> Unit) {
        if (GenericUiThreading.isSplitThreadingEnabled && !GenericUiThreading.isOnLogicThread()) {
            GenericUiThreading.postToLogic(block)
        } else {
            block()
        }
    }

    override fun setSource(url: String, options: MediaSourceOptions) {
        sourceGeneration += 1L
        val resolved = MediaExtension.resolveMediaSource(url, options)
        val effectiveUrl = resolved.resolvedUrl.orEmpty()
        val effectiveOptions = resolved.options
        sourceUrl = url
        currentPositionSeconds = effectiveOptions.seekOffsetSeconds.coerceAtLeast(0.0)
        hasDurationOverride = effectiveOptions.durationOverrideSeconds != null
        mediaReady = url.isNotBlank()
        effectiveOptions.durationOverrideSeconds?.let { dur ->
            durationSeconds = dur
            onDurationChanged?.invoke(dur)
        }
        AndroidViewHandle.runOnMainThread {
            releaseExoPlayer()
        }
        try {
            releaseVisualizer()
            mediaPlayer?.release()
            mediaPlayer = null
            if (effectiveUrl.isNotBlank()) {
                val mp = MediaPlayer()
                val ctx = AndroidViewHandle.activeContext ?: AndroidPreferenceStoreImpl.applicationContext
                if (keepScreenOnState && ctx != null) {
                    try { mp.setWakeMode(ctx, PowerManager.PARTIAL_WAKE_LOCK) } catch (caughtEx8: Throwable) { if (caughtEx8 is CancellationException) throw caughtEx8; if (caughtEx8 is Error) throw caughtEx8; catchLogger.debug("Recovered exception: ${caughtEx8.message ?: caughtEx8}") }
                }
                if (effectiveUrl.startsWith("file:///android_asset/", ignoreCase = true) && ctx != null) {
                    val assetPath = effectiveUrl.removePrefix("file:///android_asset/").trimStart('/')
                    ctx.assets.openFd(assetPath).use { afd ->
                        mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                    }
                } else if (effectiveUrl.startsWith("android.resource://", ignoreCase = true) && ctx != null) {
                    mp.setDataSource(ctx, Uri.parse(effectiveUrl))
                } else {
                    mp.setDataSource(effectiveUrl)
                }
                mp.setVolume(volume, volume)
                mp.setOnPreparedListener { prepared ->
                    val durMs = prepared.duration
                    if (durMs > 0 && !hasDurationOverride) {
                        durationSeconds = durMs / 1000.0
                        onDurationChanged?.invoke(durationSeconds)
                    }
                    if (currentPositionSeconds > 0.0) {
                        prepared.seekTo((currentPositionSeconds * 1000.0).toInt())
                    }
                    mediaReady = true
                    onMediaReady?.invoke()
                    if (playing) {
                        prepared.start()
                        attachVisualizerIfPossible()
                    }
                }
                mp.setOnCompletionListener {
                    playing = false
                    onPlayingStateChanged?.invoke(false)
                    onEnded?.invoke()
                }
                mp.setOnErrorListener { _, what, extra ->
                    playing = false
                    onPlayingStateChanged?.invoke(false)
                    onError?.invoke("Android MediaPlayer error ($what, $extra)")
                    true
                }
                mediaPlayer = mp
                mp.prepareAsync()
            }
        } catch (caughtEx9: Throwable) {
            if (caughtEx9 is CancellationException) throw caughtEx9
            if (caughtEx9 is Error) throw caughtEx9
            catchLogger.debug("Recovered exception: ${caughtEx9.message ?: caughtEx9}")
        }
        if (mediaReady) {
            onMediaReady?.invoke()
        }
    }

    override fun setSourceResource(resId: ResourceID, options: MediaSourceOptions) {
        val resolvedUrl = ResourceResolver.getUrl(resId)
        if (resolvedUrl.isNotBlank()) {
            setSource(resolvedUrl, options)
            return
        }
        val gen = ++sourceGeneration
        GenericUiThreading.runOnLogicAsync {
            if (nativePlayerDisposed || gen != sourceGeneration) return@runOnLogicAsync
            val readable = if (resId.type.isReadable) ResourceResolver.openReadable(resId) else null
            if (readable != null) {
                if (nativePlayerDisposed || gen != sourceGeneration) {
                    try { readable.close() } catch (caughtEx10: Throwable) { if (caughtEx10 is CancellationException) throw caughtEx10; if (caughtEx10 is Error) throw caughtEx10; catchLogger.debug("Recovered exception: ${caughtEx10.message ?: caughtEx10}") }
                    return@runOnLogicAsync
                }
                setSourceReadable(readable, mimeType = null, contentLength = null, options = options)
            } else {
                dispatchCallback {
                    onError?.invoke("Resource audio unavailable: ${resId.canonicalRelativePath}")
                }
            }
        }
    }

    override fun setSourceReadable(
        readable: KNodeReadable,
        mimeType: String?,
        contentLength: Long?,
        options: MediaSourceOptions
    ) {
        val gen = ++sourceGeneration
        val ds = KNodeReadableDataSource(
            readable = readable,
            mimeType = mimeType,
            contentLength = contentLength
        )
        sourceUrl = ds.sourceUri.toString()
        currentPositionSeconds = options.seekOffsetSeconds.coerceAtLeast(0.0)
        hasDurationOverride = options.durationOverrideSeconds != null
        mediaReady = false
        options.durationOverrideSeconds?.let { dur ->
            durationSeconds = dur
            dispatchCallback { onDurationChanged?.invoke(dur) }
        }

        AndroidViewHandle.runOnMainThread {
            if (nativePlayerDisposed || gen != sourceGeneration) {
                ds.releaseStream()
                return@runOnMainThread
            }
            releaseVisualizer()
            try { mediaPlayer?.release() } catch (caughtEx11: Throwable) { if (caughtEx11 is CancellationException) throw caughtEx11; if (caughtEx11 is Error) throw caughtEx11; catchLogger.debug("Recovered exception: ${caughtEx11.message ?: caughtEx11}") }
            mediaPlayer = null
            releaseExoPlayer()
            activeReadableDataSource = ds

            val ctx = AndroidViewHandle.activeContext ?: AndroidPreferenceStoreImpl.applicationContext
            if (ctx == null) {
                mediaReady = true
                dispatchCallback { onMediaReady?.invoke() }
                return@runOnMainThread
            }

            try {
                val exo = ExoPlayer.Builder(ctx).build()
                activeExoPlayer = exo
                exo.volume = volume
                if (keepScreenOnState) {
                    try { exo.setWakeMode(C.WAKE_MODE_LOCAL) } catch (caughtEx12: Throwable) { if (caughtEx12 is CancellationException) throw caughtEx12; if (caughtEx12 is Error) throw caughtEx12; catchLogger.debug("Recovered exception: ${caughtEx12.message ?: caughtEx12}") }
                }
                val listener = object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (nativePlayerDisposed || gen != sourceGeneration || activeExoPlayer !== exo) return
                        when (playbackState) {
                            Player.STATE_READY -> {
                                val durMs = try { exo.duration } catch (caughtEx13: Throwable) { if (caughtEx13 is CancellationException) throw caughtEx13; if (caughtEx13 is Error) throw caughtEx13; catchLogger.debug("Recovered exception: ${caughtEx13.message ?: caughtEx13}"); C.TIME_UNSET }
                                if (durMs != C.TIME_UNSET && durMs > 0L && !hasDurationOverride) {
                                    durationSeconds = durMs / 1000.0
                                    val reported = durationSeconds
                                    dispatchCallback { onDurationChanged?.invoke(reported) }
                                }
                                if (!mediaReady) {
                                    mediaReady = true
                                    attachVisualizerIfPossible()
                                    dispatchCallback { onMediaReady?.invoke() }
                                }
                            }
                            Player.STATE_ENDED -> {
                                playing = false
                                dispatchCallback {
                                    onPlayingStateChanged?.invoke(false)
                                    onEnded?.invoke()
                                }
                            }
                            else -> {}
                        }
                    }

                    override fun onAudioSessionIdChanged(audioSessionId: Int) {
                        if (nativePlayerDisposed || activeExoPlayer !== exo) return
                        attachVisualizerIfPossible(audioSessionId)
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        if (nativePlayerDisposed || gen != sourceGeneration || activeExoPlayer !== exo) return
                        playing = false
                        dispatchCallback {
                            onPlayingStateChanged?.invoke(false)
                            onError?.invoke("Android ExoPlayer audio error (${error.errorCodeName}): ${error.message ?: "playback failed"}")
                        }
                    }
                }
                activeExoListener = listener
                exo.addListener(listener)
                val progressiveSource = ds.createProgressiveMediaSource()
                val seekMs = (currentPositionSeconds * 1000.0).roundToLong().coerceAtLeast(0L)
                if (seekMs > 0L) {
                    exo.setMediaSource(progressiveSource, seekMs)
                } else {
                    exo.setMediaSource(progressiveSource)
                }
                exo.playWhenReady = playing
                exo.prepare()
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (t is Error) throw t
                releaseExoPlayer()
                playing = false
                dispatchCallback {
                    onPlayingStateChanged?.invoke(false)
                    onError?.invoke("Failed to open KNodeReadable audio stream: ${t.message ?: t::class.simpleName}")
                }
            }
        }
    }

    override fun play() {
        playing = true
        if (activeExoPlayer != null || activeReadableDataSource != null) {
            AndroidViewHandle.runOnMainThread {
                try {
                    activeExoPlayer?.let { exo ->
                        exo.volume = volume
                        exo.playWhenReady = true
                        exo.play()
                        attachVisualizerIfPossible()
                    }
                } catch (caughtEx14: Throwable) {
                    if (caughtEx14 is CancellationException) throw caughtEx14
                    if (caughtEx14 is Error) throw caughtEx14
                    catchLogger.debug("Recovered exception: ${caughtEx14.message ?: caughtEx14}")
                }
            }
        } else {
            try {
                mediaPlayer?.start()
                attachVisualizerIfPossible()
            } catch (caughtEx15: Throwable) {
                if (caughtEx15 is CancellationException) throw caughtEx15
                if (caughtEx15 is Error) throw caughtEx15
                catchLogger.debug("Recovered exception: ${caughtEx15.message ?: caughtEx15}")
            }
        }
        onPlayingStateChanged?.invoke(true)
    }

    override fun pause() {
        playing = false
        if (activeExoPlayer != null) {
            AndroidViewHandle.runOnMainThread {
                try {
                    activeExoPlayer?.let { exo ->
                        exo.playWhenReady = false
                        exo.pause()
                    }
                } catch (caughtEx16: Throwable) {
                    if (caughtEx16 is CancellationException) throw caughtEx16
                    if (caughtEx16 is Error) throw caughtEx16
                    catchLogger.debug("Recovered exception: ${caughtEx16.message ?: caughtEx16}")
                }
            }
        } else {
            try {
                if (mediaPlayer?.isPlaying == true) {
                    mediaPlayer?.pause()
                }
            } catch (caughtEx17: Throwable) {
                if (caughtEx17 is CancellationException) throw caughtEx17
                if (caughtEx17 is Error) throw caughtEx17
                catchLogger.debug("Recovered exception: ${caughtEx17.message ?: caughtEx17}")
            }
        }
        onPlayingStateChanged?.invoke(false)
    }

    override fun stop() {
        playing = false
        currentPositionSeconds = 0.0
        releaseVisualizer()
        if (activeExoPlayer != null) {
            AndroidViewHandle.runOnMainThread {
                try {
                    activeExoPlayer?.let { exo ->
                        exo.playWhenReady = false
                        exo.pause()
                        exo.seekTo(0L)
                    }
                } catch (caughtEx18: Throwable) {
                    if (caughtEx18 is CancellationException) throw caughtEx18
                    if (caughtEx18 is Error) throw caughtEx18
                    catchLogger.debug("Recovered exception: ${caughtEx18.message ?: caughtEx18}")
                }
            }
        } else {
            try {
                mediaPlayer?.stop()
            } catch (caughtEx19: Throwable) {
                if (caughtEx19 is CancellationException) throw caughtEx19
                if (caughtEx19 is Error) throw caughtEx19
                catchLogger.debug("Recovered exception: ${caughtEx19.message ?: caughtEx19}")
            }
        }
        onPlayingStateChanged?.invoke(false)
    }

    override fun seekTo(seconds: Double) {
        currentPositionSeconds = seconds.coerceAtLeast(0.0)
        if (activeExoPlayer != null) {
            val targetMs = (currentPositionSeconds * 1000.0).roundToLong().coerceAtLeast(0L)
            AndroidViewHandle.runOnMainThread {
                try { activeExoPlayer?.seekTo(targetMs) } catch (caughtEx20: Throwable) { if (caughtEx20 is CancellationException) throw caughtEx20; if (caughtEx20 is Error) throw caughtEx20; catchLogger.debug("Recovered exception: ${caughtEx20.message ?: caughtEx20}") }
            }
        } else {
            try {
                mediaPlayer?.seekTo((currentPositionSeconds * 1000.0).toInt())
            } catch (caughtEx21: Throwable) {
                if (caughtEx21 is CancellationException) throw caughtEx21
                if (caughtEx21 is Error) throw caughtEx21
                catchLogger.debug("Recovered exception: ${caughtEx21.message ?: caughtEx21}")
            }
        }
        onTimeUpdate?.invoke(currentPositionSeconds)
    }

    override fun getCurrentTimeSeconds(): Double {
        if (activeExoPlayer != null && AndroidViewHandle.isOnMainThread()) {
            val posMs = try { activeExoPlayer?.currentPosition ?: -1L } catch (caughtEx22: Throwable) { if (caughtEx22 is CancellationException) throw caughtEx22; if (caughtEx22 is Error) throw caughtEx22; catchLogger.debug("Recovered exception: ${caughtEx22.message ?: caughtEx22}"); -1L }
            if (posMs >= 0L) {
                currentPositionSeconds = posMs / 1000.0
            }
            return currentPositionSeconds
        }
        val posMs = try {
            if (mediaPlayer?.isPlaying == true) mediaPlayer?.currentPosition ?: -1 else -1
        } catch (caughtEx23: Throwable) {
            if (caughtEx23 is CancellationException) throw caughtEx23
            if (caughtEx23 is Error) throw caughtEx23
            catchLogger.debug("Recovered exception: ${caughtEx23.message ?: caughtEx23}")
            -1
        }
        if (posMs >= 0) {
            currentPositionSeconds = posMs / 1000.0
        }
        return currentPositionSeconds
    }

    override fun getDurationSeconds(): Double {
        if (!hasDurationOverride && activeExoPlayer != null && AndroidViewHandle.isOnMainThread()) {
            val durMs = try { activeExoPlayer?.duration ?: C.TIME_UNSET } catch (caughtEx24: Throwable) { if (caughtEx24 is CancellationException) throw caughtEx24; if (caughtEx24 is Error) throw caughtEx24; catchLogger.debug("Recovered exception: ${caughtEx24.message ?: caughtEx24}"); C.TIME_UNSET }
            if (durMs != C.TIME_UNSET && durMs > 0L) {
                durationSeconds = durMs / 1000.0
            }
            return durationSeconds
        }
        val durMs = try { mediaPlayer?.duration ?: -1 } catch (caughtEx25: Throwable) { if (caughtEx25 is CancellationException) throw caughtEx25; if (caughtEx25 is Error) throw caughtEx25; catchLogger.debug("Recovered exception: ${caughtEx25.message ?: caughtEx25}"); -1 }
        if (durMs > 0 && !hasDurationOverride) {
            durationSeconds = durMs / 1000.0
        }
        return durationSeconds
    }

    override fun isPlaying(): Boolean = playing

    override fun setVolume(volume: Float) {
        this.volume = volume.coerceIn(0f, 1f)
        if (activeExoPlayer != null) {
            AndroidViewHandle.runOnMainThread {
                try { activeExoPlayer?.volume = this.volume } catch (caughtEx26: Throwable) { if (caughtEx26 is CancellationException) throw caughtEx26; if (caughtEx26 is Error) throw caughtEx26; catchLogger.debug("Recovered exception: ${caughtEx26.message ?: caughtEx26}") }
            }
        }
        try {
            mediaPlayer?.setVolume(this.volume, this.volume)
        } catch (caughtEx27: Throwable) {
            if (caughtEx27 is CancellationException) throw caughtEx27
            if (caughtEx27 is Error) throw caughtEx27
            catchLogger.debug("Recovered exception: ${caughtEx27.message ?: caughtEx27}")
        }
    }

    override fun getVolume(): Float = volume

    override fun attachAudioAnalyzer(analyzer: AudioAnalyzer?) {
        this.analyzer = analyzer
        if (analyzer != null && playing) {
            AndroidViewHandle.runOnMainThread {
                attachVisualizerIfPossible()
            }
        } else if (analyzer == null) {
            releaseVisualizer()
        }
    }

    override fun setOnTimeUpdate(listener: ((Double) -> Unit)?) { onTimeUpdate = listener }
    override fun setOnDurationChanged(listener: ((Double) -> Unit)?) { onDurationChanged = listener }
    override fun setOnBufferedRangesChanged(listener: ((List<Pair<Double, Double>>) -> Unit)?) {
        onBufferedRangesChanged = listener
    }
    override fun setOnEnded(listener: (() -> Unit)?) { onEnded = listener }
    override fun setOnError(listener: ((String) -> Unit)?) { onError = listener }
    override fun setOnPlayingStateChanged(listener: ((Boolean) -> Unit)?) { onPlayingStateChanged = listener }
    override fun setKeepScreenOn(keepScreenOn: Boolean) {
        keepScreenOnState = keepScreenOn
    }
    override fun isKeepScreenOn(): Boolean = keepScreenOnState
    override fun setOnMediaReady(listener: (() -> Unit)?) {
        onMediaReady = listener
        if (mediaReady) listener?.invoke()
    }
    override fun isMediaReady(): Boolean = mediaReady

    override fun dispose() {
        nativePlayerDisposed = true
        sourceGeneration += 1L
        playing = false
        releaseVisualizer()
        AndroidViewHandle.runOnMainThread {
            releaseExoPlayer()
        }
        try {
            mediaPlayer?.release()
        } catch (caughtEx28: Throwable) {
            if (caughtEx28 is CancellationException) throw caughtEx28
            if (caughtEx28 is Error) throw caughtEx28
            catchLogger.debug("Recovered exception: ${caughtEx28.message ?: caughtEx28}")
        }
        mediaPlayer = null
    }
}
