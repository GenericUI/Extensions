package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.geometry.Rect
import kotlin.math.max

/**
 * Structured container arrangement delegate attached to specialized container [AlienWidgetNode]s
 * (such as multi-column `LazyGrid`s or 2-pane `SplitPane`s) so [AlienLayoutEngine] arranges children
 * via a structured trait rather than switching on raw `componentClassPrefix` strings.
 */
interface AlienContainerLayoutDelegate {

    /**
     * Attempts to arrange [flowChildren] inside the content rectangle (`contentX`, `contentY`,
     * `contentW`, `contentH`). Returns `true` when this delegate handled arrangement or `false` to
     * fall back to the default layout pass.
     */
    fun arrangeChildren(
        node: AlienWidgetNode,
        flowChildren: List<AlienWidgetNode>,
        contentX: Int,
        contentY: Int,
        contentW: Int,
        contentH: Int,
        gapPx: Int,
        isHorizontal: Boolean,
        arrangeChild: (AlienWidgetNode, Rect) -> Unit
    ): Boolean

    companion object {
        /**
         * Returns the built-in [AlienContainerLayoutDelegate] for [kind], or `null` when default
         * block/flex/grid/table flow layout applies.
         */
        fun defaultFor(kind: AlienLayoutKind): AlienContainerLayoutDelegate? = when (kind) {
            AlienLayoutKind.LAZY_GRID -> LazyGridContainerLayoutDelegate
            AlienLayoutKind.SPLIT_PANE -> SplitPaneContainerLayoutDelegate
            else -> null
        }
    }
}

internal object LazyGridContainerLayoutDelegate : AlienContainerLayoutDelegate {
    override fun arrangeChildren(
        node: AlienWidgetNode,
        flowChildren: List<AlienWidgetNode>,
        contentX: Int,
        contentY: Int,
        contentW: Int,
        contentH: Int,
        gapPx: Int,
        isHorizontal: Boolean,
        arrangeChild: (AlienWidgetNode, Rect) -> Unit
    ): Boolean {
        if (isHorizontal) return false
        val cols = (node.attributes["data-columns"]?.toIntOrNull() ?: 1).coerceAtLeast(1)
        if (cols <= 1) return false

        val totalGapW = gapPx * (cols - 1).coerceAtLeast(0)
        val colW = ((contentW - totalGapW) / cols).coerceAtLeast(1)
        var rowY = contentY
        var idx = 0
        while (idx < flowChildren.size) {
            val rowEnd = (idx + cols).coerceAtMost(flowChildren.size)
            var rowH = 34
            for (c in idx until rowEnd) {
                rowH = max(rowH, flowChildren[c].measuredSize.height)
            }
            for (c in idx until rowEnd) {
                val colIdx = c - idx
                val cellX = contentX + colIdx * (colW + gapPx)
                arrangeChild(flowChildren[c], Rect(cellX, rowY, colW, rowH))
            }
            rowY += rowH + gapPx
            idx = rowEnd
        }
        return true
    }
}

internal object SplitPaneContainerLayoutDelegate : AlienContainerLayoutDelegate {
    override fun arrangeChildren(
        node: AlienWidgetNode,
        flowChildren: List<AlienWidgetNode>,
        contentX: Int,
        contentY: Int,
        contentW: Int,
        contentH: Int,
        gapPx: Int,
        isHorizontal: Boolean,
        arrangeChild: (AlienWidgetNode, Rect) -> Unit
    ): Boolean {
        if (flowChildren.size != 2) return false
        val ratio = (node.attributes["data-divider-ratio"]?.toFloatOrNull() ?: 0.5f).coerceIn(0.05f, 0.95f)
        val dividerSize = 6
        if (isHorizontal) {
            val firstW = ((contentW - dividerSize) * ratio).toInt().coerceAtLeast(0)
            val secondW = (contentW - dividerSize - firstW).coerceAtLeast(0)
            arrangeChild(flowChildren[0], Rect(contentX, contentY, firstW, contentH))
            arrangeChild(flowChildren[1], Rect(contentX + firstW + dividerSize, contentY, secondW, contentH))
        } else {
            val firstH = ((contentH - dividerSize) * ratio).toInt().coerceAtLeast(0)
            val secondH = (contentH - dividerSize - firstH).coerceAtLeast(0)
            arrangeChild(flowChildren[0], Rect(contentX, contentY, contentW, firstH))
            arrangeChild(flowChildren[1], Rect(contentX, contentY + firstH + dividerSize, contentW, secondH))
        }
        return true
    }
}
