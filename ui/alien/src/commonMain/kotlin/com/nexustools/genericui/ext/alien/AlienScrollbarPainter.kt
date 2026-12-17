package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer2DContext
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.style.color.RgbaColor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Renders and hit-tests themed vertical and horizontal scrollbars for Alien containers whose
 * effective overflow axes resolve to [OverflowBehavior.AUTO] or [OverflowBehavior.SCROLL].
 *
 * Supports dynamic visibility (`AUTO` shows only while content exceeds the viewport; `SCROLL`
 * always shows tracks), rounded thumbs matching the container theme, hover/drag visual states,
 * reserved scrollbar gutters, thumb dragging, and track page clicks.
 */
class AlienScrollbarPainter {

    enum class Axis {
        VERTICAL,
        HORIZONTAL
    }

    enum class HitPart {
        TRACK_BEFORE,
        THUMB,
        TRACK_AFTER
    }

    data class BarMetrics(
        val axis: Axis,
        val trackRect: Rect,
        val thumbRect: Rect,
        val viewportExtent: Int,
        val scrollExtent: Int,
        val maxScroll: Int,
        val canScroll: Boolean
    )

    data class LayoutMetrics(
        val showVertical: Boolean,
        val showHorizontal: Boolean,
        val gutterRightPx: Int,
        val gutterBottomPx: Int,
        val verticalBar: BarMetrics?,
        val horizontalBar: BarMetrics?
    )

    data class HitResult(
        val node: AlienWidgetNode,
        val axis: Axis,
        val part: HitPart,
        val metrics: BarMetrics
    )

    fun computeMetrics(
        node: AlienWidgetNode,
        style: AlienResolvedVisualStyle,
        thicknessPx: Int = DEFAULT_THICKNESS_PX,
        reserveGutter: Boolean = true
    ): LayoutMetrics = computeMetrics(
        bounds = node.bounds,
        style = style,
        scrollWidth = node.scrollWidth,
        scrollHeight = node.scrollHeight,
        scrollOffsetX = node.scrollOffsetX,
        scrollOffsetY = node.scrollOffsetY,
        thicknessPx = thicknessPx,
        reserveGutter = reserveGutter,
        scrollContentInsets = node.scrollContentInsets
    )

