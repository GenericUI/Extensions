package com.nexustools.genericui.ext.gamepad

import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.action.DropdownButton
import com.nexustools.genericui.component.action.ToggleButton
import com.nexustools.genericui.component.dialog.DialogWindow
import com.nexustools.genericui.component.form.CheckBox
import com.nexustools.genericui.component.form.RadioButton
import com.nexustools.genericui.component.form.RadioGroup
import com.nexustools.genericui.component.form.Select
import com.nexustools.genericui.component.form.SelectOption
import com.nexustools.genericui.component.form.Slider
import com.nexustools.genericui.component.form.Switch
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.tabs.Tab
import com.nexustools.genericui.component.tabs.TabContainer
import com.nexustools.genericui.component.typography.Label
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.AbstractContainer
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.component.tabs.TabBarStyle
import com.nexustools.genericui.component.tabs.TabIconPlacement
import com.nexustools.genericui.component.tabs.TabPosition
import com.nexustools.genericui.enums.dialog.DialogPresentationStyle
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.gamepad.ui.DefaultSpatialGamepadUiNavigationStrategy
import com.nexustools.genericui.ext.gamepad.ui.GamepadNavDirection
import com.nexustools.genericui.ext.gamepad.ui.GamepadUiNavigationStrategy
import com.nexustools.genericui.ext.gamepad.ui.GamepadUiNavigator
import com.nexustools.genericui.ext.gamepad.ui.enableGamepadUiNavigation
import com.nexustools.genericui.geometry.EdgeInsets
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
import com.nexustools.knode.jest.dsl.jestSuite

