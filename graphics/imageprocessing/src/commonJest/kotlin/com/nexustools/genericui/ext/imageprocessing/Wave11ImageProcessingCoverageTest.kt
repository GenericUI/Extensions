package com.nexustools.genericui.ext.imageprocessing

import com.nexustools.genericui.ext.imageprocessing.codec.GifImageCodec
import com.nexustools.genericui.ext.imageprocessing.codec.ImageProcessingCodecInstaller
import com.nexustools.genericui.ext.imageprocessing.codec.WebpLosslessEncoder
import com.nexustools.genericui.ext.imageprocessing.context2d.Context2DClipMask
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuContext2DBackend
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuImageBuffer
import com.nexustools.genericui.ext.imageprocessing.context2d.FontLineMetrics
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer as Context2dImageBuffer
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer2DContext
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferCompositeOperation
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFillRule
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontStretch
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontStyle
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontVariantCaps
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferGradient2D
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferLineCap
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferLineJoin
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferMatrix2D
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferPath2D
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferPattern2D
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferPatternRepetition
import com.nexustools.genericui.image.ImageBuffer as CoreImageBuffer
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class W11DefaultArgsImageBuffer : Context2dImageBuffer() {
    override val backendTypeName: String = "W11"
    override val backendDescription: String = "Wave11"
    override var flushCount: Long = 0L
    override val context2D: ImageBuffer2DContext by lazy {
        DefaultCpuImageBuffer(width, height).getContext()
    }
    override fun resize(newWidth: Int, newHeight: Int) {
        updateDimensionsAndBytes(newWidth, newHeight, ByteArray(newWidth * newHeight * 4))
    }
    override fun flush() {
        flushCount++
        clearDirtyState()
    }
    override fun readPixelsRgba(x: Int, y: Int, width: Int, height: Int): ByteArray =
        ByteArray(width.coerceAtLeast(1) * height.coerceAtLeast(1) * 4)
    override fun writePixelsRgba(rgbaBytes: ByteArray, width: Int, height: Int, dx: Int, dy: Int) {}
    override fun directRgbaBytes(): ByteArray = bytes
    override fun directBgraBytes(): ByteArray = bytes.copyOf()
    override fun dispose() {}
}

private fun w11BuildMinimalGif(
    imgW: Int,
    imgH: Int,
    disposal: Int = 2,
    transparent: Boolean = true,
    lzwBytes: ByteArray = byteArrayOf(0x02, 0x04, 0x04, 0x05, 0x00),
    extraUnknownByte: Boolean = true
): ByteArray {
    val out = mutableListOf<Byte>()
    fun addAscii(s: String) { for (ch in s) out.add(ch.code.toByte()) }
    fun add16(v: Int) { out.add((v and 0xFF).toByte()); out.add(((v ushr 8) and 0xFF).toByte()) }

    addAscii("GIF89a")
    add16(4) // canvasW
    add16(4) // canvasH
    out.add(0x80.toByte()) // GCT flag = 1, 2 colors (size=2)
    out.add(0x00) // bgIndex
    out.add(0x00) // pixelAspect
    // GCT: 2 colors (black, white)
    out.add(0); out.add(0); out.add(0)
    out.add(0xFF.toByte()); out.add(0xFF.toByte()); out.add(0xFF.toByte())

    // Graphic Control Extension
    out.add(0x21); out.add(0xF9.toByte()); out.add(0x04)
    val packed = ((disposal and 0x07) shl 2) or (if (transparent) 1 else 0)
    out.add(packed.toByte())
    add16(10) // delay
    out.add(0x00) // transparent index
    out.add(0x00) // block terminator

    // Image Descriptor
    out.add(0x2C)
    add16(0); add16(0)
    add16(imgW); add16(imgH)
    out.add(0x00) // no LCT
    // LZW minimum code size + sub-block
    out.add(0x02)
    out.add(lzwBytes.size.toByte())
    for (b in lzwBytes) out.add(b)
    out.add(0x00) // sub-block terminator

    if (extraUnknownByte) {
        out.add(0x01) // unknown block byte -> breaks gracefully at line 245
    } else {
        out.add(0x3B) // trailer
    }
    return out.toByteArray()
}

