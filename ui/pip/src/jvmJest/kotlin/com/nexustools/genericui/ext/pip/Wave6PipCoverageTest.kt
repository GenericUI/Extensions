package com.nexustools.genericui.ext.pip

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.LayeredContainer
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.core.UiTimerScheduler
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.pip.swing.SwingFloatingPipBackend
import com.nexustools.genericui.ext.pip.swing.SwingPipProvider
import com.nexustools.genericui.geometry.Point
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
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.WindowConfiguration
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private open class Wave6PipStubImpl(
    override val componentClassPrefix: String
) : NativeImpl<Any> {
    override val nativeWidget: Any = Any()
    override var isDisposed: Boolean = false
    private var cls = ""
    private var vis = true
    private var ena = true
    private var tip: String? = null
    override fun dispose() { isDisposed = true }
    override fun setClass(className: String) { cls = className }
    override fun getClass(): String = cls
    override fun addClass(className: String) { cls = "$cls $className".trim() }
    override fun removeClass(className: String) { cls = cls.split(' ').filter { it != className }.joinToString(" ") }
    override fun hasClass(className: String): Boolean = cls.split(' ').any { it == className }
    override fun setVisible(visible: Boolean) { vis = visible }
    override fun isVisible(): Boolean = vis
    override fun setEnabled(enabled: Boolean) { ena = enabled }
    override fun isEnabled(): Boolean = ena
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
}

private open class Wave6PipContainerImpl(prefix: String) : Wave6PipStubImpl(prefix), ContainerNativeImpl<Any> {
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}

private class Wave6PipStyledContainerImpl(prefix: String) : Wave6PipContainerImpl(prefix), StyledContainerNativeImpl<Any> {
    private var visuals = StyledVisualSpec()
    override fun setStyledVisuals(visuals: StyledVisualSpec) { this.visuals = visuals }
    override fun getStyledVisuals(): StyledVisualSpec = visuals
}

private class Wave6PipButtonImpl(prefix: String) : Wave6PipStubImpl(prefix), ButtonNativeImpl<Any> {
    private var t = ""
    private var i: String? = null
    override fun setText(text: String) { t = text }
    override fun getText(): String = t
    override fun setIcon(icon: String?) { i = icon }
    override fun getIcon(): String? = i
}

private class Wave6PipStyledButtonImpl(prefix: String) : Wave6PipStubImpl(prefix), StyledButtonNativeImpl<Any> {
    private var t = ""
    private var i: String? = null
    private var baseV = StyledVisualSpec()
    private var hoverV: StyledVisualSpec? = null
    private var focusV: StyledVisualSpec? = null
    private var activeV: StyledVisualSpec? = null
    private var disabledV: StyledVisualSpec? = null
    override fun setText(text: String) { t = text }
    override fun getText(): String = t
    override fun setIcon(icon: String?) { i = icon }
    override fun getIcon(): String? = i
    override fun setBaseVisuals(visuals: StyledVisualSpec) { baseV = visuals }
    override fun getBaseVisuals(): StyledVisualSpec = baseV
    override fun setHoverVisuals(visuals: StyledVisualSpec?) { hoverV = visuals }
    override fun getHoverVisuals(): StyledVisualSpec? = hoverV
    override fun setFocusVisuals(visuals: StyledVisualSpec?) { focusV = visuals }
    override fun getFocusVisuals(): StyledVisualSpec? = focusV
    override fun setActiveVisuals(visuals: StyledVisualSpec?) { activeV = visuals }
    override fun getActiveVisuals(): StyledVisualSpec? = activeV
    override fun setDisabledVisuals(visuals: StyledVisualSpec?) { disabledV = visuals }
    override fun getDisabledVisuals(): StyledVisualSpec? = disabledV
}

private class Wave6PipStyledCompImpl(prefix: String) : Wave6PipStubImpl(prefix), StyledComponentNativeImpl<Any> {
    private var visuals = StyledVisualSpec()
    override fun setStyledVisuals(visuals: StyledVisualSpec) { this.visuals = visuals }
    override fun getStyledVisuals(): StyledVisualSpec = visuals
    override fun setHoverVisuals(visuals: StyledVisualSpec?) {}
    override fun setFocusVisuals(visuals: StyledVisualSpec?) {}
    override fun setActiveVisuals(visuals: StyledVisualSpec?) {}
    override fun setDisabledVisuals(visuals: StyledVisualSpec?) {}
}

private class Wave6PipImageImpl : Wave6PipStubImpl("img"), ImageNativeImpl<Any> {
    private var src: String? = null
    private var fit: ObjectFit = ObjectFit.CONTAIN
    override fun setSourceUrl(url: String?) { src = url }
    override fun getSourceUrl(): String? = src
    override fun setFallbackText(fallback: String?) {}
    override fun setObjectFit(fit: ObjectFit) { this.fit = fit }
    override fun getObjectFit(): ObjectFit = fit
}

