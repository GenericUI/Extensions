package com.nexustools.genericui.ext.canvas3d

import com.nexustools.genericui.component.media.Canvas3D
import com.nexustools.genericui.component.media.Canvas3DConfig
import com.nexustools.genericui.component.media.GLContext
import com.nexustools.genericui.component.media.VBlankRenderCallback
import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.core.GenericUiAppDescriptor
import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssPointerEvents
import com.nexustools.genericui.enums.css.CssVisibility
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.canvas3d.res.RC
import com.nexustools.genericui.ext.canvas3d.res.Resource
import com.nexustools.genericui.ext.gpu.GpuAcceleration
import com.nexustools.genericui.ext.gpu.GpuAccelerationPolicy
import com.nexustools.genericui.ext.gpu.GpuBackendSupport
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.nativeimpl.media.Canvas3DNativeImpl
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.theme.ThemeStyleSheetRegistry
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class FakeCanvas3DNativeImpl(
    override val config: Canvas3DConfig = Canvas3DConfig(),
    override val activeBackend: GpuBackendType = GpuBackendType.OPENGL_ES,
    override val activeAcceleration: GpuAcceleration = GpuAcceleration.SOFTWARE
) : Canvas3DNativeImpl<Any> {
    private val ctx = Canvas3DRegistry.createDefaultPipelineContext(activeBackend, activeAcceleration, config, 16, 16)
    override val nativeWidget: Any = "fake-canvas3d"
    override val componentClassPrefix: String = "canvas-3d"
    override var isDisposed: Boolean = false
    override val vkContext: VKContext? get() = ctx as? VKContext
    override val glContext: GLContext? get() = ctx as? GLContext
    override fun setVisible(visible: Boolean) {}
    override fun isVisible(): Boolean = true
    override fun setEnabled(enabled: Boolean) {}
    override fun isEnabled(): Boolean = true
    override fun setTooltipText(tooltip: String?) {}
    override fun getTooltipText(): String? = null
    override fun setClass(className: String) {}
    override fun getClass(): String = "canvas-3d"
    override fun addClass(className: String) {}
    override fun removeClass(className: String) {}
    override fun hasClass(className: String): Boolean = false
    override fun getBounds(): Rect = Rect(0, 0, 16, 16)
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
    override fun getRenderingContext() = ctx
    override fun setVBlankLoopActive(active: Boolean, onVBlankFrame: (Double?) -> Unit) {}
    override fun requestSingleRender() {}
    override fun setPointerEventsPassThrough(passThrough: Boolean) {}
    override fun getSurfaceWidth(): Int = 16
    override fun getSurfaceHeight(): Int = 16
    override fun getDevicePixelRatio(): Float = 1f
    override fun captureFrameToRgba(): ByteArray = ByteArray(16 * 16 * 4)
    override fun captureFrameToJpeg(quality: Int): ByteArray = ByteArray(4)
    override fun setOnSurfaceCreated(listener: ((com.nexustools.genericui.component.media.GpuRenderContext, Int, Int) -> Unit)?) {}
    override fun setOnSurfaceResized(listener: ((com.nexustools.genericui.component.media.GpuRenderContext, Int, Int) -> Unit)?) {}
    override fun dispose() {
        isDisposed = true
    }
}

