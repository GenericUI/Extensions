@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.gpu.desktop

import kotlinx.cinterop.COpaquePointer
import platform.Foundation.NSBundle
import platform.posix.RTLD_LAZY
import platform.posix.dlopen
import platform.posix.dlsym

actual object DesktopVulkanNativeApi {
    private var moduleLoaded = false
    private var vkHandle: COpaquePointer? = null

    private fun queryExecutableDir(): String? {
        val full = NSBundle.mainBundle.executablePath ?: return null
        val lastSep = full.lastIndexOf('/')
        return if (lastSep > 0) full.substring(0, lastSep) else null
    }

    private fun openDylib(name: String): COpaquePointer? {
        val exeDir = queryExecutableDir()
        if (!exeDir.isNullOrBlank()) {
            dlopen("$exeDir/../Frameworks/$name", RTLD_LAZY)?.let { return it }
            dlopen("$exeDir/$name", RTLD_LAZY)?.let { return it }
        }
        return dlopen(name, RTLD_LAZY)
            ?: dlopen("/opt/homebrew/lib/$name", RTLD_LAZY)
            ?: dlopen("/usr/local/lib/$name", RTLD_LAZY)
    }

    private fun ensureLoaded(): COpaquePointer? {
        if (!moduleLoaded) {
            moduleLoaded = true
            vkHandle = openDylib("libMoltenVK.dylib")
                ?: openDylib("libvulkan.1.dylib")
                ?: openDylib("libvulkan.dylib")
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
