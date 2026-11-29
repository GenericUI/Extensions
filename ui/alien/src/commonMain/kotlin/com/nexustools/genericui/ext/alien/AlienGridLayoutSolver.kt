package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.enums.bootstrap.JustifyContent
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
        var rowEnd: Int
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
        gapCol: Int
    ): Size {
        val solution = solveGrid(engine, style, flowChildren, innerAvailW, innerAvailH, gapRow, gapCol)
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
        val solution = solveGrid(engine, style, flowChildren, contentW, contentH, gapRow, gapCol)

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

            val explicitW = cs.widthCss?.let { w ->
                val p = engine.resolveCssDimensionPx(w, availItemW, cs.fontSizePx)
                if (p != null && cs.boxSizing == CssBoxSizing.CONTENT_BOX) p + padBorderH else p
            }
            val jMode = if (cs.justifySelf != CssJustifySelf.AUTO) cs.justifySelf.cssValue else style.justifyItems.cssValue
            val finalW = when {
                explicitW != null -> explicitW.coerceAtLeast(1)
                jMode == "stretch" -> availItemW
                else -> min(availItemW, item.node.measuredSize.width.coerceAtLeast(1))
            }

            if (finalW != item.node.measuredSize.width && cs.heightCss == null && item.node.customMeasure != null) {
                item.node.measuredSize = item.node.customMeasure!!.invoke(finalW, availItemH, cs)
            }

            val explicitH = cs.heightCss?.let { h ->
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
            val finalH = when {
                explicitH != null -> explicitH.coerceAtLeast(1)
                aMode == "stretch" -> availItemH
                else -> min(availItemH, item.node.measuredSize.height.coerceAtLeast(1))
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
        gapCol: Int
    ): GridSolution {
        val areas = resolveTemplateAreas(style.gridTemplateAreas)
        val areaMaxCols = areas.values.maxOfOrNull { it.colEnd } ?: 0
        val areaMaxRows = areas.values.maxOfOrNull { it.rowEnd } ?: 0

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
            availPx = availH,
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
            availPx = availH,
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
                autoColSpecs.isNotEmpty() -> autoColSpecs[c % autoColSpecs.size]
                else -> TrackSizeSpec.Auto()
            }
            if (raw.isAutoFit && !colOccupied[c]) TrackSizeSpec.CollapsedZero else raw
        }
        val finalRowSpecs = List(totalRows) { r ->
            val raw = when {
                r < explicitRows.size -> explicitRows[r]
                autoRowSpecs.isNotEmpty() -> autoRowSpecs[r % autoRowSpecs.size]
                else -> TrackSizeSpec.Auto()
            }
            if (raw.isAutoFit && !rowOccupied[r]) TrackSizeSpec.CollapsedZero else raw
        }

        // Measure intrinsic (min-content / max-content) contributions per track
        val colIntrinsic = IntArray(totalCols)
        val colMinContent = IntArray(totalCols)
        for (item in items) {
            val marginH = item.style.margin.left + item.style.margin.right
            val outerMaxW = (item.node.customMeasure?.invoke(Int.MAX_VALUE / 4, availH, item.style)?.width
                ?: item.node.measuredSize.width) + marginH
            val outerMinW = (item.node.customMeasure?.invoke(1, availH, item.style)?.width
                ?: item.node.intrinsicWidth.roundToInt().coerceAtLeast(0)) + marginH
            val span = (item.colEnd - item.colStart).coerceAtLeast(1)
            if (span == 1) {
                colIntrinsic[item.colStart] = max(colIntrinsic[item.colStart], outerMaxW)
                colMinContent[item.colStart] = max(colMinContent[item.colStart], outerMinW)
            }
        }

        val colWidths = resolveTracks(finalColSpecs, availW, gapCol, colIntrinsic, colMinContent, itemSpans = items, isCol = true)

        // Second pass on items whose height changes with resolved column width
        val rowIntrinsic = IntArray(totalRows)
        val rowMinContent = IntArray(totalRows)
        for (item in items) {
            var itemTrackW = 0
            for (c in item.colStart until item.colEnd) {
                itemTrackW += colWidths[c]
                if (c > item.colStart) itemTrackW += gapCol
            }
            val netW = (itemTrackW - item.style.margin.left - item.style.margin.right).coerceAtLeast(1)
            if (netW != item.node.measuredSize.width && item.style.heightCss == null && item.node.customMeasure != null) {
                item.node.measuredSize = item.node.customMeasure!!.invoke(netW, availH, item.style)
            }
            val outerH = item.node.measuredSize.height + item.style.margin.top + item.style.margin.bottom
            if (item.rowEnd - item.rowStart == 1) {
                rowIntrinsic[item.rowStart] = max(rowIntrinsic[item.rowStart], outerH)
                rowMinContent[item.rowStart] = max(rowMinContent[item.rowStart], outerH)
            } else {
                val perRow = (outerH / (item.rowEnd - item.rowStart)).coerceAtLeast(1)
                for (r in item.rowStart until item.rowEnd) {
                    rowIntrinsic[r] = max(rowIntrinsic[r], perRow)
                    rowMinContent[r] = max(rowMinContent[r], perRow)
                }
            }
        }

        val rowHeights = resolveTracks(finalRowSpecs, availH, gapRow, rowIntrinsic, rowMinContent, itemSpans = items, isCol = false)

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
        var totalFr = 0f

        fun resolveNonFlexSize(spec: TrackSizeSpec, idx: Int): Int = when (spec) {
            is TrackSizeSpec.CollapsedZero -> 0
            is TrackSizeSpec.FixedPx -> spec.px.roundToInt().coerceAtLeast(0)
            is TrackSizeSpec.Percent -> ((availPx * spec.pct / 100f).roundToInt()).coerceAtLeast(0)
            is TrackSizeSpec.MinContent -> minContentSizes[idx]
            is TrackSizeSpec.MaxContent -> intrinsicSizes[idx]
            is TrackSizeSpec.FitContent -> {
                val lim = resolveNonFlexSize(spec.limitSpec, idx)
                min(intrinsicSizes[idx], max(minContentSizes[idx], lim))
            }
            is TrackSizeSpec.Auto -> intrinsicSizes[idx]
            is TrackSizeSpec.FlexFr -> intrinsicSizes[idx]
            is TrackSizeSpec.MinMax -> resolveNonFlexSize(spec.minSpec, idx)
        }

        for (i in 0 until count) {
            when (val spec = specs[i]) {
                is TrackSizeSpec.CollapsedZero -> sizes[i] = 0
                is TrackSizeSpec.FixedPx -> sizes[i] = spec.px.roundToInt().coerceAtLeast(0)
                is TrackSizeSpec.Percent -> sizes[i] = ((availPx * spec.pct / 100f).roundToInt()).coerceAtLeast(0)
                is TrackSizeSpec.Auto -> sizes[i] = intrinsicSizes[i]
                is TrackSizeSpec.MinContent -> sizes[i] = minContentSizes[i]
                is TrackSizeSpec.MaxContent -> sizes[i] = intrinsicSizes[i]
                is TrackSizeSpec.FitContent -> {
                    val lim = resolveNonFlexSize(spec.limitSpec, i)
                    sizes[i] = min(intrinsicSizes[i], max(minContentSizes[i], lim))
                }
                is TrackSizeSpec.FlexFr -> {
                    sizes[i] = minContentSizes[i]
                    totalFr += spec.fr
                }
                is TrackSizeSpec.MinMax -> {
                    val minPx = resolveNonFlexSize(spec.minSpec, i)
                    sizes[i] = max(minPx, 0)
                    when (val mx = spec.maxSpec) {
                        is TrackSizeSpec.FlexFr -> totalFr += mx.fr
                        is TrackSizeSpec.Auto, is TrackSizeSpec.MaxContent ->
                            sizes[i] = max(sizes[i], intrinsicSizes[i])
                        is TrackSizeSpec.MinContent ->
                            sizes[i] = max(sizes[i], minContentSizes[i])
                        is TrackSizeSpec.FixedPx ->
                            sizes[i] = max(sizes[i], min(mx.px.roundToInt(), max(minPx, intrinsicSizes[i])))
                        is TrackSizeSpec.Percent ->
                            sizes[i] = max(sizes[i], min((availPx * mx.pct / 100f).roundToInt(), max(minPx, intrinsicSizes[i])))
                        else -> {}
                    }
                }
            }
        }

        // Expand tracks if multi-span items exceed current spanned width
        for (item in itemSpans) {
            val start = if (isCol) item.colStart else item.rowStart
            val end = if (isCol) item.colEnd else item.rowEnd
            if (end - start <= 1) continue
            val itemOuter = if (isCol) {
                item.node.measuredSize.width + item.style.margin.left + item.style.margin.right
            } else {
                item.node.measuredSize.height + item.style.margin.top + item.style.margin.bottom
            }
            var spanned = gapPx * (end - start - 1)
            for (k in start until end) spanned += sizes[k]
            if (itemOuter > spanned) {
                val extra = itemOuter - spanned
                val per = extra / (end - start)
                for (k in start until end) {
                    if (specs[k] !== TrackSizeSpec.CollapsedZero) sizes[k] += per
                }
            }
        }

        if (totalFr > 0f && availPx > 0) {
            val activeCount = specs.count { it !== TrackSizeSpec.CollapsedZero }.coerceAtLeast(1)
            val totalGap = gapPx * (activeCount - 1).coerceAtLeast(0)
            var fixedSum = 0
            for (i in 0 until count) {
                val spec = specs[i]
                val isFr = spec is TrackSizeSpec.FlexFr || (spec is TrackSizeSpec.MinMax && spec.maxSpec is TrackSizeSpec.FlexFr)
                if (!isFr) fixedSum += sizes[i]
            }
            val freeForFr = (availPx - fixedSum - totalGap).coerceAtLeast(0)
            for (i in 0 until count) {
                val spec = specs[i]
                val frVal = when {
                    spec is TrackSizeSpec.FlexFr -> spec.fr
                    spec is TrackSizeSpec.MinMax && spec.maxSpec is TrackSizeSpec.FlexFr -> spec.maxSpec.fr
                    else -> null
                }
                if (frVal != null) {
                    val share = ((freeForFr * (frVal / totalFr)).roundToInt())
                    val minFloor = if (spec is TrackSizeSpec.MinMax) resolveNonFlexSize(spec.minSpec, i) else 0
                    sizes[i] = max(share, minFloor)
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
            return LinePlacement(null, sLine.count.coerceAtLeast(1))
        }

        val start0 = sLine?.let(::resolveIndex)
        val span = when (eLine) {
            null -> 1
            is CssGridLine.Span -> eLine.count.coerceAtLeast(1)
            else -> {
                val end0 = resolveIndex(eLine)
                if (start0 != null && end0 != null) (end0 - start0).coerceAtLeast(1) else 1
            }
        }
        return LinePlacement(start0, span)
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
                                    is TrackSizeSpec.MinMax -> if (spec.minSpec is TrackSizeSpec.FixedPx) spec.minSpec.px.roundToInt() else 60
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
