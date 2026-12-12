package com.nexustools.genericui.ext.media.remote

import com.nexustools.genericui.component.media.MediaSourceOptions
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

    fun encodeSetSource(url: String, options: MediaSourceOptions = MediaSourceOptions()): ByteArray =
        encode(MediaRemoteCommandOp.SET_SOURCE) {
            RemoteBinaryCodecHelpers.writeUtf8(it, url)
            it.writeDouble(options.seekOffsetSeconds)
            it.writeBoolean(options.durationOverrideSeconds != null)
            if (options.durationOverrideSeconds != null) it.writeDouble(options.durationOverrideSeconds)
            it.writeBoolean(options.timelineOriginIsSeekOffset)
            it.writeBoolean(options.byteRangeSeekable)
            it.writeBoolean(options.primeInitialFrame)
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

    fun encodeFramePresented(frameIndex: Long, timestampMs: Double): ByteArray =
        encode(MediaRemoteCommandOp.TELEMETRY_FRAME_PRESENTED) {
            it.writeLong(frameIndex)
            it.writeDouble(timestampMs)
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
