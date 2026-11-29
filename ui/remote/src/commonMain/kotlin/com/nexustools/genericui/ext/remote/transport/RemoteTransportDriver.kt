package com.nexustools.genericui.ext.remote.transport

/**
 * Platform transport driver abstracting `systemMain` (TCP/TLS/IPC/WebSocket/InMemory)
 * and `webMain` (WebSocket/InMemory).
 */
interface RemoteTransportDriver {
    suspend fun connect(config: RemoteConnectConfig): RemoteTransportConnection
    suspend fun listen(config: RemoteServerConfig): RemoteTransportListener
}
