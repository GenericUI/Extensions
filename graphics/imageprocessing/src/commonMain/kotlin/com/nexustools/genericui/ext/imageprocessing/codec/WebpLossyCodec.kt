package com.nexustools.genericui.ext.imageprocessing.codec

import com.nexustools.genericui.image.AnimatedImage
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageFrame
import com.nexustools.genericui.image.ImageMetadata
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.image.codec.LibWebpCodec
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin lossy WebP (`VP8 ` RFC 6386) keyframe + `VP8X` / `ALPH` / `ANIM` / `ANMF` decoder.
 *
 * Designed to complement [LibWebpCodec]'s pure-Kotlin `VP8L` decoder via
 * [ImageProcessingCodecInstaller.install] (wiring `LibWebpCodec.nativeLibWebpDecodeHook`) so
 * lossy `VP8`, lossy+alpha (`VP8X` + `ALPH` + `VP8 `), and animated WebP images decode cleanly across
 * all KMP targets without native libraries.
 */
object WebpLossyCodec {

    private var insideHook = false

    fun hasLossyVp8Payload(bytes: ByteArray): Boolean {
        if (!isRiffWebp(bytes)) return false
        val riffEnd = resolveRiffEnd(bytes)
        var offset = 12
        while (offset + 8 <= riffEnd) {
            val size = u32LE(bytes, offset + 4)
            if (size < 0) return false
            val dataEnd = min(riffEnd, offset + 8 + size)
            if (match4(bytes, offset, 'V', 'P', '8', ' ')) return true
            if (match4(bytes, offset, 'A', 'N', 'M', 'F')) {
                if (anmfContainsVp8(bytes, offset + 8, dataEnd)) return true
            }
            val padded = size + (size and 1)
            val next = offset + 8 + padded
            if (next <= offset) break
            offset = next
        }
        return false
    }

    /**
     * Hook entrypoint for [LibWebpCodec.nativeLibWebpDecodeHook]. Returns decoded [ImageBuffer] for
     * lossy `VP8` or animated/alpha WebP streams, or `null` to let [LibWebpCodec] handle pure `VP8L`.
     */
    fun decodeIfNeeded(bytes: ByteArray): ImageBuffer? {
        if (insideHook) return null
        if (!hasLossyVp8Payload(bytes)) return null
        return decode(bytes)
    }

