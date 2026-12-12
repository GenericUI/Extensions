package com.nexustools.genericui.swing

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.MediaCapabilitiesReport
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.component.media.MediaTrackInfo
import com.nexustools.genericui.component.media.SubtitleTrackInfo
import com.nexustools.genericui.enums.media.AudioCodec
import com.nexustools.genericui.enums.media.CodecSupportLevel
import com.nexustools.genericui.enums.media.MediaContainer
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.enums.media.VideoCodec
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.MediaHeadlessBufferPlayer
import com.nexustools.genericui.ext.media.swing.SwingMediaExtensionProvider
import com.nexustools.genericui.ext.media.system.SystemMediaFrameRingBuffer
import com.nexustools.genericui.ext.media.vlc.VlcConfiguration
import com.nexustools.genericui.ext.media.vlc.VlcPlatformCapabilities
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.nativeimpl.media.VideoPlayerNativeImpl
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceResolver
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.io.KNodeReadable
import com.sun.jna.Pointer
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.media.MediaSlaveType
import uk.co.caprica.vlcj.player.base.DeinterlaceMode
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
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
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.swing.JComponent
import javax.swing.JPanel

/**
 * Java Swing [VideoPlayerNativeImpl] backed by `libvlcj` ([CallbackMediaPlayerComponent] / [MediaPlayerFactory]).
 */
