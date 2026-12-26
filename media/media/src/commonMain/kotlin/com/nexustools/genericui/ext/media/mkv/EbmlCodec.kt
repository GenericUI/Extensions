package com.nexustools.genericui.ext.media.mkv

/**
 * Minimal spec-compliant EBML element ID, VINT size, and big-endian integer codec
 * for Matroska / WebM parsing and synthesis.
 */
object EbmlCodec {
    // EBML header elements
    const val ID_EBML: Long = 0x1A45DFA3L
    const val ID_DOC_TYPE: Long = 0x4282L
    const val ID_DOC_TYPE_VERSION: Long = 0x4287L
    const val ID_DOC_TYPE_READ_VERSION: Long = 0x4285L

    // Segment & top-level elements
    const val ID_SEGMENT: Long = 0x18538067L
    const val ID_SEEK_HEAD: Long = 0x114D9B74L
    const val ID_SEEK: Long = 0x4DBBL
    const val ID_SEEK_ID: Long = 0x53ABL
    const val ID_SEEK_POSITION: Long = 0x53ACL
    const val ID_INFO: Long = 0x1549A966L
    const val ID_TRACKS: Long = 0x1654AE6BL
    const val ID_CHAPTERS: Long = 0x1043A770L
    const val ID_CLUSTER: Long = 0x1F43B675L
    const val ID_CUES: Long = 0x1C53BB6BL
    const val ID_ATTACHMENTS: Long = 0x1941A469L
    const val ID_TAGS: Long = 0x1254C367L
    const val ID_VOID: Long = 0xECL

    // Info elements
    const val ID_TIMESTAMP_SCALE: Long = 0x2AD7B1L
    const val ID_DURATION: Long = 0x4489L

    // Tracks elements
    const val ID_TRACK_ENTRY: Long = 0xAEL
    const val ID_TRACK_NUMBER: Long = 0xD7L
    const val ID_TRACK_TYPE: Long = 0x83L

    // Track types
    const val TRACK_TYPE_VIDEO: Int = 1
    const val TRACK_TYPE_AUDIO: Int = 2

    // Cues elements
    const val ID_CUE_POINT: Long = 0xBBL
    const val ID_CUE_TIME: Long = 0xB3L
    const val ID_CUE_TRACK_POSITIONS: Long = 0xB7L
    const val ID_CUE_TRACK: Long = 0xF7L
    const val ID_CUE_CLUSTER_POSITION: Long = 0xF1L

    // Cluster & block elements
    const val ID_CLUSTER_TIMESTAMP: Long = 0xE7L
    const val ID_CLUSTER_POSITION: Long = 0xA7L
    const val ID_CLUSTER_PREV_SIZE: Long = 0xABL
    const val ID_SIMPLE_BLOCK: Long = 0xA3L
    const val ID_BLOCK_GROUP: Long = 0xA0L
    const val ID_BLOCK: Long = 0xA1L

    /** Unknown 8-byte EBML size marker used for synthesized streaming Segments/Clusters. */
    val UNKNOWN_SIZE_8: ByteArray = byteArrayOf(
        0x01,
        0xFF.toByte(),
        0xFF.toByte(),
        0xFF.toByte(),
        0xFF.toByte(),
        0xFF.toByte(),
        0xFF.toByte(),
        0xFF.toByte()
    )

    data class VintResult(val value: Long, val nextPos: Int)

    /** Reads an EBML Element ID (keeping the VINT marker bit) at [offset]. */
    fun readId(buf: ByteArray, offset: Int, limit: Int = buf.size): VintResult? {
        if (offset < 0 || offset >= limit) return null
        val first = buf[offset].toInt() and 0xFF
        if (first == 0) return null
        var mask = 0x80
        var width = 1
        while (width <= 4 && (first and mask) == 0) {
            mask = mask ushr 1
            width++
        }
        if (width > 4 || offset + width > limit) return null
        var id = 0L
        for (i in 0 until width) {
            id = (id shl 8) or (buf[offset + i].toLong() and 0xFFL)
        }
        return VintResult(id, offset + width)
    }

    /**
     * Reads an EBML VINT data size (stripping the marker bit) at [offset].
     * Returns `-1L` for the value when the VINT encodes an unknown/indeterminate size.
     */
    fun readSize(buf: ByteArray, offset: Int, limit: Int = buf.size): VintResult? {
        if (offset < 0 || offset >= limit) return null
        val first = buf[offset].toInt() and 0xFF
        if (first == 0) return null
        var mask = 0x80
        var width = 1
        while (width <= 8 && (first and mask) == 0) {
            mask = mask ushr 1
            width++
        }
        if (width > 8 || offset + width > limit) return null
        var value = (first and (mask - 1)).toLong()
        var allOnes = value == (mask - 1).toLong()
        for (i in 1 until width) {
            val b = buf[offset + i].toInt() and 0xFF
            if (b != 0xFF) allOnes = false
            value = (value shl 8) or b.toLong()
        }
        return VintResult(if (allOnes) -1L else value, offset + width)
    }

