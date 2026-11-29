package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.feedback.ProgressBar
import com.nexustools.genericui.component.form.CheckBox
import com.nexustools.genericui.component.form.RangeSlider
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.*
import com.nexustools.genericui.enums.css.*
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.ext.alien.impl.ButtonAlienImpl
import com.nexustools.genericui.ext.alien.impl.CheckboxAlienImpl
import com.nexustools.genericui.ext.alien.impl.ContainerAlienImpl
import com.nexustools.genericui.ext.alien.impl.ProgressBarAlienImpl
import com.nexustools.genericui.ext.alien.impl.RangeSliderAlienImpl
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.NotificationManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.*
import com.nexustools.genericui.style.transition.CssTimingFunction
import com.nexustools.genericui.style.transition.CssTransitionSpec
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class TestAlienHostFactory : NativeFactory {
    override val backendTarget: com.nexustools.genericui.enums.system.BackendTarget =
        com.nexustools.genericui.enums.system.BackendTarget.Windows
    override val backendName: String = "test-alien-host"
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
    override fun createDivider() = delegate.createDivider()
    override fun createText(tagName: String, classPrefix: String) = delegate.createText(tagName, classPrefix)
    override fun createMarkdownView() = delegate.createMarkdownView()
    override fun createImage() = delegate.createImage()
    override fun createTable() = delegate.createTable()
    override fun createButton(classPrefix: String) = delegate.createButton(classPrefix)
    override fun createStyledButton(classPrefix: String) = delegate.createStyledButton(classPrefix)
    override fun createDropdown() = delegate.createDropdown()
    override fun createTextInput(multiline: Boolean) = delegate.createTextInput(multiline)
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String) =
        delegate.createStyledTextInput(multiline, classPrefix)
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
    override fun createNotificationManager(): NotificationManagerNativeImpl = throw UnsupportedOperationException()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = throw UnsupportedOperationException()
}

