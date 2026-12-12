package com.nexustools.genericui.ext.imageprocessing.context2d

import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.abs

private fun writeU16BE(buf: ByteArray, off: Int, v: Int) {
    buf[off] = ((v ushr 8) and 0xFF).toByte()
    buf[off + 1] = (v and 0xFF).toByte()
}

private fun writeU32BE(buf: ByteArray, off: Int, v: Int) {
    buf[off] = ((v ushr 24) and 0xFF).toByte()
    buf[off + 1] = ((v ushr 16) and 0xFF).toByte()
    buf[off + 2] = ((v ushr 8) and 0xFF).toByte()
    buf[off + 3] = (v and 0xFF).toByte()
}

private fun buildSfntFontWithRangeOffsetAndOtfMagic(
    magic: Int,
    useFormat12: Boolean
): ByteArray {
    // Tables: head (54), hhea (36), maxp (6), hmtx (8), cmap
    val numTables = 5
    val dirSize = 12 + numTables * 16
    val headOff = dirSize
    val hheaOff = headOff + 54
    val maxpOff = hheaOff + 36
    val hmtxOff = maxpOff + 6
    val cmapOff = hmtxOff + 8
    // cmap format 4 with 2 segments + 2 glyphIdArray shorts = 4 + 8 + 36 = 48 bytes
    val cmapSize = if (useFormat12) 4 + 8 + 40 else 4 + 8 + 36
    val out = ByteArray(cmapOff + cmapSize)

    writeU32BE(out, 0, magic)
    writeU16BE(out, 4, numTables)

    val tags = arrayOf("head", "hhea", "maxp", "hmtx", "cmap")
    val offs = intArrayOf(headOff, hheaOff, maxpOff, hmtxOff, cmapOff)
    val lens = intArrayOf(54, 36, 6, 8, cmapSize)
    for (i in 0 until numTables) {
        val rec = 12 + i * 16
        for (c in 0 until 4) out[rec + c] = tags[i][c].code.toByte()
        writeU32BE(out, rec + 8, offs[i])
        writeU32BE(out, rec + 12, lens[i])
    }

    writeU16BE(out, headOff + 18, 1000) // unitsPerEm
    writeU16BE(out, hheaOff + 4, 850)   // ascent
    writeU16BE(out, hheaOff + 6, (-250) and 0xFFFF) // descent
    writeU16BE(out, hheaOff + 8, 50)    // lineGap
    writeU16BE(out, hheaOff + 34, 2)    // numHMetrics = 2

    writeU16BE(out, maxpOff + 4, 4)     // numGlyphs = 4 (> numHMetrics -> trailing glyphs inherit lastAdv)
    writeU16BE(out, hmtxOff, 500)       // gid 0 adv
    writeU16BE(out, hmtxOff + 4, 750)   // gid 1 adv (also inherited by gid 2, 3)

    writeU16BE(out, cmapOff + 2, 1)     // numSubtables = 1
    writeU16BE(out, cmapOff + 4, 0)     // platformId = 0 (Unicode)
    writeU16BE(out, cmapOff + 6, 3)     // encodingId = 3
    writeU32BE(out, cmapOff + 8, 12)    // subtable offset
    val sub = cmapOff + 12
    if (!useFormat12) {
        // Format 4 using non-zero idRangeOffset pointing to glyphIdArray at +32..+35
        writeU16BE(out, sub, 4)
        writeU16BE(out, sub + 2, 36)
        writeU16BE(out, sub + 6, 4)     // segCountX2 = 4 (segCount = 2)
        // endCode at +14: 67 ('C'), 0xFFFF
        writeU16BE(out, sub + 14, 67)
        writeU16BE(out, sub + 16, 0xFFFF)
        // startCode at +20: 66 ('B'), 0xFFFF
        writeU16BE(out, sub + 20, 66)
        writeU16BE(out, sub + 22, 0xFFFF)
        // idDelta at +24: 0, 0
        // idRangeOffset at +28: seg 0 offset = 4 (points to sub + 32), seg 1 offset = 0
        writeU16BE(out, sub + 28, 4)
        // glyphIdArray at +32: gid 2 ('B'), gid 3 ('C')
        writeU16BE(out, sub + 32, 2)
        writeU16BE(out, sub + 34, 3)
    } else {
        // Format 12 with 2 groups: 'B'..'C' -> gid 2, U+1F600..U+1F600 -> gid 3
        writeU16BE(out, sub, 12)
        writeU32BE(out, sub + 4, 40)
        writeU32BE(out, sub + 12, 2)
        writeU32BE(out, sub + 16, 66)
        writeU32BE(out, sub + 20, 67)
        writeU32BE(out, sub + 24, 2)
        writeU32BE(out, sub + 28, 0x1F600)
        writeU32BE(out, sub + 32, 0x1F600)
        writeU32BE(out, sub + 36, 3)
    }
    return out
}

