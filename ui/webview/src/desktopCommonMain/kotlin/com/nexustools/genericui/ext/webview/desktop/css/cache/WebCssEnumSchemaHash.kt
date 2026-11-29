package com.nexustools.genericui.ext.webview.desktop.css.cache

import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.AlignSelf
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.bootstrap.FontWeight
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.bootstrap.TextAlignment
import com.nexustools.genericui.enums.bootstrap.TextOverflow
import com.nexustools.genericui.enums.bootstrap.TextTransform
import com.nexustools.genericui.enums.css.CalcFunctionKind
import com.nexustools.genericui.enums.css.CalcOperator
import com.nexustools.genericui.enums.css.CssAlignContent
import com.nexustools.genericui.enums.css.CssAnimationDirection
import com.nexustools.genericui.enums.css.CssAnimationFillMode
import com.nexustools.genericui.enums.css.CssAnimationPlayState
import com.nexustools.genericui.enums.css.CssBackgroundAttachment
import com.nexustools.genericui.enums.css.CssBackgroundClip
import com.nexustools.genericui.enums.css.CssBackgroundOrigin
import com.nexustools.genericui.enums.css.CssBackgroundRepeat
import com.nexustools.genericui.enums.css.CssBackgroundSizeKeyword
import com.nexustools.genericui.enums.css.CssBorderCollapse
import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.enums.css.CssBoxSizing
import com.nexustools.genericui.enums.css.CssClear
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssFloat
import com.nexustools.genericui.enums.css.CssFontStyle
import com.nexustools.genericui.enums.css.CssGenericFontFamily
import com.nexustools.genericui.enums.css.CssGridAutoFlow
import com.nexustools.genericui.enums.css.CssJustifyItems
import com.nexustools.genericui.enums.css.CssJustifySelf
import com.nexustools.genericui.enums.css.CssListStyleType
import com.nexustools.genericui.enums.css.CssPointerEvents
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.css.CssPositionEdge
import com.nexustools.genericui.enums.css.CssTextDecoration
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.enums.css.CssUserSelect
import com.nexustools.genericui.enums.css.CssVerticalAlign
import com.nexustools.genericui.enums.css.CssVisibility
import com.nexustools.genericui.enums.css.CssWhiteSpace
import com.nexustools.genericui.enums.css.CssWordBreak
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.style.css.CssAttributeOperator
import com.nexustools.genericui.style.css.CssProperty
import com.nexustools.genericui.style.gradient.Gradient.RadialGradientShape

/**
 * Pure-Kotlin CRC32C (Castagnoli) and SHA-256 primitives plus the deterministic [enumSchemaHash]
 * computed over all GenericUI `:common` CSS enum names and ordinals used by the `GUIC` binary codec.
 */
object WebCssEnumSchemaHash {

    private const val CRC32C_POLY = 0x82F63B78.toInt()

    private val CRC32C_TABLE: IntArray = IntArray(256) { idx ->
        var crc = idx
        for (bit in 0 until 8) {
            crc = if ((crc and 1) != 0) {
                (crc ushr 1) xor CRC32C_POLY
            } else {
                crc ushr 1
            }
        }
        crc
    }

    private val SHA256_K: IntArray = intArrayOf(
        0x428a2f98, 0x71374491, 0xb5c0fbcf.toInt(), 0xe9b5dba5.toInt(),
        0x3956c25b, 0x59f111f1, 0x923f82a4.toInt(), 0xab1c5ed5.toInt(),
        0xd807aa98.toInt(), 0x12835b01, 0x243185be, 0x550c7dc3,
        0x72be5d74, 0x80deb1fe.toInt(), 0x9bdc06a7.toInt(), 0xc19bf174.toInt(),
        0xe49b69c1.toInt(), 0xefbe4786.toInt(), 0x0fc19dc6, 0x240ca1cc,
        0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
        0x983e5152.toInt(), 0xa831c66d.toInt(), 0xb00327c8.toInt(), 0xbf597fc7.toInt(),
        0xc6e00bf3.toInt(), 0xd5a79147.toInt(), 0x06ca6351, 0x14292967,
        0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13,
        0x650a7354, 0x766a0abb, 0x81c2c92e.toInt(), 0x92722c85.toInt(),
        0xa2bfe8a1.toInt(), 0xa81a664b.toInt(), 0xc24b8b70.toInt(), 0xc76c51a3.toInt(),
        0xd192e819.toInt(), 0xd6990624.toInt(), 0xf40e3585.toInt(), 0x106aa070,
        0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5,
        0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
        0x748f82ee, 0x78a5636f, 0x84c87814.toInt(), 0x8cc70208.toInt(),
        0x90befffa.toInt(), 0xa4506ceb.toInt(), 0xbef9a3f7.toInt(), 0xc67178f2.toInt()
    )

