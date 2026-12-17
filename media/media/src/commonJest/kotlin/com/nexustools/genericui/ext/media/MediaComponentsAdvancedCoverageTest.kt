package com.nexustools.genericui.ext.media

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.AudioAnalyzerConfig
import com.nexustools.genericui.component.media.AudioFftSize
import com.nexustools.genericui.component.media.AudioPcmFftAnalyzer
import com.nexustools.genericui.component.media.AudioPlayer
import com.nexustools.genericui.component.media.ExpandingVolumeSlider
import com.nexustools.genericui.component.media.MediaCapabilitiesReport
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.component.media.MediaTrackInfo
import com.nexustools.genericui.component.media.SeekBar
import com.nexustools.genericui.component.media.SubtitleCue
import com.nexustools.genericui.component.media.SubtitleTrackInfo
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.component.system.MediaNotification
import com.nexustools.genericui.component.system.MediaNotificationAction
import com.nexustools.genericui.component.system.MediaSessionMetadata
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.media.AudioCodec
import com.nexustools.genericui.enums.media.CodecSupportLevel
import com.nexustools.genericui.enums.media.MediaContainer
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.enums.media.VideoCodec
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.media.vlc.VlcAudioOutputDevice
import com.nexustools.genericui.ext.media.vlc.VlcAudioOutputModule
import com.nexustools.genericui.ext.media.vlc.VlcBackendConfigHandler
import com.nexustools.genericui.ext.media.vlc.VlcConfiguration
import com.nexustools.genericui.ext.media.vlc.VlcDeinterlaceMode
import com.nexustools.genericui.ext.media.vlc.VlcDesktopOsKind
import com.nexustools.genericui.ext.media.vlc.VlcHardwareDecodeMode
import com.nexustools.genericui.ext.media.vlc.VlcPlatformCapabilities
import com.nexustools.genericui.ext.media.vlc.VlcVideoRendererMode
import com.nexustools.genericui.ext.mediacontrols.MediaControlAction
import com.nexustools.genericui.nativeimpl.action.ButtonNativeImpl
import com.nexustools.genericui.nativeimpl.action.DropdownNativeImpl
import com.nexustools.genericui.nativeimpl.action.StyledButtonNativeImpl
import com.nexustools.genericui.nativeimpl.content.ImageNativeImpl
import com.nexustools.genericui.nativeimpl.content.TableNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.DialogWindowNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockAreaNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockGroupNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockPanelNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockWindowNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockWorkspaceNativeImpl
import com.nexustools.genericui.nativeimpl.dock.ToolPaletteNativeImpl
import com.nexustools.genericui.nativeimpl.document.BookContainerNativeImpl
import com.nexustools.genericui.nativeimpl.feedback.ProgressBarNativeImpl
import com.nexustools.genericui.nativeimpl.feedback.SpinnerNativeImpl
import com.nexustools.genericui.nativeimpl.form.CheckboxNativeImpl
import com.nexustools.genericui.nativeimpl.form.RangeSliderNativeImpl
import com.nexustools.genericui.nativeimpl.form.SelectNativeImpl
import com.nexustools.genericui.nativeimpl.form.StyledTextInputNativeImpl
import com.nexustools.genericui.nativeimpl.form.TextInputNativeImpl
import com.nexustools.genericui.nativeimpl.layout.ContainerNativeImpl
import com.nexustools.genericui.nativeimpl.layout.DividerNativeImpl
import com.nexustools.genericui.nativeimpl.layout.ScrollViewNativeImpl
import com.nexustools.genericui.nativeimpl.layout.StyledContainerNativeImpl
import com.nexustools.genericui.nativeimpl.lazy.LazyGridNativeImpl
import com.nexustools.genericui.nativeimpl.lazy.LazyListNativeImpl
import com.nexustools.genericui.nativeimpl.lazy.TreeViewNativeImpl
import com.nexustools.genericui.nativeimpl.media.AudioPlayerNativeImpl
import com.nexustools.genericui.nativeimpl.media.VideoPlayerNativeImpl
import com.nexustools.genericui.nativeimpl.navigation.BottomNavigationBarNativeImpl
import com.nexustools.genericui.nativeimpl.navigation.NavbarNativeImpl
import com.nexustools.genericui.nativeimpl.overlay.PopoverNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ContextMenuNativeImpl
import com.nexustools.genericui.nativeimpl.shell.MenuBarNativeImpl
import com.nexustools.genericui.nativeimpl.shell.MenuItemNativeImpl
import com.nexustools.genericui.nativeimpl.shell.MenuNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.surface.StyledComponentNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabContainerNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabNativeImpl
import com.nexustools.genericui.nativeimpl.typography.MarkdownViewNativeImpl
import com.nexustools.genericui.nativeimpl.typography.TextNativeImpl
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.geometry.Rect
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

