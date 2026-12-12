package com.nexustools.genericui.ext.gpu

import com.nexustools.genericui.component.media.GLBackendKind
import com.nexustools.genericui.component.media.GLBlendEquation
import com.nexustools.genericui.component.media.GLBlendFactor
import com.nexustools.genericui.component.media.GLBuffer
import com.nexustools.genericui.component.media.GLBufferTarget
import com.nexustools.genericui.component.media.GLBufferUsage
import com.nexustools.genericui.component.media.GLCapability
import com.nexustools.genericui.component.media.GLClearBuffer
import com.nexustools.genericui.component.media.GLCompareFunction
import com.nexustools.genericui.component.media.GLCompileStatus
import com.nexustools.genericui.component.media.GLContext
import com.nexustools.genericui.component.media.GLContextInfo
import com.nexustools.genericui.component.media.GLDataType
import com.nexustools.genericui.component.media.GLFaceSide
import com.nexustools.genericui.component.media.GLFramebuffer
import com.nexustools.genericui.component.media.GLFramebufferAttachment
import com.nexustools.genericui.component.media.GLFramebufferStatus
import com.nexustools.genericui.component.media.GLFramebufferTarget
import com.nexustools.genericui.component.media.GLIndexType
import com.nexustools.genericui.component.media.GLPrimitive
import com.nexustools.genericui.component.media.GLProgram
import com.nexustools.genericui.component.media.GLReadFormat
import com.nexustools.genericui.component.media.GLShader
import com.nexustools.genericui.component.media.GLTexture
import com.nexustools.genericui.component.media.GLTextureFormat
import com.nexustools.genericui.component.media.GLTextureParameters
import com.nexustools.genericui.component.media.GLTextureTarget
import com.nexustools.genericui.component.media.GLTextureWrap
import com.nexustools.genericui.component.media.GLUniformLocation
import com.nexustools.genericui.component.media.GLVertexAttribLayout
import com.nexustools.genericui.component.media.GLWinding
import com.nexustools.genericui.component.media.GpuShaderStageSource
import com.nexustools.genericui.component.media.VKBackendKind
import com.nexustools.genericui.component.media.VKBindGroup
import com.nexustools.genericui.component.media.VKBindGroupDescriptor
import com.nexustools.genericui.component.media.VKBuffer
import com.nexustools.genericui.component.media.VKBufferDescriptor
import com.nexustools.genericui.component.media.VKBufferUsage
import com.nexustools.genericui.component.media.VKComputePipeline
import com.nexustools.genericui.component.media.VKComputePipelineDescriptor
import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.component.media.VKContextInfo
import com.nexustools.genericui.component.media.VKPipeline
import com.nexustools.genericui.component.media.VKRenderPassDescriptor
import com.nexustools.genericui.component.media.VKRenderPipelineDescriptor
import com.nexustools.genericui.component.media.VKRenderTarget
import com.nexustools.genericui.component.media.VKSampler
import com.nexustools.genericui.component.media.VKSamplerDescriptor
import com.nexustools.genericui.component.media.VKShaderModule
import com.nexustools.genericui.component.media.VKTexture
import com.nexustools.genericui.component.media.VKTextureDescriptor
import com.nexustools.genericui.component.media.VKTextureFormat
import com.nexustools.genericui.desktop.canvas.DesktopGLContextImpl
import com.nexustools.genericui.enums.media.ShaderType
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private open class W3MinimalVkContext : VKContext {
    override val contextInfo: VKContextInfo = VKContextInfo(VKBackendKind.VULKAN_NATIVE)
    override val swapchainWidth: Int = 1
    override val swapchainHeight: Int = 1
    override val currentImageIndex: Int = 0
    override fun beginRenderPass(descriptor: VKRenderPassDescriptor) {}
    override fun endRenderPass() {}
    override fun setViewport(x: Float, y: Float, width: Float, height: Float, minDepth: Float, maxDepth: Float) {}
    override fun setScissor(x: Int, y: Int, width: Int, height: Int) {}
    override fun createShaderModule(source: GpuShaderStageSource): VKShaderModule = VKShaderModule(1L, source.stage)
    override fun destroyShaderModule(module: VKShaderModule) {}
    override fun createRenderPipeline(descriptor: VKRenderPipelineDescriptor): VKPipeline = VKPipeline(1L)
    override fun bindPipeline(pipeline: VKPipeline) {}
    override fun destroyPipeline(pipeline: VKPipeline) {}
    override fun createBuffer(descriptor: VKBufferDescriptor): VKBuffer = VKBuffer(1L, descriptor.sizeBytes, descriptor.usage)
    override fun writeBuffer(buffer: VKBuffer, data: ByteArray, offsetBytes: Long) {}
    override fun writeBuffer(buffer: VKBuffer, data: FloatArray, offsetBytes: Long) {}
    override fun destroyBuffer(buffer: VKBuffer) {}
    override fun createTexture(descriptor: VKTextureDescriptor, initialRgbaBytes: ByteArray?): VKTexture =
        VKTexture(1L, descriptor.width, descriptor.height, descriptor.format)
    override fun writeTexture(texture: VKTexture, width: Int, height: Int, rgbaBytes: ByteArray) {}
    override fun destroyTexture(texture: VKTexture) {}
    override fun createSampler(descriptor: VKSamplerDescriptor): VKSampler = VKSampler(1L)
    override fun destroySampler(sampler: VKSampler) {}
    override fun createRenderTarget(width: Int, height: Int, format: VKTextureFormat): VKRenderTarget =
        VKRenderTarget(1L, width, height, VKTexture(1L, width, height, format))
    override fun destroyRenderTarget(target: VKRenderTarget) {}
    override fun createBindGroup(descriptor: VKBindGroupDescriptor): VKBindGroup = VKBindGroup(1L)
    override fun setBindGroup(index: Int, bindGroup: VKBindGroup) {}
    override fun destroyBindGroup(bindGroup: VKBindGroup) {}
    override fun bindVertexBuffer(buffer: VKBuffer, binding: Int, offsetBytes: Long) {}
    override fun bindIndexBuffer(buffer: VKBuffer, indexType: GLIndexType, offsetBytes: Long) {}
    override fun pushConstants(pipeline: VKPipeline, values: FloatArray) {}
    override fun draw(vertexCount: Int, instanceCount: Int, firstVertex: Int, firstInstance: Int) {}
    override fun drawIndexed(indexCount: Int, instanceCount: Int, firstIndex: Int, vertexOffset: Int, firstInstance: Int) {}
    override fun readPixels(x: Int, y: Int, width: Int, height: Int): ByteArray = ByteArray(4)
    override fun waitIdle() {}
}

