package com.nexustools.genericui.ext.pip

import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.FramePresentTarget
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.core.UiTimerScheduler
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerDragManager
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.pip.res.GeneratedResourceRegistry
import com.nexustools.genericui.ext.pip.res.R
import com.nexustools.genericui.ext.pip.res.RC
import com.nexustools.genericui.ext.pip.res.Resource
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
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.window.IWindow
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.WindowConfiguration
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private open class W14PipStubImpl(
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

private open class W14PipContainerImpl(prefix: String) : W14PipStubImpl(prefix), ContainerNativeImpl<Any> {
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}

private class W14PipStyledContainerImpl(prefix: String) : W14PipContainerImpl(prefix), StyledContainerNativeImpl<Any> {
    private var visuals = StyledVisualSpec()
    override fun setStyledVisuals(visuals: StyledVisualSpec) { this.visuals = visuals }
    override fun getStyledVisuals(): StyledVisualSpec = visuals
}

private open class W14PipButtonImpl(prefix: String) : W14PipStubImpl(prefix), ButtonNativeImpl<Any> {
    private var t = ""
    private var i: String? = null
    override fun setText(text: String) { t = text }
    override fun getText(): String = t
    override fun setIcon(icon: String?) { i = icon }
    override fun getIcon(): String? = i
}

private class W14PipStyledButtonImpl(prefix: String) : W14PipButtonImpl(prefix), StyledButtonNativeImpl<Any> {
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

private class W14PipStyledCompImpl(prefix: String) : W14PipStubImpl(prefix), StyledComponentNativeImpl<Any> {
    private var visuals = StyledVisualSpec()
    override fun setStyledVisuals(visuals: StyledVisualSpec) { this.visuals = visuals }
    override fun getStyledVisuals(): StyledVisualSpec = visuals
    override fun setHoverVisuals(visuals: StyledVisualSpec?) {}
    override fun setFocusVisuals(visuals: StyledVisualSpec?) {}
    override fun setActiveVisuals(visuals: StyledVisualSpec?) {}
    override fun setDisabledVisuals(visuals: StyledVisualSpec?) {}
}

private class W14PipImageImpl : W14PipStubImpl("img"), ImageNativeImpl<Any> {
    private var src: String? = null
    private var fit: ObjectFit = ObjectFit.CONTAIN
    override fun setSourceUrl(url: String?) { src = url }
    override fun getSourceUrl(): String? = src
    override fun setFallbackText(fallback: String?) {}
    override fun setObjectFit(fit: ObjectFit) { this.fit = fit }
    override fun getObjectFit(): ObjectFit = fit
}

private class W14PipTextImpl(prefix: String) : W14PipStubImpl(prefix), TextNativeImpl<Any> {
    private var t = ""
    private var m: Int? = null
    override fun setText(text: String) { t = text }
    override fun getText(): String = t
    override fun setMaxLines(maxLines: Int?) { m = maxLines }
    override fun getMaxLines(): Int? = m
}

private class W14PipWindowImpl : W14PipContainerImpl("win"), WindowNativeImpl<Any> {
    override val supportsCustomTitleBar: Boolean = true
    override val supportsEmbeddedMenuBarInTitleBar: Boolean = true
    override val supportsMultiWindow: Boolean = true
    private var t = ""
    private var posX = 80
    private var posY = 80
    private var sz = Size(640, 480)
    private var st = WindowState.NORMAL
    private var fs = false
    var onStateChangedListener: ((WindowState) -> Unit)? = null
    override fun setTitle(title: String) { t = title }
    override fun getTitle(): String = t
    override fun setWindowSize(size: Size) { sz = size }
    override fun getWindowSize(): Size = sz
    override fun setWindowPosition(x: Int, y: Int) { posX = x; posY = y }
    override fun getWindowPosition(): Point = Point(posX.toFloat(), posY.toFloat())
    override fun hasExplicitWindowPosition(): Boolean = true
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
    override fun setOnWindowStateChanged(listener: ((WindowState) -> Unit)?) { onStateChangedListener = listener }
    override fun setOnWindowResize(listener: ((WindowConfiguration) -> Unit)?) {}
    override fun setOnWindowFocusChanged(listener: ((Boolean) -> Unit)?) {}
    override fun setOnWindowCloseRequested(listener: (() -> Boolean)?) {}
}

private class W14PipTestFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Swing
    private fun unused(): Nothing = throw UnsupportedOperationException("unused")
    override fun createApplication(): ApplicationNativeImpl<*> = unused()
    override fun createWindow(): WindowNativeImpl<*> = W14PipWindowImpl()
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
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = W14PipContainerImpl(classPrefix)
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> = W14PipStyledContainerImpl(classPrefix)
    override fun createBookContainer(): BookContainerNativeImpl<*> = unused()
    override fun createScrollView(): ScrollViewNativeImpl<*> = unused()
    override fun createDivider(): DividerNativeImpl<*> = unused()
    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> = W14PipTextImpl(classPrefix)
    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = unused()
    override fun createImage(): ImageNativeImpl<*> = W14PipImageImpl()
    override fun createTable(): TableNativeImpl<*> = unused()
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> = W14PipButtonImpl(classPrefix)
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> = W14PipStyledButtonImpl(classPrefix)
    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> = W14PipStyledCompImpl(classPrefix)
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

private class W14PipTargetComponent : AbstractComponent("w14tgt", "div"), PipTarget {
    override val pipContentKind: PipContentKind = PipContentKind.VIDEO
    override fun createNativeImpl(factory: NativeFactory): NativeImpl<*> = W14PipStubImpl(componentClassPrefix)
}

private class W14FrameComponent : AbstractComponent("w14frm", "canvas"), FramePresentTarget {
    override val presentedFrameCount: Long = 0L
    override fun addBeforeFramePresentListener(listener: (frameIndex: Long, timestampMs: Double) -> Unit) {}
    override fun removeBeforeFramePresentListener(listener: (frameIndex: Long, timestampMs: Double) -> Unit) {}
    override fun createNativeImpl(factory: NativeFactory): NativeImpl<*> = W14PipStubImpl(componentClassPrefix)
}

private class W14DefaultSessionSource(override val pipTarget: AbstractComponent?) : PipSessionSource {
    override val shouldAutoEnterPip: Boolean = true
    override val pipAspectRatio: Pair<Int, Int> = 16 to 9
    override val pipTitle: String = "DefaultSource"
}

@JestSuite
val wave14PipCoverageSuite: JestSuiteNode = jestSuite("Wave14PipCoverageTest") {
    var savedFactory: NativeFactory? = null

    beforeEach {
        savedFactory = GenericUI.activeFactory
        PointerDragManager.cancelActiveDrag()
        PipRegistry.resetForTest()
        FragmentPipRegistry.clearForTest()
        UiTimerScheduler.clearAllTimers()
        Animator.cancelAllAnimations()
    }

    afterEach {
        PointerDragManager.cancelActiveDrag()
        Animator.cancelAllAnimations()
        UiTimerScheduler.clearAllTimers()
        PipRegistry.resetForTest()
        FragmentPipRegistry.clearForTest()
        val f = savedFactory
        if (f != null) {
            GenericUI.initialize(f)
        } else {
            GenericUI.activeFactory = null
        }
    }

    it("covers PipRegistry/FragmentPipRegistry/PipCapabilities/PipSessionSource/PipAction/PipBackend/PipComponentClassifier/ComponentReparentSlot/Animator/Overlay/TitleBar", timeoutMs = 15_000L) {
        val factory = W14PipTestFactory()
        GenericUI.initialize(factory)

        // Default PipCapabilities, PipSessionConfig, PipAction, PipSessionSource, PipBackend
        val caps = PipCapabilities()
        expect(caps.supportsInPlaceWindowPip).toBe(false)
        expect(caps.supportsAutoEnterOnBackground).toBe(false)
        expect(caps.supportsAutoEnterOnTabSwitch).toBe(false)

        val cfg = PipSessionConfig()
        expect(cfg.autoEnterOnBackground).toBe(true)
        expect(cfg.autoEnterOnTabSwitch).toBe(true)

        val act = PipAction(id = "play", label = "Play", icon = PipActionIcon.PLAY)
        expect(act.customResourceUri).toBeNull()
        act.onTrigger()

        val src = W14DefaultSessionSource(null)
        expect(src.pipActions.isEmpty()).toBe(true)
        src.onPipPrimaryAction()
        src.onPipCloseRequested()
        src.onPipDoubleClickRequested()

        val minimalBackend = object : PipBackend {
            override val capabilities: PipCapabilities = PipCapabilities.UNSUPPORTED
            override val isInPipMode: Boolean = false
            override fun supportsComponent(component: AbstractComponent): Boolean = false
            override fun attachHost(window: IWindow?, fragment: Fragment?, helper: FragmentPipHelper) {}
            override fun detachHost() {}
            override fun syncSessionState() {}
            override fun enterPip(): Boolean = false
            override fun exitPip(): Boolean = false
        }
        expect(minimalBackend.reparentsTargetOutOfHostWindow).toBe(false)

        // PipRegistry default bootstrap on JVM registers Swing backend
        expect(PipRegistry.hasRegisteredFactory()).toBe(false)
        expect(PipRegistry.capabilities().isSupported).toBe(true)
        expect(PipRegistry.hasRegisteredFactory()).toBe(true)
        expect(PipRegistry.createBackend()).toBeNotNull()
        expect(PipRegistry.supportsComponent(Container())).toBe(true)

        // PipTarget & PipComponentClassifier branches
        val pipTarget = W14PipTargetComponent()
        expect(pipTarget.isPipEligible).toBe(true)
        expect(PipComponentClassifier.classify(pipTarget)).toEqual(PipContentKind.VIDEO)

        val frameComp = W14FrameComponent()
        expect(PipComponentClassifier.classify(frameComp)).toEqual(PipContentKind.CANVAS)
        expect(PipComponentClassifier.isSupportedForCapabilities(frameComp, PipCapabilities.UNSUPPORTED)).toBe(false)

        val customClassifier: (AbstractComponent) -> PipContentKind? = { comp ->
            if (comp.id == "custom-pip") PipContentKind.GENERIC else null
        }
        val disp = PipRegistry.registerTargetClassifier(customClassifier)
        val tagged = Container().apply { id = "custom-pip" }
        expect(PipComponentClassifier.classify(tagged)).toEqual(PipContentKind.GENERIC)
        disp.dispose()
        disp.dispose() // idempotent double dispose

        // ComponentReparentSlot restore when empty + placeholder with explicit style width/height
        val emptySlot = ComponentReparentSlot()
        expect(emptySlot.restore()).toBe(false)
        val sizedTarget = Container().apply {
            style.width = CssLength.px(320)
            style.height = CssLength.px(180)
        }
        val origParent = VStack().apply { addChild(sizedTarget) }
        val pipHost = Container()
        expect(emptySlot.moveInto(sizedTarget, pipHost)).toBe(true)
        expect(emptySlot.restore()).toBe(true)
        origParent.dispose()

        // PipWindowTransitionAnimator isAnimating, disposed guards
        val anim = PipWindowTransitionAnimator()
        expect(anim.isAnimating).toBe(false)
        anim.animateBounds(Rect(0, 0, 10, 10), Rect(20, 20, 40, 40), durationMs = 200, onStep = {})
        expect(anim.isAnimating).toBe(true)
        Animator.flushAll()
        anim.dispose()
        anim.dispose()
        anim.animateBounds(Rect(0, 0, 10, 10), Rect(20, 20, 40, 40), onStep = {})

        // FragmentPipRegistry null lookups & explicit helper unregisters
        expect(FragmentPipRegistry.findForFragment(null)).toBeNull()
        expect(FragmentPipRegistry.findForWindow(null)).toBeNull()

        // PipWindowTitleBar interactions (title setter, closeButton, pointerDown/Click/DoubleClick/Enter/Leave)
        val tbWin = Window("TBWin", Size(300, 200))
        val titleBar = PipWindowTitleBar(title = "Initial", attachedWindow = tbWin)
        var closeTriggered = 0
        var visChanges = 0
        titleBar.onCloseAction = { closeTriggered++ }
        titleBar.onVisibilityOrHeightChanged = { _, _ -> visChanges++ }
        titleBar.title = "Initial" // early return
        titleBar.title = "Updated"
        expect(titleBar.controlsContainer.children.isNotEmpty()).toBe(true)
        expect(titleBar.leadingSlot.parent === titleBar).toBe(true)
        expect(titleBar.centerSlot.parent === titleBar).toBe(true)
        expect(titleBar.trailingSlot.parent === titleBar).toBe(true)

        titleBar.closeButton.onPointerDown?.invoke(PointerEvent(x = 1f, y = 1f))
        titleBar.closeButton.onDoubleClick?.invoke()
        titleBar.closeButton.onClick?.invoke()
        expect(closeTriggered).toEqual(1)
        titleBar.onCloseAction = null
        titleBar.closeButton.onClick?.invoke()

        titleBar.onPointerDown?.invoke(PointerEvent(x = 5f, y = 5f, clickCount = 1))
        titleBar.onClick?.invoke()
        titleBar.onDoubleClick?.invoke()
        titleBar.onPointerEnter?.invoke(PointerEvent(x = 5f, y = 5f))
        titleBar.onPointerLeave?.invoke(PointerEvent(x = 5f, y = 5f))
        titleBar.dispose()
        tbWin.close()

        // PipControlOverlay interactions (showTemporarily, hideChromeImmediately, syncWindowChrome, dragSurface, disposed)
        var overlayPrimary = 0
        var overlayDbl = 0
        var overlayDrag = 0
        val overlay = PipControlOverlay(
            onRestoreRequested = {},
            onCloseRequested = {},
            onDragMoveRequested = { overlayDrag++ },
            actions = listOf(PipAction("p", "P", PipActionIcon.PLAY, isPrimary = true) {}),
            onPrimaryActionRequested = { overlayPrimary++ },
            onDoubleClickRequested = { overlayDbl++ }
        )
        overlay.syncWindowChrome(null)
        overlay.dragSurface.onPointerEnter?.invoke(PointerEvent(x = 2f, y = 2f))
        overlay.dragSurface.onPointerDown?.invoke(PointerEvent(x = 2f, y = 2f, screenX = 100f, screenY = 100f, button = 0, clickCount = 1))
        overlay.dragSurface.onPointerMove?.invoke(PointerEvent(x = 40f, y = 40f, screenX = 140f, screenY = 140f))
        overlay.dragSurface.onPointerUp?.invoke(PointerEvent(x = 40f, y = 40f))
        expect(overlayDrag).toEqual(1)
        overlay.dragSurface.onClick?.invoke() // clears suppressNextClickAfterDrag
        overlay.dragSurface.onClick?.invoke() // schedules primary action timer
        overlay.dragSurface.onDoubleClick?.invoke()
        expect(overlayDbl).toEqual(1)
        overlay.hideChromeImmediately()
        overlay.dispose()
        overlay.showTemporarily()
        overlay.hideChromeImmediately()
        overlay.syncWindowChrome(null)
    }

    it("covers SwingFloatingPipBackend guards, host window switching, syncSessionState, window state listener, and res/RC/Resource", timeoutMs = 15_000L) {
        val factory = W14PipTestFactory()
        GenericUI.initialize(factory)

        val backend = SwingFloatingPipBackend().apply {
            headlessImmediateTransitions = true
        }
        expect(backend.headlessImmediateTransitions).toBe(true)

        // Guards before attachHost
        backend.syncSessionState()
        expect(backend.enterPip()).toBe(false)

        PipRegistry.registerBackendFactory { backend }

        val win1 = Window("Host1", Size(800, 600))
        val win2 = Window("Host2", Size(800, 600)).apply {
            setContent(Container())
        }
        val frag = Fragment()
        val container = VStack()
        val target = W14PipTargetComponent()
        container.addChild(target)
        frag.addChild(container)
        win1.setContent(frag)
        win1.show(factory)
        win2.show(factory)

        var primaryCount = 0
        val helper = FragmentPipHelper(frag).apply {
            pipTarget = target
            actionsProvider = {
                listOf(PipAction("prim", "Primary", PipActionIcon.PLAY, isPrimary = true) { primaryCount++ })
            }
        }
        try {
            expect(helper.capabilities.isSupported).toBe(true)
            expect(helper.reparentsTargetOutOfHostWindow).toBe(false)
            expect(helper.isTargetSupported()).toBe(true)
            expect(helper.resolveEffectiveAspectRatio()).toEqual(16 to 9)
            helper.resolveEffectivePrimaryAction()?.invoke()
            expect(primaryCount).toEqual(1)

            // Bind to win1 then switch to win2 (covers hostWindow !== window branch & state change listener)
            helper.bindWindow(win1)
            expect(helper.reparentsTargetOutOfHostWindow).toBe(false)
            helper.bindWindow(win2)
            expect(helper.enterPip()).toBe(true)
            // Repeat enterPip while already inPipModeState == true
            expect(backend.enterPip()).toBe(true)

            // notifyStateChanged / syncSessionState while in PiP mode
            helper.configProvider = { PipSessionConfig(title = "Live Updated Title") }
            helper.notifyStateChanged()

            // Host window minimize/restore listener path
            val win2Impl = win2.nativeImpl as? W14PipWindowImpl
            win2Impl?.onStateChangedListener?.invoke(WindowState.MAXIMIZED)

            expect(helper.exitPip()).toBe(true)
            FragmentPipRegistry.unregister(frag, helper)
            FragmentPipRegistry.unregisterWindow(win2, helper)

            helper.dispose()
            helper.bindWindow(win1) // early return after dispose
        } finally {
            helper.dispose()
            win1.close()
            win2.close()
        }

        // PipExtension stylesheet registration
        PipExtension.ensureStyleSheetRegistered()

        // Generated R / RC / Resource / GeneratedResourceRegistry
        GeneratedResourceRegistry.ensureInitialized()
        expect(R === Resource).toBe(true)
        expect(RC.drawable === Resource.drawable).toBe(true)
        expect(RC.string === Resource.string).toBe(true)
        expect(RC.color === Resource.color).toBe(true)
        expect(RC.dimen === Resource.dimen).toBe(true)
        expect(RC.integer === Resource.integer).toBe(true)
        expect(RC.bool === Resource.bool).toBe(true)
        expect(RC.raw === Resource.raw).toBe(true)
        expect(RC.font === Resource.font).toBe(true)
        expect(RC.xml === Resource.xml).toBe(true)
        expect(RC.style === Resource.style).toBe(true)

        val strId = ResourceID(0x709F0D41, ResourceType.STRING, "w14_pip_str")
        val rawId = ResourceID(0x709F0D42, ResourceType.RAW, "w14_pip_raw")
        expect(Resource.getString(strId)).toEqual("w14_pip_str")
        expect(RC.getString(strId)).toEqual("w14_pip_str")
        expect(RC.getString(strId, "arg")).toEqual("w14_pip_str")
        expect(Resource.getColor(strId)).toEqual(RC.getColor(strId))
        expect(Resource.getDimenPx(strId)).toEqual(RC.getDimen(strId))
        expect(Resource.getInteger(strId)).toEqual(0)
        expect(Resource.getBool(strId)).toBe(false)
        expect(Resource.getUrl(rawId).isNotEmpty()).toBe(true)
        expect(rawId.getUrl() == Resource.getUrl(rawId)).toBe(true)
        expect(RC.getDrawable(rawId)).toBeNull()
        expect(Resource.getBytes(rawId)).toBeNull()
        expect(Resource.openReadable(rawId)).toBeNull()
        expect(Resource.openStream(rawId)).toBeNull()
        expect(Resource.getImageBuffer(rawId)).toBeNotNull()
    }
}
