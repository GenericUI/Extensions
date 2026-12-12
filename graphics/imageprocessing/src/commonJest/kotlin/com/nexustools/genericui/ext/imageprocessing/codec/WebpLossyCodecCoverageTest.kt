package com.nexustools.genericui.ext.imageprocessing.codec

import com.nexustools.genericui.image.ImageFormat
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class CovVp8BoolEncoder {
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
            bottom = bottom shl 1
            if (--bitCount == 0) {
                if ((bottom and (1L shl 32)) != 0L) {
                    addOneToOutput()
                }
                out.add(((bottom ushr 24) and 0xFF).toByte())
                bottom = bottom and 0x00FFFFFFL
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

private val COV_KF_YMODE_TREE = intArrayOf(-4, 2, 4, 6, -0, -1, -2, -3)
private val COV_UV_MODE_TREE = intArrayOf(-0, 2, -1, 4, -2, -3)
private val COV_BMODE_TREE = intArrayOf(
    -0, 2, -1, 4, -2, 6, 8, 12, -3, 10, -5, -6, -4, 14, -7, 16, -8, -9
)
private val COV_COEFF_TREE = intArrayOf(
    -11, 2, -0, 4, -1, 6, 8, 12, -2, 10, -3, -4, 14, 16, -5, -6, 18, 20, -7, -8, -9, -10
)
private val COV_KF_YMODE_PROBS = intArrayOf(145, 156, 163, 128)
private val COV_KF_UV_MODE_PROBS = intArrayOf(142, 114, 183)
private val COV_Y2_P0_CTX0 = intArrayOf(198, 35, 237, 223, 193, 187, 162, 160, 145, 155, 62)
private val COV_Y2_P0_CTX1 = intArrayOf(131, 45, 198, 221, 172, 176, 220, 157, 252, 221, 1)
private val COV_Y2_P1_CTX1 = intArrayOf(184, 141, 234, 253, 222, 220, 255, 199, 128, 128, 128)
private val COV_Y1_B1_CTX0 = intArrayOf(253, 136, 254, 255, 228, 219, 128, 128, 128, 128, 128)
private val COV_Y1_B1_CTX1 = intArrayOf(189, 129, 242, 255, 227, 213, 255, 219, 128, 128, 128)
private val COV_Y1_B0_B3_CTX0 = intArrayOf(202, 24, 213, 235, 186, 191, 220, 160, 240, 175, 255)
private val COV_Y1_B0_B3_CTX1 = intArrayOf(126, 38, 182, 232, 169, 184, 228, 174, 255, 187, 128)
private val COV_UV_B0_CTX0 = intArrayOf(253, 9, 248, 251, 207, 208, 255, 192, 128, 128, 128)
private val COV_UV_B0_CTX1 = intArrayOf(175, 13, 224, 243, 193, 185, 249, 198, 255, 255, 128)
private val COV_UV_B1_CTX1 = intArrayOf(239, 90, 244, 250, 211, 209, 255, 255, 128, 128, 128)
private val COV_KF_BMODE_PROB = arrayOf(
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

private val COV_COEF_UPDATE_PROBS = arrayOf(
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

private fun wrapVp8Riff(vp8Payload: ByteArray): ByteArray {
    val bodySize = 4 + 8 + vp8Payload.size + (vp8Payload.size and 1)
    val out = ByteArray(8 + bodySize)
    "RIFF".encodeToByteArray().copyInto(out, 0)
    out[4] = (bodySize and 0xFF).toByte()
    out[5] = ((bodySize ushr 8) and 0xFF).toByte()
    out[6] = ((bodySize ushr 16) and 0xFF).toByte()
    out[7] = ((bodySize ushr 24) and 0xFF).toByte()
    "WEBP".encodeToByteArray().copyInto(out, 8)
    "VP8 ".encodeToByteArray().copyInto(out, 12)
    out[16] = (vp8Payload.size and 0xFF).toByte()
    out[17] = ((vp8Payload.size ushr 8) and 0xFF).toByte()
    out[18] = ((vp8Payload.size ushr 16) and 0xFF).toByte()
    out[19] = ((vp8Payload.size ushr 24) and 0xFF).toByte()
    vp8Payload.copyInto(out, 20)
    return out
}

@JestSuite
val webpLossyCodecCoverageSuite: JestSuiteNode = jestSuite("WebpLossyCodecCoverageTest") {

    it("decodes multi-partition VP8 frame with all 16x16 and 8x8 prediction modes, non-zero Y2/Y1/UV coefficients, and skip flags") {
        // 32x32 frame (2x2 macroblocks) with 2 token partitions (mby=0 -> td0, mby=1 -> td1)
        val width = 32
        val height = 32
        val p0 = CovVp8BoolEncoder()
        p0.writeLiteral(0, 1) // colorSpace
        p0.writeLiteral(0, 1) // clampingType
        p0.writeBit(false) // segEnabled
        p0.writeBit(false) // simpleFilter
        p0.writeLiteral(0, 6) // loopFilterLevel
        p0.writeLiteral(0, 3) // sharpness
        p0.writeBit(false) // lfDeltaEnabled
        p0.writeLiteral(1, 2) // log2NbrPartitions = 1 -> 2 partitions
        p0.writeLiteral(12, 7) // baseYAcQi
        repeat(5) { p0.writeBit(false) }
        p0.writeBit(false) // refresh golden/altref
        for (t in 0 until 4) for (b in 0 until 8) for (c in 0 until 3) for (p in 0 until 11) {
            p0.writeBool(COV_COEF_UPDATE_PROBS[t][b][c][p], 0)
        }
        p0.writeBit(true) // mbNoSkipCoeff = true
        p0.writeLiteral(128, 8) // probSkipFalse

        val td0 = CovVp8BoolEncoder()
        val td1 = CovVp8BoolEncoder()
        // 4 MBs exercising yModes: DC_PRED(0), V_PRED(1), H_PRED(2), TM_PRED(3)
        // and uvModes: DC_PRED(0), V_PRED(1), H_PRED(2), TM_PRED(3)
        val yModes = intArrayOf(0, 1, 2, 3)
        val uvModes = intArrayOf(0, 1, 2, 3)
        val skipFlags = booleanArrayOf(false, false, false, true)
        val topY2 = IntArray(2)

        for (mby in 0 until 2) {
            val td = if (mby == 0) td0 else td1
            var leftY2 = 0
            for (mbx in 0 until 2) {
                val mbIdx = mby * 2 + mbx
                p0.writeBool(128, if (skipFlags[mbIdx]) 1 else 0)
                p0.writeTree(COV_KF_YMODE_TREE, COV_KF_YMODE_PROBS, yModes[mbIdx])
                p0.writeTree(COV_UV_MODE_TREE, COV_KF_UV_MODE_PROBS, uvModes[mbIdx])

                if (!skipFlags[mbIdx]) {
                    // Y2 block: emit DCT_1 (+1) on MB 0 to exercise iwht4x4 & idct4x4Add; EOB on others
                    val y2Ctx = (leftY2 + topY2[mbx]).coerceIn(0, 2)
                    val y2Probs = if (y2Ctx == 0) COV_Y2_P0_CTX0 else COV_Y2_P0_CTX1
                    if (mbIdx == 0) {
                        td.writeTree(COV_COEFF_TREE, y2Probs, 1) // DCT_1
                        td.writeBit(false) // positive
                        td.writeTree(COV_COEFF_TREE, COV_Y2_P1_CTX1, 11) // EOB at coeff 1
                        leftY2 = 1
                        topY2[mbx] = 1
                    } else {
                        td.writeTree(COV_COEFF_TREE, y2Probs, 11)
                        leftY2 = 0
                        topY2[mbx] = 0
                    }
                    // 16 Y1 blocks (EOB)
                    repeat(16) {
                        td.writeTree(COV_COEFF_TREE, COV_Y1_B1_CTX0, 11)
                    }
                    // 8 UV blocks: emit DCT_1 on first U block of MB 0
                    for (uvIdx in 0 until 8) {
                        if (mbIdx == 0 && uvIdx == 0) {
                            td.writeTree(COV_COEFF_TREE, COV_UV_B0_CTX0, 1) // DCT_1
                            td.writeBit(true) // negative
                            td.writeTree(COV_COEFF_TREE, COV_UV_B1_CTX1, 11) // EOB at coeff 1
                        } else {
                            val p = if (mbIdx == 0 && (uvIdx == 1 || uvIdx == 2)) COV_UV_B0_CTX1 else COV_UV_B0_CTX0
                            td.writeTree(COV_COEFF_TREE, p, 11)
                        }
                    }
                }
            }
        }

        val part0Bytes = p0.finish()
        val p1Bytes = td0.finish()
        val p2Bytes = td1.finish()
        val vp8 = ByteArray(10 + part0Bytes.size + 3 + p1Bytes.size + p2Bytes.size)
        val tag = (part0Bytes.size shl 5) or 0x10
        vp8[0] = (tag and 0xFF).toByte()
        vp8[1] = ((tag ushr 8) and 0xFF).toByte()
        vp8[2] = ((tag ushr 16) and 0xFF).toByte()
        vp8[3] = 0x9D.toByte(); vp8[4] = 0x01; vp8[5] = 0x2A
        vp8[6] = (width and 0xFF).toByte(); vp8[7] = ((width ushr 8) and 0xFF).toByte()
        vp8[8] = (height and 0xFF).toByte(); vp8[9] = ((height ushr 8) and 0xFF).toByte()
        var pos = 10
        part0Bytes.copyInto(vp8, pos); pos += part0Bytes.size
        // 3-byte LE size of partition 1
        vp8[pos] = (p1Bytes.size and 0xFF).toByte()
        vp8[pos + 1] = ((p1Bytes.size ushr 8) and 0xFF).toByte()
        vp8[pos + 2] = ((p1Bytes.size ushr 16) and 0xFF).toByte()
        pos += 3
        p1Bytes.copyInto(vp8, pos); pos += p1Bytes.size
        p2Bytes.copyInto(vp8, pos)

        val webp = wrapVp8Riff(vp8)
        val meta = WebpLossyCodec.probeMetadata(webp)
        expect(meta.format).toEqual(ImageFormat.WEBP)
        val decoded = WebpLossyCodec.decode(webp)
        expect(decoded.width).toEqual(32)
        expect(decoded.height).toEqual(32)
        expect(decoded.getPixel(0, 0).a).toEqual(255)
    }

    it("decodes B_PRED across all 10 intra 4x4 subblock modes and DCT_0/DCT_2..4 tokens") {
        val width = 16
        val height = 16
        val p0 = CovVp8BoolEncoder()
        p0.writeLiteral(0, 1)
        p0.writeLiteral(0, 1)
        p0.writeBit(false) // segEnabled
        p0.writeBit(false) // simpleFilter
        p0.writeLiteral(0, 6) // lfLevel
        p0.writeLiteral(0, 3) // sharpness
        p0.writeBit(false) // lfDeltaEnabled
        p0.writeLiteral(0, 2) // 1 partition
        p0.writeLiteral(10, 7) // baseQi
        repeat(5) { p0.writeBit(false) }
        p0.writeBit(false) // refresh
        for (t in 0 until 4) for (b in 0 until 8) for (c in 0 until 3) for (p in 0 until 11) {
            p0.writeBool(COV_COEF_UPDATE_PROBS[t][b][c][p], 0)
        }
        p0.writeBit(false) // mbNoSkipCoeff

        // Single MB using B_PRED with all 10 modes 0..9 across its 16 4x4 subblocks
        p0.writeTree(COV_KF_YMODE_TREE, COV_KF_YMODE_PROBS, 4) // B_PRED
        val leftModes = IntArray(4) { 0 }
        val topModes = IntArray(4) { 0 }
        val subModes = IntArray(16)
        for (sbY in 0 until 4) {
            for (sbX in 0 until 4) {
                val idx = sbY * 4 + sbX
                val above = if (sbY == 0) topModes[sbX] else subModes[(sbY - 1) * 4 + sbX]
                val left = if (sbX == 0) leftModes[sbY] else subModes[idx - 1]
                val mode = idx % 10 // covers B_DC_PRED(0) through B_HU_PRED(9)
                subModes[idx] = mode
                p0.writeTree(COV_BMODE_TREE, COV_KF_BMODE_PROB[above][left], mode)
            }
        }
        p0.writeTree(COV_UV_MODE_TREE, COV_KF_UV_MODE_PROBS, 3) // TM_PRED

        val td = CovVp8BoolEncoder()
        // Subblock 0: emit DCT_0 at coeff 0, then DCT_2 (+2) at coeff 1 (type 3, band 1, ctx 0), then EOB at coeff 2 (type 3, band 2, ctx 2)
        td.writeTree(COV_COEFF_TREE, COV_Y1_B0_B3_CTX0, 0) // DCT_0 (ctx -> 0, nodeStart -> 2)
        td.writeTree(COV_COEFF_TREE, intArrayOf(1, 112, 230, 250, 199, 191, 247, 159, 255, 255, 128), 2, startIdx = 2) // DCT_2
        td.writeBit(false) // positive (+2)
        // coeff 2 uses type 3, band 2, ctx 2 -> write EOB
        td.writeTree(COV_COEFF_TREE, intArrayOf(24, 71, 130, 219, 154, 170, 243, 182, 255, 255, 128), 11)
        // Remaining 15 Y1 subblocks: EOB
        for (sb in 1 until 16) {
            val ctx = if (sb == 1 || sb == 4) 1 else 0
            val probs = if (ctx == 0) COV_Y1_B0_B3_CTX0 else COV_Y1_B0_B3_CTX1
            td.writeTree(COV_COEFF_TREE, probs, 11)
        }
        // 8 UV blocks: EOB
        repeat(8) {
            td.writeTree(COV_COEFF_TREE, COV_UV_B0_CTX0, 11)
        }

        val part0Bytes = p0.finish()
        val tokenBytes = td.finish()
        val vp8 = ByteArray(10 + part0Bytes.size + tokenBytes.size)
        val tag = (part0Bytes.size shl 5) or 0x10
        vp8[0] = (tag and 0xFF).toByte()
        vp8[1] = ((tag ushr 8) and 0xFF).toByte()
        vp8[2] = ((tag ushr 16) and 0xFF).toByte()
        vp8[3] = 0x9D.toByte(); vp8[4] = 0x01; vp8[5] = 0x2A
        vp8[6] = (width and 0xFF).toByte(); vp8[7] = ((width ushr 8) and 0xFF).toByte()
        vp8[8] = (height and 0xFF).toByte(); vp8[9] = ((height ushr 8) and 0xFF).toByte()
        part0Bytes.copyInto(vp8, 10)
        tokenBytes.copyInto(vp8, 10 + part0Bytes.size)

        val decoded = WebpLossyCodec.decode(wrapVp8Riff(vp8))
        expect(decoded.width).toEqual(16)
        expect(decoded.height).toEqual(16)
        expect(decoded.getPixel(0, 0).a).toEqual(255)
    }
}
