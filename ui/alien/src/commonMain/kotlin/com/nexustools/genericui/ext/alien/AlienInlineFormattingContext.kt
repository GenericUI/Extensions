package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.enums.css.CssVerticalAlign
import com.nexustools.genericui.ext.imageprocessing.context2d.FontLineMetrics
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontStyle
import com.nexustools.genericui.ext.imageprocessing.context2d.PlatformFontEngine
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.nativeimpl.typography.TextNativeImpl
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * W3C CSS Inline Formatting Context (IFC) line-box builder & baseline alignment solver.
 *
 * Splits inline runs (`<span>`, `<a>`, `<strong>`, `<em>`, text nodes, `inline-block`, `br`, and
 * inline floats) into wrapped line boxes constrained by active BFC float exclusions, preserves
 * inter-element single-space boundaries per CSS Text Level 3, and computes per-line typographic
 * `maxAscent` / `maxDescent` for `baseline`, `middle`, `sub`, `super`, `text-top`, `text-bottom`,
 * `top`, and `bottom` alignment.
 */
internal object AlienInlineFormattingContext {

    data class FloatExclusion(
        val rect: Rect,
        val side: String
    )

    class BfcFloatTracker(
        val leftFloats: MutableList<Rect> = mutableListOf(),
        val rightFloats: MutableList<Rect> = mutableListOf()
    ) {
        fun addFloat(rect: Rect, side: String) {
            if (side == "right") rightFloats.add(rect) else leftFloats.add(rect)
        }

        fun clearY(clearMode: String, currentY: Int): Int {
            var y = currentY
            if (clearMode == "left" || clearMode == "both") {
                for (r in leftFloats) y = max(y, r.bottom)
            }
            if (clearMode == "right" || clearMode == "both") {
                for (r in rightFloats) y = max(y, r.bottom)
            }
            return y
        }

        fun availableBand(y0: Int, bandHeight: Int, containerLeft: Int, containerRight: Int): Pair<Int, Int> {
            val y1 = y0 + bandHeight.coerceAtLeast(1)
            var left = containerLeft
            var right = containerRight
            for (r in leftFloats) {
                if (r.bottom > y0 && r.y < y1) {
                    left = max(left, r.right)
                }
            }
            for (r in rightFloats) {
                if (r.bottom > y0 && r.y < y1) {
                    right = min(right, r.x)
                }
            }
            return left to max(left, right)
        }

        fun maxBottom(): Int {
            var m = 0
            for (r in leftFloats) m = max(m, r.bottom)
            for (r in rightFloats) m = max(m, r.bottom)
            return m
        }
    }

    private data class InlineRunBox(
        val node: AlienWidgetNode,
        val style: AlienResolvedVisualStyle,
        val size: Size,
        val ascent: Float,
        val descent: Float,
        val fontMetrics: FontLineMetrics,
        val trailingSpaceAdvance: Int,
        val isLineBreak: Boolean = false
    )

    data class InlineMeasureResult(
        val maxWidth: Int,
        val totalHeight: Int
    )

    fun measureInlineGroup(
        engine: AlienLayoutEngine,
        parentStyle: AlienResolvedVisualStyle,
        group: List<Pair<AlienWidgetNode, AlienResolvedVisualStyle>>,
        availWidth: Int,
        gapPx: Int
    ): InlineMeasureResult {
        if (group.isEmpty()) return InlineMeasureResult(0, 0)
        val lines = buildLineBoxes(engine, parentStyle, group, 0, 0, availWidth, gapPx, floatTracker = null)
        var maxW = 0
        var totalH = 0
        for ((idx, line) in lines.withIndex()) {
            maxW = max(maxW, line.contentWidth)
            totalH += line.lineHeight + (if (idx > 0) gapPx else 0)
        }
        return InlineMeasureResult(maxW, totalH)
    }

