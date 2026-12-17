package com.nexustools.genericui.ext.webviewdevtools

import com.nexustools.genericui.component.lazy.TreeNode
import com.nexustools.genericui.enums.ui.Orientation
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.webview.WebView
import com.nexustools.genericui.ext.webview.WebViewCapability
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.WebViewConsoleMessage
import com.nexustools.genericui.ext.webview.WebViewDevToolsSession
import com.nexustools.genericui.ext.webview.WebViewEngineType
import com.nexustools.genericui.ext.webview.WebViewExtension
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.nativeimpl.media.WebViewNativeImpl
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.knode.codecs.BinaryObjectCodec
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import kotlin.coroutines.cancellation.CancellationException
import kotlin.reflect.KClass

private class InMemoryDevToolsBridge {
    val recordedCommands = mutableListOf<Pair<String, String>>()
    var handler: (String, BinaryValue) -> String = { _, _ -> "{}" }
    val listeners = mutableListOf<(String, String) -> Unit>()
    var attachedFlag: Boolean = false

    fun emit(method: String, paramsJson: String) {
        for (l in listeners.toList()) {
            l(method, paramsJson)
        }
    }
}

private var activeDevToolsBridge: InMemoryDevToolsBridge? = null

private class FakeDevToolsWebViewNativeImpl : WebViewNativeImpl<Any> {
    override val nativeWidget: Any = Any()
    override val componentClassPrefix: String = "webview"
    private val classes = linkedSetOf<String>()
    private var visible = true
    private var enabled = true
    private var tooltip: String? = null
    private var currentUrl: String? = null
    private val localListeners = mutableListOf<(String, String) -> Unit>()

    override fun setClass(className: String) {
        classes.clear()
        addClass(className)
    }

    override fun getClass(): String = classes.joinToString(" ")

    override fun addClass(className: String) {
        className.split(" ").map { it.trim() }.filter { it.isNotEmpty() }.forEach { classes.add(it) }
    }

    override fun removeClass(className: String) {
        classes.remove(className)
    }

