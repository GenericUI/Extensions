package com.nexustools.genericui.ext.imageprocessing.codec

import com.nexustools.genericui.image.AnimatedImage
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageFrame
import com.nexustools.genericui.image.ImageMetadata
import com.nexustools.genericui.image.PixelFormat
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin GIF87a and GIF89a image decoder supporting:
 * - Logical Screen Descriptor & Global / Local Color Tables,
 * - Variable-length LZW compressed image blocks (code size 2..12, clear & EOI codes, deferred clear),
 * - Interlaced image passes (passes 0/4/2/1),
 * - Graphic Control Extensions (per-frame delay, transparency index, disposal methods 0..3), and
 * - NETSCAPE2.0 / ANIMEXTS1.0 loop counts for full [AnimatedImage] playback.
 */
object GifImageCodec {

    fun isGifHeader(bytes: ByteArray): Boolean {
        if (bytes.size < 6) return false
        return bytes[0] == 'G'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == '8'.code.toByte() &&
            (bytes[4] == '7'.code.toByte() || bytes[4] == '9'.code.toByte()) &&
            bytes[5] == 'a'.code.toByte()
    }

    fun probeMetadata(bytes: ByteArray): ImageMetadata {
        if (!isGifHeader(bytes) || bytes.size < 13) {
            throw IllegalArgumentException("Invalid GIF header")
        }
        val anim = decodeAnimated(bytes)
        return ImageMetadata(
            width = anim.width,
            height = anim.height,
            format = ImageFormat.GIF,
            pixelFormat = PixelFormat.RGBA_8888,
            colorSpace = ImageColorSpace.SRGB,
            hasAlpha = true,
            isAnimated = anim.frames.size > 1,
            frameCount = anim.frames.size.coerceAtLeast(1)
        )
    }

    fun decode(bytes: ByteArray): ImageBuffer {
        val anim = decodeAnimated(bytes)
        return anim.frames.firstOrNull()?.buffer
            ?: throw IllegalArgumentException("GIF stream contains no image frames")
    }

