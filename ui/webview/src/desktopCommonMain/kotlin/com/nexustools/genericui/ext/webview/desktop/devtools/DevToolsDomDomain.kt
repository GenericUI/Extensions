package com.nexustools.genericui.ext.webview.desktop.devtools

import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomNode
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomSelectorMatcher
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.knode.codecs.BinaryValue

/**
 * Implements CDP `DOM.*` commands (`enable`, `getDocument`, `requestChildNodes`, `getOuterHTML`,
 * `setAttributeValue`, `removeAttribute`, `removeNode`, `getBoxModel`, `getNodeForLocation`,
 * `querySelector`, `querySelectorAll`) and emits live DOM mutation events.
 */
internal class DevToolsDomDomain(
    private val engine: WebAlienDocumentEngine,
    private val nodeRegistry: DevToolsNodeRegistry,
    private val emitEvent: (method: String, params: BinaryValue) -> Unit,
    private val renderAfterMutation: () -> Unit
) {
    var enabled: Boolean = false
        private set

    fun handle(method: String, params: BinaryValue): BinaryValue = when (method) {
        "DOM.enable" -> {
            enabled = true
            BinaryValue.ofObject(emptyMap())
        }
        "DOM.disable" -> {
            enabled = false
            BinaryValue.ofObject(emptyMap())
        }
        "DOM.getDocument" -> getDocument(params)
        "DOM.requestChildNodes" -> requestChildNodes(params)
        "DOM.getOuterHTML" -> getOuterHtml(params)
        "DOM.setAttributeValue" -> setAttributeValue(params)
        "DOM.removeAttribute" -> removeAttribute(params)
        "DOM.removeNode" -> removeNode(params)
        "DOM.getBoxModel" -> getBoxModel(params)
        "DOM.getNodeForLocation" -> getNodeForLocation(params)
        "DOM.querySelector" -> querySelector(params)
        "DOM.querySelectorAll" -> querySelectorAll(params)
        else -> BinaryValue.Null
    }

    fun onDocumentReplaced() {
        nodeRegistry.resetForDocument(engine.document)
        if (enabled) {
            emitEvent("DOM.documentUpdated", BinaryValue.ofObject(emptyMap()))
        }
    }

    fun notifyChildInserted(parent: WebDomNode, child: WebDomNode) {
        if (!enabled) return
        val parentId = nodeRegistry.ensureNodeId(parent)
        val prevSibling = child.previousSibling
        val prevId = if (prevSibling != null) nodeRegistry.idForNode(prevSibling) ?: 0 else 0
        val nodeJson = nodeRegistry.serializeNode(child, depth = 2)
        emitEvent(
            "DOM.childNodeInserted",
            BinaryValue.ofObject(
                linkedMapOf(
                    "parentNodeId" to BinaryValue.ofInt(parentId),
                    "previousNodeId" to BinaryValue.ofInt(prevId),
                    "node" to nodeJson
                )
            )
        )
    }

    fun notifyChildRemoved(parent: WebDomNode, child: WebDomNode) {
        val childId = nodeRegistry.idForNode(child)
        nodeRegistry.unregisterSubtree(child)
        if (!enabled || childId == null) return
        val parentId = nodeRegistry.ensureNodeId(parent)
        emitEvent(
            "DOM.childNodeRemoved",
            BinaryValue.ofObject(
                linkedMapOf(
                    "parentNodeId" to BinaryValue.ofInt(parentId),
                    "nodeId" to BinaryValue.ofInt(childId)
                )
            )
        )
    }

    fun notifyAttributeChanged(element: WebDomElement, name: String, newValue: String?) {
        if (!enabled) return
        val nodeId = nodeRegistry.ensureNodeId(element)
        if (newValue != null) {
            emitEvent(
                "DOM.attributeModified",
                BinaryValue.ofObject(
                    linkedMapOf(
                        "nodeId" to BinaryValue.ofInt(nodeId),
                        "name" to BinaryValue.ofString(name),
                        "value" to BinaryValue.ofString(newValue)
                    )
                )
            )
        } else {
            emitEvent(
                "DOM.attributeRemoved",
                BinaryValue.ofObject(
                    linkedMapOf(
                        "nodeId" to BinaryValue.ofInt(nodeId),
                        "name" to BinaryValue.ofString(name)
                    )
                )
            )
        }
    }

    private fun getDocument(params: BinaryValue): BinaryValue {
        val depth = params["depth"]?.asInt(-1) ?: -1
        val rootVal = nodeRegistry.serializeNode(engine.document, depth)
        return BinaryValue.ofObject(mapOf("root" to rootVal))
    }

    private fun requestChildNodes(params: BinaryValue): BinaryValue {
        val nodeId = params["nodeId"]?.asInt(0) ?: 0
        val depth = params["depth"]?.asInt(2) ?: 2
        val node = nodeRegistry.nodeForId(nodeId) ?: return BinaryValue.ofObject(emptyMap())
        val children = node.childNodes.map { child -> nodeRegistry.serializeNode(child, depth) }
        emitEvent(
            "DOM.setChildNodes",
            BinaryValue.ofObject(
                linkedMapOf(
                    "parentId" to BinaryValue.ofInt(nodeId),
                    "nodes" to BinaryValue.ofArray(children)
                )
            )
        )
        return BinaryValue.ofObject(emptyMap())
    }

    private fun getOuterHtml(params: BinaryValue): BinaryValue {
        val nodeId = params["nodeId"]?.asInt(0) ?: 0
        val node = nodeRegistry.nodeForId(nodeId) ?: engine.document
        return BinaryValue.ofObject(mapOf("outerHTML" to BinaryValue.ofString(node.serializeOuterHtml())))
    }

    private fun setAttributeValue(params: BinaryValue): BinaryValue {
        val nodeId = params["nodeId"]?.asInt(0) ?: 0
        val name = params["name"]?.asString().orEmpty()
        val value = params["value"]?.asString().orEmpty()
        val el = nodeRegistry.elementForId(nodeId)
        if (el != null && name.isNotEmpty()) {
            el.setAttribute(name, value)
            engine.markStyleAndDomDirty()
            renderAfterMutation()
        }
        return BinaryValue.ofObject(emptyMap())
    }

    private fun removeAttribute(params: BinaryValue): BinaryValue {
        val nodeId = params["nodeId"]?.asInt(0) ?: 0
        val name = params["name"]?.asString().orEmpty()
        val el = nodeRegistry.elementForId(nodeId)
        if (el != null && name.isNotEmpty()) {
            el.removeAttribute(name)
            engine.markStyleAndDomDirty()
            renderAfterMutation()
        }
        return BinaryValue.ofObject(emptyMap())
    }

    private fun removeNode(params: BinaryValue): BinaryValue {
        val nodeId = params["nodeId"]?.asInt(0) ?: 0
        val node = nodeRegistry.nodeForId(nodeId)
        val parent = node?.parentNode
        if (node != null && parent != null && node !== engine.document && node !== engine.document.documentElement) {
            parent.removeChild(node)
            engine.markStyleAndDomDirty()
            renderAfterMutation()
        }
        return BinaryValue.ofObject(emptyMap())
    }

    private fun getBoxModel(params: BinaryValue): BinaryValue {
        val nodeId = params["nodeId"]?.asInt(0) ?: 0
        val el = nodeRegistry.elementForId(nodeId) ?: engine.document.body ?: engine.document.documentElement
            ?: return BinaryValue.ofObject(emptyMap())
        return nodeRegistry.computeBoxModel(engine, el)
    }

    private fun getNodeForLocation(params: BinaryValue): BinaryValue {
        val x = params["x"]?.asDouble(0.0) ?: 0.0
        val y = params["y"]?.asDouble(0.0) ?: 0.0
        val el = engine.hitTestElement(x, y) ?: engine.document.body ?: engine.document.documentElement
        val nodeId = if (el != null) nodeRegistry.ensureNodeId(el) else 0
        return BinaryValue.ofObject(
            linkedMapOf(
                "backendNodeId" to BinaryValue.ofInt(nodeId),
                "nodeId" to BinaryValue.ofInt(nodeId)
            )
        )
    }

    private fun querySelector(params: BinaryValue): BinaryValue {
        val nodeId = params["nodeId"]?.asInt(0) ?: 0
        val selector = params["selector"]?.asString().orEmpty()
        val scope = nodeRegistry.nodeForId(nodeId) ?: engine.document
        val match = if (selector.isNotBlank()) WebDomSelectorMatcher.querySelector(scope, selector) else null
        val matchId = if (match != null) nodeRegistry.ensureNodeId(match) else 0
        return BinaryValue.ofObject(mapOf("nodeId" to BinaryValue.ofInt(matchId)))
    }

    private fun querySelectorAll(params: BinaryValue): BinaryValue {
        val nodeId = params["nodeId"]?.asInt(0) ?: 0
        val selector = params["selector"]?.asString().orEmpty()
        val scope = nodeRegistry.nodeForId(nodeId) ?: engine.document
        val matches = if (selector.isNotBlank()) WebDomSelectorMatcher.querySelectorAll(scope, selector) else emptyList()
        val ids = matches.map { el -> BinaryValue.ofInt(nodeRegistry.ensureNodeId(el)) }
        return BinaryValue.ofObject(mapOf("nodeIds" to BinaryValue.ofArray(ids)))
    }
}
