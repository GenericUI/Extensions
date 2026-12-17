package com.nexustools.genericui.ext.remote.transport

import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind
import com.nexustools.knode.websockets.client.WebSocketClient
import com.nexustools.knode.websockets.client.WebSocketClientOptions

/**
 * Browser/Web transport driver supporting `WEBSOCKET` client connections and `IN_MEMORY` loopback.
 */
object WebRemoteTransportDriver : RemoteTransportDriver {

    override suspend fun connect(config: RemoteConnectConfig): RemoteTransportConnection =
        when (config.transport) {
            RemoteTransportKind.IN_MEMORY ->
                InMemoryRemoteTransportRegistry.connect(config.inMemoryEndpointName)
            RemoteTransportKind.WEBSOCKET -> {
                val targetUrl = config.wsUrl.trim().ifEmpty {
                    val host = config.host.ifBlank { "127.0.0.1" }
                    val scheme = if (!config.tlsServerName.isNullOrBlank() || !config.tlsCaPem.isNullOrBlank()) "wss" else "ws"
                    "$scheme://$host:${config.port}/remote"
                }
                val ws = WebSocketClient(
                    WebSocketClientOptions(
                        url = targetUrl,
                        protocols = listOf("genericui-remote"),
                        handshakeTimeoutMs = config.connectTimeoutMs
                    )
                )
                ws.connectAwait()
                WebSocketClientRemoteTransportConnection(ws, targetUrl)
            }
            RemoteTransportKind.TCP,
            RemoteTransportKind.TLS,
            RemoteTransportKind.IPC ->
                throw UnsupportedOperationException(
                    "Transport ${config.transport} is not supported in browser Web targets; use WEBSOCKET or IN_MEMORY."
                )
        }

    override suspend fun listen(config: RemoteServerConfig): RemoteTransportListener =
        when (config.transport) {
            RemoteTransportKind.IN_MEMORY ->
                InMemoryRemoteTransportRegistry.bind(config.inMemoryEndpointName)
            RemoteTransportKind.TCP,
            RemoteTransportKind.TLS,
            RemoteTransportKind.IPC,
            RemoteTransportKind.WEBSOCKET ->
                throw UnsupportedOperationException(
                    "Server listening over ${config.transport} is not supported in browser Web targets; use IN_MEMORY or host on a system target."
                )
        }
}
