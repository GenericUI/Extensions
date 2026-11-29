package com.nexustools.genericui.ext.gpu

/**
 * Physical GPU adapter classification reported by the underlying graphics or compute driver.
 */
enum class GpuDeviceType {
    DISCRETE_GPU,
    INTEGRATED_GPU,
    VIRTUAL_GPU,
    CPU,
    OTHER
}
