package com.nexustools.genericui.ext.remote.transport

/**
 * Unified transport connector and listener facade dispatching to [platformRemoteTransportDriver].
 */
object RemoteTransportConnector {

    suspend fun connect(config: RemoteConnectConfig): RemoteTransportConnection =
        platformRemoteTransportDriver().connect(config)

    suspend fun listen(config: RemoteServerConfig): RemoteTransportListener =
        platformRemoteTransportDriver().listen(config)
}
