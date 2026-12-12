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
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.pip.swing.SwingFloatingPipBackend
import com.nexustools.genericui.ext.pip.swing.SwingPipProvider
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
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.window.IWindow
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.TitleCapabilities
import com.nexustools.genericui.window.WindowConfiguration
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private open class W12PipStubImpl(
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

private open class W12PipContainerImpl(prefix: String) : W12PipStubImpl(prefix), ContainerNativeImpl<Any> {
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}

private class W12PipStyledContainerImpl(prefix: String) : W12PipContainerImpl(prefix), StyledContainerNativeImpl<Any> {
    private var visuals = StyledVisualSpec()
    override fun setStyledVisuals(visuals: StyledVisualSpec) { this.visuals = visuals }
    override fun getStyledVisuals(): StyledVisualSpec = visuals
}

private open class W12PipButtonImpl(prefix: String) : W12PipStubImpl(prefix), ButtonNativeImpl<Any> {
    private var t = ""
    private var i: String? = null
    override fun setText(text: String) { t = text }
    override fun getText(): String = t
    override fun setIcon(icon: String?) { i = icon }
    override fun getIcon(): String? = i
}

private class W12PipStyledButtonImpl(prefix: String) : W12PipButtonImpl(prefix), StyledButtonNativeImpl<Any> {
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

private class W12PipStyledCompImpl(prefix: String) : W12PipStubImpl(prefix), StyledComponentNativeImpl<Any> {
    private var visuals = StyledVisualSpec()
    override fun setStyledVisuals(visuals: StyledVisualSpec) { this.visuals = visuals }
    override fun getStyledVisuals(): StyledVisualSpec = visuals
    override fun setHoverVisuals(visuals: StyledVisualSpec?) {}
    override fun setFocusVisuals(visuals: StyledVisualSpec?) {}
    override fun setActiveVisuals(visuals: StyledVisualSpec?) {}
    override fun setDisabledVisuals(visuals: StyledVisualSpec?) {}
}

private class W12PipImageImpl : W12PipStubImpl("img"), ImageNativeImpl<Any> {
    private var src: String? = null
    private var fit: ObjectFit = ObjectFit.CONTAIN
    override fun setSourceUrl(url: String?) { src = url }
    override fun getSourceUrl(): String? = src
    override fun setFallbackText(fallback: String?) {}
    override fun setObjectFit(fit: ObjectFit) { this.fit = fit }
    override fun getObjectFit(): ObjectFit = fit
}

private class W12PipTextImpl(prefix: String) : W12PipStubImpl(prefix), TextNativeImpl<Any> {
    private var t = ""
    private var m: Int? = null
    override fun setText(text: String) { t = text }
    override fun getText(): String = t
    override fun setMaxLines(maxLines: Int?) { m = maxLines }
    override fun getMaxLines(): Int? = m
}

private class W12PipWindowImpl : W12PipContainerImpl("win"), WindowNativeImpl<Any> {
    override val supportsCustomTitleBar: Boolean = true
    override val supportsEmbeddedMenuBarInTitleBar: Boolean = true
    override val supportsMultiWindow: Boolean = true
    private var t = ""
    private var posX = 80
    private var posY = 80
    private var sz = Size(640, 480)
    private var st = WindowState.NORMAL
    private var fs = false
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
    override fun setOnWindowStateChanged(listener: ((WindowState) -> Unit)?) {}
    override fun setOnWindowResize(listener: ((WindowConfiguration) -> Unit)?) {}
    override fun setOnWindowFocusChanged(listener: ((Boolean) -> Unit)?) {}
    override fun setOnWindowCloseRequested(listener: (() -> Boolean)?) {}
}

private class W12PipTestFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Swing
    private fun unused(): Nothing = throw UnsupportedOperationException("unused")
    override fun createApplication(): ApplicationNativeImpl<*> = unused()
    override fun createWindow(): WindowNativeImpl<*> = W12PipWindowImpl()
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
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = W12PipContainerImpl(classPrefix)
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> = W12PipStyledContainerImpl(classPrefix)
    override fun createBookContainer(): BookContainerNativeImpl<*> = unused()
    override fun createScrollView(): ScrollViewNativeImpl<*> = unused()
    override fun createDivider(): DividerNativeImpl<*> = unused()
    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> = W12PipTextImpl(classPrefix)
    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = unused()
    override fun createImage(): ImageNativeImpl<*> = W12PipImageImpl()
    override fun createTable(): TableNativeImpl<*> = unused()
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> = W12PipButtonImpl(classPrefix)
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> = W12PipStyledButtonImpl(classPrefix)
    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> = W12PipStyledCompImpl(classPrefix)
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

private class W12FrameTargetComponent : AbstractComponent("w12frame", "canvas"), FramePresentTarget {
    override val presentedFrameCount: Long = 0L
    override fun addBeforeFramePresentListener(listener: (frameIndex: Long, timestampMs: Double) -> Unit) {}
    override fun removeBeforeFramePresentListener(listener: (frameIndex: Long, timestampMs: Double) -> Unit) {}
    override fun createNativeImpl(factory: NativeFactory): NativeImpl<*> = W12PipStubImpl(componentClassPrefix)
}

private class W12PipEligibleComponent : AbstractComponent("w12elig", "div"), PipEligible {
    override fun createNativeImpl(factory: NativeFactory): NativeImpl<*> = W12PipStubImpl(componentClassPrefix)
}

private class W12AttachedOnlyFragment(win: Window) : Fragment() {
    init {
        attachedWindow = win
    }
    override val hostingWindow: IWindow? = null
}

private class W12NullTitleWindow : Window("Tmp", Size(320, 240)) {
    override val titleCapabilities: TitleCapabilities = TitleCapabilities(
        isTitleBarRequired = true,
        supportsCustomTitleBar = true,
        supportsCustomComponents = true
    )
    override fun getTitle(): String = ""
}

@JestSuite
val wave12PipCoverageSuite: JestSuiteNode = jestSuite("Wave12PipCoverageTest") {
    var savedFactory: NativeFactory? = null

    beforeEach {
        savedFactory = GenericUI.activeFactory
        PipRegistry.resetForTest()
        FragmentPipRegistry.clearForTest()
        UiTimerScheduler.clearAllTimers()
    }

    afterEach {
        Animator.cancelAllAnimations()
        UiTimerScheduler.clearAllTimers()
        PipRegistry.resetForTest()
        FragmentPipRegistry.clearForTest()
        GenericUI.activeFactory = savedFactory
    }

    it("covers SwingPipProvider, PipComponentClassifier, FragmentPipHelper, ComponentReparentSlot, PipWindowTitleBar, PipWindowTransitionAnimator, FragmentPipRegistry, and SwingFloatingPipBackend pending-close", timeoutMs = 15_000L) {
        val factory = W12PipTestFactory()
        GenericUI.initialize(factory)

        // 1. SwingPipProvider.register() when platformCompatibleDetector == null
        val savedDetector = PipComponentClassifier.platformCompatibleDetector
        try {
            PipComponentClassifier.platformCompatibleDetector = null
            SwingPipProvider.register()
            expect(PipComponentClassifier.platformCompatibleDetector).toBeNotNull()
        } finally {
            PipComponentClassifier.platformCompatibleDetector = savedDetector
        }

        // 2. PipComponentClassifier FramePresentTarget -> CANVAS & PipEligible -> true
        val frameTarget = W12FrameTargetComponent()
        expect(PipComponentClassifier.classify(frameTarget)).toEqual(PipContentKind.CANVAS)
        val eligible = W12PipEligibleComponent()
        expect(
            PipComponentClassifier.isSupportedForCapabilities(
                eligible,
                PipCapabilities(isSupported = true, supportedContentKinds = setOf(PipContentKind.VIDEO))
            )
        ).toBe(true)
        expect(PipCapabilities.UNSUPPORTED.isSupported).toBe(false)

        // 3. ComponentReparentSlot restore when parent has no placeholder
        val parentBox = VStack()
        val orphan = Container()
        val host = Container()
        val slot = ComponentReparentSlot()
        expect(slot.moveInto(orphan, host)).toBe(true)
        expect(orphan.parent === host).toBe(true)
        expect(slot.restore()).toBe(true)
        parentBox.dispose()

        // 4. PipWindowTitleBar attachedWindow fallback on Fragment & null/blank title
        val nullTitleWin = W12NullTitleWindow()
        val attachedFrag = W12AttachedOnlyFragment(nullTitleWin)
        val titleBar = PipWindowTitleBar(title = null)
        attachedFrag.addChild(titleBar)
        expect(titleBar.resolveAttachedWindow() === nullTitleWin).toBe(true)
        titleBar.syncFromWindow()
        attachedFrag.dispose()
        nullTitleWin.close()

        // 5. PipWindowTransitionAnimator default animateBounds
        val animator = PipWindowTransitionAnimator()
        animator.animateBounds(
            fromRect = Rect(0, 0, 20, 20),
            toRect = Rect(10, 10, 40, 40),
            onStep = {}
        )
        Animator.flushAll()
        animator.dispose()

        // 6. FragmentPipHelper onPrimarySurfaceAction, onDoubleClickRequested, aspectRatioProvider (4, 3), FragmentPipRegistry 1-arg unregister
        val backend = SwingFloatingPipBackend().apply {
            headlessImmediateTransitions = false
        }
        PipRegistry.registerBackendFactory { backend }
        val hostWin = Window("Host", Size(800, 600))
        val frag = Fragment()
        val rootBox = VStack()
        val target = Container()
        rootBox.addChild(target)
        frag.addChild(rootBox)
        hostWin.setContent(frag)
        hostWin.show(factory)

        val helper = FragmentPipHelper(frag).apply {
            pipTarget = target
            aspectRatioProvider = { 4 to 3 }
            onPrimarySurfaceAction = {}
            onDoubleClickRequested = {}
        }
        expect(helper.onPrimarySurfaceAction).toBeNotNull()
        expect(helper.onDoubleClickRequested).toBeNotNull()
        expect(helper.resolveEffectiveAspectRatio()).toEqual(4 to 3)
        helper.bindWindow(hostWin)
        expect(helper.enterPip()).toBe(true)
        expect(helper.exitPip()).toBe(true)
        // Detach backend immediately while pendingClosingWindow may still be open -> closePendingClosingWindow()
        backend.detachHost()
        FragmentPipRegistry.unregister(frag)
        FragmentPipRegistry.unregisterWindow(hostWin)
        helper.dispose()
        hostWin.close()
    }
}
