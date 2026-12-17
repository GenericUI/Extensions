package com.nexustools.genericui.ext.overlay

import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.fragment.FragmentContainer
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.core.UiTimerScheduler
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.BorderRadiusStyle
import com.nexustools.genericui.enums.bootstrap.FontWeight
import com.nexustools.genericui.enums.bootstrap.TextAlignment
import com.nexustools.genericui.enums.bootstrap.TextOverflow
import com.nexustools.genericui.enums.bootstrap.TextTransform
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.enums.window.TitleBarControlsPlacement
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerDragManager
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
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
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabContainerNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabNativeImpl
import com.nexustools.genericui.nativeimpl.typography.MarkdownViewNativeImpl
import com.nexustools.genericui.nativeimpl.typography.TextNativeImpl
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.window.IWindow
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.TitleCapabilities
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
    private var type: BootstrapType? = null
    private var outline: Boolean = false
    private var size: BootstrapSize? = null
    private var bgType: BootstrapType? = null
    private var textColorType: BootstrapType? = null
    private var borderType: BootstrapType? = null
    private var textAlign: TextAlignment? = null
    private var fontWeight: FontWeight? = null
    private var textTransform: TextTransform? = null
    private var textOverflow: TextOverflow? = null
    private var borderRadius: BorderRadiusStyle? = null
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
    override fun getHoverVisuals(): StyledVisualSpec? = hover
    override fun setFocusVisuals(visuals: StyledVisualSpec?) { focus = visuals }
    override fun getFocusVisuals(): StyledVisualSpec? = focus
    override fun setActiveVisuals(visuals: StyledVisualSpec?) { active = visuals }
    override fun getActiveVisuals(): StyledVisualSpec? = active
    override fun setDisabledVisuals(visuals: StyledVisualSpec?) { disabled = visuals }
    override fun getDisabledVisuals(): StyledVisualSpec? = disabled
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
private class FakeStageTestFactory : NativeFactory {
    val createdWindows = mutableListOf<FakeWindowNativeImpl>()

    private fun unsupported(): Nothing = throw UnsupportedOperationException("Unused in OverlayStageGestureTest")

    override val backendTarget: BackendTarget = BackendTarget.Swing
    override fun createApplication(): ApplicationNativeImpl<*> = unsupported()
    override fun createWindow(): WindowNativeImpl<*> = FakeWindowNativeImpl().also { createdWindows.add(it) }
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
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = object : NetworkMonitorNativeImpl {
        override var isDisposed: Boolean = false
        override fun dispose() { isDisposed = true }
        override fun isOnline(): Boolean = true
        override fun setOnConnectivityChanged(listener: ((Boolean) -> Unit)?) {}
    }
}
private class MockStageWindow : IWindow {
    override val windowId: String = "mock-stage-window"
    override val ownerWindow: IWindow? = null
    override val childWindows: List<IWindow> = emptyList()
    override val titleCapabilities: TitleCapabilities = TitleCapabilities(
        isTitleBarRequired = true,
        defaultControlsPlacement = TitleBarControlsPlacement.TRAILING,
        prefersTranslucentCustomTitleBarBackdrop = false
    )
    private var title: String = "Mock"
    private var icon: String? = null
    private var titleBar: TitleBar? = null
    private var size: Size = Size(640, 360)
    override var windowBounds: Rect = Rect(0, 0, 640, 360)
    private var state: WindowState = WindowState.NORMAL
    private var fullscreen: Boolean = false
    private var contentContainer: Container? = null
    var startSystemMoveCount: Int = 0
    override val isWindowShown: Boolean = true
    override val isVisible: Boolean = true
    override val isWindowFocused: Boolean = true
    override val isClosable: Boolean = true
    override val isMinimizable: Boolean = true
    override val isMaximizable: Boolean = true
    override val isResizable: Boolean = true
    override val isModal: Boolean = false
    override val isToolWindow: Boolean = false
    override val isAlwaysOnTop: Boolean = false
    override var isDisposed: Boolean = false
    override val fragmentContainer: FragmentContainer? = null

    override fun getTitle(): String = title
    override fun setTitle(title: String) { this.title = title }
    override fun getWindowIcon(): String? = icon
    override fun setWindowIcon(iconPathOrSvg: String?) { icon = iconPathOrSvg }
    override fun getTitleBar(): TitleBar? = titleBar
    override fun setTitleBar(titleBar: TitleBar?) { this.titleBar = titleBar }
    override fun getWindowSize(): Size = size
    override fun setWindowSize(size: Size) { this.size = size }
    override fun getWindowState(): WindowState = state
    override fun setWindowState(state: WindowState) { this.state = state }
    override fun startSystemMove() { startSystemMoveCount++ }
    override fun isFullscreen(): Boolean = fullscreen
    override fun setFullscreen(fullscreen: Boolean, cutoutMode: DisplayCutoutMode) {
        this.fullscreen = fullscreen
        state = if (fullscreen) WindowState.FULLSCREEN else WindowState.NORMAL
    }
    override fun show(factory: NativeFactory?) {}
    override fun hide() {}
    override fun close() {}
    override fun minimize() { state = WindowState.MINIMIZED }
    override fun maximize() { state = WindowState.MAXIMIZED }
    override fun restore() { state = WindowState.NORMAL; fullscreen = false }
    override fun focus() {}
    override fun bringToFront() {}
    override fun setContent(container: Container) { contentContainer = container }
    override fun getContent(): Container? = contentContainer
    override fun getOrCreateFragmentContainer(): FragmentContainer =
        FragmentContainer(initialFragment = null, hostWindow = null).apply {
            hostingIWindow = this@MockStageWindow
        }
    override fun setOnWindowResize(listener: ((WindowConfiguration) -> Unit)?) {}
    override fun setOnWindowFocusChanged(listener: ((Boolean) -> Unit)?) {}
    override fun setOnWindowCloseRequested(listener: (() -> Boolean)?) {}
    override fun dispose() { isDisposed = true }
}

