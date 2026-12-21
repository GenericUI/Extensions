package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.AlignSelf
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.css.CssBoxSizing
import com.nexustools.genericui.enums.css.CssVerticalAlign
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssLength
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Two-pass layout engine (`measure` and `arrange`) for [AlienWidgetNode] trees inside an [AlienRenderSession].
 *
 * Supports:
 * - Standard Bootstrap 5.3 block, inline-block, flex (`d-flex`, `flex-row`, `flex-column`, `flex: 1`,
 *   `justify-content-*`, `align-items-*`, `gap-*`), `display: table` / `table-cell`, `float: left` / `right`,
 *   and responsive 12-column grid (`row` + `col-*` / `col-sm-*` / `col-md-*` / `col-lg-*` / `col-xl-*` / `col-xxl-*`) layouts.
 * - Cross-axis shrink-to-siblings (`data-stack-shrink-cross="true"` / `StackConstraint.shrinkCrossAxis`).
 * - Percentage (`100%`, `80%`, `50%`), `px`, `em`, `rem`, `calc(...)`, `max-width`, `max-height`,
 *   `min-width`, `min-height`, `aspect-ratio` (`928 / 270`, `420 / 289`), and `margin: ... auto` centering.
 * - `position: relative` (`left` / `top` / `right` / `bottom` offsets) and `position: absolute` / `fixed` with
 *   `%` and `px` offsets (`left: 50%; top: 50%`) and `transform: translate(-50%, -50%)`.
 * - Automatic bounds synchronization for [AlienWidgetNode.wrappedUnderlayNativeImpl] (`UnalienContainer` and
 *   extension surfaces attached below the `Canvas2D`).
 */
class AlienLayoutEngine {

    private var currentViewportWidthPx: Int = 1280
    private var currentViewportHeightPx: Int = 720
    private var currentRootFontSizePx: Float = 16f

    companion object {
        private val BOOTSTRAP_COL_BREAKPOINTS: List<Pair<String, Int>> = listOf(
            "" to 0,
            "sm-" to 576,
            "md-" to 768,
            "lg-" to 992,
            "xl-" to 1200,
            "xxl-" to 1400
        )

        private val REPLACED_TAGS: Set<String> = setOf(
            "svg", "img", "canvas", "video", "audio", "iframe", "object", "embed"
        )

        internal fun isReplacedElement(node: AlienWidgetNode): Boolean =
            node.tagName.trim().lowercase() in REPLACED_TAGS

        internal fun hasIntrinsicReplacedSize(node: AlienWidgetNode): Boolean =
            isReplacedElement(node) && (
                (node.intrinsicWidth > 0f && node.intrinsicHeight > 0f) ||
                    (node.preferredSize != null && node.preferredSize!!.width > 0 && node.preferredSize!!.height > 0)
                )

        fun layoutTree(
            root: AlienWidgetNode,
            viewportWidth: Float,
            viewportHeight: Float,
            updateTracker: AlienUpdateRegionTracker? = null
        ) {
            AlienLayoutEngine().performLayout(
                root = root,
                viewportWidth = viewportWidth.roundToInt(),
                viewportHeight = viewportHeight.roundToInt(),
                updateTracker = updateTracker
            )
        }
    }

    /**
     * Performs a complete measure + arrange pass rooted at [root] for `(viewportWidth, viewportHeight)`.
     */
    fun performLayout(
        root: AlienWidgetNode,
        viewportWidth: Int,
        viewportHeight: Int,
        updateTracker: AlienUpdateRegionTracker? = null
    ) {
        val safeW = viewportWidth.coerceAtLeast(1)
        val safeH = viewportHeight.coerceAtLeast(1)
        currentViewportWidthPx = safeW
        currentViewportHeightPx = safeH
        val session = root.session
        val startedPass = session != null && session.activeStylePassId < 0L
        if (startedPass) session!!.beginStylePass()
        try {
            val htmlNode = root.children.firstOrNull { it.tagName.equals("html", ignoreCase = true) } ?: root
            currentRootFontSizePx = htmlNode.resolveVisualStyle().fontSizePx.takeIf { it > 0f } ?: 16f
            measureNode(root, safeW, safeH)
            arrangeNode(root, Rect(0, 0, safeW, safeH), updateTracker)
        } finally {
            if (startedPass) session!!.endStylePass()
        }
    }

    private fun isPercentageDimension(rawCss: String?): Boolean =
        rawCss != null && '%' in rawCss

    /**
     * Pass 1: Measures the intrinsic/preferred size of [node] given `(availableWidth, availableHeight)`.
     */
    fun measureNode(
        node: AlienWidgetNode,
        availableWidth: Int,
        availableHeight: Int,
        hasDefiniteParentHeight: Boolean = true,
        hasDefiniteParentWidth: Boolean = true,
        shrinkToFitWidth: Boolean = false
    ): Size {
        val style = node.resolveVisualStyle()
        if (!isNodeRendered(node, style)) {
            node.measuredSize = Size(0, 0)
            return node.measuredSize
        }

        val isShrinkCross = isShrinkCrossAxisChild(node)
        val parentIsHorizontal = node.parent?.let { isHorizontalContainer(it) } == true

        val effectiveWidthCss = style.widthCss?.takeUnless {
            (isShrinkCross && !parentIsHorizontal && (it.trim() == "0" || it.trim() == "0px")) ||
                (!hasDefiniteParentWidth && isPercentageDimension(it))
        }
        val effectiveHeightCss = style.heightCss?.takeUnless {
            (isShrinkCross && parentIsHorizontal && (it.trim() == "0" || it.trim() == "0px")) ||
                (!hasDefiniteParentHeight && isPercentageDimension(it))
        }
        val effectiveMinWidthCss = style.minWidthCss?.takeUnless {
            (isShrinkCross && !parentIsHorizontal && it.trim() == "100%") ||
                (!hasDefiniteParentWidth && isPercentageDimension(it))
        }
        val effectiveMinHeightCss = style.minHeightCss?.takeUnless {
            (isShrinkCross && parentIsHorizontal && it.trim() == "100%") ||
                (!hasDefiniteParentHeight && isPercentageDimension(it))
        }
        val effectiveMaxWidthCss = style.maxWidthCss?.takeUnless {
            (isShrinkCross && !parentIsHorizontal && it.trim() == "100%") ||
                (!hasDefiniteParentWidth && isPercentageDimension(it))
        }
        val effectiveMaxHeightCss = style.maxHeightCss?.takeUnless {
            (isShrinkCross && parentIsHorizontal && it.trim() == "100%") ||
                (!hasDefiniteParentHeight && isPercentageDimension(it))
        }

        val resolvedPad = style.resolvePadding(availableWidth)
        val padBorderH = resolvedPad.left + resolvedPad.right +
            style.borderLeftWidthPx.roundToInt() + style.borderRightWidthPx.roundToInt()
        val padBorderV = resolvedPad.top + resolvedPad.bottom +
            style.borderTopWidthPx.roundToInt() + style.borderBottomWidthPx.roundToInt()
        val isContentBox = style.boxSizing == CssBoxSizing.CONTENT_BOX

        fun outerDimFromCss(rawCss: String?, availPx: Int, padBorderPx: Int): Int? {
            val rawPx = resolveCssDimensionPx(rawCss, availPx, style.fontSizePx) ?: return null
            return if (isContentBox) rawPx + padBorderPx else rawPx
        }

        val explicitPref = node.preferredSize
        val prefIsContentBox = isContentBox && isReplacedElement(node)
        val cssW = outerDimFromCss(effectiveWidthCss, availableWidth, padBorderH)
            ?: explicitPref?.width?.takeIf { it > 0 }?.let { if (prefIsContentBox) it + padBorderH else it }
        val cssH = outerDimFromCss(effectiveHeightCss, availableHeight, padBorderV)
            ?: explicitPref?.height?.takeIf { it > 0 }?.let { if (prefIsContentBox) it + padBorderV else it }
        val minW = outerDimFromCss(effectiveMinWidthCss, availableWidth, padBorderH) ?: 0
        val minH = outerDimFromCss(effectiveMinHeightCss, availableHeight, padBorderV) ?: 0
        val maxW = outerDimFromCss(effectiveMaxWidthCss, availableWidth, padBorderH)
        val maxH = outerDimFromCss(effectiveMaxHeightCss, availableHeight, padBorderV)

        // Effective available space for children
        val shrinkChildWidth = shrinkToFitWidth && cssW == null
        var containerTargetW = when {
            cssW != null -> cssW
            shrinkChildWidth -> 0
            availableWidth > 0 -> availableWidth
            else -> maxW ?: availableWidth
        }
        if (!shrinkChildWidth && maxW != null) containerTargetW = min(containerTargetW, maxW)
        var containerTargetH = cssH ?: maxH ?: availableHeight
        if (maxH != null) containerTargetH = min(containerTargetH, maxH)
        if (style.aspectRatio != null && style.aspectRatio > 0f) {
            if (cssH == null && containerTargetW > 0) {
                val aspectH = (containerTargetW / style.aspectRatio).roundToInt()
                containerTargetH = if (maxH != null) min(aspectH, maxH) else aspectH
            } else if (cssW == null && containerTargetH > 0) {
                val aspectW = (containerTargetH * style.aspectRatio).roundToInt()
                containerTargetW = if (maxW != null) min(aspectW, maxW) else aspectW
            }
        }

        val sci = node.scrollContentInsets
        val insetH = sci.left.coerceAtLeast(0) + sci.right.coerceAtLeast(0)
        val insetV = sci.top.coerceAtLeast(0) + sci.bottom.coerceAtLeast(0)
        val innerAvailW = (containerTargetW - padBorderH - insetH).coerceAtLeast(0)
        val innerAvailH = (containerTargetH - padBorderV - insetV).coerceAtLeast(0)
        val childHasDefiniteHeight = (cssH != null && cssH > 0) ||
            (style.aspectRatio != null && style.aspectRatio > 0f && containerTargetW > 0) ||
            node.layoutKind.isRootOrPage ||
            (node.tagName.equals("html", ignoreCase = true) && hasDefiniteParentHeight && effectiveHeightCss != null)
        val childHasDefiniteWidth = !shrinkChildWidth && (hasDefiniteParentWidth || (cssW != null && cssW > 0))

        val isRow = isBootstrapGridRow(node)
        val viewportW = resolveViewportWidth(node)
        val isW3cFlex = !isRow && AlienFlexLayoutSolver.isFlexContainer(style, node)
        val isFlexRow = isW3cFlex &&
            (style.flexDirection == FlexDirection.ROW || style.flexDirection == FlexDirection.ROW_REVERSE)
        val isVerticalBlockContainer = !isRow &&
            !isHorizontalContainer(node, style) &&
            !AlienGridLayoutSolver.isGridContainer(style, node) &&
            !AlienTableLayoutSolver.isFullHtmlTable(style, node) &&
            !isW3cFlex

        for (child in node.children) {
            val childStyle = child.resolveVisualStyle()
            if (isNodeRendered(child, childStyle)) {
                val isPositioned = childStyle.position == "absolute" || childStyle.position == "fixed"
                val trimmedWidthCss = childStyle.widthCss?.trim()?.lowercase()
                val hasExplicitWidth = trimmedWidthCss != null &&
                    trimmedWidthCss != "auto" &&
                    trimmedWidthCss != "fit-content" &&
                    trimmedWidthCss != "max-content" &&
                    trimmedWidthCss != "min-content" &&
                    !(!childHasDefiniteWidth && isPercentageDimension(trimmedWidthCss))
                val rawBasis = childStyle.flexBasisCss?.trim()?.lowercase()
                val explicitBasisPx = if (isFlexRow && !isPositioned &&
                    rawBasis != null && rawBasis != "auto" && rawBasis != "content"
                ) {
                    resolveCssDimensionPx(rawBasis, innerAvailW, childStyle.fontSizePx)
                } else {
                    null
                }
                val hasPositiveExplicitBasis = explicitBasisPx != null && explicitBasisPx > 0
                val isInlineAtomicShrink = childStyle.display == "inline-flex" ||
                    childStyle.display == "inline-grid" ||
                    "d-inline-flex" in child.styleSnapshot.customClasses ||
                    "d-inline-grid" in child.styleSnapshot.customClasses
                val hasExplicitPrefW = child.preferredSize?.width?.let { it > 0 } == true
                val childShrinkToFit = !isPositioned && !hasExplicitWidth && !hasExplicitPrefW &&
                    ((isFlexRow && !hasPositiveExplicitBasis) || (!isFlexRow && isInlineAtomicShrink) || !childHasDefiniteWidth)

                val childAvailW = when {
                    isFlexRow && !isPositioned && !hasExplicitWidth && hasPositiveExplicitBasis ->
                        explicitBasisPx!!
                    isRow && innerAvailW > 0 -> {
                        val colSpan = resolveBootstrapColSpan(child, viewportW)
                        if (colSpan != null) ((innerAvailW * colSpan) / 12f).toInt().coerceAtLeast(1) else innerAvailW
                    }
                    (isVerticalBlockContainer || (isW3cFlex && !isFlexRow)) &&
                        !isInlineFlowChild(child, childStyle) &&
                        !isPositioned &&
                        !childShrinkToFit &&
                        shouldStretchHorizontally(child, childStyle) -> {
                        val cMar = childStyle.resolveMargin(innerAvailW)
                        (innerAvailW - cMar.left - cMar.right).coerceAtLeast(0)
                    }
                    else -> innerAvailW
                }
                measureNode(
                    node = child,
                    availableWidth = childAvailW,
                    availableHeight = innerAvailH,
                    hasDefiniteParentHeight = childHasDefiniteHeight,
                    hasDefiniteParentWidth = childHasDefiniteWidth,
                    shrinkToFitWidth = childShrinkToFit
                )
            } else {
                child.measuredSize = Size(0, 0)
            }
        }

        val isInlineGrid = style.display == "inline-grid" ||
            "d-inline-grid" in node.styleSnapshot.customClasses
        val gridIndefiniteWidth = (shrinkToFitWidth || !hasDefiniteParentWidth || isInlineGrid) && cssW == null
        val customMeasureFn = node.customMeasure
        val rawMeasured = if (customMeasureFn != null) {
            customMeasureFn(innerAvailW, innerAvailH, style)
        } else {
            defaultMeasureContainerOrLeaf(
                node = node,
                innerAvailW = innerAvailW,
                innerAvailH = innerAvailH,
                style = style,
                hasDefiniteHeight = childHasDefiniteHeight,
                gridIndefiniteWidth = gridIndefiniteWidth,
                resolvedPadding = resolvedPad
            )
        }

        val intrinsicAspectRatio = if (customMeasureFn == null &&
            isReplacedElement(node) &&
            node.intrinsicWidth > 0f &&
            node.intrinsicHeight > 0f
        ) {
            node.intrinsicWidth / node.intrinsicHeight
        } else {
            null
        }
        val effectiveAspectRatio = style.aspectRatio?.takeIf { it > 0f } ?: intrinsicAspectRatio

        var finalW = when {
            cssW != null && cssW >= 0 -> cssW
            cssH != null && cssH > 0 && effectiveAspectRatio != null && effectiveAspectRatio > 0f && customMeasureFn == null ->
                (cssH * effectiveAspectRatio).roundToInt().coerceAtLeast(1)
            node.isUnderlayExtensionSlot -> {
                val nativeBounds = node.wrappedUnderlayNativeImpl?.getBounds()
                if (nativeBounds != null && nativeBounds.width > 0) nativeBounds.width else max(rawMeasured.width, 160)
            }
            else -> rawMeasured.width + insetH
        }
        finalW = finalW.coerceAtLeast(minW)
        if (maxW != null) finalW = finalW.coerceAtMost(maxW)

        val applyRatioForHeight = style.aspectRatio != null ||
            (intrinsicAspectRatio != null && ((cssW != null && cssW > 0) || (maxW != null && finalW == maxW)))
        var finalH = when {
            cssH != null && cssH >= 0 -> cssH
            applyRatioForHeight && effectiveAspectRatio != null && effectiveAspectRatio > 0f && finalW > 0 ->
                (finalW / effectiveAspectRatio).roundToInt()
            node.isUnderlayExtensionSlot -> {
                val nativeBounds = node.wrappedUnderlayNativeImpl?.getBounds()
                if (nativeBounds != null && nativeBounds.height > 0) nativeBounds.height else max(rawMeasured.height, 120)
            }
            else -> rawMeasured.height + insetV
        }
        if (shrinkChildWidth && maxW != null && rawMeasured.width > maxW && cssH == null && finalW > 0) {
            val wrapped = measureNode(
                node = node,
                availableWidth = finalW,
                availableHeight = availableHeight,
                hasDefiniteParentHeight = hasDefiniteParentHeight,
                hasDefiniteParentWidth = true,
                shrinkToFitWidth = false
            )
            finalH = wrapped.height
        }
        finalH = finalH.coerceAtLeast(minH)
        if (maxH != null) finalH = finalH.coerceAtMost(maxH)

        // If aspect-ratio was constrained by maxH, adjust finalW to preserve aspect ratio when width wasn't fixed in px
        if (effectiveAspectRatio != null && effectiveAspectRatio > 0f && maxH != null && finalH == maxH &&
            (effectiveWidthCss == null || effectiveWidthCss.endsWith("%"))
        ) {
            val ratioW = (finalH * effectiveAspectRatio).roundToInt()
            finalW = if (maxW != null) min(ratioW, maxW) else ratioW
        }

        node.measuredSize = Size(finalW.coerceAtLeast(0), finalH.coerceAtLeast(0))
        return node.measuredSize
    }

