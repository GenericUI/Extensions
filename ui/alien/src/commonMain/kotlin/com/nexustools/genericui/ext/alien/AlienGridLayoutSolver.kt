package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.css.CssAlignContent
import com.nexustools.genericui.enums.css.CssBoxSizing
import com.nexustools.genericui.enums.css.CssGridAutoFlow
import com.nexustools.genericui.enums.css.CssJustifyItems
import com.nexustools.genericui.enums.css.CssJustifySelf
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.css.CssGridArea
import com.nexustools.genericui.style.css.CssGridLine
import com.nexustools.genericui.style.css.CssGridPlacement
import com.nexustools.genericui.style.css.CssGridRepeatCount
import com.nexustools.genericui.style.css.CssGridTemplateAreas
import com.nexustools.genericui.style.css.CssGridTrackList
import com.nexustools.genericui.style.css.CssGridTrackSize
import com.nexustools.genericui.style.css.CssLength
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Full W3C CSS Grid (`display: grid | inline-grid`) track sizing and placement solver
 * supporting `fr`, `px`, `%`, `auto`, `minmax(min, max)`, `repeat(N | auto-fill | auto-fit, ...)`,
 * `grid-template-areas` / `grid-area`, explicit `grid-column`/`grid-row` spans and negative lines,
 * `grid-auto-flow: row | column | dense`, `grid-auto-rows` / `grid-auto-columns`, and item alignment.
 */
internal object AlienGridLayoutSolver {

    private sealed class TrackSizeSpec {
        open val isAutoFit: Boolean = false
        data class FixedPx(val px: Float, override val isAutoFit: Boolean = false) : TrackSizeSpec()
        data class Percent(val pct: Float, override val isAutoFit: Boolean = false) : TrackSizeSpec()
        data class FlexFr(val fr: Float, override val isAutoFit: Boolean = false) : TrackSizeSpec()
        data class MinMax(val minSpec: TrackSizeSpec, val maxSpec: TrackSizeSpec, override val isAutoFit: Boolean = false) : TrackSizeSpec()
        data class Auto(override val isAutoFit: Boolean = false) : TrackSizeSpec()
        data class MinContent(override val isAutoFit: Boolean = false) : TrackSizeSpec()
        data class MaxContent(override val isAutoFit: Boolean = false) : TrackSizeSpec()
        data class FitContent(val limitSpec: TrackSizeSpec, override val isAutoFit: Boolean = false) : TrackSizeSpec()
        data object CollapsedZero : TrackSizeSpec() {
            override val isAutoFit: Boolean = true
        }
    }

    private data class NamedArea(
        val colStart: Int, // 0-based inclusive
        val colEnd: Int,   // 0-based exclusive
        val rowStart: Int,
        val rowEnd: Int
    )

    private data class PlacedGridItem(
        val node: AlienWidgetNode,
        val style: AlienResolvedVisualStyle,
        var colStart: Int,
        var colEnd: Int,
        var rowStart: Int,
        var rowEnd: Int,
        var minContentOuterW: Int = 0,
        var spanContribW: Int = 0
    )

    fun isGridContainer(style: AlienResolvedVisualStyle, node: AlienWidgetNode): Boolean =
        style.display == "grid" ||
            style.display == "inline-grid" ||
            "d-grid" in node.styleSnapshot.customClasses ||
            "d-inline-grid" in node.styleSnapshot.customClasses

    fun measureGridContainer(
        engine: AlienLayoutEngine,
        node: AlienWidgetNode,
        style: AlienResolvedVisualStyle,
        flowChildren: List<AlienWidgetNode>,
        innerAvailW: Int,
        innerAvailH: Int,
        gapRow: Int,
        gapCol: Int,
        hasDefiniteHeight: Boolean = true
    ): Size {
        val solution = solveGrid(engine, style, flowChildren, innerAvailW, innerAvailH, gapRow, gapCol, hasDefiniteHeight)
        val padH = style.padding.left + style.padding.right +
            style.borderLeftWidthPx.roundToInt() + style.borderRightWidthPx.roundToInt()
        val padV = style.padding.top + style.padding.bottom +
            style.borderTopWidthPx.roundToInt() + style.borderBottomWidthPx.roundToInt()
        return Size(solution.totalWidth + padH, solution.totalHeight + padV)
    }

