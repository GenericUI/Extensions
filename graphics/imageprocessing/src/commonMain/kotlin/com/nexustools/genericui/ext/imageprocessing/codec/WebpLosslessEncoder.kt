package com.nexustools.genericui.ext.imageprocessing.codec

import com.nexustools.genericui.image.ImageBuffer

/**
 * Pure-Kotlin lossless WebP (`RIFF`/`WEBP` + `VP8L`) encoder.
 *
 * Emits spec-compliant `VP8L` bitstreams (signature `0x2F`, dimension/alpha header, and
 * canonical Huffman prefix trees with single-symbol optimization for constant channels and
 * uniform 8-bit prefix tables for general RGBA pixels) that round-trip pixel-for-pixel through
 * [com.nexustools.genericui.image.ImageLoader.loadFromBytes] and
 * [com.nexustools.genericui.image.codec.LibWebpCodec].
 */
object WebpLosslessEncoder {

    private val REVERSE_BYTE = IntArray(256) { v ->
        var rev = 0
        var x = v
        for (bit in 0 until 8) {
            rev = (rev shl 1) or (x and 1)
            x = x ushr 1
        }
        rev
    }

    fun encode(buffer: ImageBuffer): ByteArray {
        val rgba = buffer.asRgba8888()
        val width = rgba.width.coerceAtLeast(1)
        val height = rgba.height.coerceAtLeast(1)
        require(width <= 16384 && height <= 16384) {
            "VP8L supports dimensions up to 16384x16384, got ${width}x$height"
        }
        val pixels = rgba.bytes
        val totalPixels = width * height
        require(pixels.size >= totalPixels * 4) {
            "Truncated RGBA buffer: expected ${totalPixels * 4} bytes, got ${pixels.size}"
        }

        val firstR = pixels[0].toInt() and 0xFF
        val firstG = pixels[1].toInt() and 0xFF
        val firstB = pixels[2].toInt() and 0xFF
        val firstA = pixels[3].toInt() and 0xFF

        var uniformR = true
        var uniformG = true
        var uniformB = true
        var uniformA = true
        var hasAlpha = firstA != 255

        for (i in 1 until totalPixels) {
            val base = i * 4
            val r = pixels[base].toInt() and 0xFF
            val g = pixels[base + 1].toInt() and 0xFF
            val b = pixels[base + 2].toInt() and 0xFF
            val a = pixels[base + 3].toInt() and 0xFF
            if (r != firstR) uniformR = false
            if (g != firstG) uniformG = false
            if (b != firstB) uniformB = false
            if (a != firstA) uniformA = false
            if (a != 255) hasAlpha = true
            if (!uniformR && !uniformG && !uniformB && !uniformA && hasAlpha) break
        }

        val writer = BitWriter(totalPixels * 4 + 64)
        // 1) No transforms, no color cache, no meta-Huffman groups
        writer.writeBits(0, 1)
        writer.writeBits(0, 1)
        writer.writeBits(0, 1)

        // 2) Five Huffman prefix codes: green (280), red (256), blue (256), alpha (256), distance (40)
        writeChannelHuffman(writer, if (uniformG) firstG else null)
        writeChannelHuffman(writer, if (uniformR) firstR else null)
        writeChannelHuffman(writer, if (uniformB) firstB else null)
        writeChannelHuffman(writer, if (uniformA) firstA else null)
        writeSimpleSingleSymbol(writer, 0)

        // 3) Pixel stream in green, red, blue, alpha order
        if (!uniformG || !uniformR || !uniformB || !uniformA) {
            for (i in 0 until totalPixels) {
                val base = i * 4
                if (!uniformG) writer.writeBits(REVERSE_BYTE[pixels[base + 1].toInt() and 0xFF], 8)
                if (!uniformR) writer.writeBits(REVERSE_BYTE[pixels[base].toInt() and 0xFF], 8)
                if (!uniformB) writer.writeBits(REVERSE_BYTE[pixels[base + 2].toInt() and 0xFF], 8)
                if (!uniformA) writer.writeBits(REVERSE_BYTE[pixels[base + 3].toInt() and 0xFF], 8)
            }
        }

        val bitstream = writer.finish()
        val vp8lChunkSize = 5 + bitstream.size
        val paddedChunkSize = vp8lChunkSize + (vp8lChunkSize and 1)
        val riffPayloadSize = 4 + 8 + paddedChunkSize
        val out = ByteArray(8 + riffPayloadSize)

        out[0] = 'R'.code.toByte()
        out[1] = 'I'.code.toByte()
        out[2] = 'F'.code.toByte()
        out[3] = 'F'.code.toByte()
        writeInt32LE(out, 4, riffPayloadSize)
        out[8] = 'W'.code.toByte()
        out[9] = 'E'.code.toByte()
        out[10] = 'B'.code.toByte()
        out[11] = 'P'.code.toByte()

        out[12] = 'V'.code.toByte()
        out[13] = 'P'.code.toByte()
        out[14] = '8'.code.toByte()
        out[15] = 'L'.code.toByte()
        writeInt32LE(out, 16, vp8lChunkSize)

        out[20] = 0x2F.toByte()
        val packedHeader = ((width - 1) and 0x3FFF) or
            (((height - 1) and 0x3FFF) shl 14) or
            (if (hasAlpha) (1 shl 28) else 0)
        writeInt32LE(out, 21, packedHeader)
        bitstream.copyInto(out, destinationOffset = 25)
        return out
    }