private class W3ReadableVkContext : W3MinimalVkContext() {
    override fun readBufferBytes(buffer: VKBuffer, offsetBytes: Long, byteLength: Int): ByteArray = ByteArray(byteLength)
}

private class W3MinimalGlContext : GLContext {
    override val contextInfo: GLContextInfo = GLContextInfo(
        backend = GLBackendKind.LWJGL_EGL,
        acceleration = GpuAcceleration.SOFTWARE
    )
    override fun clearColor(r: Float, g: Float, b: Float, a: Float) {}
    override fun clearDepth(depth: Float) {}
    override fun clearStencil(stencil: Int) {}
    override fun clear(buffers: Set<GLClearBuffer>) {}
    override fun viewport(x: Int, y: Int, width: Int, height: Int) {}
    override fun scissor(x: Int, y: Int, width: Int, height: Int) {}
    override fun enable(capability: GLCapability) {}
    override fun disable(capability: GLCapability) {}
    override fun blendFunc(sfactor: GLBlendFactor, dfactor: GLBlendFactor) {}
    override fun blendFuncSeparate(srcRGB: GLBlendFactor, dstRGB: GLBlendFactor, srcAlpha: GLBlendFactor, dstAlpha: GLBlendFactor) {}
    override fun blendEquation(mode: GLBlendEquation) {}
    override fun depthFunc(func: GLCompareFunction) {}
    override fun depthMask(flag: Boolean) {}
    override fun cullFace(mode: GLFaceSide) {}
    override fun frontFace(mode: GLWinding) {}
    override fun createShader(type: ShaderType, source: String): GLShader = GLShader(1, type, GLCompileStatus(true))
    override fun deleteShader(shader: GLShader) {}
    override fun createProgram(vertexShader: GLShader, fragmentShader: GLShader): GLProgram = GLProgram(1, GLCompileStatus(true))
    override fun useProgram(program: GLProgram?) {}
    override fun deleteProgram(program: GLProgram) {}
    override fun getUniformLocation(program: GLProgram, name: String): GLUniformLocation? = GLUniformLocation(0, name)
    override fun getAttribLocation(program: GLProgram, name: String): Int = 0
    override fun uniform1i(location: GLUniformLocation, v0: Int) {}
    override fun uniform1f(location: GLUniformLocation, v0: Float) {}
    override fun uniform2f(location: GLUniformLocation, v0: Float, v1: Float) {}
    override fun uniform3f(location: GLUniformLocation, v0: Float, v1: Float, v2: Float) {}
    override fun uniform4f(location: GLUniformLocation, v0: Float, v1: Float, v2: Float, v3: Float) {}
    override fun uniformMatrix3fv(location: GLUniformLocation, transpose: Boolean, values: FloatArray) {}
    override fun uniformMatrix4fv(location: GLUniformLocation, transpose: Boolean, values: FloatArray) {}
    override fun createBuffer(): GLBuffer = GLBuffer(1)
    override fun bindBuffer(target: GLBufferTarget, buffer: GLBuffer?) {}
    override fun bufferData(target: GLBufferTarget, data: FloatArray, usage: GLBufferUsage) {}
    override fun bufferData(target: GLBufferTarget, data: IntArray, usage: GLBufferUsage) {}
    override fun bufferData(target: GLBufferTarget, data: ShortArray, usage: GLBufferUsage) {}
    override fun bufferData(target: GLBufferTarget, data: ByteArray, usage: GLBufferUsage) {}
    override fun deleteBuffer(buffer: GLBuffer) {}
    override fun enableVertexAttribArray(index: Int) {}
    override fun disableVertexAttribArray(index: Int) {}
    override fun vertexAttribPointer(layout: GLVertexAttribLayout) {}
    override fun createTexture(): GLTexture = GLTexture(1)
    override fun bindTexture(target: GLTextureTarget, texture: GLTexture?) {}
    override fun activeTexture(unit: Int) {}
    override fun texImage2D(target: GLTextureTarget, level: Int, format: GLTextureFormat, width: Int, height: Int, pixels: ByteArray?) {}
    override fun texParameters(target: GLTextureTarget, params: GLTextureParameters) {}
    override fun generateMipmap(target: GLTextureTarget) {}
    override fun deleteTexture(texture: GLTexture) {}
    override fun createFramebuffer(): GLFramebuffer = GLFramebuffer(1)
    override fun bindFramebuffer(target: GLFramebufferTarget, framebuffer: GLFramebuffer?) {}
    override fun framebufferTexture2D(target: GLFramebufferTarget, attachment: GLFramebufferAttachment, textarget: GLTextureTarget, texture: GLTexture, level: Int) {}
    override fun checkFramebufferStatus(target: GLFramebufferTarget): GLFramebufferStatus = GLFramebufferStatus.COMPLETE
    override fun deleteFramebuffer(framebuffer: GLFramebuffer) {}
    override fun drawArrays(mode: GLPrimitive, first: Int, count: Int) {}
    override fun drawElements(mode: GLPrimitive, count: Int, type: GLIndexType, offset: Int) {}
    override fun drawArraysInstanced(mode: GLPrimitive, first: Int, count: Int, instanceCount: Int) {}
    override fun drawElementsInstanced(mode: GLPrimitive, count: Int, type: GLIndexType, offset: Int, instanceCount: Int) {}
    override fun readPixels(x: Int, y: Int, width: Int, height: Int, format: GLReadFormat): ByteArray = ByteArray(4)
    override fun finish() {}
    override fun flush() {}
}

