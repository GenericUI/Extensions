package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.alien.impl.AlienHostCanvasContainerAlienImpl
import com.nexustools.genericui.ext.alien.impl.ContainerAlienImpl
import com.nexustools.genericui.ext.alien.impl.ProgressBarAlienImpl
import com.nexustools.genericui.ext.alien.impl.TabAlienImpl
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageLoader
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
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.res.DrawableResource
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.css.PrecompiledStyleSheet
import com.nexustools.genericui.style.css.StyleSheetRegistry
import com.nexustools.genericui.style.transition.ContainerAnimationFrameState
import com.nexustools.knode.api.KNodeFetchHeaders
import com.nexustools.knode.api.KNodeFetchModule
import com.nexustools.knode.api.KNodeFetchResponse
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.io.KNodeReadable
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.loop.KNodeEventLoop
import com.nexustools.knode.model.KNodeFetchRequestInit
import com.nexustools.knode.modules.fetch.FetchHeaders
import com.nexustools.knode.modules.stream.PassThrough
import com.nexustools.knode.promise.KNodePromise
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout

private class W4AlienWidgetsHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "w4-alien-widgets-host"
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

private class W4DummyUnderlayNative(
    override val componentClassPrefix: String = "w4-underlay"
) : NativeImpl<Any> {
    override val nativeWidget: Any = Any()
    override var isDisposed: Boolean = false
    private var cls = ""
    private var vis = true
    private var en = true
    private var tip: String? = null
    override fun setClass(className: String) { cls = className }
    override fun getClass(): String = cls
    override fun addClass(className: String) {}
    override fun removeClass(className: String) {}
    override fun hasClass(className: String): Boolean = false
    override fun setVisible(visible: Boolean) { vis = visible }
    override fun isVisible(): Boolean = vis
    override fun setEnabled(enabled: Boolean) { en = enabled }
    override fun isEnabled(): Boolean = en
    override fun setTooltipText(tooltip: String?) { tip = tooltip }
    override fun getTooltipText(): String? = tip
    override fun getBounds(): Rect = Rect(10, 10, 60, 40)
    override fun applyComputedStyle(style: ComputedStyle) {}
    override fun setOnClick(listener: (() -> Unit)?) {}
    override fun setOnDoubleClick(listener: (() -> Unit)?) {}
    override fun setOnContextMenu(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerDown(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerMove(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerUp(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnWheel(listener: ((WheelEvent) -> Unit)?) {}
    override fun setOnKeyDown(listener: ((KeyEvent) -> Unit)?) {}
    override fun setOnKeyUp(listener: ((KeyEvent) -> Unit)?) {}
    override fun dispose() { isDisposed = true }
}

@JestSuite
val alienWave4ImplProviderEventsAndWidgetsSuite: JestSuiteNode = jestSuite("AlienWave4ImplProviderEventsAndWidgetsTest") {

    test("AlienImplProvider stylesheets, resizeAlienViewport, repaintAlien, onAttachNative, and AlienHostCanvasContainerAlienImpl") {
        val prevFactory = GenericUI.activeFactory
        try {
            AlienExtension.useSystemCanvasRenderer()
            val host = W4AlienWidgetsHostFactory()
            GenericUI.initialize(host, "W4AlienProvider")

            val root = AlienContainer("alien-panel")
            val provider = AlienImplProvider(root)

            val sheetRes = ResourceID(0x7f0a0011, ResourceType.STYLE, "w4_alien_css", "styles/w4_alien.css")
            val preSheet = object : PrecompiledStyleSheet {
                override val name = "w4_alien_css"
                override val sourcePath = "styles/w4_alien.css"
                override val cssResourcePath = "styles/w4_alien.css"
                override val styleSheet = CssStyleSheet.parse(".card { opacity: 0.9; }")
                override val rawCss = ".card { opacity: 0.9; }"
            }
            StyleSheetRegistry.register(preSheet)
            Resources.activeTable.registerStyleSheet(sheetRes, preSheet)

            provider.resizeAlienViewport(420, 320)
            provider.applyStyleSheet(CssStyleSheet.parse(".box { color: #112233; }"))
            provider.applyStyleSheet(".inline-cls { color: #445566; }", "styles/inline_w4.css")
            provider.applyStyleSheet(sheetRes)
            provider.applyPrecompiledStyleSheet(preSheet) { _, _ -> }
            provider.applyPrecompiledStyleSheet(preSheet) { _ -> }
            expect(provider.removeStyleSheet("styles/w4_alien.css")).toBe(true)
            provider.onAttachNative { }
            provider.repaintAlien(16f)
            expect(provider.resolveChildFactory() != null).toBe(true)
            expect(provider.customImplCreators.isEmpty()).toBe(true)

            // AlienHostCanvasContainerAlienImpl with offscreenOnly=true AND underlay slot registration/unregistration
            val offscreenSession = AlienRenderSession(host, 300, 200, offscreenOnly = true)
            val hostCanvasImpl = AlienHostCanvasContainerAlienImpl(
                alienRoot = Container(),
                hostFactory = host,
                session = offscreenSession
            )
            val underlay = W4DummyUnderlayNative()
            hostCanvasImpl.addChildNative(underlay, 0)
            expect(hostCanvasImpl.getUnderlaySlotFor(underlay) != null).toBe(true)
            hostCanvasImpl.removeChildNative(underlay)
            expect(hostCanvasImpl.getUnderlaySlotFor(underlay)).toBeNull()
            hostCanvasImpl.dispose()
        } finally {
            GenericUI.resetForTests()
            if (prevFactory != null) GenericUI.initialize(prevFactory)
        }
    }

    test("AlienEventDispatcher drag click suppression, key events, context menu, scrollbar drag, and isDescendantOf") {
        val session = AlienRenderSession(W4AlienWidgetsHostFactory(), 240, 200, offscreenOnly = true)
        session.styleSheets.clear()
        val disp = session.eventDispatcher
        disp.dragClickSuppressionThresholdPx = 5f
        expect(disp.dragClickSuppressionThresholdPx).toBe(5f)

        val scrollParent = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.px(200),
                height = CssLength.px(150),
                overflow = OverflowBehavior.SCROLL
            )
        }
        val childBtn = AlienWidgetNode(tagName = "button", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.px(100),
                height = CssLength.px(40),
                marginLeft = CssLength.px(20),
                marginTop = CssLength.px(20)
            )
        }
        val tallSpacer = AlienWidgetNode(tagName = "div", session = session).apply {
            computedStyle = ComputedStyle(
                display = CssDisplay.BLOCK,
                width = CssLength.px(500),
                height = CssLength.px(500)
            )
        }
        var clicks = 0
        var ctxClicks = 0
        var keysDown = 0
        var keysUp = 0
        childBtn.onClick = { clicks++ }
        childBtn.onContextMenu = { ctxClicks++ }
        scrollParent.onKeyDown = { keysDown++ }
        scrollParent.onKeyUp = { keysUp++ }
        scrollParent.addChild(childBtn)
        scrollParent.addChild(tallSpacer)
        session.rootNode.addChild(scrollParent)
        session.repaintIfDirty()

        // Short click triggers onClick and focuses childBtn
        disp.dispatchPointerDown(PointerEvent(x = 40f, y = 30f))
        disp.dispatchPointerUp(PointerEvent(x = 42f, y = 31f))
        expect(clicks).toBe(1)
        expect(disp.focusedNode === childBtn).toBe(true)

        // Drag beyond dragClickSuppressionThresholdPx (5f) suppresses onClick
        disp.dispatchPointerDown(PointerEvent(x = 40f, y = 30f))
        disp.dispatchPointerMove(PointerEvent(x = 65f, y = 30f))
        disp.dispatchPointerUp(PointerEvent(x = 65f, y = 30f))
        expect(clicks).toBe(1)

        // Bubbled key down/up from focused childBtn -> scrollParent
        expect(disp.dispatchKeyDown(KeyEvent(key = "Enter"))).toBe(true)
        expect(disp.dispatchKeyUp(KeyEvent(key = "Enter"))).toBe(true)
        expect(keysDown).toBe(1)
        expect(keysUp).toBe(1)

        // Context menu dispatch
        expect(disp.dispatchContextMenu(PointerEvent(x = 40f, y = 30f))).toBe(true)
        expect(ctxClicks).toBe(1)

        // Scrollbar thumb drag on right edge (vertical scrollbar at x=193, y=20)
        disp.dispatchPointerMove(PointerEvent(x = 193f, y = 20f))
        disp.dispatchPointerDown(PointerEvent(x = 193f, y = 20f))
        disp.dispatchPointerMove(PointerEvent(x = 193f, y = 60f))
        disp.dispatchPointerUp(PointerEvent(x = 193f, y = 60f))
        expect(scrollParent.scrollOffsetY > 0).toBe(true)
    }

    test("ContainerAlienImpl, ProgressBarAlienImpl, and TabAlienImpl uncovered getters, buffers, animations, and icons") {
        try {
            val session = AlienRenderSession(W4AlienWidgetsHostFactory(), 320, 200, offscreenOnly = true)
            session.styleSheets.clear()

            // 1. ContainerAlienImpl child removal, scroll getters, hardware layer & offscreen animated buffer
            val cont = ContainerAlienImpl(session = session)
            val alienChild = ContainerAlienImpl(session = session)
            val underlay = W4DummyUnderlayNative()
            cont.addChildNative(alienChild, 0)
            cont.addChildNative(underlay, 1)
            expect(cont.getUnderlaySlotFor(underlay) != null).toBe(true)
            cont.removeChildNative(alienChild)
            cont.removeChildNative(underlay)
            expect(cont.getUnderlaySlotFor(underlay)).toBeNull()

            cont.enableHardwareLayerCache(true)
            val captured = cont.captureOffscreenBuffer(64, 48)
            expect(captured?.width).toBe(64)
            cont.presentAnimatedBuffer(ImageBuffer(64, 48, PixelFormat.RGBA_8888), ContainerAnimationFrameState())
            cont.releaseAnimatedBuffer()
            cont.clearChildrenNative()
            expect(cont.getScrollX()).toBe(0)
            expect(cont.getScrollY()).toBe(0)
            expect(cont.getScrollWidth() >= 0).toBe(true)
            expect(cont.getScrollHeight() >= 0).toBe(true)

            // 2. ProgressBarAlienImpl busy bounce, indeterminate, label, getters
            val pb = ProgressBarAlienImpl(session = session)
            pb.node.styleSnapshot = pb.node.styleSnapshot.copy(type = BootstrapType.SUCCESS)
            pb.setProgress(0.65f)
            expect(pb.getProgress()).toBe(0.65f)
            pb.setIndeterminate(true)
            expect(pb.isIndeterminate()).toBe(true)
            pb.setBusy(true)
            expect(pb.isBusy()).toBe(true)
            pb.setLabel("65%")
            session.rootNode.addChild(pb.node)
            // Step repeatedly to advance busyBouncePhase across 0..1 and bounce back
            repeat(50) {
                session.repaintManager.stepAnimationsAndRepaint(session, deltaMs = 16f)
            }

            // 3. TabAlienImpl icon loading (memory://, async network PNG, tinting, close bounds)
            val tab = TabAlienImpl(initialClosable = true, session = session)
            tab.setTabIdNative("tab-w4")
            tab.setTitleNative("Wave4 Tab")
            tab.setSelectedNative(true)
            expect(tab.tabId).toBe("tab-w4")
            expect(tab.selectedState).toBe(true)
            expect(tab.onTitleEditedListener).toBeNull()

            val memTabUri = "memory://w4_tab_icon"
            val iconBuf = ImageBuffer(12, 12, PixelFormat.RGBA_8888).apply {
                setPixel(5, 5, RgbaColor(200, 100, 50, 255))
            }
            ImageLoader.registerMemoryBuffer(memTabUri, iconBuf)
            tab.setIconNative(memTabUri)
            tab.setTintImageToThemeNative(true)
            val prepared = tab.preparedIconBuffer(RgbaColor.WHITE, isDark = true)
            expect(prepared != null).toBe(true)

            // Async remote PNG load into TabAlienImpl
            val pngBytes = LibPngCodec.encode(iconBuf)
            GenericUiHttpClient.upstream = object : KNodeFetchModule {
                override fun fetch(url: String, init: KNodeFetchRequestInit): KNodePromise<KNodeFetchResponse> {
                    val loop = KNodeEventLoop.currentOrNull() ?: KNodeEventLoop.default
                    return if (url == "https://w4.alien.test/tab.png") {
                        val headers = FetchHeaders(mapOf("Content-Type" to "image/png", "Cache-Control" to "max-age=60"))
                        val bodyStream = PassThrough().apply { end(KNodeBuffer.wrap(pngBytes)) }
                        KNodePromise.resolve(
                            object : KNodeFetchResponse {
                                override val status: Int = 200
                                override val statusText: String = "OK"
                                override val ok: Boolean = true
                                override val url: String = url
                                override val redirected: Boolean = false
                                override val headers: KNodeFetchHeaders = headers
                                override val body: KNodeReadable = bodyStream
                                override val bodyUsed: Boolean get() = false
                                override fun arrayBuffer(): KNodePromise<KNodeBuffer> = KNodePromise.resolve(KNodeBuffer.wrap(pngBytes), loop)
                                override fun bytes(): KNodePromise<KNodeBuffer> = KNodePromise.resolve(KNodeBuffer.wrap(pngBytes), loop)
                                override fun text(): KNodePromise<String> = KNodePromise.resolve("", loop)
                                override fun clone(): KNodeFetchResponse = this
                            },
                            loop
                        )
                    } else {
                        KNodePromise.reject(IllegalStateException("404: $url"), loop)
                    }
                }

                override fun createHeaders(init: Map<String, String>): KNodeFetchHeaders = FetchHeaders(init)
            }
            val iconUpdatedDef = CompletableDeferred<Boolean>()
            tab.onHeaderUpdated = { iconUpdatedDef.complete(true) }
            tab.setIconNative("https://w4.alien.test/tab.png")
            expect(withTimeout(3000) { iconUpdatedDef.await() }).toBe(true)
            tab.lastCloseBounds = Rect(90, 8, 16, 16)
            expect(tab.lastCloseBounds?.width).toBe(16)

            tab.dispose()
            pb.dispose()
            cont.dispose()
        } finally {
            GenericUiHttpClient.resetUpstream()
            ImageLoader.evictFromCache("memory://w4_tab_icon")
            ImageLoader.evictFromCache("https://w4.alien.test/tab.png")
            ImageCacheManager.clearCacheAsync()
        }
    }
}
