package com.nexustools.genericui.ext.webview.desktop.engine

import com.nexustools.genericui.ext.alien.AlienBootstrapPainter
import com.nexustools.genericui.ext.alien.AlienResolvedVisualStyle
import com.nexustools.genericui.ext.alien.AlienWidgetNode
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer2DContext
import com.nexustools.genericui.ext.webview.desktop.css.WebResolvedElementStyle
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.njs.WebFormInputValidator
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.color.RgbaColor
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt

/**
 * Self-rendered [AlienWidgetNode] painter, measurer, and pointer-interaction handler for native
 * HTML5 form and interactive controls (`<progress>`, `<meter>`, `<details>`/`<summary>`, `<dialog>`,
 * and `<input>` types `range`, `color`, `date`, `month`, `week`, `time`, `datetime-local`,
 * `number`, `file`, `image`, `hidden`).
 */
object WebFormControlPainter {

    private val COLOR_BLUE = RgbaColor(13, 110, 253, 255)
    private val COLOR_TRACK = RgbaColor(233, 236, 239, 255)
    private val COLOR_RANGE_TRACK = RgbaColor(222, 226, 230, 255)
    private val COLOR_METER_OPTIMUM = RgbaColor(25, 135, 84, 255)
    private val COLOR_METER_SUBOPTIMUM = RgbaColor(255, 193, 7, 255)
    private val COLOR_METER_CRITICAL = RgbaColor(220, 53, 69, 255)
    private val COLOR_BORDER = RgbaColor(118, 118, 118, 255)
    private val COLOR_BORDER_FOCUS = RgbaColor(0, 102, 204, 255)
    private val COLOR_BTN_BG = RgbaColor(239, 239, 239, 255)
    private val COLOR_MUTED_TEXT = RgbaColor(108, 117, 125, 255)
    private val COLOR_DIALOG_BACKDROP = RgbaColor(0, 0, 0, 96)

    private val DATE_TIME_INPUT_TYPES: Set<String> = setOf(
        "date", "month", "week", "time", "datetime-local"
    )

    fun tryCreateOrUpdateAlienNode(
        element: WebDomElement,
        engine: WebAlienDocumentEngine,
        resolvedStyle: WebResolvedElementStyle
    ): AlienWidgetNode? {
        val tag = element.lowerTagName
        val inputType = if (tag == "input") WebFormInputValidator.resolveInputType(element) else ""

        val handled = when (tag) {
            "progress", "meter", "dialog" -> true
            "summary" -> element.parentElement?.lowerTagName == "details"
            "input" -> inputType == "range" ||
                inputType == "color" ||
                inputType in DATE_TIME_INPUT_TYPES ||
                inputType == "number" ||
                inputType == "file" ||
                inputType == "image" ||
                inputType == "hidden"
            else -> false
        }
        if (!handled) return null

        val node = element.alienNode ?: AlienWidgetNode(
            componentClassPrefix = "web-$tag",
            tagName = tag,
            session = engine.session
        ).also {
            engine.bindAlienNodeToElement(element, it)
        }

        when (tag) {
            "progress" -> configureProgressNode(element, node)
            "meter" -> configureMeterNode(element, node)
            "summary" -> configureSummaryNode(element, node)
            "dialog" -> configureDialogNode(element, node, resolvedStyle)
            "input" -> when (inputType) {
                "hidden" -> {
                    node.visible = false
                    node.preferredSize = Size(0, 0)
                    node.customMeasure = { _, _, _ -> Size(0, 0) }
                    node.customPaint = null
                }
                "range" -> configureRangeNode(element, node)
                "color" -> configureColorNode(element, node)
                in DATE_TIME_INPUT_TYPES -> configureDateTimeNode(element, inputType, node)
                "number" -> configureNumberNode(element, node)
                "file" -> configureFileNode(element, node)
                "image" -> configureImageInputNode(element, engine, node)
            }
        }
        return node
    }

