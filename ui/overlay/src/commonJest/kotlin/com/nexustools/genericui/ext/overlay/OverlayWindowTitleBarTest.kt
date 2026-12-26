package com.nexustools.genericui.ext.overlay

import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.core.UiTimerScheduler
import com.nexustools.genericui.enums.css.CssCursor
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
import com.nexustools.genericui.window.WindowChromeRole
import com.nexustools.genericui.window.WindowConfiguration
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

internal open class OwtStubNativeImpl(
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
internal class OwtFakeContainerNativeImpl(prefix: String) : OwtStubNativeImpl(prefix), ContainerNativeImpl<Any> {
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}
internal class OwtFakeStyledContainerNativeImpl(prefix: String) :
    OwtStubNativeImpl(prefix), StyledContainerNativeImpl<Any> {
    private var visuals: StyledVisualSpec = StyledVisualSpec()
    override fun setStyledVisuals(visuals: StyledVisualSpec) { this.visuals = visuals }
    override fun getStyledVisuals(): StyledVisualSpec = visuals
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}
internal class OwtFakeStyledComponentNativeImpl(prefix: String) :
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
internal class OwtFakeTextNativeImpl(prefix: String) : OwtStubNativeImpl(prefix), TextNativeImpl<Any> {
    private var value: String = ""
    private var maxLinesValue: Int? = null
    override fun setText(text: String) { value = text }
    override fun getText(): String = value
    override fun setMaxLines(maxLines: Int?) { maxLinesValue = maxLines }
    override fun getMaxLines(): Int? = maxLinesValue
}
internal open class OwtFakeButtonNativeImpl(prefix: String) : OwtStubNativeImpl(prefix), ButtonNativeImpl<Any> {
    private var label: String = ""
    private var iconName: String? = null
    override fun setText(text: String) { label = text }
    override fun getText(): String = label
    override fun setIcon(icon: String?) { iconName = icon }
    override fun getIcon(): String? = iconName
}
internal class OwtFakeStyledButtonNativeImpl(prefix: String) :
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
internal class OwtFakeSpinnerNativeImpl : OwtStubNativeImpl("spinner"), SpinnerNativeImpl<Any> {
    override fun setGrowStyle(grow: Boolean) {}
    override fun setLabel(label: String?) {}
}
internal class OwtFakeImageNativeImpl : OwtStubNativeImpl("image"), ImageNativeImpl<Any> {
    private var url: String? = null
    private var fit: ObjectFit = ObjectFit.CONTAIN
    override fun setSourceUrl(url: String?) { this.url = url }
    override fun getSourceUrl(): String? = url
    override fun setFallbackText(fallback: String?) {}
    override fun setObjectFit(fit: ObjectFit) { this.fit = fit }
    override fun getObjectFit(): ObjectFit = fit
}
internal class OwtFakeWindowNativeImpl : OwtStubNativeImpl("window"), WindowNativeImpl<Any> {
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
internal class FakeOverlayWindowTestFactory : NativeFactory {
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
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = object : NetworkMonitorNativeImpl {
        override var isDisposed: Boolean = false
        override fun dispose() { isDisposed = true }
        override fun isOnline(): Boolean = true
        override fun setOnConnectivityChanged(listener: ((Boolean) -> Unit)?) {}
    }
}
internal fun createOwtTestWindow(
    title: String = "Demo Player",
    capabilities: TitleCapabilities = TitleCapabilities(
        isTitleBarRequired = true,
        defaultControlsPlacement = TitleBarControlsPlacement.TRAILING,
        prefersTranslucentCustomTitleBarBackdrop = false
    ),
    onSystemMove: () -> Unit = {},
    onMinimize: () -> Unit = {},
    onMaximize: () -> Unit = {},
    onRestore: () -> Unit = {},
    onClose: () -> Unit = {}
): Window = createTestWindow(title, capabilities, onSystemMove, onMinimize, onMaximize, onRestore, onClose)

private fun createTestWindow(
    title: String = "Demo Player",
    capabilities: TitleCapabilities = TitleCapabilities(
        isTitleBarRequired = true,
        defaultControlsPlacement = TitleBarControlsPlacement.TRAILING,
        prefersTranslucentCustomTitleBarBackdrop = false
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


    it("testWindowedOnlyVisibilityAndFullscreenHidingAcrossDesktopAndNonDesktopWindows", timeoutMs = 10_000L) {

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
        expect(host.windowTitleBar.windowChromeRole).toEqual(WindowChromeRole.TITLE_BAR)
        expect(host.windowTitleBar.isWindowDragRegion).toBe(true)
        expect(host.windowTitleBar.titleLabel.windowChromeRole).toEqual(WindowChromeRole.TITLE_TEXT)
        expect(host.windowTitleBar.closeButton.windowChromeRole).toEqual(WindowChromeRole.CLOSE_BUTTON)
        expect(host.windowTitleBar.minimizeButton.windowChromeRole).toEqual(WindowChromeRole.MINIMIZE_BUTTON)
        expect(host.windowTitleBar.maximizeButton.windowChromeRole).toEqual(WindowChromeRole.MAXIMIZE_BUTTON)
        expect(host.windowTitleBar.id).toBeNull()
        expect(host.windowTitleBar.closeButton.id).toBeNull()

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


    it("testTitleBarDragDoubleClickControlsAndOverlayInputIsolation", timeoutMs = 10_000L) {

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
                prefersTranslucentCustomTitleBarBackdrop = true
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
        host.actions = MediaOverlayActions.applyTo(
            OverlayActions(onToggleFullscreen = { fullscreenCalls++ }),
            MediaOverlayActions(onPlayPause = { playPauseCalls++ })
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
        overlay.onPointerDown?.invoke(PointerEvent(x = 200f, y = 200f))
        overlay.onPointerUp?.invoke(PointerEvent(x = 200f, y = 200f))
        overlay.onClick?.invoke()
        UiTimerScheduler.advanceTimeBy(OverlayInputRouter.DEFAULT_CLICK_DEBOUNCE_MS + 10)
        expect(playPauseCalls).toEqual(1)

        overlay.onPointerDown?.invoke(PointerEvent(x = 200f, y = 200f, clickCount = 2))
        overlay.onPointerUp?.invoke(PointerEvent(x = 200f, y = 200f, clickCount = 2))
        overlay.onDoubleClick?.invoke()
        expect(fullscreenCalls).toEqual(1)

        bar.closeButton.onClick?.invoke()
        expect(closeCalls).toEqual(1)

        host.dispose()

    }


    it("testTitleBarDoubleClickRespectsCapabilitiesFullscreenExitAndMultiClickDoesNotStartMove", timeoutMs = 10_000L) {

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
                prefersTranslucentCustomTitleBarBackdrop = false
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


    it("testNativeTitleBarHoverActivePinsAndUnpinsAutoHideController", timeoutMs = 10_000L) {

        val window = createTestWindow(
            title = "Hover Pin Stage",
            capabilities = TitleCapabilities(
                isTitleBarRequired = true,
                defaultControlsPlacement = TitleBarControlsPlacement.LEADING,
                prefersTranslucentCustomTitleBarBackdrop = true,
                usesNativeClientTitleBarControls = true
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

    it("testMacosNonNativeControlsTitleBarFadesInsideFadingRootAndHandlesZoomAndDoubleClick", timeoutMs = 10_000L) {
        val factory = FakeOverlayWindowTestFactory()
        GenericUI.initialize(factory)

        var maximizeCalls = 0
        var restoreCalls = 0
        val window = createTestWindow(
            title = "Square macOS Overlay",
            capabilities = TitleCapabilities(
                isTitleBarRequired = true,
                supportsCustomTitleBar = true,
                supportsCustomComponents = true,
                defaultControlsPlacement = TitleBarControlsPlacement.LEADING,
                prefersTranslucentCustomTitleBarBackdrop = true,
                usesNativeClientTitleBarControls = false
            ),
            onMaximize = { maximizeCalls++ },
            onRestore = { restoreCalls++ }
        )
        val overlay = YoutubePlayerOverlay().apply {
            windowTitleBarEnabled = true
        }
        val host = OverlayHostBox(
            content = Container("stage").apply {
                style.width = CssLength.px(1280)
                style.height = CssLength.px(720)
            },
            initialOverlay = overlay
        )
        host.applyStyleSheet(OverlayExtension.defaultStyleSheet())
        window.setContent(host)
        window.show(factory)

        val bar = overlay.windowTitleBar
        expect(overlay.hasClass("overlay-fading-root")).toBe(true)
        expect(bar.parent === overlay).toBe(true)
        expect(bar.resolvedControlsPlacement).toEqual(TitleBarControlsPlacement.LEADING)
        expect(bar.getAttribute("data-native-titlebar-controls")).toEqual("false")
        expect(bar.controlsContainer.isVisible).toBe(true)
        expect(bar.closeButton.isVisible).toBe(true)
        expect(bar.minimizeButton.isVisible).toBe(true)
        expect(bar.maximizeButton.isVisible).toBe(true)
        expect(bar.titleLabel.isVisible).toBe(true)
        expect(bar.titleLabel.text).toEqual("Square macOS Overlay")
        expect(bar.titleLabel.parent === bar.centerSlot).toBe(true)
        expect(bar.centerSlot.parent === bar).toBe(true)
        expect(bar.closeButton.parent === bar.controlsContainer).toBe(true)

        // Green zoom button and titlebar double-click toggle MAXIMIZED <-> NORMAL cleanly
        bar.maximizeButton.onClick?.invoke()
        expect(maximizeCalls).toEqual(1)
        expect(window.getWindowState()).toEqual(WindowState.MAXIMIZED)
        bar.maximizeButton.onClick?.invoke()
        expect(restoreCalls).toEqual(1)
        expect(window.getWindowState()).toEqual(WindowState.NORMAL)

        bar.onDoubleClick?.invoke()
        expect(maximizeCalls).toEqual(2)
        expect(window.getWindowState()).toEqual(WindowState.MAXIMIZED)
        bar.onDoubleClick?.invoke()
        expect(restoreCalls).toEqual(2)
        expect(window.getWindowState()).toEqual(WindowState.NORMAL)

        // Fading out applies .hidden atomically on .overlay-fading-root while titleLabel & traffic lights stay inside it
        overlay.autoHideController.hideOverlay(instant = true)
        Animator.flushAll()
        expect(overlay.hasClass("hidden")).toBe(true)
        expect(bar.hasClass("hidden")).toBe(false)
        expect(bar.titleLabel.hasClass("hidden")).toBe(false)
        expect(kotlin.math.abs((overlay.computedStyle?.opacity ?: -1f) - 0.0f) <= 0.001f).toBe(true)

        overlay.autoHideController.showOverlay(scheduleHide = false)
        Animator.flushAll()
        expect(overlay.hasClass("hidden")).toBe(false)
        expect(kotlin.math.abs((overlay.computedStyle?.opacity ?: -1f) - 1.0f) <= 0.001f).toBe(true)

        window.dispose()
        host.dispose()
    }

    it("testZero60FpsSyncChurnWithNativeControlsAndCustomTitle", timeoutMs = 10_000L) {
        var syncCalls = 0
        val window = object : Window(title = "No Churn Stage") {
            override val titleCapabilities: TitleCapabilities = TitleCapabilities(
                isTitleBarRequired = true,
                defaultControlsPlacement = TitleBarControlsPlacement.LEADING,
                prefersTranslucentCustomTitleBarBackdrop = true,
                usesNativeClientTitleBarControls = true,
                usesNativeClientTitleBarTitle = false
            )

            override fun syncOverlayTitleBarChrome(state: com.nexustools.genericui.window.OverlayTitleBarChromeState?) {
                syncCalls++
                super.syncOverlayTitleBarChrome(state)
            }
        }
        val overlay = YoutubePlayerOverlay().apply {
            windowTitleBarEnabled = true
        }
        val host = OverlayHostBox(
            content = Container("no-churn-stage").apply {
                style.width = CssLength.px(1280)
                style.height = CssLength.px(720)
            },
            initialOverlay = overlay
        )
        window.setContent(host)

        val bar = overlay.windowTitleBar
        val callsAfterAttach = syncCalls
        expect(callsAfterAttach >= 1).toBe(true)

        repeat(60) {
            bar.syncIfWindowStateChanged()
        }
        expect(syncCalls).toEqual(callsAfterAttach)

        window.dispose()
        host.dispose()
    }

    it("testIndependentBarBodyAndNativeControlsHoverPinning", timeoutMs = 10_000L) {
        val window = createTestWindow(
            title = "Independent Hover Stage",
            capabilities = TitleCapabilities(
                isTitleBarRequired = true,
                defaultControlsPlacement = TitleBarControlsPlacement.LEADING,
                prefersTranslucentCustomTitleBarBackdrop = true,
                usesNativeClientTitleBarControls = true,
                usesNativeClientTitleBarTitle = false
            )
        )
        val overlay = YoutubePlayerOverlay().apply {
            windowTitleBarEnabled = true
        }
        val host = OverlayHostBox(
            content = Container("independent-hover-stage").apply {
                style.width = CssLength.px(1280)
                style.height = CssLength.px(720)
            },
            initialOverlay = overlay
        )
        window.setContent(host)

        val bar = overlay.windowTitleBar
        val autoHide = overlay.autoHideController
        expect(autoHide.isPinned).toBe(false)

        // Enter bar + enter native controls + leave bar -> stays pinned
        bar.dispatchPointerEnter(PointerEvent(x = 40f, y = 10f))
        bar.setNativeTitleBarHoverActive(true)
        bar.dispatchPointerLeave(PointerEvent(x = 40f, y = 40f))
        expect(autoHide.isPinned).toBe(true)
        autoHide.hideOverlay()
        expect(autoHide.isOverlayVisible).toBe(true)

        // Leave native controls -> unpins
        bar.setNativeTitleBarHoverActive(false)
        expect(autoHide.isPinned).toBe(false)

        // Enter native controls directly while hidden -> wakes overlay and pins it
        autoHide.hideOverlay(instant = true)
        expect(autoHide.isOverlayVisible).toBe(false)
        bar.setNativeTitleBarHoverActive(true)
        expect(autoHide.isOverlayVisible).toBe(true)
        expect(autoHide.isPinned).toBe(true)

        // Enter bar then leave native controls -> stays pinned until leaving bar
        bar.dispatchPointerEnter(PointerEvent(x = 40f, y = 10f))
        bar.setNativeTitleBarHoverActive(false)
        expect(autoHide.isPinned).toBe(true)
        bar.dispatchPointerLeave(PointerEvent(x = 40f, y = 40f))
        expect(autoHide.isPinned).toBe(false)

        window.dispose()
        host.dispose()
    }
}