    fun arrangeGridContainer(
        engine: AlienLayoutEngine,
        node: AlienWidgetNode,
        style: AlienResolvedVisualStyle,
        contentX: Int,
        contentY: Int,
        contentW: Int,
        contentH: Int,
        gapRow: Int,
        gapCol: Int,
        flowChildren: List<AlienWidgetNode>,
        updateTracker: AlienUpdateRegionTracker?
    ) {
        if (flowChildren.isEmpty()) return
        val solution = solveGrid(engine, style, flowChildren, contentW, contentH, gapRow, gapCol, hasDefiniteHeight = true)

        val colOffsets = IntArray(solution.colWidths.size)
        val activeCols = solution.colWidths.count { it > 0 }.coerceAtLeast(1)
        val effectiveGridW = solution.colWidths.sum() + gapCol * (activeCols - 1).coerceAtLeast(0)
        val freeGridW = (contentW - effectiveGridW).coerceAtLeast(0)
        var cxStart = 0
        var extraColGap = 0f
        if (freeGridW > 0) {
            when (style.justifyContent) {
                JustifyContent.CENTER -> cxStart = freeGridW / 2
                JustifyContent.END -> cxStart = freeGridW
                JustifyContent.BETWEEN -> if (activeCols > 1) extraColGap = freeGridW.toFloat() / (activeCols - 1)
                JustifyContent.AROUND -> {
                    val step = freeGridW.toFloat() / activeCols
                    cxStart = (step * 0.5f).roundToInt()
                    extraColGap = step
                }
                JustifyContent.EVENLY -> {
                    val step = freeGridW.toFloat() / (activeCols + 1)
                    cxStart = step.roundToInt()
                    extraColGap = step
                }
                else -> {}
            }
        }
        var cx = cxStart.toFloat()
        for (c in solution.colWidths.indices) {
            colOffsets[c] = cx.roundToInt()
            if (solution.colWidths[c] > 0) {
                cx += solution.colWidths[c] + gapCol + extraColGap
            }
        }

        val rowOffsets = IntArray(solution.rowHeights.size)
        val activeRows = solution.rowHeights.count { it > 0 }.coerceAtLeast(1)
        val effectiveGridH = solution.rowHeights.sum() + gapRow * (activeRows - 1).coerceAtLeast(0)
        val freeGridH = (contentH - effectiveGridH).coerceAtLeast(0)
        var cyStart = 0
        var extraRowGap = 0f
        if (freeGridH > 0) {
            when (style.alignContent) {
                CssAlignContent.CENTER -> cyStart = freeGridH / 2
                CssAlignContent.FLEX_END -> cyStart = freeGridH
                CssAlignContent.SPACE_BETWEEN -> if (activeRows > 1) extraRowGap = freeGridH.toFloat() / (activeRows - 1)
                CssAlignContent.SPACE_AROUND -> {
                    val step = freeGridH.toFloat() / activeRows
                    cyStart = (step * 0.5f).roundToInt()
                    extraRowGap = step
                }
                CssAlignContent.SPACE_EVENLY -> {
                    val step = freeGridH.toFloat() / (activeRows + 1)
                    cyStart = step.roundToInt()
                    extraRowGap = step
                }
                else -> {}
            }
        }
        var cy = cyStart.toFloat()
        for (r in solution.rowHeights.indices) {
            rowOffsets[r] = cy.roundToInt()
            if (solution.rowHeights[r] > 0) {
                cy += solution.rowHeights[r] + gapRow + extraRowGap
            }
        }

        for (item in solution.items) {
            val c0 = item.colStart.coerceIn(0, solution.colWidths.lastIndex.coerceAtLeast(0))
            val c1 = item.colEnd.coerceIn(c0 + 1, solution.colWidths.size)
            val r0 = item.rowStart.coerceIn(0, solution.rowHeights.lastIndex.coerceAtLeast(0))
            val r1 = item.rowEnd.coerceIn(r0 + 1, solution.rowHeights.size)

            var areaW = 0
            for (c in c0 until c1) {
                areaW += solution.colWidths[c]
                if (c > c0) areaW += gapCol
            }
            var areaH = 0
            for (r in r0 until r1) {
                areaH += solution.rowHeights[r]
                if (r > r0) areaH += gapRow
            }

            val cs = item.style
            val m = cs.margin
            val areaX = contentX + colOffsets[c0]
            val areaY = contentY + rowOffsets[r0]

            val availItemW = (areaW - m.left - m.right).coerceAtLeast(1)
            val availItemH = (areaH - m.top - m.bottom).coerceAtLeast(1)

            val padBorderH = cs.padding.left + cs.padding.right + cs.borderLeftWidthPx.roundToInt() + cs.borderRightWidthPx.roundToInt()
            val padBorderV = cs.padding.top + cs.padding.bottom + cs.borderTopWidthPx.roundToInt() + cs.borderBottomWidthPx.roundToInt()

            val explicitW = cs.widthCss?.takeUnless { isAutoCssLength(it) }?.let { w ->
                val p = engine.resolveCssDimensionPx(w, availItemW, cs.fontSizePx)
                if (p != null && cs.boxSizing == CssBoxSizing.CONTENT_BOX) p + padBorderH else p
            }
            val minItemW = cs.minWidthCss?.takeUnless { isAutoCssLength(it) }?.let { w ->
                val p = engine.resolveCssDimensionPx(w, availItemW, cs.fontSizePx)
                if (p != null && cs.boxSizing == CssBoxSizing.CONTENT_BOX) p + padBorderH else p
            } ?: 0
            val maxItemW = cs.maxWidthCss?.takeUnless { isAutoCssLength(it) || it.trim().equals("none", ignoreCase = true) }?.let { w ->
                val p = engine.resolveCssDimensionPx(w, availItemW, cs.fontSizePx)
                if (p != null && cs.boxSizing == CssBoxSizing.CONTENT_BOX) p + padBorderH else p
            }
            val isReplacedIntrinsic = AlienLayoutEngine.hasIntrinsicReplacedSize(item.node) &&
                item.node.attributes["data-stack-shrink-cross"] != "true"
            val jMode = if (cs.justifySelf != CssJustifySelf.AUTO) cs.justifySelf.cssValue else style.justifyItems.cssValue
            val effectiveStretchW = jMode == "stretch" && !isReplacedIntrinsic
            var finalW = when {
                explicitW != null -> explicitW.coerceAtLeast(1)
                effectiveStretchW -> availItemW
                else -> min(availItemW, item.node.measuredSize.width.coerceAtLeast(1))
            }
            finalW = max(finalW, minItemW)
            if (maxItemW != null) finalW = min(finalW, maxItemW)
            finalW = finalW.coerceAtLeast(1)

            val heightIsAuto = isAutoCssLength(cs.heightCss)
            if (finalW != item.node.measuredSize.width && heightIsAuto) {
                item.node.measuredSize = engine.measureNode(
                    node = item.node,
                    availableWidth = finalW,
                    availableHeight = availItemH,
                    hasDefiniteParentHeight = true,
                    hasDefiniteParentWidth = true,
                    shrinkToFitWidth = false
                )
            }

            val explicitH = cs.heightCss?.takeUnless { isAutoCssLength(it) }?.let { h ->
                val p = engine.resolveCssDimensionPx(h, availItemH, cs.fontSizePx)
                if (p != null && cs.boxSizing == CssBoxSizing.CONTENT_BOX) p + padBorderV else p
            }
            val minItemH = cs.minHeightCss?.takeUnless { isAutoCssLength(it) }?.let { h ->
                val p = engine.resolveCssDimensionPx(h, availItemH, cs.fontSizePx)
                if (p != null && cs.boxSizing == CssBoxSizing.CONTENT_BOX) p + padBorderV else p
            } ?: 0
            val maxItemH = cs.maxHeightCss?.takeUnless { isAutoCssLength(it) || it.trim().equals("none", ignoreCase = true) }?.let { h ->
                val p = engine.resolveCssDimensionPx(h, availItemH, cs.fontSizePx)
                if (p != null && cs.boxSizing == CssBoxSizing.CONTENT_BOX) p + padBorderV else p
            }
            val aMode = when (cs.alignSelf) {
                com.nexustools.genericui.enums.bootstrap.AlignSelf.START -> "start"
                com.nexustools.genericui.enums.bootstrap.AlignSelf.END -> "end"
                com.nexustools.genericui.enums.bootstrap.AlignSelf.CENTER -> "center"
                com.nexustools.genericui.enums.bootstrap.AlignSelf.STRETCH -> "stretch"
                else -> when (style.alignItems) {
                    com.nexustools.genericui.enums.bootstrap.AlignItems.START -> "start"
                    com.nexustools.genericui.enums.bootstrap.AlignItems.END -> "end"
                    com.nexustools.genericui.enums.bootstrap.AlignItems.CENTER -> "center"
                    else -> "stretch"
                }
            }
            val effectiveStretchH = aMode == "stretch" && !isReplacedIntrinsic
            var finalH = when {
                explicitH != null -> explicitH.coerceAtLeast(1)
                effectiveStretchH -> availItemH
                else -> min(availItemH, item.node.measuredSize.height.coerceAtLeast(1))
            }
            finalH = max(finalH, minItemH)
            if (maxItemH != null) finalH = min(finalH, maxItemH)
            finalH = finalH.coerceAtLeast(1)

            if (isReplacedIntrinsic) {
                val ratio = cs.aspectRatio?.takeIf { it > 0f }
                    ?: if (item.node.intrinsicWidth > 0f && item.node.intrinsicHeight > 0f) {
                        item.node.intrinsicWidth / item.node.intrinsicHeight
                    } else {
                        null
                    }
                if (ratio != null && ratio > 0f) {
                    if (explicitW == null && explicitH != null) {
                        finalW = min(availItemW, (finalH * ratio).roundToInt().coerceAtLeast(1))
                        finalW = max(finalW, minItemW)
                        if (maxItemW != null) finalW = min(finalW, maxItemW)
                        finalW = finalW.coerceAtLeast(1)
                    } else if (explicitW == null && explicitH == null) {
                        if (finalW < item.node.measuredSize.width) {
                            finalH = min(availItemH, (finalW / ratio).roundToInt().coerceAtLeast(1))
                        } else if (finalH < item.node.measuredSize.height) {
                            finalW = min(availItemW, (finalH * ratio).roundToInt().coerceAtLeast(1))
                        }
                    }
                }
            }

            val itemX = when {
                cs.marginLeftAuto && cs.marginRightAuto -> areaX + ((areaW - finalW) / 2).coerceAtLeast(0)
                jMode == "center" -> areaX + m.left + ((availItemW - finalW) / 2).coerceAtLeast(0)
                jMode == "end" || jMode == "flex-end" || jMode == "right" ->
                    areaX + (areaW - m.right - finalW).coerceAtLeast(m.left)
                else -> areaX + m.left
            }
            val itemY = when (aMode) {
                "center" -> areaY + m.top + ((availItemH - finalH) / 2).coerceAtLeast(0)
                "end" -> areaY + (areaH - m.bottom - finalH).coerceAtLeast(m.top)
                else -> areaY + m.top
            }

            engine.arrangeNode(item.node, Rect(itemX, itemY, finalW, finalH), updateTracker)
        }
    }

    private data class GridSolution(
        val colWidths: IntArray,
        val rowHeights: IntArray,
        val totalWidth: Int,
        val totalHeight: Int,
        val items: List<PlacedGridItem>
    )