    fun probeMetadata(bytes: ByteArray): ImageMetadata {
        if (!isRiffWebp(bytes)) throw IllegalArgumentException("Invalid WebP header")
        val anim = decodeAnimated(bytes)
        return ImageMetadata(
            width = anim.width,
            height = anim.height,
            format = ImageFormat.WEBP,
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
            ?: throw IllegalArgumentException("WebP container produced no frames")
    }

    fun decodeAnimated(bytes: ByteArray): AnimatedImage {
        if (!isRiffWebp(bytes)) {
            throw IllegalArgumentException("Invalid WebP container: missing RIFF/WEBP")
        }
        val riffEnd = resolveRiffEnd(bytes)
        var canvasW = 0
        var canvasH = 0
        var bgArgb = 0
        var loopCount = 0
        var pendingAlph: ByteArray? = null
        var pendingAlphW = 0
        var pendingAlphH = 0

        val frames = mutableListOf<ImageFrame>()
        var canvasBytes: ByteArray? = null
        var canvasBufW = 0
        var canvasBufH = 0

        var offset = 12
        while (offset + 8 <= riffEnd) {
            val chunkSize = u32LE(bytes, offset + 4)
            if (chunkSize < 0) break
            val dataStart = offset + 8
            val dataEnd = min(riffEnd, dataStart + chunkSize)

            when {
                match4(bytes, offset, 'V', 'P', '8', 'X') -> {
                    if (dataEnd - dataStart >= 10) {
                        canvasW = 1 + u24LE(bytes, dataStart + 4)
                        canvasH = 1 + u24LE(bytes, dataStart + 7)
                    }
                }
                match4(bytes, offset, 'A', 'N', 'I', 'M') -> {
                    if (dataEnd - dataStart >= 6) {
                        bgArgb = u32LE(bytes, dataStart)
                        loopCount = u16LE(bytes, dataStart + 4)
                    }
                }
                match4(bytes, offset, 'A', 'L', 'P', 'H') -> {
                    pendingAlph = bytes.copyOfRange(dataStart, dataEnd)
                }
                match4(bytes, offset, 'V', 'P', '8', ' ') -> {
                    val img = decodeVp8Bitstream(bytes, dataStart, dataEnd)
                    if (canvasW <= 0) canvasW = img.width
                    if (canvasH <= 0) canvasH = img.height
                    pendingAlph?.let { alphBytes ->
                        val alphaPlane = decodeAlphPlane(alphBytes, img.width, img.height)
                        applyAlphaPlane(img, alphaPlane)
                        pendingAlph = null
                    }
                    return AnimatedImage(img.width, img.height, listOf(ImageFrame(0, img, 100)))
                }
                match4(bytes, offset, 'V', 'P', '8', 'L') -> {
                    val buf = decodeSingleVp8lStandalone(bytes.copyOfRange(dataStart, dataEnd))
                    pendingAlph?.let { alphBytes ->
                        val alphaPlane = decodeAlphPlane(alphBytes, buf.width, buf.height)
                        applyAlphaPlane(buf, alphaPlane)
                        pendingAlph = null
                    }
                    return AnimatedImage(buf.width, buf.height, listOf(ImageFrame(0, buf, 100)))
                }
                match4(bytes, offset, 'A', 'N', 'M', 'F') -> {
                    if (dataEnd - dataStart >= 16) {
                        val fx = u24LE(bytes, dataStart) * 2
                        val fy = u24LE(bytes, dataStart + 3) * 2
                        val fw = 1 + u24LE(bytes, dataStart + 6)
                        val fh = 1 + u24LE(bytes, dataStart + 9)
                        val duration = max(10, u24LE(bytes, dataStart + 12))
                        val flags = bytes[dataStart + 15].toInt() and 0xFF
                        val noBlend = (flags and 0x02) != 0
                        val disposeBg = (flags and 0x01) != 0

                        val cw = max(canvasW, fx + fw).coerceAtLeast(1)
                        val ch = max(canvasH, fy + fh).coerceAtLeast(1)
                        val newW = max(cw, canvasBufW)
                        val newH = max(ch, canvasBufH)
                        val existingCanvas = canvasBytes
                        if (existingCanvas == null) {
                            canvasBytes = ByteArray(newW * newH * 4)
                            canvasBufW = newW
                            canvasBufH = newH
                            canvasW = newW
                            canvasH = newH
                        } else if (newW > canvasBufW || newH > canvasBufH) {
                            val grown = ByteArray(newW * newH * 4)
                            for (row in 0 until canvasBufH) {
                                existingCanvas.copyInto(
                                    destination = grown,
                                    destinationOffset = row * newW * 4,
                                    startIndex = row * canvasBufW * 4,
                                    endIndex = (row + 1) * canvasBufW * 4
                                )
                            }
                            canvasBytes = grown
                            canvasBufW = newW
                            canvasBufH = newH
                            canvasW = newW
                            canvasH = newH
                        }

                        var subPos = dataStart + 16
                        var subAlph: ByteArray? = null
                        var frameImg: ImageBuffer? = null
                        while (subPos + 8 <= dataEnd) {
                            val subSize = u32LE(bytes, subPos + 4)
                            if (subSize < 0) break
                            val subStart = subPos + 8
                            val subEnd = min(dataEnd, subStart + subSize)
                            when {
                                match4(bytes, subPos, 'A', 'L', 'P', 'H') -> {
                                    subAlph = bytes.copyOfRange(subStart, subEnd)
                                }
                                match4(bytes, subPos, 'V', 'P', '8', ' ') -> {
                                    frameImg = decodeVp8Bitstream(bytes, subStart, subEnd)
                                }
                                match4(bytes, subPos, 'V', 'P', '8', 'L') -> {
                                    frameImg = decodeSingleVp8lStandalone(bytes.copyOfRange(subStart, subEnd))
                                }
                            }
                            val nextSub = subPos + 8 + subSize + (subSize and 1)
                            if (nextSub <= subPos) break
                            subPos = nextSub
                        }
                        if (frameImg != null) {
                            if (subAlph != null) {
                                val alphaPlane = decodeAlphPlane(subAlph, frameImg.width, frameImg.height)
                                applyAlphaPlane(frameImg, alphaPlane)
                            }
                            val canvas = canvasBytes!!
                            compositeSubFrame(canvas, canvasBufW, canvasBufH, frameImg, fx, fy, noBlend)
                            val snap = ImageBuffer(canvasBufW, canvasBufH, PixelFormat.RGBA_8888, bytes = canvas.copyOf())
                            frames.add(ImageFrame(frames.size, snap, duration, fx, fy))
                            if (disposeBg) {
                                clearCanvasRect(canvas, canvasBufW, canvasBufH, fx, fy, fw, fh, bgArgb)
                            }
                        }
                    }
                }
            }
            val next = offset + 8 + chunkSize + (chunkSize and 1)
            if (next <= offset) break
            offset = next
        }

        if (frames.isNotEmpty()) {
            return AnimatedImage(
                width = max(canvasW, frames[0].buffer.width),
                height = max(canvasH, frames[0].buffer.height),
                frames = frames,
                loopCount = loopCount
            )
        }
        throw IllegalArgumentException("WebP container has no decodable image chunks")
    }

    private fun decodeSingleVp8lStandalone(vp8lChunkData: ByteArray): ImageBuffer {
        // Wrap single VP8L chunk as RIFF/WEBP and invoke LibWebpCodec without triggering nativeLibWebpDecodeHook
        val padded = vp8lChunkData.size + (vp8lChunkData.size and 1)
        val riffSize = 4 + 8 + padded
        val out = ByteArray(8 + riffSize)
        out[0] = 'R'.code.toByte(); out[1] = 'I'.code.toByte(); out[2] = 'F'.code.toByte(); out[3] = 'F'.code.toByte()
        writeU32LE(out, 4, riffSize)
        out[8] = 'W'.code.toByte(); out[9] = 'E'.code.toByte(); out[10] = 'B'.code.toByte(); out[11] = 'P'.code.toByte()
        out[12] = 'V'.code.toByte(); out[13] = 'P'.code.toByte(); out[14] = '8'.code.toByte(); out[15] = 'L'.code.toByte()
        writeU32LE(out, 16, vp8lChunkData.size)
        vp8lChunkData.copyInto(out, 20)
        insideHook = true
        return try {
            LibWebpCodec.decode(out)
        } finally {
            insideHook = false
        }
    }

    private fun decodeAlphPlane(alph: ByteArray, w: Int, h: Int): ByteArray {
        val total = w * h
        val alphaOut = ByteArray(total)
        if (alph.isEmpty()) {
            alphaOut.fill((-1).toByte())
            return alphaOut
        }
        val header = alph[0].toInt() and 0xFF
        val compressionMethod = header and 0x03
        val filterMethod = (header ushr 2) and 0x03

        val rawAlpha = if (compressionMethod == 1 && alph.size > 1) {
            // Lossless VP8L compressed 1-channel image storing green channel = alpha
            val vp8lPayload = ByteArray(5 + (alph.size - 1))
            vp8lPayload[0] = 0x2F.toByte()
            val hdr = ((w - 1) and 0x3FFF) or (((h - 1) and 0x3FFF) shl 14)
            writeU32LE(vp8lPayload, 1, hdr)
            alph.copyInto(vp8lPayload, 5, 1, alph.size)
            val decoded = decodeSingleVp8lStandalone(vp8lPayload).asRgba8888()
            ByteArray(total) { idx ->
                val p = idx * 4 + 1
                if (p < decoded.bytes.size) decoded.bytes[p] else (-1).toByte()
            }
        } else {
            ByteArray(total) { idx ->
                if (1 + idx < alph.size) alph[1 + idx] else (-1).toByte()
            }
        }

        for (y in 0 until h) {
            for (x in 0 until w) {
                val i = y * w + x
                val v = rawAlpha[i].toInt() and 0xFF
                val pred = when (filterMethod) {
                    1 -> if (x > 0) (alphaOut[i - 1].toInt() and 0xFF) else if (y > 0) (alphaOut[i - w].toInt() and 0xFF) else 0
                    2 -> if (y > 0) (alphaOut[i - w].toInt() and 0xFF) else if (x > 0) (alphaOut[i - 1].toInt() and 0xFF) else 0
                    3 -> {
                        val l = if (x > 0) (alphaOut[i - 1].toInt() and 0xFF) else 0
                        val t = if (y > 0) (alphaOut[i - w].toInt() and 0xFF) else 0
                        val tl = if (x > 0 && y > 0) (alphaOut[i - w - 1].toInt() and 0xFF) else 0
                        (l + t - tl).coerceIn(0, 255)
                    }
                    else -> 0
                }
                alphaOut[i] = ((v + pred) and 0xFF).toByte()
            }
        }
        return alphaOut
    }

    private fun applyAlphaPlane(buffer: ImageBuffer, alphaPlane: ByteArray) {
        val w = buffer.width
        val h = buffer.height
        val rgba = buffer.asRgba8888()
        val bytes = rgba.bytes
        val total = min(w * h, alphaPlane.size)
        for (i in 0 until total) {
            bytes[i * 4 + 3] = alphaPlane[i]
        }
        if (buffer.bytes.size == bytes.size) {
            bytes.copyInto(buffer.bytes)
        }
    }

    private fun compositeSubFrame(
        canvas: ByteArray,
        cw: Int,
        ch: Int,
        frame: ImageBuffer,
        fx: Int,
        fy: Int,
        noBlend: Boolean
    ) {
        val rgba = frame.asRgba8888()
        val src = rgba.bytes
        val fw = rgba.width
        val fh = rgba.height
        for (y in 0 until fh) {
            val cy = fy + y
            if (cy !in 0 until ch) continue
            for (x in 0 until fw) {
                val cx = fx + x
                if (cx !in 0 until cw) continue
                val sOff = (y * fw + x) * 4
                val dOff = (cy * cw + cx) * 4
                val sr = src[sOff].toInt() and 0xFF
                val sg = src[sOff + 1].toInt() and 0xFF
                val sb = src[sOff + 2].toInt() and 0xFF
                val sa = src[sOff + 3].toInt() and 0xFF
                if (noBlend || sa == 255) {
                    canvas[dOff] = sr.toByte()
                    canvas[dOff + 1] = sg.toByte()
                    canvas[dOff + 2] = sb.toByte()
                    canvas[dOff + 3] = sa.toByte()
                } else if (sa > 0) {
                    val dr = canvas[dOff].toInt() and 0xFF
                    val dg = canvas[dOff + 1].toInt() and 0xFF
                    val db = canvas[dOff + 2].toInt() and 0xFF
                    val da = canvas[dOff + 3].toInt() and 0xFF
                    val invA = 255 - sa
                    val outA = sa + (da * invA + 127) / 255
                    if (outA > 0) {
                        canvas[dOff] = ((sr * sa + dr * da * invA / 255) / outA).coerceIn(0, 255).toByte()
                        canvas[dOff + 1] = ((sg * sa + dg * da * invA / 255) / outA).coerceIn(0, 255).toByte()
                        canvas[dOff + 2] = ((sb * sa + db * da * invA / 255) / outA).coerceIn(0, 255).toByte()
                        canvas[dOff + 3] = outA.coerceIn(0, 255).toByte()
                    }
                }
            }
        }
    }

    private fun clearCanvasRect(canvas: ByteArray, cw: Int, ch: Int, rx: Int, ry: Int, rw: Int, rh: Int, bgArgb: Int) {
        val r = ((bgArgb ushr 16) and 0xFF).toByte()
        val g = ((bgArgb ushr 8) and 0xFF).toByte()
        val b = (bgArgb and 0xFF).toByte()
        val a = ((bgArgb ushr 24) and 0xFF).toByte()
        val yEnd = min(ch, ry + rh)
        val xEnd = min(cw, rx + rw)
        for (cy in max(0, ry) until yEnd) {
            for (cx in max(0, rx) until xEnd) {
                val off = (cy * cw + cx) * 4
                canvas[off] = r
                canvas[off + 1] = g
                canvas[off + 2] = b
                canvas[off + 3] = a
            }
        }
    }

    private fun decodeVp8Bitstream(bytes: ByteArray, start: Int, end: Int): ImageBuffer {
        if (end - start < 10) {
            throw IllegalArgumentException("Truncated VP8 bitstream")
        }
        val tag = u24LE(bytes, start)
        val frameType = tag and 0x01
        if (frameType != 0) {
            throw IllegalArgumentException("WebP VP8 stream must begin with a keyframe")
        }
        val firstPartSize = (tag ushr 5) and 0x7FFFF
        // Check VP8 keyframe start code: 0x9D 0x01 0x2A
        if ((bytes[start + 3].toInt() and 0xFF) != 0x9D ||
            (bytes[start + 4].toInt() and 0xFF) != 0x01 ||
            (bytes[start + 5].toInt() and 0xFF) != 0x2A
        ) {
            throw IllegalArgumentException("Invalid VP8 keyframe sync code")
        }
        val width = u16LE(bytes, start + 6) and 0x3FFF
        val height = u16LE(bytes, start + 8) and 0x3FFF
        if (width <= 0 || height <= 0) {
            throw IllegalArgumentException("Invalid VP8 dimensions: ${width}x${height}")
        }

        val part0Start = start + 10
        val part0End = min(end, part0Start + firstPartSize)
        val p0 = Vp8BoolDecoder(bytes, part0Start, part0End)

        // Color space & clamping (Section 9.2)
        p0.readLiteral(1) // colorSpace
        p0.readLiteral(1) // clampingType

        // Segmentation (Section 9.3)
        val segEnabled = p0.readBit()
        var segUpdateMap = false
        var segAbsDelta = false
        val segQ = IntArray(4)
        val segLf = IntArray(4)
        val segMapProbs = IntArray(3) { 255 }
        if (segEnabled) {
            segUpdateMap = p0.readBit()
            val updateData = p0.readBit()
            if (updateData) {
                segAbsDelta = p0.readBit()
                for (i in 0 until 4) {
                    if (p0.readBit()) {
                        val mag = p0.readLiteral(7)
                        segQ[i] = if (p0.readBit()) -mag else mag
                    }
                }
                for (i in 0 until 4) {
                    if (p0.readBit()) {
                        val mag = p0.readLiteral(6)
                        segLf[i] = if (p0.readBit()) -mag else mag
                    }
                }
            }
            if (segUpdateMap) {
                for (i in 0 until 3) {
                    if (p0.readBit()) {
                        segMapProbs[i] = p0.readLiteral(8)
                    }
                }
            }
        }

        // Loop filter header (Section 9.4)
        val filterType = p0.readBit() // false = normal, true = simple
        val loopFilterLevel = p0.readLiteral(6)
        val sharpnessLevel = p0.readLiteral(3)
        val lfDeltaEnabled = p0.readBit()
        val refLfDeltas = IntArray(4)
        val modeLfDeltas = IntArray(4)
        if (lfDeltaEnabled) {
            if (p0.readBit()) { // mode_ref_lf_delta_update
                for (i in 0 until 4) if (p0.readBit()) refLfDeltas[i] = readSignedLiteral(p0, 6)
                for (i in 0 until 4) if (p0.readBit()) modeLfDeltas[i] = readSignedLiteral(p0, 6)
            }
        }

        // Token partitions (Section 9.5)
        val log2NbrPartitions = p0.readLiteral(2)
        val numPartitions = 1 shl log2NbrPartitions
        var tokenDataStart = part0End
        val partitionLengths = IntArray(numPartitions)
        if (numPartitions > 1) {
            val sizeBytesEnd = tokenDataStart + (numPartitions - 1) * 3
            var sumLen = 0
            for (i in 0 until numPartitions - 1) {
                val len = if (tokenDataStart + 3 <= end) u24LE(bytes, tokenDataStart) else 0
                partitionLengths[i] = len
                sumLen += len
                tokenDataStart += 3
            }
            partitionLengths[numPartitions - 1] = max(0, end - tokenDataStart - sumLen)
        } else {
            partitionLengths[0] = max(0, end - tokenDataStart)
        }
        val tokenDecoders = Array(numPartitions) { idx ->
            var pStart = tokenDataStart
            for (j in 0 until idx) pStart += partitionLengths[j]
            val pEnd = min(end, pStart + partitionLengths[idx])
            Vp8BoolDecoder(bytes, min(pStart, end), pEnd)
        }

        // Dequantization indices (Section 9.6)
        val baseYAcQi = p0.readLiteral(7)
        val yDcDelta = if (p0.readBit()) readSignedLiteral(p0, 4) else 0
        val y2DcDelta = if (p0.readBit()) readSignedLiteral(p0, 4) else 0
        val y2AcDelta = if (p0.readBit()) readSignedLiteral(p0, 4) else 0
        val uvDcDelta = if (p0.readBit()) readSignedLiteral(p0, 4) else 0
        val uvAcDelta = if (p0.readBit()) readSignedLiteral(p0, 4) else 0

        val segY1DcQ = IntArray(4)
        val segY1AcQ = IntArray(4)
        val segY2DcQ = IntArray(4)
        val segY2AcQ = IntArray(4)
        val segUvDcQ = IntArray(4)
        val segUvAcQ = IntArray(4)
        for (s in 0 until 4) {
            val qi = if (segEnabled) {
                (if (segAbsDelta) segQ[s] else baseYAcQi + segQ[s]).coerceIn(0, 127)
            } else {
                baseYAcQi.coerceIn(0, 127)
            }
            segY1DcQ[s] = VP8_DC_QLOOKUP[(qi + yDcDelta).coerceIn(0, 127)]
            segY1AcQ[s] = VP8_AC_QLOOKUP[qi]
            segY2DcQ[s] = VP8_DC_QLOOKUP[(qi + y2DcDelta).coerceIn(0, 127)] * 2
            segY2AcQ[s] = max(8, (VP8_AC_QLOOKUP[(qi + y2AcDelta).coerceIn(0, 127)] * 155) / 100)
            segUvDcQ[s] = min(132, VP8_DC_QLOOKUP[(qi + uvDcDelta).coerceIn(0, 127)])
            segUvAcQ[s] = VP8_AC_QLOOKUP[(qi + uvAcDelta).coerceIn(0, 127)]
        }

        // Golden / Altref refresh flags
        p0.readBit()

        // Clone default coef probs and apply frame header updates (Section 9.9 & 13.4)
        val coefProbs = Array(4) { t ->
            Array(8) { b ->
                Array(3) { c ->
                    VP8_DEFAULT_COEF_PROBS[t][b][c].copyOf()
                }
            }
        }
        for (t in 0 until 4) {
            for (b in 0 until 8) {
                for (c in 0 until 3) {
                    for (p in 0 until 11) {
                        if (p0.readBool(VP8_COEF_UPDATE_PROBS[t][b][c][p]) != 0) {
                            coefProbs[t][b][c][p] = p0.readLiteral(8)
                        }
                    }
                }
            }
        }

        val mbNoSkipCoeff = p0.readBit()
        val probSkipFalse = if (mbNoSkipCoeff) p0.readLiteral(8) else 0

        val mbCols = (width + 15) ushr 4
        val mbRows = (height + 15) ushr 4
        val yStride = mbCols * 16 + 32
        val uvStride = mbCols * 8 + 16
        val yPlane = IntArray(yStride * (mbRows * 16 + 16)) { 128 }
        val uPlane = IntArray(uvStride * (mbRows * 8 + 8)) { 128 }
        val vPlane = IntArray(uvStride * (mbRows * 8 + 8)) { 128 }
        // Border init: above row = 127, left col = 129 per RFC 6386 Section 12
        for (x in 0 until yStride) yPlane[x] = 127
        for (x in 0 until uvStride) { uPlane[x] = 127; vPlane[x] = 127 }

        // Context state across macroblocks for coefficient nonzero flags & B_PRED modes
        val topSubModes = IntArray(mbCols * 4) { B_DC_PRED }
        val topYNonZero = IntArray(mbCols * 4)
        val topUNonZero = IntArray(mbCols * 2)
        val topVNonZero = IntArray(mbCols * 2)
        val topY2NonZero = IntArray(mbCols)

        val mbLfLevels = IntArray(mbCols * mbRows)
        val mbSkipInner = BooleanArray(mbCols * mbRows)
        var anyLoopFilter = false

        val subBlockModes = IntArray(16)
        val coeffs = IntArray(16)
        val y2Coeffs = IntArray(16)
        val y2DcOut = IntArray(16)

        for (mby in 0 until mbRows) {
            val td = tokenDecoders[mby and (numPartitions - 1)]
            val leftSubModes = IntArray(4) { B_DC_PRED }
            val leftYNonZero = IntArray(4)
            val leftUNonZero = IntArray(2)
            val leftVNonZero = IntArray(2)
            var leftY2NonZero = 0

            val yBaseRow = 1 + mby * 16
            val uvBaseRow = 1 + mby * 8
            if (mby > 0) {
                val aboveRightEdgeVal = yPlane[(yBaseRow - 1) * yStride + mbCols * 16]
                val aboveRightEdgeStart = (yBaseRow - 1) * yStride + 1 + mbCols * 16
                for (k in 0 until 4) yPlane[aboveRightEdgeStart + k] = aboveRightEdgeVal
            }
            for (yOff in 0 until 16) yPlane[(yBaseRow + yOff) * yStride] = 129
            for (uvOff in 0 until 8) {
                uPlane[(uvBaseRow + uvOff) * uvStride] = 129
                vPlane[(uvBaseRow + uvOff) * uvStride] = 129
            }

            for (mbx in 0 until mbCols) {
                val segId = if (segEnabled && segUpdateMap) {
                    p0.readTree(SEGMENT_TREE, segMapProbs)
                } else {
                    0
                }
                val skipCoeff = if (mbNoSkipCoeff) (p0.readBool(probSkipFalse) != 0) else false
                val yMode = p0.readTree(KF_YMODE_TREE, VP8_KF_YMODE_PROBS)
                if (yMode == B_PRED) {
                    for (sbY in 0 until 4) {
                        for (sbX in 0 until 4) {
                            val idx = sbY * 4 + sbX
                            val above = if (sbY == 0) topSubModes[mbx * 4 + sbX] else subBlockModes[(sbY - 1) * 4 + sbX]
                            val left = if (sbX == 0) leftSubModes[sbY] else subBlockModes[idx - 1]
                            val m = p0.readTree(BMODE_TREE, VP8_KF_BMODE_PROB[above][left])
                            subBlockModes[idx] = m
                        }
                    }
                    for (sbX in 0 until 4) topSubModes[mbx * 4 + sbX] = subBlockModes[12 + sbX]
                    for (sbY in 0 until 4) leftSubModes[sbY] = subBlockModes[sbY * 4 + 3]
                } else {
                    val mappedSub = when (yMode) {
                        DC_PRED -> B_DC_PRED
                        V_PRED -> B_VE_PRED
                        H_PRED -> B_HE_PRED
                        else -> B_TM_PRED
                    }
                    for (sbX in 0 until 4) topSubModes[mbx * 4 + sbX] = mappedSub
                    for (sbY in 0 until 4) leftSubModes[sbY] = mappedSub
                }
                val uvMode = p0.readTree(UV_MODE_TREE, VP8_KF_UV_MODE_PROBS)

                var lf = if (segEnabled) {
                    if (segAbsDelta) segLf[segId] else loopFilterLevel + segLf[segId]
                } else {
                    loopFilterLevel
                }
                lf = lf.coerceIn(0, 63)
                if (lfDeltaEnabled) {
                    lf += refLfDeltas[0]
                    if (yMode == B_PRED) lf += modeLfDeltas[0]
                    lf = lf.coerceIn(0, 63)
                }
                val mbIndex = mby * mbCols + mbx
                mbLfLevels[mbIndex] = lf
                mbSkipInner[mbIndex] = skipCoeff && yMode != B_PRED
                if (lf > 0) anyLoopFilter = true

                val yBaseCol = 1 + mbx * 16
                val uvBaseCol = 1 + mbx * 8

                // Chroma 8x8 prediction
                predict8x8(uPlane, uvStride, uvBaseCol, uvBaseRow, mbx, mby, uvMode)
                predict8x8(vPlane, uvStride, uvBaseCol, uvBaseRow, mbx, mby, uvMode)

                if (yMode != B_PRED) {
                    predict16x16(yPlane, yStride, yBaseCol, yBaseRow, mbx, mby, yMode)
                }

                // Decode tokens & add residuals
                if (!skipCoeff) {
                    val y1DcQ = segY1DcQ[segId]
                    val y1AcQ = segY1AcQ[segId]
                    val y2DcQ = segY2DcQ[segId]
                    val y2AcQ = segY2AcQ[segId]
                    val uvDcQ = segUvDcQ[segId]
                    val uvAcQ = segUvAcQ[segId]

                    val hasY2 = yMode != B_PRED
                    if (hasY2) {
                        y2Coeffs.fill(0)
                        val nzY2 = decodeTokenBlock(
                            td = td,
                            probs = coefProbs[1],
                            startCoeff = 0,
                            initCtx = leftY2NonZero + topY2NonZero[mbx],
                            dcQ = y2DcQ,
                            acQ = y2AcQ,
                            out = y2Coeffs
                        )
                        leftY2NonZero = nzY2
                        topY2NonZero[mbx] = nzY2
                        iwht4x4(y2Coeffs, y2DcOut)
                    } else {
                        y2DcOut.fill(0)
                    }

                    val yType = if (yMode == B_PRED) 3 else 0
                    val yStartIdx = if (yMode == B_PRED) 0 else 1
                    for (sbY in 0 until 4) {
                        for (sbX in 0 until 4) {
                            val sbIdx = sbY * 4 + sbX
                            if (yMode == B_PRED) {
                                val aboveRightOff = if (sbX == 3 && sbY > 0) {
                                    (yBaseRow - 1) * yStride + yBaseCol + 16
                                } else {
                                    (yBaseRow + sbY * 4 - 1) * yStride + yBaseCol + sbX * 4 + 4
                                }
                                predict4x4(
                                    plane = yPlane,
                                    stride = yStride,
                                    bx = yBaseCol + sbX * 4,
                                    by = yBaseRow + sbY * 4,
                                    aboveRightOff = aboveRightOff,
                                    mode = subBlockModes[sbIdx]
                                )
                            }
                            coeffs.fill(0)
                            val ctx = leftYNonZero[sbY] + topYNonZero[mbx * 4 + sbX]
                            val nz = decodeTokenBlock(
                                td = td,
                                probs = coefProbs[yType],
                                startCoeff = yStartIdx,
                                initCtx = ctx,
                                dcQ = y1DcQ,
                                acQ = y1AcQ,
                                out = coeffs
                            )
                            leftYNonZero[sbY] = nz
                            topYNonZero[mbx * 4 + sbX] = nz
                            if (yMode != B_PRED) {
                                coeffs[0] = y2DcOut[sbIdx]
                            }
                            if (nz != 0 || coeffs[0] != 0) {
                                idct4x4Add(coeffs, yPlane, yStride, yBaseCol + sbX * 4, yBaseRow + sbY * 4)
                            }
                        }
                    }

                    // U 4x4 blocks
                    for (sbY in 0 until 2) {
                        for (sbX in 0 until 2) {
                            coeffs.fill(0)
                            val ctx = leftUNonZero[sbY] + topUNonZero[mbx * 2 + sbX]
                            val nz = decodeTokenBlock(td, coefProbs[2], 0, ctx, uvDcQ, uvAcQ, coeffs)
                            leftUNonZero[sbY] = nz
                            topUNonZero[mbx * 2 + sbX] = nz
                            if (nz != 0) {
                                idct4x4Add(coeffs, uPlane, uvStride, uvBaseCol + sbX * 4, uvBaseRow + sbY * 4)
                            }
                        }
                    }
                    // V 4x4 blocks
                    for (sbY in 0 until 2) {
                        for (sbX in 0 until 2) {
                            coeffs.fill(0)
                            val ctx = leftVNonZero[sbY] + topVNonZero[mbx * 2 + sbX]
                            val nz = decodeTokenBlock(td, coefProbs[2], 0, ctx, uvDcQ, uvAcQ, coeffs)
                            leftVNonZero[sbY] = nz
                            topVNonZero[mbx * 2 + sbX] = nz
                            if (nz != 0) {
                                idct4x4Add(coeffs, vPlane, uvStride, uvBaseCol + sbX * 4, uvBaseRow + sbY * 4)
                            }
                        }
                    }
                } else {
                    if (yMode != B_PRED) {
                        leftY2NonZero = 0
                        topY2NonZero[mbx] = 0
                    } else {
                        for (sbY in 0 until 4) {
                            for (sbX in 0 until 4) {
                                val aboveRightOff = if (sbX == 3 && sbY > 0) {
                                    (yBaseRow - 1) * yStride + yBaseCol + 16
                                } else {
                                    (yBaseRow + sbY * 4 - 1) * yStride + yBaseCol + sbX * 4 + 4
                                }
                                predict4x4(
                                    plane = yPlane,
                                    stride = yStride,
                                    bx = yBaseCol + sbX * 4,
                                    by = yBaseRow + sbY * 4,
                                    aboveRightOff = aboveRightOff,
                                    mode = subBlockModes[sbY * 4 + sbX]
                                )
                            }
                        }
                    }
                    for (i in 0 until 4) {
                        leftYNonZero[i] = 0
                        topYNonZero[mbx * 4 + i] = 0
                    }
                    for (i in 0 until 2) {
                        leftUNonZero[i] = 0; topUNonZero[mbx * 2 + i] = 0
                        leftVNonZero[i] = 0; topVNonZero[mbx * 2 + i] = 0
                    }
                }
            }
        }

        if (anyLoopFilter) {
            applyLoopFilter(
                yPlane = yPlane,
                uPlane = uPlane,
                vPlane = vPlane,
                yStride = yStride,
                uvStride = uvStride,
                mbCols = mbCols,
                mbRows = mbRows,
                mbLfLevels = mbLfLevels,
                mbSkipInner = mbSkipInner,
                sharpness = sharpnessLevel,
                simpleFilter = filterType
            )
        }

        // Convert YUV 4:2:0 -> RGBA8888
        val outBytes = ByteArray(width * height * 4)
        for (y in 0 until height) {
            val yRowOff = (1 + y) * yStride + 1
            val uvRowOff = (1 + (y ushr 1)) * uvStride + 1
            for (x in 0 until width) {
                val luma = yPlane[yRowOff + x]
                val cb = uPlane[uvRowOff + (x ushr 1)]
                val cr = vPlane[uvRowOff + (x ushr 1)]
                // Standard BT.601 YCbCr -> RGB integer approximation (matches libwebp/RFC 6386)
                val c = luma - 16
                val d = cb - 128
                val e = cr - 128
                val r = ((298 * c + 409 * e + 128) shr 8).coerceIn(0, 255)
                val g = ((298 * c - 100 * d - 208 * e + 128) shr 8).coerceIn(0, 255)
                val b = ((298 * c + 516 * d + 128) shr 8).coerceIn(0, 255)
                val dst = (y * width + x) * 4
                outBytes[dst] = r.toByte()
                outBytes[dst + 1] = g.toByte()
                outBytes[dst + 2] = b.toByte()
                outBytes[dst + 3] = (-1).toByte()
            }
        }
        return ImageBuffer(width, height, PixelFormat.RGBA_8888, bytes = outBytes)
    }

    private fun decodeTokenBlock(
        td: Vp8BoolDecoder,
        probs: Array<Array<IntArray>>,
        startCoeff: Int,
        initCtx: Int,
        dcQ: Int,
        acQ: Int,
        out: IntArray
    ): Int {
        var i = startCoeff
        var ctx = initCtx.coerceIn(0, 2)
        var anyNonZero = 0
        var nodeStart = 0
        while (i < 16) {
            val band = VP8_COEF_BANDS[i]
            val pArr = probs[band][ctx]
            var idx = nodeStart
            var tok: Int
            while (true) {
                val bit = td.readBool(pArr[idx shr 1])
                val next = COEFF_TREE[idx + bit]
                if (next <= 0) {
                    tok = -next
                    break
                }
                idx = next
            }
            if (tok == DCT_EOB) break
            if (tok == DCT_0) {
                ctx = 0
                nodeStart = 2 // Skip DCT_EOB check after zero token (RFC 6386 Section 13.2)
                i++
                continue
            }
            val mag = when (tok) {
                DCT_1 -> 1
                DCT_2 -> 2
                DCT_3 -> 3
                DCT_4 -> 4
                DCT_CAT1 -> 5 + td.readBool(159)
                DCT_CAT2 -> 7 + readCatExtra(td, P_CAT2)
                DCT_CAT3 -> 11 + readCatExtra(td, P_CAT3)
                DCT_CAT4 -> 19 + readCatExtra(td, P_CAT4)
                DCT_CAT5 -> 35 + readCatExtra(td, P_CAT5)
                DCT_CAT6 -> 67 + readCatExtra(td, P_CAT6)
                else -> 0
            }
            val signed = if (td.readBit()) -mag else mag
            val pos = ZIGZAG[i]
            val q = if (i == 0) dcQ else acQ
            out[pos] = signed * q
            anyNonZero = 1
            ctx = if (mag == 1) 1 else 2
            nodeStart = 0
            i++
        }
        return anyNonZero
    }

    private fun readCatExtra(td: Vp8BoolDecoder, probs: IntArray): Int {
        var v = 0
        for (p in probs) {
            v = (v shl 1) or td.readBool(p)
        }
        return v
    }

    private fun iwht4x4(input: IntArray, output: IntArray) {
        val tmp = IntArray(16)
        for (i in 0 until 4) {
            val a1 = input[i] + input[12 + i]
            val b1 = input[4 + i] + input[8 + i]
            val c1 = input[4 + i] - input[8 + i]
            val d1 = input[i] - input[12 + i]
            tmp[i] = a1 + b1
            tmp[4 + i] = c1 + d1
            tmp[8 + i] = a1 - b1
            tmp[12 + i] = d1 - c1
        }
        for (i in 0 until 4) {
            val r = i * 4
            val a1 = tmp[r] + tmp[r + 3]
            val b1 = tmp[r + 1] + tmp[r + 2]
            val c1 = tmp[r + 1] - tmp[r + 2]
            val d1 = tmp[r] - tmp[r + 3]
            val a2 = a1 + b1
            val b2 = c1 + d1
            val c2 = a1 - b1
            val d2 = d1 - c1
            output[r] = (a2 + 3) shr 3
            output[r + 1] = (b2 + 3) shr 3
            output[r + 2] = (c2 + 3) shr 3
            output[r + 3] = (d2 + 3) shr 3
        }
    }

    private fun idct4x4Add(coeffs: IntArray, plane: IntArray, stride: Int, bx: Int, by: Int) {
        val c1 = 20091
        val c2 = 35468
        val tmp = IntArray(16)
        for (i in 0 until 4) {
            val a1 = coeffs[i] + coeffs[8 + i]
            val b1 = coeffs[i] - coeffs[8 + i]
            val t1 = (coeffs[4 + i] * c2) shr 16
            val t2 = coeffs[12 + i] + ((coeffs[12 + i] * c1) shr 16)
            val c1v = t1 - t2
            val t3 = coeffs[4 + i] + ((coeffs[4 + i] * c1) shr 16)
            val t4 = (coeffs[12 + i] * c2) shr 16
            val d1 = t3 + t4
            tmp[i] = a1 + d1
            tmp[4 + i] = b1 + c1v
            tmp[8 + i] = b1 - c1v
            tmp[12 + i] = a1 - d1
        }
        for (y in 0 until 4) {
            val r = y * 4
            val a1 = tmp[r] + tmp[r + 2]
            val b1 = tmp[r] - tmp[r + 2]
            val t1 = (tmp[r + 1] * c2) shr 16
            val t2 = tmp[r + 3] + ((tmp[r + 3] * c1) shr 16)
            val c1v = t1 - t2
            val t3 = tmp[r + 1] + ((tmp[r + 1] * c1) shr 16)
            val t4 = (tmp[r + 3] * c2) shr 16
            val d1 = t3 + t4
            val pOff = (by + y) * stride + bx
            plane[pOff] = (plane[pOff] + ((a1 + d1 + 4) shr 3)).coerceIn(0, 255)
            plane[pOff + 1] = (plane[pOff + 1] + ((b1 + c1v + 4) shr 3)).coerceIn(0, 255)
            plane[pOff + 2] = (plane[pOff + 2] + ((b1 - c1v + 4) shr 3)).coerceIn(0, 255)
            plane[pOff + 3] = (plane[pOff + 3] + ((a1 - d1 + 4) shr 3)).coerceIn(0, 255)
        }
    }

    private fun predict16x16(plane: IntArray, stride: Int, bx: Int, by: Int, mbx: Int, mby: Int, mode: Int) {
        when (mode) {
            V_PRED -> {
                val aboveOff = (by - 1) * stride + bx
                for (y in 0 until 16) {
                    val dst = (by + y) * stride + bx
                    for (x in 0 until 16) plane[dst + x] = plane[aboveOff + x]
                }
            }
            H_PRED -> {
                for (y in 0 until 16) {
                    val dst = (by + y) * stride + bx
                    val l = plane[dst - 1]
                    for (x in 0 until 16) plane[dst + x] = l
                }
            }
            TM_PRED -> {
                val aboveOff = (by - 1) * stride + bx
                val tl = plane[aboveOff - 1]
                for (y in 0 until 16) {
                    val dst = (by + y) * stride + bx
                    val l = plane[dst - 1]
                    for (x in 0 until 16) {
                        plane[dst + x] = (l + plane[aboveOff + x] - tl).coerceIn(0, 255)
                    }
                }
            }
            else -> {
                // DC_PRED
                var sum = 0
                var sh = 0
                if (mby > 0) {
                    val aboveOff = (by - 1) * stride + bx
                    for (x in 0 until 16) sum += plane[aboveOff + x]
                    sh += 4
                }
                if (mbx > 0) {
                    for (y in 0 until 16) sum += plane[(by + y) * stride + bx - 1]
                    sh += 4
                }
                val dc = when {
                    mby > 0 && mbx > 0 -> (sum + 16) shr 5
                    mby > 0 || mbx > 0 -> (sum + 8) shr 4
                    else -> 128
                }
                for (y in 0 until 16) {
                    val dst = (by + y) * stride + bx
                    for (x in 0 until 16) plane[dst + x] = dc
                }
            }
        }
    }

    private fun predict8x8(plane: IntArray, stride: Int, bx: Int, by: Int, mbx: Int, mby: Int, mode: Int) {
        when (mode) {
            V_PRED -> {
                val aboveOff = (by - 1) * stride + bx
                for (y in 0 until 8) {
                    val dst = (by + y) * stride + bx
                    for (x in 0 until 8) plane[dst + x] = plane[aboveOff + x]
                }
            }
            H_PRED -> {
                for (y in 0 until 8) {
                    val dst = (by + y) * stride + bx
                    val l = plane[dst - 1]
                    for (x in 0 until 8) plane[dst + x] = l
                }
            }
            TM_PRED -> {
                val aboveOff = (by - 1) * stride + bx
                val tl = plane[aboveOff - 1]
                for (y in 0 until 8) {
                    val dst = (by + y) * stride + bx
                    val l = plane[dst - 1]
                    for (x in 0 until 8) {
                        plane[dst + x] = (l + plane[aboveOff + x] - tl).coerceIn(0, 255)
                    }
                }
            }
            else -> {
                var sum = 0
                if (mby > 0) {
                    val aboveOff = (by - 1) * stride + bx
                    for (x in 0 until 8) sum += plane[aboveOff + x]
                }
                if (mbx > 0) {
                    for (y in 0 until 8) sum += plane[(by + y) * stride + bx - 1]
                }
                val dc = when {
                    mby > 0 && mbx > 0 -> (sum + 8) shr 4
                    mby > 0 || mbx > 0 -> (sum + 4) shr 3
                    else -> 128
                }
                for (y in 0 until 8) {
                    val dst = (by + y) * stride + bx
                    for (x in 0 until 8) plane[dst + x] = dc
                }
            }
        }
    }

    private fun predict4x4(plane: IntArray, stride: Int, bx: Int, by: Int, aboveRightOff: Int, mode: Int) {
        val above = (by - 1) * stride + bx
        val a0 = plane[above]; val a1 = plane[above + 1]; val a2 = plane[above + 2]; val a3 = plane[above + 3]
        val a4 = plane[aboveRightOff]; val a5 = plane[aboveRightOff + 1]; val a6 = plane[aboveRightOff + 2]; val a7 = plane[aboveRightOff + 3]
        val tl = plane[above - 1]
        val l0 = plane[by * stride + bx - 1]
        val l1 = plane[(by + 1) * stride + bx - 1]
        val l2 = plane[(by + 2) * stride + bx - 1]
        val l3 = plane[(by + 3) * stride + bx - 1]

        fun avg2(a: Int, b: Int) = (a + b + 1) shr 1
        fun avg3(a: Int, b: Int, c: Int) = (a + 2 * b + c + 2) shr 2

        val p0 = by * stride + bx
        val p1 = p0 + stride
        val p2 = p1 + stride
        val p3 = p2 + stride

        when (mode) {
            B_DC_PRED -> {
                val dc = (a0 + a1 + a2 + a3 + l0 + l1 + l2 + l3 + 4) shr 3
                for (x in 0 until 4) { plane[p0 + x] = dc; plane[p1 + x] = dc; plane[p2 + x] = dc; plane[p3 + x] = dc }
            }
            B_TM_PRED -> {
                val rows = intArrayOf(l0, l1, l2, l3)
                val cols = intArrayOf(a0, a1, a2, a3)
                for (y in 0 until 4) {
                    val dst = (by + y) * stride + bx
                    for (x in 0 until 4) plane[dst + x] = (rows[y] + cols[x] - tl).coerceIn(0, 255)
                }
            }
            B_VE_PRED -> {
                val v0 = avg3(tl, a0, a1); val v1 = avg3(a0, a1, a2); val v2 = avg3(a1, a2, a3); val v3 = avg3(a2, a3, a4)
                for (r in intArrayOf(p0, p1, p2, p3)) {
                    plane[r] = v0; plane[r + 1] = v1; plane[r + 2] = v2; plane[r + 3] = v3
                }
            }
            B_HE_PRED -> {
                val h0 = avg3(tl, l0, l1); val h1 = avg3(l0, l1, l2); val h2 = avg3(l1, l2, l3); val h3 = avg3(l2, l3, l3)
                for (x in 0 until 4) {
                    plane[p0 + x] = h0; plane[p1 + x] = h1; plane[p2 + x] = h2; plane[p3 + x] = h3
                }
            }
            B_LD_PRED -> {
                plane[p0] = avg3(a0, a1, a2)
                plane[p0 + 1] = avg3(a1, a2, a3); plane[p1] = plane[p0 + 1]
                plane[p0 + 2] = avg3(a2, a3, a4); plane[p1 + 1] = plane[p0 + 2]; plane[p2] = plane[p0 + 2]
                plane[p0 + 3] = avg3(a3, a4, a5); plane[p1 + 2] = plane[p0 + 3]; plane[p2 + 1] = plane[p0 + 3]; plane[p3] = plane[p0 + 3]
                plane[p1 + 3] = avg3(a4, a5, a6); plane[p2 + 2] = plane[p1 + 3]; plane[p3 + 1] = plane[p1 + 3]
                plane[p2 + 3] = avg3(a5, a6, a7); plane[p3 + 2] = plane[p2 + 3]
                plane[p3 + 3] = avg3(a6, a7, a7)
            }
            B_RD_PRED -> {
                plane[p3] = avg3(l1, l2, l3)
                plane[p2] = avg3(l0, l1, l2); plane[p3 + 1] = plane[p2]
                plane[p1] = avg3(tl, l0, l1); plane[p2 + 1] = plane[p1]; plane[p3 + 2] = plane[p1]
                plane[p0] = avg3(l0, tl, a0); plane[p1 + 1] = plane[p0]; plane[p2 + 2] = plane[p0]; plane[p3 + 3] = plane[p0]
                plane[p0 + 1] = avg3(tl, a0, a1); plane[p1 + 2] = plane[p0 + 1]; plane[p2 + 3] = plane[p0 + 1]
                plane[p0 + 2] = avg3(a0, a1, a2); plane[p1 + 3] = plane[p0 + 2]
                plane[p0 + 3] = avg3(a1, a2, a3)
            }
            B_VR_PRED -> {
                plane[p0] = avg2(tl, a0); plane[p2 + 1] = plane[p0]
                plane[p0 + 1] = avg2(a0, a1); plane[p2 + 2] = plane[p0 + 1]
                plane[p0 + 2] = avg2(a1, a2); plane[p2 + 3] = plane[p0 + 2]
                plane[p0 + 3] = avg2(a2, a3)
                plane[p1] = avg3(l0, tl, a0); plane[p3 + 1] = plane[p1]
                plane[p1 + 1] = avg3(tl, a0, a1); plane[p3 + 2] = plane[p1 + 1]
                plane[p1 + 2] = avg3(a0, a1, a2); plane[p3 + 3] = plane[p1 + 2]
                plane[p1 + 3] = avg3(a1, a2, a3)
                plane[p2] = avg3(l1, l0, tl)
                plane[p3] = avg3(l2, l1, l0)
            }
            B_VL_PRED -> {
                plane[p0] = avg2(a0, a1)
                plane[p0 + 1] = avg2(a1, a2); plane[p2] = plane[p0 + 1]
                plane[p0 + 2] = avg2(a2, a3); plane[p2 + 1] = plane[p0 + 2]
                plane[p0 + 3] = avg2(a3, a4); plane[p2 + 2] = plane[p0 + 3]
                plane[p1] = avg3(a0, a1, a2)
                plane[p1 + 1] = avg3(a1, a2, a3); plane[p3] = plane[p1 + 1]
                plane[p1 + 2] = avg3(a2, a3, a4); plane[p3 + 1] = plane[p1 + 2]
                plane[p1 + 3] = avg3(a3, a4, a5); plane[p3 + 2] = plane[p1 + 3]
                plane[p2 + 3] = avg3(a4, a5, a6)
                plane[p3 + 3] = avg3(a5, a6, a7)
            }
            B_HD_PRED -> {
                plane[p0] = avg2(l0, tl); plane[p1 + 2] = plane[p0]
                plane[p0 + 1] = avg3(l0, tl, a0); plane[p1 + 3] = plane[p0 + 1]
                plane[p0 + 2] = avg3(tl, a0, a1)
                plane[p0 + 3] = avg3(a0, a1, a2)
                plane[p1] = avg2(l1, l0); plane[p2 + 2] = plane[p1]
                plane[p1 + 1] = avg3(tl, l0, l1); plane[p2 + 3] = plane[p1 + 1]
                plane[p2] = avg2(l2, l1); plane[p3 + 2] = plane[p2]
                plane[p2 + 1] = avg3(l0, l1, l2); plane[p3 + 3] = plane[p2 + 1]
                plane[p3] = avg2(l3, l2)
                plane[p3 + 1] = avg3(l1, l2, l3)
            }
            else -> {
                // B_HU_PRED
                plane[p0] = avg2(l0, l1)
                plane[p0 + 1] = avg3(l0, l1, l2)
                plane[p0 + 2] = avg2(l1, l2); plane[p1] = plane[p0 + 2]
                plane[p0 + 3] = avg3(l1, l2, l3); plane[p1 + 1] = plane[p0 + 3]
                plane[p1 + 2] = avg2(l2, l3); plane[p2] = plane[p1 + 2]
                plane[p1 + 3] = avg3(l2, l3, l3); plane[p2 + 1] = plane[p1 + 3]
                plane[p2 + 2] = l3; plane[p2 + 3] = l3
                plane[p3] = l3; plane[p3 + 1] = l3; plane[p3 + 2] = l3; plane[p3 + 3] = l3
            }
        }
    }

    private fun clipS8(v: Int): Int = v.coerceIn(-128, 127)

    private fun clipU8(v: Int): Int = v.coerceIn(0, 255)

    private fun applyLoopFilter(
        yPlane: IntArray,
        uPlane: IntArray,
        vPlane: IntArray,
        yStride: Int,
        uvStride: Int,
        mbCols: Int,
        mbRows: Int,
        mbLfLevels: IntArray,
        mbSkipInner: BooleanArray,
        sharpness: Int,
        simpleFilter: Boolean
    ) {
        fun interiorLimit(level: Int): Int {
            var il = level
            if (sharpness > 0) {
                il = il shr (if (sharpness > 4) 2 else 1)
                if (il > 9 - sharpness) il = 9 - sharpness
            }
            return if (il < 1) 1 else il
        }

        fun filterEdge(
            plane: IntArray,
            base: Int,
            step: Int,
            orthoStride: Int,
            count: Int,
            blim: Int,
            il: Int,
            hevThresh: Int,
            isMbEdge: Boolean
        ) {
            for (k in 0 until count) {
                val c = base + k * orthoStride
                val p1 = plane[c - 2 * step]
                val p0 = plane[c - step]
                val q0 = plane[c]
                val q1 = plane[c + step]
                if (simpleFilter) {
                    if (abs(p0 - q0) * 2 + (abs(p1 - q1) ushr 1) <= blim) {
                        val f = clipS8(clipS8(p1 - q1) + 3 * (q0 - p0))
                        val f1 = clipS8(f + 4) shr 3
                        val f2 = clipS8(f + 3) shr 3
                        plane[c - step] = clipU8(p0 + f2)
                        plane[c] = clipU8(q0 - f1)
                    }
                    continue
                }
                val p3 = plane[c - 4 * step]
                val p2 = plane[c - 3 * step]
                val q2 = plane[c + 2 * step]
                val q3 = plane[c + 3 * step]
                val mask = abs(p0 - q0) * 2 + (abs(p1 - q1) ushr 1) <= blim &&
                    abs(p3 - p2) <= il &&
                    abs(p2 - p1) <= il &&
                    abs(p1 - p0) <= il &&
                    abs(q3 - q2) <= il &&
                    abs(q2 - q1) <= il &&
                    abs(q1 - q0) <= il
                if (!mask) continue
                val hev = abs(p1 - p0) > hevThresh || abs(q1 - q0) > hevThresh
                if (hev) {
                    val f = clipS8(clipS8(p1 - q1) + 3 * (q0 - p0))
                    val f1 = clipS8(f + 4) shr 3
                    val f2 = clipS8(f + 3) shr 3
                    plane[c - step] = clipU8(p0 + f2)
                    plane[c] = clipU8(q0 - f1)
                } else if (isMbEdge) {
                    val f = clipS8(clipS8(p1 - q1) + 3 * (q0 - p0))
                    plane[c - step] = clipU8(p0 + ((27 * f + 63) shr 7))
                    plane[c] = clipU8(q0 - ((27 * f + 63) shr 7))
                    plane[c - 2 * step] = clipU8(p1 + ((18 * f + 63) shr 7))
                    plane[c + step] = clipU8(q1 - ((18 * f + 63) shr 7))
                    plane[c - 3 * step] = clipU8(p2 + ((9 * f + 63) shr 7))
                    plane[c + 2 * step] = clipU8(q2 - ((9 * f + 63) shr 7))
                } else {
                    val f = clipS8(3 * (q0 - p0))
                    val f1 = clipS8(f + 4) shr 3
                    val f2 = clipS8(f + 3) shr 3
                    val outer = (f1 + 1) shr 1
                    plane[c - step] = clipU8(p0 + f2)
                    plane[c] = clipU8(q0 - f1)
                    plane[c - 2 * step] = clipU8(p1 + outer)
                    plane[c + step] = clipU8(q1 - outer)
                }
            }
        }

        for (mby in 0 until mbRows) {
            val yBaseRow = 1 + mby * 16
            val uvBaseRow = 1 + mby * 8
            for (mbx in 0 until mbCols) {
                val mbIdx = mby * mbCols + mbx
                val level = mbLfLevels[mbIdx]
                if (level <= 0) continue
                val il = interiorLimit(level)
                val blimMb = 2 * level + il + 4
                val blimSub = 2 * level + il
                val hevThresh = if (level >= 40) 2 else if (level >= 15) 1 else 0
                val skipInner = mbSkipInner[mbIdx]
                val yBaseCol = 1 + mbx * 16
                val uvBaseCol = 1 + mbx * 8

                if (mbx > 0) {
                    filterEdge(yPlane, yBaseRow * yStride + yBaseCol, 1, yStride, 16, blimMb, il, hevThresh, isMbEdge = true)
                    if (!simpleFilter) {
                        filterEdge(uPlane, uvBaseRow * uvStride + uvBaseCol, 1, uvStride, 8, blimMb, il, hevThresh, isMbEdge = true)
                        filterEdge(vPlane, uvBaseRow * uvStride + uvBaseCol, 1, uvStride, 8, blimMb, il, hevThresh, isMbEdge = true)
                    }
                }
                if (!skipInner) {
                    filterEdge(yPlane, yBaseRow * yStride + yBaseCol + 4, 1, yStride, 16, blimSub, il, hevThresh, isMbEdge = false)
                    filterEdge(yPlane, yBaseRow * yStride + yBaseCol + 8, 1, yStride, 16, blimSub, il, hevThresh, isMbEdge = false)
                    filterEdge(yPlane, yBaseRow * yStride + yBaseCol + 12, 1, yStride, 16, blimSub, il, hevThresh, isMbEdge = false)
                    if (!simpleFilter) {
                        filterEdge(uPlane, uvBaseRow * uvStride + uvBaseCol + 4, 1, uvStride, 8, blimSub, il, hevThresh, isMbEdge = false)
                        filterEdge(vPlane, uvBaseRow * uvStride + uvBaseCol + 4, 1, uvStride, 8, blimSub, il, hevThresh, isMbEdge = false)
                    }
                }
                if (mby > 0) {
                    filterEdge(yPlane, yBaseRow * yStride + yBaseCol, yStride, 1, 16, blimMb, il, hevThresh, isMbEdge = true)
                    if (!simpleFilter) {
                        filterEdge(uPlane, uvBaseRow * uvStride + uvBaseCol, uvStride, 1, 8, blimMb, il, hevThresh, isMbEdge = true)
                        filterEdge(vPlane, uvBaseRow * uvStride + uvBaseCol, uvStride, 1, 8, blimMb, il, hevThresh, isMbEdge = true)
                    }
                }
                if (!skipInner) {
                    filterEdge(yPlane, (yBaseRow + 4) * yStride + yBaseCol, yStride, 1, 16, blimSub, il, hevThresh, isMbEdge = false)
                    filterEdge(yPlane, (yBaseRow + 8) * yStride + yBaseCol, yStride, 1, 16, blimSub, il, hevThresh, isMbEdge = false)
                    filterEdge(yPlane, (yBaseRow + 12) * yStride + yBaseCol, yStride, 1, 16, blimSub, il, hevThresh, isMbEdge = false)
                    if (!simpleFilter) {
                        filterEdge(uPlane, (uvBaseRow + 4) * uvStride + uvBaseCol, uvStride, 1, 8, blimSub, il, hevThresh, isMbEdge = false)
                        filterEdge(vPlane, (uvBaseRow + 4) * uvStride + uvBaseCol, uvStride, 1, 8, blimSub, il, hevThresh, isMbEdge = false)
                    }
                }
            }
        }
    }

    private fun readSignedLiteral(d: Vp8BoolDecoder, bits: Int): Int {
        val mag = d.readLiteral(bits)
        return if (d.readBit()) -mag else mag
    }

    private class Vp8BoolDecoder(
        private val data: ByteArray,
        private var pos: Int,
        private val end: Int
    ) {
        private var range: Int = 255
        private var value: Int
        private var bitCount: Int = 0

        init {
            val b0 = if (pos < end) data[pos++].toInt() and 0xFF else 0
            val b1 = if (pos < end) data[pos++].toInt() and 0xFF else 0
            value = (b0 shl 8) or b1
        }

        fun readBool(prob: Int): Int {
            val split = 1 + (((range - 1) * prob) shr 8)
            val bigSplit = split shl 8
            val bit: Int
            if (value >= bigSplit) {
                value -= bigSplit
                range -= split
                bit = 1
            } else {
                range = split
                bit = 0
            }
            while (range < 128) {
                range = range shl 1
                value = value shl 1
                if (++bitCount == 8) {
                    bitCount = 0
                    if (pos < end) {
                        value = value or (data[pos++].toInt() and 0xFF)
                    }
                }
            }
            return bit
        }

        fun readBit(): Boolean = readBool(128) != 0

        fun readLiteral(n: Int): Int {
            var v = 0
            for (i in 0 until n) {
                v = (v shl 1) or readBool(128)
            }
            return v
        }

        fun readTree(tree: IntArray, probs: IntArray): Int {
            var idx = 0
            while (true) {
                val bit = readBool(probs[idx shr 1])
                val next = tree[idx + bit]
                if (next <= 0) return -next
                idx = next
            }
        }
    }

    private fun isRiffWebp(bytes: ByteArray): Boolean =
        bytes.size >= 12 &&
            match4(bytes, 0, 'R', 'I', 'F', 'F') &&
            match4(bytes, 8, 'W', 'E', 'B', 'P')

    private fun resolveRiffEnd(bytes: ByteArray): Int =
        min(bytes.size, max(12, 8 + u32LE(bytes, 4)))

    private fun anmfContainsVp8(bytes: ByteArray, start: Int, end: Int): Boolean {
        var pos = start + 16
        while (pos + 8 <= end) {
            val sz = u32LE(bytes, pos + 4)
            if (sz < 0) return false
            if (match4(bytes, pos, 'V', 'P', '8', ' ')) return true
            val next = pos + 8 + sz + (sz and 1)
            if (next <= pos) break
            pos = next
        }
        return false
    }

    private fun match4(b: ByteArray, off: Int, c0: Char, c1: Char, c2: Char, c3: Char): Boolean =
        off + 4 <= b.size &&
            b[off] == c0.code.toByte() &&
            b[off + 1] == c1.code.toByte() &&
            b[off + 2] == c2.code.toByte() &&
            b[off + 3] == c3.code.toByte()

    private fun u16LE(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

    private fun u24LE(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or ((b[o + 2].toInt() and 0xFF) shl 16)

    private fun u32LE(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)

    private fun writeU32LE(b: ByteArray, o: Int, v: Int) {
        b[o] = (v and 0xFF).toByte()
        b[o + 1] = ((v ushr 8) and 0xFF).toByte()
        b[o + 2] = ((v ushr 16) and 0xFF).toByte()
        b[o + 3] = ((v ushr 24) and 0xFF).toByte()
    }

    private const val DC_PRED = 0
    private const val V_PRED = 1
    private const val H_PRED = 2
    private const val TM_PRED = 3
    private const val B_PRED = 4

    private const val B_DC_PRED = 0
    private const val B_TM_PRED = 1
    private const val B_VE_PRED = 2
    private const val B_HE_PRED = 3
    private const val B_LD_PRED = 4
    private const val B_RD_PRED = 5
    private const val B_VR_PRED = 6
    private const val B_VL_PRED = 7
    private const val B_HD_PRED = 8
    private const val B_HU_PRED = 9

    private const val DCT_0 = 0
    private const val DCT_1 = 1
    private const val DCT_2 = 2
    private const val DCT_3 = 3
    private const val DCT_4 = 4
    private const val DCT_CAT1 = 5
    private const val DCT_CAT2 = 6
    private const val DCT_CAT3 = 7
    private const val DCT_CAT4 = 8
    private const val DCT_CAT5 = 9
    private const val DCT_CAT6 = 10
    private const val DCT_EOB = 11

    private val P_CAT2 = intArrayOf(165, 145)
    private val P_CAT3 = intArrayOf(173, 148, 140)
    private val P_CAT4 = intArrayOf(176, 155, 140, 135)
    private val P_CAT5 = intArrayOf(180, 157, 141, 134, 130)
    private val P_CAT6 = intArrayOf(254, 254, 243, 230, 196, 177, 153, 140, 133, 130, 129)

    private val ZIGZAG = intArrayOf(0, 1, 4, 8, 5, 2, 3, 6, 9, 12, 13, 10, 7, 11, 14, 15)
    private val VP8_COEF_BANDS = intArrayOf(0, 1, 2, 3, 6, 4, 5, 6, 6, 6, 6, 6, 6, 6, 6, 7)

    private val SEGMENT_TREE = intArrayOf(2, 4, 0, -1, -2, -3)
    private val KF_YMODE_TREE = intArrayOf(-B_PRED, 2, 4, 6, -DC_PRED, -V_PRED, -H_PRED, -TM_PRED)
    private val UV_MODE_TREE = intArrayOf(-DC_PRED, 2, -V_PRED, 4, -H_PRED, -TM_PRED)
    private val BMODE_TREE = intArrayOf(
        -B_DC_PRED, 2,
        -B_TM_PRED, 4,
        -B_VE_PRED, 6,
        8, 12,
        -B_HE_PRED, 10,
        -B_RD_PRED, -B_VR_PRED,
        -B_LD_PRED, 14,
        -B_VL_PRED, 16,
        -B_HD_PRED, -B_HU_PRED
    )
    private val COEFF_TREE = intArrayOf(
        -DCT_EOB, 2,
        -DCT_0, 4,
        -DCT_1, 6,
        8, 12,
        -DCT_2, 10,
        -DCT_3, -DCT_4,
        14, 16,
        -DCT_CAT1, -DCT_CAT2,
        18, 20,
        -DCT_CAT3, -DCT_CAT4,
        -DCT_CAT5, -DCT_CAT6
    )

    private val VP8_KF_YMODE_PROBS = intArrayOf(145, 156, 163, 128)
    private val VP8_KF_UV_MODE_PROBS = intArrayOf(142, 114, 183)

    private val VP8_DC_QLOOKUP = intArrayOf(
        4, 5, 6, 7, 8, 9, 10, 10, 11, 12, 13, 14, 15, 16, 17, 17,
        18, 19, 20, 20, 21, 21, 22, 22, 23, 23, 24, 25, 25, 26, 27, 28,
        29, 30, 31, 32, 33, 34, 35, 36, 37, 37, 38, 39, 40, 41, 42, 43,
        44, 45, 46, 46, 47, 48, 49, 50, 51, 52, 53, 54, 55, 56, 57, 58,
        59, 60, 61, 62, 63, 64, 65, 66, 67, 68, 69, 70, 71, 72, 73, 74,
        75, 76, 76, 77, 78, 79, 80, 81, 82, 83, 84, 85, 86, 87, 88, 89,
        91, 93, 95, 96, 98, 100, 101, 102, 104, 106, 108, 110, 112, 114, 116, 118,
        122, 124, 126, 128, 130, 132, 134, 136, 138, 140, 143, 145, 148, 151, 154, 157
    )

    private val VP8_AC_QLOOKUP = intArrayOf(
        4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19,
        20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32, 33, 34, 35,
        36, 37, 38, 39, 40, 41, 42, 43, 44, 45, 46, 47, 48, 49, 50, 51,
        52, 53, 54, 55, 56, 57, 58, 60, 62, 64, 66, 68, 70, 72, 74, 76,
        78, 80, 82, 84, 86, 88, 90, 92, 94, 96, 98, 100, 102, 104, 106, 108,
        110, 112, 114, 116, 119, 122, 125, 128, 131, 134, 137, 140, 143, 146, 149, 152,
        155, 158, 161, 164, 167, 170, 173, 177, 181, 185, 189, 193, 197, 201, 205, 209,
        213, 217, 221, 225, 229, 234, 239, 245, 249, 254, 259, 264, 269, 274, 279, 284
    )

    private val VP8_KF_BMODE_PROB = arrayOf(
        arrayOf(
            intArrayOf(231, 120, 48, 89, 115, 113, 120, 152, 112),
            intArrayOf(152, 179, 64, 126, 170, 118, 46, 70, 95),
            intArrayOf(175, 69, 143, 80, 85, 82, 72, 155, 103),
            intArrayOf(56, 58, 10, 171, 218, 189, 17, 13, 152),
            intArrayOf(144, 71, 10, 38, 171, 213, 144, 34, 26),
            intArrayOf(114, 26, 17, 163, 44, 195, 21, 10, 173),
            intArrayOf(121, 24, 80, 195, 26, 62, 44, 64, 85),
            intArrayOf(170, 46, 55, 19, 136, 160, 33, 206, 71),
            intArrayOf(63, 20, 8, 114, 114, 208, 12, 9, 226),
            intArrayOf(81, 40, 11, 96, 182, 84, 29, 16, 36)
        ),
        arrayOf(
            intArrayOf(134, 183, 89, 137, 98, 101, 106, 165, 148),
            intArrayOf(72, 187, 100, 130, 157, 111, 32, 75, 80),
            intArrayOf(66, 102, 167, 99, 74, 62, 40, 234, 128),
            intArrayOf(41, 53, 9, 178, 241, 141, 26, 8, 107),
            intArrayOf(104, 79, 12, 27, 217, 255, 87, 17, 7),
            intArrayOf(74, 43, 26, 146, 73, 166, 49, 23, 157),
            intArrayOf(65, 38, 105, 160, 51, 52, 31, 115, 128),
            intArrayOf(87, 68, 71, 44, 114, 51, 15, 186, 23),
            intArrayOf(47, 41, 14, 110, 182, 183, 21, 17, 194),
            intArrayOf(66, 45, 25, 102, 197, 189, 23, 18, 22)
        ),
        arrayOf(
            intArrayOf(88, 88, 147, 150, 42, 46, 45, 196, 205),
            intArrayOf(43, 97, 183, 117, 85, 38, 35, 179, 61),
            intArrayOf(39, 53, 200, 87, 26, 21, 43, 232, 171),
            intArrayOf(56, 34, 51, 104, 114, 102, 29, 93, 77),
            intArrayOf(107, 54, 32, 26, 51, 1, 81, 43, 31),
            intArrayOf(39, 28, 85, 171, 58, 165, 90, 98, 64),
            intArrayOf(34, 22, 116, 206, 23, 34, 43, 166, 73),
            intArrayOf(68, 25, 106, 22, 64, 171, 36, 225, 114),
            intArrayOf(34, 19, 21, 102, 132, 188, 16, 76, 124),
            intArrayOf(62, 18, 78, 95, 85, 57, 50, 48, 51)
        ),
        arrayOf(
            intArrayOf(193, 101, 35, 159, 215, 111, 89, 46, 111),
            intArrayOf(60, 148, 31, 172, 219, 228, 21, 18, 111),
            intArrayOf(112, 113, 77, 85, 179, 255, 38, 120, 114),
            intArrayOf(40, 42, 1, 196, 245, 209, 10, 25, 109),
            intArrayOf(100, 80, 8, 43, 154, 1, 51, 26, 71),
            intArrayOf(88, 43, 29, 140, 166, 213, 37, 43, 154),
            intArrayOf(61, 63, 30, 155, 67, 45, 68, 1, 209),
            intArrayOf(142, 78, 78, 16, 255, 128, 34, 197, 171),
            intArrayOf(41, 40, 5, 102, 211, 183, 4, 1, 221),
            intArrayOf(51, 50, 17, 168, 209, 192, 23, 25, 82)
        ),
        arrayOf(
            intArrayOf(125, 98, 42, 88, 104, 85, 117, 175, 82),
            intArrayOf(95, 84, 53, 89, 128, 100, 113, 101, 45),
            intArrayOf(75, 79, 123, 47, 51, 128, 81, 171, 1),
            intArrayOf(57, 17, 5, 71, 102, 57, 53, 41, 49),
            intArrayOf(115, 21, 2, 10, 102, 255, 166, 23, 6),
            intArrayOf(38, 33, 13, 121, 57, 73, 26, 1, 85),
            intArrayOf(41, 10, 67, 138, 77, 110, 90, 47, 114),
            intArrayOf(101, 29, 16, 10, 85, 128, 101, 196, 26),
            intArrayOf(57, 18, 10, 102, 102, 213, 34, 20, 43),
            intArrayOf(117, 20, 15, 36, 163, 128, 68, 1, 26)
        ),
        arrayOf(
            intArrayOf(138, 31, 36, 171, 27, 166, 38, 44, 229),
            intArrayOf(67, 87, 58, 169, 82, 115, 26, 59, 179),
            intArrayOf(63, 59, 90, 180, 59, 166, 93, 73, 154),
            intArrayOf(40, 40, 21, 116, 143, 209, 34, 39, 175),
            intArrayOf(57, 46, 22, 24, 128, 1, 54, 17, 37),
            intArrayOf(47, 15, 16, 183, 34, 223, 49, 45, 183),
            intArrayOf(46, 17, 33, 183, 6, 98, 15, 32, 183),
            intArrayOf(65, 32, 73, 115, 28, 128, 23, 128, 205),
            intArrayOf(40, 3, 9, 115, 51, 192, 18, 6, 223),
            intArrayOf(87, 37, 9, 115, 59, 77, 64, 21, 47)
        ),
        arrayOf(
            intArrayOf(104, 55, 44, 218, 9, 54, 53, 130, 226),
            intArrayOf(64, 90, 70, 205, 40, 41, 23, 26, 57),
            intArrayOf(54, 57, 112, 184, 5, 41, 38, 166, 213),
            intArrayOf(30, 34, 26, 133, 152, 116, 10, 32, 134),
            intArrayOf(75, 32, 12, 51, 192, 255, 160, 43, 51),
            intArrayOf(39, 19, 53, 221, 26, 114, 32, 73, 255),
            intArrayOf(31, 9, 65, 234, 2, 15, 1, 118, 73),
            intArrayOf(88, 31, 35, 67, 102, 85, 55, 186, 85),
            intArrayOf(56, 21, 23, 111, 59, 205, 45, 37, 192),
            intArrayOf(55, 38, 70, 124, 73, 102, 1, 34, 98)
        ),
        arrayOf(
            intArrayOf(102, 61, 71, 37, 34, 53, 31, 243, 192),
            intArrayOf(69, 60, 71, 38, 73, 119, 28, 222, 37),
            intArrayOf(68, 45, 128, 34, 1, 47, 11, 245, 171),
            intArrayOf(62, 17, 19, 70, 146, 85, 55, 62, 70),
            intArrayOf(75, 15, 9, 9, 64, 255, 184, 119, 16),
            intArrayOf(37, 43, 37, 154, 100, 163, 85, 160, 1),
            intArrayOf(63, 9, 92, 136, 28, 64, 32, 201, 85),
            intArrayOf(86, 6, 28, 5, 64, 255, 25, 248, 1),
            intArrayOf(56, 8, 17, 132, 137, 255, 55, 116, 128),
            intArrayOf(58, 15, 20, 82, 135, 57, 26, 121, 40)
        ),
        arrayOf(
            intArrayOf(164, 50, 31, 137, 154, 133, 25, 35, 218),
            intArrayOf(51, 103, 44, 131, 131, 123, 31, 6, 158),
            intArrayOf(86, 40, 64, 135, 148, 224, 45, 183, 128),
            intArrayOf(22, 26, 17, 131, 240, 154, 14, 1, 209),
            intArrayOf(83, 12, 13, 54, 192, 255, 68, 47, 28),
            intArrayOf(45, 16, 21, 91, 64, 222, 7, 1, 197),
            intArrayOf(56, 21, 39, 155, 60, 138, 23, 102, 213),
            intArrayOf(85, 26, 85, 85, 128, 128, 32, 146, 171),
            intArrayOf(18, 11, 7, 63, 144, 171, 4, 4, 246),
            intArrayOf(35, 27, 10, 146, 174, 171, 12, 26, 128)
        ),
        arrayOf(
            intArrayOf(190, 80, 35, 99, 180, 80, 126, 54, 45),
            intArrayOf(85, 126, 47, 87, 176, 51, 41, 20, 32),
            intArrayOf(101, 75, 128, 139, 118, 146, 116, 128, 85),
            intArrayOf(56, 41, 15, 176, 236, 85, 37, 9, 62),
            intArrayOf(146, 36, 19, 30, 171, 255, 97, 27, 20),
            intArrayOf(71, 30, 17, 119, 118, 255, 17, 18, 138),
            intArrayOf(101, 38, 60, 138, 55, 70, 43, 26, 142),
            intArrayOf(138, 45, 61, 62, 219, 1, 81, 188, 64),
            intArrayOf(32, 41, 20, 117, 151, 142, 20, 21, 163),
            intArrayOf(112, 19, 12, 61, 195, 128, 48, 4, 24)
        )
    )

    private val VP8_DEFAULT_COEF_PROBS = arrayOf(
        arrayOf(
            arrayOf(intArrayOf(128, 128, 128, 128, 128, 128, 128, 128, 128, 128, 128), intArrayOf(128, 128, 128, 128, 128, 128, 128, 128, 128, 128, 128), intArrayOf(128, 128, 128, 128, 128, 128, 128, 128, 128, 128, 128)),
            arrayOf(intArrayOf(253, 136, 254, 255, 228, 219, 128, 128, 128, 128, 128), intArrayOf(189, 129, 242, 255, 227, 213, 255, 219, 128, 128, 128), intArrayOf(106, 126, 227, 252, 214, 209, 255, 255, 128, 128, 128)),
            arrayOf(intArrayOf(1, 98, 248, 255, 236, 226, 255, 255, 128, 128, 128), intArrayOf(181, 133, 238, 254, 221, 234, 255, 154, 128, 128, 128), intArrayOf(78, 134, 202, 247, 198, 180, 255, 219, 128, 128, 128)),
            arrayOf(intArrayOf(1, 185, 249, 255, 243, 255, 128, 128, 128, 128, 128), intArrayOf(184, 150, 247, 255, 236, 224, 128, 128, 128, 128, 128), intArrayOf(77, 110, 216, 255, 236, 230, 128, 128, 128, 128, 128)),
            arrayOf(intArrayOf(1, 101, 251, 255, 241, 255, 128, 128, 128, 128, 128), intArrayOf(170, 139, 241, 252, 236, 209, 255, 255, 128, 128, 128), intArrayOf(37, 116, 196, 243, 228, 255, 255, 255, 128, 128, 128)),
            arrayOf(intArrayOf(1, 204, 254, 255, 245, 255, 128, 128, 128, 128, 128), intArrayOf(207, 160, 250, 255, 238, 128, 128, 128, 128, 128, 128), intArrayOf(102, 103, 231, 255, 211, 171, 128, 128, 128, 128, 128)),
            arrayOf(intArrayOf(1, 152, 252, 255, 240, 255, 128, 128, 128, 128, 128), intArrayOf(177, 135, 243, 255, 234, 225, 128, 128, 128, 128, 128), intArrayOf(80, 129, 211, 255, 194, 224, 128, 128, 128, 128, 128)),
            arrayOf(intArrayOf(1, 1, 255, 128, 128, 128, 128, 128, 128, 128, 128), intArrayOf(246, 1, 255, 128, 128, 128, 128, 128, 128, 128, 128), intArrayOf(255, 128, 128, 128, 128, 128, 128, 128, 128, 128, 128))
        ),
        arrayOf(
            arrayOf(intArrayOf(198, 35, 237, 223, 193, 187, 162, 160, 145, 155, 62), intArrayOf(131, 45, 198, 221, 172, 176, 220, 157, 252, 221, 1), intArrayOf(68, 47, 146, 208, 149, 167, 221, 162, 255, 223, 128)),
            arrayOf(intArrayOf(1, 149, 241, 255, 221, 224, 255, 255, 128, 128, 128), intArrayOf(184, 141, 234, 253, 222, 220, 255, 199, 128, 128, 128), intArrayOf(81, 99, 181, 242, 176, 190, 249, 202, 255, 255, 128)),
            arrayOf(intArrayOf(1, 129, 232, 253, 214, 197, 242, 196, 255, 255, 128), intArrayOf(99, 121, 210, 250, 201, 198, 255, 202, 128, 128, 128), intArrayOf(23, 91, 163, 242, 170, 187, 247, 210, 255, 255, 128)),
            arrayOf(intArrayOf(1, 200, 246, 255, 234, 255, 128, 128, 128, 128, 128), intArrayOf(109, 178, 241, 255, 231, 245, 255, 255, 128, 128, 128), intArrayOf(44, 130, 201, 253, 205, 192, 255, 255, 128, 128, 128)),
            arrayOf(intArrayOf(1, 132, 239, 251, 219, 209, 255, 165, 128, 128, 128), intArrayOf(94, 136, 225, 251, 218, 190, 255, 255, 128, 128, 128), intArrayOf(22, 100, 174, 245, 186, 161, 255, 199, 128, 128, 128)),
            arrayOf(intArrayOf(1, 182, 249, 255, 232, 235, 128, 128, 128, 128, 128), intArrayOf(124, 143, 241, 255, 227, 234, 128, 128, 128, 128, 128), intArrayOf(35, 77, 181, 251, 193, 211, 255, 205, 128, 128, 128)),
            arrayOf(intArrayOf(1, 157, 247, 255, 236, 231, 255, 255, 128, 128, 128), intArrayOf(121, 141, 235, 255, 225, 227, 255, 255, 128, 128, 128), intArrayOf(45, 99, 188, 251, 195, 217, 255, 224, 128, 128, 128)),
            arrayOf(intArrayOf(1, 1, 251, 255, 213, 255, 128, 128, 128, 128, 128), intArrayOf(203, 1, 248, 255, 255, 128, 128, 128, 128, 128, 128), intArrayOf(137, 1, 177, 255, 224, 255, 128, 128, 128, 128, 128))
        ),
        arrayOf(
            arrayOf(intArrayOf(253, 9, 248, 251, 207, 208, 255, 192, 128, 128, 128), intArrayOf(175, 13, 224, 243, 193, 185, 249, 198, 255, 255, 128), intArrayOf(73, 17, 171, 221, 161, 179, 236, 167, 255, 234, 128)),
            arrayOf(intArrayOf(1, 95, 247, 253, 212, 183, 255, 255, 128, 128, 128), intArrayOf(239, 90, 244, 250, 211, 209, 255, 255, 128, 128, 128), intArrayOf(155, 77, 195, 248, 188, 195, 255, 255, 128, 128, 128)),
            arrayOf(intArrayOf(1, 24, 239, 251, 218, 219, 255, 205, 128, 128, 128), intArrayOf(201, 51, 219, 255, 196, 186, 128, 128, 128, 128, 128), intArrayOf(69, 46, 190, 239, 201, 218, 255, 228, 128, 128, 128)),
            arrayOf(intArrayOf(1, 191, 251, 255, 255, 128, 128, 128, 128, 128, 128), intArrayOf(223, 165, 249, 255, 213, 255, 128, 128, 128, 128, 128), intArrayOf(141, 124, 248, 255, 255, 128, 128, 128, 128, 128, 128)),
            arrayOf(intArrayOf(1, 16, 248, 255, 255, 128, 128, 128, 128, 128, 128), intArrayOf(190, 36, 230, 255, 236, 255, 128, 128, 128, 128, 128), intArrayOf(149, 1, 255, 128, 128, 128, 128, 128, 128, 128, 128)),
            arrayOf(intArrayOf(1, 226, 255, 128, 128, 128, 128, 128, 128, 128, 128), intArrayOf(247, 192, 255, 128, 128, 128, 128, 128, 128, 128, 128), intArrayOf(240, 128, 255, 128, 128, 128, 128, 128, 128, 128, 128)),
            arrayOf(intArrayOf(1, 134, 252, 255, 255, 128, 128, 128, 128, 128, 128), intArrayOf(213, 62, 250, 255, 255, 128, 128, 128, 128, 128, 128), intArrayOf(55, 93, 255, 128, 128, 128, 128, 128, 128, 128, 128)),
            arrayOf(intArrayOf(128, 128, 128, 128, 128, 128, 128, 128, 128, 128, 128), intArrayOf(128, 128, 128, 128, 128, 128, 128, 128, 128, 128, 128), intArrayOf(128, 128, 128, 128, 128, 128, 128, 128, 128, 128, 128))
        ),
        arrayOf(
            arrayOf(intArrayOf(202, 24, 213, 235, 186, 191, 220, 160, 240, 175, 255), intArrayOf(126, 38, 182, 232, 169, 184, 228, 174, 255, 187, 128), intArrayOf(61, 46, 138, 219, 151, 178, 240, 170, 255, 216, 128)),
            arrayOf(intArrayOf(1, 112, 230, 250, 199, 191, 247, 159, 255, 255, 128), intArrayOf(166, 109, 228, 252, 211, 215, 255, 174, 128, 128, 128), intArrayOf(39, 77, 162, 232, 172, 180, 245, 178, 255, 255, 128)),
            arrayOf(intArrayOf(1, 52, 220, 246, 198, 199, 249, 220, 255, 255, 128), intArrayOf(124, 74, 191, 243, 183, 193, 250, 221, 255, 255, 128), intArrayOf(24, 71, 130, 219, 154, 170, 243, 182, 255, 255, 128)),
            arrayOf(intArrayOf(1, 182, 225, 249, 219, 240, 255, 224, 128, 128, 128), intArrayOf(149, 150, 226, 252, 216, 205, 255, 171, 128, 128, 128), intArrayOf(28, 108, 170, 242, 183, 194, 254, 223, 255, 255, 128)),
            arrayOf(intArrayOf(1, 81, 230, 252, 204, 203, 255, 192, 128, 128, 128), intArrayOf(123, 102, 209, 247, 188, 196, 255, 233, 128, 128, 128), intArrayOf(20, 95, 153, 243, 164, 173, 255, 203, 128, 128, 128)),
            arrayOf(intArrayOf(1, 222, 248, 255, 216, 213, 128, 128, 128, 128, 128), intArrayOf(168, 175, 246, 252, 235, 205, 255, 255, 128, 128, 128), intArrayOf(47, 116, 215, 255, 211, 212, 255, 255, 128, 128, 128)),
            arrayOf(intArrayOf(1, 121, 236, 253, 212, 214, 255, 255, 128, 128, 128), intArrayOf(141, 84, 213, 252, 201, 202, 255, 219, 128, 128, 128), intArrayOf(42, 80, 160, 240, 162, 185, 255, 205, 128, 128, 128)),
            arrayOf(intArrayOf(1, 1, 255, 128, 128, 128, 128, 128, 128, 128, 128), intArrayOf(244, 1, 255, 128, 128, 128, 128, 128, 128, 128, 128), intArrayOf(238, 1, 255, 128, 128, 128, 128, 128, 128, 128, 128))
        )
    )

    private val VP8_COEF_UPDATE_PROBS = arrayOf(
        arrayOf(
            arrayOf(intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255)),
            arrayOf(intArrayOf(176, 246, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(223, 241, 252, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(249, 253, 253, 255, 255, 255, 255, 255, 255, 255, 255)),
            arrayOf(intArrayOf(255, 244, 252, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(234, 254, 254, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(253, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255)),
            arrayOf(intArrayOf(255, 246, 254, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(239, 253, 254, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(254, 255, 254, 255, 255, 255, 255, 255, 255, 255, 255)),
            arrayOf(intArrayOf(255, 248, 254, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(251, 255, 254, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255)),
            arrayOf(intArrayOf(255, 253, 254, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(251, 254, 254, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(254, 255, 254, 255, 255, 255, 255, 255, 255, 255, 255)),
            arrayOf(intArrayOf(255, 254, 253, 255, 254, 255, 255, 255, 255, 255, 255), intArrayOf(250, 255, 254, 255, 254, 255, 255, 255, 255, 255, 255), intArrayOf(254, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255)),
            arrayOf(intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255))
        ),
        arrayOf(
            arrayOf(intArrayOf(217, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(225, 252, 241, 253, 255, 255, 254, 255, 255, 255, 255), intArrayOf(234, 250, 241, 250, 253, 255, 253, 254, 255, 255, 255)),
            arrayOf(intArrayOf(255, 254, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(223, 254, 254, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(238, 253, 254, 254, 255, 255, 255, 255, 255, 255, 255)),
            arrayOf(intArrayOf(255, 248, 254, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(249, 254, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255)),
            arrayOf(intArrayOf(255, 253, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(247, 254, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255)),
            arrayOf(intArrayOf(255, 253, 254, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(252, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255)),
            arrayOf(intArrayOf(255, 254, 254, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(253, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255)),
            arrayOf(intArrayOf(255, 254, 253, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(250, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(254, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255)),
            arrayOf(intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255))
        ),
        arrayOf(
            arrayOf(intArrayOf(186, 251, 250, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(234, 251, 244, 254, 255, 255, 255, 255, 255, 255, 255), intArrayOf(251, 251, 243, 253, 254, 255, 254, 255, 255, 255, 255)),
            arrayOf(intArrayOf(255, 253, 254, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(236, 253, 254, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(251, 253, 253, 254, 254, 255, 255, 255, 255, 255, 255)),
            arrayOf(intArrayOf(255, 254, 254, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(254, 254, 254, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255)),
            arrayOf(intArrayOf(255, 254, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(254, 254, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(254, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255)),
            arrayOf(intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(254, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255)),
            arrayOf(intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255)),
            arrayOf(intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255)),
            arrayOf(intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255))
        ),
        arrayOf(
            arrayOf(intArrayOf(248, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(250, 254, 252, 254, 255, 255, 255, 255, 255, 255, 255), intArrayOf(248, 254, 249, 253, 255, 255, 255, 255, 255, 255, 255)),
            arrayOf(intArrayOf(255, 253, 253, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(246, 253, 253, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(252, 254, 251, 254, 254, 255, 255, 255, 255, 255, 255)),
            arrayOf(intArrayOf(255, 254, 252, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(248, 254, 253, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(253, 255, 254, 254, 255, 255, 255, 255, 255, 255, 255)),
            arrayOf(intArrayOf(255, 251, 254, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(245, 251, 254, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(253, 253, 254, 255, 255, 255, 255, 255, 255, 255, 255)),
            arrayOf(intArrayOf(255, 251, 253, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(252, 253, 254, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(255, 254, 255, 255, 255, 255, 255, 255, 255, 255, 255)),
            arrayOf(intArrayOf(255, 252, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(249, 255, 254, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(255, 255, 254, 255, 255, 255, 255, 255, 255, 255, 255)),
            arrayOf(intArrayOf(255, 255, 253, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(250, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255)),
            arrayOf(intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(254, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255), intArrayOf(255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255))
        )
    )
}
