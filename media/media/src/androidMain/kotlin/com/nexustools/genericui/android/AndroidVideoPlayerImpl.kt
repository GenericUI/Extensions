package com.nexustools.genericui.android

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.media.MediaFormat
import android.media.audiofx.Visualizer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.component.media.MediaTrackInfo
import com.nexustools.genericui.component.media.SubtitleTrackInfo
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.VideoFrameStallAction
import com.nexustools.genericui.ext.media.VideoFrameStallDetector
import com.nexustools.genericui.ext.media.system.SystemMediaFrameRingBuffer
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.nativeimpl.media.VideoPlayerNativeImpl
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceResolver
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.io.KNodeReadable
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private val catchLogger = NullLogger("genericui:media")

/**
 * Android `android.view.TextureView` + AndroidX Media3 [ExoPlayer] + `Visualizer`
 * implementation of [VideoPlayerNativeImpl], guarded by [VideoFrameStallDetector].
 */
@OptIn(UnstableApi::class)
class AndroidVideoPlayerImpl : AndroidBaseNativeImpl("android.view.TextureView", "video-player"), VideoPlayerNativeImpl<AndroidViewHandle> {

    private var sourceUrl: String = ""
    @Volatile
    private var transportSourceUrl: String = ""
    @Volatile
    private var timelineOriginIsSeekOffset: Boolean = false
    @Volatile
    private var timelineBaseOffsetSec: Double = 0.0
    @Volatile
    private var currentPositionSeconds: Double = 0.0
    @Volatile
    private var durationSeconds: Double = 0.0
    @Volatile
    private var playing: Boolean = false
    @Volatile
    private var isBufferingFlag: Boolean = false
    @Volatile
    private var volume: Float = 1f
    @Volatile
    private var muted: Boolean = false
    @Volatile
    private var playbackSpeed: Float = 1f
    private var resizeMode: VideoResizeMode = VideoResizeMode.FIT
    private var loopEnabled: Boolean = false
    private var antialiasingEnabled: Boolean = true
    private var keepScreenOnState: Boolean = true
    private var internalSubtitlesEnabledFlag: Boolean = false

    private val frameRingLock = Any()
    @Volatile
    private var offscreenFrameCaptureEnabled: Boolean = false
    private var offscreenRgbaRing = SystemMediaFrameRingBuffer(width = 16, height = 16, capacity = 3)
    private val frameVersionCounter = AtomicLong(0L)
    private val presentedFrameCounter = AtomicLong(0L)
    private var captureBitmap: Bitmap? = null
    private var captureArgbPixels: IntArray = IntArray(0)
    private var onBeforeFramePresentListener: ((Long, Double) -> Unit)? = null

    private val stallDetectorLock = Any()
    private val stallDetector = VideoFrameStallDetector()
    private val capturePostScheduled = AtomicBoolean(false)

    @Volatile
    private var nativePlayerDisposed: Boolean = false
    private var mediaReadyFlag: Boolean = false
    private var isPreparedFlag: Boolean = false
    private var isPreparingFlag: Boolean = false
    private var hasDurationOverride: Boolean = false
    private var sourceGeneration: Long = 0L
    @Volatile
    private var renderedFrameGeneration: Long = -1L

    private val positionPollHandler: Handler? by lazy {
        try { Looper.getMainLooper()?.let { Handler(it) } } catch (caughtEx1: Throwable) { if (caughtEx1 is CancellationException) throw caughtEx1; if (caughtEx1 is Error) throw caughtEx1; catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}"); null }
    }

    private val positionPollRunnable = object : Runnable {
        override fun run() {
            if (nativePlayerDisposed || !playing) return
            val player = activeExoPlayer ?: return
            val durMs = try { player.duration } catch (caughtEx2: Throwable) { if (caughtEx2 is CancellationException) throw caughtEx2; if (caughtEx2 is Error) throw caughtEx2; catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}"); C.TIME_UNSET }
            if (durMs != C.TIME_UNSET && durMs > 0L && !hasDurationOverride) {
                val newDur = durMs / 1000.0
                if (durationSeconds <= 0.0 || abs(newDur - durationSeconds) >= 0.5) {
                    durationSeconds = newDur
                    dispatchPlayerCallback { onDurationChanged?.invoke(newDur) }
                }
            }
            val posMs = try { player.currentPosition } catch (caughtEx3: Throwable) { if (caughtEx3 is CancellationException) throw caughtEx3; if (caughtEx3 is Error) throw caughtEx3; catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}"); -1L }
            if (posMs >= 0L) {
                val posSec = timelineBaseOffsetSec + (posMs / 1000.0)
                currentPositionSeconds = posSec
                dispatchPlayerCallback { onTimeUpdate?.invoke(posSec) }
            }
            val bufMs = try { player.bufferedPosition } catch (caughtEx4: Throwable) { if (caughtEx4 is CancellationException) throw caughtEx4; if (caughtEx4 is Error) throw caughtEx4; catchLogger.debug("Recovered exception: ${caughtEx4.message ?: caughtEx4}"); C.TIME_UNSET }
            if (bufMs != C.TIME_UNSET && bufMs > 0L) {
                val bufSec = timelineBaseOffsetSec + (bufMs / 1000.0)
                val prevEnd = bufferedRangesState.firstOrNull()?.second ?: -1.0
                if (abs(bufSec - prevEnd) >= 0.25) {
                    bufferedRangesState = listOf(0.0 to bufSec)
                    val ranges = bufferedRangesState
                    dispatchPlayerCallback { onBufferedRangesChanged?.invoke(ranges) }
                }
            }

            val stallAction = synchronized(stallDetectorLock) {
                stallDetector.evaluate(
                    nowElapsedMs = SystemClock.elapsedRealtime(),
                    currentPositionSec = currentPositionSeconds,
                    isPlaying = playing && (try { player.isPlaying } catch (caughtEx5: Throwable) { if (caughtEx5 is CancellationException) throw caughtEx5; if (caughtEx5 is Error) throw caughtEx5; catchLogger.debug("Recovered exception: ${caughtEx5.message ?: caughtEx5}"); false }),
                    isBuffering = isBufferingFlag,
                    hasVideoTrack = videoWidthPx > 0 && videoHeightPx > 0
                )
            }
            when (stallAction) {
                VideoFrameStallAction.STAGE_1_FLUSH -> {
                    val flushMs = ((currentPositionSeconds - timelineBaseOffsetSec).coerceAtLeast(0.0) * 1000.0)
                        .roundToLong()
                        .coerceAtLeast(0L)
                    try {
                        player.seekTo(flushMs)
                    } catch (caughtEx6: Throwable) {
                        if (caughtEx6 is CancellationException) throw caughtEx6
                        if (caughtEx6 is Error) throw caughtEx6
                        catchLogger.debug("Recovered exception: ${caughtEx6.message ?: caughtEx6}")
                    }
                }
                VideoFrameStallAction.STAGE_2_RECREATE -> {
                    val ctx = textureView?.context ?: AndroidViewHandle.activeContext
                    if (ctx != null && transportSourceUrl.isNotBlank() && !nativePlayerDisposed) {
                        openExoPlayerOnMainThread(ctx, transportSourceUrl, sourceGeneration)
                        return
                    }
                }
                VideoFrameStallAction.EXHAUSTED -> {
                    playing = false
                    try { player.playWhenReady = false } catch (caughtEx7: Throwable) { if (caughtEx7 is CancellationException) throw caughtEx7; if (caughtEx7 is Error) throw caughtEx7; catchLogger.debug("Recovered exception: ${caughtEx7.message ?: caughtEx7}") }
                    stopPositionPolling()
                    syncWakeLockState()
                    dispatchPlayerCallback {
                        onPlayingStateChanged?.invoke(false)
                        onError?.invoke("Android ExoPlayer video frames stalled while audio continued")
                    }
                    return
                }
                VideoFrameStallAction.NONE -> {}
            }

            if (!nativePlayerDisposed && playing) {
                positionPollHandler?.postDelayed(this, 250L)
            }
        }
    }