    /**
     * Pass 2: Assigns final [Rect] bounds to [node] and recursively arranges its visible children.
     */
    fun arrangeNode(
        node: AlienWidgetNode,
        assignedBounds: Rect,
        updateTracker: AlienUpdateRegionTracker? = null
    ) {
        val style = node.resolveVisualStyle()
        if (!isNodeRendered(node, style)) {
            val oldBounds = node.bounds
            if (oldBounds.width > 0 || oldBounds.height > 0) {
                node.bounds = Rect(0, 0, 0, 0)
                updateTracker?.markBoundsTransitionDirty(oldBounds, node.bounds)
            }
            node.layoutDirty = false
            return
        }

        val effectiveBounds = when (style.position) {
            "relative" -> {
                val parentW = (node.parent?.contentBounds?.width ?: assignedBounds.width).coerceAtLeast(1)
                val parentH = (node.parent?.contentBounds?.height ?: assignedBounds.height).coerceAtLeast(1)
                val dx = resolveSignedCssDimensionPx(style.leftCss, parentW, style.fontSizePx)
                    ?: resolveSignedCssDimensionPx(style.rightCss, parentW, style.fontSizePx)?.let { -it }
                    ?: 0
                val dy = resolveSignedCssDimensionPx(style.topCss, parentH, style.fontSizePx)
                    ?: resolveSignedCssDimensionPx(style.bottomCss, parentH, style.fontSizePx)?.let { -it }
                    ?: 0
                if (dx != 0 || dy != 0) {
                    Rect(assignedBounds.x + dx, assignedBounds.y + dy, assignedBounds.width, assignedBounds.height)
                } else {
                    assignedBounds
                }
            }
            "sticky" -> resolveStickyBounds(node, style, assignedBounds)
            else -> assignedBounds
        }

        val oldBounds = node.bounds
        node.bounds = effectiveBounds
        node.layoutDirty = false

        if (oldBounds != effectiveBounds) {
            updateTracker?.markBoundsTransitionDirty(oldBounds, effectiveBounds)
        }

        // Synchronize underlay native widget bounds if this is an UnalienContainer or Extension slot
        val underlay = node.wrappedUnderlayNativeImpl
        if (underlay != null) {
            val uw = effectiveBounds.width.coerceAtLeast(1)
            val uh = effectiveBounds.height.coerceAtLeast(1)
            if (node.lastUnderlaySyncedW != uw || node.lastUnderlaySyncedH != uh) {
                node.lastUnderlaySyncedW = uw
                node.lastUnderlaySyncedH = uh
                underlay.applyComponentStyle(
                    ComponentStyle().apply {
                        width = CssLength.px(uw)
                        height = CssLength.px(uh)
                    }
                )
            }
        }

        val borderL = style.borderLeftWidthPx.roundToInt()
        val borderT = style.borderTopWidthPx.roundToInt()
        val borderR = style.borderRightWidthPx.roundToInt()
        val borderB = style.borderBottomWidthPx.roundToInt()

        val sci = node.scrollContentInsets
        val insetL = sci.left.coerceAtLeast(0)
        val insetT = sci.top.coerceAtLeast(0)
        val insetR = sci.right.coerceAtLeast(0)
        val insetB = sci.bottom.coerceAtLeast(0)

        if (node.children.isEmpty()) {
            val sbEmpty = AlienScrollbarPainter.shared.computeMetrics(
                bounds = effectiveBounds,
                style = style,
                scrollWidth = 0,
                scrollHeight = 0,
                scrollOffsetX = 0,
                scrollOffsetY = 0,
                scrollContentInsets = sci
            )
            val rawViewW = (effectiveBounds.width - borderL - borderR - insetL - insetR - sbEmpty.gutterRightPx).coerceAtLeast(0)
            val rawViewH = (effectiveBounds.height - borderT - borderB - insetT - insetB - sbEmpty.gutterBottomPx).coerceAtLeast(0)
            node.viewportContentWidth = rawViewW.coerceAtLeast(1)
            node.viewportContentHeight = rawViewH.coerceAtLeast(1)
            node.scrollWidth = rawViewW
            node.scrollHeight = rawViewH
            if (style.overflowX == OverflowBehavior.CLIP || style.overflowX == OverflowBehavior.VISIBLE) {
                node.scrollOffsetX = 0
            }
            if (style.overflowY == OverflowBehavior.CLIP || style.overflowY == OverflowBehavior.VISIBLE) {
                node.scrollOffsetY = 0
            }
            return
        }

        // Assign 1-based list item index to rendered `display: list-item` children
        var liNum = 0
        for (child in node.children) {
            if (!isNodeRendered(child)) {
                clearUnrenderedSubtreeBounds(child, updateTracker)
            } else if (child.resolveVisualStyle().display == "list-item") {
                liNum++
                child.listItemIndex = liNum
            }
        }

        val cbW = (node.parent?.contentBounds?.width ?: effectiveBounds.width).coerceAtLeast(0)
        val resolvedPad = style.resolvePadding(cbW)
        val initialSb = AlienScrollbarPainter.shared.computeMetrics(node, style)
        var curGutterR = initialSb.gutterRightPx
        var curGutterB = initialSb.gutterBottomPx
        arrangeFlowAndPositionedChildren(
            node = node,
            style = style,
            effectiveBounds = effectiveBounds,
            resolvedPadding = resolvedPad,
            borderL = borderL,
            borderT = borderT,
            borderR = borderR,
            borderB = borderB,
            gutterR = curGutterR,
            gutterB = curGutterB,
            updateTracker = updateTracker
        )
        updateScrollExtents(node, style, effectiveBounds, resolvedPad, borderL, borderT, borderR, borderB, curGutterR, curGutterB)

        // Converge AUTO scrollbar gutter reservations (at most 2 passes: e.g. V appearing can temporarily trigger H before content re-wraps)
        for (pass in 0 until 2) {
            val updatedSb = AlienScrollbarPainter.shared.computeMetrics(node, style)
            if (updatedSb.gutterRightPx == curGutterR && updatedSb.gutterBottomPx == curGutterB) break
            curGutterR = updatedSb.gutterRightPx
            curGutterB = updatedSb.gutterBottomPx
            arrangeFlowAndPositionedChildren(
                node = node,
                style = style,
                effectiveBounds = effectiveBounds,
                resolvedPadding = resolvedPad,
                borderL = borderL,
                borderT = borderT,
                borderR = borderR,
                borderB = borderB,
                gutterR = curGutterR,
                gutterB = curGutterB,
                updateTracker = updateTracker
            )
            updateScrollExtents(node, style, effectiveBounds, resolvedPad, borderL, borderT, borderR, borderB, curGutterR, curGutterB)
        }
    }

