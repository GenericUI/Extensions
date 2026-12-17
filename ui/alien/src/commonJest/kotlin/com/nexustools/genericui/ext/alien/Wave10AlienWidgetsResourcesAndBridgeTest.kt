package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.TextTransform
import com.nexustools.genericui.enums.dock.DockPosition
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.ext.alien.impl.AlienStyledComponentImpl
import com.nexustools.genericui.ext.alien.impl.ButtonAlienImpl
import com.nexustools.genericui.ext.alien.impl.ContainerAlienImpl
import com.nexustools.genericui.ext.alien.impl.DockAreaAlienImpl
import com.nexustools.genericui.ext.alien.impl.ImageAlienImpl
import com.nexustools.genericui.ext.alien.impl.NavbarAlienImpl
import com.nexustools.genericui.ext.alien.impl.RangeSliderAlienImpl
import com.nexustools.genericui.ext.alien.impl.SpinnerAlienImpl
import com.nexustools.genericui.ext.alien.impl.StyledButtonAlienImpl
import com.nexustools.genericui.ext.alien.impl.StyledTextInputAlienImpl
import com.nexustools.genericui.ext.alien.impl.TabAlienImpl
import com.nexustools.genericui.ext.alien.impl.TabContainerAlienImpl
import com.nexustools.genericui.ext.alien.impl.TextAlienImpl
import com.nexustools.genericui.ext.alien.impl.TextInputAlienImpl
import com.nexustools.genericui.ext.alien.res.RC
import com.nexustools.genericui.ext.alien.res.Resource
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.image.cache.ImageCacheManager
import com.nexustools.genericui.image.codec.LibPngCodec
import com.nexustools.genericui.net.GenericUiHttpClient
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.ScreenWakeLockNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.system.ClipboardService
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssTransitionProperty
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.style.transition.CssTimingFunction
import com.nexustools.genericui.style.transition.CssTransitionSpec
import com.nexustools.knode.api.KNodeFetchHeaders
import com.nexustools.knode.api.KNodeFetchModule
import com.nexustools.knode.api.KNodeFetchResponse
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.loop.KNodeEventLoop
import com.nexustools.knode.model.KNodeFetchRequestInit
import com.nexustools.knode.modules.fetch.FetchHeaders
import com.nexustools.knode.promise.KNodePromise

private class W10WidgetsHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "w10-alien-widgets-host"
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
    override fun createScreenWakeLock(): ScreenWakeLockNativeImpl = throw UnsupportedOperationException()
    override fun createClipboardService(): ClipboardService = throw UnsupportedOperationException()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = throw UnsupportedOperationException()
    override fun createResourceResolver(): com.nexustools.genericui.resources.ResourceResolverNativeImpl =
        object : com.nexustools.genericui.resources.DefaultResourceResolverNativeImpl() {
            override fun resolveBytes(resId: com.nexustools.genericui.resources.ResourceID): ByteArray? =
                if (resId == Resource.style.bootstrap) ":root {}".encodeToByteArray() else null
        }
}

