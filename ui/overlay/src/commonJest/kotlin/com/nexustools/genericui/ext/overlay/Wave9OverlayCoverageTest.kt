package com.nexustools.genericui.ext.overlay

import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.component.composite.Composite
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.LayerAlignment
import com.nexustools.genericui.component.layout.LayerConstraint
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.core.FramePresentTarget
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.core.UiTimerScheduler
import com.nexustools.genericui.core.ViewportSurfaceProvider
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.enums.window.TitleBarControlsPlacement
import com.nexustools.genericui.window.WindowPresentationMode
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
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.WindowConfiguration
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private open class W9OvStubNative(override val componentClassPrefix: String) : NativeImpl<Any> {
    override val nativeWidget: Any = Any()
    override var isDisposed: Boolean = false
    private var className = ""
    private var visible = true
    private var enabled = true
    private var tooltip: String? = null
    var beforePresentListener: ((Long, Double?) -> Unit)? = null
    var layoutSizeListener: ((Int, Int) -> Unit)? = null
    override fun dispose() { isDisposed = true }
    override fun setClass(className: String) { this.className = className }
    override fun getClass(): String = className
    override fun addClass(className: String) {
        val parts = this.className.split(" ").filter { it.isNotBlank() }.toMutableSet()
        parts.add(className)
        this.className = parts.joinToString(" ")
    }
    override fun removeClass(className: String) {
        this.className = this.className.split(" ").filter { it.isNotBlank() && it != className }.joinToString(" ")
    }
    override fun hasClass(className: String): Boolean = this.className.split(" ").any { it == className }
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
    override fun setOnBeforeTargetFramePresent(listener: ((Long, Double?) -> Unit)?) { beforePresentListener = listener }
    override fun setOnLayoutSizeChanged(listener: ((Int, Int) -> Unit)?) { layoutSizeListener = listener }
}

private class W9OvContainerNative(p: String) : W9OvStubNative(p), ContainerNativeImpl<Any> {
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}

private class W9OvStyledContainerNative(p: String) : W9OvStubNative(p), StyledContainerNativeImpl<Any> {
    private var visuals = StyledVisualSpec()
    override fun setStyledVisuals(visuals: StyledVisualSpec) { this.visuals = visuals }
    override fun getStyledVisuals(): StyledVisualSpec = visuals
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}

private class W9OvStyledCompNative(p: String) : W9OvStubNative(p), StyledComponentNativeImpl<Any> {
    private var v = StyledVisualSpec(); private var h: StyledVisualSpec? = null; private var f: StyledVisualSpec? = null
    private var a: StyledVisualSpec? = null; private var d: StyledVisualSpec? = null
    override fun setStyledVisuals(visuals: StyledVisualSpec) { v = visuals }
    override fun getStyledVisuals(): StyledVisualSpec = v
    override fun setHoverVisuals(visuals: StyledVisualSpec?) { h = visuals }
    override fun getHoverVisuals(): StyledVisualSpec? = h
    override fun setFocusVisuals(visuals: StyledVisualSpec?) { f = visuals }
    override fun getFocusVisuals(): StyledVisualSpec? = f
    override fun setActiveVisuals(visuals: StyledVisualSpec?) { a = visuals }
    override fun getActiveVisuals(): StyledVisualSpec? = a
    override fun setDisabledVisuals(visuals: StyledVisualSpec?) { d = visuals }
    override fun getDisabledVisuals(): StyledVisualSpec? = d
}

private class W9OvTextNative(p: String) : W9OvStubNative(p), TextNativeImpl<Any> {
    private var t = ""; private var ml: Int? = null
    override fun setText(text: String) { t = text }
    override fun getText(): String = t
    override fun setMaxLines(maxLines: Int?) { ml = maxLines }
    override fun getMaxLines(): Int? = ml
}

private class W9OvButtonNative(p: String) : W9OvStubNative(p), ButtonNativeImpl<Any> {
    private var t = ""; private var ic: String? = null
    override fun setText(text: String) { t = text }
    override fun getText(): String = t
    override fun setIcon(icon: String?) { ic = icon }
    override fun getIcon(): String? = ic
}

