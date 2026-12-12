package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssPosition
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
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class Wave45HostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "wave45-percentage-padding-margin-host"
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
val alienWave45PercentagePaddingAndMarginSuite: JestSuiteNode =
    jestSuite("AlienWave45PercentagePaddingAndMarginTest") {

        it("aspectRatioPaddingTopPercentExpandsBlockHeightAndPushesSiblingBelow") {
            val session = AlienRenderSession(Wave45HostFactory(), 800, 800, offscreenOnly = true)
            session.styleSheets.clear()

            val outer = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    display = CssDisplay.BLOCK,
                    width = CssLength.px(800)
                )
            }
            val aspectBox = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    display = CssDisplay.BLOCK,
                    position = CssPosition.RELATIVE,
                    paddingTop = CssLength.percent(56.25f)
                )
            }
            val absChild = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    display = CssDisplay.BLOCK,
                    position = CssPosition.ABSOLUTE,
                    top = CssLength.px(0),
                    right = CssLength.px(0),
                    bottom = CssLength.px(0),
                    left = CssLength.px(0)
                )
            }
            val belowSibling = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    display = CssDisplay.BLOCK,
                    height = CssLength.px(100)
                )
            }
            aspectBox.addChild(absChild)
            outer.addChild(aspectBox)
            outer.addChild(belowSibling)
            session.rootNode.addChild(outer)

            AlienLayoutEngine.layoutTree(session.rootNode, 800f, 800f)

            expect(aspectBox.bounds.width).toBe(800)
            expect(aspectBox.bounds.height).toBe(450)
            expect(absChild.bounds.width).toBe(800)
            expect(absChild.bounds.height).toBe(450)
            expect(belowSibling.bounds.y).toBe(450)
        }

        it("aspectRatioPaddingTopPercentInsideFlexGrowColumnResolvesAgainstGrownWidth") {
            val session = AlienRenderSession(Wave45HostFactory(), 1000, 800, offscreenOnly = true)
            session.styleSheets.clear()

            val columns = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    display = CssDisplay.FLEX,
                    flexDirection = FlexDirection.ROW,
                    width = CssLength.px(1000),
                    alignItems = AlignItems.START
                )
            }
            val primary = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    display = CssDisplay.BLOCK,
                    flexGrow = 1f,
                    flexBasis = CssLength.px(0)
                )
            }
            val playerWrap = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(display = CssDisplay.BLOCK)
            }
            val aspectBox = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    display = CssDisplay.BLOCK,
                    position = CssPosition.RELATIVE,
                    paddingTop = CssLength.percent(56.25f)
                )
            }
            val absChild = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    display = CssDisplay.BLOCK,
                    position = CssPosition.ABSOLUTE,
                    top = CssLength.px(0),
                    right = CssLength.px(0),
                    bottom = CssLength.px(0),
                    left = CssLength.px(0)
                )
            }
            val below = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    display = CssDisplay.BLOCK,
                    height = CssLength.px(120)
                )
            }
            val secondary = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    display = CssDisplay.BLOCK,
                    width = CssLength.px(200),
                    height = CssLength.px(300)
                )
            }

            aspectBox.addChild(absChild)
            playerWrap.addChild(aspectBox)
            primary.addChild(playerWrap)
            primary.addChild(below)
            columns.addChild(primary)
            columns.addChild(secondary)
            session.rootNode.addChild(columns)

            AlienLayoutEngine.layoutTree(session.rootNode, 1000f, 800f)

            expect(primary.bounds.width).toBe(800)
            expect(aspectBox.bounds.width).toBe(800)
            expect(aspectBox.bounds.height).toBe(450)
            expect(below.bounds.y).toBe(450)
        }

        it("percentageVerticalMarginsResolveAgainstContainingBlockWidth") {
            val session = AlienRenderSession(Wave45HostFactory(), 600, 400, offscreenOnly = true)
            session.styleSheets.clear()

            val container = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    display = CssDisplay.BLOCK,
                    width = CssLength.px(600)
                )
            }
            val child = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    display = CssDisplay.BLOCK,
                    width = CssLength.px(100),
                    height = CssLength.px(50),
                    marginTop = CssLength.percent(10),
                    marginLeft = CssLength.percent(5)
                )
            }
            container.addChild(child)
            session.rootNode.addChild(container)

            AlienLayoutEngine.layoutTree(session.rootNode, 600f, 400f)

            expect(child.bounds.y).toBe(60)
            expect(child.bounds.x).toBe(30)
        }
    }
