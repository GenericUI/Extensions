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
        recognizeCDATA = true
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

    fun parseFragment(
        html: String,
        contextElement: WebDomElement?,
        ownerDoc: WebDomDocument
    ): List<WebDomNode> {
        if (html.isEmpty()) return emptyList()
        val contextIsSvg = contextElement?.namespaceURI == WebDomElement.SVG_NAMESPACE &&
            contextElement.lowerTagName != "foreignobject"
        val sourceNodes: List<DomNode> = if (contextIsSvg) {
            val wrapped = DomHandler.parseDocument("<svg>$html</svg>", HTML_OPTIONS)
            val svgRoot = wrapped.children.firstOrNull { it is DomElement && it.name.equals("svg", ignoreCase = true) } as? DomElement
            svgRoot?.children ?: emptyList()
        } else {
            DomHandler.parseDocument(html, HTML_OPTIONS).children
        }

        val container = WebDomDocumentFragment(ownerDoc)
        val startNs = if (contextIsSvg) WebDomElement.SVG_NAMESPACE else WebDomElement.HTML_NAMESPACE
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
        val rootHtml = WebDomElement("html", WebDomElement.HTML_NAMESPACE, targetDoc)
        val headEl = WebDomElement("head", WebDomElement.HTML_NAMESPACE, targetDoc)
        val bodyEl = WebDomElement("body", WebDomElement.HTML_NAMESPACE, targetDoc)
        rootHtml.appendChild(headEl)
        rootHtml.appendChild(bodyEl)

        var inHead = true

        fun routeHtmlTopLevel(node: DomNode) {
            when (node) {
                is DomProcessingInstruction -> {
                    if (node.name.equals("!doctype", ignoreCase = true)) {
                        parsedDoctype = WebDomDocumentType(parseDoctypeName(node), ownerDoc = targetDoc)
                    }
                }
                is DomComment -> {
                    val dest = if (inHead) headEl else bodyEl
                    dest.appendChild(WebDomComment(node.data, targetDoc))
                }
                is DomText -> {
                    if (inHead && node.data.isBlank()) return
                    inHead = false
                    appendMergedText(bodyEl, node.data, targetDoc)
                }
                is DomCdata -> {
                    val raw = collectCdataText(node)
                    if (raw.isEmpty()) return
                    if (inHead && raw.isBlank()) return
                    inHead = false
                    appendMergedText(bodyEl, raw, targetDoc)
                }
                is DomElement -> {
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
        val childParentNs = when {
            xmlMode -> el.namespaceURI
            ns == WebDomElement.SVG_NAMESPACE && lower == "foreignobject" -> WebDomElement.HTML_NAMESPACE
            else -> ns ?: WebDomElement.HTML_NAMESPACE
        }
        for (child in domEl.children) {
            convertNodeInto(child, mountTarget, childParentNs, ownerDoc, xmlMode)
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

    private fun parseDoctypeName(pi: DomProcessingInstruction): String {
        val body = pi.data.trim()
        val rest = when {
            body.startsWith("!doctype", ignoreCase = true) -> body.substring(8).trim()
            body.startsWith("doctype", ignoreCase = true) -> body.substring(7).trim()
            else -> body
        }
        if (rest.isEmpty()) return "html"
        var i = 0
        while (i < rest.length && !rest[i].isWhitespace() && rest[i] != '>') {
            i++
        }
        return rest.substring(0, i).lowercase().ifEmpty { "html" }
    }
}
