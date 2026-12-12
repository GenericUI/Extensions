package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.system.BackendTarget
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

private class Wave22HostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "wave22-inline-percentage-height-host"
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
val alienWave22InlinePercentageHeightAxisSuite: JestSuiteNode = jestSuite("AlienWave22InlinePercentageHeightAxisTest") {

    it("inline-flex child with height 100 percent resolves against definite parent height and vertically centers grandchild") {
        val session = AlienRenderSession(Wave22HostFactory(), 400, 200, offscreenOnly = true)
        session.styleSheets.clear()

        val li = AlienWidgetNode(tagName = "li", session = session).apply {
            computedStyle = ComputedStyle(
                width = CssLength.px(81),
                height = CssLength.px(32)
            )
        }
        val a = AlienWidgetNode(tagName = "a", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.INLINE_FLEX,
                alignItems = AlignItems.CENTER,
                height = CssLength.percent(100)
            )
        }
        val span = AlienWidgetNode(tagName = "span", session = session).apply {
            computedStyle = ComputedStyle(
                width = CssLength.px(55),
                height = CssLength.px(24)
            )
        }
        a.addChild(span)
        li.addChild(a)
        session.rootNode.addChild(li)

        AlienLayoutEngine.layoutTree(session.rootNode, 400f, 200f)

        expect(li.resolveVisualStyle().display).toBe("list-item")
        expect(a.bounds.height).toBe(32)
        expect(span.bounds.y).toBe(a.bounds.y + 4)
    }

    it("inline-block child with percentage height resolves against definite parent height rather than parent width") {
        val session = AlienRenderSession(Wave22HostFactory(), 400, 200, offscreenOnly = true)
        session.styleSheets.clear()

        val div = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.px(120),
                height = CssLength.px(40)
            )
        }
        val child = AlienWidgetNode(tagName = "span", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.INLINE_BLOCK,
                width = CssLength.px(50),
                height = CssLength.percent(50)
            )
        }
        div.addChild(child)
        session.rootNode.addChild(div)

        AlienLayoutEngine.layoutTree(session.rootNode, 400f, 200f)

        expect(child.bounds.height).toBe(20)
    }

    it("inline-flex child with height 100 percent falls back to content height when parent height is auto") {
        val session = AlienRenderSession(Wave22HostFactory(), 400, 200, offscreenOnly = true)
        session.styleSheets.clear()

        val div = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.px(120),
                height = CssLength.AUTO
            )
        }
        val child = AlienWidgetNode(tagName = "a", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.INLINE_FLEX,
                height = CssLength.percent(100)
            )
        }
        val span = AlienWidgetNode(tagName = "span", session = session).apply {
            computedStyle = ComputedStyle(
                width = CssLength.px(55),
                height = CssLength.px(24)
            )
        }
        child.addChild(span)
        div.addChild(child)
        session.rootNode.addChild(div)

        AlienLayoutEngine.layoutTree(session.rootNode, 400f, 200f)

        expect(child.bounds.height).toBe(24)
    }
}
