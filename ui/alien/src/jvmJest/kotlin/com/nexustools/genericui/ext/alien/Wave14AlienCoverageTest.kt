package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.GenericUI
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
import com.nexustools.genericui.enums.css.CssTextDecoration
import com.nexustools.genericui.enums.css.CssVisibility
import com.nexustools.genericui.enums.css.CssWhiteSpace
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuContext2DBackend
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuImageBuffer
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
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
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssFontFamily
import com.nexustools.genericui.style.css.CssGridLine
import com.nexustools.genericui.style.css.CssGridRepeatCount
import com.nexustools.genericui.style.css.CssGridTrackList
import com.nexustools.genericui.style.css.CssGridTrackSize
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.mapper.BootstrapStyleSnapshot
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class W14AlienHostFactory(
    var throwOnCreateContainer: Boolean = false
) : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "w14-alien-host"
    private val delegate = AlienFactory(this)

    override fun createApplication(): ApplicationNativeImpl<*> = throw UnsupportedOperationException("w14-app")
    override fun createWindow(): WindowNativeImpl<*> = throw UnsupportedOperationException("w14-win")
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> {
        if (throwOnCreateContainer) throw IllegalStateException("w14-container-boom")
        return delegate.createContainer(classPrefix)
    }
    override fun createContainer(classPrefix: String, tagName: String): ContainerNativeImpl<*> {
        if (throwOnCreateContainer) throw IllegalStateException("w14-container-boom")
        return delegate.createContainer(classPrefix, tagName)
    }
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
    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = throw UnsupportedOperationException("w14-file")
    override fun createStandardDialogs(): StandardDialogsNativeImpl = throw UnsupportedOperationException("w14-std")
    override fun createLazyList() = delegate.createLazyList()
    override fun createLazyGrid() = delegate.createLazyGrid()
    override fun createTreeView() = delegate.createTreeView()
    override fun createPermissionManager(): PermissionManagerNativeImpl = throw UnsupportedOperationException("w14-perm")
    override fun createSystemTray(): SystemTrayNativeImpl = throw UnsupportedOperationException("w14-tray")
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = throw UnsupportedOperationException("w14-net")
}

