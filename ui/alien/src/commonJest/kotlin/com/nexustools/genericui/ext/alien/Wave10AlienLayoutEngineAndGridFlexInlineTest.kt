package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.AlignSelf
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.bootstrap.TextTransform
import com.nexustools.genericui.enums.css.CssBoxSizing
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssFloat
import com.nexustools.genericui.enums.css.CssGridAutoFlow
import com.nexustools.genericui.enums.css.CssJustifySelf
import com.nexustools.genericui.enums.css.CssPosition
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
import com.nexustools.genericui.style.css.CssGridRepeatCount
import com.nexustools.genericui.style.css.CssGridTrackList
import com.nexustools.genericui.style.css.CssGridTrackSize
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.mapper.BootstrapStyleSnapshot
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class W10LayoutHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "w10-alien-layout-host"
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
val wave10AlienLayoutEngineGridFlexInlineSuite: JestSuiteNode = jestSuite("Wave10AlienLayoutEngineGridFlexInline") {

    test("AlienLayoutEngine non-W3C horizontal wrap/stack, shrinkCrossAxis, Bootstrap col-sm/col-auto, sticky overflowX, and display:none tracker") {
        val session = AlienRenderSession(W10LayoutHostFactory(), 800, 480, offscreenOnly = true)
        session.styleSheets.clear()
        val tracker = AlienUpdateRegionTracker()

        // 1. display:none node with previously assigned bounds + non-null updateTracker
        val hiddenNode = AlienWidgetNode(tagName = "div", session = session).apply {
            bounds = Rect(5, 5, 60, 30)
            computedStyle = ComputedStyle(display = CssDisplay.NONE)
        }
        session.rootNode.addChild(hiddenNode)

        // 2. Sticky inside nested container where intermediate parent has overflowX != VISIBLE
        val outerScroller = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(width = CssLength.px(200), height = CssLength.px(120), overflowX = OverflowBehavior.SCROLL)
            val innerBox = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(width = CssLength.px(180), height = CssLength.px(80))
                addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                    computedStyle = ComputedStyle(position = CssPosition.STICKY, top = CssLength.px(5), width = CssLength.px(40), height = CssLength.px(20))
                })
            }
            addChild(innerBox)
        }
        session.rootNode.addChild(outerScroller)

        // 3. Non-W3C horizontal wrap (BUTTON_GROUP disablesW3cFlexAutoDispatch + FlexWrap.WRAP)
        for (justify in listOf(JustifyContent.CENTER, JustifyContent.END)) {
            val hWrap = AlienWidgetNode(
                tagName = "div",
                session = session,
                layoutKind = AlienLayoutKind.BUTTON_GROUP
            ).apply {
                computedStyle = ComputedStyle(
                    width = CssLength.px(130),
                    flexWrap = FlexWrap.WRAP,
                    justifyContent = justify,
                    alignItems = AlignItems.CENTER,
                    gap = CssLength.px(4)
                )
                addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                    computedStyle = ComputedStyle(width = CssLength.px(75), height = CssLength.px(20), flexGrow = 1f, alignSelf = AlignSelf.CENTER)
                })
                addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                    computedStyle = ComputedStyle(width = CssLength.px(75), height = CssLength.px(24), alignSelf = AlignSelf.END)
                })
                addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                    computedStyle = ComputedStyle(width = CssLength.px(50), height = CssLength.px(18))
                })
            }
            session.rootNode.addChild(hWrap)
        }

        // 4. Non-W3C horizontal single-line stack with shrinkCrossAxis + maxHeight + customMeasure + flexGrow + CENTER/END justify
        for (justify in listOf(JustifyContent.CENTER, JustifyContent.END)) {
            val hNoWrap = AlienWidgetNode(
                tagName = "div",
                session = session,
                layoutKind = AlienLayoutKind.BUTTON_GROUP
            ).apply {
                computedStyle = ComputedStyle(
                    width = CssLength.px(220),
                    height = CssLength.px(60),
                    justifyContent = justify
                )
                addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                    attributes["data-stack-shrink-cross"] = "true"
                    computedStyle = ComputedStyle(maxHeight = CssLength.px(40))
                    customMeasure = { _, availH, _ -> Size(30, availH.coerceAtMost(40)) }
                })
                addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                    computedStyle = ComputedStyle(width = CssLength.px(50), height = CssLength.px(20), flexGrow = 1f)
                })
            }
            session.rootNode.addChild(hNoWrap)
        }

        // 5. Vertical stack with shrinkCrossAxis + HORIZONTAL_RULE + inline-block wrapping
        val vStackShrink = AlienWidgetNode(
            tagName = "div",
            session = session,
            layoutKind = AlienLayoutKind.VERTICAL_STACK
        ).apply {
            computedStyle = ComputedStyle(width = CssLength.px(140))
            addChild(AlienWidgetNode(tagName = "hr", session = session, layoutKind = AlienLayoutKind.HORIZONTAL_RULE))
            addChild(AlienWidgetNode(tagName = "span", session = session).apply {
                computedStyle = ComputedStyle(display = CssDisplay.INLINE_BLOCK, width = CssLength.px(80), height = CssLength.px(14))
            })
            addChild(AlienWidgetNode(tagName = "span", session = session).apply {
                computedStyle = ComputedStyle(display = CssDisplay.INLINE_BLOCK, width = CssLength.px(80), height = CssLength.px(14))
            })
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                attributes["data-stack-shrink-cross"] = "true"
                customMeasure = { availW, _, _ -> Size(availW.coerceAtLeast(10), 18) }
            })
        }
        session.rootNode.addChild(vStackShrink)

        // 6. Bootstrap GRID_ROW with col-sm & col-auto & col-md-4 & gap-1..5
        val bsRow = AlienWidgetNode(
            componentClassPrefix = "row",
            tagName = "div",
            session = session,
            layoutKind = AlienLayoutKind.GRID_ROW
        ).apply {
            styleSnapshot = BootstrapStyleSnapshot(customClasses = setOf("row", "gap-2"))
            addChild(AlienWidgetNode(componentClassPrefix = "col", tagName = "div", session = session).apply {
                styleSnapshot = BootstrapStyleSnapshot(customClasses = setOf("col-sm"))
                customMeasure = { availW, _, _ -> Size(availW.coerceAtLeast(20), 22) }
            })
            addChild(AlienWidgetNode(componentClassPrefix = "col", tagName = "div", session = session).apply {
                styleSnapshot = BootstrapStyleSnapshot(customClasses = setOf("col-auto"))
                customMeasure = { availW, _, _ -> Size(availW.coerceAtLeast(20), 22) }
            })
            addChild(AlienWidgetNode(componentClassPrefix = "col", tagName = "div", session = session).apply {
                styleSnapshot = BootstrapStyleSnapshot(customClasses = setOf("col-md-4"))
                customMeasure = { availW, _, _ -> Size(availW.coerceAtLeast(20), 22) }
            })
        }
        session.rootNode.addChild(bsRow)

        // 7. Shrink-width leaf with maxWidth < intrinsic width and auto height (lines 328-336)
        val maxWWrapLeaf = AlienWidgetNode(tagName = "span", session = session).apply {
            computedStyle = ComputedStyle(display = CssDisplay.INLINE_BLOCK, maxWidth = CssLength.px(60))
            customMeasure = { availW, _, _ ->
                if (availW > 100) Size(160, 16) else Size(60, 48)
            }
        }
        session.rootNode.addChild(maxWWrapLeaf)

        session.layoutEngine.performLayout(session.rootNode, 800, 480, updateTracker = tracker)
        expect(session.layoutEngine.measureNode(hiddenNode, 100, 100)).toEqual(Size(0, 0))
        expect(hiddenNode.bounds).toEqual(Rect(0, 0, 0, 0))
        expect(maxWWrapLeaf.measuredSize.width).toEqual(60)
        expect(maxWWrapLeaf.measuredSize.height).toEqual(48)
        expect(bsRow.bounds.height > 0).toBe(true)
    }

    test("AlienGridLayoutSolver auto-fit repeat/percent minmax, min-content deep branches, multi-span non-fixed, and aspect-ratio") {
        val session = AlienRenderSession(W10LayoutHostFactory(), 420, 340, offscreenOnly = true)
        session.styleSheets.clear()

        // Grid 1: auto-fit with minmax(25%, 1fr) and auto-fit with auto; multi-span across Percent & FixedPx tracks
        val grid1 = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                width = CssLength.px(320),
                height = CssLength.px(220),
                gridTemplateColumns = CssGridTrackList(
                    listOf(
                        CssGridTrackSize.Repeat(
                            CssGridRepeatCount.AutoFit,
                            listOf(CssGridTrackSize.MinMax(CssLength.percent(25), CssLength.fr(1)))
                        ),
                        CssGridTrackSize.Repeat(
                            CssGridRepeatCount.AutoFit,
                            listOf(CssGridTrackSize.Fixed(CssLength.AUTO))
                        ),
                        CssGridTrackSize.Fixed(CssLength.percent(20)),
                        CssGridTrackSize.Fixed(CssLength.px(40))
                    )
                ),
                gridTemplateRows = CssGridTrackList(
                    listOf(
                        CssGridTrackSize.Fixed(CssLength.px(40)),
                        CssGridTrackSize.FitContent(CssLength.px(50))
                    )
                )
            )
            // Multi-span across Percent + FixedPx tracks
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    gridColumnStart = CssGridLine.Index(5),
                    gridColumnEnd = CssGridLine.Index(7),
                    minWidth = CssLength.px(160),
                    height = CssLength.px(20)
                )
            })
            // Replaced intrinsic item shrinking height/width via aspect-ratio when width or height shrinks
            addChild(AlienWidgetNode(tagName = "img", session = session).apply {
                intrinsicWidth = 200f
                intrinsicHeight = 100f
                computedStyle = ComputedStyle(
                    aspectRatio = CssAspectRatio(2f, 1f),
                    maxWidth = CssLength.px(60)
                )
            })
            // Shrink item whose remeasured width exceeds measureW
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(justifySelf = CssJustifySelf.START)
                customMeasure = { availW, _, _ -> Size(if (availW < 200) 90 else 40, 20) }
            })
        }
        session.rootNode.addChild(grid1)

        // Grid 2: computeGridItemMinContentWidth deep branches (nowrap customMeasure, overflowX hidden child, nowrap container, absolute-only child, nested grid with gridAutoColumns + span)
        val grid2 = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                gridTemplateColumns = CssGridTrackList(listOf(CssGridTrackSize.Fixed(CssLength.MIN_CONTENT)))
            )
            // Item with nowrap customMeasure
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(whiteSpace = CssWhiteSpace.NOWRAP)
                customMeasure = { availW, _, _ -> Size(if (availW == 0) 55 else 25, 16) }
            })
            // Item with nested overflowX hidden box, nowrap container with child, and absolute-only container
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                    computedStyle = ComputedStyle(overflowX = OverflowBehavior.HIDDEN, padding = CssEdgeLengths.px(3f))
                    addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                        computedStyle = ComputedStyle(width = CssLength.px(200), height = CssLength.px(10))
                    })
                })
                addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                    computedStyle = ComputedStyle(whiteSpace = CssWhiteSpace.NOWRAP)
                    addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                        customMeasure = { _, _, _ -> Size(48, 12) }
                    })
                })
                addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                    computedStyle = ComputedStyle(padding = CssEdgeLengths.px(4f))
                    addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                        computedStyle = ComputedStyle(position = CssPosition.ABSOLUTE, width = CssLength.px(99), height = CssLength.px(10))
                    })
                })
            })
            // Nested grid with gridAutoColumns, MinMax fixed max, and multi-column span
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    display = CssDisplay.GRID,
                    gridTemplateColumns = CssGridTrackList(listOf(CssGridTrackSize.MinMax(CssLength.px(10), CssLength.px(30)))),
                    gridAutoColumns = CssGridTrackList(listOf(CssGridTrackSize.Fixed(CssLength.AUTO)))
                )
                addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                    computedStyle = ComputedStyle(width = CssLength.px(50), height = CssLength.px(12))
                })
                addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                    computedStyle = ComputedStyle(
                        gridColumnStart = CssGridLine.Index(1),
                        gridColumnEnd = CssGridLine.Index(3),
                        width = CssLength.px(100),
                        height = CssLength.px(12)
                    )
                })
            })
        }
        session.rootNode.addChild(grid2)

        session.layoutEngine.performLayout(session.rootNode, 420, 340)
        expect(grid1.bounds.width > 0).toBe(true)
        expect(grid2.bounds.height > 0).toBe(true)
    }

    test("AlienInlineFormattingContext session==null fallback, capitalize, trailing space trim, and AlienFlexLayoutSolver clamp redistribution") {
        // Standalone layout without session -> hits PlatformFontEngine fallback in AlienInlineFormattingContext
        val engine = AlienLayoutEngine()
        val host = AlienWidgetNode(tagName = "div", session = null).apply {
            computedStyle = ComputedStyle(width = CssLength.px(120))
        }
        host.addChild(AlienWidgetNode(tagName = "span", session = null).apply {
            computedStyle = ComputedStyle(display = CssDisplay.INLINE, textTransform = TextTransform.CAPITALIZE)
            attributes["data-leading-space"] = "true"
            attributes["data-trailing-space"] = "true"
            inlineFlowText = "alpha beta gamma delta"
        })
        host.addChild(AlienWidgetNode(tagName = "span", session = null).apply {
            computedStyle = ComputedStyle(display = CssDisplay.INLINE)
            attributes["data-leading-space"] = "true"
            inlineFlowText = "epsilon zeta eta"
        })
        engine.performLayout(host, 120, 200)
        expect(host.bounds.height > 0).toBe(true)

        // AlienFlexLayoutSolver freeze & redistribution when item hits maxWidth / minWidth clamp
        val session = AlienRenderSession(W10LayoutHostFactory(), 300, 200, offscreenOnly = true)
        session.styleSheets.clear()
        val flexClamp = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.ROW,
                width = CssLength.px(240),
                height = CssLength.px(80)
            )
            // Item 1 grows, hits maxWidth=60 and freezes, redistributing surplus to item 2
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(width = CssLength.px(20), maxWidth = CssLength.px(60), height = CssLength.px(20), flexGrow = 1f)
            })
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(width = CssLength.px(20), height = CssLength.px(20), flexGrow = 1f)
            })
        }
        val flexShrinkClamp = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.ROW,
                width = CssLength.px(100),
                height = CssLength.px(80)
            )
            // Item 1 shrinks, hits minWidth=70 and freezes, forcing item 2 to absorb remaining shrink
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(width = CssLength.px(90), minWidth = CssLength.px(70), height = CssLength.px(20), flexShrink = 1f)
            })
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(width = CssLength.px(90), minWidth = CssLength.px(10), height = CssLength.px(20), flexShrink = 1f)
            })
        }
        session.rootNode.addChild(flexClamp)
        session.rootNode.addChild(flexShrinkClamp)
        session.layoutEngine.performLayout(session.rootNode, 300, 200)
        expect(flexClamp.children[0].bounds.width).toEqual(60)
        expect(flexClamp.children[1].bounds.width).toEqual(180)
        expect(flexShrinkClamp.children[0].bounds.width).toEqual(70)
        expect(flexShrinkClamp.children[1].bounds.width).toEqual(30)
    }
}