    private fun startPositionPolling() {
        val h = positionPollHandler ?: return
        h.removeCallbacks(positionPollRunnable)
        if (!nativePlayerDisposed && playing) {
            synchronized(stallDetectorLock) {
                stallDetector.onPlaybackResumed(SystemClock.elapsedRealtime(), currentPositionSeconds)
            }
            h.postDelayed(positionPollRunnable, 250L)
        }
    }

    private fun stopPositionPolling() {
        positionPollHandler?.removeCallbacks(positionPollRunnable)
    }

    private fun dispatchPlayerCallback(block: () -> Unit) {
        if (GenericUI.activeFactory != null &&
            GenericUiThreading.isSplitThreadingEnabled &&
            !GenericUiThreading.isOnLogicThread()
        ) {
            GenericUiThreading.postToLogic(block)
        } else {
            block()
        }
    }

    @Volatile
    private var bufferedRangesState: List<Pair<Double, Double>> = emptyList()
    private val audioTracks = mutableListOf<MediaTrackInfo>()
    private val exoAudioTrackMappings = mutableListOf<Pair<TrackGroup, Int>>()
    private val subtitles = mutableListOf<SubtitleTrackInfo>()
    private val exoSubtitleTrackMappings = mutableListOf<Pair<TrackGroup, Int>>()
    private var selectedAudioTrackId: String? = null
    private var activeSubtitleTrackId: String? = null
    private var attachedAnalyzer: AudioAnalyzer? = null
    private var activeExoPlayer: ExoPlayer? = null
    private var activeReadableDataSource: KNodeReadableDataSource? = null
    private var activePlayerListener: Player.Listener? = null
    private var visualizer: Visualizer? = null
    private var textureView: TextureView? = null
    private var staleFrameCoverView: View? = null
    private var retainedSurfaceTexture: SurfaceTexture? = null
    private var managedVideoSurface: Surface? = null
    private var activePlayerAttachedToRealSurface: Boolean = false
    private var surfaceWaitFallbackRunnable: Runnable? = null
    var deferOpenUntilSurfaceAvailableOverride: Boolean? = null
    private var pendingSourceUrl: String = ""
    private var videoWidthPx: Int = 0
    private var videoHeightPx: Int = 0

    fun hasRetainedSurfaceTexture(): Boolean =
        retainedSurfaceTexture != null &&
            !(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && retainedSurfaceTexture?.isReleased == true)

    fun hasPendingSourceWaitingForSurface(): Boolean =
        pendingSourceUrl.isNotBlank() && activeExoPlayer == null

    fun isActivePlayerAttachedToRealSurface(): Boolean = activePlayerAttachedToRealSurface

    private fun shouldDeferOpenUntilSurfaceAvailable(): Boolean =
        deferOpenUntilSurfaceAvailableOverride ?: true

    private fun cancelSurfaceWaitFallback() {
        val pending = surfaceWaitFallbackRunnable ?: return
        surfaceWaitFallbackRunnable = null
        positionPollHandler?.removeCallbacks(pending)
    }

    fun getTextureView(): TextureView? = textureView

    fun getStaleFrameCoverView(): View? = staleFrameCoverView

    fun markFirstFrameRenderedForCurrentGeneration() {
        onFirstFrameForGeneration(sourceGeneration)
    }

    private fun setStaleFrameCoveredOnMainThread(covered: Boolean) {
        staleFrameCoverView?.visibility = if (covered) View.VISIBLE else View.GONE
        textureView?.let { tv ->
            if (covered) {
                AndroidTextureBackdropSnapshotCache.setCaptureSuppressed(tv, true)
                AndroidTextureBackdropSnapshotCache.invalidate(tv)
            } else {
                AndroidTextureBackdropSnapshotCache.setCaptureSuppressed(tv, false)
            }
        }
    }

    private fun isSurfaceTextureUsable(st: SurfaceTexture?): Boolean =
        st != null && !(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && st.isReleased)

    private fun ensureManagedSurfaceFor(st: SurfaceTexture): Surface? {
        if (!isSurfaceTextureUsable(st)) return null
        val existing = managedVideoSurface
        if (retainedSurfaceTexture === st && existing != null && existing.isValid) {
            return existing
        }
        releaseManagedSurfaceOnly()
        retainedSurfaceTexture = st
        val created = try {
            Surface(st)
        } catch (caughtEx8: Throwable) {
            if (caughtEx8 is CancellationException) throw caughtEx8
            if (caughtEx8 is Error) throw caughtEx8
            catchLogger.debug("Recovered exception: ${caughtEx8.message ?: caughtEx8}")
            null
        }
        managedVideoSurface = created
        return created
    }

    private fun releaseManagedSurfaceOnly() {
        val old = managedVideoSurface
        managedVideoSurface = null
        if (old != null) {
            try { old.release() } catch (caughtEx9: Throwable) { if (caughtEx9 is CancellationException) throw caughtEx9; if (caughtEx9 is Error) throw caughtEx9; catchLogger.debug("Recovered exception: ${caughtEx9.message ?: caughtEx9}") }
        }
    }

    private var onTimeUpdate: ((Double) -> Unit)? = null
    private var onDurationChanged: ((Double) -> Unit)? = null
    private var onEnded: (() -> Unit)? = null
    private var onBufferingChanged: ((Boolean) -> Unit)? = null
    private var onError: ((String) -> Unit)? = null
    private var onPlayingStateChanged: ((Boolean) -> Unit)? = null
    private var onBufferingStateChanged: ((Boolean) -> Unit)? = null
    private var onBufferedRangesChanged: ((List<Pair<Double, Double>>) -> Unit)? = null
    private var onTracksChanged: (() -> Unit)? = null
    private var onMediaReadyListener: (() -> Unit)? = null

    override fun shouldApplyBaseBackgroundDrawable(): Boolean = false

    private fun computeVideoBounds(innerW: Int, innerH: Int): Pair<Int, Int> {
        if (innerW <= 0 || innerH <= 0) return 0 to 0
        val vw = videoWidthPx
        val vh = videoHeightPx
        if (vw <= 0 || vh <= 0) {
            return if (sourceUrl.isBlank()) (0 to 0) else (innerW to innerH)
        }
        return when (resizeMode) {
            VideoResizeMode.STRETCH -> innerW to innerH
            VideoResizeMode.FIT -> {
                val scale = minOf(innerW.toFloat() / vw.toFloat(), innerH.toFloat() / vh.toFloat())
                (vw * scale).roundToInt().coerceIn(0, innerW) to
                    (vh * scale).roundToInt().coerceIn(0, innerH)
            }
            VideoResizeMode.FILL -> {
                val scale = maxOf(innerW.toFloat() / vw.toFloat(), innerH.toFloat() / vh.toFloat())
                (vw * scale).roundToInt().coerceAtLeast(innerW) to
                    (vh * scale).roundToInt().coerceAtLeast(innerH)
            }
        }
    }

