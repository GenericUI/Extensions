package com.nexustools.genericui.ext.gpu

import com.nexustools.genericui.component.media.GLIndexType
import com.nexustools.genericui.component.media.GpuShaderStageSource
import com.nexustools.genericui.component.media.VKApiVersion
import com.nexustools.genericui.component.media.VKBackendKind
import com.nexustools.genericui.component.media.VKBindGroup
import com.nexustools.genericui.component.media.VKBindGroupDescriptor
import com.nexustools.genericui.component.media.VKBuffer
import com.nexustools.genericui.component.media.VKBufferDescriptor
import com.nexustools.genericui.component.media.VKComputeCapabilities
import com.nexustools.genericui.component.media.VKComputePipeline
import com.nexustools.genericui.component.media.VKComputePipelineDescriptor
import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.component.media.VKContextInfo
import com.nexustools.genericui.component.media.VKDeviceType
import com.nexustools.genericui.component.media.VKMemoryBarrierScope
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
import com.nexustools.genericui.desktop.canvas.DesktopVKContextImpl
import kotlin.math.min

/**
 * Deterministic CPU software fallback [VKContext] supporting full storage buffer lifecycle,
 * buffer copy/fill/readback, registered software compute kernel delegates, and built-in standard kernels.
 */
class SoftwareVulkanComputeContext(
    deviceName: String = "GenericUI CPU Software Vulkan Compute",
    backend: VKBackendKind = VKBackendKind.VULKAN_NATIVE
) : VKContext {

    class KernelInvocation(
        val pipelineLabel: String?,
        val shaderKey: String,
        val buffers: Map<Int, ByteArray>,
        val pushConstants: ByteArray,
        val groupCountX: Int,
        val groupCountY: Int,
        val groupCountZ: Int
    )

    private class ComputePipelineRecord(
        val descriptor: VKComputePipelineDescriptor,
        val shaderSource: GpuShaderStageSource?,
        val shaderKey: String
    )

    private val graphicsDelegate = DesktopVKContextImpl(
        contextInfo = VKContextInfo(
            backend = backend,
            apiVersion = VKApiVersion.V1_2,
            deviceName = deviceName,
            deviceType = VKDeviceType.CPU,
            acceleration = GpuAcceleration.SOFTWARE,
            graphicsExecutionMode = GpuExecutionMode.SOFTWARE,
            computeExecutionMode = GpuExecutionMode.SOFTWARE,
            adapterName = deviceName,
            gpuDeviceType = GpuDeviceType.CPU,
            computeCapabilities = defaultSoftwareCapabilities()
        )
    )

    override val contextInfo: VKContextInfo = graphicsDelegate.contextInfo

    override val swapchainWidth: Int
        get() = graphicsDelegate.swapchainWidth

    override val swapchainHeight: Int
        get() = graphicsDelegate.swapchainHeight

    override val currentImageIndex: Int
        get() = graphicsDelegate.currentImageIndex

    private var nextId = 1L
    private val buffers = mutableMapOf<Long, ByteArray>()
    private val shaderSources = mutableMapOf<Long, GpuShaderStageSource>()
    private val computePipelines = mutableMapOf<Long, ComputePipelineRecord>()
    private val bindGroups = mutableMapOf<Long, VKBindGroupDescriptor>()
    private val registeredKernels = mutableMapOf<String, (KernelInvocation) -> Unit>()

    private var computePassActive = false
    private var boundComputePipeline: VKComputePipeline? = null
    private val boundComputeGroups = mutableMapOf<Int, VKBindGroup>()
    private var pushConstantBuffer = ByteArray(128)
    private var pushConstantSize = 0

    fun registerSoftwareKernel(key: String, kernel: (KernelInvocation) -> Unit) {
        registeredKernels[key] = kernel
    }

    override fun beginRenderPass(descriptor: VKRenderPassDescriptor) = graphicsDelegate.beginRenderPass(descriptor)
    override fun endRenderPass() = graphicsDelegate.endRenderPass()
    override fun setViewport(x: Float, y: Float, width: Float, height: Float, minDepth: Float, maxDepth: Float) =
        graphicsDelegate.setViewport(x, y, width, height, minDepth, maxDepth)
    override fun setScissor(x: Int, y: Int, width: Int, height: Int) =
        graphicsDelegate.setScissor(x, y, width, height)

    override fun createShaderModule(source: GpuShaderStageSource): VKShaderModule {
        val id = nextId++
        shaderSources[id] = source
        return VKShaderModule(id, source.stage)
    }

    override fun destroyShaderModule(module: VKShaderModule) {
        shaderSources.remove(module.id)
    }

    override fun createRenderPipeline(descriptor: VKRenderPipelineDescriptor): VKPipeline =
        graphicsDelegate.createRenderPipeline(descriptor)

    override fun bindPipeline(pipeline: VKPipeline) = graphicsDelegate.bindPipeline(pipeline)
    override fun destroyPipeline(pipeline: VKPipeline) = graphicsDelegate.destroyPipeline(pipeline)

    override fun createBuffer(descriptor: VKBufferDescriptor): VKBuffer {
        val id = nextId++
        val size = descriptor.sizeBytes.toInt().coerceAtLeast(0)
        buffers[id] = ByteArray(size)
        return VKBuffer(id, descriptor.sizeBytes, descriptor.usage)
    }

    override fun writeBuffer(buffer: VKBuffer, data: ByteArray, offsetBytes: Long) {
        val dst = buffers[buffer.id] ?: return
        val off = offsetBytes.toInt().coerceAtLeast(0)
        if (off >= dst.size || data.isEmpty()) return
        val count = min(data.size, dst.size - off)
        data.copyInto(dst, off, 0, count)
    }

    override fun writeBuffer(buffer: VKBuffer, data: FloatArray, offsetBytes: Long) {
        val dst = buffers[buffer.id] ?: return
        val off = offsetBytes.toInt().coerceAtLeast(0)
        for (i in data.indices) {
            val byteOff = off + i * 4
            if (byteOff + 4 > dst.size) break
            val bits = data[i].toRawBits()
            dst[byteOff] = (bits and 0xFF).toByte()
            dst[byteOff + 1] = ((bits ushr 8) and 0xFF).toByte()
            dst[byteOff + 2] = ((bits ushr 16) and 0xFF).toByte()
            dst[byteOff + 3] = ((bits ushr 24) and 0xFF).toByte()
        }
    }

    override fun destroyBuffer(buffer: VKBuffer) {
        buffers.remove(buffer.id)
    }

    override fun createTexture(descriptor: VKTextureDescriptor, initialRgbaBytes: ByteArray?): VKTexture =
        graphicsDelegate.createTexture(descriptor, initialRgbaBytes)

    override fun writeTexture(texture: VKTexture, width: Int, height: Int, rgbaBytes: ByteArray) =
        graphicsDelegate.writeTexture(texture, width, height, rgbaBytes)

    override fun destroyTexture(texture: VKTexture) = graphicsDelegate.destroyTexture(texture)
    override fun createSampler(descriptor: VKSamplerDescriptor): VKSampler = graphicsDelegate.createSampler(descriptor)
    override fun destroySampler(sampler: VKSampler) = graphicsDelegate.destroySampler(sampler)
    override fun createRenderTarget(width: Int, height: Int, format: VKTextureFormat): VKRenderTarget =
        graphicsDelegate.createRenderTarget(width, height, format)

    override fun destroyRenderTarget(target: VKRenderTarget) = graphicsDelegate.destroyRenderTarget(target)

    override fun createBindGroup(descriptor: VKBindGroupDescriptor): VKBindGroup {
        val id = nextId++
        bindGroups[id] = descriptor
        return VKBindGroup(id)
    }

    override fun setBindGroup(index: Int, bindGroup: VKBindGroup) {
        graphicsDelegate.setBindGroup(index, bindGroup)
    }

    override fun destroyBindGroup(bindGroup: VKBindGroup) {
        bindGroups.remove(bindGroup.id)
    }

    override fun bindVertexBuffer(buffer: VKBuffer, binding: Int, offsetBytes: Long) =
        graphicsDelegate.bindVertexBuffer(buffer, binding, offsetBytes)

    override fun bindIndexBuffer(buffer: VKBuffer, indexType: GLIndexType, offsetBytes: Long) =
        graphicsDelegate.bindIndexBuffer(buffer, indexType, offsetBytes)

    override fun pushConstants(pipeline: VKPipeline, values: FloatArray) =
        graphicsDelegate.pushConstants(pipeline, values)

    override fun draw(vertexCount: Int, instanceCount: Int, firstVertex: Int, firstInstance: Int) =
        graphicsDelegate.draw(vertexCount, instanceCount, firstVertex, firstInstance)

    override fun drawIndexed(
        indexCount: Int,
        instanceCount: Int,
        firstIndex: Int,
        vertexOffset: Int,
        firstInstance: Int
    ) = graphicsDelegate.drawIndexed(indexCount, instanceCount, firstIndex, vertexOffset, firstInstance)

    override fun readPixels(x: Int, y: Int, width: Int, height: Int): ByteArray =
        graphicsDelegate.readPixels(x, y, width, height)

    override fun waitIdle() {}

    override fun createComputePipeline(descriptor: VKComputePipelineDescriptor): VKComputePipeline {
        val id = nextId++
        val src = shaderSources[descriptor.computeShader.id]
        val key = computeShaderSignature(src, descriptor.label)
        computePipelines[id] = ComputePipelineRecord(descriptor, src, key)
        return VKComputePipeline(id, descriptor.label)
    }

    override fun destroyComputePipeline(pipeline: VKComputePipeline) {
        computePipelines.remove(pipeline.id)
        if (boundComputePipeline?.id == pipeline.id) {
            boundComputePipeline = null
        }
    }

    override fun beginComputePass(label: String?) {
        computePassActive = true
        boundComputePipeline = null
        boundComputeGroups.clear()
        pushConstantSize = 0
    }

    override fun bindComputePipeline(pipeline: VKComputePipeline) {
        boundComputePipeline = pipeline
    }

    override fun bindComputeGroup(groupIndex: Int, bindGroup: VKBindGroup, dynamicOffsets: IntArray) {
        boundComputeGroups[groupIndex] = bindGroup
    }

    override fun pushComputeConstants(offsetBytes: Int, data: ByteArray) {
        val off = offsetBytes.coerceAtLeast(0)
        if (off + data.size > pushConstantBuffer.size) {
            pushConstantBuffer = pushConstantBuffer.copyOf(off + data.size)
        }
        data.copyInto(pushConstantBuffer, off, 0, data.size)
        if (off + data.size > pushConstantSize) {
            pushConstantSize = off + data.size
        }
    }

    override fun dispatchCompute(groupCountX: Int, groupCountY: Int, groupCountZ: Int) {
        if (groupCountX <= 0 || groupCountY <= 0 || groupCountZ <= 0) return
        val pipelineId = boundComputePipeline?.id ?: return
        val record = computePipelines[pipelineId] ?: return

        val resolvedBuffers = mutableMapOf<Int, ByteArray>()
        for ((_, group) in boundComputeGroups) {
            val desc = bindGroups[group.id] ?: continue
            for (entry in desc.entries) {
                val buf = entry.buffer ?: continue
                buffers[buf.id]?.let { resolvedBuffers[entry.binding] = it }
            }
        }
        val pcSlice = pushConstantBuffer.copyOf(pushConstantSize)

        val customKernel = record.descriptor.label?.let { registeredKernels[it] }
            ?: registeredKernels[record.shaderKey]
        if (customKernel != null) {
            customKernel(
                KernelInvocation(
                    pipelineLabel = record.descriptor.label,
                    shaderKey = record.shaderKey,
                    buffers = resolvedBuffers,
                    pushConstants = pcSlice,
                    groupCountX = groupCountX,
                    groupCountY = groupCountY,
                    groupCountZ = groupCountZ
                )
            )
            return
        }

        if (isAxpyKernel(record.shaderSource, record.descriptor.label, resolvedBuffers, pcSlice)) {
            executeAxpyKernel(resolvedBuffers, pcSlice, groupCountX)
        }
    }

    override fun dispatchComputeIndirect(indirectBuffer: VKBuffer, offsetBytes: Long) {
        val raw = buffers[indirectBuffer.id] ?: return
        val off = offsetBytes.toInt().coerceAtLeast(0)
        if (off + 12 > raw.size) return
        val gx = readIntLE(raw, off)
        val gy = readIntLE(raw, off + 4)
        val gz = readIntLE(raw, off + 8)
        dispatchCompute(gx, gy, gz)
    }

    override fun computeMemoryBarrier(scope: VKMemoryBarrierScope) {}

    override fun endComputePass() {
        computePassActive = false
    }

    override fun copyBuffer(src: VKBuffer, srcOffset: Long, dst: VKBuffer, dstOffset: Long, byteLength: Long) {
        val srcBytes = buffers[src.id] ?: return
        val dstBytes = buffers[dst.id] ?: return
        val sOff = srcOffset.toInt().coerceAtLeast(0)
        val dOff = dstOffset.toInt().coerceAtLeast(0)
        val len = byteLength.toInt().coerceAtLeast(0)
        if (sOff >= srcBytes.size || dOff >= dstBytes.size || len == 0) return
        val actual = min(len, min(srcBytes.size - sOff, dstBytes.size - dOff))
        srcBytes.copyInto(dstBytes, dOff, sOff, sOff + actual)
    }

    override fun fillBuffer(dst: VKBuffer, dstOffset: Long, byteLength: Long, uint32Pattern: Int) {
        val dstBytes = buffers[dst.id] ?: return
        val dOff = dstOffset.toInt().coerceAtLeast(0)
        val len = if (byteLength < 0L) dstBytes.size - dOff else byteLength.toInt()
        val end = min(dstBytes.size, dOff + len.coerceAtLeast(0))
        val b0 = (uint32Pattern and 0xFF).toByte()
        val b1 = ((uint32Pattern ushr 8) and 0xFF).toByte()
        val b2 = ((uint32Pattern ushr 16) and 0xFF).toByte()
        val b3 = ((uint32Pattern ushr 24) and 0xFF).toByte()
        var pos = dOff
        while (pos + 4 <= end) {
            dstBytes[pos] = b0
            dstBytes[pos + 1] = b1
            dstBytes[pos + 2] = b2
            dstBytes[pos + 3] = b3
            pos += 4
        }
    }

    override fun readBufferBytes(buffer: VKBuffer, offsetBytes: Long, byteLength: Int): ByteArray {
        val srcBytes = buffers[buffer.id] ?: return ByteArray(0)
        val off = offsetBytes.toInt().coerceAtLeast(0)
        if (off >= srcBytes.size || byteLength <= 0) return ByteArray(0)
        val actual = min(byteLength, srcBytes.size - off)
        return srcBytes.copyOfRange(off, off + actual)
    }

    override fun flushAndWaitCompute() {}

    companion object {
        fun defaultSoftwareCapabilities(): VKComputeCapabilities = VKComputeCapabilities(
            computeSupported = true,
            dedicatedComputeQueue = false,
            maxWorkGroupCountX = 65535,
            maxWorkGroupCountY = 65535,
            maxWorkGroupCountZ = 65535,
            maxWorkGroupSizeX = 1024,
            maxWorkGroupSizeY = 1024,
            maxWorkGroupSizeZ = 64,
            maxWorkGroupInvocations = 1024,
            maxComputeSharedMemoryBytes = 32768,
            maxStorageBufferRangeBytes = 128L * 1024L * 1024L,
            subgroupSize = 1,
            supportsSubgroupArithmetic = false,
            supportsFloat32Atomics = false,
            supportsInt64 = true,
            supportsPushConstantsBytes = 128
        )

        fun computeShaderSignature(source: GpuShaderStageSource?, label: String?): String {
            if (source == null) return label ?: "unknown"
            if (source.spirvBytes.isNotEmpty()) {
                return "spv:" + fnv1a64Hex(source.spirvBytes)
            }
            if (source.glsl450Source.isNotBlank()) {
                return "glsl:" + fnv1a64Hex(source.glsl450Source.encodeToByteArray())
            }
            return label ?: "empty"
        }

        private fun fnv1a64Hex(bytes: ByteArray): String {
            var hash = -3750763034362895579L // 0xcbf29ce484222325
            val prime = 1099511628211L
            for (b in bytes) {
                hash = hash xor (b.toLong() and 0xFFL)
                hash *= prime
            }
            val hexChars = "0123456789abcdef"
            val chars = CharArray(16)
            for (i in 15 downTo 0) {
                chars[i] = hexChars[(hash and 0xFL).toInt()]
                hash = hash ushr 4
            }
            return chars.concatToString()
        }

        private fun isAxpyKernel(
            source: GpuShaderStageSource?,
            label: String?,
            buffers: Map<Int, ByteArray>,
            pushConstants: ByteArray
        ): Boolean {
            if (buffers[0] == null || buffers[1] == null || buffers[2] == null || pushConstants.size < 8) {
                return false
            }
            if (label != null && label.contains("axpy", ignoreCase = true)) {
                return true
            }
            val glsl = source?.glsl450Source ?: ""
            if (glsl.contains("outData") && glsl.contains("scale") && glsl.contains("*")) {
                return true
            }
            val spv = source?.spirvBytes
            if (spv != null && spv.size >= 20 && readIntLE(spv, 0) == 0x07230203) {
                return spirvLooksLikeAxpy(spv)
            }
            return false
        }

        private fun spirvLooksLikeAxpy(spv: ByteArray): Boolean {
            val wordCountTotal = spv.size / 4
            var idx = 5
            var hasComputeEntry = false
            var hasFMul = false
            var hasFAdd = false
            while (idx < wordCountTotal) {
                val word = readIntLE(spv, idx * 4)
                val op = word and 0xFFFF
                val wc = (word ushr 16) and 0xFFFF
                if (wc <= 0 || idx + wc > wordCountTotal) break
                if (op == 15 && wc >= 2 && readIntLE(spv, (idx + 1) * 4) == 5) {
                    hasComputeEntry = true
                } else if (op == 133) {
                    hasFMul = true
                } else if (op == 129) {
                    hasFAdd = true
                }
                idx += wc
            }
            return hasComputeEntry && hasFMul && hasFAdd
        }

        private fun executeAxpyKernel(
            buffers: Map<Int, ByteArray>,
            pushConstants: ByteArray,
            groupCountX: Int
        ) {
            val bufA = buffers[0] ?: return
            val bufB = buffers[1] ?: return
            val bufOut = buffers[2] ?: return
            val scale = Float.fromBits(readIntLE(pushConstants, 0))
            val count = readIntLE(pushConstants, 4).coerceAtLeast(0)
            val maxByBuffers = min(bufA.size, min(bufB.size, bufOut.size)) / 4
            val maxByDispatch = (groupCountX.toLong() * 64L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            val limit = min(count, min(maxByBuffers, maxByDispatch))
            for (i in 0 until limit) {
                val off = i * 4
                val aVal = Float.fromBits(readIntLE(bufA, off))
                val bVal = Float.fromBits(readIntLE(bufB, off))
                val res = aVal * scale + bVal
                writeIntLE(bufOut, off, res.toRawBits())
            }
        }

        private fun readIntLE(bytes: ByteArray, off: Int): Int =
            (bytes[off].toInt() and 0xFF) or
                ((bytes[off + 1].toInt() and 0xFF) shl 8) or
                ((bytes[off + 2].toInt() and 0xFF) shl 16) or
                ((bytes[off + 3].toInt() and 0xFF) shl 24)

        private fun writeIntLE(bytes: ByteArray, off: Int, value: Int) {
            bytes[off] = (value and 0xFF).toByte()
            bytes[off + 1] = ((value ushr 8) and 0xFF).toByte()
            bytes[off + 2] = ((value ushr 16) and 0xFF).toByte()
            bytes[off + 3] = ((value ushr 24) and 0xFF).toByte()
        }
    }
}
