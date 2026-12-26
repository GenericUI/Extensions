package com.nexustools.genericui.swing

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.component.media.MediaTrackInfo
import com.nexustools.genericui.component.media.SubtitleTrackInfo
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.swing.SwingMediaExtensionProvider
import com.nexustools.genericui.ext.media.system.SystemMediaFrameRingBuffer
import com.nexustools.genericui.ext.media.vlc.VlcConfiguration
import com.nexustools.genericui.ext.media.vlc.VlcPlatformCapabilities
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.nativeimpl.media.VideoPlayerNativeImpl
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceResolver
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.io.KNodeReadable
import com.nexustools.knode.modules.stream.KNodeStream
import com.sun.jna.Pointer
import uk.co.caprica.vlcj.binding.lib.LibVlc
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.media.MediaSlaveType
import uk.co.caprica.vlcj.media.TrackType
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.base.State
import uk.co.caprica.vlcj.player.base.callback.AudioCallbackAdapter
import uk.co.caprica.vlcj.player.component.CallbackMediaPlayerComponent
import uk.co.caprica.vlcj.player.component.MediaPlayerSpecs
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormat
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormatCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.RenderCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.format.RV32BufferFormat
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.awt.image.DataBufferInt
import java.lang.ref.Cleaner
import java.lang.ref.WeakReference
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.swing.JComponent
import javax.swing.JPanel
import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.time.TimeSource

private val catchLogger = NullLogger("genericui:media")

/**
 * Java Swing [VideoPlayerNativeImpl] backed by `libvlcj` ([CallbackMediaPlayerComponent] / [MediaPlayerFactory])
 * with exact VLC frontend parity:
 * - Dedicated single-threaded serial command executor (zero Swing EDT or event-listener blocking).
 * - Zero-allocation double-buffered `BufferedImage.TYPE_INT_RGB` (`IntBuffer` bulk copy).
 * - Built-in `:start-paused` preload, event-driven state machine (`MediaPlayerEventAdapter`),
 *   and `KNodeReadableVlcCallbackMedia` streaming support.
 */
