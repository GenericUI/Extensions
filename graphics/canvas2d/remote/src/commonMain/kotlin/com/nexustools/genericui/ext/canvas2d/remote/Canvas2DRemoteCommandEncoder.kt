package com.nexustools.genericui.ext.canvas2d.remote

import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer2DContext
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFillRule
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontStyle
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferLineCap
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferLineJoin
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextAlign
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextBaseline
import com.nexustools.genericui.ext.remote.protocol.RemoteBinaryCodecHelpers
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.codecs.ByteOrder
import com.nexustools.knode.codecs.ReadableByteBuffer
import com.nexustools.knode.codecs.WritableByteBuffer

/**
 * Stateful binary encoder and client-side replayer for batched 2D vector drawing commands.
 */
class Canvas2DRemoteCommandEncoder {
    private var buffer = WritableByteBuffer(initialCapacity = 512, byteOrder = ByteOrder.BIG_ENDIAN)
    private var opCount: Int = 0

    val hasPending: Boolean get() = opCount > 0

    fun writeOp(op: Canvas2DRemoteCommandOp, writerBlock: (WritableByteBuffer) -> Unit = {}) {
        buffer.writeByte(op.code)
        writerBlock(buffer)
        opCount++
    }

    fun drainBatch(): ByteArray {
        val out = WritableByteBuffer(initialCapacity = buffer.size + 4, byteOrder = ByteOrder.BIG_ENDIAN)
        out.writeInt(opCount)
        val raw = buffer.toByteArray()
        out.writeBytes(raw, 0, raw.size)
        buffer = WritableByteBuffer(initialCapacity = 512, byteOrder = ByteOrder.BIG_ENDIAN)
        opCount = 0
        return out.toByteArray()
    }

