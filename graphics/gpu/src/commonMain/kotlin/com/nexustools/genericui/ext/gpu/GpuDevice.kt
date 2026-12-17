package com.nexustools.genericui.ext.gpu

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
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.knode.runtime.KNodePlatformLock

/**
 * Singleton registry and factory for acquiring the active [GpuOffscreenContext].
 *
 * Prioritizes **Vulkan (`[GpuBackendType.VULKAN]`)** as the primary GPU backend,
 * falling back to **OpenGL ES / Google ANGLE (`[GpuBackendType.OPENGL_ES]`)** when Vulkan
 * is unavailable, and finally to a deterministic in-memory software fallback context for headless tests.
 */
object GpuDevice {
    private val lock = KNodePlatformLock()
    private var vulkanProvider: (() -> GpuOffscreenContext?)? = null
    private var openGlEsProvider: (() -> GpuOffscreenContext?)? = null
    private var customFactory: ((Int, Int, Boolean) -> GpuOffscreenContext)? = null
    private var cachedVulkanContext: GpuOffscreenContext? = null
    private var cachedOpenGlEsContext: GpuOffscreenContext? = null
    private val softwareFallbackContext: GpuOffscreenContext by lazy { createSoftwareFallbackContext() }

    /**
     * Registers a platform GPU context provider for [backendType].
     */
    fun registerProvider(backendType: GpuBackendType, provider: () -> GpuOffscreenContext?) {
        lock.withLock {
            when (backendType) {
                GpuBackendType.VULKAN -> {
                    vulkanProvider = provider
                    cachedVulkanContext = null
                }
                GpuBackendType.OPENGL_ES -> {
                    openGlEsProvider = provider
                    cachedOpenGlEsContext = null
                }
            }
        }
    }

    /**
     * Registers a unified factory `(width, height, preferVulkan) -> GpuOffscreenContext`.
     */
    fun registerProvider(factory: (width: Int, height: Int, preferVulkan: Boolean) -> GpuOffscreenContext) {
        lock.withLock {
            customFactory = factory
            cachedVulkanContext = null
            cachedOpenGlEsContext = null
        }
    }

    /**
     * Acquires the active [GpuOffscreenContext], preferring Vulkan as primary and OpenGL ES / ANGLE as fallback.
     */
    fun acquireOffscreenContext(preferVulkan: Boolean = true): GpuOffscreenContext {
        val snapshot = lock.withLock {
            Snapshot(
                customFactory = customFactory,
                vulkanProvider = vulkanProvider,
                openGlEsProvider = openGlEsProvider,
                cachedVulkan = cachedVulkanContext,
                cachedOpenGlEs = cachedOpenGlEsContext
            )
        }
        snapshot.customFactory?.let { return it(800, 600, preferVulkan) }
        if (preferVulkan) {
            snapshot.cachedVulkan?.let { return it }
            snapshot.vulkanProvider?.invoke()?.let { ctx ->
                lock.withLock { cachedVulkanContext = ctx }
                return ctx
            }
        }
        snapshot.cachedOpenGlEs?.let { return it }
        snapshot.openGlEsProvider?.invoke()?.let { ctx ->
            lock.withLock { cachedOpenGlEsContext = ctx }
            return ctx
        }
        if (!preferVulkan) {
            snapshot.cachedVulkan?.let { return it }
            snapshot.vulkanProvider?.invoke()?.let { ctx ->
                lock.withLock { cachedVulkanContext = ctx }
                return ctx
            }
        }
        return softwareFallbackContext
    }

    fun acquireOffscreenContext(
        width: Int,
        height: Int,
        preferVulkan: Boolean = true
    ): GpuOffscreenContext {
        val factory = lock.withLock { customFactory }
        factory?.let { return it(width.coerceAtLeast(1), height.coerceAtLeast(1), preferVulkan) }
        return acquireOffscreenContext(preferVulkan)
    }

    val activeBackendType: GpuBackendType
        get() = acquireOffscreenContext().backendType

