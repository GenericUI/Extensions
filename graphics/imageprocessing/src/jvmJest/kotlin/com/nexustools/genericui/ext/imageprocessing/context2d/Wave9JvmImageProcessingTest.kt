package com.nexustools.genericui.ext.imageprocessing.context2d

import com.nexustools.genericui.ext.gpu.GpuDevice
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Deflater

private fun w9Be16(out: ByteArrayOutputStream, v: Int) {
    out.write((v ushr 8) and 0xFF)
    out.write(v and 0xFF)
}

private fun w9Be32(out: ByteArrayOutputStream, v: Int) {
    out.write((v ushr 24) and 0xFF)
    out.write((v ushr 16) and 0xFF)
    out.write((v ushr 8) and 0xFF)
    out.write(v and 0xFF)
}

private fun buildMinimalValidTtfBytes(): ByteArray {
    // Minimal TrueType SFNT with cmap, glyf, head, hhea, hmtx, loca, maxp, name, post (sorted tags)
    val head = ByteArray(54).apply {
        this[12] = 0x5F; this[13] = 0x0F; this[14] = 0x3C; this[15] = 0xF5.toByte() // magicNumber
        this[18] = 0x03; this[19] = 0xE8.toByte() // unitsPerEm = 1000
        this[39] = 0x64; this[41] = 0x64; this[42] = 0x03; this[43] = 0xE8.toByte(); this[44] = 0x03; this[45] = 0xE8.toByte()
        this[51] = 0 // indexToLocFormat = 0 (short)
    }
    val hhea = ByteArray(36).apply {
        this[1] = 1
        this[4] = 0x03; this[5] = 0x20 // ascent 800
        this[6] = 0xFF.toByte(); this[7] = 0x38 // descent -200
        this[34] = 0; this[35] = 2 // numHMetrics = 2
    }
    val maxp = ByteArray(32).apply {
        this[1] = 1 // version 1.0
        this[5] = 2 // numGlyphs = 2
        this[7] = 4 // maxPoints
        this[9] = 1 // maxContours
    }
    val hmtx = ByteArray(8).apply {
        this[0] = 0x01; this[1] = 0xF4.toByte()
        this[4] = 0x02; this[5] = 0x58
    }
    // 1 simple triangular glyph at glyph 1 (12 bytes + padding), glyph 0 empty (len 0)
    val glyf = ByteArray(28).apply {
        // glyph 1 starts at offset 0: 1 contour, bbox 0..500, 0..700
        this[1] = 1
        this[6] = 0x01; this[7] = 0xF4.toByte()
        this[8] = 0x02; this[9] = 0xBC.toByte()
        // endPtsOfContours[0] = 2
        this[11] = 2
        // instructionLength = 0 (bytes 12..13)
        // flags[3] = 0x01 (on-curve, 1-byte deltas) -> 14,15,16
        this[14] = 0x01; this[15] = 0x01; this[16] = 0x01
        // x-coords (short positive with x-short + same/pos flag 0x13)
        this[14] = 0x13; this[15] = 0x13; this[16] = 0x13
        this[17] = 0; this[18] = 200.toByte(); this[19] = 0
        // y-coords (short positive 0x23? use flags=0x33 -> x-short+pos, y-short+pos)
        this[14] = 0x33; this[15] = 0x33; this[16] = 0x33
        this[20] = 0; this[21] = 0; this[22] = 200.toByte()
    }
    val loca = ByteArray(6).apply {
        // glyph 0: [0..0], glyph 1: [0..14 (28 bytes / 2)]
        this[4] = 0; this[5] = 14
    }
    val cmap = ByteArray(4 + 8 + 32).apply {
        this[3] = 1
        this[5] = 3; this[7] = 1; this[11] = 12
        val sub = 12
        this[sub + 1] = 4; this[sub + 3] = 32; this[sub + 7] = 4
        this[sub + 15] = 65; this[sub + 16] = 0xFF.toByte(); this[sub + 17] = 0xFF.toByte()
        this[sub + 21] = 65; this[sub + 22] = 0xFF.toByte(); this[sub + 23] = 0xFF.toByte()
        val delta = (-64) and 0xFFFF
        this[sub + 24] = (delta ushr 8).toByte(); this[sub + 25] = (delta and 0xFF).toByte()
    }
    val name = ByteArray(6)
    val post = ByteArray(32).apply {
        this[1] = 3 // format 3.0
    }
    val tables = listOf(
        "cmap" to cmap,
        "glyf" to glyf,
        "head" to head,
        "hhea" to hhea,
        "hmtx" to hmtx,
        "loca" to loca,
        "maxp" to maxp,
        "name" to name,
        "post" to post
    )
    val out = ByteArrayOutputStream()
    val numTables = tables.size
    w9Be32(out, 0x00010000)
    w9Be16(out, numTables)
    w9Be16(out, 128)
    w9Be16(out, 3)
    w9Be16(out, numTables * 16 - 128)
    var off = 12 + numTables * 16
    for ((tag, data) in tables) {
        out.write(tag.encodeToByteArray(), 0, 4)
        w9Be32(out, 0)
        w9Be32(out, off)
        w9Be32(out, data.size)
        off += (data.size + 3) and -4
    }
    for ((_, data) in tables) {
        out.write(data)
        val pad = (4 - (data.size and 3)) and 3
        repeat(pad) { out.write(0) }
    }
    return out.toByteArray()
}