class SwingVideoPlayerImpl : SwingBaseNativeImpl(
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
        @Volatile var activeCallbackMedia: KNodeReadableVlcCallbackMedia? = null
        private val released = AtomicBoolean(false)

        override fun run() {
            if (!released.compareAndSet(false, true)) return
            val tap = analyzerTapPlayer
            analyzerTapPlayer = null
            analyzerAudioCallback = null
            try { tap?.controls()?.stop() } catch (_: Throwable) {}
            try { tap?.release() } catch (_: Throwable) {}
            val comp = vlcjComponent
            val mp = try { comp?.mediaPlayer() } catch (_: Throwable) { null }
            eventListener?.let { listener ->
                try { mp?.events()?.removeMediaPlayerEventListener(listener) } catch (_: Throwable) {}
            }
            eventListener = null
            val cbMedia = activeCallbackMedia
            cbMedia?.signalAbort()
            try { mp?.controls()?.stop() } catch (_: Throwable) {}
            activeCallbackMedia = null
            cbMedia?.closeStream()
            vlcjComponent = null
            try { comp?.release() } catch (_: Throwable) {}
            bufferFormatCallback = null
            renderCallback = null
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
    @Volatile
    private var vlcjInitialized: Boolean = false

    override val nativeWidget: JPanel get() = super.nativeWidget as JPanel

    private var antialiasingEnabled: Boolean = true
    private var keepScreenOnState: Boolean = true
    @Volatile
    private var nativePlayerDisposed: Boolean = false
    override val isDisposed: Boolean
        get() = nativePlayerDisposed
    private var mediaReadyFlag: Boolean = false
    private var onMediaReadyListener: (() -> Unit)? = null
    private var onBeforeFramePresentListener: ((Long, Double) -> Unit)? = null
    private var lastAppliedAudioOutputModule: String = ""
    private var lastAppliedAudioDeviceId: String = ""

    private val frameRingLock = Any()
    private var offscreenFrameCaptureEnabled: Boolean = false
    private var offscreenRgbaRing = SystemMediaFrameRingBuffer(width = 16, height = 16, capacity = 3)
    private val frameVersionCounter = AtomicLong(0L)
    private val presentedFrameCounter = AtomicLong(0L)
    @Volatile
    private var naturalVideoWidthCached: Int = 0
    @Volatile
    private var naturalVideoHeightCached: Int = 0
    @Volatile
    private var swingDisplayImage: BufferedImage? = null
    private var stagingIntPixels: IntArray = IntArray(0)
    private var loopEnabled: Boolean = false
    private var preloadModeState: MediaPreloadMode = MediaPreloadMode.AUTO
    private var adaptivePreloadBufferingEnabledState: Boolean = true
    private var internalSubtitlesEnabledState: Boolean = true
    private var currentSourceUrl: String = ""
    private var isSingleUseReadableStream: Boolean = false
    private var sourceGeneration: Long = 0L
    private var attachedAnalyzer: AudioAnalyzer? = null
    private var analyzerLoadedUrl: String? = null
    private var headlessFallbackPlayer: MediaHeadlessBufferPlayer? = null
    private var useHeadlessFallbackForCurrentSource: Boolean = false

    private val swingVideoSurfaceComponent: JComponent = object : JComponent() {
        override fun paintComponent(g: Graphics) {
            super.paintComponent(g)
            val self = selfRef.get() ?: return
            val img = self.swingDisplayImage ?: return
            val g2d = g as? Graphics2D ?: return
            val w = width
            val h = height
            if (w <= 0 || h <= 0) return
            g2d.color = Color.BLACK
            g2d.fillRect(0, 0, w, h)
            val iw = img.width.coerceAtLeast(1)
            val ih = img.height.coerceAtLeast(1)
            when (self.resizeModeVal) {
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
            val w = sourceWidth.coerceAtLeast(1)
            val h = sourceHeight.coerceAtLeast(1)
            val self = selfRef.get()
            if (self != null) {
                synchronized(self.frameRingLock) {
                    self.naturalVideoWidthCached = w
                    self.naturalVideoHeightCached = h
                    val latest = self.offscreenRgbaRing.latestPresentedSlot()
                    if (latest.width != w || latest.height != h) {
                        self.offscreenRgbaRing = SystemMediaFrameRingBuffer(width = w, height = h, capacity = 3)
                    }
                    if (self.stagingIntPixels.size != w * h) {
                        self.stagingIntPixels = IntArray(w * h)
                    }
                    val currentImg = self.swingDisplayImage
                    if (currentImg == null || currentImg.width != w || currentImg.height != h) {
                        self.swingDisplayImage = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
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
            val self = selfRef.get() ?: return
            val buf = nativeBuffers?.firstOrNull() ?: return
            val w = (bufferFormat?.width ?: displayWidth).coerceAtLeast(1)
            val h = (bufferFormat?.height ?: displayHeight).coerceAtLeast(1)
            val pixelCount = w * h
            val requiredBytes = pixelCount * 4
            val dup = buf.duplicate()
            dup.rewind()
            val copyLen = minOf(requiredBytes, dup.remaining())
            if (copyLen < 4) return
            val raw = ByteArray(copyLen)
            dup.get(raw)

            val frameIdx = self.presentedFrameCounter.incrementAndGet()
            synchronized(self.frameRingLock) {
                if (self.stagingIntPixels.size != pixelCount) {
                    self.stagingIntPixels = IntArray(pixelCount)
                }
                val latest = self.offscreenRgbaRing.latestPresentedSlot()
                if (latest.width != w || latest.height != h) {
                    self.offscreenRgbaRing = SystemMediaFrameRingBuffer(width = w, height = h, capacity = 3)
                }
                val dstSlot = self.offscreenRgbaRing.acquireWriteSlot()
                val dstBytes = dstSlot.bytes
                val pxLimit = minOf(pixelCount, minOf(raw.size / 4, dstBytes.size / 4))
                for (p in 0 until pxLimit) {
                    val base = p shl 2
                    val b = raw[base].toInt() and 0xFF
                    val g = raw[base + 1].toInt() and 0xFF
                    val r = raw[base + 2].toInt() and 0xFF
                    dstBytes[base] = r.toByte()
                    dstBytes[base + 1] = g.toByte()
                    dstBytes[base + 2] = b.toByte()
                    dstBytes[base + 3] = 0xFF.toByte()
                    self.stagingIntPixels[p] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
                self.swingDisplayImage?.let { img ->
                    val dataBuffer = img.raster.dataBuffer as? DataBufferInt
                    if (dataBuffer != null && dataBuffer.data.size >= pxLimit) {
                        System.arraycopy(self.stagingIntPixels, 0, dataBuffer.data, 0, pxLimit)
                    }
                }
            }
            self.frameVersionCounter.incrementAndGet()
            val tsMs = (self.currentSecFallback * 1000.0).coerceAtLeast(0.0)
            self.onBeforeFramePresentListener?.invoke(frameIdx, tsMs)
            if (!self.offscreenFrameCaptureEnabled) {
                self.swingVideoSurfaceComponent.repaint()
            }
        }

        override fun unlock(mediaPlayer: MediaPlayer?) {}
    }

    private val vlcjFactory: MediaPlayerFactory?
        get() = nativeResources.vlcjFactory

    private val vlcjComponent: CallbackMediaPlayerComponent?
        get() = nativeResources.vlcjComponent

    private val vlcjPlayer: MediaPlayer?
        get() = nativeResources.vlcjComponent?.mediaPlayer()

    private var currentSecFallback: Double = 0.0
    private var durationSecOverride: Double? = null
    private var playingFallback: Boolean = false
    private var speedVal: Float = 1.0f
    private var volumeVal: Float = 1.0f
    private var mutedFlag: Boolean = false
    private var resizeModeVal: VideoResizeMode = VideoResizeMode.FIT
    private var bufferedRangesState: List<Pair<Double, Double>> = emptyList()
    private val subtitles = mutableListOf<SubtitleTrackInfo>()

    private var timeUpdateListener: ((Double) -> Unit)? = null
    private var durationChangedListener: ((Double) -> Unit)? = null
    private var endedListener: (() -> Unit)? = null
    private var bufferingListener: ((Boolean) -> Unit)? = null
    private var errorListener: ((String) -> Unit)? = null
    private var playingStateChangedListener: ((Boolean) -> Unit)? = null
    private var bufferingStateChangedListener: ((Boolean) -> Unit)? = null
    private var bufferedRangesChangedListener: ((List<Pair<Double, Double>>) -> Unit)? = null
    private var tracksChangedListener: (() -> Unit)? = null

    private val mediaPlayerEventListener: MediaPlayerEventAdapter = object : MediaPlayerEventAdapter() {
        override fun playing(mediaPlayer: MediaPlayer) { handleVlcjPlaying() }
        override fun paused(mediaPlayer: MediaPlayer) { handleVlcjPaused() }
        override fun stopped(mediaPlayer: MediaPlayer) { handleVlcjStopped() }
        override fun timeChanged(mediaPlayer: MediaPlayer, newTime: Long) { handleVlcjTimeChanged(newTime) }
        override fun lengthChanged(mediaPlayer: MediaPlayer, newLength: Long) { handleVlcjLengthChanged(newLength) }
        override fun finished(mediaPlayer: MediaPlayer) { handleVlcjFinished() }
        override fun buffering(mediaPlayer: MediaPlayer, newCache: Float) { handleVlcjBuffering(newCache) }
        override fun error(mediaPlayer: MediaPlayer) { handleVlcjError() }
    }

    internal fun handleVlcjPlaying() {
        playingFallback = true
        if (!mediaReadyFlag) {
            mediaReadyFlag = true
            onMediaReadyListener?.invoke()
        }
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

    internal fun handleVlcjTimeChanged(newTime: Long) {
        val sec = newTime / 1000.0
        currentSecFallback = sec
        timeUpdateListener?.invoke(sec)
        updateBufferedHorizon(sec)
    }

    internal fun handleVlcjLengthChanged(newLength: Long) {
        if (newLength > 0L && !mediaReadyFlag) {
            mediaReadyFlag = true
            onMediaReadyListener?.invoke()
        }
        if (durationSecOverride == null && newLength > 0L) {
            durationChangedListener?.invoke(newLength / 1000.0)
        }
    }

    internal fun handleVlcjFinished() {
        if (loopEnabled && !isSingleUseReadableStream && currentSourceUrl.isNotBlank() && !nativePlayerDisposed) {
            val weak = selfRef
            val url = currentSourceUrl
            CompletableFuture.runAsync {
                val current = weak.get() ?: return@runAsync
                if (!current.nativePlayerDisposed && current.loopEnabled) {
                    current.vlcjPlayer?.controls()?.setTime(0L)
                    current.vlcjPlayer?.media()?.play(url)
                }
            }
            return
        }
        playingFallback = false
        playingStateChangedListener?.invoke(false)
        endedListener?.invoke()
    }

    internal fun handleVlcjBuffering(newCache: Float) {
        val isBuf = newCache < 100f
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
        playingFallback = false
        playingStateChangedListener?.invoke(false)
        errorListener?.invoke("vlcj playback error")
    }

    internal fun simulateBufferAndRenderFrameForTests(width: Int, height: Int, bgraBytes: ByteArray) {
        val fmt = bufferFormatCallback.getBufferFormat(width, height)
        val buf = ByteBuffer.wrap(bgraBytes)
        renderCallback.display(vlcjPlayer, arrayOf(buf), fmt, width, height)
    }

    internal fun paintVideoSurfaceForTests(g: Graphics, width: Int, height: Int) {
        swingVideoSurfaceComponent.setSize(width, height)
        swingVideoSurfaceComponent.paint(g)
    }

    internal fun handleAnalyzerPcmBytesForTests(bytes: ByteArray, sampleCount: Int) {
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

    init {
        nativeWidget.putClientProperty("antialiasing", true)
        nativeWidget.putClientProperty("keepScreenOn", true)
        SwingMediaExtensionProvider.registerVideoPlayer(this)
    }

    private fun ensureVlcjInitialized() {
        if (nativePlayerDisposed || vlcjInitialized) return
        vlcjInitialized = true
        val activeConfig = MediaExtension.vlcConfiguration
        val factory = SwingMediaExtensionProvider.createMediaPlayerFactorySafely(
            VlcPlatformCapabilities.mergeLibVlcArgs(
                baseArgs = listOf(
                    "--video-title=vlcj video output",
                    "--no-snapshot-preview",
                    "--quiet",
                    "--intf=dummy"
                ),
                config = activeConfig,
                includeVideoOptions = true,
                allowWindowVoutFlag = false
            )
        )
        nativeResources.vlcjFactory = factory
        nativeResources.bufferFormatCallback = bufferFormatCallback
        nativeResources.renderCallback = renderCallback
        val comp = factory?.let { f ->
            try {
                MediaPlayerSpecs.callbackMediaPlayerSpec()
                    .withFactory(f)
                    .withBufferFormatCallback(bufferFormatCallback)
                    .withRenderCallback(renderCallback)
                    .withVideoSurfaceComponent(swingVideoSurfaceComponent)
                    .callbackMediaPlayer()
            } catch (_: Throwable) {
                null
            }
        }
        nativeResources.vlcjComponent = comp
        if (comp != null) {
            nativeWidget.add(comp, BorderLayout.CENTER)
            applyVlcConfiguration(activeConfig)
            nativeResources.eventListener = mediaPlayerEventListener
            comp.mediaPlayer().events().addMediaPlayerEventListener(mediaPlayerEventListener)
        }
    }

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
        val deinterlace = config.deinterlaceMode.vlcMode?.let { mode ->
            try { DeinterlaceMode.deinterlaceMode(mode) } catch (_: Throwable) { null }
        }
        try { player.video().setDeinterlace(deinterlace) } catch (_: Throwable) {}
    }

    private fun ensureHeadlessFallbackPlayer(): MediaHeadlessBufferPlayer {
        headlessFallbackPlayer?.let { return it }
        val fallback = MediaHeadlessBufferPlayer().apply {
            setVolume(volumeVal)
            setMuted(mutedFlag)
            setPlaybackSpeed(speedVal)
            setResizeMode(resizeModeVal)
            setLoop(loopEnabled)
            setAntialiasing(antialiasingEnabled)
            setKeepScreenOn(keepScreenOnState)
            enableOffscreenFrameCapture(offscreenFrameCaptureEnabled)
            attachAudioAnalyzer(attachedAnalyzer)
            setOnTimeUpdate { timeUpdateListener?.invoke(it) }
            setOnDurationChanged { durationChangedListener?.invoke(it) }
            setOnEnded {
                playingFallback = false
                playingStateChangedListener?.invoke(false)
                endedListener?.invoke()
            }
            setOnBufferingChanged { bufferingListener?.invoke(it) }
            setOnError { errorListener?.invoke(it) }
            setOnPlayingStateChanged { playing ->
                playingFallback = playing
                playingStateChangedListener?.invoke(playing)
            }
            setOnBufferingStateChanged { bufferingStateChangedListener?.invoke(it) }
            setOnBufferedRangesChanged { bufferedRangesChangedListener?.invoke(it) }
            setOnTracksChanged { tracksChangedListener?.invoke() }
            setOnMediaReady {
                mediaReadyFlag = true
                onMediaReadyListener?.invoke()
            }
            setOnBeforeFramePresent { idx, ts ->
                onBeforeFramePresentListener?.invoke(idx, ts)
            }
        }
        headlessFallbackPlayer = fallback
        return fallback
    }

    private fun ensureAnalyzerTapPlayer(): MediaPlayer? {
        if (attachedAnalyzer == null || isSingleUseReadableStream || useHeadlessFallbackForCurrentSource || nativePlayerDisposed) return null
        nativeResources.analyzerTapPlayer?.let { return it }
        val factory = vlcjFactory ?: return null
        val mp = try { factory.mediaPlayers().newMediaPlayer() } catch (_: Throwable) { null } ?: return null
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
        nativeResources.analyzerTapPlayer = mp
        return mp
    }

    private fun syncAnalyzerTapMedia(url: String, seekOffsetSeconds: Double) {
        if (attachedAnalyzer == null || isSingleUseReadableStream || url.isBlank() || useHeadlessFallbackForCurrentSource) return
        val tapPlayer = ensureAnalyzerTapPlayer() ?: return
        val options = if (seekOffsetSeconds > 0.0) {
            arrayOf(":no-video", ":start-time=$seekOffsetSeconds")
        } else {
            arrayOf(":no-video")
        }
        try { tapPlayer.media().prepare(url, *options) } catch (_: Throwable) {}
        analyzerLoadedUrl = url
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
        val effectiveDur = effectiveOptions.durationOverrideSeconds
        val previousUrl = currentSourceUrl
        playingFallback = false
        mediaReadyFlag = false
        currentSourceUrl = effectiveUrl
        if (url.isBlank()) {
            naturalVideoWidthCached = 0
            naturalVideoHeightCached = 0
            frameVersionCounter.set(0L)
            synchronized(frameRingLock) {
                swingDisplayImage = null
            }
        } else if (previousUrl.isBlank()) {
            naturalVideoWidthCached = 0
            naturalVideoHeightCached = 0
        }
        nativeWidget.putClientProperty("videoUri", url)
        currentSecFallback = effectiveSeek
        durationSecOverride = effectiveDur
        val isSyntheticOrData = effectiveUrl.isNotBlank() && (
            effectiveUrl.startsWith("data:", ignoreCase = true) ||
                effectiveUrl.startsWith("synth:", ignoreCase = true)
            )
        if (!isSyntheticOrData && effectiveUrl.isNotBlank()) {
            ensureVlcjInitialized()
        }
        useHeadlessFallbackForCurrentSource = effectiveUrl.isNotBlank() && (isSyntheticOrData || vlcjPlayer == null)

        if (useHeadlessFallbackForCurrentSource) {
            try { vlcjPlayer?.controls()?.stop() } catch (_: Throwable) {}
            try { nativeResources.analyzerTapPlayer?.controls()?.stop() } catch (_: Throwable) {}
            ensureHeadlessFallbackPlayer().setSource(effectiveUrl, effectiveOptions)
            updateBufferedHorizon(currentSecFallback)
            return
        }

        headlessFallbackPlayer?.pause()
        val config = MediaExtension.vlcConfiguration
        val vlcSeek = if (effectiveOptions.timelineOriginIsSeekOffset) 0.0 else effectiveSeek
        val vlcOptions = VlcPlatformCapabilities.buildMediaOptions(
            config = config,
            seekOffsetSeconds = vlcSeek,
            includeVideoOptions = true,
            allowWindowVoutOption = false
        ).toTypedArray()
        applyVlcConfiguration(config)
        if (effectiveUrl.isNotBlank()) {
            vlcjPlayer?.media()?.prepare(effectiveUrl, *vlcOptions)
            if (attachedAnalyzer != null) {
                syncAnalyzerTapMedia(effectiveUrl, vlcSeek)
            }
        }
        if ((vlcjPlayer == null || effectiveDur != null || resolved.resolvedUrl == null) && url.isNotBlank()) {
            mediaReadyFlag = true
            onMediaReadyListener?.invoke()
        }

        if (effectiveDur != null) {
            durationChangedListener?.invoke(effectiveDur)
        }
        updateBufferedHorizon(currentSecFallback)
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
        sourceGeneration += 1L
        isSingleUseReadableStream = true
        playingFallback = false
        mediaReadyFlag = false
        releasePinnedCallbackMediaAfterStop()
        try { nativeResources.analyzerTapPlayer?.controls()?.stop() } catch (_: Throwable) {}

        val effectiveSeek = options.seekOffsetSeconds.coerceAtLeast(0.0)
        val effectiveDur = options.durationOverrideSeconds
        currentSourceUrl = ""
        currentSecFallback = effectiveSeek
        durationSecOverride = effectiveDur
        naturalVideoWidthCached = 0
        naturalVideoHeightCached = 0
        frameVersionCounter.set(0L)
        synchronized(frameRingLock) {
            swingDisplayImage = null
        }
        nativeWidget.putClientProperty("videoUri", "genericui-stream://knode")

        ensureVlcjInitialized()
        useHeadlessFallbackForCurrentSource = (vlcjPlayer == null)
        if (useHeadlessFallbackForCurrentSource) {
            try { vlcjPlayer?.controls()?.stop() } catch (_: Throwable) {}
            ensureHeadlessFallbackPlayer().setSourceReadable(readable, mimeType, contentLength, options)
            updateBufferedHorizon(currentSecFallback)
            return
        }

        headlessFallbackPlayer?.pause()
        val config = MediaExtension.vlcConfiguration
        val vlcSeek = if (options.timelineOriginIsSeekOffset) 0.0 else effectiveSeek
        val vlcOptions = VlcPlatformCapabilities.buildMediaOptions(
            config = config,
            seekOffsetSeconds = vlcSeek,
            includeVideoOptions = true,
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
            errorListener?.invoke("vlcj failed to prepare KNodeReadable stream")
            return
        }
        if (effectiveDur != null) {
            durationChangedListener?.invoke(effectiveDur)
        }
        mediaReadyFlag = true
        onMediaReadyListener?.invoke()
        updateBufferedHorizon(currentSecFallback)
    }

    override fun updateDurationOverride(durationSeconds: Double) {
        if (durationSeconds.isFinite() && durationSeconds > 0.0 && durationSecOverride != durationSeconds) {
            durationSecOverride = durationSeconds
            headlessFallbackPlayer?.updateDurationOverride(durationSeconds)
            durationChangedListener?.invoke(durationSeconds)
            updateBufferedHorizon(getCurrentTimeSeconds())
        }
    }

    override fun play() {
        playingFallback = true
        if (useHeadlessFallbackForCurrentSource) {
            ensureHeadlessFallbackPlayer().play()
            return
        }
        vlcjPlayer?.controls()?.play()
        if (attachedAnalyzer != null && !isSingleUseReadableStream && currentSourceUrl.isNotBlank()) {
            if (analyzerLoadedUrl != currentSourceUrl || nativeResources.analyzerTapPlayer == null) {
                syncAnalyzerTapMedia(currentSourceUrl, currentSecFallback)
            }
            try { nativeResources.analyzerTapPlayer?.controls()?.play() } catch (_: Throwable) {}
        }
        playingStateChangedListener?.invoke(true)
    }

    override fun pause() {
        playingFallback = false
        if (useHeadlessFallbackForCurrentSource) {
            headlessFallbackPlayer?.pause()
            return
        }
        vlcjPlayer?.controls()?.setPause(true)
        try { nativeResources.analyzerTapPlayer?.controls()?.setPause(true) } catch (_: Throwable) {}
        playingStateChangedListener?.invoke(false)
    }

    override fun stop() {
        playingFallback = false
        currentSecFallback = 0.0
        if (useHeadlessFallbackForCurrentSource) {
            headlessFallbackPlayer?.stop()
            return
        }
        vlcjPlayer?.controls()?.stop()
        try { nativeResources.analyzerTapPlayer?.controls()?.stop() } catch (_: Throwable) {}
        playingStateChangedListener?.invoke(false)
        timeUpdateListener?.invoke(0.0)
    }

    override fun seekTo(seconds: Double) {
        if (useHeadlessFallbackForCurrentSource) {
            ensureHeadlessFallbackPlayer().seekTo(seconds)
            return
        }
        val clamped = seconds.coerceAtLeast(0.0)
        currentSecFallback = clamped
        val targetMs = (clamped * 1000.0).toLong()
        vlcjPlayer?.controls()?.setTime(targetMs)
        try { nativeResources.analyzerTapPlayer?.controls()?.setTime(targetMs) } catch (_: Throwable) {}
        timeUpdateListener?.invoke(clamped)
        updateBufferedHorizon(clamped)
    }

    override fun getCurrentTimeSeconds(): Double {
        if (useHeadlessFallbackForCurrentSource) {
            return headlessFallbackPlayer?.getCurrentTimeSeconds() ?: currentSecFallback
        }
        val t = vlcjPlayer?.status()?.time() ?: -1L
        return if (t >= 0L) t / 1000.0 else currentSecFallback
    }

    override fun getDurationSeconds(): Double {
        durationSecOverride?.let { return it }
        if (useHeadlessFallbackForCurrentSource) {
            return headlessFallbackPlayer?.getDurationSeconds() ?: 0.0
        }
        val len = vlcjPlayer?.status()?.length() ?: -1L
        return if (len > 0L) len / 1000.0 else 0.0
    }

    override fun isPlaying(): Boolean =
        if (useHeadlessFallbackForCurrentSource) {
            headlessFallbackPlayer?.isPlaying() ?: playingFallback
        } else {
            !nativePlayerDisposed && (playingFallback || vlcjPlayer?.status()?.isPlaying == true)
        }

    override fun setPlaybackSpeed(speed: Float) {
        speedVal = speed.coerceIn(0.1f, 8.0f)
        if (useHeadlessFallbackForCurrentSource) {
            headlessFallbackPlayer?.setPlaybackSpeed(speedVal)
            return
        }
        vlcjPlayer?.controls()?.setRate(speedVal)
        try {
            nativeResources.analyzerTapPlayer?.controls()?.setRate(speedVal)
        } catch (_: Throwable) {
        }
    }

    override fun getPlaybackSpeed(): Float =
        if (useHeadlessFallbackForCurrentSource) {
            headlessFallbackPlayer?.getPlaybackSpeed() ?: speedVal
        } else {
            vlcjPlayer?.status()?.rate() ?: speedVal
        }

    override fun setVolume(volume: Float) {
        volumeVal = volume.coerceIn(0f, 2f)
        if (useHeadlessFallbackForCurrentSource) {
            headlessFallbackPlayer?.setVolume(volumeVal)
            return
        }
        vlcjPlayer?.audio()?.setVolume((volumeVal * 100f).toInt())
    }

    override fun getVolume(): Float = volumeVal

    override fun setMuted(muted: Boolean) {
        mutedFlag = muted
        if (useHeadlessFallbackForCurrentSource) {
            headlessFallbackPlayer?.setMuted(muted)
            return
        }
        vlcjPlayer?.audio()?.isMute = muted
    }

    override fun isMuted(): Boolean =
        if (useHeadlessFallbackForCurrentSource) mutedFlag else (vlcjPlayer?.audio()?.isMute ?: mutedFlag)

    override fun setResizeMode(mode: VideoResizeMode) {
        resizeModeVal = mode
        if (useHeadlessFallbackForCurrentSource) {
            headlessFallbackPlayer?.setResizeMode(mode)
            return
        }
        when (mode) {
            VideoResizeMode.FIT -> {
                vlcjPlayer?.video()?.setAspectRatio(null)
                vlcjPlayer?.video()?.setScale(0f)
            }
            VideoResizeMode.FILL -> {
                vlcjPlayer?.video()?.setScale(0f)
            }
            VideoResizeMode.STRETCH -> {
                val w = nativeWidget.width.coerceAtLeast(16)
                val h = nativeWidget.height.coerceAtLeast(9)
                vlcjPlayer?.video()?.setAspectRatio("$w:$h")
            }
        }
    }

    override fun getResizeMode(): VideoResizeMode = resizeModeVal

    override fun getAudioTracks(): List<MediaTrackInfo> {
        if (useHeadlessFallbackForCurrentSource) {
            return headlessFallbackPlayer?.getAudioTracks().orEmpty()
        }
        val descriptions = vlcjPlayer?.audio()?.trackDescriptions()?.filter { it.id() != -1 } ?: return emptyList()
        val currentTrack = vlcjPlayer?.audio()?.track() ?: -1
        return descriptions.map { desc ->
            MediaTrackInfo(
                id = desc.id().toString(),
                label = desc.description() ?: "Track ${desc.id()}",
                language = "und",
                isSelected = desc.id() == currentTrack
            )
        }
    }

    override fun selectAudioTrack(trackId: String): Boolean {
        if (useHeadlessFallbackForCurrentSource) {
            return headlessFallbackPlayer?.selectAudioTrack(trackId) ?: false
        }
        val descriptions = vlcjPlayer?.audio()?.trackDescriptions()?.filter { it.id() != -1 }.orEmpty()
        val resolvedId: Int? = if (trackId.startsWith("index:")) {
            val idx = trackId.removePrefix("index:").toIntOrNull()
            if (idx != null) descriptions.getOrNull(idx)?.id() else null
        } else {
            val id = trackId.toIntOrNull()
            if (id != null && descriptions.any { it.id() == id }) id
            else if (id != null) descriptions.getOrNull(id)?.id() ?: id
            else null
        }
        if (resolvedId != null) {
            vlcjPlayer?.audio()?.setTrack(resolvedId)
        }
        tracksChangedListener?.invoke()
        return true
    }

    override fun getSubtitleTracks(): List<SubtitleTrackInfo> {
        if (useHeadlessFallbackForCurrentSource) {
            return headlessFallbackPlayer?.getSubtitleTracks().orEmpty()
        }
        val currentSpu = vlcjPlayer?.subpictures()?.track() ?: -1
        val vlcSubs = vlcjPlayer?.subpictures()?.trackDescriptions()?.filter { it.id() != -1 }?.map { desc ->
            SubtitleTrackInfo(
                id = desc.id().toString(),
                label = desc.description() ?: "Subtitle ${desc.id()}",
                language = "und",
                isSelected = desc.id() == currentSpu
            )
        }.orEmpty()
        return if (vlcSubs.isNotEmpty()) vlcSubs else subtitles.toList()
    }

    override fun addExternalSubtitleTrack(label: String, language: String, vttOrSrtUrl: String) {
        if (useHeadlessFallbackForCurrentSource) {
            ensureHeadlessFallbackPlayer().addExternalSubtitleTrack(label, language, vttOrSrtUrl)
            return
        }
        val id = "sub_${subtitles.size}"
        for (i in subtitles.indices) {
            subtitles[i] = subtitles[i].copy(isSelected = false)
        }
        subtitles.add(SubtitleTrackInfo(id, label, language, externalUrl = vttOrSrtUrl, isSelected = true))
        vlcjPlayer?.media()?.addSlave(MediaSlaveType.SUBTITLE, vttOrSrtUrl, true)
        tracksChangedListener?.invoke()
    }

    override fun selectSubtitleTrack(trackId: String?): Boolean {
        if (useHeadlessFallbackForCurrentSource) {
            return headlessFallbackPlayer?.selectSubtitleTrack(trackId) ?: false
        }
        val indexPrefix = if (trackId != null && trackId.startsWith("index:")) trackId.removePrefix("index:").toIntOrNull() else null
        for (i in subtitles.indices) {
            val item = subtitles[i]
            val selected = if (trackId == null) false else if (indexPrefix != null) (i == indexPrefix) else (item.id == trackId)
            subtitles[i] = item.copy(isSelected = selected)
        }
        val descriptions = vlcjPlayer?.subpictures()?.trackDescriptions()?.filter { it.id() != -1 }.orEmpty()
        val id = if (trackId == null) {
            -1
        } else if (indexPrefix != null) {
            descriptions.getOrNull(indexPrefix)?.id() ?: -1
        } else {
            trackId.toIntOrNull() ?: -1
        }
        vlcjPlayer?.subpictures()?.setTrack(id)
        tracksChangedListener?.invoke()
        return true
    }

    override fun attachAudioAnalyzer(analyzer: AudioAnalyzer?) {
        attachedAnalyzer = analyzer
        headlessFallbackPlayer?.attachAudioAnalyzer(analyzer)
        if (!useHeadlessFallbackForCurrentSource) {
            if (analyzer != null && !isSingleUseReadableStream && currentSourceUrl.isNotBlank()) {
                syncAnalyzerTapMedia(currentSourceUrl, getCurrentTimeSeconds())
                if (isPlaying()) {
                    try {
                        nativeResources.analyzerTapPlayer?.controls()?.play()
                    } catch (_: Throwable) {
                    }
                }
            } else if (analyzer == null) {
                try {
                    nativeResources.analyzerTapPlayer?.controls()?.stop()
                } catch (_: Throwable) {
                }
            }
        }
    }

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
    override fun setPreloadMode(mode: MediaPreloadMode) { preloadModeState = mode }
    override fun getPreloadMode(): MediaPreloadMode = preloadModeState
    override fun setAdaptivePreloadBufferingEnabled(enabled: Boolean) { adaptivePreloadBufferingEnabledState = enabled }
    override fun isAdaptivePreloadBufferingEnabled(): Boolean = adaptivePreloadBufferingEnabledState
    override fun setInternalSubtitlesEnabled(enabled: Boolean) { internalSubtitlesEnabledState = enabled }
    override fun isInternalSubtitlesEnabled(): Boolean = internalSubtitlesEnabledState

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
    }

    override fun isMediaReady(): Boolean =
        if (useHeadlessFallbackForCurrentSource) {
            headlessFallbackPlayer?.isMediaReady() ?: false
        } else {
            mediaReadyFlag || frameVersionCounter.get() > 0L || getDurationSeconds() > 0.0
        }

    override fun getPresentedFrameCount(): Long =
        if (useHeadlessFallbackForCurrentSource) {
            headlessFallbackPlayer?.getPresentedFrameCount() ?: 0L
        } else {
            presentedFrameCounter.get()
        }

    override fun setOnBeforeFramePresent(listener: ((frameIndex: Long, timestampMs: Double) -> Unit)?) {
        onBeforeFramePresentListener = listener
    }

    override fun setLoop(loop: Boolean) {
        loopEnabled = loop
        headlessFallbackPlayer?.setLoop(loop)
    }

    override fun isLoop(): Boolean = loopEnabled

    override fun enableOffscreenFrameCapture(enabled: Boolean) {
        offscreenFrameCaptureEnabled = enabled
        headlessFallbackPlayer?.enableOffscreenFrameCapture(enabled)
    }

    override fun copyLatestVideoFrame(): ImageBuffer? {
        if (useHeadlessFallbackForCurrentSource) {
            return headlessFallbackPlayer?.copyLatestVideoFrame()
        }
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
        get() = if (useHeadlessFallbackForCurrentSource) {
            headlessFallbackPlayer?.videoFrameVersion ?: 0L
        } else {
            frameVersionCounter.get()
        }

    override fun getNaturalVideoWidth(): Int {
        if (useHeadlessFallbackForCurrentSource) {
            return headlessFallbackPlayer?.getNaturalVideoWidth() ?: 0
        }
        if (naturalVideoWidthCached <= 0) {
            val dim = try { vlcjPlayer?.video()?.videoDimension() } catch (_: Throwable) { null }
            if (dim != null && dim.width > 0 && dim.height > 0) {
                naturalVideoWidthCached = dim.width
                naturalVideoHeightCached = dim.height
            }
        }
        return naturalVideoWidthCached
    }

    override fun getNaturalVideoHeight(): Int {
        if (useHeadlessFallbackForCurrentSource) {
            return headlessFallbackPlayer?.getNaturalVideoHeight() ?: 0
        }
        if (naturalVideoHeightCached <= 0) {
            val dim = try { vlcjPlayer?.video()?.videoDimension() } catch (_: Throwable) { null }
            if (dim != null && dim.width > 0 && dim.height > 0) {
                naturalVideoWidthCached = dim.width
                naturalVideoHeightCached = dim.height
            }
        }
        return naturalVideoHeightCached
    }

    override fun stepHeadlessPlaybackIfNeeded(deltaSeconds: Double) {
        if (useHeadlessFallbackForCurrentSource) {
            headlessFallbackPlayer?.stepHeadlessPlaybackIfNeeded(deltaSeconds)
        }
    }

    private fun updateBufferedHorizon(currentSec: Double) {
        val dur = getDurationSeconds()
        val endSec = if (dur > 0.0) minOf(dur, currentSec + 15.0) else currentSec + 15.0
        if (endSec > 0.0) {
            bufferedRangesState = listOf(0.0 to endSec)
            bufferedRangesChangedListener?.invoke(bufferedRangesState)
        }
    }

    override fun dispose() {
        nativePlayerDisposed = true
        SwingMediaExtensionProvider.unregisterVideoPlayer(this)
        playingFallback = false
        headlessFallbackPlayer?.dispose()
        headlessFallbackPlayer = null
        cleanable.clean()
        super.dispose()
    }
}
