package com.nexustools.genericui.ext.gpuprocess

/**
 * Web (`jsMain` / `wasmJsMain`) [GpuPlatformSurfaceBridge] using in-memory surface rings.
 */
actual object GpuPlatformSurfaceBridge {
    actual fun preferredSharedHandleMode(): GpuSharedHandleMode = GpuSharedHandleMode.IN_MEMORY

    actual fun createSharedMemoryBacking(name: String, totalBytes: Int): GpuSharedMemoryBacking =
        InMemoryGpuSharedMemoryBacking.createOrReplace(name, totalBytes, GpuSharedHandleMode.IN_MEMORY)

    actual fun openSharedMemoryBacking(name: String, totalBytes: Int): GpuSharedMemoryBacking? =
        InMemoryGpuSharedMemoryBacking.openExisting(name)
}
