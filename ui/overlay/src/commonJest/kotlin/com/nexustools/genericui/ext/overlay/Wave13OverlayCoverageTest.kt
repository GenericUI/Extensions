package com.nexustools.genericui.ext.overlay

import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.FragmentContainer
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.LayerAlignment
import com.nexustools.genericui.component.layout.LayerConstraint
import com.nexustools.genericui.component.layout.LayeredContainer
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.AbstractContainer
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.core.FramePresentTarget
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.core.UiTimerScheduler
import com.nexustools.genericui.core.ViewportSurfaceProvider
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.enums.window.TitleBarControlsPlacement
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
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.WindowConfiguration
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private open class W13OvStubNative(override val componentClassPrefix: String) : NativeImpl<Any> {
    override val nativeWidget: Any = Any()
    override var isDisposed: Boolean = false
    private var className = ""
    private var visible = true
    private var enabled = true
    private var tooltip: String? = null
    var beforePresentListener: ((Long, Double?) -> Unit)? = null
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
}

private class W13OvContainerNative(p: String) : W13OvStubNative(p), ContainerNativeImpl<Any> {
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}

private class W13OvStyledContainerNative(p: String) : W13OvStubNative(p), StyledContainerNativeImpl<Any> {
    private var visuals = StyledVisualSpec()
    override fun setStyledVisuals(visuals: StyledVisualSpec) { this.visuals = visuals }
    override fun getStyledVisuals(): StyledVisualSpec = visuals
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}

