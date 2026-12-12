package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssJustifyItems
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontStyle
import com.nexustools.genericui.ext.imageprocessing.context2d.PlatformFontEngine
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssGridTrackList
import com.nexustools.genericui.style.css.CssGridTrackSize
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

private class Wave3InlineAndReplacedHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "wave3-inline-replaced-host"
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

private fun makeTextNode(
    session: AlienRenderSession,
    rawText: String,
    leadingSpace: Boolean = false,
    trailingSpace: Boolean = false
): AlienWidgetNode {
    val trimmed = rawText.trim()
    val node = AlienWidgetNode(
        componentClassPrefix = "web-text",
        tagName = "#text",
        session = session
    )
    if (leadingSpace) node.attributes["data-leading-space"] = "true"
    if (trailingSpace) node.attributes["data-trailing-space"] = "true"
    node.customMeasure = { availW, _, _ ->
        val pStyle = node.parent?.resolveVisualStyle() ?: node.resolveVisualStyle()
        val fontPx = pStyle.fontSizePx.coerceAtLeast(8f)
        val fontStyle = if (pStyle.italic) ImageBufferFontStyle.ITALIC else ImageBufferFontStyle.NORMAL
        val measuredW = ceil(
            PlatformFontEngine.measureText(
                text = trimmed,
                fontFamily = pStyle.fontFamily,
                fontSizePx = fontPx,
                fontWeight = pStyle.fontWeight,
                fontStyle = fontStyle
            ).width
        ).toInt().coerceAtLeast(1)
        val lines = if (availW > 0 && measuredW > availW) {
            ((measuredW + availW - 1) / availW).coerceAtLeast(1)
        } else {
            1
        }
        val finalW = if (availW > 0) min(measuredW, availW) else measuredW
        val lineH = (pStyle.lineHeightPx ?: (fontPx * 1.35f)).roundToInt().coerceAtLeast(ceil(fontPx).toInt())
        Size(finalW, lines * lineH)
    }
    return node
}

