package com.nexustools.genericui.ext.imageprocessing.context2d

import com.nexustools.genericui.ext.gpu.GpuDevice
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import kotlin.math.PI

private fun writeBeU16(out: ByteArrayOutputStream, v: Int) {
    out.write((v ushr 8) and 0xFF)
    out.write(v and 0xFF)
}

private fun writeBeU32(out: ByteArrayOutputStream, v: Int) {
    out.write((v ushr 24) and 0xFF)
    out.write((v ushr 16) and 0xFF)
    out.write((v ushr 8) and 0xFF)
    out.write(v and 0xFF)
}

private fun buildWoff1FromTables(tables: List<Pair<String, ByteArray>>, compress: Boolean): ByteArray {
    val compressedPayloads = tables.map { (_, raw) ->
        if (!compress) {
            raw
        } else {
            val deflater = Deflater()
            deflater.setInput(raw)
            deflater.finish()
            val tmp = ByteArray(raw.size + 64)
            val n = deflater.deflate(tmp)
            deflater.end()
            tmp.copyOf(n)
        }
    }
    val headerLen = 44 + tables.size * 20
    val out = ByteArrayOutputStream()
    writeBeU32(out, 0x774F4646) // 'wOFF'
    writeBeU32(out, 0x00010000) // sfnt flavor
    writeBeU32(out, 0) // length placeholder
    writeBeU16(out, tables.size)
    writeBeU16(out, 0) // reserved
    writeBeU32(out, 1024) // totalSfntSize
    writeBeU16(out, 1) // major
    writeBeU16(out, 0) // minor
    writeBeU32(out, 0); writeBeU32(out, 0); writeBeU32(out, 0)
    writeBeU32(out, 0); writeBeU32(out, 0)

    var dataOff = headerLen
    for (i in tables.indices) {
        val (tag, raw) = tables[i]
        val comp = compressedPayloads[i]
        val tagBytes = tag.encodeToByteArray()
        out.write(tagBytes, 0, 4)
        writeBeU32(out, dataOff)
        writeBeU32(out, comp.size)
        writeBeU32(out, raw.size)
        writeBeU32(out, 0) // checksum
        dataOff += (comp.size + 3) and -4
    }
    for (comp in compressedPayloads) {
        out.write(comp)
        val pad = (4 - (comp.size and 3)) and 3
        repeat(pad) { out.write(0) }
    }
    return out.toByteArray()
}

private fun makeMinimalSfntTables(): List<Pair<String, ByteArray>> {
    val head = ByteArray(54)
    head[18] = 0x03; head[19] = 0xE8.toByte() // unitsPerEm = 1000
    val hhea = ByteArray(36)
    hhea[4] = 0x03; hhea[5] = 0x20 // ascent = 800
    hhea[6] = 0xFF.toByte(); hhea[7] = 0x38 // descent = -200
    hhea[34] = 0; hhea[35] = 2 // numHMetrics = 2
    val maxp = ByteArray(6)
    maxp[4] = 0; maxp[5] = 2 // numGlyphs = 2
    val hmtx = ByteArray(8)
    hmtx[0] = 0x01; hmtx[1] = 0xF4.toByte()
    hmtx[4] = 0x02; hmtx[5] = 0x58
    val cmap = ByteArray(4 + 8 + 32)
    cmap[3] = 1
    cmap[5] = 3; cmap[7] = 1; cmap[11] = 12
    val sub = 12
    cmap[sub + 1] = 4; cmap[sub + 3] = 32; cmap[sub + 7] = 4
    cmap[sub + 15] = 65; cmap[sub + 16] = 0xFF.toByte(); cmap[sub + 17] = 0xFF.toByte()
    cmap[sub + 21] = 65; cmap[sub + 22] = 0xFF.toByte(); cmap[sub + 23] = 0xFF.toByte()
    val delta = (-64) and 0xFFFF
    cmap[sub + 24] = (delta ushr 8).toByte(); cmap[sub + 25] = (delta and 0xFF).toByte()
    return listOf("head" to head, "hhea" to hhea, "maxp" to maxp, "hmtx" to hmtx, "cmap" to cmap)
}