    fun handleControlClick(
        element: WebDomElement,
        localX: Float,
        localY: Float,
        engine: WebAlienDocumentEngine,
        onValueChanged: (WebDomElement) -> Unit
    ): Boolean {
        if (element.isEffectivelyDisabled()) return false
        if (element.lowerTagName != "input") return false
        val type = WebFormInputValidator.resolveInputType(element)
        val bounds = element.alienNode?.bounds
        val w = (bounds?.width ?: element.cachedLayoutWidth.toInt()).toFloat().coerceAtLeast(1f)
        val h = (bounds?.height ?: element.cachedLayoutHeight.toInt()).toFloat().coerceAtLeast(1f)

        return when (type) {
            "range" -> {
                if (w <= 16f) return false
                val minVal = element.getAttribute("min")?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0
                val rawMax = element.getAttribute("max")?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 100.0
                val maxVal = if (rawMax < minVal) minVal else rawMax
                val fraction = ((localX - 8f) / (w - 16f)).coerceIn(0f, 1f).toDouble()
                val raw = minVal + (maxVal - minVal) * fraction
                val stepAttr = element.getAttribute("step")?.trim()
                val snapped = if (!stepAttr.equals("any", ignoreCase = true)) {
                    val step = stepAttr?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: 1.0
                    val stepBase = element.getAttribute("min")?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0
                    var s = stepBase + round((raw - stepBase) / step) * step
                    if (s < minVal) s = stepBase + ceil((minVal - stepBase) / step) * step
                    if (s > maxVal) s = stepBase + floor((maxVal - stepBase) / step) * step
                    s.coerceIn(minVal, maxVal)
                } else {
                    raw
                }
                val prev = WebFormInputValidator.getValue(element)
                WebFormInputValidator.setValue(element, snapped.toString())
                val next = WebFormInputValidator.getValue(element)
                engine.markDomTreeDirty()
                if (next != prev) {
                    onValueChanged(element)
                }
                true
            }
            "number" -> {
                if (element.hasAttribute("readonly")) return false
                if (localX < (w - 18f).coerceAtLeast(w * 0.5f)) return false
                val prev = WebFormInputValidator.getValue(element)
                try {
                    if (localY < h * 0.5f) {
                        WebFormInputValidator.stepUp(element, 1)
                    } else {
                        WebFormInputValidator.stepDown(element, 1)
                    }
                    engine.markDomTreeDirty()
                    if (WebFormInputValidator.getValue(element) != prev) {
                        onValueChanged(element)
                    }
                } catch (t: Throwable) {
                    if (t is CancellationException || t is Error) throw t
                    return false
                }
                true
            }
            else -> false
        }
    }

    private fun configureProgressNode(element: WebDomElement, node: AlienWidgetNode) {
        node.customMeasure = { availW, _, _ ->
            Size(width = if (availW > 0) min(160, availW) else 160, height = 16)
        }
        node.customPaint = { ctx, bounds, style ->
            if (bounds.width > 0 && bounds.height > 0) {
                val max = element.getAttribute("max")?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: 1.0
                val rawVal = element.getAttribute("value")?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
                val r = min(bounds.height * 0.5f, 4f)

                ctx.save()
                ctx.setGlobalAlpha(style.opacity.coerceIn(0f, 1f))
                ctx.setFillColor(COLOR_TRACK)
                AlienBootstrapPainter.fillRoundedRect(
                    ctx,
                    bounds.x.toFloat(),
                    bounds.y.toFloat(),
                    bounds.width.toFloat(),
                    bounds.height.toFloat(),
                    r
                )

                val fillColor = if (style.accentColor.a > 0 && style.accentColor != RgbaColor.TRANSPARENT) {
                    style.accentColor
                } else {
                    COLOR_BLUE
                }
                ctx.setFillColor(fillColor)
                if (rawVal != null) {
                    val frac = (rawVal / max).toFloat().coerceIn(0f, 1f)
                    val fillW = bounds.width * frac
                    if (fillW > 0.5f) {
                        AlienBootstrapPainter.fillRoundedRect(
                            ctx,
                            bounds.x.toFloat(),
                            bounds.y.toFloat(),
                            fillW,
                            bounds.height.toFloat(),
                            r
                        )
                    }
                } else {
                    val segW = (bounds.width * 0.35f).coerceAtLeast(4f)
                    val segX = bounds.x + (bounds.width - segW) * 0.35f
                    AlienBootstrapPainter.fillRoundedRect(
                        ctx,
                        segX,
                        bounds.y.toFloat(),
                        segW,
                        bounds.height.toFloat(),
                        r
                    )
                }
                ctx.restore()
            }
        }
    }