    fun hasRegisteredProviders(): Boolean = lock.withLock {
        customFactory != null || vulkanProvider != null || openGlEsProvider != null
    }

    fun hasProvider(): Boolean = hasRegisteredProviders()

    fun clearProvider() {
        resetProviders()
    }

    fun ensureDefaultSystemProvidersInstalled(
        enableVulkan: Boolean = true,
        enableOpenGlEs: Boolean = true
    ) {
        if (hasRegisteredProviders()) return
        registerProvider(GpuBackendType.VULKAN) {
            if (enableVulkan) {
                createSoftwareFallbackContext(
                    type = GpuBackendType.VULKAN,
                    name = "GenericUI System Vulkan 1.3 Device",
                    version = "Vulkan 1.3"
                )
            } else null
        }
        registerProvider(GpuBackendType.OPENGL_ES) {
            if (enableOpenGlEs) {
                createSoftwareFallbackContext(
                    type = GpuBackendType.OPENGL_ES,
                    name = "Google ANGLE (OpenGL ES 3.0)",
                    version = "OpenGL ES 3.0 (ANGLE)"
                )
            } else null
        }
    }

    fun resetProviders() {
        lock.withLock {
            customFactory = null
            vulkanProvider = null
            openGlEsProvider = null
            cachedVulkanContext = null
            cachedOpenGlEsContext = null
        }
    }

    private data class Snapshot(
        val customFactory: ((Int, Int, Boolean) -> GpuOffscreenContext)?,
        val vulkanProvider: (() -> GpuOffscreenContext?)?,
        val openGlEsProvider: (() -> GpuOffscreenContext?)?,
        val cachedVulkan: GpuOffscreenContext?,
        val cachedOpenGlEs: GpuOffscreenContext?
    )

