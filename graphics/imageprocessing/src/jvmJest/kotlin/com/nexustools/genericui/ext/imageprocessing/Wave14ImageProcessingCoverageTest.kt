package com.nexustools.genericui.ext.imageprocessing

import com.nexustools.genericui.ext.imageprocessing.codec.GifImageCodec
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuImageBuffer
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer as Context2dImageBuffer
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer2DContext
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferCompositeOperation
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFillRule
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontKerning
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontStretch
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontStyle
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontVariantCaps
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferImageSmoothingQuality
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferLineCap
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferLineJoin
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferMatrix2D
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferPaintStyle
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferPath2D
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferPatternRepetition
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextAlign
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextBaseline
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextDirection
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextMetrics
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextRendering
import com.nexustools.genericui.ext.imageprocessing.context2d.PlatformFontEngine
import com.nexustools.genericui.ext.imageprocessing.context2d.SystemGpuImageBuffer
import com.nexustools.genericui.image.ImageBuffer as CoreImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class W14MinimalContext2D(
    override val imageBuffer: Context2dImageBuffer
) : ImageBuffer2DContext {
    override var antialias: Boolean = true
    override var globalAlpha: Float = 1f
    override var globalCompositeOperation: ImageBufferCompositeOperation = ImageBufferCompositeOperation.SOURCE_OVER
    override var imageSmoothingEnabled: Boolean = true
    override var imageSmoothingQuality: ImageBufferImageSmoothingQuality = ImageBufferImageSmoothingQuality.LOW
    override var filter: String = "none"
    override var fillStyle: ImageBufferPaintStyle = ImageBufferPaintStyle.solid(RgbaColor.BLACK)
    override var strokeStyle: ImageBufferPaintStyle = ImageBufferPaintStyle.solid(RgbaColor.BLACK)
    override var shadowBlur: Float = 0f
    override var shadowColor: RgbaColor = RgbaColor.TRANSPARENT
    override var shadowOffsetX: Float = 0f
    override var shadowOffsetY: Float = 0f
    override var lineWidth: Float = 1f
    override var lineCap: ImageBufferLineCap = ImageBufferLineCap.BUTT
    override var lineJoin: ImageBufferLineJoin = ImageBufferLineJoin.MITER
    override var miterLimit: Float = 10f
    override var lineDashOffset: Float = 0f
    override var fontFamily: String = "sans-serif"
    override var fontSizePx: Float = 14f
    override var fontWeight: Int = 400
    override var fontStyle: ImageBufferFontStyle = ImageBufferFontStyle.NORMAL
    override var textAlign: ImageBufferTextAlign = ImageBufferTextAlign.START
    override var textBaseline: ImageBufferTextBaseline = ImageBufferTextBaseline.ALPHABETIC
    override var direction: ImageBufferTextDirection = ImageBufferTextDirection.LTR
    override var letterSpacingPx: Float = 0f
    override var wordSpacingPx: Float = 0f
    override var fontKerning: ImageBufferFontKerning = ImageBufferFontKerning.AUTO
    override var fontStretch: ImageBufferFontStretch = ImageBufferFontStretch.NORMAL
    override var fontVariantCaps: ImageBufferFontVariantCaps = ImageBufferFontVariantCaps.NORMAL
    override var textRendering: ImageBufferTextRendering = ImageBufferTextRendering.AUTO

    private var matrix = ImageBufferMatrix2D.IDENTITY
    private var dash = FloatArray(0)
    var drawnCount = 0

    override fun reset() {}
    override fun save() {}
    override fun restore() {}
    override fun scale(sx: Float, sy: Float) {}
    override fun rotate(angleRadians: Float) {}
    override fun translate(dx: Float, dy: Float) {}
    override fun transform(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float) {}
    override fun setTransform(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float) {
        matrix = ImageBufferMatrix2D(a, b, c, d, e, f)
    }
    override fun getTransform(): ImageBufferMatrix2D = matrix
    override fun resetTransform() { matrix = ImageBufferMatrix2D.IDENTITY }
    override fun setLineDash(segments: FloatArray, offset: Float) {
        dash = segments.copyOf()
        lineDashOffset = offset
    }
    override fun getLineDash(): FloatArray = dash.copyOf()
    override fun clearRect(x: Float, y: Float, width: Float, height: Float) {}
    override fun fillRect(x: Float, y: Float, width: Float, height: Float) {}
    override fun strokeRect(x: Float, y: Float, width: Float, height: Float) {}
    override fun beginPath() {}
    override fun closePath() {}
    override fun moveTo(x: Float, y: Float) {}
    override fun lineTo(x: Float, y: Float) {}
    override fun quadraticCurveTo(cpx: Float, cpy: Float, x: Float, y: Float) {}
    override fun bezierCurveTo(cp1x: Float, cp1y: Float, cp2x: Float, cp2y: Float, x: Float, y: Float) {}
    override fun arcTo(x1: Float, y1: Float, x2: Float, y2: Float, radius: Float) {}
    override fun arc(x: Float, y: Float, radius: Float, startAngle: Float, endAngle: Float, counterClockwise: Boolean) {}
    override fun ellipse(x: Float, y: Float, radiusX: Float, radiusY: Float, rotation: Float, startAngle: Float, endAngle: Float, counterClockwise: Boolean) {}
    override fun rect(x: Float, y: Float, width: Float, height: Float) {}
    override fun roundRect(x: Float, y: Float, width: Float, height: Float, radius: Float) {}
    override fun roundRect(x: Float, y: Float, width: Float, height: Float, topLeftRadius: Float, topRightRadius: Float, bottomRightRadius: Float, bottomLeftRadius: Float) {}
    override fun fill(fillRule: ImageBufferFillRule) {}
    override fun fill(path: ImageBufferPath2D, fillRule: ImageBufferFillRule) {}
    override fun stroke() {}
    override fun stroke(path: ImageBufferPath2D) {}
    override fun clip(fillRule: ImageBufferFillRule) {}
    override fun clip(path: ImageBufferPath2D, fillRule: ImageBufferFillRule) {}
    override fun isPointInPath(x: Float, y: Float, fillRule: ImageBufferFillRule): Boolean = true
    override fun isPointInPath(path: ImageBufferPath2D, x: Float, y: Float, fillRule: ImageBufferFillRule): Boolean = true
    override fun isPointInStroke(x: Float, y: Float): Boolean = false
    override fun isPointInStroke(path: ImageBufferPath2D, x: Float, y: Float): Boolean = false
    override fun fillText(text: String, x: Float, y: Float, maxWidth: Float?) {}
    override fun strokeText(text: String, x: Float, y: Float, maxWidth: Float?) {}
    override fun measureText(text: String): ImageBufferTextMetrics = ImageBufferTextMetrics(
        width = text.length * 6f,
        actualBoundingBoxLeft = 0f,
        actualBoundingBoxRight = text.length * 6f,
        fontBoundingBoxAscent = 10f,
        fontBoundingBoxDescent = 3f,
        actualBoundingBoxAscent = 9f,
        actualBoundingBoxDescent = 2f,
        emHeightAscent = 10f,
        emHeightDescent = 3f,
        hangingBaseline = 8f,
        alphabeticBaseline = 0f,
        ideographicBaseline = -2f
    )
    override fun drawImage(image: CoreImageBuffer, dx: Float, dy: Float) { drawnCount++ }
    override fun drawImage(image: CoreImageBuffer, dx: Float, dy: Float, dWidth: Float, dHeight: Float) { drawnCount++ }
    override fun drawImage(image: CoreImageBuffer, sx: Float, sy: Float, sWidth: Float, sHeight: Float, dx: Float, dy: Float, dWidth: Float, dHeight: Float) { drawnCount++ }
    override fun createImageData(width: Int, height: Int): CoreImageBuffer = CoreImageBuffer(width, height, PixelFormat.RGBA_8888)
    override fun getImageData(x: Int, y: Int, width: Int, height: Int): CoreImageBuffer = CoreImageBuffer(width, height, PixelFormat.RGBA_8888)
    override fun putImageData(imageData: CoreImageBuffer, dx: Int, dy: Int, dirtyX: Int, dirtyY: Int, dirtyWidth: Int, dirtyHeight: Int) {}
    override fun putImageDataRgba(rgbaBytes: ByteArray, width: Int, height: Int, dx: Int, dy: Int) {}
    override fun getImageDataRgba(x: Int, y: Int, width: Int, height: Int): ByteArray = ByteArray(width * height * 4)
    override fun stampBrushStroke(x0: Float, y0: Float, x1: Float, y1: Float, radius: Float, hardness: Float, color: RgbaColor, opacity: Float, erase: Boolean) {}
    override fun fillLinearGradient(x0: Float, y0: Float, x1: Float, y1: Float, startColor: RgbaColor, endColor: RgbaColor, rectX: Float, rectY: Float, rectW: Float, rectH: Float) {}
    override fun floodFill(seedX: Int, seedY: Int, fillColor: RgbaColor, tolerance: Int) {}
}

