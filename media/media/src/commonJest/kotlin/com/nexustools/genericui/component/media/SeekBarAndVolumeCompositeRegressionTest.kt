package com.nexustools.genericui.component.media

import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.composite.Composite
import com.nexustools.genericui.component.form.styled.StyledSlider
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.surface.styled.StyledComponent
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.AbstractContainer
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerDragManager
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.media.MediaExtension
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
import com.nexustools.genericui.style.css.CssProperty
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.WindowConfiguration
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private open class MediaRegStubImpl(
    override val componentClassPrefix: String
) : NativeImpl<Any> {
    override val nativeWidget: Any = componentClassPrefix
    override var isDisposed: Boolean = false
    var testBounds: Rect = Rect.ZERO
    private var cls: String = ""
    private var visible: Boolean = true
    private var enabled: Boolean = true
    private var tooltip: String? = null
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
private class MediaRegImageImpl : MediaRegStubImpl("image"), ImageNativeImpl<Any> {
    private var url: String? = null
    private var fit: ObjectFit = ObjectFit.CONTAIN
    override fun setSourceUrl(url: String?) { this.url = url }
    override fun getSourceUrl(): String? = url
    override fun setFallbackText(fallback: String?) {}
    override fun setObjectFit(fit: ObjectFit) { this.fit = fit }
    override fun getObjectFit(): ObjectFit = fit
}
private class MediaRegContainerImpl(prefix: String) : MediaRegStubImpl(prefix), ContainerNativeImpl<Any> {
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}
private class MediaRegWindowImpl : MediaRegStubImpl("window"), WindowNativeImpl<Any> {
    override val supportsCustomTitleBar: Boolean = true
    override val supportsEmbeddedMenuBarInTitleBar: Boolean = true
    override val supportsMultiWindow: Boolean = true
    override val supportsNavbarMenuBar: Boolean = true
    override val supportsMobileNavbarMenuBar: Boolean = false
    private var title: String = "MediaRegTest"
    private var windowSize: Size = Size(800, 600)
    private var windowState: WindowState = WindowState.NORMAL
    private var fullscreen: Boolean = false
    private var undecorated: Boolean = false
    private var alwaysOnTop: Boolean = false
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
private class MediaRegStyledContainerImpl(prefix: String) : MediaRegStubImpl(prefix), StyledContainerNativeImpl<Any> {
    private var visuals = StyledVisualSpec()
    override fun setStyledVisuals(visuals: StyledVisualSpec) { this.visuals = visuals }
    override fun getStyledVisuals(): StyledVisualSpec = visuals
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}
private class MediaRegStyledComponentImpl(prefix: String) : MediaRegStubImpl(prefix), StyledComponentNativeImpl<Any> {
    private var visuals = StyledVisualSpec()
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
private class MediaRegStyledButtonImpl(prefix: String) : MediaRegStubImpl(prefix), StyledButtonNativeImpl<Any> {
    private var text = ""
    private var icon: String? = null
    private var base = StyledVisualSpec()
    private var hover: StyledVisualSpec? = null
    private var focus: StyledVisualSpec? = null
    private var active: StyledVisualSpec? = null
    private var disabled: StyledVisualSpec? = null
    override fun setText(text: String) { this.text = text }
    override fun getText(): String = text
    override fun setIcon(icon: String?) { this.icon = icon }
    override fun getIcon(): String? = icon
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
private class MediaRegFakeFactory : NativeFactory {
    private fun unsupported(): Nothing = throw UnsupportedOperationException("Unused")
    override val backendTarget: BackendTarget = BackendTarget.Swing
    override fun createApplication(): ApplicationNativeImpl<*> = unsupported()
    override fun createWindow(): WindowNativeImpl<*> = MediaRegWindowImpl()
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
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = MediaRegContainerImpl(classPrefix)
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> =
        MediaRegStyledContainerImpl(classPrefix)
    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> =
        MediaRegStyledComponentImpl(classPrefix)
    override fun createBookContainer(): BookContainerNativeImpl<*> = unsupported()
    override fun createScrollView(): ScrollViewNativeImpl<*> = unsupported()
    override fun createDivider(): DividerNativeImpl<*> = unsupported()
    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> = unsupported()
    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = unsupported()
    override fun createImage(): ImageNativeImpl<*> = MediaRegImageImpl()
    override fun createTable(): TableNativeImpl<*> = unsupported()
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> = unsupported()
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> =
        MediaRegStyledButtonImpl(classPrefix)
    override fun createDropdown(): DropdownNativeImpl<*> = unsupported()
    override fun createTextInput(multiline: Boolean): TextInputNativeImpl<*> = unsupported()
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String): StyledTextInputNativeImpl<*> = unsupported()
    override fun createSelect(editable: Boolean): SelectNativeImpl<*> = unsupported()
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
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = unsupported()
}
private fun hostInTestWindow(component: AbstractComponent): Window {
    val hostContainer = Container().apply {
        addChild(component)
    }
    return Window("MediaRegTest", Size(800, 600)).apply {
        setContent(hostContainer)
        show()
    }
}
private fun AbstractComponent.setTestBounds(bounds: Rect) {
    (ensureNativeImpl() as? MediaRegStubImpl)?.testBounds = bounds
}

/**
 * Regression tests for Wave 2.4 (`SeekBar : StyledSlider`, `ExpandingVolumeSlider : Composite`,
 * `media/style.scss`, and zero inline theme/state Kotlin style setters).
 */

@JestSuite
val seekBarAndVolumeCompositeRegressionSuite: JestSuiteNode = jestSuite("SeekBarAndVolumeCompositeRegressionTest") {
    afterEach {

        PointerDragManager.cancelActiveDrag()

    }


    it("testSeekBarExtendsStyledSliderWithPreloadSegmentLastCssZIndexAndPointerClickThrough", timeoutMs = 10_000L) {

        val prevFactory = GenericUI.activeFactory
        GenericUI.initialize(MediaRegFakeFactory())
        try {
            val mediaCss = MediaExtension.defaultStyleSheet()
            expect(mediaCss.rules.isNotEmpty()).toBe(true)

            val seekBar = SeekBar(value = 25.0, min = 0.0, max = 100.0, step = 1.0)
            expect(seekBar is StyledSlider).toBe(true)
            expect(seekBar is Composite).toBe(true)
            expect((seekBar as Any) is AbstractContainer).toBe(false)
            expect(seekBar.hasClass(SeekBar.SEEK_BAR_CLASS)).toBe(true)
            expect(seekBar.hasClass(StyledSlider.DEFAULT_CLASS_PREFIX)).toBe(true)

            val children = seekBar.mediaCompositeChildren()
            expect(children.size).toEqual(4)
            val track = seekBar.mediaTrackButton()
            val progress = seekBar.mediaProgressSegment()
            val knob = seekBar.mediaKnobButton()
            val preload = seekBar.internalPreloadSegment()
            expect(children[0] === track).toBe(true)
            expect(children[1] === progress).toBe(true)
            expect(children[2] === knob).toBe(true)
            expect(children[3] === preload).toBe(true)
            expect(children.last() === preload).toBe(true)
            expect(preload.hasClass(SeekBar.PRELOAD_CLASS)).toBe(true)

            // Zero static/state/theme inline style setters; only dynamic percentage width/left.
            expect(seekBar.style.isEmpty()).toBe(true)
            expect(track.style.isEmpty()).toBe(true)
            expect(preload.style.hasProperty(CssProperty.Z_INDEX)).toBe(false)
            expect(preload.style.hasProperty(CssProperty.POINTER_EVENTS)).toBe(false)
            expect(preload.style.hasProperty(CssProperty.BACKGROUND_COLOR)).toBe(false)
            expect(preload.style.width).toEqual(CssLength.percent(0f))
            expect(progress.style.width).toEqual(CssLength.percent(25f))
            expect(knob.style.left).toEqual(CssLength.percent(25f))

            seekBar.bufferedValue = 80.0
            expect(preload.style.width).toEqual(CssLength.percent(80f))

            seekBar.applyStyleSheet(mediaCss)

            val trackZ = (track.computedStyle?.zIndex).also { expect(it).toBeNotNull() }!!
            val preloadZ = (preload.computedStyle?.zIndex).also { expect(it).toBeNotNull() }!!
            val progressZ = (progress.computedStyle?.zIndex).also { expect(it).toBeNotNull() }!!
            val knobZ = (knob.computedStyle?.zIndex).also { expect(it).toBeNotNull() }!!
            expect(trackZ).toEqual(1)
            expect(preloadZ).toEqual(2)
            expect(progressZ).toEqual(3)
            expect(knobZ).toEqual(4)
            expect(trackZ < preloadZ && preloadZ < progressZ && progressZ < knobZ).toBe(true)

            expect(preload.computedStyle?.pointerEventsEnabled).toEqual(false)
            expect(preload.resolveEffectiveStyle().pointerEventsEnabled).toEqual(false)
            expect(progress.computedStyle?.pointerEventsEnabled).toEqual(false)
            expect(progress.resolveEffectiveStyle().pointerEventsEnabled).toEqual(false)
            expect(track.resolveEffectiveStyle().pointerEventsEnabled).toEqual(true)
            expect(knob.resolveEffectiveStyle().pointerEventsEnabled).toEqual(true)

            // Simulate track geometry (200x24): progress covers 0..50px (25%), preload covers 0..160px (80%),
            // knob sits around 50px (44..56px). Clicking at x = 120px lies over preloadSegment (and right of progressSegment);
            // clicking at x = 20px lies inside BOTH progressSegment and preloadSegment. Pointer-events: none
            // pass-through resolves both clicks cleanly to trackButton.
            val testWindow = hostInTestWindow(seekBar)
            seekBar.setTestBounds(Rect(0, 0, 200, 24))
            track.setTestBounds(Rect(0, 10, 200, 4))
            preload.setTestBounds(Rect(0, 10, 160, 4))
            progress.setTestBounds(Rect(0, 10, 50, 4))
            knob.setTestBounds(Rect(44, 6, 12, 12))

            fun hitTestSeekBarComposite(x: Float, y: Float): AbstractComponent {
                val hit = children
                    .filter { child ->
                        val b = child.getBounds()
                        x >= b.x && x <= (b.x + b.width) && y >= b.y && y <= (b.y + b.height)
                    }
                    .filter { it.resolveEffectiveStyle().pointerEventsEnabled }
                    .maxByOrNull { it.computedStyle?.zIndex ?: 0 }
                return hit ?: seekBar
            }

            // Click over preloadSegment region (x = 120, y = 12) -> hits trackButton -> seeks to 60.0
            val hitOverPreload = hitTestSeekBarComposite(120f, 12f)
            expect(hitOverPreload === track).toBe(true)
            var lastCommit: Double? = null
            seekBar.onSeekCommit = { lastCommit = it }
            hitOverPreload.onPointerDown?.invoke(PointerEvent(x = 120f, y = 12f, screenX = 120f, screenY = 12f))
            expect(seekBar.isScrubbing).toBe(true)
            expect(kotlin.math.abs((seekBar.value) - (60.0)) <= (0.001)).toBe(true)
            hitOverPreload.onPointerUp?.invoke(PointerEvent(x = 120f, y = 12f, screenX = 120f, screenY = 12f))
            expect(seekBar.isScrubbing).toBe(false)
            expect(lastCommit).toEqual(60.0)

            // Click over both progressSegment & preloadSegment region (x = 20, y = 12) -> hits trackButton -> seeks to 10.0
            val hitOverProgressAndPreload = hitTestSeekBarComposite(20f, 12f)
            expect(hitOverProgressAndPreload === track).toBe(true)
            hitOverProgressAndPreload.onPointerDown?.invoke(PointerEvent(x = 20f, y = 12f, screenX = 20f, screenY = 12f))
            expect(seekBar.isScrubbing).toBe(true)
            expect(kotlin.math.abs((seekBar.value) - (10.0)) <= (0.001)).toBe(true)
            hitOverProgressAndPreload.onPointerUp?.invoke(PointerEvent(x = 20f, y = 12f, screenX = 20f, screenY = 12f))
            expect(seekBar.isScrubbing).toBe(false)
            expect(lastCommit).toEqual(10.0)

            seekBar.dispose()
            testWindow.close()
        } finally {
            GenericUI.resetForTests()
            GenericUI.activeFactory = prevFactory
        }

    }


    it("testExpandingVolumeSliderCompositeContainsStyledSliderTogglesMuteClassesAndTracksScrub", timeoutMs = 10_000L) {

        val prevFactory = GenericUI.activeFactory
        GenericUI.initialize(MediaRegFakeFactory())
        try {
            val mediaCss = MediaExtension.defaultStyleSheet()
            expect(mediaCss.rules.isNotEmpty()).toBe(true)

            val vol = ExpandingVolumeSlider(value = 80.0, muted = false)
            expect(vol is Composite).toBe(true)
            expect((vol as Any) is AbstractContainer).toBe(false)
            expect(vol.hasClass(ExpandingVolumeSlider.DEFAULT_CLASS_PREFIX)).toBe(true)

            val internalChildren = vol.mediaCompositeChildren()
            val muteBtn = internalChildren.filterIsInstance<StyledButton>().single()
            val innerSlider = internalChildren.filterIsInstance<StyledSlider>().single()
            val iconStack = internalChildren.filterIsInstance<StyledContainer>().single()
            expect((innerSlider as Any) is SeekBar).toBe(false)
            expect(muteBtn.hasClass(ExpandingVolumeSlider.MUTE_BUTTON_CLASS)).toBe(true)
            expect(innerSlider.hasClass(ExpandingVolumeSlider.SLIDER_CONTROL_CLASS)).toBe(true)
            expect(iconStack.hasClass(ExpandingVolumeSlider.ICON_STACK_CLASS)).toBe(true)

            // Zero static/state/theme inline style setters on Composite, mute button, icon stack, and icon layers
            expect(vol.style.isEmpty()).toBe(true)
            expect(muteBtn.style.isEmpty()).toBe(true)
            expect(iconStack.style.isEmpty()).toBe(true)
            expect(vol.internalIconLayers().all { it.style.isEmpty() }).toBe(true)
            expect(innerSlider.style.isEmpty()).toBe(true)

            vol.applyStyleSheet(mediaCss)

            val mutedCallbacks = mutableListOf<Boolean>()
            val volumeCallbacks = mutableListOf<Float>()
            vol.onMutedChanged = { mutedCallbacks.add(it) }
            vol.onVolumeChanged = { volumeCallbacks.add(it) }

            expect(vol.hasClass(ExpandingVolumeSlider.CLASS_VOLUME_HIGH)).toBe(true)
            expect(vol.hasClass(ExpandingVolumeSlider.CLASS_MUTED)).toBe(false)

            vol.toggleMute()
            expect(vol.isMuted).toBe(true)
            expect(vol.hasClass(ExpandingVolumeSlider.CLASS_MUTED)).toBe(true)
            expect(vol.hasClass(ExpandingVolumeSlider.CLASS_VOLUME_HIGH)).toBe(false)
            expect(mutedCallbacks).toEqual(listOf(true))
            expect(kotlin.math.abs((vol.volume) - (0f)) <= (0.001f)).toBe(true)

            vol.toggleMute()
            expect(vol.isMuted).toBe(false)
            expect(vol.hasClass(ExpandingVolumeSlider.CLASS_VOLUME_HIGH)).toBe(true)
            expect(mutedCallbacks).toEqual(listOf(true, false))
            expect(kotlin.math.abs((vol.volume) - (0.8f)) <= (0.001f)).toBe(true)

            // Volume tiers toggle semantic classes deterministically
            vol.updateVolumeState(45.0, muted = false)
            expect(vol.hasClass(ExpandingVolumeSlider.CLASS_VOLUME_MEDIUM)).toBe(true)
            vol.updateVolumeState(15.0, muted = false)
            expect(vol.hasClass(ExpandingVolumeSlider.CLASS_VOLUME_LOW)).toBe(true)
            vol.updateVolumeState(0.0, muted = false)
            expect(vol.hasClass(ExpandingVolumeSlider.CLASS_VOLUME_ZERO)).toBe(true)

            // Pure CSS :hover & scrubbing state management via StyledSlider (zero Kotlin pointer enter/leave watchers)
            expect(vol.onPointerEnter).toBeNull()
            expect(vol.onPointerLeave).toBeNull()
            expect(vol.isScrubbing).toBe(false)
            expect(vol.isExpanded).toBe(false)
            expect(innerSlider.computedStyle?.width).toEqual(CssLength.px(0))

            vol.dispatchPointerEnter(PointerEvent())
            Animator.flushAll()
            expect(vol.isExpanded).toBe(true)
            expect(vol.hasClass(ExpandingVolumeSlider.EXPANDED_CLASS)).toBe(false)
            expect(innerSlider.computedStyle?.width).toEqual(CssLength.px(92))
            vol.dispatchPointerLeave(PointerEvent())
            Animator.flushAll()
            expect(vol.isExpanded).toBe(false)
            expect(innerSlider.computedStyle?.width).toEqual(CssLength.px(0))

            val testWindow = hostInTestWindow(vol)
            innerSlider.internalTrackButton().setTestBounds(Rect(0, 0, 92, 24))
            vol.beginScrub()
            Animator.flushAll()
            expect(vol.isScrubbing).toBe(true)
            expect(vol.isExpanded).toBe(true)
            expect(vol.hasClass(ExpandingVolumeSlider.SCRUBBING_CLASS)).toBe(true)
            expect(innerSlider.computedStyle?.width).toEqual(CssLength.px(92))

            innerSlider.internalTrackButton().onPointerDown?.invoke(PointerEvent(x = 46f, screenX = 46f))
            vol.endScrub()
            expect(vol.isScrubbing).toBe(false)
            expect(vol.hasClass(ExpandingVolumeSlider.SCRUBBING_CLASS)).toBe(false)
            expect(volumeCallbacks.isNotEmpty()).toBe(true)

            com.nexustools.genericui.event.InputFocusManager.reset()
            try {
                com.nexustools.genericui.event.InputFocusManager.onComponentFocusChanged(vol, true)
                expect(
                    com.nexustools.genericui.component.form.styled.StyledSlider.resolveFocusedSliderForNavigationKey(
                        com.nexustools.genericui.event.KeyEvent("ArrowUp")
                    ) === innerSlider
                ).toBe(true)
            } finally {
                com.nexustools.genericui.event.InputFocusManager.reset()
            }

            vol.dispose()
            testWindow.close()
        } finally {
            GenericUI.resetForTests()
            GenericUI.activeFactory = prevFactory
        }

    }


    it("testSeekBarOnPointerEnterTriggersHoverPreviewImmediatelyOnSelfAndTrackButton") {

        val prevFactory = GenericUI.activeFactory
        GenericUI.initialize(MediaRegFakeFactory())
        try {
            val seekBar = SeekBar(value = 25.0, min = 0.0, max = 100.0, step = 1.0)
            val track = seekBar.mediaTrackButton()
            val knob = seekBar.mediaKnobButton()
            val testWindow = hostInTestWindow(seekBar)
            seekBar.setTestBounds(Rect(0, 0, 200, 24))
            track.setTestBounds(Rect(0, 10, 200, 4))
            knob.setTestBounds(Rect(44, 6, 12, 12))

            val hoverEvents = mutableListOf<Pair<Double, Boolean>>()
            seekBar.onTrackHoverMove = { fraction, isOverKnob ->
                hoverEvents.add(fraction to isOverKnob)
            }

            // Entering SeekBar root immediately emits hover preview without waiting for a move event.
            seekBar.onPointerEnter?.invoke(PointerEvent(x = 120f, y = 12f))
            expect(hoverEvents.size).toEqual(1)
            expect(kotlin.math.abs(hoverEvents[0].first - 0.60) <= 0.001).toBe(true)
            expect(hoverEvents[0].second).toBe(false)

            // Entering trackButton near knob immediately emits hover preview with isOverKnob = true.
            track.onPointerEnter?.invoke(PointerEvent(x = 50f, y = 12f))
            expect(hoverEvents.size).toEqual(2)
            expect(kotlin.math.abs(hoverEvents[1].first - 0.25) <= 0.001).toBe(true)
            expect(hoverEvents[1].second).toBe(true)

            seekBar.dispose()
            testWindow.close()
        } finally {
            GenericUI.resetForTests()
            GenericUI.activeFactory = prevFactory
        }

    }
}
