package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.enums.css.CssTextDecoration
import com.nexustools.genericui.enums.css.CssWordBreak
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer2DContext
import com.nexustools.genericui.ext.imageprocessing.context2d.PlatformFontEngine
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.image.cache.ImageCacheManager
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssBackgroundImage
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssShadow
import com.nexustools.genericui.style.css.CssShadowList
import com.nexustools.genericui.style.gradient.Gradient.Gradient
import com.nexustools.genericui.style.gradient.Gradient.LinearGradient
import com.nexustools.genericui.style.gradient.Gradient.RadialGradient
import com.nexustools.genericui.style.gradient.Gradient.RadialGradientShape
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.CancellationException
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Low-level Bootstrap 5.3 vector & pixel painter operating on `:extensions:imageprocessing`'s [ImageBuffer2DContext].
 *
 * Renders browser-identical Bootstrap 5.3 surfaces, linear/radial gradients, CSS `background-image`
 * (`cover`, `contain`, `100% 100%`, `auto`, `repeat`, `no-repeat`, `repeat-x`, `repeat-y`, `center`, `left`, `right`, `top`, `bottom`),
 * multi-layer box shadows, text shadows, focus rings (`.25rem` `rgba(..., 0.25)`), rounded borders,
 * aligned/wrapped/truncated typography, form controls, and transparent hole punch-outs for underlay native/extension widgets.
 */
object AlienBootstrapPainter {

    private val imageCacheLock = KNodePlatformLock()
    private val backgroundImages = mutableMapOf<String, ImageBuffer?>()
    private val loadingUrls = mutableSetOf<String>()

    fun clearBackgroundImageCache() {
        imageCacheLock.withLock {
            backgroundImages.clear()
            loadingUrls.clear()
        }
    }

    /**
     * Cuts a transparent hole (`rgba(0, 0, 0, 0)`) into [ctx] so a native widget or extension surface
     * (`UnalienContainer`, `Canvas3D`, `VideoPlayer`, `WebView`, etc.) positioned below the
     * `Canvas2D` is visible through the canvas while higher Z-order Alien components can still paint over it.
     */
    fun cutTransparentHole(
        ctx: ImageBuffer2DContext,
        bounds: Rect,
        borderRadiusPx: Float = 0f
    ) {
        if (bounds.width <= 0 || bounds.height <= 0) return
        val x = bounds.x.toFloat()
        val y = bounds.y.toFloat()
        val w = bounds.width.toFloat()
        val h = bounds.height.toFloat()
        val r = borderRadiusPx.coerceAtLeast(0f).coerceAtMost(min(w, h) * 0.5f)
        val buf = ctx.imageBuffer
        val startX = bounds.x.coerceIn(0, buf.width)
        val endX = bounds.right.coerceIn(0, buf.width)
        val startY = bounds.y.coerceIn(0, buf.height)
        val endY = bounds.bottom.coerceIn(0, buf.height)

        if (r <= 0.5f) {
            // Clear the rectangular hole directly on the context and backing ImageBuffer
            ctx.clearRect(x, y, w, h)
            for (py in startY until endY) {
                for (px in startX until endX) {
                    buf.setPixel(px, py, RgbaColor.TRANSPARENT)
                }
            }
            return
        }

        val rSq = r * r
        ctx.save()
        beginCornerRoundedPath(ctx, x, y, w, h, floatArrayOf(r, r, r, r))
        ctx.clip()
        ctx.clearRect(x, y, w, h)
        ctx.restore()

        for (py in startY until endY) {
            val cy = py + 0.5f
            for (px in startX until endX) {
                val cx = px + 0.5f
                val inside = when {
                    cx < x + r && cy < y + r -> {
                        val dx = (x + r) - cx
                        val dy = (y + r) - cy
                        dx * dx + dy * dy <= rSq
                    }
                    cx > x + w - r && cy < y + r -> {
                        val dx = cx - (x + w - r)
                        val dy = (y + r) - cy
                        dx * dx + dy * dy <= rSq
                    }
                    cx < x + r && cy > y + h - r -> {
                        val dx = (x + r) - cx
                        val dy = cy - (y + h - r)
                        dx * dx + dy * dy <= rSq
                    }
                    cx > x + w - r && cy > y + h - r -> {
                        val dx = cx - (x + w - r)
                        val dy = cy - (y + h - r)
                        dx * dx + dy * dy <= rSq
                    }
                    else -> true
                }
                if (inside) {
                    buf.setPixel(px, py, RgbaColor.TRANSPARENT)
                }
            }
        }
    }

    /**
     * Paints a complete Bootstrap 5.3 box surface (drop shadow, focus ring, background color or gradient,
     * and rounded border) inside [bounds].
     */
    fun paintBoxSurface(
        ctx: ImageBuffer2DContext,
        bounds: Rect,
        style: AlienResolvedVisualStyle
    ) {
        if (bounds.width <= 0 || bounds.height <= 0 || style.opacity <= 0.001f) return
        val x = bounds.x.toFloat()
        val y = bounds.y.toFloat()
        val w = bounds.width.toFloat()
        val h = bounds.height.toFloat()
        val radii = resolveCornerRadii(w, h, style)
        val r = radii[0]

        ctx.save()
        ctx.setGlobalAlpha(style.opacity.coerceIn(0f, 1f))

        // 1. Focus Ring (`0 0 0 0.25rem rgba(13, 110, 253, 0.25)`)
        val focusColor = style.focusRingColor
        if (focusColor != null && style.focusRingSpreadPx > 0f) {
            val spread = style.focusRingSpreadPx
            ctx.setFillColor(focusColor)
            fillCornerRoundedRect(
                ctx,
                x - spread,
                y - spread,
                w + spread * 2f,
                h + spread * 2f,
                radii[0] + spread,
                radii[1] + spread,
                radii[2] + spread,
                radii[3] + spread
            )
        }

        // 2. Outer Box Shadow (`shadow-sm`, `shadow`, `shadow-lg`, or custom CSS `box-shadow`)
        val shadowList = style.boxShadowList
        if (shadowList != null && !shadowList.isNone && shadowList.shadows.isNotEmpty()) {
            paintTypedBoxShadows(ctx, x, y, w, h, radii, shadowList, style.fontSizePx, insetOnly = false)
        } else if (!style.boxShadowCss.isNullOrBlank() && !style.boxShadowCss.equals("none", ignoreCase = true)) {
            paintSoftBoxShadow(ctx, x, y, w, h, r, style.boxShadowCss)
        }

        // 3. Background Fill/Gradients/Images, Inset Shadows & Borders (optionally alpha-masked via maskImageBuffer)
        val maskBuf = style.maskImageBuffer
        if (maskBuf != null && maskBuf.width > 0 && maskBuf.height > 0 &&
            bounds.width in 1..4096 && bounds.height in 1..4096
        ) {
            val offBuf = com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuImageBuffer(
                bounds.width,
                bounds.height
            )
            val offCtx = com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuContext2DBackend(offBuf)
            paintBoxSurfaceContents(offCtx, 0f, 0f, w, h, radii, r, style, shadowList)
            applyAlphaMaskToBuffer(offBuf, maskBuf)
            ctx.drawImage(offBuf, x, y, w, h)
        } else {
            paintBoxSurfaceContents(ctx, x, y, w, h, radii, r, style, shadowList)
        }

        // 5. CSS Outline (outside border box)
        if (style.outlineWidthPx > 0f && !style.outlineStyle.equals("none", ignoreCase = true) && style.outlineColor.a > 0) {
            val ow = style.outlineWidthPx
            val oo = style.outlineOffsetPx + ow * 0.5f
            ctx.save()
            ctx.setStrokeColor(style.outlineColor)
            ctx.setLineWidth(ow)
            applyBorderDashStyle(ctx, style.outlineStyle, ow)
            strokeCornerRoundedRect(
                ctx,
                x - oo,
                y - oo,
                w + oo * 2f,
                h + oo * 2f,
                (radii[0] + oo).coerceAtLeast(0f),
                (radii[1] + oo).coerceAtLeast(0f),
                (radii[2] + oo).coerceAtLeast(0f),
                (radii[3] + oo).coerceAtLeast(0f)
            )
            ctx.restore()
        }

        ctx.restore()
    }

    private fun paintBoxSurfaceContents(
        ctx: ImageBuffer2DContext,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        radii: FloatArray,
        r: Float,
        style: AlienResolvedVisualStyle,
        shadowList: CssShadowList?
    ) {
        if (style.backgroundColor.a > 0) {
            ctx.setFillColor(style.backgroundColor)
            fillCornerRoundedRect(ctx, x, y, w, h, radii[0], radii[1], radii[2], radii[3])
        }

        val bgLayers = style.backgroundImage?.layers?.takeIf { it.isNotEmpty() }
        val primaryGradient = style.backgroundGradient ?: style.backgroundImage?.gradient
        val extraGradients = style.extraBackgroundGradients
        val primaryAlreadyInExtra = primaryGradient != null &&
            extraGradients.isNotEmpty() &&
            extraGradients.first() == primaryGradient

        // Paint extraBackgroundGradients in W3C CSS back-to-front order (last item first -> index 0 on top)
        if (extraGradients.isNotEmpty()) {
            for (grad in extraGradients.asReversed()) {
                paintMultiStopGradient(ctx, x, y, w, h, radii, grad, style.backgroundColor)
            }
        }

        if (bgLayers != null) {
            for (layer in bgLayers.asReversed()) {
                paintSingleBackgroundLayer(ctx, x, y, w, h, radii, layer, style)
            }
        } else {
            if (primaryGradient != null && !primaryAlreadyInExtra) {
                paintMultiStopGradient(ctx, x, y, w, h, radii, primaryGradient, style.backgroundColor)
            }
            val directBuf = style.backgroundImage?.resolveImageBuffer()
            if (directBuf != null) {
                paintResolvedImageBufferBackground(ctx, x, y, w, h, radii, directBuf, style)
            } else if (!style.backgroundImageUrl.isNullOrBlank()) {
                paintBackgroundImage(ctx, x, y, w, h, r, style)
            }
        }

        // Inset Box Shadows (inside background, behind border)
        if (shadowList != null && !shadowList.isNone && shadowList.shadows.any { it.inset }) {
            paintTypedBoxShadows(ctx, x, y, w, h, radii, shadowList, style.fontSizePx, insetOnly = true)
        }

        // Borders (uniform rounded rect OR per-side widths/colors/styles)
        paintBorders(ctx, x, y, w, h, radii, style)
    }

