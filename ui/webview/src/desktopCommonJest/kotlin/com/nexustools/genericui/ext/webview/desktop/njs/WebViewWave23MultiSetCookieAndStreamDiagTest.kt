package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceLoader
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

private class Wave23CapturedHttpRequest(
    val method: String,
    val url: String,
    val bodyBytes: ByteArray
)

private class Wave23LoopbackState {
    @Volatile var listenPort: Int = 0
    @Volatile var serverError: Throwable? = null
    val requests = ArrayList<Wave23CapturedHttpRequest>()
}

private fun createWave23Runtime(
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

private fun pumpUntilDoneWave23(runtime: WebViewWorkerRuntime, doneExpr: String) {
    runBlocking {
        for (i in 0 until 150) {
            runtime.stepPeriodicTick(16f)
            if (runtime.evaluateJavaScript(doneExpr).second == "true") break
            delay(15L)
        }
    }
}

private fun awaitServerReadyWave23(state: Wave23LoopbackState) {
    runBlocking {
        var waitedMs = 0L
        while (state.listenPort == 0 && state.serverError == null && waitedMs < 5_000L) {
            delay(10L)
            waitedMs += 10L
        }
    }
}

private inline fun withWave23LoopbackServer(
    block: (port: Int, state: Wave23LoopbackState) -> Unit
) {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    val state = Wave23LoopbackState()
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
                Wave23CapturedHttpRequest(
                    method = req.method.orEmpty(),
                    url = reqUrl,
                    bodyBytes = rawBytes
                )
            )
            if (reqUrl.startsWith("/w23-forbidden")) {
                res.statusCode = 403
                res.setHeader("content-type", "text/plain")
                res.end(KNodeBuffer.from("forbidden".encodeToByteArray()))
            } else {
                res.statusCode = 200
                res.setHeader("content-type", "text/plain")
                res.end(KNodeBuffer.from("ok".encodeToByteArray()))
            }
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
        awaitServerReadyWave23(state)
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
val webViewWave23MultiSetCookieAndStreamDiagSuite: JestSuiteNode =
    jestSuite("WebViewWave23MultiSetCookieAndStreamDiagTest") {

        it("ingestResponseHeadersPreservesAllSeparateSetCookieEntriesInJar", timeoutMs = 15_000L) {
            val loader = WebResourceLoader()
            val headerMap = loader.ingestResponseHeaders(
                finalUrl = "https://www.example.com/watch",
                entries = listOf(
                    "Set-Cookie" to "VISITOR_INFO1_LIVE=abc123; Path=/; Domain=.example.com",
                    "set-cookie" to "YSC=xyz789; Path=/; HttpOnly",
                    "SET-COOKIE" to "GPS=1; Path=/",
                    "Content-Type" to "text/html"
                )
            )

            expect(loader.cookieJar.size()).toBe(3)
            val cookieHeader = loader.cookieJar.cookieHeaderForUrl("https://www.example.com/watch")
            expect(cookieHeader.contains("VISITOR_INFO1_LIVE=abc123")).toBe(true)
            expect(cookieHeader.contains("YSC=xyz789")).toBe(true)
            expect(cookieHeader.contains("GPS=1")).toBe(true)

            val joinedHeader = headerMap["set-cookie"].orEmpty()
            expect(joinedHeader.contains("VISITOR_INFO1_LIVE=abc123")).toBe(true)
            expect(joinedHeader.contains("YSC=xyz789")).toBe(true)
            expect(joinedHeader.contains("GPS=1")).toBe(true)
        }

        it("fetchWithLockedReadableStreamRejectsAndLogsDrainStreamDiag", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val consoleLogs = ArrayList<String>()
            val runtime = createWave23Runtime(jsErrors = jsErrors, consoleLogs = consoleLogs)
            try {
                runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://wave23-stream.test/index.html")
                runtime.evaluateJavaScript(
                    """
                    window.__w23LockedStream = { done: false, rejected: false, errMsg: '' };
                    (function () {
                      var lockedStream = new ReadableStream({
                        start: function (controller) {
                          controller.enqueue(new TextEncoder().encode('hello'));
                          controller.close();
                        }
                      });
                      lockedStream.getReader();
                      fetch('https://wave23-stream.test/w23-locked-stream', {
                        method: 'POST',
                        body: lockedStream
                      }).then(
                        function () {
                          window.__w23LockedStream.done = true;
                        },
                        function (err) {
                          window.__w23LockedStream.rejected = true;
                          window.__w23LockedStream.errMsg = String(err && err.message ? err.message : err);
                          window.__w23LockedStream.done = true;
                        }
                      );
                    })();
                    """.trimIndent()
                )

                pumpUntilDoneWave23(runtime, "window.__w23LockedStream.done")
                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w23LockedStream.done").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w23LockedStream.rejected").second).toBe("true")

                val diagLog = consoleLogs.firstOrNull {
                    it.contains("[NetDiag] fetch-fail") &&
                        it.contains("stage=drainStream") &&
                        it.contains("locked=true")
                }
                expect(diagLog != null).toBe(true)
            } finally {
                runtime.dispose()
            }
        }

        it("fetch403LongUrlAndEmptyPostEmitFullNetDiag", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val consoleLogs = ArrayList<String>()
            val runtime = createWave23Runtime(jsErrors = jsErrors, consoleLogs = consoleLogs)
            withWave23LoopbackServer { port, state ->
                try {
                    val filler = "a".repeat(660)
                    val tailMarker = "wave23TailMarker700"
                    val longPath = "/w23-forbidden?pad=$filler&tail=$tailMarker"
                    expect(longPath.length >= 700).toBe(true)

                    runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "http://127.0.0.1:$port/index.html")
                    runtime.evaluateJavaScript(
                        """
                        window.__w23Diag = { done: false };
                        Promise.all([
                          fetch('$longPath').then(function (r) { return r.status; }),
                          fetch('/w23-empty-post', { method: 'POST', body: '' }).then(function (r) { return r.status; })
                        ]).then(function (statuses) {
                          window.__w23Diag.status403 = statuses[0];
                          window.__w23Diag.statusPost = statuses[1];
                          window.__w23Diag.done = true;
                        });
                        """.trimIndent()
                    )

                    pumpUntilDoneWave23(runtime, "window.__w23Diag.done")
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(runtime.evaluateJavaScript("window.__w23Diag.done").second).toBe("true")
                    expect(runtime.evaluateJavaScript("window.__w23Diag.status403").second).toBe("403")
                    expect(runtime.evaluateJavaScript("window.__w23Diag.statusPost").second).toBe("200")

                    val forbiddenDiag = consoleLogs.firstOrNull {
                        it.contains("[NetDiag] fetch-ok") &&
                            it.contains("status=403") &&
                            it.contains("/w23-forbidden")
                    }
                    expect(forbiddenDiag != null).toBe(true)
                    expect(forbiddenDiag!!.contains(tailMarker)).toBe(true)

                    val emptyPostReq = state.requests.firstOrNull { it.url == "/w23-empty-post" }
                    expect(emptyPostReq != null).toBe(true)
                    expect(emptyPostReq?.method).toBe("POST")
                    expect(emptyPostReq?.bodyBytes?.size).toBe(0)

                    val emptyPostDiag = consoleLogs.firstOrNull {
                        it.contains("[NetDiag] fetch-ok") &&
                            it.contains("method=POST") &&
                            it.contains("reqBytes=0") &&
                            it.contains("/w23-empty-post")
                    }
                    expect(emptyPostDiag != null).toBe(true)
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
