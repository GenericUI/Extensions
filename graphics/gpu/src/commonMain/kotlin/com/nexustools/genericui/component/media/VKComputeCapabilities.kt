package com.nexustools.genericui.component.media

/**
 * Hardware or software compute capabilities and limits reported by a [VKContext].
 */
data class VKComputeCapabilities(
    val computeSupported: Boolean = false,
    val dedicatedComputeQueue: Boolean = false,
    val maxWorkGroupCountX: Int = 0,
    val maxWorkGroupCountY: Int = 0,
    val maxWorkGroupCountZ: Int = 0,
    val maxWorkGroupSizeX: Int = 0,
    val maxWorkGroupSizeY: Int = 0,
    val maxWorkGroupSizeZ: Int = 0,
    val maxWorkGroupInvocations: Int = 0,
    val maxComputeSharedMemoryBytes: Int = 0,
    val maxStorageBufferRangeBytes: Long = 0L,
    val subgroupSize: Int = 0,
    val supportsSubgroupArithmetic: Boolean = false,
    val supportsFloat32Atomics: Boolean = false,
    val supportsInt64: Boolean = false,
    val supportsPushConstantsBytes: Int = 128
)
