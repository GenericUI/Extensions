package com.nexustools.genericui.ext.canvas3d

import com.nexustools.genericui.component.media.Canvas3D
import com.nexustools.genericui.component.media.Canvas3DConfig
import com.nexustools.genericui.component.media.GLContextAttributes
import com.nexustools.genericui.component.media.GLContextVersion
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.canvas3d.swing.SwingCanvas3DProvider
import com.nexustools.genericui.ext.gpu.GpuAcceleration
import com.nexustools.genericui.ext.gpu.GpuAccelerationPolicy
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.ext.gpu.GpuDevice
import com.nexustools.genericui.ext.gpu.GpuOffscreenContext
import com.nexustools.genericui.swing.SwingCanvas3DImpl
import com.nexustools.genericui.swing.SwingNativeFactory
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class GlOffscreenContextWrapper(
    private val delegate: GpuOffscreenContext
) : GpuOffscreenContext by delegate {
    override val backendType: GpuBackendType = GpuBackendType.OPENGL_ES
}

@JestSuite
val wave7Canvas3DSuite: JestSuiteNode = jestSuite("Wave7Canvas3DTest") {

    afterEach {
        GenericUI.activeFactory = null
        Canvas3DRegistry.resetForTesting()
    }

    it("covers Canvas3DExtension, OffscreenCanvas3D GLES/default paths, Canvas3DRegistry, Canvas3D, ScrollCanvas3D, and SwingCanvas3DImpl defaults", timeoutMs = 15_000L) {
        Canvas3DRegistry.overrideAllSupportForTesting()

        // Canvas3DExtension default-argument helpers
        val defaultGpuCtx = Canvas3DExtension.acquireGpuOffscreenContext()
        expect(defaultGpuCtx).toBeNotNull()
        val defaultOffscreen = Canvas3DExtension.createOffscreenCanvas3D()
        defaultOffscreen.renderVulkanPass { vk ->
            expect(vk).toBeNotNull()
        }
        expect(defaultOffscreen.swapCount).toEqual(1L)
        defaultOffscreen.dispose()

        val defaultRenderCtx = Canvas3DExtension.createRenderContext()
        expect(defaultRenderCtx).toBeNotNull()
        val defaultVkCtx = Canvas3DExtension.createVKContext()
        expect(defaultVkCtx).toBeNotNull()
        val defaultGlCtx = Canvas3DExtension.createGLContext()
        expect(defaultGlCtx).toBeNotNull()

        val defaultScrollNative = Canvas3DExtension.createScrollCanvas3DNative()
        defaultScrollNative.dispose()

        // OffscreenCanvas3D direct default constructor + OPENGL_ES beginFrame branch
        val directDefaultOff = OffscreenCanvas3D()
        expect(directDefaultOff.width).toEqual(800)
        expect(directDefaultOff.height).toEqual(600)
        directDefaultOff.dispose()

        val glOff = OffscreenCanvas3D(
            width = 16,
            height = 12,
            preferVulkan = false,
            gpuContext = GlOffscreenContextWrapper(GpuDevice.acquireOffscreenContext(preferVulkan = false))
        )
        glOff.renderOpenGlEsPass { gl ->
            expect(gl).toBeNotNull()
        }
        expect(glOff.swapCount).toEqual(1L)
        glOff.dispose()

        // Canvas3DRegistry default pipeline contexts (ES 3.0 / 3.1 / 3.2) and missing factory error
        val gl31 = Canvas3DRegistry.createDefaultPipelineContext(
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAcceleration.HARDWARE,
            config = Canvas3DConfig(gl = GLContextAttributes(version = GLContextVersion.ES_3_1))
        )
        val gl32 = Canvas3DRegistry.createDefaultPipelineContext(
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAcceleration.SOFTWARE,
            config = Canvas3DConfig(gl = GLContextAttributes(version = GLContextVersion.ES_3_2))
        )
        expect(gl31).toBeNotNull()
        expect(gl32).toBeNotNull()

        // Missing canvas3DFactory throws IllegalStateException
        val tempCanvas = Canvas3D(backend = GpuBackendType.OPENGL_ES, width = 32, height = 24)
        var missingFactoryThrew = false
        try {
            Canvas3DRegistry.createCanvas3DNative(tempCanvas)
        } catch (_: IllegalStateException) {
            missingFactoryThrew = true
        }
        expect(missingFactoryThrew).toBe(true)

        // Canvas3D viewportWidth/viewportHeight fallback without explicit CSS px & default timestamp notifyBeforeFramePresent
        tempCanvas.style.width = null
        tempCanvas.style.height = null
        expect(tempCanvas.viewportWidth).toEqual(32)
        expect(tempCanvas.viewportHeight).toEqual(24)
        tempCanvas.notifyBeforeFramePresent(7L)
        expect(tempCanvas.presentedFrameCount).toEqual(7L)
        tempCanvas.dispose()

        // Custom renderContextFactory in Canvas3DRegistry
        var customCtxUsed = false
        Canvas3DRegistry.registerProvider(
            supportDetector = { b -> com.nexustools.genericui.ext.gpu.GpuBackendSupport(b, true, true) },
            canvas3DFactory = { c, a -> SwingCanvas3DImpl(c.config, c.backend, a, c.initialWidth, c.initialHeight) },
            renderContextFactory = { b, a, cfg, w, h ->
                customCtxUsed = true
                Canvas3DRegistry.createDefaultPipelineContext(b, a, cfg, w, h)
            }
        )
        Canvas3DRegistry.overrideAllSupportForTesting()
        Canvas3DRegistry.createRenderContext(GpuBackendType.OPENGL_ES, GpuAccelerationPolicy.HARDWARE_ONLY)
        expect(customCtxUsed).toBe(true)

        // Canvas3D onSurfaceCreated / onSurfaceResized assigned AFTER native realization
        SwingCanvas3DProvider.register()
        val swingFactory = SwingNativeFactory()
        GenericUI.initialize(swingFactory)
        val realizedCanvas = object : Canvas3D(
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.SOFTWARE_ONLY,
            width = 20,
            height = 16
        ) {
            override fun resolveActiveFactory(): NativeFactory = swingFactory
        }
        val swingImpl = realizedCanvas.ensureNativeImpl() as SwingCanvas3DImpl
        var postCreated = false
        var postResized = false
        realizedCanvas.onSurfaceCreated = { _, _, _ -> postCreated = true }
        realizedCanvas.onSurfaceResized = { _, _, _ -> postResized = true }
        expect(postCreated).toBe(true)
        swingImpl.applyComponentStyle(com.nexustools.genericui.style.css.ComponentStyle().apply {
            width = com.nexustools.genericui.style.css.CssLength.px(28)
        })
        expect(postResized).toBe(true)
        realizedCanvas.dispose()

        // SwingCanvas3DImpl default constructor
        val defaultSwingImpl = SwingCanvas3DImpl()
        expect(defaultSwingImpl.getSurfaceWidth()).toEqual(800)
        expect(defaultSwingImpl.getSurfaceHeight()).toEqual(600)
        defaultSwingImpl.dispose()

        // ScrollCanvas3D default constructor, onWheel handler, attached SystemScrollCanvas3DNativeImpl sizing, & native realization
        val defaultScroll = ScrollCanvas3D()
        expect(defaultScroll.viewportWidth).toEqual(800)
        expect(defaultScroll.viewportHeight).toEqual(600)
        defaultScroll.dispose()

        val sysImpl = SystemScrollCanvas3DNativeImpl()
        expect(sysImpl.isEnabled()).toBe(true)
        val scroll = object : ScrollCanvas3D(
            viewportWidth = 80,
            viewportHeight = 60,
            contentWidth = 300,
            contentHeight = 240,
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.SOFTWARE_ONLY
        ) {
            override fun resolveActiveFactory(): NativeFactory = swingFactory
            fun triggerSync() = syncStateToNative()
        }
        scroll.ensureNativeImpl()
        scroll.attachScrollNativeImpl(sysImpl)
        scroll.triggerSync()
        scroll.setContentSize(360, 280)
        scroll.setViewportSize(90, 70)
        scroll.onWheel?.invoke(WheelEvent(x = 5f, y = 5f, deltaX = 0f, deltaY = 20f))
        expect(scroll.scrollY).toEqual(20)
        sysImpl.dispose()

        var disposedVkThrew = false
        try {
            sysImpl.vkContext
        } catch (_: IllegalStateException) {
            disposedVkThrew = true
        }
        expect(disposedVkThrew).toBe(true)
        scroll.dispose()
    }
}
