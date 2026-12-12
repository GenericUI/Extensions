package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.tabs.TabBarStyle
import com.nexustools.genericui.component.tabs.TabIconPlacement
import com.nexustools.genericui.component.tabs.TabPosition
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.Orientation
import com.nexustools.genericui.enums.ui.Placement
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.alien.impl.AlienUnderlayExtensionSlotNode
import com.nexustools.genericui.ext.alien.impl.ContainerAlienImpl
import com.nexustools.genericui.ext.alien.impl.DialogWindowAlienImpl
import com.nexustools.genericui.ext.alien.impl.ImageAlienImpl
import com.nexustools.genericui.ext.alien.impl.LazyListAlienImpl
import com.nexustools.genericui.ext.alien.impl.PopoverAlienImpl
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
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.css.StyleSheetRegistry
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class W8WidgetsHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "w8-alien-widgets-host"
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
val wave8AlienWidgetsAndImplsSuite: JestSuiteNode = jestSuite("Wave8AlienWidgetsAndImpls") {
    var savedFactory: NativeFactory? = null

    beforeEach {
        savedFactory = GenericUI.activeFactory
    }

    afterEach {
        if (savedFactory != null) {
            GenericUI.initialize(savedFactory!!)
        } else {
            GenericUI.activeFactory = null
        }
    }

    test("AlienContainer, AlienImplProvider, and AlienPrecompiledBootstrapStyleSheet stylesheet/session/theme/customImpl APIs") {
        val host = W8WidgetsHostFactory()
        GenericUI.initialize(host)

        val container = AlienContainer().apply {
            style.width = CssLength.px(320)
            style.height = CssLength.px(240)
        }
        var themeCalls = 0
        val listener: (ThemeMode?) -> Unit = { themeCalls++ }
        val disp = container.addThemeModeListener(listener)
        container.themeMode = ThemeMode.DARK
        expect(container.themeMode).toEqual(ThemeMode.DARK)
        expect(themeCalls).toEqual(1)
        container.removeThemeModeListener(listener)
        disp.dispose()

        val customSheet = AlienPrecompiledBootstrapStyleSheet.wrapCssStyleSheet(
            CssStyleSheet.parse(".w8-sheet { opacity: 0.9; }"),
            "w8-custom-sheet"
        )
        container.addStyleSheet(customSheet)
        expect(container.hasStyleSheet(customSheet)).toBe(true)
        expect(container.getStyleSheets().isNotEmpty()).toBe(true)
        expect(container.getStyleSheetPaths().isNotEmpty()).toBe(true)
        container.applyPrecompiledStyleSheet(customSheet, 320)
        container.removeStyleSheet(customSheet)
        expect(container.hasStyleSheet(customSheet)).toBe(false)

        container.addStyleSheet("w8/path.scss")
        expect(container.hasStyleSheet("w8/path.scss")).toBe(false)
        expect(container.removeStyleSheet("w8/path.scss")).toBe(false)

        // Ensure repaintAlien auto-realizes when nativeImpl is null and resizeAlienViewport resizes session
        container.repaintAlien(16f)
        expect(container.getOrCreateRenderSession()).toBeNotNull()
        container.resizeAlienViewport(400, 300)
        expect(container.renderSession?.viewportWidth).toEqual(400)

        // Custom alien component impl check
        val provider = AlienImplProvider(container)
        expect(provider.hasCustomAlienComponentImpl(Container::class)).toBe(false)
        provider.registerAlienComponentImpl(Container::class) { ContainerAlienImpl("custom") }
        expect(provider.hasCustomAlienComponentImpl(Container::class)).toBe(true)
        provider.applyStyleSheet(".w8-inline { color: red; }", "w8.css")

        // StyleSheetRegistry match path in AlienPrecompiledBootstrapStyleSheet
        val testResId = com.nexustools.genericui.resources.ResourceID(
            id = 0x7f050001,
            type = com.nexustools.genericui.resources.ResourceType.STYLE,
            name = "w8-custom-sheet",
            relativePath = "w8-custom-sheet"
        )
        StyleSheetRegistry.register("w8-custom-sheet", "styles/alien-inline.css", testResId, customSheet)
        expect(
            AlienPrecompiledBootstrapStyleSheet.matchesResourceId(
                customSheet,
                testResId
            )
        ).toBe(true)
        container.dispose()
    }

    test("AlienUnderlayExtensionSlotNode, PopoverAlienImpl, DialogWindowAlienImpl, LazyListAlienImpl, and ImageAlienImpl") {
        val session = AlienRenderSession(W8WidgetsHostFactory(), 320, 240, offscreenOnly = true)

        // AlienUnderlayExtensionSlotNode with DRAW_OVER attribute, defaults, pointer/wheel/key, and dispose
        val wrapped = ContainerAlienImpl("ext-widget").apply {
            node.bounds = Rect(10, 10, 80, 40)
        }
        val slotDefault = AlienUnderlayExtensionSlotNode(wrappedNativeImpl = wrapped)
        slotDefault.node.attributes["data-alien-layer-mode"] = "DRAW_OVER"
        val slot = AlienUnderlayExtensionSlotNode(wrappedNativeImpl = wrapped, session = session)
        slot.layerMode = AlienExtensionLayerMode.DRAW_OVER
        slot.node.onPointerMove?.invoke(PointerEvent(15f, 20f))
        slot.node.onWheel?.invoke(WheelEvent(x = 0f, y = 0f, deltaX = 0f, deltaY = -1f))
        slot.node.onKeyDown?.invoke(KeyEvent("A"))
        slot.node.onKeyUp?.invoke(KeyEvent("A"))
        expect(slot.passthroughPointerMoveCount).toEqual(1)
        expect(slot.passthroughWheelCount).toEqual(1)
        expect(slot.lastPassthroughPoint).toEqual(15f to 20f)
        slot.dispose()
        slotDefault.dispose()

        // PopoverAlienImpl & DialogWindowAlienImpl default constructors + customPaint with non-empty title
        val popDefault = PopoverAlienImpl()
        popDefault.dispose()
        val pop = PopoverAlienImpl(session).apply {
            setTitle("Popover Title")
            setPlacement(Placement.BOTTOM)
            showAnchored(null, 10, 20)
            node.computedStyle = ComputedStyle(width = CssLength.px(120), height = CssLength.px(60))
        }
        val dlgDefault = DialogWindowAlienImpl()
        dlgDefault.dispose()
        val dlg = DialogWindowAlienImpl(session).apply {
            setTitle("Dialog Title")
            setModal(true)
            setFullscreen(false)
            showDialog(null)
            node.computedStyle = ComputedStyle(width = CssLength.px(160), height = CssLength.px(80))
        }
        session.rootNode.addChild(pop.node)
        session.rootNode.addChild(dlg.node)
        session.layoutEngine.performLayout(session.rootNode, 320, 240)
        session.repaintManager.stepAnimationsAndRepaint(session, 16f)
        pop.hide()
        dlg.closeDialog()

        // LazyListAlienImpl horizontal orientation, notifyItemRangeChanged, scrollToIndex
        val list = LazyListAlienImpl(session)
        list.setOrientation(Orientation.HORIZONTAL)
        list.setItemCount(10) { idx -> ContainerAlienImpl("row-$idx", session = session) }
        list.notifyItemRangeChanged(2, 3)
        list.scrollToIndex(4)
        expect(list.node.children.isNotEmpty()).toBe(true)

        // ImageAlienImpl default constructor, blank URL, intrinsic sizing, cssW+cssH, maxW ratio scaling
        ImageCacheManager.clearCache()
        try {
            val imgDefault = ImageAlienImpl()
            expect(imgDefault.ensureImageLoaded("")).toBeNull()
            imgDefault.dispose()

            val imgUrl = "https://w8.alien.test/img.png"
            val buf = ImageBuffer(40, 20, PixelFormat.RGBA_8888).apply {
                setPixel(2, 2, RgbaColor(200, 50, 50, 255))
            }
            ImageCacheManager.putInCache(imgUrl, LibPngCodec.encode(buf), buf)

            val imgExplicit = ImageAlienImpl(session).apply {
                setSourceUrl(imgUrl)
                ensureImageLoaded()
                node.computedStyle = ComputedStyle(width = CssLength.px(60), height = CssLength.px(30))
            }
            val imgIntrinsic = ImageAlienImpl(session).apply {
                setSourceUrl(imgUrl)
                ensureImageLoaded()
            }
            val imgMaxW = ImageAlienImpl(session).apply {
                setSourceUrl(imgUrl)
                ensureImageLoaded()
                node.computedStyle = ComputedStyle(maxWidth = CssLength.px(20))
            }
            session.rootNode.addChild(imgExplicit.node)
            session.rootNode.addChild(imgIntrinsic.node)
            session.rootNode.addChild(imgMaxW.node)
            session.layoutEngine.performLayout(session.rootNode, 320, 240)
            expect(imgExplicit.node.bounds.width).toEqual(60)
            expect(imgIntrinsic.node.bounds.width).toEqual(40)
            expect(imgMaxW.node.bounds.width).toEqual(20)
            expect(imgMaxW.node.bounds.height).toEqual(10)
        } finally {
            ImageCacheManager.clearCache()
        }
    }

    test("TabAlienImpl & TabContainerAlienImpl default constructors, close hit, userPointerDown, icon checks, and dark paint") {
        ImageCacheManager.clearCache()
        try {
            val session = AlienRenderSession(W8WidgetsHostFactory(), 360, 220, offscreenOnly = true)
            session.themeMode = ThemeMode.DARK

            val defaultTab = TabAlienImpl()
            defaultTab.dispose()
            val defaultTabs = TabContainerAlienImpl()
            defaultTabs.dispose()

            val tabs = TabContainerAlienImpl(session)
            tabs.setTabPositionNative(TabPosition.TOP)
            tabs.setTabBarStyleNative(TabBarStyle.TABS)

            // Blank icon buffer (hasVisiblePixels == false) and exact-size icon buffer (no resize) via non-http paths
            val blankIconUrl = "local/w8-blank.png"
            val blankBuf = ImageBuffer(16, 16, PixelFormat.RGBA_8888)
            ImageCacheManager.putInCache(blankIconUrl, LibPngCodec.encode(blankBuf), blankBuf)

            val exactIconUrl = "local/w8-exact.svg"
            val exactBuf = ImageBuffer(20, 20, PixelFormat.RGBA_8888).apply {
                setPixel(4, 4, RgbaColor(255, 255, 255, 255))
            }
            ImageCacheManager.putInCache(exactIconUrl, LibPngCodec.encode(exactBuf), exactBuf)

            val tabA = TabAlienImpl(initialClosable = true, session = session).apply {
                setTabIdNative("a")
                setTitleNative("Alpha")
                setIconNative(blankIconUrl)
                setIconNative(exactIconUrl)
                setEditableNative(true)
                setDirtyNative(true)
                setBadgeNative("9", "bg-danger")
            }
            expect(tabA.iconText).toEqual(exactIconUrl)
            expect(tabA.decodedIconBuffer).toBeNotNull()
            expect(tabA.dirtyState).toBe(true)
            expect(tabA.editableState).toBe(true)
            expect(tabA.badgeText).toEqual("9")
            expect(tabA.badgeVariantCss).toEqual("bg-danger")
            expect(tabA.customHeaderImpl).toBeNull()

            var tabPointerDowns = 0
            tabA.setOnPointerDown { tabPointerDowns++ }
            tabA.node.onPointerDown?.invoke(PointerEvent(x = 2f, y = 2f))
            expect(tabPointerDowns).toEqual(1)

            val tabB = TabAlienImpl(initialClosable = true, session = session).apply {
                setTabIdNative("b")
                setTitleNative("Beta")
            }
            val bodyA = ContainerAlienImpl("body-a", session = session)
            val bodyB = ContainerAlienImpl("body-b", session = session)

            tabs.addTabNative(tabA, bodyA, 0)
            tabs.addTabNative(tabB, bodyB, 0) // insert at index 0 when non-empty
            tabs.addButtonTabNative(TabAlienImpl(session = session).apply { setTitleNative("+") }, 0)
            tabs.removeChildNative(bodyB) // documented no-op
            tabA.onHeaderUpdated?.invoke()

            session.rootNode.addChild(tabs.node)
            session.layoutEngine.performLayout(session.rootNode, 360, 220)

            var closeRequestedCount = 0
            tabs.setOnTabCloseRequested { closeRequestedCount++; true }
            // Click fallback close rect on tabB (entry 1: x=80..158, closeRect=138..154, y=13..29) before first paint populates entry.closeRect
            tabs.node.onPointerDown?.invoke(PointerEvent(x = 142f, y = 20f))
            expect(closeRequestedCount).toEqual(1)

            session.repaintManager.stepAnimationsAndRepaint(session, 16f)

            var containerPointerDowns = 0
            tabs.setOnPointerDown { containerPointerDowns++ }
            // Click outside tab bar (below barH = 40) delegates to userPointerDownListener
            tabs.node.onPointerDown?.invoke(PointerEvent(x = 20f, y = 100f))
            expect(containerPointerDowns).toEqual(1)
            tabs.dispose()
        } finally {
            ImageCacheManager.clearCache()
        }
    }
}
