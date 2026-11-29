package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.genericui.ext.gpu.GpuDeviceType
import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.knode.codecs.BinaryValue

/**
 * Live runtime telemetry snapshot reported by the GPU process for DevTools and host supervision.
 */
data class GpuProcessTelemetrySnapshot(
    val executionMode: GpuExecutionMode = GpuExecutionMode.UNAVAILABLE,
    val backendKind: GpuProcessBackendKind = GpuProcessBackendKind.CPU_FALLBACK,
    val adapterName: String = "Unavailable",
    val gpuDeviceType: GpuDeviceType = GpuDeviceType.OTHER,
    val sharedHandleMode: GpuSharedHandleMode = GpuSharedHandleMode.IN_MEMORY,
    val estimatedVramBytes: Long = 0L,
    val fps: Double = 0.0,
    val epochId: Long = 0L,
    val crashCount: Int = 0,
    val restartCount: Int = 0,
    val activeClientCount: Int = 0,
    val activeSurfaceCount: Int = 0,
    val totalFramesPresented: Long = 0L,
    val degradedToCpuFallback: Boolean = false,
    val workerPid: Long? = null
) {
    fun toBinaryValue(): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "executionMode" to BinaryValue.ofString(executionMode.name),
            "backendKind" to BinaryValue.ofString(backendKind.name),
            "adapterName" to BinaryValue.ofString(adapterName),
            "gpuDeviceType" to BinaryValue.ofString(gpuDeviceType.name),
            "sharedHandleMode" to BinaryValue.ofString(sharedHandleMode.name),
            "estimatedVramBytes" to BinaryValue.ofInt64(estimatedVramBytes),
            "fps" to BinaryValue.ofFloat64(fps),
            "epochId" to BinaryValue.ofInt64(epochId),
            "crashCount" to BinaryValue.ofInt(crashCount),
            "restartCount" to BinaryValue.ofInt(restartCount),
            "activeClientCount" to BinaryValue.ofInt(activeClientCount),
            "activeSurfaceCount" to BinaryValue.ofInt(activeSurfaceCount),
            "totalFramesPresented" to BinaryValue.ofInt64(totalFramesPresented),
            "degradedToCpuFallback" to BinaryValue.ofBoolean(degradedToCpuFallback),
            "workerPid" to (workerPid?.let { BinaryValue.ofInt64(it) } ?: BinaryValue.Null)
        )
    )

    companion object {
        fun fromBinaryValue(value: BinaryValue?): GpuProcessTelemetrySnapshot {
            if (value == null || (!value.isObject && !value.isMap)) return GpuProcessTelemetrySnapshot()
            val modeName = value["executionMode"]?.asString()
            val backendName = value["backendKind"]?.asString()
            val devName = value["gpuDeviceType"]?.asString()
            val shmName = value["sharedHandleMode"]?.asString()
            val pidVal = value["workerPid"]?.let { if (it.isNull) null else it.asLong() }
            return GpuProcessTelemetrySnapshot(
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
                fps = value["fps"]?.asDouble(0.0) ?: 0.0,
                epochId = value["epochId"]?.asLong(0L) ?: 0L,
                crashCount = value["crashCount"]?.asInt(0) ?: 0,
                restartCount = value["restartCount"]?.asInt(0) ?: 0,
                activeClientCount = value["activeClientCount"]?.asInt(0) ?: 0,
                activeSurfaceCount = value["activeSurfaceCount"]?.asInt(0) ?: 0,
                totalFramesPresented = value["totalFramesPresented"]?.asLong(0L) ?: 0L,
                degradedToCpuFallback = value["degradedToCpuFallback"]?.asBoolean(false) ?: false,
                workerPid = pidVal
            )
        }
    }
}
