package com.nexustools.genericui.ext.webview.desktop.dom

import com.nexustools.knode.htmlparser.DomCdata
import com.nexustools.knode.htmlparser.DomComment
import com.nexustools.knode.htmlparser.DomDocument
import com.nexustools.knode.htmlparser.DomElement
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.htmlparser.DomNode
import com.nexustools.knode.htmlparser.DomProcessingInstruction
import com.nexustools.knode.htmlparser.DomText
import com.nexustools.knode.htmlparser.HtmlParserOptions

/**
 * Shared adapter bridging `knode:extensions:htmlparser` ([DomHandler], [DomDocument], [DomElement])
 * into WebView's live mutable [WebDomDocument] and [WebDomNode] DOM hierarchy with HTML5 head/body
 * normalization, SVG/MathML namespaces and case preservation, `<template>.content`, comments,
 * CDATA sections, and XML/SVG document parsing.
 */
internal object WebDomHtmlParser {
    val HTML_OPTIONS: HtmlParserOptions = HtmlParserOptions(
        xmlMode = false,
        decodeEntities = true,
        lowerCaseTags = true,
        lowerCaseAttributeNames = false,
        recognizeSelfClosing = false,
        recognizeCDATA = false
    )

    val XML_OPTIONS: HtmlParserOptions = HtmlParserOptions(
        xmlMode = true,
        decodeEntities = true
    )

    private val HEAD_TAG_SET = setOf("title", "meta", "link", "style", "base", "script", "template")

    private val SVG_CASE_MAP = mapOf(
        "lineargradient" to "linearGradient",
        "radialgradient" to "radialGradient",
        "clippath" to "clipPath",
        "textpath" to "textPath",
        "foreignobject" to "foreignObject",
        "fegaussianblur" to "feGaussianBlur",
        "feoffset" to "feOffset",
        "feblend" to "feBlend",
        "fecolormatrix" to "feColorMatrix",
        "fecomposite" to "feComposite",
        "femerge" to "feMerge",
        "femergenode" to "feMergeNode",
        "feflood" to "feFlood",
        "fefunca" to "feFuncA",
        "fefuncb" to "feFuncB",
        "fefuncg" to "feFuncG",
        "fefuncr" to "feFuncR",
        "fediffuselighting" to "feDiffuseLighting",
        "fedisplacementmap" to "feDisplacementMap",
        "fedistantlight" to "feDistantLight",
        "fedropshadow" to "feDropShadow",
        "feimage" to "feImage",
        "femorphology" to "feMorphology",
        "fepointlight" to "fePointLight",
        "fespecularlighting" to "feSpecularLighting",
        "fespotlight" to "feSpotLight",
        "fetile" to "feTile",
        "feturbulence" to "feTurbulence",
        "animatetransform" to "animateTransform",
        "animatemotion" to "animateMotion",
        "animatecolor" to "animateColor"
    )

    fun toWebDomDocument(
        domDoc: DomDocument,
        url: String = "about:blank",
        allowStorage: Boolean = true,
        xmlMode: Boolean = false
    ): WebDomDocument = toWebDomDocument(
        domDoc = domDoc,
        targetDoc = WebDomDocument(url = url, allowStorage = allowStorage),
        xmlMode = xmlMode
    )

    fun toWebDomDocument(
        domDoc: DomDocument,
        targetDoc: WebDomDocument,
        xmlMode: Boolean = false
    ): WebDomDocument {
        if (xmlMode) {
            return buildXmlDocument(domDoc, targetDoc)
        }
        return buildHtmlDocument(domDoc, targetDoc)
    }

    private val SVG_HTML_INTEGRATION_POINTS = setOf("foreignobject", "desc", "title")
    private val MATHML_TEXT_INTEGRATION_POINTS = setOf("mi", "mo", "mn", "ms", "mtext")

