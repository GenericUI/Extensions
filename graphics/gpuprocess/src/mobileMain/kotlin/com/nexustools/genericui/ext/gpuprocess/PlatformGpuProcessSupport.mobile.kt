package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.genericui.component.media.VKContext
import com.nexustools.knode.runtime.KNodeProcess

/**
 * Mobile (`androidMain` / `iosMain`) implementation of [PlatformGpuProcessSupport].
 */
actual object PlatformGpuProcessSupport {
    actual fun currentProcessId(): Long? = try {
        KNodeProcess.pid.toLong()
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