    private fun arrangeFlowAndPositionedChildren(
        node: AlienWidgetNode,
        style: AlienResolvedVisualStyle,
        effectiveBounds: Rect,
        resolvedPadding: EdgeInsets,
        borderL: Int,
        borderT: Int,
        borderR: Int,
        borderB: Int,
        gutterR: Int,
        gutterB: Int,
        updateTracker: AlienUpdateRegionTracker?
    ) {
        val sci = node.scrollContentInsets
        val insetL = sci.left.coerceAtLeast(0)
        val insetT = sci.top.coerceAtLeast(0)
        val insetR = sci.right.coerceAtLeast(0)
        val insetB = sci.bottom.coerceAtLeast(0)
        val contentX = effectiveBounds.x + resolvedPadding.left + borderL + insetL - node.scrollOffsetX
        val contentY = effectiveBounds.y + resolvedPadding.top + borderT + insetT - node.scrollOffsetY
        val contentW = (effectiveBounds.width - resolvedPadding.left - resolvedPadding.right - borderL - borderR - insetL - insetR - gutterR).coerceAtLeast(0)
        val contentH = (effectiveBounds.height - resolvedPadding.top - resolvedPadding.bottom - borderT - borderB - insetT - insetB - gutterB).coerceAtLeast(0)

        val visibleFlow = node.children.filter {
            isNodeRendered(it) && it.resolveVisualStyle().position.let { p -> p != "absolute" && p != "fixed" }
        }
        val positionedChildren = node.children.filter {
            isNodeRendered(it) && it.resolveVisualStyle().position.let { p -> p == "absolute" || p == "fixed" }
        }
        for (posChild in positionedChildren) {
            arrangePositionedChild(posChild, posChild.resolveVisualStyle(), effectiveBounds, contentX, contentY, updateTracker)
        }

        val rowGap = if (style.rowGapPx > 0f) style.rowGapPx.roundToInt() else resolveGapPx(node, false, style)
        val colGap = if (style.columnGapPx > 0f) style.columnGapPx.roundToInt() else resolveGapPx(node, true, style)

        when {
            AlienGridLayoutSolver.isGridContainer(style, node) -> {
                AlienGridLayoutSolver.arrangeGridContainer(
                    engine = this,
                    node = node,
                    style = style,
                    contentX = contentX,
                    contentY = contentY,
                    contentW = contentW,
                    contentH = contentH,
                    gapRow = rowGap,
                    gapCol = colGap,
                    flowChildren = visibleFlow,
                    updateTracker = updateTracker
                )
            }
            AlienTableLayoutSolver.isFullHtmlTable(style, node) -> {
                AlienTableLayoutSolver.arrangeTable(
                    engine = this,
                    node = node,
                    style = style,
                    contentX = contentX,
                    contentY = contentY,
                    contentW = contentW,
                    updateTracker = updateTracker
                )
            }
            isW3cFlexContainer(node, style, visibleFlow) -> {
                AlienFlexLayoutSolver.arrangeFlexContainer(
                    engine = this,
                    node = node,
                    style = style,
                    assignedBounds = effectiveBounds,
                    contentX = contentX,
                    contentY = contentY,
                    contentW = contentW,
                    contentH = contentH,
                    gapRow = rowGap,
                    gapCol = colGap,
                    flowChildren = visibleFlow,
                    updateTracker = updateTracker
                )
            }
            isHorizontalContainer(node, style) -> {
                val gapPx = resolveGapPx(node, true, style)
                arrangeHorizontal(node, style, contentX, contentY, contentW, contentH, gapPx, visibleFlow, updateTracker)
            }
            else -> {
                val gapPx = resolveGapPx(node, false, style)
                arrangeVertical(node, style, contentX, contentY, contentW, contentH, gapPx, visibleFlow, updateTracker)
            }
        }
    }

    private fun resolveStickyBounds(
        node: AlienWidgetNode,
        style: AlienResolvedVisualStyle,
        assignedBounds: Rect
    ): Rect {
        var scrollParent = node.parent
        while (scrollParent != null && scrollParent.parent != null) {
            val ps = scrollParent.resolveVisualStyle()
            if (ps.overflowY != OverflowBehavior.VISIBLE ||
                ps.overflowX != OverflowBehavior.VISIBLE ||
                scrollParent.scrollOffsetY != 0 ||
                scrollParent.scrollOffsetX != 0
            ) {
                break
            }
            scrollParent = scrollParent.parent
        }
        val rawAnchor = scrollParent ?: node.parent ?: return assignedBounds
        val anchorStyle = rawAnchor.resolveVisualStyle()
        val anchorSci = rawAnchor.scrollContentInsets
        val anchorPadL = anchorStyle.borderLeftWidthPx.roundToInt() + anchorStyle.padding.left + anchorSci.left.coerceAtLeast(0)
        val anchorPadT = anchorStyle.borderTopWidthPx.roundToInt() + anchorStyle.padding.top + anchorSci.top.coerceAtLeast(0)
        val anchorPadR = anchorStyle.borderRightWidthPx.roundToInt() + anchorStyle.padding.right + anchorSci.right.coerceAtLeast(0)
        val anchorPadB = anchorStyle.borderBottomWidthPx.roundToInt() + anchorStyle.padding.bottom + anchorSci.bottom.coerceAtLeast(0)
        val anchorBounds = Rect(
            rawAnchor.bounds.x + anchorPadL,
            rawAnchor.bounds.y + anchorPadT,
            (rawAnchor.bounds.width - anchorPadL - anchorPadR).coerceAtLeast(1),
            (rawAnchor.bounds.height - anchorPadT - anchorPadB).coerceAtLeast(1)
        )
        val topThreshold = resolveSignedCssDimensionPx(style.topCss, anchorBounds.height, style.fontSizePx)
        val bottomThreshold = resolveSignedCssDimensionPx(style.bottomCss, anchorBounds.height, style.fontSizePx)
        val leftThreshold = resolveSignedCssDimensionPx(style.leftCss, anchorBounds.width, style.fontSizePx)
        val rightThreshold = resolveSignedCssDimensionPx(style.rightCss, anchorBounds.width, style.fontSizePx)

        val parentNode = node.parent
        val pStyle = parentNode?.resolveVisualStyle()
        val parentBounds = if (parentNode != null && pStyle != null) {
            val parentSci = parentNode.scrollContentInsets
            val pbL = pStyle.borderLeftWidthPx.roundToInt() + pStyle.padding.left + parentSci.left.coerceAtLeast(0)
            val pbT = pStyle.borderTopWidthPx.roundToInt() + pStyle.padding.top + parentSci.top.coerceAtLeast(0)
            val pbR = pStyle.borderRightWidthPx.roundToInt() + pStyle.padding.right + parentSci.right.coerceAtLeast(0)
            val pbB = pStyle.borderBottomWidthPx.roundToInt() + pStyle.padding.bottom + parentSci.bottom.coerceAtLeast(0)
            Rect(
                parentNode.bounds.x + pbL,
                parentNode.bounds.y + pbT,
                (parentNode.bounds.width - pbL - pbR).coerceAtLeast(assignedBounds.width),
                (parentNode.bounds.height - pbT - pbB).coerceAtLeast(assignedBounds.height)
            )
        } else {
            anchorBounds
        }
        var stickyX = assignedBounds.x
        var stickyY = assignedBounds.y

        if (topThreshold != null) {
            val desiredMinY = anchorBounds.y + topThreshold
            val maxContainerY = (parentBounds.bottom - assignedBounds.height).coerceAtLeast(parentBounds.y)
            stickyY = stickyY.coerceAtLeast(min(desiredMinY, maxContainerY))
        } else if (bottomThreshold != null) {
            val desiredMaxY = anchorBounds.bottom - bottomThreshold - assignedBounds.height
            stickyY = stickyY.coerceAtMost(max(desiredMaxY, parentBounds.y))
        }

        if (leftThreshold != null) {
            val desiredMinX = anchorBounds.x + leftThreshold
            val maxContainerX = (parentBounds.right - assignedBounds.width).coerceAtLeast(parentBounds.x)
            stickyX = stickyX.coerceAtLeast(min(desiredMinX, maxContainerX))
        } else if (rightThreshold != null) {
            val desiredMaxX = anchorBounds.right - rightThreshold - assignedBounds.width
            stickyX = stickyX.coerceAtMost(max(desiredMaxX, parentBounds.x))
        }

        return Rect(stickyX, stickyY, assignedBounds.width, assignedBounds.height)
    }

