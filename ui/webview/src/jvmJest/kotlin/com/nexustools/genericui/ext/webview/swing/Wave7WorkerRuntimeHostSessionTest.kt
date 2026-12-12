@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.swing

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.DesktopWebViewTestHarness
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostUiBridgeTestHooks
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewWorkerHostSession
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

@JestSuite
val wave7WorkerRuntimeHostSessionSuite: JestSuiteNode = jestSuite("Wave7WorkerRuntimeHostSessionTest") {

    afterEach {
        WebViewHostUiBridgeTestHooks.reset()
    }

    it("covers WebViewWorkerRuntime importmap errors, CSP-blocked module, throwing module script error event, and multi-frame JS stack formatting", timeoutMs = 15_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val jsErrors = ArrayList<String>()
        val consoleMsgs = ArrayList<String>()
        val runtime = WebViewWorkerRuntime(
            initialWidth = 640,
            initialHeight = 480,
            enableJavaScript = true,
            allowFileAccess = false,
            capabilities = WebViewResolvedCapabilities.withOverrides(
                WebViewCapabilities.FEATURE_CANVAS2D to true
            ),
            userAgentOverride = null,
            onConsoleMessage = { lvl, msg, _, _ -> consoleMsgs.add("$lvl:$msg") },
            onJavaScriptError = { jsErrors.add(it) },
            onPageFinished = { _, _, _ -> },
            onWebMessageToHost = {},
            onHostBridgeCall = { _, _ -> "{}" },
            njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
        )
        try {
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                if (reqUrl.endsWith("/throw-mod.js")) {
                    WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "application/javascript",
                        bytes = "throw new Error('mod-boom');".encodeToByteArray()
                    )
                } else {
                    WebResourceResult(reqUrl, 404, "Not Found", "text/plain")
                }
            }

            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                    <meta http-equiv="Content-Security-Policy" content="script-src 'self' https://w7-rt.test 'nonce-w7ok'">
                    <script nonce="w7ok">window.__winModErr = ''; window.addEventListener('error', function(e) { window.__winModErr = e.message || ''; });</script>
                    <script type="importmap">{ invalid-json }</script>
                    <script type="module">window.__inlineModBlocked = true;</script>
                    <script type="module" src="/throw-mod.js" onerror="window.__modErrEvt = true;"></script>
                </head>
                <body></body>
                </html>
                """.trimIndent(),
                "https://w7-rt.test/index.html"
            )
            runtime.stepPeriodicTick(16f)

            expect(runtime.evaluateJavaScript("Boolean(window.__inlineModBlocked)").second).toEqual("false")
            expect(runtime.evaluateJavaScript("Boolean(window.__modErrEvt)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__winModErr").second.orEmpty().contains("mod-boom")).toBe(true)
            expect(consoleMsgs.any { it.contains("Invalid importmap script") }).toBe(true)
            expect(consoleMsgs.any { it.contains("Blocked inline module script") }).toBe(true)

            // Multi-frame JS stack trace formatting in formatJsThrowable
            var stackErr = ""
            try {
                runtime.evaluateJavaScript(
                    """
                    function levelOne() { return levelTwo(); }
                    function levelTwo() { throw new TypeError('deep-stack-fail'); }
                    levelOne();
                    """.trimIndent()
                )
            } catch (e: IllegalStateException) {
                stackErr = e.message.orEmpty()
            }
            expect(stackErr.contains("deep-stack-fail")).toBe(true)
        } finally {
            runtime.dispose()
        }
    }

    it("covers WebViewWorkerHostSession setColorScheme, loadUrl replay on crash recovery, evaluateJavascriptSmart async path, and sendRequest auto-recovery", timeoutMs = 30_000L) {
        DesktopWebViewTestHarness.installProvider()
        val session = WebViewWorkerHostSession(
            WebViewConfig(enableJavaScript = true, enableDevTools = true),
            initialWidth = 320,
            initialHeight = 240
        )
        try {
            session.ensureStartedSmart()
            val uiQueue = Channel<() -> Unit>(Channel.UNLIMITED)
            WebViewHostUiBridgeTestHooks.uiLoopActiveOverride.store(true)
            WebViewHostUiBridgeTestHooks.onUiThreadOverride.store(true)
            WebViewHostUiBridgeTestHooks.postToUiOverride.store { block -> uiQueue.trySend(block) }

            val jsErrs = ArrayList<String>()
            val finishedUrls = ArrayList<String>()
            val redraws = ArrayList<Unit>()
            session.onJavaScriptError = { jsErrs.add(it) }
            session.onPageFinished = { finishedUrls.add(it) }
            session.onViewportRedraw = { redraws.add(Unit) }

            // 1. Synchronous loadUrl with data: URL (sets lastLoadedWasHtml = false)
            session.loadUrl("data:text/html,%3Ctitle%3EW7Url%3C/title%3E%3Cbody%3Eok%3C/body%3E")
            expect(session.getCurrentTitle()).toEqual("W7Url")

            // 2. setColorScheme + setColorSchemeSmart
            session.setColorScheme(true)
            session.setColorScheme(false)
            session.setColorSchemeSmart(true)

            // 3. evaluateJavascriptSmart on UI thread (dispatches async background RPC + UI callback)
            var smartVal: String? = null
            var smartDone = false
            session.evaluateJavascriptSmart("10 + 32") { res ->
                smartVal = res
                smartDone = true
            }
            var smartErrDone = false
            session.evaluateJavascriptSmart("throw new Error('smart-boom');") { res ->
                expect(res).toBeNull()
                smartErrDone = true
            }

            runBlocking {
                withTimeout(10_000L) {
                    while (!smartDone || !smartErrDone) {
                        val fn = uiQueue.receive()
                        fn()
                    }
                    while (true) {
                        val rem = uiQueue.tryReceive().getOrNull() ?: break
                        rem()
                    }
                }
            }
            expect(smartVal).toEqual("42")
            expect(jsErrs.any { it.contains("smart-boom") }).toBe(true)

            // 4. Kill worker process and trigger sendRequest auto-recovery directly (replaying URL via CMD_LOAD_URL!)
            val killedPid = session.terminateWorkerProcessForCrashRecovery()
            expect(killedPid != null).toBe(true)
            runBlocking {
                withTimeout(15_000L) {
                    while (!session.waitForRestartRecovery(expectedRestartCount = 1, timeoutMs = 200)) {
                        while (true) {
                            val rem = uiQueue.tryReceive().getOrNull() ?: break
                            rem()
                        }
                    }
                }
            }
            var recoveredTitle = ""
            session.evaluateJavascript("document.title") { recoveredTitle = it ?: "" }
            expect(recoveredTitle).toEqual("W7Url")

            // 5. Also verify direct sendRequest recovery without pre-waiting
            val killedPid2 = session.terminateWorkerProcessForCrashRecovery()
            expect(killedPid2 != null).toBe(true)
            var evalAfterKill = ""
            session.evaluateJavascript("1 + 1") { evalAfterKill = it ?: "" }
            expect(evalAfterKill).toEqual("2")
            expect(session.pingWorker()).toBe(true)
            expect(session.workerRestartCount >= 2).toBe(true)
            expect(redraws.isNotEmpty()).toBe(true)
        } finally {
            WebViewHostUiBridgeTestHooks.reset()
            session.dispose()
        }
    }
}
