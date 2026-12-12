package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.action.DropdownButton
import com.nexustools.genericui.component.content.ImageView
import com.nexustools.genericui.component.content.Table
import com.nexustools.genericui.component.dialog.DialogWindow
import com.nexustools.genericui.component.dock.DockArea
import com.nexustools.genericui.component.dock.DockGroup
import com.nexustools.genericui.component.dock.DockPanel
import com.nexustools.genericui.component.dock.DockWorkspace
import com.nexustools.genericui.component.dock.ToolPalette
import com.nexustools.genericui.component.document.BookContainer
import com.nexustools.genericui.component.feedback.ProgressBar
import com.nexustools.genericui.component.feedback.Spinner
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.helper.FragmentNavigationChromeConfig
import com.nexustools.genericui.component.form.CheckBox
import com.nexustools.genericui.component.form.RangeSlider
import com.nexustools.genericui.component.form.Select
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.form.styled.StyledSlider
import com.nexustools.genericui.component.form.styled.StyledTextArea
import com.nexustools.genericui.component.form.styled.StyledTextField
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.Divider
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.lazy.LazyGrid
import com.nexustools.genericui.component.lazy.LazyList
import com.nexustools.genericui.component.lazy.TreeView
import com.nexustools.genericui.component.navigation.BottomNavigationBar
import com.nexustools.genericui.component.navigation.Navbar
import com.nexustools.genericui.component.overlay.Popover
import com.nexustools.genericui.component.shell.ContextMenu
import com.nexustools.genericui.component.shell.Menu
import com.nexustools.genericui.component.shell.MenuBar
import com.nexustools.genericui.component.shell.MenuItem
import com.nexustools.genericui.component.shell.SplitPane
import com.nexustools.genericui.component.surface.CollapsiblePanel
import com.nexustools.genericui.component.surface.styled.StyledComponent
import com.nexustools.genericui.component.tabs.Tab
import com.nexustools.genericui.component.tabs.TabContainer
import com.nexustools.genericui.component.tabs.TabIconPlacement
import com.nexustools.genericui.component.typography.Heading
import com.nexustools.genericui.component.typography.Label
import com.nexustools.genericui.component.typography.MarkdownView
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.AbstractContainer
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.PositionMode
import com.nexustools.genericui.enums.dock.DockPosition
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.ext.alien.impl.*
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.cache.ImageCacheManager
import com.nexustools.genericui.nativeimpl.action.ButtonNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.layout.ContainerNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssBackgroundImage
import com.nexustools.genericui.style.css.CssBackgroundPosition
import com.nexustools.genericui.style.css.CssBackgroundSize
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssCustomPropertyValue
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.css.CssBackgroundRepeat
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.style.ThemeScope
import com.nexustools.genericui.style.policy.StyleEngineMode
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.css.CssVerticalAlign
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

/**
     * Minimal host OS [NativeFactory] representing a native system backend (e.g., Windows / KDE / GTK)
     * whose native implementations are distinct from `*AlienImpl`.
     */
    
private class MockHostOsNativeFactory : NativeFactory {
    override val backendTarget: com.nexustools.genericui.enums.system.BackendTarget =
        com.nexustools.genericui.enums.system.BackendTarget.Windows
    override val backendName: String = "mock-host-os"

    private val delegate = AlienFactory(this)

    inner class HostOsContainerImpl(
        classPrefix: String,
        tagName: String
    ) : ContainerNativeImpl<String> by object : ContainerAlienImpl(classPrefix, tagName) {
        override val nativeWidget: AlienWidgetNode = AlienWidgetNode(classPrefix, tagName)
    } as ContainerNativeImpl<String> {
        val attachedNativeChildren = mutableListOf<NativeImpl<*>>()
        private val inner = ContainerAlienImpl(classPrefix, tagName)
        override val nativeWidget: String = "host-container:$classPrefix:$tagName"
        override val componentClassPrefix: String = classPrefix

        override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {
            if (index < 0 || index >= attachedNativeChildren.size) {
                attachedNativeChildren.add(childImpl)
            } else {
                attachedNativeChildren.add(index, childImpl)
            }
        }

        override fun removeChildNative(childImpl: NativeImpl<*>) {
            attachedNativeChildren.remove(childImpl)
        }

        override fun clearChildrenNative() {
            attachedNativeChildren.clear()
        }
    }

    inner class HostOsButtonImpl(
        override val componentClassPrefix: String = "btn"
    ) : ButtonNativeImpl<String>, NativeImpl<String> by (object : AlienImpl(componentClassPrefix) {} as NativeImpl<String>) {
        override val nativeWidget: String = "host-os-button"
        private var textVal = ""
        private var iconVal: String? = null
        override fun setText(text: String) { textVal = text }
        override fun getText(): String = textVal
        override fun setIcon(icon: String?) { iconVal = icon }
        override fun getIcon(): String? = iconVal
    }

    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> =
        HostOsContainerImpl(classPrefix, "div")

    override fun createContainer(classPrefix: String, tagName: String): ContainerNativeImpl<*> =
        HostOsContainerImpl(classPrefix, tagName)

    override fun createStyledContainer(classPrefix: String, tagName: String) =
        delegate.createStyledContainer(classPrefix, tagName)

    override fun createStyledComponent(classPrefix: String, tagName: String) =
        delegate.createStyledComponent(classPrefix, tagName)

    override fun createButton(classPrefix: String): ButtonNativeImpl<*> =
        HostOsButtonImpl(classPrefix)

    override fun createStyledButton(classPrefix: String) =
        delegate.createStyledButton(classPrefix)

    // Delegate remaining methods to standard implementations for test completeness
    override fun createApplication(): ApplicationNativeImpl<*> = throw UnsupportedOperationException()
    override fun createWindow(): WindowNativeImpl<*> = throw UnsupportedOperationException()
    override fun createMenuBar() = delegate.createMenuBar()
    override fun createMenu() = delegate.createMenu()
    override fun createMenuItem(checkable: Boolean, radio: Boolean) = delegate.createMenuItem(checkable, radio)
    override fun createContextMenu() = delegate.createContextMenu()
    override fun createDockWorkspace() = delegate.createDockWorkspace()
    override fun createDockArea() = delegate.createDockArea()
    override fun createDockGroup() = delegate.createDockGroup()
    override fun createDockPanel() = delegate.createDockPanel()
    override fun createDockWindow() = delegate.createDockWindow()
    override fun createToolPalette() = delegate.createToolPalette()
    override fun createBookContainer() = delegate.createBookContainer()
    override fun createScrollView() = delegate.createScrollView()
    override fun createDivider() = delegate.createDivider()
    override fun createText(tagName: String, classPrefix: String) = delegate.createText(tagName, classPrefix)
    override fun createMarkdownView() = delegate.createMarkdownView()
    override fun createImage() = delegate.createImage()
    override fun createTable() = delegate.createTable()
    override fun createDropdown() = delegate.createDropdown()
    override fun createTextInput(multiline: Boolean) = delegate.createTextInput(multiline)
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String) =
        delegate.createStyledTextInput(multiline, classPrefix)
    override fun createSelect() = delegate.createSelect()
    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean) = delegate.createCheckbox(switchStyle, radioStyle)
    override fun createRangeSlider() = delegate.createRangeSlider()
    override fun createTab(closable: Boolean) = delegate.createTab(closable)
    override fun createTabContainer() = delegate.createTabContainer()
    override fun createNavbar() = delegate.createNavbar()
    override fun createBottomNavigationBar() = delegate.createBottomNavigationBar()
    override fun createProgressBar() = delegate.createProgressBar()
    override fun createSpinner() = delegate.createSpinner()
    override fun createPopover() = delegate.createPopover()
    override fun createDialogWindow() = delegate.createDialogWindow()
    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = throw UnsupportedOperationException()
    override fun createStandardDialogs(): StandardDialogsNativeImpl = throw UnsupportedOperationException()
    override fun createLazyList() = delegate.createLazyList()
    override fun createLazyGrid() = delegate.createLazyGrid()
    override fun createTreeView() = delegate.createTreeView()
    override fun createPermissionManager(): PermissionManagerNativeImpl = throw UnsupportedOperationException()
    override fun createSystemTray(): SystemTrayNativeImpl = throw UnsupportedOperationException()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = throw UnsupportedOperationException()
}

