package com.nexustools.genericui.ext.webview.desktop.engine

import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.ext.alien.AlienWidgetNode
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer2DContext
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextAlign
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextBaseline
import com.nexustools.genericui.ext.webview.desktop.css.WebResolvedElementStyle
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.color.RgbaColor
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Self-rendered Alien MathML layout & painting engine supporting `<math>`, `<mrow>`, `<mi>`,
 * `<mn>`, `<mo>`, `<mtext>`, `<ms>`, `<mspace>`, `<mfrac>`, `<msup>`, `<msub>`, `<msubsup>`,
 * `<msqrt>`, `<mroot>`, `<mstyle>`, `<mpadded>`, and `<semantics>`.
 */
object WebMathMlLayoutBridge {

    private const val ATTACHMENT_BOX_MAP_KEY = "genericui.mathml.boxmap"

    private sealed class MathBox(
        val element: WebDomElement?,
        val width: Float,
        val height: Float,
        val ascent: Float,
        val fontSizePx: Float
    ) {
        var relX: Float = 0f
        var relY: Float = 0f
        val children: MutableList<MathBox> = ArrayList()
    }

    private class TextBox(
        element: WebDomElement?,
        width: Float,
        height: Float,
        ascent: Float,
        fontSizePx: Float,
        val text: String,
        val fontFamily: String,
        val fontWeight: Int,
        val italic: Boolean,
        val padLeft: Float
    ) : MathBox(element, width, height, ascent, fontSizePx)

    private class RowBox(
        element: WebDomElement?,
        width: Float,
        height: Float,
        ascent: Float,
        fontSizePx: Float
    ) : MathBox(element, width, height, ascent, fontSizePx)

    private class SpacerBox(
        element: WebDomElement?,
        width: Float,
        height: Float,
        ascent: Float,
        fontSizePx: Float
    ) : MathBox(element, width, height, ascent, fontSizePx)

    private class FracBox(
        element: WebDomElement?,
        width: Float,
        height: Float,
        ascent: Float,
        fontSizePx: Float,
        val ruleY: Float,
        val ruleThickness: Float
    ) : MathBox(element, width, height, ascent, fontSizePx)

    private class RadicalBox(
        element: WebDomElement?,
        width: Float,
        height: Float,
        ascent: Float,
        fontSizePx: Float,
        val hookWidth: Float,
        val barY: Float,
        val barStartX: Float,
        val barWidth: Float,
        val strokeWidth: Float
    ) : MathBox(element, width, height, ascent, fontSizePx)

    private data class CachedChildRect(
        val x: Double,
        val y: Double,
        val width: Double,
        val height: Double
    )

    fun isSelfRenderedMathRoot(element: WebDomElement): Boolean =
        element.lowerTagName == "math"

    fun tryCreateOrUpdateAlienNode(
        element: WebDomElement,
        engine: WebAlienDocumentEngine,
        resolvedStyle: WebResolvedElementStyle
    ): AlienWidgetNode? {
        if (element.lowerTagName != "math") return null

        val node = element.alienNode ?: AlienWidgetNode(
            componentClassPrefix = "web-math",
            tagName = "math",
            session = engine.session
        ).also {
            element.alienNode = it
        }
        engine.bindAlienNodeToElement(element, node)

        val isBlock = element.getAttribute("display")?.trim().equals("block", ignoreCase = true) ||
            resolvedStyle.mergedStyle.display == com.nexustools.genericui.enums.css.CssDisplay.BLOCK
        node.styleSnapshot = node.styleSnapshot.copy(
            display = if (isBlock) DisplayMode.BLOCK else DisplayMode.INLINE_BLOCK
        )

        val baseFontPx = resolvedStyle.fontSizePx.coerceAtLeast(8f)
        val baseFamily: String = resolvedStyle.mergedStyle.fontFamily?.resolvedPrimaryName()?.takeIf { it.isNotBlank() } ?: "serif"
        val baseWeight = resolvedStyle.mergedStyle.fontWeight?.numericWeight ?: 400

        node.customMeasure = { _, _, style ->
            val fPx = style.fontSizePx.coerceAtLeast(baseFontPx)
            val ctx = engine.session.canvas2D.getContext()
            val rootBox = layoutElementBox(element, ctx, fPx, baseFamily, baseWeight)
            cacheBoxRects(element, rootBox)
            val padW = style.padding.left + style.padding.right
            val padH = style.padding.top + style.padding.bottom
            Size(
                width = (ceil(rootBox.width).toInt().coerceAtLeast(1)) + padW,
                height = (ceil(rootBox.height).toInt().coerceAtLeast(1)) + padH
            )
        }

        node.customPaint = { ctx, bounds, style ->
            val pad = style.padding
            val contentX = (bounds.x + pad.left).toFloat()
            val contentY = (bounds.y + pad.top).toFloat()
            val fPx = style.fontSizePx.coerceAtLeast(baseFontPx)
            val rootBox = layoutElementBox(element, ctx, fPx, style.fontFamily.ifBlank { baseFamily }, style.fontWeight)
            cacheBoxRects(element, rootBox)
            ctx.save()
            ctx.setGlobalAlpha(style.opacity.coerceIn(0f, 1f))
            paintBox(ctx, rootBox, contentX, contentY, style.textColor)
            ctx.restore()
        }

        // Eagerly compute initial box rects so getBoundingClientRect() works immediately
        val rootBox = layoutElementBox(element, engine.session.canvas2D.getContext(), baseFontPx, baseFamily, baseWeight)
        cacheBoxRects(element, rootBox)
        return node
    }

