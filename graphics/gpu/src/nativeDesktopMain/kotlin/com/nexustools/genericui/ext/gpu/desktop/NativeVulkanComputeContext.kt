@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.gpu.desktop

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
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.FloatVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.cstr
import kotlinx.cinterop.get
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.plus
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.memcpy

/**
 * Hardware-accelerated Kotlin/Native desktop Vulkan compute [VKContext] using dynamic C-ABI bindings
 * over `vulkan-1.dll` (Windows), `libvulkan.so.1` (Linux), or `libMoltenVK.dylib` (macOS).
 */
class NativeVulkanComputeContext(
    config: VKDeviceAttributes = VKDeviceAttributes(),
    forceSoftwareDevice: Boolean = false
) : VKContext {

    private class BufferAllocation(
        val vkBuffer: ULong,
        val vkMemory: ULong,
        val sizeBytes: Long
    )

    private class ComputePipelineRecord(
        val pipelineHandle: ULong,
        val layoutHandle: ULong,
        val descriptorSetLayoutHandle: ULong,
        val bindings: List<VKBindingLayout>
    )

    private class CachedDescriptorSetKey(
        val layoutHandle: ULong,
        val bindGroupId: Long
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is CachedDescriptorSetKey) return false
            return layoutHandle == other.layoutHandle && bindGroupId == other.bindGroupId
        }

        override fun hashCode(): Int = (layoutHandle.toLong() * 31L + bindGroupId).toInt()
    }

    private var nextId = 1L
    private val instance: COpaquePointer
    private val physicalDevice: COpaquePointer
    private val device: COpaquePointer
    private val computeQueue: COpaquePointer
    private val commandPool: ULong
    private val commandBuffer: COpaquePointer
    private val fence: ULong
    private val descriptorPool: ULong

    private val memoryTypeFlags = IntArray(32)
    private var memoryTypeCount = 0

    private val buffers = mutableMapOf<Long, BufferAllocation>()
    private val shaderModules = mutableMapOf<Long, ULong>()
    private val computePipelines = mutableMapOf<Long, ComputePipelineRecord>()
    private val bindGroups = mutableMapOf<Long, VKBindGroupDescriptor>()
    private val descriptorSetCache = mutableMapOf<CachedDescriptorSetKey, ULong>()

    private var recording = false
    private var hasPendingCommands = false
    private var boundPipelineId: Long? = null
    private val boundGroups = mutableMapOf<Int, Pair<VKBindGroup, IntArray>>()
    private var destroyed = false

    // Function pointers
    private val fnDestroyInstance: CPointer<CFunction<(COpaquePointer?, COpaquePointer?) -> Unit>>?
    private val fnDestroyDevice: CPointer<CFunction<(COpaquePointer?, COpaquePointer?) -> Unit>>?
    private val fnDeviceWaitIdle: CPointer<CFunction<(COpaquePointer?) -> Int>>
    private val fnCreateCommandPool: CPointer<CFunction<(COpaquePointer?, COpaquePointer?, COpaquePointer?, CPointer<ULongVar>?) -> Int>>
    private val fnDestroyCommandPool: CPointer<CFunction<(COpaquePointer?, ULong, COpaquePointer?) -> Unit>>?
    private val fnAllocateCommandBuffers: CPointer<CFunction<(COpaquePointer?, COpaquePointer?, CPointer<COpaquePointerVar>?) -> Int>>
    private val fnResetCommandBuffer: CPointer<CFunction<(COpaquePointer?, UInt) -> Int>>
    private val fnBeginCommandBuffer: CPointer<CFunction<(COpaquePointer?, COpaquePointer?) -> Int>>
    private val fnEndCommandBuffer: CPointer<CFunction<(COpaquePointer?) -> Int>>
    private val fnCreateFence: CPointer<CFunction<(COpaquePointer?, COpaquePointer?, COpaquePointer?, CPointer<ULongVar>?) -> Int>>
    private val fnDestroyFence: CPointer<CFunction<(COpaquePointer?, ULong, COpaquePointer?) -> Unit>>?
    private val fnWaitForFences: CPointer<CFunction<(COpaquePointer?, UInt, CPointer<ULongVar>?, UInt, ULong) -> Int>>
    private val fnResetFences: CPointer<CFunction<(COpaquePointer?, UInt, CPointer<ULongVar>?) -> Int>>
    private val fnQueueSubmit: CPointer<CFunction<(COpaquePointer?, UInt, COpaquePointer?, ULong) -> Int>>
    private val fnCreateBuffer: CPointer<CFunction<(COpaquePointer?, COpaquePointer?, COpaquePointer?, CPointer<ULongVar>?) -> Int>>
    private val fnDestroyBuffer: CPointer<CFunction<(COpaquePointer?, ULong, COpaquePointer?) -> Unit>>?
    private val fnGetBufferMemoryRequirements: CPointer<CFunction<(COpaquePointer?, ULong, CPointer<ByteVar>?) -> Unit>>
    private val fnAllocateMemory: CPointer<CFunction<(COpaquePointer?, COpaquePointer?, COpaquePointer?, CPointer<ULongVar>?) -> Int>>
    private val fnFreeMemory: CPointer<CFunction<(COpaquePointer?, ULong, COpaquePointer?) -> Unit>>?
    private val fnBindBufferMemory: CPointer<CFunction<(COpaquePointer?, ULong, ULong, ULong) -> Int>>
    private val fnMapMemory: CPointer<CFunction<(COpaquePointer?, ULong, ULong, ULong, UInt, CPointer<COpaquePointerVar>?) -> Int>>
    private val fnUnmapMemory: CPointer<CFunction<(COpaquePointer?, ULong) -> Unit>>
    private val fnCreateShaderModule: CPointer<CFunction<(COpaquePointer?, COpaquePointer?, COpaquePointer?, CPointer<ULongVar>?) -> Int>>
    private val fnDestroyShaderModule: CPointer<CFunction<(COpaquePointer?, ULong, COpaquePointer?) -> Unit>>?
    private val fnCreateDescriptorSetLayout: CPointer<CFunction<(COpaquePointer?, COpaquePointer?, COpaquePointer?, CPointer<ULongVar>?) -> Int>>
    private val fnDestroyDescriptorSetLayout: CPointer<CFunction<(COpaquePointer?, ULong, COpaquePointer?) -> Unit>>?
    private val fnCreatePipelineLayout: CPointer<CFunction<(COpaquePointer?, COpaquePointer?, COpaquePointer?, CPointer<ULongVar>?) -> Int>>
    private val fnDestroyPipelineLayout: CPointer<CFunction<(COpaquePointer?, ULong, COpaquePointer?) -> Unit>>?
    private val fnCreateComputePipelines: CPointer<CFunction<(COpaquePointer?, ULong, UInt, COpaquePointer?, COpaquePointer?, CPointer<ULongVar>?) -> Int>>
    private val fnDestroyPipeline: CPointer<CFunction<(COpaquePointer?, ULong, COpaquePointer?) -> Unit>>?
    private val fnCreateDescriptorPool: CPointer<CFunction<(COpaquePointer?, COpaquePointer?, COpaquePointer?, CPointer<ULongVar>?) -> Int>>
    private val fnDestroyDescriptorPool: CPointer<CFunction<(COpaquePointer?, ULong, COpaquePointer?) -> Unit>>?
    private val fnAllocateDescriptorSets: CPointer<CFunction<(COpaquePointer?, COpaquePointer?, CPointer<ULongVar>?) -> Int>>
    private val fnFreeDescriptorSets: CPointer<CFunction<(COpaquePointer?, ULong, UInt, CPointer<ULongVar>?) -> Int>>?
    private val fnUpdateDescriptorSets: CPointer<CFunction<(COpaquePointer?, UInt, COpaquePointer?, UInt, COpaquePointer?) -> Unit>>
    private val fnCmdBindPipeline: CPointer<CFunction<(COpaquePointer?, UInt, ULong) -> Unit>>
    private val fnCmdBindDescriptorSets: CPointer<CFunction<(COpaquePointer?, UInt, ULong, UInt, UInt, CPointer<ULongVar>?, UInt, CPointer<UIntVar>?) -> Unit>>
    private val fnCmdPushConstants: CPointer<CFunction<(COpaquePointer?, ULong, UInt, UInt, UInt, COpaquePointer?) -> Unit>>
    private val fnCmdDispatch: CPointer<CFunction<(COpaquePointer?, UInt, UInt, UInt) -> Unit>>
    private val fnCmdDispatchIndirect: CPointer<CFunction<(COpaquePointer?, ULong, ULong) -> Unit>>
    private val fnCmdPipelineBarrier: CPointer<CFunction<(COpaquePointer?, UInt, UInt, UInt, UInt, COpaquePointer?, UInt, COpaquePointer?, UInt, COpaquePointer?) -> Unit>>
    private val fnCmdCopyBuffer: CPointer<CFunction<(COpaquePointer?, ULong, ULong, UInt, COpaquePointer?) -> Unit>>
    private val fnCmdFillBuffer: CPointer<CFunction<(COpaquePointer?, ULong, ULong, ULong, UInt) -> Unit>>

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
        if (!DesktopVulkanNativeApi.isAvailable()) {
            throw IllegalStateException("Native Vulkan loader is not available on this host")
        }

        val fnCreateInstance: CPointer<CFunction<(COpaquePointer?, COpaquePointer?, CPointer<COpaquePointerVar>?) -> Int>> =
            requireSym("vkCreateInstance")
        fnDestroyInstance = DesktopVulkanNativeApi.resolveSymbol("vkDestroyInstance")?.reinterpret()
        val fnEnumDevs: CPointer<CFunction<(COpaquePointer?, CPointer<UIntVar>?, CPointer<COpaquePointerVar>?) -> Int>> =
            requireSym("vkEnumeratePhysicalDevices")
        val fnGetProps: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>?) -> Unit>> =
            requireSym("vkGetPhysicalDeviceProperties")
        val fnGetQueueProps: CPointer<CFunction<(COpaquePointer?, CPointer<UIntVar>?, CPointer<ByteVar>?) -> Unit>> =
            requireSym("vkGetPhysicalDeviceQueueFamilyProperties")
        val fnGetMemProps: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>?) -> Unit>> =
            requireSym("vkGetPhysicalDeviceMemoryProperties")
        val fnCreateDevice: CPointer<CFunction<(COpaquePointer?, COpaquePointer?, COpaquePointer?, CPointer<COpaquePointerVar>?) -> Int>> =
            requireSym("vkCreateDevice")
        val fnGetDeviceQueue: CPointer<CFunction<(COpaquePointer?, UInt, UInt, CPointer<COpaquePointerVar>?) -> Unit>> =
            requireSym("vkGetDeviceQueue")
        val fnGetInstanceProcAddr: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>?) -> COpaquePointer?>>? =
            DesktopVulkanNativeApi.resolveSymbol("vkGetInstanceProcAddr")?.reinterpret()
        val fnGetDeviceProcAddr: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>?) -> COpaquePointer?>>? =
            DesktopVulkanNativeApi.resolveSymbol("vkGetDeviceProcAddr")?.reinterpret()

        memScoped {
            val appName = "GenericUI".cstr.ptr
            val engName = "GenericUI-GPU".cstr.ptr
            val appInfo = allocZeroed(48)
            putU32(appInfo, 0, VK_STRUCTURE_TYPE_APPLICATION_INFO)
            putPtr(appInfo, 16, appName)
            putU32(appInfo, 24, 1u)
            putPtr(appInfo, 32, engName)
            putU32(appInfo, 40, 1u)
            putU32(appInfo, 44, VK_API_VERSION_1_1)

            val instInfo = allocZeroed(64)
            putU32(instInfo, 0, VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO)
            putPtr(instInfo, 24, appInfo)

            val instVar = alloc<COpaquePointerVar>()
            var instRes = fnCreateInstance(instInfo, null, instVar.ptr)
            if (instRes != 0) {
                putU32(appInfo, 44, VK_API_VERSION_1_0)
                instRes = fnCreateInstance(instInfo, null, instVar.ptr)
            }
            checkVk(instRes, "vkCreateInstance")
            instance = instVar.value ?: throw IllegalStateException("vkCreateInstance returned null")

            try {
                val countVar = alloc<UIntVar>()
                countVar.value = 0u
                checkVk(fnEnumDevs(instance, countVar.ptr, null), "vkEnumeratePhysicalDevices(count)")
                val devCount = countVar.value.toInt()
                if (devCount <= 0) {
                    throw IllegalStateException("No Vulkan physical devices enumerated")
                }
                val devs = allocArray<COpaquePointerVar>(devCount)
                countVar.value = devCount.toUInt()
                checkVk(fnEnumDevs(instance, countVar.ptr, devs), "vkEnumeratePhysicalDevices")

                var chosenDev: COpaquePointer? = null
                var chosenQueueFamily = -1
                var chosenDedicated = false
                var chosenScore = Int.MIN_VALUE
                var chosenPropsBytes = ByteArray(1024)

                val propsBuf = allocArray<ByteVar>(1024)
                for (i in 0 until devCount) {
                    val cand = devs[i] ?: continue
                    zeroMem(propsBuf, 1024)
                    fnGetProps(cand, propsBuf)

                    val qCountVar = alloc<UIntVar>()
                    qCountVar.value = 0u
                    fnGetQueueProps(cand, qCountVar.ptr, null)
                    val qCount = qCountVar.value.toInt()
                    if (qCount <= 0) continue

                    val qPropsBuf = allocArray<ByteVar>(qCount * 24)
                    zeroMem(qPropsBuf, qCount * 24)
                    qCountVar.value = qCount.toUInt()
                    fnGetQueueProps(cand, qCountVar.ptr, qPropsBuf)

                    var compFam = -1
                    var dedicated = false
                    for (q in 0 until qCount) {
                        val flags = readU32(qPropsBuf, q * 24).toInt()
                        if ((flags and VK_QUEUE_COMPUTE_BIT) != 0) {
                            val isDed = (flags and VK_QUEUE_GRAPHICS_BIT) == 0
                            if (compFam < 0 || (isDed && !dedicated)) {
                                compFam = q
                                dedicated = isDed
                            }
                        }
                    }
                    if (compFam < 0) continue

                    val devType = readU32(propsBuf, 16).toInt()
                    val isSw = devType == VK_PHYSICAL_DEVICE_TYPE_CPU
                    if (!forceSoftwareDevice && isSw) continue

                    val score = when {
                        forceSoftwareDevice && isSw -> 1000
                        devType == VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU -> 400
                        devType == VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU -> 300
                        devType == VK_PHYSICAL_DEVICE_TYPE_VIRTUAL_GPU -> 200
                        devType == VK_PHYSICAL_DEVICE_TYPE_OTHER -> 100
                        else -> 50
                    } + (if (dedicated) 10 else 0)

                    if (score > chosenScore) {
                        chosenScore = score
                        chosenDev = cand
                        chosenQueueFamily = compFam
                        chosenDedicated = dedicated
                        for (b in 0 until 1024) chosenPropsBytes[b] = propsBuf[b]
                    }
                }

                if (chosenDev == null || chosenQueueFamily < 0) {
                    throw IllegalStateException("No suitable Vulkan compute physical device found")
                }
                physicalDevice = chosenDev

                // Read memory properties (520 bytes)
                val memPropsBuf = allocArray<ByteVar>(528)
                zeroMem(memPropsBuf, 528)
                fnGetMemProps(physicalDevice, memPropsBuf)
                memoryTypeCount = readU32(memPropsBuf, 0).toInt().coerceIn(0, 32)
                for (i in 0 until memoryTypeCount) {
                    memoryTypeFlags[i] = readU32(memPropsBuf, 4 + i * 8).toInt()
                }

                // Extract device properties & limits
                val rawApiVer = readU32FromArray(chosenPropsBytes, 0)
                val rawDevType = readU32FromArray(chosenPropsBytes, 16)
                val adapterName = readCStringFromArray(chosenPropsBytes, 20, 256).ifBlank { "Native Vulkan GPU" }
                val maxStorageRange = readU32FromArray(chosenPropsBytes, 324).toLong() and 0xFFFFFFFFL
                val maxPushConst = readU32FromArray(chosenPropsBytes, 328)
                val maxSharedMem = readU32FromArray(chosenPropsBytes, 512)
                val maxWgCountX = readU32FromArray(chosenPropsBytes, 516)
                val maxWgCountY = readU32FromArray(chosenPropsBytes, 520)
                val maxWgCountZ = readU32FromArray(chosenPropsBytes, 524)
                val maxWgInvoc = readU32FromArray(chosenPropsBytes, 528)
                val maxWgSizeX = readU32FromArray(chosenPropsBytes, 532)
                val maxWgSizeY = readU32FromArray(chosenPropsBytes, 536)
                val maxWgSizeZ = readU32FromArray(chosenPropsBytes, 540)

                var subgroupSize = 0
                var subgroupArith = false
                if (rawApiVer.toUInt() >= VK_API_VERSION_1_1 && fnGetInstanceProcAddr != null) {
                    val fnProps2Raw = fnGetInstanceProcAddr(instance, "vkGetPhysicalDeviceProperties2".cstr.ptr)
                    if (fnProps2Raw != null) {
                        val fnProps2: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>?) -> Unit>> = fnProps2Raw.reinterpret()
                        val subProps = allocZeroed(32)
                        putU32(subProps, 0, VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SUBGROUP_PROPERTIES)
                        val props2 = allocZeroed(1024)
                        putU32(props2, 0, VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2)
                        putPtr(props2, 8, subProps)
                        fnProps2(physicalDevice, props2)
                        subgroupSize = readU32(subProps, 16).toInt()
                        val ops = readU32(subProps, 24).toInt()
                        subgroupArith = (ops and VK_SUBGROUP_FEATURE_ARITHMETIC_BIT) != 0
                    }
                }

                val vkDevType = when (rawDevType) {
                    VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU -> VKDeviceType.DISCRETE_GPU
                    VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU -> VKDeviceType.INTEGRATED_GPU
                    VK_PHYSICAL_DEVICE_TYPE_VIRTUAL_GPU -> VKDeviceType.VIRTUAL_GPU
                    VK_PHYSICAL_DEVICE_TYPE_CPU -> VKDeviceType.CPU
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

                val minorVer = (rawApiVer ushr 12) and 0x3FF
                val resolvedApiVer = when {
                    minorVer >= 3 -> VKApiVersion.V1_3
                    minorVer == 2 -> VKApiVersion.V1_2
                    else -> VKApiVersion.V1_1
                }

                contextInfo = VKContextInfo(
                    backend = VKBackendKind.VULKAN_NATIVE,
                    apiVersion = resolvedApiVer,
                    deviceName = adapterName,
                    deviceType = vkDevType,
                    acceleration = accel,
                    graphicsExecutionMode = execMode,
                    computeExecutionMode = execMode,
                    adapterName = adapterName,
                    gpuDeviceType = gpuDevType,
                    computeCapabilities = VKComputeCapabilities(
                        computeSupported = true,
                        dedicatedComputeQueue = chosenDedicated,
                        maxWorkGroupCountX = maxWgCountX,
                        maxWorkGroupCountY = maxWgCountY,
                        maxWorkGroupCountZ = maxWgCountZ,
                        maxWorkGroupSizeX = maxWgSizeX,
                        maxWorkGroupSizeY = maxWgSizeY,
                        maxWorkGroupSizeZ = maxWgSizeZ,
                        maxWorkGroupInvocations = maxWgInvoc,
                        maxComputeSharedMemoryBytes = maxSharedMem,
                        maxStorageBufferRangeBytes = maxStorageRange,
                        subgroupSize = subgroupSize,
                        supportsSubgroupArithmetic = subgroupArith,
                        supportsFloat32Atomics = false,
                        supportsInt64 = false,
                        supportsPushConstantsBytes = maxPushConst
                    )
                )

                val prio = alloc<FloatVar>()
                prio.value = 1.0f
                val qCreateInfo = allocZeroed(40)
                putU32(qCreateInfo, 0, VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO)
                putU32(qCreateInfo, 20, chosenQueueFamily.toUInt())
                putU32(qCreateInfo, 24, 1u)
                putPtr(qCreateInfo, 32, prio.ptr)

                val devCreateInfo = allocZeroed(72)
                putU32(devCreateInfo, 0, VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO)
                putU32(devCreateInfo, 20, 1u)
                putPtr(devCreateInfo, 24, qCreateInfo)

                val devVar = alloc<COpaquePointerVar>()
                checkVk(fnCreateDevice(physicalDevice, devCreateInfo, null, devVar.ptr), "vkCreateDevice")
                device = devVar.value ?: throw IllegalStateException("vkCreateDevice returned null")

                val qVar = alloc<COpaquePointerVar>()
                fnGetDeviceQueue(device, chosenQueueFamily.toUInt(), 0u, qVar.ptr)
                computeQueue = qVar.value ?: throw IllegalStateException("vkGetDeviceQueue returned null")

                fun resolveDeviceSym(name: String): COpaquePointer {
                    val p = memScoped {
                        fnGetDeviceProcAddr?.invoke(device, name.cstr.ptr)
                    } ?: DesktopVulkanNativeApi.resolveSymbol(name)
                    return p ?: throw IllegalStateException("Missing Vulkan symbol: $name")
                }

                fnDestroyDevice = resolveDeviceSym("vkDestroyDevice").reinterpret()
                fnDeviceWaitIdle = resolveDeviceSym("vkDeviceWaitIdle").reinterpret()
                fnCreateCommandPool = resolveDeviceSym("vkCreateCommandPool").reinterpret()
                fnDestroyCommandPool = resolveDeviceSym("vkDestroyCommandPool").reinterpret()
                fnAllocateCommandBuffers = resolveDeviceSym("vkAllocateCommandBuffers").reinterpret()
                fnResetCommandBuffer = resolveDeviceSym("vkResetCommandBuffer").reinterpret()
                fnBeginCommandBuffer = resolveDeviceSym("vkBeginCommandBuffer").reinterpret()
                fnEndCommandBuffer = resolveDeviceSym("vkEndCommandBuffer").reinterpret()
                fnCreateFence = resolveDeviceSym("vkCreateFence").reinterpret()
                fnDestroyFence = resolveDeviceSym("vkDestroyFence").reinterpret()
                fnWaitForFences = resolveDeviceSym("vkWaitForFences").reinterpret()
                fnResetFences = resolveDeviceSym("vkResetFences").reinterpret()
                fnQueueSubmit = resolveDeviceSym("vkQueueSubmit").reinterpret()
                fnCreateBuffer = resolveDeviceSym("vkCreateBuffer").reinterpret()
                fnDestroyBuffer = resolveDeviceSym("vkDestroyBuffer").reinterpret()
                fnGetBufferMemoryRequirements = resolveDeviceSym("vkGetBufferMemoryRequirements").reinterpret()
                fnAllocateMemory = resolveDeviceSym("vkAllocateMemory").reinterpret()
                fnFreeMemory = resolveDeviceSym("vkFreeMemory").reinterpret()
                fnBindBufferMemory = resolveDeviceSym("vkBindBufferMemory").reinterpret()
                fnMapMemory = resolveDeviceSym("vkMapMemory").reinterpret()
                fnUnmapMemory = resolveDeviceSym("vkUnmapMemory").reinterpret()
                fnCreateShaderModule = resolveDeviceSym("vkCreateShaderModule").reinterpret()
                fnDestroyShaderModule = resolveDeviceSym("vkDestroyShaderModule").reinterpret()
                fnCreateDescriptorSetLayout = resolveDeviceSym("vkCreateDescriptorSetLayout").reinterpret()
                fnDestroyDescriptorSetLayout = resolveDeviceSym("vkDestroyDescriptorSetLayout").reinterpret()
                fnCreatePipelineLayout = resolveDeviceSym("vkCreatePipelineLayout").reinterpret()
                fnDestroyPipelineLayout = resolveDeviceSym("vkDestroyPipelineLayout").reinterpret()
                fnCreateComputePipelines = resolveDeviceSym("vkCreateComputePipelines").reinterpret()
                fnDestroyPipeline = resolveDeviceSym("vkDestroyPipeline").reinterpret()
                fnCreateDescriptorPool = resolveDeviceSym("vkCreateDescriptorPool").reinterpret()
                fnDestroyDescriptorPool = resolveDeviceSym("vkDestroyDescriptorPool").reinterpret()
                fnAllocateDescriptorSets = resolveDeviceSym("vkAllocateDescriptorSets").reinterpret()
                fnFreeDescriptorSets = resolveDeviceSym("vkFreeDescriptorSets").reinterpret()
                fnUpdateDescriptorSets = resolveDeviceSym("vkUpdateDescriptorSets").reinterpret()
                fnCmdBindPipeline = resolveDeviceSym("vkCmdBindPipeline").reinterpret()
                fnCmdBindDescriptorSets = resolveDeviceSym("vkCmdBindDescriptorSets").reinterpret()
                fnCmdPushConstants = resolveDeviceSym("vkCmdPushConstants").reinterpret()
                fnCmdDispatch = resolveDeviceSym("vkCmdDispatch").reinterpret()
                fnCmdDispatchIndirect = resolveDeviceSym("vkCmdDispatchIndirect").reinterpret()
                fnCmdPipelineBarrier = resolveDeviceSym("vkCmdPipelineBarrier").reinterpret()
                fnCmdCopyBuffer = resolveDeviceSym("vkCmdCopyBuffer").reinterpret()
                fnCmdFillBuffer = resolveDeviceSym("vkCmdFillBuffer").reinterpret()

                // Command pool
                val poolInfo = allocZeroed(24)
                putU32(poolInfo, 0, VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO)
                putU32(poolInfo, 16, VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT)
                putU32(poolInfo, 20, chosenQueueFamily.toUInt())
                val poolVar = alloc<ULongVar>()
                checkVk(fnCreateCommandPool(device, poolInfo, null, poolVar.ptr), "vkCreateCommandPool")
                commandPool = poolVar.value

                // Command buffer
                val cmdAllocInfo = allocZeroed(32)
                putU32(cmdAllocInfo, 0, VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO)
                putU64(cmdAllocInfo, 16, commandPool)
                putU32(cmdAllocInfo, 24, 0u) // PRIMARY
                putU32(cmdAllocInfo, 28, 1u)
                val cmdVar = alloc<COpaquePointerVar>()
                checkVk(fnAllocateCommandBuffers(device, cmdAllocInfo, cmdVar.ptr), "vkAllocateCommandBuffers")
                commandBuffer = cmdVar.value ?: throw IllegalStateException("vkAllocateCommandBuffers returned null")

                // Fence
                val fenceInfo = allocZeroed(24)
                putU32(fenceInfo, 0, VK_STRUCTURE_TYPE_FENCE_CREATE_INFO)
                val fenceVar = alloc<ULongVar>()
                checkVk(fnCreateFence(device, fenceInfo, null, fenceVar.ptr), "vkCreateFence")
                fence = fenceVar.value

                // Descriptor pool (6 pool sizes * 8 bytes = 48 bytes)
                val poolSizes = allocZeroed(6 * 8)
                putU32(poolSizes, 0, VK_DESCRIPTOR_TYPE_STORAGE_BUFFER); putU32(poolSizes, 4, 512u)
                putU32(poolSizes, 8, VK_DESCRIPTOR_TYPE_STORAGE_BUFFER_DYNAMIC); putU32(poolSizes, 12, 128u)
                putU32(poolSizes, 16, VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER); putU32(poolSizes, 20, 256u)
                putU32(poolSizes, 24, VK_DESCRIPTOR_TYPE_SAMPLED_IMAGE); putU32(poolSizes, 28, 128u)
                putU32(poolSizes, 32, VK_DESCRIPTOR_TYPE_STORAGE_IMAGE); putU32(poolSizes, 36, 128u)
                putU32(poolSizes, 40, VK_DESCRIPTOR_TYPE_SAMPLER); putU32(poolSizes, 44, 128u)

                val descPoolInfo = allocZeroed(40)
                putU32(descPoolInfo, 0, VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO)
                putU32(descPoolInfo, 16, VK_DESCRIPTOR_POOL_CREATE_FREE_DESCRIPTOR_SET_BIT)
                putU32(descPoolInfo, 20, 256u)
                putU32(descPoolInfo, 24, 6u)
                putPtr(descPoolInfo, 32, poolSizes)
                val descPoolVar = alloc<ULongVar>()
                checkVk(fnCreateDescriptorPool(device, descPoolInfo, null, descPoolVar.ptr), "vkCreateDescriptorPool")
                descriptorPool = descPoolVar.value
            } catch (e: CancellationException) {
                fnDestroyInstance?.invoke(instance, null)
                throw e
            } catch (err: Error) {
                fnDestroyInstance?.invoke(instance, null)
                throw err
            } catch (t: Exception) {
                fnDestroyInstance?.invoke(instance, null)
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
        val spirv = source.spirvBytes
        if (spirv.isEmpty()) {
            throw IllegalArgumentException("NativeVulkanComputeContext requires SPIR-V bytes in GpuShaderStageSource.spirvBytes")
        }
        memScoped {
            val codeBuf = allocArray<ByteVar>(spirv.size)
            spirv.usePinned { pinned ->
                memcpy(codeBuf, pinned.addressOf(0), spirv.size.convert())
            }
            val info = allocZeroed(40)
            putU32(info, 0, VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO)
            putU64(info, 24, spirv.size.toULong())
            putPtr(info, 32, codeBuf)

            val modVar = alloc<ULongVar>()
            checkVk(fnCreateShaderModule(device, info, null, modVar.ptr), "vkCreateShaderModule")
            val id = nextId++
            shaderModules[id] = modVar.value
            return VKShaderModule(id, source.stage)
        }
    }

    override fun destroyShaderModule(module: VKShaderModule) {
        shaderModules.remove(module.id)?.let { handle ->
            fnDestroyShaderModule?.invoke(device, handle, null)
        }
    }

    override fun createRenderPipeline(descriptor: VKRenderPipelineDescriptor): VKPipeline =
        renderDelegate.createRenderPipeline(descriptor)
    override fun bindPipeline(pipeline: VKPipeline) = renderDelegate.bindPipeline(pipeline)
    override fun destroyPipeline(pipeline: VKPipeline) = renderDelegate.destroyPipeline(pipeline)

    override fun createBuffer(descriptor: VKBufferDescriptor): VKBuffer {
        val size = descriptor.sizeBytes.coerceAtLeast(4L)
        var usageFlags = VK_BUFFER_USAGE_TRANSFER_SRC_BIT or
            VK_BUFFER_USAGE_TRANSFER_DST_BIT or
            VK_BUFFER_USAGE_STORAGE_BUFFER_BIT or
            VK_BUFFER_USAGE_INDIRECT_BUFFER_BIT
        for (u in descriptor.usage) {
            usageFlags = usageFlags or when (u) {
                VKBufferUsage.VERTEX -> VK_BUFFER_USAGE_VERTEX_BUFFER_BIT
                VKBufferUsage.INDEX -> VK_BUFFER_USAGE_INDEX_BUFFER_BIT
                VKBufferUsage.UNIFORM -> VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT
                VKBufferUsage.STORAGE -> VK_BUFFER_USAGE_STORAGE_BUFFER_BIT
                VKBufferUsage.COPY_SRC -> VK_BUFFER_USAGE_TRANSFER_SRC_BIT
                VKBufferUsage.COPY_DST -> VK_BUFFER_USAGE_TRANSFER_DST_BIT
            }
        }

        memScoped {
            val bufInfo = allocZeroed(56)
            putU32(bufInfo, 0, VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO)
            putU64(bufInfo, 24, size.toULong())
            putU32(bufInfo, 32, usageFlags)
            putU32(bufInfo, 36, 0u) // EXCLUSIVE

            val bufVar = alloc<ULongVar>()
            checkVk(fnCreateBuffer(device, bufInfo, null, bufVar.ptr), "vkCreateBuffer")
            val vkBuf = bufVar.value

            val memReq = allocZeroed(24)
            fnGetBufferMemoryRequirements(device, vkBuf, memReq)
            val allocSize = readU64(memReq, 0)
            val memTypeBits = readU32(memReq, 16).toInt()
            val memTypeIndex = findMemoryType(
                memTypeBits,
                VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT or VK_MEMORY_PROPERTY_HOST_COHERENT_BIT
            )

            val allocInfo = allocZeroed(32)
            putU32(allocInfo, 0, VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO)
            putU64(allocInfo, 16, allocSize)
            putU32(allocInfo, 24, memTypeIndex.toUInt())

            val memVar = alloc<ULongVar>()
            checkVk(fnAllocateMemory(device, allocInfo, null, memVar.ptr), "vkAllocateMemory")
            val vkMem = memVar.value

            checkVk(fnBindBufferMemory(device, vkBuf, vkMem, 0uL), "vkBindBufferMemory")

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
        memScoped {
            val ppData = alloc<COpaquePointerVar>()
            checkVk(fnMapMemory(device, alloc.vkMemory, offsetBytes.toULong(), len.toULong(), 0u, ppData.ptr), "vkMapMemory")
            try {
                val dst = ppData.value ?: return@memScoped
                data.usePinned { pinned ->
                    memcpy(dst, pinned.addressOf(0), len.convert())
                }
            } finally {
                fnUnmapMemory(device, alloc.vkMemory)
            }
        }
    }

    override fun writeBuffer(buffer: VKBuffer, data: FloatArray, offsetBytes: Long) {
        if (data.isEmpty()) return
        val alloc = buffers[buffer.id] ?: return
        val byteLen = (data.size.toLong() * 4L).coerceAtMost(alloc.sizeBytes - offsetBytes)
        if (byteLen <= 0L) return
        memScoped {
            val ppData = alloc<COpaquePointerVar>()
            checkVk(fnMapMemory(device, alloc.vkMemory, offsetBytes.toULong(), byteLen.toULong(), 0u, ppData.ptr), "vkMapMemory")
            try {
                val dst = ppData.value ?: return@memScoped
                data.usePinned { pinned ->
                    memcpy(dst, pinned.addressOf(0), byteLen.convert())
                }
            } finally {
                fnUnmapMemory(device, alloc.vkMemory)
            }
        }
    }

    override fun destroyBuffer(buffer: VKBuffer) {
        val alloc = buffers.remove(buffer.id) ?: return
        fnDestroyBuffer?.invoke(device, alloc.vkBuffer, null)
        fnFreeMemory?.invoke(device, alloc.vkMemory, null)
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
            memScoped {
                val setVar = alloc<ULongVar>()
                for (key in keys) {
                    val ds = descriptorSetCache.remove(key) ?: continue
                    setVar.value = ds
                    fnFreeDescriptorSets?.invoke(device, descriptorPool, 1u, setVar.ptr)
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
        fnDeviceWaitIdle(device)
    }

    override fun createComputePipeline(descriptor: VKComputePipelineDescriptor): VKComputePipeline {
        val vkShader = shaderModules[descriptor.computeShader.id]
            ?: throw IllegalArgumentException("Unknown shader module id=${descriptor.computeShader.id}")

        memScoped {
            val bindingCount = descriptor.bindings.size
            val bindingsPtr = if (bindingCount > 0) allocZeroed(bindingCount * 24) else null
            if (bindingsPtr != null) {
                for (i in 0 until bindingCount) {
                    val b = descriptor.bindings[i]
                    val off = i * 24
                    putU32(bindingsPtr, off + 0, b.binding.toUInt())
                    putU32(bindingsPtr, off + 4, toVkDescriptorType(b.type))
                    putU32(bindingsPtr, off + 8, 1u)
                    putU32(bindingsPtr, off + 12, VK_SHADER_STAGE_COMPUTE_BIT)
                }
            }

            val setLayoutInfo = allocZeroed(32)
            putU32(setLayoutInfo, 0, VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO)
            putU32(setLayoutInfo, 20, bindingCount.toUInt())
            putPtr(setLayoutInfo, 24, bindingsPtr)

            val setLayoutVar = alloc<ULongVar>()
            checkVk(fnCreateDescriptorSetLayout(device, setLayoutInfo, null, setLayoutVar.ptr), "vkCreateDescriptorSetLayout")
            val setLayoutHandle = setLayoutVar.value

            val pushRangePtr = if (descriptor.pushConstantSizeBytes > 0) {
                allocZeroed(12).apply {
                    putU32(this, 0, VK_SHADER_STAGE_COMPUTE_BIT)
                    putU32(this, 4, 0u)
                    putU32(this, 8, descriptor.pushConstantSizeBytes.toUInt())
                }
            } else null

            val setLayoutArr = alloc<ULongVar>()
            setLayoutArr.value = setLayoutHandle

            val pipeLayoutInfo = allocZeroed(48)
            putU32(pipeLayoutInfo, 0, VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO)
            putU32(pipeLayoutInfo, 20, 1u)
            putPtr(pipeLayoutInfo, 24, setLayoutArr.ptr)
            putU32(pipeLayoutInfo, 32, if (pushRangePtr != null) 1u else 0u)
            putPtr(pipeLayoutInfo, 40, pushRangePtr)

            val pipeLayoutVar = alloc<ULongVar>()
            checkVk(fnCreatePipelineLayout(device, pipeLayoutInfo, null, pipeLayoutVar.ptr), "vkCreatePipelineLayout")
            val pipeLayoutHandle = pipeLayoutVar.value

            val specInfoPtr = if (descriptor.specializationConstants.isNotEmpty()) {
                val entries = descriptor.specializationConstants.entries.toList()
                val mapEntriesPtr = allocZeroed(entries.size * 16)
                val specDataPtr = allocZeroed(entries.size * 4)
                for (i in entries.indices) {
                    putU32(mapEntriesPtr, i * 16 + 0, entries[i].key.toUInt())
                    putU32(mapEntriesPtr, i * 16 + 4, (i * 4).toUInt())
                    putU64(mapEntriesPtr, i * 16 + 8, 4uL)
                    putU32(specDataPtr, i * 4, entries[i].value.toUInt())
                }
                allocZeroed(32).apply {
                    putU32(this, 0, entries.size.toUInt())
                    putPtr(this, 8, mapEntriesPtr)
                    putU64(this, 16, (entries.size * 4).toULong())
                    putPtr(this, 24, specDataPtr)
                }
            } else null

            val entryNamePtr = descriptor.entryPoint.cstr.ptr
            val compPipeInfo = allocZeroed(96)
            putU32(compPipeInfo, 0, VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO)
            // Inline VkPipelineShaderStageCreateInfo at offset 24 (48 bytes)
            putU32(compPipeInfo, 24 + 0, VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO)
            putU32(compPipeInfo, 24 + 20, VK_SHADER_STAGE_COMPUTE_BIT)
            putU64(compPipeInfo, 24 + 24, vkShader)
            putPtr(compPipeInfo, 24 + 32, entryNamePtr)
            putPtr(compPipeInfo, 24 + 40, specInfoPtr)
            putU64(compPipeInfo, 72, pipeLayoutHandle)
            putU32(compPipeInfo, 88, 0xFFFFFFFFu) // basePipelineIndex = -1

            val pipeVar = alloc<ULongVar>()
            checkVk(
                fnCreateComputePipelines(device, 0uL, 1u, compPipeInfo, null, pipeVar.ptr),
                "vkCreateComputePipelines"
            )
            val id = nextId++
            computePipelines[id] = ComputePipelineRecord(
                pipelineHandle = pipeVar.value,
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
            memScoped {
                val setVar = alloc<ULongVar>()
                for (key in keys) {
                    val ds = descriptorSetCache.remove(key) ?: continue
                    setVar.value = ds
                    fnFreeDescriptorSets?.invoke(device, descriptorPool, 1u, setVar.ptr)
                }
            }
        }
        fnDestroyPipeline?.invoke(device, rec.pipelineHandle, null)
        fnDestroyPipelineLayout?.invoke(device, rec.layoutHandle, null)
        fnDestroyDescriptorSetLayout?.invoke(device, rec.descriptorSetLayoutHandle, null)
        if (boundPipelineId == pipeline.id) {
            boundPipelineId = null
        }
    }

    override fun beginComputePass(label: String?) {
        ensureRecording()
        boundPipelineId = null
        boundGroups.clear()
    }

    override fun bindComputePipeline(pipeline: VKComputePipeline) {
        val rec = computePipelines[pipeline.id]
            ?: throw IllegalArgumentException("Unknown compute pipeline id=${pipeline.id}")
        ensureRecording()
        boundPipelineId = pipeline.id
        fnCmdBindPipeline(commandBuffer, VK_PIPELINE_BIND_POINT_COMPUTE, rec.pipelineHandle)
    }

    override fun bindComputeGroup(groupIndex: Int, bindGroup: VKBindGroup, dynamicOffsets: IntArray) {
        boundGroups[groupIndex] = Pair(bindGroup, dynamicOffsets.copyOf())
    }

    override fun pushComputeConstants(offsetBytes: Int, data: ByteArray) {
        if (data.isEmpty()) return
        val rec = boundPipelineId?.let { computePipelines[it] }
            ?: throw IllegalStateException("bindComputePipeline must be called before pushComputeConstants")
        ensureRecording()
        data.usePinned { pinned ->
            fnCmdPushConstants(
                commandBuffer,
                rec.layoutHandle,
                VK_SHADER_STAGE_COMPUTE_BIT,
                offsetBytes.toUInt(),
                data.size.toUInt(),
                pinned.addressOf(0)
            )
        }
        hasPendingCommands = true
    }

    override fun dispatchCompute(groupCountX: Int, groupCountY: Int, groupCountZ: Int) {
        if (groupCountX <= 0 || groupCountY <= 0 || groupCountZ <= 0) return
        ensureRecording()
        bindActiveDescriptorSets()
        fnCmdDispatch(commandBuffer, groupCountX.toUInt(), groupCountY.toUInt(), groupCountZ.toUInt())
        hasPendingCommands = true
    }

    override fun dispatchComputeIndirect(indirectBuffer: VKBuffer, offsetBytes: Long) {
        val alloc = buffers[indirectBuffer.id]
            ?: throw IllegalArgumentException("Unknown indirect buffer id=${indirectBuffer.id}")
        ensureRecording()
        bindActiveDescriptorSets()
        fnCmdDispatchIndirect(commandBuffer, alloc.vkBuffer, offsetBytes.toULong())
        hasPendingCommands = true
    }

    override fun computeMemoryBarrier(scope: VKMemoryBarrierScope) {
        ensureRecording()
        val srcStage: UInt
        val dstStage: UInt
        val srcAccess: UInt
        val dstAccess: UInt
        when (scope) {
            VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ -> {
                srcStage = VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT
                dstStage = VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT
                srcAccess = VK_ACCESS_SHADER_WRITE_BIT
                dstAccess = VK_ACCESS_SHADER_READ_BIT or VK_ACCESS_SHADER_WRITE_BIT
            }
            VKMemoryBarrierScope.SHADER_WRITE_TO_INDIRECT_READ -> {
                srcStage = VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT
                dstStage = VK_PIPELINE_STAGE_DRAW_INDIRECT_BIT
                srcAccess = VK_ACCESS_SHADER_WRITE_BIT
                dstAccess = VK_ACCESS_INDIRECT_COMMAND_READ_BIT
            }
            VKMemoryBarrierScope.SHADER_WRITE_TO_HOST_READ -> {
                srcStage = VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT
                dstStage = VK_PIPELINE_STAGE_HOST_BIT
                srcAccess = VK_ACCESS_SHADER_WRITE_BIT
                dstAccess = VK_ACCESS_HOST_READ_BIT
            }
            VKMemoryBarrierScope.HOST_WRITE_TO_SHADER_READ -> {
                srcStage = VK_PIPELINE_STAGE_HOST_BIT
                dstStage = VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT
                srcAccess = VK_ACCESS_HOST_WRITE_BIT
                dstAccess = VK_ACCESS_SHADER_READ_BIT or VK_ACCESS_SHADER_WRITE_BIT
            }
            VKMemoryBarrierScope.TRANSFER_WRITE_TO_SHADER_READ -> {
                srcStage = VK_PIPELINE_STAGE_TRANSFER_BIT
                dstStage = VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT
                srcAccess = VK_ACCESS_TRANSFER_WRITE_BIT
                dstAccess = VK_ACCESS_SHADER_READ_BIT or VK_ACCESS_SHADER_WRITE_BIT
            }
        }
        memScoped {
            val barrier = allocZeroed(24)
            putU32(barrier, 0, VK_STRUCTURE_TYPE_MEMORY_BARRIER)
            putU32(barrier, 16, srcAccess)
            putU32(barrier, 20, dstAccess)
            fnCmdPipelineBarrier(commandBuffer, srcStage, dstStage, 0u, 1u, barrier, 0u, null, 0u, null)
        }
        hasPendingCommands = true
    }

    override fun endComputePass() {}

    private fun emitPreTransferBarrierIfPending() {
        if (!hasPendingCommands) return
        memScoped {
            val barrier = allocZeroed(24)
            putU32(barrier, 0, VK_STRUCTURE_TYPE_MEMORY_BARRIER)
            putU32(barrier, 16, VK_ACCESS_SHADER_WRITE_BIT or VK_ACCESS_TRANSFER_WRITE_BIT)
            putU32(barrier, 20, VK_ACCESS_TRANSFER_READ_BIT or VK_ACCESS_TRANSFER_WRITE_BIT)
            fnCmdPipelineBarrier(
                commandBuffer,
                VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT or VK_PIPELINE_STAGE_TRANSFER_BIT,
                VK_PIPELINE_STAGE_TRANSFER_BIT,
                0u,
                1u,
                barrier,
                0u,
                null,
                0u,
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
        memScoped {
            val copy = allocZeroed(24)
            putU64(copy, 0, srcOffset.toULong())
            putU64(copy, 8, dstOffset.toULong())
            putU64(copy, 16, byteLength.toULong())
            fnCmdCopyBuffer(commandBuffer, srcAlloc.vkBuffer, dstAlloc.vkBuffer, 1u, copy)
        }
        hasPendingCommands = true
    }

    override fun fillBuffer(dst: VKBuffer, dstOffset: Long, byteLength: Long, uint32Pattern: Int) {
        val dstAlloc = buffers[dst.id] ?: return
        val actualLen = if (byteLength < 0L) 0xFFFFFFFFFFFFFFFFuL else byteLength.toULong()
        ensureRecording()
        emitPreTransferBarrierIfPending()
        fnCmdFillBuffer(commandBuffer, dstAlloc.vkBuffer, dstOffset.toULong(), actualLen, uint32Pattern.toUInt())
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
        memScoped {
            val ppData = alloc<COpaquePointerVar>()
            checkVk(fnMapMemory(device, alloc.vkMemory, offsetBytes.toULong(), toRead.toULong(), 0u, ppData.ptr), "vkMapMemory")
            try {
                val src = ppData.value ?: return@memScoped
                out.usePinned { pinned ->
                    memcpy(pinned.addressOf(0), src, toRead.convert())
                }
            } finally {
                fnUnmapMemory(device, alloc.vkMemory)
            }
        }
        return out
    }

    override fun flushAndWaitCompute() {
        if (!recording) return
        if (hasPendingCommands) {
            memScoped {
                val barrier = allocZeroed(24)
                putU32(barrier, 0, VK_STRUCTURE_TYPE_MEMORY_BARRIER)
                putU32(barrier, 16, VK_ACCESS_SHADER_WRITE_BIT or VK_ACCESS_TRANSFER_WRITE_BIT)
                putU32(barrier, 20, VK_ACCESS_HOST_READ_BIT)
                fnCmdPipelineBarrier(
                    commandBuffer,
                    VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT or VK_PIPELINE_STAGE_TRANSFER_BIT,
                    VK_PIPELINE_STAGE_HOST_BIT,
                    0u,
                    1u,
                    barrier,
                    0u,
                    null,
                    0u,
                    null
                )
            }
        }
        checkVk(fnEndCommandBuffer(commandBuffer), "vkEndCommandBuffer")
        if (hasPendingCommands) {
            memScoped {
                val cmdVar = alloc<COpaquePointerVar>()
                cmdVar.value = commandBuffer
                val submitInfo = allocZeroed(72)
                putU32(submitInfo, 0, VK_STRUCTURE_TYPE_SUBMIT_INFO)
                putU32(submitInfo, 40, 1u)
                putPtr(submitInfo, 48, cmdVar.ptr)
                checkVk(fnQueueSubmit(computeQueue, 1u, submitInfo, fence), "vkQueueSubmit")

                val fenceVar = alloc<ULongVar>()
                fenceVar.value = fence
                checkVk(fnWaitForFences(device, 1u, fenceVar.ptr, 1u, ULong.MAX_VALUE), "vkWaitForFences")
                checkVk(fnResetFences(device, 1u, fenceVar.ptr), "vkResetFences")
            }
        }
        recording = false
        hasPendingCommands = false
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        try {
            if (hasPendingCommands) flushAndWaitCompute()
            fnDeviceWaitIdle(device)
        } catch (e: CancellationException) {
            throw e
        } catch (err: Error) {
            throw err
        } catch (_: Exception) {
            // Native device teardown continues even if final idle synchronization fails.
        }
        for (pipeId in computePipelines.keys.toList()) {
            destroyComputePipeline(VKComputePipeline(pipeId))
        }
        for (shaderId in shaderModules.keys.toList()) {
            shaderModules.remove(shaderId)?.let { fnDestroyShaderModule?.invoke(device, it, null) }
        }
        for (bufId in buffers.keys.toList()) {
            destroyBuffer(VKBuffer(bufId, 0L, emptySet()))
        }
        bindGroups.clear()
        descriptorSetCache.clear()
        fnDestroyDescriptorPool?.invoke(device, descriptorPool, null)
        fnDestroyFence?.invoke(device, fence, null)
        fnDestroyCommandPool?.invoke(device, commandPool, null)
        fnDestroyDevice?.invoke(device, null)
        fnDestroyInstance?.invoke(instance, null)
    }

    private fun ensureRecording() {
        if (recording) return
        checkVk(fnResetCommandBuffer(commandBuffer, 0u), "vkResetCommandBuffer")
        memScoped {
            val beginInfo = allocZeroed(32)
            putU32(beginInfo, 0, VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO)
            putU32(beginInfo, 16, VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT)
            checkVk(fnBeginCommandBuffer(commandBuffer, beginInfo), "vkBeginCommandBuffer")
        }
        recording = true
    }

    private fun bindActiveDescriptorSets() {
        val rec = boundPipelineId?.let { computePipelines[it] } ?: return
        if (boundGroups.isEmpty()) return
        for ((groupIdx, pair) in boundGroups) {
            val (group, dynOffsets) = pair
            val dsHandle = getOrCreateDescriptorSet(rec, group)
            memScoped {
                val setVar = alloc<ULongVar>()
                setVar.value = dsHandle
                val dynPtr = if (dynOffsets.isNotEmpty()) {
                    allocArray<UIntVar>(dynOffsets.size).apply {
                        for (i in dynOffsets.indices) this[i] = dynOffsets[i].toUInt()
                    }
                } else null
                fnCmdBindDescriptorSets(
                    commandBuffer,
                    VK_PIPELINE_BIND_POINT_COMPUTE,
                    rec.layoutHandle,
                    groupIdx.toUInt(),
                    1u,
                    setVar.ptr,
                    dynOffsets.size.toUInt(),
                    dynPtr
                )
            }
        }
    }

    private fun getOrCreateDescriptorSet(
        pipeline: ComputePipelineRecord,
        bindGroup: VKBindGroup
    ): ULong {
        val key = CachedDescriptorSetKey(pipeline.descriptorSetLayoutHandle, bindGroup.id)
        descriptorSetCache[key]?.let { return it }

        val desc = bindGroups[bindGroup.id]
            ?: throw IllegalArgumentException("Unknown bind group id=${bindGroup.id}")

        memScoped {
            val setLayoutVar = alloc<ULongVar>()
            setLayoutVar.value = pipeline.descriptorSetLayoutHandle

            val allocInfo = allocZeroed(40)
            putU32(allocInfo, 0, VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO)
            putU64(allocInfo, 16, descriptorPool)
            putU32(allocInfo, 24, 1u)
            putPtr(allocInfo, 32, setLayoutVar.ptr)

            val setVar = alloc<ULongVar>()
            checkVk(fnAllocateDescriptorSets(device, allocInfo, setVar.ptr), "vkAllocateDescriptorSets")
            val ds = setVar.value

            val bufferEntries = desc.entries.filter { it.buffer != null }
            if (bufferEntries.isNotEmpty()) {
                val writesPtr = allocZeroed(bufferEntries.size * 64)
                val bufInfosPtr = allocZeroed(bufferEntries.size * 24)
                val bindingMap = pipeline.bindings.associateBy { it.binding }

                for (i in bufferEntries.indices) {
                    val entry = bufferEntries[i]
                    val bufAlloc = buffers[entry.buffer!!.id]
                        ?: throw IllegalArgumentException("Unknown buffer id=${entry.buffer.id} in bindGroup")
                    val bOff = i * 24
                    putU64(bufInfosPtr, bOff + 0, bufAlloc.vkBuffer)
                    putU64(bufInfosPtr, bOff + 8, 0uL)
                    putU64(bufInfosPtr, bOff + 16, 0xFFFFFFFFFFFFFFFFuL) // VK_WHOLE_SIZE

                    val vkDescType = bindingMap[entry.binding]?.let { toVkDescriptorType(it.type) }
                        ?: VK_DESCRIPTOR_TYPE_STORAGE_BUFFER
                    val wOff = i * 64
                    putU32(writesPtr, wOff + 0, VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET)
                    putU64(writesPtr, wOff + 16, ds)
                    putU32(writesPtr, wOff + 24, entry.binding.toUInt())
                    putU32(writesPtr, wOff + 28, 0u)
                    putU32(writesPtr, wOff + 32, 1u)
                    putU32(writesPtr, wOff + 36, vkDescType)
                    putPtr(writesPtr, wOff + 48, (bufInfosPtr + bOff)!!)
                }
                fnUpdateDescriptorSets(device, bufferEntries.size.toUInt(), writesPtr, 0u, null)
            }

            descriptorSetCache[key] = ds
            return ds
        }
    }

    private fun findMemoryType(typeFilter: Int, properties: Int): Int {
        for (i in 0 until memoryTypeCount) {
            val mask = 1 shl i
            if ((typeFilter and mask) != 0 && (memoryTypeFlags[i] and properties) == properties) {
                return i
            }
        }
        throw IllegalStateException("Failed to find suitable Vulkan memory type")
    }

    private fun toVkDescriptorType(type: VKBindingType): UInt = when (type) {
        VKBindingType.UNIFORM_BUFFER -> VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER
        VKBindingType.STORAGE_BUFFER -> VK_DESCRIPTOR_TYPE_STORAGE_BUFFER
        VKBindingType.STORAGE_BUFFER_DYNAMIC -> VK_DESCRIPTOR_TYPE_STORAGE_BUFFER_DYNAMIC
        VKBindingType.TEXTURE_2D -> VK_DESCRIPTOR_TYPE_SAMPLED_IMAGE
        VKBindingType.STORAGE_TEXTURE -> VK_DESCRIPTOR_TYPE_STORAGE_IMAGE
        VKBindingType.SAMPLER -> VK_DESCRIPTOR_TYPE_SAMPLER
    }

    private fun checkVk(result: Int, op: String) {
        if (result != 0) {
            throw IllegalStateException("$op failed with VkResult=$result")
        }
    }

    private inline fun <reified T : CFunction<*>> requireSym(name: String): CPointer<T> {
        val raw = DesktopVulkanNativeApi.resolveSymbol(name)
            ?: throw IllegalStateException("Missing Vulkan symbol: $name")
        return raw.reinterpret()
    }

    companion object {
        private const val VK_STRUCTURE_TYPE_APPLICATION_INFO: UInt = 0u
        private const val VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO: UInt = 1u
        private const val VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO: UInt = 2u
        private const val VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO: UInt = 3u
        private const val VK_STRUCTURE_TYPE_SUBMIT_INFO: UInt = 4u
        private const val VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO: UInt = 5u
        private const val VK_STRUCTURE_TYPE_FENCE_CREATE_INFO: UInt = 8u
        private const val VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO: UInt = 12u
        private const val VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO: UInt = 16u
        private const val VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO: UInt = 18u
        private const val VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO: UInt = 29u
        private const val VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO: UInt = 30u
        private const val VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO: UInt = 32u
        private const val VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO: UInt = 33u
        private const val VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO: UInt = 34u
        private const val VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET: UInt = 35u
        private const val VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO: UInt = 39u
        private const val VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO: UInt = 40u
        private const val VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO: UInt = 42u
        private const val VK_STRUCTURE_TYPE_MEMORY_BARRIER: UInt = 46u
        private const val VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2: UInt = 1000059000u
        private const val VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SUBGROUP_PROPERTIES: UInt = 1000094000u

        private const val VK_API_VERSION_1_0: UInt = 0x00400000u
        private const val VK_API_VERSION_1_1: UInt = 0x00401000u

        private const val VK_PHYSICAL_DEVICE_TYPE_OTHER = 0
        private const val VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU = 1
        private const val VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU = 2
        private const val VK_PHYSICAL_DEVICE_TYPE_VIRTUAL_GPU = 3
        private const val VK_PHYSICAL_DEVICE_TYPE_CPU = 4

        private const val VK_QUEUE_GRAPHICS_BIT = 0x00000001
        private const val VK_QUEUE_COMPUTE_BIT = 0x00000002
        private const val VK_SUBGROUP_FEATURE_ARITHMETIC_BIT = 0x00000004

        private const val VK_BUFFER_USAGE_TRANSFER_SRC_BIT: UInt = 0x00000001u
        private const val VK_BUFFER_USAGE_TRANSFER_DST_BIT: UInt = 0x00000002u
        private const val VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT: UInt = 0x00000010u
        private const val VK_BUFFER_USAGE_STORAGE_BUFFER_BIT: UInt = 0x00000020u
        private const val VK_BUFFER_USAGE_INDEX_BUFFER_BIT: UInt = 0x00000040u
        private const val VK_BUFFER_USAGE_VERTEX_BUFFER_BIT: UInt = 0x00000080u
        private const val VK_BUFFER_USAGE_INDIRECT_BUFFER_BIT: UInt = 0x00000100u

        private const val VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT = 0x00000002
        private const val VK_MEMORY_PROPERTY_HOST_COHERENT_BIT = 0x00000004

        private const val VK_SHADER_STAGE_COMPUTE_BIT: UInt = 0x00000020u
        private const val VK_PIPELINE_BIND_POINT_COMPUTE: UInt = 1u

        private const val VK_DESCRIPTOR_TYPE_SAMPLER: UInt = 0u
        private const val VK_DESCRIPTOR_TYPE_SAMPLED_IMAGE: UInt = 2u
        private const val VK_DESCRIPTOR_TYPE_STORAGE_IMAGE: UInt = 3u
        private const val VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER: UInt = 6u
        private const val VK_DESCRIPTOR_TYPE_STORAGE_BUFFER: UInt = 7u
        private const val VK_DESCRIPTOR_TYPE_STORAGE_BUFFER_DYNAMIC: UInt = 9u

        private const val VK_DESCRIPTOR_POOL_CREATE_FREE_DESCRIPTOR_SET_BIT: UInt = 0x00000001u
        private const val VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT: UInt = 0x00000002u
        private const val VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT: UInt = 0x00000001u

        private const val VK_PIPELINE_STAGE_DRAW_INDIRECT_BIT: UInt = 0x00000002u
        private const val VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT: UInt = 0x00000800u
        private const val VK_PIPELINE_STAGE_TRANSFER_BIT: UInt = 0x00001000u
        private const val VK_PIPELINE_STAGE_HOST_BIT: UInt = 0x00004000u

        private const val VK_ACCESS_INDIRECT_COMMAND_READ_BIT: UInt = 0x00000001u
        private const val VK_ACCESS_SHADER_READ_BIT: UInt = 0x00000020u
        private const val VK_ACCESS_SHADER_WRITE_BIT: UInt = 0x00000040u
        private const val VK_ACCESS_TRANSFER_READ_BIT: UInt = 0x00000800u
        private const val VK_ACCESS_TRANSFER_WRITE_BIT: UInt = 0x00001000u
        private const val VK_ACCESS_HOST_READ_BIT: UInt = 0x00002000u
        private const val VK_ACCESS_HOST_WRITE_BIT: UInt = 0x00004000u

        private fun kotlinx.cinterop.MemScope.allocZeroed(size: Int): CPointer<ByteVar> {
            val buf = allocArray<ByteVar>(size.coerceAtLeast(1))
            zeroMem(buf, size)
            return buf
        }

        private fun zeroMem(ptr: CPointer<ByteVar>, size: Int) {
            for (i in 0 until size) ptr[i] = 0
        }

        private fun putU32(ptr: CPointer<ByteVar>, offset: Int, value: UInt) {
            val v = value.toInt()
            ptr[offset + 0] = (v and 0xFF).toByte()
            ptr[offset + 1] = ((v ushr 8) and 0xFF).toByte()
            ptr[offset + 2] = ((v ushr 16) and 0xFF).toByte()
            ptr[offset + 3] = ((v ushr 24) and 0xFF).toByte()
        }

        private fun putU64(ptr: CPointer<ByteVar>, offset: Int, value: ULong) {
            val v = value.toLong()
            for (b in 0 until 8) {
                ptr[offset + b] = ((v ushr (b * 8)) and 0xFFL).toByte()
            }
        }

        private fun putPtr(ptr: CPointer<ByteVar>, offset: Int, target: CPointer<*>?) {
            val addr = target?.rawValue?.toLong() ?: 0L
            putU64(ptr, offset, addr.toULong())
        }

        private fun readU32(ptr: CPointer<ByteVar>, offset: Int): UInt {
            val v = (ptr[offset + 0].toInt() and 0xFF) or
                ((ptr[offset + 1].toInt() and 0xFF) shl 8) or
                ((ptr[offset + 2].toInt() and 0xFF) shl 16) or
                ((ptr[offset + 3].toInt() and 0xFF) shl 24)
            return v.toUInt()
        }

        private fun readU64(ptr: CPointer<ByteVar>, offset: Int): ULong {
            var v = 0L
            for (b in 0 until 8) {
                v = v or ((ptr[offset + b].toLong() and 0xFFL) shl (b * 8))
            }
            return v.toULong()
        }

        private fun readU32FromArray(arr: ByteArray, offset: Int): Int =
            (arr[offset + 0].toInt() and 0xFF) or
                ((arr[offset + 1].toInt() and 0xFF) shl 8) or
                ((arr[offset + 2].toInt() and 0xFF) shl 16) or
                ((arr[offset + 3].toInt() and 0xFF) shl 24)

        private fun readCStringFromArray(arr: ByteArray, offset: Int, maxLen: Int): String {
            var end = offset
            val limit = (offset + maxLen).coerceAtMost(arr.size)
            while (end < limit && arr[end] != 0.toByte()) end++
            return arr.decodeToString(offset, end)
        }
    }
}
