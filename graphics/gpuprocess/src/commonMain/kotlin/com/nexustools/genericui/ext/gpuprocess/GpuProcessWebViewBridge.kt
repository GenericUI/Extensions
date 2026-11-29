package com.nexustools.genericui.ext.gpuprocess

/**
 * Coordinator bridge allowing WebView workers and DevTools `Performance / GPU` panels to attach
 * isolated per-tab GPU clients, submit batched Canvas2D/WebGL/Video command buffers, import
 * presented [GpuSharedSurfaceRing] descriptors on the host, and read GPU process telemetry.
 */
class GpuProcessWebViewBridge(
    private val manager: GpuProcessManager = GpuProcessManager.shared
) {
    suspend fun attachClient(clientId: String): GpuProcessClient =
        manager.attachClient(clientId)

    fun detachClient(clientId: String) {
        manager.detachClient(clientId)
    }

    suspend fun submitCanvas2DBatch(
        client: GpuProcessClient,
        surfaceId: Long,
        batchBytes: ByteArray,
        width: Int,
        height: Int,
        drawOpCount: Int = 1
    ): Int {
        val encoder = GpuCommandEncoder()
        encoder.canvas2dBatch(
            surfaceId = surfaceId,
            batchBytes = batchBytes,
            drawOpCount = drawOpCount,
            width = width,
            height = height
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
