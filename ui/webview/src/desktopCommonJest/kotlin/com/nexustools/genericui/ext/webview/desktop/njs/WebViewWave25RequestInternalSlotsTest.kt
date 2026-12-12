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

private class Wave25CapturedHttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String>,
    val bodyBytes: ByteArray
)

private class Wave25LoopbackState {
    @Volatile var listenPort: Int = 0
    @Volatile var serverError: Throwable? = null
    val requests = ArrayList<Wave25CapturedHttpRequest>()
}

private fun createWave25Runtime(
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

private fun pumpUntilDoneWave25(runtime: WebViewWorkerRuntime, doneExpr: String) {
    runBlocking {
        for (i in 0 until 150) {
            runtime.stepPeriodicTick(16f)
            if (runtime.evaluateJavaScript(doneExpr).second == "true") break
            delay(15L)
        }
    }
}

private fun awaitServerReadyWave25(state: Wave25LoopbackState) {
    runBlocking {
        var waitedMs = 0L
        while (state.listenPort == 0 && state.serverError == null && waitedMs < 5_000L) {
            delay(10L)
            waitedMs += 10L
        }
    }
}

private inline fun withWave25LoopbackServer(
    block: (port: Int, state: Wave25LoopbackState) -> Unit
) {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    val state = Wave25LoopbackState()
    val serverLoop = KNodeEventLoop()
    val server = KNodeHttp.createServer { req, res ->
        val chunks = ArrayList<Byte>()
        req.onData { buf ->
            for (b in buf.toByteArray()) chunks.add(b)
        }
        req.onEnd {
            val rawBytes = chunks.toByteArray()
            state.requests.add(
                Wave25CapturedHttpRequest(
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
        awaitServerReadyWave25(state)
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
val webViewWave25RequestInternalSlotsSuite: JestSuiteNode =
    jestSuite("WebViewWave25RequestInternalSlotsTest") {

        it("fetchUsesInternalSlotsDespiteDefinePropertyOverridesOnUrlMethodAndBody", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave25Runtime(jsErrors = jsErrors)
            withWave25LoopbackServer { port, state ->
                try {
                    runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "http://127.0.0.1:$port/index.html")
                    runtime.evaluateJavaScript(
                        """
                        window.__w25Fetch = { done: false, status: 0, echo: '', bodyUsedAfter: false };
                        (function () {
                          var req = new Request('http://127.0.0.1:$port/w25-real-fetch', {
                            method: 'POST',
                            headers: { 'content-type': 'text/plain', 'x-w25-slot': 'genuine' },
                            body: 'w25-real-body'
                          });
                          Object.defineProperty(req, 'url', {
                            get: function () { return 'http://127.0.0.1:$port/w25-hijacked-fetch'; }
                          });
                          Object.defineProperty(req, 'method', {
                            get: function () { return 'DELETE'; }
                          });
                          Object.defineProperty(req, 'body', {
                            get: function () {
                              return new ReadableStream({
                                start: function () {
                                  // Intentionally never closes to verify fetch ignores monkey-patched body getter
                                }
                              });
                            }
                          });
                          fetch(req).then(function (res) {
                            window.__w25Fetch.status = res.status;
                            window.__w25Fetch.bodyUsedAfter = req.bodyUsed;
                            return res.text();
                          }).then(function (txt) {
                            window.__w25Fetch.echo = txt;
                            window.__w25Fetch.done = true;
                          });
                        })();
                        """.trimIndent()
                    )

                    pumpUntilDoneWave25(runtime, "window.__w25Fetch.done")
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(runtime.evaluateJavaScript("window.__w25Fetch.done").second).toBe("true")
                    expect(runtime.evaluateJavaScript("window.__w25Fetch.status").second).toBe("200")
                    expect(runtime.evaluateJavaScript("window.__w25Fetch.echo").second).toBe("w25-real-body")
                    expect(runtime.evaluateJavaScript("window.__w25Fetch.bodyUsedAfter").second).toBe("true")

                    val capturedReal = state.requests.firstOrNull { it.url == "/w25-real-fetch" }
                    val capturedHijacked = state.requests.firstOrNull { it.url == "/w25-hijacked-fetch" }
                    expect(capturedReal != null).toBe(true)
                    expect(capturedHijacked).toBeNull()
                    expect(capturedReal?.method).toBe("POST")
                    expect(capturedReal?.bodyBytes?.decodeToString()).toBe("w25-real-body")
                    expect(capturedReal?.headers?.get("x-w25-slot")).toBe("genuine")
                } finally {
                    runtime.dispose()
                }
            }
        }

        it("requestConstructorCopiesInternalSlotsFromExistingRequestApplyingOnlyInitOverrides", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave25Runtime(jsErrors = jsErrors)
            withWave25LoopbackServer { port, state ->
                try {
                    runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "http://127.0.0.1:$port/index.html")
                    runtime.evaluateJavaScript(
                        """
                        window.__w25Ctor = { done: false };
                        (function () {
                          var baseReq = new Request('http://127.0.0.1:$port/w25-copy-target', {
                            method: 'PUT',
                            mode: 'same-origin',
                            credentials: 'include',
                            headers: { 'x-orig-hdr': 'slot-val' },
                            body: 'slot-body-payload'
                          });
                          Object.defineProperty(baseReq, 'url', {
                            get: function () { return 'http://127.0.0.1:$port/w25-evil-url'; }
                          });
                          Object.defineProperty(baseReq, 'mode', {
                            get: function () { return 'no-cors'; }
                          });
                          Object.defineProperty(baseReq, 'credentials', {
                            get: function () { return 'omit'; }
                          });
                          Object.defineProperty(baseReq, 'headers', {
                            get: function () { return new Headers({ 'x-evil-hdr': 'hijack' }); }
                          });
                          Object.defineProperty(baseReq, 'body', {
                            get: function () {
                              return new ReadableStream({
                                start: function () {}
                              });
                            }
                          });

                          var derivedReq = new Request(baseReq, { method: 'POST' });
                          window.__w25Ctor.url = derivedReq.url;
                          window.__w25Ctor.method = derivedReq.method;
                          window.__w25Ctor.mode = derivedReq.mode;
                          window.__w25Ctor.credentials = derivedReq.credentials;
                          window.__w25Ctor.origHdr = derivedReq.headers.get('x-orig-hdr');
                          window.__w25Ctor.evilHdr = String(derivedReq.headers.get('x-evil-hdr'));

                          fetch(derivedReq).then(function (res) {
                            window.__w25Ctor.status = res.status;
                            return res.text();
                          }).then(function (txt) {
                            window.__w25Ctor.echo = txt;
                            window.__w25Ctor.done = true;
                          });
                        })();
                        """.trimIndent()
                    )

                    pumpUntilDoneWave25(runtime, "window.__w25Ctor.done")
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(runtime.evaluateJavaScript("window.__w25Ctor.done").second).toBe("true")
                    expect(runtime.evaluateJavaScript("window.__w25Ctor.url").second).toBe("http://127.0.0.1:$port/w25-copy-target")
                    expect(runtime.evaluateJavaScript("window.__w25Ctor.method").second).toBe("POST")
                    expect(runtime.evaluateJavaScript("window.__w25Ctor.mode").second).toBe("same-origin")
                    expect(runtime.evaluateJavaScript("window.__w25Ctor.credentials").second).toBe("include")
                    expect(runtime.evaluateJavaScript("window.__w25Ctor.origHdr").second).toBe("slot-val")
                    expect(runtime.evaluateJavaScript("window.__w25Ctor.evilHdr").second).toBe("null")
                    expect(runtime.evaluateJavaScript("window.__w25Ctor.status").second).toBe("200")
                    expect(runtime.evaluateJavaScript("window.__w25Ctor.echo").second).toBe("slot-body-payload")

                    val captured = state.requests.firstOrNull { it.url == "/w25-copy-target" }
                    expect(captured != null).toBe(true)
                    expect(captured?.method).toBe("POST")
                    expect(captured?.bodyBytes?.decodeToString()).toBe("slot-body-payload")
                    expect(captured?.headers?.get("x-orig-hdr")).toBe("slot-val")
                    expect(captured?.headers?.containsKey("x-evil-hdr")).toBe(false)
                } finally {
                    runtime.dispose()
                }
            }
        }

        it("requestClonePreservesInternalSlotsDespiteDefinePropertyOverrides", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave25Runtime(jsErrors = jsErrors)
            withWave25LoopbackServer { port, state ->
                try {
                    runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "http://127.0.0.1:$port/index.html")
                    runtime.evaluateJavaScript(
                        """
                        window.__w25Clone = { done: false };
                        (function () {
                          var req = new Request('http://127.0.0.1:$port/w25-clone-target', {
                            method: 'POST',
                            mode: 'cors',
                            credentials: 'omit',
                            headers: { 'x-clone-slot': 'preserved' },
                            body: 'w25-clone-body'
                          });
                          Object.defineProperty(req, 'url', {
                            get: function () { return 'http://127.0.0.1:$port/w25-clone-evil'; }
                          });
                          Object.defineProperty(req, 'method', {
                            get: function () { return 'GET'; }
                          });
                          Object.defineProperty(req, 'body', {
                            get: function () {
                              return new ReadableStream({
                                start: function () {}
                              });
                            }
                          });

                          var cloned = req.clone();
                          window.__w25Clone.url = cloned.url;
                          window.__w25Clone.method = cloned.method;
                          window.__w25Clone.mode = cloned.mode;
                          window.__w25Clone.credentials = cloned.credentials;
                          window.__w25Clone.hdr = cloned.headers.get('x-clone-slot');
                          window.__w25Clone.usedBefore = cloned.bodyUsed;

                          fetch(cloned).then(function (res) {
                            window.__w25Clone.status = res.status;
                            window.__w25Clone.usedAfter = cloned.bodyUsed;
                            return res.text();
                          }).then(function (txt) {
                            window.__w25Clone.echo = txt;
                            window.__w25Clone.done = true;
                          });
                        })();
                        """.trimIndent()
                    )

                    pumpUntilDoneWave25(runtime, "window.__w25Clone.done")
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(runtime.evaluateJavaScript("window.__w25Clone.done").second).toBe("true")
                    expect(runtime.evaluateJavaScript("window.__w25Clone.url").second).toBe("http://127.0.0.1:$port/w25-clone-target")
                    expect(runtime.evaluateJavaScript("window.__w25Clone.method").second).toBe("POST")
                    expect(runtime.evaluateJavaScript("window.__w25Clone.mode").second).toBe("cors")
                    expect(runtime.evaluateJavaScript("window.__w25Clone.credentials").second).toBe("omit")
                    expect(runtime.evaluateJavaScript("window.__w25Clone.hdr").second).toBe("preserved")
                    expect(runtime.evaluateJavaScript("window.__w25Clone.usedBefore").second).toBe("false")
                    expect(runtime.evaluateJavaScript("window.__w25Clone.usedAfter").second).toBe("true")
                    expect(runtime.evaluateJavaScript("window.__w25Clone.status").second).toBe("200")
                    expect(runtime.evaluateJavaScript("window.__w25Clone.echo").second).toBe("w25-clone-body")

                    val captured = state.requests.firstOrNull { it.url == "/w25-clone-target" }
                    val capturedEvil = state.requests.firstOrNull { it.url == "/w25-clone-evil" }
                    expect(captured != null).toBe(true)
                    expect(capturedEvil).toBeNull()
                    expect(captured?.method).toBe("POST")
                    expect(captured?.bodyBytes?.decodeToString()).toBe("w25-clone-body")
                    expect(captured?.headers?.get("x-clone-slot")).toBe("preserved")
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
