package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.AlignSelf
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.BootstrapVisibility
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.css.CalcFunctionKind
import com.nexustools.genericui.enums.css.CalcOperator
import com.nexustools.genericui.enums.css.CssAlignContent
import com.nexustools.genericui.enums.css.CssAnimationDirection
import com.nexustools.genericui.enums.css.CssAnimationFillMode
import com.nexustools.genericui.enums.css.CssBorderCollapse
import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.enums.css.CssBoxSizing
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssGridAutoFlow
import com.nexustools.genericui.enums.css.CssJustifyItems
import com.nexustools.genericui.enums.css.CssJustifySelf
import com.nexustools.genericui.enums.css.CssListStyleType
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.enums.css.CssUserSelect
import com.nexustools.genericui.enums.css.CssVerticalAlign
import com.nexustools.genericui.enums.css.CssWordBreak
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.ext.alien.impl.AlienUnderlayExtensionSlotNode
import com.nexustools.genericui.ext.alien.impl.ButtonAlienImpl
import com.nexustools.genericui.ext.alien.impl.ImageAlienImpl
import com.nexustools.genericui.ext.alien.impl.TabAlienImpl
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuContext2DBackend
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuImageBuffer
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferCompositeOperation
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.image.cache.ImageCacheManager
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CalcExpression
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssAnimationSpec
import com.nexustools.genericui.style.css.CssContentValue
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssCustomPropertyValue
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssFontFamily
import com.nexustools.genericui.style.css.CssGridLine
import com.nexustools.genericui.style.css.CssGridPlacement
import com.nexustools.genericui.style.css.CssGridRepeatCount
import com.nexustools.genericui.style.css.CssGridTemplateAreas
import com.nexustools.genericui.style.css.CssGridTrackList
import com.nexustools.genericui.style.css.CssGridTrackSize
import com.nexustools.genericui.style.css.CssIterationCount
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssShadow
import com.nexustools.genericui.style.css.CssShadowList
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.css.CssTransformOp
import com.nexustools.genericui.style.css.CssTransitionProperty
import com.nexustools.genericui.style.css.PrecompiledStyleSheet
import com.nexustools.genericui.style.gradient.Gradient.GradientStop
import com.nexustools.genericui.style.gradient.Gradient.LinearGradient
import com.nexustools.genericui.style.gradient.Gradient.RadialGradient
import com.nexustools.genericui.style.gradient.Gradient.RadialGradientShape
import com.nexustools.genericui.style.transition.CssTimingFunction
import com.nexustools.genericui.style.transition.CssTransitionSpec
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.loop.KNodeEventLoop

private class Wave3AlienHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "wave3-alien-host"
    private val delegate = AlienFactory(this)
    override fun createApplication(): ApplicationNativeImpl<*> = throw UnsupportedOperationException("no app")
    override fun createWindow(): WindowNativeImpl<*> = throw UnsupportedOperationException("no window")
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
    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = throw UnsupportedOperationException("no dialog")
    override fun createStandardDialogs(): StandardDialogsNativeImpl = throw UnsupportedOperationException("no std dialogs")
    override fun createLazyList() = delegate.createLazyList()
    override fun createLazyGrid() = delegate.createLazyGrid()
    override fun createTreeView() = delegate.createTreeView()
    override fun createPermissionManager(): PermissionManagerNativeImpl = throw UnsupportedOperationException("no perms")
    override fun createSystemTray(): SystemTrayNativeImpl = throw UnsupportedOperationException("no tray")
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = throw UnsupportedOperationException("no net")
}

