package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuContext2DBackend
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuImageBuffer
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer2DContext
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferCompositeOperation
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.css.CssTransformOp
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Coordinates dirty-region tracking ([AlienUpdateRegionTracker]), CSS transition/animation stepping
 * ([AlienTransitionAnimator]), layout passes ([AlienLayoutEngine]), transparent hole cutting for
 * underlay native/extension widgets, and hierarchical dirty-region repaints onto [AlienRenderSession.canvas2D].
 */
class AlienRepaintManager(
    val updateTracker: AlienUpdateRegionTracker = AlienUpdateRegionTracker()
) {
    var repaintFrameCount: Long = 0L
        private set

    var lastRepaintedRegions: List<Rect> = emptyList()
        private set

    fun markDirty(rect: Rect, padPx: Int = 4) {
        updateTracker.markDirty(rect, padPx)
    }

    fun markFullViewportDirty() {
        updateTracker.markFullViewportDirty()
    }

    private class PaintPointTrace(
        val x: Int,
        val y: Int,
        val events: MutableList<String> = ArrayList(),
        val bufferOffsetX: Int = 0,
        val bufferOffsetY: Int = 0
    ) {
        fun samplePixel(ctx: ImageBuffer2DContext): RgbaColor? {
            val px = x - bufferOffsetX
            val py = y - bufferOffsetY
            return if (px in 0 until ctx.width && py in 0 until ctx.height) {
                ctx.imageBuffer.getPixel(px, py)
            } else {
                null
            }
        }
    }

    /**
     * Traces all paint and skip decisions affecting the single canvas pixel `(x, y)` on [session]
     * without modifying [repaintFrameCount], [lastRepaintedRegions], swap count, or the rendered pixel buffer.
     */
    fun tracePaintAt(session: AlienRenderSession, x: Int, y: Int): String {
        val ctx = session.canvas2D.getContext()
        if (x !in 0 until ctx.width || y !in 0 until ctx.height) {
            return "oob(${ctx.width}x${ctx.height})"
        }

        val trace = PaintPointTrace(x = x, y = y)
        val startedPass = session.activeStylePassId < 0L
        if (startedPass) session.beginStylePass()
        val origPx = ctx.imageBuffer.getPixel(x, y)
        var finalPx = origPx
        try {
            val rootStyle = session.rootNode.resolveVisualStyle()
            val transparentUnstyledRoot = session.offscreenOnly && !session.hasBootstrapStyleSheet
            paintDirtyRegion(
                ctx = ctx,
                region = Rect(x, y, 1, 1),
                rootStyle = rootStyle,
                rootNode = session.rootNode,
                transparentUnstyledRoot = transparentUnstyledRoot,
                trace = trace
            )
            finalPx = ctx.imageBuffer.getPixel(x, y)
        } finally {
            ctx.imageBuffer.setPixel(x, y, origPx)
            if (startedPass) session.endStylePass()
        }

        val header = "pt=($x,$y) finalPx=${formatRgba(finalPx)}"
        if (trace.events.isEmpty()) return header
        val sb = StringBuilder(header)
        val maxChars = 2400
        for (i in trace.events.indices) {
            val line = trace.events[i]
            if (sb.length + 1 + line.length > maxChars) {
                val remaining = trace.events.size - i
                val suffix = "\n...(+${remaining} more)"
                if (sb.length + suffix.length <= maxChars) {
                    sb.append(suffix)
                }
                break
            }
            sb.append('\n').append(line)
        }
        return sb.toString()
    }

    private fun formatRgba(c: RgbaColor): String = "rgba(${c.r},${c.g},${c.b},${c.a})"

    private fun formatHexRgba(c: RgbaColor?): String = c?.toHex(includeAlpha = true) ?: "oob"

    private fun formatClasses(node: AlienWidgetNode): String =
        node.styleSnapshot.customClasses.take(3).joinToString(".")

    private fun formatNodeSummary(node: AlienWidgetNode, zIndex: Int): String =
        "tag=${node.tagName} cls=${formatClasses(node)} b=[${node.bounds.x},${node.bounds.y},${node.bounds.width},${node.bounds.height}] z=$zIndex"

    private fun formatPaintEvent(
        node: AlienWidgetNode,
        style: AlienResolvedVisualStyle,
        beforePx: RgbaColor?,
        afterPx: RgbaColor?,
        prefix: String = "PAINT"
    ): String =
        "$prefix ${formatNodeSummary(node, style.zIndex)} bg=${style.backgroundColor.toHex(includeAlpha = true)} cPaint=${node.customPaint != null} px=${formatHexRgba(beforePx)}->${formatHexRgba(afterPx)}"

    private fun subtreeContainsPoint(node: AlienWidgetNode, x: Int, y: Int): Boolean {
        for (child in node.children) {
            if (child.bounds.contains(x, y) || subtreeContainsPoint(child, x, y)) {
                return true
            }
        }
        return false
    }

    private fun tracePartitionSkippedChildren(children: List<AlienWidgetNode>, trace: PaintPointTrace) {
        for (child in children) {
            if (!child.visible || child.suppressVisualPaintForZeroClip) {
                if (child.bounds.contains(trace.x, trace.y) || child.lastResolvedVisualStyle?.transform?.isIdentity == false) {
                    val reason = if (child.suppressVisualPaintForZeroClip) "skip:zeroClip" else "skip:notVisible"
                    trace.events.add("$reason ${formatNodeSummary(child, child.lastResolvedVisualStyle?.zIndex ?: 0)}")
                }
                continue
            }
            val cs = child.resolveVisualStyle()
            if (cs.display == "none" && (child.bounds.contains(trace.x, trace.y) || !cs.transform.isIdentity)) {
                trace.events.add("skip:displayNone ${formatNodeSummary(child, cs.zIndex)}")
            }
        }
    }

    /**
     * Steps active CSS transitions/animations by [deltaMs], performs layout if needed, and repaints
     * only the coalesced dirty regions on [session]'s `Canvas2D`.
     */
    fun stepAnimationsAndRepaint(session: AlienRenderSession, deltaMs: Float = 16.67f): List<Rect> {
        val ctx = session.canvas2D.getContext()
        if (ctx.width > 0 && ctx.height > 0 &&
            (ctx.width != session.viewportWidth || ctx.height != session.viewportHeight)
        ) {
            session.resizeViewport(ctx.width, ctx.height)
        }

        // 1. Step transitions and continuous animations across the AlienWidgetNode tree
        val startedStepPass = session.activeStylePassId < 0L
        if (startedStepPass) session.beginStylePass()
        try {
            stepNodeAnimationsRecursive(session.rootNode, deltaMs.coerceAtLeast(0f))
        } finally {
            if (startedStepPass) session.endStylePass()
        }

        // 2. Run layout pass if tree structure or preferred sizes changed
        if (session.isLayoutDirty) {
            session.layoutEngine.performLayout(
                root = session.rootNode,
                viewportWidth = session.viewportWidth,
                viewportHeight = session.viewportHeight,
                updateTracker = updateTracker
            )
            session.isLayoutDirty = false
        }

        // 3. Drain coalesced dirty rectangles
        val regions = updateTracker.drainDirtyRegions(session.viewportWidth, session.viewportHeight)
        if (regions.isEmpty()) {
            lastRepaintedRegions = emptyList()
            return emptyList()
        }

        val startedPass = session.activeStylePassId < 0L
        if (startedPass) session.beginStylePass()
        try {
            val rootStyle = session.rootNode.resolveVisualStyle()

            val transparentUnstyledRoot = session.offscreenOnly && !session.hasBootstrapStyleSheet

            for (region in regions) {
                paintDirtyRegion(ctx, region, rootStyle, session.rootNode, transparentUnstyledRoot)
            }
        } finally {
            if (startedPass) session.endStylePass()
        }

        session.canvas2D.swapBuffers()
        repaintFrameCount++
        lastRepaintedRegions = regions
        return regions
    }

    private fun stepNodeAnimationsRecursive(node: AlienWidgetNode, deltaMs: Float) {
        if (!node.visible) return
        node.resolveVisualStyle()
        val changed = node.transitionAnimator.step(
            deltaMs = deltaMs,
            hasContinuousAnimation = node.hasContinuousAnimation
        )
        if (changed) {
            updateTracker.markDirty(node.bounds, padPx = 6)
        }
        for (child in node.children) {
            stepNodeAnimationsRecursive(child, deltaMs)
        }
    }

    private fun paintDirtyRegion(
        ctx: ImageBuffer2DContext,
        region: Rect,
        rootStyle: AlienResolvedVisualStyle,
        rootNode: AlienWidgetNode,
        transparentUnstyledRoot: Boolean = false,
        trace: PaintPointTrace? = null
    ) {
        ctx.save()
        try {
            ctx.beginPath()
            ctx.moveTo(region.x.toFloat(), region.y.toFloat())
            ctx.lineTo(region.right.toFloat(), region.y.toFloat())
            ctx.lineTo(region.right.toFloat(), region.bottom.toFloat())
            ctx.lineTo(region.x.toFloat(), region.bottom.toFloat())
            ctx.closePath()
            ctx.clip()

            // Clear region and paint default body background unless root specifies a custom background
            ctx.clearRect(region.x.toFloat(), region.y.toFloat(), region.width.toFloat(), region.height.toFloat())
            val skipUnstyledRootFill =
                transparentUnstyledRoot &&
                    rootStyle.backgroundColor.a == 0 &&
                    rootStyle.backgroundImageUrl.isNullOrBlank()
            if (!skipUnstyledRootFill) {
                val baseBg = when {
                    rootStyle.backgroundColor.a > 0 -> rootStyle.backgroundColor
                    rootNode.layoutKind == AlienLayoutKind.ROOT ||
                        rootNode.tagName.equals("genericui:app", ignoreCase = true) ||
                        rootNode.tagName.equals("genericui:fragment", ignoreCase = true) ||
                        !rootStyle.backgroundImageUrl.isNullOrBlank() -> RgbaColor.BLACK
                    rootStyle.darkTheme -> AlienBootstrapThemeTokens.BODY_BG_DARK
                    else -> AlienBootstrapThemeTokens.BODY_BG_LIGHT
                }
                if (trace != null) {
                    trace.events.add("ROOT_BG bg=${formatHexRgba(baseBg)}")
                }
                ctx.setFillColor(baseBg)
                ctx.fillRect(region.x.toFloat(), region.y.toFloat(), region.width.toFloat(), region.height.toFloat())
            } else if (trace != null) {
                trace.events.add("ROOT_BG bg=transparent")
            }

            paintNodeHierarchy(ctx, rootNode, region, inheritedOpacity = 1f, trace = trace)
        } finally {
            ctx.restore()
        }
    }

    private fun paintNodeHierarchy(
        ctx: ImageBuffer2DContext,
        node: AlienWidgetNode,
        clipRegion: Rect,
        inheritedOpacity: Float,
        trace: PaintPointTrace? = null
    ) {
        val isRoot = node.parent == null
        if (!node.visible || node.suppressVisualPaintForZeroClip) {
            if (trace != null && (isRoot || node.bounds.contains(trace.x, trace.y) || node.lastResolvedVisualStyle?.transform?.isIdentity == false)) {
                val reason = if (node.suppressVisualPaintForZeroClip) "skip:zeroClip" else "skip:notVisible"
                trace.events.add("$reason ${formatNodeSummary(node, node.lastResolvedVisualStyle?.zIndex ?: 0)}")
            }
            return
        }
        val style = node.resolveVisualStyle()
        val transform = style.transform
        val hasTransformNonIdentity = !transform.isIdentity
        val relevant = trace != null && (isRoot || node.bounds.contains(trace.x, trace.y) || hasTransformNonIdentity)
        if (style.display == "none") {
            if (relevant) {
                trace!!.events.add("skip:displayNone ${formatNodeSummary(node, style.zIndex)}")
            }
            return
        }

        val filterOpacity = style.filter?.opacity?.coerceIn(0f, 1f) ?: 1f
        val effectiveOpacity = (style.opacity * filterOpacity * inheritedOpacity).coerceIn(0f, 1f)
        if (effectiveOpacity <= 0.001f) {
            if (relevant) {
                trace!!.events.add("skip:opacity=$effectiveOpacity ${formatNodeSummary(node, style.zIndex)}")
            }
            return
        }

        val scale = transform.resolveScale()
        if (scale.first == 0f || scale.second == 0f) {
            if (relevant) {
                trace!!.events.add("skip:scale=$scale ${formatNodeSummary(node, style.zIndex)}")
            }
            return
        }

        // If this node is an underlay slot (`UnalienContainer` or extension widget below the Canvas2D):
        if (node.isUnderlayExtensionSlot) {
            if (relevant) {
                trace!!.events.add("skip:underlay ${formatNodeSummary(node, style.zIndex)}")
            }
            if (node.underlayLayerMode == AlienExtensionLayerMode.CUT_TRANSPARENT_HOLE) {
                val holeIntersection = intersectRect(node.bounds, clipRegion)
                if (holeIntersection != null) {
                    AlienBootstrapPainter.cutTransparentHole(ctx, holeIntersection, style.borderRadiusPx)
                }
            }
            if (style.borderWidthPx > 0f && style.borderColor.a > 0) {
                AlienBootstrapPainter.strokeRoundedRect(
                    ctx,
                    node.bounds.x.toFloat(),
                    node.bounds.y.toFloat(),
                    node.bounds.width.toFloat(),
                    node.bounds.height.toFloat(),
                    style.borderRadiusPx
                )
            }
            return
        }

        val needsGroupBuffer = AlienStackingContext.needsOffscreenGroupBuffer(node, style, effectiveOpacity)
        if (needsGroupBuffer && node.bounds.width > 0 && node.bounds.height > 0 && ctx.width > 0 && ctx.height > 0) {
            if (relevant) {
                trace!!.events.add("skip:offscreenGroup ${formatNodeSummary(node, style.zIndex)}")
            }
            paintNodeOffscreenGroup(ctx, node, style, clipRegion, effectiveOpacity, inheritedOpacity, trace = trace)
            return
        }

        ctx.save()
        try {
            if (hasTransformNonIdentity) {
                val isPositioned = style.position == "absolute" || style.position == "fixed"
                val m = transform.toAffineMatrix2D(node.bounds.width.toFloat(), node.bounds.height.toFloat())
                val hasMatrixOp = transform.operations.any { it is CssTransformOp.Matrix }
                // Positioned nodes already have `translate(dx, dy)` applied to `node.bounds` in AlienLayoutEngine
                val tx = if (isPositioned && !hasMatrixOp) 0f else m.tx
                val ty = if (isPositioned && !hasMatrixOp) 0f else m.ty
                val ox = node.bounds.x + (style.transformOriginXPxOffset
                    ?: ((style.transformOriginXPercent / 100f) * node.bounds.width))
                val oy = node.bounds.y + (style.transformOriginYPxOffset
                    ?: ((style.transformOriginYPercent / 100f) * node.bounds.height))
                val hasLinearTransform = m.a != 1f || m.b != 0f || m.c != 0f || m.d != 1f
                if (tx != 0f || ty != 0f || hasLinearTransform) {
                    ctx.translate(ox + tx, oy + ty)
                    if (hasLinearTransform) {
                        ctx.transform(m.a, m.b, m.c, m.d, 0f, 0f)
                    }
                    ctx.translate(-ox, -oy)
                }
            }

            val effectiveStyle = if (effectiveOpacity != style.opacity) {
                style.copy(opacity = effectiveOpacity)
            } else {
                style
            }

            val canPaintSelf = style.visible && (rectsIntersect(node.bounds, clipRegion) || hasTransformNonIdentity)
            if (canPaintSelf) {
                val beforePx = if (relevant) trace!!.samplePixel(ctx) else null

                // Apply CSS `backdrop-filter` onto underlying canvas pixels before painting the node's box surface
                val bf = effectiveStyle.backdropFilter
                if (bf != null && bf.hasActiveEffects && node.bounds.width > 0 && node.bounds.height > 0) {
                    applyBackdropFilterRegion(ctx, node.bounds, effectiveStyle, bf)
                }

                // Paint standard Bootstrap 5.3 box surface (shadow, focus ring, background/gradient, border, outline)
                AlienBootstrapPainter.paintBoxSurface(ctx, node.bounds, effectiveStyle)

                // Paint list marker only for `display: list-item` nodes per W3C CSS Lists L3
                if (effectiveStyle.display == "list-item" &&
                    effectiveStyle.listStyleType != "none"
                ) {
                    AlienBootstrapPainter.paintListMarker(ctx, node.bounds, effectiveStyle, node.listItemIndex)
                }

                // Paint ::before pseudo-element
                effectiveStyle.beforeStyle?.let { bStyle ->
                    AlienBootstrapPainter.paintPseudoElementBox(ctx, node.bounds, bStyle, isAfter = false)
                }

                // Paint component-specific content (or extension widget surface) with opacity + rounded/overflow clipping
                node.customPaint?.let { painter ->
                    ctx.save()
                    try {
                        ctx.setGlobalAlpha(effectiveOpacity)
                        val clipsSelf = effectiveStyle.overflowX != OverflowBehavior.VISIBLE ||
                            effectiveStyle.overflowY != OverflowBehavior.VISIBLE ||
                            effectiveStyle.borderRadiusPx > 0f ||
                            effectiveStyle.cornerRadii != null
                        if (clipsSelf && node.bounds.width > 0 && node.bounds.height > 0) {
                            val radii = AlienBootstrapPainter.resolveCornerRadii(
                                node.bounds.width.toFloat(),
                                node.bounds.height.toFloat(),
                                effectiveStyle
                            )
                            ctx.beginPath()
                            if (radii[0] == radii[1] && radii[1] == radii[2] && radii[2] == radii[3]) {
                                if (radii[0] <= 0.5f) {
                                    ctx.rect(
                                        node.bounds.x.toFloat(),
                                        node.bounds.y.toFloat(),
                                        node.bounds.width.toFloat(),
                                        node.bounds.height.toFloat()
                                    )
                                } else {
                                    ctx.roundRect(
                                        node.bounds.x.toFloat(),
                                        node.bounds.y.toFloat(),
                                        node.bounds.width.toFloat(),
                                        node.bounds.height.toFloat(),
                                        radii[0]
                                    )
                                }
                            } else {
                                ctx.roundRect(
                                    node.bounds.x.toFloat(),
                                    node.bounds.y.toFloat(),
                                    node.bounds.width.toFloat(),
                                    node.bounds.height.toFloat(),
                                    radii[0], radii[1], radii[2], radii[3]
                                )
                            }
                            ctx.clip()
                        }
                        painter(ctx, node.bounds, effectiveStyle)
                    } finally {
                        ctx.restore()
                    }
                }

                if (relevant) {
                    val afterPx = trace!!.samplePixel(ctx)
                    if (beforePx != afterPx || style.backgroundColor.a > 0 || node.customPaint != null) {
                        trace.events.add(formatPaintEvent(node, style, beforePx, afterPx))
                    }
                }
            } else if (relevant) {
                val skipReason = if (!style.visible) "skip:styleInvisible" else "skip:rectNoIntersect"
                trace!!.events.add("$skipReason ${formatNodeSummary(node, style.zIndex)}")
            }

            if (node.children.isNotEmpty()) {
                paintChildrenWithOverflowClip(
                    ctx = ctx,
                    node = node,
                    style = effectiveStyle,
                    clipRegion = clipRegion,
                    childInheritedOpacity = effectiveOpacity,
                    hasTransformNonIdentity = hasTransformNonIdentity,
                    relevant = relevant,
                    trace = trace
                )
            }

            if (canPaintSelf) {
                val beforeAfterPx = if (relevant) trace!!.samplePixel(ctx) else null
                AlienScrollbarPainter.shared.paintScrollbars(ctx, node, effectiveStyle)
                effectiveStyle.afterStyle?.let { aStyle ->
                    AlienBootstrapPainter.paintPseudoElementBox(ctx, node.bounds, aStyle, isAfter = true)
                }
                if (relevant) {
                    val afterAfterPx = trace!!.samplePixel(ctx)
                    if (beforeAfterPx != afterAfterPx) {
                        trace.events.add(formatPaintEvent(node, style, beforeAfterPx, afterAfterPx, prefix = "PAINT_AFTER"))
                    }
                }
            }
        } finally {
            ctx.restore()
        }
    }

    private fun paintChildrenWithOverflowClip(
        ctx: ImageBuffer2DContext,
        node: AlienWidgetNode,
        style: AlienResolvedVisualStyle,
        clipRegion: Rect,
        childInheritedOpacity: Float,
        hasTransformNonIdentity: Boolean,
        relevant: Boolean,
        trace: PaintPointTrace?
    ) {
        val clipsX = style.overflowX != OverflowBehavior.VISIBLE
        val clipsY = style.overflowY != OverflowBehavior.VISIBLE
        val hasOverflowClip = clipsX || clipsY

        var clipLeft = 0f
        var clipTop = 0f
        var clipRight = 0f
        var clipBottom = 0f
        var childClipRegion: Rect? = clipRegion

        if (hasOverflowClip) {
            clipLeft = if (clipsX) node.bounds.x.toFloat() else min(0f, clipRegion.x.toFloat())
            clipTop = if (clipsY) node.bounds.y.toFloat() else min(0f, clipRegion.y.toFloat())
            clipRight = if (clipsX) node.bounds.right.toFloat() else ctx.width.toFloat().coerceAtLeast(clipRegion.right.toFloat())
            clipBottom = if (clipsY) node.bounds.bottom.toFloat() else ctx.height.toFloat().coerceAtLeast(clipRegion.bottom.toFloat())

            if (clipRight <= clipLeft || clipBottom <= clipTop) {
                childClipRegion = null
            } else if (!hasTransformNonIdentity) {
                val x0 = if (clipsX) max(clipRegion.x, node.bounds.x) else clipRegion.x
                val y0 = if (clipsY) max(clipRegion.y, node.bounds.y) else clipRegion.y
                val x1 = if (clipsX) min(clipRegion.right, node.bounds.right) else clipRegion.right
                val y1 = if (clipsY) min(clipRegion.bottom, node.bounds.bottom) else clipRegion.bottom
                childClipRegion = if (x1 > x0 && y1 > y0) Rect(x0, y0, x1 - x0, y1 - y0) else null
            }
        }

        if (childClipRegion == null) {
            if (trace != null && (relevant || subtreeContainsPoint(node, trace.x, trace.y))) {
                trace.events.add("skip:childClipEmpty ${formatNodeSummary(node, style.zIndex)}")
            }
            return
        }

        var savedOverflowClip = false
        try {
            if (hasOverflowClip) {
                ctx.save()
                savedOverflowClip = true
                val cw = clipRight - clipLeft
                val ch = clipBottom - clipTop
                val radii = if (clipsX && clipsY) AlienBootstrapPainter.resolveCornerRadii(cw, ch, style) else FloatArray(4)
                ctx.beginPath()
                if (radii.any { it > 0.5f }) {
                    ctx.roundRect(clipLeft, clipTop, cw, ch, radii[0], radii[1], radii[2], radii[3])
                } else {
                    ctx.rect(clipLeft, clipTop, cw, ch)
                }
                ctx.clip()
            }

            if (trace != null) {
                tracePartitionSkippedChildren(node.children, trace)
            }
            val orderedEntries = AlienStackingContext.partitionChildren(node.children)
            for (entry in orderedEntries) {
                paintNodeHierarchy(ctx, entry.node, childClipRegion, childInheritedOpacity, trace = trace)
            }
        } finally {
            if (savedOverflowClip) {
                ctx.restore()
            }
        }
    }

    private fun paintNodeOffscreenGroup(
        parentCtx: ImageBuffer2DContext,
        node: AlienWidgetNode,
        style: AlienResolvedVisualStyle,
        clipRegion: Rect,
        effectiveOpacity: Float,
        inheritedOpacity: Float,
        trace: PaintPointTrace? = null
    ) {
        val blurRadius = style.filter?.blur?.resolvePx(style.fontSizePx, 16f, 0f) ?: 0f
        val blurPad = ceil(blurRadius * 2.5f).toInt().coerceIn(0, 64)
        val rawX0 = max(clipRegion.x - blurPad, min(node.bounds.x, clipRegion.x) - blurPad).coerceIn(0, parentCtx.width - 1)
        val rawY0 = max(clipRegion.y - blurPad, min(node.bounds.y, clipRegion.y) - blurPad).coerceIn(0, parentCtx.height - 1)
        val rawX1 = min(clipRegion.right + blurPad, parentCtx.width).coerceAtLeast(rawX0 + 1)
        val rawY1 = min(clipRegion.bottom + blurPad, parentCtx.height).coerceAtLeast(rawY0 + 1)
        val groupW = (rawX1 - rawX0).coerceIn(1, 2048)
        val groupH = (rawY1 - rawY0).coerceIn(1, 2048)

        val offBuf = DefaultCpuImageBuffer(groupW, groupH)
        val offCtx = DefaultCpuContext2DBackend(offBuf)
        offCtx.save()
        try {
            offCtx.translate(-rawX0.toFloat(), -rawY0.toFloat())

            // Render owner + subtree cleanly with local opacity=1 so group opacity/filter/mix-blend applies once
            val localStyle = style.copy(
                opacity = 1.0f,
                filter = null,
                backdropFilter = null,
                mixBlendMode = ImageBufferCompositeOperation.SOURCE_OVER
            )
            val localBoundsRect = Rect(rawX0, rawY0, groupW, groupH)
            val bf = style.backdropFilter
            if (bf != null && bf.hasActiveEffects) {
                applyBackdropFilterRegion(parentCtx, node.bounds, style, bf)
            }
            val groupTrace = trace?.let {
                PaintPointTrace(
                    x = it.x,
                    y = it.y,
                    events = it.events,
                    bufferOffsetX = rawX0,
                    bufferOffsetY = rawY0
                )
            }
            paintSingleLocalSubtree(offCtx, node, localStyle, localBoundsRect, trace = groupTrace)
        } finally {
            offCtx.restore()
        }

        val filteredBuf = style.filter?.let { f ->
            if (f.hasActiveEffects) f.applyToImageBuffer(offBuf) else offBuf
        } ?: offBuf

        val relevant = trace != null && (node.parent == null || node.bounds.contains(trace.x, trace.y) || !style.transform.isIdentity)
        val beforeDrawPx = if (relevant) trace!!.samplePixel(parentCtx) else null
        parentCtx.save()
        try {
            parentCtx.setGlobalAlpha((style.opacity * (style.filter?.opacity ?: 1f) * inheritedOpacity).coerceIn(0f, 1f))
            parentCtx.setGlobalCompositeOperation(style.mixBlendMode)
            parentCtx.drawImage(filteredBuf, rawX0.toFloat(), rawY0.toFloat())
        } finally {
            parentCtx.restore()
        }
        if (relevant) {
            val afterDrawPx = trace!!.samplePixel(parentCtx)
            trace.events.add(
                "OFFSCREEN_BLIT ${formatNodeSummary(node, style.zIndex)} px=${formatHexRgba(beforeDrawPx)}->${formatHexRgba(afterDrawPx)}"
            )
        }
    }

    private fun paintSingleLocalSubtree(
        ctx: ImageBuffer2DContext,
        node: AlienWidgetNode,
        localStyle: AlienResolvedVisualStyle,
        clipRegion: Rect,
        trace: PaintPointTrace? = null
    ) {
        val isRoot = node.parent == null
        val hasTransformNonIdentity = !localStyle.transform.isIdentity
        val relevant = trace != null && (isRoot || node.bounds.contains(trace.x, trace.y) || hasTransformNonIdentity)
        if (!node.visible || node.suppressVisualPaintForZeroClip) {
            if (relevant) {
                val reason = if (node.suppressVisualPaintForZeroClip) "skip:zeroClip" else "skip:notVisible"
                trace!!.events.add("$reason ${formatNodeSummary(node, localStyle.zIndex)}")
            }
            return
        }
        ctx.save()
        try {
            if (hasTransformNonIdentity) {
                val isPositioned = localStyle.position == "absolute" || localStyle.position == "fixed"
                val m = localStyle.transform.toAffineMatrix2D(node.bounds.width.toFloat(), node.bounds.height.toFloat())
                val hasMatrixOp = localStyle.transform.operations.any { it is CssTransformOp.Matrix }
                val tx = if (isPositioned && !hasMatrixOp) 0f else m.tx
                val ty = if (isPositioned && !hasMatrixOp) 0f else m.ty
                val ox = node.bounds.x + (localStyle.transformOriginXPxOffset
                    ?: ((localStyle.transformOriginXPercent / 100f) * node.bounds.width))
                val oy = node.bounds.y + (localStyle.transformOriginYPxOffset
                    ?: ((localStyle.transformOriginYPercent / 100f) * node.bounds.height))
                val hasLinearTransform = m.a != 1f || m.b != 0f || m.c != 0f || m.d != 1f
                if (tx != 0f || ty != 0f || hasLinearTransform) {
                    ctx.translate(ox + tx, oy + ty)
                    if (hasLinearTransform) ctx.transform(m.a, m.b, m.c, m.d, 0f, 0f)
                    ctx.translate(-ox, -oy)
                }
            }
            val canPaintSelf = localStyle.visible && (rectsIntersect(node.bounds, clipRegion) || hasTransformNonIdentity)
            if (canPaintSelf) {
                val beforePx = if (relevant) trace!!.samplePixel(ctx) else null
                AlienBootstrapPainter.paintBoxSurface(ctx, node.bounds, localStyle)
                localStyle.beforeStyle?.let { AlienBootstrapPainter.paintPseudoElementBox(ctx, node.bounds, it, isAfter = false) }
                node.customPaint?.let { painter ->
                    ctx.save()
                    try {
                        painter(ctx, node.bounds, localStyle)
                    } finally {
                        ctx.restore()
                    }
                }
                if (relevant) {
                    val afterPx = trace!!.samplePixel(ctx)
                    if (beforePx != afterPx || localStyle.backgroundColor.a > 0 || node.customPaint != null) {
                        trace.events.add(formatPaintEvent(node, localStyle, beforePx, afterPx))
                    }
                }
            } else if (relevant) {
                val skipReason = if (!localStyle.visible) "skip:styleInvisible" else "skip:rectNoIntersect"
                trace!!.events.add("$skipReason ${formatNodeSummary(node, localStyle.zIndex)}")
            }
            if (node.children.isNotEmpty()) {
                paintChildrenWithOverflowClip(
                    ctx = ctx,
                    node = node,
                    style = localStyle,
                    clipRegion = clipRegion,
                    childInheritedOpacity = 1f,
                    hasTransformNonIdentity = hasTransformNonIdentity,
                    relevant = relevant,
                    trace = trace
                )
            }
            if (localStyle.visible) {
                val beforeAfterPx = if (relevant) trace!!.samplePixel(ctx) else null
                AlienScrollbarPainter.shared.paintScrollbars(ctx, node, localStyle)
                localStyle.afterStyle?.let { AlienBootstrapPainter.paintPseudoElementBox(ctx, node.bounds, it, isAfter = true) }
                if (relevant) {
                    val afterAfterPx = trace!!.samplePixel(ctx)
                    if (beforeAfterPx != afterAfterPx) {
                        trace.events.add(formatPaintEvent(node, localStyle, beforeAfterPx, afterAfterPx, prefix = "PAINT_AFTER"))
                    }
                }
            }
        } finally {
            ctx.restore()
        }
    }

    private fun applyBackdropFilterRegion(
        ctx: ImageBuffer2DContext,
        bounds: Rect,
        style: AlienResolvedVisualStyle,
        backdropFilter: com.nexustools.genericui.style.css.CssFilter
    ) {
        val bx = bounds.x.coerceIn(0, ctx.width - 1)
        val by = bounds.y.coerceIn(0, ctx.height - 1)
        val bw = (min(bounds.right, ctx.width) - bx).coerceAtLeast(0)
        val bh = (min(bounds.bottom, ctx.height) - by).coerceAtLeast(0)
        if (bw <= 0 || bh <= 0) return

        val snap = ctx.getImageData(0, 0, ctx.width, ctx.height)
        val radii = AlienBootstrapPainter.resolveCornerRadii(bounds.width.toFloat(), bounds.height.toFloat(), style)
        val filtered = backdropFilter.applyBackdropToImageBufferRegion(
            buffer = snap,
            regionX = bx,
            regionY = by,
            regionWidth = bw,
            regionHeight = bh,
            cornerRadiusPx = radii[0]
        )
        ctx.save()
        try {
            ctx.beginPath()
            if (radii.any { it > 0.5f }) {
                ctx.roundRect(bounds.x.toFloat(), bounds.y.toFloat(), bounds.width.toFloat(), bounds.height.toFloat(), radii[0], radii[1], radii[2], radii[3])
            } else {
                ctx.rect(bounds.x.toFloat(), bounds.y.toFloat(), bounds.width.toFloat(), bounds.height.toFloat())
            }
            ctx.clip()
            ctx.drawImage(filtered, bx.toFloat(), by.toFloat(), bw.toFloat(), bh.toFloat(), bx.toFloat(), by.toFloat(), bw.toFloat(), bh.toFloat())
        } finally {
            ctx.restore()
        }
    }

    private fun rectsIntersect(a: Rect, b: Rect): Boolean =
        a.x < b.right && a.right > b.x && a.y < b.bottom && a.bottom > b.y

    private fun intersectRect(a: Rect, b: Rect): Rect? {
        val x0 = max(a.x, b.x)
        val y0 = max(a.y, b.y)
        val x1 = min(a.right, b.right)
        val y1 = min(a.bottom, b.bottom)
        return if (x1 > x0 && y1 > y0) Rect(x0, y0, x1 - x0, y1 - y0) else null
    }
}
