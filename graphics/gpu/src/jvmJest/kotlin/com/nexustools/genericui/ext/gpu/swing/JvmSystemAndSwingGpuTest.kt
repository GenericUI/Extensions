package com.nexustools.genericui.ext.gpu.swing

import com.nexustools.genericui.component.media.GLContextVersion
import com.nexustools.genericui.component.media.GLContextAttributes
import com.nexustools.genericui.component.media.VKDeviceAttributes
import com.nexustools.genericui.desktop.canvas.DesktopGLContextImpl
import com.nexustools.genericui.ext.gpu.GpuAcceleration
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.ext.gpu.GpuBufferUsage
import com.nexustools.genericui.ext.gpu.GpuComputeFactory
import com.nexustools.genericui.ext.gpu.GpuDevice
import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.genericui.ext.gpu.GpuTestComputeSpirv
import com.nexustools.genericui.ext.gpu.GpuTexture
import com.nexustools.genericui.ext.gpu.SoftwareVulkanComputeContext
import com.nexustools.genericui.ext.gpu.VBlankWatcher
import com.nexustools.genericui.ext.gpu.system.SystemGpuDirtyRegion
import com.nexustools.genericui.ext.gpu.system.SystemGpuShaderCache
import com.nexustools.genericui.ext.gpu.system.SystemVBlankSurfaceSynchronizer
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.swing.SwingAbstractCanvasImpl
import com.nexustools.genericui.swing.SwingGLContextImpl
import com.nexustools.genericui.swing.SwingVKContextImpl
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.event.ComponentEvent
import java.awt.event.HierarchyEvent
import javax.swing.JPanel

private class TestSwingCanvasImpl(
    private val vk: SwingVKContextImpl = SwingVKContextImpl(initialWidth = 16, initialHeight = 16),
    panel: JPanel = JPanel()
) : SwingAbstractCanvasImpl<SwingVKContextImpl>(panel) {
    var afterFrameCount = 0
    override fun getRenderingContext(): SwingVKContextImpl = vk
    override fun onAfterVBlankFrame() {
        afterFrameCount++
    }
}

