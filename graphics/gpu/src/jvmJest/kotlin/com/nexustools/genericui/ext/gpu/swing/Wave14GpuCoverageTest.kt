package com.nexustools.genericui.ext.gpu.swing

import com.nexustools.genericui.animation.Animator
import kotlinx.coroutines.CancellationException
import com.nexustools.genericui.component.media.GLBackendKind
import com.nexustools.genericui.component.media.GLBlendEquation
import com.nexustools.genericui.component.media.GLBlendFactor
import com.nexustools.genericui.component.media.GLBuffer
import com.nexustools.genericui.component.media.GLBufferTarget
import com.nexustools.genericui.component.media.GLBufferUsage
import com.nexustools.genericui.component.media.GLCapability
import com.nexustools.genericui.component.media.GLClearBuffer
import com.nexustools.genericui.component.media.GLCompareFunction
import com.nexustools.genericui.component.media.GLContext
import com.nexustools.genericui.component.media.GLContextInfo
import com.nexustools.genericui.component.media.GLDataType
import com.nexustools.genericui.component.media.GLFaceSide
import com.nexustools.genericui.component.media.GLFramebuffer
import com.nexustools.genericui.component.media.GLFramebufferAttachment
import com.nexustools.genericui.component.media.GLFramebufferTarget
import com.nexustools.genericui.component.media.GLIndexType
import com.nexustools.genericui.component.media.GLPrimitive
import com.nexustools.genericui.component.media.GLProgram
import com.nexustools.genericui.component.media.GLReadFormat
import com.nexustools.genericui.component.media.GLShader
import com.nexustools.genericui.component.media.GLTexture
import com.nexustools.genericui.component.media.GLTextureFilter
import com.nexustools.genericui.component.media.GLTextureFormat
import com.nexustools.genericui.component.media.GLTextureParameters
import com.nexustools.genericui.component.media.GLTextureTarget
import com.nexustools.genericui.component.media.GLUniformLocation
import com.nexustools.genericui.component.media.GLVertexAttribLayout
import com.nexustools.genericui.component.media.GLWinding
import com.nexustools.genericui.component.media.GpuShaderStageSource
import com.nexustools.genericui.component.media.VKApiVersion
import com.nexustools.genericui.component.media.VKBackendKind
import com.nexustools.genericui.component.media.VKBindGroup
import com.nexustools.genericui.component.media.VKBindGroupDescriptor
import com.nexustools.genericui.component.media.VKBindGroupEntry
import com.nexustools.genericui.component.media.VKBlendState
import com.nexustools.genericui.component.media.VKBuffer
import com.nexustools.genericui.component.media.VKBufferDescriptor
import com.nexustools.genericui.component.media.VKBufferUsage
import com.nexustools.genericui.component.media.VKComputeCapabilities
import com.nexustools.genericui.component.media.VKComputePipeline
import com.nexustools.genericui.component.media.VKComputePipelineDescriptor
import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.component.media.VKContextInfo
import com.nexustools.genericui.component.media.VKDeviceType
import com.nexustools.genericui.component.media.VKPipeline
import com.nexustools.genericui.component.media.VKPrimitiveTopology
import com.nexustools.genericui.component.media.VKRenderPassDescriptor
import com.nexustools.genericui.component.media.VKRenderPipelineDescriptor
import com.nexustools.genericui.component.media.VKRenderTarget
import com.nexustools.genericui.component.media.VKSampler
import com.nexustools.genericui.component.media.VKSamplerDescriptor
import com.nexustools.genericui.component.media.VKShaderModule
import com.nexustools.genericui.component.media.VKTexture
import com.nexustools.genericui.component.media.VKTextureDescriptor
import com.nexustools.genericui.component.media.VKTextureFormat
import com.nexustools.genericui.component.media.VKVertexAttribute
import com.nexustools.genericui.component.media.VKVertexLayout
import com.nexustools.genericui.desktop.canvas.DesktopGLContextImpl
import com.nexustools.genericui.desktop.canvas.DesktopVKContextImpl
import com.nexustools.genericui.enums.media.ShaderType
import com.nexustools.genericui.ext.gpu.GpuAcceleration
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.ext.gpu.GpuBuffer
import com.nexustools.genericui.ext.gpu.GpuBufferUsage
import com.nexustools.genericui.ext.gpu.GpuComputeFactory
import com.nexustools.genericui.ext.gpu.GpuDoubleBufferedSurface
import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.genericui.ext.gpu.GpuOffscreenContext
import com.nexustools.genericui.ext.gpu.GpuShaderProgram
import com.nexustools.genericui.ext.gpu.GpuShaderStage
import com.nexustools.genericui.ext.gpu.GpuTexture
import com.nexustools.genericui.ext.gpu.VBlankFrameListener
import com.nexustools.genericui.ext.gpu.VBlankWatcher
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private open class W14MinimalVKContext(
    override val contextInfo: VKContextInfo = VKContextInfo(
        backend = VKBackendKind.VULKAN_NATIVE,
        apiVersion = VKApiVersion.V1_2,
        deviceName = "W14MinimalVK",
        deviceType = VKDeviceType.CPU,
        acceleration = GpuAcceleration.SOFTWARE,
        graphicsExecutionMode = GpuExecutionMode.SOFTWARE,
        computeExecutionMode = GpuExecutionMode.HARDWARE,
        computeCapabilities = VKComputeCapabilities(computeSupported = true, maxComputeSharedMemoryBytes = 2048)
    )
) : VKContext {
    var waitIdleCount = 0
    override val swapchainWidth: Int = 32
    override val swapchainHeight: Int = 32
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
        VKRenderTarget(1L, width, height, VKTexture(2L, width, height, format))
    override fun destroyRenderTarget(target: VKRenderTarget) {}
    override fun createBindGroup(descriptor: VKBindGroupDescriptor): VKBindGroup = VKBindGroup(1L)
    override fun setBindGroup(index: Int, bindGroup: VKBindGroup) {}
    override fun destroyBindGroup(bindGroup: VKBindGroup) {}
    override fun bindVertexBuffer(buffer: VKBuffer, binding: Int, offsetBytes: Long) {}
    override fun bindIndexBuffer(buffer: VKBuffer, indexType: GLIndexType, offsetBytes: Long) {}
    override fun pushConstants(pipeline: VKPipeline, values: FloatArray) {}
    override fun draw(vertexCount: Int, instanceCount: Int, firstVertex: Int, firstInstance: Int) {}
    override fun drawIndexed(indexCount: Int, instanceCount: Int, firstIndex: Int, vertexOffset: Int, firstInstance: Int) {}
    override fun readPixels(x: Int, y: Int, width: Int, height: Int): ByteArray = ByteArray(width * height * 4)
    override fun waitIdle() { waitIdleCount++ }
}