@JestSuite
val alienExtensionSuite: JestSuiteNode = jestSuite("AlienExtensionTest") {
    lateinit var hostFactory: MockHostOsNativeFactory

    beforeEach {

        AlienExtension.useSystemCanvasRenderer()
        hostFactory = MockHostOsNativeFactory()
        GenericUI.initialize(hostFactory, "AlienTestApp")

    }

    afterEach {

        AlienExtension.useSystemCanvasRenderer()

    }


    it("testAlienContainerAndAlienFragmentProvideAlienImplsForAllCommonComponents") {

        val alienContainer = AlienContainer().apply {
            style.width = CssLength.px(800)
            style.height = CssLength.px(600)
        }
        val rawRootImpl = alienContainer.ensureNativeImpl()
        expect(rawRootImpl is AlienHostCanvasContainerAlienImpl).toBe(true)
        val rootImpl = rawRootImpl as AlienHostCanvasContainerAlienImpl
        expect(rootImpl.nativeWidget === rootImpl.hostContainerImpl.nativeWidget).toBe(true)
        expect(rootImpl.node === rootImpl.session.rootNode).toBe(true)
        expect(alienContainer.resolveChildFactory() is AlienFactory).toBe(true)
        // Add all :common component types into AlienContainer and verify each receives its *AlienImpl
        val btn = Button("Primary Action", BootstrapType.PRIMARY).also { alienContainer.addChild(it) }
        val dropdown = DropdownButton("Options").also { alienContainer.addChild(it) }
        val textField = TextField(value = "Hello", placeholder = "Type...").also { alienContainer.addChild(it) }
        val select = Select().also { alienContainer.addChild(it) }
        val checkBox = CheckBox("Enable Feature", checked = true).also { alienContainer.addChild(it) }
        val slider = RangeSlider(minValue = 50.0, min = 0.0, max = 100.0).also { alienContainer.addChild(it) }
        val heading = Heading("Dashboard", level = 1).also { alienContainer.addChild(it) }
        val text = Text("Body paragraph").also { alienContainer.addChild(it) }
        val markdown = MarkdownView("# Title\n- Item").also { alienContainer.addChild(it) }
        val image = ImageView("logo.png").also { alienContainer.addChild(it) }
        val table = Table().also { alienContainer.addChild(it) }
        val nestedContainer = Container().also { alienContainer.addChild(it) }
        val scrollView = ScrollView().also { alienContainer.addChild(it) }
        val divider = Divider().also { alienContainer.addChild(it) }
        val book = BookContainer().also { alienContainer.addChild(it) }
        val collapse = CollapsiblePanel("Advanced").also { alienContainer.addChild(it) }
        val tab = Tab("General").also { alienContainer.addChild(it) }
        val tabContainer = TabContainer().also { alienContainer.addChild(it) }
        val navbar = Navbar("Brand").also { alienContainer.addChild(it) }
        val bottomNav = BottomNavigationBar().also { alienContainer.addChild(it) }
        val progressBar = ProgressBar(0.65f).also { alienContainer.addChild(it) }
        val spinner = Spinner().also { alienContainer.addChild(it) }
        val popover = Popover("Tip").also { alienContainer.addChild(it) }
        val splitPane = SplitPane().also { alienContainer.addChild(it) }
        val menuBar = MenuBar().also { alienContainer.addChild(it) }
        val menu = Menu("File").also { alienContainer.addChild(it) }
        val menuItem = MenuItem("Save").also { alienContainer.addChild(it) }
        val contextMenu = ContextMenu().also { alienContainer.addChild(it) }
        val dialog = DialogWindow("Settings").also { alienContainer.addChild(it) }
        val dockWorkspace = DockWorkspace().also { alienContainer.addChild(it) }
        val dockArea = DockArea(DockPosition.LEFT).also { alienContainer.addChild(it) }
        val dockGroup = DockGroup().also { alienContainer.addChild(it) }
        val dockPanel = DockPanel("Layers").also { alienContainer.addChild(it) }
        val toolPalette = ToolPalette().also { alienContainer.addChild(it) }
        val lazyList = LazyList().also { alienContainer.addChild(it) }
        val lazyGrid = LazyGrid().also { alienContainer.addChild(it) }
        val treeView = TreeView<String>().also { alienContainer.addChild(it) }

        expect(btn.nativeImpl is ButtonAlienImpl).toBe(true)
        expect(dropdown.nativeImpl is DropdownAlienImpl).toBe(true)
        expect(textField.nativeImpl is TextInputAlienImpl).toBe(true)
        expect(select.nativeImpl is SelectAlienImpl).toBe(true)
        expect(checkBox.nativeImpl is CheckboxAlienImpl).toBe(true)
        expect(slider.nativeImpl is RangeSliderAlienImpl).toBe(true)
        expect(heading.nativeImpl is TextAlienImpl).toBe(true)
        expect(text.nativeImpl is TextAlienImpl).toBe(true)
        expect(markdown.nativeImpl is MarkdownViewAlienImpl).toBe(true)
        expect(image.nativeImpl is ImageAlienImpl).toBe(true)
        expect(table.nativeImpl is TableAlienImpl).toBe(true)
        expect(nestedContainer.nativeImpl is ContainerAlienImpl).toBe(true)
        expect(scrollView.nativeImpl is ScrollViewAlienImpl).toBe(true)
        expect(divider.nativeImpl is DividerAlienImpl).toBe(true)
        expect(book.nativeImpl is BookContainerAlienImpl).toBe(true)
        expect(collapse.nativeImpl is ContainerAlienImpl).toBe(true)
        expect(tab.nativeImpl is TabAlienImpl).toBe(true)
        expect(tabContainer.nativeImpl is TabContainerAlienImpl).toBe(true)
        expect(navbar.nativeImpl is NavbarAlienImpl).toBe(true)
        expect(bottomNav.nativeImpl is BottomNavigationBarAlienImpl).toBe(true)
        expect(progressBar.nativeImpl is ProgressBarAlienImpl).toBe(true)
        expect(spinner.nativeImpl is SpinnerAlienImpl).toBe(true)
        expect(popover.nativeImpl is PopoverAlienImpl).toBe(true)
        expect(splitPane.nativeImpl is ContainerAlienImpl).toBe(true)
        expect(menuBar.nativeImpl is MenuBarAlienImpl).toBe(true)
        expect(menu.nativeImpl is MenuAlienImpl).toBe(true)
        expect(menuItem.nativeImpl is MenuItemAlienImpl).toBe(true)
        expect(contextMenu.nativeImpl is ContextMenuAlienImpl).toBe(true)
        expect(dialog.nativeImpl is DialogWindowAlienImpl).toBe(true)
        expect(dockWorkspace.nativeImpl is DockWorkspaceAlienImpl).toBe(true)
        expect(dockArea.nativeImpl is DockAreaAlienImpl).toBe(true)
        expect(dockGroup.nativeImpl is DockGroupAlienImpl).toBe(true)
        expect(dockPanel.nativeImpl is DockPanelAlienImpl).toBe(true)
        expect(toolPalette.nativeImpl is ToolPaletteAlienImpl).toBe(true)
        expect(lazyList.nativeImpl is LazyListAlienImpl).toBe(true)
        expect(lazyGrid.nativeImpl is LazyGridAlienImpl).toBe(true)
        expect(treeView.nativeImpl is TreeViewAlienImpl).toBe(true)
        // Verify AlienFragment also provides AlienFactory and *AlienImpl to its children
        val fragment = object : AlienFragment() {}
        fragment.ensureNativeImpl()
        val fragBtn = Button("Fragment Button").also { fragment.addChild(it) }
        expect(fragBtn.nativeImpl is ButtonAlienImpl).toBe(true)
    }


    it("testUnalienContainerRestoresHostNativeFactoryInsideAlienHierarchy") {

        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(640)
            style.height = CssLength.px(480)
        }
        alienRoot.ensureNativeImpl()

        val alienButton = Button("Alien Button")
        alienRoot.addChild(alienButton)
        expect(alienButton.nativeImpl is ButtonAlienImpl).toBe(true)// Place an UnalienContainer inside the AlienContainer
        val unalien = UnalienContainer()
        unalien.style.width = CssLength.px(300)
        unalien.style.height = CssLength.px(180)
        alienRoot.addChild(unalien)

        // UnalienContainer and its children must use the host OS NativeFactory, NOT AlienImpl!
        expect(unalien.resolveActiveFactory() === hostFactory).toBe(true)
        expect(unalien.resolveChildFactory() === hostFactory).toBe(true)
        expect(unalien.nativeImpl is MockHostOsNativeFactory.HostOsContainerImpl).toBe(true)
        val nativeButtonInsideUnalien = Button("OS Native Button")
        unalien.addChild(nativeButtonInsideUnalien)
        expect(nativeButtonInsideUnalien.nativeImpl is MockHostOsNativeFactory.HostOsButtonImpl).toBe(true)// Verify UnalienContainer was registered as an underlay slot below the Canvas2D
        val session = (alienRoot.renderSession).also { expect(it).toBeNotNull() }!!
        expect(session.underlaySlots.size).toEqual(1)
        expect(session.underlaySlots.first().wrappedNativeImpl === unalien.nativeImpl).toBe(true)

    }


    it("testExtensionUnderlayTransparentHoleCuttingOverdrawingAndMousePassthrough") {

        // Custom mock extension component (representing Canvas3D / VideoPlayer / WebView)
        class MockExtensionCanvas3D : AbstractComponent("canvas-3d", "canvas") {
            init {
                style.width = CssLength.px(200)
                style.height = CssLength.px(150)
            }

            protected override fun createNativeImpl(factory: NativeFactory): NativeImpl<*> =
                hostFactory.createButton("canvas-3d-native")
        }

        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(500)
            style.height = CssLength.px(400)
        }
        alienRoot.ensureNativeImpl()
        val session = (alienRoot.renderSession).also { expect(it).toBeNotNull() }!!

        val extCanvas = MockExtensionCanvas3D()
        alienRoot.addChild(extCanvas)
        expect(session.underlaySlots.size).toEqual(1)
        val slot = session.underlaySlots.first()
        expect(slot.layerMode).toEqual(AlienExtensionLayerMode.CUT_TRANSPARENT_HOLE)

        // Perform layout and repaint on the Canvas2D
        val dirtyRegions = session.forceFullRepaint(16.67f)
        expect(dirtyRegions.isNotEmpty()).toBe(true)

        val slotBounds = slot.node.bounds
        expect(slotBounds.width > 0 && slotBounds.height > 0).toBe(true)

        // 1. Verify a transparent hole (alpha == 0) was cut into the Canvas2D's ImageBuffer at the extension's center!
        val centerX = slotBounds.x + slotBounds.width / 2
        val centerY = slotBounds.y + slotBounds.height / 2
        val pixelAtHole = session.canvas2D.imageBuffer.getPixel(centerX, centerY)
        expect(pixelAtHole.a).toEqual(0)

        // 2. Verify mouse/pointer passthrough at the uncovered hole routes to the underlay slot
        expect(session.eventDispatcher.isPointPassthroughToUnderlay(centerX.toFloat(), centerY.toFloat())).toBe(true)
        session.eventDispatcher.dispatchPointerDown(PointerEvent(x = centerX.toFloat(), y = centerY.toFloat()))
        session.eventDispatcher.dispatchPointerUp(PointerEvent(x = centerX.toFloat(), y = centerY.toFloat()))
        expect(slot.passthroughPointerDownCount).toEqual(1)
        expect(slot.passthroughPointerUpCount).toEqual(1)

        // 3. Now add a higher-Z Alien overlay button positioned directly over the extension hole
        var overlayClicked = 0
        val overlayButton = Button("Floating Overlay", BootstrapType.DANGER).apply {
            style.position = CssPosition.ABSOLUTE
            style.left = CssLength.px(slotBounds.x + 10)
            style.top = CssLength.px(slotBounds.y + 10)
            style.width = CssLength.px(120)
            style.height = CssLength.px(40)
            style.zIndex = 10
            onClick = { overlayClicked++ }
        }
        alienRoot.addChild(overlayButton)
        session.forceFullRepaint(16.67f)

        val overlayHitX = (slotBounds.x + 30).toFloat()
        val overlayHitY = (slotBounds.y + 25).toFloat()

        // Where the higher-Z Alien overlay button sits above the hole, passthrough must be false and the Alien button receives the click!
        expect(session.eventDispatcher.isPointPassthroughToUnderlay(overlayHitX, overlayHitY)).toBe(false)
        val pixelAtOverlay = session.canvas2D.imageBuffer.getPixel(overlayHitX.toInt(), overlayHitY.toInt())
        expect(pixelAtOverlay.a > 0).toBe(true)

        session.eventDispatcher.dispatchPointerDown(PointerEvent(x = overlayHitX, y = overlayHitY))
        session.eventDispatcher.dispatchPointerUp(PointerEvent(x = overlayHitX, y = overlayHitY))
        expect(overlayClicked).toEqual(1)

    }


    it("testRepaintManagerDirtyRegionTrackingAndCssTransitions") {

        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(600)
            style.height = CssLength.px(400)
        }
        alienRoot.ensureNativeImpl()
        val session = (alienRoot.renderSession).also { expect(it).toBeNotNull() }!!

        val button = Button("Hover Me", BootstrapType.PRIMARY).apply {
            style.width = CssLength.px(140)
            style.height = CssLength.px(42)
        }
        alienRoot.addChild(button)

        // Initial full viewport paint
        val initialRegions = session.forceFullRepaint(0f)
        expect(initialRegions.size).toEqual(1)
        expect(initialRegions.first()).toEqual(Rect(0, 0, 600, 400))

        // No changes -> draining dirty regions should be empty
        val idleRegions = session.repaintIfDirty(0f)
        expect(idleRegions.isEmpty()).toBe(true)

        // Hover over button -> only the button's padded dirty region should be repainted, and Bootstrap's .15s hover transition should start!
        val btnImpl = (button.nativeImpl).also { expect(it is ButtonAlienImpl).toBe(true) } as ButtonAlienImpl
        val btnBounds = btnImpl.getBounds()
        val baseColor = btnImpl.node.resolveVisualStyle().backgroundColor
        expect(baseColor).toEqual(AlienBootstrapThemeTokens.PRIMARY)

        btnImpl.setHoveredState(true)
        expect(session.repaintManager.updateTracker.hasDirtyRegions).toBe(true)

        // Step 75ms (halfway through the 150ms Bootstrap hover transition)
        val partialRegions = session.repaintIfDirty(75f)
        expect(partialRegions.size).toEqual(1)
        expect(partialRegions.first().width < 600).toBe(true)

        val midHoverColor = btnImpl.node.resolveVisualStyle().backgroundColor
        // Mid-transition color should be interpolated between PRIMARY (#0d6efd) and PRIMARY_HOVER (#0b5ed7)
        expect(midHoverColor.b in AlienBootstrapThemeTokens.PRIMARY_HOVER.b..AlienBootstrapThemeTokens.PRIMARY.b).toBe(true)

        // Step remaining 100ms to finish transition
        session.repaintIfDirty(100f)
        val finalHoverColor = btnImpl.node.resolveVisualStyle().backgroundColor
        expect(finalHoverColor).toEqual(AlienBootstrapThemeTokens.PRIMARY_HOVER)

    }


    it("testCssCustomVariablesAndThemeInheritance") {

        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(400)
            style.height = CssLength.px(300)
        }
        val rootImpl = (alienRoot.ensureNativeImpl()).also { expect(it is AlienHostCanvasContainerAlienImpl).toBe(true) } as AlienHostCanvasContainerAlienImpl
        rootImpl.node.attributes["--bs-primary"] = "#ff5500"

        val btn = Button("Themed Button", BootstrapType.PRIMARY)
        alienRoot.addChild(btn)
        val btnImpl = (btn.nativeImpl).also { expect(it is ButtonAlienImpl).toBe(true) } as ButtonAlienImpl
        val style = btnImpl.node.resolveVisualStyle()
        expect(style.backgroundColor).toEqual(RgbaColor(255, 85, 0, 255))

    }


    it("testWebTargetPassThroughForwardsDirectlyToParentFactory") {

        // Simulate Web target bridge
        AlienExtension.platformBridge = object : AlienPlatformBridge {
            override val isWebPassThrough: Boolean = true
            override fun resolveChildFactory(
                alienRoot: AbstractContainer,
                parentFactory: NativeFactory?,
                sessionProvider: () -> AlienRenderSession?
            ): NativeFactory? = parentFactory

            override fun createAlienRootContainerImpl(
                alienRoot: AbstractContainer,
                hostFactory: NativeFactory,
                sessionProvider: () -> AlienRenderSession
            ): ContainerNativeImpl<*> =
                hostFactory.createContainer(alienRoot.componentClassPrefix, alienRoot.htmlTag)
        }

        val alienContainer = AlienContainer()
        val rootImpl = alienContainer.ensureNativeImpl()
        // On Web, AlienContainer uses the host/Web factory directly with no AlienRenderSession or Canvas2D
        expect(rootImpl is MockHostOsNativeFactory.HostOsContainerImpl).toBe(true)
        expect(alienContainer.resolveChildFactory() === hostFactory).toBe(true)

        val childBtn = Button("Web Native DOM Button")
        alienContainer.addChild(childBtn)
        expect(childBtn.nativeImpl is MockHostOsNativeFactory.HostOsButtonImpl).toBe(true)
    }


    it("testAlienScrollFragmentScrollStateAndLayoutOffset") {

        val scrollFragment = object : AlienScrollFragment() {}
        scrollFragment.style.width = CssLength.px(400)
        scrollFragment.style.height = CssLength.px(300)
        scrollFragment.ensureNativeImpl()

        var observedX = -1
        var observedY = -1
        scrollFragment.onScroll { sx, sy ->
            observedX = sx
            observedY = sy
        }

        scrollFragment.setContentSize(800, 1200)
        expect(scrollFragment.contentWidth).toEqual(800)
        expect(scrollFragment.contentHeight).toEqual(1200)

        scrollFragment.scrollTo(120, 250)
        expect(scrollFragment.scrollX).toEqual(120)
        expect(scrollFragment.scrollY).toEqual(250)
        expect(observedX).toEqual(120)
        expect(observedY).toEqual(250)
        expect(scrollFragment.renderSession?.rootNode?.scrollOffsetX).toEqual(120)
        expect(scrollFragment.renderSession?.rootNode?.scrollOffsetY).toEqual(250)

        scrollFragment.scrollToBottom()
        expect(scrollFragment.scrollY).toEqual(900)
        expect(observedY).toEqual(900)

    }


    it("testBackgroundImageRenderingOnAlienFragmentAndAlienContainer") {

        AlienBootstrapPainter.clearBackgroundImageCache()
        val testBg = ImageBuffer(16, 16).apply {
            fill(RgbaColor(210, 45, 90, 255))
        }
        ImageCacheManager.putInCache("bg.jpg?2", testBg)

        val fragment = object : AlienFragment() {}
        expect(fragment.htmlTag).toEqual("genericui:fragment")
        fragment.htmlTag = "genericui:app"
        fragment.style.width = CssLength.px(200)
        fragment.style.height = CssLength.px(150)
        fragment.applyComputedStyle(
            ComputedStyle(
                backgroundImage = CssBackgroundImage.fromUrl("bg.jpg?2"),
                backgroundSize = CssBackgroundSize.COVER,
                backgroundPosition = CssBackgroundPosition.CENTER,
                backgroundRepeat = CssBackgroundRepeat.NO_REPEAT
            )
        )
        fragment.ensureNativeImpl()
        val session = (fragment.renderSession).also { expect(it).toBeNotNull() }!!
        session.forceFullRepaint(0f)

        val sampled = session.canvas2D.imageBuffer.getPixel(100, 75)
        expect(sampled.r).toEqual(210)
        expect(sampled.g).toEqual(45)
        expect(sampled.b).toEqual(90)
        expect(sampled.a).toEqual(255)

        val container = AlienContainer().apply {
            style.width = CssLength.px(120)
            style.height = CssLength.px(80)
            applyComputedStyle(
                ComputedStyle(
                    backgroundImage = CssBackgroundImage.fromUrl("bg.jpg?2"),
                    backgroundRepeat = CssBackgroundRepeat.NO_REPEAT,
                    backgroundPosition = CssBackgroundPosition.CENTER,
                    backgroundSize = CssBackgroundSize.of(CssLength.percent(100f), CssLength.percent(100f))
                )
            )
        }
        container.ensureNativeImpl()
        val containerSession = (container.renderSession).also { expect(it).toBeNotNull() }!!
        containerSession.forceFullRepaint(0f)
        val containerPixel = containerSession.canvas2D.imageBuffer.getPixel(60, 40)
        expect(containerPixel.r).toEqual(210)
        expect(containerPixel.g).toEqual(45)
        expect(containerPixel.b).toEqual(90)

    }


    it("testContextMenuSeparatorAndAbsoluteShrinkWrapLayout") {

        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(1024)
            style.height = CssLength.px(768)
        }
        alienRoot.ensureNativeImpl()

        val menu = Container("menu").apply {
            addClass("menu")
            applyComputedStyle(
                ComputedStyle(
                    position = CssPosition.ABSOLUTE,
                    left = CssLength.percent(50f),
                    top = CssLength.percent(50f),
                    transform = CssTransform.translate(CssLength.percent(-50f), CssLength.percent(-50f)),
                    minWidth = CssLength.px(300f)
                )
            )
        }
        val btn = Button("Play Game").apply {
            applyComputedStyle(ComputedStyle(display = CssDisplay.BLOCK))
        }
        val sep = Divider()
        menu.addChild(btn)
        menu.addChild(sep)
        alienRoot.addChild(menu)

        val menuBounds = (menu.nativeImpl).also { expect(it).toBeNotNull() }!!.getBounds()
        expect(menuBounds.width).toEqual(300)
        expect(menuBounds.x).toEqual((1024 - 300) / 2)

    }


    it("testAlienImplProviderSharedDelegationAndContract", timeoutMs = 10000L) {

        val alienContainer = AlienContainer()
        val alienFragment = object : AlienFragment() {}
        val alienScrollFragment = object : AlienScrollFragment() {}
        val alienHostFragment = AlienFragmentHostFragment()
        val unalien = UnalienContainer()

        expect(alienFragment.htmlTag).toEqual("genericui:fragment")
        expect(alienScrollFragment.htmlTag).toEqual("genericui:fragment")
        expect(alienHostFragment.htmlTag).toEqual("genericui:fragment")

        expect(alienContainer is IAlien).toBe(true)
        expect(alienContainer is ThemeScope).toBe(true)
        expect(alienFragment is IAlien).toBe(true)
        expect(alienScrollFragment is IAlien).toBe(true)
        expect(alienHostFragment is IAlien).toBe(true)
        expect(alienContainer.styleEngineMode).toEqual(StyleEngineMode.CUSTOM)
        expect(alienFragment.styleEngineMode).toEqual(StyleEngineMode.CUSTOM)
        expect(alienScrollFragment.styleEngineMode).toEqual(StyleEngineMode.CUSTOM)
        expect(alienHostFragment.styleEngineMode).toEqual(StyleEngineMode.CUSTOM)
        expect(unalien.styleEngineMode).toEqual(StyleEngineMode.NATIVE)

        val seenThemes = mutableListOf<ThemeMode?>()
        val disposable = alienContainer.addThemeModeListener { seenThemes.add(it) }
        alienContainer.themeMode = ThemeMode.DARK
        alienContainer.themeMode = ThemeMode.LIGHT
        disposable.dispose()
        alienContainer.themeMode = ThemeMode.DARK
        expect(seenThemes).toEqual(listOf(ThemeMode.DARK, ThemeMode.LIGHT))

        AlienExtension.setExtensionLayerMode(unalien, AlienExtensionLayerMode.DRAW_OVER)
        expect(AlienExtension.getExtensionLayerMode(unalien)).toEqual(AlienExtensionLayerMode.DRAW_OVER)
        expect(unalien.getAttribute("data-alien-layer-mode")).toEqual(AlienExtensionLayerMode.DRAW_OVER.name)

        val splitNode = AlienWidgetNode(componentClassPrefix = "split-pane", tagName = "genericui:splitpane")
        val lazyGridNode = AlienWidgetNode(componentClassPrefix = "lazy-grid", tagName = "div")
        val vstackNode = AlienWidgetNode(componentClassPrefix = "vstack", tagName = "div")
        expect(splitNode.layoutKind).toEqual(AlienLayoutKind.SPLIT_PANE)
        expect(splitNode.layoutDelegate).toBeNotNull()
        expect(lazyGridNode.layoutKind).toEqual(AlienLayoutKind.LAZY_GRID)
        expect(lazyGridNode.layoutDelegate).toBeNotNull()
        expect(vstackNode.layoutKind).toEqual(AlienLayoutKind.VERTICAL_STACK)
        expect(vstackNode.layoutKind.defaultStackGapPx).toEqual(8)

        val rawContainer = Container()
        val provider = AlienImplProvider(rawContainer)
        val providerAsAny: Any = provider
        expect(providerAsAny is IAlien).toBe(false)
        expect(provider.isAlienModeActive).toBe(true)
        expect(provider.isBootstrapStyleSheetEnabled).toBe(true)

        var customCreatorInvoked = false
        alienContainer.registerAlienComponentImpl(Button::class) {
            customCreatorInvoked = true
            ButtonAlienImpl(componentClassPrefix = "custom-btn", session = alienContainer.renderSession)
        }
        alienContainer.ensureNativeImpl()
        expect(alienContainer.alienSession === alienContainer.renderSession).toBe(true)
        expect(alienContainer.isAlienModeActive).toBe(true)
        alienContainer.requestAlienRepaint()
        expect(customCreatorInvoked).toBe(false)

    }


    it("testAlienFragmentHostFragmentNavigationAndOnResizePropagation") {

        var homeResizedW = 0
        var homeResizedH = 0
        var settingsResizedW = 0
        var settingsResizedH = 0

        class HomeFragment : Fragment() {
            val actionButton = Button("Go to Settings", BootstrapType.PRIMARY)
            init {
                addChild(actionButton)
            }
            override fun onResize(viewportWidth: Int, viewportHeight: Int) {
                super.onResize(viewportWidth, viewportHeight)
                homeResizedW = viewportWidth
                homeResizedH = viewportHeight
            }
        }

        class SettingsAlienFragment : AlienFragment() {
            val saveButton = Button("Save Settings", BootstrapType.SUCCESS)
            init {
                addChild(saveButton)
            }
            override fun onResize(viewportWidth: Int, viewportHeight: Int) {
                super.onResize(viewportWidth, viewportHeight)
                settingsResizedW = viewportWidth
                settingsResizedH = viewportHeight
            }
        }

        var hostOnResizeCount = 0
        val hostFragment = object : AlienFragmentHostFragment(
            appTitle = "Alien Host App",
            navigationChrome = FragmentNavigationChromeConfig(
                showBackButton = true,
                showForwardButton = true,
                preferTitleBarNavigation = false
            )
        ) {
            override fun onResize(viewportWidth: Int, viewportHeight: Int) {
                super.onResize(viewportWidth, viewportHeight)
                hostOnResizeCount++
            }
        }
        hostFragment.style.width = CssLength.px(960)
        hostFragment.style.height = CssLength.px(540)

        hostFragment.registerRoute("home", HomeFragment::class, title = "Home") { HomeFragment() }
        hostFragment.registerRoute("settings", SettingsAlienFragment::class, title = "Settings") { SettingsAlienFragment() }

        val rootImpl = hostFragment.ensureNativeImpl()
        expect(rootImpl is AlienHostCanvasContainerAlienImpl).toBe(true)
        val session = (hostFragment.renderSession).also { expect(it).toBeNotNull() }!!
        expect(hostFragment.alienSession === session).toBe(true)
        expect(session.viewportWidth).toEqual(960)
        expect(session.viewportHeight).toEqual(540)
        expect(hostOnResizeCount >= 1).toBe(true)

        val home = hostFragment.navigateToRoute("home") as HomeFragment
        expect(hostFragment.currentFragment === home).toBe(true)
        expect(home.nativeImpl is ContainerAlienImpl).toBe(true)
        expect(home.actionButton.nativeImpl is ButtonAlienImpl).toBe(true)
        expect(homeResizedW).toEqual(960)
        expect(homeResizedH).toEqual(540)

        val settings = hostFragment.navigateToRoute("settings") as SettingsAlienFragment
        expect(hostFragment.currentFragment === settings).toBe(true)
        expect(hostFragment.canGoBack).toBe(true)
        expect(settings.nativeImpl is ContainerAlienImpl).toBe(true)
        expect(settings.saveButton.nativeImpl is ButtonAlienImpl).toBe(true)
        expect(settings.getOrCreateRenderSession() === session).toBe(true)

        // Resize the AlienFragmentHostFragment and verify propagation to session and active child fragment
        hostFragment.onResize(1280, 720)
        expect(session.viewportWidth).toEqual(1280)
        expect(session.viewportHeight).toEqual(720)
        expect(settingsResizedW).toEqual(1280)
        expect(settingsResizedH).toEqual(720)

        // Pop back to HomeFragment and verify resize state and back/forward navigation
        expect(hostFragment.popBackStack()).toBe(true)
        expect(hostFragment.currentFragment === home).toBe(true)
        expect(hostFragment.canGoForward).toBe(true)
        expect(homeResizedW).toEqual(1280)
        expect(homeResizedH).toEqual(720)

        expect(hostFragment.goForward()).toBe(true)
        expect(hostFragment.currentFragment === settings).toBe(true)

    }


    it("testStackShrinkCrossAxisAndSingleAxisImageAspectRatio") {

        val wideBannerBuf = ImageBuffer(800, 400).apply {
            fill(RgbaColor(40, 120, 220, 255))
        }
        ImageCacheManager.putInCache("wide-banner.png", wideBannerBuf)

        val tallPosterBuf = ImageBuffer(400, 800).apply {
            fill(RgbaColor(220, 80, 40, 255))
        }
        ImageCacheManager.putInCache("tall-poster.png", tallPosterBuf)

        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(1000)
            style.height = CssLength.px(800)
        }
        alienRoot.ensureNativeImpl()
        val session = (alienRoot.renderSession).also { expect(it).toBeNotNull() }!!

        // 1. VStack with a 200px non-shrinking button and an 800x400 ImageView with shrinkCrossAxis = true
        val vstack = com.nexustools.genericui.component.layout.VStack(gapPx = 0).apply {
            applyComputedStyle(ComputedStyle(display = CssDisplay.INLINE_BLOCK))
        }
        val vBtn = Button("Action").apply {
            style.width = CssLength.px(200)
            style.height = CssLength.px(40)
        }
        val vImg = ImageView("wide-banner.png")
        vstack.addChild(vBtn)
        vstack.addChild(vImg, com.nexustools.genericui.component.layout.StackConstraint.shrinkCrossAxis())
        alienRoot.addChild(vstack)

        // 2. HStack with a 60px-tall non-shrinking button and a 400x800 ImageView with shrinkCrossAxis = true
        val hstack = com.nexustools.genericui.component.layout.HStack(gapPx = 0)
        val hBtn = Button("Side").apply {
            style.width = CssLength.px(100)
            style.height = CssLength.px(60)
        }
        val hImg = ImageView("tall-poster.png")
        hstack.addChild(hBtn)
        hstack.addChild(hImg, com.nexustools.genericui.component.layout.StackConstraint.shrinkCrossAxis())
        alienRoot.addChild(hstack)

        // 3. Single-axis CSS height (`height: 235px`, width unset) on a 2:1 aspect-ratio image
        val fixedHeightImg = ImageView("wide-banner.png").apply {
            applyComputedStyle(ComputedStyle(height = CssLength.px(235)))
        }
        alienRoot.addChild(fixedHeightImg)

        session.forceFullRepaint(0f)

        val vImgBounds = (vImg.nativeImpl).also { expect(it).toBeNotNull() }!!.getBounds()
        expect(vImgBounds.width).toEqual(200)
        expect(vImgBounds.height).toEqual(100)

        val hImgBounds = (hImg.nativeImpl).also { expect(it).toBeNotNull() }!!.getBounds()
        expect(hImgBounds.height).toEqual(60)
        expect(hImgBounds.width).toEqual(30)

        val fixedHeightBounds = (fixedHeightImg.nativeImpl).also { expect(it).toBeNotNull() }!!.getBounds()
        expect(fixedHeightBounds.height).toEqual(235)
        expect(fixedHeightBounds.width).toEqual(470)

    }


    it("testResponsiveBootstrapDisplayClassesAndRow12ColumnWrapping") {

        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(500)
            style.height = CssLength.px(600)
        }
        alienRoot.ensureNativeImpl()
        val session = (alienRoot.renderSession).also { expect(it).toBeNotNull() }!!

        val desktopOnly = Container().apply {
            addClass("d-none")
            addClass("d-md-flex")
            style.width = CssLength.px(200)
            style.height = CssLength.px(40)
        }
        val mobileOnly = Container().apply {
            addClass("d-flex")
            addClass("d-md-none")
            style.width = CssLength.px(200)
            style.height = CssLength.px(40)
        }
        val row = Container("row").apply {
            addClass("row")
        }
        val col1 = Container().apply {
            addClass("col-12")
            addClass("col-md-6")
            style.height = CssLength.px(50)
        }
        val col2 = Container().apply {
            addClass("col-12")
            addClass("col-md-6")
            style.height = CssLength.px(50)
        }
        val col3 = Container().apply {
            addClass("col-12")
            addClass("col-md-6")
            style.height = CssLength.px(50)
        }
        row.addChild(col1)
        row.addChild(col2)
        row.addChild(col3)
        alienRoot.addChild(desktopOnly)
        alienRoot.addChild(mobileOnly)
        alienRoot.addChild(row)

        // At 500px (< 768px md breakpoint):
        session.forceFullRepaint(0f)
        expect((desktopOnly.nativeImpl).also { expect(it).toBeNotNull() }!!.getBounds().width).toEqual(0)
        expect((mobileOnly.nativeImpl).also { expect(it).toBeNotNull() }!!.getBounds().width > 0).toBe(true)

        val b1Mobile = (col1.nativeImpl).also { expect(it).toBeNotNull() }!!.getBounds()
        val b2Mobile = (col2.nativeImpl).also { expect(it).toBeNotNull() }!!.getBounds()
        val b3Mobile = (col3.nativeImpl).also { expect(it).toBeNotNull() }!!.getBounds()
        expect(b2Mobile.y >= b1Mobile.bottom).toBe(true)
        expect(b3Mobile.y >= b2Mobile.bottom).toBe(true)

        // Resize to 900px (>= 768px md breakpoint):
        session.resizeViewport(900, 600)
        session.forceFullRepaint(0f)
        expect((desktopOnly.nativeImpl).also { expect(it).toBeNotNull() }!!.getBounds().width > 0).toBe(true)
        expect((mobileOnly.nativeImpl).also { expect(it).toBeNotNull() }!!.getBounds().width).toEqual(0)

        val b1Desktop = (col1.nativeImpl).also { expect(it).toBeNotNull() }!!.getBounds()
        val b2Desktop = (col2.nativeImpl).also { expect(it).toBeNotNull() }!!.getBounds()
        val b3Desktop = (col3.nativeImpl).also { expect(it).toBeNotNull() }!!.getBounds()
        expect(b2Desktop.y).toEqual(b1Desktop.y)
        expect(b2Desktop.x >= b1Desktop.right).toBe(true)
        expect(b3Desktop.y >= b1Desktop.bottom).toBe(true)

    }


    it("testDisplayTableRelativeOffsetsAndVerticalAlignBottom") {

        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(300)
            style.height = CssLength.px(300)
        }
        alienRoot.ensureNativeImpl()
        val session = (alienRoot.renderSession).also { expect(it).toBeNotNull() }!!

        val tableTrack = Container().apply {
            applyComputedStyle(
                ComputedStyle(
                    display = CssDisplay.TABLE,
                    position = CssPosition.RELATIVE,
                    left = CssLength.px(-100),
                    top = CssLength.px(12)
                )
            )
        }
        val cell1 = Container().apply {
            applyComputedStyle(ComputedStyle(display = CssDisplay.TABLE_CELL, width = CssLength.px(150), height = CssLength.px(60)))
        }
        val cell2 = Container().apply {
            applyComputedStyle(ComputedStyle(display = CssDisplay.TABLE_CELL, width = CssLength.px(150), height = CssLength.px(60)))
        }
        val cell3 = Container().apply {
            applyComputedStyle(ComputedStyle(display = CssDisplay.TABLE_CELL, width = CssLength.px(150), height = CssLength.px(60)))
        }
        tableTrack.addChild(cell1)
        tableTrack.addChild(cell2)
        tableTrack.addChild(cell3)
        alienRoot.addChild(tableTrack)

        val bottomAlignedBar = Container().apply {
            applyComputedStyle(
                ComputedStyle(
                    height = CssLength.px(80),
                    verticalAlign = CssVerticalAlign.BOTTOM
                )
            )
        }
        val inlineBtn = Button("Bottom Inline").apply {
            applyComputedStyle(ComputedStyle(display = CssDisplay.INLINE_BLOCK, width = CssLength.px(90), height = CssLength.px(30)))
        }
        bottomAlignedBar.addChild(inlineBtn)
        alienRoot.addChild(bottomAlignedBar)

        session.forceFullRepaint(0f)

        val trackBounds = (tableTrack.nativeImpl).also { expect(it).toBeNotNull() }!!.getBounds()
        expect(trackBounds.width).toEqual(450)
        expect(trackBounds.x).toEqual(-100)
        expect(trackBounds.y).toEqual(12)

        val c1Bounds = (cell1.nativeImpl).also { expect(it).toBeNotNull() }!!.getBounds()
        val c2Bounds = (cell2.nativeImpl).also { expect(it).toBeNotNull() }!!.getBounds()
        val c3Bounds = (cell3.nativeImpl).also { expect(it).toBeNotNull() }!!.getBounds()
        expect(c1Bounds.x).toEqual(-100)
        expect(c2Bounds.x).toEqual(50)
        expect(c3Bounds.x).toEqual(200)

        val barBounds = (bottomAlignedBar.nativeImpl).also { expect(it).toBeNotNull() }!!.getBounds()
        val btnBounds = (inlineBtn.nativeImpl).also { expect(it).toBeNotNull() }!!.getBounds()
        expect(btnBounds.bottom).toEqual(barBounds.bottom)

    }


    it("testOverflowHiddenCanvasClippingInverseScaleHitTestingAndDragClickSuppression") {

        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(400)
            style.height = CssLength.px(300)
        }
        alienRoot.ensureNativeImpl()
        val session = (alienRoot.renderSession).also { expect(it).toBeNotNull() }!!

        // 1. overflow: hidden container at (0, 0, 120, 80) with an off-screen child at left: 160px
        val clipBox = Container().apply {
            applyComputedStyle(
                ComputedStyle(
                    position = CssPosition.ABSOLUTE,
                    left = CssLength.px(0),
                    top = CssLength.px(0),
                    width = CssLength.px(120),
                    height = CssLength.px(80),
                    overflow = OverflowBehavior.HIDDEN
                )
            )
        }
        var clippedChildClicked = 0
        val offscreenBtn = Button("Offscreen", BootstrapType.DANGER).apply {
            applyComputedStyle(
                ComputedStyle(
                    position = CssPosition.ABSOLUTE,
                    left = CssLength.px(160),
                    top = CssLength.px(10),
                    width = CssLength.px(80),
                    height = CssLength.px(40)
                )
            )
            onClick = { clippedChildClicked++ }
        }
        clipBox.addChild(offscreenBtn)
        alienRoot.addChild(clipBox)

        // 2. Scaled button: 200x100 at (100, 100) with transform: scale(0.5) -> visual bounds are (150..250, 125..175)
        var scaledClicked = 0
        val scaledBtn = Button("Scaled", BootstrapType.SUCCESS).apply {
            applyComputedStyle(
                ComputedStyle(
                    position = CssPosition.ABSOLUTE,
                    left = CssLength.px(100),
                    top = CssLength.px(100),
                    width = CssLength.px(200),
                    height = CssLength.px(100),
                    transform = CssTransform.scale(0.5f)
                )
            )
            onClick = { scaledClicked++ }
        }
        alienRoot.addChild(scaledBtn)

        session.forceFullRepaint(0f)

        // Verify offscreen child inside overflow: hidden is NOT hit at (180, 25)
        val hitAtOffscreen = session.eventDispatcher.hitTest(180f, 25f)
        expect(hitAtOffscreen).toBeNotNull(); if (hitAtOffscreen == null) throw AssertionError("Expected hitAtOffscreen to be non-null")
        expect(hitAtOffscreen === (offscreenBtn.nativeImpl as AlienImpl).node).toBe(false)

        // Verify inverse scale hit-testing: (110, 110) is inside unscaled 200x100 box (100..300, 100..200)
        // but OUTSIDE 0.5x center-scaled visual box (150..250, 125..175)
        val hitOutsideScaled = session.eventDispatcher.hitTest(110f, 110f)
        expect(hitOutsideScaled === (scaledBtn.nativeImpl as AlienImpl).node).toBe(false)

        val hitInsideScaled = session.eventDispatcher.hitTest(200f, 150f)
        expect(hitInsideScaled === (scaledBtn.nativeImpl as AlienImpl).node).toBe(true)

        // 3. Verify pointer drag click-suppression (> 6px movement suppresses onClick)
        session.eventDispatcher.dispatchPointerDown(PointerEvent(x = 200f, y = 150f))
        session.eventDispatcher.dispatchPointerMove(PointerEvent(x = 220f, y = 150f))
        session.eventDispatcher.dispatchPointerUp(PointerEvent(x = 220f, y = 150f))
        expect(scaledClicked).toEqual(0)

        // Stationary click (<= 6px movement) must trigger onClick
        session.eventDispatcher.dispatchPointerDown(PointerEvent(x = 200f, y = 150f))
        session.eventDispatcher.dispatchPointerUp(PointerEvent(x = 202f, y = 150f))
        expect(scaledClicked).toEqual(1)

    }


    it("testTextFieldLabelOnTextInputAlienImpl") {

        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(640)
            style.height = CssLength.px(480)
        }
        val labeledInput = TextField(value = "", placeholder = "127.0.0.1", label = "Host")
        alienRoot.addChild(labeledInput)
        alienRoot.ensureNativeImpl()

        val impl = labeledInput.nativeImpl as com.nexustools.genericui.ext.alien.impl.TextInputAlienImpl
        expect(impl.getLabel()).toEqual("Host")

        labeledInput.label = "Server Address"
        expect(impl.getLabel()).toEqual("Server Address")

        val session = (alienRoot.renderSession).also { expect(it).toBeNotNull() }!!
        session.forceFullRepaint(0f)

        labeledInput.label = null
        expect(impl.getLabel()).toBeNull()
        session.forceFullRepaint(0f)

    }


    it("testStyledComponentCompositeSliderAndProximalRelativePositioningInAlien") {

        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(640)
            style.height = CssLength.px(480)
        }
        val styledComp = StyledComponent("alien-chip")
        styledComp.style.apply {
            opacity = 0.8f
            cursor = com.nexustools.genericui.enums.css.CssCursor.NONE
            pointerEvents = com.nexustools.genericui.enums.css.CssPointerEvents.NONE
            backdropFilter = com.nexustools.genericui.style.css.CssFilter.blur(com.nexustools.genericui.style.css.CssLength.px(6f))
        }
        val slider = StyledSlider(value = 0.25, min = 0.0, max = 1.0)
        alienRoot.addChild(styledComp)
        alienRoot.addChild(slider)
        alienRoot.ensureNativeImpl()

        val compImpl = styledComp.nativeImpl as? com.nexustools.genericui.ext.alien.impl.AlienStyledComponentImpl
        expect(compImpl).toBeNotNull(); if (compImpl == null) throw AssertionError("Expected compImpl to be non-null")

        compImpl.setStyledVisuals(
            com.nexustools.genericui.style.css.StyledVisualSpec(
                backgroundColor = RgbaColor(20, 30, 40),
                borderRadiusPx = 6f
            )
        )
        compImpl.setHoverVisuals(
            com.nexustools.genericui.style.css.StyledVisualSpec(
                backgroundColor = RgbaColor(60, 80, 100)
            )
        )
        compImpl.setDisabledVisuals(
            com.nexustools.genericui.style.css.StyledVisualSpec(
                opacity = 0.4f
            )
        )

        val resolvedBase = compImpl.node.resolveVisualStyle()
        expect(resolvedBase.backgroundColor).toEqual(RgbaColor(20, 30, 40))
        expect(resolvedBase.cursor).toEqual(com.nexustools.genericui.enums.css.CssCursor.NONE)
        expect(resolvedBase.pointerEventsEnabled).toBe(false)
        expect(resolvedBase.backdropFilter).toBeNotNull()

        compImpl.setHoveredState(true)
        expect(compImpl.resolveCurrentVisuals().backgroundColor).toEqual(RgbaColor(60, 80, 100))
        expect(AlienCssStyleResolver.resolve(compImpl.node).backgroundColor).toEqual(RgbaColor(60, 80, 100))
        compImpl.node.resolveVisualStyle()
        compImpl.node.transitionAnimator.step(200f)
        expect(compImpl.node.resolveVisualStyle().backgroundColor).toEqual(RgbaColor(60, 80, 100))

        compImpl.setEnabled(false)
        expect(kotlin.math.abs((compImpl.resolveCurrentVisuals().opacity ?: 1f) - (0.4f)) <= (0.01f)).toBe(true)
        compImpl.node.resolveVisualStyle()
        compImpl.node.transitionAnimator.step(200f)
        expect(kotlin.math.abs((compImpl.node.resolveVisualStyle().opacity) - (0.4f)) <= (0.01f)).toBe(true)

        val sliderImpl = slider.nativeImpl as? StyledContainerAlienImpl
        expect(sliderImpl).toBeNotNull(); if (sliderImpl == null) throw AssertionError("Expected sliderImpl to be non-null")
        expect(sliderImpl.node.children.size).toEqual(3)

        // Verify proximal position: relative ancestor anchors position: absolute child instead of static intermediate
        val relHost = Container("rel-host").apply {
            style.apply {
                position = CssPosition.RELATIVE
                width = CssLength.px(200f)
                height = CssLength.px(100f)
                marginLeft = CssLength.px(50f)
                marginTop = CssLength.px(40f)
            }
        }
        val staticWrapper = Container("static-wrap")
        val absChild = StyledComponent("abs-child").apply {
            style.apply {
                position = CssPosition.ABSOLUTE
                left = CssLength.px(10f)
                right = CssLength.px(10f)
                top = CssLength.px(15f)
                height = CssLength.px(20f)
            }
        }
        staticWrapper.addChild(absChild)
        relHost.addChild(staticWrapper)
        alienRoot.addChild(relHost)
        val session = (alienRoot.renderSession).also { expect(it).toBeNotNull() }!!
        session.forceFullRepaint(0f)

        val relNode = (relHost.nativeImpl as AlienImpl).node
        val absNode = (absChild.nativeImpl as AlienImpl).node
        expect(absNode.bounds.x).toEqual(relNode.bounds.x + 10)
        expect(absNode.bounds.y).toEqual(relNode.bounds.y + 15)
        expect(absNode.bounds.width).toEqual((relNode.bounds.width - 20).coerceAtLeast(1))

    }


    it("testStyledTextInputAlienVisualStatesMultilineAndPlaceholder") {

        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(640)
            style.height = CssLength.px(480)
        }
        val field = StyledTextField(placeholder = "Enter token").apply {
            addClass("token-field")
            style.backgroundColor = RgbaColor(20, 24, 30)
            style.color = RgbaColor(240, 244, 248)
            style.setCustomProperty("--placeholder-color", CssCustomPropertyValue.Color(RgbaColor(110, 130, 150)))
            style.borderColor = RgbaColor(60, 70, 85)
            style.borderWidth = CssEdgeLengths.px(2f)
            style.borderRadius = CssCornerRadii.px(8f)
        }
        val area = StyledTextArea(placeholder = "Longer description", rows = 6).apply {
            style.backgroundColor = RgbaColor(18, 20, 24)
            style.color = RgbaColor(225, 230, 235)
        }
        val stateSheet = CssStyleSheet.parse(
            """
            .token-field:hover { background-color: rgb(28, 34, 42); }
            .token-field:focus {
                background-color: rgb(32, 40, 52);
                border-color: rgb(90, 160, 255);
                outline-color: rgba(90, 160, 255, 0.376);
                outline-width: 3px;
            }
            .token-field:active { background-color: rgb(15, 20, 26); }
            .token-field:disabled { background-color: rgb(50, 50, 50); opacity: 0.45; }
            """.trimIndent()
        )
        alienRoot.addChild(field)
        alienRoot.addChild(area)
        alienRoot.applyStyleSheet(stateSheet)
        alienRoot.ensureNativeImpl()

        val session = (alienRoot.renderSession).also { expect(it).toBeNotNull() }!!
        session.forceFullRepaint(0f)

        val fieldImpl = (field.nativeImpl).also { expect(it is StyledTextInputAlienImpl).toBe(true) } as StyledTextInputAlienImpl
        val areaImpl = (area.nativeImpl).also { expect(it is StyledTextInputAlienImpl).toBe(true) } as StyledTextInputAlienImpl
        expect(fieldImpl.node.tagName).toEqual("input")
        expect(fieldImpl.componentClassPrefix).toEqual("styled-textfield")
        expect(areaImpl.node.tagName).toEqual("textarea")
        expect(areaImpl.componentClassPrefix).toEqual("styled-textarea")
        expect(areaImpl.node.attributes["rows"]).toEqual("6")
        expect(areaImpl.node.bounds.height > fieldImpl.node.bounds.height).toBe(true)

        expect(fieldImpl.resolveCurrentVisuals().backgroundColor).toEqual(RgbaColor(20, 24, 30))
        expect(fieldImpl.resolveCurrentVisuals().placeholderColor).toEqual(RgbaColor(110, 130, 150))

        val fx = fieldImpl.node.bounds.x + fieldImpl.node.bounds.width / 2f
        val fy = fieldImpl.node.bounds.y + fieldImpl.node.bounds.height / 2f
        session.eventDispatcher.dispatchPointerMove(PointerEvent(x = fx, y = fy))
        expect(fieldImpl.resolveCurrentVisuals().backgroundColor).toEqual(RgbaColor(28, 34, 42))

        session.eventDispatcher.dispatchPointerDown(PointerEvent(x = fx, y = fy))
        expect(fieldImpl.resolveCurrentVisuals().backgroundColor).toEqual(RgbaColor(15, 20, 26))
        session.eventDispatcher.dispatchPointerUp(PointerEvent(x = fx, y = fy))
        expect(fieldImpl.resolveCurrentVisuals().backgroundColor).toEqual(RgbaColor(32, 40, 52))
        session.forceFullRepaint(250f)
        expect(fieldImpl.node.resolveVisualStyle().borderColor).toEqual(RgbaColor(90, 160, 255))
        expect(fieldImpl.node.resolveVisualStyle().focusRingSpreadPx).toEqual(3f)

        field.isEnabled = false
        expect(field.isFocused).toBe(false)
        expect(kotlin.math.abs((fieldImpl.resolveCurrentVisuals().opacity ?: 1f) - (0.45f)) <= (0.01f)).toBe(true)

    }


    it("testLabelTargetProgrammaticFocusAndKeyDispatchInAlien") {

        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(640)
            style.height = CssLength.px(480)
        }
        val firstInput = StyledTextField(placeholder = "First").apply {
            addClass("first-focus-input")
        }
        val secondInput = StyledTextArea(placeholder = "Second", rows = 3).apply {
            addClass("second-focus-input")
        }
        val firstLabel = Label("First Field", target = firstInput)
        val secondLabel = Label("Second Field", target = secondInput)

        alienRoot.addChild(firstLabel)
        alienRoot.addChild(firstInput)
        alienRoot.addChild(secondLabel)
        alienRoot.addChild(secondInput)
        alienRoot.applyStyleSheet(
            CssStyleSheet.parse(
                """
                .first-focus-input:focus { background-color: rgb(45, 65, 95); }
                .second-focus-input:focus { background-color: rgb(55, 75, 45); }
                """.trimIndent()
            )
        )
        alienRoot.ensureNativeImpl()

        val session = (alienRoot.renderSession).also { expect(it).toBeNotNull() }!!
        session.forceFullRepaint(0f)

        val firstImpl = (firstInput.nativeImpl).also { expect(it is StyledTextInputAlienImpl).toBe(true) } as StyledTextInputAlienImpl
        val secondImpl = (secondInput.nativeImpl).also { expect(it is StyledTextInputAlienImpl).toBe(true) } as StyledTextInputAlienImpl
        val secondLabelNode = (secondLabel.nativeImpl as AlienImpl).node

        expect(firstLabel.getAttribute("for")).toBeNull()
        expect(secondLabel.getAttribute("for")).toBeNull()

        firstLabel.triggerClick()
        expect(firstInput.isFocused).toBe(true)
        expect(session.eventDispatcher.focusedNode === firstImpl.node).toBe(true)
        expect(firstImpl.resolveCurrentVisuals().backgroundColor).toEqual(RgbaColor(45, 65, 95))

        session.eventDispatcher.dispatchKeyDown(KeyEvent(key = "a"))
        expect(firstInput.value).toEqual("a")

        // Clicking the second label in Alien canvas shifts dispatcher focus + clears first field focus
        val lx = secondLabelNode.bounds.x + (secondLabelNode.bounds.width / 2f).coerceAtLeast(1f)
        val ly = secondLabelNode.bounds.y + (secondLabelNode.bounds.height / 2f).coerceAtLeast(1f)
        session.eventDispatcher.dispatchPointerDown(PointerEvent(x = lx, y = ly))
        session.eventDispatcher.dispatchPointerUp(PointerEvent(x = lx, y = ly))

        expect(firstInput.isFocused).toBe(false)
        expect(secondInput.isFocused).toBe(true)
        expect(session.eventDispatcher.focusedNode === secondImpl.node).toBe(true)
        expect(secondImpl.resolveCurrentVisuals().backgroundColor).toEqual(RgbaColor(55, 75, 45))

        session.eventDispatcher.dispatchKeyDown(KeyEvent(key = "z"))
        expect(secondInput.value).toEqual("z")
        expect(firstInput.value).toEqual("a")

    }


    it("testTabAlienFullColorIconAndDynamicClosableCloseButtonHit") {

        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(640)
            style.height = CssLength.px(320)
        }
        val faviconBuf = com.nexustools.genericui.image.ImageBuffer(
            width = 2,
            height = 2,
            pixelFormat = com.nexustools.genericui.image.PixelFormat.RGBA_8888
        ).apply {
            setPixel(0, 0, RgbaColor(235, 30, 30, 1f))
            setPixel(1, 0, RgbaColor(30, 210, 45, 1f))
            setPixel(0, 1, RgbaColor(30, 80, 235, 1f))
            setPixel(1, 1, RgbaColor(235, 210, 30, 1f))
        }
        val memUri = "memory://alien_tab_favicon_test"
        com.nexustools.genericui.image.ImageLoader.registerMemoryBuffer(memUri, faviconBuf)

        val tabs = TabContainer()
        val tab1 = Tab(title = "Site").apply {
            icon = memUri
            iconSizePx = 16
            tintImageToTheme = false
            iconPlacement = TabIconPlacement.START
        }
        val tab2 = Tab(title = "Vector").apply {
            icon = memUri
            iconSizePx = 16
            tintImageToTheme = true
        }
        var closedClicked = false
        tabs.addTab(tab1, Button("One"))
        tabs.addTab(tab2, Button("Two"))
        alienRoot.addChild(tabs)
        alienRoot.ensureNativeImpl()

        val impl1 = (tab1.nativeImpl).also { expect(it is TabAlienImpl).toBe(true) } as TabAlienImpl
        val impl2 = (tab2.nativeImpl).also { expect(it is TabAlienImpl).toBe(true) } as TabAlienImpl
        expect(impl1.tintImageToTheme).toBe(false)
        expect(impl2.tintImageToTheme).toBe(true)

        val untinted = (impl1.preparedIconBuffer(RgbaColor(255, 255, 255, 1f), isDark = true)).also { expect(it).toBeNotNull() }!!
        expect(untinted.width).toEqual(16)
        expect(untinted.height).toEqual(16)
        expect(untinted.getPixel(1, 1).r > 180 && untinted.getPixel(1, 1).b < 80).toBe(true)
        expect(untinted.getPixel(14, 1).g > 180 && untinted.getPixel(14, 1).r < 80).toBe(true)
        expect(untinted.getPixel(1, 14).b > 180 && untinted.getPixel(1, 14).r < 80).toBe(true)

        val tintColor = RgbaColor(10, 100, 220, 1f)
        val tinted = (impl2.preparedIconBuffer(tintColor, isDark = false)).also { expect(it).toBeNotNull() }!!
        expect(tinted.getPixel(0, 0).r).toEqual(10)
        expect(tinted.getPixel(0, 0).b).toEqual(220)

        // Dynamic closable toggled on base Tab after attach exposes clickable close rect
        impl1.setClosableNative(true)
        impl1.setOnCloseClicked { closedClicked = true }
        expect(impl1.closableState).toBe(true)

        val session = (alienRoot.renderSession).also { expect(it).toBeNotNull() }!!
        session.forceFullRepaint(0f)
        val tabContainerImpl = (tabs.nativeImpl).also { expect(it is TabContainerAlienImpl).toBe(true) } as TabContainerAlienImpl
        val tcBounds = tabContainerImpl.node.bounds
        expect(impl1.formatDisplayHeader().endsWith("×")).toBe(true)
        val impl1CloseRect = (impl1.lastCloseBounds).also { expect(it).toBeNotNull() }!!
        session.eventDispatcher.dispatchPointerDown(
            PointerEvent(
                x = (impl1CloseRect.x + impl1CloseRect.width / 2).toFloat(),
                y = (impl1CloseRect.y + impl1CloseRect.height / 2).toFloat()
            )
        )
        expect(closedClicked).toBe(true)

        // Verify TabAlienImpl standalone close rect paint & pointer hit work accurately
        val standalone = TabAlienImpl(initialClosable = false, session = session)
        var standaloneClosed = false
        standalone.setClosableNative(true)
        standalone.setOnCloseClicked { standaloneClosed = true }
        standalone.node.bounds = com.nexustools.genericui.geometry.Rect(10, 10, 120, 36)
        val ctxBuf = com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuImageBuffer(140, 60)
        val ctx = ctxBuf.getContext("2d")
        val closeRect = (standalone.paintTabHeaderContent(
                ctx = ctx,
                bounds = standalone.node.bounds,
                textColor = RgbaColor.BLACK,
                style = com.nexustools.genericui.ext.alien.AlienResolvedVisualStyle(),
                isSelected = true
            )).also { expect(it).toBeNotNull() }!!
        standalone.node.onPointerDown?.invoke(
            PointerEvent(x = (closeRect.x + closeRect.width / 2).toFloat(), y = (closeRect.y + closeRect.height / 2).toFloat())
        )
        expect(standaloneClosed).toBe(true)
        expect(tcBounds.width > 0).toBe(true)

    }
}
