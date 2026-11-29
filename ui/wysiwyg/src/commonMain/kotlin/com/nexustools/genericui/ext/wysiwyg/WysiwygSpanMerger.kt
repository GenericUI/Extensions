package com.nexustools.genericui.ext.wysiwyg

/**
 * Splits and merges base [WysiwygInlineNode] runs, overlapping programmatic [WysiwygDecorationSpan]s,
 * selection highlights, and caret markers into non-overlapping [WysiwygMergedSegment]s.
 */
object WysiwygSpanMerger {

    /**
     * Merges [runs], [decorations], optional [selectionRange] (`start until end`), and optional
     * [caretOffset] into an ordered list of non-overlapping [WysiwygMergedSegment]s.
     */
    fun merge(
        runs: List<WysiwygInlineNode>,
        decorations: List<WysiwygDecorationSpan> = emptyList(),
        selectionRange: IntRange? = null,
        caretOffset: Int? = null
    ): List<WysiwygMergedSegment> {
        val totalLen = runs.sumOf { it.plainTextLength }
        val normalizedSelection = selectionRange?.let { sel ->
            val s = sel.first.coerceIn(0, totalLen)
            val e = (sel.last + 1).coerceIn(s, totalLen)
            if (s < e) s until e else null
        }
        val clampedCaret = caretOffset?.coerceIn(0, totalLen)

        if (totalLen == 0) {
            return if (clampedCaret != null) listOf(WysiwygMergedSegment.CaretSegment(0)) else emptyList()
        }

        // Index base nodes with [start, end)
        val indexedNodes = ArrayList<Triple<Int, Int, WysiwygInlineNode>>(runs.size)
        var cursor = 0
        for (node in runs) {
            val len = node.plainTextLength
            if (len > 0) {
                indexedNodes.add(Triple(cursor, cursor + len, node))
            }
            cursor += len
        }

        // Filter & sort decorations
        val clampedDecorations = decorations.mapNotNull { span ->
            val s = span.startOffset.coerceIn(0, totalLen)
            val e = span.endOffset.coerceIn(0, totalLen)
            if (s < e) span.copy(startOffset = s, endOffset = e) else null
        }.sortedWith(compareBy<WysiwygDecorationSpan> { it.priority }.thenBy { it.startOffset })

        val replacementComponents = clampedDecorations.filter { it.inlineComponent != null }

        // Collect all split boundaries
        val boundaries = LinkedHashSet<Int>()
        boundaries.add(0)
        boundaries.add(totalLen)
        for ((s, e, _) in indexedNodes) {
            boundaries.add(s)
            boundaries.add(e)
        }
        for (dec in clampedDecorations) {
            boundaries.add(dec.startOffset)
            boundaries.add(dec.endOffset)
        }
        if (normalizedSelection != null) {
            boundaries.add(normalizedSelection.first)
            boundaries.add(normalizedSelection.last + 1)
        }
        if (clampedCaret != null) {
            boundaries.add(clampedCaret)
        }
        val sortedBounds = boundaries.sorted()

        val rawOut = mutableListOf<WysiwygMergedSegment>()
        var caretEmitted = false
        val emittedReplacementStarts = mutableSetOf<Int>()
        val emittedInlineNodes = mutableSetOf<Int>()

        for (i in 0 until sortedBounds.lastIndex) {
            val a = sortedBounds[i]
            val b = sortedBounds[i + 1]
            if (clampedCaret != null && !caretEmitted && clampedCaret == a) {
                rawOut.add(WysiwygMergedSegment.CaretSegment(clampedCaret))
                caretEmitted = true
            }
            if (a >= b) continue

            val isSelected = normalizedSelection != null &&
                a >= normalizedSelection.first &&
                b <= normalizedSelection.last + 1

            // Check if covered by an inlineComponent replacement span (e.g., code fold "...")
            val activeReplacement = replacementComponents.lastOrNull { a >= it.startOffset && b <= it.endOffset }
            if (activeReplacement != null) {
                val comp = activeReplacement.inlineComponent!!
                if (emittedReplacementStarts.add(activeReplacement.startOffset)) {
                    rawOut.add(
                        WysiwygMergedSegment.ComponentSegment(
                            component = comp,
                            startOffset = activeReplacement.startOffset,
                            endOffset = activeReplacement.endOffset,
                            isSelected = isSelected
                        )
                    )
                }
                continue
            }

            // Locate underlying base node
            val nodeTriple = indexedNodes.firstOrNull { a >= it.first && b <= it.second } ?: continue
            val (nodeStart, nodeEnd, node) = nodeTriple

            when (node) {
                is WysiwygInlineComponent -> {
                    if (emittedInlineNodes.add(nodeStart)) {
                        rawOut.add(
                            WysiwygMergedSegment.ComponentSegment(
                                component = node,
                                startOffset = nodeStart,
                                endOffset = nodeEnd,
                                isSelected = isSelected
                            )
                        )
                    }
                }
                is WysiwygTextRun -> {
                    val slice = node.text.substring(a - nodeStart, b - nodeStart)
                    if (slice.isEmpty()) continue
                    var mergedStyle = node.style
                    val classes = linkedSetOf<String>()
                    classes.addAll(node.style.cssClasses)
                    if (!node.semanticClass.isNullOrBlank()) {
                        classes.add(node.semanticClass)
                    }
                    var tooltip: String? = null
                    for (dec in clampedDecorations) {
                        if (dec.inlineComponent == null && a >= dec.startOffset && b <= dec.endOffset) {
                            mergedStyle = mergedStyle.mergeWith(dec.style)
                            if (!dec.cssClass.isNullOrBlank()) {
                                classes.add(dec.cssClass)
                            }
                            if (!dec.tooltipText.isNullOrBlank()) {
                                tooltip = dec.tooltipText
                            }
                        }
                    }
                    if (classes != mergedStyle.cssClasses) {
                        mergedStyle = mergedStyle.copy(cssClasses = classes)
                    }
                    rawOut.add(
                        WysiwygMergedSegment.TextSegment(
                            text = slice,
                            style = mergedStyle,
                            startOffset = a,
                            endOffset = b,
                            isSelected = isSelected,
                            cssClasses = classes,
                            tooltipText = tooltip
                        )
                    )
                }
            }
        }

        if (clampedCaret != null && !caretEmitted && clampedCaret == totalLen) {
            rawOut.add(WysiwygMergedSegment.CaretSegment(clampedCaret))
        }

        return coalesceTextSegments(rawOut)
    }