private class HeadlessDummyFactory : NativeFactory {
    private fun unsupported(): Nothing = throw UnsupportedOperationException("Headless test factory")
    override val backendTarget: BackendTarget = BackendTarget.Swing
    override fun createApplication(): ApplicationNativeImpl<*> = unsupported()
    override fun createWindow(): WindowNativeImpl<*> = unsupported()
    override fun createMenuBar(): MenuBarNativeImpl<*> = unsupported()
    override fun createMenu(): MenuNativeImpl<*> = unsupported()
    override fun createMenuItem(checkable: Boolean, radio: Boolean): MenuItemNativeImpl<*> = unsupported()
    override fun createContextMenu(): ContextMenuNativeImpl<*> = unsupported()
    override fun createDockWorkspace(): DockWorkspaceNativeImpl<*> = unsupported()
    override fun createDockArea(): DockAreaNativeImpl<*> = unsupported()
    override fun createDockGroup(): DockGroupNativeImpl<*> = unsupported()
    override fun createDockPanel(): DockPanelNativeImpl<*> = unsupported()
    override fun createDockWindow(): DockWindowNativeImpl<*> = unsupported()
    override fun createToolPalette(): ToolPaletteNativeImpl<*> = unsupported()
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = unsupported()
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> = unsupported()
    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> = unsupported()
    override fun createBookContainer(): BookContainerNativeImpl<*> = unsupported()
    override fun createScrollView(): ScrollViewNativeImpl<*> = unsupported()
    override fun createDivider(): DividerNativeImpl<*> = unsupported()
    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> = unsupported()
    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = unsupported()
    override fun createImage(): ImageNativeImpl<*> = unsupported()
    override fun createTable(): TableNativeImpl<*> = unsupported()
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> = unsupported()
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> = unsupported()
    override fun createDropdown(): DropdownNativeImpl<*> = unsupported()
    override fun createTextInput(multiline: Boolean): TextInputNativeImpl<*> = unsupported()
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String): StyledTextInputNativeImpl<*> = unsupported()
    override fun createSelect(): SelectNativeImpl<*> = unsupported()
    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean): CheckboxNativeImpl<*> = unsupported()
    override fun createRangeSlider(): RangeSliderNativeImpl<*> = unsupported()
    override fun createTab(closable: Boolean): TabNativeImpl<*> = unsupported()
    override fun createTabContainer(): TabContainerNativeImpl<*> = unsupported()
    override fun createNavbar(): NavbarNativeImpl<*> = unsupported()
    override fun createBottomNavigationBar(): BottomNavigationBarNativeImpl<*> = unsupported()
    override fun createProgressBar(): ProgressBarNativeImpl<*> = unsupported()
    override fun createSpinner(): SpinnerNativeImpl<*> = unsupported()
    override fun createPopover(): PopoverNativeImpl<*> = unsupported()
    override fun createDialogWindow(): DialogWindowNativeImpl<*> = unsupported()
    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = unsupported()
    override fun createStandardDialogs(): StandardDialogsNativeImpl = unsupported()
    override fun createLazyList(): LazyListNativeImpl<*> = unsupported()
    override fun createLazyGrid(): LazyGridNativeImpl<*> = unsupported()
    override fun createTreeView(): TreeViewNativeImpl<*> = unsupported()
    override fun createPermissionManager(): PermissionManagerNativeImpl = unsupported()
    override fun createSystemTray(): SystemTrayNativeImpl = unsupported()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = object : NetworkMonitorNativeImpl {
        override var isDisposed: Boolean = false
        override fun dispose() { isDisposed = true }
        override fun isOnline(): Boolean = true
        override fun setOnConnectivityChanged(listener: ((Boolean) -> Unit)?) {}
    }
}

private class MountableVideoPlayer(
    private val factory: NativeFactory,
    sourceUrl: String? = null
) : VideoPlayer(sourceUrl) {
    override fun resolveActiveFactory(): NativeFactory = factory
}

private class MinimalVideoNativeDefaultImpl : VideoPlayerNativeImpl<Any?> {
    override val nativeWidget: Any? = null
    override val componentClassPrefix: String = "video"
    override var isDisposed: Boolean = false
    override fun dispose() { isDisposed = true }
    override fun setClass(className: String) {}
    override fun getClass(): String = ""
    override fun addClass(className: String) {}
    override fun removeClass(className: String) {}
    override fun hasClass(className: String): Boolean = false
    override fun setVisible(visible: Boolean) {}
    override fun isVisible(): Boolean = true
    override fun setEnabled(enabled: Boolean) {}
    override fun isEnabled(): Boolean = true
    override fun setTooltipText(tooltip: String?) {}
    override fun getTooltipText(): String? = null
    override fun getBounds(): Rect = Rect(0, 0, 0, 0)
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
    override fun play() {}
    override fun pause() {}
    override fun stop() {}
    override fun seekTo(seconds: Double) {}
    override fun getCurrentTimeSeconds(): Double = 0.0
    override fun getDurationSeconds(): Double = 0.0
    override fun isPlaying(): Boolean = false
    override fun setPlaybackSpeed(speed: Float) {}
    override fun getPlaybackSpeed(): Float = 1.0f
    override fun setVolume(volume: Float) {}
    override fun getVolume(): Float = 1.0f
    override fun setMuted(muted: Boolean) {}
    override fun isMuted(): Boolean = false
    override fun setResizeMode(mode: VideoResizeMode) {}
    override fun getResizeMode(): VideoResizeMode = VideoResizeMode.FIT
    override fun getAudioTracks(): List<MediaTrackInfo> = listOf(MediaTrackInfo("a0", "Audio 0", isSelected = true))
    override fun selectAudioTrack(trackId: String): Boolean = true
    override fun getSubtitleTracks(): List<SubtitleTrackInfo> = listOf(SubtitleTrackInfo("s0", "Sub 0", isSelected = true))
    override fun addExternalSubtitleTrack(label: String, language: String, vttOrSrtUrl: String) {}
    override fun selectSubtitleTrack(trackId: String?): Boolean = true
    override fun attachAudioAnalyzer(analyzer: AudioAnalyzer?) {}
    override fun setOnTimeUpdate(listener: ((Double) -> Unit)?) {}
    override fun setOnDurationChanged(listener: ((Double) -> Unit)?) {}
    override fun setOnEnded(listener: (() -> Unit)?) {}
    override fun setOnBufferingChanged(listener: ((Boolean) -> Unit)?) {}
    override fun setOnError(listener: ((String) -> Unit)?) {}
}

private class MinimalAudioNativeDefaultImpl : AudioPlayerNativeImpl {
    var ready = false
    var playingState = false
    var currentTime = 0.0
    var duration = 0.0
    var volumeVal = 1.0f
    var onReadyCb: (() -> Unit)? = null
    var onTimeCb: ((Double) -> Unit)? = null
    var onDurCb: ((Double) -> Unit)? = null
    var onBufCb: ((List<Pair<Double, Double>>) -> Unit)? = null
    var onEndedCb: (() -> Unit)? = null
    var onErrCb: ((String) -> Unit)? = null
    var onPlayingCb: ((Boolean) -> Unit)? = null
    override var isDisposed: Boolean = false