    private fun solveGrid(
        engine: AlienLayoutEngine,
        style: AlienResolvedVisualStyle,
        flowChildren: List<AlienWidgetNode>,
        availW: Int,
        availH: Int,
        gapRow: Int,
        gapCol: Int,
        hasDefiniteHeight: Boolean = true
    ): GridSolution {
        val areas = resolveTemplateAreas(style.gridTemplateAreas)
        val templateRows = style.gridTemplateAreas?.takeIf { !it.isNone }?.rows.orEmpty()
        val areaMaxCols = max(
            areas.values.maxOfOrNull { it.colEnd } ?: 0,
            templateRows.maxOfOrNull { it.size } ?: 0
        )
        val areaMaxRows = max(
            areas.values.maxOfOrNull { it.rowEnd } ?: 0,
            templateRows.size
        )
        val rowAvailPx = if (hasDefiniteHeight) availH else 0

        val explicitCols = resolveTrackList(
            trackList = style.gridTemplateColumns,
            availPx = availW,
            gapPx = gapCol,
            fontSizePx = style.fontSizePx,
            vw = style.viewportWidthPx,
            vh = style.viewportHeightPx
        )
        val explicitRows = resolveTrackList(
            trackList = style.gridTemplateRows,
            availPx = rowAvailPx,
            gapPx = gapRow,
            fontSizePx = style.fontSizePx,
            vw = style.viewportWidthPx,
            vh = style.viewportHeightPx
        )
        val autoColSpecs = resolveTrackList(
            trackList = style.gridAutoColumns,
            availPx = availW,
            gapPx = gapCol,
            fontSizePx = style.fontSizePx,
            vw = style.viewportWidthPx,
            vh = style.viewportHeightPx
        )
        val autoRowSpecs = resolveTrackList(
            trackList = style.gridAutoRows,
            availPx = rowAvailPx,
            gapPx = gapRow,
            fontSizePx = style.fontSizePx,
            vw = style.viewportWidthPx,
            vh = style.viewportHeightPx
        )

        val colCountBase = max(explicitCols.size, areaMaxCols).coerceAtLeast(1)
        val rowCountBase = max(explicitRows.size, areaMaxRows)
        val columnFlow = style.gridAutoFlow == CssGridAutoFlow.COLUMN || style.gridAutoFlow == CssGridAutoFlow.COLUMN_DENSE
        val denseFlow = style.gridAutoFlow == CssGridAutoFlow.DENSE ||
            style.gridAutoFlow == CssGridAutoFlow.ROW_DENSE ||
            style.gridAutoFlow == CssGridAutoFlow.COLUMN_DENSE

        val items = placeGridItems(flowChildren, areas, colCountBase, rowCountBase, columnFlow, denseFlow)
        val totalCols = max(colCountBase, items.maxOfOrNull { it.colEnd } ?: 1)
        val totalRows = max(rowCountBase, items.maxOfOrNull { it.rowEnd } ?: 1).coerceAtLeast(1)

        val colOccupied = BooleanArray(totalCols)
        val rowOccupied = BooleanArray(totalRows)
        for (item in items) {
            for (c in item.colStart until item.colEnd) {
                if (c in colOccupied.indices) colOccupied[c] = true
            }
            for (r in item.rowStart until item.rowEnd) {
                if (r in rowOccupied.indices) rowOccupied[r] = true
            }
        }

        val finalColSpecs = List(totalCols) { c ->
            val raw = when {
                c < explicitCols.size -> explicitCols[c]
                autoColSpecs.isNotEmpty() -> autoColSpecs[(c - explicitCols.size) % autoColSpecs.size]
                else -> TrackSizeSpec.Auto()
            }
            if (raw.isAutoFit && !colOccupied[c]) TrackSizeSpec.CollapsedZero else raw
        }
        val finalRowSpecs = List(totalRows) { r ->
            val raw = when {
                r < explicitRows.size -> explicitRows[r]
                autoRowSpecs.isNotEmpty() -> autoRowSpecs[(r - explicitRows.size) % autoRowSpecs.size]
                else -> TrackSizeSpec.Auto()
            }
            if (raw.isAutoFit && !rowOccupied[r]) TrackSizeSpec.CollapsedZero else raw
        }

        // Measure intrinsic (min-content / max-content) contributions per track
        val colIntrinsic = IntArray(totalCols)
        val colMinContent = IntArray(totalCols)
        for (item in items) {
            val cs = item.style
            val marginH = cs.margin.left + cs.margin.right
            val padBorderH = cs.padding.left + cs.padding.right + cs.borderLeftWidthPx.roundToInt() + cs.borderRightWidthPx.roundToInt()
            val isContentBox = cs.boxSizing == CssBoxSizing.CONTENT_BOX
            val explicitW = cs.widthCss?.takeUnless { isAutoCssLength(it) || (availW <= 0 && '%' in it) }?.let { w ->
                val p = engine.resolveCssDimensionPx(w, availW, cs.fontSizePx)
                if (p != null && isContentBox) p + padBorderH else p
            }
            val explicitMinW = cs.minWidthCss?.takeUnless { isAutoCssLength(it) || (availW <= 0 && '%' in it) }?.let { w ->
                val p = engine.resolveCssDimensionPx(w, availW, cs.fontSizePx)
                if (p != null && isContentBox) p + padBorderH else p
            }
            val isContainer = item.node.customMeasure == null && item.node.children.isNotEmpty()
            val isNoWrap = cs.whiteSpace.equals("nowrap", ignoreCase = true) ||
                cs.whiteSpace.equals("pre", ignoreCase = true)
            val needsMaxProbe = explicitW == null && isContainer
            val needsMinProbe = explicitMinW == null &&
                cs.overflowX == OverflowBehavior.VISIBLE &&
                !isNoWrap
            val savedSubtreeSizes = if (needsMaxProbe || needsMinProbe) {
                captureSubtreeMeasuredSizes(item.node)
            } else {
                null
            }
            val intrinsicFloorW = item.node.intrinsicWidth.roundToInt().coerceAtLeast(0)
            val probedMaxW = if (needsMaxProbe) {
                max(
                    engine.measureNode(
                        node = item.node,
                        availableWidth = 0,
                        availableHeight = availH,
                        hasDefiniteParentHeight = false,
                        hasDefiniteParentWidth = false,
                        shrinkToFitWidth = true
                    ).width,
                    intrinsicFloorW
                )
            } else {
                null
            }
            val leafCustomMaxW = if (explicitW == null && !isContainer) {
                item.node.customMeasure?.let { fn ->
                    val hasPercentCss = '%' in cs.widthCss.orEmpty() || '%' in cs.maxWidthCss.orEmpty()
                    val probeW = if (item.node.tagName == "#text" && item.node.children.isEmpty() && !hasPercentCss) {
                        Int.MAX_VALUE / 4
                    } else {
                        0
                    }
                    fn(probeW, availH, cs).width
                }
            } else {
                null
            }
            val outerMaxW = (explicitW
                ?: leafCustomMaxW
                ?: probedMaxW
                ?: item.node.measuredSize.width) + marginH
            val rawMinW = when {
                explicitMinW != null -> explicitMinW + marginH
                cs.overflowX != OverflowBehavior.VISIBLE -> marginH
                isNoWrap -> outerMaxW
                else -> computeGridItemMinContentWidth(engine, item.node, availH, isRootItem = true, depth = 0) + marginH
            }
            if (savedSubtreeSizes != null) {
                restoreSubtreeMeasuredSizes(savedSubtreeSizes)
            }
            val fixedExplicitW = if (explicitW != null && !('%' in cs.widthCss.orEmpty())) explicitW + marginH else null
            val outerMinW = if (fixedExplicitW != null) max(rawMinW, fixedExplicitW) else rawMinW
            item.minContentOuterW = outerMinW
            item.spanContribW = outerMaxW
            val span = (item.colEnd - item.colStart).coerceAtLeast(1)
            if (span == 1) {
                colIntrinsic[item.colStart] = max(colIntrinsic[item.colStart], outerMaxW)
                colMinContent[item.colStart] = max(colMinContent[item.colStart], outerMinW)
            }
        }

        val colWidths = resolveTracks(finalColSpecs, availW, gapCol, colIntrinsic, colMinContent, itemSpans = items, isCol = true)

        // Second pass: re-measure every grid item against its resolved column track width so
        // wrapped prose, nested blocks, and cards compute accurate row heights without overlapping.
        val rowIntrinsic = IntArray(totalRows)
        val rowMinContent = IntArray(totalRows)
        for (item in items) {
            var itemTrackW = 0
            for (c in item.colStart until item.colEnd) {
                itemTrackW += colWidths[c]
                if (c > item.colStart) itemTrackW += gapCol
            }
            val cs = item.style
            val availItemW = (itemTrackW - cs.margin.left - cs.margin.right).coerceAtLeast(1)
            val padBorderH = cs.padding.left + cs.padding.right + cs.borderLeftWidthPx.roundToInt() + cs.borderRightWidthPx.roundToInt()
            val isContentBox = cs.boxSizing == CssBoxSizing.CONTENT_BOX
            val explicitW = cs.widthCss?.takeUnless { isAutoCssLength(it) }?.let { w ->
                val p = engine.resolveCssDimensionPx(w, availItemW, cs.fontSizePx)
                if (p != null && isContentBox) p + padBorderH else p
            }
            val minItemW = cs.minWidthCss?.takeUnless { isAutoCssLength(it) }?.let { w ->
                val p = engine.resolveCssDimensionPx(w, availItemW, cs.fontSizePx)
                if (p != null && isContentBox) p + padBorderH else p
            } ?: 0
            val maxItemW = cs.maxWidthCss?.takeUnless { isAutoCssLength(it) || it.trim().equals("none", ignoreCase = true) }?.let { w ->
                val p = engine.resolveCssDimensionPx(w, availItemW, cs.fontSizePx)
                if (p != null && isContentBox) p + padBorderH else p
            }
            var measureW = (explicitW ?: availItemW).coerceAtLeast(minItemW)
            if (maxItemW != null) measureW = min(measureW, maxItemW)
            measureW = measureW.coerceAtLeast(1)

            val itemHasDefiniteRowH = (item.rowStart until item.rowEnd).all { r ->
                val sp = finalRowSpecs.getOrNull(r)
                sp is TrackSizeSpec.FixedPx || (sp is TrackSizeSpec.Percent && rowAvailPx > 0)
            }
            val isReplacedIntrinsic = AlienLayoutEngine.hasIntrinsicReplacedSize(item.node) &&
                item.node.attributes["data-stack-shrink-cross"] != "true"
            val jMode = if (cs.justifySelf != CssJustifySelf.AUTO) cs.justifySelf.cssValue else style.justifyItems.cssValue
            val shrinkItem = (jMode != "stretch" || isReplacedIntrinsic) && explicitW == null
            val heightIsAuto = isAutoCssLength(cs.heightCss)
            if (heightIsAuto && (measureW != item.node.measuredSize.width || !itemHasDefiniteRowH || shrinkItem)) {
                var remeasured = engine.measureNode(
                    node = item.node,
                    availableWidth = measureW,
                    availableHeight = availH,
                    hasDefiniteParentHeight = itemHasDefiniteRowH,
                    hasDefiniteParentWidth = true,
                    shrinkToFitWidth = shrinkItem
                )
                if (shrinkItem && remeasured.width > measureW) {
                    remeasured = engine.measureNode(
                        node = item.node,
                        availableWidth = measureW,
                        availableHeight = availH,
                        hasDefiniteParentHeight = itemHasDefiniteRowH,
                        hasDefiniteParentWidth = true,
                        shrinkToFitWidth = false
                    )
                }
                item.node.measuredSize = remeasured
            }
            val outerH = item.node.measuredSize.height + cs.margin.top + cs.margin.bottom
            if (item.rowEnd - item.rowStart == 1) {
                rowIntrinsic[item.rowStart] = max(rowIntrinsic[item.rowStart], outerH)
                rowMinContent[item.rowStart] = max(rowMinContent[item.rowStart], outerH)
            }
        }

        val rowHeights = resolveTracks(finalRowSpecs, rowAvailPx, gapRow, rowIntrinsic, rowMinContent, itemSpans = items, isCol = false)

        val nonCollapsedCols = finalColSpecs.count { it !== TrackSizeSpec.CollapsedZero }.coerceAtLeast(1)
        val nonCollapsedRows = finalRowSpecs.count { it !== TrackSizeSpec.CollapsedZero }.coerceAtLeast(1)
        val totalW = colWidths.sum() + gapCol * (nonCollapsedCols - 1).coerceAtLeast(0)
        val totalH = rowHeights.sum() + gapRow * (nonCollapsedRows - 1).coerceAtLeast(0)
        return GridSolution(colWidths, rowHeights, totalW, totalH, items)
    }

