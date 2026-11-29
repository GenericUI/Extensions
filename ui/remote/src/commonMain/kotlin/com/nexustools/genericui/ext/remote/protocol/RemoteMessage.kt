package com.nexustools.genericui.ext.remote.protocol

/**
 * Base sealed contract for all framed binary remote UI protocol messages.
 */
sealed interface RemoteMessage {
    val messageType: RemoteMessageType
}
