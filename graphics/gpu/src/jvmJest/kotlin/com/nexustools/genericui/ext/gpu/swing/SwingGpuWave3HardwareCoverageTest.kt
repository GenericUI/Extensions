package com.nexustools.genericui.ext.gpu.swing

import com.nexustools.genericui.component.media.GpuShaderStageSource
import com.nexustools.genericui.component.media.VKBindGroupDescriptor
import com.nexustools.genericui.component.media.VKBindGroupEntry
import com.nexustools.genericui.component.media.VKBindingLayout
import com.nexustools.genericui.component.media.VKBindingType
import com.nexustools.genericui.component.media.VKBufferDescriptor
import com.nexustools.genericui.component.media.VKBufferUsage
import com.nexustools.genericui.component.media.VKComputePipelineDescriptor
import com.nexustools.genericui.component.media.VKMemoryBarrierScope
import com.nexustools.genericui.enums.media.ShaderType
import com.nexustools.genericui.ext.gpu.GpuComputeFactory
import com.nexustools.genericui.ext.gpu.GpuDevice
import com.nexustools.genericui.ext.gpu.GpuTestComputeSpirv
import com.nexustools.genericui.swing.SwingAbstractCanvasImpl
import com.nexustools.genericui.swing.SwingVKContextImpl
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import javax.swing.JPanel

private class Wave3SwingCanvasImpl(
    private val vk: SwingVKContextImpl = SwingVKContextImpl(initialWidth = 8, initialHeight = 8),
    panel: JPanel = JPanel().apply { setBounds(0, 0, 8, 8) }
) : SwingAbstractCanvasImpl<SwingVKContextImpl>(panel) {
    override fun getRenderingContext(): SwingVKContextImpl = vk
    fun exerciseProtectedProps() {
        vblankActive = true
        vblankCallback = { }
        passThroughFlag = true
    }
}