    internal fun computeChildRect(
        element: WebDomElement,
        engine: WebAlienDocumentEngine
    ): WebAlienDocumentEngine.DomRect? {
        if (element.namespaceURI != WebDomElement.MATHML_NAMESPACE && element.lowerTagName != "math") {
            return null
        }
        if (element.lowerTagName == "math") return null
        var mathRoot = element.parentElement
        while (mathRoot != null && mathRoot.lowerTagName != "math") {
            mathRoot = mathRoot.parentElement
        }
        mathRoot ?: return null

        @Suppress("UNCHECKED_CAST")
        var map = mathRoot.getPluginAttachment(ATTACHMENT_BOX_MAP_KEY) as? Map<WebDomElement, CachedChildRect>
        if (map == null) {
            val resolved = engine.cssResolver.resolveElementStyle(
                mathRoot,
                engine.session.viewportWidth,
                engine.session.viewportHeight
            )
            tryCreateOrUpdateAlienNode(mathRoot, engine, resolved)
            @Suppress("UNCHECKED_CAST")
            map = mathRoot.getPluginAttachment(ATTACHMENT_BOX_MAP_KEY) as? Map<WebDomElement, CachedChildRect>
        }
        val boxRect = map?.get(element) ?: return null
        val mathNode = mathRoot.alienNode
        val originX = if (mathNode != null) {
            val pad = mathNode.resolveVisualStyle().padding
            (mathNode.bounds.x + pad.left).toDouble()
        } else {
            mathRoot.cachedLayoutX
        }
        val originY = if (mathNode != null) {
            val pad = mathNode.resolveVisualStyle().padding
            (mathNode.bounds.y + pad.top).toDouble()
        } else {
            mathRoot.cachedLayoutY
        }
        return WebAlienDocumentEngine.DomRect(
            x = originX + boxRect.x,
            y = originY + boxRect.y,
            width = boxRect.width,
            height = boxRect.height
        )
    }

    private fun cacheBoxRects(mathRoot: WebDomElement, rootBox: MathBox) {
        val map = LinkedHashMap<WebDomElement, CachedChildRect>()
        fun walk(box: MathBox, absX: Float, absY: Float) {
            box.element?.let { el ->
                map[el] = CachedChildRect(
                    x = absX.toDouble(),
                    y = absY.toDouble(),
                    width = box.width.toDouble(),
                    height = box.height.toDouble()
                )
            }
            for (child in box.children) {
                walk(child, absX + child.relX, absY + child.relY)
            }
        }
        walk(rootBox, 0f, 0f)
        mathRoot.setPluginAttachment(ATTACHMENT_BOX_MAP_KEY, map)
    }

    private fun layoutElementBox(
        element: WebDomElement,
        ctx: ImageBuffer2DContext,
        fontPx: Float,
        fontFamily: String,
        fontWeight: Int
    ): MathBox {
        return when (element.lowerTagName) {
            "mi", "mn", "mo", "mtext", "ms" -> layoutTokenBox(element, ctx, fontPx, fontFamily, fontWeight)
            "mspace" -> layoutSpacerBox(element, fontPx)
            "mfrac" -> layoutFractionBox(element, ctx, fontPx, fontFamily, fontWeight)
            "msup" -> layoutScriptBox(element, ctx, fontPx, fontFamily, fontWeight, hasSub = false, hasSup = true)
            "msub" -> layoutScriptBox(element, ctx, fontPx, fontFamily, fontWeight, hasSub = true, hasSup = false)
            "msubsup" -> layoutScriptBox(element, ctx, fontPx, fontFamily, fontWeight, hasSub = true, hasSup = true)
            "msqrt" -> layoutRadicalBox(element, ctx, fontPx, fontFamily, fontWeight, hasIndex = false)
            "mroot" -> layoutRadicalBox(element, ctx, fontPx, fontFamily, fontWeight, hasIndex = true)
            "math", "mrow", "mstyle", "mpadded", "mphantom", "semantics" ->
                layoutRowBox(element, element.children, ctx, fontPx, fontFamily, fontWeight)
            else -> layoutRowBox(element, element.children, ctx, fontPx, fontFamily, fontWeight)
        }
    }