    fun parseFragment(
        html: String,
        contextElement: WebDomElement?,
        ownerDoc: WebDomDocument
    ): List<WebDomNode> {
        val contextTag = contextElement?.lowerTagName
        val rawNs = contextElement?.namespaceURI
        val isHtmlContextRoot = contextTag == "html" && (rawNs == null || rawNs == WebDomElement.HTML_NAMESPACE)
        if (html.isEmpty() && !isHtmlContextRoot) return emptyList()

        val effectiveNs = if (rawNs == WebDomElement.MATHML_NAMESPACE && contextTag == "annotation-xml") {
            val enc = contextElement.getAttribute("encoding")?.trim()?.lowercase()
            if (enc == "text/html" || enc == "application/xhtml+xml") WebDomElement.HTML_NAMESPACE else rawNs
        } else {
            rawNs
        }

        val sourceNodes: List<DomNode> = DomHandler.parseFragment(
            html = html,
            contextTag = contextTag,
            contextNamespace = effectiveNs,
            options = HTML_OPTIONS
        )

        val container = WebDomDocumentFragment(ownerDoc)
        val startNs = when {
            effectiveNs == WebDomElement.SVG_NAMESPACE && contextTag !in SVG_HTML_INTEGRATION_POINTS ->
                WebDomElement.SVG_NAMESPACE
            effectiveNs == WebDomElement.MATHML_NAMESPACE && contextTag !in MATHML_TEXT_INTEGRATION_POINTS ->
                WebDomElement.MATHML_NAMESPACE
            else -> WebDomElement.HTML_NAMESPACE
        }
        for (child in sourceNodes) {
            convertNodeInto(child, container, startNs, ownerDoc, xmlMode = false)
        }
        val out = container.childNodes.toList()
        for (node in out) {
            node.parentNode = null
        }
        container.childNodes.clear()
        return out
    }

    private fun buildXmlDocument(domDoc: DomDocument, targetDoc: WebDomDocument): WebDomDocument {
        var parsedDoctype: WebDomDocumentType? = null
        var rootEl: WebDomElement? = null
        val trailingNodes = ArrayList<WebDomNode>()

        for (child in domDoc.children) {
            when (child) {
                is DomProcessingInstruction -> {
                    if (child.name.equals("!doctype", ignoreCase = true)) {
                        parsedDoctype = WebDomDocumentType(parseDoctypeName(child), ownerDoc = targetDoc)
                    }
                }
                is DomElement -> {
                    if (rootEl == null) {
                        val lower = child.name.lowercase()
                        val ns = resolveElementNamespace(child, lower, parentNs = null, xmlMode = true)
                        rootEl = convertElement(child, ns, targetDoc, xmlMode = true)
                    } else {
                        val sub = convertElement(child, resolveElementNamespace(child, child.name.lowercase(), null, xmlMode = true), targetDoc, xmlMode = true)
                        trailingNodes.add(sub)
                    }
                }
                is DomComment -> trailingNodes.add(WebDomComment(child.data, targetDoc))
                else -> {}
            }
        }

        val effectiveRoot = rootEl ?: WebDomElement("parsererror", null, targetDoc)
        targetDoc.compatMode = "CSS1Compat"
        targetDoc.rebuildDocumentRoots(parsedDoctype, effectiveRoot)
        for (extra in trailingNodes) {
            extra.ownerDocument = targetDoc
            extra.parentNode = targetDoc
            targetDoc.childNodes.add(extra)
        }
        return targetDoc
    }

