package com.nexustools.genericui.ext.gpu.swing

import com.nexustools.genericui.component.media.GLIndexType
import com.nexustools.genericui.component.media.GpuShaderStageSource
import com.nexustools.genericui.component.media.VKBindGroupDescriptor
import com.nexustools.genericui.component.media.VKBindGroupEntry
import com.nexustools.genericui.component.media.VKBindingLayout
import com.nexustools.genericui.component.media.VKBindingType
import com.nexustools.genericui.component.media.VKBufferDescriptor
import com.nexustools.genericui.component.media.VKBufferUsage
import com.nexustools.genericui.component.media.VKComputePipelineDescriptor
import com.nexustools.genericui.component.media.VKPrimitiveTopology
import com.nexustools.genericui.component.media.VKRenderPassDescriptor
import com.nexustools.genericui.component.media.VKRenderPipelineDescriptor
import com.nexustools.genericui.component.media.VKSamplerDescriptor
import com.nexustools.genericui.component.media.VKTextureDescriptor
import com.nexustools.genericui.component.media.VKTextureFormat
import com.nexustools.genericui.component.media.VKVertexAttribute
import com.nexustools.genericui.component.media.VKVertexLayout
import com.nexustools.genericui.enums.media.ShaderType
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.ext.gpu.GpuBuffer
import com.nexustools.genericui.ext.gpu.GpuBufferUsage
import com.nexustools.genericui.ext.gpu.GpuComputeFactory
import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.genericui.ext.gpu.GpuShaderProgram
import com.nexustools.genericui.ext.gpu.GpuShaderStage
import com.nexustools.genericui.ext.gpu.GpuTestComputeSpirv
import com.nexustools.genericui.swing.SwingAbstractCanvasImpl
import com.nexustools.genericui.swing.SwingVKContextImpl
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.event.ComponentEvent
import java.awt.event.HierarchyEvent
import javax.swing.JPanel

private class Wave9TestSwingCanvas(
    private val vk: SwingVKContextImpl = SwingVKContextImpl(initialWidth = 16, initialHeight = 16),
    panel: JPanel = JPanel()
) : SwingAbstractCanvasImpl<SwingVKContextImpl>(panel) {
    override fun getRenderingContext(): SwingVKContextImpl = vk
}

