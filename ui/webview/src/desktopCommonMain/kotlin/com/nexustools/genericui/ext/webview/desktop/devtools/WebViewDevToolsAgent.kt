package com.nexustools.genericui.ext.webview.desktop.devtools

import com.nexustools.genericui.ext.webview.WebViewContextMenuTarget
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomDocument
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomNode
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomNodeRegistry
import com.nexustools.knode.codecs.BinaryObjectCodec
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.Scopable
import kotlin.coroutines.cancellation.CancellationException

/**
 * Worker-side CDP-aligned DevTools agent orchestrating DOM, Overlay, CSS, Runtime, Network,
 * Page, Sources, Storage, and Performance inspection domains inside an isolated WebView worker.
 */
internal class WebViewDevToolsAgent(
    private val engine: WebAlienDocumentEngine,
    private val jsGlobal: Global,
    private val domNodeRegistry: NjsDomNodeRegistry,
    private val preprocessAndCompileEval: (expression: String) -> BaseObject,
    private val pumpAfterEval: () -> Unit,
    private val renderAfterMutation: () -> Unit,
    private val onNavigate: (url: String) -> Unit,
    private val onReload: () -> Unit,
    private val preprocessedCacheCountProvider: () -> Int,
    private val njsCacheStatsProvider: () -> Pair<Long, Long>,
    private val emitCdpEvent: (method: String, paramsJson: String) -> Unit,
    onInspectNodeRequested: (nodeId: Int, x: Float, y: Float) -> Unit
) {
    private val nodeRegistry = DevToolsNodeRegistry()
    private var selectedElement: WebDomElement? = null

    var attached: Boolean = false
        private set

    private val emitBinaryEvent: (String, BinaryValue) -> Unit = { method, params ->
        emitCdpEvent(method, BinaryObjectCodec.valueToJson(params))
    }

    val domDomain = DevToolsDomDomain(engine, nodeRegistry, emitBinaryEvent, renderAfterMutation)
    val overlayDomain = DevToolsOverlayDomain(engine, nodeRegistry, emitBinaryEvent, renderAfterMutation).apply {
        this.onInspectNodeCallback = { nodeId, x, y ->
            selectedElement = nodeRegistry.elementForId(nodeId)
            onInspectNodeRequested(nodeId, x, y)
        }
    }
    val cssDomain = DevToolsCssDomain(engine, nodeRegistry, renderAfterMutation)
    val runtimeDomain = DevToolsRuntimeDomain(
        jsGlobal = jsGlobal,
        nodeRegistry = nodeRegistry,
        domNodeRegistry = domNodeRegistry,
        preprocessAndCompileEval = preprocessAndCompileEval,
        pumpAfterEval = pumpAfterEval,
        emitEvent = emitBinaryEvent
    )
    val networkDomain = DevToolsNetworkDomain(engine, jsGlobal, emitBinaryEvent)
    val pageDomain = DevToolsPageDomain(engine, onNavigate, onReload)
    val sourcesDomain = DevToolsSourcesDomain(emitBinaryEvent)
    val storageDomain = DevToolsStorageDomain(engine, jsGlobal)
    val performanceDomain = DevToolsPerformanceDomain(
        engine = engine,
        nodeRegistry = nodeRegistry,
        preprocessedCacheCountProvider = preprocessedCacheCountProvider,
        njsCacheStatsProvider = njsCacheStatsProvider
    )

    fun setAttached(isAttached: Boolean) {
        attached = isAttached
        if (!isAttached) {
            overlayDomain.handle("Overlay.disable", BinaryValue.Null)
        } else {
            networkDomain.installFetchAndXhrHooks()
        }
    }

    fun onDocumentPrepared(doc: WebDomDocument) {
        selectedElement = doc.body ?: doc.documentElement
        sourcesDomain.clearForNewDocument()
        domDomain.onDocumentReplaced()
        networkDomain.installFetchAndXhrHooks()
    }

    fun onDocumentStylesCollected(doc: WebDomDocument) {
        for ((idx, sheet) in doc.styleSheets.withIndex()) {
            val url = sheet.href ?: "${doc.url}#inline-style-$idx"
            val cached = sheet.href?.let { engine.cssResolver.binaryCache.getCachedHttpValidators(it) != null } ?: false
            val cacheStatus = when {
                cached -> "GUIC_HIT"
                sheet.href != null -> "NETWORK"
                else -> "INLINE"
            }
            sourcesDomain.recordSource(
                url = url,
                sourceText = sheet.serializeCssText(),
                sourceType = "stylesheet",
                cacheStatus = cacheStatus
            )
        }
    }

    fun onScriptExecuted(url: String, code: String, isInline: Boolean, cacheHit: Boolean) {
        val status = when {
            cacheHit -> "NJS_L2"
            isInline -> "INLINE"
            else -> "NETWORK"
        }
        sourcesDomain.recordSource(
            url = url,
            sourceText = code,
            sourceType = "script",
            cacheStatus = status
        )
    }

    fun onDomChildInserted(parent: WebDomNode, child: WebDomNode) {
        domDomain.notifyChildInserted(parent, child)
    }

    fun onDomChildRemoved(parent: WebDomNode, child: WebDomNode) {
        domDomain.notifyChildRemoved(parent, child)
    }

    fun onDomAttributeModified(element: WebDomElement, name: String, value: String?) {
        domDomain.notifyAttributeChanged(element, name, value)
    }

    fun onConsoleMessage(level: String, message: String, sourceId: String, line: Int) {
        runtimeDomain.recordConsoleMessage(level, message, sourceId, line)
    }

    fun onJavaScriptError(errorText: String) {
        runtimeDomain.recordException(errorText)
    }

    fun recordFrameTiming(layoutMs: Double, paintMs: Double, compositeMs: Double, dirtyTiles: Int) {
        performanceDomain.recordFrameTiming(layoutMs, paintMs, compositeMs, dirtyTiles)
    }

    fun interceptPointerEvent(kind: String, x: Float, y: Float): Boolean =
        overlayDomain.interceptPointerEvent(kind, x, y)

    fun prepareOverlayForRender() {
        overlayDomain.ensureOverlayAttachedBeforeRender()
    }

    fun hitTestContextMenu(x: Float, y: Float): WebViewContextMenuTarget {
        overlayDomain.detachOverlayNodeFromScene()
        val hit = engine.hitTestElement(x.toDouble(), y.toDouble())
            ?: engine.document.body
            ?: engine.document.documentElement
        val selected = selectedElement
        if (hit != null) {
            selectedElement = hit
        }
        val selectionText = try {
            val win = jsGlobal.get("window", Scopable.OR_NULL)
            val getSel = win?.get("getSelection", Scopable.OR_NULL) as? BaseFunction
            getSel?.call(win)?.toString()?.takeIf { it.isNotBlank() && it != "undefined" && it != "null" }
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            null
        }
        val target = nodeRegistry.buildContextMenuTarget(hit ?: selected, x, y, selectionText)
        overlayDomain.ensureOverlayAttachedBeforeRender()
        return target
    }

    fun handleCommand(method: String, paramsJson: String): String {
        val params = try {
            if (paramsJson.isBlank()) BinaryValue.Null else BinaryObjectCodec.jsonToValue(paramsJson)
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            println("[GenericUI DevTools] Ignoring malformed CDP params for '$method': ${t.message}")
            BinaryValue.Null
        }

        if (method == "DOM.setSelectedNode" || method == "Overlay.highlightNode" || method == "CSS.getMatchedStylesForNode") {
            val nid = params["nodeId"]?.asInt(0) ?: 0
            if (nid > 0) {
                nodeRegistry.elementForId(nid)?.let { selectedElement = it }
            }
        }

        val domain = method.substringBefore('.')
        val result: BinaryValue = when (domain) {
            "DOM" -> domDomain.handle(method, params)
            "Overlay" -> overlayDomain.handle(method, params)
            "CSS" -> cssDomain.handle(method, params)
            "Runtime", "Console" -> runtimeDomain.handle(method, params, selectedElement)
            "Network" -> if (method.contains("Cookie")) storageDomain.handle(method, params) else networkDomain.handle(method, params)
            "Page" -> pageDomain.handle(method, params)
            "Debugger", "Sources" -> sourcesDomain.handle(method, params)
            "Storage", "DOMStorage" -> storageDomain.handle(method, params)
            "Performance" -> performanceDomain.handle(method, params)
            else -> BinaryValue.ofObject(emptyMap())
        }
        return BinaryObjectCodec.valueToJson(result)
    }
}