    private fun resolveTracks(
        specs: List<TrackSizeSpec>,
        availPx: Int,
        gapPx: Int,
        intrinsicSizes: IntArray,
        minContentSizes: IntArray,
        itemSpans: List<PlacedGridItem>,
        isCol: Boolean
    ): IntArray {
        val count = specs.size
        val sizes = IntArray(count)
        val growthLimits = IntArray(count)
        val isFlex = BooleanArray(count)
        val frFactors = FloatArray(count)
        val frFloors = IntArray(count)
        var totalFr = 0f

        fun resolveMinSize(spec: TrackSizeSpec, idx: Int): Int = when (spec) {
            is TrackSizeSpec.CollapsedZero -> 0
            is TrackSizeSpec.FixedPx -> spec.px.roundToInt().coerceAtLeast(0)
            is TrackSizeSpec.Percent -> if (availPx > 0) ((availPx * spec.pct / 100f).roundToInt()).coerceAtLeast(0) else minContentSizes[idx]
            is TrackSizeSpec.MinContent -> minContentSizes[idx]
            is TrackSizeSpec.MaxContent -> intrinsicSizes[idx]
            is TrackSizeSpec.FitContent -> minContentSizes[idx]
            is TrackSizeSpec.Auto -> minContentSizes[idx]
            is TrackSizeSpec.FlexFr -> minContentSizes[idx]
            is TrackSizeSpec.MinMax -> resolveMinSize(spec.minSpec, idx)
        }

        fun resolveNonFlexBound(spec: TrackSizeSpec, idx: Int): Int = when (spec) {
            is TrackSizeSpec.CollapsedZero -> 0
            is TrackSizeSpec.FixedPx -> spec.px.roundToInt().coerceAtLeast(0)
            is TrackSizeSpec.Percent -> if (availPx > 0) ((availPx * spec.pct / 100f).roundToInt()).coerceAtLeast(0) else intrinsicSizes[idx]
            is TrackSizeSpec.MinContent -> minContentSizes[idx]
            is TrackSizeSpec.MaxContent -> intrinsicSizes[idx]
            is TrackSizeSpec.FitContent -> {
                val lim = resolveNonFlexBound(spec.limitSpec, idx)
                min(intrinsicSizes[idx], max(minContentSizes[idx], lim))
            }
            is TrackSizeSpec.Auto -> intrinsicSizes[idx]
            is TrackSizeSpec.FlexFr -> intrinsicSizes[idx]
            is TrackSizeSpec.MinMax -> resolveNonFlexBound(spec.maxSpec, idx)
        }

        // W3C CSS Grid §11.4-11.5: Initialize base sizes and finite growth limits
        for (i in 0 until count) {
            when (val spec = specs[i]) {
                is TrackSizeSpec.CollapsedZero -> {
                    sizes[i] = 0
                    growthLimits[i] = 0
                }
                is TrackSizeSpec.FixedPx -> {
                    val v = spec.px.roundToInt().coerceAtLeast(0)
                    sizes[i] = v
                    growthLimits[i] = v
                }
                is TrackSizeSpec.Percent -> {
                    if (availPx > 0) {
                        val v = ((availPx * spec.pct / 100f).roundToInt()).coerceAtLeast(0)
                        sizes[i] = v
                        growthLimits[i] = v
                    } else {
                        val v = max(minContentSizes[i], intrinsicSizes[i])
                        sizes[i] = v
                        growthLimits[i] = v
                    }
                }
                is TrackSizeSpec.Auto -> {
                    sizes[i] = if (availPx > 0) minContentSizes[i] else intrinsicSizes[i]
                    growthLimits[i] = max(sizes[i], intrinsicSizes[i])
                }
                is TrackSizeSpec.MinContent -> {
                    sizes[i] = minContentSizes[i]
                    growthLimits[i] = minContentSizes[i]
                }
                is TrackSizeSpec.MaxContent -> {
                    sizes[i] = intrinsicSizes[i]
                    growthLimits[i] = intrinsicSizes[i]
                }
                is TrackSizeSpec.FitContent -> {
                    val lim = resolveNonFlexBound(spec.limitSpec, i)
                    val maxLim = max(minContentSizes[i], min(lim, intrinsicSizes[i]))
                    sizes[i] = if (availPx > 0) minContentSizes[i] else maxLim
                    growthLimits[i] = maxLim
                }
                is TrackSizeSpec.FlexFr -> {
                    isFlex[i] = true
                    frFactors[i] = spec.fr
                    frFloors[i] = minContentSizes[i].coerceAtLeast(0)
                    totalFr += spec.fr
                    sizes[i] = if (availPx > 0) frFloors[i] else intrinsicSizes[i]
                    growthLimits[i] = sizes[i]
                }
                is TrackSizeSpec.MinMax -> {
                    val minPx = resolveMinSize(spec.minSpec, i).coerceAtLeast(0)
                    sizes[i] = minPx
                    when (val mx = spec.maxSpec) {
                        is TrackSizeSpec.FlexFr -> {
                            isFlex[i] = true
                            frFactors[i] = mx.fr
                            frFloors[i] = minPx
                            totalFr += mx.fr
                            if (availPx <= 0) {
                                sizes[i] = max(sizes[i], intrinsicSizes[i])
                            }
                            growthLimits[i] = sizes[i]
                        }
                        is TrackSizeSpec.FixedPx -> {
                            val lim = max(minPx, mx.px.roundToInt().coerceAtLeast(0))
                            growthLimits[i] = lim
                            if (availPx <= 0) {
                                sizes[i] = max(minPx, min(lim, max(minPx, intrinsicSizes[i])))
                            }
                        }
                        is TrackSizeSpec.Percent -> {
                            val lim = if (availPx > 0) {
                                max(minPx, (availPx * mx.pct / 100f).roundToInt().coerceAtLeast(0))
                            } else {
                                max(minPx, intrinsicSizes[i])
                            }
                            growthLimits[i] = lim
                            if (availPx <= 0) {
                                sizes[i] = max(minPx, intrinsicSizes[i])
                            }
                        }
                        is TrackSizeSpec.Auto, is TrackSizeSpec.MaxContent -> {
                            val lim = max(minPx, intrinsicSizes[i])
                            growthLimits[i] = lim
                            if (availPx <= 0) sizes[i] = lim
                        }
                        is TrackSizeSpec.MinContent -> {
                            val lim = max(minPx, minContentSizes[i])
                            growthLimits[i] = lim
                            if (availPx <= 0) sizes[i] = lim
                        }
                        is TrackSizeSpec.FitContent -> {
                            val bound = resolveNonFlexBound(mx.limitSpec, i)
                            val lim = max(minPx, min(bound, intrinsicSizes[i]))
                            growthLimits[i] = lim
                            if (availPx <= 0) sizes[i] = lim
                        }
                        else -> {
                            val lim = max(minPx, resolveNonFlexBound(mx, i))
                            growthLimits[i] = lim
                            if (availPx <= 0) sizes[i] = lim
                        }
                    }
                }
            }
        }

        // Expand tracks if multi-span items exceed current spanned size (preferring flexible, then auto/growable)
        val sortedSpans = itemSpans
            .filter { (if (isCol) it.colEnd - it.colStart else it.rowEnd - it.rowStart) > 1 }
            .sortedBy { if (isCol) it.colEnd - it.colStart else it.rowEnd - it.rowStart }
        for (item in sortedSpans) {
            val start = if (isCol) item.colStart else item.rowStart
            val end = if (isCol) item.colEnd else item.rowEnd
            val itemOuter = if (isCol) {
                if (availPx > 0) item.minContentOuterW else item.spanContribW
            } else {
                item.node.measuredSize.height + item.style.margin.top + item.style.margin.bottom
            }
            var spanned = gapPx * (end - start - 1)
            for (k in start until end) spanned += sizes[k]
            if (itemOuter > spanned) {
                val extra = itemOuter - spanned
                val flexIndices = (start until end).filter { isFlex[it] }
                val growableIndices = flexIndices.ifEmpty {
                    (start until end).filter { k ->
                        val sp = specs[k]
                        sp is TrackSizeSpec.Auto ||
                            sp is TrackSizeSpec.MaxContent ||
                            sp is TrackSizeSpec.FitContent ||
                            (sp is TrackSizeSpec.MinMax && (sp.maxSpec is TrackSizeSpec.Auto || sp.maxSpec is TrackSizeSpec.MaxContent || sp.maxSpec is TrackSizeSpec.FitContent))
                    }
                }
                val nonFixedIndices = growableIndices.ifEmpty {
                    (start until end).filter { k ->
                        val sp = specs[k]
                        sp !is TrackSizeSpec.CollapsedZero && sp !is TrackSizeSpec.FixedPx
                    }
                }
                val targets = nonFixedIndices.ifEmpty {
                    (start until end).filter { specs[it] !== TrackSizeSpec.CollapsedZero }
                }
                if (targets.isNotEmpty()) {
                    val base = extra / targets.size
                    val rem = extra % targets.size
                    for ((idx, k) in targets.withIndex()) {
                        sizes[k] += base + (if (idx < rem) 1 else 0)
                        growthLimits[k] = max(growthLimits[k], sizes[k])
                        if (isFlex[k]) {
                            frFloors[k] = max(frFloors[k], sizes[k])
                        }
                    }
                }
            }
        }

        val activeCount = specs.count { it !== TrackSizeSpec.CollapsedZero }.coerceAtLeast(1)
        val totalGap = gapPx * (activeCount - 1).coerceAtLeast(0)

        // W3C CSS Grid §11.6: Maximize Tracks (expand non-flexible tracks up to their finite growth limits)
        if (availPx > 0) {
            var remFree = availPx - totalGap - sizes.sum()
            if (remFree > 0) {
                val maxFrozen = BooleanArray(count) { i -> isFlex[i] || sizes[i] >= growthLimits[i] }
                repeat(count + 1) {
                    val candidates = (0 until count).filter { !maxFrozen[it] }
                    if (candidates.isEmpty() || remFree <= 0) return@repeat
                    val share = remFree / candidates.size
                    val rem = remFree % candidates.size
                    var hitLimit = false
                    var spent = 0
                    for ((idx, k) in candidates.withIndex()) {
                        val add = share + (if (idx < rem) 1 else 0)
                        val room = growthLimits[k] - sizes[k]
                        if (add >= room) {
                            sizes[k] = growthLimits[k]
                            maxFrozen[k] = true
                            spent += room
                            hitLimit = true
                        }
                    }
                    if (hitLimit) {
                        remFree = (remFree - spent).coerceAtLeast(0)
                    } else {
                        for ((idx, k) in candidates.withIndex()) {
                            val add = share + (if (idx < rem) 1 else 0)
                            sizes[k] += add
                            maxFrozen[k] = true
                        }
                        remFree = 0
                        return@repeat
                    }
                }
            }
        }

        // W3C CSS Grid §11.7: Expand Flexible Tracks (distribute remaining free space among fr tracks)
        if (totalFr > 0f && availPx > 0) {
            var fixedSum = 0
            val frFrozen = BooleanArray(count)
            for (i in 0 until count) {
                if (!isFlex[i]) {
                    fixedSum += sizes[i]
                    frFrozen[i] = true
                }
            }

            var remainingFree = (availPx - fixedSum - totalGap).coerceAtLeast(0)
            repeat(count + 1) {
                var activeFrSum = 0f
                for (i in 0 until count) {
                    if (!frFrozen[i]) activeFrSum += frFactors[i]
                }
                if (activeFrSum <= 0f) return@repeat

                val effectiveFree = if (activeFrSum < 1f) (remainingFree * activeFrSum).roundToInt() else remainingFree
                var frozeFloor = false
                for (i in 0 until count) {
                    if (frFrozen[i]) continue
                    val share = effectiveFree * (frFactors[i] / activeFrSum)
                    if (share < frFloors[i].toFloat()) {
                        sizes[i] = frFloors[i]
                        frFrozen[i] = true
                        remainingFree = (remainingFree - frFloors[i]).coerceAtLeast(0)
                        frozeFloor = true
                    }
                }
                if (!frozeFloor) {
                    var allocated = 0
                    var frAccum = 0f
                    var lastUnfrozen = -1
                    for (i in 0 until count) {
                        if (!frFrozen[i]) lastUnfrozen = i
                    }
                    for (i in 0 until count) {
                        if (frFrozen[i]) continue
                        frAccum += frFactors[i]
                        val nextCum = if (i == lastUnfrozen) {
                            effectiveFree
                        } else {
                            ((effectiveFree.toDouble() * frAccum.toDouble()) / activeFrSum.toDouble()).roundToInt()
                        }
                        val share = (nextCum - allocated).coerceAtLeast(frFloors[i])
                        sizes[i] = share
                        allocated += share
                        frFrozen[i] = true
                    }
                    return@repeat
                }
            }
        }
        return sizes
    }

