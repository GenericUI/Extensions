@file:OptIn(
    kotlinx.cinterop.ExperimentalForeignApi::class,
    kotlin.concurrent.atomics.ExperimentalAtomicApi::class,
    kotlin.experimental.ExperimentalNativeApi::class,
    kotlinx.coroutines.DelicateCoroutinesApi::class,
    kotlinx.coroutines.ExperimentalCoroutinesApi::class
)

package com.nexustools.genericui.ext.media.desktop.libvlc

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.component.media.MediaTrackInfo
import com.nexustools.genericui.component.media.SubtitleTrackInfo
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.core.DesktopInteractiveSurfaceSpec
import com.nexustools.genericui.desktop.core.DesktopNativeVideoDrawable
import com.nexustools.genericui.desktop.core.DesktopNativeVideoHost
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.desktop.DesktopVlcMediaExtensionProvider
import com.nexustools.genericui.ext.media.vlc.VlcConfiguration
import com.nexustools.genericui.ext.media.vlc.VlcPlatformCapabilities
import com.nexustools.genericui.ext.media.vlc.VlcVideoRendererMode
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.nativeimpl.media.VideoPlayerNativeImpl
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceResolver
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.io.KNodeReadable
import com.nexustools.knode.nulllogger.NullLogger
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.free
import kotlinx.cinterop.get
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.pointed
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toLong
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import platform.posix.memcpy
import platform.posix.memset
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.incrementAndFetch
import kotlin.math.abs
import kotlin.native.OsFamily
import kotlin.native.Platform
import kotlin.time.TimeSource

/**
 * Shared desktop [VideoPlayerNativeImpl] replicating the official VLC desktop frontend architecture:
 * - Binds a platform-native drawable (`libvlc_media_player_set_nsobject` -> `caopengllayer` on macOS,
 *   or `set_hwnd`/`set_xwindow` when provided) with `libvlc_video_set_mouse_input(0)` / `set_key_input(0)`.
 * - Falls back to a lightweight 3-slot native-resolution `RV32` callback pool when headless or when
 *   offscreen frame capture / layered software compositing requires pixel access (zero watchdogs/pixel hashing).
 * - Uses a dedicated single-threaded serial command worker off the UI/AppKit main thread (avoiding
 *   `caopengllayer` `Open()` main-queue deadlocks), pure `libvlc_event_attach` event callbacks,
 *   and `NativeVlcReadableBridge` (`fromBytes`/`fromReadable`) streaming support.
 */
