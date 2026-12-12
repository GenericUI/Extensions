package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.css.CalcFunctionKind
import com.nexustools.genericui.enums.css.CalcOperator
import com.nexustools.genericui.enums.css.CssBackgroundRepeat
import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuContext2DBackend
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuImageBuffer
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferCompositeOperation
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.enums.bootstrap.BootstrapHeight
import com.nexustools.genericui.enums.bootstrap.BootstrapWidth
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CalcExpression
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssBackgroundImage
import com.nexustools.genericui.style.css.CssBackgroundPosition
import com.nexustools.genericui.style.css.CssBackgroundSize
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssCustomPropertyValue
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssShadowList
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.css.CssTransformOp
import com.nexustools.genericui.style.gradient.Gradient.Gradient
import com.nexustools.genericui.style.gradient.Gradient.GradientStop
import com.nexustools.genericui.style.gradient.Gradient.LinearGradient
import com.nexustools.genericui.style.gradient.Gradient.RadialGradient
import com.nexustools.genericui.style.gradient.Gradient.RadialGradientShape
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class W4AlienPainterHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "w4-alien-painter-host"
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
val alienWave4PainterCssAndRepaintSuite: JestSuiteNode = jestSuite("AlienWave4PainterCssAndRepaintTest") {

    test("AlienBootstrapPainter non-uniform borders, background images, gradients, soft box shadow, and alpha masking") {
        val memBgUri = "memory://w4_alien_bg_tile"
        val tile = ImageBuffer(8, 8, PixelFormat.RGBA_8888).apply {
            for (y in 0 until 8) {
                for (x in 0 until 8) {
                    setPixel(x, y, RgbaColor(20, 140, 240, 255))
                }
            }
        }
        ImageLoader.registerMemoryBuffer(memBgUri, tile)
        try {
            val buf = DefaultCpuImageBuffer(160, 160)
            val ctx = DefaultCpuContext2DBackend(buf)

            // 1. Sharp non-uniform borders (dashed/dotted/solid) + outline + soft box shadow
            val sharpBorderStyle = AlienResolvedVisualStyle(
                backgroundColor = RgbaColor(245, 245, 245, 255),
                borderTopWidthPx = 3f,
                borderRightWidthPx = 4f,
                borderBottomWidthPx = 2f,
                borderLeftWidthPx = 5f,
                borderTopColor = RgbaColor.RED,
                borderRightColor = RgbaColor.GREEN,
                borderBottomColor = RgbaColor.BLUE,
                borderLeftColor = RgbaColor(200, 100, 0, 255),
                borderTopStyle = "dashed",
                borderRightStyle = "dotted",
                borderBottomStyle = "solid",
                borderLeftStyle = "dashed",
                outlineWidthPx = 2f,
                outlineOffsetPx = 2f,
                outlineStyle = "dashed",
                outlineColor = RgbaColor(80, 80, 200, 255),
                boxShadowCss = "0 4px 16px rgba(0, 0, 0, 0.35)"
            )
            AlienBootstrapPainter.paintBoxSurface(ctx, Rect(20, 20, 100, 80), sharpBorderStyle)
            expect(buf.getPixel(22, 21).r > 150).toBe(true)

            // 2. Background images with cover/contain/100%/repeat-x/repeat-y/repeat/no-repeat + alpha mask (both same size and scaled)
            val sameSizeMask = ImageBuffer(80, 60, PixelFormat.RGBA_8888).apply {
                for (y in 0 until 60) {
                    for (x in 0 until 80) {
                        setPixel(x, y, RgbaColor(255, 255, 255, if (x < 40) 255 else 0))
                    }
                }
            }
            for ((repeatMode, sizeMode, posMode) in listOf(
                Triple("no-repeat", "cover", "left top"),
                Triple("repeat-x", "contain", "right bottom"),
                Triple("repeat-y", "100% 100%", "center"),
                Triple("repeat", "16px 16px", "0% 100%")
            )) {
                val bgImgStyle = AlienResolvedVisualStyle(
                    backgroundColor = RgbaColor(30, 30, 30, 255),
                    backgroundImageUrl = memBgUri,
                    backgroundRepeat = repeatMode,
                    backgroundSize = sizeMode,
                    backgroundPosition = posMode,
                    borderRadiusPx = 6f,
                    maskImageBuffer = sameSizeMask
                )
                AlienBootstrapPainter.paintBoxSurface(ctx, Rect(10, 10, 80, 60), bgImgStyle)
            }

            // 3. Elliptical RadialGradient + repeating LinearGradient + custom conic-like Gradient
            val customConic = object : Gradient(
                stops = listOf(
                    GradientStop(RgbaColor.RED, 0f),
                    GradientStop(RgbaColor.BLUE, 1f)
                )
            ) {
                override fun sampleAt(u: Float, v: Float): RgbaColor = interpolateAt((u + v) * 0.5f)
                override fun toCssString(): String = "conic-gradient(red, blue)"
            }
            val ellipticalRadial = RadialGradient(
                centerX = 0.5f,
                centerY = 0.5f,
                radiusX = 0.6f,
                radiusY = 0.3f,
                shape = RadialGradientShape.ELLIPSE,
                stops = listOf(GradientStop(RgbaColor.RED, 0f), GradientStop(RgbaColor.GREEN, 1f)),
                repeating = true
            )
            val repLinear = LinearGradient(
                angleDegrees = 45f,
                stops = listOf(GradientStop(RgbaColor.BLUE, 0f), GradientStop(RgbaColor.WHITE, 1f)),
                repeating = true
            )
            for (g in listOf(ellipticalRadial, repLinear, customConic)) {
                AlienBootstrapPainter.paintBoxSurface(
                    ctx,
                    Rect(15, 15, 70, 50),
                    AlienResolvedVisualStyle(backgroundGradient = g, borderRadiusPx = 8f)
                )
            }
        } finally {
            ImageLoader.evictFromCache(memBgUri)
        }
    }

    test("AlienCssStyleResolver blend modes, calc AST, custom gaps, BootstrapWidth/Height, and AlienPrecompiledBootstrapStyleSheet") {
        val session = AlienRenderSession(W4AlienPainterHostFactory(), 800, 600, offscreenOnly = true)

        val darkRoot = AlienWidgetNode(tagName = "div", session = session).apply {
            attributes["data-bs-theme"] = "dark"
            attributes["id"] = "app-shell"
            styleSnapshot = styleSnapshot.copy(customClasses = setOf("container"))
        }
        val nested = AlienWidgetNode(tagName = "section", session = session).apply {
            attributes["id"] = "nested-panel"
            styleSnapshot = styleSnapshot.copy(
                customClasses = setOf("card", "gap-4"),
                width = BootstrapWidth.W_50,
                height = BootstrapHeight.H_75
            )
            inlineComponentStyle = ComponentStyle().apply {
                setCustomProperty("--w4-col", CssCustomPropertyValue.Color(RgbaColor(12, 34, 56, 255)))
            }
            val calcWidth = CssLength.calc(
                CalcExpression.Func(
                    CalcFunctionKind.CLAMP,
                    listOf(
                        CalcExpression.Literal(CssLength.px(40)),
                        CalcExpression.BinaryOp(
                            CalcOperator.ADD,
                            CalcExpression.Literal(CssLength.percent(50f)),
                            CalcExpression.Literal(CssLength.px(10))
                        ),
                        CalcExpression.Func(
                            CalcFunctionKind.MIN,
                            listOf(CalcExpression.Literal(CssLength.px(300)), CalcExpression.Literal(CssLength.px(400)))
                        )
                    )
                )
            )
            computedStyle = ComputedStyle(
                width = calcWidth,
                marginTop = CssLength.AUTO,
                backgroundImage = CssBackgroundImage.parse("url('memory://none')"),
                backgroundRepeat = CssBackgroundRepeat.REPEAT_X,
                backgroundPosition = CssBackgroundPosition.parse("left top"),
                backgroundSize = CssBackgroundSize.parse("cover")
            )
        }
        darkRoot.addChild(nested)
        session.rootNode.addChild(darkRoot)

        val resolvedNested = AlienCssStyleResolver.resolve(nested)
        expect(resolvedNested.darkTheme).toBe(true)
        expect(resolvedNested.gapPx).toBe(24f)
        expect(resolvedNested.widthCss?.contains("calc(") == true).toBe(true)
        expect(resolvedNested.backgroundRepeat).toBe("repeat-x")
        expect(resolvedNested.backgroundSize).toBe("cover")

        // Exercise all 16 mix-blend-mode values
        val blendPairs = listOf(
            "multiply" to ImageBufferCompositeOperation.MULTIPLY,
            "screen" to ImageBufferCompositeOperation.SCREEN,
            "overlay" to ImageBufferCompositeOperation.OVERLAY,
            "darken" to ImageBufferCompositeOperation.DARKEN,
            "lighten" to ImageBufferCompositeOperation.LIGHTEN,
            "color-dodge" to ImageBufferCompositeOperation.COLOR_DODGE,
            "color-burn" to ImageBufferCompositeOperation.COLOR_BURN,
            "hard-light" to ImageBufferCompositeOperation.HARD_LIGHT,
            "soft-light" to ImageBufferCompositeOperation.SOFT_LIGHT,
            "difference" to ImageBufferCompositeOperation.DIFFERENCE,
            "exclusion" to ImageBufferCompositeOperation.EXCLUSION,
            "hue" to ImageBufferCompositeOperation.HUE,
            "saturation" to ImageBufferCompositeOperation.SATURATION,
            "color" to ImageBufferCompositeOperation.COLOR,
            "luminosity" to ImageBufferCompositeOperation.LUMINOSITY,
            "normal" to ImageBufferCompositeOperation.SOURCE_OVER
        )
        for ((cssBlend, expectedOp) in blendPairs) {
            nested.attributes["data-mix-blend-mode"] = cssBlend
            expect(AlienCssStyleResolver.resolve(nested).mixBlendMode).toBe(expectedOp)
        }

        // AlienPrecompiledBootstrapStyleSheet.resolveForNode + matchesResourceId + BOOTSTRAP_STYLE_SHEET_ID
        val alertNode = AlienWidgetNode(componentClassPrefix = "alert", tagName = "div", session = session)
        darkRoot.addChild(alertNode)
        val alertStyle = AlienPrecompiledBootstrapStyleSheet.resolveForNode(alertNode, darkTheme = true)
        expect(alertStyle.backgroundColor != null || alertStyle.padding != null).toBe(true)
        expect(
            AlienPrecompiledBootstrapStyleSheet.matchesResourceId(
                AlienPrecompiledBootstrapStyleSheet,
                AlienPrecompiledBootstrapStyleSheet.BOOTSTRAP_STYLE_SHEET_ID
            )
        ).toBe(true)
        expect(
            AlienPrecompiledBootstrapStyleSheet.matchesResourceId(
                AlienPrecompiledBootstrapStyleSheet,
                ResourceID(0x7f091234, ResourceType.STYLE, "other", "styles/bootstrap.css")
            )
        ).toBe(true)
    }

    test("AlienRepaintManager transforms, pseudo-elements, invisible/out-of-clip skips, backdropFilter, and tracePaintAt") {
        val session = AlienRenderSession(W4AlienPainterHostFactory(), 240, 240, offscreenOnly = true)
        session.styleSheets.clear()

        val backdropBg = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(0),
                top = CssLength.px(0),
                width = CssLength.px(240),
                height = CssLength.px(240),
                backgroundColor = RgbaColor(200, 40, 40, 255)
            )
        }
        val transformedCard = AlienWidgetNode(tagName = "div", session = session).apply {
            styleSnapshot = styleSnapshot.copy(customClasses = setOf("xform-card"))
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(40),
                top = CssLength.px(40),
                width = CssLength.px(100),
                height = CssLength.px(100),
                backgroundColor = RgbaColor(40, 120, 220, 200),
                transform = CssTransform(
                    listOf(
                        CssTransformOp.Translate(CssLength.px(5), CssLength.px(5)),
                        CssTransformOp.Rotate(CssLength.deg(15f)),
                        CssTransformOp.Scale(1.1f, 1.1f)
                    )
                ),
                backdropFilter = CssFilter(blur = CssLength.px(4)),
                beforeStyle = ComputedStyle(
                    backgroundColor = RgbaColor(255, 255, 0, 255),
                    width = CssLength.px(20),
                    height = CssLength.px(20)
                ),
                afterStyle = ComputedStyle(
                    backgroundColor = RgbaColor(0, 255, 255, 255),
                    width = CssLength.px(20),
                    height = CssLength.px(20)
                )
            )
        }
        val offscreenChild = AlienWidgetNode(tagName = "div", session = session).apply {
            styleSnapshot = styleSnapshot.copy(customClasses = setOf("offscreen-skip"))
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(500),
                top = CssLength.px(500),
                width = CssLength.px(40),
                height = CssLength.px(40),
                backgroundColor = RgbaColor.GREEN
            )
        }
        val zeroClipNode = AlienWidgetNode(tagName = "div", session = session).apply {
            styleSnapshot = styleSnapshot.copy(customClasses = setOf("zero-clip"))
            suppressVisualPaintForZeroClip = true
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(50),
                top = CssLength.px(50),
                width = CssLength.px(60),
                height = CssLength.px(60),
                backgroundColor = RgbaColor.BLUE
            )
        }

        session.rootNode.addChild(backdropBg)
        session.rootNode.addChild(transformedCard)
        session.rootNode.addChild(offscreenChild)
        session.rootNode.addChild(zeroClipNode)

        session.repaintManager.stepAnimationsAndRepaint(session, deltaMs = 16f)
        val trace = session.repaintManager.tracePaintAt(session, 70, 70)
        expect(trace.contains("xform-card")).toBe(true)
        expect(trace.contains("skip:zeroClip")).toBe(true)
    }
}