    companion object {
        private fun argbToRgba(argb: Int): RgbaColor = RgbaColor(
            r = (argb ushr 16) and 0xFF,
            g = (argb ushr 8) and 0xFF,
            b = argb and 0xFF,
            a = (argb ushr 24) and 0xFF
        )

        fun replayBatch(payload: ByteArray, ctx: ImageBuffer2DContext): Int {
            val reader = ReadableByteBuffer(payload, ByteOrder.BIG_ENDIAN)
            val count = reader.nextInt()
            for (i in 0 until count) {
                val op = Canvas2DRemoteCommandOp.fromCode(reader.nextByte())
                when (op) {
                    Canvas2DRemoteCommandOp.RESET -> ctx.reset()
                    Canvas2DRemoteCommandOp.SAVE -> ctx.save()
                    Canvas2DRemoteCommandOp.RESTORE -> ctx.restore()
                    Canvas2DRemoteCommandOp.RESIZE -> {
                        val w = reader.nextInt()
                        val h = reader.nextInt()
                        ctx.resize(w, h)
                    }
                    Canvas2DRemoteCommandOp.SCALE -> ctx.scale(reader.nextFloat(), reader.nextFloat())
                    Canvas2DRemoteCommandOp.ROTATE -> ctx.rotate(reader.nextFloat())
                    Canvas2DRemoteCommandOp.TRANSLATE -> ctx.translate(reader.nextFloat(), reader.nextFloat())
                    Canvas2DRemoteCommandOp.TRANSFORM -> ctx.transform(
                        reader.nextFloat(), reader.nextFloat(), reader.nextFloat(),
                        reader.nextFloat(), reader.nextFloat(), reader.nextFloat()
                    )
                    Canvas2DRemoteCommandOp.SET_TRANSFORM -> ctx.setTransform(
                        reader.nextFloat(), reader.nextFloat(), reader.nextFloat(),
                        reader.nextFloat(), reader.nextFloat(), reader.nextFloat()
                    )
                    Canvas2DRemoteCommandOp.RESET_TRANSFORM -> ctx.resetTransform()
                    Canvas2DRemoteCommandOp.GLOBAL_ALPHA -> ctx.setGlobalAlpha(reader.nextFloat())
                    Canvas2DRemoteCommandOp.FILL_COLOR -> ctx.setFillColor(argbToRgba(reader.nextInt()))
                    Canvas2DRemoteCommandOp.STROKE_COLOR -> ctx.setStrokeColor(argbToRgba(reader.nextInt()))
                    Canvas2DRemoteCommandOp.LINE_WIDTH -> ctx.setLineWidth(reader.nextFloat())
                    Canvas2DRemoteCommandOp.LINE_CAP -> {
                        val name = RemoteBinaryCodecHelpers.readUtf8(reader)
                        ImageBufferLineCap.entries.firstOrNull { it.name == name }?.let { ctx.lineCap = it }
                    }
                    Canvas2DRemoteCommandOp.LINE_JOIN -> {
                        val name = RemoteBinaryCodecHelpers.readUtf8(reader)
                        ImageBufferLineJoin.entries.firstOrNull { it.name == name }?.let { ctx.lineJoin = it }
                    }
                    Canvas2DRemoteCommandOp.SHADOW -> {
                        val blur = reader.nextFloat()
                        val color = argbToRgba(reader.nextInt())
                        val ox = reader.nextFloat()
                        val oy = reader.nextFloat()
                        ctx.setShadow(blur, color, ox, oy)
                    }
                    Canvas2DRemoteCommandOp.CLEAR_SHADOW -> ctx.clearShadow()
                    Canvas2DRemoteCommandOp.CLEAR_RECT -> ctx.clearRect(
                        reader.nextFloat(), reader.nextFloat(), reader.nextFloat(), reader.nextFloat()
                    )
                    Canvas2DRemoteCommandOp.FILL_RECT -> ctx.fillRect(
                        reader.nextFloat(), reader.nextFloat(), reader.nextFloat(), reader.nextFloat()
                    )
                    Canvas2DRemoteCommandOp.STROKE_RECT -> ctx.strokeRect(
                        reader.nextFloat(), reader.nextFloat(), reader.nextFloat(), reader.nextFloat()
                    )
                    Canvas2DRemoteCommandOp.ROUND_RECT -> ctx.roundRect(
                        reader.nextFloat(), reader.nextFloat(), reader.nextFloat(), reader.nextFloat(), reader.nextFloat()
                    )
                    Canvas2DRemoteCommandOp.BEGIN_PATH -> ctx.beginPath()
                    Canvas2DRemoteCommandOp.CLOSE_PATH -> ctx.closePath()
                    Canvas2DRemoteCommandOp.MOVE_TO -> ctx.moveTo(reader.nextFloat(), reader.nextFloat())
                    Canvas2DRemoteCommandOp.LINE_TO -> ctx.lineTo(reader.nextFloat(), reader.nextFloat())
                    Canvas2DRemoteCommandOp.QUADRATIC_CURVE_TO -> ctx.quadraticCurveTo(
                        reader.nextFloat(), reader.nextFloat(), reader.nextFloat(), reader.nextFloat()
                    )
                    Canvas2DRemoteCommandOp.BEZIER_CURVE_TO -> ctx.bezierCurveTo(
                        reader.nextFloat(), reader.nextFloat(),
                        reader.nextFloat(), reader.nextFloat(),
                        reader.nextFloat(), reader.nextFloat()
                    )
                    Canvas2DRemoteCommandOp.ARC -> ctx.arc(
                        reader.nextFloat(), reader.nextFloat(), reader.nextFloat(),
                        reader.nextFloat(), reader.nextFloat(), reader.nextBoolean()
                    )
                    Canvas2DRemoteCommandOp.ELLIPSE -> ctx.ellipse(
                        reader.nextFloat(), reader.nextFloat(),
                        reader.nextFloat(), reader.nextFloat(),
                        reader.nextFloat(), reader.nextFloat(), reader.nextFloat(),
                        reader.nextBoolean()
                    )
                    Canvas2DRemoteCommandOp.RECT -> ctx.rect(
                        reader.nextFloat(), reader.nextFloat(), reader.nextFloat(), reader.nextFloat()
                    )
                    Canvas2DRemoteCommandOp.FILL -> {
                        val ruleName = RemoteBinaryCodecHelpers.readUtf8(reader)
                        val rule = ImageBufferFillRule.entries.firstOrNull { it.name == ruleName }
                            ?: ImageBufferFillRule.NONZERO
                        ctx.fill(rule)
                    }
                    Canvas2DRemoteCommandOp.STROKE -> ctx.stroke()
                    Canvas2DRemoteCommandOp.CLIP -> {
                        val ruleName = RemoteBinaryCodecHelpers.readUtf8(reader)
                        val rule = ImageBufferFillRule.entries.firstOrNull { it.name == ruleName }
                            ?: ImageBufferFillRule.NONZERO
                        ctx.clip(rule)
                    }
                    Canvas2DRemoteCommandOp.SET_FONT -> {
                        val fam = RemoteBinaryCodecHelpers.readUtf8(reader)
                        val px = reader.nextFloat()
                        val w = reader.nextInt()
                        val stName = RemoteBinaryCodecHelpers.readUtf8(reader)
                        val style = ImageBufferFontStyle.entries.firstOrNull { it.name == stName }
                            ?: ImageBufferFontStyle.NORMAL
                        ctx.setFont(fontFamily = fam, fontSizePx = px, fontWeight = w, fontStyle = style)
                    }
                    Canvas2DRemoteCommandOp.TEXT_ALIGN -> {
                        val name = RemoteBinaryCodecHelpers.readUtf8(reader)
                        ImageBufferTextAlign.entries.firstOrNull { it.name == name }?.let { ctx.textAlign = it }
                    }
                    Canvas2DRemoteCommandOp.TEXT_BASELINE -> {
                        val name = RemoteBinaryCodecHelpers.readUtf8(reader)
                        ImageBufferTextBaseline.entries.firstOrNull { it.name == name }?.let { ctx.textBaseline = it }
                    }
                    Canvas2DRemoteCommandOp.FILL_TEXT -> {
                        val text = RemoteBinaryCodecHelpers.readUtf8(reader)
                        val x = reader.nextFloat()
                        val y = reader.nextFloat()
                        val maxW = RemoteBinaryCodecHelpers.readNullableFloat(reader)
                        ctx.fillText(text, x, y, maxW)
                    }
                    Canvas2DRemoteCommandOp.STROKE_TEXT -> {
                        val text = RemoteBinaryCodecHelpers.readUtf8(reader)
                        val x = reader.nextFloat()
                        val y = reader.nextFloat()
                        val maxW = RemoteBinaryCodecHelpers.readNullableFloat(reader)
                        ctx.strokeText(text, x, y, maxW)
                    }
                    Canvas2DRemoteCommandOp.SWAP_BUFFERS -> ctx.swapBuffers()
                }
            }
            return count
        }
    }
}
