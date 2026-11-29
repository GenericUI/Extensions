package com.nexustools.genericui.ext.remote.protocol

/**
 * Framed binary wire packet header + payload for GenericUI remote UI transport.
 */
data class RemoteProtocolFrame(
    val messageType: RemoteMessageType,
    val sequence: Long,
    val payload: ByteArray,
    val flags: Byte = 0,
    val version: Byte = CURRENT_VERSION
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteProtocolFrame) return false
        return messageType == other.messageType &&
            sequence == other.sequence &&
            flags == other.flags &&
            version == other.version &&
            payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int {
        var result = messageType.hashCode()
        result = 31 * result + sequence.hashCode()
        result = 31 * result + flags.toInt()
        result = 31 * result + version.toInt()
        result = 31 * result + payload.contentHashCode()
        return result
    }

    companion object {
        const val MAGIC: Int = 0x47524D54 // "GRMT"
        const val CURRENT_VERSION: Byte = 1
        const val HEADER_SIZE_BYTES: Int = 16
        const val MAX_PAYLOAD_BYTES: Int = 16 * 1024 * 1024
    }
}
