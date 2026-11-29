package com.nexustools.genericui.ext.remote.protocol

/**
 * Extension-specific binary command batch routed through [com.nexustools.genericui.ext.remote.spi.RemoteComponentRegistry]
 * (used by `:extensions:graphics:canvas2d:remote`, `:canvas3d:remote`, `:svg:remote`, and `:media:remote`).
 */
data class RemoteExtensionCommandMessage(
    val extensionKey: String,
    val componentId: String,
    val commandPayload: ByteArray
) : RemoteMessage {
    override val messageType: RemoteMessageType
        get() = RemoteMessageType.EXTENSION_COMMAND

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteExtensionCommandMessage) return false
        return extensionKey == other.extensionKey &&
            componentId == other.componentId &&
            commandPayload.contentEquals(other.commandPayload)
    }

    override fun hashCode(): Int {
        var result = extensionKey.hashCode()
        result = 31 * result + componentId.hashCode()
        result = 31 * result + commandPayload.contentHashCode()
        return result
    }
}