internal open class DesktopLibVlcVideoPlayerImpl<out W : DesktopNativeWidget>(
    nativeWidget: W,
    val platformName: String = "Desktop",
    private val libVlcArgs: List<String> = listOf(
        "--no-video-title-show",
        "--no-sub-autodetect-file",
        "--no-osd",
        "--avcodec-hw=any",
        "--network-caching=1000",
        "--file-caching=300",
        "--quiet"
    )
) : DesktopBaseNativeImpl<W>(nativeWidget, "libvlc-video-player"), VideoPlayerNativeImpl<W> {

    internal val configuredLibVlcArgs: List<String>
        get() = libVlcArgs

    // Serial worker owns all blocking/mutating LibVLC calls and native VLC handles.
    private val commandDispatcher = newSingleThreadContext("LibVlcVideoPlayer-$platformName")
    private val commandLifecycleLock = KNodePlatformLock()
    @Volatile
    private var commandDispatcherClosed: Boolean = false
    private val commandScope = CoroutineScope(commandDispatcher + SupervisorJob())
    private val sessionGeneration = AtomicLong(0L)
    @Volatile
    private var workerArmedGeneration: Long = 0L
    @Volatile
    private var workerPlaybackStartedGeneration: Long = 0L
    private val resourceResolveGeneration = AtomicLong(0L)
    private val bufferingOverrideEpoch = AtomicLong(0L)
    private val disposedFlag = AtomicInt(0)

    internal fun armedGenerationForTest(): Long = workerArmedGeneration
    internal fun sessionGenerationForTest(): Long = sessionGeneration.load()
    internal fun flushCommandQueueForTest() {
        val done = CompletableDeferred<Unit>()
        commandScope.launch { done.complete(Unit) }
        runBlocking { withTimeoutOrNull(3_000L) { done.await() } }
    }
    internal fun blockWorkerForTest(gate: CompletableDeferred<Unit>): CompletableDeferred<Unit> {
        val entered = CompletableDeferred<Unit>()
        commandScope.launch {
            entered.complete(Unit)
            gate.await()
        }
        return entered
    }

    // Worker-only LibVLC state
    private var workerVlcInstance: COpaquePointer? = null
    private var workerVlcPlayer: COpaquePointer? = null
    private var workerCurrentMedia: COpaquePointer? = null
    private var workerActiveReadableBridge: NativeVlcReadableBridge? = null
    @Volatile
    private var pendingReadableBridge: NativeVlcReadableBridge? = null
    @Volatile
    private var callbackStreamActiveFlag: Boolean = false
    private var workerEventManager: COpaquePointer? = null
    private var workerVideoCallbacksAttached: Boolean = false
    private var workerMediaHasStartPaused: Boolean = false
    private var workerPendingPauseOnPausable: Boolean = false
    private var workerRequestedAudioTrackId: Int? = null
    @Volatile
    private var workerAwaitingSeekTargetMs: Long = -1L
    private var workerAwaitingSeekStartMark: TimeSource.Monotonic.ValueTimeMark? = null
    @Volatile
    private var pendingSeekBarrierTargetSec: Double = -1.0
    @Volatile
    private var clockAnchorSec: Double = 0.0
    @Volatile
    private var clockAnchorMark: TimeSource.Monotonic.ValueTimeMark? = null
    @Volatile
    private var lastDispatchedTimeSec: Double = -1.0
    @Volatile
    private var lastConfirmedPlaybackTimeSec: Double = -1.0
    @Volatile
    private var workerNetworkInterrupted: Boolean = false
    private var workerResumeOnReconnect: Boolean = false
    private var workerPausedAtMark: TimeSource.Monotonic.ValueTimeMark? = null
    private var workerHttpMediaSource: VlcHttpMediaSource? = null
    private var workerLocalMkvMediaSource: VlcLocalMkvMediaSource? = null
    @Volatile
    private var workerNeedsReopenOnResume: Boolean = false
    @Volatile
    private var workerMediaStartOffsetSec: Double = 0.0
    private var networkListenerUnsubscribe: (() -> Unit)? = null
    @Volatile
    internal var lastCreatedMediaOptionsForTest: List<String> = emptyList()
    private var workerLastAppliedInstanceArgs: List<String> = emptyList()
    private var workerLastAppliedResizeKey: Triple<VideoResizeMode, String?, String?>? = null
    internal val appliedInstanceArgsForTest: List<String> get() = workerLastAppliedInstanceArgs
    internal fun audioMutedForTest(): Boolean? =
        workerVlcPlayer?.let { player ->
            when (LibVlcBindings.libvlc_audio_get_mute_raw(player)) {
                0 -> false
                1 -> true
                else -> null
            }
        }
    private var workerLastAppliedAudioModule: String = ""
    private var workerLastAppliedAudioDeviceId: String = ""
    @Volatile
    private var workerBoundDrawable: DesktopNativeVideoDrawable? = null
    private var workerAnalyzerPlayer: COpaquePointer? = null
    private var workerAnalyzerMedia: COpaquePointer? = null
    private var workerAnalyzerLoadedUrl: String? = null
    private var retainedDrawableHost: DesktopNativeVideoHost? = null
    private var selfStableRef: StableRef<DesktopLibVlcVideoPlayerImpl<*>>? = null

    // Lightweight 3-slot callback pool (used ONLY in headless/offscreen/RV32/non-drawable mode)
    private class CallbackSlot {
        var ptr: CPointer<ByteVar>? = null
        var capacityBytes: Int = 0
        var width: Int = 0
        var height: Int = 0
        var strideBytes: Int = 0
    }

    private val logger = NullLogger("genericui:media:libvlc")
    private val slotPoolLock = KNodePlatformLock()
    private val callbackSlots = Array(3) { CallbackSlot() }
    private var negotiatedWidth: Int = 0
    private var negotiatedHeight: Int = 0
    private var negotiatedPitch: Int = 0
    private var negotiatedLines: Int = 0
    private var nextLockSlotIndex: Int = 0
    @Volatile
    private var latestDisplaySlotIndex: Int = -1
    @Volatile
    private var currentReadSlotIndex: Int = -1
    @Volatile
    private var lastVBlankObservedSwapCount: Long = -1L
    @Volatile
    internal var frameSwapCounter: Long = 0L

    // Drawable host & explicit override handles
    @Volatile
    private var observedVideoHost: DesktopNativeVideoHost? = null
    @Volatile
    private var explicitDrawableOverride: DesktopNativeVideoDrawable? = null
    @Volatile
    private var hostDrawableSizePx: Pair<Int, Int> = 0 to 0

    // Thread-safe player state read by UI/Logic getters
    @Volatile
    private var currentRawSourceUrl: String = ""
    @Volatile
    private var currentSourceUrl: String = ""
    @Volatile
    private var currentTimelineOriginIsSeekOffset: Boolean = false
    @Volatile
    private var currentByteRangeSeekable: Boolean = true
    private val usesOffsetOrUnseekableStream: Boolean
        get() = currentTimelineOriginIsSeekOffset || !currentByteRangeSeekable
    @Volatile
    private var durationSecOverride: Double? = null
    @Volatile
    private var playingIntent: Boolean = false
    @Volatile
    private var stoppedIntent: Boolean = false
    @Volatile
    private var vlcActuallyPlaying: Boolean = false
    @Volatile
    private var mediaReadyFlag: Boolean = false
    @Volatile
    private var bufferingFlag: Boolean = false
    @Volatile
    private var currentTimeSecState: Double = 0.0
    @Volatile
    private var durationSecState: Double = 0.0
    @Volatile
    private var nativeLengthSecState: Double = 0.0
    @Volatile
    private var seekableFlag: Boolean = true
    @Volatile
    private var volumeVal: Float = 1.0f
    @Volatile
    private var mutedFlag: Boolean = false
    @Volatile
    private var speedVal: Float = 1.0f
    @Volatile
    private var resizeModeState: VideoResizeMode = VideoResizeMode.FIT
    @Volatile
    private var preloadModeState: MediaPreloadMode = MediaPreloadMode.AUTO
    @Volatile
    private var adaptivePreloadBufferingEnabledState: Boolean = true
    @Volatile
    private var internalSubtitlesEnabledState: Boolean = true
    @Volatile
    private var loopEnabled: Boolean = false
    @Volatile
    private var antialiasingEnabled: Boolean = true
    @Volatile
    private var keepScreenOnState: Boolean = true
    @Volatile
    private var offscreenFrameCaptureEnabled: Boolean = false
    @Volatile
    private var activeVlcConfig: VlcConfiguration = MediaExtension.vlcConfiguration
    @Volatile
    private var naturalVideoWidthCached: Int = 0
    @Volatile
    private var naturalVideoHeightCached: Int = 0
    @Volatile
    var detectedVideoAspectRatio: Float? = null
    @Volatile
    private var bufferedRangesState: List<Pair<Double, Double>> = emptyList()
    @Volatile
    private var cachedAudioTracks: List<MediaTrackInfo> = emptyList()
    @Volatile
    private var cachedSubtitleTracks: List<SubtitleTrackInfo> = emptyList()
    @Volatile
    private var desiredAudioTrackId: String? = null
    @Volatile
    private var pendingSubtitleTrackId: String? = null
    @Volatile
    private var subtitleDisabledByUser: Boolean = false
    private val externalSubtitles = mutableListOf<SubtitleTrackInfo>()

    @Volatile
    private var attachedAnalyzer: AudioAnalyzer? = null

    // Listeners (invoked via Logic thread when split threading is active)
    @Volatile private var onTimeUpdateListener: ((Double) -> Unit)? = null
    @Volatile private var onDurationChangedListener: ((Double) -> Unit)? = null
    @Volatile private var onEndedListener: (() -> Unit)? = null
    @Volatile private var onBufferingChangedListener: ((Boolean) -> Unit)? = null
    @Volatile private var onErrorListener: ((String) -> Unit)? = null
    @Volatile private var onPlayingStateChangedListener: ((Boolean) -> Unit)? = null
    private val lastEmittedPlayingState = AtomicInt(0)

    private fun emitPlayingStateIfChanged(playing: Boolean) {
        val next = if (playing) 1 else 0
        val prev = lastEmittedPlayingState.exchange(next)
        if (prev != next) {
            onPlayingStateChangedListener?.invoke(playing)
        }
    }
    @Volatile private var onBufferingStateChangedListener: ((Boolean) -> Unit)? = null
    @Volatile private var onBufferedRangesChangedListener: ((List<Pair<Double, Double>>) -> Unit)? = null
    @Volatile private var onTracksChangedListener: (() -> Unit)? = null
    @Volatile private var onMediaReadyListener: (() -> Unit)? = null
    @Volatile private var onBeforeFramePresentListener: ((frameIndex: Long, timestampMs: Double) -> Unit)? = null

    private val surfaceSpec = DesktopInteractiveSurfaceSpec(
        surfaceWidth = {
            val nw = naturalVideoWidthCached
            if (nw > 0) nw else currentSlotWidth()
        },
        surfaceHeight = {
            val nh = naturalVideoHeightCached
            if (nh > 0) nh else currentSlotHeight()
        },
        swapCount = {
            frameSwapCounter
        },
        acquireBgraPtr = {
            if (isNativeDrawableActive()) {
                null to 0
            } else {
                val (ptr, stride) = acquireReadFrameSlotWithStride()
                ptr to stride
            }
        },
        captureRgba = {
            ByteArray(0)
        },
        resizeSurface = { w, h ->
            if (observedVideoHost == null) {
                hostDrawableSizePx = w to h
            }
            val gen = sessionGeneration.load()
            enqueueCommand(gen) {
                workerVlcPlayer?.let { applyResizeModeOnWorker(it) }
            }
        },
        preferHardwareStretchBlit = false,
        suppressDefaultBorder = true,
        defaultAspectRatio = 16f / 9f,
        isActivelyPresenting = { !isDisposed && playingIntent },
        onBeforePresentFrame = { frameIndex, timestampMs ->
            val ts = timestampMs ?: (getCurrentTimeSeconds() * 1000.0).coerceAtLeast(0.0)
            onBeforeFramePresentListener?.invoke(frameIndex, ts)
        },
        preferredFrameRateHz = {
            when {
                isDisposed -> 0.0
                isNativeDrawableActive() -> 0.0
                currentSourceUrl.isBlank() -> 0.0
                playingIntent -> null
                mediaReadyFlag || frameSwapCounter > 0L -> 2.0
                else -> 0.0
            }
        },
        contentFitMode = { resizeModeToObjectFit(resizeModeState) },
        contentAspectRatio = { detectedVideoAspectRatio }
    )

    init {
        nativeWidget.isIsolatedStageSubtreeRoot = true
        surfaceSpec.attachTo(nativeWidget)
        nativeWidget.vblankDispatch = { ts -> tickVBlank(ts) }
        nativeWidget.onNativeVideoHostChanged = { newHost -> attachToVideoHost(newHost) }
        attachToVideoHost(nativeWidget.nativeVideoHost)
        DesktopVlcMediaExtensionProvider.registerVideoPlayer(this)
    }

    private inline fun <T> withSlotPoolLock(block: () -> T): T = slotPoolLock.withLock(block)

    private fun currentSlotWidth(): Int = withSlotPoolLock {
        val idx = latestDisplaySlotIndex
        if (idx in 0 until 3) callbackSlots[idx].width else negotiatedWidth
    }

    private fun currentSlotHeight(): Int = withSlotPoolLock {
        val idx = latestDisplaySlotIndex
        if (idx in 0 until 3) callbackSlots[idx].height else negotiatedHeight
    }

    private fun resizeModeToObjectFit(mode: VideoResizeMode): ObjectFit = when (mode) {
        VideoResizeMode.FIT -> ObjectFit.CONTAIN
        VideoResizeMode.FILL -> ObjectFit.COVER
        VideoResizeMode.STRETCH -> ObjectFit.FILL
    }

    private fun isNativeDrawableActive(): Boolean {
        if (offscreenFrameCaptureEnabled) return false
        if (activeVlcConfig.videoRenderer == VlcVideoRendererMode.RV32 ||
            activeVlcConfig.videoRenderer == VlcVideoRendererMode.RV16
        ) {
            return false
        }
        return resolveTargetDrawable() != null
    }

    private fun shouldActivateNativeVideoHost(useNativeDrawable: Boolean = isNativeDrawableActive()): Boolean =
        useNativeDrawable && currentSourceUrl.isNotBlank() && !stoppedIntent

    private fun resolveTargetDrawable(): DesktopNativeVideoDrawable? =
        explicitDrawableOverride ?: observedVideoHost?.currentDrawable()

    private fun attachToVideoHost(host: DesktopNativeVideoHost?) {
        val previous = observedVideoHost
        if (previous === host) return
        if (previous != null) {
            previous.setOnDrawableChanged(null)
            previous.setOnDrawableResized(null)
            previous.setOnBeforeDispose(null)
            previous.setNativeSnapshotProvider(null)
            previous.setNativeVideoActive(false)
        }
        observedVideoHost = host
        if (host != null && disposedFlag.load() == 0) {
            hostDrawableSizePx = host.currentDrawableSizePx()
            host.setOnDrawableChanged { _ ->
                if (disposedFlag.load() != 0) return@setOnDrawableChanged
                syncDrawableBindingAsync()
            }
            host.setOnDrawableResized { wPx, hPx ->
                hostDrawableSizePx = wPx to hPx
                val gen = sessionGeneration.load()
                enqueueCommand(gen) {
                    workerVlcPlayer?.let { applyResizeModeOnWorker(it) }
                }
            }
            host.setOnBeforeDispose {
                handleHostBeforeDispose()
            }
            host.setNativeSnapshotProvider { outputPath ->
                takeNativeSnapshotToPng(outputPath)
            }
            syncDrawableBindingAsync()
        }
    }

    private fun handleHostBeforeDispose() {
        val prevHost = observedVideoHost
        observedVideoHost = null
        prevHost?.setNativeSnapshotProvider(null)
        prevHost?.setNativeVideoActive(false)
        if (disposedFlag.load() != 0) return
        val gen = sessionGeneration.load()
        enqueueCommand(gen) {
            val player = workerVlcPlayer
            if (player != null) {
                if (workerBoundDrawable != null) {
                    unbindDrawableOnWorker(player)
                }
                workerArmedGeneration = 0L
                LibVlcBindings.libvlc_media_player_stop(player)
            }
            retainedDrawableHost = null
        }
    }

    private fun syncDrawableBindingAsync() {
        val initialUseNative = isNativeDrawableActive()
        observedVideoHost?.setNativeVideoActive(shouldActivateNativeVideoHost(initialUseNative))
        val gen = sessionGeneration.load()
        enqueueCommand(gen) {
            val existing = workerVlcPlayer ?: return@enqueueCommand
            val useNative = isNativeDrawableActive()
            val targetDrawable = if (useNative) resolveTargetDrawable() else null
            val hostSnapshot = observedVideoHost
            hostSnapshot?.setNativeVideoActive(shouldActivateNativeVideoHost(useNative))
            val desiredArgs = buildDesiredInstanceArgs(activeVlcConfig, useNative)
            val argsChanged = desiredArgs != workerLastAppliedInstanceArgs
            val modeChanged = useNative == workerVideoCallbacksAttached
            val vlcState = LibVlcBindings.libvlc_media_player_get_state(existing)
            val liveDrawableChanged = targetDrawable != null && targetDrawable != workerBoundDrawable && vlcState in 1..4
            if (argsChanged || modeChanged || liveDrawableChanged) {
                val url = currentSourceUrl
                val wasActiveInPipeline = !callbackStreamActiveFlag && url.isNotBlank() &&
                    (vlcState in 1..4 || (vlcState == 0 && workerPlaybackStartedGeneration == gen))
                if (wasActiveInPipeline || vlcState in 1..4) {
                    workerArmedGeneration = 0L
                    workerPlaybackStartedGeneration = 0L
                    markActiveHttpSourceClosingOnWorker()
                    LibVlcBindings.libvlc_media_player_stop(existing)
                    vlcActuallyPlaying = false
                    clockAnchorMark = null
                }
                workerLastAppliedResizeKey = null
                workerRequestedAudioTrackId = null
                workerPendingPauseOnPausable = false
                val activePlayer = if (argsChanged || modeChanged) {
                    ensureWorkerVlcPlayer(activeVlcConfig) ?: return@enqueueCommand
                } else {
                    bindDrawableOnWorker(existing, targetDrawable!!, hostSnapshot)
                    applyConfigurationOnWorker(existing, activeVlcConfig, forceReapply = true)
                    applyResizeModeOnWorker(existing)
                    existing
                }
                if (wasActiveInPipeline) {
                    val inst = workerVlcInstance ?: return@enqueueCommand
                    val resumeSec = getCurrentTimeSeconds().coerceAtLeast(0.0)
                    val startPausedNow = !playingIntent && preloadModeState != MediaPreloadMode.NONE
                    armSeekBarrierOnWorker(resumeSec)
                    LibVlcBindings.libvlc_media_player_set_media(activePlayer, null)
                    LibVlcBindings.libvlc_media_release(workerCurrentMedia)
                    workerCurrentMedia = null
                    releaseActiveHttpSourceOnWorker()
                    val media = createMediaOnWorker(
                        instance = inst,
                        url = url,
                        config = activeVlcConfig,
                        seekOffsetSeconds = resumeSec,
                        startPaused = startPausedNow
                    )
                    workerCurrentMedia = media
                    workerMediaHasStartPaused = startPausedNow
                    workerPendingPauseOnPausable = false
                    LibVlcBindings.libvlc_audio_set_volume(activePlayer, (volumeVal * 100f).toInt())
                    LibVlcBindings.libvlc_audio_set_mute(activePlayer, if (mutedFlag) 1 else 0)
                    if (media != null) {
                        LibVlcBindings.libvlc_media_player_set_media(activePlayer, media)
                        workerArmedGeneration = gen
                        val rc = LibVlcBindings.libvlc_media_player_play(activePlayer)
                        if (rc < 0) {
                            handlePlayFailureOnWorker(gen)
                        } else {
                            workerPlaybackStartedGeneration = gen
                        }
                    }
                } else if ((argsChanged || workerCurrentMedia == null) &&
                    !callbackStreamActiveFlag &&
                    url.isNotBlank() &&
                    !stoppedIntent
                ) {
                    val inst = workerVlcInstance ?: return@enqueueCommand
                    val resumeSec = getCurrentTimeSeconds().coerceAtLeast(0.0)
                    val startPausedNow = !playingIntent && preloadModeState != MediaPreloadMode.NONE
                    LibVlcBindings.libvlc_media_player_set_media(activePlayer, null)
                    LibVlcBindings.libvlc_media_release(workerCurrentMedia)
                    workerCurrentMedia = null
                    releaseActiveHttpSourceOnWorker()
                    val media = createMediaOnWorker(
                        instance = inst,
                        url = url,
                        config = activeVlcConfig,
                        seekOffsetSeconds = resumeSec,
                        startPaused = startPausedNow
                    )
                    workerCurrentMedia = media
                    workerMediaHasStartPaused = startPausedNow
                    if (media != null) {
                        LibVlcBindings.libvlc_media_player_set_media(activePlayer, media)
                    }
                }
                return@enqueueCommand
            }
            if (targetDrawable != null) {
                if (targetDrawable != workerBoundDrawable) {
                    bindDrawableOnWorker(existing, targetDrawable, hostSnapshot)
                    applyConfigurationOnWorker(existing, activeVlcConfig, forceReapply = true)
                }
                applyResizeModeOnWorker(existing)
            } else if (workerBoundDrawable != null) {
                unbindDrawableOnWorker(existing)
            }
        }
    }

    private fun dispatchLogic(
        expectedGen: Long = sessionGeneration.load(),
        block: () -> Unit
    ) {
        if (disposedFlag.load() != 0 || expectedGen != sessionGeneration.load()) return
        GenericUiThreading.runOnLogic {
            if (disposedFlag.load() == 0 && expectedGen == sessionGeneration.load()) {
                block()
            }
        }
    }

    private fun enqueueCommand(
        expectedGen: Long = sessionGeneration.load(),
        allowAfterDispose: Boolean = false,
        block: () -> Unit
    ): Job = commandLifecycleLock.withLock {
        if (commandDispatcherClosed || (!allowAfterDispose && disposedFlag.load() != 0)) {
            Job().apply { cancel() }
        } else {
            commandScope.launch {
                if (!allowAfterDispose && disposedFlag.load() != 0) return@launch
                if (expectedGen != sessionGeneration.load()) return@launch
                block()
            }
        }
    }

    // -------------------------------------------------------------------------
    // Explicit legacy drawable hooks (used if host attaches HWND/NSView/XID manually)
    // -------------------------------------------------------------------------

    fun bindWin32Hwnd(hwndPtr: Long) {
        explicitDrawableOverride = if (hwndPtr != 0L) DesktopNativeVideoDrawable.Win32Hwnd(hwndPtr) else null
        syncDrawableBindingAsync()
    }

    fun bindMacosNsView(nsViewPtr: Long) {
        explicitDrawableOverride = if (nsViewPtr != 0L) DesktopNativeVideoDrawable.MacosNsView(nsViewPtr) else null
        syncDrawableBindingAsync()
    }

    fun bindXWindow(xWindowId: UInt) {
        explicitDrawableOverride = if (xWindowId != 0u) DesktopNativeVideoDrawable.X11Window(xWindowId.toULong()) else null
        syncDrawableBindingAsync()
    }

    // -------------------------------------------------------------------------
    // Worker-thread LibVLC setup & teardown (NEVER runs on AppKit main thread)
    // -------------------------------------------------------------------------

    private fun buildDesiredInstanceArgs(config: VlcConfiguration, nativeDrawableMode: Boolean): List<String> =
        VlcPlatformCapabilities.mergeLibVlcArgs(
            baseArgs = libVlcArgs,
            config = config,
            includeVideoOptions = true,
            allowWindowVoutFlag = nativeDrawableMode,
            isMacOs = Platform.osFamily == OsFamily.MACOSX
        )

    private fun ensureWorkerStableRef(): COpaquePointer {
        val existing = selfStableRef ?: StableRef.create(this).also { selfStableRef = it }
        return existing.asCPointer()
    }

    private fun ensureWorkerVlcPlayer(config: VlcConfiguration): COpaquePointer? {
        if (!LibVlcBindings.isAvailable) return null
        val useNativeDrawable = isNativeDrawableActive()
        val desiredArgs = buildDesiredInstanceArgs(config, useNativeDrawable)
        val existing = workerVlcPlayer
        if (existing != null && desiredArgs == workerLastAppliedInstanceArgs) {
            val vlcState = LibVlcBindings.libvlc_media_player_get_state(existing)
            val modeMismatch = workerVideoCallbacksAttached != !useNativeDrawable
            if (modeMismatch && (workerVideoCallbacksAttached || vlcState in 1..4)) {
                return recreateMediaPlayerOnExistingInstanceOnWorker(config, useNativeDrawable)
            }
            ensureOutputModeOnWorker(existing, useNativeDrawable)
            return existing
        }

        // Instance args changed or first init: cleanly rebuild on worker
        releaseWorkerVlcPlayer()

        val inst = LibVlcBindings.libvlc_new(desiredArgs) ?: return null
        val player = LibVlcBindings.libvlc_media_player_new(inst)
        if (player == null) {
            LibVlcBindings.libvlc_release(inst)
            return null
        }

        workerVlcInstance = inst
        workerVlcPlayer = player
        workerLastAppliedInstanceArgs = desiredArgs
        workerLastAppliedAudioModule = ""
        workerLastAppliedAudioDeviceId = ""

        attachEventsOnWorker(player)
        ensureOutputModeOnWorker(player, useNativeDrawable)
        applyConfigurationOnWorker(player, config)
        LibVlcBindings.libvlc_audio_set_volume(player, (volumeVal * 100f).toInt())
        LibVlcBindings.libvlc_audio_set_mute(player, if (mutedFlag) 1 else 0)
        LibVlcBindings.libvlc_media_player_set_rate(player, speedVal)
        return player
    }

    private fun recreateMediaPlayerOnExistingInstanceOnWorker(
        config: VlcConfiguration,
        useNativeDrawable: Boolean
    ): COpaquePointer? {
        val inst = workerVlcInstance ?: return null
        workerArmedGeneration = 0L
        workerPlaybackStartedGeneration = 0L
        val oldPlayer = workerVlcPlayer
        workerVlcPlayer = null
        detachEventsOnWorker()
        if (oldPlayer != null) {
            unbindDrawableOnWorker(oldPlayer)
            LibVlcBindings.libvlc_media_player_stop(oldPlayer)
            LibVlcBindings.libvlc_media_player_set_media(oldPlayer, null)
            if (workerVideoCallbacksAttached) {
                LibVlcBindings.libvlc_video_set_format_callbacks(oldPlayer, null, null)
                LibVlcBindings.libvlc_video_set_callbacks(oldPlayer, null, null, null, null)
                workerVideoCallbacksAttached = false
            }
            LibVlcBindings.libvlc_media_player_release(oldPlayer)
        }
        LibVlcBindings.libvlc_media_release(workerCurrentMedia)
        workerCurrentMedia = null
        workerMediaHasStartPaused = false
        workerPendingPauseOnPausable = false
        workerLastAppliedResizeKey = null
        workerRequestedAudioTrackId = null

        val newPlayer = LibVlcBindings.libvlc_media_player_new(inst) ?: return null
        workerVlcPlayer = newPlayer
        workerLastAppliedAudioModule = ""
        workerLastAppliedAudioDeviceId = ""
        attachEventsOnWorker(newPlayer)
        ensureOutputModeOnWorker(newPlayer, useNativeDrawable)
        applyConfigurationOnWorker(newPlayer, config)
        LibVlcBindings.libvlc_audio_set_volume(newPlayer, (volumeVal * 100f).toInt())
        LibVlcBindings.libvlc_audio_set_mute(newPlayer, if (mutedFlag) 1 else 0)
        LibVlcBindings.libvlc_media_player_set_rate(newPlayer, speedVal)
        return newPlayer
    }

    private fun ensureOutputModeOnWorker(player: COpaquePointer, useNativeDrawable: Boolean) {
        if (useNativeDrawable) {
            val drawable = resolveTargetDrawable()
            if (drawable != null && drawable != workerBoundDrawable) {
                bindDrawableOnWorker(player, drawable, observedVideoHost)
                applyConfigurationOnWorker(player, activeVlcConfig, forceReapply = true)
            }
            applyResizeModeOnWorker(player)
        } else {
            if (workerBoundDrawable != null) {
                unbindDrawableOnWorker(player)
            }
            if (!workerVideoCallbacksAttached) {
                val opaque = ensureWorkerStableRef()
                LibVlcBindings.libvlc_video_set_format_callbacks(
                    player = player,
                    setupCb = vlcVideoSetupCallback.reinterpret(),
                    cleanupCb = vlcVideoCleanupCallback.reinterpret()
                )
                LibVlcBindings.libvlc_video_set_callbacks(
                    player = player,
                    lockCb = vlcVideoLockCallback.reinterpret(),
                    unlockCb = vlcVideoUnlockCallback.reinterpret(),
                    displayCb = vlcVideoDisplayCallback.reinterpret(),
                    opaque = opaque
                )
                workerVideoCallbacksAttached = true
            }
        }
    }

    private fun bindDrawableOnWorker(
        player: COpaquePointer,
        drawable: DesktopNativeVideoDrawable,
        hostSnapshot: DesktopNativeVideoHost?
    ) {
        retainedDrawableHost = hostSnapshot
        workerBoundDrawable = drawable
        when (drawable) {
            is DesktopNativeVideoDrawable.MacosNsView -> {
                LibVlcBindings.libvlc_media_player_set_nsobject(player, drawable.nsViewPtr.toCPointer())
            }
            is DesktopNativeVideoDrawable.Win32Hwnd -> {
                LibVlcBindings.libvlc_media_player_set_hwnd(player, drawable.hwndPtr.toCPointer())
            }
            is DesktopNativeVideoDrawable.X11Window -> {
                LibVlcBindings.libvlc_media_player_set_xwindow(player, drawable.xid.toUInt())
            }
        }
        LibVlcBindings.libvlc_video_set_mouse_input(player, 0u)
        LibVlcBindings.libvlc_video_set_key_input(player, 0u)
        hostSnapshot?.setNativeVideoActive(currentSourceUrl.isNotBlank() && !stoppedIntent)
    }

    private fun unbindDrawableOnWorker(player: COpaquePointer) {
        when (workerBoundDrawable) {
            is DesktopNativeVideoDrawable.MacosNsView -> LibVlcBindings.libvlc_media_player_set_nsobject(player, null)
            is DesktopNativeVideoDrawable.Win32Hwnd -> LibVlcBindings.libvlc_media_player_set_hwnd(player, null)
            is DesktopNativeVideoDrawable.X11Window -> LibVlcBindings.libvlc_media_player_set_xwindow(player, 0u)
            null -> Unit
        }
        workerBoundDrawable = null
        workerLastAppliedResizeKey = null
    }

    private fun applyConfigurationOnWorker(
        player: COpaquePointer,
        config: VlcConfiguration,
        forceReapply: Boolean = false
    ) {
        val (nextModule, nextDevice) = LibVlcBindings.applyAudioConfiguration(
            player = player,
            config = config,
            previousModule = workerLastAppliedAudioModule,
            previousDeviceId = workerLastAppliedAudioDeviceId,
            forceReapply = forceReapply
        )
        workerLastAppliedAudioModule = nextModule
        workerLastAppliedAudioDeviceId = nextDevice
    }

    private fun applyResizeModeOnWorker(player: COpaquePointer) {
        if (!isNativeDrawableActive()) return
        val (dw, dh) = hostDrawableSizePx
        val cropGeometry: String?
        val aspectRatio: String?
        when (resizeModeState) {
            VideoResizeMode.FIT -> {
                cropGeometry = null
                aspectRatio = null
            }
            VideoResizeMode.FILL -> {
                cropGeometry = if (dw > 0 && dh > 0) "$dw:$dh" else null
                aspectRatio = null
            }
            VideoResizeMode.STRETCH -> {
                cropGeometry = null
                aspectRatio = if (dw > 0 && dh > 0) "$dw:$dh" else null
            }
        }
        val nextKey = Triple(resizeModeState, cropGeometry, aspectRatio)
        if (nextKey == workerLastAppliedResizeKey) return
        workerLastAppliedResizeKey = nextKey
        LibVlcBindings.libvlc_video_set_crop_geometry(player, cropGeometry)
        LibVlcBindings.libvlc_video_set_aspect_ratio(player, aspectRatio)
        LibVlcBindings.libvlc_video_set_scale(player, 0f)
    }

    private fun normalizeLocalMediaPath(resolvedUri: String): String {
        val strippedUri = if (
            resolvedUri.length >= 3 &&
            (resolvedUri[0] == '/' || resolvedUri[0] == '\\') &&
            resolvedUri[2] == ':'
        ) {
            resolvedUri.substring(1)
        } else {
            resolvedUri
        }
        return if (
            Platform.osFamily == OsFamily.WINDOWS ||
            (strippedUri.length >= 2 && strippedUri[1] == ':')
        ) {
            strippedUri.replace('/', '\\')
        } else {
            strippedUri
        }
    }

    private fun createMediaOnWorker(
        instance: COpaquePointer,
        url: String,
        config: VlcConfiguration,
        seekOffsetSeconds: Double,
        startPaused: Boolean
    ): COpaquePointer? {
        val isRemote = isRemoteUrl(url)
        workerHttpMediaSource?.markClosing()
        workerLocalMkvMediaSource?.markClosing()
        val httpSource = if (VlcHttpMediaSource.shouldUseCallbackMedia(url)) {
            VlcHttpMediaSource.create(url)
        } else {
            null
        }
        val httpMedia = httpSource?.createVlcMedia(instance)
        val media = if (httpMedia != null) {
            workerHttpMediaSource = httpSource
            httpMedia
        } else {
            httpSource?.dispose()
            if (url.contains("://") && !url.startsWith("file://", ignoreCase = true)) {
                LibVlcBindings.libvlc_media_new_location(instance, url)
            } else {
                val localPath = normalizeLocalMediaPath(url)
                val localMkvSource = VlcLocalMkvMediaSource.tryCreate(localPath)
                val localMkvMedia = localMkvSource?.createVlcMedia(instance)
                if (localMkvMedia != null) {
                    workerLocalMkvMediaSource = localMkvSource
                    localMkvMedia
                } else {
                    localMkvSource?.dispose()
                    LibVlcBindings.libvlc_media_new_path(instance, localPath)
                }
            }
        } ?: return null

        val vlcSeek = if (usesOffsetOrUnseekableStream) 0.0 else seekOffsetSeconds.coerceAtLeast(0.0)
        workerMediaStartOffsetSec = vlcSeek
        val options = VlcPlatformCapabilities.buildMediaOptions(
            config = config,
            seekOffsetSeconds = vlcSeek,
            includeVideoOptions = true,
            allowWindowVoutOption = isNativeDrawableActive(),
            includeHttpReconnect = isRemote,
            isMacOs = Platform.osFamily == OsFamily.MACOSX
        ).toMutableList()
        if (!internalSubtitlesEnabledState) {
            options.add(":no-spu")
        }
        if (startPaused) {
            options.add(":start-paused")
        }
        lastCreatedMediaOptionsForTest = options.toList()
        for (option in options) {
            LibVlcBindings.libvlc_media_add_option(media, option)
        }
        return media
    }

    private fun createBridgeMediaOnWorker(
        instance: COpaquePointer,
        bridge: NativeVlcReadableBridge,
        config: VlcConfiguration,
        seekOffsetSeconds: Double,
        startPaused: Boolean
    ): COpaquePointer? {
        val media = bridge.createVlcMedia(instance) ?: return null
        val vlcSeek = if (usesOffsetOrUnseekableStream || !bridge.isSeekable) 0.0 else seekOffsetSeconds.coerceAtLeast(0.0)
        workerMediaStartOffsetSec = vlcSeek
        val options = VlcPlatformCapabilities.buildMediaOptions(
            config = config,
            seekOffsetSeconds = vlcSeek,
            includeVideoOptions = true,
            allowWindowVoutOption = isNativeDrawableActive(),
            includeHttpReconnect = false,
            isMacOs = Platform.osFamily == OsFamily.MACOSX
        ).toMutableList()
        if (!internalSubtitlesEnabledState) {
            options.add(":no-spu")
        }
        if (startPaused) {
            options.add(":start-paused")
        }
        lastCreatedMediaOptionsForTest = options.toList()
        for (option in options) {
            LibVlcBindings.libvlc_media_add_option(media, option)
        }
        return media
    }

    private fun discardPendingBridge() {
        val stale = pendingReadableBridge ?: return
        pendingReadableBridge = null
        stale.markClosing()
        stale.dispose()
    }

    private fun markActiveHttpSourceClosingOnWorker() {
        workerHttpMediaSource?.markClosing()
        workerLocalMkvMediaSource?.markClosing()
    }

    private fun releaseActiveHttpSourceOnWorker() {
        val httpSrc = workerHttpMediaSource
        if (httpSrc != null) {
            workerHttpMediaSource = null
            httpSrc.dispose()
        }
        val localMkvSrc = workerLocalMkvMediaSource
        if (localMkvSrc != null) {
            workerLocalMkvMediaSource = null
            localMkvSrc.dispose()
        }
    }

    private fun releaseActiveReadableBridgeOnWorker(player: COpaquePointer? = workerVlcPlayer) {
        val bridge = workerActiveReadableBridge
        val httpSrc = workerHttpMediaSource
        if (bridge != null || httpSrc != null) {
            bridge?.markClosing()
            httpSrc?.markClosing()
            if (player != null && LibVlcBindings.isAvailable) {
                workerArmedGeneration = 0L
                workerPlaybackStartedGeneration = 0L
                LibVlcBindings.libvlc_media_player_stop(player)
                LibVlcBindings.libvlc_media_player_set_media(player, null)
            }
            LibVlcBindings.libvlc_media_release(workerCurrentMedia)
            workerCurrentMedia = null
            workerMediaHasStartPaused = false
            if (bridge != null) {
                workerActiveReadableBridge = null
                bridge.dispose()
            }
            releaseActiveHttpSourceOnWorker()
        }
    }

    private fun isDirectFileUrlOrPath(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.startsWith("file://", ignoreCase = true)) return true
        if (trimmed.startsWith("/") && !trimmed.startsWith("//")) return true
        if (trimmed.length >= 3 && trimmed[1] == ':' && (trimmed[2] == '\\' || trimmed[2] == '/')) return true
        return false
    }

    private fun releaseWorkerVlcPlayer() {
        workerArmedGeneration = 0L
        workerPlaybackStartedGeneration = 0L
        val player = workerVlcPlayer
        workerVlcPlayer = null
        detachEventsOnWorker()
        workerActiveReadableBridge?.markClosing()
        markActiveHttpSourceClosingOnWorker()
        if (player != null) {
            // Clear drawable pointer before stop/release to eliminate caopengllayer Close() races.
            unbindDrawableOnWorker(player)
            workerArmedGeneration = 0L
            LibVlcBindings.libvlc_media_player_stop(player)
            LibVlcBindings.libvlc_media_player_set_media(player, null)
            if (workerVideoCallbacksAttached) {
                LibVlcBindings.libvlc_video_set_format_callbacks(player, null, null)
                LibVlcBindings.libvlc_video_set_callbacks(player, null, null, null, null)
                workerVideoCallbacksAttached = false
            }
            LibVlcBindings.libvlc_media_player_release(player)
        }
        LibVlcBindings.libvlc_media_release(workerCurrentMedia)
        workerCurrentMedia = null
        workerMediaHasStartPaused = false
        workerActiveReadableBridge?.dispose()
        workerActiveReadableBridge = null
        releaseActiveHttpSourceOnWorker()

        val analyzerPlayer = workerAnalyzerPlayer
        workerAnalyzerPlayer = null
        if (analyzerPlayer != null) {
            LibVlcBindings.libvlc_media_player_stop(analyzerPlayer)
            LibVlcBindings.libvlc_audio_set_callbacks(analyzerPlayer, null)
            LibVlcBindings.libvlc_media_player_release(analyzerPlayer)
        }
        LibVlcBindings.libvlc_media_release(workerAnalyzerMedia)
        workerAnalyzerMedia = null
        workerAnalyzerLoadedUrl = null

        val inst = workerVlcInstance
        workerVlcInstance = null
        LibVlcBindings.libvlc_release(inst)

        clearSeekBarrierOnWorker()
        workerLastAppliedInstanceArgs = emptyList()
        workerLastAppliedResizeKey = null
        workerRequestedAudioTrackId = null
        workerPendingPauseOnPausable = false
        retainedDrawableHost = null
    }

    private fun clearSeekBarrierOnWorker() {
        workerAwaitingSeekTargetMs = -1L
        workerAwaitingSeekStartMark = null
        pendingSeekBarrierTargetSec = -1.0
    }

    private fun armSeekBarrierOnWorker(seekSec: Double) {
        clearSeekBarrierOnWorker()
        if (seekSec > 0.0 && !usesOffsetOrUnseekableStream) {
            pendingSeekBarrierTargetSec = seekSec
            workerAwaitingSeekTargetMs = (seekSec * 1000.0).toLong()
            workerAwaitingSeekStartMark = TimeSource.Monotonic.markNow()
        }
    }

    private val attachedEventTypes = intArrayOf(
        LibVlcBindings.EVENT_MEDIA_PLAYER_OPENING,
        LibVlcBindings.EVENT_MEDIA_PLAYER_BUFFERING,
        LibVlcBindings.EVENT_MEDIA_PLAYER_PLAYING,
        LibVlcBindings.EVENT_MEDIA_PLAYER_PAUSED,
        LibVlcBindings.EVENT_MEDIA_PLAYER_STOPPED,
        LibVlcBindings.EVENT_MEDIA_PLAYER_END_REACHED,
        LibVlcBindings.EVENT_MEDIA_PLAYER_ENCOUNTERED_ERROR,
        LibVlcBindings.EVENT_MEDIA_PLAYER_TIME_CHANGED,
        LibVlcBindings.EVENT_MEDIA_PLAYER_POSITION_CHANGED,
        LibVlcBindings.EVENT_MEDIA_PLAYER_SEEKABLE_CHANGED,
        LibVlcBindings.EVENT_MEDIA_PLAYER_PAUSABLE_CHANGED,
        LibVlcBindings.EVENT_MEDIA_PLAYER_LENGTH_CHANGED,
        LibVlcBindings.EVENT_MEDIA_PLAYER_VOUT,
        LibVlcBindings.EVENT_MEDIA_PLAYER_ES_ADDED,
        LibVlcBindings.EVENT_MEDIA_PLAYER_ES_DELETED,
        LibVlcBindings.EVENT_MEDIA_PLAYER_ES_SELECTED
    )

    private fun attachEventsOnWorker(player: COpaquePointer) {
        detachEventsOnWorker()
        val em = LibVlcBindings.libvlc_media_player_event_manager(player) ?: return
        val opaque = ensureWorkerStableRef()
        val cb = vlcPlayerEventCallback.reinterpret<ByteVar>()
        for (eventType in attachedEventTypes) {
            LibVlcBindings.libvlc_event_attach(em, eventType, cb, opaque)
        }
        workerEventManager = em
    }

    private fun detachEventsOnWorker() {
        val em = workerEventManager ?: return
        workerEventManager = null
        val opaque = selfStableRef?.asCPointer() ?: return
        val cb = vlcPlayerEventCallback.reinterpret<ByteVar>()
        for (eventType in attachedEventTypes) {
            LibVlcBindings.libvlc_event_detach(em, eventType, cb, opaque)
        }
    }

    // -------------------------------------------------------------------------
    // LibVLC event handling (callback reads payload ONLY -> worker -> Logic thread)
    // -------------------------------------------------------------------------

    internal fun onRawVlcEvent(eventPtr: COpaquePointer?) {
        if (eventPtr == null || disposedFlag.load() != 0) return
        val armedGen = workerArmedGeneration
        val curGen = sessionGeneration.load()
        val type = LibVlcBindings.readEventType(eventPtr)
        if (armedGen == 0L || armedGen != curGen) {
            return
        }
        val floatArg = when (type) {
            LibVlcBindings.EVENT_MEDIA_PLAYER_BUFFERING -> LibVlcBindings.readEventBufferingCache(eventPtr)
            LibVlcBindings.EVENT_MEDIA_PLAYER_POSITION_CHANGED -> LibVlcBindings.readEventPositionChanged(eventPtr)
            else -> 0f
        }
        val longArg = when (type) {
            LibVlcBindings.EVENT_MEDIA_PLAYER_TIME_CHANGED -> LibVlcBindings.readEventTimeChangedMs(eventPtr)
            LibVlcBindings.EVENT_MEDIA_PLAYER_LENGTH_CHANGED -> LibVlcBindings.readEventLengthChangedMs(eventPtr)
            else -> 0L
        }
        val intArg1 = when (type) {
            LibVlcBindings.EVENT_MEDIA_PLAYER_VOUT -> LibVlcBindings.readEventVoutCount(eventPtr)
            LibVlcBindings.EVENT_MEDIA_PLAYER_SEEKABLE_CHANGED -> if (LibVlcBindings.readEventSeekableChanged(eventPtr)) 1 else 0
            LibVlcBindings.EVENT_MEDIA_PLAYER_PAUSABLE_CHANGED -> if (LibVlcBindings.readEventPausableChanged(eventPtr)) 1 else 0
            LibVlcBindings.EVENT_MEDIA_PLAYER_ES_ADDED,
            LibVlcBindings.EVENT_MEDIA_PLAYER_ES_DELETED,
            LibVlcBindings.EVENT_MEDIA_PLAYER_ES_SELECTED -> LibVlcBindings.readEventEsType(eventPtr)
            else -> 0
        }
        val intArg2 = when (type) {
            LibVlcBindings.EVENT_MEDIA_PLAYER_ES_ADDED,
            LibVlcBindings.EVENT_MEDIA_PLAYER_ES_DELETED,
            LibVlcBindings.EVENT_MEDIA_PLAYER_ES_SELECTED -> LibVlcBindings.readEventEsId(eventPtr)
            else -> 0
        }

        commandScope.launch {
            if (disposedFlag.load() != 0 || armedGen != sessionGeneration.load() || armedGen != workerArmedGeneration) {
                return@launch
            }
            handleVlcEventOnWorker(armedGen, type, floatArg, longArg, intArg1, intArg2)
        }
    }

    private fun setBufferingOnWorker(gen: Long, nextBuffering: Boolean) {
        if (nextBuffering && (!playingIntent || stoppedIntent)) {
            return
        }
        val overrideEpoch = bufferingOverrideEpoch.load()
        val prevBuffering = bufferingFlag
        if (nextBuffering) {
            clockAnchorMark = null
            if (!prevBuffering) {
                lastConfirmedPlaybackTimeSec = currentTimeSecState.takeIf { it >= 0.0 } ?: -1.0
            }
        } else if (vlcActuallyPlaying && playingIntent && !stoppedIntent &&
            workerAwaitingSeekTargetMs < 0L && pendingSeekBarrierTargetSec < 0.0
        ) {
            clockAnchorSec = currentTimeSecState
            clockAnchorMark = TimeSource.Monotonic.markNow()
        }
        if (prevBuffering == nextBuffering) return
        bufferingFlag = nextBuffering
        if (nextBuffering && (bufferingOverrideEpoch.load() != overrideEpoch || !playingIntent || stoppedIntent)) {
            bufferingFlag = false
            return
        }
        dispatchLogic(gen) {
            if (bufferingOverrideEpoch.load() != overrideEpoch) {
                return@dispatchLogic
            }
            onBufferingChangedListener?.invoke(nextBuffering)
            onBufferingStateChangedListener?.invoke(nextBuffering)
        }
    }

    private fun handlePlayFailureOnWorker(gen: Long) {
        setBufferingOnWorker(gen, false)
        workerPlaybackStartedGeneration = 0L
        playingIntent = false
        val err = LibVlcBindings.libvlc_errmsg() ?: "libvlc_media_player_play failed"
        dispatchLogic(gen) {
            emitPlayingStateIfChanged(false)
            onErrorListener?.invoke(err)
        }
    }

    private fun handleVlcEventOnWorker(
        gen: Long,
        type: Int,
        floatArg: Float,
        longArg: Long,
        intArg1: Int,
        @Suppress("UNUSED_PARAMETER") intArg2: Int
    ) {
        val player = workerVlcPlayer ?: return
        when (type) {
            LibVlcBindings.EVENT_MEDIA_PLAYER_OPENING -> {
                if (playingIntent && !stoppedIntent) {
                    setBufferingOnWorker(gen, true)
                }
            }
            LibVlcBindings.EVENT_MEDIA_PLAYER_BUFFERING -> {
                val isDone = floatArg >= 99.9f
                val nextBuffering = !isDone && !stoppedIntent && playingIntent
                setBufferingOnWorker(gen, nextBuffering)
                val dur = getDurationSeconds()
                val ranges = if (dur > 0.0) {
                    listOf(0.0 to dur * (floatArg.coerceIn(0f, 100f) / 100.0))
                } else {
                    emptyList()
                }
                if (ranges.isNotEmpty()) {
                    bufferedRangesState = ranges
                    dispatchLogic(gen) {
                        onBufferedRangesChangedListener?.invoke(ranges)
                    }
                }
            }
            LibVlcBindings.EVENT_MEDIA_PLAYER_PLAYING -> {
                vlcActuallyPlaying = true
                setBufferingOnWorker(gen, false)
                val becameReady = !mediaReadyFlag
                mediaReadyFlag = true
                seekableFlag = !usesOffsetOrUnseekableStream && LibVlcBindings.libvlc_media_player_is_seekable(player)
                if (!seekableFlag) {
                    clearSeekBarrierOnWorker()
                }
                val shouldEmitPlaying = playingIntent
                if (playingIntent && workerAwaitingSeekTargetMs < 0L && pendingSeekBarrierTargetSec < 0.0) {
                    clockAnchorSec = currentTimeSecState
                    clockAnchorMark = TimeSource.Monotonic.markNow()
                }

                // Re-assert user speed, volume, mute, and mouse/key input
                LibVlcBindings.libvlc_video_set_mouse_input(player, 0u)
                LibVlcBindings.libvlc_video_set_key_input(player, 0u)
                LibVlcBindings.libvlc_media_player_set_rate(player, speedVal)
                LibVlcBindings.libvlc_audio_set_volume(player, (volumeVal * 100f).toInt())
                LibVlcBindings.libvlc_audio_set_mute(player, if (mutedFlag) 1 else 0)
                applyResizeModeOnWorker(player)
                if (!internalSubtitlesEnabledState) {
                    LibVlcBindings.libvlc_video_set_spu(player, -1)
                }
                refreshTracksOnWorker(player)
                updateNaturalSizeAndAspectOnWorker(player)
                if (!shouldEmitPlaying && !workerMediaHasStartPaused) {
                    if (LibVlcBindings.libvlc_media_player_can_pause(player)) {
                        workerPendingPauseOnPausable = false
                        LibVlcBindings.libvlc_media_player_set_pause(player, 1)
                    } else {
                        workerPendingPauseOnPausable = true
                    }
                } else {
                    workerPendingPauseOnPausable = false
                }
                dispatchLogic(gen) {
                    if (becameReady) {
                        onMediaReadyListener?.invoke()
                    }
                    if (shouldEmitPlaying) {
                        emitPlayingStateIfChanged(true)
                    }
                }
            }
            LibVlcBindings.EVENT_MEDIA_PLAYER_PAUSABLE_CHANGED -> {
                if (intArg1 != 0 && workerPendingPauseOnPausable && !playingIntent) {
                    workerPendingPauseOnPausable = false
                    LibVlcBindings.libvlc_media_player_set_pause(player, 1)
                }
            }
            LibVlcBindings.EVENT_MEDIA_PLAYER_PAUSED -> {
                vlcActuallyPlaying = false
                clockAnchorMark = null
                setBufferingOnWorker(gen, false)
                val becameReady = !mediaReadyFlag
                mediaReadyFlag = true
                if (!internalSubtitlesEnabledState) {
                    LibVlcBindings.libvlc_video_set_spu(player, -1)
                }
                updateNaturalSizeAndAspectOnWorker(player)
                val stillWantsPlay = playingIntent && !stoppedIntent
                if (stillWantsPlay) {
                    workerMediaHasStartPaused = false
                    workerPendingPauseOnPausable = false
                    workerArmedGeneration = gen
                    workerPlaybackStartedGeneration = gen
                    LibVlcBindings.libvlc_media_player_set_pause(player, 0)
                }
                dispatchLogic(gen) {
                    if (becameReady) {
                        onMediaReadyListener?.invoke()
                    }
                    if (!stillWantsPlay) {
                        emitPlayingStateIfChanged(false)
                    }
                }
            }
            LibVlcBindings.EVENT_MEDIA_PLAYER_STOPPED -> {
                workerPlaybackStartedGeneration = 0L
                workerPendingPauseOnPausable = false
                vlcActuallyPlaying = false
                clockAnchorMark = null
                setBufferingOnWorker(gen, false)
                if (playingIntent && !stoppedIntent && workerArmedGeneration == gen) {
                    playingIntent = false
                    clearSeekBarrierOnWorker()
                    val refDur = nativeLengthSecState
                    val eofTolerance = if (refDur > 0.0) minOf(15.0, maxOf(5.0, refDur * 0.05)) else 0.0
                    val nearEof = refDur > 0.0 && currentTimeSecState >= refDur - eofTolerance
                    if (nearEof) {
                        val terminalSec = maxOf(currentTimeSecState, getDurationSeconds())
                        currentTimeSecState = terminalSec
                        clockAnchorSec = terminalSec
                        dispatchLogic(gen) {
                            onEndedListener?.invoke()
                            emitPlayingStateIfChanged(false)
                        }
                    } else {
                        dispatchLogic(gen) {
                            emitPlayingStateIfChanged(false)
                            onErrorListener?.invoke("libvlc playback stopped unexpectedly")
                        }
                    }
                } else if (!playingIntent) {
                    dispatchLogic(gen) {
                        emitPlayingStateIfChanged(false)
                    }
                }
            }
            LibVlcBindings.EVENT_MEDIA_PLAYER_TIME_CHANGED -> {
                if (longArg >= 0L && !(stoppedIntent && !playingIntent)) {
                    applyVlcTimeUpdateOnWorker(gen, longArg / 1000.0, forceEmit = true)
                }
            }
            LibVlcBindings.EVENT_MEDIA_PLAYER_POSITION_CHANGED -> {
                if (!(stoppedIntent && !playingIntent) && floatArg in 0f..1f) {
                    val effectiveDur = getDurationSeconds()
                    if (effectiveDur > 0.0) {
                        val sec = (floatArg.toDouble() * effectiveDur).coerceIn(0.0, effectiveDur)
                        applyVlcTimeUpdateOnWorker(gen, sec, forceEmit = false)
                    }
                }
            }
            LibVlcBindings.EVENT_MEDIA_PLAYER_LENGTH_CHANGED -> {
                if (longArg > 0L) {
                    val durSec = longArg / 1000.0
                    nativeLengthSecState = durSec
                    durationSecState = durSec
                    val becameReady = !mediaReadyFlag
                    if (becameReady) {
                        mediaReadyFlag = true
                    }
                    if (durationSecOverride == null) {
                        dispatchLogic(gen) {
                            if (becameReady) {
                                onMediaReadyListener?.invoke()
                            }
                            onDurationChangedListener?.invoke(durSec)
                        }
                    } else if (becameReady) {
                        dispatchLogic(gen) {
                            onMediaReadyListener?.invoke()
                        }
                    }
                }
            }
            LibVlcBindings.EVENT_MEDIA_PLAYER_VOUT -> {
                if (intArg1 > 0) {
                    LibVlcBindings.libvlc_video_set_mouse_input(player, 0u)
                    LibVlcBindings.libvlc_video_set_key_input(player, 0u)
                    updateNaturalSizeAndAspectOnWorker(player)
                    applyResizeModeOnWorker(player)
                    if (!internalSubtitlesEnabledState) {
                        LibVlcBindings.libvlc_video_set_spu(player, -1)
                    }
                    val becameReady = !mediaReadyFlag
                    mediaReadyFlag = true
                    if (becameReady) {
                        dispatchLogic(gen) { onMediaReadyListener?.invoke() }
                    }
                    if (isNativeDrawableActive()) {
                        DesktopNativeWidget.notifyVBlankWidgetsChanged()
                    }
                }
            }
            LibVlcBindings.EVENT_MEDIA_PLAYER_ES_ADDED,
            LibVlcBindings.EVENT_MEDIA_PLAYER_ES_DELETED,
            LibVlcBindings.EVENT_MEDIA_PLAYER_ES_SELECTED -> {
                if (!internalSubtitlesEnabledState && intArg1 == LibVlcBindings.TRACK_TYPE_TEXT) {
                    LibVlcBindings.libvlc_video_set_spu(player, -1)
                }
                if (type == LibVlcBindings.EVENT_MEDIA_PLAYER_ES_ADDED && intArg1 == LibVlcBindings.TRACK_TYPE_AUDIO) {
                    LibVlcBindings.libvlc_audio_set_volume(player, (volumeVal * 100f).toInt())
                    LibVlcBindings.libvlc_audio_set_mute(player, if (mutedFlag) 1 else 0)
                }
                refreshTracksOnWorker(player)
                updateNaturalSizeAndAspectOnWorker(player)
                dispatchLogic(gen) {
                    onTracksChangedListener?.invoke()
                }
            }
            LibVlcBindings.EVENT_MEDIA_PLAYER_SEEKABLE_CHANGED -> {
                seekableFlag = !usesOffsetOrUnseekableStream && intArg1 != 0
                if (!seekableFlag && vlcActuallyPlaying) {
                    clearSeekBarrierOnWorker()
                }
            }
            LibVlcBindings.EVENT_MEDIA_PLAYER_END_REACHED -> {
                workerPlaybackStartedGeneration = 0L
                vlcActuallyPlaying = false
                clockAnchorMark = null
                val url = currentSourceUrl
                if (loopEnabled && !callbackStreamActiveFlag && url.isNotBlank() && disposedFlag.load() == 0) {
                    // Restart cleanly WITHOUT :start-paused so looped playback plays continuously.
                    setBufferingOnWorker(gen, false)
                    clearSeekBarrierOnWorker()
                    playingIntent = true
                    currentTimeSecState = 0.0
                    reopenUrlMediaOnWorker(gen = gen, url = url, resumeOffsetSec = 0.0)
                } else {
                    val refDur = nativeLengthSecState.takeIf { it > 0.0 } ?: durationSecState
                    if (refDur > 0.0) {
                        val eofTolerance = minOf(15.0, maxOf(5.0, refDur * 0.05))
                        if (currentTimeSecState >= refDur - eofTolerance) {
                            val terminalSec = maxOf(currentTimeSecState, getDurationSeconds())
                            currentTimeSecState = terminalSec
                            clockAnchorSec = terminalSec
                        }
                    }
                    clearSeekBarrierOnWorker()
                    val httpFailed = workerHttpMediaSource?.failedWithError == true ||
                        workerHttpMediaSource?.eofTruncated == true
                    if (!playingIntent && !stoppedIntent && isRemoteUrl(url)) {
                        // Paused when the remote stream ended/dropped: preserve position and reopen lazily on resume.
                        workerNeedsReopenOnResume = true
                        setBufferingOnWorker(gen, false)
                    } else if (httpFailed && !stoppedIntent && isRemoteUrl(url)) {
                        // Truncated or errored HTTP callback stream: never emit fake onEnded.
                        workerResumeOnReconnect = true
                        playingIntent = false
                        setBufferingOnWorker(gen, false)
                        dispatchLogic(gen) {
                            emitPlayingStateIfChanged(false)
                            onErrorListener?.invoke("HTTP stream truncated before end of media")
                        }
                    } else {
                        playingIntent = false
                        workerResumeOnReconnect = false
                        setBufferingOnWorker(gen, false)
                        dispatchLogic(gen) {
                            onEndedListener?.invoke()
                            emitPlayingStateIfChanged(false)
                        }
                    }
                }
            }
            LibVlcBindings.EVENT_MEDIA_PLAYER_ENCOUNTERED_ERROR -> {
                workerPlaybackStartedGeneration = 0L
                clearSeekBarrierOnWorker()
                clockAnchorMark = null
                val wasPlaying = playingIntent
                val isRemote = isRemoteUrl(currentSourceUrl)
                vlcActuallyPlaying = false
                setBufferingOnWorker(gen, false)
                if (!wasPlaying && !stoppedIntent && isRemote) {
                    // Paused when remote connection errored: do not emit onError; reopen on play().
                    workerNeedsReopenOnResume = true
                } else {
                    if (wasPlaying && !stoppedIntent && isRemote) {
                        workerResumeOnReconnect = true
                    } else {
                        workerResumeOnReconnect = false
                    }
                    playingIntent = false
                    val err = LibVlcBindings.libvlc_errmsg() ?: "libvlc playback error"
                    dispatchLogic(gen) {
                        emitPlayingStateIfChanged(false)
                        onErrorListener?.invoke(err)
                    }
                }
            }
        }
    }

    private fun applyVlcTimeUpdateOnWorker(gen: Long, sec: Double, forceEmit: Boolean) {
        val awaitingMs = workerAwaitingSeekTargetMs
        if (awaitingMs >= 0L) {
            val targetSec = awaitingMs / 1000.0
            val toleranceSec = if (targetSec >= 15.0) 10.0 else minOf(3.5, maxOf(0.75, targetSec * 0.5))
            val isSpuriousOrigin = (targetSec >= 15.0 && sec < 2.0) ||
                (targetSec >= 1.0 && sec < minOf(1.0, targetSec * 0.4))
            val elapsedMs = workerAwaitingSeekStartMark?.elapsedNow()?.inWholeMilliseconds ?: 0L
            val settled = !isSpuriousOrigin && abs(sec - targetSec) <= toleranceSec
            val timedOut = elapsedMs >= SEEK_BARRIER_TIMEOUT_MS
            if (!settled && !timedOut) {
                return
            }
            workerAwaitingSeekTargetMs = -1L
            workerAwaitingSeekStartMark = null
        }
        pendingSeekBarrierTargetSec = -1.0
        if (forceEmit) {
            val prevConfirmedSec = lastConfirmedPlaybackTimeSec
            var clearedViaProgress = false
            if (playingIntent && !stoppedIntent) {
                val hasForwardProgress = (prevConfirmedSec >= 0.0 && sec > prevConfirmedSec + 0.05) ||
                    (prevConfirmedSec < 0.0 && sec > 0.1)
                if (hasForwardProgress) {
                    vlcActuallyPlaying = true
                    setBufferingOnWorker(gen, false)
                    clearedViaProgress = true
                }
            }
            if (!bufferingFlag || clearedViaProgress || prevConfirmedSec < 0.0 || sec < prevConfirmedSec) {
                lastConfirmedPlaybackTimeSec = sec
            }
        }
        currentTimeSecState = sec
        clockAnchorSec = sec
        clockAnchorMark = if (vlcActuallyPlaying && playingIntent && !bufferingFlag) {
            TimeSource.Monotonic.markNow()
        } else {
            null
        }
        if (forceEmit || lastDispatchedTimeSec < 0.0 || abs(sec - lastDispatchedTimeSec) >= 0.10) {
            lastDispatchedTimeSec = sec
            dispatchLogic(gen) {
                onTimeUpdateListener?.invoke(sec)
            }
        }
    }

    private fun updateNaturalSizeAndAspectOnWorker(player: COpaquePointer) {
        val sizePair = LibVlcBindings.libvlc_video_get_size(player, 0u)
        val mediaInfo = workerCurrentMedia?.let { LibVlcBindings.libvlc_media_get_primary_video_track(it) }
        val w = sizePair?.first ?: mediaInfo?.width ?: 0
        val h = sizePair?.second ?: mediaInfo?.height ?: 0
        if (w > 0 && h > 0) {
            naturalVideoWidthCached = w
            naturalVideoHeightCached = h
            val dar = if (mediaInfo != null && mediaInfo.width > 0 && mediaInfo.height > 0) {
                val baseDar = if (mediaInfo.sarNum > 0 && mediaInfo.sarDen > 0) {
                    (mediaInfo.width.toDouble() * mediaInfo.sarNum.toDouble()) /
                        (mediaInfo.height.toDouble() * mediaInfo.sarDen.toDouble())
                } else {
                    mediaInfo.width.toDouble() / mediaInfo.height.toDouble()
                }
                val swapped = mediaInfo.orientation in 4..7
                val oriented = if (swapped && baseDar > 0.0) 1.0 / baseDar else baseDar
                oriented.toFloat()
            } else {
                w.toFloat() / h.toFloat()
            }
            if (dar.isFinite() && dar > 0.01f) {
                detectedVideoAspectRatio = dar
            }
        }
    }

    private fun refreshTracksOnWorker(player: COpaquePointer) {
        val rawAudio = LibVlcBindings.readAudioTrackDescriptions(player).filter { it.first != -1 }
        var curAudio = LibVlcBindings.libvlc_audio_get_track(player)
        val wantedAudio = desiredAudioTrackId
        if (wantedAudio != null && rawAudio.isNotEmpty() && (vlcActuallyPlaying || curAudio != -1)) {
            val resolved = resolveTrackId(rawAudio, wantedAudio)
            if (resolved != null && resolved != curAudio && resolved != workerRequestedAudioTrackId) {
                val rc = LibVlcBindings.libvlc_audio_set_track(player, resolved)
                if (rc == 0) {
                    workerRequestedAudioTrackId = resolved
                }
                val refreshedCur = LibVlcBindings.libvlc_audio_get_track(player)
                curAudio = when {
                    refreshedCur == resolved -> resolved
                    rc == 0 && (refreshedCur == -1 || refreshedCur == curAudio) -> resolved
                    rawAudio.any { it.first == refreshedCur } -> refreshedCur
                    else -> curAudio
                }
            }
        }
        cachedAudioTracks = rawAudio.map { (id, desc) ->
            MediaTrackInfo(
                id = id.toString(),
                label = desc,
                language = "und",
                isSelected = id == curAudio
            )
        }

        val rawSubs = LibVlcBindings.readSubtitleTrackDescriptions(player).filter { it.first != -1 }
        val curSub = LibVlcBindings.libvlc_video_get_spu(player)
        cachedSubtitleTracks = if (rawSubs.isNotEmpty()) {
            rawSubs.map { (id, desc) ->
                SubtitleTrackInfo(
                    id = id.toString(),
                    label = desc,
                    language = "und",
                    isSelected = id == curSub
                )
            }
        } else {
            externalSubtitles.toList()
        }
        if (subtitleDisabledByUser || !internalSubtitlesEnabledState) {
            if (curSub != -1) {
                LibVlcBindings.libvlc_video_set_spu(player, -1)
            }
        } else {
            val wantedSub = pendingSubtitleTrackId
            if (wantedSub != null && rawSubs.isNotEmpty()) {
                resolveTrackId(rawSubs, wantedSub)?.let { resolved ->
                    pendingSubtitleTrackId = null
                    if (resolved != curSub) {
                        LibVlcBindings.libvlc_video_set_spu(player, resolved)
                    }
                }
            }
        }
    }

    private fun resolveTrackId(descriptions: List<Pair<Int, String>>, trackId: String): Int? =
        if (trackId.startsWith("index:")) {
            trackId.removePrefix("index:").toIntOrNull()?.let { idx -> descriptions.getOrNull(idx)?.first }
        } else {
            val id = trackId.toIntOrNull()
            when {
                id != null && descriptions.any { it.first == id } -> id
                id != null -> descriptions.getOrNull(id)?.first
                else -> null
            }
        }

    // -------------------------------------------------------------------------
    // Public VideoPlayerNativeImpl Contract
    // -------------------------------------------------------------------------

    private fun updateNetworkMonitorSubscription(url: String, isCallbackStream: Boolean) {
        if (!isCallbackStream && isRemoteUrl(url) && disposedFlag.load() == 0) {
            if (networkListenerUnsubscribe == null) {
                networkListenerUnsubscribe = DesktopVlcNetworkMonitor.addListener { isOnline ->
                    handleNetworkConnectivityChanged(isOnline)
                }
            }
        } else {
            networkListenerUnsubscribe?.invoke()
            networkListenerUnsubscribe = null
        }
    }

    private fun handleNetworkConnectivityChanged(isOnline: Boolean) {
        if (disposedFlag.load() != 0) return
        if (callbackStreamActiveFlag || !isRemoteUrl(currentSourceUrl)) return
        val gen = sessionGeneration.load()
        enqueueCommand(gen) {
            val url = currentSourceUrl
            if (callbackStreamActiveFlag || !isRemoteUrl(url)) return@enqueueCommand
            if (!isOnline) {
                workerNetworkInterrupted = true
                if (!playingIntent) {
                    workerNeedsReopenOnResume = true
                }
                return@enqueueCommand
            }
            val vlcState = workerVlcPlayer?.let { LibVlcBindings.libvlc_media_player_get_state(it) } ?: 0
            val needsRecovery = workerNetworkInterrupted || vlcState in 5..7
            workerNetworkInterrupted = false
            if (!needsRecovery || stoppedIntent) return@enqueueCommand
            if (workerResumeOnReconnect || playingIntent) {
                workerResumeOnReconnect = false
                playingIntent = true
                val resumeSec = getCurrentTimeSeconds().coerceAtLeast(0.0)
                reopenUrlMediaOnWorker(gen = gen, url = url, resumeOffsetSec = resumeSec)
            } else {
                workerNeedsReopenOnResume = true
            }
        }
    }

    private fun reopenUrlMediaOnWorker(
        gen: Long,
        url: String,
        resumeOffsetSec: Double
    ) {
        val player = ensureWorkerVlcPlayer(activeVlcConfig) ?: return
        val inst = workerVlcInstance ?: return
        if (isNativeDrawableActive()) {
            resolveTargetDrawable()?.let { drawable ->
                if (drawable != workerBoundDrawable) {
                    bindDrawableOnWorker(player, drawable, observedVideoHost)
                    applyConfigurationOnWorker(player, activeVlcConfig, forceReapply = true)
                }
            }
        }
        markActiveHttpSourceClosingOnWorker()
        if (workerCurrentMedia != null || LibVlcBindings.libvlc_media_player_get_state(player) != 0) {
            workerArmedGeneration = 0L
            workerPlaybackStartedGeneration = 0L
            LibVlcBindings.libvlc_media_player_stop(player)
        } else {
            workerPlaybackStartedGeneration = 0L
        }
        vlcActuallyPlaying = false
        clockAnchorMark = null
        lastConfirmedPlaybackTimeSec = -1.0
        LibVlcBindings.libvlc_media_player_set_media(player, null)
        LibVlcBindings.libvlc_media_release(workerCurrentMedia)
        workerCurrentMedia = null
        releaseActiveHttpSourceOnWorker()
        workerMediaHasStartPaused = false
        workerPendingPauseOnPausable = false
        workerLastAppliedResizeKey = null
        workerRequestedAudioTrackId = null
        workerNeedsReopenOnResume = false
        armSeekBarrierOnWorker(resumeOffsetSec)
        val fresh = createMediaOnWorker(
            instance = inst,
            url = url,
            config = activeVlcConfig,
            seekOffsetSeconds = resumeOffsetSec,
            startPaused = false
        )
        workerCurrentMedia = fresh
        LibVlcBindings.libvlc_audio_set_volume(player, (volumeVal * 100f).toInt())
        LibVlcBindings.libvlc_audio_set_mute(player, if (mutedFlag) 1 else 0)
        if (fresh != null) {
            LibVlcBindings.libvlc_media_player_set_media(player, fresh)
            workerArmedGeneration = gen
            val rc = LibVlcBindings.libvlc_media_player_play(player)
            if (rc < 0) {
                handlePlayFailureOnWorker(gen)
            } else {
                workerPlaybackStartedGeneration = gen
            }
        }
        if (attachedAnalyzer != null && !callbackStreamActiveFlag && url.isNotBlank()) {
            syncAnalyzerTapMediaOnWorker(url, resumeOffsetSec)
            workerAnalyzerPlayer?.let { tapPlayer ->
                LibVlcBindings.libvlc_media_player_play(tapPlayer)
            }
        }
    }

    private fun resetStateForNewSource(
        rawUrl: String,
        effectiveUrl: String,
        effectiveOptions: MediaSourceOptions
    ) {
        val initialSeekSec = effectiveOptions.seekOffsetSeconds.coerceAtLeast(0.0)
        val durationOverrideSeconds = effectiveOptions.durationOverrideSeconds
        val wasBuffering = bufferingFlag
        currentRawSourceUrl = rawUrl
        currentSourceUrl = effectiveUrl
        currentTimelineOriginIsSeekOffset = effectiveOptions.timelineOriginIsSeekOffset
        currentByteRangeSeekable = effectiveOptions.byteRangeSeekable
        durationSecOverride = durationOverrideSeconds
        stoppedIntent = false
        currentTimeSecState = initialSeekSec
        clockAnchorSec = initialSeekSec
        clockAnchorMark = null
        lastDispatchedTimeSec = -1.0
        lastConfirmedPlaybackTimeSec = -1.0
        workerNetworkInterrupted = false
        workerNeedsReopenOnResume = false
        workerMediaStartOffsetSec = if (usesOffsetOrUnseekableStream) 0.0 else initialSeekSec
        pendingSeekBarrierTargetSec = if (initialSeekSec > 0.0 && !usesOffsetOrUnseekableStream) initialSeekSec else -1.0
        durationSecState = durationOverrideSeconds ?: 0.0
        nativeLengthSecState = 0.0
        mediaReadyFlag = false
        vlcActuallyPlaying = false
        bufferingFlag = false
        bufferingOverrideEpoch.incrementAndFetch()
        seekableFlag = currentByteRangeSeekable
        frameSwapCounter = 0L
        lastVBlankObservedSwapCount = -1L
        naturalVideoWidthCached = 0
        naturalVideoHeightCached = 0
        detectedVideoAspectRatio = null
        cachedAudioTracks = emptyList()
        cachedSubtitleTracks = emptyList()
        desiredAudioTrackId = null
        pendingSubtitleTrackId = null
        externalSubtitles.clear()
        DesktopNativeWidget.notifyInteractiveSurfaceReset(nativeWidget)
        nativeWidget.attributes["videoSource"] = rawUrl
        nativeWidget.attributes["src"] = rawUrl
        nativeWidget.attributes["videoUri"] = rawUrl
        if (wasBuffering) {
            onBufferingChangedListener?.invoke(false)
            onBufferingStateChangedListener?.invoke(false)
        }
        updateNetworkMonitorSubscription(effectiveUrl, callbackStreamActiveFlag)
    }

    override fun setSource(url: String, options: MediaSourceOptions) {
        if (disposedFlag.load() != 0) return
        val resolved = MediaExtension.resolveMediaSource(url, options)
        val effectiveUrl = resolved.resolvedUrl.orEmpty()
        val effectiveOptions = resolved.options
        val initialSeekSec = effectiveOptions.seekOffsetSeconds.coerceAtLeast(0.0)
        val durationOverrideSeconds = effectiveOptions.durationOverrideSeconds

        resourceResolveGeneration.incrementAndFetch()
        val gen = sessionGeneration.incrementAndFetch()
        discardPendingBridge()
        callbackStreamActiveFlag = false
        resetStateForNewSource(url, effectiveUrl, effectiveOptions)

        if (effectiveUrl.isNotBlank() && !LibVlcBindings.isAvailable) {
            observedVideoHost?.setNativeVideoActive(false)
            enqueueCommand(gen) {
                releaseActiveReadableBridgeOnWorker(workerVlcPlayer)
                workerVlcPlayer?.let { p ->
                    unbindDrawableOnWorker(p)
                    workerArmedGeneration = 0L
                    LibVlcBindings.libvlc_media_player_stop(p)
                }
                workerAnalyzerPlayer?.let { LibVlcBindings.libvlc_media_player_stop(it) }
            }
            onErrorListener?.invoke("libvlc runtime is unavailable on $platformName")
            DesktopNativeWidget.notifyVBlankWidgetsChanged()
            return
        }

        if (effectiveUrl.startsWith("data:", ignoreCase = true)) {
            val bytes = DataUrlCodec.decodeBytes(effectiveUrl)
            if (bytes != null) {
                val bridge = NativeVlcReadableBridge.fromBytes(bytes)
                openBridgeMedia(bridge, url, effectiveOptions)
            } else {
                onErrorListener?.invoke("Invalid data URL media source")
            }
            return
        }

        val shouldStartPaused = !playingIntent && preloadModeState != MediaPreloadMode.NONE && effectiveUrl.isNotBlank()
        val config = MediaExtension.vlcConfiguration
        activeVlcConfig = config
        val analyzer = attachedAnalyzer
        val useNativeDrawable = isNativeDrawableActive()
        observedVideoHost?.setNativeVideoActive(useNativeDrawable && effectiveUrl.isNotBlank())
        val targetDrawable = if (useNativeDrawable) resolveTargetDrawable() else null
        val hostSnapshot = observedVideoHost

        enqueueCommand(gen) {
            releaseActiveReadableBridgeOnWorker(workerVlcPlayer)
            val player = ensureWorkerVlcPlayer(config) ?: return@enqueueCommand
            val preStopState = LibVlcBindings.libvlc_media_player_get_state(player)
            if (workerCurrentMedia != null || preStopState != 0) {
                workerArmedGeneration = 0L
                workerPlaybackStartedGeneration = 0L
                LibVlcBindings.libvlc_media_player_stop(player)
            } else {
                workerPlaybackStartedGeneration = 0L
            }
            workerLastAppliedResizeKey = null
            workerRequestedAudioTrackId = null
            workerPendingPauseOnPausable = false
            if (targetDrawable != null && targetDrawable != workerBoundDrawable) {
                bindDrawableOnWorker(player, targetDrawable, hostSnapshot)
                applyConfigurationOnWorker(player, config, forceReapply = true)
            }
            LibVlcBindings.libvlc_media_release(workerCurrentMedia)
            workerCurrentMedia = null
            workerMediaHasStartPaused = false
            armSeekBarrierOnWorker(initialSeekSec)
            if (effectiveUrl.isNotBlank()) {
                val inst = workerVlcInstance ?: return@enqueueCommand
                val startPausedNow = shouldStartPaused && !playingIntent
                val autoPlayNow = playingIntent || startPausedNow
                val media = createMediaOnWorker(
                    instance = inst,
                    url = effectiveUrl,
                    config = config,
                    seekOffsetSeconds = initialSeekSec,
                    startPaused = startPausedNow
                )
                workerCurrentMedia = media
                workerMediaHasStartPaused = startPausedNow
                LibVlcBindings.libvlc_audio_set_volume(player, (volumeVal * 100f).toInt())
                LibVlcBindings.libvlc_audio_set_mute(player, if (mutedFlag) 1 else 0)
                if (media != null) {
                    LibVlcBindings.libvlc_media_player_set_media(player, media)
                    workerArmedGeneration = gen
                    if (autoPlayNow) {
                        val rc = LibVlcBindings.libvlc_media_player_play(player)
                        if (rc < 0) {
                            handlePlayFailureOnWorker(gen)
                        } else {
                            workerPlaybackStartedGeneration = gen
                        }
                    }
                }
                if (analyzer != null) {
                    syncAnalyzerTapMediaOnWorker(effectiveUrl, initialSeekSec)
                    if (playingIntent) {
                        workerAnalyzerPlayer?.let { LibVlcBindings.libvlc_media_player_play(it) }
                    }
                }
            } else {
                workerArmedGeneration = 0L
                LibVlcBindings.libvlc_media_player_stop(player)
                LibVlcBindings.libvlc_media_player_set_media(player, null)
                LibVlcBindings.libvlc_audio_set_volume(player, (volumeVal * 100f).toInt())
                LibVlcBindings.libvlc_audio_set_mute(player, if (mutedFlag) 1 else 0)
            }
        }

        if (url.isNotBlank() && resolved.resolvedUrl == null) {
            mediaReadyFlag = true
            onMediaReadyListener?.invoke()
        }
        if (durationOverrideSeconds != null) {
            dispatchLogic(gen) {
                onDurationChangedListener?.invoke(durationOverrideSeconds)
            }
        }
        DesktopNativeWidget.notifyVBlankWidgetsChanged()
    }

    override fun setSourceResource(resId: ResourceID, options: MediaSourceOptions) {
        if (disposedFlag.load() != 0) return
        val resolvedUrl = ResourceResolver.getUrl(resId)
        if (isDirectFileUrlOrPath(resolvedUrl)) {
            setSource(resolvedUrl, options)
            return
        }
        val sourceLabel = resolvedUrl.ifBlank { "genericui-res://${resId.canonicalRelativePath}" }
        val embeddedBytes = if (resId.type.isReadable) ResourceResolver.getBytes(resId) else null
        if (embeddedBytes != null) {
            if (!LibVlcBindings.isAvailable) {
                resourceResolveGeneration.incrementAndFetch()
                val gen = sessionGeneration.incrementAndFetch()
                discardPendingBridge()
                callbackStreamActiveFlag = false
                resetStateForNewSource(sourceLabel, sourceLabel, options)
                observedVideoHost?.setNativeVideoActive(false)
                enqueueCommand(gen) {
                    releaseActiveReadableBridgeOnWorker(workerVlcPlayer)
                }
                onErrorListener?.invoke("libvlc runtime is unavailable on $platformName")
                DesktopNativeWidget.notifyVBlankWidgetsChanged()
                return
            }
            val bridge = NativeVlcReadableBridge.fromBytes(embeddedBytes)
            openBridgeMedia(bridge, sourceLabel, options)
            return
        }
        val resolveGen = resourceResolveGeneration.incrementAndFetch()
        GenericUiThreading.runOnLogicAsync {
            if (disposedFlag.load() != 0 || resolveGen != resourceResolveGeneration.load()) return@runOnLogicAsync
            val readable = if (resId.type.isReadable) ResourceResolver.openReadable(resId) else null
            if (readable != null) {
                if (disposedFlag.load() != 0 || resolveGen != resourceResolveGeneration.load()) {
                    try { readable.close() } catch (t: Throwable) {
                        if (t is CancellationException || t is Error) throw t
                        logger.warn("Failed closing stale readable resource:", t.message ?: t)
                    }
                    return@runOnLogicAsync
                }
                setSourceReadable(readable, mimeType = null, contentLength = null, options = options)
            } else if (resolvedUrl.isNotBlank()) {
                setSource(resolvedUrl, options)
            } else {
                onErrorListener?.invoke("Resource media unavailable: ${resId.canonicalRelativePath}")
            }
        }
    }

    override fun setSourceReadable(
        readable: KNodeReadable,
        mimeType: String?,
        contentLength: Long?,
        options: MediaSourceOptions
    ) {
        if (disposedFlag.load() != 0) {
            try { readable.close() } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                logger.warn("Failed closing readable on disposed player:", t.message ?: t)
            }
            return
        }
        if (!LibVlcBindings.isAvailable) {
            try { readable.close() } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                logger.warn("Failed closing readable when libvlc unavailable:", t.message ?: t)
            }
            resourceResolveGeneration.incrementAndFetch()
            val gen = sessionGeneration.incrementAndFetch()
            discardPendingBridge()
            callbackStreamActiveFlag = false
            val syntheticUrl = "genericui-stream://knode/$gen"
            resetStateForNewSource(syntheticUrl, syntheticUrl, options)
            observedVideoHost?.setNativeVideoActive(false)
            enqueueCommand(gen) {
                releaseActiveReadableBridgeOnWorker(workerVlcPlayer)
            }
            onErrorListener?.invoke("libvlc runtime is unavailable on $platformName")
            DesktopNativeWidget.notifyVBlankWidgetsChanged()
            return
        }
        val bridge = NativeVlcReadableBridge.fromReadable(readable, contentLength)
        openBridgeMedia(bridge, bridge.syntheticUrl, options)
    }

    private fun openBridgeMedia(
        bridge: NativeVlcReadableBridge,
        logicalLabel: String,
        options: MediaSourceOptions
    ) {
        resourceResolveGeneration.incrementAndFetch()
        val gen = sessionGeneration.incrementAndFetch()
        discardPendingBridge()
        pendingReadableBridge = bridge
        callbackStreamActiveFlag = true

        val normalizedOptions = options.copy(byteRangeSeekable = bridge.isSeekable)
        val initialSeekSec = normalizedOptions.seekOffsetSeconds.coerceAtLeast(0.0)
        resetStateForNewSource(logicalLabel, bridge.syntheticUrl, normalizedOptions)

        val shouldStartPaused = !playingIntent && preloadModeState != MediaPreloadMode.NONE
        val config = MediaExtension.vlcConfiguration
        activeVlcConfig = config
        val useNativeDrawable = isNativeDrawableActive()
        observedVideoHost?.setNativeVideoActive(useNativeDrawable)
        val targetDrawable = if (useNativeDrawable) resolveTargetDrawable() else null
        val hostSnapshot = observedVideoHost

        enqueueCommand(gen) {
            releaseActiveReadableBridgeOnWorker(workerVlcPlayer)
            workerAnalyzerPlayer?.let { LibVlcBindings.libvlc_media_player_stop(it) }
            if (pendingReadableBridge !== bridge) {
                bridge.markClosing()
                bridge.dispose()
                return@enqueueCommand
            }
            pendingReadableBridge = null

            val player = ensureWorkerVlcPlayer(config)
            val inst = workerVlcInstance
            if (player == null || inst == null) {
                bridge.markClosing()
                bridge.dispose()
                return@enqueueCommand
            }
            if (workerCurrentMedia != null || LibVlcBindings.libvlc_media_player_get_state(player) != 0) {
                workerArmedGeneration = 0L
                workerPlaybackStartedGeneration = 0L
                LibVlcBindings.libvlc_media_player_stop(player)
            } else {
                workerPlaybackStartedGeneration = 0L
            }
            LibVlcBindings.libvlc_media_release(workerCurrentMedia)
            workerCurrentMedia = null
            workerMediaHasStartPaused = false
            workerLastAppliedResizeKey = null
            workerRequestedAudioTrackId = null
            workerPendingPauseOnPausable = false
            workerActiveReadableBridge = bridge
            if (targetDrawable != null && targetDrawable != workerBoundDrawable) {
                bindDrawableOnWorker(player, targetDrawable, hostSnapshot)
                applyConfigurationOnWorker(player, config, forceReapply = true)
            }
            armSeekBarrierOnWorker(initialSeekSec)
            LibVlcBindings.libvlc_audio_set_volume(player, (volumeVal * 100f).toInt())
            LibVlcBindings.libvlc_audio_set_mute(player, if (mutedFlag) 1 else 0)

            val startPausedNow = shouldStartPaused && !playingIntent
            val autoPlayNow = playingIntent || startPausedNow
            val media = createBridgeMediaOnWorker(
                instance = inst,
                bridge = bridge,
                config = config,
                seekOffsetSeconds = initialSeekSec,
                startPaused = startPausedNow
            )
            if (media == null) {
                workerActiveReadableBridge = null
                bridge.markClosing()
                bridge.dispose()
                dispatchLogic(gen) {
                    onErrorListener?.invoke(LibVlcBindings.libvlc_errmsg() ?: "Failed to create LibVLC callback media")
                }
                return@enqueueCommand
            }
            workerCurrentMedia = media
            workerMediaHasStartPaused = startPausedNow
            LibVlcBindings.libvlc_media_player_set_media(player, media)
            workerArmedGeneration = gen
            if (autoPlayNow) {
                val rc = LibVlcBindings.libvlc_media_player_play(player)
                if (rc < 0) {
                    handlePlayFailureOnWorker(gen)
                } else {
                    workerPlaybackStartedGeneration = gen
                }
            }
        }

        normalizedOptions.durationOverrideSeconds?.let { dur ->
            dispatchLogic(gen) { onDurationChangedListener?.invoke(dur) }
        }
        mediaReadyFlag = true
        onMediaReadyListener?.invoke()
        DesktopNativeWidget.notifyVBlankWidgetsChanged()
    }

    override fun updateDurationOverride(durationSeconds: Double) {
        if (durationSeconds.isFinite() && durationSeconds > 0.0 && durationSecOverride != durationSeconds) {
            durationSecOverride = durationSeconds
            durationSecState = durationSeconds
            onDurationChangedListener?.invoke(durationSeconds)
        }
    }

    override fun play() {
        if (disposedFlag.load() != 0) return
        val wasPlaying = playingIntent
        stoppedIntent = false
        playingIntent = true
        if (!wasPlaying) {
            emitPlayingStateIfChanged(true)
        }

        val url = currentSourceUrl
        val isCallback = callbackStreamActiveFlag
        if (url.isBlank() && !isCallback) {
            DesktopNativeWidget.notifyVBlankWidgetsChanged()
            return
        }

        val gen = sessionGeneration.load()
        val config = MediaExtension.vlcConfiguration
        activeVlcConfig = config
        val useNativeDrawable = isNativeDrawableActive()
        observedVideoHost?.setNativeVideoActive(useNativeDrawable && (url.isNotBlank() || isCallback))
        val targetDrawable = if (useNativeDrawable) resolveTargetDrawable() else null
        val hostSnapshot = observedVideoHost
        val analyzer = attachedAnalyzer
        val resumeOffsetSec = getCurrentTimeSeconds().coerceAtLeast(0.0)

        enqueueCommand(gen) {
            workerPendingPauseOnPausable = false
            val player = ensureWorkerVlcPlayer(config) ?: return@enqueueCommand
            if (targetDrawable != null && targetDrawable != workerBoundDrawable) {
                bindDrawableOnWorker(player, targetDrawable, hostSnapshot)
                applyConfigurationOnWorker(player, config, forceReapply = true)
            }
            val vlcState = LibVlcBindings.libvlc_media_player_get_state(player)
            val activeBridge = workerActiveReadableBridge
            val needsStartTimeReopen = vlcState == 0 && !usesOffsetOrUnseekableStream &&
                abs(resumeOffsetSec - workerMediaStartOffsetSec) > 0.5
            if (activeBridge == null && (
                    workerNeedsReopenOnResume ||
                        needsStartTimeReopen ||
                        workerCurrentMedia == null ||
                        vlcState == 6 || vlcState == 7 || vlcState == 5
                    )
            ) {
                reopenUrlMediaOnWorker(gen = gen, url = url, resumeOffsetSec = resumeOffsetSec)
                return@enqueueCommand
            }
            workerNeedsReopenOnResume = false
            // vlc state 4 = libvlc_Paused
            if (vlcState == 4) {
                workerMediaHasStartPaused = false
                LibVlcBindings.libvlc_audio_set_volume(player, (volumeVal * 100f).toInt())
                LibVlcBindings.libvlc_audio_set_mute(player, if (mutedFlag) 1 else 0)
                workerArmedGeneration = gen
                workerPlaybackStartedGeneration = gen
                LibVlcBindings.libvlc_media_player_set_pause(player, 0)
            } else {
                if (activeBridge != null) {
                    if (activeBridge.isSeekable && (workerCurrentMedia == null || (vlcState == 0 && workerPlaybackStartedGeneration != gen) || vlcState == 6 || vlcState == 7 || vlcState == 5)) {
                        val inst = workerVlcInstance ?: return@enqueueCommand
                        workerArmedGeneration = 0L
                        workerPlaybackStartedGeneration = 0L
                        LibVlcBindings.libvlc_media_player_stop(player)
                        workerLastAppliedResizeKey = null
                        workerRequestedAudioTrackId = null
                        LibVlcBindings.libvlc_media_release(workerCurrentMedia)
                        armSeekBarrierOnWorker(resumeOffsetSec)
                        val fresh = createBridgeMediaOnWorker(
                            instance = inst,
                            bridge = activeBridge,
                            config = config,
                            seekOffsetSeconds = resumeOffsetSec,
                            startPaused = false
                        )
                        workerCurrentMedia = fresh
                        workerMediaHasStartPaused = false
                        LibVlcBindings.libvlc_audio_set_volume(player, (volumeVal * 100f).toInt())
                        LibVlcBindings.libvlc_audio_set_mute(player, if (mutedFlag) 1 else 0)
                        LibVlcBindings.libvlc_media_player_set_media(player, fresh)
                    } else if (!workerMediaHasStartPaused) {
                        workerMediaHasStartPaused = false
                    }
                }
                if (workerAwaitingSeekTargetMs >= 0L) {
                    workerAwaitingSeekStartMark = TimeSource.Monotonic.markNow()
                }
                if (workerCurrentMedia != null) {
                    workerArmedGeneration = gen
                }
                val alreadyPlayingCurrentGen =
                    vlcState == 3 && vlcActuallyPlaying && workerPlaybackStartedGeneration == gen
                if (!alreadyPlayingCurrentGen) {
                    val rc = LibVlcBindings.libvlc_media_player_play(player)
                    if (rc < 0) {
                        handlePlayFailureOnWorker(gen)
                    } else if (workerCurrentMedia != null) {
                        workerPlaybackStartedGeneration = gen
                    }
                }
            }
            if (analyzer != null && !isCallback && url.isNotBlank()) {
                if (workerAnalyzerLoadedUrl != url || workerAnalyzerPlayer == null) {
                    syncAnalyzerTapMediaOnWorker(url, resumeOffsetSec)
                }
                workerAnalyzerPlayer?.let { tapPlayer ->
                    LibVlcBindings.libvlc_media_player_play(tapPlayer)
                }
            }
        }
        DesktopNativeWidget.notifyVBlankWidgetsChanged()
    }

    override fun pause() {
        if (disposedFlag.load() != 0) return
        val wasPlaying = playingIntent
        val wasBuffering = bufferingFlag
        playingIntent = false
        bufferingFlag = false
        bufferingOverrideEpoch.incrementAndFetch()
        lastConfirmedPlaybackTimeSec = -1.0
        clockAnchorMark = null
        if (wasBuffering) {
            onBufferingChangedListener?.invoke(false)
            onBufferingStateChangedListener?.invoke(false)
        }
        if (wasPlaying) {
            emitPlayingStateIfChanged(false)
        }

        val gen = sessionGeneration.load()
        enqueueCommand(gen) {
            workerVlcPlayer?.let { player ->
                LibVlcBindings.libvlc_media_player_set_pause(player, 1)
            }
            workerAnalyzerPlayer?.let { tapPlayer ->
                LibVlcBindings.libvlc_media_player_set_pause(tapPlayer, 1)
            }
        }
        DesktopNativeWidget.notifyVBlankWidgetsChanged()
    }

    override fun stop() {
        if (disposedFlag.load() != 0) return
        val wasPlaying = playingIntent
        val wasBuffering = bufferingFlag
        playingIntent = false
        stoppedIntent = true
        vlcActuallyPlaying = false
        bufferingFlag = false
        bufferingOverrideEpoch.incrementAndFetch()
        lastConfirmedPlaybackTimeSec = -1.0
        workerNetworkInterrupted = false
        workerNeedsReopenOnResume = false
        workerMediaStartOffsetSec = 0.0
        currentTimeSecState = 0.0
        clockAnchorSec = 0.0
        clockAnchorMark = null
        lastDispatchedTimeSec = 0.0
        pendingSeekBarrierTargetSec = -1.0
        observedVideoHost?.setNativeVideoActive(false)
        if (wasBuffering) {
            onBufferingChangedListener?.invoke(false)
            onBufferingStateChangedListener?.invoke(false)
        }
        if (wasPlaying) {
            emitPlayingStateIfChanged(false)
        }
        onTimeUpdateListener?.invoke(0.0)

        val gen = sessionGeneration.load()
        enqueueCommand(gen) {
            workerArmedGeneration = 0L
            workerPlaybackStartedGeneration = 0L
            workerRequestedAudioTrackId = null
            workerPendingPauseOnPausable = false
            clearSeekBarrierOnWorker()
            workerVlcPlayer?.let {
                LibVlcBindings.libvlc_media_player_stop(it)
            }
            workerAnalyzerPlayer?.let { LibVlcBindings.libvlc_media_player_stop(it) }
            if (stoppedIntent && !playingIntent) {
                currentTimeSecState = 0.0
            }
        }
        DesktopNativeWidget.notifyVBlankWidgetsChanged()
    }

    override fun seekTo(seconds: Double) {
        if (disposedFlag.load() != 0) return
        val dur = getDurationSeconds()
        val maxSeek = if (dur > 2.0) (dur - 0.25).coerceAtLeast(0.0) else dur
        val clamped = if (dur > 0.0) seconds.coerceIn(0.0, maxSeek) else seconds.coerceAtLeast(0.0)
        stoppedIntent = false
        currentTimeSecState = clamped
        clockAnchorSec = clamped
        clockAnchorMark = null
        pendingSeekBarrierTargetSec = clamped
        lastDispatchedTimeSec = clamped
        lastConfirmedPlaybackTimeSec = -1.0
        onTimeUpdateListener?.invoke(clamped)

        val gen = sessionGeneration.load()
        val targetMs = (clamped * 1000.0).toLong()
        enqueueCommand(gen) {
            val player = workerVlcPlayer
            val vlcState = if (player != null) LibVlcBindings.libvlc_media_player_get_state(player) else 0
            val liveSeekable = !usesOffsetOrUnseekableStream && player != null && LibVlcBindings.libvlc_media_player_is_seekable(player)
            seekableFlag = liveSeekable
            val canSeekInCurrentInput = player != null && vlcState in 1..4
            val shouldReopenTerminalOnSeek = player != null &&
                vlcState in 5..7 &&
                playingIntent &&
                !stoppedIntent &&
                workerActiveReadableBridge == null &&
                currentSourceUrl.isNotBlank() &&
                !usesOffsetOrUnseekableStream
            if (canSeekInCurrentInput) {
                workerAwaitingSeekTargetMs = targetMs
                workerAwaitingSeekStartMark = TimeSource.Monotonic.markNow()
                LibVlcBindings.libvlc_media_player_set_time(player, targetMs)
            } else if (shouldReopenTerminalOnSeek) {
                reopenUrlMediaOnWorker(
                    gen = gen,
                    url = currentSourceUrl,
                    resumeOffsetSec = clamped
                )
            } else {
                workerAwaitingSeekTargetMs = -1L
                workerAwaitingSeekStartMark = null
                if (vlcState == 0) {
                    pendingSeekBarrierTargetSec = -1.0
                    if (!usesOffsetOrUnseekableStream &&
                        workerCurrentMedia != null &&
                        abs(clamped - workerMediaStartOffsetSec) > 0.5
                    ) {
                        workerNeedsReopenOnResume = true
                    }
                } else if (targetMs <= 0L) {
                    pendingSeekBarrierTargetSec = -1.0
                }
            }
            workerAnalyzerPlayer?.let { tapPlayer ->
                LibVlcBindings.libvlc_media_player_set_time(tapPlayer, targetMs)
            }
        }
    }

    override fun getCurrentTimeSeconds(): Double {
        val barrierTarget = pendingSeekBarrierTargetSec
        return if (barrierTarget >= 0.0) barrierTarget else currentTimeSecState
    }

    override fun getDurationSeconds(): Double {
        durationSecOverride?.let { return it }
        return durationSecState
    }

    override fun isPlaying(): Boolean = disposedFlag.load() == 0 && playingIntent

    override fun isBuffering(): Boolean = disposedFlag.load() == 0 && bufferingFlag

    override fun setPlaybackSpeed(speed: Float) {
        speedVal = speed.coerceIn(0.1f, 8.0f)
        if (clockAnchorMark != null) {
            clockAnchorSec = currentTimeSecState
            clockAnchorMark = TimeSource.Monotonic.markNow()
        }
        val gen = sessionGeneration.load()
        val rate = speedVal
        enqueueCommand(gen) {
            workerVlcPlayer?.let { LibVlcBindings.libvlc_media_player_set_rate(it, rate) }
            workerAnalyzerPlayer?.let { LibVlcBindings.libvlc_media_player_set_rate(it, rate) }
        }
    }

    override fun getPlaybackSpeed(): Float = speedVal

    override fun setVolume(volume: Float) {
        volumeVal = volume.coerceIn(0f, 2f)
        val gen = sessionGeneration.load()
        val pct = (volumeVal * 100f).toInt()
        enqueueCommand(gen) {
            workerVlcPlayer?.let { LibVlcBindings.libvlc_audio_set_volume(it, pct) }
        }
    }

    override fun getVolume(): Float = volumeVal

    override fun setMuted(muted: Boolean) {
        mutedFlag = muted
        val gen = sessionGeneration.load()
        enqueueCommand(gen) {
            workerVlcPlayer?.let { LibVlcBindings.libvlc_audio_set_mute(it, if (muted) 1 else 0) }
        }
    }

    override fun isMuted(): Boolean = mutedFlag

    override fun setResizeMode(mode: VideoResizeMode) {
        resizeModeState = mode
        val gen = sessionGeneration.load()
        enqueueCommand(gen) {
            workerVlcPlayer?.let { applyResizeModeOnWorker(it) }
        }
    }

    override fun getResizeMode(): VideoResizeMode = resizeModeState

    override fun getAudioTracks(): List<MediaTrackInfo> = cachedAudioTracks

    override fun selectAudioTrack(trackId: String): Boolean {
        desiredAudioTrackId = trackId
        val gen = sessionGeneration.load()
        enqueueCommand(gen) {
            workerRequestedAudioTrackId = null
            val player = workerVlcPlayer ?: return@enqueueCommand
            refreshTracksOnWorker(player)
            dispatchLogic(gen) { onTracksChangedListener?.invoke() }
        }
        return true
    }

    override fun getSubtitleTracks(): List<SubtitleTrackInfo> =
        cachedSubtitleTracks.ifEmpty { externalSubtitles.toList() }

    override fun addExternalSubtitleTrack(label: String, language: String, vttOrSrtUrl: String) {
        val id = "sub_${externalSubtitles.size}"
        for (i in externalSubtitles.indices) {
            externalSubtitles[i] = externalSubtitles[i].copy(isSelected = false)
        }
        externalSubtitles.add(SubtitleTrackInfo(id, label, language, externalUrl = vttOrSrtUrl, isSelected = internalSubtitlesEnabledState))
        if (cachedSubtitleTracks.none { it.externalUrl == null }) {
            cachedSubtitleTracks = externalSubtitles.toList()
        }
        val gen = sessionGeneration.load()
        enqueueCommand(gen) {
            val player = workerVlcPlayer ?: return@enqueueCommand
            LibVlcBindings.libvlc_media_player_add_slave(
                player = player,
                type = LibVlcBindings.SLAVE_TYPE_SUBTITLE,
                uri = vttOrSrtUrl,
                select = internalSubtitlesEnabledState
            )
            refreshTracksOnWorker(player)
            dispatchLogic(gen) { onTracksChangedListener?.invoke() }
        }
    }

    override fun selectSubtitleTrack(trackId: String?): Boolean {
        subtitleDisabledByUser = trackId == null
        pendingSubtitleTrackId = trackId
        val gen = sessionGeneration.load()
        enqueueCommand(gen) {
            val player = workerVlcPlayer ?: return@enqueueCommand
            val curSub = LibVlcBindings.libvlc_video_get_spu(player)
            if (trackId == null) {
                pendingSubtitleTrackId = null
                if (curSub != -1) {
                    LibVlcBindings.libvlc_video_set_spu(player, -1)
                }
            } else {
                val raw = LibVlcBindings.readSubtitleTrackDescriptions(player).filter { it.first != -1 }
                val resolved = resolveTrackId(raw, trackId)
                if (resolved != null) {
                    pendingSubtitleTrackId = null
                    if (resolved != curSub) {
                        LibVlcBindings.libvlc_video_set_spu(player, resolved)
                    }
                }
            }
            refreshTracksOnWorker(player)
            dispatchLogic(gen) { onTracksChangedListener?.invoke() }
        }
        return true
    }

    override fun setInternalSubtitlesEnabled(enabled: Boolean) {
        internalSubtitlesEnabledState = enabled
        if (!enabled) {
            val gen = sessionGeneration.load()
            enqueueCommand(gen) {
                workerVlcPlayer?.let { player ->
                    if (LibVlcBindings.libvlc_video_get_spu(player) != -1) {
                        LibVlcBindings.libvlc_video_set_spu(player, -1)
                    }
                    refreshTracksOnWorker(player)
                }
            }
        }
    }

    override fun isInternalSubtitlesEnabled(): Boolean = internalSubtitlesEnabledState

    override fun attachAudioAnalyzer(analyzer: AudioAnalyzer?) {
        attachedAnalyzer = analyzer
        if (callbackStreamActiveFlag || disposedFlag.load() != 0) return

        val gen = sessionGeneration.load()
        val url = currentSourceUrl
        val offset = getCurrentTimeSeconds().coerceAtLeast(0.0)
        val shouldPlay = isPlaying()
        enqueueCommand(gen) {
            if (analyzer != null) {
                if (url.isNotBlank() && !callbackStreamActiveFlag) {
                    syncAnalyzerTapMediaOnWorker(url, offset)
                    if (shouldPlay) {
                        workerAnalyzerPlayer?.let { tapPlayer ->
                            LibVlcBindings.libvlc_media_player_play(tapPlayer)
                            if (offset > 0.0) {
                                LibVlcBindings.libvlc_media_player_set_time(tapPlayer, (offset * 1000.0).toLong())
                            }
                        }
                    }
                }
            } else {
                workerAnalyzerPlayer?.let { LibVlcBindings.libvlc_media_player_stop(it) }
            }
        }
    }

    private fun ensureAnalyzerPlayerOnWorker(): COpaquePointer? {
        val inst = workerVlcInstance ?: return null
        workerAnalyzerPlayer?.let { return it }
        val tapPlayer = LibVlcBindings.libvlc_media_player_new(inst) ?: return null
        val opaque = ensureWorkerStableRef()
        LibVlcBindings.libvlc_audio_set_callbacks(
            player = tapPlayer,
            playCb = vlcAnalyzerAudioPlayCallback.reinterpret(),
            opaque = opaque
        )
        LibVlcBindings.libvlc_audio_set_format(tapPlayer, "S16N", 44100, 2)
        workerAnalyzerPlayer = tapPlayer
        return tapPlayer
    }

    private fun syncAnalyzerTapMediaOnWorker(url: String, seekOffsetSeconds: Double) {
        if (callbackStreamActiveFlag || url.isBlank()) return
        val tapPlayer = ensureAnalyzerPlayerOnWorker() ?: return
        val inst = workerVlcInstance ?: return
        LibVlcBindings.libvlc_media_release(workerAnalyzerMedia)
        val media = if (url.contains("://")) {
            LibVlcBindings.libvlc_media_new_location(inst, url)
        } else {
            LibVlcBindings.libvlc_media_new_path(inst, normalizeLocalMediaPath(url))
        }
        LibVlcBindings.libvlc_media_add_option(media, ":no-video")
        val vlcSeek = if (usesOffsetOrUnseekableStream) 0.0 else seekOffsetSeconds.coerceAtLeast(0.0)
        if (vlcSeek > 0.0) {
            LibVlcBindings.libvlc_media_add_option(media, ":start-time=$vlcSeek")
        }
        workerAnalyzerMedia = media
        workerAnalyzerLoadedUrl = url
        LibVlcBindings.libvlc_media_player_set_media(tapPlayer, media)
    }

    internal fun applyVlcConfiguration(configuration: VlcConfiguration) {
        if (disposedFlag.load() != 0) return
        activeVlcConfig = configuration
        val gen = sessionGeneration.load()
        val useNativeDrawable = isNativeDrawableActive()
        observedVideoHost?.setNativeVideoActive(shouldActivateNativeVideoHost(useNativeDrawable))
        val desiredArgs = buildDesiredInstanceArgs(configuration, useNativeDrawable)
        val savedUrl = currentSourceUrl
        val isStream = callbackStreamActiveFlag
        val savedSec = getCurrentTimeSeconds().coerceAtLeast(0.0)

        enqueueCommand(gen) {
            val player = workerVlcPlayer ?: return@enqueueCommand
            val effectiveUseNative = isNativeDrawableActive()
            val modeMatches = workerVideoCallbacksAttached == !effectiveUseNative
            if (desiredArgs == workerLastAppliedInstanceArgs && modeMatches) {
                ensureOutputModeOnWorker(player, effectiveUseNative)
                applyConfigurationOnWorker(player, configuration)
            } else if (!isStream) {
                val shouldPlayNow = playingIntent && !stoppedIntent
                workerArmedGeneration = 0L
                workerPlaybackStartedGeneration = 0L
                workerLastAppliedResizeKey = null
                workerRequestedAudioTrackId = null
                workerPendingPauseOnPausable = false
                val rebuilt = ensureWorkerVlcPlayer(configuration) ?: return@enqueueCommand
                if (savedUrl.isNotBlank()) {
                    val inst = workerVlcInstance ?: return@enqueueCommand
                    val startPaused = !shouldPlayNow && preloadModeState != MediaPreloadMode.NONE
                    armSeekBarrierOnWorker(savedSec)
                    val media = createMediaOnWorker(
                        instance = inst,
                        url = savedUrl,
                        config = configuration,
                        seekOffsetSeconds = savedSec,
                        startPaused = startPaused
                    )
                    workerCurrentMedia = media
                    workerMediaHasStartPaused = startPaused
                    LibVlcBindings.libvlc_audio_set_volume(rebuilt, (volumeVal * 100f).toInt())
                    LibVlcBindings.libvlc_audio_set_mute(rebuilt, if (mutedFlag) 1 else 0)
                    if (media != null) {
                        LibVlcBindings.libvlc_media_player_set_media(rebuilt, media)
                        workerArmedGeneration = gen
                        if (shouldPlayNow || startPaused) {
                            val rc = LibVlcBindings.libvlc_media_player_play(rebuilt)
                            if (rc < 0) {
                                handlePlayFailureOnWorker(gen)
                            } else {
                                workerPlaybackStartedGeneration = gen
                            }
                        }
                    }
                }
            }
        }
    }

    override fun setPreloadMode(mode: MediaPreloadMode) {
        preloadModeState = mode
    }

    override fun getPreloadMode(): MediaPreloadMode = preloadModeState

    override fun setAdaptivePreloadBufferingEnabled(enabled: Boolean) {
        adaptivePreloadBufferingEnabledState = enabled
    }

    override fun isAdaptivePreloadBufferingEnabled(): Boolean = adaptivePreloadBufferingEnabledState

    override fun getBufferedRanges(): List<Pair<Double, Double>> = bufferedRangesState

    override fun setAntialiasing(antialiasing: Boolean) {
        antialiasingEnabled = antialiasing
        nativeWidget.attributes["antialiasing"] = antialiasing
    }

    override fun isAntialiasing(): Boolean = antialiasingEnabled

    override fun setKeepScreenOn(keepScreenOn: Boolean) {
        keepScreenOnState = keepScreenOn
        nativeWidget.attributes["keepScreenOn"] = keepScreenOn
    }

    override fun isKeepScreenOn(): Boolean = keepScreenOnState

    override fun setOnTimeUpdate(listener: ((Double) -> Unit)?) { onTimeUpdateListener = listener }
    override fun setOnDurationChanged(listener: ((Double) -> Unit)?) { onDurationChangedListener = listener }
    override fun setOnEnded(listener: (() -> Unit)?) { onEndedListener = listener }
    override fun setOnBufferingChanged(listener: ((Boolean) -> Unit)?) { onBufferingChangedListener = listener }
    override fun setOnError(listener: ((String) -> Unit)?) { onErrorListener = listener }
    override fun setOnPlayingStateChanged(listener: ((Boolean) -> Unit)?) { onPlayingStateChangedListener = listener }
    override fun setOnBufferingStateChanged(listener: ((Boolean) -> Unit)?) { onBufferingStateChangedListener = listener }
    override fun setOnBufferedRangesChanged(listener: ((List<Pair<Double, Double>>) -> Unit)?) {
        onBufferedRangesChangedListener = listener
    }
    override fun setOnTracksChanged(listener: (() -> Unit)?) { onTracksChangedListener = listener }

    override fun setOnMediaReady(listener: (() -> Unit)?) {
        onMediaReadyListener = listener
        if (mediaReadyFlag) {
            listener?.invoke()
        }
    }

    override fun isMediaReady(): Boolean = mediaReadyFlag

    override fun getPresentedFrameCount(): Long = frameSwapCounter

    override fun setOnBeforeFramePresent(listener: ((frameIndex: Long, timestampMs: Double) -> Unit)?) {
        onBeforeFramePresentListener = listener
    }

    override fun setLoop(loop: Boolean) {
        loopEnabled = loop
    }

    override fun isLoop(): Boolean = loopEnabled

    override fun enableOffscreenFrameCapture(enabled: Boolean) {
        if (offscreenFrameCaptureEnabled == enabled) return
        offscreenFrameCaptureEnabled = enabled
        syncDrawableBindingAsync()
    }

    override val videoFrameVersion: Long
        get() = frameSwapCounter

    override fun copyLatestVideoFrame(): ImageBuffer? {
        withSlotPoolLock {
            val idx = latestDisplaySlotIndex
            if (idx in 0 until 3) {
                val slot = callbackSlots[idx]
                val ptr = slot.ptr
                val w = slot.width
                val h = slot.height
                val stride = slot.strideBytes
                if (ptr != null && w > 0 && h > 0 && stride >= w * 4) {
                    val out = ByteArray(w * h * 4)
                    for (y in 0 until h) {
                        val rowOff = y * stride
                        for (x in 0 until w) {
                            val s = rowOff + x * 4
                            val d = (y * w + x) * 4
                            out[d] = ptr[s + 2]
                            out[d + 1] = ptr[s + 1]
                            out[d + 2] = ptr[s]
                            out[d + 3] = 0xFF.toByte()
                        }
                    }
                    return ImageBuffer(
                        width = w,
                        height = h,
                        pixelFormat = PixelFormat.RGBA_8888,
                        colorSpace = ImageColorSpace.SRGB,
                        bytes = out
                    )
                }
            }
        }
        return null
    }

    override fun getNaturalVideoWidth(): Int {
        val w = naturalVideoWidthCached
        return if (w > 0) w else currentSlotWidth()
    }

    override fun getNaturalVideoHeight(): Int {
        val h = naturalVideoHeightCached
        return if (h > 0) h else currentSlotHeight()
    }

    override fun stepHeadlessPlaybackIfNeeded(deltaSeconds: Double) = Unit

    /**
     * Lightweight VBlank hook used strictly for flushing `vblankDirtied` in headless tests
     * without polling LibVLC.
     */
    fun tickVBlank(timestampMs: Double? = null) {
        if (disposedFlag.load() != 0) return
        val gen = sessionGeneration.load()
        if (vlcActuallyPlaying && playingIntent && !bufferingFlag && !stoppedIntent &&
            workerAwaitingSeekTargetMs < 0L && pendingSeekBarrierTargetSec < 0.0
        ) {
            val mark = clockAnchorMark
            if (mark != null) {
                val elapsedSec = (mark.elapsedNow().inWholeNanoseconds / 1_000_000_000.0).coerceIn(0.0, 0.5)
                val raw = clockAnchorSec + elapsedSec * speedVal.toDouble().coerceAtLeast(0.0)
                val dur = getDurationSeconds()
                val interpolated = if (dur > 0.0) raw.coerceIn(0.0, dur) else raw.coerceAtLeast(0.0)
                if (interpolated > currentTimeSecState) {
                    currentTimeSecState = interpolated
                    if (lastDispatchedTimeSec < 0.0 || abs(interpolated - lastDispatchedTimeSec) >= 0.20) {
                        lastDispatchedTimeSec = interpolated
                        dispatchLogic(gen) {
                            onTimeUpdateListener?.invoke(interpolated)
                        }
                    }
                }
            }
        }
        val currentSwaps = frameSwapCounter
        if (currentSwaps != lastVBlankObservedSwapCount) {
            lastVBlankObservedSwapCount = currentSwaps
            nativeWidget.attributes["vblankDirtied"] = true
            surfaceSpec.dispatchBeforePresentFrame(
                currentSwaps,
                timestampMs ?: (getCurrentTimeSeconds() * 1000.0).coerceAtLeast(0.0)
            )
        }
    }

    private fun takeNativeSnapshotToPng(outputPngPath: String): Boolean {
        if (disposedFlag.load() != 0 ||
            !LibVlcBindings.isAvailable ||
            !isNativeDrawableActive() ||
            !vlcActuallyPlaying ||
            workerBoundDrawable == null
        ) {
            return false
        }
        val deferred = CompletableDeferred<Boolean>()
        commandScope.launch {
            if (disposedFlag.load() != 0) {
                deferred.complete(false)
                return@launch
            }
            val player = workerVlcPlayer
            val ok = if (player != null) {
                LibVlcBindings.libvlc_video_take_snapshot(player, 0u, outputPngPath, 0u, 0u) == 0
            } else {
                false
            }
            deferred.complete(ok)
        }
        return runBlocking {
            withTimeoutOrNull(1_500L) { deferred.await() } ?: false
        }
    }

    // -------------------------------------------------------------------------
    // Callback-mode handlers (headless tests / offscreen capture / non-drawable targets)
    // -------------------------------------------------------------------------

    internal fun onCallbackSetup(
        chromaPtr: CPointer<ByteVar>?,
        widthPtr: CPointer<UIntVar>?,
        heightPtr: CPointer<UIntVar>?,
        pitchesPtr: CPointer<UIntVar>?,
        linesPtr: CPointer<UIntVar>?
    ): UInt {
        if (disposedFlag.load() != 0) return 0u
        if (chromaPtr != null) {
            chromaPtr[0] = 'R'.code.toByte()
            chromaPtr[1] = 'V'.code.toByte()
            chromaPtr[2] = '3'.code.toByte()
            chromaPtr[3] = '2'.code.toByte()
        }
        val rawW = widthPtr?.pointed?.value?.toInt() ?: 0
        val rawH = heightPtr?.pointed?.value?.toInt() ?: 0
        val w = if (rawW > 0) rawW.coerceIn(1, 3840) else 640
        val h = if (rawH > 0) rawH.coerceIn(1, 2160) else 360
        // Align pitch and line count to multiples of 32 per libvlc_video_format_cb docs
        // so SIMD chroma converters and blend/SPU filters never write past the allocated buffer.
        val pitch = ((w * 4 + 31) / 32) * 32
        val lines = ((h + 31) / 32) * 32
        withSlotPoolLock {
            negotiatedWidth = w
            negotiatedHeight = h
            negotiatedPitch = pitch
            negotiatedLines = lines
        }
        naturalVideoWidthCached = w
        naturalVideoHeightCached = h
        if (detectedVideoAspectRatio == null) {
            detectedVideoAspectRatio = w.toFloat() / h.toFloat()
        }
        widthPtr?.set(0, w.toUInt())
        heightPtr?.set(0, h.toUInt())
        pitchesPtr?.set(0, pitch.toUInt())
        linesPtr?.set(0, lines.toUInt())
        return 1u
    }

    internal fun onCallbackCleanup() {
        freeCallbackSlots()
    }

    private fun freeCallbackSlots() {
        withSlotPoolLock {
            for (slot in callbackSlots) {
                slot.ptr?.let { nativeHeap.free(it) }
                slot.ptr = null
                slot.capacityBytes = 0
                slot.width = 0
                slot.height = 0
                slot.strideBytes = 0
            }
            latestDisplaySlotIndex = -1
            currentReadSlotIndex = -1
            negotiatedWidth = 0
            negotiatedHeight = 0
            negotiatedPitch = 0
            negotiatedLines = 0
        }
    }

    internal fun onCallbackLock(planesPtr: CPointer<COpaquePointerVar>?): COpaquePointer? {
        if (planesPtr == null) return null
        // LibVLC's vmem Prepare() leaves planes[5] uninitialized on the stack and unconditionally
        // copies decoded pixels into planes[0]; always write a valid slot pointer here until
        // libvlc_media_player_stop() finishes vout teardown and invokes onCallbackCleanup().
        return withSlotPoolLock {
            val w = if (negotiatedWidth > 0) negotiatedWidth.coerceIn(1, 3840) else 640
            val h = if (negotiatedHeight > 0) negotiatedHeight.coerceIn(1, 2160) else 360
            val stride = maxOf(negotiatedPitch, ((w * 4 + 31) / 32) * 32)
            val lines = maxOf(negotiatedLines, ((h + 31) / 32) * 32)
            val neededBytes = stride * lines + 4096

            var chosen = -1
            for (attempt in 0 until 3) {
                val candidate = (nextLockSlotIndex + attempt) % 3
                if (candidate != latestDisplaySlotIndex && candidate != currentReadSlotIndex) {
                    chosen = candidate
                    break
                }
            }
            if (chosen < 0) {
                chosen = (0 until 3).firstOrNull { it != latestDisplaySlotIndex } ?: 0
            }
            nextLockSlotIndex = (chosen + 1) % 3

            val slot = callbackSlots[chosen]
            if (slot.ptr == null || slot.capacityBytes < neededBytes) {
                slot.ptr?.let { nativeHeap.free(it) }
                val allocated = nativeHeap.allocArray<ByteVar>(neededBytes)
                memset(allocated, 0, neededBytes.toULong())
                slot.ptr = allocated
                slot.capacityBytes = neededBytes
            }
            slot.width = w
            slot.height = h
            slot.strideBytes = stride
            planesPtr.pointed.value = slot.ptr
            (chosen + 1).toLong().toCPointer<ByteVar>()
        }
    }

    internal fun onCallbackDisplay(picture: COpaquePointer?) {
        if (disposedFlag.load() != 0) return
        val armedGen = workerArmedGeneration
        if (armedGen == 0L || armedGen != sessionGeneration.load()) return
        val slotIdx = (picture?.toLong()?.toInt()?.minus(1))?.takeIf { it in 0 until 3 } ?: return
        latestDisplaySlotIndex = slotIdx
        val nextCount = frameSwapCounter + 1L
        frameSwapCounter = nextCount
        val becameReady = !mediaReadyFlag
        if (becameReady) {
            mediaReadyFlag = true
        }
        val tsMs = (getCurrentTimeSeconds() * 1000.0).coerceAtLeast(0.0)
        dispatchLogic(armedGen) {
            nativeWidget.attributes["vblankDirtied"] = true
            DesktopNativeWidget.notifySurfaceFrameReady(nativeWidget)
            if (becameReady) {
                onMediaReadyListener?.invoke()
            }
            onBeforeFramePresentListener?.invoke(nextCount, tsMs)
        }
    }

    private fun acquireReadFrameSlotWithStride(): Pair<COpaquePointer?, Int> = withSlotPoolLock {
        val idx = latestDisplaySlotIndex
        if (idx !in 0 until 3) return@withSlotPoolLock null to 0
        currentReadSlotIndex = idx
        val slot = callbackSlots[idx]
        slot.ptr to slot.strideBytes
    }

    internal fun acquireReadFrameBgraPtr(): COpaquePointer? =
        acquireReadFrameSlotWithStride().first

    internal fun onVlcAnalyzerAudioSamples(samples: COpaquePointer, frameCount: Int) {
        if (disposedFlag.load() != 0) return
        val analyzer = attachedAnalyzer ?: return
        val byteCount = (frameCount * 4).coerceIn(0, 65536)
        if (byteCount <= 0) return
        val pcmBytes = ByteArray(byteCount)
        pcmBytes.usePinned { pinned ->
            memcpy(pinned.addressOf(0), samples, byteCount.toULong())
        }
        analyzer.pushPcmS16Le(
            bytes = pcmBytes,
            byteCount = byteCount,
            channels = 2,
            volumeScale = if (mutedFlag) 0f else volumeVal.coerceIn(0f, 2f)
        )
    }

    private fun isRemoteUrl(url: String): Boolean = VlcPlatformCapabilities.isRemoteUrl(url)

    override fun dispose() {
        if (!disposedFlag.compareAndSet(0, 1)) return
        resourceResolveGeneration.incrementAndFetch()
        sessionGeneration.incrementAndFetch()
        playingIntent = false
        vlcActuallyPlaying = false
        bufferingFlag = false
        bufferingOverrideEpoch.incrementAndFetch()
        lastConfirmedPlaybackTimeSec = -1.0
        workerNetworkInterrupted = false
        workerNeedsReopenOnResume = false
        networkListenerUnsubscribe?.invoke()
        networkListenerUnsubscribe = null
        discardPendingBridge()
        DesktopVlcMediaExtensionProvider.unregisterVideoPlayer(this)

        nativeWidget.onNativeVideoHostChanged = null
        nativeWidget.vblankDispatch = null
        observedVideoHost?.let { host ->
            host.setOnDrawableChanged(null)
            host.setOnDrawableResized(null)
            host.setOnBeforeDispose(null)
            host.setNativeSnapshotProvider(null)
            host.setNativeVideoActive(false)
        }
        observedVideoHost = null

        onTimeUpdateListener = null
        onDurationChangedListener = null
        onEndedListener = null
        onBufferingChangedListener = null
        onErrorListener = null
        onPlayingStateChangedListener = null
        lastEmittedPlayingState.store(0)
        onBufferingStateChangedListener = null
        onBufferedRangesChangedListener = null
        onTracksChangedListener = null
        onMediaReadyListener = null
        onBeforeFramePresentListener = null
        attachedAnalyzer = null

        val runningOnAppleMain = isAppleMainThread()
        val cleanupJob = commandLifecycleLock.withLock {
            if (commandDispatcherClosed) {
                null
            } else {
                commandScope.launch {
                    releaseWorkerVlcPlayer()
                    freeCallbackSlots()
                    selfStableRef?.dispose()
                    selfStableRef = null
                }
            }
        }

        if (cleanupJob == null) {
            commandLifecycleLock.withLock {
                commandDispatcherClosed = true
                commandScope.cancel()
                commandDispatcher.close()
            }
        } else if (runningOnAppleMain) {
            // Never block AppKit main thread: caopengllayer Open() uses dispatch_sync(main_queue).
            cleanupJob.invokeOnCompletion {
                commandLifecycleLock.withLock {
                    commandDispatcherClosed = true
                    commandScope.cancel()
                    commandDispatcher.close()
                }
            }
        } else {
            runBlocking {
                withTimeoutOrNull(3_000L) {
                    cleanupJob.join()
                }
            }
            commandLifecycleLock.withLock {
                commandDispatcherClosed = true
                commandScope.cancel()
                commandDispatcher.close()
            }
        }

        super.dispose()
    }

    companion object {
        private const val SEEK_BARRIER_TIMEOUT_MS = 4_000L
    }
}

