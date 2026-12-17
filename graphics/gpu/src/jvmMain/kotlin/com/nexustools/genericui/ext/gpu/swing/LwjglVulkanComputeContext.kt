package com.nexustools.genericui.ext.gpu.swing

import com.nexustools.genericui.component.media.GLIndexType
import com.nexustools.genericui.component.media.GpuShaderStageSource
import com.nexustools.genericui.component.media.VKApiVersion
import com.nexustools.genericui.component.media.VKBackendKind
import com.nexustools.genericui.component.media.VKBindGroup
import com.nexustools.genericui.component.media.VKBindGroupDescriptor
import com.nexustools.genericui.component.media.VKBindingLayout
import com.nexustools.genericui.component.media.VKBindingType
import com.nexustools.genericui.component.media.VKBuffer
import com.nexustools.genericui.component.media.VKBufferDescriptor
import com.nexustools.genericui.component.media.VKBufferUsage
import com.nexustools.genericui.component.media.VKComputeCapabilities
import com.nexustools.genericui.component.media.VKComputePipeline
import com.nexustools.genericui.component.media.VKComputePipelineDescriptor
import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.component.media.VKContextInfo
import com.nexustools.genericui.component.media.VKDeviceAttributes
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
import com.nexustools.genericui.ext.gpu.GpuAcceleration
import com.nexustools.genericui.ext.gpu.GpuDeviceType
import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import kotlinx.coroutines.CancellationException
import org.lwjgl.PointerBuffer
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.util.shaderc.Shaderc
import org.lwjgl.vulkan.VK10
import org.lwjgl.vulkan.VK11
import org.lwjgl.vulkan.VkApplicationInfo
import org.lwjgl.vulkan.VkBufferCopy
import org.lwjgl.vulkan.VkBufferCreateInfo
import org.lwjgl.vulkan.VkCommandBuffer
import org.lwjgl.vulkan.VkCommandBufferAllocateInfo
import org.lwjgl.vulkan.VkCommandBufferBeginInfo
import org.lwjgl.vulkan.VkCommandPoolCreateInfo
import org.lwjgl.vulkan.VkComputePipelineCreateInfo
import org.lwjgl.vulkan.VkDescriptorBufferInfo
import org.lwjgl.vulkan.VkDescriptorPoolCreateInfo
import org.lwjgl.vulkan.VkDescriptorPoolSize
import org.lwjgl.vulkan.VkDescriptorSetAllocateInfo
import org.lwjgl.vulkan.VkDescriptorSetLayoutBinding
import org.lwjgl.vulkan.VkDescriptorSetLayoutCreateInfo
import org.lwjgl.vulkan.VkDevice
import org.lwjgl.vulkan.VkDeviceCreateInfo
import org.lwjgl.vulkan.VkDeviceQueueCreateInfo
import org.lwjgl.vulkan.VkFenceCreateInfo
import org.lwjgl.vulkan.VkInstance
import org.lwjgl.vulkan.VkInstanceCreateInfo
import org.lwjgl.vulkan.VkMemoryAllocateInfo
import org.lwjgl.vulkan.VkMemoryBarrier
import org.lwjgl.vulkan.VkMemoryRequirements
import org.lwjgl.vulkan.VkPhysicalDevice
import org.lwjgl.vulkan.VkPhysicalDeviceMemoryProperties
import org.lwjgl.vulkan.VkPhysicalDeviceProperties
import org.lwjgl.vulkan.VkPhysicalDeviceProperties2
import org.lwjgl.vulkan.VkPhysicalDeviceSubgroupProperties
import org.lwjgl.vulkan.VkPipelineLayoutCreateInfo
import org.lwjgl.vulkan.VkPipelineShaderStageCreateInfo
import org.lwjgl.vulkan.VkPushConstantRange
import org.lwjgl.vulkan.VkQueue
import org.lwjgl.vulkan.VkQueueFamilyProperties
import org.lwjgl.vulkan.VkShaderModuleCreateInfo
import org.lwjgl.vulkan.VkSpecializationInfo
import org.lwjgl.vulkan.VkSpecializationMapEntry
import org.lwjgl.vulkan.VkSubmitInfo
import org.lwjgl.vulkan.VkWriteDescriptorSet
import java.nio.ByteOrder

/**
 * Hardware-accelerated JVM Vulkan compute [VKContext] backed by LWJGL 3 (`VK10`/`VK11` + `Shaderc`).
 */
