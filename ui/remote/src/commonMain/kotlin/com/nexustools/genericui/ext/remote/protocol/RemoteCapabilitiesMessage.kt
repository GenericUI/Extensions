package com.nexustools.genericui.ext.remote.protocol

import com.nexustools.genericui.ext.remote.spi.RemoteClientCapabilitiesSnapshot

/**
 * Capability advertisement sent by the client immediately after handshake, and optionally on viewport/theme changes.
 */
data class RemoteCapabilitiesMessage(
    val snapshot: RemoteClientCapabilitiesSnapshot
) : RemoteMessage {
    override val messageType: RemoteMessageType
        get() = RemoteMessageType.CAPABILITIES
}
