package com.nexustools.genericui.ext.remote.protocol

/**
 * Updates typed properties on an already-created component [componentId].
 */
data class RemoteUpdatePropsMessage(
    val componentId: String,
    val props: List<RemotePropEntry>
) : RemoteMessage {
    override val messageType: RemoteMessageType
        get() = RemoteMessageType.UPDATE_PROPS
}