    fun computeMetrics(
        bounds: Rect,
        style: AlienResolvedVisualStyle,
        scrollWidth: Int,
        scrollHeight: Int,
        scrollOffsetX: Int,
        scrollOffsetY: Int,
        thicknessPx: Int = DEFAULT_THICKNESS_PX,
        reserveGutter: Boolean = true,
        scrollContentInsets: EdgeInsets = EdgeInsets.ZERO
    ): LayoutMetrics {
        if (bounds.width <= 0 || bounds.height <= 0) {
            return EMPTY_METRICS
        }

        val bL = style.borderLeftWidthPx.roundToInt().coerceAtLeast(0)
        val bT = style.borderTopWidthPx.roundToInt().coerceAtLeast(0)
        val bR = style.borderRightWidthPx.roundToInt().coerceAtLeast(0)
        val bB = style.borderBottomWidthPx.roundToInt().coerceAtLeast(0)

        val insetL = scrollContentInsets.left.coerceAtLeast(0)
        val insetT = scrollContentInsets.top.coerceAtLeast(0)
        val insetR = scrollContentInsets.right.coerceAtLeast(0)
        val insetB = scrollContentInsets.bottom.coerceAtLeast(0)

        val innerX = bounds.x + bL + insetL
        val innerY = bounds.y + bT + insetT
        val innerW = (bounds.width - bL - bR - insetL - insetR).coerceAtLeast(0)
        val innerH = (bounds.height - bT - bB - insetT - insetB).coerceAtLeast(0)

        val effThickness = thicknessPx.coerceIn(4, 24)
        val canFitV = innerW > effThickness * 2 && innerH >= effThickness
        val canFitH = innerH > effThickness * 2 && innerW >= effThickness

        val allowV = style.overflowY == OverflowBehavior.AUTO || style.overflowY == OverflowBehavior.SCROLL
        val allowH = style.overflowX == OverflowBehavior.AUTO || style.overflowX == OverflowBehavior.SCROLL

        var showV = canFitV && (
            style.overflowY == OverflowBehavior.SCROLL ||
                (style.overflowY == OverflowBehavior.AUTO && scrollHeight > innerH)
            )
        var showH = canFitH && (
            style.overflowX == OverflowBehavior.SCROLL ||
                (style.overflowX == OverflowBehavior.AUTO &&
                    scrollWidth > (innerW - if (showV && reserveGutter) effThickness else 0))
            )
        if (!showV && canFitV && allowV && style.overflowY == OverflowBehavior.AUTO && showH) {
            val reducedH = (innerH - if (reserveGutter) effThickness else 0).coerceAtLeast(0)
            if (scrollHeight > reducedH) {
                showV = true
            }
        }

        val gutterR = if (reserveGutter && showV) effThickness else 0
        val gutterB = if (reserveGutter && showH) effThickness else 0

        val viewportW = (innerW - gutterR).coerceAtLeast(1)
        val viewportH = (innerH - gutterB).coerceAtLeast(1)

        val vBar = if (showV) {
            val trackH = (innerH - if (showH) effThickness else 0).coerceAtLeast(1)
            val trackRect = Rect(
                x = innerX + innerW - effThickness,
                y = innerY,
                width = effThickness,
                height = trackH
            )
            buildBarMetrics(
                axis = Axis.VERTICAL,
                trackRect = trackRect,
                viewportExtent = viewportH,
                scrollExtent = max(scrollHeight, viewportH),
                scrollOffset = scrollOffsetY,
                vertical = true
            )
        } else {
            null
        }

        val hBar = if (showH) {
            val trackW = (innerW - if (showV) effThickness else 0).coerceAtLeast(1)
            val trackRect = Rect(
                x = innerX,
                y = innerY + innerH - effThickness,
                width = trackW,
                height = effThickness
            )
            buildBarMetrics(
                axis = Axis.HORIZONTAL,
                trackRect = trackRect,
                viewportExtent = viewportW,
                scrollExtent = max(scrollWidth, viewportW),
                scrollOffset = scrollOffsetX,
                vertical = false
            )
        } else {
            null
        }

        return LayoutMetrics(
            showVertical = showV,
            showHorizontal = showH,
            gutterRightPx = gutterR,
            gutterBottomPx = gutterB,
            verticalBar = vBar,
            horizontalBar = hBar
        )
    }

    private fun buildBarMetrics(
        axis: Axis,
        trackRect: Rect,
        viewportExtent: Int,
        scrollExtent: Int,
        scrollOffset: Int,
        vertical: Boolean
    ): BarMetrics {
        val maxScroll = (scrollExtent - viewportExtent).coerceAtLeast(0)
        val canScroll = maxScroll > 0
        val trackLen = (if (vertical) trackRect.height else trackRect.width) - (TRACK_INSET_PX * 2)
        val safeTrackLen = max(1, trackLen)
        val thumbLen = if (!canScroll) {
            safeTrackLen
        } else {
            val ratio = (viewportExtent.toFloat() / scrollExtent.toFloat()).coerceIn(0.05f, 1f)
            max(MIN_THUMB_PX, safeTrackLen * ratio).roundToInt().coerceAtMost(safeTrackLen)
        }
        val travel = (safeTrackLen - thumbLen).coerceAtLeast(0)
        val progress = if (maxScroll > 0) (scrollOffset.toFloat() / maxScroll.toFloat()).coerceIn(0f, 1f) else 0f
        val offsetInTrack = TRACK_INSET_PX + (travel * progress).roundToInt()
        val thumbBreadth = ((if (vertical) trackRect.width else trackRect.height) - (TRACK_INSET_PX * 2)).coerceAtLeast(2)

        val thumbRect = if (vertical) {
            Rect(
                x = trackRect.x + TRACK_INSET_PX,
                y = trackRect.y + offsetInTrack,
                width = thumbBreadth,
                height = thumbLen
            )
        } else {
            Rect(
                x = trackRect.x + offsetInTrack,
                y = trackRect.y + TRACK_INSET_PX,
                width = thumbLen,
                height = thumbBreadth
            )
        }

        return BarMetrics(
            axis = axis,
            trackRect = trackRect,
            thumbRect = thumbRect,
            viewportExtent = viewportExtent,
            scrollExtent = scrollExtent,
            maxScroll = maxScroll,
            canScroll = canScroll
        )
    }

