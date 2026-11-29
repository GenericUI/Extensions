package com.nexustools.genericui.ext.remote.protocol

/**
 * Instructs the client to instantiate a real GenericUI component matching [kind] and bind it to [componentId].
 */
data class RemoteCreateComponentMessage(
    val componentId: String,
    val kind: RemoteComponentKind,
    val classPrefix: String = "",
    val htmlTag: String = "",
    val extensionKey: String? = null,
    val initProps: List<RemotePropEntry> = emptyList()
) : RemoteMessage {
    override val messageType: RemoteMessageType
        get() = RemoteMessageType.CREATE_COMPONENT
}
