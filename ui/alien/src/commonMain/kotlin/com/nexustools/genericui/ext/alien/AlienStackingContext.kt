package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferCompositeOperation

/**
 * CSS2.1 Appendix E / CSS Compositing Stacking Context tree builder for [AlienRepaintManager].
 *
 * Groups rendered nodes into explicit stacking contexts and emits paint layers strictly in W3C
 * CSS2.1 Appendix E painting order:
 * 1. Background & borders of the stacking context owner,
 * 2. Child stacking contexts with negative `z-index` (sorted ascending, DOM order tie-break),
 * 3. In-flow non-positioned block descendants,
 * 4. Non-positioned floating descendants,
 * 5. In-flow non-positioned inline-level descendants,
 * 6. Positioned non-stacking-context descendants (`z-index: auto`),
 * 7. Child stacking contexts with `z-index >= 0` (sorted ascending, DOM order tie-break).
 */
internal object AlienStackingContext {

    enum class PaintBucket {
        NEGATIVE_Z,
        BLOCK,
        FLOAT,
        INLINE,
        POSITIONED_OR_ZERO_Z,
        POSITIVE_Z
    }

    data class PaintEntry(
        val node: AlienWidgetNode,
        val style: AlienResolvedVisualStyle,
        val bucket: PaintBucket,
        val orderIndex: Int,
        val createsStackingContext: Boolean
    )

    fun createsStackingContext(node: AlienWidgetNode, style: AlienResolvedVisualStyle): Boolean {
        if (node.parent == null) return true
        val pos = style.position
        val hasExplicitZ = style.zIndex != 0 || node.computedStyle?.zIndex != null
        if ((pos == "relative" || pos == "absolute") && hasExplicitZ) return true
        if (pos == "fixed" || pos == "sticky") return true
        val parentDisp = node.parent?.resolveVisualStyle()?.display
        if ((parentDisp == "flex" || parentDisp == "inline-flex" || parentDisp == "grid" || parentDisp == "inline-grid") && hasExplicitZ) {
            return true
        }
        val filterOpacity = style.filter?.opacity?.coerceIn(0f, 1f) ?: 1f
        if (style.opacity * filterOpacity < 0.999f) return true
        if (!style.transform.isIdentity) return true
        if (style.filter?.hasActiveEffects == true) return true
        if (style.backdropFilter?.hasActiveEffects == true) return true
        if (style.mixBlendMode != ImageBufferCompositeOperation.SOURCE_OVER) return true
        if (style.isolationIsolate) return true
        return false
    }

    fun needsOffscreenGroupBuffer(node: AlienWidgetNode, style: AlienResolvedVisualStyle, effectiveOpacity: Float): Boolean {
        if (node.isUnderlayExtensionSlot) return false
        if (style.filter?.hasActiveEffects == true) return true
        if (style.mixBlendMode != ImageBufferCompositeOperation.SOURCE_OVER) return true
        if (effectiveOpacity < 0.999f && node.children.isNotEmpty()) return true
        return false
    }

    /**
     * Collects ordered paint entries for direct children inside the current stacking context,
     * partitioning them into Appendix E buckets cleanly.
     */
    fun partitionChildren(children: List<AlienWidgetNode>): List<PaintEntry> {
        if (children.isEmpty()) return emptyList()
        val negZ = mutableListOf<PaintEntry>()
        val blocks = mutableListOf<PaintEntry>()
        val floats = mutableListOf<PaintEntry>()
        val inlines = mutableListOf<PaintEntry>()
        val posOrZeroZ = mutableListOf<PaintEntry>()
        val posZ = mutableListOf<PaintEntry>()

        for ((idx, child) in children.withIndex()) {
            if (!child.visible || child.suppressVisualPaintForZeroClip) continue
            val cs = child.resolveVisualStyle()
            if (cs.display == "none") continue
            val isSc = createsStackingContext(child, cs)
            val bucket = when {
                isSc && cs.zIndex < 0 -> PaintBucket.NEGATIVE_Z
                isSc && cs.zIndex > 0 -> PaintBucket.POSITIVE_Z
                isSc || cs.position == "absolute" || cs.position == "relative" -> PaintBucket.POSITIONED_OR_ZERO_Z
                cs.floatMode == "left" || cs.floatMode == "right" -> PaintBucket.FLOAT
                cs.display == "inline" || cs.display == "inline-block" || cs.display == "inline-flex" || cs.display == "inline-grid" ->
                    PaintBucket.INLINE
                else -> PaintBucket.BLOCK
            }
            val entry = PaintEntry(child, cs, bucket, idx, isSc)
            when (bucket) {
                PaintBucket.NEGATIVE_Z -> negZ.add(entry)
                PaintBucket.BLOCK -> blocks.add(entry)
                PaintBucket.FLOAT -> floats.add(entry)
                PaintBucket.INLINE -> inlines.add(entry)
                PaintBucket.POSITIONED_OR_ZERO_Z -> posOrZeroZ.add(entry)
                PaintBucket.POSITIVE_Z -> posZ.add(entry)
            }
        }

        negZ.sortWith(compareBy<PaintEntry> { it.style.zIndex }.thenBy { it.orderIndex })
        posZ.sortWith(compareBy<PaintEntry> { it.style.zIndex }.thenBy { it.orderIndex })

        val ordered = ArrayList<PaintEntry>(negZ.size + blocks.size + floats.size + inlines.size + posOrZeroZ.size + posZ.size)
        ordered.addAll(negZ)
        ordered.addAll(blocks)
        ordered.addAll(floats)
        ordered.addAll(inlines)
        ordered.addAll(posOrZeroZ)
        ordered.addAll(posZ)
        return ordered
    }
}