private open class W3MinimalGpuOffscreenContext : GpuOffscreenContext {
    override val backendType: GpuBackendType = GpuBackendType.VULKAN
    override val deviceName: String = "W3Minimal"
    override val apiVersion: String = "1.3"
    override val vkContext: VKContext? = null
    override val glContext: GLContext? = null
    override fun uploadTexture(imageBuffer: ImageBuffer): GpuTexture = GpuTexture(1L, imageBuffer.width, imageBuffer.height)
    override fun updateTexture(texture: GpuTexture, imageBuffer: ImageBuffer) {}
    override fun createEmptyTexture(width: Int, height: Int, pixelFormat: PixelFormat): GpuTexture =
        GpuTexture(2L, width, height, pixelFormat, backendType)
    override fun downloadTexture(texture: GpuTexture): ImageBuffer = ImageBuffer(1, 1, PixelFormat.RGBA_8888, bytes = ByteArray(4))
    override fun destroyTexture(texture: GpuTexture) {}
    override fun createBuffer(sizeBytes: Long, usage: GpuBufferUsage): GpuBuffer = GpuBuffer(1L, sizeBytes, usage)
    override fun uploadBufferFloats(buffer: GpuBuffer, data: FloatArray) {}
    override fun destroyBuffer(buffer: GpuBuffer) {}
    override fun compileComputeOrFragmentKernel(vulkanGlsl450: String, gles300Shader: String): GpuShaderProgram =
        GpuShaderProgram(1L, vulkanGlsl450, gles300Shader)
    override fun destroyShaderProgram(program: GpuShaderProgram) {}
    override fun dispatchImageKernel(program: GpuShaderProgram, inputs: List<GpuTexture>, output: GpuTexture, uniforms: FloatArray) {}
}

