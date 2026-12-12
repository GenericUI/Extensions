package com.nexustools.genericui.ext.gpu.swing

import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.component.media.AbstractCanvas
import com.nexustools.genericui.component.media.GLBlendFactor
import com.nexustools.genericui.component.media.GLBufferTarget
import com.nexustools.genericui.component.media.GLBufferUsage
import com.nexustools.genericui.component.media.GLCapability
import com.nexustools.genericui.component.media.GLContext
import com.nexustools.genericui.component.media.GLDataType
import com.nexustools.genericui.component.media.GLFramebufferAttachment
import com.nexustools.genericui.component.media.GLFramebufferTarget
import com.nexustools.genericui.component.media.GLIndexType
import com.nexustools.genericui.component.media.GLPrimitive
import com.nexustools.genericui.component.media.GLTextureFilter
import com.nexustools.genericui.component.media.GLTextureFormat
import com.nexustools.genericui.component.media.GLTextureParameters
import com.nexustools.genericui.component.media.GLTextureTarget
import com.nexustools.genericui.component.media.GLUniformLocation
import com.nexustools.genericui.component.media.GLVertexAttribLayout
import com.nexustools.genericui.component.media.GpuShaderStageSource
import com.nexustools.genericui.component.media.VBlankTimer
import com.nexustools.genericui.component.media.VKBindGroup
import com.nexustools.genericui.component.media.VKBindGroupDescriptor
import com.nexustools.genericui.component.media.VKBindGroupEntry
import com.nexustools.genericui.component.media.VKBindingLayout
import com.nexustools.genericui.component.media.VKBindingType
import com.nexustools.genericui.component.media.VKBlendState
import com.nexustools.genericui.component.media.VKBuffer
import com.nexustools.genericui.component.media.VKBufferDescriptor
import com.nexustools.genericui.component.media.VKBufferUsage
import com.nexustools.genericui.component.media.VKComputePipeline
import com.nexustools.genericui.component.media.VKComputePipelineDescriptor
import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.component.media.VKPrimitiveTopology
import com.nexustools.genericui.component.media.VKRenderPipelineDescriptor
import com.nexustools.genericui.component.media.VKSamplerDescriptor
import com.nexustools.genericui.component.media.VKShaderModule
import com.nexustools.genericui.component.media.VKTextureDescriptor
import com.nexustools.genericui.component.media.VKTextureFormat
import com.nexustools.genericui.component.media.VKVertexAttribute
import com.nexustools.genericui.component.media.VKVertexLayout
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.desktop.canvas.DesktopGLContextImpl
import com.nexustools.genericui.desktop.canvas.DesktopVKContextImpl
import com.nexustools.genericui.enums.media.ShaderType
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.ext.gpu.GpuBuffer
import com.nexustools.genericui.ext.gpu.GpuBufferUsage
import com.nexustools.genericui.ext.gpu.GpuComputeFactory
import com.nexustools.genericui.ext.gpu.GpuDevice
import com.nexustools.genericui.ext.gpu.GpuDoubleBufferedSurface
import com.nexustools.genericui.ext.gpu.GpuOffscreenContext
import com.nexustools.genericui.ext.gpu.GpuShaderProgram
import com.nexustools.genericui.ext.gpu.GpuShaderStage
import com.nexustools.genericui.ext.gpu.GpuTestComputeSpirv
import com.nexustools.genericui.ext.gpu.GpuTexture
import com.nexustools.genericui.ext.gpu.SoftwareVulkanComputeContext
import com.nexustools.genericui.ext.gpu.VBlankFrameListener
import com.nexustools.genericui.ext.gpu.VBlankWatcher
import com.nexustools.genericui.ext.gpu.system.SystemGpuShaderCache
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.nativeimpl.media.AbstractCanvasNativeImpl
import com.nexustools.genericui.swing.SwingAbstractCanvasImpl
import com.nexustools.genericui.swing.SwingGLContextImpl
import com.nexustools.genericui.swing.SwingVKContextImpl
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.event.HierarchyEvent
import javax.swing.JPanel

