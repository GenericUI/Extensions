package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.bootstrap.TextTransform
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssFloat
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.css.CssWhiteSpace
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssFontFamily
import com.nexustools.genericui.style.css.CssGridLine
import com.nexustools.genericui.style.css.CssGridTrackList
import com.nexustools.genericui.style.css.CssGridTrackSize
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.mapper.BootstrapStyleSnapshot
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class W13LayoutHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "w13-alien-layout-host"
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
val wave13AlienLayoutAndGridSuite: JestSuiteNode = jestSuite("Wave13AlienLayoutAndGrid") {

    test("covers AlienGridLayoutSolver aspect ratio clamp, MinMax non-flex bounds, fixed/min-content spans, negative/auto lines, and nowrap customMeasure") {
        val session = AlienRenderSession(W13LayoutHostFactory(), 420, 360, offscreenOnly = true)
        session.styleSheets.clear()
        val engine = AlienLayoutEngine()

        // 1. Grid with definite width & height testing aspect-ratio scaling in both directions
        val aspectGrid = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                width = CssLength.px(240),
                height = CssLength.px(120),
                gridTemplateColumns = CssGridTrackList(
                    listOf(
                        CssGridTrackSize.Fixed(CssLength.px(80)),
                        CssGridTrackSize.Fixed(CssLength.px(160))
                    )
                ),
                gridTemplateRows = CssGridTrackList(
                    listOf(
                        CssGridTrackSize.Fixed(CssLength.px(80))
                    )
                )
            )
        }
        // Wide image (200x100) in 80x80 cell -> finalW < measuredW => finalH = 40
        val wideImg = AlienWidgetNode(tagName = "img", session = session).apply {
            intrinsicWidth = 200f
            intrinsicHeight = 100f
        }
        // Tall image (100x200) in 160x80 cell -> finalH < measuredH => finalW = 40
        val tallImg = AlienWidgetNode(tagName = "img", session = session).apply {
            intrinsicWidth = 100f
            intrinsicHeight = 200f
        }
        aspectGrid.addChild(wideImg)
        aspectGrid.addChild(tallImg)

        // 2. Grid with MinMax(px, MIN_CONTENT), MinMax(px, MAX_CONTENT), fixed+fixed span, min-content+min-content span, Auto end line, and nowrap customMeasure
        val mixedGrid = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                width = CssLength.px(300),
                gridTemplateColumns = CssGridTrackList(
                    listOf(
                        CssGridTrackSize.Fixed(CssLength.px(30)),
                        CssGridTrackSize.Fixed(CssLength.px(30)),
                        CssGridTrackSize.Fixed(CssLength.MIN_CONTENT),
                        CssGridTrackSize.MinMax(CssLength.px(20), CssLength.MIN_CONTENT)
                    )
                )
            )
        }
        val fixedSpanItem = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                gridColumnStart = CssGridLine.Index(1),
                gridColumnEnd = CssGridLine.Span(2),
                width = CssLength.px(100),
                height = CssLength.px(16)
            )
        }
        val minContentSpanItem = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                gridColumnStart = CssGridLine.Index(3),
                gridColumnEnd = CssGridLine.Span(2),
                width = CssLength.px(90),
                height = CssLength.px(16)
            )
        }
        val autoEndLineItem = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                gridColumnStart = CssGridLine.Index(2),
                gridColumnEnd = CssGridLine.Auto,
                height = CssLength.px(16)
            )
        }
        val nowrapCustomItem = AlienWidgetNode(tagName = "span", session = session).apply {
            authorComputedStyle = ComputedStyle(
                whiteSpace = CssWhiteSpace.NOWRAP,
                height = CssLength.px(16)
            )
            customMeasure = { availW, _, _ -> Size(if (availW <= 0) 75 else 50, 16) }
        }
        // Extra item to force auto column creation beyond explicitCols (hits TrackSizeSpec.Auto())
        val extraAutoColItem = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                gridColumnStart = CssGridLine.Index(5),
                height = CssLength.px(16)
            )
        }
        mixedGrid.addChild(fixedSpanItem)
        mixedGrid.addChild(minContentSpanItem)
        mixedGrid.addChild(autoEndLineItem)
        mixedGrid.addChild(nowrapCustomItem)
        mixedGrid.addChild(extraAutoColItem)

        // 3. Shrink-to-fit inline-grid with indefinite width and MinMax(20px, MIN_CONTENT) + FitContent + Percent + Auto
        val indefGrid = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                display = CssDisplay.INLINE_GRID,
                gridTemplateColumns = CssGridTrackList(
                    listOf(
                        CssGridTrackSize.MinMax(CssLength.px(20), CssLength.MIN_CONTENT),
                        CssGridTrackSize.FitContent(CssLength.px(50)),
                        CssGridTrackSize.Fixed(CssLength.percent(25))
                    )
                )
            )
            addChild(AlienWidgetNode(tagName = "div", session = session).apply { preferredSize = Size(40, 14) })
            addChild(AlienWidgetNode(tagName = "div", session = session).apply { preferredSize = Size(30, 14) })
            addChild(AlienWidgetNode(tagName = "div", session = session).apply { preferredSize = Size(25, 14) })
        }

        session.rootNode.addChild(aspectGrid)
        session.rootNode.addChild(mixedGrid)
        session.rootNode.addChild(indefGrid)

        engine.performLayout(session.rootNode, 420, 360)

        expect(wideImg.bounds.width).toBe(80)
        expect(wideImg.bounds.height).toBe(40)
        expect(tallImg.bounds.height).toBe(80)
        expect(tallImg.bounds.width).toBe(40)
        expect(fixedSpanItem.bounds.width >= 100).toBe(true)
        expect(extraAutoColItem.bounds.x > 0).toBe(true)
        expect(indefGrid.measuredSize.width >= 60).toBe(true)
    }

    test("covers AlienLayoutEngine sticky, Bootstrap gap-0..5, equal .col/.col-auto, HStack flex-wrap justify/align, explicit 0px width, FlexSolver freeze loops, and InlineFormattingContext") {
        val session = AlienRenderSession(W13LayoutHostFactory(), 360, 420, offscreenOnly = true)
        session.styleSheets.clear()
        val engine = AlienLayoutEngine()

        // 1. Sticky child inside non-scrolling root + explicit 0px width inline-block child
        val stickyNode = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                position = CssPosition.STICKY,
                top = CssLength.px(12),
                width = CssLength.px(100),
                height = CssLength.px(20)
            )
        }
        val zeroWidthBlock = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                width = CssLength.px(0),
                height = CssLength.px(10)
            )
        }
        session.rootNode.addChild(stickyNode)
        session.rootNode.addChild(zeroWidthBlock)

        // 2. Bootstrap .row (requires Bootstrap stylesheet) with .col (equal width) and .col-auto, plus gap-0..gap-5 + gap-other
        val bsSession = AlienRenderSession(W13LayoutHostFactory(), 360, 420, offscreenOnly = true)
        for (gapCls in listOf("gap-0", "gap-1", "gap-2", "gap-3", "gap-4", "gap-5", "gap-other")) {
            val row = AlienWidgetNode(tagName = "div", session = bsSession).apply {
                styleSnapshot = BootstrapStyleSnapshot(
                    display = DisplayMode.FLEX,
                    customClasses = setOf("row", gapCls)
                )
                authorComputedStyle = ComputedStyle(width = CssLength.px(240))
                addChild(AlienWidgetNode(tagName = "div", session = bsSession).apply {
                    styleSnapshot = BootstrapStyleSnapshot(customClasses = setOf("col"))
                    authorComputedStyle = ComputedStyle(height = CssLength.px(18))
                })
                addChild(AlienWidgetNode(tagName = "div", session = bsSession).apply {
                    styleSnapshot = BootstrapStyleSnapshot(customClasses = setOf("col-auto"))
                    authorComputedStyle = ComputedStyle(width = CssLength.px(60), height = CssLength.px(18))
                })
            }
            bsSession.rootNode.addChild(row)
        }
        engine.performLayout(bsSession.rootNode, 360, 420)

        // 3. HStack with FlexDirection.ROW (non-W3C flex) entering arrangeHorizontalContainer: FlexWrap.WRAP + JustifyContent.END + AlignItems.CENTER and single-line JustifyContent.CENTER
        val wrapHStack = AlienWidgetNode(tagName = "div", componentClassPrefix = "hstack", session = session).apply {
            styleSnapshot = BootstrapStyleSnapshot(flexDirection = FlexDirection.ROW)
            authorComputedStyle = ComputedStyle(
                width = CssLength.px(120),
                flexWrap = FlexWrap.WRAP,
                justifyContent = JustifyContent.END,
                alignItems = AlignItems.CENTER
            )
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                authorComputedStyle = ComputedStyle(width = CssLength.px(80), height = CssLength.px(20))
            })
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                authorComputedStyle = ComputedStyle(width = CssLength.px(70), height = CssLength.px(12))
            })
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                authorComputedStyle = ComputedStyle(width = CssLength.px(30), height = CssLength.px(24))
            })
        }
        val centerHStack = AlienWidgetNode(tagName = "div", componentClassPrefix = "hstack", session = session).apply {
            styleSnapshot = BootstrapStyleSnapshot(flexDirection = FlexDirection.ROW)
            authorComputedStyle = ComputedStyle(
                width = CssLength.px(200),
                justifyContent = JustifyContent.CENTER
            )
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                authorComputedStyle = ComputedStyle(width = CssLength.px(50), height = CssLength.px(18))
            })
        }
        session.rootNode.addChild(wrapHStack)
        session.rootNode.addChild(centerHStack)

        // 4. AlienFlexLayoutSolver: nowrap #text child, overflow-hidden child, and growing-with-negative-remainingFree after clamping maxWidth
        val flexFreezeBox = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.ROW,
                width = CssLength.px(100),
                height = CssLength.px(40)
            )
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                authorComputedStyle = ComputedStyle(
                    flexGrow = 1f,
                    width = CssLength.px(40),
                    maxWidth = CssLength.px(10)
                )
            })
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                authorComputedStyle = ComputedStyle(
                    flexGrow = 1f,
                    width = CssLength.px(80)
                )
            })
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                authorComputedStyle = ComputedStyle(
                    overflow = OverflowBehavior.HIDDEN,
                    width = CssLength.px(30),
                    height = CssLength.px(20)
                )
                addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                    preferredSize = Size(90, 10)
                })
            })
            addChild(AlienWidgetNode(tagName = "#text", session = session).apply {
                attributes["text"] = "nowrap-text"
                authorComputedStyle = ComputedStyle(whiteSpace = CssWhiteSpace.NOWRAP)
                preferredSize = Size(45, 14)
            })
        }
        session.rootNode.addChild(flexFreezeBox)

        // 5. AlienInlineFormattingContext: trailing space trim on wrap + text-transform: capitalize + float exclusion + custom fontFamily
        val inlineBox = AlienWidgetNode(tagName = "p", session = session).apply {
            authorComputedStyle = ComputedStyle(
                width = CssLength.px(95),
                textTransform = TextTransform.CAPITALIZE,
                fontFamily = CssFontFamily.named("sans-serif"),
                letterSpacing = CssLength.px(0.5f)
            )
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                authorComputedStyle = ComputedStyle(
                    floatSide = CssFloat.LEFT,
                    width = CssLength.px(30),
                    height = CssLength.px(20)
                )
            })
            addChild(AlienWidgetNode(tagName = "#text", session = session).apply {
                attributes["text"] = "alpha beta gamma delta epsilon "
                inlineFlowText = "alpha beta gamma delta epsilon "
                authorComputedStyle = ComputedStyle(display = CssDisplay.INLINE)
            })
        }
        session.rootNode.addChild(inlineBox)

        engine.performLayout(session.rootNode, 360, 420)

        expect(stickyNode.bounds.height).toBe(20)
        expect(wrapHStack.bounds.height >= 44).toBe(true)
        expect(centerHStack.children.first().bounds.x).toBe(75)
        expect(inlineBox.bounds.height > 20).toBe(true)
    }
}