    private fun updateScrollExtents(
        node: AlienWidgetNode,
        style: AlienResolvedVisualStyle,
        effectiveBounds: Rect,
        resolvedPadding: EdgeInsets,
        borderL: Int,
        borderT: Int,
        borderR: Int,
        borderB: Int,
        gutterR: Int,
        gutterB: Int
    ) {
        val sci = node.scrollContentInsets
        val insetL = sci.left.coerceAtLeast(0)
        val insetT = sci.top.coerceAtLeast(0)
        val insetR = sci.right.coerceAtLeast(0)
        val insetB = sci.bottom.coerceAtLeast(0)
        val fullViewW = (effectiveBounds.width - borderL - borderR - gutterR).coerceAtLeast(1)
        val fullViewH = (effectiveBounds.height - borderT - borderB - gutterB).coerceAtLeast(1)
        val viewW = (fullViewW - insetL - insetR).coerceAtLeast(1)
        val viewH = (fullViewH - insetT - insetB).coerceAtLeast(1)
        val contentW = (viewW - resolvedPadding.left - resolvedPadding.right).coerceAtLeast(0)
        node.viewportContentWidth = viewW
        node.viewportContentHeight = viewH

        var maxR = viewW
        var maxB = viewH
        val baseX = effectiveBounds.x + borderL + insetL - node.scrollOffsetX
        val baseY = effectiveBounds.y + borderT + insetT - node.scrollOffsetY
        val trailingPadR = if (style.overflowX != OverflowBehavior.VISIBLE) resolvedPadding.right else 0
        val trailingPadB = if (style.overflowY != OverflowBehavior.VISIBLE) resolvedPadding.bottom else 0
        for (child in node.children) {
            if (!isNodeRendered(child)) continue
            val cs = child.resolveVisualStyle()
            if (cs.position == "fixed") continue
            val isAbsolute = cs.position == "absolute"
            val cMar = if (isAbsolute) EdgeInsets.ZERO else cs.resolveMargin(contentW)
            val cBorderL = cs.borderLeftWidthPx.roundToInt()
            val cBorderT = cs.borderTopWidthPx.roundToInt()

            val childOwnRight = child.bounds.right
            val childOwnBottom = child.bounds.bottom
            val ownR = if (isAbsolute) {
                childOwnRight - baseX
            } else {
                (childOwnRight - baseX) + cMar.right + trailingPadR
            }
            val ownB = if (isAbsolute) {
                childOwnBottom - baseY
            } else {
                (childOwnBottom - baseY) + cMar.bottom + trailingPadB
            }
            val overflowRight = if (cs.overflowX == OverflowBehavior.VISIBLE) {
                child.bounds.x + cBorderL + child.scrollWidth
            } else {
                childOwnRight
            }
            val overflowBottom = if (cs.overflowY == OverflowBehavior.VISIBLE) {
                child.bounds.y + cBorderT + child.scrollHeight
            } else {
                childOwnBottom
            }
            val overflowR = overflowRight - baseX
            val overflowB = overflowBottom - baseY

            if (childOwnRight > baseX && ownR > maxR) maxR = ownR
            if (overflowRight > baseX && overflowR > maxR) maxR = overflowR
            if (childOwnBottom > baseY && ownB > maxB) maxB = ownB
            if (overflowBottom > baseY && overflowB > maxB) maxB = overflowB
        }
        node.scrollWidth = max(maxR, viewW)
        node.scrollHeight = max(maxB, viewH)
        val allowScrollX = style.overflowX == OverflowBehavior.AUTO ||
            style.overflowX == OverflowBehavior.SCROLL ||
            style.overflowX == OverflowBehavior.HIDDEN
        val allowScrollY = style.overflowY == OverflowBehavior.AUTO ||
            style.overflowY == OverflowBehavior.SCROLL ||
            style.overflowY == OverflowBehavior.HIDDEN
        val maxScrollX = if (allowScrollX) (node.scrollWidth - viewW).coerceAtLeast(0) else 0
        val maxScrollY = if (allowScrollY) (node.scrollHeight - viewH).coerceAtLeast(0) else 0
        if (node.scrollOffsetX > maxScrollX) node.scrollOffsetX = maxScrollX
        if (node.scrollOffsetY > maxScrollY) node.scrollOffsetY = maxScrollY
    }

    private fun isBootstrapGridRow(node: AlienWidgetNode): Boolean {
        if (node.session?.hasBootstrapStyleSheet == false) return false
        return node.layoutKind == AlienLayoutKind.GRID_ROW || "row" in node.styleSnapshot.customClasses
    }

    private fun isW3cFlexContainer(
        node: AlienWidgetNode,
        style: AlienResolvedVisualStyle,
        flowChildren: List<AlienWidgetNode>
    ): Boolean {
        if (!AlienFlexLayoutSolver.isFlexContainer(style, node)) return false
        if (isBootstrapGridRow(node) || node.layoutKind.disablesW3cFlexAutoDispatch) {
            return false
        }
        if (flowChildren.any { isShrinkCrossAxisChild(it) }) return false
        return true
    }

    private fun measureEmptyFlowContainerOrLeaf(
        node: AlienWidgetNode,
        innerAvailW: Int,
        innerAvailH: Int,
        style: AlienResolvedVisualStyle,
        resolvedPadding: EdgeInsets = style.padding
    ): Size {
        val intrinsicW = node.intrinsicWidth.roundToInt().coerceAtLeast(0)
        val isHr = node.layoutKind == AlienLayoutKind.HORIZONTAL_RULE
        val intrinsicH = max(node.intrinsicHeight.roundToInt(), if (isHr) 2 else 0).coerceAtLeast(0)
        val padBorderH = resolvedPadding.left + resolvedPadding.right +
            style.borderLeftWidthPx.roundToInt() + style.borderRightWidthPx.roundToInt()
        val padBorderV = resolvedPadding.top + resolvedPadding.bottom +
            style.borderTopWidthPx.roundToInt() + style.borderBottomWidthPx.roundToInt()
        val defaultW = padBorderH + if (node.layoutKind.isRootOrPage) innerAvailW else intrinsicW
        val defaultH = padBorderV + if (node.layoutKind.isRootOrPage) innerAvailH else intrinsicH
        return Size(defaultW, defaultH)
    }

