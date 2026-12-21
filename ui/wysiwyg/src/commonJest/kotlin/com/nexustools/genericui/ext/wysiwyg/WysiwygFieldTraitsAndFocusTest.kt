package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.enums.form.TextFieldClearButtonMode
import com.nexustools.genericui.enums.form.TextInputType
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.event.KeyEvent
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
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssShadowList
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.style.theme.ThemeConfig
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.WindowConfiguration
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private open class WysiwygStubImpl(
    override val componentClassPrefix: String = "stub"
) : NativeImpl<Any> {
    override val nativeWidget: Any = Any()
    override var isDisposed: Boolean = false
    private var cls: String = ""
    private var visible: Boolean = true
    private var enabled: Boolean = true
    private var focused: Boolean = false
    private var tooltip: String? = null
    override fun dispose() { isDisposed = true }
    override fun setClass(className: String) { cls = className }
    override fun getClass(): String = cls
    override fun addClass(className: String) {}
    override fun removeClass(className: String) {}
    override fun hasClass(className: String): Boolean = false
    override fun setVisible(visible: Boolean) { this.visible = visible }
    override fun isVisible(): Boolean = visible
    override fun setEnabled(enabled: Boolean) { this.enabled = enabled }
    override fun isEnabled(): Boolean = enabled
    override fun setFocusedState(focused: Boolean) { this.focused = focused }
    override fun isFocusedState(): Boolean = focused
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

private open class WysiwygContainerImpl(prefix: String) : WysiwygStubImpl(prefix), ContainerNativeImpl<Any> {
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}

private class WysiwygFakeStyledTextInputImpl : WysiwygStubImpl("wysiwyg-field-input"), StyledTextInputNativeImpl<Any> {
    private var v = ""
    private var p = ""
    private var l: String? = null
    var inputType: TextInputType = TextInputType.TEXT
    var clearButtonMode: TextFieldClearButtonMode = TextFieldClearButtonMode.NEVER
    var selectAllOnFocus: Boolean = false
    var focusListener: ((Boolean) -> Unit)? = null
    override fun setValue(value: String) { v = value }
    override fun getValue(): String = v
    override fun setPlaceholder(placeholder: String) { p = placeholder }
    override fun getPlaceholder(): String = p
    override fun setLabel(label: String?) { l = label }
    override fun getLabel(): String? = l
    override fun setReadOnly(readOnly: Boolean) {}
    override fun setPasswordMode(password: Boolean) {}
    override fun setMultiline(multiline: Boolean) {}
    override fun setOnValueChanged(listener: ((String) -> Unit)?) {}
    override fun setOnSubmit(listener: ((String) -> Unit)?) {}
    override fun setInputType(type: TextInputType) { inputType = type }
    override fun setClearButtonMode(mode: TextFieldClearButtonMode) { clearButtonMode = mode }
    override fun setSelectAllOnFocus(selectAll: Boolean) { selectAllOnFocus = selectAll }
    override fun setOnFocusChanged(listener: ((Boolean) -> Unit)?) { focusListener = listener }
    override fun setBaseVisuals(visuals: StyledVisualSpec) {}
    override fun getBaseVisuals(): StyledVisualSpec = StyledVisualSpec()
    override fun setHoverVisuals(visuals: StyledVisualSpec?) {}
    override fun getHoverVisuals(): StyledVisualSpec? = null
    override fun setFocusVisuals(visuals: StyledVisualSpec?) {}
    override fun getFocusVisuals(): StyledVisualSpec? = null
    override fun setActiveVisuals(visuals: StyledVisualSpec?) {}
    override fun getActiveVisuals(): StyledVisualSpec? = null
    override fun setDisabledVisuals(visuals: StyledVisualSpec?) {}
    override fun getDisabledVisuals(): StyledVisualSpec? = null

    fun simulateNativeBlur() {
        setFocusedState(false)
        focusListener?.invoke(false)
    }
}

private class WysiwygFakeFactory : NativeFactory {
    val textInputs = mutableListOf<WysiwygFakeStyledTextInputImpl>()
    private fun unsupported(): Nothing = throw UnsupportedOperationException("Unused")
    override val backendTarget: BackendTarget = BackendTarget.IOS
    override fun createApplication(): ApplicationNativeImpl<*> = unsupported()
    override fun createWindow(): WindowNativeImpl<*> = object : WysiwygContainerImpl("window"), WindowNativeImpl<Any> {
        override val supportsCustomTitleBar: Boolean = false
        override val supportsEmbeddedMenuBarInTitleBar: Boolean = false
        override val supportsMultiWindow: Boolean = false
        private var t = "Test"
        private var s = Size(390, 844)
        private var st = WindowState.NORMAL
        private var fs = false
        override fun setTitle(title: String) { t = title }
        override fun getTitle(): String = t
        override fun setWindowSize(size: Size) { s = size }
        override fun getWindowSize(): Size = s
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
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = WysiwygContainerImpl(classPrefix)
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> =
        object : WysiwygContainerImpl(classPrefix), StyledContainerNativeImpl<Any> {
            private var v = StyledVisualSpec()
            override fun setStyledVisuals(visuals: StyledVisualSpec) { v = visuals }
            override fun getStyledVisuals(): StyledVisualSpec = v
        }
    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> = unsupported()
    override fun createBookContainer(): BookContainerNativeImpl<*> = unsupported()
    override fun createScrollView(): ScrollViewNativeImpl<*> = unsupported()
    override fun createDivider(): DividerNativeImpl<*> = unsupported()
    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> = object : WysiwygStubImpl("text"), TextNativeImpl<Any> {
        private var t = ""
        private var m: Int? = null
        override fun setText(text: String) { t = text }
        override fun getText(): String = t
        override fun setMaxLines(maxLines: Int?) { m = maxLines }
        override fun getMaxLines(): Int? = m
    }
    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = unsupported()
    override fun createImage(): ImageNativeImpl<*> = unsupported()
    override fun createTable(): TableNativeImpl<*> = unsupported()
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> = unsupported()
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> = unsupported()
    override fun createTextInput(multiline: Boolean): TextInputNativeImpl<*> = WysiwygFakeStyledTextInputImpl().also { textInputs.add(it) }
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String): StyledTextInputNativeImpl<*> =
        WysiwygFakeStyledTextInputImpl().also { textInputs.add(it) }
    override fun createDropdown(): DropdownNativeImpl<*> = unsupported()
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
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = unsupported()
}

@JestSuite
val wysiwygFieldTraitsAndFocusSuite: JestSuiteNode = jestSuite("WysiwygFieldTraitsAndFocusTest") {

    it("forwards inputType, clearButtonMode, selectAllOnFocus, strips proxy border/radius/shadow, and syncs native blur") {
        val factory = WysiwygFakeFactory()
        val window = Window("Wysiwyg Traits Test")
        val focusHistory = mutableListOf<Boolean>()
        val field = WysiwygField(
            initialText = "https://example.org",
            focusStyleMode = WysiwygFocusStyleMode.PLAIN_ON_FOCUS
        ).apply {
            inputType = TextInputType.URL
            clearButtonMode = TextFieldClearButtonMode.WHILE_EDITING
            selectAllOnFocus = true
            onFocusChanged = { focusHistory.add(it) }
        }

        // ProxyInputField has clean zeroed border/radius/shadow inline defaults
        expect(field.inputField.style.borderWidth).toEqual(CssEdgeLengths.ZERO)
        expect(field.inputField.style.borderStyle).toEqual(CssBorderStyle.NONE)
        expect(field.inputField.style.borderRadius).toEqual(CssCornerRadii.ZERO)
        expect(field.inputField.style.boxShadow).toEqual(CssShadowList.NONE)

        window.setContent(Container().apply { addChild(field) })
        window.show(factory)

        field.requestFocus()
        expect(field.isFocused).toBe(true)
        expect(field.isDisplayLayerVisible).toBe(false)
        expect(field.isInputLayerVisible).toBe(true)
        expect(focusHistory).toEqual(listOf(true))

        val nativeInput = factory.textInputs.single()
        expect(nativeInput.inputType).toEqual(TextInputType.URL)
        expect(nativeInput.clearButtonMode).toEqual(TextFieldClearButtonMode.WHILE_EDITING)
        expect(nativeInput.selectAllOnFocus).toBe(true)

        // Native OS blur cleanly syncs back to WysiwygField
        nativeInput.simulateNativeBlur()
        expect(field.isFocused).toBe(false)
        expect(field.isDisplayLayerVisible).toBe(true)
        expect(field.isInputLayerVisible).toBe(false)
        expect(focusHistory).toEqual(listOf(true, false))

        window.dispose()
    }
}
