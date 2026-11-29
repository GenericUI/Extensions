package com.nexustools.genericui.ext.box2d

/**
 * Configuration parameters controlling [World2D] solver backend selection (Vulkan compute vs CPU).
 */
data class World2DConfig(
    val enableVulkan: Boolean = Box2DRuntimeConfig.defaultEnableVulkan(),
    val forceSoftware: Boolean = false,
    val gpuBodyThreshold: Int = 1,
    val preferGpuProcess: Boolean = Box2DRuntimeConfig.defaultPreferGpuProcess()
)