    private fun buildHtmlDocument(domDoc: DomDocument, targetDoc: WebDomDocument): WebDomDocument {
        var parsedDoctype: WebDomDocumentType? = null
        var doctypeQuirks = false
        var seenContent = false
        val rootHtml = WebDomElement("html", WebDomElement.HTML_NAMESPACE, targetDoc)
        val headEl = WebDomElement("head", WebDomElement.HTML_NAMESPACE, targetDoc)
        val bodyEl = WebDomElement("body", WebDomElement.HTML_NAMESPACE, targetDoc)
        rootHtml.appendChild(headEl)
        rootHtml.appendChild(bodyEl)

        var inHead = true

        fun routeHtmlTopLevel(node: DomNode) {
            when (node) {
                is DomProcessingInstruction -> {
                    if (node.name.equals("!doctype", ignoreCase = true) &&
                        parsedDoctype == null &&
                        !seenContent
                    ) {
                        val info = parseDoctypeInfo(node)
                        parsedDoctype = WebDomDocumentType(
                            name = info.name,
                            publicId = info.publicId,
                            systemId = info.systemId,
                            ownerDoc = targetDoc
                        )
                        doctypeQuirks = info.isQuirks
                    }
                }
                is DomComment -> {
                    val dest = if (inHead) headEl else bodyEl
                    dest.appendChild(WebDomComment(node.data, targetDoc))
                }
                is DomText -> {
                    if (inHead && node.data.isBlank()) return
                    seenContent = true
                    inHead = false
                    appendMergedText(bodyEl, node.data, targetDoc)
                }
                is DomCdata -> {
                    val raw = collectCdataText(node)
                    if (raw.isEmpty()) return
                    if (inHead && raw.isBlank()) return
                    seenContent = true
                    inHead = false
                    appendMergedText(bodyEl, raw, targetDoc)
                }
                is DomElement -> {
                    seenContent = true
                    val lower = node.name.lowercase()
                    when (lower) {
                        "html" -> {
                            copyAttributes(node, rootHtml)
                            for (hc in node.children) {
                                routeHtmlTopLevel(hc)
                            }
                        }
                        "head" -> {
                            copyAttributes(node, headEl)
                            for (hc in node.children) {
                                convertNodeInto(hc, headEl, WebDomElement.HTML_NAMESPACE, targetDoc, xmlMode = false)
                            }
                            inHead = false
                        }
                        "body" -> {
                            copyAttributes(node, bodyEl)
                            inHead = false
                            for (bc in node.children) {
                                convertNodeInto(bc, bodyEl, WebDomElement.HTML_NAMESPACE, targetDoc, xmlMode = false)
                            }
                        }
                        else -> {
                            if (inHead && lower in HEAD_TAG_SET) {
                                convertNodeInto(node, headEl, WebDomElement.HTML_NAMESPACE, targetDoc, xmlMode = false)
                            } else {
                                inHead = false
                                convertNodeInto(node, bodyEl, WebDomElement.HTML_NAMESPACE, targetDoc, xmlMode = false)
                            }
                        }
                    }
                }
            }
        }

        for (child in domDoc.children) {
            routeHtmlTopLevel(child)
        }

        targetDoc.compatMode = if (parsedDoctype == null || doctypeQuirks) "BackCompat" else "CSS1Compat"
        targetDoc.rebuildDocumentRoots(parsedDoctype, rootHtml)
        return targetDoc
    }

    private fun convertNodeInto(
        node: DomNode,
        targetParent: WebDomNode,
        parentNs: String?,
        ownerDoc: WebDomDocument,
        xmlMode: Boolean
    ) {
        when (node) {
            is DomText -> {
                if (node.data.isEmpty()) return
                appendMergedText(targetParent, node.data, ownerDoc)
            }
            is DomCdata -> {
                val raw = collectCdataText(node)
                if (raw.isEmpty()) return
                appendMergedText(targetParent, raw, ownerDoc)
            }
            is DomComment -> {
                targetParent.appendChild(WebDomComment(node.data, ownerDoc))
            }
            is DomElement -> {
                val lower = node.name.lowercase()
                val ns = resolveElementNamespace(node, lower, parentNs, xmlMode)
                val converted = convertElement(node, ns, ownerDoc, xmlMode)
                targetParent.appendChild(converted)
            }
            is DomProcessingInstruction -> Unit
        }
    }

