package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.css.CalcOperator
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.css.CssTextDecoration
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.enums.css.CssVisibility
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuContext2DBackend
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuImageBuffer
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.ScreenWakeLockNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CalcExpression
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssBackgroundImage
import com.nexustools.genericui.style.css.CssContentValue
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssShadow
import com.nexustools.genericui.style.css.CssShadowList
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.css.PrecompiledStyleSheet
import com.nexustools.genericui.style.gradient.Gradient.LinearGradient
import com.nexustools.genericui.system.ClipboardService
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.reflect.KClass

private class W13DelegatingHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "w13-alien-host"
    private val delegate = AlienFactory(this)
    val delegatedCalls = mutableListOf<String>()

    override fun createApplication(): ApplicationNativeImpl<*> {
        delegatedCalls.add("createApplication")
        throw UnsupportedOperationException("w13-delegated:createApplication")
    }

    override fun createWindow(): WindowNativeImpl<*> {
        delegatedCalls.add("createWindow")
        throw UnsupportedOperationException("w13-delegated:createWindow")
    }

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

    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl {
        delegatedCalls.add("createFileBrowserDialog")
        throw UnsupportedOperationException("w13-delegated:createFileBrowserDialog")
    }

    override fun createStandardDialogs(): StandardDialogsNativeImpl {
        delegatedCalls.add("createStandardDialogs")
        throw UnsupportedOperationException("w13-delegated:createStandardDialogs")
    }

    override fun createLazyList() = delegate.createLazyList()
    override fun createLazyGrid() = delegate.createLazyGrid()
    override fun createTreeView() = delegate.createTreeView()

    override fun createPermissionManager(): PermissionManagerNativeImpl {
        delegatedCalls.add("createPermissionManager")
        throw UnsupportedOperationException("w13-delegated:createPermissionManager")
    }

    override fun createSystemTray(): SystemTrayNativeImpl {
        delegatedCalls.add("createSystemTray")
        throw UnsupportedOperationException("w13-delegated:createSystemTray")
    }

    override fun createScreenWakeLock(): ScreenWakeLockNativeImpl {
        delegatedCalls.add("createScreenWakeLock")
        throw UnsupportedOperationException("w13-delegated:createScreenWakeLock")
    }

    override fun createClipboardService(): ClipboardService {
        delegatedCalls.add("createClipboardService")
        throw UnsupportedOperationException("w13-delegated:createClipboardService")
    }

    override fun createNetworkMonitor(): NetworkMonitorNativeImpl {
        delegatedCalls.add("createNetworkMonitor")
        throw UnsupportedOperationException("w13-delegated:createNetworkMonitor")
    }
}

private class W13DefaultAlienStub(
    override val renderSession: AlienRenderSession? = null,
    private val sheets: MutableList<PrecompiledStyleSheet> = mutableListOf()
) : IAlien {
    var repaintCount: Int = 0
    var lastRepaintDelta: Float = -1f

    override var insertApplicationStyleSheets: Int = 1
    override var themeMode: ThemeMode? = null

    override fun addThemeModeListener(listener: (ThemeMode?) -> Unit): Disposable = object : Disposable {
        override var isDisposed: Boolean = false
        override fun dispose() {
            isDisposed = true
        }
    }

    override fun removeThemeModeListener(listener: (ThemeMode?) -> Unit) {}
    override fun addStyleSheet(styleSheetPath: String) {}
    override fun addStyleSheet(styleSheetResourceId: ResourceID) {}
    override fun addStyleSheet(styleSheet: PrecompiledStyleSheet) {
        sheets.add(styleSheet)
    }

    override fun addStyleSheet(styleSheet: CssStyleSheet) {
        sheets.add(AlienPrecompiledBootstrapStyleSheet.wrapCssStyleSheet(styleSheet, "w13", "w13.css"))
    }

    override fun removeStyleSheet(styleSheetPath: String): Boolean = false
    override fun removeStyleSheet(styleSheetResourceId: ResourceID): Boolean = false
    override fun removeStyleSheet(styleSheet: PrecompiledStyleSheet): Boolean = sheets.remove(styleSheet)
    override fun removeStyleSheet(styleSheet: CssStyleSheet): Boolean = false
    override fun hasStyleSheet(styleSheetPath: String): Boolean = false
    override fun hasStyleSheet(styleSheetResourceId: ResourceID): Boolean =
        styleSheetResourceId == IAlien.BOOTSTRAP_STYLE_SHEET_ID &&
            sheets.any { it === AlienPrecompiledBootstrapStyleSheet }

    override fun hasStyleSheet(styleSheet: PrecompiledStyleSheet): Boolean = sheets.contains(styleSheet)
    override fun getStyleSheets(): List<PrecompiledStyleSheet> = sheets.toList()
    override fun getStyleSheetPaths(): List<String> = emptyList()
    override fun getOrCreateRenderSession(): AlienRenderSession? = renderSession
    override fun resizeAlienViewport(width: Int, height: Int) {}
    override fun repaintAlien(deltaMs: Float) {
        repaintCount++
        lastRepaintDelta = deltaMs
    }

    override fun <T : NativeImpl<*>> registerAlienComponentImpl(
        componentClass: KClass<*>,
        creator: (AbstractComponent) -> T
    ) {}
}