@JestSuite
val wave11ImageProcessingCoverageSuite: JestSuiteNode = jestSuite("Wave11ImageProcessingCoverageTest") {

    it("covers all ImageBuffer2DContext.DefaultImpls methods and default overloads", timeoutMs = 15_000L) {
        val buf = DefaultCpuImageBuffer(32, 32, doubleBuffer = true)
        val ctx: ImageBuffer2DContext = buf.getContext()

        expect(ctx.width).toBe(32)
        expect(ctx.height).toBe(32)
        expect(ctx.swapCount).toBe(0L)
        expect(ctx.isContextLost()).toBe(false)

        ctx.resize(40, 40)
        expect(ctx.width).toBe(40)
        ctx.resizeSurface(48, 48)
        expect(ctx.height).toBe(48)
        ctx.swapBuffers()
        expect(ctx.swapCount).toBe(1L)

        ctx.setTransform(ImageBufferMatrix2D.IDENTITY)
        ctx.setGlobalAlpha(0.5f)
        ctx.setGlobalAlpha(1.2f, clamp = false)
        expect(ctx.globalAlpha).toBe(1.2f)
        ctx.setGlobalAlpha(1.0f)

        ctx.setGlobalCompositeOperation(ImageBufferCompositeOperation.MULTIPLY)
        ctx.setGlobalCompositeOperation(ImageBufferCompositeOperation.SOURCE_OVER, resetAlpha = true)
        ctx.setGlobalCompositeOperation("screen")
        expect(ctx.globalCompositeOperation).toBe(ImageBufferCompositeOperation.SCREEN)
        ctx.setGlobalCompositeOperation(ImageBufferCompositeOperation.SOURCE_OVER)

        ctx.setFillColor(RgbaColor.RED)
        ctx.setStrokeColor(RgbaColor.BLUE)
        val lg = ctx.createLinearGradient(0f, 0f, 20f, 20f).addColorStop(0f, RgbaColor.RED).addColorStop(1f, RgbaColor.BLUE)
        val rg = ctx.createRadialGradient(10f, 10f, 1f, 10f, 10f, 10f)
        val cg = ctx.createConicGradient(0f, 10f, 10f)
        expect(cg.kind.gpuCode >= 0).toBe(true)
        ctx.setFillGradient(lg)
        ctx.setStrokeGradient(rg)

        val coreSrc = CoreImageBuffer(4, 4, PixelFormat.RGBA_8888)
        val patDefault = ctx.createPattern(coreSrc)
        val patNoRepeat = ctx.createPattern(coreSrc, ImageBufferPatternRepetition.NO_REPEAT)
        ctx.setFillPattern(patDefault)
        ctx.setStrokePattern(patNoRepeat)

        ctx.setShadow(2f, RgbaColor.BLACK)
        ctx.setShadow(3f, RgbaColor.RED, 1f, 2f)
        ctx.clearShadow()
        expect(ctx.shadowBlur).toBe(0f)

        ctx.setLineWidth(2f)
        ctx.setLineWidth(0f, minWidth = 0.5f)
        ctx.setLineCap(ImageBufferLineCap.ROUND)
        ctx.setLineCap(ImageBufferLineCap.SQUARE, resetDash = true)
        ctx.setLineCap("butt")
        ctx.setLineJoin(ImageBufferLineJoin.BEVEL)
        ctx.setLineJoin(ImageBufferLineJoin.MITER, miterLimitPx = 6f)
        ctx.setLineJoin("round")
        ctx.setMiterLimit(5f)
        ctx.setMiterLimit(1f, minLimit = 2f)
        ctx.setLineDash(floatArrayOf(2f, 2f))

        ctx.beginPath()
        ctx.arc(16f, 16f, 6f, 0f, 3.14f)
        ctx.ellipse(24f, 24f, 6f, 4f)
        ctx.fill()
        ctx.stroke()

        val p = ImageBufferPath2D().apply {
            rect(4f, 4f, 20f, 20f)
        }
        ctx.fill(p)
        expect(ctx.isPointInPath(16f, 19f)).toBe(true)
        expect(ctx.isPointInPath(p, 10f, 10f)).toBe(true)
        ctx.save()
        ctx.clip()
        ctx.clip(p)
        ctx.restore()

        ctx.setFont("sans-serif", 12f)
        ctx.setFont("sans-serif", 14f, 700, true)
        ctx.setFont("sans-serif", 16f, 600, ImageBufferFontStyle.OBLIQUE)
        ctx.setFont(
            "sans-serif",
            16f,
            500,
            ImageBufferFontStyle.NORMAL,
            ImageBufferFontStretch.CONDENSED,
            ImageBufferFontVariantCaps.SMALL_CAPS
        )
        ctx.fillText("Hi", 2f, 20f)
        ctx.strokeText("Hi", 2f, 20f)
        expect(ctx.measureTextWidth("Hi") > 0f).toBe(true)

        ctx.drawImageBuffer(coreSrc, 1f, 1f)
        ctx.putImageData(coreSrc, 2, 2)
        expect(ctx.presentFrontBufferRgba().size).toBe(48 * 48 * 4)
        expect(ctx.presentFrontBufferBgra().size).toBe(48 * 48 * 4)
        expect(ctx.toImageBuffer().width).toBe(48)

        ctx.stampBrushStroke(2f, 2f, 8f, 8f, 2f, 0.5f, RgbaColor.GREEN)
        ctx.floodFill(1, 1, RgbaColor.WHITE)
    }

    it("covers ImageBuffer, DefaultCpuImageBuffer, Context2DClipMask, ImageBufferPath2D, Composite, Gradient, Pattern, and FontEngine edges", timeoutMs = 15_000L) {
        // ImageBuffer default-arg constructor + DefaultCpuImageBuffer default-arg + full readPixelsRgba fast path
        val defBuf = DefaultCpuImageBuffer()
        expect(defBuf.width).toBe(800)
        expect(defBuf.height).toBe(600)
        expect(defBuf.readPixelsRgba(0, 0, 800, 600).size).toBe(800 * 600 * 4)

        val createdDefault = Context2dImageBuffer.create()
        expect(createdDefault.width).toBe(800)

        val customDefault = W11DefaultArgsImageBuffer()
        expect(customDefault.enableDirtyTracking).toBe(true)
        expect(customDefault.isDirty).toBe(false)
        expect(customDefault.dirtyMinX).toBe(0)
        expect(customDefault.dirtyMinY).toBe(0)
        expect(customDefault.dirtyMaxX).toBe(0)
        expect(customDefault.dirtyMaxY).toBe(0)

        // Context2DClipMask: exact axis-aligned rect polygon, empty baseCov skip, rw<=0, oversized rounded rect radii
        val rectPoly = ImageBufferPath2D().apply {
            moveTo(2f, 2f)
            lineTo(10f, 2f)
            lineTo(10f, 10f)
            lineTo(2f, 10f)
            closePath()
        }
        val maskAabb = Context2DClipMask.unrestricted()
            .intersectWithPath(rectPoly, ImageBufferMatrix2D.IDENTITY, ImageBufferFillRule.NONZERO, 20, 20)
        expect(maskAabb.sampleCoverage(5, 5)).toBe(1f)
        expect(maskAabb.sampleCoverage(15, 15)).toBe(0f)

        // Non-overlapping polygon after mask creates baseCov <= 0f skips
        val disjointTri = ImageBufferPath2D().apply {
            moveTo(0f, 0f); lineTo(15f, 0f); lineTo(15f, 15f); closePath()
        }
        val maskPoly = maskAabb.intersectWithPath(disjointTri, ImageBufferMatrix2D.IDENTITY, ImageBufferFillRule.EVENODD, 20, 20)
        expect(maskPoly.sampleCoverage(14, 14)).toBe(0f)

        // Zero-width roundRect clip
        val zeroRr = ImageBufferPath2D().apply { roundRect(2f, 2f, 0f, 8f, 2f) }
        val emptyMask = Context2DClipMask.unrestricted()
            .intersectWithPath(zeroRr, ImageBufferMatrix2D.IDENTITY, ImageBufferFillRule.NONZERO, 20, 20)
        expect(emptyMask.sampleCoverage(2, 2)).toBe(0f)

        // Oversized corner radii triggering minScale < 1f + intersectRoundedRectSdf on existing mask with baseCov <= 0f
        val hugeRr = ImageBufferPath2D().apply {
            roundRect(0f, 0f, 10f, 10f, 20f, 20f, 20f, 20f)
        }
        val maskedRr = maskPoly.intersectWithPath(hugeRr, ImageBufferMatrix2D.IDENTITY, ImageBufferFillRule.NONZERO, 20, 20)
        expect(maskedRr.sampleCoverage(5, 5) >= 0f).toBe(true)

        // ImageBufferPath2D: collinear 180-deg arcTo (bisectorLen <= 1e-5f), no-moveTo toPolylines, malformed SVG '+' & unknown cmd 'X'
        val pathNoMoveLine = ImageBufferPath2D().apply {
            lineTo(5f, 5f)
            lineTo(10f, 5f)
        }
        expect(pathNoMoveLine.toPolylines().size).toBe(1)
        val pathNoMoveQuad = ImageBufferPath2D().apply { quadraticCurveTo(2f, 4f, 6f, 0f) }
        expect(pathNoMoveQuad.toPolylines().size).toBe(1)
        val pathNoMoveBezier = ImageBufferPath2D().apply { bezierCurveTo(1f, 2f, 3f, 4f, 5f, 0f) }
        expect(pathNoMoveBezier.toPolylines().size).toBe(1)

        val collinearArc = ImageBufferPath2D().apply {
            moveTo(0f, 0f)
            arcTo(10f, 0f, 0f, 0f, 5f)
        }
        expect(collinearArc.commandCount >= 2).toBe(true)

        val malformedSvg = ImageBufferPath2D("M + X 0 0 L 5 5")
        expect(malformedSvg.isEmpty()).toBe(true)

        val recoveredSvg = ImageBufferPath2D("? M 0 0 L 5 5")
        expect(recoveredSvg.isEmpty()).toBe(false)
        expect(recoveredSvg.commandCount).toBe(2)

        // ImageBufferCompositeOperation setLum clamping (n < 0 and x > 1)
        val darkClip = ImageBufferCompositeOperation.COLOR.blend(RgbaColor(255, 0, 0, 255), RgbaColor(10, 10, 10, 255))
        val brightClip = ImageBufferCompositeOperation.COLOR.blend(RgbaColor(255, 0, 0, 255), RgbaColor(245, 245, 245, 255))
        expect(darkClip.a).toBe(255)
        expect(brightClip.a).toBe(255)

        // ImageBufferGradient2D.interpolateStops fallback + ImageBufferPattern2D NO_REPEAT default smoothing
        val grad = ImageBufferGradient2D.linear(0f, 0f, 10f, 0f).apply {
            addColorStop(0.2f, RgbaColor.RED)
            addColorStop(0.8f, RgbaColor.BLUE)
        }
        expect(grad.sampleAt(10f, 0f)).toEqual(RgbaColor.BLUE)

        val pat = ImageBufferPattern2D(CoreImageBuffer(4, 4, PixelFormat.RGBA_8888), ImageBufferPatternRepetition.NO_REPEAT)
        expect(pat.sampleAt(0.1f, 0.1f).a).toBe(0)

        // ScalableVectorFontEngine OBLIQUE + dot/quad glyphs & FontLineMetrics
        val textBuf = DefaultCpuImageBuffer(64, 32)
        val textCtx = DefaultCpuContext2DBackend(textBuf)
        textCtx.setFont("sans-serif", 16f, 400, ImageBufferFontStyle.OBLIQUE)
        textCtx.fillText("i.O!?", 2f, 22f)
        textCtx.strokeText("i.O!?", 2f, 22f)
        val fontMetrics = FontLineMetrics(12f, 4f)
        expect(fontMetrics.lineHeight).toBe(16f)
        expect(fontMetrics.capHeight > 0f).toBe(true)

        // Dashed stroke triggering isDashOn float-sum edge
        val dashBuf = DefaultCpuImageBuffer(24, 24)
        val dashCtx = DefaultCpuContext2DBackend(dashBuf)
        dashCtx.setLineDash(floatArrayOf(0.1f, 0.2f, 0.3f), offset = 0.59999996f)
        dashCtx.beginPath()
        dashCtx.moveTo(0f, 10f)
        dashCtx.lineTo(20f, 10f)
        dashCtx.stroke()
    }

    it("covers GifImageCodec, WebpLosslessEncoder, and ImageProcessingCodecInstaller error and edge paths", timeoutMs = 15_000L) {
        // GifImageCodec invalid header
        var gifThrew = false
        try {
            GifImageCodec.decode(ByteArray(4))
        } catch (_: IllegalArgumentException) {
            gifThrew = true
        }
        expect(gifThrew).toBe(true)

        // GifImageCodec valid 1x1 + disposal=2 with transparency + unknown byte 0x01
        val gifEdge = w11BuildMinimalGif(imgW = 2, imgH = 2, disposal = 2, transparent = true, extraUnknownByte = true)
        val decodedGif = GifImageCodec.decode(gifEdge)
        expect(decodedGif.width).toBe(4)

        // GifImageCodec zero-pixel frame (imgW=0, imgH=0) -> pixelCount == 0 -> IntArray(0)
        val gifEmptyFrame = w11BuildMinimalGif(imgW = 0, imgH = 0, extraUnknownByte = false)
        expect(GifImageCodec.decode(gifEmptyFrame).width).toBe(4)

        // WebpLosslessEncoder dimension guard & truncated buffer guard & BitWriter growth
        var dimThrew = false
        try {
            WebpLosslessEncoder.encode(CoreImageBuffer(20000, 1, PixelFormat.RGBA_8888))
        } catch (_: IllegalArgumentException) {
            dimThrew = true
        }
        expect(dimThrew).toBe(true)

        var truncThrew = false
        try {
            val badBuf = CoreImageBuffer(10, 10, PixelFormat.RGBA_8888, bytes = ByteArray(4))
            WebpLosslessEncoder.encode(badBuf)
        } catch (_: IllegalArgumentException) {
            truncThrew = true
        }
        expect(truncThrew).toBe(true)

        // Larger noisy buffer to force WebpLosslessEncoder BitWriter buf growth (> initial size)
        val noisyBytes = ByteArray(64 * 64 * 4) { i -> ((i * 73 + 17) and 0xFF).toByte() }
        val encodedWebp = WebpLosslessEncoder.encode(CoreImageBuffer(64, 64, PixelFormat.RGBA_8888, bytes = noisyBytes))
        expect(encodedWebp.size > 20).toBe(true)

        // ImageProcessingCodecInstaller hook fallback & PNG roundtrip
        ImageProcessingCodecInstaller.install()
        val pngBytes = ImageLoader.encode(
            CoreImageBuffer(4, 4, PixelFormat.RGBA_8888),
            ImageEncodeOptions(format = ImageFormat.PNG)
        )
        val loadedPng = ImageLoader.loadFromBytes(pngBytes)
        expect(loadedPng.width).toBe(4)
    }
}
