package com.nexustools.genericui.ext.imageprocessing.context2d

import com.nexustools.genericui.style.color.RgbaColor
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure-Kotlin fallback font engine supporting SFNT (`TTF`/`OTF`) table metrics extraction for
 * `@font-face` fonts, monospace/proportional `font-family` width selection, extended Unicode / CJK /
 * emoji advance widths, Latin-1 diacritic folding, and SDF glyph rasterization via
 * [ScalableVectorFontEngine].
 */
internal object FallbackPlatformFontEngine {

    private data class RegisteredSfntFont(
        val familyKey: String,
        val weight: Int,
        val italic: Boolean,
        val unitsPerEm: Int,
        val ascentUnits: Int,
        val descentUnits: Int,
        val lineGapUnits: Int,
        val advanceWidths: IntArray,
        val cmapCodeToGlyph: Map<Int, Int>
    )

    private data class FontFaceKey(
        val family: String,
        val weight: Int,
        val italic: Boolean
    )

    private val registeredFonts = linkedMapOf<FontFaceKey, RegisteredSfntFont>()

    fun registerFontFace(
        family: String,
        fontBytes: ByteArray,
        weight: Int = 400,
        italic: Boolean = false
    ): Boolean {
        val normFamily = normalizeFamilyToken(family)
        if (normFamily.isEmpty() || fontBytes.size < 12) return false
        val parsed = parseSfntFont(normFamily, fontBytes, weight.coerceIn(100, 900), italic) ?: return false
        registeredFonts[FontFaceKey(normFamily, parsed.weight, parsed.italic)] = parsed
        return true
    }

    fun clearRegisteredFontFaces() {
        registeredFonts.clear()
    }

    fun hasRegisteredFont(fontFamily: String, fontWeight: Int, italic: Boolean): Boolean =
        findRegisteredFont(fontFamily, fontWeight, italic) != null

    fun fontMetrics(
        fontFamily: String,
        fontSizePx: Float,
        fontWeight: Int,
        fontStyle: ImageBufferFontStyle,
        fontStretch: ImageBufferFontStretch
    ): FontLineMetrics {
        val safeSize = fontSizePx.coerceAtLeast(1f)
        val sfnt = findRegisteredFont(fontFamily, fontWeight, fontStyle != ImageBufferFontStyle.NORMAL)
        if (sfnt != null && sfnt.unitsPerEm > 0) {
            val scale = safeSize / sfnt.unitsPerEm.toFloat()
            val ascent = (sfnt.ascentUnits * scale).coerceAtLeast(safeSize * 0.5f)
            val descent = (abs(sfnt.descentUnits) * scale).coerceAtLeast(safeSize * 0.1f)
            val leading = max(0f, sfnt.lineGapUnits * scale)
            return FontLineMetrics(
                ascent = ascent,
                descent = descent,
                leading = leading,
                xHeight = safeSize * 0.52f,
                capHeight = safeSize * 0.72f
            )
        }
        return FontLineMetrics(
            ascent = safeSize * 0.88f,
            descent = safeSize * 0.24f,
            leading = safeSize * 0.08f,
            xHeight = safeSize * 0.52f,
            capHeight = safeSize * 0.72f
        )
    }