private class W14ReadbackVKContext(
    private val backingBytes: ByteArray
) : W14MinimalVKContext() {
    override fun readBufferBytes(buffer: VKBuffer, offsetBytes: Long, byteLength: Int): ByteArray {
        val start = offsetBytes.toInt().coerceIn(0, backingBytes.size)
        val end = (start + byteLength).coerceAtMost(backingBytes.size)
        return backingBytes.copyOfRange(start, end)
    }
}

private class W14MinimalGLContext(
    override val contextInfo: GLContextInfo = GLContextInfo(
        backend = GLBackendKind.LWJGL_EGL,
        acceleration = GpuAcceleration.HARDWARE
    )
) : GLContext {
    override fun viewport(x: Int, y: Int, width: Int, height: Int) {}
    override fun scissor(x: Int, y: Int, width: Int, height: Int) {}
    override fun clearColor(r: Float, g: Float, b: Float, a: Float) {}
    override fun clearDepth(depth: Float) {}
    override fun clearStencil(stencil: Int) {}
    override fun clear(buffers: Set<GLClearBuffer>) {}
    override fun enable(capability: GLCapability) {}
    override fun disable(capability: GLCapability) {}
    override fun blendFunc(sfactor: GLBlendFactor, dfactor: GLBlendFactor) {}
    override fun blendFuncSeparate(srcRGB: GLBlendFactor, dstRGB: GLBlendFactor, srcAlpha: GLBlendFactor, dstAlpha: GLBlendFactor) {}
    override fun blendEquation(mode: GLBlendEquation) {}
    override fun depthFunc(func: GLCompareFunction) {}
    override fun depthMask(flag: Boolean) {}
    override fun cullFace(mode: GLFaceSide) {}
    override fun frontFace(mode: GLWinding) {}
    override fun createShader(type: ShaderType, source: String): GLShader = GLShader(1, type)
    override fun deleteShader(shader: GLShader) {}
    override fun createProgram(vertexShader: GLShader, fragmentShader: GLShader): GLProgram = GLProgram(1)
    override fun useProgram(program: GLProgram?) {}
    override fun deleteProgram(program: GLProgram) {}
    override fun getAttribLocation(program: GLProgram, name: String): Int = 0
    override fun getUniformLocation(program: GLProgram, name: String): GLUniformLocation? = null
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
    override fun texImage2D(target: GLTextureTarget, level: Int, format: GLTextureFormat, width: Int, height: Int, bytes: ByteArray?) {}
    override fun texParameters(target: GLTextureTarget, params: GLTextureParameters) {}
    override fun generateMipmap(target: GLTextureTarget) {}
    override fun deleteTexture(texture: GLTexture) {}
    override fun createFramebuffer(): GLFramebuffer = GLFramebuffer(1)
    override fun bindFramebuffer(target: GLFramebufferTarget, framebuffer: GLFramebuffer?) {}
    override fun framebufferTexture2D(target: GLFramebufferTarget, attachment: GLFramebufferAttachment, textarget: GLTextureTarget, texture: GLTexture, level: Int) {}
    override fun deleteFramebuffer(framebuffer: GLFramebuffer) {}
    override fun drawArrays(mode: GLPrimitive, first: Int, count: Int) {}
    override fun drawElements(mode: GLPrimitive, count: Int, type: GLIndexType, offset: Int) {}
    override fun drawArraysInstanced(mode: GLPrimitive, first: Int, count: Int, instanceCount: Int) {}
    override fun drawElementsInstanced(mode: GLPrimitive, count: Int, type: GLIndexType, offset: Int, instanceCount: Int) {}
    override fun readPixels(x: Int, y: Int, width: Int, height: Int, format: GLReadFormat): ByteArray = ByteArray(width * height * 4)
    override fun finish() {}
    override fun flush() {}
}