    override fun dispose() { isDisposed = true }
    override fun setSource(url: String, options: MediaSourceOptions) {
        currentTime = options.seekOffsetSeconds
        duration = options.durationOverrideSeconds ?: 60.0
    }
    override fun play() { playingState = true }
    override fun pause() { playingState = false }
    override fun stop() { playingState = false; currentTime = 0.0 }
    override fun seekTo(seconds: Double) { currentTime = seconds }
    override fun getCurrentTimeSeconds(): Double = currentTime
    override fun getDurationSeconds(): Double = duration
    override fun isPlaying(): Boolean = playingState
    override fun setVolume(volume: Float) { volumeVal = volume }
    override fun getVolume(): Float = volumeVal
    override fun attachAudioAnalyzer(analyzer: AudioAnalyzer?) {}
    override fun setOnTimeUpdate(listener: ((Double) -> Unit)?) { onTimeCb = listener }
    override fun setOnDurationChanged(listener: ((Double) -> Unit)?) { onDurCb = listener }
    override fun setOnBufferedRangesChanged(listener: ((List<Pair<Double, Double>>) -> Unit)?) { onBufCb = listener }
    override fun setOnEnded(listener: (() -> Unit)?) { onEndedCb = listener }
    override fun setOnError(listener: ((String) -> Unit)?) { onErrCb = listener }
    override fun setOnPlayingStateChanged(listener: ((Boolean) -> Unit)?) { onPlayingCb = listener }
    override fun setOnMediaReady(listener: (() -> Unit)?) { onReadyCb = listener }
    override fun isMediaReady(): Boolean = ready
}

private class PureDefaultAudioNativeImpl : AudioPlayerNativeImpl {
    override var isDisposed: Boolean = false
    override fun dispose() { isDisposed = true }
    override fun setSource(url: String, options: MediaSourceOptions) {}
    override fun play() {}
    override fun pause() {}
    override fun stop() {}
    override fun seekTo(seconds: Double) {}
    override fun getCurrentTimeSeconds(): Double = 0.0
    override fun getDurationSeconds(): Double = 0.0
    override fun isPlaying(): Boolean = false
    override fun setVolume(volume: Float) {}
    override fun getVolume(): Float = 1.0f
    override fun attachAudioAnalyzer(analyzer: AudioAnalyzer?) {}
    override fun setOnTimeUpdate(listener: ((Double) -> Unit)?) {}
    override fun setOnEnded(listener: (() -> Unit)?) {}
    override fun setOnError(listener: ((String) -> Unit)?) {}
}

private fun makeTestWav(
    audioFormat: Int,
    channels: Int,
    sampleRate: Int,
    bitsPerSample: Int,
    sampleCount: Int,
    extensible: Boolean = false
): ByteArray {
    val bytesPerSample = (bitsPerSample + 7) / 8
    val blockAlign = channels * bytesPerSample
    val dataSize = sampleCount * blockAlign
    val fmtChunkSize = if (extensible) 40 else 16
    val totalSize = 12 + 8 + fmtChunkSize + 8 + dataSize
    val out = ByteArray(totalSize)
    fun ascii(off: Int, s: String) { for (i in s.indices) out[off + i] = s[i].code.toByte() }
    fun le16(off: Int, v: Int) {
        out[off] = (v and 0xFF).toByte()
        out[off + 1] = ((v ushr 8) and 0xFF).toByte()
    }
    fun le32(off: Int, v: Int) {
        out[off] = (v and 0xFF).toByte()
        out[off + 1] = ((v ushr 8) and 0xFF).toByte()
        out[off + 2] = ((v ushr 16) and 0xFF).toByte()
        out[off + 3] = ((v ushr 24) and 0xFF).toByte()
    }
    fun le64(off: Int, v: Long) {
        le32(off, (v and 0xFFFFFFFFL).toInt())
        le32(off + 4, ((v ushr 32) and 0xFFFFFFFFL).toInt())
    }
    ascii(0, "RIFF")
    le32(4, totalSize - 8)
    ascii(8, "WAVE")
    ascii(12, "fmt ")
    le32(16, fmtChunkSize)
    le16(20, if (extensible) 0xFFFE else audioFormat)
    le16(22, channels)
    le32(24, sampleRate)
    le32(28, sampleRate * blockAlign)
    le16(32, blockAlign)
    le16(34, bitsPerSample)
    if (extensible) {
        le16(44, audioFormat)
    }
    val dataHeaderOff = 20 + fmtChunkSize
    ascii(dataHeaderOff, "data")
    le32(dataHeaderOff + 4, dataSize)
    val dataStart = dataHeaderOff + 8
    for (frame in 0 until sampleCount) {
        val valFloat = sin(2.0 * PI * 440.0 * frame / sampleRate.toDouble()).toFloat()
        for (ch in 0 until channels) {
            val off = dataStart + frame * blockAlign + ch * bytesPerSample
            when {
                audioFormat == 1 && bitsPerSample == 8 -> {
                    out[off] = ((valFloat * 100f + 128f).roundToInt().coerceIn(0, 255)).toByte()
                }
                audioFormat == 1 && bitsPerSample == 24 -> {
                    val v = (valFloat * 4000000f).roundToInt()
                    out[off] = (v and 0xFF).toByte()
                    out[off + 1] = ((v ushr 8) and 0xFF).toByte()
                    out[off + 2] = ((v ushr 16) and 0xFF).toByte()
                }
                audioFormat == 1 && bitsPerSample == 32 -> {
                    le32(off, (valFloat * 1_000_000_000f).roundToInt())
                }
                audioFormat == 3 && bitsPerSample == 32 -> {
                    le32(off, valFloat.toBits())
                }
                audioFormat == 3 && bitsPerSample == 64 -> {
                    le64(off, valFloat.toDouble().toBits())
                }
            }
        }
    }
    return out
}