    private fun applyAlphaMaskToBuffer(
        target: com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuImageBuffer,
        mask: ImageBuffer
    ) {
        val w = target.width
        val h = target.height
        val mw = mask.width
        val mh = mask.height
        if (w <= 0 || h <= 0 || mw <= 0 || mh <= 0) return
        val dstBytes = target.directRgbaBytes()
        val rgbaMask = mask.asRgba8888()
        val maskBytes = rgbaMask.bytes

        var hasVaryingAlpha = false
        var aIdx = 3
        while (aIdx < maskBytes.size) {
            if ((maskBytes[aIdx].toInt() and 0xFF) < 255) {
                hasVaryingAlpha = true
                break
            }
            aIdx += 4
        }

        if (mw == w && mh == h) {
            val totalPixels = w * h
            for (i in 0 until totalPixels) {
                val off = i shl 2
                val srcA = dstBytes[off + 3].toInt() and 0xFF
                if (srcA == 0) continue
                val maskA = if (hasVaryingAlpha) {
                    maskBytes[off + 3].toInt() and 0xFF
                } else {
                    val mr = maskBytes[off].toInt() and 0xFF
                    val mg = maskBytes[off + 1].toInt() and 0xFF
                    val mb = maskBytes[off + 2].toInt() and 0xFF
                    (mr * 77 + mg * 150 + mb * 29 + 128) shr 8
                }
                val newA = (srcA * maskA + 127) / 255
                dstBytes[off + 3] = newA.toByte()
                if (newA == 0) {
                    dstBytes[off] = 0
                    dstBytes[off + 1] = 0
                    dstBytes[off + 2] = 0
                }
            }
            return
        }

        for (py in 0 until h) {
            val v = ((py + 0.5f) / h.toFloat()) * mh.toFloat() - 0.5f
            val y0 = floor(v).toInt().coerceIn(0, mh - 1)
            val y1 = (y0 + 1).coerceIn(0, mh - 1)
            val fy = if (y0 == y1) 0f else (v - y0).coerceIn(0f, 1f)
            val rowOff = py * w
            for (px in 0 until w) {
                val dstOff = (rowOff + px) shl 2
                val srcA = dstBytes[dstOff + 3].toInt() and 0xFF
                if (srcA == 0) continue

                val u = ((px + 0.5f) / w.toFloat()) * mw.toFloat() - 0.5f
                val x0 = floor(u).toInt().coerceIn(0, mw - 1)
                val x1 = (x0 + 1).coerceIn(0, mw - 1)
                val fx = if (x0 == x1) 0f else (u - x0).coerceIn(0f, 1f)

                fun sampleMaskValue(mx: Int, my: Int): Int {
                    val mOff = (my * mw + mx) shl 2
                    return if (hasVaryingAlpha) {
                        maskBytes[mOff + 3].toInt() and 0xFF
                    } else {
                        val mr = maskBytes[mOff].toInt() and 0xFF
                        val mg = maskBytes[mOff + 1].toInt() and 0xFF
                        val mb = maskBytes[mOff + 2].toInt() and 0xFF
                        (mr * 77 + mg * 150 + mb * 29 + 128) shr 8
                    }
                }

                val m00 = sampleMaskValue(x0, y0)
                val m10 = sampleMaskValue(x1, y0)
                val m01 = sampleMaskValue(x0, y1)
                val m11 = sampleMaskValue(x1, y1)
                val top = m00 + (m10 - m00) * fx
                val bot = m01 + (m11 - m01) * fx
                val maskA = (top + (bot - top) * fy).roundToInt().coerceIn(0, 255)
                val newA = (srcA * maskA + 127) / 255
                dstBytes[dstOff + 3] = newA.toByte()
                if (newA == 0) {
                    dstBytes[dstOff] = 0
                    dstBytes[dstOff + 1] = 0
                    dstBytes[dstOff + 2] = 0
                }
            }
        }
    }

    fun resolveCornerRadii(w: Float, h: Float, style: AlienResolvedVisualStyle): FloatArray {
        val halfMin = min(w, h) * 0.5f
        val cr = style.cornerRadii
        if (cr != null) {
            val ref = min(w, h)
            return floatArrayOf(
                min((cr.topLeft.resolvePx(ref, 16f, style.fontSizePx) ?: 0f).coerceAtLeast(0f), halfMin),
                min((cr.topRight.resolvePx(ref, 16f, style.fontSizePx) ?: 0f).coerceAtLeast(0f), halfMin),
                min((cr.bottomRight.resolvePx(ref, 16f, style.fontSizePx) ?: 0f).coerceAtLeast(0f), halfMin),
                min((cr.bottomLeft.resolvePx(ref, 16f, style.fontSizePx) ?: 0f).coerceAtLeast(0f), halfMin)
            )
        }
        val base = when {
            style.borderRadiusPercent != null -> (style.borderRadiusPercent / 100f) * min(w, h)
            style.borderRadiusPx > 0f -> style.borderRadiusPx
            else -> 0f
        }
        val clamped = min(base.coerceAtLeast(0f), halfMin)
        return floatArrayOf(clamped, clamped, clamped, clamped)
    }

    private fun beginCornerRoundedPath(
        ctx: ImageBuffer2DContext,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        radii: FloatArray
    ) {
        ctx.beginPath()
        if (radii[0] == radii[1] && radii[1] == radii[2] && radii[2] == radii[3]) {
            if (radii[0] <= 0.5f) {
                ctx.rect(x, y, w, h)
            } else {
                ctx.roundRect(x, y, w, h, radii[0])
            }
        } else {
            ctx.roundRect(x, y, w, h, radii[0], radii[1], radii[2], radii[3])
        }
    }

    private fun applyBorderDashStyle(ctx: ImageBuffer2DContext, styleName: String, widthPx: Float) {
        when (styleName.lowercase()) {
            "dashed" -> ctx.setLineDash(floatArrayOf(max(4f, widthPx * 3f), max(3f, widthPx * 2f)))
            "dotted" -> ctx.setLineDash(floatArrayOf(max(1.5f, widthPx), max(2f, widthPx * 1.5f)))
            else -> ctx.setLineDash(FloatArray(0))
        }
    }

    private fun paintBorders(
        ctx: ImageBuffer2DContext,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        radii: FloatArray,
        style: AlienResolvedVisualStyle
    ) {
        val bt = if (style.borderTopStyle.equals("none", ignoreCase = true) || style.borderTopColor.a == 0) 0f else style.borderTopWidthPx
        val br = if (style.borderRightStyle.equals("none", ignoreCase = true) || style.borderRightColor.a == 0) 0f else style.borderRightWidthPx
        val bb = if (style.borderBottomStyle.equals("none", ignoreCase = true) || style.borderBottomColor.a == 0) 0f else style.borderBottomWidthPx
        val bl = if (style.borderLeftStyle.equals("none", ignoreCase = true) || style.borderLeftColor.a == 0) 0f else style.borderLeftWidthPx
        if (bt <= 0f && br <= 0f && bb <= 0f && bl <= 0f) return

        val uniform = bt == br && br == bb && bb == bl &&
            style.borderTopColor == style.borderRightColor &&
            style.borderRightColor == style.borderBottomColor &&
            style.borderBottomColor == style.borderLeftColor &&
            style.borderTopStyle.equals(style.borderRightStyle, ignoreCase = true) &&
            style.borderRightStyle.equals(style.borderBottomStyle, ignoreCase = true) &&
            style.borderBottomStyle.equals(style.borderLeftStyle, ignoreCase = true)

        if (uniform) {
            ctx.save()
            ctx.setStrokeColor(style.borderTopColor)
            ctx.setLineWidth(bt)
            applyBorderDashStyle(ctx, style.borderTopStyle, bt)
            strokeCornerRoundedRect(ctx, x, y, w, h, radii[0], radii[1], radii[2], radii[3])
            ctx.restore()
            return
        }

        val hasRoundedCorners = radii.any { it > 0.5f }
        if (hasRoundedCorners) {
            paintRoundedPartialBorders(ctx, x, y, w, h, radii, bt, br, bb, bl, style)
            return
        }

        if (bt > 0f) {
            ctx.save()
            ctx.setStrokeColor(style.borderTopColor)
            ctx.setLineWidth(bt)
            applyBorderDashStyle(ctx, style.borderTopStyle, bt)
            ctx.beginPath()
            ctx.moveTo(x, y + bt * 0.5f)
            ctx.lineTo(x + w, y + bt * 0.5f)
            ctx.stroke()
            ctx.restore()
        }
        if (br > 0f) {
            ctx.save()
            ctx.setStrokeColor(style.borderRightColor)
            ctx.setLineWidth(br)
            applyBorderDashStyle(ctx, style.borderRightStyle, br)
            ctx.beginPath()
            ctx.moveTo(x + w - br * 0.5f, y)
            ctx.lineTo(x + w - br * 0.5f, y + h)
            ctx.stroke()
            ctx.restore()
        }
        if (bb > 0f) {
            ctx.save()
            ctx.setStrokeColor(style.borderBottomColor)
            ctx.setLineWidth(bb)
            applyBorderDashStyle(ctx, style.borderBottomStyle, bb)
            ctx.beginPath()
            ctx.moveTo(x, y + h - bb * 0.5f)
            ctx.lineTo(x + w, y + h - bb * 0.5f)
            ctx.stroke()
            ctx.restore()
        }
        if (bl > 0f) {
            ctx.save()
            ctx.setStrokeColor(style.borderLeftColor)
            ctx.setLineWidth(bl)
            applyBorderDashStyle(ctx, style.borderLeftStyle, bl)
            ctx.beginPath()
            ctx.moveTo(x + bl * 0.5f, y)
            ctx.lineTo(x + bl * 0.5f, y + h)
            ctx.stroke()
            ctx.restore()
        }
    }

