package com.nexustools.genericui.ext.gamepad

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.action.DropdownButton
import com.nexustools.genericui.component.dialog.DialogWindow
import com.nexustools.genericui.component.form.CheckBox
import com.nexustools.genericui.component.form.RadioButton
import com.nexustools.genericui.component.form.RadioGroup
import com.nexustools.genericui.component.form.Select
import com.nexustools.genericui.component.form.SelectOption
import com.nexustools.genericui.component.form.Slider
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.MenuItem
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
import com.nexustools.genericui.event.KeyShortcut
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.gamepad.ui.DefaultSpatialGamepadUiNavigationStrategy
import com.nexustools.genericui.ext.gamepad.ui.GamepadNavDirection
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
import com.nexustools.knode.gamepad.GamepadLayoutMapper
import com.nexustools.knode.gamepad.GamepadManager
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private open class DepthStubNativeImpl(tag: String) : NativeImpl<Any> {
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
    var scrollMaxW: Int = 600
    var scrollMaxH: Int = 600

    override fun setClass(className: String) { classes = className }
    override fun getClass(): String = classes
    override fun addClass(className: String) {
        if (!hasClass(className)) classes = (classes.split(' ') + className).filter { it.isNotBlank() }.joinToString(" ")
    }
    override fun removeClass(className: String) {
        classes = classes.split(' ').filter { it.isNotBlank() && it != className }.joinToString(" ")
    }
    override fun hasClass(className: String): Boolean = classes.split(' ').any { it == className }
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

private open class DepthContainerNativeImpl(prefix: String) : DepthStubNativeImpl(prefix), ContainerNativeImpl<Any> {
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
    override fun setScrollPosition(x: Int, y: Int, smooth: Boolean) {
        scrollPosX = x
        scrollPosY = y
    }
    override fun getScrollX(): Int = scrollPosX
    override fun getScrollY(): Int = scrollPosY
    override fun getScrollWidth(): Int = scrollMaxW
    override fun getScrollHeight(): Int = scrollMaxH
}

private class DepthScrollViewNativeImpl : DepthContainerNativeImpl("scroll-view"), ScrollViewNativeImpl<Any> {
    override fun scrollToBottom() {
        scrollPosY = scrollMaxH
    }
}

private class DepthButtonNativeImpl(prefix: String) : DepthStubNativeImpl(prefix), ButtonNativeImpl<Any> {
    private var textValue: String = ""
    private var iconValue: String? = null
    override fun setText(text: String) { textValue = text }
    override fun getText(): String = textValue
    override fun setIcon(icon: String?) { iconValue = icon }
    override fun getIcon(): String? = iconValue
}

private class DepthDropdownNativeImpl : DepthContainerNativeImpl("dropdown"), DropdownNativeImpl<Any> {
    override fun setLabel(label: String) {}
    override fun setItems(items: List<Pair<String, String>>) {}
    override fun setOnItemSelected(listener: ((String) -> Unit)?) {}
}

private class DepthCheckboxNativeImpl : DepthStubNativeImpl("checkbox"), CheckboxNativeImpl<Any> {
    private var labelValue: String = ""
    private var checkedValue: Boolean = false
    override fun setLabel(label: String) { labelValue = label }
    override fun getLabel(): String = labelValue
    override fun setChecked(checked: Boolean) { checkedValue = checked }
    override fun isChecked(): Boolean = checkedValue
    override fun setOnCheckedChanged(listener: ((Boolean) -> Unit)?) {}
}

private class DepthSelectNativeImpl : DepthStubNativeImpl("select"), SelectNativeImpl<Any> {
    private var selected: String? = null
    override fun setOptions(options: List<Pair<String, String>>) {}
    override fun setSelectedValue(value: String?) { selected = value }
    override fun getSelectedValue(): String? = selected
    override fun setOnSelectionChanged(listener: ((String) -> Unit)?) {}
}

private class DepthRangeSliderNativeImpl : DepthStubNativeImpl("range"), RangeSliderNativeImpl<Any> {
    private var valueState: Double = 0.0
    override fun setRange(min: Double, max: Double, step: Double) {}
    override fun setValue(value: Double) { valueState = value }
    override fun getValue(): Double = valueState
    override fun setOnValueChanged(listener: ((Double) -> Unit)?) {}
}

private class DepthTextInputNativeImpl : DepthStubNativeImpl("textfield"), TextInputNativeImpl<Any> {
    private var valueState: String = ""
    private var placeholderState: String = ""
    private var labelState: String? = null
    override fun setValue(value: String) { valueState = value }
    override fun getValue(): String = valueState
    override fun setPlaceholder(placeholder: String) { placeholderState = placeholder }
    override fun getPlaceholder(): String = placeholderState
    override fun setLabel(label: String?) { labelState = label }
    override fun getLabel(): String? = labelState
    override fun setReadOnly(readOnly: Boolean) {}
    override fun setPasswordMode(password: Boolean) {}
    override fun setMultiline(multiline: Boolean) {}
    override fun setOnValueChanged(listener: ((String) -> Unit)?) {}
    override fun setOnSubmit(listener: ((String) -> Unit)?) {}
}

private class DepthMenuItemNativeImpl : DepthStubNativeImpl("menu-item"), MenuItemNativeImpl<Any> {
    private var labelState: String = ""
    private var checkedState: Boolean = false
    override fun setLabel(label: String) { labelState = label }
    override fun getLabel(): String = labelState
    override fun setIcon(icon: String?) {}
    override fun setShortcut(shortcut: KeyShortcut?) {}
    override fun setChecked(checked: Boolean) { checkedState = checked }
    override fun isChecked(): Boolean = checkedState
}

private class DepthTextNativeImpl(prefix: String) : DepthStubNativeImpl(prefix), TextNativeImpl<Any> {
    private var textValue: String = ""
    private var maxLinesValue: Int? = null
    override fun setText(text: String) { textValue = text }
    override fun getText(): String = textValue
    override fun setMaxLines(maxLines: Int?) { maxLinesValue = maxLines }
    override fun getMaxLines(): Int? = maxLinesValue
}

private class DepthTabNativeImpl : DepthContainerNativeImpl("tab"), TabNativeImpl<Any> {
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

private class DepthTabContainerNativeImpl : DepthContainerNativeImpl("tab-container"), TabContainerNativeImpl<Any> {
    private var selectedIdx = 0
    override fun addTabNative(title: String, contentImpl: NativeImpl<*>, index: Int) {}
    override fun removeTabNative(index: Int) {}
    override fun setTabTitleNative(index: Int, title: String) {}
    override fun setSelectedTabIndex(index: Int, fadeTransition: Boolean) { selectedIdx = index }
    override fun getSelectedTabIndex(): Int = selectedIdx
    override fun setOnTabSelected(listener: ((Int) -> Unit)?) {}
}

private class DepthApplicationNativeImpl : ApplicationNativeImpl<Any> {
    override val nativeApplication: Any = "depth-app"
    private var themeMode: ThemeMode = ThemeMode.AUTO
    override fun setThemeMode(mode: ThemeMode) { themeMode = mode }
    override fun getThemeMode(): ThemeMode = themeMode
    override fun runEventLoop(onStarted: () -> Unit) { onStarted() }
    override fun exitApplication(exitCode: Int) {}
    override fun dispose() {}
}

private class DepthWindowNativeImpl : DepthContainerNativeImpl("window"), WindowNativeImpl<Any> {
    override val supportsCustomTitleBar: Boolean = true
    override val supportsEmbeddedMenuBarInTitleBar: Boolean = false
    override val supportsMultiWindow: Boolean = true
    private var titleState: String = "DepthWindow"
    private var sizeState: Size = Size(800, 600)
    private var state: WindowState = WindowState.NORMAL
    private var fs: Boolean = false
    override fun setTitle(title: String) { titleState = title }
    override fun getTitle(): String = titleState
    override fun setWindowSize(size: Size) { sizeState = size }
    override fun getWindowSize(): Size = sizeState
    override fun setWindowState(state: WindowState) { this.state = state }
    override fun getWindowState(): WindowState = state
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

private class DepthDialogWindowNativeImpl : DepthContainerNativeImpl("dialog"), DialogWindowNativeImpl<Any> {
    var closedCount: Int = 0
    private var titleState: String = "Dialog"
    private var styleState: DialogPresentationStyle = DialogPresentationStyle.MODAL_CENTERED
    override fun setTitle(title: String) { titleState = title }
    override fun getTitle(): String = titleState
    override fun setPresentationStyle(style: DialogPresentationStyle) { styleState = style }
    override fun getPresentationStyle(): DialogPresentationStyle = styleState
    override fun setModal(modal: Boolean) {}
    override fun setFullscreen(fullscreen: Boolean) {}
    override fun showDialog(ownerWindow: WindowNativeImpl<*>?) {}
    override fun closeDialog() { closedCount++ }
    override fun setOnDialogClosed(listener: (() -> Unit)?) {}
}

private class DepthTestNativeFactory : NativeFactory {
    private fun unsupported(): Nothing = throw UnsupportedOperationException("Unused in depth test")
    override val backendTarget: BackendTarget = BackendTarget.Swing
    override fun createApplication(): ApplicationNativeImpl<*> = DepthApplicationNativeImpl()
    override fun createWindow(): WindowNativeImpl<*> = DepthWindowNativeImpl()
    override fun createMenuBar(): MenuBarNativeImpl<*> = unsupported()
    override fun createMenu(): MenuNativeImpl<*> = unsupported()
    override fun createMenuItem(checkable: Boolean, radio: Boolean): MenuItemNativeImpl<*> = DepthMenuItemNativeImpl()
    override fun createContextMenu(): ContextMenuNativeImpl<*> = unsupported()
    override fun createDockWorkspace(): DockWorkspaceNativeImpl<*> = unsupported()
    override fun createDockArea(): DockAreaNativeImpl<*> = unsupported()
    override fun createDockGroup(): DockGroupNativeImpl<*> = unsupported()
    override fun createDockPanel(): DockPanelNativeImpl<*> = unsupported()
    override fun createDockWindow(): DockWindowNativeImpl<*> = unsupported()
    override fun createToolPalette(): ToolPaletteNativeImpl<*> = unsupported()
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = DepthContainerNativeImpl(classPrefix)
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> = unsupported()
    override fun createBookContainer(): BookContainerNativeImpl<*> = unsupported()
    override fun createScrollView(): ScrollViewNativeImpl<*> = DepthScrollViewNativeImpl()
    override fun createDivider(): DividerNativeImpl<*> = unsupported()
    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> = DepthTextNativeImpl(classPrefix)
    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = unsupported()
    override fun createImage(): ImageNativeImpl<*> = unsupported()
    override fun createTable(): TableNativeImpl<*> = unsupported()
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> = DepthButtonNativeImpl(classPrefix)
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> = unsupported()
    override fun createDropdown(): DropdownNativeImpl<*> = DepthDropdownNativeImpl()
    override fun createTextInput(multiline: Boolean): TextInputNativeImpl<*> = DepthTextInputNativeImpl()
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String): StyledTextInputNativeImpl<*> = unsupported()
    override fun createSelect(): SelectNativeImpl<*> = DepthSelectNativeImpl()
    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean): CheckboxNativeImpl<*> = DepthCheckboxNativeImpl()
    override fun createRangeSlider(): RangeSliderNativeImpl<*> = DepthRangeSliderNativeImpl()
    override fun createTab(closable: Boolean): TabNativeImpl<*> = DepthTabNativeImpl()
    override fun createTabContainer(): TabContainerNativeImpl<*> = DepthTabContainerNativeImpl()
    override fun createNavbar(): NavbarNativeImpl<*> = unsupported()
    override fun createBottomNavigationBar(): BottomNavigationBarNativeImpl<*> = unsupported()
    override fun createProgressBar(): ProgressBarNativeImpl<*> = unsupported()
    override fun createSpinner(): SpinnerNativeImpl<*> = unsupported()
    override fun createPopover(): PopoverNativeImpl<*> = unsupported()
    override fun createDialogWindow(): DialogWindowNativeImpl<*> = DepthDialogWindowNativeImpl()
    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = unsupported()
    override fun createStandardDialogs(): StandardDialogsNativeImpl = unsupported()
    override fun createLazyList(): LazyListNativeImpl<*> = unsupported()
    override fun createLazyGrid(): LazyGridNativeImpl<*> = unsupported()
    override fun createTreeView(): TreeViewNativeImpl<*> = unsupported()
    override fun createPermissionManager(): PermissionManagerNativeImpl = unsupported()
    override fun createSystemTray(): SystemTrayNativeImpl = unsupported()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = unsupported()
}

private fun AbstractComponent.assignBounds(rect: Rect) {
    (nativeImpl as? DepthStubNativeImpl)?.testBounds = rect
}

private fun depthPad(
    playerIndex: Int = 0,
    connected: Boolean = true,
    mask: Int = 0,
    lx: Float = 0f,
    ly: Float = 0f,
    rx: Float = 0f,
    ry: Float = 0f
): GamepadFrameSnapshot = GamepadFrameSnapshot(
    playerIndex = playerIndex,
    connected = connected,
    pressedButtonsMask = mask,
    leftStick = GamepadAxis2D(lx, ly),
    rightStick = GamepadAxis2D(rx, ry)
)

@JestSuite
val gamepadUiAndMapperDepthSuite: JestSuiteNode = jestSuite("GamepadUiAndMapperDepthTest") {

    afterEach {
        GamepadLayoutMapper.clearCustomMappings()
        InputFocusManager.reset()
        GenericUI.activeFactory = null
    }

    it("uiNavigatorStrategyExtensionsAndAllWidgetBranchesWorkEndToEnd", timeoutMs = 15_000L) {
        GenericUI.activeFactory = DepthTestNativeFactory()
        val mgr = GamepadManager()

        // 1. AbstractContainer, Window, Application extension helpers
        val standaloneRoot = Container()
        val navAuto = standaloneRoot.enableGamepadUiNavigation(mgr, autoStart = true)
        expect(navAuto.isRunning).toBe(true)
        navAuto.start() // idempotent when already started
        navAuto.detach()

        val app = Application(title = "NavApp")
        val appNav = app.enableGamepadUiNavigation(mgr, autoStart = false)
        expect(appNav.isRunning).toBe(false)
        appNav.detach()

        val win = Window(title = "NavWin")
        val winNav = win.enableGamepadUiNavigation(mgr, autoStart = false)
        winNav.detach()

        // 2. DialogWindow direct root + TextField cancel + MenuItem/CheckBox/StandaloneRadio/Select/Dropdown/Slider/Tab/ScrollView
        var unhandledCancelCount = 0
        val dialog = DialogWindow(title = "Settings")
        val scroll = ScrollView().apply {
            horizontalScrollEnabled = true
            verticalScrollEnabled = true
        }
        val slider = Slider(value = 50.0, min = 0.0, max = 100.0, step = 25.0)
        val checkBox = CheckBox(label = "Audio", checked = false)
        var checkChanges = 0
        checkBox.onCheckedChanged = { checkChanges++ }
        val standaloneRadio = RadioButton(optionValue = "solo", label = "Solo", checked = false)
        val radioGroup = RadioGroup()
        val rgA = RadioButton("a", "A", checked = true)
        val rgB = RadioButton("b", "B", checked = false)
        radioGroup.addRadioButton(rgA).addRadioButton(rgB)
        val emptySelect = Select(emptyList())
        val allDisabledSelect = Select(listOf(SelectOption("d", "Disabled", disabled = true)))
        var dropdownClicks = 0
        val dropdown = DropdownButton("Actions").apply {
            addItem("one", "One")
            addItem("two", "Two")
            onClick = { dropdownClicks++ }
        }
        var menuClicks = 0
        val menuItem = MenuItem("Save", onClick = { menuClicks++ })
        val textField = TextField(value = "hero")
        val disabledBtn = Button("Disabled").apply { isEnabled = false }
        val excludedBtn = Button("SkipMe").apply { focusableOverride = false }
        val forcedPanel = Container().apply { focusableOverride = true }
        val inertPanel = Container()

        val tabs = TabContainer()
        val t1 = Tab(title = "First")
        val t2 = Tab(title = "Disabled").apply { isEnabled = false }
        val t3 = Tab(title = "Third")
        tabs.addTab(t1, Container())
        tabs.addTab(t2, Container())
        tabs.addTab(t3, Container())

        scroll.addChild(slider)
        scroll.addChild(checkBox)
        scroll.addChild(standaloneRadio)
        scroll.addChild(radioGroup)
        scroll.addChild(emptySelect)
        scroll.addChild(allDisabledSelect)
        scroll.addChild(dropdown)
        scroll.addChild(menuItem)
        scroll.addChild(textField)
        scroll.addChild(disabledBtn)
        scroll.addChild(excludedBtn)
        scroll.addChild(forcedPanel)
        scroll.addChild(inertPanel)
        scroll.addChild(tabs)
        dialog.addChild(scroll)
        dialog.show()

        // Assign distinct spatial rects after native peers exist
        slider.assignBounds(Rect(100, 100, 120, 30))
        checkBox.assignBounds(Rect(100, 160, 120, 30))
        standaloneRadio.assignBounds(Rect(280, 160, 120, 30))
        rgA.assignBounds(Rect(100, 220, 80, 30))
        rgB.assignBounds(Rect(220, 220, 80, 30))
        dropdown.assignBounds(Rect(100, 280, 120, 30))
        menuItem.assignBounds(Rect(280, 280, 120, 30))
        textField.assignBounds(Rect(100, 340, 160, 30))
        forcedPanel.assignBounds(Rect(280, 340, 100, 30))
        t1.assignBounds(Rect(100, 400, 70, 30))
        t3.assignBounds(Rect(200, 400, 70, 30))

        val strategy = DefaultSpatialGamepadUiNavigationStrategy(
            onUnhandledCancel = { unhandledCancelCount++ }
        )
        val diagNav = dialog.enableGamepadUiNavigation(mgr, strategy = strategy, autoStart = false)

        // Empty candidates edge case
        expect(strategy.resolveInitialFocus(dialog, emptyList())).toBeNull()

        // Disconnected frame leaves focus alone
        diagNav.processFrame(depthPad(connected = false), 0.016f)

        // Pre-focused widget honored in resolveInitialFocus (clear initial focus on slider from processFrame above first)
        diagNav.setFocusedComponent(null)
        slider.isFocused = false
        (slider.nativeImpl as? DepthStubNativeImpl)?.setFocusedState(false)
        textField.isFocusable = true
        textField.isFocused = true
        (textField.nativeImpl as? DepthStubNativeImpl)?.setFocusedState(true)
        expect(strategy.resolveInitialFocus(dialog, listOf(slider, textField))).toBe(textField)
        (textField.nativeImpl as? DepthStubNativeImpl)?.setFocusedState(false)
        textField.isFocused = false
        textField.isFocusable = false

        // Slider increment right & decrement left
        diagNav.setFocusedComponent(slider)
        expect(diagNav.focusedComponent).toBe(slider)
        diagNav.processFrame(depthPad(mask = GamepadButton.DPAD_RIGHT.bitMask), 0.016f)
        expect(slider.value).toEqual(75.0)
        diagNav.processFrame(depthPad(mask = 0), 0.016f)
        diagNav.processFrame(depthPad(mask = GamepadButton.DPAD_LEFT.bitMask), 0.016f)
        expect(slider.value).toEqual(50.0)
        diagNav.processFrame(depthPad(mask = 0), 0.016f)

        // CheckBox / StandaloneRadio / Select / Dropdown / MenuItem / Tab / disabled / inert activations
        val activeFrame = depthPad(mask = GamepadButton.A.bitMask)
        expect(strategy.onActivate(checkBox, dialog, activeFrame)).toBe(true)
        expect(checkBox.isChecked).toBe(true)
        expect(checkChanges).toEqual(1)

        expect(strategy.onActivate(standaloneRadio, dialog, activeFrame)).toBe(true)
        expect(standaloneRadio.isChecked).toBe(true)

        expect(strategy.onActivate(emptySelect, dialog, activeFrame)).toBe(false)
        expect(strategy.onActivate(allDisabledSelect, dialog, activeFrame)).toBe(false)

        expect(strategy.onActivate(dropdown, dialog, activeFrame)).toBe(true)
        expect(dropdownClicks).toEqual(1)
        expect(dropdown.getAttribute("data-gamepad-dropdown-index")).toBeNull()
        expect(strategy.onActivate(dropdown, dialog, activeFrame)).toBe(true)
        expect(dropdownClicks).toEqual(2)

        expect(strategy.onActivate(menuItem, dialog, activeFrame)).toBe(true)
        expect(menuClicks).toEqual(1)

        expect(strategy.onActivate(t3, dialog, activeFrame)).toBe(true)
        expect(tabs.selectedIndex).toEqual(2)
        expect(strategy.onActivate(disabledBtn, dialog, activeFrame)).toBe(false)
        expect(strategy.onActivate(inertPanel, dialog, activeFrame)).toBe(false)

        // Discovery filter: excludedBtn omitted, forcedPanel included, null/non-candidate clears focus
        val discovered = strategy.discoverFocusableComponents(dialog)
        expect(excludedBtn in discovered).toBe(false)
        expect(forcedPanel in discovered).toBe(true)
        diagNav.setFocusedComponent(excludedBtn)
        expect(diagNav.focusedComponent).toBeNull()

        // Spatial LEFT / UP & half-plane fallback & non-measured geometry wrap-around
        expect(strategy.resolveNextFocus(menuItem, GamepadNavDirection.LEFT, listOf(dropdown, menuItem))).toBe(dropdown)
        expect(strategy.resolveNextFocus(dropdown, GamepadNavDirection.UP, listOf(slider, dropdown))).toBe(slider)
        expect(
            strategy.resolveNextFocus(
                standaloneRadio,
                GamepadNavDirection.RIGHT,
                listOf(standaloneRadio, textField)
            )
        ).toBeNull()
        val unmeasured1 = Button("U1")
        val unmeasured2 = Button("U2")
        expect(strategy.resolveNextFocus(unmeasured1, GamepadNavDirection.UP, listOf(unmeasured1, unmeasured2)))
            .toBe(unmeasured2)
        expect(strategy.resolveNextFocus(unmeasured2, GamepadNavDirection.DOWN, listOf(unmeasured1, unmeasured2)))
            .toBe(unmeasured1)
        expect(strategy.resolveNextFocus(null, GamepadNavDirection.DOWN, listOf(unmeasured1, unmeasured2)))
            .toBe(unmeasured1)

        // Analog leftStick directions + continuous stick repeat timer via processFrame
        diagNav.setFocusedComponent(slider)
        diagNav.processFrame(depthPad(lx = 0.9f, ly = 0f), 0.016f)
        diagNav.processFrame(depthPad(lx = 0.9f, ly = 0f), 0.35f) // exceeds initialRepeatDelaySeconds
        diagNav.processFrame(depthPad(lx = 0.9f, ly = 0f), 0.12f) // exceeds repeatIntervalSeconds
        diagNav.processFrame(depthPad(lx = -0.9f, ly = 0f), 0.016f)
        diagNav.processFrame(depthPad(lx = 0f, ly = 0.9f), 0.016f)
        diagNav.processFrame(depthPad(lx = 0f, ly = -0.9f), 0.016f)

        // TabContainer wrap forward/backward skipping disabled tab
        val bFrame = depthPad(mask = GamepadButton.B.bitMask)
        expect(strategy.onTabCycle(dialog, 1, bFrame)).toBe(true)
        expect(tabs.selectedIndex).toEqual(0)
        expect(strategy.onTabCycle(dialog, -1, bFrame)).toBe(true)
        expect(tabs.selectedIndex).toEqual(2)
        expect(strategy.onTabCycle(Container(), 1, bFrame)).toBe(false)

        // All tabs disabled -> onTabCycle returns false
        t1.isEnabled = false
        t3.isEnabled = false
        expect(strategy.onTabCycle(dialog, 1, bFrame)).toBe(false)

        // Continuous input: deadzone <= 0.08 ignored, horizontal X scrolling, no ScrollView returns false
        expect(strategy.onContinuousInput(slider, dialog, depthPad(rx = 0.01f, ry = 0.01f), 0.016f)).toBe(false)
        expect(strategy.onContinuousInput(slider, dialog, depthPad(rx = 0.8f, ry = 0.5f), 0.1f)).toBe(true)
        expect(scroll.scrollX > 0).toBe(true)
        expect(scroll.getAttribute("data-gamepad-scroll-x")).toBeNull()
        expect(scroll.getAttribute("data-gamepad-scroll-y")).toBeNull()
        expect(strategy.trackedScrollOffset(scroll).x > 0f).toBe(true)
        expect(strategy.onContinuousInput(null, Container(), depthPad(rx = 0.8f, ry = 0.8f), 0.1f)).toBe(false)

        // Cancel priority: typing in TextField blurs first, then DialogWindow direct close, then unhandled cancel
        InputFocusManager.setEditableInputFocused(true)
        expect(strategy.onCancel(textField, Container(), bFrame)).toBe(true)
        expect(InputFocusManager.isTypingInTextInput).toBe(false)
        expect(strategy.onCancel(slider, dialog, bFrame)).toBe(true)
        expect((dialog.nativeImpl as DepthDialogWindowNativeImpl).closedCount).toEqual(1)
        expect(strategy.onCancel(inertPanel, Container(), bFrame)).toBe(true)
        expect(unhandledCancelCount).toEqual(1)
        expect(DefaultSpatialGamepadUiNavigationStrategy().onCancel(inertPanel, Container(), bFrame)).toBe(false)

        diagNav.detach()
        dialog.close()
    }
}