private fun buildWoff1WithManyTables(tableCount: Int, corruptDeflate: Boolean): ByteArray {
    val tables = (0 until tableCount).map { idx ->
        val t = "T%03d".format(idx)
        val payload = ByteArray(24) { (idx + it).toByte() }
        t to payload
    }
    val compressed = tables.map { (_, raw) ->
        if (corruptDeflate) {
            byteArrayOf(0x78, 0x9C.toByte(), 0xFF.toByte(), 0xFF.toByte())
        } else {
            val d = Deflater()
            d.setInput(raw)
            d.finish()
            val buf = ByteArray(64)
            val n = d.deflate(buf)
            d.end()
            buf.copyOf(n)
        }
    }
    val headerLen = 44 + tableCount * 20
    val out = ByteArrayOutputStream()
    w9Be32(out, 0x774F4646)
    w9Be32(out, 0x00010000)
    w9Be32(out, 0)
    w9Be16(out, tableCount)
    w9Be16(out, 0)
    w9Be32(out, 4096)
    w9Be16(out, 1)
    w9Be16(out, 0)
    repeat(5) { w9Be32(out, 0) }
    var off = headerLen
    for (i in 0 until tableCount) {
        out.write(tables[i].first.encodeToByteArray(), 0, 4)
        w9Be32(out, off)
        w9Be32(out, compressed[i].size)
        w9Be32(out, tables[i].second.size)
        w9Be32(out, 0)
        off += (compressed[i].size + 3) and -4
    }
    for (c in compressed) {
        out.write(c)
        val pad = (4 - (c.size and 3)) and 3
        repeat(pad) { out.write(0) }
    }
    return out.toByteArray()
}