    private data class PartialBorderSide(
        val width: Float,
        val color: RgbaColor,
        val borderStyle: String,
        val rStart: Float,
        val cxStart: Float,
        val cyStart: Float,
        val startMidAngle: Float,
        val sideStartAngle: Float,
        val startLineX: Float,
        val startLineY: Float,
        val rEnd: Float,
        val cxEnd: Float,
        val cyEnd: Float,
        val sideEndAngle: Float,
        val endMidAngle: Float,
        val nextSideStartAngle: Float,
        val endLineX: Float,
        val endLineY: Float
    )

    private fun paintRoundedPartialBorders(
        ctx: ImageBuffer2DContext,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        radii: FloatArray,
        bt: Float,
        br: Float,
        bb: Float,
        bl: Float,
        style: AlienResolvedVisualStyle
    ) {
        val pi = PI.toFloat()
        val rTL = radii[0]
        val rTR = radii[1]
        val rBR = radii[2]
        val rBL = radii[3]

        val sides = listOf(
            // Top
            PartialBorderSide(
                width = bt, color = style.borderTopColor, borderStyle = style.borderTopStyle,
                rStart = rTL, cxStart = x + rTL, cyStart = y + rTL,
                startMidAngle = 1.25f * pi, sideStartAngle = 1.5f * pi,
                startLineX = if (rTL > 0.5f) x + rTL else if (bl > 0f) x + bl * 0.5f else x,
                startLineY = y + bt * 0.5f,
                rEnd = rTR, cxEnd = x + w - rTR, cyEnd = y + rTR,
                sideEndAngle = -0.5f * pi, endMidAngle = -0.25f * pi, nextSideStartAngle = 0f,
                endLineX = if (rTR > 0.5f) x + w - rTR else if (br > 0f) x + w - br * 0.5f else x + w,
                endLineY = y + bt * 0.5f
            ),
            // Right
            PartialBorderSide(
                width = br, color = style.borderRightColor, borderStyle = style.borderRightStyle,
                rStart = rTR, cxStart = x + w - rTR, cyStart = y + rTR,
                startMidAngle = -0.25f * pi, sideStartAngle = 0f,
                startLineX = x + w - br * 0.5f,
                startLineY = if (rTR > 0.5f) y + rTR else if (bt > 0f) y + bt * 0.5f else y,
                rEnd = rBR, cxEnd = x + w - rBR, cyEnd = y + h - rBR,
                sideEndAngle = 0f, endMidAngle = 0.25f * pi, nextSideStartAngle = 0.5f * pi,
                endLineX = x + w - br * 0.5f,
                endLineY = if (rBR > 0.5f) y + h - rBR else if (bb > 0f) y + h - bb * 0.5f else y + h
            ),
            // Bottom
            PartialBorderSide(
                width = bb, color = style.borderBottomColor, borderStyle = style.borderBottomStyle,
                rStart = rBR, cxStart = x + w - rBR, cyStart = y + h - rBR,
                startMidAngle = 0.25f * pi, sideStartAngle = 0.5f * pi,
                startLineX = if (rBR > 0.5f) x + w - rBR else if (br > 0f) x + w - br * 0.5f else x + w,
                startLineY = y + h - bb * 0.5f,
                rEnd = rBL, cxEnd = x + rBL, cyEnd = y + h - rBL,
                sideEndAngle = 0.5f * pi, endMidAngle = 0.75f * pi, nextSideStartAngle = pi,
                endLineX = if (rBL > 0.5f) x + rBL else if (bl > 0f) x + bl * 0.5f else x,
                endLineY = y + h - bb * 0.5f
            ),
            // Left
            PartialBorderSide(
                width = bl, color = style.borderLeftColor, borderStyle = style.borderLeftStyle,
                rStart = rBL, cxStart = x + rBL, cyStart = y + h - rBL,
                startMidAngle = 0.75f * pi, sideStartAngle = pi,
                startLineX = x + bl * 0.5f,
                startLineY = if (rBL > 0.5f) y + h - rBL else if (bb > 0f) y + h - bb * 0.5f else y + h,
                rEnd = rTL, cxEnd = x + rTL, cyEnd = y + rTL,
                sideEndAngle = pi, endMidAngle = 1.25f * pi, nextSideStartAngle = 1.5f * pi,
                endLineX = x + bl * 0.5f,
                endLineY = if (rTL > 0.5f) y + rTL else if (bt > 0f) y + bt * 0.5f else y
            )
        )

        val presentSides = sides.filter { it.width > 0f }
        if (presentSides.isEmpty()) return
        val first = presentSides.first()
        val presentUniform = presentSides.all {
            it.width == first.width &&
                it.color == first.color &&
                it.borderStyle.equals(first.borderStyle, ignoreCase = true)
        }

        if (presentUniform && presentSides.size < 4) {
            val hw = first.width * 0.5f
            val startIdx = (0 until 4).firstOrNull { idx ->
                sides[idx].width > 0f && sides[(idx + 3) % 4].width <= 0f
            } ?: 0
            ctx.save()
            ctx.setStrokeColor(first.color)
            ctx.setLineWidth(first.width)
            applyBorderDashStyle(ctx, first.borderStyle, first.width)
            ctx.beginPath()
            var penActive = false
            for (step in 0 until 4) {
                val idx = (startIdx + step) % 4
                val s = sides[idx]
                if (s.width <= 0f) {
                    penActive = false
                    continue
                }
                val nextPresent = sides[(idx + 1) % 4].width > 0f
                if (!penActive) {
                    if (s.rStart > 0.5f) {
                        val rx = (s.rStart - hw).coerceAtLeast(0.5f)
                        ctx.moveTo(s.cxStart + rx * cos(s.startMidAngle), s.cyStart + rx * sin(s.startMidAngle))
                        ctx.arc(s.cxStart, s.cyStart, rx, s.startMidAngle, s.sideStartAngle, false)
                    } else {
                        ctx.moveTo(s.startLineX, s.startLineY)
                    }
                }
                if (s.rEnd > 0.5f) {
                    val rxEnd = (s.rEnd - hw).coerceAtLeast(0.5f)
                    ctx.lineTo(s.cxEnd + rxEnd * cos(s.sideEndAngle), s.cyEnd + rxEnd * sin(s.sideEndAngle))
                    val targetAngle = if (nextPresent) s.nextSideStartAngle else s.endMidAngle
                    ctx.arc(s.cxEnd, s.cyEnd, rxEnd, s.sideEndAngle, targetAngle, false)
                } else {
                    ctx.lineTo(s.endLineX, s.endLineY)
                }
                penActive = true
            }
            ctx.stroke()
            ctx.restore()
            return
        }

        for (s in presentSides) {
            val hw = s.width * 0.5f
            ctx.save()
            ctx.setStrokeColor(s.color)
            ctx.setLineWidth(s.width)
            applyBorderDashStyle(ctx, s.borderStyle, s.width)
            ctx.beginPath()
            if (s.rStart > 0.5f) {
                val rxStart = (s.rStart - hw).coerceAtLeast(0.5f)
                ctx.moveTo(s.cxStart + rxStart * cos(s.startMidAngle), s.cyStart + rxStart * sin(s.startMidAngle))
                ctx.arc(s.cxStart, s.cyStart, rxStart, s.startMidAngle, s.sideStartAngle, false)
            } else {
                ctx.moveTo(s.startLineX, s.startLineY)
            }
            if (s.rEnd > 0.5f) {
                val rxEnd = (s.rEnd - hw).coerceAtLeast(0.5f)
                ctx.lineTo(s.cxEnd + rxEnd * cos(s.sideEndAngle), s.cyEnd + rxEnd * sin(s.sideEndAngle))
                ctx.arc(s.cxEnd, s.cyEnd, rxEnd, s.sideEndAngle, s.endMidAngle, false)
            } else {
                ctx.lineTo(s.endLineX, s.endLineY)
            }
            ctx.stroke()
            ctx.restore()
        }
    }

