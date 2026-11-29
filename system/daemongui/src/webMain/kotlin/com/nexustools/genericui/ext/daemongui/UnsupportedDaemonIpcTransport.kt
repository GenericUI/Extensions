package com.nexustools.genericui.ext.daemongui

/**
 * Unsupported [DaemonIpcTransport] placeholder for browser Web targets.
 */
class UnsupportedDaemonIpcTransport : DaemonIpcTransport {
    override val isSupported: Boolean = false
    override val isServerRunning: Boolean = false
    override val isClientConnected: Boolean = false
    override val resolvedEndpoint: String? = null

    override fun startServer(
        endpointName: String,
        runtimeDir: String,
        onRequest: suspend (DaemonIpcRequest) -> DaemonIpcResponse
    ): Boolean = false

    override fun stopServer() {}

    override fun connectClient(endpointName: String, runtimeDir: String, timeoutMs: Int): Boolean = false

    override fun disconnectClient() {}

    override suspend fun sendRequest(request: DaemonIpcRequest, timeoutMs: Long): DaemonIpcResponse =
        DaemonIpcResponse.error(request.id, "Local daemon IPC is unsupported on Web targets.")

    override fun publishEvent(event: DaemonIpcEvent): Boolean = false

    override fun onEvent(listener: (DaemonIpcEvent) -> Unit): () -> Unit = {}
}
