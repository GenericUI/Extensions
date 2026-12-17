package com.nexustools.genericui.ext.pip.desktop

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.core.UiTimerScheduler
import com.nexustools.genericui.desktop.core.DesktopInteractiveSurfaceSpec
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.enums.window.TitleBarControlsPlacement
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.pip.FragmentPipHelper
import com.nexustools.genericui.ext.pip.FragmentPipRegistry
import com.nexustools.genericui.ext.pip.PipRegistry
import com.nexustools.genericui.ext.pip.PipSessionConfig
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.css.CssCornerRadii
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
import com.nexustools.genericui.nativeimpl.surface.StyledComponentNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ContextMenuNativeImpl
import com.nexustools.genericui.nativeimpl.shell.MenuBarNativeImpl
import com.nexustools.genericui.nativeimpl.shell.MenuItemNativeImpl
import com.nexustools.genericui.nativeimpl.shell.MenuNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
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
import com.nexustools.genericui.window.TitleCapabilities
import com.nexustools.genericui.window.WindowConfiguration
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private open class StubNativeImpl(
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
private class FakeContainerNativeImpl(prefix: String) : StubNativeImpl(prefix), ContainerNativeImpl<Any> {
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}
private class FakeStyledContainerNativeImpl(prefix: String) :
    StubNativeImpl(prefix), StyledContainerNativeImpl<Any> {
    private var visuals: StyledVisualSpec = StyledVisualSpec()
    override fun setStyledVisuals(visuals: StyledVisualSpec) { this.visuals = visuals }
    override fun getStyledVisuals(): StyledVisualSpec = visuals
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}
private class FakeTextNativeImpl(prefix: String) : StubNativeImpl(prefix), TextNativeImpl<Any> {
    private var value: String = ""
    private var maxLinesValue: Int? = null
    override fun setText(text: String) { value = text }
    override fun getText(): String = value
    override fun setMaxLines(maxLines: Int?) { maxLinesValue = maxLines }
    override fun getMaxLines(): Int? = maxLinesValue
}
private open class FakeButtonNativeImpl(prefix: String) : StubNativeImpl(prefix), ButtonNativeImpl<Any> {
    private var label: String = ""
    private var iconName: String? = null
    override fun setText(text: String) { label = text }
    override fun getText(): String = label
    override fun setIcon(icon: String?) { iconName = icon }
    override fun getIcon(): String? = iconName
}
private class FakeStyledButtonNativeImpl(prefix: String) :
    FakeButtonNativeImpl(prefix), StyledButtonNativeImpl<Any> {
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
private class FakeStyledComponentNativeImpl(prefix: String) :
    StubNativeImpl(prefix), StyledComponentNativeImpl<Any> {
    private var visuals: StyledVisualSpec = StyledVisualSpec()
    private var hover: StyledVisualSpec? = null
    private var focus: StyledVisualSpec? = null
    private var active: StyledVisualSpec? = null
    private var disabled: StyledVisualSpec? = null
    override fun setStyledVisuals(visuals: StyledVisualSpec) { this.visuals = visuals }
    override fun getStyledVisuals(): StyledVisualSpec = visuals
    override fun setHoverVisuals(visuals: StyledVisualSpec?) { hover = visuals }
    override fun setFocusVisuals(visuals: StyledVisualSpec?) { focus = visuals }
    override fun setActiveVisuals(visuals: StyledVisualSpec?) { active = visuals }
    override fun setDisabledVisuals(visuals: StyledVisualSpec?) { disabled = visuals }
}
private class FakeSpinnerNativeImpl : StubNativeImpl("spinner"), SpinnerNativeImpl<Any> {
    override fun setGrowStyle(grow: Boolean) {}
    override fun setLabel(label: String?) {}
}
private class FakeImageNativeImpl : StubNativeImpl("image"), ImageNativeImpl<Any> {
    private var url: String? = null
    private var fit: ObjectFit = ObjectFit.CONTAIN
    override fun setSourceUrl(url: String?) { this.url = url }
    override fun getSourceUrl(): String? = url
    override fun setFallbackText(fallback: String?) {}
    override fun setObjectFit(fit: ObjectFit) { this.fit = fit }
    override fun getObjectFit(): ObjectFit = fit
}
private class FakeWindowNativeImpl(
    private val capabilities: TitleCapabilities = TitleCapabilities(
        isSupported = true,
        isTitleBarRequired = true,
        supportsCustomTitleBar = true,
        supportsCustomComponents = true
    )
) : StubNativeImpl("window"), WindowNativeImpl<Any> {
    override val supportsCustomTitleBar: Boolean = capabilities.supportsCustomTitleBar
    override val supportsEmbeddedMenuBarInTitleBar: Boolean = true
    override val supportsMultiWindow: Boolean = true
    override val supportsNavbarMenuBar: Boolean = true
    override val supportsMobileNavbarMenuBar: Boolean = false
    override fun getTitleCapabilities(): TitleCapabilities = capabilities
    private var title: String = "GenericUI"
    private var windowSize: Size = Size(800, 600)
    private var windowState: WindowState = WindowState.NORMAL
    private var fullscreen: Boolean = false
    private var undecorated: Boolean = false
    private var alwaysOnTop: Boolean = false
    val setUndecoratedCalls = mutableListOf<Boolean>()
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
    override fun setUndecorated(undecorated: Boolean) {
        this.undecorated = undecorated
        setUndecoratedCalls.add(undecorated)
    }
    override fun setAlwaysOnTop(alwaysOnTop: Boolean) { this.alwaysOnTop = alwaysOnTop }
    override fun isAlwaysOnTop(): Boolean = alwaysOnTop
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
private class FakeDesktopPipTestFactory(
    override val backendTarget: BackendTarget = BackendTarget.Windows,
    override val defaultTitleCapabilities: TitleCapabilities = TitleCapabilities(
        isSupported = true,
        isTitleBarRequired = true,
        supportsCustomTitleBar = true,
        supportsCustomComponents = true
    ),
    private val windowCapabilitiesOverride: TitleCapabilities = defaultTitleCapabilities
) : NativeFactory {
    val createdWindows = mutableListOf<FakeWindowNativeImpl>()

    private fun unsupported(): Nothing = throw UnsupportedOperationException("Unused in DesktopFloatingPipBackendTest")

    override fun createApplication(): ApplicationNativeImpl<*> = unsupported()
    override fun createWindow(): WindowNativeImpl<*> =
        FakeWindowNativeImpl(windowCapabilitiesOverride).also { createdWindows.add(it) }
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
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = FakeContainerNativeImpl(classPrefix)
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> =
        FakeStyledContainerNativeImpl(classPrefix)
    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> =
        FakeStyledComponentNativeImpl(classPrefix)
    override fun createBookContainer(): BookContainerNativeImpl<*> = unsupported()
    override fun createScrollView(): ScrollViewNativeImpl<*> = unsupported()
    override fun createDivider(): DividerNativeImpl<*> = unsupported()
    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> = FakeTextNativeImpl(classPrefix)
    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = unsupported()
    override fun createImage(): ImageNativeImpl<*> = FakeImageNativeImpl()
    override fun createTable(): TableNativeImpl<*> = unsupported()
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> = FakeButtonNativeImpl(classPrefix)
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> =
        FakeStyledButtonNativeImpl(classPrefix)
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
    override fun createSpinner(): SpinnerNativeImpl<*> = FakeSpinnerNativeImpl()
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

@JestSuite
val desktopFloatingPipBackendSuite: JestSuiteNode = jestSuite("DesktopFloatingPipBackendTest") {
    var savedActiveFactory: NativeFactory? = null

    beforeEach {

        savedActiveFactory = GenericUI.activeFactory
        PipRegistry.resetForTest()
        FragmentPipRegistry.clearForTest()
        UiTimerScheduler.clearAllTimers()

    }

    afterEach {

        UiTimerScheduler.clearAllTimers()
        FragmentPipRegistry.clearForTest()
        PipRegistry.resetForTest()
        val restored = savedActiveFactory
        if (restored != null) {
            GenericUI.initialize(restored)
        } else {
            GenericUI.activeFactory = null
        }

    }


    it("surfaceMirrorForwardsVBlankDeduplicatesSimultaneousTicksAndRestoresOriginal", timeoutMs = 10_000L) {

        var dispatchCount = 0
        val receivedTimestamps = mutableListOf<Double?>()
        val originalVBlank: (Double?) -> Unit = { ts ->
            dispatchCount++
            receivedTimestamps.add(ts)
        }

        val spec = DesktopInteractiveSurfaceSpec(
            surfaceWidth = { 640 },
            surfaceHeight = { 360 },
            swapCount = { 42L }
        )
        val sourceWidget = DesktopNativeWidget("TestToolkit", "VideoCanvas")
        spec.attachTo(sourceWidget)
        sourceWidget.vblankDispatch = originalVBlank

        val mirrorWidget = DesktopNativeWidget("TestToolkit", "PipMirror")
        val mirror = DesktopPipSurfaceMirror()

        expect(mirror.mount(sourceWidget, mirrorWidget)).toBe(true)
        expect(mirror.isMounted).toBe(true)
        expect(mirrorWidget.interactiveSurfaceSpec === spec).toBe(true)
        expect(mirrorWidget.vblankDispatch).toBeNotNull()

        // Mirrored widget drives source VBlank when main window is minimized.
        mirrorWidget.vblankDispatch?.invoke(16.67)
        expect(dispatchCount).toEqual(1)

        // Simultaneous macOS tick with the same timestamp on source widget is deduplicated.
        sourceWidget.vblankDispatch?.invoke(16.67)
        expect(dispatchCount).toEqual(1)

        // Distinct frame timestamp passes cleanly.
        mirrorWidget.vblankDispatch?.invoke(33.34)
        expect(dispatchCount).toEqual(2)
        expect(receivedTimestamps).toEqual(listOf<Double?>(16.67, 33.34))

        mirror.unmount()
        expect(mirror.isMounted).toBe(false)
        expect(mirrorWidget.vblankDispatch).toBeNull()
        expect(mirrorWidget.interactiveSurfaceSpec).toBeNull()
        expect(mirrorWidget.attributes.containsKey("systemInteractiveSurfaceSpec")).toBe(false)
        expect(mirrorWidget.attributes.containsKey("isActivelyPresenting")).toBe(false)
        expect(mirrorWidget.attributes.containsKey("paintOpaqueBackdrop")).toBe(false)
        expect(sourceWidget.vblankDispatch === originalVBlank).toBe(true)

    }


    it("desktopBackendMinimizeAutoEnterAndRestoreCycle", timeoutMs = 10_000L) {

        DesktopPipProvider.register()
        expect(PipRegistry.hasRegisteredFactory()).toBe(true)

        val backend = DesktopFloatingPipBackend().apply {
            headlessImmediateTransitions = true
        }
        PipRegistry.registerBackendFactory { backend }

        val factory = FakeDesktopPipTestFactory()
        GenericUI.initialize(factory)

        val window = Window("Desktop Main", Size(1280, 720)).apply {
            windowBounds = Rect(50, 50, 1280, 720)
        }
        val fragment = Fragment()
        val target = Container("desktop-video")
        fragment.addChild(target)
        window.setContent(fragment)
        window.show(factory)
        (target.ensureNativeImpl() as? FakeContainerNativeImpl)?.testBounds = Rect(0, 0, 640, 360)

        val helper = FragmentPipHelper(fragment).apply {
            pipTarget = target
            shouldAutoEnterProvider = { true }
            configProvider = { PipSessionConfig(title = "Desktop Clip") }
        }

        try {
            helper.bindWindow(window)
            window.minimize()
            expect(helper.isInPipMode).toBe(true)
            expect(backend.activePipWindow).toBeNotNull()
            val pipRoot = (backend.activeFloatingRoot).also { expect(it).toBeNotNull() }!!
            val pipOverlay = (backend.activeControlOverlay).also { expect(it).toBeNotNull() }!!
            expect(pipOverlay.customTitleBarEnabled).toBe(true)
            expect(pipRoot.hasClass("pip-overlay-host")).toBe(true)
            expect(pipRoot.style.borderRadius).toBeNull()
            expect(pipRoot.getAttribute("borderRadiusPx")).toEqual("0")
            expect(pipOverlay.windowTitleBar.computedStyle?.borderRadius).toEqual(CssCornerRadii.ZERO)
            expect(pipOverlay.windowTitleBar.isVisible).toBe(true)
            expect(pipOverlay.windowTitleBar.effectiveHeightPx).toEqual(32)
            expect(pipOverlay.windowTitleBar.closeButton.isVisible).toBe(true)
            expect(pipOverlay.windowTitleBar.trailingAccessorySlot.children.contains(pipOverlay.restoreButton)).toBe(true)
            expect(pipOverlay.windowTitleBar.titleLabel.text).toEqual("Desktop Clip")

            window.restore()
            expect(helper.isInPipMode).toBe(false)
            expect(backend.activePipWindow).toBeNull()
            expect(backend.activeFloatingRoot).toBeNull()
            expect(target.parent === fragment).toBe(true)
        } finally {
            helper.dispose()
            window.close()
        }

    }


    it("desktopBackendKeepsPipWindowDecoratedAndHidesDuplicateChromeWhenUnsupportedLinuxWm", timeoutMs = 10_000L) {

        DesktopPipProvider.register()
        val backend = DesktopFloatingPipBackend().apply {
            headlessImmediateTransitions = true
        }
        PipRegistry.registerBackendFactory { backend }

        val unsupportedLinuxCaps = TitleCapabilities(
            isSupported = true,
            isTitleBarRequired = true,
            supportsCustomTitleBar = false,
            supportsCustomComponents = false
        )
        val factory = FakeDesktopPipTestFactory(
            backendTarget = BackendTarget.Gtk,
            defaultTitleCapabilities = unsupportedLinuxCaps
        )
        GenericUI.initialize(factory)

        val window = Window("Linux Main", Size(1280, 720)).apply {
            windowBounds = Rect(50, 50, 1280, 720)
        }
        val fragment = Fragment()
        val target = Container("linux-video")
        fragment.addChild(target)
        window.setContent(fragment)
        window.show(factory)
        (target.ensureNativeImpl() as? FakeContainerNativeImpl)?.testBounds = Rect(0, 0, 640, 360)

        val helper = FragmentPipHelper(fragment).apply {
            pipTarget = target
            shouldAutoEnterProvider = { true }
            configProvider = { PipSessionConfig(title = "Linux PiP Clip") }
        }

        try {
            helper.bindWindow(window)
            window.minimize()
            expect(helper.isInPipMode).toBe(true)

            val pipWindow = (backend.activePipWindow).also { expect(it).toBeNotNull() }!!
            val pipOverlay = (backend.activeControlOverlay).also { expect(it).toBeNotNull() }!!
            val pipImpl = factory.createdWindows.last()

            expect(pipWindow.isUndecorated).toBe(false)
            expect(pipImpl.isUndecorated()).toBe(false)
            expect(pipImpl.setUndecoratedCalls.contains(true)).toBe(false)
            expect(pipOverlay.customTitleBarEnabled).toBe(false)
            expect(pipOverlay.windowTitleBar.isWindowedTitleBarActive).toBe(false)
            expect(pipOverlay.windowTitleBar.isVisible).toBe(false)
            expect(pipOverlay.windowTitleBar.effectiveHeightPx).toEqual(0)

            expect(pipOverlay.fallbackTitleLabel.isVisible).toBe(false)
            expect(pipOverlay.fallbackCloseButton.isVisible).toBe(false)
            expect(pipOverlay.topScrim.isVisible).toBe(false)
            expect(pipOverlay.topBar.isVisible).toBe(true)
            expect(pipOverlay.restoreButton.isVisible).toBe(true)
            expect(pipOverlay.windowTitleBar.trailingAccessorySlot.children.contains(pipOverlay.restoreButton)).toBe(false)

            pipOverlay.restoreButton.onClick?.invoke()
            expect(helper.isInPipMode).toBe(false)
            expect(backend.activePipWindow).toBeNull()
            expect(target.parent === fragment).toBe(true)
        } finally {
            helper.dispose()
            window.close()
        }

    }

    it("desktopBackendUsesSquareCornersAndRendersVisibleCloseButtonAndTitleOnMacosWithoutNativeControls", timeoutMs = 10_000L) {

        DesktopPipProvider.register()
        val backend = DesktopFloatingPipBackend().apply {
            headlessImmediateTransitions = true
        }
        PipRegistry.registerBackendFactory { backend }

        val macosSquareCaps = TitleCapabilities(
            isSupported = true,
            isTitleBarRequired = true,
            supportsCustomTitleBar = true,
            supportsCustomComponents = true,
            defaultControlsPlacement = TitleBarControlsPlacement.LEADING,
            prefersTranslucentCustomTitleBarBackdrop = true,
            usesNativeClientTitleBarControls = false
        )
        val factory = FakeDesktopPipTestFactory(
            backendTarget = BackendTarget.MacOS,
            defaultTitleCapabilities = macosSquareCaps
        )
        GenericUI.initialize(factory)

        val window = Window("macOS Main", Size(1280, 720)).apply {
            windowBounds = Rect(50, 50, 1280, 720)
        }
        val fragment = Fragment()
        val target = Container("macos-video")
        fragment.addChild(target)
        window.setContent(fragment)
        window.show(factory)
        (target.ensureNativeImpl() as? FakeContainerNativeImpl)?.testBounds = Rect(0, 0, 640, 360)

        var closeRequestedCount = 0
        val helper = FragmentPipHelper(fragment).apply {
            pipTarget = target
            shouldAutoEnterProvider = { true }
            configProvider = { PipSessionConfig(title = "macOS PiP Clip") }
            onCloseRequested = { closeRequestedCount++ }
        }

        try {
            helper.bindWindow(window)
            expect(helper.enterPip()).toBe(true)
            expect(helper.isInPipMode).toBe(true)

            val pipWindow = (backend.activePipWindow).also { expect(it).toBeNotNull() }!!
            val pipRoot = (backend.activeFloatingRoot).also { expect(it).toBeNotNull() }!!
            val pipOverlay = (backend.activeControlOverlay).also { expect(it).toBeNotNull() }!!
            val pipImpl = factory.createdWindows.last()

            // Square 0px corners on custom-titlebar macOS PiP window
            expect(pipWindow.isUndecorated).toBe(true)
            expect(pipImpl.isUndecorated()).toBe(true)
            expect(pipRoot.hasClass("pip-overlay-host")).toBe(true)
            expect(pipRoot.style.borderRadius).toBeNull()
            expect(pipRoot.getAttribute("borderRadiusPx")).toEqual("0")
            expect(pipOverlay.windowTitleBar.computedStyle?.borderRadius).toEqual(CssCornerRadii.ZERO)

            // Visible leading close button and centered title when usesNativeClientTitleBarControls == false
            expect(pipOverlay.customTitleBarEnabled).toBe(true)
            expect(pipOverlay.windowTitleBar.isWindowedTitleBarActive).toBe(true)
            expect(pipOverlay.windowTitleBar.isVisible).toBe(true)
            expect(pipOverlay.windowTitleBar.resolvedControlsPlacement).toEqual(TitleBarControlsPlacement.LEADING)
            expect(pipOverlay.windowTitleBar.getAttribute("data-native-titlebar-controls")).toEqual("false")
            expect(pipOverlay.windowTitleBar.controlsContainer.isVisible).toBe(true)
            expect(pipOverlay.windowTitleBar.closeButton.isVisible).toBe(true)
            expect(pipOverlay.windowTitleBar.titleLabel.isVisible).toBe(true)
            expect(pipOverlay.windowTitleBar.titleLabel.text).toEqual("macOS PiP Clip")

            // Clicking closeButton requests close and exits PiP cleanly
            pipOverlay.windowTitleBar.closeButton.onClick?.invoke()
            expect(closeRequestedCount).toEqual(1)
            expect(helper.isInPipMode).toBe(false)
            expect(backend.activePipWindow).toBeNull()
            expect(target.parent === fragment).toBe(true)
        } finally {
            helper.dispose()
            window.close()
        }

    }
}