    /** Encodes an EBML element ID (1–4 bytes). */
    fun encodeId(id: Long): ByteArray {
        var width = 1
        while (width < 4 && (id ushr (8 * width)) != 0L) width++
        return ByteArray(width) { idx -> ((id ushr (8 * (width - 1 - idx))) and 0xFFL).toByte() }
    }

    /** Encodes a known non-negative EBML data size as a minimal-width VINT (1–8 bytes). */
    fun encodeSize(size: Long): ByteArray = encodeSizeWithMinLength(size, minBytes = 1)

    /** Encodes a known non-negative EBML data size using at least [minBytes] bytes (1..8, RFC 8794 non-shortest VINT). */
    fun encodeSizeWithMinLength(size: Long, minBytes: Int): ByteArray {
        require(size >= 0L) { "EBML size must be non-negative: $size" }
        require(minBytes in 1..8) { "EBML VINT width must be in 1..8: $minBytes" }
        for (width in minBytes..8) {
            val max = if (width == 8) (1L shl 56) - 2L else (1L shl (7 * width)) - 2L
            if (size <= max) {
                val encoded = size or (1L shl (7 * width))
                return ByteArray(width) { idx -> ((encoded ushr (8 * (width - 1 - idx))) and 0xFFL).toByte() }
            }
        }
        error("EBML size too large: $size")
    }

    /** Encodes a known non-negative 56-bit EBML data size as a fixed 8-byte VINT. */
    fun encodeFixedSize8(size: Long): ByteArray {
        require(size in 0L..((1L shl 56) - 2L)) { "EBML 8-byte size out of range: $size" }
        val encoded = size or (1L shl 56)
        return ByteArray(8) { idx -> ((encoded ushr (8 * (7 - idx))) and 0xFFL).toByte() }
    }

    /**
     * Encodes the EBML header for an RFC 8794 `Void` (`0xEC`) element occupying exactly
     * [totalVoidBytes] total bytes (header + zero-filled payload).
     */
    fun encodeVoidHeader(totalVoidBytes: Long): ByteArray = when {
        totalVoidBytes <= 0L -> ByteArray(0)
        totalVoidBytes == 1L -> throw IllegalArgumentException("EBML Void must be at least 2 bytes")
        totalVoidBytes in 2L..9L -> byteArrayOf(
            ID_VOID.toByte(),
            (0x80 or (totalVoidBytes - 2L).toInt()).toByte()
        )
        else -> byteArrayOf(ID_VOID.toByte()) + encodeFixedSize8(totalVoidBytes - 9L)
    }

    fun encodeElement(id: Long, payload: ByteArray): ByteArray {
        val idBytes = encodeId(id)
        val sizeBytes = encodeSize(payload.size.toLong())
        val out = ByteArray(idBytes.size + sizeBytes.size + payload.size)
        idBytes.copyInto(out, 0)
        sizeBytes.copyInto(out, idBytes.size)
        payload.copyInto(out, idBytes.size + sizeBytes.size)
        return out
    }

    fun encodeUInt(id: Long, value: Long): ByteArray = encodeElement(id, encodeUIntBytes(value))

    fun encodeUIntBytes(value: Long): ByteArray {
        if (value == 0L) return byteArrayOf(0)
        var width = 1
        while (width < 8 && (value ushr (8 * width)) != 0L) width++
        return ByteArray(width) { idx -> ((value ushr (8 * (width - 1 - idx))) and 0xFFL).toByte() }
    }

    fun encodeUInt64Be(value: Long): ByteArray = ByteArray(8) { idx ->
        ((value ushr (8 * (7 - idx))) and 0xFFL).toByte()
    }

    fun encodeUInt64BeElement(id: Long, value: Long): ByteArray = encodeElement(id, encodeUInt64Be(value))

    fun readUInt(buf: ByteArray, offset: Int, length: Int): Long {
        if (length <= 0 || offset < 0 || offset + length > buf.size) return 0L
        var result = 0L
        val count = minOf(length, 8)
        for (i in 0 until count) {
            result = (result shl 8) or (buf[offset + i].toLong() and 0xFFL)
        }
        return result
    }

    fun readFloat(buf: ByteArray, offset: Int, length: Int): Double {
        if (offset < 0 || offset + length > buf.size) return 0.0
        return when (length) {
            4 -> Float.fromBits(readUInt(buf, offset, 4).toInt()).toDouble()
            8 -> Double.fromBits(readUInt(buf, offset, 8))
            else -> 0.0
        }
    }

    fun readAscii(buf: ByteArray, offset: Int, length: Int): String {
        if (length <= 0 || offset < 0 || offset + length > buf.size) return ""
        val end = minOf(offset + length, buf.size)
        val chars = CharArray(end - offset)
        for (i in offset until end) {
            chars[i - offset] = (buf[i].toInt() and 0xFF).toChar()
        }
        return chars.concatToString().trimEnd('\u0000')
    }

    fun readInt16Be(buf: ByteArray, offset: Int): Int {
        val hi = buf[offset].toInt()
        val lo = buf[offset + 1].toInt() and 0xFF
        return (hi shl 8) or lo
    }

    fun writeInt16Be(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 1] = (value and 0xFF).toByte()
    }
}
