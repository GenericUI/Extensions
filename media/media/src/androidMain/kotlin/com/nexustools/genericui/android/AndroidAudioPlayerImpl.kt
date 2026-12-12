package com.nexustools.genericui.android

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

/**
 * Android `android.media.MediaPlayer` + `android.media.audiofx.Visualizer` implementation of [AudioPlayerNativeImpl].
 */
@OptIn(UnstableApi::class)
class AndroidAudioPlayerImpl : AudioPlayerNativeImpl {
    private var sourceUrl: String = ""
    @Volatile
    private var currentPositionSeconds: Double = 0.0
    @Volatile
    private var durationSeconds: Double = 120.0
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
            activeExoPlayer != null -> try { activeExoPlayer?.audioSessionId ?: 0 } catch (_: Throwable) { 0 }
            mediaPlayer != null -> try { mediaPlayer?.audioSessionId ?: 0 } catch (_: Throwable) { 0 }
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
        } catch (_: Throwable) {
        }
    }

    private fun releaseVisualizer() {
        try {
            visualizer?.enabled = false
            visualizer?.release()
        } catch (_: Throwable) {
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
                try { old.removeListener(oldListener) } catch (_: Throwable) {}
            }
            try { old.stop() } catch (_: Throwable) {}
            try { old.release() } catch (_: Throwable) {}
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
                    try { mp.setWakeMode(ctx, PowerManager.PARTIAL_WAKE_LOCK) } catch (_: Throwable) {}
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
        } catch (_: Throwable) {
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
                    try { readable.close() } catch (_: Throwable) {}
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
            try { mediaPlayer?.release() } catch (_: Throwable) {}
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
                    try { exo.setWakeMode(C.WAKE_MODE_LOCAL) } catch (_: Throwable) {}
                }
                val listener = object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (nativePlayerDisposed || gen != sourceGeneration || activeExoPlayer !== exo) return
                        when (playbackState) {
                            Player.STATE_READY -> {
                                val durMs = try { exo.duration } catch (_: Throwable) { C.TIME_UNSET }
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
                } catch (_: Throwable) {
                }
            }
        } else {
            try {
                mediaPlayer?.start()
                attachVisualizerIfPossible()
            } catch (_: Throwable) {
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
                } catch (_: Throwable) {
                }
            }
        } else {
            try {
                if (mediaPlayer?.isPlaying == true) {
                    mediaPlayer?.pause()
                }
            } catch (_: Throwable) {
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
                } catch (_: Throwable) {
                }
            }
        } else {
            try {
                mediaPlayer?.stop()
            } catch (_: Throwable) {
            }
        }
        onPlayingStateChanged?.invoke(false)
    }

    override fun seekTo(seconds: Double) {
        currentPositionSeconds = seconds.coerceAtLeast(0.0)
        if (activeExoPlayer != null) {
            val targetMs = (currentPositionSeconds * 1000.0).roundToLong().coerceAtLeast(0L)
            AndroidViewHandle.runOnMainThread {
                try { activeExoPlayer?.seekTo(targetMs) } catch (_: Throwable) {}
            }
        } else {
            try {
                mediaPlayer?.seekTo((currentPositionSeconds * 1000.0).toInt())
            } catch (_: Throwable) {
            }
        }
        onTimeUpdate?.invoke(currentPositionSeconds)
    }

    override fun getCurrentTimeSeconds(): Double {
        if (activeExoPlayer != null && AndroidViewHandle.isOnMainThread()) {
            val posMs = try { activeExoPlayer?.currentPosition ?: -1L } catch (_: Throwable) { -1L }
            if (posMs >= 0L) {
                currentPositionSeconds = posMs / 1000.0
            }
            return currentPositionSeconds
        }
        val posMs = try {
            if (mediaPlayer?.isPlaying == true) mediaPlayer?.currentPosition ?: -1 else -1
        } catch (_: Throwable) {
            -1
        }
        if (posMs >= 0) {
            currentPositionSeconds = posMs / 1000.0
        }
        return currentPositionSeconds
    }

    override fun getDurationSeconds(): Double {
        if (!hasDurationOverride && activeExoPlayer != null && AndroidViewHandle.isOnMainThread()) {
            val durMs = try { activeExoPlayer?.duration ?: C.TIME_UNSET } catch (_: Throwable) { C.TIME_UNSET }
            if (durMs != C.TIME_UNSET && durMs > 0L) {
                durationSeconds = durMs / 1000.0
            }
            return durationSeconds
        }
        val durMs = try { mediaPlayer?.duration ?: -1 } catch (_: Throwable) { -1 }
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
                try { activeExoPlayer?.volume = this.volume } catch (_: Throwable) {}
            }
        }
        try {
            mediaPlayer?.setVolume(this.volume, this.volume)
        } catch (_: Throwable) {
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
        } catch (_: Throwable) {
        }
        mediaPlayer = null
    }
}
