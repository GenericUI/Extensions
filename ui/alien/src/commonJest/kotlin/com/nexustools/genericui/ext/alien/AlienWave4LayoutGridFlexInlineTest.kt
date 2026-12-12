package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.AlignSelf
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.bootstrap.TextAlignment
import com.nexustools.genericui.enums.bootstrap.TextTransform
import com.nexustools.genericui.enums.css.CssAlignContent
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssGridAutoFlow
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.css.CssWhiteSpace
import com.nexustools.genericui.enums.css.CssWordBreak
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssAspectRatio
import com.nexustools.genericui.style.css.CssGridLine
import com.nexustools.genericui.style.css.CssGridPlacement
import com.nexustools.genericui.style.css.CssGridRepeatCount
import com.nexustools.genericui.style.css.CssGridTrackList
import com.nexustools.genericui.style.css.CssGridTrackSize
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class W4AlienLayoutHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "w4-alien-layout-host"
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
val alienWave4LayoutGridFlexInlineSuite: JestSuiteNode = jestSuite("AlienWave4LayoutGridFlexInlineTest") {

    test("AlienLayoutEngine CSS table, Bootstrap .row col-* wrapping, HStack FlexWrap, sticky positioning, and LazyGrid delegate") {
        val session = AlienRenderSession(W4AlienLayoutHostFactory(), 400, 600, offscreenOnly = true)
        session.styleSheets.clear()

        // 1. CSS display: table with display: table-cell children
        val table = AlienWidgetNode(tagName = "div", session = session).apply {
            styleSnapshot = styleSnapshot.copy(customClasses = setOf("d-table"))
            computedStyle = ComputedStyle(width = CssLength.px(300), columnGap = CssLength.px(10))
        }
        val cellA = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(width = CssLength.px(80), height = CssLength.px(30))
        }
        val cellB = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(width = CssLength.px(100), height = CssLength.px(40))
        }
        table.addChild(cellA)
        table.addChild(cellB)

        // 2. Bootstrap .row with col-6, col-8 (wraps to line 2)
        val bsRow = AlienWidgetNode(componentClassPrefix = "row", tagName = "div", session = session).apply {
            styleSnapshot = styleSnapshot.copy(customClasses = setOf("row"))
            computedStyle = ComputedStyle(width = CssLength.px(360), rowGap = CssLength.px(8), columnGap = CssLength.px(8))
        }
        val col1 = AlienWidgetNode(tagName = "div", session = session).apply {
            styleSnapshot = styleSnapshot.copy(customClasses = setOf("col-6"))
            computedStyle = ComputedStyle(height = CssLength.px(30))
        }
        val col2 = AlienWidgetNode(tagName = "div", session = session).apply {
            styleSnapshot = styleSnapshot.copy(customClasses = setOf("col-8"))
            computedStyle = ComputedStyle(height = CssLength.px(30))
        }
        bsRow.addChild(col1)
        bsRow.addChild(col2)

        // 3. HStack with FlexWrap.WRAP + JustifyContent.CENTER + AlignSelf.CENTER / END + flexGrow
        val hstackWrap = AlienWidgetNode(componentClassPrefix = "hstack", tagName = "div", session = session).apply {
            styleSnapshot = styleSnapshot.copy(
                flexWrap = FlexWrap.WRAP,
                justifyContent = JustifyContent.CENTER,
                alignItems = AlignItems.CENTER
            )
            computedStyle = ComputedStyle(width = CssLength.px(220), rowGap = CssLength.px(6), columnGap = CssLength.px(6))
        }
        val h1 = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(width = CssLength.px(130), height = CssLength.px(24), flexGrow = 1f)
        }
        val h2 = AlienWidgetNode(tagName = "div", session = session).apply {
            styleSnapshot = styleSnapshot.copy(alignSelf = AlignSelf.END)
            computedStyle = ComputedStyle(width = CssLength.px(130), height = CssLength.px(32))
        }
        hstackWrap.addChild(h1)
        hstackWrap.addChild(h2)

        // 4. Sticky header inside scrollable container
        val scrollBox = AlienWidgetNode(tagName = "div", session = session).apply {
            scrollOffsetY = 50
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.px(200),
                height = CssLength.px(120),
                overflow = OverflowBehavior.SCROLL
            )
        }
        val sticky = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(position = CssPosition.STICKY, top = CssLength.px(10), height = CssLength.px(30))
        }
        val scrollFiller = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(width = CssLength.px(180), height = CssLength.px(300))
        }
        scrollBox.addChild(sticky)
        scrollBox.addChild(scrollFiller)

        // 5. LazyGridContainerLayoutDelegate multi-column + horizontal fallback
        val lazyGrid = AlienWidgetNode(componentClassPrefix = "lazy-grid", tagName = "div", session = session).apply {
            attributes["data-columns"] = "3"
            computedStyle = ComputedStyle(width = CssLength.px(300), columnGap = CssLength.px(6), rowGap = CssLength.px(6))
        }
        repeat(4) { idx ->
            lazyGrid.addChild(
                AlienWidgetNode(tagName = "div", session = session).apply {
                    customMeasure = { _, _, _ -> Size(50, 40 + idx * 5) }
                }
            )
        }

        session.rootNode.addChild(table)
        session.rootNode.addChild(bsRow)
        session.rootNode.addChild(hstackWrap)
        session.rootNode.addChild(scrollBox)
        session.rootNode.addChild(lazyGrid)

        AlienLayoutEngine.layoutTree(session.rootNode, 400f, 600f)

        expect(cellB.bounds.x > cellA.bounds.right).toBe(true)
        expect(col2.bounds.y > col1.bounds.y).toBe(true)
        expect(h2.bounds.y > h1.bounds.y).toBe(true)
        expect(sticky.bounds.y).toBe(scrollBox.bounds.y + 10)
        expect(lazyGrid.children[1].bounds.x > lazyGrid.children[0].bounds.x).toBe(true)
        expect(lazyGrid.children[3].bounds.y > lazyGrid.children[0].bounds.y).toBe(true)

        // Direct fallback checks on LazyGridContainerLayoutDelegate
        expect(
            LazyGridContainerLayoutDelegate.arrangeChildren(lazyGrid, lazyGrid.children, 0, 0, 300, 200, 6, isHorizontal = true) { _, _ -> }
        ).toBe(false)
        lazyGrid.attributes["data-columns"] = "1"
        expect(
            LazyGridContainerLayoutDelegate.arrangeChildren(lazyGrid, lazyGrid.children, 0, 0, 300, 200, 6, isHorizontal = false) { _, _ -> }
        ).toBe(false)
    }

    test("AlienGridLayoutSolver column/dense flow, line spans, negative lines, percent/fit-content/minmax tracks") {
        val session = AlienRenderSession(W4AlienLayoutHostFactory(), 500, 400, offscreenOnly = true)
        session.styleSheets.clear()

        // Column-flow dense grid with percent, fit-content, min-content, minmax(fixed, percent), and span placements
        val gridColFlow = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                gridAutoFlow = CssGridAutoFlow.COLUMN_DENSE,
                width = CssLength.px(400),
                height = CssLength.px(200),
                gridTemplateColumns = CssGridTrackList(
                    tracks = listOf(
                        CssGridTrackSize.Fixed(CssLength.percent(25f)),
                        CssGridTrackSize.FitContent(CssLength.px(90)),
                        CssGridTrackSize.MinMax(CssLength.px(30), CssLength.percent(40f))
                    )
                ),
                gridTemplateRows = CssGridTrackList(
                    tracks = listOf(
                        CssGridTrackSize.Fixed(CssLength.px(50)),
                        CssGridTrackSize.Fixed(CssLength.AUTO)
                    )
                )
            )
        }
        val gSpanEnd = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                gridColumn = CssGridPlacement(CssGridLine.Span(2), CssGridLine.Index(3)),
                gridRow = CssGridPlacement(CssGridLine.Index(1))
            )
            customMeasure = { _, _, _ -> Size(180, 28) }
        }
        val gRowPinned = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                gridRow = CssGridPlacement(CssGridLine.Index(2), CssGridLine.Span(1))
            )
            customMeasure = { _, _, _ -> Size(60, 24) }
        }
        val gAuto1 = AlienWidgetNode(tagName = "div", session = session).apply {
            customMeasure = { _, _, _ -> Size(50, 24) }
        }
        val gAuto2 = AlienWidgetNode(tagName = "div", session = session).apply {
            customMeasure = { _, _, _ -> Size(50, 24) }
        }
        gridColFlow.addChild(gSpanEnd)
        gridColFlow.addChild(gRowPinned)
        gridColFlow.addChild(gAuto1)
        gridColFlow.addChild(gAuto2)

        // Indefinite shrink-to-fit grid (availPx <= 0 during flex shrink-to-fit pre-measure) exercising availPx<=0 track branches
        val flexWrap = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(display = CssDisplay.FLEX, width = CssLength.px(480))
        }
        val shrinkGrid = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                gridTemplateColumns = CssGridTrackList(
                    tracks = listOf(
                        CssGridTrackSize.Fixed(CssLength.percent(30f)),
                        CssGridTrackSize.MinMax(CssLength.px(20), CssLength.percent(50f)),
                        CssGridTrackSize.MinMax(CssLength.px(20), CssLength.MIN_CONTENT),
                        CssGridTrackSize.MinMax(CssLength.px(20), CssLength.px(80)),
                        CssGridTrackSize.FitContent(CssLength.px(70))
                    )
                )
            )
        }
        repeat(5) {
            shrinkGrid.addChild(
                AlienWidgetNode(tagName = "span", session = session).apply {
                    customMeasure = { _, _, _ -> Size(45, 20) }
                }
            )
        }
        flexWrap.addChild(shrinkGrid)

        session.rootNode.addChild(gridColFlow)
        session.rootNode.addChild(flexWrap)
        AlienLayoutEngine.layoutTree(session.rootNode, 500f, 400f)

        expect(gSpanEnd.bounds.width >= 100).toBe(true)
        expect(gRowPinned.bounds.y >= gridColFlow.bounds.y + 50).toBe(true)
        expect(shrinkGrid.bounds.width > 0).toBe(true)
    }

    test("AlienFlexLayoutSolver reversed axes, wrap-reverse alignContent, justifyContent variants, and freeze loop") {
        val session = AlienRenderSession(W4AlienLayoutHostFactory(), 400, 400, offscreenOnly = true)
        session.styleSheets.clear()

        val variants = listOf(
            Triple(FlexDirection.ROW_REVERSE, FlexWrap.WRAP_REVERSE, CssAlignContent.SPACE_BETWEEN),
            Triple(FlexDirection.COLUMN_REVERSE, FlexWrap.WRAP, CssAlignContent.SPACE_AROUND),
            Triple(FlexDirection.ROW, FlexWrap.WRAP, CssAlignContent.SPACE_EVENLY),
            Triple(FlexDirection.ROW, FlexWrap.WRAP, CssAlignContent.FLEX_END),
            Triple(FlexDirection.ROW, FlexWrap.WRAP, CssAlignContent.CENTER),
            Triple(FlexDirection.ROW, FlexWrap.WRAP, CssAlignContent.STRETCH)
        )
        for ((dir, wrap, ac) in variants) {
            val flex = AlienWidgetNode(tagName = "div", session = session).apply {
                styleSnapshot = styleSnapshot.copy(justifyContent = JustifyContent.BETWEEN)
                computedStyle = ComputedStyle(
                    display = CssDisplay.FLEX,
                    flexDirection = dir,
                    flexWrap = wrap,
                    alignContent = ac,
                    width = CssLength.px(200),
                    height = CssLength.px(180)
                )
            }
            val itemA = AlienWidgetNode(tagName = "div", session = session).apply {
                styleSnapshot = styleSnapshot.copy(alignSelf = AlignSelf.START)
                computedStyle = ComputedStyle(width = CssLength.px(120), height = CssLength.px(30), flexShrink = 1f, minWidth = CssLength.px(100))
            }
            val itemB = AlienWidgetNode(tagName = "div", session = session).apply {
                styleSnapshot = styleSnapshot.copy(alignSelf = AlignSelf.BASELINE)
                computedStyle = ComputedStyle(width = CssLength.px(120), height = CssLength.px(40), flexGrow = 1f, maxWidth = CssLength.px(140))
            }
            val itemC = AlienWidgetNode(tagName = "div", session = session).apply {
                styleSnapshot = styleSnapshot.copy(alignSelf = AlignSelf.STRETCH)
                computedStyle = ComputedStyle(width = CssLength.px(120), height = CssLength.px(25))
            }
            flex.addChild(itemA)
            flex.addChild(itemB)
            flex.addChild(itemC)
            session.rootNode.addChild(flex)
        }

        // Nowrap shrink with minWidth freeze loop + JustifyContent.EVENLY / AROUND
        val shrinkRow = AlienWidgetNode(tagName = "div", session = session).apply {
            styleSnapshot = styleSnapshot.copy(justifyContent = JustifyContent.EVENLY)
            computedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.ROW,
                flexWrap = FlexWrap.NOWRAP,
                width = CssLength.px(200),
                height = CssLength.px(50)
            )
        }
        val s1 = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(width = CssLength.px(160), height = CssLength.px(30), flexShrink = 1f, minWidth = CssLength.px(140))
        }
        val s2 = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(width = CssLength.px(160), height = CssLength.px(30), flexShrink = 2f, minWidth = CssLength.px(30))
        }
        shrinkRow.addChild(s1)
        shrinkRow.addChild(s2)
        session.rootNode.addChild(shrinkRow)

        AlienLayoutEngine.layoutTree(session.rootNode, 400f, 400f)

        expect(s1.bounds.width).toBe(140)
        expect(s2.bounds.width <= 60).toBe(true)
    }

    test("AlienInlineFormattingContext br breaks, textTransform, wordBreak, letter/word spacing, aspectRatio, and alignment") {
        val session = AlienRenderSession(W4AlienLayoutHostFactory(), 320, 300, offscreenOnly = true)
        session.styleSheets.clear()

        val block = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.px(160),
                textAlign = TextAlignment.CENTER,
                textTransform = TextTransform.CAPITALIZE,
                wordBreak = CssWordBreak.BREAK_ALL,
                letterSpacing = CssLength.px(1.5f)
            )
        }
        val spanRun = AlienWidgetNode(tagName = "#text", session = session).apply {
            inlineFlowText = "hello superlongunbreakableword world"
            computedStyle = ComputedStyle(
                display = CssDisplay.INLINE,
                textTransform = TextTransform.UPPERCASE,
                wordBreak = CssWordBreak.BREAK_ALL,
                letterSpacing = CssLength.px(1f)
            )
        }
        val brNode = AlienWidgetNode(tagName = "br", session = session)
        val inlineBlock = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.INLINE_BLOCK,
                width = CssLength.px(60),
                aspectRatio = CssAspectRatio.of(2.0f, 1.0f)
            )
        }
        val lowerRun = AlienWidgetNode(tagName = "#text", session = session).apply {
            inlineFlowText = "AFTER BR LINE"
            computedStyle = ComputedStyle(
                display = CssDisplay.INLINE,
                textTransform = TextTransform.LOWERCASE,
                whiteSpace = CssWhiteSpace.NOWRAP
            )
        }

        block.addChild(spanRun)
        block.addChild(brNode)
        block.addChild(inlineBlock)
        block.addChild(lowerRun)
        session.rootNode.addChild(block)

        AlienLayoutEngine.layoutTree(session.rootNode, 320f, 300f)

        expect(inlineBlock.bounds.height).toBe(30)
        expect(inlineBlock.bounds.y > spanRun.bounds.y).toBe(true)
        expect((spanRun.inlineLineFragments?.size ?: 0) >= 2).toBe(true)
    }
}
