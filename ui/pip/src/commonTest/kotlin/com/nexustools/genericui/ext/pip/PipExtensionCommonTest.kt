package com.nexustools.genericui.ext.pip

import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.LayerAlignment
import com.nexustools.genericui.component.layout.LayerConstraint
import com.nexustools.genericui.component.layout.LayeredContainer
import com.nexustools.genericui.component.layout.StackConstraint
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.core.UiTimerScheduler
import com.nexustools.genericui.enums.css.CssPointerEvents
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.enums.window.TitleBarControlsPlacement
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.overlay.OverlayHostBox
import com.nexustools.genericui.ext.overlay.OverlayInputRouter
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
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.window.IWindow
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.TitleCapabilities
import com.nexustools.genericui.window.WindowConfiguration
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class FixedBoundsContainerNativeImpl(
    override val componentClassPrefix: String,
    var fixedBounds: Rect = Rect.ZERO
) : ContainerNativeImpl<Any> {
    override val nativeWidget: Any = Any()
    override var isDisposed: Boolean = false
    private var className: String = componentClassPrefix
    private var visible: Boolean = true
    private var enabled: Boolean = true
    private var tooltip: String? = null
    override fun dispose() { isDisposed = true }
    override fun setClass(className: String) { this.className = className }
    override fun getClass(): String = className
    override fun addClass(className: String) { this.className = "${this.className} $className".trim() }
    override fun removeClass(className: String) {}
    override fun hasClass(className: String): Boolean = this.className.split(" ").any { it == className }
    override fun setVisible(visible: Boolean) { this.visible = visible }
    override fun isVisible(): Boolean = visible
    override fun setEnabled(enabled: Boolean) { this.enabled = enabled }
    override fun isEnabled(): Boolean = enabled
    override fun setTooltipText(tooltip: String?) { this.tooltip = tooltip }
    override fun getTooltipText(): String? = tooltip
    override fun getBounds(): Rect = fixedBounds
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
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}

