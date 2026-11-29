package com.nexustools.genericui.ext.gpuprocess

/**
 * Connected client-side IPC channel to the GPU process.
 */
interface GpuProcessClientChannel {
    val clientId: String
    val isConnected: Boolean

    suspend fun sendRequest(
        request: GpuProcessIpcMessage,
        timeoutMs: Long = 10_000L
    ): GpuProcessIpcMessage

    fun onEvent(listener: (GpuProcessIpcMessage) -> Unit): () -> Unit

    fun close()
}
