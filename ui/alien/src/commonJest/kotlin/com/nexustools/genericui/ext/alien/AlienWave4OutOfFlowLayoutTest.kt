package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssListStyleType
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.alien.impl.TextAlienImpl
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class Wave4OutOfFlowHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "wave4-out-of-flow-host"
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
val alienWave4OutOfFlowLayoutSuite: JestSuiteNode = jestSuite("AlienWave4OutOfFlowLayoutTest") {

    it("stacked li elements containing only position absolute anchors collapse to height 0 inside offscreen ul at top -320") {
        val session = AlienRenderSession(Wave4OutOfFlowHostFactory(), 1280, 668, offscreenOnly = true)
        session.styleSheets.clear()

        val ul = AlienWidgetNode(tagName = "ul", session = session).apply {
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                top = CssLength.px(-320),
                listStyleType = CssListStyleType.NONE
            )
        }

        val li1 = AlienWidgetNode(tagName = "li", session = session)
        val a1 = AlienWidgetNode(tagName = "a", session = session).apply {
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                top = CssLength.px(0),
                backgroundColor = RgbaColor.RED
            )
        }
        a1.addChild(TextAlienImpl(tagName = "span", session = session).apply { setText("Skip to main content") }.node)
        li1.addChild(a1)

        val li2 = AlienWidgetNode(tagName = "li", session = session)
        val a2 = AlienWidgetNode(tagName = "a", session = session).apply {
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                top = CssLength.px(0),
                backgroundColor = RgbaColor.RED
            )
        }
        a2.addChild(TextAlienImpl(tagName = "span", session = session).apply { setText("Skip to search") }.node)
        li2.addChild(a2)

        ul.addChild(li1)
        ul.addChild(li2)
        session.rootNode.addChild(ul)

        session.forceFullRepaint()

        expect(li1.bounds.height).toBe(0)
        expect(li2.bounds.height).toBe(0)
        expect(ul.bounds.height).toBe(0)
        expect(ul.bounds.y).toBe(-320)
        expect(li1.bounds.y).toBe(-320)
        expect(li2.bounds.y).toBe(-320)
        expect(a1.bounds.y).toBe(-320)
        expect(a2.bounds.y).toBe(-320)

        // Neither offscreen skip link may bleed into visible viewport (e.g. y = 348)
        val buf = session.offscreenBuffer
        expect(buf.getPixel(10, 348).a).toBe(0)
        expect(buf.getPixel(10, 10).a).toBe(0)
    }

    it("alien-root and page containers with only position absolute children still expand to viewport innerAvailW x innerAvailH") {
        val rootOnlySession = AlienRenderSession(Wave4OutOfFlowHostFactory(), 1280, 668, offscreenOnly = true)
        rootOnlySession.styleSheets.clear()

        val rootAbsChild = AlienWidgetNode(tagName = "div", session = rootOnlySession).apply {
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                top = CssLength.px(24),
                left = CssLength.px(32),
                width = CssLength.px(120),
                height = CssLength.px(40)
            )
        }
        rootOnlySession.rootNode.addChild(rootAbsChild)
        AlienLayoutEngine.layoutTree(rootOnlySession.rootNode, 1280f, 668f)

        expect(rootOnlySession.rootNode.bounds.width).toBe(1280)
        expect(rootOnlySession.rootNode.bounds.height).toBe(668)
        expect(rootAbsChild.bounds.x).toBe(32)
        expect(rootAbsChild.bounds.y).toBe(24)

        val pageSession = AlienRenderSession(Wave4OutOfFlowHostFactory(), 1280, 668, offscreenOnly = true)
        pageSession.styleSheets.clear()

        val pageNode = AlienWidgetNode(componentClassPrefix = "page", tagName = "div", session = pageSession)
        val pageAbsChild = AlienWidgetNode(tagName = "div", session = pageSession).apply {
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                right = CssLength.px(20),
                bottom = CssLength.px(16),
                width = CssLength.px(100),
                height = CssLength.px(50)
            )
        }
        pageNode.addChild(pageAbsChild)
        pageSession.rootNode.addChild(pageNode)
        AlienLayoutEngine.layoutTree(pageSession.rootNode, 1280f, 668f)

        expect(pageNode.bounds.width).toBe(1280)
        expect(pageNode.bounds.height).toBe(668)
        expect(pageAbsChild.bounds.x).toBe(1160)
        expect(pageAbsChild.bounds.y).toBe(602)
    }

    it("div with explicit height 120px and only an absolute child preserves height 120") {
        val session = AlienRenderSession(Wave4OutOfFlowHostFactory(), 1280, 668, offscreenOnly = true)
        session.styleSheets.clear()

        val box = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                position = CssPosition.RELATIVE,
                height = CssLength.px(120)
            )
        }
        val absChild = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                position = CssPosition.ABSOLUTE,
                top = CssLength.px(15),
                left = CssLength.px(25),
                width = CssLength.px(80),
                height = CssLength.px(40)
            )
        }
        box.addChild(absChild)

        val fixedOnlyBox = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(display = CssDisplay.BLOCK)
        }
        val fixedChild = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                position = CssPosition.FIXED,
                top = CssLength.px(10),
                left = CssLength.px(10),
                width = CssLength.px(60),
                height = CssLength.px(30)
            )
        }
        fixedOnlyBox.addChild(fixedChild)

        session.rootNode.addChild(box)
        session.rootNode.addChild(fixedOnlyBox)

        AlienLayoutEngine.layoutTree(session.rootNode, 1280f, 668f)

        expect(box.bounds.width).toBe(1280)
        expect(box.bounds.height).toBe(120)
        expect(absChild.bounds.x).toBe(25)
        expect(absChild.bounds.y).toBe(15)
        expect(fixedOnlyBox.bounds.width).toBe(1280)
        expect(fixedOnlyBox.bounds.height).toBe(0)
        expect(fixedOnlyBox.bounds.y).toBe(120)
    }
}