@JestSuite
val wave14AlienCoverageSuite: JestSuiteNode = jestSuite("Wave14AlienCoverageTest") {

    test("covers AlienGridLayoutSolver MinMax track specs, FitContent/FlexFr bounds, auto-fit repeat fallbacks, and nowrap customMeasure") {
        val session = AlienRenderSession(W14AlienHostFactory(), 480, 360, offscreenOnly = true)
        session.styleSheets.clear()
        val engine = AlienLayoutEngine()

        // 1. Grid with definite width & all MinMax combinations (Percent, MIN_CONTENT, MAX_CONTENT, AUTO, FR) + multi-span + FitContent
        val allSpecsGrid = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                width = CssLength.px(360),
                gridTemplateColumns = CssGridTrackList(
                    listOf(
                        CssGridTrackSize.MinMax(CssLength.percent(10), CssLength.AUTO),
                        CssGridTrackSize.MinMax(CssLength.MIN_CONTENT, CssLength.fr(1)),
                        CssGridTrackSize.MinMax(CssLength.MAX_CONTENT, CssLength.fr(1)),
                        CssGridTrackSize.MinMax(CssLength.AUTO, CssLength.fr(1)),
                        CssGridTrackSize.MinMax(CssLength.fr(1), CssLength.AUTO),
                        CssGridTrackSize.FitContent(CssLength.px(80))
                    )
                )
            )
            repeat(6) { idx ->
                addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                    preferredSize = Size(24 + idx * 4, 16)
                })
            }
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                authorComputedStyle = ComputedStyle(
                    gridColumnStart = CssGridLine.Index(1),
                    gridColumnEnd = CssGridLine.Span(3),
                    width = CssLength.px(150),
                    height = CssLength.px(18)
                )
            })
        }

        // 2. Indefinite inline-grid with MinMax(MIN_CONTENT, MAX_CONTENT), MinMax(px, fr), FitContent(AUTO), and repeat(auto-fit, ...)
        val autoFitGrid = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                width = CssLength.px(260),
                gridTemplateColumns = CssGridTrackList(
                    listOf(
                        CssGridTrackSize.Repeat(
                            CssGridRepeatCount.AutoFit,
                            listOf(CssGridTrackSize.MinMax(CssLength.MIN_CONTENT, CssLength.fr(1)))
                        )
                    )
                )
            )
            addChild(AlienWidgetNode(tagName = "div", session = session).apply { preferredSize = Size(40, 14) })
            addChild(AlienWidgetNode(tagName = "div", session = session).apply { preferredSize = Size(40, 14) })
        }
        val autoFitFixedAutoGrid = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                width = CssLength.px(260),
                gridTemplateColumns = CssGridTrackList(
                    listOf(
                        CssGridTrackSize.Repeat(
                            CssGridRepeatCount.AutoFit,
                            listOf(CssGridTrackSize.Fixed(CssLength.AUTO))
                        )
                    )
                )
            )
            addChild(AlienWidgetNode(tagName = "div", session = session).apply { preferredSize = Size(50, 14) })
        }

        // 3. Indefinite inline-grid with MinMax(AUTO, FR(1)) & FitContent(MAX_CONTENT) & nowrap customMeasure
        val indefGrid = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                display = CssDisplay.INLINE_GRID,
                gridTemplateColumns = CssGridTrackList(
                    listOf(
                        CssGridTrackSize.MinMax(CssLength.AUTO, CssLength.fr(1)),
                        CssGridTrackSize.FitContent(CssLength.MAX_CONTENT),
                        CssGridTrackSize.Fixed(CssLength.fr(1))
                    )
                )
            )
            addChild(AlienWidgetNode(tagName = "span", session = session).apply {
                authorComputedStyle = ComputedStyle(whiteSpace = CssWhiteSpace.NOWRAP)
                customMeasure = { availW, _, _ -> Size(if (availW <= 0) 64 else 32, 16) }
            })
            addChild(AlienWidgetNode(tagName = "div", session = session).apply { preferredSize = Size(48, 16) })
            addChild(AlienWidgetNode(tagName = "div", session = session).apply { preferredSize = Size(30, 16) })
        }

        session.rootNode.addChild(allSpecsGrid)
        session.rootNode.addChild(autoFitGrid)
        session.rootNode.addChild(autoFitFixedAutoGrid)
        session.rootNode.addChild(indefGrid)

        engine.performLayout(session.rootNode, 480, 360)

        expect(allSpecsGrid.bounds.width).toBe(360)
        expect(autoFitGrid.bounds.height >= 14).toBe(true)
        expect(autoFitFixedAutoGrid.bounds.height >= 14).toBe(true)
        expect(indefGrid.measuredSize.width > 0).toBe(true)
    }

    test("covers AlienLayoutEngine unstyled gap-1..5, HStack start wrap, sticky/absolute/fixed detached roots, inline-flex child, FlexSolver grow freeze, and InlineFormattingContext") {
        val session = AlienRenderSession(W14AlienHostFactory(), 360, 420, offscreenOnly = true)
        session.styleSheets.clear()
        val engine = AlienLayoutEngine()

        // 1. gap-1..gap-5 & gap-other WITHOUT Bootstrap stylesheet so resolveGapPx reaches class fallback branch
        for (gapCls in listOf("gap-1", "gap-2", "gap-3", "gap-4", "gap-5", "gap-unknown")) {
            val row = AlienWidgetNode(tagName = "div", session = session).apply {
                styleSnapshot = BootstrapStyleSnapshot(display = DisplayMode.FLEX, customClasses = setOf("row", gapCls))
                authorComputedStyle = ComputedStyle(width = CssLength.px(200))
                addChild(AlienWidgetNode(tagName = "div", session = session).apply { preferredSize = Size(40, 12) })
                addChild(AlienWidgetNode(tagName = "div", session = session).apply { preferredSize = Size(40, 12) })
            }
            session.rootNode.addChild(row)
        }

        // 2. HStack FlexWrap.WRAP with default JustifyContent.START and AlignItems.START
        val startWrapHStack = AlienWidgetNode(tagName = "div", componentClassPrefix = "hstack", session = session).apply {
            styleSnapshot = BootstrapStyleSnapshot(flexDirection = FlexDirection.ROW)
            authorComputedStyle = ComputedStyle(
                width = CssLength.px(100),
                flexWrap = FlexWrap.WRAP,
                justifyContent = JustifyContent.START,
                alignItems = AlignItems.START
            )
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                authorComputedStyle = ComputedStyle(width = CssLength.px(60), height = CssLength.px(16))
            })
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                authorComputedStyle = ComputedStyle(width = CssLength.px(60), height = CssLength.px(16))
            })
        }
        session.rootNode.addChild(startWrapHStack)

        // 3. Block container with inline-flex child (hits shouldStretchHorizontally inline-flex/float false branch)
        val inlineFlexChild = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(display = CssDisplay.INLINE_FLEX)
            addChild(AlienWidgetNode(tagName = "div", session = session).apply { preferredSize = Size(35, 14) })
        }
        session.rootNode.addChild(inlineFlexChild)

        // 4. Flex grow freeze loop where growing=true and after clamping maxWidth, remainingFree <= 0
        val growFreezeBox = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.ROW,
                width = CssLength.px(200),
                height = CssLength.px(30)
            )
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                authorComputedStyle = ComputedStyle(
                    flexGrow = 1f,
                    width = CssLength.px(40),
                    maxWidth = CssLength.px(60)
                )
            })
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                authorComputedStyle = ComputedStyle(
                    flexGrow = 1f,
                    width = CssLength.px(40),
                    maxWidth = CssLength.px(60)
                )
            })
            // Overflow hidden non-root flex item hits padBorder auto-min-main branch
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                authorComputedStyle = ComputedStyle(
                    overflow = OverflowBehavior.HIDDEN,
                    padding = CssEdgeLengths.px(4),
                    height = CssLength.px(20)
                )
                addChild(AlienWidgetNode(tagName = "div", session = session).apply { preferredSize = Size(120, 10) })
            })
        }
        session.rootNode.addChild(growFreezeBox)

        // 5. Inline formatting context: multiple #text runs with trailing space wrapping onto line 2
        val multiRunInline = AlienWidgetNode(tagName = "p", session = session).apply {
            authorComputedStyle = ComputedStyle(
                width = CssLength.px(65),
                textTransform = TextTransform.UPPERCASE
            )
            addChild(AlienWidgetNode(tagName = "#text", session = session).apply {
                attributes["text"] = "hello "
                inlineFlowText = "hello "
                authorComputedStyle = ComputedStyle(display = CssDisplay.INLINE)
            })
            addChild(AlienWidgetNode(tagName = "#text", session = session).apply {
                attributes["text"] = "wonderful world"
                inlineFlowText = "wonderful world"
                authorComputedStyle = ComputedStyle(display = CssDisplay.INLINE)
            })
        }
        session.rootNode.addChild(multiRunInline)

        engine.performLayout(session.rootNode, 360, 420)
        expect(startWrapHStack.bounds.height >= 32).toBe(true)
        expect(inlineFlexChild.bounds.width < 360).toBe(true)
        expect(multiRunInline.bounds.height >= 16).toBe(true)

        // 6. Sticky root node (parent == null) & fixed child inside 0x0 root & detached inline node (session == null -> PlatformFontEngine.measureText)
        val stickyRoot = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                position = CssPosition.STICKY,
                top = CssLength.px(10),
                width = CssLength.px(80),
                height = CssLength.px(20)
            )
        }
        engine.performLayout(stickyRoot, 200, 200)
        expect(stickyRoot.bounds.y).toBe(0)
        expect(stickyRoot.bounds.width).toBe(200)
        expect(stickyRoot.measuredSize.width).toBe(80)

        val detachedRoot = AlienWidgetNode(tagName = "div", session = null).apply {
            authorComputedStyle = ComputedStyle(width = CssLength.px(90))
            addChild(AlienWidgetNode(tagName = "#text", session = null).apply {
                attributes["text"] = "detached inline text"
                inlineFlowText = "detached inline text"
                authorComputedStyle = ComputedStyle(
                    display = CssDisplay.INLINE,
                    fontFamily = CssFontFamily.named("sans-serif")
                )
            })
            addChild(AlienWidgetNode(tagName = "div", session = null).apply {
                authorComputedStyle = ComputedStyle(
                    position = CssPosition.FIXED,
                    right = CssLength.px(0),
                    bottom = CssLength.px(0),
                    width = CssLength.px(20),
                    height = CssLength.px(10)
                )
            })
        }
        engine.performLayout(detachedRoot, 160, 120)
        expect(detachedRoot.bounds.width).toBe(160)
    }

    test("covers AlienRepaintManager display:none skip, inherited opacity, offscreen skip:styleInvisible & oob trace, straight partial borders, AlienRenderSession & AlienImplProvider") {
        val host = W14AlienHostFactory()
        val session = AlienRenderSession(host, 200, 160, offscreenOnly = true)
        session.styleSheets.clear()
        val rm = session.repaintManager

        // Parent with opacity 0.5 (no blur -> inheritedOpacity passed to child with opacity 1.0)
        val semiParent = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(10),
                top = CssLength.px(10),
                width = CssLength.px(80),
                height = CssLength.px(60),
                opacity = 0.5f,
                backgroundColor = RgbaColor(40, 80, 120, 255)
            )
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                authorComputedStyle = ComputedStyle(
                    position = CssPosition.ABSOLUTE,
                    left = CssLength.px(5),
                    top = CssLength.px(5),
                    width = CssLength.px(40),
                    height = CssLength.px(30),
                    backgroundColor = RgbaColor.RED
                )
            })
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                authorComputedStyle = ComputedStyle(
                    position = CssPosition.ABSOLUTE,
                    left = CssLength.px(5),
                    top = CssLength.px(5),
                    width = CssLength.px(40),
                    height = CssLength.px(30),
                    display = CssDisplay.NONE
                )
            })
        }

        // Offscreen group whose own visibility is HIDDEN -> paintSingleLocalSubtree hits skip:styleInvisible
        val hiddenOffscreenGroup = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(100),
                top = CssLength.px(10),
                width = CssLength.px(60),
                height = CssLength.px(50),
                opacity = 0.6f,
                filter = CssFilter(blur = CssLength.px(1)),
                visibility = CssVisibility.HIDDEN,
                backgroundColor = RgbaColor.GREEN
            )
        }

        // Transformed offscreen group so trace at (5, 5) makes samplePixel out-of-bounds
        val transformedOffscreen = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(120),
                top = CssLength.px(80),
                width = CssLength.px(50),
                height = CssLength.px(40),
                opacity = 0.7f,
                filter = CssFilter(blur = CssLength.px(1)),
                transform = CssTransform.translate(CssLength.px(10), CssLength.px(0)),
                backgroundColor = RgbaColor.BLUE
            )
        }

        session.rootNode.addChild(semiParent)
        session.rootNode.addChild(hiddenOffscreenGroup)
        session.rootNode.addChild(transformedOffscreen)
        session.requestLayoutAndRepaint()
        rm.stepAnimationsAndRepaint(session)

        // Position display:none node bounds manually so trace considers it relevant at (25, 25)
        semiParent.children[1].bounds = Rect(15, 15, 40, 30)
        val traceParent = rm.tracePaintAt(session, 25, 25)
        expect(traceParent.contains("skip:displayNone")).toBe(true)

        val traceHiddenGroup = rm.tracePaintAt(session, 115, 25)
        expect(traceHiddenGroup.contains("skip:styleInvisible")).toBe(true)

        val traceOobGroup = rm.tracePaintAt(session, 5, 5)
        expect(traceOobGroup.contains("pt=(5,5)")).toBe(true)

        // Mixed rounded + straight partial borders (hits paintRoundedPartialBorders straight start/end branches)
        val ctx = DefaultCpuContext2DBackend(DefaultCpuImageBuffer(120, 80))
        val mixedRadii = CssCornerRadii(
            topLeft = CssLength.px(6),
            topRight = CssLength.ZERO,
            bottomRight = CssLength.ZERO,
            bottomLeft = CssLength.ZERO
        )
        AlienBootstrapPainter.paintBoxSurface(
            ctx,
            Rect(5, 5, 40, 30),
            AlienResolvedVisualStyle(
                backgroundColor = RgbaColor(20, 20, 20, 255),
                cornerRadii = mixedRadii,
                borderRightWidthPx = 2f,
                borderBottomWidthPx = 2f,
                borderRightColor = RgbaColor.RED,
                borderBottomColor = RgbaColor.RED
            )
        )
        AlienBootstrapPainter.paintBoxSurface(
            ctx,
            Rect(55, 5, 40, 30),
            AlienResolvedVisualStyle(
                backgroundColor = RgbaColor(20, 20, 20, 255),
                cornerRadii = mixedRadii,
                borderRightWidthPx = 2f,
                borderBottomWidthPx = 4f,
                borderRightColor = RgbaColor.GREEN,
                borderBottomColor = RgbaColor.BLUE
            )
        )
        AlienBootstrapPainter.paintText(
            ctx,
            "ok",
            Rect(5, 45, 50, 20),
            AlienResolvedVisualStyle(textColor = RgbaColor.WHITE, textDecoration = CssTextDecoration.NONE)
        )

        // AlienRenderSession offscreenOnly=false with no Canvas2D provider registered + AlienImplProvider error paths
        val prevFactory = GenericUI.activeFactory
        try {
            GenericUI.activeFactory = null
            val nonOffscreen = AlienRenderSession(host, 64, 48, offscreenOnly = false)
            expect(nonOffscreen.viewportWidth).toBe(64)

            val throwingHost = W14AlienHostFactory(throwOnCreateContainer = true)
            GenericUI.initialize(throwingHost, "W14ThrowApp")
            val container = AlienContainer()
            val provider = AlienImplProvider(container)
            provider.resizeAlienViewport(100, 80)
            provider.repaintAlien()
            expect(container.nativeImpl).toBeNull()
        } finally {
            GenericUI.activeFactory = prevFactory
        }
    }
}
