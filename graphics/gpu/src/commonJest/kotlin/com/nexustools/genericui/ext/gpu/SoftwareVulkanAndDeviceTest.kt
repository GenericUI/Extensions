package com.nexustools.genericui.ext.gpu

import com.nexustools.genericui.component.media.GLIndexType
import com.nexustools.genericui.component.media.GpuShaderStageSource
import com.nexustools.genericui.component.media.VKBindGroupDescriptor
import com.nexustools.genericui.component.media.VKBindGroupEntry
import com.nexustools.genericui.component.media.VKBindingLayout
import com.nexustools.genericui.component.media.VKBindingType
import com.nexustools.genericui.component.media.VKBufferDescriptor
import com.nexustools.genericui.component.media.VKBufferUsage
import com.nexustools.genericui.component.media.VKComputePipelineDescriptor
import com.nexustools.genericui.component.media.VKMemoryBarrierScope
import com.nexustools.genericui.component.media.VKPipeline
import com.nexustools.genericui.component.media.VKRenderPassDescriptor
import com.nexustools.genericui.component.media.VKRenderPipelineDescriptor
import com.nexustools.genericui.component.media.VKSamplerDescriptor
import com.nexustools.genericui.component.media.VKTextureDescriptor
import com.nexustools.genericui.component.media.VKTextureFormat
import com.nexustools.genericui.component.media.VKVertexLayout
import com.nexustools.genericui.enums.media.ShaderType
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val softwareVulkanAndDeviceSuite: JestSuiteNode = jestSuite("SoftwareVulkanAndDeviceTest") {

    it("GpuComputeFactory honors supportsRuntimeGlslCompilation and fails fast with UnsupportedBackendCapabilityException when unsupported") {
        val swCtx = GpuComputeFactory.createComputeContext(forceSoftware = true)
        expect(swCtx.contextInfo.computeExecutionMode).toEqual(GpuExecutionMode.SOFTWARE)
        expect(swCtx.contextInfo.isHardwareCompute).toBe(false)

        if (GpuComputeFactory.supportsRuntimeGlslCompilation) {
            val spirv = GpuComputeFactory.compileGlslComputeToSpirv(GpuTestComputeSpirv.AXPY_GLSL, "main")
            expect(spirv).toBeNotNull()
            expect(spirv!!.size >= 20).toBe(true)
        } else {
            var thrown: UnsupportedBackendCapabilityException? = null
            try {
                GpuComputeFactory.compileGlslComputeToSpirv(GpuTestComputeSpirv.AXPY_GLSL, "main")
            } catch (e: UnsupportedBackendCapabilityException) {
                thrown = e
            }
            expect(thrown).toBeNotNull()
            expect(thrown!!.capability).toEqual("runtimeGlslToSpirvCompilation")
        }
    }

    it("SoftwareVulkanComputeContext executes custom kernels, GLSL AXPY, indirect dispatch, barriers, and graphics delegate") {
        val ctx = SoftwareVulkanComputeContext()
        val caps = ctx.contextInfo.computeCapabilities
        expect(caps.computeSupported).toBe(true)
        expect(caps.maxWorkGroupInvocations).toEqual(1024)

        // Shader signature helpers
        expect(SoftwareVulkanComputeContext.computeShaderSignature(null, "lbl")).toEqual("lbl")
        expect(SoftwareVulkanComputeContext.computeShaderSignature(GpuShaderStageSource(ShaderType.COMPUTE, spirvBytes = GpuTestComputeSpirv.AXPY_SPIRV), null).startsWith("spv:")).toBe(true)
        expect(SoftwareVulkanComputeContext.computeShaderSignature(GpuShaderStageSource(ShaderType.COMPUTE, glsl450Source = GpuTestComputeSpirv.AXPY_GLSL), null).startsWith("glsl:")).toBe(true)
        expect(SoftwareVulkanComputeContext.computeShaderSignature(GpuShaderStageSource(ShaderType.COMPUTE), "fallback")).toEqual("fallback")

        // Custom software kernel + indirect dispatch + push constants (>128 bytes expansion)
        val bufIn = ctx.createBuffer(VKBufferDescriptor(16L, setOf(VKBufferUsage.STORAGE, VKBufferUsage.COPY_DST)))
        val bufOut = ctx.createBuffer(VKBufferDescriptor(16L, setOf(VKBufferUsage.STORAGE, VKBufferUsage.COPY_SRC)))
        val bufIndirect = ctx.createBuffer(VKBufferDescriptor(12L, setOf(VKBufferUsage.STORAGE, VKBufferUsage.COPY_DST)))
        ctx.writeBuffer(bufIn, floatArrayOf(1f, 2f, 3f, 4f))
        ctx.writeBuffer(bufIndirect, byteArrayOf(2, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0)) // (2, 1, 1)

        var customCalls = 0
        ctx.registerSoftwareKernel("double-kernel") { inv ->
            customCalls++
            val inBytes = inv.buffers[0]!!
            val outBytes = inv.buffers[1]!!
            for (i in 0 until 4) {
                val off = i * 4
                val bits = (inBytes[off].toInt() and 0xFF) or
                    ((inBytes[off + 1].toInt() and 0xFF) shl 8) or
                    ((inBytes[off + 2].toInt() and 0xFF) shl 16) or
                    ((inBytes[off + 3].toInt() and 0xFF) shl 24)
                val doubled = (Float.fromBits(bits) * 2f).toRawBits()
                outBytes[off] = (doubled and 0xFF).toByte()
                outBytes[off + 1] = ((doubled ushr 8) and 0xFF).toByte()
                outBytes[off + 2] = ((doubled ushr 16) and 0xFF).toByte()
                outBytes[off + 3] = ((doubled ushr 24) and 0xFF).toByte()
            }
        }

        val mod = ctx.createShaderModule(GpuShaderStageSource(ShaderType.COMPUTE, glsl450Source = "// custom"))
        val pipe = ctx.createComputePipeline(
            VKComputePipelineDescriptor(
                computeShader = mod,
                bindings = listOf(
                    VKBindingLayout(0, VKBindingType.STORAGE_BUFFER),
                    VKBindingLayout(1, VKBindingType.STORAGE_BUFFER)
                ),
                pushConstantSizeBytes = 160,
                label = "double-kernel"
            )
        )
        val group = ctx.createBindGroup(
            VKBindGroupDescriptor(listOf(VKBindGroupEntry(0, buffer = bufIn), VKBindGroupEntry(1, buffer = bufOut)))
        )

        ctx.beginComputePass("custom")
        ctx.bindComputePipeline(pipe)
        ctx.bindComputeGroup(0, group)
        ctx.pushComputeConstants(0, ByteArray(160) { 1 })
        ctx.dispatchComputeIndirect(bufIndirect, 0L)
        ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)
        ctx.endComputePass()
        ctx.flushAndWaitCompute()

        expect(customCalls).toEqual(1)
        val outFloats = ctx.readBufferFloats(bufOut, 0L, 4)
        expect(outFloats.toList()).toEqual(listOf(2f, 4f, 6f, 8f))

        // Graphics delegate pass-through coverage
        val tex = ctx.createTexture(VKTextureDescriptor(8, 8, VKTextureFormat.RGBA8_UNORM), ByteArray(8 * 8 * 4))
        ctx.writeTexture(tex, 8, 8, ByteArray(8 * 8 * 4) { (-1).toByte() })
        val sampler = ctx.createSampler(VKSamplerDescriptor())
        val rt = ctx.createRenderTarget(8, 8)
        val vsMod = ctx.createShaderModule(GpuShaderStageSource(ShaderType.VERTEX, glsl450Source = "void main(){}"))
        val fsMod = ctx.createShaderModule(GpuShaderStageSource(ShaderType.FRAGMENT, glsl450Source = "void main(){}"))
        val rPipe = ctx.createRenderPipeline(
            VKRenderPipelineDescriptor(
                vertex = vsMod,
                fragment = fsMod,
                vertexLayout = VKVertexLayout(strideBytes = 16)
            )
        )
        ctx.beginRenderPass(VKRenderPassDescriptor())
        ctx.setViewport(0f, 0f, 8f, 8f)
        ctx.setScissor(0, 0, 8, 8)
        ctx.bindPipeline(rPipe)
        ctx.setBindGroup(0, group)
        ctx.bindVertexBuffer(bufIn)
        ctx.bindIndexBuffer(bufIndirect, GLIndexType.UNSIGNED_INT)
        ctx.pushConstants(rPipe, floatArrayOf(1f, 0f, 0f, 1f))
        ctx.draw(3)
        ctx.drawIndexed(3)
        ctx.endRenderPass()
        expect(ctx.readPixels(0, 0, 4, 4).size).toEqual(4 * 4 * 4)
        ctx.waitIdle()

        ctx.destroyPipeline(rPipe)
        ctx.destroyShaderModule(vsMod)
        ctx.destroyShaderModule(fsMod)
        ctx.destroyRenderTarget(rt)
        ctx.destroySampler(sampler)
        ctx.destroyTexture(tex)
        ctx.destroyBindGroup(group)
        ctx.destroyComputePipeline(pipe)
        ctx.destroyShaderModule(mod)
        ctx.destroyBuffer(bufIn)
        ctx.destroyBuffer(bufOut)
        ctx.destroyBuffer(bufIndirect)
    }

    it("GpuDevice provider lifecycle and software fallback context handle textures, buffers, compute, and GpuDoubleBufferedSurface") {
        GpuDevice.resetProviders()
        expect(GpuDevice.hasRegisteredProviders()).toBe(false)
        expect(GpuDevice.hasProvider()).toBe(false)

        val fallback = GpuDevice.acquireOffscreenContext(preferVulkan = true)
        expect(fallback.backendType).toEqual(GpuBackendType.VULKAN)
        expect(fallback.graphicsExecutionMode).toEqual(GpuExecutionMode.SOFTWARE)
        expect(fallback.computeExecutionMode).toEqual(GpuExecutionMode.SOFTWARE)

        // GpuDevice software fallback texture & buffer & GLSL AXPY compute
        val img = ImageBuffer(4, 4, PixelFormat.RGBA_8888).apply { fill(RgbaColor(12, 34, 56, 255)) }
        val tex = fallback.uploadTexture(img)
        expect(fallback.downloadTexture(tex).getPixel(0, 0)).toEqual(RgbaColor(12, 34, 56, 255))
        fallback.updateTexture(tex, img.apply { setPixel(1, 1, RgbaColor.RED) })
        expect(fallback.downloadTexture(tex).getPixel(1, 1)).toEqual(RgbaColor.RED)

        val bA = fallback.createBuffer(16L, GpuBufferUsage.STORAGE)
        val bB = fallback.createBuffer(16L, GpuBufferUsage.STORAGE)
        val bOut = fallback.createBuffer(16L, GpuBufferUsage.STORAGE)
        fallback.uploadBufferFloats(bA, floatArrayOf(1f, 2f, 3f, 4f))
        fallback.uploadBufferFloats(bB, floatArrayOf(10f, 20f, 30f, 40f))
        val prog = fallback.createComputeProgramFromGlsl(GpuTestComputeSpirv.AXPY_GLSL, "axpy")
        fallback.dispatchCompute(
            prog,
            mapOf(0 to bA, 1 to bB, 2 to bOut),
            GpuTestComputeSpirv.axpyPushConstants(2f, 4),
            1, 1, 1
        )
        val outBytes = fallback.downloadBufferBytes(bOut, 0L, 16)
        expect(outBytes.size).toEqual(16)
        fallback.destroyShaderProgram(prog)
        fallback.destroyBuffer(bA)
        fallback.destroyBuffer(bB)
        fallback.destroyBuffer(bOut)
        fallback.destroyTexture(tex)

        // GpuDoubleBufferedSurface dirty tracking, partial & full swaps, blendPixel, resize, BGRA present
        val surface = GpuDoubleBufferedSurface(width = 12, height = 10, gpuContext = fallback)
        expect(surface.backendDescription.isNotBlank()).toBe(true)
        surface.clearBackBuffer(0, 0, 12, 10, RgbaColor(10, 20, 30, 255))
        surface.swapBuffers()
        expect(surface.swapCount).toEqual(1L)
        expect(surface.isBackBufferDirty).toBe(false)
        // Dirty region partial swap & alpha blend
        surface.blendPixelOnBackBuffer(3, 4, RgbaColor(200, 100, 50, 128), 1f, "source-over")
        expect(surface.isBackBufferDirty).toBe(true)
        val rgba = surface.presentFrontRgbaBytes()
        val bgra = surface.presentFrontBgraBytes()
        expect(surface.swapCount).toEqual(2L)
        val idx = (4 * 12 + 3) * 4
        expect(bgra[idx]).toEqual(rgba[idx + 2])
        expect(bgra[idx + 2]).toEqual(rgba[idx])
        expect(surface.presentFrontImageBuffer().width).toEqual(12)
        surface.ensureFrontBgraBuffer()
        surface.markDirectFrontPresentCompleted()
        expect(surface.swapCount).toEqual(3L)

        surface.resize(20, 16)
        expect(surface.width).toEqual(20)
        expect(surface.height).toEqual(16)
        surface.dispose()

        // Provider registration & reset
        GpuDevice.ensureDefaultSystemProvidersInstalled(enableVulkan = true, enableOpenGlEs = true)
        expect(GpuDevice.hasRegisteredProviders()).toBe(true)
        expect(GpuDevice.acquireOffscreenContext(preferVulkan = false).backendType).toEqual(GpuBackendType.OPENGL_ES)
        GpuDevice.registerProvider { w, h, _ ->
            fallback
        }
        expect(GpuDevice.acquireOffscreenContext(100, 100, true).deviceName).toEqual(fallback.deviceName)
        GpuDevice.clearProvider()
        expect(GpuDevice.hasProvider()).toBe(false)
    }
}