    private fun defaultMeasureContainerOrLeaf(
        node: AlienWidgetNode,
        innerAvailW: Int,
        innerAvailH: Int,
        style: AlienResolvedVisualStyle,
        hasDefiniteHeight: Boolean = true,
        gridIndefiniteWidth: Boolean = false,
        resolvedPadding: EdgeInsets = style.padding
    ): Size {
        val visibleChildren = node.children.filter { isNodeRendered(it) }
        if (visibleChildren.isEmpty()) {
            return measureEmptyFlowContainerOrLeaf(node, innerAvailW, innerAvailH, style, resolvedPadding)
        }

        val isHorizontal = isHorizontalContainer(node, style)
        val gapPx = resolveGapPx(node, isHorizontal, style)
        var accumW = 0
        var accumH = 0

        // Separate positioned children from flow children during intrinsic measurement
        val flowChildren = visibleChildren.filter {
            val p = it.resolveVisualStyle().position
            p != "absolute" && p != "fixed"
        }

        if (flowChildren.isEmpty()) {
            // CSS 2.1 §10.6.3: Out-of-flow (position: absolute / fixed) children do not contribute
            // to auto width/height; only viewport-filling root/page containers expand to innerAvail.
            return measureEmptyFlowContainerOrLeaf(node, innerAvailW, innerAvailH, style, resolvedPadding)
        }

        val rowGap = if (style.rowGapPx > 0f) style.rowGapPx.roundToInt() else resolveGapPx(node, false, style)
        val colGap = if (style.columnGapPx > 0f) style.columnGapPx.roundToInt() else resolveGapPx(node, true, style)
        if (AlienGridLayoutSolver.isGridContainer(style, node)) {
            val gridAvailW = if (gridIndefiniteWidth) 0 else innerAvailW
            return AlienGridLayoutSolver.measureGridContainer(this, node, style, flowChildren, gridAvailW, innerAvailH, rowGap, colGap, hasDefiniteHeight)
        }
        if (AlienTableLayoutSolver.isFullHtmlTable(style, node)) {
            return AlienTableLayoutSolver.measureTable(this, node, style, innerAvailW)
        }
        if (isW3cFlexContainer(node, style, flowChildren)) {
            return AlienFlexLayoutSolver.measureFlexContainer(this, node, style, flowChildren, innerAvailW, innerAvailH, rowGap, colGap, hasDefiniteHeight, resolvedPadding)
        }

        val hasNonShrinkingFlowChild = flowChildren.any { !isShrinkCrossAxisChild(it) }
        val hasShrinkCrossChild = flowChildren.any { isShrinkCrossAxisChild(it) }

        if (isHorizontal) {
            val isRow = isBootstrapGridRow(node)
            if (isRow) {
                val viewportW = resolveViewportWidth(node)
                val rowGap = if (style.rowGapPx > 0f) style.rowGapPx.roundToInt() else gapPx
                var currentLineSpan = 0
                var currentLineW = 0
                var currentLineH = 0
                var lineCount = 0

                for (child in flowChildren) {
                    val childStyle = child.resolveVisualStyle()
                    val childMar = childStyle.resolveMargin(innerAvailW)
                    val colSpan = resolveBootstrapColSpan(child, viewportW) ?: 12
                    val cw = child.measuredSize.width + childMar.left + childMar.right
                    val ch = child.measuredSize.height + childMar.top + childMar.bottom
                    if (currentLineSpan > 0 && currentLineSpan + colSpan > 12) {
                        accumW = max(accumW, currentLineW)
                        accumH += currentLineH + (if (lineCount > 0) rowGap else 0)
                        lineCount++
                        currentLineSpan = 0
                        currentLineW = 0
                        currentLineH = 0
                    }
                    currentLineW += cw + (if (currentLineSpan > 0) gapPx else 0)
                    currentLineH = max(currentLineH, ch)
                    currentLineSpan += colSpan
                }
                if (currentLineSpan > 0 || flowChildren.isNotEmpty()) {
                    accumW = max(accumW, currentLineW)
                    accumH += currentLineH + (if (lineCount > 0) rowGap else 0)
                }
            } else {
                for (child in flowChildren) {
                    if (hasNonShrinkingFlowChild && isShrinkCrossAxisChild(child)) continue
                    val childStyle = child.resolveVisualStyle()
                    val childMar = childStyle.resolveMargin(innerAvailW)
                    val ch = child.measuredSize.height + childMar.top + childMar.bottom
                    accumH = max(accumH, ch)
                }
                if (hasNonShrinkingFlowChild && accumH > 0) {
                    for (child in flowChildren) {
                        if (!isShrinkCrossAxisChild(child)) continue
                        val cs = child.resolveVisualStyle()
                        val cMar = cs.resolveMargin(innerAvailW)
                        val targetCrossH = (accumH - cMar.top - cMar.bottom).coerceAtLeast(1)
                        measureNode(child, innerAvailW, targetCrossH)
                    }
                }
                val isTable = style.display == "table" || "d-table" in node.styleSnapshot.customClasses
                val effectiveGap = if (isTable) style.columnGapPx.roundToInt().coerceAtLeast(0) else gapPx
                val isFlexWrap = !isTable && (
                    style.flexWrap == FlexWrap.WRAP ||
                        style.flexWrap == FlexWrap.WRAP_REVERSE ||
                        node.styleSnapshot.flexWrap == FlexWrap.WRAP ||
                        node.styleSnapshot.flexWrap == FlexWrap.WRAP_REVERSE
                    )
                if (isFlexWrap && innerAvailW > 0) {
                    val rowGap = if (style.rowGapPx > 0f) style.rowGapPx.roundToInt() else effectiveGap
                    var currentLineW = 0
                    var currentLineH = 0
                    var lineCount = 0
                    var itemsInLine = 0
                    accumH = 0
                    for (child in flowChildren) {
                        val childStyle = child.resolveVisualStyle()
                        val childMar = childStyle.resolveMargin(innerAvailW)
                        val cw = child.measuredSize.width + childMar.left + childMar.right
                        val ch = child.measuredSize.height + childMar.top + childMar.bottom
                        val nextW = currentLineW + (if (itemsInLine > 0) effectiveGap else 0) + cw
                        if (itemsInLine > 0 && nextW > innerAvailW) {
                            accumW = max(accumW, currentLineW)
                            accumH += currentLineH + (if (lineCount > 0) rowGap else 0)
                            lineCount++
                            currentLineW = cw
                            currentLineH = ch
                            itemsInLine = 1
                        } else {
                            currentLineW = nextW
                            currentLineH = max(currentLineH, ch)
                            itemsInLine++
                        }
                    }
                    if (itemsInLine > 0) {
                        accumW = max(accumW, currentLineW)
                        accumH += currentLineH + (if (lineCount > 0) rowGap else 0)
                    }
                } else {
                    for ((idx, child) in flowChildren.withIndex()) {
                        val childStyle = child.resolveVisualStyle()
                        val childMar = childStyle.resolveMargin(innerAvailW)
                        val cw = child.measuredSize.width + childMar.left + childMar.right
                        val ch = child.measuredSize.height + childMar.top + childMar.bottom
                        accumW += cw + (if (idx > 0) effectiveGap else 0)
                        if (!hasNonShrinkingFlowChild || !isShrinkCrossAxisChild(child)) {
                            accumH = max(accumH, ch)
                        }
                    }
                }
            }
        } else {
            val useShrinkPreScan = hasNonShrinkingFlowChild && hasShrinkCrossChild
            var nonShrinkW = 0
            if (useShrinkPreScan) {
                var scanIdx = 0
                while (scanIdx < flowChildren.size) {
                    val child = flowChildren[scanIdx]
                    val childStyle = child.resolveVisualStyle()
                    if (isInlineFlowChild(child, childStyle)) {
                        var rowW = 0
                        while (scanIdx < flowChildren.size) {
                            val c = flowChildren[scanIdx]
                            val cs = c.resolveVisualStyle()
                            if (!isInlineFlowChild(c, cs)) break
                            if (!isShrinkCrossAxisChild(c)) {
                                val cw = c.measuredSize.width + cs.margin.left + cs.margin.right
                                if (innerAvailW > 0 && rowW > 0 && rowW + cw > innerAvailW) {
                                    nonShrinkW = max(nonShrinkW, rowW)
                                    rowW = 0
                                }
                                rowW += cw + (if (rowW > 0) gapPx else 0)
                            }
                            scanIdx++
                        }
                        nonShrinkW = max(nonShrinkW, rowW)
                    } else {
                        if (!isShrinkCrossAxisChild(child)) {
                            val isHr = child.layoutKind == AlienLayoutKind.HORIZONTAL_RULE
                            val cw = (if (isHr && style.widthCss == null && !shouldStretchHorizontally(node, style)) 0 else child.measuredSize.width) +
                                childStyle.margin.left + childStyle.margin.right
                            nonShrinkW = max(nonShrinkW, cw)
                        }
                        scanIdx++
                    }
                }
                if (nonShrinkW > 0) {
                    for (child in flowChildren) {
                        if (!isShrinkCrossAxisChild(child)) continue
                        val cs = child.resolveVisualStyle()
                        val cMar = cs.resolveMargin(nonShrinkW)
                        val targetCrossW = (nonShrinkW - cMar.left - cMar.right).coerceAtLeast(1)
                        measureNode(child, targetCrossW, innerAvailH)
                    }
                }
            }

            var idx = 0
            var prevCollapsedBottom: Int? = null
            while (idx < flowChildren.size) {
                val child = flowChildren[idx]
                val childStyle = child.resolveVisualStyle()
                if (isInlineFlowChild(child, childStyle)) {
                    prevCollapsedBottom = null
                    val inlineGroup = mutableListOf<Pair<AlienWidgetNode, AlienResolvedVisualStyle>>()
                    while (idx < flowChildren.size) {
                        val c = flowChildren[idx]
                        val cs = c.resolveVisualStyle()
                        if (!isInlineFlowChild(c, cs)) break
                        inlineGroup.add(c to cs)
                        idx++
                    }
                    val inlineMeasure = AlienInlineFormattingContext.measureInlineGroup(
                        engine = this,
                        parentStyle = style,
                        group = inlineGroup,
                        availWidth = innerAvailW,
                        gapPx = gapPx,
                        availHeight = innerAvailH,
                        hasDefiniteHeight = hasDefiniteHeight
                    )
                    if (!useShrinkPreScan) accumW = max(accumW, inlineMeasure.maxWidth)
                    accumH += inlineMeasure.totalHeight + (if (idx < flowChildren.size) gapPx else 0)
                } else {
                    val isHr = child.layoutKind == AlienLayoutKind.HORIZONTAL_RULE
                    val childMar = childStyle.resolveMargin(innerAvailW)
                    val cw = (if (isHr && style.widthCss == null && !shouldStretchHorizontally(node, style)) 0 else child.measuredSize.width) +
                        childMar.left + childMar.right
                    if (!useShrinkPreScan || !isShrinkCrossAxisChild(child)) {
                        accumW = max(accumW, cw)
                    }
                    val mTop = childMar.top
                    val mBot = childMar.bottom
                    val chBody = child.measuredSize.height
                    val effectiveTopGap = if (gapPx == 0 && prevCollapsedBottom != null && childStyle.clearMode == "none") {
                        collapseMargins(prevCollapsedBottom, mTop) - prevCollapsedBottom
                    } else {
                        mTop + (if (idx > 0) gapPx else 0)
                    }
                    accumH += effectiveTopGap + chBody + mBot
                    prevCollapsedBottom = if (gapPx == 0 && childStyle.clearMode == "none") mBot else null
                    idx++
                }
            }
            if (useShrinkPreScan && nonShrinkW > 0) {
                accumW = nonShrinkW
            }
        }

        val totalW = accumW + resolvedPadding.left + resolvedPadding.right
        val totalH = accumH + resolvedPadding.top + resolvedPadding.bottom
        return Size(totalW, totalH)
    }

    private fun arrangeVertical(
        node: AlienWidgetNode,
        style: AlienResolvedVisualStyle,
        contentX: Int,
        contentY: Int,
        contentW: Int,
        contentH: Int,
        gapPx: Int,
        flowChildren: List<AlienWidgetNode>,
        updateTracker: AlienUpdateRegionTracker?
    ) {
        if (flowChildren.isEmpty()) return

        if (node.layoutDelegate?.arrangeChildren(
                node = node,
                flowChildren = flowChildren,
                contentX = contentX,
                contentY = contentY,
                contentW = contentW,
                contentH = contentH,
                gapPx = gapPx,
                isHorizontal = false,
                arrangeChild = { child, rect -> arrangeNode(child, rect, updateTracker) }
            ) == true
        ) {
            return
        }

        // Compute flex-grow vertical height share for `display: flex; flex-direction: column` (e.g. `.a4` + `.page-holder`)
        val totalFlexGrow = flowChildren.sumOf { it.resolveVisualStyle().flexGrow.toDouble() }.toFloat()
        val fixedFlowHeight = if (totalFlexGrow > 0f) {
            flowChildren.sumOf { c ->
                val cs = c.resolveVisualStyle()
                val h = if (cs.flexGrow > 0f) 0 else c.measuredSize.height
                h + cs.margin.top + cs.margin.bottom
            } + gapPx * (flowChildren.size - 1).coerceAtLeast(0)
        } else {
            0
        }
        val remainingFlexH = (contentH - fixedFlowHeight).coerceAtLeast(0)

        val floatTracker = AlienInlineFormattingContext.BfcFloatTracker()
        var prevCollapsedBottom: Int? = null
        var cursorY = contentY
        var i = 0
        while (i < flowChildren.size) {
            val child = flowChildren[i]
            val childStyle = child.resolveVisualStyle()

            // Group consecutive inline / inline-block / floated children into IFC line boxes
            if (isInlineFlowChild(child, childStyle)) {
                prevCollapsedBottom = null
                val inlineGroup = mutableListOf<Pair<AlienWidgetNode, AlienResolvedVisualStyle>>()
                while (i < flowChildren.size) {
                    val c = flowChildren[i]
                    val cs = c.resolveVisualStyle()
                    if (!isInlineFlowChild(c, cs)) break
                    inlineGroup.add(c to cs)
                    i++
                }
                cursorY = AlienInlineFormattingContext.arrangeInlineGroup(
                    engine = this,
                    parentStyle = style,
                    group = inlineGroup,
                    contentX = contentX,
                    startY = cursorY,
                    contentW = contentW,
                    contentH = contentH,
                    gapPx = gapPx,
                    floatTracker = floatTracker,
                    updateTracker = updateTracker
                )
                continue
            }

            // Clear any floats matching `clear: left | right | both` before placing this block
            if (childStyle.clearMode != "none") {
                cursorY = floatTracker.clearY(childStyle.clearMode, cursorY)
                prevCollapsedBottom = null
            }

            val m = childStyle.resolveMargin(contentW)
            // CSS2.1 §8.3.1: vertical margin collapsing across normal-flow block siblings (when gapPx == 0)
            val collapsedTopAdvance = if (gapPx == 0 && prevCollapsedBottom != null) {
                collapseMargins(prevCollapsedBottom, m.top) - prevCollapsedBottom
            } else {
                m.top
            }

            val isShrinkCross = isShrinkCrossAxisChild(child)
            val isChildTable = childStyle.display == "table" || "d-table" in child.styleSnapshot.customClasses
            val stretchWidth = shouldStretchHorizontally(child, childStyle)
            val effectiveWidthCss = childStyle.widthCss?.takeUnless {
                isShrinkCross && (it.trim() == "0" || it.trim() == "0px")
            }
            val cIsContentBox = childStyle.boxSizing == CssBoxSizing.CONTENT_BOX

            // Establish available horizontal band narrowing around active BFC floats when child establishes a BFC
            val tentativeY = cursorY + collapsedTopAdvance
            val childEstablishesBfc = establishesBlockFormattingContext(child, childStyle)
            val (bandLeft, bandRight) = if (childEstablishesBfc) {
                floatTracker.availableBand(tentativeY, child.measuredSize.height.coerceAtLeast(1), contentX, contentX + contentW)
            } else {
                contentX to (contentX + contentW)
            }
            val bandW = (bandRight - bandLeft).coerceAtLeast(0)
            val cPad = childStyle.resolvePadding(bandW)
            val cPadBorderH = cPad.left + cPad.right +
                childStyle.borderLeftWidthPx.roundToInt() + childStyle.borderRightWidthPx.roundToInt()
            val cPadBorderV = cPad.top + cPad.bottom +
                childStyle.borderTopWidthPx.roundToInt() + childStyle.borderBottomWidthPx.roundToInt()

            val trimmedEffectiveW = effectiveWidthCss?.trim()?.lowercase()
            var childW = when {
                isShrinkCross ->
                    (bandW - m.left - m.right).coerceAtLeast(1)
                trimmedEffectiveW != null &&
                    trimmedEffectiveW != "auto" &&
                    trimmedEffectiveW != "fit-content" &&
                    trimmedEffectiveW != "max-content" &&
                    trimmedEffectiveW != "min-content" -> {
                    val raw = resolveCssDimensionPx(effectiveWidthCss, bandW, childStyle.fontSizePx)
                    if (raw != null) (if (cIsContentBox) raw + cPadBorderH else raw) else child.measuredSize.width
                }
                isChildTable ->
                    child.measuredSize.width.coerceAtLeast(1)
                stretchWidth ->
                    (bandW - m.left - m.right).coerceAtLeast(0)
                else -> {
                    val hasExplicitZeroCssWidth = effectiveWidthCss?.let {
                        resolveCssDimensionPx(it, bandW, childStyle.fontSizePx) == 0
                    } == true
                    child.measuredSize.width.coerceAtLeast(if (hasExplicitZeroCssWidth) 0 else 1)
                }
            }
            val effectiveMaxWidthCss = childStyle.maxWidthCss?.takeUnless {
                isShrinkCross && it.trim() == "100%"
            }
            if (!isChildTable) {
                resolveCssDimensionPx(effectiveMaxWidthCss, bandW, childStyle.fontSizePx)?.let { maxW ->
                    val outerMaxW = if (cIsContentBox) maxW + cPadBorderH else maxW
                    childW = childW.coerceAtMost(outerMaxW)
                }
            }
            resolveCssDimensionPx(childStyle.minWidthCss, bandW, childStyle.fontSizePx)?.let { minW ->
                val outerMinW = if (cIsContentBox) minW + cPadBorderH else minW
                childW = childW.coerceAtLeast(outerMinW)
            }

            if (childW != child.measuredSize.width &&
                (child.customMeasure != null || childStyle.hasPercentagePadding()) &&
                (childStyle.heightCss == null || childStyle.heightCss.trim().equals("auto", ignoreCase = true))
            ) {
                child.measuredSize = if (child.customMeasure != null) {
                    child.customMeasure!!.invoke(childW, contentH, childStyle)
                } else {
                    measureNode(
                        node = child,
                        availableWidth = childW,
                        availableHeight = contentH,
                        hasDefiniteParentHeight = false,
                        hasDefiniteParentWidth = true,
                        shrinkToFitWidth = false
                    )
                }
            }

        val parentHasDefiniteHeight = contentH > 0 && (
            (style.heightCss != null && !style.heightCss.trim().equals("auto", ignoreCase = true)) ||
                style.aspectRatio != null ||
                ((style.position == "absolute" || style.position == "fixed") && style.topCss != null && style.bottomCss != null) ||
                node.layoutKind.isRootOrPage
            )
            var childH = if (totalFlexGrow > 0f && childStyle.flexGrow > 0f) {
                ((remainingFlexH * (childStyle.flexGrow / totalFlexGrow)).roundToInt()).coerceAtLeast(child.measuredSize.height)
            } else if (childStyle.aspectRatio != null && childStyle.aspectRatio > 0f && childStyle.heightCss == null) {
                (childW / childStyle.aspectRatio).roundToInt().coerceAtLeast(1)
            } else if (childStyle.heightCss != null &&
                !childStyle.heightCss.trim().equals("auto", ignoreCase = true) &&
                ('%' !in childStyle.heightCss || parentHasDefiniteHeight)
            ) {
                val rawH = resolveCssDimensionPx(childStyle.heightCss, contentH, childStyle.fontSizePx)
                if (rawH != null) {
                    (if (cIsContentBox) rawH + cPadBorderV else rawH).coerceAtLeast(0)
                } else {
                    child.measuredSize.height.coerceAtLeast(0)
                }
            } else {
                child.measuredSize.height.coerceAtLeast(0)
            }
            resolveCssDimensionPx(childStyle.maxHeightCss, contentH, childStyle.fontSizePx)?.let { maxH ->
                val outerMaxH = if (cIsContentBox) maxH + cPadBorderV else maxH
                childH = childH.coerceAtMost(outerMaxH)
            }
            resolveCssDimensionPx(childStyle.minHeightCss, contentH, childStyle.fontSizePx)?.let { minH ->
                val outerMinH = if (cIsContentBox) minH + cPadBorderV else minH
                childH = childH.coerceAtLeast(outerMinH)
            }

            val childX = when {
                childStyle.marginLeftAuto && childStyle.marginRightAuto ->
                    bandLeft + ((bandW - childW) / 2).coerceAtLeast(0)
                childStyle.marginLeftAuto ->
                    bandLeft + (bandW - childW - m.right).coerceAtLeast(0)
                style.textAlign == "center" && childW < bandW && !stretchWidth ->
                    bandLeft + ((bandW - childW) / 2).coerceAtLeast(0)
                style.textAlign == "right" && childW < bandW && !stretchWidth ->
                    bandLeft + (bandW - childW - m.right).coerceAtLeast(0)
                else ->
                    bandLeft + m.left
            }
            val childY = tentativeY

            arrangeNode(child, Rect(childX, childY, childW, childH), updateTracker)
            cursorY = childY + childH + m.bottom + gapPx
            prevCollapsedBottom = if (gapPx == 0) m.bottom else null
            i++
        }
    }

