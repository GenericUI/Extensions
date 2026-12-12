package com.nexustools.genericui.android

import com.nexustools.genericui.component.media.VKBackendKind
import com.nexustools.genericui.component.media.VKContextInfo
import com.nexustools.genericui.component.media.VKDeviceAttributes
import com.nexustools.genericui.component.media.VKDeviceType
import com.nexustools.genericui.desktop.canvas.DesktopVKContextImpl
import com.nexustools.genericui.ext.gpu.GpuAcceleration
import com.nexustools.genericui.ext.gpu.GpuExecutionMode

/**
 * Android CPU software Vulkan implementation of [com.nexustools.genericui.component.media.VKContext]
 * delegating rasterization to [DesktopVKContextImpl].
 */
class AndroidVKContextImpl(
    config: VKDeviceAttributes = VKDeviceAttributes(),
    initialWidth: Int = 800,
    initialHeight: Int = 600,
    @Suppress("UNUSED_PARAMETER")
    acceleration: GpuAcceleration = GpuAcceleration.SOFTWARE
) : DesktopVKContextImpl(
    config = config,
    initialWidth = initialWidth,
    initialHeight = initialHeight,
    contextInfo = VKContextInfo(
        backend = VKBackendKind.VULKAN_NATIVE,
        apiVersion = config.apiVersion,
        deviceName = "Android Software Vulkan Device",
        deviceType = VKDeviceType.CPU,
        acceleration = GpuAcceleration.SOFTWARE,
        graphicsExecutionMode = GpuExecutionMode.SOFTWARE
    )
)
