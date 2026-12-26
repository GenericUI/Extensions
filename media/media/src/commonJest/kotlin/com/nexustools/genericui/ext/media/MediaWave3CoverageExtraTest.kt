package com.nexustools.genericui.ext.media

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.AudioPcmFftAnalyzer
import com.nexustools.genericui.component.media.ExpandingVolumeSlider
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.component.media.MediaTrackInfo
import com.nexustools.genericui.component.media.SeekBar
import com.nexustools.genericui.component.media.SubtitleTrackInfo
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.component.system.MediaNotification
import com.nexustools.genericui.component.system.MediaSessionMetadata
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerDragManager
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.geometry.Rect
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
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

private class W3MediaStubFactory(
    private val customVideoImpl: VideoPlayerNativeImpl<*>? = null
) : NativeFactory {
    private fun unsupported(): Nothing = throw UnsupportedOperationException("W3 stub factory")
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
    override fun createSelect(editable: Boolean): SelectNativeImpl<*> = unsupported()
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
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = unsupported()
    override fun createExtensionNativeImpl(component: com.nexustools.genericui.core.AbstractComponent): NativeImpl<*>? =
        if (component is VideoPlayer) customVideoImpl else null
}

private class W3BareVideoNativeImpl : VideoPlayerNativeImpl<Any?> {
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
    override fun getAudioTracks(): List<MediaTrackInfo> = emptyList()
    override fun selectAudioTrack(trackId: String): Boolean = false
    override fun getSubtitleTracks(): List<SubtitleTrackInfo> = emptyList()
    override fun addExternalSubtitleTrack(label: String, language: String, vttOrSrtUrl: String) {}
    override fun selectSubtitleTrack(trackId: String?): Boolean = false
    override fun attachAudioAnalyzer(analyzer: AudioAnalyzer?) {}
    override fun setOnTimeUpdate(listener: ((Double) -> Unit)?) {}
    override fun setOnDurationChanged(listener: ((Double) -> Unit)?) {}
    override fun setOnEnded(listener: (() -> Unit)?) {}
    override fun setOnBufferingChanged(listener: ((Boolean) -> Unit)?) {}
    override fun setOnError(listener: ((String) -> Unit)?) {}
}

private class W3BareAudioNativeImpl : AudioPlayerNativeImpl {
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
    override fun setOnDurationChanged(listener: ((Double) -> Unit)?) {}
    override fun setOnEnded(listener: (() -> Unit)?) {}
    override fun setOnError(listener: ((String) -> Unit)?) {}
    override fun dispose() {}
}

private class W3MountableVideoPlayer(
    private val factory: NativeFactory
) : VideoPlayer() {
    override fun resolveActiveFactory(): NativeFactory = factory
}

