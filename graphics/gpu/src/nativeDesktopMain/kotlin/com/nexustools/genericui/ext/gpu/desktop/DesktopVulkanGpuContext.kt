package com.nexustools.genericui.ext.gpu.desktop

import com.nexustools.genericui.component.media.GLContext
import com.nexustools.genericui.component.media.GpuShaderStageSource
import com.nexustools.genericui.component.media.VKBindGroupDescriptor
import com.nexustools.genericui.component.media.VKBindGroupEntry
import com.nexustools.genericui.component.media.VKBindingLayout
import com.nexustools.genericui.component.media.VKBindingType
import com.nexustools.genericui.component.media.VKBuffer
import com.nexustools.genericui.component.media.VKBufferDescriptor
import com.nexustools.genericui.component.media.VKBufferUsage
import com.nexustools.genericui.component.media.VKComputeCapabilities
import com.nexustools.genericui.component.media.VKComputePipeline
import com.nexustools.genericui.component.media.VKComputePipelineDescriptor
import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.component.media.VKShaderModule
import com.nexustools.genericui.component.media.VKTexture
import com.nexustools.genericui.component.media.VKTextureDescriptor
import com.nexustools.genericui.component.media.VKTextureFormat
import com.nexustools.genericui.component.media.VKTextureUsage
import com.nexustools.genericui.desktop.canvas.DesktopVKContextImpl
import com.nexustools.genericui.enums.media.ShaderType
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.ext.gpu.GpuAcceleration
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.ext.gpu.GpuBuffer
import com.nexustools.genericui.ext.gpu.GpuBufferUsage
import com.nexustools.genericui.ext.gpu.GpuComputeFactory
import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.genericui.ext.gpu.GpuOffscreenContext
import com.nexustools.genericui.ext.gpu.GpuShaderProgram
import com.nexustools.genericui.ext.gpu.GpuShaderStage
import com.nexustools.genericui.ext.gpu.GpuTexture
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat

/**
 * Primary desktop Vulkan 1.2 / 1.3 offscreen and surface GPU context implementing [GpuOffscreenContext]
 * across Windows (`VK_KHR_win32_surface`), macOS (`MoltenVK`), and Linux (`VK_KHR_wayland_surface` / `VK_KHR_xlib_surface`).
 */
