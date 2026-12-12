@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webviewdevtools

import com.nexustools.genericui.ext.webview.WebView
import com.nexustools.genericui.ext.webview.WebViewDevToolsSession
import com.nexustools.knode.codecs.BinaryObjectCodec
import com.nexustools.knode.codecs.BinaryValue
import kotlin.concurrent.atomics.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Stateful DevTools session controller bound to a single [WebView] instance.
 *
 * Retains console log history, network waterfall records, sources map, storage snapshots,
 * selected DOM node, and active inspect mode seamlessly across dock/undock/re-dock transitions.
 */
class WebViewDevToolsController(
    val webView: WebView,
    initialDockMode: DevToolsDockMode = DevToolsDockMode.RIGHT
) {
    val client: DevToolsProtocolClient = DevToolsProtocolClient(webView)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    var dockMode: DevToolsDockMode = initialDockMode
    var activeTab: DevToolsPanelTab = DevToolsPanelTab.ELEMENTS
    var inspectModeEnabled: Boolean = false
        private set
    var cacheDisabled: Boolean = false
        private set
    var selectedNodeId: Int = 0
        private set

    var domRoot: DevToolsDomNodeSnapshot? = null
        private set
    var inlineStyleRule: DevToolsStyleRuleSnapshot? = null
        private set
    var matchedStyleRules: List<DevToolsStyleRuleSnapshot> = emptyList()
        private set
    var computedStyles: Map<String, String> = emptyMap()
        private set
    var boxModel: DevToolsBoxModelSnapshot = DevToolsBoxModelSnapshot()
        private set

    private var nextConsoleId: Long = 1L
    private val consoleLock = AtomicBoolean(false)
    val consoleEntries: MutableList<DevToolsConsoleEntry> = mutableListOf()

    private inline fun <T> withConsoleLock(block: () -> T): T {
        while (!consoleLock.compareAndSet(false, true)) {
            // spin until concurrent protocol update releases console buffer
        }
        return try {
            block()
        } finally {
            consoleLock.store(false)
        }
    }

    fun snapshotConsoleEntries(): List<DevToolsConsoleEntry> = withConsoleLock {
        consoleEntries.toList()
    }
    val networkEntries: MutableList<DevToolsNetworkEntry> = mutableListOf()
    val sources: LinkedHashMap<String, DevToolsSourceEntry> = LinkedHashMap()
    var cookies: List<DevToolsCookieEntry> = emptyList()
        private set
    var localStorageEntries: List<DevToolsStorageEntry> = emptyList()
        private set
    var sessionStorageEntries: List<DevToolsStorageEntry> = emptyList()
        private set
    var performanceSnapshot: DevToolsPerformanceSnapshot = DevToolsPerformanceSnapshot()
        private set

    private val changeListeners = mutableListOf<() -> Unit>()
    private var attached: Boolean = false

    private val cdpEventListener: (String, String) -> Unit = { method, paramsJson ->
        handleProtocolEvent(method, paramsJson)
    }

    fun addChangeListener(listener: () -> Unit) {
        if (!changeListeners.contains(listener)) {
            changeListeners.add(listener)
        }
    }

    fun removeChangeListener(listener: () -> Unit) {
        changeListeners.remove(listener)
    }

    fun notifyStateChanged() {
        for (listener in changeListeners.toList()) {
            listener()
        }
    }

    fun attach() {
        if (attached) return
        attached = true
        webView.getCapability<WebViewDevToolsSession>()?.let { devTools ->
            devTools.addEventListener(cdpEventListener)
            devTools.setAttached(true)
        }
        scope.launch {
            runCatching {
                client.enableDomains()
                refreshAll()
            }
        }
    }

    fun detach() {
        if (!attached) return
        attached = false
        webView.getCapability<WebViewDevToolsSession>()?.let { devTools ->
            devTools.removeEventListener(cdpEventListener)
            devTools.setAttached(false)
        }
    }

    fun dispose() {
        detach()
        changeListeners.clear()
        scope.cancel()
    }

    suspend fun refreshAll() {
        refreshDom()
        refreshNetwork()
        refreshSources()
        refreshStorage()
        refreshPerformance()
        notifyStateChanged()
    }

    suspend fun refreshDom() {
        domRoot = client.getDocument(depth = -1)
        val root = domRoot
        if (selectedNodeId <= 0 && root != null) {
            selectedNodeId = findDefaultInspectNodeId(root)
        }
        if (selectedNodeId > 0) {
            refreshSelectedNodeDetails()
        }
        notifyStateChanged()
    }

    suspend fun selectNode(nodeId: Int) {
        if (nodeId <= 0) return
        selectedNodeId = nodeId
        inspectModeEnabled = false
        runCatching { client.highlightNode(nodeId) }
        refreshSelectedNodeDetails()
        notifyStateChanged()
    }

    suspend fun refreshSelectedNodeDetails() {
        val nid = selectedNodeId
        if (nid <= 0) return
        val (inlineRule, matched) = client.getMatchedStyles(nid)
        inlineStyleRule = inlineRule
        matchedStyleRules = matched
        computedStyles = client.getComputedStyle(nid)
        boxModel = client.getBoxModel(nid)
    }

    fun requestInspectMode(enabled: Boolean) {
        inspectModeEnabled = enabled
        notifyStateChanged()
        launchAsync {
            runCatching { client.setInspectMode(enabled) }
        }
    }

    suspend fun setInspectMode(enabled: Boolean) {
        inspectModeEnabled = enabled
        client.setInspectMode(enabled)
        notifyStateChanged()
    }

    suspend fun applyInlineStyleEdit(nodeId: Int, cssText: String) {
        client.setStyleTexts(nodeId, "inline:$nodeId", cssText)
        refreshSelectedNodeDetails()
        notifyStateChanged()
    }

    suspend fun forcePseudoStates(nodeId: Int, pseudoClasses: List<String>) {
        client.forcePseudoState(nodeId, pseudoClasses)
        refreshSelectedNodeDetails()
        notifyStateChanged()
    }

    suspend fun evaluateConsoleExpression(expression: String): DevToolsConsoleEntry {
        val trimmed = expression.trim()
        recordConsole(level = "command", message = "> $trimmed", sourceId = "repl")
        val (resultText, isErr) = client.evaluate(trimmed)
        val entry = recordConsole(
            level = if (isErr) "error" else "result",
            message = resultText,
            sourceId = "repl",
            isException = isErr
        )
        notifyStateChanged()
        return entry
    }

    suspend fun clearConsole() {
        withConsoleLock {
            consoleEntries.clear()
        }
        runCatching { client.clearConsole() }
        notifyStateChanged()
    }

    suspend fun setNetworkCacheDisabled(disabled: Boolean) {
        cacheDisabled = disabled
        client.setCacheDisabled(disabled)
        notifyStateChanged()
    }

    suspend fun clearNetwork() {
        networkEntries.clear()
        runCatching { client.clearNetwork() }
        notifyStateChanged()
    }

    suspend fun refreshNetwork() {
        val latest = client.getNetworkRequests()
        networkEntries.clear()
        networkEntries.addAll(latest)
        notifyStateChanged()
    }

    suspend fun loadNetworkBody(requestId: String): String {
        val body = client.getResponseBody(requestId)
        val idx = networkEntries.indexOfFirst { it.requestId == requestId }
        if (idx >= 0) {
            networkEntries[idx] = networkEntries[idx].copy(responseBody = body)
            notifyStateChanged()
        }
        return body
    }

    suspend fun refreshSources() {
        val list = client.listSources()
        for (src in list) {
            val prevText = sources[src.scriptId]?.sourceText ?: src.sourceText
            sources[src.scriptId] = src.copy(sourceText = prevText)
        }
        notifyStateChanged()
    }

    suspend fun loadSourceText(scriptId: String): String {
        val text = client.getScriptSource(scriptId)
        sources[scriptId]?.let { existing ->
            sources[scriptId] = existing.copy(sourceText = text)
        }
        notifyStateChanged()
        return text
    }

    suspend fun refreshStorage() {
        cookies = client.getCookies()
        localStorageEntries = client.getStorageItems("local")
        sessionStorageEntries = client.getStorageItems("session")
        notifyStateChanged()
    }

    suspend fun refreshPerformance() {
        performanceSnapshot = client.getPerformanceMetrics()
        notifyStateChanged()
    }

    fun recordConsole(
        level: String,
        message: String,
        sourceId: String = "",
        line: Int = 0,
        isException: Boolean = false
    ): DevToolsConsoleEntry {
        return withConsoleLock {
            val entry = DevToolsConsoleEntry(
                id = nextConsoleId++,
                level = level,
                message = message,
                sourceId = sourceId,
                line = line,
                isException = isException
            )
            consoleEntries.add(entry)
            while (consoleEntries.size > 500) {
                consoleEntries.removeAt(0)
            }
            entry
        }
    }

    fun launchAsync(block: suspend () -> Unit) {
        scope.launch {
            runCatching { block() }
        }
    }

    private fun handleProtocolEvent(method: String, paramsJson: String) {
        val params = try {
            if (paramsJson.isBlank()) BinaryValue.Null else BinaryObjectCodec.jsonToValue(paramsJson)
        } catch (_: Throwable) {
            BinaryValue.Null
        }
        when (method) {
            "Overlay.inspectNodeRequested" -> {
                val nodeId = params["nodeId"]?.asInt(0) ?: 0
                inspectModeEnabled = false
                if (nodeId > 0) {
                    activeTab = DevToolsPanelTab.ELEMENTS
                    launchAsync { selectNode(nodeId) }
                } else {
                    notifyStateChanged()
                }
            }
            "DOM.documentUpdated", "DOM.childNodeInserted", "DOM.childNodeRemoved", "DOM.attributeModified" -> {
                launchAsync { refreshDom() }
            }
            "Runtime.consoleAPICalled" -> {
                val lvl = params["type"]?.asString() ?: "log"
                val args = params["args"]?.takeIf { it.isArray }?.arrayElements.orEmpty()
                val text = args.joinToString(" ") { arg ->
                    arg["value"]?.asString() ?: arg["description"]?.asString().orEmpty()
                }
                val frame = params["stackTrace"]?.get("callFrames")?.get(0)
                val src = frame?.get("url")?.asString().orEmpty()
                val line = frame?.get("lineNumber")?.asInt(0) ?: 0
                recordConsole(level = lvl, message = text, sourceId = src, line = line)
                notifyStateChanged()
            }
            "Runtime.exceptionThrown" -> {
                val text = params["exceptionDetails"]?.get("text")?.asString() ?: "Uncaught Error"
                recordConsole(level = "error", message = text, isException = true)
                notifyStateChanged()
            }
            "Runtime.consoleCleared" -> {
                consoleEntries.clear()
                notifyStateChanged()
            }
            "Network.requestWillBeSent" -> {
                val reqId = params["requestId"]?.asString().orEmpty()
                val req = params["request"]
                val url = req?.get("url")?.asString() ?: params["documentURL"]?.asString().orEmpty()
                val reqMethod = req?.get("method")?.asString() ?: "GET"
                val type = params["type"]?.asString() ?: "Other"
                if (reqId.isNotEmpty()) {
                    val idx = networkEntries.indexOfFirst { it.requestId == reqId }
                    val item = DevToolsNetworkEntry(
                        requestId = reqId,
                        url = url,
                        method = reqMethod,
                        resourceType = type
                    )
                    if (idx >= 0) networkEntries[idx] = item else networkEntries.add(item)
                    notifyStateChanged()
                }
            }
            "Network.responseReceived" -> {
                val reqId = params["requestId"]?.asString().orEmpty()
                val resp = params["response"] ?: return
                val timing = resp["timing"]
                val idx = networkEntries.indexOfFirst { it.requestId == reqId }
                if (idx >= 0) {
                    val headersMap = LinkedHashMap<String, String>()
                    for ((k, v) in resp["headers"]?.mapEntries.orEmpty()) {
                        headersMap[k] = v.asString().orEmpty()
                    }
                    networkEntries[idx] = networkEntries[idx].copy(
                        status = resp["status"]?.asInt(200) ?: 200,
                        statusText = resp["statusText"]?.asString().orEmpty(),
                        mimeType = resp["mimeType"]?.asString().orEmpty(),
                        responseHeaders = headersMap,
                        encodedDataLength = resp["encodedDataLength"]?.asLong(0L) ?: 0L,
                        fromDiskCache = resp["fromDiskCache"]?.asBoolean(false) ?: false,
                        fromMemoryCache = resp["fromMemoryCache"]?.asBoolean(false) ?: false,
                        dnsMs = timing?.get("dnsMs")?.asDouble(0.0) ?: 0.0,
                        connectMs = timing?.get("connectMs")?.asDouble(0.0) ?: 0.0,
                        tlsMs = timing?.get("tlsMs")?.asDouble(0.0) ?: 0.0,
                        ttfbMs = timing?.get("ttfbMs")?.asDouble(0.0) ?: 0.0,
                        downloadMs = timing?.get("downloadMs")?.asDouble(0.0) ?: 0.0,
                        totalMs = timing?.get("totalMs")?.asDouble(0.0) ?: 0.0
                    )
                    notifyStateChanged()
                }
            }
            "Network.loadingFinished" -> {
                val reqId = params["requestId"]?.asString().orEmpty()
                val len = params["encodedDataLength"]?.asLong(0L) ?: 0L
                val idx = networkEntries.indexOfFirst { it.requestId == reqId }
                if (idx >= 0 && len > 0L) {
                    networkEntries[idx] = networkEntries[idx].copy(encodedDataLength = len)
                    notifyStateChanged()
                }
            }
            "Network.loadingFailed" -> {
                val reqId = params["requestId"]?.asString().orEmpty()
                val err = params["errorText"]?.asString().orEmpty()
                val idx = networkEntries.indexOfFirst { it.requestId == reqId }
                if (idx >= 0) {
                    networkEntries[idx] = networkEntries[idx].copy(failed = true, errorText = err)
                    notifyStateChanged()
                }
            }
            "Debugger.scriptParsed" -> {
                val id = params["scriptId"]?.asString().orEmpty()
                if (id.isNotEmpty()) {
                    sources[id] = DevToolsSourceEntry(
                        scriptId = id,
                        url = params["url"]?.asString().orEmpty(),
                        sourceType = params["sourceType"]?.asString() ?: "script",
                        cacheStatus = params["cacheStatus"]?.asString() ?: "INLINE",
                        sourceText = sources[id]?.sourceText.orEmpty()
                    )
                    notifyStateChanged()
                }
            }
        }
    }

    private fun findDefaultInspectNodeId(node: DevToolsDomNodeSnapshot): Int {
        if (node.localName.equals("body", ignoreCase = true)) return node.nodeId
        for (child in node.children) {
            val found = findDefaultInspectNodeId(child)
            if (found > 0) return found
        }
        return node.children.firstOrNull()?.nodeId ?: node.nodeId
    }
}