private fun w14PutBe32(dst: ByteArray, off: Int, v: Int) {
    dst[off] = ((v ushr 24) and 0xFF).toByte()
    dst[off + 1] = ((v ushr 16) and 0xFF).toByte()
    dst[off + 2] = ((v ushr 8) and 0xFF).toByte()
    dst[off + 3] = (v and 0xFF).toByte()
}

@JestSuite
val wave14ImageProcessingCoverageSuite: JestSuiteNode = jestSuite("Wave14ImageProcessingCoverage") {

    it("invokes every ImageBuffer2DContext default method and property on minimal implementation", timeoutMs = 10_000L) {
        val buf = DefaultCpuImageBuffer(16, 16, doubleBuffer = true)
        val ctx: ImageBuffer2DContext = W14MinimalContext2D(buf)
        try {
            expect(ctx.width).toBe(16)
            expect(ctx.height).toBe(16)
            expect(ctx.isContextLost()).toBe(false)

            ctx.resize(20, 20)
            expect(ctx.width).toBe(20)
            ctx.resizeSurface(24, 24)
            expect(ctx.height).toBe(24)
            ctx.swapBuffers()
            expect(ctx.swapCount >= 1L).toBe(true)

            val m = ImageBufferMatrix2D(1f, 0f, 0f, 1f, 3f, 4f)
            ctx.setTransform(m)
            expect(ctx.getTransform()).toEqual(m)

            ctx.setGlobalAlpha(1.5f)
            expect(ctx.globalAlpha).toEqual(1.0f)
            ctx.setGlobalAlpha(-0.5f, clamp = false)
            expect(ctx.globalAlpha).toEqual(-0.5f)
            ctx.setGlobalCompositeOperation(ImageBufferCompositeOperation.MULTIPLY, resetAlpha = true)
            expect(ctx.globalAlpha).toEqual(1.0f)
            expect(ctx.globalCompositeOperation).toEqual(ImageBufferCompositeOperation.MULTIPLY)
            ctx.setGlobalCompositeOperation("screen")
            expect(ctx.globalCompositeOperation).toEqual(ImageBufferCompositeOperation.SCREEN)

            ctx.setFillColor(RgbaColor.RED)
            ctx.setStrokeColor(RgbaColor.BLUE)
            val lin = ctx.createLinearGradient(0f, 0f, 10f, 10f)
            val rad = ctx.createRadialGradient(5f, 5f, 1f, 5f, 5f, 8f)
            val con = ctx.createConicGradient(0f, 5f, 5f)
            expect(lin.stopsCount).toBe(0)
            expect(rad.stopsCount).toBe(0)
            expect(con.stopsCount).toBe(0)
            ctx.setFillGradient(lin)
            ctx.setStrokeGradient(rad)

            val img = CoreImageBuffer(4, 4, PixelFormat.RGBA_8888)
            val pat = ctx.createPattern(img, ImageBufferPatternRepetition.REPEAT)
            ctx.setFillPattern(pat)
            ctx.setStrokePattern(pat)

            ctx.setShadow(4f, RgbaColor.BLACK, 1f, 2f)
            expect(ctx.shadowBlur).toEqual(4f)
            ctx.clearShadow()
            expect(ctx.shadowBlur).toEqual(0f)

            ctx.setLineWidth(0f)
            expect(ctx.lineWidth > 0f).toBe(true)
            ctx.lineDashOffset = 3f
            ctx.setLineCap(ImageBufferLineCap.ROUND, resetDash = true)
            expect(ctx.lineDashOffset).toEqual(0f)
            ctx.setLineCap("square")
            expect(ctx.lineCap).toEqual(ImageBufferLineCap.SQUARE)
            ctx.setLineJoin(ImageBufferLineJoin.BEVEL, miterLimitPx = 5f)
            expect(ctx.miterLimit).toEqual(5f)
            ctx.setLineJoin("round")
            expect(ctx.lineJoin).toEqual(ImageBufferLineJoin.ROUND)
            ctx.setMiterLimit(0f)
            expect(ctx.miterLimit > 0f).toBe(true)
            ctx.setLineDash(floatArrayOf(2f, 2f))

            val path = ImageBufferPath2D().apply { moveTo(0f, 0f); lineTo(5f, 5f); closePath() }
            ctx.arc(4f, 4f, 2f, 0f, 3.14f)
            ctx.ellipse(4f, 4f, 3f, 2f)
            ctx.fill()
            ctx.fill(path)
            ctx.clip()
            ctx.clip(path)
            expect(ctx.isPointInPath(1f, 1f)).toBe(true)
            expect(ctx.isPointInPath(path, 1f, 1f)).toBe(true)

            ctx.setFont("monospace", 16f, 700, italic = true)
            expect(ctx.fontStyle).toEqual(ImageBufferFontStyle.ITALIC)
            ctx.setFont("sans-serif", 18f)
            expect(ctx.measureTextWidth("ABC") > 0f).toBe(true)
            ctx.fillText("Hi", 2f, 10f)
            ctx.strokeText("Hi", 2f, 10f)

            ctx.drawImageBuffer(img, 0f, 0f)
            ctx.putImageData(img, 0, 0)
            expect(ctx.presentFrontBufferRgba().size).toBe(24 * 24 * 4)
            expect(ctx.presentFrontBufferBgra().size).toBe(24 * 24 * 4)
            expect(ctx.toImageBuffer().width).toBe(24)

            ctx.stampBrushStroke(0f, 0f, 4f, 4f, 2f, 0.5f, RgbaColor.RED)
            ctx.floodFill(1, 1, RgbaColor.GREEN)
        } finally {
            buf.dispose()
        }
    }

    it("covers ImageBufferPath2D collinear arcTo/empty-subpath curves, Context2DClipMask, SystemGpuImageBuffer partial-dirty BGRA, GifImageCodec LZW edge cases, and PlatformFontEngine aliases/WOFF1", timeoutMs = 15_000L) {
        // 1. ImageBufferPath2D: collinear 180-deg arcTo (bisectorLen <= 1e-5f) and curves without prior moveTo
        val p = ImageBufferPath2D()
        p.moveTo(0f, 0f)
        p.arcTo(10f, 0f, 20f, 0f, 5f)
        expect(p.toPolylines().isNotEmpty()).toBe(true)

        val pLineNoMove = ImageBufferPath2D().apply { lineTo(5f, 5f) }
        expect(pLineNoMove.commandCount).toBe(1)
        expect(pLineNoMove.toPolylines().size).toBe(0)

        val pQuadNoMove = ImageBufferPath2D().apply { quadraticCurveTo(5f, 10f, 10f, 0f) }
        expect(pQuadNoMove.toPolylines().size).toBe(1)

        val pBezNoMove = ImageBufferPath2D().apply { bezierCurveTo(2f, 8f, 8f, 8f, 10f, 0f) }
        expect(pBezNoMove.toPolylines().size).toBe(1)

        val pAfterClose = ImageBufferPath2D().apply {
            moveTo(0f, 0f)
            lineTo(5f, 0f)
            closePath()
            lineTo(5f, 5f)
            closePath()
            quadraticCurveTo(5f, 10f, 10f, 0f)
            closePath()
            bezierCurveTo(2f, 8f, 8f, 8f, 10f, 0f)
        }
        expect(pAfterClose.toPolylines().size).toBe(1)

        // 2. Context2DClipMask via DefaultCpuImageBuffer: zero-size rounded rect, oversized corner radii scaling, and secondary path clip over 0-cov pixels
        val clipBuf = DefaultCpuImageBuffer(20, 20)
        try {
            val clipCtx = clipBuf.getContext()
            clipCtx.save()
            clipCtx.beginPath()
            clipCtx.roundRect(0f, 0f, 0f, 10f, 2f)
            clipCtx.clip()
            clipCtx.fillRect(0f, 0f, 20f, 20f)
            clipCtx.restore()

            clipCtx.save()
            clipCtx.beginPath()
            clipCtx.roundRect(0f, 0f, 12f, 12f, 20f, 20f, 20f, 20f)
            clipCtx.clip()
            val polyClip = ImageBufferPath2D().apply {
                moveTo(0f, 0f)
                lineTo(12f, 0f)
                lineTo(12f, 12f)
                lineTo(0f, 12f)
                closePath()
            }
            clipCtx.clip(polyClip)
            clipCtx.setFillColor(RgbaColor.RED)
            clipCtx.fillRect(0f, 0f, 12f, 12f)
            clipCtx.restore()
            expect(clipBuf.readPixelsRgba(0, 0, 1, 1)[3].toInt() and 0xFF).toBe(0)
        } finally {
            clipBuf.dispose()
        }

        // 3. SystemGpuImageBuffer: default ctor + doubleBuffer partial dirty directBgraBytes() before flush
        val defaultGpuBuf = SystemGpuImageBuffer()
        expect(defaultGpuBuf.width).toBe(800)
        expect(defaultGpuBuf.height).toBe(600)
        defaultGpuBuf.dispose()

        val dblGpuBuf = SystemGpuImageBuffer(16, 16, doubleBuffer = true)
        try {
            val gctx = dblGpuBuf.getContext()
            gctx.setFillColor(RgbaColor.RED)
            gctx.fillRect(2f, 2f, 4f, 4f)
            val bgra = dblGpuBuf.directBgraBytes()
            expect(bgra.size).toBe(16 * 16 * 4)
        } finally {
            dblGpuBuf.dispose()
        }

        // 4. PlatformFontEngine: serif / arial / inter font stacks + truncated WOFF1 stream
        val cpuBuf = DefaultCpuImageBuffer(64, 32)
        try {
            val cctx = cpuBuf.getContext()
            for (fam in listOf("serif", "arial", "inter")) {
                cctx.setFont(fam, 12f)
                expect(cctx.measureTextWidth("Hello") > 0f).toBe(true)
                cctx.fillText("Hello", 2f, 16f)
            }
        } finally {
            cpuBuf.dispose()
        }

        // Truncated WOFF1 (1 table with compressedLength < origLength and empty zlib stream)
        val woff = ByteArray(44 + 20)
        w14PutBe32(woff, 0, 0x774F4646) // 'wOFF'
        w14PutBe32(woff, 4, 0x00010000)
        w14PutBe32(woff, 8, woff.size)
        woff[12] = 0; woff[13] = 1 // numTables = 1
        "head".encodeToByteArray().copyInto(woff, 44)
        w14PutBe32(woff, 48, woff.size) // offset at EOF -> compLength truncated
        w14PutBe32(woff, 52, 0)         // compLength = 0
        w14PutBe32(woff, 56, 54)        // origLength = 54 != compLength -> enters Inflater + needsInput()
        expect(PlatformFontEngine.registerFontFace("W14TruncWoff", woff)).toBe(false)

        // 5. GifImageCodec: GCE with extra sub-block (skipSubBlocks) + LZW KwKwK (code == nextCode) & invalid code > nextCode
        val gifBytes = byteArrayOf(
            // Header GIF89a + LSD (3x3, GCT=2 colors) + GCT (2*3 bytes)
            'G'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), '8'.code.toByte(), '9'.code.toByte(), 'a'.code.toByte(),
            0x03, 0x00, 0x03, 0x00, 0x80.toByte(), 0x00, 0x00,
            0x00, 0x00, 0x00, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
            // GCE with non-zero terminator byte 0x01 followed by 1 dummy byte then 0x00 terminator
            0x21, 0xF9.toByte(), 0x04, 0x00, 0x02, 0x00, 0x00,
            0x01, 0x00, 0x00,
            // Image Descriptor (3x3)
            0x2C, 0x00, 0x00, 0x00, 0x00, 0x03, 0x00, 0x03, 0x00, 0x00,
            // LZW minCodeSize=2; codes: Clear(4), 0, 6(KwKwK), 7(KwKwK -> codeSize=4), 10(>nextCode=8 -> break)
            0x02, 0x02, 0x84.toByte(), 0xAF.toByte(), 0x00,
            // Trailer
            0x3B
        )
        val decodedGif = GifImageCodec.decode(gifBytes)
        expect(decodedGif.width).toBe(3)
        expect(decodedGif.height).toBe(3)
    }
}