    private fun collapseMargins(m1: Int, m2: Int): Int = when {
        m1 >= 0 && m2 >= 0 -> max(m1, m2)
        m1 < 0 && m2 < 0 -> min(m1, m2)
        else -> m1 + m2
    }

    private fun establishesBlockFormattingContext(node: AlienWidgetNode, style: AlienResolvedVisualStyle): Boolean {
        if (node.parent == null) return true
        if (style.overflowX != OverflowBehavior.VISIBLE || style.overflowY != OverflowBehavior.VISIBLE) return true
        if (style.floatMode != "none") return true
        if (style.position == "absolute" || style.position == "fixed") return true
        return when (style.display) {
            "flow-root", "inline-block", "flex", "inline-flex", "grid", "inline-grid", "table", "table-cell" -> true
            else -> false
        }
    }

    private fun resolvePositionedContainingBlockBounds(
        child: AlienWidgetNode,
        childStyle: AlienResolvedVisualStyle,
        fallbackBounds: Rect
    ): Rect {
        if (childStyle.position == "fixed") {
            var r: AlienWidgetNode? = child.parent
            while (r?.parent != null) r = r.parent
            if (r != null && r.bounds.width > 0 && r.bounds.height > 0) {
                return paddingBoxOf(r)
            }
            val sci = r?.scrollContentInsets ?: EdgeInsets.ZERO
            val insetL = sci.left.coerceAtLeast(0)
            val insetT = sci.top.coerceAtLeast(0)
            val insetR = sci.right.coerceAtLeast(0)
            val insetB = sci.bottom.coerceAtLeast(0)
            return Rect(
                insetL,
                insetT,
                (currentViewportWidthPx - insetL - insetR).coerceAtLeast(1),
                (currentViewportHeightPx - insetT - insetB).coerceAtLeast(1)
            )
        }
        var root: AlienWidgetNode? = child.parent
        var firstPositioned: AlienWidgetNode? = null
        while (root != null) {
            if (firstPositioned == null) {
                val ancPos = root.resolveVisualStyle().position
                if (ancPos != "static") {
                    firstPositioned = root
                }
            }
            val nextParent = root.parent
            if (nextParent == null) {
                return firstPositioned?.let(::paddingBoxOf) ?: paddingBoxOf(root)
            }
            root = nextParent
        }
        return firstPositioned?.let(::paddingBoxOf) ?: fallbackBounds
    }

    private fun paddingBoxOf(node: AlienWidgetNode): Rect {
        val st = node.resolveVisualStyle()
        val bl = st.borderLeftWidthPx.roundToInt()
        val bt = st.borderTopWidthPx.roundToInt()
        val br = st.borderRightWidthPx.roundToInt()
        val bb = st.borderBottomWidthPx.roundToInt()
        val sci = node.scrollContentInsets
        val insetL = sci.left.coerceAtLeast(0)
        val insetT = sci.top.coerceAtLeast(0)
        val insetR = sci.right.coerceAtLeast(0)
        val insetB = sci.bottom.coerceAtLeast(0)
        val sb = AlienScrollbarPainter.shared.computeMetrics(node, st)
        return Rect(
            x = node.bounds.x + bl + insetL,
            y = node.bounds.y + bt + insetT,
            width = (node.bounds.width - bl - br - insetL - insetR - sb.gutterRightPx).coerceAtLeast(0),
            height = (node.bounds.height - bt - bb - insetT - insetB - sb.gutterBottomPx).coerceAtLeast(0)
        )
    }

    private fun arrangePositionedChild(
        child: AlienWidgetNode,
        childStyle: AlienResolvedVisualStyle,
        parentBounds: Rect,
        contentX: Int,
        contentY: Int,
        updateTracker: AlienUpdateRegionTracker?
    ) {
        val cbBounds = resolvePositionedContainingBlockBounds(child, childStyle, parentBounds)
        val availW = cbBounds.width.coerceAtLeast(1)
        val availH = cbBounds.height.coerceAtLeast(1)

        val leftPx = resolveSignedCssDimensionPx(childStyle.leftCss, availW, childStyle.fontSizePx)
        val rightPx = resolveSignedCssDimensionPx(childStyle.rightCss, availW, childStyle.fontSizePx)
        val topPx = resolveSignedCssDimensionPx(childStyle.topCss, availH, childStyle.fontSizePx)
        val bottomPx = resolveSignedCssDimensionPx(childStyle.bottomCss, availH, childStyle.fontSizePx)

        val padBorderH = childStyle.padding.left + childStyle.padding.right +
            childStyle.borderLeftWidthPx.roundToInt() + childStyle.borderRightWidthPx.roundToInt()
        val padBorderV = childStyle.padding.top + childStyle.padding.bottom +
            childStyle.borderTopWidthPx.roundToInt() + childStyle.borderBottomWidthPx.roundToInt()
        val isContentBox = childStyle.boxSizing == CssBoxSizing.CONTENT_BOX
        fun outerPosDim(rawCss: String?, availPx: Int, padBorder: Int): Int? {
            val rawPx = resolveCssDimensionPx(rawCss, availPx, childStyle.fontSizePx) ?: return null
            return if (isContentBox) rawPx + padBorder else rawPx
        }

        val prefIsContentBox = isContentBox && isReplacedElement(child)
        var absW = outerPosDim(childStyle.widthCss, availW, padBorderH)
            ?: if (leftPx != null && rightPx != null) (availW - leftPx - rightPx).coerceAtLeast(1) else null
            ?: child.preferredSize?.width?.takeIf { it > 0 }?.let { if (prefIsContentBox) it + padBorderH else it }
            ?: child.measuredSize.width.coerceAtLeast(0)
        outerPosDim(childStyle.maxWidthCss, availW, padBorderH)?.let { maxW ->
            absW = absW.coerceAtMost(maxW)
        }
        outerPosDim(childStyle.minWidthCss, availW, padBorderH)?.let { minW ->
            absW = absW.coerceAtLeast(minW)
        }

        val explicitAbsH = outerPosDim(childStyle.heightCss, availH, padBorderV)
            ?: if (topPx != null && bottomPx != null) (availH - topPx - bottomPx).coerceAtLeast(1) else null
            ?: child.preferredSize?.height?.takeIf { it > 0 }?.let { if (prefIsContentBox) it + padBorderV else it }
        var absH = explicitAbsH ?: child.measuredSize.height.coerceAtLeast(0)

        // Re-measure child against its constrained `absW` / definite `absH` if dimensions changed
        if (absW != child.measuredSize.width || (explicitAbsH != null && explicitAbsH > 0 && explicitAbsH != child.measuredSize.height)) {
            measureNode(
                node = child,
                availableWidth = absW,
                availableHeight = if (explicitAbsH != null && explicitAbsH > 0) explicitAbsH else availH,
                hasDefiniteParentHeight = explicitAbsH != null && explicitAbsH > 0,
                hasDefiniteParentWidth = absW > 0,
                shrinkToFitWidth = false
            )
            if (explicitAbsH == null) {
                absH = child.measuredSize.height.coerceAtLeast(0)
            }
        }
        outerPosDim(childStyle.maxHeightCss, availH, padBorderV)?.let { maxH ->
            absH = absH.coerceAtMost(maxH)
        }
        outerPosDim(childStyle.minHeightCss, availH, padBorderV)?.let { minH ->
            absH = absH.coerceAtLeast(minH)
        }

        var absX = when {
            leftPx != null -> cbBounds.x + leftPx
            rightPx != null -> cbBounds.right - rightPx - absW
            childStyle.position == "fixed" -> cbBounds.x + childStyle.margin.left
            else -> contentX + childStyle.margin.left
        }
        var absY = when {
            topPx != null -> cbBounds.y + topPx
            bottomPx != null -> cbBounds.bottom - bottomPx - absH
            childStyle.position == "fixed" -> cbBounds.y + childStyle.margin.top
            else -> contentY + childStyle.margin.top
        }

        // Apply CSS `transform: translate(dx, dy)` (e.g. `translate(-50%, -50%)`) directly to positioned bounds
        val (dx, dy) = childStyle.transform.resolveTranslationPx(absW, absH)
        absX += dx.roundToInt()
        absY += dy.roundToInt()

        arrangeNode(child, Rect(absX, absY, absW, absH), updateTracker)
    }