private class Wave6PipTextImpl(prefix: String) : Wave6PipStubImpl(prefix), TextNativeImpl<Any> {
    private var t = ""
    private var m: Int? = null
    override fun setText(text: String) { t = text }
    override fun getText(): String = t
    override fun setMaxLines(maxLines: Int?) { m = maxLines }
    override fun getMaxLines(): Int? = m
}

private class Wave6PipWindowImpl : Wave6PipContainerImpl("win"), WindowNativeImpl<Any> {
    override val supportsCustomTitleBar: Boolean = true
    override val supportsEmbeddedMenuBarInTitleBar: Boolean = true
    override val supportsMultiWindow: Boolean = true
    private var t = "Win"
    private var posX = 100
    private var posY = 100
    private var sz = Size(800, 600)
    private var st = WindowState.NORMAL
    private var fs = false
    private var stateCb: ((WindowState) -> Unit)? = null
    private var closeCb: (() -> Boolean)? = null
    override fun setTitle(title: String) { t = title }
    override fun getTitle(): String = t
    override fun setWindowSize(size: Size) { sz = size }
    override fun getWindowSize(): Size = sz
    override fun setWindowPosition(x: Int, y: Int) { posX = x; posY = y }
    override fun getWindowPosition(): Point = Point(posX.toFloat(), posY.toFloat())
    override fun hasExplicitWindowPosition(): Boolean = true
    override fun setWindowState(state: WindowState) {
        val prev = st
        st = state
        if (prev != state) {
            stateCb?.invoke(state)
        }
    }
    override fun getWindowState(): WindowState = st
    override fun setFullscreen(fullscreen: Boolean, cutoutMode: DisplayCutoutMode) { fs = fullscreen }
    override fun isFullscreen(): Boolean = fs
    override fun applyTitleBarInstructions(titleBar: TitleBar?) {}
    override fun setMenuBarNative(menuBarImpl: MenuBarNativeImpl<*>?) {}
    override fun setNavBarNative(navBarImpl: NativeImpl<*>?) {}
    override fun setBottomNavigationBarNative(bottomNavImpl: NativeImpl<*>?) {}
    override fun showWindow() {}
    override fun closeWindow() { closeCb?.invoke() }
    override fun setOnWindowStateChanged(listener: ((WindowState) -> Unit)?) { stateCb = listener }
    override fun setOnWindowResize(listener: ((WindowConfiguration) -> Unit)?) {}
    override fun setOnWindowFocusChanged(listener: ((Boolean) -> Unit)?) {}
    override fun setOnWindowCloseRequested(listener: (() -> Boolean)?) { closeCb = listener }
}

private class Wave6PipTestFactory : NativeFactory {
    private fun unused(): Nothing = throw UnsupportedOperationException("unused")
    override val backendTarget: BackendTarget = BackendTarget.Swing
    override fun createApplication(): ApplicationNativeImpl<*> = unused()
    override fun createWindow(): WindowNativeImpl<*> = Wave6PipWindowImpl()
    override fun createMenuBar(): MenuBarNativeImpl<*> = unused()
    override fun createMenu(): MenuNativeImpl<*> = unused()
    override fun createMenuItem(checkable: Boolean, radio: Boolean): MenuItemNativeImpl<*> = unused()
    override fun createContextMenu(): ContextMenuNativeImpl<*> = unused()
    override fun createDockWorkspace(): DockWorkspaceNativeImpl<*> = unused()
    override fun createDockArea(): DockAreaNativeImpl<*> = unused()
    override fun createDockGroup(): DockGroupNativeImpl<*> = unused()
    override fun createDockPanel(): DockPanelNativeImpl<*> = unused()
    override fun createDockWindow(): DockWindowNativeImpl<*> = unused()
    override fun createToolPalette(): ToolPaletteNativeImpl<*> = unused()
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = Wave6PipContainerImpl(classPrefix)
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> = Wave6PipStyledContainerImpl(classPrefix)
    override fun createBookContainer(): BookContainerNativeImpl<*> = unused()
    override fun createScrollView(): ScrollViewNativeImpl<*> = unused()
    override fun createDivider(): DividerNativeImpl<*> = unused()
    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> = Wave6PipTextImpl(classPrefix)
    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = unused()
    override fun createImage(): ImageNativeImpl<*> = Wave6PipImageImpl()
    override fun createTable(): TableNativeImpl<*> = unused()
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> = Wave6PipButtonImpl(classPrefix)
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> = Wave6PipStyledButtonImpl(classPrefix)
    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> = Wave6PipStyledCompImpl(classPrefix)
    override fun createDropdown(): DropdownNativeImpl<*> = unused()
    override fun createTextInput(multiline: Boolean): TextInputNativeImpl<*> = unused()
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String): StyledTextInputNativeImpl<*> = unused()
    override fun createSelect(): SelectNativeImpl<*> = unused()
    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean): CheckboxNativeImpl<*> = unused()
    override fun createRangeSlider(): RangeSliderNativeImpl<*> = unused()
    override fun createTab(closable: Boolean): TabNativeImpl<*> = unused()
    override fun createTabContainer(): TabContainerNativeImpl<*> = unused()
    override fun createNavbar(): NavbarNativeImpl<*> = unused()
    override fun createBottomNavigationBar(): BottomNavigationBarNativeImpl<*> = unused()
    override fun createProgressBar(): ProgressBarNativeImpl<*> = unused()
    override fun createSpinner(): SpinnerNativeImpl<*> = unused()
    override fun createPopover(): PopoverNativeImpl<*> = unused()
    override fun createDialogWindow(): DialogWindowNativeImpl<*> = unused()
    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = unused()
    override fun createStandardDialogs(): StandardDialogsNativeImpl = unused()
    override fun createLazyList(): LazyListNativeImpl<*> = unused()
    override fun createLazyGrid(): LazyGridNativeImpl<*> = unused()
    override fun createTreeView(): TreeViewNativeImpl<*> = unused()
    override fun createPermissionManager(): PermissionManagerNativeImpl = unused()
    override fun createSystemTray(): SystemTrayNativeImpl = unused()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = unused()
}

