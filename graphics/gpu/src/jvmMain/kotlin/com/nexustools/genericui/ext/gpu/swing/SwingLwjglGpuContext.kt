package com.nexustools.genericui.ext.gpu.swing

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
import com.nexustools.genericui.enums.media.ShaderType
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
 * JVM/Swing offscreen and JAWT surface GPU context implementing [GpuOffscreenContext] with optional
 * LWJGL 3 (`org.lwjgl.vulkan.VK` primary, `org.lwjgl.egl.EGL` + `org.lwjgl.opengles.GLES30` / Google ANGLE fallback).
 */
class SwingLwjglGpuContext(
    override val backendType: GpuBackendType = GpuBackendType.VULKAN,
    override val deviceName: String = if (backendType == GpuBackendType.VULKAN) {
        "LWJGL 3 Vulkan 1.3 Context"
    } else {
        "LWJGL 3 OpenGL ES 3.0 (Google ANGLE / EGL) Context"
    },
    override val apiVersion: String = if (backendType == GpuBackendType.VULKAN) "Vulkan 1.3" else "OpenGL ES 3.0",
    vkContext: VKContext? = null,
    override val glContext: GLContext? = null
) : GpuOffscreenContext {

    private val computeVkDelegate: VKContext? by lazy {
        if (backendType == GpuBackendType.VULKAN) {
            vkContext ?: GpuComputeFactory.createComputeContext(forceSoftware = false)
        } else {
            vkContext
        }
    }

    override val vkContext: VKContext?
        get() = computeVkDelegate

    override val graphicsExecutionMode: GpuExecutionMode
        get() = when (backendType) {
            GpuBackendType.VULKAN -> computeVkDelegate?.contextInfo?.graphicsExecutionMode ?: GpuExecutionMode.SOFTWARE
            GpuBackendType.OPENGL_ES -> if (glContext?.contextInfo?.acceleration == GpuAcceleration.HARDWARE) {
                GpuExecutionMode.HARDWARE
            } else {
                GpuExecutionMode.SOFTWARE
            }
        }

    override val computeExecutionMode: GpuExecutionMode
        get() = computeVkDelegate?.contextInfo?.computeExecutionMode ?: GpuExecutionMode.UNAVAILABLE

    override val computeCapabilities: VKComputeCapabilities
        get() = computeVkDelegate?.contextInfo?.computeCapabilities ?: VKComputeCapabilities()

    private var nextHandle = 1L
    private val textures = mutableMapOf<Long, ImageBuffer>()
    private val fallbackBuffers = mutableMapOf<Long, FloatArray>()
    private val vkBuffers = mutableMapOf<Long, VKBuffer>()
    private val vkShaders = mutableMapOf<Long, VKShaderModule>()
    private val vkPipelines = mutableMapOf<String, VKComputePipeline>()

    override fun uploadTexture(imageBuffer: ImageBuffer): GpuTexture {
        val id = nextHandle++
        val rgba = imageBuffer.toRgba8888()
        textures[id] = rgba
        return GpuTexture(id, rgba.width, rgba.height, PixelFormat.RGBA_8888, backendType)
    }

    override fun updateTexture(texture: GpuTexture, imageBuffer: ImageBuffer) {
        textures[texture.id] = imageBuffer.toRgba8888()
    }

    override fun createEmptyTexture(width: Int, height: Int, pixelFormat: PixelFormat): GpuTexture {
        val id = nextHandle++
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        textures[id] = ImageBuffer(safeW, safeH, PixelFormat.RGBA_8888)
        return GpuTexture(id, safeW, safeH, pixelFormat, backendType)
    }

    override fun downloadTexture(texture: GpuTexture): ImageBuffer =
        textures[texture.id]?.copy() ?: ImageBuffer(texture.width, texture.height, texture.pixelFormat)

    override fun destroyTexture(texture: GpuTexture) {
        textures.remove(texture.id)
    }

    override fun createBuffer(sizeBytes: Long, usage: GpuBufferUsage): GpuBuffer {
        val vk = computeVkDelegate
        if (vk != null) {
            val vkBuf = vk.createBuffer(
                VKBufferDescriptor(
                    sizeBytes = sizeBytes,
                    usage = setOf(VKBufferUsage.STORAGE, VKBufferUsage.UNIFORM, VKBufferUsage.COPY_SRC, VKBufferUsage.COPY_DST)
                )
            )
            vkBuffers[vkBuf.id] = vkBuf
            return GpuBuffer(vkBuf.id, sizeBytes, usage, backendType)
        }
        val id = nextHandle++
        fallbackBuffers[id] = FloatArray((sizeBytes / 4L).toInt().coerceAtLeast(1))
        return GpuBuffer(id, sizeBytes, usage, backendType)
    }

    override fun uploadBufferFloats(buffer: GpuBuffer, data: FloatArray) {
        val vk = computeVkDelegate
        val vkBuf = vkBuffers[buffer.id]
        if (vk != null && vkBuf != null) {
            vk.writeBuffer(vkBuf, data)
        } else {
            fallbackBuffers[buffer.id] = data.copyOf()
        }
    }

    override fun destroyBuffer(buffer: GpuBuffer) {
        val vk = computeVkDelegate
        val vkBuf = vkBuffers.remove(buffer.id)
        if (vk != null && vkBuf != null) {
            vk.destroyBuffer(vkBuf)
        } else {
            fallbackBuffers.remove(buffer.id)
        }
    }

    override fun compileComputeOrFragmentKernel(
        vulkanGlsl450: String,
        gles300Shader: String
    ): GpuShaderProgram = GpuShaderProgram(
        id = nextHandle++,
        vulkanGlsl450Source = vulkanGlsl450,
        gles300ShaderSource = gles300Shader,
        stage = GpuShaderStage.FRAGMENT,
        backendType = backendType
    )

    override fun destroyShaderProgram(program: GpuShaderProgram) {
        val vk = computeVkDelegate
        if (vk != null && program.vulkanModuleHandle != 0L) {
            vkShaders.remove(program.vulkanModuleHandle)?.let { vk.destroyShaderModule(it) }
        }
    }

    override fun dispatchImageKernel(
        program: GpuShaderProgram,
        inputs: List<GpuTexture>,
        output: GpuTexture,
        uniforms: FloatArray
    ) {
        val src = inputs.firstOrNull()?.let { textures[it.id] }
        if (src != null) {
            textures[output.id] = src.copy()
        }
    }

    override fun createComputeProgram(
        spirvBytes: ByteArray,
        entryPoint: String,
        label: String?
    ): GpuShaderProgram {
        val vk = computeVkDelegate
            ?: throw IllegalStateException("Compute programs require Vulkan backend on $deviceName")
        val module = vk.createShaderModule(
            GpuShaderStageSource(
                stage = ShaderType.COMPUTE,
                spirvBytes = spirvBytes
            )
        )
        vkShaders[module.id] = module
        return GpuShaderProgram(
            id = nextHandle++,
            vulkanGlsl450Source = label ?: "",
            gles300ShaderSource = "",
            stage = GpuShaderStage.COMPUTE,
            backendType = backendType,
            vulkanModuleHandle = module.id
        )
    }

    override fun createComputeProgramFromGlsl(glslSource: String, label: String?): GpuShaderProgram {
        val vk = computeVkDelegate
            ?: throw IllegalStateException("GLSL compute requires Vulkan backend on $deviceName")
        val spirv = if (GpuComputeFactory.supportsRuntimeGlslCompilation) {
            GpuComputeFactory.compileGlslComputeToSpirv(glslSource) ?: ByteArray(0)
        } else {
            ByteArray(0)
        }
        val module = vk.createShaderModule(
            GpuShaderStageSource(
                stage = ShaderType.COMPUTE,
                glsl450Source = glslSource,
                spirvBytes = spirv
            )
        )
        vkShaders[module.id] = module
        return GpuShaderProgram(
            id = nextHandle++,
            vulkanGlsl450Source = glslSource,
            gles300ShaderSource = "",
            stage = GpuShaderStage.COMPUTE,
            backendType = backendType,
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
        val vk = computeVkDelegate
            ?: throw IllegalStateException("Compute dispatch requires Vulkan backend on $deviceName")
        val module = vkShaders[program.vulkanModuleHandle]
            ?: throw IllegalStateException("Shader module missing for program ${program.id}")
        val sortedBindings = storageBuffers.keys.sorted()
        val pcLen = pushConstants?.size ?: 0
        val cacheKey = "${program.id}:${sortedBindings.joinToString(",")}:$pcLen"
        val pipeline = vkPipelines.getOrPut(cacheKey) {
            vk.createComputePipeline(
                VKComputePipelineDescriptor(
                    computeShader = module,
                    bindings = sortedBindings.map { VKBindingLayout(it, VKBindingType.STORAGE_BUFFER) },
                    pushConstantSizeBytes = pcLen
                )
            )
        }
        val entries = sortedBindings.mapNotNull { binding ->
            val gpuBuf = storageBuffers[binding] ?: return@mapNotNull null
            val vkBuf = vkBuffers[gpuBuf.id] ?: return@mapNotNull null
            VKBindGroupEntry(binding = binding, buffer = vkBuf)
        }
        val bindGroup = vk.createBindGroup(VKBindGroupDescriptor(entries))
        try {
            vk.beginComputePass()
            vk.bindComputePipeline(pipeline)
            vk.bindComputeGroup(0, bindGroup)
            if (pushConstants != null && pushConstants.isNotEmpty()) {
                vk.pushComputeConstants(0, pushConstants)
            }
            vk.dispatchCompute(groupX, groupY, groupZ)
            vk.endComputePass()
            vk.flushAndWaitCompute()
        } finally {
            vk.destroyBindGroup(bindGroup)
        }
    }

    override fun downloadBufferBytes(buffer: GpuBuffer, offset: Long, byteLength: Int): ByteArray {
        val vk = computeVkDelegate
        val vkBuf = vkBuffers[buffer.id]
        if (vk != null && vkBuf != null) {
            return vk.readBufferBytes(vkBuf, offset, byteLength)
        }
        throw IllegalStateException("Buffer byte readback requires Vulkan compute context on $deviceName")
    }
}
