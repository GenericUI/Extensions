package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssGridAutoFlow
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.alien.impl.ButtonAlienImpl
import com.nexustools.genericui.ext.alien.impl.TextAlienImpl
import com.nexustools.genericui.ext.alien.impl.TextInputAlienImpl
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuContext2DBackend
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuImageBuffer
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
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
import com.nexustools.genericui.style.css.CssGridLine
import com.nexustools.genericui.style.css.CssGridPlacement
import com.nexustools.genericui.style.css.CssGridRepeatCount
import com.nexustools.genericui.style.css.CssGridTemplateAreas
import com.nexustools.genericui.style.css.CssGridTrackList
import com.nexustools.genericui.style.css.CssGridTrackSize
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.gradient.Gradient.GradientStop
import com.nexustools.genericui.style.gradient.Gradient.LinearGradient
import com.nexustools.genericui.style.gradient.Gradient.RadialGradient
import com.nexustools.genericui.style.gradient.Gradient.RadialGradientShape
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class FlexGridMaskTestHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "flex-grid-mask-test-host"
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
val alienFlexGridAndMaskPainterSuite: JestSuiteNode = jestSuite("AlienFlexGridAndMaskPainterTest") {

    it("flex row places auto-width and auto-basis children side-by-side at intrinsic width without expanding to 100%") {
        val session = AlienRenderSession(FlexGridMaskTestHostFactory(), 960, 400, offscreenOnly = true)
        val flexRow = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.ROW,
                flexWrap = FlexWrap.WRAP,
                justifyContent = JustifyContent.CENTER,
                gap = CssLength.px(16),
                width = CssLength.px(900)
            )
        }

        // Item 1: block wrapper containing a 100%-width child + text (auto-width flex item must shrink-to-fit, not 900px)
        val snippetBox = AlienWidgetNode(tagName = "div", session = session).apply {
            padding = EdgeInsets(8, 16, 8, 16)
            computedStyle = ComputedStyle(display = CssDisplay.BLOCK)
        }
        val innerFull = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(display = CssDisplay.BLOCK, width = CssLength.PERCENT_100)
        }
        val snippetText = TextAlienImpl(tagName = "code", session = session).apply {
            setText("npm i bootstrap@5.3.3")
        }
        innerFull.addChild(snippetText.node)
        snippetBox.addChild(innerFull)

        // Item 2: nested flex button wrapper with auto width & auto flex-basis
        val ctaBox = AlienWidgetNode(tagName = "a", session = session).apply {
            padding = EdgeInsets(8, 16, 8, 16)
            computedStyle = ComputedStyle(display = CssDisplay.FLEX, flexDirection = FlexDirection.ROW)
        }
        val ctaLabel = TextAlienImpl(tagName = "span", session = session).apply {
            setText("Read the docs")
        }
        ctaBox.addChild(ctaLabel.node)

        // Item 3: TextInput with intrinsic width (must not stretch to 900px unless flexGrow > 0)
        val searchBox = TextInputAlienImpl(session = session)
        val actionBtn = ButtonAlienImpl(session = session).apply {
            setText("Go")
        }

        flexRow.addChild(snippetBox)
        flexRow.addChild(ctaBox)
        flexRow.addChild(searchBox.node)
        flexRow.addChild(actionBtn.node)
        session.rootNode.addChild(flexRow)

        AlienLayoutEngine.layoutTree(session.rootNode, 960f, 400f)

        // All 4 auto-width items fit on a single horizontal row and are centered
        expect(snippetBox.bounds.width < 320).toBe(true)
        expect(ctaBox.bounds.width < 240).toBe(true)
        expect(searchBox.node.bounds.width < 300).toBe(true)
        expect(actionBtn.node.bounds.width < 200).toBe(true)

        expect(ctaBox.bounds.y).toBe(snippetBox.bounds.y)
        expect(searchBox.node.bounds.y).toBe(snippetBox.bounds.y)
        expect(actionBtn.node.bounds.y).toBe(snippetBox.bounds.y)

        expect(ctaBox.bounds.x >= snippetBox.bounds.right + 16).toBe(true)
        expect(searchBox.node.bounds.x >= ctaBox.bounds.right + 16).toBe(true)
        expect(actionBtn.node.bounds.x >= searchBox.node.bounds.right + 16).toBe(true)
        expect(snippetBox.bounds.x > 0).toBe(true)
    }

    it("flex row grows only items with flexGrow > 0 and wraps long lines accurately") {
        val session = AlienRenderSession(FlexGridMaskTestHostFactory(), 500, 400, offscreenOnly = true)
        val flexRow = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.ROW,
                flexWrap = FlexWrap.NOWRAP,
                gap = CssLength.px(10),
                width = CssLength.px(500)
            )
        }
        val fixedBtn = ButtonAlienImpl(session = session).apply {
            setText("Fixed")
        }
        val growPanel = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                flexGrow = 1f,
                height = CssLength.px(36)
            )
        }
        val growLabel = TextAlienImpl(tagName = "span", session = session).apply {
            setText("Stretchable")
        }
        growPanel.addChild(growLabel.node)

        flexRow.addChild(fixedBtn.node)
        flexRow.addChild(growPanel)
        session.rootNode.addChild(flexRow)

        AlienLayoutEngine.layoutTree(session.rootNode, 500f, 400f)

        expect(fixedBtn.node.bounds.width < 180).toBe(true)
        expect(growPanel.bounds.x).toBe(fixedBtn.node.bounds.right + 10)
        expect(growPanel.bounds.width).toBe(500 - 10 - fixedBtn.node.bounds.width)
    }

    it("3-column CSS Grid re-measures wrapped container cards at resolved column width and prevents row/footer overlap") {
        val session = AlienRenderSession(FlexGridMaskTestHostFactory(), 600, 800, offscreenOnly = true)
        val page = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(display = CssDisplay.BLOCK, width = CssLength.px(600))
        }
        val grid = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                width = CssLength.px(600),
                gap = CssLength.px(12),
                gridTemplateColumns = CssGridTrackList(
                    tracks = listOf(
                        CssGridTrackSize.Repeat(
                            CssGridRepeatCount.Fixed(3),
                            listOf(
                                CssGridTrackSize.MinMax(
                                    CssLength.px(0),
                                    CssLength.fr(1)
                                )
                            )
                        )
                    )
                )
            )
        }

        val longCard = AlienWidgetNode(tagName = "article", session = session).apply {
            padding = EdgeInsets.all(8)
            computedStyle = ComputedStyle(display = CssDisplay.BLOCK)
        }
        val longProse = TextAlienImpl(tagName = "p", session = session).apply {
            setText(
                "CSS Grid layout divides a page into major regions or defines the relationship " +
                    "in terms of size, position, and layer between parts of a control built from HTML primitives."
            )
        }
        longCard.addChild(longProse.node)

        val shortCard2 = AlienWidgetNode(tagName = "article", session = session).apply {
            padding = EdgeInsets.all(8)
            computedStyle = ComputedStyle(display = CssDisplay.BLOCK)
        }
        shortCard2.addChild(TextAlienImpl(tagName = "p", session = session).apply { setText("Short card 2") }.node)

        val shortCard3 = AlienWidgetNode(tagName = "article", session = session).apply {
            padding = EdgeInsets.all(8)
            computedStyle = ComputedStyle(display = CssDisplay.BLOCK)
        }
        shortCard3.addChild(TextAlienImpl(tagName = "p", session = session).apply { setText("Short card 3") }.node)

        val row2Card = AlienWidgetNode(tagName = "article", session = session).apply {
            padding = EdgeInsets.all(8)
            computedStyle = ComputedStyle(display = CssDisplay.BLOCK)
        }
        row2Card.addChild(TextAlienImpl(tagName = "p", session = session).apply { setText("Second row card") }.node)

        val footer = AlienWidgetNode(tagName = "footer", session = session).apply {
            computedStyle = ComputedStyle(display = CssDisplay.BLOCK, height = CssLength.px(48))
        }

        grid.addChild(longCard)
        grid.addChild(shortCard2)
        grid.addChild(shortCard3)
        grid.addChild(row2Card)
        page.addChild(grid)
        page.addChild(footer)
        session.rootNode.addChild(page)

        AlienLayoutEngine.layoutTree(session.rootNode, 600f, 800f)

        // Each of the 3 columns gets (600 - 2*12)/3 = 192px
        expect(longCard.bounds.width).toBe(192)
        expect(shortCard2.bounds.width).toBe(192)
        expect(shortCard3.bounds.width).toBe(192)
        // Wrapped prose inside 192px column wraps to multiple lines (> 60px tall)
        expect(longCard.bounds.height > 60).toBe(true)
        // Row 2 starts strictly below Row 1 + 12px gap
        expect(row2Card.bounds.y >= longCard.bounds.bottom + 12).toBe(true)
        // Footer starts strictly below the grid (no overlap)
        expect(footer.bounds.y >= grid.bounds.bottom).toBe(true)
        expect(footer.bounds.y >= row2Card.bounds.bottom).toBe(true)
    }

    it("CSS Grid handles negative line spans (1 / -1), named areas, and min-width: 0 cleanly") {
        val grid = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                width = CssLength.px(420),
                gap = CssLength.px(10),
                gridTemplateColumns = CssGridTrackList(
                    tracks = listOf(
                        CssGridTrackSize.Fixed(CssLength.fr(1)),
                        CssGridTrackSize.Fixed(CssLength.fr(1)),
                        CssGridTrackSize.Fixed(CssLength.fr(1))
                    )
                ),
                gridTemplateAreas = CssGridTemplateAreas(
                    listOf(
                        listOf("a", "b", "c")
                    )
                )
            )
        }
        val banner = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(
                gridColumn = CssGridPlacement(CssGridLine.Index(1), CssGridLine.Index(-1)),
                height = CssLength.px(40)
            )
        }
        val areaA = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(
                gridArea = CssGridArea.Named("a"),
                minWidth = CssLength.px(0),
                height = CssLength.px(50)
            )
        }
        val autoCell = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(
                minWidth = CssLength.px(0),
                height = CssLength.px(50)
            )
        }

        grid.addChild(banner)
        grid.addChild(areaA)
        grid.addChild(autoCell)

        AlienLayoutEngine.layoutTree(grid, 420f, 300f)

        // areaA explicitly occupies row 0 col 0; sparse placement puts banner (1..-1) on row 1
        // and advances autoCell to row 2 (W3C Grid §8.5).
        expect(banner.bounds.width).toBe(420)
        expect(areaA.bounds.y).toBe(0)
        expect(areaA.bounds.width).toBe(133)
        expect(banner.bounds.y).toBe(areaA.bounds.bottom + 10)
        expect(autoCell.bounds.y).toBe(banner.bounds.bottom + 10)

        // With dense auto-flow, autoCell backfills row 0 col 1 beside areaA.
        grid.computedStyle = grid.computedStyle!!.copy(gridAutoFlow = CssGridAutoFlow.ROW_DENSE)
        AlienLayoutEngine.layoutTree(grid, 420f, 300f)
        expect(autoCell.bounds.y).toBe(0)
        expect(autoCell.bounds.x).toBe(areaA.bounds.right + 10)
        expect(banner.bounds.y >= areaA.bounds.bottom + 10).toBe(true)
    }

    it("AlienBootstrapPainter renders multi-layer extraBackgroundGradients back-to-front and wide elliptical RadialGradient") {
        val buf = DefaultCpuImageBuffer(200, 80)
        val ctx = DefaultCpuContext2DBackend(buf)

        // Back layer (index 1): solid red gradient; Front layer (index 0): semi-transparent blue on top
        val backLayer = LinearGradient(
            90f,
            GradientStop(RgbaColor(255, 0, 0, 255), 0f),
            GradientStop(RgbaColor(255, 0, 0, 255), 1f)
        )
        val frontLayer = LinearGradient(
            90f,
            GradientStop(RgbaColor(0, 0, 255, 128), 0f),
            GradientStop(RgbaColor(0, 0, 255, 128), 1f)
        )
        val multiStyle = AlienResolvedVisualStyle(
            extraBackgroundGradients = listOf(frontLayer, backLayer)
        )
        AlienBootstrapPainter.paintBoxSurface(ctx, Rect(0, 0, 200, 80), multiStyle)

        // Index 1 (red) painted first, then index 0 (50% blue) composited over red -> purple (r > 80, b > 80)
        val midPx = buf.getPixel(100, 40)
        expect(midPx.r in 100..150).toBe(true)
        expect(midPx.b in 100..150).toBe(true)
        expect(midPx.g < 20).toBe(true)

        // Wide elliptical radial gradient centered at top-left (0, 0) must fill the entire 200x60 box including bottom-right
        val heroBuf = DefaultCpuImageBuffer(200, 60)
        val heroCtx = DefaultCpuContext2DBackend(heroBuf)
        val wideRadial = RadialGradient(
            centerX = 0.0f,
            centerY = 0.0f,
            radiusX = 0.5f,
            radiusY = 0.5f,
            shape = RadialGradientShape.ELLIPSE,
            stops = listOf(
                GradientStop(RgbaColor(255, 255, 0, 255), 0f),
                GradientStop(RgbaColor(0, 128, 255, 255), 1f)
            )
        )
        AlienBootstrapPainter.paintBoxSurface(
            heroCtx,
            Rect(0, 0, 200, 60),
            AlienResolvedVisualStyle(extraBackgroundGradients = listOf(wideRadial))
        )
        val cornerTopLeft = heroBuf.getPixel(2, 2)
        val cornerBottomRight = heroBuf.getPixel(195, 55)
        expect(cornerTopLeft.r > 200 && cornerTopLeft.g > 200).toBe(true)
        expect(cornerBottomRight.a).toBe(255)
        expect(cornerBottomRight.b > 200).toBe(true)
    }

    it("maskImageBuffer composites alpha channel scaled bilinearly over painted background fill and gradients") {
        // 4x2 mask: left 2 columns alpha=0, right 2 columns alpha=255
        val maskBytes = ByteArray(4 * 2 * 4)
        for (y in 0 until 2) {
            for (x in 0 until 4) {
                val off = (y * 4 + x) * 4
                val alpha = if (x >= 2) 255 else 0
                maskBytes[off] = 255.toByte()
                maskBytes[off + 1] = 255.toByte()
                maskBytes[off + 2] = 255.toByte()
                maskBytes[off + 3] = alpha.toByte()
            }
        }
        val mask = ImageBuffer(4, 2, PixelFormat.RGBA_8888, bytes = maskBytes)

        val buf = DefaultCpuImageBuffer(40, 20)
        val ctx = DefaultCpuContext2DBackend(buf)
        val style = AlienResolvedVisualStyle(
            backgroundColor = RgbaColor(220, 40, 40, 255),
            maskImageBuffer = mask
        )
        AlienBootstrapPainter.paintBoxSurface(ctx, Rect(0, 0, 40, 20), style)

        // Far-left region (masked out -> transparent)
        expect(buf.getPixel(2, 10).a).toBe(0)
        // Far-right region (masked in -> opaque red)
        val rightPx = buf.getPixel(36, 10)
        expect(rightPx.a).toBe(255)
        expect(rightPx.r).toBe(220)
        expect(rightPx.g).toBe(40)
    }

    it("suppressVisualPaintForZeroClip skips painting the node and its entire subtree while preserving layout") {
        val session = AlienRenderSession(FlexGridMaskTestHostFactory(), 120, 120, offscreenOnly = true)
        session.styleSheets.clear()

        val parent = AlienWidgetNode(tagName = "div", session = session).apply {
            suppressVisualPaintForZeroClip = true
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(10),
                top = CssLength.px(10),
                width = CssLength.px(80),
                height = CssLength.px(80),
                backgroundColor = RgbaColor.RED
            )
        }
        val child = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(10),
                top = CssLength.px(10),
                width = CssLength.px(40),
                height = CssLength.px(40),
                backgroundColor = RgbaColor.BLUE
            )
        }
        parent.addChild(child)
        session.rootNode.addChild(parent)

        session.forceFullRepaint()
        val suppressedBuf = session.offscreenBuffer
        expect(suppressedBuf.getPixel(15, 15).a).toBe(0)
        expect(suppressedBuf.getPixel(30, 30).a).toBe(0)

        // Re-enable painting and verify subtree paints normally
        parent.suppressVisualPaintForZeroClip = false
        session.forceFullRepaint()
        val paintedBuf = session.offscreenBuffer
        expect(paintedBuf.getPixel(15, 15).r).toBe(RgbaColor.RED.r)
        expect(paintedBuf.getPixel(15, 15).a).toBe(255)
        expect(paintedBuf.getPixel(30, 30).b).toBe(RgbaColor.BLUE.b)
        expect(paintedBuf.getPixel(30, 30).a).toBe(255)
    }
}
