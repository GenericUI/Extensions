package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.component.dock.DockHeaderAction
import com.nexustools.genericui.component.dock.ToolPaletteItem
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.lazy.TreeNode
import com.nexustools.genericui.component.tabs.TabBarStyle
import com.nexustools.genericui.component.tabs.TabIconPlacement
import com.nexustools.genericui.component.tabs.TabPosition
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.TextTransform
import com.nexustools.genericui.enums.dialog.DialogPresentationStyle
import com.nexustools.genericui.enums.document.PrintPageOrientation
import com.nexustools.genericui.enums.document.PrintPageSize
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.enums.ui.Placement
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.event.KeyShortcut
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.ext.alien.impl.*
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.*
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class WidgetCoverageHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "widget-coverage-host"
    private val delegate = AlienFactory(this)
    override fun createApplication(): ApplicationNativeImpl<*> = throw UnsupportedOperationException()
    override fun createWindow(): WindowNativeImpl<*> = throw UnsupportedOperationException()
    override fun createContainer(classPrefix: String) = delegate.createContainer(classPrefix)
    override fun createContainer(classPrefix: String, tagName: String) = delegate.createContainer(classPrefix, tagName)
    override fun createStyledContainer(classPrefix: String, tagName: String) = delegate.createStyledContainer(classPrefix, tagName)
    override fun createStyledComponent(classPrefix: String, tagName: String) = delegate.createStyledComponent(classPrefix, tagName)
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
    override fun createScrollView(tagName: String) = delegate.createScrollView(tagName)
    override fun createDivider() = delegate.createDivider()
    override fun createText(tagName: String, classPrefix: String) = delegate.createText(tagName, classPrefix)
    override fun createMarkdownView() = delegate.createMarkdownView()
    override fun createImage() = delegate.createImage()
    override fun createTable() = delegate.createTable()
    override fun createButton(classPrefix: String) = delegate.createButton(classPrefix)
    override fun createStyledButton(classPrefix: String) = delegate.createStyledButton(classPrefix)
    override fun createDropdown() = delegate.createDropdown()
    override fun createTextInput(multiline: Boolean) = delegate.createTextInput(multiline)
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String) = delegate.createStyledTextInput(multiline, classPrefix)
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

private class TestAlienFragment : AlienFragment()

