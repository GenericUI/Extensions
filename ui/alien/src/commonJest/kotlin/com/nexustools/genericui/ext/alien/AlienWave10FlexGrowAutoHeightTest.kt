package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.css.CssAlignContent
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class Wave10FlexGrowAutoHeightHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "wave10-flex-grow-auto-height-host"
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

private fun makeWave10WrappingTextNode(
    session: AlienRenderSession,
    singleLineWidth: Int = 900,
    lineHeight: Int = 24,
    wordCount: Int = 20
): AlienWidgetNode = AlienWidgetNode(tagName = "#text", session = session).apply {
    customMeasure = { maxW, _, _ ->
        when {
            maxW <= 0 -> Size(singleLineWidth, lineHeight)
            maxW == 1 -> Size(60, wordCount * lineHeight)
            else -> {
                val lines = ((singleLineWidth + maxW - 1) / maxW).coerceAtLeast(1)
                Size(minOf(singleLineWidth, maxW), lines * lineHeight)
            }
        }
    }
}

@JestSuite
val alienWave10FlexGrowAutoHeightSuite: JestSuiteNode = jestSuite("AlienWave10FlexGrowAutoHeightTest") {

    it("block flex row with flex 1 1 0 and width 100pct child wraps text at grown 700px width instead of 1px") {
        val session = AlienRenderSession(Wave10FlexGrowAutoHeightHostFactory(), 1000, 800, offscreenOnly = true)
        session.styleSheets.clear()

        val flexRow = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.ROW,
                flexWrap = FlexWrap.WRAP,
                width = CssLength.px(1000)
            )
        }
        val flexGrowChild = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                flexGrow = 1f,
                flexShrink = 1f,
                flexBasis = CssLength.px(0),
                width = CssLength.PERCENT_100
            )
        }
        val wrappingText = makeWave10WrappingTextNode(
            session = session,
            singleLineWidth = 900,
            lineHeight = 24,
            wordCount = 20
        )
        flexGrowChild.addChild(wrappingText)

        val fixedSidebar = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.px(300),
                height = CssLength.px(40)
            )
        }

        flexRow.addChild(flexGrowChild)
        flexRow.addChild(fixedSidebar)
        session.rootNode.addChild(flexRow)

        val engine = AlienLayoutEngine()
        val measured = engine.measureNode(flexRow, 1000, 800)
        // 900px text wrapped into 700px grown width takes 2 lines (48px), never 1px-crushed 480px
        expect(measured.height).toBe(48)

        engine.measureNode(session.rootNode, 1000, 800)
        engine.arrangeNode(session.rootNode, Rect(0, 0, 1000, 800))

        expect(flexGrowChild.bounds.width).toBe(700)
        expect(flexGrowChild.bounds.height).toBe(48)
        expect(fixedSidebar.bounds.x).toBe(700)
        expect(fixedSidebar.bounds.width).toBe(300)
        expect(flexRow.bounds.height).toBe(48)
    }

    it("SplitPageLayout wrapping header and PageLayoutContent avoids phantom align-content stretch height") {
        val session = AlienRenderSession(Wave10FlexGrowAutoHeightHostFactory(), 1000, 800, offscreenOnly = true)
        session.styleSheets.clear()

        val splitPageLayout = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.ROW,
                flexWrap = FlexWrap.WRAP,
                alignContent = CssAlignContent.STRETCH,
                width = CssLength.px(1000)
            )
        }

        val header = AlienWidgetNode(tagName = "header", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.PERCENT_100
            )
        }
        header.addChild(
            AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    display = CssDisplay.BLOCK,
                    width = CssLength.PERCENT_100,
                    height = CssLength.px(68)
                )
            }
        )

        val pageLayoutContent = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.ROW,
                flexWrap = FlexWrap.WRAP,
                flexGrow = 1f,
                flexShrink = 1f,
                flexBasis = CssLength.PERCENT_100,
                width = CssLength.PERCENT_100
            )
        }
        val mainPane = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                flexGrow = 1f,
                flexShrink = 1f,
                flexBasis = CssLength.px(0),
                width = CssLength.PERCENT_100
            )
        }
        mainPane.addChild(
            makeWave10WrappingTextNode(
                session = session,
                singleLineWidth = 900,
                lineHeight = 24,
                wordCount = 20
            )
        )
        val sidebarPane = AlienWidgetNode(tagName = "aside", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.px(300),
                height = CssLength.px(40)
            )
        }
        pageLayoutContent.addChild(mainPane)
        pageLayoutContent.addChild(sidebarPane)

        splitPageLayout.addChild(header)
        splitPageLayout.addChild(pageLayoutContent)
        session.rootNode.addChild(splitPageLayout)

        val engine = AlienLayoutEngine()
        engine.measureNode(session.rootNode, 1000, 800)
        engine.arrangeNode(session.rootNode, Rect(0, 0, 1000, 800))

        expect(header.bounds.height).toBe(68)
        expect(pageLayoutContent.bounds.y).toBe(68)
        expect(pageLayoutContent.bounds.height).toBe(48)
        expect(mainPane.bounds.width).toBe(700)
        expect(sidebarPane.bounds.x).toBe(700)
        expect(splitPageLayout.bounds.height).toBe(116)
    }

    it("inline-flex container with flex 1 1 0 wrapping text child does not crush child to 1px during measurement") {
        val session = AlienRenderSession(Wave10FlexGrowAutoHeightHostFactory(), 1000, 400, offscreenOnly = true)
        session.styleSheets.clear()

        val inlineFlex = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.INLINE_FLEX,
                flexDirection = FlexDirection.ROW,
                flexWrap = FlexWrap.WRAP
            )
        }
        val growChild = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                flexGrow = 1f,
                flexShrink = 1f,
                flexBasis = CssLength.px(0)
            )
        }
        growChild.addChild(
            makeWave10WrappingTextNode(
                session = session,
                singleLineWidth = 400,
                lineHeight = 24,
                wordCount = 12
            )
        )
        val trailingChild = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.px(200),
                height = CssLength.px(24)
            )
        }

        inlineFlex.addChild(growChild)
        inlineFlex.addChild(trailingChild)
        session.rootNode.addChild(inlineFlex)

        val engine = AlienLayoutEngine()
        val measured = engine.measureNode(inlineFlex, 1000, 400)
        expect(measured.width).toBe(600)
        expect(measured.height).toBe(24)

        engine.measureNode(session.rootNode, 1000, 400)
        engine.arrangeNode(session.rootNode, Rect(0, 0, 1000, 400))
        expect(inlineFlex.bounds.width).toBe(600)
        expect(inlineFlex.bounds.height).toBe(24)
        expect(growChild.bounds.width).toBe(400)
        expect(growChild.bounds.height).toBe(24)
    }
}
