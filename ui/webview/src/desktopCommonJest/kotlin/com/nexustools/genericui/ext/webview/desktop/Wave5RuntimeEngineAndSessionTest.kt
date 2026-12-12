@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostUiBridgeTestHooks
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewWorkerHostSession
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

private fun createWave5EngineRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    consoleLogs: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_CANVAS2D to true,
            WebViewCapabilities.FEATURE_SHADOW_DOM to true,
            WebViewCapabilities.FEATURE_STORAGE to true,
            WebViewCapabilities.FEATURE_WORKERS to true
        ),
        userAgentOverride = null,
        onConsoleMessage = { lvl, msg, _, _ -> consoleLogs.add("$lvl:$msg") },
        onJavaScriptError = { jsErrors.add(it) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val wave5RuntimeEngineAndSessionSuite: JestSuiteNode = jestSuite("Wave5RuntimeEngineAndSessionTest") {

    afterEach {
        WebViewHostUiBridgeTestHooks.reset()
    }

    it("covers WebViewWorkerRuntime loadUrl error paths, prevented unhandledrejection diag, CSP/SRI script errors, and async scripts", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val consoleLogs = ArrayList<String>()
        val runtime = createWave5EngineRuntime(jsErrors, consoleLogs)
        try {
            // 1. Network exception and HTTP 500 error fallback pages in loadUrl
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                when (reqUrl) {
                    "https://err5.test/throw" -> throw IllegalStateException("net-down")
                    "https://err5.test/500" -> WebResourceResult(reqUrl, 500, "Server Error", "text/html", bytes = "err".encodeToByteArray())
                    "https://err5.test/async-ok.js" -> WebResourceResult(reqUrl, 200, "OK", "application/javascript", bytes = "window.__asyncRan = true;".encodeToByteArray())
                    "https://err5.test/sri-bad.js" -> WebResourceResult(reqUrl, 200, "OK", "application/javascript", bytes = "window.__sriBad = true;".encodeToByteArray())
                    "https://err5.test/404.js" -> WebResourceResult(reqUrl, 404, "Not Found", "text/plain")
                    else -> WebResourceResult(reqUrl, 200, "OK", "text/html", bytes = "<html><title>OK</title><body>ok</body></html>".encodeToByteArray())
                }
            }
            runtime.loadUrl("https://err5.test/throw")
            expect(runtime.currentTitle == "Page Load Error" || runtime.evaluateJavaScript("document.title").second == "Page Load Error").toBe(true)

            runtime.loadUrl("https://err5.test/500")
            expect(runtime.evaluateJavaScript("document.title").second).toEqual("Page Load Error")

            // 2. Prevented unhandledrejection diagnostic, CSP, SRI failure, 404 external script, async external script
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                    <meta http-equiv="Content-Security-Policy" content="script-src 'self' 'unsafe-inline'">
                    <script async src="async-ok.js"></script>
                    <script src="sri-bad.js" integrity="sha256-AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="></script>
                    <script src="404.js"></script>
                    <script src="https://evil.invalid/blocked.js"></script>
                    <script type="text/plain">ignored()</script>
                </head>
                <body>
                    <script>
                        window.addEventListener('unhandledrejection', function(e) {
                            e.preventDefault();
                        });
                        Promise.reject(new Error('prevented-rej'));
                    </script>
                </body>
                </html>
                """.trimIndent(),
                "https://err5.test/page.html"
            )
            runtime.stepPeriodicTick(16f)
            expect(runtime.evaluateJavaScript("Boolean(window.__asyncRan) + '|' + Boolean(window.__sriBad)").second)
                .toEqual("true|false")
            expect(consoleLogs.any { it.contains("RejectionDiag") }).toBe(true)
            expect(consoleLogs.any { it.contains("Subresource Integrity") }).toBe(true)
        } finally {
            runtime.dispose()
        }
    }

    it("covers WebAlienDocumentEngine text wrapping with break-word, pre whitespace, form/iframe painting, and rounded control painting", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave5EngineRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                    <style>
                        .wrap { width: 60px; word-break: break-all; font-size: 14px; line-height: 18px; }
                        .prebox { width: 90px; white-space: pre; }
                        .rounded { border-radius: 6px; padding: 4px; }
                        .styled { appearance: none; border: 2px solid #222; background: #eee; }
                    </style>
                </head>
                <body style="margin:0;">
                    <div class="wrap">Supercalifragilisticexpialidocious word1 word2</div>
                    <pre class="prebox">lineA
lineB
lineC</pre>
                    <input class="rounded" type="text" value="hello" placeholder="p">
                    <input type="checkbox" checked>
                    <textarea class="rounded" placeholder="notes"></textarea>
                    <select class="rounded"><option selected>Opt1</option><option>Opt2</option></select>
                    <button class="rounded">Go</button>
                    <button class="styled">Flat</button>
                    <iframe width="120" height="80" srcdoc="<html><body style='background:#0ea5e9;'>sub</body></html>"></iframe>
                </body>
                </html>
                """.trimIndent(),
                "https://engine5.test/"
            )
            val tiles = runtime.engine.renderAndConsumeDirtyTiles(fullFrame = true)
            expect(tiles.isNotEmpty()).toBe(true)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers WebViewWorkerHostSession smart resize coalescing, event-driven title/favicon/loading updates, and plugin event emission", timeoutMs = 15_000L) {
        DesktopWebViewTestHarness.installProvider()
        val session = WebViewWorkerHostSession(
            WebViewConfig(enableJavaScript = true, enableDevTools = false),
            initialWidth = 320,
            initialHeight = 240
        )
        try {
            session.ensureStartedSmart()
            val uiQueue = Channel<() -> Unit>(Channel.UNLIMITED)
            WebViewHostUiBridgeTestHooks.uiLoopActiveOverride.store(true)
            WebViewHostUiBridgeTestHooks.onUiThreadOverride.store(false)
            WebViewHostUiBridgeTestHooks.postToUiOverride.store { block -> uiQueue.trySend(block) }

            val titles = ArrayList<String>()
            val favicons = ArrayList<String?>()
            var redraws = 0
            session.onTitleChanged = { titles.add(it) }
            session.onFaviconChanged = { favicons.add(it) }
            session.onViewportRedraw = { redraws++ }

            session.loadHtml("<html><head><title>InitTitle</title></head><body>Hi</body></html>", "https://sess5.test/p1")
            // Coalesced resizeSmart + same-size no-op resize
            session.resize(320, 240)
            session.resizeSmart(400, 300)
            session.resizeSmart(420, 310)
            session.setColorScheme(true)
            session.setColorScheme(true) // no-op repeat
            session.evaluateJavascriptSmart("document.title = 'DynamicTitle';")
            val emitted = session.emitWorkerPluginEvent("genericui.test.nonexistent", "ping", BinaryValue.ofString("ok"))
            expect(emitted).toBe(true)

            var done = false
            session.evaluateJavascriptSmart("'ok'") { done = (it == "ok") }
            runBlocking {
                withTimeout(15_000L) {
                    while (!done || redraws == 0) {
                        uiQueue.receive().invoke()
                    }
                    while (true) {
                        val rem = uiQueue.tryReceive().getOrNull() ?: break
                        rem()
                    }
                }
            }
            expect(titles.contains("DynamicTitle") || session.getCurrentTitle() == "DynamicTitle").toBe(true)
            expect(redraws > 0).toBe(true)
        } finally {
            WebViewHostUiBridgeTestHooks.reset()
            session.dispose()
        }
    }
}