    fun arrangeInlineGroup(
        engine: AlienLayoutEngine,
        parentStyle: AlienResolvedVisualStyle,
        group: List<Pair<AlienWidgetNode, AlienResolvedVisualStyle>>,
        contentX: Int,
        startY: Int,
        contentW: Int,
        contentH: Int,
        gapPx: Int,
        floatTracker: BfcFloatTracker,
        updateTracker: AlienUpdateRegionTracker?
    ): Int {
        if (group.isEmpty()) return startY

        val parentMetrics = PlatformFontEngine.fontMetrics(
            fontFamily = parentStyle.fontFamily,
            fontSizePx = parentStyle.fontSizePx,
            fontWeight = parentStyle.fontWeight,
            fontStyle = if (parentStyle.italic) ImageBufferFontStyle.ITALIC else ImageBufferFontStyle.NORMAL
        )

        val lines = buildLineBoxes(
            engine = engine,
            parentStyle = parentStyle,
            group = group,
            contentX = contentX,
            startY = startY,
            contentW = contentW,
            gapPx = gapPx,
            floatTracker = floatTracker
        )

        var cursorY = startY
        for (line in lines) {
            // Re-evaluate float clearance if a line box contains clearing elements
            for (run in line.runs) {
                if (run.style.clearMode != "none") {
                    cursorY = floatTracker.clearY(run.style.clearMode, cursorY)
                }
            }

            val lineContentH = line.lineHeight
            val effectiveLineH = if (lines.size == 1 &&
                (parentStyle.verticalAlign == CssVerticalAlign.BOTTOM || parentStyle.verticalAlign == CssVerticalAlign.MIDDLE) &&
                contentH > lineContentH
            ) {
                contentH
            } else {
                lineContentH
            }

            val (bandLeft, bandRight) = floatTracker.availableBand(cursorY, effectiveLineH, contentX, contentX + contentW)
            val bandW = (bandRight - bandLeft).coerceAtLeast(0)

            // Place floats first so non-floated inline runs flow between float edges
            var leftFloatX = bandLeft
            var rightFloatX = bandRight
            var normalFlowW = 0
            for (run in line.runs) {
                if (run.style.floatMode == "none" && !run.isLineBreak) {
                    normalFlowW += run.size.width + run.style.margin.left + run.style.margin.right + run.trailingSpaceAdvance
                }
            }
            val effectiveNormalLeft = leftFloatX
            val remainingBandW = (rightFloatX - effectiveNormalLeft).coerceAtLeast(0)
            var normalX = when (parentStyle.textAlign) {
                "center" -> effectiveNormalLeft + ((remainingBandW - normalFlowW) / 2).coerceAtLeast(0)
                "right", "end" -> effectiveNormalLeft + (remainingBandW - normalFlowW).coerceAtLeast(0)
                else -> effectiveNormalLeft
            }

            val baselineOffsetFromTop = line.maxAscent
            for (run in line.runs) {
                if (run.isLineBreak) {
                    engine.arrangeNode(run.node, Rect(effectiveNormalLeft, cursorY, 0, 0), updateTracker)
                    continue
                }
                val cs = run.style
                val m = cs.margin
                val sz = run.size

                if (cs.floatMode == "left" || cs.floatMode == "right") {
                    val fx = if (cs.floatMode == "left") {
                        val x = leftFloatX + m.left
                        leftFloatX = x + sz.width + m.right
                        x
                    } else {
                        val x = rightFloatX - m.right - sz.width
                        rightFloatX = x - m.left
                        x
                    }
                    val fy = cursorY + m.top
                    val floatRect = Rect(fx, fy, sz.width, sz.height)
                    engine.arrangeNode(run.node, floatRect, updateTracker)
                    floatTracker.addFloat(
                        Rect(fx - m.left, fy - m.top, sz.width + m.left + m.right, sz.height + m.top + m.bottom),
                        cs.floatMode
                    )
                    // Shift normal cursor if left float overlaps starting normalX
                    if (cs.floatMode == "left" && normalX < leftFloatX) {
                        normalX = leftFloatX
                    }
                    continue
                }

                val alignMode = if (cs.verticalAlign != CssVerticalAlign.BASELINE) cs.verticalAlign else parentStyle.verticalAlign
                val cy = when (alignMode) {
                    CssVerticalAlign.TOP -> cursorY + m.top
                    CssVerticalAlign.BOTTOM -> cursorY + (effectiveLineH - sz.height - m.bottom).coerceAtLeast(m.top)
                    CssVerticalAlign.MIDDLE -> {
                        val baselineY = cursorY + baselineOffsetFromTop
                        val midTarget = baselineY - parentMetrics.xHeight * 0.5f - sz.height * 0.5f
                        midTarget.roundToInt().coerceIn(cursorY + m.top, max(cursorY + m.top, cursorY + effectiveLineH - sz.height - m.bottom))
                    }
                    CssVerticalAlign.SUB -> {
                        val shift = (parentStyle.fontSizePx * 0.22f).roundToInt()
                        cursorY + (baselineOffsetFromTop - run.ascent).roundToInt() + shift + m.top
                    }
                    CssVerticalAlign.SUPER -> {
                        val shift = (parentStyle.fontSizePx * 0.35f).roundToInt()
                        (cursorY + (baselineOffsetFromTop - run.ascent).roundToInt() - shift + m.top).coerceAtLeast(cursorY)
                    }
                    CssVerticalAlign.TEXT_TOP -> {
                        val baselineY = cursorY + baselineOffsetFromTop
                        (baselineY - parentMetrics.ascent).roundToInt() + m.top
                    }
                    CssVerticalAlign.TEXT_BOTTOM -> {
                        val baselineY = cursorY + baselineOffsetFromTop
                        (baselineY + parentMetrics.descent - sz.height).roundToInt() - m.bottom
                    }
                    CssVerticalAlign.BASELINE -> {
                        val baselineOffsetPx = (baselineOffsetFromTop - run.ascent).roundToInt().coerceAtLeast(0)
                        cursorY + m.top + baselineOffsetPx
                    }
                }

                val cx = normalX + m.left
                normalX = cx + sz.width + m.right + run.trailingSpaceAdvance
                engine.arrangeNode(run.node, Rect(cx, cy, sz.width, sz.height), updateTracker)
            }

            if (line.hasNormalFlow || line.hasLineBreak) {
                cursorY += effectiveLineH + gapPx
            }
        }
        return cursorY
    }