@JestSuite
val jvmGpuAndFontCoverageSuite: JestSuiteNode = jestSuite("JvmGpuAndFontCoverageTest") {

    it("covers SystemGpuImageBuffer dirty subrects, clearRectDirect, unbuffered bytes, and factory create") {
        SystemGpuImageBuffer.installFactory(preferVulkan = true)
        val created = ImageBuffer.create(width = 32, height = 32, doubleBuffer = true, antialias = true)
        expect(created is SystemGpuImageBuffer).toBe(true)
        val sysBuf = created as SystemGpuImageBuffer
        expect(sysBuf.backendTypeName.isNotEmpty()).toBe(true)
        expect(sysBuf.backendDescription.isNotEmpty()).toBe(true)

        // Full zero clearRectDirect fast path
        sysBuf.clearRectDirect(0, 0, 32, 32, RgbaColor.TRANSPARENT)
        // Partial subrect clearRectDirect + partial flush (minX > 0 so col-span loop executes)
        sysBuf.clearRectDirect(4, 4, 16, 16, RgbaColor(10, 20, 30, 255))
        sysBuf.flush()
        expect(sysBuf.directRgbaBytes()[(8 * 32 + 8) * 4]).toEqual(10.toByte())

        // Unbuffered dirty directRgbaBytes / directBgraBytes / readPixelsRgba auto-flush
        val unbuf = SystemGpuImageBuffer(width = 16, height = 16, doubleBuffer = false, gpuContext = GpuDevice.acquireOffscreenContext())
        unbuf.setPixel(2, 2, RgbaColor(50, 60, 70, 255))
        expect(unbuf.directRgbaBytes()[(2 * 16 + 2) * 4]).toEqual(50.toByte())
        unbuf.setPixel(3, 3, RgbaColor(80, 90, 100, 255))
        expect(unbuf.directBgraBytes()[(3 * 16 + 3) * 4]).toEqual(100.toByte())
        unbuf.setPixel(4, 4, RgbaColor(110, 120, 130, 255))
        val fullRead = unbuf.readPixelsRgba(0, 0, 16, 16)
        expect(fullRead[(4 * 16 + 4) * 4]).toEqual(110.toByte())
        val oobRead = unbuf.readPixelsRgba(-4, -4, 6, 6)
        expect(oobRead.size).toEqual(6 * 6 * 4)

        sysBuf.dispose()
        unbuf.dispose()
    }

    it("covers GpuAcceleratedContext2DBackend paths, roundRect SDF gradient/non-AA, drawImage COPY/alpha, and pixel IO") {
        val surface = SystemGpuImageBuffer(width = 96, height = 96, doubleBuffer = true)
        val ctx = surface.getContext("2d")
        expect(ctx.isContextLost()).toBe(false)

        // Non-axis-aligned fillRect fallback
        ctx.save()
        ctx.translate(40f, 10f)
        ctx.rotate(0.4f)
        ctx.setFillColor(RgbaColor(200, 40, 40, 255))
        ctx.fillRect(0f, 0f, 16f, 12f)
        ctx.restore()

        // Direct path operations on ctx
        ctx.beginPath()
        ctx.moveTo(5f, 5f)
        ctx.lineTo(25f, 5f)
        ctx.quadraticCurveTo(30f, 12f, 25f, 20f)
        ctx.bezierCurveTo(20f, 24f, 10f, 24f, 5f, 20f)
        ctx.arcTo(5f, 12f, 15f, 12f, 3f)
        ctx.arc(35f, 15f, 5f, 0f, PI.toFloat())
        ctx.ellipse(50f, 15f, 7f, 4f, 0f, 0f, (PI * 2.0).toFloat())
        ctx.rect(5f, 30f, 18f, 12f)
        ctx.roundRect(28f, 30f, 18f, 12f, 1f, 2f, 3f, 4f)
        ctx.closePath()
        ctx.setFillColor(RgbaColor(30, 180, 90, 255))
        ctx.fill()
        expect(ctx.isPointInPath(10f, 35f)).toBe(true)
        expect(ctx.isPointInStroke(5f, 35f)).toBe(true)

        // roundRect SDF with gradient fill, transform, and antialias = false
        val grad = ctx.createLinearGradient(0f, 50f, 40f, 50f)
            .addColorStop(0f, RgbaColor.RED)
            .addColorStop(1f, RgbaColor.BLUE)
        ctx.setFillGradient(grad)
        ctx.save()
        ctx.translate(2f, 2f)
        ctx.antialias = false
        ctx.beginPath()
        ctx.roundRect(5f, 50f, 30f, 20f, 6f)
        ctx.fill()
        ctx.restore()
        ctx.antialias = true

        // Non-AA stroke segment + COPY composite mode with and without clipMask
        ctx.save()
        ctx.antialias = false
        ctx.setStrokeColor(RgbaColor.WHITE)
        ctx.lineWidth = 2f
        ctx.strokeRect(50f, 50f, 20f, 15f)
        ctx.restore()

        val sprite = com.nexustools.genericui.image.ImageBuffer(6, 6, PixelFormat.RGBA_8888).apply {
            fill(RgbaColor(255, 255, 0, 200))
        }
        // COPY fast path on 3-arg drawImage
        ctx.save()
        ctx.globalCompositeOperation = ImageBufferCompositeOperation.COPY
        ctx.drawImage(sprite, 70f, 10f)
        // 5-arg and 9-arg with globalAlpha < 1 + clipMask
        ctx.globalAlpha = 0.6f
        ctx.drawImage(sprite, 70f, 25f, 10f, 10f)
        ctx.beginPath()
        ctx.roundRect(65f, 40f, 20f, 20f, 5f)
        ctx.clip()
        ctx.fillRect(65f, 40f, 20f, 20f)
        ctx.restore()

        // createImageData, putImageDataRgba, getImageDataRgba
        val imgData = ctx.createImageData(4, 4)
        expect(imgData.width).toEqual(4)
        val raw = ByteArray(4 * 4 * 4) { (-1).toByte() }
        ctx.putImageDataRgba(raw, 4, 4, 2, 75)
        val read = ctx.getImageDataRgba(2, 75, 4, 4)
        expect(read[0]).toEqual((-1).toByte())

        surface.flush()
        surface.dispose()
    }

    it("covers jvmMain PlatformFontEngine WOFF1 unwrapping, OS aliases, stretches, weights, baselines, alignments, and shadow blur") {
        PlatformFontEngine.clearRegisteredFontFaces()

        // Register uncompressed and zlib-compressed WOFF1 fonts -> exercises unwrapWoffIfNeeded + Fallback delegation
        val tables = makeMinimalSfntTables()
        val woffUncompressed = buildWoff1FromTables(tables, compress = false)
        val woffCompressed = buildWoff1FromTables(tables, compress = true)
        expect(PlatformFontEngine.registerFontFace("CovWoffRaw", woffUncompressed, weight = 400, italic = false)).toBe(true)
        expect(PlatformFontEngine.registerFontFace("CovWoffZip", woffCompressed, weight = 700, italic = true)).toBe(true)
        expect(PlatformFontEngine.fontMetrics("CovWoffRaw", 20f).ascent > 0f).toBe(true)
        expect(PlatformFontEngine.measureText("A", "CovWoffRaw", 20f).width > 0f).toBe(true)

        val buf = SystemGpuImageBuffer(width = 160, height = 120, doubleBuffer = false)
        try {
            val ctx = buf.getContext()

            // Exercise OS font family alias branches, all FontStretch, FontStyle, weight buckets, alignments & baselines
            val families = listOf("serif", "monospace", "arial", "inter", "roboto", "nonexistent-custom-font")
            val stretches = ImageBufferFontStretch.entries
            val baselines = ImageBufferTextBaseline.entries
            val aligns = ImageBufferTextAlign.entries

            for ((idx, fam) in families.withIndex()) {
                ctx.fontFamily = fam
                ctx.fontSizePx = 14f
                ctx.fontWeight = (100 + idx * 150).coerceIn(100, 900)
                ctx.fontStyle = ImageBufferFontStyle.entries[idx % ImageBufferFontStyle.entries.size]
                ctx.fontStretch = stretches[idx % stretches.size]
                ctx.textAlign = aligns[idx % aligns.size]
                ctx.textBaseline = baselines[idx % baselines.size]
                ctx.direction = if (idx % 2 == 0) ImageBufferTextDirection.LTR else ImageBufferTextDirection.RTL
                ctx.letterSpacingPx = 1f
                ctx.wordSpacingPx = 2f
                ctx.fontVariantCaps = if (idx % 2 == 0) ImageBufferFontVariantCaps.ALL_SMALL_CAPS else ImageBufferFontVariantCaps.NORMAL
                val m = ctx.measureText("Hello World")
                expect(m.width > 0f).toBe(true)
                ctx.fillText("Hello World", 80f, 30f + idx * 10f, maxWidth = 60f)
            }

            // Remaining stretches & weights + space-only glyph run + soft/blurred shadow + non-AA stroke
            for (st in stretches) {
                PlatformFontEngine.fontMetrics("sans-serif", 16f, 800, ImageBufferFontStyle.OBLIQUE, st)
            }
            PlatformFontEngine.fontMetrics("sans-serif", 16f, 900, ImageBufferFontStyle.NORMAL, ImageBufferFontStretch.ULTRA_EXPANDED)
            PlatformFontEngine.fontMetrics("sans-serif", 16f, 100, ImageBufferFontStyle.NORMAL, ImageBufferFontStretch.ULTRA_CONDENSED)

            ctx.setFillColor(RgbaColor.WHITE)
            ctx.setShadow(blur = 0.2f, color = RgbaColor(0, 0, 0, 200), offsetX = 1f, offsetY = 1f)
            ctx.fillText("   ", 20f, 20f) // whitespace-only outline bounds
            ctx.setShadow(blur = 4f, color = RgbaColor(0, 0, 0, 200), offsetX = 2f, offsetY = 2f)
            ctx.antialias = false
            ctx.setStrokeColor(RgbaColor.RED)
            ctx.strokeText("A B", 40f, 90f)

            // Fallback delegation renderText
            ctx.fontFamily = "CovWoffZip"
            ctx.fontWeight = 700
            ctx.fontStyle = ImageBufferFontStyle.ITALIC
            ctx.fillText("A", 10f, 100f)
        } finally {
            buf.dispose()
            PlatformFontEngine.clearRegisteredFontFaces()
        }
    }
}