@JestSuite
val mediaComponentsAdvancedCoverageSuite: JestSuiteNode = jestSuite("MediaComponentsAdvancedCoverageTest") {
    beforeEach {
        MediaExtension.resetProvidersForTest()
    }

    afterEach {
        MediaExtension.resetProvidersForTest()
    }

    it("covers VideoPlayer fallback, mounted syncStateToNative, callbacks, tracks, subtitles, and awaitMediaReady", timeoutMs = 10_000L) {
        // Fallback (unmounted) VideoPlayer paths
        val unmounted = VideoPlayer()
        expect(unmounted.awaitMediaReady(timeoutMs = 20L)).toBe(false)
        kotlinx.coroutines.coroutineScope {
            val readyJob = launch {
                delay(15L)
                unmounted.notifyMediaReady()
            }
            expect(unmounted.awaitMediaReady(timeoutMs = 1_000L)).toBe(true)
            readyJob.join()
        }

        var timeUpdates = 0
        var endEvents = 0
        var buffEvents = 0
        var errEvents = 0
        var playEvents = 0
        var tracksEvents = 0
        var framePresentCount = 0L
        unmounted.onTimeUpdate = { timeUpdates++ }
        unmounted.onEnded = { endEvents++ }
        unmounted.onBufferingChanged = { buffEvents++ }
        unmounted.onError = { errEvents++ }
        unmounted.onPlayingStateChanged = { playEvents++ }
        unmounted.onTracksChanged = { tracksEvents++ }
        val frameListener: (Long, Double) -> Unit = { idx, _ -> framePresentCount = idx }
        unmounted.addBeforeFramePresentListener(frameListener)
        unmounted.notifyBeforeFramePresent(3L, 100.0)
        unmounted.notifyBeforeFramePresent(3L, 100.0) // deduped
        expect(framePresentCount).toBe(3L)
        expect(unmounted.presentedFrameCount).toBe(3L)
        unmounted.removeBeforeFramePresentListener(frameListener)

        unmounted.setSource("https://example.com/v.mp4", MediaSourceOptions(seekOffsetSeconds = 5.0, durationOverrideSeconds = 120.0))
        expect(unmounted.isMediaReady).toBe(true)
        unmounted.play()
        unmounted.togglePlayPause()
        expect(unmounted.isPlaying).toBe(false)
        unmounted.togglePlayPause()
        expect(unmounted.isPlaying).toBe(true)
        unmounted.skipDelta(10.0)
        expect(unmounted.currentTimeSeconds).toBe(15.0)
        unmounted.setBufferingState(true)
        expect(unmounted.isBuffering).toBe(true)
        unmounted.updateBufferedRanges(listOf(0.0 to 30.0))
        expect(unmounted.bufferedEndSeconds).toBe(30.0)
        unmounted.setAudioTracks(listOf(MediaTrackInfo("a0", "Audio 0", isSelected = true), MediaTrackInfo("a1", "Audio 1")))
        expect(unmounted.selectAudioTrackByIndex(-1)).toBe(false)
        expect(unmounted.selectAudioTrackByIndex(1)).toBe(true)
        expect(unmounted.getSelectedAudioTrackId()).toBe("a1")
        unmounted.addExternalSubtitleTrack("English", "en", DataUrlCodec.encodeUtf8Text("1\n00:00:01,000 --> 00:00:05,000\nHello\n", "text/plain"))
        expect(unmounted.selectSubtitleTrackByIndex(0)).toBe(true)
        expect(unmounted.getActiveSubtitleCueText(2.0)).toBe("Hello")
        expect(unmounted.selectSubtitleTrackByIndex(null)).toBe(true)
        expect(unmounted.getSelectedSubtitleTrackId()).toBeNull()
        unmounted.loadSubtitleContent("1\n00:00:00,000 --> 00:00:02,000\nDirect\n")
        expect(unmounted.getActiveSubtitleCue(1.0)).toBeNotNull()
        expect(unmounted.getActiveSubtitleCueText(1.0)).toBe("Direct")
        unmounted.internalSubtitlesEnabled = false
        expect(unmounted.internalSubtitlesEnabled).toBe(false)
        unmounted.antialiasing = false
        unmounted.loop = true
        unmounted.resizeMode = VideoResizeMode.STRETCH
        unmounted.isMuted = true
        unmounted.playbackSpeed = 2.0f
        unmounted.stop()
        unmounted.dispose()

        // Mounted VideoPlayer using MediaHeadlessBufferPlayer via HeadlessDummyFactory
        val dummyFactory = HeadlessDummyFactory()
        MediaExtension.registerProviders(videoPlayer = { MediaHeadlessBufferPlayer() })
        val mounted = MountableVideoPlayer(dummyFactory, "https://example.com/mounted.mp4")
        mounted.setSource("https://example.com/mounted.mp4", MediaSourceOptions(seekOffsetSeconds = 1.0, durationOverrideSeconds = 40.0))
        mounted.enableOffscreenFrameCapture(true)
        mounted.play()
        val obsDisp = mounted.addStateChangeObserver { }
        val nativeImpl = mounted.ensureNativeImpl() as MediaHeadlessBufferPlayer
        expect(nativeImpl).toBeNotNull()
        expect(mounted.naturalWidth).toBe(0)
        expect(mounted.naturalHeight).toBe(0)
        expect(mounted.intrinsicWidth).toBe(0)
        expect(mounted.intrinsicHeight).toBe(0)
        expect(mounted.videoFrameVersion >= 0L).toBe(true)
        expect(mounted.estimatedNetworkSpeedRatio).toBe(1.0)
        expect(mounted.getRequiredSafeBufferSeconds()).toBe(0.0)
        expect(mounted.copyLatestVideoFrame()).toBeNull()

        // Exercise native callbacks wired by syncStateToNative()
        mounted.onTimeUpdate = { timeUpdates++ }
        mounted.onDurationChanged = { }
        mounted.onEnded = { endEvents++ }
        mounted.onBufferingChanged = { buffEvents++ }
        mounted.onBufferingStateChanged = { }
        mounted.onPlayingStateChanged = { playEvents++ }
        mounted.onBufferedRangesChanged = { }
        mounted.onTracksChanged = { tracksEvents++ }
        mounted.onError = { errEvents++ }
        mounted.onMediaReady = { }

        nativeImpl.seekTo(2.0)
        nativeImpl.updateDurationOverride(50.0)
        nativeImpl.pause()
        nativeImpl.play()
        nativeImpl.stepHeadlessPlaybackIfNeeded(60.0) // hits end
        nativeImpl.setSource("data:application/octet-stream;base64,AAAA") // fires onError
        obsDisp.dispose()
        mounted.dispose()
        MediaExtension.resetProvidersForTest()
    }

    it("covers AudioPlayer, VideoPlayerNativeImpl.DefaultImpls, and AudioPlayerNativeImpl.DefaultImpls", timeoutMs = 10_000L) {
        // DefaultImpls coverage
        val defVideo = MinimalVideoNativeDefaultImpl()
        defVideo.updateDurationOverride(10.0)
        expect(defVideo.getSelectedAudioTrackId()).toBe("a0")
        expect(defVideo.getSelectedSubtitleTrackId()).toBe("s0")
        defVideo.setOnPlayingStateChanged(null)
        defVideo.setOnBufferingStateChanged(null)
        defVideo.setOnBufferedRangesChanged(null)
        defVideo.setOnTracksChanged(null)
        defVideo.setPreloadMode(MediaPreloadMode.AUTO)
        expect(defVideo.getPreloadMode()).toBe(MediaPreloadMode.AUTO)
        defVideo.setAdaptivePreloadBufferingEnabled(true)
        expect(defVideo.isAdaptivePreloadBufferingEnabled()).toBe(true)
        expect(defVideo.getBufferedRanges()).toEqual(emptyList<Pair<Double, Double>>())
        expect(defVideo.getEstimatedNetworkSpeedRatio()).toBe(1.0)
        expect(defVideo.getRequiredSafeBufferSeconds()).toBe(0.0)
        defVideo.setAntialiasing(true)
        expect(defVideo.isAntialiasing()).toBe(true)
        defVideo.setOnMediaReady(null)
        expect(defVideo.isMediaReady()).toBe(false)
        expect(defVideo.getPresentedFrameCount()).toBe(0L)
        defVideo.setOnBeforeFramePresent(null)
        defVideo.setInternalSubtitlesEnabled(true)
        expect(defVideo.isInternalSubtitlesEnabled()).toBe(true)
        defVideo.setKeepScreenOn(true)
        expect(defVideo.isKeepScreenOn()).toBe(true)
        defVideo.setLoop(false)
        expect(defVideo.isLoop()).toBe(false)
        defVideo.enableOffscreenFrameCapture(false)
        expect(defVideo.copyLatestVideoFrame()).toBeNull()
        expect(defVideo.videoFrameVersion).toBe(0L)
        expect(defVideo.getNaturalVideoWidth()).toBe(0)
        expect(defVideo.getNaturalVideoHeight()).toBe(0)
        defVideo.stepHeadlessPlaybackIfNeeded(0.1)

        val defAudio = PureDefaultAudioNativeImpl()
        defAudio.setOnDurationChanged(null)
        defAudio.setOnBufferedRangesChanged(null)
        defAudio.setOnPlayingStateChanged(null)
        defAudio.setPreloadMode(MediaPreloadMode.NONE)
        expect(defAudio.getPreloadMode()).toBe(MediaPreloadMode.AUTO)
        defAudio.setAdaptivePreloadBufferingEnabled(false)
        expect(defAudio.isAdaptivePreloadBufferingEnabled()).toBe(true)
        defAudio.setKeepScreenOn(false)
        expect(defAudio.isKeepScreenOn()).toBe(true)
        expect(defAudio.getBufferedRanges()).toEqual(emptyList<Pair<Double, Double>>())
        expect(defAudio.getEstimatedNetworkSpeedRatio()).toBe(1.0)
        expect(defAudio.getRequiredSafeBufferSeconds()).toBe(0.0)
        defAudio.setOnMediaReady(null)
        expect(defAudio.isMediaReady()).toBe(false)

        // AudioPlayer without native
        val noNativeAudio = AudioPlayer()
        expect(noNativeAudio.awaitMediaReady(timeoutMs = 20L)).toBe(false)
        noNativeAudio.setSource("https://example.com/a.mp3", MediaSourceOptions(durationOverrideSeconds = 30.0))
        expect(noNativeAudio.awaitMediaReady(timeoutMs = 50L)).toBe(true)
        noNativeAudio.playbackSpeed = 1.5f
        noNativeAudio.isMuted = true
        noNativeAudio.skipDelta(5.0)
        noNativeAudio.setBufferingState(true)
        expect(noNativeAudio.isBuffering).toBe(true)
        noNativeAudio.togglePlayPause()
        noNativeAudio.togglePlayPause()
        noNativeAudio.dispose()

        // AudioPlayer with fake native implementation
        var nativeInst: MinimalAudioNativeDefaultImpl? = null
        MediaExtension.registerProviders(audioPlayer = {
            MinimalAudioNativeDefaultImpl().also { nativeInst = it }
        })
        val audio = AudioPlayer("https://example.com/b.mp3")
        var ended = 0
        var errs = 0
        audio.onEnded = { ended++ }
        audio.onError = { errs++ }
        audio.onMediaReady = { }
        audio.onTimeUpdate = { }
        audio.onDurationChanged = { }
        audio.onBufferedRangesChanged = { }
        audio.onPlayingStateChanged = { }
        val obs = audio.addStateChangeObserver { }

        nativeInst!!.onReadyCb?.invoke()
        nativeInst!!.onDurCb?.invoke(45.0)
        nativeInst!!.onTimeCb?.invoke(12.0)
        nativeInst!!.onBufCb?.invoke(listOf(0.0 to 25.0))
        nativeInst!!.onPlayingCb?.invoke(true)
        expect(audio.isMediaReady).toBe(true)
        expect(audio.bufferedEndSeconds).toBe(25.0)
        nativeInst!!.onEndedCb?.invoke()
        expect(ended).toBe(1)
        nativeInst!!.onErrCb?.invoke("decode err")
        expect(errs).toBe(1)
        obs.dispose()
        audio.dispose()
    }

    it("covers MediaHeadlessBufferPlayer edge cases, MediaWavDecoder formats, AudioPcmFftAnalyzer, and AudioAnalyzer", timeoutMs = 10_000L) {
        // MediaWavDecoder across 8-bit, 24-bit, 32-bit PCM, 32-bit & 64-bit float, and extensible
        val wav8 = makeTestWav(1, 2, 22050, 8, 128)
        val wav24 = makeTestWav(1, 1, 44100, 24, 128)
        val wav32 = makeTestWav(1, 1, 44100, 32, 128)
        val wavF32 = makeTestWav(3, 1, 48000, 32, 128)
        val wavF64 = makeTestWav(3, 1, 48000, 64, 128)
        val wavExt = makeTestWav(1, 1, 44100, 16, 128, extensible = true)
        for (bytes in listOf(wav8, wav24, wav32, wavF32, wavF64, wavExt)) {
            val decoded = MediaWavDecoder.decode(bytes)
            expect(decoded).toBeNotNull()
            expect(decoded!!.monoSamples.size).toBe(128)
        }
        expect(MediaWavDecoder.decode(byteArrayOf(1, 2, 3))).toBeNull()
        expect(MediaWavDecoder.decode("RIFF\u0000\u0000\u0000\u0000WAVE".encodeToByteArray())).toBeNull()

        // MediaHeadlessBufferPlayer error paths and input callbacks
        val bufPlayer = MediaHeadlessBufferPlayer()
        val errors = mutableListOf<String>()
        bufPlayer.setOnError { errors.add(it) }
        bufPlayer.setSource("data:bad_url")
        bufPlayer.setSource("data:application/octet-stream;base64,AAAA")
        bufPlayer.setSource("/nonexistent/missing/video.mp4")
        expect(errors.size).toBe(3)
        bufPlayer.setClass(" a b ")
        bufPlayer.addClass("c")
        expect(bufPlayer.hasClass("b")).toBe(true)
        bufPlayer.removeClass("b")
        expect(bufPlayer.getClass()).toBe("a c")
        bufPlayer.setVisible(false)
        expect(bufPlayer.isVisible()).toBe(false)
        bufPlayer.setOnClick(null)
        bufPlayer.setOnDoubleClick(null)
        bufPlayer.setOnContextMenu(null)
        bufPlayer.setOnPointerDown(null)
        bufPlayer.setOnPointerMove(null)
        bufPlayer.setOnPointerUp(null)
        bufPlayer.setOnWheel(null)
        bufPlayer.setOnKeyDown(null)
        bufPlayer.setOnKeyUp(null)
        bufPlayer.applyComputedStyle(ComputedStyle())
        bufPlayer.getBounds()
        bufPlayer.dispose()

        // AudioAnalyzer & AudioPcmFftAnalyzer & HeadlessDspAudioAnalyzerNativeImpl
        val analyzer = AudioAnalyzer(512)
        analyzer.smoothingTimeConstant = 0.5f
        analyzer.minDecibels = -90f
        analyzer.maxDecibels = -10f
        expect(analyzer.smoothingTimeConstant).toBe(0.5f)
        expect(analyzer.minDecibels).toBe(-90f)
        expect(analyzer.maxDecibels).toBe(-10f)
        analyzer.config = AudioAnalyzerConfig(fftSize = AudioFftSize.FFT_256)
        expect(analyzer.fftSize).toBe(256)
        expect(analyzer.frequencyBinCount).toBe(128)

        val stereoFloats = FloatArray(1024) { i ->
            if (i == 0) Float.NaN else if (i == 1) Float.POSITIVE_INFINITY else sin(2.0 * PI * 440.0 * (i / 2) / 44100.0).toFloat()
        }
        analyzer.pushPcmSamples(stereoFloats, channels = 2)
        val pcmBig = ByteArray(256 * 12) { i -> ((i * 29) and 0x7F).toByte() }
        analyzer.pushPcmS16Le(pcmBig, pcmBig.size, channels = 2, volumeScale = 1.0f)
        analyzer.pushPcmS16Le(pcmBig, 0, channels = 1, volumeScale = 1.0f)

        val bTime = ByteArray(512)
        val fTime = FloatArray(512)
        val bFreq = ByteArray(256)
        val fFreq = FloatArray(256)
        analyzer.getByteTimeDomainData(bTime)
        analyzer.getFloatTimeDomainData(fTime)
        analyzer.getByteFrequencyData(bFreq)
        analyzer.getFloatFrequencyData(fFreq)
        expect(analyzer.computeEnergyBands().overallRms > 0f).toBe(true)

        val dsp = AudioPcmFftAnalyzer(AudioAnalyzerConfig(fftSize = AudioFftSize.FFT_256))
        expect(dsp.computeEnergyBands().overallRms).toBe(0f)
        dsp.pushPcmFloatMonoOrStereo(FloatArray(256) { 0.8f * sin(2.0 * PI * 100.0 * it / 44100.0).toFloat() }, channels = 1)
        expect(dsp.computeEnergyBands().overallRms > 0f).toBe(true)
        dsp.reset()
        expect(dsp.computeEnergyBands().overallRms).toBe(0f)
        analyzer.dispose()
    }

    it("covers VlcPlatformCapabilities, MediaNotification, Codec/Container Companions, SeekBar, ExpandingVolumeSlider, and MediaExtension", timeoutMs = 10_000L) {
        // VlcPlatformCapabilities across all OSes
        for (os in VlcDesktopOsKind.entries) {
            expect(VlcPlatformCapabilities.supportedHardwareDecodeModes(os).isNotEmpty()).toBe(true)
            expect(VlcPlatformCapabilities.supportedVideoRenderers(os).isNotEmpty()).toBe(true)
            VlcPlatformCapabilities.preferredAudioOutputNames(os)
        }
        expect(VlcPlatformCapabilities.isNonInteractiveAudioOutput("adummy")).toBe(true)
        expect(VlcPlatformCapabilities.isNonInteractiveAudioOutput("wasapi")).toBe(false)
        expect(VlcPlatformCapabilities.isWindowVoutMode(VlcVideoRendererMode.DIRECT3D11)).toBe(true)
        expect(VlcPlatformCapabilities.isWindowVoutMode(VlcVideoRendererMode.RV32)).toBe(false)

        val devices = VlcPlatformCapabilities.resolveDefaultAudioOutputDevices(
            os = VlcDesktopOsKind.WINDOWS,
            moduleNames = listOf("adummy", "wasapi", "custom"),
            fetchDevices = { mod ->
                if (mod == "wasapi") listOf(VlcAudioOutputDevice("dev1", "Speakers")) else emptyList()
            }
        )
        expect(devices.size).toBe(1)

        val cfg = VlcConfiguration(
            audioOutputModule = "wasapi",
            audioOutputDeviceId = "dev1",
            videoRenderer = VlcVideoRendererMode.OPENGL,
            hardwareDecode = VlcHardwareDecodeMode.D3D11VA,
            deinterlaceMode = VlcDeinterlaceMode.BLEND,
            spdifPassthrough = true,
            networkCachingMs = 500,
            fileCachingMs = 200
        )
        val merged = VlcPlatformCapabilities.mergeLibVlcArgs(
            baseArgs = listOf("--quiet", "--no-spdif", "--vout=dummy"),
            config = cfg,
            includeVideoOptions = true,
            allowWindowVoutFlag = true
        )
        expect(merged.contains("--spdif")).toBe(true)
        expect(merged.contains("--vout=gl")).toBe(true)
        expect(merged.contains("--deinterlace=-1")).toBe(true)
        val mediaOpts = VlcPlatformCapabilities.buildMediaOptions(
            config = cfg,
            seekOffsetSeconds = 12.0,
            includeVideoOptions = true,
            allowWindowVoutOption = true,
            includeHttpReconnect = true
        )
        expect(mediaOpts.contains(":start-time=12.0")).toBe(true)
        expect(mediaOpts.contains(":http-reconnect")).toBe(true)

        // VideoCodec, AudioCodec, MediaContainer companions
        expect(VideoCodec.fromWireName("")).toBeNull()
        expect(VideoCodec.fromWireName("avc1.640028")).toBe(VideoCodec.H264)
        expect(VideoCodec.fromWireName("hev1.1.6.L93.B0")).toBe(VideoCodec.HEVC)
        expect(VideoCodec.fromWireName("vp08")).toBe(VideoCodec.VP8)
        expect(VideoCodec.fromWireName("vp09.00.10.08")).toBe(VideoCodec.VP9)
        expect(VideoCodec.fromWireName("av01.0.05M.08")).toBe(VideoCodec.AV1)
        expect(VideoCodec.fromWireName("vvc1.1")).toBe(VideoCodec.VVC)
        expect(VideoCodec.fromWireName("mp4v.20")).toBe(VideoCodec.MPEG4)
        expect(VideoCodec.fromWireName("unknown_vc")).toBeNull()

        expect(AudioCodec.fromWireName("")).toBeNull()
        expect(AudioCodec.fromWireName("mp4a.40.2")).toBe(AudioCodec.AAC)
        expect(AudioCodec.fromWireName("pcm_s16le")).toBe(AudioCodec.PCM)
        expect(AudioCodec.fromWireName("adpcm_ima")).toBe(AudioCodec.ADPCM)
        expect(AudioCodec.fromWireName("ec-3")).toBe(AudioCodec.EAC3)
        expect(AudioCodec.fromWireName("ac-3")).toBe(AudioCodec.AC3)
        expect(AudioCodec.fromWireName("ac-4")).toBe(AudioCodec.AC4)
        expect(AudioCodec.fromWireName("dts-hd")).toBe(AudioCodec.DTS_HD)
        expect(AudioCodec.fromWireName("unknown_ac")).toBeNull()

        expect(MediaContainer.fromWireNameOrExtension(".matroska")).toBe(MediaContainer.MKV)
        expect(MediaContainer.fromWireNameOrExtension("m3u8")).toBe(MediaContainer.HLS)
        expect(MediaContainer.fromWireNameOrExtension("unknown")).toBeNull()

        // MediaNotification
        val notif = MediaNotification()
        var np = 0
        var npa = 0
        var nt = 0
        var nn = 0
        var npr = 0
        var nst = 0
        var na = 0
        notif.configureChannel("ch1", "Channel 1", "Desc")
        notif.updateMetadata(MediaSessionMetadata("Song", "Artist"), durationSeconds = 100.0)
        notif.updatePlaybackState(isPlaying = true, isBuffering = false, positionSeconds = 10.0, durationSeconds = 100.0)
        notif.setActions(listOf(MediaNotificationAction("a_play", "Play", standardAction = MediaControlAction.PLAY)))
        notif.setCallbacks(
            onPlay = { np++ },
            onPause = { npa++ },
            onTogglePlayPause = { nt++ },
            onNext = { nn++ },
            onPrevious = { npr++ },
            onStop = { nst++ },
            onSeekTo = { },
            onAction = { na++ }
        )
        notif.show(2002)
        expect(notif.isShowing).toBe(true)
        notif.triggerAction("a_play")
        notif.triggerAction("pause")
        notif.triggerAction("play_pause")
        notif.triggerAction("next")
        notif.triggerAction("previous")
        notif.triggerAction("stop")
        notif.triggerAction("custom_btn")
        expect(np).toBe(1)
        expect(npa).toBe(1)
        expect(nt).toBe(1)
        expect(nn).toBe(1)
        expect(npr).toBe(1)
        expect(nst).toBe(1)
        expect(na).toBe(7)
        notif.markForegroundAttached(3003)
        expect(notif.activeNotificationId).toBe(3003)
        notif.cancel()
        expect(notif.isShowing).toBe(false)
        notif.dispose()

        // SeekBar and ExpandingVolumeSlider drag/hover/expansion coverage
        val seekBar = SeekBar(value = 10.0, min = 0.0, max = 100.0, step = 1.0)
        var seekCommits = 0
        seekBar.onSeekCommit = { seekCommits++ }
        seekBar.notifyTrackHover(0.5, isOverKnob = false)
        seekBar.notifyTrackHoverExit()
        seekBar.beginKnobDrag(0.2)
        seekBar.updateKnobDrag(0.5)
        seekBar.endKnobDrag(commit = true)
        expect(seekCommits).toBe(1)
        seekBar.beginKnobDrag(0.3)
        seekBar.endKnobDrag(commit = false)
        expect(seekCommits).toBe(1)
        seekBar.updateProgressAndBuffer(25.0, 200.0, bufferedEndValue = 50.0)
        expect(seekBar.playedFraction > 0f).toBe(true)
        expect(seekBar.bufferedFraction > 0f).toBe(true)

        val boundVideo = VideoPlayer()
        boundVideo.setSource("https://example.com/bind.mp4", MediaSourceOptions(durationOverrideSeconds = 100.0))
        val seekDisp = seekBar.bindTo(boundVideo)
        val volSlider = ExpandingVolumeSlider(value = 50.0, muted = false)
        val volDisp = volSlider.bindTo(boundVideo)
        seekBar.beginKnobDrag(0.2)
        seekBar.updateKnobDrag(0.5)
        seekBar.endKnobDrag(commit = true)
        expect(abs(boundVideo.currentTimeSeconds - 50.0) < 1.0).toBe(true)
        volSlider.toggleMute()
        expect(boundVideo.isMuted).toBe(true)
        seekDisp.dispose()
        volDisp.dispose()
        boundVideo.dispose()
        seekBar.dispose()

        volSlider.alwaysExpanded = true
        expect(volSlider.isExpanded).toBe(true)
        expect(volSlider.expansionProgress).toBe(1f)
        expect(volSlider.currentSliderWidthPx >= 48).toBe(true)
        volSlider.compactPopupMode = true
        expect(volSlider.isExpanded).toBe(false)
        volSlider.compactPopupMode = false
        volSlider.setExpanded(true)
        volSlider.beginScrub()
        expect(volSlider.isScrubbing).toBe(true)
        volSlider.endScrub()
        volSlider.toggleMute()
        expect(volSlider.isMuted).toBe(false)
        volSlider.volume = 0.25f
        expect(abs(volSlider.volume - 0.25f) < 0.02f).toBe(true)

        // MediaPlayerSettingsSchemaFactory conversions and schema targets
        val audioOnlySchema = MediaPlayerSettingsSchemaFactory.buildVlcSettingsSchema(MediaPlayerSettingsTarget.AUDIO)
        expect("videoRenderer" !in audioOnlySchema.fieldsByKey).toBe(true)
        val parsedCfg = MediaPlayerSettingsSchemaFactory.fromValueMap(
            mapOf(
                "audioOutputModule" to "wasapi",
                "audioOutputDeviceId" to "dev1",
                "videoRenderer" to "opengl",
                "hardwareDecode" to "none",
                "deinterlaceMode" to "blend",
                "spdifPassthrough" to "true",
                "networkCachingMs" to "999999",
                "fileCachingMs" to 250
            )
        )
        expect(parsedCfg.networkCachingMs).toBe(60000)
        expect(parsedCfg.fileCachingMs).toBe(250)
        expect(parsedCfg.spdifPassthrough).toBe(true)
        val backMap = MediaPlayerSettingsSchemaFactory.toValueMap(parsedCfg)
        expect(backMap["audioOutputModule"]).toBe("wasapi")

        // MediaExtension provider registration, config, resolver, and stylesheet
        MediaExtension.ensureStyleSheetRegistered()
        MediaExtension.registerMediaSourceResolver { url, opts ->
            ResolvedMediaSource(url.trim(), opts)
        }
        expect(MediaExtension.resolveMediaSource("  https://x.mp4 ", MediaSourceOptions()).resolvedUrl).toBe("https://x.mp4")
        var detachedCount = 0
        val handler = object : VlcBackendConfigHandler {
            override fun onVlcConfigurationChanged(configuration: VlcConfiguration) {}
            override fun listAudioOutputModules(): List<VlcAudioOutputModule> = emptyList()
            override fun listAudioOutputDevices(audioOutputModule: String): List<VlcAudioOutputDevice> = emptyList()
            override fun listSupportedHardwareDecodeModes(): List<VlcHardwareDecodeMode> = emptyList()
            override fun listSupportedVideoRenderers(): List<VlcVideoRendererMode> = emptyList()
            override fun onDetached() { detachedCount++ }
        }
        MediaExtension.registerVlcConfigHandler(handler)
        expect(MediaExtension.supportsVlcConfiguration).toBe(true)
        MediaExtension.vlcConfiguration = VlcConfiguration(networkCachingMs = -5, fileCachingMs = -10)
        expect(MediaExtension.vlcConfiguration.networkCachingMs).toBe(0)
        expect(MediaExtension.vlcConfiguration.fileCachingMs).toBe(0)
        MediaExtension.registerVlcConfigHandler(null)
        expect(detachedCount).toBe(1)
        expect(MediaExtension.listVlcAudioOutputModules().isEmpty()).toBe(true)
        expect(MediaExtension.listVlcAudioOutputDevices().isEmpty()).toBe(true)
        expect(MediaExtension.listSupportedVlcHardwareDecodeModes().isEmpty()).toBe(true)
        expect(MediaExtension.listSupportedVlcVideoRenderers().isEmpty()).toBe(true)
        expect(MediaExtension.getPlayerSettingsValues().isEmpty()).toBe(true)
        MediaExtension.applyPlayerSettingsValues(emptyMap())
        expect(MediaExtension.supportsAudioTrackSelection()).toBe(false)
        expect(MediaExtension.supportsSubtitleTrackSelection()).toBe(false)
        expect(MediaExtension.getMediaCapabilities().videoCodecs.isEmpty()).toBe(true)
        expect(MediaExtension.isVideoCodecSupported(VideoCodec.H264)).toBe(false)
        expect(MediaExtension.getSupportedVideoCodecs().isEmpty()).toBe(true)

        // normalizeLocalMediaPath edge cases
        expect(normalizeLocalMediaPath("")).toBeNull()
        expect(normalizeLocalMediaPath("https://example.com/a.mp4")).toBeNull()
        expect(normalizeLocalMediaPath("data:audio/wav;base64,AA==")).toBeNull()
        expect(normalizeLocalMediaPath("blob:https://example.com/1")).toBeNull()
        expect(normalizeLocalMediaPath("file:///C:/media/my%20video.mp4")).toBe("C:/media/my video.mp4")
        expect(normalizeLocalMediaPath("file://localhost/tmp/test%2B1.wav")).toBe("/tmp/test+1.wav")
        expect(normalizeLocalMediaPath("relative/path.mp4")).toBe("relative/path.mp4")
    }
}
