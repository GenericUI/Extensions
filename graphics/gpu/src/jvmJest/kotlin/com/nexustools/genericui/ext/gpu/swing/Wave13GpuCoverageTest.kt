package com.nexustools.genericui.ext.gpu.swing

import com.nexustools.genericui.animation.Animator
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
import com.nexustools.genericui.component.media.VKBindingLayout
import com.nexustools.genericui.component.media.VKBindingType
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
import com.nexustools.genericui.ext.gpu.GpuDevice
import com.nexustools.genericui.ext.gpu.GpuDoubleBufferedSurface
import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.genericui.ext.gpu.GpuOffscreenContext
import com.nexustools.genericui.ext.gpu.GpuShaderProgram
import com.nexustools.genericui.ext.gpu.GpuShaderStage
import com.nexustools.genericui.ext.gpu.GpuTestComputeSpirv
import com.nexustools.genericui.ext.gpu.GpuTexture
import com.nexustools.genericui.ext.gpu.SoftwareVulkanComputeContext
import com.nexustools.genericui.ext.gpu.VBlankFrameListener
import com.nexustools.genericui.ext.gpu.VBlankWatcher
import com.nexustools.genericui.ext.gpu.res.GeneratedResourceRegistry
import com.nexustools.genericui.ext.gpu.res.R
import com.nexustools.genericui.ext.gpu.res.RC
import com.nexustools.genericui.ext.gpu.res.Resource
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.nativeimpl.media.AbstractCanvasNativeImpl
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.swing.SwingAbstractCanvasImpl
import com.nexustools.genericui.swing.SwingVKContextImpl
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.event.HierarchyEvent
import javax.swing.JPanel
import javax.swing.SwingUtilities

/**
 * Pure Kotlin test implementation of [VKContext] that does NOT override any default properties
 * or methods, ensuring all interface default implementations and default-argument bridges are exercised.
 */
private open class Wave13MinimalVKContext(
    override val contextInfo: VKContextInfo = VKContextInfo(
        backend = VKBackendKind.VULKAN_NATIVE,
        apiVersion = VKApiVersion.V1_2,
        deviceName = "Wave13MinimalVK",
        deviceType = VKDeviceType.CPU,
        acceleration = GpuAcceleration.SOFTWARE,
        graphicsExecutionMode = GpuExecutionMode.SOFTWARE,
        computeExecutionMode = GpuExecutionMode.HARDWARE,
        computeCapabilities = VKComputeCapabilities(computeSupported = true, maxComputeSharedMemoryBytes = 1024)
    )
) : VKContext {
    var waitIdleCalls = 0
    var lastViewport: FloatArray? = null
    var lastRenderPass: VKRenderPassDescriptor? = null
    var lastDrawArgs: IntArray? = null
    var lastDrawIndexedArgs: IntArray? = null

    override val swapchainWidth: Int = 64
    override val swapchainHeight: Int = 64
    override val currentImageIndex: Int = 0

    override fun beginRenderPass(descriptor: VKRenderPassDescriptor) {
        lastRenderPass = descriptor
    }
    override fun endRenderPass() {}
    override fun setViewport(x: Float, y: Float, width: Float, height: Float, minDepth: Float, maxDepth: Float) {
        lastViewport = floatArrayOf(x, y, width, height, minDepth, maxDepth)
    }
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
    override fun draw(vertexCount: Int, instanceCount: Int, firstVertex: Int, firstInstance: Int) {
        lastDrawArgs = intArrayOf(vertexCount, instanceCount, firstVertex, firstInstance)
    }
    override fun drawIndexed(indexCount: Int, instanceCount: Int, firstIndex: Int, vertexOffset: Int, firstInstance: Int) {
        lastDrawIndexedArgs = intArrayOf(indexCount, instanceCount, firstIndex, vertexOffset, firstInstance)
    }
    override fun readPixels(x: Int, y: Int, width: Int, height: Int): ByteArray = ByteArray(width * height * 4)
    override fun waitIdle() {
        waitIdleCalls++
    }
}

/**
 * Minimal [VKContext] that implements [readBufferBytes] so [VKContext.readBufferFloats] and
 * [VKContext.readBufferInts] execute their full decoding loops via the interface default methods.
 */
private class Wave13ReadbackVKContext(
    private val backingBytes: ByteArray
) : Wave13MinimalVKContext() {
    override fun readBufferBytes(buffer: VKBuffer, offsetBytes: Long, byteLength: Int): ByteArray {
        val start = offsetBytes.toInt().coerceIn(0, backingBytes.size)
        val end = (start + byteLength).coerceAtMost(backingBytes.size)
        return backingBytes.copyOfRange(start, end)
    }
}

/**
 * Pure Kotlin test implementation of [GLContext] without overriding default interface methods.
 */
