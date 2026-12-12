package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.geometry.Rect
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

private class Wave18HostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "wave18-overflow-clip-restore-host"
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

private fun makeWave18Box(
    session: AlienRenderSession,
    className: String,
    x: Int,
    y: Int,
    width: Int,
    height: Int,
    position: CssPosition = CssPosition.ABSOLUTE,
    backgroundColor: RgbaColor? = null,
    overflow: OverflowBehavior? = null,
    overflowX: OverflowBehavior? = null,
    overflowY: OverflowBehavior? = null,
    zIndex: Int? = null
): AlienWidgetNode = AlienWidgetNode(tagName = "div", session = session).apply {
    styleSnapshot = styleSnapshot.copy(customClasses = setOf(className))
    computedStyle = ComputedStyle(
        display = CssDisplay.BLOCK,
        position = position,
        left = CssLength.px(x),
        top = CssLength.px(y),
        width = CssLength.px(width),
        height = CssLength.px(height),
        backgroundColor = backgroundColor,
        overflow = overflow,
        overflowX = overflowX,
        overflowY = overflowY,
        zIndex = zIndex
    )
}

private fun expectPixelEquals(actual: RgbaColor, expected: RgbaColor) {
    if (actual != expected) {
        throw AssertionError(
            "Expected pixel rgba(${expected.r},${expected.g},${expected.b},${expected.a}) " +
                "but got rgba(${actual.r},${actual.g},${actual.b},${actual.a})"
        )
    }
}

@JestSuite
val alienWave18OverflowClipRestoreLeakSuite: JestSuiteNode = jestSuite("AlienWave18OverflowClipRestoreLeakTest") {

    it("off-viewport negative-x overflow hidden sibling with child does not leak clip to subsequent relative zIndex or sibling boxes") {
        val session = AlienRenderSession(Wave18HostFactory(), 240, 200, offscreenOnly = true)
        session.styleSheets.clear()

        val srOnly = makeWave18Box(
            session = session,
            className = "sr-only",
            x = -1,
            y = 67,
            width = 1,
            height = 1,
            position = CssPosition.ABSOLUTE,
            overflowX = OverflowBehavior.HIDDEN,
            overflowY = OverflowBehavior.HIDDEN
        )
        val srOnlyChild = makeWave18Box(
            session = session,
            className = "sr-only-child",
            x = 0,
            y = 0,
            width = 1,
            height = 1,
            backgroundColor = RgbaColor(255, 255, 255, 255)
        )
        srOnly.addChild(srOnlyChild)

        val relColor = RgbaColor(220, 40, 60, 255)
        val relBox = makeWave18Box(
            session = session,
            className = "rel-z-box",
            x = 10,
            y = 10,
            width = 80,
            height = 40,
            position = CssPosition.RELATIVE,
            backgroundColor = relColor,
            zIndex = 99
        )

        val sibColor = RgbaColor(35, 165, 90, 255)
        val sibBox = makeWave18Box(
            session = session,
            className = "sib-box",
            x = 100,
            y = 100,
            width = 80,
            height = 60,
            position = CssPosition.ABSOLUTE,
            backgroundColor = sibColor
        )

        session.rootNode.addChild(srOnly)
        session.rootNode.addChild(relBox)
        session.rootNode.addChild(sibBox)

        session.repaintManager.stepAnimationsAndRepaint(session, deltaMs = 0f)

        expect(srOnly.bounds).toEqual(Rect(-1, 67, 1, 1))
        expect(relBox.bounds).toEqual(Rect(10, 10, 80, 40))
        expect(sibBox.bounds).toEqual(Rect(100, 100, 80, 60))

        val buf = session.canvas2D.getContext().imageBuffer
        expectPixelEquals(buf.getPixel(30, 25), relColor)
        expectPixelEquals(buf.getPixel(130, 125), sibColor)
    }

    it("below-viewport overflow auto container with child does not leak clip to later zIndex header") {
        val session = AlienRenderSession(Wave18HostFactory(), 200, 200, offscreenOnly = true)
        session.styleSheets.clear()

        val belowBox = makeWave18Box(
            session = session,
            className = "below-scroll-box",
            x = 0,
            y = 300,
            width = 200,
            height = 100,
            position = CssPosition.ABSOLUTE,
            overflowY = OverflowBehavior.AUTO
        )
        val belowChild = makeWave18Box(
            session = session,
            className = "below-scroll-child",
            x = 0,
            y = 0,
            width = 200,
            height = 100,
            backgroundColor = RgbaColor(200, 50, 50, 255)
        )
        belowBox.addChild(belowChild)

        val headerColor = RgbaColor(45, 110, 230, 255)
        val headerBox = makeWave18Box(
            session = session,
            className = "top-header",
            x = 0,
            y = 0,
            width = 200,
            height = 50,
            position = CssPosition.ABSOLUTE,
            backgroundColor = headerColor,
            zIndex = 10
        )

        session.rootNode.addChild(belowBox)
        session.rootNode.addChild(headerBox)

        session.repaintManager.stepAnimationsAndRepaint(session, deltaMs = 0f)

        expect(belowBox.bounds).toEqual(Rect(0, 300, 200, 100))
        expect(headerBox.bounds).toEqual(Rect(0, 0, 200, 50))

        val buf = session.canvas2D.getContext().imageBuffer
        expectPixelEquals(buf.getPixel(50, 25), headerColor)
    }

    it("in-viewport overflow hidden container clips overflowing child and restores clip for following sibling") {
        val session = AlienRenderSession(Wave18HostFactory(), 200, 120, offscreenOnly = true)
        session.styleSheets.clear()

        val rootBg = RgbaColor(18, 24, 34, 255)
        session.rootNode.computedStyle = ComputedStyle(backgroundColor = rootBg)

        val clipContainer = makeWave18Box(
            session = session,
            className = "clip-container",
            x = 10,
            y = 10,
            width = 50,
            height = 50,
            position = CssPosition.ABSOLUTE,
            overflow = OverflowBehavior.HIDDEN
        )
        val childColor = RgbaColor(240, 140, 25, 255)
        val overflowChild = makeWave18Box(
            session = session,
            className = "overflow-child",
            x = 0,
            y = 0,
            width = 120,
            height = 50,
            position = CssPosition.ABSOLUTE,
            backgroundColor = childColor
        )
        clipContainer.addChild(overflowChild)

        val siblingColor = RgbaColor(60, 200, 130, 255)
        val followingSibling = makeWave18Box(
            session = session,
            className = "following-sibling",
            x = 80,
            y = 10,
            width = 40,
            height = 40,
            position = CssPosition.ABSOLUTE,
            backgroundColor = siblingColor
        )

        session.rootNode.addChild(clipContainer)
        session.rootNode.addChild(followingSibling)

        session.repaintManager.stepAnimationsAndRepaint(session, deltaMs = 0f)

        expect(clipContainer.bounds).toEqual(Rect(10, 10, 50, 50))
        expect(overflowChild.bounds).toEqual(Rect(10, 10, 120, 50))
        expect(followingSibling.bounds).toEqual(Rect(80, 10, 40, 40))

        val buf = session.canvas2D.getContext().imageBuffer
        expectPixelEquals(buf.getPixel(30, 30), childColor)
        expectPixelEquals(buf.getPixel(70, 30), rootBg)
        expectPixelEquals(buf.getPixel(95, 30), siblingColor)
    }
}
