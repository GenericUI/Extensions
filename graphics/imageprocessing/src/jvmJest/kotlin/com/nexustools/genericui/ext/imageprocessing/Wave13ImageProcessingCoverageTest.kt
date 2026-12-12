package com.nexustools.genericui.ext.imageprocessing

import com.nexustools.genericui.ext.imageprocessing.codec.GifImageCodec
import com.nexustools.genericui.ext.imageprocessing.codec.WebpLosslessEncoder
import com.nexustools.genericui.ext.imageprocessing.codec.WebpLossyCodec
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuImageBuffer
import com.nexustools.genericui.ext.imageprocessing.context2d.FallbackPlatformFontEngine
import com.nexustools.genericui.ext.imageprocessing.context2d.GpuAcceleratedContext2DBackend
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
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferPattern2D
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferPatternRepetition
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextAlign
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextBaseline
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextDirection
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextMetrics
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextRendering
import com.nexustools.genericui.ext.imageprocessing.context2d.PlatformFontEngine
import com.nexustools.genericui.ext.imageprocessing.context2d.SystemGpuImageBuffer
import com.nexustools.genericui.ext.imageprocessing.res.GeneratedResourceRegistry
import com.nexustools.genericui.ext.imageprocessing.res.R
import com.nexustools.genericui.ext.imageprocessing.res.RC
import com.nexustools.genericui.ext.imageprocessing.res.Resource
import com.nexustools.genericui.image.ImageBuffer as CoreImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

/**
 * Pure Kotlin test implementation of [ImageBuffer2DContext] without overriding any default methods
 * or default properties, so every [ImageBuffer2DContext] default method and overload executes directly.
 */
