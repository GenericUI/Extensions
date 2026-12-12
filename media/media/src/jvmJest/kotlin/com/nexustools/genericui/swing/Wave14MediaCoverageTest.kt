package com.nexustools.genericui.swing

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.AudioAnalyzerConfig
import com.nexustools.genericui.component.media.AudioFftSize
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.component.media.MediaTrackInfo
import com.nexustools.genericui.component.media.SubtitleTrackInfo
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.component.system.MediaNotification
import com.nexustools.genericui.component.system.MediaSessionMetadata
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.MediaHeadlessBufferPlayer
import com.nexustools.genericui.ext.media.MediaSourceResolver
import com.nexustools.genericui.ext.media.ResolvedMediaSource
import com.nexustools.genericui.ext.media.swing.SwingMediaExtensionProvider
import com.nexustools.genericui.ext.media.vlc.VlcAudioOutputDevice
import com.nexustools.genericui.ext.media.vlc.VlcConfiguration
import com.nexustools.genericui.ext.media.vlc.VlcDesktopOsKind
import com.nexustools.genericui.ext.media.vlc.VlcPlatformCapabilities
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.nativeimpl.media.AudioPlayerNativeImpl
import com.nexustools.genericui.nativeimpl.media.VideoPlayerNativeImpl
import com.nexustools.genericui.nativeimpl.system.MediaNotificationNativeImpl
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.sun.jna.Platform
import java.awt.KeyboardFocusManager
import java.io.File
import javax.swing.JPanel
import kotlin.io.path.createTempDirectory

private class W14MinimalVideoPlayerNativeImpl : VideoPlayerNativeImpl<Any> {
    override val nativeWidget: Any = Any()
    override val componentClassPrefix: String = "w14-video"
    override var isDisposed: Boolean = false
    private var cls = ""
    private var vis = true
    private var en = true
    private var tip: String? = null
    private var playing = false
    private var time = 0.0
    private var speed = 1f
    private var vol = 1f
    private var muted = false
    private var resize = VideoResizeMode.FIT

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

