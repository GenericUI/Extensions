package com.nexustools.genericui.component.media

import com.nexustools.genericui.ext.gpu.GpuAcceleration
import com.nexustools.genericui.ext.gpu.GpuBackendType

/**
 * Typed WebGPU / Vulkan rendering and compute context interface.
 */
interface VKContext : GpuRenderContext {
    override val backendType: GpuBackendType
        get() = GpuBackendType.VULKAN
    val contextInfo: VKContextInfo
    override val acceleration: GpuAcceleration
        get() = contextInfo.acceleration
    val swapchainWidth: Int
    val swapchainHeight: Int
    val currentImageIndex: Int

    fun beginRenderPass(descriptor: VKRenderPassDescriptor = VKRenderPassDescriptor())
    fun endRenderPass()

    fun setViewport(x: Float, y: Float, width: Float, height: Float, minDepth: Float = 0f, maxDepth: Float = 1f)
    fun setScissor(x: Int, y: Int, width: Int, height: Int)

    fun createShaderModule(source: GpuShaderStageSource): VKShaderModule
    fun destroyShaderModule(module: VKShaderModule)

    fun createRenderPipeline(descriptor: VKRenderPipelineDescriptor): VKPipeline
    fun bindPipeline(pipeline: VKPipeline)
    fun destroyPipeline(pipeline: VKPipeline)

    fun createBuffer(descriptor: VKBufferDescriptor): VKBuffer
    fun writeBuffer(buffer: VKBuffer, data: ByteArray, offsetBytes: Long = 0L)
    fun writeBuffer(buffer: VKBuffer, data: FloatArray, offsetBytes: Long = 0L)
    fun destroyBuffer(buffer: VKBuffer)

    fun createTexture(descriptor: VKTextureDescriptor, initialRgbaBytes: ByteArray? = null): VKTexture
    fun writeTexture(texture: VKTexture, width: Int, height: Int, rgbaBytes: ByteArray)
    fun destroyTexture(texture: VKTexture)

    fun createSampler(descriptor: VKSamplerDescriptor = VKSamplerDescriptor()): VKSampler
    fun destroySampler(sampler: VKSampler)

    fun createRenderTarget(width: Int, height: Int, format: VKTextureFormat = VKTextureFormat.RGBA8_UNORM): VKRenderTarget
    fun destroyRenderTarget(target: VKRenderTarget)

    fun createBindGroup(descriptor: VKBindGroupDescriptor): VKBindGroup
    fun setBindGroup(index: Int, bindGroup: VKBindGroup)
    fun destroyBindGroup(bindGroup: VKBindGroup)

    fun bindVertexBuffer(buffer: VKBuffer, binding: Int = 0, offsetBytes: Long = 0L)
    fun bindIndexBuffer(buffer: VKBuffer, indexType: GLIndexType = GLIndexType.UNSIGNED_INT, offsetBytes: Long = 0L)
    fun pushConstants(pipeline: VKPipeline, values: FloatArray)

    fun draw(vertexCount: Int, instanceCount: Int = 1, firstVertex: Int = 0, firstInstance: Int = 0)
    fun drawIndexed(indexCount: Int, instanceCount: Int = 1, firstIndex: Int = 0, vertexOffset: Int = 0, firstInstance: Int = 0)

    fun readPixels(x: Int, y: Int, width: Int, height: Int): ByteArray
    fun waitIdle()

    fun createComputePipeline(descriptor: VKComputePipelineDescriptor): VKComputePipeline {
        throw IllegalStateException("Compute pipelines are not supported on ${contextInfo.backend}")
    }

    fun destroyComputePipeline(pipeline: VKComputePipeline) {}

    fun beginComputePass(label: String? = null) {
        throw IllegalStateException("Compute passes are not supported on ${contextInfo.backend}")
    }

    fun bindComputePipeline(pipeline: VKComputePipeline) {
        throw IllegalStateException("Compute pipelines are not supported on ${contextInfo.backend}")
    }

    fun bindComputeGroup(groupIndex: Int, bindGroup: VKBindGroup, dynamicOffsets: IntArray = IntArray(0)) {
        throw IllegalStateException("Compute bind groups are not supported on ${contextInfo.backend}")
    }

    fun pushComputeConstants(offsetBytes: Int, data: ByteArray) {
        throw IllegalStateException("Compute push constants are not supported on ${contextInfo.backend}")
    }

    fun dispatchCompute(groupCountX: Int, groupCountY: Int = 1, groupCountZ: Int = 1) {
        throw IllegalStateException("Compute dispatch is not supported on ${contextInfo.backend}")
    }

    fun dispatchComputeIndirect(indirectBuffer: VKBuffer, offsetBytes: Long = 0L) {
        throw IllegalStateException("Indirect compute dispatch is not supported on ${contextInfo.backend}")
    }

    fun computeMemoryBarrier(scope: VKMemoryBarrierScope = VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ) {}

    fun endComputePass() {}

    fun copyBuffer(src: VKBuffer, srcOffset: Long, dst: VKBuffer, dstOffset: Long, byteLength: Long) {
        throw IllegalStateException("Buffer copy is not supported on ${contextInfo.backend}")
    }

    fun fillBuffer(dst: VKBuffer, dstOffset: Long, byteLength: Long, uint32Pattern: Int) {
        throw IllegalStateException("Buffer fill is not supported on ${contextInfo.backend}")
    }

    fun readBufferBytes(buffer: VKBuffer, offsetBytes: Long = 0L, byteLength: Int): ByteArray {
        throw IllegalStateException("Buffer readback is not supported on ${contextInfo.backend}")
    }

    fun readBufferFloats(buffer: VKBuffer, offsetBytes: Long = 0L, floatCount: Int): FloatArray {
        val bytes = readBufferBytes(buffer, offsetBytes, floatCount * 4)
        return FloatArray(floatCount) { i ->
            val o = i * 4
            val bits = (bytes[o].toInt() and 0xFF) or
                ((bytes[o + 1].toInt() and 0xFF) shl 8) or
                ((bytes[o + 2].toInt() and 0xFF) shl 16) or
                ((bytes[o + 3].toInt() and 0xFF) shl 24)
            Float.fromBits(bits)
        }
    }

    fun readBufferInts(buffer: VKBuffer, offsetBytes: Long = 0L, intCount: Int): IntArray {
        val bytes = readBufferBytes(buffer, offsetBytes, intCount * 4)
        return IntArray(intCount) { i ->
            val o = i * 4
            (bytes[o].toInt() and 0xFF) or
                ((bytes[o + 1].toInt() and 0xFF) shl 8) or
                ((bytes[o + 2].toInt() and 0xFF) shl 16) or
                ((bytes[o + 3].toInt() and 0xFF) shl 24)
        }
    }

    fun flushAndWaitCompute() {
        waitIdle()
    }
}
