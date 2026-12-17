package com.nexustools.genericui.ext.threejs.renderers

import com.nexustools.genericui.ext.gpu.GpuAccelerationPolicy

/**
 * Configuration parameters for [WebGLRenderer].
 */
data class WebGLRendererConfig(
    val antialias: Boolean = true,
    val alpha: Boolean = true,
    val depth: Boolean = true,
    val stencil: Boolean = false,
    val powerPreference: String = "high-performance",
    val preserveDrawingBuffer: Boolean = false,
    val preferVulkanWhenAvailable: Boolean = false,
    val acceleration: GpuAccelerationPolicy = GpuAccelerationPolicy.HARDWARE_PREFERRED
)
