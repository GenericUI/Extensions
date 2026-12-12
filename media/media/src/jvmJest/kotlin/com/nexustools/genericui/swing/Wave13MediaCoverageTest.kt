package com.nexustools.genericui.swing

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.AudioAnalyzerConfig
import com.nexustools.genericui.component.media.AudioFftSize
import com.nexustools.genericui.component.media.AudioPcmFftAnalyzer
import com.nexustools.genericui.component.media.MediaCapabilitiesReport
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.component.media.MediaTrackInfo
import com.nexustools.genericui.component.media.Player
import com.nexustools.genericui.component.media.SubtitleTrackInfo
import com.nexustools.genericui.enums.media.AudioCodec
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.enums.media.VideoCodec
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.media.MediaCodecSupportProvider
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.MediaHeadlessBufferPlayer
import com.nexustools.genericui.ext.media.swing.SwingMediaExtensionProvider
import com.nexustools.genericui.ext.media.vlc.VlcAudioOutputDevice
import com.nexustools.genericui.ext.media.vlc.VlcAudioOutputModule
import com.nexustools.genericui.ext.media.vlc.VlcBackendConfigHandler
import com.nexustools.genericui.ext.media.vlc.VlcConfiguration
import com.nexustools.genericui.ext.media.vlc.VlcHardwareDecodeMode
import com.nexustools.genericui.ext.media.vlc.VlcVideoRendererMode
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.nativeimpl.media.AudioPlayerNativeImpl
import com.nexustools.genericui.nativeimpl.media.VideoPlayerNativeImpl
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.sun.jna.Platform
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.io.path.createTempDirectory

private class W13DefaultVideoPlayerNativeImpl : VideoPlayerNativeImpl<Any> {
    override val nativeWidget: Any = Any()
    override val componentClassPrefix: String = "video-player"
    override var isDisposed: Boolean = false
    private var cls = ""
    private var vis = true
    private var en = true
    private var tip: String? = null
    private var srcUrl = ""
    private var timeSec = 0.0
    private var playing = false
    private var speed = 1f
    private var vol = 1f
    private var muted = false
    private var resizeMode = VideoResizeMode.FIT

