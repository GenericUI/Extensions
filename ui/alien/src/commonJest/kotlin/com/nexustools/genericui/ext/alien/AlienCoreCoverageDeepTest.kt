package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.bootstrap.*
import com.nexustools.genericui.enums.css.*
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuContext2DBackend
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuImageBuffer
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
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
import com.nexustools.genericui.style.css.*
import com.nexustools.genericui.style.mapper.BootstrapStyleSnapshot
import com.nexustools.genericui.style.transition.CssTimingFunction
import com.nexustools.genericui.style.transition.CssTransitionSpec
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class CoreCoverageHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "core-coverage-host"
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

private class TestNonAlienUnderlayImpl(
    private val initialBounds: Rect = Rect(0, 0, 80, 60)
) : NativeImpl<Any> {
    override val nativeWidget: Any = Any()
    override val componentClassPrefix: String = "test-underlay"
    private var classStr: String = ""
    private var visible = true
    private var enabled = true
    private var tooltip: String? = null
    override val isDisposed: Boolean = false
    override fun setClass(className: String) { classStr = className }
    override fun getClass(): String = classStr
    override fun addClass(className: String) { classStr = "$classStr $className".trim() }
    override fun removeClass(className: String) {}
    override fun hasClass(className: String): Boolean = className in getClasses()
    override fun setVisible(visible: Boolean) { this.visible = visible }
    override fun isVisible(): Boolean = visible
    override fun setEnabled(enabled: Boolean) { this.enabled = enabled }
    override fun isEnabled(): Boolean = enabled
    override fun setTooltipText(tooltip: String?) { this.tooltip = tooltip }
    override fun getTooltipText(): String? = tooltip
    override fun getBounds(): Rect = initialBounds
    override fun applyComputedStyle(style: ComputedStyle) {}
    override fun setOnClick(listener: (() -> Unit)?) {}
    override fun setOnDoubleClick(listener: (() -> Unit)?) {}
    override fun setOnContextMenu(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerDown(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerMove(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerUp(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnWheel(listener: ((WheelEvent) -> Unit)?) {}
    override fun setOnKeyDown(listener: ((KeyEvent) -> Unit)?) {}
    override fun setOnKeyUp(listener: ((KeyEvent) -> Unit)?) {}
    override fun dispose() {}
}

@JestSuite
val alienCoreCoverageDeepSuite: JestSuiteNode = jestSuite("AlienCoreCoverageDeepTest") {

    beforeEach {
        AlienExtension.useSystemCanvasRenderer()
        GenericUI.initialize(CoreCoverageHostFactory(), "AlienCoreCoverageDeepTest")
    }

    it("AlienTransitionAnimator covers all transitionable properties, keyframes directions/fill modes, and lerp helpers") {
        val anim = AlienTransitionAnimator()
        expect(anim.hasConfiguredTransitions).toBe(false)
        expect(anim.isAnimating).toBe(false)

        val cssSheet = CssStyleSheet.parse(
            """
            @keyframes pulse {
                from { opacity: 0.2; background-color: #ff0000; color: #000000; border-color: #111111; border-radius: 2px; font-size: 12px; transform: translate(0px, 0px); }
                50% { opacity: 0.6; }
                to { opacity: 1.0; background-color: #0000ff; color: #ffffff; border-color: #eeeeee; border-radius: 10px; font-size: 20px; transform: translate(20px, 10px); }
            }
            """.trimIndent()
        )
        val wrapped = AlienPrecompiledBootstrapStyleSheet.wrapCssStyleSheet(cssSheet, "anim-test")

        for (dir in CssAnimationDirection.entries) {
            for (fill in CssAnimationFillMode.entries) {
                anim.configureKeyframeAnimations(
                    listOf(
                        CssAnimationSpec(
                            name = "pulse",
                            duration = CssLength.ms(200f),
                            delay = CssLength.ms(20f),
                            iterationCount = CssIterationCount.Finite(2f),
                            direction = dir,
                            fillMode = fill
                        )
                    ),
                    listOf(wrapped)
                )
                anim.step(10f, hasContinuousAnimation = true) // during delay (BACKWARDS/BOTH)
                anim.resolveVisualStyleForFrame(AlienResolvedVisualStyle())
                anim.step(100f) // active mid-frame
                anim.resolveVisualStyleForFrame(AlienResolvedVisualStyle())
                anim.step(400f) // completed (FORWARDS/BOTH)
                anim.resolveVisualStyleForFrame(AlienResolvedVisualStyle())
            }
        }
        // Infinite + zero-duration + clear
        anim.configureKeyframeAnimations(
            listOf(
                CssAnimationSpec(name = "pulse", duration = CssLength.ms(100f), iterationCount = CssIterationCount.Infinite),
                CssAnimationSpec(name = "pulse", duration = CssLength.ms(0f))
            ),
            listOf(wrapped)
        )
        anim.step(50f, hasContinuousAnimation = true)
        expect(anim.continuousAnimationPhaseRad > 0f).toBe(true)
        anim.configureKeyframeAnimations(emptyList(), listOf(wrapped))

        // Transitionable properties across all branches
        val allSpec = listOf(
            CssTransitionSpec(CssTransitionProperty.All, CssLength.ms(100f), CssTimingFunction.LINEAR)
        )
        anim.configureTransitions(allSpec)
        expect(anim.hasConfiguredTransitions).toBe(true)

        var completed = false
        anim.startTransition("custom", allSpec[0]) { completed = true }

        val s1 = AlienResolvedVisualStyle(
            backgroundColor = RgbaColor.RED,
            textColor = RgbaColor.BLACK,
            borderColor = RgbaColor.BLUE,
            accentColor = RgbaColor.GREEN,
            borderWidthPx = 1f,
            borderRadiusPx = 2f,
            borderRadiusPercent = 10f,
            cornerRadii = CssCornerRadii.px(2, 2, 2, 2),
            opacity = 0.3f,
            transform = CssTransform.parse("translate(0px, 0px)") ?: CssTransform.IDENTITY,
            focusRingSpreadPx = 1f,
            boxShadowList = CssShadowList.of(CssShadow.px(1f, 1f, 2f, 0f, RgbaColor.BLACK, inset = false)),
            textShadow = CssShadow.px(1f, 1f, 2f, 0f, RgbaColor.BLACK),
            fontSizePx = 12f,
            fontWeight = 400,
            lineHeightPx = 16f,
            letterSpacingPx = 0f,
            padding = EdgeInsets(2, 2, 2, 2),
            margin = EdgeInsets(1, 1, 1, 1),
            gapPx = 4f,
            rowGapPx = 4f,
            columnGapPx = 4f,
            flexGrow = 0f,
            flexShrink = 1f,
            widthCss = "100px",
            heightCss = "50px",
            minWidthCss = "20px",
            minHeightCss = "10px",
            maxWidthCss = "200px",
            maxHeightCss = "100px",
            leftCss = "0px",
            topCss = "0px",
            rightCss = "10px",
            bottomCss = "10px",
            filter = CssFilter.parse("blur(0px) opacity(0.5)"),
            backdropFilter = CssFilter.parse("blur(0px)")
        )
        val s2 = AlienResolvedVisualStyle(
            backgroundColor = RgbaColor.BLUE,
            textColor = RgbaColor.WHITE,
            borderColor = RgbaColor.RED,
            accentColor = RgbaColor.GOLD,
            borderWidthPx = 4f,
            borderRadiusPx = 12f,
            borderRadiusPercent = 50f,
            cornerRadii = CssCornerRadii.px(8, 8, 8, 8),
            opacity = 1.0f,
            transform = CssTransform.parse("translate(20px, 10px)") ?: CssTransform.IDENTITY,
            focusRingSpreadPx = 5f,
            boxShadowList = CssShadowList.of(CssShadow.px(4f, 4f, 8f, 2f, RgbaColor.WHITE, inset = true)),
            textShadow = CssShadow.px(3f, 3f, 6f, 0f, RgbaColor.RED),
            fontSizePx = 24f,
            fontWeight = 700,
            lineHeightPx = 32f,
            letterSpacingPx = 2f,
            padding = EdgeInsets(10, 10, 10, 10),
            margin = EdgeInsets(8, 8, 8, 8),
            gapPx = 12f,
            rowGapPx = 12f,
            columnGapPx = 12f,
            flexGrow = 2f,
            flexShrink = 0f,
            widthCss = "200px",
            heightCss = "100px",
            minWidthCss = "40px",
            minHeightCss = "20px",
            maxWidthCss = "400px",
            maxHeightCss = "200px",
            leftCss = "20px",
            topCss = "20px",
            rightCss = "30px",
            bottomCss = "30px",
            filter = CssFilter.parse("blur(4px) opacity(1.0)"),
            backdropFilter = CssFilter.parse("blur(6px)")
        )

        anim.resolveVisualStyleForFrame(s1)
        anim.resolveVisualStyleForFrame(s2, enableDefaultBootstrapHoverTransition = false)
        expect(anim.isAnimating).toBe(true)
        anim.step(50f)
        val mid = anim.resolveVisualStyleForFrame(s2, enableDefaultBootstrapHoverTransition = false)
        expect(mid.fontSizePx > 12f && mid.fontSizePx < 24f).toBe(true)
        expect(mid.widthCss != null).toBe(true)
        anim.step(100f)
        expect(completed).toBe(true)
        expect(AlienTransitionAnimator.lerpCssDimensionString("auto", "100px", 0.5f)).toEqual("100px")
        expect(AlienTransitionAnimator.lerpShadowList(null, null, 0.5f)).toBeNull()
        expect(AlienTransitionAnimator.lerpShadow(null, null, 0.5f)).toBeNull()
    }

    it("AlienPrecompiledBootstrapStyleSheet, AlienBootstrapThemeTokens, and AlienCssStyleResolver cover cascade, themes, and units") {
        // Theme tokens across all enum entries
        for (bt in BootstrapType.entries) {
            AlienBootstrapThemeTokens.baseColorForType(bt)
            AlienBootstrapThemeTokens.hoverColorForType(bt)
            AlienBootstrapThemeTokens.activeColorForType(bt)
            AlienBootstrapThemeTokens.foregroundColorForType(bt)
            AlienBootstrapThemeTokens.focusRingColorForType(bt)
        }
        for (bs in BootstrapSize.entries) {
            AlienBootstrapThemeTokens.buttonPaddingForSize(bs)
            AlienBootstrapThemeTokens.fontSizeForSize(bs)
        }

        // Precompiled stylesheet resolution helpers
        val bsId = AlienPrecompiledBootstrapStyleSheet.RESOURCE_ID
        expect(AlienPrecompiledBootstrapStyleSheet.resolveSheetByResourceId(bsId) === AlienPrecompiledBootstrapStyleSheet).toBe(true)
        expect(AlienPrecompiledBootstrapStyleSheet.resolveSheetByPath("bootstrap.scss") === AlienPrecompiledBootstrapStyleSheet).toBe(true)
        expect(AlienPrecompiledBootstrapStyleSheet.matchesPath(AlienPrecompiledBootstrapStyleSheet, "styles/bootstrap.css")).toBe(true)
        expect(AlienPrecompiledBootstrapStyleSheet.matchesPath(AlienPrecompiledBootstrapStyleSheet, "")).toBe(false)
        expect(AlienPrecompiledBootstrapStyleSheet.matchesResourceId(AlienPrecompiledBootstrapStyleSheet, bsId)).toBe(true)
        val otherId = ResourceID(0x7e0c0001, ResourceType.STYLE, "other", "styles/other.css")
        AlienPrecompiledBootstrapStyleSheet.resolveSheetByResourceId(otherId)
        AlienPrecompiledBootstrapStyleSheet.resolveSheetByPath("styles/other.css")
        AlienPrecompiledBootstrapStyleSheet.matchesResourceId(AlienPrecompiledBootstrapStyleSheet, otherId)

        val parentNode = AlienWidgetNode(tagName = "div").apply {
            attributes["id"] = "parent-box"
            styleSnapshot = styleSnapshot.copy(customClasses = linkedSetOf("card"))
        }
        val alertNode = AlienWidgetNode(tagName = "div", componentClassPrefix = "alert").apply {
            parent = parentNode
            styleSnapshot = styleSnapshot.copy(customClasses = linkedSetOf("gap-3"))
        }
        val badgeNode = AlienWidgetNode(tagName = "span", componentClassPrefix = "badge").apply {
            parent = parentNode
        }
        expect("alert-primary" in AlienPrecompiledBootstrapStyleSheet.collectBootstrapClassesForNode(alertNode)).toBe(true)
        expect("bg-secondary" in AlienPrecompiledBootstrapStyleSheet.collectBootstrapClassesForNode(badgeNode)).toBe(true)
        badgeNode.styleSnapshot = badgeNode.styleSnapshot.copy(type = BootstrapType.SUCCESS)
        expect("bg-success" in AlienPrecompiledBootstrapStyleSheet.collectBootstrapClassesForNode(badgeNode)).toBe(true)
        AlienPrecompiledBootstrapStyleSheet.resolveForNode(alertNode, darkTheme = true)

        // AlienCssStyleResolver across button states, card, alert, form-control, navbar, dark/light, inline !important
        val session = AlienRenderSession(hostFactory = CoreCoverageHostFactory(), initialWidth = 800, initialHeight = 600, offscreenOnly = true)
        val sheetA = AlienPrecompiledBootstrapStyleSheet.wrapCssStyleSheet(
            CssStyleSheet.parse(".custom-box { font-size: 16px !important; letter-spacing: 2px; text-decoration: underline; }")
        )
        session.styleSheets.clear()
        session.styleSheets.addAll(listOf(sheetA, AlienPrecompiledBootstrapStyleSheet))
        session.insertApplicationStyleSheets = 1

        val btn = AlienWidgetNode(tagName = "button", componentClassPrefix = "btn", session = session).apply {
            parent = session.rootNode
            styleSnapshot = BootstrapStyleSnapshot(
                componentPrefix = "btn",
                type = BootstrapType.PRIMARY,
                size = BootstrapSize.LARGE,
                outline = true,
                shadow = ShadowElevation.SMALL,
                textAlignment = TextAlignment.JUSTIFY
            )
        }
        session.rootNode.addChild(btn)
        for (dark in listOf(false, true)) {
            session.themeMode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT
            btn.hoveredState = false; btn.activePressedState = false
            btn.resolveVisualStyle()
            btn.hoveredState = true; btn.activePressedState = false
            btn.resolveVisualStyle()
            btn.activePressedState = true
            btn.resolveVisualStyle()
            btn.styleSnapshot = btn.styleSnapshot.copy(outline = false, shadow = ShadowElevation.LARGE)
            btn.resolveVisualStyle()
        }

        val navNode = AlienWidgetNode(tagName = "nav", componentClassPrefix = "navbar", session = session).apply {
            parent = session.rootNode
            styleSnapshot = styleSnapshot.copy(customClasses = linkedSetOf("d-none", "d-md-flex"))
            attributes["data-tree-indent-px"] = "24"
            attributes["data-label"] = "Nav"
        }
        val inputNode = AlienWidgetNode(tagName = "input", componentClassPrefix = "form-control", session = session).apply {
            parent = session.rootNode
            focusedState = true
        }
        val cardNode = AlienWidgetNode(tagName = "div", componentClassPrefix = "card", session = session).apply {
            parent = session.rootNode
            authorComputedStyle = ComputedStyle(
                padding = CssEdgeLengths(CssLength.percent(5f), CssLength.px(4), CssLength.percent(5f), CssLength.px(8)),
                margin = CssEdgeLengths(CssLength.AUTO, CssLength.AUTO, CssLength.AUTO, CssLength.AUTO),
                marginTop = CssLength.percent(2f),
                marginRight = CssLength.percent(3f),
                marginBottom = CssLength.percent(4f),
                marginLeft = CssLength.percent(5f),
                paddingTop = CssLength.percent(1f),
                paddingRight = CssLength.percent(2f),
                paddingBottom = CssLength.percent(3f),
                paddingLeft = CssLength.percent(4f),
                content = CssContentValue.Attr("data-label")
            )
            inlineComponentStyle = ComponentStyle().apply {
                fontSize = CssLength.px(18)
                fontWeightNumeric = 600
                fontStyle = CssFontStyle.ITALIC
                lineHeight = CssLength.px(24)
                letterSpacing = CssLength.px(1)
                textDecoration = CssTextDecoration.LINE_THROUGH
                textTransform = TextTransform.UPPERCASE
                borderRadius = CssCornerRadii.px(6, 6, 6, 6)
            }
        }
        session.rootNode.addChild(navNode)
        session.rootNode.addChild(inputNode)
        session.rootNode.addChild(cardNode)

        session.themeMode = ThemeMode.DARK
        expect(navNode.resolveVisualStyle().padding.left >= 24).toBe(true)
        expect(inputNode.resolveVisualStyle().borderWidthPx).toEqual(1f)
        val cardResolved = cardNode.resolveVisualStyle()
        expect(cardResolved.italic).toBe(true)
        expect(cardResolved.fontWeight).toEqual(600)
        expect(AlienCssStyleResolver.resolveResponsiveBootstrapDisplay(setOf("d-none", "d-md-flex"), 800)).toEqual("flex")
        expect(AlienCssStyleResolver.resolveResponsiveBootstrapDisplay(setOf("d-none", "d-md-flex"), 400)).toEqual("none")
        expect(AlienCssStyleResolver.parseLengthPx("calc(10px + 20px)", 16f, 100f)).toEqual(30f)
    }

    it("AlienEventDispatcher and AlienScrollbarPainter handle underlay slots, scrollbars, double click, and key up") {
        val session = AlienRenderSession(hostFactory = CoreCoverageHostFactory(), initialWidth = 300, initialHeight = 200, offscreenOnly = true)
        val scrollBox = AlienWidgetNode(tagName = "div", session = session).apply {
            bounds = Rect(0, 0, 200, 120)
            viewportContentWidth = 200
            viewportContentHeight = 120
            scrollWidth = 500
            scrollHeight = 400
            computedStyle = ComputedStyle(
                width = CssLength.px(200),
                height = CssLength.px(120),
                overflowX = OverflowBehavior.AUTO,
                overflowY = OverflowBehavior.AUTO
            )
        }
        val child = AlienWidgetNode(tagName = "button", session = session).apply {
            bounds = Rect(10, 10, 500, 400)
            computedStyle = ComputedStyle(
                width = CssLength.px(500),
                height = CssLength.px(400)
            )
        }
        val underlay = AlienWidgetNode(tagName = "div", session = session).apply {
            bounds = Rect(210, 10, 80, 60)
            wrappedUnderlayNativeImpl = TestNonAlienUnderlayImpl(Rect(210, 10, 80, 60))
            underlayLayerMode = AlienExtensionLayerMode.CUT_TRANSPARENT_HOLE
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(210),
                top = CssLength.px(10),
                width = CssLength.px(80),
                height = CssLength.px(60)
            )
        }
        scrollBox.addChild(child)
        session.rootNode.bounds = Rect(0, 0, 300, 200)
        session.rootNode.addChild(scrollBox)
        session.rootNode.addChild(underlay)

        var underlayMoves = 0; var underlayDowns = 0; var underlayUps = 0; var underlayClicks = 0; var underlayCtx = 0; var underlayWheel = 0
        underlay.onPointerMove = { underlayMoves++ }
        underlay.onPointerDown = { underlayDowns++ }
        underlay.onPointerUp = { underlayUps++ }
        underlay.onClick = { underlayClicks++ }
        underlay.onContextMenu = { underlayCtx++ }
        underlay.onWheel = { underlayWheel++ }

        var childDblClicks = 0; var keyUps = 0; var ctxMenus = 0
        child.onDoubleClick = { childDblClicks++ }
        child.onKeyUp = { keyUps++ }
        scrollBox.onContextMenu = { ctxMenus++ }

        val disp = session.eventDispatcher
        expect(disp.findUncoveredUnderlaySlotAt(220f, 20f) === underlay).toBe(true)
        disp.dispatchPointerMove(PointerEvent(220f, 20f))
        disp.dispatchPointerDown(PointerEvent(220f, 20f))
        disp.dispatchPointerUp(PointerEvent(220f, 20f))
        disp.dispatchContextMenu(PointerEvent(220f, 20f))
        disp.dispatchWheel(WheelEvent(220f, 20f, 0f, 20f))
        expect(underlayMoves).toEqual(1)
        expect(underlayDowns).toEqual(1)
        expect(underlayUps).toEqual(1)
        expect(underlayClicks).toEqual(1)
        expect(underlayCtx).toEqual(1)
        expect(underlayWheel).toEqual(1)

        // Child double click, context menu bubble, wheel scroll on scrollBox, keyDown/keyUp
        disp.dispatchPointerDown(PointerEvent(20f, 20f))
        disp.dispatchPointerUp(PointerEvent(20f, 20f, clickCount = 2))
        expect(childDblClicks).toEqual(1)
        disp.dispatchContextMenu(PointerEvent(20f, 20f))
        expect(ctxMenus).toEqual(1)
        disp.dispatchWheel(WheelEvent(20f, 20f, deltaX = 15f, deltaY = 30f))
        expect(scrollBox.scrollOffsetY > 0).toBe(true)
        expect(scrollBox.scrollOffsetX > 0).toBe(true)

        disp.syncProgrammaticFocus(child, true)
        disp.dispatchKeyUp(KeyEvent("Enter", keyCode = 13))
        expect(keyUps).toEqual(1)
        disp.syncProgrammaticFocus(scrollBox, true)
        disp.syncProgrammaticFocus(scrollBox, false)

        // Scrollbar hitTest + track click + thumb drag (vertical & horizontal)
        session.themeMode = ThemeMode.DARK
        val sbStyle = scrollBox.resolveVisualStyle().copy(cornerRadii = CssCornerRadii.px(4, 4, 4, 4))
        val metrics = AlienScrollbarPainter.shared.computeMetrics(scrollBox, sbStyle)
        expect(metrics.verticalBar).toBeNotNull()
        expect(metrics.horizontalBar).toBeNotNull()
        val vBar = metrics.verticalBar!!
        val hBar = metrics.horizontalBar!!

        // Track click after thumb on vertical
        disp.dispatchPointerMove(PointerEvent(vBar.thumbRect.x + 2f, vBar.thumbRect.y + 2f))
        disp.dispatchPointerDown(PointerEvent(vBar.trackRect.x + 2f, vBar.trackRect.bottom - 2f))
        // Thumb drag on vertical
        disp.dispatchPointerDown(PointerEvent(vBar.thumbRect.x + 2f, vBar.thumbRect.y + 2f))
        disp.dispatchPointerMove(PointerEvent(vBar.thumbRect.x + 2f, vBar.thumbRect.y + 20f))
        disp.dispatchPointerUp(PointerEvent(vBar.thumbRect.x + 2f, vBar.thumbRect.y + 20f))
        // Horizontal thumb drag & track click
        disp.dispatchPointerDown(PointerEvent(hBar.trackRect.right - 2f, hBar.trackRect.y + 2f))
        disp.dispatchPointerDown(PointerEvent(hBar.thumbRect.x + 2f, hBar.thumbRect.y + 2f))
        disp.dispatchPointerMove(PointerEvent(hBar.thumbRect.x + 15f, hBar.thumbRect.y + 2f))
        disp.dispatchPointerUp(PointerEvent(hBar.thumbRect.x + 15f, hBar.thumbRect.y + 2f))

        val buf = DefaultCpuImageBuffer(220, 140)
        val ctx = DefaultCpuContext2DBackend(buf)
        AlienScrollbarPainter.shared.paintScrollbars(ctx, scrollBox, sbStyle)
    }

    it("AlienRepaintManager, AlienDirtyTile, AlienUpdateRegionTracker, and Layout Solvers cover complex layout and paint paths") {
        val t1 = AlienDirtyTile(0, 0, 4, 4, ByteArray(64) { 1 })
        val t2 = AlienDirtyTile(0, 0, 4, 4, ByteArray(64) { 1 })
        expect(t1 == t2).toBe(true)
        expect(t1.hashCode()).toEqual(t2.hashCode())

        val tracker = AlienUpdateRegionTracker(coalesceThresholdPx = 4, maxRegionsBeforeFullRepaint = 2)
        tracker.drainDirtyRegions(100, 100)
        tracker.markDirty(Rect(0, 0, 10, 10))
        tracker.markDirty(Rect(5, 5, 10, 10)) // coalesce
        tracker.markDirty(Rect(30, 30, 10, 10))
        tracker.markDirty(Rect(60, 60, 10, 10)) // exceeds maxRegions -> fullRepaintPending
        expect(tracker.drainDirtyRegions(100, 100).size).toEqual(1)

        val session = AlienRenderSession(hostFactory = CoreCoverageHostFactory(), initialWidth = 400, initialHeight = 300, offscreenOnly = true)
        session.rootNode.computedStyle = ComputedStyle(
            display = CssDisplay.BLOCK,
            backgroundColor = RgbaColor.WHITE
        )

        // Positioned absolute & fixed nodes
        val absNode = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(10),
                right = CssLength.px(10),
                top = CssLength.px(10),
                bottom = CssLength.px(200),
                minWidth = CssLength.px(50),
                maxWidth = CssLength.px(300),
                minHeight = CssLength.px(20),
                maxHeight = CssLength.px(120),
                boxSizing = CssBoxSizing.CONTENT_BOX,
                padding = CssEdgeLengths.px(4),
                backgroundColor = RgbaColor(200, 220, 240, 255)
            )
        }
        val fixedNode = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(
                position = CssPosition.FIXED,
                width = CssLength.px(40),
                height = CssLength.px(20),
                transform = CssTransform.parse("translate(5px, 5px)")
            )
        }
        // Hidden / zero-scale / backdrop-filter / list-item / customPaint rounded / underlay nodes
        val listItem = AlienWidgetNode(tagName = "li").apply {
            computedStyle = ComputedStyle(
                width = CssLength.px(120),
                height = CssLength.px(24),
                backdropFilter = CssFilter.parse("blur(2px)"),
                borderRadius = CssCornerRadii.px(6, 4, 8, 2),
                beforeStyle = ComputedStyle(content = CssContentValue.Text("*"), textColor = RgbaColor.RED)
            )
            customPaint = { ctx, b, _ ->
                ctx.setFillColor(RgbaColor.GREEN)
                ctx.fillRect(b.x.toFloat(), b.y.toFloat(), b.width.toFloat(), b.height.toFloat())
            }
        }
        val skippedZeroScale = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(width = CssLength.px(20), height = CssLength.px(20), transform = CssTransform.parse("scale(0)"))
        }
        val skippedDispNone = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(display = CssDisplay.NONE, width = CssLength.px(20), height = CssLength.px(20))
        }
        val underlay = AlienWidgetNode(tagName = "div", session = session).apply {
            wrappedUnderlayNativeImpl = TestNonAlienUnderlayImpl(Rect(0, 0, 30, 20))
            underlayLayerMode = AlienExtensionLayerMode.CUT_TRANSPARENT_HOLE
            computedStyle = ComputedStyle(width = CssLength.px(30), height = CssLength.px(20), borderWidth = CssEdgeLengths.px(1), borderColor = RgbaColor.BLACK)
        }

        // Grid with alignContent, justifyContent, minmax, fit-content, auto-fit
        val grid = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                width = CssLength.px(300),
                height = CssLength.px(140),
                justifyContent = JustifyContent.AROUND,
                alignContent = CssAlignContent.SPACE_EVENLY,
                gridTemplateColumns = CssGridTrackList(
                    tracks = listOf(
                        CssGridTrackSize.MinMax(CssLength.px(40), CssLength.fr(1)),
                        CssGridTrackSize.FitContent(CssLength.px(100)),
                        CssGridTrackSize.Fixed(CssLength.MIN_CONTENT),
                        CssGridTrackSize.Fixed(CssLength.MAX_CONTENT)
                    )
                ),
                gridTemplateRows = CssGridTrackList(
                    tracks = listOf(
                        CssGridTrackSize.Fixed(CssLength.px(40)),
                        CssGridTrackSize.Fixed(CssLength.px(40))
                    )
                )
            )
        }
        repeat(4) { idx ->
            grid.addChild(AlienWidgetNode(tagName = "div").apply {
                computedStyle = ComputedStyle(width = CssLength.px(30 + idx * 5), height = CssLength.px(25), boxSizing = CssBoxSizing.CONTENT_BOX, padding = CssEdgeLengths.px(2))
            })
        }

        // Flex multi-line wrap-reverse with alignContent = SPACE_AROUND
        val flex = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.ROW_REVERSE,
                flexWrap = FlexWrap.WRAP_REVERSE,
                alignContent = CssAlignContent.SPACE_AROUND,
                width = CssLength.px(150),
                height = CssLength.px(100),
                gap = CssLength.px(4)
            )
        }
        repeat(4) {
            flex.addChild(AlienWidgetNode(tagName = "div").apply {
                computedStyle = ComputedStyle(width = CssLength.px(60), height = CssLength.px(20))
            })
        }

        // Inline formatting context with floats, clear, center text-align, vertical-align
        val inlineBox = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.px(240),
                textAlign = TextAlignment.CENTER
            )
        }
        inlineBox.addChild(AlienWidgetNode(tagName = "span").apply {
            computedStyle = ComputedStyle(display = CssDisplay.INLINE_BLOCK, floatSide = CssFloat.LEFT, width = CssLength.px(40), height = CssLength.px(20))
        })
        inlineBox.addChild(AlienWidgetNode(tagName = "span").apply {
            computedStyle = ComputedStyle(display = CssDisplay.INLINE_BLOCK, floatSide = CssFloat.RIGHT, width = CssLength.px(40), height = CssLength.px(20))
        })
        inlineBox.addChild(AlienWidgetNode(tagName = "span").apply {
            computedStyle = ComputedStyle(display = CssDisplay.INLINE_BLOCK, clearSide = CssClear.BOTH, verticalAlign = CssVerticalAlign.MIDDLE, width = CssLength.px(50), height = CssLength.px(16))
        })

        session.rootNode.addChild(absNode)
        session.rootNode.addChild(fixedNode)
        session.rootNode.addChild(listItem)
        session.rootNode.addChild(skippedZeroScale)
        session.rootNode.addChild(skippedDispNone)
        session.rootNode.addChild(underlay)
        session.rootNode.addChild(grid)
        session.rootNode.addChild(flex)
        session.rootNode.addChild(inlineBox)

        val regions = session.repaintManager.stepAnimationsAndRepaint(session, 16f)
        expect(regions.isNotEmpty()).toBe(true)
        val trace = session.repaintManager.tracePaintAt(session, 15, 15)
        expect(trace.contains("ROOT_BG")).toBe(true)
    }
}
