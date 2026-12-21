package com.nexustools.genericui.ext.overlay

import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.component.composite.Composite
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.FragmentContainer
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.LayerAlignment
import com.nexustools.genericui.component.layout.LayerConstraint
import com.nexustools.genericui.component.layout.LayeredContainer
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.core.FramePresentTarget
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.GenericUiAppDescriptor
import com.nexustools.genericui.core.GenericUiExtensionRegistry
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
import com.nexustools.genericui.event.InputFocusManager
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
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.style.theme.SystemThemeDetector
import com.nexustools.genericui.window.IWindow
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.TitleCapabilities
import com.nexustools.genericui.window.WindowConfiguration
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private open class OdcStubNativeImpl(
    override val componentClassPrefix: String
) : NativeImpl<Any> {
    override val nativeWidget: Any = Any()
    override var isDisposed: Boolean = false
    private var className: String = ""
    private var visible: Boolean = true
    private var enabled: Boolean = true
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
        val parts = this.className.split(" ").filter { it.isNotBlank() && it != className }
        this.className = parts.joinToString(" ")
    }
    override fun hasClass(className: String): Boolean =
        this.className.split(" ").any { it == className }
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
    override fun setOnBeforeTargetFramePresent(listener: ((Long, Double?) -> Unit)?) {
        beforePresentListener = listener
    }
    override fun setOnLayoutSizeChanged(listener: ((Int, Int) -> Unit)?) {
        layoutSizeListener = listener
    }
}

private class OdcFakeContainerNativeImpl(prefix: String) : OdcStubNativeImpl(prefix), ContainerNativeImpl<Any> {
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}

private class OdcFakeStyledContainerNativeImpl(prefix: String) :
    OdcStubNativeImpl(prefix), StyledContainerNativeImpl<Any> {
    private var visuals: StyledVisualSpec = StyledVisualSpec()
    override fun setStyledVisuals(visuals: StyledVisualSpec) { this.visuals = visuals }
    override fun getStyledVisuals(): StyledVisualSpec = visuals
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}

private class OdcFakeStyledComponentNativeImpl(prefix: String) :
    OdcStubNativeImpl(prefix), StyledComponentNativeImpl<Any> {
    private var visuals: StyledVisualSpec = StyledVisualSpec()
    private var hover: StyledVisualSpec? = null
    private var focus: StyledVisualSpec? = null
    private var active: StyledVisualSpec? = null
    private var disabled: StyledVisualSpec? = null
    override fun setStyledVisuals(visuals: StyledVisualSpec) { this.visuals = visuals }
    override fun getStyledVisuals(): StyledVisualSpec = visuals
    override fun setHoverVisuals(visuals: StyledVisualSpec?) { hover = visuals }
    override fun getHoverVisuals(): StyledVisualSpec? = hover
    override fun setFocusVisuals(visuals: StyledVisualSpec?) { focus = visuals }
    override fun getFocusVisuals(): StyledVisualSpec? = focus
    override fun setActiveVisuals(visuals: StyledVisualSpec?) { active = visuals }
    override fun getActiveVisuals(): StyledVisualSpec? = active
    override fun setDisabledVisuals(visuals: StyledVisualSpec?) { disabled = visuals }
    override fun getDisabledVisuals(): StyledVisualSpec? = disabled
}

private class OdcFakeTextNativeImpl(prefix: String) : OdcStubNativeImpl(prefix), TextNativeImpl<Any> {
    private var value: String = ""
    private var maxLinesValue: Int? = null
    override fun setText(text: String) { value = text }
    override fun getText(): String = value
    override fun setMaxLines(maxLines: Int?) { maxLinesValue = maxLines }
    override fun getMaxLines(): Int? = maxLinesValue
}

private open class OdcFakeButtonNativeImpl(prefix: String) : OdcStubNativeImpl(prefix), ButtonNativeImpl<Any> {
    private var label: String = ""
    private var iconName: String? = null
    override fun setText(text: String) { label = text }
    override fun getText(): String = label
    override fun setIcon(icon: String?) { iconName = icon }
    override fun getIcon(): String? = iconName
}

private class OdcFakeStyledButtonNativeImpl(prefix: String) :
    OdcFakeButtonNativeImpl(prefix), StyledButtonNativeImpl<Any> {
    private var base: StyledVisualSpec = StyledVisualSpec()
    private var hover: StyledVisualSpec? = null
    private var focus: StyledVisualSpec? = null
    private var active: StyledVisualSpec? = null
    private var disabled: StyledVisualSpec? = null
    override fun setBaseVisuals(visuals: StyledVisualSpec) { base = visuals }
    override fun getBaseVisuals(): StyledVisualSpec = base
    override fun setHoverVisuals(visuals: StyledVisualSpec?) { hover = visuals }
    override fun getHoverVisuals(): StyledVisualSpec? = hover
    override fun setFocusVisuals(visuals: StyledVisualSpec?) { focus = visuals }
    override fun getFocusVisuals(): StyledVisualSpec? = focus
    override fun setActiveVisuals(visuals: StyledVisualSpec?) { active = visuals }
    override fun getActiveVisuals(): StyledVisualSpec? = active
    override fun setDisabledVisuals(visuals: StyledVisualSpec?) { disabled = visuals }
    override fun getDisabledVisuals(): StyledVisualSpec? = disabled
}

private class OdcFakeSpinnerNativeImpl : OdcStubNativeImpl("spinner"), SpinnerNativeImpl<Any> {
    override fun setGrowStyle(grow: Boolean) {}
    override fun setLabel(label: String?) {}
}

private class OdcFakeImageNativeImpl : OdcStubNativeImpl("image"), ImageNativeImpl<Any> {
    private var url: String? = null
    private var fit: ObjectFit = ObjectFit.CONTAIN
    override fun setSourceUrl(url: String?) { this.url = url }
    override fun getSourceUrl(): String? = url
    override fun setFallbackText(fallback: String?) {}
    override fun setObjectFit(fit: ObjectFit) { this.fit = fit }
    override fun getObjectFit(): ObjectFit = fit
}

