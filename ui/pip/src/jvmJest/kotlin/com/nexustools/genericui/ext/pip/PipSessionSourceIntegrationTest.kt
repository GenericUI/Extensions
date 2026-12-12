package com.nexustools.genericui.ext.pip

import com.nexustools.genericui.component.fragment.ChildFragmentHost
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.helper.FragmentHostFragment
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.ComponentWrapper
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
import com.nexustools.genericui.ext.pip.swing.SwingFloatingPipBackend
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
import com.nexustools.genericui.window.WindowPresentationMode
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private open class PipSourceStubNativeImpl(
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
    override fun getBounds(): Rect = Rect(0, 0, 640, 360)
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

private class PipSourceContainerNativeImpl(prefix: String) : PipSourceStubNativeImpl(prefix), ContainerNativeImpl<Any> {
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}

private class PipSourceStyledContainerNativeImpl(prefix: String) :
    PipSourceStubNativeImpl(prefix), StyledContainerNativeImpl<Any> {
    private var visuals: StyledVisualSpec = StyledVisualSpec()
    override fun setStyledVisuals(visuals: StyledVisualSpec) { this.visuals = visuals }
    override fun getStyledVisuals(): StyledVisualSpec = visuals
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}

private class PipSourceTextNativeImpl(prefix: String) : PipSourceStubNativeImpl(prefix), TextNativeImpl<Any> {
    private var textValue: String = ""
    private var maxLinesValue: Int? = null
    override fun setText(text: String) { textValue = text }
    override fun getText(): String = textValue
    override fun setMaxLines(maxLines: Int?) { maxLinesValue = maxLines }
    override fun getMaxLines(): Int? = maxLinesValue
}

private class PipSourceButtonNativeImpl(prefix: String) : PipSourceStubNativeImpl(prefix), ButtonNativeImpl<Any> {
    private var label: String = ""
    private var iconPath: String? = null
    override fun setText(text: String) { label = text }
    override fun getText(): String = label
    override fun setIcon(icon: String?) { iconPath = icon }
    override fun getIcon(): String? = iconPath
}

private class PipSourceStyledButtonNativeImpl(prefix: String) :
    PipSourceStubNativeImpl(prefix), StyledButtonNativeImpl<Any> {
    private var label: String = ""
    private var iconPath: String? = null
    private var visuals: StyledVisualSpec = StyledVisualSpec()
    private var hoverVisuals: StyledVisualSpec? = null
    private var focusVisuals: StyledVisualSpec? = null
    private var activeVisuals: StyledVisualSpec? = null
    private var disabledVisuals: StyledVisualSpec? = null
    override fun setText(text: String) { label = text }
    override fun getText(): String = label
    override fun setIcon(icon: String?) { iconPath = icon }
    override fun getIcon(): String? = iconPath
    override fun setBaseVisuals(visuals: StyledVisualSpec) { this.visuals = visuals }
    override fun getBaseVisuals(): StyledVisualSpec = visuals
    override fun setHoverVisuals(visuals: StyledVisualSpec?) { hoverVisuals = visuals }
    override fun getHoverVisuals(): StyledVisualSpec? = hoverVisuals
    override fun setFocusVisuals(visuals: StyledVisualSpec?) { focusVisuals = visuals }
    override fun getFocusVisuals(): StyledVisualSpec? = focusVisuals
    override fun setActiveVisuals(visuals: StyledVisualSpec?) { activeVisuals = visuals }
    override fun getActiveVisuals(): StyledVisualSpec? = activeVisuals
    override fun setDisabledVisuals(visuals: StyledVisualSpec?) { disabledVisuals = visuals }
    override fun getDisabledVisuals(): StyledVisualSpec? = disabledVisuals
}

private class PipSourceWindowNativeImpl : PipSourceStubNativeImpl("win"), WindowNativeImpl<Any> {
    override val supportsCustomTitleBar: Boolean = false
    override val supportsEmbeddedMenuBarInTitleBar: Boolean = false
    override val supportsMultiWindow: Boolean = false
    private var titleText: String = ""
    private var windowSize: Size = Size(1280, 720)
    private var windowState: WindowState = WindowState.NORMAL
    private var fullscreen: Boolean = false
    private var undecorated: Boolean = false
    private var alwaysOnTop: Boolean = false
    private var onStateChanged: ((WindowState) -> Unit)? = null

    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
    override fun setTitle(title: String) { titleText = title }
    override fun getTitle(): String = titleText
    override fun setWindowSize(size: Size) { windowSize = size }
    override fun getWindowSize(): Size = windowSize
    override fun setWindowState(state: WindowState) {
        val prev = windowState
        windowState = state
        fullscreen = (state == WindowState.FULLSCREEN)
        if (prev != state) {
            onStateChanged?.invoke(state)
        }
    }
    override fun getWindowState(): WindowState = windowState
    override fun setFullscreen(fullscreen: Boolean, cutoutMode: DisplayCutoutMode) {
        this.fullscreen = fullscreen
        windowState = if (fullscreen) WindowState.FULLSCREEN else WindowState.NORMAL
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
    override fun setAlwaysOnTop(alwaysOnTop: Boolean) { this.alwaysOnTop = alwaysOnTop }
    override fun isAlwaysOnTop(): Boolean = alwaysOnTop
    override fun startSystemMove() {}
    override fun showWindow() {}
    override fun closeWindow() {}
    override fun setOnWindowResize(listener: ((WindowConfiguration) -> Unit)?) {}
    override fun setOnWindowStateChanged(listener: ((WindowState) -> Unit)?) { onStateChanged = listener }
    override fun setOnWindowFocusChanged(listener: ((Boolean) -> Unit)?) {}
    override fun setOnWindowCloseRequested(listener: (() -> Boolean)?) {}
    override fun configureAsToolModalWindow(
        ownerWindow: WindowNativeImpl<*>?,
        showInTaskbar: Boolean,
        minimizable: Boolean,
        alwaysOnTopOfOwner: Boolean
    ) {}
}

private class PipSourceTestFactory : NativeFactory {
    private fun unsupported(): Nothing = throw UnsupportedOperationException("Unused in PipSessionSourceIntegrationTest")
    override val backendTarget: BackendTarget = BackendTarget.Swing
    override fun createApplication(): ApplicationNativeImpl<*> = unsupported()
    override fun createWindow(): WindowNativeImpl<*> = PipSourceWindowNativeImpl()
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
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = PipSourceContainerNativeImpl(classPrefix)
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> =
        PipSourceStyledContainerNativeImpl(classPrefix)
    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> = unsupported()
    override fun createBookContainer(): BookContainerNativeImpl<*> = unsupported()
    override fun createScrollView(): ScrollViewNativeImpl<*> = unsupported()
    override fun createDivider(): DividerNativeImpl<*> = unsupported()
    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> = PipSourceTextNativeImpl(classPrefix)
    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = unsupported()
    override fun createImage(): ImageNativeImpl<*> = object : PipSourceStubNativeImpl("img"), ImageNativeImpl<Any> {
        private var sourceUrl: String? = null
        private var fit: ObjectFit = ObjectFit.CONTAIN
        override fun setSourceUrl(url: String?) { sourceUrl = url }
        override fun getSourceUrl(): String? = sourceUrl
        override fun setFallbackText(fallback: String?) {}
        override fun setObjectFit(fit: ObjectFit) { this.fit = fit }
        override fun getObjectFit(): ObjectFit = fit
    }
    override fun createTable(): TableNativeImpl<*> = unsupported()
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> = PipSourceButtonNativeImpl(classPrefix)
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> =
        PipSourceStyledButtonNativeImpl(classPrefix)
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
    override fun createSpinner(): SpinnerNativeImpl<*> = unsupported()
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

private class IntegrationVideoSurface : Container("integration-video-surface"), PipTarget {
    override val pipContentKind: PipContentKind = PipContentKind.VIDEO
}

private class IntegrationChromeHost(
    content: AbstractComponent
) : Container("integration-chrome-host"), ComponentWrapper {
    override val wrappedComponent: AbstractComponent = content
    val observedPresentationModes = mutableListOf<String>()

    init {
        addChild(content)
    }

    override fun setAttribute(name: String, value: String) {
        super.setAttribute(name, value)
        if (name == "data-presentation-mode") {
            observedPresentationModes.add(value)
        }
    }
}

private class IntegrationSessionSourceFragment : Fragment(), PipSessionSource {
    val surface = IntegrationVideoSurface().apply {
        style.width = CssLength.px(640)
        style.height = CssLength.px(360)
    }
    val chromeHost = IntegrationChromeHost(surface)
    val layout = VStack(gapPx = 8).apply {
        addChild(chromeHost)
    }
    val pipHelper = FragmentPipHelper(this)

    var autoEnterActive: Boolean = true
    var primaryActionCount: Int = 0
    var closeRequestedCount: Int = 0
    var doubleClickCount: Int = 0
    val presentationModes = mutableListOf<WindowPresentationMode>()

    override val pipTarget: AbstractComponent get() = chromeHost
    override val shouldAutoEnterPip: Boolean get() = autoEnterActive
    override val pipAspectRatio: Pair<Int, Int> get() = 16 to 9
    override val pipTitle: String get() = "Session Source Clip"
    override val pipActions: List<PipAction>
        get() = listOf(
            PipAction(
                id = "primary",
                label = if (autoEnterActive) "Pause" else "Play",
                icon = if (autoEnterActive) PipActionIcon.PAUSE else PipActionIcon.PLAY,
                isPrimary = true,
                onTrigger = { primaryActionCount++ }
            )
        )

    init {
        addChild(layout)
    }

    override fun onPipPrimaryAction() {
        primaryActionCount++
        autoEnterActive = !autoEnterActive
    }

    override fun onPipCloseRequested() {
        closeRequestedCount++
        autoEnterActive = false
    }

    override fun onPipDoubleClickRequested() {
        doubleClickCount++
        pipHelper.rootController().exitPip(restoreWindow = true)
    }

    override fun onPresentationModeChanged(mode: WindowPresentationMode) {
        presentationModes.add(mode)
    }
}

@JestSuite
val pipSessionSourceIntegrationSuite: JestSuiteNode = jestSuite("PipSessionSourceIntegrationTest") {
    var savedActiveFactory: NativeFactory? = null

    beforeEach {
        savedActiveFactory = GenericUI.activeFactory
        PointerDragManager.cancelActiveDrag()
        PipRegistry.resetForTest()
        FragmentPipRegistry.clearForTest()
        UiTimerScheduler.clearAllTimers()
    }

    afterEach {
        PointerDragManager.cancelActiveDrag()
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

    it("fragmentPipHelperAutoWiresPipSessionSourceRootControllerAndPresentationMode", timeoutMs = 10_000L) {
        val factory = PipSourceTestFactory()
        GenericUI.initialize(factory)

        val backend = SwingFloatingPipBackend().apply {
            headlessImmediateTransitions = true
        }
        PipRegistry.registerBackendFactory { backend }

        val hostFragment = FragmentHostFragment()
        val rootHelper = FragmentPipHelper(hostFragment)
        val sourceFragment = IntegrationSessionSourceFragment()
        hostFragment.setFragment(sourceFragment)

        val ownerWindow = Window("Host Player Window", Size(1280, 720))
        ownerWindow.setContent(hostFragment)
        ownerWindow.show(factory)

        rootHelper.childDelegateResolver = { sourceFragment.pipHelper }
        expect((hostFragment as ChildFragmentHost).activeChildFragment === sourceFragment).toBe(true)
        expect(sourceFragment.pipHelper.rootController() === rootHelper).toBe(true)

        rootHelper.bindWindow(ownerWindow)
        expect(rootHelper.shouldAutoEnter()).toBe(true)

        try {
            // Minimizing main window enters PiP cleanly via PipSessionSource + SwingFloatingPipBackend
            ownerWindow.minimize()
            expect(rootHelper.isInPipMode).toBe(true)
            expect(sourceFragment.presentationModes).toEqual(listOf(WindowPresentationMode.COMPACT_FLOATING))
            expect(sourceFragment.chromeHost.observedPresentationModes).toEqual(
                listOf(WindowPresentationMode.COMPACT_FLOATING.name)
            )

            val pipOverlay = (backend.activeControlOverlay).also { expect(it).toBeNotNull() }!!
            expect(pipOverlay.titleLabel.text).toEqual("Session Source Clip")
            expect(pipOverlay.actionButtons.size).toEqual(1)

            // Single click on dragSurface fires PipSessionSource.onPipPrimaryAction after debounce
            pipOverlay.dragSurface.onClick?.invoke()
            UiTimerScheduler.advanceTimeBy(PipControlOverlay.DEFAULT_CLICK_DEBOUNCE_MS + 10)
            expect(sourceFragment.primaryActionCount).toEqual(1)
            expect(sourceFragment.autoEnterActive).toBe(false)

            // Double click delegates to onPipDoubleClickRequested -> rootController().exitPip(restoreWindow = true)
            pipOverlay.dragSurface.onDoubleClick?.invoke()
            expect(sourceFragment.doubleClickCount).toEqual(1)
            expect(rootHelper.isInPipMode).toBe(false)
            expect(ownerWindow.getWindowState()).toEqual(WindowState.NORMAL)
            expect(sourceFragment.presentationModes).toEqual(
                listOf(WindowPresentationMode.COMPACT_FLOATING, WindowPresentationMode.NORMAL)
            )
            expect(sourceFragment.chromeHost.observedPresentationModes).toEqual(
                listOf(WindowPresentationMode.COMPACT_FLOATING.name, WindowPresentationMode.NORMAL.name)
            )
            expect(sourceFragment.chromeHost.parent === sourceFragment.layout).toBe(true)

            // Close dismissal invokes PipSessionSource.onPipCloseRequested
            sourceFragment.autoEnterActive = true
            expect(rootHelper.enterPip()).toBe(true)
            backend.activeControlOverlay?.closeButton?.onClick?.invoke()
            expect(sourceFragment.closeRequestedCount).toEqual(1)
            expect(rootHelper.isInPipMode).toBe(false)
        } finally {
            rootHelper.dispose()
            sourceFragment.pipHelper.dispose()
            ownerWindow.close()
        }
    }
}
