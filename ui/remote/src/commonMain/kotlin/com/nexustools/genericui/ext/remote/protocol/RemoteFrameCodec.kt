package com.nexustools.genericui.ext.remote.protocol

import com.nexustools.knode.codecs.ByteOrder
import com.nexustools.knode.codecs.ReadableByteBuffer
import com.nexustools.knode.codecs.WritableByteBuffer

/**
 * Length-prefixed binary frame encoder/decoder built over `knode:extensions:binarycodecs`.
 *
 * Wire layout:
 * `[4-byte bodyLen BE][4-byte magic="GRMT"][1-byte version][1-byte messageType][1-byte flags][1-byte reserved][8-byte sequence BE][payload]`
 */
object RemoteFrameCodec {

    fun encodeFrameBody(frame: RemoteProtocolFrame): ByteArray {
        require(frame.payload.size <= RemoteProtocolFrame.MAX_PAYLOAD_BYTES) {
            "RemoteProtocolFrame payload (${frame.payload.size} bytes) exceeds limit (${RemoteProtocolFrame.MAX_PAYLOAD_BYTES})."
        }
        val writer = WritableByteBuffer(
            initialCapacity = RemoteProtocolFrame.HEADER_SIZE_BYTES + frame.payload.size,
            byteOrder = ByteOrder.BIG_ENDIAN
        )
        writer.writeInt(RemoteProtocolFrame.MAGIC)
        writer.writeByte(frame.version)
        writer.writeByte(frame.messageType.code)
        writer.writeByte(frame.flags)
        writer.writeByte(0)
        writer.writeLong(frame.sequence)
        if (frame.payload.isNotEmpty()) {
            writer.writeBytes(frame.payload)
        }
        return writer.toByteArray()
    }

    fun decodeFrameBody(bytes: ByteArray): RemoteProtocolFrame {
        require(bytes.size >= RemoteProtocolFrame.HEADER_SIZE_BYTES) {
            "Truncated RemoteProtocolFrame body (${bytes.size} bytes)."
        }
        val reader = ReadableByteBuffer(bytes, byteOrder = ByteOrder.BIG_ENDIAN)
        val magic = reader.nextInt()
        require(magic == RemoteProtocolFrame.MAGIC) {
            "Invalid RemoteProtocolFrame magic: 0x${magic.toUInt().toString(16)}."
        }
        val version = reader.nextByte()
        val typeCode = reader.nextByte()
        val flags = reader.nextByte()
        reader.nextByte() // reserved
        val sequence = reader.nextLong()
        val payload = reader.readAllBytes()
        return RemoteProtocolFrame(
            messageType = RemoteMessageType.fromCode(typeCode),
            sequence = sequence,
            payload = payload,
            flags = flags,
            version = version
        )
    }

    fun encodeLengthPrefixed(frame: RemoteProtocolFrame): ByteArray {
        val body = encodeFrameBody(frame)
        val writer = WritableByteBuffer(
            initialCapacity = 4 + body.size,
            byteOrder = ByteOrder.BIG_ENDIAN
        )
        writer.writeInt(body.size)
        writer.writeBytes(body)
        return writer.toByteArray()
    }

    fun decodeLengthPrefixedSingle(bytes: ByteArray): RemoteProtocolFrame {
        require(bytes.size >= 4 + RemoteProtocolFrame.HEADER_SIZE_BYTES) {
            "Truncated length-prefixed frame (${bytes.size} bytes)."
        }
        val reader = ReadableByteBuffer(bytes, byteOrder = ByteOrder.BIG_ENDIAN)
        val bodyLen = reader.nextInt()
        require(bodyLen in RemoteProtocolFrame.HEADER_SIZE_BYTES..(RemoteProtocolFrame.HEADER_SIZE_BYTES + RemoteProtocolFrame.MAX_PAYLOAD_BYTES)) {
            "Invalid length-prefixed frame size: $bodyLen."
        }
        val body = reader.nextBytes(bodyLen)
        return decodeFrameBody(body)
    }
}
