@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.gpu.desktop

import kotlinx.cinterop.COpaquePointer
import platform.posix.dlsym

actual object DesktopVulkanNativeApi {
    private var moduleLoaded = false
    private var vkHandle: COpaquePointer? = null

    private fun ensureLoaded(): COpaquePointer? {
        if (!moduleLoaded) {
            moduleLoaded = true
            vkHandle = DesktopGpuDynamicLoader.openBundledOrSystemDylib("libMoltenVK.dylib")
                ?: DesktopGpuDynamicLoader.openBundledOrSystemDylib("libvulkan.1.dylib")
                ?: DesktopGpuDynamicLoader.openBundledOrSystemDylib("libvulkan.dylib")
        }
        return vkHandle
    }

    actual fun isAvailable(): Boolean {
        val handle = ensureLoaded() ?: return false
        return dlsym(handle, "vkCreateInstance") != null
    }

    actual fun resolveSymbol(name: String): COpaquePointer? {
        val handle = ensureLoaded() ?: return null
        return dlsym(handle, name)
    }
}
