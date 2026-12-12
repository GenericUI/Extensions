package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.component.tabs.TabBarStyle
import com.nexustools.genericui.component.tabs.TabIconPlacement
import com.nexustools.genericui.component.tabs.TabPosition
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssListStyleType
import com.nexustools.genericui.enums.css.CssPointerEvents
import com.nexustools.genericui.enums.css.CssVisibility
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.ext.alien.impl.ImageAlienImpl
import com.nexustools.genericui.ext.alien.impl.TabAlienImpl
import com.nexustools.genericui.ext.alien.impl.TabContainerAlienImpl
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.image.cache.ImageCacheManager
import com.nexustools.genericui.image.codec.LibPngCodec
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssAspectRatio
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssShadow
import com.nexustools.genericui.style.css.CssShadowList
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.css.CssTransformOp
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class W5AlienPainterHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "w5-alien-painter-host"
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
val alienWave5CoveragePainterAndWidgetsSuite: JestSuiteNode = jestSuite("AlienWave5CoveragePainterAndWidgetsTest") {

    test("AlienBootstrapPainter partial borders, ObjectFit image blits, list markers, and AlienRepaintManager tracePaintAt") {
        val session = AlienRenderSession(W5AlienPainterHostFactory(), 300, 240, offscreenOnly = true)
        session.themeMode = ThemeMode.DARK

        val box = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                width = CssLength.px(120),
                height = CssLength.px(80),
                backgroundColor = RgbaColor(40, 80, 120, 255),
                borderTopWidth = CssLength.px(3),
                borderRightWidth = CssLength.px(2),
                borderBottomWidth = CssLength.ZERO,
                borderLeftWidth = CssLength.ZERO,
                borderTopStyle = CssBorderStyle.DASHED,
                borderRightStyle = CssBorderStyle.SOLID,
                borderColor = RgbaColor.WHITE,
                borderRadius = CssCornerRadii(
                    topLeft = CssLength.px(8),
                    topRight = CssLength.px(12),
                    bottomRight = CssLength.px(4),
                    bottomLeft = CssLength.px(2)
                ),
                boxShadow = CssShadowList.of(CssShadow.px(2f, 2f, 4f, 0f, RgbaColor(0, 0, 0, 128)))
            )
        }
        val hiddenNode = AlienWidgetNode(tagName = "div", session = session).apply {
            visible = false
            bounds = Rect(10, 10, 40, 40)
        }
        val displayNoneNode = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(display = CssDisplay.NONE)
            bounds = Rect(10, 10, 40, 40)
        }
        val zeroScaleNode = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                width = CssLength.px(30),
                height = CssLength.px(30),
                transform = CssTransform.of(CssTransformOp.Scale(0f, 0f))
            )
        }
        session.rootNode.addChild(box)
        session.rootNode.addChild(hiddenNode)
        session.rootNode.addChild(displayNoneNode)
        session.rootNode.addChild(zeroScaleNode)

        session.layoutEngine.performLayout(session.rootNode, 300, 240)
        session.repaintManager.stepAnimationsAndRepaint(session, 16f)
        hiddenNode.bounds = Rect(10, 10, 40, 40)

        expect(session.repaintManager.tracePaintAt(session, -1, 10).startsWith("oob")).toBe(true)
        val traceIn = session.repaintManager.tracePaintAt(session, 20, 20)
        expect(traceIn.contains("pt=(20,20)")).toBe(true)
        expect(traceIn.contains("skip:notVisible")).toBe(true)

        // AlienBootstrapPainter direct image buffer & list marker variants
        val ctx = session.canvas2D.getContext()
        val imgBuf = ImageBuffer(16, 12, PixelFormat.RGBA_8888).apply {
            for (y in 0 until 12) for (x in 0 until 16) setPixel(x, y, RgbaColor(200, 100, 50, 255))
        }
        val roundedStyle = AlienResolvedVisualStyle(
            borderRadiusPx = 6f,
            cornerRadii = CssCornerRadii.px(6, 6, 6, 6),
            listStyleType = "disc",
            fontSizePx = 14f,
            textColor = RgbaColor.WHITE
        )
        for (fit in ObjectFit.entries) {
            AlienBootstrapPainter.paintImageBuffer(ctx, Rect(10, 10, 40, 40), imgBuf, fit, roundedStyle)
        }
        for (listType in listOf("none", "disc", "circle", "square", "lower-alpha", "upper-alpha", "decimal")) {
            AlienBootstrapPainter.paintListMarker(ctx, Rect(40, 20, 100, 24), roundedStyle.copy(listStyleType = listType), 2)
        }
    }

    test("AlienEventDispatcher hitTest, singular/identity transforms, horizontal scrollbar drag, and pointer transitions") {
        val session = AlienRenderSession(W5AlienPainterHostFactory(), 320, 200, offscreenOnly = true)
        session.styleSheets.clear()

        val scroller = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                width = CssLength.px(200),
                height = CssLength.px(120),
                overflowX = OverflowBehavior.SCROLL,
                overflowY = OverflowBehavior.AUTO
            )
        }
        val wideChild = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(width = CssLength.px(480), height = CssLength.px(40))
        }
        val btnA = AlienWidgetNode(tagName = "button", session = session).apply {
            computedStyle = ComputedStyle(width = CssLength.px(80), height = CssLength.px(30))
        }
        val singularBtn = AlienWidgetNode(tagName = "button", session = session).apply {
            computedStyle = ComputedStyle(
                width = CssLength.px(60),
                height = CssLength.px(24),
                transform = CssTransform.of(CssTransformOp.Scale(0f, 1f))
            )
        }
        scroller.addChild(wideChild)
        session.rootNode.addChild(scroller)
        session.rootNode.addChild(btnA)
        session.rootNode.addChild(singularBtn)

        session.layoutEngine.performLayout(session.rootNode, 320, 200)
        session.repaintManager.stepAnimationsAndRepaint(session, 16f)

        expect(session.eventDispatcher.isPointPassthroughToUnderlay(5f, 5f)).toBe(false)
        expect(session.eventDispatcher.findUncoveredUnderlaySlotAt(5f, 5f)).toBeNull()

        var btnAClicks = 0
        btnA.onClick = { btnAClicks++ }
        val bx = btnA.bounds.x + 10f
        val by = btnA.bounds.y + 10f
        session.eventDispatcher.dispatchPointerMove(PointerEvent(x = bx, y = by))
        expect(btnA.hoveredState).toBe(true)
        session.eventDispatcher.dispatchPointerDown(PointerEvent(x = bx, y = by))
        expect(btnA.activePressedState).toBe(true)
        session.eventDispatcher.dispatchPointerUp(PointerEvent(x = bx, y = by))
        expect(btnAClicks).toBe(1)

        // Horizontal scrollbar drag along bottom edge of scroller
        val sbY = (scroller.bounds.bottom - 4).toFloat()
        val sbX = (scroller.bounds.x + 15).toFloat()
        session.eventDispatcher.dispatchPointerDown(PointerEvent(x = sbX, y = sbY))
        session.eventDispatcher.dispatchPointerMove(PointerEvent(x = sbX + 50f, y = sbY))
        session.eventDispatcher.dispatchPointerUp(PointerEvent(x = sbX + 50f, y = sbY))
    }

    test("TabAlienImpl, TabContainerAlienImpl, and ImageAlienImpl sizing & icon/close hit testing") {
        ImageCacheManager.clearCache()
        try {
            val session = AlienRenderSession(W5AlienPainterHostFactory(), 420, 260, offscreenOnly = true)
            val tabs = TabContainerAlienImpl(session)
            tabs.applyComponentStyle(ComponentStyle())
            tabs.setTabPositionNative(TabPosition.TOP)
            tabs.setTabBarStyleNative(TabBarStyle.PILLS)

            val tab1 = TabAlienImpl(initialClosable = true, session = session)
            tab1.setTabIdNative("tab-1")
            tab1.setTitleNative("Home")
            tab1.setDirtyNative(true)
            tab1.setBadgeNative("2", "bg-primary")
            tab1.setIconSizePxNative(16)
            tab1.setIconPlacementNative(TabIconPlacement.TOP)
            val iconPng = LibPngCodec.encode(ImageBuffer(8, 8, PixelFormat.RGBA_8888).apply {
                setPixel(2, 2, RgbaColor(255, 200, 0, 255))
            })
            ImageCacheManager.putInCache("https://w5.alien.test/tab-ico.png", iconPng)
            tab1.setIconNative("https://w5.alien.test/tab-ico.png")

            val content1 = AlienFactory(W5AlienPainterHostFactory()).createContainer("tab-body-1")
            val btnTab = TabAlienImpl(initialClosable = false, session = session).apply {
                setTabIdNative("btn-plus")
                setTitleNative("+")
            }

            tabs.addTabNative(tab1, content1, 0)
            tabs.addButtonTabNative(btnTab, -1)
            tabs.setTabTitleNative(0, "Home Edited")
            tabs.updateTabNative(0, tab1)
            tabs.setSelectedTabIndex(0, fadeTransition = false)
            expect(tabs.getSelectedTabIndex()).toBe(0)

            // ImageAlienImpl sizing combinations (width-only, height-only, maxWidth, fallback text)
            val imgUrl = "https://w5.alien.test/pic.png"
            val picBuf = ImageBuffer(20, 10, PixelFormat.RGBA_8888).apply {
                setPixel(1, 1, RgbaColor(50, 150, 250, 255))
            }
            ImageCacheManager.putInCache(imgUrl, LibPngCodec.encode(picBuf), picBuf)
            val imgImpl = ImageAlienImpl(session)
            imgImpl.setSourceUrl(imgUrl)
            imgImpl.setObjectFit(ObjectFit.COVER)
            imgImpl.setFallbackText("Pic")
            imgImpl.ensureImageLoaded(imgUrl)
            expect(imgImpl.getSourceUrl()).toBe(imgUrl)
            expect(imgImpl.getObjectFit()).toEqual(ObjectFit.COVER)

            imgImpl.node.computedStyle = ComputedStyle(width = CssLength.px(40), aspectRatio = CssAspectRatio(2f, 1f))
            val imgMissing = ImageAlienImpl(session).apply {
                setSourceUrl("https://w5.alien.test/missing.png")
                setFallbackText("Missing")
                node.computedStyle = ComputedStyle(height = CssLength.px(30), maxHeight = CssLength.px(25))
            }

            session.rootNode.addChild(tabs.node)
            session.rootNode.addChild(imgImpl.node)
            session.rootNode.addChild(imgMissing.node)
            session.layoutEngine.performLayout(session.rootNode, 420, 260)
            session.repaintManager.stepAnimationsAndRepaint(session, 16f)

            var closed = 0
            tab1.setOnCloseClicked { closed++ }
            tabs.setOnTabCloseRequested { true }
            tabs.removeTabNative(0)
            tabs.clearChildrenNative()
        } finally {
            ImageLoader.evictFromCache("https://w5.alien.test/tab-ico.png")
            ImageLoader.evictFromCache("https://w5.alien.test/pic.png")
            ImageCacheManager.clearCache()
        }
    }
}