    /**
     * Convenience helper projecting merged [TextSegment]s into [WysiwygTextRun]s.
     */
    fun mergeToTextRuns(
        runs: List<WysiwygInlineNode>,
        decorations: List<WysiwygDecorationSpan> = emptyList()
    ): List<WysiwygTextRun> = merge(runs = runs, decorations = decorations)
        .filterIsInstance<WysiwygMergedSegment.TextSegment>()
        .map { seg ->
            WysiwygTextRun(
                text = seg.text,
                style = seg.style,
                semanticClass = seg.cssClasses.firstOrNull()
            )
        }

    private fun coalesceTextSegments(segments: List<WysiwygMergedSegment>): List<WysiwygMergedSegment> {
        if (segments.size <= 1) return segments
        val out = mutableListOf<WysiwygMergedSegment>()
        for (seg in segments) {
            val prev = out.lastOrNull()
            if (seg is WysiwygMergedSegment.TextSegment &&
                prev is WysiwygMergedSegment.TextSegment &&
                prev.endOffset == seg.startOffset &&
                prev.style == seg.style &&
                prev.isSelected == seg.isSelected &&
                prev.cssClasses == seg.cssClasses &&
                prev.tooltipText == seg.tooltipText
            ) {
                out[out.lastIndex] = prev.copy(
                    text = prev.text + seg.text,
                    endOffset = seg.endOffset
                )
            } else {
                out.add(seg)
            }
        }
        return out
    }
}
