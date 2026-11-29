package com.nexustools.genericui.component.media

import com.nexustools.genericui.ext.gpu.GpuAcceleration
import com.nexustools.genericui.ext.gpu.GpuDeviceType
import com.nexustools.genericui.ext.gpu.GpuExecutionMode

data class VKContextInfo(
    val backend: VKBackendKind,
    val apiVersion: VKApiVersion = VKApiVersion.V1_2,
    val deviceName: String = "",
    val deviceType: VKDeviceType = VKDeviceType.DISCRETE_GPU,
    val acceleration: GpuAcceleration = GpuAcceleration.HARDWARE,
    val graphicsExecutionMode: GpuExecutionMode = if (acceleration == GpuAcceleration.HARDWARE) {
        GpuExecutionMode.HARDWARE
    } else if (acceleration == GpuAcceleration.SOFTWARE) {
        GpuExecutionMode.SOFTWARE
    } else {
        GpuExecutionMode.UNAVAILABLE
    },
    val computeExecutionMode: GpuExecutionMode = GpuExecutionMode.UNAVAILABLE,
    val adapterName: String = deviceName,
    val gpuDeviceType: GpuDeviceType = when (deviceType) {
        VKDeviceType.DISCRETE_GPU -> GpuDeviceType.DISCRETE_GPU
        VKDeviceType.INTEGRATED_GPU -> GpuDeviceType.INTEGRATED_GPU
        VKDeviceType.VIRTUAL_GPU -> GpuDeviceType.VIRTUAL_GPU
        VKDeviceType.CPU -> GpuDeviceType.CPU
        VKDeviceType.OTHER -> GpuDeviceType.OTHER
    },
    val computeCapabilities: VKComputeCapabilities = VKComputeCapabilities()
) {
    val isHardwareGraphics: Boolean
        get() = graphicsExecutionMode == GpuExecutionMode.HARDWARE

    val isHardwareCompute: Boolean
        get() = computeExecutionMode == GpuExecutionMode.HARDWARE
}