@JestSuite
val wave13AlienCssAndRepaintSuite: JestSuiteNode = jestSuite("Wave13AlienCssAndRepaint") {

    test("covers IAlien DefaultImpls, AlienFactory host delegations, AlienRenderSession buffer resize, and AlienImplProvider session fallback") {
        val host = W13DelegatingHostFactory()
        val alienFactory = AlienFactory(hostFactory = host)

        val cssSheet = CssStyleSheet.parse(".w13-box { color: #112233; }")
        val concreteStub = W13DefaultAlienStub(
            sheets = mutableListOf(AlienPrecompiledBootstrapStyleSheet)
        )
        val stub: IAlien = concreteStub
        expect(stub.isAlienModeActive).toBe(!AlienExtension.platformBridge.isWebPassThrough)
        expect(stub.alienSession).toBeNull()
        expect(stub.isBootstrapStyleSheetEnabled).toBe(true)
        expect(stub.hasStyleSheet(cssSheet)).toBe(false)
        stub.addStyleSheet(cssSheet)
        expect(stub.hasStyleSheet(cssSheet)).toBe(true)
        stub.requestAlienRepaint()
        expect(concreteStub.repaintCount).toBe(1)
        expect(concreteStub.lastRepaintDelta).toEqual(16.67f)

        // AlienFactory hostFactory delegations
        val checks: List<Pair<String, () -> Any?>> = listOf(
            "createApplication" to { alienFactory.createApplication() },
            "createWindow" to { alienFactory.createWindow() },
            "createFileBrowserDialog" to { alienFactory.createFileBrowserDialog() },
            "createStandardDialogs" to { alienFactory.createStandardDialogs() },
            "createPermissionManager" to { alienFactory.createPermissionManager() },
            "createSystemTray" to { alienFactory.createSystemTray() },
            "createScreenWakeLock" to { alienFactory.createScreenWakeLock() },
            "createClipboardService" to { alienFactory.createClipboardService() },
            "createNetworkMonitor" to { alienFactory.createNetworkMonitor() }
        )
        for ((name, fn) in checks) {
            var caughtMsg: String? = null
            try {
                fn()
            } catch (e: UnsupportedOperationException) {
                caughtMsg = e.message
            }
            expect(caughtMsg).toEqual("w13-delegated:$name")
        }
        expect(host.delegatedCalls).toEqual(checks.map { it.first })

        // AlienRenderSession offscreenBuffer resize recovery & renderFrameToBuffer default arg
        val session = AlienRenderSession(hostFactory = host, initialWidth = 140, initialHeight = 100, offscreenOnly = true)
        session.canvas2D.getContext().resizeSurface(50, 40)
        val resizedBuf = session.offscreenBuffer
        expect(resizedBuf.width).toBe(140)
        expect(resizedBuf.height).toBe(100)
        val defaultFrameBuf = session.renderFrameToBuffer()
        expect(defaultFrameBuf.width).toBe(140)

        // AlienImplProvider sessionProvider fallback & applyStyleSheet(cssContent) default sourcePath
        val prevFactory = GenericUI.activeFactory
        try {
            GenericUI.initialize(host, "W13AlienProviderApp")
            val alienContainer = AlienContainer().apply {
                addChild(Container())
            }
            val provider = AlienImplProvider(alienContainer)
            var superCssApplied = false
            provider.applyStyleSheet(".w13-inline { background-color: #224466; }") { _, _ ->
                superCssApplied = true
            }
            expect(superCssApplied).toBe(true)
            provider.createNativeImpl(host) { host.createContainer("container") }
            expect(provider.renderSession != null).toBe(true)
            provider.resizeAlienViewport(240, 180)
            expect(provider.renderSession?.viewportWidth).toBe(240)
            provider.repaintAlien()

            // Also cover parentFactory is AlienFactory && parentFactory.session != null branch
            val sessionFactory = AlienFactory(hostFactory = host, session = session)
            GenericUI.initialize(sessionFactory, "W13AlienSessionFactory")
            val nestedProvider = AlienImplProvider(AlienContainer())
            expect(nestedProvider.getOrCreateRenderSession() === session).toBe(true)
        } finally {
            GenericUI.activeFactory = prevFactory
        }
    }

    test("covers AlienRepaintManager tracePaintAt root fallbacks, offscreen-group skips, PAINT_AFTER, and stepAnimationsAndRepaint defaults") {
        val host = W13DelegatingHostFactory()

        // Non-offscreen sessions with genericui:app, genericui:fragment, darkTheme, and lightTheme roots
        for (tag in listOf("genericui:app", "genericui:fragment", "div")) {
            for (dark in listOf(false, true)) {
                val rootSession = AlienRenderSession(hostFactory = host, initialWidth = 80, initialHeight = 60, offscreenOnly = false)
                rootSession.styleSheets.clear()
                rootSession.rootNode.tagName = tag
                if (dark) {
                    rootSession.rootNode.attributes["data-bs-theme"] = "dark"
                } else {
                    rootSession.rootNode.attributes["data-bs-theme"] = "light"
                }
                val rootTrace = rootSession.repaintManager.tracePaintAt(rootSession, 10, 10)
                expect(rootTrace.contains("pt=(10,10)")).toBe(true)
            }
        }

        // Direct node with ::after pseudo-element + offscreen group containing ::after & hidden/zeroClip/invisible/non-intersecting children
        val session = AlienRenderSession(hostFactory = host, initialWidth = 220, initialHeight = 160, offscreenOnly = true)
        session.styleSheets.clear()
        val rm = session.repaintManager

        val directWithAfter = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(10),
                top = CssLength.px(10),
                width = CssLength.px(60),
                height = CssLength.px(40),
                backgroundColor = RgbaColor(40, 80, 160, 255),
                afterStyle = ComputedStyle(
                    content = CssContentValue.Text("A"),
                    position = CssPosition.ABSOLUTE,
                    right = CssLength.px(0),
                    top = CssLength.px(0),
                    width = CssLength.px(20),
                    height = CssLength.px(40),
                    backgroundColor = RgbaColor(240, 200, 40, 255),
                    textColor = RgbaColor.BLACK
                )
            )
        }

        val invisibleChild = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(5),
                top = CssLength.px(5),
                width = CssLength.px(40),
                height = CssLength.px(40),
                backgroundColor = RgbaColor.RED
            )
        }
        val zeroClipChild = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(5),
                top = CssLength.px(5),
                width = CssLength.px(40),
                height = CssLength.px(40),
                backgroundColor = RgbaColor.GREEN
            )
        }
        val clippedInnerChild = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(10),
                top = CssLength.px(10),
                width = CssLength.px(40),
                height = CssLength.px(40),
                backgroundColor = RgbaColor.WHITE
            )
        }
        val clipContainer = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(0),
                top = CssLength.px(0),
                width = CssLength.px(5),
                height = CssLength.px(5),
                overflow = OverflowBehavior.HIDDEN,
                overflowX = OverflowBehavior.HIDDEN,
                overflowY = OverflowBehavior.HIDDEN
            )
            addChild(clippedInnerChild)
        }
        val offscreenGroup = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(80),
                top = CssLength.px(10),
                width = CssLength.px(120),
                height = CssLength.px(100),
                opacity = 0.7f,
                filter = CssFilter(blur = CssLength.px(1)),
                backgroundColor = RgbaColor(120, 40, 90, 255),
                afterStyle = ComputedStyle(
                    content = CssContentValue.Text("G"),
                    position = CssPosition.ABSOLUTE,
                    left = CssLength.px(0),
                    top = CssLength.px(0),
                    width = CssLength.px(100),
                    height = CssLength.px(80),
                    backgroundColor = RgbaColor(20, 220, 180, 255)
                )
            )
            addChild(invisibleChild)
            addChild(zeroClipChild)
            addChild(AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    position = CssPosition.ABSOLUTE,
                    left = CssLength.px(5),
                    top = CssLength.px(5),
                    width = CssLength.px(40),
                    height = CssLength.px(40),
                    visibility = CssVisibility.HIDDEN,
                    backgroundColor = RgbaColor.BLUE
                )
            })
            addChild(clipContainer)
        }

        session.rootNode.addChild(directWithAfter)
        session.rootNode.addChild(offscreenGroup)
        session.requestLayoutAndRepaint()
        rm.stepAnimationsAndRepaint(session)

        // Flip invisible & zero-clip AFTER layout so both have laid-out bounds covering (95, 25),
        // and position clippedInnerChild at (90, 20, 40, 40) outside clipContainer (80, 10, 5, 5) for skip:rectNoIntersect.
        invisibleChild.visible = false
        zeroClipChild.suppressVisualPaintForZeroClip = true
        clipContainer.bounds = Rect(80, 10, 5, 5)
        clippedInnerChild.bounds = Rect(90, 20, 40, 40)
        clippedInnerChild.suppressVisualPaintForZeroClip = false

        val directAfterTrace = rm.tracePaintAt(session, 60, 25)
        expect(directAfterTrace.contains("PAINT_AFTER")).toBe(true)

        val groupTrace = rm.tracePaintAt(session, 95, 25)
        expect(groupTrace.contains("skip:notVisible")).toBe(true)
        expect(groupTrace.contains("skip:zeroClip")).toBe(true)
        expect(groupTrace.contains("skip:styleInvisible")).toBe(true)
        expect(groupTrace.contains("skip:childClipEmpty")).toBe(true)
        expect(groupTrace.contains("PAINT_AFTER")).toBe(true)

        session.rootNode.bounds = Rect(0, 0, 10, 10)
        val rootNoIntersectTrace = rm.tracePaintAt(session, 95, 25)
        expect(rootNoIntersectTrace.contains("skip:rectNoIntersect")).toBe(true)
    }

    test("covers AlienBootstrapPainter partial straight borders, absolute pseudo defaults, text decoration/clip/ellipsis, crisp shadows, and AlienCssStyleResolver calc") {
        val host = W13DelegatingHostFactory()
        val session = AlienRenderSession(hostFactory = host, initialWidth = 280, initialHeight = 200, offscreenOnly = true)
        session.styleSheets.clear()
        val ctx = DefaultCpuContext2DBackend(DefaultCpuImageBuffer(280, 200))

        // Uniform partial border on straight corners starting at index 1 (right + bottom)
        AlienBootstrapPainter.paintBoxSurface(
            ctx,
            Rect(10, 10, 60, 40),
            AlienResolvedVisualStyle(
                backgroundColor = RgbaColor(30, 30, 40, 255),
                borderRightWidthPx = 2f,
                borderBottomWidthPx = 2f,
                borderRightColor = RgbaColor.RED,
                borderBottomColor = RgbaColor.RED
            )
        )
        // Non-uniform partial border on straight corners (top + bottom different colors/widths)
        AlienBootstrapPainter.paintBoxSurface(
            ctx,
            Rect(80, 10, 60, 40),
            AlienResolvedVisualStyle(
                backgroundColor = RgbaColor(30, 30, 40, 255),
                borderTopWidthPx = 2f,
                borderBottomWidthPx = 4f,
                borderTopColor = RgbaColor.GREEN,
                borderBottomColor = RgbaColor.BLUE
            )
        )
        // Empty-stop LinearGradient fallback & crisp (0px blur) outset + inset box shadows & fill backgroundSize
        val tinyImg = ImageBuffer(2, 2, PixelFormat.RGBA_8888).apply {
            setPixel(0, 0, RgbaColor.RED)
            setPixel(1, 0, RgbaColor.GREEN)
            setPixel(0, 1, RgbaColor.BLUE)
            setPixel(1, 1, RgbaColor.WHITE)
        }
        AlienBootstrapPainter.paintBoxSurface(
            ctx,
            Rect(150, 10, 80, 40),
            AlienResolvedVisualStyle(
                backgroundColor = RgbaColor(60, 80, 100, 255),
                backgroundGradient = LinearGradient(45f, emptyList()),
                backgroundImage = CssBackgroundImage.fromImageBuffer(tinyImg),
                backgroundSize = "fill",
                boxShadowList = CssShadowList.of(
                    CssShadow.px(3f, 3f, 0f, 1f, RgbaColor(0, 0, 0, 128), inset = false),
                    CssShadow.px(1f, 1f, 0f, 0f, RgbaColor(255, 255, 255, 100), inset = true)
                )
            )
        )

        // Absolute pseudo-elements without left/right/top/bottom
        AlienBootstrapPainter.paintPseudoElementBox(
            ctx,
            Rect(10, 60, 100, 30),
            AlienResolvedVisualStyle(
                content = "B",
                position = "absolute",
                widthCss = "16px",
                heightCss = "14px",
                backgroundColor = RgbaColor.RED
            ),
            isAfter = false
        )
        AlienBootstrapPainter.paintPseudoElementBox(
            ctx,
            Rect(10, 60, 100, 30),
            AlienResolvedVisualStyle(
                content = "A",
                position = "absolute",
                widthCss = "16px",
                heightCss = "14px",
                backgroundColor = RgbaColor.BLUE
            ),
            isAfter = true
        )

        // Text with line-through, overline, none, maxLines truncation, and narrow ellipsis boundary
        AlienBootstrapPainter.paintText(
            ctx,
            "line1\nline2\nline3",
            Rect(10, 100, 120, 60),
            AlienResolvedVisualStyle(
                textColor = RgbaColor.WHITE,
                textDecoration = CssTextDecoration.UNDERLINE
            ),
            maxLines = 2
        )
        AlienBootstrapPainter.paintText(
            ctx,
            "ABCDEFGHIJKLMNOP",
            Rect(140, 100, 16, 24),
            AlienResolvedVisualStyle(
                textColor = RgbaColor.WHITE,
                textOverflow = "ellipsis",
                whiteSpace = "nowrap",
                textDecoration = CssTextDecoration.NONE
            ),
            maxLines = 1
        )

        // AlienCssStyleResolver unitless calc expression returning null (division by zero)
        val divZeroExpr = CalcExpression.BinaryOp(
            op = CalcOperator.DIVIDE,
            left = CalcExpression.Literal(CssLength(2f, CssUnit.NUMBER)),
            right = CalcExpression.Literal(CssLength(0f, CssUnit.NUMBER))
        )
        val calcNode = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                lineHeight = CssLength.calc(divZeroExpr)
            )
        }
        session.rootNode.addChild(calcNode)
        val resolvedCalc = AlienCssStyleResolver.resolve(calcNode)
        expect(resolvedCalc.lineHeightMultiplier).toBeNull()
        expect(resolvedCalc.lineHeightPx).toBeNull()
    }
}