@JestSuite
val wave9JvmGpuSuite: JestSuiteNode = jestSuite("Wave9JvmGpuTest") {

    it("covers LwjglVulkanComputeContext renderDelegate pass-throughs, GLSL shader creation, error paths, and close cleanup", timeoutMs = 20_000L) {
        val ctx = GpuComputeFactory.createComputeContext(forceSoftware = false)
        try {
            if (ctx is LwjglVulkanComputeContext) {
                expect(ctx.swapchainWidth > 0).toBe(true)
                expect(ctx.swapchainHeight > 0).toBe(true)
                expect(ctx.currentImageIndex).toEqual(0)

                val rt = ctx.createRenderTarget(8, 8, VKTextureFormat.RGBA8_UNORM)
                val tex = ctx.createTexture(VKTextureDescriptor(4, 4, VKTextureFormat.RGBA8_UNORM), ByteArray(4 * 4 * 4))
                ctx.writeTexture(tex, 4, 4, ByteArray(4 * 4 * 4) { 80 })
                val samp = ctx.createSampler(VKSamplerDescriptor())
                val vs = ctx.createShaderModule(GpuShaderStageSource(ShaderType.VERTEX, glsl450Source = "void main(){}", spirvBytes = GpuTestComputeSpirv.AXPY_SPIRV))
                val pipe = ctx.createRenderPipeline(
                    VKRenderPipelineDescriptor(
                        vs,
                        vs,
                        VKVertexLayout(8, listOf(VKVertexAttribute(0, 2, 0))),
                        topology = VKPrimitiveTopology.TRIANGLE_LIST
                    )
                )
                val vbuf = ctx.createBuffer(VKBufferDescriptor(32L, setOf(VKBufferUsage.VERTEX)))
                val ibuf = ctx.createBuffer(VKBufferDescriptor(16L, setOf(VKBufferUsage.INDEX)))
                val bg = ctx.createBindGroup(VKBindGroupDescriptor(listOf(VKBindGroupEntry(0, texture = tex, sampler = samp))))

                ctx.beginRenderPass(VKRenderPassDescriptor(target = rt))
                ctx.setViewport(0f, 0f, 8f, 8f)
                ctx.setScissor(0, 0, 8, 8)
                ctx.bindPipeline(pipe)
                ctx.setBindGroup(0, bg)
                ctx.bindVertexBuffer(vbuf, 0, 0L)
                ctx.bindIndexBuffer(ibuf, GLIndexType.UNSIGNED_INT, 0L)
                ctx.pushConstants(pipe, floatArrayOf(1f))
                ctx.draw(3)
                ctx.drawIndexed(3)
                expect(ctx.readPixels(0, 0, 4, 4).size).toEqual(4 * 4 * 4)
                ctx.endRenderPass()

                ctx.destroyBindGroup(bg)
                ctx.destroyPipeline(pipe)
                ctx.destroySampler(samp)
                ctx.destroyTexture(tex)
                ctx.destroyRenderTarget(rt)
                ctx.destroyBuffer(vbuf)
                ctx.destroyBuffer(ibuf)
                ctx.destroyShaderModule(vs)

                // GLSL compute compilation directly via createShaderModule(glsl450Source)
                val glslShader = ctx.createShaderModule(GpuShaderStageSource(ShaderType.COMPUTE, glsl450Source = GpuTestComputeSpirv.AXPY_GLSL))
                val cPipe = ctx.createComputePipeline(
                    VKComputePipelineDescriptor(
                        computeShader = glslShader,
                        bindings = listOf(
                            VKBindingLayout(0, VKBindingType.STORAGE_BUFFER),
                            VKBindingLayout(1, VKBindingType.STORAGE_BUFFER),
                            VKBindingLayout(2, VKBindingType.STORAGE_BUFFER)
                        ),
                        pushConstantSizeBytes = 8
                    )
                )
                val b0 = ctx.createBuffer(VKBufferDescriptor(16L, setOf(VKBufferUsage.STORAGE)))
                val b1 = ctx.createBuffer(VKBufferDescriptor(16L, setOf(VKBufferUsage.STORAGE)))
                val b2 = ctx.createBuffer(VKBufferDescriptor(16L, setOf(VKBufferUsage.STORAGE)))
                val cbg1 = ctx.createBindGroup(
                    VKBindGroupDescriptor(
                        listOf(
                            VKBindGroupEntry(0, buffer = b0),
                            VKBindGroupEntry(1, buffer = b1),
                            VKBindGroupEntry(2, buffer = b2)
                        )
                    )
                )
                val cbg2 = ctx.createBindGroup(
                    VKBindGroupDescriptor(
                        listOf(
                            VKBindGroupEntry(0, buffer = b0),
                            VKBindGroupEntry(1, buffer = b1),
                            VKBindGroupEntry(2, buffer = b2)
                        )
                    )
                )
                // Dispatch twice with two bind groups to hit CachedDescriptorSetKey equals/cache, leave pending commands for close()
                ctx.beginComputePass("w9-pending")
                ctx.bindComputePipeline(cPipe)
                ctx.bindComputeGroup(0, cbg1)
                ctx.pushComputeConstants(0, GpuTestComputeSpirv.axpyPushConstants(1f, 4))
                ctx.dispatchCompute(1, 1, 1)
                ctx.bindComputeGroup(0, cbg2)
                ctx.dispatchCompute(1, 1, 1)
                ctx.endComputePass()

                // Error branches
                var argErr = false
                try {
                    ctx.createShaderModule(GpuShaderStageSource(ShaderType.COMPUTE, glsl450Source = "", spirvBytes = ByteArray(0)))
                } catch (_: IllegalArgumentException) {
                    argErr = true
                }
                expect(argErr).toBe(true)

                var unknownShaderErr = false
                try {
                    ctx.createComputePipeline(VKComputePipelineDescriptor(com.nexustools.genericui.component.media.VKShaderModule(999999L, ShaderType.COMPUTE)))
                } catch (_: IllegalArgumentException) {
                    unknownShaderErr = true
                }
                expect(unknownShaderErr).toBe(true)

                // Destroy one bind group to exercise vkFreeDescriptorSets, leave pipeline/shader/buffers for close() cleanup
                ctx.destroyBindGroup(cbg1)
                ctx.close()
                // Second close() is idempotent
                ctx.close()
            }
        } finally {
            (ctx as? AutoCloseable)?.close()
        }

        // Invalid GLSL returns null via GpuComputeFactory.compileGlslComputeToSpirv
        expect(GpuComputeFactory.compileGlslComputeToSpirv("not valid glsl !!!")).toBeNull()
    }

    it("covers SwingLwjglGpuContext OPENGL_ES paths and SwingAbstractCanvasImpl lifecycle") {
        val glesSwing = SwingLwjglGpuContext(backendType = GpuBackendType.OPENGL_ES)
        expect(glesSwing.graphicsExecutionMode == GpuExecutionMode.HARDWARE || glesSwing.graphicsExecutionMode == GpuExecutionMode.SOFTWARE).toBe(true)
        var missingShader = false
        try {
            glesSwing.dispatchCompute(
                GpuShaderProgram(777L, "", "", GpuShaderStage.COMPUTE, GpuBackendType.OPENGL_ES),
                emptyMap(),
                groupX = 1
            )
        } catch (_: IllegalStateException) {
            missingShader = true
        }
        expect(missingShader).toBe(true)

        val panel = JPanel()
        val canvas = Wave9TestSwingCanvas(panel = panel)
        var frames = 0
        canvas.setVBlankLoopActive(true) { frames++ }
        canvas.requestSingleRender()
        expect(frames).toEqual(1)
        panel.dispatchEvent(ComponentEvent(panel, ComponentEvent.COMPONENT_SHOWN))
        panel.dispatchEvent(ComponentEvent(panel, ComponentEvent.COMPONENT_HIDDEN))
        panel.dispatchEvent(HierarchyEvent(panel, HierarchyEvent.HIERARCHY_CHANGED, panel, null, HierarchyEvent.SHOWING_CHANGED.toLong()))
        panel.dispatchEvent(HierarchyEvent(panel, HierarchyEvent.HIERARCHY_CHANGED, panel, null, HierarchyEvent.PARENT_CHANGED.toLong()))
        expect(canvas.captureFrameToRgba().isNotEmpty()).toBe(true)
        canvas.setVBlankLoopActive(false) {}
        canvas.dispose()
    }
}