class LwjglVulkanComputeContext(
    config: VKDeviceAttributes = VKDeviceAttributes(),
    forceSoftwareDevice: Boolean = false
) : VKContext, AutoCloseable {

    private class BufferAllocation(
        val vkBuffer: Long,
        val vkMemory: Long,
        val sizeBytes: Long
    )

    private class ComputePipelineRecord(
        val pipelineHandle: Long,
        val layoutHandle: Long,
        val descriptorSetLayoutHandle: Long,
        val bindings: List<VKBindingLayout>
    )

    private class CachedDescriptorSetKey(
        val layoutHandle: Long,
        val bindGroupId: Long
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is CachedDescriptorSetKey) return false
            return layoutHandle == other.layoutHandle && bindGroupId == other.bindGroupId
        }

        override fun hashCode(): Int = (layoutHandle * 31L + bindGroupId).toInt()
    }

    private var nextId = 1L
    private val instance: VkInstance
    private val physicalDevice: VkPhysicalDevice
    private val device: VkDevice
    private val computeQueue: VkQueue
    private val commandPool: Long
    private val commandBuffer: VkCommandBuffer
    private val fence: Long
    private val descriptorPool: Long
    private val memoryProperties: VkPhysicalDeviceMemoryProperties = VkPhysicalDeviceMemoryProperties.calloc()

    private val buffers = mutableMapOf<Long, BufferAllocation>()
    private val shaderModules = mutableMapOf<Long, Long>()
    private val computePipelines = mutableMapOf<Long, ComputePipelineRecord>()
    private val bindGroups = mutableMapOf<Long, VKBindGroupDescriptor>()
    private val descriptorSetCache = mutableMapOf<CachedDescriptorSetKey, Long>()

    private var recording = false
    private var hasPendingCommands = false
    private var inComputePass = false
    private var boundPipelineId: Long? = null
    private val boundGroups = mutableMapOf<Int, Pair<VKBindGroup, IntArray>>()
    private var closed = false

    override val contextInfo: VKContextInfo

    private val renderDelegate: DesktopVKContextImpl by lazy {
        DesktopVKContextImpl(config = config, contextInfo = contextInfo)
    }

    override val swapchainWidth: Int
        get() = renderDelegate.swapchainWidth

    override val swapchainHeight: Int
        get() = renderDelegate.swapchainHeight

    override val currentImageIndex: Int
        get() = renderDelegate.currentImageIndex

    init {
        MemoryStack.stackPush().use { stack ->
            val appInfo = VkApplicationInfo.calloc(stack)
                .sType(VK10.VK_STRUCTURE_TYPE_APPLICATION_INFO)
                .pApplicationName(stack.UTF8("GenericUI"))
                .applicationVersion(VK10.VK_MAKE_VERSION(1, 0, 0))
                .pEngineName(stack.UTF8("GenericUI-GPU"))
                .engineVersion(VK10.VK_MAKE_VERSION(1, 0, 0))
                .apiVersion(VK11.VK_API_VERSION_1_1)

            val instInfo = VkInstanceCreateInfo.calloc(stack)
                .sType(VK10.VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO)
                .pApplicationInfo(appInfo)

            val pInstance = stack.mallocPointer(1)
            val instRes = VK10.vkCreateInstance(instInfo, null, pInstance)
            if (instRes != VK10.VK_SUCCESS) {
                throw IllegalStateException("vkCreateInstance failed with VkResult=$instRes")
            }
            instance = VkInstance(pInstance[0], instInfo)

            try {
                val pCount = stack.mallocInt(1)
                val enumRes = VK10.vkEnumeratePhysicalDevices(instance, pCount, null)
                if (enumRes != VK10.VK_SUCCESS || pCount[0] <= 0) {
                    throw IllegalStateException("No Vulkan physical devices found (VkResult=$enumRes)")
                }
                val devCount = pCount[0]
                val pDevs = stack.mallocPointer(devCount)
                checkVk(VK10.vkEnumeratePhysicalDevices(instance, pCount, pDevs), "vkEnumeratePhysicalDevices")

                var chosenDevice: VkPhysicalDevice? = null
                var chosenProps: VkPhysicalDeviceProperties? = null
                var chosenQueueFamily = -1
                var chosenDedicated = false
                var chosenScore = Int.MIN_VALUE

                for (i in 0 until devCount) {
                    val candidate = VkPhysicalDevice(pDevs[i], instance)
                    val props = VkPhysicalDeviceProperties.calloc(stack)
                    VK10.vkGetPhysicalDeviceProperties(candidate, props)

                    val qCountBuf = stack.mallocInt(1)
                    VK10.vkGetPhysicalDeviceQueueFamilyProperties(candidate, qCountBuf, null)
                    val qCount = qCountBuf[0]
                    if (qCount <= 0) continue

                    val qProps = VkQueueFamilyProperties.calloc(qCount, stack)
                    VK10.vkGetPhysicalDeviceQueueFamilyProperties(candidate, qCountBuf, qProps)

                    var computeFamily = -1
                    var dedicated = false
                    for (q in 0 until qCount) {
                        val flags = qProps[q].queueFlags()
                        if ((flags and VK10.VK_QUEUE_COMPUTE_BIT) != 0) {
                            val isDedicated = (flags and VK10.VK_QUEUE_GRAPHICS_BIT) == 0
                            if (computeFamily < 0 || (isDedicated && !dedicated)) {
                                computeFamily = q
                                dedicated = isDedicated
                            }
                        }
                    }
                    if (computeFamily < 0) continue

                    val devType = props.deviceType()
                    val isSoftwareDev = devType == VK10.VK_PHYSICAL_DEVICE_TYPE_CPU
                    if (!forceSoftwareDevice && isSoftwareDev) {
                        // Still allow as lowest fallback? No — caller requests hardware unless forceSoftwareDevice=true.
                        continue
                    }

                    val typeScore = when {
                        forceSoftwareDevice && isSoftwareDev -> 1000
                        devType == VK10.VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU -> 400
                        devType == VK10.VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU -> 300
                        devType == VK10.VK_PHYSICAL_DEVICE_TYPE_VIRTUAL_GPU -> 200
                        devType == VK10.VK_PHYSICAL_DEVICE_TYPE_OTHER -> 100
                        else -> 50
                    } + (if (dedicated) 10 else 0)

                    if (typeScore > chosenScore) {
                        chosenScore = typeScore
                        chosenDevice = candidate
                        chosenProps = props
                        chosenQueueFamily = computeFamily
                        chosenDedicated = dedicated
                    }
                }

                if (chosenDevice == null || chosenProps == null || chosenQueueFamily < 0) {
                    throw IllegalStateException("No suitable Vulkan compute device found")
                }

                physicalDevice = chosenDevice
                VK10.vkGetPhysicalDeviceMemoryProperties(physicalDevice, memoryProperties)

                val vkDevType = when (chosenProps.deviceType()) {
                    VK10.VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU -> VKDeviceType.DISCRETE_GPU
                    VK10.VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU -> VKDeviceType.INTEGRATED_GPU
                    VK10.VK_PHYSICAL_DEVICE_TYPE_VIRTUAL_GPU -> VKDeviceType.VIRTUAL_GPU
                    VK10.VK_PHYSICAL_DEVICE_TYPE_CPU -> VKDeviceType.CPU
                    else -> VKDeviceType.OTHER
                }
                val gpuDevType = when (vkDevType) {
                    VKDeviceType.DISCRETE_GPU -> GpuDeviceType.DISCRETE_GPU
                    VKDeviceType.INTEGRATED_GPU -> GpuDeviceType.INTEGRATED_GPU
                    VKDeviceType.VIRTUAL_GPU -> GpuDeviceType.VIRTUAL_GPU
                    VKDeviceType.CPU -> GpuDeviceType.CPU
                    VKDeviceType.OTHER -> GpuDeviceType.OTHER
                }
                val isCpu = vkDevType == VKDeviceType.CPU
                val execMode = if (isCpu) GpuExecutionMode.SOFTWARE else GpuExecutionMode.HARDWARE
                val accel = if (isCpu) GpuAcceleration.SOFTWARE else GpuAcceleration.HARDWARE
                val adapter = chosenProps.deviceNameString()

                val limits = chosenProps.limits()
                var subgroupSize = 0
                var subgroupArith = false
                if (chosenProps.apiVersion() >= VK11.VK_API_VERSION_1_1) {
                    val subgroupProps = VkPhysicalDeviceSubgroupProperties.calloc(stack)
                        .sType(VK11.VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SUBGROUP_PROPERTIES)
                    val props2 = VkPhysicalDeviceProperties2.calloc(stack)
                        .sType(VK11.VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2)
                        .pNext(subgroupProps.address())
                    VK11.vkGetPhysicalDeviceProperties2(physicalDevice, props2)
                    subgroupSize = subgroupProps.subgroupSize()
                    subgroupArith = (subgroupProps.supportedOperations() and VK11.VK_SUBGROUP_FEATURE_ARITHMETIC_BIT) != 0
                }

                val capabilities = VKComputeCapabilities(
                    computeSupported = true,
                    dedicatedComputeQueue = chosenDedicated,
                    maxWorkGroupCountX = limits.maxComputeWorkGroupCount(0),
                    maxWorkGroupCountY = limits.maxComputeWorkGroupCount(1),
                    maxWorkGroupCountZ = limits.maxComputeWorkGroupCount(2),
                    maxWorkGroupSizeX = limits.maxComputeWorkGroupSize(0),
                    maxWorkGroupSizeY = limits.maxComputeWorkGroupSize(1),
                    maxWorkGroupSizeZ = limits.maxComputeWorkGroupSize(2),
                    maxWorkGroupInvocations = limits.maxComputeWorkGroupInvocations(),
                    maxComputeSharedMemoryBytes = limits.maxComputeSharedMemorySize(),
                    maxStorageBufferRangeBytes = limits.maxStorageBufferRange().toLong() and 0xFFFFFFFFL,
                    subgroupSize = subgroupSize,
                    supportsSubgroupArithmetic = subgroupArith,
                    supportsFloat32Atomics = false,
                    supportsInt64 = false,
                    supportsPushConstantsBytes = limits.maxPushConstantsSize()
                )

                val apiVer = chosenProps.apiVersion()
                val minorVer = VK10.VK_VERSION_MINOR(apiVer)
                val resolvedApiVer = when {
                    minorVer >= 3 -> VKApiVersion.V1_3
                    minorVer == 2 -> VKApiVersion.V1_2
                    else -> VKApiVersion.V1_1
                }

                contextInfo = VKContextInfo(
                    backend = VKBackendKind.LWJGL_VULKAN,
                    apiVersion = resolvedApiVer,
                    deviceName = adapter,
                    deviceType = vkDevType,
                    acceleration = accel,
                    graphicsExecutionMode = execMode,
                    computeExecutionMode = execMode,
                    adapterName = adapter,
                    gpuDeviceType = gpuDevType,
                    computeCapabilities = capabilities
                )

                val priorities = stack.floats(1.0f)
                val queueInfo = VkDeviceQueueCreateInfo.calloc(1, stack)
                queueInfo[0]
                    .sType(VK10.VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO)
                    .queueFamilyIndex(chosenQueueFamily)
                    .pQueuePriorities(priorities)

                val devInfo = VkDeviceCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO)
                    .pQueueCreateInfos(queueInfo)

                val pDevice = stack.mallocPointer(1)
                checkVk(VK10.vkCreateDevice(physicalDevice, devInfo, null, pDevice), "vkCreateDevice")
                device = VkDevice(pDevice[0], physicalDevice, devInfo)

                val pQueue = stack.mallocPointer(1)
                VK10.vkGetDeviceQueue(device, chosenQueueFamily, 0, pQueue)
                computeQueue = VkQueue(pQueue[0], device)

                val poolInfo = VkCommandPoolCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO)
                    .flags(VK10.VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT)
                    .queueFamilyIndex(chosenQueueFamily)
                val pPool = stack.mallocLong(1)
                checkVk(VK10.vkCreateCommandPool(device, poolInfo, null, pPool), "vkCreateCommandPool")
                commandPool = pPool[0]

                val cmdAlloc = VkCommandBufferAllocateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO)
                    .commandPool(commandPool)
                    .level(VK10.VK_COMMAND_BUFFER_LEVEL_PRIMARY)
                    .commandBufferCount(1)
                val pCmd = stack.mallocPointer(1)
                checkVk(VK10.vkAllocateCommandBuffers(device, cmdAlloc, pCmd), "vkAllocateCommandBuffers")
                commandBuffer = VkCommandBuffer(pCmd[0], device)

                val fenceInfo = VkFenceCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_FENCE_CREATE_INFO)
                val pFence = stack.mallocLong(1)
                checkVk(VK10.vkCreateFence(device, fenceInfo, null, pFence), "vkCreateFence")
                fence = pFence[0]

                val poolSizes = VkDescriptorPoolSize.calloc(6, stack)
                poolSizes[0].type(VK10.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).descriptorCount(512)
                poolSizes[1].type(VK10.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER_DYNAMIC).descriptorCount(128)
                poolSizes[2].type(VK10.VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER).descriptorCount(256)
                poolSizes[3].type(VK10.VK_DESCRIPTOR_TYPE_SAMPLED_IMAGE).descriptorCount(128)
                poolSizes[4].type(VK10.VK_DESCRIPTOR_TYPE_STORAGE_IMAGE).descriptorCount(128)
                poolSizes[5].type(VK10.VK_DESCRIPTOR_TYPE_SAMPLER).descriptorCount(128)

                val descPoolInfo = VkDescriptorPoolCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO)
                    .flags(VK10.VK_DESCRIPTOR_POOL_CREATE_FREE_DESCRIPTOR_SET_BIT)
                    .maxSets(256)
                    .pPoolSizes(poolSizes)
                val pDescPool = stack.mallocLong(1)
                checkVk(VK10.vkCreateDescriptorPool(device, descPoolInfo, null, pDescPool), "vkCreateDescriptorPool")
                descriptorPool = pDescPool[0]
            } catch (e: CancellationException) {
                memoryProperties.free()
                VK10.vkDestroyInstance(instance, null)
                throw e
            } catch (err: Error) {
                memoryProperties.free()
                VK10.vkDestroyInstance(instance, null)
                throw err
            } catch (t: Exception) {
                memoryProperties.free()
                VK10.vkDestroyInstance(instance, null)
                throw t
            }
        }
    }

    override fun beginRenderPass(descriptor: VKRenderPassDescriptor) = renderDelegate.beginRenderPass(descriptor)
    override fun endRenderPass() = renderDelegate.endRenderPass()
    override fun setViewport(x: Float, y: Float, width: Float, height: Float, minDepth: Float, maxDepth: Float) =
        renderDelegate.setViewport(x, y, width, height, minDepth, maxDepth)
    override fun setScissor(x: Int, y: Int, width: Int, height: Int) = renderDelegate.setScissor(x, y, width, height)

    override fun createShaderModule(source: GpuShaderStageSource): VKShaderModule {
        val spirv = when {
            source.spirvBytes.isNotEmpty() -> source.spirvBytes
            source.glsl450Source.isNotBlank() -> compileGlslToSpirv(source.glsl450Source, "main")
            else -> throw IllegalArgumentException("GpuShaderStageSource must provide spirvBytes or glsl450Source")
        }
        val nativeBuf = MemoryUtil.memAlloc(spirv.size).order(ByteOrder.nativeOrder())
        try {
            nativeBuf.put(spirv)
            nativeBuf.flip()
            MemoryStack.stackPush().use { stack ->
                val info = VkShaderModuleCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO)
                    .pCode(nativeBuf)
                val pModule = stack.mallocLong(1)
                checkVk(VK10.vkCreateShaderModule(device, info, null, pModule), "vkCreateShaderModule")
                val id = nextId++
                shaderModules[id] = pModule[0]
                return VKShaderModule(id, source.stage)
            }
        } finally {
            MemoryUtil.memFree(nativeBuf)
        }
    }

    override fun destroyShaderModule(module: VKShaderModule) {
        shaderModules.remove(module.id)?.let { vkModule ->
            VK10.vkDestroyShaderModule(device, vkModule, null)
        }
    }

    override fun createRenderPipeline(descriptor: VKRenderPipelineDescriptor): VKPipeline =
        renderDelegate.createRenderPipeline(descriptor)

    override fun bindPipeline(pipeline: VKPipeline) = renderDelegate.bindPipeline(pipeline)
    override fun destroyPipeline(pipeline: VKPipeline) = renderDelegate.destroyPipeline(pipeline)

    override fun createBuffer(descriptor: VKBufferDescriptor): VKBuffer {
        val size = descriptor.sizeBytes.coerceAtLeast(4L)
        var usageFlags = VK10.VK_BUFFER_USAGE_TRANSFER_SRC_BIT or VK10.VK_BUFFER_USAGE_TRANSFER_DST_BIT
        for (u in descriptor.usage) {
            usageFlags = usageFlags or when (u) {
                VKBufferUsage.VERTEX -> VK10.VK_BUFFER_USAGE_VERTEX_BUFFER_BIT
                VKBufferUsage.INDEX -> VK10.VK_BUFFER_USAGE_INDEX_BUFFER_BIT
                VKBufferUsage.UNIFORM -> VK10.VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT
                VKBufferUsage.STORAGE -> VK10.VK_BUFFER_USAGE_STORAGE_BUFFER_BIT
                VKBufferUsage.COPY_SRC -> VK10.VK_BUFFER_USAGE_TRANSFER_SRC_BIT
                VKBufferUsage.COPY_DST -> VK10.VK_BUFFER_USAGE_TRANSFER_DST_BIT
            }
        }
        usageFlags = usageFlags or VK10.VK_BUFFER_USAGE_STORAGE_BUFFER_BIT or VK10.VK_BUFFER_USAGE_INDIRECT_BUFFER_BIT

        MemoryStack.stackPush().use { stack ->
            val bufInfo = VkBufferCreateInfo.calloc(stack)
                .sType(VK10.VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO)
                .size(size)
                .usage(usageFlags)
                .sharingMode(VK10.VK_SHARING_MODE_EXCLUSIVE)
            val pBuf = stack.mallocLong(1)
            checkVk(VK10.vkCreateBuffer(device, bufInfo, null, pBuf), "vkCreateBuffer")
            val vkBuf = pBuf[0]

            val memReq = VkMemoryRequirements.calloc(stack)
            VK10.vkGetBufferMemoryRequirements(device, vkBuf, memReq)

            val memTypeIndex = findMemoryType(
                memReq.memoryTypeBits(),
                VK10.VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT or VK10.VK_MEMORY_PROPERTY_HOST_COHERENT_BIT
            )

            val allocInfo = VkMemoryAllocateInfo.calloc(stack)
                .sType(VK10.VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO)
                .allocationSize(memReq.size())
                .memoryTypeIndex(memTypeIndex)
            val pMem = stack.mallocLong(1)
            checkVk(VK10.vkAllocateMemory(device, allocInfo, null, pMem), "vkAllocateMemory")
            val vkMem = pMem[0]

            checkVk(VK10.vkBindBufferMemory(device, vkBuf, vkMem, 0L), "vkBindBufferMemory")

            val id = nextId++
            buffers[id] = BufferAllocation(vkBuf, vkMem, size)
            return VKBuffer(id, size, descriptor.usage)
        }
    }

    override fun writeBuffer(buffer: VKBuffer, data: ByteArray, offsetBytes: Long) {
        if (data.isEmpty()) return
        val alloc = buffers[buffer.id] ?: return
        val len = data.size.toLong().coerceAtMost(alloc.sizeBytes - offsetBytes)
        if (len <= 0L) return
        MemoryStack.stackPush().use { stack ->
            val ppData = stack.mallocPointer(1)
            checkVk(VK10.vkMapMemory(device, alloc.vkMemory, offsetBytes, len, 0, ppData), "vkMapMemory")
            try {
                val mapped = MemoryUtil.memByteBuffer(ppData[0], len.toInt())
                mapped.put(data, 0, len.toInt())
            } finally {
                VK10.vkUnmapMemory(device, alloc.vkMemory)
            }
        }
    }

    override fun writeBuffer(buffer: VKBuffer, data: FloatArray, offsetBytes: Long) {
        if (data.isEmpty()) return
        val alloc = buffers[buffer.id] ?: return
        val byteLen = (data.size.toLong() * 4L).coerceAtMost(alloc.sizeBytes - offsetBytes)
        val floatCount = (byteLen / 4L).toInt()
        if (floatCount <= 0) return
        MemoryStack.stackPush().use { stack ->
            val ppData = stack.mallocPointer(1)
            checkVk(VK10.vkMapMemory(device, alloc.vkMemory, offsetBytes, byteLen, 0, ppData), "vkMapMemory")
            try {
                val mapped = MemoryUtil.memFloatBuffer(ppData[0], floatCount)
                mapped.put(data, 0, floatCount)
            } finally {
                VK10.vkUnmapMemory(device, alloc.vkMemory)
            }
        }
    }

    override fun destroyBuffer(buffer: VKBuffer) {
        val alloc = buffers.remove(buffer.id) ?: return
        VK10.vkDestroyBuffer(device, alloc.vkBuffer, null)
        VK10.vkFreeMemory(device, alloc.vkMemory, null)
    }

    override fun createTexture(descriptor: VKTextureDescriptor, initialRgbaBytes: ByteArray?): VKTexture =
        renderDelegate.createTexture(descriptor, initialRgbaBytes)
    override fun writeTexture(texture: VKTexture, width: Int, height: Int, rgbaBytes: ByteArray) =
        renderDelegate.writeTexture(texture, width, height, rgbaBytes)
    override fun destroyTexture(texture: VKTexture) = renderDelegate.destroyTexture(texture)
    override fun createSampler(descriptor: VKSamplerDescriptor): VKSampler = renderDelegate.createSampler(descriptor)
    override fun destroySampler(sampler: VKSampler) = renderDelegate.destroySampler(sampler)
    override fun createRenderTarget(width: Int, height: Int, format: VKTextureFormat): VKRenderTarget =
        renderDelegate.createRenderTarget(width, height, format)
    override fun destroyRenderTarget(target: VKRenderTarget) = renderDelegate.destroyRenderTarget(target)

    override fun createBindGroup(descriptor: VKBindGroupDescriptor): VKBindGroup {
        val id = nextId++
        bindGroups[id] = descriptor
        return VKBindGroup(id)
    }

    override fun setBindGroup(index: Int, bindGroup: VKBindGroup) = renderDelegate.setBindGroup(index, bindGroup)

    override fun destroyBindGroup(bindGroup: VKBindGroup) {
        bindGroups.remove(bindGroup.id)
        val keys = descriptorSetCache.keys.filter { it.bindGroupId == bindGroup.id }
        if (keys.isNotEmpty()) {
            MemoryStack.stackPush().use { stack ->
                for (key in keys) {
                    val ds = descriptorSetCache.remove(key) ?: continue
                    VK10.vkFreeDescriptorSets(device, descriptorPool, stack.longs(ds))
                }
            }
        }
    }

    override fun bindVertexBuffer(buffer: VKBuffer, binding: Int, offsetBytes: Long) =
        renderDelegate.bindVertexBuffer(buffer, binding, offsetBytes)
    override fun bindIndexBuffer(buffer: VKBuffer, indexType: GLIndexType, offsetBytes: Long) =
        renderDelegate.bindIndexBuffer(buffer, indexType, offsetBytes)
    override fun pushConstants(pipeline: VKPipeline, values: FloatArray) =
        renderDelegate.pushConstants(pipeline, values)
    override fun draw(vertexCount: Int, instanceCount: Int, firstVertex: Int, firstInstance: Int) =
        renderDelegate.draw(vertexCount, instanceCount, firstVertex, firstInstance)
    override fun drawIndexed(indexCount: Int, instanceCount: Int, firstIndex: Int, vertexOffset: Int, firstInstance: Int) =
        renderDelegate.drawIndexed(indexCount, instanceCount, firstIndex, vertexOffset, firstInstance)
    override fun readPixels(x: Int, y: Int, width: Int, height: Int): ByteArray =
        renderDelegate.readPixels(x, y, width, height)

    override fun waitIdle() {
        flushAndWaitCompute()
        VK10.vkDeviceWaitIdle(device)
    }

    override fun createComputePipeline(descriptor: VKComputePipelineDescriptor): VKComputePipeline {
        val vkShader = shaderModules[descriptor.computeShader.id]
            ?: throw IllegalArgumentException("Unknown shader module id=${descriptor.computeShader.id}")

        MemoryStack.stackPush().use { stack ->
            val layoutBindings = VkDescriptorSetLayoutBinding.calloc(descriptor.bindings.size, stack)
            for (i in descriptor.bindings.indices) {
                val b = descriptor.bindings[i]
                layoutBindings[i]
                    .binding(b.binding)
                    .descriptorType(toVkDescriptorType(b.type))
                    .descriptorCount(1)
                    .stageFlags(VK10.VK_SHADER_STAGE_COMPUTE_BIT)
            }

            val setLayoutInfo = VkDescriptorSetLayoutCreateInfo.calloc(stack)
                .sType(VK10.VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO)
                .pBindings(layoutBindings)
            val pSetLayout = stack.mallocLong(1)
            checkVk(VK10.vkCreateDescriptorSetLayout(device, setLayoutInfo, null, pSetLayout), "vkCreateDescriptorSetLayout")
            val setLayoutHandle = pSetLayout[0]

            val pPushRanges = if (descriptor.pushConstantSizeBytes > 0) {
                val pushRangeBuf = VkPushConstantRange.calloc(1, stack)
                pushRangeBuf[0]
                    .stageFlags(VK10.VK_SHADER_STAGE_COMPUTE_BIT)
                    .offset(0)
                    .size(descriptor.pushConstantSizeBytes)
                pushRangeBuf
            } else {
                null
            }

            val pipeLayoutInfo = VkPipelineLayoutCreateInfo.calloc(stack)
                .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO)
                .pSetLayouts(stack.longs(setLayoutHandle))
                .pPushConstantRanges(pPushRanges)
            val pPipeLayout = stack.mallocLong(1)
            checkVk(VK10.vkCreatePipelineLayout(device, pipeLayoutInfo, null, pPipeLayout), "vkCreatePipelineLayout")
            val pipeLayoutHandle = pPipeLayout[0]

            val specInfo = if (descriptor.specializationConstants.isNotEmpty()) {
                val entries = descriptor.specializationConstants.entries.toList()
                val mapEntries = VkSpecializationMapEntry.calloc(entries.size, stack)
                val specData = stack.malloc(entries.size * 4).order(ByteOrder.nativeOrder())
                for (i in entries.indices) {
                    mapEntries[i]
                        .constantID(entries[i].key)
                        .offset(i * 4)
                        .size(4L)
                    specData.putInt(entries[i].value)
                }
                specData.flip()
                VkSpecializationInfo.calloc(stack)
                    .pMapEntries(mapEntries)
                    .pData(specData)
            } else {
                null
            }

            val stageInfo = VkPipelineShaderStageCreateInfo.calloc(stack)
                .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO)
                .stage(VK10.VK_SHADER_STAGE_COMPUTE_BIT)
                .module(vkShader)
                .pName(stack.UTF8(descriptor.entryPoint))
                .pSpecializationInfo(specInfo)

            val pipeInfo = VkComputePipelineCreateInfo.calloc(1, stack)
            pipeInfo[0]
                .sType(VK10.VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO)
                .stage(stageInfo)
                .layout(pipeLayoutHandle)
                .basePipelineHandle(VK10.VK_NULL_HANDLE)
                .basePipelineIndex(-1)

            val pPipe = stack.mallocLong(1)
            checkVk(VK10.vkCreateComputePipelines(device, VK10.VK_NULL_HANDLE, pipeInfo, null, pPipe), "vkCreateComputePipelines")
            val id = nextId++
            computePipelines[id] = ComputePipelineRecord(
                pipelineHandle = pPipe[0],
                layoutHandle = pipeLayoutHandle,
                descriptorSetLayoutHandle = setLayoutHandle,
                bindings = descriptor.bindings
            )
            return VKComputePipeline(id, descriptor.label)
        }
    }

    override fun destroyComputePipeline(pipeline: VKComputePipeline) {
        val rec = computePipelines.remove(pipeline.id) ?: return
        val keys = descriptorSetCache.keys.filter { it.layoutHandle == rec.descriptorSetLayoutHandle }
        if (keys.isNotEmpty()) {
            MemoryStack.stackPush().use { stack ->
                for (key in keys) {
                    val ds = descriptorSetCache.remove(key) ?: continue
                    VK10.vkFreeDescriptorSets(device, descriptorPool, stack.longs(ds))
                }
            }
        }
        VK10.vkDestroyPipeline(device, rec.pipelineHandle, null)
        VK10.vkDestroyPipelineLayout(device, rec.layoutHandle, null)
        VK10.vkDestroyDescriptorSetLayout(device, rec.descriptorSetLayoutHandle, null)
        if (boundPipelineId == pipeline.id) {
            boundPipelineId = null
        }
    }

    override fun beginComputePass(label: String?) {
        ensureRecording()
        inComputePass = true
        boundPipelineId = null
        boundGroups.clear()
    }

    override fun bindComputePipeline(pipeline: VKComputePipeline) {
        val rec = computePipelines[pipeline.id]
            ?: throw IllegalArgumentException("Unknown compute pipeline id=${pipeline.id}")
        ensureRecording()
        boundPipelineId = pipeline.id
        VK10.vkCmdBindPipeline(commandBuffer, VK10.VK_PIPELINE_BIND_POINT_COMPUTE, rec.pipelineHandle)
    }

    override fun bindComputeGroup(groupIndex: Int, bindGroup: VKBindGroup, dynamicOffsets: IntArray) {
        boundGroups[groupIndex] = Pair(bindGroup, dynamicOffsets.copyOf())
    }

    override fun pushComputeConstants(offsetBytes: Int, data: ByteArray) {
        if (data.isEmpty()) return
        val rec = boundPipelineId?.let { computePipelines[it] }
            ?: throw IllegalStateException("bindComputePipeline must be called before pushComputeConstants")
        ensureRecording()
        MemoryStack.stackPush().use { stack ->
            val buf = stack.malloc(data.size).order(ByteOrder.nativeOrder())
            buf.put(data)
            buf.flip()
            VK10.vkCmdPushConstants(
                commandBuffer,
                rec.layoutHandle,
                VK10.VK_SHADER_STAGE_COMPUTE_BIT,
                offsetBytes,
                buf
            )
        }
        hasPendingCommands = true
    }

    override fun dispatchCompute(groupCountX: Int, groupCountY: Int, groupCountZ: Int) {
        if (groupCountX <= 0 || groupCountY <= 0 || groupCountZ <= 0) return
        val rec = boundPipelineId?.let { computePipelines[it] }
            ?: throw IllegalStateException("bindComputePipeline must be called before dispatchCompute")
        ensureRecording()
        bindActiveDescriptorSets(rec)
        VK10.vkCmdDispatch(commandBuffer, groupCountX, groupCountY, groupCountZ)
        hasPendingCommands = true
    }

    override fun dispatchComputeIndirect(indirectBuffer: VKBuffer, offsetBytes: Long) {
        val alloc = buffers[indirectBuffer.id]
            ?: throw IllegalArgumentException("Unknown indirect buffer id=${indirectBuffer.id}")
        val rec = boundPipelineId?.let { computePipelines[it] }
            ?: throw IllegalStateException("bindComputePipeline must be called before dispatchComputeIndirect")
        ensureRecording()
        bindActiveDescriptorSets(rec)
        VK10.vkCmdDispatchIndirect(commandBuffer, alloc.vkBuffer, offsetBytes)
        hasPendingCommands = true
    }

    override fun computeMemoryBarrier(scope: VKMemoryBarrierScope) {
        ensureRecording()
        val (srcStage, dstStage, srcAccess, dstAccess) = when (scope) {
            VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ -> intArrayOf(
                VK10.VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                VK10.VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                VK10.VK_ACCESS_SHADER_WRITE_BIT,
                VK10.VK_ACCESS_SHADER_READ_BIT or VK10.VK_ACCESS_SHADER_WRITE_BIT
            )
            VKMemoryBarrierScope.SHADER_WRITE_TO_INDIRECT_READ -> intArrayOf(
                VK10.VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                VK10.VK_PIPELINE_STAGE_DRAW_INDIRECT_BIT,
                VK10.VK_ACCESS_SHADER_WRITE_BIT,
                VK10.VK_ACCESS_INDIRECT_COMMAND_READ_BIT
            )
            VKMemoryBarrierScope.SHADER_WRITE_TO_HOST_READ -> intArrayOf(
                VK10.VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                VK10.VK_PIPELINE_STAGE_HOST_BIT,
                VK10.VK_ACCESS_SHADER_WRITE_BIT,
                VK10.VK_ACCESS_HOST_READ_BIT
            )
            VKMemoryBarrierScope.HOST_WRITE_TO_SHADER_READ -> intArrayOf(
                VK10.VK_PIPELINE_STAGE_HOST_BIT,
                VK10.VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                VK10.VK_ACCESS_HOST_WRITE_BIT,
                VK10.VK_ACCESS_SHADER_READ_BIT or VK10.VK_ACCESS_SHADER_WRITE_BIT
            )
            VKMemoryBarrierScope.TRANSFER_WRITE_TO_SHADER_READ -> intArrayOf(
                VK10.VK_PIPELINE_STAGE_TRANSFER_BIT,
                VK10.VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                VK10.VK_ACCESS_TRANSFER_WRITE_BIT,
                VK10.VK_ACCESS_SHADER_READ_BIT or VK10.VK_ACCESS_SHADER_WRITE_BIT
            )
        }
        MemoryStack.stackPush().use { stack ->
            val barrier = VkMemoryBarrier.calloc(1, stack)
            barrier[0]
                .sType(VK10.VK_STRUCTURE_TYPE_MEMORY_BARRIER)
                .srcAccessMask(srcAccess)
                .dstAccessMask(dstAccess)
            VK10.vkCmdPipelineBarrier(
                commandBuffer,
                srcStage,
                dstStage,
                0,
                barrier,
                null,
                null
            )
        }
        hasPendingCommands = true
    }

    override fun endComputePass() {
        inComputePass = false
    }

    private fun emitPreTransferBarrierIfPending() {
        if (!hasPendingCommands) return
        MemoryStack.stackPush().use { stack ->
            val barrier = VkMemoryBarrier.calloc(1, stack)
            barrier[0]
                .sType(VK10.VK_STRUCTURE_TYPE_MEMORY_BARRIER)
                .srcAccessMask(VK10.VK_ACCESS_SHADER_WRITE_BIT or VK10.VK_ACCESS_TRANSFER_WRITE_BIT)
                .dstAccessMask(VK10.VK_ACCESS_TRANSFER_READ_BIT or VK10.VK_ACCESS_TRANSFER_WRITE_BIT)
            VK10.vkCmdPipelineBarrier(
                commandBuffer,
                VK10.VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT or VK10.VK_PIPELINE_STAGE_TRANSFER_BIT,
                VK10.VK_PIPELINE_STAGE_TRANSFER_BIT,
                0,
                barrier,
                null,
                null
            )
        }
    }

    override fun copyBuffer(src: VKBuffer, srcOffset: Long, dst: VKBuffer, dstOffset: Long, byteLength: Long) {
        if (byteLength <= 0L) return
        val srcAlloc = buffers[src.id] ?: return
        val dstAlloc = buffers[dst.id] ?: return
        ensureRecording()
        emitPreTransferBarrierIfPending()
        MemoryStack.stackPush().use { stack ->
            val copy = VkBufferCopy.calloc(1, stack)
            copy[0]
                .srcOffset(srcOffset)
                .dstOffset(dstOffset)
                .size(byteLength)
            VK10.vkCmdCopyBuffer(commandBuffer, srcAlloc.vkBuffer, dstAlloc.vkBuffer, copy)
        }
        hasPendingCommands = true
    }

    override fun fillBuffer(dst: VKBuffer, dstOffset: Long, byteLength: Long, uint32Pattern: Int) {
        val dstAlloc = buffers[dst.id] ?: return
        val actualLen = if (byteLength < 0L) VK10.VK_WHOLE_SIZE else byteLength
        ensureRecording()
        emitPreTransferBarrierIfPending()
        VK10.vkCmdFillBuffer(commandBuffer, dstAlloc.vkBuffer, dstOffset, actualLen, uint32Pattern)
        hasPendingCommands = true
    }

    override fun readBufferBytes(buffer: VKBuffer, offsetBytes: Long, byteLength: Int): ByteArray {
        if (byteLength <= 0) return ByteArray(0)
        if (hasPendingCommands) {
            flushAndWaitCompute()
        }
        val alloc = buffers[buffer.id] ?: return ByteArray(0)
        val avail = (alloc.sizeBytes - offsetBytes).coerceAtLeast(0L)
        val toRead = byteLength.toLong().coerceAtMost(avail).toInt()
        if (toRead <= 0) return ByteArray(0)
        val out = ByteArray(toRead)
        MemoryStack.stackPush().use { stack ->
            val ppData = stack.mallocPointer(1)
            checkVk(VK10.vkMapMemory(device, alloc.vkMemory, offsetBytes, toRead.toLong(), 0, ppData), "vkMapMemory")
            try {
                val mapped = MemoryUtil.memByteBuffer(ppData[0], toRead)
                mapped.get(out, 0, toRead)
            } finally {
                VK10.vkUnmapMemory(device, alloc.vkMemory)
            }
        }
        return out
    }

    override fun flushAndWaitCompute() {
        if (!recording) return
        if (hasPendingCommands) {
            MemoryStack.stackPush().use { stack ->
                val barrier = VkMemoryBarrier.calloc(1, stack)
                barrier[0]
                    .sType(VK10.VK_STRUCTURE_TYPE_MEMORY_BARRIER)
                    .srcAccessMask(VK10.VK_ACCESS_SHADER_WRITE_BIT or VK10.VK_ACCESS_TRANSFER_WRITE_BIT)
                    .dstAccessMask(VK10.VK_ACCESS_HOST_READ_BIT)
                VK10.vkCmdPipelineBarrier(
                    commandBuffer,
                    VK10.VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT or VK10.VK_PIPELINE_STAGE_TRANSFER_BIT,
                    VK10.VK_PIPELINE_STAGE_HOST_BIT,
                    0,
                    barrier,
                    null,
                    null
                )
            }
        }
        checkVk(VK10.vkEndCommandBuffer(commandBuffer), "vkEndCommandBuffer")
        if (hasPendingCommands) {
            MemoryStack.stackPush().use { stack ->
                val pCmd: PointerBuffer = stack.pointers(commandBuffer)
                val submitInfo = VkSubmitInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_SUBMIT_INFO)
                    .pCommandBuffers(pCmd)
                checkVk(VK10.vkQueueSubmit(computeQueue, submitInfo, fence), "vkQueueSubmit")
                checkVk(VK10.vkWaitForFences(device, fence, true, Long.MAX_VALUE), "vkWaitForFences")
                checkVk(VK10.vkResetFences(device, fence), "vkResetFences")
            }
        }
        recording = false
        hasPendingCommands = false
    }

    override fun close() {
        if (closed) return
        closed = true
        try {
            if (hasPendingCommands) {
                flushAndWaitCompute()
            }
            VK10.vkDeviceWaitIdle(device)
        } catch (e: CancellationException) {
            throw e
        } catch (err: Error) {
            throw err
        } catch (_: Exception) {
            // Device teardown continues even if final idle synchronization fails.
        }
        for (pipeId in computePipelines.keys.toList()) {
            destroyComputePipeline(VKComputePipeline(pipeId))
        }
        for (shaderId in shaderModules.keys.toList()) {
            VK10.vkDestroyShaderModule(device, shaderModules.remove(shaderId)!!, null)
        }
        for (bufId in buffers.keys.toList()) {
            destroyBuffer(VKBuffer(bufId, 0L, emptySet()))
        }
        bindGroups.clear()
        descriptorSetCache.clear()
        VK10.vkDestroyDescriptorPool(device, descriptorPool, null)
        VK10.vkDestroyFence(device, fence, null)
        VK10.vkDestroyCommandPool(device, commandPool, null)
        VK10.vkDestroyDevice(device, null)
        memoryProperties.free()
        VK10.vkDestroyInstance(instance, null)
    }

    private fun ensureRecording() {
        if (recording) return
        checkVk(VK10.vkResetCommandBuffer(commandBuffer, 0), "vkResetCommandBuffer")
        MemoryStack.stackPush().use { stack ->
            val beginInfo = VkCommandBufferBeginInfo.calloc(stack)
                .sType(VK10.VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO)
                .flags(VK10.VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT)
            checkVk(VK10.vkBeginCommandBuffer(commandBuffer, beginInfo), "vkBeginCommandBuffer")
        }
        recording = true
    }

    private fun bindActiveDescriptorSets(rec: ComputePipelineRecord) {
        if (boundGroups.isEmpty()) return
        for ((groupIdx, pair) in boundGroups) {
            val (group, dynOffsets) = pair
            if (!bindGroups.containsKey(group.id)) {
                throw IllegalArgumentException("Unknown bind group id=${group.id}")
            }
            val dsHandle = getOrCreateDescriptorSet(rec, group)
            MemoryStack.stackPush().use { stack ->
                val pSets = stack.longs(dsHandle)
                val pDyn = if (dynOffsets.isNotEmpty()) stack.ints(*dynOffsets) else null
                VK10.vkCmdBindDescriptorSets(
                    commandBuffer,
                    VK10.VK_PIPELINE_BIND_POINT_COMPUTE,
                    rec.layoutHandle,
                    groupIdx,
                    pSets,
                    pDyn
                )
            }
        }
    }

    private fun getOrCreateDescriptorSet(
        pipeline: ComputePipelineRecord,
        bindGroup: VKBindGroup
    ): Long {
        val key = CachedDescriptorSetKey(pipeline.descriptorSetLayoutHandle, bindGroup.id)
        descriptorSetCache[key]?.let { return it }

        val desc = bindGroups[bindGroup.id]
            ?: throw IllegalArgumentException("Unknown bind group id=${bindGroup.id}")

        MemoryStack.stackPush().use { stack ->
            val allocInfo = VkDescriptorSetAllocateInfo.calloc(stack)
                .sType(VK10.VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO)
                .descriptorPool(descriptorPool)
                .pSetLayouts(stack.longs(pipeline.descriptorSetLayoutHandle))
            val pSet = stack.mallocLong(1)
            checkVk(VK10.vkAllocateDescriptorSets(device, allocInfo, pSet), "vkAllocateDescriptorSets")
            val ds = pSet[0]

            val bufferEntries = desc.entries.filter { it.buffer != null }
            if (bufferEntries.isNotEmpty()) {
                val writes = VkWriteDescriptorSet.calloc(bufferEntries.size, stack)
                val bindingMap = pipeline.bindings.associateBy { it.binding }
                for (i in bufferEntries.indices) {
                    val entry = bufferEntries[i]
                    val bufAlloc = buffers[entry.buffer!!.id]
                        ?: throw IllegalArgumentException("Unknown buffer id=${entry.buffer.id} in bindGroup")
                    val bufInfo = VkDescriptorBufferInfo.calloc(1, stack)
                    bufInfo[0]
                        .buffer(bufAlloc.vkBuffer)
                        .offset(0L)
                        .range(VK10.VK_WHOLE_SIZE)
                    val vkDescType = bindingMap[entry.binding]?.let { toVkDescriptorType(it.type) }
                        ?: VK10.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER
                    writes[i]
                        .sType(VK10.VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET)
                        .dstSet(ds)
                        .dstBinding(entry.binding)
                        .dstArrayElement(0)
                        .descriptorCount(1)
                        .descriptorType(vkDescType)
                        .pBufferInfo(bufInfo)
                }
                VK10.vkUpdateDescriptorSets(device, writes, null)
            }
            descriptorSetCache[key] = ds
            return ds
        }
    }

    private fun findMemoryType(typeFilter: Int, properties: Int): Int {
        for (i in 0 until memoryProperties.memoryTypeCount()) {
            val mask = 1 shl i
            if ((typeFilter and mask) != 0 &&
                (memoryProperties.memoryTypes(i).propertyFlags() and properties) == properties
            ) {
                return i
            }
        }
        throw IllegalStateException("Failed to find suitable Vulkan memory type (filter=$typeFilter, props=$properties)")
    }

    private fun toVkDescriptorType(type: VKBindingType): Int = when (type) {
        VKBindingType.UNIFORM_BUFFER -> VK10.VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER
        VKBindingType.STORAGE_BUFFER -> VK10.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER
        VKBindingType.STORAGE_BUFFER_DYNAMIC -> VK10.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER_DYNAMIC
        VKBindingType.TEXTURE_2D -> VK10.VK_DESCRIPTOR_TYPE_SAMPLED_IMAGE
        VKBindingType.STORAGE_TEXTURE -> VK10.VK_DESCRIPTOR_TYPE_STORAGE_IMAGE
        VKBindingType.SAMPLER -> VK10.VK_DESCRIPTOR_TYPE_SAMPLER
    }

    private fun checkVk(result: Int, op: String) {
        if (result != VK10.VK_SUCCESS) {
            throw IllegalStateException("$op failed with VkResult=$result")
        }
    }

    companion object {
        fun isVulkanHardwareAvailable(): Boolean = try {
            MemoryStack.stackPush().use { stack ->
                val appInfo = VkApplicationInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_APPLICATION_INFO)
                    .pApplicationName(stack.UTF8("GenericUIProbe"))
                    .apiVersion(VK11.VK_API_VERSION_1_1)
                val instInfo = VkInstanceCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO)
                    .pApplicationInfo(appInfo)
                val pInst = stack.mallocPointer(1)
                if (VK10.vkCreateInstance(instInfo, null, pInst) != VK10.VK_SUCCESS) {
                    return@use false
                }
                val inst = VkInstance(pInst[0], instInfo)
                try {
                    val pCount = stack.mallocInt(1)
                    if (VK10.vkEnumeratePhysicalDevices(inst, pCount, null) != VK10.VK_SUCCESS || pCount[0] <= 0) {
                        return@use false
                    }
                    val pDevs = stack.mallocPointer(pCount[0])
                    if (VK10.vkEnumeratePhysicalDevices(inst, pCount, pDevs) != VK10.VK_SUCCESS) {
                        return@use false
                    }
                    for (i in 0 until pCount[0]) {
                        val dev = VkPhysicalDevice(pDevs[i], inst)
                        val props = VkPhysicalDeviceProperties.calloc(stack)
                        VK10.vkGetPhysicalDeviceProperties(dev, props)
                        if (props.deviceType() != VK10.VK_PHYSICAL_DEVICE_TYPE_CPU) {
                            return@use true
                        }
                    }
                    false
                } finally {
                    VK10.vkDestroyInstance(inst, null)
                }
            }
        } catch (_: UnsatisfiedLinkError) {
            false
        } catch (_: NoClassDefFoundError) {
            false
        } catch (_: Exception) {
            false
        }

        fun compileGlslToSpirv(glslSource: String, entryPoint: String = "main"): ByteArray {
            val compiler = Shaderc.shaderc_compiler_initialize()
            if (compiler == 0L) {
                throw IllegalStateException("shaderc_compiler_initialize failed")
            }
            val options = Shaderc.shaderc_compile_options_initialize()
            if (options == 0L) {
                Shaderc.shaderc_compiler_release(compiler)
                throw IllegalStateException("shaderc_compile_options_initialize failed")
            }
            var result = 0L
            try {
                Shaderc.shaderc_compile_options_set_target_env(
                    options,
                    Shaderc.shaderc_target_env_vulkan,
                    VK10.VK_API_VERSION_1_0
                )
                Shaderc.shaderc_compile_options_set_optimization_level(
                    options,
                    Shaderc.shaderc_optimization_level_performance
                )
                result = Shaderc.shaderc_compile_into_spv(
                    compiler,
                    glslSource,
                    Shaderc.shaderc_glsl_compute_shader,
                    "compute.comp",
                    entryPoint,
                    options
                )
                if (result == 0L) {
                    throw IllegalStateException("shaderc_compile_into_spv returned null result")
                }
                val status = Shaderc.shaderc_result_get_compilation_status(result)
                if (status != Shaderc.shaderc_compilation_status_success) {
                    val err = Shaderc.shaderc_result_get_error_message(result)
                    throw IllegalStateException("GLSL compute compilation failed (status=$status): $err")
                }
                val buf = Shaderc.shaderc_result_get_bytes(result)
                    ?: throw IllegalStateException("shaderc_result_get_bytes returned null")
                val out = ByteArray(buf.remaining())
                buf.get(out)
                return out
            } finally {
                if (result != 0L) Shaderc.shaderc_result_release(result)
                Shaderc.shaderc_compile_options_release(options)
                Shaderc.shaderc_compiler_release(compiler)
            }
        }
    }
}
