package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssGridArea
import com.nexustools.genericui.style.css.CssGridRepeatCount
import com.nexustools.genericui.style.css.CssGridTemplateAreas
import com.nexustools.genericui.style.css.CssGridTrackList
import com.nexustools.genericui.style.css.CssGridTrackSize
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class Wave8GridMinMaxRegressionHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "wave8-grid-minmax-regression-host"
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
val alienWave8GridMinMaxRegressionSuite: JestSuiteNode = jestSuite("AlienWave8GridMinMaxRegressionTest") {

    it("definite 1270px grid with implicit auto column wraps long multi-word text container to 1270px instead of 2400px") {
        val session = AlienRenderSession(Wave8GridMinMaxRegressionHostFactory(), 1270, 400, offscreenOnly = true)
        session.styleSheets.clear()

        val main = AlienWidgetNode(tagName = "main", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.px(1270)
            )
        }
        val grid = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.GRID
            )
        }
        val wrapper = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                marginLeft = CssLength.AUTO,
                marginRight = CssLength.AUTO
            )
        }
        val heroText = AlienWidgetNode(tagName = "#text", session = session).apply {
            customMeasure = { maxW, _, _ ->
                when {
                    maxW == 0 || maxW > 2000 -> Size(2400, 24)
                    maxW == 1 -> Size(110, 240)
                    else -> Size(minOf(1200, maxW), 48)
                }
            }
        }
        wrapper.addChild(heroText)
        grid.addChild(wrapper)
        main.addChild(grid)
        session.rootNode.addChild(main)

        AlienLayoutEngine.layoutTree(session.rootNode, 1270f, 400f)

        expect(grid.bounds.width).toBe(1270)
        expect(wrapper.bounds.width).toBe(1270)
        expect(wrapper.bounds.width <= 1270).toBe(true)
        expect(wrapper.bounds.height).toBe(48)
    }

    it("definite 1200px repeat(3, 1fr) grid with w-full children resolves columns to 400px without Int.MAX_VALUE overflow") {
        val session = AlienRenderSession(Wave8GridMinMaxRegressionHostFactory(), 1200, 400, offscreenOnly = true)
        session.styleSheets.clear()

        val grid = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                width = CssLength.px(1200),
                gridTemplateColumns = CssGridTrackList(
                    tracks = listOf(
                        CssGridTrackSize.Repeat(
                            CssGridRepeatCount.Fixed(3),
                            listOf(CssGridTrackSize.Fixed(CssLength.fr(1)))
                        )
                    )
                )
            )
        }
        val items = List(3) {
            val item = AlienWidgetNode(tagName = "div", session = session)
            val fullChild = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    display = CssDisplay.BLOCK,
                    width = CssLength.PERCENT_100,
                    height = CssLength.px(40)
                )
            }
            item.addChild(fullChild)
            grid.addChild(item)
            item to fullChild
        }
        session.rootNode.addChild(grid)

        // Also verify an indefinite inline-grid with 100%-width items never explodes to Int.MAX_VALUE / 4
        val inlineGrid = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.INLINE_GRID,
                gridTemplateColumns = CssGridTrackList(
                    tracks = listOf(
                        CssGridTrackSize.Repeat(
                            CssGridRepeatCount.Fixed(3),
                            listOf(CssGridTrackSize.Fixed(CssLength.fr(1)))
                        )
                    )
                )
            )
        }
        repeat(3) {
            val wFullItem = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    display = CssDisplay.BLOCK,
                    width = CssLength.PERCENT_100
                )
            }
            wFullItem.addChild(
                AlienWidgetNode(tagName = "div", session = session).apply {
                    computedStyle = ComputedStyle(
                        display = CssDisplay.BLOCK,
                        width = CssLength.PERCENT_100,
                        height = CssLength.px(20)
                    )
                }
            )
            inlineGrid.addChild(wFullItem)
        }
        session.rootNode.addChild(inlineGrid)

        AlienLayoutEngine.layoutTree(session.rootNode, 1200f, 400f)

        expect(grid.bounds.width).toBe(1200)
        for ((idx, pair) in items.withIndex()) {
            val (item, fullChild) = pair
            expect(item.bounds.width).toBe(400)
            expect(item.bounds.x).toBe(idx * 400)
            expect(fullChild.bounds.width).toBe(400)
        }
        expect(inlineGrid.bounds.width < 1000).toBe(true)
    }

    it("min-content minmax(0, auto) min-content grid inside inline-flex button stays compact with no column overlap") {
        val session = AlienRenderSession(Wave8GridMinMaxRegressionHostFactory(), 800, 200, offscreenOnly = true)
        session.styleSheets.clear()

        val button = AlienWidgetNode(tagName = "button", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.INLINE_FLEX,
                flexDirection = FlexDirection.ROW,
                flexWrap = FlexWrap.NOWRAP
            )
        }
        val grid = AlienWidgetNode(tagName = "span", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                gridTemplateColumns = CssGridTrackList(
                    tracks = listOf(
                        CssGridTrackSize.Fixed(CssLength.MIN_CONTENT),
                        CssGridTrackSize.MinMax(CssLength.px(0), CssLength.AUTO),
                        CssGridTrackSize.Fixed(CssLength.MIN_CONTENT)
                    )
                ),
                gridTemplateAreas = CssGridTemplateAreas(
                    rows = listOf(listOf("leadingVisual", "text", "trailingVisual"))
                )
            )
        }
        val leadingVisual = AlienWidgetNode(tagName = "span", session = session).apply {
            computedStyle = ComputedStyle(
                gridArea = CssGridArea.Named("leadingVisual"),
                marginRight = CssLength.px(8)
            )
            addChild(
                AlienWidgetNode(tagName = "svg", session = session).apply {
                    intrinsicWidth = 16f
                    intrinsicHeight = 16f
                }
            )
        }
        val text = AlienWidgetNode(tagName = "span", session = session).apply {
            computedStyle = ComputedStyle(
                gridArea = CssGridArea.Named("text"),
                marginRight = CssLength.px(8)
            )
            addChild(
                AlienWidgetNode(tagName = "#text", session = session).apply {
                    customMeasure = { availW, _, _ ->
                        Size(if (availW > 0) minOf(90, availW) else 90, 18)
                    }
                }
            )
        }
        val trailingVisual = AlienWidgetNode(tagName = "span", session = session).apply {
            computedStyle = ComputedStyle(
                gridArea = CssGridArea.Named("trailingVisual")
            )
            addChild(
                AlienWidgetNode(tagName = "span", session = session).apply {
                    addChild(
                        AlienWidgetNode(tagName = "#text", session = session).apply {
                            customMeasure = { availW, _, _ ->
                                Size(if (availW > 0) minOf(42, availW) else 42, 16)
                            }
                        }
                    )
                }
            )
        }
        grid.addChild(leadingVisual)
        grid.addChild(text)
        grid.addChild(trailingVisual)
        button.addChild(grid)
        session.rootNode.addChild(button)

        AlienLayoutEngine.layoutTree(session.rootNode, 800f, 200f)

        expect(leadingVisual.bounds.width).toBe(16)
        expect(text.bounds.width).toBe(90)
        expect(trailingVisual.bounds.width).toBe(42)
        expect(text.bounds.x >= leadingVisual.bounds.right + 8).toBe(true)
        expect(trailingVisual.bounds.x >= text.bounds.right + 8).toBe(true)
        expect(button.bounds.width >= 164).toBe(true)
        expect(button.bounds.width < 250).toBe(true)
    }
}
