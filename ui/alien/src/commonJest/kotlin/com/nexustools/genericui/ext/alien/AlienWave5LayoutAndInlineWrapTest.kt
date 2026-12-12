package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.geometry.Size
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
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

private class Wave5LayoutHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "wave5-layout-host"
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

private fun makeInlineTextNode(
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
    node.inlineFlowText = trimmed
    node.inlineFlowPreserveWhitespace = false
    if (leadingSpace) node.attributes["data-leading-space"] = "true"
    if (trailingSpace) node.attributes["data-trailing-space"] = "true"
    node.customMeasure = { availW, _, style ->
        val pStyle = node.parent?.resolveVisualStyle() ?: style
        val fontPx = pStyle.fontSizePx.coerceAtLeast(8f)
        val ctx = session.canvas2D.getContext()
        ctx.save()
        ctx.setFont(pStyle.fontFamily, fontPx, pStyle.fontWeight, pStyle.italic)
        ctx.letterSpacingPx = pStyle.letterSpacingPx
        ctx.wordSpacingPx = pStyle.wordSpacingPx
        val measuredW = ceil(ctx.measureTextWidth(trimmed)).toInt().coerceAtLeast(1)
        ctx.restore()
        val finalW = if (availW > 0) min(measuredW, availW) else measuredW
        val lines = if (availW > 0 && measuredW > availW) ((measuredW + availW - 1) / availW).coerceAtLeast(1) else 1
        val lineH = (pStyle.lineHeightPx ?: (fontPx * 1.35f)).roundToInt().coerceAtLeast(ceil(fontPx).toInt())
        Size(finalW, lines * lineH)
    }
    node.customPaint = { ctx, bounds, _ ->
        val pStyle = node.parent?.resolveVisualStyle() ?: node.resolveVisualStyle()
        val frags = node.inlineLineFragments
        if (!frags.isNullOrEmpty()) {
            for (frag in frags) {
                AlienBootstrapPainter.paintText(
                    ctx = ctx,
                    text = frag.text,
                    contentBounds = frag.rect,
                    style = pStyle,
                    verticalCenter = false,
                    maxLines = 1
                )
            }
        } else {
            AlienBootstrapPainter.paintText(
                ctx = ctx,
                text = trimmed,
                contentBounds = bounds,
                style = pStyle,
                verticalCenter = false,
                maxLines = null
            )
        }
    }
    return node
}

