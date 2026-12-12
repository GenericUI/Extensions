package com.nexustools.genericui.ext.webviewdevtools

import com.nexustools.genericui.ext.alien.AlienExtension
import com.nexustools.genericui.ext.alien.system.SystemAlienBootstrap
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.knode.codecs.BinaryObjectCodec
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val webViewDevToolsEndToEndTest = jestSuite("Worker DevTools Protocol End-to-End") {
    test("DOM, CSS live edit, Runtime REPL with $0, Storage, Sources, and Performance work against worker runtime") {
        SystemAlienBootstrap.install()
        AlienExtension.useSystemCanvasRenderer()

        val events = mutableListOf<Pair<String, String>>()
        var inspectedNodeId = 0

        val runtime = WebViewWorkerRuntime(
            initialWidth = 640,
            initialHeight = 480,
            enableJavaScript = true,
            allowFileAccess = true,
            capabilities = WebViewResolvedCapabilities(),
            userAgentOverride = null,
            onConsoleMessage = { _, _, _, _ -> },
            onJavaScriptError = { },
            onPageFinished = { _, _, _ -> },
            onWebMessageToHost = { },
            onHostBridgeCall = { _, _ -> "" },
            onDevToolsEvent = { method, paramsJson ->
                events.add(method to paramsJson)
            },
            onInspectNodeRequested = { nodeId, _, _ ->
                inspectedNodeId = nodeId
            }
        )

        try {
            runtime.setDevToolsAttached(true)
            runtime.handleDevToolsCommand("DOM.enable", "{}")
            runtime.handleDevToolsCommand("CSS.enable", "{}")
            runtime.handleDevToolsCommand("Runtime.enable", "{}")
            runtime.handleDevToolsCommand("Network.enable", "{}")
            runtime.handleDevToolsCommand("Debugger.enable", "{}")
            runtime.handleDevToolsCommand("Performance.enable", "{}")

            runtime.loadHtml(
                """
                <!doctype html>
                <html>
                  <head>
                    <style>
                      #box { color: rgb(10, 20, 30); padding: 12px; }
                    </style>
                  </head>
                  <body>
                    <div id="box" class="hero" style="margin: 4px;">Hello DevTools</div>
                    <script>
                      console.log("boot-ok", 42);
                      localStorage.setItem("theme", "midnight");
                    </script>
                  </body>
                </html>
                """.trimIndent(),
                "https://devtools.local/test.html"
            )

            // DOM.getDocument
            val docRes = BinaryObjectCodec.jsonToValue(runtime.handleDevToolsCommand("DOM.getDocument", "{\"depth\":-1}"))
            val rootNodeId = docRes["root"]?.get("nodeId")?.asInt(0) ?: 0
            expect(rootNodeId > 0).toBe(true)

            // DOM.querySelector
            val qRes = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("DOM.querySelector", "{\"nodeId\":$rootNodeId,\"selector\":\"#box\"}")
            )
            val boxNodeId = qRes["nodeId"]?.asInt(0) ?: 0
            expect(boxNodeId > 0).toBe(true)

            // CSS.getMatchedStylesForNode + live CSS.setStyleTexts
            val matchedBefore = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("CSS.getMatchedStylesForNode", "{\"nodeId\":$boxNodeId}")
            )
            val matchedRules = matchedBefore["matchedCSSRules"]?.arrayElements.orEmpty()
            expect(matchedRules.isNotEmpty()).toBe(true)

            runtime.handleDevToolsCommand(
                "CSS.setStyleTexts",
                "{\"edits\":[{\"styleSheetId\":\"inline:$boxNodeId\",\"text\":\"color: rgb(255, 0, 0); padding: 20px;\"}]}"
            )
            val computedAfter = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("CSS.getComputedStyleForNode", "{\"nodeId\":$boxNodeId}")
            )
            val colorProp = computedAfter["computedStyle"]?.arrayElements
                ?.firstOrNull { it["name"]?.asString() == "color" }
                ?.get("value")?.asString().orEmpty()
            expect(colorProp.contains("255")).toBe(true)

            // Runtime.evaluate with $0 selected element
            val evalRes = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("Runtime.evaluate", "{\"expression\":\"\$0.id\"}")
            )
            expect(evalRes["result"]?.get("value")?.asString()).toBe("box")

            // Storage & Cookies
            val storageRes = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("Storage.getStorageItems", "{\"storageType\":\"local\"}")
            )
            val hasTheme = storageRes["entries"]?.arrayElements?.any { pair ->
                pair[0]?.asString() == "theme" && pair[1]?.asString() == "midnight"
            } == true
            expect(hasTheme).toBe(true)

            runtime.handleDevToolsCommand("Storage.setCookie", "{\"name\":\"sid\",\"value\":\"abc123\"}")
            val cookiesRes = BinaryObjectCodec.jsonToValue(runtime.handleDevToolsCommand("Storage.getCookies", "{}"))
            val hasCookie = cookiesRes["cookies"]?.arrayElements?.any {
                it["name"]?.asString() == "sid" && it["value"]?.asString() == "abc123"
            } == true
            expect(hasCookie).toBe(true)

            // Sources & Performance & Console events
            val sourcesRes = BinaryObjectCodec.jsonToValue(runtime.handleDevToolsCommand("Sources.listSources", "{}"))
            expect(sourcesRes["sources"]?.arrayElements.orEmpty().isNotEmpty()).toBe(true)

            val perfRes = BinaryObjectCodec.jsonToValue(runtime.handleDevToolsCommand("Performance.getMetrics", "{}"))
            expect(perfRes["metrics"]?.arrayElements.orEmpty().isNotEmpty()).toBe(true)
            expect(events.any { it.first == "Runtime.consoleAPICalled" }).toBe(true)

            // Inspect overlay hit-test + context menu hit-test
            runtime.handleDevToolsCommand("Overlay.setInspectMode", "{\"mode\":\"searchForNode\",\"enabled\":true}")
            val hitTarget = runtime.hitTestContextMenu(40f, 30f)
            expect(hitTarget.nodeId > 0).toBe(true)
            runtime.handlePointerEvent("down", 40f, 30f, 0)
            expect(inspectedNodeId >= 0).toBe(true)
        } finally {
            runtime.dispose()
        }
    }
}
