package com.nexustools.genericui.ext.box3d

/**
 * Configuration parameters controlling [World3D] solver backend selection (Vulkan compute vs CPU).
 */
data class World3DConfig(
    val enableVulkan: Boolean = Box3DRuntimeConfig.defaultEnableVulkan(),
    val forceSoftware: Boolean = false,
    val gpuBodyThreshold: Int = 1,
    val preferGpuProcess: Boolean = Box3DRuntimeConfig.defaultPreferGpuProcess()
)
