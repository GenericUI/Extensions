package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.genericui.component.media.VKContext

/**
 * Target-specific runtime helpers for disposing compute contexts, querying process IDs, and
 * generating OS CSPRNG random bytes.
 */
expect object PlatformGpuProcessSupport {
    fun currentProcessId(): Long?
    fun closeComputeContext(context: VKContext)
    fun secureRandomBytes(size: Int): ByteArray
}