private class Wave13MinimalContext2D(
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
    override var fontSizePx: Float = 12f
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

    var lastTransformMatrix = ImageBufferMatrix2D.IDENTITY
    var lastDrawImageArgs: FloatArray? = null
    var lastArcCounterClockwise: Boolean? = null
    var lastEllipseEndAngle: Float = 0f
    var lastFillRule: ImageBufferFillRule? = null
    var lastClipRule: ImageBufferFillRule? = null
    var lastDashOffset: Float = -1f
    var lastBrushOpacity: Float = -1f
    var lastFloodTolerance: Int = -1
    var lastTextMaxWidth: Float? = -1f
    var lastPutDirtyW: Int = -1
    private var dash = FloatArray(0)

    override fun reset() {}
    override fun save() {}
    override fun restore() {}
    override fun scale(sx: Float, sy: Float) {}
    override fun rotate(angleRadians: Float) {}
    override fun translate(dx: Float, dy: Float) {}
    override fun transform(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float) {}
    override fun setTransform(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float) {
        lastTransformMatrix = ImageBufferMatrix2D(a, b, c, d, e, f)
    }
    override fun getTransform(): ImageBufferMatrix2D = lastTransformMatrix
    override fun resetTransform() {
        lastTransformMatrix = ImageBufferMatrix2D.IDENTITY
    }
    override fun setLineDash(segments: FloatArray, offset: Float) {
        dash = segments.copyOf()
        lastDashOffset = offset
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
    override fun arc(x: Float, y: Float, radius: Float, startAngle: Float, endAngle: Float, counterClockwise: Boolean) {
        lastArcCounterClockwise = counterClockwise
    }
    override fun ellipse(x: Float, y: Float, radiusX: Float, radiusY: Float, rotation: Float, startAngle: Float, endAngle: Float, counterClockwise: Boolean) {
        lastEllipseEndAngle = endAngle
    }
    override fun rect(x: Float, y: Float, width: Float, height: Float) {}
    override fun roundRect(x: Float, y: Float, width: Float, height: Float, radius: Float) {}
    override fun roundRect(x: Float, y: Float, width: Float, height: Float, topLeftRadius: Float, topRightRadius: Float, bottomRightRadius: Float, bottomLeftRadius: Float) {}
    override fun fill(fillRule: ImageBufferFillRule) {
        lastFillRule = fillRule
    }
    override fun fill(path: ImageBufferPath2D, fillRule: ImageBufferFillRule) {
        lastFillRule = fillRule
    }
    override fun stroke() {}
    override fun stroke(path: ImageBufferPath2D) {}
    override fun clip(fillRule: ImageBufferFillRule) {
        lastClipRule = fillRule
    }
    override fun clip(path: ImageBufferPath2D, fillRule: ImageBufferFillRule) {
        lastClipRule = fillRule
    }
    override fun isPointInPath(x: Float, y: Float, fillRule: ImageBufferFillRule): Boolean = true
    override fun isPointInPath(path: ImageBufferPath2D, x: Float, y: Float, fillRule: ImageBufferFillRule): Boolean = true
    override fun isPointInStroke(x: Float, y: Float): Boolean = false
    override fun isPointInStroke(path: ImageBufferPath2D, x: Float, y: Float): Boolean = false
    override fun fillText(text: String, x: Float, y: Float, maxWidth: Float?) {
        lastTextMaxWidth = maxWidth
    }
    override fun strokeText(text: String, x: Float, y: Float, maxWidth: Float?) {
        lastTextMaxWidth = maxWidth
    }
    override fun measureText(text: String): ImageBufferTextMetrics = ImageBufferTextMetrics(
        width = text.length * 8f,
        actualBoundingBoxLeft = 0f,
        actualBoundingBoxRight = text.length * 8f,
        fontBoundingBoxAscent = 10f,
        fontBoundingBoxDescent = 2f,
        actualBoundingBoxAscent = 9f,
        actualBoundingBoxDescent = 2f,
        emHeightAscent = 10f,
        emHeightDescent = 2f,
        hangingBaseline = 8f,
        alphabeticBaseline = 0f,
        ideographicBaseline = -2f
    )
    override fun drawImage(image: CoreImageBuffer, dx: Float, dy: Float) {
        lastDrawImageArgs = floatArrayOf(dx, dy)
    }
    override fun drawImage(image: CoreImageBuffer, dx: Float, dy: Float, dWidth: Float, dHeight: Float) {}
    override fun drawImage(image: CoreImageBuffer, sx: Float, sy: Float, sWidth: Float, sHeight: Float, dx: Float, dy: Float, dWidth: Float, dHeight: Float) {}
    override fun createImageData(width: Int, height: Int): CoreImageBuffer = CoreImageBuffer(width, height, PixelFormat.RGBA_8888)
    override fun getImageData(x: Int, y: Int, width: Int, height: Int): CoreImageBuffer = CoreImageBuffer(width, height, PixelFormat.RGBA_8888)
    override fun putImageData(imageData: CoreImageBuffer, dx: Int, dy: Int, dirtyX: Int, dirtyY: Int, dirtyWidth: Int, dirtyHeight: Int) {
        lastPutDirtyW = dirtyWidth
    }
    override fun putImageDataRgba(rgbaBytes: ByteArray, width: Int, height: Int, dx: Int, dy: Int) {}
    override fun getImageDataRgba(x: Int, y: Int, width: Int, height: Int): ByteArray = ByteArray(width * height * 4)
    override fun stampBrushStroke(x0: Float, y0: Float, x1: Float, y1: Float, radius: Float, hardness: Float, color: RgbaColor, opacity: Float, erase: Boolean) {
        lastBrushOpacity = opacity
    }
    override fun fillLinearGradient(x0: Float, y0: Float, x1: Float, y1: Float, startColor: RgbaColor, endColor: RgbaColor, rectX: Float, rectY: Float, rectW: Float, rectH: Float) {}
    override fun floodFill(seedX: Int, seedY: Int, fillColor: RgbaColor, tolerance: Int) {
        lastFloodTolerance = tolerance
    }
}

private class Wave13MutableDirtyImageBuffer : Context2dImageBuffer(width = 8, height = 8) {
    override val backendTypeName: String = "W13MutableDirty"
    override val backendDescription: String = "Wave13"
    override var flushCount: Long = 0L
    override val context2D: ImageBuffer2DContext by lazy { Wave13MinimalContext2D(this) }

    fun touchProtectedDirtySetters() {
        isDirty = true
        dirtyMinX = 1
        dirtyMinY = 2
        dirtyMaxX = 6
        dirtyMaxY = 7
    }

    override fun resize(newWidth: Int, newHeight: Int) {
        updateDimensionsAndBytes(newWidth, newHeight, ByteArray(newWidth * newHeight * 4))
    }
    override fun flush() {
        flushCount++
        clearDirtyState()
    }
    override fun readPixelsRgba(x: Int, y: Int, width: Int, height: Int): ByteArray = ByteArray(width * height * 4)
    override fun writePixelsRgba(rgbaBytes: ByteArray, width: Int, height: Int, dx: Int, dy: Int) {}
    override fun directRgbaBytes(): ByteArray = bytes
    override fun directBgraBytes(): ByteArray = bytes.copyOf()
    override fun dispose() {}
}

private class Wave13Vp8BoolEncoder {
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

    fun writeTree(tree: IntArray, probs: IntArray, target: Int) {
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
        check(dfs(0))
        for (i in (path.size - 1) downTo 0) {
            writeBool(path[i].first, path[i].second)
        }
    }

    fun finish(): ByteArray {
        repeat(32) { writeBool(128, 0) }
        return out.toByteArray()
    }
}

private val w13KfYModeTree = intArrayOf(-4, 2, 4, 6, -0, -1, -2, -3)
private val w13KfYModeProbs = intArrayOf(145, 156, 163, 128)
private val w13UvModeTree = intArrayOf(-0, 2, -1, 4, -2, -3)
private val w13UvModeProbs = intArrayOf(142, 114, 183)
private val w13BModeTree = intArrayOf(-0, 2, -1, 4, -2, 6, 8, 12, -3, 10, -5, -6, -4, 14, -7, 16, -8, -9)
private val w13CoeffTree = intArrayOf(-11, 2, -0, 4, -1, 6, 8, 12, -2, 10, -3, -4, 14, 16, -5, -6, 18, 20, -7, -8, -9, -10)
private val w13BMode00Probs = intArrayOf(231, 120, 48, 89, 115, 113, 120, 152, 112)
private val w13Y2B0Ctx0Probs = intArrayOf(198, 35, 237, 223, 193, 187, 162, 160, 145, 155, 62)
private val w13Y2B1Ctx2Probs = intArrayOf(81, 99, 181, 242, 176, 190, 249, 202, 255, 255, 128)
private val w13Y2B2Ctx2Probs = intArrayOf(23, 91, 163, 242, 170, 187, 247, 210, 255, 255, 128)
private val w13Y1B1Ctx0Probs = intArrayOf(253, 136, 254, 255, 228, 219, 128, 128, 128, 128, 128)
private val w13UvB0Ctx0Probs = intArrayOf(253, 9, 248, 251, 207, 208, 255, 192, 128, 128, 128)
private val w13PCat5 = intArrayOf(180, 157, 141, 134, 130)
private val w13PCat6 = intArrayOf(254, 254, 243, 230, 196, 177, 153, 140, 133, 130, 129)
private val w13CoefUpdateProbs = arrayOf(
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

private fun buildWave13Vp8Frame16x48WithBPredAndCats(): ByteArray {
    val p0 = Wave13Vp8BoolEncoder()
    p0.writeBit(false) // colorSpace
    p0.writeBit(false) // clampingType
    p0.writeBit(false) // segmentationEnabled
    p0.writeBit(false) // filterType
    p0.writeLiteral(0, 6) // loopFilterLevel
    p0.writeLiteral(0, 3) // sharpnessLevel
    p0.writeBit(false) // loopFilterAdjEnabled
    p0.writeLiteral(0, 2) // tokenPartitions = 1
    p0.writeLiteral(10, 7) // yacQi
    for (i in 0 until 5) p0.writeBit(false) // no quant deltas
    p0.writeBit(false) // refreshEntropyProbs
    for (t in 0 until 4) {
        for (b in 0 until 8) {
            for (c in 0 until 3) {
                for (p in 0 until 11) {
                    p0.writeBool(w13CoefUpdateProbs[t][b][c][p], 0)
                }
            }
        }
    }
    p0.writeBit(true) // mbNoSkipCoeff = true
    p0.writeLiteral(128, 8) // probSkipFalse

    // MB (0, 0): skip = false, DC_PRED (0), UV = DC_PRED (0)
    p0.writeBool(128, 0)
    p0.writeTree(w13KfYModeTree, w13KfYModeProbs, 0)
    p0.writeTree(w13UvModeTree, w13UvModeProbs, 0)

    // MB (0, 1): skip = true, B_PRED (4), 16 subblock modes (0 = B_DC_PRED), UV = DC_PRED (0)
    p0.writeBool(128, 1)
    p0.writeTree(w13KfYModeTree, w13KfYModeProbs, 4)
    repeat(16) { p0.writeTree(w13BModeTree, w13BMode00Probs, 0) }
    p0.writeTree(w13UvModeTree, w13UvModeProbs, 0)

    // MB (0, 2) (mby = 2 > 0): skip = true, DC_PRED (0), UV = DC_PRED (0)
    p0.writeBool(128, 1)
    p0.writeTree(w13KfYModeTree, w13KfYModeProbs, 0)
    p0.writeTree(w13UvModeTree, w13UvModeProbs, 0)

    // Token partition for MB (0, 0) only (MB (0,1) and MB (0,2) have skip = true):
    val td = Wave13Vp8BoolEncoder()
    // Y2 block: DCT_CAT5 at coeff 0, DCT_CAT6 at coeff 1, EOB at coeff 2
    td.writeTree(w13CoeffTree, w13Y2B0Ctx0Probs, 9) // DCT_CAT5
    for (p in w13PCat5) td.writeBool(p, 0)
    td.writeBit(false)
    td.writeTree(w13CoeffTree, w13Y2B1Ctx2Probs, 10) // DCT_CAT6
    for (p in w13PCat6) td.writeBool(p, 0)
    td.writeBit(true)
    td.writeTree(w13CoeffTree, w13Y2B2Ctx2Probs, 11) // EOB
    // 16 Y1 AC blocks: EOB
    repeat(16) { td.writeTree(w13CoeffTree, w13Y1B1Ctx0Probs, 11) }
    // 8 UV blocks: EOB
    repeat(8) { td.writeTree(w13CoeffTree, w13UvB0Ctx0Probs, 11) }

    val part0Bytes = p0.finish()
    val tokenBytes = td.finish()
    val vp8 = ByteArray(10 + part0Bytes.size + tokenBytes.size)
    val tag = (part0Bytes.size shl 5) or 0x10
    vp8[0] = (tag and 0xFF).toByte()
    vp8[1] = ((tag ushr 8) and 0xFF).toByte()
    vp8[2] = ((tag ushr 16) and 0xFF).toByte()
    vp8[3] = 0x9D.toByte()
    vp8[4] = 0x01
    vp8[5] = 0x2A
    vp8[6] = 16 // width = 16
    vp8[7] = 0
    vp8[8] = 48 // height = 48
    vp8[9] = 0
    part0Bytes.copyInto(vp8, 10)
    tokenBytes.copyInto(vp8, 10 + part0Bytes.size)

    val bodySize = 4 + 8 + vp8.size + (vp8.size and 1)
    val out = ByteArray(8 + bodySize)
    "RIFF".encodeToByteArray().copyInto(out, 0)
    out[4] = (bodySize and 0xFF).toByte()
    out[5] = ((bodySize ushr 8) and 0xFF).toByte()
    out[6] = ((bodySize ushr 16) and 0xFF).toByte()
    out[7] = ((bodySize ushr 24) and 0xFF).toByte()
    "WEBP".encodeToByteArray().copyInto(out, 8)
    "VP8 ".encodeToByteArray().copyInto(out, 12)
    out[16] = (vp8.size and 0xFF).toByte()
    out[17] = ((vp8.size ushr 8) and 0xFF).toByte()
    out[18] = ((vp8.size ushr 16) and 0xFF).toByte()
    out[19] = ((vp8.size ushr 24) and 0xFF).toByte()
    vp8.copyInto(out, 20)
    return out
}

@JestSuite
val wave13ImageProcessingCoverageSuite: JestSuiteNode = jestSuite("Wave13ImageProcessingCoverageTest") {

    it("covers generated R, RC, Resource, and GeneratedResourceRegistry for imageprocessing", timeoutMs = 10_000L) {
        GeneratedResourceRegistry.ensureInitialized()
        GeneratedResourceRegistry.ensureInitialized()
        expect(R).toBe(Resource)

        expect(RC.drawable).toBe(Resource.drawable)
        expect(RC.string).toBe(Resource.string)
        expect(RC.color).toBe(Resource.color)
        expect(RC.dimen).toBe(Resource.dimen)
        expect(RC.integer).toBe(Resource.integer)
        expect(RC.bool).toBe(Resource.bool)
        expect(RC.raw).toBe(Resource.raw)
        expect(RC.font).toBe(Resource.font)
        expect(RC.xml).toBe(Resource.xml)
        expect(RC.style).toBe(Resource.style)

        val resId = ResourceID(
            id = 0x696d6701,
            type = ResourceType.RAW,
            name = "imgproc_w13_res",
            relativePath = "gui/ext/graphics/imageprocessing/raw/imgproc_w13_res.bin",
            nativeLibraryGroupId = "genericui-ext-imageprocessing"
        )
        expect(RC.getString(resId)).toEqual("imgproc_w13_res")
        expect(RC.getString(resId, "arg")).toEqual("imgproc_w13_res")
        expect(RC.getColor(resId)).toEqual(RgbaColor.BLACK)
        expect(RC.getDimen(resId)).toBe(0f)
        expect(RC.getDrawable(resId)).toBeNull()
        expect(RC.icon(resId).startsWith("res://")).toBe(true)

        expect(Resource.getString(resId, "fmt")).toEqual("imgproc_w13_res")
        expect(Resource.getColor(resId)).toEqual(RgbaColor.BLACK)
        expect(Resource.getDimenPx(resId)).toBe(0f)
        expect(Resource.getInteger(resId)).toBe(0)
        expect(Resource.getBool(resId)).toBe(false)
        expect(Resource.getUrl(resId).isNotEmpty()).toBe(true)
        expect(Resource.getBytes(resId)).toBeNull()
        expect(Resource.openReadable(resId)).toBeNull()
        expect(Resource.openStream(resId)).toBeNull()
        expect(Resource.getImageBuffer(resId)).toBeNotNull()
    }

    it("covers ImageBuffer2DContext default methods, protected dirty setters, DefaultCpuImageBuffer, and SystemGpuImageBuffer", timeoutMs = 15_000L) {
        val mutBuf = Wave13MutableDirtyImageBuffer()
        mutBuf.touchProtectedDirtySetters()
        expect(mutBuf.isDirty).toBe(true)
        expect(mutBuf.dirtyMinX).toBe(1)
        expect(mutBuf.dirtyMinY).toBe(2)
        expect(mutBuf.dirtyMaxX).toBe(6)
        expect(mutBuf.dirtyMaxY).toBe(7)

        val minCtx: ImageBuffer2DContext = Wave13MinimalContext2D(mutBuf)
        expect(minCtx.width).toBe(8)
        expect(minCtx.height).toBe(8)
        expect(minCtx.swapCount).toBe(0L)
        expect(minCtx.isContextLost()).toBe(false)

        minCtx.resize(12, 10)
        minCtx.resizeSurface(16, 12)
        minCtx.swapBuffers()
        expect(minCtx.swapCount).toBe(1L)

        minCtx.setTransform(ImageBufferMatrix2D(1f, 0f, 0f, 1f, 3f, 4f))
        expect(minCtx.getTransform().e).toBe(3f)

        minCtx.setGlobalAlpha(1.5f)
        expect(minCtx.globalAlpha).toBe(1f)
        minCtx.setGlobalAlpha(1.5f, clamp = false)
        expect(minCtx.globalAlpha).toBe(1.5f)

        minCtx.setGlobalCompositeOperation(ImageBufferCompositeOperation.MULTIPLY)
        expect(minCtx.globalCompositeOperation).toBe(ImageBufferCompositeOperation.MULTIPLY)
        minCtx.setGlobalCompositeOperation(ImageBufferCompositeOperation.SCREEN, resetAlpha = true)
        expect(minCtx.globalAlpha).toBe(1f)
        minCtx.setGlobalCompositeOperation("lighter")
        expect(minCtx.globalCompositeOperation).toBe(ImageBufferCompositeOperation.LIGHTER)

        minCtx.setFillColor(RgbaColor.RED)
        minCtx.setStrokeColor(RgbaColor.BLUE)
        val lin = minCtx.createLinearGradient(0f, 0f, 10f, 10f)
        val rad = minCtx.createRadialGradient(5f, 5f, 1f, 5f, 5f, 5f)
        val con = minCtx.createConicGradient(0f, 4f, 4f)
        minCtx.setFillGradient(lin)
        minCtx.setStrokeGradient(rad)
        val pat = minCtx.createPattern(CoreImageBuffer(2, 2, PixelFormat.RGBA_8888))
        minCtx.setFillPattern(pat)
        minCtx.setStrokePattern(ImageBufferPattern2D(CoreImageBuffer(2, 2, PixelFormat.RGBA_8888), ImageBufferPatternRepetition.NO_REPEAT))
        expect(con.x0).toBe(4f)

        minCtx.setShadow(4f, RgbaColor.BLACK)
        expect(minCtx.shadowBlur).toBe(4f)
        minCtx.clearShadow()
        expect(minCtx.shadowBlur).toBe(0f)

        minCtx.setLineWidth(0f)
        expect(minCtx.lineWidth).toBe(0.001f)
        minCtx.setLineCap(ImageBufferLineCap.ROUND)
        minCtx.setLineCap(ImageBufferLineCap.SQUARE, resetDash = true)
        minCtx.setLineCap("butt")
        minCtx.setLineJoin(ImageBufferLineJoin.BEVEL)
        minCtx.setLineJoin("round")
        minCtx.setMiterLimit(0f)
        expect(minCtx.miterLimit).toBe(0.001f)

        minCtx.setLineDash(floatArrayOf(2f, 1f))
        expect(minCtx.getLineDash().size).toBe(2)

        val p = ImageBufferPath2D().apply { moveTo(0f, 0f); lineTo(5f, 5f) }
        minCtx.arc(4f, 4f, 2f, 0f, 3.14f)
        minCtx.ellipse(4f, 4f, 2f, 1f)
        minCtx.fill()
        minCtx.fill(p)
        minCtx.clip()
        minCtx.clip(p)
        expect(minCtx.isPointInPath(1f, 1f)).toBe(true)
        expect(minCtx.isPointInPath(p, 1f, 1f)).toBe(true)

        minCtx.setFont("sans-serif", 16f)
        minCtx.setFont("monospace", 14f, fontWeight = 700, italic = true)
        minCtx.setFont("serif", 18f, fontWeight = 600, fontStyle = ImageBufferFontStyle.OBLIQUE, fontStretch = ImageBufferFontStretch.EXPANDED, fontVariantCaps = ImageBufferFontVariantCaps.SMALL_CAPS)
        minCtx.fillText("hi", 1f, 2f)
        minCtx.strokeText("hi", 1f, 2f)
        expect(minCtx.measureTextWidth("hi")).toBe(16f)

        val coreImg = CoreImageBuffer(4, 4, PixelFormat.RGBA_8888)
        minCtx.drawImageBuffer(coreImg, 2f, 3f)
        minCtx.putImageData(coreImg, 1, 1)
        expect(minCtx.presentFrontBufferRgba().size).toBe(16 * 12 * 4)
        expect(minCtx.presentFrontBufferBgra().size).toBe(16 * 12 * 4)
        expect(minCtx.toImageBuffer().width).toBe(16)
        minCtx.stampBrushStroke(0f, 0f, 2f, 2f, 1f, 0.5f, RgbaColor.RED)
        minCtx.floodFill(1, 1, RgbaColor.GREEN)

        // DefaultCpuImageBuffer doubleBuffer resize + flush
        val cpuBuf = DefaultCpuImageBuffer(4, 4, doubleBuffer = true)
        cpuBuf.resize(8, 8)
        cpuBuf.flush()
        expect(cpuBuf.directBgraBytes().size).toBe(8 * 8 * 4)
        cpuBuf.dispose()

        // SystemGpuImageBuffer default constructors, resize, and partial-dirty-rect double-buffered flush paths
        val defGpuBuf = SystemGpuImageBuffer()
        try {
            expect(defGpuBuf.width).toBe(800)
            expect(defGpuBuf.height).toBe(600)
        } finally {
            defGpuBuf.dispose()
        }

        val secGpuBuf = SystemGpuImageBuffer(width = 16, height = 16, doubleBuffer = false, preferVulkan = false)
        try {
            expect(secGpuBuf.width).toBe(16)
        } finally {
            secGpuBuf.dispose()
        }

        val dbGpuBuf = SystemGpuImageBuffer(width = 8, height = 8, doubleBuffer = true)
        try {
            dbGpuBuf.getContext().apply {
                setFillColor(RgbaColor.RED)
                fillRect(2f, 2f, 3f, 3f)
            }
            expect(dbGpuBuf.directRgbaBytes().size).toBe(8 * 8 * 4)
            dbGpuBuf.resize(12, 12)
            dbGpuBuf.getContext().apply {
                setFillColor(RgbaColor.BLUE)
                fillRect(2f, 2f, 4f, 4f)
            }
            expect(dbGpuBuf.directBgraBytes().size).toBe(12 * 12 * 4)
        } finally {
            dbGpuBuf.dispose()
        }

        val defBackend = GpuAcceleratedContext2DBackend()
        try {
            expect(defBackend.width).toBe(800)
        } finally {
            defBackend.imageBuffer.dispose()
        }
    }

    it("covers clip masks, path flattening, vector/platform fonts, GIF edge cases, WebP lossless resize, and WebP VP8 B_PRED/DCT_CAT5/6", timeoutMs = 20_000L) {
        val cpuBuf = DefaultCpuImageBuffer(32, 32)
        try {
            val ctx = cpuBuf.getContext()
            // Nested clip where baseCov <= 0 inside second clip bbox + zero-size roundRect clip
            ctx.save()
            ctx.beginPath()
            ctx.moveTo(4f, 4f)
            ctx.lineTo(12f, 4f)
            ctx.lineTo(8f, 12f)
            ctx.closePath()
            ctx.clip()
            ctx.beginPath()
            ctx.rect(2f, 2f, 14f, 14f)
            ctx.clip()
            ctx.setFillColor(RgbaColor.RED)
            ctx.fillRect(0f, 0f, 32f, 32f)
            ctx.restore()

            ctx.save()
            ctx.beginPath()
            ctx.roundRect(4f, 4f, 0f, 0f, 2f)
            ctx.clip()
            ctx.restore()

            // Path commands without prior moveTo
            val pLine = ImageBufferPath2D().apply { lineTo(6f, 6f) }
            expect(pLine.toPolylines().isEmpty()).toBe(true)
            pLine.lineTo(12f, 6f)
            val pQuad = ImageBufferPath2D().apply { quadraticCurveTo(4f, 8f, 10f, 4f) }
            val pBezier = ImageBufferPath2D().apply { bezierCurveTo(2f, 8f, 8f, 2f, 12f, 6f) }
            expect(pLine.toPolylines().isNotEmpty()).toBe(true)
            expect(pQuad.toPolylines().isNotEmpty()).toBe(true)
            expect(pBezier.toPolylines().isNotEmpty()).toBe(true)

            // ScalableVectorFontEngine ITALIC (rotated) and OBLIQUE (axis-aligned)
            ctx.save()
            ctx.rotate(0.25f)
            ctx.setFont("sans-serif", 14f, 400, ImageBufferFontStyle.ITALIC)
            ctx.fillText("Hi", 6f, 18f)
            ctx.restore()

            ctx.save()
            ctx.setFont("sans-serif", 14f, 400, ImageBufferFontStyle.OBLIQUE)
            ctx.fillText("Ob", 4f, 20f)
            ctx.restore()
        } finally {
            cpuBuf.dispose()
        }

        // FallbackPlatformFontEngine CENTER + RTL END
        val fCenter = FallbackPlatformFontEngine.measureText(
            text = "AB",
            fontFamily = "sans-serif",
            fontSizePx = 12f,
            fontWeight = 400,
            fontStyle = ImageBufferFontStyle.NORMAL,
            fontStretch = ImageBufferFontStretch.NORMAL,
            fontVariantCaps = ImageBufferFontVariantCaps.NORMAL,
            letterSpacingPx = 0f,
            wordSpacingPx = 0f,
            textAlign = ImageBufferTextAlign.CENTER,
            textBaseline = ImageBufferTextBaseline.ALPHABETIC
        )
        expect(fCenter.width > 0f).toBe(true)
        FallbackPlatformFontEngine.renderText(
            text = "AB",
            x = 16f,
            y = 16f,
            maxWidth = null,
            fontFamily = "sans-serif",
            fontSizePx = 12f,
            fontWeight = 400,
            fontStyle = ImageBufferFontStyle.NORMAL,
            fontStretch = ImageBufferFontStretch.NORMAL,
            fontVariantCaps = ImageBufferFontVariantCaps.NORMAL,
            letterSpacingPx = 0f,
            wordSpacingPx = 0f,
            textAlign = ImageBufferTextAlign.CENTER,
            textBaseline = ImageBufferTextBaseline.ALPHABETIC,
            direction = ImageBufferTextDirection.RTL,
            transform = ImageBufferMatrix2D.IDENTITY,
            strokeMode = false,
            strokeLineWidth = 1f,
            antialias = true,
            shadowBlur = 0f,
            shadowColor = RgbaColor.TRANSPARENT,
            shadowOffsetX = 0f,
            shadowOffsetY = 0f,
            surfaceWidth = 32,
            surfaceHeight = 32
        ) { _, _, _, _, _, _ -> }

        // PlatformFontEngine (jvmMain) serif, inter, and unmapped private-use character fallback
        expect(PlatformFontEngine.measureText(
            text = "A\uE001",
            fontFamily = "serif",
            fontSizePx = 14f,
            fontWeight = 400,
            fontStyle = ImageBufferFontStyle.NORMAL,
            fontStretch = ImageBufferFontStretch.NORMAL,
            fontVariantCaps = ImageBufferFontVariantCaps.NORMAL,
            letterSpacingPx = 0f,
            wordSpacingPx = 0f,
            textAlign = ImageBufferTextAlign.LEFT,
            textBaseline = ImageBufferTextBaseline.ALPHABETIC
        ).width > 0f).toBe(true)
        expect(PlatformFontEngine.fontMetrics("inter", 14f, 400, ImageBufferFontStyle.NORMAL, ImageBufferFontStretch.NORMAL).ascent > 0f).toBe(true)

        // GifImageCodec: 0-frame GIF throws + Comment extension without terminator
        val emptyGif = byteArrayOf(
            'G'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), '8'.code.toByte(), '9'.code.toByte(), 'a'.code.toByte(),
            1, 0, 1, 0, 0, 0, 0,
            0x21, 0xFE.toByte(), 2, 'h'.code.toByte(), 'i'.code.toByte(), 0x01, 0x00,
            0x3B
        )
        expect(runCatching { GifImageCodec.decode(emptyGif) }.isFailure).toBe(true)

        // WebpLosslessEncoder BitWriter buffer growth (> 256 bytes output)
        val bigImg = CoreImageBuffer(64, 64, PixelFormat.RGBA_8888)
        for (i in 0 until bigImg.bytes.size step 4) {
            bigImg.bytes[i] = ((i * 7) and 0xFF).toByte()
            bigImg.bytes[i + 1] = ((i * 13) and 0xFF).toByte()
            bigImg.bytes[i + 2] = ((i * 29) and 0xFF).toByte()
            bigImg.bytes[i + 3] = 0xFF.toByte()
        }
        val webpBytes = WebpLosslessEncoder.encode(bigImg)
        expect(webpBytes.size > 256).toBe(true)

        // WebpLossyCodec: empty VP8X (no frames) throws + 16x32 VP8 frame with B_PRED, DCT_CAT5, DCT_CAT6, mby > 0 DC_PRED
        val emptyWebp = byteArrayOf(
            'R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(),
            4, 0, 0, 0,
            'W'.code.toByte(), 'E'.code.toByte(), 'B'.code.toByte(), 'P'.code.toByte()
        )
        expect(runCatching { WebpLossyCodec.decode(emptyWebp) }.isFailure).toBe(true)

        val vp8Frame = buildWave13Vp8Frame16x48WithBPredAndCats()
        val decoded = WebpLossyCodec.decode(vp8Frame)
        expect(decoded.width).toBe(16)
        expect(decoded.height).toBe(48)
    }
}
