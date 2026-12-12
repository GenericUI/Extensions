package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.css.CssBoxSizing
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssGridAutoFlow
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.enums.css.CssVerticalAlign
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssGridArea
import com.nexustools.genericui.style.css.CssGridLine
import com.nexustools.genericui.style.css.CssGridPlacement
import com.nexustools.genericui.style.css.CssGridRepeatCount
import com.nexustools.genericui.style.css.CssGridTemplateAreas
import com.nexustools.genericui.style.css.CssGridTrackList
import com.nexustools.genericui.style.css.CssGridTrackSize
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.transition.CssTimingFunction
import com.nexustools.genericui.style.transition.CssTransitionSpec
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class CoverageAlienHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "coverage-alien-host"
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
val alienLayoutAndDispatchCoverageSuite: JestSuiteNode = jestSuite("AlienLayoutAndDispatchCoverageTest") {

    it("AlienGridLayoutSolver resolves fr, fixed px, percentage, repeat, named areas, and justify/align content") {
        val grid = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                width = CssLength.px(420),
                height = CssLength.px(220),
                gap = CssLength.px(10),
                gridTemplateColumns = CssGridTrackList(
                    tracks = listOf(
                        CssGridTrackSize.Fixed(CssLength.px(100)),
                        CssGridTrackSize.Fixed(CssLength.fr(1)),
                        CssGridTrackSize.Fixed(CssLength.fr(2))
                    )
                ),
                gridTemplateRows = CssGridTrackList(
                    tracks = listOf(
                        CssGridTrackSize.Fixed(CssLength.px(60)),
                        CssGridTrackSize.Fixed(CssLength.AUTO)
                    )
                ),
                gridTemplateAreas = CssGridTemplateAreas(
                    listOf(
                        listOf("hdr", "hdr", "hdr"),
                        listOf("nav", "main", "aside")
                    )
                ),
                gridAutoFlow = CssGridAutoFlow.ROW,
                justifyContent = JustifyContent.BETWEEN
            )
        }
        val hdr = AlienWidgetNode(tagName = "header").apply {
            computedStyle = ComputedStyle(gridArea = CssGridArea.Named("hdr"))
        }
        val nav = AlienWidgetNode(tagName = "nav").apply {
            computedStyle = ComputedStyle(gridArea = CssGridArea.Named("nav"), height = CssLength.px(80))
        }
        val main = AlienWidgetNode(tagName = "main").apply {
            computedStyle = ComputedStyle(gridArea = CssGridArea.Named("main"), height = CssLength.px(100))
        }
        val aside = AlienWidgetNode(tagName = "aside").apply {
            computedStyle = ComputedStyle(
                gridColumn = CssGridPlacement(CssGridLine.Index(3), CssGridLine.Span(1)),
                gridRow = CssGridPlacement(CssGridLine.Index(2), CssGridLine.Span(1)),
                height = CssLength.px(50)
            )
        }
        grid.addChild(hdr)
        grid.addChild(nav)
        grid.addChild(main)
        grid.addChild(aside)

        AlienLayoutEngine.layoutTree(grid, 420f, 220f)
        expect(hdr.bounds.width).toBe(420)
        expect(hdr.bounds.height).toBe(60)
        expect(nav.bounds.x).toBe(0)
        expect(nav.bounds.width).toBe(100)
        // Remaining 420 - 100 - 20(gaps) = 300 split 1fr:2fr => 100 and 200
        expect(main.bounds.width).toBe(100)
        expect(aside.bounds.width).toBe(200)
        expect(nav.bounds.y).toBe(70)

        // Test repeat() track expansion
        val repeated = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                width = CssLength.px(300),
                gridTemplateColumns = CssGridTrackList(
                    tracks = listOf(
                        CssGridTrackSize.Repeat(
                            CssGridRepeatCount.Fixed(3),
                            listOf(CssGridTrackSize.Fixed(CssLength.fr(1)))
                        )
                    )
                )
            )
        }
        val rChildren = List(3) { AlienWidgetNode(tagName = "div").apply { preferredSize = Size(40, 30) } }
        rChildren.forEach { repeated.addChild(it) }
        AlienLayoutEngine.layoutTree(repeated, 300f, 200f)
        expect(rChildren[0].bounds.width).toBe(100)
        expect(rChildren[1].bounds.x).toBe(100)
        expect(rChildren[2].bounds.x).toBe(200)
    }

    it("AlienFlexLayoutSolver resolves row-reverse, column-reverse, wrap, flex-grow, flex-shrink, and order") {
        val flexWrap = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.ROW_REVERSE,
                flexWrap = FlexWrap.WRAP,
                justifyContent = JustifyContent.CENTER,
                alignItems = AlignItems.CENTER,
                width = CssLength.px(220),
                height = CssLength.px(160),
                gap = CssLength.px(10)
            )
        }
        val f1 = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(width = CssLength.px(100), height = CssLength.px(40), order = 2)
        }
        val f2 = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(width = CssLength.px(100), height = CssLength.px(40), order = 1)
        }
        val f3 = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(width = CssLength.px(120), height = CssLength.px(40), order = 3, flexGrow = 1f)
        }
        flexWrap.addChild(f1)
        flexWrap.addChild(f2)
        flexWrap.addChild(f3)

        AlienLayoutEngine.layoutTree(flexWrap, 220f, 160f)
        // f2 (order 1) + f1 (order 2) fit on first line; f3 wraps to second line
        expect(f3.bounds.y > f1.bounds.y).toBe(true)
        expect(f3.bounds.width).toBe(220)
        // row-reverse puts f2 to the right of f1
        expect(f2.bounds.x > f1.bounds.x).toBe(true)

        val colRev = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.COLUMN_REVERSE,
                width = CssLength.px(150),
                height = CssLength.px(200)
            )
        }
        val c1 = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(height = CssLength.px(40))
        }
        val c2 = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(height = CssLength.px(40), flexGrow = 1f)
        }
        colRev.addChild(c1)
        colRev.addChild(c2)
        AlienLayoutEngine.layoutTree(colRev, 150f, 200f)
        expect(c1.bounds.y).toBe(160)
        expect(c2.bounds.height).toBe(160)
    }

    it("AlienTableLayoutSolver lays out caption, thead, tbody, tfoot, colspan, rowspan, and border-spacing") {
        val table = AlienWidgetNode(tagName = "table").apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.TABLE,
                width = CssLength.px(320),
                borderSpacing = CssLength.px(4)
            )
        }
        val caption = AlienWidgetNode(tagName = "caption").apply {
            preferredSize = Size(100, 24)
        }
        val thead = AlienWidgetNode(tagName = "thead")
        val hRow = AlienWidgetNode(tagName = "tr")
        val thSpan = AlienWidgetNode(tagName = "th").apply {
            attributes["colspan"] = "2"
            preferredSize = Size(120, 30)
        }
        hRow.addChild(thSpan)
        thead.addChild(hRow)

        val tbody = AlienWidgetNode(tagName = "tbody")
        val bRow = AlienWidgetNode(tagName = "tr")
        val td1 = AlienWidgetNode(tagName = "td").apply { preferredSize = Size(80, 28) }
        val td2 = AlienWidgetNode(tagName = "td").apply { preferredSize = Size(80, 28) }
        bRow.addChild(td1)
        bRow.addChild(td2)
        tbody.addChild(bRow)

        val tfoot = AlienWidgetNode(tagName = "tfoot")
        val fRow = AlienWidgetNode(tagName = "tr")
        val tf1 = AlienWidgetNode(tagName = "td").apply { preferredSize = Size(80, 20) }
        val tf2 = AlienWidgetNode(tagName = "td").apply { preferredSize = Size(80, 20) }
        fRow.addChild(tf1)
        fRow.addChild(tf2)
        tfoot.addChild(fRow)

        table.addChild(caption)
        table.addChild(thead)
        table.addChild(tbody)
        table.addChild(tfoot)

        AlienLayoutEngine.layoutTree(table, 320f, 300f)
        expect(caption.bounds.height).toBe(24)
        expect(thSpan.bounds.width).toBe(td1.bounds.width + td2.bounds.width + 4)
        expect(bRow.bounds.y > hRow.bounds.y).toBe(true)
        expect(fRow.bounds.y > bRow.bounds.y).toBe(true)
    }

    it("AlienInlineFormattingContext handles BfcFloatTracker, float clearance, and inline wrapping") {
        val tracker = AlienInlineFormattingContext.BfcFloatTracker()
        tracker.addFloat(Rect(0, 0, 50, 40), "left")
        tracker.addFloat(Rect(150, 0, 50, 60), "right")
        val band = tracker.availableBand(10, 20, 0, 200)
        expect(band).toEqual(50 to 150)
        expect(tracker.clearY("left", 10)).toBe(40)
        expect(tracker.clearY("right", 10)).toBe(60)
        expect(tracker.clearY("both", 10)).toBe(60)
        expect(tracker.maxBottom()).toBe(60)

        val engine = AlienLayoutEngine()
        val parentStyle = AlienResolvedVisualStyle(verticalAlign = CssVerticalAlign.MIDDLE)
        val span1 = AlienWidgetNode(tagName = "span").apply { preferredSize = Size(80, 20) }
        val br = AlienWidgetNode(tagName = "br")
        val span2 = AlienWidgetNode(tagName = "span").apply { preferredSize = Size(90, 24) }
        engine.measureNode(span1, 200, 200)
        engine.measureNode(span2, 200, 200)
        val group = listOf(
            span1 to AlienResolvedVisualStyle(),
            br to AlienResolvedVisualStyle(),
            span2 to AlienResolvedVisualStyle()
        )
        val measured = AlienInlineFormattingContext.measureInlineGroup(engine, parentStyle, group, 200, 4)
        expect(measured.maxWidth >= 90).toBe(true)
        expect(measured.totalHeight >= 44).toBe(true)

        val endY = AlienInlineFormattingContext.arrangeInlineGroup(
            engine,
            parentStyle,
            group,
            contentX = 0,
            startY = 0,
            contentW = 200,
            contentH = measured.totalHeight,
            gapPx = 4,
            floatTracker = AlienInlineFormattingContext.BfcFloatTracker(),
            updateTracker = null
        )
        expect(endY >= 44).toBe(true)
        expect(span2.bounds.y > span1.bounds.y).toBe(true)
    }

    it("AlienEventDispatcher hit-tests Z-order, suppresses clicks after drag, and AlienRepaintManager repaints dirty regions") {
        val session = AlienRenderSession(CoverageAlienHostFactory(), 400, 300, offscreenOnly = true)
        val low = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(10),
                top = CssLength.px(10),
                width = CssLength.px(100),
                height = CssLength.px(100),
                zIndex = 1,
                backgroundColor = RgbaColor.RED
            )
        }
        val high = AlienWidgetNode(tagName = "button").apply {
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(20),
                top = CssLength.px(20),
                width = CssLength.px(80),
                height = CssLength.px(80),
                zIndex = 5,
                backgroundColor = RgbaColor.BLUE
            )
        }
        session.rootNode.addChild(low)
        session.rootNode.addChild(high)
        session.isLayoutDirty = true

        val regions = session.repaintManager.stepAnimationsAndRepaint(session, deltaMs = 16f)
        expect(regions.isNotEmpty()).toBe(true)
        expect(session.repaintManager.repaintFrameCount).toBe(1L)

        var clicks = 0
        var keyDownCount = 0
        var wheelCount = 0
        high.onClick = { clicks++ }
        high.onKeyDown = { keyDownCount++ }
        high.onWheel = { wheelCount++ }

        expect(session.eventDispatcher.hitTest(50f, 50f) === high).toBe(true)
        expect(session.eventDispatcher.elementFromPoint(12f, 12f) === low).toBe(true)

        // Tap within threshold -> click fires
        session.eventDispatcher.dispatchPointerMove(PointerEvent(x = 50f, y = 50f))
        expect(session.eventDispatcher.hoveredNode === high).toBe(true)
        session.eventDispatcher.dispatchPointerDown(PointerEvent(x = 50f, y = 50f, button = 1))
        expect(session.eventDispatcher.focusedNode === high).toBe(true)
        expect(session.eventDispatcher.activePressedNode === high).toBe(true)
        session.eventDispatcher.dispatchPointerUp(PointerEvent(x = 51f, y = 51f, button = 1))
        expect(clicks).toBe(1)

        // Drag beyond threshold -> click suppressed
        session.eventDispatcher.dispatchPointerDown(PointerEvent(x = 50f, y = 50f, button = 1))
        session.eventDispatcher.dispatchPointerMove(PointerEvent(x = 80f, y = 80f, button = 1, buttonsMask = 1))
        session.eventDispatcher.dispatchPointerUp(PointerEvent(x = 80f, y = 80f, button = 1))
        expect(clicks).toBe(1)

        session.eventDispatcher.dispatchKeyDown(KeyEvent("Enter", "Enter"))
        session.eventDispatcher.dispatchWheel(WheelEvent(x = 50f, y = 50f, deltaX = 0f, deltaY = 12f))
        expect(keyDownCount).toBe(1)
        expect(wheelCount).toBe(1)
    }

    it("rem units resolve against html authorComputedStyle font-size") {
        val session = AlienRenderSession(CoverageAlienHostFactory(), 1280, 720, offscreenOnly = true)
        val html = AlienWidgetNode(componentClassPrefix = "", tagName = "html", session = session).apply {
            authorComputedStyle = ComputedStyle(fontSize = CssLength.px(10))
        }
        val body = AlienWidgetNode(componentClassPrefix = "", tagName = "body", session = session)
        val title = AlienWidgetNode(componentClassPrefix = "web-span", tagName = "span", session = session).apply {
            authorComputedStyle = ComputedStyle(
                fontSize = CssLength(1f, CssUnit.REM),
                lineHeight = CssLength(1.4f, CssUnit.REM),
                paddingTop = CssLength(1.6f, CssUnit.REM)
            )
        }
        session.rootNode.addChild(html)
        html.addChild(body)
        body.addChild(title)

        val resolved = title.resolveVisualStyle()
        expect(resolved.fontSizePx).toBe(10f)
        expect(resolved.lineHeightPx).toBe(14f)
        expect(resolved.padding.top).toBe(16)
    }

    it("auto-width block subtracts horizontal margins from containing block") {
        val session = AlienRenderSession(CoverageAlienHostFactory(), 1280, 600, offscreenOnly = true)
        val pageManager = AlienWidgetNode(componentClassPrefix = "web-div", tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                marginLeft = CssLength.px(72)
            )
        }
        val innerFull = AlienWidgetNode(componentClassPrefix = "web-div", tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.PERCENT_100,
                height = CssLength.px(100)
            )
        }
        session.rootNode.addChild(pageManager)
        pageManager.addChild(innerFull)

        AlienLayoutEngine.layoutTree(session.rootNode, 1280f, 600f)
        expect(pageManager.bounds.x).toBe(72)
        expect(pageManager.bounds.width).toBe(1208)
        expect(innerFull.bounds.x).toBe(72)
        expect(innerFull.bounds.width).toBe(1208)
    }
}
