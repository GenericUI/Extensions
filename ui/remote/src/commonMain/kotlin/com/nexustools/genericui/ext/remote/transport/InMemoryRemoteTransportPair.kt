package com.nexustools.genericui.ext.remote.transport

/**
 * Connected duplex pair of [InMemoryRemoteTransportConnection]s for loopback and tests.
 */
class InMemoryRemoteTransportPair(
    endpointName: String = "local-loopback"
) {
    val client: InMemoryRemoteTransportConnection = InMemoryRemoteTransportConnection("in-memory://$endpointName#client")
    val server: InMemoryRemoteTransportConnection = InMemoryRemoteTransportConnection("in-memory://$endpointName#server")

    init {
        client.peer = server
        server.peer = client
    }
}