    private fun configureMeterNode(element: WebDomElement, node: AlienWidgetNode) {
        node.customMeasure = { availW, _, _ ->
            Size(width = if (availW > 0) min(120, availW) else 120, height = 16)
        }
        node.customPaint = { ctx, bounds, style ->
            if (bounds.width > 0 && bounds.height > 0) {
                val minVal = element.getAttribute("min")?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0
                val rawMax = element.getAttribute("max")?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 1.0
                val maxVal = if (rawMax >= minVal) rawMax else minVal
                val lowVal = (element.getAttribute("low")?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: minVal).coerceIn(minVal, maxVal)
                val highVal = (element.getAttribute("high")?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: maxVal).coerceIn(lowVal, maxVal)
                val optVal = (element.getAttribute("optimum")?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: ((minVal + maxVal) * 0.5)).coerceIn(minVal, maxVal)
                val curVal = (element.getAttribute("value")?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0).coerceIn(minVal, maxVal)

                val fillColor = when {
                    optVal < lowVal -> when {
                        curVal <= lowVal -> COLOR_METER_OPTIMUM
                        curVal <= highVal -> COLOR_METER_SUBOPTIMUM
                        else -> COLOR_METER_CRITICAL
                    }
                    optVal > highVal -> when {
                        curVal >= highVal -> COLOR_METER_OPTIMUM
                        curVal >= lowVal -> COLOR_METER_SUBOPTIMUM
                        else -> COLOR_METER_CRITICAL
                    }
                    else -> if (curVal in lowVal..highVal) COLOR_METER_OPTIMUM else COLOR_METER_SUBOPTIMUM
                }

                val span = maxVal - minVal
                val frac = if (span > 0.0) ((curVal - minVal) / span).toFloat().coerceIn(0f, 1f) else 0f
                val r = min(bounds.height * 0.5f, 4f)

                ctx.save()
                ctx.setGlobalAlpha(style.opacity.coerceIn(0f, 1f))
                ctx.setFillColor(COLOR_TRACK)
                AlienBootstrapPainter.fillRoundedRect(
                    ctx,
                    bounds.x.toFloat(),
                    bounds.y.toFloat(),
                    bounds.width.toFloat(),
                    bounds.height.toFloat(),
                    r
                )
                val fillW = bounds.width * frac
                if (fillW > 0.5f) {
                    ctx.setFillColor(fillColor)
                    AlienBootstrapPainter.fillRoundedRect(
                        ctx,
                        bounds.x.toFloat(),
                        bounds.y.toFloat(),
                        fillW,
                        bounds.height.toFloat(),
                        r
                    )
                }
                ctx.restore()
            }
        }
    }

    private fun configureRangeNode(element: WebDomElement, node: AlienWidgetNode) {
        node.customMeasure = { availW, _, _ ->
            Size(width = if (availW > 0) min(160, availW) else 160, height = 24)
        }
        node.customPaint = { ctx, bounds, style ->
            if (bounds.width > 0 && bounds.height > 0) {
                val minVal = element.getAttribute("min")?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0
                val rawMax = element.getAttribute("max")?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 100.0
                val maxVal = if (rawMax < minVal) minVal else rawMax
                val valNum = WebFormInputValidator.getValue(element).toDoubleOrNull()?.takeIf { it.isFinite() }
                    ?: (minVal + (maxVal - minVal) * 0.5)
                val span = (maxVal - minVal).takeIf { it > 0.0 } ?: 1.0
                val frac = ((valNum - minVal) / span).toFloat().coerceIn(0f, 1f)

                val trackH = 6f
                val trackX = bounds.x + 8f
                val trackW = (bounds.width - 16f).coerceAtLeast(1f)
                val trackY = bounds.y + (bounds.height - trackH) * 0.5f
                val thumbCx = trackX + trackW * frac
                val thumbCy = bounds.y + bounds.height * 0.5f
                val thumbR = min(7f, max(4f, bounds.height * 0.35f))

                val accent = if (style.accentColor.a > 0 && style.accentColor != RgbaColor.TRANSPARENT) {
                    style.accentColor
                } else {
                    COLOR_BLUE
                }

                ctx.save()
                ctx.setGlobalAlpha(style.opacity.coerceIn(0f, 1f))
                ctx.setFillColor(COLOR_RANGE_TRACK)
                AlienBootstrapPainter.fillRoundedRect(ctx, trackX, trackY, trackW, trackH, 3f)

                if (frac > 0f) {
                    ctx.setFillColor(accent)
                    AlienBootstrapPainter.fillRoundedRect(ctx, trackX, trackY, trackW * frac, trackH, 3f)
                }

                ctx.setFillColor(accent)
                ctx.beginPath()
                ctx.arc(thumbCx, thumbCy, thumbR, 0f, (PI * 2.0).toFloat())
                ctx.fill()

                if (element.isFocusedState) {
                    ctx.setStrokeColor(COLOR_BORDER_FOCUS)
                    ctx.setLineWidth(1.5f)
                    ctx.beginPath()
                    ctx.arc(thumbCx, thumbCy, thumbR + 1.5f, 0f, (PI * 2.0).toFloat())
                    ctx.stroke()
                }
                ctx.restore()
            }
        }
    }

