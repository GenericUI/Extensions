package com.nexustools.genericui.ext.canvas3d

import com.nexustools.genericui.component.media.Canvas3D
import com.nexustools.genericui.component.media.Canvas3DConfig
import com.nexustools.genericui.component.media.GLBufferTarget
import com.nexustools.genericui.component.media.GLBufferUsage
import com.nexustools.genericui.component.media.GLClearBuffer
import com.nexustools.genericui.component.media.GLContext
import com.nexustools.genericui.component.media.GLDataType
import com.nexustools.genericui.component.media.GLFramebufferAttachment
import com.nexustools.genericui.component.media.GLFramebufferTarget
import com.nexustools.genericui.component.media.GLPrimitive
import com.nexustools.genericui.component.media.GLReadFormat
import com.nexustools.genericui.component.media.GLTextureFormat
import com.nexustools.genericui.component.media.GLTextureTarget
import com.nexustools.genericui.component.media.GLVertexAttribLayout
import com.nexustools.genericui.component.media.GpuShaderStageSource
import com.nexustools.genericui.component.media.VKBufferDescriptor
import com.nexustools.genericui.component.media.VKBufferUsage
import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.component.media.VKLoadOp
import com.nexustools.genericui.component.media.VKPrimitiveTopology
import com.nexustools.genericui.component.media.VKRenderPassDescriptor
import com.nexustools.genericui.component.media.VKRenderPipelineDescriptor
import com.nexustools.genericui.component.media.VKVertexAttribute
import com.nexustools.genericui.component.media.VKVertexLayout
import com.nexustools.genericui.core.IntrinsicSizeProvider
import com.nexustools.genericui.core.ViewportSurfaceProvider
import com.nexustools.genericui.desktop.canvas.DesktopGLContextImpl
import com.nexustools.genericui.desktop.canvas.DesktopVKContextImpl
import com.nexustools.genericui.enums.media.ShaderType
import com.nexustools.genericui.ext.gpu.GpuAcceleration
import com.nexustools.genericui.ext.gpu.GpuAccelerationPolicy
import com.nexustools.genericui.ext.gpu.GpuBackendSupport
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val canvas3DSuite: JestSuiteNode = jestSuite("Canvas3DTest") {
    afterEach {

        Canvas3DRegistry.resetForTesting()

    }


    it("testFailFastWhenNoProviderRegistered", timeoutMs = 15_000L) {

        Canvas3DRegistry.resetForTesting()
        var caughtFailure1: IllegalStateException? = null
        try {
            Canvas3D.detectSupport(GpuBackendType.VULKAN)
        } catch (t: IllegalStateException) {
            caughtFailure1 = t
        }
        expect(caughtFailure1).toBeNotNull()
        var caughtFailure2: IllegalStateException? = null
        try {
            Canvas3D(backend = GpuBackendType.VULKAN)
        } catch (t: IllegalStateException) {
            caughtFailure2 = t
        }
        expect(caughtFailure2).toBeNotNull()

    }


    it("testDetectSupportAndHardwareOnlyPolicyRejectsSoftwareOnly", timeoutMs = 15_000L) {

        Canvas3DRegistry.overrideSupportForTesting(
            GpuBackendType.VULKAN,
            GpuBackendSupport(
                backend = GpuBackendType.VULKAN,
                hardwareAvailable = false,
                softwareAvailable = true
            )
        )
        Canvas3DRegistry.overrideSupportForTesting(
            GpuBackendType.OPENGL_ES,
            GpuBackendSupport(
                backend = GpuBackendType.OPENGL_ES,
                hardwareAvailable = true,
                softwareAvailable = false
            )
        )

        val vkSupport = Canvas3D.detectSupport(GpuBackendType.VULKAN)
        expect(vkSupport.backend).toEqual(GpuBackendType.VULKAN)
        expect(vkSupport.hardwareAvailable).toEqual(false)
        expect(vkSupport.softwareAvailable).toEqual(true)

        // HARDWARE_ONLY must fail when only software is available
        var caughtFailure3: UnsupportedOperationException? = null
        try {
            Canvas3D(
                backend = GpuBackendType.VULKAN,
                acceleration = GpuAccelerationPolicy.HARDWARE_ONLY
            )
        } catch (t: UnsupportedOperationException) {
            caughtFailure3 = t
        }
        expect(caughtFailure3).toBeNotNull()

        // HARDWARE_PREFERRED falls back to SOFTWARE when hardwareAvailable == false and softwareAvailable == true
        val softVkCanvas = Canvas3D(
            backend = GpuBackendType.VULKAN,
            acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED,
            width = 64,
            height = 64
        )
        val vkCtx = (softVkCanvas.context as? VKContext).also { expect(it).toBeNotNull() }!!
        expect(vkCtx.acceleration).toEqual(GpuAcceleration.SOFTWARE)

        // SOFTWARE_ONLY must fail when softwareAvailable == false
        var caughtFailure4: UnsupportedOperationException? = null
        try {
            Canvas3D(
                backend = GpuBackendType.OPENGL_ES,
                acceleration = GpuAccelerationPolicy.SOFTWARE_ONLY
            )
        } catch (t: UnsupportedOperationException) {
            caughtFailure4 = t
        }
        expect(caughtFailure4).toBeNotNull()

        // HARDWARE_ONLY succeeds when hardwareAvailable == true
        val hwGlCanvas = Canvas3D(
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.HARDWARE_ONLY,
            width = 64,
            height = 64
        )
        val glCtx = (hwGlCanvas.context as? GLContext).also { expect(it).toBeNotNull() }!!
        expect(glCtx.acceleration).toEqual(GpuAcceleration.HARDWARE)

    }


    it("testDesktopGLContextImplRendersNonBlackPixelsAndPresentsThroughOffscreenCanvas3D", timeoutMs = 15_000L) {

        val width = 64
        val height = 64
        val gl = DesktopGLContextImpl(initialWidth = width, initialHeight = height)
        val offscreen = OffscreenCanvas3D(width = width, height = height, preferVulkan = false)
        expect(offscreen.swapCount).toEqual(0L)

        val vs = gl.createShader(
            ShaderType.VERTEX,
            """
            #version 300 es
            layout(location = 0) in vec2 aPosition;
            void main() {
                gl_Position = vec4(aPosition, 0.0, 1.0);
            }
            """.trimIndent()
        )
        val fs = gl.createShader(
            ShaderType.FRAGMENT,
            """
            #version 300 es
            precision mediump float;
            uniform vec4 uColor;
            out vec4 fragColor;
            void main() {
                fragColor = uColor;
            }
            """.trimIndent()
        )
        val prog = gl.createProgram(vs, fs)
        expect(prog.linkStatus.success).toBe(true)

        // Render offscreen into an FBO first, then sample or render directly to default framebuffer
        val fboTex = gl.createTexture()
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, fboTex)
        gl.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RGBA8, width, height, null)
        val fbo = gl.createFramebuffer()
        gl.bindFramebuffer(GLFramebufferTarget.FRAMEBUFFER, fbo)
        gl.framebufferTexture2D(
            GLFramebufferTarget.FRAMEBUFFER,
            GLFramebufferAttachment.COLOR_ATTACHMENT0,
            GLTextureTarget.TEXTURE_2D,
            fboTex
        )
        gl.clearColor(0.1f, 0.2f, 0.3f, 1.0f)
        gl.clear(setOf(GLClearBuffer.COLOR))

        // Bind default framebuffer and draw a bright orange/cyan fullscreen triangle pair via VBO
        gl.bindFramebuffer(GLFramebufferTarget.FRAMEBUFFER, null)
        gl.viewport(0, 0, width, height)
        gl.clearColor(0f, 0f, 0f, 1f)
        gl.clear(setOf(GLClearBuffer.COLOR, GLClearBuffer.DEPTH))

        val vbo = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, vbo)
        gl.bufferData(
            GLBufferTarget.ARRAY_BUFFER,
            floatArrayOf(
                -1f, -1f,
                1f, -1f,
                1f, 1f,
                -1f, -1f,
                1f, 1f,
                -1f, 1f
            ),
            GLBufferUsage.STATIC_DRAW
        )
        gl.useProgram(prog)
        val uColor = (gl.getUniformLocation(prog, "uColor")).also { expect(it).toBeNotNull() }!!
        gl.uniform4f(uColor, 0.9f, 0.4f, 0.15f, 1.0f)
        gl.enableVertexAttribArray(0)
        gl.vertexAttribPointer(GLVertexAttribLayout(index = 0, size = 2, type = GLDataType.FLOAT))
        gl.drawArrays(GLPrimitive.TRIANGLES, 0, 6)

        val rgba = gl.readPixels(0, 0, width, height, GLReadFormat.RGBA8)
        expect(rgba.size).toEqual(width * height * 4)
        val centerIdx = ((height / 2) * width + (width / 2)) * 4
        val r = rgba[centerIdx].toInt() and 0xFF
        val g = rgba[centerIdx + 1].toInt() and 0xFF
        val b = rgba[centerIdx + 2].toInt() and 0xFF
        expect(r > 200).toBe(true)
        expect(g > 80).toBe(true)
        expect(b > 20).toBe(true)

        offscreen.writeBackBufferRgba(rgba)
        offscreen.swapBuffers()
        expect(offscreen.swapCount).toEqual(1L)
        val presentedPx = offscreen.presentFrontImageBuffer().getPixel(width / 2, height / 2)
        expect(presentedPx.r).toEqual(r)
        expect(presentedPx.g).toEqual(g)
        expect(presentedPx.b).toEqual(b)

    }


    it("testDesktopVKContextImplRendersNonBlackPixelsAndPresentsThroughOffscreenCanvas3D", timeoutMs = 15_000L) {

        val width = 64
        val height = 64
        val vk = DesktopVKContextImpl(initialWidth = width, initialHeight = height)
        val offscreen = OffscreenCanvas3D(width = width, height = height, preferVulkan = true)
        expect(offscreen.swapCount).toEqual(0L)

        val vsMod = vk.createShaderModule(
            GpuShaderStageSource(
                stage = ShaderType.VERTEX,
                glsl450Source = "#version 450\nlayout(location=0) in vec2 aPos;\nvoid main(){ gl_Position = vec4(aPos,0,1); }"
            )
        )
        val fsMod = vk.createShaderModule(
            GpuShaderStageSource(
                stage = ShaderType.FRAGMENT,
                glsl450Source = "#version 450\nlayout(location=0) out vec4 oColor;\nvoid main(){ oColor = vec4(0.2, 0.8, 0.5, 1.0); }"
            )
        )
        val pipeline = vk.createRenderPipeline(
            VKRenderPipelineDescriptor(
                vertex = vsMod,
                fragment = fsMod,
                vertexLayout = VKVertexLayout(
                    strideBytes = 8,
                    attributes = listOf(VKVertexAttribute(location = 0, components = 2, offsetBytes = 0))
                ),
                topology = VKPrimitiveTopology.TRIANGLE_LIST
            )
        )

        val vbo = vk.createBuffer(
            VKBufferDescriptor(
                sizeBytes = 6L * 2L * 4L,
                usage = setOf(VKBufferUsage.VERTEX, VKBufferUsage.COPY_DST)
            )
        )
        vk.writeBuffer(
            vbo,
            floatArrayOf(
                -1f, -1f,
                1f, -1f,
                1f, 1f,
                -1f, -1f,
                1f, 1f,
                -1f, 1f
            )
        )

        vk.beginRenderPass(
            VKRenderPassDescriptor(
                loadOp = VKLoadOp.CLEAR,
                clearColor = RgbaColor(0, 0, 0, 255)
            )
        )
        vk.bindPipeline(pipeline)
        vk.bindVertexBuffer(vbo)
        vk.pushConstants(pipeline, floatArrayOf(0.2f, 0.85f, 0.55f, 1.0f))
        vk.draw(vertexCount = 6)
        vk.endRenderPass()

        val rgba = vk.readPixels(0, 0, width, height)
        val centerIdx = ((height / 2) * width + (width / 2)) * 4
        val r = rgba[centerIdx].toInt() and 0xFF
        val g = rgba[centerIdx + 1].toInt() and 0xFF
        val b = rgba[centerIdx + 2].toInt() and 0xFF
        expect(g > 180).toBe(true)
        expect(b > 100).toBe(true)

        offscreen.writeBackBufferRgba(rgba)
        offscreen.swapBuffers()
        expect(offscreen.swapCount).toEqual(1L)
        val presentedPx = offscreen.presentFrontImageBuffer().getPixel(width / 2, height / 2)
        expect(presentedPx.r).toEqual(r)
        expect(presentedPx.g).toEqual(g)
        expect(presentedPx.b).toEqual(b)

        // Exercise OffscreenCanvas3D fragment depth testing, resize, renderOpenGlEsPass / renderVulkanPass, dispose
        val offscreenGl = OffscreenCanvas3D(width = 32, height = 32, preferVulkan = false)
        offscreenGl.renderOpenGlEsPass(
            clearColor = RgbaColor(10, 20, 30, 255),
            autoSwap = true
        ) { ctx ->
            ctx.clearColor(0.5f, 0.25f, 0.75f, 1f)
            ctx.clear(setOf(GLClearBuffer.COLOR))
        }
        expect(offscreenGl.swapCount).toEqual(1L)
        expect(offscreenGl.writeDepthTestedFragment(4, 4, 0.8f, RgbaColor(200, 10, 10, 255))).toBe(true)
        expect(offscreenGl.writeDepthTestedFragment(4, 4, 0.9f, RgbaColor(10, 200, 10, 255))).toBe(false)
        expect(offscreenGl.writeDepthTestedFragment(4, 4, 0.2f, RgbaColor(10, 10, 200, 255))).toBe(true)
        expect(offscreenGl.writeDepthTestedFragment(-1, 0, 0.1f, RgbaColor.WHITE)).toBe(false)
        offscreenGl.resize(48, 48)
        expect(offscreenGl.width).toEqual(48)
        expect(offscreenGl.height).toEqual(48)
        expect(offscreenGl.toImageBuffer().width).toEqual(48)
        offscreenGl.dispose()

        offscreen.dispose()
    }

    it("testCanvas3DRegistryCacheAndClearSupportCache", timeoutMs = 15_000L) {
        var detectorCalls = 0
        Canvas3DRegistry.registerProvider(
            supportDetector = { b ->
                detectorCalls++
                GpuBackendSupport(backend = b, hardwareAvailable = true, softwareAvailable = true)
            },
            canvas3DFactory = { _, _ -> throw UnsupportedOperationException("not realized in unit test") }
        )
        expect(Canvas3DRegistry.hasProvider()).toBe(true)
        Canvas3DRegistry.detectSupport(GpuBackendType.VULKAN)
        Canvas3DRegistry.detectSupport(GpuBackendType.VULKAN)
        expect(detectorCalls).toEqual(1)
        Canvas3DRegistry.clearSupportCache()
        Canvas3DRegistry.detectSupport(GpuBackendType.VULKAN)
        expect(detectorCalls).toEqual(2)
    }

    it("exercisesCanvas3DExtensionHelpersOffscreenVulkanAndViewportProviders", timeoutMs = 15_000L) {
        Canvas3DRegistry.overrideAllSupportForTesting(
            hardwareAvailable = true,
            softwareAvailable = true
        )

        val sheet = Canvas3DExtension.ensureStyleSheetRegistered()
        expect(sheet === Canvas3DExtension.defaultStyleSheet()).toBe(true)

        // Direct GL/VK context factories + OffscreenCanvas3D Vulkan pass & readback helpers
        val directGl = Canvas3DExtension.createGLContext(width = 32, height = 32, acceleration = GpuAcceleration.SOFTWARE)
        val directVk = Canvas3DExtension.createVKContext(width = 32, height = 32, acceleration = GpuAcceleration.SOFTWARE)
        expect(directGl.contextInfo.acceleration).toEqual(GpuAcceleration.SOFTWARE)
        expect(directVk.contextInfo.acceleration).toEqual(GpuAcceleration.SOFTWARE)

        val offVk = Canvas3DExtension.createOffscreenCanvas3D(width = 24, height = 24, preferVulkan = true)
        expect(offVk.backendDescription.isNotEmpty()).toBe(true)
        offVk.renderVulkanPass(clearColor = RgbaColor(12, 24, 36, 255), autoSwap = true) { vk ->
            vk.setViewport(0f, 0f, 24f, 24f)
            vk.setScissor(0, 0, 24, 24)
        }
        expect(offVk.presentFrontBufferRgba().size).toEqual(24 * 24 * 4)
        expect(offVk.presentFrontBufferBgra().size).toEqual(24 * 24 * 4)
        val uploadedGpuTex = offVk.uploadTexture(ImageBuffer(4, 4, PixelFormat.RGBA_8888, bytes = ByteArray(64) { -1 }))
        expect(uploadedGpuTex.width).toEqual(4)
        offVk.resize(24, 24) // no-op branch
        offVk.resize(32, 20)
        expect(offVk.width).toEqual(32)
        expect(offVk.height).toEqual(20)
        offVk.dispose()

        // Canvas3D listeners, texture upload, and ViewportSurfaceProvider / IntrinsicSizeProvider sync
        val glCanvas = Canvas3D(
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.SOFTWARE_ONLY,
            width = 48,
            height = 36
        )
        var createdW = 0
        glCanvas.onSurfaceCreated = { _, w, _ -> createdW = w }
        expect(createdW).toEqual(48)
        glCanvas.onSurfaceResized = { _, _, _ -> }
        val uploadedTex = glCanvas.uploadImageBufferTexture(ImageBuffer(4, 4, PixelFormat.RGBA_8888, bytes = ByteArray(64) { -1 }))
        expect(uploadedTex.id > 0).toBe(true)
        expect(glCanvas.uploadGpuTexture(ImageBuffer(2, 2, PixelFormat.RGBA_8888, bytes = ByteArray(16) { -1 })).width).toEqual(2)

        val glViewport: ViewportSurfaceProvider = glCanvas
        val glIntrinsic: IntrinsicSizeProvider = glCanvas
        expect(glViewport.viewportExcludesScrollbars).toBe(false)
        expect(glIntrinsic.intrinsicWidth).toEqual(48)
        expect(glIntrinsic.intrinsicHeight).toEqual(36)
        val resizeEvents = mutableListOf<Pair<Int, Int>>()
        val sub = glViewport.addViewportSizeListener { w, h -> resizeEvents.add(w to h) }
        glCanvas.syncSurfaceSize(80, 60)
        expect(glViewport.viewportWidth).toEqual(80)
        expect(glViewport.viewportHeight).toEqual(60)
        expect(resizeEvents).toEqual(listOf(80 to 60))
        sub.dispose()
        glCanvas.syncSurfaceSize(100, 70)
        expect(resizeEvents.size).toEqual(1)

        val scrollCanvas = ScrollCanvas3D(viewportWidth = 100, viewportHeight = 80, contentWidth = 400, contentHeight = 300)
        val scrollViewport: ViewportSurfaceProvider = scrollCanvas
        val scrollIntrinsic: IntrinsicSizeProvider = scrollCanvas
        expect(scrollViewport.viewportExcludesScrollbars).toBe(true)
        expect(scrollIntrinsic.intrinsicWidth).toEqual(100)
        expect(scrollIntrinsic.intrinsicHeight).toEqual(80)
        scrollCanvas.setContentSize(500, 350)
        scrollCanvas.setViewportSize(120, 90)
        expect(scrollViewport.viewportWidth).toEqual(120)
        expect(scrollViewport.viewportHeight).toEqual(90)
        scrollCanvas.scrollTo(15, 25)
        scrollCanvas.scrollBy(5, 5)
        expect(scrollCanvas.scrollX).toEqual(20)
        expect(scrollCanvas.scrollY).toEqual(30)
        scrollCanvas.dispose()
    }
}