@JestSuite
val mediaWave3CoverageExtraSuite: JestSuiteNode = jestSuite("MediaWave3CoverageExtraTest") {

    it("covers VideoFrameStallDetector full state machine, cooldowns, exhausted, and healthy reset", timeoutMs = 10_000L) {
        val det = VideoFrameStallDetector(
            stallDurationMs = 100L,
            minAudioAdvanceSec = 0.5,
            recoveryCooldownMs = 200L,
            healthyResetDurationMs = 150L,
            maxRecoveryAttempts = 2
        )
        expect(det.stallDurationMs).toBe(100L)
        expect(det.minAudioAdvanceSec).toBe(0.5)
        expect(det.recoveryCooldownMs).toBe(200L)
        expect(det.healthyResetDurationMs).toBe(150L)
        expect(det.maxRecoveryAttempts).toBe(2)

        // Inactive guards
        expect(det.evaluate(0L, 0.0, isPlaying = false, isBuffering = false, hasVideoTrack = true)).toBe(VideoFrameStallAction.NONE)
        expect(det.evaluate(0L, 0.0, isPlaying = true, isBuffering = true, hasVideoTrack = true)).toBe(VideoFrameStallAction.NONE)
        expect(det.evaluate(0L, 0.0, isPlaying = true, isBuffering = false, hasVideoTrack = false)).toBe(VideoFrameStallAction.NONE)

        // First active evaluation starts grace window -> NONE
        expect(det.evaluate(1000L, 1.0, isPlaying = true, isBuffering = false, hasVideoTrack = true)).toBe(VideoFrameStallAction.NONE)
        // Before stallDurationMs -> NONE
        expect(det.evaluate(1050L, 2.0, isPlaying = true, isBuffering = false, hasVideoTrack = true)).toBe(VideoFrameStallAction.NONE)
        // After stallDurationMs with audio advance -> STAGE_1_FLUSH
        expect(det.evaluate(1200L, 2.0, isPlaying = true, isBuffering = false, hasVideoTrack = true)).toBe(VideoFrameStallAction.STAGE_1_FLUSH)
        expect(det.recoveryAttempts).toBe(1)
        // Within cooldown -> NONE
        expect(det.evaluate(1300L, 2.5, isPlaying = true, isBuffering = false, hasVideoTrack = true)).toBe(VideoFrameStallAction.NONE)
        // Past cooldown -> STAGE_2_RECREATE
        expect(det.evaluate(1450L, 3.0, isPlaying = true, isBuffering = false, hasVideoTrack = true)).toBe(VideoFrameStallAction.STAGE_2_RECREATE)
        expect(det.recoveryAttempts).toBe(2)
        // Past cooldown & max attempts -> EXHAUSTED once, then NONE
        expect(det.evaluate(1700L, 3.5, isPlaying = true, isBuffering = false, hasVideoTrack = true)).toBe(VideoFrameStallAction.EXHAUSTED)
        expect(det.evaluate(2000L, 4.0, isPlaying = true, isBuffering = false, hasVideoTrack = true)).toBe(VideoFrameStallAction.NONE)

        // Healthy frames reset recoveryAttempts
        det.onVideoFramePresented(2100L, 4.1)
        det.onVideoFramePresented(2300L, 4.3)
        expect(det.recoveryAttempts).toBe(0)

        det.onPlaybackPaused()
        det.onPlaybackResumed(2400L, 4.3)
        det.reset()
        expect(det.recoveryAttempts).toBe(0)
    }

    it("covers AudioPcmFftAnalyzer default constructors, default args, and idle decay", timeoutMs = 15_000L) {
        val analyzer = AudioPcmFftAnalyzer()
        val s16 = ByteArray(1024) { i -> ((i * 23) and 0x7F).toByte() }
        analyzer.pushPcmS16Le(s16)
        val flts = FloatArray(512) { i -> sin(2.0 * PI * 440.0 * i / 44100.0).toFloat() }
        analyzer.pushPcmFloatMonoOrStereo(flts)
        expect(analyzer.lastSampleTimestampMs >= 0L).toBe(true)

        // Wait past 300ms idle threshold to exercise applyIdleDecayIfNeeded()
        delay(340)
        val byteTime = ByteArray(512)
        analyzer.getByteTimeDomainData(byteTime)
        // Immediate second call exercises < 16ms decay throttle
        analyzer.getByteTimeDomainData(byteTime)
        delay(25)
        analyzer.getByteTimeDomainData(byteTime)
    }

    it("covers SeekBar, ExpandingVolumeSlider, MediaNotification, and VideoPlayerNativeImpl/AudioPlayerNativeImpl defaults", timeoutMs = 15_000L) {
        val prevFactory = GenericUI.activeFactory
        val prevNotifFactory = MediaExtension.mediaNotificationFactory
        MediaExtension.resetProvidersForTest()
        try {
            // SeekBar pointer hover, knob hover, leave, and drag session callbacks
            val sb = SeekBar()
            var hoveredFrac = -1.0
            var hoverOverKnob = false
            var hoverExited = false
            sb.onTrackHoverMove = { frac, over -> hoveredFrac = frac; hoverOverKnob = over }
            sb.onTrackHoverExit = { hoverExited = true }

            sb.onPointerMove?.invoke(PointerEvent(x = 50f, y = 4f))
            expect(hoveredFrac >= 0.0).toBe(true)
            sb.mediaTrackButton().onPointerMove?.invoke(PointerEvent(x = 80f, y = 4f))
            sb.mediaKnobButton().onPointerMove?.invoke(PointerEvent(x = 5f, y = 4f))
            expect(hoverOverKnob).toBe(true)
            sb.onPointerLeave?.invoke(PointerEvent())
            expect(hoverExited).toBe(true)

            sb.beginKnobDrag(0.25, PointerEvent(x = 50f, y = 4f))
            PointerDragManager.notifyGlobalPointerMove(PointerEvent(x = 120f, y = 4f))
            sb.updateKnobDrag(0.6)
            PointerDragManager.notifyGlobalPointerUp(PointerEvent(x = 140f, y = 4f))
            sb.endKnobDrag(commit = true)
            sb.dispose()

            // ExpandingVolumeSlider defaults, compact click, mute toggle, bindTo player callbacks
            val vol = ExpandingVolumeSlider()
            var volChangedCount = 0
            var muteToggledCount = 0
            var expandedChangedCount = 0
            vol.onValueChanged = { volChangedCount++ }
            vol.onMuteToggle = { muteToggledCount++ }
            vol.onExpandedChanged = { expandedChangedCount++ }
            vol.value = 50.0
            vol.value = 50.0
            vol.value = 0.0
            vol.setExpanded(true, animate = false)
            vol.setExpanded(true, animate = false)
            expect(expandedChangedCount >= 1).toBe(true)

            vol.internalMuteButton().onClick?.invoke()
            expect(muteToggledCount >= 1).toBe(true)

            var compactClicked = false
            vol.compactPopupMode = true
            vol.onCompactButtonClick = { compactClicked = true }
            vol.internalMuteButton().onClick?.invoke()
            expect(compactClicked).toBe(true)

            val vp = VideoPlayer()
            val bindDisp = vol.bindTo(vp)
            vol.onVolumeChanged?.invoke(0.4f)
            vol.onMuteToggle?.invoke(true)
            expect(vp.isMuted).toBe(true)
            bindDisp.dispose()

            // MediaNotification getters & default-arg calls
            val notif = MediaNotification()
            notif.setCallbacks()
            expect(notif.onPlay).toBeNull()
            expect(notif.onPause).toBeNull()
            expect(notif.onTogglePlayPause).toBeNull()
            expect(notif.onNext).toBeNull()
            expect(notif.onPrevious).toBeNull()
            expect(notif.onStop).toBeNull()
            expect(notif.onSeekTo).toBeNull()
            expect(notif.onAction).toBeNull()
            notif.updateMetadata(MediaSessionMetadata(title = "T"))
            notif.show()
            expect(notif.internalNativeImpl()).toBeNull()
            notif.cancel()

            // MediaExtension audio analyzer default & missing audio player throw
            val defaultAnalyzer = MediaExtension.createAudioAnalyzerNative()
            defaultAnalyzer.dispose()
            MediaExtension.mediaNotificationFactory = null
            expect(MediaExtension.mediaNotificationFactory).toBeNull()
            var audioMissingThrew = false
            try {
                MediaExtension.createAudioPlayerNativeOrFallback()
            } catch (_: com.nexustools.genericui.exception.UnsupportedBackendCapabilityException) {
                audioMissingThrew = true
            }
            expect(audioMissingThrew).toBe(true)

            // VideoPlayerNativeImpl & AudioPlayerNativeImpl DefaultImpls
            val bareVideo = W3BareVideoNativeImpl()
            bareVideo.setSource("https://example.com/v.mp4")
            bareVideo.updateDurationOverride(5.0)
            bareVideo.setPreloadMode(MediaPreloadMode.AUTO)
            bareVideo.setAdaptivePreloadBufferingEnabled(true)
            bareVideo.setKeepScreenOn(true)
            bareVideo.setAntialiasing(true)
            bareVideo.setInternalSubtitlesEnabled(true)
            bareVideo.enableOffscreenFrameCapture(false)
            bareVideo.stepHeadlessPlaybackIfNeeded(0.016)
            bareVideo.setOnPlayingStateChanged {}
            bareVideo.setOnBufferingStateChanged {}
            bareVideo.setOnBufferedRangesChanged {}
            bareVideo.setOnTracksChanged {}
            bareVideo.setOnMediaReady {}
            bareVideo.setOnBeforeFramePresent { _, _ -> }
            bareVideo.isMediaReady()
            bareVideo.getBufferedRanges()
            bareVideo.getNaturalVideoWidth()
            bareVideo.getNaturalVideoHeight()
            bareVideo.videoFrameVersion
            bareVideo.copyLatestVideoFrame()
            bareVideo.dispose()

            val bareAudio = W3BareAudioNativeImpl()
            bareAudio.setSource("https://example.com/a.mp3")
            bareAudio.setPreloadMode(MediaPreloadMode.AUTO)
            bareAudio.setAdaptivePreloadBufferingEnabled(true)
            bareAudio.setKeepScreenOn(true)
            bareAudio.setOnPlayingStateChanged {}
            bareAudio.setOnBufferedRangesChanged {}
            bareAudio.setOnMediaReady {}
            bareAudio.isMediaReady()
            bareAudio.getBufferedRanges()
            bareAudio.dispose()

            // Mount VideoPlayer with pre-populated state & headless delegate to exercise syncStateToNative & callbacks
            val headlessDelegate = MediaHeadlessBufferPlayer()
            val stubFactory = W3MediaStubFactory(headlessDelegate)
            GenericUI.initialize(stubFactory)
            val mountable = W3MountableVideoPlayer(stubFactory)
            mountable.preloadMode = MediaPreloadMode.METADATA
            mountable.adaptivePreloadBufferingEnabled = false
            mountable.keepScreenOn = false
            mountable.antialiasing = false
            mountable.volume = 0.7f
            mountable.isMuted = true
            mountable.playbackSpeed = 1.5f
            mountable.resizeMode = VideoResizeMode.FILL
            mountable.loop = false
            mountable.enableOffscreenFrameCapture(true)
            mountable.addExternalSubtitleTrack("EN", "en", DataUrlCodec.encodeUtf8Text("WEBVTT\n\n00:00:00.000 --> 00:00:01.000\nHi\n", "text/vtt"))
            mountable.selectSubtitleTrack("sub-0")
            expect(mountable.getSelectedSubtitleTrackId()).toEqual("sub-0")
            mountable.selectSubtitleTrack(null)
            expect(mountable.getSelectedSubtitleTrackId()).toBeNull()
            mountable.selectSubtitleTrack("sub-0")
            mountable.ensureNativeImpl()
            expect(mountable.getSelectedSubtitleTrackId()).toEqual("sub-0")
            mountable.notifyBeforeFramePresent(1L)

            val wavBytes = ByteArray(44 + 256).apply {
                "RIFF".forEachIndexed { i, c -> this[i] = c.code.toByte() }
                "WAVE".forEachIndexed { i, c -> this[8 + i] = c.code.toByte() }
                "fmt ".forEachIndexed { i, c -> this[12 + i] = c.code.toByte() }
                this[16] = 16; this[20] = 1; this[22] = 1
                this[24] = 0x44; this[25] = 0xAC.toByte()
                this[32] = 2; this[34] = 16
                "data".forEachIndexed { i, c -> this[36 + i] = c.code.toByte() }
                this[41] = 1
            }
            val wavUrl = DataUrlCodec.encodeBytes(wavBytes, "audio/wav")
            mountable.setSource(wavUrl)
            mountable.play()
            headlessDelegate.stepHeadlessPlaybackIfNeeded(0.05)
            mountable.seekTo(0.001)
            mountable.pause()
            mountable.stop()
            mountable.dispose()
        } finally {
            PointerDragManager.cancelActiveDrag()
            MediaExtension.mediaNotificationFactory = prevNotifFactory
            MediaExtension.resetProvidersForTest()
            if (prevFactory != null) {
                GenericUI.initialize(prevFactory)
            } else {
                GenericUI.resetForTests()
            }
        }
    }
}
