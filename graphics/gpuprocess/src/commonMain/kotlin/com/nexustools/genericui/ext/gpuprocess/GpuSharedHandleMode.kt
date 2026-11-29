package com.nexustools.genericui.ext.gpuprocess

/**
 * Cross-process shared surface handle mechanism used to present GPU-rendered frames to host UI.
 */
enum class GpuSharedHandleMode {
    DXGI_NT_HANDLE,
    IOSURFACE,
    DMA_BUF,
    SHM_RING,
    IN_MEMORY
}
