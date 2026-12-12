package com.nexustools.genericui.ext.imageprocessing

import com.nexustools.genericui.ext.imageprocessing.codec.GifImageCodec
import com.nexustools.genericui.ext.imageprocessing.codec.ImageProcessingCodecInstaller
import com.nexustools.genericui.ext.imageprocessing.codec.WebpLossyCodec
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuImageBuffer
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontStretch
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontStyle
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontVariantCaps
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferMatrix2D
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextAlign
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextBaseline
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextDirection
import com.nexustools.genericui.ext.imageprocessing.context2d.PlatformFontEngine
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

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

private fun writeU32LE(buf: ByteArray, off: Int, v: Int) {
    buf[off] = (v and 0xFF).toByte()
    buf[off + 1] = ((v ushr 8) and 0xFF).toByte()
    buf[off + 2] = ((v ushr 16) and 0xFF).toByte()
    buf[off + 3] = ((v ushr 24) and 0xFF).toByte()
}

private fun buildMinimalValidSfntFont(useFormat12: Boolean = false): ByteArray {
    // SFNT header + 5 tables: head (54), hhea (36), maxp (6), hmtx (8), cmap
    val numTables = 5
    val dirSize = 12 + numTables * 16
    val headOff = dirSize
    val hheaOff = headOff + 54
    val maxpOff = hheaOff + 36
    val hmtxOff = maxpOff + 6
    val cmapOff = hmtxOff + 8
    val cmapSize = if (useFormat12) 4 + 8 + 28 else 4 + 8 + 32
    val out = ByteArray(cmapOff + cmapSize)

    // SFNT version 0x00010000
    writeU32BE(out, 0, 0x00010000)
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

    // head: unitsPerEm = 1000 at +18
    writeU16BE(out, headOff + 18, 1000)
    // hhea: ascent=800 (+4), descent=-200 (+6), lineGap=100 (+8), numHMetrics=2 (+34)
    writeU16BE(out, hheaOff + 4, 800)
    writeU16BE(out, hheaOff + 6, (-200) and 0xFFFF)
    writeU16BE(out, hheaOff + 8, 100)
    writeU16BE(out, hheaOff + 34, 2)
    // maxp: numGlyphs=3 at +4
    writeU16BE(out, maxpOff + 4, 3)
    // hmtx: glyph 0 adv=500, glyph 1 adv=900
    writeU16BE(out, hmtxOff, 500)
    writeU16BE(out, hmtxOff + 4, 900)

    // cmap header: version=0, numSubtables=1
    writeU16BE(out, cmapOff + 2, 1)
    // encoding record: platform=3, encoding=1 (or 10 for format 12), offset=12
    writeU16BE(out, cmapOff + 4, 3)
    writeU16BE(out, cmapOff + 6, if (useFormat12) 10 else 1)
    writeU32BE(out, cmapOff + 8, 12)
    val sub = cmapOff + 12
    if (!useFormat12) {
        // format 4: segCount=2 (A=65->gid 1, sentinel 0xFFFF), subtable length = 32 bytes
        writeU16BE(out, sub, 4)
        writeU16BE(out, sub + 2, 32)
        writeU16BE(out, sub + 6, 4) // segCountX2 = 4
        // endCode: 65, 0xFFFF at +14
        writeU16BE(out, sub + 14, 65)
        writeU16BE(out, sub + 16, 0xFFFF)
        // startCode at +20: 65, 0xFFFF
        writeU16BE(out, sub + 20, 65)
        writeU16BE(out, sub + 22, 0xFFFF)
        // idDelta at +24: (1 - 65) = -64
        writeU16BE(out, sub + 24, (-64) and 0xFFFF)
    } else {
        // format 12: 1 group mapping 'A'(65)..'B'(66) -> gid 1
        writeU16BE(out, sub, 12)
        writeU32BE(out, sub + 4, 28)
        writeU32BE(out, sub + 12, 1) // numGroups=1
        writeU32BE(out, sub + 16, 65)
        writeU32BE(out, sub + 20, 66)
        writeU32BE(out, sub + 24, 1)
    }
    return out
}