    private fun configureColorNode(element: WebDomElement, node: AlienWidgetNode) {
        node.customMeasure = { _, _, _ -> Size(width = 48, height = 24) }
        node.customPaint = { ctx, bounds, style ->
            if (bounds.width > 2 && bounds.height > 2) {
                val hex = WebFormInputValidator.getValue(element)
                val swatchColor = parseHexColorOrBlack(hex)

                ctx.save()
                ctx.setGlobalAlpha(style.opacity.coerceIn(0f, 1f))
                ctx.setFillColor(COLOR_BTN_BG)
                AlienBootstrapPainter.fillRoundedRect(
                    ctx,
                    bounds.x.toFloat(),
                    bounds.y.toFloat(),
                    bounds.width.toFloat(),
                    bounds.height.toFloat(),
                    3f
                )
                ctx.setStrokeColor(if (element.isFocusedState) COLOR_BORDER_FOCUS else COLOR_BORDER)
                ctx.setLineWidth(1f)
                AlienBootstrapPainter.strokeRoundedRect(
                    ctx,
                    bounds.x + 0.5f,
                    bounds.y + 0.5f,
                    (bounds.width - 1).coerceAtLeast(1).toFloat(),
                    (bounds.height - 1).coerceAtLeast(1).toFloat(),
                    3f
                )

                val inset = min(4, min(bounds.width, bounds.height) / 4).coerceAtLeast(1)
                val swW = (bounds.width - inset * 2).coerceAtLeast(1).toFloat()
                val swH = (bounds.height - inset * 2).coerceAtLeast(1).toFloat()
                ctx.setFillColor(swatchColor)
                ctx.fillRect((bounds.x + inset).toFloat(), (bounds.y + inset).toFloat(), swW, swH)
                ctx.restore()
            }
        }
    }

    private fun configureDateTimeNode(element: WebDomElement, inputType: String, node: AlienWidgetNode) {
        val defaultPlaceholder = when (inputType) {
            "date" -> "yyyy-mm-dd"
            "month" -> "yyyy-mm"
            "week" -> "yyyy-Www"
            "time" -> "--:--"
            "datetime-local" -> "yyyy-mm-dd --:--"
            else -> ""
        }
        node.customMeasure = { _, _, style ->
            val sample = WebFormInputValidator.getValue(element).ifEmpty { defaultPlaceholder }
            val padX = style.padding.left + style.padding.right + 28
            val padY = style.padding.top + style.padding.bottom + 8
            val estW = max(120, (sample.length * style.fontSizePx * 0.58f).roundToInt() + padX)
            val estH = max(24, (style.fontSizePx * 1.4f).roundToInt() + padY)
            Size(estW, estH)
        }
        node.customPaint = { ctx, bounds, style ->
            if (bounds.width > 2 && bounds.height > 2) {
                paintStandardInputFrame(ctx, bounds, element, style)
                val valStr = WebFormInputValidator.getValue(element)
                val display = valStr.ifEmpty { defaultPlaceholder }
                val textStyle = if (valStr.isEmpty()) style.copy(textColor = COLOR_MUTED_TEXT) else style
                val textRect = Rect(bounds.x + 6, bounds.y, (bounds.width - 24).coerceAtLeast(0), bounds.height)
                if (textRect.width > 0) {
                    AlienBootstrapPainter.paintText(
                        ctx = ctx,
                        text = display,
                        contentBounds = textRect,
                        style = textStyle,
                        verticalCenter = true,
                        maxLines = 1
                    )
                }
                if (bounds.width > 20) {
                    val ix = bounds.right - 15f
                    val iy = bounds.y + bounds.height * 0.5f - 5f
                    ctx.save()
                    ctx.setStrokeColor(COLOR_BORDER)
                    ctx.setLineWidth(1f)
                    if (inputType == "time") {
                        ctx.beginPath()
                        ctx.arc(ix + 5f, iy + 5f, 5f, 0f, (PI * 2.0).toFloat())
                        ctx.stroke()
                        ctx.beginPath()
                        ctx.moveTo(ix + 5f, iy + 5f)
                        ctx.lineTo(ix + 5f, iy + 2.5f)
                        ctx.moveTo(ix + 5f, iy + 5f)
                        ctx.lineTo(ix + 7.5f, iy + 5f)
                        ctx.stroke()
                    } else {
                        ctx.strokeRect(ix, iy, 10f, 10f)
                        ctx.fillRect(ix, iy, 10f, 3f)
                    }
                    ctx.restore()
                }
            }
        }
    }