@JestSuite
val alienWave5LayoutAndInlineWrapSuite: JestSuiteNode = jestSuite("AlienWave5LayoutAndInlineWrapTest") {

    it("CSS 2.1 10.3.3 block auto-margin stretches auto-width block to max-width and centers horizontally") {
        val session = AlienRenderSession(Wave5LayoutHostFactory(), 1600, 400, offscreenOnly = true)
        session.styleSheets.clear()

        val blockCentered = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.AUTO,
                maxWidth = CssLength.px(1280),
                marginLeft = CssLength.AUTO,
                marginRight = CssLength.AUTO
            )
        }
        val narrowInner = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.px(240),
                height = CssLength.px(40)
            )
        }
        blockCentered.addChild(narrowInner)
        session.rootNode.addChild(blockCentered)

        AlienLayoutEngine.layoutTree(session.rootNode, 1600f, 400f)

        expect(blockCentered.bounds.width).toBe(1280)
        expect(blockCentered.bounds.x).toBe(160)
        expect(blockCentered.bounds.height).toBe(40)

        // When viewport matches max-width (1280px), block fills 1280px flush at x = 0
        AlienLayoutEngine.layoutTree(session.rootNode, 1280f, 400f)
        expect(blockCentered.bounds.width).toBe(1280)
        expect(blockCentered.bounds.x).toBe(0)
    }

    it("nested column-flex and flex-wrap wrappers with auto width max-width and auto margins preserve full width and centering") {
        val session = AlienRenderSession(Wave5LayoutHostFactory(), 1600, 500, offscreenOnly = true)
        session.styleSheets.clear()

        val outerColFlex = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.COLUMN,
                width = CssLength.AUTO,
                maxWidth = CssLength.px(1280),
                marginLeft = CssLength.AUTO,
                marginRight = CssLength.AUTO
            )
        }
        val nestedColFlex = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.COLUMN,
                width = CssLength.AUTO,
                maxWidth = CssLength.PERCENT_100,
                marginLeft = CssLength.AUTO,
                marginRight = CssLength.AUTO
            )
        }
        val wideChild = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.PERCENT_100,
                height = CssLength.px(80)
            )
        }
        val marginedColChild = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.AUTO,
                marginLeft = CssLength.px(40),
                marginRight = CssLength.px(40),
                height = CssLength.px(32)
            )
        }
        nestedColFlex.addChild(wideChild)
        outerColFlex.addChild(nestedColFlex)
        outerColFlex.addChild(marginedColChild)

        val wrapRow = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.ROW,
                flexWrap = FlexWrap.WRAP,
                width = CssLength.px(1280)
            )
        }
        val flexFullCol = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.FLEX,
                flexDirection = FlexDirection.COLUMN,
                flexGrow = 1f,
                flexShrink = 1f,
                flexBasis = CssLength.PERCENT_100,
                maxWidth = CssLength.PERCENT_100
            )
        }
        val blockContentHost = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.AUTO,
                maxWidth = CssLength.PERCENT_100
            )
        }
        val pageRoot = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.AUTO,
                maxWidth = CssLength.px(1280),
                marginLeft = CssLength.AUTO,
                marginRight = CssLength.AUTO,
                height = CssLength.px(60)
            )
        }
        val pageInnerBlock = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.PERCENT_100,
                height = CssLength.px(40)
            )
        }
        val colItemWithContent = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.AUTO,
                maxWidth = CssLength.px(1280),
                marginLeft = CssLength.AUTO,
                marginRight = CssLength.AUTO
            )
        }
        val innerFullWidthChild = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.PERCENT_100,
                height = CssLength.px(40)
            )
        }
        pageRoot.addChild(pageInnerBlock)
        blockContentHost.addChild(pageRoot)
        colItemWithContent.addChild(innerFullWidthChild)
        flexFullCol.addChild(blockContentHost)
        flexFullCol.addChild(colItemWithContent)
        wrapRow.addChild(flexFullCol)

        session.rootNode.addChild(outerColFlex)
        session.rootNode.addChild(wrapRow)

        AlienLayoutEngine.layoutTree(session.rootNode, 1600f, 500f)

        expect(outerColFlex.bounds.width).toBe(1280)
        expect(outerColFlex.bounds.x).toBe(160)
        expect(nestedColFlex.bounds.width).toBe(1280)
        expect(nestedColFlex.bounds.x).toBe(160)
        expect(wideChild.bounds.width).toBe(1280)
        expect(marginedColChild.bounds.width).toBe(1200)
        expect(marginedColChild.bounds.x).toBe(200)

        expect(flexFullCol.bounds.x).toBe(0)
        expect(flexFullCol.bounds.width).toBe(1280)
        expect(blockContentHost.bounds.x).toBe(0)
        expect(blockContentHost.bounds.width).toBe(1280)
        expect(pageRoot.bounds.x).toBe(0)
        expect(pageRoot.bounds.width).toBe(1280)
        expect(colItemWithContent.bounds.x).toBe(0)
        expect(colItemWithContent.bounds.width).toBe(1280)
    }

    it("unitless line-height inherits as multiplier across descendants whereas fixed px line-height inherits exact pixels") {
        val session = AlienRenderSession(Wave5LayoutHostFactory(), 800, 300, offscreenOnly = true)
        session.styleSheets.clear()

        val unitlessParent = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                fontSize = CssLength.px(16),
                lineHeight = CssLength.number(1.5f)
            )
        }
        val largerChild = AlienWidgetNode(tagName = "span", session = session).apply {
            authorComputedStyle = ComputedStyle(
                fontSize = CssLength.px(32)
            )
        }
        val normalOverrideChild = AlienWidgetNode(tagName = "span", session = session).apply {
            authorComputedStyle = ComputedStyle(
                fontSize = CssLength.px(20),
                lineHeight = CssLength.NORMAL
            )
        }
        unitlessParent.addChild(largerChild)
        unitlessParent.addChild(normalOverrideChild)

        val fixedParent = AlienWidgetNode(tagName = "div", session = session).apply {
            authorComputedStyle = ComputedStyle(
                fontSize = CssLength.px(16),
                lineHeight = CssLength.px(24)
            )
        }
        val fixedChild = AlienWidgetNode(tagName = "span", session = session).apply {
            authorComputedStyle = ComputedStyle(
                fontSize = CssLength.px(32)
            )
        }
        fixedParent.addChild(fixedChild)

        session.rootNode.addChild(unitlessParent)
        session.rootNode.addChild(fixedParent)

        val pUnitless = unitlessParent.resolveVisualStyle()
        val cLarger = largerChild.resolveVisualStyle()
        val cNormal = normalOverrideChild.resolveVisualStyle()
        val pFixed = fixedParent.resolveVisualStyle()
        val cFixed = fixedChild.resolveVisualStyle()

        expect(abs((pUnitless.lineHeightMultiplier ?: 0f) - 1.5f) < 0.001f).toBe(true)
        expect(abs((pUnitless.lineHeightPx ?: 0f) - 24f) < 0.01f).toBe(true)
        expect(abs((cLarger.lineHeightMultiplier ?: 0f) - 1.5f) < 0.001f).toBe(true)
        expect(abs((cLarger.lineHeightPx ?: 0f) - 48f) < 0.01f).toBe(true)
        expect(cNormal.lineHeightMultiplier).toBeNull()
        expect(cNormal.lineHeightPx).toBeNull()

        expect(pFixed.lineHeightMultiplier).toBeNull()
        expect(abs((pFixed.lineHeightPx ?: 0f) - 24f) < 0.01f).toBe(true)
        expect(cFixed.lineHeightMultiplier).toBeNull()
        expect(abs((cFixed.lineHeightPx ?: 0f) - 24f) < 0.01f).toBe(true)

        // Verify tight line-height in overflow:hidden paints non-empty glyph pixels centered cleanly
        val tightHost = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.px(200),
                height = CssLength.px(22),
                fontSize = CssLength.px(20),
                lineHeight = CssLength.number(1.1f),
                overflow = OverflowBehavior.HIDDEN,
                textColor = RgbaColor.BLACK
            )
            customPaint = { ctx, bounds, style ->
                AlienBootstrapPainter.paintText(ctx, "Agyp", bounds, style, verticalCenter = false, maxLines = 1)
            }
        }
        session.rootNode.addChild(tightHost)
        session.forceFullRepaint()

        var inkPixels = 0
        val buf = session.offscreenBuffer
        for (y in tightHost.bounds.y until tightHost.bounds.bottom) {
            for (x in tightHost.bounds.x until tightHost.bounds.right) {
                if (buf.getPixel(x, y).a > 0) inkPixels++
            }
        }
        expect(inkPixels > 0).toBe(true)
    }

    it("mixed inline flow splits multi-line text node into per-line fragments without premature line break and keeps trailing anchor inline") {
        val session = AlienRenderSession(Wave5LayoutHostFactory(), 800, 300, offscreenOnly = true)
        session.styleSheets.clear()

        val p = AlienWidgetNode(tagName = "p", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.px(360),
                fontSize = CssLength.px(16)
            )
        }
        val t1 = makeInlineTextNode(session, "The", trailingSpace = true)
        val strong = AlienWidgetNode(tagName = "strong", session = session).apply {
            addChild(makeInlineTextNode(session, "CSS grid layout"))
        }
        val t2 = makeInlineTextNode(
            session,
            "module excels at dividing a page into major regions or defining the relationship",
            leadingSpace = true,
            trailingSpace = true
        )
        val anchor = AlienWidgetNode(tagName = "a", session = session).apply {
            addChild(makeInlineTextNode(session, "link"))
        }

        p.addChild(t1)
        p.addChild(strong)
        p.addChild(t2)
        p.addChild(anchor)
        session.rootNode.addChild(p)

        AlienLayoutEngine.layoutTree(session.rootNode, 800f, 300f)

        expect(strong.bounds.y).toBe(t1.bounds.y)
        expect(strong.bounds.x > t1.bounds.right).toBe(true)

        val frags = t2.inlineLineFragments
        expect(frags).toBeNotNull()
        expect(frags!!.size >= 2).toBe(true)

        // First fragment of t2 continues on the SAME y line right after <strong> (no premature newline)
        expect(frags.first().rect.y).toBe(strong.bounds.y)
        expect(frags.first().rect.x > strong.bounds.right).toBe(true)

        // Subsequent fragments wrap cleanly to left edge of paragraph on lower lines within 360px
        for (i in 1 until frags.size) {
            expect(frags[i].rect.x).toBe(p.bounds.x)
            expect(frags[i].rect.y > frags[i - 1].rect.y).toBe(true)
            expect(frags[i].rect.width <= 360).toBe(true)
        }

        // Trailing <a> sits on the final line right after the last fragment of t2
        val lastFrag = frags.last()
        expect(anchor.bounds.y).toBe(lastFrag.rect.y)
        expect(anchor.bounds.x > lastFrag.rect.right).toBe(true)
    }
}
