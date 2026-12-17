package com.nexustools.genericui.ext.webviewdevtools

import com.nexustools.genericui.ext.webview.WebView
import com.nexustools.genericui.ext.webview.WebViewDevToolsSession
import com.nexustools.knode.codecs.BinaryObjectCodec
import com.nexustools.knode.codecs.BinaryValue
import kotlin.coroutines.cancellation.CancellationException

/**
 * Typed async CDP JSON-RPC client layered over [WebViewDevToolsSession].
 */
class DevToolsProtocolClient(
    val webView: WebView
) {
    suspend fun call(method: String, params: BinaryValue = BinaryValue.Null): BinaryValue {
        val session = webView.getCapability<WebViewDevToolsSession>() ?: return BinaryValue.Null
        val paramsJson = if (params.isNull) "{}" else BinaryObjectCodec.valueToJson(params)
        val raw = session.sendCommand(method, paramsJson)
        return try {
            if (raw.isBlank()) BinaryValue.Null else BinaryObjectCodec.jsonToValue(raw)
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            println("[GenericUI DevTools] Ignoring malformed CDP response for '$method': ${t.message}")
            BinaryValue.Null
        }
    }

    suspend fun enableDomains() {
        call("DOM.enable")
        call("CSS.enable")
        call("Runtime.enable")
        call("Network.enable")
        call("Page.enable")
        call("Debugger.enable")
        call("Performance.enable")
    }

    suspend fun getDocument(depth: Int = -1): DevToolsDomNodeSnapshot? {
        val res = call("DOM.getDocument", BinaryValue.ofObject(mapOf("depth" to BinaryValue.ofInt(depth))))
        val root = res["root"] ?: return null
        if (root.isNull) return null
        return parseDomNode(root)
    }

    suspend fun getBoxModel(nodeId: Int): DevToolsBoxModelSnapshot {
        val res = call("DOM.getBoxModel", BinaryValue.ofObject(mapOf("nodeId" to BinaryValue.ofInt(nodeId))))
        val model = res["model"] ?: return DevToolsBoxModelSnapshot()
        val m = model["marginInsets"]
        val b = model["borderInsets"]
        val p = model["paddingInsets"]
        val c = model["contentSize"]
        return DevToolsBoxModelSnapshot(
            width = model["width"]?.asInt(0) ?: 0,
            height = model["height"]?.asInt(0) ?: 0,
            marginTop = m?.get("top")?.asDouble(0.0) ?: 0.0,
            marginRight = m?.get("right")?.asDouble(0.0) ?: 0.0,
            marginBottom = m?.get("bottom")?.asDouble(0.0) ?: 0.0,
            marginLeft = m?.get("left")?.asDouble(0.0) ?: 0.0,
            borderTop = b?.get("top")?.asDouble(0.0) ?: 0.0,
            borderRight = b?.get("right")?.asDouble(0.0) ?: 0.0,
            borderBottom = b?.get("bottom")?.asDouble(0.0) ?: 0.0,
            borderLeft = b?.get("left")?.asDouble(0.0) ?: 0.0,
            paddingTop = p?.get("top")?.asDouble(0.0) ?: 0.0,
            paddingRight = p?.get("right")?.asDouble(0.0) ?: 0.0,
            paddingBottom = p?.get("bottom")?.asDouble(0.0) ?: 0.0,
            paddingLeft = p?.get("left")?.asDouble(0.0) ?: 0.0,
            contentWidth = c?.get("width")?.asDouble(0.0) ?: 0.0,
            contentHeight = c?.get("height")?.asDouble(0.0) ?: 0.0
        )
    }

    suspend fun getMatchedStyles(nodeId: Int): Pair<DevToolsStyleRuleSnapshot?, List<DevToolsStyleRuleSnapshot>> {
        val res = call("CSS.getMatchedStylesForNode", BinaryValue.ofObject(mapOf("nodeId" to BinaryValue.ofInt(nodeId))))
        val inlineRule = res["inlineStyle"]?.takeIf { !it.isNull }?.let { styleVal ->
            parseStylePayload(styleVal, selector = "element.style", origin = "inline", ruleIndex = -1)
        }
        val matched = ArrayList<DevToolsStyleRuleSnapshot>()
        val rulesArr = res["matchedCSSRules"]?.takeIf { it.isArray }?.arrayElements.orEmpty()
        for (item in rulesArr) {
            val rule = item["rule"] ?: continue
            val selector = rule["selectorList"]?.get("text")?.asString() ?: ""
            val origin = rule["origin"]?.asString() ?: "regular"
            val ruleIdx = rule["ruleIndex"]?.asInt(-1) ?: -1
            val styleVal = rule["style"] ?: continue
            matched.add(parseStylePayload(styleVal, selector, origin, ruleIdx))
        }
        return inlineRule to matched
    }

    suspend fun getComputedStyle(nodeId: Int): Map<String, String> {
        val res = call("CSS.getComputedStyleForNode", BinaryValue.ofObject(mapOf("nodeId" to BinaryValue.ofInt(nodeId))))
        val entries = res["computedStyle"]?.takeIf { it.isArray }?.arrayElements.orEmpty()
        val out = LinkedHashMap<String, String>()
        for (entry in entries) {
            val k = entry["name"]?.asString().orEmpty()
            val v = entry["value"]?.asString().orEmpty()
            if (k.isNotEmpty()) out[k] = v
        }
        return out
    }

    suspend fun setStyleTexts(nodeId: Int, styleSheetId: String, text: String, ruleIndex: Int = -1) {
        call(
            "CSS.setStyleTexts",
            BinaryValue.ofObject(
                mapOf(
                    "edits" to BinaryValue.ofArray(
                        listOf(
                            BinaryValue.ofObject(
                                linkedMapOf(
                                    "nodeId" to BinaryValue.ofInt(nodeId),
                                    "styleSheetId" to BinaryValue.ofString(styleSheetId),
                                    "ruleIndex" to BinaryValue.ofInt(ruleIndex),
                                    "text" to BinaryValue.ofString(text)
                                )
                            )
                        )
                    )
                )
            )
        )
    }

    suspend fun forcePseudoState(nodeId: Int, pseudoClasses: List<String>) {
        call(
            "CSS.forcePseudoState",
            BinaryValue.ofObject(
                linkedMapOf(
                    "nodeId" to BinaryValue.ofInt(nodeId),
                    "forcedPseudoClasses" to BinaryValue.ofArray(pseudoClasses.map { BinaryValue.ofString(it) })
                )
            )
        )
    }

    suspend fun setAttributeValue(nodeId: Int, name: String, value: String) {
        call(
            "DOM.setAttributeValue",
            BinaryValue.ofObject(
                linkedMapOf(
                    "nodeId" to BinaryValue.ofInt(nodeId),
                    "name" to BinaryValue.ofString(name),
                    "value" to BinaryValue.ofString(value)
                )
            )
        )
    }

    suspend fun removeAttribute(nodeId: Int, name: String) {
        call(
            "DOM.removeAttribute",
            BinaryValue.ofObject(
                linkedMapOf(
                    "nodeId" to BinaryValue.ofInt(nodeId),
                    "name" to BinaryValue.ofString(name)
                )
            )
        )
    }

    suspend fun removeNode(nodeId: Int) {
        call("DOM.removeNode", BinaryValue.ofObject(mapOf("nodeId" to BinaryValue.ofInt(nodeId))))
    }

    suspend fun setInspectMode(enabled: Boolean) {
        call(
            "Overlay.setInspectMode",
            BinaryValue.ofObject(
                linkedMapOf(
                    "mode" to BinaryValue.ofString(if (enabled) "searchForNode" else "none"),
                    "enabled" to BinaryValue.ofBoolean(enabled)
                )
            )
        )
    }

    suspend fun highlightNode(nodeId: Int) {
        call("Overlay.highlightNode", BinaryValue.ofObject(mapOf("nodeId" to BinaryValue.ofInt(nodeId))))
    }

    suspend fun hideHighlight() {
        call("Overlay.hideHighlight")
    }

    suspend fun evaluate(expression: String): Pair<String, Boolean> {
        val res = call(
            "Runtime.evaluate",
            BinaryValue.ofObject(mapOf("expression" to BinaryValue.ofString(expression)))
        )
        val exc = res["exceptionDetails"]
        if (exc != null && !exc.isNull) {
            val msg = exc["text"]?.asString()
                ?: exc["exception"]?.get("description")?.asString()
                ?: "Uncaught Error"
            return msg to true
        }
        val r = res["result"]
        val text = when {
            r == null || r.isNull -> "undefined"
            r["type"]?.asString() == "undefined" -> "undefined"
            r["unserializableValue"] != null -> r["unserializableValue"]?.asString() ?: "NaN"
            r["description"] != null -> r["description"]?.asString() ?: ""
            r["value"] != null -> r["value"]?.asString() ?: "null"
            else -> BinaryObjectCodec.valueToJson(r)
        }
        return text to false
    }

    suspend fun clearConsole() {
        call("Runtime.clearConsole")
    }

    suspend fun setCacheDisabled(disabled: Boolean) {
        call("Network.setCacheDisabled", BinaryValue.ofObject(mapOf("cacheDisabled" to BinaryValue.ofBoolean(disabled))))
    }

    suspend fun clearNetwork() {
        call("Network.clearCapturedRequests")
    }

    suspend fun getNetworkRequests(): List<DevToolsNetworkEntry> {
        val res = call("Network.getRequests")
        val arr = res["requests"]?.takeIf { it.isArray }?.arrayElements.orEmpty()
        return arr.map { r ->
            DevToolsNetworkEntry(
                requestId = r["requestId"]?.asString().orEmpty(),
                url = r["url"]?.asString().orEmpty(),
                method = r["method"]?.asString() ?: "GET",
                resourceType = r["type"]?.asString() ?: "Document",
                status = r["status"]?.asInt(0) ?: 0,
                statusText = r["statusText"]?.asString().orEmpty(),
                mimeType = r["mimeType"]?.asString().orEmpty(),
                fromDiskCache = r["fromDiskCache"]?.asBoolean(false) ?: false,
                fromMemoryCache = r["fromMemoryCache"]?.asBoolean(false) ?: false,
                encodedDataLength = r["encodedDataLength"]?.asLong(0L) ?: 0L,
                totalMs = r["totalMs"]?.asDouble(0.0) ?: 0.0,
                ttfbMs = r["ttfbMs"]?.asDouble(0.0) ?: 0.0,
                failed = r["failed"]?.asBoolean(false) ?: false,
                errorText = r["errorText"]?.asString().orEmpty()
            )
        }
    }

    suspend fun getResponseBody(requestId: String): String {
        val res = call("Network.getResponseBody", BinaryValue.ofObject(mapOf("requestId" to BinaryValue.ofString(requestId))))
        return res["body"]?.asString().orEmpty()
    }

    suspend fun listSources(): List<DevToolsSourceEntry> {
        val res = call("Sources.listSources")
        val arr = res["sources"]?.takeIf { it.isArray }?.arrayElements.orEmpty()
        return arr.map { s ->
            DevToolsSourceEntry(
                scriptId = s["scriptId"]?.asString().orEmpty(),
                url = s["url"]?.asString().orEmpty(),
                sourceType = s["sourceType"]?.asString() ?: "script",
                cacheStatus = s["cacheStatus"]?.asString() ?: "INLINE"
            )
        }
    }

    suspend fun getScriptSource(scriptId: String): String {
        val res = call("Debugger.getScriptSource", BinaryValue.ofObject(mapOf("scriptId" to BinaryValue.ofString(scriptId))))
        return res["scriptSource"]?.asString().orEmpty()
    }

    suspend fun getCookies(): List<DevToolsCookieEntry> {
        val res = call("Storage.getCookies")
        val arr = res["cookies"]?.takeIf { it.isArray }?.arrayElements.orEmpty()
        return arr.map { c ->
            DevToolsCookieEntry(
                name = c["name"]?.asString().orEmpty(),
                value = c["value"]?.asString().orEmpty(),
                domain = c["domain"]?.asString().orEmpty(),
                path = c["path"]?.asString() ?: "/"
            )
        }
    }

    suspend fun setCookie(name: String, value: String) {
        call(
            "Storage.setCookie",
            BinaryValue.ofObject(linkedMapOf("name" to BinaryValue.ofString(name), "value" to BinaryValue.ofString(value)))
        )
    }

    suspend fun deleteCookie(name: String) {
        call("Storage.deleteCookies", BinaryValue.ofObject(mapOf("name" to BinaryValue.ofString(name))))
    }

    suspend fun getStorageItems(storageType: String): List<DevToolsStorageEntry> {
        val res = call("Storage.getStorageItems", BinaryValue.ofObject(mapOf("storageType" to BinaryValue.ofString(storageType))))
        val arr = res["entries"]?.takeIf { it.isArray }?.arrayElements.orEmpty()
        return arr.mapNotNull { pair ->
            if (!pair.isArray || pair.arrayElements.size < 2) return@mapNotNull null
            DevToolsStorageEntry(
                key = pair[0]?.asString().orEmpty(),
                value = pair[1]?.asString().orEmpty()
            )
        }
    }

    suspend fun setStorageItem(storageType: String, key: String, value: String) {
        call(
            "Storage.setStorageItem",
            BinaryValue.ofObject(
                linkedMapOf(
                    "storageType" to BinaryValue.ofString(storageType),
                    "key" to BinaryValue.ofString(key),
                    "value" to BinaryValue.ofString(value)
                )
            )
        )
    }

    suspend fun removeStorageItem(storageType: String, key: String) {
        call(
            "Storage.removeStorageItem",
            BinaryValue.ofObject(
                linkedMapOf(
                    "storageType" to BinaryValue.ofString(storageType),
                    "key" to BinaryValue.ofString(key)
                )
            )
        )
    }

    suspend fun clearStorage(storageType: String) {
        call("Storage.clear", BinaryValue.ofObject(mapOf("storageType" to BinaryValue.ofString(storageType))))
    }

    suspend fun getPerformanceMetrics(): DevToolsPerformanceSnapshot {
        val res = call("Performance.getMetrics")
        val arr = res["metrics"]?.takeIf { it.isArray }?.arrayElements.orEmpty()
        val numMap = LinkedHashMap<String, Double>()
        val labelMap = LinkedHashMap<String, String>()
        for (m in arr) {
            val k = m["name"]?.asString().orEmpty()
            if (k.isEmpty()) continue
            numMap[k] = m["value"]?.asDouble(0.0) ?: 0.0
            m["label"]?.asString()?.let { labelMap[k] = it }
        }
        return DevToolsPerformanceSnapshot(
            fps = numMap["FPS"] ?: 0.0,
            layoutMs = numMap["LayoutDuration"] ?: 0.0,
            paintMs = numMap["PaintDuration"] ?: 0.0,
            compositeMs = numMap["CompositeDuration"] ?: 0.0,
            domNodeCount = (numMap["Nodes"] ?: 0.0).toInt(),
            dirtyTileCount = (numMap["DirtyTileCount"] ?: 0.0).toInt(),
            jsHeapBytes = (numMap["JSHeapUsedSize"] ?: 0.0).toLong(),
            cssRuleCount = (numMap["CssRuleCount"] ?: 0.0).toInt(),
            preprocessedScripts = (numMap["PreprocessedScripts"] ?: 0.0).toInt(),
            njsL1Hits = (numMap["NjsCacheL1Hits"] ?: 0.0).toLong(),
            njsL2Hits = (numMap["NjsCacheL2Hits"] ?: 0.0).toLong(),
            gpuActive = (numMap["GpuActive"] ?: 0.0) > 0.5,
            gpuMode = labelMap["GpuActive"] ?: "UNATTACHED",
            gpuBackend = labelMap["GpuBackend"] ?: "CPU",
            gpuAdapter = labelMap["GpuAdapter"] ?: "Software Rasterizer",
            gpuVramBytes = (numMap["GpuVramBytes"] ?: 0.0).toLong(),
            gpuRestartCount = (numMap["GpuRestartCount"] ?: 0.0).toInt(),
            workerCrashCount = (numMap["WorkerCrashCount"] ?: 0.0).toInt(),
            workerRestartCount = (numMap["WorkerRestartCount"] ?: 0.0).toInt()
        )
    }

    suspend fun captureScreenshotBase64(): String =
        call("Page.captureScreenshot")["data"]?.asString().orEmpty()

    suspend fun reloadPage() {
        call("Page.reload")
    }

    private fun parseDomNode(v: BinaryValue): DevToolsDomNodeSnapshot {
        val rawAttrs = v["attributes"]?.takeIf { it.isArray }?.arrayElements.orEmpty()
        val attrMap = LinkedHashMap<String, String>()
        var i = 0
        while (i + 1 < rawAttrs.size) {
            val k = rawAttrs[i].asString().orEmpty()
            val valStr = rawAttrs[i + 1].asString().orEmpty()
            if (k.isNotEmpty()) attrMap[k] = valStr
            i += 2
        }
        val childList = v["children"]?.takeIf { it.isArray }?.arrayElements
            ?.map { parseDomNode(it) }
            ?: emptyList()
        return DevToolsDomNodeSnapshot(
            nodeId = v["nodeId"]?.asInt(0) ?: 0,
            nodeType = v["nodeType"]?.asInt(1) ?: 1,
            nodeName = v["nodeName"]?.asString().orEmpty(),
            localName = v["localName"]?.asString().orEmpty(),
            nodeValue = v["nodeValue"]?.asString().orEmpty(),
            attributes = attrMap,
            children = childList
        )
    }

    private fun parseStylePayload(
        styleVal: BinaryValue,
        selector: String,
        origin: String,
        ruleIndex: Int
    ): DevToolsStyleRuleSnapshot {
        val props = styleVal["cssProperties"]?.takeIf { it.isArray }?.arrayElements
            ?.mapNotNull { prop ->
                val name = prop["name"]?.asString().orEmpty()
                val value = prop["value"]?.asString().orEmpty()
                if (name.isEmpty()) null else name to value
            }
            ?: emptyList()
        return DevToolsStyleRuleSnapshot(
            styleSheetId = styleVal["styleSheetId"]?.asString().orEmpty(),
            ruleIndex = ruleIndex,
            selectorText = selector,
            origin = origin,
            cssText = styleVal["cssText"]?.asString().orEmpty(),
            properties = props
        )
    }
}