private class Wave13MinimalGLContext(
    override val contextInfo: GLContextInfo = GLContextInfo(
        backend = GLBackendKind.LWJGL_EGL,
        acceleration = GpuAcceleration.HARDWARE
    )
) : GLContext {
    var createdShaderStage: ShaderType? = null
    var createdShaderSource: String = ""
    var lastFbLevel: Int = -1
    var lastBlendEq: GLBlendEquation? = null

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
    override fun blendEquation(mode: GLBlendEquation) {
        lastBlendEq = mode
    }
    override fun depthFunc(func: GLCompareFunction) {}
    override fun depthMask(flag: Boolean) {}
    override fun cullFace(mode: GLFaceSide) {}
    override fun frontFace(mode: GLWinding) {}
    override fun createShader(type: ShaderType, source: String): GLShader {
        createdShaderStage = type
        createdShaderSource = source
        return GLShader(1, type)
    }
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
    override fun framebufferTexture2D(target: GLFramebufferTarget, attachment: GLFramebufferAttachment, textarget: GLTextureTarget, texture: GLTexture, level: Int) {
        lastFbLevel = level
    }
    override fun deleteFramebuffer(framebuffer: GLFramebuffer) {}
    override fun drawArrays(mode: GLPrimitive, first: Int, count: Int) {}
    override fun drawElements(mode: GLPrimitive, count: Int, type: GLIndexType, offset: Int) {}
    override fun drawArraysInstanced(mode: GLPrimitive, first: Int, count: Int, instanceCount: Int) {}
    override fun drawElementsInstanced(mode: GLPrimitive, count: Int, type: GLIndexType, offset: Int, instanceCount: Int) {}
    override fun readPixels(x: Int, y: Int, width: Int, height: Int, format: GLReadFormat): ByteArray = ByteArray(width * height * 4)
    override fun finish() {}
    override fun flush() {}
}

private class Wave13OffscreenContext(
    override val backendType: GpuBackendType,
    override val vkContext: VKContext? = null,
    override val glContext: GLContext? = null,
    private val readbackBytes: ByteArray? = null
) : GpuOffscreenContext {
    override val deviceName: String = "Wave13Offscreen"
    override val apiVersion: String = "1.0"
    var lastCreatedFormat: PixelFormat? = null

    override fun uploadTexture(imageBuffer: ImageBuffer): GpuTexture =
        GpuTexture(1L, imageBuffer.width, imageBuffer.height, imageBuffer.pixelFormat, backendType)
    override fun updateTexture(texture: GpuTexture, imageBuffer: ImageBuffer) {}
    override fun createEmptyTexture(width: Int, height: Int, pixelFormat: PixelFormat): GpuTexture {
        lastCreatedFormat = pixelFormat
        return GpuTexture(2L, width, height, pixelFormat, backendType)
    }
    override fun downloadTexture(texture: GpuTexture): ImageBuffer = ImageBuffer(2, 2, PixelFormat.RGBA_8888)
    override fun destroyTexture(texture: GpuTexture) {}
    override fun createBuffer(sizeBytes: Long, usage: GpuBufferUsage): GpuBuffer = GpuBuffer(1L, sizeBytes, usage, backendType)
    override fun uploadBufferFloats(buffer: GpuBuffer, data: FloatArray) {}
    override fun destroyBuffer(buffer: GpuBuffer) {}
    override fun compileComputeOrFragmentKernel(vulkanGlsl450: String, gles300Shader: String): GpuShaderProgram =
        GpuShaderProgram(1L, vulkanGlsl450, gles300Shader, GpuShaderStage.FRAGMENT, backendType)
    override fun destroyShaderProgram(program: GpuShaderProgram) {}
    override fun dispatchImageKernel(program: GpuShaderProgram, inputs: List<GpuTexture>, output: GpuTexture, uniforms: FloatArray) {}
    override fun downloadBufferBytes(buffer: GpuBuffer, offset: Long, byteLength: Int): ByteArray {
        return readbackBytes ?: super.downloadBufferBytes(buffer, offset, byteLength)
    }
}

private class Wave13SwingCanvas : SwingAbstractCanvasImpl<SwingVKContextImpl>() {
    private val vk = SwingVKContextImpl(initialWidth = 8, initialHeight = 8)
    override fun getRenderingContext(): SwingVKContextImpl = vk
}

