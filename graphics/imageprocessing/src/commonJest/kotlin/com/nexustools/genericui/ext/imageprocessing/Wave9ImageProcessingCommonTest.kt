package com.nexustools.genericui.ext.imageprocessing

import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuContext2DBackend
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuImageBuffer
import com.nexustools.genericui.ext.imageprocessing.context2d.FallbackPlatformFontEngine
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer2DContext
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferCompositeOperation
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferDirtyListener
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFillRule
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontKerning
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontStretch
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontStyle
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontVariantCaps
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferGradient2D
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferImageSmoothingQuality
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferLineCap
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferLineJoin
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferMatrix2D
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferPaintStyle
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferPath2D
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferPattern2D
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferPatternRepetition
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextAlign
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextBaseline
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextDirection
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextMetrics
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextRendering
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.PI

private class Wave9Minimal2DContext(
    override val imageBuffer: DefaultCpuImageBuffer
) : ImageBuffer2DContext {
    private val delegate = DefaultCpuContext2DBackend(imageBuffer)

    override var antialias: Boolean
        get() = delegate.antialias
        set(value) { delegate.antialias = value }
    override var globalAlpha: Float
        get() = delegate.globalAlpha
        set(value) { delegate.globalAlpha = value }
    override var globalCompositeOperation: ImageBufferCompositeOperation
        get() = delegate.globalCompositeOperation
        set(value) { delegate.globalCompositeOperation = value }
    override var imageSmoothingEnabled: Boolean
        get() = delegate.imageSmoothingEnabled
        set(value) { delegate.imageSmoothingEnabled = value }
    override var imageSmoothingQuality: ImageBufferImageSmoothingQuality
        get() = delegate.imageSmoothingQuality
        set(value) { delegate.imageSmoothingQuality = value }
    override var filter: String
        get() = delegate.filter
        set(value) { delegate.filter = value }
    override var fillStyle: ImageBufferPaintStyle
        get() = delegate.fillStyle
        set(value) { delegate.fillStyle = value }
    override var strokeStyle: ImageBufferPaintStyle
        get() = delegate.strokeStyle
        set(value) { delegate.strokeStyle = value }
    override var shadowBlur: Float
        get() = delegate.shadowBlur
        set(value) { delegate.shadowBlur = value }
    override var shadowColor: RgbaColor
        get() = delegate.shadowColor
        set(value) { delegate.shadowColor = value }
    override var shadowOffsetX: Float
        get() = delegate.shadowOffsetX
        set(value) { delegate.shadowOffsetX = value }
    override var shadowOffsetY: Float
        get() = delegate.shadowOffsetY
        set(value) { delegate.shadowOffsetY = value }
    override var lineWidth: Float
        get() = delegate.lineWidth
        set(value) { delegate.lineWidth = value }
    override var lineCap: ImageBufferLineCap
        get() = delegate.lineCap
        set(value) { delegate.lineCap = value }
    override var lineJoin: ImageBufferLineJoin
        get() = delegate.lineJoin
        set(value) { delegate.lineJoin = value }
    override var miterLimit: Float
        get() = delegate.miterLimit
        set(value) { delegate.miterLimit = value }
    override var lineDashOffset: Float
        get() = delegate.lineDashOffset
        set(value) { delegate.lineDashOffset = value }
    override var fontFamily: String
        get() = delegate.fontFamily
        set(value) { delegate.fontFamily = value }
    override var fontSizePx: Float
        get() = delegate.fontSizePx
        set(value) { delegate.fontSizePx = value }
    override var fontWeight: Int
        get() = delegate.fontWeight
        set(value) { delegate.fontWeight = value }
    override var fontStyle: ImageBufferFontStyle
        get() = delegate.fontStyle
        set(value) { delegate.fontStyle = value }
    override var textAlign: ImageBufferTextAlign
        get() = delegate.textAlign
        set(value) { delegate.textAlign = value }
    override var textBaseline: ImageBufferTextBaseline
        get() = delegate.textBaseline
        set(value) { delegate.textBaseline = value }
    override var direction: ImageBufferTextDirection
        get() = delegate.direction
        set(value) { delegate.direction = value }
    override var letterSpacingPx: Float
        get() = delegate.letterSpacingPx
        set(value) { delegate.letterSpacingPx = value }
    override var wordSpacingPx: Float
        get() = delegate.wordSpacingPx
        set(value) { delegate.wordSpacingPx = value }
    override var fontKerning: ImageBufferFontKerning
        get() = delegate.fontKerning
        set(value) { delegate.fontKerning = value }
    override var fontStretch: ImageBufferFontStretch
        get() = delegate.fontStretch
        set(value) { delegate.fontStretch = value }
    override var fontVariantCaps: ImageBufferFontVariantCaps
        get() = delegate.fontVariantCaps
        set(value) { delegate.fontVariantCaps = value }
    override var textRendering: ImageBufferTextRendering
        get() = delegate.textRendering
        set(value) { delegate.textRendering = value }

    override fun reset() = delegate.reset()
    override fun save() = delegate.save()
    override fun restore() = delegate.restore()
    override fun scale(sx: Float, sy: Float) = delegate.scale(sx, sy)
    override fun rotate(angleRadians: Float) = delegate.rotate(angleRadians)
    override fun translate(dx: Float, dy: Float) = delegate.translate(dx, dy)
    override fun transform(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float) =
        delegate.transform(a, b, c, d, e, f)
    override fun setTransform(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float) =
        delegate.setTransform(a, b, c, d, e, f)
    override fun getTransform(): ImageBufferMatrix2D = delegate.getTransform()
    override fun resetTransform() = delegate.resetTransform()
    override fun setLineDash(segments: FloatArray, offset: Float) = delegate.setLineDash(segments, offset)
    override fun getLineDash(): FloatArray = delegate.getLineDash()
    override fun clearRect(x: Float, y: Float, width: Float, height: Float) = delegate.clearRect(x, y, width, height)
    override fun fillRect(x: Float, y: Float, width: Float, height: Float) = delegate.fillRect(x, y, width, height)
    override fun strokeRect(x: Float, y: Float, width: Float, height: Float) = delegate.strokeRect(x, y, width, height)
    override fun beginPath() = delegate.beginPath()
    override fun closePath() = delegate.closePath()
    override fun moveTo(x: Float, y: Float) = delegate.moveTo(x, y)
    override fun lineTo(x: Float, y: Float) = delegate.lineTo(x, y)
    override fun quadraticCurveTo(cpx: Float, cpy: Float, x: Float, y: Float) =
        delegate.quadraticCurveTo(cpx, cpy, x, y)
    override fun bezierCurveTo(cp1x: Float, cp1y: Float, cp2x: Float, cp2y: Float, x: Float, y: Float) =
        delegate.bezierCurveTo(cp1x, cp1y, cp2x, cp2y, x, y)
    override fun arcTo(x1: Float, y1: Float, x2: Float, y2: Float, radius: Float) =
        delegate.arcTo(x1, y1, x2, y2, radius)
    override fun arc(x: Float, y: Float, radius: Float, startAngle: Float, endAngle: Float, counterClockwise: Boolean) =
        delegate.arc(x, y, radius, startAngle, endAngle, counterClockwise)
    override fun ellipse(
        x: Float,
        y: Float,
        radiusX: Float,
        radiusY: Float,
        rotation: Float,
        startAngle: Float,
        endAngle: Float,
        counterClockwise: Boolean
    ) = delegate.ellipse(x, y, radiusX, radiusY, rotation, startAngle, endAngle, counterClockwise)
    override fun rect(x: Float, y: Float, width: Float, height: Float) = delegate.rect(x, y, width, height)
    override fun roundRect(x: Float, y: Float, width: Float, height: Float, radius: Float) =
        delegate.roundRect(x, y, width, height, radius)
    override fun roundRect(
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        topLeftRadius: Float,
        topRightRadius: Float,
        bottomRightRadius: Float,
        bottomLeftRadius: Float
    ) = delegate.roundRect(x, y, width, height, topLeftRadius, topRightRadius, bottomRightRadius, bottomLeftRadius)
    override fun fill(fillRule: ImageBufferFillRule) = delegate.fill(fillRule)
    override fun fill(path: ImageBufferPath2D, fillRule: ImageBufferFillRule) = delegate.fill(path, fillRule)
    override fun stroke() = delegate.stroke()
    override fun stroke(path: ImageBufferPath2D) = delegate.stroke(path)
    override fun clip(fillRule: ImageBufferFillRule) = delegate.clip(fillRule)
    override fun clip(path: ImageBufferPath2D, fillRule: ImageBufferFillRule) = delegate.clip(path, fillRule)
    override fun isPointInPath(x: Float, y: Float, fillRule: ImageBufferFillRule): Boolean =
        delegate.isPointInPath(x, y, fillRule)
    override fun isPointInPath(path: ImageBufferPath2D, x: Float, y: Float, fillRule: ImageBufferFillRule): Boolean =
        delegate.isPointInPath(path, x, y, fillRule)
    override fun isPointInStroke(x: Float, y: Float): Boolean = delegate.isPointInStroke(x, y)
    override fun isPointInStroke(path: ImageBufferPath2D, x: Float, y: Float): Boolean =
        delegate.isPointInStroke(path, x, y)
    override fun fillText(text: String, x: Float, y: Float, maxWidth: Float?) = delegate.fillText(text, x, y, maxWidth)
    override fun strokeText(text: String, x: Float, y: Float, maxWidth: Float?) = delegate.strokeText(text, x, y, maxWidth)
    override fun measureText(text: String): ImageBufferTextMetrics = delegate.measureText(text)
    override fun drawImage(image: com.nexustools.genericui.image.ImageBuffer, dx: Float, dy: Float) =
        delegate.drawImage(image, dx, dy)
    override fun drawImage(
        image: com.nexustools.genericui.image.ImageBuffer,
        dx: Float,
        dy: Float,
        dWidth: Float,
        dHeight: Float
    ) = delegate.drawImage(image, dx, dy, dWidth, dHeight)
    override fun drawImage(
        image: com.nexustools.genericui.image.ImageBuffer,
        sx: Float,
        sy: Float,
        sWidth: Float,
        sHeight: Float,
        dx: Float,
        dy: Float,
        dWidth: Float,
        dHeight: Float
    ) = delegate.drawImage(image, sx, sy, sWidth, sHeight, dx, dy, dWidth, dHeight)
    override fun createImageData(width: Int, height: Int): com.nexustools.genericui.image.ImageBuffer =
        delegate.createImageData(width, height)
    override fun getImageData(x: Int, y: Int, width: Int, height: Int): com.nexustools.genericui.image.ImageBuffer =
        delegate.getImageData(x, y, width, height)
    override fun putImageData(
        imageData: com.nexustools.genericui.image.ImageBuffer,
        dx: Int,
        dy: Int,
        dirtyX: Int,
        dirtyY: Int,
        dirtyWidth: Int,
        dirtyHeight: Int
    ) = delegate.putImageData(imageData, dx, dy, dirtyX, dirtyY, dirtyWidth, dirtyHeight)
    override fun putImageDataRgba(rgbaBytes: ByteArray, width: Int, height: Int, dx: Int, dy: Int) =
        delegate.putImageDataRgba(rgbaBytes, width, height, dx, dy)
    override fun getImageDataRgba(x: Int, y: Int, width: Int, height: Int): ByteArray =
        delegate.getImageDataRgba(x, y, width, height)
    override fun stampBrushStroke(
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float,
        radius: Float,
        hardness: Float,
        color: RgbaColor,
        opacity: Float,
        erase: Boolean
    ) = delegate.stampBrushStroke(x0, y0, x1, y1, radius, hardness, color, opacity, erase)
    override fun fillLinearGradient(
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float,
        startColor: RgbaColor,
        endColor: RgbaColor,
        rectX: Float,
        rectY: Float,
        rectW: Float,
        rectH: Float
    ) = delegate.fillLinearGradient(x0, y0, x1, y1, startColor, endColor, rectX, rectY, rectW, rectH)
    override fun floodFill(seedX: Int, seedY: Int, fillColor: RgbaColor, tolerance: Int) =
        delegate.floodFill(seedX, seedY, fillColor, tolerance)
}

