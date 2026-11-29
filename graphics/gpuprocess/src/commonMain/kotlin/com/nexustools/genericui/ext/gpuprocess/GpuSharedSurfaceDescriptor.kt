package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.knode.codecs.BinaryValue

/**
 * Cross-process handle and metadata descriptor for an allocated [GpuSharedSurfaceRing].
 */
data class GpuSharedSurfaceDescriptor(
    val surfaceId: Long,
    val clientId: String,
    val shmName: String,
    val sharedHandleMode: GpuSharedHandleMode,
    val osHandleToken: String = "",
    val width: Int,
    val height: Int,
    val strideBytes: Int,
    val pixelFormat: Int = PIXEL_FORMAT_RGBA8888,
    val slotCount: Int = 2,
    val epochId: Long = 1L
) {
    val totalRingBytes: Int
        get() = GpuSharedSurfaceRing.computeTotalBytes(strideBytes, height, slotCount)

    fun toBinaryValue(): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "surfaceId" to BinaryValue.ofInt64(surfaceId),
            "clientId" to BinaryValue.ofString(clientId),
            "shmName" to BinaryValue.ofString(shmName),
            "sharedHandleMode" to BinaryValue.ofString(sharedHandleMode.name),
            "osHandleToken" to BinaryValue.ofString(osHandleToken),
            "width" to BinaryValue.ofInt(width),
            "height" to BinaryValue.ofInt(height),
            "strideBytes" to BinaryValue.ofInt(strideBytes),
            "pixelFormat" to BinaryValue.ofInt(pixelFormat),
            "slotCount" to BinaryValue.ofInt(slotCount),
            "epochId" to BinaryValue.ofInt64(epochId)
        )
    )

    companion object {
        const val PIXEL_FORMAT_RGBA8888: Int = 1
        const val PIXEL_FORMAT_BGRA8888: Int = 2

        fun fromBinaryValue(value: BinaryValue?): GpuSharedSurfaceDescriptor? {
            if (value == null || (!value.isObject && !value.isMap)) return null
            val surfaceId = value["surfaceId"]?.asLong(-1L) ?: -1L
            val shmName = value["shmName"]?.asString().orEmpty()
            if (surfaceId < 0L || shmName.isEmpty()) return null
            val modeName = value["sharedHandleMode"]?.asString()
            return GpuSharedSurfaceDescriptor(
                surfaceId = surfaceId,
                clientId = value["clientId"]?.asString().orEmpty(),
                shmName = shmName,
                sharedHandleMode = GpuSharedHandleMode.entries.firstOrNull { it.name == modeName }
                    ?: GpuSharedHandleMode.IN_MEMORY,
                osHandleToken = value["osHandleToken"]?.asString().orEmpty(),
                width = value["width"]?.asInt(1) ?: 1,
                height = value["height"]?.asInt(1) ?: 1,
                strideBytes = value["strideBytes"]?.asInt(4) ?: 4,
                pixelFormat = value["pixelFormat"]?.asInt(PIXEL_FORMAT_RGBA8888) ?: PIXEL_FORMAT_RGBA8888,
                slotCount = value["slotCount"]?.asInt(2) ?: 2,
                epochId = value["epochId"]?.asLong(1L) ?: 1L
            )
        }
    }
}