private class W14MinimalOffscreenContext(
    override val backendType: GpuBackendType,
    override val vkContext: VKContext? = null,
    override val glContext: GLContext? = null
) : GpuOffscreenContext {
    override val deviceName: String = "W14Offscreen"
    override val apiVersion: String = "1.0"
    override fun uploadTexture(imageBuffer: ImageBuffer): GpuTexture =
        GpuTexture(1L, imageBuffer.width, imageBuffer.height, imageBuffer.pixelFormat, backendType)
    override fun updateTexture(texture: GpuTexture, imageBuffer: ImageBuffer) {}
    override fun createEmptyTexture(width: Int, height: Int, pixelFormat: PixelFormat): GpuTexture =
        GpuTexture(2L, width, height, pixelFormat, backendType)
    override fun downloadTexture(texture: GpuTexture): ImageBuffer = ImageBuffer(2, 2, PixelFormat.RGBA_8888)
    override fun destroyTexture(texture: GpuTexture) {}
    override fun createBuffer(sizeBytes: Long, usage: GpuBufferUsage): GpuBuffer = GpuBuffer(1L, sizeBytes, usage, backendType)
    override fun uploadBufferFloats(buffer: GpuBuffer, data: FloatArray) {}
    override fun destroyBuffer(buffer: GpuBuffer) {}
    override fun compileComputeOrFragmentKernel(vulkanGlsl450: String, gles300Shader: String): GpuShaderProgram =
        GpuShaderProgram(1L, vulkanGlsl450, gles300Shader, GpuShaderStage.FRAGMENT, backendType)
    override fun destroyShaderProgram(program: GpuShaderProgram) {}
    override fun dispatchImageKernel(program: GpuShaderProgram, inputs: List<GpuTexture>, output: GpuTexture, uniforms: FloatArray) {}
}

private fun w14FloatBytes(vararg vals: Float): ByteArray {
    val out = ByteArray(vals.size * 4)
    for (i in vals.indices) {
        val bits = vals[i].toRawBits()
        val o = i * 4
        out[o] = (bits and 0xFF).toByte()
        out[o + 1] = ((bits ushr 8) and 0xFF).toByte()
        out[o + 2] = ((bits ushr 16) and 0xFF).toByte()
        out[o + 3] = ((bits ushr 24) and 0xFF).toByte()
    }
    return out
}