private class OdcFakeWindowNativeImpl : OdcStubNativeImpl("window"), WindowNativeImpl<Any> {
    override val supportsCustomTitleBar: Boolean = true
    override val supportsEmbeddedMenuBarInTitleBar: Boolean = true
    override val supportsMultiWindow: Boolean = true
    override val supportsNavbarMenuBar: Boolean = true
    override val supportsMobileNavbarMenuBar: Boolean = false
    private var title: String = "OdcWindow"
    private var windowSize: Size = Size(800, 600)
    private var windowState: WindowState = WindowState.NORMAL
    private var fullscreen: Boolean = false
    private var undecorated: Boolean = false
    var focusListener: ((Boolean) -> Unit)? = null
    var startSystemMoveCount: Int = 0

    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
    override fun setTitle(title: String) { this.title = title }
    override fun getTitle(): String = title
    override fun setWindowSize(size: Size) { windowSize = size }
    override fun getWindowSize(): Size = windowSize
    override fun setWindowState(state: WindowState) {
        windowState = state
        fullscreen = (state == WindowState.FULLSCREEN)
    }
    override fun getWindowState(): WindowState = windowState
    override fun setFullscreen(fullscreen: Boolean, cutoutMode: DisplayCutoutMode) {
        this.fullscreen = fullscreen
        if (fullscreen) {
            windowState = WindowState.FULLSCREEN
        } else if (windowState == WindowState.FULLSCREEN) {
            windowState = WindowState.NORMAL
        }
    }
    override fun isFullscreen(): Boolean = fullscreen
    override fun setFullscreenElement(elementImpl: NativeImpl<*>?, cutoutMode: DisplayCutoutMode) {
        setFullscreen(elementImpl != null, cutoutMode)
    }
    override fun applyTitleBarInstructions(titleBar: TitleBar?) {}
    override fun setMenuBarNative(menuBarImpl: MenuBarNativeImpl<*>?) {}
    override fun setNavBarNative(navBarImpl: NativeImpl<*>?) {}
    override fun setBottomNavigationBarNative(bottomNavImpl: NativeImpl<*>?) {}
    override fun isUndecorated(): Boolean = undecorated
    override fun setUndecorated(undecorated: Boolean) { this.undecorated = undecorated }
    override fun startSystemMove() { startSystemMoveCount++ }
    override fun showWindow() {}
    override fun closeWindow() {}
    override fun setOnWindowResize(listener: ((WindowConfiguration) -> Unit)?) {}
    override fun setOnWindowStateChanged(listener: ((WindowState) -> Unit)?) {}
    override fun setOnWindowFocusChanged(listener: ((Boolean) -> Unit)?) { focusListener = listener }
    override fun setOnWindowCloseRequested(listener: (() -> Boolean)?) {}
    override fun configureAsToolModalWindow(
        ownerWindow: WindowNativeImpl<*>?,
        showInTaskbar: Boolean,
        minimizable: Boolean,
        alwaysOnTopOfOwner: Boolean
    ) {}
}

private class OdcFakeApplicationNativeImpl : ApplicationNativeImpl<Any> {
    override val nativeApplication: Any = Any()
    override var isDisposed: Boolean = false
    override fun dispose() { isDisposed = true }
    override fun runEventLoop(onStarted: () -> Unit) {}
    override fun exitApplication(exitCode: Int) {}
    override fun setThemeMode(mode: ThemeMode) {}
    override fun getThemeMode(): ThemeMode = ThemeMode.DARK
    override fun setThemeColor(colorHex: String?) {}
    override fun getThemeColor(): String? = null
}

private class OdcFakeNativeFactory(
    override val backendTarget: BackendTarget = BackendTarget.Swing
) : NativeFactory {
    private fun unsupported(): Nothing = throw UnsupportedOperationException("Unused in OverlayDeepCoverageTest")
    override fun createApplication(): ApplicationNativeImpl<*> = OdcFakeApplicationNativeImpl()
    override fun createWindow(): WindowNativeImpl<*> = OdcFakeWindowNativeImpl()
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
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = OdcFakeContainerNativeImpl(classPrefix)
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> =
        OdcFakeStyledContainerNativeImpl(classPrefix)
    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> =
        OdcFakeStyledComponentNativeImpl(classPrefix)
    override fun createBookContainer(): BookContainerNativeImpl<*> = unsupported()
    override fun createScrollView(): ScrollViewNativeImpl<*> = unsupported()
    override fun createDivider(): DividerNativeImpl<*> = unsupported()
    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> = OdcFakeTextNativeImpl(classPrefix)
    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = unsupported()
    override fun createImage(): ImageNativeImpl<*> = OdcFakeImageNativeImpl()
    override fun createTable(): TableNativeImpl<*> = unsupported()
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> = OdcFakeButtonNativeImpl(classPrefix)
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> =
        OdcFakeStyledButtonNativeImpl(classPrefix)
    override fun createDropdown(): DropdownNativeImpl<*> = unsupported()
    override fun createTextInput(multiline: Boolean): TextInputNativeImpl<*> = unsupported()
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String): StyledTextInputNativeImpl<*> = unsupported()
    override fun createSelect(): SelectNativeImpl<*> = unsupported()
    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean): CheckboxNativeImpl<*> = unsupported()
    override fun createRangeSlider(): RangeSliderNativeImpl<*> = unsupported()
    override fun createTab(closable: Boolean): TabNativeImpl<*> = unsupported()
    override fun createTabContainer(): TabContainerNativeImpl<*> = unsupported()
    override fun createNavbar(): NavbarNativeImpl<*> = unsupported()
    override fun createBottomNavigationBar(): BottomNavigationBarNativeImpl<*> = unsupported()
    override fun createProgressBar(): ProgressBarNativeImpl<*> = unsupported()
    override fun createSpinner(): SpinnerNativeImpl<*> = OdcFakeSpinnerNativeImpl()
    override fun createPopover(): PopoverNativeImpl<*> = unsupported()
    override fun createDialogWindow(): DialogWindowNativeImpl<*> = unsupported()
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

private class OdcDummyFacetKey(private val label: String) : OverlayFacetKey<String>
private class OdcDummyActionFacetKey(private val label: String) : OverlayActionFacetKey<String>

private class OdcMinimalOverlayHost(
    override val targetComponent: AbstractComponent = Container("minimal-host-target"),
    override val overlayRoot: LayeredContainer = LayeredContainer("genericui:min-root", "gui-min-root")
) : OverlayHost {
    override var overlay: AbstractOverlay? = null
    override var state: OverlayState = OverlayState()
    override var actions: OverlayActions = OverlayActions()
    override var forcedVisibility: Boolean? = null
    var lastRenderMs: Long = -1L
    var lastResize: Pair<Int, Int>? = null

    override fun attachOverlay(overlay: AbstractOverlay) {
        this.overlay = overlay
    }
    override fun detachOverlay() {
        this.overlay = null
    }
    override fun syncWithTargetRender(frameTimestampMs: Long) {
        lastRenderMs = frameTimestampMs
    }
    override fun syncWithTargetResize(widthPx: Int, heightPx: Int) {
        lastResize = widthPx to heightPx
    }
    override fun updateState(transform: (OverlayState) -> OverlayState) {
        state = transform(state)
    }
}

private class OdcViewportFrameTargetComponent :
    Container("viewport-frame-target"),
    FramePresentTarget,
    ViewportSurfaceProvider {
    private val frameListeners = mutableListOf<(Long, Double) -> Unit>()
    private val viewportListeners = mutableListOf<(Int, Int) -> Unit>()
    override var presentedFrameCount: Long = 0L
    override var viewportWidth: Int = 800
    override var viewportHeight: Int = 600
    override var viewportExcludesScrollbars: Boolean = true

    override fun addBeforeFramePresentListener(listener: (frameIndex: Long, timestampMs: Double) -> Unit) {
        frameListeners.add(listener)
    }
    override fun removeBeforeFramePresentListener(listener: (frameIndex: Long, timestampMs: Double) -> Unit) {
        frameListeners.remove(listener)
    }
    override fun addViewportSizeListener(listener: (Int, Int) -> Unit): Disposable {
        viewportListeners.add(listener)
        return object : Disposable {
            override var isDisposed: Boolean = false
            override fun dispose() {
                isDisposed = true
                viewportListeners.remove(listener)
            }
        }
    }

    fun emitFrame(index: Long, timestampMs: Double) {
        presentedFrameCount = index
        frameListeners.toList().forEach { it(index, timestampMs) }
    }

    fun emitViewportResize(w: Int, h: Int) {
        viewportWidth = w
        viewportHeight = h
        viewportListeners.toList().forEach { it(w, h) }
    }
}

