package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.css.CssBoxSizing
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.alien.impl.ContainerAlienImpl
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val alienScrollbarAndOverflowSuite: JestSuiteNode = jestSuite("AlienScrollbarAndOverflowTest") {

    beforeEach {
        AlienExtension.useSystemCanvasRenderer()
        GenericUI.initialize(object : com.nexustools.genericui.core.NativeFactory {
                override val backendTarget = com.nexustools.genericui.enums.system.BackendTarget.Windows
                override val backendName = "test-alien-sb"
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
                override fun createNotificationManager() = throw UnsupportedOperationException()
                override fun createNetworkMonitor() = throw UnsupportedOperationException()
            })
    }

    afterEach {
        AlienExtension.useSystemCanvasRenderer()
    }

    it("testAutoOverflowDynamicallyShowsHidesScrollbarsAndSupportsThumbDragAndTrackClick") {
        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(320)
            style.height = CssLength.px(240)
        }
        alienRoot.ensureNativeImpl()
        val session = alienRoot.renderSession!!

        val scroller = Container().apply {
            style.width = CssLength.px(200)
            style.height = CssLength.px(100)
            style.overflow = OverflowBehavior.AUTO
        }
        val inner = Container().apply {
            style.width = CssLength.px(180)
            style.height = CssLength.px(60)
            style.backgroundColor = RgbaColor(40, 120, 220, 255)
        }
        scroller.addChild(inner)
        alienRoot.addChild(scroller)

        session.forceFullRepaint(0f)
        val scrollerImpl = scroller.nativeImpl as ContainerAlienImpl
        val sNode = scrollerImpl.node
        var sStyle = sNode.resolveVisualStyle()

        // Content fits (60 <= 100): no scrollbar chrome shown
        val fitMetrics = AlienScrollbarPainter.shared.computeMetrics(sNode, sStyle)
        expect(fitMetrics.showVertical).toBe(false)
        expect(fitMetrics.showHorizontal).toBe(false)

        // Grow content to 300px tall -> vertical scrollbar appears and gutter is reserved
        var lastScrollY = -1
        scroller.setOnScroll { _, y -> lastScrollY = y }
        inner.style.height = CssLength.px(300)
        session.forceFullRepaint(0f)

        sStyle = sNode.resolveVisualStyle()
        val overflowMetrics = AlienScrollbarPainter.shared.computeMetrics(sNode, sStyle)
        expect(overflowMetrics.showVertical).toBe(true)
        expect(overflowMetrics.showHorizontal).toBe(false)
        expect(overflowMetrics.gutterRightPx).toEqual(AlienScrollbarPainter.DEFAULT_THICKNESS_PX)
        val vBar = overflowMetrics.verticalBar!!
        expect(vBar.canScroll).toBe(true)

        // Drag scrollbar thumb downward
        val thumbCx = vBar.thumbRect.x + vBar.thumbRect.width / 2f
        val thumbCy = vBar.thumbRect.y + vBar.thumbRect.height / 2f
        expect(session.eventDispatcher.dispatchPointerDown(PointerEvent(x = thumbCx, y = thumbCy))).toBe(true)
        expect(sNode.activeScrollbarDragAxis).toEqual(AlienScrollbarPainter.Axis.VERTICAL)
        expect(session.eventDispatcher.dispatchPointerMove(PointerEvent(x = thumbCx, y = thumbCy + 35f))).toBe(true)
        expect(session.eventDispatcher.dispatchPointerUp(PointerEvent(x = thumbCx, y = thumbCy + 35f))).toBe(true)
        expect(sNode.activeScrollbarDragAxis).toBeNull()
        expect(sNode.scrollOffsetY > 0).toBe(true)
        expect(lastScrollY).toEqual(sNode.scrollOffsetY)

        // Track click below thumb advances page-down
        val afterDragY = sNode.scrollOffsetY
        val updatedMetrics = AlienScrollbarPainter.shared.computeMetrics(sNode, sNode.resolveVisualStyle())
        val updatedVBar = updatedMetrics.verticalBar!!
        val trackClickY = (updatedVBar.thumbRect.bottom + 4).coerceAtMost(updatedVBar.trackRect.bottom - 1).toFloat()
        if (trackClickY >= updatedVBar.thumbRect.bottom) {
            expect(session.eventDispatcher.dispatchPointerDown(PointerEvent(x = thumbCx, y = trackClickY))).toBe(true)
            expect(sNode.scrollOffsetY >= afterDragY).toBe(true)
        }

        // Shrink content back to 40px -> vertical scrollbar hides dynamically and scrollOffsetY clamps to 0
        inner.style.height = CssLength.px(40)
        session.forceFullRepaint(0f)
        val shrunkMetrics = AlienScrollbarPainter.shared.computeMetrics(sNode, sNode.resolveVisualStyle())
        expect(shrunkMetrics.showVertical).toBe(false)
        expect(sNode.scrollOffsetY).toEqual(0)
    }

    it("testScrollAlwaysVisibleClipBlocksScrollingAndWheelChainsToParent") {
        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(320)
            style.height = CssLength.px(240)
        }
        alienRoot.ensureNativeImpl()
        val session = alienRoot.renderSession!!

        val parentScroller = Container().apply {
            style.width = CssLength.px(240)
            style.height = CssLength.px(120)
            style.overflowY = OverflowBehavior.SCROLL
        }
        val childScroller = Container().apply {
            style.width = CssLength.px(200)
            style.height = CssLength.px(100)
            style.overflow = OverflowBehavior.AUTO
        }
        val childContent = Container().apply {
            style.width = CssLength.px(160)
            style.height = CssLength.px(200)
        }
        childScroller.addChild(childContent)
        val spacer = Container().apply {
            style.width = CssLength.px(160)
            style.height = CssLength.px(200)
        }
        parentScroller.addChild(childScroller)
        parentScroller.addChild(spacer)

        val clipContainer = Container().apply {
            style.width = CssLength.px(180)
            style.height = CssLength.px(80)
            style.overflow = OverflowBehavior.CLIP
        }
        val clipContent = Container().apply {
            style.width = CssLength.px(160)
            style.height = CssLength.px(240)
        }
        clipContainer.addChild(clipContent)

        alienRoot.addChild(parentScroller)
        alienRoot.addChild(clipContainer)
        session.forceFullRepaint(0f)

        val parentNode = (parentScroller.nativeImpl as ContainerAlienImpl).node
        val childNode = (childScroller.nativeImpl as ContainerAlienImpl).node
        val clipNode = (clipContainer.nativeImpl as ContainerAlienImpl).node

        // SCROLL always renders scrollbar chrome and reserves gutter
        val parentMetrics = AlienScrollbarPainter.shared.computeMetrics(parentNode, parentNode.resolveVisualStyle())
        expect(parentMetrics.showVertical).toBe(true)
        expect(parentMetrics.gutterRightPx).toEqual(AlienScrollbarPainter.DEFAULT_THICKNESS_PX)

        // CLIP never renders scrollbars, never reserves gutter, blocks scrollTo and wheel
        val clipMetrics = AlienScrollbarPainter.shared.computeMetrics(clipNode, clipNode.resolveVisualStyle())
        expect(clipMetrics.showVertical).toBe(false)
        expect(clipMetrics.gutterRightPx).toEqual(0)
        clipContainer.scrollTo(20, 40)
        expect(clipNode.scrollOffsetX).toEqual(0)
        expect(clipNode.scrollOffsetY).toEqual(0)
        val cx = clipNode.bounds.x + 20f
        val cy = clipNode.bounds.y + 20f
        session.eventDispatcher.dispatchWheel(WheelEvent(x = cx, y = cy, deltaX = 0f, deltaY = 50f))
        expect(clipNode.scrollOffsetY).toEqual(0)

        // Wheel over childScroller scrolls child first, then chains to parentScroller when child hits bottom
        val chX = childNode.bounds.x + 20f
        val chY = childNode.bounds.y + 20f
        session.eventDispatcher.dispatchWheel(WheelEvent(x = chX, y = chY, deltaX = 0f, deltaY = 60f))
        expect(childNode.scrollOffsetY).toEqual(60)
        expect(parentNode.scrollOffsetY).toEqual(0)

        // Advance child to bottom, then wheel again -> parent scrolls via wheel chaining
        childScroller.scrollTo(0, childNode.scrollHeight)
        val beforeChainParentY = parentNode.scrollOffsetY
        expect(session.eventDispatcher.dispatchWheel(WheelEvent(x = chX, y = chY, deltaX = 0f, deltaY = 40f))).toBe(true)
        expect(parentNode.scrollOffsetY > beforeChainParentY).toBe(true)
    }

    it("testStrictW3cIsolationSkipsBootstrapHeuristicsAndHonorsInitialValues") {
        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(400)
            style.height = CssLength.px(300)
            removeStyleSheet(IAlien.BOOTSTRAP_STYLE_SHEET_ID)
            insertApplicationStyleSheets = -1
        }
        alienRoot.ensureNativeImpl()
        val session = alienRoot.renderSession!!
        expect(session.hasBootstrapStyleSheet).toBe(false)
        expect(session.insertApplicationStyleSheets).toEqual(-1)

        val btnBox = com.nexustools.genericui.component.action.Button("Strict W3C").apply {
            bootstrap.type = BootstrapType.DANGER
            addClass("overflow-hidden", "w-100", "p-3")
        }
        alienRoot.addChild(btnBox)
        session.forceFullRepaint(0f)

        val btnNode = (btnBox.nativeImpl as com.nexustools.genericui.ext.alien.impl.AlienImpl).node
        val style = btnNode.resolveVisualStyle()
        // Strictly honors W3C initial values (box-sizing: content-box, overflow: visible, transparent bg)
        expect(style.boxSizing).toEqual(CssBoxSizing.CONTENT_BOX)
        expect(style.overflowX).toEqual(OverflowBehavior.VISIBLE)
        expect(style.overflowY).toEqual(OverflowBehavior.VISIBLE)
        expect(style.backgroundColor).toEqual(RgbaColor.TRANSPARENT)

        // Mounted W3C stylesheet overrides still apply cleanly
        val webSheet = CssStyleSheet.parse("div.clipped { overflow-y: clip; box-sizing: border-box; }")
        alienRoot.addStyleSheet(webSheet)
        val clippedDiv = Container().apply { htmlTag = "div"; addClass("clipped") }
        alienRoot.addChild(clippedDiv)
        val clippedStyle = (clippedDiv.nativeImpl as ContainerAlienImpl).node.resolveVisualStyle()
        expect(clippedStyle.boxSizing).toEqual(CssBoxSizing.BORDER_BOX)
        expect(clippedStyle.overflowY).toEqual(OverflowBehavior.CLIP)
        // W3C paired axis rule: overflow-x: visible pairs with overflow-y: clip -> clip
        expect(clippedStyle.overflowX).toEqual(OverflowBehavior.CLIP)
    }
}
