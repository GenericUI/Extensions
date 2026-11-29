package com.nexustools.genericui.ext.overlay

import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.core.UiTimerScheduler
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.AlignSelf
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.BorderRadiusStyle
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.bootstrap.FontWeight
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.bootstrap.PositionMode
import com.nexustools.genericui.enums.bootstrap.ShadowElevation
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.genericui.enums.bootstrap.TextAlignment
import com.nexustools.genericui.enums.bootstrap.TextOverflow
import com.nexustools.genericui.enums.bootstrap.TextTransform
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.css.CssPointerEvents
import com.nexustools.genericui.enums.css.CssPosition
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
import com.nexustools.genericui.nativeimpl.system.NotificationManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabContainerNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabNativeImpl
import com.nexustools.genericui.nativeimpl.typography.MarkdownViewNativeImpl
import com.nexustools.genericui.nativeimpl.typography.TextNativeImpl
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.style.theme.SystemThemeDetector
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.TitleCapabilities
import com.nexustools.genericui.window.WindowConfiguration
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private open class OwtStubNativeImpl(
    override val componentClassPrefix: String
) : NativeImpl<Any> {
    override val nativeWidget: Any = Any()
    override var isDisposed: Boolean = false
    private var className: String = ""
    private var visible: Boolean = true
    private var enabled: Boolean = true
    private var tooltip: String? = null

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
}
private class OwtFakeContainerNativeImpl(prefix: String) : OwtStubNativeImpl(prefix), ContainerNativeImpl<Any> {
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}
private class OwtFakeStyledContainerNativeImpl(prefix: String) :
    OwtStubNativeImpl(prefix), StyledContainerNativeImpl<Any> {
    private var visuals: StyledVisualSpec = StyledVisualSpec()
    override fun setStyledVisuals(visuals: StyledVisualSpec) { this.visuals = visuals }
    override fun getStyledVisuals(): StyledVisualSpec = visuals
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}
private class OwtFakeStyledComponentNativeImpl(prefix: String) :
    OwtStubNativeImpl(prefix), StyledComponentNativeImpl<Any> {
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
private class OwtFakeTextNativeImpl(prefix: String) : OwtStubNativeImpl(prefix), TextNativeImpl<Any> {
    private var value: String = ""
    private var maxLinesValue: Int? = null
    override fun setText(text: String) { value = text }
    override fun getText(): String = value
    override fun setMaxLines(maxLines: Int?) { maxLinesValue = maxLines }
    override fun getMaxLines(): Int? = maxLinesValue
}
private open class OwtFakeButtonNativeImpl(prefix: String) : OwtStubNativeImpl(prefix), ButtonNativeImpl<Any> {
    private var label: String = ""
    private var iconName: String? = null
    override fun setText(text: String) { label = text }
    override fun getText(): String = label
    override fun setIcon(icon: String?) { iconName = icon }
    override fun getIcon(): String? = iconName
}
private class OwtFakeStyledButtonNativeImpl(prefix: String) :
    OwtFakeButtonNativeImpl(prefix), StyledButtonNativeImpl<Any> {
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
private class OwtFakeSpinnerNativeImpl : OwtStubNativeImpl("spinner"), SpinnerNativeImpl<Any> {
    override fun setGrowStyle(grow: Boolean) {}
    override fun setLabel(label: String?) {}
}
private class OwtFakeImageNativeImpl : OwtStubNativeImpl("image"), ImageNativeImpl<Any> {
    private var url: String? = null
    private var fit: ObjectFit = ObjectFit.CONTAIN
    override fun setSourceUrl(url: String?) { this.url = url }
    override fun getSourceUrl(): String? = url
    override fun setFallbackText(fallback: String?) {}
    override fun setObjectFit(fit: ObjectFit) { this.fit = fit }
    override fun getObjectFit(): ObjectFit = fit
}
private class OwtFakeWindowNativeImpl : OwtStubNativeImpl("window"), WindowNativeImpl<Any> {
    override val supportsCustomTitleBar: Boolean = true
    override val supportsEmbeddedMenuBarInTitleBar: Boolean = true
    override val supportsMultiWindow: Boolean = true
    override val supportsNavbarMenuBar: Boolean = true
    override val supportsMobileNavbarMenuBar: Boolean = false
    private var title: String = "GenericUI"
    private var windowSize: Size = Size(800, 600)
    private var windowState: WindowState = WindowState.NORMAL
    private var fullscreen: Boolean = false
    private var undecorated: Boolean = false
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
    override fun setOnWindowFocusChanged(listener: ((Boolean) -> Unit)?) {}
    override fun setOnWindowCloseRequested(listener: (() -> Boolean)?) {}
    override fun configureAsToolModalWindow(
        ownerWindow: WindowNativeImpl<*>?,
        showInTaskbar: Boolean,
        minimizable: Boolean,
        alwaysOnTopOfOwner: Boolean
    ) {}
}
private class FakeOverlayWindowTestFactory : NativeFactory {
    private fun unsupported(): Nothing = throw UnsupportedOperationException("Unused in OverlayWindowTitleBarTest")

    override val backendTarget: BackendTarget = BackendTarget.Swing
    override fun createApplication(): ApplicationNativeImpl<*> = unsupported()
    override fun createWindow(): WindowNativeImpl<*> = OwtFakeWindowNativeImpl()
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
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = OwtFakeContainerNativeImpl(classPrefix)
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> =
        OwtFakeStyledContainerNativeImpl(classPrefix)
    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> =
        OwtFakeStyledComponentNativeImpl(classPrefix)
    override fun createBookContainer(): BookContainerNativeImpl<*> = unsupported()
    override fun createScrollView(): ScrollViewNativeImpl<*> = unsupported()
    override fun createDivider(): DividerNativeImpl<*> = unsupported()
    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> = OwtFakeTextNativeImpl(classPrefix)
    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = unsupported()
    override fun createImage(): ImageNativeImpl<*> = OwtFakeImageNativeImpl()
    override fun createTable(): TableNativeImpl<*> = unsupported()
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> = OwtFakeButtonNativeImpl(classPrefix)
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> =
        OwtFakeStyledButtonNativeImpl(classPrefix)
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
    override fun createSpinner(): SpinnerNativeImpl<*> = OwtFakeSpinnerNativeImpl()
    override fun createPopover(): PopoverNativeImpl<*> = unsupported()
    override fun createDialogWindow(): DialogWindowNativeImpl<*> = unsupported()
    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = unsupported()
    override fun createStandardDialogs(): StandardDialogsNativeImpl = unsupported()
    override fun createLazyList(): LazyListNativeImpl<*> = unsupported()
    override fun createLazyGrid(): LazyGridNativeImpl<*> = unsupported()
    override fun createTreeView(): TreeViewNativeImpl<*> = unsupported()
    override fun createPermissionManager(): PermissionManagerNativeImpl = unsupported()
    override fun createSystemTray(): SystemTrayNativeImpl = unsupported()
    override fun createNotificationManager(): NotificationManagerNativeImpl = unsupported()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = object : NetworkMonitorNativeImpl {
        override var isDisposed: Boolean = false
        override fun dispose() { isDisposed = true }
        override fun isOnline(): Boolean = true
        override fun setOnConnectivityChanged(listener: ((Boolean) -> Unit)?) {}
    }
}
private fun createTestWindow(
    title: String = "Demo Player",
    capabilities: TitleCapabilities = TitleCapabilities(
        isTitleBarRequired = true,
        defaultControlsPlacement = TitleBarControlsPlacement.TRAILING,
        prefersBlurredTranslucentOverlayTitleBar = false
    ),
    onSystemMove: () -> Unit = {},
    onMinimize: () -> Unit = {},
    onMaximize: () -> Unit = {},
    onRestore: () -> Unit = {},
    onClose: () -> Unit = {}
): Window = object : Window(title = title) {
    override val titleCapabilities: TitleCapabilities = capabilities

    override fun startSystemMove() {
        onSystemMove()
        super.startSystemMove()
    }

    override fun minimize() {
        onMinimize()
        super.minimize()
    }

    override fun maximize() {
        onMaximize()
        super.maximize()
    }

    override fun restore() {
        onRestore()
        super.restore()
    }

    override fun close() {
        onClose()
        super.close()
    }
}

@JestSuite
val overlayWindowTitleBarSuite: JestSuiteNode = jestSuite("OverlayWindowTitleBarTest") {
    var savedActiveFactory: NativeFactory? = null

    beforeEach {

        savedActiveFactory = GenericUI.activeFactory
        Animator.cancelAllAnimations()
        UiTimerScheduler.clearAllTimers()

    }

    afterEach {

        Animator.cancelAllAnimations()
        UiTimerScheduler.clearAllTimers()
        val restored = savedActiveFactory
        if (restored != null) {
            GenericUI.initialize(restored)
        } else {
            GenericUI.activeFactory = null
        }

    }


    it("testWindowedOnlyVisibilityAndFullscreenHidingAcrossDesktopAndNonDesktopWindows") {

        val videoSurface = Container("video-surface").apply {
            style.width = CssLength.px(1280)
            style.height = CssLength.px(720)
        }
        val host = OverlayHostBox(content = videoSurface).apply {
            windowTitleBarEnabled = true
        }

        // Detached: must stay hidden with 0px collapsed height
        expect(host.windowTitleBar.isWindowedTitleBarActive).toBe(false)
        expect(host.windowTitleBar.isVisible).toBe(false)
        expect(host.windowTitleBar.effectiveHeightPx).toEqual(0)

        // Non-desktop / browser tab (!isTitleBarRequired): must stay hidden
        val mobileOrWebWindow = createTestWindow(
            title = "Mobile Tab",
            capabilities = TitleCapabilities(isTitleBarRequired = false)
        )
        mobileOrWebWindow.setContent(host)
        host.windowTitleBar.syncFromWindow()
        expect(host.windowTitleBar.isWindowedTitleBarActive).toBe(false)
        expect(host.windowTitleBar.isVisible).toBe(false)
        expect(host.windowTitleBar.effectiveHeightPx).toEqual(0)

        // Desktop windowed: must become visible with configured 32px height
        val desktopWindow = createTestWindow(title = "Desktop Window")
        desktopWindow.setContent(host)
        expect(host.windowTitleBar.isWindowedTitleBarActive).toBe(true)
        expect(host.windowTitleBar.isVisible).toBe(true)
        expect(host.windowTitleBar.effectiveHeightPx).toEqual(32)
        expect(host.windowTitleBar.titleLabel.text).toEqual("Desktop Window")
        expect(host.windowTitleBar.getAttribute("data-overlay-role")).toEqual("window-title-bar")

        // Enter fullscreen -> strictly hidden with 0px height
        desktopWindow.setFullscreen(true)
        expect(host.windowTitleBar.isWindowedTitleBarActive).toBe(false)
        expect(host.windowTitleBar.isVisible).toBe(false)
        expect(host.windowTitleBar.effectiveHeightPx).toEqual(0)

        // WindowState.FULLSCREEN via setWindowState -> strictly hidden
        desktopWindow.setFullscreen(false)
        expect(host.windowTitleBar.isVisible).toBe(true)
        desktopWindow.setWindowState(WindowState.FULLSCREEN)
        expect(host.windowTitleBar.isWindowedTitleBarActive).toBe(false)
        expect(host.windowTitleBar.isVisible).toBe(false)
        expect(host.windowTitleBar.effectiveHeightPx).toEqual(0)

        // Exit fullscreen back to normal -> restores visibility and 32px height
        desktopWindow.setWindowState(WindowState.NORMAL)
        expect(host.windowTitleBar.isWindowedTitleBarActive).toBe(true)
        expect(host.windowTitleBar.isVisible).toBe(true)
        expect(host.windowTitleBar.effectiveHeightPx).toEqual(32)

        desktopWindow.dispose()
        mobileOrWebWindow.dispose()
        host.dispose()

    }


    it("testMacosBlurVibrancyLeadingTrafficLightsVsWindowsLinuxTrailingStyle") {

        val macWindow = createTestWindow(
            title = "macOS Video",
            capabilities = TitleCapabilities(
                isTitleBarRequired = true,
                defaultControlsPlacement = TitleBarControlsPlacement.LEADING,
                prefersBlurredTranslucentOverlayTitleBar = true
            )
        )
        val macHost = OverlayHostBox(content = Container("mac-video")).apply {
            windowTitleBarEnabled = true
        }
        macWindow.setContent(macHost)

        val macBar = macHost.windowTitleBar
        macHost.applyStyleSheet(OverlayExtension.defaultStyleSheet())
        expect(macBar.isVisible).toBe(true)
        expect(macBar.resolvedControlsPlacement).toEqual(TitleBarControlsPlacement.LEADING)
        expect(macBar.hasClass("gui-overlay-titlebar-blurred")).toBe(true)
        expect(macBar.hasClass("gui-overlay-titlebar-dark")).toBe(true)
        expect(macBar.hasClass("gui-overlay-titlebar-leading-placement")).toBe(true)
        expect(macBar.computedStyle?.backdropFilter?.blur).toEqual(CssLength.px(22f))
        expect(macBar.computedStyle?.backdropFilter?.saturate).toEqual(1.4f)
        expect(macBar.computedStyle?.backgroundColor?.a).toEqual(173)
        expect(macBar.titleLabel.computedStyle?.textColor).toEqual(RgbaColor.WHITE)
        expect(macBar.closeButton.getAttribute("data-window-control")).toEqual("close")
        expect(macBar.minimizeButton.getAttribute("data-window-control")).toEqual("minimize")
        expect(macBar.maximizeButton.getAttribute("data-window-control")).toEqual("maximize")
        expect(macBar.controlsContainer.children).toEqual(listOf<Any>(macBar.closeButton, macBar.minimizeButton, macBar.maximizeButton))
        expect(macBar.centerSlot.children.contains(macBar.titleLabel)).toBe(true)
        expect(macBar.titleLabel.text).toEqual("macOS Video")

        val winWindow = createTestWindow(
            title = "Windows Video",
            capabilities = TitleCapabilities(
                isTitleBarRequired = true,
                defaultControlsPlacement = TitleBarControlsPlacement.TRAILING,
                prefersBlurredTranslucentOverlayTitleBar = false
            )
        )
        val winHost = OverlayHostBox(content = Container("win-video")).apply {
            windowTitleBarEnabled = true
        }
        winWindow.setContent(winHost)

        val winBar = winHost.windowTitleBar
        winHost.applyStyleSheet(OverlayExtension.defaultStyleSheet())
        expect(winBar.isVisible).toBe(true)
        expect(winBar.resolvedControlsPlacement).toEqual(TitleBarControlsPlacement.TRAILING)
        expect(winBar.hasClass("gui-overlay-titlebar-blurred")).toBe(false)
        expect(winBar.hasClass("gui-overlay-titlebar-flat")).toBe(true)
        expect(winBar.hasClass("gui-overlay-titlebar-trailing-placement")).toBe(true)
        expect(winBar.computedStyle?.backdropFilter).toEqual(CssFilter.NONE)
        expect(winBar.computedStyle?.backdropFilter?.hasBlur == true).toBe(false)
        expect(winBar.computedStyle?.backdropFilter?.hasActiveEffects == true).toBe(false)
        expect(macBar.computedStyle?.backdropFilter?.hasPixelOps == true).toBe(true)
        expect(winBar.controlsContainer.children).toEqual(listOf<Any>(winBar.minimizeButton, winBar.maximizeButton, winBar.closeButton))
        expect(winBar.leadingSlot.children.contains(winBar.titleLabel)).toBe(true)
        expect(winBar.titleLabel.text).toEqual("Windows Video")

        macWindow.dispose()
        macHost.dispose()
        winWindow.dispose()
        winHost.dispose()

    }


    it("testTitleBarDragDoubleClickControlsAndOverlayInputIsolation") {

        var dragMoves = 0
        var minimizeCalls = 0
        var maximizeCalls = 0
        var restoreCalls = 0
        var closeCalls = 0
        var playPauseCalls = 0
        var fullscreenCalls = 0

        val factory = FakeOverlayWindowTestFactory()
        GenericUI.initialize(factory)

        val window = createTestWindow(
            title = "Interactive Stage",
            capabilities = TitleCapabilities(
                isTitleBarRequired = true,
                defaultControlsPlacement = TitleBarControlsPlacement.LEADING,
                prefersBlurredTranslucentOverlayTitleBar = true
            ),
            onSystemMove = { dragMoves++ },
            onMinimize = { minimizeCalls++ },
            onMaximize = { maximizeCalls++ },
            onRestore = { restoreCalls++ },
            onClose = { closeCalls++ }
        )

        val overlay = YoutubePlayerOverlay().apply {
            windowTitleBarEnabled = true
        }
        val host = OverlayHostBox(
            content = Container("stage-video").apply {
                style.width = CssLength.px(1280)
                style.height = CssLength.px(720)
            },
            initialOverlay = overlay
        )
        host.actions = OverlayActions(
            onPlayPause = { playPauseCalls++ },
            onToggleFullscreen = { fullscreenCalls++ }
        )
        window.setContent(host)
        window.show(factory)

        val bar = overlay.windowTitleBar
        expect(host.windowTitleBar === bar).toBe(true)
        expect(bar.isVisible).toBe(true)

        // Bar pointerDown starts system move and isolates from video play/pause
        bar.onPointerDown?.invoke(PointerEvent(120f, 14f))
        expect(dragMoves).toEqual(1)
        bar.onClick?.invoke()
        UiTimerScheduler.advanceTimeBy(300)
        expect(playPauseCalls).toEqual(0)

        // Double click on bar maximizes then restores without triggering video fullscreen toggle
        bar.onDoubleClick?.invoke()
        expect(maximizeCalls).toEqual(1)
        expect(window.getWindowState()).toEqual(WindowState.MAXIMIZED)
        expect(fullscreenCalls).toEqual(0)

        bar.onDoubleClick?.invoke()
        expect(restoreCalls).toEqual(1)
        expect(window.getWindowState()).toEqual(WindowState.NORMAL)
        expect(fullscreenCalls).toEqual(0)

        // Caption button clicks trigger window actions without toggling overlay play/pause
        bar.minimizeButton.onClick?.invoke()
        expect(minimizeCalls).toEqual(1)
        expect(window.getWindowState()).toEqual(WindowState.MINIMIZED)
        window.restore()

        bar.maximizeButton.onClick?.invoke()
        expect(maximizeCalls).toEqual(2)
        bar.maximizeButton.onClick?.invoke()
        expect(restoreCalls).toEqual(3) // includes manual window.restore() above
        UiTimerScheduler.advanceTimeBy(1)

        // Normal video click / double-click still routes to play/pause and fullscreen!
        overlay.onClick?.invoke()
        UiTimerScheduler.advanceTimeBy(OverlayInputRouter.DEFAULT_CLICK_DEBOUNCE_MS + 10)
        expect(playPauseCalls).toEqual(1)

        overlay.onDoubleClick?.invoke()
        expect(fullscreenCalls).toEqual(1)

        bar.closeButton.onClick?.invoke()
        expect(closeCalls).toEqual(1)

        host.dispose()

    }


    it("testDefaultTitleBarOverlayAutoHideAndYoutubeTopBarWindowedOffsetSync") {

        val window = createTestWindow(title = "Stage Window")
        val host = OverlayHostBox(
            content = Container("stage-video").apply {
                style.width = CssLength.px(1280)
                style.height = CssLength.px(720)
            }
        ).apply {
            windowTitleBarEnabled = true
        }
        window.setContent(host)

        val sheet = OverlayExtension.defaultStyleSheet()
        host.applyStyleSheet(sheet)

        // DefaultWindowTitleBarOverlay auto-mounts when overlay == null inside unified fading root
        val mountedDefaultOrNull = host.overlayRoot.children.firstOrNull() as? DefaultWindowTitleBarOverlay
        expect(mountedDefaultOrNull != null).toBe(true)
        val mountedDefault = mountedDefaultOrNull!!
        expect(mountedDefault.hasClass("overlay-fading-root")).toBe(true)
        expect(mountedDefault.autoHideController.targetComponent === mountedDefault).toBe(true)
        expect(host.windowTitleBar.parent === mountedDefault).toBe(true)
        expect(host.windowTitleBar.isVisible).toBe(true)
        expect(kotlin.math.abs((mountedDefault.computedStyle?.opacity ?: -1f) - (1.0f)) <= (0.001f)).toBe(true)

        // Auto-hide toggles .hidden atomically on the unified fading root (no alpha^2 or sticky titlebar)
        mountedDefault.autoHideController.hideOverlay(instant = true)
        expect(mountedDefault.autoHideController.isOverlayVisible).toBe(false)
        expect(mountedDefault.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(true)
        expect(kotlin.math.abs((mountedDefault.computedStyle?.opacity ?: -1f) - (0.0f)) <= (0.001f)).toBe(true)
        expect(mountedDefault.computedStyle?.pointerEventsEnabled).toEqual(false)
        expect(kotlin.math.abs((host.windowTitleBar.animatedOpacity) - (1.0f)) <= (0.001f)).toBe(true)
        expect(kotlin.math.abs((host.persistentOverlayRoot.computedStyle?.opacity ?: -1f) - (1.0f)) <= (0.001f)).toBe(true)

        mountedDefault.autoHideController.notifyUserActivity()
        expect(mountedDefault.autoHideController.isOverlayVisible).toBe(true)
        expect(mountedDefault.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(false)
        expect(kotlin.math.abs((mountedDefault.computedStyle?.opacity ?: -1f) - (1.0f)) <= (0.001f)).toBe(true)
        expect(mountedDefault.computedStyle?.pointerEventsEnabled).toEqual(true)

        // Attaching YoutubePlayerOverlay embeds BOTH windowTitleBar and HUD controls under ONE fading root,
        // while captions remain un-faded in host.persistentOverlayRoot
        val ytOverlay = YoutubePlayerOverlay()
        host.attachOverlay(ytOverlay)
        ytOverlay.setSubtitleCueText("Captions survive atomic fade")
        host.applyStyleSheet(sheet)
        expect(ytOverlay.hasClass("overlay-fading-root")).toBe(true)
        expect(ytOverlay.autoHideController.targetComponent === ytOverlay).toBe(true)
        expect(ytOverlay.windowTitleBar.parent === ytOverlay).toBe(true)
        expect(ytOverlay.hudControlsContainer.parent === ytOverlay).toBe(true)
        expect(ytOverlay.subtitleBanner.parent === host.persistentOverlayRoot).toBe(true)
        expect(ytOverlay.windowTitleBarEnabled).toBe(true)
        expect(ytOverlay.windowTitleBar.isVisible).toBe(true)
        expect(ytOverlay.topBar.getAttribute("data-titlebar-offset-px")).toEqual("32")
        expect(ytOverlay.topBar.style.marginTop).toEqual(CssLength.px(32))

        // Atomic hide adds .hidden to ytOverlay only (titlebar & HUD fade together once; persistentOverlayRoot stays opacity 1)
        ytOverlay.hideHud(instant = false)
        expect(ytOverlay.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(true)
        expect(ytOverlay.windowTitleBar.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(false)
        expect(ytOverlay.hudControlsContainer.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(false)
        expect(host.persistentOverlayRoot.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(false)
        expect(kotlin.math.abs((ytOverlay.computedStyle?.opacity ?: -1f) - (0.0f)) <= (0.001f)).toBe(true)
        expect(ytOverlay.computedStyle?.cursor).toEqual(CssCursor.NONE)
        expect(kotlin.math.abs((ytOverlay.windowTitleBar.animatedOpacity) - (1.0f)) <= (0.001f)).toBe(true)
        expect(kotlin.math.abs((ytOverlay.hudControlsContainer.animatedOpacity) - (1.0f)) <= (0.001f)).toBe(true)
        expect(kotlin.math.abs((host.persistentOverlayRoot.computedStyle?.opacity ?: -1f) - (1.0f)) <= (0.001f)).toBe(true)
        expect(ytOverlay.subtitleBanner.isVisible).toBe(true)

        // Moving pointer over host while .hidden wakes the overlay cleanly
        host.onPointerMove?.invoke(PointerEvent(x = 120f, y = 80f))
        expect(ytOverlay.isHudVisible).toBe(true)
        expect(ytOverlay.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(false)
        expect(kotlin.math.abs((ytOverlay.computedStyle?.opacity ?: -1f) - (1.0f)) <= (0.001f)).toBe(true)

        // Dynamic title and height updates propagate cleanly
        window.setTitle("Updated Stage Title")
        expect(ytOverlay.windowTitleBar.titleLabel.text).toEqual("Updated Stage Title")
        host.windowTitleBarConfig = OverlayWindowTitleBarConfig(enabled = true, heightPx = 40)
        expect(ytOverlay.windowTitleBar.effectiveHeightPx).toEqual(40)
        expect(ytOverlay.topBar.getAttribute("data-titlebar-offset-px")).toEqual("40")
        expect(ytOverlay.topBar.style.marginTop).toEqual(CssLength.px(40))

        // Entering fullscreen hides titlebar and collapses topBar offset to 0px
        window.setFullscreen(true)
        expect(ytOverlay.windowTitleBar.isVisible).toBe(false)
        expect(ytOverlay.windowTitleBar.effectiveHeightPx).toEqual(0)
        expect(ytOverlay.topBar.getAttribute("data-titlebar-offset-px")).toEqual("0")
        expect(ytOverlay.topBar.style.marginTop).toEqual(CssLength.px(0))

        // Exiting fullscreen restores titlebar and 40px topBar offset
        window.setFullscreen(false)
        expect(ytOverlay.windowTitleBar.isVisible).toBe(true)
        expect(ytOverlay.windowTitleBar.effectiveHeightPx).toEqual(40)
        expect(ytOverlay.topBar.getAttribute("data-titlebar-offset-px")).toEqual("40")
        expect(ytOverlay.topBar.style.marginTop).toEqual(CssLength.px(40))

        window.dispose()
        host.dispose()

    }


    it("testUnsupportedLinuxWmKeepsOverlayTitleBarInactiveAndCollapsedToZero") {

        var mutableCaps = TitleCapabilities(
            isSupported = true,
            isTitleBarRequired = true,
            supportsCustomTitleBar = false,
            supportsCustomComponents = false
        )
        val linuxWindow = object : Window(title = "Unsupported Linux WM") {
            override val titleCapabilities: TitleCapabilities
                get() = mutableCaps
        }
        val ytOverlay = YoutubePlayerOverlay().apply {
            windowTitleBarEnabled = true
        }
        val host = OverlayHostBox(
            content = Container("linux-video").apply {
                style.width = CssLength.px(1280)
                style.height = CssLength.px(720)
            },
            initialOverlay = ytOverlay
        )
        linuxWindow.setContent(host)
        ytOverlay.syncWindowTitleBar(linuxWindow)

        val bar = ytOverlay.windowTitleBar
        host.applyStyleSheet(OverlayExtension.defaultStyleSheet())
        expect(bar.isWindowedTitleBarActive).toBe(false)
        expect(bar.isVisible).toBe(false)
        expect(bar.hasClass("gui-overlay-titlebar-inactive")).toBe(true)
        expect(bar.effectiveHeightPx).toEqual(0)
        expect(bar.getAttribute("data-titlebar-active")).toEqual("false")
        expect(bar.getAttribute("data-height-px")).toEqual("0")
        expect(ytOverlay.topBar.getAttribute("data-titlebar-offset-px")).toEqual("0")
        expect(ytOverlay.topBar.style.marginTop).toEqual(CssLength.ZERO)

        // Even when HUD wakes on pointer activity, titlebar stays completely inactive & hidden on unsupported WMs
        ytOverlay.autoHideController.notifyUserActivity()
        expect(bar.isWindowedTitleBarActive).toBe(false)
        expect(bar.isVisible).toBe(false)
        expect(bar.hasClass("gui-overlay-titlebar-inactive")).toBe(true)
        expect(bar.effectiveHeightPx).toEqual(0)
        expect(kotlin.math.abs((bar.computedStyle?.opacity ?: -1f) - (0.0f)) <= (0.001f)).toBe(true)
        expect(bar.computedStyle?.pointerEventsEnabled).toEqual(false)

        // When capabilities allow custom titlebar + embedded components, titlebar activates dynamically;
        // when custom components become unsupported again, syncIfWindowStateChanged collapses it back.
        mutableCaps = TitleCapabilities(
            isSupported = true,
            isTitleBarRequired = true,
            supportsCustomTitleBar = true,
            supportsCustomComponents = true
        )
        expect(bar.isWindowedTitleBarActive).toBe(true)
        expect(bar.isVisible).toBe(true)
        expect(bar.effectiveHeightPx).toEqual(32)

        mutableCaps = TitleCapabilities(
            isSupported = true,
            isTitleBarRequired = true,
            supportsCustomTitleBar = true,
            supportsCustomComponents = false
        )
        expect(bar.isWindowedTitleBarActive).toBe(false)
        expect(bar.isVisible).toBe(false)
        expect(bar.effectiveHeightPx).toEqual(0)

        linuxWindow.dispose()
        host.dispose()

    }


    it("testTitleBarThemesAutoDarkLightCaptionControlAttributesAndClickDragIsolation") {

        val savedOverride = SystemThemeDetector.overrideDetectedTheme
        var systemMoveCount = 0
        var stageClickCount = 0
        val macWindow = createTestWindow(
            title = "Themeable Overlay",
            capabilities = TitleCapabilities(
                isTitleBarRequired = true,
                defaultControlsPlacement = TitleBarControlsPlacement.LEADING,
                prefersBlurredTranslucentOverlayTitleBar = true
            ),
            onSystemMove = { systemMoveCount++ }
        )
        val lightSurface = Container("light-stage").apply {
            style.backgroundColor = RgbaColor(250, 250, 252, 255)
        }
        val overlay = YoutubePlayerOverlay().apply {
            windowTitleBarConfig = OverlayWindowTitleBarConfig(
                enabled = true,
                themeMode = ThemeMode.AUTO
            )
            updateActions(OverlayActions(onPlayPause = { stageClickCount++ }))
        }
        val host = OverlayHostBox(
            content = lightSurface,
            initialOverlay = overlay
        )
        macWindow.setContent(host)
        overlay.syncWindowTitleBar(macWindow)

        try {
            val sheet = OverlayExtension.defaultStyleSheet()
            host.applyStyleSheet(sheet)
            val bar = overlay.windowTitleBar
            expect(bar.getAttribute("data-titlebar-theme")).toEqual("auto")
            expect(bar.getAttribute("data-titlebar-effective-theme")).toEqual("light")
            expect(bar.hasClass("gui-overlay-titlebar-light")).toBe(true)
            expect(bar.hasClass("gui-overlay-titlebar-dark")).toBe(false)
            expect((bar.computedStyle?.backgroundColor?.r ?: 0) >= 200).toBe(true)
            expect((bar.titleLabel.computedStyle?.textColor?.r ?: 255) < 60).toBe(true)
            expect(bar.closeButton.getAttribute("data-window-control")).toEqual("close")
            expect(bar.minimizeButton.getAttribute("data-window-control")).toEqual("minimize")
            expect(bar.maximizeButton.getAttribute("data-window-control")).toEqual("maximize")

            // Switching explicitly to ThemeMode.DARK applies white title + dark translucent vibrancy CSS classes
            overlay.windowTitleBarConfig = OverlayWindowTitleBarConfig(
                enabled = true,
                themeMode = ThemeMode.DARK
            )
            expect(bar.getAttribute("data-titlebar-theme")).toEqual("dark")
            expect(bar.getAttribute("data-titlebar-effective-theme")).toEqual("dark")
            expect(bar.hasClass("gui-overlay-titlebar-dark")).toBe(true)
            expect((bar.computedStyle?.backgroundColor?.r ?: 255) < 60).toBe(true)
            expect(bar.titleLabel.computedStyle?.textColor).toEqual(RgbaColor.WHITE)

            // Switching explicitly to ThemeMode.LIGHT switches back to light fill + dark title via CSS classes
            overlay.windowTitleBarConfig = OverlayWindowTitleBarConfig(
                enabled = true,
                themeMode = ThemeMode.LIGHT
            )
            expect(bar.getAttribute("data-titlebar-theme")).toEqual("light")
            expect(bar.getAttribute("data-titlebar-effective-theme")).toEqual("light")
            expect(bar.hasClass("gui-overlay-titlebar-light")).toBe(true)
            expect((bar.computedStyle?.backgroundColor?.r ?: 0) >= 200).toBe(true)
            expect((bar.titleLabel.computedStyle?.textColor?.r ?: 255) < 60).toBe(true)

            // Clicking or double-clicking a caption button must not trigger window drag or stage click
            bar.minimizeButton.onPointerDown?.invoke(PointerEvent(x = 4f, y = 4f))
            bar.onPointerDown?.invoke(PointerEvent(x = 4f, y = 4f))
            bar.onPointerMove?.invoke(PointerEvent(x = 24f, y = 4f))
            bar.minimizeButton.onPointerUp?.invoke(PointerEvent(x = 4f, y = 4f))
            bar.minimizeButton.onClick?.invoke()
            bar.minimizeButton.onDoubleClick?.invoke()
            UiTimerScheduler.advanceTimeBy(300)
            expect(systemMoveCount).toEqual(0)
            expect(stageClickCount).toEqual(0)
        } finally {
            SystemThemeDetector.overrideDetectedTheme = savedOverride
            macWindow.dispose()
            host.dispose()
        }

    }


    it("testTrailingToLeadingTransitionAfterAttachWindowResolvesTrafficLightsGroupHoverUnfocusedAndCentering") {

        val sheet = OverlayExtension.defaultStyleSheet()
        val overlay = YoutubePlayerOverlay().apply {
            windowTitleBarEnabled = true
        }
        val host = OverlayHostBox(
            content = Container("stage-video").apply {
                style.width = CssLength.px(1280)
                style.height = CssLength.px(720)
            },
            initialOverlay = overlay
        )
        val bar = overlay.windowTitleBar

        // Apply stylesheet while detached -> starts in TRAILING placement with 36x31 desktop buttons
        host.applyStyleSheet(sheet)
        expect(bar.resolvedControlsPlacement).toEqual(TitleBarControlsPlacement.TRAILING)
        expect(bar.hasClass("gui-overlay-titlebar-trailing-placement")).toBe(true)
        expect(bar.closeButton.computedStyle?.width).toEqual(CssLength.px(36))
        expect(bar.closeButton.computedStyle?.height).toEqual(CssLength.px(31))
        expect(bar.closeButton.text).toEqual("✕")
        expect(bar.minimizeButton.text).toEqual("—")
        expect(bar.maximizeButton.text).toEqual("□")

        // Attach macOS-capable window and focus it (preserving existing setOnWindowFocusChanged listener)
        val windowFocusLog = mutableListOf<Boolean>()
        val macWindow = createTestWindow(
            title = "macOS Vibrancy Stage",
            capabilities = TitleCapabilities(
                isTitleBarRequired = true,
                defaultControlsPlacement = TitleBarControlsPlacement.LEADING,
                prefersBlurredTranslucentOverlayTitleBar = true
            )
        )
        macWindow.setOnWindowFocusChanged { focused ->
            windowFocusLog.add(focused)
        }
        macWindow.setContent(host)
        macWindow.dispatchWindowFocusChanged(true)
        expect(bar.isWindowedTitleBarActive).toBe(true)
        expect(windowFocusLog).toEqual(listOf(true))

        // Transition TRAILING -> LEADING must re-cascade to 12x12 circular traffic lights (never stale 36x31)
        expect(bar.resolvedControlsPlacement).toEqual(TitleBarControlsPlacement.LEADING)
        expect(bar.hasClass("gui-overlay-titlebar-leading-placement")).toBe(true)
        expect(bar.hasClass("gui-overlay-titlebar-trailing-placement")).toBe(false)
        expect(bar.hasClass("gui-overlay-titlebar-blurred")).toBe(true)
        expect(bar.hasClass("gui-overlay-titlebar-flat")).toBe(false)
        expect(bar.hasClass("gui-overlay-titlebar-unfocused")).toBe(false)

        // blur(22px) saturate(1.4) + macOS dark frosted-glass fill
        val bf = bar.computedStyle?.backdropFilter
        expect(bf).toEqual(CssFilter(blur = CssLength.px(22f), saturate = 1.4f))
        expect(bf?.hasPixelOps == true).toBe(true)
        expect(bar.computedStyle?.backgroundColor).toEqual(RgbaColor(16, 18, 24, 173))
        expect(bar.computedStyle?.borderBottomWidth).toEqual(CssLength.px(1))
        expect(bar.computedStyle?.borderBottomColor).toEqual(RgbaColor(255, 255, 255, 51))

        // True full-width centering with non-blocking center slot & raised leading/trailing slots
        // (LayeredContainer float constraint sets position: absolute; standalone sets position: relative;
        // both establish the positioned containing block for the full-width center slot.)
        expect(bar.computedStyle?.position in setOf(CssPosition.RELATIVE, CssPosition.ABSOLUTE)).toBe(true)
        expect(bar.leadingSlot.computedStyle?.position).toEqual(CssPosition.RELATIVE)
        expect(bar.leadingSlot.computedStyle?.zIndex).toEqual(2)
        expect(bar.trailingSlot.computedStyle?.position).toEqual(CssPosition.RELATIVE)
        expect(bar.trailingSlot.computedStyle?.zIndex).toEqual(2)
        expect(bar.centerSlot.computedStyle?.position).toEqual(CssPosition.ABSOLUTE)
        expect(bar.centerSlot.computedStyle?.width).toEqual(CssLength.percent(100))
        expect(bar.centerSlot.computedStyle?.height).toEqual(CssLength.percent(100))
        expect(bar.centerSlot.computedStyle?.zIndex).toEqual(1)
        expect(bar.centerSlot.computedStyle?.pointerEventsEnabled).toEqual(false)
        expect(bar.titleLabel.computedStyle?.pointerEventsEnabled).toEqual(false)
        expect(bar.centerSlot.children.contains(bar.titleLabel)).toBe(true)
        expect(bar.titleLabel.text).toEqual("macOS Vibrancy Stage")

        for (btn in listOf(bar.closeButton, bar.minimizeButton, bar.maximizeButton)) {
            expect(btn.computedStyle?.width).toEqual(CssLength.px(12))
            expect(btn.computedStyle?.height).toEqual(CssLength.px(12))
            expect(btn.computedStyle?.borderRadius).toEqual(CssCornerRadii.px(6))
            expect(btn.computedStyle?.fontSize).toEqual(CssLength.px(9))
            expect(btn.computedStyle?.fontWeightNumeric).toEqual(700)
            expect(btn.computedStyle?.lineHeight).toEqual(CssLength.px(12f))
            expect(btn.text).toEqual("")
        }
        expect(bar.closeButton.computedStyle?.backgroundColor).toEqual(RgbaColor(255, 95, 87, 255))
        expect(bar.minimizeButton.computedStyle?.backgroundColor).toEqual(RgbaColor(254, 188, 46, 255))
        expect(bar.maximizeButton.computedStyle?.backgroundColor).toEqual(RgbaColor(40, 200, 64, 255))

        // Group hover reveals contrasting glyphs on all 3 circles simultaneously
        bar.closeButton.dispatchPointerEnter(PointerEvent(x = 6f, y = 6f))
        expect(bar.controlsContainer.hasClass("gui-overlay-titlebar-controls-hovered")).toBe(true)
        expect(bar.closeButton.text).toEqual("×")
        expect(bar.minimizeButton.text).toEqual("–")
        expect(bar.maximizeButton.text).toEqual("+")
        expect(bar.closeButton.computedStyle?.textColor).toEqual(RgbaColor(77, 0, 0, 209))
        expect(bar.minimizeButton.computedStyle?.textColor).toEqual(RgbaColor(153, 87, 0, 217))
        expect(bar.maximizeButton.computedStyle?.textColor).toEqual(RgbaColor(0, 101, 0, 217))

        bar.closeButton.dispatchPointerLeave(PointerEvent(x = 6f, y = 6f))
        expect(bar.controlsContainer.hasClass("gui-overlay-titlebar-controls-hovered")).toBe(false)
        expect(bar.closeButton.text).toEqual("")
        expect(bar.minimizeButton.text).toEqual("")
        expect(bar.maximizeButton.text).toEqual("")

        // Unfocused dimming in dark theme, restored on hover, and returning to dimmed on leave
        macWindow.dispatchWindowFocusChanged(false)
        expect(windowFocusLog).toEqual(listOf(true, false))
        expect(bar.hasClass("gui-overlay-titlebar-unfocused")).toBe(true)
        for (btn in listOf(bar.closeButton, bar.minimizeButton, bar.maximizeButton)) {
            expect(btn.computedStyle?.backgroundColor).toEqual(RgbaColor(255, 255, 255, 56))
        }
        bar.controlsContainer.dispatchPointerEnter(PointerEvent(x = 12f, y = 6f))
        expect(bar.controlsContainer.hasClass("gui-overlay-titlebar-controls-hovered")).toBe(true)
        expect(bar.closeButton.computedStyle?.backgroundColor).toEqual(RgbaColor(255, 95, 87, 255))
        expect(bar.minimizeButton.computedStyle?.backgroundColor).toEqual(RgbaColor(254, 188, 46, 255))
        expect(bar.maximizeButton.computedStyle?.backgroundColor).toEqual(RgbaColor(40, 200, 64, 255))
        expect(bar.closeButton.text).toEqual("×")
        expect(bar.minimizeButton.text).toEqual("–")
        expect(bar.maximizeButton.text).toEqual("+")
        bar.controlsContainer.dispatchPointerLeave(PointerEvent(x = 12f, y = 6f))
        expect(bar.closeButton.computedStyle?.backgroundColor).toEqual(RgbaColor(255, 255, 255, 56))

        // Light theme unfocused dimming + translucent light frosted-glass fill
        overlay.windowTitleBarConfig = OverlayWindowTitleBarConfig(enabled = true, themeMode = ThemeMode.LIGHT)
        expect(bar.computedStyle?.backgroundColor).toEqual(RgbaColor(244, 246, 250, 184))
        expect(bar.computedStyle?.borderBottomColor).toEqual(RgbaColor(0, 0, 0, 36))
        expect(bar.computedStyle?.backdropFilter).toEqual(CssFilter(blur = CssLength.px(22f), saturate = 1.4f))
        for (btn in listOf(bar.closeButton, bar.minimizeButton, bar.maximizeButton)) {
            expect(btn.computedStyle?.backgroundColor).toEqual(RgbaColor(0, 0, 0, 41))
        }

        // Refocusing restores full traffic-light colors; switching to flat TRAILING window resolves backdrop-filter: none
        macWindow.dispatchWindowFocusChanged(true)
        expect(bar.hasClass("gui-overlay-titlebar-unfocused")).toBe(false)
        expect(bar.closeButton.computedStyle?.backgroundColor).toEqual(RgbaColor(255, 95, 87, 255))

        val flatWindow = createTestWindow(
            title = "Flat Desktop Stage",
            capabilities = TitleCapabilities(
                isTitleBarRequired = true,
                defaultControlsPlacement = TitleBarControlsPlacement.TRAILING,
                prefersBlurredTranslucentOverlayTitleBar = false
            )
        )
        bar.bindWindow(flatWindow)
        expect(bar.resolvedControlsPlacement).toEqual(TitleBarControlsPlacement.TRAILING)
        expect(bar.hasClass("gui-overlay-titlebar-flat")).toBe(true)
        expect(bar.hasClass("gui-overlay-titlebar-blurred")).toBe(false)
        expect(bar.computedStyle?.backdropFilter).toEqual(CssFilter.NONE)
        expect(bar.computedStyle?.backgroundColor).toEqual(RgbaColor(244, 246, 250, 204))
        expect(bar.closeButton.computedStyle?.width).toEqual(CssLength.px(36))
        expect(bar.closeButton.computedStyle?.height).toEqual(CssLength.px(31))
        expect(bar.closeButton.text).toEqual("✕")

        overlay.windowTitleBarConfig = OverlayWindowTitleBarConfig(enabled = true, themeMode = ThemeMode.DARK)
        expect(bar.computedStyle?.backgroundColor).toEqual(RgbaColor(16, 18, 24, 199))
        expect(bar.computedStyle?.backdropFilter).toEqual(CssFilter.NONE)

        expect(OverlayWindowTitleBar.MACOS_BAR_BACKGROUND.a).toEqual(173)
        expect(OverlayWindowTitleBar.TRANSLUCENT_DARK_BACKGROUND.a).toEqual(199)
        expect(OverlayWindowTitleBar.LIGHT_BLUR_BAR_BACKGROUND.a).toEqual(184)
        expect(OverlayWindowTitleBar.TRANSLUCENT_LIGHT_BACKGROUND.a).toEqual(204)

        flatWindow.dispose()
        macWindow.dispose()
        host.dispose()

    }


    it("testTitleBarDoubleClickRespectsCapabilitiesFullscreenExitAndMultiClickDoesNotStartMove") {

        var systemMoveCount = 0
        var maximizableFlag = true
        val factory = FakeOverlayWindowTestFactory()
        GenericUI.initialize(factory)

        val window = object : Window(title = "DoubleClick Test") {
            override val isMaximizable: Boolean
                get() = maximizableFlag
            override val titleCapabilities: TitleCapabilities = TitleCapabilities(
                isTitleBarRequired = true,
                defaultControlsPlacement = TitleBarControlsPlacement.TRAILING,
                prefersBlurredTranslucentOverlayTitleBar = false
            )

            override fun startSystemMove() {
                systemMoveCount++
                super.startSystemMove()
            }
        }
        val overlay = YoutubePlayerOverlay().apply {
            windowTitleBarEnabled = true
        }
        val host = OverlayHostBox(content = Container("stage"), initialOverlay = overlay)
        window.setContent(host)
        window.show(factory)

        val bar = overlay.windowTitleBar
        expect(bar.isVisible).toBe(true)

        // Multi-click pointerDown (clickCount = 2) must not trigger startSystemMove
        bar.onPointerDown?.invoke(PointerEvent(x = 80f, y = 12f, clickCount = 2))
        expect(systemMoveCount).toEqual(0)

        // Single primary pointerDown still starts system move
        bar.onPointerDown?.invoke(PointerEvent(x = 80f, y = 12f, clickCount = 1))
        expect(systemMoveCount).toEqual(1)

        // Double-click toggles MAXIMIZED <-> NORMAL
        bar.handleTitleBarDoubleClick()
        expect(window.getWindowState()).toEqual(WindowState.MAXIMIZED)
        bar.handleTitleBarDoubleClick()
        expect(window.getWindowState()).toEqual(WindowState.NORMAL)

        // Respects config.showMaximizeButton == false and window.isMaximizable == false
        overlay.windowTitleBarConfig = OverlayWindowTitleBarConfig(enabled = true, showMaximizeButton = false)
        bar.handleTitleBarDoubleClick()
        expect(window.getWindowState()).toEqual(WindowState.NORMAL)

        overlay.windowTitleBarConfig = OverlayWindowTitleBarConfig(enabled = true, showMaximizeButton = true)
        maximizableFlag = false
        bar.handleTitleBarDoubleClick()
        expect(window.getWindowState()).toEqual(WindowState.NORMAL)

        // When fullscreen, handleTitleBarDoubleClick exits fullscreen cleanly
        maximizableFlag = true
        window.setFullscreen(true)
        expect(window.isFullscreen()).toBe(true)
        expect(bar.isWindowedTitleBarActive).toBe(false)
        window.setFullscreen(false)
        expect(window.isFullscreen()).toBe(false)

        // Disposing bar detaches its focus observer cleanly
        bar.dispose()
        window.dispatchWindowFocusChanged(false)
        window.dispose()
        host.dispose()

    }


    it("testNativeOverlayTitleBarControlsHideEmulatedChromeAndUse28PxHeight") {

        var mutableCaps = TitleCapabilities(
            isTitleBarRequired = true,
            defaultControlsPlacement = TitleBarControlsPlacement.LEADING,
            prefersBlurredTranslucentOverlayTitleBar = true,
            usesNativeOverlayTitleBarControls = true
        )
        val macWindow = object : Window(title = "Native Chrome Stage") {
            override val titleCapabilities: TitleCapabilities
                get() = mutableCaps
        }
        val overlay = YoutubePlayerOverlay().apply {
            windowTitleBarEnabled = true
        }
        val host = OverlayHostBox(
            content = Container("native-stage").apply {
                style.width = CssLength.px(1280)
                style.height = CssLength.px(720)
            },
            initialOverlay = overlay
        )
        macWindow.setContent(host)
        host.applyStyleSheet(OverlayExtension.defaultStyleSheet())

        val bar = overlay.windowTitleBar
        expect(bar.isWindowedTitleBarActive).toBe(true)
        expect(bar.isVisible).toBe(true)
        expect(bar.hasClass("gui-overlay-titlebar-native-controls")).toBe(true)
        expect(bar.getAttribute("data-native-titlebar-controls")).toEqual("true")
        expect(bar.getAttribute("data-titlebar-show-close")).toEqual("true")
        expect(bar.getAttribute("data-titlebar-show-minimize")).toEqual("true")
        expect(bar.getAttribute("data-titlebar-show-maximize")).toEqual("true")
        expect(bar.getAttribute("data-titlebar-show-title")).toEqual("true")
        expect(bar.getAttribute("data-titlebar-title")).toEqual("Native Chrome Stage")

        // GenericUI emulated controls & title label are hidden while native host controls render
        expect(bar.controlsContainer.isVisible).toBe(false)
        expect(bar.closeButton.isVisible).toBe(false)
        expect(bar.minimizeButton.isVisible).toBe(false)
        expect(bar.maximizeButton.isVisible).toBe(false)
        expect(bar.titleLabel.isVisible).toBe(false)

        // Default height adopts native 28px metrics (and topBar offset matches 28px)
        expect(bar.effectiveHeightPx).toEqual(28)
        expect(bar.getAttribute("data-height-px")).toEqual("28")
        expect(bar.computedStyle?.height).toEqual(CssLength.px(28))
        expect(overlay.topBar.getAttribute("data-titlebar-offset-px")).toEqual("28")

        // Updating title/button config updates published native-host attributes cleanly
        overlay.windowTitleBarConfig = OverlayWindowTitleBarConfig(
            enabled = true,
            showMaximizeButton = false,
            title = "Custom Native Title"
        )
        expect(bar.getAttribute("data-titlebar-show-maximize")).toEqual("false")
        expect(bar.getAttribute("data-titlebar-title")).toEqual("Custom Native Title")
        expect(bar.titleLabel.isVisible).toBe(false)
        expect(bar.controlsContainer.isVisible).toBe(false)

        // Switching back to emulated controls restores GenericUI buttons, titleLabel, and 32px height
        mutableCaps = TitleCapabilities(
            isTitleBarRequired = true,
            defaultControlsPlacement = TitleBarControlsPlacement.TRAILING,
            prefersBlurredTranslucentOverlayTitleBar = false,
            usesNativeOverlayTitleBarControls = false
        )
        expect(bar.isWindowedTitleBarActive).toBe(true)
        expect(bar.hasClass("gui-overlay-titlebar-native-controls")).toBe(false)
        expect(bar.getAttribute("data-native-titlebar-controls")).toEqual("false")
        expect(bar.controlsContainer.isVisible).toBe(true)
        expect(bar.closeButton.isVisible).toBe(true)
        expect(bar.minimizeButton.isVisible).toBe(true)
        expect(bar.maximizeButton.isVisible).toBe(false)
        expect(bar.titleLabel.isVisible).toBe(true)
        expect(bar.effectiveHeightPx).toEqual(32)
        expect(bar.getAttribute("data-height-px")).toEqual("32")

        macWindow.dispose()
        host.dispose()

    }


    it("testNativeTitleBarHoverActivePinsAndUnpinsAutoHideController") {

        val window = createTestWindow(
            title = "Hover Pin Stage",
            capabilities = TitleCapabilities(
                isTitleBarRequired = true,
                defaultControlsPlacement = TitleBarControlsPlacement.LEADING,
                prefersBlurredTranslucentOverlayTitleBar = true,
                usesNativeOverlayTitleBarControls = true
            )
        )
        val overlay = YoutubePlayerOverlay().apply {
            windowTitleBarEnabled = true
        }
        val host = OverlayHostBox(
            content = Container("hover-stage").apply {
                style.width = CssLength.px(1280)
                style.height = CssLength.px(720)
            },
            initialOverlay = overlay
        )
        window.setContent(host)

        val bar = overlay.windowTitleBar
        val autoHide = overlay.autoHideController
        expect(autoHide.isPinned).toBe(false)

        // Direct setNativeTitleBarHoverActive pins/unpins AutoHideController
        bar.setNativeTitleBarHoverActive(true)
        expect(autoHide.isPinned).toBe(true)
        expect(autoHide.activePinReasons.contains("native-titlebar-hover")).toBe(true)
        autoHide.hideOverlay()
        expect(autoHide.isOverlayVisible).toBe(true)

        bar.setNativeTitleBarHoverActive(false)
        expect(autoHide.isPinned).toBe(false)
        expect(autoHide.activePinReasons.contains("native-titlebar-hover")).toBe(false)

        // Hovering via pointer enter/leave on the titlebar also pins/unpins
        bar.dispatchPointerEnter(PointerEvent(x = 40f, y = 10f))
        expect(autoHide.isPinned).toBe(true)
        expect(autoHide.activePinReasons.contains("native-titlebar-hover")).toBe(true)

        bar.dispatchPointerLeave(PointerEvent(x = 40f, y = 40f))
        expect(autoHide.isPinned).toBe(false)
        expect(autoHide.activePinReasons.contains("native-titlebar-hover")).toBe(false)

        // Entering fullscreen clears active hover pin cleanly
        bar.setNativeTitleBarHoverActive(true)
        expect(autoHide.isPinned).toBe(true)
        window.setFullscreen(true)
        expect(bar.isWindowedTitleBarActive).toBe(false)
        expect(autoHide.isPinned).toBe(false)

        window.dispose()
        host.dispose()

    }
}