    /**
     * Fast helper for widget `customPaint` callbacks and extension widgets (`Svg`, `Canvas2D`,
     * `Canvas3D`, `VideoPlayer`) to blit an [com.nexustools.genericui.image.ImageBuffer] inside [bounds]
     * respecting CSS [ObjectFit] (`CONTAIN`, `COVER`, `FILL`, `NONE`, `SCALE_DOWN`) and `borderRadius`.
     */
    fun paintImageBuffer(
        ctx: ImageBuffer2DContext,
        bounds: Rect,
        buffer: com.nexustools.genericui.image.ImageBuffer,
        objectFit: com.nexustools.genericui.enums.ui.ObjectFit = com.nexustools.genericui.enums.ui.ObjectFit.FILL,
        style: AlienResolvedVisualStyle? = null
    ) {
        if (bounds.width <= 0 || bounds.height <= 0 || buffer.width <= 0 || buffer.height <= 0) return
        val bw = bounds.width.toFloat()
        val bh = bounds.height.toFloat()
        val iw = buffer.width.toFloat()
        val ih = buffer.height.toFloat()
        val radii = if (style != null) resolveCornerRadii(bw, bh, style) else floatArrayOf(0f, 0f, 0f, 0f)
        val hasRoundedClip = radii.any { it > 0.5f }

        val targetCtx: ImageBuffer2DContext
        val drawOriginX: Float
        val drawOriginY: Float
        val scratchBuf: com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuImageBuffer?
        if (hasRoundedClip) {
            scratchBuf = com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuImageBuffer(bounds.width, bounds.height)
            targetCtx = com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuContext2DBackend(scratchBuf)
            drawOriginX = 0f
            drawOriginY = 0f
        } else {
            scratchBuf = null
            targetCtx = ctx
            drawOriginX = bounds.x.toFloat()
            drawOriginY = bounds.y.toFloat()
            ctx.save()
        }

        when (objectFit) {
            com.nexustools.genericui.enums.ui.ObjectFit.FILL ->
                targetCtx.drawImage(buffer, drawOriginX, drawOriginY, bw, bh)
            com.nexustools.genericui.enums.ui.ObjectFit.CONTAIN -> {
                val scale = min(bw / iw, bh / ih)
                val dw = iw * scale
                val dh = ih * scale
                val dx = drawOriginX + (bw - dw) * 0.5f
                val dy = drawOriginY + (bh - dh) * 0.5f
                targetCtx.drawImage(buffer, dx, dy, dw, dh)
            }
            com.nexustools.genericui.enums.ui.ObjectFit.COVER -> {
                val scale = max(bw / iw, bh / ih)
                val dw = iw * scale
                val dh = ih * scale
                val dx = drawOriginX + (bw - dw) * 0.5f
                val dy = drawOriginY + (bh - dh) * 0.5f
                if (!hasRoundedClip) {
                    targetCtx.beginPath()
                    targetCtx.rect(drawOriginX, drawOriginY, bw, bh)
                    targetCtx.clip()
                }
                targetCtx.drawImage(buffer, dx, dy, dw, dh)
            }
            com.nexustools.genericui.enums.ui.ObjectFit.NONE -> {
                val dx = drawOriginX + (bw - iw) * 0.5f
                val dy = drawOriginY + (bh - ih) * 0.5f
                if (!hasRoundedClip) {
                    targetCtx.beginPath()
                    targetCtx.rect(drawOriginX, drawOriginY, bw, bh)
                    targetCtx.clip()
                }
                targetCtx.drawImage(buffer, dx, dy, iw, ih)
            }
            com.nexustools.genericui.enums.ui.ObjectFit.SCALE_DOWN -> {
                val scale = min(1f, min(bw / iw, bh / ih))
                val dw = iw * scale
                val dh = ih * scale
                val dx = drawOriginX + (bw - dw) * 0.5f
                val dy = drawOriginY + (bh - dh) * 0.5f
                targetCtx.drawImage(buffer, dx, dy, dw, dh)
            }
        }

        if (scratchBuf != null) {
            applyRoundedCornerAlphaMask(scratchBuf, bounds.width, bounds.height, radii)
            ctx.drawImage(scratchBuf, bounds.x.toFloat(), bounds.y.toFloat(), bw, bh)
        } else {
            ctx.restore()
        }
    }

    private fun applyRoundedCornerAlphaMask(
        buf: com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuImageBuffer,
        w: Int,
        h: Int,
        radii: FloatArray
    ) {
        val pixels = buf.directRgbaBytes() ?: return
        val rTL = radii[0]
        val rTR = radii[1]
        val rBR = radii[2]
        val rBL = radii[3]
        for (py in 0 until h) {
            val cy = py + 0.5f
            val rowOffset = py * w * 4
            for (px in 0 until w) {
                val cx = px + 0.5f
                val outside = when {
                    rTL > 0f && cx < rTL && cy < rTL -> {
                        val dx = rTL - cx; val dy = rTL - cy; dx * dx + dy * dy > rTL * rTL
                    }
                    rTR > 0f && cx > w - rTR && cy < rTR -> {
                        val dx = cx - (w - rTR); val dy = rTR - cy; dx * dx + dy * dy > rTR * rTR
                    }
                    rBR > 0f && cx > w - rBR && cy > h - rBR -> {
                        val dx = cx - (w - rBR); val dy = cy - (h - rBR); dx * dx + dy * dy > rBR * rBR
                    }
                    rBL > 0f && cx < rBL && cy > h - rBL -> {
                        val dx = rBL - cx; val dy = cy - (h - rBL); dx * dx + dy * dy > rBL * rBL
                    }
                    else -> false
                }
                if (outside) {
                    val idx = rowOffset + px * 4
                    pixels[idx] = 0
                    pixels[idx + 1] = 0
                    pixels[idx + 2] = 0
                    pixels[idx + 3] = 0
                }
            }
        }
    }

    fun paintListMarker(
        ctx: ImageBuffer2DContext,
        bounds: Rect,
        style: AlienResolvedVisualStyle,
        itemIndex: Int
    ) {
        val listType = style.listStyleType.lowercase()
        if (listType == "none" || bounds.height <= 0) return
        ctx.save()
        ctx.setGlobalAlpha(style.opacity.coerceIn(0f, 1f))
        ctx.setFillColor(style.textColor)
        ctx.setStrokeColor(style.textColor)
        val centerY = bounds.y + style.padding.top + style.fontSizePx * 0.55f
        val markerX = bounds.x - max(10f, style.fontSizePx * 0.85f)
        when (listType) {
            "disc" -> {
                ctx.beginPath()
                ctx.arc(markerX, centerY, max(2f, style.fontSizePx * 0.16f), 0f, 6.2831855f)
                ctx.fill()
            }
            "circle" -> {
                ctx.setLineWidth(1.2f)
                ctx.beginPath()
                ctx.arc(markerX, centerY, max(2f, style.fontSizePx * 0.16f), 0f, 6.2831855f)
                ctx.stroke()
            }
            "square" -> {
                val sz = max(4f, style.fontSizePx * 0.28f)
                ctx.fillRect(markerX - sz * 0.5f, centerY - sz * 0.5f, sz, sz)
            }
            else -> {
                val label = when (listType) {
                    "lower-alpha", "lower-latin" -> "${('a' + ((itemIndex - 1).coerceAtLeast(0) % 26))}."
                    "upper-alpha", "upper-latin" -> "${('A' + ((itemIndex - 1).coerceAtLeast(0) % 26))}."
                    else -> "${itemIndex.coerceAtLeast(1)}."
                }
                ctx.setFont(style.fontFamily, style.fontSizePx, style.fontWeight, style.italic)
                val w = ctx.measureTextWidth(label)
                ctx.fillText(label, bounds.x - w - 6f, bounds.y + style.padding.top + style.fontSizePx * 0.88f)
            }
        }
        ctx.restore()
    }

    fun paintPseudoElementBox(
        ctx: ImageBuffer2DContext,
        hostBounds: Rect,
        pseudoStyle: AlienResolvedVisualStyle,
        isAfter: Boolean
    ) {
        val rawContent = pseudoStyle.content ?: return
        val w = AlienCssStyleResolver.parseLengthPx(
            pseudoStyle.widthCss,
            pseudoStyle.fontSizePx,
            hostBounds.width.toFloat(),
            pseudoStyle.viewportWidthPx,
            pseudoStyle.viewportHeightPx
        )?.roundToInt() ?: if (rawContent.isNotEmpty()) {
            (rawContent.length * pseudoStyle.fontSizePx * 0.6f).roundToInt() + pseudoStyle.padding.left + pseudoStyle.padding.right
        } else 0
        val h = AlienCssStyleResolver.parseLengthPx(
            pseudoStyle.heightCss,
            pseudoStyle.fontSizePx,
            hostBounds.height.toFloat(),
            pseudoStyle.viewportWidthPx,
            pseudoStyle.viewportHeightPx
        )?.roundToInt() ?: if (rawContent.isNotEmpty()) {
            (pseudoStyle.fontSizePx * 1.25f).roundToInt() + pseudoStyle.padding.top + pseudoStyle.padding.bottom
        } else 0
        if (w <= 0 && h <= 0 && rawContent.isEmpty()) return

        val bw = w.coerceAtLeast(1)
        val bh = h.coerceAtLeast(1)
        val bx = if (pseudoStyle.position == "absolute") {
            val l = AlienCssStyleResolver.parseLengthPx(pseudoStyle.leftCss, pseudoStyle.fontSizePx, hostBounds.width.toFloat())
            val r = AlienCssStyleResolver.parseLengthPx(pseudoStyle.rightCss, pseudoStyle.fontSizePx, hostBounds.width.toFloat())
            when {
                l != null -> hostBounds.x + l.roundToInt()
                r != null -> hostBounds.right - r.roundToInt() - bw
                isAfter -> hostBounds.right - bw
                else -> hostBounds.x
            }
        } else {
            if (isAfter) (hostBounds.right - bw - pseudoStyle.margin.right).coerceAtLeast(hostBounds.x)
            else hostBounds.x + pseudoStyle.margin.left
        }
        val by = if (pseudoStyle.position == "absolute") {
            val t = AlienCssStyleResolver.parseLengthPx(pseudoStyle.topCss, pseudoStyle.fontSizePx, hostBounds.height.toFloat())
            val b = AlienCssStyleResolver.parseLengthPx(pseudoStyle.bottomCss, pseudoStyle.fontSizePx, hostBounds.height.toFloat())
            when {
                t != null -> hostBounds.y + t.roundToInt()
                b != null -> hostBounds.bottom - b.roundToInt() - bh
                else -> hostBounds.y + ((hostBounds.height - bh) / 2).coerceAtLeast(0)
            }
        } else {
            hostBounds.y + ((hostBounds.height - bh) / 2).coerceAtLeast(0)
        }
        val pseudoRect = Rect(bx, by, bw, bh)
        paintBoxSurface(ctx, pseudoRect, pseudoStyle)
        if (rawContent.isNotEmpty()) {
            paintText(
                ctx = ctx,
                text = rawContent,
                contentBounds = Rect(
                    bx + pseudoStyle.padding.left,
                    by + pseudoStyle.padding.top,
                    (bw - pseudoStyle.padding.left - pseudoStyle.padding.right).coerceAtLeast(1),
                    (bh - pseudoStyle.padding.top - pseudoStyle.padding.bottom).coerceAtLeast(1)
                ),
                style = pseudoStyle,
                verticalCenter = true
            )
        }
    }

