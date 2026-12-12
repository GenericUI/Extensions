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

private class Wave24CapturedHttpRequest(
    val method: String,
    val url: String,
    val bodyBytes: ByteArray
)

private class Wave24LoopbackState {
    @Volatile var listenPort: Int = 0
    @Volatile var serverError: Throwable? = null
    val requests = ArrayList<Wave24CapturedHttpRequest>()
}

private fun createWave24Runtime(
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

private fun pumpUntilDoneWave24(runtime: WebViewWorkerRuntime, doneExpr: String) {
    runBlocking {
        for (i in 0 until 150) {
            runtime.stepPeriodicTick(16f)
            if (runtime.evaluateJavaScript(doneExpr).second == "true") break
            delay(15L)
        }
    }
}

private fun awaitServerReadyWave24(state: Wave24LoopbackState) {
    runBlocking {
        var waitedMs = 0L
        while (state.listenPort == 0 && state.serverError == null && waitedMs < 5_000L) {
            delay(10L)
            waitedMs += 10L
        }
    }
}

private inline fun withWave24LoopbackServer(
    block: (port: Int, state: Wave24LoopbackState) -> Unit
) {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    val state = Wave24LoopbackState()
    val serverLoop = KNodeEventLoop()
    val server = KNodeHttp.createServer { req, res ->
        val chunks = ArrayList<Byte>()
        req.onData { buf ->
            for (b in buf.toByteArray()) chunks.add(b)
        }
        req.onEnd {
            val rawBytes = chunks.toByteArray()
            val reqUrl = req.url.orEmpty()
            state.requests.add(
                Wave24CapturedHttpRequest(
                    method = req.method.orEmpty(),
                    url = reqUrl,
                    bodyBytes = rawBytes
                )
            )
            res.statusCode = 200
            res.setHeader("content-type", "text/plain")
            res.end(KNodeBuffer.from("ok".encodeToByteArray()))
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
        awaitServerReadyWave24(state)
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
val webViewWave24FetchSilentPathNetDiagSuite: JestSuiteNode =
    jestSuite("WebViewWave24FetchSilentPathNetDiagTest") {

        it("fetchRequestConstructionFailureEmitsConstructRequestNetDiagAndRejects", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val consoleLogs = ArrayList<String>()
            val runtime = createWave24Runtime(jsErrors = jsErrors, consoleLogs = consoleLogs)
            try {
                runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://wave24-diag.test/index.html")
                runtime.evaluateJavaScript(
                    """
                    window.__w24Construct = { done: false, rejected: false, errMsg: '' };
                    (function () {
                      var badHeaders = {};
                      badHeaders[Symbol.iterator] = function () {
                        return {
                          next: function () {
                            return { done: false, value: ['onlyOne'] };
                          }
                        };
                      };
                      fetch('https://wave24-diag.test/w24-construct-fail', {
                        method: 'POST',
                        headers: badHeaders
                      }).then(
                        function () {
                          window.__w24Construct.done = true;
                        },
                        function (err) {
                          window.__w24Construct.rejected = true;
                          window.__w24Construct.errMsg = String(err && err.message ? err.message : err);
                          window.__w24Construct.done = true;
                        }
                      );
                    })();
                    """.trimIndent()
                )

                pumpUntilDoneWave24(runtime, "window.__w24Construct.done")
                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w24Construct.done").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w24Construct.rejected").second).toBe("true")

                val diagLog = consoleLogs.firstOrNull {
                    it.contains("[NetDiag] fetch-fail") &&
                        it.contains("method=POST") &&
                        it.contains("stage=constructRequest") &&
                        it.contains("url=https://wave24-diag.test/w24-construct-fail")
                }
                expect(diagLog != null).toBe(true)
            } finally {
                runtime.dispose()
            }
        }

        it("fetchWithPreAbortedSignalEmitsAbortedPreQueueNetDiagAndRejectsAbortError", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val consoleLogs = ArrayList<String>()
            val runtime = createWave24Runtime(jsErrors = jsErrors, consoleLogs = consoleLogs)
            try {
                runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://wave24-diag.test/index.html")
                runtime.evaluateJavaScript(
                    """
                    window.__w24Abort = { done: false, rejected: false, errName: '' };
                    (function () {
                      var ac = new AbortController();
                      ac.abort();
                      fetch('https://wave24-diag.test/w24-aborted', {
                        method: 'POST',
                        signal: ac.signal
                      }).then(
                        function () {
                          window.__w24Abort.done = true;
                        },
                        function (err) {
                          window.__w24Abort.rejected = true;
                          window.__w24Abort.errName = String(err && err.name ? err.name : '');
                          window.__w24Abort.done = true;
                        }
                      );
                    })();
                    """.trimIndent()
                )

                pumpUntilDoneWave24(runtime, "window.__w24Abort.done")
                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w24Abort.done").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w24Abort.rejected").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w24Abort.errName").second).toBe("AbortError")

                val diagLog = consoleLogs.firstOrNull {
                    it.contains("[NetDiag] fetch-fail") &&
                        it.contains("method=POST") &&
                        it.contains("stage=abortedPreQueue") &&
                        it.contains("url=https://wave24-diag.test/w24-aborted") &&
                        it.contains("err=AbortError")
                }
                expect(diagLog != null).toBe(true)
            } finally {
                runtime.dispose()
            }
        }

        it("fetchWithReadableStreamBodyEmitsFetchStreamBeforeFetchOk", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val consoleLogs = ArrayList<String>()
            val runtime = createWave24Runtime(jsErrors = jsErrors, consoleLogs = consoleLogs)
            withWave24LoopbackServer { port, state ->
                try {
                    runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "http://127.0.0.1:$port/index.html")
                    runtime.evaluateJavaScript(
                        """
                        window.__w24Stream = { done: false, status: 0 };
                        (function () {
                          var stream = new ReadableStream({
                            start: function (controller) {
                              controller.enqueue(new TextEncoder().encode('wave24-stream-payload'));
                              controller.close();
                            }
                          });
                          fetch('/w24-stream-post', {
                            method: 'POST',
                            body: stream
                          }).then(function (res) {
                            window.__w24Stream.status = res.status;
                            window.__w24Stream.done = true;
                          });
                        })();
                        """.trimIndent()
                    )

                    pumpUntilDoneWave24(runtime, "window.__w24Stream.done")
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(runtime.evaluateJavaScript("window.__w24Stream.done").second).toBe("true")
                    expect(runtime.evaluateJavaScript("window.__w24Stream.status").second).toBe("200")

                    val capturedReq = state.requests.firstOrNull { it.url == "/w24-stream-post" }
                    expect(capturedReq != null).toBe(true)
                    expect(capturedReq?.method).toBe("POST")
                    expect(capturedReq?.bodyBytes?.decodeToString()).toBe("wave24-stream-payload")

                    val streamIdx = consoleLogs.indexOfFirst {
                        it.contains("[NetDiag] fetch-stream") &&
                            it.contains("method=POST") &&
                            it.contains("locked=false") &&
                            it.contains("/w24-stream-post")
                    }
                    val okIdx = consoleLogs.indexOfFirst {
                        it.contains("[NetDiag] fetch-ok") &&
                            it.contains("method=POST") &&
                            it.contains("status=200") &&
                            it.contains("/w24-stream-post")
                    }
                    expect(streamIdx >= 0).toBe(true)
                    expect(okIdx > streamIdx).toBe(true)
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