@JestSuite
val wave10AlienWidgetsResourcesAndBridgeSuite: JestSuiteNode = jestSuite("Wave10AlienWidgetsResourcesAndBridge") {

    afterEach {
        AlienExtension.useSystemCanvasRenderer()
    }

    test("res.RC, res.Resource, AlienFactory delegation/unwrap, SystemAlienPlatformBridge, and AlienImplProvider") {
        val prevFactory = GenericUI.activeFactory
        val hostFactory = W10WidgetsHostFactory()
        AlienExtension.useSystemCanvasRenderer()
        try {
            GenericUI.initialize(AlienFactory(hostFactory), "W10AlienApp")

            // RC & Resource entrypoints
            expect(RC.drawable === Resource.drawable).toBe(true)
            expect(RC.string === Resource.string).toBe(true)
            expect(RC.color === Resource.color).toBe(true)
            expect(RC.dimen === Resource.dimen).toBe(true)
            expect(RC.integer === Resource.integer).toBe(true)
            expect(RC.bool === Resource.bool).toBe(true)
            expect(RC.raw === Resource.raw).toBe(true)
            expect(RC.font === Resource.font).toBe(true)
            expect(RC.xml === Resource.xml).toBe(true)
            expect(RC.style === Resource.style).toBe(true)
            expect(Resource.style.bootstrap.getUrl()).toEqual(Resource.getUrl(Resource.style.bootstrap))
            expect(Resource.getUrl(Resource.style.bootstrap).isNotEmpty()).toBe(true)
            expect(Resource.getBytes(Resource.style.bootstrap)).toBeNotNull()

            expect(AlienFactory.unwrapHostFactory(null) === hostFactory).toBe(true)

            val alienFactory = AlienFactory(hostFactory)
            for (block in listOf<() -> Unit>(
                { alienFactory.createApplication() },
                { alienFactory.createWindow() },
                { alienFactory.createFileBrowserDialog() },
                { alienFactory.createStandardDialogs() },
                { alienFactory.createPermissionManager() },
                { alienFactory.createSystemTray() },
                { alienFactory.createScreenWakeLock() },
                { alienFactory.createClipboardService() },
                { alienFactory.createNetworkMonitor() }
            )) {
                try {
                    block()
                } catch (_: UnsupportedOperationException) {
                }
            }

            // AlienContainer + AlienImplProvider + SystemAlienPlatformBridge
            GenericUI.initialize(hostFactory, "W10AlienApp2")
            val alienContainer = AlienContainer().apply {
                style.width = CssLength.px(320)
                style.height = CssLength.px(240)
            }
            val provider = AlienImplProvider(alienContainer)
            provider.applyStyleSheet(".w10-p { color: #112233; }", "w10.css")
            provider.resizeAlienViewport(320, 240)
            provider.repaintAlien(16f)

            val wrappedRoot = AlienExtension.platformBridge.createAlienRootContainerImpl(
                alienRoot = alienContainer,
                hostFactory = alienFactory,
                sessionProvider = { alienContainer.renderSession ?: AlienRenderSession(hostFactory, 320, 240, offscreenOnly = true) }
            )
            expect(wrappedRoot).toBeNotNull()
            val resolvedChildFactory = AlienExtension.platformBridge.resolveChildFactory(
                alienRoot = alienContainer,
                parentFactory = hostFactory,
                sessionProvider = { null }
            )
            expect(resolvedChildFactory is AlienFactory).toBe(true)
        } finally {
            GenericUI.activeFactory = prevFactory
        }
    }

    test("AlienImpl, AlienWidgetNode selectors, and AlienEventDispatcher edge branches") {
        val session = AlienRenderSession(W10WidgetsHostFactory(), 240, 180, offscreenOnly = true)

        val impl = ContainerAlienImpl(session = session)
        impl.setVisible(true)
        expect(impl.isVisible()).toBe(true)
        impl.setTooltipText("tip")
        expect(impl.getTooltipText()).toEqual("tip")
        impl.setAttribute("data-x", "1")
        impl.setAttribute("data-x", null)
        expect(impl.supportsNativeTransitions()).toBe(true)
        val transSpec = CssTransitionSpec(
            property = CssTransitionProperty.All,
            duration = CssLength.ms(100f),
            timingFunction = CssTimingFunction.LINEAR,
            delay = CssLength.ms(0f)
        )
        impl.configureNativeTransitions(listOf(transSpec))
        var completed = false
        expect(impl.runNativeTransition("opacity", "0", "1", transSpec) { completed = true }).toBe(true)
        impl.applyComponentStyle(ComponentStyle().apply { transitions = listOf(transSpec) })
        impl.setFocusedState(true)
        impl.setFocusedState(true) // already focused branch

        // Detached subtree getBounds() when root has non-zero bounds
        val detachedRoot = AlienWidgetNode(tagName = "div", session = null).apply {
            bounds = Rect(0, 0, 100, 80)
        }
        val detachedChildImpl = ContainerAlienImpl(session = null)
        detachedRoot.addChild(detachedChildImpl.node)
        expect(detachedChildImpl.getBounds().width >= 0).toBe(true)

        // AlienWidgetNode selector getters & reparenting
        val node = detachedChildImpl.node
        node.attributes["text"] = "hello"
        node.attributes["placeholder"] = "Enter"
        expect(node.selectorAttributes["text"]).toEqual("hello")
        expect(node.selectorChildren.size).toEqual(0)
        expect(node.selectorHasTextContent).toBe(true)
        expect(node.selectorIsValid).toBe(true)
        expect(node.selectorIsPlaceholderShown).toBe(true)
        node.attributes["aria-invalid"] = "true"
        node.attributes["value"] = "v"
        expect(node.selectorIsValid).toBe(false)
        expect(node.selectorIsPlaceholderShown).toBe(false)

        val reparented = AlienWidgetNode(tagName = "div", session = session)
        session.rootNode.addChild(reparented)
        detachedRoot.addChild(reparented) // triggers removeChild from session.rootNode
        expect(reparented.parent === detachedRoot).toBe(true)

        // Style pass cache hit
        session.beginStylePass()
        try {
            val s1 = impl.node.resolveVisualStyle()
            val s2 = impl.node.resolveVisualStyle()
            expect(s1 === s2).toBe(true)
        } finally {
            session.endStylePass()
        }

        // AlienEventDispatcher empty contextMenu / keyDown / keyUp + move across hierarchy
        session.rootNode.addChild(impl.node)
        impl.node.bounds = Rect(0, 0, 100, 80)
        val childBox = AlienWidgetNode(tagName = "div", session = session).apply {
            bounds = Rect(10, 10, 40, 30)
        }
        impl.node.addChild(childBox)
        expect(session.eventDispatcher.dispatchContextMenu(PointerEvent(x = 20f, y = 20f))).toBe(false)
        expect(session.eventDispatcher.dispatchKeyDown(KeyEvent(key = "a"))).toBe(false)
        expect(session.eventDispatcher.dispatchKeyUp(KeyEvent(key = "a"))).toBe(false)
        session.eventDispatcher.dispatchPointerMove(PointerEvent(x = 20f, y = 20f))
        session.eventDispatcher.dispatchPointerMove(PointerEvent(x = 5f, y = 5f))
        expect(completed).toBe(false)
    }

    test("impl/*AlienImpl default constructors, getters/setters, dark theme paint, and edge branches") {
        ImageCacheManager.clearCache()
        try {
            val session = AlienRenderSession(W10WidgetsHostFactory(), 320, 260, offscreenOnly = true)
            session.themeMode = ThemeMode.DARK

            // TextInputAlienImpl
            val ti = TextInputAlienImpl()
            var submitted = ""
            ti.setOnSubmit { submitted = it }
            ti.setPlaceholder("ph")
            expect(ti.getPlaceholder()).toEqual("ph")
            ti.node.onKeyDown?.invoke(KeyEvent(key = "a"))
            ti.node.onKeyDown?.invoke(KeyEvent(key = "Enter"))
            expect(submitted).toEqual("a")
            ti.setMultiline(true)
            ti.node.onKeyDown?.invoke(KeyEvent(key = "Enter"))
            ti.node.onKeyDown?.invoke(KeyEvent(key = "Backspace"))
            expect(ti.getValue()).toEqual("a")

            // AlienStyledComponentImpl
            val sc = AlienStyledComponentImpl()
            val vs = StyledVisualSpec(backgroundColor = RgbaColor.RED)
            sc.setHoverVisuals(vs)
            sc.setFocusVisuals(vs)
            sc.setActiveVisuals(vs)
            sc.setDisabledVisuals(vs)
            expect(sc.getStyledVisuals()).toBeNotNull()
            expect(sc.getHoverVisuals()).toEqual(vs)
            expect(sc.getFocusVisuals()).toEqual(vs)
            expect(sc.getActiveVisuals()).toEqual(vs)
            expect(sc.getDisabledVisuals()).toEqual(vs)

            // StyledTextInputAlienImpl & StyledButtonAlienImpl
            val sti = StyledTextInputAlienImpl()
            sti.setHoverVisuals(vs)
            sti.setFocusVisuals(vs)
            sti.setActiveVisuals(vs)
            sti.setDisabledVisuals(vs)
            expect(sti.getBaseVisuals()).toBeNotNull()
            expect(sti.getHoverVisuals()).toEqual(vs)
            expect(sti.getFocusVisuals()).toEqual(vs)
            expect(sti.getActiveVisuals()).toEqual(vs)
            expect(sti.getDisabledVisuals()).toEqual(vs)

            val sb = StyledButtonAlienImpl()
            sb.setHoverVisuals(vs)
            sb.setFocusVisuals(vs)
            sb.setActiveVisuals(vs)
            sb.setDisabledVisuals(vs)
            expect(sb.getBaseVisuals()).toBeNotNull()
            expect(sb.getHoverVisuals()).toEqual(vs)
            expect(sb.getFocusVisuals()).toEqual(vs)
            expect(sb.getActiveVisuals()).toEqual(vs)
            expect(sb.getDisabledVisuals()).toEqual(vs)

            // NavbarAlienImpl & DockAreaAlienImpl & ButtonAlienImpl
            val nav = NavbarAlienImpl()
            nav.setBrandTitle("Brand")
            nav.setBrandIcon("star")
            nav.setShowBrand(false)
            expect(nav.getBrandTitle()).toEqual("Brand")
            expect(nav.getBrandIcon()).toEqual("star")
            expect(nav.getShowBrand()).toBe(false)

            val dock = DockAreaAlienImpl()
            dock.setPosition(DockPosition.LEFT)
            dock.setCollapsed(true)
            expect(dock.getDockPosition()).toEqual(DockPosition.LEFT)
            expect(dock.isCollapsed()).toBe(true)

            val btn = ButtonAlienImpl()
            btn.setText("")
            btn.setIcon("plus")
            expect(btn.getText()).toEqual("")
            expect(btn.getIcon()).toEqual("plus")

            // RangeSliderAlienImpl: step=0, pointer drag, dark theme paint
            val slider = RangeSliderAlienImpl(session)
            slider.setRange(0.0, 100.0, 0.0)
            slider.setValue(25.0)
            expect(slider.getValue()).toEqual(25.0)
            slider.node.bounds = Rect(10, 10, 100, 24)
            slider.node.activePressedState = true
            slider.node.onPointerMove?.invoke(PointerEvent(x = 60f, y = 20f))
            expect(slider.getValue() > 25.0).toBe(true)

            // TextAlienImpl: h4, h6, uppercase, lowercase, empty line
            val h4 = TextAlienImpl(tagName = "h4", session = session).apply {
                setText("Line1\n\nLine2")
                node.computedStyle = ComputedStyle(textTransform = TextTransform.UPPERCASE)
            }
            val h6 = TextAlienImpl(tagName = "h6", session = session).apply {
                setText("Sub")
                node.computedStyle = ComputedStyle(textTransform = TextTransform.LOWERCASE)
            }

            // SpinnerAlienImpl (border spinner)
            val spinner = SpinnerAlienImpl(session).apply {
                setGrowStyle(false)
                node.computedStyle = ComputedStyle(width = CssLength.px(24), height = CssLength.px(24))
            }

            // TabContainerAlienImpl dark theme & padding < 42
            val tabs = TabContainerAlienImpl(session).apply {
                applyComputedStyle(ComputedStyle())
                applyComponentStyle(ComponentStyle())
                addTabNative(TabAlienImpl(session = session).apply { setTitleNative("T1") }, ContainerAlienImpl(session = session), 0)
            }

            // ImageAlienImpl intrinsic, maxWidth auto height, and failing ImageCacheManager
            val imgBuf = ImageBuffer(40, 20, PixelFormat.RGBA_8888).apply {
                setPixel(0, 0, RgbaColor.WHITE)
            }
            val okImgUrl = "local/w10-ok.png"
            ImageCacheManager.putInCache(okImgUrl, LibPngCodec.encode(imgBuf), imgBuf)
            val imgIntrinsic = ImageAlienImpl(session).apply { setSourceUrl(okImgUrl) }
            val imgMaxW = ImageAlienImpl(session).apply {
                setSourceUrl(okImgUrl)
                node.computedStyle = ComputedStyle(maxWidth = CssLength.px(20))
            }
            GenericUiHttpClient.upstream = object : KNodeFetchModule {
                override fun fetch(url: String, init: KNodeFetchRequestInit): KNodePromise<KNodeFetchResponse> =
                    KNodePromise.reject(IllegalStateException("img fetch fail"), KNodeEventLoop.currentOrNull() ?: KNodeEventLoop.default)

                override fun createHeaders(init: Map<String, String>): KNodeFetchHeaders = FetchHeaders(init)
            }
            val imgFail = ImageAlienImpl(session).apply { setSourceUrl("https://w10.alien.test/fail.png") }

            session.rootNode.addChild(btn.node)
            session.rootNode.addChild(slider.node)
            session.rootNode.addChild(h4.node)
            session.rootNode.addChild(h6.node)
            session.rootNode.addChild(spinner.node)
            session.rootNode.addChild(tabs.node)
            session.rootNode.addChild(imgIntrinsic.node)
            session.rootNode.addChild(imgMaxW.node)
            session.rootNode.addChild(imgFail.node)

            session.layoutEngine.performLayout(session.rootNode, 320, 260)
            session.repaintManager.stepAnimationsAndRepaint(session, 16f)
            expect(imgMaxW.node.bounds.width).toEqual(20)
            expect(imgMaxW.node.bounds.height).toEqual(10)

            // Default constructors with null session
            RangeSliderAlienImpl().dispose()
            TextAlienImpl().dispose()
            SpinnerAlienImpl().dispose()
            btn.dispose()
            dock.dispose()
            nav.dispose()
            sb.dispose()
            sti.dispose()
            sc.dispose()
            ti.dispose()
        } finally {
            GenericUiHttpClient.resetUpstream()
            ImageCacheManager.clearCache()
        }
    }
}
