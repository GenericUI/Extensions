package com.nexustools.genericui.ext.gpuprocess

/**
 * Platform bridge creating and opening OS-backed shared memory / surface rings for
 * [GpuSharedSurfaceRing].
 */
expect object GpuPlatformSurfaceBridge {
    fun preferredSharedHandleMode(): GpuSharedHandleMode
    fun createSharedMemoryBacking(name: String, totalBytes: Int): GpuSharedMemoryBacking
    fun openSharedMemoryBacking(name: String, totalBytes: Int): GpuSharedMemoryBacking?
}