private class BoundsTestWindowNativeImpl : WindowNativeImpl<Any> {
    override val componentClassPrefix: String = "window"
    override val nativeWidget: Any = Any()
    override var isDisposed: Boolean = false
    override val supportsCustomTitleBar: Boolean = true
    override val supportsEmbeddedMenuBarInTitleBar: Boolean = true
    override val supportsMultiWindow: Boolean = true
    override val supportsNavbarMenuBar: Boolean = true
    override val supportsMobileNavbarMenuBar: Boolean = false
    private var cls: String = ""
    private var visible: Boolean = true
    private var enabled: Boolean = true
    private var tooltip: String? = null
    private var title: String = "Owner"
    private var windowSize: Size = Size(1280, 720)
    private var windowState: WindowState = WindowState.NORMAL
    private var fullscreen: Boolean = false
    private var undecorated: Boolean = false
    private var alwaysOnTop: Boolean = false
    override fun dispose() { isDisposed = true }
    override fun setClass(className: String) { cls = className }
    override fun getClass(): String = cls
    override fun addClass(className: String) {}
    override fun removeClass(className: String) {}
    override fun hasClass(className: String): Boolean = false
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
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
    override fun setTitle(title: String) { this.title = title }
    override fun getTitle(): String = title
    override fun setWindowSize(size: Size) { windowSize = size }
    override fun getWindowSize(): Size = windowSize
    override fun setWindowState(state: WindowState) { windowState = state }
    override fun getWindowState(): WindowState = windowState
    override fun setFullscreen(fullscreen: Boolean, cutoutMode: DisplayCutoutMode) { this.fullscreen = fullscreen }
    override fun isFullscreen(): Boolean = fullscreen
    override fun setFullscreenElement(elementImpl: NativeImpl<*>?, cutoutMode: DisplayCutoutMode) {}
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

private class BoundsTestNativeFactory(
    private val boundsByPrefix: Map<String, Rect>
) : NativeFactory {
    private fun unsupported(): Nothing = throw UnsupportedOperationException("Unused in BoundsTestNativeFactory")
    override val backendTarget: BackendTarget = BackendTarget.Swing
    override fun createApplication(): ApplicationNativeImpl<*> = unsupported()
    override fun createWindow(): WindowNativeImpl<*> = BoundsTestWindowNativeImpl()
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
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> =
        FixedBoundsContainerNativeImpl(classPrefix, boundsByPrefix[classPrefix] ?: Rect.ZERO)
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> = unsupported()
    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> = unsupported()
    override fun createBookContainer(): BookContainerNativeImpl<*> = unsupported()
    override fun createScrollView(): ScrollViewNativeImpl<*> = unsupported()
    override fun createDivider(): DividerNativeImpl<*> = unsupported()
    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> = unsupported()
    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = unsupported()
    override fun createImage(): ImageNativeImpl<*> = unsupported()
    override fun createTable(): TableNativeImpl<*> = unsupported()
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> = unsupported()
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> = unsupported()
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
    override fun createNotificationManager(): NotificationManagerNativeImpl = unsupported()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = unsupported()
}

private class RecordingPipFragment : Fragment() {
    val pipModeEvents = mutableListOf<Boolean>()
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean) {
        pipModeEvents.add(isInPictureInPictureMode)
    }
}
private class FakePipBackend(
    override val capabilities: PipCapabilities = PipCapabilities(
        isSupported = true,
        supportedContentTypes = setOf(
            PipContentType.VIDEO,
            PipContentType.CANVAS,
            PipContentType.ANY_COMPONENT
        ),
        supportsCustomControlOverlay = true,
        supportsAutoEnterOnMinimize = true
    )
) : PipBackend {
    override var isInPipMode: Boolean = false
        private set

    private var attachedHelper: FragmentPipHelper? = null

    override fun supportsComponent(component: AbstractComponent): Boolean =
        PipComponentClassifier.isSupportedForCapabilities(component, capabilities)

    override fun attachHost(window: IWindow?, fragment: Fragment?, helper: FragmentPipHelper) {
        attachedHelper = helper
    }

    override fun detachHost() {
        attachedHelper = null
    }

    override fun syncSessionState() {}

    override fun enterPip(): Boolean = attachedHelper != null

    fun simulateEntered() {
        isInPipMode = true
        attachedHelper?.dispatchPipModeChangedFromBackend(true)
    }

    override fun exitPip(): Boolean {
        if (!isInPipMode) return false
        isInPipMode = false
        attachedHelper?.dispatchPipModeChangedFromBackend(false)
        return true
    }
}

