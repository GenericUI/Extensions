package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.AlignSelf
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.css.CssBoxSizing
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssFloat
import com.nexustools.genericui.enums.css.CssGridAutoFlow
import com.nexustools.genericui.enums.css.CssJustifySelf
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.css.CssVerticalAlign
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

private class W11LayoutHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "w11-alien-layout-host"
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
val wave11AlienLayoutAndGridFlexSuite: JestSuiteNode = jestSuite("Wave11AlienLayoutAndGridFlex") {

    test("AlienLayoutEngine replaced aspectRatio, maxH/minW clamping, relative right/bottom, gap tokens, col spans, and stretch checks") {
        val session = AlienRenderSession(W11LayoutHostFactory(), 960, 600, offscreenOnly = true)
        session.styleSheets.clear()

        // 1. Replaced element with intrinsic size + aspectRatio constrained by maxHeight & height->width ratio
        val imgWidthFromHeight = AlienWidgetNode(tagName = "img", session = session).apply {
            intrinsicWidth = 200f
            intrinsicHeight = 100f
            computedStyle = ComputedStyle(height = CssLength.px(50))
        }
        val imgConstrainedByMaxH = AlienWidgetNode(tagName = "img", session = session).apply {
            intrinsicWidth = 200f
            intrinsicHeight = 100f
            computedStyle = ComputedStyle(
                width = CssLength.percent(50),
                maxHeight = CssLength.px(30),
                aspectRatio = CssAspectRatio(2f, 1f)
            )
        }
        val videoPreferred = AlienWidgetNode(tagName = "video", session = session).apply {
            preferredSize = Size(120, 60)
        }
        expect(AlienLayoutEngine.isReplacedElement(imgWidthFromHeight)).toBe(true)
        expect(AlienLayoutEngine.hasIntrinsicReplacedSize(imgWidthFromHeight)).toBe(true)
        expect(AlienLayoutEngine.hasIntrinsicReplacedSize(videoPreferred)).toBe(true)

        // 2. Relative positioning with right/bottom offsets & absolute with left+right stretch
        val relRightBottom = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                position = CssPosition.RELATIVE,
                right = CssLength.px(12),
                bottom = CssLength.px(8),
                width = CssLength.px(40),
                height = CssLength.px(20)
            )
        }
        val relNoOffset = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(position = CssPosition.RELATIVE, width = CssLength.px(40), height = CssLength.px(20))
        }

        // 3. Gap classes gap-0..gap-5 + fallback gap-custom
        val gapContainers = listOf("gap-0", "gap-1", "gap-2", "gap-3", "gap-4", "gap-5", "gap-9").map { cls ->
            AlienWidgetNode(tagName = "div", session = session, layoutKind = AlienLayoutKind.VERTICAL_STACK).apply {
                styleSnapshot = BootstrapStyleSnapshot(customClasses = setOf(cls))
                addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                    computedStyle = ComputedStyle(width = CssLength.px(30), height = CssLength.px(10))
                })
                addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                    computedStyle = ComputedStyle(width = CssLength.px(30), height = CssLength.px(10))
                })
            }
        }

        // 4. Shrink-to-fit / stretch variations: btn, badge, spinner-border, form-check, img-fluid, d-table, inline-grid, float
        val stretchVariants = AlienWidgetNode(tagName = "div", session = session, layoutKind = AlienLayoutKind.VERTICAL_STACK).apply {
            computedStyle = ComputedStyle(width = CssLength.px(240))
            addChild(AlienWidgetNode(componentClassPrefix = "btn", tagName = "button", session = session).apply {
                customMeasure = { _, _, _ -> Size(50, 24) }
            })
            addChild(AlienWidgetNode(componentClassPrefix = "badge", tagName = "span", session = session).apply {
                styleSnapshot = BootstrapStyleSnapshot(customClasses = setOf("w-100"))
                customMeasure = { _, _, _ -> Size(30, 16) }
            })
            addChild(AlienWidgetNode(componentClassPrefix = "spinner-border", tagName = "div", session = session).apply {
                customMeasure = { _, _, _ -> Size(20, 20) }
            })
            addChild(AlienWidgetNode(componentClassPrefix = "form-check", tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(display = CssDisplay.BLOCK)
                customMeasure = { _, _, _ -> Size(60, 20) }
            })
            addChild(AlienWidgetNode(componentClassPrefix = "img-fluid", tagName = "img", session = session).apply {
                intrinsicWidth = 40f
                intrinsicHeight = 20f
            })
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                styleSnapshot = BootstrapStyleSnapshot(customClasses = setOf("d-table"))
                customMeasure = { _, _, _ -> Size(70, 20) }
            })
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(display = CssDisplay.INLINE_GRID, floatSide = CssFloat.LEFT)
                customMeasure = { _, _, _ -> Size(45, 20) }
            })
        }

        // 5. ROW_REVERSE inlineComponentStyle horizontal container
        val rowReverseInline = AlienWidgetNode(tagName = "div", session = session).apply {
            inlineComponentStyle = ComponentStyle().apply {
                flexDirection = FlexDirection.ROW_REVERSE
            }
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(width = CssLength.px(30), height = CssLength.px(16))
            })
        }

        // 6. Bootstrap col spans across breakpoints & resolveCssDimensionPx auto/none
        val colRow = AlienWidgetNode(componentClassPrefix = "row", tagName = "div", session = session, layoutKind = AlienLayoutKind.GRID_ROW).apply {
            styleSnapshot = BootstrapStyleSnapshot(customClasses = setOf("row"))
            for (cls in listOf("col", "col-6", "col-sm-4", "col-md-auto", "col-lg-3")) {
                addChild(AlienWidgetNode(componentClassPrefix = "col", tagName = "div", session = session).apply {
                    styleSnapshot = BootstrapStyleSnapshot(customClasses = setOf(cls))
                    customMeasure = { availW, _, _ -> Size(availW.coerceAtLeast(10), 18) }
                })
            }
        }

        session.rootNode.addChild(imgWidthFromHeight)
        session.rootNode.addChild(imgConstrainedByMaxH)
        session.rootNode.addChild(videoPreferred)
        session.rootNode.addChild(relRightBottom)
        session.rootNode.addChild(relNoOffset)
        gapContainers.forEach { session.rootNode.addChild(it) }
        session.rootNode.addChild(stretchVariants)
        session.rootNode.addChild(rowReverseInline)
        session.rootNode.addChild(colRow)

        val tracker = AlienUpdateRegionTracker()
        AlienLayoutEngine.layoutTree(session.rootNode, 960f, 600f, updateTracker = tracker)

        expect(imgWidthFromHeight.bounds.width).toBe(100)
        expect(imgConstrainedByMaxH.measuredSize.width).toBe(60)
        expect(imgConstrainedByMaxH.measuredSize.height).toBe(30)
        expect(imgConstrainedByMaxH.bounds.height).toBe(30)
        expect(imgConstrainedByMaxH.bounds.width).toBe(480)
        expect(relRightBottom.bounds.x).toBe(-12)
        expect(gapContainers[0].bounds.height).toBe(20)
        expect(gapContainers[5].bounds.height).toBe(68)
        expect(session.layoutEngine.resolveCssDimensionPx("auto", 100, 16f)).toBeNull()
        expect(session.layoutEngine.resolveSignedCssDimensionPx("none", 100, 16f)).toBeNull()
        expect(session.layoutEngine.resolveBootstrapColSpan(colRow.children[0], 960)).toBeNull()
        expect(session.layoutEngine.resolveBootstrapColSpan(colRow.children[4], 960)).toBeNull()
        expect(session.layoutEngine.resolveBootstrapColSpan(colRow.children[4], 1024)).toBe(3)
    }

    test("AlienGridLayoutSolver named template areas, negative/reversed lines, column dense flow, content-box items, and collapsed repeat") {
        val session = AlienRenderSession(W11LayoutHostFactory(), 480, 360, offscreenOnly = true)
        session.styleSheets.clear()

        val areaGrid = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                width = CssLength.px(300),
                height = CssLength.px(180),
                gridTemplateAreas = CssGridTemplateAreas.parse("\"hdr hdr\" \"nav main\" \"ftr .\""),
                gridTemplateColumns = CssGridTrackList(
                    listOf(
                        CssGridTrackSize.Fixed(CssLength.px(80)),
                        CssGridTrackSize.Fixed(CssLength.fr(1)),
                        CssGridTrackSize.Repeat(CssGridRepeatCount.AutoFit, listOf(CssGridTrackSize.Fixed(CssLength.px(40))))
                    )
                ),
                gridTemplateRows = CssGridTrackList(
                    listOf(
                        CssGridTrackSize.Fixed(CssLength.MAX_CONTENT),
                        CssGridTrackSize.Fixed(CssLength.AUTO),
                        CssGridTrackSize.Fixed(CssLength.px(30))
                    )
                )
            )
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(gridArea = CssGridArea.Named("hdr"), height = CssLength.px(25))
            })
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    gridArea = CssGridArea.Named("main"),
                    boxSizing = CssBoxSizing.CONTENT_BOX,
                    padding = CssEdgeLengths.px(4f),
                    minWidth = CssLength.px(40),
                    maxWidth = CssLength.px(150)
                )
            })
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                // Reversed line indices (end0 < start0) + negative line index
                computedStyle = ComputedStyle(
                    gridColumnStart = CssGridLine.Index(3),
                    gridColumnEnd = CssGridLine.Index(1),
                    gridRowStart = CssGridLine.Index(-2),
                    gridRowEnd = CssGridLine.Span(1),
                    height = CssLength.px(20)
                )
            })
        }

        val colDenseGrid = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                width = CssLength.px(240),
                gridAutoFlow = CssGridAutoFlow.COLUMN_DENSE,
                gridTemplateColumns = CssGridTrackList(listOf(CssGridTrackSize.Fixed(CssLength.px(80)), CssGridTrackSize.Fixed(CssLength.px(80)))),
                gridTemplateRows = CssGridTrackList(listOf(CssGridTrackSize.Fixed(CssLength.px(30)), CssGridTrackSize.Fixed(CssLength.px(30))))
            )
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(gridRowStart = CssGridLine.Index(2), gridColumnStart = CssGridLine.Index(1))
            })
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(gridRowStart = CssGridLine.Span(1))
            })
            addChild(AlienWidgetNode(tagName = "div", session = session))
        }

        session.rootNode.addChild(areaGrid)
        session.rootNode.addChild(colDenseGrid)
        session.layoutEngine.performLayout(session.rootNode, 480, 360)

        expect(areaGrid.children[0].bounds.width > 80).toBe(true)
        expect(colDenseGrid.children[2].bounds.height).toBe(30)
    }

    test("AlienInlineFormattingContext BfcFloatTracker, vertical-align modes, br line breaks, and empty group") {
        val tracker = AlienInlineFormattingContext.BfcFloatTracker()
        tracker.addFloat(Rect(0, 0, 50, 40), "left")
        tracker.addFloat(Rect(150, 10, 50, 60), "right")
        expect(tracker.clearY("left", 10)).toBe(40)
        expect(tracker.clearY("right", 10)).toBe(70)
        expect(tracker.clearY("both", 10)).toBe(70)
        expect(tracker.availableBand(15, 20, 0, 200)).toEqual(50 to 150)
        expect(tracker.maxBottom()).toBe(70)

        val engine = AlienLayoutEngine()
        val host = AlienWidgetNode(tagName = "div", session = null).apply {
            computedStyle = ComputedStyle(width = CssLength.px(180))
        }
        expect(AlienInlineFormattingContext.measureInlineGroup(engine, host.resolveVisualStyle(), emptyList(), 180, 0)).toEqual(
            AlienInlineFormattingContext.InlineMeasureResult(0, 0)
        )
        expect(
            AlienInlineFormattingContext.arrangeInlineGroup(
                engine, host.resolveVisualStyle(), emptyList(), 0, 0, 180, 100, 0, tracker, null
            )
        ).toBe(0)

        val aligns = listOf(
            CssVerticalAlign.MIDDLE,
            CssVerticalAlign.SUB,
            CssVerticalAlign.SUPER,
            CssVerticalAlign.TEXT_TOP,
            CssVerticalAlign.TEXT_BOTTOM,
            CssVerticalAlign.TOP,
            CssVerticalAlign.BOTTOM
        )
        for (va in aligns) {
            host.addChild(AlienWidgetNode(tagName = "span", session = null).apply {
                computedStyle = ComputedStyle(display = CssDisplay.INLINE_BLOCK, width = CssLength.px(24), height = CssLength.px(14), verticalAlign = va)
            })
        }
        host.addChild(AlienWidgetNode(tagName = "br", session = null))
        host.addChild(AlienWidgetNode(tagName = "span", session = null).apply {
            computedStyle = ComputedStyle(display = CssDisplay.INLINE)
            inlineFlowText = "after break text"
        })

        engine.performLayout(host, 180, 240)
        expect(host.bounds.height > 20).toBe(true)
    }
}