@JestSuite
val wave14GpuCoverageSuite: JestSuiteNode = jestSuite("Wave14GpuCoverage") {

    it("invokes all VKContext, GLContext, and GpuOffscreenContext default methods without overrides", timeoutMs = 10_000L) {
        val minVk = W14MinimalVKContext()
        val vk: VKContext = minVk
        expect(vk.backendType).toBe(GpuBackendType.VULKAN)
        expect(vk.acceleration).toBe(GpuAcceleration.SOFTWARE)

        vk.beginRenderPass()
        vk.setViewport(0f, 0f, 32f, 32f)
        val buf = vk.createBuffer(VKBufferDescriptor(16L, setOf(VKBufferUsage.VERTEX)))
        vk.writeBuffer(buf, byteArrayOf(1, 2, 3, 4))
        vk.writeBuffer(buf, floatArrayOf(1f, 2f))
        vk.createTexture(VKTextureDescriptor(4, 4))
        vk.createSampler()
        vk.createRenderTarget(8, 8)
        vk.bindVertexBuffer(buf)
        vk.bindIndexBuffer(buf)
        vk.draw(3)
        vk.drawIndexed(6)
        vk.endRenderPass()

        val shaderMod = vk.createShaderModule(GpuShaderStageSource(ShaderType.COMPUTE, glsl450Source = "void main(){}"))
        val pipe = VKComputePipeline(1L, "p14")
        val bg = VKBindGroup(1L)
        for (op in listOf<() -> Unit>(
            { vk.createComputePipeline(VKComputePipelineDescriptor(shaderMod)) },
            { vk.beginComputePass() },
            { vk.bindComputePipeline(pipe) },
            { vk.bindComputeGroup(0, bg) },
            { vk.pushComputeConstants(0, byteArrayOf(1)) },
            { vk.dispatchCompute(1) },
            { vk.dispatchComputeIndirect(buf) },
            { vk.copyBuffer(buf, 0L, buf, 0L, 4L) },
            { vk.fillBuffer(buf, 0L, 4L, 1) },
            { vk.readBufferBytes(buf, byteLength = 4) },
            { vk.readBufferFloats(buf, floatCount = 1) },
            { vk.readBufferInts(buf, intCount = 1) }
        )) {
            var threw = false
            try { op() } catch (_: IllegalStateException) { threw = true }
            expect(threw).toBe(true)
        }
        vk.destroyComputePipeline(pipe)
        vk.computeMemoryBarrier()
        vk.endComputePass()
        vk.flushAndWaitCompute()
        expect(minVk.waitIdleCount).toBe(1)

        val readVk: VKContext = W14ReadbackVKContext(w14FloatBytes(2.5f, -4.0f))
        expect(readVk.readBufferFloats(buf, floatCount = 2).toList()).toEqual(listOf(2.5f, -4.0f))
        expect(readVk.readBufferInts(buf, intCount = 2).size).toBe(2)

        val gl: GLContext = W14MinimalGLContext()
        expect(gl.backendType).toBe(GpuBackendType.OPENGL_ES)
        gl.blendEquation()
        gl.createShader(GpuShaderStageSource(ShaderType.VERTEX, glslEs300Source = "void main(){}"))
        gl.createShader(GpuShaderStageSource(ShaderType.FRAGMENT, glslEs300Source = "", glsl450Source = "void main(){}"))
        val prog = gl.createProgram(GLShader(1, ShaderType.VERTEX), GLShader(2, ShaderType.FRAGMENT))
        expect(gl.getUniformBlockIndex(prog, "uB")).toBe(0)
        gl.uniformBlockBinding(prog, 0, 0)
        gl.bindBufferBase(GLBufferTarget.UNIFORM_BUFFER, 0, null)
        val tex = gl.createTexture()
        gl.framebufferTexture2D(GLFramebufferTarget.FRAMEBUFFER, GLFramebufferAttachment.COLOR_ATTACHMENT0, GLTextureTarget.TEXTURE_2D, tex)
        expect(gl.readPixels(0, 0, 2, 2).size).toBe(16)

        val off: GpuOffscreenContext = W14MinimalOffscreenContext(GpuBackendType.VULKAN, vkContext = readVk)
        expect(off.computeCapabilities.computeSupported).toBe(true)
        expect(off.createEmptyTexture(4, 4).pixelFormat).toBe(PixelFormat.RGBA_8888)
        var dlThrew = false
        try { off.downloadBufferFloats(GpuBuffer(1L, 4L, GpuBufferUsage.STORAGE, GpuBackendType.VULKAN), floatCount = 1) } catch (_: IllegalStateException) { dlThrew = true }
        expect(dlThrew).toBe(true)
    }

    it("covers DesktopGLContextImpl byte-float attribs/literalVec4 POINTS+LINES/uOpacity/single-level mipfilter/warp quad, DesktopVKContextImpl warp quads and alpha blend, LwjglVulkanComputeContext, and VBlankWatcher", timeoutMs = 15_000L) {
        // 1. DesktopGLContextImpl: clean context without bound color attr so r=1,g=1,b=1 triggers literalVec4Color on POINTS, LINES, TRIANGLES + ByteArray GLDataType.FLOAT + uOpacity + NEAREST_MIPMAP_NEAREST without mipmaps + flipped warp quad
        val gl = DesktopGLContextImpl(initialWidth = 24, initialHeight = 24)
        val vsPos = gl.createShader(
            GpuShaderStageSource(ShaderType.VERTEX, glslEs300Source = "in vec3 aPosition; void main() { gl_Position = vec4(aPosition, 1.0); }")
        )
        val fsLit = gl.createShader(
            GpuShaderStageSource(ShaderType.FRAGMENT, glslEs300Source = "void main() { gl_FragColor = vec4(0.25, 0.5, 0.75, 1.0); }")
        )
        val progLit = gl.createProgram(vsPos, fsLit)
        val byteVbo = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, byteVbo)
        gl.bufferData(
            GLBufferTarget.ARRAY_BUFFER,
            w14FloatBytes(
                -0.6f, -0.6f, 0f,
                0.6f, -0.6f, 0f,
                0.0f, 0.6f, 0f
            ),
            GLBufferUsage.STATIC_DRAW
        )
        gl.enableVertexAttribArray(0)
        gl.vertexAttribPointer(GLVertexAttribLayout(0, 3, GLDataType.FLOAT, false, 12, 0))
        gl.useProgram(progLit)
        gl.drawArrays(GLPrimitive.POINTS, 0, 3)
        gl.drawArrays(GLPrimitive.LINES, 0, 2)
        gl.drawArrays(GLPrimitive.TRIANGLES, 0, 3)

        // Program with uOpacity uniform + literal vec4
        val fsOpacity = gl.createShader(
            GpuShaderStageSource(ShaderType.FRAGMENT, glslEs300Source = "uniform float uOpacity; void main() { gl_FragColor = vec4(1.0, 0.0, 0.0, 1.0); }")
        )
        val progOpacity = gl.createProgram(vsPos, fsOpacity)
        gl.useProgram(progOpacity)
        gl.getUniformLocation(progOpacity, "uOpacity")?.let { gl.uniform1f(it, 0.5f) }
        gl.drawArrays(GLPrimitive.TRIANGLES, 0, 3)

        // Single-level texture (no generateMipmap) with NEAREST_MIPMAP_NEAREST + bottom-up warp quad
        val singleTex = gl.createTexture()
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, singleTex)
        gl.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RGBA8, 4, 4, ByteArray(64) { -1 })
        gl.texParameters(GLTextureTarget.TEXTURE_2D, GLTextureParameters(minFilter = GLTextureFilter.NEAREST_MIPMAP_NEAREST))
        val vsTex = gl.createShader(
            GpuShaderStageSource(ShaderType.VERTEX, glslEs300Source = "in vec3 aPosition; in vec2 aTexCoord; void main() { gl_Position = vec4(aPosition, 1.0); }")
        )
        val fsTex = gl.createShader(
            GpuShaderStageSource(ShaderType.FRAGMENT, glslEs300Source = "uniform sampler2D uTex; void main() { gl_FragColor = texture2D(uTex, vUv); }")
        )
        val progTex = gl.createProgram(vsTex, fsTex)
        val quadPos = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, quadPos)
        // Bottom-up quad: v0=(-0.5,-0.5), v1=(-0.5,0.5), v2=(0.5,-0.5), v4=(0.5,-0.5), v5=(0.5,0.5)
        gl.bufferData(
            GLBufferTarget.ARRAY_BUFFER,
            floatArrayOf(
                -0.5f, -0.5f, 0f,
                -0.5f, 0.5f, 0f,
                0.5f, -0.5f, 0f,
                -0.5f, 0.5f, 0f,
                0.5f, -0.5f, 0f,
                0.5f, 0.5f, 0f
            ),
            GLBufferUsage.STATIC_DRAW
        )
        gl.enableVertexAttribArray(0)
        gl.vertexAttribPointer(GLVertexAttribLayout(0, 3, GLDataType.FLOAT, false, 0, 0))
        val uvBuf = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, uvBuf)
        gl.bufferData(
            GLBufferTarget.ARRAY_BUFFER,
            floatArrayOf(0f, 0f, 0f, 1f, 1f, 0f, 0f, 1f, 1f, 0f, 1f, 1f),
            GLBufferUsage.STATIC_DRAW
        )
        val uvLoc = gl.getAttribLocation(progTex, "aTexCoord")
        gl.enableVertexAttribArray(uvLoc)
        gl.vertexAttribPointer(GLVertexAttribLayout(uvLoc, 2, GLDataType.FLOAT, false, 0, 0))
        gl.useProgram(progTex)
        gl.drawArrays(GLPrimitive.TRIANGLES, 0, 6)

        val fsWarp = gl.createShader(
            GpuShaderStageSource(ShaderType.FRAGMENT, glslEs300Source = "uniform float uDecay; void main() { gl_FragColor = vec4(1.0); }")
        )
        val progWarp = gl.createProgram(vsTex, fsWarp)
        gl.useProgram(progWarp)
        gl.drawArrays(GLPrimitive.TRIANGLES, 0, 6)

        // 2. DesktopVKContextImpl: SRC_ALPHA/ONE_MINUS_SRC_ALPHA untextured TRIANGLE_LIST + warp quad orderings (first branch, brAlt=v5, non-quad)
        val vk = DesktopVKContextImpl(initialWidth = 24, initialHeight = 24)
        val vkTex = vk.createTexture(VKTextureDescriptor(4, 4, VKTextureFormat.RGBA8_UNORM), ByteArray(64) { -1 })
        val vkSamp = vk.createSampler()
        val vkBg = vk.createBindGroup(VKBindGroupDescriptor(listOf(VKBindGroupEntry(0, texture = vkTex, sampler = vkSamp))))
        val vMod = vk.createShaderModule(GpuShaderStageSource(ShaderType.VERTEX, glsl450Source = "void main(){}"))
        val fScalar = vk.createShaderModule(GpuShaderStageSource(ShaderType.FRAGMENT, glsl450Source = "void main(){}"))
        val fWarp = vk.createShaderModule(GpuShaderStageSource(ShaderType.FRAGMENT, glsl450Source = "uniform float uDecay; void main(){}"))

        val alphaBlendPipe = vk.createRenderPipeline(
            VKRenderPipelineDescriptor(
                vMod,
                fScalar,
                VKVertexLayout(16, listOf(VKVertexAttribute(0, 2, 0), VKVertexAttribute(1, 2, 8))),
                topology = VKPrimitiveTopology.TRIANGLE_LIST,
                blend = VKBlendState(enabled = true, srcColorFactor = GLBlendFactor.SRC_ALPHA, dstColorFactor = GLBlendFactor.ONE_MINUS_SRC_ALPHA)
            )
        )
        val warpPipe = vk.createRenderPipeline(
            VKRenderPipelineDescriptor(
                vMod,
                fWarp,
                VKVertexLayout(16, listOf(VKVertexAttribute(0, 2, 0), VKVertexAttribute(1, 2, 8))),
                topology = VKPrimitiveTopology.TRIANGLE_LIST
            )
        )
        // First quad: v0.x==v1.x, v0.y==v2.y, v5.x==v2.x, v5.y==v1.y (reversed X and Y so swap branches hit!)
        // Second quad: v0.y==v1.y, v0.x==v2.x, brAlt=v5
        // Trailing 3 non-quad vertices -> triggers break and triangle fallback
        val vkVerts = floatArrayOf(
            // Quad 1 (v0=(0.5,0.5), v1=(0.5,-0.5), v2=(-0.5,0.5), v3, v4, v5=(-0.5,-0.5))
            0.5f, 0.5f, 1f, 1f,
            0.5f, -0.5f, 1f, 0f,
            -0.5f, 0.5f, 0f, 1f,
            0.5f, -0.5f, 1f, 0f,
            -0.5f, 0.5f, 0f, 1f,
            -0.5f, -0.5f, 0f, 0f,
            // Quad 2 (v0=(-0.4,-0.4), v1=(0.4,-0.4), v2=(-0.4,0.4), v3, v4, v5=(0.4,0.4))
            -0.4f, -0.4f, 0f, 0f,
            0.4f, -0.4f, 1f, 0f,
            -0.4f, 0.4f, 0f, 1f,
            0.4f, -0.4f, 1f, 0f,
            -0.4f, 0.4f, 0f, 1f,
            0.4f, 0.4f, 1f, 1f,
            // Non-quad trailing triangle
            -0.2f, -0.2f, 0f, 0f,
            0.3f, -0.1f, 1f, 0f,
            0.0f, 0.3f, 0.5f, 1f
        )
        val vkBuf = vk.createBuffer(VKBufferDescriptor((vkVerts.size * 4).toLong(), setOf(VKBufferUsage.VERTEX)))
        vk.writeBuffer(vkBuf, vkVerts, 0L)

        vk.beginRenderPass()
        vk.setScissor(0, 0, 24, 24)
        vk.bindPipeline(alphaBlendPipe)
        vk.bindVertexBuffer(vkBuf, 0, 0L)
        vk.draw(3)

        vk.bindPipeline(warpPipe)
        vk.setBindGroup(0, vkBg)
        vk.pushConstants(warpPipe, floatArrayOf(0.95f))
        vk.draw(15)
        vk.endRenderPass()
        expect(vk.readPixels(0, 0, 24, 24).size).toBe(24 * 24 * 4)

        // 3. GpuComputeFactory + LwjglVulkanComputeContext probes
        val computeCtx = GpuComputeFactory.createComputeContext(forceSoftware = false)
        expect(computeCtx.contextInfo.deviceName.isNotEmpty()).toBe(true)
        if (computeCtx is LwjglVulkanComputeContext) {
            var badBgThrew = false
            try {
                val shader = computeCtx.createShaderModule(
                    GpuShaderStageSource(ShaderType.COMPUTE, spirvBytes = com.nexustools.genericui.ext.gpu.GpuTestComputeSpirv.AXPY_SPIRV)
                )
                val cPipe = computeCtx.createComputePipeline(
                    VKComputePipelineDescriptor(
                        computeShader = shader,
                        bindings = listOf(com.nexustools.genericui.component.media.VKBindingLayout(0, com.nexustools.genericui.component.media.VKBindingType.STORAGE_BUFFER)),
                        label = "w14-bg-check"
                    )
                )
                computeCtx.beginComputePass("w14")
                computeCtx.bindComputePipeline(cPipe)
                computeCtx.bindComputeGroup(0, VKBindGroup(999999L))
                computeCtx.dispatchCompute(1)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                badBgThrew = true
            }
            expect(badBgThrew).toBe(true)
            computeCtx.close()
        } else {
            computeCtx.waitIdle()
        }
        if (GpuComputeFactory.supportsRuntimeGlslCompilation) {
            expect(GpuComputeFactory.compileGlslComputeToSpirv("invalid glsl ###")).toBeNull()
        }

        // 4. VBlankWatcher withVBlankCallbackScope & unwatch during Animator vblank
        VBlankWatcher.reset()
        try {
            val scopeOut = VBlankWatcher.withVBlankCallbackScope { 42 }
            expect(scopeOut).toBe(42)

            var frames = 0
            val handle = VBlankWatcher.watch(VBlankFrameListener { _, _, _ -> frames++ })
            Animator.stepFrame(16.0)
            expect(frames >= 1).toBe(true)
            handle.dispose()
            Animator.stepFrame(16.0)
        } finally {
            Animator.cancelAllAnimations()
            VBlankWatcher.reset()
        }

        // 5. GpuDoubleBufferedSurface ensureFrontBgraBuffer resize
        val offSurfaceCtx = W14MinimalOffscreenContext(GpuBackendType.VULKAN, vkContext = W14ReadbackVKContext(w14FloatBytes(1.0f)))
        val dblSurface = GpuDoubleBufferedSurface(4, 4, offSurfaceCtx)
        expect(dblSurface.ensureFrontBgraBuffer().size).toBe(64)
        dblSurface.dispose()
    }
}