    private val HEX_CHARS = "0123456789abcdef".toCharArray()

    const val COMPILER_REVISION: Int = 3

    /**
     * Schema fingerprint over `CssProperty`, `CssUnit`, and all CSS enum ordinals/names.
     * Any enum reorder or addition invalidates persisted `GUIC` cache entries automatically.
     */
    val enumSchemaHash: Int by lazy {
        val sb = StringBuilder(4096)
        sb.append("CompilerRevision:").append(COMPILER_REVISION).append('\n')
        appendEnum(sb, "CssProperty", CssProperty.entries)
        appendEnum(sb, "CssUnit", CssUnit.entries)
        appendEnum(sb, "CalcFunctionKind", CalcFunctionKind.entries)
        appendEnum(sb, "CalcOperator", CalcOperator.entries)
        appendEnum(sb, "CssAlignContent", CssAlignContent.entries)
        appendEnum(sb, "CssAnimationDirection", CssAnimationDirection.entries)
        appendEnum(sb, "CssAnimationFillMode", CssAnimationFillMode.entries)
        appendEnum(sb, "CssAnimationPlayState", CssAnimationPlayState.entries)
        appendEnum(sb, "CssBackgroundAttachment", CssBackgroundAttachment.entries)
        appendEnum(sb, "CssBackgroundClip", CssBackgroundClip.entries)
        appendEnum(sb, "CssBackgroundOrigin", CssBackgroundOrigin.entries)
        appendEnum(sb, "CssBackgroundRepeat", CssBackgroundRepeat.entries)
        appendEnum(sb, "CssBackgroundSizeKeyword", CssBackgroundSizeKeyword.entries)
        appendEnum(sb, "CssBorderCollapse", CssBorderCollapse.entries)
        appendEnum(sb, "CssBorderStyle", CssBorderStyle.entries)
        appendEnum(sb, "CssBoxSizing", CssBoxSizing.entries)
        appendEnum(sb, "CssClear", CssClear.entries)
        appendEnum(sb, "CssCursor", CssCursor.entries)
        appendEnum(sb, "CssDisplay", CssDisplay.entries)
        appendEnum(sb, "CssFloat", CssFloat.entries)
        appendEnum(sb, "CssFontStyle", CssFontStyle.entries)
        appendEnum(sb, "CssGenericFontFamily", CssGenericFontFamily.entries)
        appendEnum(sb, "CssGridAutoFlow", CssGridAutoFlow.entries)
        appendEnum(sb, "CssJustifyItems", CssJustifyItems.entries)
        appendEnum(sb, "CssJustifySelf", CssJustifySelf.entries)
        appendEnum(sb, "CssListStyleType", CssListStyleType.entries)
        appendEnum(sb, "CssPointerEvents", CssPointerEvents.entries)
        appendEnum(sb, "CssPosition", CssPosition.entries)
        appendEnum(sb, "CssPositionEdge", CssPositionEdge.entries)
        appendEnum(sb, "CssTextDecoration", CssTextDecoration.entries)
        appendEnum(sb, "CssUserSelect", CssUserSelect.entries)
        appendEnum(sb, "CssVerticalAlign", CssVerticalAlign.entries)
        appendEnum(sb, "CssVisibility", CssVisibility.entries)
        appendEnum(sb, "CssWhiteSpace", CssWhiteSpace.entries)
        appendEnum(sb, "CssWordBreak", CssWordBreak.entries)
        appendEnum(sb, "AlignItems", AlignItems.entries)
        appendEnum(sb, "AlignSelf", AlignSelf.entries)
        appendEnum(sb, "FlexDirection", FlexDirection.entries)
        appendEnum(sb, "FlexWrap", FlexWrap.entries)
        appendEnum(sb, "FontWeight", FontWeight.entries)
        appendEnum(sb, "JustifyContent", JustifyContent.entries)
        appendEnum(sb, "OverflowBehavior", OverflowBehavior.entries)
        appendEnum(sb, "TextAlignment", TextAlignment.entries)
        appendEnum(sb, "TextOverflow", TextOverflow.entries)
        appendEnum(sb, "TextTransform", TextTransform.entries)
        appendEnum(sb, "ObjectFit", ObjectFit.entries)
        appendEnum(sb, "CssAttributeOperator", CssAttributeOperator.entries)
        appendEnum(sb, "RadialGradientShape", RadialGradientShape.entries)
        crc32c(sb.toString().encodeToByteArray())
    }

    private fun <E : Enum<E>> appendEnum(sb: StringBuilder, label: String, entries: List<E>) {
        sb.append(label).append('{')
        for (entry in entries) {
            sb.append(entry.ordinal).append(':').append(entry.name).append(';')
        }
        sb.append("}\n")
    }

