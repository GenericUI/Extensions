package com.nexustools.genericui.ext.gpuprocess

/**
 * Host coordinator bridge allowing host renderers and diagnostic tools to attach isolated
 * per-client GPU contexts, submit encoded surface frame and compute command batches, import
 * presented [GpuSharedSurfaceRing] descriptors on the host, and read GPU process telemetry.
 */
class GpuProcessHostBridge(
    private val manager: GpuProcessManager = GpuProcessManager.shared
) {
    suspend fun attachClient(clientId: String): GpuProcessClient =
        manager.attachClient(clientId)

    fun detachClient(clientId: String) {
        manager.detachClient(clientId)
    }

    suspend fun submitSurfaceFrame(
        client: GpuProcessClient,
        surfaceId: Long,
        frameBytes: ByteArray,
        width: Int,
        height: Int,
        strideBytes: Int = width * 4
    ): Int {
        val encoder = GpuCommandEncoder()
        encoder.presentSurfaceBytes(
            surfaceId = surfaceId,
            frameBytes = frameBytes,
            width = width,
            height = height,
            strideBytes = strideBytes
        )
        return client.submitCommandBatch(encoder)
    }

    fun importPresentedSurface(descriptor: GpuSharedSurfaceDescriptor): GpuSharedSurfaceRing? =
        GpuSharedSurfaceRing.open(descriptor)

    fun readPresentedFrame(descriptor: GpuSharedSurfaceDescriptor): GpuFrontFrameSnapshot? {
        val ring = GpuSharedSurfaceRing.open(descriptor) ?: return null
        return try {
            ring.readFrontFrame()
        } finally {
            ring.close()
        }
    }

    fun telemetrySnapshot(): GpuProcessTelemetrySnapshot =
        manager.telemetrySnapshot()
}
