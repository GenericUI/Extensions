@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.swing

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.DesktopWebViewTestHarness
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceLoader
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostUiBridgeTestHooks
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewIpcPacketTypes
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewWorkerHostSession
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewWorkerLauncher
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEsModuleLoader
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
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.DeflaterOutputStream
import java.util.zip.GZIPOutputStream

@JestSuite
val wave12WorkerRuntimeHostAndLoaderSuite: JestSuiteNode = jestSuite("Wave12WorkerRuntimeHostAndLoaderTest") {

    afterEach {
        WebViewHostUiBridgeTestHooks.reset()
    }

    it("covers WebResourceLoader gzip/deflate, timeout, local file checks, relative path normalization, and aborted subresource", timeoutMs = 20_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val tempFile = Files.createTempFile("w12-res-", ".txt")
        val tempDir = Files.createTempDirectory("w12-res-dir-")
        Files.writeString(tempFile, "local-res-body")

        val serverRunning = AtomicBoolean(true)
        val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val port = server.localPort
        val serverThread = Thread {
            while (serverRunning.get()) {
                val sock = try {
                    server.accept()
                } catch (_: SocketException) {
                    break
                } catch (_: Throwable) {
                    break
                }
                try {
                    val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
                    val reqLine = reader.readLine() ?: continue
                    while (true) {
                        val l = reader.readLine() ?: break
                        if (l.isEmpty()) break
                    }
                    val path = reqLine.split(' ').getOrNull(1).orEmpty()
                    val out = sock.getOutputStream()
                    when {
                        path.startsWith("/gz") -> {
                            val baos = ByteArrayOutputStream()
                            GZIPOutputStream(baos).use { it.write("gzip-ok".encodeToByteArray()) }
                            val gz = baos.toByteArray()
                            out.write("HTTP/1.1 200 OK\r\nContent-Encoding: gzip\r\nContent-Length: ${gz.size}\r\nConnection: close\r\n\r\n".toByteArray())
                            out.write(gz)
                            out.flush()
                        }
                        path.startsWith("/def") -> {
                            val baos = ByteArrayOutputStream()
                            DeflaterOutputStream(baos).use { it.write("deflate-ok".encodeToByteArray()) }
                            val df = baos.toByteArray()
                            out.write("HTTP/1.1 200 OK\r\nContent-Encoding: deflate\r\nContent-Length: ${df.size}\r\nConnection: close\r\n\r\n".toByteArray())
                            out.write(df)
                            out.flush()
                        }
                        path.startsWith("/slow") -> {
                            Thread.sleep(150)
                            out.write("HTTP/1.1 200 OK\r\nContent-Length: 4\r\nConnection: close\r\n\r\nslow".toByteArray())
                            out.flush()
                        }
                        else -> {
                            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                            out.flush()
                        }
                    }
                } catch (_: Throwable) {
                } finally {
                    try { sock.close() } catch (_: Throwable) {}
                }
            }
        }.apply { isDaemon = true; start() }

        try {
            val loader = WebResourceLoader(allowFileAccess = true)
            expect(loader.resolveUrl("asset.png", "file:///dir/page.html")).toEqual("file:///dir/asset.png")
            expect(loader.resolveUrl("sub/a.png", "dir/sub/index.html")).toEqual("dir/sub/sub/a.png")
            expect(loader.resolveUrl("?q=1", "https://ex.com/p#h")).toEqual("https://ex.com/p?q=1")
            expect(loader.resolveLocalFilePathIfAccessible("https://ex.com/a", null) == null).toBe(true)

            val fileUri = tempFile.toUri().toString()
            expect(loader.resolveLocalFilePathIfAccessible(fileUri, null) != null).toBe(true)
            val fileRes = loader.loadSync(fileUri, null)
            expect(fileRes.ok).toBe(true)
            expect(fileRes.decodeUtf8Text()).toEqual("local-res-body")

            val dirUri = tempDir.toUri().toString()
            val dirRes = loader.loadSync(dirUri, null)
            expect(dirRes.ok).toBe(false)

            val gzRes = loader.loadSync("http://127.0.0.1:$port/gz", null)
            expect(gzRes.ok).toBe(true)
            expect(gzRes.decodeUtf8Text()).toEqual("gzip-ok")

            val defRes = loader.loadSync("http://127.0.0.1:$port/def", null)
            expect(defRes.ok).toBe(true)
            expect(defRes.decodeUtf8Text()).toEqual("deflate-ok")

            var timedOutCaught = false
            try {
                loader.loadSync("http://127.0.0.1:$port/slow", null, timeoutMs = 40L)
            } catch (_: Throwable) {
                timedOutCaught = true
            }
            expect(timedOutCaught).toBe(true)

            loader.isAbortedProvider = { true }
            val abortedRes = loader.loadSubresourceSync("http://127.0.0.1:$port/gz", null)
            expect(abortedRes.status).toBe(499)
        } finally {
            serverRunning.set(false)
            try { server.close() } catch (_: Throwable) {}
            try { serverThread.join(2_000L) } catch (_: Throwable) {}
            try { Files.deleteIfExists(tempFile) } catch (_: Throwable) {}
            try { Files.deleteIfExists(tempDir) } catch (_: Throwable) {}
        }
    }

    it("covers NjsEsModuleLoader re-exports, import.meta.resolve, destructuring export, dynamic import errors, and WebViewWorkerRuntime CSP/cache/error paths", timeoutMs = 25_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val jsErrors = ArrayList<String>()
        val consoleMsgs = ArrayList<String>()
        val favicons = ArrayList<String?>()
        val runtime = WebViewWorkerRuntime(
            initialWidth = 640,
            initialHeight = 480,
            enableJavaScript = true,
            allowFileAccess = false,
            capabilities = WebViewResolvedCapabilities.withOverrides(
                WebViewCapabilities.FEATURE_WORKERS to true
            ),
            userAgentOverride = null,
            onConsoleMessage = { lvl, msg, _, _ -> consoleMsgs.add("$lvl:$msg") },
            onJavaScriptError = { jsErrors.add(it) },
            onPageFinished = { _, _, _ -> },
            onWebMessageToHost = {},
            onHostBridgeCall = { _, _ -> "{}" },
            njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
        )
        runtime.onFaviconChanged = { favicons.add(it) }
        try {
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                when {
                    reqUrl.endsWith("/dep.js") -> WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "application/javascript",
                        bytes = """
                            export const a = 10;
                            export const b = 20;
                            export const { p, q = 2 } = { p: 3 };
                            export default function() { return 42; }
                        """.trimIndent().encodeToByteArray()
                    )
                    reqUrl.endsWith("/barrel.js") -> WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "application/javascript",
                        bytes = """
                            // comment before re-export
                            export * from "./dep.js";
                            export { default } from "./dep.js";
                            export { a as aliasedA, b } from "./dep.js";
                            export const metaRes = import.meta.resolve("./dep.js");
                        """.trimIndent().encodeToByteArray()
                    )
                    reqUrl.endsWith("/mod-throw.js") -> WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "application/javascript",
                        bytes = """throw new Error("extModBoom");""".encodeToByteArray()
                    )
                    reqUrl.endsWith("/classic-throw.js") -> throw RuntimeException("classicFetchBoom")
                    else -> WebResourceResult(reqUrl, 404, "Not Found", "text/plain")
                }
            }

            val html = """
                <!DOCTYPE html>
                <html>
                <head>
                    <link id="favLink" rel="icon" href="/fav1.png">
                    <style>@font-face { font-family: "W12ModFont"; src: url("/f.woff2"); }</style>
                    <script type="importmap">
                        { "imports": { "alias-barrel": "/barrel.js" } }
                    </script>
                    <script type="module">
                        import defFn, { aliasedA, b, p, q, metaRes } from "alias-barrel";
                        window.__w12ModRes = [defFn(), aliasedA, b, p, q, metaRes.indexOf("/dep.js") >= 0].join(":");
                        import().catch(function(e) { window.__w12DynNullErr = e.name === "TypeError"; });
                        import("/missing-mod.js").catch(function() { window.__w12Dyn404Err = true; });
                    </script>
                    <script type="module" src="/mod-throw.js"></script>
                    <script src="/classic-throw.js"></script>
                </head>
                <body>
                    <div style="height: 200px;">Body</div>
                    <script>
                        function frame1() { return frame2(); }
                        function frame2() { return frame3(); }
                        function frame3() { throw new Error("w12DeepErr"); }
                        setTimeout(function() { frame1(); }, 0);
                    </script>
                </body>
                </html>
            """.trimIndent()

            runtime.loadHtml(html, "https://w12-mod.test/index.html")
            for (i in 0 until 25) {
                runtime.stepPeriodicTick(16f)
                if (runtime.evaluateJavaScript("window.__w12DynNullErr && window.__w12Dyn404Err").second == "true") break
            }

            expect(runtime.evaluateJavaScript("window.__w12ModRes").second).toEqual("42:10:20:3:2:true")
            expect(runtime.evaluateJavaScript("window.__w12DynNullErr && window.__w12Dyn404Err").second).toEqual("true")
            expect(jsErrors.any { it.contains("w12DeepErr") }).toBe(true)

            // Preprocessed script cache eviction (> 128 distinct scripts) + dynamic favicon update + hash navigation
            for (i in 0 until 135) {
                runtime.evaluateJavaScript("var __ev$i = $i;")
            }
            runtime.evaluateJavaScript("document.getElementById('favLink').setAttribute('href', '/fav2.png');")
            runtime.stepPeriodicTick(16f)
            expect(favicons.any { it?.endsWith("/fav2.png") == true }).toBe(true)

            runtime.evaluateJavaScript("history.pushState({x:1}, '', '#h1'); history.pushState({x:2}, '', '#h2');")
            runtime.goBack()
            runtime.goForward()

            // Wheel event on empty miss + dispatchWorkerPluginEvent
            runtime.handleWheelEvent(5000f, 5000f, 0f, 10f)
            runtime.dispatchWorkerPluginEvent("w12.plugin", "ping", BinaryValue.ofString("ok"))

            // CSP blocking module & inline scripts
            val cspRt = WebViewWorkerRuntime(
                initialWidth = 320,
                initialHeight = 240,
                enableJavaScript = true,
                allowFileAccess = false,
                capabilities = WebViewResolvedCapabilities(),
                userAgentOverride = null,
                onConsoleMessage = { lvl, msg, _, _ -> consoleMsgs.add("$lvl:$msg") },
                onJavaScriptError = {},
                onPageFinished = { _, _, _ -> },
                onWebMessageToHost = {},
                onHostBridgeCall = { _, _ -> "{}" },
                njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
            )
            try {
                cspRt.loadHtml(
                    """
                    <!DOCTYPE html>
                    <html>
                    <head>
                        <meta http-equiv="Content-Security-Policy" content="script-src 'self'">
                        <script>window.__blockedInline = true;</script>
                        <script type="module" src="https://evil.test/m.js"></script>
                    </head>
                    <body>csp</body>
                    </html>
                    """.trimIndent(),
                    "https://w12-csp.test/index.html"
                )
                expect(consoleMsgs.any { it.contains("Content-Security-Policy") }).toBe(true)
            } finally {
                cspRt.dispose()
            }

            // Malformed URL loadUrl fallback
            runtime.loadUrl("http://[::1")
        } finally {
            runtime.dispose()
        }
    }

    it("covers WebViewWorkerHostSession UI-marshaled smart APIs, disabled-JS short-circuits, metrics, and plugin errors", timeoutMs = 25_000L) {
        DesktopWebViewTestHarness.installProvider()

        // 1. enableJavaScript = false short-circuits
        WebViewHostUiBridgeTestHooks.uiLoopActiveOverride.store(false)
        val noJsSession = WebViewWorkerHostSession(
            WebViewConfig(enableJavaScript = false, enableDevTools = true),
            initialWidth = 320,
            initialHeight = 240
        )
        try {
            noJsSession.ensureStarted()
            var jsCb: String? = "init"
            noJsSession.evaluateJavascript("1+1") { jsCb = it }
            expect(jsCb == null).toBe(true)
            var jsSmartCb: String? = "init"
            noJsSession.evaluateJavascriptSmart("1+1") { jsSmartCb = it }
            expect(jsSmartCb == null).toBe(true)
            var commCb: String? = "init"
            noJsSession.callCommunicationFunction("fn", "{}") { commCb = it }
            expect(commCb == null).toBe(true)
            var commSmartCb: String? = "init"
            noJsSession.callCommunicationFunctionSmart("fn", "{}") { commSmartCb = it }
            expect(commSmartCb == null).toBe(true)
            val noJsCtx = CopyOnWriteArrayList<String>()
            noJsSession.onWebViewContextMenuRequested = { noJsCtx.add(it.tagName) }
            noJsSession.dispatchContextMenuHitTestSmart(5f, 5f)
            expect(noJsCtx.isNotEmpty()).toBe(true)
            expect(noJsSession.waitForRestartRecovery(0, timeoutMs = 1_000)).toBe(true)
        } finally {
            WebViewHostUiBridgeTestHooks.reset()
            noJsSession.dispose()
        }

        // 2. UI loop active marshaled smart APIs + context menu + metrics + plugin events
        WebViewHostUiBridgeTestHooks.uiLoopActiveOverride.store(true)
        WebViewHostUiBridgeTestHooks.onUiThreadOverride.store(false)
        WebViewHostUiBridgeTestHooks.postToUiOverride.store { block -> block() }

        val uiSession = WebViewWorkerHostSession(
            WebViewConfig(enableJavaScript = true, enableDevTools = true),
            initialWidth = 400,
            initialHeight = 300
        )
        try {
            val finished = CopyOnWriteArrayList<String>()
            val redraws = CopyOnWriteArrayList<Boolean>()
            uiSession.onPageFinished = { finished.add(it) }
            uiSession.onViewportRedraw = { redraws.add(true) }
            uiSession.ensureStarted()

            uiSession.loadHtmlSmart("<!DOCTYPE html><html><head><title>W12UI</title></head><body><div id='d' style='width:80px;height:40px;'>Hi</div></body></html>", "https://w12-ui.test/")
            for (i in 0 until 40) {
                if (finished.isNotEmpty()) break
                runBlocking { delay(25L) }
            }
            expect(finished.isNotEmpty()).toBe(true)

            uiSession.dispatchPointerEventSmart("move", 10f, 10f)
            uiSession.dispatchPointerEventSmart("down", 10f, 10f)
            uiSession.dispatchPointerEventSmart("up", 10f, 10f)
            uiSession.dispatchWheelEventSmart(10f, 10f, 0f, 5f)
            uiSession.dispatchKeyEvent("down", "a")
            uiSession.dispatchKeyEventSmart("up", "a")
            uiSession.emitWorkerPluginEvent("webview.clipboard", "changed", BinaryValue.ofString("x"))

            val metricsJson = runBlocking { uiSession.sendDevToolsCommand("Performance.getMetrics") }
            expect(metricsJson.contains("metrics")).toBe(true)

            // Context menu non-blocking marshaled dispatch
            val ctxTargets = CopyOnWriteArrayList<String>()
            uiSession.onWebViewContextMenuRequested = { ctxTargets.add(it.tagName) }
            uiSession.dispatchContextMenuHitTestSmart(10f, 10f)
            for (i in 0 until 40) {
                if (ctxTargets.isNotEmpty()) break
                runBlocking { delay(25L) }
            }
            expect(ctxTargets.isNotEmpty()).toBe(true)
        } finally {
            WebViewHostUiBridgeTestHooks.reset()
            uiSession.dispose()
        }
    }

    it("covers WorkerSessionDaemon EVT_PLUGIN_EVENT, CMD_CONTEXT_MENU_HIT_TEST, CMD_EVALUATE_JS error, and clean CMD_SHUTDOWN", timeoutMs = 20_000L) {
        IpcExtension.registerProviders()
        val channelName = "wv-w12-daemon-${System.nanoTime()}"
        val runtimeDir = WebViewWorkerLauncher.resolveRuntimeDirectory("w12-daemon")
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
                    "--webview-id=w12-daemon"
                )
            )
        }, "w12-daemon-thread").apply {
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
                    }
                }
            } catch (_: Throwable) {
            }
        }, "w12-daemon-reader").apply {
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
                            "html" to BinaryValue.ofString("<!DOCTYPE html><html><body><a id='a' href='https://w12.test'>A</a></body></html>"),
                            "baseUrl" to BinaryValue.ofString("https://w12-d.test/")
                        )
                    )
                ).type
            ).toEqual(WebViewIpcPacketTypes.RES_OK)

            expect(
                conn.sendPacket(
                    IpcPacket(
                        id = nextId.getAndIncrement(),
                        type = WebViewIpcPacketTypes.EVT_PLUGIN_EVENT,
                        payload = BinaryValue.ofObject(
                            mapOf(
                                "pluginId" to BinaryValue.ofString("w12.test"),
                                "eventName" to BinaryValue.ofString("evt"),
                                "payload" to BinaryValue.ofString("p")
                            )
                        )
                    )
                )
            ).toBe(true)

            expect(
                sendRpc(
                    WebViewIpcPacketTypes.CMD_CONTEXT_MENU_HIT_TEST,
                    BinaryValue.ofObject(mapOf("x" to BinaryValue.ofDouble(5.0), "y" to BinaryValue.ofDouble(5.0)))
                ).type
            ).toEqual(WebViewIpcPacketTypes.RES_OK)

            val evalErrReply = sendRpc(
                WebViewIpcPacketTypes.CMD_EVALUATE_JS,
                BinaryValue.ofObject(mapOf("script" to BinaryValue.ofString("throw new Error('daemonBoom');")))
            )
            expect(evalErrReply.type).toEqual(WebViewIpcPacketTypes.RES_ERROR)
            expect(evalErrReply.error?.contains("daemonBoom") == true).toBe(true)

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