    private fun convertElement(
        domEl: DomElement,
        ns: String?,
        ownerDoc: WebDomDocument,
        xmlMode: Boolean
    ): WebDomElement {
        val lower = domEl.name.lowercase()
        val actualTag = when {
            xmlMode -> domEl.name
            ns == WebDomElement.SVG_NAMESPACE -> SVG_CASE_MAP[lower] ?: domEl.name
            else -> lower
        }
        val el = WebDomElement(actualTag, ns, ownerDoc)
        copyAttributes(domEl, el)

        val mountTarget: WebDomNode = if (!xmlMode && el.isTemplateTag) el.templateContent else el
        val childOwnerDoc = if (!xmlMode && el.isTemplateTag) ownerDoc.associatedInertTemplateDocument else ownerDoc
        val childParentNs = when {
            xmlMode -> el.namespaceURI
            ns == WebDomElement.SVG_NAMESPACE && lower == "foreignobject" -> WebDomElement.HTML_NAMESPACE
            else -> ns ?: WebDomElement.HTML_NAMESPACE
        }
        for (child in domEl.children) {
            convertNodeInto(child, mountTarget, childParentNs, childOwnerDoc, xmlMode)
        }
        return el
    }

    private fun resolveElementNamespace(
        domEl: DomElement,
        lowerTag: String,
        parentNs: String?,
        xmlMode: Boolean
    ): String? {
        if (xmlMode) {
            val explicitXmlns = domEl.attribs["xmlns"]?.trim()?.takeIf { it.isNotEmpty() }
            if (explicitXmlns != null) return explicitXmlns
            if (lowerTag == "svg" && parentNs == null) return WebDomElement.SVG_NAMESPACE
            return parentNs
        }
        return when {
            lowerTag == "svg" -> WebDomElement.SVG_NAMESPACE
            lowerTag == "math" -> WebDomElement.MATHML_NAMESPACE
            parentNs == WebDomElement.SVG_NAMESPACE -> WebDomElement.SVG_NAMESPACE
            parentNs == WebDomElement.MATHML_NAMESPACE -> WebDomElement.MATHML_NAMESPACE
            else -> WebDomElement.HTML_NAMESPACE
        }
    }

    private fun copyAttributes(src: DomElement, dst: WebDomElement) {
        for ((k, v) in src.attribs) {
            dst.setAttribute(k, v)
        }
    }

    private fun appendMergedText(parent: WebDomNode, text: String, ownerDoc: WebDomDocument) {
        val last = parent.lastChild
        if (last is WebDomText) {
            last.data += text
        } else {
            parent.appendChild(WebDomText(text, ownerDoc))
        }
    }

    private fun collectCdataText(cdata: DomCdata): String = buildString {
        for (child in cdata.children) {
            if (child is DomText) append(child.data)
        }
    }

    private data class DoctypeInfo(
        val name: String,
        val publicId: String,
        val systemId: String,
        val isQuirks: Boolean
    )

