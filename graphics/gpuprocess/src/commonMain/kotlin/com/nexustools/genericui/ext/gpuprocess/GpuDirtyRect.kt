package com.nexustools.genericui.ext.gpuprocess

/**
 * Damaged pixel rectangle associated with a presented frame in [GpuSharedSurfaceRing].
 */
data class GpuDirtyRect(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int
)
