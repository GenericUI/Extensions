package com.nexustools.genericui.ext.remote.protocol

/**
 * Handshake acknowledgement returned from server to client.
 */
data class RemoteHelloAckMessage(
    val accepted: Boolean,
    val protocolVersion: Int = RemoteProtocolFrame.CURRENT_VERSION.toInt(),
    val serverName: String = "GenericUI Remote Server",
    val sessionId: String = "",
    val rejectionReason: String? = null
) : RemoteMessage {
    override val messageType: RemoteMessageType
        get() = RemoteMessageType.HELLO_ACK
}