    /**
     * Computes Castagnoli CRC32C checksum over `bytes[offset until offset + length]`.
     */
    fun crc32c(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset): Int {
        var crc = 0xFFFFFFFF.toInt()
        val end = (offset + length).coerceAtMost(bytes.size)
        for (i in offset.coerceAtLeast(0) until end) {
            val b = bytes[i].toInt() and 0xFF
            crc = (crc ushr 8) xor CRC32C_TABLE[(crc xor b) and 0xFF]
        }
        return crc xor 0xFFFFFFFF.toInt()
    }

    /**
     * Computes 32-byte SHA-256 digest of [bytes] using pure Kotlin (shared across JVM & MinGW Native).
     */
    fun sha256Bytes(bytes: ByteArray): ByteArray {
        val bitLen = bytes.size.toLong() * 8L
        val padZeroLen = ((55 - bytes.size) % 64 + 64) % 64
        val totalLen = bytes.size + 1 + padZeroLen + 8
        val padded = ByteArray(totalLen)
        bytes.copyInto(padded)
        padded[bytes.size] = 0x80.toByte()
        for (k in 0 until 8) {
            padded[totalLen - 1 - k] = ((bitLen ushr (k * 8)) and 0xFFL).toByte()
        }

        var h0 = 0x6a09e667
        var h1 = 0xbb67ae85.toInt()
        var h2 = 0x3c6ef372
        var h3 = 0xa54ff53a.toInt()
        var h4 = 0x510e527f
        var h5 = 0x9b05688c.toInt()
        var h6 = 0x1f83d9ab
        var h7 = 0x5be0cd19

        val w = IntArray(64)
        var chunk = 0
        while (chunk < totalLen) {
            for (t in 0 until 16) {
                val base = chunk + t * 4
                w[t] = ((padded[base].toInt() and 0xFF) shl 24) or
                    ((padded[base + 1].toInt() and 0xFF) shl 16) or
                    ((padded[base + 2].toInt() and 0xFF) shl 8) or
                    (padded[base + 3].toInt() and 0xFF)
            }
            for (t in 16 until 64) {
                val s0 = (w[t - 15].rotateRight(7)) xor (w[t - 15].rotateRight(18)) xor (w[t - 15] ushr 3)
                val s1 = (w[t - 2].rotateRight(17)) xor (w[t - 2].rotateRight(19)) xor (w[t - 2] ushr 10)
                w[t] = w[t - 16] + s0 + w[t - 7] + s1
            }

            var a = h0
            var b = h1
            var c = h2
            var d = h3
            var e = h4
            var f = h5
            var g = h6
            var h = h7

            for (t in 0 until 64) {
                val s1 = e.rotateRight(6) xor e.rotateRight(11) xor e.rotateRight(25)
                val ch = (e and f) xor (e.inv() and g)
                val temp1 = h + s1 + ch + SHA256_K[t] + w[t]
                val s0 = a.rotateRight(2) xor a.rotateRight(13) xor a.rotateRight(22)
                val maj = (a and b) xor (a and c) xor (b and c)
                val temp2 = s0 + maj
                h = g
                g = f
                f = e
                e = d + temp1
                d = c
                c = b
                b = a
                a = temp1 + temp2
            }

            h0 += a
            h1 += b
            h2 += c
            h3 += d
            h4 += e
            h5 += f
            h6 += g
            h7 += h
            chunk += 64
        }

        val out = ByteArray(32)
        val hs = intArrayOf(h0, h1, h2, h3, h4, h5, h6, h7)
        for (idx in 0 until 8) {
            val v = hs[idx]
            out[idx * 4] = ((v ushr 24) and 0xFF).toByte()
            out[idx * 4 + 1] = ((v ushr 16) and 0xFF).toByte()
            out[idx * 4 + 2] = ((v ushr 8) and 0xFF).toByte()
            out[idx * 4 + 3] = (v and 0xFF).toByte()
        }
        return out
    }

    /**
     * Computes lowercase hex-encoded SHA-256 digest of [bytes].
     */
    fun sha256Hex(bytes: ByteArray): String = bytesToHex(sha256Bytes(bytes))

    /**
     * Converts raw [bytes] into lowercase hex.
     */
    fun bytesToHex(bytes: ByteArray): String {
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = HEX_CHARS[v ushr 4]
            out[i * 2 + 1] = HEX_CHARS[v and 0x0F]
        }
        return out.concatToString()
    }

    /**
     * Parses a 64-char hex SHA-256 string into 32 raw bytes, returning null if malformed.
     */
    fun hexToBytesOrNull(hex: String): ByteArray? {
        if (hex.length != 64) return null
        val out = ByteArray(32)
        for (i in 0 until 32) {
            val hi = hexDigit(hex[i * 2])
            val lo = hexDigit(hex[i * 2 + 1])
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    private fun hexDigit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }
}
