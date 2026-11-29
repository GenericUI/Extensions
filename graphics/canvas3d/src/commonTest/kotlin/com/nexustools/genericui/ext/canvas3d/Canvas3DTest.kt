package com.nexustools.genericui.ext.canvas3d

import com.nexustools.genericui.component.media.Canvas3D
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
import com.nexustools.genericui.desktop.canvas.DesktopGLContextImpl
import com.nexustools.genericui.desktop.canvas.DesktopVKContextImpl
import com.nexustools.genericui.enums.media.ShaderType
import com.nexustools.genericui.ext.gpu.GpuAcceleration
import com.nexustools.genericui.ext.gpu.GpuAccelerationPolicy
import com.nexustools.genericui.ext.gpu.GpuBackendSupport
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val canvas3DSuite: JestSuiteNode = jestSuite("Canvas3DTest") {
    afterEach {

        Canvas3DRegistry.resetForTesting()

    }


    it("testFailFastWhenNoProviderRegistered") {

        Canvas3DRegistry.resetForTesting()
        var caughtFailure1: Throwable? = null
        try {
            Canvas3D.detectSupport(GpuBackendType.VULKAN)
        } catch (t: Throwable) {
            caughtFailure1 = t
        }
        expect(caughtFailure1 is IllegalStateException).toBe(true)
        var caughtFailure2: Throwable? = null
        try {
            Canvas3D(backend = GpuBackendType.VULKAN)
        } catch (t: Throwable) {
            caughtFailure2 = t
        }
        expect(caughtFailure2 is IllegalStateException).toBe(true)

    }


    it("testDetectSupportAndHardwareOnlyPolicyRejectsSoftwareOnly") {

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
        var caughtFailure3: Throwable? = null
        try {
            Canvas3D(
                backend = GpuBackendType.VULKAN,
                acceleration = GpuAccelerationPolicy.HARDWARE_ONLY
            )
        } catch (t: Throwable) {
            caughtFailure3 = t
        }
        expect(caughtFailure3 is UnsupportedOperationException).toBe(true)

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
        var caughtFailure4: Throwable? = null
        try {
            Canvas3D(
                backend = GpuBackendType.OPENGL_ES,
                acceleration = GpuAccelerationPolicy.SOFTWARE_ONLY
            )
        } catch (t: Throwable) {
            caughtFailure4 = t
        }
        expect(caughtFailure4 is UnsupportedOperationException).toBe(true)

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


    it("testDesktopGLContextImplRendersNonBlackPixelsAndPresentsThroughOffscreenCanvas3D") {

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


    it("testDesktopVKContextImplRendersNonBlackPixelsAndPresentsThroughOffscreenCanvas3D") {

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

    }
}