    override fun hasClass(className: String): Boolean = className in classes
    override fun setVisible(visible: Boolean) { this.visible = visible }
    override fun isVisible(): Boolean = visible
    override fun setEnabled(enabled: Boolean) { this.enabled = enabled }
    override fun isEnabled(): Boolean = enabled
    override fun setTooltipText(tooltip: String?) { this.tooltip = tooltip }
    override fun getTooltipText(): String? = tooltip
    override fun getBounds(): Rect = Rect.ZERO
    override fun applyComputedStyle(style: ComputedStyle) {}
    override fun setOnClick(listener: (() -> Unit)?) {}
    override fun setOnDoubleClick(listener: (() -> Unit)?) {}
    override fun setOnContextMenu(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerDown(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerMove(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerUp(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnWheel(listener: ((WheelEvent) -> Unit)?) {}
    override fun setOnKeyDown(listener: ((KeyEvent) -> Unit)?) {}
    override fun setOnKeyUp(listener: ((KeyEvent) -> Unit)?) {}
    override fun dispose() {}

    override fun loadUrl(url: String) { currentUrl = url }
    override fun getUrl(): String? = currentUrl
    override fun loadHtml(html: String, baseUrl: String?) { currentUrl = baseUrl }
    override fun reload() {}
    override fun goBack() {}
    override fun goForward() {}
    override fun canGoBack(): Boolean = false
    override fun canGoForward(): Boolean = false
    override fun evaluateJavascript(script: String, callback: ((String?) -> Unit)?) { callback?.invoke(null) }
    override fun postWebMessage(message: String) {}
    override fun setOnWebMessageReceived(listener: ((String) -> Unit)?) {}
    override fun setOnPageFinished(listener: ((String) -> Unit)?) {}
    override fun registerCommunicationFunction(name: String, handler: (String) -> String) {}
    override fun unregisterCommunicationFunction(name: String) {}
    override fun callCommunicationFunction(name: String, payloadJson: String, callback: ((String?) -> Unit)?) {
        callback?.invoke(null)
    }
    override fun setOnConsoleMessage(listener: ((WebViewConsoleMessage) -> Unit)?) {}
    override fun setOnJavaScriptError(listener: ((String) -> Unit)?) {}

    private val devToolsSessionCapability = object : WebViewDevToolsSession {
        override suspend fun sendCommand(method: String, paramsJson: String): String {
            val bridge = activeDevToolsBridge ?: return "{}"
            bridge.recordedCommands.add(method to paramsJson)
            val parsed = try {
                if (paramsJson.isBlank()) BinaryValue.Null else BinaryObjectCodec.jsonToValue(paramsJson)
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                BinaryValue.Null
            }
            return bridge.handler(method, parsed)
        }

        override fun setAttached(attached: Boolean) {
            activeDevToolsBridge?.attachedFlag = attached
        }

        override fun addEventListener(listener: (method: String, paramsJson: String) -> Unit) {
            if (listener !in localListeners) localListeners.add(listener)
            val bridge = activeDevToolsBridge
            if (bridge != null && listener !in bridge.listeners) {
                bridge.listeners.add(listener)
            }
        }

        override fun removeEventListener(listener: (method: String, paramsJson: String) -> Unit) {
            localListeners.remove(listener)
            activeDevToolsBridge?.listeners?.remove(listener)
        }
    }

    @Suppress("UNCHECKED_CAST")
    override fun <T : WebViewCapability> getCapability(capabilityClass: KClass<T>): T? = when (capabilityClass) {
        WebViewDevToolsSession::class -> devToolsSessionCapability as T
        else -> null
    }
}

private fun installDevToolsFakeBridge(): InMemoryDevToolsBridge {
    val bridge = InMemoryDevToolsBridge()
    activeDevToolsBridge = bridge
    WebViewExtension.registerProvider(WebViewEngineType.ALIEN_NJS) { FakeDevToolsWebViewNativeImpl() }
    return bridge
}

@JestSuite
val devToolsClientControllerAndPanelsSuite: JestSuiteNode = jestSuite("DevToolsClientControllerAndPanelsTest") {

    it("DevToolsProtocolClient covers all CDP commands and response edge cases", timeoutMs = 15_000L) {
        val bridge = installDevToolsFakeBridge()
        try {
            val webView = WebView(initialUrl = "https://devtools.test/", config = WebViewConfig(enableDevTools = true))
            val client = DevToolsProtocolClient(webView)
            var evalMode = "value"
            var rawDocMode = "valid"

            bridge.handler = { method, params ->
                when (method) {
                    "DOM.getDocument" -> when (rawDocMode) {
                        "blank" -> "   "
                        "invalid_json" -> "{not-json"
                        "null_root" -> """{"root":null}"""
                        else -> """
                            {
                              "root": {
                                "nodeId": 1,
                                "nodeType": 9,
                                "nodeName": "#document",
                                "localName": "",
                                "children": [
                                  {
                                    "nodeId": 2,
                                    "nodeType": 1,
                                    "nodeName": "HTML",
                                    "localName": "html",
                                    "attributes": ["lang", "en", "dangling"],
                                    "children": [
                                      {
                                        "nodeId": 3,
                                        "nodeType": 1,
                                        "nodeName": "BODY",
                                        "localName": "body",
                                        "attributes": ["id", "app", "class", "main dark extra"],
                                        "children": [
                                          { "nodeId": 4, "nodeType": 3, "nodeName": "#text", "nodeValue": "Hello" }
                                        ]
                                      }
                                    ]
                                  }
                                ]
                              }
                            }
                        """.trimIndent()
                    }
                    "DOM.getBoxModel" -> if (params["nodeId"]?.asInt(0) == 999) {
                        "{}"
                    } else {
                        """
                            {
                              "model": {
                                "width": 320,
                                "height": 180,
                                "marginInsets": {"top": 4, "right": 6, "bottom": 8, "left": 2},
                                "borderInsets": {"top": 1, "right": 1, "bottom": 1, "left": 1},
                                "paddingInsets": {"top": 10, "right": 12, "bottom": 14, "left": 16},
                                "contentSize": {"width": 292, "height": 154}
                              }
                            }
                        """.trimIndent()
                    }
                    "CSS.getMatchedStylesForNode" -> """
                        {
                          "inlineStyle": {
                            "styleSheetId": "inline:3",
                            "cssText": "color: red;",
                            "cssProperties": [{"name":"color","value":"red"},{"name":"","value":"ignored"}]
                          },
                          "matchedCSSRules": [
                            {},
                            {"rule": {"selectorList": {"text": "#app"}, "origin": "regular", "ruleIndex": 0}},
                            {
                              "rule": {
                                "selectorList": {"text": "#app.main"},
                                "origin": "regular",
                                "ruleIndex": 1,
                                "style": {
                                  "styleSheetId": "sheet-1",
                                  "cssText": "padding: 10px;",
                                  "cssProperties": [{"name":"padding","value":"10px"}]
                                }
                              }
                            }
                          ]
                        }
                    """.trimIndent()
                    "CSS.getComputedStyleForNode" -> """
                        {"computedStyle":[{"name":"color","value":"rgb(255, 0, 0)"},{"name":"","value":"skip"}]}
                    """.trimIndent()
                    "Runtime.evaluate" -> when (evalMode) {
                        "exc_text" -> """{"exceptionDetails":{"text":"ReferenceError: x is not defined"}}"""
                        "exc_desc" -> """{"exceptionDetails":{"exception":{"description":"TypeError: bad"}}}"""
                        "exc_default" -> """{"exceptionDetails":{}}"""
                        "null_result" -> """{"result":null}"""
                        "undef_type" -> """{"result":{"type":"undefined"}}"""
                        "unserializable" -> """{"result":{"type":"number","unserializableValue":"NaN"}}"""
                        "desc" -> """{"result":{"type":"object","description":"Array(2)"}}"""
                        "obj_fallback" -> """{"result":{"type":"object","objectId":"1"}}"""
                        else -> """{"result":{"type":"number","value":42}}"""
                    }
                    "Network.getRequests" -> """
                        {
                          "requests": [
                            {
                              "requestId": "req-1",
                              "url": "https://devtools.test/app.js",
                              "method": "GET",
                              "type": "Script",
                              "status": 200,
                              "statusText": "OK",
                              "mimeType": "application/javascript",
                              "fromDiskCache": true,
                              "fromMemoryCache": false,
                              "encodedDataLength": 1024,
                              "totalMs": 14.5,
                              "ttfbMs": 6.2,
                              "failed": false,
                              "errorText": ""
                            }
                          ]
                        }
                    """.trimIndent()
                    "Network.getResponseBody" -> """{"body":"console.log(1);"}"""
                    "Sources.listSources" -> """
                        {"sources":[{"scriptId":"s-1","url":"https://devtools.test/app.js","sourceType":"script","cacheStatus":"L2_HIT"}]}
                    """.trimIndent()
                    "Debugger.getScriptSource" -> """{"scriptSource":"const a = 1;"}"""
                    "Storage.getCookies" -> """
                        {"cookies":[{"name":"sid","value":"xyz","domain":"devtools.test","path":"/"}]}
                    """.trimIndent()
                    "Storage.getStorageItems" -> """
                        {"entries":[["theme","dark"],["bad_single"]]}
                    """.trimIndent()
                    "Performance.getMetrics" -> """
                        {
                          "metrics": [
                            {"name": ""},
                            {"name": "FPS", "value": 60.0},
                            {"name": "LayoutDuration", "value": 1.25},
                            {"name": "PaintDuration", "value": 2.5},
                            {"name": "CompositeDuration", "value": 0.75},
                            {"name": "Nodes", "value": 42},
                            {"name": "DirtyTileCount", "value": 3},
                            {"name": "JSHeapUsedSize", "value": 65536},
                            {"name": "CssRuleCount", "value": 18},
                            {"name": "PreprocessedScripts", "value": 4},
                            {"name": "NjsCacheL1Hits", "value": 9},
                            {"name": "NjsCacheL2Hits", "value": 2},
                            {"name": "GpuActive", "value": 1, "label": "OUT_OF_PROCESS"},
                            {"name": "GpuBackend", "value": 1, "label": "VULKAN"},
                            {"name": "GpuAdapter", "value": 1, "label": "SwiftShader"},
                            {"name": "GpuVramBytes", "value": 1048576},
                            {"name": "GpuRestartCount", "value": 1},
                            {"name": "WorkerCrashCount", "value": 2},
                            {"name": "WorkerRestartCount", "value": 2}
                          ]
                        }
                    """.trimIndent()
                    "Page.captureScreenshot" -> """{"data":"iVBORw0KGgo="}"""
                    else -> "{}"
                }
            }

            client.enableDomains()
            expect(bridge.recordedCommands.map { it.first }).toEqual(
                listOf("DOM.enable", "CSS.enable", "Runtime.enable", "Network.enable", "Page.enable", "Debugger.enable", "Performance.enable")
            )

            rawDocMode = "blank"
            expect(client.getDocument()).toBeNull()
            rawDocMode = "invalid_json"
            expect(client.getDocument()).toBeNull()
            rawDocMode = "null_root"
            expect(client.getDocument()).toBeNull()
            rawDocMode = "valid"

            val doc = client.getDocument()!!
            expect(doc.displayLabel()).toBe("#document")
            val bodyNode = doc.children[0].children[0]
            expect(bodyNode.displayLabel()).toBe("<body#app.main.dark>")
            expect(bodyNode.children[0].displayLabel()).toBe("\"Hello\"")

            val emptyBox = client.getBoxModel(999)
            expect(emptyBox.width).toBe(0)
            val box = client.getBoxModel(3)
            expect(box.width).toBe(320)
            expect(box.paddingLeft).toBe(16.0)
            expect(box.contentWidth).toBe(292.0)

            val (inlineRule, matchedRules) = client.getMatchedStyles(3)
            expect(inlineRule?.cssText).toBe("color: red;")
            expect(matchedRules.size).toBe(1)
            expect(matchedRules[0].selectorText).toBe("#app.main")

            val computed = client.getComputedStyle(3)
            expect(computed["color"]).toBe("rgb(255, 0, 0)")

            client.setStyleTexts(3, "inline:3", "color: blue;")
            client.forcePseudoState(3, listOf("hover", "focus"))
            client.setAttributeValue(3, "data-test", "1")
            client.removeAttribute(3, "data-test")
            client.removeNode(4)
            client.setInspectMode(true)
            client.setInspectMode(false)
            client.highlightNode(3)
            client.hideHighlight()

            evalMode = "value"; expect(client.evaluate("21*2")).toEqual("42" to false)
            evalMode = "exc_text"; expect(client.evaluate("x")).toEqual("ReferenceError: x is not defined" to true)
            evalMode = "exc_desc"; expect(client.evaluate("y")).toEqual("TypeError: bad" to true)
            evalMode = "exc_default"; expect(client.evaluate("z")).toEqual("Uncaught Error" to true)
            evalMode = "null_result"; expect(client.evaluate("null")).toEqual("undefined" to false)
            evalMode = "undef_type"; expect(client.evaluate("undefined")).toEqual("undefined" to false)
            evalMode = "unserializable"; expect(client.evaluate("NaN")).toEqual("NaN" to false)
            evalMode = "desc"; expect(client.evaluate("[]")).toEqual("Array(2)" to false)
            evalMode = "obj_fallback"; expect(client.evaluate("{}")).toEqual("""{"type":"object","objectId":"1"}""" to false)

            client.clearConsole()
            client.setCacheDisabled(true)
            client.clearNetwork()

            val reqs = client.getNetworkRequests()
            expect(reqs.size).toBe(1)
            expect(reqs[0].cacheLabel()).toBe("disk cache")
            expect(client.getResponseBody("req-1")).toBe("console.log(1);")

            val srcs = client.listSources()
            expect(srcs.size).toBe(1)
            expect(client.getScriptSource("s-1")).toBe("const a = 1;")

            val cookies = client.getCookies()
            expect(cookies.size).toBe(1)
            expect(cookies[0].name).toBe("sid")
            client.setCookie("k", "v")
            client.deleteCookie("k")

            val storageItems = client.getStorageItems("local")
            expect(storageItems.size).toBe(1)
            expect(storageItems[0]).toEqual(DevToolsStorageEntry("theme", "dark"))
            client.setStorageItem("local", "a", "b")
            client.removeStorageItem("local", "a")
            client.clearStorage("local")

            val perf = client.getPerformanceMetrics()
            expect(perf.fps).toBe(60.0)
            expect(perf.gpuActive).toBe(true)
            expect(perf.gpuMode).toBe("OUT_OF_PROCESS")
            expect(perf.gpuBackend).toBe("VULKAN")
            expect(perf.gpuAdapter).toBe("SwiftShader")
            expect(perf.workerCrashCount).toBe(2)

            expect(client.captureScreenshotBase64()).toBe("iVBORw0KGgo=")
            client.reloadPage()

            webView.dispose()
        } finally {
            activeDevToolsBridge = null
        }
    }

    it("WebViewDevToolsController handles protocol events, RPC actions, and 500-entry console cap") {
        val bridge = installDevToolsFakeBridge()
        try {
            val webView = WebView(initialUrl = "https://ctrl.test/", config = WebViewConfig(enableDevTools = true))
            val controller = WebViewDevToolsController(webView)
            var changeCount = 0
            val listener: () -> Unit = { changeCount++ }
            controller.addChangeListener(listener)
            controller.addChangeListener(listener) // dedup check

            bridge.handler = { method, _ ->
                when (method) {
                    "DOM.getDocument" -> """
                        {"root":{"nodeId":1,"nodeType":9,"nodeName":"#document","children":[{"nodeId":5,"nodeType":1,"nodeName":"DIV","localName":"div"}]}}
                    """.trimIndent()
                    "DOM.getBoxModel" -> """{"model":{"width":100,"height":50}}"""
                    "CSS.getMatchedStylesForNode" -> """{"inlineStyle":{"styleSheetId":"inline:5","cssText":"margin: 2px;","cssProperties":[{"name":"margin","value":"2px"}]},"matchedCSSRules":[]}"""
                    "CSS.getComputedStyleForNode" -> """{"computedStyle":[{"name":"display","value":"block"}]}"""
                    "Runtime.evaluate" -> """{"result":{"type":"string","value":"ok-eval"}}"""
                    "Network.getRequests" -> """[{"requestId":"bad"}]""".let { """{"requests":[{"requestId":"r1","url":"https://ctrl.test/a","method":"POST","status":201,"statusText":"Created"}]}""" }
                    "Network.getResponseBody" -> """{"body":"{\"ok\":true}"}"""
                    "Sources.listSources" -> """{"sources":[{"scriptId":"s1","url":"https://ctrl.test/s1.js","sourceType":"script","cacheStatus":"INLINE"}]}"""
                    "Debugger.getScriptSource" -> """{"scriptSource":"function run(){}"}"""
                    "Storage.getCookies" -> """{"cookies":[{"name":"c1","value":"v1"}]}"""
                    "Storage.getStorageItems" -> """{"entries":[["k1","v1"]]}"""
                    "Performance.getMetrics" -> """{"metrics":[{"name":"FPS","value":59.5}]}"""
                    else -> "{}"
                }
            }

            controller.attach()
            controller.attach() // idempotent
            expect(bridge.attachedFlag).toBe(true)
            delay(80)

            controller.refreshAll()
            expect(controller.selectedNodeId).toBe(5)
            expect(controller.boxModel.width).toBe(100)
            expect(controller.networkEntries.size).toBe(1)
            expect(controller.loadNetworkBody("r1")).toBe("{\"ok\":true}")
            expect(controller.networkEntries[0].responseBody).toBe("{\"ok\":true}")
            expect(controller.loadSourceText("s1")).toBe("function run(){}")
            expect(controller.sources["s1"]?.sourceText).toBe("function run(){}")
            controller.refreshSources() // keeps cached sourceText
            expect(controller.sources["s1"]?.sourceText).toBe("function run(){}")

            controller.selectNode(0) // ignored
            controller.selectNode(5)
            controller.applyInlineStyleEdit(5, "color: green;")
            controller.forcePseudoStates(5, listOf("hover"))
            controller.setInspectMode(true)
            expect(controller.inspectModeEnabled).toBe(true)
            controller.requestInspectMode(false)
            expect(controller.inspectModeEnabled).toBe(false)
            controller.setNetworkCacheDisabled(true)
            expect(controller.cacheDisabled).toBe(true)

            val evalEntry = controller.evaluateConsoleExpression("1+1")
            expect(evalEntry.message).toBe("ok-eval")
            expect(evalEntry.isException).toBe(false)
            controller.clearConsole()
            expect(controller.consoleEntries.isEmpty()).toBe(true)

            // 500-entry rolling cap
            for (i in 1..505) {
                controller.recordConsole("log", "msg-$i")
            }
            expect(controller.consoleEntries.size).toBe(500)
            expect(controller.consoleEntries.first().message).toBe("msg-6")

            // Protocol events
            bridge.emit("Runtime.consoleCleared", "")
            expect(controller.consoleEntries.isEmpty()).toBe(true)
            bridge.emit("Runtime.consoleAPICalled", "{bad-json")
            bridge.emit(
                "Runtime.consoleAPICalled",
                """{"type":"warn","args":[{"value":"hello"},{"description":"world"}],"stackTrace":{"callFrames":[{"url":"app.js","lineNumber":42}]}}"""
            )
            bridge.emit("Runtime.exceptionThrown", """{"exceptionDetails":{"text":"Boom!"}}""")
            expect(controller.consoleEntries.size).toBe(3)
            expect(controller.consoleEntries[1].sourceId).toBe("app.js")
            expect(controller.consoleEntries[2].isException).toBe(true)

            bridge.emit("Network.requestWillBeSent", """{"requestId":"net-9","request":{"url":"https://ctrl.test/api","method":"PUT"},"type":"Fetch"}""")
            bridge.emit("Network.responseReceived", """{"requestId":"net-9","response":{"status":200,"statusText":"OK","mimeType":"application/json","headers":{"X-Test":"1"},"fromMemoryCache":true,"timing":{"dnsMs":1.0,"connectMs":2.0,"tlsMs":3.0,"ttfbMs":4.0,"downloadMs":5.0,"totalMs":15.0}}}""")
            bridge.emit("Network.loadingFinished", """{"requestId":"net-9","encodedDataLength":512}""")
            bridge.emit("Network.loadingFailed", """{"requestId":"net-9","errorText":"ERR_ABORTED"}""")
            val net9 = controller.networkEntries.first { it.requestId == "net-9" }
            expect(net9.cacheLabel()).toBe("memory cache")
            expect(net9.encodedDataLength).toBe(512L)
            expect(net9.failed).toBe(true)
            expect(net9.errorText).toBe("ERR_ABORTED")

            bridge.emit("Debugger.scriptParsed", """{"scriptId":"s2","url":"https://ctrl.test/s2.js","sourceType":"module","cacheStatus":"L1_HIT"}""")
            expect(controller.sources["s2"]?.cacheStatus).toBe("L1_HIT")

            bridge.emit("Overlay.inspectNodeRequested", """{"nodeId":0}""")
            bridge.emit("Overlay.inspectNodeRequested", """{"nodeId":5}""")
            bridge.emit("DOM.documentUpdated", "{}")
            delay(80)

            controller.clearNetwork()
            expect(controller.networkEntries.isEmpty()).toBe(true)

            val prevChanges = changeCount
            controller.removeChangeListener(listener)
            controller.notifyStateChanged()
            expect(changeCount).toBe(prevChanges)

            controller.detach()
            controller.detach() // idempotent
            expect(bridge.attachedFlag).toBe(false)
            controller.dispose()
            webView.dispose()
        } finally {
            activeDevToolsBridge = null
        }
    }

    it("Host, Fragment, all 6 Panels, and snapshot models cover UI wiring and rendering") {
        val bridge = installDevToolsFakeBridge()
        try {
            bridge.handler = { method, _ ->
                when (method) {
                    "DOM.getDocument" -> """
                        {"root":{"nodeId":1,"nodeType":9,"nodeName":"#document","children":[{"nodeId":2,"nodeType":1,"nodeName":"BODY","localName":"body","attributes":{"id":"main"},"children":[{"nodeId":3,"nodeType":3,"nodeName":"#text","nodeValue":"${"x".repeat(60)}"}]}]}}
                    """.trimIndent()
                    "DOM.getBoxModel" -> """{"model":{"width":400,"height":300,"marginInsets":{"top":1,"right":2,"bottom":3,"left":4},"paddingInsets":{"top":5,"right":6,"bottom":7,"left":8},"contentSize":{"width":380,"height":280}}}"""
                    "CSS.getMatchedStylesForNode" -> """{"inlineStyle":{"styleSheetId":"inline:2","cssText":"color: navy;","cssProperties":[{"name":"color","value":"navy"}]},"matchedCSSRules":[{"rule":{"selectorList":{"text":"body"},"origin":"regular","ruleIndex":0,"style":{"styleSheetId":"s0","cssText":"margin: 0;","cssProperties":[{"name":"margin","value":"0"}]}}}]}"""
                    "CSS.getComputedStyleForNode" -> """{"computedStyle":[{"name":"color","value":"navy"}]}"""
                    "Network.getRequests" -> """{"requests":[{"requestId":"n1","url":"https://panel.test/data","method":"GET","status":200,"statusText":"OK","mimeType":"text/plain"}]}"""
                    "Network.getResponseBody" -> """{"body":"payload-body"}"""
                    "Sources.listSources" -> """{"sources":[{"scriptId":"sc1","url":"https://panel.test/app.js","sourceType":"script","cacheStatus":"L1_HIT"}]}"""
                    "Debugger.getScriptSource" -> """{"scriptSource":"let ok = true;"}"""
                    "Storage.getCookies" -> """{"cookies":[{"name":"auth","value":"tok","domain":"panel.test","path":"/"}]}"""
                    "Storage.getStorageItems" -> """{"entries":[["lsKey","lsVal"]]}"""
                    "Performance.getMetrics" -> """{"metrics":[{"name":"FPS","value":120},{"name":"GpuActive","value":0,"label":"CPU"}]}"""
                    "Page.captureScreenshot" -> """{"data":"QUJD"}"""
                    "Runtime.evaluate" -> """{"result":{"type":"number","value":7}}"""
                    else -> "{}"
                }
            }

            // Snapshot model helpers
            val longTextNode = DevToolsDomNodeSnapshot(nodeId = 10, nodeType = 3, nodeName = "#text", nodeValue = "a".repeat(60))
            expect(longTextNode.displayLabel().endsWith("...\"")).toBe(true)
            val fallbackTagNode = DevToolsDomNodeSnapshot(nodeId = 11, nodeType = 1, nodeName = "SECTION", localName = "")
            expect(fallbackTagNode.displayLabel()).toBe("<section>")
            expect(DevToolsNetworkEntry("1", "u", fromMemoryCache = true).cacheLabel()).toBe("memory cache")
            expect(DevToolsNetworkEntry("2", "u", fromDiskCache = true).cacheLabel()).toBe("disk cache")
            expect(DevToolsNetworkEntry("3", "u").cacheLabel()).toBe("network")
            val styleSnap = DevToolsStyleRuleSnapshot("ss", 0, "div", "regular", "color:red", listOf("color" to "red"))
            val sourceSnap = DevToolsSourceEntry("sc", "u", "script", "L1", "code")
            val cookieSnap = DevToolsCookieEntry("n", "v", "d", "/")
            expect(styleSnap.ruleIndex).toBe(0)
            expect(sourceSnap.cacheStatus).toBe("L1")
            expect(cookieSnap.domain).toBe("d")

            // Host dock modes & toggle
            val webView = WebView(initialUrl = "https://panel.test/", config = WebViewConfig(enableDevTools = true))
            val host = WebViewDevToolsHost(
                webView = webView,
                initialDockMode = DevToolsDockMode.BOTTOM,
                preferredDockMode = DevToolsDockMode.DETACHED_WINDOW
            )
            expect(host.lastDockedMode).toBe(DevToolsDockMode.BOTTOM)
            expect(host.hostSplitPane.orientation).toBe(Orientation.VERTICAL)
            host.toggle() // closes
            expect(host.isOpen).toBe(false)
            host.toggle() // reopens at BOTTOM
            expect(host.isOpen).toBe(true)
            host.open(DevToolsDockMode.HIDDEN) // resolves to lastDockedMode
            expect(host.isOpen).toBe(true)
            host.close()
            host.inspectNode(0)
            host.inspectNode(2)
            delay(80)

            val fragment = host.devToolsFragment!!
            fragment.inspectButton.onClick?.invoke()
            fragment.dockDropdown.onItemSelected?.invoke("UNKNOWN_MODE")
            fragment.dockDropdown.onItemSelected?.invoke(DevToolsDockMode.RIGHT.name)
            expect(host.dockMode).toBe(DevToolsDockMode.RIGHT)
            for (i in DevToolsPanelTab.entries.indices) {
                fragment.tabContainer.onTabSelected?.invoke(i)
            }
            delay(80)

            // Elements panel interactions
            val elements = fragment.elementsPanel
            elements.refreshDomButton.onClick?.invoke()
            elements.inlineStyleField.value = "color: purple;"
            elements.applyStyleButton.onClick?.invoke()
            elements.inlineStyleField.onSubmit?.invoke("color: orange;")
            elements.hoverPseudoCheck.isChecked = true
            elements.hoverPseudoCheck.onCheckedChanged?.invoke(true)
            elements.focusPseudoCheck.isChecked = true
            elements.activePseudoCheck.isChecked = true
            elements.domTreeView.onNodeSelected?.invoke(
                TreeNode(id = "1", label = "#document", data = DevToolsDomNodeSnapshot(1, 9, "#document"))
            )
            elements.render()
            expect(elements.computedStylesTable.rows.isNotEmpty()).toBe(true)

            // Console panel interactions
            val console = fragment.consolePanel
            host.controller.recordConsole("log", "alpha-log", "main.js", 1)
            host.controller.recordConsole("warn", "beta-warn", "main.js", 2)
            host.controller.recordConsole("error", "gamma-err", "main.js", 3, isException = true)
            console.allFilterButton.onClick?.invoke()
            expect(console.entriesList.children.size >= 3).toBe(true)
            console.logFilterButton.onClick?.invoke()
            console.warnFilterButton.onClick?.invoke()
            console.errorFilterButton.onClick?.invoke()
            console.filterField.value = "gamma"
            console.filterField.onValueChanged?.invoke("gamma")
            expect(console.entriesList.children.size).toBe(1)
            console.allFilterButton.onClick?.invoke()
            console.filterField.value = ""
            console.replInput.value = "3+4"
            console.replRunButton.onClick?.invoke()
            console.replInput.onSubmit?.invoke("5+6")
            console.clearButton.onClick?.invoke()
            delay(80)

            // Network panel interactions
            val network = fragment.networkPanel
            host.controller.refreshNetwork()
            network.render()
            expect(network.waterfallTable.rows.size).toBe(1)
            network.selectRequest("n1")
            delay(50)
            network.headersTabBtn.onClick?.invoke()
            expect(network.detailText.text.contains("https://panel.test/data")).toBe(true)
            network.responseTabBtn.onClick?.invoke()
            delay(50)
            network.render()
            expect(network.detailText.text.contains("payload-body")).toBe(true)
            network.timingTabBtn.onClick?.invoke()
            expect(network.detailText.text.contains("TTFB:")).toBe(true)
            network.disableCacheCheck.onCheckedChanged?.invoke(true)
            network.refreshButton.onClick?.invoke()
            network.clearButton.onClick?.invoke()
            delay(80)
            network.render()
            expect(network.detailText.text).toBe("No requests captured.")

            // Sources panel interactions
            val sources = fragment.sourcesPanel
            host.controller.refreshSources()
            sources.render()
            sources.resourceTree.onNodeSelected?.invoke(
                TreeNode("sc1", "[script] app.js", host.controller.sources["sc1"])
            )
            sources.refreshButton.onClick?.invoke()
            delay(80)
            sources.render()
            expect(sources.sourceViewer.value).toBe("let ok = true;")

            // Application panel interactions
            val app = fragment.applicationPanel
            host.controller.refreshStorage()
            app.localStorageBtn.onClick?.invoke()
            expect(app.storageTable.rows.size).toBe(1)
            app.sessionStorageBtn.onClick?.invoke()
            app.cookiesBtn.onClick?.invoke()
            expect(app.storageTable.rows.size).toBe(1)
            app.keyField.value = "newKey"
            app.valueField.value = "newVal"
            app.setButton.onClick?.invoke()
            app.deleteButton.onClick?.invoke()
            app.localStorageBtn.onClick?.invoke()
            app.setButton.onClick?.invoke()
            app.deleteButton.onClick?.invoke()
            app.clearButton.onClick?.invoke()
            app.refreshBtn.onClick?.invoke()
            delay(80)

            // Performance panel interactions
            val perf = fragment.performancePanel
            perf.refreshButton.onClick?.invoke()
            perf.screenshotButton.onClick?.invoke()
            delay(80)
            perf.render()
            expect(perf.metricsTable.rows.size).toBe(13)
            expect(perf.screenshotStatus.text.contains("Captured PNG screenshot")).toBe(true)

            fragment.closeButton.onClick?.invoke()
            expect(host.isOpen).toBe(false)
            host.dispose()
            webView.dispose()
        } finally {
            activeDevToolsBridge = null
        }
    }
}
