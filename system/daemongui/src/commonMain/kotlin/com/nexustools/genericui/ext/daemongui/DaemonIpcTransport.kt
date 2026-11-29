package com.nexustools.genericui.ext.daemongui

/**
 * Pluggable transport contract backing [DaemonIpcBridge] for both native `knode:extensions:ipc`
 * channels and deterministic in-memory test channels.
 */
interface DaemonIpcTransport {
    val isSupported: Boolean
    val isServerRunning: Boolean
    val isClientConnected: Boolean
    val resolvedEndpoint: String?

    fun startServer(
        endpointName: String,
        runtimeDir: String = "",
        onRequest: suspend (DaemonIpcRequest) -> DaemonIpcResponse
    ): Boolean

    fun stopServer()

    fun connectClient(
        endpointName: String,
        runtimeDir: String = "",
        timeoutMs: Int = 5_000
    ): Boolean

    fun disconnectClient()

    suspend fun sendRequest(
        request: DaemonIpcRequest,
        timeoutMs: Long = 5_000L
    ): DaemonIpcResponse

    fun publishEvent(event: DaemonIpcEvent): Boolean

    fun onEvent(listener: (DaemonIpcEvent) -> Unit): () -> Unit

    fun close() {
        disconnectClient()
        stopServer()
    }
}
