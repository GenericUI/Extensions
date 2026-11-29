package com.nexustools.genericui.ext.remote.transport

import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind

/**
 * Server listen configuration for hosting remote GenericUI fragments/sessions.
 */
data class RemoteServerConfig(
    val transport: RemoteTransportKind = RemoteTransportKind.TCP,
    val host: String = "127.0.0.1",
    val port: Int = 0,
    val ipcChannelName: String = "genericui-remote",
    val wsPath: String = "/remote",
    val inMemoryEndpointName: String = "local-loopback",
    val tlsCertPem: String? = null,
    val tlsKeyPem: String? = null,
    val tlsCaPem: String? = null,
    val requireToken: String? = null,
    val serverName: String = "GenericUI Remote Server"
)
