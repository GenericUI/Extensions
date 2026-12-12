package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.css.CalcFunctionKind
import com.nexustools.genericui.enums.css.CalcOperator
import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.enums.css.CssWordBreak
import com.nexustools.genericui.enums.system.BackendTarget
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
import com.nexustools.genericui.style.css.CalcExpression
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssBackgroundPosition
import com.nexustools.genericui.style.css.CssBackgroundSize
import com.nexustools.genericui.style.css.CssContentValue
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssCustomPropertyValue
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssShadow
import com.nexustools.genericui.style.css.CssShadowList
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.css.CssTransformOp
import com.nexustools.genericui.style.gradient.Gradient.Gradient
import com.nexustools.genericui.style.gradient.Gradient.GradientStop
import com.nexustools.genericui.style.gradient.Gradient.LinearGradient
import com.nexustools.genericui.style.gradient.Gradient.RadialGradient
import com.nexustools.genericui.style.gradient.Gradient.RadialGradientShape
import com.nexustools.genericui.style.mapper.BootstrapStyleSnapshot
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class W11PaintHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "w11-alien-paint-host"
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

private class W11CustomSampleGradient(
    stops: List<GradientStop>
) : Gradient(stops, repeating = false) {
    override fun sampleAt(u: Float, v: Float): RgbaColor = interpolateAt((u + v) * 0.5f)
    override fun toCssString(): String = "conic-gradient(red, blue)"
}