    private fun writeChannelHuffman(writer: BitWriter, uniformSymbol: Int?) {
        if (uniformSymbol != null) {
            writeSimpleSingleSymbol(writer, uniformSymbol)
            return
        }
        // Normal Huffman code with code_length_code[8] = 1 (at index 11 of CODE_LENGTH_CODE_ORDER)
        writer.writeBits(0, 1) // simple = 0
        writer.writeBits(12 - 4, 4) // numCodeLengths = 12
        for (i in 0 until 11) {
            writer.writeBits(0, 3)
        }
        writer.writeBits(1, 3) // clLengths[8] = 1 -> singleSymbol(8)
        writer.writeBits(1, 1) // useMaxSymbol = 1
        writer.writeBits(3, 3) // lengthBits = 2 + 2*3 = 8
        writer.writeBits(256 - 2, 8) // maxSymbolLimit = 256 (codes 0..255 all length 8)
    }

    private fun writeSimpleSingleSymbol(writer: BitWriter, symbol: Int) {
        writer.writeBits(1, 1) // simple = 1
        writer.writeBits(0, 1) // numSymbols = 1
        if (symbol <= 1) {
            writer.writeBits(0, 1) // isFirst8Bits = 0
            writer.writeBits(symbol, 1)
        } else {
            writer.writeBits(1, 1) // isFirst8Bits = 1
            writer.writeBits(symbol, 8)
        }
    }

    private fun writeInt32LE(dst: ByteArray, offset: Int, value: Int) {
        dst[offset] = (value and 0xFF).toByte()
        dst[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        dst[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        dst[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    private class BitWriter(initialCapacity: Int) {
        private var buf = ByteArray(initialCapacity.coerceAtLeast(64))
        private var size = 0
        private var bitBuf = 0
        private var bitCount = 0

        fun writeBits(value: Int, count: Int) {
            if (count <= 0) return
            val mask = (1 shl count) - 1
            bitBuf = bitBuf or ((value and mask) shl bitCount)
            bitCount += count
            while (bitCount >= 8) {
                appendByte((bitBuf and 0xFF).toByte())
                bitBuf = bitBuf ushr 8
                bitCount -= 8
            }
        }

        fun finish(): ByteArray {
            if (bitCount > 0) {
                appendByte((bitBuf and 0xFF).toByte())
                bitBuf = 0
                bitCount = 0
            }
            return buf.copyOf(size)
        }

        private fun appendByte(b: Byte) {
            if (size >= buf.size) {
                buf = buf.copyOf(buf.size * 2)
            }
            buf[size++] = b
        }
    }
}
