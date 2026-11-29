package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.knode.codecs.BinaryValue

/**
 * Event broadcast to attached GPU clients when the GPU process restarts or recovers from a crash/TDR.
 */
data class GpuContextLostEvent(
    val epochId: Long,
    val reason: String,
    val backendKind: GpuProcessBackendKind,
    val degradedToCpuFallback: Boolean,
    val restartCount: Int
) {
    fun toBinaryValue(): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "epochId" to BinaryValue.ofInt64(epochId),
            "reason" to BinaryValue.ofString(reason),
            "backendKind" to BinaryValue.ofString(backendKind.name),
            "degradedToCpuFallback" to BinaryValue.ofBoolean(degradedToCpuFallback),
            "restartCount" to BinaryValue.ofInt(restartCount)
        )
    )

    companion object {
        fun fromBinaryValue(value: BinaryValue?): GpuContextLostEvent? {
            if (value == null || (!value.isObject && !value.isMap)) return null
            val epoch = value["epochId"]?.asLong(-1L) ?: -1L
            if (epoch < 0L) return null
            val backendName = value["backendKind"]?.asString()
            return GpuContextLostEvent(
                epochId = epoch,
                reason = value["reason"]?.asString("GPU context lost") ?: "GPU context lost",
                backendKind = GpuProcessBackendKind.entries.firstOrNull { it.name == backendName }
                    ?: GpuProcessBackendKind.CPU_FALLBACK,
                degradedToCpuFallback = value["degradedToCpuFallback"]?.asBoolean(false) ?: false,
                restartCount = value["restartCount"]?.asInt(0) ?: 0
            )
        }
    }
}