private fun w13FloatBytes(vararg vals: Float): ByteArray {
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
val wave13GpuCoverageSuite: JestSuiteNode = jestSuite("Wave13GpuCoverageTest") {

    it("covers generated R, RC, Resource, and GeneratedResourceRegistry for gpu module", timeoutMs = 10_000L) {
        GeneratedResourceRegistry.ensureInitialized()
        GeneratedResourceRegistry.ensureInitialized()
        expect(R).toBe(Resource)

        expect(RC.drawable).toBe(Resource.drawable)
        expect(RC.string).toBe(Resource.string)
        expect(RC.color).toBe(Resource.color)
        expect(RC.dimen).toBe(Resource.dimen)
        expect(RC.integer).toBe(Resource.integer)
        expect(RC.bool).toBe(Resource.bool)
        expect(RC.raw).toBe(Resource.raw)
        expect(RC.font).toBe(Resource.font)
        expect(RC.xml).toBe(Resource.xml)
        expect(RC.style).toBe(Resource.style)

        val resId = ResourceID(
            id = 0x67707501,
            type = ResourceType.RAW,
            name = "gpu_w13_res",
            relativePath = "gui/ext/graphics/gpu/raw/gpu_w13_res.bin",
            nativeLibraryGroupId = "genericui-ext-gpu"
        )
        expect(RC.getString(resId)).toEqual("gpu_w13_res")
        expect(RC.getString(resId, "arg")).toEqual("gpu_w13_res")
        expect(RC.getColor(resId)).toEqual(RgbaColor.BLACK)
        expect(RC.getDimen(resId)).toBe(0f)
        expect(RC.getDrawable(resId)).toBeNull()
        expect(resId.canonicalRelativePath.startsWith("gui/")).toBe(true)

        expect(Resource.getString(resId, "fmt")).toEqual("gpu_w13_res")
        expect(Resource.getColor(resId)).toEqual(RgbaColor.BLACK)
        expect(Resource.getDimenPx(resId)).toBe(0f)
        expect(Resource.getInteger(resId)).toBe(0)
        expect(Resource.getBool(resId)).toBe(false)
        expect(Resource.getUrl(resId).isNotEmpty()).toBe(true)
        expect(Resource.getBytes(resId)).toBeNull()
        expect(Resource.openReadable(resId)).toBeNull()
        expect(Resource.openStream(resId)).toBeNull()
        expect(Resource.getImageBuffer(resId)).toBeNotNull()
    }

    it("covers VKContext, GLContext, and GpuOffscreenContext interface default implementations cleanly", timeoutMs = 10_000L) {
        val minVkImpl = Wave13MinimalVKContext()
        val vk: VKContext = minVkImpl
        expect(vk.backendType).toBe(GpuBackendType.VULKAN)
        expect(vk.acceleration).toBe(GpuAcceleration.SOFTWARE)

        vk.beginRenderPass()
        expect(minVkImpl.lastRenderPass).toBeNotNull()
        vk.setViewport(1f, 2f, 32f, 32f)
        expect(minVkImpl.lastViewport?.get(4)).toBe(0f)
        expect(minVkImpl.lastViewport?.get(5)).toBe(1f)

        val buf = vk.createBuffer(VKBufferDescriptor(16L, setOf(VKBufferUsage.VERTEX)))
        vk.writeBuffer(buf, byteArrayOf(1, 2, 3, 4))
        vk.writeBuffer(buf, floatArrayOf(1f, 2f))
        vk.createTexture(VKTextureDescriptor(4, 4))
        vk.createSampler()
        vk.createRenderTarget(8, 8)
        vk.bindVertexBuffer(buf)
        vk.bindIndexBuffer(buf)
        vk.draw(3)
        expect(minVkImpl.lastDrawArgs?.toList()).toEqual(listOf(3, 1, 0, 0))
        vk.drawIndexed(6)
        expect(minVkImpl.lastDrawIndexedArgs?.toList()).toEqual(listOf(6, 1, 0, 0, 0))
        vk.endRenderPass()

        val shaderMod = vk.createShaderModule(GpuShaderStageSource(ShaderType.COMPUTE, glsl450Source = "void main(){}"))
        val dummyPipe = VKComputePipeline(1L, "p")
        val dummyBg = VKBindGroup(1L)
        val throwingVkCalls: List<() -> Unit> = listOf(
            { vk.createComputePipeline(VKComputePipelineDescriptor(shaderMod)) },
            { vk.beginComputePass() },
            { vk.bindComputePipeline(dummyPipe) },
            { vk.bindComputeGroup(0, dummyBg) },
            { vk.pushComputeConstants(0, byteArrayOf(1)) },
            { vk.dispatchCompute(1) },
            { vk.dispatchComputeIndirect(buf) },
            { vk.copyBuffer(buf, 0L, buf, 0L, 4L) },
            { vk.fillBuffer(buf, 0L, 4L, 1) },
            { vk.readBufferBytes(buf, byteLength = 4) },
            { vk.readBufferFloats(buf, floatCount = 1) },
            { vk.readBufferInts(buf, intCount = 1) }
        )
        for (call in throwingVkCalls) {
            var threw = false
            try {
                call()
            } catch (_: IllegalStateException) {
                threw = true
            }
            expect(threw).toBe(true)
        }
        vk.destroyComputePipeline(dummyPipe)
        vk.computeMemoryBarrier()
        vk.endComputePass()
        vk.flushAndWaitCompute()
        expect(minVkImpl.waitIdleCalls).toBe(1)

        val readVk: VKContext = Wave13ReadbackVKContext(w13FloatBytes(3.5f, -1.25f))
        val fRead = readVk.readBufferFloats(buf, floatCount = 2)
        expect(fRead.size).toBe(2)
        expect(fRead[0]).toBe(3.5f)
        expect(fRead[1]).toBe(-1.25f)
        val iRead = readVk.readBufferInts(buf, intCount = 2)
        expect(iRead.size).toBe(2)
        expect(iRead[0]).toBe(3.5f.toRawBits())

        // GLContext defaults via minimal implementation
        val minGlImpl = Wave13MinimalGLContext()
        val gl: GLContext = minGlImpl
        expect(gl.backendType).toBe(GpuBackendType.OPENGL_ES)
        expect(gl.acceleration).toBe(GpuAcceleration.HARDWARE)
        gl.blendEquation()
        expect(minGlImpl.lastBlendEq).toBe(GLBlendEquation.FUNC_ADD)
        gl.createShader(GpuShaderStageSource(ShaderType.VERTEX, glslEs300Source = "void main(){/*es*/}"))
        expect(minGlImpl.createdShaderSource).toEqual("void main(){/*es*/}")
        gl.createShader(GpuShaderStageSource(ShaderType.FRAGMENT, glslEs300Source = "", glsl450Source = "void main(){/*450*/}"))
        expect(minGlImpl.createdShaderSource).toEqual("void main(){/*450*/}")
        val glProg = gl.createProgram(GLShader(1, ShaderType.VERTEX), GLShader(2, ShaderType.FRAGMENT))
        expect(gl.getUniformBlockIndex(glProg, "uBlock")).toBe(0)
        gl.uniformBlockBinding(glProg, 0, 0)
        gl.bindBufferBase(GLBufferTarget.UNIFORM_BUFFER, 0, null)
        val fbTex = gl.createTexture()
        gl.framebufferTexture2D(GLFramebufferTarget.FRAMEBUFFER, GLFramebufferAttachment.COLOR_ATTACHMENT0, GLTextureTarget.TEXTURE_2D, fbTex)
        expect(minGlImpl.lastFbLevel).toBe(0)
        expect(gl.checkFramebufferStatus()).toBe(com.nexustools.genericui.component.media.GLFramebufferStatus.COMPLETE)
        expect(gl.readPixels(0, 0, 2, 2).size).toBe(16)

        // GpuOffscreenContext branch variants (vkContext != null vs glContext != null vs neither + downloadBufferFloats)
        val offVk: GpuOffscreenContext = Wave13OffscreenContext(GpuBackendType.VULKAN, vkContext = minVkImpl)
        expect(offVk.graphicsExecutionMode).toBe(GpuExecutionMode.SOFTWARE)
        expect(offVk.computeExecutionMode).toBe(GpuExecutionMode.HARDWARE)
        expect(offVk.isHardwareGraphics).toBe(false)
        expect(offVk.isHardwareCompute).toBe(true)
        expect(offVk.computeCapabilities.computeSupported).toBe(true)

        val offGlImpl = Wave13OffscreenContext(GpuBackendType.OPENGL_ES, glContext = minGlImpl)
        val offGl: GpuOffscreenContext = offGlImpl
        expect(offGl.graphicsExecutionMode).toBe(GpuExecutionMode.HARDWARE)
        expect(offGl.computeExecutionMode).toBe(GpuExecutionMode.UNAVAILABLE)
        expect(offGl.isHardwareGraphics).toBe(true)
        expect(offGl.isHardwareCompute).toBe(false)
        offGl.createEmptyTexture(4, 4)
        expect(offGlImpl.lastCreatedFormat).toBe(PixelFormat.RGBA_8888)

        val offRead: GpuOffscreenContext = Wave13OffscreenContext(
            GpuBackendType.VULKAN,
            vkContext = minVkImpl,
            readbackBytes = w13FloatBytes(7.25f)
        )
        val dlFloats = offRead.downloadBufferFloats(GpuBuffer(1L, 4L, GpuBufferUsage.STORAGE, GpuBackendType.VULKAN), floatCount = 1)
        expect(dlFloats[0]).toBe(7.25f)
    }

    it("covers DesktopGLContextImpl and DesktopVKContextImpl edge rendering and shader paths", timeoutMs = 15_000L) {
        val gl = DesktopGLContextImpl(initialWidth = 24, initialHeight = 24)
        val vs = gl.createShader(
            GpuShaderStageSource(
                ShaderType.VERTEX,
                glslEs300Source = """
                    in vec3 aCustomOnly;
                    in vec4 skinIndex;
                    in vec4 skinWeight;
                    uniform mat4 uBoneMatrices[2];
                    void main() { gl_Position = vec4(aCustomOnly, 1.0); }
                """.trimIndent()
            )
        )
        val fsLiteral = gl.createShader(
            GpuShaderStageSource(
                ShaderType.FRAGMENT,
                glslEs300Source = "void main() { gl_FragColor = vec4(0.2, 0.4, 0.6, 1.0); }"
            )
        )
        val progLiteral = gl.createProgram(vs, fsLiteral)
        expect(gl.getAttribLocation(progLiteral, "aPosition")).toBe(0)
        expect(gl.getAttribLocation(progLiteral, "aColor")).toBe(3)

        val vsSingle = gl.createShader(
            GpuShaderStageSource(
                ShaderType.VERTEX,
                glslEs300Source = "in vec3 aOnly; void main() { gl_Position = vec4(aOnly, 1.0); }"
            )
        )
        val progSingleAttr = gl.createProgram(vsSingle, fsLiteral)
        expect(gl.getAttribLocation(progSingleAttr, "aColor")).toBe(1)

        val vbo = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, vbo)
        val verts = floatArrayOf(
            -0.8f, -0.8f, 0f,
            0.8f, -0.8f, 0f,
            0.0f, 0.8f, 0f
        )
        gl.bufferData(GLBufferTarget.ARRAY_BUFFER, verts, GLBufferUsage.STATIC_DRAW)
        gl.enableVertexAttribArray(0)
        gl.vertexAttribPointer(GLVertexAttribLayout(0, 3, GLDataType.FLOAT, false, 0, 0))

        // Skinning without uBindMatrix / uBindMatrixInverse, using uBoneMatrices[0]
        val siBuf = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, siBuf)
        gl.bufferData(GLBufferTarget.ARRAY_BUFFER, floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f), GLBufferUsage.STATIC_DRAW)
        val siLoc = gl.getAttribLocation(progLiteral, "skinIndex")
        gl.enableVertexAttribArray(siLoc)
        gl.vertexAttribPointer(GLVertexAttribLayout(siLoc, 4, GLDataType.FLOAT, false, 0, 0))

        val swBuf = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, swBuf)
        gl.bufferData(GLBufferTarget.ARRAY_BUFFER, floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f), GLBufferUsage.STATIC_DRAW)
        val swLoc = gl.getAttribLocation(progLiteral, "skinWeight")
        gl.enableVertexAttribArray(swLoc)
        gl.vertexAttribPointer(GLVertexAttribLayout(swLoc, 4, GLDataType.FLOAT, false, 0, 0))

        gl.useProgram(progLiteral)
        gl.getUniformLocation(progLiteral, "uBoneMatrices[0]")?.let { loc ->
            val id2 = FloatArray(32)
            id2[0] = 1f; id2[5] = 1f; id2[10] = 1f; id2[15] = 1f
            id2[16] = 1f; id2[21] = 1f; id2[26] = 1f; id2[31] = 1f
            gl.uniformMatrix4fv(loc, false, id2)
        }

        // Empty ELEMENT_ARRAY_BUFFER fallback + POINTS & LINES with empty floatUniforms literal color
        val emptyEbo = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ELEMENT_ARRAY_BUFFER, emptyEbo)
        gl.drawElements(GLPrimitive.TRIANGLES, 3, GLIndexType.UNSIGNED_SHORT, 0)

        val fsLiteralNoUniforms = gl.createShader(
            GpuShaderStageSource(
                ShaderType.FRAGMENT,
                glslEs300Source = "void main() { gl_FragColor = vec4(0.3, 0.6, 0.9, 1.0); }"
            )
        )
        val vsSimple = gl.createShader(
            GpuShaderStageSource(
                ShaderType.VERTEX,
                glslEs300Source = "attribute vec3 aPosition; void main() { gl_Position = vec4(aPosition, 1.0); }"
            )
        )
        val progNoUniforms = gl.createProgram(vsSimple, fsLiteralNoUniforms)
        gl.useProgram(progNoUniforms)
        gl.drawArrays(GLPrimitive.POINTS, 0, 3)
        gl.drawArrays(GLPrimitive.LINES, 0, 2)
        // >32 indices with maxVertexIdx >= indices.size
        gl.drawArrays(GLPrimitive.TRIANGLES, 50, 36)

        // Null program fallback + uDecay non-quad triangle + mipmap NEAREST & fractional LINEAR_MIPMAP_LINEAR
        gl.useProgram(null)
        gl.drawArrays(GLPrimitive.TRIANGLES, 0, 3)

        val tex = gl.createTexture()
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, tex)
        gl.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RGBA8, 16, 16, ByteArray(16 * 16 * 4) { -1 })
        gl.generateMipmap(GLTextureTarget.TEXTURE_2D)
        gl.texParameters(GLTextureTarget.TEXTURE_2D, GLTextureParameters(minFilter = GLTextureFilter.NEAREST))

        val vsTex = gl.createShader(
            GpuShaderStageSource(
                ShaderType.VERTEX,
                glslEs300Source = "in vec3 aPosition; in vec2 aTexCoord; void main() { gl_Position = vec4(aPosition, 1.0); }"
            )
        )
        val fsTex = gl.createShader(
            GpuShaderStageSource(
                ShaderType.FRAGMENT,
                glslEs300Source = "uniform sampler2D uTex; void main() { gl_FragColor = texture2D(uTex, vUv); }"
            )
        )
        val progTex = gl.createProgram(vsTex, fsTex)
        val uvBuf = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, uvBuf)
        gl.bufferData(GLBufferTarget.ARRAY_BUFFER, floatArrayOf(0f, 1f, 1f, 1f, 0f, 0f, 1f, 1f, 1f, 0f, 0f, 0f), GLBufferUsage.STATIC_DRAW)
        val uvLoc = gl.getAttribLocation(progTex, "aTexCoord")
        gl.enableVertexAttribArray(uvLoc)
        gl.vertexAttribPointer(GLVertexAttribLayout(uvLoc, 2, GLDataType.FLOAT, false, 0, 0))

        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, vbo)
        gl.bufferData(
            GLBufferTarget.ARRAY_BUFFER,
            floatArrayOf(
                -0.25f, 0.25f, 0f,
                0.25f, 0.25f, 0f,
                -0.25f, -0.25f, 0f,
                0.25f, 0.25f, 0f,
                0.25f, -0.25f, 0f,
                -0.25f, -0.25f, 0f
            ),
            GLBufferUsage.STATIC_DRAW
        )
        gl.enableVertexAttribArray(0)
        gl.vertexAttribPointer(GLVertexAttribLayout(0, 3, GLDataType.FLOAT, false, 0, 0))
        gl.useProgram(progTex)
        gl.drawArrays(GLPrimitive.TRIANGLES, 0, 6)

        gl.texParameters(GLTextureTarget.TEXTURE_2D, GLTextureParameters(minFilter = GLTextureFilter.LINEAR_MIPMAP_LINEAR))
        gl.drawArrays(GLPrimitive.TRIANGLES, 0, 6)

        val fsDecay = gl.createShader(
            GpuShaderStageSource(
                ShaderType.FRAGMENT,
                glslEs300Source = "uniform float uDecay; void main() { gl_FragColor = vec4(1.0, 1.0, 1.0, 1.0); }"
            )
        )
        val progDecay = gl.createProgram(vsTex, fsDecay)
        gl.useProgram(progDecay)
        gl.drawArrays(GLPrimitive.TRIANGLES, 0, 3)

        // DesktopVKContextImpl: same-size writeBuffer, OOB UNSIGNED_SHORT index, empty warp uniforms, ZERO/ONE_MINUS_SRC_ALPHA/ONE blends, >32 vertices
        val vk = DesktopVKContextImpl(initialWidth = 16, initialHeight = 16)
        val vkBuf = vk.createBuffer(VKBufferDescriptor(12L, setOf(VKBufferUsage.VERTEX, VKBufferUsage.INDEX)))
        vk.writeBuffer(vkBuf, floatArrayOf(1f, 2f, 3f), 0L)
        vk.writeBuffer(vkBuf, floatArrayOf(4f, 5f, 6f), 0L)

        val vkTex = vk.createTexture(VKTextureDescriptor(4, 4, VKTextureFormat.RGBA8_UNORM), ByteArray(64) { -1 })
        val vkSamp = vk.createSampler()
        val bg = vk.createBindGroup(VKBindGroupDescriptor(listOf(VKBindGroupEntry(0, texture = vkTex, sampler = vkSamp))))

        val vMod = vk.createShaderModule(GpuShaderStageSource(ShaderType.VERTEX, glsl450Source = "void main(){}"))
        val warpFrag = vk.createShaderModule(GpuShaderStageSource(ShaderType.FRAGMENT, glsl450Source = "uniform float uDecay; void main(){}"))
        val scalarFrag = vk.createShaderModule(GpuShaderStageSource(ShaderType.FRAGMENT, glsl450Source = "void main(){}"))

        val blendPipe = vk.createRenderPipeline(
            VKRenderPipelineDescriptor(
                vMod,
                scalarFrag,
                VKVertexLayout(16, listOf(VKVertexAttribute(0, 2, 0), VKVertexAttribute(1, 2, 8))),
                topology = VKPrimitiveTopology.TRIANGLE_LIST,
                blend = VKBlendState(enabled = true, srcColorFactor = GLBlendFactor.ONE_MINUS_SRC_ALPHA, dstColorFactor = GLBlendFactor.ZERO)
            )
        )
        val warpPipe = vk.createRenderPipeline(
            VKRenderPipelineDescriptor(
                vMod,
                warpFrag,
                VKVertexLayout(16, listOf(VKVertexAttribute(0, 2, 0), VKVertexAttribute(1, 2, 8))),
                topology = VKPrimitiveTopology.TRIANGLE_LIST,
                blend = VKBlendState(enabled = true, srcColorFactor = GLBlendFactor.CONSTANT_COLOR, dstColorFactor = GLBlendFactor.CONSTANT_COLOR)
            )
        )
        val nonAlignedVerts = floatArrayOf(
            -0.5f, -0.5f, 0f, 0f,
            0.5f, -0.4f, 1f, 0f,
            0.1f, 0.5f, 0.5f, 1f
        )
        val triBuf = vk.createBuffer(VKBufferDescriptor((nonAlignedVerts.size * 4).toLong(), setOf(VKBufferUsage.VERTEX)))
        vk.writeBuffer(triBuf, nonAlignedVerts, 0L)

        val shortIdxBuf = vk.createBuffer(VKBufferDescriptor(2L, setOf(VKBufferUsage.INDEX)))
        vk.writeBuffer(shortIdxBuf, byteArrayOf(0, 0), 0L)

        vk.beginRenderPass()
        vk.bindPipeline(blendPipe)
        vk.bindVertexBuffer(triBuf, 0, 0L)
        vk.bindIndexBuffer(shortIdxBuf, GLIndexType.UNSIGNED_SHORT, 0L)
        vk.drawIndexed(3)
        vk.draw(36, 1, 50, 0)

        vk.bindPipeline(warpPipe)
        vk.setBindGroup(0, bg)
        vk.pushConstants(warpPipe, FloatArray(0))
        vk.draw(3)
        vk.endRenderPass()
        expect(vk.readPixels(0, 0, 4, 4).size).toBe(64)
    }

    it("covers SoftwareVulkanComputeContext, VBlankWatcher, SwingAbstractCanvasImpl, and LwjglVulkanComputeContext safe guards", timeoutMs = 20_000L) {
        VBlankWatcher.reset()
        Animator.cancelAllAnimations()
        try {
            // SoftwareVulkanComputeContext isAxpyKernel final return false (3 buffers + 8-byte push constants, non-axpy shader)
            val swVk = SoftwareVulkanComputeContext()
            val b0 = swVk.createBuffer(VKBufferDescriptor(16L, setOf(VKBufferUsage.STORAGE)))
            val b1 = swVk.createBuffer(VKBufferDescriptor(16L, setOf(VKBufferUsage.STORAGE)))
            val b2 = swVk.createBuffer(VKBufferDescriptor(16L, setOf(VKBufferUsage.STORAGE)))
            val nonAxpyShader = swVk.createShaderModule(GpuShaderStageSource(ShaderType.COMPUTE, glsl450Source = "void main(){ int x = 1; }"))
            val nonAxpyPipe = swVk.createComputePipeline(VKComputePipelineDescriptor(nonAxpyShader, label = "plain"))
            val nonAxpyBg = swVk.createBindGroup(VKBindGroupDescriptor(listOf(VKBindGroupEntry(0, buffer = b0), VKBindGroupEntry(1, buffer = b1), VKBindGroupEntry(2, buffer = b2))))
            swVk.beginComputePass()
            swVk.bindComputePipeline(nonAxpyPipe)
            swVk.bindComputeGroup(0, nonAxpyBg)
            swVk.pushComputeConstants(0, ByteArray(8))
            swVk.dispatchCompute(1)
            swVk.endComputePass()

            // GpuDoubleBufferedSurface ensureFrontBgraBuffer
            val offCtx = GpuDevice.acquireOffscreenContext(preferVulkan = false)
            val surf = GpuDoubleBufferedSurface(4, 4, offCtx)
            try {
                expect(surf.ensureFrontBgraBuffer().size).toEqual(4 * 4 * 4)
                surf.clearBackBuffer(1, 1, 3, 3, RgbaColor.GREEN)
                surf.swapBuffers()
                expect(surf.presentFrontBgraBytes().size).toEqual(4 * 4 * 4)
            } finally {
                surf.dispose()
            }

            // VBlankWatcher: dispose subscription inside callback + Swing EDT repaint
            var sub: com.nexustools.genericui.component.media.VBlankSubscription? = null
            sub = VBlankWatcher.watch(VBlankFrameListener { _, _, _ -> sub?.dispose() })
            Animator.stepFrame(16.0)
            Animator.stepFrame(16.0)

            val swingCanvas = Wave13SwingCanvas()
            try {
                val panel = JPanel()
                panel.add(swingCanvas.nativeWidget)
                swingCanvas.setVBlankLoopActive(true) { }
                SwingUtilities.invokeAndWait {
                    Animator.stepFrame(16.0)
                }
                swingCanvas.nativeWidget.dispatchEvent(
                    HierarchyEvent(swingCanvas.nativeWidget, HierarchyEvent.HIERARCHY_CHANGED, swingCanvas.nativeWidget, panel, HierarchyEvent.SHOWING_CHANGED.toLong())
                )
                val iface: AbstractCanvasNativeImpl<*, *> = swingCanvas
                expect(iface.captureFrameToJpeg().isNotEmpty()).toBe(true)
            } finally {
                swingCanvas.setVBlankLoopActive(false) {}
                swingCanvas.dispose()
            }

            // SwingLwjglGpuContext missing shader module error (pure Kotlin guard with SoftwareVulkanComputeContext)
            val swingLwjglVk = SwingLwjglGpuContext(
                backendType = GpuBackendType.VULKAN,
                vkContext = swVk
            )
            expect(
                runCatching {
                    swingLwjglVk.dispatchCompute(
                        GpuShaderProgram(999L, "", "", GpuShaderStage.COMPUTE, GpuBackendType.VULKAN, vulkanModuleHandle = 999L),
                        emptyMap(),
                        groupX = 1
                    )
                }.isFailure
            ).toBe(true)

            // LwjglVulkanComputeContext safe guards, descriptor cache hit, pending readback/close, and forceSoftwareDevice path
            try {
                val swOnly = LwjglVulkanComputeContext(forceSoftwareDevice = true)
                swOnly.close()
            } catch (_: Throwable) {
            }

            val ctx = GpuComputeFactory.createComputeContext(forceSoftware = false)
            try {
                if (ctx is LwjglVulkanComputeContext) {
                    // Flush when not recording (no-op)
                    ctx.flushAndWaitCompute()
                    // Zero-count dispatch early return
                    ctx.dispatchCompute(0, 1, 1)

                    val bufA = ctx.createBuffer(VKBufferDescriptor(16L, setOf(VKBufferUsage.STORAGE, VKBufferUsage.COPY_DST, VKBufferUsage.COPY_SRC)))
                    val bufB = ctx.createBuffer(VKBufferDescriptor(16L, setOf(VKBufferUsage.STORAGE, VKBufferUsage.COPY_DST, VKBufferUsage.COPY_SRC)))
                    val bufOut = ctx.createBuffer(VKBufferDescriptor(16L, setOf(VKBufferUsage.STORAGE, VKBufferUsage.COPY_DST, VKBufferUsage.COPY_SRC)))
                    val indBuf = ctx.createBuffer(VKBufferDescriptor(16L, setOf(VKBufferUsage.STORAGE, VKBufferUsage.COPY_DST)))

                    // Indirect dispatch without bound pipeline -> throws IllegalStateException
                    val noPipeInd = runCatching { ctx.dispatchComputeIndirect(indBuf, 0L) }.isFailure
                    expect(noPipeInd).toBe(true)

                    // Unknown buffer copy/fill/readback early returns
                    val ghostBuf = VKBuffer(999999L, 16L, emptySet())
                    ctx.copyBuffer(ghostBuf, 0L, bufOut, 0L, 4L)
                    ctx.copyBuffer(bufA, 0L, ghostBuf, 0L, 4L)
                    ctx.fillBuffer(ghostBuf, 0L, 4L, 1)
                    expect(ctx.readBufferBytes(bufOut, 0L, 0).size).toBe(0)
                    expect(ctx.readBufferBytes(ghostBuf, 0L, 4).size).toBe(0)
                    expect(ctx.readBufferBytes(bufOut, 999999L, 4).size).toBe(0)

                    val shader = ctx.createShaderModule(GpuShaderStageSource(ShaderType.COMPUTE, spirvBytes = GpuTestComputeSpirv.AXPY_SPIRV))
                    val pipe = ctx.createComputePipeline(
                        VKComputePipelineDescriptor(
                            computeShader = shader,
                            bindings = listOf(
                                VKBindingLayout(0, VKBindingType.STORAGE_BUFFER),
                                VKBindingLayout(1, VKBindingType.STORAGE_BUFFER),
                                VKBindingLayout(2, VKBindingType.STORAGE_BUFFER)
                            ),
                            pushConstantSizeBytes = 8,
                            label = "w13-cache"
                        )
                    )
                    val bg = ctx.createBindGroup(
                        VKBindGroupDescriptor(
                            listOf(
                                VKBindGroupEntry(0, buffer = bufA),
                                VKBindGroupEntry(1, buffer = bufB),
                                VKBindGroupEntry(2, buffer = bufOut)
                            )
                        )
                    )

                    ctx.writeBuffer(bufA, floatArrayOf(1f, 2f, 3f, 4f))
                    ctx.writeBuffer(bufB, floatArrayOf(5f, 6f, 7f, 8f))
                    ctx.beginComputePass("w13")
                    ctx.bindComputePipeline(pipe)
                    ctx.bindComputeGroup(0, bg)
                    ctx.pushComputeConstants(0, GpuTestComputeSpirv.axpyPushConstants(1f, 4))
                    ctx.dispatchCompute(1)
                    // Second dispatch with same pipeline+bindGroup exercises CachedDescriptorSetKey equality & cache hit
                    ctx.dispatchCompute(1)
                    ctx.endComputePass()

                    // readBufferBytes while hasPendingCommands == true auto-flushes
                    val bytes = ctx.readBufferBytes(bufOut, 0L, 16)
                    expect(bytes.size).toBe(16)

                    // Error paths with valid pipeline bound: unknown bindGroup and bindGroup with unknown buffer
                    ctx.bindComputeGroup(0, VKBindGroup(999998L))
                    expect(runCatching { ctx.dispatchCompute(1) }.isFailure).toBe(true)

                    val badBufBg = ctx.createBindGroup(VKBindGroupDescriptor(listOf(VKBindGroupEntry(0, buffer = ghostBuf))))
                    ctx.bindComputeGroup(0, badBufBg)
                    expect(runCatching { ctx.dispatchCompute(1) }.isFailure).toBe(true)
                    ctx.destroyBindGroup(badBufBg)

                    // Leave pending fillBuffer command to exercise flush-in-close and idempotent double-close
                    ctx.fillBuffer(bufOut, 0L, 4L, 0x11223344)
                    ctx.close()
                    ctx.close()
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