    private fun placeGridItems(
        children: List<AlienWidgetNode>,
        areas: Map<String, NamedArea>,
        explicitCols: Int,
        explicitRows: Int,
        columnFlow: Boolean,
        denseFlow: Boolean
    ): List<PlacedGridItem> {
        val occupancy = ArrayList<BooleanArray>()
        fun ensureRows(rowsNeeded: Int, colsNeeded: Int) {
            while (occupancy.size < rowsNeeded) {
                occupancy.add(BooleanArray(colsNeeded.coerceAtLeast(explicitCols)))
            }
            for (r in occupancy.indices) {
                if (occupancy[r].size < colsNeeded) {
                    val bigger = BooleanArray(colsNeeded)
                    occupancy[r].copyInto(bigger)
                    occupancy[r] = bigger
                }
            }
        }
        fun isFree(r0: Int, c0: Int, rSpan: Int, cSpan: Int): Boolean {
            for (r in r0 until r0 + rSpan) {
                if (r >= occupancy.size) continue
                val rowArr = occupancy[r]
                for (c in c0 until c0 + cSpan) {
                    if (c < rowArr.size && rowArr[c]) return false
                }
            }
            return true
        }
        fun markOccupied(r0: Int, r1: Int, c0: Int, c1: Int) {
            ensureRows(r1, max(explicitCols, c1))
            for (r in r0 until r1) {
                for (c in c0 until c1) {
                    occupancy[r][c] = true
                }
            }
        }

        val styledChildren = children.sortedBy { it.resolveVisualStyle().order }
        val result = ArrayList<PlacedGridItem>(styledChildren.size)
        val unplaced = mutableListOf<Triple<AlienWidgetNode, AlienResolvedVisualStyle, Pair<Int, Int>>>()

        // Pass 1: Explicitly placed items (`grid-area`, `grid-column`+`grid-row`)
        for (child in styledChildren) {
            val cs = child.resolveVisualStyle()
            val named = (cs.gridArea as? CssGridArea.Named)?.name?.trim()?.let { areas[it] }
            if (named != null) {
                markOccupied(named.rowStart, named.rowEnd, named.colStart, named.colEnd)
                result.add(PlacedGridItem(child, cs, named.colStart, named.colEnd, named.rowStart, named.rowEnd))
                continue
            }

            val areaLines = cs.gridArea as? CssGridArea.Lines
            val colLine = resolveLinePlacement(
                placement = cs.gridColumn,
                explicitStart = cs.gridColumnStart ?: areaLines?.columnStart,
                explicitEnd = cs.gridColumnEnd ?: areaLines?.columnEnd,
                explicitLineCount = explicitCols
            )
            val rowLine = resolveLinePlacement(
                placement = cs.gridRow,
                explicitStart = cs.gridRowStart ?: areaLines?.rowStart,
                explicitEnd = cs.gridRowEnd ?: areaLines?.rowEnd,
                explicitLineCount = max(explicitRows, 1)
            )
            if (colLine.start != null && rowLine.start != null) {
                val c0 = colLine.start
                val c1 = c0 + colLine.span
                val r0 = rowLine.start
                val r1 = r0 + rowLine.span
                markOccupied(r0, r1, c0, c1)
                result.add(PlacedGridItem(child, cs, c0, c1, r0, r1))
            } else {
                unplaced.add(Triple(child, cs, colLine.span to rowLine.span))
            }
        }

        // Pass 2: Auto-placement cursor for remaining items
        var curRow = 0
        var curCol = 0
        val gridColsLimit = max(explicitCols, result.maxOfOrNull { it.colEnd } ?: 1).coerceAtLeast(1)
        val gridRowsLimit = max(explicitRows, result.maxOfOrNull { it.rowEnd } ?: 1).coerceAtLeast(1)

        for ((child, cs, spans) in unplaced) {
            val areaLines = cs.gridArea as? CssGridArea.Lines
            val colLine = resolveLinePlacement(cs.gridColumn, cs.gridColumnStart ?: areaLines?.columnStart, cs.gridColumnEnd ?: areaLines?.columnEnd, gridColsLimit)
            val rowLine = resolveLinePlacement(cs.gridRow, cs.gridRowStart ?: areaLines?.rowStart, cs.gridRowEnd ?: areaLines?.rowEnd, gridRowsLimit)
            val cSpan = colLine.span.coerceIn(1, max(gridColsLimit, colLine.span))
            val rSpan = rowLine.span.coerceAtLeast(1)

            if (colLine.start != null) {
                val fixedC = colLine.start
                var rSearch = if (denseFlow) 0 else curRow
                while (!isFree(rSearch, fixedC, rSpan, cSpan)) rSearch++
                markOccupied(rSearch, rSearch + rSpan, fixedC, fixedC + cSpan)
                result.add(PlacedGridItem(child, cs, fixedC, fixedC + cSpan, rSearch, rSearch + rSpan))
                if (!denseFlow) {
                    curRow = rSearch
                    curCol = fixedC + cSpan
                }
            } else if (rowLine.start != null) {
                val fixedR = rowLine.start
                var cSearch = if (denseFlow) 0 else curCol
                while (!isFree(fixedR, cSearch, rSpan, cSpan)) cSearch++
                markOccupied(fixedR, fixedR + rSpan, cSearch, cSearch + cSpan)
                result.add(PlacedGridItem(child, cs, cSearch, cSearch + cSpan, fixedR, fixedR + rSpan))
                if (!denseFlow) {
                    curRow = fixedR
                    curCol = cSearch + cSpan
                }
            } else if (!columnFlow) {
                var r = if (denseFlow) 0 else curRow
                var c = if (denseFlow) 0 else curCol
                while (true) {
                    if (c + cSpan > gridColsLimit) {
                        r++
                        c = 0
                        continue
                    }
                    if (isFree(r, c, rSpan, cSpan)) break
                    c++
                }
                markOccupied(r, r + rSpan, c, c + cSpan)
                result.add(PlacedGridItem(child, cs, c, c + cSpan, r, r + rSpan))
                if (!denseFlow) {
                    curRow = r
                    curCol = c + cSpan
                }
            } else {
                var c = if (denseFlow) 0 else curCol
                var r = if (denseFlow) 0 else curRow
                while (true) {
                    if (r + rSpan > gridRowsLimit) {
                        c++
                        r = 0
                        continue
                    }
                    if (isFree(r, c, rSpan, cSpan)) break
                    r++
                }
                markOccupied(r, r + rSpan, c, c + cSpan)
                result.add(PlacedGridItem(child, cs, c, c + cSpan, r, r + rSpan))
                if (!denseFlow) {
                    curCol = c
                    curRow = r + rSpan
                }
            }
        }
        return result
    }

