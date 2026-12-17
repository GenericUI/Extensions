package com.nexustools.genericui.ext.svg.webview

import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.ext.alien.AlienExtension
import com.nexustools.genericui.ext.alien.AlienWidgetNode
import com.nexustools.genericui.ext.svg.Svg
import com.nexustools.genericui.ext.svg.SvgForeignObject
import com.nexustools.genericui.ext.svg.alien.SvgAlienImpl
import com.nexustools.genericui.ext.webview.desktop.css.WebCssStylesheetCompiler
import com.nexustools.genericui.ext.webview.desktop.css.WebResolvedElementStyle
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomNode
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomText
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.htmlparser.DomHandler
import kotlinx.coroutines.CancellationException
import kotlin.math.roundToInt

/**
 * Coordinates inline `<svg>` DOM-to-[SvgAlienImpl] synchronization, CSS style & `currentColor`
 * injection, cross-SVG `<use>`/`<symbol>` resolution, raster cache invalidation, and disposal.
 */
object WebSvgElementController {
    const val ATTACHMENT_SVG_KEY: String = "genericui.svg.component"
    const val ATTACHMENT_MARKUP_KEY: String = "genericui.svg.markup"

    private val CURRENT_COLOR_REGEX = Regex("currentcolor", RegexOption.IGNORE_CASE)
    private val SVG_STYLE_PROPS = listOf(
        "fill",
        "fill-rule",
        "stroke",
        "stroke-width",
        "stroke-linecap",
        "stroke-linejoin",
        "stroke-dasharray",
        "stroke-dashoffset",
        "fill-opacity",
        "stroke-opacity",
        "visibility"
    )

    fun getBackingSvg(element: WebDomElement): Svg? =
        element.getPluginAttachment(ATTACHMENT_SVG_KEY) as? Svg

    fun clearAttachments(element: WebDomElement) {
        element.removePluginAttachment(ATTACHMENT_SVG_KEY)
        element.removePluginAttachment(ATTACHMENT_MARKUP_KEY)
    }

    fun obtainOrUpdateAlienNode(
        element: WebDomElement,
        engine: WebAlienDocumentEngine,
        resolvedStyle: WebResolvedElementStyle? = null
    ): AlienWidgetNode? {
        val markup = prepareStyledSvgMarkup(element, engine, resolvedStyle)
        val prevMarkup = element.getPluginAttachment(ATTACHMENT_MARKUP_KEY) as? String
        val existing = (engine.getPluginAlienImpl(element) as? SvgAlienImpl)?.takeIf { !it.isDisposed }
        if (existing != null && prevMarkup == markup) {
            getBackingSvg(element)?.let { prevSvg ->
                syncPresentationalPreferredSize(element, prevSvg, existing, engine, resolvedStyle)
            }
            if (element.alienNode !== existing.node) {
                engine.bindAlienNodeToElement(element, existing.node)
            }
            return existing.node
        }
        return try {
            val svgComp = Svg.fromXml(markup)
            val impl = existing ?: ((AlienExtension.createExtensionNativeImpl(
                svgComp,
                engine.session,
                engine.hostFactory
            ) as? SvgAlienImpl) ?: SvgAlienImpl(svgComponent = svgComp, session = engine.session))
            impl.foreignObjectRenderer = { fo, foWidthPx, foHeightPx ->
                renderForeignObjectHtml(fo, foWidthPx, foHeightPx, engine)
            }
            impl.syncSvgScene(svgComp)
            syncPresentationalPreferredSize(element, svgComp, impl, engine, resolvedStyle)
            element.setPluginAttachment(ATTACHMENT_SVG_KEY, svgComp)
            element.setPluginAttachment(ATTACHMENT_MARKUP_KEY, markup)
            engine.attachPluginAlienImpl(element, impl)
            engine.bindAlienNodeToElement(element, impl.node)
            impl.node
        } catch (e: CancellationException) {
            throw e
        } catch (err: Error) {
            throw err
        } catch (t: Exception) {
            engine.emitDiagnostic("warn", "Ignoring malformed inline <svg>: ${t.message}")
            element.setPluginAttachment(ATTACHMENT_MARKUP_KEY, markup)
            null
        }
    }