@JestSuite
val imageCodecsAndFontsExpandedSuite: JestSuiteNode = jestSuite("ImageCodecsAndFontsExpandedTest") {

    it("GifImageCodec handles GIF87a, interlaced, LCT, NETSCAPE2.0 loop, disposal 3, probeMetadata, and errors") {
        // Invalid header & truncated GCT & zero frames errors
        expect(GifImageCodec.isGifHeader(byteArrayOf(1, 2, 3))).toBe(false)
        var threwMeta = false
        try { GifImageCodec.probeMetadata(byteArrayOf(1, 2, 3)) } catch (_: IllegalArgumentException) { threwMeta = true }
        expect(threwMeta).toBe(true)

        var threwTruncGct = false
        try {
            GifImageCodec.decode(byteArrayOf('G'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), '8'.code.toByte(), '7'.code.toByte(), 'a'.code.toByte(), 2, 0, 2, 0, 0x80.toByte(), 0, 0))
        } catch (_: IllegalArgumentException) { threwTruncGct = true }
        expect(threwTruncGct).toBe(true)

        var threwZeroFrames = false
        try {
            GifImageCodec.decode(byteArrayOf('G'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), '8'.code.toByte(), '7'.code.toByte(), 'a'.code.toByte(), 2, 0, 2, 0, 0, 0, 0, 0x3B))
        } catch (_: IllegalArgumentException) { threwZeroFrames = true }
        expect(threwZeroFrames).toBe(true)

        // GIF89a with NETSCAPE2.0 loopCount=3, Frame 1 (disposal=3), Frame 2 (interlaced + LCT)
        val gif = byteArrayOf(
            'G'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), '8'.code.toByte(), '9'.code.toByte(), 'a'.code.toByte(),
            0x02, 0x00, 0x02, 0x00, 0x81.toByte(), 0x00, 0x00,
            // GCT: [0]=Red, [1]=Green, [2]=Blue, [3]=White
            0xFF.toByte(), 0x00, 0x00,
            0x00, 0xFF.toByte(), 0x00,
            0x00, 0x00, 0xFF.toByte(),
            0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
            // NETSCAPE2.0 loopCount=3
            0x21, 0xFF.toByte(), 11,
            'N'.code.toByte(), 'E'.code.toByte(), 'T'.code.toByte(), 'S'.code.toByte(), 'C'.code.toByte(), 'A'.code.toByte(), 'P'.code.toByte(), 'E'.code.toByte(),
            '2'.code.toByte(), '.'.code.toByte(), '0'.code.toByte(),
            0x03, 0x01, 0x03, 0x00, 0x00,
            // GCE Frame 1: disposal=3 (0x0C), delay=2 cs (20ms)
            0x21, 0xF9.toByte(), 0x04, 0x0C, 0x02, 0x00, 0x00, 0x00,
            // Image 1: 2x2 all index 0 (Red)
            0x2C, 0x00, 0x00, 0x00, 0x00, 0x02, 0x00, 0x02, 0x00, 0x00,
            0x02, 0x03, 0x04, 0x00, 0x05, 0x00,
            // Image 2: interlaced (0x40) + LCT (0x80, size=2 -> 0xC0), 2x2 using LCT[1]=Yellow
            0x2C, 0x00, 0x00, 0x00, 0x00, 0x02, 0x00, 0x02, 0x00, 0xC0.toByte(),
            0x00, 0x00, 0x00,
            0xFF.toByte(), 0xFF.toByte(), 0x00,
            // LZW minCodeSize=2: Clear(4), 1, 1, 1 (codeSize->4), 1, EOI(5) => 0x4C, 0x12, 0x05
            0x02, 0x03, 0x4C, 0x12, 0x05, 0x00,
            0x3B
        )
        val meta = GifImageCodec.probeMetadata(gif)
        expect(meta.format).toEqual(ImageFormat.GIF)
        expect(meta.isAnimated).toBe(true)
        expect(meta.frameCount).toEqual(2)

        val anim = GifImageCodec.decodeAnimated(gif)
        expect(anim.loopCount).toEqual(3)
        expect(anim.frames[0].durationMs).toEqual(20)
        expect(anim.frames[0].buffer.getPixel(0, 0)).toEqual(RgbaColor(255, 0, 0, 255))
        expect(anim.frames[1].buffer.getPixel(0, 0)).toEqual(RgbaColor(255, 255, 0, 255))
    }

    it("WebpLossyCodec handles VP8X+ALPH+ANIM+ANMF chunks, probeMetadata, and invalid bitstreams") {
        expect(WebpLossyCodec.hasLossyVp8Payload(byteArrayOf(0, 1, 2, 3))).toBe(false)

        var threwMeta = false
        try { WebpLossyCodec.probeMetadata(byteArrayOf(1, 2, 3)) } catch (_: IllegalArgumentException) { threwMeta = true }
        expect(threwMeta).toBe(true)

        // Build VP8X + ANIM + ANMF (with ALPH filter=1 + VP8 payload)
        val vp8Payload = byteArrayOf(
            0xD0.toByte(), 0x00, 0x00,
            0x9D.toByte(), 0x01, 0x2A,
            0x04, 0x00, 0x04, 0x00,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00
        )
        val alphPayload = ByteArray(1 + 16) { idx ->
            when (idx) {
                0 -> 0x04 // filter=1 (horizontal), compression=0
                1 -> 128.toByte() // pixel 0 alpha=128, subsequent deltas=0 -> all 128
                else -> 0
            }
        }
        val anmfSubAlphSize = 8 + alphPayload.size + (alphPayload.size and 1)
        val anmfSubVp8Size = 8 + vp8Payload.size + (vp8Payload.size and 1)
        val anmfPayloadSize = 16 + anmfSubAlphSize + anmfSubVp8Size

        val vp8xChunkSize = 10
        val animChunkSize = 6
        val totalRiffBody = 4 + (8 + vp8xChunkSize) + (8 + animChunkSize) + (8 + anmfPayloadSize + (anmfPayloadSize and 1))
        val webp = ByteArray(8 + totalRiffBody)
        var p = 0
        "RIFF".encodeToByteArray().copyInto(webp, p); p += 4
        writeU32LE(webp, p, totalRiffBody); p += 4
        "WEBP".encodeToByteArray().copyInto(webp, p); p += 4
        // VP8X: 4x4 canvas
        "VP8X".encodeToByteArray().copyInto(webp, p); p += 4
        writeU32LE(webp, p, vp8xChunkSize); p += 4
        webp[p] = 0x12 // animation + alpha flags
        webp[p + 4] = 3; webp[p + 7] = 3 // width-1=3, height-1=3
        p += vp8xChunkSize
        // ANIM: bg + loopCount=2
        "ANIM".encodeToByteArray().copyInto(webp, p); p += 4
        writeU32LE(webp, p, animChunkSize); p += 4
        writeU32LE(webp, p, 0xFF112233.toInt())
        webp[p + 4] = 2; webp[p + 5] = 0
        p += animChunkSize
        // ANMF
        "ANMF".encodeToByteArray().copyInto(webp, p); p += 4
        writeU32LE(webp, p, anmfPayloadSize); p += 4
        // fw-1=3 at +6, fh-1=3 at +9, duration=50ms at +12, flags=disposeBg(1)|noBlend(2)=3 at +15
        webp[p + 6] = 3; webp[p + 9] = 3; webp[p + 12] = 50; webp[p + 15] = 3
        p += 16
        "ALPH".encodeToByteArray().copyInto(webp, p); p += 4
        writeU32LE(webp, p, alphPayload.size); p += 4
        alphPayload.copyInto(webp, p); p += alphPayload.size + (alphPayload.size and 1)
        "VP8 ".encodeToByteArray().copyInto(webp, p); p += 4
        writeU32LE(webp, p, vp8Payload.size); p += 4
        vp8Payload.copyInto(webp, p)

        expect(WebpLossyCodec.hasLossyVp8Payload(webp)).toBe(true)
        val meta = WebpLossyCodec.probeMetadata(webp)
        expect(meta.format).toEqual(ImageFormat.WEBP)
        expect(meta.width).toEqual(4)
        expect(meta.height).toEqual(4)

        ImageProcessingCodecInstaller.install()
        val anim = WebpLossyCodec.decodeAnimated(webp)
        expect(anim.loopCount).toEqual(2)
        expect(anim.frames.size).toEqual(1)
        expect(anim.frames[0].buffer.getPixel(1, 1).a).toEqual(128)
        expect(WebpLossyCodec.decodeIfNeeded(webp)).toBeNotNull()
    }

    it("PlatformFontEngine parses SFNT format 4 and 12 @font-face fonts, diacritics, RTL, and fallback glyphs") {
        PlatformFontEngine.clearRegisteredFontFaces()
        expect(PlatformFontEngine.registerFontFace("BadFont", byteArrayOf(1, 2, 3))).toBe(false)

        val sfnt4 = buildMinimalValidSfntFont(useFormat12 = false)
        expect(PlatformFontEngine.registerFontFace("CustomSfnt4", sfnt4, weight = 700, italic = false)).toBe(true)
        val fm = PlatformFontEngine.fontMetrics("CustomSfnt4", 20f, 700, ImageBufferFontStyle.NORMAL, ImageBufferFontStretch.NORMAL)
        expect(fm.ascent > 15f).toBe(true)
        val mA = PlatformFontEngine.measureText(
            text = "A",
            fontFamily = "CustomSfnt4",
            fontSizePx = 20f,
            fontWeight = 700,
            fontStyle = ImageBufferFontStyle.NORMAL,
            fontStretch = ImageBufferFontStretch.NORMAL,
            fontVariantCaps = ImageBufferFontVariantCaps.NORMAL,
            letterSpacingPx = 0f,
            wordSpacingPx = 0f,
            textAlign = ImageBufferTextAlign.CENTER,
            textBaseline = ImageBufferTextBaseline.MIDDLE
        )
        // advanceWidth=900 / unitsPerEm=1000 * 20px = 18px
        expect(mA.width).toEqual(18f)

        val sfnt12 = buildMinimalValidSfntFont(useFormat12 = true)
        expect(PlatformFontEngine.registerFontFace("CustomSfnt12", sfnt12, weight = 400, italic = true)).toBe(true)
        val mB = PlatformFontEngine.measureText("B", "CustomSfnt12", 20f, 400, ImageBufferFontStyle.ITALIC)
        expect(mB.width).toEqual(18f)

        // Monospace vs proportional, empty text, diacritic folding, CJK/Emoji rendering on surface
        val emptyM = PlatformFontEngine.measureText("", "monospace", 16f)
        expect(emptyM.width).toEqual(0f)

        val monoM = PlatformFontEngine.measureText("il", "monospace", 16f)
        val propM = PlatformFontEngine.measureText("il", "sans-serif", 16f)
        expect(monoM.width > propM.width).toBe(true)

        val buf = DefaultCpuImageBuffer(140, 80)
        val ctx = buf.getContext()
        ctx.setFont("monospace", 16f, 700, ImageBufferFontStyle.ITALIC, ImageBufferFontStretch.CONDENSED, ImageBufferFontVariantCaps.ALL_SMALL_CAPS)
        ctx.direction = ImageBufferTextDirection.RTL
        ctx.textAlign = ImageBufferTextAlign.END
        ctx.textBaseline = ImageBufferTextBaseline.TOP
        ctx.setShadow(2f, RgbaColor(0, 0, 0, 128), 1f, 1f)
        ctx.setFillColor(RgbaColor.WHITE)
        ctx.fillText("Café 漢字 😀", 120f, 20f, maxWidth = 80f)
        ctx.setStrokeColor(RgbaColor.RED)
        ctx.strokeText("Hi", 20f, 50f)

        // Ensure pixels were drawn in glyph/unicode area
        var lit = 0
        for (y in 0 until 80) {
            for (x in 0 until 140) {
                if (buf.getPixel(x, y).a > 0) lit++
            }
        }
        expect(lit > 10).toBe(true)
        PlatformFontEngine.clearRegisteredFontFaces()
    }
}