private open class StubNativeImpl(val tag: String) : NativeImpl<Any> {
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
private class FakeContainerNativeImpl(prefix: String) : StubNativeImpl(prefix), ContainerNativeImpl<Any> {
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}
private class FakeScrollViewNativeImpl : StubNativeImpl("scroll-view"), ScrollViewNativeImpl<Any> {
    private var currentScrollX: Int = 0
    private var currentScrollY: Int = 0
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
    override fun setScrollPosition(x: Int, y: Int, smooth: Boolean) {
        currentScrollX = x
        currentScrollY = y
    }
    override fun getScrollX(): Int = currentScrollX
    override fun getScrollY(): Int = currentScrollY
    override fun scrollToBottom() {}
}
private class FakeButtonNativeImpl(prefix: String) : StubNativeImpl(prefix), ButtonNativeImpl<Any> {
    private var label: String = ""
    private var iconName: String? = null
    override fun setText(text: String) { label = text }
    override fun getText(): String = label
    override fun setIcon(icon: String?) { iconName = icon }
    override fun getIcon(): String? = iconName
}
private class FakeDropdownNativeImpl : StubNativeImpl("dropdown"), DropdownNativeImpl<Any> {
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
    override fun setLabel(label: String) {}
    override fun setItems(items: List<Pair<String, String>>) {}
    override fun setOnItemSelected(listener: ((String) -> Unit)?) {}
}
private class FakeCheckboxNativeImpl : StubNativeImpl("checkbox"), CheckboxNativeImpl<Any> {
    private var label: String = ""
    private var checked: Boolean = false
    override fun setLabel(label: String) { this.label = label }
    override fun getLabel(): String = label
    override fun setChecked(checked: Boolean) { this.checked = checked }
    override fun isChecked(): Boolean = checked
    override fun setOnCheckedChanged(listener: ((Boolean) -> Unit)?) {}
}
private class FakeSelectNativeImpl : StubNativeImpl("select"), SelectNativeImpl<Any> {
    private var selected: String? = null
    override fun setOptions(options: List<Pair<String, String>>) {}
    override fun setSelectedValue(value: String?) { selected = value }
    override fun getSelectedValue(): String? = selected
    override fun setOnSelectionChanged(listener: ((String) -> Unit)?) {}
}
private class FakeRangeSliderNativeImpl : StubNativeImpl("range"), RangeSliderNativeImpl<Any> {
    private var value: Double = 0.0
    override fun setRange(min: Double, max: Double, step: Double) {}
    override fun setValue(value: Double) { this.value = value }
    override fun getValue(): Double = value
    override fun setOnValueChanged(listener: ((Double) -> Unit)?) {}
}
private class FakeTextNativeImpl(prefix: String) : StubNativeImpl(prefix), TextNativeImpl<Any> {
    private var text: String = ""
    private var maxLines: Int? = null
    override fun setText(text: String) { this.text = text }
    override fun getText(): String = text
    override fun setMaxLines(maxLines: Int?) { this.maxLines = maxLines }
    override fun getMaxLines(): Int? = maxLines
}
private class FakeTabNativeImpl : StubNativeImpl("tab"), TabNativeImpl<Any> {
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
private class FakeTabContainerNativeImpl : StubNativeImpl("tab-container"), TabContainerNativeImpl<Any> {
    private var selectedIndex: Int = 0
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
    override fun addTabNative(title: String, contentImpl: NativeImpl<*>, index: Int) {}
    override fun removeTabNative(index: Int) {}
    override fun setTabTitleNative(index: Int, title: String) {}
    override fun setSelectedTabIndex(index: Int, fadeTransition: Boolean) { selectedIndex = index }
    override fun getSelectedTabIndex(): Int = selectedIndex
    override fun setOnTabSelected(listener: ((Int) -> Unit)?) {}
}
private fun AbstractComponent.setTestBounds(bounds: Rect) {
    (ensureNativeImpl() as? StubNativeImpl)?.testBounds = bounds
}
private class FakeWindowNativeImpl : StubNativeImpl("window"), WindowNativeImpl<Any> {
    override val supportsCustomTitleBar: Boolean = true
    override val supportsEmbeddedMenuBarInTitleBar: Boolean = true
    override val supportsMultiWindow: Boolean = true
    private var title: String = "GenericUI"
    private var size: Size = Size(800, 600)
    private var state: WindowState = WindowState.NORMAL
    private var fullscreen: Boolean = false
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
    override fun setTitle(title: String) { this.title = title }
    override fun getTitle(): String = title
    override fun setWindowSize(size: Size) { this.size = size }
    override fun getWindowSize(): Size = size
    override fun setWindowState(state: WindowState) { this.state = state }
    override fun getWindowState(): WindowState = state
    override fun setFullscreen(fullscreen: Boolean, cutoutMode: DisplayCutoutMode) { this.fullscreen = fullscreen }
    override fun isFullscreen(): Boolean = fullscreen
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
private class FakeDialogWindowNativeImpl : StubNativeImpl("dialog"), DialogWindowNativeImpl<Any> {
    private var title: String = ""
    private var presentationStyle: DialogPresentationStyle = DialogPresentationStyle.MODAL_CENTERED
    private var onClosed: (() -> Unit)? = null
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
    override fun setTitle(title: String) { this.title = title }
    override fun getTitle(): String = title
    override fun setPresentationStyle(style: DialogPresentationStyle) { this.presentationStyle = style }
    override fun getPresentationStyle(): DialogPresentationStyle = presentationStyle
    override fun setModal(modal: Boolean) {}
    override fun setFullscreen(fullscreen: Boolean) {}
    override fun showDialog(ownerWindow: WindowNativeImpl<*>?) {}
    override fun closeDialog() {}
    override fun setOnDialogClosed(listener: (() -> Unit)?) { onClosed = listener }
}
private class FakeGamepadDialogTestFactory : NativeFactory {
    private fun unsupported(): Nothing = throw UnsupportedOperationException("Unused in GamepadUiNavigatorTest")
    override val backendTarget: BackendTarget = BackendTarget.Swing
    override val supportsDialogWindows: Boolean = true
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
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> = unsupported()
    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> = unsupported()
    override fun createBookContainer(): BookContainerNativeImpl<*> = unsupported()
    override fun createScrollView(): ScrollViewNativeImpl<*> = FakeScrollViewNativeImpl()
    override fun createDivider(): DividerNativeImpl<*> = unsupported()
    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> = FakeTextNativeImpl(classPrefix)
    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = unsupported()
    override fun createImage(): ImageNativeImpl<*> = unsupported()
    override fun createTable(): TableNativeImpl<*> = unsupported()
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> = FakeButtonNativeImpl(classPrefix)
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> = unsupported()
    override fun createDropdown(): DropdownNativeImpl<*> = FakeDropdownNativeImpl()
    override fun createTextInput(multiline: Boolean): TextInputNativeImpl<*> = unsupported()
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String): StyledTextInputNativeImpl<*> = unsupported()
    override fun createSelect(): SelectNativeImpl<*> = FakeSelectNativeImpl()
    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean): CheckboxNativeImpl<*> = FakeCheckboxNativeImpl()
    override fun createRangeSlider(): RangeSliderNativeImpl<*> = FakeRangeSliderNativeImpl()
    override fun createTab(closable: Boolean): TabNativeImpl<*> = FakeTabNativeImpl()
    override fun createTabContainer(): TabContainerNativeImpl<*> = FakeTabContainerNativeImpl()
    override fun createNavbar(): NavbarNativeImpl<*> = unsupported()
    override fun createBottomNavigationBar(): BottomNavigationBarNativeImpl<*> = unsupported()
    override fun createProgressBar(): ProgressBarNativeImpl<*> = unsupported()
    override fun createSpinner(): SpinnerNativeImpl<*> = unsupported()
    override fun createPopover(): PopoverNativeImpl<*> = unsupported()
    override fun createDialogWindow(): DialogWindowNativeImpl<*> = FakeDialogWindowNativeImpl()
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
private fun cleanAnimator() {
    Animator.cancelAllAnimations()
}
private fun padFrame(
    buttonsMask: Int = 0,
    leftStick: GamepadAxis2D = GamepadAxis2D.ZERO,
    rightStick: GamepadAxis2D = GamepadAxis2D.ZERO
): GamepadFrameSnapshot = GamepadFrameSnapshot(
    playerIndex = 0,
    connected = true,
    profile = ControllerHardwareProfile.XBOX_ONE_SERIES,
    pressedButtonsMask = buttonsMask,
    leftStick = leftStick,
    rightStick = rightStick
)

@JestSuite
val gamepadUiNavigatorSuite: JestSuiteNode = jestSuite("GamepadUiNavigatorTest") {
    beforeEach {
        cleanAnimator()
    }

    afterEach {
        cleanAnimator()
    }


    it("zeroConfigDiscoverySpatialBoundsAndAllInteractiveWidgetsWorkOutOfTheBox", timeoutMs = 15_000L) {

        val previousFactory = GenericUI.activeFactory
        GenericUI.initialize(FakeGamepadDialogTestFactory())
        val window = Window("Game Menu")
        try {
            val manager = GamepadManager()

            var playClicked = 0
            val playBtn = Button("Play").apply {
                onClick = { playClicked++ }
            }
            val toggleBtn = ToggleButton("Mute")
            val checkBox = CheckBox("Invert Y", checked = false)
            val switchCtrl = Switch("VSync", checked = true)
            val radioEasy = RadioButton("easy", "Easy", checked = true)
            val radioHard = RadioButton("hard", "Hard", checked = false)
            val radioGroup = RadioGroup().apply {
                addRadioButton(radioEasy)
                addRadioButton(radioHard)
            }
            val qualitySelect = Select(
                options = listOf(SelectOption("low"), SelectOption("high"), SelectOption("ultra")),
                selectedValue = "low"
            )
            val volumeSlider = Slider(value = 50.0, min = 0.0, max = 100.0, step = 10.0)
            var lastDropdownChoice = ""
            val dropdown = DropdownButton("Actions").apply {
                addItem("save", "Save")
                addItem("load", "Load")
                onItemSelected = { lastDropdownChoice = it }
            }
            val scrollArea = ScrollView()
            val scrollInner = VStack()
            val footerBtn = Button("Back")
            scrollInner.addChild(Label("Non-focusable Heading"))
            scrollInner.addChild(playBtn)
            scrollInner.addChild(toggleBtn)
            scrollInner.addChild(checkBox)
            scrollInner.addChild(switchCtrl)
            scrollInner.addChild(radioGroup)
            scrollInner.addChild(qualitySelect)
            scrollInner.addChild(volumeSlider)
            scrollInner.addChild(dropdown)
            scrollInner.addChild(footerBtn)
            scrollArea.addChild(scrollInner)

            val tabs = TabContainer()
            tabs.addTab(Tab(title = "General"), scrollArea)
            tabs.addTab(Tab(title = "Audio"), Label("Audio Panel"))
            val rootContainer = Container()
            rootContainer.addChild(tabs)
            window.setContent(rootContainer)
            window.show()

            playBtn.setTestBounds(Rect(20, 20, 120, 40))
            toggleBtn.setTestBounds(Rect(180, 20, 120, 40))
            checkBox.setTestBounds(Rect(20, 80, 120, 30))
            switchCtrl.setTestBounds(Rect(180, 80, 120, 30))
            radioEasy.setTestBounds(Rect(20, 130, 80, 28))
            radioHard.setTestBounds(Rect(120, 130, 80, 28))
            qualitySelect.setTestBounds(Rect(20, 180, 140, 34))
            volumeSlider.setTestBounds(Rect(20, 230, 200, 32))
            dropdown.setTestBounds(Rect(20, 280, 140, 36))
            footerBtn.setTestBounds(Rect(20, 340, 120, 40))

            val strategy = DefaultSpatialGamepadUiNavigationStrategy()
            val navigator = window.enableGamepadUiNavigation(
                gamepadManager = manager,
                strategy = strategy,
                autoStart = false
            )

            // First poll discovers first tab / focusable widget and highlights focus+hover
            manager.setSyntheticController(padFrame())
            navigator.step(1f / 60f)
            expect(navigator.focusedComponent != null).toBe(true)
            expect(navigator.focusedComponent!!.isFocused).toBe(true)
            expect(navigator.focusedComponent!!.isHovered).toBe(true)

            // Bumper RB cycles TabContainer to Audio tab; LB cycles back to General
            manager.setSyntheticController(padFrame(buttonsMask = GamepadButton.RIGHT_BUMPER.bitMask))
            navigator.step(1f / 60f)
            expect(tabs.selectedIndex).toEqual(1)
            manager.setSyntheticController(padFrame(buttonsMask = GamepadButton.LEFT_BUMPER.bitMask))
            navigator.step(1f / 60f)
            expect(tabs.selectedIndex).toEqual(0)

            // Explicitly focus Play button & move RIGHT spatially to ToggleButton, then LEFT back to Play
            navigator.setFocusedComponent(playBtn)
            expect(navigator.focusedComponent === playBtn).toBe(true)
            manager.setSyntheticController(padFrame(buttonsMask = GamepadButton.DPAD_RIGHT.bitMask))
            navigator.step(1f / 60f)
            expect(navigator.focusedComponent === toggleBtn).toBe(true)
            expect(playBtn.isFocused).toBe(false)
            expect(toggleBtn.isFocused).toBe(true)

            // Activate ToggleButton with A
            manager.setSyntheticController(padFrame(buttonsMask = GamepadButton.A.bitMask))
            navigator.step(1f / 60f)
            expect(toggleBtn.isSelected).toBe(true)

            // Move DOWN spatially to Switch, then press A -> flips checked state
            manager.setSyntheticController(padFrame(buttonsMask = GamepadButton.DPAD_DOWN.bitMask))
            navigator.step(1f / 60f)
            expect(navigator.focusedComponent === switchCtrl).toBe(true)
            manager.setSyntheticController(padFrame(buttonsMask = GamepadButton.A.bitMask))
            navigator.step(1f / 60f)
            expect(switchCtrl.isChecked).toBe(false)

            // Activate PlayButton with A
            navigator.setFocusedComponent(playBtn)
            manager.setSyntheticController(padFrame())
            navigator.step(1f / 60f)
            manager.setSyntheticController(padFrame(buttonsMask = GamepadButton.A.bitMask))
            navigator.step(1f / 60f)
            expect(playClicked).toEqual(1)

            // Activate RadioButton in RadioGroup -> updates selectedValue
            navigator.setFocusedComponent(radioHard)
            manager.setSyntheticController(padFrame())
            navigator.step(1f / 60f)
            manager.setSyntheticController(padFrame(buttonsMask = GamepadButton.A.bitMask))
            navigator.step(1f / 60f)
            expect(radioGroup.selectedValue).toEqual("hard")

            // Activate Select -> cycles option low -> high
            navigator.setFocusedComponent(qualitySelect)
            manager.setSyntheticController(padFrame())
            navigator.step(1f / 60f)
            manager.setSyntheticController(padFrame(buttonsMask = GamepadButton.A.bitMask))
            navigator.step(1f / 60f)
            expect(qualitySelect.selectedValue).toEqual("high")

            // Activate DropdownButton -> selects first item
            navigator.setFocusedComponent(dropdown)
            manager.setSyntheticController(padFrame())
            navigator.step(1f / 60f)
            manager.setSyntheticController(padFrame(buttonsMask = GamepadButton.A.bitMask))
            navigator.step(1f / 60f)
            expect(lastDropdownChoice).toEqual("save")
            expect(dropdown.getAttribute("data-gamepad-dropdown-index")).toBeNull()

            // Slider focused: DPAD_RIGHT increases value 50 -> 60 without leaving Slider focus
            navigator.setFocusedComponent(volumeSlider)
            manager.setSyntheticController(padFrame())
            navigator.step(1f / 60f)
            manager.setSyntheticController(padFrame(buttonsMask = GamepadButton.DPAD_RIGHT.bitMask))
            navigator.step(1f / 60f)
            expect(navigator.focusedComponent === volumeSlider).toBe(true)
            expect(kotlin.math.abs((volumeSlider.value) - (60.0)) <= (1e-4)).toBe(true)

            // Right Stick DOWN scrolls nearest ScrollView positively along Y
            manager.setSyntheticController(padFrame(rightStick = GamepadAxis2D(0f, -1f)))
            navigator.step(0.1f)
            expect(scrollArea.scrollY > 40).toBe(true)
            expect(scrollArea.getAttribute("data-gamepad-scroll-y")).toBeNull()
            expect(strategy.trackedScrollOffset(scrollArea).y > 40f).toBe(true)
        } finally {
            window.dispose()
            GenericUI.resetForTests()
            GenericUI.activeFactory = previousFactory
        }

    }


    it("modalDialogScopesFocusAndBButtonDismissesDialog", timeoutMs = 15_000L) {

        val previousFactory = GenericUI.activeFactory
        GenericUI.initialize(FakeGamepadDialogTestFactory())
        val window = Window("Main")
        try {
            val manager = GamepadManager()
            val rootStack = VStack()
            val mainBtn = Button("Behind Modal")
            rootStack.addChild(mainBtn)
            window.setContent(rootStack)

            val dialog = DialogWindow(title = "Confirm", modal = true)
            var okCount = 0
            val okBtn = Button("OK").apply { onClick = { okCount++ } }
            dialog.addChild(okBtn)

            val navigator = GamepadUiNavigator(root = window, gamepadManager = manager)
            manager.setSyntheticController(padFrame())
            navigator.step(1f / 60f)
            expect(navigator.focusedComponent === mainBtn).toBe(true)

            // Open modal dialog -> focus automatically moves into dialog; behind-modal widgets unreachable
            dialog.open(window)
            manager.setSyntheticController(padFrame(buttonsMask = GamepadButton.DPAD_DOWN.bitMask))
            navigator.step(1f / 60f)
            expect(navigator.focusedComponent === okBtn).toBe(true)
            expect(navigator.strategy.discoverFocusableComponents(window)).toEqual(listOf<AbstractComponent>(okBtn))

            // Activate OK inside modal
            manager.setSyntheticController(padFrame(buttonsMask = GamepadButton.A.bitMask))
            navigator.step(1f / 60f)
            expect(okCount).toEqual(1)

            // Press B -> closes modal dialog and restores focus back to mainBtn
            manager.setSyntheticController(padFrame(buttonsMask = GamepadButton.B.bitMask))
            navigator.step(1f / 60f)
            expect(dialog.isWindowShown).toBe(false)
            expect(navigator.focusedComponent === mainBtn).toBe(true)
        } finally {
            window.dispose()
            GenericUI.resetForTests()
            GenericUI.activeFactory = previousFactory
        }

    }


    it("customUserStrategyReimplementationOverridesAllNavigationRules", timeoutMs = 15_000L) {

        val manager = GamepadManager()
        val root = VStack()
        val b1 = Button("One")
        val b2 = Button("Two")
        val b3 = Button("Three")
        root.addChild(b1)
        root.addChild(b2)
        root.addChild(b3)

        var customActivatedCount = 0
        var customCancelCount = 0
        val customStrategy = object : GamepadUiNavigationStrategy {
            override fun discoverFocusableComponents(root: AbstractContainer): List<AbstractComponent> =
                listOf(b1, b2, b3)

            override fun resolveInitialFocus(
                root: AbstractContainer,
                candidates: List<AbstractComponent>
            ): AbstractComponent = b2

            override fun resolveNextFocus(
                current: AbstractComponent?,
                direction: GamepadNavDirection,
                candidates: List<AbstractComponent>
            ): AbstractComponent = when (direction) {
                GamepadNavDirection.LEFT -> b1
                GamepadNavDirection.RIGHT -> b3
                else -> current ?: b2
            }

            override fun onFocusChanged(
                previous: AbstractComponent?,
                current: AbstractComponent?,
                root: AbstractContainer
            ) {
                previous?.isFocused = false
                current?.isFocused = true
            }

            override fun onActivate(
                focused: AbstractComponent,
                root: AbstractContainer,
                frame: GamepadFrameSnapshot
            ): Boolean {
                customActivatedCount++
                return true
            }

            override fun onCancel(
                focused: AbstractComponent?,
                root: AbstractContainer,
                frame: GamepadFrameSnapshot
            ): Boolean {
                customCancelCount++
                return true
            }

            override fun onTabCycle(root: AbstractContainer, delta: Int, frame: GamepadFrameSnapshot): Boolean = false

            override fun onContinuousInput(
                focused: AbstractComponent?,
                root: AbstractContainer,
                frame: GamepadFrameSnapshot,
                deltaSeconds: Float
            ): Boolean = false
        }

        val navigator = GamepadUiNavigator(root = root, gamepadManager = manager, strategy = customStrategy)
        manager.setSyntheticController(padFrame())
        navigator.step(1f / 60f)
        expect(navigator.focusedComponent === b2).toBe(true)

        manager.setSyntheticController(padFrame(leftStick = GamepadAxis2D(-0.9f, 0f)))
        navigator.step(1f / 60f)
        expect(navigator.focusedComponent === b1).toBe(true)

        manager.setSyntheticController(padFrame(buttonsMask = GamepadButton.A.bitMask or GamepadButton.B.bitMask))
        navigator.step(1f / 60f)
        expect(customActivatedCount).toEqual(1)
        expect(customCancelCount).toEqual(1)

    }


    it("vblankDrivenStartAndStopRepeatsNavigationWhenRunningAndStaysIdleWhenStopped", timeoutMs = 15_000L) {

        val previousFactory = GenericUI.activeFactory
        GenericUI.initialize(FakeGamepadDialogTestFactory())
        try {
            val manager = GamepadManager()
            val root = VStack()
            val b1 = Button("One").apply { setTestBounds(Rect(0, 0, 100, 40)) }
            val b2 = Button("Two").apply { setTestBounds(Rect(0, 50, 100, 40)) }
            val b3 = Button("Three").apply { setTestBounds(Rect(0, 100, 100, 40)) }
            root.addChild(b1)
            root.addChild(b2)
            root.addChild(b3)

            val navigator = GamepadUiNavigator(root = root, gamepadManager = manager)
            expect(navigator.isRunning).toBe(false)
            expect(navigator.isWatchingVBlank).toBe(false)

            manager.setSyntheticController(padFrame(buttonsMask = GamepadButton.DPAD_DOWN.bitMask))
            Animator.advanceTimeBy(64.0)
            expect(navigator.focusedComponent === null).toBe(true)

            manager.setSyntheticController(padFrame())
            navigator.start()
            expect(navigator.isRunning).toBe(true)
            expect(navigator.isWatchingVBlank).toBe(true)

            // Connected neutral tick resolves initial focus onto b1
            Animator.advanceTimeBy(32.0)
            expect(navigator.focusedComponent === b1).toBe(true)

            // Pressing & holding DPAD_DOWN moves b1 -> b2, and holding through repeat interval advances b2 -> b3
            manager.setSyntheticController(padFrame(buttonsMask = GamepadButton.DPAD_DOWN.bitMask))
            Animator.advanceTimeBy(32.0)
            expect(navigator.focusedComponent === b2).toBe(true)

            Animator.advanceTimeBy(400.0)
            expect(navigator.focusedComponent === b3).toBe(true)

            navigator.stop()
            expect(navigator.isRunning).toBe(false)
            expect(navigator.isWatchingVBlank).toBe(false)

            // While stopped, VBlank ticks do no work (0% CPU idle)
            Animator.advanceTimeBy(300.0)
            expect(navigator.focusedComponent === b3).toBe(true)

            navigator.detach()
            expect(navigator.isWatchingVBlank).toBe(false)
        } finally {
            GenericUI.resetForTests()
            GenericUI.activeFactory = previousFactory
        }

    }
}
