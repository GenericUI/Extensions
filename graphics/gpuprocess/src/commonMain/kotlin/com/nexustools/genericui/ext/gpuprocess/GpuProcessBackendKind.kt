package com.nexustools.genericui.ext.gpuprocess

/**
 * Active GPU driver/backend tier selected by the out-of-process GPU service.
 */
enum class GpuProcessBackendKind {
    VULKAN,
    ANGLE_GLES,
    SWIFTSHADER,
    CPU_FALLBACK
}
