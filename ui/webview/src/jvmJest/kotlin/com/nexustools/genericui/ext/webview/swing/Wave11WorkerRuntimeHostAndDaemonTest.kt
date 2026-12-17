@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.swing

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.DesktopWebViewTestHarness
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostUiBridgeTestHooks
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewIpcPacketTypes
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewWorkerHostSession
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewWorkerLauncher
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.process.WebViewWorkerMain
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.ipc.IpcConfig
import com.nexustools.knode.ipc.IpcConnection
import com.nexustools.knode.ipc.IpcExtension
import com.nexustools.knode.ipc.IpcPacket
import com.nexustools.knode.ipc.IpcServer
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

@JestSuite
val wave11WorkerRuntimeHostAndDaemonSuite: JestSuiteNode = jestSuite("Wave11WorkerRuntimeHostAndDaemonTest") {

    afterEach {
        WebViewHostUiBridgeTestHooks.reset()
    }

    it("covers WebViewWorkerRuntime pageScriptBudgetMs defer/async deferral, module error, script onload error, and multi-frame JS stack formatting", timeoutMs = 20_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val jsErrors = ArrayList<String>()
        val consoleMsgs = ArrayList<String>()

        // 1. Module error, onload handler error, and multi-frame JS error formatting
        val rtErrors = WebViewWorkerRuntime(
            initialWidth = 640,
            initialHeight = 480,
            enableJavaScript = true,
            allowFileAccess = false,
            capabilities = WebViewResolvedCapabilities(),
            userAgentOverride = null,
            onConsoleMessage = { lvl, msg, _, _ -> consoleMsgs.add("$lvl:$msg") },
            onJavaScriptError = { jsErrors.add(it) },
            onPageFinished = { _, _, _ -> },
            onWebMessageToHost = {},
            onHostBridgeCall = { _, _ -> "{}" },
            njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
        )
        try {
            rtErrors.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                when {
                    reqUrl.endsWith("/ok.js") -> WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "application/javascript",
                        bytes = "window.__okLoaded = true;".encodeToByteArray()
                    )
                    else -> WebResourceResult(reqUrl, 404, "Not Found", "text/plain")
                }
            }
            rtErrors.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                    <script>
                        window.__w11ModErr = "";
                        window.addEventListener("error", function(ev) { window.__w11ModErr = ev.message || ""; });
                    </script>
                    <script type="module">throw new Error("w11ModuleBoom");</script>
                    <script src="/ok.js" onload="throw new Error('w11OnloadBoom');"></script>
                </head>
                <body>
                    <script>
                        function levelA() { return levelB(); }
                        function levelB() { throw new Error("w11StackErr"); }
                        try {
                            // also let uncaught stack bubble outside try
                        } catch (e) {}
                    </script>
                </body>
                </html>
                """.trimIndent(),
                "https://w11-rt.test/index.html"
            )
            var caughtEvalMsg: String? = null
            try {
                rtErrors.evaluateJavaScript("levelA();")
            } catch (e: IllegalStateException) {
                caughtEvalMsg = e.message
            }
            expect(rtErrors.evaluateJavaScript("window.__w11ModErr").second.orEmpty().contains("w11ModuleBoom")).toBe(true)
            expect(jsErrors.any { it.contains("w11OnloadBoom") }).toBe(true)
            expect(caughtEvalMsg.orEmpty().contains("w11StackErr")).toBe(true)
        } finally {
            rtErrors.dispose()
        }

        // 2. Tight pageScriptBudgetMs = 1ms triggers scheduledScripts & asyncScripts deferral
        val budgetConsole = ArrayList<String>()
        val rtBudget = WebViewWorkerRuntime(
            initialWidth = 320,
            initialHeight = 240,
            enableJavaScript = true,
            allowFileAccess = false,
            capabilities = WebViewResolvedCapabilities(),
            userAgentOverride = null,
            onConsoleMessage = { lvl, msg, _, _ -> budgetConsole.add("$lvl:$msg") },
            onJavaScriptError = {},
            onPageFinished = { _, _, _ -> },
            onWebMessageToHost = {},
            onHostBridgeCall = { _, _ -> "{}" },
            njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
            pageScriptBudgetMs = 1L
        )
        try {
            rtBudget.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                if (reqUrl.endsWith("/async.js")) {
                    WebResourceResult(reqUrl, 200, "OK", "application/javascript", bytes = "window.__a = 1;".encodeToByteArray())
                } else {
                    WebResourceResult(reqUrl, 404, "Not Found", "text/plain")
                }
            }
            rtBudget.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                    <script>
                        var t0 = Date.now();
                        while (Date.now() - t0 < 15) {}
                    </script>
                    <script type="module">window.__modBudget = 1;</script>
                    <script defer>window.__defRan = true;</script>
                    <script src="/async.js" async></script>
                </head>
                <body>budget</body>
                </html>
                """.trimIndent(),
                "https://w11-budget.test/index.html"
            )
            expect(budgetConsole.any { it.contains("Page script budget") }).toBe(true)
        } finally {
            rtBudget.dispose()
        }
    }

    it("covers WebViewWorkerHostSession synchronous non-UI-loop RPCs, unsolicited async page/favicon/loading events, and smart fallback paths", timeoutMs = 25_000L) {
        DesktopWebViewTestHarness.installProvider()
        WebViewHostUiBridgeTestHooks.uiLoopActiveOverride.store(false)
        val session = WebViewWorkerHostSession(
            WebViewConfig(enableJavaScript = true, enableDevTools = true),
            initialWidth = 320,
            initialHeight = 240
        )
        try {
            session.ensureStarted()
            expect(session.pingWorker()).toBe(true)

            val finishedUrls = CopyOnWriteArrayList<String>()
            val favicons = CopyOnWriteArrayList<String>()
            val titles = CopyOnWriteArrayList<String>()
            val jsErrs = CopyOnWriteArrayList<String>()

            session.onPageFinished = { finishedUrls.add(it) }
            session.onFaviconChanged = { it?.let { fav -> favicons.add(fav) } }
            session.onTitleChanged = { titles.add(it) }
            session.onJavaScriptError = { jsErrs.add(it) }

            // Synchronous loadUrl / loadUrl (history push) / goBack / goForward / reload / loadHtml / resizeSmart fallback / setColorScheme / contextMenu
            session.loadUrl("data:text/html,%3Ctitle%3EW11One%3C/title%3E%3Cbody%3Eone%3C/body%3E")
            val pageTwoHtml = """
                <!DOCTYPE html>
                <html>
                <head><title>W11Two</title></head>
                <body>
                    <a id="lk" href="https://w11-target.test/" style="display:block;width:80px;height:30px;">Go</a>
                    <script>
                        window.genericUi.registerCommunicationFunction("w11Echo", function(v) { return "e:" + v; });
                    </script>
                </body>
                </html>
            """.trimIndent()
            val encodedTwo = java.net.URLEncoder.encode(pageTwoHtml, "UTF-8").replace("+", "%20")
            session.loadUrl("data:text/html,$encodedTwo")
            expect(session.getCurrentTitle()).toEqual("W11Two")
            expect(session.canGoBack()).toBe(true)

            session.goBackSmart()
            expect(session.canGoForward()).toBe(true)
            session.goForwardSmart()
            session.reloadSmart()
            session.stopLoadingSmart()

            session.loadHtml(pageTwoHtml, "https://w11-host.test/two.html")
            expect(session.getCurrentTitle()).toEqual("W11Two")

            session.resizeSmart(400, 300)
            session.setColorSchemeSmart(true)
            session.setColorSchemeSmart(false)

            var commOut: String? = null
            session.callCommunicationFunction("w11Echo", "\"hi\"") { commOut = it }
            expect(commOut).toEqual("e:\"hi\"")

            var evalErrOut: String? = "sentinel"
            session.evaluateJavascript("throw new Error('syncEvalFail');") { evalErrOut = it }
            expect(evalErrOut == null).toBe(true)
            expect(jsErrs.isNotEmpty()).toBe(true)

            // Trigger unsolicited async navigation + favicon change inside setTimeout -> tickAnimation -> shouldMarshalCallbacksToUi() == false branch
            session.evaluateJavascript(
                """
                setTimeout(function() {
                    window.location.href = "data:text/html,%3Chead%3E%3Ctitle%3EW11Async%3C/title%3E%3Clink%20rel%3D%22icon%22%20href%3D%22https://w11.test/fav.png%22%3E%3C/head%3E%3Cbody%3Easync%3C/body%3E";
                }, 0);
                "scheduled";
                """.trimIndent()
            )
            for (i in 0 until 20) {
                session.tickAnimation(16f)
                runBlocking { delay(20L) }
                if (finishedUrls.any { it.contains("W11Async") }) break
            }
            expect(finishedUrls.isNotEmpty()).toBe(true)

            val ctx = session.requestContextMenuHitTest(10f, 10f)
            expect(ctx != null).toBe(true)
        } finally {
            WebViewHostUiBridgeTestHooks.reset()
            session.dispose()
        }
    }

    it("covers WorkerSessionDaemon executeActionWithOptionalNav navigation, DevTools overlay inspect/console events, and unsolicited EVT_PAGE_FINISHED", timeoutMs = 25_000L) {
        IpcExtension.registerProviders()
        val channelName = "wv-w11-daemon-${System.nanoTime()}"
        val runtimeDir = WebViewWorkerLauncher.resolveRuntimeDirectory("w11-daemon")
        val connected = CompletableDeferred<IpcConnection>()
        val server = IpcServer()
        val started = server.start(
            channelName = channelName,
            runtimeDir = runtimeDir,
            config = IpcConfig(connectTimeoutMs = 15_000, maxPacketBytes = 32 * 1024 * 1024, pipeBufferSizeBytes = 65_536)
        ) { conn ->
            if (!connected.complete(conn)) conn.close()
        }
        expect(started).toBe(true)
        val addr = server.address!!

        val workerThread = Thread({
            WebViewWorkerMain.main(
                arrayOf(
                    "--ipc-kind=${addr.transportKind}",
                    "--ipc-endpoint=${addr.endpointAddress}",
                    "--webview-id=w11-daemon"
                )
            )
        }, "w11-daemon-thread").apply {
            isDaemon = true
            start()
        }

        val conn = runBlocking { withTimeout(15_000L) { connected.await() } }
        val nextId = AtomicLong(1L)
        val readyDeferred = CompletableDeferred<IpcPacket>()
        val replies = ConcurrentHashMap<Long, CompletableDeferred<IpcPacket>>()
        val eventsSeen = CopyOnWriteArrayList<IpcPacket>()
        val stopReader = AtomicBoolean(false)

        val readerThread = Thread({
            try {
                while (!stopReader.get() && !conn.isClosed) {
                    val pkt = runBlocking { conn.receivePacket(timeoutMs = 100) } ?: continue
                    when (pkt.type) {
                        WebViewIpcPacketTypes.EVT_READY -> readyDeferred.complete(pkt)
                        WebViewIpcPacketTypes.RES_OK, WebViewIpcPacketTypes.RES_ERROR -> {
                            pkt.replyToId?.let { rid -> replies.remove(rid)?.complete(pkt) }
                        }
                        else -> eventsSeen.add(pkt)
                    }
                }
            } catch (_: Throwable) {
            }
        }, "w11-daemon-reader").apply {
            isDaemon = true
            start()
        }

        fun sendRpc(type: String, payload: BinaryValue = BinaryValue.Null): IpcPacket {
            val id = nextId.getAndIncrement()
            val def = CompletableDeferred<IpcPacket>()
            replies[id] = def
            expect(conn.sendPacket(IpcPacket(id = id, type = type, payload = payload))).toBe(true)
            return runBlocking { withTimeout(15_000L) { def.await() } }
        }

        var shutdownSent = false
        try {
            runBlocking { withTimeout(15_000L) { readyDeferred.await() } }
            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_INIT,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "width" to BinaryValue.ofInt(320),
                            "height" to BinaryValue.ofInt(240),
                            "enableJavaScript" to BinaryValue.ofBoolean(true),
                            "allowFileAccess" to BinaryValue.ofBoolean(false),
                            "capabilities" to WebViewResolvedCapabilities().toBinaryValue()
                        )
                    )
                ).type
            ).toEqual(WebViewIpcPacketTypes.RES_OK)

            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_LOAD_HTML,
                    BinaryValue.ofObject(
                        mapOf(
                            "html" to BinaryValue.ofString(
                                """
                                <!DOCTYPE html>
                                <html>
                                <head><title>Daemon11</title></head>
                                <body>
                                    <div id="box" style="width:100px;height:100px;">Box</div>
                                    <script>
                                        window.addEventListener("message", function(ev) {
                                            if (ev.data === "nav") {
                                                window.location.href = "data:text/html,%3Ctitle%3EMsgNav%3C/title%3E%3Cbody%3Eok%3C/body%3E";
                                            }
                                        });
                                    </script>
                                </body>
                                </html>
                                """.trimIndent()
                            ),
                            "baseUrl" to BinaryValue.ofString("https://d11.test/")
                        )
                    )
                ).type
            ).toEqual(WebViewIpcPacketTypes.RES_OK)

            // Attach DevTools, enable Runtime & Overlay inspect mode, emit console event + inspect node via pointer down
            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_DEVTOOLS_ATTACH,
                    BinaryValue.ofObject(mapOf("attached" to BinaryValue.ofBoolean(true)))
                ).type
            ).toEqual(WebViewIpcPacketTypes.RES_OK)
            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_DEVTOOLS_COMMAND,
                    BinaryValue.ofObject(mapOf("method" to BinaryValue.ofString("Runtime.enable"), "paramsJson" to BinaryValue.ofString("{}")))
                ).type
            ).toEqual(WebViewIpcPacketTypes.RES_OK)
            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_DEVTOOLS_COMMAND,
                    BinaryValue.ofObject(
                        mapOf(
                            "method" to BinaryValue.ofString("Overlay.setInspectMode"),
                            "paramsJson" to BinaryValue.ofString("{\"mode\":\"searchForNode\"}")
                        )
                    )
                ).type
            ).toEqual(WebViewIpcPacketTypes.RES_OK)

            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_EVALUATE_JS,
                    BinaryValue.ofObject(mapOf("script" to BinaryValue.ofString("console.log('dt-hello');")))
                ).type
            ).toEqual(WebViewIpcPacketTypes.RES_OK)

            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_POINTER_EVENT,
                    BinaryValue.ofObject(
                        mapOf(
                            "kind" to BinaryValue.ofString("down"),
                            "x" to BinaryValue.ofDouble(20.0),
                            "y" to BinaryValue.ofDouble(20.0),
                            "button" to BinaryValue.ofInt(0)
                        )
                    )
                ).type
            ).toEqual(WebViewIpcPacketTypes.RES_OK)

            // Trigger navigation inside executeActionWithOptionalNav via CMD_POST_MESSAGE
            val postNavReply = sendRpc(
                WebViewIpcPacketTypes.CMD_POST_MESSAGE,
                BinaryValue.ofObject(mapOf("message" to BinaryValue.ofString("nav")))
            )
            expect(postNavReply.type).toEqual(WebViewIpcPacketTypes.RES_OK)
            expect(postNavReply.payload["pageFinished"]?.asBoolean(false)).toBe(true)

            // Verify DevTools events were emitted
            expect(eventsSeen.any { it.type == WebViewIpcPacketTypes.EVT_DEVTOOLS_EVENT }).toBe(true)

            expect(sendRpc(WebViewIpcPacketTypes.CMD_SHUTDOWN).type).toEqual(WebViewIpcPacketTypes.RES_OK)
            shutdownSent = true
        } finally {
            if (!shutdownSent && !conn.isClosed) {
                runCleanup("CMD_SHUTDOWN") {
                    conn.sendPacket(IpcPacket(id = nextId.getAndIncrement(), type = WebViewIpcPacketTypes.CMD_SHUTDOWN))
                }
            }
            stopReader.set(true)
            runCleanup("conn.close") { conn.close() }
            runCleanup("server.close") { server.close() }
            workerThread.join(3_000L)
            readerThread.join(1_000L)
        }
    }
}

private inline fun runCleanup(label: String, block: () -> Unit) {
    try {
        block()
    } catch (t: Exception) {
        if (t is kotlinx.coroutines.CancellationException) throw t
        println("Cleanup warning ($label): ${t.message}")
    }
}