@JestSuite
val wave9JvmImageProcessingSuite: JestSuiteNode = jestSuite("Wave9JvmImageProcessingTest") {

    it("covers GpuAcceleratedContext2DBackend secondary ctor, getters, dashed lines, clipped clearRect, solid roundRect, gradient fill, semi-transparent drawImage, and floodFill") {
        val directCtx = GpuAcceleratedContext2DBackend(width = 48, height = 48)
        expect(directCtx.swapCount).toEqual(0L)
        expect(directCtx.backendType).toEqual(directCtx.gpuContext.backendType)
        directCtx.setFillColor(RgbaColor(10, 20, 30, 255))
        directCtx.setStrokeColor(RgbaColor(40, 50, 60, 255))
        expect(directCtx.fillColor).toEqual(RgbaColor(10, 20, 30, 255))
        expect(directCtx.strokeColor).toEqual(RgbaColor(40, 50, 60, 255))

        // Odd and even setLineDash + getLineDash
        directCtx.setLineDash(floatArrayOf(5f), offset = 1.5f)
        expect(directCtx.getLineDash().size).toEqual(2)
        directCtx.setLineDash(floatArrayOf(4f, 2f), offset = 0.5f)
        expect(directCtx.getLineDash().size).toEqual(2)

        // Solid roundRect interior + edge AA
        directCtx.setFillColor(RgbaColor(200, 100, 50, 200))
        directCtx.beginPath()
        directCtx.roundRect(4f, 4f, 36f, 36f, 6f)
        directCtx.fill()

        // 0-arg stroke()
        directCtx.beginPath()
        directCtx.moveTo(2f, 2f)
        directCtx.lineTo(40f, 2f)
        directCtx.stroke()

        // ClearRect inside antialiased circular clipMask (exercises fractional cov in clearRect)
        directCtx.save()
        directCtx.beginPath()
        directCtx.arc(24f, 24f, 12f, 0f, (kotlin.math.PI * 2.0).toFloat())
        directCtx.clip()
        directCtx.clearRect(10f, 10f, 28f, 28f)
        directCtx.restore()

        // Non-solid fill(path) in EVENODD & NONZERO
        val grad = directCtx.createLinearGradient(0f, 0f, 40f, 40f)
            .addColorStop(0f, RgbaColor.RED)
            .addColorStop(1f, RgbaColor.BLUE)
        directCtx.setFillGradient(grad)
        val poly = ImageBufferPath2D().apply {
            moveTo(6f, 6f); lineTo(30f, 6f); lineTo(30f, 30f); lineTo(6f, 30f); closePath()
        }
        directCtx.fill(poly, ImageBufferFillRule.EVENODD)
        directCtx.fill(poly, ImageBufferFillRule.NONZERO)

        // drawImage with semi-transparent pixels under SOURCE_OVER + globalAlpha == 1f
        val semiImg = com.nexustools.genericui.image.ImageBuffer(6, 6, PixelFormat.RGBA_8888).apply {
            fill(RgbaColor(100, 150, 200, 128))
        }
        directCtx.globalCompositeOperation = ImageBufferCompositeOperation.SOURCE_OVER
        directCtx.globalAlpha = 1f
        directCtx.drawImage(semiImg, 10f, 10f)

        // putImageData default fast path
        directCtx.putImageData(semiImg, 20, 20)

        // floodFill early return when target matches fillColor
        directCtx.imageBuffer.setPixel(0, 0, RgbaColor(12, 34, 56, 255))
        directCtx.floodFill(0, 0, RgbaColor(12, 34, 56, 255))

        directCtx.imageBuffer.dispose()

        // SystemGpuImageBuffer secondary constructor with preferVulkan + colorSpace
        val sys2 = SystemGpuImageBuffer(width = 16, height = 16, doubleBuffer = false, preferVulkan = false)
        expect(sys2.backendType).toEqual(sys2.gpuContext.backendType)
        val sys3 = SystemGpuImageBuffer(
            width = 16,
            height = 16,
            gpuContext = GpuDevice.acquireOffscreenContext(preferVulkan = false),
            colorSpace = ImageColorSpace.DISPLAY_P3
        )
        expect(sys3.colorSpace).toEqual(ImageColorSpace.DISPLAY_P3)
        sys2.dispose()
        sys3.dispose()
    }

    it("covers jvmMain PlatformFontEngine TTF registration, LRU atlas eviction, shadowBlur <= 0.4f on glyphs, WOFF1 multi-table and corrupt deflate") {
        PlatformFontEngine.clearRegisteredFontFaces()
        try {
            // 1. Register a real OS TTF if available, plus our in-memory minimal TTF
            val osFontPath = listOf(
                "C:\\Windows\\Fonts\\arial.ttf",
                "C:\\Windows\\Fonts\\segoeui.ttf",
                "C:\\Windows\\Fonts\\consola.ttf",
                "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
                "/usr/share/fonts/TTF/DejaVuSans.ttf",
                "/System/Library/Fonts/Supplemental/Arial.ttf"
            ).firstOrNull { File(it).exists() }
            if (osFontPath != null) {
                val bytes = File(osFontPath).readBytes()
                expect(PlatformFontEngine.registerFontFace("Wave9RealFont", bytes, weight = 400, italic = false)).toBe(true)
                expect(PlatformFontEngine.registerFontFace("Wave9RealFont", bytes, weight = 400, italic = false)).toBe(true)
                expect(PlatformFontEngine.fontMetrics("Wave9RealFont", 16f).ascent > 0f).toBe(true)
                expect(PlatformFontEngine.measureText("ABC", "Wave9RealFont", 16f).width > 0f).toBe(true)
            }

            val minTtf = buildMinimalValidTtfBytes()
            PlatformFontEngine.registerFontFace("Wave9MinTtf", minTtf, weight = 500, italic = false)

            // 2. WOFF1 with 32 tables (exercises searchRange *= 2 loop) & corrupt WOFF1 deflate (catch block)
            val woff32 = buildWoff1WithManyTables(32, corruptDeflate = false)
            PlatformFontEngine.registerFontFace("Wave9Woff32", woff32, weight = 400, italic = false)
            val woffBad = buildWoff1WithManyTables(4, corruptDeflate = true)
            PlatformFontEngine.registerFontFace("Wave9WoffBad", woffBad, weight = 400, italic = false)

            val buf = SystemGpuImageBuffer(width = 80, height = 48, doubleBuffer = false)
            try {
                val ctx = buf.getContext()
                // Hard/thin shadow (shadowBlur <= 0.4f) on non-empty text
                ctx.setFillColor(RgbaColor.WHITE)
                ctx.setShadow(blur = 0.2f, color = RgbaColor(0, 0, 0, 200), offsetX = 1f, offsetY = 1f)
                ctx.fontFamily = if (osFontPath != null) "Wave9RealFont" else "sans-serif"
                ctx.fontSizePx = 14f
                ctx.fillText("Hi", 8f, 24f)

                // Unicode fallback (emoji / CJK) + empty string
                expect(PlatformFontEngine.measureText("", "sans-serif", 14f).width).toEqual(0f)
                ctx.fillText("A\uD83D\uDE00한", 8f, 36f)

                // Evict LRU glyph atlas (> 512 unique entries)
                for (i in 0 until 525) {
                    PlatformFontEngine.renderText(
                        text = "k$i",
                        x = 2f,
                        y = 16f,
                        fontFamily = "sans-serif",
                        fontSizePx = 10f,
                        surfaceWidth = 32,
                        surfaceHeight = 24
                    ) { _, _, _, _, _, _ -> }
                }
            } finally {
                buf.dispose()
            }
        } finally {
            PlatformFontEngine.clearRegisteredFontFaces()
        }
    }
}
