package com.nexustools.genericui.ext.webview.desktop.devtools

import com.nexustools.genericui.ext.webview.WebViewContextMenuTarget
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomDocument
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomNode
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomNodeType
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.knode.codecs.BinaryValue

/**
 * Assigns stable integer CDP node IDs to [WebDomNode] instances within a document session,
 * serializes DOM trees/subtrees, computes CSS box-model quads, and builds hit-test context
 * menu targets.
 */
internal class DevToolsNodeRegistry {

    private var nextNodeId: Int = 1
    private val nodeToId = LinkedHashMap<WebDomNode, Int>()
    private val idToNode = LinkedHashMap<Int, WebDomNode>()

    fun resetForDocument(doc: WebDomDocument) {
        nodeToId.clear()
        idToNode.clear()
        nextNodeId = 1
        ensureNodeId(doc)
    }

    fun ensureNodeId(node: WebDomNode): Int {
        nodeToId[node]?.let { return it }
        val assigned = nextNodeId++
        nodeToId[node] = assigned
        idToNode[assigned] = node
        return assigned
    }

    fun nodeForId(nodeId: Int): WebDomNode? = idToNode[nodeId]

    fun elementForId(nodeId: Int): WebDomElement? = idToNode[nodeId] as? WebDomElement

    fun idForNode(node: WebDomNode): Int? = nodeToId[node]

    fun unregisterSubtree(node: WebDomNode) {
        val existingId = nodeToId.remove(node)
        if (existingId != null) {
            idToNode.remove(existingId)
        }
        for (child in node.childNodes) {
            unregisterSubtree(child)
        }
    }

    fun countDomNodes(root: WebDomNode): Int {
        var total = 1
        for (child in root.childNodes) {
            total += countDomNodes(child)
        }
        return total
    }

    fun serializeNode(node: WebDomNode, depth: Int): BinaryValue {
        val id = ensureNodeId(node)
        val obj = LinkedHashMap<String, BinaryValue>()
        obj["nodeId"] = BinaryValue.ofInt(id)
        obj["backendNodeId"] = BinaryValue.ofInt(id)
        obj["nodeType"] = BinaryValue.ofInt(node.nodeType)
        obj["nodeName"] = BinaryValue.ofString(node.nodeName)
        val local = when (node) {
            is WebDomElement -> node.localName
            else -> ""
        }
        obj["localName"] = BinaryValue.ofString(local)
        obj["nodeValue"] = BinaryValue.ofString(node.nodeValue ?: "")

        if (node is WebDomDocument) {
            obj["documentURL"] = BinaryValue.ofString(node.url)
            obj["baseURL"] = BinaryValue.ofString(node.url)
        }
        if (node is WebDomElement) {
            val attrs = ArrayList<BinaryValue>()
            for (attrName in node.getAttributeNames()) {
                val attrValue = node.getAttribute(attrName) ?: ""
                attrs.add(BinaryValue.ofString(attrName))
                attrs.add(BinaryValue.ofString(attrValue))
            }
            obj["attributes"] = BinaryValue.ofArray(attrs)
        }

        val visibleChildren = node.childNodes.filter { child ->
            child.nodeType != WebDomNodeType.TEXT_NODE || child.textContent.isNotBlank()
        }
        obj["childNodeCount"] = BinaryValue.ofInt(visibleChildren.size)

        if (depth != 0) {
            val nextDepth = if (depth > 0) depth - 1 else -1
            val serializedChildren = visibleChildren.map { child -> serializeNode(child, nextDepth) }
            obj["children"] = BinaryValue.ofArray(serializedChildren)
        }
        return BinaryValue.ofObject(obj)
    }