    private fun layoutTokenBox(
        element: WebDomElement,
        ctx: ImageBuffer2DContext,
        fontPx: Float,
        fontFamily: String,
        fontWeight: Int
    ): MathBox {
        val raw = element.textContent.trim()
        val tag = element.lowerTagName
        val variant = element.getAttribute("mathvariant")?.trim()?.lowercase()
        val italic = when {
            variant == "normal" || variant == "bold" -> false
            variant == "italic" || variant == "bold-italic" -> true
            tag == "mi" -> raw.length == 1 && raw[0].isLetter()
            else -> false
        }
        val weight = if (variant?.contains("bold") == true) 700 else fontWeight
        val padH = if (tag == "mo" && raw.isNotEmpty()) max(2f, fontPx * 0.14f) else 0f

        ctx.save()
        ctx.setFont(fontFamily, fontPx, weight, italic)
        val metrics = if (raw.isEmpty()) null else ctx.measureText(raw)
        ctx.restore()

        val textW = metrics?.width ?: 0f
        val asc = (metrics?.fontBoundingBoxAscent ?: (fontPx * 0.8f)).coerceAtLeast(fontPx * 0.72f)
        val desc = (metrics?.fontBoundingBoxDescent ?: (fontPx * 0.25f)).coerceAtLeast(fontPx * 0.2f)
        return TextBox(
            element = element,
            width = max(if (raw.isEmpty()) 0f else 1f, textW + padH * 2f),
            height = asc + desc,
            ascent = asc,
            fontSizePx = fontPx,
            text = raw,
            fontFamily = fontFamily,
            fontWeight = weight,
            italic = italic,
            padLeft = padH
        )
    }

    private fun layoutSpacerBox(element: WebDomElement, fontPx: Float): MathBox {
        val w = parseMathLengthPx(element.getAttribute("width"), fontPx)?.coerceAtLeast(0f) ?: 0f
        val h = parseMathLengthPx(element.getAttribute("height"), fontPx)?.coerceAtLeast(0f) ?: 0f
        val d = parseMathLengthPx(element.getAttribute("depth"), fontPx)?.coerceAtLeast(0f) ?: 0f
        return SpacerBox(
            element = element,
            width = w,
            height = h + d,
            ascent = h,
            fontSizePx = fontPx
        )
    }

    private fun layoutRowBox(
        ownerElement: WebDomElement?,
        childElements: List<WebDomElement>,
        ctx: ImageBuffer2DContext,
        fontPx: Float,
        fontFamily: String,
        fontWeight: Int
    ): MathBox {
        if (childElements.isEmpty()) {
            val emptyH = fontPx * 1.1f
            return RowBox(ownerElement, 0f, emptyH, fontPx * 0.82f, fontPx)
        }
        val childBoxes = childElements.map { layoutElementBox(it, ctx, fontPx, fontFamily, fontWeight) }
        val maxAscent = childBoxes.maxOfOrNull { it.ascent } ?: (fontPx * 0.8f)
        val maxDescent = childBoxes.maxOfOrNull { (it.height - it.ascent).coerceAtLeast(0f) } ?: (fontPx * 0.25f)
        var cursorX = 0f
        val gap = max(1f, fontPx * 0.05f)
        for ((idx, child) in childBoxes.withIndex()) {
            child.relX = cursorX
            child.relY = maxAscent - child.ascent
            cursorX += child.width
            if (idx < childBoxes.lastIndex) cursorX += gap
        }
        val row = RowBox(
            element = ownerElement,
            width = cursorX,
            height = max(1f, maxAscent + maxDescent),
            ascent = maxAscent,
            fontSizePx = fontPx
        )
        row.children.addAll(childBoxes)
        return row
    }

