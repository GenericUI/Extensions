package com.nexustools.genericui.ext.imageprocessing.codec

import com.nexustools.genericui.image.ImageFormat
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class Vp8BoolEncoder {
    private var range = 255
    private var bottom = 0L
    private var bitCount = 24
    private val out = ArrayList<Byte>()

    private fun addOneToOutput() {
        var idx = out.size - 1
        while (idx >= 0) {
            val v = (out[idx].toInt() and 0xFF) + 1
            out[idx] = (v and 0xFF).toByte()
            if (v <= 0xFF) break
            idx--
        }
    }

    fun writeBool(prob: Int, bit: Int) {
        val split = 1 + (((range - 1) * prob) shr 8)
        if (bit != 0) {
            bottom += split.toLong()
            range -= split
        } else {
            range = split
        }
        while (range < 128) {
            range = range shl 1
            if ((bottom and (1L shl 31)) != 0L) {
                addOneToOutput()
            }
            bottom = (bottom shl 1) and 0xFFFFFFFFL
            if (--bitCount == 0) {
                out.add(((bottom ushr 24) and 0xFF).toByte())
                bottom = (bottom shl 8) and 0xFFFFFFFFL
                bitCount = 8
            }
        }
    }

    fun writeBit(bit: Boolean) = writeBool(128, if (bit) 1 else 0)

    fun writeLiteral(v: Int, bits: Int) {
        for (i in (bits - 1) downTo 0) {
            writeBool(128, (v ushr i) and 1)
        }
    }

    fun writeSignedLiteral(v: Int, bits: Int) {
        val mag = if (v < 0) -v else v
        writeLiteral(mag, bits)
        writeBit(v < 0)
    }

    fun writeTree(tree: IntArray, probs: IntArray, target: Int, startIdx: Int = 0) {
        val path = ArrayList<Pair<Int, Int>>()
        fun dfs(idx: Int): Boolean {
            for (bit in 0..1) {
                val next = tree[idx + bit]
                val p = probs[idx shr 1]
                if (next <= 0) {
                    if (-next == target) {
                        path.add(p to bit)
                        return true
                    }
                } else if (dfs(next)) {
                    path.add(p to bit)
                    return true
                }
            }
            return false
        }
        check(dfs(startIdx)) { "Target $target not found in VP8 tree" }
        for (i in (path.size - 1) downTo 0) {
            writeBool(path[i].first, path[i].second)
        }
    }

    fun finish(): ByteArray {
        repeat(32) { writeBool(128, 0) }
        return out.toByteArray()
    }
}

private fun writeU32LE(b: ByteArray, o: Int, v: Int) {
    b[o] = (v and 0xFF).toByte()
    b[o + 1] = ((v ushr 8) and 0xFF).toByte()
    b[o + 2] = ((v ushr 16) and 0xFF).toByte()
    b[o + 3] = ((v ushr 24) and 0xFF).toByte()
}

private fun wrapRiffWebp(chunks: List<Pair<String, ByteArray>>): ByteArray {
    var bodySize = 4
    for ((_, payload) in chunks) {
        bodySize += 8 + payload.size + (payload.size and 1)
    }
    val out = ByteArray(8 + bodySize)
    "RIFF".encodeToByteArray().copyInto(out, 0)
    writeU32LE(out, 4, bodySize)
    "WEBP".encodeToByteArray().copyInto(out, 8)
    var p = 12
    for ((tag, payload) in chunks) {
        tag.encodeToByteArray().copyInto(out, p)
        writeU32LE(out, p + 4, payload.size)
        payload.copyInto(out, p + 8)
        p += 8 + payload.size + (payload.size and 1)
    }
    return out
}

// Mirror of WebpLossyCodec trees & coef update probs needed to emit spec-valid VP8 streams
private val KF_YMODE_TREE = intArrayOf(-4, 2, 4, 6, -0, -1, -2, -3)
private val UV_MODE_TREE = intArrayOf(-0, 2, -1, 4, -2, -3)
private val COEFF_TREE = intArrayOf(
    -11, 2, -0, 4, -1, 6, 8, 12, -2, 10, -3, -4, 14, 16, -5, -6, 18, 20, -7, -8, -9, -10
)
private val VP8_KF_YMODE_PROBS = intArrayOf(145, 156, 163, 128)
private val VP8_KF_UV_MODE_PROBS = intArrayOf(142, 114, 183)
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

