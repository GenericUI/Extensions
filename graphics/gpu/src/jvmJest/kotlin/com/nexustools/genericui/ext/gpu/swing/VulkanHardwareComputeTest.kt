package com.nexustools.genericui.ext.gpu.swing

import com.nexustools.genericui.component.media.GpuShaderStageSource
import com.nexustools.genericui.component.media.VKBindGroupDescriptor
import com.nexustools.genericui.component.media.VKBindGroupEntry
import com.nexustools.genericui.component.media.VKBindingLayout
import com.nexustools.genericui.component.media.VKBindingType
import com.nexustools.genericui.component.media.VKBufferDescriptor
import com.nexustools.genericui.component.media.VKBufferUsage
import com.nexustools.genericui.component.media.VKComputePipelineDescriptor
import com.nexustools.genericui.enums.media.ShaderType
import com.nexustools.genericui.ext.gpu.GpuAcceleration
import com.nexustools.genericui.ext.gpu.GpuComputeFactory
import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.genericui.ext.gpu.GpuTestComputeSpirv
import com.nexustools.genericui.swing.SwingGLContextImpl
import com.nexustools.genericui.swing.SwingVKContextImpl
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val vulkanHardwareComputeJvmSuite: JestSuiteNode = jestSuite("VulkanHardwareComputeTest") {

    it("hardware Vulkan compute executes SPIR-V shader on host GPU") {
        val ctx = GpuComputeFactory.createComputeContext(forceSoftware = false)
        try {
            expect(ctx.contextInfo.computeExecutionMode).toEqual(GpuExecutionMode.HARDWARE)
            expect(ctx.contextInfo.isHardwareCompute).toBe(true)
            expect(ctx.contextInfo.adapterName.isNotBlank()).toBe(true)
            expect(ctx.contextInfo.computeCapabilities.computeSupported).toBe(true)

            val count = 1024
            val byteSize = count.toLong() * 4L
            val a = FloatArray(count) { i -> i * 1.5f }
            val b = FloatArray(count) { i -> 10f - i * 0.25f }

            val bufA = ctx.createBuffer(VKBufferDescriptor(byteSize, setOf(VKBufferUsage.STORAGE, VKBufferUsage.COPY_DST)))
            val bufB = ctx.createBuffer(VKBufferDescriptor(byteSize, setOf(VKBufferUsage.STORAGE, VKBufferUsage.COPY_DST)))
            val bufOut = ctx.createBuffer(VKBufferDescriptor(byteSize, setOf(VKBufferUsage.STORAGE, VKBufferUsage.COPY_SRC)))

            ctx.writeBuffer(bufA, a)
            ctx.writeBuffer(bufB, b)

            val shader = ctx.createShaderModule(
                GpuShaderStageSource(
                    stage = ShaderType.COMPUTE,
                    spirvBytes = GpuTestComputeSpirv.AXPY_SPIRV
                )
            )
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
                    label = "axpy"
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

            ctx.beginComputePass("axpy-pass")
            ctx.bindComputePipeline(pipeline)
            ctx.bindComputeGroup(0, bindGroup)
            ctx.pushComputeConstants(0, GpuTestComputeSpirv.axpyPushConstants(scale = 2.0f, count = count))
            ctx.dispatchCompute((count + 63) / 64, 1, 1)
            ctx.endComputePass()
            ctx.flushAndWaitCompute()

            val result = ctx.readBufferFloats(bufOut, 0L, count)
            expect(result.size).toEqual(count)
            for (i in 0 until count) {
                GpuTestComputeSpirv.assertNear(result[i], a[i] * 2.0f + b[i], 1e-4f, i)
            }

            // Also verify runtime Shaderc GLSL -> SPIR-V compilation on JVM
            val compiledSpirv = GpuComputeFactory.compileGlslComputeToSpirv(GpuTestComputeSpirv.AXPY_GLSL)
            expect(compiledSpirv).toBeNotNull()
            if (compiledSpirv != null) {
                val glslShader = ctx.createShaderModule(
                    GpuShaderStageSource(stage = ShaderType.COMPUTE, spirvBytes = compiledSpirv)
                )
                val glslPipe = ctx.createComputePipeline(
                    VKComputePipelineDescriptor(
                        computeShader = glslShader,
                        entryPoint = "main",
                        bindings = listOf(
                            VKBindingLayout(0, VKBindingType.STORAGE_BUFFER),
                            VKBindingLayout(1, VKBindingType.STORAGE_BUFFER),
                            VKBindingLayout(2, VKBindingType.STORAGE_BUFFER)
                        ),
                        pushConstantSizeBytes = 8,
                        label = "axpy-glsl"
                    )
                )
                ctx.fillBuffer(bufOut, 0L, byteSize, 0)
                ctx.beginComputePass("axpy-glsl-pass")
                ctx.bindComputePipeline(glslPipe)
                ctx.bindComputeGroup(0, bindGroup)
                ctx.pushComputeConstants(0, GpuTestComputeSpirv.axpyPushConstants(scale = 3.0f, count = count))
                ctx.dispatchCompute((count + 63) / 64, 1, 1)
                ctx.endComputePass()
                ctx.flushAndWaitCompute()

                val glslResult = ctx.readBufferFloats(bufOut, 0L, count)
                for (i in 0 until count) {
                    GpuTestComputeSpirv.assertNear(glslResult[i], a[i] * 3.0f + b[i], 1e-4f, i)
                }

                ctx.destroyComputePipeline(glslPipe)
                ctx.destroyShaderModule(glslShader)
            }

            ctx.destroyBindGroup(bindGroup)
            ctx.destroyComputePipeline(pipeline)
            ctx.destroyShaderModule(shader)
            ctx.destroyBuffer(bufA)
            ctx.destroyBuffer(bufB)
            ctx.destroyBuffer(bufOut)
        } finally {
            (ctx as? AutoCloseable)?.close()
        }
    }

    it("forced software fallback reports GpuExecutionMode.SOFTWARE") {
        val ctx = GpuComputeFactory.createComputeContext(forceSoftware = true)
        expect(ctx.contextInfo.computeExecutionMode).toEqual(GpuExecutionMode.SOFTWARE)
        expect(ctx.contextInfo.isHardwareCompute).toBe(false)
        expect(ctx.contextInfo.computeCapabilities.computeSupported).toBe(true)

        val count = 1024
        val byteSize = count.toLong() * 4L
        val a = FloatArray(count) { i -> i * 1.5f }
        val b = FloatArray(count) { i -> 10f - i * 0.25f }

        val bufA = ctx.createBuffer(VKBufferDescriptor(byteSize, setOf(VKBufferUsage.STORAGE, VKBufferUsage.COPY_DST)))
        val bufB = ctx.createBuffer(VKBufferDescriptor(byteSize, setOf(VKBufferUsage.STORAGE, VKBufferUsage.COPY_DST)))
        val bufOut = ctx.createBuffer(VKBufferDescriptor(byteSize, setOf(VKBufferUsage.STORAGE, VKBufferUsage.COPY_SRC)))
        val bufCopy = ctx.createBuffer(VKBufferDescriptor(byteSize, setOf(VKBufferUsage.STORAGE, VKBufferUsage.COPY_DST, VKBufferUsage.COPY_SRC)))

        ctx.writeBuffer(bufA, a)
        ctx.writeBuffer(bufB, b)

        val shader = ctx.createShaderModule(
            GpuShaderStageSource(
                stage = ShaderType.COMPUTE,
                spirvBytes = GpuTestComputeSpirv.AXPY_SPIRV
            )
        )
        val pipeline = ctx.createComputePipeline(
            VKComputePipelineDescriptor(
                computeShader = shader,
                bindings = listOf(
                    VKBindingLayout(0, VKBindingType.STORAGE_BUFFER),
                    VKBindingLayout(1, VKBindingType.STORAGE_BUFFER),
                    VKBindingLayout(2, VKBindingType.STORAGE_BUFFER)
                ),
                pushConstantSizeBytes = 8,
                label = "axpy"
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

        ctx.beginComputePass("sw-axpy")
        ctx.bindComputePipeline(pipeline)
        ctx.bindComputeGroup(0, bindGroup)
        ctx.pushComputeConstants(0, GpuTestComputeSpirv.axpyPushConstants(scale = 2.0f, count = count))
        ctx.dispatchCompute((count + 63) / 64, 1, 1)
        ctx.endComputePass()
        ctx.flushAndWaitCompute()

        val result = ctx.readBufferFloats(bufOut, 0L, count)
        for (i in 0 until count) {
            GpuTestComputeSpirv.assertNear(result[i], a[i] * 2.0f + b[i], 1e-4f, i)
        }

        ctx.copyBuffer(bufOut, 0L, bufCopy, 0L, 16L)
        val copied = ctx.readBufferFloats(bufCopy, 0L, 4)
        for (i in 0 until 4) {
            GpuTestComputeSpirv.assertNear(copied[i], result[i], 1e-4f, i)
        }

        ctx.fillBuffer(bufCopy, 0L, 16L, 0x12345678)
        val filled = ctx.readBufferInts(bufCopy, 0L, 4)
        for (i in 0 until 4) {
            expect(filled[i]).toEqual(0x12345678)
        }
        expect(ctx.readBufferBytes(bufCopy, 0L, 4).size).toEqual(4)

        ctx.destroyBindGroup(bindGroup)
        ctx.destroyComputePipeline(pipeline)
        ctx.destroyShaderModule(shader)
        ctx.destroyBuffer(bufA)
        ctx.destroyBuffer(bufB)
        ctx.destroyBuffer(bufOut)
        ctx.destroyBuffer(bufCopy)
    }

    it("CPU-backed SwingGLContextImpl and SwingVKContextImpl honestly report SOFTWARE") {
        val swingGl = SwingGLContextImpl(acceleration = GpuAcceleration.HARDWARE)
        expect(swingGl.acceleration).toEqual(GpuAcceleration.SOFTWARE)
        expect(swingGl.contextInfo.acceleration).toEqual(GpuAcceleration.SOFTWARE)

        val swingVk = SwingVKContextImpl(acceleration = GpuAcceleration.HARDWARE)
        expect(swingVk.acceleration).toEqual(GpuAcceleration.SOFTWARE)
        expect(swingVk.contextInfo.acceleration).toEqual(GpuAcceleration.SOFTWARE)
        expect(swingVk.contextInfo.graphicsExecutionMode).toEqual(GpuExecutionMode.SOFTWARE)
        expect(swingVk.contextInfo.isHardwareGraphics).toBe(false)
        expect(swingVk.contextInfo.isHardwareCompute).toBe(false)
    }
}
