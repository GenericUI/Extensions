@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.gpu.desktop

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import platform.posix.RTLD_LAZY
import platform.posix.dlopen
import platform.posix.dlsym
import platform.posix.readlink

actual object DesktopVulkanNativeApi {
    private var moduleLoaded = false
    private var vkHandle: COpaquePointer? = null

    private fun queryExecutableDir(): String? = memScoped {
        val buf = allocArray<ByteVar>(1024)
        val len = readlink("/proc/self/exe", buf, 1023u)
        if (len <= 0L) return null
        buf[len.toInt()] = 0
        val full = buf.toKString()
        val lastSep = full.lastIndexOf('/')
        if (lastSep > 0) full.substring(0, lastSep) else null
    }

    private fun ensureLoaded(): COpaquePointer? {
        if (!moduleLoaded) {
            moduleLoaded = true
            val exeDir = queryExecutableDir()
            vkHandle = if (!exeDir.isNullOrBlank()) {
                dlopen("$exeDir/libvulkan.so.1", RTLD_LAZY)
                    ?: dlopen("$exeDir/libvulkan.so", RTLD_LAZY)
                    ?: dlopen("$exeDir/lib/libvulkan.so.1", RTLD_LAZY)
                    ?: dlopen("$exeDir/lib/libvulkan.so", RTLD_LAZY)
            } else {
                null
            } ?: dlopen("libvulkan.so.1", RTLD_LAZY) ?: dlopen("libvulkan.so", RTLD_LAZY)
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