    override fun dispose() { isDisposed = true }
    override fun setClass(className: String) { cls = className }
    override fun getClass(): String = cls
    override fun addClass(className: String) { cls = "$cls $className".trim() }
    override fun removeClass(className: String) { cls = cls.replace(className, "").trim() }
    override fun hasClass(className: String): Boolean = cls.split(" ").contains(className)
    override fun setVisible(visible: Boolean) { vis = visible }
    override fun isVisible(): Boolean = vis
    override fun setEnabled(enabled: Boolean) { en = enabled }
    override fun isEnabled(): Boolean = en
    override fun setTooltipText(tooltip: String?) { tip = tooltip }
    override fun getTooltipText(): String? = tip
    override fun getBounds(): Rect = Rect.ZERO
    override fun applyComputedStyle(style: ComputedStyle) {}
    override fun setOnClick(listener: (() -> Unit)?) {}
    override fun setOnDoubleClick(listener: (() -> Unit)?) {}
    override fun setOnContextMenu(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerDown(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerMove(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerUp(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnWheel(listener: ((WheelEvent) -> Unit)?) {}
    override fun setOnKeyDown(listener: ((KeyEvent) -> Unit)?) {}
    override fun setOnKeyUp(listener: ((KeyEvent) -> Unit)?) {}

    override fun setSource(url: String, options: MediaSourceOptions) { srcUrl = url }
    override fun play() { playing = true }
    override fun pause() { playing = false }
    override fun stop() { playing = false; timeSec = 0.0 }
    override fun seekTo(seconds: Double) { timeSec = seconds }
    override fun getCurrentTimeSeconds(): Double = timeSec
    override fun getDurationSeconds(): Double = 10.0
    override fun isPlaying(): Boolean = playing
    override fun setPlaybackSpeed(speed: Float) { this.speed = speed }
    override fun getPlaybackSpeed(): Float = speed
    override fun setVolume(volume: Float) { vol = volume }
    override fun getVolume(): Float = vol
    override fun setMuted(muted: Boolean) { this.muted = muted }
    override fun isMuted(): Boolean = muted
    override fun setResizeMode(mode: VideoResizeMode) { resizeMode = mode }
    override fun getResizeMode(): VideoResizeMode = resizeMode
    override fun getAudioTracks(): List<MediaTrackInfo> = listOf(
        MediaTrackInfo("a0", "English", "en", isSelected = true)
    )
    override fun selectAudioTrack(trackId: String): Boolean = trackId == "a0"
    override fun getSubtitleTracks(): List<SubtitleTrackInfo> = listOf(
        SubtitleTrackInfo("s0", "CC", "en", isSelected = true)
    )
    override fun addExternalSubtitleTrack(label: String, language: String, vttOrSrtUrl: String) {}
    override fun selectSubtitleTrack(trackId: String?): Boolean = true
    override fun attachAudioAnalyzer(analyzer: AudioAnalyzer?) {}
    override fun setOnTimeUpdate(listener: ((Double) -> Unit)?) {}
    override fun setOnDurationChanged(listener: ((Double) -> Unit)?) {}
    override fun setOnEnded(listener: (() -> Unit)?) {}
    override fun setOnBufferingChanged(listener: ((Boolean) -> Unit)?) {}
    override fun setOnError(listener: ((String) -> Unit)?) {}
}

private class W13DefaultAudioPlayerNativeImpl : AudioPlayerNativeImpl {
    override var isDisposed: Boolean = false
    private var playing = false
    private var timeSec = 0.0
    private var vol = 1f
    override fun dispose() { isDisposed = true }
    override fun setSource(url: String, options: MediaSourceOptions) {}
    override fun play() { playing = true }
    override fun pause() { playing = false }
    override fun stop() { playing = false; timeSec = 0.0 }
    override fun seekTo(seconds: Double) { timeSec = seconds }
    override fun getCurrentTimeSeconds(): Double = timeSec
    override fun getDurationSeconds(): Double = 5.0
    override fun isPlaying(): Boolean = playing
    override fun setVolume(volume: Float) { vol = volume }
    override fun getVolume(): Float = vol
    override fun attachAudioAnalyzer(analyzer: AudioAnalyzer?) {}
    override fun setOnTimeUpdate(listener: ((Double) -> Unit)?) {}
    override fun setOnEnded(listener: (() -> Unit)?) {}
    override fun setOnError(listener: ((String) -> Unit)?) {}
}

private class W13DefaultCodecProvider : MediaCodecSupportProvider {
    override fun queryMediaCapabilities(): MediaCapabilitiesReport = MediaCapabilitiesReport(
        videoCodecs = emptyMap(),
        audioCodecs = emptyMap(),
        containers = emptySet(),
        supportsAudioTrackSelection = true,
        supportsSubtitleTrackSelection = false
    )
    override fun isVideoCodecSupported(codec: VideoCodec): Boolean = false
    override fun isAudioCodecSupported(codec: AudioCodec): Boolean = false
    override fun getSupportedVideoCodecs(): Set<VideoCodec> = emptySet()
    override fun getSupportedAudioCodecs(): Set<AudioCodec> = emptySet()
}

private class W13DefaultVlcConfigHandler : VlcBackendConfigHandler {
    override fun onVlcConfigurationChanged(configuration: VlcConfiguration) {}
    override fun listAudioOutputModules(): List<VlcAudioOutputModule> = emptyList()
    override fun listAudioOutputDevices(audioOutputModule: String): List<VlcAudioOutputDevice> = emptyList()
    override fun listSupportedHardwareDecodeModes(): List<VlcHardwareDecodeMode> = emptyList()
    override fun listSupportedVideoRenderers(): List<VlcVideoRendererMode> = emptyList()
}

private class W13DefaultPlayerStub : Player {
    override val sourceUrl: String = ""
    override val currentTimeSeconds: Double = 0.0
    override val durationSeconds: Double = 0.0
    override val isPlaying: Boolean = false
    override val isBuffering: Boolean = false
    override var volume: Float = 1f
    override var isMuted: Boolean = false
    override var playbackSpeed: Float = 1f
    override val seekOffsetSeconds: Double = 0.0
    override val durationOverrideSeconds: Double? = null
    override var preloadMode: MediaPreloadMode = MediaPreloadMode.AUTO
    override var adaptivePreloadBufferingEnabled: Boolean = true
    override var keepScreenOn: Boolean = true
    override val bufferedRanges: List<Pair<Double, Double>> = emptyList()
    override val bufferedEndSeconds: Double = 0.0
    override val estimatedNetworkSpeedRatio: Double = 1.0
    override val isMediaReady: Boolean = true
    override var onTimeUpdate: ((Double) -> Unit)? = null
    override var onDurationChanged: ((Double) -> Unit)? = null
    override var onBufferingChanged: ((Boolean) -> Unit)? = null
    override var onBufferedRangesChanged: ((List<Pair<Double, Double>>) -> Unit)? = null
    override var onEnded: (() -> Unit)? = null
    override var onError: ((String) -> Unit)? = null
    override var onPlayingStateChanged: ((Boolean) -> Unit)? = null
    override var onMediaReady: (() -> Unit)? = null
    override var isDisposed: Boolean = false
    override fun setSource(url: String, options: MediaSourceOptions) {}
    override fun play() {}
    override fun pause() {}
    override fun togglePlayPause() {}
    override fun stop() {}
    override fun seekTo(seconds: Double) {}
    override fun skipDelta(deltaSeconds: Double) {}
    override fun setBufferingState(buffering: Boolean) {}
    override fun updateBufferedRanges(ranges: List<Pair<Double, Double>>) {}
    override fun getRequiredSafeBufferSeconds(): Double = 0.0
    override fun attachAudioAnalyzer(analyzer: AudioAnalyzer?) {}
    override suspend fun awaitMediaReady(timeoutMs: Long): Boolean = true
    override fun dispose() { isDisposed = true }
}

private fun w13Box(type: String, payload: ByteArray): ByteArray {
    val total = 8 + payload.size
    val out = ByteArray(total)
    out[0] = ((total ushr 24) and 0xFF).toByte()
    out[1] = ((total ushr 16) and 0xFF).toByte()
    out[2] = ((total ushr 8) and 0xFF).toByte()
    out[3] = (total and 0xFF).toByte()
    for (i in 0 until 4) out[4 + i] = type[i].code.toByte()
    payload.copyInto(out, 8)
    return out
}

private fun w13BuildWavBytes(): ByteArray {
    val payload = ByteArray(320) { (it and 0x1F).toByte() }
    val total = 44 + payload.size
    val out = ByteArray(total)
    fun putAscii(off: Int, s: String) { for (i in s.indices) out[off + i] = s[i].code.toByte() }
    fun put16(off: Int, v: Int) { out[off] = (v and 0xFF).toByte(); out[off + 1] = ((v ushr 8) and 0xFF).toByte() }
    fun put32(off: Int, v: Int) {
        out[off] = (v and 0xFF).toByte()
        out[off + 1] = ((v ushr 8) and 0xFF).toByte()
        out[off + 2] = ((v ushr 16) and 0xFF).toByte()
        out[off + 3] = ((v ushr 24) and 0xFF).toByte()
    }
    putAscii(0, "RIFF"); put32(4, total - 8); putAscii(8, "WAVE"); putAscii(12, "fmt ")
    put32(16, 16); put16(20, 1); put16(22, 1); put32(24, 8000); put32(28, 16000); put16(32, 2); put16(34, 16)
    putAscii(36, "data"); put32(40, payload.size); payload.copyInto(out, 44)
    return out
}

@JestSuite
val wave13MediaCoverageSuite: JestSuiteNode = jestSuite("Wave13MediaCoverage") {

    beforeEach {
        MediaExtension.resetProvidersForTest()
        SwingMediaExtensionProvider.opusFixDirOverrideForTests = null
        SwingMediaExtensionProvider.install()
    }

    afterEach {
        SwingMediaExtensionProvider.opusFixDirOverrideForTests = null
        MediaExtension.resetProvidersForTest()
    }

    it("covers VideoPlayerNativeImpl, AudioPlayerNativeImpl, MediaCodecSupportProvider, VlcBackendConfigHandler, and Player DefaultImpls", timeoutMs = 10_000L) {
        val vp: VideoPlayerNativeImpl<Any> = W13DefaultVideoPlayerNativeImpl()
        try {
            vp.setSource("https://example.com/v13.mp4")
            vp.updateDurationOverride(12.0)
            expect(vp.getSelectedAudioTrackId()).toEqual("a0")
            expect(vp.getSelectedSubtitleTrackId()).toEqual("s0")
            vp.setOnPlayingStateChanged {}
            vp.setOnBufferingStateChanged {}
            vp.setOnBufferedRangesChanged {}
            vp.setOnTracksChanged {}
            vp.setPreloadMode(MediaPreloadMode.NONE)
            expect(vp.getPreloadMode()).toEqual(MediaPreloadMode.AUTO)
            vp.setAdaptivePreloadBufferingEnabled(false)
            expect(vp.isAdaptivePreloadBufferingEnabled()).toBe(true)
            expect(vp.getBufferedRanges()).toEqual(emptyList<Pair<Double, Double>>())
            expect(vp.getEstimatedNetworkSpeedRatio()).toEqual(1.0)
            expect(vp.getRequiredSafeBufferSeconds()).toEqual(0.0)
            vp.setAntialiasing(false)
            expect(vp.isAntialiasing()).toBe(true)
            vp.setOnMediaReady {}
            expect(vp.isMediaReady()).toBe(false)
            expect(vp.getPresentedFrameCount()).toBe(0L)
            vp.setOnBeforeFramePresent { _, _ -> }
            vp.setInternalSubtitlesEnabled(false)
            expect(vp.isInternalSubtitlesEnabled()).toBe(true)
            vp.setKeepScreenOn(false)
            expect(vp.isKeepScreenOn()).toBe(true)
            vp.setLoop(true)
            expect(vp.isLoop()).toBe(false)
            vp.enableOffscreenFrameCapture(true)
            expect(vp.copyLatestVideoFrame()).toBeNull()
            expect(vp.videoFrameVersion).toBe(0L)
            expect(vp.getNaturalVideoWidth()).toBe(0)
            expect(vp.getNaturalVideoHeight()).toBe(0)
            vp.stepHeadlessPlaybackIfNeeded(0.016)
        } finally {
            vp.dispose()
        }

        val ap: AudioPlayerNativeImpl = W13DefaultAudioPlayerNativeImpl()
        try {
            ap.setSource("https://example.com/a13.mp3")
            ap.setOnDurationChanged {}
            ap.setOnBufferedRangesChanged {}
            ap.setOnPlayingStateChanged {}
            ap.setPreloadMode(MediaPreloadMode.METADATA)
            expect(ap.getPreloadMode()).toEqual(MediaPreloadMode.AUTO)
            ap.setAdaptivePreloadBufferingEnabled(false)
            expect(ap.isAdaptivePreloadBufferingEnabled()).toBe(true)
            ap.setKeepScreenOn(false)
            expect(ap.isKeepScreenOn()).toBe(true)
            expect(ap.getBufferedRanges()).toEqual(emptyList<Pair<Double, Double>>())
            expect(ap.getEstimatedNetworkSpeedRatio()).toEqual(1.0)
            expect(ap.getRequiredSafeBufferSeconds()).toEqual(0.0)
            ap.setOnMediaReady {}
            expect(ap.isMediaReady()).toBe(false)
        } finally {
            ap.dispose()
        }

        val codecProvider: MediaCodecSupportProvider = W13DefaultCodecProvider()
        expect(codecProvider.supportsAudioTrackSelection()).toBe(true)
        expect(codecProvider.supportsSubtitleTrackSelection()).toBe(false)

        val vlcHandler: VlcBackendConfigHandler = W13DefaultVlcConfigHandler()
        vlcHandler.onDetached()

        val player: Player = W13DefaultPlayerStub()
        player.setSource("https://example.com/p13.mp4")
        expect(runBlocking { player.awaitMediaReady() }).toBe(true)
        player.dispose()
    }

    it("covers SwingVideoPlayerImpl, SwingAudioPlayerImpl, SwingMediaExtensionProvider opusFixDir, MediaHeadlessBufferPlayer frame capture, and AudioPcmFftAnalyzer", timeoutMs = 15_000L) {
        val tempDir = createTempDirectory("w13_opus_fix").toFile()
        val pluginName = when {
            Platform.isMac() -> "libgenericui_opus_fix_plugin.dylib"
            Platform.isWindows() -> "libgenericui_opus_fix_plugin.dll"
            else -> "libgenericui_opus_fix_plugin.so"
        }
        File(tempDir, pluginName).writeBytes(byteArrayOf(0x01, 0x02, 0x03))

        val analyzer = AudioAnalyzer(AudioAnalyzerConfig(fftSize = AudioFftSize.FFT_128))
        val video = SwingVideoPlayerImpl()
        val audio = SwingAudioPlayerImpl()
        val headlessMp4 = MediaHeadlessBufferPlayer()
        try {
            // Exercise SwingMediaExtensionProvider.findSwingOpusFixPluginsDir & ensureOpusFixPluginPathConfigured
            SwingMediaExtensionProvider.opusFixDirOverrideForTests = tempDir.absolutePath
            SwingMediaExtensionProvider.createMediaPlayerFactorySafely(emptyList())?.release()

            // SwingVideoPlayerImpl live URL -> play -> attach analyzer while playing + handleVlcj* callbacks
            var pausedSeen = false
            var timeSeen = -1.0
            var finishedSeen = false
            var errorSeen: String? = null
            video.setOnPlayingStateChanged { playing -> if (!playing) pausedSeen = true }
            video.setOnTimeUpdate { timeSeen = it }
            video.setOnEnded { finishedSeen = true }
            video.setOnError { errorSeen = it }
            video.setSource("https://example.com/w13-stream.mp4", MediaSourceOptions())
            video.play()
            video.attachAudioAnalyzer(analyzer)
            video.handleAnalyzerPcmBytesForTests(ByteArray(32) { 0x11 }, 8)
            video.handleVlcjPaused()
            video.handleVlcjStopped()
            video.handleVlcjTimeChanged(2500L)
            video.handleVlcjFinished()
            video.handleVlcjError()
            expect(pausedSeen).toBe(true)
            expect(timeSeen).toEqual(2.5)
            expect(finishedSeen).toBe(true)
            expect(errorSeen).toBeNotNull()

            // SwingVideoPlayerImpl headless WAV fallback -> seek near end -> stepHeadlessPlaybackIfNeeded triggers onEnded
            val wavUrl = DataUrlCodec.encodeBytes(w13BuildWavBytes(), "audio/wav")
            var fallbackEnded = false
            val videoFallback = SwingVideoPlayerImpl()
            try {
                videoFallback.setOnEnded { fallbackEnded = true }
                videoFallback.setSource(wavUrl, MediaSourceOptions(durationOverrideSeconds = 0.1))
                videoFallback.play()
                videoFallback.seekTo(0.09)
                videoFallback.stepHeadlessPlaybackIfNeeded(0.1)
                expect(fallbackEnded).toBe(true)
            } finally {
                videoFallback.dispose()
            }

            // SwingAudioPlayerImpl callbacks & analyzer PCM helper
            var audioLen = 0.0
            var audioTime = 0.0
            var audioEnded = false
            var audioErr: String? = null
            audio.setOnDurationChanged { audioLen = it }
            audio.setOnTimeUpdate { audioTime = it }
            audio.setOnEnded { audioEnded = true }
            audio.setOnError { audioErr = it }
            audio.attachAudioAnalyzer(analyzer)
            audio.handleAnalyzerPcmBytesForTests(ByteArray(32) { 0x22 }, 8)
            audio.handleVlcjPlaying()
            audio.handleVlcjPaused()
            audio.handleVlcjStopped()
            audio.handleVlcjLengthChanged(6000L)
            audio.handleVlcjTimeChanged(1500L)
            audio.handleVlcjFinished()
            audio.handleVlcjError()
            expect(audioLen).toEqual(6.0)
            expect(audioTime).toEqual(1.5)
            expect(audioEnded).toBe(true)
            expect(audioErr).toBeNotNull()

            // MediaHeadlessBufferPlayer offscreen frame capture during seekTo and stepHeadlessPlaybackIfNeeded
            val tkhd = ByteArray(84)
            val wFixed = 16 shl 16
            val hFixed = 16 shl 16
            tkhd[76] = ((wFixed ushr 24) and 0xFF).toByte()
            tkhd[77] = ((wFixed ushr 16) and 0xFF).toByte()
            tkhd[80] = ((hFixed ushr 24) and 0xFF).toByte()
            tkhd[81] = ((hFixed ushr 16) and 0xFF).toByte()
            val mvhd = ByteArray(32)
            // timescale = 1000, duration = 5000 (5s) at offsets 12..19
            mvhd[14] = 0x03.toByte(); mvhd[15] = 0xE8.toByte()
            mvhd[18] = 0x13.toByte(); mvhd[19] = 0x88.toByte()
            val hdlr = ByteArray(24).also { "vide".encodeToByteArray().copyInto(it, 8) }
            val moov = w13Box("moov", w13Box("mvhd", mvhd) + w13Box("trak", w13Box("tkhd", tkhd) + w13Box("mdia", w13Box("hdlr", hdlr))))
            val mp4Url = DataUrlCodec.encodeBytes(moov, "video/mp4")
            headlessMp4.enableOffscreenFrameCapture(true)
            headlessMp4.setSource(mp4Url, MediaSourceOptions(durationOverrideSeconds = 2.0))
            headlessMp4.play()
            headlessMp4.seekTo(0.5)
            headlessMp4.stepHeadlessPlaybackIfNeeded(0.05)
            expect(headlessMp4.getPresentedFrameCount() >= 2L).toBe(true)

            // Non-WAV/non-MP4 data URL with durationOverrideSeconds
            headlessMp4.setSource("data:application/octet-stream;base64,AAAA", MediaSourceOptions(durationOverrideSeconds = 3.0))
            expect(headlessMp4.isMediaReady()).toBe(true)
            expect(headlessMp4.getDurationSeconds()).toEqual(3.0)

            // AudioPcmFftAnalyzer resizing path
            val fft = AudioPcmFftAnalyzer(AudioAnalyzerConfig(fftSize = AudioFftSize.FFT_64))
            fft.fftSize = AudioFftSize.FFT_128.sampleCount
            fft.pushPcmFloatMonoOrStereo(FloatArray(64) { 0.25f }, channels = 1)
            expect(fft.frequencyBinCount).toBe(64)
        } finally {
            headlessMp4.dispose()
            audio.dispose()
            video.dispose()
            analyzer.dispose()
            tempDir.deleteRecursively()
        }
    }
}