    private fun resolveBackgroundImage(url: String): ImageBuffer? {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty()) return null
        imageCacheLock.withLock {
            backgroundImages[cleanUrl]?.let { return it }
            if (cleanUrl in loadingUrls) return null
            loadingUrls.add(cleanUrl)
        }

        return try {
            val loaded = try {
                ImageCacheManager.loadCachedOrFetch(cleanUrl)
                    ?: cleanUrl.substringBefore('?').substringBefore('#').takeIf { it != cleanUrl }?.let { stripped ->
                        ImageCacheManager.loadCachedOrFetch(stripped)
                    }
            } catch (err: Exception) {
                if (err is CancellationException) throw err
                null
            }
            if (loaded != null && loaded.width > 0 && loaded.height > 0) {
                val rgba = loaded.asRgba8888()
                imageCacheLock.withLock {
                    backgroundImages[cleanUrl] = rgba
                }
                rgba
            } else {
                null
            }
        } finally {
            imageCacheLock.withLock {
                loadingUrls.remove(cleanUrl)
            }
        }
    }

    private fun paintBackgroundImage(
        ctx: ImageBuffer2DContext,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        radius: Float,
        style: AlienResolvedVisualStyle
    ) {
        val url = style.backgroundImageUrl?.trim() ?: return
        val img = resolveBackgroundImage(url) ?: return
        if (img.width <= 0 || img.height <= 0 || w <= 0f || h <= 0f) return

        val imgW = img.width.toFloat()
        val imgH = img.height.toFloat()
        val sizeMode = style.backgroundSize.trim().lowercase()
        val (tileW, tileH) = when {
            sizeMode == "cover" -> {
                val scale = max(w / imgW, h / imgH)
                (imgW * scale).coerceAtLeast(1f) to (imgH * scale).coerceAtLeast(1f)
            }
            sizeMode == "contain" -> {
                val scale = min(w / imgW, h / imgH)
                (imgW * scale).coerceAtLeast(1f) to (imgH * scale).coerceAtLeast(1f)
            }
            sizeMode == "100% 100%" || sizeMode == "100%" || sizeMode == "fill" -> {
                w.coerceAtLeast(1f) to h.coerceAtLeast(1f)
            }
            else -> {
                val parts = sizeMode.split(Regex("\\s+")).filter { it.isNotEmpty() }
                val pw = parts.getOrNull(0)?.let { AlienCssStyleResolver.parseLengthPx(it, style.fontSizePx, w) }
                val ph = parts.getOrNull(1)?.let { AlienCssStyleResolver.parseLengthPx(it, style.fontSizePx, h) }
                val resolvedW = pw ?: imgW
                val resolvedH = ph ?: if (pw != null && imgW > 0f) (pw / imgW) * imgH else imgH
                resolvedW.coerceAtLeast(1f) to resolvedH.coerceAtLeast(1f)
            }
        }

        val posTokens = style.backgroundPosition.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val drawX = when {
            "left" in posTokens || posTokens.firstOrNull() == "0" || posTokens.firstOrNull() == "0%" -> x
            "right" in posTokens || posTokens.firstOrNull() == "100%" -> x + (w - tileW)
            else -> x + (w - tileW) * 0.5f
        }
        val drawY = when {
            "top" in posTokens || posTokens.lastOrNull() == "0" || posTokens.lastOrNull() == "0%" -> y
            "bottom" in posTokens || posTokens.lastOrNull() == "100%" -> y + (h - tileH)
            else -> y + (h - tileH) * 0.5f
        }

        val repeatMode = style.backgroundRepeat.trim().lowercase()

        ctx.save()
        ctx.beginPath()
        if (radius > 0.5f) {
            ctx.roundRect(x, y, w, h, radius)
        } else {
            ctx.rect(x, y, w, h)
        }
        ctx.clip()

        when (repeatMode) {
            "no-repeat" -> {
                ctx.drawImage(img, drawX, drawY, tileW, tileH)
            }
            "repeat-x" -> {
                var cx = drawX
                while (cx > x) cx -= tileW
                while (cx < x + w) {
                    ctx.drawImage(img, cx, drawY, tileW, tileH)
                    cx += tileW
                }
            }
            "repeat-y" -> {
                var cy = drawY
                while (cy > y) cy -= tileH
                while (cy < y + h) {
                    ctx.drawImage(img, drawX, cy, tileW, tileH)
                    cy += tileH
                }
            }
            else -> {
                var startX = drawX
                while (startX > x) startX -= tileW
                var startY = drawY
                while (startY > y) startY -= tileH
                var cy = startY
                while (cy < y + h) {
                    var cx = startX
                    while (cx < x + w) {
                        ctx.drawImage(img, cx, cy, tileW, tileH)
                        cx += tileW
                    }
                    cy += tileH
                }
            }
        }

        ctx.restore()
    }

    /**
     * Paints single-line or multi-line text inside [contentBounds] respecting alignment, text transform,
     * text shadow, word wrapping, and ellipsis truncation.
     */
    fun paintText(
        ctx: ImageBuffer2DContext,
        text: String,
        contentBounds: Rect,
        style: AlienResolvedVisualStyle,
        verticalCenter: Boolean = true,
        maxLines: Int? = null
    ) {
        if (text.isEmpty() || contentBounds.width <= 0 || contentBounds.height <= 0) return

        val transformed = when (style.textTransform) {
            "uppercase" -> text.uppercase()
            "lowercase" -> text.lowercase()
            "capitalize" -> text.split(' ').joinToString(" ") { word ->
                word.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            }
            else -> text
        }

        ctx.save()
        ctx.setGlobalAlpha(style.opacity.coerceIn(0f, 1f))
        ctx.setFont(style.fontFamily, style.fontSizePx, style.fontWeight, style.italic)
        ctx.letterSpacingPx = style.letterSpacingPx
        ctx.wordSpacingPx = style.wordSpacingPx
        ctx.setFillColor(style.textColor)

        // Apply CSS `text-shadow` if specified (e.g. `0 0 2px #000`)
        val typedTextShadow = style.textShadow
        val parsedShadow = if (typedTextShadow != null) {
            ParsedTextShadow(
                offsetX = typedTextShadow.offsetX.resolvePx(style.fontSizePx, 16f, style.fontSizePx) ?: 0f,
                offsetY = typedTextShadow.offsetY.resolvePx(style.fontSizePx, 16f, style.fontSizePx) ?: 0f,
                blurPx = (typedTextShadow.blurRadius.resolvePx(style.fontSizePx, 16f, style.fontSizePx) ?: 0f).coerceAtLeast(0f),
                color = typedTextShadow.color
            )
        } else {
            parseTextShadow(style.textShadowCss, style.fontSizePx)
        }
        if (parsedShadow != null) {
            ctx.setShadow(
                blur = parsedShadow.blurPx,
                color = parsedShadow.color,
                offsetX = parsedShadow.offsetX,
                offsetY = parsedShadow.offsetY
            )
        } else {
            ctx.clearShadow()
        }

        val fontMetrics = PlatformFontEngine.fontMetrics(
            fontFamily = style.fontFamily,
            fontSizePx = style.fontSizePx,
            fontWeight = style.fontWeight,
            fontStyle = if (style.italic) com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontStyle.ITALIC else com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontStyle.NORMAL
        )
        val effectiveMaxLines = maxLines ?: style.lineClamp
        val maxW = contentBounds.width.toFloat().coerceAtLeast(1f)
        val isSingleLine = effectiveMaxLines == 1 || style.whiteSpace.equals("nowrap", ignoreCase = true) ||
            style.whiteSpace.equals("pre", ignoreCase = true)
        val indentOffset = if (style.textAlign == "left" || style.textAlign == "start") style.textIndentPx else 0f

        if (isSingleLine && '\n' !in transformed) {
            val displayLine = if (style.textOverflow == "ellipsis" || style.lineClamp != null) {
                ellipsizeToWidth(ctx, transformed, (maxW - indentOffset).coerceAtLeast(1f))
            } else {
                transformed
            }
            val measuredW = ctx.measureTextWidth(displayLine)
            val drawX = when (style.textAlign) {
                "center" -> contentBounds.x + (contentBounds.width - measuredW) * 0.5f
                "right", "end" -> contentBounds.right - measuredW
                else -> contentBounds.x.toFloat() + indentOffset
            }
            val drawY = if (verticalCenter) {
                contentBounds.y + (contentBounds.height + fontMetrics.ascent - fontMetrics.descent) * 0.5f
            } else {
                val naturalLineH = max(fontMetrics.lineHeight, style.fontSizePx * 1.25f)
                val lineHeight = style.lineHeightPx?.coerceAtLeast(style.fontSizePx * 0.8f) ?: naturalLineH
                val halfLeading = (lineHeight - (fontMetrics.ascent + fontMetrics.descent)) * 0.5f
                contentBounds.y + halfLeading + fontMetrics.ascent
            }
            ctx.fillText(displayLine, drawX, drawY)
            paintTextDecorationLine(ctx, drawX, drawY, measuredW, style.fontSizePx, style.textDecoration)
        } else {
            val preserveWhitespace = style.whiteSpace.equals("pre", ignoreCase = true) ||
                style.whiteSpace.equals("pre-wrap", ignoreCase = true)
            val breakAll = style.wordBreak == CssWordBreak.BREAK_ALL || style.wordBreak == CssWordBreak.BREAK_WORD
            val wrapWidth = if (style.whiteSpace.equals("pre", ignoreCase = true)) Float.MAX_VALUE else maxW
            val allLines = wrapTextLines(ctx, transformed, wrapWidth, maxLines = null, preserveWhitespace = preserveWhitespace, breakWords = breakAll)
            val lines = if (effectiveMaxLines != null && effectiveMaxLines > 0 && allLines.size > effectiveMaxLines) {
                val truncated = allLines.take(effectiveMaxLines).toMutableList()
                if (style.textOverflow == "ellipsis" || style.lineClamp != null) {
                    val lastIdx = truncated.lastIndex
                    truncated[lastIdx] = ellipsizeToWidth(ctx, truncated[lastIdx].trimEnd() + "...", wrapWidth)
                }
                truncated
            } else {
                allLines
            }
            val naturalLineH = max(fontMetrics.lineHeight, style.fontSizePx * 1.25f)
            val lineHeight = style.lineHeightPx?.coerceAtLeast(style.fontSizePx * 0.8f) ?: naturalLineH
            val halfLeading = (lineHeight - (fontMetrics.ascent + fontMetrics.descent)) * 0.5f
            val totalBlockH = lines.size * lineHeight
            var cursorY = if (verticalCenter && totalBlockH < contentBounds.height) {
                contentBounds.y + (contentBounds.height - totalBlockH) * 0.5f + halfLeading + fontMetrics.ascent
            } else {
                contentBounds.y + halfLeading + fontMetrics.ascent
            }
            for ((lineIdx, line) in lines.withIndex()) {
                val measuredW = ctx.measureTextWidth(line)
                val firstIndent = if (lineIdx == 0) indentOffset else 0f
                val drawX = when (style.textAlign) {
                    "center" -> contentBounds.x + (contentBounds.width - measuredW) * 0.5f
                    "right", "end" -> contentBounds.right - measuredW
                    else -> contentBounds.x.toFloat() + firstIndent
                }
                ctx.fillText(line, drawX, cursorY)
                paintTextDecorationLine(ctx, drawX, cursorY, measuredW, style.fontSizePx, style.textDecoration)
                cursorY += lineHeight
            }
        }

        ctx.clearShadow()
        ctx.restore()
    }

    fun fillRoundedRect(
        ctx: ImageBuffer2DContext,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        radius: Float
    ) {
        if (radius <= 0.5f) {
            ctx.fillRect(x, y, w, h)
        } else {
            ctx.beginPath()
            ctx.roundRect(x, y, w, h, radius)
            ctx.fill()
        }
    }

    fun fillCornerRoundedRect(
        ctx: ImageBuffer2DContext,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        tl: Float,
        tr: Float,
        br: Float,
        bl: Float
    ) {
        if (tl == tr && tr == br && br == bl) {
            fillRoundedRect(ctx, x, y, w, h, tl)
        } else {
            ctx.beginPath()
            ctx.roundRect(x, y, w, h, tl, tr, br, bl)
            ctx.fill()
        }
    }

    fun strokeCornerRoundedRect(
        ctx: ImageBuffer2DContext,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        tl: Float,
        tr: Float,
        br: Float,
        bl: Float
    ) {
        if (tl == tr && tr == br && br == bl) {
            strokeRoundedRect(ctx, x, y, w, h, tl)
        } else {
            ctx.beginPath()
            ctx.roundRect(x, y, w, h, tl, tr, br, bl)
            ctx.stroke()
        }
    }

    fun strokeRoundedRect(
        ctx: ImageBuffer2DContext,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        radius: Float
    ) {
        if (radius <= 0.5f) {
            ctx.strokeRect(x, y, w, h)
        } else {
            ctx.beginPath()
            ctx.roundRect(x, y, w, h, radius)
            ctx.stroke()
        }
    }

    private fun paintTextDecorationLine(
        ctx: ImageBuffer2DContext,
        drawX: Float,
        baselineY: Float,
        width: Float,
        fontSizePx: Float,
        decoration: CssTextDecoration
    ) {
        if (decoration == CssTextDecoration.NONE || width <= 0f) return
        val lineY = when (decoration) {
            CssTextDecoration.UNDERLINE -> baselineY + 2f
            CssTextDecoration.LINE_THROUGH -> baselineY - fontSizePx * 0.3f
            CssTextDecoration.OVERLINE -> baselineY - fontSizePx * 0.85f
            CssTextDecoration.NONE -> return
        }
        ctx.fillRect(drawX, lineY, width, 1f)
    }

    private fun paintSingleBackgroundLayer(
        ctx: ImageBuffer2DContext,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        radii: FloatArray,
        layer: CssBackgroundImage,
        style: AlienResolvedVisualStyle
    ) {
        if (layer.isNone) return
        layer.gradient?.let { grad ->
            paintMultiStopGradient(ctx, x, y, w, h, radii, grad, style.backgroundColor)
        }
        val buf = layer.resolveImageBuffer() ?: layer.urlOrPath?.let { resolveBackgroundImage(it) }
        if (buf != null) {
            paintResolvedImageBufferBackground(ctx, x, y, w, h, radii, buf, style)
        }
    }

    private fun paintResolvedImageBufferBackground(
        ctx: ImageBuffer2DContext,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        radii: FloatArray,
        img: ImageBuffer,
        style: AlienResolvedVisualStyle
    ) {
        val imgW = img.width.toFloat().coerceAtLeast(1f)
        val imgH = img.height.toFloat().coerceAtLeast(1f)
        val sizeMode = style.backgroundSize.trim().lowercase()
        val (tileW, tileH) = when {
            sizeMode == "cover" -> {
                val scale = max(w / imgW, h / imgH)
                (imgW * scale).coerceAtLeast(1f) to (imgH * scale).coerceAtLeast(1f)
            }
            sizeMode == "contain" -> {
                val scale = min(w / imgW, h / imgH)
                (imgW * scale).coerceAtLeast(1f) to (imgH * scale).coerceAtLeast(1f)
            }
            sizeMode == "100% 100%" || sizeMode == "100%" || sizeMode == "fill" -> {
                w.coerceAtLeast(1f) to h.coerceAtLeast(1f)
            }
            else -> imgW to imgH
        }
        ctx.save()
        beginCornerRoundedPath(ctx, x, y, w, h, radii)
        ctx.clip()
        ctx.drawImage(img, x + (w - tileW) * 0.5f, y + (h - tileH) * 0.5f, tileW, tileH)
        ctx.restore()
    }

    private fun paintMultiStopGradient(
        ctx: ImageBuffer2DContext,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        radii: FloatArray,
        gradient: Gradient,
        fallbackColor: RgbaColor
    ) {
        if (w <= 0f || h <= 0f) return
        val stops = gradient.resolvedStops
        if (stops.isEmpty()) {
            ctx.setFillColor(fallbackColor)
            fillCornerRoundedRect(ctx, x, y, w, h, radii[0], radii[1], radii[2], radii[3])
            return
        }
        when (gradient) {
            is LinearGradient -> {
                val rad = (gradient.angleDegrees.toDouble() * PI) / 180.0
                val dirX = sin(rad).toFloat()
                val dirY = (-cos(rad)).toFloat()
                val lineLen = (abs(w * dirX) + abs(h * dirY)).coerceAtLeast(1f)
                val cx = x + w * 0.5f
                val cy = y + h * 0.5f
                val x0 = cx - dirX * (lineLen * 0.5f)
                val y0 = cy - dirY * (lineLen * 0.5f)
                val x1 = cx + dirX * (lineLen * 0.5f)
                val y1 = cy + dirY * (lineLen * 0.5f)
                val grad = ctx.createLinearGradient(x0, y0, x1, y1)
                addCssStopsToGradient(grad, stops, gradient.repeating)
                ctx.save()
                ctx.setFillGradient(grad)
                fillCornerRoundedRect(ctx, x, y, w, h, radii[0], radii[1], radii[2], radii[3])
                ctx.restore()
            }
            is RadialGradient -> {
                val cx = x + gradient.centerX * w
                val cy = y + gradient.centerY * h
                val rx = (gradient.radiusX * w).coerceAtLeast(1f)
                val ry = (gradient.radiusY * h).coerceAtLeast(1f)
                val isCircle = gradient.shape == RadialGradientShape.CIRCLE
                val isElliptical = !isCircle && abs(rx - ry) > 0.5f
                val baseR = if (isCircle) max(rx, ry) else rx
                val grad = ctx.createRadialGradient(
                    x0 = if (isElliptical) 0f else cx,
                    y0 = if (isElliptical) 0f else cy,
                    r0 = 0f,
                    x1 = if (isElliptical) 0f else cx,
                    y1 = if (isElliptical) 0f else cy,
                    r1 = baseR
                )
                addCssStopsToGradient(grad, stops, gradient.repeating)
                ctx.save()
                ctx.setFillGradient(grad)
                if (isElliptical) {
                    beginCornerRoundedPath(ctx, x, y, w, h, radii)
                    ctx.clip()
                    val scaleY = (ry / rx).coerceAtLeast(1e-4f)
                    ctx.translate(cx, cy)
                    ctx.scale(1f, scaleY)
                    val localX0 = x - cx - 1f
                    val localY0 = (y - cy) / scaleY - 1f
                    ctx.fillRect(localX0, localY0, w + 2f, h / scaleY + 2f)
                } else {
                    fillCornerRoundedRect(ctx, x, y, w, h, radii[0], radii[1], radii[2], radii[3])
                }
                ctx.restore()
            }
            else -> {
                // Sample custom gradient (including conic-gradient) across box UV into raster buffer
                val bw = w.roundToInt().coerceIn(1, 1024)
                val bh = h.roundToInt().coerceIn(1, 1024)
                val bytes = ByteArray(bw * bh * 4)
                for (py in 0 until bh) {
                    val v = (py + 0.5f) / bh.toFloat()
                    for (px in 0 until bw) {
                        val u = (px + 0.5f) / bw.toFloat()
                        val c = gradient.sampleAt(u, v)
                        val off = (py * bw + px) * 4
                        bytes[off] = c.r.toByte()
                        bytes[off + 1] = c.g.toByte()
                        bytes[off + 2] = c.b.toByte()
                        bytes[off + 3] = c.a.toByte()
                    }
                }
                val img = ImageBuffer(bw, bh, PixelFormat.RGBA_8888, bytes = bytes)
                ctx.save()
                beginCornerRoundedPath(ctx, x, y, w, h, radii)
                ctx.clip()
                ctx.drawImage(img, x, y, w, h)
                ctx.restore()
            }
        }
    }

    private fun addCssStopsToGradient(
        grad: com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferGradient2D,
        stops: List<Pair<Float, RgbaColor>>,
        repeating: Boolean
    ) {
        if (!repeating || stops.size < 2) {
            for ((pos, color) in stops) {
                grad.addColorStop(pos.coerceIn(0f, 1f), color)
            }
            return
        }
        val firstP = stops.first().first
        val lastP = stops.last().first
        val span = (lastP - firstP).takeIf { it > 0.01f }
        if (span == null || span >= 0.99f) {
            for ((pos, color) in stops) {
                grad.addColorStop(pos.coerceIn(0f, 1f), color)
            }
            return
        }
        var base = firstP - ceil(firstP / span) * span
        while (base < 1f) {
            for ((pos, color) in stops) {
                val p = base + (pos - firstP)
                if (p in -0.05f..1.05f) {
                    grad.addColorStop(p.coerceIn(0f, 1f), color)
                }
            }
            base += span
        }
    }

    private fun paintTypedBoxShadows(
        ctx: ImageBuffer2DContext,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        radii: FloatArray,
        shadowList: CssShadowList,
        fontSizePx: Float,
        insetOnly: Boolean
    ) {
        val shadowsToPaint = if (insetOnly) {
            shadowList.shadows.filter { it.inset }
        } else {
            shadowList.shadows.filter { !it.inset }.asReversed()
        }
        for (shadow in shadowsToPaint) {
            val ox = shadow.offsetX.resolvePx(fontSizePx, 16f, fontSizePx) ?: 0f
            val oy = shadow.offsetY.resolvePx(fontSizePx, 16f, fontSizePx) ?: 0f
            val blur = (shadow.blurRadius.resolvePx(fontSizePx, 16f, fontSizePx) ?: 0f).coerceAtLeast(0f)
            val spread = shadow.spreadRadius.resolvePx(fontSizePx, 16f, fontSizePx) ?: 0f
            paintGaussianRoundedBoxShadow(
                ctx = ctx,
                boxX = x,
                boxY = y,
                boxW = w,
                boxH = h,
                boxRadii = radii,
                offsetX = ox,
                offsetY = oy,
                blurPx = blur,
                spreadPx = spread,
                color = shadow.color,
                inset = shadow.inset
            )
        }
    }

    private fun parseBoxShadowList(raw: String): List<CssShadow> {
        val parts = mutableListOf<String>()
        val cur = StringBuilder()
        var depth = 0
        for (ch in raw) {
            when {
                ch == '(' -> { depth++; cur.append(ch) }
                ch == ')' -> { depth = (depth - 1).coerceAtLeast(0); cur.append(ch) }
                ch == ',' && depth == 0 -> {
                    val part = cur.toString().trim()
                    if (part.isNotEmpty()) parts.add(part)
                    cur.clear()
                }
                else -> cur.append(ch)
            }
        }
        val tail = cur.toString().trim()
        if (tail.isNotEmpty()) parts.add(tail)
        return parts.mapNotNull { CssShadow.parse(it) }
    }

    private fun paintSoftBoxShadow(
        ctx: ImageBuffer2DContext,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        r: Float,
        shadowCss: String
    ) {
        val parsedShadows = parseBoxShadowList(shadowCss)
        if (parsedShadows.isNotEmpty()) {
            val radii = floatArrayOf(r, r, r, r)
            for (shadow in parsedShadows.filter { !it.inset }.asReversed()) {
                val ox = shadow.offsetX.resolvePx(16f, 16f, 16f) ?: 0f
                val oy = shadow.offsetY.resolvePx(16f, 16f, 16f) ?: 0f
                val blur = (shadow.blurRadius.resolvePx(16f, 16f, 16f) ?: 0f).coerceAtLeast(0f)
                val spread = shadow.spreadRadius.resolvePx(16f, 16f, 16f) ?: 0f
                paintGaussianRoundedBoxShadow(ctx, x, y, w, h, radii, ox, oy, blur, spread, shadow.color, inset = false)
            }
            return
        }
        val blur = when {
            shadowCss.contains("48px") -> 48f
            shadowCss.contains("16px") -> 16f
            else -> 4f
        }
        val oy = when {
            shadowCss.contains("48px") -> 16f
            shadowCss.contains("16px") -> 8f
            else -> 2f
        }
        val alpha = if (shadowCss.contains("16px")) 42 else 22
        paintGaussianRoundedBoxShadow(
            ctx = ctx,
            boxX = x,
            boxY = y,
            boxW = w,
            boxH = h,
            boxRadii = floatArrayOf(r, r, r, r),
            offsetX = 0f,
            offsetY = oy,
            blurPx = blur,
            spreadPx = 0f,
            color = RgbaColor(0, 0, 0, alpha),
            inset = false
        )
    }

    private fun paintGaussianRoundedBoxShadow(
        ctx: ImageBuffer2DContext,
        boxX: Float,
        boxY: Float,
        boxW: Float,
        boxH: Float,
        boxRadii: FloatArray,
        offsetX: Float,
        offsetY: Float,
        blurPx: Float,
        spreadPx: Float,
        color: RgbaColor,
        inset: Boolean
    ) {
        if (color.a <= 0 || boxW <= 0f || boxH <= 0f) return
        val sigma = blurPx * 0.5f
        val blurMargin = ceil(sigma * 3.0f).coerceAtLeast(if (blurPx > 0f) 2f else 1f)

        val renderLeft: Int
        val renderTop: Int
        val renderRight: Int
        val renderBottom: Int
        if (inset) {
            renderLeft = floor(boxX).toInt()
            renderTop = floor(boxY).toInt()
            renderRight = ceil(boxX + boxW).toInt()
            renderBottom = ceil(boxY + boxH).toInt()
        } else {
            val shX = boxX + offsetX - spreadPx
            val shY = boxY + offsetY - spreadPx
            val shW = (boxW + spreadPx * 2f).coerceAtLeast(0f)
            val shH = (boxH + spreadPx * 2f).coerceAtLeast(0f)
            renderLeft = floor(min(boxX, shX - blurMargin)).toInt()
            renderTop = floor(min(boxY, shY - blurMargin)).toInt()
            renderRight = ceil(max(boxX + boxW, shX + shW + blurMargin)).toInt()
            renderBottom = ceil(max(boxY + boxH, shY + shH + blurMargin)).toInt()
        }

        val rw = (renderRight - renderLeft).coerceAtLeast(0)
        val rh = (renderBottom - renderTop).coerceAtLeast(0)
        if (rw <= 0 || rh <= 0 || rw > 4096 || rh > 4096) return

        val bytes = ByteArray(rw * rh * 4)
        val rByte = color.r.toByte()
        val gByte = color.g.toByte()
        val bByte = color.b.toByte()
        val baseAlpha = color.a.toFloat()
        val invSqrt2Sigma = if (sigma > 0.25f) 1f / (sigma * 1.4142135f) else 0f

        val boxHalfW = boxW * 0.5f
        val boxHalfH = boxH * 0.5f
        val boxCx = boxX + boxHalfW
        val boxCy = boxY + boxHalfH

        if (!inset) {
            val shW = (boxW + spreadPx * 2f).coerceAtLeast(0f)
            val shH = (boxH + spreadPx * 2f).coerceAtLeast(0f)
            val shHalfW = shW * 0.5f
            val shHalfH = shH * 0.5f
            val shCx = boxCx + offsetX
            val shCy = boxCy + offsetY
            val sTl = (boxRadii[0] + spreadPx).coerceAtLeast(0f)
            val sTr = (boxRadii[1] + spreadPx).coerceAtLeast(0f)
            val sBr = (boxRadii[2] + spreadPx).coerceAtLeast(0f)
            val sBl = (boxRadii[3] + spreadPx).coerceAtLeast(0f)

            for (py in renderTop until renderBottom) {
                val sampleY = py + 0.5f
                val rowOff = (py - renderTop) * rw
                for (px in renderLeft until renderRight) {
                    val sampleX = px + 0.5f
                    // Mask out interior of border-box so outer shadow only paints outside element border box
                    val dBox = roundedRectSdf(sampleX - boxCx, sampleY - boxCy, boxHalfW, boxHalfH, boxRadii[0], boxRadii[1], boxRadii[2], boxRadii[3])
                    if (dBox <= -0.55f) continue
                    val outMask = if (dBox >= 0.55f) 1f else ((dBox + 0.55f) / 1.1f).coerceIn(0f, 1f)

                    val dShadow = roundedRectSdf(sampleX - shCx, sampleY - shCy, shHalfW, shHalfH, sTl, sTr, sBr, sBl)
                    val falloff = if (invSqrt2Sigma > 0f) {
                        0.5f * erfcApprox(dShadow * invSqrt2Sigma)
                    } else {
                        (0.55f - dShadow).coerceIn(0f, 1f)
                    }
                    val cov = falloff * outMask
                    if (cov > 0.004f) {
                        val idx = (rowOff + (px - renderLeft)) * 4
                        bytes[idx] = rByte
                        bytes[idx + 1] = gByte
                        bytes[idx + 2] = bByte
                        bytes[idx + 3] = (baseAlpha * cov).roundToInt().coerceIn(0, 255).toByte()
                    }
                }
            }
        } else {
            val holeW = (boxW - spreadPx * 2f).coerceAtLeast(0f)
            val holeH = (boxH - spreadPx * 2f).coerceAtLeast(0f)
            val holeHalfW = holeW * 0.5f
            val holeHalfH = holeH * 0.5f
            val holeCx = boxCx + offsetX
            val holeCy = boxCy + offsetY
            val hTl = (boxRadii[0] - spreadPx).coerceAtLeast(0f)
            val hTr = (boxRadii[1] - spreadPx).coerceAtLeast(0f)
            val hBr = (boxRadii[2] - spreadPx).coerceAtLeast(0f)
            val hBl = (boxRadii[3] - spreadPx).coerceAtLeast(0f)

            for (py in renderTop until renderBottom) {
                val sampleY = py + 0.5f
                val rowOff = (py - renderTop) * rw
                for (px in renderLeft until renderRight) {
                    val sampleX = px + 0.5f
                    val dBox = roundedRectSdf(sampleX - boxCx, sampleY - boxCy, boxHalfW, boxHalfH, boxRadii[0], boxRadii[1], boxRadii[2], boxRadii[3])
                    if (dBox >= 0.55f) continue
                    val inMask = if (dBox <= -0.55f) 1f else ((0.55f - dBox) / 1.1f).coerceIn(0f, 1f)

                    val dHole = roundedRectSdf(sampleX - holeCx, sampleY - holeCy, holeHalfW, holeHalfH, hTl, hTr, hBr, hBl)
                    // Negative dHole = deep inside hole (no shadow); positive dHole = outside hole / near edge (shadow)
                    val falloff = if (invSqrt2Sigma > 0f) {
                        0.5f * erfcApprox((-dHole) * invSqrt2Sigma)
                    } else {
                        (dHole + 0.55f).coerceIn(0f, 1f)
                    }
                    val cov = falloff * inMask
                    if (cov > 0.004f) {
                        val idx = (rowOff + (px - renderLeft)) * 4
                        bytes[idx] = rByte
                        bytes[idx + 1] = gByte
                        bytes[idx + 2] = bByte
                        bytes[idx + 3] = (baseAlpha * cov).roundToInt().coerceIn(0, 255).toByte()
                    }
                }
            }
        }

        val shadowBuf = ImageBuffer(rw, rh, PixelFormat.RGBA_8888, bytes = bytes)
        ctx.drawImage(shadowBuf, renderLeft.toFloat(), renderTop.toFloat())
    }

    private fun roundedRectSdf(
        relX: Float,
        relY: Float,
        halfW: Float,
        halfH: Float,
        rTl: Float,
        rTr: Float,
        rBr: Float,
        rBl: Float
    ): Float {
        if (halfW <= 0f || halfH <= 0f) return hypot(relX, relY)
        val maxR = min(halfW, halfH)
        val r = when {
            relX > 0f && relY > 0f -> rBr
            relX > 0f -> rTr
            relY > 0f -> rBl
            else -> rTl
        }.coerceIn(0f, maxR)
        val dx = abs(relX) - (halfW - r)
        val dy = abs(relY) - (halfH - r)
        return if (dx <= 0f || dy <= 0f) {
            max(dx, dy) - r
        } else {
            hypot(dx, dy) - r
        }
    }

    private fun erfcApprox(x: Float): Float {
        if (x < -4.5f) return 2f
        if (x > 4.5f) return 0f
        val ax = abs(x)
        val t = 1f / (1f + 0.3275911f * ax)
        val poly = (((((1.061405429f * t - 1.453152027f) * t + 1.421413741f) * t - 0.284496736f) * t + 0.254829592f) * t)
        val erfcPos = poly * exp(-(ax * ax))
        return if (x >= 0f) erfcPos else 2f - erfcPos
    }

    private fun wrapTextLines(
        ctx: ImageBuffer2DContext,
        text: String,
        maxWidthPx: Float,
        maxLines: Int?,
        preserveWhitespace: Boolean = false,
        breakWords: Boolean = false
    ): List<String> {
        val paragraphs = text.split('\n')
        val out = mutableListOf<String>()
        for (para in paragraphs) {
            if (preserveWhitespace) {
                if (para.isEmpty() || maxWidthPx >= Float.MAX_VALUE * 0.5f || ctx.measureTextWidth(para) <= maxWidthPx + 0.5f) {
                    out.add(para)
                    continue
                }
            }
            val words = para.split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.isEmpty()) {
                out.add("")
                continue
            }
            var current = ""
            for (word in words) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (ctx.measureTextWidth(candidate) <= maxWidthPx + 0.5f) {
                    current = candidate
                } else {
                    if (current.isNotEmpty()) {
                        out.add(current)
                        current = ""
                    }
                    if (breakWords && ctx.measureTextWidth(word) > maxWidthPx) {
                        var chunk = ""
                        for (ch in word) {
                            val nextChunk = chunk + ch
                            if (chunk.isNotEmpty() && ctx.measureTextWidth(nextChunk) > maxWidthPx) {
                                out.add(chunk)
                                chunk = ch.toString()
                            } else {
                                chunk = nextChunk
                            }
                        }
                        current = chunk
                    } else {
                        current = word
                    }
                }
            }
            if (current.isNotEmpty()) {
                out.add(current)
            }
        }
        return if (maxLines != null && maxLines > 0 && out.size > maxLines) {
            out.take(maxLines)
        } else {
            out
        }
    }

    private fun ellipsizeToWidth(ctx: ImageBuffer2DContext, text: String, maxWidthPx: Float): String {
        if (ctx.measureTextWidth(text) <= maxWidthPx) return text
        val ellipsis = "..."
        val ellipsisW = ctx.measureTextWidth(ellipsis)
        if (ellipsisW >= maxWidthPx) return ""
        var end = text.length
        while (end > 0) {
            val candidate = text.substring(0, end) + ellipsis
            if (ctx.measureTextWidth(candidate) <= maxWidthPx) {
                return candidate
            }
            end--
        }
        return ellipsis
    }

    private data class ParsedTextShadow(
        val offsetX: Float,
        val offsetY: Float,
        val blurPx: Float,
        val color: RgbaColor
    )

    private fun parseTextShadow(raw: String?, fontSizePx: Float): ParsedTextShadow? {
        if (raw.isNullOrBlank() || raw.equals("none", ignoreCase = true)) return null
        val tokens = raw.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.size < 2) return null
        val numericTokens = mutableListOf<Float>()
        var color: RgbaColor? = null
        for (tok in tokens) {
            val len = AlienCssStyleResolver.parseLengthPx(tok, fontSizePx, null)
            if (len != null) {
                numericTokens.add(len)
            } else {
                RgbaColor.fromCss(tok)?.let { color = it }
            }
        }
        val ox = numericTokens.getOrElse(0) { 0f }
        val oy = numericTokens.getOrElse(1) { 0f }
        val blur = numericTokens.getOrElse(2) { 2f }.coerceAtLeast(0f)
        return ParsedTextShadow(
            offsetX = ox,
            offsetY = oy,
            blurPx = blur,
            color = color ?: RgbaColor(0, 0, 0, 220)
        )
    }
}
