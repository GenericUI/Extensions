package com.nexustools.genericui.ext.overlay

import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.LayerConstraint
import com.nexustools.genericui.component.layout.LayeredContainer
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
import com.nexustools.genericui.enums.ui.ThemeMode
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
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.WindowConfiguration
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private open class W11OvStubNative(override val componentClassPrefix: String) : NativeImpl<Any> {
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

private class W11OvContainerNative(p: String) : W11OvStubNative(p), ContainerNativeImpl<Any> {
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}

private class W11OvStyledContainerNative(p: String) : W11OvStubNative(p), StyledContainerNativeImpl<Any> {
    private var visuals = StyledVisualSpec()
    override fun setStyledVisuals(visuals: StyledVisualSpec) { this.visuals = visuals }
    override fun getStyledVisuals(): StyledVisualSpec = visuals
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}

private class W11OvStyledCompNative(p: String) : W11OvStubNative(p), StyledComponentNativeImpl<Any> {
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

private class W11OvTextNative(p: String) : W11OvStubNative(p), TextNativeImpl<Any> {
    private var t = ""; private var ml: Int? = null
    override fun setText(text: String) { t = text }
    override fun getText(): String = t
    override fun setMaxLines(maxLines: Int?) { ml = maxLines }
    override fun getMaxLines(): Int? = ml
}

private class W11OvButtonNative(p: String) : W11OvStubNative(p), ButtonNativeImpl<Any> {
    private var t = ""; private var ic: String? = null
    override fun setText(text: String) { t = text }
    override fun getText(): String = t
    override fun setIcon(icon: String?) { ic = icon }
    override fun getIcon(): String? = ic
}

private class W11OvStyledButtonNative(p: String) : W11OvStubNative(p), StyledButtonNativeImpl<Any> {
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

private class W11OvWindowNative : W11OvStubNative("window"), WindowNativeImpl<Any> {
    override val supportsCustomTitleBar: Boolean = true
    override val supportsEmbeddedMenuBarInTitleBar: Boolean = true
    override val supportsMultiWindow: Boolean = true
    private var title = "W11Win"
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
    override fun setFullscreen(fullscreen: Boolean, cutoutMode: DisplayCutoutMode) {
        fs = fullscreen; state = if (fullscreen) WindowState.FULLSCREEN else WindowState.NORMAL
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

private class W11OvFactory(override val backendTarget: BackendTarget = BackendTarget.Swing) : NativeFactory {
    private fun unsup(): Nothing = throw UnsupportedOperationException()
    override fun createApplication(): ApplicationNativeImpl<*> = unsup()
    override fun createWindow(): WindowNativeImpl<*> = W11OvWindowNative()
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
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = W11OvContainerNative(classPrefix)
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> = W11OvStyledContainerNative(classPrefix)
    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> = W11OvStyledCompNative(classPrefix)
    override fun createBookContainer(): BookContainerNativeImpl<*> = unsup()
    override fun createScrollView(): ScrollViewNativeImpl<*> = unsup()
    override fun createDivider(): DividerNativeImpl<*> = unsup()
    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> = W11OvTextNative(classPrefix)
    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = unsup()
    override fun createImage(): ImageNativeImpl<*> = object : W11OvStubNative("img"), ImageNativeImpl<Any> {
        private var u: String? = null
        private var fit: ObjectFit = ObjectFit.CONTAIN
        override fun setSourceUrl(url: String?) { u = url }
        override fun getSourceUrl(): String? = u
        override fun setFallbackText(fallback: String?) {}
        override fun setObjectFit(fit: ObjectFit) { this.fit = fit }
        override fun getObjectFit(): ObjectFit = fit
    }
    override fun createTable(): TableNativeImpl<*> = unsup()
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> = W11OvButtonNative(classPrefix)
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> = W11OvStyledButtonNative(classPrefix)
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
    override fun createSpinner(): SpinnerNativeImpl<*> = object : W11OvStubNative("spinner"), SpinnerNativeImpl<Any> {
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

private class W11ViewportTarget : Container("w11-vp"), FramePresentTarget, ViewportSurfaceProvider {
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
}

private class W11CustomOverlay : AbstractOverlay(), OverlayFullscreenTarget, OverlayTopBarInsetTarget {
    var fsCount = 0
    override fun onOverlayFullscreenChanged(isFullscreen: Boolean) { fsCount++ }
    override fun onWindowTitleBarInsetChanged(heightPx: Int) {}
}

private val w11TestActionFacetKey = object : OverlayActionFacetKey<String> {}

private class W11MinimalMediaSurface : MediaOverlayControlsSurface {
    override val timelineSlot: AbstractContainer = Container("timeline")
    override val leftAccessorySlot: AbstractContainer = Container("left")
    override fun showScrubPreview(fraction: Double, label: String) {}
    override fun hideScrubPreview() {}
    override fun setFormattedTime(text: String) {}
}

private class W11MinimalHost : OverlayHost {
    override val targetComponent: AbstractComponent = Container("target")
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

@JestSuite
val wave11OverlayCoverageSuite: JestSuiteNode = jestSuite("Wave11OverlayCoverageTest") {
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
            GenericUI.initialize(savedFactory!!, "W11OverlayRestore")
        } else {
            GenericUI.resetForTests()
        }
    }

    it("covers OverlayHostBox, OverlayHost defaults, FadingOverlay, DefaultWindowTitleBarOverlay, OverlayExtension, and AbstractOverlay edges", timeoutMs = 15_000L) {
        val factory = W11OvFactory()
        GenericUI.initialize(factory, "W11OverlayHost")

        // OverlayHost default methods
        val minimalHost: OverlayHost = W11MinimalHost()
        val fadingOv = FadingOverlay()
        minimalHost.attachOverlay(fadingOv)
        minimalHost.dispatchBeforeTargetFramePresent(1L)
        minimalHost.updateActions { it.withFacet(w11TestActionFacetKey, "v") }
        expect(minimalHost.actions.getFacet(w11TestActionFacetKey)).toEqual("v")

        // DefaultWindowTitleBarOverlay & OverlayExtension.createOverlay defaults
        val defTitleOv = DefaultWindowTitleBarOverlay()
        expect(defTitleOv.windowTitleBarConfig.enabled).toBe(true)
        val extOv = OverlayExtension.createOverlay()
        expect(extOv.host).toBeNull()

        // OverlayHostBox with Window, native attach, ViewportSurfaceProvider, target pointer hooks, forcedVisibility, titlebar config merge
        val vp = W11ViewportTarget()
        val host = OverlayHostBox(content = vp)
        val win = Window("W11Win")
        win.setContent(host)
        win.show(factory)

        expect(host.windowTitleBarEnabled).toBe(false)
        expect(host.fullscreenTarget).toBe(vp)
        host.windowTitleBarEnabled = true
        host.forcedVisibility = false
        host.syncWindowTitleBar()
        host.forcedVisibility = null
        host.onResize(800, 450)
        (host.nativeImpl as? W11OvStubNative)?.beforePresentListener?.invoke(2L, 32.0)
        (host.overlayRoot.nativeImpl as? W11OvStubNative)?.beforePresentListener?.invoke(3L, 48.0)

        // Attach overlay with explicit windowTitleBarConfig while host also has explicitWindowTitleBarConfigOnHost = true
        val ov = W11CustomOverlay().apply {
            windowTitleBarEnabled = false
        }
        host.overlay = ov
        host.overlay = ov // idempotent branch
        expect(ov.host).toBe(host)
        ov.onTargetFrameRendered = { _, _, _ -> }
        ov.onTargetResized = { _, _ -> }
        ov.notifyTargetRenderFrame()
        ov.notifyTargetRenderFrame(100L, 640, 360)
        ov.updateActions { it.copy(onPrimaryAction = {}) }

        // Persistent element moving from regular layer & topBar/fullscreen targets
        val pElComp = Container("p-el")
        ov.addElement(pElComp, LayerConstraint.fill())
        val pEl = OverlayElement(pElComp, elementId = "moved-p")
        ov.addPersistentElement(pEl)
        val extraFs = W11CustomOverlay()
        ov.addElement(extraFs, LayerConstraint.fill())
        ov.removeElement(extraFs)

        // Toggle fullscreen via host & target pointer forwarding callbacks
        win.setFullscreen(true)
        host.onPointerDown?.invoke(PointerEvent(x = 5f, y = 5f))
        vp.onPointerDown?.invoke(PointerEvent(x = 10f, y = 10f))
        vp.onPointerMove?.invoke(PointerEvent(x = 11f, y = 11f))
        vp.onPointerUp?.invoke(PointerEvent(x = 11f, y = 11f))
        vp.onClick?.invoke()
        vp.onDoubleClick?.invoke()
        vp.onPointerEnter?.invoke(PointerEvent(x = 12f, y = 12f))
        vp.onPointerLeave?.invoke(PointerEvent(x = 12f, y = 12f))

        // Detach via overlay = null
        host.overlay = null
        expect(host.overlay).toBeNull()
        host.dispose()
    }

    it("covers YoutubePlayerOverlay, OverlayInputRouter, OverlayWindowTitleBar, MediaOverlayControlsSurface, MediaOverlayShortcuts, and helpers", timeoutMs = 15_000L) {
        val factory = W11OvFactory()
        GenericUI.initialize(factory, "W11Youtube")

        // MediaOverlayControlsSurface defaults
        val surf: MediaOverlayControlsSurface = W11MinimalMediaSurface()
        expect(surf.isScrubbing).toBe(false)
        expect(surf.onCursorVisibilityChanged).toBeNull()
        surf.onCursorVisibilityChanged = {}
        surf.setMediaPlaybackState(true)
        surf.notifyUserActivity()
        surf.notifyPointerLeftStage()

        // OverlayControlButton, OverlayFullscreenButton, OverlayPlayPauseButton, AutoHideSpec, TimeFormatter, ScaleCurve, MediaOverlayState
        val ctrlBtn = OverlayControlButton()
        ctrlBtn.applyVariantStyle()
        expect(OverlayControlButton.defaultFillColorFor(OverlayButtonVariant.CIRCLE_PILL)).toBeNotNull()
        expect(OverlayControlButton.defaultBorderColorFor(OverlayButtonVariant.CIRCLE_PILL)).toBeNotNull()
        val fsBtn = OverlayFullscreenButton()
        val ppBtn = OverlayPlayPauseButton()
        expect(fsBtn.isFullscreen).toBe(false)
        expect(ppBtn.isPlaying).toBe(false)
        val ahSpec = AutoHideSpec(500)
        expect(ahSpec.delayMs).toBe(500)
        expect(OverlayTimeFormatter.formatSeconds(65.0)).toEqual("1:05")
        expect(OverlayTimeFormatter.formatPosition(5.0)).toEqual("0:05")
        val metrics = OverlayControlScaleCurve.compute(1280, 720)
        expect(metrics.scaleFactor > 0f).toBe(true)
        val zeroMediaState = MediaOverlayState(durationSec = 0.0)
        expect(zeroMediaState.progressFraction).toBe(0.0)
        expect(zeroMediaState.bufferedFraction).toBe(0.0)
        val trItem = OverlayTrackItem(id = "t1", label = "English")
        expect(trItem.label).toEqual("English")

        // YoutubePlayerOverlay transport fallbacks, popovers, subtitle banner toggle, showHud/hideHud defaults
        val yt = YoutubePlayerOverlay(
            config = YoutubeOverlayConfig(
                showPlayPause = true,
                showPrevious = true,
                showNext = true,
                showStop = true,
                showRewind = true,
                showFastForward = true
            )
        )
        var primaryCount = 0
        var actionStopCount = 0
        var prevCount = 0
        var nextCount = 0
        var seekPos = -1.0
        yt.onStopClick = null
        yt.isScrubbingProvider = { false }
        yt.updateState(
            MediaOverlayState.applyTo(
                OverlayState(),
                MediaOverlayState(isPlaying = false, positionSec = 25.0, durationSec = 100.0)
            )
        )
        yt.updateActions(
            MediaOverlayActions.applyTo(
                OverlayActions(
                    onPrimaryAction = { primaryCount++ },
                    onAction = { act, _ -> if (act == "stop") actionStopCount++ }
                ),
                MediaOverlayActions(
                    onPrevious = { prevCount++ },
                    onNext = { nextCount++ },
                    onSeekToSec = { seekPos = it }
                )
            )
        )
        yt.centerZone.onClick?.invoke()
        UiTimerScheduler.advanceTimeBy(300)
        expect(primaryCount).toBe(1)
        yt.playPauseButton.onPlayPauseToggle?.invoke()
        yt.previousButton.onClick?.invoke()
        yt.nextButton.onClick?.invoke()
        yt.stopButton.onClick?.invoke()
        yt.rewindButton.onClick?.invoke()
        yt.fastForwardButton.onClick?.invoke()
        expect(prevCount).toBe(1)
        expect(nextCount).toBe(1)
        expect(actionStopCount).toBe(1)
        expect(seekPos > 0.0).toBe(true)

        // Shortcuts fallback when onPlayPause == null (primary action) and onSkipDeltaSec != null / onSeekToSec == null
        var skipSum = 0.0
        val shortcutState = MediaOverlayState.applyTo(OverlayState(), MediaOverlayState(positionSec = 10.0, durationSec = 50.0))
        val shortcutActions = MediaOverlayActions.applyTo(
            OverlayActions(onPrimaryAction = { primaryCount++ }),
            MediaOverlayActions(onSkipDeltaSec = { skipSum += it })
        )
        expect(yt.inputRouter.handleKeyDown(KeyEvent(key = " "), shortcutState, shortcutActions)).toBe(true)
        expect(yt.inputRouter.handleKeyDown(KeyEvent(key = "ArrowRight"), shortcutState, shortcutActions)).toBe(true)
        expect(yt.inputRouter.handleKeyDown(KeyEvent(key = "ArrowLeft"), shortcutState, shortcutActions)).toBe(true)
        expect(primaryCount).toBe(2)
        expect(skipSum).toBe(0.0)

        yt.showHud()
        yt.hideHud()
        yt.setMediaDisplay("New Title")
        yt.setSubtitleCueText("Line 1")
        yt.setSubtitleCueText("")

        // Replace existing popover + outside click dismiss
        val popA = Container("popA")
        val popB = Container("popB")
        yt.registerPopoverLayer("main", popA, initiallyOpen = true)
        yt.registerPopoverLayer("main", popB, initiallyOpen = true)
        popB.onPopupOutsideClickDismiss?.invoke()
        expect(yt.isPopoverOpen("main")).toBe(false)

        // Pill inner button class in bottomTransportButtons
        yt.playPauseButton.addClass("player-pill-inner-btn")
        yt.applyResponsiveLayoutMode(HybridOverlayLayoutMode.SMALL_MOBILE_PORTRAIT)

        // Edge double-tap fallback with onSkipDeltaSec != null and onSeekToSec == null
        yt.updateActions(shortcutActions)
        yt.inputRouter.isTouchPrimaryMode = true
        yt.inputRouter.edgeDoubleTapEnabled = true
        yt.inputRouter.handleStageTap(10f, 100f, { yt.state }, { yt.actions })
        UiTimerScheduler.advanceTimeBy(1)
        yt.inputRouter.handleStageTap(12f, 100f, { yt.state }, { yt.actions })
        UiTimerScheduler.advanceTimeBy(800)

        // OverlayInputRouter: clickDebounceMs=0, doubleTapWindowMs=0, notifyIsolatedInteraction, handlePointerEnter, bindStageSurfaceWithKeyShortcuts
        val ah = AutoHideController(AutoHideSpec(delayMs = 1000))
        ah.showOverlay()
        val router = OverlayInputRouter(autoHideController = ah, clickDebounceMs = 0).apply {
            doubleTapWindowMs = 0
        }
        router.allowInputWhenForcedHidden = true
        var surfClicks = 0
        router.onSurfaceClick = { surfClicks++ }
        router.handlePointerEnter()
        router.handlePointerClick({ OverlayState() }, { OverlayActions() })
        expect(surfClicks).toBe(1)
        router.notifyIsolatedInteraction()
        UiTimerScheduler.advanceTimeBy(500)
        router.edgeDoubleTapEnabled = false
        router.isTouchPrimaryMode = true
        router.handleStageTap(10f, 100f, { OverlayState() }, { OverlayActions() })
        router.edgeDoubleTapEnabled = true
        router.handleStageTap(10f, 100f, { OverlayState() }, { OverlayActions() })
        val keyComp = Container("key-comp")
        router.bindToComponent(keyComp, { OverlayState() }, { OverlayActions() })
        keyComp.onKeyDown?.invoke(KeyEvent(key = "a"))
        router.dispose()

        // OverlayWindowTitleBar defaults, LEADING placement, fullscreen restore, custom maximize
        val tbDefault = OverlayWindowTitleBar()
        tbDefault.isVisible = true
        expect(tbDefault.attachedWindow).toBeNull()
        val win = Window("TBWin")
        val tbWin = OverlayWindowTitleBar(
            config = OverlayWindowTitleBarConfig(
                enabled = true,
                controlsPlacement = TitleBarControlsPlacement.LEADING,
                showMaximizeButton = true
            ),
            attachedWindow = win
        )
        win.setContent(tbWin)
        win.show(factory)
        win.setFullscreen(true)
        var maxCustom = 0
        tbWin.onMaximizeRestoreAction = { maxCustom++ }
        tbWin.maximizeButton.onClick?.invoke()
        expect(maxCustom).toBe(1)
        tbWin.onMaximizeRestoreAction = null
        tbWin.maximizeButton.onClick?.invoke()
        expect(win.isFullscreen()).toBe(false)
        tbWin.dispose()

        // HybridOverlayDifferenceController default updateForWindow & noop setMode
        val diff = HybridOverlayDifferenceController(target = yt)
        diff.updateForWindow(WindowConfiguration(1280, 720))
        diff.setMode(diff.currentMode)
        diff.detach()
        yt.dispose()
    }
}