@JestSuite
val wave11AlienPainterStyleAndRepaintSuite: JestSuiteNode = jestSuite("Wave11AlienPainterStyleAndRepaint") {

    test("AlienBootstrapPainter rounded partial borders, radial/repeating/custom gradients, inset+comma box shadows, mask, outline, breakWords, and textShadow") {
        val session = AlienRenderSession(W11PaintHostFactory(), 280, 240, offscreenOnly = true)
        session.styleSheets.clear()
        val ctx = session.canvas2D.getContext()

        // 1. Rounded partial borders (uniform < 4 sides & non-uniform < 4 sides)
        val roundedPartialUniform = AlienResolvedVisualStyle(
            borderRadiusPx = 10f,
            borderTopWidthPx = 3f,
            borderRightWidthPx = 3f,
            borderTopColor = RgbaColor(220, 40, 40, 255),
            borderRightColor = RgbaColor(220, 40, 40, 255),
            borderTopStyle = "dashed",
            borderRightStyle = "dashed"
        )
        val roundedPartialNonUniform = AlienResolvedVisualStyle(
            borderRadiusPx = 10f,
            borderBottomWidthPx = 4f,
            borderLeftWidthPx = 2f,
            borderBottomColor = RgbaColor(40, 180, 60, 255),
            borderLeftColor = RgbaColor(40, 60, 200, 255),
            borderBottomStyle = "dotted",
            borderLeftStyle = "solid"
        )
        AlienBootstrapPainter.paintBoxSurface(ctx, Rect(10, 10, 50, 40), roundedPartialUniform)
        AlienBootstrapPainter.paintBoxSurface(ctx, Rect(70, 10, 50, 40), roundedPartialNonUniform)

        // 2. Gradients: RadialGradient CIRCLE, RadialGradient ELLIPSE, repeating LinearGradient, and custom Gradient fallback
        val radialCircle = RadialGradient(
            centerX = 0.5f, centerY = 0.5f, radiusX = 0.4f, radiusY = 0.6f,
            shape = RadialGradientShape.CIRCLE,
            stops = listOf(GradientStop(RgbaColor.RED, 0f), GradientStop(RgbaColor.BLUE, 1f))
        )
        val radialEllipse = RadialGradient(
            centerX = 0.5f, centerY = 0.5f, radiusX = 0.5f, radiusY = 0.25f,
            shape = RadialGradientShape.ELLIPSE,
            stops = listOf(GradientStop(RgbaColor.GREEN, 0f), GradientStop(RgbaColor.WHITE, 1f))
        )
        val repeatingLinear = LinearGradient(
            angleDegrees = 90f,
            stops = listOf(GradientStop(RgbaColor.RED, 0.1f), GradientStop(RgbaColor.BLUE, 0.3f)),
            repeating = true
        )
        val customGrad = W11CustomSampleGradient(listOf(GradientStop(RgbaColor.RED, 0f), GradientStop(RgbaColor.BLUE, 1f)))
        for ((idx, g) in listOf(radialCircle, radialEllipse, repeatingLinear, customGrad).withIndex()) {
            AlienBootstrapPainter.paintBoxSurface(
                ctx,
                Rect(10 + idx * 55, 60, 48, 30),
                AlienResolvedVisualStyle(backgroundGradient = g, borderRadiusPx = 6f)
            )
        }

        // 3. Box shadows (typed inset + outset, plus nested rgba comma string), outline, and alpha mask buffer
        val maskBuf = ImageBuffer(40, 30, PixelFormat.RGBA_8888).apply {
            for (py in 0 until 30) for (px in 0 until 40) {
                setPixel(px, py, RgbaColor(255, 255, 255, if (px < 20) 255 else 120))
            }
        }
        val typedShadows = CssShadowList(
            listOf(
                CssShadow.px(2f, 2f, 4f, 1f, RgbaColor(0, 0, 0, 140), inset = false),
                CssShadow.px(0f, 1f, 3f, 0f, RgbaColor(255, 255, 255, 180), inset = true)
            )
        )
        AlienBootstrapPainter.paintBoxSurface(
            ctx,
            Rect(10, 105, 40, 30),
            AlienResolvedVisualStyle(
                backgroundColor = RgbaColor(60, 120, 220, 255),
                boxShadowList = typedShadows,
                maskImageBuffer = maskBuf,
                outlineWidthPx = 2f,
                outlineStyle = "dashed",
                outlineColor = RgbaColor(255, 160, 0, 255),
                outlineOffsetPx = 2f
            )
        )
        AlienBootstrapPainter.paintBoxSurface(
            ctx,
            Rect(65, 105, 44, 30),
            AlienResolvedVisualStyle(
                backgroundColor = RgbaColor(220, 220, 220, 255),
                boxShadowCss = "0 2px 4px rgba(0, 0, 0, 0.35), inset 0 1px 2px rgba(255, 255, 255, 0.4)"
            )
        )

        // 4. breakWords wrapping + textShadow string parsing + invalid/none textShadow
        val breakStyle = AlienResolvedVisualStyle(
            textColor = RgbaColor.BLACK,
            wordBreak = CssWordBreak.BREAK_ALL,
            textShadowCss = "2px 2px 3px rgba(10,20,30,0.8)"
        )
        AlienBootstrapPainter.paintText(ctx, "Supercalifragilisticexpialidocious", Rect(10, 150, 60, 60), breakStyle, maxLines = 3)
        AlienBootstrapPainter.paintText(
            ctx,
            "ok",
            Rect(80, 150, 60, 24),
            AlienResolvedVisualStyle(textColor = RgbaColor.BLACK, textShadowCss = "none")
        )
        expect(session.offscreenBuffer.width).toBe(280)
    }

    test("AlienRepaintManager offscreen group, backdropFilter, mixBlendMode, transforms, scale(0) skip, rounded overflow clip, and transparentUnstyledRoot") {
        val session = AlienRenderSession(W11PaintHostFactory(), 220, 180, offscreenOnly = true)
        session.styleSheets.clear()

        // Background color on root so backdropFilter has pixels to read
        session.rootNode.computedStyle = ComputedStyle(backgroundColor = RgbaColor(30, 90, 150, 255))

        // 1. Offscreen group with opacity < 1, filter, backdropFilter, mixBlendMode, and rotated child
        val groupNode = AlienWidgetNode(tagName = "div", session = session).apply {
            attributes["data-mix-blend-mode"] = "multiply"
            attributes["data-isolation"] = "isolate"
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(10),
                top = CssLength.px(10),
                width = CssLength.px(120),
                height = CssLength.px(90),
                opacity = 0.7f,
                overflow = OverflowBehavior.HIDDEN,
                borderRadius = CssCornerRadii.all(CssLength.px(8)),
                filter = CssFilter(blur = CssLength.px(2)),
                backdropFilter = CssFilter(brightness = 1.2f),
                backgroundColor = RgbaColor(200, 80, 80, 200)
            )
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    position = CssPosition.ABSOLUTE,
                    left = CssLength.px(15),
                    top = CssLength.px(15),
                    width = CssLength.px(40),
                    height = CssLength.px(30),
                    transform = CssTransform(listOf(CssTransformOp.Rotate(CssLength(15f, CssUnit.DEG)), CssTransformOp.Scale(1.1f))),
                    backgroundColor = RgbaColor(240, 240, 60, 255)
                )
            })
        }

        // 2. Node skipped due to scale(0, 1) and node skipped due to opacity=0
        val zeroScaleNode = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(10),
                top = CssLength.px(10),
                width = CssLength.px(40),
                height = CssLength.px(40),
                transform = CssTransform(listOf(CssTransformOp.Scale(0f, 1f)))
            )
        }
        val zeroOpacityNode = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(10),
                top = CssLength.px(10),
                width = CssLength.px(40),
                height = CssLength.px(40),
                opacity = 0f
            )
        }

        // 3. Overflow-X only clip + transform non-identity child
        val overflowXClip = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(140),
                top = CssLength.px(20),
                width = CssLength.px(60),
                height = CssLength.px(60),
                overflowX = OverflowBehavior.CLIP,
                backgroundColor = RgbaColor(100, 200, 120, 255)
            )
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    width = CssLength.px(30),
                    height = CssLength.px(30),
                    backgroundColor = RgbaColor.WHITE
                )
            })
        }

        session.rootNode.addChild(groupNode)
        session.rootNode.addChild(zeroScaleNode)
        session.rootNode.addChild(zeroOpacityNode)
        session.rootNode.addChild(overflowXClip)

        val buf = session.renderFrameToBuffer(16f)
        expect(buf.width).toBe(220)
        val trace = session.repaintManager.tracePaintAt(session, 25, 25)
        expect(trace.contains("skip:scale=")).toBe(true)
        expect(trace.contains("skip:opacity=")).toBe(true)
        expect(trace.contains("OFFSCREEN_BLIT")).toBe(true)

        // Transparent unstyled root path via tracePaintAt when styleSheets is empty
        val transSession = AlienRenderSession(W11PaintHostFactory(), 80, 60, offscreenOnly = true)
        transSession.styleSheets.clear()
        val transTraceStr = transSession.repaintManager.tracePaintAt(transSession, 10, 10)
        expect(transTraceStr.contains("ROOT_BG bg=transparent")).toBe(true)
    }

    test("AlienCssStyleResolver mix-blend-mode variants, responsive d-*, overflow-x/y classes, calc formatting, and var() color fallbacks") {
        val session = AlienRenderSession(W11PaintHostFactory(), 1024, 768, offscreenOnly = true)
        session.styleSheets.clear()

        val blendModes = listOf(
            "multiply", "screen", "overlay", "darken", "lighten",
            "color-dodge", "color-burn", "hard-light", "soft-light",
            "difference", "exclusion", "hue", "saturation", "color", "luminosity", "unknown"
        )
        val resolvedModes = blendModes.map { mode ->
            val n = AlienWidgetNode(tagName = "div", session = session).apply {
                attributes["data-mix-blend-mode"] = mode
            }
            n.resolveVisualStyle().mixBlendMode
        }
        expect(resolvedModes.size).toBe(16)

        val calcLen = CssLength.calc(
            CalcExpression.Func(
                CalcFunctionKind.CLAMP,
                listOf(
                    CalcExpression.Literal(CssLength.px(10)),
                    CalcExpression.BinaryOp(
                        CalcOperator.ADD,
                        CalcExpression.Literal(CssLength.percent(50)),
                        CalcExpression.Literal(CssLength.px(4))
                    ),
                    CalcExpression.Literal(CssLength.px(200))
                )
            )
        )
        val styledNode = AlienWidgetNode(tagName = "div", session = session).apply {
            attributes["data-tag"] = "lbl"
            attributes["--my-color"] = "#123456"
            inlineComponentStyle = ComponentStyle().apply {
                setCustomProperty("--sh", CssCustomPropertyValue.Shadow(CssShadowList(listOf(CssShadow.px(1f, 2f, 3f, 0f, RgbaColor.BLACK)))))
            }
            styleSnapshot = BootstrapStyleSnapshot(
                customClasses = setOf("d-none", "d-md-inline-flex", "overflow-x-scroll", "overflow-y-visible")
            )
            computedStyle = ComputedStyle(
                width = calcLen,
                minWidth = CssLength.MIN_CONTENT,
                maxWidth = CssLength.MAX_CONTENT,
                minHeight = CssLength.FIT_CONTENT,
                backgroundPosition = CssBackgroundPosition(offsetX = CssLength.px(10), offsetY = CssLength.px(20)),
                backgroundSize = CssBackgroundSize(width = CssLength.px(50), height = CssLength.percent(100)),
                content = CssContentValue.Attr("data-tag")
            )
        }
        session.rootNode.addChild(styledNode)
        val style = styledNode.resolveVisualStyle()
        expect(style.display).toEqual("inline-flex")
        expect(style.overflowX).toEqual(OverflowBehavior.SCROLL)
        expect(style.overflowY).toEqual(OverflowBehavior.AUTO)
        expect(style.widthCss!!.startsWith("calc(")).toBe(true)
        expect(style.minWidthCss).toEqual("min-content")
        expect(style.maxWidthCss).toEqual("max-content")
        expect(style.minHeightCss).toEqual("fit-content")
        expect(style.backgroundPosition).toEqual("10px 20px")
        expect(style.backgroundSize).toEqual("50px 100%")
        expect(style.content).toEqual("lbl")
    }
}
