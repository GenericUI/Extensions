package com.nexustools.genericui.ext.gpu.swing

import com.nexustools.genericui.component.media.GpuShaderStageSource
import com.nexustools.genericui.component.media.VKBindingLayout
import com.nexustools.genericui.component.media.VKBindingType
import com.nexustools.genericui.component.media.VKBufferDescriptor
import com.nexustools.genericui.component.media.VKBufferUsage
import com.nexustools.genericui.component.media.VKComputePipelineDescriptor
import com.nexustools.genericui.enums.media.ShaderType
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.ext.gpu.GpuBufferUsage
import com.nexustools.genericui.ext.gpu.GpuComputeFactory
import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.genericui.ext.gpu.GpuTestComputeSpirv
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private const val SPEC_UBO_GLSL: String = """
    #version 450
    layout(local_size_x = 1) in;
    layout(constant_id = 0) const int MUL = 2;
    layout(constant_id = 1) const int ADD = 1;
    layout(std140, set = 0, binding = 0) uniform Ubo { int val; };
    layout(std430, set = 0, binding = 1) buffer Out { int outVal[]; };
    void main() {
        outVal[0] = val * MUL + ADD;
    }
"""

private const val ALL_DESCRIPTOR_TYPES_GLSL: String = """
    #version 450
    layout(local_size_x = 1) in;
    layout(set = 0, binding = 0) uniform texture2D tIn;
    layout(set = 0, binding = 1) uniform sampler sIn;
    layout(rgba8, set = 0, binding = 2) writeonly uniform image2D imgOut;
    layout(std430, set = 0, binding = 3) buffer Dyn { float d[]; };
    void main() {
        vec4 c = texture(sampler2D(tIn, sIn), vec2(0.5, 0.5));
        imageStore(imgOut, ivec2(0, 0), c + vec4(d[0]));
    }
"""

@JestSuite
val wave5SwingGpuHardwareSuite: JestSuiteNode = jestSuite("Wave5SwingGpuHardwareTest") {

    it("covers LwjglVulkanComputeContext buffer usage flags, specialization constants, all VKBindingTypes, and SwingLwjglGpuContext OPENGL_ES paths", timeoutMs = 20_000L) {
        expect(GpuComputeFactory.supportsRuntimeGlslCompilation).toBe(true)
        val compiledSpirv = GpuComputeFactory.compileGlslComputeToSpirv(GpuTestComputeSpirv.AXPY_GLSL)
        expect(compiledSpirv != null && compiledSpirv.isNotEmpty()).toBe(true)

        val specSpirv = GpuComputeFactory.compileGlslComputeToSpirv(SPEC_UBO_GLSL)
        expect(specSpirv != null && specSpirv.isNotEmpty()).toBe(true)

        val descSpirv = GpuComputeFactory.compileGlslComputeToSpirv(ALL_DESCRIPTOR_TYPES_GLSL)
        expect(descSpirv != null && descSpirv.isNotEmpty()).toBe(true)

        val swCtx = GpuComputeFactory.createComputeContext(forceSoftware = true)
        (swCtx as? AutoCloseable)?.close()

        val ctx = GpuComputeFactory.createComputeContext(forceSoftware = false)
        try {
            // Exercise various VKBufferUsage combinations
            val uBuf = ctx.createBuffer(VKBufferDescriptor(64L, setOf(VKBufferUsage.UNIFORM, VKBufferUsage.COPY_DST)))
            val vBuf = ctx.createBuffer(VKBufferDescriptor(64L, setOf(VKBufferUsage.VERTEX)))
            val iBuf = ctx.createBuffer(VKBufferDescriptor(64L, setOf(VKBufferUsage.INDEX)))
            val sBuf = ctx.createBuffer(VKBufferDescriptor(64L, setOf(VKBufferUsage.STORAGE, VKBufferUsage.COPY_SRC)))
            ctx.destroyBuffer(sBuf)
            ctx.destroyBuffer(iBuf)
            ctx.destroyBuffer(vBuf)
            ctx.destroyBuffer(uBuf)

            val specShader = ctx.createShaderModule(GpuShaderStageSource(ShaderType.COMPUTE, spirvBytes = specSpirv!!))
            val specPipe = ctx.createComputePipeline(
                VKComputePipelineDescriptor(
                    computeShader = specShader,
                    entryPoint = "main",
                    bindings = listOf(
                        VKBindingLayout(0, VKBindingType.UNIFORM_BUFFER),
                        VKBindingLayout(1, VKBindingType.STORAGE_BUFFER)
                    ),
                    specializationConstants = mapOf(0 to 4, 1 to 8),
                    label = "w5-spec-ubo"
                )
            )
            ctx.destroyComputePipeline(specPipe)
            ctx.destroyShaderModule(specShader)

            val descShader = ctx.createShaderModule(GpuShaderStageSource(ShaderType.COMPUTE, spirvBytes = descSpirv!!))
            val descPipe = ctx.createComputePipeline(
                VKComputePipelineDescriptor(
                    computeShader = descShader,
                    entryPoint = "main",
                    bindings = listOf(
                        VKBindingLayout(0, VKBindingType.TEXTURE_2D),
                        VKBindingLayout(1, VKBindingType.SAMPLER),
                        VKBindingLayout(2, VKBindingType.STORAGE_TEXTURE),
                        VKBindingLayout(3, VKBindingType.STORAGE_BUFFER_DYNAMIC)
                    ),
                    label = "w5-desc-types"
                )
            )
            ctx.destroyComputePipeline(descPipe)
            ctx.destroyShaderModule(descShader)
        } finally {
            (ctx as? AutoCloseable)?.close()
        }

        // SwingLwjglGpuContext OPENGL_ES fallback buffer & mode paths
        val glGpu = SwingLwjglGpuContext(backendType = GpuBackendType.OPENGL_ES)
        expect(glGpu.apiVersion).toEqual("OpenGL ES 3.0")
        expect(glGpu.computeExecutionMode).toEqual(GpuExecutionMode.UNAVAILABLE)
        val fbBuf = glGpu.createBuffer(16L, GpuBufferUsage.STORAGE)
        glGpu.uploadBufferFloats(fbBuf, floatArrayOf(1f, 2f, 3f, 4f))
        glGpu.destroyBuffer(fbBuf)
        expect(runCatching { glGpu.createComputeProgram(ByteArray(4)) }.isFailure).toBe(true)
        expect(runCatching { glGpu.createComputeProgramFromGlsl("// x") }.isFailure).toBe(true)
        expect(runCatching { glGpu.downloadBufferBytes(fbBuf, 0L, 4) }.isFailure).toBe(true)
    }
}
