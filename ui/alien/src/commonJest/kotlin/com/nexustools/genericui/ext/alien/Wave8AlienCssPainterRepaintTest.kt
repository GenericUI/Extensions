package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.BorderRadiusStyle
import com.nexustools.genericui.enums.bootstrap.BootstrapHeight
import com.nexustools.genericui.enums.bootstrap.BootstrapVisibility
import com.nexustools.genericui.enums.bootstrap.BootstrapWidth
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.bootstrap.ShadowElevation
import com.nexustools.genericui.enums.bootstrap.TextAlignment
import com.nexustools.genericui.enums.bootstrap.TextOverflow
import com.nexustools.genericui.enums.bootstrap.TextTransform
import com.nexustools.genericui.enums.css.CalcFunctionKind
import com.nexustools.genericui.enums.css.CalcOperator
import com.nexustools.genericui.enums.css.CssAlignContent
import com.nexustools.genericui.enums.css.CssBackgroundAttachment
import com.nexustools.genericui.enums.css.CssBackgroundClip
import com.nexustools.genericui.enums.css.CssBackgroundOrigin
import com.nexustools.genericui.enums.css.CssBackgroundRepeat
import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.css.CssTextDecoration
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.enums.css.CssVisibility
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.ext.alien.impl.AlienUnderlayExtensionSlotNode
import com.nexustools.genericui.ext.alien.impl.ContainerAlienImpl
import com.nexustools.genericui.geometry.EdgeInsets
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
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CalcExpression
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssBackgroundImage
import com.nexustools.genericui.style.css.CssBackgroundSize
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssCustomPropertyValue
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssShadowList
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.css.CssTransformOp
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.style.gradient.Gradient.LinearGradient
import com.nexustools.genericui.style.mapper.BootstrapStyleSnapshot
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class W8StylePaintHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "w8-alien-style-paint-host"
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
val wave8AlienCssPainterRepaintSuite: JestSuiteNode = jestSuite("Wave8AlienCssPainterRepaint") {

    test("AlienCssStyleResolver light/dark alerts, widths/heights, shadows, calc, inline overrides, inheritance, and CSS var helpers") {
        val session = AlienRenderSession(W8StylePaintHostFactory(), 640, 480, offscreenOnly = true)

        // Alert in LIGHT and DARK mode
        session.themeMode = ThemeMode.LIGHT
        val lightAlert = AlienWidgetNode(componentClassPrefix = "alert", tagName = "div", session = session).apply {
            styleSnapshot = BootstrapStyleSnapshot(type = BootstrapType.DANGER)
        }
        session.rootNode.addChild(lightAlert)
        expect(lightAlert.resolveVisualStyle().borderWidthPx).toEqual(1f)

        session.themeMode = ThemeMode.DARK
        val darkAlert = AlienWidgetNode(componentClassPrefix = "alert", tagName = "div", session = session).apply {
            styleSnapshot = BootstrapStyleSnapshot(type = BootstrapType.INFO)
        }
        session.rootNode.addChild(darkAlert)
        expect(darkAlert.resolveVisualStyle().borderWidthPx).toEqual(1f)

        // Headings h4, h6, small + Bootstrap width/height/shadow/circle/visibility/gap-0..5/bg-dark
        for (tag in listOf("h4", "h6", "small")) {
            val h = AlienWidgetNode(tagName = tag, session = session)
            session.rootNode.addChild(h)
            expect(h.resolveVisualStyle().fontSizePx > 0f).toBe(true)
        }

        val bsParent = AlienWidgetNode(tagName = "div", session = session).apply {
            styleSnapshot = BootstrapStyleSnapshot(
                customClasses = setOf("bg-dark"),
                textAlignment = TextAlignment.START,
                textTransform = TextTransform.UPPERCASE,
                visibility = BootstrapVisibility.VISIBLE
            )
            computedStyle = ComputedStyle(
                textAlign = TextAlignment.START,
                textTransform = TextTransform.LOWERCASE,
                visibility = CssVisibility.VISIBLE,
                customProperties = mapOf(
                    "--empty-shadow" to CssCustomPropertyValue.Shadow(CssShadowList.NONE)
                )
            )
        }
        val bsChild = AlienWidgetNode(tagName = "div", session = session).apply {
            styleSnapshot = BootstrapStyleSnapshot(
                borderRadius = BorderRadiusStyle.CIRCLE,
                width = BootstrapWidth.W_25,
                height = BootstrapHeight.H_25,
                shadow = ShadowElevation.NONE,
                textTransform = TextTransform.NONE,
                visibility = BootstrapVisibility.INVISIBLE,
                customClasses = setOf("gap-0", "gap-1", "gap-5")
            )
            inlineComponentStyle = ComponentStyle().apply {
                textOverflow = TextOverflow.ELLIPSIS
                backgroundClip = CssBackgroundClip.PADDING_BOX
                backgroundOrigin = CssBackgroundOrigin.CONTENT_BOX
                backgroundAttachment = CssBackgroundAttachment.FIXED
                visibility = CssVisibility.HIDDEN
                overflowX = OverflowBehavior.AUTO
                alignContent = CssAlignContent.CENTER
            }
            styledVisualOverride = StyledVisualSpec(
                padding = EdgeInsets(2, 4, 2, 4),
                boxShadowColor = RgbaColor(0, 0, 0, 128),
                boxShadowBlurPx = 6f
            )
            computedStyle = ComputedStyle(
                textAlign = TextAlignment.JUSTIFY,
                textTransform = TextTransform.NONE,
                borderRadius = CssCornerRadii(CssLength.percent(50)),
                boxShadow = CssShadowList.NONE,
                textShadow = CssShadowList.NONE,
                borderStyle = CssBorderStyle.NONE,
                opacity = 0.5f,
                textIndent = CssLength.px(12),
                width = CssLength.calc(
                    CalcExpression.Func(
                        CalcFunctionKind.MAX,
                        listOf(
                            CalcExpression.BinaryOp(
                                CalcOperator.MULTIPLY,
                                CalcExpression.Literal(CssLength.px(20)),
                                CalcExpression.Literal(CssLength.number(2))
                            ),
                            CalcExpression.BinaryOp(
                                CalcOperator.DIVIDE,
                                CalcExpression.Literal(CssLength.px(100)),
                                CalcExpression.Literal(CssLength.number(2))
                            )
                        )
                    )
                )
            )
        }
        bsParent.addChild(bsChild)
        session.rootNode.addChild(bsParent)
        val resolvedChild = bsChild.resolveVisualStyle()
        expect(resolvedChild.borderRadiusPercent).toEqual(50f)
        expect(resolvedChild.borderWidthPx).toEqual(0f)
        expect(resolvedChild.visible).toBe(false)
        expect(resolvedChild.textIndentPx).toEqual(12f)

        // Additional BootstrapWidth / Height / ShadowElevation enum branches
        for ((bw, bh, sh) in listOf(
            Triple(BootstrapWidth.W_100, BootstrapHeight.H_100, ShadowElevation.SMALL),
            Triple(BootstrapWidth.W_AUTO, BootstrapHeight.H_AUTO, ShadowElevation.DEFAULT),
            Triple(BootstrapWidth.VW_100, BootstrapHeight.VH_100, ShadowElevation.LARGE)
        )) {
            val n = AlienWidgetNode(tagName = "div", session = session).apply {
                styleSnapshot = BootstrapStyleSnapshot(
                    width = bw,
                    height = bh,
                    shadow = sh,
                    textAlignment = TextAlignment.END,
                    textTransform = TextTransform.CAPITALIZE
                )
            }
            session.rootNode.addChild(n)
            expect(n.resolveVisualStyle()).toBeNotNull()
        }

        // CSS sheet rules exercising margin shorthand, aspect-ratio, overflow keywords, and var() fallback
        val sheet = CssStyleSheet.parse(
            """
            .w8-css-vars {
                overflow: clip;
                margin: 4px auto 8px auto;
                aspect-ratio: 16 / 9;
                color: var(--missing-var, #224466);
                background-color: var(--bs-primary);
            }
            .w8-css-vars::before {
                content: counter(idx);
            }
            .w8-overflow-scroll { overflow: scroll; aspect-ratio: 1.5; }
            .w8-overflow-auto { overflow: auto; }
            """.trimIndent()
        )
        session.styleSheets.add(AlienPrecompiledBootstrapStyleSheet.wrapCssStyleSheet(sheet, "w8-vars"))

        val cssVarNode = AlienWidgetNode(tagName = "div", session = session).apply {
            styleSnapshot = BootstrapStyleSnapshot(customClasses = setOf("w8-css-vars"))
        }
        val scrollNode = AlienWidgetNode(tagName = "div", session = session).apply {
            styleSnapshot = BootstrapStyleSnapshot(customClasses = setOf("w8-overflow-scroll"))
        }
        val autoNode = AlienWidgetNode(tagName = "div", session = session).apply {
            styleSnapshot = BootstrapStyleSnapshot(customClasses = setOf("w8-overflow-auto"))
        }
        session.rootNode.addChild(cssVarNode)
        session.rootNode.addChild(scrollNode)
        session.rootNode.addChild(autoNode)
        expect(cssVarNode.resolveVisualStyle().marginLeftAuto).toBe(true)
        expect(cssVarNode.resolveVisualStyle().marginRightAuto).toBe(true)
        expect(scrollNode.resolveVisualStyle().overflow).toEqual(OverflowBehavior.SCROLL)
        expect(autoNode.resolveVisualStyle().overflow).toEqual(OverflowBehavior.AUTO)

        // Inherited textTransform / textAlign from parent ComputedStyle
        val inhParent = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(textAlign = TextAlignment.CENTER, textTransform = TextTransform.UPPERCASE)
            addChild(AlienWidgetNode(tagName = "span", session = session))
        }
        session.rootNode.addChild(inhParent)
        expect(inhParent.children[0].resolveVisualStyle().textTransform).toEqual("uppercase")
    }

    test("AlienBootstrapPainter direct ImageBuffer background, repeats/sizes, luminance mask, gradients, text decorations, and shadows") {
        ImageCacheManager.clearCache()
        try {
            val session = AlienRenderSession(W8StylePaintHostFactory(), 240, 200, offscreenOnly = true)
            session.styleSheets.clear()
            val ctx = session.canvas2D.getContext()

            val tileImg = ImageBuffer(4, 4, PixelFormat.RGBA_8888).apply {
                for (y in 0 until 4) for (x in 0 until 4) setPixel(x, y, RgbaColor(80, 160, 240, 255))
            }
            val maskBuf = ImageBuffer(40, 30, PixelFormat.RGBA_8888).apply {
                for (y in 0 until 30) for (x in 0 until 40) setPixel(x, y, RgbaColor(128, 128, 128, 255))
            }

            // Direct ImageBuffer background with REPEAT_X, REPEAT_Y, REPEAT + CONTAIN + explicit size + luminance mask
            for ((rep, sz) in listOf(
                CssBackgroundRepeat.REPEAT_X to CssBackgroundSize.CONTAIN,
                CssBackgroundRepeat.REPEAT_Y to CssBackgroundSize.px(12, 8),
                CssBackgroundRepeat.REPEAT to CssBackgroundSize.of(CssLength.px(10))
            )) {
                val bgNode = AlienWidgetNode(tagName = "div", session = session).apply {
                    maskImageBuffer = maskBuf
                    computedStyle = ComputedStyle(
                        width = CssLength.px(40),
                        height = CssLength.px(30),
                        backgroundImage = CssBackgroundImage.fromImageBuffer(tileImg),
                        backgroundRepeat = rep,
                        backgroundSize = sz,
                        borderRadius = CssCornerRadii.px(6, 4, 8, 2)
                    )
                }
                session.rootNode.addChild(bgNode)
            }

            // URL background with query string stripped fallback + rounded corner + 48px/16px shadow CSS
            val urlWithQuery = "https://w8.alien.test/tile.png?v=1"
            ImageCacheManager.putInCache("https://w8.alien.test/tile.png", LibPngCodec.encode(tileImg), tileImg)
            val urlBox = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    width = CssLength.px(40),
                    height = CssLength.px(24),
                    backgroundImage = CssBackgroundImage.fromUrl(urlWithQuery),
                    backgroundRepeat = CssBackgroundRepeat.NO_REPEAT,
                    backgroundSize = CssBackgroundSize.CONTAIN,
                    borderRadius = CssCornerRadii.px(4)
                )
            }
            session.rootNode.addChild(urlBox)

            // Gradient with empty stops fallback
            val emptyGrad = LinearGradient(angleDegrees = 90f, stops = emptyList())
            val gradStyle = AlienResolvedVisualStyle(
                backgroundColor = RgbaColor(30, 60, 90, 255),
                backgroundGradient = emptyGrad,
                boxShadowCss = "0 16px 48px rgba(0,0,0,0.2), 0 8px 16px rgba(0,0,0,0.1)",
                textTransform = "lowercase",
                textAlign = "right",
                textDecoration = CssTextDecoration.OVERLINE,
                textColor = RgbaColor.WHITE
            )
            AlienBootstrapPainter.paintBoxSurface(ctx, Rect(5, 5, 60, 30), gradStyle)
            AlienBootstrapPainter.paintText(ctx, "HELLO\nWORLD", Rect(5, 40, 80, 40), gradStyle, maxLines = 2)
            AlienBootstrapPainter.paintText(ctx, "SINGLE", Rect(5, 85, 80, 20), gradStyle.copy(textAlign = "right"), maxLines = 1)

            // Pseudo element with counter() and bottom/right positioning
            val pseudoHost = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(width = CssLength.px(60), height = CssLength.px(40))
            }
            val pseudoStyle = AlienResolvedVisualStyle(
                backgroundColor = RgbaColor(200, 50, 50, 255),
                widthCss = "10px",
                heightCss = "10px",
                bottomCss = "2px",
                rightCss = "2px",
                content = "1"
            )
            AlienBootstrapPainter.paintPseudoElementBox(ctx, Rect(10, 10, 60, 40), pseudoStyle, isAfter = true)

            session.rootNode.addChild(pseudoHost)
            session.layoutEngine.performLayout(session.rootNode, 240, 200)
            session.repaintManager.stepAnimationsAndRepaint(session, 16f)
            expect(session.repaintManager.repaintFrameCount > 0L).toBe(true)
        } finally {
            ImageCacheManager.clearCache()
        }
    }

    test("AlienRepaintManager viewport auto-resize, offscreen group with transform+customPaint, tracePaintAt skips/truncation, and AlienEventDispatcher") {
        val session = AlienRenderSession(W8StylePaintHostFactory(), 120, 100, offscreenOnly = true)
        session.styleSheets.clear()
        // Trigger viewport mismatch auto-resize in stepAnimationsAndRepaint
        session.canvas2D.style.width = CssLength.px(180)
        session.canvas2D.style.height = CssLength.px(150)

        val rootApp = AlienWidgetNode(tagName = "genericui:app", session = session)
        val group = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                width = CssLength.px(100),
                height = CssLength.px(80),
                opacity = 0.6f,
                filter = CssFilter(blur = CssLength.px(2)),
                transform = CssTransform.of(CssTransformOp.Translate(CssLength.px(4), CssLength.px(4)))
            )
            customPaint = { ctx, b, _ ->
                ctx.setFillColor(RgbaColor(20, 200, 80, 255))
                ctx.fillRect(b.x.toFloat(), b.y.toFloat(), 10f, 10f)
            }
        }
        val textChild = AlienWidgetNode(tagName = "#text", session = session).apply {
            inlineFlowText = "hi"
            computedStyle = ComputedStyle(width = CssLength.px(40), height = CssLength.px(20))
        }
        var moveCalls = 0
        var upCalls = 0
        val btn1 = AlienWidgetNode(tagName = "button", session = session).apply {
            computedStyle = ComputedStyle(width = CssLength.px(40), height = CssLength.px(20))
            onPointerMove = { moveCalls++ }
            onPointerUp = { upCalls++ }
        }
        val btn2 = AlienWidgetNode(tagName = "button", session = session).apply {
            computedStyle = ComputedStyle(width = CssLength.px(40), height = CssLength.px(20))
        }
        val underlay = AlienUnderlayExtensionSlotNode(
            wrappedNativeImpl = ContainerAlienImpl("underlay"),
            session = session
        ).apply {
            node.computedStyle = ComputedStyle(width = CssLength.px(30), height = CssLength.px(20))
        }
        val zeroClipNode = AlienWidgetNode(tagName = "div", session = session).apply {
            suppressVisualPaintForZeroClip = true
            bounds = Rect(0, 0, 50, 50)
        }
        val styleHiddenNode = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(visibility = CssVisibility.HIDDEN, width = CssLength.px(50), height = CssLength.px(50))
        }

        group.addChild(textChild)
        group.addChild(underlay.node)
        group.addChild(zeroClipNode)
        group.addChild(styleHiddenNode)
        rootApp.addChild(group)
        rootApp.addChild(btn1)
        rootApp.addChild(btn2)
        session.rootNode.addChild(rootApp)

        session.layoutEngine.performLayout(session.rootNode, 180, 150)
        val dirty = session.repaintManager.stepAnimationsAndRepaint(session, 16f)
        expect(session.viewportWidth).toEqual(180)
        expect(dirty.isNotEmpty()).toBe(true)

        zeroClipNode.bounds = Rect(0, 0, 60, 60)
        val fullTrace = session.repaintManager.tracePaintAt(session, 10, 10)
        expect(fullTrace.contains("skip:zeroClip")).toBe(true)

        // AlienEventDispatcher: pointer down on btn2, then pointer down/move/up on btn1 (before overlapping trace stack)
        val b2x = btn2.bounds.x + 5f
        val b2y = btn2.bounds.y + 5f
        session.eventDispatcher.dispatchPointerDown(PointerEvent(x = b2x, y = b2y))
        val b1x = btn1.bounds.x + 5f
        val b1y = btn1.bounds.y + 5f
        session.eventDispatcher.dispatchPointerDown(PointerEvent(x = b1x, y = b1y))
        session.eventDispatcher.dispatchPointerMove(PointerEvent(x = b1x + 1f, y = b1y))
        session.eventDispatcher.dispatchPointerUp(PointerEvent(x = b1x + 1f, y = b1y))
        expect(moveCalls).toEqual(1)
        expect(upCalls).toEqual(1)
        // Pointer up outside hits fallback false
        expect(session.eventDispatcher.dispatchPointerUp(PointerEvent(x = 175f, y = 145f))).toBe(true)

        // Stack many overlapping painted boxes at (10, 10) so tracePaintAt hits the 2400-char truncation suffix
        for (i in 0 until 45) {
            group.addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                bounds = Rect(0, 0, 60, 60)
                computedStyle = ComputedStyle(
                    position = CssPosition.ABSOLUTE,
                    left = CssLength.px(0),
                    top = CssLength.px(0),
                    width = CssLength.px(60),
                    height = CssLength.px(60),
                    backgroundColor = RgbaColor(10 + (i % 200), 20, 30, 255)
                )
            })
        }
        session.layoutEngine.performLayout(session.rootNode, 180, 150)
        val truncTrace = session.repaintManager.tracePaintAt(session, 10, 10)
        expect(truncTrace.contains("more)")).toBe(true)
    }

    it("darkModeLightFilledButtonAndBadgeResolveDarkForegroundAndPreserveExplicitColor") {
        val session = AlienRenderSession(W8StylePaintHostFactory(), 400, 300, offscreenOnly = true).apply {
            themeMode = ThemeMode.DARK
        }
        val darkHost = AlienWidgetNode(tagName = "div", session = session).apply {
            attributes["data-bs-theme"] = "dark"
            attributes["--bs-dark"] = "#dee2e6"
        }

        val lightFilledDarkBtn = AlienWidgetNode(componentClassPrefix = "btn", tagName = "button", session = session).apply {
            styleSnapshot = BootstrapStyleSnapshot(type = BootstrapType.DARK)
        }
        val lightFilledHoverOutlineBtn = AlienWidgetNode(componentClassPrefix = "btn", tagName = "button", session = session).apply {
            styleSnapshot = BootstrapStyleSnapshot(type = BootstrapType.DARK, outline = true)
            hoveredState = true
        }
        val lightFilledBadge = AlienWidgetNode(componentClassPrefix = "badge", tagName = "span", session = session).apply {
            styleSnapshot = BootstrapStyleSnapshot(type = BootstrapType.DARK)
        }
        val darkFilledPrimaryBtn = AlienWidgetNode(componentClassPrefix = "btn", tagName = "button", session = session).apply {
            styleSnapshot = BootstrapStyleSnapshot(type = BootstrapType.PRIMARY)
        }
        val explicitColorBtn = AlienWidgetNode(componentClassPrefix = "btn", tagName = "button", session = session).apply {
            styleSnapshot = BootstrapStyleSnapshot(type = BootstrapType.DARK)
            inlineComponentStyle = ComponentStyle().apply {
                color = RgbaColor(12, 34, 56, 255)
            }
        }

        darkHost.addChild(lightFilledDarkBtn)
        darkHost.addChild(lightFilledHoverOutlineBtn)
        darkHost.addChild(lightFilledBadge)
        darkHost.addChild(darkFilledPrimaryBtn)
        darkHost.addChild(explicitColorBtn)
        session.rootNode.addChild(darkHost)

        val btnStyle = lightFilledDarkBtn.resolveVisualStyle()
        expect(btnStyle.backgroundColor).toEqual(RgbaColor(222, 226, 230, 255))
        expect(btnStyle.textColor).toEqual(RgbaColor(33, 37, 41, 255))

        val hoverOutlineStyle = lightFilledHoverOutlineBtn.resolveVisualStyle()
        expect(hoverOutlineStyle.backgroundColor).toEqual(RgbaColor(222, 226, 230, 255))
        expect(hoverOutlineStyle.textColor).toEqual(RgbaColor(33, 37, 41, 255))

        val badgeStyle = lightFilledBadge.resolveVisualStyle()
        expect(badgeStyle.backgroundColor).toEqual(RgbaColor(222, 226, 230, 255))
        expect(badgeStyle.textColor).toEqual(RgbaColor(33, 37, 41, 255))

        val primaryStyle = darkFilledPrimaryBtn.resolveVisualStyle()
        expect(primaryStyle.textColor).toEqual(RgbaColor.WHITE)

        val explicitStyle = explicitColorBtn.resolveVisualStyle()
        expect(explicitStyle.textColor).toEqual(RgbaColor(12, 34, 56, 255))
    }
}