private class Wave3DummyUnderlayNativeImpl(
    override val componentClassPrefix: String = "dummy-underlay"
) : com.nexustools.genericui.core.NativeImpl<Any> {
    override val nativeWidget: Any = Any()
    override val isDisposed: Boolean = false
    private var cls = ""
    private var vis = true
    private var en = true
    private var tip: String? = null
    override fun setClass(className: String) { cls = className }
    override fun getClass(): String = cls
    override fun addClass(className: String) {}
    override fun removeClass(className: String) {}
    override fun hasClass(className: String): Boolean = false
    override fun setVisible(visible: Boolean) { vis = visible }
    override fun isVisible(): Boolean = vis
    override fun setEnabled(enabled: Boolean) { en = enabled }
    override fun isEnabled(): Boolean = en
    override fun setTooltipText(tooltip: String?) { tip = tooltip }
    override fun getTooltipText(): String? = tip
    override fun getBounds(): Rect = Rect(10, 10, 60, 40)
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
val alienWave3DeepCoverageSuite: JestSuiteNode = jestSuite("AlienWave3DeepCoverageTest") {

    it("alienFactoryAlienFragmentHostFragmentAndAlienImplProviderCoverAllDelegationsAndStylesheets") {
        val prevFactory = GenericUI.activeFactory
        try {
            AlienExtension.useSystemCanvasRenderer()
            val host = Wave3AlienHostFactory()
            GenericUI.initialize(host, "Wave3AlienTest")
            val af = AlienFactory(host)

            // 1. AlienFactory capability getters & runtime/splash/service delegation
            expect(af.backendTarget).toBe(BackendTarget.Windows)
            expect(af.backendName).toBe("alien(wave3-alien-host)")
            expect(af.defaultTitleCapabilities).toEqual(host.defaultTitleCapabilities)
            expect(af.usesBrowserManagedImageLoading).toBe(false)
            expect(af.ignoresAestheticStylesOnStandardComponents).toBe(false)
            expect(af.supportsNativeHtmlLabelFor).toBe(false)
            expect(af.supportsMultipleWindows).toBe(true)
            expect(af.supportsDialogWindows).toBe(true)
            expect(af.supportsToolModalWindows).toBe(true)
            expect(af.supportsServices).toBe(false)
            expect(af.supportsSystemMenuBar).toBe(false)
            expect(af.supportsSystemApplicationMenu).toBe(false)
            expect(af.supportsSystemTray).toBe(true)
            expect(af.supportsScreenWakeLock).toBe(false)
            expect(af.supportsClipboardService).toBe(false)
            expect(af.supportsDirectorySelection).toBe(true)
            expect(af.supportsDirectFileSystemAccess).toBe(true)
            expect(af.providesNativeNavigationChrome).toBe(false)
            expect(af.supportsWindowStatePersistence).toBe(false)
            expect(af.displayDensityScale).toBe(1f)
            expect(af.isSplashScreenSupported).toBe(false)
            expect(af.getPrimaryMonitorBounds()).toBeNull()
            expect(af.isWindowRectOnScreen(Rect(0, 0, 100, 100))).toBe(true)
            af.setSplashScreenStatus("Ready", BootstrapType.INFO)
            af.setSplashScreenProgress(50, BootstrapType.PRIMARY)
            af.setSplashScreenError("Err", null, "Title")
            af.finishSplashScreen()
            expect(af.unwrapHostFactory() === host).toBe(true)
            af.configureKNodeRuntime(KNodeEventLoop())

            // Factory widget & service creation
            af.createContainer("row").dispose()
            af.createScrollView("div").dispose()
            af.createDockWindow().dispose()
            expect(af.createUiThreadDispatcher()).toBeNotNull()
            af.createUiTimerScheduler().dispose()
            af.createAnimationScheduler().dispose()
            af.createPreferenceStore("Wave3Prefs").dispose()
            af.createConfigDirectory("Wave3App", "cfg").dispose()
            af.createCacheDirectory("Wave3App", "cache").dispose()
            af.createDatabase("Wave3Db", ":memory:", 1).dispose()
            expect(af.createResourceResolver()).toBeNotNull()

            for (throwingCall in listOf<() -> Any?>(
                { af.createApplication() },
                { af.createWindow() },
                { af.createFileBrowserDialog() },
                { af.createStandardDialogs() },
                { af.createPermissionManager() },
                { af.createSystemTray() },
                { af.createNetworkMonitor() },
                { af.createScreenWakeLock() },
                { af.createClipboardService() }
            )) {
                var threw = false
                try {
                    throwingCall()
                } catch (_: UnsupportedOperationException) {
                    threw = true
                } catch (_: UnsupportedBackendCapabilityException) {
                    threw = true
                }
                expect(threw).toBe(true)
            }

            // 2. AlienFragmentHostFragment + AlienImplProvider
            val fragHost = AlienFragmentHostFragment(
                appTitle = "AlienHost",
                syncBrowserUrlHash = false
            )
            expect(fragHost.syncBrowserUrlHash).toBe(false)
            expect(fragHost.isAlienModeActive).toBe(true)
            fragHost.insertApplicationStyleSheets = 1
            expect(fragHost.insertApplicationStyleSheets).toBe(1)

            val themeEvents = mutableListOf<ThemeMode?>()
            val themeListener: (ThemeMode?) -> Unit = { themeEvents.add(it) }
            val disp = fragHost.addThemeModeListener(themeListener)
            fragHost.themeMode = ThemeMode.DARK
            expect(fragHost.themeMode).toBe(ThemeMode.DARK)
            expect(themeEvents).toEqual(listOf(ThemeMode.DARK))
            fragHost.removeThemeModeListener(themeListener)
            disp.dispose()

            val customSheet = CssStyleSheet.parse(".custom-panel { color: #ff0000; }")
            val precompiledInnerSheet = CssStyleSheet.parse(".precompiled-panel { color: #00ff00; }")
            val precompiledSheet = object : PrecompiledStyleSheet {
                override val name: String = "wave3_precompiled"
                override val sourcePath: String = "styles/wave3.css"
                override val cssResourcePath: String = "styles/wave3.css"
                override val styleSheet: CssStyleSheet = precompiledInnerSheet
                override val rawCss: String = ".precompiled-panel { color: #00ff00; }"
            }

            fragHost.addStyleSheet("bootstrap")
            fragHost.addStyleSheet(precompiledSheet)
            fragHost.addStyleSheet(customSheet)
            expect(fragHost.hasStyleSheet(precompiledSheet)).toBe(true)
            expect(fragHost.hasStyleSheet(customSheet)).toBe(true)
            expect(fragHost.hasStyleSheet(IAlien.BOOTSTRAP_STYLE_SHEET_ID)).toBe(true)
            expect(fragHost.hasStyleSheet("bootstrap")).toBe(true)
            expect(fragHost.getStyleSheets().isNotEmpty()).toBe(true)
            expect(fragHost.getStyleSheetPaths().isNotEmpty()).toBe(true)

            val customRegisteredBtn = Button("Custom")
            fragHost.registerAlienComponentImpl(Button::class) {
                ButtonAlienImpl(componentClassPrefix = "btn", session = fragHost.getOrCreateRenderSession())
            }
            val directProvider = AlienImplProvider(fragHost)
            directProvider.registerAlienComponentImpl(Button::class) {
                ButtonAlienImpl(componentClassPrefix = "btn", session = fragHost.getOrCreateRenderSession())
            }
            expect(directProvider.createCustomAlienComponentImpl<ButtonAlienImpl>(customRegisteredBtn)).toBeNotNull()

            fragHost.ensureNativeImpl()
            fragHost.onResize(640, 480)
            fragHost.applyStyleSheet(customSheet, 640)
            fragHost.applyPrecompiledStyleSheet(precompiledSheet, 640)
            fragHost.repaintAlien(16.67f)
            expect(fragHost.renderSession).toBeNotNull()
            expect(fragHost.alienSession).toBeNotNull()

            expect(fragHost.removeStyleSheet(customSheet)).toBe(true)
            expect(fragHost.removeStyleSheet(precompiledSheet)).toBe(true)
            expect(fragHost.removeStyleSheet(IAlien.BOOTSTRAP_STYLE_SHEET_ID)).toBe(true)
            expect(fragHost.removeStyleSheet("bootstrap")).toBe(false)
            fragHost.dispose()
            customRegisteredBtn.dispose()
        } finally {
            Application.current?.dispose()
            AlienExtension.useSystemCanvasRenderer()
            GenericUI.activeFactory = prevFactory
        }
    }

    it("alienTransitionAnimatorKeyframeAnimationsInterpolateAcrossDirectionsAndFillModes") {
        val kfSheet = CssStyleSheet.parse(
            """
            @keyframes wave3Pulse {
              from {
                opacity: 0.2;
                background-color: #ff0000;
                color: #ffffff;
                border-color: #000000;
                border-radius: 2px;
                font-size: 12px;
                transform: translate(0px, 0px);
              }
              50% {
                opacity: 0.6;
                background-color: #00ff00;
                font-size: 16px;
              }
              to {
                opacity: 1;
                background-color: #0000ff;
                color: #112233;
                border-color: #445566;
                border-radius: 14px;
                font-size: 20px;
                transform: translate(20px, 10px);
              }
            }
            """.trimIndent()
        )
        val precompiled = AlienPrecompiledBootstrapStyleSheet.wrapCssStyleSheet(kfSheet, "wave3_kf")
        val sheets = listOf(precompiled)
        val baseStyle = AlienResolvedVisualStyle(
            opacity = 1f,
            backgroundColor = RgbaColor.BLACK,
            textColor = RgbaColor.WHITE,
            borderColor = RgbaColor(128, 128, 128, 255),
            borderRadiusPx = 4f,
            fontSizePx = 14f
        )

        val animator = AlienTransitionAnimator()
        animator.configureKeyframeAnimations(
            listOf(
                CssAnimationSpec(
                    name = "wave3Pulse",
                    duration = CssLength.ms(1000f),
                    timingFunction = CssTimingFunction.LINEAR,
                    delay = CssLength.ms(100f),
                    iterationCount = CssIterationCount.Finite(2f),
                    direction = CssAnimationDirection.ALTERNATE,
                    fillMode = CssAnimationFillMode.BOTH
                )
            ),
            sheets
        )
        expect(animator.isAnimating).toBe(true)

        // Prime first frame and keep a concurrent property transition active so resolveVisualStyleForFrame
        // proceeds past the activeTransitions.isEmpty() early-return to applyActiveKeyframeAnimations()
        animator.resolveVisualStyleForFrame(baseStyle)
        animator.startTransition(
            "accent-color",
            CssTransitionSpec(CssTransitionProperty.All, CssLength.ms(5000f), CssTimingFunction.LINEAR)
        )

        // During delay with BACKWARDS fill -> clamps at from (0.2 opacity)
        animator.step(50f)
        val duringDelay = animator.resolveVisualStyleForFrame(baseStyle)
        expect(duringDelay.opacity <= 0.3f).toBe(true)

        // First iteration midpoint (~0.5)
        animator.step(550f)
        val iter0 = animator.resolveVisualStyleForFrame(baseStyle)
        expect(iter0.fontSizePx > 14f).toBe(true)

        // Second iteration (ALTERNATE reverses direction!)
        animator.step(750f)
        val iter1 = animator.resolveVisualStyleForFrame(baseStyle)
        expect(iter1.borderRadiusPx < 14f).toBe(true)

        // Completed with FORWARDS fill
        animator.step(1000f)
        val afterEnd = animator.resolveVisualStyleForFrame(baseStyle)
        expect(afterEnd.opacity >= 0.19f).toBe(true)

        // REVERSE & ALTERNATE_REVERSE + fillMode NONE
        animator.configureKeyframeAnimations(
            listOf(
                CssAnimationSpec(
                    name = "wave3Pulse",
                    duration = CssLength.ms(500f),
                    direction = CssAnimationDirection.REVERSE,
                    fillMode = CssAnimationFillMode.NONE
                )
            ),
            sheets
        )
        animator.step(250f)
        expect(animator.resolveVisualStyleForFrame(baseStyle).fontSizePx >= 12f).toBe(true)
        animator.configureKeyframeAnimations(emptyList(), emptyList())
        expect(animator.isAnimating).toBe(true) // 5000ms accent-color transition still active
        animator.step(3000f)
        expect(animator.isAnimating).toBe(false)

        // Regression: keyframe animation must still apply when activeTransitions is empty
        val kfOnly = AlienTransitionAnimator()
        kfOnly.configureKeyframeAnimations(
            listOf(
                CssAnimationSpec(
                    name = "wave3Pulse",
                    duration = CssLength.ms(1000f),
                    timingFunction = CssTimingFunction.LINEAR,
                    fillMode = CssAnimationFillMode.BOTH
                )
            ),
            sheets
        )
        val kfFrame0 = kfOnly.resolveVisualStyleForFrame(baseStyle)
        expect(kfFrame0.opacity <= 0.25f).toBe(true)
        kfOnly.step(500f)
        val kfMid = kfOnly.resolveVisualStyleForFrame(baseStyle)
        expect(kfMid.opacity > 0.45f && kfMid.opacity < 0.75f).toBe(true)
        expect(kfMid.fontSizePx > 14f).toBe(true)
    }

    it("alienCssStyleResolverAndPrecompiledBootstrapSheetCoverPseudoElementsCalcInheritanceAndUrls") {
        val prevFactory = GenericUI.activeFactory
        try {
            val host = Wave3AlienHostFactory()
            GenericUI.initialize(host, "Wave3CssTest")
            val session = AlienRenderSession(host, 1024, 768, offscreenOnly = true)

            val sheet = CssStyleSheet.parse(
                """
                #hero-box::before {
                  content: attr(data-badge);
                  padding: 4px 8px;
                  margin: 2px;
                  border-radius: 6px;
                  font-size: 14px;
                  line-height: 1.5;
                  background-color: #2563eb;
                  color: #ffffff;
                }
                .blend-box {
                  mix-blend-mode: multiply;
                  aspect-ratio: 16 / 9;
                  overflow-x: clip;
                  overflow-y: scroll;
                }
                """.trimIndent()
            )
            session.styleSheets.add(AlienPrecompiledBootstrapStyleSheet.wrapCssStyleSheet(sheet, "wave3_css"))

            val htmlNode = AlienWidgetNode(tagName = "html", session = session).apply {
                computedStyle = ComputedStyle(
                    fontSize = CssLength.px(18),
                    textIndent = CssLength.px(12),
                    listStyleType = CssListStyleType.SQUARE,
                    borderCollapse = CssBorderCollapse.COLLAPSE,
                    borderSpacing = CssLength.px(4),
                    wordBreak = CssWordBreak.BREAK_ALL,
                    userSelect = CssUserSelect.NONE,
                    textShadow = CssShadowList(listOf(CssShadow.px(1f, 2f, 3f, 0f, RgbaColor.BLACK))),
                    lineHeight = CssLength(
                        0f,
                        CssUnit.PX,
                        calc = CalcExpression.Func(
                            CalcFunctionKind.MIN,
                            listOf(
                                CalcExpression.BinaryOp(
                                    CalcOperator.ADD,
                                    CalcExpression.Literal(CssLength(1f, CssUnit.NUMBER)),
                                    CalcExpression.Literal(CssLength(0.5f, CssUnit.NUMBER))
                                ),
                                CalcExpression.Literal(CssLength(2f, CssUnit.NUMBER))
                            )
                        )
                    )
                )
                customCursor = CssCursor.POINTER
                inlineComponentStyle = ComponentStyle().apply {
                    setCustomProperty("--c-col", CssCustomPropertyValue.Color(RgbaColor.RED))
                    setCustomProperty("--c-num", CssCustomPropertyValue.Number(CssLength.px(12)))
                    setCustomProperty("--c-grad", CssCustomPropertyValue.GradientVal(LinearGradient(90f, RgbaColor.RED, RgbaColor.BLUE)))
                    setCustomProperty("--c-font", CssCustomPropertyValue.FontFamily(CssFontFamily.named("Inter")))
                    setCustomProperty("--c-shad", CssCustomPropertyValue.Shadow(CssShadowList(listOf(CssShadow.px(1f, 1f, 2f, 0f, RgbaColor.BLACK)))))
                    setCustomProperty("--c-raw", CssCustomPropertyValue.RawTokens("1px solid red"))
                }
            }
            val heroBox = AlienWidgetNode(componentClassPrefix = "gap-3", tagName = "div", session = session).apply {
                attributes["id"] = "hero-box"
                attributes["data-badge"] = "NEW"
                attributes["data-mix-blend-mode"] = "multiply"
                styleSnapshot = styleSnapshot.copy(
                    customClasses = linkedSetOf("blend-box", "gap-3"),
                    visibility = BootstrapVisibility.VISIBLE
                )
            }
            session.rootNode.addChild(htmlNode)
            htmlNode.addChild(heroBox)

            val resolved = heroBox.resolveVisualStyle()
            expect(resolved.beforeStyle?.content).toBe("NEW")
            expect(resolved.mixBlendMode).toBe(ImageBufferCompositeOperation.MULTIPLY)
            expect(resolved.aspectRatio != null && resolved.aspectRatio!! > 1.7f).toBe(true)
            expect(resolved.lineHeightMultiplier).toBe(1.5f)
            expect(resolved.listStyleType).toBe("square")
            expect(resolved.borderCollapse).toBe("collapse")
            expect(resolved.textIndentPx).toBe(12f)
            expect(resolved.customProperties["--c-raw"]).toBe("1px solid red")

            // Direct resolver & precompiled stylesheet helpers
            expect(AlienCssStyleResolver.extractCssUrl("url('assets/bg.png')")).toBe("assets/bg.png")
            expect(AlienCssStyleResolver.extractCssUrl("none")).toBeNull()
            expect(AlienCssStyleResolver.extractCssUrl("")).toBeNull()
            val resolvedSheetStyle = AlienPrecompiledBootstrapStyleSheet.resolveStyleSheetForNode(
                sheet = sheet,
                node = heroBox,
                darkTheme = true
            )
            expect(resolvedSheetStyle.aspectRatio != null).toBe(true)
        } finally {
            GenericUI.activeFactory = prevFactory
        }
    }

    it("alienGridLayoutSolverAndLayoutEngineCoverContentBoxAutoFitNegativeLinesAndTableRowWrap") {
        val engine = AlienLayoutEngine()

        // 1. Grid with justifyContent, alignContent, negative lines, Span, Named, AutoFill/AutoFit, nested grid min-content
        for (jc in listOf(JustifyContent.CENTER, JustifyContent.END, JustifyContent.BETWEEN, JustifyContent.AROUND, JustifyContent.EVENLY)) {
            for (ac in listOf(CssAlignContent.CENTER, CssAlignContent.FLEX_END, CssAlignContent.SPACE_BETWEEN, CssAlignContent.SPACE_AROUND, CssAlignContent.SPACE_EVENLY)) {
                val grid = AlienWidgetNode(tagName = "div").apply {
                    computedStyle = ComputedStyle(
                        display = CssDisplay.GRID,
                        width = CssLength.px(320),
                        height = CssLength.px(240),
                        justifyContent = jc,
                        alignContent = ac,
                        justifyItems = CssJustifyItems.STRETCH,
                        gridTemplateColumns = CssGridTrackList(
                            listOf(
                                CssGridTrackSize.Repeat(
                                    CssGridRepeatCount.AutoFill,
                                    listOf(CssGridTrackSize.MinMax(CssLength.px(60), CssLength.px(80)))
                                )
                            )
                        ),
                        gridTemplateRows = CssGridTrackList(
                            listOf(
                                CssGridTrackSize.Fixed(CssLength.px(40)),
                                CssGridTrackSize.FitContent(CssLength.px(60))
                            )
                        )
                    )
                }
                val item1 = AlienWidgetNode(tagName = "div").apply {
                    computedStyle = ComputedStyle(
                        boxSizing = CssBoxSizing.CONTENT_BOX,
                        padding = CssEdgeLengths.px(4),
                        minWidth = CssLength.px(20),
                        maxWidth = CssLength.px(90),
                        minHeight = CssLength.px(20),
                        maxHeight = CssLength.px(80),
                        justifySelf = CssJustifySelf.CENTER,
                        alignSelf = AlignSelf.END,
                        gridColumn = CssGridPlacement(CssGridLine.Index(1), CssGridLine.Span(2)),
                        gridRow = CssGridPlacement(CssGridLine.Span(1), CssGridLine.Index(2))
                    )
                    preferredSize = Size(40, 24)
                }
                val item2 = AlienWidgetNode(tagName = "div").apply {
                    computedStyle = ComputedStyle(
                        gridColumnStart = CssGridLine.Index(-2),
                        gridColumnEnd = CssGridLine.Index(-1),
                        gridRowStart = CssGridLine.Named("r", 2),
                        gridRowEnd = CssGridLine.Index(1)
                    )
                    preferredSize = Size(30, 20)
                }
                val nestedGrid = AlienWidgetNode(tagName = "div").apply {
                    computedStyle = ComputedStyle(
                        display = CssDisplay.GRID,
                        gridTemplateColumns = CssGridTrackList(
                            listOf(
                                CssGridTrackSize.Repeat(
                                    CssGridRepeatCount.AutoFit,
                                    listOf(CssGridTrackSize.MinMax(CssLength.px(30), CssLength.fr(1)))
                                )
                            )
                        )
                    )
                }
                nestedGrid.addChild(AlienWidgetNode(tagName = "#text").apply {
                    customMeasure = { availW, _, _ -> if (availW == 0) Size(50, 16) else Size(25, 32) }
                })
                grid.addChild(item1)
                grid.addChild(item2)
                grid.addChild(nestedGrid)

                AlienLayoutEngine.layoutTree(grid, 320f, 240f)
                expect(item1.bounds.width >= 20).toBe(true)
            }
        }

        // 2. LayoutEngine: display=table, .row multi-line col-* wrapping, flexWrap multi-line, positioned child
        val root = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(display = CssDisplay.BLOCK, width = CssLength.px(300), height = CssLength.px(400))
        }
        val table = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(display = CssDisplay.TABLE, columnGap = CssLength.px(6))
        }
        val cell1 = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(display = CssDisplay.TABLE_CELL, width = CssLength.px(90))
            preferredSize = Size(90, 24)
        }
        val cell2 = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(display = CssDisplay.TABLE_CELL, width = CssLength.px(110))
            preferredSize = Size(110, 28)
        }
        table.addChild(cell1)
        table.addChild(cell2)

        val bsRow = AlienWidgetNode(tagName = "div").apply {
            styleSnapshot = styleSnapshot.copy(customClasses = linkedSetOf("row", "gap-2"))
        }
        val colA = AlienWidgetNode(tagName = "div").apply {
            styleSnapshot = styleSnapshot.copy(customClasses = linkedSetOf("col-6"))
            preferredSize = Size(60, 25)
        }
        val colB = AlienWidgetNode(tagName = "div").apply {
            styleSnapshot = styleSnapshot.copy(customClasses = linkedSetOf("col-8"))
            preferredSize = Size(80, 25)
        }
        bsRow.addChild(colA)
        bsRow.addChild(colB)

        val wrapRow = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.ROW,
                flexWrap = FlexWrap.WRAP,
                justifyContent = JustifyContent.CENTER,
                alignItems = AlignItems.CENTER,
                gap = CssLength.px(4),
                width = CssLength.px(120)
            )
        }
        val w1 = AlienWidgetNode(tagName = "div").apply { preferredSize = Size(70, 20) }
        val w2 = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(flexGrow = 1f, alignSelf = AlignSelf.END)
            preferredSize = Size(70, 30)
        }
        wrapRow.addChild(w1)
        wrapRow.addChild(w2)

        val relAnc = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(position = CssPosition.RELATIVE, width = CssLength.px(200), height = CssLength.px(100))
        }
        val staticMid = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(position = CssPosition.STATIC, width = CssLength.px(120), height = CssLength.px(60))
        }
        val absStretch = AlienWidgetNode(tagName = "div").apply {
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                left = CssLength.px(10),
                right = CssLength.px(20),
                top = CssLength.px(5),
                bottom = CssLength.px(15),
                transform = CssTransform(listOf(CssTransformOp.Translate(CssLength.percent(-10f), CssLength.px(2))))
            )
        }
        staticMid.addChild(absStretch)
        relAnc.addChild(staticMid)

        root.addChild(table)
        root.addChild(bsRow)
        root.addChild(wrapRow)
        root.addChild(relAnc)

        AlienLayoutEngine.layoutTree(root, 300f, 400f)
        expect(cell2.bounds.x > cell1.bounds.x).toBe(true)
        expect(colB.bounds.y > colA.bounds.y).toBe(true)
        expect(w2.bounds.y > w1.bounds.y).toBe(true)
        expect(absStretch.bounds.width).toBe(170)
        expect(absStretch.bounds.height).toBe(80)
    }

    it("alienBootstrapPainterAndRepaintManagerCoverPartialRoundedBordersAlphaMasksGradientsAndOffscreenGroups") {
        val prevFactory = GenericUI.activeFactory
        try {
            val host = Wave3AlienHostFactory()
            GenericUI.initialize(host, "Wave3PainterTest")
            val session = AlienRenderSession(host, 240, 200, offscreenOnly = true)

            // 1. Alpha mask (same size + different size bilinear interpolation, both alpha and opaque luminance)
            val maskSameAlpha = ImageBuffer(40, 40, PixelFormat.RGBA_8888).apply {
                for (y in 0 until 40) for (x in 0 until 40) setPixel(x, y, RgbaColor(255, 255, 255, if (x < 20) 200 else 0))
            }
            val maskDiffLuma = ImageBuffer(16, 16, PixelFormat.RGBA_8888).apply {
                for (y in 0 until 16) for (x in 0 until 16) setPixel(x, y, RgbaColor(x * 15, y * 15, 128, 255))
            }
            val bgMemUrl = "memory://wave3-bg-tile"
            val bgBuf = ImageBuffer(12, 12, PixelFormat.RGBA_8888).apply {
                for (y in 0 until 12) for (x in 0 until 12) setPixel(x, y, RgbaColor(30, 140, 220, 255))
            }
            ImageLoader.registerMemoryBuffer(bgMemUrl, bgBuf)

            val surface = DefaultCpuImageBuffer(240, 200)
            val ctx = DefaultCpuContext2DBackend(surface)

            // Partial uniform rounded borders (top + right + bottom, left=0)
            AlienBootstrapPainter.paintBoxSurface(
                ctx,
                Rect(10, 10, 80, 50),
                AlienResolvedVisualStyle(
                    backgroundColor = RgbaColor(200, 60, 60, 255),
                    borderRadiusPx = 10f,
                    borderTopWidthPx = 2f,
                    borderRightWidthPx = 2f,
                    borderBottomWidthPx = 2f,
                    borderLeftWidthPx = 0f,
                    borderTopColor = RgbaColor.WHITE,
                    borderRightColor = RgbaColor.WHITE,
                    borderBottomColor = RgbaColor.WHITE,
                    borderLeftColor = RgbaColor.TRANSPARENT,
                    maskImageBuffer = maskDiffLuma
                )
            )
            // Non-uniform partial rounded borders + repeating radial gradient + background image repeat-x
            AlienBootstrapPainter.paintBoxSurface(
                ctx,
                Rect(100, 10, 100, 60),
                AlienResolvedVisualStyle(
                    backgroundGradient = RadialGradient(
                        centerX = 0.5f,
                        centerY = 0.5f,
                        radiusX = 0.4f,
                        radiusY = 0.2f,
                        shape = RadialGradientShape.ELLIPSE,
                        stops = listOf(GradientStop(RgbaColor.RED, 0.1f), GradientStop(RgbaColor.BLUE, 0.4f)),
                        repeating = true
                    ),
                    backgroundImageUrl = bgMemUrl,
                    backgroundRepeat = "repeat-x",
                    backgroundSize = "20px 15px",
                    backgroundPosition = "left top",
                    borderRadiusPx = 8f,
                    borderTopWidthPx = 3f,
                    borderRightWidthPx = 1f,
                    borderBottomWidthPx = 2f,
                    borderLeftWidthPx = 0f,
                    borderTopStyle = "dashed",
                    borderRightStyle = "dotted",
                    borderTopColor = RgbaColor.GOLD,
                    borderRightColor = RgbaColor.GREEN,
                    borderBottomColor = RgbaColor.BLUE,
                    maskImageBuffer = maskSameAlpha
                )
            )

            // 2. AlienRepaintManager: underlay slot, offscreen group with blur+mixBlendMode+backdropFilter, list-item, tracePaintAt
            val underlay = AlienUnderlayExtensionSlotNode(Wave3DummyUnderlayNativeImpl(), session = session).apply {
                node.underlayLayerMode = AlienExtensionLayerMode.CUT_TRANSPARENT_HOLE
                node.computedStyle = ComputedStyle(
                    position = CssPosition.ABSOLUTE,
                    left = CssLength.px(5),
                    top = CssLength.px(5),
                    width = CssLength.px(50),
                    height = CssLength.px(40),
                    borderWidth = CssEdgeLengths.px(1),
                    borderColor = RgbaColor.WHITE,
                    borderStyle = CssBorderStyle.SOLID
                )
            }
            val offscreenGroup = AlienWidgetNode(tagName = "li", session = session).apply {
                listItemIndex = 2
                attributes["data-mix-blend-mode"] = "multiply"
                computedStyle = ComputedStyle(
                    listStyleType = CssListStyleType.DISC,
                    position = CssPosition.ABSOLUTE,
                    left = CssLength.px(30),
                    top = CssLength.px(30),
                    width = CssLength.px(120),
                    height = CssLength.px(80),
                    opacity = 0.75f,
                    filter = CssFilter.blur(CssLength.px(2f)),
                    backdropFilter = CssFilter.blur(CssLength.px(3f)),
                    backgroundColor = RgbaColor(40, 180, 90, 200),
                    overflow = OverflowBehavior.HIDDEN,
                    borderRadius = CssCornerRadii.px(8f),
                    beforeStyle = ComputedStyle(content = CssContentValue.Text("•"), backgroundColor = RgbaColor.RED),
                    afterStyle = ComputedStyle(content = CssContentValue.Text("!"), backgroundColor = RgbaColor.BLUE)
                )
            }
            val zeroClipped = AlienWidgetNode(tagName = "div", session = session).apply {
                suppressVisualPaintForZeroClip = true
                bounds = Rect(30, 30, 20, 20)
            }
            session.rootNode.addChild(underlay.node)
            session.rootNode.addChild(offscreenGroup)
            offscreenGroup.addChild(zeroClipped)
            session.isLayoutDirty = true
            session.repaintManager.markFullViewportDirty()

            val repainted = session.repaintManager.stepAnimationsAndRepaint(session, deltaMs = 16f)
            expect(repainted.isNotEmpty()).toBe(true)
            val traceOut = session.repaintManager.tracePaintAt(session, 50, 50)
            expect(traceOut.contains("pt=(50,50)")).toBe(true)
        } finally {
            AlienBootstrapPainter.clearBackgroundImageCache()
            GenericUI.activeFactory = prevFactory
        }
    }

    it("alienInlineFormattingFlexSolverImageTabAndEventDispatcherCoverRemainingBranches") {
        val prevFactory = GenericUI.activeFactory
        try {
            val host = Wave3AlienHostFactory()
            GenericUI.initialize(host, "Wave3MiscTest")
            val session = AlienRenderSession(host, 400, 300, offscreenOnly = true)

            // 1. AlienInlineFormattingContext: floats, verticalAlign modes, center/right textAlign, uppercase/capitalize
            val engine = AlienLayoutEngine()
            val tracker = AlienInlineFormattingContext.BfcFloatTracker()
            val floatLeft = AlienWidgetNode(tagName = "span").apply { preferredSize = Size(40, 30) }
            val floatRight = AlienWidgetNode(tagName = "span").apply { preferredSize = Size(40, 30) }
            val runs = mutableListOf(
                floatLeft to AlienResolvedVisualStyle(floatMode = "left"),
                floatRight to AlienResolvedVisualStyle(floatMode = "right")
            )
            for (va in CssVerticalAlign.entries) {
                val item = AlienWidgetNode(tagName = "#text").apply {
                    inlineFlowText = "Hello world sample"
                    preferredSize = Size(60, 18)
                }
                runs.add(item to AlienResolvedVisualStyle(verticalAlign = va, textTransform = "capitalize"))
            }
            val endY = AlienInlineFormattingContext.arrangeInlineGroup(
                engine = engine,
                parentStyle = AlienResolvedVisualStyle(textAlign = "center", textTransform = "uppercase"),
                group = runs,
                contentX = 0,
                startY = 0,
                contentW = 200,
                contentH = 120,
                gapPx = 4,
                floatTracker = tracker,
                updateTracker = null
            )
            expect(endY > 0).toBe(true)

            // 2. AlienFlexLayoutSolver: ROW_REVERSE, WRAP_REVERSE, alignContent SPACE_EVENLY, order, min/max
            val flexBox = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    display = CssDisplay.FLEX,
                    flexDirection = FlexDirection.ROW_REVERSE,
                    flexWrap = FlexWrap.WRAP_REVERSE,
                    alignContent = CssAlignContent.SPACE_EVENLY,
                    width = CssLength.px(160),
                    height = CssLength.px(120)
                )
            }
            val f1 = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(order = 2, flexGrow = 1f, width = CssLength.px(90), height = CssLength.px(30))
            }
            val f2 = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(order = 1, flexShrink = 0.5f, width = CssLength.px(90), height = CssLength.px(30))
            }
            flexBox.addChild(f1)
            flexBox.addChild(f2)
            AlienLayoutEngine.layoutTree(flexBox, 160f, 120f)
            expect(f1.bounds.width > 0 && f2.bounds.width > 0).toBe(true)

            // 3. ImageAlienImpl: ObjectFit modes + customMeasure + onLoad/onError
            val imgImpl = ImageAlienImpl(session)
            val memUrl = "memory://wave3-img-10x10"
            val imgBuf = ImageBuffer(10, 10, PixelFormat.RGBA_8888).apply {
                for (y in 0 until 10) for (x in 0 until 10) setPixel(x, y, RgbaColor(20, 100, 200, 255))
            }
            ImageLoader.registerMemoryBuffer(memUrl, imgBuf)
            ImageCacheManager.putInCache(memUrl, imgBuf)
            var loadedCount = 0
            var errorCount = 0
            imgImpl.setOnLoad { loadedCount++ }
            imgImpl.setOnError { errorCount++ }
            imgImpl.setSourceUrl("missing://wave3-404.png")
            expect(errorCount).toBe(1)
            imgImpl.setSourceUrl(memUrl)
            expect(loadedCount).toBe(1)
            val paintCtx = DefaultCpuContext2DBackend(DefaultCpuImageBuffer(60, 40))
            for (fit in ObjectFit.entries) {
                imgImpl.setObjectFit(fit)
                imgImpl.node.customPaint?.invoke(paintCtx, Rect(0, 0, 60, 40), AlienResolvedVisualStyle())
            }
            val measuredW = imgImpl.node.customMeasure?.invoke(50, 40, AlienResolvedVisualStyle(widthCss = "30px"))
            expect(measuredW?.width).toBe(30)
            imgImpl.dispose()

            // 4. TabAlienImpl: memory:// icon with alpha vs transparent, text icon, pinned
            val tab = TabAlienImpl(initialClosable = true, session = session)
            tab.setTitleNative("Tab1")
            tab.setPinnedNative(true)
            tab.setIconNative("★")
            expect(tab.formatDisplayHeaderBody().contains("★")).toBe(true)
            tab.setIconNative(memUrl)
            expect(tab.hasVisualIcon()).toBe(true)
            tab.dispose()

            // 5. AlienEventDispatcher: inverseTransformPoint + underlay passthrough
            val underlay = AlienUnderlayExtensionSlotNode(Wave3DummyUnderlayNativeImpl(), session = session).apply {
                node.computedStyle = ComputedStyle(
                    position = CssPosition.ABSOLUTE,
                    left = CssLength.px(10),
                    top = CssLength.px(10),
                    width = CssLength.px(60),
                    height = CssLength.px(40)
                )
            }
            val rotated = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    position = CssPosition.ABSOLUTE,
                    left = CssLength.px(100),
                    top = CssLength.px(100),
                    width = CssLength.px(80),
                    height = CssLength.px(40),
                    transform = CssTransform(listOf(CssTransformOp.Rotate(CssLength(45f, CssUnit.DEG)), CssTransformOp.Translate(CssLength.px(10), CssLength.px(5))))
                )
            }
            session.rootNode.addChild(underlay.node)
            session.rootNode.addChild(rotated)
            AlienLayoutEngine.layoutTree(session.rootNode, 400f, 300f)
            expect(session.eventDispatcher.isPointPassthroughToUnderlay(25f, 25f)).toBe(true)
            expect(session.eventDispatcher.findUncoveredUnderlaySlotAt(25f, 25f) === underlay.node).toBe(true)
            session.eventDispatcher.hitTest(140f, 120f)
        } finally {
            GenericUI.activeFactory = prevFactory
        }
    }
}