private class Wave9CustomImageBuffer(
    width: Int = 800,
    height: Int = 600,
    doubleBuffer: Boolean = false,
    enableDirtyTracking: Boolean = true,
    pixelFormat: PixelFormat = PixelFormat.RGBA_8888,
    colorSpace: ImageColorSpace = ImageColorSpace.SRGB
) : ImageBuffer(width, height, doubleBuffer, enableDirtyTracking, pixelFormat, colorSpace) {
    override val backendTypeName: String = "W9"
    override val backendDescription: String = "Wave9"
    override var flushCount: Long = 0L
    override val context2D: ImageBuffer2DContext by lazy {
        Wave9Minimal2DContext(DefaultCpuImageBuffer(this.width, this.height))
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

private fun w9WriteU16(buf: ByteArray, off: Int, v: Int) {
    buf[off] = ((v ushr 8) and 0xFF).toByte()
    buf[off + 1] = (v and 0xFF).toByte()
}

private fun w9WriteU32(buf: ByteArray, off: Int, v: Int) {
    buf[off] = ((v ushr 24) and 0xFF).toByte()
    buf[off + 1] = ((v ushr 16) and 0xFF).toByte()
    buf[off + 2] = ((v ushr 8) and 0xFF).toByte()
    buf[off + 3] = (v and 0xFF).toByte()
}

private fun buildSfntWithoutMaxp(): ByteArray {
    // 4 tables: head (54), hhea (36), hmtx (8), cmap (40)
    val dir = 12 + 4 * 16
    val headOff = dir
    val hheaOff = headOff + 54
    val hmtxOff = hheaOff + 36
    val cmapOff = hmtxOff + 8
    val out = ByteArray(cmapOff + 40)
    w9WriteU32(out, 0, 0x00010000)
    w9WriteU16(out, 4, 4)
    val tags = arrayOf("head", "hhea", "hmtx", "cmap")
    val offs = intArrayOf(headOff, hheaOff, hmtxOff, cmapOff)
    val lens = intArrayOf(54, 36, 8, 40)
    for (i in 0 until 4) {
        val rec = 12 + i * 16
        for (c in 0 until 4) out[rec + c] = tags[i][c].code.toByte()
        w9WriteU32(out, rec + 8, offs[i])
        w9WriteU32(out, rec + 12, lens[i])
    }
    w9WriteU16(out, headOff + 18, 1000)
    w9WriteU16(out, hheaOff + 4, 800)
    w9WriteU16(out, hheaOff + 6, (-200) and 0xFFFF)
    w9WriteU16(out, hheaOff + 34, 2)
    w9WriteU16(out, hmtxOff, 500)
    w9WriteU16(out, hmtxOff + 4, 600)
    w9WriteU16(out, cmapOff + 2, 1)
    w9WriteU16(out, cmapOff + 4, 3)
    w9WriteU16(out, cmapOff + 6, 1)
    w9WriteU32(out, cmapOff + 8, 12)
    val sub = cmapOff + 12
    w9WriteU16(out, sub, 4)
    w9WriteU16(out, sub + 2, 28)
    w9WriteU16(out, sub + 6, 4)
    w9WriteU16(out, sub + 14, 65)
    w9WriteU16(out, sub + 16, 0xFFFF)
    w9WriteU16(out, sub + 20, 65)
    w9WriteU16(out, sub + 22, 0xFFFF)
    w9WriteU16(out, sub + 24, (-64) and 0xFFFF)
    return out
}

@JestSuite
val wave9ImageProcessingCommonSuite: JestSuiteNode = jestSuite("Wave9ImageProcessingCommonTest") {

    it("covers ImageBuffer2DContext.DefaultImpls and ImageBuffer defaults") {
        val cpuBuf = DefaultCpuImageBuffer(width = 48, height = 40, doubleBuffer = true)
        val ctx: ImageBuffer2DContext = Wave9Minimal2DContext(cpuBuf)

        expect(ctx.width).toEqual(48)
        expect(ctx.height).toEqual(40)
        expect(ctx.swapCount).toEqual(0L)
        expect(ctx.isContextLost()).toBe(false)

        ctx.resize(50, 42)
        expect(ctx.width).toEqual(50)
        ctx.resizeSurface(48, 40)
        expect(ctx.height).toEqual(40)

        ctx.setTransform(ImageBufferMatrix2D.IDENTITY.translate(2f, 3f))
        expect(ctx.getTransform().e).toEqual(2f)
        ctx.resetTransform()

        ctx.setGlobalAlpha(0.5f)
        expect(ctx.globalAlpha).toEqual(0.5f)
        ctx.setGlobalAlpha(1.5f, clamp = false)
        expect(ctx.globalAlpha).toEqual(1.5f)
        ctx.setGlobalAlpha(1.0f)

        ctx.setGlobalCompositeOperation(ImageBufferCompositeOperation.MULTIPLY)
        expect(ctx.globalCompositeOperation).toEqual(ImageBufferCompositeOperation.MULTIPLY)
        ctx.setGlobalCompositeOperation(ImageBufferCompositeOperation.SOURCE_OVER, resetAlpha = true)
        expect(ctx.globalAlpha).toEqual(1f)
        ctx.setGlobalCompositeOperation("screen")
        expect(ctx.globalCompositeOperation).toEqual(ImageBufferCompositeOperation.SCREEN)
        ctx.setGlobalCompositeOperation(ImageBufferCompositeOperation.SOURCE_OVER)

        val lin = ctx.createLinearGradient(0f, 0f, 20f, 0f)
        lin.addColorStop(0f, RgbaColor.RED).addColorStop(1f, RgbaColor.BLUE)
        val rad = ctx.createRadialGradient(10f, 10f, 1f, 10f, 10f, 10f)
        val con = ctx.createConicGradient(0f, 10f, 10f)
        expect(rad.kind.name).toEqual("RADIAL")
        expect(con.kind.name).toEqual("CONIC")

        val patImg = com.nexustools.genericui.image.ImageBuffer(4, 4, PixelFormat.RGBA_8888).apply {
            fill(RgbaColor.GREEN)
        }
        val patDefault = ctx.createPattern(patImg)
        val patNoRep = ctx.createPattern(patImg, ImageBufferPatternRepetition.NO_REPEAT)
        expect(patNoRep.repetition).toEqual(ImageBufferPatternRepetition.NO_REPEAT)

        ctx.setFillColor(RgbaColor.RED)
        ctx.setStrokeColor(RgbaColor.BLUE)
        ctx.setFillGradient(lin)
        ctx.setStrokeGradient(lin)
        ctx.setFillPattern(patDefault)
        ctx.setStrokePattern(patNoRep)

        ctx.setShadow(3f, RgbaColor.BLACK)
        expect(ctx.shadowBlur).toEqual(3f)
        ctx.setShadow(2f, RgbaColor.RED, 1f, 2f)
        expect(ctx.shadowOffsetX).toEqual(1f)
        ctx.clearShadow()
        expect(ctx.shadowBlur).toEqual(0f)

        ctx.setLineWidth(2f)
        ctx.setLineWidth(0.5f, 1f)
        expect(ctx.lineWidth).toEqual(1f)

        ctx.setLineCap(ImageBufferLineCap.ROUND)
        ctx.lineDashOffset = 3f
        ctx.setLineCap(ImageBufferLineCap.SQUARE, resetDash = true)
        expect(ctx.lineDashOffset).toEqual(0f)
        ctx.setLineCap("butt")

        ctx.setLineJoin(ImageBufferLineJoin.ROUND)
        ctx.setLineJoin(ImageBufferLineJoin.BEVEL, 4f)
        expect(ctx.miterLimit).toEqual(4f)
        ctx.setLineJoin("miter")
        ctx.setMiterLimit(5f)
        ctx.setMiterLimit(0.5f, 2f)
        expect(ctx.miterLimit).toEqual(2f)
        ctx.setLineDash(floatArrayOf(4f, 2f))

        ctx.beginPath()
        ctx.arc(12f, 12f, 6f, 0f, PI.toFloat())
        ctx.ellipse(24f, 12f, 5f, 3f)
        ctx.fill()
        expect(ctx.isPointInPath(12f, 12f)).toBe(true)

        val p = ImageBufferPath2D().apply { rect(2f, 2f, 12f, 12f) }
        ctx.fill(p)
        expect(ctx.isPointInPath(p, 6f, 6f)).toBe(true)
        ctx.save()
        ctx.clip()
        ctx.clip(p)
        ctx.restore()

        ctx.setFont("sans-serif", 12f)
        ctx.setFont("sans-serif", 14f, 700, true)
        ctx.setFont("sans-serif", 13f, 500, ImageBufferFontStyle.OBLIQUE, ImageBufferFontStretch.CONDENSED, ImageBufferFontVariantCaps.SMALL_CAPS)
        expect(ctx.measureTextWidth("Hi") > 0f).toBe(true)
        ctx.fillText("Hi", 4f, 20f)
        ctx.strokeText("Hi", 4f, 32f)

        ctx.drawImageBuffer(patImg, 1f, 1f)
        ctx.putImageData(patImg, 2, 2)
        expect(ctx.presentFrontBufferRgba().size).toEqual(48 * 40 * 4)
        expect(ctx.presentFrontBufferBgra().size).toEqual(48 * 40 * 4)
        expect(ctx.toImageBuffer().width).toEqual(48)

        ctx.stampBrushStroke(4f, 4f, 10f, 4f, 2f, 0.5f, RgbaColor.WHITE)
        ctx.floodFill(1, 1, RgbaColor.BLACK)
        ctx.swapBuffers()
        expect(ctx.swapCount).toEqual(3L)

        // ImageBuffer base defaults & dirty tracking
        val defaultCustom = Wave9CustomImageBuffer()
        expect(defaultCustom.width).toEqual(800)
        expect(defaultCustom.height).toEqual(600)
        expect(defaultCustom.readPixelsRgba().size).toEqual(800 * 600 * 4)
        defaultCustom.writePixelsRgba(ByteArray(16), 2, 2)
        val listener = ImageBufferDirtyListener { _, _, _, _, _ -> }
        defaultCustom.addDirtyListener(listener)
        defaultCustom.markDirty()
        expect(defaultCustom.isDirty).toBe(true)
        defaultCustom.removeDirtyListener(listener)
        defaultCustom.clearDirtyState()
        expect(defaultCustom.isDirty).toBe(false)
        defaultCustom.dispose()

        val createdDefault = ImageBuffer.create()
        expect(createdDefault.width).toEqual(800)
        createdDefault.dispose()
    }

    it("covers GpuImagePipelineBuilder, GpuImageProcessor, GpuImageCompositor, and filter defaults") {
        val base = com.nexustools.genericui.image.ImageBuffer(12, 10, PixelFormat.RGB_888).apply {
            fill(RgbaColor(120, 80, 40, 255))
        }
        val overlay = com.nexustools.genericui.image.ImageBuffer(6, 6, PixelFormat.BGRA_8888).apply {
            fill(RgbaColor(10, 200, 100, 128))
        }
        val transparentOverlay = com.nexustools.genericui.image.ImageBuffer(4, 4, PixelFormat.RGBA_8888)

        val pipeOut = GpuImageProcessor.process(base) {
            brightnessContrast()
            hueSaturationLightness()
            exposureGamma()
            levels()
            gaussianBlur()
            convolution(3, 3, floatArrayOf(0f, -1f, 0f, -1f, 4f, -1f, 0f, -1f, 0f))
            chromaKey()
            vignette()
            composite(overlay)
        }
        expect(pipeOut.width).toEqual(12)

        val single = GpuImageProcessor.applyFilter(base, BrightnessContrastFilter())
        expect(single.width).toEqual(12)
        expect(HueSaturationLightnessFilter().name).toEqual("HueSaturationLightness")
        expect(ExposureGammaFilter().name).toEqual("ExposureGamma")
        expect(LevelsFilter().name).toEqual("Levels")
        expect(ChromaKeyFilter().name).toEqual("ChromaKey")
        expect(VignetteFilter().name).toEqual("Vignette")

        val resized = GpuImageProcessor.resizeLanczos(base, 6, 5)
        expect(resized.width).toEqual(6)

        val compDefault = GpuImageProcessor.composite(base, overlay)
        expect(compDefault.width).toEqual(12)
        val compZeroOpacity = GpuImageCompositor.compositeLayer(base, overlay, opacity = 0f)
        expect(compZeroOpacity.width).toEqual(12)
        val compTransOverlay = GpuImageCompositor.compositeLayer(base, transparentOverlay)
        expect(compTransOverlay.width).toEqual(12)
        val compOob = GpuImageCompositor.compositeLayer(base, overlay, offsetX = -2, offsetY = -2)
        expect(compOob.width).toEqual(12)

        val hEmpty = ImageHistogramResult()
        expect(hEmpty.totalPixels).toEqual(0)
        expect(hEmpty == hEmpty).toBe(true)
        expect(hEmpty.equals("not-hist")).toBe(false)
    }

    it("covers DefaultCpuContext2DBackend, Context2DClipMask, ImageBufferPath2D, Pattern, Gradient, and FallbackFont edge paths") {
        val cpuBuf = DefaultCpuImageBuffer(width = 40, height = 40, doubleBuffer = false)
        val cpu = DefaultCpuContext2DBackend(cpuBuf)
        val grad = cpu.createLinearGradient(0f, 0f, 20f, 20f)
            .addColorStop(0f, RgbaColor.RED)
            .addColorStop(1f, RgbaColor.BLUE)
        expect(grad.interpolateStops(0.5f).r > 0).toBe(true)

        val patImg = com.nexustools.genericui.image.ImageBuffer(4, 4, PixelFormat.RGBA_8888).apply {
            fill(RgbaColor.GREEN)
        }
        val patY = ImageBufferPattern2D(patImg, ImageBufferPatternRepetition.REPEAT_Y)
        expect(patY.sampleAt(1f, 1f, smoothing = true).g).toEqual(RgbaColor.GREEN.g)
        expect(ImageBufferPattern2D(patImg).sampleAt(1f, 1f, smoothing = false).g).toEqual(RgbaColor.GREEN.g)

        // Transformed path fill with non-solid style (EVENODD & NONZERO) + dashed stroke
        cpu.save()
        cpu.translate(4f, 4f)
        cpu.setFillGradient(grad)
        val starPath = ImageBufferPath2D().apply {
            moveTo(2f, 2f)
            lineTo(18f, 2f)
            lineTo(18f, 18f)
            lineTo(2f, 18f)
            closePath()
        }
        cpu.fill(starPath, ImageBufferFillRule.EVENODD)
        cpu.fill(starPath, ImageBufferFillRule.NONZERO)
        cpu.setLineDash(floatArrayOf(3f, 2f), offset = -1f)
        cpu.stroke(starPath)
        cpu.restore()

        // Clip mask edge cases: open 5-vertex path, zero-size roundRect, overflowing corner radii, polygon outside bounds
        cpu.save()
        val openFive = ImageBufferPath2D().apply {
            moveTo(0f, 0f); lineTo(10f, 0f); lineTo(10f, 10f); lineTo(0f, 10f); lineTo(2f, 2f)
        }
        cpu.clip(openFive, ImageBufferFillRule.NONZERO)
        cpu.beginPath()
        cpu.roundRect(5f, 5f, 0f, 0f, 2f)
        cpu.clip()
        cpu.restore()

        cpu.save()
        cpu.beginPath()
        cpu.roundRect(2f, 2f, 10f, 10f, 12f, 12f, 12f, 12f)
        cpu.clip()
        cpu.beginPath()
        cpu.moveTo(100f, 100f); cpu.lineTo(110f, 100f); cpu.lineTo(105f, 110f); cpu.closePath()
        cpu.clip()
        cpu.restore()

        // ImageBufferPath2D edge cases: lineTo/quadratic/bezier without moveTo, 180-deg arcTo, default flattenSubpaths
        val pNoMove = ImageBufferPath2D().apply {
            lineTo(5f, 5f)
            quadraticCurveTo(8f, 2f, 12f, 6f)
            bezierCurveTo(14f, 8f, 16f, 10f, 18f, 8f)
            arc(20f, 10f, 4f, 0f, PI.toFloat())
            arcTo(25f, 10f, 30f, 10f, 3f) // collinear / zero cross
        }
        expect(pNoMove.flattenSubpaths().isNotEmpty()).toBe(true)

        val pOppositeArcTo = ImageBufferPath2D().apply {
            moveTo(0f, 0f)
            lineTo(10f, 0f)
            arcTo(20f, 0f, 10f, 0f, 5f) // 180-deg opposite bisectorLen == 0
        }
        expect(pOppositeArcTo.toPolylines().isNotEmpty()).toBe(true)

        val pEllipseFirst = ImageBufferPath2D().apply {
            ellipse(10f, 10f, 6f, 4f, 0f, 0f, (PI * 2.0).toFloat())
        }
        expect(pEllipseFirst.toPolylines().isNotEmpty()).toBe(true)

        // FallbackPlatformFontEngine Latin diacritic folding + SFNT without maxp
        val noMaxp = buildSfntWithoutMaxp()
        expect(FallbackPlatformFontEngine.registerFontFace("W9NoMaxp", noMaxp)).toBe(true)
        val diacriticMetrics = FallbackPlatformFontEngine.measureText(
            text = "ÀàÇçÈèÌìÑñÒòÙùÝýŽžŠš",
            fontFamily = "W9NoMaxp",
            fontSizePx = 16f,
            fontWeight = 400,
            fontStyle = ImageBufferFontStyle.NORMAL,
            fontStretch = ImageBufferFontStretch.NORMAL,
            fontVariantCaps = ImageBufferFontVariantCaps.NORMAL,
            letterSpacingPx = 0f,
            wordSpacingPx = 0f,
            textAlign = ImageBufferTextAlign.START,
            textBaseline = ImageBufferTextBaseline.ALPHABETIC
        )
        expect(diacriticMetrics.width > 0f).toBe(true)
        FallbackPlatformFontEngine.renderText(
            text = "àçèìñòùýžš",
            x = 4f,
            y = 20f,
            maxWidth = null,
            fontFamily = "W9NoMaxp",
            fontSizePx = 14f,
            fontWeight = 400,
            fontStyle = ImageBufferFontStyle.NORMAL,
            fontStretch = ImageBufferFontStretch.NORMAL,
            fontVariantCaps = ImageBufferFontVariantCaps.NORMAL,
            letterSpacingPx = 0f,
            wordSpacingPx = 0f,
            textAlign = ImageBufferTextAlign.START,
            textBaseline = ImageBufferTextBaseline.ALPHABETIC,
            direction = ImageBufferTextDirection.LTR,
            transform = ImageBufferMatrix2D.IDENTITY,
            strokeMode = false,
            strokeLineWidth = 1f,
            antialias = true,
            shadowBlur = 0f,
            shadowColor = RgbaColor.TRANSPARENT,
            shadowOffsetX = 0f,
            shadowOffsetY = 0f,
            surfaceWidth = 40,
            surfaceHeight = 40
        ) { _, _, _, _, _, _ -> }
        FallbackPlatformFontEngine.clearRegisteredFontFaces()
    }
}
