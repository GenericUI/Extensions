package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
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

private class Wave21HostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "wave21-zero-height-flex-center-host"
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
val alienWave21ExplicitZeroHeightAndFlexCenterOverflowSuite: JestSuiteNode = jestSuite("AlienWave21ExplicitZeroHeightAndFlexCenterOverflowTest") {

    it("explicit height 0px on block child ignores intrinsicHeight and advances sibling to container y") {
        val session = AlienRenderSession(Wave21HostFactory(), 400, 200, offscreenOnly = true)
        session.styleSheets.clear()

        val container = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.px(200),
                height = CssLength.px(100)
            )
        }
        val child1 = AlienWidgetNode(tagName = "div", session = session).apply {
            intrinsicHeight = 20f
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                height = CssLength.px(0)
            )
        }
        val child2 = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                height = CssLength.px(21)
            )
        }
        container.addChild(child1)
        container.addChild(child2)
        session.rootNode.addChild(container)

        AlienLayoutEngine.layoutTree(session.rootNode, 400f, 200f)

        expect(child1.bounds.height).toBe(0)
        expect(child2.bounds.y).toBe(container.bounds.y)
    }

    it("explicit width 0px on horizontal flex child ignores intrinsicWidth and places next child at container x") {
        val session = AlienRenderSession(Wave21HostFactory(), 400, 200, offscreenOnly = true)
        session.styleSheets.clear()

        val container = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.ROW,
                flexWrap = FlexWrap.NOWRAP,
                width = CssLength.px(200),
                height = CssLength.px(40)
            )
        }
        val child1 = AlienWidgetNode(tagName = "div", session = session).apply {
            intrinsicWidth = 50f
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.px(0)
            )
        }
        val child2 = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.px(60),
                height = CssLength.px(20)
            )
        }
        container.addChild(child1)
        container.addChild(child2)
        session.rootNode.addChild(container)

        AlienLayoutEngine.layoutTree(session.rootNode, 400f, 200f)

        expect(child1.bounds.width).toBe(0)
        expect(child2.bounds.x).toBe(container.bounds.x)
    }

    it("signed flex cross-axis centering offsets overflowing child negatively while cross auto margins clamp to zero") {
        val session = AlienRenderSession(Wave21HostFactory(), 400, 200, offscreenOnly = true)
        session.styleSheets.clear()

        val centeredRow = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.ROW,
                flexWrap = FlexWrap.NOWRAP,
                alignItems = AlignItems.CENTER,
                width = CssLength.px(200),
                height = CssLength.px(32),
                marginTop = CssLength.px(10)
            )
        }
        val centeredChild = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.px(60),
                height = CssLength.px(40)
            )
        }
        centeredRow.addChild(centeredChild)

        val autoMarginRow = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.ROW,
                flexWrap = FlexWrap.NOWRAP,
                alignItems = AlignItems.CENTER,
                width = CssLength.px(200),
                height = CssLength.px(32),
                marginTop = CssLength.px(20)
            )
        }
        val autoMarginChild = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.px(60),
                height = CssLength.px(40),
                marginTop = CssLength.AUTO,
                marginBottom = CssLength.AUTO
            )
        }
        autoMarginRow.addChild(autoMarginChild)

        session.rootNode.addChild(centeredRow)
        session.rootNode.addChild(autoMarginRow)

        AlienLayoutEngine.layoutTree(session.rootNode, 400f, 200f)

        expect(centeredChild.bounds.y).toBe(centeredRow.bounds.y - 4)
        expect(autoMarginChild.bounds.y).toBe(autoMarginRow.bounds.y)
    }
}
