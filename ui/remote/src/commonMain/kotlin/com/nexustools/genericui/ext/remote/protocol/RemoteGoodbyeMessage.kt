package com.nexustools.genericui.ext.remote.protocol

/**
 * Graceful disconnect notification sent by either peer before closing the transport.
 */
data class RemoteGoodbyeMessage(
    val reason: String = "",
    val clean: Boolean = true
) : RemoteMessage {
    override val messageType: RemoteMessageType
        get() = RemoteMessageType.GOODBYE
}