    fun paintScrollbars(
        ctx: ImageBuffer2DContext,
        node: AlienWidgetNode,
        style: AlienResolvedVisualStyle,
        thicknessPx: Int = DEFAULT_THICKNESS_PX
    ) {
        val metrics = computeMetrics(node, style, thicknessPx)
        val vBar = metrics.verticalBar
        val hBar = metrics.horizontalBar
        if (vBar == null && hBar == null) return

        val trackColor = if (style.darkTheme) {
            RgbaColor(255, 255, 255, 18)
        } else {
            RgbaColor(0, 0, 0, 14)
        }
        val trackBorderColor = if (style.darkTheme) {
            RgbaColor(255, 255, 255, 24)
        } else {
            RgbaColor(0, 0, 0, 22)
        }

        ctx.save()
        val radii = AlienBootstrapPainter.resolveCornerRadii(
            node.bounds.width.toFloat(),
            node.bounds.height.toFloat(),
            style
        )
        ctx.beginPath()
        if (radii.any { it > 0.5f }) {
            ctx.roundRect(
                node.bounds.x.toFloat(),
                node.bounds.y.toFloat(),
                node.bounds.width.toFloat(),
                node.bounds.height.toFloat(),
                radii[0], radii[1], radii[2], radii[3]
            )
        } else {
            ctx.rect(
                node.bounds.x.toFloat(),
                node.bounds.y.toFloat(),
                node.bounds.width.toFloat(),
                node.bounds.height.toFloat()
            )
        }
        ctx.clip()

        if (vBar != null) {
            paintAxisBar(
                ctx = ctx,
                bar = vBar,
                style = style,
                trackColor = trackColor,
                trackBorderColor = trackBorderColor,
                hovered = node.hoveredScrollbarAxis == Axis.VERTICAL,
                dragging = node.activeScrollbarDragAxis == Axis.VERTICAL
            )
        }
        if (hBar != null) {
            paintAxisBar(
                ctx = ctx,
                bar = hBar,
                style = style,
                trackColor = trackColor,
                trackBorderColor = trackBorderColor,
                hovered = node.hoveredScrollbarAxis == Axis.HORIZONTAL,
                dragging = node.activeScrollbarDragAxis == Axis.HORIZONTAL
            )
        }
        if (vBar != null && hBar != null) {
            ctx.setFillColor(trackColor)
            ctx.fillRect(
                vBar.trackRect.x.toFloat(),
                hBar.trackRect.y.toFloat(),
                vBar.trackRect.width.toFloat(),
                hBar.trackRect.height.toFloat()
            )
        }
        ctx.restore()
    }

    private fun paintAxisBar(
        ctx: ImageBuffer2DContext,
        bar: BarMetrics,
        style: AlienResolvedVisualStyle,
        trackColor: RgbaColor,
        trackBorderColor: RgbaColor,
        hovered: Boolean,
        dragging: Boolean
    ) {
        val tr = bar.trackRect
        ctx.setFillColor(trackColor)
        ctx.fillRect(tr.x.toFloat(), tr.y.toFloat(), tr.width.toFloat(), tr.height.toFloat())
        ctx.setFillColor(trackBorderColor)
        if (bar.axis == Axis.VERTICAL) {
            ctx.fillRect(tr.x.toFloat(), tr.y.toFloat(), 1f, tr.height.toFloat())
        } else {
            ctx.fillRect(tr.x.toFloat(), tr.y.toFloat(), tr.width.toFloat(), 1f)
        }

        val thumbAlpha = when {
            !bar.canScroll -> if (style.darkTheme) 56 else 44
            dragging -> 185
            hovered -> 148
            else -> if (style.darkTheme) 110 else 96
        }
        val thumbColor = if (style.darkTheme) {
            RgbaColor(222, 226, 230, thumbAlpha)
        } else {
            RgbaColor(73, 80, 87, thumbAlpha)
        }
        val th = bar.thumbRect
        val radius = (min(th.width, th.height) * 0.5f).coerceAtLeast(1.5f)
        ctx.setFillColor(thumbColor)
        AlienBootstrapPainter.fillRoundedRect(
            ctx,
            th.x.toFloat(),
            th.y.toFloat(),
            th.width.toFloat(),
            th.height.toFloat(),
            radius
        )
    }

