package com.nexustools.genericui.ext.media.remote

import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.ext.remote.protocol.RemoteBinaryCodecHelpers
import com.nexustools.knode.codecs.ByteOrder
import com.nexustools.knode.codecs.ReadableByteBuffer
import com.nexustools.knode.codecs.WritableByteBuffer

/**
 * Encodes and decodes framed binary playback commands and client telemetry for `:extensions:media:media:remote`.
 */
object MediaRemoteCommandCodec {

    fun encodeSetSource(url: String, seekOffsetSeconds: Double, durationOverrideSeconds: Double?): ByteArray =
        encode(MediaRemoteCommandOp.SET_SOURCE) {
            RemoteBinaryCodecHelpers.writeUtf8(it, url)
            it.writeDouble(seekOffsetSeconds)
            it.writeBoolean(durationOverrideSeconds != null)
            if (durationOverrideSeconds != null) it.writeDouble(durationOverrideSeconds)
        }

    fun encodeSimple(op: MediaRemoteCommandOp): ByteArray = encode(op) {}

    fun encodeDouble(op: MediaRemoteCommandOp, value: Double): ByteArray = encode(op) {
        it.writeDouble(value)
    }

    fun encodeFloat(op: MediaRemoteCommandOp, value: Float): ByteArray = encode(op) {
        it.writeFloat(value)
    }

    fun encodeBoolean(op: MediaRemoteCommandOp, value: Boolean): ByteArray = encode(op) {
        it.writeBoolean(value)
    }

    fun encodeString(op: MediaRemoteCommandOp, value: String?): ByteArray = encode(op) {
        RemoteBinaryCodecHelpers.writeNullableUtf8(it, value)
    }

    fun encodeAddExternalSubtitle(label: String, language: String, vttOrSrtUrl: String): ByteArray =
        encode(MediaRemoteCommandOp.ADD_EXTERNAL_SUBTITLE) {
            RemoteBinaryCodecHelpers.writeUtf8(it, label)
            RemoteBinaryCodecHelpers.writeUtf8(it, language)
            RemoteBinaryCodecHelpers.writeUtf8(it, vttOrSrtUrl)
        }

    private fun encode(op: MediaRemoteCommandOp, body: (WritableByteBuffer) -> Unit): ByteArray {
        val w = WritableByteBuffer(initialCapacity = 64, byteOrder = ByteOrder.BIG_ENDIAN)
        w.writeByte(op.code)
        body(w)
        return w.toByteArray()
    }

    fun decode(payload: ByteArray, visitor: (MediaRemoteCommandOp, ReadableByteBuffer) -> Unit) {
        val reader = ReadableByteBuffer(payload, ByteOrder.BIG_ENDIAN)
        val op = MediaRemoteCommandOp.fromCode(reader.nextByte())
        visitor(op, reader)
    }

    fun readResizeMode(reader: ReadableByteBuffer): VideoResizeMode {
        val name = RemoteBinaryCodecHelpers.readNullableUtf8(reader) ?: return VideoResizeMode.FIT
        return VideoResizeMode.entries.firstOrNull { it.name == name } ?: VideoResizeMode.FIT
    }

    fun readPreloadMode(reader: ReadableByteBuffer): MediaPreloadMode {
        val name = RemoteBinaryCodecHelpers.readNullableUtf8(reader) ?: return MediaPreloadMode.AUTO
        return MediaPreloadMode.entries.firstOrNull { it.name == name } ?: MediaPreloadMode.AUTO
    }
}
