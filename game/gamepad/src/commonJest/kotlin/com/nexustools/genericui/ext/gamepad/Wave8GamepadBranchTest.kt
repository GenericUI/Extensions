package com.nexustools.genericui.ext.gamepad

import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.action.DropdownButton
import com.nexustools.genericui.component.dialog.DialogWindow
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.tabs.Tab
import com.nexustools.genericui.component.tabs.TabContainer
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
import com.nexustools.genericui.nativeimpl.surface.StyledComponentNativeImpl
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
import com.nexustools.knode.gamepad.ControllerHardwareProfile
import com.nexustools.knode.gamepad.GamepadAxis2D
import com.nexustools.knode.gamepad.GamepadButton
import com.nexustools.knode.gamepad.GamepadFrameSnapshot
import com.nexustools.knode.gamepad.GamepadManager
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private open class W8PadStubNativeImpl(val tag: String) : NativeImpl<Any> {
    override val nativeWidget: Any = tag
    override val componentClassPrefix: String = tag
    override var isDisposed: Boolean = false
    var testBounds: Rect = Rect.ZERO
    private var className: String = ""
    private var visible: Boolean = true
    private var enabled: Boolean = true
    private var hovered: Boolean = false
    private var focused: Boolean = false
    private var focusable: Boolean = true
    private var activePressed: Boolean = false
    private var tooltip: String? = null

    override fun dispose() { isDisposed = true }
    override fun setClass(className: String) { this.className = className }
    override fun getClass(): String = className
    override fun addClass(className: String) {}
    override fun removeClass(className: String) {}
    override fun hasClass(className: String): Boolean = false
    override fun setVisible(visible: Boolean) { this.visible = visible }
    override fun isVisible(): Boolean = visible
    override fun setEnabled(enabled: Boolean) { this.enabled = enabled }
    override fun isEnabled(): Boolean = enabled
    override fun setHoveredState(hovered: Boolean) { this.hovered = hovered }
    override fun isHoveredState(): Boolean = hovered
    override fun setFocusedState(focused: Boolean) { this.focused = focused }
    override fun isFocusedState(): Boolean = focused
    override fun setFocusable(focusable: Boolean) { this.focusable = focusable }
    override fun isFocusable(): Boolean = focusable
    override fun setActivePressedState(active: Boolean) { this.activePressed = active }
    override fun isActivePressedState(): Boolean = activePressed
    override fun setTooltipText(tooltip: String?) { this.tooltip = tooltip }
    override fun getTooltipText(): String? = tooltip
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

private class W8PadContainerImpl(prefix: String) : W8PadStubNativeImpl(prefix), ContainerNativeImpl<Any> {
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}

private class W8PadScrollViewImpl : W8PadStubNativeImpl("scroll-view"), ScrollViewNativeImpl<Any> {
    private var sx: Int = 0
    private var sy: Int = 0
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
    override fun setScrollPosition(x: Int, y: Int, smooth: Boolean) { sx = x; sy = y }
    override fun getScrollX(): Int = sx
    override fun getScrollY(): Int = sy
    override fun scrollToBottom() {}
}

private class W8PadButtonImpl(prefix: String) : W8PadStubNativeImpl(prefix), ButtonNativeImpl<Any> {
    private var t: String = ""
    private var ic: String? = null
    override fun setText(text: String) { t = text }
    override fun getText(): String = t
    override fun setIcon(icon: String?) { ic = icon }
    override fun getIcon(): String? = ic
}

private class W8PadDropdownImpl : W8PadStubNativeImpl("dropdown"), DropdownNativeImpl<Any> {
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
    override fun setLabel(label: String) {}
    override fun setItems(items: List<Pair<String, String>>) {}
    override fun setOnItemSelected(listener: ((String) -> Unit)?) {}
}

private class W8PadTabImpl : W8PadStubNativeImpl("tab"), TabNativeImpl<Any> {
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
    override fun setTabIdNative(id: String) {}
    override fun setTitleNative(title: String) {}
    override fun setIconNative(icon: String?) {}
    override fun setTooltipNative(tooltip: String?) {}
    override fun setClosableNative(closable: Boolean) {}
    override fun setDirtyNative(dirty: Boolean) {}
    override fun setPinnedNative(pinned: Boolean) {}
    override fun setEditableNative(editable: Boolean) {}
    override fun setBadgeNative(badgeText: String?, variantCss: String?) {}
    override fun setSelectedNative(selected: Boolean) {}
    override fun setCustomHeaderComponentNative(customImpl: NativeImpl<*>?) {}
    override fun setOnCloseClicked(listener: (() -> Unit)?) {}
    override fun setOnTitleEdited(listener: ((String) -> Unit)?) {}
}

private class W8PadTabContainerImpl : W8PadStubNativeImpl("tab-container"), TabContainerNativeImpl<Any> {
    private var sel: Int = 0
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
    override fun addTabNative(title: String, contentImpl: NativeImpl<*>, index: Int) {}
    override fun removeTabNative(index: Int) {}
    override fun setTabTitleNative(index: Int, title: String) {}
    override fun setSelectedTabIndex(index: Int, fadeTransition: Boolean) { sel = index }
    override fun getSelectedTabIndex(): Int = sel
    override fun setOnTabSelected(listener: ((Int) -> Unit)?) {}
}

private class W8PadAppImpl : ApplicationNativeImpl<Any> {
    override val nativeApplication: Any = "app"
    private var mode = ThemeMode.AUTO
    override fun setThemeMode(mode: ThemeMode) { this.mode = mode }
    override fun getThemeMode(): ThemeMode = mode
    override fun runEventLoop(onStarted: () -> Unit) { onStarted() }
    override fun exitApplication(exitCode: Int) {}
    override fun dispose() {}
}

private class W8PadWindowImpl : W8PadStubNativeImpl("win"), WindowNativeImpl<Any> {
    override val supportsCustomTitleBar: Boolean = true
    override val supportsEmbeddedMenuBarInTitleBar: Boolean = true
    override val supportsMultiWindow: Boolean = true
    private var t = "Win"
    private var sz = Size(640, 480)
    private var st = WindowState.NORMAL
    private var fs = false
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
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

private class W8PadDialogImpl : W8PadStubNativeImpl("dlg"), DialogWindowNativeImpl<Any> {
    private var t = "Dlg"
    private var st = DialogPresentationStyle.MODAL_CENTERED
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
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

private class W8GamepadNativeFactory : NativeFactory {
    private fun unsupported(): Nothing = throw UnsupportedOperationException("unused")
    override val backendTarget: BackendTarget = BackendTarget.Swing
    override val supportsDialogWindows: Boolean = true
    override fun createApplication(): ApplicationNativeImpl<*> = W8PadAppImpl()
    override fun createWindow(): WindowNativeImpl<*> = W8PadWindowImpl()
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
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = W8PadContainerImpl(classPrefix)
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> = unsupported()
    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> = unsupported()
    override fun createBookContainer(): BookContainerNativeImpl<*> = unsupported()
    override fun createScrollView(): ScrollViewNativeImpl<*> = W8PadScrollViewImpl()
    override fun createDivider(): DividerNativeImpl<*> = unsupported()
    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> = unsupported()
    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = unsupported()
    override fun createImage(): ImageNativeImpl<*> = unsupported()
    override fun createTable(): TableNativeImpl<*> = unsupported()
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> = W8PadButtonImpl(classPrefix)
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> = unsupported()
    override fun createDropdown(): DropdownNativeImpl<*> = W8PadDropdownImpl()
    override fun createTextInput(multiline: Boolean): TextInputNativeImpl<*> = unsupported()
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String): StyledTextInputNativeImpl<*> = unsupported()
    override fun createSelect(): SelectNativeImpl<*> = unsupported()
    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean): CheckboxNativeImpl<*> = unsupported()
    override fun createRangeSlider(): RangeSliderNativeImpl<*> = unsupported()
    override fun createTab(closable: Boolean): TabNativeImpl<*> = W8PadTabImpl()
    override fun createTabContainer(): TabContainerNativeImpl<*> = W8PadTabContainerImpl()
    override fun createNavbar(): NavbarNativeImpl<*> = unsupported()
    override fun createBottomNavigationBar(): BottomNavigationBarNativeImpl<*> = unsupported()
    override fun createProgressBar(): ProgressBarNativeImpl<*> = unsupported()
    override fun createSpinner(): SpinnerNativeImpl<*> = unsupported()
    override fun createPopover(): PopoverNativeImpl<*> = unsupported()
    override fun createDialogWindow(): DialogWindowNativeImpl<*> = W8PadDialogImpl()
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

private fun w8SetBounds(c: AbstractComponent, bounds: Rect) {
    (c.ensureNativeImpl() as? W8PadStubNativeImpl)?.testBounds = bounds
}

private fun w8PadSnap(
    mask: Int = 0,
    justPressedMask: Int = 0,
    lx: Float = 0f,
    ly: Float = 0f,
    rx: Float = 0f,
    ry: Float = 0f
): GamepadFrameSnapshot = GamepadFrameSnapshot(
    playerIndex = 0,
    connected = true,
    profile = ControllerHardwareProfile.XBOX_ONE_SERIES,
    pressedButtonsMask = mask,
    justPressedButtonsMask = justPressedMask,
    leftStick = GamepadAxis2D(lx, ly),
    rightStick = GamepadAxis2D(rx, ry)
)

private class W8DisposableContainer : Container() {
    override var isDisposed: Boolean = false
    override fun dispose() {
        isDisposed = true
        super.dispose()
    }
}

private class W8DisposableButton : Button("Disposed") {
    override var isDisposed: Boolean = false
    override fun dispose() {
        isDisposed = true
        super.dispose()
    }
}

@JestSuite
val wave8GamepadBranchSuite: JestSuiteNode = jestSuite("Wave8GamepadBranchTest") {

    afterEach {
        Animator.cancelAllAnimations()
        InputFocusManager.reset()
        GenericUI.resetForTests()
        GenericUI.activeFactory = null
    }

    it("covers enableGamepadUiNavigation autoStart true/false variants and GamepadUiNavigator edge branches") {
        GenericUI.initialize(W8GamepadNativeFactory())

        // Container with activeFactory != null (autoStart = true)
        val cAuto = Container().enableGamepadUiNavigation()
        expect(cAuto.isRunning).toBe(true)
        cAuto.detach()

        // Application, Window, DialogWindow with explicit autoStart = false
        val appNoStart = Application(title = "A").enableGamepadUiNavigation(autoStart = false)
        expect(appNoStart.isRunning).toBe(false)
        appNoStart.detach()

        val winNoStart = Window("W").enableGamepadUiNavigation(autoStart = false)
        expect(winNoStart.isRunning).toBe(false)
        winNoStart.detach()

        val dlgNoStart = DialogWindow("D").enableGamepadUiNavigation(autoStart = false)
        expect(dlgNoStart.isRunning).toBe(false)
        dlgNoStart.detach()

        // Disposed root start() no-op
        val dispRoot = W8DisposableContainer()
        val dispNav = GamepadUiNavigator(root = dispRoot, gamepadManager = GamepadManager())
        dispRoot.dispose()
        dispNav.start()
        expect(dispNav.isRunning).toBe(false)

        // Empty root processFrame with A / LB / RB pressed, plus focus clearing on A click
        val root = Container()
        val nav = GamepadUiNavigator(root = root, gamepadManager = GamepadManager())
        nav.processFrame(
            w8PadSnap(
                mask = GamepadButton.A.bitMask or GamepadButton.LEFT_BUMPER.bitMask,
                justPressedMask = GamepadButton.A.bitMask or GamepadButton.LEFT_BUMPER.bitMask
            )
        )
        nav.processFrame(
            w8PadSnap(
                mask = GamepadButton.RIGHT_BUMPER.bitMask,
                justPressedMask = GamepadButton.RIGHT_BUMPER.bitMask
            )
        )
        expect(nav.focusedComponent).toBeNull()

        val btn = Button("SelfRemove")
        w8SetBounds(btn, Rect(10, 10, 100, 30))
        btn.onClick = {
            root.removeChild(btn)
        }
        root.addChild(btn)
        nav.setFocusedComponent(btn)
        // Same target setFocusedComponent is a no-op
        nav.setFocusedComponent(btn)
        // DPAD_RIGHT with single measured candidate -> resolveNextFocus returns null
        nav.processFrame(w8PadSnap(mask = GamepadButton.DPAD_RIGHT.bitMask))
        expect(nav.focusedComponent).toBe(btn)
        // Pressing A removes btn -> reconcileFocusAfterTreeMutation sets focusedComponent to null
        nav.processFrame(w8PadSnap(mask = GamepadButton.A.bitMask, justPressedMask = GamepadButton.A.bitMask))
        expect(nav.focusedComponent).toBeNull()
    }

    it("covers DefaultSpatialGamepadUiNavigationStrategy modal, bounds, Dropdown, Tab, and ScrollView branches") {
        GenericUI.initialize(W8GamepadNativeFactory())
        val strategy = DefaultSpatialGamepadUiNavigationStrategy()

        // Window with hidden/non-modal/unshown DialogWindow + onCancel
        val win = Window("Main")
        val nonModalDlg = DialogWindow(title = "NonModal", modal = false)
        nonModalDlg.open(win)
        val hiddenModalDlg = DialogWindow(title = "HiddenModal", modal = true)
        hiddenModalDlg.open(win)
        hiddenModalDlg.isVisible = false
        expect(strategy.resolveActiveModalScope(win)).toBe(win)
        // Hide nonModalDlg too so onCancel skips both attachedDialogWindows
        nonModalDlg.isVisible = false
        expect(strategy.onCancel(null, win, w8PadSnap())).toBe(false)
        // DialogWindow as root when not shown
        val unshownDlg = DialogWindow(title = "Unshown", modal = true)
        expect(strategy.onCancel(null, unshownDlg, w8PadSnap())).toBe(false)

        // InputFocusManager.isTypingInTextInput true with focused == null
        InputFocusManager.setEditableInputFocused(true)
        expect(strategy.onCancel(null, win, w8PadSnap())).toBe(true)
        expect(InputFocusManager.isTypingInTextInput).toBe(false)

        // discoverFocusableComponents skipping invisible/disabled/disposed children
        val hostWin = Window("BoundsHost")
        val container = Container()
        hostWin.setContent(container)
        hostWin.show()

        val hiddenBtn = Button("Hidden").apply { isVisible = false }
        val disabledBtn = Button("Disabled").apply { isEnabled = false }
        val disposedBtn = W8DisposableButton().apply { dispose() }
        val zeroWidthBtn = Button("ZeroW")
        val zeroHeightBtn = Button("ZeroH")
        val overlapBtn = Button("Overlap")
        val mainBtn = Button("Main")
        val farBtn = Button("Far")
        container.addChild(hiddenBtn)
        container.addChild(disabledBtn)
        container.addChild(disposedBtn)
        container.addChild(zeroWidthBtn)
        container.addChild(zeroHeightBtn)
        container.addChild(overlapBtn)
        container.addChild(mainBtn)
        container.addChild(farBtn)
        w8SetBounds(zeroWidthBtn, Rect(0, 0, 0, 30))
        w8SetBounds(zeroHeightBtn, Rect(0, 0, 30, 0))
        w8SetBounds(overlapBtn, Rect(10, 10, 50, 30))
        w8SetBounds(mainBtn, Rect(10, 10, 50, 30))
        w8SetBounds(farBtn, Rect(200, 10, 50, 30))

        val discovered = strategy.discoverFocusableComponents(container)
        expect(discovered.size).toEqual(5) // zeroWidth, zeroHeight, overlap, main, far

        // resolveNextFocus branches: empty candidates, 0-width current, 0-size cand, identical (x, y), and measured skip 0-size
        expect(strategy.resolveNextFocus(mainBtn, GamepadNavDirection.RIGHT, emptyList())).toBeNull()
        expect(strategy.resolveNextFocus(zeroWidthBtn, GamepadNavDirection.DOWN, discovered)).toBe(zeroHeightBtn)
        expect(strategy.resolveNextFocus(zeroHeightBtn, GamepadNavDirection.UP, discovered)).toBe(zeroWidthBtn)
        expect(strategy.resolveNextFocus(mainBtn, GamepadNavDirection.RIGHT, listOf(mainBtn, zeroWidthBtn, zeroHeightBtn, overlapBtn))).toBe(zeroWidthBtn)
        expect(strategy.resolveNextFocus(mainBtn, GamepadNavDirection.LEFT, listOf(mainBtn, zeroWidthBtn, zeroHeightBtn, farBtn))).toBeNull()

        // onFocusChanged with previous === current
        strategy.onFocusChanged(mainBtn, mainBtn, container)
        expect(mainBtn.isFocused).toBe(true)

        // onActivate disabled / invisible / empty DropdownButton
        expect(strategy.onActivate(disabledBtn, container, w8PadSnap())).toBe(false)
        expect(strategy.onActivate(hiddenBtn, container, w8PadSnap())).toBe(false)
        val emptyDropdown = DropdownButton("EmptyDD")
        expect(strategy.onActivate(emptyDropdown, container, w8PadSnap())).toBe(true)

        // TabContainer with non-selectable / disabled / invisible tabs + hidden wrapper skipped in findFirstVisible*
        val hiddenWrap = Container().apply { isVisible = false }
        hiddenWrap.addChild(TabContainer())
        hiddenWrap.addChild(ScrollView())
        val disabledWrap = Container().apply { isEnabled = false }
        disabledWrap.addChild(TabContainer())
        disabledWrap.addChild(ScrollView())
        container.addChild(hiddenWrap)
        container.addChild(disabledWrap)

        val tabs = TabContainer()
        val t1 = Tab(title = "One")
        val t2 = object : Tab(title = "Two") {
            override val isSelectable: Boolean = false
        }
        val t3 = Tab(title = "Three").apply { isEnabled = false }
        val t4 = Tab(title = "Four")
        val t5 = Tab(title = "Five")
        tabs.addTab(t1, Container())
        tabs.addTab(t2, Container())
        tabs.addTab(t3, Container())
        tabs.addTab(t4, Container())
        tabs.addTab(t5, Container())
        container.addChild(tabs)
        t4.isVisible = false

        expect(strategy.onTabCycle(container, +1, w8PadSnap())).toBe(true)
        expect(tabs.selectedIndex).toEqual(4) // skips t2, t3, t4
        expect(strategy.onContinuousInput(mainBtn, container, w8PadSnap(rx = 0.5f, ry = 0.5f), 0.1f)).toBe(false)
    }
}