    private fun syncPresentationalPreferredSize(
        svgEl: WebDomElement,
        svgComp: Svg,
        impl: SvgAlienImpl,
        engine: WebAlienDocumentEngine,
        resolvedStyle: WebResolvedElementStyle?
    ) {
        val style = resolvedStyle ?: engine.cssResolver.resolveElementStyle(
            svgEl,
            engine.session.viewportWidth,
            engine.session.viewportHeight
        )
        val hasCssWidth = style.mergedStyle.width != null ||
            !style.resolvedExtraProperties["width"].isNullOrBlank()
        val hasCssHeight = style.mergedStyle.height != null ||
            !style.resolvedExtraProperties["height"].isNullOrBlank()
        if (hasCssWidth || hasCssHeight) {
            if (impl.node.preferredSize != null) {
                impl.node.preferredSize = null
                impl.node.markMeasureDirty()
                impl.node.invalidateBounds()
            }
            return
        }

        val rawWAttr = svgEl.getAttribute("width")?.trim()
        val rawHAttr = svgEl.getAttribute("height")?.trim()
        if (rawWAttr?.endsWith("%") == true || rawHAttr?.endsWith("%") == true) {
            if (impl.node.preferredSize != null) {
                impl.node.preferredSize = null
                impl.node.markMeasureDirty()
                impl.node.invalidateBounds()
            }
            return
        }

        val hasNumericW = !rawWAttr.isNullOrEmpty() && svgComp.svgWidth != null && svgComp.svgWidth!! > 0f
        val hasNumericH = !rawHAttr.isNullOrEmpty() && svgComp.svgHeight != null && svgComp.svgHeight!! > 0f
        val nextPref = if (hasNumericW || hasNumericH) {
            val vb = svgComp.viewBox
            val vbRatio = vb?.takeIf { it.width > 0f && it.height > 0f }?.let { it.width / it.height }
            val rawW = if (hasNumericW) svgComp.svgWidth else null
            val rawH = if (hasNumericH) svgComp.svgHeight else null
            val prefW = rawW ?: if (rawH != null && vbRatio != null) rawH * vbRatio else vb?.width?.takeIf { it > 0f } ?: 300f
            val prefH = rawH ?: if (rawW != null && vbRatio != null) rawW / vbRatio else vb?.height?.takeIf { it > 0f } ?: 150f
            Size(prefW.roundToInt().coerceAtLeast(1), prefH.roundToInt().coerceAtLeast(1))
        } else {
            null
        }

        if (impl.node.preferredSize != nextPref) {
            impl.node.preferredSize = nextPref
            impl.node.markMeasureDirty()
            impl.node.invalidateBounds()
        }
    }

    fun prepareStyledSvgMarkup(
        svgEl: WebDomElement,
        engine: WebAlienDocumentEngine,
        rootResolvedStyle: WebResolvedElementStyle? = null
    ): String {
        val localDefinedIds = HashSet<String>()
        val referencedExternalIds = LinkedHashSet<String>()
        collectIdsAndUseRefs(svgEl, localDefinedIds, referencedExternalIds)
        referencedExternalIds.removeAll(localDefinedIds)

        val rootStyle = rootResolvedStyle ?: engine.cssResolver.resolveElementStyle(
            svgEl,
            engine.session.viewportWidth,
            engine.session.viewportHeight
        )
        val rootColor = rootStyle.mergedStyle.color?.toCssRgbaString() ?: "rgb(0, 0, 0)"
        return serializeSvgNode(
            node = svgEl,
            svgRoot = svgEl,
            engine = engine,
            rootResolvedStyle = rootStyle,
            referencedExternalIds = referencedExternalIds,
            parentColorCss = rootColor,
            rewriteSymbolToGroup = false
        )
    }

    private fun collectIdsAndUseRefs(
        el: WebDomElement,
        localDefinedIds: MutableSet<String>,
        referencedExternalIds: MutableSet<String>
    ) {
        el.id.takeIf { it.isNotEmpty() }?.let { localDefinedIds.add(it) }
        if (el.lowerTagName == "use") {
            val rawHref = (el.getAttribute("href") ?: el.getAttribute("xlink:href"))?.trim().orEmpty()
            if (rawHref.startsWith("#") && rawHref.length > 1) {
                referencedExternalIds.add(rawHref.substring(1))
            }
        }
        for (c in el.children) {
            collectIdsAndUseRefs(c, localDefinedIds, referencedExternalIds)
        }
    }