    private data class LinePlacement(val start: Int?, val span: Int)

    private fun resolveLinePlacement(
        placement: CssGridPlacement?,
        explicitStart: CssGridLine?,
        explicitEnd: CssGridLine?,
        explicitLineCount: Int
    ): LinePlacement {
        val sLine = explicitStart ?: placement?.start
        val eLine = explicitEnd ?: placement?.end
        if (sLine == null && eLine == null) return LinePlacement(null, 1)

        fun resolveIndex(line: CssGridLine): Int? = when (line) {
            is CssGridLine.Index -> if (line.line > 0) line.line - 1 else (explicitLineCount + 1 + line.line).coerceAtLeast(0)
            is CssGridLine.Named -> line.index?.let { n ->
                if (n > 0) n - 1 else (explicitLineCount + 1 + n).coerceAtLeast(0)
            }
            else -> null
        }

        if (sLine is CssGridLine.Span) {
            val spanCount = sLine.count.coerceAtLeast(1)
            val end0 = if (eLine != null && eLine !is CssGridLine.Span) resolveIndex(eLine) else null
            return if (end0 != null) {
                LinePlacement((end0 - spanCount).coerceAtLeast(0), spanCount)
            } else {
                LinePlacement(null, spanCount)
            }
        }

        val start0 = sLine?.let(::resolveIndex)
        if (start0 == null) {
            if (eLine is CssGridLine.Span) {
                return LinePlacement(null, eLine.count.coerceAtLeast(1))
            }
            val end0 = eLine?.let(::resolveIndex)
            return if (end0 != null) {
                LinePlacement((end0 - 1).coerceAtLeast(0), 1)
            } else {
                LinePlacement(null, 1)
            }
        }

        return when (eLine) {
            null -> LinePlacement(start0, 1)
            is CssGridLine.Span -> LinePlacement(start0, eLine.count.coerceAtLeast(1))
            else -> {
                val end0 = resolveIndex(eLine)
                if (end0 == null) {
                    LinePlacement(start0, 1)
                } else if (end0 > start0) {
                    LinePlacement(start0, end0 - start0)
                } else if (end0 < start0) {
                    LinePlacement(end0, (start0 - end0).coerceAtLeast(1))
                } else {
                    LinePlacement(start0, 1)
                }
            }
        }
    }

