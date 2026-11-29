@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.gpu.desktop

import kotlinx.cinterop.COpaquePointer
import platform.windows.GetProcAddress
import platform.windows.HMODULE
import platform.windows.LoadLibraryA

actual object DesktopVulkanNativeApi {
    private var moduleLoaded = false
    private var vkModule: HMODULE? = null

    private fun ensureLoaded(): HMODULE? {
        if (!moduleLoaded) {
            moduleLoaded = true
            vkModule = LoadLibraryA("vulkan-1.dll")
        }
        return vkModule
    }

    actual fun isAvailable(): Boolean {
        val mod = ensureLoaded() ?: return false
        return GetProcAddress(mod, "vkCreateInstance") != null
    }

    actual fun resolveSymbol(name: String): COpaquePointer? {
        val mod = ensureLoaded() ?: return null
        return GetProcAddress(mod, name)
    }
}
