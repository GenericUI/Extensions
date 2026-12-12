package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssListStyleType
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.alien.impl.ButtonAlienImpl
import com.nexustools.genericui.ext.alien.impl.TextAlienImpl
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssGridArea
import com.nexustools.genericui.style.css.CssGridTemplateAreas
import com.nexustools.genericui.style.css.CssGridTrackList
import com.nexustools.genericui.style.css.CssGridTrackSize
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class Wave2LayoutParityHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "wave2-layout-parity-host"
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

@JestSuite
val alienWave2LayoutParitySuite: JestSuiteNode = jestSuite("AlienWave2LayoutParityTest") {

    it("list markers paint only for display list-item and are suppressed for li with display flex or inline-block") {
        val session = AlienRenderSession(Wave2LayoutParityHostFactory(), 240, 140, offscreenOnly = true)
        session.styleSheets.clear()

        val ul = AlienWidgetNode(tagName = "ul", session = session).apply {
            padding = EdgeInsets(top = 0, right = 0, bottom = 0, left = 40)
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                listStyleType = CssListStyleType.DISC,
                textColor = RgbaColor.RED,
                width = CssLength.px(240)
            )
        }
        val liFlex = AlienWidgetNode(tagName = "li", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                height = CssLength.px(24),
                textColor = RgbaColor.RED
            )
        }
        val liInlineBlock = AlienWidgetNode(tagName = "li", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.INLINE_BLOCK,
                width = CssLength.px(120),
                height = CssLength.px(24),
                textColor = RgbaColor.RED
            )
        }
        val liDefault = AlienWidgetNode(tagName = "li", session = session).apply {
            computedStyle = ComputedStyle(
                height = CssLength.px(24),
                textColor = RgbaColor.RED
            )
        }

        ul.addChild(liFlex)
        ul.addChild(liInlineBlock)
        ul.addChild(liDefault)
        session.rootNode.addChild(ul)

        session.forceFullRepaint()
        val buf = session.offscreenBuffer

        expect(liFlex.resolveVisualStyle().display).toBe("flex")
        expect(liInlineBlock.resolveVisualStyle().display).toBe("inline-block")
        expect(liDefault.resolveVisualStyle().display).toBe("list-item")

        // Region left of liFlex and liInlineBlock (x in 16..34) must have zero marker pixels
        var flexMarkerPixels = 0
        for (y in liFlex.bounds.y until liFlex.bounds.bottom) {
            for (x in 16..34) {
                if (buf.getPixel(x, y).a > 0) flexMarkerPixels++
            }
        }
        expect(flexMarkerPixels).toBe(0)

        var inlineBlockMarkerPixels = 0
        for (y in liInlineBlock.bounds.y until liInlineBlock.bounds.bottom) {
            for (x in 16..34) {
                if (buf.getPixel(x, y).a > 0) inlineBlockMarkerPixels++
            }
        }
        expect(inlineBlockMarkerPixels).toBe(0)

        // Default <li> (display: list-item + listStyleType: disc) must paint its bullet marker
        var defaultMarkerPixels = 0
        for (y in liDefault.bounds.y until liDefault.bounds.bottom) {
            for (x in 16..34) {
                if (buf.getPixel(x, y).a > 0) defaultMarkerPixels++
            }
        }
        expect(defaultMarkerPixels > 0).toBe(true)
    }

    it("5-column CSS Grid maximizes minmax(0px, 768px) before expanding minmax(240px, 1fr) tracks") {
        fun buildLayout(containerWidth: Int): List<AlienWidgetNode> {
            val session = AlienRenderSession(Wave2LayoutParityHostFactory(), containerWidth, 900, offscreenOnly = true)
            session.styleSheets.clear()
            val grid = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    display = CssDisplay.GRID,
                    width = CssLength.px(containerWidth),
                    gridTemplateColumns = CssGridTrackList(
                        tracks = listOf(
                            CssGridTrackSize.MinMax(CssLength.px(240), CssLength.fr(1)),
                            CssGridTrackSize.Fixed(CssLength.px(32)),
                            CssGridTrackSize.MinMax(CssLength.px(0), CssLength.px(768)),
                            CssGridTrackSize.Fixed(CssLength.px(32)),
                            CssGridTrackSize.MinMax(CssLength.px(240), CssLength.fr(1))
                        )
                    ),
                    gridTemplateRows = CssGridTrackList(
                        tracks = listOf(
                            CssGridTrackSize.Fixed(CssLength.MIN_CONTENT),
                            CssGridTrackSize.Fixed(CssLength.fr(1))
                        )
                    ),
                    gridTemplateAreas = CssGridTemplateAreas(
                        rows = listOf(
                            listOf("left-sidebar", null, "header", null, "right-sidebar"),
                            listOf("left-sidebar", null, "body", null, "right-sidebar")
                        )
                    )
                )
            }
            val leftSidebar = AlienWidgetNode(tagName = "aside", session = session).apply {
                computedStyle = ComputedStyle(gridArea = CssGridArea.Named("left-sidebar"), height = CssLength.px(400))
            }
            val header = AlienWidgetNode(tagName = "header", session = session).apply {
                computedStyle = ComputedStyle(gridArea = CssGridArea.Named("header"), height = CssLength.px(56))
            }
            val body = AlienWidgetNode(tagName = "main", session = session).apply {
                computedStyle = ComputedStyle(gridArea = CssGridArea.Named("body"))
                addChild(TextAlienImpl(tagName = "p", session = session).apply { setText("Main article body") }.node)
            }
            val rightSidebar = AlienWidgetNode(tagName = "aside", session = session).apply {
                computedStyle = ComputedStyle(gridArea = CssGridArea.Named("right-sidebar"), height = CssLength.px(320))
            }
            grid.addChild(leftSidebar)
            grid.addChild(header)
            grid.addChild(body)
            grid.addChild(rightSidebar)
            session.rootNode.addChild(grid)

            AlienLayoutEngine.layoutTree(session.rootNode, containerWidth.toFloat(), 900f)
            return listOf(leftSidebar, header, body, rightSidebar)
        }

        // At 1248px: [240, 32, 704, 32, 240]
        val (left1248, hdr1248, body1248, right1248) = buildLayout(1248)
        expect(left1248.bounds.width).toBe(240)
        expect(hdr1248.bounds.x).toBe(240 + 32)
        expect(hdr1248.bounds.width).toBe(704)
        expect(body1248.bounds.width).toBe(704)
        expect(right1248.bounds.x).toBe(240 + 32 + 704 + 32)
        expect(right1248.bounds.width).toBe(240)
        // min-content row 0 stays tight to header (56px), not stretched by spanning left-sidebar
        expect(hdr1248.bounds.height).toBe(56)
        expect(body1248.bounds.y).toBe(56)

        // At 1408px: [288, 32, 768, 32, 288]
        val (left1408, hdr1408, body1408, right1408) = buildLayout(1408)
        expect(left1408.bounds.width).toBe(288)
        expect(hdr1408.bounds.x).toBe(288 + 32)
        expect(hdr1408.bounds.width).toBe(768)
        expect(body1408.bounds.width).toBe(768)
        expect(right1408.bounds.x).toBe(288 + 32 + 768 + 32)
        expect(right1408.bounds.width).toBe(288)
    }

    it("negative top on position absolute keeps element and absolute descendants offscreen at y = -320 without distorting scrollHeight") {
        val session = AlienRenderSession(Wave2LayoutParityHostFactory(), 800, 600, offscreenOnly = true)
        session.styleSheets.clear()

        val body = AlienWidgetNode(tagName = "body", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.px(800),
                height = CssLength.px(600)
            )
        }
        val a11yMenu = AlienWidgetNode(tagName = "ul", session = session).apply {
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                top = CssLength.px(-320),
                left = CssLength.px(2),
                right = CssLength.px(2),
                listStyleType = CssListStyleType.NONE
            )
        }
        val liItem = AlienWidgetNode(tagName = "li", session = session)
        val skipLink = AlienWidgetNode(tagName = "a", session = session).apply {
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(0),
                right = CssLength.px(0),
                height = CssLength.px(32),
                backgroundColor = RgbaColor.RED
            )
        }
        skipLink.addChild(TextAlienImpl(tagName = "span", session = session).apply { setText("Skip to search") }.node)
        liItem.addChild(skipLink)
        a11yMenu.addChild(liItem)
        body.addChild(a11yMenu)
        session.rootNode.addChild(body)

        session.forceFullRepaint()

        expect(a11yMenu.bounds.y).toBe(-320)
        expect(liItem.bounds.y).toBe(-320)
        expect(skipLink.bounds.y).toBe(-320)
        expect(skipLink.bounds.x).toBe(2)
        expect(skipLink.bounds.width).toBe(796)
        expect(body.scrollHeight).toBe(600)

        // Nothing from the offscreen skip link is painted inside the visible viewport
        val buf = session.offscreenBuffer
        expect(buf.getPixel(100, 10).a).toBe(0)
        expect(buf.getPixel(100, 320).a).toBe(0)
    }

    it("flex row with align-items stretch and gap keeps auto-width div, button, and anchor children side-by-side at intrinsic widths") {
        val session = AlienRenderSession(Wave2LayoutParityHostFactory(), 1000, 300, offscreenOnly = true)
        session.styleSheets.clear()

        val flexRow = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.ROW,
                flexWrap = FlexWrap.NOWRAP,
                alignItems = AlignItems.STRETCH,
                gap = CssLength.px(16),
                width = CssLength.px(900)
            )
        }

        val codeCopy = AlienWidgetNode(tagName = "div", session = session).apply {
            padding = EdgeInsets(12, 16, 12, 16)
            computedStyle = ComputedStyle(display = CssDisplay.BLOCK)
        }
        codeCopy.addChild(TextAlienImpl(tagName = "code", session = session).apply { setText("npm i bootstrap@5.3.8") }.node)

        val agentsBtn = ButtonAlienImpl(session = session).apply {
            setText("For Agents")
        }

        val docsLink = AlienWidgetNode(tagName = "a", session = session).apply {
            padding = EdgeInsets(8, 16, 8, 16)
            computedStyle = ComputedStyle(display = CssDisplay.FLEX, flexDirection = FlexDirection.ROW)
        }
        docsLink.addChild(TextAlienImpl(tagName = "span", session = session).apply { setText("Read the docs") }.node)

        flexRow.addChild(codeCopy)
        flexRow.addChild(agentsBtn.node)
        flexRow.addChild(docsLink)
        session.rootNode.addChild(flexRow)

        AlienLayoutEngine.layoutTree(session.rootNode, 1000f, 300f)

        expect(codeCopy.bounds.width < 350).toBe(true)
        expect(agentsBtn.node.bounds.width < 250).toBe(true)
        expect(docsLink.bounds.width < 250).toBe(true)

        expect(codeCopy.bounds.y).toBe(0)
        expect(agentsBtn.node.bounds.y).toBe(0)
        expect(docsLink.bounds.y).toBe(0)

        expect(agentsBtn.node.bounds.x).toBe(codeCopy.bounds.right + 16)
        expect(docsLink.bounds.x).toBe(agentsBtn.node.bounds.right + 16)

        // align-items: stretch stretches all items vertically to the tallest row item
        expect(agentsBtn.node.bounds.height).toBe(codeCopy.bounds.height)
        expect(docsLink.bounds.height).toBe(codeCopy.bounds.height)
    }
}
