package com.nexustools.genericui.ext.alien.impl

import com.nexustools.genericui.ext.alien.AlienBootstrapPainter
import com.nexustools.genericui.ext.alien.AlienRenderSession
import com.nexustools.genericui.ext.alien.AlienWidgetNode
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontStyle
import com.nexustools.genericui.ext.imageprocessing.context2d.PlatformFontEngine
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.nativeimpl.typography.TextNativeImpl
import kotlin.math.ceil
import kotlin.math.max

/**
 * Self-rendered Bootstrap 5.3 typography component (`TextAlienImpl`) for `Text`, `Heading`, `Badge`,
 * and `Label`, implementing [TextNativeImpl].
 */
internal class TextAlienImpl(
    tagName: String = "span",
    componentClassPrefix: String = "",
    session: AlienRenderSession? = null
) : AlienImpl(
    componentClassPrefix = componentClassPrefix,
    tagName = tagName,
    session = session
), TextNativeImpl<Any?> {

    private var textValue: String = ""
    private var maxLinesValue: Int? = null

    init {
        node.intrinsicWidth = 0f
        node.intrinsicHeight = 22f
        node.customMeasure = { availW, _, style ->
            val effectiveFontPx = resolveHeadingFontSize(style.fontSizePx)
            val fontStyleEnum = if (style.italic) ImageBufferFontStyle.ITALIC else ImageBufferFontStyle.NORMAL
            val weight = if (node.tagName.startsWith("h")) maxOf(style.fontWeight, 500) else style.fontWeight
            val transformed = when (style.textTransform) {
                "uppercase" -> textValue.uppercase()
                "lowercase" -> textValue.lowercase()
                "capitalize" -> textValue.split(' ').joinToString(" ") { w ->
                    w.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
                }
                else -> textValue
            }
            val padH = style.padding.left + style.padding.right
            val padV = style.padding.top + style.padding.bottom
            val contentAvailW = if (availW > 0) (availW - padH).coerceAtLeast(1) else 0
            val measuredW = ceil(
                PlatformFontEngine.measureText(
                    text = transformed,
                    fontFamily = style.fontFamily,
                    fontSizePx = effectiveFontPx,
                    fontWeight = weight,
                    fontStyle = fontStyleEnum,
                    letterSpacingPx = style.letterSpacingPx,
                    wordSpacingPx = style.wordSpacingPx
                ).width
            ).toInt()
            val fm = PlatformFontEngine.fontMetrics(
                fontFamily = style.fontFamily,
                fontSizePx = effectiveFontPx,
                fontWeight = weight,
                fontStyle = fontStyleEnum
            )
            val naturalLineH = ceil(fm.lineHeight.coerceAtLeast(effectiveFontPx * 1.15f)).toInt()
            val lineH = style.lineHeightPx?.toInt()?.coerceAtLeast(effectiveFontPx.toInt())
                ?: max(naturalLineH, node.intrinsicHeight.toInt().coerceAtLeast(18))

            val noWrap = style.whiteSpace.equals("nowrap", ignoreCase = true) ||
                style.whiteSpace.equals("pre", ignoreCase = true)
            val lineCount = if (!noWrap && contentAvailW > 0 && measuredW > contentAvailW && transformed.isNotEmpty()) {
                var lines = 0
                for (para in transformed.split('\n')) {
                    val words = para.split(Regex("\\s+")).filter { it.isNotEmpty() }
                    if (words.isEmpty()) {
                        lines++
                        continue
                    }
                    var current = words[0]
                    lines++
                    for (idx in 1 until words.size) {
                        val cand = "$current ${words[idx]}"
                        val cw = PlatformFontEngine.measureText(
                            text = cand,
                            fontFamily = style.fontFamily,
                            fontSizePx = effectiveFontPx,
                            fontWeight = weight,
                            fontStyle = fontStyleEnum,
                            letterSpacingPx = style.letterSpacingPx,
                            wordSpacingPx = style.wordSpacingPx
                        ).width
                        if (cw <= contentAvailW.toFloat()) {
                            current = cand
                        } else {
                            lines++
                            current = words[idx]
                        }
                    }
                }
                lines.coerceAtLeast(1)
            } else {
                transformed.split('\n').size.coerceAtLeast(1)
            }
            val effectiveClamp = maxLinesValue ?: style.lineClamp
            val clampedLines = effectiveClamp?.let { lineCount.coerceAtMost(it.coerceAtLeast(1)) } ?: lineCount
            val rawOuterW = measuredW + padH
            val w = if (availW > 0) rawOuterW.coerceAtMost(availW) else rawOuterW.coerceAtLeast(node.intrinsicWidth.toInt().coerceAtLeast(1))
            val h = clampedLines * lineH + padV
            Size(w, h)
        }
        node.customPaint = { ctx, bounds, style ->
            val effectiveStyle = style.copy(
                fontSizePx = resolveHeadingFontSize(style.fontSizePx),
                fontWeight = if (node.tagName.startsWith("h")) maxOf(style.fontWeight, 500) else style.fontWeight
            )
            val inner = Rect(
                x = bounds.x + effectiveStyle.padding.left,
                y = bounds.y + effectiveStyle.padding.top,
                width = (bounds.width - effectiveStyle.padding.left - effectiveStyle.padding.right).coerceAtLeast(0),
                height = (bounds.height - effectiveStyle.padding.top - effectiveStyle.padding.bottom).coerceAtLeast(0)
            )
            AlienBootstrapPainter.paintText(
                ctx = ctx,
                text = textValue,
                contentBounds = inner,
                style = effectiveStyle,
                verticalCenter = true,
                maxLines = maxLinesValue
            )
        }
    }

    private fun resolveHeadingFontSize(basePx: Float): Float {
        if (node.computedStyle?.fontSize != null ||
            node.inlineComponentStyle?.fontSize != null ||
            node.lastResolvedVisualStyle?.let { it.fontSizePx != basePx } == true
        ) {
            return basePx
        }
        return when (node.tagName.lowercase()) {
            "h1" -> if (basePx == 16f || kotlin.math.abs(basePx - 32f) < 0.01f) 40f else basePx
            "h2" -> if (basePx == 16f || kotlin.math.abs(basePx - 24f) < 0.01f) 32f else basePx
            "h3" -> if (basePx == 16f || kotlin.math.abs(basePx - 18.72f) < 0.1f) 28f else basePx
            "h4" -> if (basePx == 16f) 24f else basePx
            "h5" -> if (basePx == 16f || kotlin.math.abs(basePx - 13.28f) < 0.1f) 20f else basePx
            "h6" -> 16f
            else -> basePx
        }
    }

    override fun setText(text: String) {
        if (textValue != text) {
            textValue = text
            node.textContentForSelector = text.isNotEmpty()
            node.markLayoutDirty()
            node.invalidateBounds()
        }
    }

    override fun getText(): String = textValue

    override fun setMaxLines(maxLines: Int?) {
        if (maxLinesValue != maxLines) {
            maxLinesValue = maxLines
            node.markLayoutDirty()
            node.invalidateBounds()
        }
    }

    override fun getMaxLines(): Int? = maxLinesValue
}