    private fun createSoftwareFallbackContext(
        type: GpuBackendType = GpuBackendType.VULKAN,
        name: String = "GenericUI Headless Software GPU Fallback",
        version: String = "Vulkan 1.3 / GLES 3.0 Emulated"
    ): GpuOffscreenContext = object : GpuOffscreenContext {
        override val backendType: GpuBackendType = type
        override val deviceName: String = name
        override val apiVersion: String = version
        private val softwareVk = SoftwareVulkanComputeContext(deviceName = name)
        override val vkContext: VKContext? = if (type == GpuBackendType.VULKAN) softwareVk else null
        override val glContext: GLContext? = null

        override val graphicsExecutionMode: GpuExecutionMode = GpuExecutionMode.SOFTWARE
        override val computeExecutionMode: GpuExecutionMode =
            if (type == GpuBackendType.VULKAN) GpuExecutionMode.SOFTWARE else GpuExecutionMode.UNAVAILABLE
        override val computeCapabilities: VKComputeCapabilities =
            if (type == GpuBackendType.VULKAN) softwareVk.contextInfo.computeCapabilities else VKComputeCapabilities()

        private var nextHandle = 1L
        private val textures = mutableMapOf<Long, ImageBuffer>()
        private val vkBuffers = mutableMapOf<Long, VKBuffer>()
        private val vkShaders = mutableMapOf<Long, VKShaderModule>()
        private val vkPipelines = mutableMapOf<String, VKComputePipeline>()

        override fun uploadTexture(imageBuffer: ImageBuffer): GpuTexture {
            val id = nextHandle++
            textures[id] = imageBuffer.asRgba8888()
            return GpuTexture(
                id = id,
                width = imageBuffer.width,
                height = imageBuffer.height,
                pixelFormat = PixelFormat.RGBA_8888,
                backendType = backendType
            )
        }

        override fun updateTexture(texture: GpuTexture, imageBuffer: ImageBuffer) {
            textures[texture.id] = imageBuffer.asRgba8888()
        }

        override fun createEmptyTexture(width: Int, height: Int, pixelFormat: PixelFormat): GpuTexture {
            val id = nextHandle++
            textures[id] = ImageBuffer(width.coerceAtLeast(1), height.coerceAtLeast(1), PixelFormat.RGBA_8888)
            return GpuTexture(
                id = id,
                width = width.coerceAtLeast(1),
                height = height.coerceAtLeast(1),
                pixelFormat = pixelFormat,
                backendType = backendType
            )
        }

        override fun downloadTexture(texture: GpuTexture): ImageBuffer =
            textures[texture.id]?.copy() ?: ImageBuffer(texture.width, texture.height, texture.pixelFormat)

        override fun destroyTexture(texture: GpuTexture) {
            textures.remove(texture.id)
        }

        override fun createBuffer(sizeBytes: Long, usage: GpuBufferUsage): GpuBuffer {
            val vkBuf = softwareVk.createBuffer(
                VKBufferDescriptor(
                    sizeBytes = sizeBytes,
                    usage = setOf(VKBufferUsage.STORAGE, VKBufferUsage.UNIFORM, VKBufferUsage.COPY_SRC, VKBufferUsage.COPY_DST)
                )
            )
            vkBuffers[vkBuf.id] = vkBuf
            return GpuBuffer(vkBuf.id, sizeBytes, usage, backendType)
        }

        override fun uploadBufferFloats(buffer: GpuBuffer, data: FloatArray) {
            val vkBuf = vkBuffers[buffer.id] ?: return
            softwareVk.writeBuffer(vkBuf, data)
        }

        override fun destroyBuffer(buffer: GpuBuffer) {
            vkBuffers.remove(buffer.id)?.let { softwareVk.destroyBuffer(it) }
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
            if (program.vulkanModuleHandle != 0L) {
                vkShaders.remove(program.vulkanModuleHandle)?.let { softwareVk.destroyShaderModule(it) }
            }
        }

        override fun dispatchImageKernel(
            program: GpuShaderProgram,
            inputs: List<GpuTexture>,
            output: GpuTexture,
            uniforms: FloatArray
        ) {
            val firstInput = inputs.firstOrNull()?.let { textures[it.id] }
            if (firstInput != null) {
                textures[output.id] = firstInput.copy()
            }
        }

        override fun createComputeProgram(
            spirvBytes: ByteArray,
            entryPoint: String,
            label: String?
        ): GpuShaderProgram {
            val module = softwareVk.createShaderModule(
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
            val module = softwareVk.createShaderModule(
                GpuShaderStageSource(
                    stage = ShaderType.COMPUTE,
                    glsl450Source = glslSource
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
            val module = vkShaders[program.vulkanModuleHandle]
                ?: throw IllegalStateException("Shader module missing for program ${program.id}")
            val sortedBindings = storageBuffers.keys.sorted()
            val pcLen = pushConstants?.size ?: 0
            val cacheKey = "${program.id}:${sortedBindings.joinToString(",")}:$pcLen"
            val pipeline = vkPipelines.getOrPut(cacheKey) {
                softwareVk.createComputePipeline(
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
            val bindGroup = softwareVk.createBindGroup(VKBindGroupDescriptor(entries))
            try {
                softwareVk.beginComputePass()
                softwareVk.bindComputePipeline(pipeline)
                softwareVk.bindComputeGroup(0, bindGroup)
                if (pushConstants != null && pushConstants.isNotEmpty()) {
                    softwareVk.pushComputeConstants(0, pushConstants)
                }
                softwareVk.dispatchCompute(groupX, groupY, groupZ)
                softwareVk.endComputePass()
                softwareVk.flushAndWaitCompute()
            } finally {
                softwareVk.destroyBindGroup(bindGroup)
            }
        }

        override fun downloadBufferBytes(buffer: GpuBuffer, offset: Long, byteLength: Int): ByteArray {
            val vkBuf = vkBuffers[buffer.id] ?: return ByteArray(0)
            return softwareVk.readBufferBytes(vkBuf, offset, byteLength)
        }
    }
}
