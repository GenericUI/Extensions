package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.genericui.component.media.VKContext

/**
 * Target-specific runtime helpers for disposing compute contexts and querying process IDs.
 */
expect object PlatformGpuProcessSupport {
    fun currentProcessId(): Long?
    fun closeComputeContext(context: VKContext)
}
