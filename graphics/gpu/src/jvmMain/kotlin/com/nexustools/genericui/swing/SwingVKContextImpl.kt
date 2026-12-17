package com.nexustools.genericui.swing

import com.nexustools.genericui.component.media.VKBackendKind
import com.nexustools.genericui.component.media.VKContextInfo
import com.nexustools.genericui.component.media.VKDeviceAttributes
import com.nexustools.genericui.component.media.VKDeviceType
import com.nexustools.genericui.desktop.canvas.DesktopVKContextImpl
import com.nexustools.genericui.ext.gpu.GpuAcceleration
import com.nexustools.genericui.ext.gpu.GpuExecutionMode

/**
 * Swing/JVM CPU software implementation of [com.nexustools.genericui.component.media.VKContext]
 * delegating rendering to [DesktopVKContextImpl].
 */
class SwingVKContextImpl(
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
        backend = VKBackendKind.LWJGL_VULKAN,
        apiVersion = config.apiVersion,
        deviceName = "GenericUI Software Vulkan Device",
        deviceType = VKDeviceType.CPU,
        acceleration = GpuAcceleration.SOFTWARE,
        graphicsExecutionMode = GpuExecutionMode.SOFTWARE,
        computeExecutionMode = GpuExecutionMode.UNAVAILABLE
    )
) {
    val lwjglVulkanAvailable: Boolean = isLwjglVulkanAvailable()

    companion object {
        fun isLwjglVulkanAvailable(): Boolean = try {
            Class.forName("org.lwjgl.vulkan.VK10")
            true
        } catch (_: ClassNotFoundException) {
            false
        } catch (_: LinkageError) {
            false
        }
    }
}
