package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsBomApisBridge
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomEventSystem
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomNodeRegistry
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEventScheduler
import com.nexustools.genericui.ext.webview.desktop.njs.NjsNetworkAndHostBridge
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.runtime.EventLoop
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined
import kotlinx.coroutines.delay

@JestSuite
val webViewWave13IframeBudgetSuite: JestSuiteNode = jestSuite("WebViewWave13IframeBudgetTest") {

    it("loadOutstandingIframesSkipsLoadingImmediatelyWhenBudgetAlreadyExhausted", timeoutMs = 15_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        EventLoop.clearPending()
        val global = Global(RuntimeCompiler()).apply { initStandards() }
        val engine = WebAlienDocumentEngine(
            initialWidth = 400,
            initialHeight = 300,
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_IFRAMES to true),
            allowFileAccess = false
        )
        var fetchCount = 0
        engine.resourceLoader.customFetcher = { rawUrl, _ ->
            fetchCount++
            WebResourceResult(
                url = rawUrl,
                status = 200,
                statusText = "OK",
                mimeType = "text/html",
                bytes = "<html><body><p>Loaded</p></body></html>".encodeToByteArray()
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
                  <iframe id="ext" src="https://wave13-iframe.test/frame.html"></iframe>
                  <iframe id="inline" srcdoc="<html><body><p>Inline</p></body></html>"></iframe>
                </body></html>
            """.trimIndent()
            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                url = "https://wave13-iframe.test/index.html",
                allowStorage = false
            )
            engine.replaceDocument(doc)

            val extEl = doc.getElementById("ext")!!
            val inlineEl = doc.getElementById("inline")!!

            // Budget already exhausted: must skip external fetch and sub-engine instantiation immediately.
            networkBridge.loadOutstandingIframes { true }
            expect(fetchCount).toBe(0)
            expect(engine.getIframeSubEngine(extEl) == null).toBe(true)
            expect(engine.getIframeSubEngine(inlineEl) == null).toBe(true)

            // Once budget is available, outstanding iframes load normally.
            networkBridge.loadOutstandingIframes { false }
            expect(fetchCount).toBe(1)
            expect(engine.getIframeSubEngine(extEl) != null).toBe(true)
            expect(engine.getIframeSubEngine(inlineEl) != null).toBe(true)
            expect(engine.getIframeSubEngine(extEl)?.document?.url).toBe("https://wave13-iframe.test/frame.html")
            expect(consoleMessages.none { it.first == "error" }).toBe(true)
        } finally {
            networkBridge.dispose()
            scheduler.clearAll()
            EventLoop.clearPending()
            engine.dispose()
        }
    }

    it("iframeInfiniteLoopInlineScriptAbortsCooperativelyViaParentExecutionDeadlineCheck", timeoutMs = 15_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        EventLoop.clearPending()
        val global = Global(RuntimeCompiler()).apply { initStandards() }
        var deadlineChecks = 0
        global.executionDeadlineCheck = {
            deadlineChecks++
            deadlineChecks >= 3
        }
        val engine = WebAlienDocumentEngine(
            initialWidth = 400,
            initialHeight = 300,
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_IFRAMES to true),
            allowFileAccess = false
        ).also { eng ->
            eng.onExecutionBudgetCheck = {
                if (global.executionDeadlineCheck != null) {
                    global.checkExecutionBudget()
                }
            }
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
                  <iframe id="loop-frame" srcdoc="<html><body><script>var i = 0; while (true) { i = i + 1; }</script><script>window.__afterLoopRan = true;</script><p>Content</p></body></html>"></iframe>
                </body></html>
            """.trimIndent()
            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                url = "https://wave13-iframe-loop.test/index.html",
                allowStorage = false
            )
            engine.replaceDocument(doc)

            networkBridge.loadOutstandingIframes { false }

            val loopEl = doc.getElementById("loop-frame")!!
            val subEngine = engine.getIframeSubEngine(loopEl)
            expect(subEngine != null).toBe(true)
            expect(subEngine?.onExecutionBudgetCheck === engine.onExecutionBudgetCheck).toBe(true)
            expect(deadlineChecks >= 3).toBe(true)
            expect(consoleMessages.none { it.first == "error" }).toBe(true)
            expect(consoleMessages.any { it.first == "warn" && it.second.contains("budget exceeded") }).toBe(true)

            val iframeJsObj = registry.wrapNode(loopEl)
            val subWin = iframeJsObj.get("contentWindow", Scopable.OR_NULL) as? GenericObject
            expect(subWin != null).toBe(true)
            val afterVal = subWin?.get("__afterLoopRan", Scopable.OR_NULL)
            expect(afterVal == null || afterVal === Undefined).toBe(true)
        } finally {
            global.executionDeadlineCheck = null
            networkBridge.dispose()
            scheduler.clearAll()
            EventLoop.clearPending()
            engine.dispose()
        }
    }

    it("loadOutstandingIframesDefersHiddenZeroAreaIframeUntilTimerPumpWhileLoadingVisibleImmediately", timeoutMs = 15_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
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
                  <iframe id="visible-frame" width="300" height="150" src="https://wave13-defer.test/visible.html"></iframe>
                  <iframe id="hidden-frame" width="0" height="0" src="https://wave13-defer.test/hidden.html"></iframe>
                </body></html>
            """.trimIndent()
            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                url = "https://wave13-defer.test/index.html",
                allowStorage = false
            )
            engine.replaceDocument(doc)

            val visibleEl = doc.getElementById("visible-frame")!!
            val hiddenEl = doc.getElementById("hidden-frame")!!

            // Visible iframe loads immediately; 0x0 hidden iframe is deferred by 500ms onto the scheduler queue.
            networkBridge.loadOutstandingIframes(shouldStop = { false }, deferHiddenIframes = true)
            expect(fetchedUrls.size).toBe(1)
            expect(fetchedUrls[0]).toBe("https://wave13-defer.test/visible.html")
            expect(engine.getIframeSubEngine(visibleEl) != null).toBe(true)
            expect(engine.getIframeSubEngine(hiddenEl) == null).toBe(true)
            expect(scheduler.hasImminentTimers(withinMs = 50.0)).toBe(false)
            expect(scheduler.hasImminentTimers(withinMs = 600.0)).toBe(true)
            expect(scheduler.flushReadyTimersAndPump()).toBe(0)
            expect(fetchedUrls.size).toBe(1)

            // Once >= 500ms elapses, pumping ready timers lazily loads the deferred hidden iframe.
            delay(520L)
            val ranTimers = scheduler.flushReadyTimersAndPump()
            expect(ranTimers >= 1).toBe(true)
            expect(fetchedUrls.size).toBe(2)
            expect(fetchedUrls[1]).toBe("https://wave13-defer.test/hidden.html")
            expect(engine.getIframeSubEngine(hiddenEl) != null).toBe(true)
            expect(engine.getIframeSubEngine(hiddenEl)?.document?.url).toBe("https://wave13-defer.test/hidden.html")
            expect(consoleMessages.none { it.first == "error" }).toBe(true)
        } finally {
            networkBridge.dispose()
            scheduler.clearAll()
            EventLoop.clearPending()
            engine.dispose()
        }
    }
}