private val vlcPlayerEventCallback = staticCFunction { event: COpaquePointer?, opaque: COpaquePointer? ->
    val impl = opaque?.asStableRef<DesktopLibVlcVideoPlayerImpl<*>>()?.get()
    impl?.onRawVlcEvent(event)
    Unit
}

private val vlcVideoSetupCallback = staticCFunction {
    opaquePtr: CPointer<COpaquePointerVar>?,
    chromaPtr: CPointer<ByteVar>?,
    widthPtr: CPointer<UIntVar>?,
    heightPtr: CPointer<UIntVar>?,
    pitchesPtr: CPointer<UIntVar>?,
    linesPtr: CPointer<UIntVar>? ->
    val impl = opaquePtr?.pointed?.value?.asStableRef<DesktopLibVlcVideoPlayerImpl<*>>()?.get()
    impl?.onCallbackSetup(chromaPtr, widthPtr, heightPtr, pitchesPtr, linesPtr) ?: 0u
}

private val vlcVideoCleanupCallback = staticCFunction { opaque: COpaquePointer? ->
    opaque?.asStableRef<DesktopLibVlcVideoPlayerImpl<*>>()?.get()?.onCallbackCleanup()
    Unit
}

private val vlcVideoLockCallback = staticCFunction { opaque: COpaquePointer?, planesPtr: CPointer<COpaquePointerVar>? ->
    opaque?.asStableRef<DesktopLibVlcVideoPlayerImpl<*>>()?.get()?.onCallbackLock(planesPtr)
}

private val vlcVideoUnlockCallback = staticCFunction { _: COpaquePointer?, _: COpaquePointer?, _: CPointer<COpaquePointerVar>? ->
    Unit
}

private val vlcVideoDisplayCallback = staticCFunction { opaque: COpaquePointer?, picture: COpaquePointer? ->
    opaque?.asStableRef<DesktopLibVlcVideoPlayerImpl<*>>()?.get()?.onCallbackDisplay(picture)
    Unit
}

private val vlcAnalyzerAudioPlayCallback = staticCFunction { opaque: COpaquePointer?, samples: COpaquePointer?, count: UInt, _: Long ->
    if (opaque != null && samples != null && count > 0u) {
        opaque.asStableRef<DesktopLibVlcVideoPlayerImpl<*>>().get().onVlcAnalyzerAudioSamples(samples, count.toInt())
    }
    Unit
}
