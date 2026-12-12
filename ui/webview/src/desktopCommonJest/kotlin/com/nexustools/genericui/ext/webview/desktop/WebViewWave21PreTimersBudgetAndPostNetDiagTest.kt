package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebViewKNodeBootstrap
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.knode.buffer.KNodeBuffer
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

private class Wave21CapturedHttpRequest(
    val method: String,
    val url: String,
    val bodyBytes: ByteArray
)

private class Wave21LoopbackState {
    @Volatile var listenPort: Int = 0
    @Volatile var serverError: Throwable? = null
    val requests = ArrayList<Wave21CapturedHttpRequest>()
}

private fun createWave21Runtime(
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

private fun pumpUntilDoneWave21(runtime: WebViewWorkerRuntime, doneExpr: String) {
    runBlocking {
        for (i in 0 until 150) {
            runtime.stepPeriodicTick(16f)
            if (runtime.evaluateJavaScript(doneExpr).second == "true") break
            delay(15L)
        }
    }
}

private fun awaitServerReadyWave21(state: Wave21LoopbackState) {
    runBlocking {
        var waitedMs = 0L
        while (state.listenPort == 0 && state.serverError == null && waitedMs < 5_000L) {
            delay(10L)
            waitedMs += 10L
        }
    }
}

private inline fun withWave21LoopbackServer(
    block: (port: Int, state: Wave21LoopbackState) -> Unit
) {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    val state = Wave21LoopbackState()
    val serverLoop = KNodeEventLoop()
    val server = KNodeHttp.createServer { req, res ->
        val chunks = ArrayList<Byte>()
        req.onData { buf ->
            for (b in buf.toByteArray()) chunks.add(b)
        }
        req.onEnd {
            val rawBytes = chunks.toByteArray()
            state.requests.add(
                Wave21CapturedHttpRequest(
                    method = req.method.orEmpty(),
                    url = req.url.orEmpty(),
                    bodyBytes = rawBytes
                )
            )
            res.statusCode = 200
            res.setHeader("content-type", "application/json")
            res.end(KNodeBuffer.from("{\"ok\":true}"))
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
        awaitServerReadyWave21(state)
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
val webViewWave21PreTimersBudgetAndPostNetDiagSuite: JestSuiteNode =
    jestSuite("WebViewWave21PreTimersBudgetAndPostNetDiagTest") {

        it("sameOriginPostLogsNetDiagWithStatus200AndReqBytes", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val consoleLogs = ArrayList<String>()
            val runtime = createWave21Runtime(jsErrors = jsErrors, consoleLogs = consoleLogs)
            withWave21LoopbackServer { port, state ->
                try {
                    val payload = "{\"ping\":\"wave21\"}"
                    runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "http://127.0.0.1:$port/index.html")
                    runtime.evaluateJavaScript(
                        """
                        window.__w21Post = { done: false };
                        fetch('/w21-same-origin-post', {
                          method: 'POST',
                          headers: { 'Content-Type': 'application/json' },
                          body: '$payload'
                        }).then(function (r) {
                          window.__w21Post.status = r.status;
                          return r.text();
                        }).then(function (txt) {
                          window.__w21Post.resp = txt;
                          window.__w21Post.done = true;
                        });
                        """.trimIndent()
                    )

                    pumpUntilDoneWave21(runtime, "window.__w21Post.done")
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(runtime.evaluateJavaScript("window.__w21Post.done").second).toBe("true")
                    expect(runtime.evaluateJavaScript("window.__w21Post.status").second).toBe("200")
                    expect(runtime.evaluateJavaScript("window.__w21Post.resp").second).toBe("{\"ok\":true}")

                    val captured = state.requests.firstOrNull { it.url == "/w21-same-origin-post" }
                    expect(captured != null).toBe(true)
                    expect(captured?.method).toBe("POST")
                    expect(captured?.bodyBytes?.size).toBe(payload.encodeToByteArray().size)

                    val diagLog = consoleLogs.firstOrNull {
                        it.contains("[NetDiag] fetch-ok method=POST status=200") &&
                            it.contains("/w21-same-origin-post")
                    }
                    expect(diagLog != null).toBe(true)
                    expect(diagLog!!.contains("reqBytes=${payload.encodeToByteArray().size}")).toBe(true)
                    expect(diagLog.contains("bytes=11")).toBe(true)
                } finally {
                    runtime.dispose()
                }
            }
        }

        it("onloadAndPostTimersStillExecuteWithPreTimersReserve", timeoutMs = 15_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave21Runtime(jsErrors = jsErrors)
            try {
                val html = """
                    <!DOCTYPE html>
                    <html>
                    <head>
                      <script>
                        window.__w21Order = [];
                        window.__w21Lifecycle = {
                          dclFired: false,
                          preTimerFired: false,
                          loadFired: false,
                          postLoadTimerFired: false
                        };
                        document.addEventListener('DOMContentLoaded', function () {
                          window.__w21Lifecycle.dclFired = true;
                          window.__w21Order.push('dcl');
                          setTimeout(function () {
                            window.__w21Lifecycle.preTimerFired = true;
                            window.__w21Order.push('preTimer');
                          }, 0);
                        });
                        window.onload = function () {
                          window.__w21Lifecycle.loadFired = true;
                          window.__w21Order.push('load');
                          setTimeout(function () {
                            window.__w21Lifecycle.postLoadTimerFired = true;
                            window.__w21Order.push('postLoadTimer');
                          }, 0);
                        };
                      </script>
                    </head>
                    <body><div id="status">ready</div></body>
                    </html>
                """.trimIndent()

                runtime.loadHtml(html, "https://wave21-lifecycle.test/index.html")
                pumpUntilDoneWave21(runtime, "window.__w21Lifecycle.postLoadTimerFired")

                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w21Lifecycle.dclFired").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w21Lifecycle.preTimerFired").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w21Lifecycle.loadFired").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w21Lifecycle.postLoadTimerFired").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w21Order.join(',')").second)
                    .toBe("dcl,preTimer,load,postLoadTimer")
            } finally {
                runtime.dispose()
            }
        }
    }