private class W9OvStyledButtonNative(p: String) : W9OvStubNative(p), StyledButtonNativeImpl<Any> {
    private var t = ""; private var ic: String? = null
    private var b = StyledVisualSpec(); private var h: StyledVisualSpec? = null; private var f: StyledVisualSpec? = null
    private var a: StyledVisualSpec? = null; private var d: StyledVisualSpec? = null
    override fun setText(text: String) { t = text }
    override fun getText(): String = t
    override fun setIcon(icon: String?) { ic = icon }
    override fun getIcon(): String? = ic
    override fun setBaseVisuals(visuals: StyledVisualSpec) { b = visuals }
    override fun getBaseVisuals(): StyledVisualSpec = b
    override fun setHoverVisuals(visuals: StyledVisualSpec?) { h = visuals }
    override fun getHoverVisuals(): StyledVisualSpec? = h
    override fun setFocusVisuals(visuals: StyledVisualSpec?) { f = visuals }
    override fun getFocusVisuals(): StyledVisualSpec? = f
    override fun setActiveVisuals(visuals: StyledVisualSpec?) { a = visuals }
    override fun getActiveVisuals(): StyledVisualSpec? = a
    override fun setDisabledVisuals(visuals: StyledVisualSpec?) { d = visuals }
    override fun getDisabledVisuals(): StyledVisualSpec? = d
}

private class W9OvWindowNative : W9OvStubNative("window"), WindowNativeImpl<Any> {
    override val supportsCustomTitleBar: Boolean = true
    override val supportsEmbeddedMenuBarInTitleBar: Boolean = true
    override val supportsMultiWindow: Boolean = true
    var startMoveCalls = 0
    private var title = "W9Win"
    private var size = Size(900, 600)
    private var state = WindowState.NORMAL
    private var fs = false
    private var undec = false
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
    override fun setTitle(title: String) { this.title = title }
    override fun getTitle(): String = title
    override fun setWindowSize(size: Size) { this.size = size }
    override fun getWindowSize(): Size = size
    override fun setWindowState(state: WindowState) { this.state = state; fs = state == WindowState.FULLSCREEN }
    override fun getWindowState(): WindowState = state
    override fun setFullscreen(fullscreen: Boolean, cutoutMode: DisplayCutoutMode) { fs = fullscreen; state = if (fullscreen) WindowState.FULLSCREEN else WindowState.NORMAL }
    override fun isFullscreen(): Boolean = fs
    override fun applyTitleBarInstructions(titleBar: TitleBar?) {}
    override fun setMenuBarNative(menuBarImpl: MenuBarNativeImpl<*>?) {}
    override fun setNavBarNative(navBarImpl: NativeImpl<*>?) {}
    override fun setBottomNavigationBarNative(bottomNavImpl: NativeImpl<*>?) {}
    override fun isUndecorated(): Boolean = undec
    override fun setUndecorated(undecorated: Boolean) { undec = undecorated }
    override fun startSystemMove() { startMoveCalls++ }
    override fun showWindow() {}
    override fun closeWindow() {}
    override fun setOnWindowResize(listener: ((WindowConfiguration) -> Unit)?) {}
    override fun setOnWindowStateChanged(listener: ((WindowState) -> Unit)?) {}
    override fun setOnWindowFocusChanged(listener: ((Boolean) -> Unit)?) {}
    override fun setOnWindowCloseRequested(listener: (() -> Boolean)?) {}
}