    fun measureText(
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
        val stretchScale = stretchFactor(fontStretch)
        val isMono = isMonospaceFamily(fontFamily)
        val sfnt = findRegisteredFont(fontFamily, fontWeight, fontStyle != ImageBufferFontStyle.NORMAL)
        val metrics = fontMetrics(fontFamily, safeSize, fontWeight, fontStyle, fontStretch)

        if (text.isEmpty()) {
            val baselineOffset = baselineShift(textBaseline, metrics, safeSize)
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

        val effectiveText = applySmallCaps(text, fontVariantCaps)
        var totalWidth = 0f
        var idx = 0
        var glyphCount = 0
        while (idx < effectiveText.length) {
            val cp = codePointAt(effectiveText, idx)
            val charLen = if (cp > 0xFFFF) 2 else 1
            if (glyphCount > 0) {
                totalWidth += letterSpacingPx
            }
            totalWidth += measureCodePointAdvance(cp, safeSize, stretchScale, isMono, sfnt)
            if (cp == ' '.code) {
                totalWidth += wordSpacingPx
            }
            glyphCount++
            idx += charLen
        }

        val alignOffset = when (textAlign) {
            ImageBufferTextAlign.CENTER -> totalWidth * 0.5f
            ImageBufferTextAlign.RIGHT, ImageBufferTextAlign.END -> totalWidth
            else -> 0f
        }
        val baselineOffset = baselineShift(textBaseline, metrics, safeSize)
        return ImageBufferTextMetrics(
            width = totalWidth,
            actualBoundingBoxLeft = alignOffset,
            actualBoundingBoxRight = totalWidth - alignOffset,
            fontBoundingBoxAscent = metrics.ascent + baselineOffset,
            fontBoundingBoxDescent = metrics.descent - baselineOffset,
            actualBoundingBoxAscent = metrics.ascent * 0.92f + baselineOffset,
            actualBoundingBoxDescent = metrics.descent * 0.85f - baselineOffset,
            emHeightAscent = safeSize * 0.82f + baselineOffset,
            emHeightDescent = safeSize * 0.18f - baselineOffset,
            hangingBaseline = metrics.ascent * 0.82f + baselineOffset,
            alphabeticBaseline = baselineOffset,
            ideographicBaseline = -metrics.descent + baselineOffset
        )
    }

    fun renderText(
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
        val isMono = isMonospaceFamily(fontFamily)
        val sfnt = findRegisteredFont(fontFamily, fontWeight, fontStyle != ImageBufferFontStyle.NORMAL)
        val metrics = fontMetrics(fontFamily, safeSize, fontWeight, fontStyle, fontStretch)
        val stretchScale = stretchFactor(fontStretch)
        val effectiveText = applySmallCaps(text, fontVariantCaps)

        val measured = measureText(
            text = effectiveText,
            fontFamily = fontFamily,
            fontSizePx = safeSize,
            fontWeight = fontWeight,
            fontStyle = fontStyle,
            fontStretch = fontStretch,
            fontVariantCaps = ImageBufferFontVariantCaps.NORMAL,
            letterSpacingPx = letterSpacingPx,
            wordSpacingPx = wordSpacingPx,
            textAlign = textAlign,
            textBaseline = textBaseline
        )
        val rawWidth = measured.width
        val maxWScale = if (maxWidth != null && maxWidth > 0f && rawWidth > maxWScaleThreshold(maxWidth)) {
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
            ImageBufferTextAlign.CENTER -> x - (rawWidth * maxWScale) * 0.5f
            ImageBufferTextAlign.RIGHT -> x - (rawWidth * maxWScale)
            else -> x
        }
        val baselineOffset = baselineShift(textBaseline, metrics, safeSize)
        val baselineLocalY = y + baselineOffset

        // Delegate ASCII-mappable characters in contiguous chunks to ScalableVectorFontEngine when no
        // non-ASCII complex glyph overrides are needed, and render extended Unicode (CJK/Emoji/etc.)
        // directly so every character occupies its exact proportional/monospace cell.
        val hasOnlyBasicAsciiOrKnown = effectiveText.all { ch ->
            val code = ch.code
            code < 128 || ch in knownExtendedSymbols || foldLatinDiacritic(ch) != ch
        }
        if (hasOnlyBasicAsciiOrKnown && !isMono && sfnt == null) {
            val folded = buildString(effectiveText.length) {
                for (ch in effectiveText) {
                    append(foldLatinDiacritic(ch))
                }
            }
            ScalableVectorFontEngine.renderText(
                text = folded,
                x = x,
                y = y,
                maxWidth = maxWidth,
                fontSizePx = safeSize,
                fontWeight = fontWeight,
                fontStyle = fontStyle,
                fontStretch = fontStretch,
                fontVariantCaps = ImageBufferFontVariantCaps.NORMAL,
                letterSpacingPx = letterSpacingPx,
                wordSpacingPx = wordSpacingPx,
                textAlign = textAlign,
                textBaseline = textBaseline,
                direction = direction,
                transform = transform,
                strokeMode = strokeMode,
                strokeLineWidth = strokeLineWidth,
                antialias = antialias,
                shadowBlur = shadowBlur,
                shadowColor = shadowColor,
                shadowOffsetX = shadowOffsetX,
                shadowOffsetY = shadowOffsetY,
                surfaceWidth = surfaceWidth,
                surfaceHeight = surfaceHeight,
                pixelBlender = plotPixel
            )
            return
        }

        // Render per-codepoint with exact width advance and shadow support
        val italicShift = if (fontStyle != ImageBufferFontStyle.NORMAL) safeSize * 0.12f else 0f
        val drawShadow = shadowColor.a > 0 && (shadowBlur > 0f || shadowOffsetX != 0f || shadowOffsetY != 0f)
        if (drawShadow) {
            renderGlyphRunPass(
                text = effectiveText,
                startLocalX = startLocalX,
                baselineLocalY = baselineLocalY,
                safeSize = safeSize,
                stretchScale = stretchScale * maxWScale,
                isMono = isMono,
                sfnt = sfnt,
                fontWeight = fontWeight,
                fontStyle = fontStyle,
                letterSpacingPx = letterSpacingPx,
                wordSpacingPx = wordSpacingPx,
                transform = transform,
                strokeMode = strokeMode,
                strokeLineWidth = strokeLineWidth,
                antialias = antialias,
                isShadow = true,
                shadowOffsetX = shadowOffsetX,
                shadowOffsetY = shadowOffsetY,
                surfaceWidth = surfaceWidth,
                surfaceHeight = surfaceHeight,
                plotPixel = plotPixel
            )
        }
        renderGlyphRunPass(
            text = effectiveText,
            startLocalX = startLocalX,
            baselineLocalY = baselineLocalY,
            safeSize = safeSize,
            stretchScale = stretchScale * maxWScale,
            isMono = isMono,
            sfnt = sfnt,
            fontWeight = fontWeight,
            fontStyle = fontStyle,
            letterSpacingPx = letterSpacingPx,
            wordSpacingPx = wordSpacingPx,
            transform = transform,
            strokeMode = strokeMode,
            strokeLineWidth = strokeLineWidth,
            antialias = antialias,
            isShadow = false,
            shadowOffsetX = 0f,
            shadowOffsetY = 0f,
            surfaceWidth = surfaceWidth,
            surfaceHeight = surfaceHeight,
            plotPixel = plotPixel
        )
    }

    private fun renderGlyphRunPass(
        text: String,
        startLocalX: Float,
        baselineLocalY: Float,
        safeSize: Float,
        stretchScale: Float,
        isMono: Boolean,
        sfnt: RegisteredSfntFont?,
        fontWeight: Int,
        fontStyle: ImageBufferFontStyle,
        letterSpacingPx: Float,
        wordSpacingPx: Float,
        transform: ImageBufferMatrix2D,
        strokeMode: Boolean,
        strokeLineWidth: Float,
        antialias: Boolean,
        isShadow: Boolean,
        shadowOffsetX: Float,
        shadowOffsetY: Float,
        surfaceWidth: Int,
        surfaceHeight: Int,
        plotPixel: (px: Int, py: Int, coverage: Float, isShadow: Boolean, localX: Float, localY: Float) -> Unit
    ) {
        var cursorX = startLocalX
        var idx = 0
        var glyphIdx = 0
        while (idx < text.length) {
            val cp = codePointAt(text, idx)
            val charLen = if (cp > 0xFFFF) 2 else 1
            if (glyphIdx > 0) cursorX += letterSpacingPx
            val advance = measureCodePointAdvance(cp, safeSize, stretchScale, isMono, sfnt)
            if (cp == ' '.code || cp == '\t'.code || cp == '\n'.code || cp == '\r'.code || isZeroWidth(cp)) {
                cursorX += advance + if (cp == ' '.code) wordSpacingPx else 0f
                glyphIdx++
                idx += charLen
                continue
            }
            val ch = cp.toChar()
            val folded = if (cp <= 0xFFFF) foldLatinDiacritic(ch) else ch
            if (folded.code < 128 || folded in knownExtendedSymbols) {
                ScalableVectorFontEngine.renderText(
                    text = folded.toString(),
                    x = cursorX + shadowOffsetX,
                    y = baselineLocalY + shadowOffsetY,
                    maxWidth = null,
                    fontSizePx = safeSize,
                    fontWeight = fontWeight,
                    fontStyle = fontStyle,
                    fontStretch = ImageBufferFontStretch.NORMAL,
                    fontVariantCaps = ImageBufferFontVariantCaps.NORMAL,
                    letterSpacingPx = 0f,
                    wordSpacingPx = 0f,
                    textAlign = ImageBufferTextAlign.LEFT,
                    textBaseline = ImageBufferTextBaseline.ALPHABETIC,
                    direction = ImageBufferTextDirection.LTR,
                    transform = transform,
                    strokeMode = strokeMode,
                    strokeLineWidth = strokeLineWidth,
                    antialias = antialias,
                    shadowBlur = 0f,
                    shadowColor = RgbaColor.TRANSPARENT,
                    shadowOffsetX = 0f,
                    shadowOffsetY = 0f,
                    surfaceWidth = surfaceWidth,
                    surfaceHeight = surfaceHeight
                ) { px, py, cov, _, lx, ly ->
                    plotPixel(px, py, cov, isShadow, lx, ly)
                }
            } else {
                // Render stylized fallback glyph box/stroke for CJK/Emoji/unmapped Unicode codepoints
                rasterizeFallbackUnicodeCell(
                    codePoint = cp,
                    cellX = cursorX + shadowOffsetX,
                    baselineY = baselineLocalY + shadowOffsetY,
                    cellW = advance,
                    fontSizePx = safeSize,
                    transform = transform,
                    isShadow = isShadow,
                    surfaceWidth = surfaceWidth,
                    surfaceHeight = surfaceHeight,
                    plotPixel = plotPixel
                )
            }
            cursorX += advance
            glyphIdx++
            idx += charLen
        }
    }

    private fun rasterizeFallbackUnicodeCell(
        codePoint: Int,
        cellX: Float,
        baselineY: Float,
        cellW: Float,
        fontSizePx: Float,
        transform: ImageBufferMatrix2D,
        isShadow: Boolean,
        surfaceWidth: Int,
        surfaceHeight: Int,
        plotPixel: (px: Int, py: Int, coverage: Float, isShadow: Boolean, localX: Float, localY: Float) -> Unit
    ) {
        val boxPadX = max(1f, cellW * 0.14f)
        val x0 = cellX + boxPadX
        val x1 = cellX + max(boxPadX + 1f, cellW - boxPadX)
        val y0 = baselineY - fontSizePx * 0.78f
        val y1 = baselineY + fontSizePx * 0.08f
        val strokeT = max(1f, fontSizePx * 0.08f)

        val corners = floatArrayOf(
            x0, y0,
            x1, y0,
            x1, y1,
            x0, y1
        )
        var dMinX = Float.POSITIVE_INFINITY
        var dMinY = Float.POSITIVE_INFINITY
        var dMaxX = Float.NEGATIVE_INFINITY
        var dMaxY = Float.NEGATIVE_INFINITY
        for (i in 0 until 4) {
            val (tx, ty) = transform.transformPoint(corners[i * 2], corners[i * 2 + 1])
            dMinX = min(dMinX, tx)
            dMinY = min(dMinY, ty)
            dMaxX = max(dMaxX, tx)
            dMaxY = max(dMaxY, ty)
        }
        val minPx = floor(dMinX).toInt().coerceIn(0, surfaceWidth - 1)
        val minPy = floor(dMinY).toInt().coerceIn(0, surfaceHeight - 1)
        val maxPx = ceil(dMaxX).toInt().coerceIn(0, surfaceWidth - 1)
        val maxPy = ceil(dMaxY).toInt().coerceIn(0, surfaceHeight - 1)
        val inv = transform.invert() ?: ImageBufferMatrix2D.IDENTITY
        val isWide = isWideUnicode(codePoint)

        for (py in minPy..maxPy) {
            for (px in minPx..maxPx) {
                val (lx, ly) = inv.transformPoint(px + 0.5f, py + 0.5f)
                if (lx in x0..x1 && ly in y0..y1) {
                    val onFrame = (lx - x0 < strokeT || x1 - lx < strokeT || ly - y0 < strokeT || y1 - ly < strokeT)
                    val onCross = isWide && (abs((lx - (x0 + x1) * 0.5f)) < strokeT * 0.6f || abs((ly - (y0 + y1) * 0.5f)) < strokeT * 0.6f)
                    if (onFrame || onCross) {
                        plotPixel(px, py, 0.85f, isShadow, lx, ly)
                    }
                }
            }
        }
    }

    private fun maxWScaleThreshold(maxWidth: Float): Float = maxWidth

    private fun measureCodePointAdvance(
        cp: Int,
        fontSizePx: Float,
        stretchScale: Float,
        isMono: Boolean,
        sfnt: RegisteredSfntFont?
    ): Float {
        if (isZeroWidth(cp)) return 0f
        if (cp == '\n'.code || cp == '\r'.code) return 0f
        if (cp == '\t'.code) return fontSizePx * 2.4f * stretchScale
        if (sfnt != null && sfnt.unitsPerEm > 0) {
            val gid = sfnt.cmapCodeToGlyph[cp]
            if (gid != null && gid in sfnt.advanceWidths.indices) {
                val advUnits = sfnt.advanceWidths[gid]
                if (advUnits > 0) {
                    return advUnits * (fontSizePx / sfnt.unitsPerEm.toFloat()) * stretchScale
                }
            }
        }
        if (isMono) {
            val unit = if (isWideUnicode(cp)) 1.0f else 0.60f
            return fontSizePx * unit * stretchScale
        }
        if (isWideUnicode(cp)) {
            return fontSizePx * 1.0f * stretchScale
        }
        if (cp < 128) {
            val ch = cp.toChar()
            return ScalableVectorFontEngine.measureText(
                text = ch.toString(),
                fontSizePx = fontSizePx,
                fontStretch = ImageBufferFontStretch.NORMAL
            ).width * stretchScale
        }
        val folded = if (cp <= 0xFFFF) foldLatinDiacritic(cp.toChar()) else null
        if (folded != null && folded.code < 128) {
            return ScalableVectorFontEngine.measureText(
                text = folded.toString(),
                fontSizePx = fontSizePx
            ).width * stretchScale
        }
        return when (cp) {
            in 0x00A0..0x00FF -> fontSizePx * 0.54f * stretchScale
            in 0x2000..0x206F -> fontSizePx * 0.45f * stretchScale
            in 0x2500..0x259F -> fontSizePx * 0.62f * stretchScale
            else -> fontSizePx * 0.60f * stretchScale
        }
    }

    private fun baselineShift(baseline: ImageBufferTextBaseline, metrics: FontLineMetrics, fontSizePx: Float): Float =
        when (baseline) {
            ImageBufferTextBaseline.TOP -> metrics.ascent * 0.92f
            ImageBufferTextBaseline.HANGING -> metrics.ascent * 0.80f
            ImageBufferTextBaseline.MIDDLE -> (metrics.ascent - metrics.descent) * 0.5f
            ImageBufferTextBaseline.IDEOGRAPHIC -> -metrics.descent * 0.72f
            ImageBufferTextBaseline.BOTTOM -> -metrics.descent
            ImageBufferTextBaseline.ALPHABETIC -> 0f
        }

    private fun stretchFactor(stretch: ImageBufferFontStretch): Float = when (stretch) {
        ImageBufferFontStretch.ULTRA_CONDENSED -> 0.50f
        ImageBufferFontStretch.EXTRA_CONDENSED -> 0.625f
        ImageBufferFontStretch.CONDENSED -> 0.75f
        ImageBufferFontStretch.SEMI_CONDENSED -> 0.875f
        ImageBufferFontStretch.NORMAL -> 1.0f
        ImageBufferFontStretch.SEMI_EXPANDED -> 1.125f
        ImageBufferFontStretch.EXPANDED -> 1.25f
        ImageBufferFontStretch.EXTRA_EXPANDED -> 1.50f
        ImageBufferFontStretch.ULTRA_EXPANDED -> 2.0f
    }

    private fun applySmallCaps(text: String, variant: ImageBufferFontVariantCaps): String = when (variant) {
        ImageBufferFontVariantCaps.ALL_SMALL_CAPS -> text.uppercase()
        else -> text
    }

    private fun isMonospaceFamily(fontFamily: String): Boolean {
        val tokens = fontFamily.split(',').map { normalizeFamilyToken(it) }
        val primary = tokens.firstOrNull().orEmpty()
        return primary == "monospace" || primary == "courier" || primary == "courier new" ||
            primary == "consolas" || primary == "monaco" || primary == "menlo" ||
            primary == "fira code" || primary == "jetbrains mono" || primary == "ui-monospace"
    }

    private fun findRegisteredFont(fontFamily: String, weight: Int, italic: Boolean): RegisteredSfntFont? {
        if (registeredFonts.isEmpty()) return null
        val candidates = fontFamily.split(',').map { normalizeFamilyToken(it) }.filter { it.isNotEmpty() }
        for (family in candidates) {
            var best: RegisteredSfntFont? = null
            var bestScore = Int.MAX_VALUE
            for ((key, font) in registeredFonts) {
                if (key.family != family) continue
                val italicPenalty = if (key.italic == italic) 0 else 1000
                val weightDiff = abs(key.weight - weight)
                val score = italicPenalty + weightDiff
                if (score < bestScore) {
                    bestScore = score
                    best = font
                }
            }
            if (best != null) return best
        }
        return null
    }

    private fun normalizeFamilyToken(raw: String): String =
        raw.trim().trim('\'', '"').trim().lowercase()

    private fun codePointAt(str: String, index: Int): Int {
        val c1 = str[index]
        if (c1.isHighSurrogate() && index + 1 < str.length) {
            val c2 = str[index + 1]
            if (c2.isLowSurrogate()) {
                return ((c1.code - 0xD800) shl 10) + (c2.code - 0xDC00) + 0x10000
            }
        }
        return c1.code
    }

    private fun isZeroWidth(cp: Int): Boolean =
        cp in 0x200B..0x200D || cp == 0xFEFF || cp in 0x0300..0x036F

    private fun isWideUnicode(cp: Int): Boolean =
        cp in 0x1100..0x11FF ||
            cp in 0x2E80..0x9FFF ||
            cp in 0xAC00..0xD7AF ||
            cp in 0xF900..0xFAFF ||
            cp in 0xFE10..0xFE6F ||
            cp in 0xFF00..0xFF60 ||
            cp in 0x1F300..0x1FAFF

    private val knownExtendedSymbols = setOf('•', '▶', '▼', '◀', '▲', '✓', '×', '—', '–', '…', 'Δ')

    private fun foldLatinDiacritic(ch: Char): Char = when (ch) {
        'À', 'Á', 'Â', 'Ã', 'Ä', 'Å' -> 'A'
        'à', 'á', 'â', 'ã', 'ä', 'å' -> 'a'
        'Ç' -> 'C'
        'ç' -> 'c'
        'È', 'É', 'Ê', 'Ë' -> 'E'
        'è', 'é', 'ê', 'ë' -> 'e'
        'Ì', 'Í', 'Î', 'Ï' -> 'I'
        'ì', 'í', 'î', 'ï' -> 'i'
        'Ñ' -> 'N'
        'ñ' -> 'n'
        'Ò', 'Ó', 'Ô', 'Õ', 'Ö', 'Ø' -> 'O'
        'ò', 'ó', 'ô', 'õ', 'ö', 'ø' -> 'o'
        'Ù', 'Ú', 'Û', 'Ü' -> 'U'
        'ù', 'ú', 'û', 'ü' -> 'u'
        'Ý', 'Ÿ' -> 'Y'
        'ý', 'ÿ' -> 'y'
        'Ž' -> 'Z'
        'ž' -> 'z'
        'Š' -> 'S'
        'š' -> 's'
        '\u00A0' -> ' '
        '‘', '’' -> '\''
        '“', '”' -> '"'
        '−' -> '-'
        else -> ch
    }

    /**
     * Minimal pure-Kotlin SFNT (TTF / OTF) binary table parser reading `head`, `hhea`, `hmtx`,
     * `maxp`, and `cmap` (subtable formats 4 and 12) for `@font-face` metrics on non-JVM targets.
     */
    private fun parseSfntFont(
        familyKey: String,
        bytes: ByteArray,
        weight: Int,
        italic: Boolean
    ): RegisteredSfntFont? {
        if (bytes.size < 12) return null
        val sfntVersion = u32(bytes, 0)
        // TrueType 0x00010000, 'true' 0x74727565, 'OTTO' 0x4F54544F
        if (sfntVersion != 0x00010000 && sfntVersion != 0x74727565 && sfntVersion != 0x4F54544F) {
            return null
        }
        val numTables = u16(bytes, 4)
        if (numTables <= 0 || bytes.size < 12 + numTables * 16) return null

        val tables = hashMapOf<String, IntRange>()
        for (i in 0 until numTables) {
            val rec = 12 + i * 16
            val tag = buildString(4) {
                for (b in 0 until 4) append((bytes[rec + b].toInt() and 0xFF).toChar())
            }
            val offset = u32(bytes, rec + 8)
            val length = u32(bytes, rec + 12)
            if (offset >= 0 && length >= 0 && offset + length <= bytes.size) {
                tables[tag] = offset until (offset + length)
            }
        }

        val head = tables["head"] ?: return null
        val hhea = tables["hhea"] ?: return null
        if (head.first + 54 > head.last + 1 || hhea.first + 36 > hhea.last + 1) return null

        val unitsPerEm = u16(bytes, head.first + 18).coerceAtLeast(16)
        val ascent = s16(bytes, hhea.first + 4)
        val descent = s16(bytes, hhea.first + 6)
        val lineGap = s16(bytes, hhea.first + 8)
        val numHMetrics = u16(bytes, hhea.first + 34).coerceAtLeast(1)

        val numGlyphs = tables["maxp"]?.let { maxp ->
            if (maxp.first + 6 <= maxp.last + 1) u16(bytes, maxp.first + 4) else numHMetrics
        } ?: numHMetrics

        val advanceWidths = IntArray(max(numGlyphs, numHMetrics))
        tables["hmtx"]?.let { hmtx ->
            var lastAdv = 0
            for (g in 0 until min(numHMetrics, advanceWidths.size)) {
                val off = hmtx.first + g * 4
                if (off + 2 <= hmtx.last + 1) {
                    lastAdv = u16(bytes, off)
                    advanceWidths[g] = lastAdv
                }
            }
            for (g in numHMetrics until advanceWidths.size) {
                advanceWidths[g] = lastAdv
            }
        }

        val cmapMap = hashMapOf<Int, Int>()
        tables["cmap"]?.let { cmap ->
            if (cmap.first + 4 <= cmap.last + 1) {
                val numSubtables = u16(bytes, cmap.first + 2)
                var chosenSubOffset = -1
                var chosenFormat = -1
                for (i in 0 until numSubtables) {
                    val rec = cmap.first + 4 + i * 8
                    if (rec + 8 > cmap.last + 1) break
                    val platformId = u16(bytes, rec)
                    val encodingId = u16(bytes, rec + 2)
                    val relOff = u32(bytes, rec + 4)
                    val subOff = cmap.first + relOff
                    if (subOff + 2 > cmap.last + 1) continue
                    val fmt = u16(bytes, subOff)
                    val isUnicode = platformId == 0 || (platformId == 3 && (encodingId == 1 || encodingId == 10))
                    if (isUnicode && (fmt == 12 || (fmt == 4 && chosenFormat != 12))) {
                        chosenSubOffset = subOff
                        chosenFormat = fmt
                    }
                }
                if (chosenSubOffset >= 0 && chosenFormat == 4) {
                    parseCmapFormat4(bytes, chosenSubOffset, cmap.last + 1, cmapMap)
                } else if (chosenSubOffset >= 0 && chosenFormat == 12) {
                    parseCmapFormat12(bytes, chosenSubOffset, cmap.last + 1, cmapMap)
                }
            }
        }

        return RegisteredSfntFont(
            familyKey = familyKey,
            weight = weight,
            italic = italic,
            unitsPerEm = unitsPerEm,
            ascentUnits = ascent,
            descentUnits = descent,
            lineGapUnits = lineGap,
            advanceWidths = advanceWidths,
            cmapCodeToGlyph = cmapMap
        )
    }

    private fun parseCmapFormat4(bytes: ByteArray, start: Int, limit: Int, out: MutableMap<Int, Int>) {
        if (start + 14 > limit) return
        val segCountX2 = u16(bytes, start + 6)
        val segCount = segCountX2 / 2
        val endCodeStart = start + 14
        val startCodeStart = endCodeStart + segCount * 2 + 2
        val idDeltaStart = startCodeStart + segCount * 2
        val idRangeOffsetStart = idDeltaStart + segCount * 2
        if (idRangeOffsetStart + segCount * 2 > limit) return
        for (i in 0 until segCount) {
            val endCode = u16(bytes, endCodeStart + i * 2)
            val startCode = u16(bytes, startCodeStart + i * 2)
            if (startCode == 0xFFFF && endCode == 0xFFFF) continue
            val idDelta = s16(bytes, idDeltaStart + i * 2)
            val idRangeOffPos = idRangeOffsetStart + i * 2
            val idRangeOff = u16(bytes, idRangeOffPos)
            for (c in startCode..min(endCode, 0xFFFE)) {
                val gid = if (idRangeOff == 0) {
                    (c + idDelta) and 0xFFFF
                } else {
                    val glyphIndexPos = idRangeOffPos + idRangeOff + (c - startCode) * 2
                    if (glyphIndexPos + 2 <= limit) {
                        val raw = u16(bytes, glyphIndexPos)
                        if (raw != 0) (raw + idDelta) and 0xFFFF else 0
                    } else 0
                }
                if (gid != 0) out[c] = gid
            }
        }
    }

    private fun parseCmapFormat12(bytes: ByteArray, start: Int, limit: Int, out: MutableMap<Int, Int>) {
        if (start + 16 > limit) return
        val numGroups = u32(bytes, start + 12)
        val groupsStart = start + 16
        for (i in 0 until min(numGroups, 4096)) {
            val pos = groupsStart + i * 12
            if (pos + 12 > limit) break
            val startChar = u32(bytes, pos)
            val endChar = u32(bytes, pos + 4)
            val startGlyph = u32(bytes, pos + 8)
            val cappedEnd = min(endChar, startChar + 4096)
            for (c in startChar..cappedEnd) {
                out[c] = startGlyph + (c - startChar)
            }
        }
    }

    private fun u16(bytes: ByteArray, off: Int): Int =
        ((bytes[off].toInt() and 0xFF) shl 8) or (bytes[off + 1].toInt() and 0xFF)

    private fun s16(bytes: ByteArray, off: Int): Int {
        val v = u16(bytes, off)
        return if (v >= 0x8000) v - 0x10000 else v
    }

    private fun u32(bytes: ByteArray, off: Int): Int =
        ((bytes[off].toInt() and 0xFF) shl 24) or
            ((bytes[off + 1].toInt() and 0xFF) shl 16) or
            ((bytes[off + 2].toInt() and 0xFF) shl 8) or
            (bytes[off + 3].toInt() and 0xFF)
}