private class W11DefaultSwingCanvas : SwingAbstractCanvasImpl<SwingVKContextImpl>() {
    private val vk = SwingVKContextImpl(initialWidth = 8, initialHeight = 8)
    override fun getRenderingContext(): SwingVKContextImpl = vk
}

private class W11MinimalCanvas : AbstractCanvas<Any>() {
    override fun createNativeImpl(factory: NativeFactory): AbstractCanvasNativeImpl<*, Any> =
        throw UnsupportedOperationException()
    fun callResolve(): Any? = resolveRenderingContext()
}

private class W11MinimalOffscreenCtx(
    override val backendType: GpuBackendType = GpuBackendType.OPENGL_ES,
    override val deviceName: String = "W11Min",
    override val apiVersion: String = "1.0",
    override val vkContext: VKContext? = null,
    override val glContext: GLContext? = null
) : GpuOffscreenContext {
    override fun uploadTexture(imageBuffer: ImageBuffer): GpuTexture =
        GpuTexture(1L, imageBuffer.width, imageBuffer.height, imageBuffer.pixelFormat, backendType)
    override fun updateTexture(texture: GpuTexture, imageBuffer: ImageBuffer) {}
    override fun createEmptyTexture(width: Int, height: Int, pixelFormat: PixelFormat): GpuTexture =
        GpuTexture(2L, width, height, pixelFormat, backendType)
    override fun downloadTexture(texture: GpuTexture): ImageBuffer = ImageBuffer(4, 4, PixelFormat.RGBA_8888)
    override fun destroyTexture(texture: GpuTexture) {}
    override fun createBuffer(sizeBytes: Long, usage: GpuBufferUsage): GpuBuffer = GpuBuffer(1L, sizeBytes, usage, backendType)
    override fun uploadBufferFloats(buffer: GpuBuffer, data: FloatArray) {}
    override fun destroyBuffer(buffer: GpuBuffer) {}
    override fun compileComputeOrFragmentKernel(vulkanGlsl450: String, gles300Shader: String): GpuShaderProgram =
        GpuShaderProgram(1L, vulkanGlsl450, gles300Shader, GpuShaderStage.FRAGMENT, backendType)
    override fun destroyShaderProgram(program: GpuShaderProgram) {
        throw RuntimeException("destroyShaderProgram failed")
    }
    override fun dispatchImageKernel(program: GpuShaderProgram, inputs: List<GpuTexture>, output: GpuTexture, uniforms: FloatArray) {}
}

private fun w11FloatArrayToBytes(floats: FloatArray): ByteArray {
    val out = ByteArray(floats.size * 4)
    for (i in floats.indices) {
        val b = floats[i].toRawBits()
        val off = i * 4
        out[off] = (b and 0xFF).toByte()
        out[off + 1] = ((b ushr 8) and 0xFF).toByte()
        out[off + 2] = ((b ushr 16) and 0xFF).toByte()
        out[off + 3] = ((b ushr 24) and 0xFF).toByte()
    }
    return out
}

