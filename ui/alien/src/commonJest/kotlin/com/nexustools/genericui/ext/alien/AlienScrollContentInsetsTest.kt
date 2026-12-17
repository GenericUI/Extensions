package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.ext.alien.impl.ContainerAlienImpl
import com.nexustools.genericui.ext.alien.impl.ScrollViewAlienImpl
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val alienScrollContentInsetsSuite: JestSuiteNode = jestSuite("AlienScrollContentInsetsTest") {

    beforeEach {
        AlienExtension.useSystemCanvasRenderer()
        GenericUI.initialize(object : com.nexustools.genericui.core.NativeFactory {
            override val backendTarget = BackendTarget.Windows
            override val backendName = "test-alien-insets"
            private val d = AlienFactory(this)
            override fun createApplication() = throw UnsupportedOperationException()
            override fun createWindow() = throw UnsupportedOperationException()
            override fun createMenuBar() = d.createMenuBar()
            override fun createMenu() = d.createMenu()
            override fun createMenuItem(checkable: Boolean, radio: Boolean) = d.createMenuItem(checkable, radio)
            override fun createContextMenu() = d.createContextMenu()
            override fun createDockWorkspace() = d.createDockWorkspace()
            override fun createDockArea() = d.createDockArea()
            override fun createDockGroup() = d.createDockGroup()
            override fun createDockPanel() = d.createDockPanel()
            override fun createDockWindow() = d.createDockWindow()
            override fun createToolPalette() = d.createToolPalette()
            override fun createBookContainer() = d.createBookContainer()
            override fun createContainer(classPrefix: String) = d.createContainer(classPrefix)
            override fun createContainer(classPrefix: String, tagName: String) = d.createContainer(classPrefix, tagName)
            override fun createStyledContainer(classPrefix: String, tagName: String) = d.createStyledContainer(classPrefix, tagName)
            override fun createStyledComponent(classPrefix: String, tagName: String) = d.createStyledComponent(classPrefix, tagName)
            override fun createScrollView() = d.createScrollView()
            override fun createDivider() = d.createDivider()
            override fun createText(tagName: String, classPrefix: String) = d.createText(tagName, classPrefix)
            override fun createMarkdownView() = d.createMarkdownView()
            override fun createImage() = d.createImage()
            override fun createTable() = d.createTable()
            override fun createButton(classPrefix: String) = d.createButton(classPrefix)
            override fun createStyledButton(classPrefix: String) = d.createStyledButton(classPrefix)
            override fun createDropdown() = d.createDropdown()
            override fun createTextInput(multiline: Boolean) = d.createTextInput(multiline)
            override fun createStyledTextInput(multiline: Boolean, classPrefix: String) =
                d.createStyledTextInput(multiline, classPrefix)
            override fun createSelect() = d.createSelect()
            override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean) = d.createCheckbox(switchStyle, radioStyle)
            override fun createRangeSlider() = d.createRangeSlider()
            override fun createTab(closable: Boolean) = d.createTab(closable)
            override fun createTabContainer() = d.createTabContainer()
            override fun createNavbar() = d.createNavbar()
            override fun createBottomNavigationBar() = d.createBottomNavigationBar()
            override fun createProgressBar() = d.createProgressBar()
            override fun createSpinner() = d.createSpinner()
            override fun createPopover() = d.createPopover()
            override fun createDialogWindow() = d.createDialogWindow()
            override fun createFileBrowserDialog() = throw UnsupportedOperationException()
            override fun createStandardDialogs() = throw UnsupportedOperationException()
            override fun createLazyList() = d.createLazyList()
            override fun createLazyGrid() = d.createLazyGrid()
            override fun createTreeView() = d.createTreeView()
            override fun createPermissionManager() = throw UnsupportedOperationException()
            override fun createSystemTray() = throw UnsupportedOperationException()
            override fun createNetworkMonitor() = throw UnsupportedOperationException()
        })
    }

    afterEach {
        AlienExtension.useSystemCanvasRenderer()
    }

    it("offsets layout, preserves full-bounds underscroll paint clip, and reveals bottom content clear of bottom inset") {
        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(240)
            style.height = CssLength.px(300)
        }
        alienRoot.ensureNativeImpl()
        val session = alienRoot.renderSession!!

        val scrollView = ScrollView().apply {
            style.width = CssLength.px(240)
            style.height = CssLength.px(300)
            scrollContentInsets = EdgeInsets(top = 50, right = 10, bottom = 70, left = 20)
        }
        val child = Container().apply {
            style.width = CssLength.px(180)
            style.height = CssLength.px(400)
            style.backgroundColor = RgbaColor(20, 140, 220, 255)
        }
        scrollView.addChild(child)
        alienRoot.addChild(scrollView)

        session.forceFullRepaint(0f)

        val svImpl = scrollView.nativeImpl as ScrollViewAlienImpl
        val svNode = svImpl.node
        val childNode = (child.nativeImpl as ContainerAlienImpl).node

        expect(svImpl.getScrollContentInsets()).toEqual(EdgeInsets(top = 50, right = 10, bottom = 70, left = 20))
        expect(svNode.viewportContentHeight).toEqual(180) // 300 - 50 - 70
        expect(svNode.viewportContentWidth).toEqual(200) // 240 - 20 - 10 - 10(scrollbar gutter)
        expect(childNode.bounds.x).toEqual(20)
        expect(childNode.bounds.y).toEqual(50)
        expect(svNode.scrollHeight).toEqual(400)

        // Scroll down 100px: child top moves to 50 - 100 = -50 and paints into [0, 50) underscroll band
        svImpl.scrollTo(0, 100)
        session.forceFullRepaint(0f)
        expect(childNode.bounds.y).toEqual(-50)
        val underTopChromePixel = session.canvas2D.getContext().imageBuffer.getPixel(40, 25)
        expect(underTopChromePixel).toEqual(RgbaColor(20, 140, 220, 255))

        // Scroll to bottom: maxScrollY = 400 - 180 = 220, child bottom = 50 - 220 + 400 = 230 == 300 - 70
        svImpl.scrollToBottom()
        session.forceFullRepaint(0f)
        expect(svNode.scrollOffsetY).toEqual(220)
        expect(childNode.bounds.bottom).toEqual(230)
    }

    it("applies scrollContentInsets to sticky thresholds and fixed containing block") {
        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(300)
            style.height = CssLength.px(300)
            style.overflow = OverflowBehavior.AUTO
        }
        alienRoot.ensureNativeImpl()
        val session = alienRoot.renderSession!!
        session.rootNode.setScrollContentInsets(EdgeInsets(top = 40, right = 0, bottom = 60, left = 0))

        val stickyTop = Container().apply {
            style.position = CssPosition.STICKY
            style.top = CssLength.px(0)
            style.width = CssLength.px(120)
            style.height = CssLength.px(30)
        }
        val fixedTop = Container().apply {
            style.position = CssPosition.FIXED
            style.top = CssLength.px(0)
            style.left = CssLength.px(0)
            style.width = CssLength.PERCENT_100
            style.height = CssLength.px(24)
        }
        val filler = Container().apply {
            style.width = CssLength.px(120)
            style.height = CssLength.px(800)
        }
        alienRoot.addChild(stickyTop)
        alienRoot.addChild(fixedTop)
        alienRoot.addChild(filler)

        session.forceFullRepaint(0f)
        val stickyNode = (stickyTop.nativeImpl as ContainerAlienImpl).node
        val fixedNode = (fixedTop.nativeImpl as ContainerAlienImpl).node

        expect(stickyNode.bounds.y).toEqual(40)
        expect(fixedNode.bounds.y).toEqual(40)
        expect(fixedNode.bounds.height).toEqual(24)

        session.rootNode.scrollTo(0, 150)
        session.forceFullRepaint(0f)
        expect(stickyNode.bounds.y).toEqual(40)
        expect(fixedNode.bounds.y).toEqual(40)
    }

    it("insets vertical and horizontal scrollbar tracks and routes hit-test, thumb drag, and track-click") {
        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(220)
            style.height = CssLength.px(260)
        }
        alienRoot.ensureNativeImpl()
        val session = alienRoot.renderSession!!

        val scroller = Container().apply {
            style.width = CssLength.px(220)
            style.height = CssLength.px(260)
            style.overflow = OverflowBehavior.AUTO
        }
        val content = Container().apply {
            style.width = CssLength.px(500)
            style.height = CssLength.px(500)
        }
        scroller.addChild(content)
        alienRoot.addChild(scroller)

        session.forceFullRepaint(0f)
        val sNode = (scroller.nativeImpl as ContainerAlienImpl).node
        sNode.setScrollContentInsets(EdgeInsets(top = 40, right = 12, bottom = 50, left = 16))
        session.forceFullRepaint(0f)

        val sStyle = sNode.resolveVisualStyle()
        val metrics = AlienScrollbarPainter.shared.computeMetrics(sNode, sStyle)
        expect(metrics.showVertical).toBe(true)
        expect(metrics.showHorizontal).toBe(true)

        val vBar = metrics.verticalBar!!
        val hBar = metrics.horizontalBar!!
        // Vertical track: y=[40, 260-50-10=200), x=[220-12-10=198, 208)
        expect(vBar.trackRect.y).toEqual(40)
        expect(vBar.trackRect.bottom).toEqual(200)
        expect(vBar.trackRect.right).toEqual(208)
        // Horizontal track: x=[16, 220-12-10=198), y=[260-50-10=200, 210)
        expect(hBar.trackRect.x).toEqual(16)
        expect(hBar.trackRect.right).toEqual(198)
        expect(hBar.trackRect.bottom).toEqual(210)

        // Point inside top inset above vertical track must NOT hit scrollbar
        val trackX = (vBar.trackRect.x + vBar.trackRect.width / 2).toFloat()
        expect(AlienScrollbarPainter.shared.hitTest(sNode, sStyle, trackX, 20f)).toBeNull()

        // Hit thumb and drag
        val thumbCenterY = (vBar.thumbRect.y + vBar.thumbRect.height / 2).toFloat()
        val hitThumb = AlienScrollbarPainter.shared.hitTest(sNode, sStyle, trackX, thumbCenterY)
        expect(hitThumb?.part).toEqual(AlienScrollbarPainter.HitPart.THUMB)

        session.eventDispatcher.dispatchPointerDown(PointerEvent(x = trackX, y = thumbCenterY, button = 0))
        session.eventDispatcher.dispatchPointerMove(PointerEvent(x = trackX, y = thumbCenterY + 50f, button = 0))
        session.eventDispatcher.dispatchPointerUp(PointerEvent(x = trackX, y = thumbCenterY + 50f, button = 0))
        val afterDragY = sNode.scrollOffsetY
        expect(afterDragY > 0).toBe(true)

        // Track click below thumb pages further down
        val trackAfterY = (vBar.trackRect.bottom - 4).toFloat()
        session.eventDispatcher.dispatchPointerDown(PointerEvent(x = trackX, y = trackAfterY, button = 0))
        session.eventDispatcher.dispatchPointerUp(PointerEvent(x = trackX, y = trackAfterY, button = 0))
        expect(sNode.scrollOffsetY > afterDragY).toBe(true)
    }
}