@JestSuite
val overlayStageGestureSuite: JestSuiteNode = jestSuite("OverlayStageGestureTest") {
    var savedActiveFactory: NativeFactory? = null

    beforeEach {

        savedActiveFactory = GenericUI.activeFactory
        Animator.cancelAllAnimations()
        PointerDragManager.cancelActiveDrag()
        UiTimerScheduler.clearAllTimers()

    }

    afterEach {

        Animator.cancelAllAnimations()
        PointerDragManager.cancelActiveDrag()
        UiTimerScheduler.clearAllTimers()
        val restored = savedActiveFactory
        if (restored != null) {
            GenericUI.initialize(restored)
        } else {
            GenericUI.activeFactory = null
        }

    }


    it("windowDragEnabledDefaultsFalseAndDisambiguatesDragClickDoubleClickWhenEnabled", timeoutMs = 10_000L) {

        var playPauseCalls = 0
        var fullscreenCalls = 0
        var customDragCalls = 0

        val overlay = YoutubePlayerOverlay()
        val host = OverlayHostBox(content = Container("stage"), initialOverlay = overlay)
        host.actions = MediaOverlayActions.applyTo(
            OverlayActions(onToggleFullscreen = { fullscreenCalls++ }),
            MediaOverlayActions(onPlayPause = { playPauseCalls++ })
        )

        // Safe defaults: stage window drag disabled by default.
        expect(host.windowDragEnabled).toBe(false)
        expect(overlay.windowDragEnabled).toBe(false)

        host.onWindowDragMove = { customDragCalls++ }
        overlay.hudControlsContainer.onPointerDown?.invoke(PointerEvent(x = 20f, y = 20f))
        overlay.hudControlsContainer.onPointerMove?.invoke(PointerEvent(x = 40f, y = 20f))
        overlay.hudControlsContainer.onPointerUp?.invoke(PointerEvent(x = 40f, y = 20f))
        overlay.hudControlsContainer.onClick?.invoke()
        UiTimerScheduler.advanceTimeBy(OverlayInputRouter.DEFAULT_CLICK_DEBOUNCE_MS + 10)
        expect(customDragCalls).toEqual(0)
        expect(playPauseCalls).toEqual(1)

        // Enabling host.windowDragEnabled propagates to overlay.
        host.windowDragEnabled = true
        expect(overlay.windowDragEnabled).toBe(true)

        // Sub-slop movement (< 5px): does NOT start drag, schedules 250ms debounced Play/Pause.
        overlay.hudControlsContainer.onPointerDown?.invoke(PointerEvent(x = 50f, y = 50f))
        expect(customDragCalls).toEqual(0)
        overlay.hudControlsContainer.onPointerMove?.invoke(PointerEvent(x = 53f, y = 52f))
        expect(customDragCalls).toEqual(0)
        overlay.hudControlsContainer.onPointerUp?.invoke(PointerEvent(x = 53f, y = 52f))
        overlay.hudControlsContainer.onClick?.invoke()

        UiTimerScheduler.advanceTimeBy(OverlayInputRouter.DEFAULT_CLICK_DEBOUNCE_MS - 1)
        expect(playPauseCalls).toEqual(1)
        UiTimerScheduler.advanceTimeBy(1)
        expect(playPauseCalls).toEqual(2)

        // Drag >= 5px (using screen coordinates): triggers drag ONCE, suppresses release onClick.
        overlay.hudControlsContainer.onPointerDown?.invoke(
            PointerEvent(x = 50f, y = 50f, screenX = 200f, screenY = 200f)
        )
        overlay.hudControlsContainer.onPointerMove?.invoke(
            PointerEvent(x = 52f, y = 50f, screenX = 206f, screenY = 200f)
        )
        expect(customDragCalls).toEqual(1)
        overlay.hudControlsContainer.onPointerMove?.invoke(
            PointerEvent(x = 55f, y = 55f, screenX = 220f, screenY = 220f)
        )
        expect(customDragCalls).toEqual(1)
        overlay.hudControlsContainer.onPointerUp?.invoke(
            PointerEvent(x = 55f, y = 55f, screenX = 220f, screenY = 220f)
        )
        overlay.hudControlsContainer.onClick?.invoke()
        UiTimerScheduler.advanceTimeBy(OverlayInputRouter.DEFAULT_CLICK_DEBOUNCE_MS + 20)
        expect(playPauseCalls).toEqual(2)

        // Next click works normally after drag release.
        overlay.hudControlsContainer.onClick?.invoke()
        UiTimerScheduler.advanceTimeBy(OverlayInputRouter.DEFAULT_CLICK_DEBOUNCE_MS + 10)
        expect(playPauseCalls).toEqual(3)

        // Long stage drag (>400ms) keeps both single-click and double-click suppressed until pointer release.
        overlay.hudControlsContainer.onPointerDown?.invoke(PointerEvent(x = 10f, y = 10f, screenX = 100f, screenY = 100f))
        overlay.hudControlsContainer.onPointerMove?.invoke(PointerEvent(x = 25f, y = 10f, screenX = 120f, screenY = 100f))
        expect(customDragCalls).toEqual(2)
        UiTimerScheduler.advanceTimeBy(650)
        overlay.hudControlsContainer.onClick?.invoke()
        overlay.hudControlsContainer.onDoubleClick?.invoke()
        UiTimerScheduler.advanceTimeBy(OverlayInputRouter.DEFAULT_CLICK_DEBOUNCE_MS + 10)
        expect(playPauseCalls).toEqual(3)
        expect(fullscreenCalls).toEqual(0)

        // Release clears active drag and consumes release click, then subsequent click & double-click work cleanly.
        overlay.hudControlsContainer.onPointerUp?.invoke(PointerEvent(x = 25f, y = 10f, screenX = 120f, screenY = 100f))
        overlay.hudControlsContainer.onClick?.invoke()
        UiTimerScheduler.advanceTimeBy(OverlayInputRouter.DEFAULT_CLICK_DEBOUNCE_MS + 10)
        expect(playPauseCalls).toEqual(3)

        overlay.hudControlsContainer.onClick?.invoke()
        UiTimerScheduler.advanceTimeBy(OverlayInputRouter.DEFAULT_CLICK_DEBOUNCE_MS + 10)
        expect(playPauseCalls).toEqual(4)

        // Double-click cancels pending 250ms click and triggers fullscreen without confusing clickCount=2 with drag.
        overlay.hudControlsContainer.onClick?.invoke()
        overlay.hudControlsContainer.onPointerDown?.invoke(PointerEvent(x = 10f, y = 10f, clickCount = 2))
        overlay.hudControlsContainer.onPointerMove?.invoke(PointerEvent(x = 30f, y = 30f, clickCount = 2))
        overlay.hudControlsContainer.onDoubleClick?.invoke()
        UiTimerScheduler.advanceTimeBy(OverlayInputRouter.DEFAULT_CLICK_DEBOUNCE_MS + 10)
        expect(customDragCalls).toEqual(2)
        expect(playPauseCalls).toEqual(4)
        expect(fullscreenCalls).toEqual(1)

        host.dispose()

    }


    it("sameTurnBubblingDedupeAndBareOverlayHostBoxDefaultTitleBarDragWork", timeoutMs = 10_000L) {

        val factory = FakeStageTestFactory()
        GenericUI.initialize(factory)

        val window = Window("Bare Stage")
        val host = OverlayHostBox(content = Container("video-surface")).apply {
            windowTitleBarEnabled = false
            windowDragEnabled = true
        }
        var playPauseCalls = 0
        var fullscreenCalls = 0
        host.actions = MediaOverlayActions.applyTo(
            OverlayActions(
                onPrimaryAction = { playPauseCalls++ },
                onToggleFullscreen = { fullscreenCalls++ }
            ),
            MediaOverlayActions(onPlayPause = { playPauseCalls++ })
        )
        window.setContent(host)
        window.show(factory)

        val rawDefaultOverlay = host.overlayRoot.children.firstOrNull()
        expect(rawDefaultOverlay is DefaultWindowTitleBarOverlay).toBe(true)
        val defaultOverlay = rawDefaultOverlay as DefaultWindowTitleBarOverlay
        expect(defaultOverlay.windowTitleBar.config.enabled).toBe(false)
        expect(defaultOverlay.windowTitleBar.isVisible).toBe(false)
        expect(host.getLayerConstraint(host.overlayRoot)?.passThroughPointerEvents).toEqual(false)

        val fakeWindowImpl = factory.createdWindows.single()
        defaultOverlay.onPointerDown?.invoke(PointerEvent(x = 20f, y = 20f))
        defaultOverlay.onPointerMove?.invoke(PointerEvent(x = 30f, y = 20f))
        expect(fakeWindowImpl.startSystemMoveCount).toEqual(1)
        defaultOverlay.onPointerUp?.invoke(PointerEvent(x = 30f, y = 20f))
        defaultOverlay.onClick?.invoke()
        UiTimerScheduler.advanceTimeBy(OverlayInputRouter.DEFAULT_CLICK_DEBOUNCE_MS + 10)
        expect(playPauseCalls).toEqual(0)

        // Single click & double click on bare stage work cleanly.
        defaultOverlay.onClick?.invoke()
        UiTimerScheduler.advanceTimeBy(OverlayInputRouter.DEFAULT_CLICK_DEBOUNCE_MS + 10)
        expect(playPauseCalls).toEqual(1)
        defaultOverlay.onDoubleClick?.invoke()
        expect(fullscreenCalls).toEqual(1)

        // Same-turn bubbling across centerZone, hudControlsContainer, and YoutubePlayerOverlay deduplicates to 1.
        val ytOverlay = YoutubePlayerOverlay()
        host.attachOverlay(ytOverlay)
        ytOverlay.centerZone.onClick?.invoke()
        ytOverlay.hudControlsContainer.onClick?.invoke()
        ytOverlay.onClick?.invoke()
        UiTimerScheduler.advanceTimeBy(OverlayInputRouter.DEFAULT_CLICK_DEBOUNCE_MS + 10)
        expect(playPauseCalls).toEqual(2)

        ytOverlay.centerZone.onDoubleClick?.invoke()
        ytOverlay.hudControlsContainer.onDoubleClick?.invoke()
        ytOverlay.onDoubleClick?.invoke()
        expect(fullscreenCalls).toEqual(2)

        host.dispose()
        window.close()

    }


    it("stageDragGuardsHandleUnshownWindowShownMockWindowMaximizedFullscreenTouchRightClickAndActiveDrag", timeoutMs = 10_000L) {

        val factory = FakeStageTestFactory()
        GenericUI.initialize(factory)

        // Unshown Window: triggerWindowDragMove safely skips startSystemMove without throwing.
        val unshownWindow = Window("Unshown Window")
        val unshownHost = OverlayHostBox(content = Container("c")).apply {
            windowDragEnabled = true
        }
        unshownWindow.setContent(unshownHost)
        val unshownOverlay = (unshownHost.overlayRoot.children.firstOrNull()).also { expect(it is DefaultWindowTitleBarOverlay).toBe(true) } as DefaultWindowTitleBarOverlay
        unshownOverlay.triggerWindowDragMove()
        expect(factory.createdWindows.isEmpty()).toBe(true)
        unshownHost.dispose()

        // Shown Mock IWindow + Maximize / Fullscreen / Right-click / Touch / Interactive Drag guards.
        val mockWindow = MockStageWindow()
        val overlay = YoutubePlayerOverlay().apply {
            windowDragEnabled = true
        }
        val host = OverlayHostBox(content = Container("mock-video"), initialOverlay = overlay)
        overlay.windowTitleBar.bindWindow(mockWindow)

        // Right-click (button = 2) never starts drag.
        overlay.hudControlsContainer.onPointerDown?.invoke(PointerEvent(x = 10f, y = 10f, button = 2))
        overlay.hudControlsContainer.onPointerMove?.invoke(PointerEvent(x = 30f, y = 10f, button = 2))
        expect(mockWindow.startSystemMoveCount).toEqual(0)

        // Active PointerDragManager session blocks stage drag.
        PointerDragManager.startDrag(overlay.timelineContainer, PointerEvent(0f, 0f), onDragMove = {})
        overlay.hudControlsContainer.onPointerDown?.invoke(PointerEvent(x = 10f, y = 10f))
        overlay.hudControlsContainer.onPointerMove?.invoke(PointerEvent(x = 30f, y = 10f))
        expect(mockWindow.startSystemMoveCount).toEqual(0)
        PointerDragManager.cancelActiveDrag()

        // Touch-primary mode disables drag and toggles HUD visibility on click.
        overlay.inputRouter.isTouchPrimaryMode = true
        overlay.hudControlsContainer.onPointerDown?.invoke(PointerEvent(x = 10f, y = 10f))
        overlay.hudControlsContainer.onPointerMove?.invoke(PointerEvent(x = 30f, y = 10f))
        expect(mockWindow.startSystemMoveCount).toEqual(0)
        overlay.hudControlsContainer.onClick?.invoke()
        Animator.flushAll()
        expect(overlay.autoHideController.isOverlayVisible).toBe(false)
        overlay.inputRouter.isTouchPrimaryMode = false

        // Maximized & Fullscreen states disable canDragHostingWindow().
        mockWindow.maximize()
        expect(overlay.canDragHostingWindow()).toBe(false)
        overlay.hudControlsContainer.onPointerDown?.invoke(PointerEvent(x = 10f, y = 10f))
        overlay.hudControlsContainer.onPointerMove?.invoke(PointerEvent(x = 30f, y = 10f))
        expect(mockWindow.startSystemMoveCount).toEqual(0)

        mockWindow.restore()
        mockWindow.setFullscreen(true)
        expect(overlay.canDragHostingWindow()).toBe(false)
        overlay.hudControlsContainer.onPointerDown?.invoke(PointerEvent(x = 10f, y = 10f))
        overlay.hudControlsContainer.onPointerMove?.invoke(PointerEvent(x = 30f, y = 10f))
        expect(mockWindow.startSystemMoveCount).toEqual(0)

        mockWindow.restore()
        expect(overlay.canDragHostingWindow()).toBe(true)
        overlay.hudControlsContainer.onPointerDown?.invoke(PointerEvent(x = 10f, y = 10f))
        overlay.hudControlsContainer.onPointerMove?.invoke(PointerEvent(x = 30f, y = 10f))
        expect(mockWindow.startSystemMoveCount).toEqual(1)

        host.dispose()

    }


    it("allIsolatedYoutubeControlsAndPopoversNeverTriggerStageDragPlayPauseOrFullscreenAndFullscreenToggleIsReentrantSafe", timeoutMs = 10_000L) {

        var playCalls = 0
        var pauseCalls = 0
        var stageFullscreenToggleEvents = 0
        var dragCalls = 0

        val overlay = YoutubePlayerOverlay().apply {
            windowDragEnabled = true
            onWindowDragMove = { dragCalls++ }
        }
        val host = OverlayHostBox(content = Container("stage"), initialOverlay = overlay)
        host.actions = MediaOverlayActions.applyTo(
            OverlayActions(),
            MediaOverlayActions(
                onPlay = { playCalls++ },
                onPause = { pauseCalls++ }
            )
        )

        val extraTopButton = Button("Stats")
        val extraPillButton = Button("Quality")
        val settingsPopover = StyledContainer(classPrefix = "settings-popover")
        overlay.addTopRightAction(extraTopButton)
        overlay.addRightPillButton(extraPillButton)
        overlay.registerPopoverLayer("settings", settingsPopover)

        val nonPlaybackIsolatedControls = listOf(
            overlay.timelineContainer,
            extraTopButton,
            extraPillButton,
            settingsPopover,
            overlay.windowTitleBar
        )

        for (control in nonPlaybackIsolatedControls) {
            control.onPointerDown?.invoke(PointerEvent(x = 10f, y = 10f))
            control.onPointerMove?.invoke(PointerEvent(x = 40f, y = 10f))
            control.onClick?.invoke()
            control.onDoubleClick?.invoke()
            UiTimerScheduler.advanceTimeBy(OverlayInputRouter.DEFAULT_CLICK_DEBOUNCE_MS + 10)
        }
        expect(dragCalls).toEqual(0)
        expect(playCalls).toEqual(0)
        expect(pauseCalls).toEqual(0)
        expect(overlay.state.isFullscreen).toBe(false)

        // Built-in buttons also isolate pointer drags & bubbled stage clicks.
        overlay.playPauseButton.onPointerDown?.invoke(PointerEvent(x = 10f, y = 10f))
        overlay.playPauseButton.onPointerMove?.invoke(PointerEvent(x = 40f, y = 10f))
        overlay.centerPlayPauseButton.onPointerDown?.invoke(PointerEvent(x = 10f, y = 10f))
        overlay.centerPlayPauseButton.onPointerMove?.invoke(PointerEvent(x = 40f, y = 10f))
        overlay.fullscreenButton.onPointerDown?.invoke(PointerEvent(x = 10f, y = 10f))
        overlay.fullscreenButton.onPointerMove?.invoke(PointerEvent(x = 40f, y = 10f))
        expect(dragCalls).toEqual(0)

        extraPillButton.onPointerDown?.invoke(PointerEvent(x = 5f, y = 5f))
        extraPillButton.onClick?.invoke()
        overlay.hudControlsContainer.onClick?.invoke()
        UiTimerScheduler.advanceTimeBy(OverlayInputRouter.DEFAULT_CLICK_DEBOUNCE_MS + 10)
        expect(playCalls).toEqual(0)

        // requestFullscreenToggle + fullscreenButton remain re-entrancy safe without double-firing.
        overlay.onFullscreenToggle = {
            stageFullscreenToggleEvents++
            // Simulate listener attempting re-entrant call.
            overlay.requestFullscreenToggle()
        }
        overlay.hudControlsContainer.onDoubleClick?.invoke()
        expect(stageFullscreenToggleEvents).toEqual(1)
        expect(overlay.state.isFullscreen).toBe(true)
        expect(overlay.fullscreenButton.isFullscreen).toBe(true)

        overlay.fullscreenButton.onClick?.invoke()
        expect(stageFullscreenToggleEvents).toEqual(2)
        expect(overlay.state.isFullscreen).toBe(false)
        expect(overlay.fullscreenButton.isFullscreen).toBe(false)
        expect(playCalls).toEqual(0)
        expect(dragCalls).toEqual(0)

        host.dispose()

    }


    it("overlayHostBoxSetsHostRootAttributeWithoutBlockingActiveOverlayAndResetsStaleHudAlpha", timeoutMs = 10_000L) {

        val factory = FakeStageTestFactory()
        GenericUI.initialize(factory)

        val window = Window("Host Root Attributes")
        val overlay = YoutubePlayerOverlay()
        val host = OverlayHostBox(
            content = Container("video-surface"),
            initialOverlay = overlay
        )
        window.setContent(host)
        window.show(factory)

        expect(host.overlayRoot.getAttribute("data-overlay-host-root")).toEqual("true")
        expect(host.overlayRoot.getAttribute("data-overlay-root")).toBeNull()
        expect(overlay.getAttribute("data-overlay-root")).toEqual("true")

        // Simulate hidden overlay state before showOverlay/wake; autoHideController removes .hidden cleanly.
        val sheet = OverlayExtension.defaultStyleSheet()
        host.applyStyleSheet(sheet)
        overlay.autoHideController.targetComponent?.addClass(AutoHideController.HIDDEN_CLASS)
        expect(overlay.autoHideController.targetComponent?.hasClass(AutoHideController.HIDDEN_CLASS) == true).toBe(true)
        overlay.autoHideController.showOverlay(scheduleHide = false)
        expect(overlay.autoHideController.targetComponent?.hasClass(AutoHideController.HIDDEN_CLASS) == true).toBe(false)
        expect(kotlin.math.abs((overlay.autoHideController.targetComponent?.computedStyle?.opacity ?: -1f) - (1.0f)) <= (0.001f)).toBe(true)
        expect(overlay.autoHideController.targetComponent?.computedStyle?.pointerEventsEnabled).toEqual(true)
        expect(overlay.getAttribute("hudVisible")).toEqual("true")
        expect(overlay.getAttribute("hudPointerLeftHidden")).toEqual("false")

        window.dispose()
        host.dispose()

    }

    it("mobileContinuousMultiTapLeftRightSeeksCumulativeTenSecondsPerTapWhileDesktopDoubleClickTogglesFullscreen", timeoutMs = 10_000L) {
        val factory = FakeStageTestFactory()
        GenericUI.initialize(factory)

        val overlay = YoutubePlayerOverlay()
        overlay.notifyTargetResize(411, 231)
        val seekTargets = mutableListOf<Double>()
        var currentPos = 100.0
        var fullscreenToggles = 0
        overlay.updateState(
            MediaOverlayState.applyTo(
                OverlayState(),
                MediaOverlayState(
                    positionSec = currentPos,
                    durationSec = 600.0,
                    isPlaying = true
                )
            )
        )
        overlay.updateActions(
            MediaOverlayActions.applyTo(
                OverlayActions(
                    onToggleFullscreen = {
                        fullscreenToggles++
                    }
                ),
                MediaOverlayActions(
                    onSeekToSec = { target ->
                        seekTargets.add(target)
                        currentPos = target
                        overlay.updateState(
                            MediaOverlayState.applyTo(
                                overlay.state,
                                MediaOverlayState.from(overlay.state).copy(positionSec = target)
                            )
                        )
                    }
                )
            )
        )

        // Mobile mode: rapid double, triple, quadruple, quintuple right taps accumulate +10/+20/+30/+40s
        overlay.inputRouter.isTouchPrimaryMode = true
        overlay.autoHideController.hideOverlay(instant = true)
        Animator.flushAll()
        expect(overlay.isHudVisible).toBe(false)

        // Tap 1..5 on right side (x = 360 out of 411)
        repeat(5) {
            overlay.inputRouter.handleStageTap(
                tapX = 360f,
                stageWidth = 411f,
                stateProvider = { overlay.state },
                actionsProvider = { overlay.actions }
            )
            UiTimerScheduler.advanceTimeBy(120)
        }
        expect(seekTargets).toEqual(listOf(110.0, 120.0, 130.0, 140.0))
        expect(fullscreenToggles).toEqual(0)
        expect(overlay.isHudVisible).toBe(false)
        expect(overlay.rightSeekFeedbackPill.isVisible).toBe(true)
        expect(overlay.rightSeekFeedbackLabel.text).toBe("40s »")

        // After continuation timeout, seek feedback hides
        UiTimerScheduler.advanceTimeBy(OverlayInputRouter.DEFAULT_EDGE_TAP_CONTINUATION_MS + 20)
        expect(overlay.rightSeekFeedbackPill.isVisible).toBe(false)

        // Rapid 3x left taps seek -10s, -20s cleanly
        seekTargets.clear()
        repeat(3) {
            overlay.inputRouter.handleStageTap(
                tapX = 40f,
                stageWidth = 411f,
                stateProvider = { overlay.state },
                actionsProvider = { overlay.actions }
            )
            UiTimerScheduler.advanceTimeBy(100)
        }
        expect(seekTargets).toEqual(listOf(130.0, 120.0))
        expect(overlay.leftSeekFeedbackPill.isVisible).toBe(true)
        expect(overlay.leftSeekFeedbackLabel.text).toBe("« 20s")

        // Mobile native double-click never toggles fullscreen
        overlay.inputRouter.handlePointerDoubleClick(
            stateProvider = { overlay.state },
            actionsProvider = { overlay.actions }
        )
        expect(fullscreenToggles).toEqual(0)

        // Single tap in center dead-zone toggles HUD immediately after settling chain
        overlay.inputRouter.handleStageTap(
            tapX = 205f,
            stageWidth = 411f,
            stateProvider = { overlay.state },
            actionsProvider = { overlay.actions }
        )
        Animator.flushAll()
        expect(overlay.isHudVisible).toBe(true)

        // Desktop mode: double-click toggles fullscreen and does NOT double-tap seek
        overlay.inputRouter.isTouchPrimaryMode = false
        seekTargets.clear()
        overlay.inputRouter.handlePointerDoubleClick(
            stateProvider = { overlay.state },
            actionsProvider = { overlay.actions }
        )
        expect(fullscreenToggles).toEqual(1)
        expect(seekTargets.isEmpty()).toBe(true)

        overlay.dispose()
    }

    it("overlayRootAndHostWakeHiddenOverlayAndForwardClicksWithoutMutatingTargetListeners") {

        var playPauseCount = 0
        var fullscreenCount = 0
        val initialTarget = Container("stage-initial")
        val nextTarget = Container("stage-next")
        val overlay = YoutubePlayerOverlay()
        val host = OverlayHostBox(
            content = initialTarget,
            initialOverlay = overlay
        )
        host.actions = MediaOverlayActions.applyTo(
            OverlayActions(onToggleFullscreen = { fullscreenCount++ }),
            MediaOverlayActions(onPlayPause = { playPauseCount++ })
        )
        host.applyStyleSheet(OverlayExtension.defaultStyleSheet())

        // targetComponent listeners must remain untouched (null) by OverlayHostBox.
        expect(initialTarget.onPointerEnter).toBeNull()
        expect(initialTarget.onPointerMove).toBeNull()
        expect(initialTarget.onPointerDown).toBeNull()

        // 1. Hide overlay completely (simulating fullscreen auto-hide with cursor hidden).
        overlay.autoHideController.hideOverlay(instant = true)
        expect(overlay.autoHideController.isOverlayVisible).toBe(false)
        expect(host.overlayRoot.hasClass("gui-overlay-cursor-hidden")).toBe(true)
        expect(initialTarget.hasClass("gui-overlay-host-target-cursor-hidden")).toBe(true)

        // Moving over overlayRoot wakes the overlay and restores cursor-hidden classes.
        host.overlayRoot.onPointerMove?.invoke(PointerEvent(x = 120f, y = 80f))
        expect(overlay.autoHideController.isOverlayVisible).toBe(true)
        expect(host.overlayRoot.hasClass("gui-overlay-cursor-hidden")).toBe(false)
        expect(initialTarget.hasClass("gui-overlay-host-target-cursor-hidden")).toBe(false)

        // 2. Hide again; clicking overlayRoot wakes overlay + routes stage play/pause click;
        //    double-clicking overlayRoot routes fullscreen toggle.
        overlay.autoHideController.hideOverlay(instant = true)
        expect(overlay.autoHideController.isOverlayVisible).toBe(false)
        host.overlayRoot.onPointerDown?.invoke(PointerEvent(x = 60f, y = 60f))
        host.overlayRoot.onPointerUp?.invoke(PointerEvent(x = 60f, y = 60f))
        host.overlayRoot.onClick?.invoke()
        expect(overlay.autoHideController.isOverlayVisible).toBe(true)
        UiTimerScheduler.advanceTimeBy(OverlayInputRouter.DEFAULT_CLICK_DEBOUNCE_MS + 20)
        expect(playPauseCount).toEqual(1)

        overlay.autoHideController.hideOverlay(instant = true)
        host.overlayRoot.onDoubleClick?.invoke()
        expect(overlay.autoHideController.isOverlayVisible).toBe(true)
        expect(fullscreenCount).toEqual(1)

        // 3. Moving or entering on OverlayHostBox itself wakes hidden overlay without mutating setContent target.
        overlay.autoHideController.hideOverlay(instant = true)
        expect(overlay.autoHideController.isOverlayVisible).toBe(false)
        host.onPointerMove?.invoke(PointerEvent(x = 40f, y = 40f))
        expect(overlay.autoHideController.isOverlayVisible).toBe(true)

        host.setContent(nextTarget)
        expect(nextTarget.onPointerEnter).toBeNull()
        expect(nextTarget.onPointerMove).toBeNull()
        expect(nextTarget.onPointerDown).toBeNull()
        overlay.autoHideController.hideOverlay(instant = true)
        expect(overlay.autoHideController.isOverlayVisible).toBe(false)
        host.onPointerEnter?.invoke(PointerEvent(x = 40f, y = 40f))
        expect(overlay.autoHideController.isOverlayVisible).toBe(true)

        host.dispose()

    }

    it("overlayHostBoxDragWhileHudHiddenTriggersSystemMoveWithoutMutatingTargetListenersAndIsolatedControlsStopPropagation") {

        val factory = FakeStageTestFactory()
        GenericUI.initialize(factory)

        val window = Window("Hidden HUD Host Drag")
        val targetSurface = Container("video-surface")
        val overlay = YoutubePlayerOverlay()
        val host = OverlayHostBox(
            content = targetSurface,
            initialOverlay = overlay
        ).apply {
            windowDragEnabled = true
        }
        var playPauseCount = 0
        var fullscreenCount = 0
        host.actions = MediaOverlayActions.applyTo(
            OverlayActions(onToggleFullscreen = { fullscreenCount++ }),
            MediaOverlayActions(onPlayPause = { playPauseCount++ })
        )
        window.setContent(host)
        window.show(factory)

        val fakeWindowImpl = factory.createdWindows.single()

        // targetComponent listeners must remain completely untouched by OverlayHostBox.
        expect(targetSurface.onPointerEnter).toBeNull()
        expect(targetSurface.onPointerMove).toBeNull()
        expect(targetSurface.onPointerDown).toBeNull()
        expect(targetSurface.onPointerUp).toBeNull()
        expect(targetSurface.onClick).toBeNull()
        expect(targetSurface.onDoubleClick).toBeNull()

        // Hide HUD completely, then drag directly on OverlayHostBox (e.g. bubbled from video surface).
        overlay.autoHideController.hideOverlay(instant = true)
        expect(overlay.autoHideController.isOverlayVisible).toBe(false)

        host.onPointerDown?.invoke(PointerEvent(x = 40f, y = 40f, screenX = 100f, screenY = 100f))
        host.onPointerMove?.invoke(PointerEvent(x = 65f, y = 45f, screenX = 125f, screenY = 105f))
        expect(fakeWindowImpl.startSystemMoveCount).toEqual(1)
        expect(overlay.autoHideController.isOverlayVisible).toBe(true)

        host.onPointerUp?.invoke(PointerEvent(x = 65f, y = 45f, screenX = 125f, screenY = 105f))
        host.onClick?.invoke()
        UiTimerScheduler.advanceTimeBy(OverlayInputRouter.DEFAULT_CLICK_DEBOUNCE_MS + 10)
        expect(playPauseCount).toEqual(0)

        // Subsequent single-click and double-click on OverlayHostBox work cleanly without double-firing.
        host.onClick?.invoke()
        host.onClick?.invoke()
        UiTimerScheduler.advanceTimeBy(OverlayInputRouter.DEFAULT_CLICK_DEBOUNCE_MS + 10)
        expect(playPauseCount).toEqual(1)

        host.onDoubleClick?.invoke()
        host.onDoubleClick?.invoke()
        expect(fullscreenCount).toEqual(1)

        // isolateInteractiveComponent stops propagation on pointer down, move, and up while preserving prior handlers.
        val isolatedBtn = Button("Isolated Control")
        var prevDownCount = 0
        var prevMoveCount = 0
        var prevUpCount = 0
        isolatedBtn.onPointerDown = { prevDownCount++ }
        isolatedBtn.onPointerMove = { prevMoveCount++ }
        isolatedBtn.onPointerUp = { prevUpCount++ }
        overlay.inputRouter.isolateInteractiveComponent(isolatedBtn)

        val downEv = PointerEvent(x = 5f, y = 5f)
        val moveEv = PointerEvent(x = 15f, y = 5f)
        val upEv = PointerEvent(x = 15f, y = 5f)
        isolatedBtn.onPointerDown?.invoke(downEv)
        isolatedBtn.onPointerMove?.invoke(moveEv)
        isolatedBtn.onPointerUp?.invoke(upEv)

        expect(downEv.isPropagationStopped).toBe(true)
        expect(moveEv.isPropagationStopped).toBe(true)
        expect(upEv.isPropagationStopped).toBe(true)
        expect(prevDownCount).toEqual(1)
        expect(prevMoveCount).toEqual(1)
        expect(prevUpCount).toEqual(1)

        host.dispose()
        window.close()

    }

    it("touchStageTapIgnoresSameGestureAfterOverlayPointerClickAndSuppressedIsolatedControls") {
        val factory = FakeStageTestFactory()
        GenericUI.initialize(factory)

        val window = Window("Touch Dedup Test")
        val targetSurface = Container("video-surface")
        val overlay = YoutubePlayerOverlay().apply {
            autoHideController.showOverlay(scheduleHide = false)
        }
        val host = OverlayHostBox(
            content = targetSurface,
            initialOverlay = overlay
        )
        window.setContent(host)
        window.show(factory)

        val router = overlay.inputRouter
        router.isTouchPrimaryMode = true
        expect(overlay.autoHideController.isOverlayVisible).toBe(true)

        // Gesture 1: Overlay pointer click toggles HUD true -> false and marks current gesture handled
        router.handlePointerDown(PointerEvent(x = 200f, y = 100f))
        router.handlePointerClick(
            stateProvider = { overlay.state },
            actionsProvider = { overlay.actions }
        )
        expect(overlay.autoHideController.isOverlayVisible).toBe(false)

        // A bubbled handleStageTap in the same gesture must NOT double-toggle HUD back to true
        router.handleStageTap(
            tapX = 200f,
            stageWidth = 400f,
            stateProvider = { overlay.state },
            actionsProvider = { overlay.actions }
        )
        expect(overlay.autoHideController.isOverlayVisible).toBe(false)

        // Gesture 2: Isolated control press/release/click sets isolatedClickSuppressed, suppressing handleStageTap
        overlay.autoHideController.showOverlay(scheduleHide = false)
        expect(overlay.autoHideController.isOverlayVisible).toBe(true)
        val isolatedBtn = Button("Isolated Stage Control")
        router.isolateInteractiveComponent(isolatedBtn)
        isolatedBtn.onPointerDown?.invoke(PointerEvent(x = 10f, y = 10f))
        isolatedBtn.onPointerUp?.invoke(PointerEvent(x = 10f, y = 10f))
        isolatedBtn.onClick?.invoke()
        router.handleStageTap(
            tapX = 200f,
            stageWidth = 400f,
            stateProvider = { overlay.state },
            actionsProvider = { overlay.actions }
        )
        expect(overlay.autoHideController.isOverlayVisible).toBe(true)

        // Gesture 3: Next UI turn + fresh pointer down resets gesture guards so stage taps toggle cleanly (even consecutively)
        UiTimerScheduler.advanceTimeBy(1)
        router.handlePointerDown(PointerEvent(x = 200f, y = 100f))
        router.handlePointerUp(PointerEvent(x = 200f, y = 100f))
        router.handleStageTap(
            tapX = 200f,
            stageWidth = 400f,
            stateProvider = { overlay.state },
            actionsProvider = { overlay.actions }
        )
        expect(overlay.autoHideController.isOverlayVisible).toBe(false)
        router.handleStageTap(
            tapX = 200f,
            stageWidth = 400f,
            stateProvider = { overlay.state },
            actionsProvider = { overlay.actions }
        )
        expect(overlay.autoHideController.isOverlayVisible).toBe(true)

        host.dispose()
        window.close()
    }
}