    fun hitTest(
        node: AlienWidgetNode,
        style: AlienResolvedVisualStyle,
        localX: Float,
        localY: Float,
        thicknessPx: Int = DEFAULT_THICKNESS_PX
    ): HitResult? {
        val metrics = computeMetrics(node, style, thicknessPx)
        val px = localX.toInt()
        val py = localY.toInt()
        metrics.verticalBar?.let { bar ->
            if (bar.trackRect.contains(px, py)) {
                val part = when {
                    py < bar.thumbRect.y -> HitPart.TRACK_BEFORE
                    py >= bar.thumbRect.bottom -> HitPart.TRACK_AFTER
                    else -> HitPart.THUMB
                }
                return HitResult(node, Axis.VERTICAL, part, bar)
            }
        }
        metrics.horizontalBar?.let { bar ->
            if (bar.trackRect.contains(px, py)) {
                val part = when {
                    px < bar.thumbRect.x -> HitPart.TRACK_BEFORE
                    px >= bar.thumbRect.right -> HitPart.TRACK_AFTER
                    else -> HitPart.THUMB
                }
                return HitResult(node, Axis.HORIZONTAL, part, bar)
            }
        }
        return null
    }

    fun computeDragScrollOffset(
        bar: BarMetrics,
        startScrollOffset: Int,
        pointerDeltaPx: Float
    ): Int {
        if (!bar.canScroll || bar.maxScroll <= 0) return 0
        val trackLen = if (bar.axis == Axis.VERTICAL) bar.trackRect.height else bar.trackRect.width
        val thumbLen = if (bar.axis == Axis.VERTICAL) bar.thumbRect.height else bar.thumbRect.width
        val travel = (trackLen - (TRACK_INSET_PX * 2) - thumbLen).coerceAtLeast(1)
        val scrollDelta = ((pointerDeltaPx / travel.toFloat()) * bar.maxScroll.toFloat()).roundToInt()
        return (startScrollOffset + scrollDelta).coerceIn(0, bar.maxScroll)
    }

    fun computeTrackClickScrollOffset(
        bar: BarMetrics,
        part: HitPart,
        currentScrollOffset: Int
    ): Int {
        if (!bar.canScroll || bar.maxScroll <= 0) return currentScrollOffset
        val pageStep = max(24, (bar.viewportExtent * 0.85f).roundToInt())
        return when (part) {
            HitPart.TRACK_BEFORE -> (currentScrollOffset - pageStep).coerceIn(0, bar.maxScroll)
            HitPart.TRACK_AFTER -> (currentScrollOffset + pageStep).coerceIn(0, bar.maxScroll)
            HitPart.THUMB -> currentScrollOffset
        }
    }

    companion object {
        const val DEFAULT_THICKNESS_PX: Int = 10
        private const val TRACK_INSET_PX: Int = 2
        private const val MIN_THUMB_PX: Float = 20f

        private val EMPTY_METRICS = LayoutMetrics(
            showVertical = false,
            showHorizontal = false,
            gutterRightPx = 0,
            gutterBottomPx = 0,
            verticalBar = null,
            horizontalBar = null
        )

        val shared: AlienScrollbarPainter = AlienScrollbarPainter()
    }
}
