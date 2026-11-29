package com.nexustools.genericui.ext.gpuprocess

/**
 * Consistent front-buffer pixel snapshot read from a [GpuSharedSurfaceRing].
 */
data class GpuFrontFrameSnapshot(
    val frameSeq: Long,
    val width: Int,
    val height: Int,
    val strideBytes: Int,
    val pixelFormat: Int,
    val epochId: Long,
    val dirtyRects: List<GpuDirtyRect>,
    val pixels: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is GpuFrontFrameSnapshot) return false
        return frameSeq == other.frameSeq &&
            width == other.width &&
            height == other.height &&
            strideBytes == other.strideBytes &&
            pixelFormat == other.pixelFormat &&
            epochId == other.epochId &&
            dirtyRects == other.dirtyRects &&
            pixels.contentEquals(other.pixels)
    }

    override fun hashCode(): Int {
        var result = frameSeq.hashCode()
        result = 31 * result + width
        result = 31 * result + height
        result = 31 * result + strideBytes
        result = 31 * result + pixelFormat
        result = 31 * result + epochId.hashCode()
        result = 31 * result + dirtyRects.hashCode()
        result = 31 * result + pixels.contentHashCode()
        return result
    }
}
