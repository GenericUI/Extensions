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
import com.nexustools.genericui.enums.css.CssBoxSizing
import com.nexustools.genericui.enums.css.CssClear
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssFloat
import com.nexustools.genericui.enums.css.CssGridAutoFlow
import com.nexustools.genericui.enums.css.CssJustifySelf
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.enums.css.CssWhiteSpace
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
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssGridLine
import com.nexustools.genericui.style.css.CssGridTrackList
import com.nexustools.genericui.style.css.CssGridTrackSize
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.mapper.BootstrapStyleSnapshot
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class W8LayoutHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "w8-alien-layout-host"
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
val wave8AlienLayoutGridFlexInlineSuite: JestSuiteNode = jestSuite("Wave8AlienLayoutGridFlexInline") {

    test("AlienGridLayoutSolver tracks (percent, min/max-content, fit-content, fr floors), grid lines, aspect-ratio, and min-content calculation") {
        val session = AlienRenderSession(W8LayoutHostFactory(), 400, 320, offscreenOnly = true)
        session.styleSheets.clear()

        // Grid 1: mixed track types + alignItems START/END/CENTER + justifySelf END + grid lines
        for (align in listOf(AlignItems.START, AlignItems.END, AlignItems.CENTER)) {
            val grid = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    display = CssDisplay.GRID,
                    width = CssLength.px(280),
                    height = CssLength.px(200),
                    alignItems = align,
                    gridTemplateColumns = CssGridTrackList(
                        listOf(
                            CssGridTrackSize.Fixed(CssLength.percent(25)),
                            CssGridTrackSize.Fixed(CssLength.MIN_CONTENT),
                            CssGridTrackSize.Fixed(CssLength.MAX_CONTENT),
                            CssGridTrackSize.FitContent(CssLength.px(60)),
                            CssGridTrackSize.MinMax(CssLength.px(20), CssLength.fr(1)),
                            CssGridTrackSize.Fixed(CssLength.fr(2))
                        )
                    ),
                    gridTemplateRows = CssGridTrackList(
                        listOf(
                            CssGridTrackSize.MinMax(CssLength.px(20), CssLength.px(50)),
                            CssGridTrackSize.Fixed(CssLength.AUTO)
                        )
                    )
                )
            }
            val itemA = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    height = CssLength.px(30),
                    aspectRatio = CssAspectRatio(2f, 1f),
                    maxWidth = CssLength.px(50),
                    minWidth = CssLength.px(20),
                    justifySelf = CssJustifySelf.END
                )
            }
            val itemB = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    gridColumnStart = CssGridLine.Index(4),
                    gridColumnEnd = CssGridLine.Index(2), // end < start swap!
                    gridRowEnd = CssGridLine.Span(2),
                    aspectRatio = CssAspectRatio(1.5f, 1f)
                )
                customMeasure = { availW, _, _ ->
                    if (availW > 100) Size(140, 20) else Size(40, 20)
                }
            }
            val itemC = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    gridColumnStart = CssGridLine.Index(2),
                    gridColumnEnd = CssGridLine.Index(2), // end == start
                    gridRowEnd = CssGridLine.Index(2),
                    width = CssLength.px(45),
                    boxSizing = CssBoxSizing.CONTENT_BOX,
                    padding = CssEdgeLengths.px(4f)
                )
            }
            val itemD = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    gridColumnStart = CssGridLine.Named("unknown"),
                    gridColumnEnd = CssGridLine.Named("unknownEnd"),
                    overflowX = OverflowBehavior.HIDDEN
                )
            }
            val itemSpanFixed = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    gridColumnStart = CssGridLine.Index(1),
                    gridColumnEnd = CssGridLine.Span(3),
                    minWidth = CssLength.px(220),
                    height = CssLength.px(18)
                )
            }
            // Row flex nowrap child inside grid item for min-content aggregation
            val flexInsideGrid = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    display = CssDisplay.FLEX,
                    flexDirection = FlexDirection.ROW,
                    flexWrap = FlexWrap.NOWRAP,
                    columnGap = CssLength.px(6)
                )
                addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                    computedStyle = ComputedStyle(width = CssLength.px(24), height = CssLength.px(12))
                })
                addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                    computedStyle = ComputedStyle(width = CssLength.px(26), height = CssLength.px(12))
                })
            }
            val nowrapLeaf = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(whiteSpace = CssWhiteSpace.NOWRAP)
                customMeasure = { availW, _, _ -> Size(if (availW == 0) 42 else 30, 14) }
            }
            grid.addChild(itemA)
            grid.addChild(itemB)
            grid.addChild(itemC)
            grid.addChild(itemD)
            grid.addChild(itemSpanFixed)
            grid.addChild(flexInsideGrid)
            grid.addChild(nowrapLeaf)
            session.rootNode.addChild(grid)
        }

        // Grid 2: COLUMN auto-flow + auto-size grid (indefinite availW/availH) + fr floor freezing + occupancy expansion
        val colGrid = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                gridAutoFlow = CssGridAutoFlow.COLUMN,
                gridTemplateColumns = CssGridTrackList(
                    listOf(
                        CssGridTrackSize.Fixed(CssLength.fr(1)),
                        CssGridTrackSize.MinMax(CssLength.px(10), CssLength.px(30))
                    )
                ),
                gridTemplateRows = CssGridTrackList(
                    listOf(
                        CssGridTrackSize.Fixed(CssLength.percent(40)),
                        CssGridTrackSize.MinMax(CssLength.px(20), CssLength.px(50))
                    )
                )
            )
            for (k in 0 until 5) {
                addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                    computedStyle = ComputedStyle(
                        minWidth = CssLength.px(if (k == 0) 90 else 20),
                        height = CssLength.px(16)
                    )
                })
            }
            // Explicit item placed past initial column count to trigger occupancy resize
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    gridColumnStart = CssGridLine.Index(4),
                    gridColumnEnd = CssGridLine.Index(6),
                    gridRowStart = CssGridLine.Index(2)
                )
            })
        }
        session.rootNode.addChild(colGrid)

        session.layoutEngine.performLayout(session.rootNode, 400, 320)
        expect(colGrid.bounds.width > 0).toBe(true)
        expect(colGrid.bounds.height > 0).toBe(true)
    }

    test("AlienLayoutEngine display:none cleanup, sticky thresholds, flex-wrap multi-line, floats/clear, negative margins, split-pane, and gaps") {
        val session = AlienRenderSession(W8LayoutHostFactory(), 360, 280, offscreenOnly = true)
        session.styleSheets.clear()

        // Hidden / display:none node clearing previously non-zero bounds
        val hiddenWasVisible = AlienWidgetNode(tagName = "div", session = session).apply {
            bounds = Rect(10, 10, 50, 20)
            computedStyle = ComputedStyle(display = CssDisplay.NONE)
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                bounds = Rect(12, 12, 20, 10)
            })
        }
        session.rootNode.addChild(hiddenWasVisible)

        // Sticky positioning inside scrollable container with bottom, left, and right thresholds
        val scroller = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                width = CssLength.px(200),
                height = CssLength.px(100),
                overflowX = OverflowBehavior.SCROLL,
                overflowY = OverflowBehavior.SCROLL
            )
            scrollOffsetX = 12
            scrollOffsetY = 20
        }
        val stickyBottomRight = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                position = CssPosition.STICKY,
                bottom = CssLength.px(4),
                right = CssLength.px(6),
                width = CssLength.px(40),
                height = CssLength.px(20)
            )
        }
        val stickyLeft = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                position = CssPosition.STICKY,
                left = CssLength.px(8),
                width = CssLength.px(40),
                height = CssLength.px(20)
            )
        }
        scroller.addChild(stickyBottomRight)
        scroller.addChild(stickyLeft)
        session.rootNode.addChild(scroller)

        // Floats, clear, negative margins, marginLeftAuto, textAlign center/right, and CONTENT_BOX minHeight
        val blockParent = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(width = CssLength.px(240), textAlign = TextAlignment.CENTER)
        }
        val floatLeft = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(floatSide = CssFloat.LEFT, width = CssLength.px(50), height = CssLength.px(30))
        }
        val clearedBlock = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                clearSide = CssClear.LEFT,
                marginTop = CssLength.px(-4),
                marginBottom = CssLength.px(-6),
                marginLeft = CssLength.AUTO,
                width = CssLength.px(80),
                minHeight = CssLength.px(18),
                boxSizing = CssBoxSizing.CONTENT_BOX,
                padding = CssEdgeLengths.px(2f)
            )
        }
        val negBottomBlock = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                marginTop = CssLength.px(-8),
                marginBottom = CssLength.px(10),
                width = CssLength.px(60),
                height = CssLength.px(16)
            )
        }
        val alignedRightChild = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(width = CssLength.px(50), height = CssLength.px(12))
        }
        val rightBlockParent = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(width = CssLength.px(200), textAlign = TextAlignment.END)
            addChild(alignedRightChild)
        }
        blockParent.addChild(floatLeft)
        blockParent.addChild(clearedBlock)
        blockParent.addChild(negBottomBlock)
        session.rootNode.addChild(blockParent)
        session.rootNode.addChild(rightBlockParent)

        // FlexWrap WRAP multi-line measure & arrange + CENTER/END justify & alignSelf
        for (justify in listOf(JustifyContent.CENTER, JustifyContent.END)) {
            val flexWrapRow = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    display = CssDisplay.FLEX,
                    flexDirection = FlexDirection.ROW,
                    flexWrap = FlexWrap.WRAP,
                    width = CssLength.px(120),
                    rowGap = CssLength.px(4),
                    gap = CssLength.px(4),
                    justifyContent = justify,
                    alignItems = AlignItems.END
                )
                addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                    computedStyle = ComputedStyle(width = CssLength.px(70), height = CssLength.px(20), flexGrow = 1f, alignSelf = AlignSelf.CENTER)
                })
                addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                    computedStyle = ComputedStyle(width = CssLength.px(70), height = CssLength.px(24), alignSelf = AlignSelf.END)
                })
                addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                    computedStyle = ComputedStyle(width = CssLength.px(50), height = CssLength.px(18))
                })
            }
            session.rootNode.addChild(flexWrapRow)
        }

        // AspectRatio constrained by maxH when width is percentage
        val ratioBox = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                width = CssLength.percent(50),
                maxHeight = CssLength.px(30),
                aspectRatio = CssAspectRatio(2f, 1f)
            )
        }
        session.rootNode.addChild(ratioBox)

        // Bootstrap row with equal-width col & col-auto & gap-* classes
        for (gapCls in listOf("gap-0", "gap-1", "gap-2", "gap-3", "gap-4", "gap-5", "gap-x")) {
            val row = AlienWidgetNode(componentClassPrefix = "row", tagName = "div", session = session).apply {
                styleSnapshot = BootstrapStyleSnapshot(customClasses = setOf("row", gapCls))
                addChild(AlienWidgetNode(componentClassPrefix = "col", tagName = "div", session = session).apply {
                    styleSnapshot = BootstrapStyleSnapshot(customClasses = setOf("col"))
                })
                addChild(AlienWidgetNode(componentClassPrefix = "col", tagName = "div", session = session).apply {
                    styleSnapshot = BootstrapStyleSnapshot(customClasses = setOf("col-auto"))
                })
            }
            session.rootNode.addChild(row)
        }

        // SplitPaneContainerLayoutDelegate horizontal and vertical
        for (orient in listOf("HORIZONTAL", "VERTICAL")) {
            val split = AlienWidgetNode(
                tagName = "div",
                session = session,
                layoutKind = AlienLayoutKind.SPLIT_PANE,
                layoutDelegate = AlienContainerLayoutDelegate.defaultFor(AlienLayoutKind.SPLIT_PANE)
            ).apply {
                attributes["data-orientation"] = orient
                attributes["data-divider-ratio"] = "0.4"
                computedStyle = ComputedStyle(width = CssLength.px(160), height = CssLength.px(80))
                addChild(AlienWidgetNode(tagName = "div", session = session))
                addChild(AlienWidgetNode(tagName = "div", session = session))
            }
            session.rootNode.addChild(split)
        }

        session.layoutEngine.performLayout(session.rootNode, 360, 280)
        expect(hiddenWasVisible.bounds).toEqual(Rect(0, 0, 0, 0))
        expect(ratioBox.measuredSize.height).toEqual(30)
        expect(ratioBox.measuredSize.width).toEqual(60)
    }

    test("AlienFlexLayoutSolver shrink, row-reverse justify, auto cross-end margin, AlienInlineFormattingContext floats/capitalize, and AlienTableLayoutSolver") {
        val session = AlienRenderSession(W8LayoutHostFactory(), 320, 260, offscreenOnly = true)
        session.styleSheets.clear()

        // Flex row-reverse + justify END + shrinkOnly + marginBottomAuto + nested overflow hidden item
        val flexRev = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.ROW_REVERSE,
                flexWrap = FlexWrap.WRAP,
                justifyContent = JustifyContent.END,
                alignContent = CssAlignContent.FLEX_START,
                width = CssLength.px(140),
                height = CssLength.px(100)
            )
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    width = CssLength.px(120),
                    height = CssLength.px(20),
                    flexShrink = 1f,
                    marginBottom = CssLength.AUTO,
                    overflowX = OverflowBehavior.HIDDEN
                )
            })
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(width = CssLength.px(120), height = CssLength.px(20), whiteSpace = CssWhiteSpace.NOWRAP)
            })
        }
        session.rootNode.addChild(flexRev)

        // Inline formatting context: left float + inline capitalize text wrapping + trailing space trim + customMeasure inline child
        val ifcHost = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(width = CssLength.px(140))
        }
        ifcHost.addChild(AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(floatSide = CssFloat.LEFT, width = CssLength.px(30), height = CssLength.px(24))
        })
        ifcHost.addChild(AlienWidgetNode(tagName = "span", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.INLINE,
                textTransform = TextTransform.CAPITALIZE,
                letterSpacing = CssLength.px(1)
            )
            inlineFlowText = "hello world wrapping inline text"
        })
        ifcHost.addChild(AlienWidgetNode(tagName = "span", session = session).apply {
            computedStyle = ComputedStyle(display = CssDisplay.INLINE)
            addChild(AlienWidgetNode(tagName = "#text", session = session).apply {
                inlineFlowText = "nested inline child wrapping across lines"
            })
        })
        session.rootNode.addChild(ifcHost)

        // Empty table + table with colspan/rowspan shrinking below availW
        val emptyTable = AlienWidgetNode(tagName = "table", session = session).apply {
            computedStyle = ComputedStyle(display = CssDisplay.TABLE, padding = CssEdgeLengths.px(4f))
        }
        val fullTable = AlienWidgetNode(tagName = "table", session = session).apply {
            computedStyle = ComputedStyle(display = CssDisplay.TABLE, width = CssLength.px(100))
        }
        val tr1 = AlienWidgetNode(tagName = "tr", session = session)
        val tdSpan = AlienWidgetNode(tagName = "td", session = session).apply {
            attributes["colspan"] = "2"
            attributes["rowspan"] = "2"
            computedStyle = ComputedStyle(height = CssLength.px(70))
            customMeasure = { availW, _, _ -> Size(if (availW < 150) 80 else 160, 20) }
        }
        val td3 = AlienWidgetNode(tagName = "td", session = session).apply {
            computedStyle = ComputedStyle(width = CssLength.px(90), height = CssLength.px(18))
        }
        val tr2 = AlienWidgetNode(tagName = "tr", session = session)
        val td4 = AlienWidgetNode(tagName = "td", session = session).apply {
            computedStyle = ComputedStyle(width = CssLength.px(90), height = CssLength.px(18))
        }
        tr1.addChild(tdSpan)
        tr1.addChild(td3)
        tr2.addChild(td4)
        fullTable.addChild(tr1)
        fullTable.addChild(tr2)
        session.rootNode.addChild(emptyTable)
        session.rootNode.addChild(fullTable)

        session.layoutEngine.performLayout(session.rootNode, 320, 260)
        expect(emptyTable.bounds.width).toEqual(8)
        expect(fullTable.bounds.width <= 120).toBe(true)
        expect(ifcHost.bounds.height > 0).toBe(true)
    }
}
