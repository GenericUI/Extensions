package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.css.CssBoxSizing
import com.nexustools.genericui.enums.css.CssVerticalAlign
import com.nexustools.genericui.enums.css.CssWordBreak
import com.nexustools.genericui.ext.imageprocessing.context2d.FontLineMetrics
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontStyle
import com.nexustools.genericui.ext.imageprocessing.context2d.PlatformFontEngine
import com.nexustools.genericui.geometry.EdgeInsets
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

    private val WHITESPACE_REGEX = Regex("\\s+")

    private data class InlineRunBox(
        val node: AlienWidgetNode,
        val style: AlienResolvedVisualStyle,
        val size: Size,
        val ascent: Float,
        val descent: Float,
        val fontMetrics: FontLineMetrics,
        val trailingSpaceAdvance: Int,
        val isLineBreak: Boolean = false,
        val fragmentText: String? = null,
        val fragmentIndex: Int = 0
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
        gapPx: Int,
        availHeight: Int = 0,
        hasDefiniteHeight: Boolean = false
    ): InlineMeasureResult {
        if (group.isEmpty()) return InlineMeasureResult(0, 0)
        val lines = buildLineBoxes(
            engine = engine,
            parentStyle = parentStyle,
            group = group,
            contentX = 0,
            startY = 0,
            contentW = availWidth,
            gapPx = gapPx,
            floatTracker = null,
            contentH = availHeight,
            hasDefiniteHeight = hasDefiniteHeight
        )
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

        for ((node, _) in group) {
            node.inlineLineFragments = null
        }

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
            floatTracker = floatTracker,
            contentH = contentH,
            hasDefiniteHeight = (contentH > 0)
        )

        val fragmentsByNode = LinkedHashMap<AlienWidgetNode, MutableList<AlienInlineTextFragment>>()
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
                val runRect = Rect(cx, cy, sz.width, sz.height)
                if (run.fragmentText != null) {
                    fragmentsByNode.getOrPut(run.node) { mutableListOf() }
                        .add(AlienInlineTextFragment(run.fragmentText, runRect))
                } else {
                    engine.arrangeNode(run.node, runRect, updateTracker)
                }
            }

            if (line.hasNormalFlow || line.hasLineBreak) {
                cursorY += effectiveLineH + gapPx
            }
        }
        for ((fragNode, frags) in fragmentsByNode) {
            fragNode.inlineLineFragments = frags
            var minX = frags[0].rect.x
            var minY = frags[0].rect.y
            var maxR = frags[0].rect.right
            var maxB = frags[0].rect.bottom
            for (i in 1 until frags.size) {
                val r = frags[i].rect
                if (r.x < minX) minX = r.x
                if (r.y < minY) minY = r.y
                if (r.right > maxR) maxR = r.right
                if (r.bottom > maxB) maxB = r.bottom
            }
            engine.arrangeNode(
                fragNode,
                Rect(minX, minY, (maxR - minX).coerceAtLeast(1), (maxB - minY).coerceAtLeast(1)),
                updateTracker
            )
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
        floatTracker: BfcFloatTracker?,
        contentH: Int = 0,
        hasDefiniteHeight: Boolean = false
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

        fun advanceToNextLine(lineMinHeightPx: Int, trimTrailingSpace: Boolean = false): Int {
            if (trimTrailingSpace && current.runs.isNotEmpty()) {
                val last = current.runs.removeAt(current.runs.lastIndex)
                if (last.trailingSpaceAdvance > 0 && last.style.floatMode == "none") {
                    current.contentWidth -= last.trailingSpaceAdvance
                    current.runs.add(last.copy(trailingSpaceAdvance = 0))
                } else {
                    current.runs.add(last)
                }
            }
            finalizeLine(current)
            lines.add(current)
            currentY += max(current.lineHeight, lineMinHeightPx) + gapPx
            current = LineBox()
            return if (floatTracker != null && contentW > 0) {
                val (bl, br) = floatTracker.availableBand(currentY, lineMinHeightPx, contentX, contentX + contentW)
                (br - bl).coerceAtLeast(1)
            } else {
                contentW
            }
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

            var bandRightDelta = if (floatTracker != null && contentW > 0) {
                val (bl, br) = floatTracker.availableBand(currentY, cs.fontSizePx.roundToInt(), contentX, contentX + contentW)
                (br - bl).coerceAtLeast(1)
            } else {
                contentW
            }

            val isAutoWidth = cs.widthCss == null || cs.widthCss.trim().equals("auto", ignoreCase = true)
            val isTextInline = (c.ownerImpl is TextNativeImpl<*> || c.tagName == "#text") &&
                isAutoWidth &&
                cs.display == "inline"
            val nodeAllowWrap = allowWrap &&
                !cs.whiteSpace.equals("nowrap", ignoreCase = true) &&
                !cs.whiteSpace.equals("pre", ignoreCase = true)

            val fm = PlatformFontEngine.fontMetrics(
                fontFamily = cs.fontFamily,
                fontSizePx = cs.fontSizePx,
                fontWeight = cs.fontWeight,
                fontStyle = if (cs.italic) ImageBufferFontStyle.ITALIC else ImageBufferFontStyle.NORMAL
            )

            // Measure unwrapped width first for inline text runs so we can decide whether it fits on the
            // current line before breaking and wrapping against the full band width.
            val unwrappedTextMeasure = if (isTextInline) {
                c.customMeasure?.invoke(0, 0, cs) ?: c.inlineFlowText?.let { raw ->
                    val w = ceil(measureTextAdvancePx(c, cs, raw.trim())).toInt().coerceAtLeast(1)
                    val h = (cs.lineHeightPx ?: max(fm.lineHeight, cs.fontSizePx * 1.25f)).roundToInt()
                        .coerceAtLeast(ceil(cs.fontSizePx).toInt().coerceAtLeast(1))
                    Size(w, h)
                }
            } else {
                null
            }
            var measured = if (unwrappedTextMeasure != null && cs.aspectRatio == null && cs.heightCss == null) {
                unwrappedTextMeasure
            } else {
                val padBorderH = cs.padding.left + cs.padding.right +
                    cs.borderLeftWidthPx.roundToInt() + cs.borderRightWidthPx.roundToInt()
                val padBorderV = cs.padding.top + cs.padding.bottom +
                    cs.borderTopWidthPx.roundToInt() + cs.borderBottomWidthPx.roundToInt()
                val isContentBox = cs.boxSizing == CssBoxSizing.CONTENT_BOX
                val resolvedWidth = if (cs.widthCss != null) {
                    if ('%' in cs.widthCss && bandRightDelta <= 0) {
                        c.measuredSize.width
                    } else {
                        engine.resolveCssDimensionPx(cs.widthCss, bandRightDelta, cs.fontSizePx)?.let { w ->
                            if (isContentBox) w + padBorderH else w
                        } ?: c.measuredSize.width
                    }
                } else {
                    c.measuredSize.width
                }
                val resolvedHeight = if (cs.aspectRatio != null && cs.aspectRatio > 0f && cs.heightCss == null) {
                    (resolvedWidth / cs.aspectRatio).roundToInt()
                } else if (cs.heightCss != null) {
                    if ('%' in cs.heightCss && (!hasDefiniteHeight || contentH <= 0)) {
                        c.measuredSize.height
                    } else {
                        engine.resolveCssDimensionPx(cs.heightCss, contentH, cs.fontSizePx)?.let { h ->
                            if (isContentBox) h + padBorderV else h
                        } ?: c.measuredSize.height
                    }
                } else {
                    c.measuredSize.height
                }
                Size(width = resolvedWidth, height = resolvedHeight)
            }

            // Preserve CSS Text Level 3 inter-element collapsed single space when two adjacent inline text/inline spans have space semantics
            val nextPair = group.getOrNull(index + 1)
            val needsInterElementSpace = if (nextPair != null && !nextPair.first.tagName.equals("br", ignoreCase = true) && cs.floatMode == "none" && nextPair.second.floatMode == "none") {
                val hasXmlSpaceAttr = hasEdgeSpaceAttr(c, leading = false) || hasEdgeSpaceAttr(nextPair.first, leading = true)
                val naturalEdgeSpaces = hasNaturalEdgeSpace(c, leading = false) || hasNaturalEdgeSpace(nextPair.first, leading = true)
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
            val hasActiveFloats = floatTracker != null &&
                (floatTracker.leftFloats.isNotEmpty() || floatTracker.rightFloats.isNotEmpty())
            val canSplitInlineText = isTextInline &&
                nodeAllowWrap &&
                bandRightDelta > 0 &&
                cs.floatMode == "none" &&
                c.inlineFlowText != null &&
                !c.inlineFlowPreserveWhitespace
            val shouldSplitInlineText = canSplitInlineText && (
                (current.runs.isNotEmpty() && current.contentWidth + itemOuterW > bandRightDelta) ||
                    ((group.size > 1 || hasActiveFloats) && measured.width > bandRightDelta)
                )

            if (shouldSplitInlineText) {
                val words = c.inlineFlowText!!.trim().split(WHITESPACE_REGEX).filter { it.isNotEmpty() }.toMutableList()
                if (words.isNotEmpty()) {
                    val fragLineH = unwrappedTextMeasure?.height?.coerceAtLeast(1)
                        ?: (cs.lineHeightPx ?: max(fm.lineHeight, cs.fontSizePx * 1.25f)).roundToInt()
                            .coerceAtLeast(ceil(cs.fontSizePx).toInt().coerceAtLeast(1))
                    val fragAscent = min(fragLineH.toFloat(), fm.ascent + cs.padding.top + cs.borderTopWidthPx)
                    val fragDescent = max(0f, fragLineH.toFloat() - fragAscent)
                    val breakWords = cs.wordBreak == CssWordBreak.BREAK_ALL || cs.wordBreak == CssWordBreak.BREAK_WORD
                    var wordIdx = 0
                    var fragIdx = 0
                    while (wordIdx < words.size) {
                        var firstWord = words[wordIdx]
                        var firstWordW = ceil(measureTextAdvancePx(c, cs, firstWord)).toInt().coerceAtLeast(1)
                        val marginL = if (fragIdx == 0) cs.margin.left else 0
                        if (current.runs.isNotEmpty() && current.contentWidth + marginL + firstWordW > bandRightDelta) {
                            bandRightDelta = advanceToNextLine(cs.fontSizePx.roundToInt(), trimTrailingSpace = true)
                            continue
                        }

                        val lineBudget = (bandRightDelta - current.contentWidth - marginL).coerceAtLeast(1)
                        if (breakWords && current.runs.isEmpty() && firstWordW > lineBudget && firstWord.length > 1) {
                            var splitLen = 1
                            while (splitLen < firstWord.length) {
                                val nextSub = firstWord.substring(0, splitLen + 1)
                                val subW = ceil(measureTextAdvancePx(c, cs, nextSub)).toInt()
                                if (subW <= lineBudget) splitLen++ else break
                            }
                            if (splitLen < firstWord.length) {
                                val remainder = firstWord.substring(splitLen)
                                firstWord = firstWord.substring(0, splitLen)
                                firstWordW = ceil(measureTextAdvancePx(c, cs, firstWord)).toInt().coerceAtLeast(1)
                                words[wordIdx] = firstWord
                                words.add(wordIdx + 1, remainder)
                            }
                        }

                        var fragText = firstWord
                        var fragW = firstWordW
                        wordIdx++
                        while (wordIdx < words.size) {
                            val candidate = "$fragText ${words[wordIdx]}"
                            val candW = ceil(measureTextAdvancePx(c, cs, candidate)).toInt().coerceAtLeast(1)
                            if (candW <= lineBudget) {
                                fragText = candidate
                                fragW = candW
                                wordIdx++
                            } else {
                                break
                            }
                        }

                        val isLastFragment = wordIdx >= words.size
                        val marginR = if (isLastFragment) cs.margin.right else 0
                        val fragSpaceAdvance = if (isLastFragment) spaceAdvance else 0
                        val adjMargin = EdgeInsets(
                            top = cs.margin.top,
                            right = marginR,
                            bottom = cs.margin.bottom,
                            left = marginL
                        )
                        val fragStyle = if (adjMargin == cs.margin) cs else cs.copy(margin = adjMargin)

                        current.runs.add(
                            InlineRunBox(
                                node = c,
                                style = fragStyle,
                                size = Size(fragW, fragLineH),
                                ascent = fragAscent,
                                descent = fragDescent,
                                fontMetrics = fm,
                                trailingSpaceAdvance = fragSpaceAdvance,
                                isLineBreak = false,
                                fragmentText = fragText,
                                fragmentIndex = fragIdx
                            )
                        )
                        current.hasNormalFlow = true
                        current.contentWidth += fragW + marginL + marginR + fragSpaceAdvance
                        fragIdx++

                        if (!isLastFragment) {
                            bandRightDelta = advanceToNextLine(cs.fontSizePx.roundToInt(), trimTrailingSpace = false)
                        }
                    }
                    continue
                }
            }

            if (nodeAllowWrap && bandRightDelta > 0 && current.runs.isNotEmpty() && current.contentWidth + itemOuterW > bandRightDelta) {
                // If an inline text node can fit by wrapping within its own box if placed on a fresh line, break line first
                bandRightDelta = advanceToNextLine(cs.fontSizePx.roundToInt(), trimTrailingSpace = true)
            }

            if (isTextInline && nodeAllowWrap && bandRightDelta > 0 && measured.width > bandRightDelta && c.customMeasure != null) {
                measured = c.customMeasure!!.invoke(bandRightDelta, 0, cs)
            } else if (!isTextInline && cs.display == "inline" && isAutoWidth && nodeAllowWrap && bandRightDelta > 0 && measured.width > bandRightDelta && c.children.isNotEmpty()) {
                measured = engine.measureNode(
                    node = c,
                    availableWidth = bandRightDelta,
                    availableHeight = 0,
                    hasDefiniteParentHeight = false,
                    hasDefiniteParentWidth = true,
                    shrinkToFitWidth = false
                )
            }

            val isTextRun = c.ownerImpl is TextNativeImpl<*> ||
                c.tagName == "#text" ||
                c.tagName == "::before" ||
                c.tagName == "::after"
            val isInlineBlockWithTextBaseline = cs.display == "inline-block" &&
                cs.overflowX == OverflowBehavior.VISIBLE &&
                cs.overflowY == OverflowBehavior.VISIBLE &&
                hasInFlowTextDescendant(c)
            val isReplacedOrBlock = !isInlineBlockWithTextBaseline && (
                cs.display == "inline-block" ||
                    cs.display == "inline-flex" ||
                    cs.display == "inline-grid" ||
                    (!isTextRun && c.children.isEmpty())
                )
            val itemAscent = if (isReplacedOrBlock && !isTextRun) {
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

    private fun hasInFlowTextDescendant(node: AlienWidgetNode): Boolean {
        for (child in node.children) {
            val cs = child.resolveVisualStyle()
            if (cs.position == "absolute" || cs.position == "fixed" || cs.display == "none") continue
            if (child.tagName == "#text" || child.ownerImpl is TextNativeImpl<*>) {
                val txt = child.inlineFlowText
                if (txt == null || txt.isNotBlank()) return true
            } else if (child.children.isNotEmpty() && hasInFlowTextDescendant(child)) {
                return true
            }
        }
        return false
    }

    private fun measureTextAdvancePx(
        node: AlienWidgetNode,
        style: AlienResolvedVisualStyle,
        text: String
    ): Float {
        val transformed = when (style.textTransform) {
            "uppercase" -> text.uppercase()
            "lowercase" -> text.lowercase()
            "capitalize" -> text.split(' ').joinToString(" ") { word ->
                word.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            }
            else -> text
        }
        val fontPx = style.fontSizePx.coerceAtLeast(8f)
        val sess = node.session
        if (sess != null) {
            val ctx = sess.canvas2D.getContext()
            ctx.save()
            ctx.setFont(style.fontFamily, fontPx, style.fontWeight, style.italic)
            ctx.letterSpacingPx = style.letterSpacingPx
            ctx.wordSpacingPx = style.wordSpacingPx
            val w = ctx.measureTextWidth(transformed)
            ctx.restore()
            return w
        }
        return PlatformFontEngine.measureText(
            text = transformed,
            fontFamily = style.fontFamily,
            fontSizePx = fontPx,
            fontWeight = style.fontWeight,
            fontStyle = if (style.italic) ImageBufferFontStyle.ITALIC else ImageBufferFontStyle.NORMAL,
            letterSpacingPx = style.letterSpacingPx,
            wordSpacingPx = style.wordSpacingPx
        ).width
    }

    private fun edgeInlineChild(node: AlienWidgetNode, leading: Boolean): AlienWidgetNode? {
        val edge = if (leading) {
            node.children.firstOrNull { it.visible && it.resolveVisualStyle().display != "none" }
        } else {
            node.children.lastOrNull { it.visible && it.resolveVisualStyle().display != "none" }
        }
        return edge?.takeIf { it.resolveVisualStyle().display == "inline" }
    }

    private fun hasEdgeSpaceAttr(node: AlienWidgetNode, leading: Boolean, depth: Int = 0): Boolean {
        if (depth > 8) return false
        val attrName = if (leading) "data-leading-space" else "data-trailing-space"
        if (node.attributes[attrName] == "true") return true
        return edgeInlineChild(node, leading)?.let { hasEdgeSpaceAttr(it, leading, depth + 1) } ?: false
    }

    private fun hasNaturalEdgeSpace(node: AlienWidgetNode, leading: Boolean, depth: Int = 0): Boolean {
        if (depth > 8) return false
        val ownText = (node.ownerImpl as? TextNativeImpl<*>)?.getText() ?: node.attributes["text"]
        if (ownText != null) {
            return if (leading) ownText.firstOrNull()?.isWhitespace() == true else ownText.lastOrNull()?.isWhitespace() == true
        }
        return edgeInlineChild(node, leading)?.let { hasNaturalEdgeSpace(it, leading, depth + 1) } ?: false
    }
}