    private fun resolveTemplateAreas(areas: CssGridTemplateAreas?): Map<String, NamedArea> {
        if (areas == null || areas.isNone) return emptyMap()
        val out = linkedMapOf<String, NamedArea>()
        for ((rowIdx, row) in areas.rows.withIndex()) {
            for ((colIdx, name) in row.withIndex()) {
                if (name.isNullOrBlank()) continue
                val existing = out[name]
                out[name] = if (existing == null) {
                    NamedArea(colIdx, colIdx + 1, rowIdx, rowIdx + 1)
                } else {
                    NamedArea(
                        min(existing.colStart, colIdx),
                        max(existing.colEnd, colIdx + 1),
                        min(existing.rowStart, rowIdx),
                        max(existing.rowEnd, rowIdx + 1)
                    )
                }
            }
        }
        return out
    }

    private fun resolveTrackList(
        trackList: CssGridTrackList?,
        availPx: Int,
        gapPx: Int,
        fontSizePx: Float,
        vw: Float,
        vh: Float
    ): List<TrackSizeSpec> {
        if (trackList == null || trackList.isNone || trackList.tracks.isEmpty()) return emptyList()
        val out = mutableListOf<TrackSizeSpec>()
        appendTrackEntries(trackList.tracks, out, availPx, gapPx, fontSizePx, vw, vh)
        return out
    }

    private fun appendTrackEntries(
        tracks: List<CssGridTrackSize>,
        out: MutableList<TrackSizeSpec>,
        availPx: Int,
        gapPx: Int,
        fontSizePx: Float,
        vw: Float,
        vh: Float,
        markAutoFit: Boolean = false
    ) {
        for (entry in tracks) {
            when (entry) {
                is CssGridTrackSize.Repeat -> {
                    val patternSpecs = mutableListOf<TrackSizeSpec>()
                    val isAutoFitRepeat = entry.count is CssGridRepeatCount.AutoFit
                    appendTrackEntries(entry.tracks, patternSpecs, availPx, gapPx, fontSizePx, vw, vh, markAutoFit = isAutoFitRepeat || markAutoFit)
                    if (patternSpecs.isEmpty()) continue
                    val repCount = when (val c = entry.count) {
                        is CssGridRepeatCount.AutoFill,
                        is CssGridRepeatCount.AutoFit -> {
                            val minTrackW = patternSpecs.sumOf { spec ->
                                when (spec) {
                                    is TrackSizeSpec.FixedPx -> spec.px.roundToInt()
                                    is TrackSizeSpec.Percent -> if (availPx > 0) (availPx * spec.pct / 100f).roundToInt() else 60
                                    is TrackSizeSpec.MinMax -> when (val ms = spec.minSpec) {
                                        is TrackSizeSpec.FixedPx -> ms.px.roundToInt()
                                        is TrackSizeSpec.Percent -> if (availPx > 0) (availPx * ms.pct / 100f).roundToInt() else 60
                                        else -> 60
                                    }
                                    else -> 60
                                }
                            }.coerceAtLeast(1)
                            if (availPx > 0) {
                                ((availPx + gapPx) / (minTrackW + gapPx)).coerceAtLeast(1)
                            } else 1
                        }
                        is CssGridRepeatCount.Fixed -> c.count.coerceIn(1, 64)
                    }
                    repeat(repCount) { out.addAll(patternSpecs) }
                }
                is CssGridTrackSize.Fixed -> {
                    out.add(resolveLengthAsTrackSpec(entry.length, availPx, fontSizePx, vw, vh, markAutoFit))
                }
                is CssGridTrackSize.MinMax -> {
                    val minSpec = resolveLengthAsTrackSpec(entry.min, availPx, fontSizePx, vw, vh, markAutoFit)
                    val maxSpec = resolveLengthAsTrackSpec(entry.max, availPx, fontSizePx, vw, vh, markAutoFit)
                    out.add(TrackSizeSpec.MinMax(minSpec, maxSpec, isAutoFit = markAutoFit))
                }
                is CssGridTrackSize.FitContent -> {
                    val limitSpec = resolveLengthAsTrackSpec(entry.limit, availPx, fontSizePx, vw, vh, markAutoFit)
                    out.add(TrackSizeSpec.FitContent(limitSpec, isAutoFit = markAutoFit))
                }
            }
        }
    }