    private fun layoutFractionBox(
        element: WebDomElement,
        ctx: ImageBuffer2DContext,
        fontPx: Float,
        fontFamily: String,
        fontWeight: Int
    ): MathBox {
        val childEls = element.children
        val childFontPx = (fontPx * 0.85f).coerceAtLeast(8f)
        val numBox = childEls.getOrNull(0)?.let { layoutElementBox(it, ctx, childFontPx, fontFamily, fontWeight) }
            ?: RowBox(null, 4f, childFontPx, childFontPx * 0.8f, childFontPx)
        val denBox = childEls.getOrNull(1)?.let { layoutElementBox(it, ctx, childFontPx, fontFamily, fontWeight) }
            ?: RowBox(null, 4f, childFontPx, childFontPx * 0.8f, childFontPx)

        val ruleThickness = parseMathLengthPx(element.getAttribute("linethickness"), fontPx)
            ?: max(1.2f, fontPx * 0.07f)
        val gap = max(2f, fontPx * 0.14f)
        val boxW = max(numBox.width, denBox.width) + 4f

        numBox.relX = (boxW - numBox.width) * 0.5f
        numBox.relY = 0f
        val ruleY = numBox.height + gap
        denBox.relX = (boxW - denBox.width) * 0.5f
        denBox.relY = ruleY + ruleThickness + gap
        val totalH = denBox.relY + denBox.height
        val ascent = ruleY + ruleThickness * 0.5f + fontPx * 0.28f

        return FracBox(element, boxW, totalH, ascent, fontPx, ruleY, ruleThickness).apply {
            children.add(numBox)
            children.add(denBox)
        }
    }

    private fun layoutScriptBox(
        element: WebDomElement,
        ctx: ImageBuffer2DContext,
        fontPx: Float,
        fontFamily: String,
        fontWeight: Int,
        hasSub: Boolean,
        hasSup: Boolean
    ): MathBox {
        val childEls = element.children
        val baseBox = childEls.getOrNull(0)?.let { layoutElementBox(it, ctx, fontPx, fontFamily, fontWeight) }
            ?: RowBox(null, 4f, fontPx, fontPx * 0.8f, fontPx)
        val scriptFontPx = (fontPx * 0.72f).coerceAtLeast(8f)

        val subBox = if (hasSub) {
            childEls.getOrNull(1)?.let { layoutElementBox(it, ctx, scriptFontPx, fontFamily, fontWeight) }
        } else null
        val supElIdx = if (hasSub && hasSup) 2 else if (hasSup) 1 else -1
        val supBox = if (supElIdx >= 0) {
            childEls.getOrNull(supElIdx)?.let { layoutElementBox(it, ctx, scriptFontPx, fontFamily, fontWeight) }
        } else null

        val scriptGap = 1f
        val supLift = if (supBox != null) max(0f, supBox.height - baseBox.ascent * 0.55f) else 0f
        baseBox.relX = 0f
        baseBox.relY = supLift

        var maxScriptW = 0f
        var totalH = baseBox.relY + baseBox.height
        if (supBox != null) {
            supBox.relX = baseBox.width + scriptGap
            supBox.relY = 0f
            maxScriptW = max(maxScriptW, supBox.width)
            totalH = max(totalH, supBox.relY + supBox.height)
        }
        if (subBox != null) {
            subBox.relX = baseBox.width + scriptGap
            val rawSubY = baseBox.relY + baseBox.ascent - subBox.ascent * 0.35f
            subBox.relY = max(supBox?.let { it.relY + it.height + 1f } ?: 0f, rawSubY)
            maxScriptW = max(maxScriptW, subBox.width)
            totalH = max(totalH, subBox.relY + subBox.height)
        }

        val totalW = baseBox.width + (if (maxScriptW > 0f) scriptGap + maxScriptW else 0f)
        val totalAscent = baseBox.relY + baseBox.ascent
        return RowBox(element, totalW, totalH, totalAscent, fontPx).apply {
            children.add(baseBox)
            subBox?.let { children.add(it) }
            supBox?.let { children.add(it) }
        }
    }

