package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.BootstrapLineHeight
import com.nexustools.genericui.enums.bootstrap.BootstrapVisibility
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.bootstrap.TextAlignment
import com.nexustools.genericui.enums.bootstrap.TextTransform
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.css.CssVisibility
import com.nexustools.genericui.enums.system.BackendTarget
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
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssCustomPropertyValue
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssShadowList
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.mapper.BootstrapStyleSnapshot
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class W10PaintHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "w10-alien-paint-host"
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
val wave10AlienCssPainterAndRepaintSuite: JestSuiteNode = jestSuite("Wave10AlienCssPainterAndRepaint") {

    test("AlienBootstrapPainter partial square borders, URL repeat-x/y/repeat backgrounds, pseudo boxes, legacy shadows, and text wrap/ellipsis") {
        ImageCacheManager.clearCache()
        try {
            val session = AlienRenderSession(W10PaintHostFactory(), 260, 220, offscreenOnly = true)
            session.styleSheets.clear()
            val ctx = session.canvas2D.getContext()

            val tileImg = ImageBuffer(4, 4, PixelFormat.RGBA_8888).apply {
                for (y in 0 until 4) for (x in 0 until 4) setPixel(x, y, RgbaColor(60, 140, 220, 255))
            }
            val tileUrl = "https://w10.alien.test/bg.png"
            ImageCacheManager.putInCache(tileUrl, LibPngCodec.encode(tileImg), tileImg)

            // 1. Uniform partial borders without radius & non-uniform partial borders without radius
            val partialUniform = AlienResolvedVisualStyle(
                borderColor = RgbaColor(200, 40, 40, 255),
                borderTopWidthPx = 2f,
                borderRightWidthPx = 2f,
                borderTopColor = RgbaColor(200, 40, 40, 255),
                borderRightColor = RgbaColor(200, 40, 40, 255)
            )
            val partialNonUniform = AlienResolvedVisualStyle(
                borderTopWidthPx = 2f,
                borderLeftWidthPx = 4f,
                borderTopColor = RgbaColor(40, 200, 40, 255),
                borderLeftColor = RgbaColor(40, 40, 200, 255)
            )
            AlienBootstrapPainter.paintBoxSurface(ctx, Rect(10, 10, 40, 30), partialUniform)
            AlienBootstrapPainter.paintBoxSurface(ctx, Rect(60, 10, 40, 30), partialNonUniform)

            // 2. paintImageBuffer default args
            AlienBootstrapPainter.paintImageBuffer(ctx, Rect(110, 10, 20, 20), tileImg)

            // 3. URL background images with repeat-x, repeat-y, repeat, and explicit px sizes
            for ((idx, pair) in listOf(
                "repeat-x" to "10px 6px",
                "repeat-y" to "8px",
                "repeat" to "auto"
            ).withIndex()) {
                val urlStyle = AlienResolvedVisualStyle(
                    backgroundImageUrl = "$tileUrl?v=$idx",
                    backgroundRepeat = pair.first,
                    backgroundSize = pair.second,
                    backgroundPosition = "100% 100%"
                )
                AlienBootstrapPainter.paintBoxSurface(ctx, Rect(10 + idx * 45, 50, 36, 28), urlStyle)
            }
            // Also hit query-strip fallback when exact query URL isn't cached & uncached URL catch
            val missingUrlStyle = AlienResolvedVisualStyle(backgroundImageUrl = "https://w10.alien.test/missing.png?q=1")
            AlienBootstrapPainter.paintBoxSurface(ctx, Rect(150, 50, 20, 20), missingUrlStyle)

            // 4. Pseudo-element boxes with empty content, absolute positioning, right-aligned isAfter, bottomPx
            val pseudoAfter = AlienResolvedVisualStyle(
                position = "absolute",
                widthCss = "12px",
                heightCss = "10px",
                bottomCss = "2px",
                backgroundColor = RgbaColor(255, 0, 0, 255)
            )
            val pseudoEmpty = AlienResolvedVisualStyle(content = "")
            AlienBootstrapPainter.paintPseudoElementBox(ctx, Rect(10, 90, 60, 30), pseudoAfter, isAfter = true)
            AlienBootstrapPainter.paintPseudoElementBox(ctx, Rect(10, 90, 60, 30), pseudoEmpty, isAfter = false)

            // 5. Legacy boxShadowCss fallback (non-CssShadow syntax with "48px" and "16px")
            for (shCss in listOf("shadow-48px", "shadow-16px", "shadow-sm")) {
                val legacyShadowStyle = AlienResolvedVisualStyle(
                    backgroundColor = RgbaColor(240, 240, 240, 255),
                    boxShadowCss = shCss
                )
                AlienBootstrapPainter.paintBoxSurface(ctx, Rect(10, 130, 40, 24), legacyShadowStyle)
            }

            // 6. wrapTextLines preserveWhitespace + empty line + maxLines truncation + ellipsize narrow box
            val textStylePre = AlienResolvedVisualStyle(
                textColor = RgbaColor.BLACK,
                whiteSpace = "pre",
                textOverflow = "ellipsis"
            )
            AlienBootstrapPainter.paintText(ctx, "line1\n\nline2", Rect(10, 165, 200, 50), textStylePre, maxLines = 2)
            AlienBootstrapPainter.paintText(ctx, "VeryLongTextHere", Rect(10, 195, 6, 20), textStylePre, maxLines = 1)

            expect(session.offscreenBuffer.width).toEqual(260)
        } finally {
            ImageCacheManager.clearCache()
        }
    }

    test("AlienCssStyleResolver inheritance, opacity product, lineHeight normal, border fallback, and extractCssUrl") {
        val session = AlienRenderSession(W10PaintHostFactory(), 320, 240, offscreenOnly = true)
        session.styleSheets.clear()

        // Ancestor 1: BootstrapStyleSnapshot lineHeight, CENTER alignment, LOWERCASE, INVISIBLE
        val anc1 = AlienWidgetNode(tagName = "div", session = session).apply {
            styleSnapshot = BootstrapStyleSnapshot(
                lineHeight = BootstrapLineHeight.LH_LG,
                textAlignment = TextAlignment.CENTER,
                textTransform = TextTransform.LOWERCASE,
                visibility = BootstrapVisibility.INVISIBLE
            )
            inlineComponentStyle = ComponentStyle().apply {
                setCustomProperty("--empty-sh", CssCustomPropertyValue.Shadow(CssShadowList.NONE))
            }
        }
        // Ancestor 2: END alignment, CAPITALIZE, ComputedStyle JUSTIFY + HIDDEN
        val anc2 = AlienWidgetNode(tagName = "div", session = session).apply {
            styleSnapshot = BootstrapStyleSnapshot(
                textAlignment = TextAlignment.END,
                textTransform = TextTransform.CAPITALIZE
            )
            computedStyle = ComputedStyle(
                textAlign = TextAlignment.JUSTIFY,
                visibility = CssVisibility.HIDDEN,
                lineHeight = CssLength.NORMAL
            )
        }
        val child = AlienWidgetNode(tagName = "div", session = session).apply {
            opacity = 0.8f
            attributes["--bs-border-color"] = "not-a-color"
            styleSnapshot = BootstrapStyleSnapshot(customClasses = setOf("border"))
            computedStyle = ComputedStyle(
                textAlign = TextAlignment.START,
                opacity = 0.5f,
                lineHeight = CssLength.NORMAL
            )
        }
        anc1.addChild(anc2)
        anc2.addChild(child)
        session.rootNode.addChild(anc1)

        val resolved = child.resolveVisualStyle()
        expect(resolved.textAlign).toEqual("left")
        expect(kotlin.math.abs(resolved.opacity - 0.4f) < 0.02f).toBe(true)
        expect(AlienCssStyleResolver.extractCssUrl("none")).toBeNull()
        expect(AlienCssStyleResolver.extractCssUrl("url('https://a.test/x.png')")).toEqual("https://a.test/x.png")
        expect(AlienCssStyleResolver.extractCssUrl("invalid(x)")).toBeNull()
    }

    test("AlienRenderSession defaults/customStyleSheets/renderFrameToBuffer, AlienRepaintManager trace skips, and AlienTransitionAnimator") {
        // Default constructor (offscreenOnly = false) hits VBlank registration and missing Canvas2DNativeImpl catch
        val defaultSession = AlienRenderSession(W10PaintHostFactory())
        expect(defaultSession.viewportWidth).toEqual(800)
        expect(defaultSession.viewportHeight).toEqual(600)
        expect(defaultSession.customStyleSheets.size).toEqual(0)

        val sheet = CssStyleSheet.parse(
            """
            .w10-trans {
                transition: padding-top 100ms linear, margin-top 100ms linear, row-gap 100ms linear;
            }
            @keyframes w10dup {
                0% { opacity: 0; }
                0% { opacity: 1; }
                100% { opacity: 1; }
            }
            .w10-anim {
                animation: w10dup 100ms linear infinite;
            }
            """.trimIndent()
        )
        defaultSession.styleSheets.add(AlienPrecompiledBootstrapStyleSheet.wrapCssStyleSheet(sheet, "w10-sheet"))
        expect(defaultSession.customStyleSheets.size).toEqual(1)

        // Transition node with padding-top, margin-top, row-gap changes + zero-span keyframe node
        val transNode = AlienWidgetNode(tagName = "div", session = defaultSession).apply {
            styleSnapshot = BootstrapStyleSnapshot(customClasses = setOf("w10-trans"))
            computedStyle = ComputedStyle(paddingTop = CssLength.px(2), marginTop = CssLength.px(4), rowGap = CssLength.px(2))
        }
        val animNode = AlienWidgetNode(tagName = "div", session = defaultSession).apply {
            styleSnapshot = BootstrapStyleSnapshot(customClasses = setOf("w10-anim"))
        }
        defaultSession.rootNode.addChild(transNode)
        defaultSession.rootNode.addChild(animNode)
        transNode.resolveVisualStyle()
        transNode.computedStyle = ComputedStyle(paddingTop = CssLength.px(20), marginTop = CssLength.px(20), rowGap = CssLength.px(16))
        transNode.resolveVisualStyle()
        transNode.transitionAnimator.step(50f)
        animNode.resolveVisualStyle()
        animNode.transitionAnimator.step(50f)

        // Trace skips in AlienRepaintManager: dark theme root, zeroClip, display:none, underlay slot, styleInvisible, ::after
        val traceSession = AlienRenderSession(W10PaintHostFactory(), 200, 160, offscreenOnly = true)
        traceSession.rootNode.styleSnapshot = BootstrapStyleSnapshot(customClasses = setOf("bg-dark"))
        traceSession.rootNode.tagName = "genericui:app"

        val zeroClipNode = AlienWidgetNode(tagName = "div", session = traceSession).apply {
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(10),
                top = CssLength.px(10),
                width = CssLength.px(50),
                height = CssLength.px(50)
            )
            suppressVisualPaintForZeroClip = true
        }
        val dispNoneNode = AlienWidgetNode(tagName = "div", session = traceSession).apply {
            computedStyle = ComputedStyle(display = CssDisplay.NONE)
        }
        val invisibleStyled = AlienWidgetNode(tagName = "div", session = traceSession).apply {
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(10),
                top = CssLength.px(10),
                width = CssLength.px(50),
                height = CssLength.px(50),
                visibility = CssVisibility.HIDDEN
            )
        }
        val afterNode = AlienWidgetNode(tagName = "div", session = traceSession).apply {
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(10),
                top = CssLength.px(10),
                width = CssLength.px(60),
                height = CssLength.px(40),
                backgroundColor = RgbaColor(40, 80, 120, 255)
            )
            styleSnapshot = BootstrapStyleSnapshot(customClasses = setOf("w10-after"))
        }
        val afterSheet = CssStyleSheet.parse(
            """
            .w10-after::after { content: "A"; background-color: #ff0000; width: 20px; height: 20px; }
            """.trimIndent()
        )
        traceSession.styleSheets.add(AlienPrecompiledBootstrapStyleSheet.wrapCssStyleSheet(afterSheet, "w10-after-sheet"))

        val slotImpl = ContainerAlienImpl(componentClassPrefix = "underlay", tagName = "div")
        val slotNode = AlienUnderlayExtensionSlotNode(
            wrappedNativeImpl = slotImpl,
            layerMode = AlienExtensionLayerMode.CUT_TRANSPARENT_HOLE,
            session = traceSession
        ).apply {
            node.bounds = Rect(10, 10, 30, 30)
            node.computedStyle = ComputedStyle(borderWidth = CssEdgeLengths.px(1), borderColor = RgbaColor.WHITE)
        }
        traceSession.registerUnderlaySlot(slotNode)

        traceSession.rootNode.addChild(zeroClipNode)
        traceSession.rootNode.addChild(dispNoneNode)
        traceSession.rootNode.addChild(invisibleStyled)
        traceSession.rootNode.addChild(afterNode)
        traceSession.rootNode.addChild(slotNode.node)

        val buf = traceSession.renderFrameToBuffer(16f)
        expect(buf.width).toEqual(200)
        // Restore bounds on zeroClip and display:none nodes so tracePaintAt inspects skips covering (15, 15)
        zeroClipNode.bounds = Rect(10, 10, 50, 50)
        dispNoneNode.bounds = Rect(10, 10, 50, 50)
        val traceStr = traceSession.repaintManager.tracePaintAt(traceSession, 15, 15)
        expect(traceStr.contains("skip:zeroClip")).toBe(true)
        expect(traceStr.contains("skip:displayNone")).toBe(true)
        expect(traceStr.contains("skip:styleInvisible")).toBe(true)
    }
}