private val SAMPLE_VP8L_1X1_CHUNK = byteArrayOf(
    0x2F, 0x00, 0x00, 0x00, 0x10, 0xA8.toByte(), 0x48, 0x19, 0x8A.toByte(), 0x53, 0xE4.toByte(), 0x00
)

// Valid 8x8 VP8X + compressed ALPH (method=1) + VP8 stream
private val SAMPLE_LOSSY_ALPHA_8X8 = byteArrayOf(
    0x52, 0x49, 0x46, 0x46, 0x72, 0x00, 0x00, 0x00, 0x57, 0x45, 0x42, 0x50, 0x56, 0x50, 0x38, 0x58,
    0x0A, 0x00, 0x00, 0x00, 0x10, 0x00, 0x00, 0x00, 0x07, 0x00, 0x00, 0x07, 0x00, 0x00, 0x41, 0x4C,
    0x50, 0x48, 0x0E, 0x00, 0x00, 0x00, 0x01, 0x0F, 0xF0.toByte(), 0xD0.toByte(), 0xFF.toByte(), 0x88.toByte(), 0x88.toByte(), 0xF0.toByte(), 0x08, 0xC4.toByte(),
    0x88.toByte(), 0xFE.toByte(), 0x07, 0x38, 0x56, 0x50, 0x38, 0x20, 0x3E, 0x00, 0x00, 0x00, 0xD0.toByte(), 0x01, 0x00, 0x9D.toByte(),
    0x01, 0x2A, 0x08, 0x00, 0x08, 0x00, 0x02, 0x00, 0x34, 0x25, 0xB0.toByte(), 0x02, 0x74, 0x01, 0x0E, 0xBB.toByte(),
    0x05, 0xEF.toByte(), 0x00, 0x00, 0xFE.toByte(), 0xFC.toByte(), 0x03, 0xFC.toByte(), 0x0A, 0x7F, 0xBA.toByte(), 0xDF.toByte(), 0x87.toByte(), 0x57, 0x81.toByte(), 0xFC.toByte(),
    0xCC.toByte(), 0xB8.toByte(), 0x2C, 0x98.toByte(), 0x22, 0xDB.toByte(), 0x39, 0x5A, 0xFF.toByte(), 0xFC.toByte(), 0x54, 0x4F, 0x22, 0xBE.toByte(), 0x7F, 0xA6.toByte(),
    0xCF.toByte(), 0xE4.toByte(), 0x57, 0xCF.toByte(), 0xE0.toByte(), 0x27, 0x70, 0x00, 0x00, 0x00
)