private class W13OvStyledCompNative(p: String) : W13OvStubNative(p), StyledComponentNativeImpl<Any> {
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

private class W13OvTextNative(p: String) : W13OvStubNative(p), TextNativeImpl<Any> {
    private var t = ""; private var ml: Int? = null
    override fun setText(text: String) { t = text }
    override fun getText(): String = t
    override fun setMaxLines(maxLines: Int?) { ml = maxLines }
    override fun getMaxLines(): Int? = ml
}

private class W13OvButtonNative(p: String) : W13OvStubNative(p), ButtonNativeImpl<Any> {
    private var t = ""; private var ic: String? = null
    override fun setText(text: String) { t = text }
    override fun getText(): String = t
    override fun setIcon(icon: String?) { ic = icon }
    override fun getIcon(): String? = ic
}

private class W13OvStyledButtonNative(p: String) : W13OvStubNative(p), StyledButtonNativeImpl<Any> {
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

private class W13OvWindowNative : W13OvStubNative("window"), WindowNativeImpl<Any> {
    override val supportsCustomTitleBar: Boolean = true
    override val supportsEmbeddedMenuBarInTitleBar: Boolean = true
    override val supportsMultiWindow: Boolean = true
    private var title = "W13Win"
    private var size = Size(800, 500)
    private var state = WindowState.NORMAL
    private var fs = false
    private var undec = false
    var fsListener: ((Boolean) -> Unit)? = null
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
    override fun setTitle(title: String) { this.title = title }
    override fun getTitle(): String = title
    override fun setWindowSize(size: Size) { this.size = size }
    override fun getWindowSize(): Size = size
    override fun setWindowState(state: WindowState) { this.state = state; fs = state == WindowState.FULLSCREEN }
    override fun getWindowState(): WindowState = state
    override fun setFullscreen(fullscreen: Boolean, cutoutMode: DisplayCutoutMode) {
        fs = fullscreen; state = if (fullscreen) WindowState.FULLSCREEN else WindowState.NORMAL
        fsListener?.invoke(fullscreen)
    }
    override fun isFullscreen(): Boolean = fs
    override fun applyTitleBarInstructions(titleBar: TitleBar?) {}
    override fun setMenuBarNative(menuBarImpl: MenuBarNativeImpl<*>?) {}
    override fun setNavBarNative(navBarImpl: NativeImpl<*>?) {}
    override fun setBottomNavigationBarNative(bottomNavImpl: NativeImpl<*>?) {}
    override fun isUndecorated(): Boolean = undec
    override fun setUndecorated(undecorated: Boolean) { undec = undecorated }
    override fun startSystemMove() {}
    override fun showWindow() {}
    override fun closeWindow() {}
    override fun setOnWindowResize(listener: ((WindowConfiguration) -> Unit)?) {}
    override fun setOnWindowStateChanged(listener: ((WindowState) -> Unit)?) {}
    override fun setOnWindowFocusChanged(listener: ((Boolean) -> Unit)?) {}
    override fun setOnWindowCloseRequested(listener: (() -> Boolean)?) {}
}

private class W13OvFactory(override var backendTarget: BackendTarget = BackendTarget.Windows) : NativeFactory {
    private fun unsup(): Nothing = throw UnsupportedOperationException()
    override fun createApplication(): ApplicationNativeImpl<*> = unsup()
    override fun createWindow(): WindowNativeImpl<*> = W13OvWindowNative()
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
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = W13OvContainerNative(classPrefix)
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> = W13OvStyledContainerNative(classPrefix)
    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> = W13OvStyledCompNative(classPrefix)
    override fun createBookContainer(): BookContainerNativeImpl<*> = unsup()
    override fun createScrollView(): ScrollViewNativeImpl<*> = unsup()
    override fun createDivider(): DividerNativeImpl<*> = unsup()
    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> = W13OvTextNative(classPrefix)
    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = unsup()
    override fun createImage(): ImageNativeImpl<*> = object : W13OvStubNative("img"), ImageNativeImpl<Any> {
        private var u: String? = null
        private var fit: ObjectFit = ObjectFit.CONTAIN
        override fun setSourceUrl(url: String?) { u = url }
        override fun getSourceUrl(): String? = u
        override fun setFallbackText(fallback: String?) {}
        override fun setObjectFit(fit: ObjectFit) { this.fit = fit }
        override fun getObjectFit(): ObjectFit = fit
    }
    override fun createTable(): TableNativeImpl<*> = unsup()
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> = W13OvButtonNative(classPrefix)
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> = W13OvStyledButtonNative(classPrefix)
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
    override fun createSpinner(): SpinnerNativeImpl<*> = object : W13OvStubNative("spinner"), SpinnerNativeImpl<Any> {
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

private class W13ViewportTarget : Container("w13-vp"), FramePresentTarget, ViewportSurfaceProvider {
    override var presentedFrameCount: Long = 0L
    override var viewportWidth: Int = 640
    override var viewportHeight: Int = 360
    override var viewportExcludesScrollbars: Boolean = true
    override fun addBeforeFramePresentListener(listener: (Long, Double) -> Unit) {}
    override fun removeBeforeFramePresentListener(listener: (Long, Double) -> Unit) {}
    override fun addViewportSizeListener(listener: (Int, Int) -> Unit): Disposable = object : Disposable {
        override var isDisposed: Boolean = false
        override fun dispose() { isDisposed = true }
    }
}

private class W13MinimalOverlay : AbstractOverlay(), OverlayFullscreenTarget {
    var fsHits = 0
    override fun onOverlayFullscreenChanged(isFullscreen: Boolean) { fsHits++ }
}

private class W13MinimalOverlayHost : OverlayHost {
    override val targetComponent: AbstractComponent = Container("w13-target")
    override var overlay: AbstractOverlay? = null
    override val overlayRoot: LayeredContainer = LayeredContainer()
    override var state: OverlayState = OverlayState()
    override var actions: OverlayActions = OverlayActions()
    override var forcedVisibility: Boolean? = null
    override fun attachOverlay(overlay: AbstractOverlay) { this.overlay = overlay }
    override fun detachOverlay() { this.overlay = null }
    override fun syncWithTargetRender(frameTimestampMs: Long) {}
    override fun syncWithTargetResize(widthPx: Int, heightPx: Int) {}
    override fun updateState(transform: (OverlayState) -> OverlayState) { state = transform(state) }
}

private class W13MinimalMediaSurface : MediaOverlayControlsSurface {
    override val timelineSlot: AbstractContainer = Container("w13-timeline")
    override val leftAccessorySlot: AbstractContainer = Container("w13-left")
    override fun showScrubPreview(fraction: Double, label: String) {}
    override fun hideScrubPreview() {}
    override fun setFormattedTime(text: String) {}
}

private class W13SimpleFragment : Fragment()

@JestSuite
val wave13OverlayCoverageSuite: JestSuiteNode = jestSuite("Wave13OverlayCoverage") {

    it("covers OverlayHost, MediaOverlayControlsSurface, FacetKey defaults, OverlayHostBox, AbstractOverlay, OverlayInputRouter, OverlayWindowTitleBar, YoutubePlayerOverlay, and HybridOverlayDifferenceController", timeoutMs = 15_000L) {
        val prevFactory = GenericUI.activeFactory
        val prevApp = Application.current
        Animator.cancelAllAnimations()
        UiTimerScheduler.clearAllTimers()
        val factory = W13OvFactory()
        val app = Application()
        try {
            GenericUI.initialize(factory, "Wave13Overlay")

            // 1. Interface defaults on OverlayHost, MediaOverlayControlsSurface, OverlayFacetKey, OverlayActionFacetKey
            val facetKey = object : OverlayFacetKey<String> {}
            val actionKey = object : OverlayActionFacetKey<String> {}
            expect(facetKey.merge("a", "b")).toEqual("b")
            expect(actionKey.merge("x", "y")).toEqual("y")

            val minHost: OverlayHost = W13MinimalOverlayHost()
            val vpTarget = W13ViewportTarget()
            expect(minHost.persistentOverlayRoot).toBeNull()
            expect(minHost.fullscreenTarget).toBeNull()
            minHost.fullscreenTarget = vpTarget
            expect(minHost.themeColorHex).toEqual(OverlayExtension.defaultThemeColorHex)
            minHost.themeColorHex = "#112233"
            expect(minHost.windowTitleBarEnabled).toBe(false)
            minHost.windowTitleBarEnabled = true
            expect(minHost.windowTitleBarConfig.enabled).toBe(false)
            minHost.windowTitleBarConfig = OverlayWindowTitleBarConfig(enabled = true)
            expect(minHost.windowDragEnabled).toBe(false)
            minHost.windowDragEnabled = true
            expect(minHost.onWindowDragMove).toBeNull()
            minHost.onWindowDragMove = {}
            minHost.syncWithTargetRender()
            minHost.bindToFramePresentTarget(vpTarget)
            minHost.dispatchBeforeTargetFramePresent(5L)
            minHost.updateActions { it.copy(onPrimaryAction = {}) }

            val minSurf: MediaOverlayControlsSurface = W13MinimalMediaSurface()
            expect(minSurf.isScrubbing).toBe(false)
            expect(minSurf.onCursorVisibilityChanged).toBeNull()
            minSurf.onCursorVisibilityChanged = {}
            minSurf.setMediaPlaybackState(true)
            minSurf.notifyUserActivity()
            minSurf.notifyPointerLeftStage()

            // 2. OverlayHostBox: ViewportSurfaceProvider sizing, forcedVisibility restore resize, defaultTitleBarOverlay sync, cursor class clear, click/doubleClick
            val vp = W13ViewportTarget()
            val hostBox = OverlayHostBox(content = vp).apply {
                windowTitleBarEnabled = true
                forcedVisibility = false
            }
            val win = Window("W13Title")
            win.setContent(hostBox)
            win.show(factory)
            hostBox.onResize(720, 405)
            hostBox.forcedVisibility = null
            win.setFullscreen(true)
            hostBox.onClick?.invoke()
            hostBox.onDoubleClick?.invoke()

            val customContent = Container("w13-styled-content").apply {
                style.width = CssLength.px(500)
                style.height = CssLength.px(300)
            }
            hostBox.setContent(customContent)
            hostBox.syncWithTargetResize(0, 0)

            // Attach W13MinimalOverlay while hostBox has forcedVisibility = false and win is fullscreen
            hostBox.forcedVisibility = false
            val customOv = W13MinimalOverlay().apply {
                windowTitleBarEnabled = true
            }
            hostBox.overlay = customOv
            hostBox.forcedVisibility = true
            expect(customOv.state.isFullscreen).toBe(true)
            customOv.windowTitleBarEnabled = false
            customOv.windowTitleBarEnabled = true
            // Trigger setLayerConstraint branch when constraint changes
            customOv.setLayerConstraint(
                customOv.windowTitleBar,
                LayerConstraint.float(LayerAlignment.TOP_END, offsetXPx = 4, offsetYPx = 4)
            )
            customOv.syncWindowTitleBar(win)
            // Invoke native beforePresent callback on AbstractOverlay
            (customOv.nativeImpl as? W13OvStubNative)?.beforePresentListener?.invoke(9L, null)
            hostBox.detachOverlay()

            // 3. OverlayWindowTitleBar inside Fragment/FragmentContainer, Application.current stylesheet cascade, dark/light ancestor bg, hover-pinned dispose
            val darkHost = Container("dark-anc").apply {
                style.backgroundColor = RgbaColor(10, 15, 25, 255)
            }
            val lightHost = Container("light-anc").apply {
                style.backgroundColor = RgbaColor(245, 245, 250, 255)
            }
            val fragContainer = FragmentContainer()
            val frag = W13SimpleFragment()
            val tbFrag = OverlayWindowTitleBar(
                config = OverlayWindowTitleBarConfig(
                    enabled = true,
                    controlsPlacement = TitleBarControlsPlacement.LEADING,
                    showMaximizeButton = true
                )
            )
            darkHost.addChild(tbFrag)
            win.setContent(darkHost)
            tbFrag.syncFromWindow()
            darkHost.removeChild(tbFrag)
            lightHost.addChild(tbFrag)
            win.setContent(lightHost)
            tbFrag.syncFromWindow()
            tbFrag.setNativeTitleBarHoverActive(true)
            tbFrag.closeButton.onPointerDown?.invoke(PointerEvent())
            tbFrag.onDoubleClick?.invoke()
            tbFrag.dispose()

            // FragmentContainer hosting a Fragment with AbstractOverlay
            win.setContent(fragContainer)
            fragContainer.pushFragment(frag)
            val fragOv = W13MinimalOverlay()
            frag.addChild(fragOv)
            expect(fragOv.resolveAttachedWindow()).toBe(win)
            fragOv.dispose()

            // 4. OverlayInputRouter: default PointerEvent args, windowDrag move + post-drag click suppress + timer clear, doubleTapWindowMs = 0
            val ah = AutoHideController(AutoHideSpec(delayMs = 500))
            ah.showOverlay()
            var dragMoved = 0
            val router = OverlayInputRouter(
                autoHideController = ah,
                clickDebounceMs = 50
            ).apply {
                windowDragEnabledProvider = { true }
                onWindowDragMove = { dragMoved++ }
                doubleTapWindowMs = 0
                edgeDoubleTapEnabled = true
                onEdgeDoubleTap = { _, _ -> }
            }
            router.handlePointerDown()
            router.handlePointerMove()
            router.handlePointerUp()
            // Drag beyond slop
            router.handlePointerDown(PointerEvent(x = 10f, y = 10f, button = 0))
            router.handlePointerMove(PointerEvent(x = 40f, y = 40f, button = 0))
            expect(dragMoved).toBe(1)
            router.notifyIsolatedInteraction()
            router.handlePointerUp(PointerEvent(x = 40f, y = 40f, button = 0))
            // Suppress click after stage drag on touch tap
            router.isTouchPrimaryMode = true
            router.handleStageTap(10f, 300f, { OverlayState() }, { OverlayActions() })
            UiTimerScheduler.advanceTimeBy(100)
            // Touch edge doubleTapWindowMs = 0
            router.handleStageTap(10f, 300f, { OverlayState() }, { OverlayActions() })
            // Schedule and cancel click/double-click turn timers twice
            router.isTouchPrimaryMode = false
            router.handlePointerClick({ OverlayState() }, { OverlayActions() })
            router.handlePointerClick({ OverlayState() }, { OverlayActions() })
            router.handlePointerDoubleClick({ OverlayState() }, { OverlayActions() })
            router.handlePointerDoubleClick({ OverlayState() }, { OverlayActions() })
            UiTimerScheduler.advanceTimeBy(100)
            router.dispose()

            // 5. YoutubePlayerOverlay & HybridOverlayDifferenceController mobile/compact branches
            val yt = YoutubePlayerOverlay(
                config = YoutubeOverlayConfig(
                    showPlayPause = true,
                    showRewind = true,
                    showFastForward = true
                )
            ).apply {
                responsiveDifferenceSpec = HybridOverlayDifferenceSpec(
                    hideDuplicateBottomTransportInCompact = false
                )
            }
            yt.applyResponsiveLayoutMode(HybridOverlayLayoutMode.SMALL_MOBILE_PORTRAIT)
            expect(yt.playPauseButton.isVisible).toBe(true)
            yt.setSubtitleCueText("Sub")
            expect(yt.subtitleBanner.isVisible).toBe(true)
            yt.setSubtitleCueText("")
            expect(yt.subtitleBanner.isVisible).toBe(false)

            val diff = HybridOverlayDifferenceController(target = yt)
            expect(diff.evaluateMode(viewportWidthDp = 400, viewportHeightDp = 800, backendTarget = BackendTarget.Windows))
                .toEqual(HybridOverlayLayoutMode.SMALL_MOBILE_PORTRAIT)
            factory.backendTarget = BackendTarget.Android
            val ytMobile = YoutubePlayerOverlay()
            val mobileDiff = HybridOverlayDifferenceController(target = ytMobile)
            expect(mobileDiff.currentMode).toEqual(HybridOverlayLayoutMode.SMALL_MOBILE_PORTRAIT)
            mobileDiff.detach()
            ytMobile.dispose()
            diff.updateForWindow(WindowConfiguration(400, 800))
            diff.detach()
            yt.dispose()
            hostBox.dispose()
            win.dispose()
        } finally {
            app.dispose()
            if (prevApp != null && Application.current == null) {
                // restored only if needed; app.dispose clears when it was current
            }
            Animator.cancelAllAnimations()
            UiTimerScheduler.clearAllTimers()
            if (prevFactory != null) {
                GenericUI.initialize(prevFactory, "Wave13OverlayRestore")
            } else {
                GenericUI.resetForTests()
            }
        }
    }
}