internal class SwingVideoPlayerImpl : SwingBaseNativeImpl(
    object : JPanel(BorderLayout()) {
        override fun paint(g: Graphics?) {
            val g2d = g as? Graphics2D
            if (g2d != null) {
                val aa = getClientProperty("antialiasing") as? Boolean ?: true
                if (aa) {
                    g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                    g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                    g2d.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
                } else {
                    g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF)
                    g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR)
                }
            }
            super.paint(g)
        }
    },
    "vlcj-video-player"
), VideoPlayerNativeImpl<JComponent> {

    private class NativeVlcResources : Runnable {
        @Volatile var vlcjFactory: MediaPlayerFactory? = null
        @Volatile var vlcjComponent: CallbackMediaPlayerComponent? = null
        @Volatile var analyzerTapPlayer: MediaPlayer? = null
        @Volatile var eventListener: MediaPlayerEventAdapter? = null
        @Volatile var bufferFormatCallback: BufferFormatCallback? = null
        @Volatile var renderCallback: RenderCallback? = null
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

            val tap = analyzerTapPlayer
            analyzerTapPlayer = null
            analyzerAudioCallback = null
            try { tap?.controls()?.stop() } catch (caughtEx1: Throwable) { if (caughtEx1 is CancellationException) throw caughtEx1; if (caughtEx1 is Error) throw caughtEx1; catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}") }
            try { tap?.release() } catch (caughtEx2: Throwable) { if (caughtEx2 is CancellationException) throw caughtEx2; if (caughtEx2 is Error) throw caughtEx2; catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}") }

            val comp = vlcjComponent
            val mp = try { comp?.mediaPlayer() } catch (caughtEx3: Throwable) { if (caughtEx3 is CancellationException) throw caughtEx3; if (caughtEx3 is Error) throw caughtEx3; catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}"); null }
            eventListener?.let { listener ->
                try { mp?.events()?.removeMediaPlayerEventListener(listener) } catch (caughtEx4: Throwable) { if (caughtEx4 is CancellationException) throw caughtEx4; if (caughtEx4 is Error) throw caughtEx4; catchLogger.debug("Recovered exception: ${caughtEx4.message ?: caughtEx4}") }
            }
            eventListener = null

            val cbMedia = activeCallbackMedia
            cbMedia?.signalAbort()
            try { mp?.controls()?.stop() } catch (caughtEx5: Throwable) { if (caughtEx5 is CancellationException) throw caughtEx5; if (caughtEx5 is Error) throw caughtEx5; catchLogger.debug("Recovered exception: ${caughtEx5.message ?: caughtEx5}") }
            activeCallbackMedia = null
            cbMedia?.closeStream()

            vlcjComponent = null
            try { comp?.release() } catch (caughtEx6: Throwable) { if (caughtEx6 is CancellationException) throw caughtEx6; if (caughtEx6 is Error) throw caughtEx6; catchLogger.debug("Recovered exception: ${caughtEx6.message ?: caughtEx6}") }
            bufferFormatCallback = null
            renderCallback = null
            val factory = vlcjFactory
            vlcjFactory = null
            try { factory?.release() } catch (caughtEx7: Throwable) { if (caughtEx7 is CancellationException) throw caughtEx7; if (caughtEx7 is Error) throw caughtEx7; catchLogger.debug("Recovered exception: ${caughtEx7.message ?: caughtEx7}") }
        }
    }

    override val nativeWidget: JPanel get() = super.nativeWidget as JPanel

    private val commandExecutor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "VlcjVideoPlayer").apply { isDaemon = true }
    }
    private val sessionGeneration = AtomicLong(0L)
    @Volatile private var workerArmedGeneration: Long = 0L
    @Volatile private var workerPlaybackStartedGeneration: Long = 0L
    private val resourceResolveGeneration = AtomicLong(0L)
    private val bufferingOverrideEpoch = AtomicLong(0L)
    private val disposedFlag = AtomicBoolean(false)

    internal fun armedGenerationForTest(): Long = workerArmedGeneration
    internal fun sessionGenerationForTest(): Long = sessionGeneration.get()
    internal fun eventAdapterForTest(): MediaPlayerEventAdapter = mediaPlayerEventListener
    internal fun mediaPlayerForTest(): MediaPlayer? = nativeResources.vlcjComponent?.mediaPlayer()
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

    @Volatile private var antialiasingEnabled: Boolean = true
    @Volatile private var keepScreenOnState: Boolean = true

    @Volatile private var mediaReadyFlag: Boolean = false
    @Volatile private var playingIntent: Boolean = false
    @Volatile private var stoppedIntent: Boolean = false
    @Volatile private var vlcActuallyPlaying: Boolean = false
    @Volatile private var bufferingFlag: Boolean = false
    @Volatile private var preloadModeState: MediaPreloadMode = MediaPreloadMode.AUTO
    @Volatile private var adaptivePreloadBufferingEnabledState: Boolean = true
    @Volatile private var internalSubtitlesEnabledState: Boolean = true
    @Volatile private var subtitleDisabledByUser: Boolean = false
    @Volatile private var loopEnabled: Boolean = false
    @Volatile private var currentSourceUrl: String = ""
    @Volatile private var isSingleUseReadableStream: Boolean = false
    @Volatile private var currentTimelineOriginIsSeekOffset: Boolean = false
    @Volatile private var currentByteRangeSeekable: Boolean = true
    private val usesOffsetOrUnseekableStream: Boolean
        get() = currentTimelineOriginIsSeekOffset || !currentByteRangeSeekable
    @Volatile private var currentTimeSecState: Double = 0.0
    @Volatile private var durationSecState: Double = 0.0
    @Volatile private var nativeLengthSecState: Double = 0.0
    @Volatile private var durationSecOverride: Double? = null
    @Volatile private var seekableFlag: Boolean = true
    @Volatile private var speedVal: Float = 1.0f
    @Volatile private var volumeVal: Float = 1.0f
    @Volatile private var mutedFlag: Boolean = false
    @Volatile private var resizeModeVal: VideoResizeMode = VideoResizeMode.FIT
    @Volatile private var bufferedRangesState: List<Pair<Double, Double>> = emptyList()
    @Volatile private var naturalVideoWidthCached: Int = 0
    @Volatile private var naturalVideoHeightCached: Int = 0
    @Volatile private var cachedAudioTracks: List<MediaTrackInfo> = emptyList()
    @Volatile private var cachedSubtitleTracks: List<SubtitleTrackInfo> = emptyList()
    @Volatile private var desiredAudioTrackId: String? = null
    @Volatile private var pendingSubtitleTrackId: String? = null
    private val externalSubtitles = mutableListOf<SubtitleTrackInfo>()

    // Executor-only VLC state
    private var workerVlcConfig: VlcConfiguration = MediaExtension.vlcConfiguration
    private var workerLastAppliedInstanceArgs: List<String> = emptyList()
    internal val appliedInstanceArgsForTest: List<String> get() = workerLastAppliedInstanceArgs
    internal fun audioMutedForTest(): Boolean? =
        nativeResources.vlcjComponent?.mediaPlayer()?.let { player ->
            when (LibVlc.libvlc_audio_get_mute(player.mediaPlayerInstance())) {
                0 -> false
                1 -> true
                else -> null
            }
        }
    private var workerLastAppliedAudioOutputModule: String = ""
    private var workerLastAppliedAudioDeviceId: String = ""
    private var workerMediaHasStartPaused: Boolean = false
    private var workerStartPausedFramePrimed: Boolean = false
    private var workerPendingPauseOnPausable: Boolean = false
    private var workerRequestedAudioTrackId: Int? = null
    private var workerAwaitingSeekTargetMs: Long = -1L
    private var workerAwaitingSeekStartMark: TimeSource.Monotonic.ValueTimeMark? = null
    @Volatile private var pendingSeekBarrierTargetSec: Double = -1.0
    @Volatile private var lastDispatchedTimeSec: Double = -1.0
    @Volatile private var lastConfirmedPlaybackTimeSec: Double = -1.0
    @Volatile private var workerNetworkInterrupted: Boolean = false
    @Volatile private var workerResumeOnReconnect: Boolean = false
    @Volatile private var activeHttpCallbackMedia: uk.co.caprica.vlcj.media.callback.CallbackMedia? = null

    private fun closeActiveHttpCallbackMedia() {
        val prev = activeHttpCallbackMedia
        if (prev != null) {
            activeHttpCallbackMedia = null
            try {
                prev.javaClass.getMethod("onClose").invoke(prev)
            } catch (_: ReflectiveOperationException) {
                // Non-callback or already closed; vlcj releases on stop/switch.
            }
        }
    }

    private fun playUrlOrHttpCallbackOnWorker(
        player: MediaPlayer,
        url: String,
        options: Array<String>,
        autoPlay: Boolean
    ): Boolean {
        closeActiveHttpCallbackMedia()
        val cb = if (SwingVlcHttpCallbackMedia.shouldUseCallbackMedia(url)) {
            SwingVlcHttpCallbackMedia.open(url)
        } else {
            SwingVlcLocalMkvCallbackMedia.tryOpen(url)
        }
        return if (cb != null) {
            activeHttpCallbackMedia = cb
            if (autoPlay) player.media().play(cb, *options) else player.media().prepare(cb, *options)
        } else {
            if (autoPlay) player.media().play(url, *options) else player.media().prepare(url, *options)
        }
    }
    @Volatile private var workerNeedsReopenOnResume: Boolean = false
    @Volatile private var workerMediaStartOffsetSec: Double = 0.0
    private var networkListenerUnsubscribe: (() -> Unit)? = null
    @Volatile internal var lastCreatedMediaOptionsForTest: List<String> = emptyList()
    private var analyzerLoadedUrl: String? = null

    private val frameBufferLock = Any()
    private val displayBuffers = arrayOfNulls<BufferedImage>(2)
    private val frontBufferIdx = AtomicInteger(0)
    @Volatile private var offscreenFrameCaptureEnabled: Boolean = false
    private var offscreenRgbaRing = SystemMediaFrameRingBuffer(width = 16, height = 16, capacity = 3)
    private val frameVersionCounter = AtomicLong(0L)
    private val presentedFrameCounter = AtomicLong(0L)

    @Volatile private var attachedAnalyzer: AudioAnalyzer? = null

    @Volatile private var onMediaReadyListener: (() -> Unit)? = null
    @Volatile private var onBeforeFramePresentListener: ((Long, Double) -> Unit)? = null
    @Volatile private var timeUpdateListener: ((Double) -> Unit)? = null
    @Volatile private var durationChangedListener: ((Double) -> Unit)? = null
    @Volatile private var endedListener: (() -> Unit)? = null
    @Volatile private var bufferingListener: ((Boolean) -> Unit)? = null
    @Volatile private var errorListener: ((String) -> Unit)? = null
    @Volatile private var playingStateChangedListener: ((Boolean) -> Unit)? = null
    private val lastEmittedPlayingState = AtomicInteger(0)

    private fun emitPlayingStateIfChanged(playing: Boolean) {
        val target = if (playing) 1 else -1
        if (lastEmittedPlayingState.getAndSet(target) != target) {
            playingStateChangedListener?.invoke(playing)
        }
    }
    @Volatile private var bufferingStateChangedListener: ((Boolean) -> Unit)? = null
    @Volatile private var bufferedRangesChangedListener: ((List<Pair<Double, Double>>) -> Unit)? = null
    @Volatile private var tracksChangedListener: (() -> Unit)? = null

    private val swingVideoSurfaceComponent: JComponent = object : JComponent() {
        override fun paintComponent(g: Graphics) {
            super.paintComponent(g)
            val g2d = g as? Graphics2D ?: return
            val w = width
            val h = height
            if (w <= 0 || h <= 0) return
            g2d.color = Color.BLACK
            g2d.fillRect(0, 0, w, h)
            val img = displayBuffers[frontBufferIdx.get()] ?: return
            val iw = img.width.coerceAtLeast(1)
            val ih = img.height.coerceAtLeast(1)
            when (resizeModeVal) {
                VideoResizeMode.STRETCH -> g2d.drawImage(img, 0, 0, w, h, null)
                VideoResizeMode.FILL -> {
                    val scale = maxOf(w.toFloat() / iw, h.toFloat() / ih)
                    val dw = (iw * scale).toInt()
                    val dh = (ih * scale).toInt()
                    g2d.drawImage(img, (w - dw) / 2, (h - dh) / 2, dw, dh, null)
                }
                VideoResizeMode.FIT -> {
                    val scale = minOf(w.toFloat() / iw, h.toFloat() / ih)
                    val dw = (iw * scale).toInt()
                    val dh = (ih * scale).toInt()
                    g2d.drawImage(img, (w - dw) / 2, (h - dh) / 2, dw, dh, null)
                }
            }
        }
    }

    private val bufferFormatCallback = object : BufferFormatCallback {
        override fun getBufferFormat(sourceWidth: Int, sourceHeight: Int): BufferFormat {
            val w = sourceWidth.coerceIn(1, 3840)
            val h = sourceHeight.coerceIn(1, 2160)
            synchronized(frameBufferLock) {
                naturalVideoWidthCached = w
                naturalVideoHeightCached = h
                for (i in 0 until 2) {
                    val existing = displayBuffers[i]
                    if (existing == null || existing.width != w || existing.height != h) {
                        displayBuffers[i] = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
                    }
                }
            }
            return RV32BufferFormat(w, h)
        }

        override fun newFormatSize(
            bufferWidth: Int,
            bufferHeight: Int,
            displayWidth: Int,
            displayHeight: Int
        ) {}

        override fun allocatedBuffers(buffers: Array<out ByteBuffer>?) {}
    }

    private val renderCallback = object : RenderCallback {
        override fun lock(mediaPlayer: MediaPlayer?) {}

        override fun display(
            mediaPlayer: MediaPlayer?,
            nativeBuffers: Array<out ByteBuffer>?,
            bufferFormat: BufferFormat?,
            displayWidth: Int,
            displayHeight: Int
        ) {
            val armedGen = workerArmedGeneration
            if (disposedFlag.get() || armedGen == 0L || armedGen != sessionGeneration.get()) return
            val buf = nativeBuffers?.firstOrNull() ?: return
            val w = (bufferFormat?.width ?: displayWidth).coerceAtLeast(1)
            val h = (bufferFormat?.height ?: displayHeight).coerceAtLeast(1)
            val pixelCount = w * h
            val backIdx = 1 - frontBufferIdx.get()
            synchronized(frameBufferLock) {
                var targetImg = displayBuffers[backIdx]
                if (targetImg == null || targetImg.width != w || targetImg.height != h) {
                    targetImg = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
                    displayBuffers[backIdx] = targetImg
                }
                val dataBuffer = targetImg.raster.dataBuffer as? DataBufferInt ?: return@synchronized
                val intBuf = buf.duplicate().order(ByteOrder.nativeOrder()).asIntBuffer()
                val copyInts = minOf(pixelCount, minOf(intBuf.remaining(), dataBuffer.data.size))
                if (copyInts <= 0) return@synchronized
                intBuf.get(dataBuffer.data, 0, copyInts)
                frontBufferIdx.set(backIdx)

                if (offscreenFrameCaptureEnabled) {
                    val latest = offscreenRgbaRing.latestPresentedSlot()
                    if (latest.width != w || latest.height != h) {
                        offscreenRgbaRing = SystemMediaFrameRingBuffer(width = w, height = h, capacity = 3)
                    }
                    val dstSlot = offscreenRgbaRing.acquireWriteSlot()
                    val dstBytes = dstSlot.bytes
                    val srcInts = dataBuffer.data
                    val pxLimit = minOf(copyInts, dstBytes.size / 4)
                    for (p in 0 until pxLimit) {
                        val rgb = srcInts[p]
                        val base = p shl 2
                        dstBytes[base] = ((rgb ushr 16) and 0xFF).toByte()
                        dstBytes[base + 1] = ((rgb ushr 8) and 0xFF).toByte()
                        dstBytes[base + 2] = (rgb and 0xFF).toByte()
                        dstBytes[base + 3] = 0xFF.toByte()
                    }
                }
            }
            val frameIdx = presentedFrameCounter.incrementAndGet()
            frameVersionCounter.incrementAndGet()
            val becameReady = !mediaReadyFlag
            mediaReadyFlag = true
            val tsMs = (getCurrentTimeSeconds() * 1000.0).coerceAtLeast(0.0)
            dispatchLogic(armedGen) {
                if (becameReady) {
                    onMediaReadyListener?.invoke()
                }
                onBeforeFramePresentListener?.invoke(frameIdx, tsMs)
            }
            if (!offscreenFrameCaptureEnabled) {
                swingVideoSurfaceComponent.repaint()
            }
        }

        override fun unlock(mediaPlayer: MediaPlayer?) {}
    }

    init {
        nativeWidget.putClientProperty("antialiasing", true)
        nativeWidget.putClientProperty("keepScreenOn", true)
        SwingMediaExtensionProvider.registerVideoPlayer(this)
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

    private fun buildDesiredInstanceArgs(config: VlcConfiguration): List<String> =
        VlcPlatformCapabilities.mergeLibVlcArgs(
            baseArgs = listOf(
                "--video-title=vlcj video output",
                "--no-video-title-show",
                "--no-sub-autodetect-file",
                "--no-osd",
                "--no-snapshot-preview",
                "--network-caching=1000",
                "--file-caching=300",
                "--quiet",
                "--intf=dummy"
            ),
            config = config,
            includeVideoOptions = true,
            allowWindowVoutFlag = false,
            isMacOs = System.getProperty("os.name").orEmpty().lowercase().contains("mac")
        )

    private fun ensureVlcjComponentOnWorker(config: VlcConfiguration): MediaPlayer? {
        val desiredArgs = buildDesiredInstanceArgs(config)
        val existingPlayer = nativeResources.vlcjComponent?.mediaPlayer()
        if (existingPlayer != null && desiredArgs == workerLastAppliedInstanceArgs) {
            return existingPlayer
        }
        releaseVlcjOnWorker()
        val factory = SwingMediaExtensionProvider.createMediaPlayerFactorySafely(desiredArgs) ?: return null
        val fmtCb = bufferFormatCallback
        val rndCb = renderCallback
        val component = try {
            MediaPlayerSpecs.callbackMediaPlayerSpec()
                .withFactory(factory)
                .withBufferFormatCallback(fmtCb)
                .withRenderCallback(rndCb)
                .withVideoSurfaceComponent(swingVideoSurfaceComponent)
                .callbackMediaPlayer()
        } catch (caughtEx8: Throwable) {
            if (caughtEx8 is CancellationException) throw caughtEx8
            if (caughtEx8 is Error) throw caughtEx8
            catchLogger.debug("Recovered exception: ${caughtEx8.message ?: caughtEx8}")
            try {
                factory.release()
            } catch (caughtEx9: Throwable) {
                if (caughtEx9 is CancellationException) throw caughtEx9
                if (caughtEx9 is Error) throw caughtEx9
                catchLogger.debug("Recovered exception: ${caughtEx9.message ?: caughtEx9}")
            }
            return null
        }

        nativeResources.bufferFormatCallback = fmtCb
        nativeResources.renderCallback = rndCb
        nativeResources.vlcjFactory = factory
        nativeResources.vlcjComponent = component
        workerLastAppliedInstanceArgs = desiredArgs
        workerVlcConfig = config
        workerLastAppliedAudioOutputModule = ""
        workerLastAppliedAudioDeviceId = ""

        val player = component.mediaPlayer()
        attachEventsOnWorker(player)
        applyConfigurationOnWorker(player, config)
        player.audio().setVolume((volumeVal * 100f).toInt())
        player.audio().isMute = mutedFlag
        player.controls().setRate(speedVal)

        GenericUiThreading.runOnUi {
            if (!disposedFlag.get() && nativeResources.vlcjComponent === component) {
                nativeWidget.removeAll()
                nativeWidget.add(component, BorderLayout.CENTER)
                nativeWidget.revalidate()
                nativeWidget.repaint()
            }
        }
        return player
    }

    private fun refreshVideoDimensionsOnWorker(mediaPlayer: MediaPlayer) {
        val dim = mediaPlayer.video().videoDimension()
        if (dim != null && dim.width > 0 && dim.height > 0) {
            naturalVideoWidthCached = dim.width
            naturalVideoHeightCached = dim.height
            return
        }
        val track = mediaPlayer.media().info()?.videoTracks()?.firstOrNull { it.width() > 0 && it.height() > 0 }
        if (track != null) {
            naturalVideoWidthCached = track.width()
            naturalVideoHeightCached = track.height()
        }
    }

    private fun setBufferingOnWorker(gen: Long, nextBuffering: Boolean) {
        if (nextBuffering && (!playingIntent || stoppedIntent)) return
        val overrideEpoch = bufferingOverrideEpoch.get()
        val prevBuffering = bufferingFlag
        if (nextBuffering && !prevBuffering) {
            lastConfirmedPlaybackTimeSec = currentTimeSecState.takeIf { it >= 0.0 } ?: -1.0
        }
        if (prevBuffering == nextBuffering) return
        bufferingFlag = nextBuffering
        if (nextBuffering && (bufferingOverrideEpoch.get() != overrideEpoch || !playingIntent || stoppedIntent)) {
            bufferingFlag = false
            return
        }
        dispatchLogic(gen) {
            if (bufferingOverrideEpoch.get() != overrideEpoch) return@dispatchLogic
            bufferingListener?.invoke(nextBuffering)
            bufferingStateChangedListener?.invoke(nextBuffering)
        }
    }

    private fun handlePlayFailureOnWorker(gen: Long) {
        setBufferingOnWorker(gen, false)
        workerPlaybackStartedGeneration = 0L
        playingIntent = false
        dispatchLogic(gen) {
            emitPlayingStateIfChanged(false)
            errorListener?.invoke("vlcj playback error")
        }
    }

    private val mediaPlayerEventListener: MediaPlayerEventAdapter = object : MediaPlayerEventAdapter() {
        override fun opening(mediaPlayer: MediaPlayer) {
            enqueueArmedEvent { gen ->
                if (playingIntent && !stoppedIntent) {
                    setBufferingOnWorker(gen, true)
                }
            }
        }

        override fun buffering(mediaPlayer: MediaPlayer, newCache: Float) {
            enqueueArmedEvent { gen ->
                val isDone = newCache >= 99.9f
                if (isDone) {
                    refreshVideoDimensionsOnWorker(mediaPlayer)
                }
                val nextBuf = !isDone && !stoppedIntent && playingIntent
                setBufferingOnWorker(gen, nextBuf)
                val dur = getDurationSeconds()
                val ranges = if (dur > 0.0) {
                    listOf(0.0 to dur * (newCache.coerceIn(0f, 100f) / 100.0))
                } else {
                    emptyList()
                }
                if (ranges.isNotEmpty()) {
                    bufferedRangesState = ranges
                    dispatchLogic(gen) {
                        bufferedRangesChangedListener?.invoke(ranges)
                    }
                }
            }
        }

        override fun playing(mediaPlayer: MediaPlayer) {
            enqueueArmedEvent { gen ->
                vlcActuallyPlaying = true
                setBufferingOnWorker(gen, false)
                refreshVideoDimensionsOnWorker(mediaPlayer)
                val becameReady = !mediaReadyFlag
                mediaReadyFlag = true
                seekableFlag = !usesOffsetOrUnseekableStream && mediaPlayer.status().isSeekable
                if (!seekableFlag) {
                    clearSeekBarrierOnWorker()
                }
                val shouldEmitPlaying = playingIntent
                mediaPlayer.controls().setRate(speedVal)
                mediaPlayer.audio().setVolume((volumeVal * 100f).toInt())
                mediaPlayer.audio().isMute = mutedFlag
                if (!internalSubtitlesEnabledState) {
                    mediaPlayer.subpictures().setTrack(-1)
                }
                refreshTracksOnWorker(mediaPlayer)
                if (!shouldEmitPlaying && !workerMediaHasStartPaused) {
                    if (mediaPlayer.status().canPause()) {
                        workerPendingPauseOnPausable = false
                        mediaPlayer.controls().setPause(true)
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
        }

        override fun pausableChanged(mediaPlayer: MediaPlayer, newPausable: Int) {
            enqueueArmedEvent { _ ->
                if (newPausable != 0 && workerPendingPauseOnPausable && !playingIntent) {
                    workerPendingPauseOnPausable = false
                    mediaPlayer.controls().setPause(true)
                }
            }
        }

        override fun paused(mediaPlayer: MediaPlayer) {
            enqueueArmedEvent { gen ->
                vlcActuallyPlaying = false
                setBufferingOnWorker(gen, false)
                refreshVideoDimensionsOnWorker(mediaPlayer)
                val becameReady = !mediaReadyFlag
                mediaReadyFlag = true
                if (!internalSubtitlesEnabledState) {
                    mediaPlayer.subpictures().setTrack(-1)
                }
                val stillWantsPlay = playingIntent && !stoppedIntent
                if (stillWantsPlay) {
                    workerMediaHasStartPaused = false
                    workerStartPausedFramePrimed = true
                    workerPendingPauseOnPausable = false
                    workerArmedGeneration = gen
                    workerPlaybackStartedGeneration = gen
                    mediaPlayer.controls().setPause(false)
                } else if (workerMediaHasStartPaused && !workerStartPausedFramePrimed) {
                    workerStartPausedFramePrimed = true
                    if (!usesOffsetOrUnseekableStream &&
                        !isSingleUseReadableStream &&
                        frameVersionCounter.get() == 0L &&
                        mediaPlayer.status().isSeekable
                    ) {
                        val targetSec = currentTimeSecState.coerceAtLeast(0.0)
                        if (targetSec > 0.0) {
                            mediaPlayer.controls().setTime((targetSec * 1000.0).toLong())
                        } else {
                            mediaPlayer.controls().setPosition(0f)
                        }
                    }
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
        }

        override fun stopped(mediaPlayer: MediaPlayer) {
            enqueueArmedEvent { gen ->
                workerPlaybackStartedGeneration = 0L
                workerPendingPauseOnPausable = false
                vlcActuallyPlaying = false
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
                        dispatchLogic(gen) {
                            endedListener?.invoke()
                            emitPlayingStateIfChanged(false)
                        }
                    } else {
                        dispatchLogic(gen) {
                            emitPlayingStateIfChanged(false)
                            errorListener?.invoke("libvlc playback stopped unexpectedly")
                        }
                    }
                } else if (!playingIntent) {
                    dispatchLogic(gen) {
                        emitPlayingStateIfChanged(false)
                    }
                }
            }
        }

        override fun timeChanged(mediaPlayer: MediaPlayer, newTime: Long) {
            enqueueArmedEvent { gen ->
                if (newTime >= 0L && !(stoppedIntent && !playingIntent)) {
                    applyVlcjTimeUpdateOnWorker(gen, newTime / 1000.0, forceEmit = true)
                }
            }
        }

        override fun positionChanged(mediaPlayer: MediaPlayer, newPosition: Float) {
            enqueueArmedEvent { gen ->
                if (!(stoppedIntent && !playingIntent) && newPosition in 0f..1f) {
                    val effectiveDur = getDurationSeconds()
                    if (effectiveDur > 0.0) {
                        val sec = (newPosition.toDouble() * effectiveDur).coerceIn(0.0, effectiveDur)
                        applyVlcjTimeUpdateOnWorker(gen, sec, forceEmit = false)
                    }
                }
            }
        }

        override fun lengthChanged(mediaPlayer: MediaPlayer, newLength: Long) {
            enqueueArmedEvent { gen ->
                refreshVideoDimensionsOnWorker(mediaPlayer)
                if (newLength > 0L) {
                    val durSec = newLength / 1000.0
                    nativeLengthSecState = durSec
                    durationSecState = durSec
                    val becameReady = !mediaReadyFlag
                    mediaReadyFlag = true
                    dispatchLogic(gen) {
                        if (becameReady) {
                            onMediaReadyListener?.invoke()
                        }
                        if (durationSecOverride == null) {
                            durationChangedListener?.invoke(durSec)
                        }
                    }
                }
            }
        }

        override fun videoOutput(mediaPlayer: MediaPlayer, newCount: Int) {
            if (newCount > 0) {
                enqueueArmedEvent { gen ->
                    refreshVideoDimensionsOnWorker(mediaPlayer)
                    if (!internalSubtitlesEnabledState) {
                        mediaPlayer.subpictures().setTrack(-1)
                    }
                    val becameReady = !mediaReadyFlag
                    mediaReadyFlag = true
                    if (becameReady) {
                        dispatchLogic(gen) { onMediaReadyListener?.invoke() }
                    }
                }
            }
        }

        override fun elementaryStreamAdded(mediaPlayer: MediaPlayer, type: TrackType, id: Int) {
            enqueueArmedEvent { gen ->
                if (type == TrackType.AUDIO) {
                    mediaPlayer.audio().setVolume((volumeVal * 100f).toInt())
                    mediaPlayer.audio().isMute = mutedFlag
                }
                refreshTracksOnWorker(mediaPlayer)
                dispatchLogic(gen) { tracksChangedListener?.invoke() }
            }
        }

        override fun elementaryStreamDeleted(mediaPlayer: MediaPlayer, type: TrackType, id: Int) {
            enqueueArmedEvent { gen ->
                refreshTracksOnWorker(mediaPlayer)
                dispatchLogic(gen) { tracksChangedListener?.invoke() }
            }
        }

        override fun elementaryStreamSelected(mediaPlayer: MediaPlayer, type: TrackType, id: Int) {
            enqueueArmedEvent { gen ->
                if (!internalSubtitlesEnabledState && type == TrackType.TEXT) {
                    mediaPlayer.subpictures().setTrack(-1)
                }
                refreshTracksOnWorker(mediaPlayer)
                dispatchLogic(gen) { tracksChangedListener?.invoke() }
            }
        }

        override fun seekableChanged(mediaPlayer: MediaPlayer, newSeekable: Int) {
            enqueueArmedEvent { _ ->
                seekableFlag = !usesOffsetOrUnseekableStream && newSeekable != 0
                if (!seekableFlag && vlcActuallyPlaying) {
                    clearSeekBarrierOnWorker()
                }
            }
        }

        override fun finished(mediaPlayer: MediaPlayer) {
            enqueueArmedEvent { gen ->
                workerPlaybackStartedGeneration = 0L
                vlcActuallyPlaying = false
                val url = currentSourceUrl
                if (loopEnabled && !isSingleUseReadableStream && url.isNotBlank()) {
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
                        }
                    }
                    clearSeekBarrierOnWorker()
                    if (!playingIntent && !stoppedIntent && isRemoteUrl(url)) {
                        workerNeedsReopenOnResume = true
                        setBufferingOnWorker(gen, false)
                    } else {
                        playingIntent = false
                        workerResumeOnReconnect = false
                        setBufferingOnWorker(gen, false)
                        dispatchLogic(gen) {
                            endedListener?.invoke()
                            emitPlayingStateIfChanged(false)
                        }
                    }
                }
            }
        }

        override fun error(mediaPlayer: MediaPlayer) {
            enqueueArmedEvent { gen ->
                workerPlaybackStartedGeneration = 0L
                clearSeekBarrierOnWorker()
                val wasPlaying = playingIntent
                val isRemote = isRemoteUrl(currentSourceUrl)
                vlcActuallyPlaying = false
                setBufferingOnWorker(gen, false)
                if (!wasPlaying && !stoppedIntent && isRemote) {
                    workerNeedsReopenOnResume = true
                } else {
                    workerResumeOnReconnect = wasPlaying && !stoppedIntent && isRemote
                    playingIntent = false
                    dispatchLogic(gen) {
                        emitPlayingStateIfChanged(false)
                        errorListener?.invoke("vlcj playback error")
                    }
                }
            }
        }
    }

    private fun attachEventsOnWorker(player: MediaPlayer) {
        nativeResources.eventListener = mediaPlayerEventListener
        player.events().addMediaPlayerEventListener(mediaPlayerEventListener)
    }

    private fun applyVlcjTimeUpdateOnWorker(gen: Long, sec: Double, forceEmit: Boolean) {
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
        if (forceEmit || lastDispatchedTimeSec < 0.0 || abs(sec - lastDispatchedTimeSec) >= 0.10) {
            lastDispatchedTimeSec = sec
            dispatchLogic(gen) { timeUpdateListener?.invoke(sec) }
        }
    }

    // Direct synchronous test entrypoints for JVM unit coverage suites (Wave9 / Wave11 / Wave13)
    internal fun handleVlcjPlaying() {
        val becameReady = !mediaReadyFlag
        mediaReadyFlag = true
        if (becameReady) {
            onMediaReadyListener?.invoke()
        }
        playingStateChangedListener?.invoke(true)
    }

    internal fun handleVlcjPaused() {
        playingStateChangedListener?.invoke(false)
    }

    internal fun handleVlcjStopped() {
        playingStateChangedListener?.invoke(false)
    }

    internal fun handleVlcjTimeChanged(newTime: Long) {
        if (newTime >= 0L) {
            val sec = newTime / 1000.0
            pendingSeekBarrierTargetSec = -1.0
            currentTimeSecState = sec
            timeUpdateListener?.invoke(sec)
        }
    }

    internal fun handleVlcjLengthChanged(newLength: Long) {
        if (newLength > 0L) {
            val durSec = newLength / 1000.0
            nativeLengthSecState = durSec
            durationSecState = durSec
            val becameReady = !mediaReadyFlag
            mediaReadyFlag = true
            if (becameReady) {
                onMediaReadyListener?.invoke()
            }
            if (durationSecOverride == null) {
                durationChangedListener?.invoke(durSec)
            }
        }
    }

    internal fun handleVlcjFinished() {
        if (loopEnabled && !isSingleUseReadableStream && currentSourceUrl.isNotBlank() && !disposedFlag.get()) {
            val gen = sessionGeneration.get()
            val url = currentSourceUrl
            enqueueCommand(gen) {
                val mp = nativeResources.vlcjComponent?.mediaPlayer() ?: return@enqueueCommand
                val options = buildMediaOptions(workerVlcConfig, url, 0.0, startPaused = false)
                workerArmedGeneration = 0L
                mp.controls().stop()
                workerArmedGeneration = gen
                mp.media().play(url, *options)
            }
            return
        }
        playingIntent = false
        playingStateChangedListener?.invoke(false)
        endedListener?.invoke()
    }

    internal fun handleVlcjBuffering(newCache: Float) {
        val isBuf = newCache < 100f
        bufferingFlag = isBuf
        bufferingListener?.invoke(isBuf)
        bufferingStateChangedListener?.invoke(isBuf)
        val dur = getDurationSeconds()
        if (dur > 0.0) {
            val endSec = dur * (newCache.coerceIn(0f, 100f) / 100.0)
            bufferedRangesState = listOf(0.0 to endSec)
            bufferedRangesChangedListener?.invoke(bufferedRangesState)
        }
    }

    internal fun handleVlcjError() {
        playingIntent = false
        playingStateChangedListener?.invoke(false)
        errorListener?.invoke("vlcj playback error")
    }

    internal fun handleAnalyzerPcmBytes(bytes: ByteArray, sampleCount: Int) {
        val analyzer = attachedAnalyzer ?: return
        val byteCount = (sampleCount * 4).coerceIn(0, 65536).coerceAtMost(bytes.size)
        if (byteCount > 0) {
            val gain = if (mutedFlag) 0f else volumeVal.coerceIn(0f, 2f)
            analyzer.pushPcmS16Le(
                bytes = bytes,
                byteCount = byteCount,
                channels = 2,
                volumeScale = gain
            )
        }
    }

    private fun refreshTracksOnWorker(player: MediaPlayer) {
        val audioDescs = player.audio().trackDescriptions()?.filter { it.id() != -1 }.orEmpty()
        var curAudio = player.audio().track()
        val wantedAudio = desiredAudioTrackId
        if (wantedAudio != null && audioDescs.isNotEmpty() && (vlcActuallyPlaying || curAudio != -1)) {
            val resolved = resolveVlcjTrackId(audioDescs.map { it.id() }, wantedAudio)
            if (resolved != null && resolved != curAudio && resolved != workerRequestedAudioTrackId) {
                val rc = player.audio().setTrack(resolved)
                if (rc == 0) {
                    workerRequestedAudioTrackId = resolved
                }
                val refreshedCur = player.audio().track()
                curAudio = when {
                    refreshedCur == resolved -> resolved
                    rc == 0 && (refreshedCur == -1 || refreshedCur == curAudio) -> resolved
                    audioDescs.any { it.id() == refreshedCur } -> refreshedCur
                    else -> curAudio
                }
            }
        }
        cachedAudioTracks = audioDescs.map { desc ->
            MediaTrackInfo(
                id = desc.id().toString(),
                label = desc.description() ?: "Track ${desc.id()}",
                language = "und",
                isSelected = desc.id() == curAudio
            )
        }

        val spuDescs = player.subpictures().trackDescriptions()?.filter { it.id() != -1 }.orEmpty()
        val curSpu = player.subpictures().track()
        cachedSubtitleTracks = if (spuDescs.isNotEmpty()) {
            spuDescs.map { desc ->
                SubtitleTrackInfo(
                    id = desc.id().toString(),
                    label = desc.description() ?: "Subtitle ${desc.id()}",
                    language = "und",
                    isSelected = desc.id() == curSpu
                )
            }
        } else {
            externalSubtitles.toList()
        }
        if (subtitleDisabledByUser || !internalSubtitlesEnabledState) {
            if (curSpu != -1) {
                player.subpictures().setTrack(-1)
            }
        } else {
            val wantedSub = pendingSubtitleTrackId
            if (wantedSub != null && spuDescs.isNotEmpty()) {
                val resolved = resolveVlcjTrackId(spuDescs.map { it.id() }, wantedSub)
                if (resolved != null) {
                    pendingSubtitleTrackId = null
                    if (resolved != curSpu) {
                        player.subpictures().setTrack(resolved)
                    }
                }
            }
        }
    }

    private fun resolveVlcjTrackId(ids: List<Int>, trackId: String): Int? =
        if (trackId.startsWith("index:")) {
            trackId.removePrefix("index:").toIntOrNull()?.let { idx -> ids.getOrNull(idx) }
        } else {
            val id = trackId.toIntOrNull()
            when {
                id != null && id in ids -> id
                id != null -> ids.getOrNull(id)
                else -> null
            }
        }

    private fun buildMediaOptions(
        config: VlcConfiguration,
        url: String,
        seekOffsetSeconds: Double,
        startPaused: Boolean
    ): Array<String> {
        val remote = isRemoteUrl(url)
        val vlcSeek = if (usesOffsetOrUnseekableStream) 0.0 else seekOffsetSeconds.coerceAtLeast(0.0)
        workerMediaStartOffsetSec = vlcSeek
        val base = VlcPlatformCapabilities.buildMediaOptions(
            config = config,
            seekOffsetSeconds = vlcSeek,
            includeVideoOptions = true,
            allowWindowVoutOption = false,
            includeHttpReconnect = remote,
            isMacOs = System.getProperty("os.name").orEmpty().lowercase().contains("mac")
        ).toMutableList()
        if (!internalSubtitlesEnabledState) {
            base.add(":no-spu")
        }
        if (startPaused) {
            base.add(":start-paused")
        }
        lastCreatedMediaOptionsForTest = base.toList()
        return base.toTypedArray()
    }

    private fun applyConfigurationOnWorker(player: MediaPlayer, config: VlcConfiguration) {
        val (nextModule, nextDeviceId) = SwingMediaExtensionProvider.applyAudioConfiguration(
            mediaPlayer = player,
            config = config,
            previousModule = workerLastAppliedAudioOutputModule,
            previousDeviceId = workerLastAppliedAudioDeviceId
        )
        workerLastAppliedAudioOutputModule = nextModule
        workerLastAppliedAudioDeviceId = nextDeviceId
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
        try { nativeResources.vlcjComponent?.mediaPlayer()?.controls()?.stop() } catch (caughtEx10: Throwable) { if (caughtEx10 is CancellationException) throw caughtEx10; if (caughtEx10 is Error) throw caughtEx10; catchLogger.debug("Recovered exception: ${caughtEx10.message ?: caughtEx10}") }
        nativeResources.activeCallbackMedia = null
        prev.closeStream()
    }

    private fun releaseVlcjOnWorker() {
        workerArmedGeneration = 0L
        nativeResources.analyzerTapPlayer?.let { tap ->
            try { tap.controls().stop() } catch (caughtEx11: Throwable) { if (caughtEx11 is CancellationException) throw caughtEx11; if (caughtEx11 is Error) throw caughtEx11; catchLogger.debug("Recovered exception: ${caughtEx11.message ?: caughtEx11}") }
            try { tap.release() } catch (caughtEx12: Throwable) { if (caughtEx12 is CancellationException) throw caughtEx12; if (caughtEx12 is Error) throw caughtEx12; catchLogger.debug("Recovered exception: ${caughtEx12.message ?: caughtEx12}") }
        }
        nativeResources.analyzerTapPlayer = null
        nativeResources.analyzerAudioCallback = null
        analyzerLoadedUrl = null

        val comp = nativeResources.vlcjComponent
        val mp = try { comp?.mediaPlayer() } catch (caughtEx13: Throwable) { if (caughtEx13 is CancellationException) throw caughtEx13; if (caughtEx13 is Error) throw caughtEx13; catchLogger.debug("Recovered exception: ${caughtEx13.message ?: caughtEx13}"); null }
        nativeResources.eventListener?.let { listener ->
            try { mp?.events()?.removeMediaPlayerEventListener(listener) } catch (caughtEx14: Throwable) { if (caughtEx14 is CancellationException) throw caughtEx14; if (caughtEx14 is Error) throw caughtEx14; catchLogger.debug("Recovered exception: ${caughtEx14.message ?: caughtEx14}") }
        }
        nativeResources.eventListener = null
        releasePinnedCallbackMediaOnWorker()
        nativeResources.vlcjComponent = null
        try { comp?.release() } catch (caughtEx15: Throwable) { if (caughtEx15 is CancellationException) throw caughtEx15; if (caughtEx15 is Error) throw caughtEx15; catchLogger.debug("Recovered exception: ${caughtEx15.message ?: caughtEx15}") }

        val factory = nativeResources.vlcjFactory
        nativeResources.vlcjFactory = null
        try { factory?.release() } catch (caughtEx16: Throwable) { if (caughtEx16 is CancellationException) throw caughtEx16; if (caughtEx16 is Error) throw caughtEx16; catchLogger.debug("Recovered exception: ${caughtEx16.message ?: caughtEx16}") }
        clearSeekBarrierOnWorker()
        workerLastAppliedInstanceArgs = emptyList()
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

    internal fun applyVlcConfiguration(config: VlcConfiguration) {
        if (disposedFlag.get()) return
        workerVlcConfig = config
        val gen = sessionGeneration.get()
        val savedUrl = currentSourceUrl
        val isStream = isSingleUseReadableStream
        val savedSec = getCurrentTimeSeconds().coerceAtLeast(0.0)
        enqueueCommand(gen) {
            val desiredArgs = buildDesiredInstanceArgs(config)
            val existing = nativeResources.vlcjComponent?.mediaPlayer()
            if (existing != null && desiredArgs == workerLastAppliedInstanceArgs) {
                applyConfigurationOnWorker(existing, config)
            } else if (!isStream) {
                val shouldPlayNow = playingIntent && !stoppedIntent
                workerArmedGeneration = 0L
                workerPlaybackStartedGeneration = 0L
                workerRequestedAudioTrackId = null
                workerPendingPauseOnPausable = false
                val rebuilt = ensureVlcjComponentOnWorker(config) ?: return@enqueueCommand
                if (savedUrl.isNotBlank()) {
                    val startPaused = !shouldPlayNow && preloadModeState != MediaPreloadMode.NONE
                    armSeekBarrierOnWorker(savedSec)
                    val options = buildMediaOptions(config, savedUrl, savedSec, startPaused)
                    workerMediaHasStartPaused = startPaused
                    workerStartPausedFramePrimed = false
                    rebuilt.audio().setVolume((volumeVal * 100f).toInt())
                    rebuilt.audio().isMute = mutedFlag
                    workerArmedGeneration = gen
                    if (shouldPlayNow || startPaused) {
                        if (rebuilt.media().play(savedUrl, *options)) {
                            workerPlaybackStartedGeneration = gen
                        } else {
                            handlePlayFailureOnWorker(gen)
                        }
                    } else {
                        rebuilt.media().prepare(savedUrl, *options)
                    }
                }
            }
        }
    }

    private fun ensureAnalyzerTapPlayerOnWorker(): MediaPlayer? {
        if (attachedAnalyzer == null || isSingleUseReadableStream || disposedFlag.get()) {
            return null
        }
        nativeResources.analyzerTapPlayer?.let { return it }
        val factory = nativeResources.vlcjFactory ?: return null
        val mp = try { factory.mediaPlayers().newMediaPlayer() } catch (caughtEx17: Throwable) { if (caughtEx17 is CancellationException) throw caughtEx17; if (caughtEx17 is Error) throw caughtEx17; catchLogger.debug("Recovered exception: ${caughtEx17.message ?: caughtEx17}"); null } ?: return null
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
        mp.audio().callback("S16N", 44100, 2, callback)
        nativeResources.analyzerTapPlayer = mp
        return mp
    }

    private fun syncAnalyzerTapMediaOnWorker(url: String, seekOffsetSeconds: Double) {
        if (attachedAnalyzer == null || isSingleUseReadableStream || url.isBlank()) return
        val tapPlayer = ensureAnalyzerTapPlayerOnWorker() ?: return
        val vlcSeek = if (usesOffsetOrUnseekableStream) 0.0 else seekOffsetSeconds.coerceAtLeast(0.0)
        val options = if (vlcSeek > 0.0) {
            arrayOf(":no-video", ":start-time=$vlcSeek")
        } else {
            arrayOf(":no-video")
        }
        tapPlayer.media().prepare(url, *options)
        analyzerLoadedUrl = url
    }

    private fun updateNetworkMonitorSubscription(url: String, isCallbackStream: Boolean) {
        if (!isCallbackStream && isRemoteUrl(url) && !disposedFlag.get()) {
            if (networkListenerUnsubscribe == null) {
                networkListenerUnsubscribe = SwingVlcNetworkMonitor.addListener { isOnline ->
                    handleNetworkConnectivityChanged(isOnline)
                }
            }
        } else {
            networkListenerUnsubscribe?.invoke()
            networkListenerUnsubscribe = null
        }
    }

    private fun handleNetworkConnectivityChanged(isOnline: Boolean) {
        if (disposedFlag.get()) return
        if (isSingleUseReadableStream || !isRemoteUrl(currentSourceUrl)) return
        val gen = sessionGeneration.get()
        enqueueCommand(gen) {
            val url = currentSourceUrl
            if (isSingleUseReadableStream || !isRemoteUrl(url)) return@enqueueCommand
            if (!isOnline) {
                workerNetworkInterrupted = true
                if (!playingIntent) {
                    workerNeedsReopenOnResume = true
                }
                return@enqueueCommand
            }
            val existingState = nativeResources.vlcjComponent?.mediaPlayer()?.status()?.state()
            val needsRecovery = workerNetworkInterrupted ||
                existingState == State.STOPPED ||
                existingState == State.ENDED ||
                existingState == State.ERROR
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
        val player = ensureVlcjComponentOnWorker(workerVlcConfig) ?: return
        workerMediaHasStartPaused = false
        workerStartPausedFramePrimed = true
        workerPendingPauseOnPausable = false
        workerRequestedAudioTrackId = null
        workerNeedsReopenOnResume = false
        workerArmedGeneration = 0L
        workerPlaybackStartedGeneration = 0L
        player.controls().stop()
        vlcActuallyPlaying = false
        lastConfirmedPlaybackTimeSec = -1.0
        armSeekBarrierOnWorker(resumeOffsetSec)
        val options = buildMediaOptions(workerVlcConfig, url, resumeOffsetSec, startPaused = false)
        player.audio().setVolume((volumeVal * 100f).toInt())
        player.audio().isMute = mutedFlag
        workerArmedGeneration = gen
        if (playUrlOrHttpCallbackOnWorker(player, url, options, autoPlay = true)) {
            workerPlaybackStartedGeneration = gen
        } else {
            handlePlayFailureOnWorker(gen)
        }
        if (attachedAnalyzer != null && !isSingleUseReadableStream && url.isNotBlank()) {
            syncAnalyzerTapMediaOnWorker(url, resumeOffsetSec)
            nativeResources.analyzerTapPlayer?.controls()?.play()
        }
    }

    private fun resetStateForNewSource(
        effectiveUrl: String,
        options: MediaSourceOptions,
        isCallbackStream: Boolean
    ) {
        val initialSeek = options.seekOffsetSeconds.coerceAtLeast(0.0)
        val effectiveDur = options.durationOverrideSeconds
        val wasBuffering = bufferingFlag
        currentSourceUrl = effectiveUrl
        currentTimelineOriginIsSeekOffset = options.timelineOriginIsSeekOffset
        currentByteRangeSeekable = options.byteRangeSeekable
        stoppedIntent = false
        currentTimeSecState = initialSeek
        lastDispatchedTimeSec = -1.0
        lastConfirmedPlaybackTimeSec = -1.0
        workerNetworkInterrupted = false
        workerNeedsReopenOnResume = false
        workerMediaStartOffsetSec = if (usesOffsetOrUnseekableStream) 0.0 else initialSeek
        pendingSeekBarrierTargetSec = if (initialSeek > 0.0 && !usesOffsetOrUnseekableStream) initialSeek else -1.0
        durationSecState = effectiveDur ?: 0.0
        nativeLengthSecState = 0.0
        durationSecOverride = effectiveDur
        mediaReadyFlag = false
        vlcActuallyPlaying = false
        bufferingFlag = false
        bufferingOverrideEpoch.incrementAndGet()
        seekableFlag = options.byteRangeSeekable
        naturalVideoWidthCached = 0
        naturalVideoHeightCached = 0
        cachedAudioTracks = emptyList()
        cachedSubtitleTracks = emptyList()
        desiredAudioTrackId = null
        pendingSubtitleTrackId = null
        externalSubtitles.clear()
        if (wasBuffering) {
            bufferingListener?.invoke(false)
            bufferingStateChangedListener?.invoke(false)
        }
        updateNetworkMonitorSubscription(effectiveUrl, isCallbackStream)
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

        resetStateForNewSource(effectiveUrl, effectiveOptions, isCallbackStream = false)
        if (url.isBlank()) {
            frameVersionCounter.set(0L)
            synchronized(frameBufferLock) {
                displayBuffers[0] = null
                displayBuffers[1] = null
            }
        }
        nativeWidget.putClientProperty("videoUri", url)

        val runtimeAvailable = SwingMediaExtensionProvider.isLibVlcRuntimeAvailable()
        if (!runtimeAvailable && effectiveUrl.isNotBlank()) {
            enqueueCommand(gen) {
                workerArmedGeneration = 0L
                releasePinnedCallbackMediaOnWorker()
                nativeResources.vlcjComponent?.mediaPlayer()?.controls()?.stop()
                nativeResources.analyzerTapPlayer?.controls()?.stop()
            }
            errorListener?.invoke("libvlcj runtime is unavailable for Swing video playback")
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
                errorListener?.invoke("Invalid data URL video media source")
            }
            return
        }

        if (effectiveUrl.startsWith("synth:", ignoreCase = true)) {
            enqueueCommand(gen) {
                workerArmedGeneration = 0L
                releasePinnedCallbackMediaOnWorker()
                nativeResources.vlcjComponent?.mediaPlayer()?.controls()?.stop()
                nativeResources.analyzerTapPlayer?.controls()?.stop()
            }
            errorListener?.invoke("Synthetic synth:// URLs are unsupported in SwingVideoPlayerImpl")
            return
        }

        val config = MediaExtension.vlcConfiguration
        workerVlcConfig = config
        val startPaused = !playingIntent && preloadModeState != MediaPreloadMode.NONE && effectiveUrl.isNotBlank()
        val hasAnalyzer = attachedAnalyzer != null

        enqueueCommand(gen) {
            workerArmedGeneration = 0L
            workerPlaybackStartedGeneration = 0L
            releasePinnedCallbackMediaOnWorker()
            val player = ensureVlcjComponentOnWorker(config)
            if (player == null) {
                if (effectiveUrl.isNotBlank()) {
                    dispatchLogic(gen) { errorListener?.invoke("libvlcj failed initializing Swing video player") }
                }
                return@enqueueCommand
            }
            if (player.status().state() != State.NOTHING_SPECIAL) {
                player.controls().stop()
            }
            workerRequestedAudioTrackId = null
            workerPendingPauseOnPausable = false
            val startPausedNow = startPaused && !playingIntent
            val autoPlayNow = effectiveUrl.isNotBlank() && (playingIntent || startPausedNow)
            workerMediaHasStartPaused = startPausedNow
            workerStartPausedFramePrimed = false
            armSeekBarrierOnWorker(initialSeek)
            if (effectiveUrl.isNotBlank()) {
                val mediaOpts = buildMediaOptions(config, effectiveUrl, initialSeek, startPausedNow)
                player.audio().setVolume((volumeVal * 100f).toInt())
                player.audio().isMute = mutedFlag
                applyConfigurationOnWorker(player, config)
                workerArmedGeneration = gen
                if (autoPlayNow) {
                    if (playUrlOrHttpCallbackOnWorker(player, effectiveUrl, mediaOpts, autoPlay = true)) {
                        workerPlaybackStartedGeneration = gen
                    } else {
                        handlePlayFailureOnWorker(gen)
                    }
                } else {
                    playUrlOrHttpCallbackOnWorker(player, effectiveUrl, mediaOpts, autoPlay = false)
                }
                if (hasAnalyzer) {
                    syncAnalyzerTapMediaOnWorker(effectiveUrl, initialSeek)
                    if (playingIntent) {
                        nativeResources.analyzerTapPlayer?.controls()?.play()
                    }
                }
            } else {
                workerArmedGeneration = 0L
                player.controls().stop()
                player.audio().setVolume((volumeVal * 100f).toInt())
                player.audio().isMute = mutedFlag
            }
        }

        if ((effectiveDur != null || resolved.resolvedUrl == null || !runtimeAvailable) && url.isNotBlank()) {
            mediaReadyFlag = true
            onMediaReadyListener?.invoke()
        }
        if (effectiveDur != null) {
            dispatchLogic(gen) { durationChangedListener?.invoke(effectiveDur) }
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
                    try { readable.close() } catch (caughtEx18: Throwable) { if (caughtEx18 is CancellationException) throw caughtEx18; if (caughtEx18 is Error) throw caughtEx18; catchLogger.debug("Recovered exception: ${caughtEx18.message ?: caughtEx18}") }
                    return@runOnLogicAsync
                }
                setSourceReadable(readable, mimeType = null, contentLength = null, options = options)
            } else if (resolvedUrl.isNotBlank()) {
                setSource(resolvedUrl, options)
            } else {
                errorListener?.invoke("Resource media unavailable: ${resId.canonicalRelativePath}")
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
            try { readable.close() } catch (caughtEx19: Throwable) { if (caughtEx19 is CancellationException) throw caughtEx19; if (caughtEx19 is Error) throw caughtEx19; catchLogger.debug("Recovered exception: ${caughtEx19.message ?: caughtEx19}") }
            return
        }
        val runtimeAvailable = SwingMediaExtensionProvider.isLibVlcRuntimeAvailable()
        if (!runtimeAvailable) {
            try { readable.close() } catch (caughtEx20: Throwable) { if (caughtEx20 is CancellationException) throw caughtEx20; if (caughtEx20 is Error) throw caughtEx20; catchLogger.debug("Recovered exception: ${caughtEx20.message ?: caughtEx20}") }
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

        val effectiveSeek = options.seekOffsetSeconds.coerceAtLeast(0.0)
        val effectiveDur = options.durationOverrideSeconds
        resetStateForNewSource("", options, isCallbackStream = true)
        frameVersionCounter.set(0L)
        synchronized(frameBufferLock) {
            displayBuffers[0] = null
            displayBuffers[1] = null
        }
        nativeWidget.putClientProperty("videoUri", if (isSingleUse) "genericui-stream://knode" else "genericui-data://memory")

        val runtimeAvailable = SwingMediaExtensionProvider.isLibVlcRuntimeAvailable()
        if (!runtimeAvailable) {
            callbackMedia.signalAbort()
            callbackMedia.closeStream()
            enqueueCommand(gen) {
                workerArmedGeneration = 0L
                releasePinnedCallbackMediaOnWorker()
                nativeResources.vlcjComponent?.mediaPlayer()?.controls()?.stop()
                nativeResources.analyzerTapPlayer?.controls()?.stop()
            }
            errorListener?.invoke("libvlcj runtime is unavailable for Swing video readable playback")
            return
        }

        nativeResources.pendingCallbackMedia = callbackMedia
        val config = MediaExtension.vlcConfiguration
        workerVlcConfig = config
        val startPaused = !playingIntent && preloadModeState != MediaPreloadMode.NONE

        enqueueCommand(gen) {
            workerArmedGeneration = 0L
            releasePinnedCallbackMediaOnWorker()
            try { nativeResources.analyzerTapPlayer?.controls()?.stop() } catch (caughtEx21: Throwable) { if (caughtEx21 is CancellationException) throw caughtEx21; if (caughtEx21 is Error) throw caughtEx21; catchLogger.debug("Recovered exception: ${caughtEx21.message ?: caughtEx21}") }
            if (nativeResources.pendingCallbackMedia !== callbackMedia) {
                callbackMedia.signalAbort()
                callbackMedia.closeStream()
                return@enqueueCommand
            }
            nativeResources.pendingCallbackMedia = null
            val player = ensureVlcjComponentOnWorker(config)
            if (player == null) {
                callbackMedia.signalAbort()
                callbackMedia.closeStream()
                dispatchLogic(gen) {
                    errorListener?.invoke("libvlcj failed initializing Swing video player for readable stream")
                }
                return@enqueueCommand
            }
            workerPlaybackStartedGeneration = 0L
            if (player.status().state() != State.NOTHING_SPECIAL) {
                player.controls().stop()
            }
            workerRequestedAudioTrackId = null
            workerPendingPauseOnPausable = false
            val startPausedNow = startPaused && !playingIntent
            val autoPlayNow = playingIntent || startPausedNow
            workerMediaHasStartPaused = startPausedNow
            workerStartPausedFramePrimed = false
            armSeekBarrierOnWorker(effectiveSeek)
            player.audio().setVolume((volumeVal * 100f).toInt())
            player.audio().isMute = mutedFlag

            val vlcSeek = if (usesOffsetOrUnseekableStream) 0.0 else effectiveSeek
            workerMediaStartOffsetSec = vlcSeek
            val mediaOpts = VlcPlatformCapabilities.buildMediaOptions(
                config = config,
                seekOffsetSeconds = vlcSeek,
                includeVideoOptions = true,
                allowWindowVoutOption = false,
                includeHttpReconnect = false,
                isMacOs = System.getProperty("os.name").orEmpty().lowercase().contains("mac")
            ).toMutableList().apply {
                if (!internalSubtitlesEnabledState) add(":no-spu")
                if (startPausedNow) add(":start-paused")
            }.toTypedArray()
            lastCreatedMediaOptionsForTest = mediaOpts.toList()
            applyConfigurationOnWorker(player, config)
            nativeResources.activeCallbackMedia = callbackMedia
            workerArmedGeneration = gen
            if (autoPlayNow) {
                if (player.media().play(callbackMedia, *mediaOpts)) {
                    workerPlaybackStartedGeneration = gen
                } else {
                    workerArmedGeneration = 0L
                    releasePinnedCallbackMediaOnWorker()
                    handlePlayFailureOnWorker(gen)
                }
            } else if (!player.media().prepare(callbackMedia, *mediaOpts)) {
                workerArmedGeneration = 0L
                releasePinnedCallbackMediaOnWorker()
                dispatchLogic(gen) { errorListener?.invoke("vlcj failed to prepare callback media stream") }
            }
        }

        if (effectiveDur != null) {
            mediaReadyFlag = true
            onMediaReadyListener?.invoke()
            dispatchLogic(gen) { durationChangedListener?.invoke(effectiveDur) }
        }
    }

    override fun updateDurationOverride(durationSeconds: Double) {
        if (durationSeconds.isFinite() && durationSeconds > 0.0 && durationSecOverride != durationSeconds) {
            durationSecOverride = durationSeconds
            durationChangedListener?.invoke(durationSeconds)
        }
    }

    override fun play() {
        if (disposedFlag.get()) return
        val wasPlaying = playingIntent
        stoppedIntent = false
        playingIntent = true
        if (!wasPlaying) {
            emitPlayingStateIfChanged(true)
        }

        val url = currentSourceUrl
        val isStream = isSingleUseReadableStream
        if (url.isBlank() && !isStream && nativeResources.activeCallbackMedia == null && nativeResources.pendingCallbackMedia == null) return
        val gen = sessionGeneration.get()
        val config = MediaExtension.vlcConfiguration
        val resumeOffset = getCurrentTimeSeconds().coerceAtLeast(0.0)
        val hasAnalyzer = attachedAnalyzer != null

        enqueueCommand(gen) {
            workerPendingPauseOnPausable = false
            val player = ensureVlcjComponentOnWorker(config) ?: return@enqueueCommand
            val state = player.status().state()
            val needsStartTimeReopen = state == State.NOTHING_SPECIAL && !usesOffsetOrUnseekableStream &&
                abs(resumeOffset - workerMediaStartOffsetSec) > 0.5
            if (!isStream && url.isNotBlank() && (
                    workerNeedsReopenOnResume ||
                        needsStartTimeReopen ||
                        state == State.STOPPED ||
                        state == State.ENDED ||
                        state == State.ERROR
                    )
            ) {
                reopenUrlMediaOnWorker(gen = gen, url = url, resumeOffsetSec = resumeOffset)
                return@enqueueCommand
            }
            workerNeedsReopenOnResume = false
            if (state == State.PAUSED) {
                workerMediaHasStartPaused = false
                workerStartPausedFramePrimed = true
                player.audio().setVolume((volumeVal * 100f).toInt())
                player.audio().isMute = mutedFlag
                workerArmedGeneration = gen
                workerPlaybackStartedGeneration = gen
                player.controls().setPause(false)
            } else if (!isStream && (state == State.STOPPED || state == State.ENDED || state == State.ERROR)) {
                val activeCb = nativeResources.activeCallbackMedia
                if (activeCb != null) {
                    workerMediaHasStartPaused = false
                    workerStartPausedFramePrimed = true
                    workerArmedGeneration = 0L
                    workerPlaybackStartedGeneration = 0L
                    workerRequestedAudioTrackId = null
                    player.controls().stop()
                    armSeekBarrierOnWorker(resumeOffset)
                    player.audio().setVolume((volumeVal * 100f).toInt())
                    player.audio().isMute = mutedFlag
                    val vlcSeek = if (usesOffsetOrUnseekableStream) 0.0 else resumeOffset
                    workerMediaStartOffsetSec = vlcSeek
                    val options = VlcPlatformCapabilities.buildMediaOptions(
                        config = config,
                        seekOffsetSeconds = vlcSeek,
                        includeVideoOptions = true,
                        allowWindowVoutOption = false,
                        includeHttpReconnect = false,
                        isMacOs = System.getProperty("os.name").orEmpty().lowercase().contains("mac")
                    ).toMutableList().apply {
                        if (!internalSubtitlesEnabledState) add(":no-spu")
                    }.toTypedArray()
                    lastCreatedMediaOptionsForTest = options.toList()
                    workerArmedGeneration = gen
                    if (player.media().play(activeCb, *options)) {
                        workerPlaybackStartedGeneration = gen
                    } else {
                        handlePlayFailureOnWorker(gen)
                    }
                }
            } else {
                workerStartPausedFramePrimed = true
                if (workerAwaitingSeekTargetMs >= 0L) {
                    workerAwaitingSeekStartMark = TimeSource.Monotonic.markNow()
                }
                workerArmedGeneration = gen
                val alreadyPlayingCurrentGen =
                    state == State.PLAYING && vlcActuallyPlaying && workerPlaybackStartedGeneration == gen
                if (!alreadyPlayingCurrentGen) {
                    player.controls().play()
                    workerPlaybackStartedGeneration = gen
                }
            }
            if (hasAnalyzer && !isStream && url.isNotBlank()) {
                if (analyzerLoadedUrl != url || nativeResources.analyzerTapPlayer == null) {
                    syncAnalyzerTapMediaOnWorker(url, resumeOffset)
                }
                nativeResources.analyzerTapPlayer?.controls()?.play()
            }
        }
    }

    override fun pause() {
        if (disposedFlag.get()) return
        val wasPlaying = playingIntent
        val wasBuffering = bufferingFlag
        playingIntent = false
        bufferingFlag = false
        bufferingOverrideEpoch.incrementAndGet()
        lastConfirmedPlaybackTimeSec = -1.0
        if (wasBuffering) {
            bufferingListener?.invoke(false)
            bufferingStateChangedListener?.invoke(false)
        }
        if (wasPlaying) {
            emitPlayingStateIfChanged(false)
        }
        val gen = sessionGeneration.get()
        enqueueCommand(gen) {
            nativeResources.vlcjComponent?.mediaPlayer()?.controls()?.setPause(true)
            nativeResources.analyzerTapPlayer?.controls()?.setPause(true)
        }
    }

    override fun stop() {
        if (disposedFlag.get()) return
        val wasPlaying = playingIntent
        val wasBuffering = bufferingFlag
        playingIntent = false
        stoppedIntent = true
        vlcActuallyPlaying = false
        bufferingFlag = false
        bufferingOverrideEpoch.incrementAndGet()
        lastConfirmedPlaybackTimeSec = -1.0
        workerNetworkInterrupted = false
        workerNeedsReopenOnResume = false
        workerMediaStartOffsetSec = 0.0
        currentTimeSecState = 0.0
        lastDispatchedTimeSec = 0.0
        pendingSeekBarrierTargetSec = -1.0
        if (wasBuffering) {
            bufferingListener?.invoke(false)
            bufferingStateChangedListener?.invoke(false)
        }
        if (wasPlaying) {
            emitPlayingStateIfChanged(false)
        }
        timeUpdateListener?.invoke(0.0)
        val gen = sessionGeneration.get()
        enqueueCommand(gen) {
            workerArmedGeneration = 0L
            workerPlaybackStartedGeneration = 0L
            workerRequestedAudioTrackId = null
            workerPendingPauseOnPausable = false
            clearSeekBarrierOnWorker()
            nativeResources.vlcjComponent?.mediaPlayer()?.controls()?.stop()
            nativeResources.analyzerTapPlayer?.controls()?.stop()
            if (stoppedIntent && !playingIntent) {
                currentTimeSecState = 0.0
            }
        }
    }

    override fun seekTo(seconds: Double) {
        if (disposedFlag.get()) return
        val dur = getDurationSeconds()
        val maxSeek = if (dur > 2.0) (dur - 0.25).coerceAtLeast(0.0) else dur
        val clamped = if (dur > 0.0) seconds.coerceIn(0.0, maxSeek) else seconds.coerceAtLeast(0.0)
        stoppedIntent = false
        currentTimeSecState = clamped
        lastDispatchedTimeSec = clamped
        lastConfirmedPlaybackTimeSec = -1.0
        pendingSeekBarrierTargetSec = clamped
        timeUpdateListener?.invoke(clamped)
        val gen = sessionGeneration.get()
        val targetMs = (clamped * 1000.0).toLong()
        enqueueCommand(gen) {
            val player = nativeResources.vlcjComponent?.mediaPlayer()
            val vlcState = player?.status()?.state()
            val liveSeekable = !usesOffsetOrUnseekableStream && player != null && player.status().isSeekable
            seekableFlag = liveSeekable
            val canSeekInCurrentInput = player != null && (
                vlcState == State.OPENING ||
                    vlcState == State.BUFFERING ||
                    vlcState == State.PLAYING ||
                    vlcState == State.PAUSED
                )
            val shouldReopenTerminalOnSeek = player != null &&
                (vlcState == State.STOPPED || vlcState == State.ENDED || vlcState == State.ERROR) &&
                playingIntent &&
                !stoppedIntent &&
                !isSingleUseReadableStream &&
                currentSourceUrl.isNotBlank() &&
                !usesOffsetOrUnseekableStream
            if (canSeekInCurrentInput) {
                workerAwaitingSeekTargetMs = targetMs
                workerAwaitingSeekStartMark = TimeSource.Monotonic.markNow()
                player.controls().setTime(targetMs)
            } else if (shouldReopenTerminalOnSeek) {
                reopenUrlMediaOnWorker(
                    gen = gen,
                    url = currentSourceUrl,
                    resumeOffsetSec = clamped
                )
            } else {
                workerAwaitingSeekTargetMs = -1L
                workerAwaitingSeekStartMark = null
                if (vlcState == State.NOTHING_SPECIAL) {
                    pendingSeekBarrierTargetSec = -1.0
                    if (!usesOffsetOrUnseekableStream &&
                        currentSourceUrl.isNotBlank() &&
                        abs(clamped - workerMediaStartOffsetSec) > 0.5
                    ) {
                        workerNeedsReopenOnResume = true
                    }
                } else if (targetMs <= 0L) {
                    pendingSeekBarrierTargetSec = -1.0
                }
            }
            nativeResources.analyzerTapPlayer?.controls()?.setTime(targetMs)
        }
    }

    override fun getCurrentTimeSeconds(): Double {
        val barrierTarget = pendingSeekBarrierTargetSec
        return if (barrierTarget >= 0.0) barrierTarget else currentTimeSecState
    }

    override fun getDurationSeconds(): Double =
        durationSecOverride ?: durationSecState

    override fun isPlaying(): Boolean = !disposedFlag.get() && playingIntent

    override fun isBuffering(): Boolean = !disposedFlag.get() && bufferingFlag

    override fun setPlaybackSpeed(speed: Float) {
        speedVal = speed.coerceIn(0.1f, 8.0f)
        val gen = sessionGeneration.get()
        val rate = speedVal
        enqueueCommand(gen) {
            nativeResources.vlcjComponent?.mediaPlayer()?.controls()?.setRate(rate)
            nativeResources.analyzerTapPlayer?.controls()?.setRate(rate)
        }
    }

    override fun getPlaybackSpeed(): Float = speedVal

    override fun setVolume(volume: Float) {
        volumeVal = volume.coerceIn(0f, 2f)
        val gen = sessionGeneration.get()
        val pct = (volumeVal * 100f).toInt()
        enqueueCommand(gen) {
            nativeResources.vlcjComponent?.mediaPlayer()?.audio()?.setVolume(pct)
        }
    }

    override fun getVolume(): Float = volumeVal

    override fun setMuted(muted: Boolean) {
        mutedFlag = muted
        val gen = sessionGeneration.get()
        enqueueCommand(gen) {
            nativeResources.vlcjComponent?.mediaPlayer()?.audio()?.isMute = muted
        }
    }

    override fun isMuted(): Boolean = mutedFlag

    override fun setResizeMode(mode: VideoResizeMode) {
        resizeModeVal = mode
        swingVideoSurfaceComponent.repaint()
    }

    override fun getResizeMode(): VideoResizeMode = resizeModeVal

    override fun getAudioTracks(): List<MediaTrackInfo> = cachedAudioTracks

    override fun selectAudioTrack(trackId: String): Boolean {
        desiredAudioTrackId = trackId
        val gen = sessionGeneration.get()
        enqueueCommand(gen) {
            workerRequestedAudioTrackId = null
            val player = nativeResources.vlcjComponent?.mediaPlayer() ?: return@enqueueCommand
            refreshTracksOnWorker(player)
            dispatchLogic(gen) { tracksChangedListener?.invoke() }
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
        val gen = sessionGeneration.get()
        enqueueCommand(gen) {
            val player = nativeResources.vlcjComponent?.mediaPlayer() ?: return@enqueueCommand
            player.media().addSlave(MediaSlaveType.SUBTITLE, vttOrSrtUrl, internalSubtitlesEnabledState)
            refreshTracksOnWorker(player)
            dispatchLogic(gen) { tracksChangedListener?.invoke() }
        }
    }

    override fun selectSubtitleTrack(trackId: String?): Boolean {
        subtitleDisabledByUser = trackId == null
        pendingSubtitleTrackId = trackId
        val gen = sessionGeneration.get()
        enqueueCommand(gen) {
            val player = nativeResources.vlcjComponent?.mediaPlayer() ?: return@enqueueCommand
            val curSub = player.subpictures().track()
            if (trackId == null) {
                pendingSubtitleTrackId = null
                if (curSub != -1) {
                    player.subpictures().setTrack(-1)
                }
            } else {
                val descriptions = player.subpictures().trackDescriptions()?.filter { it.id() != -1 }.orEmpty()
                val resolved = resolveVlcjTrackId(descriptions.map { it.id() }, trackId)
                if (resolved != null) {
                    pendingSubtitleTrackId = null
                    if (resolved != curSub) {
                        player.subpictures().setTrack(resolved)
                    }
                }
            }
            refreshTracksOnWorker(player)
            dispatchLogic(gen) { tracksChangedListener?.invoke() }
        }
        return true
    }

    override fun setInternalSubtitlesEnabled(enabled: Boolean) {
        internalSubtitlesEnabledState = enabled
        if (!enabled) {
            val gen = sessionGeneration.get()
            enqueueCommand(gen) {
                nativeResources.vlcjComponent?.mediaPlayer()?.let { player ->
                    if (player.subpictures().track() != -1) {
                        player.subpictures().setTrack(-1)
                    }
                    refreshTracksOnWorker(player)
                }
            }
        }
    }

    override fun isInternalSubtitlesEnabled(): Boolean = internalSubtitlesEnabledState

    override fun attachAudioAnalyzer(analyzer: AudioAnalyzer?) {
        attachedAnalyzer = analyzer
        if (disposedFlag.get()) return
        val gen = sessionGeneration.get()
        val url = currentSourceUrl
        val isStream = isSingleUseReadableStream
        val offset = currentTimeSecState.coerceAtLeast(0.0)
        val shouldPlay = isPlaying()
        enqueueCommand(gen) {
            if (analyzer != null && !isStream && url.isNotBlank()) {
                syncAnalyzerTapMediaOnWorker(url, offset)
                if (shouldPlay) {
                    nativeResources.analyzerTapPlayer?.controls()?.play()
                }
            } else if (analyzer == null) {
                nativeResources.analyzerTapPlayer?.controls()?.stop()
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

    override fun setOnTimeUpdate(listener: ((Double) -> Unit)?) { timeUpdateListener = listener }
    override fun setOnDurationChanged(listener: ((Double) -> Unit)?) { durationChangedListener = listener }
    override fun setOnEnded(listener: (() -> Unit)?) { endedListener = listener }
    override fun setOnBufferingChanged(listener: ((Boolean) -> Unit)?) { bufferingListener = listener }
    override fun setOnError(listener: ((String) -> Unit)?) { errorListener = listener }

    override fun setOnPlayingStateChanged(listener: ((Boolean) -> Unit)?) { playingStateChangedListener = listener }
    override fun setOnBufferingStateChanged(listener: ((Boolean) -> Unit)?) { bufferingStateChangedListener = listener }
    override fun setOnBufferedRangesChanged(listener: ((List<Pair<Double, Double>>) -> Unit)?) { bufferedRangesChangedListener = listener }
    override fun setOnTracksChanged(listener: (() -> Unit)?) { tracksChangedListener = listener }
    override fun getBufferedRanges(): List<Pair<Double, Double>> = bufferedRangesState

    override fun setAntialiasing(antialiasing: Boolean) {
        antialiasingEnabled = antialiasing
        nativeWidget.putClientProperty("antialiasing", antialiasing)
        nativeWidget.repaint()
    }

    override fun isAntialiasing(): Boolean = antialiasingEnabled

    override fun setKeepScreenOn(keepScreenOn: Boolean) {
        keepScreenOnState = keepScreenOn
        nativeWidget.putClientProperty("keepScreenOn", keepScreenOn)
    }

    override fun isKeepScreenOn(): Boolean = keepScreenOnState

    override fun setOnMediaReady(listener: (() -> Unit)?) {
        onMediaReadyListener = listener
        if (mediaReadyFlag) {
            listener?.invoke()
        }
    }

    override fun isMediaReady(): Boolean =
        mediaReadyFlag || frameVersionCounter.get() > 0L

    override fun getPresentedFrameCount(): Long = presentedFrameCounter.get()

    override fun setOnBeforeFramePresent(listener: ((frameIndex: Long, timestampMs: Double) -> Unit)?) {
        onBeforeFramePresentListener = listener
    }

    override fun setLoop(loop: Boolean) {
        loopEnabled = loop
    }

    override fun isLoop(): Boolean = loopEnabled

    override fun enableOffscreenFrameCapture(enabled: Boolean) {
        offscreenFrameCaptureEnabled = enabled
    }

    override fun copyLatestVideoFrame(): ImageBuffer? {
        if (frameVersionCounter.get() <= 0L) return null
        synchronized(frameBufferLock) {
            if (offscreenFrameCaptureEnabled) {
                val slot = offscreenRgbaRing.latestPresentedSlot()
                return ImageBuffer(
                    width = slot.width,
                    height = slot.height,
                    pixelFormat = slot.pixelFormat,
                    colorSpace = slot.colorSpace,
                    bytes = slot.bytes.copyOf()
                )
            }
            val img = displayBuffers[frontBufferIdx.get()] ?: return null
            val data = (img.raster.dataBuffer as? DataBufferInt)?.data ?: return null
            val w = img.width
            val h = img.height
            val rgba = ByteArray(w * h * 4)
            val pxLimit = minOf(w * h, data.size)
            for (p in 0 until pxLimit) {
                val rgb = data[p]
                val base = p shl 2
                rgba[base] = ((rgb ushr 16) and 0xFF).toByte()
                rgba[base + 1] = ((rgb ushr 8) and 0xFF).toByte()
                rgba[base + 2] = (rgb and 0xFF).toByte()
                rgba[base + 3] = 0xFF.toByte()
            }
            return ImageBuffer(
                width = w,
                height = h,
                pixelFormat = PixelFormat.RGBA_8888,
                colorSpace = ImageColorSpace.SRGB,
                bytes = rgba
            )
        }
    }

    override val videoFrameVersion: Long
        get() = frameVersionCounter.get()

    override fun getNaturalVideoWidth(): Int = naturalVideoWidthCached

    override fun getNaturalVideoHeight(): Int = naturalVideoHeightCached

    override fun stepHeadlessPlaybackIfNeeded(deltaSeconds: Double) = Unit

    private fun isRemoteUrl(url: String): Boolean = VlcPlatformCapabilities.isRemoteUrl(url)

    override fun dispose() {
        if (!disposedFlag.compareAndSet(false, true)) return
        resourceResolveGeneration.incrementAndGet()
        sessionGeneration.incrementAndGet()
        SwingMediaExtensionProvider.unregisterVideoPlayer(this)
        playingIntent = false
        vlcActuallyPlaying = false
        bufferingFlag = false
        bufferingOverrideEpoch.incrementAndGet()
        lastConfirmedPlaybackTimeSec = -1.0
        workerNetworkInterrupted = false
        workerNeedsReopenOnResume = false
        networkListenerUnsubscribe?.invoke()
        networkListenerUnsubscribe = null

        lastEmittedPlayingState.set(0)
        onMediaReadyListener = null
        onBeforeFramePresentListener = null
        timeUpdateListener = null
        durationChangedListener = null
        endedListener = null
        bufferingListener = null
        errorListener = null
        playingStateChangedListener = null
        bufferingStateChangedListener = null
        bufferedRangesChangedListener = null
        tracksChangedListener = null
        attachedAnalyzer = null

        val cleanupFuture = commandExecutor.submit {
            workerArmedGeneration = 0L
            cleanable.clean()
        }
        commandExecutor.shutdown()
        if (!javax.swing.SwingUtilities.isEventDispatchThread()) {
            try {
                cleanupFuture.get(3, TimeUnit.SECONDS)
            } catch (caughtEx22: Throwable) {
                if (caughtEx22 is CancellationException) throw caughtEx22
                if (caughtEx22 is Error) throw caughtEx22
                catchLogger.debug("Recovered exception: ${caughtEx22.message ?: caughtEx22}")
            }
        } else {
            discardPendingCallbackMedia()
            nativeResources.activeCallbackMedia?.let { cb ->
                cb.signalAbort()
                cb.closeStream()
            }
        }
        super.dispose()
    }

    companion object {
        private val cleaner: Cleaner = Cleaner.create()
        private const val SEEK_BARRIER_TIMEOUT_MS = 4_000L
    }
}
