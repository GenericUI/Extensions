package com.nexustools.genericui.ext.gpuprocess

/**
 * Snapshot of the 64-byte lock-free header at offset 0 of a [GpuSharedSurfaceRing].
 */
data class GpuSurfaceRingHeader(
    val magic: Int,
    val version: Int,
    val width: Int,
    val height: Int,
    val strideBytes: Int,
    val pixelFormat: Int,
    val slotCount: Int,
    val frontSlotIndex: Int,
    val frontFrameSeq: Long,
    val dirtyRectCount: Int,
    val epochId: Long
)
