package com.nexustools.genericui.ext.svg.remote

import com.nexustools.genericui.ext.remote.protocol.RemoteBinaryCodecHelpers
import com.nexustools.knode.codecs.ByteOrder
import com.nexustools.knode.codecs.ReadableByteBuffer
import com.nexustools.knode.codecs.WritableByteBuffer

/**
 * Encodes and decodes binary vector SVG scene synchronization commands (no pixel streaming).
 */
object SvgRemoteCommandCodec {

    fun encodeSyncXml(svgMarkup: String): ByteArray {
        val writer = WritableByteBuffer(initialCapacity = svgMarkup.length + 16, byteOrder = ByteOrder.BIG_ENDIAN)
        writer.writeByte(SvgRemoteCommandOp.SYNC_XML_SCENE.code)
        RemoteBinaryCodecHelpers.writeUtf8(writer, svgMarkup)
        return writer.toByteArray()
    }

    fun encodeInvalidate(): ByteArray {
        val writer = WritableByteBuffer(initialCapacity = 4, byteOrder = ByteOrder.BIG_ENDIAN)
        writer.writeByte(SvgRemoteCommandOp.INVALIDATE.code)
        return writer.toByteArray()
    }

    fun decodeAndApply(payload: ByteArray, onSyncXml: (String) -> Unit, onInvalidate: () -> Unit) {
        val reader = ReadableByteBuffer(payload, ByteOrder.BIG_ENDIAN)
        val op = SvgRemoteCommandOp.fromCode(reader.nextByte())
        when (op) {
            SvgRemoteCommandOp.SYNC_XML_SCENE -> {
                val markup = RemoteBinaryCodecHelpers.readUtf8(reader)
                onSyncXml(markup)
            }
            SvgRemoteCommandOp.INVALIDATE -> onInvalidate()
        }
    }
}
