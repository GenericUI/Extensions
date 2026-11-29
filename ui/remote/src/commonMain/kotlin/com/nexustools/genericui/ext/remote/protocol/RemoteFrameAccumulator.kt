package com.nexustools.genericui.ext.remote.protocol

/**
 * Incremental stream accumulator extracting complete length-prefixed [RemoteProtocolFrame]s
 * from arbitrary TCP, TLS, or socket byte chunks.
 */
class RemoteFrameAccumulator {
    private var buffer: ByteArray = ByteArray(4096)
    private var size: Int = 0

    fun feed(chunk: ByteArray): List<RemoteProtocolFrame> {
        if (chunk.isEmpty()) return emptyList()
        ensureCapacity(size + chunk.size)
        chunk.copyInto(buffer, destinationOffset = size)
        size += chunk.size

        val frames = mutableListOf<RemoteProtocolFrame>()
        var offset = 0
        while (size - offset >= 4) {
            val bodyLen = ((buffer[offset].toInt() and 0xFF) shl 24) or
                ((buffer[offset + 1].toInt() and 0xFF) shl 16) or
                ((buffer[offset + 2].toInt() and 0xFF) shl 8) or
                (buffer[offset + 3].toInt() and 0xFF)
            if (bodyLen < RemoteProtocolFrame.HEADER_SIZE_BYTES ||
                bodyLen > RemoteProtocolFrame.HEADER_SIZE_BYTES + RemoteProtocolFrame.MAX_PAYLOAD_BYTES
            ) {
                clear()
                throw IllegalArgumentException("Invalid RemoteProtocolFrame length: $bodyLen")
            }
            if (size - offset < 4 + bodyLen) {
                break
            }
            val body = buffer.copyOfRange(offset + 4, offset + 4 + bodyLen)
            frames.add(RemoteFrameCodec.decodeFrameBody(body))
            offset += 4 + bodyLen
        }

        if (offset > 0) {
            val remaining = size - offset
            if (remaining > 0) {
                buffer.copyInto(buffer, destinationOffset = 0, startIndex = offset, endIndex = size)
            }
            size = remaining
        }
        return frames
    }

    fun clear() {
        size = 0
    }

    private fun ensureCapacity(required: Int) {
        if (required <= buffer.size) return
        var nextCap = buffer.size.coerceAtLeast(1024)
        while (nextCap < required) {
            nextCap *= 2
        }
        buffer = buffer.copyOf(nextCap)
    }
}
