package com.nexustools.genericui.ext.imageprocessing

import com.nexustools.genericui.ext.gpu.GpuDevice
import com.nexustools.genericui.ext.imageprocessing.codec.GifImageCodec
import com.nexustools.genericui.ext.imageprocessing.context2d.*
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.PI
import kotlin.math.abs

private fun makeSolid(w: Int, h: Int, color: RgbaColor): ImageBuffer =
    ImageBuffer(w, h, PixelFormat.RGBA_8888).apply { fill(color) }

@JestSuite
val imageProcessingAndContext2DCoverageSuite: JestSuiteNode = jestSuite("ImageProcessingAndContext2DCoverageTest") {

    it("covers GpuImagePipelineBuilder, GpuImageProcessor, GpuImageCompositor, and ImageHistogramResult") {
        val gpu = GpuDevice.acquireOffscreenContext()
        val base = makeSolid(16, 16, RgbaColor(120, 140, 160, 255))
        val overlay = makeSolid(8, 8, RgbaColor(200, 50, 50, 200))

        // Exercise every builder pass
        val built = GpuImageProcessor.process(base, gpu) {
            brightnessContrast(0.1f, 1.1f)
            hueSaturationLightness(15f, 1.1f, 0.05f)
            exposureGamma(0.2f, 1.0f)
            colorMatrix(ColorMatrixFilter.sepia().matrix4x5)
            levels(0.05f, 0.95f, 1.0f, 0f, 1f)
            gaussianBlur(radiusPx = 1, sigma = 0.8f)
            convolution(3, 3, floatArrayOf(0f, -1f, 0f, -1f, 5f, -1f, 0f, -1f, 0f))
            chromaKey(0, 255, 0, 0.15f, 0.1f)
            vignette(0.4f, 0.9f, 0.3f)
            crop(0, 0, 12, 12)
            resizeLanczos(10, 10, a = 3)
            rotate(15f)
            composite(overlay, offsetX = 1, offsetY = 1, blendMode = ImageBlendMode.MULTIPLY, opacity = 0.8f)
        }
        expect(built.width).toEqual(10)
        expect(built.height).toEqual(10)

        // GpuImageProcessor direct helpers + same-size resize fast-path + out-of-bounds crop + zero-opacity composite
        val singleFiltered = GpuImageProcessor.applyFilter(base, BrightnessContrastFilter(0.2f, 1f), gpu)
        expect(singleFiltered.getPixel(4, 4).r > 120).toBe(true)

        val sameSize = GpuImageProcessor.resizeLanczos(base, 16, 16, a = 3, gpu = gpu)
        expect(sameSize.getPixel(0, 0)).toEqual(RgbaColor(120, 140, 160, 255))

        val cropped = GpuImageProcessor.crop(base, -2, -2, 6, 6)
        expect(cropped.getPixel(0, 0).a).toEqual(0)
        expect(cropped.getPixel(3, 3)).toEqual(RgbaColor(120, 140, 160, 255))

        val compZero = GpuImageProcessor.composite(base, overlay, 0, 0, ImageBlendMode.SCREEN, 0f, gpu)
        expect(compZero.getPixel(0, 0)).toEqual(RgbaColor(120, 140, 160, 255))

        // ImageHistogramResult equals / hashCode
        val h1 = GpuImageProcessor.computeHistogram(base)
        val h2 = GpuImageProcessor.computeHistogram(base)
        val h3 = GpuImageProcessor.computeHistogram(overlay)
        expect(h1).toEqual(h2)
        expect(h1.hashCode()).toEqual(h2.hashCode())
        expect(h1 == h3).toBe(false)
        expect(h1.totalPixels).toEqual(256)
    }

    it("covers DefaultCpuImageBuffer, ImageBuffer base methods, ImageBuffer2DContext defaults, and DefaultCpuContext2DBackend") {
        val buf = DefaultCpuImageBuffer(width = 80, height = 60, doubleBuffer = true, initialAntialias = true)
        expect(buf.backendTypeName).toEqual("COMMON_IMAGE_BUFFER")
        expect(buf.backendDescription.isNotEmpty()).toBe(true)

        var dirtyEvents = 0
        val listener = ImageBufferDirtyListener { _, _, _, _, _ -> dirtyEvents++ }
        buf.addDirtyListener(listener)
        buf.addDirtyListener(listener) // deduplicated

        val ctx: ImageBuffer2DContext = buf.getContext("2d")
        expect(ctx.isContextLost()).toBe(false)
        expect(ctx.swapCount).toEqual(0L)

        // State stack, empty restore, and transform helpers
        ctx.restore() // empty stack no-op
        ctx.save()
        ctx.translate(4f, 5f)
        ctx.scale(1.5f, 1.5f)
        ctx.rotate(0.1f)
        ctx.transform(1f, 0f, 0f, 1f, 2f, 3f)
        val m = ctx.getTransform()
        ctx.setTransform(m)
        ctx.setTransform(1f, 0f, 0f, 1f, 0f, 0f)
        ctx.resetTransform()
        expect(ctx.getTransform().isIdentity).toBe(true)
        ctx.restore()

        // Compositing, paint styles, gradients, patterns, shadows, line styles
        ctx.setGlobalAlpha(0.75f, clamp = true)
        ctx.setGlobalAlpha(0.5f, clamp = false)
        ctx.setGlobalCompositeOperation(ImageBufferCompositeOperation.LIGHTER, resetAlpha = true)
        expect(ctx.globalAlpha).toEqual(1f)
        ctx.setGlobalCompositeOperation("source-over")
        expect(ctx.globalCompositeOperation).toEqual(ImageBufferCompositeOperation.SOURCE_OVER)

        val linGrad = ctx.createLinearGradient(0f, 0f, 80f, 0f)
            .addColorStop(0f, RgbaColor.RED)
            .addColorStop(1f, RgbaColor.BLUE)
        val radGrad = ctx.createRadialGradient(20f, 20f, 2f, 20f, 20f, 15f)
            .addColorStop(0f, RgbaColor.WHITE)
            .addColorStop(1f, RgbaColor.BLACK)
        val conicGrad = ctx.createConicGradient(0f, 40f, 30f)
            .addColorStop(0f, RgbaColor.GREEN)
            .addColorStop(1f, RgbaColor.RED)
        expect(conicGrad.kind).toEqual(ImageBufferGradientKind.CONIC)

        val tile = makeSolid(4, 4, RgbaColor(20, 200, 40, 255))
        val pattern = ctx.createPattern(tile, ImageBufferPatternRepetition.REPEAT)

        ctx.setFillGradient(linGrad)
        ctx.fillRect(0f, 0f, 40f, 20f)
        ctx.setFillPattern(pattern)
        ctx.fillRect(40f, 0f, 30f, 20f)
        ctx.setStrokeGradient(radGrad)
        ctx.strokeRect(5f, 25f, 20f, 15f)
        ctx.setStrokePattern(pattern)
        ctx.strokeRect(30f, 25f, 20f, 15f)

        ctx.setShadow(3f, RgbaColor(0, 0, 0, 128), 2f, 2f)
        expect(ctx.shadowBlur).toEqual(3f)
        ctx.clearShadow()
        expect(ctx.shadowBlur).toEqual(0f)

        ctx.setLineWidth(3f, minWidth = 1f)
        ctx.setLineCap(ImageBufferLineCap.ROUND, resetDash = true)
        ctx.setLineCap("square")
        ctx.setLineJoin(ImageBufferLineJoin.BEVEL, miterLimitPx = 6f)
        ctx.setLineJoin("miter")
        ctx.setMiterLimit(8f)
        ctx.setLineDash(floatArrayOf(4f, 2f, 3f), offset = 1f)
        expect(ctx.getLineDash().size).toEqual(6)

        // Direct context path builders + fill/stroke/clip/hitTest
        ctx.beginPath()
        ctx.moveTo(5f, 5f)
        ctx.lineTo(25f, 5f)
        ctx.quadraticCurveTo(30f, 15f, 25f, 25f)
        ctx.bezierCurveTo(20f, 30f, 10f, 30f, 5f, 25f)
        ctx.arcTo(5f, 15f, 15f, 15f, 4f)
        ctx.arc(40f, 40f, 6f, 0f, PI.toFloat())
        ctx.ellipse(55f, 40f, 8f, 4f, 0f, 0f, (PI * 2.0).toFloat())
        ctx.rect(2f, 45f, 15f, 10f)
        ctx.roundRect(20f, 45f, 15f, 10f, 2f)
        ctx.roundRect(40f, 45f, 15f, 10f, 1f, 2f, 3f, 4f)
        ctx.closePath()

        ctx.setFillColor(RgbaColor(120, 80, 220, 255))
        ctx.fill()
        ctx.setStrokeColor(RgbaColor(255, 255, 0, 255))
        ctx.stroke()
        expect(ctx.isPointInPath(10f, 50f, ImageBufferFillRule.EVENODD)).toBe(true)
        expect(ctx.isPointInStroke(2f, 50f)).toBe(true)

        // Non-rect clip + clearRect partial coverage
        ctx.save()
        val clipPath = ImageBufferPath2D().apply {
            roundRect(10f, 10f, 30f, 30f, 8f)
        }
        ctx.clip(clipPath, ImageBufferFillRule.NONZERO)
        ctx.clearRect(10f, 10f, 20f, 20f)
        ctx.beginPath()
        ctx.rect(12f, 12f, 10f, 10f)
        ctx.clip()
        ctx.fillRect(12f, 12f, 10f, 10f)
        ctx.restore()

        // EVENODD fill path
        val donut = ImageBufferPath2D().apply {
            rect(50f, 10f, 20f, 20f)
            rect(55f, 15f, 10f, 10f)
        }
        ctx.setFillColor(RgbaColor(255, 0, 128, 255))
        ctx.fill(donut, ImageBufferFillRule.EVENODD)

        // Fonts & text
        ctx.setFont("sans-serif", 14f, 600, italic = true)
        expect(ctx.measureTextWidth("ABC") > 0f).toBe(true)
        ctx.fillText("ABC", 10f, 35f)
        ctx.strokeText("ABC", 10f, 50f)

        // drawImage 3-arg, 5-arg, 9-arg, drawImageBuffer, imageData, brush, gradient, floodFill
        ctx.drawImage(tile, 2f, 2f)
        ctx.drawImage(tile, 8f, 2f, 8f, 8f)
        ctx.drawImage(tile, 0f, 0f, 4f, 4f, 18f, 2f, 6f, 6f)
        ctx.drawImageBuffer(tile, 26f, 2f)

        val imgData = ctx.createImageData(6, 6)
        imgData.fill(RgbaColor(10, 20, 30, 255))
        ctx.putImageData(imgData, 60, 40)
        val fetched = ctx.getImageData(60, 40, 4, 4)
        expect(fetched.getPixel(1, 1)).toEqual(RgbaColor(10, 20, 30, 255))

        val rawPatch = ByteArray(4 * 4 * 4) { i -> if (i % 4 == 3) (-1).toByte() else 99 }
        ctx.putImageDataRgba(rawPatch, 4, 4, -1, -1)
        val readSub = ctx.getImageDataRgba(0, 0, 2, 2)
        expect(readSub[0]).toEqual(99.toByte())

        ctx.stampBrushStroke(10f, 50f, 30f, 50f, 3f, 0.5f, RgbaColor(0, 255, 255, 255), 0.9f, erase = false)
        ctx.stampBrushStroke(20f, 50f, 20f, 50f, 2f, 1f, RgbaColor.BLACK, 1f, erase = true)
        ctx.fillLinearGradient(0f, 0f, 10f, 10f, RgbaColor.RED, RgbaColor.GREEN, 60f, 0f, 10f, 10f)
        ctx.floodFill(62, 5, RgbaColor(12, 34, 56, 255), 255)

        // Buffer flush / swap / front bytes / resize / removeDirtyListener / dispose
        ctx.swapBuffers()
        expect(ctx.swapCount).toEqual(1L)
        expect(ctx.presentFrontBufferRgba().size).toEqual(80 * 60 * 4)
        expect(ctx.presentFrontBufferBgra().size).toEqual(80 * 60 * 4)
        expect(ctx.toImageBuffer().width).toEqual(80)

        ctx.resizeSurface(40, 30)
        ctx.resizeSurface(40, 30) // same-size no-op
        expect(ctx.width).toEqual(40)
        expect(ctx.height).toEqual(30)

        buf.removeDirtyListener(listener)
        ctx.reset()
        buf.dispose()
        expect(dirtyEvents > 0).toBe(true)

        // Single-buffered DefaultCpuImageBuffer flush & readPixels out-of-bounds
        val singleBuf = DefaultCpuImageBuffer(10, 10, doubleBuffer = false)
        singleBuf.setPixel(1, 1, RgbaColor.RED)
        singleBuf.flush()
        expect(singleBuf.directRgbaBytes().size).toEqual(400)
        val oob = singleBuf.readPixelsRgba(-2, -2, 4, 4)
        expect(oob.size).toEqual(64)
        val created = com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer.create(12, 12)
        expect(created.width).toEqual(12)
        created.dispose()
    }

    it("covers ImageBufferPath2D edge cases, Context2DClipMask, PaintStyle, all enum Companions, and GifImageCodec edge cases") {
        // ImageBufferPath2D uncovered branches
        val p1 = ImageBufferPath2D()
        p1.closePath() // no subpath no-op
        p1.lineTo(10f, 10f) // implicit moveTo
        val p2 = ImageBufferPath2D()
        p2.quadraticCurveTo(5f, 5f, 15f, 15f) // implicit moveTo
        val p3 = ImageBufferPath2D()
        p3.bezierCurveTo(1f, 2f, 3f, 4f, 5f, 6f) // implicit moveTo
        val p4 = ImageBufferPath2D()
        p4.arcTo(5f, 5f, 10f, 10f, 4f) // no subpath -> moveTo
        p4.arcTo(5f, 5f, 5f, 5f, 4f) // degenerate len2 == 0
        p4.lineTo(10f, 5f)
        p4.arcTo(15f, 5f, 20f, 5f, 4f) // collinear cross == 0
        p4.arcTo(10f, 5f, 20f, 5f, 4f) // antiparallel / 180 deg
        p4.ellipse(20f, 20f, 6f, 4f, 0.2f, 0f, 10f, counterClockwise = false) // sweep > 2*PI
        p4.ellipse(20f, 20f, 6f, 4f, 0.2f, 0f, -10f, counterClockwise = true) // sweep < -2*PI
        p4.ellipse(20f, 20f, 6f, 4f, 0.2f, 0f, 1f, counterClockwise = true) // sweep > 0 CCW
        expect(p1.commandCount).toEqual(1)
        expect(p1.toPolylines().isEmpty()).toBe(true)
        expect(p2.flattenSubpaths(ImageBufferMatrix2D.IDENTITY.translate(2f, 3f)).isNotEmpty()).toBe(true)
        expect(p3.toPolylines().isNotEmpty()).toBe(true)
        expect(p4.toPolylines().isNotEmpty()).toBe(true)

        // Zero-length segment hit & SQUARE cap hit
        val segPath = ImageBufferPath2D().apply {
            moveTo(10f, 10f)
            lineTo(10f, 10f)
            lineTo(20f, 10f)
        }
        expect(segPath.containsStrokePoint(10f, 10f, 4f, ImageBufferLineCap.SQUARE)).toBe(true)
        expect(segPath.containsStrokePoint(21f, 10f, 4f, ImageBufferLineCap.SQUARE)).toBe(true)

        // SVG path data parser with scientific notation and invalid token
        val svgParsed = ImageBufferPath2D("M 1e1 2.5e-1 L 20 20 Q 25 10 30 20 C 32 22 34 24 36 20 Z")
        expect(svgParsed.commandCount >= 5).toBe(true)

        // ImageBufferPaintStyle fallback color & sampleAt
        val grad = ImageBufferGradient2D.linear(0f, 0f, 10f, 0f)
        val psGrad = ImageBufferPaintStyle.gradient(grad)
        expect(psGrad.sampleAt(5f, 0f)).toEqual(RgbaColor.TRANSPARENT)
        val psEmpty = ImageBufferPaintStyle(ImageBufferPaintStyleKind.PATTERN, color = RgbaColor.RED, pattern = null)
        expect(psEmpty.sampleAt(1f, 1f)).toEqual(RgbaColor.RED)

        // Enum Companions fromWebValue
        expect(ImageBufferFontStyle.fromWebValue("italic")).toEqual(ImageBufferFontStyle.ITALIC)
        expect(ImageBufferPatternRepetition.fromWebValue("no-repeat")).toEqual(ImageBufferPatternRepetition.NO_REPEAT)
        expect(ImageBufferTextAlign.fromWebValue("center")).toEqual(ImageBufferTextAlign.CENTER)
        expect(ImageBufferLineCap.fromWebValue("round")).toEqual(ImageBufferLineCap.ROUND)
        expect(ImageBufferTextDirection.fromWebValue("rtl")).toEqual(ImageBufferTextDirection.RTL)
        expect(ImageBufferImageSmoothingQuality.fromWebValue("low")).toEqual(ImageBufferImageSmoothingQuality.LOW)
        expect(ImageBufferFontKerning.fromWebValue("none")).toEqual(ImageBufferFontKerning.NONE)
        expect(ImageBufferFillRule.fromWebValue("evenodd")).toEqual(ImageBufferFillRule.EVENODD)
        expect(ImageBufferTextRendering.fromWebValue("optimizelegibility")).toEqual(ImageBufferTextRendering.OPTIMIZE_LEGIBILITY)
        expect(ImageBufferFontVariantCaps.fromWebValue("small-caps")).toEqual(ImageBufferFontVariantCaps.SMALL_CAPS)
        expect(ImageBufferTextBaseline.fromWebValue("middle")).toEqual(ImageBufferTextBaseline.MIDDLE)
        expect(ImageBufferFontStretch.fromWebValue("condensed")).toEqual(ImageBufferFontStretch.CONDENSED)
        expect(ImageBufferLineJoin.fromWebValue("bevel")).toEqual(ImageBufferLineJoin.BEVEL)
        expect(ImageBufferCompositeOperation.fromWebValue("multiply")).toEqual(ImageBufferCompositeOperation.MULTIPLY)

        // Context2DClipMask empty path, non-overlapping rounded rect, extreme corner radius scaling
        val emptyMask = Context2DClipMask.unrestricted().intersectWithPath(
            ImageBufferPath2D(), ImageBufferMatrix2D.IDENTITY, ImageBufferFillRule.NONZERO, 20, 20
        )
        expect(emptyMask.hasNonRectMask).toBe(false)
        val rrMask = Context2DClipMask.unrestricted().intersectWithPath(
            ImageBufferPath2D().apply { roundRect(0f, 0f, 10f, 10f, 20f) },
            ImageBufferMatrix2D.IDENTITY,
            ImageBufferFillRule.EVENODD,
            20,
            20
        )
        expect(rrMask.sampleCoverage(-1, -1)).toEqual(0f)
        val disjointMask = rrMask.intersectWithPath(
            ImageBufferPath2D().apply { roundRect(50f, 50f, 10f, 10f, 2f) },
            ImageBufferMatrix2D.IDENTITY,
            ImageBufferFillRule.NONZERO,
            20,
            20
        )
        expect(disjointMask.maxX).toEqual(0)

        // GifImageCodec disposal=2 (restore to background), comment extension, short app extension, unknown marker
        val gifDisposal2 = byteArrayOf(
            'G'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), '8'.code.toByte(), '9'.code.toByte(), 'a'.code.toByte(),
            0x02, 0x00, 0x02, 0x00, 0x80.toByte(), 0x01, 0x00,
            0x00, 0x00, 0x00, // GCT[0]=Black
            0x00, 0x00, 0xFF.toByte(), // GCT[1]=Blue (bg)
            // Comment extension 0xFE
            0x21, 0xFE.toByte(), 0x03, 'a'.code.toByte(), 'b'.code.toByte(), 'c'.code.toByte(), 0x00,
            // Short app extension < 8 bytes
            0x21, 0xFF.toByte(), 0x02, 0x41, 0x42, 0x00,
            // GCE frame 1: disposal=2 (0x08), delay=5cs
            0x21, 0xF9.toByte(), 0x04, 0x08, 0x05, 0x00, 0x00, 0x00,
            // Image 1: 2x2 index 0
            0x2C, 0x00, 0x00, 0x00, 0x00, 0x02, 0x00, 0x02, 0x00, 0x00,
            0x02, 0x02, 0x44, 0x01, 0x00,
            // GCE frame 2: transparent index 0
            0x21, 0xF9.toByte(), 0x04, 0x01, 0x05, 0x00, 0x00, 0x00,
            // Image 2: 2x2 index 0 (transparent -> preserves Blue bg from disposal 2!)
            0x2C, 0x00, 0x00, 0x00, 0x00, 0x02, 0x00, 0x02, 0x00, 0x00,
            0x02, 0x02, 0x44, 0x01, 0x00,
            0x3B
        )
        val gifAnim = GifImageCodec.decodeAnimated(gifDisposal2)
        expect(gifAnim.frames.size).toEqual(2)
        expect(gifAnim.frames[1].buffer.getPixel(0, 0)).toEqual(RgbaColor(0, 0, 255, 255))
        expect(GifImageCodec.decode(gifDisposal2).width).toEqual(2)
    }
}
