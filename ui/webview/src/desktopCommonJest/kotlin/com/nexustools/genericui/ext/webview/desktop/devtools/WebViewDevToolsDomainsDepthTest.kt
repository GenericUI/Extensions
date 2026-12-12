package com.nexustools.genericui.ext.webview.desktop.devtools

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.ext.alien.AlienExtension
import com.nexustools.genericui.ext.alien.system.SystemAlienBootstrap
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.engine.WebViewKNodeBootstrap
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.knode.codecs.BinaryObjectCodec
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createDevToolsTestRuntime(
    eventsOut: MutableList<Pair<String, String>>,
    inspectedOut: MutableList<Triple<Int, Float, Float>> = ArrayList()
): WebViewWorkerRuntime {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    SystemAlienBootstrap.install()
    AlienExtension.useSystemCanvasRenderer()
    return WebViewWorkerRuntime(
        initialWidth = 480,
        initialHeight = 320,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities(),
        userAgentOverride = "DevToolsDepth/2.0",
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = {},
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
        onDevToolsEvent = { method, paramsJson -> eventsOut.add(method to paramsJson) },
        onInspectNodeRequested = { nodeId, x, y -> inspectedOut.add(Triple(nodeId, x, y)) }
    )
}

@JestSuite
val webViewDevToolsDomainsDepthSuite: JestSuiteNode = jestSuite("WebViewDevToolsDomainsDepthTest") {

    it("DOM, CSS, Overlay, and NodeRegistry inspect, mutate, highlight, and compute box model") {
        val prevFactory = GenericUI.activeFactory
        val events = ArrayList<Pair<String, String>>()
        val inspected = ArrayList<Triple<Int, Float, Float>>()
        val runtime = createDevToolsTestRuntime(events, inspected)
        try {
            val dataPng = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
            runtime.engine.resourceLoader.customFetcher = { rawUrl, _ ->
                if (rawUrl.endsWith("ext.css")) {
                    WebResourceResult(
                        url = rawUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "text/css",
                        bytes = ".ext { color: #224466; }".encodeToByteArray()
                    )
                } else {
                    null
                }
            }
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                  <title>DevTools DOM/CSS/Overlay</title>
                  <link rel="stylesheet" href="https://dt.local/ext.css"/>
                  <link rel="icon" href="$dataPng"/>
                  <style>
                    #card { color: #112233; width: 140px; height: 60px; margin: 6px; border: 2px solid #000000; padding: 8px; }
                    #card:hover { color: #990000; }
                  </style>
                </head>
                <body style="margin:0;padding:0;">
                  <div id="card" class="alpha beta" style="background: #eeeeee;">
                    <a id="lnk" href="https://dt.local/target">
                      <img id="pic" src="$dataPng" width="12" height="12"/>
                    </a>
                    <input id="inp" type="text" value="hello"/>
                  </div>
                  <div id="removable">gone</div>
                  <script>
                    window.__dtReady = true;
                  </script>
                </body>
                </html>
                """.trimIndent(),
                "https://dt.local/index.html"
            )

            runtime.setDevToolsAttached(true)
            runtime.handleDevToolsCommand("DOM.enable", "{}")
            runtime.handleDevToolsCommand("CSS.enable", "{}")
            runtime.handleDevToolsCommand("Overlay.enable", "{}")

            val docJson = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("DOM.getDocument", """{"depth":2}""")
            )
            val docId = docJson["root"]?.get("nodeId")?.asInt(0) ?: 0
            expect(docId > 0).toBe(true)

            runtime.handleDevToolsCommand("DOM.requestChildNodes", """{"nodeId":$docId,"depth":3}""")
            expect(events.any { it.first == "DOM.setChildNodes" }).toBe(true)

            val cardRes = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("DOM.querySelector", """{"nodeId":$docId,"selector":"#card"}""")
            )
            val cardId = cardRes["nodeId"]?.asInt(0) ?: 0
            expect(cardId > 0).toBe(true)

            val allDivs = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("DOM.querySelectorAll", """{"nodeId":$docId,"selector":"div"}""")
            )
            expect(allDivs["nodeIds"]?.arrayElements.orEmpty().size >= 2).toBe(true)

            val outerHtml = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("DOM.getOuterHTML", """{"nodeId":$cardId}""")
            )
            expect(outerHtml["outerHTML"]?.asString().orEmpty().contains("id=\"card\"")).toBe(true)

            // Attribute mutations via CDP
            runtime.handleDevToolsCommand("DOM.setAttributeValue", """{"nodeId":$cardId,"name":"data-mode","value":"active"}""")
            expect(runtime.engine.document.getElementById("card")?.getAttribute("data-mode")).toBe("active")
            runtime.handleDevToolsCommand("DOM.removeAttribute", """{"nodeId":$cardId,"name":"data-mode"}""")
            expect(runtime.engine.document.getElementById("card")?.getAttribute("data-mode")).toBeNull()

            // Box model & location hit test
            val boxModel = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("DOM.getBoxModel", """{"nodeId":$cardId}""")
            )
            val model = boxModel["model"]!!
            expect(model["content"]?.arrayElements?.size).toBe(8)
            expect(model["padding"]?.arrayElements?.size).toBe(8)
            expect(model["border"]?.arrayElements?.size).toBe(8)
            expect(model["margin"]?.arrayElements?.size).toBe(8)

            val locRes = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("DOM.getNodeForLocation", """{"x":20.0,"y":20.0}""")
            )
            expect((locRes["nodeId"]?.asInt(0) ?: 0) > 0).toBe(true)

            // Live DOM mutation notification paths
            val cardEl = runtime.engine.document.getElementById("card")!!
            val extraSpan = runtime.engine.document.createElement("span").apply {
                setAttribute("class", "badge one two three")
                textContent = "extra"
            }
            cardEl.appendChild(extraSpan)
            runtime.devToolsAgent.onDomChildInserted(cardEl, extraSpan)
            runtime.devToolsAgent.onDomAttributeModified(extraSpan, "data-live", "yes")
            runtime.devToolsAgent.onDomAttributeModified(extraSpan, "data-live", null)
            cardEl.removeChild(extraSpan)
            runtime.devToolsAgent.onDomChildRemoved(cardEl, extraSpan)
            expect(events.any { it.first == "DOM.childNodeInserted" }).toBe(true)
            expect(events.any { it.first == "DOM.attributeModified" }).toBe(true)
            expect(events.any { it.first == "DOM.attributeRemoved" }).toBe(true)
            expect(events.any { it.first == "DOM.childNodeRemoved" }).toBe(true)

            // CSS domain: inline, computed, matched, forcePseudoState, setStyleTexts (inline & sheet)
            val inlineStyle = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("CSS.getInlineStylesForNode", """{"nodeId":$cardId}""")
            )
            expect(inlineStyle["inlineStyle"]?.get("styleSheetId")?.asString()).toBe("inline:$cardId")

            val computedStyle = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("CSS.getComputedStyleForNode", """{"nodeId":$cardId}""")
            )
            expect(computedStyle["computedStyle"]?.arrayElements.orEmpty().isNotEmpty()).toBe(true)

            runtime.handleDevToolsCommand(
                "CSS.forcePseudoState",
                """{"nodeId":$cardId,"forcedPseudoClasses":["hover","focus","active"]}"""
            )
            val matched = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("CSS.getMatchedStylesForNode", """{"nodeId":$cardId}""")
            )
            expect(matched["matchedCSSRules"]?.arrayElements.orEmpty().isNotEmpty()).toBe(true)
            expect(matched["pseudoStates"]?.arrayElements.orEmpty().size).toBe(3)

            val setStyleRes = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand(
                    "CSS.setStyleTexts",
                    """{"edits":[{"styleSheetId":"inline:$cardId","text":"color: #ff0000 !important; padding: 4px;"},{"styleSheetId":"sheet:1:0","text":"color: #00aa00;"}]}"""
                )
            )
            expect(setStyleRes["styles"]?.arrayElements.orEmpty().size).toBe(2)

            // Overlay highlight + screenshot triggers paintHighlightOverlay with margin/border/padding/tooltip
            runtime.handleDevToolsCommand("Overlay.highlightNode", """{"nodeId":$cardId}""")
            val shotWithOverlay = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("Page.captureScreenshot", "{}")
            )
            val b64 = shotWithOverlay["data"]?.asString().orEmpty()
            expect(b64.startsWith("iVBORw0KGgo")).toBe(true)
            runtime.handleDevToolsCommand("Overlay.hideHighlight", "{}")

            // Overlay inspect mode pointer interception (move, down, up, unknown)
            val inspectRes = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("Overlay.setInspectMode", """{"mode":"searchForNode","enabled":true}""")
            )
            expect(inspectRes["inspectMode"]?.asBoolean(false)).toBe(true)
            expect(runtime.devToolsAgent.interceptPointerEvent("move", 25f, 25f)).toBe(true)
            expect(runtime.devToolsAgent.interceptPointerEvent("unknown", 25f, 25f)).toBe(false)
            expect(runtime.devToolsAgent.interceptPointerEvent("up", 25f, 25f)).toBe(true)
            expect(runtime.devToolsAgent.interceptPointerEvent("down", 25f, 25f)).toBe(true)
            expect(inspected.isNotEmpty()).toBe(true)
            expect(events.any { it.first == "Overlay.nodeHighlightRequested" }).toBe(true)
            expect(events.any { it.first == "Overlay.inspectNodeRequested" }).toBe(true)

            // Context menu target enrichment (link, image, editable input)
            val picEl = runtime.engine.document.getElementById("pic")!!
            val inpEl = runtime.engine.document.getElementById("inp")!!
            val linkImgTarget = runtime.devToolsAgent.domDomain.let {
                runtime.handleDevToolsCommand("DOM.querySelector", """{"nodeId":$docId,"selector":"#pic"}""")
                runtime.devToolsAgent.hitTestContextMenu(0f, 0f)
            }
            expect(linkImgTarget.nodeId >= 0).toBe(true)
            // Build context menu targets directly via registry through querySelector + nodeId
            val picId = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("DOM.querySelector", """{"nodeId":$docId,"selector":"#pic"}""")
            )["nodeId"]?.asInt(0) ?: 0
            expect(picId > 0).toBe(true)
            expect(picEl.getAttribute("src") == dataPng).toBe(true)
            expect(inpEl.lowerTagName).toBe("input")

            // Remove node via CDP
            val remId = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("DOM.querySelector", """{"nodeId":$docId,"selector":"#removable"}""")
            )["nodeId"]?.asInt(0) ?: 0
            expect(remId > 0).toBe(true)
            runtime.handleDevToolsCommand("DOM.removeNode", """{"nodeId":$remId}""")
            expect(runtime.engine.document.getElementById("removable")).toBeNull()

            // Unknown commands & disable calls
            expect(runtime.handleDevToolsCommand("DOM.unknown", "{}")).toBe("null")
            expect(runtime.handleDevToolsCommand("CSS.unknown", "{}")).toBe("null")
            expect(runtime.handleDevToolsCommand("Overlay.unknown", "{}")).toBe("null")
            runtime.handleDevToolsCommand("CSS.disable", "{}")
            runtime.handleDevToolsCommand("DOM.disable", "{}")
            runtime.handleDevToolsCommand("Overlay.disable", "{}")
        } finally {
            runtime.dispose()
            GenericUI.activeFactory = prevFactory
        }
    }

    it("Page, Storage, Sources, Performance, and Network static subresource DevTools domains work end-to-end") {
        val prevFactory = GenericUI.activeFactory
        val events = ArrayList<Pair<String, String>>()
        val runtime = createDevToolsTestRuntime(events)
        try {
            val dataPng = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                  <title>Domains Part 2</title>
                  <link rel="icon" href="$dataPng"/>
                  <style>p { color: #334455; }</style>
                </head>
                <body>
                  <p id="p1">hello</p>
                  <img id="img1" src="$dataPng" width="8" height="8"/>
                  <script>console.info('p2');</script>
                </body>
                </html>
                """.trimIndent(),
                "https://dt2.local/page.html"
            )
            runtime.setDevToolsAttached(true)

            // Page domain
            runtime.handleDevToolsCommand("Page.enable", "{}")
            val tree = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("Page.getResourceTree", "{}")
            )
            val resources = tree["frameTree"]?.get("resources")?.arrayElements.orEmpty()
            expect(resources.size >= 2).toBe(true)
            expect(tree["frameTree"]?.get("frame")?.get("url")?.asString()).toBe("https://dt2.local/page.html")

            // Storage domain (cookies + localStorage + sessionStorage)
            val setCookie = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("Storage.setCookie", """{"name":"sid","value":"v42"}""")
            )
            expect(setCookie["success"]?.asBoolean(false)).toBe(true)
            val cookies = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("Storage.getCookies", "{}")
            )["cookies"]?.arrayElements.orEmpty()
            expect(cookies.any { it["name"]?.asString() == "sid" && it["value"]?.asString() == "v42" }).toBe(true)
            runtime.handleDevToolsCommand("Storage.deleteCookies", """{"name":"sid"}""")
            val cookiesAfterDel = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("Storage.getCookies", "{}")
            )["cookies"]?.arrayElements.orEmpty()
            expect(cookiesAfterDel.isEmpty()).toBe(true)

            runtime.handleDevToolsCommand("Storage.setCookie", """{"name":"c2","value":"1"}""")
            runtime.handleDevToolsCommand("Storage.clear", """{"storageType":"cookies"}""")
            expect(
                BinaryObjectCodec.jsonToValue(runtime.handleDevToolsCommand("Storage.getCookies", "{}"))["cookies"]?.arrayElements.orEmpty().isEmpty()
            ).toBe(true)

            runtime.handleDevToolsCommand("DOMStorage.setDOMStorageItem", """{"storageType":"local","key":"lk","value":"lv"}""")
            runtime.handleDevToolsCommand("DOMStorage.setDOMStorageItem", """{"storageType":"session","key":"sk","value":"sv"}""")
            val localItems = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("DOMStorage.getDOMStorageItems", """{"storageType":"local"}""")
            )["entries"]?.arrayElements.orEmpty()
            expect(localItems.size).toBe(1)
            val sessionItems = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("Storage.getStorageItems", """{"storageType":"sessionStorage"}""")
            )["entries"]?.arrayElements.orEmpty()
            expect(sessionItems.size).toBe(1)
            runtime.handleDevToolsCommand("Storage.removeStorageItem", """{"storageType":"local","key":"lk"}""")
            runtime.handleDevToolsCommand("Storage.clear", """{"storageType":"session"}""")
            expect(
                BinaryObjectCodec.jsonToValue(runtime.handleDevToolsCommand("Storage.getStorageItems", """{"storageType":"session"}"""))["entries"]?.arrayElements.orEmpty().isEmpty()
            ).toBe(true)

            // Sources & Debugger domain
            runtime.devToolsAgent.onScriptExecuted("https://dt2.local/app.js", "var z = 9;", isInline = false, cacheHit = true)
            val listed = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("Sources.listSources", "{}")
            )["sources"]?.arrayElements.orEmpty()
            expect(listed.isNotEmpty()).toBe(true)
            val firstId = listed.first()["scriptId"]?.asString()!!
            runtime.handleDevToolsCommand("Debugger.enable", "{}")
            expect(events.any { it.first == "Debugger.scriptParsed" }).toBe(true)
            val srcRes = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("Debugger.getScriptSource", """{"scriptId":"$firstId"}""")
            )
            expect(srcRes["scriptSource"]?.asString().orEmpty().isNotEmpty()).toBe(true)
            runtime.handleDevToolsCommand("Debugger.disable", "{}")

            // Performance domain
            runtime.handleDevToolsCommand("Performance.enable", "{}")
            runtime.devToolsAgent.recordFrameTiming(1.1, 2.2, 0.5, 2)
            runtime.devToolsAgent.recordFrameTiming(0.9, 1.8, 0.4, 1)
            val perfMetrics = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("Performance.getMetrics", "{}")
            )["metrics"]?.arrayElements.orEmpty()
            expect(perfMetrics.any { it["name"]?.asString() == "FPS" }).toBe(true)
            expect(perfMetrics.any { it["name"]?.asString() == "Nodes" && (it["value"]?.asDouble(0.0) ?: 0.0) > 0.0 }).toBe(true)
            runtime.handleDevToolsCommand("Performance.disable", "{}")

            // Network domain: static subresources + >400 eviction + missing response body
            runtime.handleDevToolsCommand("Network.enable", "{}")
            runtime.devToolsAgent.networkDomain.recordStaticDocumentSubresources()
            for (i in 0..405) {
                val rid = runtime.devToolsAgent.networkDomain.beginRequest("https://dt2.local/item/$i", "GET", "XHR")
                if (i == 405) {
                    runtime.devToolsAgent.networkDomain.failRequest(rid, "Aborted", 5.0)
                }
            }
            val missingBody = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("Network.getResponseBody", """{"requestId":"nonexistent"}""")
            )
            expect(missingBody["body"]?.asString()).toBe("")

            // Page.navigate using data: URL (strictly offline) and Page.disable
            val navRes = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("Page.navigate", """{"url":"data:text/html,%3Ch1%3ENav%3C/h1%3E"}""")
            )
            expect(navRes["frameId"]?.asString()).toBe("main-frame")
            runtime.handleDevToolsCommand("Page.disable", "{}")
        } finally {
            runtime.dispose()
            GenericUI.activeFactory = prevFactory
        }
    }
}