@JestSuite
val fallbackPlatformFontEngineExpandedSuite: JestSuiteNode = jestSuite("FallbackPlatformFontEngineExpandedTest") {

    it("parses OTTO/true SFNT fonts, idRangeOffset format 4, format 12, weight/italic matching, and invalid headers") {
        FallbackPlatformFontEngine.clearRegisteredFontFaces()

        // Rejection cases
        expect(FallbackPlatformFontEngine.registerFontFace("   ", ByteArray(64))).toBe(false)
        expect(FallbackPlatformFontEngine.registerFontFace("TooShort", ByteArray(8))).toBe(false)
        expect(FallbackPlatformFontEngine.registerFontFace("BadMagic", ByteArray(32))).toBe(false)
        // Valid magic 0x00010000 but numTables = 0
        val zeroTables = ByteArray(16).also { writeU32BE(it, 0, 0x00010000) }
        expect(FallbackPlatformFontEngine.registerFontFace("ZeroTables", zeroTables)).toBe(false)
        // Valid magic, numTables = 1, missing head/hhea
        val noHead = ByteArray(40).also {
            writeU32BE(it, 0, 0x00010000)
            writeU16BE(it, 4, 1)
        }
        expect(FallbackPlatformFontEngine.registerFontFace("NoHead", noHead)).toBe(false)

        // OTTO magic with format 4 idRangeOffset
        val ottoBytes = buildSfntFontWithRangeOffsetAndOtfMagic(0x4F54544F, useFormat12 = false)
        expect(FallbackPlatformFontEngine.registerFontFace("OttoFamily", ottoBytes, weight = 300, italic = false)).toBe(true)
        // 'true' magic with format 12
        val trueBytes = buildSfntFontWithRangeOffsetAndOtfMagic(0x74727565, useFormat12 = true)
        expect(FallbackPlatformFontEngine.registerFontFace("OttoFamily", trueBytes, weight = 700, italic = true)).toBe(true)

        expect(FallbackPlatformFontEngine.hasRegisteredFont("'Missing', \"OttoFamily\", sans-serif", 700, true)).toBe(true)
        expect(FallbackPlatformFontEngine.hasRegisteredFont("UnknownOnly", 400, false)).toBe(false)

        val fm = FallbackPlatformFontEngine.fontMetrics(
            fontFamily = "'OttoFamily'",
            fontSizePx = 20f,
            fontWeight = 600,
            fontStyle = ImageBufferFontStyle.ITALIC,
            fontStretch = ImageBufferFontStretch.NORMAL
        )
        // ascent = 850 / 1000 * 20 = 17f, descent = 250 / 1000 * 20 = 5f, leading = 50 / 1000 * 20 = 1f
        expect(abs(fm.ascent - 17f) < 0.01f).toBe(true)
        expect(abs(fm.descent - 5f) < 0.01f).toBe(true)
        expect(abs(fm.leading - 1f) < 0.01f).toBe(true)

        // gid 2 ('B') and gid 3 ('C') inherit lastAdv = 750 -> 15px each at 20px
        val mBc = FallbackPlatformFontEngine.measureText(
            text = "BC😀",
            fontFamily = "OttoFamily",
            fontSizePx = 20f,
            fontWeight = 700,
            fontStyle = ImageBufferFontStyle.ITALIC,
            fontStretch = ImageBufferFontStretch.NORMAL,
            fontVariantCaps = ImageBufferFontVariantCaps.NORMAL,
            letterSpacingPx = 0f,
            wordSpacingPx = 0f,
            textAlign = ImageBufferTextAlign.LEFT,
            textBaseline = ImageBufferTextBaseline.ALPHABETIC
        )
        expect(abs(mBc.width - 45f) < 0.01f).toBe(true)

        FallbackPlatformFontEngine.clearRegisteredFontFaces()
    }

    it("measures diacritics, Unicode categories, stretches, baselines, alignments, and monospace families") {
        FallbackPlatformFontEngine.clearRegisteredFontFaces()

        // Exercise every diacritic folding group and Unicode width category
        val text = "ÀàÇçÈèÌìÑñÒòÙùÝýŽžŠš\u00A0‘’“”− © † ─ Ω \t\n\r\u200B\u0301 漢字 😀"
        for (stretch in ImageBufferFontStretch.entries) {
            val m = FallbackPlatformFontEngine.measureText(
                text = text,
                fontFamily = "sans-serif",
                fontSizePx = 16f,
                fontWeight = 400,
                fontStyle = ImageBufferFontStyle.NORMAL,
                fontStretch = stretch,
                fontVariantCaps = ImageBufferFontVariantCaps.ALL_SMALL_CAPS,
                letterSpacingPx = 1f,
                wordSpacingPx = 2f,
                textAlign = ImageBufferTextAlign.LEFT,
                textBaseline = ImageBufferTextBaseline.ALPHABETIC
            )
            expect(m.width > 0f).toBe(true)
        }

        // Monospace families & alignments & baselines including empty string
        for (family in listOf("monospace", "Courier New", "Consolas", "JetBrains Mono")) {
            val mono = FallbackPlatformFontEngine.measureText(
                text = "iW漢",
                fontFamily = family,
                fontSizePx = 20f,
                fontWeight = 400,
                fontStyle = ImageBufferFontStyle.NORMAL,
                fontStretch = ImageBufferFontStretch.NORMAL,
                fontVariantCaps = ImageBufferFontVariantCaps.NORMAL,
                letterSpacingPx = 0f,
                wordSpacingPx = 0f,
                textAlign = ImageBufferTextAlign.CENTER,
                textBaseline = ImageBufferTextBaseline.MIDDLE
            )
            // 2 narrow * 0.60 * 20 + 1 wide * 1.0 * 20 = 44f
            expect(abs(mono.width - 44f) < 0.01f).toBe(true)
        }

        for (baseline in ImageBufferTextBaseline.entries) {
            for (align in ImageBufferTextAlign.entries) {
                val empty = FallbackPlatformFontEngine.measureText(
                    text = "",
                    fontFamily = "sans-serif",
                    fontSizePx = 18f,
                    fontWeight = 400,
                    fontStyle = ImageBufferFontStyle.NORMAL,
                    fontStretch = ImageBufferFontStretch.NORMAL,
                    fontVariantCaps = ImageBufferFontVariantCaps.NORMAL,
                    letterSpacingPx = 0f,
                    wordSpacingPx = 0f,
                    textAlign = align,
                    textBaseline = baseline
                )
                expect(empty.width).toEqual(0f)
            }
        }
    }

    it("renders proportional ASCII/diacritic delegation, monospace/Unicode fallback boxes, shadows, RTL, and maxWidth") {
        FallbackPlatformFontEngine.clearRegisteredFontFaces()

        // Early returns
        var count = 0
        FallbackPlatformFontEngine.renderText(
            text = "",
            x = 0f, y = 0f, maxWidth = null,
            fontFamily = "sans-serif", fontSizePx = 16f, fontWeight = 400,
            fontStyle = ImageBufferFontStyle.NORMAL, fontStretch = ImageBufferFontStretch.NORMAL,
            fontVariantCaps = ImageBufferFontVariantCaps.NORMAL, letterSpacingPx = 0f, wordSpacingPx = 0f,
            textAlign = ImageBufferTextAlign.LEFT, textBaseline = ImageBufferTextBaseline.ALPHABETIC,
            direction = ImageBufferTextDirection.LTR, transform = ImageBufferMatrix2D.IDENTITY,
            strokeMode = false, strokeLineWidth = 1f, antialias = true,
            shadowBlur = 0f, shadowColor = RgbaColor.TRANSPARENT, shadowOffsetX = 0f, shadowOffsetY = 0f,
            surfaceWidth = 32, surfaceHeight = 32
        ) { _, _, _, _, _, _ -> count++ }
        expect(count).toEqual(0)

        // Proportional non-SFNT ASCII + folded diacritics + known symbols delegates to ScalableVectorFontEngine
        var asciiCovCount = 0
        FallbackPlatformFontEngine.renderText(
            text = "Café •✓",
            x = 4f, y = 24f, maxWidth = null,
            fontFamily = "sans-serif", fontSizePx = 18f, fontWeight = 600,
            fontStyle = ImageBufferFontStyle.NORMAL, fontStretch = ImageBufferFontStretch.NORMAL,
            fontVariantCaps = ImageBufferFontVariantCaps.NORMAL, letterSpacingPx = 0.5f, wordSpacingPx = 1f,
            textAlign = ImageBufferTextAlign.START, textBaseline = ImageBufferTextBaseline.ALPHABETIC,
            direction = ImageBufferTextDirection.LTR, transform = ImageBufferMatrix2D.IDENTITY,
            strokeMode = false, strokeLineWidth = 1f, antialias = true,
            shadowBlur = 0f, shadowColor = RgbaColor.TRANSPARENT, shadowOffsetX = 0f, shadowOffsetY = 0f,
            surfaceWidth = 160, surfaceHeight = 48
        ) { _, _, cov, _, _, _ -> if (cov > 0f) asciiCovCount++ }
        expect(asciiCovCount > 20).toBe(true)

        // Mixed Unicode (CJK wide cross-box + narrow fallback 'Ω' + whitespace/zero-width + ASCII) with shadow, RTL, maxWidth
        var shadowPx = 0
        var fgPx = 0
        FallbackPlatformFontEngine.renderText(
            text = "A\t \u200BΩ漢😀",
            x = 120f, y = 32f, maxWidth = 80f,
            fontFamily = "monospace", fontSizePx = 20f, fontWeight = 700,
            fontStyle = ImageBufferFontStyle.ITALIC, fontStretch = ImageBufferFontStretch.CONDENSED,
            fontVariantCaps = ImageBufferFontVariantCaps.ALL_SMALL_CAPS, letterSpacingPx = 1f, wordSpacingPx = 2f,
            textAlign = ImageBufferTextAlign.END, textBaseline = ImageBufferTextBaseline.MIDDLE,
            direction = ImageBufferTextDirection.RTL,
            transform = ImageBufferMatrix2D.IDENTITY,
            strokeMode = true, strokeLineWidth = 1.5f, antialias = false,
            shadowBlur = 2f, shadowColor = RgbaColor(0, 0, 0, 200), shadowOffsetX = 2f, shadowOffsetY = 2f,
            surfaceWidth = 180, surfaceHeight = 80
        ) { _, _, cov, isShadow, _, _ ->
            if (cov > 0f) {
                if (isShadow) shadowPx++ else fgPx++
            }
        }
        expect(shadowPx > 15).toBe(true)
        expect(fgPx > 15).toBe(true)
    }
}
