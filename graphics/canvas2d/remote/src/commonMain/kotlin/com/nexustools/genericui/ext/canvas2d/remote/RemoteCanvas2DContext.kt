package com.nexustools.genericui.ext.canvas2d.remote

import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer2DContext
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFillRule
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontStretch
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontStyle
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontVariantCaps
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferLineCap
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferLineJoin
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferPaintStyle
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferPaintStyleKind
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextAlign
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextBaseline
import com.nexustools.genericui.ext.remote.protocol.RemoteBinaryCodecHelpers
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.style.color.RgbaColor

/**
 * Server-side [ImageBuffer2DContext] wrapping [backing] and recording all vector/shape/text/state
 * mutations into compact binary batches sent over [RemoteServerSessionBridge] without streaming pixels.
 */
class RemoteCanvas2DContext(
    private val componentId: String,
    private val session: RemoteServerSessionBridge,
    val backing: ImageBuffer2DContext
) : ImageBuffer2DContext by backing {

    private val encoder = Canvas2DRemoteCommandEncoder()

    fun flushCommands() {
        if (!encoder.hasPending) return
        val payload = encoder.drainBatch()
        session.emitExtensionCommand(Canvas2DRemoteExtension.EXTENSION_KEY, componentId, payload)
    }

    override fun resize(newWidth: Int, newHeight: Int) {
        backing.resize(newWidth, newHeight)
        encoder.writeOp(Canvas2DRemoteCommandOp.RESIZE) {
            it.writeInt(newWidth)
            it.writeInt(newHeight)
        }
        flushCommands()
    }

    override fun swapBuffers() {
        backing.swapBuffers()
        encoder.writeOp(Canvas2DRemoteCommandOp.SWAP_BUFFERS)
        flushCommands()
    }

    override fun reset() {
        backing.reset()
        encoder.writeOp(Canvas2DRemoteCommandOp.RESET)
    }

    override fun save() {
        backing.save()
        encoder.writeOp(Canvas2DRemoteCommandOp.SAVE)
    }

    override fun restore() {
        backing.restore()
        encoder.writeOp(Canvas2DRemoteCommandOp.RESTORE)
    }

    override fun scale(sx: Float, sy: Float) {
        backing.scale(sx, sy)
        encoder.writeOp(Canvas2DRemoteCommandOp.SCALE) {
            it.writeFloat(sx)
            it.writeFloat(sy)
        }
    }

    override fun rotate(angleRadians: Float) {
        backing.rotate(angleRadians)
        encoder.writeOp(Canvas2DRemoteCommandOp.ROTATE) { it.writeFloat(angleRadians) }
    }

    override fun translate(dx: Float, dy: Float) {
        backing.translate(dx, dy)
        encoder.writeOp(Canvas2DRemoteCommandOp.TRANSLATE) {
            it.writeFloat(dx)
            it.writeFloat(dy)
        }
    }

    override fun transform(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float) {
        backing.transform(a, b, c, d, e, f)
        encoder.writeOp(Canvas2DRemoteCommandOp.TRANSFORM) {
            it.writeFloat(a); it.writeFloat(b); it.writeFloat(c)
            it.writeFloat(d); it.writeFloat(e); it.writeFloat(f)
        }
    }

    override fun setTransform(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float) {
        backing.setTransform(a, b, c, d, e, f)
        encoder.writeOp(Canvas2DRemoteCommandOp.SET_TRANSFORM) {
            it.writeFloat(a); it.writeFloat(b); it.writeFloat(c)
            it.writeFloat(d); it.writeFloat(e); it.writeFloat(f)
        }
    }

    override fun resetTransform() {
        backing.resetTransform()
        encoder.writeOp(Canvas2DRemoteCommandOp.RESET_TRANSFORM)
    }

    override var globalAlpha: Float
        get() = backing.globalAlpha
        set(value) {
            backing.globalAlpha = value
            encoder.writeOp(Canvas2DRemoteCommandOp.GLOBAL_ALPHA) { it.writeFloat(value) }
        }

    override var fillStyle: ImageBufferPaintStyle
        get() = backing.fillStyle
        set(value) {
            backing.fillStyle = value
            if (value.kind == ImageBufferPaintStyleKind.SOLID_COLOR) {
                encoder.writeOp(Canvas2DRemoteCommandOp.FILL_COLOR) { it.writeInt(value.color.toArgbInt()) }
            }
        }

    override var strokeStyle: ImageBufferPaintStyle
        get() = backing.strokeStyle
        set(value) {
            backing.strokeStyle = value
            if (value.kind == ImageBufferPaintStyleKind.SOLID_COLOR) {
                encoder.writeOp(Canvas2DRemoteCommandOp.STROKE_COLOR) { it.writeInt(value.color.toArgbInt()) }
            }
        }

    override fun setFillColor(color: RgbaColor) {
        backing.setFillColor(color)
        encoder.writeOp(Canvas2DRemoteCommandOp.FILL_COLOR) { it.writeInt(color.toArgbInt()) }
    }

    override fun setStrokeColor(color: RgbaColor) {
        backing.setStrokeColor(color)
        encoder.writeOp(Canvas2DRemoteCommandOp.STROKE_COLOR) { it.writeInt(color.toArgbInt()) }
    }

    override var lineWidth: Float
        get() = backing.lineWidth
        set(value) {
            backing.lineWidth = value
            encoder.writeOp(Canvas2DRemoteCommandOp.LINE_WIDTH) { it.writeFloat(value) }
        }

    override fun setLineWidth(width: Float, minWidth: Float) {
        backing.setLineWidth(width, minWidth)
        encoder.writeOp(Canvas2DRemoteCommandOp.LINE_WIDTH) { it.writeFloat(backing.lineWidth) }
    }

    override var lineCap: ImageBufferLineCap
        get() = backing.lineCap
        set(value) {
            backing.lineCap = value
            encoder.writeOp(Canvas2DRemoteCommandOp.LINE_CAP) { RemoteBinaryCodecHelpers.writeUtf8(it, value.name) }
        }

    override var lineJoin: ImageBufferLineJoin
        get() = backing.lineJoin
        set(value) {
            backing.lineJoin = value
            encoder.writeOp(Canvas2DRemoteCommandOp.LINE_JOIN) { RemoteBinaryCodecHelpers.writeUtf8(it, value.name) }
        }

    override fun setShadow(blurPx: Float, color: RgbaColor, offsetX: Float, offsetY: Float) {
        backing.setShadow(blurPx, color, offsetX, offsetY)
        encoder.writeOp(Canvas2DRemoteCommandOp.SHADOW) {
            it.writeFloat(blurPx)
            it.writeInt(color.toArgbInt())
            it.writeFloat(offsetX)
            it.writeFloat(offsetY)
        }
    }

    override fun clearShadow() {
        backing.clearShadow()
        encoder.writeOp(Canvas2DRemoteCommandOp.CLEAR_SHADOW)
    }

    override fun clearRect(x: Float, y: Float, width: Float, height: Float) {
        backing.clearRect(x, y, width, height)
        encoder.writeOp(Canvas2DRemoteCommandOp.CLEAR_RECT) {
            it.writeFloat(x); it.writeFloat(y); it.writeFloat(width); it.writeFloat(height)
        }
    }

    override fun fillRect(x: Float, y: Float, width: Float, height: Float) {
        backing.fillRect(x, y, width, height)
        encoder.writeOp(Canvas2DRemoteCommandOp.FILL_RECT) {
            it.writeFloat(x); it.writeFloat(y); it.writeFloat(width); it.writeFloat(height)
        }
    }

    override fun strokeRect(x: Float, y: Float, width: Float, height: Float) {
        backing.strokeRect(x, y, width, height)
        encoder.writeOp(Canvas2DRemoteCommandOp.STROKE_RECT) {
            it.writeFloat(x); it.writeFloat(y); it.writeFloat(width); it.writeFloat(height)
        }
    }

    override fun beginPath() {
        backing.beginPath()
        encoder.writeOp(Canvas2DRemoteCommandOp.BEGIN_PATH)
    }

    override fun closePath() {
        backing.closePath()
        encoder.writeOp(Canvas2DRemoteCommandOp.CLOSE_PATH)
    }

    override fun moveTo(x: Float, y: Float) {
        backing.moveTo(x, y)
        encoder.writeOp(Canvas2DRemoteCommandOp.MOVE_TO) { it.writeFloat(x); it.writeFloat(y) }
    }

    override fun lineTo(x: Float, y: Float) {
        backing.lineTo(x, y)
        encoder.writeOp(Canvas2DRemoteCommandOp.LINE_TO) { it.writeFloat(x); it.writeFloat(y) }
    }

    override fun quadraticCurveTo(cpx: Float, cpy: Float, x: Float, y: Float) {
        backing.quadraticCurveTo(cpx, cpy, x, y)
        encoder.writeOp(Canvas2DRemoteCommandOp.QUADRATIC_CURVE_TO) {
            it.writeFloat(cpx); it.writeFloat(cpy); it.writeFloat(x); it.writeFloat(y)
        }
    }

    override fun bezierCurveTo(cp1x: Float, cp1y: Float, cp2x: Float, cp2y: Float, x: Float, y: Float) {
        backing.bezierCurveTo(cp1x, cp1y, cp2x, cp2y, x, y)
        encoder.writeOp(Canvas2DRemoteCommandOp.BEZIER_CURVE_TO) {
            it.writeFloat(cp1x); it.writeFloat(cp1y)
            it.writeFloat(cp2x); it.writeFloat(cp2y)
            it.writeFloat(x); it.writeFloat(y)
        }
    }

    override fun arc(x: Float, y: Float, radius: Float, startAngle: Float, endAngle: Float, anticlockwise: Boolean) {
        backing.arc(x, y, radius, startAngle, endAngle, anticlockwise)
        encoder.writeOp(Canvas2DRemoteCommandOp.ARC) {
            it.writeFloat(x); it.writeFloat(y); it.writeFloat(radius)
            it.writeFloat(startAngle); it.writeFloat(endAngle); it.writeBoolean(anticlockwise)
        }
    }

    override fun ellipse(
        x: Float,
        y: Float,
        radiusX: Float,
        radiusY: Float,
        rotation: Float,
        startAngle: Float,
        endAngle: Float,
        anticlockwise: Boolean
    ) {
        backing.ellipse(x, y, radiusX, radiusY, rotation, startAngle, endAngle, anticlockwise)
        encoder.writeOp(Canvas2DRemoteCommandOp.ELLIPSE) {
            it.writeFloat(x); it.writeFloat(y); it.writeFloat(radiusX); it.writeFloat(radiusY)
            it.writeFloat(rotation); it.writeFloat(startAngle); it.writeFloat(endAngle); it.writeBoolean(anticlockwise)
        }
    }

    override fun rect(x: Float, y: Float, width: Float, height: Float) {
        backing.rect(x, y, width, height)
        encoder.writeOp(Canvas2DRemoteCommandOp.RECT) {
            it.writeFloat(x); it.writeFloat(y); it.writeFloat(width); it.writeFloat(height)
        }
    }

    override fun roundRect(x: Float, y: Float, width: Float, height: Float, radius: Float) {
        backing.roundRect(x, y, width, height, radius)
        encoder.writeOp(Canvas2DRemoteCommandOp.ROUND_RECT) {
            it.writeFloat(x); it.writeFloat(y); it.writeFloat(width); it.writeFloat(height); it.writeFloat(radius)
        }
    }

    override fun fill(fillRule: ImageBufferFillRule) {
        backing.fill(fillRule)
        encoder.writeOp(Canvas2DRemoteCommandOp.FILL) { RemoteBinaryCodecHelpers.writeUtf8(it, fillRule.name) }
    }

    override fun stroke() {
        backing.stroke()
        encoder.writeOp(Canvas2DRemoteCommandOp.STROKE)
    }

    override fun clip(fillRule: ImageBufferFillRule) {
        backing.clip(fillRule)
        encoder.writeOp(Canvas2DRemoteCommandOp.CLIP) { RemoteBinaryCodecHelpers.writeUtf8(it, fillRule.name) }
    }

    override var textAlign: ImageBufferTextAlign
        get() = backing.textAlign
        set(value) {
            backing.textAlign = value
            encoder.writeOp(Canvas2DRemoteCommandOp.TEXT_ALIGN) { RemoteBinaryCodecHelpers.writeUtf8(it, value.name) }
        }

    override var textBaseline: ImageBufferTextBaseline
        get() = backing.textBaseline
        set(value) {
            backing.textBaseline = value
            encoder.writeOp(Canvas2DRemoteCommandOp.TEXT_BASELINE) { RemoteBinaryCodecHelpers.writeUtf8(it, value.name) }
        }

    override fun setFont(
        fontFamily: String,
        fontSizePx: Float,
        fontWeight: Int,
        italic: Boolean
    ) {
        backing.setFont(fontFamily, fontSizePx, fontWeight, italic)
        val styleName = if (italic) ImageBufferFontStyle.ITALIC.name else ImageBufferFontStyle.NORMAL.name
        encoder.writeOp(Canvas2DRemoteCommandOp.SET_FONT) {
            RemoteBinaryCodecHelpers.writeUtf8(it, fontFamily)
            it.writeFloat(fontSizePx)
            it.writeInt(fontWeight)
            RemoteBinaryCodecHelpers.writeUtf8(it, styleName)
        }
    }

    override fun setFont(
        fontFamily: String,
        fontSizePx: Float,
        fontWeight: Int,
        fontStyle: ImageBufferFontStyle,
        fontStretch: ImageBufferFontStretch,
        fontVariantCaps: ImageBufferFontVariantCaps
    ) {
        backing.setFont(fontFamily, fontSizePx, fontWeight, fontStyle, fontStretch, fontVariantCaps)
        encoder.writeOp(Canvas2DRemoteCommandOp.SET_FONT) {
            RemoteBinaryCodecHelpers.writeUtf8(it, fontFamily)
            it.writeFloat(fontSizePx)
            it.writeInt(fontWeight)
            RemoteBinaryCodecHelpers.writeUtf8(it, fontStyle.name)
        }
    }

    override fun fillText(text: String, x: Float, y: Float, maxWidth: Float?) {
        backing.fillText(text, x, y, maxWidth)
        encoder.writeOp(Canvas2DRemoteCommandOp.FILL_TEXT) {
            RemoteBinaryCodecHelpers.writeUtf8(it, text)
            it.writeFloat(x); it.writeFloat(y)
            RemoteBinaryCodecHelpers.writeNullableFloat(it, maxWidth)
        }
    }

    override fun strokeText(text: String, x: Float, y: Float, maxWidth: Float?) {
        backing.strokeText(text, x, y, maxWidth)
        encoder.writeOp(Canvas2DRemoteCommandOp.STROKE_TEXT) {
            RemoteBinaryCodecHelpers.writeUtf8(it, text)
            it.writeFloat(x); it.writeFloat(y)
            RemoteBinaryCodecHelpers.writeNullableFloat(it, maxWidth)
        }
    }
}