@JestSuite
val alienFullCssAndTransitionSuite: JestSuiteNode = jestSuite("AlienFullCssAndTransitionTest") {
    beforeEach {

        AlienExtension.useSystemCanvasRenderer()
        GenericUI.initialize(TestAlienHostFactory(), "AlienFullCssTest")

    }

    afterEach {

        AlienExtension.useSystemCanvasRenderer()

    }


    it("testBootstrapClassesAreInvisibleToGetClassesAndHasClassOnAlienImpl") {

        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(600)
            style.height = CssLength.px(400)
        }
        alienRoot.ensureNativeImpl()

        val button = Button("Action").apply {
            bootstrap.apply {
                type = BootstrapType.DANGER
                size = BootstrapSize.LARGE
                outline = true
                borderRadius = BorderRadiusStyle.PILL
                shadow = ShadowElevation.LARGE
                margin = SpacingScale.THREE
                paddingX = SpacingScale.FOUR
            }
            addClass("custom-action", "toolbar-item")
        }
        alienRoot.addChild(button)

        val btnImpl = (button.nativeImpl).also { expect(it is ButtonAlienImpl).toBe(true) } as ButtonAlienImpl
        // Custom classes are visible
        expect(button.getClasses()).toEqual(setOf("custom-action", "toolbar-item"))
        expect(btnImpl.getClasses()).toEqual(setOf("custom-action", "toolbar-item"))
        expect(button.hasClass("custom-action")).toBe(true)
        expect(btnImpl.hasClass("toolbar-item")).toBe(true)

        // Bootstrap enum classes are 100% invisible to getClasses() / hasClass() / getClass()
        expect(button.hasClass("btn")).toBe(false)
        expect(button.hasClass("btn-danger")).toBe(false)
        expect(button.hasClass("btn-outline-danger")).toBe(false)
        expect(button.hasClass("btn-lg")).toBe(false)
        expect(button.hasClass("rounded-pill")).toBe(false)
        expect(button.hasClass("shadow-lg")).toBe(false)
        expect(button.hasClass("m-3")).toBe(false)
        expect(btnImpl.hasClass("btn-danger")).toBe(false)
        expect(btnImpl.hasClass("rounded-pill")).toBe(false)

        // Yet AlienCssStyleResolver still resolves the Bootstrap enum properties from styleSnapshot!
        val resolved = btnImpl.node.resolveVisualStyle()
        expect(resolved.borderRadiusPx).toEqual(9999f)
        expect(resolved.margin.top).toEqual(16)
        expect(resolved.padding.left).toEqual(24)
        expect(resolved.padding.right).toEqual(24)

        btnImpl.removeClass("custom-action")
        expect(btnImpl.getClasses()).toEqual(setOf("toolbar-item"))
        expect(btnImpl.getClass()).toEqual("toolbar-item")

    }


    it("testFullComponentStyleAndBootstrapStyleResolutionAndImportantOverrides") {

        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(800)
            style.height = CssLength.px(600)
        }
        alienRoot.ensureNativeImpl()

        val card = Container("card").apply {
            bootstrap.apply {
                width = BootstrapWidth.W_75
                height = BootstrapHeight.H_50
                borderWidth = BootstrapBorderWidth.BORDER_3
                opacity = BootstrapOpacity.OPACITY_75
                fontSize = BootstrapFontSize.FS_4
                lineHeight = BootstrapLineHeight.LH_LG
                flexGrow = BootstrapFlexGrow.GROW_1
                flexShrink = BootstrapFlexShrink.SHRINK_0
                gap = SpacingScale.THREE
                rowGap = SpacingScale.TWO
                columnGap = SpacingScale.FOUR
                marginX = SpacingScale.AUTO
                floatSide = BootstrapFloat.END
                userSelect = BootstrapUserSelect.NONE
                objectFit = BootstrapObjectFit.COVER
                aspectRatio = BootstrapAspectRatio.RATIO_16X9
            }
            style.apply {
                backgroundColor = RgbaColor(20, 40, 80, 255)
                color = RgbaColor(240, 245, 250, 255)
                accentColor = RgbaColor(255, 120, 0, 255)
                borderColor = RgbaColor(80, 160, 255, 255)
                borderRadius = CssCornerRadii.px(10, 20, 30, 40)
                boxShadow = CssShadowList.of(CssShadow.px(2f, 4f, 8f, 1f, RgbaColor(0, 0, 0, 120)))
                textShadow = CssShadowList.of(CssShadow.px(1f, 2f, 3f, 0f, RgbaColor(0, 0, 0, 200)))
                letterSpacing = CssLength.px(2f)
                textDecoration = CssTextDecoration.UNDERLINE
                wordBreak = CssWordBreak.BREAK_ALL
                verticalAlign = CssVerticalAlign.MIDDLE
                boxSizing = CssBoxSizing.CONTENT_BOX
                cursor = CssCustomCursor(urlOrPath = "cursors/brush.png", hotspotX = 4, hotspotY = 4, fallback = CssCursor.CROSSHAIR)
                filter = CssFilter(blur = CssLength.px(4f), brightness = 1.2f)
                backdropFilter = CssFilter.blur(CssLength.px(8f))
            }
        }
        alienRoot.addChild(card)
        val cardImpl = (card.nativeImpl).also { expect(it is ContainerAlienImpl).toBe(true) } as ContainerAlienImpl
        val style = cardImpl.node.resolveVisualStyle()

        expect(style.backgroundColor).toEqual(RgbaColor(20, 40, 80, 255))
        expect(style.textColor).toEqual(RgbaColor(240, 245, 250, 255))
        expect(style.accentColor).toEqual(RgbaColor(255, 120, 0, 255))
        expect(style.borderColor).toEqual(RgbaColor(80, 160, 255, 255))
        expect(style.borderWidthPx).toEqual(3f)
        expect(kotlin.math.abs((style.opacity) - (0.75f)) <= (0.001f)).toBe(true)
        expect(kotlin.math.abs((style.fontSizePx) - (24f)) <= (0.01f)).toBe(true)
        expect(kotlin.math.abs(((style.lineHeightPx).also { expect(it).toBeNotNull() }!!) - (48f)) <= (0.01f)).toBe(true)
        expect(kotlin.math.abs((style.letterSpacingPx) - (2f)) <= (0.01f)).toBe(true)
        expect(style.textDecoration).toEqual(CssTextDecoration.UNDERLINE)
        expect(style.wordBreak).toEqual(CssWordBreak.BREAK_ALL)
        expect(style.verticalAlign).toEqual(CssVerticalAlign.MIDDLE)
        expect(style.boxSizing).toEqual(CssBoxSizing.CONTENT_BOX)
        expect(style.widthCss).toEqual("75%")
        expect(style.heightCss).toEqual("50%")
        expect(style.flexGrow).toEqual(1f)
        expect(style.flexShrink).toEqual(0f)
        expect(style.gapPx).toEqual(16f)
        expect(style.rowGapPx).toEqual(8f)
        expect(style.columnGapPx).toEqual(24f)
        expect(style.marginLeftAuto).toBe(true)
        expect(style.marginRightAuto).toBe(true)
        expect(style.floatMode).toEqual("right")
        expect(style.userSelect).toEqual(CssUserSelect.NONE)
        expect(style.objectFit).toEqual(ObjectFit.COVER)
        expect(kotlin.math.abs(((style.aspectRatio).also { expect(it).toBeNotNull() }!!) - (16f / 9f)) <= (0.001f)).toBe(true)
        expect(style.cornerRadii).toEqual(CssCornerRadii.px(10, 20, 30, 40))
        expect(style.boxShadowList).toBeNotNull()
        expect(style.textShadow).toBeNotNull()
        expect(style.cursor is CssCustomCursor).toBe(true)
        expect((style.filter?.blur).also { expect(it).toBeNotNull() }!!.value).toEqual(4f)
        expect((style.backdropFilter?.blur).also { expect(it).toBeNotNull() }!!.value).toEqual(8f)

        // Verify !important priority between ComputedStyle and inline ComponentStyle
        cardImpl.applyComputedStyle(
            ComputedStyle(
                backgroundColor = RgbaColor(200, 10, 10, 255),
                activeBitmaskLow = 1L shl CssProperty.BACKGROUND_COLOR.ordinal,
                importantBitmaskLow = 1L shl CssProperty.BACKGROUND_COLOR.ordinal
            )
        )
        // Non-important inline backgroundColor yields to !important ComputedStyle
        expect(cardImpl.node.resolveVisualStyle().backgroundColor).toEqual(RgbaColor(200, 10, 10, 255))

        // Marking inline backgroundColor as !important overrides ComputedStyle !important
        card.style.markImportant(CssProperty.BACKGROUND_COLOR, true)
        card.style.backgroundColor = RgbaColor(10, 220, 90, 255)
        expect(cardImpl.node.resolveVisualStyle().backgroundColor).toEqual(RgbaColor(10, 220, 90, 255))

    }


    it("testAlienTransitionAnimatorInterpolatesAllCssProperties") {

        val node = AlienWidgetNode(componentClassPrefix = "card")
        node.inlineComponentStyle = ComponentStyle().apply {
            backgroundColor = RgbaColor(0, 0, 0, 255)
            color = RgbaColor(100, 100, 100, 255)
            accentColor = RgbaColor(0, 100, 200, 255)
            borderWidth = CssEdgeLengths.px(1f)
            borderRadius = CssCornerRadii.px(4f)
            fontSize = CssLength.px(14f)
            letterSpacing = CssLength.px(0f)
            opacity = 0.2f
            width = CssLength.px(100f)
            height = CssLength.px(50f)
            transform = CssTransform.translate(CssLength.px(0f), CssLength.px(0f)).let {
                CssTransform.of(
                    com.nexustools.genericui.style.css.CssTransformOp.Translate(CssLength.px(0f), CssLength.px(0f)),
                    com.nexustools.genericui.style.css.CssTransformOp.Scale(1f, 1f)
                )
            }
            filter = CssFilter(blur = CssLength.px(0f), brightness = 1.0f)
            transitions = listOf(
                CssTransitionSpec(
                    property = CssTransitionProperty.All,
                    duration = CssLength.ms(200f),
                    timingFunction = CssTimingFunction.LINEAR,
                    delay = CssLength.ms(0f)
                )
            )
        }

        // Initial frame establishes baseline target style
        val initial = node.resolveVisualStyle()
        expect(initial.backgroundColor).toEqual(RgbaColor(0, 0, 0, 255))
        expect(kotlin.math.abs((initial.fontSizePx) - (14f)) <= (0.01f)).toBe(true)
        expect(initial.widthCss).toEqual("100px")

        // Mutate target style to trigger transitions across all properties
        node.inlineComponentStyle = ComponentStyle().apply {
            backgroundColor = RgbaColor(200, 100, 50, 255)
            color = RgbaColor(200, 200, 200, 255)
            accentColor = RgbaColor(200, 200, 0, 255)
            borderWidth = CssEdgeLengths.px(5f)
            borderRadius = CssCornerRadii.px(20f)
            fontSize = CssLength.px(26f)
            letterSpacing = CssLength.px(8f)
            opacity = 1.0f
            width = CssLength.px(300f)
            height = CssLength.px(150f)
            transform = CssTransform.of(
                com.nexustools.genericui.style.css.CssTransformOp.Translate(CssLength.px(40f), CssLength.px(20f)),
                com.nexustools.genericui.style.css.CssTransformOp.Scale(2f, 2f)
            )
            filter = CssFilter(blur = CssLength.px(10f), brightness = 2.0f)
            transitions = listOf(
                CssTransitionSpec(
                    property = CssTransitionProperty.All,
                    duration = CssLength.ms(200f),
                    timingFunction = CssTimingFunction.LINEAR,
                    delay = CssLength.ms(0f)
                )
            )
        }

        // Initiate transition on frame 0 and step 100ms (50% progress on linear curve)
        node.resolveVisualStyle()
        expect(node.transitionAnimator.isAnimating).toBe(true)
        expect(node.transitionAnimator.step(100f)).toBe(true)

        val mid = node.resolveVisualStyle()
        expect(mid.backgroundColor.r).toEqual(100)
        expect(mid.backgroundColor.g).toEqual(50)
        expect(mid.backgroundColor.b).toEqual(25)
        expect(mid.textColor.r).toEqual(150)
        expect(mid.accentColor.r).toEqual(100)
        expect(kotlin.math.abs((mid.borderWidthPx) - (3f)) <= (0.05f)).toBe(true)
        expect(kotlin.math.abs((mid.borderRadiusPx) - (12f)) <= (0.05f)).toBe(true)
        expect(kotlin.math.abs((mid.fontSizePx) - (20f)) <= (0.05f)).toBe(true)
        expect(kotlin.math.abs((mid.letterSpacingPx) - (4f)) <= (0.05f)).toBe(true)
        expect(kotlin.math.abs((mid.opacity) - (0.6f)) <= (0.05f)).toBe(true)
        expect(mid.widthCss).toEqual("200px")
        expect(mid.heightCss).toEqual("100px")
        val midTrans = mid.transform.resolveTranslationPx(0, 0)
        val midScale = mid.transform.resolveScale()
        expect(kotlin.math.abs((midTrans.first) - (20f)) <= (0.05f)).toBe(true)
        expect(kotlin.math.abs((midScale.first) - (1.5f)) <= (0.05f)).toBe(true)
        expect(kotlin.math.abs(((mid.filter?.blur).also { expect(it).toBeNotNull() }!!.value) - (5f)) <= (0.05f)).toBe(true)
        expect(kotlin.math.abs(((mid.filter?.brightness).also { expect(it).toBeNotNull() }!!) - (1.5f)) <= (0.05f)).toBe(true)

        // Step remaining 100ms to complete transition
        node.transitionAnimator.step(100f)
        expect(node.transitionAnimator.isAnimating).toBe(false)
        val end = node.resolveVisualStyle()
        expect(end.backgroundColor).toEqual(RgbaColor(200, 100, 50, 255))
        expect(kotlin.math.abs((end.borderWidthPx) - (5f)) <= (0.01f)).toBe(true)
        expect(kotlin.math.abs((end.borderRadiusPx) - (20f)) <= (0.01f)).toBe(true)
        expect(kotlin.math.abs((end.fontSizePx) - (26f)) <= (0.01f)).toBe(true)
        expect(end.widthCss).toEqual("300px")

    }


    it("testFormControlsUseResolvedAccentColor") {

        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(400)
            style.height = CssLength.px(300)
        }
        alienRoot.ensureNativeImpl()
        val session = (alienRoot.renderSession).also { expect(it).toBeNotNull() }!!

        val customAccent = RgbaColor(230, 40, 140, 255)
        val checkbox = CheckBox("Accent Check", checked = true).apply {
            style.accentColor = customAccent
        }
        val slider = RangeSlider(minValue = 75.0, min = 0.0, max = 100.0).apply {
            style.accentColor = customAccent
        }
        val progress = ProgressBar(0.8f).apply {
            style.accentColor = customAccent
        }
        alienRoot.addChild(checkbox)
        alienRoot.addChild(slider)
        alienRoot.addChild(progress)

        val checkImpl = (checkbox.nativeImpl).also { expect(it is CheckboxAlienImpl).toBe(true) } as CheckboxAlienImpl
        val sliderImpl = (slider.nativeImpl).also { expect(it is RangeSliderAlienImpl).toBe(true) } as RangeSliderAlienImpl
        val progressImpl = (progress.nativeImpl).also { expect(it is ProgressBarAlienImpl).toBe(true) } as ProgressBarAlienImpl
        expect(checkImpl.node.resolveVisualStyle().accentColor).toEqual(customAccent)
        expect(sliderImpl.node.resolveVisualStyle().accentColor).toEqual(customAccent)
        expect(progressImpl.node.resolveVisualStyle().accentColor).toEqual(customAccent)

        val repainted = session.forceFullRepaint(0f)
        expect(repainted.isNotEmpty()).toBe(true)

    }


    it("testAlienPrecompiledBootstrapStyleSheetAndBootstrapTypeNone") {

        expect(AlienPrecompiledBootstrapStyleSheet.compiledRules.isNotEmpty()).toBe(true)
        expect(StyleSheetRegistry.resolveByResourceId(IAlien.BOOTSTRAP_STYLE_SHEET_ID)).toEqual(AlienPrecompiledBootstrapStyleSheet)

        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(640)
            style.height = CssLength.px(480)
        }
        alienRoot.ensureNativeImpl()

        // 1. Default Button has BootstrapType.NONE and remains un-tinted
        val plainButton = Button("Plain")
        alienRoot.addChild(plainButton)
        expect(plainButton.bootstrap.type).toEqual(BootstrapType.NONE)
        val plainImpl = (plainButton.nativeImpl).also { expect(it is ButtonAlienImpl).toBe(true) } as ButtonAlienImpl
        expect(plainImpl.node.resolveVisualStyle().backgroundColor).toEqual(RgbaColor.TRANSPARENT)

        // 2. Semantic Button (.btn-danger, .btn-primary:hover, .btn-outline-success:hover)
        val dangerBtn = Button("Delete").apply {
            bootstrap.type = BootstrapType.DANGER
        }
        alienRoot.addChild(dangerBtn)
        val dangerImpl = (dangerBtn.nativeImpl).also { expect(it is ButtonAlienImpl).toBe(true) } as ButtonAlienImpl
        expect(dangerImpl.node.resolveVisualStyle().backgroundColor).toEqual(AlienBootstrapThemeTokens.DANGER)

        val primaryBtn = Button("Save").apply {
            bootstrap.type = BootstrapType.PRIMARY
        }
        alienRoot.addChild(primaryBtn)
        val primaryImpl = (primaryBtn.nativeImpl).also { expect(it is ButtonAlienImpl).toBe(true) } as ButtonAlienImpl
        primaryImpl.node.hoveredState = true
        expect(primaryImpl.node.resolveVisualStyle().backgroundColor).toEqual(AlienBootstrapThemeTokens.PRIMARY_HOVER)

        val outlineSuccessBtn = Button("Confirm").apply {
            bootstrap.apply {
                type = BootstrapType.SUCCESS
                outline = true
            }
        }
        alienRoot.addChild(outlineSuccessBtn)
        val outlineImpl = (outlineSuccessBtn.nativeImpl).also { expect(it is ButtonAlienImpl).toBe(true) } as ButtonAlienImpl
        expect(outlineImpl.node.resolveVisualStyle().backgroundColor).toEqual(RgbaColor.TRANSPARENT)
        outlineImpl.node.hoveredState = true
        outlineImpl.node.resolveVisualStyle()
        outlineImpl.node.transitionAnimator.step(150f)
        expect(outlineImpl.node.resolveVisualStyle().backgroundColor).toEqual(AlienBootstrapThemeTokens.SUCCESS)

        // 3. Light vs Dark theme .card from AlienPrecompiledBootstrapStyleSheet
        val card = Container("card")
        alienRoot.addChild(card)
        val cardImpl = (card.nativeImpl).also { expect(it is ContainerAlienImpl).toBe(true) } as ContainerAlienImpl
        expect(cardImpl.node.resolveVisualStyle().backgroundColor).toEqual(AlienBootstrapThemeTokens.BODY_BG_LIGHT)
        cardImpl.node.attributes["data-bs-theme"] = "dark"
        expect(cardImpl.node.resolveVisualStyle().backgroundColor).toEqual(AlienBootstrapThemeTokens.TERTIARY_BG_DARK)

    }


    it("testIAlienStyleSheetManagementAndInsertApplicationStyleSheetsOrder") {

        val alienContainer = AlienContainer().apply {
            style.width = CssLength.px(640)
            style.height = CssLength.px(480)
        }
        val alienFragment = object : AlienFragment() {}
        expect(alienContainer is IAlien).toBe(true)
        expect(alienFragment is IAlien).toBe(true)// 1. Default Bootstrap stylesheet is present at index 0 and insertApplicationStyleSheets defaults to 1
        expect(alienContainer.insertApplicationStyleSheets).toEqual(1)
        expect(alienFragment.insertApplicationStyleSheets).toEqual(1)
        expect(alienContainer.hasStyleSheet(IAlien.BOOTSTRAP_STYLE_SHEET_ID)).toBe(true)
        expect(alienContainer.isBootstrapStyleSheetEnabled).toBe(true)
        expect(alienFragment.hasStyleSheet(IAlien.BOOTSTRAP_STYLE_SHEET_ID)).toBe(true)

        alienContainer.ensureNativeImpl()

        val dangerBtn = Button("Danger").apply {
            bootstrap.type = BootstrapType.DANGER
            addClass("app-styled-btn", "alien-local-btn")
        }
        alienContainer.addChild(dangerBtn)
        val btnImpl = (dangerBtn.nativeImpl).also { expect(it is ButtonAlienImpl).toBe(true) } as ButtonAlienImpl
        expect(btnImpl.node.resolveVisualStyle().backgroundColor).toEqual(AlienBootstrapThemeTokens.DANGER)

        // 2. Removing IAlien.BOOTSTRAP_STYLE_SHEET_ID disables default Bootstrap styling
        expect(alienContainer.removeStyleSheet(IAlien.BOOTSTRAP_STYLE_SHEET_ID)).toBe(true)
        expect(alienContainer.hasStyleSheet(IAlien.BOOTSTRAP_STYLE_SHEET_ID)).toBe(false)
        expect(alienContainer.isBootstrapStyleSheetEnabled).toBe(false)
        expect(btnImpl.node.resolveVisualStyle().backgroundColor).toEqual(RgbaColor.TRANSPARENT)

        // Re-adding IAlien.BOOTSTRAP_STYLE_SHEET_ID restores default Bootstrap styling at index 0
        alienContainer.addStyleSheet(IAlien.BOOTSTRAP_STYLE_SHEET_ID)
        expect(alienContainer.hasStyleSheet(IAlien.BOOTSTRAP_STYLE_SHEET_ID)).toBe(true)
        expect(btnImpl.node.resolveVisualStyle().backgroundColor).toEqual(AlienBootstrapThemeTokens.DANGER)

        // 3. Default insertApplicationStyleSheets = 1:
        //    Order is [Bootstrap, $ApplicationStyleSheets, AllAdditionalStyleSheets...]
        val appSheet = CssStyleSheet.parse(".app-styled-btn { background-color: #112233; border-radius: 14px; }")
        alienContainer.applyStyleSheet(appSheet)
        // $ApplicationStyleSheets (at index 1) overrides Bootstrap (at index 0)
        expect(btnImpl.node.resolveVisualStyle().backgroundColor).toEqual(RgbaColor(0x11, 0x22, 0x33, 255))
        expect(kotlin.math.abs((btnImpl.node.resolveVisualStyle().borderRadiusPx) - (14f)) <= (0.01f)).toBe(true)

        // Adding an additional Alien stylesheet (at index 1 in activeStyleSheets, evaluated after $ApplicationStyleSheets)
        val localAlienSheet = CssStyleSheet.parse(".alien-local-btn { background-color: #445566; border-radius: 22px; }")
        alienContainer.addStyleSheet(localAlienSheet)
        expect(alienContainer.hasStyleSheet(localAlienSheet)).toBe(true)
        // Additional Alien stylesheet overrides $ApplicationStyleSheets when insertApplicationStyleSheets == 1
        expect(btnImpl.node.resolveVisualStyle().backgroundColor).toEqual(RgbaColor(0x44, 0x55, 0x66, 255))
        expect(kotlin.math.abs((btnImpl.node.resolveVisualStyle().borderRadiusPx) - (22f)) <= (0.01f)).toBe(true)

        // 4. Setting insertApplicationStyleSheets = 2 places $ApplicationStyleSheets AFTER localAlienSheet
        alienContainer.insertApplicationStyleSheets = 2
        expect(alienContainer.insertApplicationStyleSheets).toEqual(2)
        expect(btnImpl.node.resolveVisualStyle().backgroundColor).toEqual(RgbaColor(0x11, 0x22, 0x33, 255))
        expect(kotlin.math.abs((btnImpl.node.resolveVisualStyle().borderRadiusPx) - (14f)) <= (0.01f)).toBe(true)

        // 5. Setting insertApplicationStyleSheets = 0 places $ApplicationStyleSheets BEFORE Bootstrap
        alienContainer.removeStyleSheet(localAlienSheet)
        alienContainer.insertApplicationStyleSheets = 0
        // Bootstrap (.btn-danger) overrides $ApplicationStyleSheets when insertApplicationStyleSheets == 0
        expect(btnImpl.node.resolveVisualStyle().backgroundColor).toEqual(AlienBootstrapThemeTokens.DANGER)

        // 6. Setting insertApplicationStyleSheets = -1 disables $ApplicationStyleSheets completely
        alienContainer.addStyleSheet(localAlienSheet)
        alienContainer.insertApplicationStyleSheets = -1
        expect(alienContainer.insertApplicationStyleSheets).toEqual(-1)
        expect(btnImpl.node.resolveVisualStyle().backgroundColor).toEqual(RgbaColor(0x44, 0x55, 0x66, 255))
        expect(kotlin.math.abs((btnImpl.node.resolveVisualStyle().borderRadiusPx) - (22f)) <= (0.01f)).toBe(true)

        expect(alienContainer.removeStyleSheet(localAlienSheet)).toBe(true)
        expect(alienContainer.hasStyleSheet(localAlienSheet)).toBe(false)
        expect(btnImpl.node.resolveVisualStyle().backgroundColor).toEqual(AlienBootstrapThemeTokens.DANGER)

    }
}
