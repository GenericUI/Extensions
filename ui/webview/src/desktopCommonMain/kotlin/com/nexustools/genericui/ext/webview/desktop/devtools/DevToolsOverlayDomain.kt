package com.nexustools.genericui.ext.webview.desktop.devtools

import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssPointerEvents
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.ext.alien.AlienWidgetNode
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.codecs.BinaryValue

/**
 * Implements CDP `Overlay.*` commands (`setInspectMode`, `highlightNode`, `hideHighlight`),
 * rendering content/padding/border/margin box highlights and an element tooltip badge directly
 * onto a non-interactive top-level [AlienWidgetNode] in the page's [AlienRenderSession].
 */
internal class DevToolsOverlayDomain(
    private val engine: WebAlienDocumentEngine,
    private val nodeRegistry: DevToolsNodeRegistry,
    private val emitEvent: (method: String, params: BinaryValue) -> Unit,
    private val renderOverlayFrame: () -> Unit
) {
    var inspectModeEnabled: Boolean = false
        private set

    var highlightedElement: WebDomElement? = null
        private set

    var onInspectNodeCallback: ((nodeId: Int, x: Float, y: Float) -> Unit)? = null

    private var overlayNode: AlienWidgetNode? = null

    fun handle(method: String, params: BinaryValue): BinaryValue = when (method) {
        "Overlay.enable" -> BinaryValue.ofObject(emptyMap())
        "Overlay.disable" -> {
            inspectModeEnabled = false
            clearHighlight()
            BinaryValue.ofObject(emptyMap())
        }
        "Overlay.setInspectMode" -> {
            val mode = params["mode"]?.asString() ?: "none"
            inspectModeEnabled = mode != "none" && (params["enabled"]?.asBoolean(true) ?: true)
            if (!inspectModeEnabled) {
                clearHighlight()
            }
            BinaryValue.ofObject(mapOf("inspectMode" to BinaryValue.ofBoolean(inspectModeEnabled)))
        }
        "Overlay.highlightNode" -> {
            val nodeId = params["nodeId"]?.asInt(0) ?: 0
            val el = nodeRegistry.elementForId(nodeId)
            highlightedElement = el
            syncOverlayNodeBoundsAndDirty()
            renderOverlayFrame()
            BinaryValue.ofObject(emptyMap())
        }
        "Overlay.hideHighlight" -> {
            clearHighlight()
            BinaryValue.ofObject(emptyMap())
        }
        else -> BinaryValue.Null
    }

    /**
     * Intercepts page pointer events while inspect mode is active. Returns `true` if the event
     * was consumed by element-picking / highlighting rather than forwarded to page JS handlers.
     */
    fun interceptPointerEvent(kind: String, x: Float, y: Float): Boolean {
        if (!inspectModeEnabled) return false
        detachOverlayNodeFromScene()
        val hit = engine.hitTestElement(x.toDouble(), y.toDouble())
            ?: engine.document.body
            ?: engine.document.documentElement
        when (kind.lowercase()) {
            "move", "mousemove", "pointermove", "enter" -> {
                highlightedElement = hit
                if (hit != null) {
                    val nodeId = nodeRegistry.ensureNodeId(hit)
                    emitEvent(
                        "Overlay.nodeHighlightRequested",
                        BinaryValue.ofObject(mapOf("nodeId" to BinaryValue.ofInt(nodeId)))
                    )
                }
                syncOverlayNodeBoundsAndDirty()
                return true
            }
            "down", "mousedown", "pointerdown" -> {
                highlightedElement = hit
                if (hit != null) {
                    val nodeId = nodeRegistry.ensureNodeId(hit)
                    inspectModeEnabled = false
                    emitEvent(
                        "Overlay.inspectNodeRequested",
                        BinaryValue.ofObject(
                            linkedMapOf(
                                "backendNodeId" to BinaryValue.ofInt(nodeId),
                                "nodeId" to BinaryValue.ofInt(nodeId),
                                "x" to BinaryValue.ofDouble(x.toDouble()),
                                "y" to BinaryValue.ofDouble(y.toDouble())
                            )
                        )
                    )
                    onInspectNodeCallback?.invoke(nodeId, x, y)
                }
                syncOverlayNodeBoundsAndDirty()
                return true
            }
            "up", "mouseup", "pointerup" -> return true
        }
        return false
    }

    fun clearHighlight() {
        highlightedElement = null
        detachOverlayNodeFromScene()
        renderOverlayFrame()
    }

    fun ensureOverlayAttachedBeforeRender() {
        val target = highlightedElement
        if (target == null || !target.isConnected) {
            detachOverlayNodeFromScene()
            return
        }
        val vw = engine.session.viewportWidth.coerceAtLeast(1)
        val vh = engine.session.viewportHeight.coerceAtLeast(1)
        val node = getOrCreateOverlayNode(vw, vh)
        node.visible = true
        node.bounds = Rect(0, 0, vw, vh)
        if (node.parent !== engine.session.rootNode) {
            engine.session.rootNode.addChild(node)
        }
        engine.session.repaintManager.markDirty(Rect(0, 0, vw, vh))
    }

    fun detachOverlayNodeFromScene() {
        val node = overlayNode ?: return
        if (node.parent === engine.session.rootNode) {
            engine.session.rootNode.removeChild(node)
        }
        node.visible = false
    }

    private fun syncOverlayNodeBoundsAndDirty() {
        ensureOverlayAttachedBeforeRender()
        val vw = engine.session.viewportWidth.coerceAtLeast(1)
        val vh = engine.session.viewportHeight.coerceAtLeast(1)
        engine.session.repaintManager.markDirty(Rect(0, 0, vw, vh))
    }

    private fun getOrCreateOverlayNode(vw: Int, vh: Int): AlienWidgetNode {
        overlayNode?.let { existing ->
            existing.inlineComponentStyle?.apply {
                width = CssLength.px(vw.toFloat())
                height = CssLength.px(vh.toFloat())
            }
            return existing
        }
        val node = AlienWidgetNode(
            componentClassPrefix = "devtools-inspect-overlay",
            tagName = "div",
            session = engine.session
        ).apply {
            inlineComponentStyle = ComponentStyle().apply {
                display = CssDisplay.BLOCK
                position = CssPosition.FIXED
                left = CssLength.px(0f)
                top = CssLength.px(0f)
                width = CssLength.px(vw.toFloat())
                height = CssLength.px(vh.toFloat())
                pointerEvents = CssPointerEvents.NONE
                zIndex = 999_999
                backgroundColor = RgbaColor.TRANSPARENT
            }
            customPaint = { ctx, bounds, _ ->
                val target = highlightedElement
                if (target != null && target.isConnected) {
                    paintHighlightOverlay(ctx, bounds, target)
                }
            }
        }
        overlayNode = node
        return node
    }

    private fun paintHighlightOverlay(
        ctx: com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer2DContext,
        viewportBounds: Rect,
        target: WebDomElement
    ) {
        val rect = engine.computeDomRect(target)
        val computed = engine.getComputedStyleMap(target)
        fun px(prop: String): Float = computed[prop]?.trim()?.removeSuffix("px")?.toFloatOrNull() ?: 0f

        val mT = px("margin-top")
        val mR = px("margin-right")
        val mB = px("margin-bottom")
        val mL = px("margin-left")
        val bT = px("border-top-width")
        val bR = px("border-right-width")
        val bB = px("border-bottom-width")
        val bL = px("border-left-width")
        val pT = px("padding-top")
        val pR = px("padding-right")
        val pB = px("padding-bottom")
        val pL = px("padding-left")

        val bx = rect.left.toFloat()
        val by = rect.top.toFloat()
        val bw = rect.width.toFloat().coerceAtLeast(1f)
        val bh = rect.height.toFloat().coerceAtLeast(1f)

        val mx = bx - mL
        val my = by - mT
        val mw = bw + mL + mR
        val mh = bh + mT + mB

        val pxX = bx + bL
        val pxY = by + bT
        val pxW = (bw - bL - bR).coerceAtLeast(0f)
        val pxH = (bh - bT - bB).coerceAtLeast(0f)

        val cx = pxX + pL
        val cy = pxY + pT
        val cw = (pxW - pL - pR).coerceAtLeast(0f)
        val ch = (pxH - pT - pB).coerceAtLeast(0f)

        ctx.save()
        if (mT > 0f || mR > 0f || mB > 0f || mL > 0f) {
            ctx.setFillColor(RgbaColor(246, 178, 107, 102))
            ctx.fillRect(mx, my, mw, mh)
        }
        if (bT > 0f || bR > 0f || bB > 0f || bL > 0f) {
            ctx.setFillColor(RgbaColor(255, 229, 153, 120))
            ctx.fillRect(bx, by, bw, bh)
        }
        if (pT > 0f || pR > 0f || pB > 0f || pL > 0f) {
            ctx.setFillColor(RgbaColor(147, 196, 125, 115))
            ctx.fillRect(pxX, pxY, pxW, pxH)
        }
        ctx.setFillColor(RgbaColor(111, 168, 220, 125))
        ctx.fillRect(cx, cy, cw, ch)
        ctx.setStrokeColor(RgbaColor(59, 130, 246, 235))
        ctx.lineWidth = 1.5f
        ctx.strokeRect(bx, by, bw, bh)

        // Render compact tag + dimension tooltip above or below highlighted element
        val idSuffix = target.getAttribute("id")?.takeIf { it.isNotEmpty() }?.let { "#$it" }.orEmpty()
        val label = "${target.lowerTagName}$idSuffix ${bw.toInt()}x${bh.toInt()}"
        ctx.setFont("sans-serif", 11f, 600, false)
        val textW = (ctx.measureTextWidth(label) + 12f).coerceAtLeast(64f)
        val tipH = 20f
        val tipX = bx.coerceIn(2f, (viewportBounds.width - textW - 2f).coerceAtLeast(2f))
        val tipY = if (by >= tipH + 4f) by - tipH - 2f else (by + bh + 2f).coerceAtMost((viewportBounds.height - tipH - 2f).coerceAtLeast(2f))
        ctx.setFillColor(RgbaColor(15, 23, 42, 235))
        ctx.fillRect(tipX, tipY, textW, tipH)
        ctx.setFillColor(RgbaColor(248, 250, 252, 255))
        ctx.fillText(label, tipX + 6f, tipY + 14f)
        ctx.restore()
    }
}
