@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.swing

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.WebViewContextMenuTarget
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
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

@JestSuite
val wave10WorkerRuntimeHostAndDaemonSuite: JestSuiteNode = jestSuite("Wave10WorkerRuntimeHostAndDaemonTest") {

    afterEach {
        WebViewHostUiBridgeTestHooks.reset()
    }

    it("covers WebViewWorkerRuntime loadUrl error page, script types/integrity, key/wheel/focus events, and WebAlienDocumentEngine SVG/srcset/pseudo/clipPath", timeoutMs = 20_000L) {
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
            val tinyPngBase64 = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
            val tinyPngBytes = java.util.Base64.getDecoder().decode(tinyPngBase64)
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                when {
                    reqUrl.endsWith("/fail-nav") -> WebResourceResult(reqUrl, 502, "Bad Gateway", "text/html", bytes = "bad".encodeToByteArray())
                    reqUrl.endsWith("/sri.js") -> WebResourceResult(reqUrl, 200, "OK", "application/javascript", bytes = "window.__sriRan = true;".encodeToByteArray())
                    reqUrl.endsWith("/async.js") -> WebResourceResult(reqUrl, 200, "OK", "application/javascript", bytes = "window.__asyncRan = true;".encodeToByteArray())
                    reqUrl.endsWith("/img-400.png") -> WebResourceResult(reqUrl, 200, "OK", "image/png", bytes = tinyPngBytes)
                    else -> WebResourceResult(reqUrl, 404, "Not Found", "text/plain")
                }
            }

            // 1. loadUrl HTTP 502 -> fallback error page + loadUrl malformed URL
            runtime.loadUrl("https://rt10.test/fail-nav")
            expect(runtime.currentTitle).toEqual("Page Load Error")

            // 2. loadHtml with <base>, favicon variants, <script type="application/ld+json">, nomodule, SRI fail, async/missing script, SVG shapes, img srcset, scrollable container, and input typing
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                    <base href="https://rt10.test/sub/" />
                    <link rel="apple-touch-icon" href="/apple.png" />
                    <script type="application/ld+json">{"@type":"Thing"}</script>
                    <script nomodule>window.__noModRan = true;</script>
                    <script src="/sri.js" integrity="sha256-AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="></script>
                    <script src="/async.js" async></script>
                    <script src="/missing.js" onerror="window.__missErr = true;"></script>
                    <style>
                        .pseudo::before { content: "PRE"; display: inline-block; width: 20px; height: 10px; }
                        .clipped { width: 40px; height: 40px; clip-path: polygon(0% 0%, 100% 0%, 50% 100%); }
                        #scroller { width: 100px; height: 50px; overflow: auto; }
                        #inner { width: 200px; height: 200px; }
                    </style>
                </head>
                <body>
                    <div class="pseudo clipped">Box</div>
                    <div id="scroller"><div id="inner">ScrollBody</div></div>
                    <input id="inp" type="text" value="ab" />
                    <img id="im" srcset="/img-400.png 400w, /img-800.png 800w" sizes="(max-width: 700px) 400px, 800px" />
                    <svg width="100" height="100" viewBox="0 0 100 100" style="display:block;width:100px;height:100px;">
                        <circle id="sc" cx="20" cy="20" r="10" />
                        <ellipse id="se" cx="50" cy="50" rx="15" ry="10" />
                        <rect id="sr" x="10" y="10" width="30" height="20" />
                        <line id="sl" x1="0" y1="0" x2="20" y2="20" />
                        <polygon id="sp" points="0,0 10,0 5,10" />
                    </svg>
                </body>
                </html>
                """.trimIndent(),
                "https://rt10.test/index.html"
            )
            runtime.stepPeriodicTick(16f)
            runtime.renderDirtyTiles()

            val checkRes = runtime.evaluateJavaScript(
                """
                (function() {
                    var inp = document.getElementById("inp");
                    inp.focus();
                    return JSON.stringify({
                        noMod: Boolean(window.__noModRan),
                        sriRan: Boolean(window.__sriRan),
                        missErr: Boolean(window.__missErr),
                        scRect: document.getElementById("sc").getBoundingClientRect().width,
                        seRect: document.getElementById("se").getBoundingClientRect().height,
                        srRect: document.getElementById("sr").getBoundingClientRect().width,
                        slRect: document.getElementById("sl").getBoundingClientRect().width,
                        spRect: document.getElementById("sp").getBoundingClientRect().height
                    });
                })();
                """.trimIndent()
            ).second.orEmpty()
            expect(checkRes.contains("\"noMod\":false")).toBe(true)
            expect(checkRes.contains("\"sriRan\":false")).toBe(true)
            expect(checkRes.contains("\"missErr\":true")).toBe(true)
            expect(checkRes.contains("\"scRect\":20")).toBe(true)
            expect(checkRes.contains("\"seRect\":20")).toBe(true)
            expect(checkRes.contains("\"srRect\":30")).toBe(true)

            // Key events on focused input (type 'c', Backspace, ArrowLeft, Home, End, Delete)
            runtime.handleKeyEvent("down", "c", "KeyC", 67, false, false, false, false, "c")
            runtime.handleKeyEvent("down", "ArrowLeft", "ArrowLeft", 37, false, false, false, false, "")
            runtime.handleKeyEvent("down", "Backspace", "Backspace", 8, false, false, false, false, "")
            runtime.handleKeyEvent("down", "Home", "Home", 36, false, false, false, false, "")
            runtime.handleKeyEvent("down", "Delete", "Delete", 46, false, false, false, false, "")
            runtime.handleKeyEvent("down", "End", "End", 35, false, false, false, false, "")
            val (_, typedVal) = runtime.evaluateJavaScript("document.getElementById('inp').value")
            expect(typedVal).toEqual("ab")

            // Focus & Wheel events
            runtime.handleFocusEvent(true)
            runtime.handleFocusEvent(false)
            runtime.handleWheelEvent(20f, 80f, 10f, 30f)

            // WebAlienDocumentEngine helpers
            expect(runtime.engine.resolveDocumentBaseUrl()).toEqual("https://rt10.test/sub/")
            expect(runtime.engine.inspectPaintPathAt(15, 15).isNotEmpty()).toBe(true)
            val imEl = runtime.engine.document.getElementById("im")!!
            runtime.engine.loadImageElementIfNeeded(imEl, allowAsync = false)
        } finally {
            runtime.dispose()
        }
    }

    it("covers WebViewWorkerHostSession smart RPCs, comm functions, resizeSmart, DevTools metrics, context menu, and input smart dispatch", timeoutMs = 30_000L) {
        DesktopWebViewTestHarness.installProvider()
        val session = WebViewWorkerHostSession(
            WebViewConfig(enableJavaScript = true, enableDevTools = true),
            initialWidth = 320,
            initialHeight = 240
        )
        try {
            session.ensureStarted()

            val uiQueue = Channel<() -> Unit>(Channel.UNLIMITED)
            WebViewHostUiBridgeTestHooks.uiLoopActiveOverride.store(true)
            WebViewHostUiBridgeTestHooks.onUiThreadOverride.store(true)
            WebViewHostUiBridgeTestHooks.postToUiOverride.store { block -> uiQueue.trySend(block) }

            val finishedUrls = ArrayList<String>()
            val webMsgs = ArrayList<String>()
            var ctxMenuTarget: WebViewContextMenuTarget? = null
            val devToolsEvents = ArrayList<String>()

            session.onPageFinished = { finishedUrls.add(it) }
            session.onWebMessageReceived = { webMsgs.add(it) }
            session.onWebViewContextMenuRequested = { ctxMenuTarget = it }
            val dtListener: (String, String) -> Unit = { m, _ -> devToolsEvents.add(m) }
            session.addDevToolsEventListener(dtListener)

            fun drainUiUntil(step: String, timeoutMs: Long = 8_000L, cond: () -> Boolean) {
                try {
                    runBlocking {
                        withTimeout(timeoutMs) {
                            while (!cond()) {
                                val fn = uiQueue.receive()
                                fn()
                            }
                            while (true) {
                                val rem = uiQueue.tryReceive().getOrNull() ?: break
                                rem()
                            }
                        }
                    }
                } catch (e: TimeoutCancellationException) {
                    throw AssertionError("drainUiUntil timed out at '$step'", e)
                }
            }

            session.loadHtmlSmart(
                """
                <!DOCTYPE html>
                <html>
                <head><title>W10Host</title></head>
                <body>
                    <a id="lnk" href="https://example.org" style="display:block;width:100px;height:40px;">Link</a>
                    <script>
                        window.genericUi.registerCommunicationFunction("pingGuest", function(p) {
                            return JSON.stringify({ echoed: p });
                        });
                        window.addEventListener("message", function(ev) {
                            window.genericUi.postMessage("reply:" + ev.data);
                        });
                    </script>
                </body>
                </html>
                """.trimIndent(),
                "https://w10-host.test/"
            )
            drainUiUntil("loadHtmlSmart") { finishedUrls.isNotEmpty() }

            var bridgeCalled = false
            session.registerCommunicationFunctionSmart("hostEcho") { payload ->
                bridgeCalled = true
                "{\"got\":$payload}"
            }

            var evalDone = false
            var evalRes: String? = null
            session.evaluateJavascriptSmart("window.genericUi.callCommunicationFunction('hostEcho', '{\"a\":1}');") {
                evalRes = it
                evalDone = true
            }
            drainUiUntil("evalSmart") { evalDone }
            expect(bridgeCalled).toBe(true)
            expect(evalRes.orEmpty().contains("got")).toBe(true)

            var commDone = false
            var commRes: String? = null
            session.callCommunicationFunctionSmart("pingGuest", "{\"v\":9}") {
                commRes = it
                commDone = true
            }
            drainUiUntil("commSmart") { commDone }
            expect(commRes.orEmpty().contains("echoed")).toBe(true)

            session.postWebMessageSmart("hello-guest")
            drainUiUntil("postWebMessage") { webMsgs.isNotEmpty() }
            expect(webMsgs.firstOrNull()?.contains("reply:hello-guest")).toBe(true)

            session.unregisterCommunicationFunctionSmart("hostEcho")
            session.resizeSmart(480, 360)
            session.dispatchPointerEventSmart("move", 25f, 20f, 0)
            session.dispatchPointerEventSmart("down", 25f, 20f, 0)
            session.dispatchWheelEventSmart(25f, 20f, 0f, 10f)
            session.dispatchKeyEventSmart("down", "a", "KeyA", 65, text = "a")
            session.dispatchContextMenuHitTestSmart(25f, 20f)
            drainUiUntil("contextMenu") { ctxMenuTarget != null }
            expect(ctxMenuTarget != null).toBe(true)

            session.setDevToolsAttached(true)
            val metricsJson = runBlocking { session.sendDevToolsCommand("Performance.getMetrics") }
            expect(metricsJson.contains("metrics")).toBe(true)
            session.removeDevToolsEventListener(dtListener)
            session.setDevToolsAttached(false)

            session.disposeSmart()
        } finally {
            WebViewHostUiBridgeTestHooks.reset()
            session.dispose()
        }
    }

    it("covers WorkerSessionDaemon command dispatch (LOAD_URL, RELOAD, GO_BACK, GO_FORWARD, STOP_LOADING, CALL_COMM_FN, POST_MESSAGE, BRIDGE_FN, RESIZE, COLOR_SCHEME, POINTER, WHEEL, FOCUS, TICK, REQUEST_FRAME, DEVTOOLS, CONTEXT_MENU, error)", timeoutMs = 25_000L) {
        IpcExtension.registerProviders()
        val channelName = "wv-w10-daemon-${System.nanoTime()}"
        val runtimeDir = WebViewWorkerLauncher.resolveRuntimeDirectory("w10-daemon")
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
                    "--webview-id=w10-daemon"
                )
            )
        }, "w10-daemon-thread").apply {
            isDaemon = true
            start()
        }

        val conn = runBlocking { withTimeout(15_000L) { connected.await() } }
        val nextId = AtomicLong(1L)
        val readyDeferred = CompletableDeferred<IpcPacket>()
        val replies = ConcurrentHashMap<Long, CompletableDeferred<IpcPacket>>()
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
                        WebViewIpcPacketTypes.EVT_BRIDGE_CALL -> {
                            conn.sendPacket(
                                IpcPacket(
                                    id = nextId.getAndIncrement(),
                                    type = WebViewIpcPacketTypes.RES_BRIDGE_CALL,
                                    replyToId = pkt.id,
                                    payload = BinaryValue.ofObject(mapOf("result" to BinaryValue.ofString("{\"ok\":true}")))
                                )
                            )
                        }
                        WebViewIpcPacketTypes.CMD_PLUGIN_REQUEST -> {
                            conn.sendPacket(
                                IpcPacket(
                                    id = nextId.getAndIncrement(),
                                    type = WebViewIpcPacketTypes.RES_PLUGIN_REQUEST,
                                    replyToId = pkt.id,
                                    payload = BinaryValue.ofObject(mapOf("result" to BinaryValue.Null))
                                )
                            )
                        }
                    }
                }
            } catch (_: Throwable) {
            }
        }, "w10-daemon-reader").apply {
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
                    WebViewIpcPacketTypes.CMD_LOAD_URL,
                    BinaryValue.ofObject(mapOf("url" to BinaryValue.ofString("data:text/html,%3Ctitle%3EP1%3C/title%3E%3Cbody%3Ep1%3C/body%3E")))
                ).type
            ).toEqual(WebViewIpcPacketTypes.RES_OK)

            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_LOAD_URL,
                    BinaryValue.ofObject(mapOf("url" to BinaryValue.ofString("data:text/html,%3Ctitle%3EP2%3C/title%3E%3Cbody%3Ep2%3Cscript%3Ewindow.genericUi.registerCommunicationFunction('gFn',function(x){return 'g:'+x;});%3C/script%3E%3C/body%3E")))
                ).type
            ).toEqual(WebViewIpcPacketTypes.RES_OK)

            expect(sendRpc(WebViewIpcPacketTypes.CMD_GO_BACK).type).toEqual(WebViewIpcPacketTypes.RES_OK)
            expect(sendRpc(WebViewIpcPacketTypes.CMD_GO_FORWARD).type).toEqual(WebViewIpcPacketTypes.RES_OK)
            expect(sendRpc(WebViewIpcPacketTypes.CMD_RELOAD).type).toEqual(WebViewIpcPacketTypes.RES_OK)
            expect(sendRpc(WebViewIpcPacketTypes.CMD_STOP_LOADING).type).toEqual(WebViewIpcPacketTypes.RES_OK)

            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_CALL_COMM_FN,
                    BinaryValue.ofObject(mapOf("name" to BinaryValue.ofString("gFn"), "payloadJson" to BinaryValue.ofString("42")))
                ).type
            ).toEqual(WebViewIpcPacketTypes.RES_OK)
            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_POST_MESSAGE,
                    BinaryValue.ofObject(mapOf("message" to BinaryValue.ofString("hi")))
                ).type
            ).toEqual(WebViewIpcPacketTypes.RES_OK)
            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_REGISTER_BRIDGE_FN,
                    BinaryValue.ofObject(mapOf("name" to BinaryValue.ofString("b1")))
                ).type
            ).toEqual(WebViewIpcPacketTypes.RES_OK)
            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_UNREGISTER_BRIDGE_FN,
                    BinaryValue.ofObject(mapOf("name" to BinaryValue.ofString("b1")))
                ).type
            ).toEqual(WebViewIpcPacketTypes.RES_OK)

            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_RESIZE,
                    BinaryValue.ofObject(mapOf("width" to BinaryValue.ofInt(400), "height" to BinaryValue.ofInt(300)))
                ).type
            ).toEqual(WebViewIpcPacketTypes.RES_OK)
            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_SET_COLOR_SCHEME,
                    BinaryValue.ofObject(mapOf("prefersDarkColorScheme" to BinaryValue.ofBoolean(true)))
                ).type
            ).toEqual(WebViewIpcPacketTypes.RES_OK)
            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_POINTER_EVENT,
                    BinaryValue.ofObject(mapOf("kind" to BinaryValue.ofString("down"), "x" to BinaryValue.ofDouble(10.0), "y" to BinaryValue.ofDouble(10.0), "button" to BinaryValue.ofInt(0)))
                ).type
            ).toEqual(WebViewIpcPacketTypes.RES_OK)
            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_WHEEL_EVENT,
                    BinaryValue.ofObject(mapOf("x" to BinaryValue.ofDouble(10.0), "y" to BinaryValue.ofDouble(10.0), "deltaX" to BinaryValue.ofDouble(0.0), "deltaY" to BinaryValue.ofDouble(15.0)))
                ).type
            ).toEqual(WebViewIpcPacketTypes.RES_OK)
            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_FOCUS_EVENT,
                    BinaryValue.ofObject(mapOf("focused" to BinaryValue.ofBoolean(true)))
                ).type
            ).toEqual(WebViewIpcPacketTypes.RES_OK)
            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_TICK,
                    BinaryValue.ofObject(mapOf("deltaMs" to BinaryValue.ofDouble(16.0)))
                ).type
            ).toEqual(WebViewIpcPacketTypes.RES_OK)
            expect(sendRpc(WebViewIpcPacketTypes.CMD_REQUEST_FRAME).type).toEqual(WebViewIpcPacketTypes.RES_OK)
            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_DEVTOOLS_ATTACH,
                    BinaryValue.ofObject(mapOf("attached" to BinaryValue.ofBoolean(true)))
                ).type
            ).toEqual(WebViewIpcPacketTypes.RES_OK)
            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_DEVTOOLS_COMMAND,
                    BinaryValue.ofObject(mapOf("method" to BinaryValue.ofString("DOM.getDocument"), "paramsJson" to BinaryValue.ofString("{}")))
                ).type
            ).toEqual(WebViewIpcPacketTypes.RES_OK)
            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_CONTEXT_MENU_HIT_TEST,
                    BinaryValue.ofObject(mapOf("x" to BinaryValue.ofDouble(10.0), "y" to BinaryValue.ofDouble(10.0)))
                ).type
            ).toEqual(WebViewIpcPacketTypes.RES_OK)

            expect(sendRpc("unknown.command.w10").type).toEqual(WebViewIpcPacketTypes.RES_ERROR)
            expect(sendRpc(WebViewIpcPacketTypes.CMD_SHUTDOWN).type).toEqual(WebViewIpcPacketTypes.RES_OK)
        } finally {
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
