package com.nexustools.genericui.ext.gpu.desktop

import com.nexustools.genericui.desktop.canvas.DesktopGLContextImpl
import com.nexustools.genericui.desktop.canvas.DesktopVKContextImpl
import com.nexustools.genericui.ext.gpu.GpuAcceleration
import com.nexustools.genericui.ext.gpu.GpuBackendSupport
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.ext.gpu.GpuDevice
import com.nexustools.genericui.ext.gpu.GpuOffscreenContext

/**
 * Registers desktop GPU contexts into [GpuDevice], configuring [DesktopVulkanGpuContext] (Vulkan 1.3)
 * as the primary backend and [DesktopAngleGlesGpuContext] (OpenGL ES 3.0 / Google ANGLE on Windows)
 * as the automatic fallback backend, strictly separating hardware and software execution modes.
 */
object DesktopGpuProvider {
    var vulkanAvailable: Boolean = true
    var angleOpenGlEsAvailable: Boolean = true

    fun register(preferVulkan: Boolean = true) {
        install(enableVulkan = preferVulkan || vulkanAvailable, enableAngleOpenGlEs = angleOpenGlEsAvailable)
    }

    fun detectSupport(backend: GpuBackendType): GpuBackendSupport =
        DesktopGpuDynamicLoader.detectSupport(backend)

    fun install(
        enableVulkan: Boolean = true,
        enableAngleOpenGlEs: Boolean = true
    ) {
        vulkanAvailable = enableVulkan
        angleOpenGlEsAvailable = enableAngleOpenGlEs

        GpuDevice.registerProvider(GpuBackendType.VULKAN) {
            if (!vulkanAvailable) return@registerProvider null
            val support = DesktopGpuDynamicLoader.detectSupport(GpuBackendType.VULKAN)
            val accel = if (support.hardwareAvailable) GpuAcceleration.HARDWARE else GpuAcceleration.SOFTWARE
            DesktopVulkanGpuContext(
                DesktopVKContextImpl(
                    contextInfo = DesktopGpuDynamicLoader.queryVulkanContextInfo(acceleration = accel)
                )
            )
        }
        GpuDevice.registerProvider(GpuBackendType.OPENGL_ES) {
            if (!angleOpenGlEsAvailable) return@registerProvider null
            val support = DesktopGpuDynamicLoader.detectSupport(GpuBackendType.OPENGL_ES)
            val accel = if (support.hardwareAvailable) GpuAcceleration.HARDWARE else GpuAcceleration.SOFTWARE
            DesktopAngleGlesGpuContext(
                DesktopGLContextImpl(
                    contextInfo = DesktopGpuDynamicLoader.queryAngleContextInfo(acceleration = accel)
                )
            )
        }
    }

    fun acquireDesktopContext(preferVulkan: Boolean = true): GpuOffscreenContext {
        install(vulkanAvailable, angleOpenGlEsAvailable)
        return GpuDevice.acquireOffscreenContext(preferVulkan)
    }
}