private class W9OvFactory(override val backendTarget: BackendTarget = BackendTarget.Swing) : NativeFactory {
    private fun unsup(): Nothing = throw UnsupportedOperationException()
    override fun createApplication(): ApplicationNativeImpl<*> = unsup()
    override fun createWindow(): WindowNativeImpl<*> = W9OvWindowNative()
    override fun createMenuBar(): MenuBarNativeImpl<*> = unsup()
    override fun createMenu(): MenuNativeImpl<*> = unsup()
    override fun createMenuItem(checkable: Boolean, radio: Boolean): MenuItemNativeImpl<*> = unsup()
    override fun createContextMenu(): ContextMenuNativeImpl<*> = unsup()
    override fun createDockWorkspace(): DockWorkspaceNativeImpl<*> = unsup()
    override fun createDockArea(): DockAreaNativeImpl<*> = unsup()
    override fun createDockGroup(): DockGroupNativeImpl<*> = unsup()
    override fun createDockPanel(): DockPanelNativeImpl<*> = unsup()
    override fun createDockWindow(): DockWindowNativeImpl<*> = unsup()
    override fun createToolPalette(): ToolPaletteNativeImpl<*> = unsup()
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = W9OvContainerNative(classPrefix)
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> = W9OvStyledContainerNative(classPrefix)
    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> = W9OvStyledCompNative(classPrefix)
    override fun createBookContainer(): BookContainerNativeImpl<*> = unsup()
    override fun createScrollView(): ScrollViewNativeImpl<*> = unsup()
    override fun createDivider(): DividerNativeImpl<*> = unsup()
    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> = W9OvTextNative(classPrefix)
    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = unsup()
    override fun createImage(): ImageNativeImpl<*> = object : W9OvStubNative("img"), ImageNativeImpl<Any> {
        private var u: String? = null
        private var fit: ObjectFit = ObjectFit.CONTAIN
        override fun setSourceUrl(url: String?) { u = url }
        override fun getSourceUrl(): String? = u
        override fun setFallbackText(fallback: String?) {}
        override fun setObjectFit(fit: ObjectFit) { this.fit = fit }
        override fun getObjectFit(): ObjectFit = fit
    }
    override fun createTable(): TableNativeImpl<*> = unsup()
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> = W9OvButtonNative(classPrefix)
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> = W9OvStyledButtonNative(classPrefix)
    override fun createDropdown(): DropdownNativeImpl<*> = unsup()
    override fun createTextInput(multiline: Boolean): TextInputNativeImpl<*> = unsup()
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String): StyledTextInputNativeImpl<*> = unsup()
    override fun createSelect(): SelectNativeImpl<*> = unsup()
    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean): CheckboxNativeImpl<*> = unsup()
    override fun createRangeSlider(): RangeSliderNativeImpl<*> = unsup()
    override fun createTab(closable: Boolean): TabNativeImpl<*> = unsup()
    override fun createTabContainer(): TabContainerNativeImpl<*> = unsup()
    override fun createNavbar(): NavbarNativeImpl<*> = unsup()
    override fun createBottomNavigationBar(): BottomNavigationBarNativeImpl<*> = unsup()
    override fun createProgressBar(): ProgressBarNativeImpl<*> = unsup()
    override fun createSpinner(): SpinnerNativeImpl<*> = object : W9OvStubNative("spinner"), SpinnerNativeImpl<Any> {
        override fun setGrowStyle(grow: Boolean) {}
        override fun setLabel(label: String?) {}
    }
    override fun createPopover(): PopoverNativeImpl<*> = unsup()
    override fun createDialogWindow(): DialogWindowNativeImpl<*> = unsup()
    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = unsup()
    override fun createStandardDialogs(): StandardDialogsNativeImpl = unsup()
    override fun createLazyList(): LazyListNativeImpl<*> = unsup()
    override fun createLazyGrid(): LazyGridNativeImpl<*> = unsup()
    override fun createTreeView(): TreeViewNativeImpl<*> = unsup()
    override fun createPermissionManager(): PermissionManagerNativeImpl = unsup()
    override fun createSystemTray(): SystemTrayNativeImpl = unsup()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = unsup()
}

private class W9ViewportTarget : Container("w9-vp"), FramePresentTarget, ViewportSurfaceProvider {
    private val frameCbs = mutableListOf<(Long, Double) -> Unit>()
    private val vpCbs = mutableListOf<(Int, Int) -> Unit>()
    override var presentedFrameCount: Long = 0L
    override var viewportWidth: Int = 640
    override var viewportHeight: Int = 360
    override var viewportExcludesScrollbars: Boolean = true
    override fun addBeforeFramePresentListener(listener: (Long, Double) -> Unit) { frameCbs.add(listener) }
    override fun removeBeforeFramePresentListener(listener: (Long, Double) -> Unit) { frameCbs.remove(listener) }
    override fun addViewportSizeListener(listener: (Int, Int) -> Unit): Disposable {
        vpCbs.add(listener)
        return object : Disposable {
            override var isDisposed: Boolean = false
            override fun dispose() { isDisposed = true; vpCbs.remove(listener) }
        }
    }
    fun fireFrame(idx: Long, ts: Double) { presentedFrameCount = idx; frameCbs.toList().forEach { it(idx, ts) } }
    fun fireVp(w: Int, h: Int) { viewportWidth = w; viewportHeight = h; vpCbs.toList().forEach { it(w, h) } }
}

