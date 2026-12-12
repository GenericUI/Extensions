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

private data class Wave19CapturedHttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String>,
    val bodyText: String
)

private class Wave19LoopbackState {
    @Volatile var listenPort: Int = 0
    @Volatile var serverError: Throwable? = null
    val requests = ArrayList<Wave19CapturedHttpRequest>()
}

private fun createWave19Runtime(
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

private fun headerIgnoreCase(headers: Map<String, String>, name: String): String? =
    headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

private fun pumpUntilDone(runtime: WebViewWorkerRuntime, doneExpr: String) {
    runBlocking {
        for (i in 0 until 100) {
            runtime.stepPeriodicTick(16f)
            if (runtime.evaluateJavaScript(doneExpr).second == "true") break
            delay(15L)
        }
    }
}

private fun awaitServerReady(state: Wave19LoopbackState) {
    runBlocking {
        var waitedMs = 0L
        while (state.listenPort == 0 && state.serverError == null && waitedMs < 5_000L) {
            delay(10L)
            waitedMs += 10L
        }
    }
}

@JestSuite
val webViewWave19AnimationsCancelBudgetAndNetDiagSuite: JestSuiteNode =
    jestSuite("WebViewWave19AnimationsCancelBudgetAndNetDiagTest") {

        it("cancelAnimationDoesNotEmitUnhandledRejectionUnlessCaughtAndRejectsWithAbortError", timeoutMs = 15_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave19Runtime(jsErrors = jsErrors)
            try {
                runtime.loadHtml(
                    "<!DOCTYPE html><html><body><div id='box' style='width:100px;opacity:0;'></div></body></html>",
                    "https://example.test/anim.html"
                )
                runtime.evaluateJavaScript(
                    """
                    window.__w19Anim = { done: false };
                    (function () {
                      var box = document.getElementById('box');
                      var animUnwatched = box.animate(
                        [{ opacity: 0 }, { opacity: 1 }],
                        { duration: 1000 }
                      );
                      animUnwatched.cancel();

                      var animWatched = box.animate(
                        [{ opacity: 0 }, { opacity: 1 }],
                        { duration: 1000 }
                      );
                      animWatched.finished.catch(function (err) {
                        window.__w19Anim.caughtName = err && err.name;
                        window.__w19Anim.caughtMessage = err && err.message;
                        window.__w19Anim.isDomException = (typeof DOMException !== 'undefined') && (err instanceof DOMException);
                        window.__w19Anim.playStateAfterCancel = animWatched.playState;
                        window.__w19Anim.done = true;
                      });
                      animWatched.cancel();
                    })();
                    """.trimIndent()
                )

                pumpUntilDone(runtime, "window.__w19Anim.done")
                // Pump a few extra ticks so any deferred unhandledrejection microtask would surface if emitted.
                repeat(4) { runtime.stepPeriodicTick(16f) }

                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w19Anim.done").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w19Anim.caughtName").second).toBe("AbortError")
                expect(runtime.evaluateJavaScript("window.__w19Anim.caughtMessage").second).toBe("The animation was canceled")
                expect(runtime.evaluateJavaScript("window.__w19Anim.isDomException").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w19Anim.playStateAfterCancel").second).toBe("idle")
            } finally {
                runtime.dispose()
            }
        }

        it("netDiagLogsLongUrlQueryParamsAndSanitizedRespHdrsOnHttp403", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val consoleLogs = ArrayList<String>()
            val runtime = createWave19Runtime(jsErrors = jsErrors, consoleLogs = consoleLogs)
            WebViewKNodeBootstrap.ensureDefaultModulesRegistered()

            val state = Wave19LoopbackState()
            val serverLoop = KNodeEventLoop()
            val server = KNodeHttp.createServer { req, res ->
                val chunks = ArrayList<Byte>()
                req.onData { buf ->
                    for (b in buf.toByteArray()) chunks.add(b)
                }
                req.onEnd {
                    state.requests.add(
                        Wave19CapturedHttpRequest(
                            method = req.method.orEmpty(),
                            url = req.url.orEmpty(),
                            headers = LinkedHashMap(req.headers),
                            bodyText = chunks.toByteArray().decodeToString()
                        )
                    )
                    res.statusCode = 403
                    res.setHeader("x-deny-reason", "policy-blocked")
                    res.setHeader("content-type", "application/json")
                    res.setHeader("set-cookie", "session=secret-resp-cookie-999; HttpOnly")
                    res.end(KNodeBuffer.from("{\"error\":\"forbidden\"}"))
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
                awaitServerReady(state)
                expect(state.serverError).toBeNull()
                val port = state.listenPort
                expect(port > 0).toBe(true)

                val longPathAndQuery = "/api/v1/resource?pad=${"a".repeat(130)}&tailParam=visiblePast140&endFlag=ok403"
                expect("http://127.0.0.1:$port$longPathAndQuery".length > 200).toBe(true)

                runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "http://127.0.0.1:$port/index.html")
                runtime.evaluateJavaScript(
                    """
                    window.__w19Diag = { done: false };
                    fetch('$longPathAndQuery', {
                      method: 'GET',
                      headers: { 'X-Client-Probe': 'wave19' }
                    }).then(function (r) {
                      window.__w19Diag.status = r.status;
                      window.__w19Diag.done = true;
                    });
                    """.trimIndent()
                )

                pumpUntilDone(runtime, "window.__w19Diag.done")
                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w19Diag.done").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w19Diag.status").second).toBe("403")

                val diagLog = consoleLogs.firstOrNull {
                    it.contains("[NetDiag] fetch-ok") && it.contains("status=403")
                }
                expect(diagLog != null).toBe(true)
                expect(diagLog!!.contains("tailParam=visiblePast140")).toBe(true)
                expect(diagLog.contains("endFlag=ok403")).toBe(true)
                expect(diagLog.contains("respHdrs=")).toBe(true)
                expect(diagLog.contains("x-deny-reason=policy-blocked")).toBe(true)
                expect(diagLog.contains("secret-resp-cookie-999")).toBe(false)
                expect(diagLog.lowercase().contains("set-cookie")).toBe(false)
            } finally {
                try { server.close() } catch (_: Throwable) {}
                try { serverLoop.stop(0) } catch (_: Throwable) {}
                serverJob.cancel()
                runtime.dispose()
            }
        }

        it("fetchWithFormDataUrlSearchParamsAndTextEncoderTransmitsExpectedBodyAndHeaders", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave19Runtime(jsErrors = jsErrors)
            WebViewKNodeBootstrap.ensureDefaultModulesRegistered()

            val state = Wave19LoopbackState()
            val serverLoop = KNodeEventLoop()
            val server = KNodeHttp.createServer { req, res ->
                val chunks = ArrayList<Byte>()
                req.onData { buf ->
                    for (b in buf.toByteArray()) chunks.add(b)
                }
                req.onEnd {
                    val bodyStr = chunks.toByteArray().decodeToString()
                    state.requests.add(
                        Wave19CapturedHttpRequest(
                            method = req.method.orEmpty(),
                            url = req.url.orEmpty(),
                            headers = LinkedHashMap(req.headers),
                            bodyText = bodyStr
                        )
                    )
                    res.statusCode = 200
                    res.setHeader("content-type", "text/plain")
                    res.end(KNodeBuffer.from(bodyStr))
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
                awaitServerReady(state)
                expect(state.serverError).toBeNull()
                val port = state.listenPort
                expect(port > 0).toBe(true)

                runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "http://127.0.0.1:$port/index.html")
                runtime.evaluateJavaScript(
                    """
                    window.__w19Bodies = { done: false };
                    (function () {
                      var fd = new FormData();
                      fd.append('field1', 'val1');
                      fd.append('field2', 'val2');

                      var usp = new URLSearchParams();
                      usp.append('alpha', '1');
                      usp.append('beta', 'two');

                      var teBytes = new TextEncoder().encode('hello-w19-utf8');

                      Promise.all([
                        fetch('/w19-form', { method: 'POST', body: fd }).then(function (r) { return r.text(); }),
                        fetch('/w19-usp', { method: 'POST', body: usp }).then(function (r) { return r.text(); }),
                        fetch('/w19-te', {
                          method: 'POST',
                          headers: { 'Content-Type': 'application/octet-stream', 'X-Wave': '19' },
                          body: teBytes
                        }).then(function (r) { return r.text(); })
                      ]).then(function (res) {
                        window.__w19Bodies.fdEcho = res[0];
                        window.__w19Bodies.uspEcho = res[1];
                        window.__w19Bodies.teEcho = res[2];
                        window.__w19Bodies.done = true;
                      });
                    })();
                    """.trimIndent()
                )

                pumpUntilDone(runtime, "window.__w19Bodies.done")
                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w19Bodies.done").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w19Bodies.uspEcho").second).toBe("alpha=1&beta=two")
                expect(runtime.evaluateJavaScript("window.__w19Bodies.teEcho").second).toBe("hello-w19-utf8")

                val fdReq = state.requests.firstOrNull { it.url == "/w19-form" }
                expect(fdReq != null).toBe(true)
                expect(fdReq?.method).toBe("POST")
                val fdCt = headerIgnoreCase(fdReq!!.headers, "content-type").orEmpty()
                expect(fdCt.startsWith("multipart/form-data; boundary=")).toBe(true)
                expect(fdReq.bodyText.contains("name=\"field1\"")).toBe(true)
                expect(fdReq.bodyText.contains("val1")).toBe(true)
                expect(fdReq.bodyText.contains("name=\"field2\"")).toBe(true)
                expect(fdReq.bodyText.contains("val2")).toBe(true)

                val uspReq = state.requests.firstOrNull { it.url == "/w19-usp" }
                expect(uspReq != null).toBe(true)
                expect(uspReq?.method).toBe("POST")
                expect(headerIgnoreCase(uspReq!!.headers, "content-type"))
                    .toBe("application/x-www-form-urlencoded;charset=UTF-8")
                expect(uspReq.bodyText).toBe("alpha=1&beta=two")

                val teReq = state.requests.firstOrNull { it.url == "/w19-te" }
                expect(teReq != null).toBe(true)
                expect(teReq?.method).toBe("POST")
                expect(headerIgnoreCase(teReq!!.headers, "content-type")).toBe("application/octet-stream")
                expect(headerIgnoreCase(teReq.headers, "x-wave")).toBe("19")
                expect(teReq.bodyText).toBe("hello-w19-utf8")
            } finally {
                try { server.close() } catch (_: Throwable) {}
                try { serverLoop.stop(0) } catch (_: Throwable) {}
                serverJob.cancel()
                runtime.dispose()
            }
        }
    }