    private fun computeGridItemMinContentWidth(
        engine: AlienLayoutEngine,
        node: AlienWidgetNode,
        availH: Int,
        isRootItem: Boolean = true,
        depth: Int = 0
    ): Int {
        if (depth > 24) return 0
        val style = node.resolveVisualStyle()
        val padBorderH = style.padding.left + style.padding.right +
            style.borderLeftWidthPx.roundToInt() + style.borderRightWidthPx.roundToInt()
        if (!isRootItem) {
            val rawW = style.widthCss?.trim()?.lowercase()
            if (!rawW.isNullOrBlank() &&
                rawW != "auto" &&
                rawW != "min-content" &&
                rawW != "max-content" &&
                rawW != "fit-content" &&
                '%' !in rawW
            ) {
                val px = engine.resolveCssDimensionPx(rawW, 0, style.fontSizePx)
                if (px != null) {
                    val outer = if (style.boxSizing == CssBoxSizing.CONTENT_BOX) px + padBorderH else px
                    if (outer > 0) return outer
                }
            }
        }
        val isNoWrap = style.whiteSpace.equals("nowrap", ignoreCase = true) ||
            style.whiteSpace.equals("pre", ignoreCase = true)
        if (node.customMeasure != null) {
            if (isNoWrap) {
                return node.customMeasure!!.invoke(0, availH, style).width.coerceAtLeast(0)
            }
            val minSz = node.customMeasure!!.invoke(1, availH, style)
            if (minSz.width <= 1 && node.tagName == "#text") {
                val maxSz = node.customMeasure!!.invoke(0, availH, style)
                if (minSz.height <= maxSz.height) {
                    return maxSz.width.coerceAtLeast(0)
                }
            }
            return minSz.width.coerceAtLeast(0)
        }
        val intrinsicW = node.intrinsicWidth.roundToInt().coerceAtLeast(0)
        if (intrinsicW > 0) {
            return intrinsicW + padBorderH
        }
        if (node.children.isEmpty()) {
            return (node.preferredSize?.width ?: 0).coerceAtLeast(0) + padBorderH
        }
        if (!isRootItem && style.overflowX != OverflowBehavior.VISIBLE) {
            return padBorderH
        }
        if (isNoWrap) {
            return engine.measureNode(
                node = node,
                availableWidth = 0,
                availableHeight = availH,
                hasDefiniteParentHeight = false,
                hasDefiniteParentWidth = false,
                shrinkToFitWidth = true
            ).width.coerceAtLeast(0)
        }
        val flowChildren = node.children.filter { child ->
            if (!child.visible) return@filter false
            val cs = child.resolveVisualStyle()
            cs.display != "none" && cs.position != "absolute" && cs.position != "fixed"
        }
        if (flowChildren.isEmpty()) {
            return padBorderH.coerceAtLeast(intrinsicW)
        }

        if (isGridContainer(style, node)) {
            val gapCol = (if (style.columnGapPx > 0f) style.columnGapPx else style.gapPx).roundToInt().coerceAtLeast(0)
            val areas = resolveTemplateAreas(style.gridTemplateAreas)
            val templateRows = style.gridTemplateAreas?.takeIf { !it.isNone }?.rows.orEmpty()
            val areaMaxCols = max(
                areas.values.maxOfOrNull { it.colEnd } ?: 0,
                templateRows.maxOfOrNull { it.size } ?: 0
            )
            val areaMaxRows = max(
                areas.values.maxOfOrNull { it.rowEnd } ?: 0,
                templateRows.size
            )
            val explicitCols = resolveTrackList(
                trackList = style.gridTemplateColumns,
                availPx = 0,
                gapPx = gapCol,
                fontSizePx = style.fontSizePx,
                vw = style.viewportWidthPx,
                vh = style.viewportHeightPx
            )
            val explicitRows = resolveTrackList(
                trackList = style.gridTemplateRows,
                availPx = 0,
                gapPx = 0,
                fontSizePx = style.fontSizePx,
                vw = style.viewportWidthPx,
                vh = style.viewportHeightPx
            )
            val colCountBase = max(explicitCols.size, areaMaxCols).coerceAtLeast(1)
            val rowCountBase = max(explicitRows.size, areaMaxRows)
            val columnFlow = style.gridAutoFlow == CssGridAutoFlow.COLUMN || style.gridAutoFlow == CssGridAutoFlow.COLUMN_DENSE
            val denseFlow = style.gridAutoFlow == CssGridAutoFlow.DENSE ||
                style.gridAutoFlow == CssGridAutoFlow.ROW_DENSE ||
                style.gridAutoFlow == CssGridAutoFlow.COLUMN_DENSE
            val nestedItems = placeGridItems(flowChildren, areas, colCountBase, rowCountBase, columnFlow, denseFlow)
            val totalCols = max(colCountBase, nestedItems.maxOfOrNull { it.colEnd } ?: 1)
            val colOccupied = BooleanArray(totalCols)
            for (ni in nestedItems) {
                for (c in ni.colStart until ni.colEnd) {
                    if (c in colOccupied.indices) colOccupied[c] = true
                }
            }
            val autoColSpecs = resolveTrackList(
                trackList = style.gridAutoColumns,
                availPx = 0,
                gapPx = gapCol,
                fontSizePx = style.fontSizePx,
                vw = style.viewportWidthPx,
                vh = style.viewportHeightPx
            )
            fun colSpecAt(c: Int): TrackSizeSpec = when {
                c < explicitCols.size -> explicitCols[c]
                autoColSpecs.isNotEmpty() -> autoColSpecs[(c - explicitCols.size) % autoColSpecs.size]
                else -> TrackSizeSpec.Auto()
            }
            val colMins = IntArray(totalCols)
            for (c in 0 until totalCols) {
                val rawSpec = colSpecAt(c)
                if (rawSpec.isAutoFit && !colOccupied[c]) continue
                when (rawSpec) {
                    is TrackSizeSpec.FixedPx -> colMins[c] = rawSpec.px.roundToInt().coerceAtLeast(0)
                    is TrackSizeSpec.MinMax -> {
                        val ms = rawSpec.minSpec
                        if (ms is TrackSizeSpec.FixedPx) colMins[c] = ms.px.roundToInt().coerceAtLeast(0)
                    }
                    else -> {}
                }
            }
            for (ni in nestedItems) {
                val ncs = ni.style
                val nm = ncs.margin.left + ncs.margin.right
                val itemMin = computeGridItemMinContentWidth(engine, ni.node, availH, isRootItem = false, depth = depth + 1) + nm
                val span = (ni.colEnd - ni.colStart).coerceAtLeast(1)
                if (span == 1) {
                    val c = ni.colStart
                    val rawSpec = colSpecAt(c)
                    if (rawSpec !is TrackSizeSpec.FixedPx) {
                        val capped = if (rawSpec is TrackSizeSpec.MinMax && rawSpec.maxSpec is TrackSizeSpec.FixedPx) {
                            min(itemMin, rawSpec.maxSpec.px.roundToInt().coerceAtLeast(0))
                        } else {
                            itemMin
                        }
                        colMins[c] = max(colMins[c], capped)
                    }
                } else {
                    val spanned = (ni.colStart until ni.colEnd).sumOf { colMins[it] } + gapCol * (span - 1)
                    if (itemMin > spanned) {
                        val extra = itemMin - spanned
                        val base = extra / span
                        val rem = extra % span
                        for (offset in 0 until span) {
                            colMins[ni.colStart + offset] += base + (if (offset < rem) 1 else 0)
                        }
                    }
                }
            }
            val activeCols = (0 until totalCols).count { c ->
                val rawSpec = colSpecAt(c)
                !(rawSpec.isAutoFit && !colOccupied[c])
            }.coerceAtLeast(1)
            val agg = colMins.sum() + gapCol * (activeCols - 1).coerceAtLeast(0)
            return (agg + padBorderH).coerceAtLeast(intrinsicW)
        }

        val isRowFlexNoWrap = AlienFlexLayoutSolver.isFlexContainer(style, node) &&
            (style.flexDirection == FlexDirection.ROW || style.flexDirection == FlexDirection.ROW_REVERSE) &&
            style.flexWrap == FlexWrap.NOWRAP
        val gapCol = if (isRowFlexNoWrap) {
            (if (style.columnGapPx > 0f) style.columnGapPx else style.gapPx).roundToInt().coerceAtLeast(0)
        } else {
            0
        }

        var agg = 0
        for ((idx, child) in flowChildren.withIndex()) {
            val cs = child.resolveVisualStyle()
            val childMarginH = cs.margin.left + cs.margin.right
            val childMinW = computeGridItemMinContentWidth(
                engine = engine,
                node = child,
                availH = availH,
                isRootItem = false,
                depth = depth + 1
            )
            if (isRowFlexNoWrap) {
                if (idx > 0) agg += gapCol
                agg += childMinW + childMarginH
            } else {
                agg = max(agg, childMinW + childMarginH)
            }
        }
        return (agg + padBorderH).coerceAtLeast(intrinsicW)
    }

    private fun captureSubtreeMeasuredSizes(root: AlienWidgetNode): List<Pair<AlienWidgetNode, Size>> {
        val out = ArrayList<Pair<AlienWidgetNode, Size>>()
        fun visit(n: AlienWidgetNode) {
            out.add(n to n.measuredSize)
            for (c in n.children) visit(c)
        }
        visit(root)
        return out
    }

    private fun restoreSubtreeMeasuredSizes(saved: List<Pair<AlienWidgetNode, Size>>) {
        for ((n, sz) in saved) {
            n.measuredSize = sz
        }
    }

    private fun isAutoCssLength(raw: String?): Boolean =
        raw.isNullOrBlank() || raw.trim().equals("auto", ignoreCase = true)

    private fun resolveLengthAsTrackSpec(
        len: CssLength,
        availPx: Int,
        fontSizePx: Float,
        vw: Float,
        vh: Float,
        isAutoFit: Boolean = false
    ): TrackSizeSpec = when {
        len.unit == CssUnit.MIN_CONTENT -> TrackSizeSpec.MinContent(isAutoFit)
        len.unit == CssUnit.MAX_CONTENT -> TrackSizeSpec.MaxContent(isAutoFit)
        len.unit == CssUnit.FIT_CONTENT -> TrackSizeSpec.FitContent(TrackSizeSpec.Auto(isAutoFit), isAutoFit)
        len.isAuto -> TrackSizeSpec.Auto(isAutoFit)
        len.unit == CssUnit.FR -> TrackSizeSpec.FlexFr(len.value.coerceAtLeast(0f), isAutoFit)
        len.unit == CssUnit.PERCENT && len.calc == null -> TrackSizeSpec.Percent(len.value, isAutoFit)
        else -> {
            val px = len.resolvePx(availPx.toFloat(), 16f, fontSizePx, vw, vh)
            if (px != null) TrackSizeSpec.FixedPx(px, isAutoFit) else TrackSizeSpec.Auto(isAutoFit)
        }
    }
}
