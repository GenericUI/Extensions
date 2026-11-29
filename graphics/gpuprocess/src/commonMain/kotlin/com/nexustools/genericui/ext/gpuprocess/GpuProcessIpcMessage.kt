package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.knode.codecs.BinaryValue

/**
 * Envelope for request, response, and event messages exchanged over [GpuProcessTransport].
 */
data class GpuProcessIpcMessage(
    val id: Long = 0L,
    val type: String,
    val clientId: String = "",
    val authToken: String = "",
    val replyToId: Long? = null,
    val error: String? = null,
    val payload: BinaryValue = BinaryValue.Null,
    val binaryData: ByteArray = ByteArray(0)
) {
    fun toBinaryValue(): BinaryValue {
        val fields = LinkedHashMap<String, BinaryValue>(8)
        fields["id"] = BinaryValue.ofInt64(id)
        fields["type"] = BinaryValue.ofString(type)
        fields["clientId"] = BinaryValue.ofString(clientId)
        if (authToken.isNotEmpty()) {
            fields["authToken"] = BinaryValue.ofString(authToken)
        }
        fields["replyToId"] = replyToId?.let { BinaryValue.ofInt64(it) } ?: BinaryValue.Null
        fields["error"] = error?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null
        fields["payload"] = payload
        if (binaryData.isNotEmpty()) {
            fields["binaryData"] = BinaryValue.ofBytes(binaryData)
        }
        return BinaryValue.ofObject(fields)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is GpuProcessIpcMessage) return false
        return id == other.id &&
            type == other.type &&
            clientId == other.clientId &&
            authToken == other.authToken &&
            replyToId == other.replyToId &&
            error == other.error &&
            payload == other.payload &&
            binaryData.contentEquals(other.binaryData)
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + type.hashCode()
        result = 31 * result + clientId.hashCode()
        result = 31 * result + authToken.hashCode()
        result = 31 * result + (replyToId?.hashCode() ?: 0)
        result = 31 * result + (error?.hashCode() ?: 0)
        result = 31 * result + payload.hashCode()
        result = 31 * result + binaryData.contentHashCode()
        return result
    }

    companion object {
        fun ok(
            replyToId: Long,
            clientId: String = "",
            payload: BinaryValue = BinaryValue.Null,
            binaryData: ByteArray = ByteArray(0)
        ): GpuProcessIpcMessage = GpuProcessIpcMessage(
            id = replyToId,
            type = GpuProcessPacketTypes.RES_OK,
            clientId = clientId,
            replyToId = replyToId,
            payload = payload,
            binaryData = binaryData
        )

        fun error(
            replyToId: Long,
            message: String,
            clientId: String = ""
        ): GpuProcessIpcMessage = GpuProcessIpcMessage(
            id = replyToId,
            type = GpuProcessPacketTypes.RES_ERROR,
            clientId = clientId,
            replyToId = replyToId,
            error = message
        )

        fun fromBinaryValue(value: BinaryValue?): GpuProcessIpcMessage? {
            if (value == null || (!value.isObject && !value.isMap)) return null
            val type = value["type"]?.asString() ?: return null
            val replyTo = value["replyToId"]?.let { if (it.isNull) null else it.asLong() }
            val err = value["error"]?.let { if (it.isNull) null else it.asString() }
            val bin = value["binaryData"]?.asBytes() ?: ByteArray(0)
            return GpuProcessIpcMessage(
                id = value["id"]?.asLong(0L) ?: 0L,
                type = type,
                clientId = value["clientId"]?.asString().orEmpty(),
                authToken = value["authToken"]?.asString().orEmpty(),
                replyToId = replyTo,
                error = err,
                payload = value["payload"] ?: BinaryValue.Null,
                binaryData = bin
            )
        }
    }
}
