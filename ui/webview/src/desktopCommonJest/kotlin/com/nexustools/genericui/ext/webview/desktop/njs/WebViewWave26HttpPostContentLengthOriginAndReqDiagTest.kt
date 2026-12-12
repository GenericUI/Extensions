package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebViewKNodeBootstrap
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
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

private class Wave26CapturedHttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String>,
    val bodyBytes: ByteArray
)

private class Wave26LoopbackState {
    @Volatile var listenPort: Int = 0
    @Volatile var serverError: Throwable? = null
    val requests = ArrayList<Wave26CapturedHttpRequest>()
}

private fun createWave26Runtime(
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

private fun pumpUntilDoneWave26(runtime: WebViewWorkerRuntime, doneExpr: String) {
    runBlocking {
        for (i in 0 until 150) {
            runtime.stepPeriodicTick(16f)
            if (runtime.evaluateJavaScript(doneExpr).second == "true") break
            delay(15L)
        }
    }
}

private fun awaitServerReadyWave26(state: Wave26LoopbackState) {
    runBlocking {
        var waitedMs = 0L
        while (state.listenPort == 0 && state.serverError == null && waitedMs < 5_000L) {
            delay(10L)
            waitedMs += 10L
        }
    }
}

private inline fun withWave26LoopbackServer(
    block: (port: Int, state: Wave26LoopbackState) -> Unit
) {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    val state = Wave26LoopbackState()
    val serverLoop = KNodeEventLoop()
    val server = KNodeHttp.createServer { req, res ->
        val chunks = ArrayList<Byte>()
        req.onData { buf ->
            for (b in buf.toByteArray()) chunks.add(b)
        }
        req.onEnd {
            val rawBytes = chunks.toByteArray()
            state.requests.add(
                Wave26CapturedHttpRequest(
                    method = req.method.orEmpty(),
                    url = req.url.orEmpty(),
                    headers = LinkedHashMap(req.headers),
                    bodyBytes = rawBytes
                )
            )
            res.statusCode = 200
            res.setHeader("content-type", "text/plain")
            res.end(KNodeBuffer.from(rawBytes))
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
        awaitServerReadyWave26(state)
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
val webViewWave26HttpPostContentLengthOriginAndReqDiagSuite: JestSuiteNode =
    jestSuite("WebViewWave26HttpPostContentLengthOriginAndReqDiagTest") {

        it("fetchEmptyPostSendsContentLengthZeroAndOriginHeader", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave26Runtime(jsErrors = jsErrors)
            withWave26LoopbackServer { port, state ->
                try {
                    runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "http://127.0.0.1:$port/index.html")
                    runtime.evaluateJavaScript(
                        """
                        window.__w26Fetch = { done: false, status: 0 };
                        fetch('/empty-post', { method: 'POST' }).then(function (res) {
                          window.__w26Fetch.status = res.status;
                          window.__w26Fetch.done = true;
                        });
                        """.trimIndent()
                    )

                    pumpUntilDoneWave26(runtime, "window.__w26Fetch.done")
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(runtime.evaluateJavaScript("window.__w26Fetch.done").second).toBe("true")
                    expect(runtime.evaluateJavaScript("window.__w26Fetch.status").second).toBe("200")

                    val captured = state.requests.firstOrNull { it.url == "/empty-post" }
                    expect(captured != null).toBe(true)
                    expect(captured?.method).toBe("POST")
                    expect(captured?.bodyBytes?.size).toBe(0)
                    expect(captured?.headers?.get("content-length")).toBe("0")
                    expect(captured?.headers?.get("origin")).toBe("http://127.0.0.1:$port")
                } finally {
                    runtime.dispose()
                }
            }
        }

        it("xhrEmptyPostSendsContentLengthZeroAndOriginHeader", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave26Runtime(jsErrors = jsErrors)
            withWave26LoopbackServer { port, state ->
                try {
                    runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "http://127.0.0.1:$port/index.html")
                    runtime.evaluateJavaScript(
                        """
                        window.__w26Xhr = { done: false, status: 0 };
                        (function () {
                          var xhr = new XMLHttpRequest();
                          xhr.open('POST', '/xhr-empty-post', true);
                          xhr.onload = function () {
                            window.__w26Xhr.status = xhr.status;
                            window.__w26Xhr.done = true;
                          };
                          xhr.send();
                        })();
                        """.trimIndent()
                    )

                    pumpUntilDoneWave26(runtime, "window.__w26Xhr.done")
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(runtime.evaluateJavaScript("window.__w26Xhr.done").second).toBe("true")
                    expect(runtime.evaluateJavaScript("window.__w26Xhr.status").second).toBe("200")

                    val captured = state.requests.firstOrNull { it.url == "/xhr-empty-post" }
                    expect(captured != null).toBe(true)
                    expect(captured?.method).toBe("POST")
                    expect(captured?.bodyBytes?.size).toBe(0)
                    expect(captured?.headers?.get("content-length")).toBe("0")
                    expect(captured?.headers?.get("origin")).toBe("http://127.0.0.1:$port")
                } finally {
                    runtime.dispose()
                }
            }
        }

        it("requestCtorFailureEmitsNetDiagAndRethrows", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val consoleLogs = ArrayList<String>()
            val runtime = createWave26Runtime(jsErrors = jsErrors, consoleLogs = consoleLogs)
            try {
                runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "http://127.0.0.1/index.html")
                runtime.evaluateJavaScript(
                    """
                    window.__w26Diag = { threw: false, errName: '', errMsg: '' };
                    (function () {
                      var usedReq = new Request('http://127.0.0.1/used-req', {
                        method: 'POST',
                        body: 'already-used'
                      });
                      usedReq.text();
                      try {
                        new Request(usedReq);
                      } catch (e) {
                        window.__w26Diag.threw = true;
                        window.__w26Diag.errName = e && e.name ? String(e.name) : '';
                        window.__w26Diag.errMsg = e && e.message ? String(e.message) : String(e);
                      }
                    })();
                    """.trimIndent()
                )

                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w26Diag.threw").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w26Diag.errName").second).toBe("TypeError")
                expect(
                    consoleLogs.any {
                        it.contains("[NetDiag] request-ctor-fail") &&
                            it.contains("method=POST") &&
                            it.contains("http://127.0.0.1/used-req")
                    }
                ).toBe(true)
            } finally {
                runtime.dispose()
            }
        }
    }
