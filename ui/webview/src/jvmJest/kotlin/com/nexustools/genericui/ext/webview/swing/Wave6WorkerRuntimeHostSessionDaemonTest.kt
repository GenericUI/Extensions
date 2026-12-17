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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

@JestSuite
val wave6WorkerRuntimeHostSessionDaemonSuite: JestSuiteNode = jestSuite("Wave6WorkerRuntimeHostSessionDaemonTest") {

    afterEach {
        WebViewHostUiBridgeTestHooks.reset()
    }

    it("covers WebViewWorkerRuntime fullscreen/pointerLock callbacks, offscreen canvas drawImage, WAAPI handlers, script onload error, and thrown error formatting", timeoutMs = 15_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val jsErrors = ArrayList<String>()
        val hostPluginCalls = ArrayList<String>()
        val runtime = WebViewWorkerRuntime(
            initialWidth = 640,
            initialHeight = 480,
            enableJavaScript = true,
            allowFileAccess = false,
            capabilities = WebViewResolvedCapabilities.withOverrides(
                WebViewCapabilities.FEATURE_CANVAS2D to true
            ),
            userAgentOverride = null,
            onConsoleMessage = { _, _, _, _ -> },
            onJavaScriptError = { jsErrors.add(it) },
            onPageFinished = { _, _, _ -> },
            onWebMessageToHost = {},
            onHostBridgeCall = { _, _ -> "{}" },
            onHostPluginRequest = { pluginId, command, _ ->
                hostPluginCalls.add("$pluginId.$command")
                BinaryValue.Null
            },
            njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
        )
        try {
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                if (reqUrl.endsWith("/ok.js")) {
                    WebResourceResult(reqUrl, 200, "OK", "application/javascript", bytes = "window.__okLoaded = true;".encodeToByteArray())
                } else {
                    WebResourceResult(reqUrl, 404, "Not Found", "text/plain")
                }
            }
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                    <script src="ok.js" onload="throw new Error('onload-err');"></script>
                </head>
                <body>
                    <canvas id="c" width="32" height="32"></canvas>
                    <canvas id="cSrc" width="16" height="16"></canvas>
                    <div id="anim">anim</div>
                </body>
                </html>
                """.trimIndent(),
                "https://w6-rt.test/index.html"
            )
            val (_, out) = runtime.evaluateJavaScript(
                """
                (function() {
                    var c = document.getElementById('c');
                    var ctx = c.getContext('2d');
                    var cSrc = document.getElementById('cSrc');
                    var off = cSrc.transferControlToOffscreen();
                    var offCtx = off.getContext('2d');
                    offCtx.fillStyle = '#00ff00';
                    offCtx.fillRect(0, 0, 16, 16);
                    ctx.drawImage(off, 0, 0);

                    var animEl = document.getElementById('anim');
                    var anim = animEl.animate([{ opacity: 0 }, { opacity: 1 }], 100);
                    var docAnims = document.getAnimations().length;
                    var elAnims = animEl.getAnimations().length;

                    // Trigger fullscreen & pointerLock callbacks
                    document.documentElement.requestFullscreen();
                    document.exitFullscreen();
                    c.requestPointerLock();
                    document.exitPointerLock();

                    return [
                        Boolean(window.__okLoaded),
                        docAnims >= 1,
                        elAnims >= 1,
                        typeof anim.cancel === 'function'
                    ].join('|');
                })()
                """.trimIndent()
            )
            expect(out).toEqual("true|true|true|true")

            // Trigger formatJsThrowable with JSError.Thrown object having name + message
            var thrownMsg = ""
            try {
                runtime.evaluateJavaScript("(function badFrame() { throw new RangeError('boom-range'); })()")
            } catch (e: IllegalStateException) {
                thrownMsg = e.message.orEmpty()
            }
            expect(thrownMsg.contains("RangeError: boom-range")).toBe(true)
            expect(jsErrors.any { it.contains("onload-err") }).toBe(true)
            expect(hostPluginCalls.any { it.contains("setFullscreen") }).toBe(true)
            expect(hostPluginCalls.any { it.contains("setPointerLock") }).toBe(true)
        } finally {
            runtime.dispose()
        }
    }

    it("covers WebViewWorkerHostSession smart key/focus/pointer/wheel/contextMenu, Performance.getMetrics GPU telemetry, history nav, and crash auto-recovery", timeoutMs = 30_000L) {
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
            WebViewHostUiBridgeTestHooks.onUiThreadOverride.store(false)
            WebViewHostUiBridgeTestHooks.postToUiOverride.store { block -> uiQueue.trySend(block) }

            val contextTargets = ArrayList<WebViewContextMenuTarget>()
            val favicons = ArrayList<String?>()
            var loadingEvents = 0
            session.onWebViewContextMenuRequested = { contextTargets.add(it) }
            session.onFaviconChanged = { favicons.add(it) }
            session.onLoadingChanged = { loadingEvents++ }

            session.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                    <title>HostSess6</title>
                    <link rel="icon" href="/fav6.png">
                </head>
                <body>
                    <a id="lnk" href="https://w6-sess.test/dest">go</a>
                    <input id="inp" type="text" value="ab">
                </body>
                </html>
                """.trimIndent(),
                "https://w6-sess.test/page1.html"
            )
            session.evaluateJavascript("history.pushState({ p: 2 }, '', 'https://w6-sess.test/page2.html');")
            expect(session.canGoBack()).toBe(true)
            session.goBackAsync()
            session.goForwardAsync()
            session.reloadAsync()

            session.dispatchPointerEventSmart("down", 10f, 10f, 0)
            session.dispatchWheelEventSmart(10f, 10f, 0f, -20f)
            session.dispatchKeyEventSmart("down", "a", "KeyA", 65, shift = false, ctrl = false, alt = false, meta = false, text = "a")
            session.dispatchFocusEventSmart(true)
            session.dispatchContextMenuHitTestSmart(12f, 12f)
            session.setDevToolsAttached(true)

            val metricsJson = runBlocking { session.sendDevToolsCommand("Performance.getMetrics", "{}") }
            expect(metricsJson.contains("WorkerCrashCount")).toBe(true)
            expect(metricsJson.contains("GpuActive")).toBe(true)

            val syncTarget = session.requestContextMenuHitTest(12f, 12f)
            expect(syncTarget != null).toBe(true)

            // Drain queued UI callbacks
            runBlocking {
                withTimeout(10_000L) {
                    while (contextTargets.isEmpty()) {
                        uiQueue.receive().invoke()
                    }
                    while (true) {
                        val rem = uiQueue.tryReceive().getOrNull() ?: break
                        rem()
                    }
                }
            }
            expect(session.pingWorker()).toBe(true)

            // Crash recovery via sendRequest auto-recovery
            val killedPid = session.terminateWorkerProcessForCrashRecovery()
            expect(killedPid != null).toBe(true)
            val recovered = session.waitForRestartRecovery(expectedRestartCount = 1, timeoutMs = 15_000)
            expect(recovered).toBe(true)
            expect(session.pingWorker()).toBe(true)
        } finally {
            WebViewHostUiBridgeTestHooks.reset()
            session.dispose()
        }
    }

    it("covers WorkerSessionDaemon CMD_KEY_EVENT, EVT_PLUGIN_EVENT, CMD_PING, dynamic favicon change, periodic tick loop, and CMD_PLUGIN_REQUEST", timeoutMs = 20_000L) {
        IpcExtension.registerProviders()
        val channelName = "wv-w6-daemon-${System.nanoTime()}"
        val runtimeDir = WebViewWorkerLauncher.resolveRuntimeDirectory("w6-daemon")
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
                    "--webview-id=w6-daemon"
                )
            )
        }, "w6-daemon-thread").apply {
            isDaemon = true
            start()
        }

        val conn = runBlocking { withTimeout(15_000L) { connected.await() } }
        val nextId = AtomicLong(1L)
        val readyDeferred = CompletableDeferred<IpcPacket>()
        val replies = ConcurrentHashMap<Long, CompletableDeferred<IpcPacket>>()
        val events = CopyOnWriteArrayList<IpcPacket>()
        val pluginRequests = CopyOnWriteArrayList<String>()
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
                        WebViewIpcPacketTypes.CMD_PLUGIN_REQUEST -> {
                            pluginRequests.add("${pkt.payload["pluginId"]?.asString()}.${pkt.payload["command"]?.asString()}")
                            conn.sendPacket(
                                IpcPacket(
                                    id = nextId.getAndIncrement(),
                                    type = WebViewIpcPacketTypes.RES_PLUGIN_REQUEST,
                                    replyToId = pkt.id,
                                    payload = BinaryValue.ofObject(mapOf("result" to BinaryValue.Null))
                                )
                            )
                        }
                        else -> events.add(pkt)
                    }
                }
            } catch (_: Throwable) {
            }
        }, "w6-daemon-reader").apply {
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

            val pingRep = sendRpc(WebViewIpcPacketTypes.CMD_PING)
            expect(pingRep.payload["alive"]?.asBoolean(false) == true).toBe(true)

            // Load page WITHOUT favicon first, then dynamically add favicon + run timer + requestFullscreen
            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_LOAD_HTML,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "html" to BinaryValue.ofString(
                                """
                                <!DOCTYPE html>
                                <html>
                                <head><title>DaemonW6</title></head>
                                <body>
                                    <input id="inp" type="text">
                                    <script>
                                        setTimeout(function() {
                                            var lk = document.createElement('link');
                                            lk.rel = 'icon';
                                            lk.href = '/dyn-fav.png';
                                            document.head.appendChild(lk);
                                            document.title = 'DaemonW6Timer';
                                        }, 120);
                                        document.documentElement.requestFullscreen();
                                    </script>
                                </body>
                                </html>
                                """.trimIndent()
                            ),
                            "baseUrl" to BinaryValue.ofString("https://w6-daemon.test/index.html")
                        )
                    )
                ).type
            ).toEqual(WebViewIpcPacketTypes.RES_OK)

            // Dispatch CMD_KEY_EVENT and EVT_PLUGIN_EVENT
            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_KEY_EVENT,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "kind" to BinaryValue.ofString("down"),
                            "key" to BinaryValue.ofString("k"),
                            "code" to BinaryValue.ofString("KeyK"),
                            "keyCode" to BinaryValue.ofInt(75),
                            "shift" to BinaryValue.ofBoolean(false),
                            "ctrl" to BinaryValue.ofBoolean(false),
                            "alt" to BinaryValue.ofBoolean(false),
                            "meta" to BinaryValue.ofBoolean(false),
                            "text" to BinaryValue.ofString("k")
                        )
                    )
                ).type
            ).toEqual(WebViewIpcPacketTypes.RES_OK)

            conn.sendPacket(
                IpcPacket(
                    id = nextId.getAndIncrement(),
                    type = WebViewIpcPacketTypes.EVT_PLUGIN_EVENT,
                    payload = BinaryValue.ofObject(
                        linkedMapOf(
                            "pluginId" to BinaryValue.ofString("genericui.test.plugin"),
                            "eventName" to BinaryValue.ofString("ping"),
                            "payload" to BinaryValue.ofString("hi")
                        )
                    )
                )
            )

            // Wait briefly for background periodic tick loop to fire timer + favicon change
            runBlocking {
                withTimeout(10_000L) {
                    while (events.none { it.type == WebViewIpcPacketTypes.EVT_FAVICON_CHANGED }) {
                        kotlinx.coroutines.delay(25L)
                    }
                }
            }
            expect(pluginRequests.any { it.contains("setFullscreen") }).toBe(true)
            expect(events.any { it.type == WebViewIpcPacketTypes.EVT_FAVICON_CHANGED }).toBe(true)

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