    override fun createDefaultAndroidView(context: Context): View? {
        val tv = TextureView(context).apply {
            isOpaque = true
            visibility = View.VISIBLE
        }
        val cover = View(context).apply {
            setBackgroundColor(Color.BLACK)
            isClickable = false
            isFocusable = false
            visibility = if (renderedFrameGeneration == sourceGeneration && sourceUrl.isNotBlank()) View.GONE else View.VISIBLE
        }
        staleFrameCoverView = cover
        val saved = retainedSurfaceTexture
        if (isSurfaceTextureUsable(saved) && saved != null) {
            try {
                if (tv.surfaceTexture !== saved) {
                    tv.setSurfaceTexture(saved)
                }
            } catch (caughtEx10: Throwable) {
                if (caughtEx10 is CancellationException) throw caughtEx10
                if (caughtEx10 is Error) throw caughtEx10
                catchLogger.debug("Recovered exception: ${caughtEx10.message ?: caughtEx10}")
            }
        }
        tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                cancelSurfaceWaitFallback()
                val surface = ensureManagedSurfaceFor(st)
                val player = activeExoPlayer
                val urlToOpen = pendingSourceUrl.ifBlank { transportSourceUrl }
                if (player != null && surface != null) {
                    if (!activePlayerAttachedToRealSurface &&
                        !nativePlayerDisposed &&
                        urlToOpen.isNotBlank()
                    ) {
                        val posMs = try { player.currentPosition } catch (caughtEx11: Throwable) { if (caughtEx11 is CancellationException) throw caughtEx11; if (caughtEx11 is Error) throw caughtEx11; catchLogger.debug("Recovered exception: ${caughtEx11.message ?: caughtEx11}"); -1L }
                        if (posMs >= 0L) {
                            currentPositionSeconds = timelineBaseOffsetSec + (posMs / 1000.0)
                        }
                        openExoPlayerOnMainThread(tv.context, urlToOpen, sourceGeneration)
                        return
                    }
                    try {
                        player.setVideoSurface(surface)
                        activePlayerAttachedToRealSurface = true
                    } catch (caughtEx12: Throwable) {
                        if (caughtEx12 is CancellationException) throw caughtEx12
                        if (caughtEx12 is Error) throw caughtEx12
                        catchLogger.debug("Recovered exception: ${caughtEx12.message ?: caughtEx12}")
                    }
                }
                if (!nativePlayerDisposed &&
                    urlToOpen.isNotBlank() &&
                    activeExoPlayer == null &&
                    !isPreparingFlag
                ) {
                    openExoPlayerOnMainThread(tv.context, urlToOpen, sourceGeneration)
                }
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {}

            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                if (nativePlayerDisposed || sourceUrl.isBlank()) {
                    releaseExoPlayerOnly()
                    releaseManagedSurfaceOnly()
                    retainedSurfaceTexture = null
                    return true
                }
                retainedSurfaceTexture = st
                return false
            }

            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
                onNativeVideoFramePresented()
            }
        }
        textureView = tv
        val container = object : FrameLayout(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val wMode = MeasureSpec.getMode(widthMeasureSpec)
                val wSize = MeasureSpec.getSize(widthMeasureSpec)
                val hMode = MeasureSpec.getMode(heightMeasureSpec)
                val hSize = MeasureSpec.getSize(heightMeasureSpec)
                val padH = paddingLeft + paddingRight
                val padV = paddingTop + paddingBottom

                val resolvedW = when (wMode) {
                    MeasureSpec.EXACTLY -> wSize
                    MeasureSpec.AT_MOST -> wSize
                    else -> if (videoWidthPx > 0) videoWidthPx + padH else padH
                }
                val aspectH = if (videoWidthPx > 0 && videoHeightPx > 0) {
                    ((resolvedW - padH).coerceAtLeast(0) * (videoHeightPx.toFloat() / videoWidthPx.toFloat())).roundToInt() + padV
                } else {
                    ((resolvedW - padH).coerceAtLeast(0) * (9f / 16f)).roundToInt() + padV
                }
                val resolvedH = when (hMode) {
                    MeasureSpec.EXACTLY -> hSize
                    MeasureSpec.AT_MOST -> aspectH.coerceAtMost(hSize)
                    else -> aspectH
                }

                val innerW = (resolvedW - padH).coerceAtLeast(0)
                val innerH = (resolvedH - padV).coerceAtLeast(0)
                val (targetW, targetH) = computeVideoBounds(innerW, innerH)
                tv.measure(
                    MeasureSpec.makeMeasureSpec(targetW, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(targetH, MeasureSpec.EXACTLY)
                )
                cover.measure(
                    MeasureSpec.makeMeasureSpec(resolvedW, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(resolvedH, MeasureSpec.EXACTLY)
                )
                setMeasuredDimension(
                    resolveSize(resolvedW, widthMeasureSpec),
                    resolveSize(resolvedH, heightMeasureSpec)
                )
            }

            override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
                val innerW = ((right - left) - paddingLeft - paddingRight).coerceAtLeast(0)
                val innerH = ((bottom - top) - paddingTop - paddingBottom).coerceAtLeast(0)
                val (targetW, targetH) = computeVideoBounds(innerW, innerH)
                val childLeft = paddingLeft + ((innerW - targetW) / 2)
                val childTop = paddingTop + ((innerH - targetH) / 2)
                tv.layout(childLeft, childTop, childLeft + targetW, childTop + targetH)
                cover.layout(0, 0, right - left, bottom - top)
            }
        }.apply {
            setBackgroundColor(Color.BLACK)
            clipChildren = true
            clipToPadding = true
            clipToOutline = true
        }
        container.addView(
            tv,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
        )
        container.addView(
            cover,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        return container
    }

    init {
        nativeWidget.attributes["antialiasing"] = "true"
        nativeWidget.attributes["keepScreenOn"] = "true"
    }

    private fun onNativeVideoFramePresented() {
        val frameIdx = presentedFrameCounter.incrementAndGet()
        synchronized(stallDetectorLock) {
            stallDetector.onVideoFramePresented(SystemClock.elapsedRealtime(), currentPositionSeconds)
        }
        if (offscreenFrameCaptureEnabled) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                textureView?.let { captureTextureViewFrame(it, frameIdx) }
            } else if (capturePostScheduled.compareAndSet(false, true)) {
                positionPollHandler?.post {
                    capturePostScheduled.set(false)
                    if (!nativePlayerDisposed && offscreenFrameCaptureEnabled) {
                        textureView?.let { captureTextureViewFrame(it, frameIdx) }
                    }
                }
            }
        }
    }

    private fun syncWakeLockState() {
        val active = !nativePlayerDisposed && keepScreenOnState && playing
        AndroidViewHandle.runOnMainThread {
            try {
                nativeWidget.androidView?.keepScreenOn = active
                textureView?.keepScreenOn = active
            } catch (caughtEx13: Throwable) {
                if (caughtEx13 is CancellationException) throw caughtEx13
                if (caughtEx13 is Error) throw caughtEx13
                catchLogger.debug("Recovered exception: ${caughtEx13.message ?: caughtEx13}")
            }
        }
    }

    private fun applyVolumeAndSpeedToPlayer(player: ExoPlayer?) {
        val exo = player ?: return
        val effectiveVol = if (muted) 0f else volume
        try { exo.volume = effectiveVol } catch (caughtEx14: Throwable) { if (caughtEx14 is CancellationException) throw caughtEx14; if (caughtEx14 is Error) throw caughtEx14; catchLogger.debug("Recovered exception: ${caughtEx14.message ?: caughtEx14}") }
        try { exo.playbackParameters = PlaybackParameters(playbackSpeed) } catch (caughtEx15: Throwable) { if (caughtEx15 is CancellationException) throw caughtEx15; if (caughtEx15 is Error) throw caughtEx15; catchLogger.debug("Recovered exception: ${caughtEx15.message ?: caughtEx15}") }
    }

    private fun applyTrackSelectionParametersToPlayer(player: ExoPlayer?) {
        val exo = player ?: return
        try {
            val builder = exo.trackSelectionParameters.buildUpon()
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !internalSubtitlesEnabledFlag)
            val audioTarget = selectedAudioTrackId
            if (audioTarget != null) {
                val idx = resolveAudioMappingIndex(audioTarget)
                val mapping = idx?.let { exoAudioTrackMappings.getOrNull(it) }
                if (mapping != null) {
                    builder.clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                    builder.addOverride(TrackSelectionOverride(mapping.first, mapping.second))
                }
            }
            val subTarget = activeSubtitleTrackId
            if (internalSubtitlesEnabledFlag && subTarget != null) {
                val idx = resolveSubtitleMappingIndex(subTarget)
                val mapping = idx?.let { exoSubtitleTrackMappings.getOrNull(it) }
                if (mapping != null) {
                    builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    builder.addOverride(TrackSelectionOverride(mapping.first, mapping.second))
                }
            }
            exo.trackSelectionParameters = builder.build()
        } catch (caughtEx16: Throwable) {
            if (caughtEx16 is CancellationException) throw caughtEx16
            if (caughtEx16 is Error) throw caughtEx16
            catchLogger.debug("Recovered exception: ${caughtEx16.message ?: caughtEx16}")
        }
    }

    private fun resolveAudioMappingIndex(trackId: String): Int? {
        if (trackId.startsWith("index:")) {
            return trackId.removePrefix("index:").toIntOrNull()
        }
        val ord = audioTracks.indexOfFirst { it.id == trackId }
        return if (ord >= 0) ord else trackId.toIntOrNull()
    }

    private fun resolveSubtitleMappingIndex(trackId: String): Int? {
        if (trackId.startsWith("index:")) {
            return trackId.removePrefix("index:").toIntOrNull()
        }
        val ord = subtitles.indexOfFirst { it.id == trackId }
        return if (ord >= 0) ord else trackId.toIntOrNull()
    }

    private fun attachVisualizerIfPossible(explicitSessionId: Int = C.AUDIO_SESSION_ID_UNSET) {
        val activeAnalyzer = attachedAnalyzer ?: run {
            releaseVisualizer()
            return
        }
        val ctx = textureView?.context ?: AndroidViewHandle.activeContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            ctx != null &&
            ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) {
            releaseVisualizer()
            return
        }
        val sessionId = if (explicitSessionId != C.AUDIO_SESSION_ID_UNSET && explicitSessionId > 0) {
            explicitSessionId
        } else {
            try { activeExoPlayer?.audioSessionId ?: 0 } catch (caughtEx17: Throwable) { if (caughtEx17 is CancellationException) throw caughtEx17; if (caughtEx17 is Error) throw caughtEx17; catchLogger.debug("Recovered exception: ${caughtEx17.message ?: caughtEx17}"); 0 }
        }
        if (sessionId <= 0) return
        try {
            releaseVisualizer()
            val viz = Visualizer(sessionId)
            val range = Visualizer.getCaptureSizeRange()
            viz.captureSize = activeAnalyzer.fftSize.coerceIn(range[0], range[1])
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
                        attachedAnalyzer?.pushPcmSamples(floats, channels = 1)
                    }

                    override fun onFftDataCapture(
                        visualizer: Visualizer?,
                        fft: ByteArray?,
                        samplingRate: Int
                    ) {}
                },
                Visualizer.getMaxCaptureRate() / 2,
                true,
                false
            )
            viz.enabled = true
            visualizer = viz
        } catch (caughtEx18: Throwable) {
            if (caughtEx18 is CancellationException) throw caughtEx18
            if (caughtEx18 is Error) throw caughtEx18
            catchLogger.debug("Recovered exception: ${caughtEx18.message ?: caughtEx18}")
        }
    }

    private fun releaseVisualizer() {
        try {
            visualizer?.enabled = false
            visualizer?.release()
        } catch (caughtEx19: Throwable) {
            if (caughtEx19 is CancellationException) throw caughtEx19
            if (caughtEx19 is Error) throw caughtEx19
            catchLogger.debug("Recovered exception: ${caughtEx19.message ?: caughtEx19}")
        }
        visualizer = null
    }

    private fun releaseExoPlayerOnly() {
        cancelSurfaceWaitFallback()
        activePlayerAttachedToRealSurface = false
        stopPositionPolling()
        releaseVisualizer()
        val old = activeExoPlayer
        activeExoPlayer = null
        val oldListener = activePlayerListener
        activePlayerListener = null
        isPreparedFlag = false
        isPreparingFlag = false
        isBufferingFlag = false
        exoAudioTrackMappings.clear()
        exoSubtitleTrackMappings.clear()
        if (old != null) {
            if (oldListener != null) {
                try { old.removeListener(oldListener) } catch (caughtEx20: Throwable) { if (caughtEx20 is CancellationException) throw caughtEx20; if (caughtEx20 is Error) throw caughtEx20; catchLogger.debug("Recovered exception: ${caughtEx20.message ?: caughtEx20}") }
            }
            try { old.clearVideoSurface() } catch (caughtEx21: Throwable) { if (caughtEx21 is CancellationException) throw caughtEx21; if (caughtEx21 is Error) throw caughtEx21; catchLogger.debug("Recovered exception: ${caughtEx21.message ?: caughtEx21}") }
            try { old.stop() } catch (caughtEx22: Throwable) { if (caughtEx22 is CancellationException) throw caughtEx22; if (caughtEx22 is Error) throw caughtEx22; catchLogger.debug("Recovered exception: ${caughtEx22.message ?: caughtEx22}") }
            try { old.release() } catch (caughtEx23: Throwable) { if (caughtEx23 is CancellationException) throw caughtEx23; if (caughtEx23 is Error) throw caughtEx23; catchLogger.debug("Recovered exception: ${caughtEx23.message ?: caughtEx23}") }
        }
    }

    private fun openExoPlayerOnMainThread(
        context: Context,
        url: String,
        generation: Long,
        allowWithoutSurface: Boolean = false
    ) {
        if (nativePlayerDisposed || url.isBlank() || generation != sourceGeneration) {
            return
        }
        val tv = textureView
        if (tv == null) {
            pendingSourceUrl = url
            return
        }
        val currentSt = tv.surfaceTexture?.takeIf { isSurfaceTextureUsable(it) }
            ?: retainedSurfaceTexture?.takeIf { isSurfaceTextureUsable(it) }
        if (currentSt == null && !allowWithoutSurface && shouldDeferOpenUntilSurfaceAvailable()) {
            pendingSourceUrl = url
            isPreparingFlag = false
            try {
                tv.visibility = View.VISIBLE
                tv.invalidate()
            } catch (caughtEx24: Throwable) {
                if (caughtEx24 is CancellationException) throw caughtEx24
                if (caughtEx24 is Error) throw caughtEx24
                catchLogger.debug("Recovered exception: ${caughtEx24.message ?: caughtEx24}")
            }
            cancelSurfaceWaitFallback()
            val fallback = Runnable {
                surfaceWaitFallbackRunnable = null
                if (nativePlayerDisposed || generation != sourceGeneration || activeExoPlayer != null) return@Runnable
                val latestTv = textureView ?: return@Runnable
                val latestSt = latestTv.surfaceTexture?.takeIf { isSurfaceTextureUsable(it) }
                    ?: retainedSurfaceTexture?.takeIf { isSurfaceTextureUsable(it) }
                if (latestSt != null) {
                    openExoPlayerOnMainThread(latestTv.context, url, generation, allowWithoutSurface = false)
                } else if (latestTv.windowVisibility != View.VISIBLE) {
                    // Headless / screen-off cold start: allow audio-only startup;
                    // onSurfaceTextureAvailable will cleanly recreate ExoPlayer on the real surface when visible.
                    openExoPlayerOnMainThread(latestTv.context, url, generation, allowWithoutSurface = true)
                }
            }
            surfaceWaitFallbackRunnable = fallback
            positionPollHandler?.postDelayed(fallback, 2_000L)
            return
        }
        cancelSurfaceWaitFallback()

        releaseExoPlayerOnly()
        isPreparingFlag = true
        pendingSourceUrl = ""
        try {
            val renderersFactory = DefaultRenderersFactory(context)
                .setEnableDecoderFallback(true)
            val loadControl = DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    15_000,
                    50_000,
                    1_500,
                    3_000
                )
                .build()
            val httpFactory = DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(10_000)
                .setReadTimeoutMs(30_000)
            val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
            val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)

            val player = ExoPlayer.Builder(context, renderersFactory)
                .setLoadControl(loadControl)
                .setMediaSourceFactory(mediaSourceFactory)
                .build()

            activeExoPlayer = player
            player.repeatMode = if (loopEnabled) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            applyVolumeAndSpeedToPlayer(player)
            applyTrackSelectionParametersToPlayer(player)
            var attachedRealSurface = false
            if (currentSt != null) {
                ensureManagedSurfaceFor(currentSt)?.let { surface ->
                    player.setVideoSurface(surface)
                    attachedRealSurface = true
                }
            }
            activePlayerAttachedToRealSurface = attachedRealSurface
            player.setVideoFrameMetadataListener(object : VideoFrameMetadataListener {
                override fun onVideoFrameAboutToBeRendered(
                    presentationTimeUs: Long,
                    releaseTimeNs: Long,
                    format: Format,
                    mediaFormat: MediaFormat?
                ) {
                    if (!nativePlayerDisposed &&
                        generation == sourceGeneration &&
                        activeExoPlayer === player &&
                        activePlayerAttachedToRealSurface
                    ) {
                        onFirstFrameForGeneration(generation)
                        onNativeVideoFramePresented()
                    }
                }
            })

            val listener = object : Player.Listener {
                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (nativePlayerDisposed || generation != sourceGeneration || activeExoPlayer !== player) return
                    val w = videoSize.width
                    val h = videoSize.height
                    if (w > 0 && h > 0 && (w != videoWidthPx || h != videoHeightPx)) {
                        videoWidthPx = w
                        videoHeightPx = h
                        AndroidViewHandle.runOnMainThread {
                            nativeWidget.androidView?.requestLayout()
                        }
                    }
                }

                override fun onRenderedFirstFrame() {
                    if (!nativePlayerDisposed &&
                        generation == sourceGeneration &&
                        activeExoPlayer === player &&
                        activePlayerAttachedToRealSurface
                    ) {
                        onFirstFrameForGeneration(generation)
                        onNativeVideoFramePresented()
                    }
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (nativePlayerDisposed || generation != sourceGeneration || activeExoPlayer !== player) return
                    when (playbackState) {
                        Player.STATE_BUFFERING -> {
                            isBufferingFlag = true
                            dispatchPlayerCallback {
                                onBufferingChanged?.invoke(true)
                                onBufferingStateChanged?.invoke(true)
                            }
                        }
                        Player.STATE_READY -> {
                            isBufferingFlag = false
                            isPreparingFlag = false
                            val firstPrepared = !isPreparedFlag
                            isPreparedFlag = true
                            dispatchPlayerCallback {
                                onBufferingChanged?.invoke(false)
                                onBufferingStateChanged?.invoke(false)
                            }
                            val durMs = try { player.duration } catch (caughtEx25: Throwable) { if (caughtEx25 is CancellationException) throw caughtEx25; if (caughtEx25 is Error) throw caughtEx25; catchLogger.debug("Recovered exception: ${caughtEx25.message ?: caughtEx25}"); C.TIME_UNSET }
                            if (durMs != C.TIME_UNSET && durMs > 0L && !hasDurationOverride) {
                                durationSeconds = durMs / 1000.0
                                val reportedDur = durationSeconds
                                dispatchPlayerCallback { onDurationChanged?.invoke(reportedDur) }
                            }
                            if (firstPrepared) {
                                attachVisualizerIfPossible()
                                mediaReadyFlag = true
                                dispatchPlayerCallback { onMediaReadyListener?.invoke() }
                            }
                            if (playing) {
                                startPositionPolling()
                            } else {
                                stopPositionPolling()
                            }
                        }
                        Player.STATE_ENDED -> {
                            isBufferingFlag = false
                            if (!loopEnabled) {
                                playing = false
                                stopPositionPolling()
                                syncWakeLockState()
                                dispatchPlayerCallback {
                                    onBufferingChanged?.invoke(false)
                                    onBufferingStateChanged?.invoke(false)
                                    onPlayingStateChanged?.invoke(false)
                                    onEnded?.invoke()
                                }
                            }
                        }
                        else -> {}
                    }
                }

                override fun onAudioSessionIdChanged(audioSessionId: Int) {
                    if (nativePlayerDisposed || activeExoPlayer !== player) return
                    attachVisualizerIfPossible(audioSessionId)
                }

                override fun onTracksChanged(tracks: Tracks) {
                    if (nativePlayerDisposed || generation != sourceGeneration || activeExoPlayer !== player) return
                    extractTrackInfoFromExoTracks(tracks)
                }

                override fun onPlayerError(error: PlaybackException) {
                    if (nativePlayerDisposed || generation != sourceGeneration || activeExoPlayer !== player) return
                    playing = false
                    isBufferingFlag = false
                    isPreparedFlag = false
                    isPreparingFlag = false
                    stopPositionPolling()
                    syncWakeLockState()
                    if (renderedFrameGeneration != generation) {
                        AndroidViewHandle.runOnMainThread {
                            setStaleFrameCoveredOnMainThread(true)
                        }
                    }
                    dispatchPlayerCallback {
                        onBufferingChanged?.invoke(false)
                        onBufferingStateChanged?.invoke(false)
                        onPlayingStateChanged?.invoke(false)
                        onError?.invoke("Android ExoPlayer error (${error.errorCodeName}): ${error.message ?: "playback failed"}")
                    }
                }
            }
            activePlayerListener = listener
            player.addListener(listener)

            val activeDs = activeReadableDataSource?.takeIf { it.sourceUri.toString() == url }
            val initialSeekMs = if (timelineOriginIsSeekOffset) {
                0L
            } else {
                (currentPositionSeconds * 1000.0).roundToLong().coerceAtLeast(0L)
            }
            if (activeDs != null) {
                val progressiveSource = activeDs.createProgressiveMediaSource()
                if (initialSeekMs > 0L) {
                    player.setMediaSource(progressiveSource, initialSeekMs)
                } else {
                    player.setMediaSource(progressiveSource)
                }
            } else {
                val uri = if (url.startsWith("/")) Uri.fromFile(java.io.File(url)) else Uri.parse(url)
                val mediaItem = MediaItem.fromUri(uri)
                if (initialSeekMs > 0L) {
                    player.setMediaItem(mediaItem, initialSeekMs)
                } else {
                    player.setMediaItem(mediaItem)
                }
            }
            player.playWhenReady = playing
            player.prepare()
            if (playing) {
                startPositionPolling()
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (t is Error) throw t
            isPreparingFlag = false
            isPreparedFlag = false
            isBufferingFlag = false
            releaseExoPlayerOnly()
            playing = false
            syncWakeLockState()
            dispatchPlayerCallback {
                onPlayingStateChanged?.invoke(false)
                onError?.invoke("Android ExoPlayer failed to open source: ${t.message ?: t::class.simpleName}")
            }
        }
    }

    internal fun onFirstFrameForGeneration(generation: Long) {
        if (nativePlayerDisposed || generation != sourceGeneration) return
        if (renderedFrameGeneration != generation) {
            renderedFrameGeneration = generation
            AndroidViewHandle.runOnMainThread {
                if (!nativePlayerDisposed && renderedFrameGeneration == sourceGeneration) {
                    setStaleFrameCoveredOnMainThread(false)
                }
            }
        }
    }

    private fun releaseActiveReadableDataSource() {
        val prev = activeReadableDataSource
        activeReadableDataSource = null
        prev?.releaseStream()
    }

    private fun prepareSourceCommon(
        logicalSource: String,
        transportUrl: String,
        effectiveOptions: MediaSourceOptions
    ) {
        val gen = ++sourceGeneration
        renderedFrameGeneration = -1L
        sourceUrl = logicalSource
        transportSourceUrl = transportUrl
        pendingSourceUrl = transportUrl
        mediaReadyFlag = logicalSource.isNotBlank() || transportUrl.isNotBlank()
        isPreparedFlag = false
        isPreparingFlag = false
        isBufferingFlag = false
        selectedAudioTrackId = null
        activeSubtitleTrackId = null
        stopPositionPolling()
        synchronized(stallDetectorLock) {
            stallDetector.reset()
        }
        val targetSeek = effectiveOptions.seekOffsetSeconds.coerceAtLeast(0.0)
        val originIsSeek = effectiveOptions.timelineOriginIsSeekOffset
        timelineOriginIsSeekOffset = originIsSeek
        timelineBaseOffsetSec = if (originIsSeek) targetSeek else 0.0
        currentPositionSeconds = targetSeek
        nativeWidget.attributes["src"] = logicalSource
        videoWidthPx = 0
        videoHeightPx = 0
        val durOverride = effectiveOptions.durationOverrideSeconds
        hasDurationOverride = durOverride != null

        if (durOverride != null) {
            durationSeconds = durOverride
            dispatchPlayerCallback { onDurationChanged?.invoke(durationSeconds) }
        }

        AndroidViewHandle.runOnMainThread {
            ensureAndroidView()
            setStaleFrameCoveredOnMainThread(true)
            releaseExoPlayerOnly()
            val tv = textureView ?: return@runOnMainThread
            try {
                tv.visibility = View.VISIBLE
                nativeWidget.androidView?.requestLayout()
            } catch (caughtEx26: Throwable) {
                if (caughtEx26 is CancellationException) throw caughtEx26
                if (caughtEx26 is Error) throw caughtEx26
                catchLogger.debug("Recovered exception: ${caughtEx26.message ?: caughtEx26}")
            }
            if (transportUrl.isNotBlank()) {
                openExoPlayerOnMainThread(tv.context, transportUrl, gen)
            } else {
                pendingSourceUrl = ""
            }
        }

        if (mediaReadyFlag) {
            dispatchPlayerCallback { onMediaReadyListener?.invoke() }
        }
        updateBufferedHorizon(currentPositionSeconds)
    }

    override fun setSource(url: String, options: MediaSourceOptions) {
        releaseActiveReadableDataSource()
        val resolved = MediaExtension.resolveMediaSource(url, options)
        val effectiveUrl = resolved.resolvedUrl.orEmpty()
        prepareSourceCommon(url, effectiveUrl, resolved.options)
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
                    try { readable.close() } catch (caughtEx27: Throwable) { if (caughtEx27 is CancellationException) throw caughtEx27; if (caughtEx27 is Error) throw caughtEx27; catchLogger.debug("Recovered exception: ${caughtEx27.message ?: caughtEx27}") }
                    return@runOnLogicAsync
                }
                setSourceReadable(readable, mimeType = null, contentLength = null, options = options)
            } else {
                dispatchPlayerCallback {
                    onError?.invoke("Resource media unavailable: ${resId.canonicalRelativePath}")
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
        releaseActiveReadableDataSource()
        val ds = KNodeReadableDataSource(
            readable = readable,
            mimeType = mimeType,
            contentLength = contentLength
        )
        activeReadableDataSource = ds
        val streamUrl = ds.sourceUri.toString()
        prepareSourceCommon(streamUrl, streamUrl, options)
    }

    private fun extractTrackInfoFromExoTracks(tracks: Tracks) {
        audioTracks.clear()
        exoAudioTrackMappings.clear()
        subtitles.clear()
        exoSubtitleTrackMappings.clear()

        var audioIdx = 0
        var subIdx = 0
        for (group in tracks.groups) {
            when (group.type) {
                C.TRACK_TYPE_AUDIO -> {
                    for (i in 0 until group.length) {
                        val format = group.getTrackFormat(i)
                        val lang = format.language?.takeIf { it.isNotBlank() } ?: "und"
                        val label = format.label?.takeIf { it.isNotBlank() }
                            ?: "Audio ${audioIdx + 1}"
                        val id = "index:$audioIdx"
                        exoAudioTrackMappings.add(group.mediaTrackGroup to i)
                        audioTracks.add(
                            MediaTrackInfo(
                                id = id,
                                label = label,
                                language = lang,
                                isDefault = (format.selectionFlags and C.SELECTION_FLAG_DEFAULT) != 0 || audioIdx == 0,
                                isSelected = group.isTrackSelected(i)
                            )
                        )
                        audioIdx += 1
                    }
                }
                C.TRACK_TYPE_TEXT -> {
                    for (i in 0 until group.length) {
                        val format = group.getTrackFormat(i)
                        val lang = format.language?.takeIf { it.isNotBlank() } ?: "en"
                        val label = format.label?.takeIf { it.isNotBlank() }
                            ?: "Subtitle ${subIdx + 1}"
                        val id = "index:$subIdx"
                        exoSubtitleTrackMappings.add(group.mediaTrackGroup to i)
                        subtitles.add(
                            SubtitleTrackInfo(
                                id = id,
                                label = label,
                                language = lang,
                                isSelected = group.isTrackSelected(i)
                            )
                        )
                        subIdx += 1
                    }
                }
            }
        }
        if (audioTracks.isNotEmpty() || subtitles.isNotEmpty()) {
            dispatchPlayerCallback { onTracksChanged?.invoke() }
        }
    }

    override fun play() {
        playing = true
        AndroidViewHandle.runOnMainThread {
            try {
                val tv = textureView
                tv?.visibility = View.VISIBLE
                val player = activeExoPlayer
                if (player != null && player.playbackState != Player.STATE_IDLE && player.playerError == null) {
                    applyVolumeAndSpeedToPlayer(player)
                    player.playWhenReady = true
                    player.play()
                    attachVisualizerIfPossible()
                    startPositionPolling()
                } else if (transportSourceUrl.isNotBlank() && !isPreparingFlag && tv != null) {
                    openExoPlayerOnMainThread(tv.context, transportSourceUrl, sourceGeneration)
                }
            } catch (caughtEx28: Throwable) {
                if (caughtEx28 is CancellationException) throw caughtEx28
                if (caughtEx28 is Error) throw caughtEx28
                catchLogger.debug("Recovered exception: ${caughtEx28.message ?: caughtEx28}")
            }
        }
        syncWakeLockState()
        dispatchPlayerCallback { onPlayingStateChanged?.invoke(true) }
        updateBufferedHorizon(currentPositionSeconds)
    }

    override fun pause() {
        playing = false
        synchronized(stallDetectorLock) {
            stallDetector.onPlaybackPaused()
        }
        AndroidViewHandle.runOnMainThread {
            try {
                stopPositionPolling()
                val player = activeExoPlayer
                if (player != null) {
                    val posMs = try { player.currentPosition } catch (caughtEx29: Throwable) { if (caughtEx29 is CancellationException) throw caughtEx29; if (caughtEx29 is Error) throw caughtEx29; catchLogger.debug("Recovered exception: ${caughtEx29.message ?: caughtEx29}"); -1L }
                    if (posMs >= 0L) {
                        currentPositionSeconds = timelineBaseOffsetSec + (posMs / 1000.0)
                    }
                    player.playWhenReady = false
                    player.pause()
                }
            } catch (caughtEx30: Throwable) {
                if (caughtEx30 is CancellationException) throw caughtEx30
                if (caughtEx30 is Error) throw caughtEx30
                catchLogger.debug("Recovered exception: ${caughtEx30.message ?: caughtEx30}")
            }
        }
        syncWakeLockState()
        dispatchPlayerCallback { onPlayingStateChanged?.invoke(false) }
    }

    override fun stop() {
        playing = false
        currentPositionSeconds = 0.0
        timelineOriginIsSeekOffset = false
        timelineBaseOffsetSec = 0.0
        synchronized(stallDetectorLock) {
            stallDetector.reset()
        }
        AndroidViewHandle.runOnMainThread {
            try {
                stopPositionPolling()
                val player = activeExoPlayer
                if (player != null) {
                    player.playWhenReady = false
                    player.pause()
                    player.seekTo(0L)
                }
            } catch (caughtEx31: Throwable) {
                if (caughtEx31 is CancellationException) throw caughtEx31
                if (caughtEx31 is Error) throw caughtEx31
                catchLogger.debug("Recovered exception: ${caughtEx31.message ?: caughtEx31}")
            }
        }
        syncWakeLockState()
        dispatchPlayerCallback {
            onPlayingStateChanged?.invoke(false)
            onTimeUpdate?.invoke(0.0)
        }
    }

    override fun seekTo(seconds: Double) {
        currentPositionSeconds = seconds.coerceAtLeast(0.0)
        val mediaTargetMs = ((currentPositionSeconds - timelineBaseOffsetSec).coerceAtLeast(0.0) * 1000.0).roundToLong()
        synchronized(stallDetectorLock) {
            stallDetector.reset()
            if (playing) {
                stallDetector.onPlaybackResumed(SystemClock.elapsedRealtime(), currentPositionSeconds)
            }
        }
        AndroidViewHandle.runOnMainThread {
            try {
                val player = activeExoPlayer
                if (player != null) {
                    player.seekTo(mediaTargetMs)
                }
            } catch (caughtEx32: Throwable) {
                if (caughtEx32 is CancellationException) throw caughtEx32
                if (caughtEx32 is Error) throw caughtEx32
                catchLogger.debug("Recovered exception: ${caughtEx32.message ?: caughtEx32}")
            }
        }
        onTimeUpdate?.invoke(currentPositionSeconds)
        updateBufferedHorizon(currentPositionSeconds)
    }

    override fun getCurrentTimeSeconds(): Double {
        if (AndroidViewHandle.isOnMainThread()) {
            val nativePosMs = try { activeExoPlayer?.currentPosition } catch (caughtEx33: Throwable) { if (caughtEx33 is CancellationException) throw caughtEx33; if (caughtEx33 is Error) throw caughtEx33; catchLogger.debug("Recovered exception: ${caughtEx33.message ?: caughtEx33}"); null }
            if (nativePosMs != null && nativePosMs >= 0L) {
                currentPositionSeconds = timelineBaseOffsetSec + (nativePosMs / 1000.0)
            }
        }
        return currentPositionSeconds
    }

    override fun getDurationSeconds(): Double {
        if (!hasDurationOverride && AndroidViewHandle.isOnMainThread()) {
            val nativeDurMs = try { activeExoPlayer?.duration } catch (caughtEx34: Throwable) { if (caughtEx34 is CancellationException) throw caughtEx34; if (caughtEx34 is Error) throw caughtEx34; catchLogger.debug("Recovered exception: ${caughtEx34.message ?: caughtEx34}"); null }
            if (nativeDurMs != null && nativeDurMs != C.TIME_UNSET && nativeDurMs > 0L) {
                durationSeconds = nativeDurMs / 1000.0
            }
        }
        return durationSeconds
    }

    override fun isPlaying(): Boolean = playing

    override fun isBuffering(): Boolean = !nativePlayerDisposed && isBufferingFlag

    override fun setPlaybackSpeed(speed: Float) {
        this.playbackSpeed = speed.coerceIn(0.25f, 4f)
        AndroidViewHandle.runOnMainThread {
            applyVolumeAndSpeedToPlayer(activeExoPlayer)
        }
    }

    override fun getPlaybackSpeed(): Float = playbackSpeed

    override fun setVolume(volume: Float) {
        this.volume = volume.coerceIn(0f, 1f)
        AndroidViewHandle.runOnMainThread {
            applyVolumeAndSpeedToPlayer(activeExoPlayer)
        }
    }

    override fun getVolume(): Float = volume

    override fun setMuted(muted: Boolean) {
        this.muted = muted
        AndroidViewHandle.runOnMainThread {
            applyVolumeAndSpeedToPlayer(activeExoPlayer)
        }
    }

    override fun isMuted(): Boolean = muted

    override fun setResizeMode(mode: VideoResizeMode) {
        this.resizeMode = mode
        nativeWidget.attributes["resizeMode"] = mode.name
        AndroidViewHandle.runOnMainThread {
            try {
                nativeWidget.androidView?.requestLayout()
            } catch (caughtEx35: Throwable) {
                if (caughtEx35 is CancellationException) throw caughtEx35
                if (caughtEx35 is Error) throw caughtEx35
                catchLogger.debug("Recovered exception: ${caughtEx35.message ?: caughtEx35}")
            }
        }
    }

    override fun getResizeMode(): VideoResizeMode = resizeMode

    override fun getAudioTracks(): List<MediaTrackInfo> = audioTracks.toList()

    override fun selectAudioTrack(trackId: String): Boolean {
        selectedAudioTrackId = trackId
        val indexPrefix = if (trackId.startsWith("index:")) trackId.removePrefix("index:").toIntOrNull() else null
        for (i in audioTracks.indices) {
            val item = audioTracks[i]
            val selected = if (indexPrefix != null) (i == indexPrefix) else (item.id == trackId)
            audioTracks[i] = item.copy(isSelected = selected)
        }
        AndroidViewHandle.runOnMainThread {
            applyTrackSelectionParametersToPlayer(activeExoPlayer)
        }
        onTracksChanged?.invoke()
        return true
    }

    override fun getSubtitleTracks(): List<SubtitleTrackInfo> = subtitles.toList()

    override fun addExternalSubtitleTrack(label: String, language: String, vttOrSrtUrl: String) {
        val id = "sub_${subtitles.size}"
        subtitles.add(SubtitleTrackInfo(id, label, language, externalUrl = vttOrSrtUrl, isSelected = activeSubtitleTrackId == id))
        onTracksChanged?.invoke()
    }

    override fun selectSubtitleTrack(trackId: String?): Boolean {
        val indexPrefix = if (trackId != null && trackId.startsWith("index:")) trackId.removePrefix("index:").toIntOrNull() else null
        activeSubtitleTrackId = if (indexPrefix != null) subtitles.getOrNull(indexPrefix)?.id else trackId
        internalSubtitlesEnabledFlag = trackId != null
        for (i in subtitles.indices) {
            val item = subtitles[i]
            val selected = if (trackId == null) false else if (indexPrefix != null) (i == indexPrefix) else (item.id == trackId)
            subtitles[i] = item.copy(isSelected = selected)
        }
        AndroidViewHandle.runOnMainThread {
            applyTrackSelectionParametersToPlayer(activeExoPlayer)
        }
        onTracksChanged?.invoke()
        return true
    }

    override fun setInternalSubtitlesEnabled(enabled: Boolean) {
        internalSubtitlesEnabledFlag = enabled
        AndroidViewHandle.runOnMainThread {
            applyTrackSelectionParametersToPlayer(activeExoPlayer)
        }
    }

    override fun isInternalSubtitlesEnabled(): Boolean = internalSubtitlesEnabledFlag

    override fun attachAudioAnalyzer(analyzer: AudioAnalyzer?) {
        attachedAnalyzer = analyzer
        AndroidViewHandle.runOnMainThread {
            attachVisualizerIfPossible()
        }
    }

    override fun setOnTimeUpdate(listener: ((Double) -> Unit)?) { onTimeUpdate = listener }
    override fun setOnDurationChanged(listener: ((Double) -> Unit)?) { onDurationChanged = listener }
    override fun setOnEnded(listener: (() -> Unit)?) { onEnded = listener }
    override fun setOnBufferingChanged(listener: ((Boolean) -> Unit)?) { onBufferingChanged = listener }
    override fun setOnError(listener: ((String) -> Unit)?) { onError = listener }
    override fun setOnPlayingStateChanged(listener: ((Boolean) -> Unit)?) { onPlayingStateChanged = listener }
    override fun setOnBufferingStateChanged(listener: ((Boolean) -> Unit)?) { onBufferingStateChanged = listener }
    override fun setOnBufferedRangesChanged(listener: ((List<Pair<Double, Double>>) -> Unit)?) {
        onBufferedRangesChanged = listener
    }
    override fun setOnTracksChanged(listener: (() -> Unit)?) { onTracksChanged = listener }
    override fun getBufferedRanges(): List<Pair<Double, Double>> = bufferedRangesState

    override fun setAntialiasing(antialiasing: Boolean) {
        antialiasingEnabled = antialiasing
        nativeWidget.attributes["antialiasing"] = antialiasing.toString()
    }

    override fun isAntialiasing(): Boolean = antialiasingEnabled

    override fun setKeepScreenOn(keepScreenOn: Boolean) {
        keepScreenOnState = keepScreenOn
        nativeWidget.attributes["keepScreenOn"] = keepScreenOn.toString()
        syncWakeLockState()
    }

    override fun isKeepScreenOn(): Boolean = keepScreenOnState

    override fun dispose() {
        if (nativePlayerDisposed) return
        nativePlayerDisposed = true
        sourceGeneration++
        playing = false
        pendingSourceUrl = ""
        isPreparedFlag = false
        isPreparingFlag = false
        isBufferingFlag = false
        cancelSurfaceWaitFallback()
        stopPositionPolling()
        releaseVisualizer()
        synchronized(stallDetectorLock) {
            stallDetector.reset()
        }
        AndroidViewHandle.runOnMainThread {
            releaseExoPlayerOnly()
            releaseActiveReadableDataSource()
            releaseManagedSurfaceOnly()
            val tv = textureView
            val savedSt = retainedSurfaceTexture
            textureView = null
            try { tv?.surfaceTextureListener = null } catch (caughtEx36: Throwable) { if (caughtEx36 is CancellationException) throw caughtEx36; if (caughtEx36 is Error) throw caughtEx36; catchLogger.debug("Recovered exception: ${caughtEx36.message ?: caughtEx36}") }
            if (savedSt != null && tv?.surfaceTexture !== savedSt) {
                try { savedSt.release() } catch (caughtEx37: Throwable) { if (caughtEx37 is CancellationException) throw caughtEx37; if (caughtEx37 is Error) throw caughtEx37; catchLogger.debug("Recovered exception: ${caughtEx37.message ?: caughtEx37}") }
            }
            retainedSurfaceTexture = null
            captureBitmap?.let { bmp ->
                try { bmp.recycle() } catch (caughtEx38: Throwable) { if (caughtEx38 is CancellationException) throw caughtEx38; if (caughtEx38 is Error) throw caughtEx38; catchLogger.debug("Recovered exception: ${caughtEx38.message ?: caughtEx38}") }
            }
            captureBitmap = null
        }
        syncWakeLockState()
        super.dispose()
    }

    override fun setLoop(loop: Boolean) {
        loopEnabled = loop
        AndroidViewHandle.runOnMainThread {
            activeExoPlayer?.let { exo ->
                try { exo.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF } catch (caughtEx39: Throwable) { if (caughtEx39 is CancellationException) throw caughtEx39; if (caughtEx39 is Error) throw caughtEx39; catchLogger.debug("Recovered exception: ${caughtEx39.message ?: caughtEx39}") }
            }
        }
    }

    override fun isLoop(): Boolean = loopEnabled

    override fun enableOffscreenFrameCapture(enabled: Boolean) {
        offscreenFrameCaptureEnabled = enabled
        if (enabled) {
            AndroidViewHandle.runOnMainThread {
                val frameIdx = presentedFrameCounter.get().coerceAtLeast(1L)
                textureView?.let { captureTextureViewFrame(it, frameIdx) }
            }
        }
    }

    override fun copyLatestVideoFrame(): ImageBuffer? {
        if (frameVersionCounter.get() <= 0L) return null
        synchronized(frameRingLock) {
            val slot = offscreenRgbaRing.latestPresentedSlot()
            return ImageBuffer(
                width = slot.width,
                height = slot.height,
                pixelFormat = slot.pixelFormat,
                colorSpace = slot.colorSpace,
                bytes = slot.bytes.copyOf()
            )
        }
    }

    override val videoFrameVersion: Long
        get() = frameVersionCounter.get()

    override fun getNaturalVideoWidth(): Int = videoWidthPx
    override fun getNaturalVideoHeight(): Int = videoHeightPx
    override fun getPresentedFrameCount(): Long = presentedFrameCounter.get()

    override fun setOnBeforeFramePresent(listener: ((frameIndex: Long, timestampMs: Double) -> Unit)?) {
        onBeforeFramePresentListener = listener
    }

    private fun captureTextureViewFrame(tv: TextureView, frameIdx: Long = presentedFrameCounter.incrementAndGet()) {
        if (!offscreenFrameCaptureEnabled || nativePlayerDisposed || !tv.isAvailable) return
        val w = (if (videoWidthPx > 0) videoWidthPx else tv.width).coerceAtLeast(1)
        val h = (if (videoHeightPx > 0) videoHeightPx else tv.height).coerceAtLeast(1)
        synchronized(frameRingLock) {
            val existingBmp = captureBitmap
            val bmp = if (existingBmp != null && existingBmp.width == w && existingBmp.height == h && !existingBmp.isRecycled) {
                existingBmp
            } else {
                existingBmp?.let { try { it.recycle() } catch (caughtEx40: Throwable) { if (caughtEx40 is CancellationException) throw caughtEx40; if (caughtEx40 is Error) throw caughtEx40; catchLogger.debug("Recovered exception: ${caughtEx40.message ?: caughtEx40}") } }
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { captureBitmap = it }
            }
            val resultBmp = tv.getBitmap(bmp) ?: return
            val pixelCount = w * h
            if (captureArgbPixels.size != pixelCount) {
                captureArgbPixels = IntArray(pixelCount)
            }
            resultBmp.getPixels(captureArgbPixels, 0, w, 0, 0, w, h)
            val latest = offscreenRgbaRing.latestPresentedSlot()
            if (latest.width != w || latest.height != h) {
                offscreenRgbaRing = SystemMediaFrameRingBuffer(width = w, height = h, capacity = 3)
            }
            val dstBytes = offscreenRgbaRing.acquireWriteSlot().bytes
            for (p in 0 until pixelCount) {
                val argb = captureArgbPixels[p]
                val base = p shl 2
                dstBytes[base] = ((argb ushr 16) and 0xFF).toByte()
                dstBytes[base + 1] = ((argb ushr 8) and 0xFF).toByte()
                dstBytes[base + 2] = (argb and 0xFF).toByte()
                dstBytes[base + 3] = ((argb ushr 24) and 0xFF).toByte()
            }
        }
        frameVersionCounter.incrementAndGet()
        onBeforeFramePresentListener?.invoke(frameIdx, (currentPositionSeconds * 1000.0).coerceAtLeast(0.0))
    }

    override fun setOnMediaReady(listener: (() -> Unit)?) {
        onMediaReadyListener = listener
        if (mediaReadyFlag) dispatchPlayerCallback { listener?.invoke() }
    }

    override fun isMediaReady(): Boolean = mediaReadyFlag

    private fun updateBufferedHorizon(currentSec: Double) {
        val bufEnd = if (durationSeconds > 0.0) minOf(durationSeconds, currentSec + 15.0) else currentSec + 15.0
        if (bufEnd > 0.0) {
            bufferedRangesState = listOf(0.0 to bufEnd)
            val ranges = bufferedRangesState
            dispatchPlayerCallback { onBufferedRangesChanged?.invoke(ranges) }
        }
    }
}
