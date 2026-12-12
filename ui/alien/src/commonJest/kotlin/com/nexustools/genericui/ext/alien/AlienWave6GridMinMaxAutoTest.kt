package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssWhiteSpace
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
import com.nexustools.genericui.style.css.CssGridTemplateAreas
import com.nexustools.genericui.style.css.CssGridTrackList
import com.nexustools.genericui.style.css.CssGridTrackSize
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class Wave6GridMinMaxAutoHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "wave6-grid-minmax-auto-host"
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
val alienWave6GridMinMaxAutoSuite: JestSuiteNode = jestSuite("AlienWave6GridMinMaxAutoTest") {

    it("flex row child with display grid min-content minmax(0, auto) min-content measures and arranges without icon-label overlap") {
        val session = AlienRenderSession(Wave6GridMinMaxAutoHostFactory(), 400, 200, offscreenOnly = true)
        session.styleSheets.clear()

        val flexRow = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.ROW,
                flexWrap = FlexWrap.NOWRAP,
                width = CssLength.px(400)
            )
        }
        val gridButton = AlienWidgetNode(tagName = "button", session = session).apply {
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
                width = CssLength.px(16),
                height = CssLength.px(16),
                marginRight = CssLength.px(8)
            )
        }
        val label = AlienWidgetNode(tagName = "span", session = session).apply {
            computedStyle = ComputedStyle(
                gridArea = CssGridArea.Named("text"),
                whiteSpace = CssWhiteSpace.NOWRAP
            )
            customMeasure = { availW, _, _ ->
                Size(if (availW > 0) minOf(90, availW) else 90, 20)
            }
        }

        gridButton.addChild(leadingVisual)
        gridButton.addChild(label)
        flexRow.addChild(gridButton)
        session.rootNode.addChild(flexRow)

        val measuredShrink = AlienLayoutEngine().measureNode(
            node = gridButton,
            availableWidth = 400,
            availableHeight = 200,
            hasDefiniteParentHeight = true,
            hasDefiniteParentWidth = true,
            shrinkToFitWidth = true
        )
        expect(measuredShrink.width >= 114).toBe(true)

        AlienLayoutEngine.layoutTree(session.rootNode, 400f, 200f)

        expect(gridButton.bounds.width >= 114).toBe(true)
        expect(leadingVisual.bounds.width).toBe(16)
        expect(label.bounds.x >= leadingVisual.bounds.right + 8).toBe(true)
        expect(label.bounds.width >= 90).toBe(true)
    }

    it("definite width 300px grid expands minmax(0, auto) via Maximize Tracks to fit 90x20 label without overlap or clipping") {
        val session = AlienRenderSession(Wave6GridMinMaxAutoHostFactory(), 400, 200, offscreenOnly = true)
        session.styleSheets.clear()

        val grid = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                width = CssLength.px(300),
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
                width = CssLength.px(16),
                height = CssLength.px(16),
                marginRight = CssLength.px(8)
            )
        }
        val label = AlienWidgetNode(tagName = "span", session = session).apply {
            computedStyle = ComputedStyle(
                gridArea = CssGridArea.Named("text"),
                whiteSpace = CssWhiteSpace.NOWRAP
            )
            customMeasure = { availW, _, _ ->
                Size(if (availW > 0) minOf(90, availW) else 90, 20)
            }
        }

        grid.addChild(leadingVisual)
        grid.addChild(label)
        session.rootNode.addChild(grid)

        AlienLayoutEngine.layoutTree(session.rootNode, 400f, 200f)

        expect(grid.bounds.width).toBe(300)
        expect(leadingVisual.bounds.width).toBe(16)
        expect(label.bounds.x >= leadingVisual.bounds.right + 8).toBe(true)
        expect(label.bounds.width).toBe(90)
    }

    it("minmax(10px, max-content), fit-content(60px), and minmax(0, fit-content) resolve accurately under shrink-to-fit availW 0") {
        val session = AlienRenderSession(Wave6GridMinMaxAutoHostFactory(), 500, 200, offscreenOnly = true)
        session.styleSheets.clear()

        val flexRow = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.ROW,
                flexWrap = FlexWrap.NOWRAP,
                width = CssLength.px(500)
            )
        }

        val gridMaxContent = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                gridTemplateColumns = CssGridTrackList(
                    tracks = listOf(CssGridTrackSize.MinMax(CssLength.px(10), CssLength.MAX_CONTENT))
                )
            )
        }
        val maxContentLabel = AlienWidgetNode(tagName = "span", session = session).apply {
            customMeasure = { availW, _, _ ->
                Size(if (availW > 0) minOf(90, availW) else 90, 20)
            }
        }
        gridMaxContent.addChild(maxContentLabel)

        val gridMinFloor = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                gridTemplateColumns = CssGridTrackList(
                    tracks = listOf(CssGridTrackSize.MinMax(CssLength.px(10), CssLength.MAX_CONTENT))
                )
            )
        }
        val emptyLeaf = AlienWidgetNode(tagName = "span", session = session)
        gridMinFloor.addChild(emptyLeaf)

        val gridFitCap = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                gridTemplateColumns = CssGridTrackList(
                    tracks = listOf(CssGridTrackSize.FitContent(CssLength.px(60)))
                )
            )
        }
        val fitCapLabel = AlienWidgetNode(tagName = "span", session = session).apply {
            customMeasure = { availW, _, _ ->
                Size(if (availW > 0) minOf(90, availW) else 90, 20)
            }
        }
        gridFitCap.addChild(fitCapLabel)

        val gridMinMaxFit = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                gridTemplateColumns = CssGridTrackList(
                    tracks = listOf(CssGridTrackSize.MinMax(CssLength.px(0), CssLength.FIT_CONTENT))
                )
            )
        }
        val minMaxFitLabel = AlienWidgetNode(tagName = "span", session = session).apply {
            customMeasure = { availW, _, _ ->
                Size(if (availW > 0) minOf(90, availW) else 90, 20)
            }
        }
        gridMinMaxFit.addChild(minMaxFitLabel)

        flexRow.addChild(gridMaxContent)
        flexRow.addChild(gridMinFloor)
        flexRow.addChild(gridFitCap)
        flexRow.addChild(gridMinMaxFit)
        session.rootNode.addChild(flexRow)

        AlienLayoutEngine.layoutTree(session.rootNode, 500f, 200f)

        expect(gridMaxContent.bounds.width).toBe(90)
        expect(maxContentLabel.bounds.width).toBe(90)
        expect(gridMinFloor.bounds.width).toBe(10)
        expect(gridFitCap.bounds.width).toBe(60)
        expect(fitCapLabel.bounds.width).toBe(60)
        expect(gridMinMaxFit.bounds.width).toBe(90)
        expect(minMaxFitLabel.bounds.width).toBe(90)
    }
}