    fun decodeAnimated(bytes: ByteArray): AnimatedImage {
        if (!isGifHeader(bytes) || bytes.size < 13) {
            throw IllegalArgumentException("Invalid GIF87a/89a stream header")
        }

        val canvasW = u16LE(bytes, 6).coerceAtLeast(1)
        val canvasH = u16LE(bytes, 8).coerceAtLeast(1)
        val lsdPacked = bytes[10].toInt() and 0xFF
        val hasGct = (lsdPacked and 0x80) != 0
        val gctSize = 1 shl ((lsdPacked and 0x07) + 1)
        val bgColorIndex = bytes[11].toInt() and 0xFF

        var pos = 13
        var globalColorTable: IntArray? = null
        if (hasGct) {
            if (pos + gctSize * 3 > bytes.size) {
                throw IllegalArgumentException("Truncated GIF Global Color Table")
            }
            globalColorTable = readColorTable(bytes, pos, gctSize)
            pos += gctSize * 3
        }

        val canvasPixels = ByteArray(canvasW * canvasH * 4)
        var previousCanvasSnapshot: ByteArray? = null
        val frames = mutableListOf<ImageFrame>()
        var loopCount = 0

        var gceDisposal = 0
        var gceHasTransparency = false
        var gceTransparentIdx = -1
        var gceDelayMs = 100

        while (pos < bytes.size) {
            val marker = bytes[pos++].toInt() and 0xFF
            when (marker) {
                0x3B -> break // GIF Trailer
                0x21 -> {
                    if (pos >= bytes.size) break
                    val label = bytes[pos++].toInt() and 0xFF
                    when (label) {
                        0xF9 -> {
                            // Graphic Control Extension
                            if (pos < bytes.size) {
                                val blockSize = bytes[pos++].toInt() and 0xFF
                                if (blockSize >= 4 && pos + blockSize <= bytes.size) {
                                    val gcePacked = bytes[pos].toInt() and 0xFF
                                    gceDisposal = (gcePacked ushr 2) and 0x07
                                    gceHasTransparency = (gcePacked and 0x01) != 0
                                    val delayCs = u16LE(bytes, pos + 1)
                                    gceDelayMs = if (delayCs <= 1) 100 else delayCs * 10
                                    gceTransparentIdx = bytes[pos + 3].toInt() and 0xFF
                                }
                                pos += blockSize
                                // Terminator
                                if (pos < bytes.size && bytes[pos].toInt() == 0) pos++
                                else pos = skipSubBlocks(bytes, pos)
                            }
                        }
                        0xFF -> {
                            // Application Extension (check NETSCAPE2.0 loop count)
                            if (pos < bytes.size) {
                                val blockSize = bytes[pos++].toInt() and 0xFF
                                val appId = if (pos + blockSize <= bytes.size && blockSize >= 8) {
                                    buildString(blockSize) {
                                        for (i in 0 until blockSize) append((bytes[pos + i].toInt() and 0xFF).toChar())
                                    }
                                } else {
                                    ""
                                }
                                pos = min(bytes.size, pos + blockSize)
                                val subData = readSubBlocksConcat(bytes, pos)
                                pos = subData.nextOffset
                                if ((appId.startsWith("NETSCAPE2.0") || appId.startsWith("ANIMEXTS1.0")) &&
                                    subData.data.size >= 3 && (subData.data[0].toInt() and 0xFF) == 1
                                ) {
                                    loopCount = u16LE(subData.data, 1)
                                }
                            }
                        }
                        else -> {
                            pos = skipSubBlocks(bytes, pos)
                        }
                    }
                }
                0x2C -> {
                    // Image Descriptor
                    if (pos + 9 > bytes.size) break
                    val imgX = u16LE(bytes, pos)
                    val imgY = u16LE(bytes, pos + 2)
                    val imgW = u16LE(bytes, pos + 4)
                    val imgH = u16LE(bytes, pos + 6)
                    val descPacked = bytes[pos + 8].toInt() and 0xFF
                    pos += 9

                    val hasLct = (descPacked and 0x80) != 0
                    val interlaced = (descPacked and 0x40) != 0
                    val lctSize = 1 shl ((descPacked and 0x07) + 1)
                    val activePalette = if (hasLct) {
                        if (pos + lctSize * 3 > bytes.size) break
                        val lct = readColorTable(bytes, pos, lctSize)
                        pos += lctSize * 3
                        lct
                    } else {
                        globalColorTable ?: IntArray(256)
                    }

                    if (pos >= bytes.size) break
                    val lzwMinCodeSize = (bytes[pos++].toInt() and 0xFF).coerceIn(2, 11)
                    val compressed = readSubBlocksConcat(bytes, pos)
                    pos = compressed.nextOffset

                    val pixelCount = imgW * imgH
                    val indices = if (pixelCount > 0) {
                        decompressLzw(compressed.data, lzwMinCodeSize, pixelCount)
                    } else {
                        IntArray(0)
                    }

                    if (gceDisposal == 3) {
                        previousCanvasSnapshot = canvasPixels.copyOf()
                    }

                    compositeFrame(
                        canvasPixels = canvasPixels,
                        canvasW = canvasW,
                        canvasH = canvasH,
                        imgX = imgX,
                        imgY = imgY,
                        imgW = imgW,
                        imgH = imgH,
                        indices = indices,
                        palette = activePalette,
                        hasTransparency = gceHasTransparency,
                        transparentIndex = gceTransparentIdx,
                        interlaced = interlaced
                    )

                    val frameBuf = ImageBuffer(canvasW, canvasH, PixelFormat.RGBA_8888, bytes = canvasPixels.copyOf())
                    frames.add(
                        ImageFrame(
                            frameIndex = frames.size,
                            buffer = frameBuf,
                            durationMs = gceDelayMs,
                            offsetX = 0,
                            offsetY = 0
                        )
                    )

                    // Apply disposal method for subsequent frame
                    when (gceDisposal) {
                        2 -> {
                            // Restore to background color (or transparent if bg index is transparent)
                            val fillRgb = if (!gceHasTransparency && globalColorTable != null && bgColorIndex in globalColorTable.indices) {
                                globalColorTable[bgColorIndex]
                            } else {
                                0
                            }
                            val r = ((fillRgb ushr 16) and 0xFF).toByte()
                            val g = ((fillRgb ushr 8) and 0xFF).toByte()
                            val b = (fillRgb and 0xFF).toByte()
                            val a = if (fillRgb == 0 && gceHasTransparency) 0.toByte() else (-1).toByte()
                            val yEnd = min(canvasH, imgY + imgH)
                            val xEnd = min(canvasW, imgX + imgW)
                            for (cy in max(0, imgY) until yEnd) {
                                for (cx in max(0, imgX) until xEnd) {
                                    val off = (cy * canvasW + cx) * 4
                                    canvasPixels[off] = if (gceHasTransparency && bgColorIndex == gceTransparentIdx) 0 else r
                                    canvasPixels[off + 1] = if (gceHasTransparency && bgColorIndex == gceTransparentIdx) 0 else g
                                    canvasPixels[off + 2] = if (gceHasTransparency && bgColorIndex == gceTransparentIdx) 0 else b
                                    canvasPixels[off + 3] = if (gceHasTransparency && bgColorIndex == gceTransparentIdx) 0 else a
                                }
                            }
                        }
                        3 -> {
                            val snap = previousCanvasSnapshot
                            if (snap != null && snap.size == canvasPixels.size) {
                                snap.copyInto(canvasPixels)
                            }
                        }
                    }

                    // Reset GCE defaults for next frame
                    gceDisposal = 0
                    gceHasTransparency = false
                    gceTransparentIdx = -1
                    gceDelayMs = 100
                }
                else -> {
                    // Unknown byte: stop gracefully if EOF or invalid
                    break
                }
            }
        }

        if (frames.isEmpty()) {
            throw IllegalArgumentException("GIF stream decoded 0 image frames")
        }
        return AnimatedImage(
            width = canvasW,
            height = canvasH,
            frames = frames,
            loopCount = loopCount
        )
    }