    private fun arrangeHorizontal(
        node: AlienWidgetNode,
        style: AlienResolvedVisualStyle,
        contentX: Int,
        contentY: Int,
        contentW: Int,
        contentH: Int,
        gapPx: Int,
        flowChildren: List<AlienWidgetNode>,
        updateTracker: AlienUpdateRegionTracker?
    ) {
        if (flowChildren.isEmpty()) return

        if (node.layoutDelegate?.arrangeChildren(
                node = node,
                flowChildren = flowChildren,
                contentX = contentX,
                contentY = contentY,
                contentW = contentW,
                contentH = contentH,
                gapPx = gapPx,
                isHorizontal = true,
                arrangeChild = { child, rect -> arrangeNode(child, rect, updateTracker) }
            ) == true
        ) {
            return
        }

        // Handle CSS `display: table` (e.g. `.a4 .steps`) with `display: table-cell` children
        val isTable = style.display == "table" || "d-table" in node.styleSnapshot.customClasses
        if (isTable) {
            var cursorX = contentX
            val effectiveGap = style.columnGapPx.roundToInt().coerceAtLeast(0)
            for (child in flowChildren) {
                val cs = child.resolveVisualStyle()
                val m = cs.margin
                val childW = (resolveCssDimensionPx(cs.widthCss, contentW, cs.fontSizePx) ?: child.measuredSize.width).coerceAtLeast(1)
                val childH = max(child.measuredSize.height, (contentH - m.top - m.bottom).coerceAtLeast(1))
                val childX = cursorX + m.left
                val childY = contentY + m.top
                arrangeNode(child, Rect(childX, childY, childW, childH), updateTracker)
                cursorX = childX + childW + m.right + effectiveGap
            }
            return
        }

        // Handle Bootstrap 12-column `.row` with responsive `col-*`..`col-xxl-*` wrapping
        val isRow = isBootstrapGridRow(node)
        if (isRow) {
            val viewportW = resolveViewportWidth(node)
            val lines = mutableListOf<MutableList<Pair<AlienWidgetNode, Int?>>>()
            var currentLine = mutableListOf<Pair<AlienWidgetNode, Int?>>()
            var currentSpan = 0

            for (child in flowChildren) {
                val span = resolveBootstrapColSpan(child, viewportW)
                val effectiveSpan = span ?: 12
                if (currentLine.isNotEmpty() && currentSpan + effectiveSpan > 12) {
                    lines.add(currentLine)
                    currentLine = mutableListOf()
                    currentSpan = 0
                }
                currentLine.add(child to span)
                currentSpan += effectiveSpan
            }
            if (currentLine.isNotEmpty()) {
                lines.add(currentLine)
            }

            val rowGap = if (style.rowGapPx > 0f) style.rowGapPx.roundToInt() else gapPx
            var cursorY = contentY
            for (line in lines) {
                val count = line.size.coerceAtLeast(1)
                val totalGap = gapPx * (count - 1).coerceAtLeast(0)
                val availColsW = (contentW - totalGap).coerceAtLeast(0)

                val itemWidths = IntArray(line.size)
                var maxMeasuredH = 0
                for ((idx, pair) in line.withIndex()) {
                    val (child, colSpan) = pair
                    val cs = child.resolveVisualStyle()
                    val m = cs.margin
                    val cellW = if (colSpan != null) {
                        ((availColsW * colSpan) / 12f).toInt().coerceAtLeast(1)
                    } else {
                        (availColsW / count).coerceAtLeast(1)
                    }
                    val childW = (cellW - m.left - m.right).coerceAtLeast(1)
                    itemWidths[idx] = childW
                    if (childW != child.measuredSize.width) {
                        measureNode(child, childW, contentH)
                    }
                    maxMeasuredH = max(maxMeasuredH, child.measuredSize.height + m.top + m.bottom)
                }

                val lineH = if (lines.size == 1) {
                    max(maxMeasuredH, contentH.coerceAtMost(max(maxMeasuredH, 32)))
                } else {
                    maxMeasuredH.coerceAtLeast(1)
                }

                var cursorX = contentX
                for ((idx, pair) in line.withIndex()) {
                    val (child, _) = pair
                    val cs = child.resolveVisualStyle()
                    val m = cs.margin
                    val childW = itemWidths[idx]
                    val childH = max(child.measuredSize.height, (lineH - m.top - m.bottom).coerceAtLeast(1))
                    val childX = cursorX + m.left
                    val childY = cursorY + m.top
                    arrangeNode(child, Rect(childX, childY, childW, childH), updateTracker)
                    cursorX = childX + childW + m.right + gapPx
                }
                cursorY += lineH + rowGap
            }
            return
        }

        // Standard HStack / Flex-Row (with FlexWrap.WRAP / FlexWrap.WRAP_REVERSE multi-line support)
        val isFlexWrap = style.flexWrap == FlexWrap.WRAP ||
            style.flexWrap == FlexWrap.WRAP_REVERSE ||
            node.styleSnapshot.flexWrap == FlexWrap.WRAP ||
            node.styleSnapshot.flexWrap == FlexWrap.WRAP_REVERSE

        if (isFlexWrap && contentW > 0) {
            val lines = mutableListOf<MutableList<AlienWidgetNode>>()
            var currentLine = mutableListOf<AlienWidgetNode>()
            var currentLineW = 0
            for (child in flowChildren) {
                val cs = child.resolveVisualStyle()
                val cw = child.measuredSize.width.coerceAtLeast(1) + cs.margin.left + cs.margin.right
                val nextW = currentLineW + (if (currentLine.isNotEmpty()) gapPx else 0) + cw
                if (currentLine.isNotEmpty() && nextW > contentW) {
                    lines.add(currentLine)
                    currentLine = mutableListOf(child)
                    currentLineW = cw
                } else {
                    currentLine.add(child)
                    currentLineW = nextW
                }
            }
            if (currentLine.isNotEmpty()) {
                lines.add(currentLine)
            }
            if (lines.size > 1) {
                val rowGap = if (style.rowGapPx > 0f) style.rowGapPx.roundToInt() else gapPx
                var cursorY = contentY
                for (line in lines) {
                    val lineFlexGrow = line.sumOf { it.resolveVisualStyle().flexGrow.toDouble() }.toFloat()
                    val lineFixedW = line.sumOf { c ->
                        val cs = c.resolveVisualStyle()
                        val w = if (lineFlexGrow > 0f && cs.flexGrow > 0f) 0 else c.measuredSize.width.coerceAtLeast(1)
                        w + cs.margin.left + cs.margin.right
                    } + gapPx * (line.size - 1).coerceAtLeast(0)
                    val lineRemW = (contentW - lineFixedW).coerceAtLeast(0)
                    val lineTotalW = if (lineFlexGrow > 0f) contentW else lineFixedW
                    val lineH = line.maxOf { c ->
                        val cs = c.resolveVisualStyle()
                        max(c.measuredSize.height, 1) + cs.margin.top + cs.margin.bottom
                    }

                    var lineCursorX = when (style.justifyContent) {
                        JustifyContent.CENTER -> contentX + ((contentW - lineTotalW) / 2).coerceAtLeast(0)
                        JustifyContent.END -> contentX + (contentW - lineTotalW).coerceAtLeast(0)
                        else -> contentX
                    }

                    for (child in line) {
                        val cs = child.resolveVisualStyle()
                        val m = cs.margin
                        val childX = lineCursorX + m.left
                        val childH = max(child.measuredSize.height, 1)
                        val childY = when {
                            cs.alignSelf == AlignSelf.CENTER -> cursorY + ((lineH - childH - m.top - m.bottom) / 2).coerceAtLeast(0) + m.top
                            cs.alignSelf == AlignSelf.END -> cursorY + (lineH - childH - m.bottom).coerceAtLeast(m.top)
                            style.alignItems == AlignItems.CENTER && cs.alignSelf == AlignSelf.AUTO ->
                                cursorY + ((lineH - childH - m.top - m.bottom) / 2).coerceAtLeast(0) + m.top
                            style.alignItems == AlignItems.END && cs.alignSelf == AlignSelf.AUTO ->
                                cursorY + (lineH - childH - m.bottom).coerceAtLeast(m.top)
                            else -> cursorY + m.top
                        }
                        val childW = if (lineFlexGrow > 0f && cs.flexGrow > 0f) {
                            ((lineRemW * (cs.flexGrow / lineFlexGrow)).roundToInt()).coerceAtLeast(child.measuredSize.width.coerceAtLeast(1))
                        } else {
                            child.measuredSize.width.coerceAtLeast(1)
                        }
                        arrangeNode(child, Rect(childX, childY, childW, childH), updateTracker)
                        lineCursorX = childX + childW + m.right + gapPx
                    }
                    cursorY += lineH + rowGap
                }
                return
            }
        }

        for (child in flowChildren) {
            if (!isShrinkCrossAxisChild(child)) continue
            val cs = child.resolveVisualStyle()
            val m = cs.margin
            val targetH = (contentH - m.top - m.bottom).coerceAtLeast(1)
            if (targetH != child.measuredSize.height && child.customMeasure != null &&
                (cs.widthCss == null || cs.widthCss.trim().equals("auto", ignoreCase = true))
            ) {
                child.measuredSize = child.customMeasure!!.invoke(contentW, targetH, cs)
            }
        }

        val totalFlexGrow = flowChildren.sumOf { it.resolveVisualStyle().flexGrow.toDouble() }.toFloat()
        val fixedChildrenW = flowChildren.sumOf { c ->
            val cs = c.resolveVisualStyle()
            val w = if (totalFlexGrow > 0f && cs.flexGrow > 0f) 0 else c.measuredSize.width
            w + cs.margin.left + cs.margin.right
        } + gapPx * (flowChildren.size - 1).coerceAtLeast(0)
        val remainingFlexW = (contentW - fixedChildrenW).coerceAtLeast(0)

        val totalChildrenW = if (totalFlexGrow > 0f) contentW else fixedChildrenW

        var cursorX = when (style.justifyContent) {
            JustifyContent.CENTER -> contentX + ((contentW - totalChildrenW) / 2).coerceAtLeast(0)
            JustifyContent.END -> contentX + (contentW - totalChildrenW).coerceAtLeast(0)
            else -> contentX
        }

        for (child in flowChildren) {
            val cs = child.resolveVisualStyle()
            val m = cs.margin
            val isShrinkCross = isShrinkCrossAxisChild(child)
            val childX = cursorX + m.left
            val childY = contentY + m.top
            var childH = if (isShrinkCross) {
                (contentH - m.top - m.bottom).coerceAtLeast(1)
            } else {
                max(child.measuredSize.height, 1)
            }
            val effectiveMaxHeightCss = cs.maxHeightCss?.takeUnless { isShrinkCross && it.trim() == "100%" }
            resolveCssDimensionPx(effectiveMaxHeightCss, contentH, cs.fontSizePx)?.let { maxH ->
                childH = childH.coerceAtMost(maxH)
            }
            if (childH != child.measuredSize.height && child.customMeasure != null &&
                (cs.widthCss == null || cs.widthCss.trim().equals("auto", ignoreCase = true))
            ) {
                child.measuredSize = child.customMeasure!!.invoke(contentW, childH, cs)
            }
            val childW = if (totalFlexGrow > 0f && cs.flexGrow > 0f) {
                ((remainingFlexW * (cs.flexGrow / totalFlexGrow)).roundToInt()).coerceAtLeast(child.measuredSize.width.coerceAtLeast(1))
            } else {
                child.measuredSize.width.coerceAtLeast(1)
            }
            arrangeNode(child, Rect(childX, childY, childW, childH), updateTracker)
            cursorX = childX + childW + m.right + gapPx
        }
    }