    private fun configureNumberNode(element: WebDomElement, node: AlienWidgetNode) {
        node.customMeasure = { _, _, style ->
            val sample = WebFormInputValidator.getValue(element).ifEmpty {
                element.getAttribute("placeholder").orEmpty().ifEmpty { "0" }
            }
            val padX = style.padding.left + style.padding.right + 28
            val padY = style.padding.top + style.padding.bottom + 8
            val estW = max(84, (sample.length * style.fontSizePx * 0.58f).roundToInt() + padX)
            val estH = max(24, (style.fontSizePx * 1.4f).roundToInt() + padY)
            Size(estW, estH)
        }
        node.customPaint = { ctx, bounds, style ->
            if (bounds.width > 2 && bounds.height > 2) {
                paintStandardInputFrame(ctx, bounds, element, style)
                val valStr = WebFormInputValidator.getValue(element)
                val placeholder = element.getAttribute("placeholder").orEmpty()
                val textToDraw = valStr.ifEmpty { placeholder }
                if (textToDraw.isNotEmpty()) {
                    val drawStyle = if (valStr.isEmpty()) style.copy(textColor = COLOR_MUTED_TEXT) else style
                    val textRect = Rect(bounds.x + 6, bounds.y, (bounds.width - 24).coerceAtLeast(0), bounds.height)
                    if (textRect.width > 0) {
                        AlienBootstrapPainter.paintText(
                            ctx = ctx,
                            text = textToDraw,
                            contentBounds = textRect,
                            style = drawStyle,
                            verticalCenter = true,
                            maxLines = 1
                        )
                    }
                }
                if (bounds.width > 22 && bounds.height > 10) {
                    val sx = bounds.right - 16f
                    val midY = bounds.y + bounds.height * 0.5f
                    ctx.save()
                    ctx.setFillColor(COLOR_BTN_BG)
                    ctx.fillRect(sx, bounds.y + 1f, 15f, (bounds.height - 2).toFloat())
                    ctx.setFillColor(style.textColor)
                    // Up arrow
                    ctx.beginPath()
                    ctx.moveTo(sx + 7.5f, midY - 6f)
                    ctx.lineTo(sx + 4f, midY - 2f)
                    ctx.lineTo(sx + 11f, midY - 2f)
                    ctx.closePath()
                    ctx.fill()
                    // Down arrow
                    ctx.beginPath()
                    ctx.moveTo(sx + 4f, midY + 2f)
                    ctx.lineTo(sx + 11f, midY + 2f)
                    ctx.lineTo(sx + 7.5f, midY + 6f)
                    ctx.closePath()
                    ctx.fill()
                    ctx.restore()
                }
            }
        }
    }

