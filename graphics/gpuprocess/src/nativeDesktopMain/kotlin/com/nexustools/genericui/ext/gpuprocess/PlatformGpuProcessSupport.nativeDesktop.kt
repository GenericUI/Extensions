package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.ext.gpu.desktop.NativeVulkanComputeContext
import com.nexustools.knode.runtime.KNodeProcess

/**
 * Native desktop implementation of [PlatformGpuProcessSupport].
 */
actual object PlatformGpuProcessSupport {
    actual fun currentProcessId(): Long? = try {
        KNodeProcess.pid.toLong()
    } catch (_: Throwable) {
        null
    }

    actual fun closeComputeContext(context: VKContext) {
        try {
            (context as? NativeVulkanComputeContext)?.destroy()
        } catch (_: Throwable) {
        }
    }
}