    private fun isNodeRendered(
        node: AlienWidgetNode,
        style: AlienResolvedVisualStyle = node.resolveVisualStyle()
    ): Boolean = node.visible && style.display != "none"

    private fun clearUnrenderedSubtreeBounds(
        node: AlienWidgetNode,
        updateTracker: AlienUpdateRegionTracker?
    ) {
        val oldBounds = node.bounds
        if (oldBounds.width > 0 || oldBounds.height > 0) {
            node.bounds = Rect(0, 0, 0, 0)
            updateTracker?.markBoundsTransitionDirty(oldBounds, node.bounds)
        }
        node.layoutDirty = false
        for (child in node.children) {
            clearUnrenderedSubtreeBounds(child, updateTracker)
        }
    }

    private fun isShrinkCrossAxisChild(node: AlienWidgetNode): Boolean =
        node.attributes["data-stack-shrink-cross"] == "true"

    private fun isInlineFlowChild(child: AlienWidgetNode, style: AlienResolvedVisualStyle): Boolean {
        if (style.floatMode == "left" || style.floatMode == "right") return true
        return style.display == "inline-block" ||
            style.display == "inline" ||
            style.display == "inline-flex" ||
            style.display == "inline-grid"
    }

    private fun isHorizontalContainer(
        node: AlienWidgetNode,
        style: AlienResolvedVisualStyle = node.resolveVisualStyle()
    ): Boolean {
        if (style.display == "table" || "d-table" in node.styleSnapshot.customClasses) return true
        val classes = node.styleSnapshot.customClasses
        val computedFlexDir = node.computedStyle?.flexDirection
        val hasBootstrap = node.session?.hasBootstrapStyleSheet != false
        if (computedFlexDir == FlexDirection.COLUMN || computedFlexDir == FlexDirection.COLUMN_REVERSE ||
            (hasBootstrap && "flex-column" in classes) ||
            node.styleSnapshot.flexDirection == FlexDirection.COLUMN ||
            node.styleSnapshot.flexDirection == FlexDirection.COLUMN_REVERSE ||
            node.inlineComponentStyle?.flexDirection == FlexDirection.COLUMN ||
            node.inlineComponentStyle?.flexDirection == FlexDirection.COLUMN_REVERSE
        ) {
            return false
        }
        if (node.layoutKind == AlienLayoutKind.SPLIT_PANE) {
            return node.attributes["data-orientation"] != "VERTICAL"
        }
        if (hasBootstrap && node.layoutKind.isDefaultBootstrapHorizontalRow) {
            return true
        }
        if ((hasBootstrap && ("hstack" in classes || "row" in classes || "flex-row" in classes || "btn-group" in classes)) ||
            computedFlexDir == FlexDirection.ROW || computedFlexDir == FlexDirection.ROW_REVERSE
        ) {
            return true
        }
        if (node.styleSnapshot.flexDirection == FlexDirection.ROW ||
            node.styleSnapshot.flexDirection == FlexDirection.ROW_REVERSE ||
            node.inlineComponentStyle?.flexDirection == FlexDirection.ROW ||
            node.inlineComponentStyle?.flexDirection == FlexDirection.ROW_REVERSE
        ) {
            return true
        }
        if ((node.styleSnapshot.display == DisplayMode.FLEX || style.display == "flex" || style.display == "inline-flex") &&
            node.styleSnapshot.flexDirection == null && node.layoutKind != AlienLayoutKind.VERTICAL_STACK
        ) {
            return true
        }
        return false
    }

    private fun shouldStretchHorizontally(
        child: AlienWidgetNode,
        style: AlienResolvedVisualStyle
    ): Boolean {
        val parentNode = child.parent
        if (parentNode != null && !isBootstrapGridRow(parentNode)) {
            val ps = parentNode.resolveVisualStyle()
            if (AlienFlexLayoutSolver.isFlexContainer(ps, parentNode) &&
                (ps.flexDirection == FlexDirection.ROW || ps.flexDirection == FlexDirection.ROW_REVERSE)
            ) {
                return false
            }
        }
        if (isShrinkCrossAxisChild(child)) return true
        if (style.display == "table" || "d-table" in child.styleSnapshot.customClasses) return false
        if (style.position == "absolute" || style.position == "fixed") {
            return !style.leftCss.isNullOrBlank() && !style.rightCss.isNullOrBlank()
        }
        if (child.preferredSize != null && child.preferredSize!!.width > 0) return false
        if (style.widthCss != null) {
            val trimmedW = style.widthCss.trim().lowercase()
            if (trimmedW != "auto") return trimmedW == "100%"
        }
        if ("w-100" in child.styleSnapshot.customClasses) return true
        if (style.display == "inline-block" || style.display == "inline" ||
            style.display == "inline-flex" || style.display == "inline-grid" ||
            style.floatMode != "none"
        ) {
            return false
        }
        if (child.children.any { isShrinkCrossAxisChild(it) } && child.styleSnapshot.width == null) {
            return false
        }
        val prefix = child.componentClassPrefix.lowercase()
        if (hasIntrinsicReplacedSize(child) || child.tagName.equals("img", ignoreCase = true) || prefix == "img-fluid") {
            return "w-100" in child.styleSnapshot.customClasses || child.styleSnapshot.width != null
        }
        if (prefix == "btn" || prefix == "badge" || prefix == "spinner-border" || prefix == "form-check") {
            return style.display == "block" || "w-100" in child.styleSnapshot.customClasses || child.styleSnapshot.width != null
        }
        return true
    }

    private fun resolveGapPx(
        node: AlienWidgetNode,
        isHorizontal: Boolean = false,
        style: AlienResolvedVisualStyle = node.resolveVisualStyle()
    ): Int {
        val directionalGap = if (isHorizontal) style.columnGapPx else style.rowGapPx
        if (directionalGap > 0f) return directionalGap.roundToInt()
        if (style.gapPx > 0f) return style.gapPx.roundToInt()
        for (cls in node.styleSnapshot.customClasses) {
            if (cls.startsWith("gap-")) {
                val token = cls.removePrefix("gap-")
                return when (token) {
                    "0" -> 0
                    "1" -> 4
                    "2" -> 8
                    "3" -> 16
                    "4" -> 24
                    "5" -> 48
                    else -> 8
                }
            }
        }
        return node.layoutKind.defaultStackGapPx
    }

    private fun resolveViewportWidth(node: AlienWidgetNode): Int =
        (node.session?.viewportWidth?.takeIf { it > 0 } ?: currentViewportWidthPx).coerceAtLeast(1)

    internal fun resolveBootstrapColSpan(child: AlienWidgetNode, viewportWidthPx: Int): Int? {
        val classes = child.styleSnapshot.customClasses
        if (classes.isEmpty()) return null
        var resolvedSpan: Int? = null
        var hasEqualWidthCol = false
        for ((bpPrefix, minWidthPx) in BOOTSTRAP_COL_BREAKPOINTS) {
            if (viewportWidthPx < minWidthPx) continue
            val bareClass = if (bpPrefix.isEmpty()) "col" else "col-${bpPrefix.removeSuffix("-")}"
            if (bareClass in classes) {
                resolvedSpan = null
                hasEqualWidthCol = true
            }
            val spanPrefix = "col-$bpPrefix"
            for (n in 1..12) {
                if ("$spanPrefix$n" in classes) {
                    resolvedSpan = n
                }
            }
            if ("${spanPrefix}auto" in classes) {
                resolvedSpan = null
                hasEqualWidthCol = true
            }
        }
        if (resolvedSpan != null) return resolvedSpan
        if (hasEqualWidthCol) return null
        return null
    }

    internal fun resolveCssDimensionPx(raw: String?, availablePx: Int, fontSizePx: Float): Int? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.replace("!important", "").trim().lowercase()
        if (cleaned == "auto" || cleaned == "none") return null
        return AlienCssStyleResolver.parseLengthPx(
            raw = cleaned,
            fontSizePx = fontSizePx,
            percentBasePx = availablePx.toFloat(),
            viewportWidthPx = currentViewportWidthPx.toFloat(),
            viewportHeightPx = currentViewportHeightPx.toFloat(),
            rootFontSizePx = currentRootFontSizePx
        )?.roundToInt()?.coerceAtLeast(0)
    }

    internal fun resolveSignedCssDimensionPx(raw: String?, availablePx: Int, fontSizePx: Float): Int? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.replace("!important", "").trim().lowercase()
        if (cleaned == "auto" || cleaned == "none") return null
        return AlienCssStyleResolver.parseLengthPx(
            raw = cleaned,
            fontSizePx = fontSizePx,
            percentBasePx = availablePx.toFloat(),
            viewportWidthPx = currentViewportWidthPx.toFloat(),
            viewportHeightPx = currentViewportHeightPx.toFloat(),
            rootFontSizePx = currentRootFontSizePx
        )?.roundToInt()
    }
}
