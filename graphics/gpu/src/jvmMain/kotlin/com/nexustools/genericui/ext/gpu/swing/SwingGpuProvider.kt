package com.nexustools.genericui.ext.gpu.swing

import com.nexustools.genericui.ext.gpu.GpuAcceleration
import com.nexustools.genericui.ext.gpu.GpuBackendSupport
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.ext.gpu.GpuComputeFactory
import com.nexustools.genericui.ext.gpu.GpuDevice
import com.nexustools.genericui.ext.gpu.GpuOffscreenContext
import com.nexustools.genericui.swing.SwingGLContextImpl

/**
 * Runtime detector and provider for `:extensions:graphics:gpu` Swing/JVM, probing the JVM classpath for
 * optional LWJGL 3 Vulkan (`org.lwjgl.vulkan.VK`) as primary and LWJGL 3 OpenGL ES / Google ANGLE
 * (`org.lwjgl.opengles.GLES` / `org.lwjgl.opengl.GL` / `org.lwjgl.egl.EGL`) as fallback.
 */
object SwingGpuProvider {
    val isLwjglVulkanOnClasspath: Boolean by lazy {
        isClassPresent("org.lwjgl.vulkan.VK")
    }

    val isLwjglOpenGlEsOnClasspath: Boolean by lazy {
        isClassPresent("org.lwjgl.opengles.GLES") ||
            isClassPresent("org.lwjgl.opengl.GL") ||
            isClassPresent("org.lwjgl.egl.EGL")
    }

    fun detectSupport(backend: GpuBackendType): GpuBackendSupport = when (backend) {
        GpuBackendType.VULKAN -> GpuBackendSupport(
            backend = GpuBackendType.VULKAN,
            hardwareAvailable = isLwjglVulkanOnClasspath && LwjglVulkanComputeContext.isVulkanHardwareAvailable(),
            softwareAvailable = true
        )
        GpuBackendType.OPENGL_ES -> GpuBackendSupport(
            backend = GpuBackendType.OPENGL_ES,
            hardwareAvailable = false,
            softwareAvailable = true
        )
    }

    fun register(preferVulkan: Boolean = true) {
        install()
    }

    fun install() {
        val vkHardware = detectSupport(GpuBackendType.VULKAN).hardwareAvailable
        GpuDevice.registerProvider(GpuBackendType.VULKAN) {
            SwingLwjglGpuContext(
                backendType = GpuBackendType.VULKAN,
                deviceName = if (vkHardware) {
                    "LWJGL 3 Vulkan 1.3 Native Driver"
                } else {
                    "Swing Software Vulkan 1.3 Context"
                },
                vkContext = GpuComputeFactory.createComputeContext(forceSoftware = !vkHardware)
            )
        }
        GpuDevice.registerProvider(GpuBackendType.OPENGL_ES) {
            SwingLwjglGpuContext(
                backendType = GpuBackendType.OPENGL_ES,
                deviceName = "Swing Software OpenGL ES 3.0 Context",
                glContext = SwingGLContextImpl(acceleration = GpuAcceleration.SOFTWARE)
            )
        }
    }

    fun acquireSwingContext(preferVulkan: Boolean = true): GpuOffscreenContext {
        install()
        return GpuDevice.acquireOffscreenContext(preferVulkan)
    }

    private fun isClassPresent(className: String): Boolean =
        try {
            Class.forName(className, false, SwingGpuProvider::class.java.classLoader)
            true
        } catch (_: ClassNotFoundException) {
            false
        } catch (_: LinkageError) {
            false
        }
}
