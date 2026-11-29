package com.nexustools.genericui.ext.remote.transport

import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind

/**
 * Client connection configuration for connecting to a remote GenericUI UI server.
 */
data class RemoteConnectConfig(
    val transport: RemoteTransportKind = RemoteTransportKind.TCP,
    val host: String = "127.0.0.1",
    val port: Int = 9440,
    val ipcChannelName: String = "genericui-remote",
    val ipcEndpointAddress: String = "",
    val wsUrl: String = "ws://127.0.0.1:9440/remote",
    val inMemoryEndpointName: String = "local-loopback",
    val sessionToken: String = "",
    val clientName: String = "GenericUI Remote Client",
    val tlsServerName: String? = null,
    val tlsRejectUnauthorized: Boolean = true,
    val tlsCaPem: String? = null,
    val connectTimeoutMs: Long = 10_000L
)
