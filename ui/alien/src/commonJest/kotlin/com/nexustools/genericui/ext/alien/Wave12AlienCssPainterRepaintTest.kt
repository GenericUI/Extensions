package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.BootstrapFloat
import com.nexustools.genericui.enums.bootstrap.BootstrapHeight
import com.nexustools.genericui.enums.bootstrap.BootstrapObjectFit
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.BootstrapVisibility
import com.nexustools.genericui.enums.bootstrap.BootstrapWidth
import com.nexustools.genericui.enums.bootstrap.BorderRadiusStyle
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.bootstrap.PositionMode
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.genericui.enums.bootstrap.TextAlignment
import com.nexustools.genericui.enums.bootstrap.TextOverflow
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssFontStyle
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.css.CssTextDecoration
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.enums.css.CssVisibility
import com.nexustools.genericui.enums.css.CssWordBreak
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.image.cache.ImageCacheManager
import com.nexustools.genericui.image.codec.LibPngCodec
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssAspectRatio
import com.nexustools.genericui.style.css.CssBackgroundImage
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssShadow
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.css.CssTransformOp
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.style.gradient.Gradient.GradientStop
import com.nexustools.genericui.style.gradient.Gradient.LinearGradient
import com.nexustools.genericui.style.mapper.BootstrapStyleSnapshot
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class W12PaintHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "w12-alien-paint-host"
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
val wave12AlienCssPainterRepaintSuite: JestSuiteNode = jestSuite("Wave12AlienCssPainterRepaint") {

    test("AlienCssStyleResolver strictW3cOnly, darkTheme components, Bootstrap snapshots, inlineComponentStyle !important, and URL/color helpers") {
        val session = AlienRenderSession(W12PaintHostFactory(), 800, 600, offscreenOnly = true)
        session.styleSheets.clear()
        session.insertApplicationStyleSheets = -1 // triggers strictW3cOnly = true

        val strictBtn = AlienWidgetNode(tagName = "button", componentClassPrefix = "btn", session = session).apply {
            styleSnapshot = BootstrapStyleSnapshot(
                componentPrefix = "btn",
                type = BootstrapType.DANGER,
                display = DisplayMode.FLEX,
                position = PositionMode.ABSOLUTE,
                visibility = BootstrapVisibility.INVISIBLE
            )
            inlineComponentStyle = ComponentStyle().apply {
                fontSize = CssLength.px(4f) // clamped to 6f
                fontWeightNumeric = 800
                fontStyle = CssFontStyle.OBLIQUE
                letterSpacing = CssLength.px(1.5f)
                wordBreak = CssWordBreak.BREAK_ALL
                visibility = CssVisibility.COLLAPSE
                display = CssDisplay.INLINE_BLOCK
                objectFit = ObjectFit.CONTAIN
                overflowX = OverflowBehavior.SCROLL
                backgroundImage = CssBackgroundImage.fromUrl("https://example.com/a.png")
            }
            styledVisualOverride = StyledVisualSpec(
                fontSizePx = 12f,
                fontWeightNumeric = 600,
                boxShadowColor = RgbaColor(10, 20, 30, 128),
                boxShadowBlurPx = 6f,
                widthPx = 140,
                heightPx = 44,
                minWidthPx = 80,
                minHeightPx = 30
            )
            attributes["data-tree-indent-px"] = "24"
        }
        session.rootNode.addChild(strictBtn)
        val strictResolved = AlienCssStyleResolver.resolve(strictBtn)
        expect(strictResolved.display).toEqual("inline-block")
        expect(strictResolved.visible).toBe(false)
        expect(strictResolved.fontSizePx).toEqual(12f)
        expect(strictResolved.fontWeight).toEqual(600)
        expect(strictResolved.italic).toBe(true)
        expect(strictResolved.padding.left).toEqual(24)

        // Now restore Bootstrap stylesheet + dark theme + light override
        session.insertApplicationStyleSheets = 1
        session.styleSheets.add(AlienPrecompiledBootstrapStyleSheet)

        val darkParent = AlienWidgetNode(tagName = "div", session = session).apply {
            attributes["data-bs-theme"] = "dark"
        }
        session.rootNode.addChild(darkParent)

        val darkAlert = AlienWidgetNode(tagName = "div", componentClassPrefix = "alert", session = session)
        val darkCard = AlienWidgetNode(tagName = "div", componentClassPrefix = "card", session = session)
        val darkInput = AlienWidgetNode(tagName = "input", componentClassPrefix = "form-control", session = session)
        val darkNavbar = AlienWidgetNode(tagName = "nav", componentClassPrefix = "navbar", session = session)
        val lightOverrideBadge = AlienWidgetNode(tagName = "span", componentClassPrefix = "badge", session = session).apply {
            attributes["data-bs-theme"] = "light"
            styleSnapshot = BootstrapStyleSnapshot(
                componentPrefix = "badge",
                type = BootstrapType.NONE,
                borderRadius = BorderRadiusStyle.PILL
            )
        }
        darkParent.addChild(darkAlert)
        darkParent.addChild(darkCard)
        darkParent.addChild(darkInput)
        darkParent.addChild(darkNavbar)
        darkParent.addChild(lightOverrideBadge)

        expect(AlienCssStyleResolver.resolve(darkAlert).textColor).toEqual(RgbaColor.fromCss("#052c65"))
        expect(AlienCssStyleResolver.resolve(darkCard).backgroundColor).toEqual(AlienBootstrapThemeTokens.TERTIARY_BG_DARK)
        expect(AlienCssStyleResolver.resolve(darkInput).backgroundColor).toEqual(AlienBootstrapThemeTokens.BODY_BG_DARK)
        expect(AlienCssStyleResolver.resolve(darkNavbar).backgroundColor).toEqual(AlienBootstrapThemeTokens.TERTIARY_BG_DARK)
        expect(AlienCssStyleResolver.resolve(lightOverrideBadge).borderRadiusPx).toEqual(9999f)

        // Bootstrap snapshot DisplayMode / PositionMode / Width / Height / ObjectFit / Overflow / Float / Margin / Padding
        val snapVariants = listOf(
            BootstrapStyleSnapshot(
                display = DisplayMode.NONE, position = PositionMode.FIXED,
                width = BootstrapWidth.MIN_VW_100, height = BootstrapHeight.MIN_VH_100,
                objectFit = BootstrapObjectFit.CONTAIN, overflow = OverflowBehavior.HIDDEN,
                textAlignment = TextAlignment.CENTER, textOverflow = TextOverflow.ELLIPSIS,
                floatSide = BootstrapFloat.START, flexFill = true,
                paddingAll = SpacingScale.TWO, marginAll = SpacingScale.ONE
            ),
            BootstrapStyleSnapshot(
                display = DisplayMode.INLINE_FLEX, position = PositionMode.RELATIVE,
                width = BootstrapWidth.MW_100, height = BootstrapHeight.MH_100,
                objectFit = BootstrapObjectFit.SCALE,
                textAlignment = TextAlignment.START, textOverflow = TextOverflow.WRAP,
                floatSide = BootstrapFloat.NONE,
                paddingX = SpacingScale.THREE, paddingY = SpacingScale.ONE,
                marginTop = SpacingScale.AUTO, marginBottom = SpacingScale.AUTO
            ),
            BootstrapStyleSnapshot(
                display = DisplayMode.GRID, position = PositionMode.STICKY,
                objectFit = BootstrapObjectFit.NONE,
                textAlignment = TextAlignment.JUSTIFY,
                customClasses = setOf(
                    "overflow-clip", "overflow-x-hidden", "overflow-x-clip", "overflow-x-auto",
                    "overflow-x-visible", "overflow-y-hidden", "overflow-y-clip", "overflow-y-auto",
                    "overflow-y-scroll", "float-start", "float-end", "text-break", "invisible",
                    "h-100", "mw-100", "mh-100"
                )
            ),
            BootstrapStyleSnapshot(display = DisplayMode.INLINE_BLOCK, customClasses = setOf("overflow-scroll", "overflow-visible")),
            BootstrapStyleSnapshot(display = DisplayMode.INLINE),
            BootstrapStyleSnapshot(display = DisplayMode.BLOCK)
        )
        for (snap in snapVariants) {
            val n = AlienWidgetNode(tagName = "div", session = session).apply { styleSnapshot = snap }
            session.rootNode.addChild(n)
            AlienCssStyleResolver.resolve(n)
        }

        // Percentage padding & margin, corner radius percent, var(--missing, fallback)
        val pctNode = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                padding = CssEdgeLengths(
                    CssLength.percent(5), CssLength.percent(6), CssLength.percent(7), CssLength.percent(8)
                ),
                margin = CssEdgeLengths(
                    CssLength.percent(2), CssLength.AUTO, CssLength.percent(3), CssLength.AUTO
                ),
                borderRadius = CssCornerRadii.percent(50f),
                backgroundColor = RgbaColor.fromCss("#123456"),
                aspectRatio = CssAspectRatio(16f, 9f)
            )
        }
        session.rootNode.addChild(pctNode)
        val pctResolved = AlienCssStyleResolver.resolve(pctNode)
        expect(pctResolved.borderRadiusPercent).toEqual(50f)
        expect(pctResolved.marginLeftAuto).toBe(true)
        expect(pctResolved.marginRightAuto).toBe(true)

        // extractCssUrl & PrecompiledBootstrapStyleSheet helpers
        expect(AlienCssStyleResolver.extractCssUrl("none")).toBeNull()
        expect(AlienCssStyleResolver.extractCssUrl("url('  ')")).toBeNull()
        expect(AlienCssStyleResolver.extractCssUrl("url(\"https://x.test/bg.png\")")).toEqual("https://x.test/bg.png")

        val fakeResId = ResourceID(id = 999, type = ResourceType.STYLE, name = "bootstrap-fake", relativePath = "styles/bootstrap.css")
        expect(AlienPrecompiledBootstrapStyleSheet.matchesResourceId(AlienPrecompiledBootstrapStyleSheet, fakeResId)).toBe(true)
        val cssSheet = CssStyleSheet.parse(".w12-x { color: #ff0000; }")
        val wrappedSheet = AlienPrecompiledBootstrapStyleSheet.wrapCssStyleSheet(cssSheet, "w12-sheet", "styles/w12.css")
        expect(wrappedSheet.rawCss.contains("w12-x")).toBe(true)
        expect(wrappedSheet.compiledRules.isNotEmpty()).toBe(true)
        expect("alert-primary" in AlienPrecompiledBootstrapStyleSheet.collectBootstrapClassesForNode(darkAlert)).toBe(true)
        val typedBadge = AlienWidgetNode(tagName = "span", componentClassPrefix = "badge", session = session).apply {
            styleSnapshot = BootstrapStyleSnapshot(componentPrefix = "badge", type = BootstrapType.SUCCESS)
        }
        expect("bg-success" in AlienPrecompiledBootstrapStyleSheet.collectBootstrapClassesForNode(typedBadge)).toBe(true)
    }

    test("AlienBootstrapPainter zero-bounds, cornerRadii, rounded partial borders, backgroundSize/Pos, pseudo-elements, text shadows/capitalize, and empty-stop gradient") {
        ImageCacheManager.clearCache()
        try {
            val tex = ImageBuffer(4, 4, PixelFormat.RGBA_8888).apply {
                for (py in 0 until 4) for (px in 0 until 4) setPixel(px, py, RgbaColor(200, 100, 50, 255))
            }
            val texBytes = LibPngCodec.encode(tex)
            ImageCacheManager.putInCache("https://w12.test/bg.png", texBytes, tex)

            val session = AlienRenderSession(W12PaintHostFactory(), 260, 220, offscreenOnly = true)
            session.styleSheets.clear()
            val ctx = session.canvas2D.getContext()

            // Zero-size early returns
            AlienBootstrapPainter.paintBoxSurface(ctx, Rect(0, 0, 0, 10), AlienResolvedVisualStyle())
            AlienBootstrapPainter.paintImageBuffer(ctx, Rect(0, 0, 0, 10), tex)

            // Per-corner radii + partial rounded borders + extraBackgroundGradients deduplication + bg image with query string
            val grad1 = LinearGradient(90f, listOf(GradientStop(RgbaColor.RED, 0f), GradientStop(RgbaColor.BLUE, 1f)))
            val emptyGrad = LinearGradient(0f, emptyList())
            val multiStyle = AlienResolvedVisualStyle(
                backgroundColor = RgbaColor(80, 90, 100, 255),
                backgroundGradient = grad1,
                extraBackgroundGradients = listOf(grad1, emptyGrad),
                cornerRadii = CssCornerRadii(CssLength.px(8), CssLength.px(4), CssLength.px(12), CssLength.px(0)),
                borderTopWidthPx = 2f,
                borderRightWidthPx = 2f,
                borderTopColor = RgbaColor.WHITE,
                borderRightColor = RgbaColor.WHITE,
                backgroundImageUrl = "https://w12.test/bg.png?v=1#hash",
                backgroundSize = "cover",
                backgroundPosition = "left top",
                backgroundRepeat = "no-repeat"
            )
            AlienBootstrapPainter.paintBoxSurface(ctx, Rect(10, 10, 60, 40), multiStyle)

            // Extra backgroundSize modes: "50px 20px", "100% 100%", empty backgroundImageUrl, CssBackgroundImage.NONE
            AlienBootstrapPainter.paintBoxSurface(
                ctx,
                Rect(80, 10, 60, 40),
                AlienResolvedVisualStyle(
                    backgroundColor = RgbaColor(20, 40, 60, 255),
                    backgroundImage = CssBackgroundImage.NONE,
                    backgroundImageUrl = "https://w12.test/bg.png",
                    backgroundSize = "50px 20px",
                    backgroundPosition = "right bottom",
                    backgroundRepeat = "no-repeat"
                )
            )
            AlienBootstrapPainter.paintBoxSurface(
                ctx,
                Rect(150, 10, 60, 40),
                AlienResolvedVisualStyle(
                    backgroundImage = CssBackgroundImage.fromUrl("https://w12.test/bg.png"),
                    backgroundSize = "100% 100%"
                )
            )

            // Pseudo-elements (absolute with left/top and right/bottom and ::after text)
            val beforeAbs = AlienResolvedVisualStyle(
                content = "pre",
                position = "absolute",
                leftCss = "4px",
                topCss = "2px",
                widthCss = "20px",
                heightCss = "16px",
                backgroundColor = RgbaColor.RED,
                textColor = RgbaColor.WHITE
            )
            val afterAbs = AlienResolvedVisualStyle(
                content = "aft",
                position = "absolute",
                rightCss = "4px",
                bottomCss = "2px",
                widthCss = "24px",
                heightCss = "16px",
                backgroundColor = RgbaColor.BLUE,
                textColor = RgbaColor.WHITE
            )
            AlienBootstrapPainter.paintPseudoElementBox(ctx, Rect(10, 60, 100, 40), beforeAbs, isAfter = false)
            AlienBootstrapPainter.paintPseudoElementBox(ctx, Rect(10, 60, 100, 40), afterAbs, isAfter = true)

            // paintText with capitalize, italic, typed textShadow, center align, lineHeightPx, CssTextDecoration.NONE
            val txtStyle = AlienResolvedVisualStyle(
                textColor = RgbaColor.BLACK,
                textTransform = "capitalize",
                italic = true,
                textAlign = "center",
                lineHeightPx = 18f,
                textDecoration = CssTextDecoration.NONE,
                textShadow = CssShadow.px(1f, 1f, 2f, 0f, RgbaColor(0, 0, 0, 128))
            )
            AlienBootstrapPainter.paintText(ctx, "hello world\nsecond line", Rect(10, 110, 120, 60), txtStyle, maxLines = 1)
            AlienBootstrapPainter.paintText(ctx, "word1 word2 word3", Rect(10, 175, 45, 40), txtStyle, maxLines = 2)
            expect(session.offscreenBuffer.width).toEqual(260)
        } finally {
            ImageCacheManager.clearCache()
        }
    }

    test("AlienRepaintManager tracePaintAt oob/skips/offscreen-group-trace/PAINT_AFTER, stepAnimationsAndRepaint, and AlienRenderSession consumeDirtyTiles") {
        val session = AlienRenderSession(W12PaintHostFactory(), 200, 160, offscreenOnly = true)
        session.styleSheets.clear()
        val rm = session.repaintManager

        // OOB trace
        expect(rm.tracePaintAt(session, -1, 5)).toEqual("oob(200x160)")
        expect(rm.tracePaintAt(session, 5, 500)).toEqual("oob(200x160)")

        // Empty root trace with transparentUnstyledRoot stepAnimationsAndRepaint
        rm.stepAnimationsAndRepaint(session, 16f)
        val emptyTrace = rm.tracePaintAt(session, 10, 10)
        expect(emptyTrace.contains("pt=(10,10)")).toBe(true)

        // Offscreen group with filter + opacity + transform + backdropFilter + ::after + child, plus hidden/zeroClip/displayNone/scale0/invisible siblings
        val groupNode = AlienWidgetNode(tagName = "div", session = session).apply {
            attributes["data-mix-blend-mode"] = "multiply"
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(20),
                top = CssLength.px(20),
                width = CssLength.px(100),
                height = CssLength.px(80),
                opacity = 0.8f,
                overflow = OverflowBehavior.HIDDEN,
                borderRadius = CssCornerRadii.all(CssLength.px(6)),
                filter = CssFilter(blur = CssLength.px(1)),
                backdropFilter = CssFilter(brightness = 1.1f),
                backgroundColor = RgbaColor(180, 60, 60, 255),
                transform = CssTransform(listOf(CssTransformOp.Rotate(CssLength(5f, CssUnit.DEG))))
            )
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    position = CssPosition.ABSOLUTE,
                    left = CssLength.px(5),
                    top = CssLength.px(5),
                    width = CssLength.px(40),
                    height = CssLength.px(30),
                    backgroundColor = RgbaColor(40, 200, 40, 255)
                )
            })
        }
        val skippedHidden = AlienWidgetNode(tagName = "div", session = session).apply {
            visible = false
            bounds = Rect(20, 20, 40, 40)
        }
        val skippedZeroClip = AlienWidgetNode(tagName = "div", session = session).apply {
            suppressVisualPaintForZeroClip = true
            bounds = Rect(20, 20, 40, 40)
        }
        val skippedDisplayNone = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(display = CssDisplay.NONE)
            bounds = Rect(20, 20, 40, 40)
        }
        val skippedScale0 = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(20),
                top = CssLength.px(20),
                width = CssLength.px(40),
                height = CssLength.px(40),
                transform = CssTransform(listOf(CssTransformOp.Scale(0f, 1f)))
            )
        }
        val skippedStyleInvisible = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(20),
                top = CssLength.px(20),
                width = CssLength.px(40),
                height = CssLength.px(40),
                visibility = CssVisibility.HIDDEN
            )
        }
        session.rootNode.addChild(groupNode)
        session.rootNode.addChild(skippedHidden)
        session.rootNode.addChild(skippedZeroClip)
        session.rootNode.addChild(skippedDisplayNone)
        session.rootNode.addChild(skippedScale0)
        session.rootNode.addChild(skippedStyleInvisible)

        session.requestLayoutAndRepaint()
        val buf = session.renderFrameToBuffer(16f)
        expect(buf.width).toEqual(200)

        val traceOut = rm.tracePaintAt(session, 30, 30)
        expect(traceOut.contains("OFFSCREEN_BLIT")).toBe(true)

        // consumeDirtyTiles initial + clean no-op
        val tiles1 = session.consumeDirtyTiles(tileSize = 64)
        expect(tiles1.isNotEmpty()).toBe(true)
        val tiles2 = session.consumeDirtyTiles(tileSize = 64)
        expect(tiles2.isEmpty()).toBe(true)

        // AlienImplProvider listener / stylesheet / GenericUI coverage
        val prevFactory = GenericUI.activeFactory
        try {
            val hostFactory = W12PaintHostFactory()
            GenericUI.initialize(hostFactory, "W12AlienProvider")
            val alienContainer = AlienContainer()
            val provider = AlienImplProvider(alienContainer)
            var themeHits = 0
            val listener: (ThemeMode?) -> Unit = { themeHits++ }
            val disp = provider.addThemeModeListener(listener)
            provider.addThemeModeListener(listener) // duplicate no-op
            disp.dispose()
            disp.dispose() // idempotent
            val sheet = CssStyleSheet.parse(".w12p { color: #00ff00; }")
            provider.addStyleSheet(sheet)
            expect(provider.removeStyleSheet(sheet)).toBe(true)
            expect(provider.removeStyleSheet(sheet)).toBe(false)
            provider.requestAlienRepaint()
        } finally {
            GenericUI.activeFactory = prevFactory
        }
    }
}