private class PlainPipFragment : Fragment()

@PiPCompatible
private class AnnotatedPipContainer : Container("annotated", "annotated-pip")

@JestSuite
val wave6PipCoverageSuite: JestSuiteNode = jestSuite("Wave6PipCoverageTest") {
    var savedFactory: NativeFactory? = null

    beforeEach {
        savedFactory = GenericUI.activeFactory
        PipRegistry.resetForTest()
        FragmentPipRegistry.clearForTest()
        UiTimerScheduler.clearAllTimers()
    }

    afterEach {
        UiTimerScheduler.clearAllTimers()
        FragmentPipRegistry.clearForTest()
        PipRegistry.resetForTest()
        val f = savedFactory
        if (f != null) GenericUI.initialize(f) else GenericUI.activeFactory = null
    }

    it("covers SwingPipProvider.register, FragmentPipHelper edge paths, and SwingFloatingPipBackend detach/toggle") {
        val factory = Wave6PipTestFactory()
        GenericUI.initialize(factory)

        SwingPipProvider.register()
        expect(PipRegistry.hasRegisteredFactory()).toBe(true)

        val frag = PlainPipFragment()
        val target = AnnotatedPipContainer().apply {
            style.width = CssLength.PERCENT_100
            style.height = CssLength.PERCENT_100
        }
        val parentBox = object : Container() {
            override var isDisposed: Boolean = false
            override fun dispose() {
                isDisposed = true
                super.dispose()
            }
        }.apply { addChild(target) }
        val win1 = Window("Win1", Size(1024, 768)).apply {
            setContent(parentBox)
            show(factory)
        }
        val win2 = Window("Win2", Size(800, 600)).apply {
            setContent(Container())
            show(factory)
        }

        val helper = FragmentPipHelper(frag)
        expect(helper.capabilities.isSupported).toBe(true)
        expect(helper.isEnteringPip).toBe(false)
        expect(helper.exitPip()).toBe(false)

        // Missing target -> false
        expect(helper.isTargetSupported()).toBe(false)
        expect(helper.enterPip()).toBe(false)

        var primaryTriggered = 0
        helper.pipTarget = target
        helper.actionsProvider = {
            listOf(
                PipAction(id = "play", label = "Play", icon = PipActionIcon.PLAY, isPrimary = true) {
                    primaryTriggered++
                }
            )
        }
        expect(helper.isTargetSupported()).toBe(true)
        val primaryFn = helper.resolveEffectivePrimaryAction()
        expect(primaryFn != null).toBe(true)
        primaryFn?.invoke()
        expect(primaryTriggered).toEqual(1)

        // bindWindow -> switch window -> unbindWindow -> rebind
        helper.bindWindow(win1)
        expect(FragmentPipRegistry.findForWindow(win1)).toBe(helper)
        helper.bindWindow(win2)
        expect(FragmentPipRegistry.findForWindow(win1)).toBeNull()
        expect(FragmentPipRegistry.findForWindow(win2)).toBe(helper)
        helper.bindWindow(null)
        expect(FragmentPipRegistry.findForWindow(win2)).toBeNull()
        helper.bindWindow(win1)

        // togglePip enters and exits
        expect(helper.togglePip()).toBe(true)
        expect(helper.isInPipMode).toBe(true)
        expect(helper.enterPip()).toBe(true) // idempotent when already in PiP

        // dispatchCloseRequestedFromBackend ignored when dispatchCloseActionOnDismiss = false
        var closeCount = 0
        helper.onCloseRequested = { closeCount++ }
        helper.configProvider = { PipSessionConfig(dispatchCloseActionOnDismiss = false) }
        helper.dispatchCloseRequestedFromBackend()
        expect(closeCount).toEqual(0)

        // Test unbindWindow while in PiP -> calls detachHost -> exitPipImmediate
        helper.unbindWindow()
        expect(helper.isInPipMode).toBe(false)

        // Disabled helper prevents enterPip
        helper.isEnabledProvider = { false }
        expect(helper.enterPip()).toBe(false)

        helper.dispose()
        win1.close()
        win2.close()
    }

    it("covers PipTargetBoundsTracker, ComponentReparentSlot, PipControlOverlay chrome mode, and PipComponentClassifier") {
        val factory = Wave6PipTestFactory()
        GenericUI.initialize(factory)

        val win = Window("BoundsWin", Size(900, 600)).apply {
            setContent(Container())
            show(factory)
        }
        val target = Container().apply {
            style.width = CssLength.PERCENT_100
            style.height = CssLength.PERCENT_100
        }
        val tracker = PipTargetBoundsTracker()
        tracker.configure(win, target, aspectRatioNumerator = 0, aspectRatioDenominator = 0)
        expect(tracker.lastVisibleWindowBounds).toEqual(Rect(100, 100, 900, 600))
        expect(tracker.lastVisibleTargetScreenRect != null).toBe(true)

        // Minimized window and offscreen sentinel ignored
        win.minimize()
        expect(tracker.captureIfVisible()).toEqual(tracker.lastVisibleTargetScreenRect)
        win.restore()
        win.windowBounds = Rect(-32000, -32000, 100, 100)
        expect(tracker.captureIfVisible()).toEqual(tracker.lastVisibleTargetScreenRect)

        val fallbackRect = tracker.resolveCurrentOrCachedScreenRect(PipSessionConfig())
        expect(fallbackRect.width > 0).toBe(true)
        val dockRect = tracker.resolveDefaultDockRect(PipSessionConfig())
        expect(dockRect.width > 0).toBe(true)

        // ComponentReparentSlot ancestor/self rejection, switch host, and disposed originalParent
        val slot = ComponentReparentSlot()
        val hostA = Container()
        val hostB = LayeredContainer()
        val parentBox = object : Container() {
            override var isDisposed: Boolean = false
            override fun dispose() {
                isDisposed = true
                super.dispose()
            }
        }.apply { addChild(target) }
        expect(slot.moveInto(parentBox, target)).toBe(false)
        expect(slot.moveInto(target, target)).toBe(false)
        expect(slot.moveInto(target, hostA)).toBe(true)
        expect(slot.moveInto(target, hostA)).toBe(true)
        expect(slot.moveInto(target, hostB)).toBe(true)
        parentBox.dispose()
        expect(slot.restore()).toBe(true)

        // PipControlOverlay action replacement, disabled action, and customTitleBarEnabled toggle
        var enabledClicks = 0
        var disabledClicks = 0
        val overlay = PipControlOverlay(
            onRestoreRequested = {},
            onCloseRequested = {},
            onDragMoveRequested = {},
            actions = listOf(
                PipAction("a1", "Enabled", PipActionIcon.PLAY, enabled = true) { enabledClicks++ },
                PipAction("a2", "Disabled", PipActionIcon.PAUSE, enabled = false) { disabledClicks++ }
            )
        )
        overlay.actionButtons[0].onClick?.invoke()
        overlay.actionButtons[1].onClick?.invoke()
        expect(enabledClicks).toEqual(1)
        expect(disabledClicks).toEqual(0)

        overlay.updateActions(listOf(PipAction("a3", "Mute", PipActionIcon.MUTE) {}))
        expect(overlay.actionButtons.size).toEqual(1)

        overlay.syncWindowChrome(win)
        overlay.customTitleBarEnabled = false
        expect(overlay.customTitleBarEnabled).toBe(false)
        overlay.customTitleBarEnabled = true
        overlay.dispose()

        // PipComponentClassifier ineligible target
        val ineligible = object : Container(), PipTarget {
            override val pipContentKind: PipContentKind = PipContentKind.GENERIC
            override val isPipEligible: Boolean = false
        }
        expect(PipComponentClassifier.hasExplicitPipCompatibleMarker(ineligible)).toBe(false)
        expect(PipComponentClassifier.isSupportedForCapabilities(ineligible, PipCapabilities(isSupported = true))).toBe(false)
        win.close()
    }
}