    private fun parseDoctypeInfo(pi: DomProcessingInstruction): DoctypeInfo {
        val body = pi.data.trim()
        val rest = when {
            body.startsWith("!doctype", ignoreCase = true) -> body.substring(8).trim()
            body.startsWith("doctype", ignoreCase = true) -> body.substring(7).trim()
            else -> body
        }
        if (rest.isEmpty()) {
            return DoctypeInfo(name = "", publicId = "", systemId = "", isQuirks = true)
        }
        var i = 0
        while (i < rest.length && !rest[i].isWhitespace() && rest[i] != '>') {
            i++
        }
        val name = rest.substring(0, i).lowercase()
        val tail = rest.substring(i).trim()
        if (name.isEmpty()) {
            return DoctypeInfo(name = "", publicId = "", systemId = "", isQuirks = true)
        }
        if (tail.isEmpty()) {
            return DoctypeInfo(
                name = name,
                publicId = "",
                systemId = "",
                isQuirks = !name.equals("html", ignoreCase = true)
            )
        }

        var publicId = ""
        var systemId = ""
        var hasSystemId = false
        var malformed = false
        var pos = 0

        fun readQuoted(startPos: Int): Pair<String?, Int> {
            var p = startPos
            while (p < tail.length && tail[p].isWhitespace()) p++
            if (p >= tail.length) return null to p
            val q = tail[p]
            if (q != '"' && q != '\'') return null to p
            val close = tail.indexOf(q, p + 1)
            return if (close < 0) null to tail.length else tail.substring(p + 1, close) to (close + 1)
        }

        when {
            tail.startsWith("PUBLIC", ignoreCase = true) && (tail.length == 6 || tail[6].isWhitespace()) -> {
                pos = 6
                val (pub, nextPos) = readQuoted(pos)
                if (pub == null) {
                    malformed = true
                } else {
                    publicId = pub
                    pos = nextPos
                    val (sys, afterSys) = readQuoted(pos)
                    if (sys != null) {
                        systemId = sys
                        hasSystemId = true
                        pos = afterSys
                    }
                }
            }
            tail.startsWith("SYSTEM", ignoreCase = true) && (tail.length == 6 || tail[6].isWhitespace()) -> {
                pos = 6
                val (sys, nextPos) = readQuoted(pos)
                if (sys == null) {
                    malformed = true
                } else {
                    systemId = sys
                    hasSystemId = true
                    pos = nextPos
                }
            }
            else -> malformed = true
        }

        val isQuirks = malformed ||
            !name.equals("html", ignoreCase = true) ||
            isQuirkTriggeringIds(publicId, systemId, hasSystemId)

        return DoctypeInfo(
            name = name,
            publicId = publicId,
            systemId = systemId,
            isQuirks = isQuirks
        )
    }

    private fun isQuirkTriggeringIds(publicId: String, systemId: String, hasSystemId: Boolean): Boolean {
        if (hasSystemId && systemId.equals("http://www.ibm.com/data/dtd/v11/ibmxhtml1-transitional.dtd", ignoreCase = true)) {
            return true
        }
        if (publicId.isEmpty()) return false
        val pubLower = publicId.lowercase()
        if (pubLower == "html" ||
            pubLower == "-//w3o//dtd w3 html strict 3.0//en//" ||
            pubLower == "-/w3c/dtd html 4.0 transitional/en"
        ) {
            return true
        }
        if (!hasSystemId && (
                pubLower.startsWith("-//w3c//dtd html 4.01 frameset//") ||
                    pubLower.startsWith("-//w3c//dtd html 4.01 transitional//")
                )
        ) {
            return true
        }
        return pubLower.startsWith("-//w3c//dtd html 4.0 transitional//") ||
            pubLower.startsWith("-//w3c//dtd html 4.0 frameset//") ||
            pubLower.startsWith("-//w3c//dtd html 3") ||
            pubLower.startsWith("-//w3c//dtd w3 html//") ||
            pubLower.startsWith("-//ietf//dtd html") ||
            pubLower.startsWith("-//netscape comm. corp.//dtd") ||
            pubLower.startsWith("-//microsoft//dtd internet explorer") ||
            pubLower.startsWith("-//sun microsystems corp.//dtd hotjava") ||
            pubLower.startsWith("-//o'reilly and associates//dtd html") ||
            pubLower.startsWith("-//spyglass//dtd html") ||
            pubLower.startsWith("-//softquad") ||
            pubLower.startsWith("-//sq//dtd html") ||
            pubLower.startsWith("-//webtechs//dtd mozilla html") ||
            pubLower.startsWith("-//advasoft ltd//dtd html") ||
            pubLower.startsWith("-//as//dtd html") ||
            pubLower.startsWith("-//metrius//dtd metrius") ||
            pubLower.startsWith("-//w3o//dtd w3 html 3.0//") ||
            pubLower.startsWith("+//silmaril//dtd html pro")
    }

    private fun parseDoctypeName(pi: DomProcessingInstruction): String =
        parseDoctypeInfo(pi).name.ifEmpty { "html" }
}
