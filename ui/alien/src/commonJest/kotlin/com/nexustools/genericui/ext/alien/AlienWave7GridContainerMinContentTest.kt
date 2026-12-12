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
import com.nexustools.genericui.style.css.CssGridTemplateAreas
import com.nexustools.genericui.style.css.CssGridTrackList
import com.nexustools.genericui.style.css.CssGridTrackSize
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class Wave7GridContainerMinContentHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "wave7-grid-container-min-content-host"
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

private data class GridButtonFixture(
    val button: AlienWidgetNode,
    val grid: AlienWidgetNode,
    val leadingVisual: AlienWidgetNode,
    val text: AlienWidgetNode,
    val trailingVisual: AlienWidgetNode
)

private fun buildWrappedSpanGridButton(
    session: AlienRenderSession,
    gridFlexGrow: Float = 0f,
    gridFlexShrink: Float = 1f,
    gridFlexBasis: CssLength? = null
): GridButtonFixture {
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
            flexGrow = gridFlexGrow,
            flexShrink = gridFlexShrink,
            flexBasis = gridFlexBasis,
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
    return GridButtonFixture(button, grid, leadingVisual, text, trailingVisual)
}

@JestSuite
val alienWave7GridContainerMinContentSuite: JestSuiteNode = jestSuite("AlienWave7GridContainerMinContentTest") {

    it("inline-flex button with min-content minmax(0, auto) min-content grid wrapping span containers arranges without overlap") {
        val session = AlienRenderSession(Wave7GridContainerMinContentHostFactory(), 800, 200, offscreenOnly = true)
        session.styleSheets.clear()

        val fixture = buildWrappedSpanGridButton(session)
        session.rootNode.addChild(fixture.button)

        AlienLayoutEngine.layoutTree(session.rootNode, 800f, 200f)

        expect(fixture.leadingVisual.bounds.width).toBe(16)
        expect(fixture.text.bounds.width).toBe(90)
        expect(fixture.trailingVisual.bounds.width).toBe(42)
        expect(fixture.text.bounds.x >= fixture.leadingVisual.bounds.x + fixture.leadingVisual.bounds.width + 8).toBe(true)
        expect(fixture.trailingVisual.bounds.x >= fixture.text.bounds.x + fixture.text.bounds.width + 8).toBe(true)
        expect(fixture.button.bounds.width >= 164).toBe(true)
    }

    it("grid with flex 1 0 auto inside inline-flex button in 1280px flex toolbar stays compact without column overlap") {
        val session = AlienRenderSession(Wave7GridContainerMinContentHostFactory(), 1280, 200, offscreenOnly = true)
        session.styleSheets.clear()

        val toolbar = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.ROW,
                flexWrap = FlexWrap.NOWRAP,
                width = CssLength.px(1280)
            )
        }
        val fixture = buildWrappedSpanGridButton(
            session = session,
            gridFlexGrow = 1f,
            gridFlexShrink = 0f,
            gridFlexBasis = CssLength.AUTO
        )
        toolbar.addChild(fixture.button)
        session.rootNode.addChild(toolbar)

        AlienLayoutEngine.layoutTree(session.rootNode, 1280f, 200f)

        expect(fixture.button.bounds.width >= 164).toBe(true)
        expect(fixture.button.bounds.width < 250).toBe(true)
        expect(fixture.text.bounds.x >= fixture.leadingVisual.bounds.x + fixture.leadingVisual.bounds.width + 8).toBe(true)
        expect(fixture.trailingVisual.bounds.x >= fixture.text.bounds.x + fixture.text.bounds.width + 8).toBe(true)
    }

    it("block-level display grid with 1fr 2fr inside 900px block container still resolves to 300px and 600px") {
        val session = AlienRenderSession(Wave7GridContainerMinContentHostFactory(), 900, 200, offscreenOnly = true)
        session.styleSheets.clear()

        val blockContainer = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.px(900)
            )
        }
        val grid = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                gridTemplateColumns = CssGridTrackList(
                    tracks = listOf(
                        CssGridTrackSize.Fixed(CssLength.fr(1)),
                        CssGridTrackSize.Fixed(CssLength.fr(2))
                    )
                )
            )
        }
        val col1 = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(height = CssLength.px(40))
        }
        val col2 = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(height = CssLength.px(40))
        }
        grid.addChild(col1)
        grid.addChild(col2)
        blockContainer.addChild(grid)
        session.rootNode.addChild(blockContainer)

        AlienLayoutEngine.layoutTree(session.rootNode, 900f, 200f)

        expect(grid.bounds.width).toBe(900)
        expect(col1.bounds.width).toBe(300)
        expect(col2.bounds.width).toBe(600)
        expect(col2.bounds.x).toBe(300)
    }
}