@JestSuite
val canvas3DCoverageExpansionSuite: JestSuiteNode = jestSuite("Canvas3DCoverageExpansionTest") {

    afterEach {
        Canvas3DRegistry.resetForTesting()
    }

    it("covers Canvas3DRegistry policies, factory registration, and Canvas3D fallback paths") {
        Canvas3DRegistry.overrideAllSupportForTesting(hardwareAvailable = false, softwareAvailable = false)
        var prefFailed = false
        try {
            Canvas3DRegistry.resolveAcceleration(GpuBackendType.VULKAN, GpuAccelerationPolicy.HARDWARE_PREFERRED)
        } catch (_: UnsupportedOperationException) {
            prefFailed = true
        }
        expect(prefFailed).toBe(true)

        Canvas3DRegistry.overrideAllSupportForTesting(hardwareAvailable = true, softwareAvailable = true)
        var fakeFactoryCalled = false
        val fakeNative = FakeCanvas3DNativeImpl()
        Canvas3DRegistry.registerCanvas3DFactory {
            fakeFactoryCalled = true
            fakeNative
        }
        val vkCanvas = Canvas3D(backend = GpuBackendType.VULKAN, acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED, width = 32, height = 24)
        val createdNative = Canvas3DExtension.createCanvas3DNative(vkCanvas)
        expect(fakeFactoryCalled).toBe(true)
        expect(createdNative === fakeNative).toBe(true)

        // uploadImageBufferTexture fails on VULKAN backend (requires GLContext)
        var glRequiredThrew = false
        try {
            vkCanvas.uploadImageBufferTexture(ImageBuffer(2, 2, PixelFormat.RGBA_8888, bytes = ByteArray(16)))
        } catch (_: IllegalStateException) {
            glRequiredThrew = true
        }
        expect(glRequiredThrew).toBe(true)

        // Listener registration and frame notifications
        val frames = mutableListOf<Long>()
        val cb: (Long, Double) -> Unit = { idx, _ -> frames.add(idx) }
        vkCanvas.addBeforeFramePresentListener(cb)
        vkCanvas.addBeforeFramePresentListener(cb)
        vkCanvas.notifyBeforeFramePresent(1L, 16.0)
        vkCanvas.notifyBeforeFramePresent(1L, 16.0) // deduplicated
        vkCanvas.notifyBeforeFramePresent(2L, 32.0)
        expect(vkCanvas.presentedFrameCount).toEqual(2L)
        expect(frames).toEqual(listOf(1L, 2L))
        vkCanvas.removeBeforeFramePresentListener(cb)
        vkCanvas.notifyBeforeFramePresent(3L, 48.0)
        expect(frames.size).toEqual(2)
        expect(vkCanvas.vkContext).toBeNotNull()
        vkCanvas.dispose()
    }

    it("covers ScrollCanvas3D setters, shift-wheel, VBlank, and SystemScrollCanvas3DNativeImpl edge paths") {
        Canvas3DRegistry.overrideAllSupportForTesting(hardwareAvailable = true, softwareAvailable = true)

        val scroll = ScrollCanvas3D(
            viewportWidth = 100,
            viewportHeight = 80,
            contentWidth = 400,
            contentHeight = 300,
            backend = GpuBackendType.VULKAN,
            acceleration = GpuAccelerationPolicy.SOFTWARE_ONLY
        )
        expect(scroll.surfaceWidth).toEqual(100)
        expect(scroll.surfaceHeight).toEqual(80)

        val listenerEvents = mutableListOf<Pair<Int, Int>>()
        val listener = ScrollCanvas3DListener { sx, sy, _, _, _, _ ->
            listenerEvents.add(sx to sy)
        }
        scroll.onScroll(listener)
        scroll.addScrollListener(listener) // duplicate ignored
        scroll.viewportWidth = 120
        scroll.viewportHeight = 90
        scroll.contentWidth = 500
        scroll.contentHeight = 400
        expect(scroll.viewportWidth).toEqual(120)
        expect(scroll.viewportHeight).toEqual(90)
        expect(scroll.contentWidth).toEqual(500)
        expect(scroll.contentHeight).toEqual(400)

        // Shift + vertical wheel maps to horizontal scroll
        scroll.handleWheelEvent(WheelEvent(x = 10f, y = 10f, deltaX = 0f, deltaY = 45f, shiftKey = true))
        expect(scroll.scrollX).toEqual(45)
        expect(scroll.scrollY).toEqual(0)
        // Zero wheel delta is a no-op
        scroll.handleWheelEvent(WheelEvent(x = 10f, y = 10f, deltaX = 0f, deltaY = 0f))
        expect(scroll.scrollX).toEqual(45)

        val beforePresentCalls = mutableListOf<Long>()
        val frameCb: (Long, Double) -> Unit = { idx, _ -> beforePresentCalls.add(idx) }
        scroll.addBeforeFramePresentListener(frameCb)
        scroll.viewportCanvas.notifyBeforeFramePresent(5L, 80.0)
        expect(scroll.presentedFrameCount).toEqual(5L)
        expect(beforePresentCalls).toEqual(listOf(5L))
        scroll.removeBeforeFramePresentListener(frameCb)

        expect(scroll.resolveVKContext()).toBeNotNull()
        val sub = scroll.registerVBlankRender(VBlankRenderCallback { _, _, _, _ -> })
        scroll.requestRender()
        sub.dispose()
        scroll.removeScrollListener(listener)

        // SystemScrollCanvas3DNativeImpl coverage
        val sysImpl = Canvas3DExtension.createScrollCanvas3DNative(
            viewportWidth = 64,
            viewportHeight = 48,
            contentWidth = 200,
            contentHeight = 160,
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.SOFTWARE_ONLY
        ) as SystemScrollCanvas3DNativeImpl
        scroll.attachScrollNativeImpl(sysImpl)
        expect(sysImpl.nativeWidget).toEqual("system-scroll-canvas-3d")
        expect(sysImpl.componentClassPrefix).toEqual("scroll-canvas-3d")
        expect(sysImpl.isWebScrollContainer).toBe(false)
        expect(sysImpl.getDevicePixelRatio()).toEqual(1.0f)

        sysImpl.setClass("a b")
        expect(sysImpl.getClass()).toEqual("a b")
        sysImpl.addClass("c")
        expect(sysImpl.hasClass("c")).toBe(true)
        sysImpl.removeClass("b")
        expect(sysImpl.hasClass("b")).toBe(false)
        sysImpl.setTooltipText("tip")
        expect(sysImpl.getTooltipText()).toEqual("tip")
        sysImpl.setAttribute("data-k", "v")
        expect(sysImpl.getAttribute("data-k")).toEqual("v")
        expect(sysImpl.getAttributesSnapshot()).toEqual(mapOf("data-k" to "v"))
        sysImpl.setAttribute("data-k", null)
        expect(sysImpl.getAttribute("data-k")).toBeNull()

        // No listeners set -> dispatch returns false
        expect(sysImpl.dispatchClick()).toBe(false)
        expect(sysImpl.dispatchDoubleClick()).toBe(false)
        expect(sysImpl.dispatchContextMenu(PointerEvent(0f, 0f))).toBe(false)
        expect(sysImpl.dispatchPointerDown(PointerEvent(0f, 0f))).toBe(false)
        expect(sysImpl.dispatchPointerMove(PointerEvent(0f, 0f))).toBe(false)
        expect(sysImpl.dispatchPointerUp(PointerEvent(0f, 0f))).toBe(false)
        expect(sysImpl.dispatchPointerEnter(PointerEvent(0f, 0f))).toBe(false)
        expect(sysImpl.dispatchPointerLeave(PointerEvent(0f, 0f))).toBe(false)
        expect(sysImpl.dispatchWheel(WheelEvent(0f, 0f, 0f, 1f))).toBe(false)
        expect(sysImpl.dispatchKeyDown(KeyEvent("A"))).toBe(false)
        expect(sysImpl.dispatchKeyUp(KeyEvent("A"))).toBe(false)

        sysImpl.applyComputedStyle(
            ComputedStyle(
                opacity = 0.75f,
                visibility = CssVisibility.COLLAPSE,
                width = CssLength.px(80),
                height = CssLength.px(60)
            )
        )
        expect(sysImpl.getOpacity()).toEqual(0.75f)
        expect(sysImpl.isVisible()).toBe(false)
        expect(sysImpl.getLastComputedStyle()).toBeNotNull()
        expect(sysImpl.getBounds().width).toEqual(80)
        expect(sysImpl.getBounds().height).toEqual(60)
        sysImpl.setVisible(true)
        expect(sysImpl.isVisible()).toBe(true)
        sysImpl.setPointerEventsPassThrough(true)
        expect(sysImpl.isPointerEventsPassThrough()).toBe(true)
        sysImpl.setPointerEventsPassThrough(false)
        sysImpl.setScrollPosition(10, 12)
        expect(sysImpl.getScrollX()).toEqual(10)
        expect(sysImpl.getScrollY()).toEqual(12)

        sysImpl.dispose()
        scroll.dispose()
    }

    it("covers Canvas3DExtension lifecycle hook, OffscreenCanvas3D non-autoswap, and Resource/RC entries") {
        val sheet = Canvas3DExtension.ensureStyleSheetRegistered()
        expect(sheet === Canvas3DExtension.defaultStyleSheet()).toBe(true)
        ThemeStyleSheetRegistry.unregisterCompiledThemeStyleSheet(Canvas3DExtension.DEFAULT_STYLE_MODULE_ID)
        val dummyApp = Application()
        GenericUiExtensionRegistry.dispatchAppPrepared(dummyApp, GenericUiAppDescriptor())
        expect(ThemeStyleSheetRegistry.getCompiledThemeEntries().any { it.first == Canvas3DExtension.DEFAULT_STYLE_MODULE_ID }).toBe(true)
        dummyApp.dispose()

        expect(Canvas3DExtension.createScrollCanvas3DNativeOrNull()).toBeNull()
        Canvas3DExtension.registerScrollCanvas3DFactory { vw, vh, cw, ch, b ->
            SystemScrollCanvas3DNativeImpl(vw, vh, cw, ch, b)
        }
        val factoryCreated = Canvas3DExtension.createScrollCanvas3DNativeOrNull(32, 32, 64, 64, GpuBackendType.OPENGL_ES)
        expect(factoryCreated).toBeNotNull()
        factoryCreated!!.dispose()

        val off = OffscreenCanvas3D(width = 16, height = 16, preferVulkan = false)
        off.renderOpenGlEsPass(autoSwap = false) { gl ->
            gl.clearColor(0.2f, 0.3f, 0.4f, 1f)
            gl.clear(emptySet())
        }
        expect(off.swapCount).toEqual(0L)
        off.swapBuffers()
        expect(off.swapCount).toEqual(1L)
        off.dispose()

        // Exercise Resource & RC entries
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
        expect(Resource.style.style.canonicalRelativePath.isNotEmpty()).toBe(true)
        expect(Resource.getUrl(Resource.style.style).isNotEmpty()).toBe(true)
        expect(Resource.getBytes(Resource.style.style)).toBeNotNull()
    }
}