    override fun setSource(url: String, options: MediaSourceOptions) {}
    override fun play() { playing = true }
    override fun pause() { playing = false }
    override fun stop() { playing = false; time = 0.0 }
    override fun seekTo(seconds: Double) { time = seconds }
    override fun getCurrentTimeSeconds(): Double = time
    override fun getDurationSeconds(): Double = 10.0
    override fun isPlaying(): Boolean = playing
    override fun setPlaybackSpeed(speed: Float) { this.speed = speed }
    override fun getPlaybackSpeed(): Float = speed
    override fun setVolume(volume: Float) { vol = volume }
    override fun getVolume(): Float = vol
    override fun setMuted(muted: Boolean) { this.muted = muted }
    override fun isMuted(): Boolean = muted
    override fun setResizeMode(mode: VideoResizeMode) { resize = mode }
    override fun getResizeMode(): VideoResizeMode = resize
    override fun getAudioTracks(): List<MediaTrackInfo> = listOf(
        MediaTrackInfo("t1", "Track 1", "en", isSelected = true)
    )
    override fun selectAudioTrack(trackId: String): Boolean = trackId == "t1"
    override fun getSubtitleTracks(): List<SubtitleTrackInfo> = listOf(
        SubtitleTrackInfo("s1", "Sub 1", "en", isSelected = true)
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

private class W14MinimalAudioPlayerNativeImpl : AudioPlayerNativeImpl {
    override var isDisposed: Boolean = false
    private var playing = false
    private var time = 0.0
    private var vol = 1f
    override fun dispose() { isDisposed = true }
    override fun setSource(url: String, options: MediaSourceOptions) {}
    override fun play() { playing = true }
    override fun pause() { playing = false }
    override fun stop() { playing = false; time = 0.0 }
    override fun seekTo(seconds: Double) { time = seconds }
    override fun getCurrentTimeSeconds(): Double = time
    override fun getDurationSeconds(): Double = 4.0
    override fun isPlaying(): Boolean = playing
    override fun setVolume(volume: Float) { vol = volume }
    override fun getVolume(): Float = vol
    override fun attachAudioAnalyzer(analyzer: AudioAnalyzer?) {}
    override fun setOnTimeUpdate(listener: ((Double) -> Unit)?) {}
    override fun setOnEnded(listener: (() -> Unit)?) {}
    override fun setOnError(listener: ((String) -> Unit)?) {}
}

private class W14RecordingNotificationImpl : MediaNotificationNativeImpl {
    var lastMetadata: MediaSessionMetadata? = null
    override var isDisposed: Boolean = false
    override fun configureChannel(channelId: String, channelName: String, description: String) {}
    override fun updateMetadata(metadata: MediaSessionMetadata, durationSeconds: Double) { lastMetadata = metadata }
    override fun updatePlaybackState(isPlaying: Boolean, isBuffering: Boolean, positionSeconds: Double, durationSeconds: Double) {}
    override fun setActions(actions: List<com.nexustools.genericui.component.system.MediaNotificationAction>) {}
    override fun setCallbacks(
        onPlay: (() -> Unit)?,
        onPause: (() -> Unit)?,
        onTogglePlayPause: (() -> Unit)?,
        onNext: (() -> Unit)?,
        onPrevious: (() -> Unit)?,
        onStop: (() -> Unit)?,
        onSeekTo: ((Double) -> Unit)?,
        onAction: ((String) -> Unit)?
    ) {}
    override fun show(notificationId: Int) {}
    override fun cancel(notificationId: Int) {}
    override fun dispose() { isDisposed = true }
}

private fun w14Mp4Box(type: String, payload: ByteArray): ByteArray {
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

@JestSuite
val wave14MediaCoverageSuite: JestSuiteNode = jestSuite("Wave14MediaCoverage") {

    beforeEach {
        MediaExtension.resetProvidersForTest()
        SwingMediaExtensionProvider.opusFixDirOverrideForTests = null
        SwingMediaExtensionProvider.install()
    }

    afterEach {
        SwingMediaExtensionProvider.opusFixDirOverrideForTests = null
        MediaExtension.resetProvidersForTest()
    }

    it("invokes all VideoPlayerNativeImpl and AudioPlayerNativeImpl default methods without overrides", timeoutMs = 10_000L) {
        val vp: VideoPlayerNativeImpl<Any> = W14MinimalVideoPlayerNativeImpl()
        try {
            vp.setSource("https://example.com/w14.mp4")
            vp.updateDurationOverride(15.0)
            expect(vp.getSelectedAudioTrackId()).toEqual("t1")
            expect(vp.getSelectedSubtitleTrackId()).toEqual("s1")
            vp.setOnPlayingStateChanged {}
            vp.setOnBufferingStateChanged {}
            vp.setOnBufferedRangesChanged {}
            vp.setOnTracksChanged {}
            vp.setPreloadMode(MediaPreloadMode.METADATA)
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

        val ap: AudioPlayerNativeImpl = W14MinimalAudioPlayerNativeImpl()
        try {
            ap.setSource("https://example.com/w14.mp3")
            ap.setOnDurationChanged {}
            ap.setOnBufferedRangesChanged {}
            ap.setOnPlayingStateChanged {}
            ap.setPreloadMode(MediaPreloadMode.NONE)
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
    }

    it("covers SwingVideoPlayerImpl tracks/resize/analyzer/playback, SwingMediaExtensionProvider vlcConfigHandler, SwingMediaSessionManagerImpl, MediaHeadlessBufferPlayer loop, and MediaNotification metadata", timeoutMs = 15_000L) {
        val tempDir = createTempDirectory("w14_opus").toFile()
        val pluginName = when {
            Platform.isMac() -> "libgenericui_opus_fix_plugin.dylib"
            Platform.isWindows() -> "libgenericui_opus_fix_plugin.dll"
            else -> "libgenericui_opus_fix_plugin.so"
        }
        File(tempDir, pluginName).writeBytes(byteArrayOf(0x01, 0x02))

        val analyzer = AudioAnalyzer(AudioAnalyzerConfig(fftSize = AudioFftSize.FFT_128))
        val video = SwingVideoPlayerImpl()
        val audio = SwingAudioPlayerImpl()
        val session = SwingMediaSessionManagerImpl()
        val headless = MediaHeadlessBufferPlayer()
        try {
            // SwingMediaExtensionProvider queries & config broadcast
            SwingMediaExtensionProvider.opusFixDirOverrideForTests = tempDir.absolutePath
            val handler = SwingMediaExtensionProvider.vlcConfigHandlerForTests
            handler.listAudioOutputModules()
            handler.listAudioOutputDevices("")
            handler.listAudioOutputDevices("nonexistent_w14_ao")
            expect(handler.listSupportedHardwareDecodeModes().isNotEmpty()).toBe(true)
            expect(handler.listSupportedVideoRenderers().isNotEmpty()).toBe(true)
            handler.onVlcConfigurationChanged(
                VlcConfiguration(
                    audioOutputModule = "any",
                    audioOutputDeviceId = "default"
                )
            )
            val audioPair = SwingMediaExtensionProvider.applyAudioConfiguration(
                mediaPlayer = null,
                config = VlcConfiguration(),
                previousModule = "prevMod",
                previousDeviceId = "prevDev"
            )
            expect(audioPair).toEqual("prevMod" to "prevDev")

            // VlcPlatformCapabilities non-preferred interactive audio output branch
            val customDevices = VlcPlatformCapabilities.resolveDefaultAudioOutputDevices(
                os = VlcDesktopOsKind.WINDOWS,
                moduleNames = listOf("adummy", "custom_interactive_ao"),
                fetchDevices = { mod ->
                    if (mod == "custom_interactive_ao") listOf(VlcAudioOutputDevice("dev1", "Custom Dev"))
                    else emptyList()
                }
            )
            expect(customDevices.size).toBe(1)

            // SwingVideoPlayerImpl non-headless source + tracks + resize + analyzer attach/detach while playing
            video.setSource("https://example.com/w14-live.mp4", MediaSourceOptions())
            video.setResizeMode(VideoResizeMode.FIT)
            video.setResizeMode(VideoResizeMode.FILL)
            video.setResizeMode(VideoResizeMode.STRETCH)
            video.getAudioTracks()
            video.selectAudioTrack("index:0")
            video.selectAudioTrack("0")
            video.selectAudioTrack("bad-id")
            video.addExternalSubtitleTrack("English", "en", "https://example.com/w14.vtt")
            video.getSubtitleTracks()
            video.selectSubtitleTrack("index:0")
            video.selectSubtitleTrack(null)
            video.setPlaybackSpeed(1.5f)
            video.play()
            video.attachAudioAnalyzer(analyzer)
            video.attachAudioAnalyzer(null)
            video.getNaturalVideoWidth()
            video.getNaturalVideoHeight()
            video.copyLatestVideoFrame()

            // VideoPlayer wrapper invoking native selectAudioTrack / addExternalSubtitleTrack / selectSubtitleTrack
            val vpWrapper = VideoPlayer()
            try {
                vpWrapper.selectAudioTrack("t0")
                vpWrapper.addExternalSubtitleTrack("Sub", "en", "data:text/vtt,WEBVTT%0A%0A00:00.000%20--%3E%2000:01.000%0AHi")
                vpWrapper.selectSubtitleTrack("sub-0")
            } finally {
                vpWrapper.dispose()
            }

            // SwingMediaSessionManagerImpl AWT keyDispatcher & dispose cleanup
            var playedFromKey = false
            session.setTransportCallbacks(
                onPlay = { playedFromKey = true },
                onPause = {},
                onNext = {},
                onPrevious = {},
                onSeekTo = {}
            )
            val panel = JPanel()
            val pressed = java.awt.event.KeyEvent(
                panel,
                java.awt.event.KeyEvent.KEY_PRESSED,
                System.currentTimeMillis(),
                0,
                0xB3,
                java.awt.event.KeyEvent.CHAR_UNDEFINED
            )
            val released = java.awt.event.KeyEvent(
                panel,
                java.awt.event.KeyEvent.KEY_RELEASED,
                System.currentTimeMillis(),
                0,
                0xB3,
                java.awt.event.KeyEvent.CHAR_UNDEFINED
            )
            KeyboardFocusManager.getCurrentKeyboardFocusManager().dispatchEvent(pressed)
            KeyboardFocusManager.getCurrentKeyboardFocusManager().dispatchEvent(released)
            expect(playedFromKey).toBe(true)
            session.dispose()

            // MediaHeadlessBufferPlayer blank resolvedUrl branch & loop + ended offscreen frame capture
            MediaExtension.registerMediaSourceResolver(
                MediaSourceResolver { _, opts -> ResolvedMediaSource("", opts) }
            )
            headless.setSource("custom://blank", MediaSourceOptions())
            MediaExtension.registerMediaSourceResolver(null)

            val tkhd = ByteArray(84)
            val dim = 16 shl 16
            tkhd[76] = ((dim ushr 24) and 0xFF).toByte()
            tkhd[77] = ((dim ushr 16) and 0xFF).toByte()
            tkhd[80] = ((dim ushr 24) and 0xFF).toByte()
            tkhd[81] = ((dim ushr 16) and 0xFF).toByte()
            val mvhd = ByteArray(32)
            mvhd[14] = 0x03.toByte(); mvhd[15] = 0xE8.toByte()
            mvhd[18] = 0x07.toByte(); mvhd[19] = 0xD0.toByte()
            val hdlr = ByteArray(24).also { "vide".encodeToByteArray().copyInto(it, 8) }
            val moov = w14Mp4Box("moov", w14Mp4Box("mvhd", mvhd) + w14Mp4Box("trak", w14Mp4Box("tkhd", tkhd) + w14Mp4Box("mdia", w14Mp4Box("hdlr", hdlr))))
            val mp4Url = DataUrlCodec.encodeBytes(moov, "video/mp4")
            headless.enableOffscreenFrameCapture(true)
            headless.setSource(mp4Url, MediaSourceOptions(durationOverrideSeconds = 0.2))
            headless.setLoop(true)
            headless.play()
            headless.stepHeadlessPlaybackIfNeeded(0.25)
            expect(headless.isPlaying()).toBe(true)
            headless.setLoop(false)
            headless.stepHeadlessPlaybackIfNeeded(0.25)
            expect(headless.isPlaying()).toBe(false)

            // MediaNotification album/artworkUrl sync when title & artist are empty
            val recNotif1 = W14RecordingNotificationImpl()
            val notif1 = MediaNotification()
            notif1.updateMetadata(MediaSessionMetadata(title = "", artist = "", album = "Album14", artworkUrl = null), 10.0)
            val recNotif2 = W14RecordingNotificationImpl()
            val notif2 = MediaNotification()
            notif2.updateMetadata(MediaSessionMetadata(title = "", artist = "", album = "", artworkUrl = "https://example.com/art2.png"), 12.0)
            MediaExtension.registerProviders(mediaNotification = { recNotif1 })
            notif1.show()
            expect(recNotif1.lastMetadata?.album).toEqual("Album14")
            MediaExtension.registerProviders(mediaNotification = { recNotif2 })
            notif2.show()
            expect(recNotif2.lastMetadata?.artworkUrl).toEqual("https://example.com/art2.png")
            notif1.dispose()
            notif2.dispose()

            handler.onDetached()
        } finally {
            headless.dispose()
            session.dispose()
            audio.dispose()
            video.dispose()
            analyzer.dispose()
            tempDir.deleteRecursively()
        }
    }
}