private class W9CustomOverlay : AbstractOverlay("w9.custom", AutoHideSpec(delayMs = 500, hideCursorWhenOverlayHidden = true)),
    OverlayFullscreenTarget, OverlayTopBarInsetTarget, ResponsiveOverlayLayoutTarget {
    var lastFs: Boolean? = null
    var lastInset: Int = -1
    var lastMode: HybridOverlayLayoutMode? = null
    override fun onOverlayFullscreenChanged(isFullscreen: Boolean) { lastFs = isFullscreen }
    override fun onWindowTitleBarInsetChanged(heightPx: Int) { lastInset = heightPx }
    override fun applyResponsiveLayoutMode(mode: HybridOverlayLayoutMode) { lastMode = mode }
}

private class W9CompositeControl : Composite("w9-comp") {
    val child = Container("w9-comp-child")
    init { addCompositeChild(child) }
}

@JestSuite
val wave9OverlayCoverageSuite: JestSuiteNode = jestSuite("Wave9OverlayCoverageTest") {
    var savedFactory: NativeFactory? = null

    beforeEach {
        savedFactory = GenericUI.activeFactory
        Animator.cancelAllAnimations()
        UiTimerScheduler.clearAllTimers()
    }

    afterEach {
        Animator.cancelAllAnimations()
        UiTimerScheduler.clearAllTimers()
        if (savedFactory != null) {
            GenericUI.initialize(savedFactory!!, "W9OverlayRestore")
        } else {
            GenericUI.resetForTests()
        }
    }

    it("covers OverlayHostBox titlebar, fullscreenTarget, presentation mode, ViewportSurfaceProvider, cursor classes, and disposal", timeoutMs = 10_000L) {
        val factory = W9OvFactory()
        GenericUI.initialize(factory, "W9OverlayHost")

        val vp1 = W9ViewportTarget()
        val vp2 = W9ViewportTarget()
        val host = OverlayHostBox(content = vp1)
        val hostWin = Window("W9HostWin")
        hostWin.setContent(host)
        hostWin.show(factory)

        // Accessing windowTitleBar without user overlay creates DefaultWindowTitleBarOverlay
        host.windowTitleBarEnabled = true
        host.windowDragEnabled = true
        var dragMoves = 0
        host.onWindowDragMove = { dragMoves++ }
        expect(host.windowTitleBar.config.enabled).toBe(true)
        expect(host.windowDragEnabled).toBe(true)

        // Attach overlay, swap to second overlay, then detach (remounts DefaultWindowTitleBarOverlay)
        val ov1 = W9CustomOverlay()
        val ov2 = W9CustomOverlay()
        var frameSeen: Pair<Long, Double>? = null
        ov1.onBeforeTargetFramePresentCallback = { idx, ts -> frameSeen = idx to ts }
        host.attachOverlay(ov1)
        host.themeColorHex = "#3366FF"
        expect(ov1.themeColorHex).toEqual("#3366FF")

        vp1.fireFrame(3L, 48.0)
        expect(frameSeen).toEqual(3L to 48.0)
        vp1.fireVp(1024, 576)
        expect(ov1.targetWidthPx).toEqual(1024)

        // Explicit fullscreenTarget propagation
        val fsTarget = Container("fs-target")
        host.fullscreenTarget = fsTarget
        fsTarget.setFullscreen(true)
        expect(ov1.state.isFullscreen).toBe(true)
        expect(ov1.lastFs).toBe(true)

        // Presentation mode COMPACT_FLOATING hides and NORMAL restores forcedVisibility
        host.forcedVisibility = true
        host.setAttribute("data-presentation-mode", WindowPresentationMode.COMPACT_FLOATING.name)
        expect(host.forcedVisibility).toEqual(false)
        host.setAttribute("data-presentation-mode", WindowPresentationMode.NORMAL.name)
        expect(host.forcedVisibility).toEqual(true)

        // AutoHide cursor class sync
        host.forcedVisibility = null
        ov1.autoHideController.hideOverlay(instant = true)
        expect(host.hasClass("gui-overlay-cursor-hidden")).toBe(true)
        ov1.autoHideController.showOverlay(scheduleHide = false)
        expect(host.hasClass("gui-overlay-cursor-hidden")).toBe(false)

        // Host pointer wake when overlay hidden
        ov1.autoHideController.hideOverlay(instant = true)
        host.onPointerMove?.invoke(PointerEvent(x = 10f, y = 10f))
        expect(ov1.autoHideController.isOverlayVisible).toBe(true)

        // Swap content & overlay & detach
        host.setContent(vp2)
        host.setContent(null)
        host.attachOverlay(ov2)
        host.detachOverlay()
        host.onResize(800, 450)
        host.syncWindowTitleBar()

        // Host layoutSize listener
        (host.nativeImpl as W9OvStubNative).layoutSizeListener?.invoke(960, 540)

        host.dispose()
        expect(host.isDisposed).toBe(true)
    }

    it("covers AbstractOverlay elements, persistent elements, observers, window resolution, and drag movement", timeoutMs = 10_000L) {
        val factory = W9OvFactory()
        GenericUI.initialize(factory, "W9AbstractOverlay")

        val ov = W9CustomOverlay()
        val host = OverlayHostBox(content = Container("stage"), initialOverlay = ov)
        var resizeCount = 0
        var stateCount = 0
        val resDisp = ov.addTargetResizeListener { _, _ -> resizeCount++ }
        val stateDisp = ov.addStateObserver { _, _ -> stateCount++ }
        val fsTarget = object : OverlayFullscreenTarget {
            var fsVal: Boolean? = null
            override fun onOverlayFullscreenChanged(isFullscreen: Boolean) { fsVal = isFullscreen }
        }
        val insetTarget = object : OverlayTopBarInsetTarget {
            var insetVal = -1
            override fun onWindowTitleBarInsetChanged(heightPx: Int) { insetVal = heightPx }
        }
        val fsDisp = ov.registerFullscreenTarget(fsTarget)
        val inDisp = ov.registerTopBarInsetTarget(insetTarget)

        val comp = Container("el-comp").apply { id = "el-1" }
        val el1 = ov.addElement(comp, LayerConstraint.fill())
        // Re-adding same component updates constraint
        val el1Again = ov.addElement(comp, LayerConstraint.float(alignment = LayerAlignment.CENTER))
        expect(el1Again === el1).toBe(true)
        expect(ov.getElement("el-1") === el1).toBe(true)
        expect(ov.getElement("missing")).toBeNull()

        val createdFromFactory = ov.addElement(OverlayElementFactory { ctx ->
            OverlayElement(Container("from-factory"), elementId = "from-fac")
        })
        expect(ov.getElement("from-fac") === createdFromFactory).toBe(true)
        expect(ov.removeElement("from-fac")).toBe(true)
        expect(ov.removeElement("from-fac")).toBe(false)

        val pComp = Container("p-comp")
        val p1 = OverlayElement(pComp, elementId = "p-same")
        val p2 = OverlayElement(Container("p-comp2"), elementId = "p-same")
        ov.addPersistentElement(p1)
        ov.addPersistentElement(p2)
        expect(ov.persistentElements.size).toEqual(1)
        expect(ov.getEffectiveLayerConstraint(p2.component)).toBeNotNull()
        ov.removePersistentElement(p2)

        ov.windowTitleBarEnabled = true
        ov.notifyTargetResize(1280, 720)
        ov.notifyTargetRenderFrame(500L, 1280, 720)
        ov.onResize(1280, 720)
        ov.onConfigurationChanged(WindowConfiguration(1280, 720))
        expect(resizeCount >= 1).toBe(true)

        // Window resolution via attached Window
        val win = Window("W9Title")
        win.setContent(host)
        win.show(factory)
        ov.windowDragEnabled = true
        expect(ov.resolveAttachedWindow() === win).toBe(true)
        expect(ov.canDragHostingWindow()).toBe(true)
        var customDrag = 0
        ov.onWindowDragMove = { customDrag++ }
        ov.triggerWindowDragMove()
        expect(customDrag).toEqual(1)

        ov.clearElements()
        expect(ov.windowTitleBarEnabled).toBe(true)

        resDisp.dispose(); resDisp.dispose()
        stateDisp.dispose(); stateDisp.dispose()
        fsDisp.dispose(); fsDisp.dispose()
        inDisp.dispose(); inDisp.dispose()
        host.dispose()
    }

    it("covers OverlayInputRouter touch edge chains, stage drag slop, Composite isolation, key shortcuts, and YoutubePlayerOverlay + MediaOverlayShortcuts + HybridController", timeoutMs = 10_000L) {
        val factory = W9OvFactory()
        GenericUI.initialize(factory, "W9Youtube")

        // 1. OverlayInputRouter desktop drag vs click + Composite isolation
        val autoHide = AutoHideController(AutoHideSpec(delayMs = 1000))
        val router = OverlayInputRouter(autoHideController = autoHide, clickDebounceMs = 50, isTouchPrimaryMode = false)
        var drags = 0
        var clicks = 0
        var dclicks = 0
        router.windowDragEnabledProvider = { true }
        router.onWindowDragMove = { drags++ }
        router.onSurfaceClick = { clicks++ }
        router.onSurfaceDoubleClick = { dclicks++ }

        router.handlePointerDown(PointerEvent(x = 10f, y = 10f, screenX = 100f, screenY = 100f, button = 0))
        router.handlePointerMove(PointerEvent(x = 11f, y = 11f, screenX = 101f, screenY = 101f))
        expect(drags).toEqual(0)
        router.handlePointerMove(PointerEvent(x = 30f, y = 30f, screenX = 130f, screenY = 130f))
        expect(drags).toEqual(1)
        router.handlePointerUp(PointerEvent(x = 30f, y = 30f))
        // Click immediately after drag is suppressed
        router.handlePointerClick(OverlayState(), OverlayActions())
        UiTimerScheduler.advanceTimeBy(60)
        expect(clicks).toEqual(0)

        // Composite isolation
        val comp = W9CompositeControl()
        router.isolateInteractiveComponent(comp)
        comp.child.onPointerDown?.invoke(PointerEvent(x = 5f, y = 5f))
        comp.child.onPointerMove?.invoke(PointerEvent(x = 6f, y = 6f))
        comp.child.onPointerUp?.invoke(PointerEvent(x = 6f, y = 6f))
        comp.child.onClick?.invoke()
        comp.child.onDoubleClick?.invoke()
        router.handlePointerDoubleClick(OverlayState(), OverlayActions())
        expect(dclicks).toEqual(0)
        UiTimerScheduler.advanceTimeBy(10)

        // Touch edge multi-tap sequence + chain end + center tap
        val touchEdges = mutableListOf<Pair<HorizontalEdge, Int>>()
        val endedEdges = mutableListOf<Pair<HorizontalEdge, Int>>()
        router.isTouchPrimaryMode = true
        router.edgeDoubleTapEnabled = true
        router.onEdgeDoubleTap = { edge, count -> touchEdges.add(edge to count) }
        router.onEdgeTapChainEnded = { edge, count -> endedEdges.add(edge to count) }

        val st = { OverlayState() }
        val ac = { OverlayActions() }
        router.handleStageTap(10f, 100f, st, ac)
        UiTimerScheduler.advanceTimeBy(1)
        router.handleStageTap(12f, 100f, st, ac) // starts LEFT chain count=1
        UiTimerScheduler.advanceTimeBy(1)
        router.handleStageTap(14f, 100f, st, ac) // continues LEFT chain count=2
        UiTimerScheduler.advanceTimeBy(800)
        expect(touchEdges).toEqual(listOf(HorizontalEdge.LEFT to 1, HorizontalEdge.LEFT to 2))
        expect(endedEdges).toEqual(listOf(HorizontalEdge.LEFT to 2))

        // Center tap toggles visibility
        router.handleStageTap(50f, 100f, st, ac)
        router.dispose()

        // 2. MediaOverlayShortcuts + MediaOverlayState + YoutubePlayerOverlay
        val yt = YoutubePlayerOverlay(
            config = YoutubeOverlayConfig(
                showPrevious = true,
                showStop = true,
                showRewind = true,
                showFastForward = true,
                doubleTapSeekDeltaSeconds = 10.0
            )
        )
        var seekTarget = -1.0
        var volChanged = -1
        var muteToggled = 0
        var fsToggled = 0
        var primaryClicked = 0
        var mediaActions = MediaOverlayActions(
            onPlay = {},
            onPause = {},
            onSeekToSec = { seekTarget = it },
            onVolumeChange = { volChanged = it },
            onMuteToggle = { muteToggled++ }
        )
        val baseState = MediaOverlayState.applyTo(
            OverlayState(title = "Video", isLoading = true, statusText = "Loading"),
            MediaOverlayState(
                isPlaying = false,
                positionSec = 30.0,
                durationSec = 120.0,
                bufferedRanges = listOf(OverlayBufferedRange(0.0, 60.0)),
                volumePercent = 50
            )
        )
        val baseActions = MediaOverlayActions.applyTo(
            OverlayActions(onPrimaryAction = { primaryClicked++ }, onToggleFullscreen = { fsToggled++ }),
            mediaActions
        )
        val ms = MediaOverlayState.from(baseState)
        expect(ms.progressFraction).toEqual(0.25)
        expect(ms.bufferedEndSec).toEqual(60.0)
        expect(ms.bufferedFraction).toEqual(0.5)
        expect(ms.formattedPosition.isNotBlank()).toBe(true)
        expect(ms.formattedDuration.isNotBlank()).toBe(true)

        // Shortcuts with text input focused ignored, unfocused executed
        expect(yt.inputRouter.handleKeyDown(KeyEvent(key = " ", code = "Space"), baseState, baseActions, isTextInputFocused = true)).toBe(false)
        expect(yt.inputRouter.handleKeyDown(KeyEvent(key = " ", code = "Space"), baseState, baseActions, isTextInputFocused = false)).toBe(true)
        expect(yt.inputRouter.handleKeyDown(KeyEvent(key = "ArrowRight"), baseState, baseActions, isTextInputFocused = false)).toBe(true)
        expect(seekTarget).toEqual(40.0)
        expect(yt.inputRouter.handleKeyDown(KeyEvent(key = "ArrowLeft"), baseState, baseActions, isTextInputFocused = false)).toBe(true)
        expect(seekTarget).toEqual(20.0)
        expect(yt.inputRouter.handleKeyDown(KeyEvent(key = "ArrowUp"), baseState, baseActions, isTextInputFocused = false)).toBe(true)
        expect(volChanged).toEqual(55)
        expect(yt.inputRouter.handleKeyDown(KeyEvent(key = "ArrowDown"), baseState, baseActions, isTextInputFocused = false)).toBe(true)
        expect(volChanged).toEqual(45)
        expect(yt.inputRouter.handleKeyDown(KeyEvent(key = "m"), baseState, baseActions, isTextInputFocused = false)).toBe(true)
        expect(muteToggled).toEqual(1)
        expect(yt.inputRouter.handleKeyDown(KeyEvent(key = "f"), baseState, baseActions, isTextInputFocused = false)).toBe(true)
        expect(fsToggled).toEqual(1)

        // YoutubePlayerOverlay setters, timeline placement, hover, popovers, badges, and HybridOverlayDifferenceController
        yt.updateState(baseState)
        yt.updateActions(baseActions)
        yt.notifyTargetResize(800, 450)
        yt.setTimelinePlacement(YoutubeTimelinePlacement.BELOW_CONTROLS)
        yt.setTimelinePlacement(YoutubeTimelinePlacement.ABOVE_CONTROLS)
        yt.showScrubPreview(0.4, "0:48")
        yt.hideScrubPreview()
        yt.setFormattedTime("0:30 / 2:00")
        yt.setMediaPlaybackState(true)
        yt.setFullscreenState(true)
        yt.setLoadingState(false, null)
        yt.setMediaDisplay("T2", "Sub2", "HD")
        yt.setSubtitleCueText("Hello Cue")
        yt.addTopBadge(Container("b1"))
        yt.addTopRightAction(Container("tr1"))
        yt.addRightPillButton(Container("rp1"))

        val pop1 = Container("pop1")
        val pop2 = Container("pop2")
        yt.registerPopoverLayer("p1", pop1, initiallyOpen = true)
        yt.registerPopoverLayer("p2", pop2, initiallyOpen = false)
        expect(yt.isPopoverOpen("p1")).toBe(true)
        expect(yt.togglePopover("p2", closeOthers = true)).toBe(true)
        expect(yt.isPopoverOpen("p1")).toBe(false)
        expect(yt.isPopoverOpen("p2")).toBe(true)
        yt.closeAllPopovers()
        expect(yt.isPopoverOpen("p2")).toBe(false)
        expect(yt.unregisterPopoverLayer("p1")).toBe(true)

        val diffCtrl = HybridOverlayDifferenceController(target = yt)
        expect(diffCtrl.updateForViewport(360, 640, backendTarget = BackendTarget.Android)).toEqual(HybridOverlayLayoutMode.SMALL_MOBILE_PORTRAIT)
        expect(diffCtrl.isCompactMode).toBe(true)
        expect(diffCtrl.updateForWindow(WindowConfiguration(1280, 720), backendTarget = BackendTarget.Swing))
            .toEqual(HybridOverlayLayoutMode.MEDIUM_LARGE)
        diffCtrl.setMode(HybridOverlayLayoutMode.SMALL_MOBILE_PORTRAIT)
        diffCtrl.detach()

        yt.notifyPointerLeftStage()
        yt.dispose()
    }
}