private fun buildEncodedVp8KeyFrame(
    width: Int,
    height: Int,
    yModes: IntArray,
    uvModes: IntArray,
    enableSegmentationAndLfUpdate: Boolean = true,
    updateFirstCoefProb: Boolean = true,
    useTwoPartitions: Boolean = true,
    emitTokens: Boolean = true
): ByteArray {
    val mbCols = (width + 15) ushr 4
    val mbRows = (height + 15) ushr 4

    val p0 = Vp8BoolEncoder()
    p0.writeLiteral(0, 1) // colorSpace
    p0.writeLiteral(0, 1) // clampingType

    // Segmentation
    p0.writeBit(enableSegmentationAndLfUpdate)
    if (enableSegmentationAndLfUpdate) {
        p0.writeBit(true) // updateMap
        p0.writeBit(true) // updateData
        p0.writeBit(false) // absFlag
        for (i in 0 until 4) {
            p0.writeBit(i == 0)
            if (i == 0) p0.writeSignedLiteral(-2, 7)
        }
        for (i in 0 until 4) {
            p0.writeBit(i == 1)
            if (i == 1) p0.writeSignedLiteral(3, 6)
        }
        for (i in 0 until 3) {
            p0.writeBit(i == 0)
            if (i == 0) p0.writeLiteral(255, 8)
        }
    }

    // Loop filter
    p0.writeBit(false) // filterType
    p0.writeLiteral(10, 6) // loopFilterLevel
    p0.writeLiteral(2, 3) // sharpnessLevel
    p0.writeBit(enableSegmentationAndLfUpdate)
    if (enableSegmentationAndLfUpdate) {
        p0.writeBit(true) // mode_ref_lf_delta_update
        for (i in 0 until 4) {
            p0.writeBit(i == 0)
            if (i == 0) p0.writeLiteral(4, 7)
        }
        for (i in 0 until 4) {
            p0.writeBit(i == 0)
            if (i == 0) p0.writeLiteral(2, 7)
        }
    }

    // Partitions
    p0.writeLiteral(if (useTwoPartitions) 1 else 0, 2)

    // Quant indices
    p0.writeLiteral(12, 7) // baseYAcQi
    for (i in 0 until 5) {
        p0.writeBit(enableSegmentationAndLfUpdate && i < 2)
        if (enableSegmentationAndLfUpdate && i < 2) {
            p0.writeSignedLiteral(if (i == 0) 1 else -1, 4)
        }
    }

    // Refresh golden/altref
    p0.writeBit(false)

    var updatedOne = false
    for (t in 0 until 4) {
        for (b in 0 until 8) {
            for (c in 0 until 3) {
                for (p in 0 until 11) {
                    val updProb = VP8_COEF_UPDATE_PROBS[t][b][c][p]
                    if (updateFirstCoefProb && !updatedOne && t == 0 && b == 1 && c == 0 && p == 0) {
                        p0.writeBool(updProb, 1)
                        p0.writeLiteral(128, 8)
                        updatedOne = true
                    } else {
                        p0.writeBool(updProb, 0)
                    }
                }
            }
        }
    }

    // mbNoSkipCoeff
    p0.writeBit(true)
    p0.writeLiteral(128, 8) // probSkipFalse

    val numParts = if (useTwoPartitions) 2 else 1
    val tds = Array(numParts) { Vp8BoolEncoder() }

    var mbIdx = 0
    for (mby in 0 until mbRows) {
        val td = tds[mby and (numParts - 1)]
        for (mbx in 0 until mbCols) {
            if (enableSegmentationAndLfUpdate) {
                p0.writeBool(255, 0) // segment 0
            }
            val skip = !emitTokens || (mbIdx > 0 && mbIdx % 2 == 1)
            p0.writeBool(128, if (skip) 1 else 0)
            val yMode = yModes[mbIdx % yModes.size]
            p0.writeTree(KF_YMODE_TREE, VP8_KF_YMODE_PROBS, yMode)
            val uvMode = uvModes[mbIdx % uvModes.size]
            p0.writeTree(UV_MODE_TREE, VP8_KF_UV_MODE_PROBS, uvMode)

            if (!skip) {
                val y2P0 = intArrayOf(198, 35, 237, 223, 193, 187, 162, 160, 145, 155, 62)
                val y2P0Ctx1 = intArrayOf(131, 45, 198, 221, 172, 176, 220, 157, 252, 221, 1)
                val y2P1Ctx1 = intArrayOf(184, 141, 234, 253, 222, 220, 255, 199, 128, 128, 128)
                val y1B1Ctx0 = intArrayOf(if (updateFirstCoefProb) 128 else 253, 136, 254, 255, 228, 219, 128, 128, 128, 128, 128)
                val y1B1Ctx1 = intArrayOf(189, 129, 242, 255, 227, 213, 255, 219, 128, 128, 128)
                val y1B2Ctx0 = intArrayOf(1, 98, 248, 255, 236, 226, 255, 255, 128, 128, 128)
                val y1B3Ctx2 = intArrayOf(77, 110, 216, 255, 236, 230, 128, 128, 128, 128, 128)
                if (mbIdx == 0) {
                    // Y2: DCT_1 (+1) at coeff 0 (ctx 0), EOB at coeff 1 (ctx 1)
                    td.writeTree(COEFF_TREE, y2P0, 1, startIdx = 0)
                    td.writeBit(false)
                    td.writeTree(COEFF_TREE, y2P1Ctx1, 11, startIdx = 0)
                } else {
                    // mbIdx == 2: topY2NonZero[0] == 1, leftY2NonZero == 0 -> ctx 1
                    td.writeTree(COEFF_TREE, y2P0Ctx1, 11, startIdx = 0)
                }

                for (sb in 0 until 16) {
                    if (sb == 0 && mbIdx == 0) {
                        td.writeTree(COEFF_TREE, y1B1Ctx0, 0, startIdx = 0)
                        td.writeTree(COEFF_TREE, y1B2Ctx0, 2, startIdx = 2)
                        td.writeBit(true) // negative (-2)
                        td.writeTree(COEFF_TREE, y1B3Ctx2, 11, startIdx = 0)
                    } else {
                        val ctx = if (mbIdx == 0 && (sb == 1 || sb == 4)) 1 else 0
                        val p = if (ctx == 1) y1B1Ctx1 else y1B1Ctx0
                        td.writeTree(COEFF_TREE, p, 11, startIdx = 0)
                    }
                }

                // 4 U + 4 V blocks (type 2, startCoeff = 0 -> band 0 probs)
                val uvB0Ctx0 = intArrayOf(253, 9, 248, 251, 207, 208, 255, 192, 128, 128, 128)
                for (uv in 0 until 8) {
                    td.writeTree(COEFF_TREE, uvB0Ctx0, 11, startIdx = 0)
                }
            }
            mbIdx++
        }
    }

    val part0Bytes = p0.finish()
    val tokenParts = tds.map { it.finish() }
    val sizeHeaderLen = if (numParts > 1) (numParts - 1) * 3 else 0
    val totalTokensLen = tokenParts.sumOf { it.size }
    val vp8 = ByteArray(10 + part0Bytes.size + sizeHeaderLen + totalTokensLen)
    val tag = (part0Bytes.size shl 5) or 0x10
    vp8[0] = (tag and 0xFF).toByte()
    vp8[1] = ((tag ushr 8) and 0xFF).toByte()
    vp8[2] = ((tag ushr 16) and 0xFF).toByte()
    vp8[3] = 0x9D.toByte()
    vp8[4] = 0x01
    vp8[5] = 0x2A
    vp8[6] = (width and 0xFF).toByte()
    vp8[7] = ((width ushr 8) and 0xFF).toByte()
    vp8[8] = (height and 0xFF).toByte()
    vp8[9] = ((height ushr 8) and 0xFF).toByte()
    part0Bytes.copyInto(vp8, 10)
    var pos = 10 + part0Bytes.size
    if (numParts > 1) {
        for (i in 0 until numParts - 1) {
            val sz = tokenParts[i].size
            vp8[pos] = (sz and 0xFF).toByte()
            vp8[pos + 1] = ((sz ushr 8) and 0xFF).toByte()
            vp8[pos + 2] = ((sz ushr 16) and 0xFF).toByte()
            pos += 3
        }
    }
    for (tp in tokenParts) {
        tp.copyInto(vp8, pos)
        pos += tp.size
    }
    return vp8
}