    private data class LineBox(
        val runs: MutableList<InlineRunBox> = mutableListOf(),
        var maxAscent: Float = 0f,
        var maxDescent: Float = 0f,
        var lineHeight: Int = 0,
        var contentWidth: Int = 0,
        var hasNormalFlow: Boolean = false,
        var hasLineBreak: Boolean = false
    )

    private fun buildLineBoxes(
        engine: AlienLayoutEngine,
        parentStyle: AlienResolvedVisualStyle,
        group: List<Pair<AlienWidgetNode, AlienResolvedVisualStyle>>,
        contentX: Int,
        startY: Int,
        contentW: Int,
        gapPx: Int,
        floatTracker: BfcFloatTracker?
    ): List<LineBox> {
        val lines = mutableListOf<LineBox>()
        var current = LineBox()
        var currentY = startY
        val allowWrap = !parentStyle.whiteSpace.equals("nowrap", ignoreCase = true) &&
            !parentStyle.whiteSpace.equals("pre", ignoreCase = true)

        fun finalizeLine(line: LineBox) {
            if (line.runs.isEmpty()) return
            var maxAsc = 0f
            var maxDesc = 0f
            var maxBoxH = 0
            for (r in line.runs) {
                if (r.isLineBreak) continue
                if (r.style.floatMode == "none") {
                    maxAsc = max(maxAsc, r.ascent + r.style.margin.top)
                    maxDesc = max(maxDesc, r.descent + r.style.margin.bottom)
                    maxBoxH = max(maxBoxH, r.size.height + r.style.margin.top + r.style.margin.bottom)
                } else {
                    maxBoxH = max(maxBoxH, r.size.height + r.style.margin.top + r.style.margin.bottom)
                }
            }
            line.maxAscent = maxAsc
            line.maxDescent = maxDesc
            line.lineHeight = max(maxBoxH, ceil(maxAsc + maxDesc).toInt())
        }

        for (index in group.indices) {
            val (c, cs) = group[index]
            if (c.tagName.equals("br", ignoreCase = true)) {
                current.runs.add(
                    InlineRunBox(
                        node = c,
                        style = cs,
                        size = Size(0, 0),
                        ascent = 0f,
                        descent = 0f,
                        fontMetrics = PlatformFontEngine.fontMetrics(cs.fontFamily, cs.fontSizePx, cs.fontWeight),
                        trailingSpaceAdvance = 0,
                        isLineBreak = true
                    )
                )
                current.hasLineBreak = true
                finalizeLine(current)
                lines.add(current)
                currentY += max(current.lineHeight, cs.fontSizePx.roundToInt()) + gapPx
                current = LineBox()
                continue
            }

            val bandRightDelta = if (floatTracker != null && contentW > 0) {
                val (bl, br) = floatTracker.availableBand(currentY, cs.fontSizePx.roundToInt(), contentX, contentX + contentW)
                (br - bl).coerceAtLeast(1)
            } else {
                contentW
            }

            val availForRun = if (bandRightDelta > 0) (bandRightDelta - current.contentWidth).coerceAtLeast(1) else bandRightDelta
            val isTextInline = c.ownerImpl is TextNativeImpl<*> && cs.widthCss == null && cs.display == "inline"

            val fm = PlatformFontEngine.fontMetrics(
                fontFamily = cs.fontFamily,
                fontSizePx = cs.fontSizePx,
                fontWeight = cs.fontWeight,
                fontStyle = if (cs.italic) ImageBufferFontStyle.ITALIC else ImageBufferFontStyle.NORMAL
            )

            // Re-measure wrappable inline text nodes against full band width when starting or tight
            var measured = Size(
                width = engine.resolveCssDimensionPx(cs.widthCss, bandRightDelta, cs.fontSizePx) ?: c.measuredSize.width,
                height = if (cs.aspectRatio != null && cs.aspectRatio > 0f && cs.heightCss == null) {
                    ((engine.resolveCssDimensionPx(cs.widthCss, bandRightDelta, cs.fontSizePx) ?: c.measuredSize.width) / cs.aspectRatio).roundToInt()
                } else {
                    engine.resolveCssDimensionPx(cs.heightCss, bandRightDelta, cs.fontSizePx) ?: c.measuredSize.height
                }
            )

            // Preserve CSS Text Level 3 inter-element collapsed single space when two adjacent inline text/inline spans have space semantics
            val nextPair = group.getOrNull(index + 1)
            val needsInterElementSpace = if (nextPair != null && !nextPair.first.tagName.equals("br", ignoreCase = true) && cs.floatMode == "none" && nextPair.second.floatMode == "none") {
                val curText = (c.ownerImpl as? TextNativeImpl<*>)?.getText()
                val nextText = (nextPair.first.ownerImpl as? TextNativeImpl<*>)?.getText()
                val hasXmlSpaceAttr = c.attributes["data-trailing-space"] == "true" || nextPair.first.attributes["data-leading-space"] == "true"
                val naturalEdgeSpaces = (curText != null && curText.endsWith(' ')) || (nextText != null && nextText.startsWith(' '))
                hasXmlSpaceAttr && !naturalEdgeSpaces
            } else false
            val spaceAdvance = if (needsInterElementSpace) {
                ceil(
                    PlatformFontEngine.measureText(
                        text = " ",
                        fontFamily = parentStyle.fontFamily,
                        fontSizePx = parentStyle.fontSizePx,
                        fontWeight = parentStyle.fontWeight
                    ).width
                ).toInt().coerceAtLeast(1)
            } else 0

            val itemOuterW = measured.width + cs.margin.left + cs.margin.right
            if (allowWrap && bandRightDelta > 0 && current.runs.isNotEmpty() && current.contentWidth + itemOuterW > bandRightDelta) {
                // If an inline text node can fit by wrapping within its own box if placed on a fresh line, break line first
                finalizeLine(current)
                lines.add(current)
                currentY += max(current.lineHeight, cs.fontSizePx.roundToInt()) + gapPx
                current = LineBox()
            }

            if (isTextInline && allowWrap && bandRightDelta > 0 && measured.width > bandRightDelta && c.customMeasure != null) {
                measured = c.customMeasure!!.invoke(bandRightDelta, 0, cs)
            }

            val isReplacedOrBlock = cs.display == "inline-block" || cs.display == "inline-flex" || cs.display == "inline-grid" ||
                c.ownerImpl !is TextNativeImpl<*> && c.children.isEmpty()
            val itemAscent = if (isReplacedOrBlock && c.ownerImpl !is TextNativeImpl<*>) {
                // CSS2.1 §10.8.1: inline-block / replaced element without baseline sits on its bottom margin edge
                measured.height.toFloat()
            } else {
                min(measured.height.toFloat(), fm.ascent + cs.padding.top + cs.borderTopWidthPx)
            }
            val itemDescent = max(0f, measured.height.toFloat() - itemAscent)

            current.runs.add(
                InlineRunBox(
                    node = c,
                    style = cs,
                    size = measured,
                    ascent = itemAscent,
                    descent = itemDescent,
                    fontMetrics = fm,
                    trailingSpaceAdvance = spaceAdvance,
                    isLineBreak = false
                )
            )
            if (cs.floatMode == "none") {
                current.hasNormalFlow = true
                current.contentWidth += measured.width + cs.margin.left + cs.margin.right + spaceAdvance
            }
        }

        if (current.runs.isNotEmpty()) {
            finalizeLine(current)
            lines.add(current)
        }
        return lines
    }
}