    private fun compositeFrame(
        canvasPixels: ByteArray,
        canvasW: Int,
        canvasH: Int,
        imgX: Int,
        imgY: Int,
        imgW: Int,
        imgH: Int,
        indices: IntArray,
        palette: IntArray,
        hasTransparency: Boolean,
        transparentIndex: Int,
        interlaced: Boolean
    ) {
        if (imgW <= 0 || imgH <= 0) return
        val rowOrder = if (interlaced) buildInterlacedRowOrder(imgH) else null
        var srcIdx = 0
        for (logicalRow in 0 until imgH) {
            val destLocalY = rowOrder?.get(logicalRow) ?: logicalRow
            val canvasY = imgY + destLocalY
            for (col in 0 until imgW) {
                val colorIndex = if (srcIdx < indices.size) indices[srcIdx] else 0
                srcIdx++
                if (hasTransparency && colorIndex == transparentIndex) continue
                val canvasX = imgX + col
                if (canvasX !in 0 until canvasW || canvasY !in 0 until canvasH) continue
                val rgb = if (colorIndex in palette.indices) palette[colorIndex] else 0
                val off = (canvasY * canvasW + canvasX) * 4
                canvasPixels[off] = ((rgb ushr 16) and 0xFF).toByte()
                canvasPixels[off + 1] = ((rgb ushr 8) and 0xFF).toByte()
                canvasPixels[off + 2] = (rgb and 0xFF).toByte()
                canvasPixels[off + 3] = (-1).toByte()
            }
        }
    }

    private fun buildInterlacedRowOrder(height: Int): IntArray {
        val out = IntArray(height)
        val starts = intArrayOf(0, 4, 2, 1)
        val steps = intArrayOf(8, 8, 4, 2)
        var dst = 0
        for (pass in 0 until 4) {
            var y = starts[pass]
            while (y < height && dst < height) {
                out[dst++] = y
                y += steps[pass]
            }
        }
        return out
    }

