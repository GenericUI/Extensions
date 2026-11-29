package com.nexustools.genericui.ext.pip.swing

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.MediaTrackInfo
import com.nexustools.genericui.component.media.SubtitleTrackInfo
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.core.UiTimerScheduler
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.pip.FragmentPipHelper
import com.nexustools.genericui.ext.pip.FragmentPipRegistry
import com.nexustools.genericui.ext.pip.PiPCompatible
import com.nexustools.genericui.ext.pip.PipAction
import com.nexustools.genericui.ext.pip.PipActionIcon
import com.nexustools.genericui.ext.pip.PipContentType
import com.nexustools.genericui.ext.pip.PipRegistry
import com.nexustools.genericui.ext.pip.PipSessionConfig
import com.nexustools.genericui.ext.pip.PlatformPipBootstrap
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.css.CssCornerRadii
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
import com.nexustools.genericui.nativeimpl.media.VideoPlayerNativeImpl
import com.nexustools.genericui.nativeimpl.navigation.BottomNavigationBarNativeImpl
import com.nexustools.genericui.nativeimpl.navigation.NavbarNativeImpl
import com.nexustools.genericui.nativeimpl.overlay.PopoverNativeImpl
import com.nexustools.genericui.nativeimpl.surface.StyledComponentNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ContextMenuNativeImpl
import com.nexustools.genericui.nativeimpl.shell.MenuBarNativeImpl
import com.nexustools.genericui.nativeimpl.shell.MenuItemNativeImpl
import com.nexustools.genericui.nativeimpl.shell.MenuNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.NotificationManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabContainerNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabNativeImpl
import com.nexustools.genericui.nativeimpl.typography.MarkdownViewNativeImpl
import com.nexustools.genericui.nativeimpl.typography.TextNativeImpl
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.WindowConfiguration
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private open class StubNativeImpl(
    override val componentClassPrefix: String
) : NativeImpl<Any> {
    override val nativeWidget: Any = Any()
    override var isDisposed: Boolean = false
    private var className: String = ""
    private var visible: Boolean = true
    private var enabled: Boolean = true
    private var tooltip: String? = null

    override fun dispose() { isDisposed = true }
    override fun setClass(className: String) { this.className = className }
    override fun getClass(): String = className
    override fun addClass(className: String) {
        val parts = this.className.split(" ").filter { it.isNotBlank() }.toMutableSet()
        parts.add(className)
        this.className = parts.joinToString(" ")
    }
    override fun removeClass(className: String) {
        val parts = this.className.split(" ").filter { it.isNotBlank() && it != className }
        this.className = parts.joinToString(" ")
    }
    override fun hasClass(className: String): Boolean =
        this.className.split(" ").any { it == className }
    override fun setVisible(visible: Boolean) { this.visible = visible }
    override fun isVisible(): Boolean = visible
    override fun setEnabled(enabled: Boolean) { this.enabled = enabled }
    override fun isEnabled(): Boolean = enabled
    override fun setTooltipText(tooltip: String?) { this.tooltip = tooltip }
    override fun getTooltipText(): String? = tooltip
    var testBounds: Rect = Rect.ZERO
    override fun getBounds(): Rect = testBounds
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
}
private class FakeContainerNativeImpl(prefix: String) : StubNativeImpl(prefix), ContainerNativeImpl<Any> {
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}
private class FakeStyledContainerNativeImpl(prefix: String) :
    StubNativeImpl(prefix), StyledContainerNativeImpl<Any> {
    private var visuals: StyledVisualSpec = StyledVisualSpec()
    override fun setStyledVisuals(visuals: StyledVisualSpec) { this.visuals = visuals }
    override fun getStyledVisuals(): StyledVisualSpec = visuals
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}
private class FakeTextNativeImpl(prefix: String) : StubNativeImpl(prefix), TextNativeImpl<Any> {
    private var value: String = ""
    private var maxLinesValue: Int? = null
    override fun setText(text: String) { value = text }
    override fun getText(): String = value
    override fun setMaxLines(maxLines: Int?) { maxLinesValue = maxLines }
    override fun getMaxLines(): Int? = maxLinesValue
}
private open class FakeButtonNativeImpl(prefix: String) : StubNativeImpl(prefix), ButtonNativeImpl<Any> {
    private var label: String = ""
    private var iconName: String? = null
    override fun setText(text: String) { label = text }
    override fun getText(): String = label
    override fun setIcon(icon: String?) { iconName = icon }
    override fun getIcon(): String? = iconName
}
private class FakeStyledButtonNativeImpl(prefix: String) :
    FakeButtonNativeImpl(prefix), StyledButtonNativeImpl<Any> {
    private var base: StyledVisualSpec = StyledVisualSpec()
    private var hover: StyledVisualSpec? = null
    private var focus: StyledVisualSpec? = null
    private var active: StyledVisualSpec? = null
    private var disabled: StyledVisualSpec? = null
    override fun setBaseVisuals(visuals: StyledVisualSpec) { base = visuals }
    override fun getBaseVisuals(): StyledVisualSpec = base
    override fun setHoverVisuals(visuals: StyledVisualSpec?) { hover = visuals }
    override fun getHoverVisuals(): StyledVisualSpec? = hover
    override fun setFocusVisuals(visuals: StyledVisualSpec?) { focus = visuals }
    override fun getFocusVisuals(): StyledVisualSpec? = focus
    override fun setActiveVisuals(visuals: StyledVisualSpec?) { active = visuals }
    override fun getActiveVisuals(): StyledVisualSpec? = active
    override fun setDisabledVisuals(visuals: StyledVisualSpec?) { disabled = visuals }
    override fun getDisabledVisuals(): StyledVisualSpec? = disabled
}
private class FakeStyledComponentNativeImpl(prefix: String) :
    StubNativeImpl(prefix), StyledComponentNativeImpl<Any> {
    private var visuals: StyledVisualSpec = StyledVisualSpec()
    private var hover: StyledVisualSpec? = null
    private var focus: StyledVisualSpec? = null
    private var active: StyledVisualSpec? = null
    private var disabled: StyledVisualSpec? = null
    override fun setStyledVisuals(visuals: StyledVisualSpec) { this.visuals = visuals }
    override fun getStyledVisuals(): StyledVisualSpec = visuals
    override fun setHoverVisuals(visuals: StyledVisualSpec?) { hover = visuals }
    override fun setFocusVisuals(visuals: StyledVisualSpec?) { focus = visuals }
    override fun setActiveVisuals(visuals: StyledVisualSpec?) { active = visuals }
    override fun setDisabledVisuals(visuals: StyledVisualSpec?) { disabled = visuals }
}
private class FakeSpinnerNativeImpl : StubNativeImpl("spinner"), SpinnerNativeImpl<Any> {
    override fun setGrowStyle(grow: Boolean) {}
    override fun setLabel(label: String?) {}
}
private class FakeImageNativeImpl : StubNativeImpl("image"), ImageNativeImpl<Any> {
    private var url: String? = null
    private var fit: ObjectFit = ObjectFit.CONTAIN
    override fun setSourceUrl(url: String?) { this.url = url }
    override fun getSourceUrl(): String? = url
    override fun setFallbackText(fallback: String?) {}
    override fun setObjectFit(fit: ObjectFit) { this.fit = fit }
    override fun getObjectFit(): ObjectFit = fit
}
private class FakeWindowNativeImpl : StubNativeImpl("window"), WindowNativeImpl<Any> {
    override val supportsCustomTitleBar: Boolean = true
    override val supportsEmbeddedMenuBarInTitleBar: Boolean = true
    override val supportsMultiWindow: Boolean = true
    override val supportsNavbarMenuBar: Boolean = true
    override val supportsMobileNavbarMenuBar: Boolean = false
    private var title: String = "GenericUI"
    private var windowSize: Size = Size(800, 600)
    private var windowState: WindowState = WindowState.NORMAL
    private var fullscreen: Boolean = false
    private var undecorated: Boolean = false
    private var alwaysOnTop: Boolean = false
    var startSystemMoveCount: Int = 0

    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
    override fun setTitle(title: String) { this.title = title }
    override fun getTitle(): String = title
    override fun setWindowSize(size: Size) { windowSize = size }
    override fun getWindowSize(): Size = windowSize
    override fun setWindowState(state: WindowState) {
        windowState = state
        fullscreen = (state == WindowState.FULLSCREEN)
    }
    override fun getWindowState(): WindowState = windowState
    override fun setFullscreen(fullscreen: Boolean, cutoutMode: DisplayCutoutMode) {
        this.fullscreen = fullscreen
        if (fullscreen) {
            windowState = WindowState.FULLSCREEN
        } else if (windowState == WindowState.FULLSCREEN) {
            windowState = WindowState.NORMAL
        }
    }
    override fun isFullscreen(): Boolean = fullscreen
    override fun setFullscreenElement(elementImpl: NativeImpl<*>?, cutoutMode: DisplayCutoutMode) {
        setFullscreen(elementImpl != null, cutoutMode)
    }
    override fun applyTitleBarInstructions(titleBar: TitleBar?) {}
    override fun setMenuBarNative(menuBarImpl: MenuBarNativeImpl<*>?) {}
    override fun setNavBarNative(navBarImpl: NativeImpl<*>?) {}
    override fun setBottomNavigationBarNative(bottomNavImpl: NativeImpl<*>?) {}
    override fun isUndecorated(): Boolean = undecorated
    override fun setUndecorated(undecorated: Boolean) { this.undecorated = undecorated }
    override fun setAlwaysOnTop(alwaysOnTop: Boolean) { this.alwaysOnTop = alwaysOnTop }
    override fun isAlwaysOnTop(): Boolean = alwaysOnTop
    override fun startSystemMove() { startSystemMoveCount++ }
    override fun showWindow() {}
    override fun closeWindow() {}
    override fun setOnWindowResize(listener: ((WindowConfiguration) -> Unit)?) {}
    override fun setOnWindowStateChanged(listener: ((WindowState) -> Unit)?) {}
    override fun setOnWindowFocusChanged(listener: ((Boolean) -> Unit)?) {}
    override fun setOnWindowCloseRequested(listener: (() -> Boolean)?) {}
    override fun configureAsToolModalWindow(
        ownerWindow: WindowNativeImpl<*>?,
        showInTaskbar: Boolean,
        minimizable: Boolean,
        alwaysOnTopOfOwner: Boolean
    ) {}
}
private class FakeVideoPlayerNativeImpl : StubNativeImpl("video-player"), VideoPlayerNativeImpl<Any> {
    private var currentSeconds: Double = 0.0
    private var durationSeconds: Double = 120.0
    private var playing: Boolean = false
    private var speed: Float = 1f
    private var volumeValue: Float = 1f
    private var mutedValue: Boolean = false
    private var resizeModeValue: VideoResizeMode = VideoResizeMode.FIT
    override fun setSource(url: String, seekOffsetSeconds: Double, durationOverrideSeconds: Double?) {
        currentSeconds = seekOffsetSeconds
        if (durationOverrideSeconds != null) durationSeconds = durationOverrideSeconds
    }
    override fun play() { playing = true }
    override fun pause() { playing = false }
    override fun stop() { playing = false; currentSeconds = 0.0 }
    override fun seekTo(seconds: Double) { currentSeconds = seconds }
    override fun getCurrentTimeSeconds(): Double = currentSeconds
    override fun getDurationSeconds(): Double = durationSeconds
    override fun isPlaying(): Boolean = playing
    override fun setPlaybackSpeed(speed: Float) { this.speed = speed }
    override fun getPlaybackSpeed(): Float = speed
    override fun setVolume(volume: Float) { volumeValue = volume }
    override fun getVolume(): Float = volumeValue
    override fun setMuted(muted: Boolean) { mutedValue = muted }
    override fun isMuted(): Boolean = mutedValue
    override fun setResizeMode(mode: VideoResizeMode) { resizeModeValue = mode }
    override fun getResizeMode(): VideoResizeMode = resizeModeValue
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
private class FakeSwingPipTestFactory : NativeFactory {
    private fun unsupported(): Nothing = throw UnsupportedOperationException("Unused in SwingFloatingPipBackendTest")

