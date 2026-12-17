@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.gpu.desktop

import com.nexustools.genericui.component.media.GLBackendKind
import com.nexustools.genericui.component.media.GLContextInfo
import com.nexustools.genericui.component.media.GLContextVersion
import com.nexustools.genericui.component.media.GLShadingLanguage
import com.nexustools.genericui.component.media.VKApiVersion
import com.nexustools.genericui.component.media.VKBackendKind
import com.nexustools.genericui.component.media.VKComputeCapabilities
import com.nexustools.genericui.component.media.VKContextInfo
import com.nexustools.genericui.component.media.VKDeviceType
import com.nexustools.genericui.ext.gpu.GpuAcceleration
import com.nexustools.genericui.ext.gpu.GpuBackendSupport
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.genericui.ext.gpu.SoftwareVulkanComputeContext
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.toKString
import platform.Foundation.NSBundle
import platform.posix.RTLD_LAZY
import platform.posix.dlclose
import platform.posix.dlopen
import platform.posix.dlsym
import platform.posix.getenv

actual object DesktopGpuDynamicLoader {

    private var probedVulkan = false
    private var vulkanHardwareAvailable = false
    private var vulkanSoftwareAvailable = false

    private var probedAngle = false
    private var angleHardwareAvailable = false
    private var angleSoftwareAvailable = false

    private fun queryExecutableDir(): String? {
        val full = NSBundle.mainBundle.executablePath ?: return null
        val lastSep = full.lastIndexOf('/')
        return if (lastSep > 0) full.substring(0, lastSep) else null
    }

    internal fun openBundledOrSystemDylib(fileName: String): COpaquePointer? {
        val exeDir = queryExecutableDir()
        if (!exeDir.isNullOrBlank()) {
            dlopen("$exeDir/../Frameworks/$fileName", RTLD_LAZY)?.let { return it }
            dlopen("$exeDir/$fileName", RTLD_LAZY)?.let { return it }
        }
        getenv("DYLD_LIBRARY_PATH")?.toKString()?.split(':')?.forEach { rawDir ->
            val dir = rawDir.trim().trimEnd('/')
            if (dir.isNotEmpty()) {
                dlopen("$dir/$fileName", RTLD_LAZY)?.let { return it }
            }
        }
        getenv("HOMEBREW_PREFIX")?.toKString()?.trim()?.takeIf { it.isNotEmpty() }?.let { prefix ->
            dlopen("${prefix.trimEnd('/')}/lib/$fileName", RTLD_LAZY)?.let { return it }
        }
        return dlopen(fileName, RTLD_LAZY)
            ?: dlopen("/usr/local/lib/$fileName", RTLD_LAZY)
    }

    private fun ensureVulkanProbed() {
        if (probedVulkan) return
        probedVulkan = true
        val handle = openBundledOrSystemDylib("libMoltenVK.dylib")
            ?: openBundledOrSystemDylib("libvulkan.1.dylib")
        if (handle != null) {
            try {
                if (dlsym(handle, "vkCreateInstance") != null) {
                    vulkanHardwareAvailable = true
                }
            } finally {
                dlclose(handle)
            }
        }
        val swHandle = openBundledOrSystemDylib("libvk_swiftshader.dylib")
        if (swHandle != null) {
            try {
                if (dlsym(swHandle, "vk_icdGetInstanceProcAddr") != null ||
                    dlsym(swHandle, "vkCreateInstance") != null
                ) {
                    vulkanSoftwareAvailable = true
                }
            } finally {
                dlclose(swHandle)
            }
        }
    }

    private fun ensureAngleProbed() {
        if (probedAngle) return
        probedAngle = true
        val egl = openBundledOrSystemDylib("libEGL.dylib")
        val gles = openBundledOrSystemDylib("libGLESv2.dylib")
        try {
            if (egl != null && gles != null && dlsym(egl, "eglGetDisplay") != null && dlsym(gles, "glClear") != null) {
                angleHardwareAvailable = true
            }
        } finally {
            if (gles != null) dlclose(gles)
            if (egl != null) dlclose(egl)
        }
        val swHandle = openBundledOrSystemDylib("libvk_swiftshader.dylib")
        if (swHandle != null) {
            try {
                angleSoftwareAvailable = true
            } finally {
                dlclose(swHandle)
            }
        }
    }

    actual fun detectSupport(backend: GpuBackendType): GpuBackendSupport = when (backend) {
        GpuBackendType.VULKAN -> {
            ensureVulkanProbed()
            GpuBackendSupport(
                backend = GpuBackendType.VULKAN,
                hardwareAvailable = vulkanHardwareAvailable,
                softwareAvailable = vulkanSoftwareAvailable
            )
        }
        GpuBackendType.OPENGL_ES -> {
            ensureAngleProbed()
            GpuBackendSupport(
                backend = GpuBackendType.OPENGL_ES,
                hardwareAvailable = angleHardwareAvailable,
                softwareAvailable = angleSoftwareAvailable
            )
        }
    }

    actual fun queryVulkanContextInfo(
        acceleration: GpuAcceleration,
        apiVersion: VKApiVersion
    ): VKContextInfo {
        ensureVulkanProbed()
        val isSoftware = acceleration == GpuAcceleration.SOFTWARE || !vulkanHardwareAvailable
        val effectiveAcceleration = if (isSoftware) GpuAcceleration.SOFTWARE else GpuAcceleration.HARDWARE
        val name = if (isSoftware) "SwiftShader macOS" else "Apple Metal (MoltenVK)"
        return VKContextInfo(
            backend = VKBackendKind.MOLTENVK,
            apiVersion = apiVersion,
            deviceName = name,
            deviceType = if (isSoftware) VKDeviceType.CPU else VKDeviceType.INTEGRATED_GPU,
            acceleration = effectiveAcceleration,
            graphicsExecutionMode = if (isSoftware) GpuExecutionMode.SOFTWARE else GpuExecutionMode.HARDWARE,
            computeExecutionMode = if (isSoftware) GpuExecutionMode.SOFTWARE else GpuExecutionMode.HARDWARE,
            adapterName = name,
            computeCapabilities = if (isSoftware) {
                SoftwareVulkanComputeContext.defaultSoftwareCapabilities()
            } else {
                VKComputeCapabilities(computeSupported = true)
            }
        )
    }

    actual fun queryAngleContextInfo(
        acceleration: GpuAcceleration,
        version: GLContextVersion
    ): GLContextInfo {
        ensureAngleProbed()
        val isSoftware = acceleration == GpuAcceleration.SOFTWARE || !angleHardwareAvailable
        val effectiveAcceleration = if (isSoftware) GpuAcceleration.SOFTWARE else GpuAcceleration.HARDWARE
        return GLContextInfo(
            backend = GLBackendKind.ANGLE_METAL,
            version = version,
            shadingLanguage = when (version) {
                GLContextVersion.ES_3_0 -> GLShadingLanguage.GLSL_ES_300
                GLContextVersion.ES_3_1 -> GLShadingLanguage.GLSL_ES_310
                GLContextVersion.ES_3_2 -> GLShadingLanguage.GLSL_ES_320
            },
            acceleration = effectiveAcceleration,
            renderer = if (isSoftware) "ANGLE (SwiftShader)" else "ANGLE (Apple Metal)",
            vendor = "Google Inc. (ANGLE)"
        )
    }
}
