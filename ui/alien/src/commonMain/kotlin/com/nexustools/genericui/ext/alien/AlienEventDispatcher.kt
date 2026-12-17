package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.css.CssTransformOp
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Reverse Z-order hit-testing, interactive pseudo-state (`:hover`, `:focus`, `:active`) management,
 * and underlay mouse/pointer/wheel passthrough router for an [AlienRenderSession].
 */
class AlienEventDispatcher(
    private val session: AlienRenderSession
) {
    var hoveredNode: AlienWidgetNode? = null
        private set

    var focusedNode: AlienWidgetNode? = null
        private set

    var activePressedNode: AlienWidgetNode? = null
        private set

    /**
     * Maximum pointer travel distance (in pixels) between `pointerDown` and `pointerUp` before a
     * release is treated as a drag gesture rather than a click (`onClick` / `dispatchClickBubble`).
     */
    var dragClickSuppressionThresholdPx: Float = 6f

    data class ScrollbarDispatchResult(
        val handled: Boolean,
        val scrolledNode: AlienWidgetNode? = null
    )

    private var pointerDownX: Float = 0f
    private var pointerDownY: Float = 0f
    private var hasActivePointerDown: Boolean = false
    private var pointerDraggedBeyondThreshold: Boolean = false
    private var activeScrollbarDrag: AlienScrollbarPainter.HitResult? = null
    private var activeScrollbarDragStartPointer: Float = 0f
    private var activeScrollbarDragStartScroll: Int = 0
    private var hoveredScrollbarNode: AlienWidgetNode? = null

    /**
     * Finds the topmost visible, pointer-enabled [AlienWidgetNode] at `(x, y)` in reverse paint order,
     * applying inverse `transform` (`scale`, `rotate`, `translate`, `skew`, `matrix`) and overflow clipping
     * at each level of the hierarchy.
     */
    fun hitTest(x: Float, y: Float): AlienWidgetNode? {
        return hitTestNode(session.rootNode, x, y)
    }

    fun elementFromPoint(x: Float, y: Float): AlienWidgetNode? {
        val hit = hitTest(x, y)
        return if (hit === session.rootNode) null else hit
    }

    private fun hitTestNode(
        node: AlienWidgetNode,
        parentX: Float,
        parentY: Float,
        inheritedPointerEvents: Boolean = true
    ): AlienWidgetNode? {
        if (!node.visible) return null
        val style = node.resolveVisualStyle()
        if (style.display == "none") return null

        val effectivePointerEvents = if (node.tagName == "#text") {
            inheritedPointerEvents
        } else {
            style.pointerEventsEnabled
        }

        val transform = style.transform
        val scale = transform.resolveScale()
        if (scale.first == 0f || scale.second == 0f) return null

        val (localX, localY) = inverseTransformPoint(node, style, transform, parentX, parentY)

        val clipsX = style.overflowX != OverflowBehavior.VISIBLE
        val clipsY = style.overflowY != OverflowBehavior.VISIBLE
        if (clipsX && (localX < node.bounds.x || localX >= node.bounds.right)) {
            return null
        }
        if (clipsY && (localY < node.bounds.y || localY >= node.bounds.bottom)) {
            return null
        }

        // Scrollbars are painted above scrolled children, so hit-test scrollbar tracks before child content.
        if (style.visible && effectivePointerEvents &&
            AlienScrollbarPainter.shared.hitTest(node, style, localX, localY) != null
        ) {
            return node
        }

        if (node.children.isNotEmpty()) {
            val sortedChildren = node.children
                .filter { it.visible }
                .sortedBy { it.resolveVisualStyle().zIndex }
            for (i in sortedChildren.indices.reversed()) {
                val hitChild = hitTestNode(sortedChildren[i], localX, localY, effectivePointerEvents)
                if (hitChild != null) return hitChild
            }
        }

        if (style.visible && effectivePointerEvents && node.bounds.contains(localX.toInt(), localY.toInt())) {
            return node
        }
        return null
    }

    private fun hitTestScrollbar(
        x: Float,
        y: Float
    ): AlienScrollbarPainter.HitResult? = hitTestScrollbarNode(session.rootNode, x, y, inheritedPointerEvents = true)

    private fun hitTestScrollbarNode(
        node: AlienWidgetNode,
        parentX: Float,
        parentY: Float,
        inheritedPointerEvents: Boolean
    ): AlienScrollbarPainter.HitResult? {
        if (!node.visible) return null
        val style = node.resolveVisualStyle()
        if (style.display == "none") return null

        val effectivePointerEvents = if (node.tagName == "#text") {
            inheritedPointerEvents
        } else {
            style.pointerEventsEnabled
        }

        val transform = style.transform
        val scale = transform.resolveScale()
        if (scale.first == 0f || scale.second == 0f) return null

        val (localX, localY) = inverseTransformPoint(node, style, transform, parentX, parentY)

        val clipsX = style.overflowX != OverflowBehavior.VISIBLE
        val clipsY = style.overflowY != OverflowBehavior.VISIBLE
        if (clipsX && (localX < node.bounds.x || localX >= node.bounds.right)) {
            return null
        }
        if (clipsY && (localY < node.bounds.y || localY >= node.bounds.bottom)) {
            return null
        }

        if (style.visible && effectivePointerEvents) {
            AlienScrollbarPainter.shared.hitTest(node, style, localX, localY)?.let { return it }
        }

        if (node.children.isNotEmpty()) {
            val sortedChildren = node.children
                .filter { it.visible }
                .sortedBy { it.resolveVisualStyle().zIndex }
            for (i in sortedChildren.indices.reversed()) {
                val hitChild = hitTestScrollbarNode(sortedChildren[i], localX, localY, effectivePointerEvents)
                if (hitChild != null) return hitChild
            }
        }
        return null
    }

    private fun inverseTransformPoint(
        node: AlienWidgetNode,
        style: AlienResolvedVisualStyle,
        transform: CssTransform,
        px: Float,
        py: Float
    ): Pair<Float, Float> {
        if (transform.isIdentity) return px to py
        val isPositioned = style.position == "absolute" || style.position == "fixed"
        val m = transform.toAffineMatrix2D(node.bounds.width.toFloat(), node.bounds.height.toFloat())
        val hasMatrixOp = transform.operations.any { it is CssTransformOp.Matrix }
        val a = m.a
        val b = m.b
        val c = m.c
        val d = m.d
        val tx = if (isPositioned && !hasMatrixOp) 0f else m.tx
        val ty = if (isPositioned && !hasMatrixOp) 0f else m.ty
        if (tx == 0f && ty == 0f && a == 1f && b == 0f && c == 0f && d == 1f) {
            return px to py
        }
        val det = a * d - b * c
        if (abs(det) < 1e-6f) return Float.NaN to Float.NaN

        val ox = node.bounds.x + (style.transformOriginXPxOffset
            ?: ((style.transformOriginXPercent / 100f) * node.bounds.width))
        val oy = node.bounds.y + (style.transformOriginYPxOffset
            ?: ((style.transformOriginYPercent / 100f) * node.bounds.height))

        val rx = px - (ox + tx)
        val ry = py - (oy + ty)
        val invX = (d * rx - c * ry) / det
        val invY = (-b * rx + a * ry) / det
        return (invX + ox) to (invY + oy)
    }

    /**
     * Returns `true` when `(x, y)` hits an uncovered [AlienWidgetNode.isUnderlayExtensionSlot]
     * (`UnalienContainer` or extension widget below the `Canvas2D`), meaning mouse/pointer/wheel
     * events should pass through the `Canvas2D` to the underlay native component.
     */
    fun isPointPassthroughToUnderlay(x: Float, y: Float): Boolean {
        val hit = hitTest(x, y) ?: return false
        return hit.isUnderlayExtensionSlot
    }

    /**
     * Returns the underlay [AlienWidgetNode] at `(x, y)` if and only if no higher-Z Alien component
     * covers `(x, y)`.
     */
    fun findUncoveredUnderlaySlotAt(x: Float, y: Float): AlienWidgetNode? {
        val hit = hitTest(x, y) ?: return null
        return if (hit.isUnderlayExtensionSlot) hit else null
    }

    fun dispatchScrollbarPointerEvent(
        kind: String,
        x: Float,
        y: Float,
        button: Int = 0
    ): ScrollbarDispatchResult {
        return when (kind.lowercase()) {
            "down", "mousedown", "pointerdown" -> {
                if (button != 0) return ScrollbarDispatchResult(handled = false)
                val sbHit = hitTestScrollbar(x, y) ?: return ScrollbarDispatchResult(handled = false)
                val scrolled = handleScrollbarHitAction(sbHit, x, y)
                session.repaintIfDirty()
                ScrollbarDispatchResult(handled = true, scrolledNode = scrolled)
            }
            "move", "mousemove", "pointermove" -> {
                if (activeScrollbarDrag != null) {
                    val scrolled = handleScrollbarDragMove(x, y)
                    session.repaintIfDirty()
                    ScrollbarDispatchResult(handled = true, scrolledNode = scrolled)
                } else {
                    updateScrollbarHover(x, y)
                    ScrollbarDispatchResult(handled = false)
                }
            }
            "up", "mouseup", "pointerup", "cancel", "pointercancel" -> {
                if (finishScrollbarDrag()) {
                    session.repaintIfDirty()
                    ScrollbarDispatchResult(handled = true)
                } else {
                    ScrollbarDispatchResult(handled = false)
                }
            }
            else -> ScrollbarDispatchResult(handled = false)
        }
    }

    private fun handleScrollbarDragMove(pointerX: Float, pointerY: Float): AlienWidgetNode? {
        val drag = activeScrollbarDrag ?: return null
        val pointerPos = if (drag.axis == AlienScrollbarPainter.Axis.VERTICAL) pointerY else pointerX
        val delta = pointerPos - activeScrollbarDragStartPointer
        val next = AlienScrollbarPainter.shared.computeDragScrollOffset(
            bar = drag.metrics,
            startScrollOffset = activeScrollbarDragStartScroll,
            pointerDeltaPx = delta
        )
        val prevX = drag.node.scrollOffsetX
        val prevY = drag.node.scrollOffsetY
        if (drag.axis == AlienScrollbarPainter.Axis.VERTICAL) {
            drag.node.scrollTo(drag.node.scrollOffsetX, next)
        } else {
            drag.node.scrollTo(next, drag.node.scrollOffsetY)
        }
        return if (drag.node.scrollOffsetX != prevX || drag.node.scrollOffsetY != prevY) drag.node else null
    }

    private fun handleScrollbarHitAction(
        sbHit: AlienScrollbarPainter.HitResult,
        pointerX: Float,
        pointerY: Float
    ): AlienWidgetNode? {
        when (sbHit.part) {
            AlienScrollbarPainter.HitPart.THUMB -> {
                activeScrollbarDrag = sbHit
                activeScrollbarDragStartPointer =
                    if (sbHit.axis == AlienScrollbarPainter.Axis.VERTICAL) pointerY else pointerX
                activeScrollbarDragStartScroll = if (sbHit.axis == AlienScrollbarPainter.Axis.VERTICAL) {
                    sbHit.node.scrollOffsetY
                } else {
                    sbHit.node.scrollOffsetX
                }
                sbHit.node.activeScrollbarDragAxis = sbHit.axis
                sbHit.node.invalidateBounds()
                return null
            }
            AlienScrollbarPainter.HitPart.TRACK_BEFORE,
            AlienScrollbarPainter.HitPart.TRACK_AFTER -> {
                val prevX = sbHit.node.scrollOffsetX
                val prevY = sbHit.node.scrollOffsetY
                val curScroll = if (sbHit.axis == AlienScrollbarPainter.Axis.VERTICAL) prevY else prevX
                val target = AlienScrollbarPainter.shared.computeTrackClickScrollOffset(
                    bar = sbHit.metrics,
                    part = sbHit.part,
                    currentScrollOffset = curScroll
                )
                if (sbHit.axis == AlienScrollbarPainter.Axis.VERTICAL) {
                    sbHit.node.scrollTo(prevX, target)
                } else {
                    sbHit.node.scrollTo(target, prevY)
                }
                return if (sbHit.node.scrollOffsetX != prevX || sbHit.node.scrollOffsetY != prevY) sbHit.node else null
            }
        }
    }

    private fun updateScrollbarHover(pointerX: Float, pointerY: Float) {
        val sbHover = hitTestScrollbar(pointerX, pointerY)
        val prevSbNode = hoveredScrollbarNode
        val nextSbNode = sbHover?.node
        val nextSbAxis = sbHover?.axis
        if (prevSbNode !== nextSbNode || (nextSbNode != null && nextSbNode.hoveredScrollbarAxis != nextSbAxis)) {
            prevSbNode?.let {
                if (it.hoveredScrollbarAxis != null) {
                    it.hoveredScrollbarAxis = null
                    it.invalidateBounds()
                }
            }
            hoveredScrollbarNode = nextSbNode
            if (nextSbNode != null && nextSbNode.hoveredScrollbarAxis != nextSbAxis) {
                nextSbNode.hoveredScrollbarAxis = nextSbAxis
                nextSbNode.invalidateBounds()
            }
        }
    }

    private fun finishScrollbarDrag(): Boolean {
        val activeDrag = activeScrollbarDrag ?: return false
        activeScrollbarDrag = null
        activeDrag.node.activeScrollbarDragAxis = null
        activeDrag.node.invalidateBounds()
        return true
    }

    fun dispatchPointerMove(event: PointerEvent): Boolean {
        if (activeScrollbarDrag != null) {
            handleScrollbarDragMove(event.x, event.y)
            session.repaintIfDirty()
            return true
        }

        if (hasActivePointerDown && !pointerDraggedBeyondThreshold) {
            val dx = event.x - pointerDownX
            val dy = event.y - pointerDownY
            if (sqrt(dx * dx + dy * dy) > dragClickSuppressionThresholdPx) {
                pointerDraggedBeyondThreshold = true
            }
        }

        updateScrollbarHover(event.x, event.y)

        val hit = hitTest(event.x, event.y)
        if (hit !== hoveredNode) {
            val prev = hoveredNode
            hoveredNode = hit
            if (prev != null) {
                prev.ownerImpl?.setHoveredState(false) ?: run {
                    prev.hoveredState = false
                    prev.invalidateBounds()
                }
            }
            if (hit != null && hit.enabled) {
                hit.ownerImpl?.setHoveredState(true) ?: run {
                    hit.hoveredState = true
                    hit.invalidateBounds()
                }
            }
        }

        if (hit != null && hit.isUnderlayExtensionSlot) {
            hit.onPointerMove?.invoke(toLocalPointerEvent(event, hit))
            return true
        }

        var cur = hit
        while (cur != null) {
            cur.onPointerMove?.let {
                it.invoke(event)
                session.repaintIfDirty()
                return true
            }
            cur = cur.parent
        }
        session.repaintIfDirty()
        return false
    }

    fun dispatchPointerDown(event: PointerEvent): Boolean {
        pointerDownX = event.x
        pointerDownY = event.y
        hasActivePointerDown = true
        pointerDraggedBeyondThreshold = false

        val sbHit = hitTestScrollbar(event.x, event.y)
        if (sbHit != null) {
            handleScrollbarHitAction(sbHit, event.x, event.y)
            session.repaintIfDirty()
            return true
        }

        val hit = hitTest(event.x, event.y)

        if (hit !== focusedNode) {
            val prevFocus = focusedNode
            focusedNode = hit?.takeIf { it.enabled }
            if (prevFocus != null) {
                prevFocus.ownerImpl?.setFocusedState(false) ?: run {
                    prevFocus.focusedState = false
                    prevFocus.invalidateBounds()
                }
            }
            val nextFocus = focusedNode
            if (nextFocus != null) {
                nextFocus.ownerImpl?.setFocusedState(true) ?: run {
                    nextFocus.focusedState = true
                    nextFocus.invalidateBounds()
                }
            }
        }

        if (activePressedNode != null && activePressedNode !== hit) {
            val prevPressed = activePressedNode!!
            prevPressed.ownerImpl?.setActivePressedState(false) ?: run {
                prevPressed.activePressedState = false
                prevPressed.invalidateBounds()
            }
        }
        if (hit != null && hit.enabled) {
            activePressedNode = hit
            hit.ownerImpl?.setActivePressedState(true) ?: run {
                hit.activePressedState = true
                hit.invalidateBounds()
            }
        }

        if (hit != null && hit.isUnderlayExtensionSlot) {
            hit.onPointerDown?.invoke(toLocalPointerEvent(event, hit))
            session.repaintIfDirty()
            return true
        }

        var cur = hit
        while (cur != null) {
            if (cur.enabled && cur.onPointerDown != null) {
                cur.onPointerDown!!.invoke(event)
                session.repaintIfDirty()
                return true
            }
            cur = cur.parent
        }
        session.repaintIfDirty()
        return hit != null
    }

    fun dispatchPointerUp(event: PointerEvent): Boolean {
        if (finishScrollbarDrag()) {
            hasActivePointerDown = false
            pointerDraggedBeyondThreshold = false
            session.repaintIfDirty()
            return true
        }

        val wasDragged = if (hasActivePointerDown) {
            val dx = event.x - pointerDownX
            val dy = event.y - pointerDownY
            pointerDraggedBeyondThreshold || sqrt(dx * dx + dy * dy) > dragClickSuppressionThresholdPx
        } else {
            false
        }
        hasActivePointerDown = false
        pointerDraggedBeyondThreshold = false

        val hit = hitTest(event.x, event.y)
        val pressed = activePressedNode
        if (pressed != null) {
            activePressedNode = null
            pressed.ownerImpl?.setActivePressedState(false) ?: run {
                pressed.activePressedState = false
                pressed.invalidateBounds()
            }
        }

        if (hit != null && hit.isUnderlayExtensionSlot) {
            val localEvent = toLocalPointerEvent(event, hit)
            hit.onPointerUp?.invoke(localEvent)
            if (!wasDragged && pressed === hit) {
                hit.onClick?.invoke()
            }
            session.repaintIfDirty()
            return true
        }

        var cur = hit
        while (cur != null) {
            if (cur.enabled && cur.onPointerUp != null) {
                cur.onPointerUp!!.invoke(event)
                break
            }
            cur = cur.parent
        }

        if (!wasDragged && hit != null && hit.enabled && (pressed === hit || isDescendantOf(hit, pressed))) {
            dispatchClickBubble(hit, event.clickCount)
        }

        session.repaintIfDirty()
        return hit != null
    }

    fun dispatchContextMenu(event: PointerEvent): Boolean {
        val hit = hitTest(event.x, event.y) ?: return false
        if (hit.isUnderlayExtensionSlot) {
            hit.onContextMenu?.invoke(toLocalPointerEvent(event, hit))
            return true
        }
        var cur: AlienWidgetNode? = hit
        while (cur != null) {
            if (cur.enabled && cur.onContextMenu != null) {
                cur.onContextMenu!!.invoke(event)
                session.repaintIfDirty()
                return true
            }
            cur = cur.parent
        }
        return false
    }

    fun dispatchWheel(event: WheelEvent): Boolean {
        val hit = hitTest(event.x, event.y) ?: return false
        if (hit.isUnderlayExtensionSlot) {
            val localWheel = event.copy(
                x = event.x - hit.bounds.x,
                y = event.y - hit.bounds.y
            )
            hit.onWheel?.invoke(localWheel)
            return true
        }
        var cur: AlienWidgetNode? = hit
        while (cur != null) {
            if (cur.onWheel != null) {
                cur.onWheel!!.invoke(event)
                session.repaintIfDirty()
                return true
            }
            val cs = cur.resolveVisualStyle()
            val viewW = if (cur.viewportContentWidth > 0) cur.viewportContentWidth else cur.bounds.width
            val viewH = if (cur.viewportContentHeight > 0) cur.viewportContentHeight else cur.bounds.height
            val canScrollY = (cs.overflowY == OverflowBehavior.SCROLL || cs.overflowY == OverflowBehavior.AUTO) &&
                cur.scrollHeight > viewH
            val canScrollX = (cs.overflowX == OverflowBehavior.SCROLL || cs.overflowX == OverflowBehavior.AUTO) &&
                cur.scrollWidth > viewW
            if (canScrollY || canScrollX) {
                val maxX = if (canScrollX) (cur.scrollWidth - viewW).coerceAtLeast(0) else cur.scrollOffsetX
                val maxY = if (canScrollY) (cur.scrollHeight - viewH).coerceAtLeast(0) else cur.scrollOffsetY
                val nextX = if (canScrollX) (cur.scrollOffsetX + event.deltaX.toInt()).coerceIn(0, maxX) else cur.scrollOffsetX
                val nextY = if (canScrollY) (cur.scrollOffsetY + event.deltaY.toInt()).coerceIn(0, maxY) else cur.scrollOffsetY
                if (nextX != cur.scrollOffsetX || nextY != cur.scrollOffsetY) {
                    cur.scrollTo(nextX, nextY)
                    session.repaintIfDirty()
                    return true
                }
            }
            cur = cur.parent
        }
        return false
    }

    internal fun syncProgrammaticFocus(targetNode: AlienWidgetNode, focused: Boolean) {
        if (focused) {
            if (!targetNode.enabled) return
            if (focusedNode !== targetNode) {
                val prev = focusedNode
                focusedNode = targetNode
                if (prev != null && prev.focusedState) {
                    prev.ownerImpl?.setFocusedState(false) ?: run {
                        prev.focusedState = false
                        prev.invalidateBounds()
                    }
                }
            }
        } else if (focusedNode === targetNode) {
            focusedNode = null
        }
    }

    fun dispatchKeyDown(event: KeyEvent): Boolean {
        val target = focusedNode ?: session.rootNode
        var cur: AlienWidgetNode? = target
        while (cur != null) {
            if (cur.enabled && cur.onKeyDown != null) {
                cur.onKeyDown!!.invoke(event)
                session.repaintIfDirty()
                return true
            }
            cur = cur.parent
        }
        return false
    }

    fun dispatchKeyUp(event: KeyEvent): Boolean {
        val target = focusedNode ?: session.rootNode
        var cur: AlienWidgetNode? = target
        while (cur != null) {
            if (cur.enabled && cur.onKeyUp != null) {
                cur.onKeyUp!!.invoke(event)
                session.repaintIfDirty()
                return true
            }
            cur = cur.parent
        }
        return false
    }

    private fun dispatchClickBubble(startNode: AlienWidgetNode, clickCount: Int) {
        var cur: AlienWidgetNode? = startNode
        while (cur != null) {
            if (cur.enabled) {
                if (clickCount >= 2 && cur.onDoubleClick != null) {
                    cur.onDoubleClick!!.invoke()
                    return
                }
                if (cur.onClick != null) {
                    cur.onClick!!.invoke()
                    return
                }
            }
            cur = cur.parent
        }
    }

    private fun isDescendantOf(node: AlienWidgetNode, ancestor: AlienWidgetNode?): Boolean {
        if (ancestor == null) return false
        var cur: AlienWidgetNode? = node.parent
        while (cur != null) {
            if (cur === ancestor) return true
            cur = cur.parent
        }
        return false
    }

    private fun toLocalPointerEvent(event: PointerEvent, slotNode: AlienWidgetNode): PointerEvent =
        event.copy(
            x = event.x - slotNode.bounds.x,
            y = event.y - slotNode.bounds.y
        )
}
