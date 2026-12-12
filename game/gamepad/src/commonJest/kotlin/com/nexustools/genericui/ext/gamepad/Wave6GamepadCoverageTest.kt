package com.nexustools.genericui.ext.gamepad

import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.action.DropdownButton
import com.nexustools.genericui.component.dialog.DialogWindow
import com.nexustools.genericui.component.form.Select
import com.nexustools.genericui.component.form.SelectOption
import com.nexustools.genericui.component.form.Slider
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.dialog.DialogPresentationStyle
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.event.InputFocusManager
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.gamepad.ui.DefaultSpatialGamepadUiNavigationStrategy
import com.nexustools.genericui.ext.gamepad.ui.GamepadNavDirection
import com.nexustools.genericui.ext.gamepad.ui.GamepadUiNavigator
import com.nexustools.genericui.ext.gamepad.ui.enableGamepadUiNavigation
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
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.WindowConfiguration
import com.nexustools.knode.gamepad.GamepadAxis2D
import com.nexustools.knode.gamepad.GamepadButton
import com.nexustools.knode.gamepad.GamepadFrameSnapshot
import com.nexustools.knode.gamepad.GamepadManager
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private open class Wave6PadStubNativeImpl(tag: String) : NativeImpl<Any> {
    override val nativeWidget: Any = tag
    override val componentClassPrefix: String = tag
    private var classes: String = ""
    private var visible: Boolean = true
    private var enabled: Boolean = true
    private var tooltip: String? = null
    private var focused: Boolean = false
    var testBounds: Rect = Rect.ZERO
    var scrollPosX: Int = 0
    var scrollPosY: Int = 0
    override fun setClass(className: String) { classes = className }
    override fun getClass(): String = classes
    override fun addClass(className: String) {}
    override fun removeClass(className: String) {}
    override fun hasClass(className: String): Boolean = false
    override fun setVisible(visible: Boolean) { this.visible = visible }
    override fun isVisible(): Boolean = visible
    override fun setEnabled(enabled: Boolean) { this.enabled = enabled }
    override fun isEnabled(): Boolean = enabled
    override fun setTooltipText(tooltip: String?) { this.tooltip = tooltip }
    override fun getTooltipText(): String? = tooltip
    override fun getBounds(): Rect = testBounds
    override fun applyComputedStyle(style: ComputedStyle) {}
    override fun setFocusedState(focused: Boolean) { this.focused = focused }
    override fun isFocusedState(): Boolean = focused
    override fun setOnClick(listener: (() -> Unit)?) {}
    override fun setOnDoubleClick(listener: (() -> Unit)?) {}
    override fun setOnContextMenu(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerDown(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerMove(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerUp(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnWheel(listener: ((WheelEvent) -> Unit)?) {}
    override fun setOnKeyDown(listener: ((KeyEvent) -> Unit)?) {}
    override fun setOnKeyUp(listener: ((KeyEvent) -> Unit)?) {}
    override fun dispose() {}
}

private open class Wave6PadContainerImpl(prefix: String) : Wave6PadStubNativeImpl(prefix), ContainerNativeImpl<Any> {
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
    override fun setScrollPosition(x: Int, y: Int, smooth: Boolean) { scrollPosX = x; scrollPosY = y }
    override fun getScrollX(): Int = scrollPosX
    override fun getScrollY(): Int = scrollPosY
    override fun getScrollWidth(): Int = 800
    override fun getScrollHeight(): Int = 800
}

private class Wave6PadScrollViewImpl : Wave6PadContainerImpl("scroll"), ScrollViewNativeImpl<Any> {
    override fun scrollToBottom() { scrollPosY = 800 }
}

private class Wave6PadButtonImpl(prefix: String) : Wave6PadStubNativeImpl(prefix), ButtonNativeImpl<Any> {
    private var t = ""
    private var i: String? = null
    override fun setText(text: String) { t = text }
    override fun getText(): String = t
    override fun setIcon(icon: String?) { i = icon }
    override fun getIcon(): String? = i
}

private class Wave6PadDropdownImpl : Wave6PadContainerImpl("dropdown"), DropdownNativeImpl<Any> {
    override fun setLabel(label: String) {}
    override fun setItems(items: List<Pair<String, String>>) {}
    override fun setOnItemSelected(listener: ((String) -> Unit)?) {}
}

private class Wave6PadSelectImpl : Wave6PadStubNativeImpl("select"), SelectNativeImpl<Any> {
    private var sel: String? = null
    override fun setOptions(options: List<Pair<String, String>>) {}
    override fun setSelectedValue(value: String?) { sel = value }
    override fun getSelectedValue(): String? = sel
    override fun setOnSelectionChanged(listener: ((String) -> Unit)?) {}
}

private class Wave6PadSliderImpl : Wave6PadStubNativeImpl("range"), RangeSliderNativeImpl<Any> {
    private var v = 0.0
    override fun setRange(min: Double, max: Double, step: Double) {}
    override fun setValue(value: Double) { v = value }
    override fun getValue(): Double = v
    override fun setOnValueChanged(listener: ((Double) -> Unit)?) {}
}

private class Wave6PadTextInputImpl : Wave6PadStubNativeImpl("text"), TextInputNativeImpl<Any> {
    private var v = ""
    private var ph = ""
    private var lbl: String? = null
    override fun setValue(value: String) { v = value }
    override fun getValue(): String = v
    override fun setPlaceholder(placeholder: String) { ph = placeholder }
    override fun getPlaceholder(): String = ph
    override fun setLabel(label: String?) { lbl = label }
    override fun getLabel(): String? = lbl
    override fun setReadOnly(readOnly: Boolean) {}
    override fun setPasswordMode(password: Boolean) {}
    override fun setMultiline(multiline: Boolean) {}
    override fun setOnValueChanged(listener: ((String) -> Unit)?) {}
    override fun setOnSubmit(listener: ((String) -> Unit)?) {}
}

private class Wave6PadAppImpl : ApplicationNativeImpl<Any> {
    override val nativeApplication: Any = "app"
    private var mode = ThemeMode.AUTO
    override fun setThemeMode(mode: ThemeMode) { this.mode = mode }
    override fun getThemeMode(): ThemeMode = mode
    override fun runEventLoop(onStarted: () -> Unit) { onStarted() }
    override fun exitApplication(exitCode: Int) {}
    override fun dispose() {}
}

private class Wave6PadWindowImpl : Wave6PadContainerImpl("win"), WindowNativeImpl<Any> {
    override val supportsCustomTitleBar: Boolean = true
    override val supportsEmbeddedMenuBarInTitleBar: Boolean = false
    override val supportsMultiWindow: Boolean = true
    private var t = "Win"
    private var sz = Size(640, 480)
    private var st = WindowState.NORMAL
    private var fs = false
    override fun setTitle(title: String) { t = title }
    override fun getTitle(): String = t
    override fun setWindowSize(size: Size) { sz = size }
    override fun getWindowSize(): Size = sz
    override fun setWindowState(state: WindowState) { st = state }
    override fun getWindowState(): WindowState = st
    override fun setFullscreen(fullscreen: Boolean, cutoutMode: DisplayCutoutMode) { fs = fullscreen }
    override fun isFullscreen(): Boolean = fs
    override fun applyTitleBarInstructions(titleBar: TitleBar?) {}
    override fun setMenuBarNative(menuBarImpl: MenuBarNativeImpl<*>?) {}
    override fun setNavBarNative(navBarImpl: NativeImpl<*>?) {}
    override fun setBottomNavigationBarNative(bottomNavImpl: NativeImpl<*>?) {}
    override fun showWindow() {}
    override fun closeWindow() {}
    override fun setOnWindowResize(listener: ((WindowConfiguration) -> Unit)?) {}
    override fun setOnWindowFocusChanged(listener: ((Boolean) -> Unit)?) {}
    override fun setOnWindowCloseRequested(listener: (() -> Boolean)?) {}
}

private class Wave6PadDialogImpl : Wave6PadContainerImpl("dlg"), DialogWindowNativeImpl<Any> {
    private var t = "Dlg"
    private var st = DialogPresentationStyle.MODAL_CENTERED
    override fun setTitle(title: String) { t = title }
    override fun getTitle(): String = t
    override fun setPresentationStyle(style: DialogPresentationStyle) { st = style }
    override fun getPresentationStyle(): DialogPresentationStyle = st
    override fun setModal(modal: Boolean) {}
    override fun setFullscreen(fullscreen: Boolean) {}
    override fun showDialog(ownerWindow: WindowNativeImpl<*>?) {}
    override fun closeDialog() {}
    override fun setOnDialogClosed(listener: (() -> Unit)?) {}
}

private class Wave6GamepadNativeFactory : NativeFactory {
    private fun unsupported(): Nothing = throw UnsupportedOperationException("unused")
    override val backendTarget: BackendTarget = BackendTarget.Swing
    override fun createApplication(): ApplicationNativeImpl<*> = Wave6PadAppImpl()
    override fun createWindow(): WindowNativeImpl<*> = Wave6PadWindowImpl()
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
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = Wave6PadContainerImpl(classPrefix)
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> = unsupported()
    override fun createBookContainer(): BookContainerNativeImpl<*> = unsupported()
    override fun createScrollView(): ScrollViewNativeImpl<*> = Wave6PadScrollViewImpl()
    override fun createDivider(): DividerNativeImpl<*> = unsupported()
    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> = unsupported()
    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = unsupported()
    override fun createImage(): ImageNativeImpl<*> = unsupported()
    override fun createTable(): TableNativeImpl<*> = unsupported()
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> = Wave6PadButtonImpl(classPrefix)
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> = unsupported()
    override fun createDropdown(): DropdownNativeImpl<*> = Wave6PadDropdownImpl()
    override fun createTextInput(multiline: Boolean): TextInputNativeImpl<*> = Wave6PadTextInputImpl()
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String): StyledTextInputNativeImpl<*> = unsupported()
    override fun createSelect(): SelectNativeImpl<*> = Wave6PadSelectImpl()
    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean): CheckboxNativeImpl<*> = unsupported()
    override fun createRangeSlider(): RangeSliderNativeImpl<*> = Wave6PadSliderImpl()
    override fun createTab(closable: Boolean): TabNativeImpl<*> = unsupported()
    override fun createTabContainer(): TabContainerNativeImpl<*> = unsupported()
    override fun createNavbar(): NavbarNativeImpl<*> = unsupported()
    override fun createBottomNavigationBar(): BottomNavigationBarNativeImpl<*> = unsupported()
    override fun createProgressBar(): ProgressBarNativeImpl<*> = unsupported()
    override fun createSpinner(): SpinnerNativeImpl<*> = unsupported()
    override fun createPopover(): PopoverNativeImpl<*> = unsupported()
    override fun createDialogWindow(): DialogWindowNativeImpl<*> = Wave6PadDialogImpl()
    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = unsupported()
    override fun createStandardDialogs(): StandardDialogsNativeImpl = unsupported()
    override fun createLazyList(): LazyListNativeImpl<*> = unsupported()
    override fun createLazyGrid(): LazyGridNativeImpl<*> = unsupported()
    override fun createTreeView(): TreeViewNativeImpl<*> = unsupported()
    override fun createPermissionManager(): PermissionManagerNativeImpl = unsupported()
    override fun createSystemTray(): SystemTrayNativeImpl = unsupported()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = unsupported()
}

private fun padSnap(
    mask: Int = 0,
    lx: Float = 0f,
    ly: Float = 0f,
    rx: Float = 0f,
    ry: Float = 0f
): GamepadFrameSnapshot = GamepadFrameSnapshot(
    playerIndex = 0,
    connected = true,
    pressedButtonsMask = mask,
    leftStick = GamepadAxis2D(lx, ly),
    rightStick = GamepadAxis2D(rx, ry)
)

private class Wave6DisposableRootContainer : Container() {
    override var isDisposed: Boolean = false
    override fun dispose() {
        isDisposed = true
        super.dispose()
    }
}

@JestSuite
val wave6GamepadCoverageSuite: JestSuiteNode = jestSuite("Wave6GamepadCoverageTest") {

    afterEach {
        InputFocusManager.reset()
        GenericUI.resetForTests()
        GenericUI.activeFactory = null
    }

    it("exercises default arguments of enableGamepadUiNavigation on Container, Window, DialogWindow, and Application") {
        GenericUI.activeFactory = null
        val cNav = Container().enableGamepadUiNavigation()
        expect(cNav.isRunning).toBe(false)
        expect(cNav.gamepadManager).toBe(GamepadManager.shared)
        cNav.detach()

        GenericUI.initialize(Wave6GamepadNativeFactory())
        val app = Application(title = "Wave6App")
        val appNav = app.enableGamepadUiNavigation()
        expect(appNav.isRunning).toBe(true)
        appNav.detach()

        val win = Window("Wave6Win")
        val winNav = win.enableGamepadUiNavigation()
        expect(winNav.isRunning).toBe(true)
        winNav.detach()

        val dlg = DialogWindow("Wave6Dlg")
        val dlgNav = dlg.enableGamepadUiNavigation()
        expect(dlgNav.isRunning).toBe(true)
        dlgNav.detach()
    }

    it("exercises GamepadUiNavigator default step/processFrame, slider bounds limits, and VBlank auto-stop on dispose") {
        GenericUI.initialize(Wave6GamepadNativeFactory())
        val mgr = GamepadManager()
        val root = Wave6DisposableRootContainer()
        val slider = Slider(value = 0.0, min = 0.0, max = 10.0, step = 10.0)
        root.addChild(slider)

        val strategy = DefaultSpatialGamepadUiNavigationStrategy()
        strategy.scrollSpeedPxPerSecond = 400f
        expect(strategy.scrollSpeedPxPerSecond).toEqual(400f)
        strategy.onUnhandledCancel = {}
        expect(strategy.onUnhandledCancel != null).toBe(true)

        val nav = GamepadUiNavigator(root = root, gamepadManager = mgr, strategy = strategy)
        expect(nav.root).toBe(root)
        expect(nav.gamepadManager).toBe(mgr)
        expect(nav.playerIndex).toEqual(0)
        expect(nav.stickThreshold).toEqual(0.55f)
        expect(nav.initialRepeatDelaySeconds).toEqual(0.35f)
        expect(nav.repeatIntervalSeconds).toEqual(0.12f)

        nav.strategy = strategy
        nav.setFocusedComponent(slider)

        // Default processFrame(frame) and step()
        nav.processFrame(padSnap(mask = GamepadButton.DPAD_LEFT.bitMask)) // at min -> false
        expect(slider.value).toEqual(0.0)
        nav.processFrame(padSnap(mask = GamepadButton.DPAD_RIGHT.bitMask)) // 0 -> 10
        expect(slider.value).toEqual(10.0)
        nav.processFrame(padSnap(mask = 0))
        nav.processFrame(padSnap(mask = GamepadButton.DPAD_RIGHT.bitMask)) // at max -> false
        expect(slider.value).toEqual(10.0)
        nav.processFrame(padSnap(mask = GamepadButton.DPAD_UP.bitMask)) // UP on slider -> false
        nav.step()

        // Start VBlank and advance with zero delta and then dispose root to trigger auto-stop in VBlank callback
        nav.start()
        Animator.advanceTimeBy(0.0)
        root.dispose()
        Animator.advanceTimeBy(16.0)
        expect(nav.isRunning).toBe(false)
    }

    it("exercises DefaultSpatialGamepadUiNavigationStrategy Select cycling, TextField focus, empty DropdownButton, and nested ScrollView discovery") {
        GenericUI.initialize(Wave6GamepadNativeFactory())
        val strategy = DefaultSpatialGamepadUiNavigationStrategy()
        val root = Container()
        val select = Select(
            options = listOf(
                SelectOption("a", "Alpha"),
                SelectOption("b", "Beta", disabled = true),
                SelectOption("c", "Gamma")
            ),
            selectedValue = "a"
        )
        var selectedCallback: String? = null
        select.onSelectionChanged = { selectedCallback = it }

        val emptyDropdown = DropdownButton("Empty")
        val plainButton = Button("Plain")
        val inertPanel = Container()
        val textA = TextField("one").apply { isFocusable = true }
        val textB = TextField("two").apply { isFocusable = true }
        val hiddenContainer = Container().apply { isVisible = false }
        val hiddenScroll = ScrollView()
        hiddenContainer.addChild(hiddenScroll)

        val visibleWrapper = Container()
        val nestedScroll = ScrollView()
        visibleWrapper.addChild(nestedScroll)

        root.addChild(select)
        root.addChild(emptyDropdown)
        root.addChild(plainButton)
        root.addChild(inertPanel)
        root.addChild(textA)
        root.addChild(textB)
        root.addChild(hiddenContainer)
        root.addChild(visibleWrapper)

        val frame = padSnap(rx = 0.7f, ry = 0.3f)
        // Select cycling: a -> c -> a
        expect(strategy.onActivate(select, root, frame)).toBe(true)
        expect(select.selectedValue).toEqual("c")
        expect(selectedCallback).toEqual("c")
        expect(strategy.onActivate(select, root, frame)).toBe(true)
        expect(select.selectedValue).toEqual("a")

        // Empty DropdownButton, default Button action, & inert Container
        expect(strategy.onActivate(emptyDropdown, root, frame)).toBe(true)
        expect(strategy.onActivate(plainButton, root, frame)).toBe(true)
        expect(strategy.onActivate(inertPanel, root, frame)).toBe(false)

        // Focus transition between two text inputs
        strategy.onFocusChanged(null, textA, root)
        expect(InputFocusManager.isTypingInTextInput).toBe(true)
        strategy.onFocusChanged(textA, textB, root)
        expect(InputFocusManager.isTypingInTextInput).toBe(true)
        strategy.onFocusChanged(textB, null, root)
        expect(InputFocusManager.isTypingInTextInput).toBe(false)

        // Continuous input finds nestedScroll inside sibling visibleWrapper (skipping hiddenContainer)
        expect(strategy.trackedScrollOffset(nestedScroll)).toEqual(GamepadAxis2D(0f, 0f))
        expect(strategy.onContinuousInput(plainButton, root, frame, 0.1f)).toBe(true)
        expect(strategy.trackedScrollOffset(nestedScroll).x > 30f).toBe(true)

        // Unmeasured focus navigation with RIGHT/LEFT and invalid current
        val cands = listOf<AbstractComponent>(select, plainButton)
        expect(strategy.resolveNextFocus(plainButton, GamepadNavDirection.RIGHT, cands)).toBe(select)
        expect(strategy.resolveNextFocus(select, GamepadNavDirection.LEFT, cands)).toBe(plainButton)
        expect(strategy.resolveNextFocus(inertPanel, GamepadNavDirection.RIGHT, cands)).toBe(select)
    }
}