private class W3ReadableOffscreenContext : W3MinimalGpuOffscreenContext() {
    override fun downloadBufferBytes(buffer: GpuBuffer, offset: Long, byteLength: Int): ByteArray = ByteArray(byteLength)
}

@JestSuite
val gpuWave3CoverageExtraSuite: JestSuiteNode = jestSuite("GpuWave3CoverageExtraTest") {

    beforeEach {
        VBlankWatcher.reset()
        GpuDevice.resetProviders()
    }

    afterEach {
        VBlankWatcher.reset()
        GpuDevice.resetProviders()
    }

    it("covers DesktopGLContextImpl rasterizeWarpQuadFast repeat/clamp and additive/custom blend modes", timeoutMs = 15_000L) {
        val gl = DesktopGLContextImpl(initialWidth = 16, initialHeight = 16)
        gl.viewport(0, 0, 16, 16)

        val tex = gl.createTexture()
        gl.activeTexture(0)
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, tex)
        val pixels = ByteArray(4 * 4 * 4) { idx ->
            when (idx and 3) {
                0 -> 200.toByte()
                1 -> 100.toByte()
                2 -> 50.toByte()
                else -> 255.toByte()
            }
        }
        gl.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RGBA8, 4, 4, pixels)

        val vs = gl.createShader(
            ShaderType.VERTEX,
            """
            #version 300 es
            layout(location = 0) in vec2 aPos;
            layout(location = 1) in vec2 aUv;
            out vec2 vUv;
            void main() { vUv = aUv; gl_Position = vec4(aPos, 0.0, 1.0); }
            """.trimIndent()
        )
        val fs = gl.createShader(
            ShaderType.FRAGMENT,
            """
            #version 300 es
            precision highp float;
            uniform sampler2D uTex;
            uniform float uDecay;
            uniform float uTexWrap;
            in vec2 vUv;
            out vec4 fragColor;
            void main() { fragColor = texture(uTex, vUv) * uDecay; }
            """.trimIndent()
        )
        val warpProg = gl.createProgram(vs, fs)
        gl.useProgram(warpProg)
        val uDecayLoc = gl.getUniformLocation(warpProg, "uDecay")!!
        val uWrapLoc = gl.getUniformLocation(warpProg, "uTexWrap")!!
        gl.uniform1f(uDecayLoc, 0.5f)

        val vbo = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, vbo)
        gl.bufferData(
            GLBufferTarget.ARRAY_BUFFER,
            floatArrayOf(
                -1f, -1f, -0.2f, -0.2f,
                 1f, -1f,  1.2f, -0.2f,
                -1f,  1f, -0.2f,  1.2f,
                 1f,  1f,  1.2f,  1.2f
            ),
            GLBufferUsage.STATIC_DRAW
        )
        gl.enableVertexAttribArray(0)
        gl.vertexAttribPointer(GLVertexAttribLayout(0, 2, GLDataType.FLOAT, false, 16, 0))
        gl.enableVertexAttribArray(1)
        gl.vertexAttribPointer(GLVertexAttribLayout(1, 2, GLDataType.FLOAT, false, 16, 8))

        val ibo = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ELEMENT_ARRAY_BUFFER, ibo)

        // Wrap repeat = true path
        gl.disable(GLCapability.BLEND)
        gl.disable(GLCapability.SCISSOR_TEST)
        gl.texParameters(GLTextureTarget.TEXTURE_2D, GLTextureParameters(wrapS = GLTextureWrap.REPEAT, wrapT = GLTextureWrap.REPEAT))
        gl.uniform1f(uWrapLoc, 1.0f)
        gl.bufferData(GLBufferTarget.ELEMENT_ARRAY_BUFFER, intArrayOf(0, 2, 1, 1, 2, 3), GLBufferUsage.STATIC_DRAW)
        gl.drawElements(GLPrimitive.TRIANGLES, 6, GLIndexType.UNSIGNED_INT, 0)

        // Wrap repeat = false (clamp) path + alternative quad winding (0, 1, 2, 2, 1, 3)
        gl.texParameters(GLTextureTarget.TEXTURE_2D, GLTextureParameters(wrapS = GLTextureWrap.CLAMP_TO_EDGE, wrapT = GLTextureWrap.CLAMP_TO_EDGE))
        gl.uniform1f(uWrapLoc, 0.0f)
        gl.bufferData(GLBufferTarget.ELEMENT_ARRAY_BUFFER, intArrayOf(0, 1, 2, 2, 1, 3), GLBufferUsage.STATIC_DRAW)
        gl.drawElements(GLPrimitive.TRIANGLES, 6, GLIndexType.UNSIGNED_INT, 0)

        val warpOut = gl.readPixels(8, 8, 1, 1, GLReadFormat.RGBA8)
        expect((warpOut[0].toInt() and 0xFF) in 80..120).toBe(true)

        // Exercise additive & custom blend + scissor inside writeScalarColorFragment
        val colorVs = gl.createShader(
            ShaderType.VERTEX,
            "attribute vec2 aPos; void main() { gl_Position = vec4(aPos, 0.0, 1.0); }"
        )
        val colorFs = gl.createShader(
            ShaderType.FRAGMENT,
            "uniform vec4 uColor; void main() { gl_FragColor = uColor; }"
        )
        val colorProg = gl.createProgram(colorVs, colorFs)
        gl.useProgram(colorProg)
        gl.uniform4f(gl.getUniformLocation(colorProg, "uColor")!!, 0.4f, 0.5f, 0.6f, 0.5f)
        gl.enable(GLCapability.BLEND)
        gl.enable(GLCapability.SCISSOR_TEST)
        gl.scissor(2, 2, 10, 10)
        gl.blendEquation(GLBlendEquation.FUNC_ADD)
        gl.blendFunc(GLBlendFactor.SRC_ALPHA, GLBlendFactor.ONE)
        gl.drawElements(GLPrimitive.TRIANGLES, 6, GLIndexType.UNSIGNED_INT, 0)

        // Non-fastpath blend (ONE, ONE)
        gl.blendFunc(GLBlendFactor.ONE, GLBlendFactor.ONE)
        gl.drawElements(GLPrimitive.TRIANGLES, 6, GLIndexType.UNSIGNED_INT, 0)

        gl.deleteProgram(colorProg)
        gl.deleteShader(colorVs)
        gl.deleteShader(colorFs)
        gl.deleteProgram(warpProg)
        gl.deleteShader(vs)
        gl.deleteShader(fs)
        gl.deleteBuffer(ibo)
        gl.deleteBuffer(vbo)
        gl.deleteTexture(tex)
    }

    it("covers VBlankWatcher, GpuDevice defaults, GpuComputeFactory defaults, and VK/GL/Offscreen DefaultImpls", timeoutMs = 10_000L) {
        var stateChanges = 0
        VBlankWatcher.onActiveStateChanged = { stateChanges++ }
        expect(VBlankWatcher.onActiveStateChanged).toBeNotNull()
        expect(VBlankWatcher.timer).toBeNotNull()

        var insideRan = false
        VBlankWatcher.withVBlankCallbackScope {
            VBlankWatcher.doAtEndOfCurrentVBlank { insideRan = true }
            expect(insideRan).toBe(false)
        }
        expect(insideRan).toBe(true)

        var nextRan = false
        VBlankWatcher.doAtEndOfCurrentVBlank { nextRan = true }
        VBlankWatcher.stepFrame()
        expect(nextRan).toBe(true)
        VBlankWatcher.reset()

        GpuDevice.ensureDefaultSystemProvidersInstalled()
        val devCtx = GpuDevice.acquireOffscreenContext(64, 64)
        expect(devCtx.deviceName.isNotBlank()).toBe(true)

        val swVk = GpuComputeFactory.createComputeContext()
        expect(swVk.contextInfo).toBeNotNull()
        GpuComputeFactory.compileGlslComputeToSpirv(GpuTestComputeSpirv.AXPY_GLSL)

        // VKContext DefaultImpls
        val minVk = W3MinimalVkContext()
        val buf = minVk.createBuffer(VKBufferDescriptor(16L, setOf(VKBufferUsage.STORAGE)))
        val compShader = minVk.createShaderModule(GpuShaderStageSource(ShaderType.COMPUTE, spirvBytes = ByteArray(4)))
        val bg = minVk.createBindGroup(VKBindGroupDescriptor(emptyList()))
        expect(runCatching { minVk.createComputePipeline(VKComputePipelineDescriptor(compShader)) }.isFailure).toBe(true)
        expect(runCatching { minVk.beginComputePass() }.isFailure).toBe(true)
        expect(runCatching { minVk.bindComputePipeline(VKComputePipeline(1L)) }.isFailure).toBe(true)
        expect(runCatching { minVk.bindComputeGroup(0, bg) }.isFailure).toBe(true)
        expect(runCatching { minVk.pushComputeConstants(0, byteArrayOf(1, 2, 3, 4)) }.isFailure).toBe(true)
        expect(runCatching { minVk.dispatchCompute(1) }.isFailure).toBe(true)
        expect(runCatching { minVk.dispatchComputeIndirect(buf) }.isFailure).toBe(true)
        minVk.computeMemoryBarrier()
        minVk.endComputePass()
        expect(runCatching { minVk.copyBuffer(buf, 0L, buf, 0L, 4L) }.isFailure).toBe(true)
        expect(runCatching { minVk.fillBuffer(buf, 0L, 4L, 0) }.isFailure).toBe(true)
        expect(runCatching { minVk.readBufferBytes(buf, byteLength = 4) }.isFailure).toBe(true)
        minVk.flushAndWaitCompute()
        minVk.destroyComputePipeline(VKComputePipeline(1L))

        val readVk = W3ReadableVkContext()
        expect(readVk.readBufferFloats(buf, floatCount = 2).size).toBe(2)
        expect(readVk.readBufferInts(buf, intCount = 2).size).toBe(2)

        // GLContext DefaultImpls
        val minGl = W3MinimalGlContext()
        expect(minGl.backendType).toBe(GpuBackendType.OPENGL_ES)
        expect(minGl.acceleration).toBe(GpuAcceleration.SOFTWARE)
        minGl.blendEquation()
        val sh = minGl.createShader(GpuShaderStageSource(ShaderType.VERTEX, glsl450Source = "void main() {}"))
        val prog = minGl.createProgram(sh, sh)
        expect(minGl.getUniformBlockIndex(prog, "u")).toBe(0)
        minGl.uniformBlockBinding(prog, 0, 0)
        minGl.bindBufferBase(GLBufferTarget.ARRAY_BUFFER, 0, null)
        val fboTex = minGl.createTexture()
        minGl.framebufferTexture2D(GLFramebufferTarget.FRAMEBUFFER, GLFramebufferAttachment.COLOR_ATTACHMENT0, GLTextureTarget.TEXTURE_2D, fboTex)
        expect(minGl.checkFramebufferStatus()).toBe(GLFramebufferStatus.COMPLETE)
        expect(minGl.readPixels(0, 0, 1, 1).size).toBe(4)

        // GpuOffscreenContext DefaultImpls
        val minOff = W3MinimalGpuOffscreenContext()
        expect(minOff.graphicsExecutionMode).toBe(GpuExecutionMode.SOFTWARE)
        expect(minOff.computeExecutionMode).toBe(GpuExecutionMode.UNAVAILABLE)
        expect(minOff.computeCapabilities.computeSupported).toBe(false)
        val emptyTex = minOff.createEmptyTexture(4, 4)
        expect(emptyTex.width).toBe(4)
        val dummyBuf = GpuBuffer(1L, 4L, GpuBufferUsage.STORAGE)
        val dummyProg = GpuShaderProgram(1L, "// vk", "// gl")
        expect(runCatching { minOff.createComputeProgram(ByteArray(4)) }.isFailure).toBe(true)
        expect(runCatching { minOff.createComputeProgramFromGlsl("// glsl") }.isFailure).toBe(true)
        expect(runCatching { minOff.dispatchCompute(dummyProg, emptyMap(), groupX = 1) }.isFailure).toBe(true)
        expect(runCatching { minOff.downloadBufferBytes(dummyBuf, byteLength = 4) }.isFailure).toBe(true)

        val readOff = W3ReadableOffscreenContext()
        expect(readOff.downloadBufferFloats(dummyBuf, floatCount = 2).size).toBe(2)
    }
}