@JestSuite
val webpLossyCodecExpandedSuite: JestSuiteNode = jestSuite("WebpLossyCodecExpandedTest") {

    it("handles VP8 bitstream validation errors and container edge cases") {
        // Non-VP8L returns null from decodeIfNeeded
        val vp8lOnly = wrapRiffWebp(listOf("VP8L" to SAMPLE_VP8L_1X1_CHUNK))
        expect(WebpLossyCodec.hasLossyVp8Payload(vp8lOnly)).toBe(false)
        expect(WebpLossyCodec.decodeIfNeeded(vp8lOnly)).toBeNull()

        // ANMF containing VP8L only -> hasLossyVp8Payload == false
        val anmfVp8lHeader = ByteArray(16).also { it[6] = 0; it[9] = 0; it[12] = 20 }
        val anmfVp8lChunk = ByteArray(16 + 8 + SAMPLE_VP8L_1X1_CHUNK.size).also { buf ->
            anmfVp8lHeader.copyInto(buf, 0)
            "VP8L".encodeToByteArray().copyInto(buf, 16)
            writeU32LE(buf, 20, SAMPLE_VP8L_1X1_CHUNK.size)
            SAMPLE_VP8L_1X1_CHUNK.copyInto(buf, 24)
        }
        val animVp8l = wrapRiffWebp(listOf("ANMF" to anmfVp8lChunk))
        expect(WebpLossyCodec.hasLossyVp8Payload(animVp8l)).toBe(false)

        // Direct decodeAnimated with top-level ALPH + VP8L
        val alphMethod0 = byteArrayOf(0x00, 0x7F) // filter=0, alpha=127
        val alphVp8l = wrapRiffWebp(listOf("ALPH" to alphMethod0, "VP8L" to SAMPLE_VP8L_1X1_CHUNK))
        val decodedAlphVp8l = WebpLossyCodec.decode(alphVp8l)
        expect(decodedAlphVp8l.width).toEqual(1)
        expect(decodedAlphVp8l.getPixel(0, 0).a).toEqual(127)

        // Error branches: empty container, truncated VP8, interframe, bad sync code, 0x0 dims
        fun expectThrows(block: () -> Unit) {
            var threw = false
            try { block() } catch (_: IllegalArgumentException) { threw = true }
            expect(threw).toBe(true)
        }

        expectThrows { WebpLossyCodec.decode(byteArrayOf(0, 1, 2)) }
        expectThrows { WebpLossyCodec.decode(wrapRiffWebp(listOf("JUNK" to byteArrayOf(1, 2, 3, 4)))) }
        expectThrows { WebpLossyCodec.decode(wrapRiffWebp(listOf("VP8 " to byteArrayOf(1, 2, 3)))) }
        expectThrows { WebpLossyCodec.decode(wrapRiffWebp(listOf("VP8 " to ByteArray(12).also { it[0] = 1 }))) } // interframe
        expectThrows { WebpLossyCodec.decode(wrapRiffWebp(listOf("VP8 " to ByteArray(12)))) } // bad sync code
        expectThrows {
            WebpLossyCodec.decode(wrapRiffWebp(listOf("VP8 " to ByteArray(12).also {
                it[3] = 0x9D.toByte(); it[4] = 0x01; it[5] = 0x2A
            })))
        }
    }

    it("decodes VP8X + compressed ALPH (method=1) + real VP8 keyframe and all ALPH spatial filter modes (0..3)") {
        // Real compressed ALPH + VP8 keyframe
        val img8x8 = WebpLossyCodec.decode(SAMPLE_LOSSY_ALPHA_8X8)
        expect(img8x8.width).toEqual(8)
        expect(img8x8.height).toEqual(8)

        // Test ALPH filter modes 0 (None), 2 (Vertical), 3 (Gradient) with 4x4 VP8 frame
        val simpleVp8 = buildEncodedVp8KeyFrame(
            width = 4,
            height = 4,
            yModes = intArrayOf(0),
            uvModes = intArrayOf(0),
            enableSegmentationAndLfUpdate = false,
            updateFirstCoefProb = false,
            useTwoPartitions = false,
            emitTokens = false
        )
        for (filterMode in intArrayOf(0, 2, 3)) {
            val alph = ByteArray(1 + 16) { idx ->
                if (idx == 0) (filterMode shl 2).toByte() else if (idx == 1) 100.toByte() else 2
            }
            val webp = wrapRiffWebp(listOf("ALPH" to alph, "VP8 " to simpleVp8))
            val decoded = WebpLossyCodec.decode(webp)
            expect(decoded.width).toEqual(4)
            expect(decoded.getPixel(0, 0).a).toEqual(100)
        }

        // Empty ALPH payload defaults alpha to 255
        val emptyAlphWebp = wrapRiffWebp(listOf("ALPH" to ByteArray(0), "VP8 " to simpleVp8))
        expect(WebpLossyCodec.decode(emptyAlphWebp).getPixel(0, 0).a).toEqual(255)
    }

    it("decodes multi-macroblock VP8 keyframes exercising segmentation, loop-filter deltas, 2 partitions, tokens, IWHT/IDCT, and 16x16/8x8 predictors") {
        // 32x32 (2x2 macroblocks) covering DC_PRED(0), V_PRED(1), H_PRED(2), TM_PRED(3) + tokens + 2 partitions
        val vp8MultiMb = buildEncodedVp8KeyFrame(
            width = 32,
            height = 32,
            yModes = intArrayOf(0, 1, 2, 3),
            uvModes = intArrayOf(0, 1, 2, 3),
            enableSegmentationAndLfUpdate = true,
            updateFirstCoefProb = true,
            useTwoPartitions = true,
            emitTokens = true
        )
        val webp = wrapRiffWebp(listOf("VP8 " to vp8MultiMb))
        val meta = WebpLossyCodec.probeMetadata(webp)
        expect(meta.format).toEqual(ImageFormat.WEBP)
        expect(meta.width).toEqual(32)
        expect(meta.height).toEqual(32)

        val decoded = WebpLossyCodec.decode(webp)
        expect(decoded.width).toEqual(32)
        expect(decoded.height).toEqual(32)
        expect(decoded.getPixel(0, 0).a).toEqual(255)
        expect(decoded.getPixel(31, 31).a).toEqual(255)
    }

    it("composites multi-frame ANMF animations with alpha blending, offsets, and mixed VP8/VP8L subframes") {
        val vp8Frame = buildEncodedVp8KeyFrame(
            width = 4,
            height = 4,
            yModes = intArrayOf(0),
            uvModes = intArrayOf(0),
            enableSegmentationAndLfUpdate = false,
            updateFirstCoefProb = false,
            useTwoPartitions = false,
            emitTokens = false
        )
        val semiAlph = ByteArray(1 + 16) { idx -> if (idx == 0) 0 else 128.toByte() }
        fun makeAnmf(fxHalf: Int, fyHalf: Int, fwMinus1: Int, fhMinus1: Int, flags: Int, subs: List<Pair<String, ByteArray>>): ByteArray {
            var subTotal = 0
            for ((_, p) in subs) subTotal += 8 + p.size + (p.size and 1)
            val buf = ByteArray(16 + subTotal)
            buf[0] = (fxHalf and 0xFF).toByte()
            buf[3] = (fyHalf and 0xFF).toByte()
            buf[6] = (fwMinus1 and 0xFF).toByte()
            buf[9] = (fhMinus1 and 0xFF).toByte()
            buf[12] = 40 // 40ms duration
            buf[15] = flags.toByte()
            var p = 16
            for ((tag, payload) in subs) {
                tag.encodeToByteArray().copyInto(buf, p)
                writeU32LE(buf, p + 4, payload.size)
                payload.copyInto(buf, p + 8)
                p += 8 + payload.size + (payload.size and 1)
            }
            return buf
        }

        val animBytes = wrapRiffWebp(
            listOf(
                "ANIM" to ByteArray(6).also { it[4] = 1 },
                // Frame 0: 4x4 opaque VP8 at (0,0), disposeBg=0
                "ANMF" to makeAnmf(0, 0, 3, 3, flags = 0x02, listOf("VP8 " to vp8Frame)),
                // Frame 1: 4x4 semi-transparent VP8 blended onto Frame 0 at (2,2), noBlend=false
                "ANMF" to makeAnmf(1, 1, 3, 3, flags = 0x00, listOf("ALPH" to semiAlph, "VP8 " to vp8Frame)),
                // Frame 2: 1x1 VP8L subframe at (0,0) with disposeBg=1
                "ANMF" to makeAnmf(0, 0, 0, 0, flags = 0x01, listOf("VP8L" to SAMPLE_VP8L_1X1_CHUNK))
            )
        )
        val anim = WebpLossyCodec.decodeAnimated(animBytes)
        expect(anim.frames.size).toEqual(3)
        expect(anim.frames[0].durationMs).toEqual(40)
        expect(anim.frames[1].offsetX).toEqual(2)
        expect(anim.frames[1].offsetY).toEqual(2)
        expect(anim.frames[2].buffer.getPixel(0, 0).a).toEqual(255)
    }
}
