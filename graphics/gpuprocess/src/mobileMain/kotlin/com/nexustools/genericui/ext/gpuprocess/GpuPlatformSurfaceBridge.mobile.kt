package com.nexustools.genericui.ext.gpuprocess

/**
 * Mobile (`androidMain` / `iosMain`) [GpuPlatformSurfaceBridge] using in-process memory surface rings.
 */
actual object GpuPlatformSurfaceBridge {
    actual fun preferredSharedHandleMode(): GpuSharedHandleMode = GpuSharedHandleMode.IN_MEMORY

    actual fun createSharedMemoryBacking(name: String, totalBytes: Int): GpuSharedMemoryBacking =
        InMemoryGpuSharedMemoryBacking.createOrReplace(name, totalBytes, GpuSharedHandleMode.IN_MEMORY)

    actual fun openSharedMemoryBacking(name: String, totalBytes: Int): GpuSharedMemoryBacking? =
        InMemoryGpuSharedMemoryBacking.openExisting(name)
}