    override val backendTarget: BackendTarget = BackendTarget.Swing
    override fun createApplication(): ApplicationNativeImpl<*> = unsupported()
    override fun createWindow(): WindowNativeImpl<*> = FakeWindowNativeImpl()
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
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = FakeContainerNativeImpl(classPrefix)
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> =
        FakeStyledContainerNativeImpl(classPrefix)
    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> =
        FakeStyledComponentNativeImpl(classPrefix)
    override fun createBookContainer(): BookContainerNativeImpl<*> = unsupported()
    override fun createScrollView(): ScrollViewNativeImpl<*> = unsupported()
    override fun createDivider(): DividerNativeImpl<*> = unsupported()
    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> = FakeTextNativeImpl(classPrefix)
    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = unsupported()
    override fun createImage(): ImageNativeImpl<*> = FakeImageNativeImpl()
    override fun createTable(): TableNativeImpl<*> = unsupported()
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> = FakeButtonNativeImpl(classPrefix)
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> =
        FakeStyledButtonNativeImpl(classPrefix)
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
    override fun createSpinner(): SpinnerNativeImpl<*> = FakeSpinnerNativeImpl()
    override fun createPopover(): PopoverNativeImpl<*> = unsupported()
    override fun createDialogWindow(): DialogWindowNativeImpl<*> = unsupported()
    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = unsupported()
    override fun createStandardDialogs(): StandardDialogsNativeImpl = unsupported()
    override fun createLazyList(): LazyListNativeImpl<*> = unsupported()
    override fun createLazyGrid(): LazyGridNativeImpl<*> = unsupported()
    override fun createTreeView(): TreeViewNativeImpl<*> = unsupported()
    override fun createPermissionManager(): PermissionManagerNativeImpl = unsupported()
    override fun createSystemTray(): SystemTrayNativeImpl = unsupported()
    override fun createNotificationManager(): NotificationManagerNativeImpl = unsupported()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = object : NetworkMonitorNativeImpl {
        override var isDisposed: Boolean = false
        override fun dispose() { isDisposed = true }
        override fun isOnline(): Boolean = true
        override fun setOnConnectivityChanged(listener: ((Boolean) -> Unit)?) {}
    }
}
@PiPCompatible
    
private class CustomPipSurfaceComponent : Container("custom-pip")

@JestSuite
val swingFloatingPipBackendSuite: JestSuiteNode = jestSuite("SwingFloatingPipBackendTest") {
    var savedActiveFactory: NativeFactory? = null

    beforeEach {

        savedActiveFactory = GenericUI.activeFactory
        PipRegistry.resetForTest()
        FragmentPipRegistry.clearForTest()
        UiTimerScheduler.clearAllTimers()

    }

    afterEach {

        UiTimerScheduler.clearAllTimers()
        FragmentPipRegistry.clearForTest()
        PipRegistry.resetForTest()
        val restored = savedActiveFactory
        if (restored != null) {
            GenericUI.initialize(restored)
        } else {
            GenericUI.activeFactory = null
        }

    }


    it("bootstrapRegistersSwingBackendAndDetectsVideoAndAnnotatedComponents") {

        expect(PipRegistry.hasRegisteredFactory()).toBe(false)

        val caps = PipRegistry.capabilities()
        expect(PipRegistry.hasRegisteredFactory()).toBe(true)
        expect(caps.isSupported).toBe(true)
        expect(PipContentType.VIDEO in caps.supportedContentTypes).toBe(true)
        expect(PipContentType.CANVAS in caps.supportedContentTypes).toBe(true)
        expect(PipContentType.ANY_COMPONENT in caps.supportedContentTypes).toBe(true)
        expect(caps.supportsCustomControlOverlay).toBe(true)
        expect(caps.supportsAutoEnterOnMinimize).toBe(true)

        val videoPlayer = VideoPlayer()
        val annotated = CustomPipSurfaceComponent()
        val plain = Container()

        expect(PlatformPipBootstrap.hasJvmPipCompatibleAnnotation(annotated)).toBe(true)
        expect(PlatformPipBootstrap.hasJvmPipCompatibleAnnotation(plain)).toBe(false)
        expect(PipRegistry.supportsComponent(videoPlayer)).toBe(true)
        expect(PipRegistry.supportsComponent(annotated)).toBe(true)
        expect(PipRegistry.supportsComponent(plain)).toBe(true)

    }


    it("enterExitRestoresReparentedVideoPlayerAndHandlesMinimizeRestoreAndClosePause") {

        val factory = FakeSwingPipTestFactory()
        GenericUI.initialize(factory)
        var lastCreatedPlayerImpl: FakeVideoPlayerNativeImpl? = null
        MediaExtension.registerProviders(videoPlayer = { FakeVideoPlayerNativeImpl().also { lastCreatedPlayerImpl = it } })

        val backend = SwingFloatingPipBackend().apply {
            headlessImmediateTransitions = true
        }
        PipRegistry.registerBackendFactory { backend }

        val ownerWindow = Window("Main Player", Size(1280, 720)).apply {
            windowBounds = Rect(40, 40, 1280, 720)
        }
        val fragment = Fragment()
        val stack = VStack(gapPx = 8)
        val header = Button("Header")
        val player = VideoPlayer()
        val footer = Button("Footer")
        stack.addChild(header)
        stack.addChild(player)
        stack.addChild(footer)
        fragment.addChild(stack)
        ownerWindow.setContent(fragment)
        ownerWindow.show(factory)
        lastCreatedPlayerImpl!!.testBounds = Rect(0, 40, 800, 450)

        var playing = true
        var title = "Sample Stream"
        var pauseRequestedCount = 0
        val modeCallbacks = mutableListOf<Boolean>()

        val helper = FragmentPipHelper(fragment).apply {
            pipTarget = player
            isActivelyPlayingProvider = { playing }
            configProvider = {
                PipSessionConfig(
                    title = title,
                    aspectRatioNumerator = 16,
                    aspectRatioDenominator = 9,
                    autoEnterOnMinimize = true,
                    pauseOnCloseButton = true,
                    preferredWidthPx = 420,
                    preferredHeightPx = 236
                )
            }
            actionsProvider = {
                listOf(
                    PipAction(
                        id = "play_pause",
                        label = if (playing) "Pause" else "Play",
                        icon = if (playing) PipActionIcon.PAUSE else PipActionIcon.PLAY
                    ) {
                        playing = !playing
                    }
                )
            }
            onPauseRequested = {
                playing = false
                pauseRequestedCount++
            }
            onPipModeChanged = { inPip ->
                modeCallbacks.add(inPip)
            }
        }

        try {
            helper.bindWindow(ownerWindow)
            expect(helper.isInPipMode).toBe(false)
            expect(backend.activePipWindow).toBeNull()

            // Minimize while actively playing -> auto-enters PiP.
            ownerWindow.minimize()
            expect(helper.isInPipMode).toBe(true)
            expect(helper.isEnteringPip).toBe(false)
            expect(backend.activePipWindow).toBeNotNull()
            expect(backend.activePipWindow?.isUndecorated == true).toBe(true)
            expect(backend.activePipWindow?.isAlwaysOnTop == true).toBe(true)
            val pipHost = (backend.activeOverlayHost).also { expect(it).toBeNotNull() }!!
            expect(pipHost.windowTitleBarEnabled).toBe(true)
            expect(pipHost.hasClass("pip-overlay-host")).toBe(true)
            expect(pipHost.style.borderRadius).toBeNull()
            expect(pipHost.getAttribute("borderRadiusPx")).toEqual("0")
            expect(pipHost.windowTitleBar.computedStyle?.borderRadius).toEqual(CssCornerRadii.ZERO)
            expect(pipHost.windowTitleBar.isVisible).toBe(true)
            expect(pipHost.windowTitleBar.effectiveHeightPx).toEqual(32)
            expect(pipHost.windowTitleBar.closeButton.isVisible).toBe(true)
            expect(pipHost.windowTitleBar.minimizeButton.isVisible).toBe(false)
            expect(pipHost.windowTitleBar.maximizeButton.isVisible).toBe(false)
            expect(pipHost.windowTitleBar.titleLabel.text).toEqual("Sample Stream")
            expect(stack.children.any { it === player }).toBe(false)
            expect(stack.children[1].getAttribute("data-pip-placeholder")).toEqual("true")

            // notifyStateChanged updates PiP title and actions live.
            title = "Updated Episode"
            helper.notifyStateChanged()
            expect(backend.activePipWindow?.getTitle()).toEqual("Updated Episode")
            expect(backend.activeControlOverlay?.titleText).toEqual("Updated Episode")
            expect(pipHost.windowTitleBar.titleLabel.text).toEqual("Updated Episode")
            expect(backend.activeControlOverlay?.actionButtons?.size).toEqual(1)

            // Restore main window -> auto-exits PiP back into exact index 1.
            ownerWindow.restore()
            expect(helper.isInPipMode).toBe(false)
            expect(backend.activePipWindow).toBeNull()
            expect(backend.activeOverlayHost).toBeNull()
            expect(player.parent === stack).toBe(true)
            expect(stack.children[0] === header).toBe(true)
            expect(stack.children[1] === player).toBe(true)
            expect(stack.children[2] === footer).toBe(true)

            // Manual enter + overlay close button pauses playback and exits cleanly.
            playing = true
            expect(helper.enterPip()).toBe(true)
            expect(helper.isInPipMode).toBe(true)

            val overlay = (backend.activeControlOverlay).also { expect(it).toBeNotNull() }!!
            overlay.closeButton.onClick?.invoke()

            expect(pauseRequestedCount).toEqual(1)
            expect(playing).toBe(false)
            expect(helper.isInPipMode).toBe(false)
            expect(backend.activePipWindow).toBeNull()
            expect(player.parent === stack).toBe(true)
            expect(stack.children[1] === player).toBe(true)

            // Manual enter + overlay restore button focuses owner and restores component cleanly.
            expect(helper.enterPip()).toBe(true)
            backend.activeControlOverlay.also { expect(it).toBeNotNull() }!!.restoreButton.onClick?.invoke()
            expect(helper.isInPipMode).toBe(false)
            expect(player.parent === stack).toBe(true)
            expect(modeCallbacks).toEqual(listOf(true, false, true, false, true, false))
            expect(ownerWindow.getWindowState()).toEqual(WindowState.NORMAL)
        } finally {
            helper.dispose()
            ownerWindow.close()
        }

    }
}