    private fun decompressLzw(data: ByteArray, minCodeSize: Int, expectedPixels: Int): IntArray {
        val clearCode = 1 shl minCodeSize
        val eoiCode = clearCode + 1
        var codeSize = minCodeSize + 1
        var nextCode = eoiCode + 1
        var codeLimit = 1 shl codeSize

        val prefix = IntArray(4096) { -1 }
        val suffix = IntArray(4096)
        val stack = IntArray(4096)
        for (i in 0 until clearCode) {
            suffix[i] = i
        }

        val output = IntArray(expectedPixels)
        var outPos = 0

        var bitBuf = 0
        var bitCount = 0
        var bytePos = 0

        fun readCode(): Int {
            while (bitCount < codeSize) {
                if (bytePos >= data.size) return -1
                bitBuf = bitBuf or ((data[bytePos++].toInt() and 0xFF) shl bitCount)
                bitCount += 8
            }
            val code = bitBuf and ((1 shl codeSize) - 1)
            bitBuf = bitBuf ushr codeSize
            bitCount -= codeSize
            return code
        }

        var oldCode = -1
        var firstChar = 0

        while (outPos < expectedPixels) {
            val code = readCode()
            if (code < 0 || code == eoiCode) break
            if (code == clearCode) {
                codeSize = minCodeSize + 1
                codeLimit = 1 shl codeSize
                nextCode = eoiCode + 1
                for (i in 0 until clearCode) {
                    prefix[i] = -1
                    suffix[i] = i
                }
                oldCode = -1
                continue
            }
            if (oldCode == -1) {
                val c = if (code < clearCode) suffix[code] else 0
                output[outPos++] = c
                oldCode = code
                firstChar = c
                continue
            }

            var inCode = code
            var stackTop = 0
            if (code >= nextCode) {
                if (code > nextCode) break
                stack[stackTop++] = firstChar
                inCode = oldCode
            }

            var cur = inCode
            while (cur >= clearCode && stackTop < stack.size) {
                stack[stackTop++] = suffix[cur]
                cur = prefix[cur]
                if (cur < 0) break
            }
            if (cur in 0 until 4096) {
                firstChar = suffix[cur]
                if (stackTop < stack.size) {
                    stack[stackTop++] = firstChar
                }
            }
            while (stackTop > 0 && outPos < expectedPixels) {
                output[outPos++] = stack[--stackTop]
            }

            if (nextCode < 4096) {
                prefix[nextCode] = oldCode
                suffix[nextCode] = firstChar
                nextCode++
                if (nextCode == codeLimit && codeSize < 12) {
                    codeSize++
                    codeLimit = 1 shl codeSize
                }
            }
            oldCode = code
        }

        return output
    }

    private class SubBlockResult(
        val data: ByteArray,
        val nextOffset: Int
    )

    private fun readSubBlocksConcat(bytes: ByteArray, start: Int): SubBlockResult {
        var pos = start
        val chunks = mutableListOf<ByteArray>()
        var total = 0
        while (pos < bytes.size) {
            val len = bytes[pos++].toInt() and 0xFF
            if (len == 0) break
            val copyLen = min(len, bytes.size - pos)
            if (copyLen > 0) {
                chunks.add(bytes.copyOfRange(pos, pos + copyLen))
                total += copyLen
            }
            pos += copyLen
            if (copyLen < len) break
        }
        val merged = ByteArray(total)
        var off = 0
        for (c in chunks) {
            c.copyInto(merged, off)
            off += c.size
        }
        return SubBlockResult(merged, pos)
    }

    private fun skipSubBlocks(bytes: ByteArray, start: Int): Int {
        var pos = start
        while (pos < bytes.size) {
            val len = bytes[pos++].toInt() and 0xFF
            if (len == 0) break
            pos = min(bytes.size, pos + len)
        }
        return pos
    }

    private fun readColorTable(bytes: ByteArray, offset: Int, count: Int): IntArray {
        val table = IntArray(count)
        var p = offset
        for (i in 0 until count) {
            val r = bytes[p].toInt() and 0xFF
            val g = bytes[p + 1].toInt() and 0xFF
            val b = bytes[p + 2].toInt() and 0xFF
            table[i] = (r shl 16) or (g shl 8) or b
            p += 3
        }
        return table
    }

    private fun u16LE(bytes: ByteArray, off: Int): Int =
        (bytes[off].toInt() and 0xFF) or ((bytes[off + 1].toInt() and 0xFF) shl 8)
}