    private fun normalizeSvgPaintCss(raw: String): String {
        val trimmed = raw.trim()
        val lower = trimmed.lowercase()
        if (lower == "none" || lower == "inherit" || lower.startsWith("url(")) {
            return trimmed
        }
        return WebCssStylesheetCompiler.parseCssColor(trimmed)?.toCssRgbaString() ?: trimmed
    }

    private fun buildInjectedStyleMap(
        el: WebDomElement,
        svgRoot: WebDomElement,
        engine: WebAlienDocumentEngine,
        rootResolvedStyle: WebResolvedElementStyle,
        parentColorCss: String
    ): Pair<String, String> {
        val resolved = if (el === svgRoot) {
            rootResolvedStyle
        } else {
            engine.cssResolver.resolveElementStyle(
                el,
                engine.session.viewportWidth,
                engine.session.viewportHeight
            )
        }
        val effectiveColor = resolved.mergedStyle.color?.toCssRgbaString() ?: parentColorCss
        val extra = resolved.resolvedExtraProperties
        val styleAdditions = LinkedHashMap<String, String>()
        val isDirectSvgChild = el.parentElement === svgRoot && !el.lowerTagName.equals("defs", ignoreCase = true)
        for (svgProp in SVG_STYLE_PROPS) {
            val rawV = extra[svgProp]?.takeIf { it.isNotBlank() }
                ?: if (isDirectSvgChild && el.getAttribute(svgProp) == null) {
                    svgRoot.getAttribute(svgProp)?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
            rawV?.let { raw ->
                val withCurrentColor = raw.replace(CURRENT_COLOR_REGEX, effectiveColor)
                styleAdditions[svgProp] = if (svgProp == "fill" || svgProp == "stroke") {
                    normalizeSvgPaintCss(withCurrentColor)
                } else {
                    withCurrentColor
                }
            }
        }
        resolved.mergedStyle.opacity?.let { op ->
            styleAdditions["opacity"] = op.toString()
        }
        if (resolved.mergedStyle.display == CssDisplay.NONE || extra["display"] == "none") {
            styleAdditions["display"] = "none"
        }
        resolved.mergedStyle.fontSize?.let {
            styleAdditions["font-size"] = "${resolved.fontSizePx}px"
        }
        val existingInline = el.getAttribute("style")?.trim().orEmpty()
        val mergedStyleStr = buildString {
            if (existingInline.isNotEmpty()) {
                append(existingInline.replace(CURRENT_COLOR_REGEX, effectiveColor))
                if (!existingInline.endsWith(';')) append(';')
            }
            for ((k, v) in styleAdditions) {
                append(k).append(':').append(v).append(';')
            }
        }
        return effectiveColor to mergedStyleStr
    }

    private fun serializeSvgNode(
        node: WebDomNode,
        svgRoot: WebDomElement,
        engine: WebAlienDocumentEngine,
        rootResolvedStyle: WebResolvedElementStyle,
        referencedExternalIds: Set<String>,
        parentColorCss: String,
        rewriteSymbolToGroup: Boolean
    ): String {
        if (node is WebDomText) {
            return node.data.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        }
        if (node !is WebDomElement) return ""

        val rawTag = node.tagName
        val isSym = rawTag.equals("symbol", ignoreCase = true)
        val outTag = if (rewriteSymbolToGroup && isSym) "g" else rawTag
        val (effectiveColor, injectedStyle) = buildInjectedStyleMap(
            el = node,
            svgRoot = svgRoot,
            engine = engine,
            rootResolvedStyle = rootResolvedStyle,
            parentColorCss = parentColorCss
        )

        val sb = StringBuilder()
        sb.append('<').append(outTag)
        for (k in node.getAttributeNames()) {
            if (k.equals("style", ignoreCase = true)) continue
            if (rewriteSymbolToGroup && isSym && k.equals("viewBox", ignoreCase = true)) continue
            val v = node.getAttribute(k) ?: continue
            val cleanVal = if (k.equals("fill", ignoreCase = true) || k.equals("stroke", ignoreCase = true)) {
                normalizeSvgPaintCss(v.replace(CURRENT_COLOR_REGEX, effectiveColor))
            } else {
                v
            }
            sb.append(' ').append(k).append("=\"").append(escapeAttr(cleanVal)).append('"')
        }
        if (injectedStyle.isNotEmpty()) {
            sb.append(" style=\"").append(escapeAttr(injectedStyle)).append('"')
        }
        sb.append('>')

        // If root <svg> references external cross-SVG <use href="#id"> symbols, inject them inside <defs>
        if (node === svgRoot && referencedExternalIds.isNotEmpty()) {
            sb.append("<defs>")
            for (refId in referencedExternalIds) {
                val targetDef = engine.document.getElementById(refId) ?: continue
                sb.append(
                    serializeSvgNode(
                        node = targetDef,
                        svgRoot = svgRoot,
                        engine = engine,
                        rootResolvedStyle = rootResolvedStyle,
                        referencedExternalIds = referencedExternalIds,
                        parentColorCss = effectiveColor,
                        rewriteSymbolToGroup = true
                    )
                )
            }
            sb.append("</defs>")
        }

        // Rewrite <symbol> inside <svg>'s own <defs> too so SvgDocumentParser parses it as SvgGroup
        val childRewriteSym = rewriteSymbolToGroup || rawTag.equals("defs", ignoreCase = true)
        for (c in node.childNodes) {
            sb.append(
                serializeSvgNode(
                    node = c,
                    svgRoot = svgRoot,
                    engine = engine,
                    rootResolvedStyle = rootResolvedStyle,
                    referencedExternalIds = referencedExternalIds,
                    parentColorCss = effectiveColor,
                    rewriteSymbolToGroup = childRewriteSym
                )
            )
        }
        sb.append("</").append(outTag).append('>')
        return sb.toString()
    }

    private var activeForeignObjectDepth: Int = 0

    private fun renderForeignObjectHtml(
        fo: SvgForeignObject,
        widthPx: Int,
        heightPx: Int,
        parentEngine: WebAlienDocumentEngine
    ): ImageBuffer? {
        if (fo.contentHtml.isBlank() || widthPx <= 0 || heightPx <= 0 || activeForeignObjectDepth >= 4) {
            return null
        }
        activeForeignObjectDepth++
        val foEngine = WebAlienDocumentEngine(
            initialWidth = widthPx,
            initialHeight = heightPx,
            capabilities = parentEngine.capabilities,
            allowFileAccess = false
        )
        return try {
            val wrappedHtml = if (fo.contentHtml.contains("<html", ignoreCase = true)) {
                fo.contentHtml
            } else {
                "<!DOCTYPE html><html><head><style>html,body{margin:0;padding:0;}</style></head><body>${fo.contentHtml}</body></html>"
            }
            val foDoc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(wrappedHtml, WebDomHtmlParser.HTML_OPTIONS),
                parentEngine.document.url
            )
            foEngine.replaceDocument(foDoc)
            foEngine.ensureLayoutSynced()
            val htmlBg = foDoc.documentElement?.let {
                foEngine.cssResolver.resolveElementStyle(it, widthPx, heightPx).mergedStyle.backgroundColor
            }
            val bodyBg = foDoc.body?.let {
                foEngine.cssResolver.resolveElementStyle(it, widthPx, heightPx).mergedStyle.backgroundColor
            }
            if ((htmlBg == null || htmlBg.a <= 0) && (bodyBg == null || bodyBg.a <= 0)) {
                foEngine.session.rootNode.authorComputedStyle = ComponentStyle().apply {
                    width = CssLength.px(widthPx.toFloat())
                    height = CssLength.px(heightPx.toFloat())
                    backgroundColor = RgbaColor.TRANSPARENT
                }.toComputedStyle()
                foEngine.session.offscreenBuffer.fill(RgbaColor.TRANSPARENT)
            }
            foEngine.renderAndConsumeDirtyTiles(fullFrame = true)
            foEngine.session.offscreenBuffer.toImageBuffer()
        } finally {
            foEngine.dispose()
            activeForeignObjectDepth--
        }
    }

    private fun escapeAttr(v: String): String =
        v.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")
}