private class OdcFullscreenAndInsetOverlay(
    overlayId: String = "test-custom-overlay",
    autoHideSpec: AutoHideSpec = AutoHideSpec()
) : AbstractOverlay(overlayId, autoHideSpec), OverlayFullscreenTarget, OverlayTopBarInsetTarget, ResponsiveOverlayLayoutTarget {
    var lastFullscreen: Boolean? = null
    var lastInsetPx: Int = -1
    var lastStateUpdatedCount: Int = 0
    var lastLayoutMode: HybridOverlayLayoutMode? = null

    override fun onOverlayFullscreenChanged(isFullscreen: Boolean) {
        lastFullscreen = isFullscreen
    }
    override fun onWindowTitleBarInsetChanged(heightPx: Int) {
        lastInsetPx = heightPx
    }
    override fun onStateUpdated(state: OverlayState, actions: OverlayActions) {
        lastStateUpdatedCount++
    }
    override fun applyResponsiveLayoutMode(mode: HybridOverlayLayoutMode) {
        lastLayoutMode = mode
    }
}

private class OdcCompositeControl : Composite("odc-composite") {
    val innerChild: Container = Container("odc-composite-child")
    init {
        addCompositeChild(innerChild)
    }
}

@JestSuite
val overlayDeepCoverageSuite: JestSuiteNode = jestSuite("OverlayDeepCoverageTest") {
    var savedFactory: NativeFactory? = null

    beforeEach {
        savedFactory = GenericUI.activeFactory
        Animator.cancelAllAnimations()
        UiTimerScheduler.clearAllTimers()
        OverlayExtension.activeApplication = null
        OverlayExtension.defaultThemeColorHex = "#0d6efd"
        SystemThemeDetector.overrideDetectedTheme = null
    }

    afterEach {
        Animator.cancelAllAnimations()
        UiTimerScheduler.clearAllTimers()
        OverlayExtension.activeApplication = null
        OverlayExtension.defaultThemeColorHex = "#0d6efd"
        SystemThemeDetector.overrideDetectedTheme = null
        val prev = savedFactory
        if (prev != null) {
            GenericUI.initialize(prev)
        } else {
            GenericUI.activeFactory = null
        }
    }

    it("covers OverlayHost defaults, data models, AutoHideSpec, OverlayTimeFormatter, and OverlayExtension") {
        val host: OverlayHost = OdcMinimalOverlayHost()
        expect(host.persistentOverlayRoot).toBeNull()
        expect(host.fullscreenTarget).toBeNull()
        host.fullscreenTarget = Container("fs-ignore")
        expect(host.themeColorHex).toBe(OverlayExtension.defaultThemeColorHex)
        host.themeColorHex = "#123456"
        expect(host.windowTitleBarEnabled).toBe(false)
        host.windowTitleBarEnabled = true
        expect(host.windowTitleBarConfig.enabled).toBe(false)
        host.windowTitleBarConfig = OverlayWindowTitleBarConfig(enabled = true)
        expect(host.windowDragEnabled).toBe(false)
        host.windowDragEnabled = true
        expect(host.onWindowDragMove).toBeNull()
        host.onWindowDragMove = {}
        host.bindToFramePresentTarget(OdcViewportFrameTargetComponent())
        var primaryFired = 0
        host.updateActions { it.copy(onPrimaryAction = { primaryFired++ }) }
        host.actions.onPrimaryAction?.invoke()
        expect(primaryFired).toBe(1)

        var preFrameIndex = -1L
        val ov = Overlay(autoHideSpec = AutoHideSpec(timeoutMs = 1000, fadeDurationMs = 100, hideCursorWhenHidden = true))
        ov.onBeforeTargetFramePresentCallback = { idx, _ -> preFrameIndex = idx }
        host.attachOverlay(ov)
        host.dispatchBeforeTargetFramePresent(42L, 123.0)
        expect(preFrameIndex).toBe(42L)

        // OverlayState & OverlayActions facet & merge branches
        val fKey1 = OdcDummyFacetKey("k1")
        val fKey2 = OdcDummyFacetKey("k2")
        val s1 = OverlayState(title = "T1", subtitle = "S1", statusText = "St1", isLoading = true, isFullscreen = false)
            .withFacet(fKey1, "v1")
        val s2 = OverlayState().withFacet(fKey1, "v1-new").withFacet(fKey2, "v2")
        val mergedState = s1.mergeWith(s2)
        expect(mergedState.title).toBe("T1")
        expect(mergedState.subtitle).toBe("S1")
        expect(mergedState.statusText).toBe("St1")
        expect(mergedState.isLoading).toBe(true)
        expect(mergedState.getFacet(fKey1)).toBe("v1-new")
        expect(mergedState.getFacet(fKey2)).toBe("v2")
        expect(mergedState.withoutFacet(fKey1).getFacet(fKey1)).toBeNull()
        expect(OverlayState().withoutFacet(fKey1).facets.isEmpty()).toBe(true)
        expect(OverlayState().mergeWith(s1).title).toBe("T1")
        expect(s1.mergeWith(OverlayState()).title).toBe("T1")

        val aKey1 = OdcDummyActionFacetKey("ak1")
        val aKey2 = OdcDummyActionFacetKey("ak2")
        val a1 = OverlayActions(onPrimaryAction = {}, onSecondaryAction = {}, onToggleFullscreen = {}, onAction = { _, _ -> })
            .withFacet(aKey1, "a1")
        val a2 = OverlayActions().withFacet(aKey1, "a1-new").withFacet(aKey2, "a2")
        val mergedAct = a1.mergeWith(a2)
        expect(mergedAct.getFacet(aKey1)).toBe("a1-new")
        expect(mergedAct.getFacet(aKey2)).toBe("a2")
        expect(mergedAct.withoutFacet(aKey1).getFacet(aKey1)).toBeNull()
        expect(OverlayActions().withoutFacet(aKey1).facets.isEmpty()).toBe(true)
        expect(OverlayActions().mergeWith(a1).onPrimaryAction).toBeNotNull()
        expect(a1.mergeWith(OverlayActions()).onSecondaryAction).toBeNotNull()

        // OverlayTrackItem, OverlayButtonVariant, OverlayContext, AutoHideSpec
        val track = OverlayTrackItem(id = "t1", label = "English", language = "en", selected = true)
        expect(track.id).toBe("t1")
        expect(track.language).toBe("en")
        expect(track.selected).toBe(true)
        expect(OverlayButtonVariant.INNER_PILL.isBorderless).toBe(true)
        expect(OverlayButtonVariant.CENTER_PRIMARY.sizePx).toBe(64)
        expect(OverlayButtonVariant.CENTER_PRIMARY.cornerRadiusPx).toBe(32f)
        val spec = AutoHideSpec(timeoutMs = 1500, fadeDurationMs = 120, hideImmediatelyOnPointerLeave = true, instantHideOnTap = true, hideCursorWhenHidden = true)
        expect(spec.timeoutMs).toBe(1500)
        expect(spec.fadeDurationMs).toBe(120)
        expect(spec.hideCursorWhenHidden).toBe(true)
        val ctx = OverlayContext(host = host, themeColorHex = "  ")
        expect(ctx.effectiveThemeColorHex).toBe(OverlayExtension.defaultThemeColorHex)

        // OverlayTimeFormatter edge cases
        expect(OverlayTimeFormatter.formatSeconds(-5.0, forceHours = true)).toBe("0:00:00")
        expect(OverlayTimeFormatter.formatSeconds(Double.NaN, forceHours = false)).toBe("0:00")
        expect(OverlayTimeFormatter.formatPosition(Double.POSITIVE_INFINITY, 10.0)).toBe("0:00")
        expect(OverlayTimeFormatter.formatDuration(durationSec = Double.NaN)).toBe("--:--")
        expect(OverlayTimeFormatter.formatDuration(positionSec = 4000.0, durationSec = 90.0)).toBe("0:01:30")
        expect(OverlayTimeFormatter.formatPositionAndDuration(65.0, 130.0, " | ")).toBe("1:05 | 2:10")

        // OverlayExtension activeApplication & lifecycle hook & OverlayElementRegistry
        GenericUI.initialize(OdcFakeNativeFactory())
        val app = Application(title = "OverlayTestApp", initialThemeColor = "#ff00aa")
        OverlayExtension.activeApplication = app
        expect(OverlayExtension.effectiveDefaultThemeColorHex()).toBe("#ff00aa")
        app.setThemeColor("   ")
        expect(OverlayExtension.effectiveDefaultThemeColorHex()).toBe(OverlayExtension.defaultThemeColorHex)
        OverlayExtension.ensureStyleSheetRegistered()
        GenericUiExtensionRegistry.dispatchAppPrepared(app, GenericUiAppDescriptor(windowTitle = "OverlayTestApp"))

        val reg = OverlayElementRegistry()
        var blankThrew = false
        try {
            reg.register("   ", OverlayElementFactory { OverlayElement() })
        } catch (_: IllegalArgumentException) {
            blankThrew = true
        }
        expect(blankThrew).toBe(true)
        reg.register("badge", OverlayElementFactory { c -> OverlayElement(Container("b"), elementId = "b-${c.effectiveThemeColorHex}") })
        expect("badge" in reg).toBe(true)
        expect(reg.registeredTypeIds().contains("badge")).toBe(true)
        expect(reg.create("badge", ctx).elementId).toBe("b-#0d6efd")
        var missingThrew = false
        try {
            reg.create("missing", ctx)
        } catch (_: IllegalStateException) {
            missingThrew = true
        }
        expect(missingThrew).toBe(true)
        expect(reg.unregister("badge")).toBe(true)
        expect(reg.createOrNull("badge", ctx)).toBeNull()
        reg.clear()
        app.dispose()
    }

    it("covers AutoHideController, OverlayElement, FadingOverlay, and OverlayControlButtons") {
        val target = Container("ahc-target")
        val ahc = AutoHideController(
            spec = AutoHideSpec(delayMs = 500, fadeInMs = 0, fadeOutMs = 0, hideCursorWhenOverlayHidden = true),
            targetComponent = target
        )
        expect(ahc.delayMs).toBe(500)
        expect(ahc.fadeInMs).toBe(0)
        expect(ahc.fadeOutMs).toBe(0)
        ahc.setPinned("   ", true)
        expect(ahc.isPinned).toBe(false)
        ahc.setPinned("menu", true)
        expect(ahc.activePinReasons).toEqual(setOf("menu"))
        ahc.hideOverlay(instant = false)
        expect(ahc.isOverlayVisible).toBe(true)
        ahc.clearAllPins()
        ahc.hideOverlay(instant = false)
        expect(ahc.isOverlayVisible).toBe(false)
        expect(ahc.lastTransitionDurationMs).toBe(0)
        ahc.setPinned("reopen", true)
        expect(ahc.isOverlayVisible).toBe(true)
        ahc.forcedVisibility = true
        expect(target.hasClass(AutoHideController.KEEP_CURSOR_CLASS)).toBe(false)
        ahc.forcedVisibility = null
        ahc.clearAllPins()
        ahc.dispose()
        ahc.dispose()

        val el = OverlayElement(component = Container("el-c"), elementId = "el-1")
        expect(el.isVisible).toBe(true)
        el.isVisible = false
        expect(el.isVisible).toBe(false)
        el.onStateChanged(OverlayState(), OverlayActions())
        el.onTargetRenderFrame(10L, 100, 100)
        el.onTargetResize(100, 100)
        el.dispose()
        el.dispose()
        expect(el.isDisposed).toBe(true)

        val fading = FadingOverlay(overlayId = "fading-2", autoHideSpec = AutoHideSpec(delayMs = 800))
        expect(fading.overlayId).toBe("fading-2")
        fading.dispose()

        // OverlayControlButton & OverlayControlButtons
        val btn = OverlayControlButton(
            iconType = OverlayIconType.PLAY,
            variant = OverlayButtonVariant.CIRCLE_PILL,
            backdropFilter = OverlayControlButton.DEFAULT_FROSTED_BACKDROP_FILTER,
            tooltipText = "Play"
        )
        expect(btn.isFrosted).toBe(true)
        expect(btn.tooltipText).toBe("Play")
        btn.variant = OverlayButtonVariant.CENTER_PRIMARY
        expect(btn.getAttribute("data-overlay-role")).toBe("primary-center-action")
        btn.variant = OverlayButtonVariant.INNER_PILL
        expect(btn.getAttribute("data-overlay-role")).toBeNull()
        btn.accentColor = RgbaColor.RED
        expect(btn.getAttribute("data-accent-color")).toBe(RgbaColor.RED.toCssRgbaString())
        btn.iconType = null
        btn.applyFrostedGlassStyle()
        expect(btn.isFrosted).toBe(true)
        btn.clearFrostedGlassStyle()
        expect(btn.isFrosted).toBe(false)
        expect(OverlayControlButton.defaultFillColorFor(OverlayButtonVariant.INNER_PILL)).toBe(RgbaColor.TRANSPARENT)
        expect(OverlayControlButton.defaultBorderColorFor(OverlayButtonVariant.INNER_PILL)).toBe(RgbaColor.TRANSPARENT)
        expect(OverlayControlButton.defaultFillColorFor(OverlayButtonVariant.CENTER_SECONDARY)).toBe(OverlayControlButton.DEFAULT_CENTER_FILL_COLOR)

        var clicked = 0
        val playBtn = OverlayControlButtons.play(onClick = { clicked++ })
        playBtn.onClick?.invoke()
        expect(clicked).toBe(1)
        val pill = OverlayControlButtons.createControlsPill(
            role = null,
            backdropFilter = OverlayControlButton.DEFAULT_FROSTED_BACKDROP_FILTER,
            id = "pill-1"
        )
        expect(pill.hasClass("player-btn-frosted")).toBe(true)
        val timePill = OverlayControlButtons.createTimePill(
            backdropFilter = OverlayControlButton.DEFAULT_FROSTED_BACKDROP_FILTER,
            id = "tp-1"
        )
        expect(timePill.hasClass("player-btn-frosted")).toBe(true)

        val pp = OverlayPlayPauseButton(isPlaying = true)
        expect(pp.iconType).toBe(OverlayIconType.PAUSE)
        val fsBtn = OverlayFullscreenButton(isFullscreen = true)
        expect(fsBtn.iconType).toBe(OverlayIconType.FULLSCREEN_EXIT)
        fsBtn.onOverlayFullscreenChanged(false)
        expect(fsBtn.isFullscreen).toBe(false)
        expect(fsBtn.toggle()).toBe(true)
    }

    it("covers OverlayInputRouter and OverlayShortcutBinding across desktop, touch, edge taps, and isolation") {
        val binding = OverlayShortcutBinding(
            id = "space-toggle",
            key = " ",
            allowRepeat = false
        ) { _, actions -> actions.onPrimaryAction?.invoke() }
        expect(binding.matches(KeyEvent(key = " ", code = "Space", isRepeat = true))).toBe(false)
        expect(binding.matches(KeyEvent(key = " ", code = "Space", ctrlKey = true))).toBe(false)
        expect(binding.matches(KeyEvent(key = "spacebar", code = "Space"))).toBe(true)

        val ahc = AutoHideController(AutoHideSpec(delayMs = 1000))
        var surfaceClicks = 0
        var primaryActions = 0
        var doubleClicks = 0
        var dragMoves = 0
        val edgeEvents = mutableListOf<Pair<HorizontalEdge, Int>>()
        val chainEnded = mutableListOf<Pair<HorizontalEdge, Int>>()

        val router = OverlayInputRouter(
            autoHideController = ahc,
            clickDebounceMs = 50,
            isTouchPrimaryMode = false,
            initialShortcuts = listOf(binding),
            onSurfaceClick = { surfaceClicks++ },
            onSurfaceDoubleClick = { doubleClicks++ },
            onEdgeDoubleTap = { edge, count -> edgeEvents.add(edge to count) }
        )
        router.windowDragEnabledProvider = { true }
        router.onWindowDragMove = { dragMoves++ }
        router.edgeDoubleTapEnabled = true
        router.stageWidthProvider = { 1000f }
        router.onEdgeTapChainEnded = { edge, count -> chainEnded.add(edge to count) }
        expect(router.registeredShortcuts.size).toBe(1)

        // Keyboard shortcut ignored when text input focused, dispatched otherwise
        val state = OverlayState()
        val actions = OverlayActions(onPrimaryAction = { primaryActions++ })
        expect(router.handleKeyDown(KeyEvent(key = " ", code = "Space"), state, actions, isTextInputFocused = true)).toBe(false)
        expect(router.handleKeyDown(KeyEvent(key = " ", code = "Space"), state, actions, isTextInputFocused = false)).toBe(true)
        expect(primaryActions).toBe(1)
        expect(router.unregisterShortcut("space-toggle")).toBe(true)
        router.registerShortcut(binding)
        router.clearShortcuts()
        expect(router.registeredShortcuts.isEmpty()).toBe(true)

        // Desktop stage drag vs click suppression
        router.handlePointerDown(PointerEvent(x = 10f, y = 10f, screenX = 100f, screenY = 100f))
        router.handlePointerMove(PointerEvent(x = 12f, y = 12f, screenX = 120f, screenY = 100f))
        expect(dragMoves).toBe(1)
        router.handlePointerUp(PointerEvent(x = 12f, y = 12f))
        router.handlePointerClick(state, actions)
        UiTimerScheduler.advanceTimeBy(60)
        expect(surfaceClicks).toBe(0)

        // Normal debounced surface click & pointer enter/leave
        router.handlePointerEnter(PointerEvent())
        router.handlePointerLeave(PointerEvent())
        router.handlePointerClick({ state }, { actions })
        UiTimerScheduler.advanceTimeBy(60)
        expect(surfaceClicks).toBe(1)

        // Desktop double click -> onSurfaceDoubleClick, and fallback to onToggleFullscreen
        router.handlePointerDoubleClick({ state }, { actions })
        expect(doubleClicks).toBe(1)
        UiTimerScheduler.advanceTimeBy(1)
        router.handlePointerDown(PointerEvent(x = 10f, y = 10f, clickCount = 2))
        router.handlePointerUp(PointerEvent(x = 10f, y = 10f, clickCount = 2))
        router.onSurfaceDoubleClick = null
        var fsToggles = 0
        router.handlePointerDoubleClick(state, OverlayActions(onToggleFullscreen = { fsToggles++ }))
        expect(fsToggles).toBe(1)

        // Forced hidden blocks input unless allowInputWhenForcedHidden = true
        ahc.forcedVisibility = false
        router.handlePointerDown(PointerEvent(x = 5f, y = 5f))
        router.handlePointerClick(state, actions)
        expect(router.handleKeyDown(KeyEvent(key = " "), state, actions)).toBe(false)
        ahc.forcedVisibility = null

        // Isolated component wrapping including Composite children
        val comp = OdcCompositeControl()
        var innerClicks = 0
        comp.innerChild.onClick = { innerClicks++ }
        router.isolateInteractiveComponent(comp)
        router.isolateInteractiveComponent(comp)
        comp.innerChild.onPointerDown?.invoke(PointerEvent(x = 1f, y = 1f))
        comp.innerChild.onPointerMove?.invoke(PointerEvent(x = 2f, y = 2f))
        comp.innerChild.onPointerUp?.invoke(PointerEvent(x = 2f, y = 2f))
        comp.innerChild.onClick?.invoke()
        comp.innerChild.onDoubleClick?.invoke()
        expect(innerClicks).toBe(1)

        // bindToComponent & stage tap in desktop mode
        val stageComp = Container("stage-surface")
        router.bindToComponent(stageComp, { state }, { actions })
        router.bindStageSurface(stageComp, { state }, { actions })
        stageComp.onPointerDown?.invoke(PointerEvent(x = 50f, y = 50f))
        stageComp.onPointerMove?.invoke(PointerEvent(x = 50f, y = 50f))
        stageComp.onPointerUp?.invoke(PointerEvent(x = 50f, y = 50f))
        stageComp.onPointerEnter?.invoke(PointerEvent())
        stageComp.onPointerLeave?.invoke(PointerEvent())
        UiTimerScheduler.advanceTimeBy(5)
        router.handleStageTap(100f, 1000f, { state }, { actions })
        UiTimerScheduler.advanceTimeBy(60)
        expect(surfaceClicks).toBe(2)

        // Touch mode: center tap toggles visibility, edge double-tap triggers chain & continuation
        router.isTouchPrimaryMode = true
        router.handleStageTap(500f, 1000f, { state }, { actions })
        expect(ahc.isOverlayVisible).toBe(false)
        UiTimerScheduler.advanceTimeBy(5)
        router.handleStageTap(50f, 1000f, { state }, { actions }) // left edge tap 1
        UiTimerScheduler.advanceTimeBy(5)
        router.handleStageTap(50f, 1000f, { state }, { actions }) // left edge tap 2 -> double tap!
        UiTimerScheduler.advanceTimeBy(5)
        router.handleStageTap(50f, 1000f, { state }, { actions }) // left edge tap 3 -> continuation!
        UiTimerScheduler.advanceTimeBy(5)
        router.handleStageTap(950f, 1000f, { state }, { actions }) // switch to right edge ends left chain
        expect(edgeEvents).toEqual(listOf(HorizontalEdge.LEFT to 1, HorizontalEdge.LEFT to 2))
        expect(chainEnded).toEqual(listOf(HorizontalEdge.LEFT to 2))
        UiTimerScheduler.advanceTimeBy(300)

        router.dispose()
        router.dispose()
        ahc.dispose()
    }

    it("covers AbstractOverlay, OverlayHostBox, and HybridOverlayDifferenceController") {
        GenericUI.initialize(OdcFakeNativeFactory())

        val target = OdcViewportFrameTargetComponent().apply {
            style.width = CssLength.px(1000)
            style.height = CssLength.px(600)
        }
        val host = OverlayHostBox(content = target)
        expect(host.wrappedComponent === target).toBe(true)

        // DefaultWindowTitleBarOverlay via host windowDragEnabled / windowTitleBarEnabled without user overlay
        var hostDragCount = 0
        host.windowDragEnabled = true
        host.onWindowDragMove = { hostDragCount++ }
        expect(host.windowDragEnabled).toBe(true)
        host.onWindowDragMove?.invoke()
        expect(hostDragCount).toBe(1)
        host.windowTitleBarEnabled = true
        expect(host.windowTitleBarConfig.enabled).toBe(true)
        host.syncWithTargetRender(50L)
        host.syncWithTargetResize(800, 500)
        host.syncWithTargetResize(800, 500) // dedup

        // Attach custom overlay implementing OverlayFullscreenTarget & OverlayTopBarInsetTarget
        val overlay = OdcFullscreenAndInsetOverlay("custom-hud", AutoHideSpec(delayMs = 1000, hideCursorWhenOverlayHidden = true))
        var observedCount = 0
        val obsSub = overlay.addStateObserver { _, _ -> observedCount++ }
        var resizeObserved: Pair<Int, Int>? = null
        val resSub = overlay.addTargetResizeListener { w, h -> resizeObserved = w to h }

        val fsComp = Container("fs-child")
        val fsTargetObj = object : OverlayFullscreenTarget {
            var value: Boolean = false
            override fun onOverlayFullscreenChanged(isFullscreen: Boolean) { value = isFullscreen }
        }
        val fsReg = overlay.registerFullscreenTarget(fsTargetObj)
        val insetTargetObj = object : OverlayTopBarInsetTarget {
            var inset: Int = -1
            override fun onWindowTitleBarInsetChanged(heightPx: Int) { inset = heightPx }
        }
        val insetReg = overlay.registerTopBarInsetTarget(insetTargetObj)

        val elA = OverlayElement(Container("el-a"), LayerConstraint.fill(), "el-a")
        val elB = OverlayElement(Container("el-b"), LayerConstraint.fill(), "el-a")
        overlay.addElement(elA)
        overlay.addElement(elB) // replaces elA with same elementId
        expect(overlay.getElement("el-a") === elB).toBe(true)
        val addedCompEl = overlay.addElement(fsComp)
        overlay.addElement(fsComp, LayerConstraint.float(alignment = LayerAlignment.CENTER))
        expect(overlay.elements.contains(addedCompEl)).toBe(true)

        val persistentEl = OverlayElement(Container("p-el"), LayerConstraint.fill(), "p-1")
        overlay.addPersistentElement(persistentEl)
        host.attachOverlay(overlay)
        expect(overlay.getEffectiveLayerConstraint(persistentEl.component)).toBeNotNull()
        expect(host.persistentOverlayRoot.layers.contains(persistentEl.component)).toBe(true)

        // FramePresent & ViewportSurfaceProvider forwarding
        target.emitFrame(7L, 250.0)
        expect(overlay.lastFrameTimestampMs).toBe(250L)
        target.emitViewportResize(1100, 700)
        expect(resizeObserved).toEqual(1100 to 700)
        overlay.notifyTargetResize(-1, 10)
        overlay.onResize(1100, 700)
        overlay.onConfigurationChanged(WindowConfiguration(1100, 700))

        // Fullscreen delegation & propagation
        val explicitFsTarget = Container("explicit-fs")
        host.fullscreenTarget = explicitFsTarget
        explicitFsTarget.setFullscreen(true)
        expect(overlay.state.isFullscreen).toBe(true)
        expect(fsTargetObj.value).toBe(true)
        explicitFsTarget.setFullscreen(false)

        // Presentation mode attribute suppression & restore
        host.setAttribute("data-presentation-mode", "COMPACT_FLOATING")
        expect(host.forcedVisibility).toBe(false)
        host.setAttribute("data-presentation-mode", "STANDARD")
        expect(host.forcedVisibility).toBeNull()

        // Cursor hidden class when auto-hide hides overlay
        overlay.autoHideController.hideOverlay(instant = true)
        expect(host.hasClass("gui-overlay-cursor-hidden")).toBe(true)
        host.onPointerMove?.invoke(PointerEvent(x = 10f, y = 10f))
        expect(overlay.autoHideController.isOverlayVisible).toBe(true)

        // Host state/actions/theme propagation and setContent(null)
        host.themeColorHex = "#33aa55"
        expect(overlay.effectiveThemeColorHex).toBe("#33aa55")
        host.updateState { it.copy(title = "HostTitle") }
        host.state = host.state.copy(subtitle = "HostSub")
        host.actions = OverlayActions(onPrimaryAction = {})
        host.setContent(null)
        expect(host.contentComponent).toBeNull()

        // HybridOverlayDifferenceController transitions
        val diffCtrl = HybridOverlayDifferenceController(
            target = overlay,
            spec = HybridOverlayDifferenceSpec(),
            bindToTargetResize = true
        )
        expect(diffCtrl.evaluateMode(360, 640, backendTarget = BackendTarget.Android)).toBe(HybridOverlayLayoutMode.SMALL_MOBILE_PORTRAIT)
        expect(diffCtrl.evaluateMode(1280, 720, backendTarget = BackendTarget.Swing)).toBe(HybridOverlayLayoutMode.MEDIUM_LARGE)
        diffCtrl.updateForWindow(WindowConfiguration(380, 700, densityScale = 1.0f), backendTarget = BackendTarget.IOS)
        expect(diffCtrl.isCompactMode).toBe(true)
        diffCtrl.updateForSize(0, 0) // early return
        overlay.notifyTargetResize(1280, 720)
        expect(diffCtrl.currentMode).toBe(HybridOverlayLayoutMode.MEDIUM_LARGE)
        diffCtrl.setMode(HybridOverlayLayoutMode.SMALL_MOBILE_PORTRAIT, force = true)
        expect(diffCtrl.isCompactMode).toBe(true)
        diffCtrl.detach()

        // Cleanup elements & subscriptions
        overlay.removePersistentElement(persistentEl)
        expect(overlay.removeElement("el-a")).toBe(true)
        expect(overlay.removeElement("non-existent")).toBe(false)
        overlay.removeElement(fsComp)
        overlay.windowTitleBarEnabled = true
        overlay.clearElements()
        fsReg.dispose()
        insetReg.dispose()
        obsSub.dispose()
        obsSub.dispose()
        resSub.dispose()
        resSub.dispose()
        host.detachOverlay()
        host.dispose()
    }

    it("covers OverlayWindowTitleBar across macOS vibrancy, native controls, themes, accessories, and actions") {
        val factory = OdcFakeNativeFactory()
        GenericUI.initialize(factory)

        val macCaps = TitleCapabilities(
            isTitleBarRequired = true,
            supportsCustomTitleBar = true,
            supportsCustomComponents = true,
            supportsLeadingComponents = true,
            supportsCenterComponents = true,
            supportsTrailingComponents = true,
            prefersTranslucentCustomTitleBarBackdrop = true,
            usesNativeClientTitleBarControls = false,
            defaultControlsPlacement = TitleBarControlsPlacement.LEADING
        )
        var sysMoveCount = 0
        var minCount = 0
        var maxCount = 0
        var restoreCount = 0
        var closeCount = 0
        val win = object : Window(title = "Mac Player") {
            override val titleCapabilities: TitleCapabilities = macCaps
            override fun startSystemMove() { sysMoveCount++; super.startSystemMove() }
            override fun minimize() { minCount++; super.minimize() }
            override fun maximize() { maxCount++; super.maximize() }
            override fun restore() { restoreCount++; super.restore() }
            override fun close() { closeCount++; super.close() }
        }
        val bgContainer = Container("light-bg").apply {
            style.backgroundColor = RgbaColor(245, 245, 245, 255)
        }
        val host = OverlayHostBox(content = bgContainer).apply {
            windowTitleBarConfig = OverlayWindowTitleBarConfig(
                enabled = true,
                heightPx = 38,
                themeMode = ThemeMode.AUTO
            )
        }
        val overlay = YoutubePlayerOverlay()
        val nativeMacWin = object : Window(title = "NativeMac") {
            override val titleCapabilities: TitleCapabilities = macCaps.copy(usesNativeClientTitleBarControls = true)
        }
        try {
            host.attachOverlay(overlay)
            win.setContent(host)
            win.show(factory)

            val tb = overlay.windowTitleBar
            expect(tb.isWindowedTitleBarActive).toBe(true)
            expect(tb.effectiveHeightPx).toBe(38)
            expect(tb.resolvedControlsPlacement).toBe(TitleBarControlsPlacement.LEADING)
            expect(tb.resolvedEffectiveThemeMode).toBe(ThemeMode.LIGHT)
            expect(tb.hasClass("gui-overlay-titlebar-blurred")).toBe(true)
            expect(tb.hasClass("gui-overlay-titlebar-light")).toBe(true)

            // Hovering traffic-light controls reveals glyphs
            tb.controlsContainer.onPointerEnter?.invoke(PointerEvent())
            expect(tb.closeButton.text).toBe("×")
            tb.maximizeButton.onPointerEnter?.invoke(PointerEvent())
            tb.maximizeButton.onPointerLeave?.invoke(PointerEvent())
            tb.controlsContainer.onPointerLeave?.invoke(PointerEvent())

            // Accessories & isolated interactions
            val accLead = Container("lead-acc")
            val accTrail = Container("trail-acc")
            tb.addLeadingAccessory(accLead)
            tb.addTrailingAccessory(accTrail)
            accLead.onPointerDown?.invoke(PointerEvent())
            accLead.onPointerUp?.invoke(PointerEvent())
            accLead.onClick?.invoke()
            accLead.onDoubleClick?.invoke()
            tb.removeAccessory(accLead)
            tb.removeAccessory(accTrail)
            UiTimerScheduler.advanceTimeBy(1)

            // Titlebar pointer drag, double click maximize/restore, hover pin
            tb.onPointerEnter?.invoke(PointerEvent())
            expect(tb.getAttribute("data-native-titlebar-hover-pinned")).toBe("true")
            tb.onPointerDown?.invoke(PointerEvent(button = 0, clickCount = 1))
            expect(sysMoveCount).toBe(1)
            tb.onPointerUp?.invoke(PointerEvent())
            tb.onClick?.invoke()
            tb.onDoubleClick?.invoke()
            expect(maxCount).toBe(1)
            tb.onDoubleClick?.invoke()
            expect(restoreCount).toBe(1)
            tb.onPointerLeave?.invoke(PointerEvent())
            expect(tb.getAttribute("data-native-titlebar-hover-pinned")).toBe("false")

            // Button clicks (default minimize action; defer default close until end since Window.close() disposes win & host)
            tb.minimizeButton.onClick?.invoke()
            expect(minCount).toBe(1)

            // Custom callbacks
            var customClose = 0
            var customMin = 0
            var customMax = 0
            var customDrag = 0
            tb.onCloseAction = { customClose++ }
            tb.onMinimizeAction = { customMin++ }
            tb.onMaximizeRestoreAction = { customMax++ }
            tb.onDragMoveAction = { customDrag++ }
            tb.closeButton.onClick?.invoke()
            tb.minimizeButton.onClick?.invoke()
            tb.maximizeButton.onClick?.invoke()
            UiTimerScheduler.advanceTimeBy(1)
            tb.onPointerDown?.invoke(PointerEvent(button = 0, clickCount = 1))
            expect(customClose).toBe(1)
            expect(customMin).toBe(1)
            expect(customMax).toBe(1)
            expect(customDrag).toBe(1)

            // Native controls mode (hides custom buttons, keeps titleLabel visible when usesNativeClientTitleBarTitle == false, uses MACOS_NATIVE_HEIGHT_PX when height == default)
            tb.config = OverlayWindowTitleBarConfig(enabled = true)
            tb.bindWindow(nativeMacWin)
            expect(tb.effectiveHeightPx).toBe(OverlayWindowTitleBar.MACOS_NATIVE_HEIGHT_PX)
            expect(tb.closeButton.isVisible).toBe(false)
            expect(tb.titleLabel.isVisible).toBe(true)

            // YoutubePlayerOverlay branches: timeline placement, scrub preview, popovers, transport actions, responsive layout
            overlay.setTimelinePlacement(YoutubeTimelinePlacement.BELOW_CONTROLS)
            overlay.setTimelinePlacement(YoutubeTimelinePlacement.ABOVE_CONTROLS)
            overlay.showScrubPreview(0.5, "1:00")
            expect(overlay.seekHoverBubble.isVisible).toBe(true)
            overlay.hideScrubPreview()
            expect(overlay.seekHoverBubble.isVisible).toBe(false)
            overlay.setFormattedTime("1:00 / 2:00")
            overlay.setMediaPlaybackState(true)
            overlay.setFullscreenState(true)
            overlay.setLoadingState(true, "Buffering")
            overlay.setLoadingState(false)
            overlay.setSubtitleCueText("  Subtitle Line  ")
            expect(overlay.subtitleBanner.isVisible).toBe(true)
            overlay.addTopBadge(Container("badge-4k"))
            overlay.addTopRightAction(OverlayControlButtons.stop())
            overlay.addRightPillButton(OverlayControlButtons.next())
            overlay.setCenterTransportBackdropFilter(OverlayControlButton.DEFAULT_FROSTED_BACKDROP_FILTER)
            overlay.applyResponsiveLayoutMode(HybridOverlayLayoutMode.SMALL_MOBILE_PORTRAIT)
            overlay.applyResponsiveLayoutMode(HybridOverlayLayoutMode.MEDIUM_LARGE)
            overlay.notifyTargetResize(400, 700)

            var skipped = 0.0
            var stopped = 0
            overlay.updateActions(
                MediaOverlayActions.applyTo(
                    OverlayActions(),
                    MediaOverlayActions(
                        onPlayPause = {},
                        onSkipDeltaSec = { skipped += it },
                        onStop = { stopped++ },
                        onNext = {},
                        onPrevious = {}
                    )
                )
            )
            overlay.rewindButton.onClick?.invoke()
            overlay.fastForwardButton.onClick?.invoke()
            overlay.stopButton.onClick?.invoke()
            expect(skipped).toBe(0.0)
            expect(stopped).toBe(1)

            val popA = Container("pop-a")
            val popB = Container("pop-b")
            overlay.registerPopoverLayer("a", popA, initiallyOpen = true)
            overlay.registerPopoverLayer("b", popB, initiallyOpen = false)
            expect(overlay.isPopoverOpen("a")).toBe(true)
            expect(overlay.togglePopover("b")).toBe(true)
            expect(overlay.isPopoverOpen("a")).toBe(false)
            expect(overlay.inputRouter.handleKeyDown(KeyEvent(key = "Escape"), overlay.state, overlay.actions)).toBe(true)
            expect(overlay.isAnyPopoverOpen).toBe(false)
            expect(overlay.unregisterPopoverLayer("a")).toBe(true)
            expect(overlay.unregisterPopoverLayer("missing")).toBe(false)

            overlay.showHud(scheduleHide = false)
            overlay.hideHud(instant = true, hideCursor = false)
            expect(overlay.hasClass(AutoHideController.KEEP_CURSOR_CLASS)).toBe(true)
            overlay.notifyUserActivity()
            overlay.notifyPointerLeftStage()
            overlay.forcedVisibility = false

            // Default close action closes & disposes win + host at the end
            tb.onCloseAction = null
            tb.bindWindow(win)
            tb.closeButton.onClick?.invoke()
            expect(closeCount).toBe(1)
        } finally {
            host.dispose()
            win.dispose()
            nativeMacWin.dispose()
        }
    }

    it("bridges OverlayInputRouter shortcuts to KeyShortcutRegistry, suppresses via InputFocusManager, avoids double-triggering, and handles Youtube Escape popover vs fullscreen") {
        val factory = OdcFakeNativeFactory()
        GenericUI.initialize(factory)
        InputFocusManager.reset()

        val window = Window("Overlay Shortcut Registry")
        val overlay = YoutubePlayerOverlay()
        val host = OverlayHostBox(content = Container("stage"), initialOverlay = overlay)

        var playPauseCalls = 0
        var seekDelta = 0.0
        var volumePercentOut = -1
        var muteCalls = 0
        var fullscreenCalls = 0
        host.actions = MediaOverlayActions.applyTo(
            OverlayActions(onToggleFullscreen = {
                fullscreenCalls++
                window.setFullscreen(!window.isFullscreen())
            }),
            MediaOverlayActions(
                onPlayPause = { playPauseCalls++ },
                onSkipDeltaSec = { seekDelta += it },
                onVolumeChange = { volumePercentOut = it },
                onMuteToggle = { muteCalls++ }
            )
        )
        host.state = MediaOverlayState.applyTo(
            OverlayState(title = "Demo"),
            MediaOverlayState(positionSec = 20.0, durationSec = 100.0, volumePercent = 50)
        )
        window.setContent(host)
        window.show(factory)

        try {
            // MediaOverlayShortcuts synced onto overlay.shortcuts (KeyShortcutRegistry)
            expect(overlay.shortcuts.bindings().any { it.id == "play_pause_space" }).toBe(true)
            expect(overlay.shortcuts.bindings().any { it.id == "close_popovers_escape" }).toBe(true)

            // Hide HUD first to verify shortcut wakeup
            overlay.autoHideController.hideOverlay(instant = true)
            expect(overlay.autoHideController.isOverlayVisible).toBe(false)

            // Dispatch through Window.dispatchShortcutKeyDown + legacy triggerKeyDown on same event -> zero double-firing
            val spaceEvent = KeyEvent(key = " ", code = "Space")
            expect(window.dispatchShortcutKeyDown(spaceEvent)).toBe(true)
            expect(spaceEvent.isPropagationStopped).toBe(true)
            expect(spaceEvent.isDefaultPrevented).toBe(true)
            window.triggerKeyDown(spaceEvent)
            expect(playPauseCalls).toBe(1)
            expect(overlay.autoHideController.isOverlayVisible).toBe(true)

            // ArrowRight, ArrowUp, M, F via dispatchShortcutKeyDown
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = "ArrowRight"))).toBe(true)
            expect(seekDelta).toBe(overlay.config.skipDeltaSeconds)
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = "ArrowUp"))).toBe(true)
            expect(volumePercentOut).toBe(55)
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = "m"))).toBe(true)
            expect(muteCalls).toBe(1)

            // InputFocusManager text-input suppression blocks overlay shortcuts by default
            val token = Any()
            InputFocusManager.setEditableInputFocused(true, token)
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = " ", code = "Space"))).toBe(false)
            expect(overlay.inputRouter.handleKeyDown(KeyEvent(key = " ", code = "Space"), overlay.state, overlay.actions)).toBe(false)
            expect(playPauseCalls).toBe(1)
            InputFocusManager.setEditableInputFocused(false, token)

            // Enter fullscreen via 'f'
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = "f"))).toBe(true)
            expect(fullscreenCalls).toBe(1)
            expect(window.isFullscreen()).toBe(true)

            // Escape with open popover closes popover and consumes Escape without exiting fullscreen
            val settingsPopover = Container("settings-popover")
            overlay.registerPopoverLayer("settings", settingsPopover, initiallyOpen = true)
            expect(overlay.isAnyPopoverOpen).toBe(true)
            val escWithPopover = KeyEvent(key = "Escape")
            expect(window.dispatchShortcutKeyDown(escWithPopover)).toBe(true)
            expect(escWithPopover.isPropagationStopped).toBe(true)
            expect(escWithPopover.isDefaultPrevented).toBe(true)
            expect(overlay.isAnyPopoverOpen).toBe(false)
            expect(window.isFullscreen()).toBe(true)

            // Escape with NO popover open is NOT consumed by overlay so Window exits fullscreen cleanly
            val escNoPopover = KeyEvent(key = "Escape")
            expect(overlay.inputRouter.handleKeyDown(KeyEvent(key = "Escape"), overlay.state, overlay.actions)).toBe(false)
            expect(window.dispatchShortcutKeyDown(escNoPopover)).toBe(true)
            expect(window.isFullscreen()).toBe(false)

            // Unregistering and disposing cleans up KeyShortcutRegistry entries
            expect(overlay.inputRouter.unregisterShortcut("play_pause_space")).toBe(true)
            expect(overlay.shortcuts.bindings().any { it.id == "play_pause_space" }).toBe(false)
            overlay.inputRouter.clearShortcuts()
            expect(overlay.shortcuts.bindings().isEmpty()).toBe(true)
        } finally {
            InputFocusManager.reset()
            host.dispose()
            window.dispose()
        }
    }
}
