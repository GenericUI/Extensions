package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.genericui.component.media.VKContext

/**
 * Web (`jsMain` / `wasmJsMain`) implementation of [PlatformGpuProcessSupport].
 */
actual object PlatformGpuProcessSupport {
    actual fun currentProcessId(): Long? = null

    actual fun closeComputeContext(context: VKContext) {
        // WebGPU/Software compute contexts require no native handle disposal.
    }
}
