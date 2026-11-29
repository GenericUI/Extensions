package com.nexustools.genericui.ext.gpuprocess

/**
 * Multi-client IPC transport abstraction connecting host/WebView clients to [GpuServiceEngine]
 * over `knode:ipc` (desktop/mobile) or in-memory channels (tests/web).
 */
interface GpuProcessTransport {
    val isSupported: Boolean
    val isServerRunning: Boolean
    val resolvedEndpoint: String?

    fun startServer(
        endpointName: String,
        runtimeDir: String = "",
        onRequest: suspend (GpuProcessIpcMessage) -> GpuProcessIpcMessage
    ): Boolean

    fun stopServer()

    fun broadcastEvent(event: GpuProcessIpcMessage): Boolean

    fun sendEventToClient(clientId: String, event: GpuProcessIpcMessage): Boolean

    fun openClientSession(
        endpointName: String,
        runtimeDir: String = "",
        clientId: String,
        timeoutMs: Int = 5_000
    ): GpuProcessClientChannel?

    fun close() {
        stopServer()
    }
}