@JestSuite
val alienWidgetsAndFragmentsCoverageSuite: JestSuiteNode = jestSuite("AlienWidgetsAndFragmentsCoverageTest") {

    beforeEach {
        AlienExtension.useSystemCanvasRenderer()
        GenericUI.initialize(WidgetCoverageHostFactory(), "AlienWidgetsCoverageTest")
    }

    afterEach {
        AlienExtension.useSystemCanvasRenderer()
    }

    it("TabAlienImpl and TabContainerAlienImpl cover icons, badges, close buttons, pills, styles, and pointer clicks") {
        val session = AlienRenderSession(hostFactory = WidgetCoverageHostFactory(), initialWidth = 640, initialHeight = 400, offscreenOnly = true)
        val iconBuf = ImageBuffer(16, 16, PixelFormat.RGBA_8888, bytes = ByteArray(16 * 16 * 4) { 255.toByte() })
        val memUrl = "memory://tab-icon-test"
        ImageLoader.registerMemoryBuffer(memUrl, iconBuf)

        val tabContainer = TabContainerAlienImpl(session)
        tabContainer.setTabPositionNative(TabPosition.TOP)
        tabContainer.setTabBarStyleNative(TabBarStyle.PILLS)

        val tab1 = TabAlienImpl(initialClosable = true, session = session).apply {
            setTabIdNative("t1")
            setTitleNative("Editor")
            setIconNative(memUrl)
            setIconSizePxNative(18)
            setIconPlacementNative(TabIconPlacement.TOP)
            setTintImageToThemeNative(true)
            setTooltipNative("Editor tab")
            setDirtyNative(true)
            setPinnedNative(false)
            setEditableNative(true)
            setBadgeNative("3", "bg-danger")
            setSelectedNative(true)
            setCustomHeaderComponentNative(TextAlienImpl(session = session).apply { setText("X") })
        }
        expect(tab1.formatDisplayHeader().contains("Editor")).toBe(true)
        expect(tab1.hasVisualIcon()).toBe(true)

        val tab2 = TabAlienImpl(initialClosable = true, session = session).apply {
            setTabIdNative("t2")
            setTitleNative("Preview")
            setIconNative("★")
            setIconPlacementNative(TabIconPlacement.START)
            setTintImageToThemeNative(false)
            setClosableNative(true)
        }
        val btnTab = TabAlienImpl(initialClosable = false, session = session).apply {
            setTitleNative("+")
        }

        val pane1 = ContainerAlienImpl(session = session)
        val pane2 = ContainerAlienImpl(session = session)
        val pane3 = ContainerAlienImpl(session = session)

        var selectedIdx = -1
        var closeRequested = -1
        var tab1Closed = false
        tab1.setOnCloseClicked { tab1Closed = true }
        tab1.setOnTitleEdited { }
        tabContainer.setOnTabSelected { selectedIdx = it }
        tabContainer.setOnTabCloseRequested { idx -> closeRequested = idx; true }

        tabContainer.addTabNative(tab1, pane1, 0)
        tabContainer.addTabNative(tab2, pane2, -1)
        tabContainer.addButtonTabNative(btnTab, -1)
        tabContainer.addTabNative("Plain", pane3, -1)
        tabContainer.setTabTitleNative(3, "Plain Renamed")
        tabContainer.updateTabNative(1, tab2)

        tabContainer.applyComputedStyle(ComputedStyle(padding = CssEdgeLengths.px(4)))
        tabContainer.applyComponentStyle(ComponentStyle().apply { padding = CssEdgeLengths.px(4) })

        session.rootNode.addChild(tabContainer.node)
        session.rootNode.addChild(tab1.node)
        session.repaintManager.stepAnimationsAndRepaint(session, 16f)

        // Click on tab2 header, then tab2 close button, then button tab (cannot select)
        tabContainer.node.onPointerDown?.invoke(PointerEvent(tabContainer.node.bounds.x + 210f, tabContainer.node.bounds.y + 16f))
        expect(selectedIdx).toEqual(1)
        tabContainer.node.onPointerDown?.invoke(PointerEvent(tabContainer.node.bounds.x + 292f, tabContainer.node.bounds.y + 16f))
        expect(closeRequested).toEqual(1)
        tabContainer.setSelectedTabIndex(1, fadeTransition = false) // button tab ignored
        tabContainer.setSelectedTabIndex(2, fadeTransition = false) // Plain Renamed selected
        tabContainer.setTabBarStyleNative(TabBarStyle.TABS)
        tabContainer.removeTabNative(2)
        tabContainer.clearChildrenNative()
        expect(tabContainer.getSelectedTabIndex()).toEqual(0)
        tab1.dispose()
    }

    it("ContextMenu, MenuBar, Menu, MenuItem, Divider, Table, TreeView, ToolPalette, and Dock widgets render and handle input") {
        val session = AlienRenderSession(hostFactory = WidgetCoverageHostFactory(), initialWidth = 800, initialHeight = 600, offscreenOnly = true)

        val anchor = ButtonAlienImpl(session = session).apply {
            node.bounds = Rect(10, 10, 80, 30)
        }
        session.rootNode.addChild(anchor.node)

        val ctxMenu = ContextMenuAlienImpl(session)
        val mi1 = MenuItemAlienImpl(checkable = true, radio = false, session = session).apply {
            setLabel("Save")
            setIcon("S")
            setShortcut(KeyShortcut("S", ctrlOrCmd = true))
            setChecked(true)
            expect(getLabel()).toEqual("Save")
            expect(getIcon()).toEqual("S")
            expect(getShortcut()).toBeNotNull()
            expect(isChecked()).toBe(true)
        }
        val mi2 = MenuItemAlienImpl(checkable = true, radio = true, session = session).apply {
            setLabel("Mode")
            setChecked(true)
        }
        val div = DividerAlienImpl(session)
        ctxMenu.addChildNative(mi1, -1)
        ctxMenu.addChildNative(div, -1)
        ctxMenu.addChildNative(mi2, -1)
        ctxMenu.showAt(anchor, 5, 5)
        expect(ctxMenu.isShown).toBe(true)

        val menuBar = MenuBarAlienImpl(session)
        val menu = MenuAlienImpl(session).apply {
            setLabel("File")
            setIcon("F")
            expect(getLabel()).toEqual("File")
            expect(getIcon()).toEqual("F")
        }
        menuBar.addChildNative(menu, -1)
        session.rootNode.addChild(menuBar.node)

        val table = TableAlienImpl(session).apply {
            setHeaders(listOf("Col A", "Col B"))
            setRows(listOf(listOf("R1C1", "R1C2"), listOf("R2C1", "R2C2")))
            setStriped(true)
            setHoverable(true)
        }
        session.rootNode.addChild(table.node)

        val childNode = TreeNode<String>("c1", "Child 1")
        val rootTree = TreeNode<String>("r1", "Root 1", isExpanded = true, children = mutableListOf(childNode))
        var treeSelected: String? = null
        var treeDblClicked: String? = null
        val tree = TreeViewAlienImpl(session).apply {
            setRootNodes(listOf(rootTree))
            setSelectedNodeId("c1")
            setOnNodeSelected { treeSelected = it.id }
            setOnNodeDoubleClicked { treeDblClicked = it.id }
            setOnNodeContextMenu { _, _, _ -> }
        }
        session.rootNode.addChild(tree.node)

        var selectedTool: String? = null
        val palette = ToolPaletteAlienImpl(session).apply {
            setColumns(2)
            setTools(
                listOf(
                    ToolPaletteItem("brush", "Brush", "B"),
                    ToolPaletteItem("eraser", "Eraser", "")
                ),
                activeToolId = "brush"
            )
            setActiveToolId("eraser")
            setForegroundColor(RgbaColor.RED)
            setBackgroundColor(RgbaColor.BLUE)
            setOnToolSelected { selectedTool = it }
            setOnColorsSwapped { _, _ -> }
        }
        session.rootNode.addChild(palette.node)

        val dockWs = DockWorkspaceAlienImpl(session)
        val dockArea = DockAreaAlienImpl(session)
        val dockGroup = DockGroupAlienImpl(session)
        var collapsedVal = false
        val dockPanel = DockPanelAlienImpl(session).apply {
            setTitle("Layers")
            setIcon("L")
            setCollapsed(true)
            setFloating(true)
            setHeaderActions(listOf(DockHeaderAction("add", "Add", onClick = {})))
            setOnCollapsedChanged { collapsedVal = it }
            setCollapsed(false)
            applyTitleBarInstructions(null)
            expect(getTitle()).toEqual("Layers")
            expect(isCollapsed()).toBe(false)
            expect(isFloating()).toBe(true)
            expect(getHeaderActions().size).toEqual(1)
            expect(getTitleBarInstructions()).toBeNull()
        }
        dockGroup.addChildNative(dockPanel, -1)
        dockArea.addChildNative(dockGroup, -1)
        dockWs.addChildNative(dockArea, -1)
        session.rootNode.addChild(dockWs.node)

        val dockWin = DockWindowAlienImpl(session).apply {
            setTitle("Floating Tool")
            setWindowBounds(Rect(400, 10, 180, 120))
            showDockWindow()
            setOnDockWindowCloseRequested { }
        }
        session.rootNode.addChild(dockWin.node)

        session.repaintManager.stepAnimationsAndRepaint(session, 16f)

        // Dispatch pointer events to tree and tool palette
        tree.node.onPointerDown?.invoke(PointerEvent(tree.node.bounds.x + 10f, tree.node.bounds.y + 32f, clickCount = 2))
        expect(treeSelected).toEqual("c1")
        expect(treeDblClicked).toEqual("c1")
        palette.node.onPointerDown?.invoke(PointerEvent(palette.node.bounds.x + 10f, palette.node.bounds.y + 10f))
        expect(selectedTool).toEqual("brush")

        dockWin.hideDockWindow()
        ctxMenu.hide()
        expect(ctxMenu.isShown).toBe(false)
    }

    it("Text, Image, MarkdownView, Select, Dropdown, Checkbox, RangeSlider, Spinner, BottomNav, BookContainer, Popover, Dialog, ScrollView") {
        val session = AlienRenderSession(hostFactory = WidgetCoverageHostFactory(), initialWidth = 800, initialHeight = 800, offscreenOnly = true)

        val h1 = TextAlienImpl(tagName = "h1", session = session).apply {
            setText("hello world wrap test with many words for multi line measurement")
            setMaxLines(2)
            node.computedStyle = ComputedStyle(width = CssLength.px(120), textTransform = TextTransform.CAPITALIZE)
            expect(getMaxLines()).toEqual(2)
        }
        val h2 = TextAlienImpl(tagName = "h2", session = session).apply { setText("H2") }
        val h3 = TextAlienImpl(tagName = "h3", session = session).apply { setText("H3") }
        val h5 = TextAlienImpl(tagName = "h5", session = session).apply { setText("H5") }
        session.rootNode.addChild(h1.node)
        session.rootNode.addChild(h2.node)
        session.rootNode.addChild(h3.node)
        session.rootNode.addChild(h5.node)

        val imgBytes = ImageLoader.encode(
            ImageBuffer(4, 4, PixelFormat.RGBA_8888, bytes = ByteArray(4 * 4 * 4) { 200.toByte() }),
            ImageEncodeOptions(format = ImageFormat.PNG)
        )
        val memImgKey = "memory://alien-image-cov"
        ImageLoader.registerMemoryBuffer(memImgKey, ImageBuffer(8, 4, PixelFormat.RGBA_8888, bytes = ByteArray(8 * 4 * 4) { 180.toByte() }))
        val img = ImageAlienImpl(session).apply {
            setSourceUrl(memImgKey)
            node.computedStyle = ComputedStyle(maxWidth = CssLength.px(4), maxHeight = CssLength.px(4))
            for (fit in ObjectFit.entries) {
                setObjectFit(fit)
            }
            setFallbackText("Alt")
            setOnLoad {}
            setOnError {}
        }
        val missingImg = ImageAlienImpl(session).apply {
            setFallbackText("MissingAlt")
        }
        session.rootNode.addChild(img.node)
        session.rootNode.addChild(missingImg.node)

        val md = MarkdownViewAlienImpl(session).apply {
            setMarkdown("# Title\n## Subtitle\n### Section\n- Bullet\nParagraph")
            expect(getMarkdown().contains("# Title")).toBe(true)
        }
        session.rootNode.addChild(md.node)

        var selectVal: String? = null
        val select = SelectAlienImpl(session).apply {
            setOptions(listOf("a" to "Alpha", "b" to "Beta"))
            setSelectedValue("a")
            setOnSelectionChanged { selectVal = it }
            expect(getSelectedValue()).toEqual("a")
        }
        session.rootNode.addChild(select.node)

        var ddVal: String? = null
        val dd = DropdownAlienImpl(session).apply {
            setLabel("Actions")
            setItems(listOf("x" to "X", "y" to "Y"))
            setOnItemSelected { ddVal = it }
            expect(getLabel()).toEqual("Actions")
            expect(getItems().size).toEqual(2)
        }
        session.rootNode.addChild(dd.node)

        var cbVal = false
        val cbSwitch = CheckboxAlienImpl(switchStyle = true, radioStyle = false, session = session).apply {
            setLabel("Dark")
            setChecked(false)
            setOnCheckedChanged { cbVal = it }
            expect(getLabel()).toEqual("Dark")
        }
        val cbRadio = CheckboxAlienImpl(switchStyle = false, radioStyle = true, session = session).apply {
            setLabel("Choice")
        }
        session.rootNode.addChild(cbSwitch.node)
        session.rootNode.addChild(cbRadio.node)

        var sliderVal = 0.0
        val slider = RangeSliderAlienImpl(session).apply {
            setRange(0.0, 100.0, 5.0)
            setValue(25.0)
            setOnValueChanged { sliderVal = it }
        }
        session.rootNode.addChild(slider.node)

        val spinner = SpinnerAlienImpl(session).apply {
            setGrowStyle(true)
            setLabel("Loading")
            node.styleSnapshot = node.styleSnapshot.copy(size = BootstrapSize.SMALL, type = BootstrapType.INFO)
        }
        session.rootNode.addChild(spinner.node)

        var navSel: String? = null
        val bnav = BottomNavigationBarAlienImpl(session).apply {
            setItems(listOf(Triple("home", "Home", "H"), Triple("set", "Settings", null)))
            setSelectedItemId("set")
            setOnItemSelected { navSel = it }
            expect(getSelectedItemId()).toEqual("set")
        }
        session.rootNode.addChild(bnav.node)

        val book = BookContainerAlienImpl(hostFactory = null, session = session).apply {
            val s = AlienPrecompiledBootstrapStyleSheet.wrapCssStyleSheet(CssStyleSheet.parse(".p { color: #000; }"), "book-p", "styles/book-p.css")
            addStyleSheet(s)
            addStyleSheet(s)
            expect(getBookStyleSheets().size).toEqual(1)
            expect(printBook("Doc", PrintPageSize.LETTER, PrintPageOrientation.LANDSCAPE, 15f)).toBe(true)
            removeStyleSheet(s)
            addStyleSheet(s)
            clearStyleSheets()
        }
        session.rootNode.addChild(book.node)

        val pop = PopoverAlienImpl(session).apply {
            setTitle("Info")
            setPlacement(Placement.TOP)
            showAnchored(select, 4, 4)
            expect(isShown).toBe(true)
        }
        session.rootNode.addChild(pop.node)

        var closedDialog = false
        val dlg = DialogWindowAlienImpl(session).apply {
            setTitle("Confirm")
            setPresentationStyle(DialogPresentationStyle.SHEET_PULL_DOWN)
            setModal(true)
            setFullscreen(true)
            setOnDialogClosed { closedDialog = true }
            expect(getTitle()).toEqual("Confirm")
            expect(getPresentationStyle()).toEqual(DialogPresentationStyle.SHEET_PULL_DOWN)
            showDialog(null)
            expect(isShowing).toBe(true)
        }
        session.rootNode.addChild(dlg.node)

        val sv = ScrollViewAlienImpl(session).apply {
            scrollTo(0, 10)
            scrollToBottom()
        }
        session.rootNode.addChild(sv.node)

        session.repaintManager.stepAnimationsAndRepaint(session, 16f)

        select.node.onClick?.invoke()
        expect(selectVal).toEqual("b")
        dd.node.onClick?.invoke()
        expect(ddVal).toEqual("x")
        dd.selectItemById("y")
        expect(ddVal).toEqual("y")
        cbSwitch.node.onClick?.invoke()
        expect(cbVal).toBe(true)
        cbRadio.node.onClick?.invoke()
        slider.node.onPointerDown?.invoke(PointerEvent(slider.node.bounds.x + slider.node.bounds.width * 0.6f, slider.node.bounds.y + 8f))
        expect(sliderVal > 25.0).toBe(true)
        bnav.node.onPointerDown?.invoke(PointerEvent(bnav.node.bounds.x + 10f, bnav.node.bounds.y + 10f))
        expect(navSel).toEqual("home")

        pop.hide()
        dlg.closeDialog()
        expect(closedDialog).toBe(true)
        expect(imgBytes.isNotEmpty()).toBe(true)
    }

    it("AlienImplProvider, AlienFragment, AlienScrollFragment, and AlienFragmentHostFragment cover session, stylesheets, and resize") {
        val frag = TestAlienFragment()
        val sheet = CssStyleSheet.parse(".frag-box { color: #123456; }")
        val pre = AlienPrecompiledBootstrapStyleSheet.wrapCssStyleSheet(sheet, "frag-pre", "styles/frag-pre.css")

        var themeUpdates = 0
        val disp = frag.addThemeModeListener { themeUpdates++ }
        frag.themeMode = ThemeMode.DARK
        expect(themeUpdates).toEqual(1)
        frag.insertApplicationStyleSheets = 2

        frag.addStyleSheet(sheet)
        expect(frag.hasStyleSheet(sheet)).toBe(true)
        frag.addStyleSheet(pre)
        expect(frag.hasStyleSheet(pre)).toBe(true)
        expect(frag.hasStyleSheet("styles/frag-pre.css")).toBe(true)
        frag.addStyleSheet(AlienPrecompiledBootstrapStyleSheet.RESOURCE_ID)
        expect(frag.hasStyleSheet(AlienPrecompiledBootstrapStyleSheet.RESOURCE_ID)).toBe(true)
        expect(frag.getStyleSheets().isNotEmpty()).toBe(true)
        expect(frag.getStyleSheetPaths().isNotEmpty()).toBe(true)

        frag.ensureNativeImpl()
        frag.resizeAlienViewport(500, 350)
        frag.applyStyleSheet(sheet, 500)
        frag.applyPrecompiledStyleSheet(pre, 500)
        frag.repaintAlien(16f)
        frag.requestAlienRepaint()
        frag.removeStyleSheet(sheet)
        frag.removeStyleSheet("styles/frag-pre.css")
        val otherId = ResourceID(0x7e0c0009, ResourceType.STYLE, "missing", "styles/missing.css")
        expect(frag.removeStyleSheet(otherId)).toBe(false)
        disp.dispose()

        val scrollFrag = object : AlienScrollFragment() {}
        scrollFrag.ensureNativeImpl()
        scrollFrag.resizeAlienViewport(400, 300)
        var scrollEvents = 0
        scrollFrag.onScroll { _, _ -> scrollEvents++ }
        scrollFrag.setContentSize(800, 1200)
        scrollFrag.scrollTo(10, 50)
        scrollFrag.scrollToBottom()
        expect(scrollEvents >= 2).toBe(true)

        val host = AlienFragmentHostFragment(appTitle = "HostApp")
        host.ensureNativeImpl()
        host.onResize(480, 320)
        host.themeMode = ThemeMode.LIGHT
        host.refreshNavigationChrome()
        host.addStyleSheet(sheet)
        host.removeStyleSheet(sheet)
        host.dispose()
        scrollFrag.dispose()
        frag.dispose()
    }
}
