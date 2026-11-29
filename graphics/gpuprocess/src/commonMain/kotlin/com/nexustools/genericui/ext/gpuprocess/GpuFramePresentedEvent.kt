package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.knode.codecs.BinaryValue

/**
 * Event emitted by [GpuServiceEngine] when a surface frame is swapped to front in [GpuSharedSurfaceRing].
 */
data class GpuFramePresentedEvent(
    val surfaceId: Long,
    val frameSeq: Long,
    val epochId: Long,
    val width: Int,
    val height: Int
) {
    companion object {
        fun fromBinaryValue(value: BinaryValue?): GpuFramePresentedEvent? {
            if (value == null || (!value.isObject && !value.isMap)) return null
            val surfaceId = value["surfaceId"]?.asLong(-1L) ?: -1L
            if (surfaceId < 0L) return null
            return GpuFramePresentedEvent(
                surfaceId = surfaceId,
                frameSeq = value["frameSeq"]?.asLong(0L) ?: 0L,
                epochId = value["epochId"]?.asLong(0L) ?: 0L,
                width = value["width"]?.asInt(0) ?: 0,
                height = value["height"]?.asInt(0) ?: 0
            )
        }
    }
}
