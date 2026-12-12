package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebViewKNodeBootstrap
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.loop.KNodeEventLoop
import com.nexustools.knode.modules.http.KNodeHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.concurrent.Volatile

private class Wave22CapturedHttpRequest(
    val method: String,
    val url: String,
    val bodyBytes: ByteArray
)

private class Wave22LoopbackState {
    @Volatile var listenPort: Int = 0
    @Volatile var serverError: Throwable? = null
    val requests = ArrayList<Wave22CapturedHttpRequest>()
}

private fun createWave22Runtime(
    jsErrors: MutableList<String> = ArrayList(),
    consoleLogs: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities(),
        userAgentOverride = null,
        onConsoleMessage = { lvl, msg, _, _ -> consoleLogs.add("$lvl:$msg") },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

private fun pumpUntilDoneWave22(runtime: WebViewWorkerRuntime, doneExpr: String) {
    runBlocking {
        for (i in 0 until 150) {
            runtime.stepPeriodicTick(16f)
            if (runtime.evaluateJavaScript(doneExpr).second == "true") break
            delay(15L)
        }
    }
}

private fun awaitServerReadyWave22(state: Wave22LoopbackState) {
    runBlocking {
        var waitedMs = 0L
        while (state.listenPort == 0 && state.serverError == null && waitedMs < 5_000L) {
            delay(10L)
            waitedMs += 10L
        }
    }
}

private inline fun withWave22LoopbackServer(
    block: (port: Int, state: Wave22LoopbackState) -> Unit
) {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    val state = Wave22LoopbackState()
    val serverLoop = KNodeEventLoop()
    val server = KNodeHttp.createServer { req, res ->
        val chunks = ArrayList<Byte>()
        req.onData { buf ->
            for (b in buf.toByteArray()) chunks.add(b)
        }
        req.onEnd {
            val rawBytes = chunks.toByteArray()
            state.requests.add(
                Wave22CapturedHttpRequest(
                    method = req.method.orEmpty(),
                    url = req.url.orEmpty(),
                    bodyBytes = rawBytes
                )
            )
            res.statusCode = 204
            res.end()
        }
    }
    val serverJob = CoroutineScope(Dispatchers.Default).launch {
        try {
            serverLoop.withCurrent {
                server.listen(0, "127.0.0.1") {
                    state.listenPort = server.address()?.port ?: 0
                }
                serverLoop.run()
            }
        } catch (t: Throwable) {
            state.serverError = t
        }
    }
    try {
        awaitServerReadyWave22(state)
        expect(state.serverError).toBeNull()
        val port = state.listenPort
        expect(port > 0).toBe(true)
        block(port, state)
    } finally {
        try { server.close() } catch (_: Throwable) {}
        try { serverLoop.stop(0) } catch (_: Throwable) {}
        serverJob.cancel()
    }
}

@JestSuite
val webViewWave22Post204PreviewNetDiagSuite: JestSuiteNode =
    jestSuite("WebViewWave22Post204PreviewNetDiagTest") {

        it("post204WithSmallBodyLogsReqPreviewInNetDiag", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val consoleLogs = ArrayList<String>()
            val runtime = createWave22Runtime(jsErrors = jsErrors, consoleLogs = consoleLogs)
            withWave22LoopbackServer { port, state ->
                try {
                    val payload = "qoe=wave22-telemetry-sample&seq=1"
                    runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "http://127.0.0.1:$port/index.html")
                    runtime.evaluateJavaScript(
                        """
                        window.__w22Post204 = { done: false };
                        fetch('/w22-post-204', {
                          method: 'POST',
                          headers: { 'Content-Type': 'text/plain' },
                          body: '$payload'
                        }).then(function (r) {
                          window.__w22Post204.status = r.status;
                          window.__w22Post204.done = true;
                        });
                        """.trimIndent()
                    )

                    pumpUntilDoneWave22(runtime, "window.__w22Post204.done")
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(runtime.evaluateJavaScript("window.__w22Post204.done").second).toBe("true")
                    expect(runtime.evaluateJavaScript("window.__w22Post204.status").second).toBe("204")

                    val captured = state.requests.firstOrNull { it.url == "/w22-post-204" }
                    expect(captured != null).toBe(true)
                    expect(captured?.method).toBe("POST")
                    expect(captured?.bodyBytes?.decodeToString()).toBe(payload)

                    val diagLog = consoleLogs.firstOrNull {
                        it.contains("[NetDiag] fetch-ok") &&
                            it.contains("status=204") &&
                            it.contains("/w22-post-204")
                    }
                    expect(diagLog != null).toBe(true)
                    expect(diagLog!!.contains("reqPreview=")).toBe(true)
                    expect(diagLog.contains("reqPreview=$payload")).toBe(true)
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
