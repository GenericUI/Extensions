package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.genericui.component.media.VKContext

/**
 * JVM implementation of [PlatformGpuProcessSupport].
 */
actual object PlatformGpuProcessSupport {
    actual fun currentProcessId(): Long? = try {
        ProcessHandle.current().pid()
    } catch (_: Throwable) {
        null
    }

    actual fun closeComputeContext(context: VKContext) {
        try {
            (context as? AutoCloseable)?.close()
        } catch (_: Throwable) {
        }
    }
}
