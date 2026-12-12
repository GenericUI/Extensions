package com.nexustools.genericui.ext.canvas2d.alien

import com.nexustools.genericui.component.media.Canvas2D
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.alien.AlienContainer
import com.nexustools.genericui.ext.alien.AlienExtension
import com.nexustools.genericui.ext.alien.AlienFactory
import com.nexustools.genericui.ext.alien.AlienRenderSession
import com.nexustools.genericui.ext.alien.impl.ContainerAlienImpl
import com.nexustools.genericui.ext.canvas2d.ScrollCanvas2D
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.layout.ContainerNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class MockHostOsNativeFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "mock-host-os"

    private val delegate = AlienFactory(this)

    inner class HostOsContainerImpl(
        override val componentClassPrefix: String,
        tagName: String
    ) : ContainerNativeImpl<Any?> by ContainerAlienImpl(componentClassPrefix, tagName) {
        val attachedNativeChildren = mutableListOf<NativeImpl<*>>()
        override val nativeWidget: Any = "host-container:$componentClassPrefix:$tagName"

        override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {
            if (index < 0 || index >= attachedNativeChildren.size) {
                attachedNativeChildren.add(childImpl)
            } else {
                attachedNativeChildren.add(index, childImpl)
            }
        }

        override fun removeChildNative(childImpl: NativeImpl<*>) {
            attachedNativeChildren.remove(childImpl)
        }

        override fun clearChildrenNative() {
            attachedNativeChildren.clear()
        }
    }

    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> =
        HostOsContainerImpl(classPrefix, "div")

    override fun createContainer(classPrefix: String, tagName: String): ContainerNativeImpl<*> =
        HostOsContainerImpl(classPrefix, tagName)

    override fun createStyledContainer(classPrefix: String, tagName: String) =
        delegate.createStyledContainer(classPrefix, tagName)

    override fun createStyledComponent(classPrefix: String, tagName: String) =
        delegate.createStyledComponent(classPrefix, tagName)

    override fun createButton(classPrefix: String) = delegate.createButton(classPrefix)
    override fun createStyledButton(classPrefix: String) = delegate.createStyledButton(classPrefix)
    override fun createApplication(): ApplicationNativeImpl<*> = throw UnsupportedOperationException()
    override fun createWindow(): WindowNativeImpl<*> = throw UnsupportedOperationException()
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
    override fun createDivider() = delegate.createDivider()
    override fun createText(tagName: String, classPrefix: String) = delegate.createText(tagName, classPrefix)
    override fun createMarkdownView() = delegate.createMarkdownView()
    override fun createImage() = delegate.createImage()
    override fun createTable() = delegate.createTable()
    override fun createDropdown() = delegate.createDropdown()
    override fun createTextInput(multiline: Boolean) = delegate.createTextInput(multiline)
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String) =
        delegate.createStyledTextInput(multiline, classPrefix)
    override fun createSelect() = delegate.createSelect()
    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean) =
        delegate.createCheckbox(switchStyle, radioStyle)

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
val canvas2DAlienExtensionSuite: JestSuiteNode = jestSuite("Canvas2DAlienExtensionTest") {
    lateinit var hostFactory: MockHostOsNativeFactory

    beforeEach {

        AlienExtension.useSystemCanvasRenderer()
        hostFactory = MockHostOsNativeFactory()
        GenericUI.initialize(hostFactory, "Canvas2DAlienTest")
        Canvas2DAlienExtension.register()

    }

    afterEach {

        Canvas2DAlienExtension.unregister()
        AlienExtension.useSystemCanvasRenderer()

    }


    it("testRegistrationAndIdempotencyAndSessionCanvasIsolation") {

        expect(Canvas2DAlienExtension.isRegistered).toBe(true)
        // Idempotent second call
        Canvas2DAlienExtension.register()
        expect(Canvas2DAlienExtension.isRegistered).toBe(true)

        val session = AlienRenderSession(hostFactory = hostFactory, initialWidth = 320, initialHeight = 240)
        // AlienRenderSession.canvas2D uses hostFactory directly and must NEVER be replaced with Canvas2DAlienImpl
        expect(session.canvas2D.nativeImpl is Canvas2DAlienImpl).toBe(false)
        expect(session.alienFactory.createExtensionNativeImpl(session.canvas2D) === null).toBe(true)

        val childCanvas = Canvas2D(width = 100, height = 60)
        val createdImpl = session.alienFactory.createExtensionNativeImpl(childCanvas)
        expect(createdImpl is Canvas2DAlienImpl).toBe(true)
        Canvas2DAlienExtension.unregister()
        expect(Canvas2DAlienExtension.isRegistered).toBe(false)
        expect(session.alienFactory.createExtensionNativeImpl(childCanvas) === null).toBe(true)

        // Re-register cleanly
        Canvas2DAlienExtension.register()
        expect(Canvas2DAlienExtension.isRegistered).toBe(true)
        expect(session.alienFactory.createExtensionNativeImpl(childCanvas) is Canvas2DAlienImpl).toBe(true)
    }


    it("testCanvas2DInsideAlienContainerDrawsShapesAndUpdatesAlienFramebuffer") {

        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(300)
            style.height = CssLength.px(200)
        }
        alienRoot.ensureNativeImpl()
        val session = (alienRoot.renderSession).also { expect(it).toBeNotNull() }!!

        val canvas = Canvas2D(width = 120, height = 80, doubleBuffer = true)
        alienRoot.addChild(canvas)

        val impl = (canvas.nativeImpl).also { expect(it is Canvas2DAlienImpl).toBe(true) } as Canvas2DAlienImpl
        expect(session.underlaySlots.isEmpty()).toBe(true)

        val ctx = canvas.getContext()
        ctx.setFillColor(RgbaColor(255, 0, 0, 255))
        ctx.fillRect(0f, 0f, 120f, 80f)
        ctx.setFillColor(RgbaColor(0, 0, 255, 255))
        ctx.fillRect(20f, 15f, 60f, 40f)
        canvas.swapBuffers()

        session.forceFullRepaint(0f)

        val redSample = session.canvas2D.imageBuffer.getPixel(10, 10)
        expect(redSample.r > 240 && redSample.g < 15 && redSample.b < 15 && redSample.a == 255).toBe(true)

        val blueSample = session.canvas2D.imageBuffer.getPixel(40, 30)
        expect(blueSample.b > 240 && blueSample.r < 15 && blueSample.g < 15 && blueSample.a == 255).toBe(true)

        val implPixel = impl.getPixel(40, 30)
        expect(implPixel.b > 240 && implPixel.a == 255).toBe(true)

        // Mutate canvas pixels and swap buffers -> dirty repaint updates Alien framebuffer
        ctx.setFillColor(RgbaColor(0, 220, 40, 255))
        ctx.fillRect(20f, 15f, 60f, 40f)
        canvas.swapBuffers()

        val dirtyRects = session.repaintIfDirty(0f)
        expect(dirtyRects.isNotEmpty()).toBe(true)
        val greenSample = session.canvas2D.imageBuffer.getPixel(40, 30)
        expect(greenSample.g > 200 && greenSample.r < 25 && greenSample.b < 60 && greenSample.a == 255).toBe(true)

    }


    it("testCanvas2DAlienResizeInputForwardingAndScrollCanvas2D") {

        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(400)
            style.height = CssLength.px(300)
        }
        alienRoot.ensureNativeImpl()
        val session = (alienRoot.renderSession).also { expect(it).toBeNotNull() }!!

        val canvas = Canvas2D(width = 100, height = 80)
        var resizedTo: Pair<Int, Int>? = null
        var pointerDownLocal: Pair<Float, Float>? = null
        var wheelDeltaY = 0f
        var lastKey = ""

        canvas.onPointerDown = { ev -> pointerDownLocal = ev.x to ev.y }
        canvas.onWheel = { ev -> wheelDeltaY = ev.deltaY }
        canvas.onKeyDown = { ev -> lastKey = ev.key }

        alienRoot.addChild(canvas)
        val impl = (canvas.nativeImpl).also { expect(it is Canvas2DAlienImpl).toBe(true) } as Canvas2DAlienImpl
        impl.setOnSurfaceResizedListener { w, h -> resizedTo = w to h }

        canvas.syncSurfaceSize(160, 100)
        expect(resizedTo).toEqual(160 to 100)
        expect(canvas.surfaceWidth).toEqual(160)
        expect(canvas.surfaceHeight).toEqual(100)

        session.forceFullRepaint(0f)
        val bounds = impl.getBounds()
        expect(bounds.width).toEqual(160)
        expect(bounds.height).toEqual(100)

        expect(session.eventDispatcher.dispatchPointerDown(
                PointerEvent(x = bounds.x + 25f, y = bounds.y + 35f)
            )).toBe(true)
        expect(pointerDownLocal).toEqual(25f to 35f)

        expect(session.eventDispatcher.dispatchWheel(
                WheelEvent(x = bounds.x + 10f, y = bounds.y + 10f, deltaX = 0f, deltaY = 48f)
            )).toBe(true)
        expect(wheelDeltaY).toEqual(48f)

        expect(session.eventDispatcher.dispatchKeyDown(KeyEvent(key = "Enter"))).toBe(true)
        expect(lastKey).toEqual("Enter")

        // Verify ScrollCanvas2D inside AlienContainer attaches Canvas2DAlienImpl for its viewportCanvas
        val scrollCanvas = ScrollCanvas2D(
            viewportWidth = 100,
            viewportHeight = 80,
            contentWidth = 400,
            contentHeight = 300
        )
        alienRoot.addChild(scrollCanvas)
        expect(scrollCanvas.nativeImpl is ContainerAlienImpl).toBe(true)
        expect(scrollCanvas.viewportCanvas.nativeImpl is Canvas2DAlienImpl).toBe(true)
        scrollCanvas.getContext().apply {
            setFillColor(RgbaColor(240, 140, 20, 255))
            fillRect(0f, 0f, 100f, 80f)
        }
        scrollCanvas.swapBuffers()
        session.forceFullRepaint(0f)
        val scrollBounds = (scrollCanvas.viewportCanvas.nativeImpl).also { expect(it).toBeNotNull() }!!.getBounds()
        val sampled = session.canvas2D.imageBuffer.getPixel(scrollBounds.x + 20, scrollBounds.y + 20)
        expect(sampled.r > 220 && sampled.g in 120..160 && sampled.b < 40).toBe(true)

    }

    it("testCanvas2DAlienImplLifecycleHoverContextMenuCaptureAndDispose") {
        val session = AlienRenderSession(hostFactory = hostFactory, initialWidth = 200, initialHeight = 200, offscreenOnly = true)
        val canvas = Canvas2D(width = 64, height = 64, doubleBuffer = true)
        val impl = Canvas2DAlienImpl(canvasComponent = canvas, session = session)

        impl.applyComponentStyle(ComponentStyle().apply {
            width = CssLength.px(80)
            height = CssLength.px(48)
        })
        expect(impl.getSurfaceWidth()).toEqual(80)
        expect(impl.getSurfaceHeight()).toEqual(48)
        expect(impl.getDevicePixelRatio()).toEqual(1.0f)

        impl.setPointerEventsPassThrough(true)
        expect(impl.isPointerEventsPassThrough()).toBe(true)
        impl.setPointerEventsPassThrough(false)
        expect(impl.isPointerEventsPassThrough()).toBe(false)

        var enters = 0
        var leaves = 0
        var ctxMenus = 0
        var ups = 0
        var moves = 0
        impl.setOnPointerEnter { enters++ }
        impl.setOnPointerLeave { leaves++ }
        impl.setOnContextMenu { ctxMenus++ }
        impl.setOnPointerUp { ups++ }
        impl.setOnPointerMove { moves++ }

        impl.setHoveredState(true)
        impl.setHoveredState(false)
        expect(enters).toEqual(1)
        expect(leaves).toEqual(1)

        impl.node.onPointerMove?.invoke(PointerEvent(x = 12f, y = 14f))
        impl.node.onPointerUp?.invoke(PointerEvent(x = 12f, y = 14f))
        impl.node.onContextMenu?.invoke(PointerEvent(x = 12f, y = 14f))
        expect(moves).toEqual(1)
        expect(ups).toEqual(1)
        expect(ctxMenus).toEqual(1)

        impl.getContext().setFillColor(RgbaColor(40, 180, 220, 255))
        impl.getContext().fillRect(0f, 0f, 80f, 48f)
        impl.swapBuffers()

        expect(impl.readPixels(0, 0, 80, 48).size).toEqual(80 * 48 * 4)
        expect(impl.captureFrameToRgba().size).toEqual(80 * 48 * 4)
        val jpeg = impl.captureFrameToJpeg(85)
        expect(jpeg.size > 4 && (jpeg[0].toInt() and 0xFF) == 0xFF).toBe(true)

        var vblankCount = 0
        impl.setVBlankLoopActive(true) { vblankCount++ }
        impl.requestSingleRender()
        expect(vblankCount).toEqual(1)
        impl.setVBlankLoopActive(false) {}

        impl.dispose()
        expect(impl.isDisposed).toBe(true)
        impl.dispose() // idempotent
    }
}
