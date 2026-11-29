package com.nexustools.genericui.ext.remote.protocol

import com.nexustools.knode.codecs.ReadableByteBuffer
import com.nexustools.knode.codecs.WritableByteBuffer

/**
 * Low-level binary encoding helpers built on `knode:extensions:binarycodecs` buffers.
 */
object RemoteBinaryCodecHelpers {

    fun writeUtf8(writer: WritableByteBuffer, value: String) {
        val bytes = value.encodeToByteArray()
        writer.writeInt(bytes.size)
        if (bytes.isNotEmpty()) {
            writer.writeBytes(bytes)
        }
    }

    fun readUtf8(reader: ReadableByteBuffer): String {
        val len = reader.nextInt()
        require(len >= 0 && len <= RemoteProtocolFrame.MAX_PAYLOAD_BYTES) {
            "Invalid UTF-8 string length: $len"
        }
        return if (len == 0) "" else reader.nextString(len, "utf8")
    }

    fun writeNullableUtf8(writer: WritableByteBuffer, value: String?) {
        writer.writeBoolean(value != null)
        if (value != null) {
            writeUtf8(writer, value)
        }
    }

    fun readNullableUtf8(reader: ReadableByteBuffer): String? =
        if (reader.nextBoolean()) readUtf8(reader) else null

    fun writeByteArray(writer: WritableByteBuffer, bytes: ByteArray) {
        writer.writeInt(bytes.size)
        if (bytes.isNotEmpty()) {
            writer.writeBytes(bytes)
        }
    }

    fun readByteArray(reader: ReadableByteBuffer): ByteArray {
        val len = reader.nextInt()
        require(len >= 0 && len <= RemoteProtocolFrame.MAX_PAYLOAD_BYTES) {
            "Invalid ByteArray length: $len"
        }
        return if (len == 0) ByteArray(0) else reader.nextBytes(len)
    }

    fun writeStringList(writer: WritableByteBuffer, list: List<String>) {
        writer.writeInt(list.size)
        for (item in list) {
            writeUtf8(writer, item)
        }
    }

    fun readStringList(reader: ReadableByteBuffer): List<String> {
        val count = reader.nextInt()
        require(count in 0..100_000) { "Invalid string list count: $count" }
        return List(count) { readUtf8(reader) }
    }

    fun writeStringMap(writer: WritableByteBuffer, map: Map<String, String>) {
        writer.writeInt(map.size)
        for ((k, v) in map) {
            writeUtf8(writer, k)
            writeUtf8(writer, v)
        }
    }

    fun readStringMap(reader: ReadableByteBuffer): Map<String, String> {
        val count = reader.nextInt()
        require(count in 0..100_000) { "Invalid string map count: $count" }
        val result = LinkedHashMap<String, String>(count)
        repeat(count) {
            val k = readUtf8(reader)
            val v = readUtf8(reader)
            result[k] = v
        }
        return result
    }

    fun writeNullableInt(writer: WritableByteBuffer, value: Int?) {
        writer.writeBoolean(value != null)
        if (value != null) writer.writeInt(value)
    }

    fun readNullableInt(reader: ReadableByteBuffer): Int? =
        if (reader.nextBoolean()) reader.nextInt() else null

    fun writeNullableFloat(writer: WritableByteBuffer, value: Float?) {
        writer.writeBoolean(value != null)
        if (value != null) writer.writeFloat(value)
    }

    fun readNullableFloat(reader: ReadableByteBuffer): Float? =
        if (reader.nextBoolean()) reader.nextFloat() else null

    fun writeNullableBoolean(writer: WritableByteBuffer, value: Boolean?) {
        writer.writeBoolean(value != null)
        if (value != null) writer.writeBoolean(value)
    }

    fun readNullableBoolean(reader: ReadableByteBuffer): Boolean? =
        if (reader.nextBoolean()) reader.nextBoolean() else null
}