    private fun configureFileNode(element: WebDomElement, node: AlienWidgetNode) {
        node.customMeasure = { _, _, style ->
            val h = max(24, (style.fontSizePx * 1.4f).roundToInt() + style.padding.top + style.padding.bottom + 8)
            Size(220, h)
        }
        node.customPaint = { ctx, bounds, style ->
            if (bounds.width > 4 && bounds.height > 4) {
                val btnW = min(94, (bounds.width * 0.45f).roundToInt()).coerceAtLeast(36)
                val btnLabel = if (element.hasAttribute("multiple")) "Choose Files" else "Choose File"
                val count = WebFormInputValidator.getFilesCount(element)
                val statusLabel = when {
                    count == 0 -> "No file chosen"
                    count == 1 -> WebFormInputValidator.getFirstFileName(element).ifEmpty { "1 file" }
                    else -> "$count files"
                }

                ctx.save()
                ctx.setGlobalAlpha(style.opacity.coerceIn(0f, 1f))
                ctx.setFillColor(COLOR_BTN_BG)
                AlienBootstrapPainter.fillRoundedRect(
                    ctx,
                    bounds.x.toFloat(),
                    bounds.y.toFloat(),
                    btnW.toFloat(),
                    bounds.height.toFloat(),
                    3f
                )
                ctx.setStrokeColor(if (element.isFocusedState) COLOR_BORDER_FOCUS else COLOR_BORDER)
                ctx.setLineWidth(1f)
                AlienBootstrapPainter.strokeRoundedRect(
                    ctx,
                    bounds.x + 0.5f,
                    bounds.y + 0.5f,
                    (btnW - 1).toFloat(),
                    (bounds.height - 1).toFloat(),
                    3f
                )
                ctx.restore()

                val btnRect = Rect(bounds.x + 4, bounds.y, (btnW - 8).coerceAtLeast(1), bounds.height)
                AlienBootstrapPainter.paintText(
                    ctx = ctx,
                    text = btnLabel,
                    contentBounds = btnRect,
                    style = style.copy(fontSizePx = min(style.fontSizePx, 12f), textAlign = "center"),
                    verticalCenter = true,
                    maxLines = 1
                )

                val labelX = bounds.x + btnW + 6
                val labelW = (bounds.right - labelX).coerceAtLeast(0)
                if (labelW > 0) {
                    AlienBootstrapPainter.paintText(
                        ctx = ctx,
                        text = statusLabel,
                        contentBounds = Rect(labelX, bounds.y, labelW, bounds.height),
                        style = style.copy(fontSizePx = min(style.fontSizePx, 12f)),
                        verticalCenter = true,
                        maxLines = 1
                    )
                }
            }
        }
    }

    private fun configureImageInputNode(
        element: WebDomElement,
        engine: WebAlienDocumentEngine,
        node: AlienWidgetNode
    ) {
        if (!element.imageLoadedComplete && !element.getAttribute("src").isNullOrBlank()) {
            engine.loadImageElementIfNeeded(element)
        }
        node.customMeasure = { _, _, _ ->
            val attrW = element.getAttribute("width")?.toIntOrNull()?.takeIf { it > 0 }
            val attrH = element.getAttribute("height")?.toIntOrNull()?.takeIf { it > 0 }
            val buf = element.backingImageBuffer
            val w = attrW ?: buf?.width?.takeIf { it > 0 } ?: 24
            val h = attrH ?: buf?.height?.takeIf { it > 0 } ?: 24
            Size(w, h)
        }
        node.customPaint = { ctx, bounds, style ->
            val buf = element.backingImageBuffer
            if (buf != null && buf.width > 0 && buf.height > 0 && bounds.width > 0 && bounds.height > 0) {
                ctx.save()
                ctx.setGlobalAlpha(style.opacity.coerceIn(0f, 1f))
                ctx.drawImage(buf, bounds.x.toFloat(), bounds.y.toFloat(), bounds.width.toFloat(), bounds.height.toFloat())
                ctx.restore()
            } else {
                val alt = element.getAttribute("alt")?.trim().orEmpty().ifEmpty { "Submit" }
                AlienBootstrapPainter.paintText(
                    ctx = ctx,
                    text = alt,
                    contentBounds = bounds,
                    style = style,
                    verticalCenter = true,
                    maxLines = 1
                )
            }
        }
    }

    private fun configureSummaryNode(element: WebDomElement, node: AlienWidgetNode) {
        node.customPaint = { ctx, bounds, style ->
            val parentDetails = element.parentElement
            if (parentDetails != null && parentDetails.lowerTagName == "details" && bounds.width > 10 && bounds.height > 8) {
                val isOpen = parentDetails.hasAttribute("open")
                val cx = bounds.x + 6f
                val cy = bounds.y + bounds.height * 0.5f
                ctx.save()
                ctx.setGlobalAlpha(style.opacity.coerceIn(0f, 1f))
                ctx.setFillColor(style.textColor)
                ctx.beginPath()
                if (isOpen) {
                    ctx.moveTo(cx - 4f, cy - 3f)
                    ctx.lineTo(cx + 4f, cy - 3f)
                    ctx.lineTo(cx, cy + 4f)
                } else {
                    ctx.moveTo(cx - 3f, cy - 4f)
                    ctx.lineTo(cx + 4f, cy)
                    ctx.lineTo(cx - 3f, cy + 4f)
                }
                ctx.closePath()
                ctx.fill()
                ctx.restore()
            }
        }
    }