    private fun layoutRadicalBox(
        element: WebDomElement,
        ctx: ImageBuffer2DContext,
        fontPx: Float,
        fontFamily: String,
        fontWeight: Int,
        hasIndex: Boolean
    ): MathBox {
        val childEls = element.children
        val bodyBox = if (hasIndex) {
            childEls.getOrNull(0)?.let { layoutElementBox(it, ctx, fontPx, fontFamily, fontWeight) }
                ?: RowBox(null, 4f, fontPx, fontPx * 0.8f, fontPx)
        } else {
            layoutRowBox(null, childEls, ctx, fontPx, fontFamily, fontWeight)
        }
        val idxFontPx = (fontPx * 0.65f).coerceAtLeast(7f)
        val indexBox = if (hasIndex) {
            childEls.getOrNull(1)?.let { layoutElementBox(it, ctx, idxFontPx, fontFamily, fontWeight) }
        } else null

        val strokeW = max(1.2f, fontPx * 0.07f)
        val hookW = max(fontPx * 0.55f, (indexBox?.width ?: 0f) + 3f)
        val topPad = max(3f, fontPx * 0.22f)
        val extraTop = if (indexBox != null) max(0f, indexBox.height * 0.6f - topPad) else 0f
        val barY = extraTop + strokeW * 0.5f

        bodyBox.relX = hookW + 2f
        bodyBox.relY = extraTop + topPad
        if (indexBox != null) {
            indexBox.relX = max(0f, hookW - indexBox.width - 2f)
            indexBox.relY = max(0f, barY + bodyBox.height * 0.35f - indexBox.height)
        }

        val totalW = bodyBox.relX + bodyBox.width + 2f
        val totalH = bodyBox.relY + bodyBox.height + 1f
        val totalAscent = bodyBox.relY + bodyBox.ascent

        return RadicalBox(
            element = element,
            width = totalW,
            height = totalH,
            ascent = totalAscent,
            fontSizePx = fontPx,
            hookWidth = hookW,
            barY = barY,
            barStartX = hookW,
            barWidth = bodyBox.width + 4f,
            strokeWidth = strokeW
        ).apply {
            children.add(bodyBox)
            indexBox?.let { children.add(it) }
        }
    }

    private fun paintBox(
        ctx: ImageBuffer2DContext,
        box: MathBox,
        absX: Float,
        absY: Float,
        color: RgbaColor
    ) {
        when (box) {
            is TextBox -> {
                if (box.text.isNotEmpty()) {
                    ctx.save()
                    ctx.setFillColor(color)
                    ctx.setFont(box.fontFamily, box.fontSizePx, box.fontWeight, box.italic)
                    ctx.textAlign = ImageBufferTextAlign.START
                    ctx.textBaseline = ImageBufferTextBaseline.ALPHABETIC
                    ctx.fillText(box.text, absX + box.padLeft, absY + box.ascent)
                    ctx.restore()
                }
            }
            is FracBox -> {
                ctx.save()
                ctx.setFillColor(color)
                ctx.fillRect(absX, absY + box.ruleY, box.width, box.ruleThickness)
                ctx.restore()
                for (child in box.children) {
                    paintBox(ctx, child, absX + child.relX, absY + child.relY, color)
                }
            }
            is RadicalBox -> {
                ctx.save()
                ctx.setStrokeColor(color)
                ctx.lineWidth = box.strokeWidth
                ctx.beginPath()
                val midY = absY + box.height * 0.58f
                val bottomY = absY + box.height - box.strokeWidth
                ctx.moveTo(absX + box.hookWidth * 0.1f, midY)
                ctx.lineTo(absX + box.hookWidth * 0.45f, bottomY)
                ctx.lineTo(absX + box.barStartX, absY + box.barY)
                ctx.lineTo(absX + box.barStartX + box.barWidth, absY + box.barY)
                ctx.stroke()
                ctx.restore()
                for (child in box.children) {
                    paintBox(ctx, child, absX + child.relX, absY + child.relY, color)
                }
            }
            else -> {
                for (child in box.children) {
                    paintBox(ctx, child, absX + child.relX, absY + child.relY, color)
                }
            }
        }
    }

    private fun parseMathLengthPx(raw: String?, fontPx: Float): Float? {
        if (raw.isNullOrBlank()) return null
        val t = raw.trim().lowercase()
        return when {
            t.endsWith("px") -> t.dropLast(2).trim().toFloatOrNull()
            t.endsWith("rem") -> t.dropLast(3).trim().toFloatOrNull()?.times(16f)
            t.endsWith("em") -> t.dropLast(2).trim().toFloatOrNull()?.times(fontPx)
            t.endsWith("ex") -> t.dropLast(2).trim().toFloatOrNull()?.times(fontPx * 0.5f)
            t.endsWith("pt") -> t.dropLast(2).trim().toFloatOrNull()?.times(96f / 72f)
            t.endsWith("pc") -> t.dropLast(2).trim().toFloatOrNull()?.times(16f)
            t.endsWith("in") -> t.dropLast(2).trim().toFloatOrNull()?.times(96f)
            t.endsWith("cm") -> t.dropLast(2).trim().toFloatOrNull()?.times(96f / 2.54f)
            t.endsWith("mm") -> t.dropLast(2).trim().toFloatOrNull()?.times(96f / 25.4f)
            else -> t.toFloatOrNull()
        }
    }
}
