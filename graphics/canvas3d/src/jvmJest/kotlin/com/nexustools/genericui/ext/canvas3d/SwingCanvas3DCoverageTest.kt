package com.nexustools.genericui.ext.canvas3d

import com.nexustools.genericui.component.media.Canvas3D
import com.nexustools.genericui.component.media.Canvas3DConfig
import com.nexustools.genericui.component.media.GLClearBuffer
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.ext.canvas3d.swing.SwingCanvas3DProvider
import com.nexustools.genericui.ext.canvas3d.system.SystemCanvas3DFrameCoordinator
import com.nexustools.genericui.ext.gpu.GpuAcceleration
import com.nexustools.genericui.ext.gpu.GpuAccelerationPolicy
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.swing.SwingCanvas3DImpl
import com.nexustools.genericui.swing.SwingGLContextImpl
import com.nexustools.genericui.swing.SwingNativeFactory
import com.nexustools.genericui.swing.SwingVKContextImpl
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.image.BufferedImage

@JestSuite
val swingCanvas3DCoverageSuite: JestSuiteNode = jestSuite("SwingCanvas3DCoverageTest") {

    afterEach {
        GenericUI.activeFactory = null
        Canvas3DRegistry.resetForTesting()
    }

    it("covers SwingCanvas3DProvider, SwingCanvas3DImpl (Vulkan and GLES), headless SwingCanvas3DPanel paintComponent, and Canvas3D realization", timeoutMs = 15_000L) {
        SwingCanvas3DProvider.register()
        // Query classpath availability flags
        expect(SwingCanvas3DProvider.isLwjglVulkanAvailable).toBe(SwingVKContextImpl.isLwjglVulkanAvailable())
        expect(SwingCanvas3DProvider.isLwjglOpenGlEsAvailable).toBe(SwingGLContextImpl.isLwjglGlAvailable())

        val renderVk = Canvas3DRegistry.createRenderContext(
            backend = GpuBackendType.VULKAN,
            accelerationPolicy = GpuAccelerationPolicy.SOFTWARE_ONLY,
            width = 16,
            height = 16
        )
        expect(renderVk).toBeNotNull()
        val renderGl = Canvas3DRegistry.createRenderContext(
            backend = GpuBackendType.OPENGL_ES,
            accelerationPolicy = GpuAccelerationPolicy.SOFTWARE_ONLY,
            width = 16,
            height = 16
        )
        expect(renderGl).toBeNotNull()

        // Direct SwingCanvas3DImpl (Vulkan)
        val swingVk = SwingCanvas3DImpl(
            config = Canvas3DConfig(),
            activeBackend = GpuBackendType.VULKAN,
            activeAcceleration = GpuAcceleration.SOFTWARE,
            initialWidth = 24,
            initialHeight = 16
        )
        try {
            expect(swingVk.getSurfaceWidth()).toEqual(24)
            expect(swingVk.getSurfaceHeight()).toEqual(16)
            expect(swingVk.vkContext).toBeNotNull()
            expect(swingVk.glContext).toBeNull()
            expect(swingVk.getRenderingContext() === swingVk.vkContext).toBe(true)

            var createdCalled = false
            var resizedTo: Pair<Int, Int>? = null
            var vblankFrameIdx = 0L
            swingVk.setOnSurfaceCreated { _, w, h ->
                if (w == 24 && h == 16) createdCalled = true
            }
            swingVk.setOnSurfaceResized { _, w, h -> resizedTo = w to h }
            swingVk.setOnBeforeFramePresentListener { frameIdx, _ -> vblankFrameIdx = frameIdx }
            expect(createdCalled).toBe(true)

            swingVk.requestSingleRender()
            expect(vblankFrameIdx).toEqual(1L)

            swingVk.applyComponentStyle(ComponentStyle().apply {
                width = CssLength.px(32)
                height = CssLength.px(20)
            })
            expect(swingVk.getSurfaceWidth()).toEqual(32)
            expect(swingVk.getSurfaceHeight()).toEqual(20)
            expect(resizedTo).toEqual(32 to 20)

            val rgba = swingVk.captureFrameToRgba()
            expect(rgba.size).toEqual(32 * 20 * 4)

            // Paint SwingCanvas3DPanel onto an offscreen BufferedImage headlessly
            val panel = swingVk.nativeWidget
            panel.setSize(32, 20)
            val img1 = BufferedImage(32, 20, BufferedImage.TYPE_INT_ARGB)
            val g1 = img1.createGraphics()
            panel.paint(g1)
            panel.paint(g1) // second paint reuses backingImage and argbScratch
            g1.dispose()

            swingVk.applyComponentStyle(ComponentStyle().apply {
                width = CssLength.px(16)
                height = CssLength.px(12)
            })
            panel.setSize(16, 12)
            val img2 = BufferedImage(16, 12, BufferedImage.TYPE_INT_ARGB)
            val g2 = img2.createGraphics()
            panel.paint(g2)
            g2.dispose()
        } finally {
            swingVk.dispose()
        }

        // Direct SwingCanvas3DImpl (OpenGL ES)
        val swingGl = SwingCanvas3DImpl(
            config = Canvas3DConfig(),
            activeBackend = GpuBackendType.OPENGL_ES,
            activeAcceleration = GpuAcceleration.SOFTWARE,
            initialWidth = 20,
            initialHeight = 16
        )
        try {
            expect(swingGl.glContext).toBeNotNull()
            expect(swingGl.vkContext).toBeNull()
            swingGl.glContext!!.clearColor(0.25f, 0.5f, 0.75f, 1.0f)
            swingGl.glContext!!.clear(setOf(GLClearBuffer.COLOR))
            val glRgba = swingGl.captureFrameToRgba()
            expect(glRgba.size).toEqual(20 * 16 * 4)
            swingGl.applyComponentStyle(ComponentStyle().apply {
                width = CssLength.px(24)
            })
            expect(swingGl.getSurfaceWidth()).toEqual(24)
            expect(swingGl.getSurfaceHeight()).toEqual(16)
        } finally {
            swingGl.dispose()
        }

        // Realize Canvas3D through SwingNativeFactory + SwingCanvas3DProvider
        val swingFactory = SwingNativeFactory()
        GenericUI.initialize(swingFactory)
        val canvas = object : Canvas3D(
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.SOFTWARE_ONLY,
            width = 32,
            height = 24
        ) {
            override fun resolveActiveFactory(): NativeFactory = swingFactory
        }
        var surfaceCreatedCount = 0
        var surfaceResizedCount = 0
        canvas.onSurfaceCreated = { _, _, _ -> surfaceCreatedCount++ }
        canvas.onSurfaceResized = { _, _, _ -> surfaceResizedCount++ }
        val realized = canvas.ensureNativeImpl() as SwingCanvas3DImpl
        expect(surfaceCreatedCount >= 1).toBe(true)
        realized.applyComponentStyle(ComponentStyle().apply {
            width = CssLength.px(40)
            height = CssLength.px(30)
        })
        expect(surfaceResizedCount).toEqual(1)
        realized.requestSingleRender()
        expect(canvas.presentedFrameCount).toEqual(1L)
        canvas.dispose()

        // SystemCanvas3DFrameCoordinator
        val coordinator = SystemCanvas3DFrameCoordinator(preferredBackend = GpuBackendType.OPENGL_ES, targetFps = 120)
        expect(coordinator.preferredBackend).toEqual(GpuBackendType.OPENGL_ES)
        expect(coordinator.targetFps).toEqual(120)
        expect(coordinator.recordFrameStep(8.5f)).toEqual(1L)
        expect(coordinator.frameCount).toEqual(1L)
        expect(coordinator.lastFrameDeltaMs).toEqual(8.5f)
        expect(coordinator.recordFrameStep(500f)).toEqual(2L)
        expect(coordinator.lastFrameDeltaMs).toEqual(250f)
    }
}