@JestSuite
val alienWave3InlineAndReplacedParitySuite: JestSuiteNode = jestSuite("AlienWave3InlineAndReplacedParityTest") {

    it("paragraph with #text strong #text flows inline on a single horizontal row with proper space advances") {
        val session = AlienRenderSession(Wave3InlineAndReplacedHostFactory(), 800, 300, offscreenOnly = true)
        session.styleSheets.clear()

        val p = AlienWidgetNode(tagName = "p", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.px(704),
                fontSize = CssLength.px(16)
            )
        }
        val t1 = makeTextNode(session, "The", trailingSpace = true)
        val strong = AlienWidgetNode(tagName = "strong", session = session)
        val strongText = makeTextNode(session, "CSS grid layout")
        strong.addChild(strongText)
        val t2 = makeTextNode(session, "module", leadingSpace = true)

        p.addChild(t1)
        p.addChild(strong)
        p.addChild(t2)
        session.rootNode.addChild(p)

        AlienLayoutEngine.layoutTree(session.rootNode, 800f, 300f)

        expect(t1.resolveVisualStyle().display).toBe("inline")
        expect(strong.resolveVisualStyle().display).toBe("inline")
        expect(t2.resolveVisualStyle().display).toBe("inline")

        // All three runs sit on the same line (not stacked vertically)
        expect(strong.bounds.y).toBe(t1.bounds.y)
        expect(t2.bounds.y).toBe(t1.bounds.y)

        // Strict left-to-right flow with inter-element single space advance
        expect(strong.bounds.x > t1.bounds.right).toBe(true)
        expect(t2.bounds.x > strong.bounds.right).toBe(true)
        expect(strong.bounds.width < 300).toBe(true)
        expect(p.bounds.height < 40).toBe(true)
    }

    it("paragraph with #text span #text span flows horizontally on a single line without dropping spaces") {
        val session = AlienRenderSession(Wave3InlineAndReplacedHostFactory(), 800, 300, offscreenOnly = true)
        session.styleSheets.clear()

        val p = AlienWidgetNode(tagName = "p", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.px(704),
                fontSize = CssLength.px(16)
            )
        }
        val prefix = makeTextNode(session, "classes like", trailingSpace = true)
        val span1 = AlienWidgetNode(tagName = "span", session = session).apply {
            addChild(makeTextNode(session, "flex"))
        }
        val comma = makeTextNode(session, ",", trailingSpace = true)
        val span2 = AlienWidgetNode(tagName = "span", session = session).apply {
            addChild(makeTextNode(session, "pt-4"))
        }

        p.addChild(prefix)
        p.addChild(span1)
        p.addChild(comma)
        p.addChild(span2)
        session.rootNode.addChild(p)

        AlienLayoutEngine.layoutTree(session.rootNode, 800f, 300f)

        expect(span1.resolveVisualStyle().display).toBe("inline")
        expect(span2.resolveVisualStyle().display).toBe("inline")
        expect(span1.bounds.y).toBe(prefix.bounds.y)
        expect(comma.bounds.y).toBe(prefix.bounds.y)
        expect(span2.bounds.y).toBe(prefix.bounds.y)

        // Space before span1, no extra space before comma, space after comma before span2
        expect(span1.bounds.x > prefix.bounds.right).toBe(true)
        expect(comma.bounds.x).toBe(span1.bounds.right)
        expect(span2.bounds.x > comma.bounds.right).toBe(true)
    }

    it("inline-flex element flows inline next to #text and span siblings") {
        val session = AlienRenderSession(Wave3InlineAndReplacedHostFactory(), 800, 300, offscreenOnly = true)
        session.styleSheets.clear()

        val container = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.px(600),
                fontSize = CssLength.px(16)
            )
        }
        val lead = makeTextNode(session, "Status:", trailingSpace = true)
        val badge = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.INLINE_FLEX,
                flexDirection = FlexDirection.ROW,
                gap = CssLength.px(6)
            )
            addChild(AlienWidgetNode(tagName = "span", session = session).apply {
                addChild(makeTextNode(session, "OK"))
            })
            addChild(AlienWidgetNode(tagName = "span", session = session).apply {
                addChild(makeTextNode(session, "200"))
            })
        }
        val tail = AlienWidgetNode(tagName = "span", session = session).apply {
            addChild(makeTextNode(session, "ready", leadingSpace = true))
        }

        container.addChild(lead)
        container.addChild(badge)
        container.addChild(tail)
        session.rootNode.addChild(container)

        AlienLayoutEngine.layoutTree(session.rootNode, 800f, 300f)

        expect(badge.resolveVisualStyle().display).toBe("inline-flex")
        expect(badge.bounds.x > lead.bounds.right).toBe(true)
        expect(tail.bounds.x > badge.bounds.right).toBe(true)
        expect(badge.bounds.width < 200).toBe(true)
        expect(container.bounds.height < 48).toBe(true)
    }

    it("replaced svg with intrinsic 32x32 keeps natural size inside 1280x668 Grid, Flex, and Block containers with stretch alignment") {
        val session = AlienRenderSession(Wave3InlineAndReplacedHostFactory(), 1280, 668, offscreenOnly = true)
        session.styleSheets.clear()

        val root = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.px(1280)
            )
        }

        val grid = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                width = CssLength.px(1280),
                height = CssLength.px(668),
                justifyItems = CssJustifyItems.STRETCH,
                alignItems = AlignItems.STRETCH,
                gridTemplateColumns = CssGridTrackList(tracks = listOf(CssGridTrackSize.Fixed(CssLength.fr(1)))),
                gridTemplateRows = CssGridTrackList(tracks = listOf(CssGridTrackSize.Fixed(CssLength.fr(1))))
            )
        }
        val gridSvg = AlienWidgetNode(tagName = "svg", session = session).apply {
            intrinsicWidth = 32f
            intrinsicHeight = 32f
        }
        grid.addChild(gridSvg)

        val flexRow = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.ROW,
                alignItems = AlignItems.STRETCH,
                width = CssLength.px(1280),
                height = CssLength.px(668)
            )
        }
        val flexSvg = AlienWidgetNode(tagName = "svg", session = session).apply {
            intrinsicWidth = 32f
            intrinsicHeight = 32f
        }
        flexRow.addChild(flexSvg)

        val blockSvg = AlienWidgetNode(tagName = "svg", session = session).apply {
            intrinsicWidth = 32f
            intrinsicHeight = 32f
        }

        val stretchedExplicitGrid = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.GRID,
                width = CssLength.px(1280),
                height = CssLength.px(668),
                gridTemplateColumns = CssGridTrackList(tracks = listOf(CssGridTrackSize.Fixed(CssLength.fr(1)))),
                gridTemplateRows = CssGridTrackList(tracks = listOf(CssGridTrackSize.Fixed(CssLength.fr(1))))
            )
        }
        val explicitFullSvg = AlienWidgetNode(tagName = "svg", session = session).apply {
            intrinsicWidth = 32f
            intrinsicHeight = 32f
            computedStyle = ComputedStyle(
                width = CssLength.PERCENT_100,
                height = CssLength.PERCENT_100
            )
        }
        stretchedExplicitGrid.addChild(explicitFullSvg)

        root.addChild(grid)
        root.addChild(flexRow)
        root.addChild(blockSvg)
        root.addChild(stretchedExplicitGrid)
        session.rootNode.addChild(root)

        AlienLayoutEngine.layoutTree(session.rootNode, 1280f, 668f)

        // Default stretch in Grid, Flex, and Block MUST preserve 32x32 intrinsic size
        expect(gridSvg.bounds.width).toBe(32)
        expect(gridSvg.bounds.height).toBe(32)
        expect(flexSvg.bounds.width).toBe(32)
        expect(flexSvg.bounds.height).toBe(32)
        expect(blockSvg.bounds.width).toBe(32)
        expect(blockSvg.bounds.height).toBe(32)

        // Explicit width: 100%; height: 100% still stretches to cell dimensions
        expect(explicitFullSvg.bounds.width).toBe(1280)
        expect(explicitFullSvg.bounds.height).toBe(668)
    }
}
