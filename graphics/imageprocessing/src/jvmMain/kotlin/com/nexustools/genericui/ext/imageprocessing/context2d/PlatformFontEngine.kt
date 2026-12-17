package com.nexustools.genericui.ext.imageprocessing.context2d

import com.nexustools.genericui.style.color.RgbaColor
import java.awt.AWTError
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.FontFormatException
import java.awt.GraphicsEnvironment
import java.awt.HeadlessException
import java.awt.RenderingHints
import java.awt.font.FontRenderContext
import java.awt.font.TextAttribute
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.awt.image.DataBufferByte
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.DataFormatException
import java.util.zip.Inflater
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * JVM [PlatformFontEngine] implementation backed by AWT [Font], [FontRenderContext],
 * [java.awt.font.GlyphVector], OS font-family fallback resolution, `@font-face` TTF/OTF/WOFF1
 * loading, Unicode/CJK/emoji fallback, and an LRU cached grayscale glyph-run atlas.
 */
actual object PlatformFontEngine {

    private data class RegisteredFontRecord(
        val family: String,
        val weight: Int,
        val italic: Boolean,
        val baseFont: Font
    )

    private data class GlyphAtlasKey(
        val text: String,
        val fontFamily: String,
        val sizeTenths: Int,
        val weight: Int,
        val italic: Boolean,
        val stretch: ImageBufferFontStretch,
        val variantCaps: ImageBufferFontVariantCaps,
        val letterSpacingTenths: Int,
        val wordSpacingTenths: Int,
        val strokeMode: Boolean,
        val strokeWidthTenths: Int,
        val antialias: Boolean
    )

    private data class CachedGlyphBitmap(
        val originOffsetX: Int,
        val originOffsetY: Int,
        val bitmapWidth: Int,
        val bitmapHeight: Int,
        val alphaData: ByteArray,
        val advanceWidth: Float
    )

    private const val MAX_ATLAS_ENTRIES = 512

    private val lock = Any()
    private val registeredFonts = mutableListOf<RegisteredFontRecord>()
    private val glyphAtlasCache = object : LinkedHashMap<GlyphAtlasKey, CachedGlyphBitmap>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<GlyphAtlasKey, CachedGlyphBitmap>?): Boolean =
            size > MAX_ATLAS_ENTRIES
    }

    private val availableOsFamiliesLower: Map<String, String> by lazy {
        val map = linkedMapOf<String, String>()
        try {
            val ge = GraphicsEnvironment.getLocalGraphicsEnvironment()
            for (name in ge.availableFontFamilyNames) {
                map.putIfAbsent(name.lowercase(), name)
            }
        } catch (_: HeadlessException) {
        } catch (_: AWTError) {
        } catch (_: UnsatisfiedLinkError) {
        }
        map
    }

    private fun resolveAwtFontOrNull(
        fontFamily: String,
        fontSizePx: Float,
        fontWeight: Int,
        fontStyle: ImageBufferFontStyle,
        fontStretch: ImageBufferFontStretch
    ): Font? = try {
        resolveFont(fontFamily, fontSizePx, fontWeight, fontStyle, fontStretch)
    } catch (_: HeadlessException) {
        null
    } catch (_: AWTError) {
        null
    } catch (_: UnsatisfiedLinkError) {
        null
    } catch (_: RuntimeException) {
        null
    }

    private val defaultFrc = FontRenderContext(AffineTransform(), true, true)
    private val nonAaFrc = FontRenderContext(AffineTransform(), false, true)

    actual fun registerFontFace(
        family: String,
        fontBytes: ByteArray,
        weight: Int,
        italic: Boolean
    ): Boolean {
        val normalizedFamily = normalizeFamilyToken(family)
        if (normalizedFamily.isEmpty() || fontBytes.size < 12) return false
        val sfntBytes = unwrapWoffIfNeeded(fontBytes) ?: fontBytes
        val loaded = try {
            Font.createFont(Font.TRUETYPE_FONT, ByteArrayInputStream(sfntBytes))
        } catch (_: FontFormatException) {
            null
        } catch (_: IOException) {
            null
        } ?: return FallbackPlatformFontEngine.registerFontFace(family, sfntBytes, weight, italic)

        synchronized(lock) {
            registeredFonts.removeAll {
                it.family == normalizedFamily && it.weight == weight.coerceIn(100, 900) && it.italic == italic
            }
            registeredFonts.add(
                RegisteredFontRecord(
                    family = normalizedFamily,
                    weight = weight.coerceIn(100, 900),
                    italic = italic,
                    baseFont = loaded
                )
            )
            glyphAtlasCache.clear()
        }
        FallbackPlatformFontEngine.registerFontFace(family, sfntBytes, weight, italic)
        return true
    }

    actual fun clearRegisteredFontFaces() {
        synchronized(lock) {
            registeredFonts.clear()
            glyphAtlasCache.clear()
        }
        FallbackPlatformFontEngine.clearRegisteredFontFaces()
    }

    actual fun fontMetrics(
        fontFamily: String,
        fontSizePx: Float,
        fontWeight: Int,
        fontStyle: ImageBufferFontStyle,
        fontStretch: ImageBufferFontStretch
    ): FontLineMetrics {
        val safeSize = fontSizePx.coerceAtLeast(1f)
        if (shouldDelegateToFallbackRegisteredFont(fontFamily, fontWeight, fontStyle)) {
            return FallbackPlatformFontEngine.fontMetrics(fontFamily, safeSize, fontWeight, fontStyle, fontStretch)
        }
        val resolved = resolveAwtFontOrNull(fontFamily, safeSize, fontWeight, fontStyle, fontStretch)
            ?: return FallbackPlatformFontEngine.fontMetrics(fontFamily, safeSize, fontWeight, fontStyle, fontStretch)

        return try {
            val lm = resolved.getLineMetrics("Hg", defaultFrc)
            FontLineMetrics(
                ascent = lm.ascent.coerceAtLeast(safeSize * 0.5f),
                descent = lm.descent.coerceAtLeast(safeSize * 0.1f),
                leading = max(0f, lm.leading),
                xHeight = safeSize * 0.52f,
                capHeight = (lm.ascent * 0.78f).coerceAtLeast(safeSize * 0.6f)
            )
        } catch (_: HeadlessException) {
            FallbackPlatformFontEngine.fontMetrics(fontFamily, safeSize, fontWeight, fontStyle, fontStretch)
        } catch (_: AWTError) {
            FallbackPlatformFontEngine.fontMetrics(fontFamily, safeSize, fontWeight, fontStyle, fontStretch)
        } catch (_: UnsatisfiedLinkError) {
            FallbackPlatformFontEngine.fontMetrics(fontFamily, safeSize, fontWeight, fontStyle, fontStretch)
        } catch (_: RuntimeException) {
            FallbackPlatformFontEngine.fontMetrics(fontFamily, safeSize, fontWeight, fontStyle, fontStretch)
        }
    }

    actual fun measureText(
        text: String,
        fontFamily: String,
        fontSizePx: Float,
        fontWeight: Int,
        fontStyle: ImageBufferFontStyle,
        fontStretch: ImageBufferFontStretch,
        fontVariantCaps: ImageBufferFontVariantCaps,
        letterSpacingPx: Float,
        wordSpacingPx: Float,
        textAlign: ImageBufferTextAlign,
        textBaseline: ImageBufferTextBaseline
    ): ImageBufferTextMetrics {
        val safeSize = fontSizePx.coerceAtLeast(1f)
        if (shouldDelegateToFallbackRegisteredFont(fontFamily, fontWeight, fontStyle)) {
            return FallbackPlatformFontEngine.measureText(
                text, fontFamily, safeSize, fontWeight, fontStyle, fontStretch,
                fontVariantCaps, letterSpacingPx, wordSpacingPx, textAlign, textBaseline
            )
        }
        val primary = resolveAwtFontOrNull(fontFamily, safeSize, fontWeight, fontStyle, fontStretch)
            ?: return FallbackPlatformFontEngine.measureText(
                text, fontFamily, safeSize, fontWeight, fontStyle, fontStretch,
                fontVariantCaps, letterSpacingPx, wordSpacingPx, textAlign, textBaseline
            )

        val effectiveText = applySmallCaps(text, fontVariantCaps)
        val metrics = fontMetrics(fontFamily, safeSize, fontWeight, fontStyle, fontStretch)
        val baselineOffset = baselineShift(textBaseline, metrics)
        if (effectiveText.isEmpty()) {
            return ImageBufferTextMetrics(
                width = 0f,
                actualBoundingBoxLeft = 0f,
                actualBoundingBoxRight = 0f,
                fontBoundingBoxAscent = metrics.ascent + baselineOffset,
                fontBoundingBoxDescent = metrics.descent - baselineOffset,
                actualBoundingBoxAscent = 0f,
                actualBoundingBoxDescent = 0f,
                emHeightAscent = safeSize * 0.82f + baselineOffset,
                emHeightDescent = safeSize * 0.18f - baselineOffset,
                hangingBaseline = metrics.ascent * 0.82f + baselineOffset,
                alphabeticBaseline = baselineOffset,
                ideographicBaseline = -metrics.descent + baselineOffset
            )
        }

        val runs = splitUnicodeRuns(effectiveText, primary, safeSize, fontWeight, fontStyle, fontStretch)
        var totalWidth = 0f
        var maxActualAscent = 0f
        var maxActualDescent = 0f
        var prevEndWasChar = false

        for (run in runs) {
            if (run.text.isEmpty()) continue
            val gv = run.font.createGlyphVector(defaultFrc, run.text)
            val numGlyphs = gv.numGlyphs
            for (i in 0 until numGlyphs) {
                if (prevEndWasChar) {
                    totalWidth += letterSpacingPx
                }
                val gm = gv.getGlyphMetrics(i)
                val adv = gm.advanceX
                val cpIdx = gv.getGlyphCharIndex(i)
                val ch = run.text.getOrNull(cpIdx)
                totalWidth += adv
                if (ch == ' ') {
                    totalWidth += wordSpacingPx
                }
                prevEndWasChar = true
            }
            val vb = gv.visualBounds
            if (!vb.isEmpty) {
                maxActualAscent = max(maxActualAscent, (-vb.minY).toFloat())
                maxActualDescent = max(maxActualDescent, vb.maxY.toFloat())
            }
        }

        val alignOffset = when (textAlign) {
            ImageBufferTextAlign.CENTER -> totalWidth * 0.5f
            ImageBufferTextAlign.RIGHT, ImageBufferTextAlign.END -> totalWidth
            else -> 0f
        }
        return ImageBufferTextMetrics(
            width = totalWidth,
            actualBoundingBoxLeft = alignOffset,
            actualBoundingBoxRight = totalWidth - alignOffset,
            fontBoundingBoxAscent = metrics.ascent + baselineOffset,
            fontBoundingBoxDescent = metrics.descent - baselineOffset,
            actualBoundingBoxAscent = max(maxActualAscent, metrics.ascent * 0.8f) + baselineOffset,
            actualBoundingBoxDescent = max(maxActualDescent, metrics.descent * 0.5f) - baselineOffset,
            emHeightAscent = safeSize * 0.82f + baselineOffset,
            emHeightDescent = safeSize * 0.18f - baselineOffset,
            hangingBaseline = metrics.ascent * 0.82f + baselineOffset,
            alphabeticBaseline = baselineOffset,
            ideographicBaseline = -metrics.descent + baselineOffset
        )
    }

    actual fun renderText(
        text: String,
        x: Float,
        y: Float,
        maxWidth: Float?,
        fontFamily: String,
        fontSizePx: Float,
        fontWeight: Int,
        fontStyle: ImageBufferFontStyle,
        fontStretch: ImageBufferFontStretch,
        fontVariantCaps: ImageBufferFontVariantCaps,
        letterSpacingPx: Float,
        wordSpacingPx: Float,
        textAlign: ImageBufferTextAlign,
        textBaseline: ImageBufferTextBaseline,
        direction: ImageBufferTextDirection,
        transform: ImageBufferMatrix2D,
        strokeMode: Boolean,
        strokeLineWidth: Float,
        antialias: Boolean,
        shadowBlur: Float,
        shadowColor: RgbaColor,
        shadowOffsetX: Float,
        shadowOffsetY: Float,
        surfaceWidth: Int,
        surfaceHeight: Int,
        plotPixel: (px: Int, py: Int, coverage: Float, isShadow: Boolean, localX: Float, localY: Float) -> Unit
    ) {
        if (text.isEmpty() || surfaceWidth <= 0 || surfaceHeight <= 0) return
        val safeSize = fontSizePx.coerceAtLeast(1f)
        if (shouldDelegateToFallbackRegisteredFont(fontFamily, fontWeight, fontStyle)) {
            FallbackPlatformFontEngine.renderText(
                text, x, y, maxWidth, fontFamily, safeSize, fontWeight, fontStyle, fontStretch,
                fontVariantCaps, letterSpacingPx, wordSpacingPx, textAlign, textBaseline, direction,
                transform, strokeMode, strokeLineWidth, antialias, shadowBlur, shadowColor,
                shadowOffsetX, shadowOffsetY, surfaceWidth, surfaceHeight, plotPixel
            )
            return
        }
        val primary = resolveAwtFontOrNull(fontFamily, safeSize, fontWeight, fontStyle, fontStretch)
        if (primary == null) {
            FallbackPlatformFontEngine.renderText(
                text, x, y, maxWidth, fontFamily, safeSize, fontWeight, fontStyle, fontStretch,
                fontVariantCaps, letterSpacingPx, wordSpacingPx, textAlign, textBaseline, direction,
                transform, strokeMode, strokeLineWidth, antialias, shadowBlur, shadowColor,
                shadowOffsetX, shadowOffsetY, surfaceWidth, surfaceHeight, plotPixel
            )
            return
        }

        val effectiveText = applySmallCaps(text, fontVariantCaps)
        val key = GlyphAtlasKey(
            text = effectiveText,
            fontFamily = fontFamily,
            sizeTenths = (safeSize * 10f).roundToInt(),
            weight = fontWeight,
            italic = fontStyle != ImageBufferFontStyle.NORMAL,
            stretch = fontStretch,
            variantCaps = fontVariantCaps,
            letterSpacingTenths = (letterSpacingPx * 10f).roundToInt(),
            wordSpacingTenths = (wordSpacingPx * 10f).roundToInt(),
            strokeMode = strokeMode,
            strokeWidthTenths = (strokeLineWidth * 10f).roundToInt(),
            antialias = antialias
        )
        val cached = getOrRasterizeGlyphRun(
            key = key,
            text = effectiveText,
            primaryFont = primary,
            fontSizePx = safeSize,
            fontWeight = fontWeight,
            fontStyle = fontStyle,
            fontStretch = fontStretch,
            letterSpacingPx = letterSpacingPx,
            wordSpacingPx = wordSpacingPx,
            strokeMode = strokeMode,
            strokeLineWidth = strokeLineWidth,
            antialias = antialias
        )

        val rawWidth = cached.advanceWidth
        val scaleX = if (maxWidth != null && maxWidth > 0f && rawWidth > maxWidth) {
            (maxWidth / rawWidth).coerceAtLeast(0.1f)
        } else {
            1f
        }
        val effectiveAlign = when (textAlign) {
            ImageBufferTextAlign.START -> if (direction == ImageBufferTextDirection.RTL) ImageBufferTextAlign.RIGHT else ImageBufferTextAlign.LEFT
            ImageBufferTextAlign.END -> if (direction == ImageBufferTextDirection.RTL) ImageBufferTextAlign.LEFT else ImageBufferTextAlign.RIGHT
            else -> textAlign
        }
        val startLocalX = when (effectiveAlign) {
            ImageBufferTextAlign.CENTER -> x - (rawWidth * scaleX) * 0.5f
            ImageBufferTextAlign.RIGHT -> x - (rawWidth * scaleX)
            else -> x
        }
        val metrics = fontMetrics(fontFamily, safeSize, fontWeight, fontStyle, fontStretch)
        val baselineLocalY = y + baselineShift(textBaseline, metrics)

        val drawShadow = shadowColor.a > 0 && (shadowBlur > 0f || shadowOffsetX != 0f || shadowOffsetY != 0f)
        if (drawShadow) {
            emitAtlasShadow(
                bitmap = cached,
                originX = startLocalX + shadowOffsetX,
                originY = baselineLocalY + shadowOffsetY,
                scaleX = scaleX,
                shadowBlur = shadowBlur,
                transform = transform,
                surfaceWidth = surfaceWidth,
                surfaceHeight = surfaceHeight,
                plotPixel = plotPixel
            )
        }
        if (cached.bitmapWidth > 0 && cached.bitmapHeight > 0) {
            emitAtlasBitmap(
                bitmap = cached,
                originX = startLocalX,
                originY = baselineLocalY,
                scaleX = scaleX,
                transform = transform,
                isShadow = false,
                surfaceWidth = surfaceWidth,
                surfaceHeight = surfaceHeight,
                plotPixel = plotPixel
            )
        }
    }

    private fun getOrRasterizeGlyphRun(
        key: GlyphAtlasKey,
        text: String,
        primaryFont: Font,
        fontSizePx: Float,
        fontWeight: Int,
        fontStyle: ImageBufferFontStyle,
        fontStretch: ImageBufferFontStretch,
        letterSpacingPx: Float,
        wordSpacingPx: Float,
        strokeMode: Boolean,
        strokeLineWidth: Float,
        antialias: Boolean
    ): CachedGlyphBitmap {
        synchronized(lock) {
            glyphAtlasCache[key]?.let { return it }
        }

        val frc = if (antialias) defaultFrc else nonAaFrc
        val runs = splitUnicodeRuns(text, primaryFont, fontSizePx, fontWeight, fontStyle, fontStretch)
        val shapesAndOffsets = mutableListOf<java.awt.Shape>()
        var cursorX = 0f
        var prevHadGlyph = false

        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY

        for (run in runs) {
            if (run.text.isEmpty()) continue
            val gv = run.font.createGlyphVector(frc, run.text)
            val count = gv.numGlyphs
            for (i in 0 until count) {
                if (prevHadGlyph) {
                    cursorX += letterSpacingPx
                }
                val pos = gv.getGlyphPosition(i)
                val gm = gv.getGlyphMetrics(i)
                val outline = gv.getGlyphOutline(i, cursorX - pos.x.toFloat(), 0f)
                val bounds = outline.bounds2D
                if (!bounds.isEmpty) {
                    minX = min(minX, bounds.minX.toFloat())
                    minY = min(minY, bounds.minY.toFloat())
                    maxX = max(maxX, bounds.maxX.toFloat())
                    maxY = max(maxY, bounds.maxY.toFloat())
                }
                shapesAndOffsets.add(outline)
                val cpIdx = gv.getGlyphCharIndex(i)
                val ch = run.text.getOrNull(cpIdx)
                cursorX += gm.advanceX
                if (ch == ' ') {
                    cursorX += wordSpacingPx
                }
                prevHadGlyph = true
            }
        }

        val result = if (!minX.isFinite() || !maxX.isFinite() || maxX <= minX || maxY <= minY) {
            CachedGlyphBitmap(0, 0, 0, 0, ByteArray(0), cursorX)
        } else {
            val pad = ceil(if (strokeMode) max(2f, strokeLineWidth) else 2f).toInt()
            val oX = floor(minX).toInt() - pad
            val oY = floor(minY).toInt() - pad
            val bW = (ceil(maxX).toInt() + pad - oX).coerceIn(1, 8192)
            val bH = (ceil(maxY).toInt() + pad - oY).coerceIn(1, 2048)

            val img = BufferedImage(bW, bH, BufferedImage.TYPE_BYTE_GRAY)
            val g2 = img.createGraphics()
            try {
                g2.setRenderingHint(
                    RenderingHints.KEY_ANTIALIASING,
                    if (antialias) RenderingHints.VALUE_ANTIALIAS_ON else RenderingHints.VALUE_ANTIALIAS_OFF
                )
                g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
                g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
                g2.color = Color.WHITE
                g2.translate(-oX.toDouble(), -oY.toDouble())
                if (strokeMode) {
                    g2.stroke = BasicStroke(
                        strokeLineWidth.coerceAtLeast(0.5f),
                        BasicStroke.CAP_ROUND,
                        BasicStroke.JOIN_ROUND
                    )
                    for (shape in shapesAndOffsets) {
                        g2.draw(shape)
                    }
                } else {
                    for (shape in shapesAndOffsets) {
                        g2.fill(shape)
                    }
                }
            } finally {
                g2.dispose()
            }
            val rawBytes = (img.raster.dataBuffer as DataBufferByte).data
            CachedGlyphBitmap(oX, oY, bW, bH, rawBytes.copyOf(), cursorX)
        }

        synchronized(lock) {
            glyphAtlasCache[key] = result
        }
        return result
    }

    private fun emitAtlasBitmap(
        bitmap: CachedGlyphBitmap,
        originX: Float,
        originY: Float,
        scaleX: Float,
        transform: ImageBufferMatrix2D,
        isShadow: Boolean,
        surfaceWidth: Int,
        surfaceHeight: Int,
        plotPixel: (px: Int, py: Int, coverage: Float, isShadow: Boolean, localX: Float, localY: Float) -> Unit
    ) {
        val localLeft = originX + bitmap.originOffsetX * scaleX
        val localTop = originY + bitmap.originOffsetY
        val localRight = originX + (bitmap.originOffsetX + bitmap.bitmapWidth) * scaleX
        val localBottom = localTop + bitmap.bitmapHeight

        val isFastTranslateOnly =
            abs(transform.a - 1f) < 1e-4f &&
                abs(transform.b) < 1e-4f &&
                abs(transform.c) < 1e-4f &&
                abs(transform.d - 1f) < 1e-4f &&
                abs(scaleX - 1f) < 1e-4f

        if (isFastTranslateOnly) {
            val baseX = (localLeft + transform.e).roundToInt()
            val baseY = (localTop + transform.f).roundToInt()
            val startY = max(0, -baseY)
            val endY = min(bitmap.bitmapHeight, surfaceHeight - baseY)
            val startX = max(0, -baseX)
            val endX = min(bitmap.bitmapWidth, surfaceWidth - baseX)
            val w = bitmap.bitmapWidth
            val data = bitmap.alphaData
            for (by in startY until endY) {
                val py = baseY + by
                val rowOff = by * w
                val ly = localTop + by + 0.5f
                for (bx in startX until endX) {
                    val alpha = data[rowOff + bx].toInt() and 0xFF
                    if (alpha > 0) {
                        plotPixel(baseX + bx, py, alpha / 255f, isShadow, localLeft + bx + 0.5f, ly)
                    }
                }
            }
            return
        }

        // General affine / horizontal scaling sampling
        val inv = transform.invert() ?: return
        val pts = floatArrayOf(
            localLeft, localTop,
            localRight, localTop,
            localRight, localBottom,
            localLeft, localBottom
        )
        var minPx = surfaceWidth
        var minPy = surfaceHeight
        var maxPx = -1
        var maxPy = -1
        for (i in 0 until 4) {
            val (tx, ty) = transform.transformPoint(pts[i * 2], pts[i * 2 + 1])
            minPx = min(minPx, floor(tx).toInt())
            minPy = min(minPy, floor(ty).toInt())
            maxPx = max(maxPx, ceil(tx).toInt())
            maxPy = max(maxPy, ceil(ty).toInt())
        }
        val cMinX = minPx.coerceIn(0, surfaceWidth - 1)
        val cMinY = minPy.coerceIn(0, surfaceHeight - 1)
        val cMaxX = maxPx.coerceIn(0, surfaceWidth - 1)
        val cMaxY = maxPy.coerceIn(0, surfaceHeight - 1)
        if (cMinX > cMaxX || cMinY > cMaxY) return

        val bw = bitmap.bitmapWidth
        val bh = bitmap.bitmapHeight
        val data = bitmap.alphaData
        for (py in cMinY..cMaxY) {
            for (px in cMinX..cMaxX) {
                val (lx, ly) = inv.transformPoint(px + 0.5f, py + 0.5f)
                val fx = (lx - localLeft) / scaleX - 0.5f
                val fy = (ly - localTop) - 0.5f
                if (fx < -0.5f || fy < -0.5f || fx >= bw - 0.5f || fy >= bh - 0.5f) continue
                val x0 = floor(fx).toInt().coerceIn(0, bw - 1)
                val y0 = floor(fy).toInt().coerceIn(0, bh - 1)
                val x1 = min(bw - 1, x0 + 1)
                val y1 = min(bh - 1, y0 + 1)
                val tx = (fx - x0).coerceIn(0f, 1f)
                val ty = (fy - y0).coerceIn(0f, 1f)
                val a00 = (data[y0 * bw + x0].toInt() and 0xFF) / 255f
                val a10 = (data[y0 * bw + x1].toInt() and 0xFF) / 255f
                val a01 = (data[y1 * bw + x0].toInt() and 0xFF) / 255f
                val a11 = (data[y1 * bw + x1].toInt() and 0xFF) / 255f
                val cov = (a00 * (1f - tx) + a10 * tx) * (1f - ty) + (a01 * (1f - tx) + a11 * tx) * ty
                if (cov > 0.004f) {
                    plotPixel(px, py, cov, isShadow, lx, ly)
                }
            }
        }
    }

    private fun emitAtlasShadow(
        bitmap: CachedGlyphBitmap,
        originX: Float,
        originY: Float,
        scaleX: Float,
        shadowBlur: Float,
        transform: ImageBufferMatrix2D,
        surfaceWidth: Int,
        surfaceHeight: Int,
        plotPixel: (px: Int, py: Int, coverage: Float, isShadow: Boolean, localX: Float, localY: Float) -> Unit
    ) {
        if (bitmap.bitmapWidth <= 0 || bitmap.bitmapHeight <= 0) return
        if (shadowBlur <= 0.4f) {
            emitAtlasBitmap(bitmap, originX, originY, scaleX, transform, true, surfaceWidth, surfaceHeight, plotPixel)
            return
        }
        val sigma = max(0.5f, shadowBlur * 0.5f)
        val radius = ceil(sigma * 2.5f).toInt().coerceIn(1, 24)
        val weights = FloatArray(radius * 2 + 1)
        var wSum = 0f
        for (i in -radius..radius) {
            val w = exp(-(i * i) / (2f * sigma * sigma))
            weights[i + radius] = w
            wSum += w
        }
        for (i in weights.indices) weights[i] /= wSum

        val srcW = bitmap.bitmapWidth
        val srcH = bitmap.bitmapHeight
        val outW = srcW + radius * 2
        val outH = srcH + radius * 2
        val temp = FloatArray(outW * srcH)
        for (y in 0 until srcH) {
            val sOff = y * srcW
            val tOff = y * outW
            for (x in 0 until outW) {
                var acc = 0f
                for (k in -radius..radius) {
                    val sx = x - radius + k
                    if (sx in 0 until srcW) {
                        acc += ((bitmap.alphaData[sOff + sx].toInt() and 0xFF) / 255f) * weights[k + radius]
                    }
                }
                temp[tOff + x] = acc
            }
        }
        val blurredBytes = ByteArray(outW * outH)
        for (y in 0 until outH) {
            val bOff = y * outW
            for (x in 0 until outW) {
                var acc = 0f
                for (k in -radius..radius) {
                    val sy = y - radius + k
                    if (sy in 0 until srcH) {
                        acc += temp[sy * outW + x] * weights[k + radius]
                    }
                }
                blurredBytes[bOff + x] = (acc.coerceIn(0f, 1f) * 255f).roundToInt().toByte()
            }
        }
        val blurredBitmap = CachedGlyphBitmap(
            originOffsetX = bitmap.originOffsetX - radius,
            originOffsetY = bitmap.originOffsetY - radius,
            bitmapWidth = outW,
            bitmapHeight = outH,
            alphaData = blurredBytes,
            advanceWidth = bitmap.advanceWidth
        )
        emitAtlasBitmap(blurredBitmap, originX, originY, scaleX, transform, true, surfaceWidth, surfaceHeight, plotPixel)
    }

    private data class FontTextRun(
        val text: String,
        val font: Font
    )

    private fun splitUnicodeRuns(
        text: String,
        primaryFont: Font,
        fontSizePx: Float,
        fontWeight: Int,
        fontStyle: ImageBufferFontStyle,
        fontStretch: ImageBufferFontStretch
    ): List<FontTextRun> {
        val firstMissing = primaryFont.canDisplayUpTo(text)
        if (firstMissing < 0) return listOf(FontTextRun(text, primaryFont))

        val runs = mutableListOf<FontTextRun>()
        var currentStart = 0
        var currentFont: Font? = null
        var idx = 0
        while (idx < text.length) {
            val cp = Character.codePointAt(text, idx)
            val charCount = Character.charCount(cp)
            val chosen = if (primaryFont.canDisplay(cp)) {
                primaryFont
            } else {
                findUnicodeFallbackFont(cp, primaryFont, fontSizePx, fontWeight, fontStyle, fontStretch)
            }
            if (currentFont == null) {
                currentFont = chosen
                currentStart = idx
            } else if (currentFont != chosen) {
                runs.add(FontTextRun(text.substring(currentStart, idx), currentFont))
                currentFont = chosen
                currentStart = idx
            }
            idx += charCount
        }
        if (currentFont != null && currentStart < text.length) {
            runs.add(FontTextRun(text.substring(currentStart), currentFont))
        }
        return runs
    }

    private fun findUnicodeFallbackFont(
        codePoint: Int,
        primaryFont: Font,
        fontSizePx: Float,
        fontWeight: Int,
        fontStyle: ImageBufferFontStyle,
        fontStretch: ImageBufferFontStretch
    ): Font {
        val fallbacks = listOf(
            "Segoe UI Emoji",
            "Segoe UI Symbol",
            "Apple Color Emoji",
            "Noto Color Emoji",
            "Noto Sans",
            "Malgun Gothic",
            "Yu Gothic UI",
            "Microsoft YaHei",
            "PingFang SC",
            "Hiragino Sans",
            "DejaVu Sans",
            "Arial Unicode MS",
            Font.SANS_SERIF,
            Font.DIALOG
        )
        for (name in fallbacks) {
            val resolvedName = availableOsFamiliesLower[name.lowercase()] ?: if (name == Font.SANS_SERIF || name == Font.DIALOG) name else null
            if (resolvedName != null) {
                val candidate = applyFontAttributes(Font(resolvedName, Font.PLAIN, fontSizePx.roundToInt()), fontSizePx, fontWeight, fontStyle, fontStretch)
                if (candidate.canDisplay(codePoint)) return candidate
            }
        }
        return primaryFont
    }

    private fun shouldDelegateToFallbackRegisteredFont(
        fontFamily: String,
        fontWeight: Int,
        fontStyle: ImageBufferFontStyle
    ): Boolean {
        val tokens = fontFamily.split(',').map { normalizeFamilyToken(it) }.filter { it.isNotEmpty() }
        val wantItalic = fontStyle != ImageBufferFontStyle.NORMAL
        for (token in tokens) {
            if (findRegisteredFont(token, fontWeight, wantItalic) != null) return false
            if (resolveOsFamilyCandidate(token) != null) return false
        }
        return FallbackPlatformFontEngine.hasRegisteredFont(fontFamily, fontWeight, wantItalic)
    }

    private fun resolveFont(
        fontFamily: String,
        fontSizePx: Float,
        fontWeight: Int,
        fontStyle: ImageBufferFontStyle,
        fontStretch: ImageBufferFontStretch
    ): Font {
        val tokens = fontFamily.split(',').map { normalizeFamilyToken(it) }.filter { it.isNotEmpty() }
        val wantItalic = fontStyle != ImageBufferFontStyle.NORMAL

        for (token in tokens) {
            // 1. Registered @font-face
            findRegisteredFont(token, fontWeight, wantItalic)?.let { reg ->
                return applyFontAttributes(reg.baseFont, fontSizePx, fontWeight, fontStyle, fontStretch)
            }
            // 2. Direct OS family match or CSS generic alias stack
            val osFamily = resolveOsFamilyCandidate(token)
            if (osFamily != null) {
                return applyFontAttributes(
                    Font(osFamily, Font.PLAIN, max(1, fontSizePx.roundToInt())),
                    fontSizePx,
                    fontWeight,
                    fontStyle,
                    fontStretch
                )
            }
        }
        val fallbackFamily = resolveOsFamilyCandidate("sans-serif") ?: Font.SANS_SERIF
        return applyFontAttributes(
            Font(fallbackFamily, Font.PLAIN, max(1, fontSizePx.roundToInt())),
            fontSizePx,
            fontWeight,
            fontStyle,
            fontStretch
        )
    }

    private fun resolveOsFamilyCandidate(token: String): String? {
        availableOsFamiliesLower[token]?.let { return it }
        val aliasCandidates: List<String> = when (token) {
            "system-ui", "-apple-system", "blinkmacsystemfont", "sans-serif", "ui-sans-serif" ->
                listOf("Segoe UI", "Inter", "Roboto", "Helvetica Neue", "Arial", "Liberation Sans", "DejaVu Sans", Font.SANS_SERIF)
            "serif", "ui-serif" ->
                listOf("Georgia", "Times New Roman", "Liberation Serif", "DejaVu Serif", Font.SERIF)
            "monospace", "ui-monospace" ->
                listOf("Consolas", "Cascadia Mono", "JetBrains Mono", "Menlo", "Monaco", "Courier New", "Liberation Mono", "DejaVu Sans Mono", Font.MONOSPACED)
            "arial", "helvetica", "helvetica neue" ->
                listOf("Arial", "Helvetica Neue", "Helvetica", "Liberation Sans", "DejaVu Sans", Font.SANS_SERIF)
            "inter" ->
                listOf("Inter", "Segoe UI", "Roboto", "Arial", Font.SANS_SERIF)
            "roboto" ->
                listOf("Roboto", "Segoe UI", "Arial", Font.SANS_SERIF)
            else -> emptyList()
        }
        for (candidate in aliasCandidates) {
            availableOsFamiliesLower[candidate.lowercase()]?.let { return it }
            if (candidate == Font.SANS_SERIF || candidate == Font.SERIF || candidate == Font.MONOSPACED) {
                return candidate
            }
        }
        return null
    }

    private fun applyFontAttributes(
        baseFont: Font,
        fontSizePx: Float,
        fontWeight: Int,
        fontStyle: ImageBufferFontStyle,
        fontStretch: ImageBufferFontStretch
    ): Font {
        val attrs = hashMapOf<TextAttribute, Any>()
        attrs[TextAttribute.SIZE] = fontSizePx
        attrs[TextAttribute.WEIGHT] = mapWeightAttribute(fontWeight)
        attrs[TextAttribute.POSTURE] = when (fontStyle) {
            ImageBufferFontStyle.ITALIC -> TextAttribute.POSTURE_OBLIQUE
            ImageBufferFontStyle.OBLIQUE -> TextAttribute.POSTURE_OBLIQUE
            ImageBufferFontStyle.NORMAL -> TextAttribute.POSTURE_REGULAR
        }
        val widthAttr = when (fontStretch) {
            ImageBufferFontStretch.ULTRA_CONDENSED,
            ImageBufferFontStretch.EXTRA_CONDENSED,
            ImageBufferFontStretch.CONDENSED -> TextAttribute.WIDTH_CONDENSED
            ImageBufferFontStretch.SEMI_CONDENSED -> TextAttribute.WIDTH_SEMI_CONDENSED
            ImageBufferFontStretch.NORMAL -> TextAttribute.WIDTH_REGULAR
            ImageBufferFontStretch.SEMI_EXPANDED -> TextAttribute.WIDTH_SEMI_EXTENDED
            ImageBufferFontStretch.EXPANDED,
            ImageBufferFontStretch.EXTRA_EXPANDED,
            ImageBufferFontStretch.ULTRA_EXPANDED -> TextAttribute.WIDTH_EXTENDED
        }
        attrs[TextAttribute.WIDTH] = widthAttr
        return baseFont.deriveFont(attrs)
    }

    private fun mapWeightAttribute(weight: Int): Float = when {
        weight < 200 -> TextAttribute.WEIGHT_EXTRA_LIGHT
        weight < 300 -> TextAttribute.WEIGHT_LIGHT
        weight < 350 -> TextAttribute.WEIGHT_DEMILIGHT
        weight < 450 -> TextAttribute.WEIGHT_REGULAR
        weight < 550 -> TextAttribute.WEIGHT_MEDIUM
        weight < 650 -> TextAttribute.WEIGHT_SEMIBOLD
        weight < 750 -> TextAttribute.WEIGHT_BOLD
        weight < 850 -> TextAttribute.WEIGHT_EXTRABOLD
        else -> TextAttribute.WEIGHT_ULTRABOLD
    }

    private fun findRegisteredFont(family: String, weight: Int, italic: Boolean): RegisteredFontRecord? {
        synchronized(lock) {
            var best: RegisteredFontRecord? = null
            var bestScore = Int.MAX_VALUE
            for (rec in registeredFonts) {
                if (rec.family != family) continue
                val score = (if (rec.italic == italic) 0 else 1000) + abs(rec.weight - weight)
                if (score < bestScore) {
                    bestScore = score
                    best = rec
                }
            }
            return best
        }
    }

    private fun unwrapWoffIfNeeded(bytes: ByteArray): ByteArray? {
        if (bytes.size < 44) return null
        val sig = u32(bytes, 0)
        // 'wOFF' = 0x774F4646
        if (sig != 0x774F4646) return null
        val flavor = u32(bytes, 4)
        val numTables = u16(bytes, 12)
        if (numTables <= 0 || bytes.size < 44 + numTables * 20) return null

        data class WoffEntry(
            val tag: ByteArray,
            val offset: Int,
            val compLength: Int,
            val origLength: Int,
            val checksum: Int
        )

        val entries = ArrayList<WoffEntry>(numTables)
        for (i in 0 until numTables) {
            val rec = 44 + i * 20
            val tag = bytes.copyOfRange(rec, rec + 4)
            val off = u32(bytes, rec + 4)
            val compLen = u32(bytes, rec + 8)
            val origLen = u32(bytes, rec + 12)
            val csum = u32(bytes, rec + 16)
            if (off < 0 || compLen < 0 || origLen < 0 || off + compLen > bytes.size) return null
            entries.add(WoffEntry(tag, off, compLen, origLen, csum))
        }

        val headerSize = 12 + numTables * 16
        var searchRange = 16
        var entrySelector = 0
        while (searchRange * 2 <= numTables) {
            searchRange *= 2
            entrySelector++
        }
        val rangeShift = numTables * 16 - searchRange

        val out = ByteArrayOutputStream(headerSize + entries.sumOf { (it.origLength + 3) and -4 })
        fun writeU16(v: Int) {
            out.write((v ushr 8) and 0xFF)
            out.write(v and 0xFF)
        }
        fun writeU32(v: Int) {
            out.write((v ushr 24) and 0xFF)
            out.write((v ushr 16) and 0xFF)
            out.write((v ushr 8) and 0xFF)
            out.write(v and 0xFF)
        }

        writeU32(flavor)
        writeU16(numTables)
        writeU16(searchRange)
        writeU16(entrySelector)
        writeU16(rangeShift)

        var dataOffset = headerSize
        val tablePayloads = ArrayList<ByteArray>(numTables)
        for (entry in entries) {
            val rawTable = if (entry.compLength == entry.origLength) {
                bytes.copyOfRange(entry.offset, entry.offset + entry.compLength)
            } else {
                val inflater = Inflater()
                try {
                    inflater.setInput(bytes, entry.offset, entry.compLength)
                    val decoded = ByteArray(entry.origLength)
                    var total = 0
                    while (!inflater.finished() && total < decoded.size) {
                        val n = inflater.inflate(decoded, total, decoded.size - total)
                        if (n == 0) {
                            if (inflater.needsInput()) break
                        } else {
                            total += n
                        }
                    }
                    decoded
                } catch (_: DataFormatException) {
                    return null
                } finally {
                    inflater.end()
                }
            }
            out.write(entry.tag)
            writeU32(entry.checksum)
            writeU32(dataOffset)
            writeU32(entry.origLength)
            tablePayloads.add(rawTable)
            dataOffset += (rawTable.size + 3) and -4
        }

        for (payload in tablePayloads) {
            out.write(payload)
            val pad = (4 - (payload.size and 3)) and 3
            repeat(pad) { out.write(0) }
        }
        return out.toByteArray()
    }

    private fun baselineShift(baseline: ImageBufferTextBaseline, metrics: FontLineMetrics): Float =
        when (baseline) {
            ImageBufferTextBaseline.TOP -> metrics.ascent * 0.92f
            ImageBufferTextBaseline.HANGING -> metrics.ascent * 0.80f
            ImageBufferTextBaseline.MIDDLE -> (metrics.ascent - metrics.descent) * 0.5f
            ImageBufferTextBaseline.IDEOGRAPHIC -> -metrics.descent * 0.72f
            ImageBufferTextBaseline.BOTTOM -> -metrics.descent
            ImageBufferTextBaseline.ALPHABETIC -> 0f
        }

    private fun applySmallCaps(text: String, variant: ImageBufferFontVariantCaps): String = when (variant) {
        ImageBufferFontVariantCaps.ALL_SMALL_CAPS -> text.uppercase()
        else -> text
    }

    private fun normalizeFamilyToken(raw: String): String =
        raw.trim().trim('\'', '"').trim().lowercase()

    private fun u16(bytes: ByteArray, off: Int): Int =
        ((bytes[off].toInt() and 0xFF) shl 8) or (bytes[off + 1].toInt() and 0xFF)

    private fun u32(bytes: ByteArray, off: Int): Int =
        ((bytes[off].toInt() and 0xFF) shl 24) or
            ((bytes[off + 1].toInt() and 0xFF) shl 16) or
            ((bytes[off + 2].toInt() and 0xFF) shl 8) or
            (bytes[off + 3].toInt() and 0xFF)
}
