package com.nexustools.genericui.ext.pip

import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.FragmentContainer
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.GenericUiAppDescriptor
import com.nexustools.genericui.core.GenericUiExtensionRegistry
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
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.style.theme.ThemeStyleSheetRegistry
import com.nexustools.genericui.window.IWindow
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.TitleCapabilities
import com.nexustools.genericui.window.WindowConfiguration
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.GraphicsEnvironment

private open class Wave8PipStubImpl(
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

private open class Wave8PipContainerImpl(prefix: String) : Wave8PipStubImpl(prefix), ContainerNativeImpl<Any> {
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}

private class Wave8PipStyledContainerImpl(prefix: String) : Wave8PipContainerImpl(prefix), StyledContainerNativeImpl<Any> {
    private var visuals = StyledVisualSpec()
    override fun setStyledVisuals(visuals: StyledVisualSpec) { this.visuals = visuals }
    override fun getStyledVisuals(): StyledVisualSpec = visuals
}

private open class Wave8PipButtonImpl(prefix: String) : Wave8PipStubImpl(prefix), ButtonNativeImpl<Any> {
    private var t = ""
    private var i: String? = null
    override fun setText(text: String) { t = text }
    override fun getText(): String = t
    override fun setIcon(icon: String?) { i = icon }
    override fun getIcon(): String? = i
}

private class Wave8PipStyledButtonImpl(prefix: String) : Wave8PipButtonImpl(prefix), StyledButtonNativeImpl<Any> {
    private var baseV = StyledVisualSpec()
    private var hoverV: StyledVisualSpec? = null
    private var focusV: StyledVisualSpec? = null
    private var activeV: StyledVisualSpec? = null
    private var disabledV: StyledVisualSpec? = null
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

private class Wave8PipStyledCompImpl(prefix: String) : Wave8PipStubImpl(prefix), StyledComponentNativeImpl<Any> {
    private var visuals = StyledVisualSpec()
    override fun setStyledVisuals(visuals: StyledVisualSpec) { this.visuals = visuals }
    override fun getStyledVisuals(): StyledVisualSpec = visuals
    override fun setHoverVisuals(visuals: StyledVisualSpec?) {}
    override fun setFocusVisuals(visuals: StyledVisualSpec?) {}
    override fun setActiveVisuals(visuals: StyledVisualSpec?) {}
    override fun setDisabledVisuals(visuals: StyledVisualSpec?) {}
}

private class Wave8PipImageImpl : Wave8PipStubImpl("img"), ImageNativeImpl<Any> {
    private var src: String? = null
    private var fit: ObjectFit = ObjectFit.CONTAIN
    override fun setSourceUrl(url: String?) { src = url }
    override fun getSourceUrl(): String? = src
    override fun setFallbackText(fallback: String?) {}
    override fun setObjectFit(fit: ObjectFit) { this.fit = fit }
    override fun getObjectFit(): ObjectFit = fit
}

private class Wave8PipTextImpl(prefix: String) : Wave8PipStubImpl(prefix), TextNativeImpl<Any> {
    private var t = ""
    private var m: Int? = null
    override fun setText(text: String) { t = text }
    override fun getText(): String = t
    override fun setMaxLines(maxLines: Int?) { m = maxLines }
    override fun getMaxLines(): Int? = m
}

private class Wave8PipWindowImpl : Wave8PipContainerImpl("win"), WindowNativeImpl<Any> {
    override val supportsCustomTitleBar: Boolean = true
    override val supportsEmbeddedMenuBarInTitleBar: Boolean = true
    override val supportsMultiWindow: Boolean = true
    private var t = ""
    private var posX = 80
    private var posY = 80
    private var sz = Size(900, 600)
    private var st = WindowState.NORMAL
    private var fs = false
    private var shown = false
    private var stateCb: ((WindowState) -> Unit)? = null
    private var closeCb: (() -> Boolean)? = null
    var systemMoveCount = 0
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
        if (prev != state) stateCb?.invoke(state)
    }
    override fun getWindowState(): WindowState = st
    override fun setFullscreen(fullscreen: Boolean, cutoutMode: DisplayCutoutMode) { fs = fullscreen }
    override fun isFullscreen(): Boolean = fs
    override fun applyTitleBarInstructions(titleBar: TitleBar?) {}
    override fun setMenuBarNative(menuBarImpl: MenuBarNativeImpl<*>?) {}
    override fun setNavBarNative(navBarImpl: NativeImpl<*>?) {}
    override fun setBottomNavigationBarNative(bottomNavImpl: NativeImpl<*>?) {}
    override fun showWindow() { shown = true }
    override fun closeWindow() { shown = false; closeCb?.invoke() }
    override fun startSystemMove() { systemMoveCount++ }
    override fun setOnWindowStateChanged(listener: ((WindowState) -> Unit)?) { stateCb = listener }
    override fun setOnWindowResize(listener: ((WindowConfiguration) -> Unit)?) {}
    override fun setOnWindowFocusChanged(listener: ((Boolean) -> Unit)?) {}
    override fun setOnWindowCloseRequested(listener: (() -> Boolean)?) { closeCb = listener }
}

private class Wave8PipTestFactory(
    override val backendTarget: BackendTarget = BackendTarget.Swing
) : NativeFactory {
    private fun unused(): Nothing = throw UnsupportedOperationException("unused")
    override fun createApplication(): ApplicationNativeImpl<*> = unused()
    override fun createWindow(): WindowNativeImpl<*> = Wave8PipWindowImpl()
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
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = Wave8PipContainerImpl(classPrefix)
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> = Wave8PipStyledContainerImpl(classPrefix)
    override fun createBookContainer(): BookContainerNativeImpl<*> = unused()
    override fun createScrollView(): ScrollViewNativeImpl<*> = unused()
    override fun createDivider(): DividerNativeImpl<*> = unused()
    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> = Wave8PipTextImpl(classPrefix)
    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = unused()
    override fun createImage(): ImageNativeImpl<*> = Wave8PipImageImpl()
    override fun createTable(): TableNativeImpl<*> = unused()
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> = Wave8PipButtonImpl(classPrefix)
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> = Wave8PipStyledButtonImpl(classPrefix)
    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> = Wave8PipStyledCompImpl(classPrefix)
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

private class Wave8DefaultSessionSource : PipSessionSource {
    override val pipTarget: AbstractComponent? = null
    override val shouldAutoEnterPip: Boolean = false
    override val pipAspectRatio: Pair<Int, Int> = 16 to 9
    override val pipTitle: String = "Default Source"
}

private class Wave8RejectingBackend : PipBackend {
    override val capabilities: PipCapabilities = PipCapabilities(
        isSupported = true,
        supportedContentKinds = setOf(PipContentKind.GENERIC, PipContentKind.VIDEO, PipContentKind.CANVAS)
    )
    override val isInPipMode: Boolean = false
    override fun supportsComponent(component: AbstractComponent): Boolean = true
    override fun attachHost(window: IWindow?, fragment: Fragment?, helper: FragmentPipHelper) {}
    override fun detachHost() {}
    override fun syncSessionState() {}
    override fun enterPip(): Boolean = false
    override fun exitPip(): Boolean = false
}

@JestSuite
val wave8PipCoverageSuite: JestSuiteNode = jestSuite("Wave8PipCoverage") {
    var savedFactory: NativeFactory? = null

    beforeEach {
        savedFactory = GenericUI.activeFactory
        PipRegistry.resetForTest()
        FragmentPipRegistry.clearForTest()
        UiTimerScheduler.clearAllTimers()
        Animator.cancelAllAnimations()
    }

    afterEach {
        Animator.cancelAllAnimations()
        UiTimerScheduler.clearAllTimers()
        FragmentPipRegistry.clearForTest()
        PipRegistry.resetForTest()
        ThemeStyleSheetRegistry.unregisterCompiledThemeStyleSheet("wave8-custom-theme")
        val f = savedFactory
        if (f != null) GenericUI.initialize(f) else GenericUI.activeFactory = null
    }

    it("covers PipWindowTitleBar constructors, pointer/hover/close/drag handlers, Fragment/FragmentContainer resolution, and fullscreen listener") {
        val factory = Wave8PipTestFactory()
        GenericUI.initialize(factory)

        val win = object : Window("", Size(640, 480)) {
            override val titleCapabilities: TitleCapabilities = TitleCapabilities(
                isTitleBarRequired = true,
                supportsCustomTitleBar = true,
                supportsCustomComponents = true
            )
        }
        win.setContent(Container())
        win.show(factory)

        // Default constructor & property setters
        val bar = PipWindowTitleBar()
        expect(bar.heightPx).toEqual(PipWindowTitleBar.DEFAULT_HEIGHT_PX)
        bar.heightPx = PipWindowTitleBar.DEFAULT_HEIGHT_PX // same-value early return
        bar.heightPx = 40
        expect(bar.heightPx).toEqual(40)

        var chromeInteractions = 0
        var doubleClicks = 0
        var hoverPins = mutableListOf<Boolean>()
        bar.onChromeInteraction = { dbl ->
            chromeInteractions++
            if (dbl) doubleClicks++
        }
        bar.onHoverPinnedChanged = { pinned -> hoverPins.add(pinned) }

        // Resolve via FragmentContainer -> hostingIWindow
        val fragContainer = FragmentContainer().apply {
            hostingIWindow = win
        }
        fragContainer.addChild(bar)
        expect(bar.resolveAttachedWindow() === win).toBe(true)

        // Resolve via Fragment -> attachedWindow
        fragContainer.removeChild(bar)
        val frag = Fragment().apply { attachedWindow = win }
        frag.addChild(bar)
        expect(bar.resolveAttachedWindow() === win).toBe(true)

        // bindWindow explicitly + blank window title fallback
        bar.bindWindow(win)
        expect(bar.titleLabel.text).toEqual("")
        expect(bar.isWindowedTitleBarActive).toBe(true)

        // Accessory add & remove
        val acc = Button("Acc")
        bar.addTrailingAccessory(acc)
        bar.removeAccessory(acc)
        expect(bar.trailingAccessorySlot.children.contains(acc)).toBe(false)

        // Fullscreen listener triggers syncFromWindow
        win.setFullscreen(true)
        expect(bar.isWindowedTitleBarActive).toBe(false)
        win.setFullscreen(false)
        expect(bar.isWindowedTitleBarActive).toBe(true)

        // Hover enter/leave + click/doubleClick + drag move fallback (startSystemMove) + childButtonPress consume
        bar.onPointerEnter?.invoke(PointerEvent(10f, 10f))
        bar.onPointerLeave?.invoke(PointerEvent(10f, 10f))
        expect(hoverPins).toEqual(listOf(true, false))

        bar.closeButton.onPointerDown?.invoke(PointerEvent(1f, 1f))
        bar.onPointerDown?.invoke(PointerEvent(5f, 5f)) // consumes childButtonPressed
        bar.closeButton.onDoubleClick?.invoke()
        bar.onClick?.invoke()
        bar.onDoubleClick?.invoke()
        bar.onPointerDown?.invoke(PointerEvent(5f, 5f)) // calls win.startSystemMove()
        val winImpl = win.ensureNativeImpl() as Wave8PipWindowImpl
        expect(winImpl.systemMoveCount > 0).toBe(true)
        expect(chromeInteractions > 0).toBe(true)
        expect(doubleClicks > 0).toBe(true)
        expect(win.isWindowShown).toBe(true)

        // closeButton onClick with onCloseAction == null closes window
        bar.closeButton.onClick?.invoke()
        expect(win.isWindowShown).toBe(false)
        expect(winImpl.isDisposed).toBe(true)
        bar.dispose()
    }

    it("covers PipControlOverlay hover pin, hideChromeImmediately, touch-primary toggle, button hover, and all PipActionIcon glyphs") {
        val factory = Wave8PipTestFactory()
        GenericUI.initialize(factory)

        val allIcons = listOf(
            PipAction("1", "Play", PipActionIcon.PLAY) {},
            PipAction("2", "Pause", PipActionIcon.PAUSE) {},
            PipAction("3", "Prev", PipActionIcon.PREVIOUS) {},
            PipAction("4", "Next", PipActionIcon.NEXT) {},
            PipAction("5", "Back", PipActionIcon.SKIP_BACKWARD) {},
            PipAction("6", "Fwd", PipActionIcon.SKIP_FORWARD) {},
            PipAction("7", "Mute", PipActionIcon.MUTE) {},
            PipAction("8", "Unmute", PipActionIcon.UNMUTE) {},
            PipAction("9", "Restore", PipActionIcon.RESTORE) {},
            PipAction("10", "Close", PipActionIcon.CLOSE) {},
            PipAction("11", "Go", PipActionIcon.CUSTOM) {},
            PipAction("12", "   ", PipActionIcon.CUSTOM) {}
        )
        val overlay = PipControlOverlay(
            onRestoreRequested = {},
            onCloseRequested = {},
            onDragMoveRequested = {},
            actions = allIcons
        )
        expect(overlay.currentActions.size).toEqual(allIcons.size)
        expect(overlay.actionButtons.map { it.text }).toEqual(
            listOf("▶", "⏸", "⏮", "⏭", "⏪", "⏩", "🔇", "🔊", "⤢", "✕", "Go", "•")
        )

        // Title bar hover pin true / false
        overlay.windowTitleBar.onHoverPinnedChanged?.invoke(true)
        expect(overlay.isChromeVisible).toBe(true)
        overlay.windowTitleBar.onHoverPinnedChanged?.invoke(false)

        // Action button pointer enter/move/leave
        val btn = overlay.actionButtons[0]
        btn.onPointerEnter?.invoke(PointerEvent(1f, 1f))
        btn.onPointerMove?.invoke(PointerEvent(2f, 2f))
        btn.onPointerLeave?.invoke(PointerEvent(2f, 2f))

        // DragSurface pointer enter & non-primary button down
        overlay.dragSurface.onPointerEnter?.invoke(PointerEvent(5f, 5f))
        overlay.dragSurface.onPointerDown?.invoke(PointerEvent(5f, 5f, button = 1))
        overlay.hideChromeImmediately()
        expect(overlay.isChromeVisible).toBe(false)

        // Touch-primary click toggles chrome visibility
        GenericUI.initialize(Wave8PipTestFactory(BackendTarget.Android))
        overlay.dragSurface.onClick?.invoke()
        expect(overlay.isChromeVisible).toBe(true)
        overlay.dragSurface.onClick?.invoke()
        expect(overlay.isChromeVisible).toBe(false)
        overlay.dragSurface.onDoubleClick?.invoke()

        // Toggle windowed titlebar active -> fallbackControlsRow restore button re-mount
        GenericUI.initialize(factory)
        val win = object : Window("Win", Size(400, 300)) {
            override val titleCapabilities: TitleCapabilities = TitleCapabilities(
                isTitleBarRequired = true,
                supportsCustomTitleBar = true,
                supportsCustomComponents = true
            )
        }
        win.setContent(overlay)
        overlay.syncWindowChrome(win)
        expect(overlay.windowTitleBar.isWindowedTitleBarActive).toBe(true)
        overlay.customTitleBarEnabled = false
        expect(overlay.windowTitleBar.isWindowedTitleBarActive).toBe(false)

        overlay.dispose()
        win.close()
    }

    it("covers PipSessionSource defaults, PipExtension theme sheet & lifecycle hook, ComponentReparentSlot, PipTargetBoundsTracker, and FragmentPipHelper") {
        val factory = Wave8PipTestFactory()
        GenericUI.initialize(factory)

        // PipSessionSource defaults
        val src = Wave8DefaultSessionSource()
        expect(src.pipActions.isEmpty()).toBe(true)
        src.onPipPrimaryAction()
        src.onPipCloseRequested()
        src.onPipDoubleClickRequested()

        // PipExtension composeEffectiveStyleSheet with another registered sheet + lifecycle hook
        ThemeStyleSheetRegistry.registerCompiledThemeStyleSheet("wave8-custom-theme", CssStyleSheet())
        val composed = PipExtension.composeEffectiveStyleSheet()
        expect(composed).toBeNotNull()
        ThemeStyleSheetRegistry.unregisterCompiledThemeStyleSheet(PipExtension.DEFAULT_STYLE_MODULE_ID)
        val app = Application(title = "Wave8HookApp")
        GenericUiExtensionRegistry.dispatchAppPrepared(app, GenericUiAppDescriptor())
        expect(ThemeStyleSheetRegistry.getCompiledThemeEntries().any { it.first == PipExtension.DEFAULT_STYLE_MODULE_ID }).toBe(true)
        app.mainWindow.close()

        // PipTargetBoundsTracker cached fallback & zero-aspect clamp
        val tracker = PipTargetBoundsTracker()
        val cfg = PipSessionConfig(preferredWidthPx = 320, preferredHeightPx = 180, aspectRatioNumerator = 0, aspectRatioDenominator = 0)
        val defaultDock = tracker.resolveDefaultDockRect(cfg)
        expect(defaultDock.width > 0).toBe(true)
        val cachedScreen = tracker.resolveCurrentOrCachedScreenRect(cfg)
        expect(cachedScreen.width > 0).toBe(true)
        val win = Window("Track", Size(800, 600)).apply {
            setContent(Container())
            show(factory)
        }
        val target = Container()
        tracker.configure(win, target)
        tracker.reset()
        win.close()

        // ComponentReparentSlot movedComponent + restore when placeholder removed
        val parentBox = VStack()
        val child = Container()
        val host = Container()
        parentBox.addChild(child)
        val slot = ComponentReparentSlot()
        expect(slot.moveInto(child, host)).toBe(true)
        expect(slot.movedComponent === child).toBe(true)
        // Remove placeholder manually to force fallback to originalIndex branch
        parentBox.clearChildren()
        expect(slot.restore()).toBe(true)
        expect(child.parent === parentBox).toBe(true)

        // FragmentPipHelper failing backend, child delegate reset, pipTargetProvider, default bindWindow, and dispose-while-in-pip
        PipRegistry.registerBackendFactory { Wave8RejectingBackend() }
        val parentFrag = Fragment()
        val childFrag = Fragment()
        val pHelper = FragmentPipHelper(parentFrag)
        val cHelper = FragmentPipHelper(childFrag).apply {
            pipTargetProvider = { child }
            configProvider = { PipSessionConfig(aspectRatioNumerator = 0, aspectRatioDenominator = 0) }
        }
        pHelper.childDelegateResolver = { cHelper }
        expect(pHelper.resolveEffectivePrimaryAction()).toBeNull()
        expect(pHelper.resolveEffectiveAspectRatio()).toEqual(16 to 9)
        expect(pHelper.enterPip()).toBe(false)
        expect(pHelper.isEnteringPip).toBe(false)
        expect(cHelper.isEnteringPip).toBe(false)
        pHelper.bindWindow()
        pHelper.dispose()
        cHelper.dispose()
    }

    it("covers SwingFloatingPipBackend restore-from-minimized, drag move, FULLSCREEN state, and failed auto-enter on minimize") {
        val factory = Wave8PipTestFactory()
        GenericUI.initialize(factory)

        val backend = SwingFloatingPipBackend().apply {
            headlessImmediateTransitions = false
        }
        PipRegistry.registerBackendFactory { backend }

        val win = Window("Main", Size(1024, 768)).apply {
            windowBounds = Rect(50, 50, 1024, 768)
        }
        val frag = Fragment()
        val rootBox = VStack()
        val player = Container()
        rootBox.addChild(player)
        frag.addChild(rootBox)
        win.setContent(frag)
        win.show(factory)

        val helper = FragmentPipHelper(frag).apply {
            pipTarget = player
            shouldAutoEnterProvider = { true }
            configProvider = { PipSessionConfig(title = "Wave8 Swing", autoEnterOnMinimize = true) }
        }
        helper.bindWindow(win)

        // Fullscreen state branch
        win.setFullscreen(true)
        win.setWindowState(WindowState.FULLSCREEN)
        win.setWindowState(WindowState.NORMAL)
        win.setFullscreen(false)

        // Minimize -> auto-enters PiP
        win.minimize()
        expect(helper.isInPipMode).toBe(true)
        val pipWin = backend.activePipWindow
        expect(pipWin).toBeNotNull()
        expect(pipWin!!.isMinimizable).toBe(false)
        expect(pipWin.isMaximizable).toBe(false)

        // Drag move on overlay while window shown
        val overlay = backend.activeControlOverlay!!
        overlay.windowTitleBar.onDragMoveAction?.invoke()

        // Restore owner button while hostWindow is MINIMIZED -> calls win.restore()
        overlay.restoreButton.onClick?.invoke()
        Animator.flushAll()
        expect(helper.isInPipMode).toBe(false)
        expect(win.getWindowState()).toEqual(WindowState.NORMAL)

        // Failed auto-enter on minimize (no target)
        helper.pipTarget = null
        win.minimize()
        expect(helper.isInPipMode).toBe(false)
        win.restore()

        // Dispose while in PiP exits cleanly
        helper.pipTarget = player
        expect(helper.enterPip()).toBe(true)
        helper.dispose()
        Animator.flushAll()
        expect(helper.isInPipMode).toBe(false)

        if (!GraphicsEnvironment.isHeadless()) {
            UiTimerScheduler.advanceTimeBy(500)
        }
        win.close()
    }
}