@JestSuite
val jvmSystemAndSwingGpuSuite: JestSuiteNode = jestSuite("JvmSystemAndSwingGpuTest") {

    it("SystemGpuDirtyRegion tracks, merges, clamps, clears, and resizes dirty rects") {
        val region = SystemGpuDirtyRegion(100, 80)
        expect(region.isDirty).toBe(true)
        expect(region.maxX).toEqual(100)
        expect(region.maxY).toEqual(80)

        region.clearDirty()
        expect(region.isDirty).toBe(false)

        // Empty / inverted rect is ignored
        region.markRectDirty(20, 20, 20, 30)
        expect(region.isDirty).toBe(false)

        // First rect + union + clamping
        region.markRectDirty(-5, 10, 30, 40)
        expect(region.isDirty).toBe(true)
        expect(region.minX).toEqual(0)
        expect(region.minY).toEqual(10)
        expect(region.maxX).toEqual(30)
        expect(region.maxY).toEqual(40)

        region.markRectDirty(25, 5, 150, 90)
        expect(region.minX).toEqual(0)
        expect(region.minY).toEqual(5)
        expect(region.maxX).toEqual(100)
        expect(region.maxY).toEqual(80)

        region.resize(0, 50)
        expect(region.surfaceWidth).toEqual(1)
        expect(region.surfaceHeight).toEqual(50)
        expect(region.isDirty).toBe(true)
    }

    it("SystemGpuShaderCache and SystemVBlankSurfaceSynchronizer manage shader cache and VBlank presentation") {
        VBlankWatcher.reset()
        GpuDevice.resetProviders()
        try {
            val ctx = SwingLwjglGpuContext(
                backendType = GpuBackendType.VULKAN,
                deviceName = "CacheTestVK",
                vkContext = SoftwareVulkanComputeContext()
            )
            val p1 = SystemGpuShaderCache.getOrCompile(ctx, "copy", "// vk", "// gles")
            val p2 = SystemGpuShaderCache.getOrCompile(ctx, "copy", "// vk", "// gles")
            expect(p1.id).toEqual(p2.id)
            SystemGpuShaderCache.clear(ctx)
            val p3 = SystemGpuShaderCache.getOrCompile(ctx, "copy", "// vk", "// gles")
            expect(p3.id != p1.id).toBe(true)
            SystemGpuShaderCache.clear(null)

            SystemVBlankSurfaceSynchronizer.install()
            expect(VBlankWatcher.surfaceSynchronizer === SystemVBlankSurfaceSynchronizer).toBe(true)

            var outsideRan = false
            SystemVBlankSurfaceSynchronizer.onSurfaceDirty(isInVBlankCallback = false) { outsideRan = true }
            expect(outsideRan).toBe(false)
            VBlankWatcher.stepFrame(10.0)
            expect(outsideRan).toBe(true)

            var insideRan = false
            VBlankWatcher.withVBlankCallbackScope {
                SystemVBlankSurfaceSynchronizer.onSurfaceDirty(isInVBlankCallback = true) { insideRan = true }
                expect(insideRan).toBe(false)
            }
            expect(insideRan).toBe(true)
        } finally {
            SystemGpuShaderCache.clear(null)
            VBlankWatcher.reset()
            GpuDevice.resetProviders()
        }
    }

    it("SwingGpuProvider and SwingLwjglGpuContext cover Vulkan software delegate and OpenGL ES fallback paths") {
        GpuDevice.resetProviders()
        try {
            val vkSup = SwingGpuProvider.detectSupport(GpuBackendType.VULKAN)
            val glSup = SwingGpuProvider.detectSupport(GpuBackendType.OPENGL_ES)
            expect(vkSup.softwareAvailable).toBe(true)
            expect(glSup.softwareAvailable).toBe(true)

            SwingGpuProvider.register(preferVulkan = true)
            expect(GpuDevice.hasRegisteredProviders()).toBe(true)

            // Vulkan SwingLwjglGpuContext backed by SoftwareVulkanComputeContext (CPU-safe)
            val swVk = SoftwareVulkanComputeContext()
            val vkGpu = SwingLwjglGpuContext(
                backendType = GpuBackendType.VULKAN,
                vkContext = swVk
            )
            expect(vkGpu.graphicsExecutionMode).toEqual(GpuExecutionMode.SOFTWARE)
            expect(vkGpu.computeExecutionMode).toEqual(GpuExecutionMode.SOFTWARE)
            expect(vkGpu.computeCapabilities.computeSupported).toBe(true)
            expect(vkGpu.vkContext === swVk).toBe(true)

            val img = ImageBuffer(4, 4, PixelFormat.RGBA_8888, bytes = ByteArray(4 * 4 * 4) { 77 })
            val tex = vkGpu.uploadTexture(img)
            vkGpu.updateTexture(tex, ImageBuffer(4, 4, PixelFormat.RGBA_8888, bytes = ByteArray(4 * 4 * 4) { 88 }))
            val emptyTex = vkGpu.createEmptyTexture(0, 0)
            expect(vkGpu.downloadTexture(tex).width).toEqual(4)
            expect(vkGpu.downloadTexture(GpuTexture(999L, 2, 2)).width).toEqual(2)

            val fragProg = vkGpu.compileComputeOrFragmentKernel("// vk", "// gles")
            vkGpu.dispatchImageKernel(fragProg, listOf(tex), emptyTex, floatArrayOf(1f))
            expect(vkGpu.downloadTexture(emptyTex).width).toEqual(4)
            vkGpu.destroyShaderProgram(fragProg)
            vkGpu.destroyTexture(tex)
            vkGpu.destroyTexture(emptyTex)

            val b0 = vkGpu.createBuffer(16L, GpuBufferUsage.STORAGE)
            val b1 = vkGpu.createBuffer(16L, GpuBufferUsage.STORAGE)
            val b2 = vkGpu.createBuffer(16L, GpuBufferUsage.STORAGE)
            vkGpu.uploadBufferFloats(b0, floatArrayOf(1f, 2f, 3f, 4f))
            vkGpu.uploadBufferFloats(b1, floatArrayOf(5f, 6f, 7f, 8f))
            val spvProg = vkGpu.createComputeProgram(GpuTestComputeSpirv.AXPY_SPIRV, label = "axpy")
            vkGpu.dispatchCompute(
                spvProg,
                mapOf(0 to b0, 1 to b1, 2 to b2),
                GpuTestComputeSpirv.axpyPushConstants(2f, 4),
                1, 1, 1
            )
            val res = vkGpu.downloadBufferFloats(b2, 0L, 4)
            expect(res.toList()).toEqual(listOf(7f, 10f, 13f, 16f))
            val glslProg = vkGpu.createComputeProgramFromGlsl(GpuTestComputeSpirv.AXPY_GLSL, "axpy-glsl")
            vkGpu.destroyShaderProgram(spvProg)
            vkGpu.destroyShaderProgram(glslProg)
            vkGpu.destroyBuffer(b0)
            vkGpu.destroyBuffer(b1)
            vkGpu.destroyBuffer(b2)

            // OpenGL ES SwingLwjglGpuContext without vkContext (fallbackBuffers + error guards)
            val glDelegate = DesktopGLContextImpl(initialWidth = 8, initialHeight = 8)
            val glesGpu = SwingLwjglGpuContext(
                backendType = GpuBackendType.OPENGL_ES,
                vkContext = null,
                glContext = glDelegate
            )
            expect(glesGpu.glContext === glDelegate).toBe(true)
            expect(glesGpu.computeExecutionMode).toEqual(GpuExecutionMode.UNAVAILABLE)
            val fb = glesGpu.createBuffer(16L, GpuBufferUsage.UNIFORM)
            glesGpu.uploadBufferFloats(fb, floatArrayOf(1f, 2f))
            glesGpu.destroyBuffer(fb)
            var thrown = 0
            try { glesGpu.createComputeProgram(ByteArray(4)) } catch (_: IllegalStateException) { thrown++ }
            try { glesGpu.createComputeProgramFromGlsl("") } catch (_: IllegalStateException) { thrown++ }
            try { glesGpu.dispatchCompute(fragProg, emptyMap(), null, 1) } catch (_: IllegalStateException) { thrown++ }
            try { glesGpu.downloadBufferBytes(fb, 0L, 4) } catch (_: IllegalStateException) { thrown++ }
            expect(thrown).toEqual(4)

            // acquireSwingContext
            val acquired = SwingGpuProvider.acquireSwingContext(preferVulkan = false)
            expect(acquired.backendType).toEqual(GpuBackendType.OPENGL_ES)
        } finally {
            GpuDevice.resetProviders()
        }
    }

    it("SwingAbstractCanvasImpl, SwingVKContextImpl, SwingGLContextImpl, and GpuComputeFactory software path work headlessly") {
        val swCtx = GpuComputeFactory.createComputeContext(forceSoftware = true)
        expect(swCtx.contextInfo.computeExecutionMode).toEqual(GpuExecutionMode.SOFTWARE)

        val vkDefault = SwingVKContextImpl()
        expect(vkDefault.contextInfo.acceleration).toEqual(GpuAcceleration.SOFTWARE)
        val gl31 = SwingGLContextImpl(GLContextAttributes(version = GLContextVersion.ES_3_1))
        val gl32 = SwingGLContextImpl(GLContextAttributes(version = GLContextVersion.ES_3_2))
        expect(gl31.contextInfo.version).toEqual(GLContextVersion.ES_3_1)
        expect(gl32.contextInfo.version).toEqual(GLContextVersion.ES_3_2)

        val panel = JPanel().apply { setBounds(0, 0, 24, 16) }
        val canvasImpl = TestSwingCanvasImpl(SwingVKContextImpl(VKDeviceAttributes(), 24, 16), panel)
        expect(canvasImpl.isDisposed).toBe(false)
        expect(canvasImpl.getSurfaceWidth()).toEqual(24)
        expect(canvasImpl.getSurfaceHeight()).toEqual(16)
        expect(canvasImpl.getDevicePixelRatio()).toEqual(1.0f)

        canvasImpl.setPointerEventsPassThrough(true)
        var frameTicks = 0
        canvasImpl.setVBlankLoopActive(true) { frameTicks++ }
        canvasImpl.requestSingleRender()
        expect(frameTicks).toEqual(1)
        expect(canvasImpl.afterFrameCount).toEqual(1)

        // Dispatch Swing component & hierarchy visibility events
        for (l in panel.componentListeners) {
            l.componentHidden(ComponentEvent(panel, ComponentEvent.COMPONENT_HIDDEN))
            l.componentShown(ComponentEvent(panel, ComponentEvent.COMPONENT_SHOWN))
        }
        for (hl in panel.hierarchyListeners) {
            hl.hierarchyChanged(HierarchyEvent(panel, HierarchyEvent.HIERARCHY_CHANGED, panel, null, HierarchyEvent.PARENT_CHANGED.toLong()))
            hl.hierarchyChanged(HierarchyEvent(panel, HierarchyEvent.HIERARCHY_CHANGED, panel, null, HierarchyEvent.SHOWING_CHANGED.toLong()))
        }

        canvasImpl.setVisible(false)
        canvasImpl.setVisible(true)
        canvasImpl.setVBlankLoopActive(false) {}

        val rgba = canvasImpl.captureFrameToRgba()
        expect(rgba.size).toEqual(24 * 16 * 4)
        val jpg = canvasImpl.captureFrameToJpeg(70)
        expect(jpg.isNotEmpty()).toBe(true)

        canvasImpl.dispose()
        expect(canvasImpl.isDisposed).toBe(true)
    }
}
