package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.AlignSelf
import com.nexustools.genericui.enums.bootstrap.BorderRadiusStyle
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.bootstrap.TextAlignment
import com.nexustools.genericui.enums.css.CssAlignContent
import com.nexustools.genericui.enums.css.CssBoxSizing
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssGridAutoFlow
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.enums.css.CssWhiteSpace
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.style.mapper.BootstrapStyleSnapshot
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssAspectRatio
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssGridTrackList
import com.nexustools.genericui.style.css.CssGridTrackSize
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class W5AlienLayoutHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "w5-alien-layout-host"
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
val alienWave5CoverageLayoutAndStyleSuite: JestSuiteNode = jestSuite("AlienWave5CoverageLayoutAndStyleTest") {

    test("AlienCssStyleResolver Bootstrap alerts, badges, cards, form-controls, navbar, and dark ancestor chain") {
        val session = AlienRenderSession(W5AlienLayoutHostFactory(), 800, 600, offscreenOnly = true)
        session.themeMode = ThemeMode.DARK
        val ancSheet = CssStyleSheet.parse("body.bs-theme-dark #w5-parent .w5-badge { opacity: 0.85; }")
        session.styleSheets.add(AlienPrecompiledBootstrapStyleSheet.wrapCssStyleSheet(ancSheet, "w5-anc"))

        val bodyNode = AlienWidgetNode(tagName = "body", session = session).apply {
            attributes["data-bs-theme"] = "dark"
            styleSnapshot = BootstrapStyleSnapshot(customClasses = setOf("bs-theme-dark"))
        }
        val parentNode = AlienWidgetNode(tagName = "div", session = session).apply {
            attributes["id"] = "w5-parent"
        }
        val alertNode = AlienWidgetNode(componentClassPrefix = "alert", tagName = "div", session = session).apply {
            styleSnapshot = BootstrapStyleSnapshot(type = BootstrapType.WARNING)
        }
        val badgeNode = AlienWidgetNode(componentClassPrefix = "badge", tagName = "span", session = session).apply {
            styleSnapshot = BootstrapStyleSnapshot(
                customClasses = setOf("w5-badge", "rounded-pill"),
                borderRadius = BorderRadiusStyle.PILL
            )
        }
        val cardNode = AlienWidgetNode(componentClassPrefix = "card", tagName = "div", session = session)
        val formNode = AlienWidgetNode(componentClassPrefix = "form-control", tagName = "input", session = session).apply {
            styleSnapshot = BootstrapStyleSnapshot(
                backgroundType = BootstrapType.INFO,
                textColorType = BootstrapType.LIGHT,
                borderType = BootstrapType.PRIMARY
            )
        }
        val navbarNode = AlienWidgetNode(componentClassPrefix = "navbar", tagName = "nav", session = session)

        parentNode.addChild(alertNode)
        parentNode.addChild(badgeNode)
        parentNode.addChild(cardNode)
        parentNode.addChild(formNode)
        parentNode.addChild(navbarNode)
        bodyNode.addChild(parentNode)
        session.rootNode.addChild(bodyNode)

        val alertStyle = alertNode.resolveVisualStyle()
        val badgeStyle = badgeNode.resolveVisualStyle()
        val cardStyle = cardNode.resolveVisualStyle()
        val formStyle = formNode.resolveVisualStyle()
        val navStyle = navbarNode.resolveVisualStyle()

        expect(alertStyle.borderWidthPx).toBe(1f)
        expect(badgeStyle.borderRadiusPx >= 999f).toBe(true)
        expect(badgeStyle.opacity).toBe(0.85f)
        expect(cardStyle.darkTheme).toBe(true)
        expect(formStyle.borderWidthPx >= 1f).toBe(true)
        expect(navStyle.darkTheme).toBe(true)
    }

    test("AlienGridLayoutSolver justify/alignContent/content-box and AlienFlexLayoutSolver multi-line wrap & auto margins") {
        val session = AlienRenderSession(W5AlienLayoutHostFactory(), 400, 400, offscreenOnly = true)
        session.styleSheets.clear()

        // Empty grid early return
        val emptyGrid = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(display = CssDisplay.GRID, width = CssLength.px(200), height = CssLength.px(100))
        }

        // Grid with CENTER, BETWEEN, AROUND, EVENLY and content-box items + aspect-ratio
        for (justify in listOf(JustifyContent.CENTER, JustifyContent.END, JustifyContent.BETWEEN, JustifyContent.AROUND, JustifyContent.EVENLY)) {
            val grid = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    display = CssDisplay.GRID,
                    width = CssLength.px(320),
                    height = CssLength.px(240),
                    gridTemplateColumns = CssGridTrackList(listOf(CssGridTrackSize.Fixed(CssLength.px(60)), CssGridTrackSize.Fixed(CssLength.px(60)))),
                    gridTemplateRows = CssGridTrackList(listOf(CssGridTrackSize.Fixed(CssLength.px(40)), CssGridTrackSize.Fixed(CssLength.px(40)))),
                    gridAutoFlow = CssGridAutoFlow.ROW,
                    justifyContent = justify,
                    alignContent = CssAlignContent.SPACE_BETWEEN
                )
            }
            val item1 = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    boxSizing = CssBoxSizing.CONTENT_BOX,
                    padding = CssEdgeLengths.px(4f),
                    width = CssLength.px(40),
                    minWidth = CssLength.px(30),
                    maxWidth = CssLength.px(80),
                    height = CssLength.px(24),
                    minHeight = CssLength.px(20),
                    maxHeight = CssLength.px(50),
                    alignSelf = AlignSelf.CENTER
                )
            }
            val item2 = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    width = CssLength.px(50),
                    aspectRatio = CssAspectRatio(2f, 1f),
                    alignSelf = AlignSelf.START
                )
            }
            val item3 = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(alignSelf = AlignSelf.STRETCH)
                customMeasure = { _, _, _ -> Size(35, 18) }
            }
            grid.addChild(item1)
            grid.addChild(item2)
            grid.addChild(item3)
            session.rootNode.addChild(grid)
        }

        // Flex multi-line wrap + auto margins + all justifyContent + nowrap min-content
        for (justify in listOf(JustifyContent.END, JustifyContent.BETWEEN, JustifyContent.AROUND, JustifyContent.EVENLY)) {
            val flex = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    display = CssDisplay.FLEX,
                    flexDirection = FlexDirection.ROW,
                    flexWrap = FlexWrap.WRAP,
                    width = CssLength.px(220),
                    height = CssLength.px(160),
                    justifyContent = justify,
                    alignContent = CssAlignContent.SPACE_BETWEEN,
                    alignItems = AlignItems.CENTER
                )
            }
            val a = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    width = CssLength.px(90),
                    height = CssLength.px(30),
                    marginLeft = CssLength.AUTO,
                    marginTop = CssLength.AUTO,
                    whiteSpace = CssWhiteSpace.NOWRAP
                )
            }
            val b = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(width = CssLength.px(90), height = CssLength.px(30))
            }
            val c = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(width = CssLength.px(90), height = CssLength.px(30))
            }
            flex.addChild(a)
            flex.addChild(b)
            flex.addChild(c)
            session.rootNode.addChild(flex)
        }
        session.rootNode.addChild(emptyGrid)
        session.layoutEngine.performLayout(session.rootNode, 400, 400)
        expect(emptyGrid.bounds.width).toBe(200)
        expect(session.rootNode.children.size > 5).toBe(true)
    }

    test("AlienLayoutEngine aspect-ratio, display:none bounds reset, Bootstrap .row col-*, and AlienInlineFormattingContext") {
        val session = AlienRenderSession(W5AlienLayoutHostFactory(), 480, 400, offscreenOnly = true)

        val row = AlienWidgetNode(tagName = "div", session = session).apply {
            styleSnapshot = BootstrapStyleSnapshot(customClasses = setOf("row"))
        }
        val colChild = AlienWidgetNode(tagName = "div", session = session).apply {
            styleSnapshot = BootstrapStyleSnapshot(customClasses = setOf("col-6"))
            computedStyle = ComputedStyle(height = CssLength.px(40))
        }
        row.addChild(colChild)

        val aspectBox = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.INLINE_BLOCK,
                height = CssLength.px(50),
                maxWidth = CssLength.px(150),
                aspectRatio = CssAspectRatio(2f, 1f)
            )
        }
        val hiddenBox = AlienWidgetNode(tagName = "div", session = session).apply {
            bounds = Rect(10, 10, 80, 40)
            computedStyle = ComputedStyle(display = CssDisplay.NONE)
        }

        // Inline formatting context: right-aligned + pre whitespace + left/right float exclusions
        val inlineHost = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.px(240),
                textAlign = TextAlignment.END,
                whiteSpace = CssWhiteSpace.PRE,
                fontStyle = com.nexustools.genericui.enums.css.CssFontStyle.ITALIC
            )
        }
        val leftFloat = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                floatSide = com.nexustools.genericui.enums.css.CssFloat.LEFT,
                width = CssLength.px(50),
                height = CssLength.px(30)
            )
        }
        val inlineSpan = AlienWidgetNode(tagName = "span", session = session).apply {
            inlineFlowText = "Hello   World"
            computedStyle = ComputedStyle(display = CssDisplay.INLINE, width = CssLength.px(120), height = CssLength.px(20))
        }
        inlineHost.addChild(leftFloat)
        inlineHost.addChild(inlineSpan)

        session.rootNode.addChild(row)
        session.rootNode.addChild(aspectBox)
        session.rootNode.addChild(hiddenBox)
        session.rootNode.addChild(inlineHost)
        session.layoutEngine.performLayout(session.rootNode, 480, 400)

        expect(hiddenBox.bounds).toEqual(Rect(0, 0, 0, 0))
        expect(aspectBox.bounds.width).toBe(100)
        expect(colChild.bounds.width).toBe(240)
        expect(inlineHost.bounds.height > 0).toBe(true)
    }
}