    private fun configureDialogNode(
        element: WebDomElement,
        node: AlienWidgetNode,
        resolvedStyle: WebResolvedElementStyle
    ) {
        node.customPaint = { ctx, bounds, style ->
            if (element.hasAttribute("open") && bounds.width > 2 && bounds.height > 2) {
                val isModal = element.getPluginAttachment("webview.dialogModal") == true
                ctx.save()
                ctx.setGlobalAlpha(style.opacity.coerceIn(0f, 1f))
                if (isModal) {
                    val vpW = ctx.width.toFloat()
                    val vpH = ctx.height.toFloat()
                    if (vpW > 0f && vpH > 0f) {
                        ctx.setFillColor(COLOR_DIALOG_BACKDROP)
                        ctx.fillRect(0f, 0f, vpW, vpH)
                    }
                }
                val authorHasBg = resolvedStyle.authorStyle.backgroundColor != null ||
                    resolvedStyle.inlineStyle.backgroundColor != null
                val authorHasBorder = resolvedStyle.authorStyle.borderWidth != null ||
                    resolvedStyle.inlineStyle.borderWidth != null
                if (!authorHasBg) {
                    ctx.setFillColor(RgbaColor.WHITE)
                    ctx.fillRect(bounds.x.toFloat(), bounds.y.toFloat(), bounds.width.toFloat(), bounds.height.toFloat())
                }
                if (!authorHasBorder) {
                    ctx.setStrokeColor(RgbaColor(0, 0, 0, 255))
                    ctx.setLineWidth(2f)
                    ctx.strokeRect(
                        bounds.x + 1f,
                        bounds.y + 1f,
                        (bounds.width - 2).coerceAtLeast(1).toFloat(),
                        (bounds.height - 2).coerceAtLeast(1).toFloat()
                    )
                }
                ctx.restore()
            }
        }
    }

    private fun paintStandardInputFrame(
        ctx: ImageBuffer2DContext,
        bounds: Rect,
        element: WebDomElement,
        style: AlienResolvedVisualStyle
    ) {
        val resolved = element.cachedResolvedElementStyle
        val authorHasBg = resolved != null && (
            resolved.authorStyle.backgroundColor != null ||
                resolved.inlineStyle.backgroundColor != null ||
                resolved.resolvedExtraProperties.containsKey("background") ||
                resolved.resolvedExtraProperties.containsKey("background-color")
            )
        val authorHasBorder = resolved != null && (
            resolved.authorStyle.borderWidth != null ||
                resolved.inlineStyle.borderWidth != null ||
                resolved.authorStyle.borderStyle != null ||
                resolved.inlineStyle.borderStyle != null
            )
        ctx.save()
        ctx.setGlobalAlpha(style.opacity.coerceIn(0f, 1f))
        if (!authorHasBg) {
            ctx.setFillColor(RgbaColor.WHITE)
            ctx.fillRect(bounds.x.toFloat(), bounds.y.toFloat(), bounds.width.toFloat(), bounds.height.toFloat())
        }
        if (!authorHasBorder) {
            ctx.setStrokeColor(if (element.isFocusedState) COLOR_BORDER_FOCUS else COLOR_BORDER)
            ctx.setLineWidth(1f)
            ctx.strokeRect(
                bounds.x + 0.5f,
                bounds.y + 0.5f,
                (bounds.width - 1).coerceAtLeast(1).toFloat(),
                (bounds.height - 1).coerceAtLeast(1).toFloat()
            )
        }
        ctx.restore()
    }

    private fun parseHexColorOrBlack(hex: String): RgbaColor {
        if (hex.length == 7 && hex[0] == '#') {
            val r = hex.substring(1, 3).toIntOrNull(16)
            val g = hex.substring(3, 5).toIntOrNull(16)
            val b = hex.substring(5, 7).toIntOrNull(16)
            if (r != null && g != null && b != null) {
                return RgbaColor(r, g, b, 255)
            }
        }
        return RgbaColor(0, 0, 0, 255)
    }
}