@JestSuite
val pipExtensionCommonSuite: JestSuiteNode = jestSuite("PipExtensionCommonTest") {
    beforeEach {

        PipRegistry.resetForTest()
        FragmentPipRegistry.clearForTest()
        Animator.cancelAllAnimations()
        UiTimerScheduler.clearAllTimers()

    }

    afterEach {

        Animator.cancelAllAnimations()
        UiTimerScheduler.clearAllTimers()
        FragmentPipRegistry.clearForTest()
        PipRegistry.resetForTest()

    }


    it("componentReparentSlotPreservesVStackIndexAndStackConstraint") {

        val parent = VStack(gapPx = 8)
        val first = Button(text = "First")
        val target = Container("video-slot")
        val last = Button(text = "Last")
        val targetConstraint = StackConstraint(weight = 2f, flexShrink = 0f, fillCrossAxis = true)

        parent.addChild(first)
        parent.addChild(target, targetConstraint)
        parent.addChild(last)

        val pipHost = LayeredContainer()
        val slot = ComponentReparentSlot()

        expect(slot.moveInto(target, pipHost)).toBe(true)
        expect(slot.isMoved).toBe(true)
        expect(target.parent === pipHost).toBe(true)
        expect(parent.children.size).toEqual(3)
        expect(parent.children[0] === first).toBe(true)
        expect(parent.children[2] === last).toBe(true)
        expect(parent.children[1].getAttribute("data-pip-placeholder")).toEqual("true")
        expect(parent.getChildConstraint(parent.children[1])).toEqual(targetConstraint)

        // Duplicate move into the same host is a safe idempotent no-op.
        expect(slot.moveInto(target, pipHost)).toBe(true)
        expect(target.parent === pipHost).toBe(true)

        expect(slot.restore()).toBe(true)
        expect(slot.isMoved).toBe(false)
        expect(target.parent === parent).toBe(true)
        expect(parent.children.size).toEqual(3)
        expect(parent.children[0] === first).toBe(true)
        expect(parent.children[1] === target).toBe(true)
        expect(parent.children[2] === last).toBe(true)
        expect(parent.getChildConstraint(target)).toEqual(targetConstraint)
        expect(pipHost.children.any { it === target }).toBe(false)

    }


    it("componentReparentSlotPreservesLayeredContainerAndRejectsCycles") {

        val layered = LayeredContainer()
        val childBox = Container("child-box")
        val nestedHost = LayeredContainer()
        childBox.addChild(nestedHost)

        val constraint = LayerConstraint.float(
            alignment = LayerAlignment.BOTTOM_END,
            offsetXPx = 12,
            offsetYPx = 16,
            zIndex = 5
        )
        layered.addLayer(childBox, constraint)

        val slot = ComponentReparentSlot()
        // Cannot move an ancestor into its own descendant.
        expect(slot.moveInto(childBox, nestedHost)).toBe(false)
        expect(childBox.parent === layered).toBe(true)

        val externalHost = Container()
        expect(slot.moveInto(childBox, externalHost)).toBe(true)
        expect(childBox.parent === externalHost).toBe(true)

        expect(slot.restore()).toBe(true)
        expect(childBox.parent === layered).toBe(true)
        expect(layered.getLayerConstraint(childBox)).toEqual(constraint)

    }


    it("targetBoundsTrackerIgnoresMinimizedOffscreenSentinelCoordinates") {

        val boundsFactory = BoundsTestNativeFactory(
            mapOf(
                "video-target" to Rect(40, 60, 640, 360),
                "zero-target" to Rect(20, 30, 0, 0)
            )
        )
        val savedFactory = GenericUI.activeFactory
        GenericUI.initialize(boundsFactory)
        try {
            val window = Window("Owner", Size(1280, 720)).apply {
                windowBounds = Rect(100, 50, 1280, 720)
            }
            val root = Container()
            val videoSurface = Container("video-target")
            root.addChild(videoSurface)
            window.setContent(root)
            window.show(boundsFactory)

            val tracker = PipTargetBoundsTracker()
            tracker.configure(window, videoSurface, 16, 9)

            expect(tracker.lastVisibleTargetScreenRect).toEqual(Rect(140, 110, 640, 360))

            // Simulate Win32 iconic minimize (-32000, -32000). Cached visible rect must be preserved.
            window.setWindowState(WindowState.MINIMIZED)
            window.windowBounds = Rect(-32000, -32000, 160, 28)
            val retained = tracker.captureIfVisible()
            expect(retained).toEqual(Rect(140, 110, 640, 360))

            // Zero-size target falls back cleanly using configured aspect ratio when window is normal.
            val zeroTarget = Container("zero-target")
            root.addChild(zeroTarget)
            zeroTarget.ensureNativeImpl()
            window.restore()
            window.windowBounds = Rect(100, 50, 1000, 600)
            tracker.configure(window, zeroTarget, 4, 3)
            val fallbackRect = (tracker.lastVisibleTargetScreenRect).also { expect(it).toBeNotNull() }!!
            expect(fallbackRect.width >= 160).toBe(true)
            expect(fallbackRect.height >= 90).toBe(true)
            expect(fallbackRect.x).toEqual(120)
            expect(fallbackRect.y).toEqual(80)

            window.close()
        } finally {
            GenericUI.activeFactory = savedFactory
        }

    }


    it("windowTransitionAnimatorInterpolatesAndSupportsCancellation") {

        val animator = PipWindowTransitionAnimator()
        val steps = mutableListOf<Rect>()
        var completedCount = 0

        animator.animateBounds(
            fromRect = Rect(0, 0, 800, 450),
            toRect = Rect(1000, 600, 400, 225),
            durationMs = 160,
            immediate = false,
            onStep = { steps.add(it) },
            onComplete = { completedCount++ }
        )

        expect(animator.isAnimating).toBe(true)
        expect(steps.first()).toEqual(Rect(0, 0, 800, 450))

        Animator.advanceTimeBy(48.0)
        expect(steps.size >= 3).toBe(true)
        val mid = steps.last()
        expect(mid.x in 1..999).toBe(true)
        expect(mid.width in 401..799).toBe(true)
        expect(completedCount).toEqual(0)

        Animator.advanceTimeBy(160.0)
        expect(animator.isAnimating).toBe(false)
        expect(completedCount).toEqual(1)
        expect(steps.last()).toEqual(Rect(1000, 600, 400, 225))

        // Verify cancellation suppresses completion callback.
        var cancelledComplete = 0
        animator.animateBounds(
            fromRect = Rect(100, 100, 400, 225),
            toRect = Rect(500, 500, 200, 112),
            durationMs = 180,
            immediate = false,
            onStep = {},
            onComplete = { cancelledComplete++ }
        )
        expect(animator.isAnimating).toBe(true)
        animator.cancel()
        expect(animator.isAnimating).toBe(false)
        Animator.advanceTimeBy(300.0)
        expect(cancelledComplete).toEqual(0)

        animator.dispose()

    }


    it("pipControlOverlayAutoHidesAfter2000msAndDispatchesActions") {

        var restoreCount = 0
        var closeCount = 0
        var dragCount = 0
        var stagePlayPauseCount = 0
        var playClicks = 0
        var disabledClicks = 0

        val overlay = PipControlOverlay(
            onRestoreRequested = { restoreCount++ },
            onCloseRequested = { closeCount++ },
            onDragMoveRequested = { dragCount++ },
            actions = listOf(
                PipAction(id = "play", label = "Play", icon = PipActionIcon.PLAY) { playClicks++ },
                PipAction(id = "next", label = "Next", icon = PipActionIcon.NEXT, enabled = false) { disabledClicks++ }
            ),
            onPlayPauseRequested = { stagePlayPauseCount++ }
        ).apply {
            setOverlayTitle("Big Buck Bunny")
            applyStyleSheet(PipExtension.composeEffectiveStyleSheet())
        }

        expect(overlay.isChromeVisible).toBe(true)
        expect(overlay.autoHideController.delayMs).toEqual(PipControlOverlay.AUTO_HIDE_DELAY_MS)
        expect(overlay.titleLabel.text).toEqual("Big Buck Bunny")
        expect(overlay.titleLabel.isVisible).toBe(true)
        expect(overlay.actionButtons.size).toEqual(2)

        // Action clicks work and wake HUD without leaking to stage Play/Pause.
        overlay.actionButtons[0].onClick?.invoke()
        overlay.actionButtons[1].onClick?.invoke()
        UiTimerScheduler.advanceTimeBy(OverlayInputRouter.DEFAULT_CLICK_DEBOUNCE_MS + 10)
        expect(playClicks).toEqual(1)
        expect(disabledClicks).toEqual(0)
        expect(stagePlayPauseCount).toEqual(0)

        // Advance 2000ms -> chromeContainer fades out via .hidden while root stays hit-testable for background gestures.
        UiTimerScheduler.advanceTimeBy(2000)
        expect(overlay.isChromeVisible).toBe(false)
        expect(overlay.hasClass("hidden")).toBe(false)
        expect(overlay.chromeContainer.hasClass("hidden")).toBe(true)
        expect(kotlin.math.abs((overlay.chromeContainer.computedStyle?.opacity ?: -1f) - (0.0f)) <= (0.001f)).toBe(true)
        expect(overlay.chromeContainer.computedStyle?.pointerEventsEnabled).toEqual(false)
        expect(overlay.animatedOpacity).toEqual(1.0f)
        expect(overlay.computedStyle?.pointerEventsEnabled).toEqual(true)

        // Pointer down on stage wakes HUD WITHOUT immediately starting window drag.
        overlay.dragSurface.onPointerDown?.invoke(PointerEvent(10f, 10f))
        expect(dragCount).toEqual(0)
        expect(overlay.isChromeVisible).toBe(true)
        expect(overlay.chromeContainer.hasClass("hidden")).toBe(false)
        expect(kotlin.math.abs((overlay.chromeContainer.computedStyle?.opacity ?: -1f) - (1.0f)) <= (0.001f)).toBe(true)

        // Sub-slop movement (< 5px) followed by click toggles stage Play/Pause after 250ms debounce.
        overlay.dragSurface.onPointerMove?.invoke(PointerEvent(12f, 11f))
        expect(dragCount).toEqual(0)
        overlay.dragSurface.onPointerUp?.invoke(PointerEvent(12f, 11f))
        overlay.dragSurface.onClick?.invoke()
        UiTimerScheduler.advanceTimeBy(OverlayInputRouter.DEFAULT_CLICK_DEBOUNCE_MS + 10)
        expect(stagePlayPauseCount).toEqual(1)

        // Drag >= 5px invokes window drag move and suppresses release click so Play/Pause does not toggle.
        overlay.dragSurface.onPointerDown?.invoke(PointerEvent(10f, 10f))
        overlay.dragSurface.onPointerMove?.invoke(PointerEvent(22f, 10f))
        expect(dragCount).toEqual(1)
        overlay.dragSurface.onPointerUp?.invoke(PointerEvent(22f, 10f))
        overlay.dragSurface.onClick?.invoke()
        UiTimerScheduler.advanceTimeBy(OverlayInputRouter.DEFAULT_CLICK_DEBOUNCE_MS + 10)
        expect(stagePlayPauseCount).toEqual(1)

        // Double-clicking stage cancels any pending click and triggers restore by default.
        overlay.dragSurface.onClick?.invoke()
        overlay.dragSurface.onDoubleClick?.invoke()
        UiTimerScheduler.advanceTimeBy(OverlayInputRouter.DEFAULT_CLICK_DEBOUNCE_MS + 10)
        expect(stagePlayPauseCount).toEqual(1)
        expect(restoreCount).toEqual(1)

        overlay.restoreButton.onClick?.invoke()
        overlay.closeButton.onClick?.invoke()
        expect(restoreCount).toEqual(2)
        expect(closeCount).toEqual(1)

        overlay.dispose()

    }


    it("pipControlOverlayWindowedTitleBarModeUsesOverlayWindowTitleBarWithMacosBlurAndZeroRadius") {

        var restoreCount = 0
        var closeCount = 0
        var moveCount = 0

        val pipWindow = object : Window(title = "PiP Window", initialSize = Size(360, 202)) {
            override val isMinimizable: Boolean = false
            override val isMaximizable: Boolean = false
            override val isToolWindow: Boolean = true
            override val titleCapabilities: TitleCapabilities = TitleCapabilities(
                isTitleBarRequired = true,
                defaultControlsPlacement = TitleBarControlsPlacement.LEADING,
                prefersBlurredTranslucentOverlayTitleBar = true
            )

            override fun startSystemMove() {
                moveCount++
            }
        }
        val pipContent = Container("pip-content")
        val overlay = PipControlOverlay(
            onRestoreRequested = { restoreCount++ },
            onCloseRequested = { closeCount++ },
            onDragMoveRequested = { pipWindow.startSystemMove() }
        ).apply {
            setOverlayTitle("macOS Floating Clip")
        }
        val hostBox = OverlayHostBox(
            content = pipContent,
            initialOverlay = overlay
        ).apply {
            setAttribute("borderRadiusPx", "0")
            style.borderRadius = CssCornerRadii.ZERO
        }
        pipWindow.setContent(hostBox)
        hostBox.windowTitleBar.syncFromWindow(pipWindow)
        hostBox.applyStyleSheet(PipExtension.composeEffectiveStyleSheet())

        val bar = overlay.windowTitleBar
        expect(hostBox.windowTitleBar === bar).toBe(true)
        expect(bar.parent === overlay.chromeContainer).toBe(true)
        expect(overlay.windowTitleBarEnabled).toBe(true)
        expect(hostBox.windowTitleBarEnabled).toBe(true)
        expect(hostBox.style.borderRadius).toEqual(CssCornerRadii.ZERO)
        expect(hostBox.getAttribute("borderRadiusPx")).toEqual("0")
        expect(bar.isWindowedTitleBarActive).toBe(true)
        expect(bar.isVisible).toBe(true)
        expect(bar.effectiveHeightPx).toEqual(32)
        expect(bar.resolvedControlsPlacement).toEqual(TitleBarControlsPlacement.LEADING)
        expect(bar.computedStyle?.backdropFilter).toEqual(CssFilter(blur = CssLength.px(22f), saturate = 1.4f))
        expect(bar.titleLabel.text).toEqual("macOS Floating Clip")
        expect(bar.closeButton.isVisible).toBe(true)
        expect(bar.minimizeButton.isVisible).toBe(false)
        expect(bar.maximizeButton.isVisible).toBe(false)
        expect(bar.trailingAccessorySlot.children.contains(overlay.restoreButton)).toBe(true)

        bar.onPointerDown?.invoke(com.nexustools.genericui.event.PointerEvent(40f, 12f))
        expect(moveCount).toEqual(1)

        // Auto-hide toggles .hidden atomically on chromeContainer (containing embedded titlebar) after 2000ms
        UiTimerScheduler.advanceTimeBy(PipControlOverlay.AUTO_HIDE_DELAY_MS)
        expect(overlay.isChromeVisible).toBe(false)
        expect(overlay.chromeContainer.hasClass("hidden")).toBe(true)
        expect(bar.hasClass("hidden")).toBe(false)
        expect(kotlin.math.abs((overlay.chromeContainer.computedStyle?.opacity ?: -1f) - (0.0f)) <= (0.001f)).toBe(true)
        expect(kotlin.math.abs((bar.animatedOpacity) - (1.0f)) <= (0.001f)).toBe(true)

        overlay.restoreButton.onClick?.invoke()
        overlay.closeButton.onClick?.invoke()
        expect(restoreCount).toEqual(1)
        expect(closeCount).toEqual(1)

        hostBox.dispose()
        pipWindow.close()

    }


    it("pipControlOverlayHidesFallbackTitleCloseAndScrimWhenLinuxWmManagesChrome") {

        var restoreCount = 0
        val linuxPipWindow = object : Window(title = "PiP Clip", initialSize = Size(360, 202)) {
            override val isMinimizable: Boolean = false
            override val isMaximizable: Boolean = false
            override val isToolWindow: Boolean = true
            override val titleCapabilities: TitleCapabilities = TitleCapabilities(
                isSupported = true,
                isTitleBarRequired = true,
                supportsCustomTitleBar = false,
                supportsCustomComponents = false
            )
        }
        val pipContent = Container("pip-content")
        val overlay = PipControlOverlay(
            onRestoreRequested = { restoreCount++ }
        ).apply {
            setOverlayTitle("Linux WM Clip")
        }
        val hostBox = OverlayHostBox(
            content = pipContent,
            initialOverlay = overlay
        )
        linuxPipWindow.setContent(hostBox)
        hostBox.windowTitleBar.syncFromWindow(linuxPipWindow)
        overlay.syncTopBarWindowTitleBarOffset()

        expect(overlay.windowTitleBar.isWindowedTitleBarActive).toBe(false)
        expect(overlay.windowTitleBar.isVisible).toBe(false)
        expect(overlay.windowTitleBar.effectiveHeightPx).toEqual(0)
        expect(overlay.fallbackTitleLabel.isVisible).toBe(false)
        expect(overlay.fallbackCloseButton.isVisible).toBe(false)
        expect(overlay.topScrim.isVisible).toBe(false)
        expect(overlay.topBar.isVisible).toBe(true)
        expect(overlay.restoreButton.isVisible).toBe(true)
        expect(overlay.windowTitleBar.trailingAccessorySlot.children.contains(overlay.restoreButton)).toBe(false)

        // Auto-hide fades HUD out and waking restores only restoreButton without duplicate title/close/scrim.
        UiTimerScheduler.advanceTimeBy(PipControlOverlay.AUTO_HIDE_DELAY_MS)
        Animator.flushAll()
        expect(overlay.isChromeVisible).toBe(false)
        expect(overlay.topBar.isVisible).toBe(false)
        expect(overlay.fallbackTitleLabel.isVisible).toBe(false)
        expect(overlay.fallbackCloseButton.isVisible).toBe(false)
        expect(overlay.topScrim.isVisible).toBe(false)

        overlay.showTemporarily()
        Animator.flushAll()
        expect(overlay.isChromeVisible).toBe(true)
        expect(overlay.topBar.isVisible).toBe(true)
        expect(overlay.restoreButton.isVisible).toBe(true)
        expect(overlay.fallbackTitleLabel.isVisible).toBe(false)
        expect(overlay.fallbackCloseButton.isVisible).toBe(false)
        expect(overlay.topScrim.isVisible).toBe(false)

        overlay.restoreButton.onClick?.invoke()
        expect(restoreCount).toEqual(1)

        // Contrast with non-WM-managed fallback (e.g. Web Document PiP where isTitleBarRequired == false):
        val webPipWindow = object : Window(title = "Web PiP", initialSize = Size(360, 202)) {
            override val titleCapabilities: TitleCapabilities = TitleCapabilities(
                isSupported = false,
                isTitleBarRequired = false,
                supportsCustomTitleBar = false,
                supportsCustomComponents = false
            )
        }
        webPipWindow.setContent(hostBox)
        hostBox.windowTitleBar.syncFromWindow(webPipWindow)
        overlay.syncTopBarWindowTitleBarOffset()
        expect(overlay.windowTitleBar.isWindowedTitleBarActive).toBe(false)
        expect(overlay.fallbackTitleLabel.isVisible).toBe(true)
        expect(overlay.fallbackCloseButton.isVisible).toBe(true)
        expect(overlay.topScrim.isVisible).toBe(true)
        expect(overlay.restoreButton.isVisible).toBe(true)

        hostBox.dispose()
        linuxPipWindow.close()
        webPipWindow.close()

    }


    it("fragmentPipHelperDelegationAndLifecycleCallbacks") {

        val backend = FakePipBackend()
        PipRegistry.registerBackendFactory { backend }

        val hostFragment = RecordingPipFragment()
        val childFragment = RecordingPipFragment()
        val grandchildCycleFragment = RecordingPipFragment()

        val videoTarget = Container("video-node").apply {
            htmlTag = "video"
        }

        val hostHelper = FragmentPipHelper(hostFragment)
        val childHelper = FragmentPipHelper(childFragment).apply {
            pipTarget = videoTarget
            configProvider = {
                PipSessionConfig(
                    title = "Child Episode",
                    aspectRatioNumerator = 21,
                    aspectRatioDenominator = 9,
                    pauseOnCloseButton = true
                )
            }
            actionsProvider = {
                listOf(PipAction(id = "pause", label = "Pause", icon = PipActionIcon.PAUSE))
            }
        }
        val cycleHelper = FragmentPipHelper(grandchildCycleFragment)

        var hostPauseCalls = 0
        var childPauseCalls = 0
        hostHelper.onPauseRequested = { hostPauseCalls++ }
        childHelper.onPauseRequested = { childPauseCalls++ }

        // Wire cyclic delegation: host -> child -> cycle -> child (cycle guard must not hang).
        hostHelper.childDelegateResolver = { childHelper }
        childHelper.childDelegateResolver = { cycleHelper }
        cycleHelper.childDelegateResolver = { childHelper }

        expect(hostHelper.effectiveHelper() === cycleHelper).toBe(true)
        // Test clean parent -> child delegation cleanly without cycle:
        childHelper.childDelegateResolver = null
        expect(hostHelper.effectiveHelper() === childHelper).toBe(true)
        expect(hostHelper.resolveEffectiveTarget() === videoTarget).toBe(true)
        expect(hostHelper.resolveEffectiveAspectRatio()).toEqual(21 to 9)
        expect(hostHelper.resolveEffectiveConfig().title).toEqual("Child Episode")
        expect(hostHelper.resolveEffectiveActions().size).toEqual(1)

        val window = Window("Main", Size(800, 600))
        hostHelper.bindWindow(window)
        expect(FragmentPipRegistry.findForFragment(hostFragment) === hostHelper).toBe(true)
        expect(FragmentPipRegistry.findForWindow(window) === hostHelper).toBe(true)

        expect(hostHelper.enterPip()).toBe(true)
        expect(hostHelper.isEnteringPip).toBe(true)
        backend.simulateEntered()
        expect(hostHelper.isEnteringPip).toBe(false)
        expect(hostHelper.isInPipMode).toBe(true)
        expect(childHelper.isInPipMode).toBe(true)
        expect(hostFragment.pipModeEvents).toEqual(listOf(true))
        expect(childFragment.pipModeEvents).toEqual(listOf(true))

        hostHelper.dispatchCloseRequestedFromBackend()
        expect(childPauseCalls).toEqual(1)
        expect(hostPauseCalls).toEqual(0)

        expect(hostHelper.exitPip()).toBe(true)
        expect(hostHelper.isInPipMode).toBe(false)
        expect(childHelper.isInPipMode).toBe(false)
        expect(hostFragment.pipModeEvents).toEqual(listOf(true, false))
        expect(childFragment.pipModeEvents).toEqual(listOf(true, false))

        hostHelper.dispose()
        childHelper.dispose()
        cycleHelper.dispose()
        expect(FragmentPipRegistry.findForFragment(hostFragment)).toBeNull()
        expect(FragmentPipRegistry.findForWindow(window)).toBeNull()
        window.close()

    }


    it("fragmentPipHelperRejectsUnsupportedOrDisabledEnter") {

        val videoOnlyBackend = FakePipBackend(
            capabilities = PipCapabilities(
                isSupported = true,
                supportedContentTypes = setOf(PipContentType.VIDEO)
            )
        )
        PipRegistry.registerBackendFactory { videoOnlyBackend }

        val fragment = RecordingPipFragment()
        val helper = FragmentPipHelper(fragment)
        val plainButton = Button("Not Video")

        // No target yet -> false
        expect(helper.enterPip()).toBe(false)

        // Plain button rejected by video-only backend -> false
        helper.pipTarget = plainButton
        expect(helper.isTargetSupported()).toBe(false)
        expect(helper.enterPip()).toBe(false)

        // Video target accepted unless disabled
        val videoTarget = Container().apply { htmlTag = "video" }
        helper.pipTarget = videoTarget
        expect(helper.isTargetSupported()).toBe(true)
        helper.isEnabledProvider = { false }
        expect(helper.enterPip()).toBe(false)

        helper.dispose()

    }
}