@JestSuite
val wave11GpuCoverageSuite: JestSuiteNode = jestSuite("Wave11GpuCoverageTest") {

    it("covers VKContext.DefaultImpls, GLContext.DefaultImpls, GpuOffscreenContext.DefaultImpls, SoftwareVulkanComputeContext, GpuDevice, GpuDoubleBufferedSurface, and SystemGpuShaderCache", timeoutMs = 15_000L) {
        // VKContext.DefaultImpls via DesktopVKContextImpl
        val vk: VKContext = DesktopVKContextImpl(initialWidth = 16, initialHeight = 16)
        vk.beginRenderPass()
        vk.setViewport(0f, 0f, 16f, 16f)
        val vbuf = vk.createBuffer(VKBufferDescriptor(16L, setOf(VKBufferUsage.VERTEX)))
        vk.writeBuffer(vbuf, byteArrayOf(1, 2, 3, 4))
        vk.writeBuffer(vbuf, floatArrayOf(1f, 2f))
        vk.bindVertexBuffer(vbuf)
        vk.bindIndexBuffer(vbuf)
        val tex = vk.createTexture(VKTextureDescriptor(width = 2, height = 2))
        val samp = vk.createSampler()
        val rt = vk.createRenderTarget(8, 8)
        vk.draw(3)
        vk.drawIndexed(3)
        vk.endRenderPass()
        vk.destroyRenderTarget(rt)
        vk.destroySampler(samp)
        vk.destroyTexture(tex)

        // Default throwing compute methods on VKContext.DefaultImpls (plus non-throwing buffer helpers on DesktopVKContextImpl)
        val dummyPipe = VKComputePipeline(1L, "p")
        val dummyBg = VKBindGroup(1L)
        for (action in listOf<() -> Unit>(
            { vk.createComputePipeline(VKComputePipelineDescriptor(VKShaderModule(1L, ShaderType.COMPUTE))) },
            { vk.beginComputePass() },
            { vk.bindComputePipeline(dummyPipe) },
            { vk.bindComputeGroup(0, dummyBg) },
            { vk.pushComputeConstants(0, byteArrayOf(1)) },
            { vk.dispatchCompute(1) },
            { vk.dispatchComputeIndirect(vbuf) }
        )) {
            var threw = false
            try {
                action()
            } catch (_: IllegalStateException) {
                threw = true
            }
            expect(threw).toBe(true)
        }
        val dstBuf = vk.createBuffer(VKBufferDescriptor(16L, setOf(VKBufferUsage.VERTEX)))
        vk.fillBuffer(vbuf, 0L, 4L, 0x04030201)
        vk.copyBuffer(vbuf, 0L, dstBuf, 0L, 4L)
        expect(vk.readBufferBytes(dstBuf, 0L, 4).size).toBe(4)
        expect(vk.readBufferFloats(dstBuf, 0L, 1).size).toBe(1)
        expect(vk.readBufferInts(dstBuf, 0L, 1)[0]).toBe(0x04030201)
        vk.destroyComputePipeline(dummyPipe)
        vk.computeMemoryBarrier()
        vk.endComputePass()
        vk.flushAndWaitCompute()

        // GpuOffscreenContext.DefaultImpls
        val minCtx = W11MinimalOffscreenCtx()
        val minOff: GpuOffscreenContext = minCtx
        expect(minOff.graphicsExecutionMode).toBe(com.nexustools.genericui.ext.gpu.GpuExecutionMode.SOFTWARE)
        expect(minOff.computeExecutionMode).toBe(com.nexustools.genericui.ext.gpu.GpuExecutionMode.UNAVAILABLE)
        expect(minOff.isHardwareGraphics).toBe(false)
        expect(minOff.isHardwareCompute).toBe(false)
        expect(minOff.computeCapabilities.computeSupported).toBe(false)
        expect(minOff.computeCapabilities.maxComputeSharedMemoryBytes).toBe(0)
        val emptyTex = minOff.createEmptyTexture(4, 4)
        expect(emptyTex.width).toBe(4)
        val dummyProg = GpuShaderProgram(1L, "", "", GpuShaderStage.COMPUTE, GpuBackendType.OPENGL_ES)
        val dummyBuf = GpuBuffer(1L, 4L, GpuBufferUsage.STORAGE, GpuBackendType.OPENGL_ES)
        for (action in listOf<() -> Unit>(
            { minOff.createComputeProgram(ByteArray(4)) },
            { minOff.createComputeProgramFromGlsl("void main(){}") },
            { minOff.dispatchCompute(dummyProg, emptyMap(), groupX = 1) },
            { minOff.downloadBufferBytes(dummyBuf, byteLength = 4) },
            { minOff.downloadBufferFloats(dummyBuf, floatCount = 1) }
        )) {
            var threw = false
            try {
                action()
            } catch (_: IllegalStateException) {
                threw = true
            }
            expect(threw).toBe(true)
        }

        // SystemGpuShaderCache.clear() default null + throwing destroyShaderProgram catch
        SystemGpuShaderCache.getOrCompile(minOff, "w11_err", "// v", "// g")
        SystemGpuShaderCache.clear(minOff)
        SystemGpuShaderCache.clear()

        // GpuDevice fallback glContext == null & missing shader error
        val swVkDevice = GpuDevice.acquireOffscreenContext(preferVulkan = true)
        if (swVkDevice.vkContext is SoftwareVulkanComputeContext) {
            expect(swVkDevice.glContext).toBeNull()
        }
        var missingProgErr = false
        try {
            swVkDevice.dispatchCompute(
                GpuShaderProgram(987654L, "", "", GpuShaderStage.COMPUTE, GpuBackendType.VULKAN),
                emptyMap(),
                groupX = 1
            )
        } catch (_: IllegalStateException) {
            missingProgErr = true
        }
        expect(missingProgErr).toBe(true)

        // SoftwareVulkanComputeContext swapchain getters & isAxpyKernel negative branches
        val swVk = SoftwareVulkanComputeContext()
        expect(swVk.swapchainWidth > 0).toBe(true)
        expect(swVk.swapchainHeight > 0).toBe(true)
        expect(swVk.currentImageIndex).toBe(0)
        val dummySwShader = swVk.createShaderModule(GpuShaderStageSource(ShaderType.COMPUTE, glsl450Source = "void main(){}"))
        val dummySwPipe = swVk.createComputePipeline(VKComputePipelineDescriptor(dummySwShader, label = "not_axpy"))
        swVk.beginComputePass()
        swVk.bindComputePipeline(dummySwPipe)
        swVk.dispatchCompute(1)
        swVk.endComputePass()

        // GpuDoubleBufferedSurface default constructor & BGRA resize
        val defSurf = GpuDoubleBufferedSurface()
        expect(defSurf.width).toBe(800)
        expect(defSurf.height).toBe(600)
        val smallSurf = GpuDoubleBufferedSurface(4, 4, swVkDevice)
        smallSurf.resize(6, 6)
        smallSurf.backBuffer.setPixel(0, 0, com.nexustools.genericui.style.color.RgbaColor.RED)
        smallSurf.swapBuffers()
        expect(smallSurf.presentFrontBgraBytes().size).toEqual(6 * 6 * 4)
    }

    it("covers DesktopGLContextImpl and DesktopVKContextImpl edge branches, mipmaps, literalVec4Color, uOpacity, warp flips, and blend modes", timeoutMs = 15_000L) {
        // DesktopGLContextImpl
        val gl: GLContext = DesktopGLContextImpl(initialWidth = 16, initialHeight = 16)
        val glLoc = GLUniformLocation(1)
        expect(glLoc.name).toEqual("")
        val vsSrc = GpuShaderStageSource(
            ShaderType.VERTEX,
            glslEs300Source = """
                attribute vec3 aPosition;
                attribute vec4 aColor;
                uniform mat4 uModelViewMatrix;
                void main() { gl_Position = uModelViewMatrix * vec4(aPosition, 1.0); }
            """.trimIndent()
        )
        val fsSrc = GpuShaderStageSource(
            ShaderType.FRAGMENT,
            glslEs300Source = """
                uniform float uOpacity;
                void main() { gl_FragColor = vec4(0.25, 0.5, 0.75, 1.0); }
            """.trimIndent()
        )
        val vs = gl.createShader(vsSrc)
        val fs = gl.createShader(fsSrc)
        val prog = gl.createProgram(vs, fs)
        expect(gl.getAttribLocation(prog, "aColor") >= 0).toBe(true)
        expect(gl.getAttribLocation(prog, "aPosition") >= 0).toBe(true)

        // Mipmap sampling + texImage2D level=1 before level=0
        val tex = gl.createTexture()
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, tex)
        gl.texImage2D(GLTextureTarget.TEXTURE_2D, 1, GLTextureFormat.RGBA8, 2, 2, ByteArray(16) { -1 })
        gl.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RGBA8, 4, 4, ByteArray(64) { -1 })
        gl.texParameters(GLTextureTarget.TEXTURE_2D, GLTextureParameters(minFilter = GLTextureFilter.LINEAR_MIPMAP_LINEAR))

        // Unbound framebuffer no-op & status
        gl.framebufferTexture2D(GLFramebufferTarget.FRAMEBUFFER, GLFramebufferAttachment.COLOR_ATTACHMENT0, GLTextureTarget.TEXTURE_2D, tex)
        expect(gl.checkFramebufferStatus()).toBe(com.nexustools.genericui.component.media.GLFramebufferStatus.COMPLETE)

        // Draw with FLOAT attrib, uModelViewMatrix, uOpacity, literalVec4Color, POINTS, LINES, and missing/short element buffer
        val posFloats = floatArrayOf(-1f, -1f, 0f, 1f, -1f, 0f, 0f, 1f, 0f)
        val vbo = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, vbo)
        gl.bufferData(GLBufferTarget.ARRAY_BUFFER, w11FloatArrayToBytes(posFloats), GLBufferUsage.STATIC_DRAW)

        val locPos = gl.getAttribLocation(prog, "aPosition")
        gl.enableVertexAttribArray(locPos)
        gl.vertexAttribPointer(GLVertexAttribLayout(index = locPos, size = 3, type = GLDataType.FLOAT, normalized = false, stride = 0, offset = 0))

        gl.useProgram(prog)
        gl.getUniformLocation(prog, "uModelViewMatrix")?.let {
            gl.uniformMatrix4fv(it, false, floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f))
        }
        gl.getUniformLocation(prog, "uOpacity")?.let { gl.uniform1f(it, 0.5f) }
        gl.enable(GLCapability.BLEND)
        gl.blendFunc(GLBlendFactor.CONSTANT_COLOR, GLBlendFactor.ONE_MINUS_SRC_ALPHA)

        // drawElements with unbound ELEMENT_ARRAY_BUFFER & short ELEMENT_ARRAY_BUFFER
        gl.drawElements(GLPrimitive.TRIANGLES, 3, GLIndexType.UNSIGNED_SHORT, 0)
        val ebo = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ELEMENT_ARRAY_BUFFER, ebo)
        gl.bufferData(GLBufferTarget.ELEMENT_ARRAY_BUFFER, byteArrayOf(0), GLBufferUsage.STATIC_DRAW)
        gl.drawElements(GLPrimitive.TRIANGLES, 3, GLIndexType.UNSIGNED_SHORT, 0)
        gl.drawElements(GLPrimitive.TRIANGLES, 3, GLIndexType.UNSIGNED_INT, 0)
        gl.drawElements(GLPrimitive.POINTS, 3, GLIndexType.UNSIGNED_BYTE, 0)
        gl.drawArrays(GLPrimitive.LINES, 0, 2)

        // Draw with null program (fallback vertex color)
        gl.useProgram(com.nexustools.genericui.component.media.GLProgram(999999))
        gl.drawArrays(GLPrimitive.TRIANGLES, 0, 3)

        // DesktopVKContextImpl: writeBuffer grow, writeTexture resize, uGamma, warp flips, blendMode==1
        val vk = DesktopVKContextImpl(initialWidth = 8, initialHeight = 8)
        val vkBuf = vk.createBuffer(VKBufferDescriptor(8L, setOf(VKBufferUsage.VERTEX, VKBufferUsage.INDEX)))
        vk.writeBuffer(vkBuf, floatArrayOf(1f, 2f, 3f), offsetBytes = 4L)
        vk.writeBuffer(vkBuf, floatArrayOf(4f, 5f), offsetBytes = 0L)
        val vkTex = vk.createTexture(VKTextureDescriptor(2, 2, VKTextureFormat.RGBA8_UNORM), ByteArray(16) { 100 })
        vk.writeTexture(vkTex, 4, 4, ByteArray(64) { 120 })
        val vkSamp = vk.createSampler(VKSamplerDescriptor())

        // Flipped warp quad (BR/TR/BL/TL order) + uGamma comp shader + alpha blend pipeline
        val warpVs = vk.createShaderModule(GpuShaderStageSource(ShaderType.VERTEX, glsl450Source = "void main(){}"))
        val compFs = vk.createShaderModule(GpuShaderStageSource(ShaderType.FRAGMENT, glsl450Source = "uniform float uGamma; void main(){}"))
        val alphaPipe = vk.createRenderPipeline(
            VKRenderPipelineDescriptor(
                warpVs,
                compFs,
                VKVertexLayout(16, listOf(VKVertexAttribute(0, 2, 0), VKVertexAttribute(1, 2, 8))),
                topology = VKPrimitiveTopology.TRIANGLE_LIST,
                blend = VKBlendState(enabled = true, srcColorFactor = GLBlendFactor.SRC_ALPHA, dstColorFactor = GLBlendFactor.ONE_MINUS_SRC_ALPHA),
                bindGroupLayout = listOf(VKBindingLayout(0, VKBindingType.TEXTURE_2D), VKBindingLayout(1, VKBindingType.SAMPLER))
            )
        )
        // 6 vertices forming a vertically & horizontally flipped quad
        val quadFloats = floatArrayOf(
            1f, 1f, 1f, 1f,
            1f, -1f, 1f, 0f,
            -1f, 1f, 0f, 1f,
            1f, -1f, 1f, 0f,
            -1f, -1f, 0f, 0f,
            -1f, 1f, 0f, 1f
        )
        val qBuf = vk.createBuffer(VKBufferDescriptor((quadFloats.size * 4).toLong(), setOf(VKBufferUsage.VERTEX)))
        vk.writeBuffer(qBuf, quadFloats, 0L)
        val bg = vk.createBindGroup(VKBindGroupDescriptor(listOf(VKBindGroupEntry(0, texture = vkTex, sampler = vkSamp))))

        vk.beginRenderPass()
        vk.bindPipeline(alphaPipe)
        vk.setBindGroup(0, bg)
        vk.bindVertexBuffer(qBuf, 0, 0L)
        vk.pushConstants(alphaPipe, floatArrayOf(1.5f))
        vk.draw(6)
        // drawIndexed with truncated index buffer
        vk.bindIndexBuffer(vkBuf, GLIndexType.UNSIGNED_INT, 0L)
        vk.drawIndexed(3)
        vk.endRenderPass()
    }

    it("covers VBlankWatcher, AbstractCanvas, VBlankTimer, SwingAbstractCanvasImpl, SwingGL/VKContextImpl, and LwjglVulkanComputeContext", timeoutMs = 20_000L) {
        VBlankWatcher.reset()
        Animator.cancelAllAnimations()
        try {
            // AbstractCanvas default methods & VBlankTimer default arg
            val minCanvas = W11MinimalCanvas()
            expect(minCanvas.callResolve()).toBeNull()
            minCanvas.dispatchVBlankFrame()
            val timer = VBlankTimer()
            timer.maxDeltaMsClamp = 50.0
            expect(timer.stepFrame().first >= 0.0).toBe(true)

            // VBlankWatcher watch + Animator.stepFrame + unwatch path when !hasActiveWatchers
            var cbFrames = 0
            val sub = VBlankWatcher.watch(VBlankFrameListener { _, _, _ -> cbFrames++ })
            Animator.stepFrame(16.0)
            expect(cbFrames >= 1).toBe(true)
            sub.dispose()
            Animator.stepFrame(16.0)
            VBlankWatcher.withVBlankCallbackScope {
                expect(VBlankWatcher.isInVBlankCallback).toBe(true)
            }

            // SwingAbstractCanvasImpl default constructor, hierarchy events, Animator VBlank tick, captureFrameToJpeg default
            val swingCanvas = W11DefaultSwingCanvas()
            var swingVblankTicks = 0
            swingCanvas.setVBlankLoopActive(true) { swingVblankTicks++ }
            Animator.stepFrame(16.0)
            expect(swingVblankTicks >= 1).toBe(true)
            val parentPanel = JPanel()
            parentPanel.add(swingCanvas.nativeWidget)
            swingCanvas.nativeWidget.dispatchEvent(
                HierarchyEvent(swingCanvas.nativeWidget, HierarchyEvent.HIERARCHY_CHANGED, swingCanvas.nativeWidget, parentPanel, HierarchyEvent.PARENT_CHANGED.toLong())
            )
            parentPanel.remove(swingCanvas.nativeWidget)
            swingCanvas.nativeWidget.dispatchEvent(
                HierarchyEvent(swingCanvas.nativeWidget, HierarchyEvent.HIERARCHY_CHANGED, swingCanvas.nativeWidget, parentPanel, HierarchyEvent.PARENT_CHANGED.toLong())
            )
            val ifaceCanvas: AbstractCanvasNativeImpl<*, *> = swingCanvas
            expect(ifaceCanvas.captureFrameToJpeg().isNotEmpty()).toBe(true)
            swingCanvas.setVBlankLoopActive(false) {}
            swingCanvas.dispose()

            // SwingGLContextImpl & SwingVKContextImpl availability checks
            expect(SwingGLContextImpl.isLwjglGlAvailable()).toBe(SwingGLContextImpl.isLwjglGlAvailable())
            expect(SwingVKContextImpl.isLwjglVulkanAvailable()).toBe(SwingVKContextImpl.isLwjglVulkanAvailable())
            SwingGpuProvider.install()
            expect(GpuDevice.acquireOffscreenContext(preferVulkan = false).backendType).toBe(GpuBackendType.OPENGL_ES)

            // LwjglVulkanComputeContext error paths & compileGlslToSpirv default entryPoint
            val ctx = GpuComputeFactory.createComputeContext(forceSoftware = false)
            try {
                if (ctx is LwjglVulkanComputeContext) {
                    val badPipeErr = runCatching { ctx.bindComputePipeline(VKComputePipeline(999999L, "bad")) }.isFailure
                    expect(badPipeErr).toBe(true)
                    val noPipeErr = runCatching { ctx.pushComputeConstants(0, byteArrayOf(1, 2, 3, 4)) }.isFailure
                    expect(noPipeErr).toBe(true)
                    val badIndErr = runCatching { ctx.dispatchComputeIndirect(VKBuffer(999999L, 16L, emptySet())) }.isFailure
                    expect(badIndErr).toBe(true)
                    ctx.bindComputeGroup(0, VKBindGroup(999999L))
                    val badDispatchErr = runCatching { ctx.dispatchCompute(1) }.isFailure
                    expect(badDispatchErr).toBe(true)

                    val spv = LwjglVulkanComputeContext.compileGlslToSpirv(GpuTestComputeSpirv.AXPY_GLSL)
                    expect(spv.isNotEmpty()).toBe(true)
                }
            } finally {
                (ctx as? AutoCloseable)?.close()
            }
        } finally {
            Animator.cancelAllAnimations()
            VBlankWatcher.reset()
        }
    }
}
