package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.engine.WebViewKNodeBootstrap
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsBomApisBridge
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomEventSystem
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomNodeRegistry
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEventScheduler
import com.nexustools.genericui.ext.webview.desktop.njs.NjsNetworkAndHostBridge
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.runtime.EventLoop
import com.nexustools.njs.runtime.Global
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

private fun createWave15Runtime(
    jsErrors: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_IFRAMES to true),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val webViewWave15LineHeightFetchAndIframeDeferSuite: JestSuiteNode = jestSuite("WebViewWave15LineHeightFetchAndIframeDeferTest") {

    it("computedLineHeightResolvesUnitlessMultiplierPercentageAndNormal", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave15Runtime(jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html>
                <head>
                  <style>
                    #parent { font-size: 16px; line-height: 1.5; }
                    #child { font-size: 20px; }
                    #norm { font-size: 16px; line-height: normal; }
                    #pct { font-size: 16px; line-height: 150%; }
                  </style>
                </head>
                <body>
                  <div id="parent"><span id="child">Child</span></div>
                  <div id="norm">Normal</div>
                  <div id="pct">Percent</div>
                </body>
                </html>
            """.trimIndent()
            runtime.loadHtml(html, "https://wave15-lh.test/index.html")

            expect(runtime.evaluateJavaScript("getComputedStyle(document.getElementById('parent')).lineHeight").second)
                .toBe("24px")
            expect(runtime.evaluateJavaScript("getComputedStyle(document.getElementById('child')).lineHeight").second)
                .toBe("30px")
            expect(runtime.evaluateJavaScript("getComputedStyle(document.getElementById('norm')).lineHeight").second)
                .toBe("normal")
            expect(runtime.evaluateJavaScript("getComputedStyle(document.getElementById('pct')).lineHeight").second)
                .toBe("24px")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("fetchSetsSpecResponseTypeAndPreservesAcrossClone", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave15Runtime(jsErrors)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://app.wave15.test/index.html")
            runtime.engine.resourceLoader.customFetcher = { rawUrl, _ ->
                when {
                    rawUrl == "https://app.wave15.test/same.json" -> WebResourceResult(
                        url = rawUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "application/json",
                        headers = mapOf("content-type" to "application/json"),
                        bytes = "{\"ok\":true}".encodeToByteArray()
                    )
                    rawUrl == "https://api.other.test/cors.json" -> WebResourceResult(
                        url = rawUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "application/json",
                        headers = mapOf(
                            "content-type" to "application/json",
                            "access-control-allow-origin" to "*"
                        ),
                        bytes = "{\"cors\":true}".encodeToByteArray()
                    )
                    rawUrl == "https://api.other.test/opaque.png" -> WebResourceResult(
                        url = rawUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "image/png",
                        headers = mapOf("content-type" to "image/png"),
                        bytes = byteArrayOf(1, 2, 3, 4)
                    )
                    else -> null
                }
            }

            runtime.evaluateJavaScript(
                """
                window.__fetchRes = { done: false };
                Promise.all([
                  fetch('https://app.wave15.test/same.json'),
                  fetch('https://api.other.test/cors.json'),
                  fetch('https://api.other.test/opaque.png', { mode: 'no-cors' })
                ]).then(function(list) {
                  var basic = list[0];
                  var cors = list[1];
                  var opaque = list[2];
                  var basicClone = basic.clone();
                  var corsClone = cors.clone();
                  var opaqueClone = opaque.clone();
                  window.__fetchRes.basicType = basic.type;
                  window.__fetchRes.basicCloneType = basicClone.type;
                  window.__fetchRes.basicStatus = basic.status;
                  window.__fetchRes.corsType = cors.type;
                  window.__fetchRes.corsCloneType = corsClone.type;
                  window.__fetchRes.corsStatus = cors.status;
                  window.__fetchRes.opaqueType = opaque.type;
                  window.__fetchRes.opaqueCloneType = opaqueClone.type;
                  window.__fetchRes.opaqueStatus = opaque.status;
                  window.__fetchRes.done = true;
                });
                """.trimIndent()
            )

            for (i in 0 until 20) {
                runtime.stepPeriodicTick(16f)
                if (runtime.evaluateJavaScript("window.__fetchRes.done").second == "true") break
            }

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__fetchRes.done").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__fetchRes.basicType").second).toBe("basic")
            expect(runtime.evaluateJavaScript("window.__fetchRes.basicCloneType").second).toBe("basic")
            expect(runtime.evaluateJavaScript("window.__fetchRes.basicStatus").second).toBe("200")
            expect(runtime.evaluateJavaScript("window.__fetchRes.corsType").second).toBe("cors")
            expect(runtime.evaluateJavaScript("window.__fetchRes.corsCloneType").second).toBe("cors")
            expect(runtime.evaluateJavaScript("window.__fetchRes.corsStatus").second).toBe("200")
            expect(runtime.evaluateJavaScript("window.__fetchRes.opaqueType").second).toBe("opaque")
            expect(runtime.evaluateJavaScript("window.__fetchRes.opaqueCloneType").second).toBe("opaque")
            expect(runtime.evaluateJavaScript("window.__fetchRes.opaqueStatus").second).toBe("0")
        } finally {
            runtime.dispose()
        }
    }

    it("loadOutstandingIframesDefersZeroAreaHiddenIframeFor500msBeforeExecuting", timeoutMs = 15_000L) {
        WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
        EventLoop.clearPending()
        val global = Global(RuntimeCompiler()).apply { initStandards() }
        val engine = WebAlienDocumentEngine(
            initialWidth = 400,
            initialHeight = 300,
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_IFRAMES to true),
            allowFileAccess = false
        )
        val fetchedUrls = ArrayList<String>()
        engine.resourceLoader.customFetcher = { rawUrl, _ ->
            fetchedUrls.add(rawUrl)
            WebResourceResult(
                url = rawUrl,
                status = 200,
                statusText = "OK",
                mimeType = "text/html",
                bytes = "<html><body><p>Loaded $rawUrl</p></body></html>".encodeToByteArray()
            )
        }
        val scheduler = NjsEventScheduler()
        val consoleMessages = ArrayList<Pair<String, String>>()
        val events = NjsDomEventSystem(global, scheduler).also {
            it.windowObject = global
            it.installConstructors()
        }
        val registry = NjsDomNodeRegistry(global, engine, events).also {
            it.windowObject = global
            it.installConstructors()
        }
        val bomBridge = NjsBomApisBridge(
            jsGlobal = global,
            engine = engine,
            scheduler = scheduler,
            events = events,
            registry = registry,
            windowObj = global,
            userAgentOverride = null,
            onNavigateRequest = {},
            onReloadRequest = {},
            onConsoleLog = { lvl, msg -> consoleMessages.add(lvl to msg) }
        )
        val networkBridge = NjsNetworkAndHostBridge(
            jsGlobal = global,
            engine = engine,
            scheduler = scheduler,
            events = events,
            registry = registry,
            bomBridge = bomBridge,
            windowObj = global,
            onConsoleLog = { lvl, msg -> consoleMessages.add(lvl to msg) },
            onPostMessageToHost = {},
            onHostBridgeCall = { _, _ -> "{}" }
        ).also {
            it.install()
        }

        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                  <iframe id="hidden-frame" width="0" height="0" src="https://wave15-defer.test/hidden.html"></iframe>
                </body></html>
            """.trimIndent()
            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                url = "https://wave15-defer.test/index.html",
                allowStorage = false
            )
            engine.replaceDocument(doc)

            val hiddenEl = doc.getElementById("hidden-frame")!!

            // Deferred hidden iframe must not load immediately or during a 0ms timer pump.
            networkBridge.loadOutstandingIframes(deferHiddenIframes = true, shouldStop = { false })
            val immediateRan = scheduler.flushReadyTimersAndPump()
            expect(immediateRan).toBe(0)
            expect(fetchedUrls.isEmpty()).toBe(true)
            expect(engine.getIframeSubEngine(hiddenEl) == null).toBe(true)
            expect(scheduler.hasImminentTimers(withinMs = 50.0)).toBe(false)
            expect(scheduler.hasImminentTimers(withinMs = 600.0)).toBe(true)

            // Once >= 500ms passes, pumping ready timers loads the deferred hidden iframe.
            runBlocking { delay(520L) }
            val delayedRan = scheduler.flushReadyTimersAndPump()
            expect(delayedRan >= 1).toBe(true)
            expect(fetchedUrls).toEqual(listOf("https://wave15-defer.test/hidden.html"))
            expect(engine.getIframeSubEngine(hiddenEl) != null).toBe(true)
            expect(engine.getIframeSubEngine(hiddenEl)?.document?.url).toBe("https://wave15-defer.test/hidden.html")
            expect(consoleMessages.none { it.first == "error" }).toBe(true)
        } finally {
            networkBridge.dispose()
            scheduler.clearAll()
            EventLoop.clearPending()
            engine.dispose()
        }
    }
}
