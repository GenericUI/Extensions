package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.genericui.ext.gpu.GpuDeviceType
import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.knode.codecs.BinaryValue

/**
 * Negotiated GPU process adapter, execution mode, shared surface handle strategy, and compute limits.
 */
data class GpuProcessCapabilities(
    val executionMode: GpuExecutionMode = GpuExecutionMode.UNAVAILABLE,
    val backendKind: GpuProcessBackendKind = GpuProcessBackendKind.CPU_FALLBACK,
    val adapterName: String = "Unavailable",
    val gpuDeviceType: GpuDeviceType = GpuDeviceType.OTHER,
    val sharedHandleMode: GpuSharedHandleMode = GpuSharedHandleMode.IN_MEMORY,
    val estimatedVramBytes: Long = 0L,
    val computeSupported: Boolean = false,
    val maxWorkGroupSizeX: Int = 0,
    val maxStorageBufferRangeBytes: Long = 0L
) {
    fun toBinaryValue(): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "executionMode" to BinaryValue.ofString(executionMode.name),
            "backendKind" to BinaryValue.ofString(backendKind.name),
            "adapterName" to BinaryValue.ofString(adapterName),
            "gpuDeviceType" to BinaryValue.ofString(gpuDeviceType.name),
            "sharedHandleMode" to BinaryValue.ofString(sharedHandleMode.name),
            "estimatedVramBytes" to BinaryValue.ofInt64(estimatedVramBytes),
            "computeSupported" to BinaryValue.ofBoolean(computeSupported),
            "maxWorkGroupSizeX" to BinaryValue.ofInt(maxWorkGroupSizeX),
            "maxStorageBufferRangeBytes" to BinaryValue.ofInt64(maxStorageBufferRangeBytes)
        )
    )

    companion object {
        fun fromBinaryValue(value: BinaryValue?): GpuProcessCapabilities {
            if (value == null || (!value.isObject && !value.isMap)) return GpuProcessCapabilities()
            val modeName = value["executionMode"]?.asString()
            val backendName = value["backendKind"]?.asString()
            val devName = value["gpuDeviceType"]?.asString()
            val shmName = value["sharedHandleMode"]?.asString()
            return GpuProcessCapabilities(
                executionMode = GpuExecutionMode.entries.firstOrNull { it.name == modeName }
                    ?: GpuExecutionMode.UNAVAILABLE,
                backendKind = GpuProcessBackendKind.entries.firstOrNull { it.name == backendName }
                    ?: GpuProcessBackendKind.CPU_FALLBACK,
                adapterName = value["adapterName"]?.asString("Unavailable") ?: "Unavailable",
                gpuDeviceType = GpuDeviceType.entries.firstOrNull { it.name == devName }
                    ?: GpuDeviceType.OTHER,
                sharedHandleMode = GpuSharedHandleMode.entries.firstOrNull { it.name == shmName }
                    ?: GpuSharedHandleMode.IN_MEMORY,
                estimatedVramBytes = value["estimatedVramBytes"]?.asLong(0L) ?: 0L,
                computeSupported = value["computeSupported"]?.asBoolean(false) ?: false,
                maxWorkGroupSizeX = value["maxWorkGroupSizeX"]?.asInt(0) ?: 0,
                maxStorageBufferRangeBytes = value["maxStorageBufferRangeBytes"]?.asLong(0L) ?: 0L
            )
        }
    }
}