class DesktopVulkanGpuContext(
    override val vkContext: DesktopVKContextImpl = DesktopVKContextImpl()
) : GpuOffscreenContext {
    override val backendType: GpuBackendType = GpuBackendType.VULKAN
    override val deviceName: String get() = computeVk.contextInfo.adapterName.ifBlank { vkContext.contextInfo.deviceName }
    override val apiVersion: String get() = computeVk.contextInfo.apiVersion.name
    override val glContext: GLContext? = null

    private val computeVk: VKContext by lazy {
        val forceSoftware = vkContext.contextInfo.acceleration == GpuAcceleration.SOFTWARE ||
            !vkContext.contextInfo.isHardwareGraphics
        if (!forceSoftware && vkContext.contextInfo.computeCapabilities.computeSupported) {
            vkContext
        } else {
            GpuComputeFactory.createComputeContext(forceSoftware = forceSoftware)
        }
    }

    override val graphicsExecutionMode: GpuExecutionMode
        get() = vkContext.contextInfo.graphicsExecutionMode

    override val computeExecutionMode: GpuExecutionMode
        get() = computeVk.contextInfo.computeExecutionMode

    override val computeCapabilities: VKComputeCapabilities
        get() = computeVk.contextInfo.computeCapabilities

    private var nextId = 1L
    private val textureCache = mutableMapOf<Long, ImageBuffer>()
    private val computeBuffers = mutableMapOf<Long, VKBuffer>()
    private val computeShaders = mutableMapOf<Long, VKShaderModule>()
    private val computePipelines = mutableMapOf<String, VKComputePipeline>()

    override fun uploadTexture(imageBuffer: ImageBuffer): GpuTexture {
        val rgba = imageBuffer.asRgba8888()
        val vkTex = vkContext.createTexture(
            VKTextureDescriptor(
                width = rgba.width,
                height = rgba.height,
                format = VKTextureFormat.RGBA8_UNORM,
                usage = setOf(VKTextureUsage.SAMPLED, VKTextureUsage.COPY_DST)
            ),
            initialRgbaBytes = rgba.bytes
        )
        textureCache[vkTex.id] = rgba
        return GpuTexture(
            id = vkTex.id,
            width = rgba.width,
            height = rgba.height,
            pixelFormat = PixelFormat.RGBA_8888,
            backendType = GpuBackendType.VULKAN
        )
    }

    override fun updateTexture(texture: GpuTexture, imageBuffer: ImageBuffer) {
        val rgba = imageBuffer.asRgba8888()
        vkContext.writeTexture(
            VKTexture(texture.id, rgba.width, rgba.height, VKTextureFormat.RGBA8_UNORM),
            rgba.width,
            rgba.height,
            rgba.bytes
        )
        textureCache[texture.id] = rgba
    }

    override fun createEmptyTexture(width: Int, height: Int, pixelFormat: PixelFormat): GpuTexture {
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        val blank = ImageBuffer(safeW, safeH, PixelFormat.RGBA_8888)
        val vkTex = vkContext.createTexture(
            VKTextureDescriptor(
                width = safeW,
                height = safeH,
                format = VKTextureFormat.RGBA8_UNORM,
                usage = setOf(VKTextureUsage.SAMPLED, VKTextureUsage.COPY_DST, VKTextureUsage.RENDER_ATTACHMENT)
            ),
            initialRgbaBytes = blank.bytes
        )
        textureCache[vkTex.id] = blank
        return GpuTexture(
            id = vkTex.id,
            width = safeW,
            height = safeH,
            pixelFormat = pixelFormat,
            backendType = GpuBackendType.VULKAN
        )
    }

    override fun downloadTexture(texture: GpuTexture): ImageBuffer =
        textureCache[texture.id]?.copy() ?: ImageBuffer(texture.width, texture.height, texture.pixelFormat)

    override fun destroyTexture(texture: GpuTexture) {
        vkContext.destroyTexture(VKTexture(texture.id, texture.width, texture.height))
        textureCache.remove(texture.id)
    }

    override fun createBuffer(sizeBytes: Long, usage: GpuBufferUsage): GpuBuffer {
        val desc = VKBufferDescriptor(
            sizeBytes = sizeBytes,
            usage = setOf(VKBufferUsage.VERTEX, VKBufferUsage.STORAGE, VKBufferUsage.COPY_SRC, VKBufferUsage.COPY_DST)
        )
        val vkBuf = vkContext.createBuffer(desc)
        val compBuf = if (computeVk === vkContext) vkBuf else computeVk.createBuffer(desc)
        computeBuffers[vkBuf.id] = compBuf
        return GpuBuffer(
            id = vkBuf.id,
            sizeBytes = sizeBytes,
            usage = usage,
            backendType = GpuBackendType.VULKAN
        )
    }

    override fun uploadBufferFloats(buffer: GpuBuffer, data: FloatArray) {
        vkContext.writeBuffer(
            VKBuffer(buffer.id, buffer.sizeBytes, setOf(VKBufferUsage.VERTEX, VKBufferUsage.STORAGE, VKBufferUsage.COPY_DST)),
            data
        )
        val compBuf = computeBuffers[buffer.id]
        if (compBuf != null && computeVk !== vkContext) {
            computeVk.writeBuffer(compBuf, data)
        }
    }

    override fun destroyBuffer(buffer: GpuBuffer) {
        vkContext.destroyBuffer(
            VKBuffer(buffer.id, buffer.sizeBytes, setOf(VKBufferUsage.VERTEX, VKBufferUsage.STORAGE, VKBufferUsage.COPY_DST))
        )
        val compBuf = computeBuffers.remove(buffer.id)
        if (compBuf != null && computeVk !== vkContext) {
            computeVk.destroyBuffer(compBuf)
        }
    }

    override fun compileComputeOrFragmentKernel(
        vulkanGlsl450: String,
        gles300Shader: String
    ): GpuShaderProgram {
        val module = vkContext.createShaderModule(
            GpuShaderStageSource(
                stage = ShaderType.FRAGMENT,
                glsl450Source = vulkanGlsl450
            )
        )
        return GpuShaderProgram(
            id = nextId++,
            vulkanGlsl450Source = vulkanGlsl450,
            gles300ShaderSource = gles300Shader,
            stage = GpuShaderStage.FRAGMENT,
            backendType = GpuBackendType.VULKAN,
            vulkanModuleHandle = module.id
        )
    }

    override fun destroyShaderProgram(program: GpuShaderProgram) {
        if (program.vulkanModuleHandle != 0L) {
            if (program.stage == GpuShaderStage.COMPUTE) {
                computeShaders.remove(program.vulkanModuleHandle)?.let { computeVk.destroyShaderModule(it) }
            } else {
                vkContext.destroyShaderModule(VKShaderModule(program.vulkanModuleHandle, ShaderType.FRAGMENT))
            }
        }
    }

    override fun dispatchImageKernel(
        program: GpuShaderProgram,
        inputs: List<GpuTexture>,
        output: GpuTexture,
        uniforms: FloatArray
    ) {
        val firstInput = inputs.firstOrNull()?.let { textureCache[it.id] }
        if (firstInput != null) {
            textureCache[output.id] = firstInput
        }
        vkContext.waitIdle()
    }

    override fun createComputeProgram(
        spirvBytes: ByteArray,
        entryPoint: String,
        label: String?
    ): GpuShaderProgram {
        val module = computeVk.createShaderModule(
            GpuShaderStageSource(
                stage = ShaderType.COMPUTE,
                spirvBytes = spirvBytes
            )
        )
        computeShaders[module.id] = module
        return GpuShaderProgram(
            id = nextId++,
            vulkanGlsl450Source = label ?: "",
            gles300ShaderSource = "",
            stage = GpuShaderStage.COMPUTE,
            backendType = GpuBackendType.VULKAN,
            vulkanModuleHandle = module.id
        )
    }

    override fun createComputeProgramFromGlsl(glslSource: String, label: String?): GpuShaderProgram {
        val spirv = if (GpuComputeFactory.supportsRuntimeGlslCompilation) {
            GpuComputeFactory.compileGlslComputeToSpirv(glslSource) ?: ByteArray(0)
        } else if (computeVk.contextInfo.isHardwareCompute) {
            throw UnsupportedBackendCapabilityException(
                capability = "runtimeGlslToSpirvCompilation",
                backendName = computeVk.contextInfo.adapterName,
                message = "Native desktop hardware Vulkan compute requires precompiled SPIR-V bytecode."
            )
        } else {
            ByteArray(0)
        }
        val module = computeVk.createShaderModule(
            GpuShaderStageSource(
                stage = ShaderType.COMPUTE,
                glsl450Source = glslSource,
                spirvBytes = spirv
            )
        )
        computeShaders[module.id] = module
        return GpuShaderProgram(
            id = nextId++,
            vulkanGlsl450Source = glslSource,
            gles300ShaderSource = "",
            stage = GpuShaderStage.COMPUTE,
            backendType = GpuBackendType.VULKAN,
            vulkanModuleHandle = module.id
        )
    }

    override fun dispatchCompute(
        program: GpuShaderProgram,
        storageBuffers: Map<Int, GpuBuffer>,
        pushConstants: ByteArray?,
        groupX: Int,
        groupY: Int,
        groupZ: Int
    ) {
        val module = computeShaders[program.vulkanModuleHandle]
            ?: throw IllegalStateException("Compute shader module missing for program ${program.id}")
        val sortedBindings = storageBuffers.keys.sorted()
        val pcLen = pushConstants?.size ?: 0
        val cacheKey = "${program.id}:${sortedBindings.joinToString(",")}:$pcLen"
        val pipeline = computePipelines.getOrPut(cacheKey) {
            computeVk.createComputePipeline(
                VKComputePipelineDescriptor(
                    computeShader = module,
                    bindings = sortedBindings.map { VKBindingLayout(it, VKBindingType.STORAGE_BUFFER) },
                    pushConstantSizeBytes = pcLen
                )
            )
        }
        val entries = sortedBindings.mapNotNull { binding ->
            val gpuBuf = storageBuffers[binding] ?: return@mapNotNull null
            val compBuf = computeBuffers[gpuBuf.id] ?: return@mapNotNull null
            VKBindGroupEntry(binding = binding, buffer = compBuf)
        }
        val bindGroup = computeVk.createBindGroup(VKBindGroupDescriptor(entries))
        try {
            computeVk.beginComputePass()
            computeVk.bindComputePipeline(pipeline)
            computeVk.bindComputeGroup(0, bindGroup)
            if (pushConstants != null && pushConstants.isNotEmpty()) {
                computeVk.pushComputeConstants(0, pushConstants)
            }
            computeVk.dispatchCompute(groupX, groupY, groupZ)
            computeVk.endComputePass()
            computeVk.flushAndWaitCompute()
        } finally {
            computeVk.destroyBindGroup(bindGroup)
        }
    }

    override fun downloadBufferBytes(buffer: GpuBuffer, offset: Long, byteLength: Int): ByteArray {
        val compBuf = computeBuffers[buffer.id] ?: return ByteArray(0)
        return computeVk.readBufferBytes(compBuf, offset, byteLength)
    }
}
