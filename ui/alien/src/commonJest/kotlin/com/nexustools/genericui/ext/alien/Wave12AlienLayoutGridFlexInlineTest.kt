package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.ext.alien.impl.AlienImpl
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.AlignSelf
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.bootstrap.TextTransform
import com.nexustools.genericui.enums.css.CssAlignContent
import com.nexustools.genericui.enums.css.CssBoxSizing
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssFloat
import com.nexustools.genericui.enums.css.CssGridAutoFlow
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.enums.css.CssWhiteSpace
import com.nexustools.genericui.enums.css.CssWordBreak
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssAspectRatio
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssGridArea
import com.nexustools.genericui.style.css.CssGridLine
import com.nexustools.genericui.style.css.CssGridRepeatCount
import com.nexustools.genericui.style.css.CssGridTemplateAreas
import com.nexustools.genericui.style.css.CssGridTrackList
import com.nexustools.genericui.style.css.CssGridTrackSize
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.mapper.BootstrapStyleSnapshot
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class W12LayoutHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "w12-alien-layout-host"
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
val wave12AlienLayoutGridFlexInlineSuite: JestSuiteNode = jestSuite("Wave12AlienLayoutGridFlexInline") {

    test("AlienLayoutEngine html root font, indefinite % min/max, preferredSize, aspectRatio maxW clamp, underlay slot, relative/sticky/fixed/absolute, and visibility dirty reset") {
        val session = AlienRenderSession(W12LayoutHostFactory(), 800, 600, offscreenOnly = true)
        session.styleSheets.clear()
        val engine = AlienLayoutEngine()

        // html child sets root font size & definite height
        val htmlChild = AlienWidgetNode(tagName = "html", session = session).apply {
            authorComputedStyle = ComputedStyle(
                fontSize = CssLength.px(20),
                height = CssLength.px(200)
            )
        }
        session.rootNode.addChild(htmlChild)

        // Box with indefinite parent width/height and % minWidth/maxWidth/maxHeight, plus preferredSize fallback
        val shrinkParent = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(display = CssDisplay.INLINE_FLEX)
        }
        val pctMinMaxChild = AlienWidgetNode(tagName = "div", session = session).apply {
            preferredSize = Size(48, 24)
            authorComputedStyle = ComputedStyle(
                minWidth = CssLength.percent(50),
                maxWidth = CssLength.percent(80),
                maxHeight = CssLength.percent(90)
            )
        }
        shrinkParent.addChild(pctMinMaxChild)
        htmlChild.addChild(shrinkParent)

        // Replaced img with aspectRatio + maxWidth clamp when height fixed, and % width + maxHeight + maxWidth
        val imgHeightMaxW = AlienWidgetNode(tagName = "img", session = session).apply {
            intrinsicWidth = 200f
            intrinsicHeight = 100f
            authorComputedStyle = ComputedStyle(
                height = CssLength.px(40),
                maxWidth = CssLength.px(60)
            )
        }
        val imgPctMaxHMaxW = AlienWidgetNode(tagName = "img", session = session).apply {
            intrinsicWidth = 200f
            intrinsicHeight = 100f
            authorComputedStyle = ComputedStyle(
                width = CssLength.percent(50),
                maxHeight = CssLength.px(30),
                maxWidth = CssLength.px(80),
                aspectRatio = CssAspectRatio(2f, 1f)
            )
        }
        htmlChild.addChild(imgHeightMaxW)
        htmlChild.addChild(imgPctMaxHMaxW)

        // Underlay slot with wrapped native impl returning bounds, and one with zero bounds
        val hostFactory = W12LayoutHostFactory()
        val underlayBtnValid = hostFactory.createButton("btn")
        (underlayBtnValid as AlienImpl).node.bounds = Rect(0, 0, 190, 130)
        val underlayValid = AlienWidgetNode(tagName = "div", session = session).apply {
            wrappedUnderlayNativeImpl = underlayBtnValid
        }
        val underlayBtnZero = hostFactory.createButton("btn")
        (underlayBtnZero as AlienImpl).node.bounds = Rect(0, 0, 0, 0)
        val underlayZero = AlienWidgetNode(tagName = "div", session = session).apply {
            wrappedUnderlayNativeImpl = underlayBtnZero
        }
        htmlChild.addChild(underlayValid)
        htmlChild.addChild(underlayZero)

        // Relative with right/bottom, sticky without scroll ancestor, fixed deeply nested, absolute with left+right and top+bottom
        val relRightBottom = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                position = CssPosition.RELATIVE,
                right = CssLength.px(12),
                bottom = CssLength.px(8),
                width = CssLength.px(40),
                height = CssLength.px(20)
            )
        }
        val stickyStandalone = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                position = CssPosition.STICKY,
                top = CssLength.px(10),
                width = CssLength.px(40),
                height = CssLength.px(20)
            )
        }
        val absBox = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(10),
                right = CssLength.px(10),
                top = CssLength.px(5),
                bottom = CssLength.px(5)
            )
        }
        val fixedChild = AlienWidgetNode(tagName = "div", session = session).apply {
            preferredSize = Size(55, 25)
            authorComputedStyle = ComputedStyle(
                position = CssPosition.FIXED,
                left = CssLength.px(4),
                top = CssLength.px(4)
            )
        }
        htmlChild.addChild(relRightBottom)
        htmlChild.addChild(stickyStandalone)
        htmlChild.addChild(absBox)
        relRightBottom.addChild(fixedChild)

        val tracker = AlienUpdateRegionTracker()
        engine.performLayout(session.rootNode, 800, 600, updateTracker = tracker)

        // INLINE_FLEX parent shrinks to 48 during measure, then arrangeFlexContainer applies maxWidth=80% twice (48 -> 38 -> 30)
        expect(pctMinMaxChild.measuredSize.width).toEqual(30)
        expect(pctMinMaxChild.measuredSize.height).toEqual(24)
        // Indefinite parent dimensions ignore % minWidth/maxWidth/maxHeight and preserve preferredSize fallback (48x24)
        val indefiniteMeasured = engine.measureNode(
            pctMinMaxChild,
            availableWidth = 800,
            availableHeight = 600,
            hasDefiniteParentHeight = false,
            hasDefiniteParentWidth = false
        )
        expect(indefiniteMeasured.width).toEqual(48)
        expect(indefiniteMeasured.height).toEqual(24)
        expect(imgHeightMaxW.measuredSize.width).toEqual(60)
        expect(imgHeightMaxW.measuredSize.height).toEqual(40)
        expect(imgPctMaxHMaxW.measuredSize.width).toEqual(60)
        expect(imgPctMaxHMaxW.measuredSize.height).toEqual(30)
        expect(underlayValid.measuredSize.width).toEqual(190)
        expect(underlayValid.measuredSize.height).toEqual(130)
        expect(underlayZero.measuredSize.width >= 160).toBe(true)
        expect(underlayZero.measuredSize.height >= 120).toBe(true)
        expect(absBox.bounds.width).toEqual(780)
        expect(absBox.bounds.height).toEqual(590)
        expect(fixedChild.bounds.width).toEqual(55)
        expect(fixedChild.bounds.height).toEqual(25)

        // Zero-width measure with maxWidth and unrendered bounds transition
        val zeroAvailBox = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(maxWidth = CssLength.px(90))
        }
        engine.measureNode(zeroAvailBox, availableWidth = 0, availableHeight = 100)
        expect(zeroAvailBox.measuredSize.width <= 90).toBe(true)

        relRightBottom.visible = false
        engine.arrangeNode(relRightBottom, Rect(0, 0, 40, 20), updateTracker = tracker)
        expect(relRightBottom.bounds).toEqual(Rect(0, 0, 0, 0))
    }

    test("AlienLayoutEngine horizontal flex-wrap fallback, Bootstrap row col-auto/gap tokens, layoutDelegate, content-box, collapseMargins, and shouldStretchHorizontally") {
        val session = AlienRenderSession(W12LayoutHostFactory(), 400, 400, offscreenOnly = true)
        session.styleSheets.clear()
        val engine = AlienLayoutEngine()

        // 1. Horizontal flex-wrap with shrink-cross child triggers arrangeHorizontalFlexOrRow multi-line path
        val flexWrapRow = AlienWidgetNode(tagName = "div", componentClassPrefix = "hstack", session = session).apply {
            authorComputedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.ROW,
                flexWrap = FlexWrap.WRAP_REVERSE,
                justifyContent = JustifyContent.CENTER,
                alignItems = AlignItems.END,
                rowGap = CssLength.px(6),
                columnGap = CssLength.px(4),
                width = CssLength.px(200)
            )
        }
        val shrinkChild = AlienWidgetNode(tagName = "hr", componentClassPrefix = "hr", session = session).apply {
            attributes["data-stack-shrink-cross"] = "true"
            authorComputedStyle = ComputedStyle(width = CssLength.px(120), height = CssLength.percent(100))
        }
        val growWrapChild = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                width = CssLength.px(100),
                height = CssLength.px(30),
                flexGrow = 1f,
                alignSelf = AlignSelf.CENTER
            )
        }
        val endWrapChild = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                width = CssLength.px(120),
                height = CssLength.px(20),
                alignSelf = AlignSelf.END
            )
        }
        flexWrapRow.addChild(shrinkChild)
        flexWrapRow.addChild(growWrapChild)
        flexWrapRow.addChild(endWrapChild)

        // 2. Single-line arrangeHorizontalFlexOrRow with customMeasure height re-measure, maxHeight, flexGrow, END justify
        val singleRow = AlienWidgetNode(tagName = "div", componentClassPrefix = "hstack", session = session).apply {
            authorComputedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.ROW,
                justifyContent = JustifyContent.END,
                width = CssLength.px(240),
                height = CssLength.px(80)
            )
        }
        val remeasChild = AlienWidgetNode(tagName = "div", session = session).apply {
            attributes["data-stack-shrink-cross"] = "true"
            authorComputedStyle = ComputedStyle(maxHeight = CssLength.px(50))
            customMeasure = { _, h, _ -> Size(30, if (h > 0) h else 20) }
        }
        val singleGrow = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(width = CssLength.px(40), height = CssLength.px(20), flexGrow = 2f)
        }
        singleRow.addChild(remeasChild)
        singleRow.addChild(singleGrow)

        // 3. Bootstrap row with col-auto, unclassed child, and gap-1..gap-5
        val bsRow = AlienWidgetNode(tagName = "div", componentClassPrefix = "row", session = session).apply {
            styleSnapshot = BootstrapStyleSnapshot(componentPrefix = "row", customClasses = setOf("row", "gap-3"))
        }
        val colAuto = AlienWidgetNode(tagName = "div", session = session).apply {
            styleSnapshot = BootstrapStyleSnapshot(componentPrefix = "div", customClasses = setOf("col-auto"))
            authorComputedStyle = ComputedStyle(height = CssLength.px(20))
        }
        val colPlain = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(height = CssLength.px(20))
        }
        bsRow.addChild(colAuto)
        bsRow.addChild(colPlain)

        // 4. Vertical stack with content-box width/minWidth/minHeight, 0px width, mixed +/- margins, custom layoutDelegate, and stretch rules
        val vStack = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(width = CssLength.px(200))
        }
        val contentBoxChild = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                boxSizing = CssBoxSizing.CONTENT_BOX,
                width = CssLength.px(60),
                minWidth = CssLength.px(70),
                minHeight = CssLength.px(25),
                padding = CssEdgeLengths.px(4),
                marginBottom = CssLength.px(20)
            )
        }
        val negMarginChild = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                width = CssLength.px(0),
                marginTop = CssLength.px(-6),
                height = CssLength.px(10)
            )
        }
        val btnInline = AlienWidgetNode(tagName = "button", componentClassPrefix = "btn", session = session).apply {
            authorComputedStyle = ComputedStyle(height = CssLength.px(24))
        }
        val floatChild = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                floatSide = CssFloat.LEFT,
                width = CssLength.px(30),
                height = CssLength.px(15)
            )
        }
        vStack.addChild(contentBoxChild)
        vStack.addChild(negMarginChild)
        vStack.addChild(btnInline)
        vStack.addChild(floatChild)

        var delegateInvoked = 0
        val delegateBox = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(width = CssLength.px(120), height = CssLength.px(40))
            layoutDelegate = object : AlienContainerLayoutDelegate {
                override fun arrangeChildren(
                    node: AlienWidgetNode,
                    flowChildren: List<AlienWidgetNode>,
                    contentX: Int,
                    contentY: Int,
                    contentW: Int,
                    contentH: Int,
                    gapPx: Int,
                    isHorizontal: Boolean,
                    arrangeChild: (AlienWidgetNode, Rect) -> Unit
                ): Boolean {
                    delegateInvoked++
                    for (c in flowChildren) {
                        arrangeChild(c, Rect(contentX, contentY, contentW, contentH))
                    }
                    return true
                }
            }
        }
        delegateBox.addChild(AlienWidgetNode(tagName = "div", session = session))

        session.rootNode.addChild(flexWrapRow)
        session.rootNode.addChild(singleRow)
        session.rootNode.addChild(bsRow)
        session.rootNode.addChild(vStack)
        session.rootNode.addChild(delegateBox)

        engine.performLayout(session.rootNode, 400, 400)

        expect(growWrapChild.bounds.y > shrinkChild.bounds.y).toBe(true)
        expect(remeasChild.bounds.height <= 50).toBe(true)
        expect(contentBoxChild.bounds.width).toEqual(78) // 70 + 4*2 padding
        expect(contentBoxChild.bounds.height).toEqual(33) // 25 + 4*2 padding
        expect(negMarginChild.bounds.y).toEqual(contentBoxChild.bounds.bottom + 14) // 20 + (-6)
        expect(delegateInvoked).toEqual(1)

        // AlienLayoutKind coverage for btn-group / input-group
        expect(AlienLayoutKind.fromComponentClassPrefix("btn-group")).toEqual(AlienLayoutKind.BUTTON_GROUP)
        expect(AlienLayoutKind.fromComponentClassPrefix("input-group")).toEqual(AlienLayoutKind.INPUT_GROUP)
        expect(AlienLayoutKind.INPUT_GROUP.disablesW3cFlexAutoDispatch).toBe(true)
    }

    test("AlienGridLayoutSolver track functions, content-box, replaced aspect ratio, templateAreas, named/span lines, sub-1fr, and nested min-content") {
        val session = AlienRenderSession(W12LayoutHostFactory(), 480, 360, offscreenOnly = true)
        session.styleSheets.clear()
        val engine = AlienLayoutEngine()

        // 1. Grid with min-content, max-content, fit-content, minmax, 0.5fr (< 1fr!), and auto-fit unused rows
        val grid1 = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                width = CssLength.px(320),
                height = CssLength.px(200),
                gridTemplateColumns = CssGridTrackList(
                    listOf(
                        CssGridTrackSize.Fixed(CssLength.MIN_CONTENT),
                        CssGridTrackSize.Fixed(CssLength.MAX_CONTENT),
                        CssGridTrackSize.FitContent(CssLength.px(70)),
                        CssGridTrackSize.Fixed(CssLength(0.5f, CssUnit.FR))
                    )
                ),
                gridAutoRows = CssGridTrackList(listOf(CssGridTrackSize.Fixed(CssLength.AUTO))),
                columnGap = CssLength.px(4),
                rowGap = CssLength.px(4)
            )
        }
        val gItemContentBox = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                boxSizing = CssBoxSizing.CONTENT_BOX,
                width = CssLength.px(40),
                minWidth = CssLength.px(30),
                maxWidth = CssLength.px(80),
                height = CssLength.px(20),
                minHeight = CssLength.px(16),
                maxHeight = CssLength.px(40),
                padding = CssEdgeLengths.px(4)
            )
        }
        val gItemImgExplicitH = AlienWidgetNode(tagName = "img", session = session).apply {
            intrinsicWidth = 200f
            intrinsicHeight = 100f
            authorComputedStyle = ComputedStyle(
                height = CssLength.px(30),
                minWidth = CssLength.px(20),
                maxWidth = CssLength.px(50)
            )
        }
        val gItemImgShrink = AlienWidgetNode(tagName = "img", session = session).apply {
            intrinsicWidth = 300f
            intrinsicHeight = 150f
        }
        val gItemRowStartOnly = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                gridRowStart = CssGridLine.Named("r", 2),
                gridColumnEnd = CssGridLine.Span(2),
                height = CssLength.px(20)
            )
        }
        val gItemSpanFixed = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                gridArea = CssGridArea.Lines(
                    CssGridLine.Index(1),
                    CssGridLine.Index(1),
                    CssGridLine.Index(2),
                    CssGridLine.Index(3)
                ),
                width = CssLength.px(140),
                height = CssLength.px(20)
            )
        }
        grid1.addChild(gItemContentBox)
        grid1.addChild(gItemImgExplicitH)
        grid1.addChild(gItemImgShrink)
        grid1.addChild(gItemRowStartOnly)
        grid1.addChild(gItemSpanFixed)

        // 2. Grid under indefinite width/height with percent tracks, auto-fill repeat, template areas, and nested grid + row-flex min-content
        val outerGrid = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                display = CssDisplay.INLINE_GRID,
                gridTemplateColumns = CssGridTrackList(
                    listOf(
                        CssGridTrackSize.MinMax(CssLength.px(40), CssLength.px(90)),
                        CssGridTrackSize.Fixed(CssLength.AUTO)
                    )
                ),
                gridTemplateAreas = CssGridTemplateAreas.parse("\"a b\""),
                gridAutoFlow = CssGridAutoFlow.COLUMN_DENSE
            )
        }
        val nestedGridChild = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                gridTemplateColumns = CssGridTrackList(
                    listOf(
                        CssGridTrackSize.Fixed(CssLength.px(35)),
                        CssGridTrackSize.MinMax(CssLength.px(25), CssLength.AUTO)
                    )
                )
            )
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                authorComputedStyle = ComputedStyle(width = CssLength.px(80), height = CssLength.px(12), gridColumnEnd = CssGridLine.Span(2))
            })
        }
        val nestedRowFlex = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.ROW,
                columnGap = CssLength.px(6)
            )
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                preferredSize = Size(30, 14)
            })
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                preferredSize = Size(25, 14)
            })
        }
        outerGrid.addChild(nestedGridChild)
        outerGrid.addChild(nestedRowFlex)

        // 3. Auto-fill repeat with percent minSpec
        val autoFillGrid = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                width = CssLength.px(200),
                gridTemplateColumns = CssGridTrackList(
                    listOf(
                        CssGridTrackSize.Repeat(
                            CssGridRepeatCount.AutoFill,
                            listOf(CssGridTrackSize.Fixed(CssLength.percent(25)))
                        )
                    )
                )
            )
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                authorComputedStyle = ComputedStyle(height = CssLength.px(20))
            })
        }

        session.rootNode.addChild(grid1)
        session.rootNode.addChild(outerGrid)
        session.rootNode.addChild(autoFillGrid)

        engine.performLayout(session.rootNode, 480, 360)

        expect(gItemContentBox.bounds.width).toEqual(48) // 40 + 8
        expect(gItemContentBox.bounds.height).toEqual(28) // 20 + 8
        expect(gItemImgExplicitH.bounds.width <= 50).toBe(true)
        expect(outerGrid.measuredSize.width >= 60).toBe(true)
        expect(autoFillGrid.bounds.width).toEqual(200)
    }

    test("AlienFlexLayoutSolver inline-flex shrinkOnly, space-between align-content, negative justify around/evenly, and AlienInlineFormattingContext capitalize/pre/inline-wrap") {
        val session = AlienRenderSession(W12LayoutHostFactory(), 320, 260, offscreenOnly = true)
        session.styleSheets.clear()
        val engine = AlienLayoutEngine()

        // 1. inline-flex shrinkOnly & justifyContent AROUND/EVENLY with negative free space & alignContent SPACE_BETWEEN
        val wrapFlex = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.ROW,
                flexWrap = FlexWrap.WRAP,
                alignContent = CssAlignContent.SPACE_BETWEEN,
                justifyContent = JustifyContent.AROUND,
                width = CssLength.px(100),
                height = CssLength.px(120)
            )
        }
        val fChild1 = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(width = CssLength.px(130), minWidth = CssLength.px(120), height = CssLength.px(20))
        }
        val fChild2 = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(width = CssLength.px(70), height = CssLength.px(20))
        }
        wrapFlex.addChild(fChild1)
        wrapFlex.addChild(fChild2)

        val inlineFlexOverflow = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                display = CssDisplay.INLINE_FLEX,
                flexDirection = FlexDirection.ROW,
                justifyContent = JustifyContent.EVENLY,
                width = CssLength.px(100)
            )
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                authorComputedStyle = ComputedStyle(width = CssLength.px(80), minWidth = CssLength.px(70), height = CssLength.px(20))
            })
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                authorComputedStyle = ComputedStyle(width = CssLength.px(60), minWidth = CssLength.px(60), height = CssLength.px(20))
            })
        }

        // 2. Inline formatting context: whiteSpace=pre, textTransform=capitalize, inline container child, edge spaces
        val inlinePara = AlienWidgetNode(tagName = "p", session = session).apply {
            authorComputedStyle = ComputedStyle(
                width = CssLength.px(140),
                whiteSpace = CssWhiteSpace.NORMAL,
                textTransform = TextTransform.CAPITALIZE
            )
        }
        val inlineSpanContainer = AlienWidgetNode(tagName = "span", session = session).apply {
            authorComputedStyle = ComputedStyle(display = CssDisplay.INLINE)
            addChild(AlienWidgetNode(tagName = "#text", session = session).apply {
                attributes["text"] = "hello world from alien inline wrapping container "
                authorComputedStyle = ComputedStyle(
                    display = CssDisplay.INLINE,
                    wordBreak = CssWordBreak.BREAK_WORD
                )
            })
        }
        val preText = AlienWidgetNode(tagName = "span", session = session).apply {
            authorComputedStyle = ComputedStyle(
                display = CssDisplay.INLINE,
                whiteSpace = CssWhiteSpace.PRE
            )
            attributes["text"] = "pre   line"
            customMeasure = { availW, _, _ -> Size(if (availW in 1..60) 60 else 90, 18) }
        }
        inlinePara.addChild(inlineSpanContainer)
        inlinePara.addChild(preText)

        session.rootNode.addChild(wrapFlex)
        session.rootNode.addChild(inlineFlexOverflow)
        session.rootNode.addChild(inlinePara)

        engine.performLayout(session.rootNode, 320, 260)

        expect(fChild2.bounds.y > fChild1.bounds.y).toBe(true)
        expect(inlinePara.bounds.width).toEqual(140)
        expect(inlinePara.bounds.height > 0).toBe(true)
    }
}
