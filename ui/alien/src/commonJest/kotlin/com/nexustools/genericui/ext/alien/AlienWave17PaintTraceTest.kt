package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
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
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class Wave17HostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "wave17-paint-trace-host"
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

private fun makeWave17Box(
    session: AlienRenderSession,
    className: String,
    x: Int,
    y: Int,
    width: Int,
    height: Int,
    backgroundColor: RgbaColor? = null,
    opacity: Float = 1.0f,
    overflow: OverflowBehavior? = null,
    zIndex: Int? = null
): AlienWidgetNode = AlienWidgetNode(tagName = "div", session = session).apply {
    styleSnapshot = styleSnapshot.copy(customClasses = setOf(className))
    computedStyle = ComputedStyle(
        display = CssDisplay.BLOCK,
        position = CssPosition.ABSOLUTE,
        left = CssLength.px(x),
        top = CssLength.px(y),
        width = CssLength.px(width),
        height = CssLength.px(height),
        backgroundColor = backgroundColor,
        opacity = opacity,
        overflow = overflow,
        zIndex = zIndex
    )
}

@JestSuite
val alienWave17PaintTraceSuite: JestSuiteNode = jestSuite("AlienWave17PaintTraceTest") {

    it("tracePaintAt records PAINT transitions when an overlapping node paints over a background node") {
        val session = AlienRenderSession(Wave17HostFactory(), 320, 240, offscreenOnly = true)
        session.styleSheets.clear()

        val bgNode = makeWave17Box(
            session = session,
            className = "bg-card",
            x = 0,
            y = 0,
            width = 200,
            height = 200,
            backgroundColor = RgbaColor(200, 30, 30, 255)
        )
        val fgNode = makeWave17Box(
            session = session,
            className = "fg-overlay",
            x = 40,
            y = 40,
            width = 100,
            height = 100,
            backgroundColor = RgbaColor(30, 60, 220, 255),
            zIndex = 2
        )
        session.rootNode.addChild(bgNode)
        session.rootNode.addChild(fgNode)

        session.repaintManager.stepAnimationsAndRepaint(session, deltaMs = 0f)

        val trace = session.repaintManager.tracePaintAt(session, 60, 60)
        expect(trace.startsWith("pt=(60,60) finalPx=rgba(30,60,220,255)")).toBe(true)
        expect(trace.contains("ROOT_BG ")).toBe(true)

        val bgPaintIdx = trace.indexOf("PAINT tag=div cls=bg-card")
        val fgPaintIdx = trace.indexOf("PAINT tag=div cls=fg-overlay")
        expect(bgPaintIdx >= 0).toBe(true)
        expect(fgPaintIdx > bgPaintIdx).toBe(true)
        expect(trace.contains("bg=#c81e1eff")).toBe(true)
        expect(trace.contains("bg=#1e3cdcff")).toBe(true)
        expect(trace.contains("#c81e1eff->#1e3cdcff")).toBe(true)

        expect(session.repaintManager.tracePaintAt(session, 320, 10)).toBe("oob(320x240)")
    }

    it("tracePaintAt records skip:zeroClip, skip:opacity, and skip:childClipEmpty when nodes covering (x, y) are skipped") {
        val session = AlienRenderSession(Wave17HostFactory(), 320, 240, offscreenOnly = true)
        session.styleSheets.clear()

        val zeroClipNode = makeWave17Box(
            session = session,
            className = "zero-clip-box",
            x = 0,
            y = 0,
            width = 120,
            height = 120,
            backgroundColor = RgbaColor(240, 180, 20, 255)
        ).apply {
            suppressVisualPaintForZeroClip = true
        }

        val zeroOpacityNode = makeWave17Box(
            session = session,
            className = "zero-opacity-box",
            x = 0,
            y = 0,
            width = 120,
            height = 120,
            backgroundColor = RgbaColor(20, 200, 100, 255),
            opacity = 0.0f
        )

        val clipParent = makeWave17Box(
            session = session,
            className = "clip-parent",
            x = 0,
            y = 0,
            width = 40,
            height = 40,
            overflow = OverflowBehavior.HIDDEN
        )
        val clippedChild = makeWave17Box(
            session = session,
            className = "clipped-child",
            x = 40,
            y = 40,
            width = 60,
            height = 60,
            backgroundColor = RgbaColor(180, 40, 220, 255)
        )
        clipParent.addChild(clippedChild)

        session.rootNode.addChild(zeroClipNode)
        session.rootNode.addChild(zeroOpacityNode)
        session.rootNode.addChild(clipParent)

        session.repaintManager.stepAnimationsAndRepaint(session, deltaMs = 0f)

        expect(zeroClipNode.bounds.contains(50, 50)).toBe(true)
        expect(zeroOpacityNode.bounds.contains(50, 50)).toBe(true)
        expect(clippedChild.bounds.contains(50, 50)).toBe(true)

        val trace = session.repaintManager.tracePaintAt(session, 50, 50)
        expect(trace.contains("skip:zeroClip tag=div cls=zero-clip-box")).toBe(true)
        expect(trace.contains("skip:opacity=")).toBe(true)
        expect(trace.contains("cls=zero-opacity-box")).toBe(true)
        expect(trace.contains("skip:childClipEmpty tag=div cls=clip-parent")).toBe(true)
    }

    it("stepAnimationsAndRepaint produces identical pixels before and after tracePaintAt without mutating repaintFrameCount") {
        val session = AlienRenderSession(Wave17HostFactory(), 240, 180, offscreenOnly = true)
        session.styleSheets.clear()

        val base = makeWave17Box(
            session = session,
            className = "base-panel",
            x = 10,
            y = 10,
            width = 160,
            height = 120,
            backgroundColor = RgbaColor(45, 95, 190, 255)
        )
        val top = makeWave17Box(
            session = session,
            className = "top-badge",
            x = 30,
            y = 30,
            width = 80,
            height = 60,
            backgroundColor = RgbaColor(235, 110, 45, 255)
        )
        session.rootNode.addChild(base)
        session.rootNode.addChild(top)

        session.repaintManager.stepAnimationsAndRepaint(session, deltaMs = 0f)

        val ctx = session.canvas2D.getContext()
        val frameCountBefore = session.repaintManager.repaintFrameCount
        val regionsBefore = session.repaintManager.lastRepaintedRegions
        val swapCountBefore = ctx.swapCount
        val pixelsBefore = ctx.imageBuffer.readPixelsRgba()

        val traceInside = session.repaintManager.tracePaintAt(session, 50, 50)
        val traceBaseOnly = session.repaintManager.tracePaintAt(session, 120, 100)
        val traceOob = session.repaintManager.tracePaintAt(session, -5, 200)

        expect(traceInside.startsWith("pt=(50,50) finalPx=rgba(235,110,45,255)")).toBe(true)
        expect(traceBaseOnly.startsWith("pt=(120,100) finalPx=rgba(45,95,190,255)")).toBe(true)
        expect(traceOob).toBe("oob(240x180)")

        expect(session.repaintManager.repaintFrameCount).toBe(frameCountBefore)
        expect(session.repaintManager.lastRepaintedRegions).toBe(regionsBefore)
        expect(ctx.swapCount).toBe(swapCountBefore)
        expect(session.activeStylePassId).toBe(-1L)

        val pixelsAfterTrace = ctx.imageBuffer.readPixelsRgba()
        expect(pixelsAfterTrace.contentEquals(pixelsBefore)).toBe(true)

        session.repaintManager.markFullViewportDirty()
        session.repaintManager.stepAnimationsAndRepaint(session, deltaMs = 0f)

        val pixelsAfterRepaint = ctx.imageBuffer.readPixelsRgba()
        expect(pixelsAfterRepaint.contentEquals(pixelsBefore)).toBe(true)
    }
}