@JestSuite
val swingGpuWave3HardwareCoverageSuite: JestSuiteNode = jestSuite("SwingGpuWave3HardwareCoverageTest") {

    it("covers LwjglVulkanComputeContext writeBuffer(ByteArray), copyBuffer, all memory barriers, dispatchComputeIndirect, and waitIdle", timeoutMs = 20_000L) {
        val ctx = GpuComputeFactory.createComputeContext(forceSoftware = false)
        try {
            val count = 64
            val byteSize = count.toLong() * 4L
            val bufA = ctx.createBuffer(VKBufferDescriptor(byteSize, setOf(VKBufferUsage.STORAGE, VKBufferUsage.COPY_DST, VKBufferUsage.COPY_SRC)))
            val bufB = ctx.createBuffer(VKBufferDescriptor(byteSize, setOf(VKBufferUsage.STORAGE, VKBufferUsage.COPY_DST, VKBufferUsage.COPY_SRC)))
            val bufOut = ctx.createBuffer(VKBufferDescriptor(byteSize, setOf(VKBufferUsage.STORAGE, VKBufferUsage.COPY_DST, VKBufferUsage.COPY_SRC)))
            val bufCopy = ctx.createBuffer(VKBufferDescriptor(byteSize, setOf(VKBufferUsage.STORAGE, VKBufferUsage.COPY_DST, VKBufferUsage.COPY_SRC)))
            val indirectBuf = ctx.createBuffer(VKBufferDescriptor(16L, setOf(VKBufferUsage.STORAGE, VKBufferUsage.COPY_DST)))

            // Write ByteArray for floats and indirect dispatch args (1, 1, 1) in little-endian uint32
            val aFloats = FloatArray(count) { i -> (i + 1).toFloat() }
            val aBytes = ByteArray(byteSize.toInt())
            for (i in 0 until count) {
                val bits = aFloats[i].toRawBits()
                val off = i * 4
                aBytes[off] = (bits and 0xFF).toByte()
                aBytes[off + 1] = ((bits ushr 8) and 0xFF).toByte()
                aBytes[off + 2] = ((bits ushr 16) and 0xFF).toByte()
                aBytes[off + 3] = ((bits ushr 24) and 0xFF).toByte()
            }
            ctx.writeBuffer(bufA, aBytes, 0L)
            ctx.writeBuffer(bufB, FloatArray(count) { 2.0f }, 0L)
            val indirectBytes = byteArrayOf(
                1, 0, 0, 0,
                1, 0, 0, 0,
                1, 0, 0, 0
            )
            ctx.writeBuffer(indirectBuf, indirectBytes, 0L)

            val shader = ctx.createShaderModule(GpuShaderStageSource(ShaderType.COMPUTE, spirvBytes = GpuTestComputeSpirv.AXPY_SPIRV))
            val pipeline = ctx.createComputePipeline(
                VKComputePipelineDescriptor(
                    computeShader = shader,
                    entryPoint = "main",
                    bindings = listOf(
                        VKBindingLayout(0, VKBindingType.STORAGE_BUFFER),
                        VKBindingLayout(1, VKBindingType.STORAGE_BUFFER),
                        VKBindingLayout(2, VKBindingType.STORAGE_BUFFER)
                    ),
                    pushConstantSizeBytes = 8,
                    label = "w3-indirect"
                )
            )
            val bindGroup = ctx.createBindGroup(
                VKBindGroupDescriptor(
                    listOf(
                        VKBindGroupEntry(0, buffer = bufA),
                        VKBindGroupEntry(1, buffer = bufB),
                        VKBindGroupEntry(2, buffer = bufOut)
                    )
                )
            )

            ctx.beginComputePass("w3-barriers-pass")
            ctx.bindComputePipeline(pipeline)
            ctx.bindComputeGroup(0, bindGroup)
            ctx.pushComputeConstants(0, GpuTestComputeSpirv.axpyPushConstants(scale = 2.0f, count = count))
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.HOST_WRITE_TO_SHADER_READ)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.TRANSFER_WRITE_TO_SHADER_READ)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_INDIRECT_READ)
            ctx.dispatchComputeIndirect(indirectBuf, 0L)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_HOST_READ)
            ctx.endComputePass()

            // Exercise copyBuffer with pending commands (hits emitPreTransferBarrierIfPending) + zero-length no-op
            ctx.copyBuffer(bufOut, 0L, bufCopy, 0L, byteSize)
            ctx.copyBuffer(bufOut, 0L, bufCopy, 0L, 0L)
            ctx.flushAndWaitCompute()
            ctx.waitIdle()

            val outFloats = ctx.readBufferFloats(bufCopy, 0L, count)
            expect(outFloats.size).toEqual(count)
            GpuTestComputeSpirv.assertNear(outFloats[0], 1.0f * 2.0f + 2.0f, 1e-4f, 0)
            expect(ctx.readBufferBytes(bufCopy, 0L, 16).size).toEqual(16)
            expect(ctx.readBufferInts(bufCopy, 0L, 4).size).toEqual(4)

            ctx.destroyBindGroup(bindGroup)
            ctx.destroyComputePipeline(pipeline)
            ctx.destroyShaderModule(shader)
            ctx.destroyBuffer(indirectBuf)
            ctx.destroyBuffer(bufCopy)
            ctx.destroyBuffer(bufOut)
            ctx.destroyBuffer(bufB)
            ctx.destroyBuffer(bufA)
        } finally {
            (ctx as? AutoCloseable)?.close()
        }
    }

    it("covers SwingGpuProvider default register/acquire and SwingAbstractCanvasImpl protected properties", timeoutMs = 10_000L) {
        GpuDevice.resetProviders()
        try {
            SwingGpuProvider.register()
            val vkCtx = SwingGpuProvider.acquireSwingContext()
            expect(vkCtx.deviceName.isNotBlank()).toBe(true)
            val glCtx = GpuDevice.acquireOffscreenContext(preferVulkan = false)
            expect(glCtx.deviceName.isNotBlank()).toBe(true)

            val canvas = Wave3SwingCanvasImpl()
            try {
                canvas.exerciseProtectedProps()
                val img = canvas.captureFrameToRgba()
                expect(img.size).toEqual(8 * 8 * 4)
                val jpeg = canvas.captureFrameToJpeg(80)
                expect(jpeg.isNotEmpty()).toBe(true)
            } finally {
                canvas.dispose()
            }
        } finally {
            GpuDevice.resetProviders()
        }
    }
}