    fun buildCssSelector(element: WebDomElement): String {
        val parts = ArrayList<String>()
        var cur: WebDomElement? = element
        var hops = 0
        while (cur != null && hops < 5) {
            val tag = cur.lowerTagName
            val idAttr = cur.getAttribute("id")?.trim().orEmpty()
            if (idAttr.isNotEmpty()) {
                parts.add(0, "$tag#$idAttr")
                break
            }
            val classAttr = cur.getAttribute("class")?.trim().orEmpty()
            val classes = classAttr.split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2)
            val part = buildString {
                append(tag)
                for (cls in classes) {
                    append('.').append(cls)
                }
            }
            parts.add(0, part)
            cur = cur.parentElement
            hops++
        }
        return parts.joinToString(" > ")
    }

    fun buildContextMenuTarget(
        element: WebDomElement?,
        x: Float,
        y: Float,
        selectedText: String? = null
    ): WebViewContextMenuTarget {
        if (element == null) {
            return WebViewContextMenuTarget(
                nodeId = 0,
                selectedText = selectedText?.takeIf { it.isNotEmpty() },
                x = x,
                y = y
            )
        }
        val nodeId = ensureNodeId(element)
        var linkUrl: String? = null
        var imageUrl: String? = null
        var editable = false
        var cur: WebDomElement? = element
        while (cur != null) {
            val tag = cur.lowerTagName
            if (linkUrl == null && (tag == "a" || tag == "area")) {
                linkUrl = cur.getAttribute("href")?.trim()?.takeIf { it.isNotEmpty() }
            }
            if (imageUrl == null && tag == "img") {
                imageUrl = cur.getAttribute("src")?.trim()?.takeIf { it.isNotEmpty() }
            }
            if (!editable && (tag == "input" || tag == "textarea" || cur.getAttribute("contenteditable") == "true")) {
                editable = true
            }
            cur = cur.parentElement
        }
        return WebViewContextMenuTarget(
            nodeId = nodeId,
            linkUrl = linkUrl,
            imageUrl = imageUrl,
            selectedText = selectedText?.takeIf { it.isNotEmpty() },
            isEditable = editable,
            tagName = element.lowerTagName,
            selector = buildCssSelector(element),
            x = x,
            y = y
        )
    }

    fun computeBoxModel(engine: WebAlienDocumentEngine, element: WebDomElement): BinaryValue {
        engine.ensureLayoutSynced()
        val domRect = engine.computeDomRect(element)
        val computed = engine.getComputedStyleMap(element)

        fun px(prop: String): Double {
            val raw = computed[prop]?.trim()?.removeSuffix("px") ?: return 0.0
            return raw.toDoubleOrNull() ?: 0.0
        }

        val marginTop = px("margin-top")
        val marginRight = px("margin-right")
        val marginBottom = px("margin-bottom")
        val marginLeft = px("margin-left")

        val borderTop = px("border-top-width")
        val borderRight = px("border-right-width")
        val borderBottom = px("border-bottom-width")
        val borderLeft = px("border-left-width")

        val padTop = px("padding-top")
        val padRight = px("padding-right")
        val padBottom = px("padding-bottom")
        val padLeft = px("padding-left")

        val borderX = domRect.left
        val borderY = domRect.top
        val borderW = domRect.width.coerceAtLeast(0.0)
        val borderH = domRect.height.coerceAtLeast(0.0)

        val padX = borderX + borderLeft
        val padY = borderY + borderTop
        val padW = (borderW - borderLeft - borderRight).coerceAtLeast(0.0)
        val padH = (borderH - borderTop - borderBottom).coerceAtLeast(0.0)

        val contentX = padX + padLeft
        val contentY = padY + padTop
        val contentW = (padW - padLeft - padRight).coerceAtLeast(0.0)
        val contentH = (padH - padTop - padBottom).coerceAtLeast(0.0)

        val marginX = borderX - marginLeft
        val marginY = borderY - marginTop
        val marginW = borderW + marginLeft + marginRight
        val marginH = borderH + marginTop + marginBottom

        fun quad(x: Double, y: Double, w: Double, h: Double): BinaryValue = BinaryValue.ofArray(
            listOf(
                BinaryValue.ofDouble(x), BinaryValue.ofDouble(y),
                BinaryValue.ofDouble(x + w), BinaryValue.ofDouble(y),
                BinaryValue.ofDouble(x + w), BinaryValue.ofDouble(y + h),
                BinaryValue.ofDouble(x), BinaryValue.ofDouble(y + h)
            )
        )

        return BinaryValue.ofObject(
            linkedMapOf(
                "model" to BinaryValue.ofObject(
                    linkedMapOf(
                        "content" to quad(contentX, contentY, contentW, contentH),
                        "padding" to quad(padX, padY, padW, padH),
                        "border" to quad(borderX, borderY, borderW, borderH),
                        "margin" to quad(marginX, marginY, marginW, marginH),
                        "width" to BinaryValue.ofInt(borderW.toInt()),
                        "height" to BinaryValue.ofInt(borderH.toInt()),
                        "marginInsets" to insetsObj(marginTop, marginRight, marginBottom, marginLeft),
                        "borderInsets" to insetsObj(borderTop, borderRight, borderBottom, borderLeft),
                        "paddingInsets" to insetsObj(padTop, padRight, padBottom, padLeft),
                        "contentSize" to BinaryValue.ofObject(
                            mapOf(
                                "width" to BinaryValue.ofDouble(contentW),
                                "height" to BinaryValue.ofDouble(contentH)
                            )
                        )
                    )
                )
            )
        )
    }

    private fun insetsObj(top: Double, right: Double, bottom: Double, left: Double): BinaryValue =
        BinaryValue.ofObject(
            linkedMapOf(
                "top" to BinaryValue.ofDouble(top),
                "right" to BinaryValue.ofDouble(right),
                "bottom" to BinaryValue.ofDouble(bottom),
                "left" to BinaryValue.ofDouble(left)
            )
        )
}
