package com.nexustools.genericui.ext.remote.protocol

/**
 * Initial handshake message sent from client to server upon transport connect.
 */
data class RemoteHelloMessage(
    val protocolVersion: Int = RemoteProtocolFrame.CURRENT_VERSION.toInt(),
    val sessionToken: String = "",
    val clientName: String = "GenericUI Remote Client",
    val metadata: Map<String, String> = emptyMap()
) : RemoteMessage {
    override val messageType: RemoteMessageType
        get() = RemoteMessageType.HELLO
}
