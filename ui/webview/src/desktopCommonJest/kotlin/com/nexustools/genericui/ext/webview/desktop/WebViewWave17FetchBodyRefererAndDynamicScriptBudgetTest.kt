package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebViewKNodeBootstrap
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.knode.api.KNodeFetchHeaders
import com.nexustools.knode.api.KNodeFetchModule
import com.nexustools.knode.api.KNodeFetchResponse
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.io.KNodeReadable
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.loop.KNodeEventLoop
import com.nexustools.knode.model.KNodeFetchRequestInit
import com.nexustools.knode.modules.fetch.KNodeFetch
import com.nexustools.knode.modules.fetch.KNodeFetchModuleProvider
import com.nexustools.knode.modules.http.KNodeHttp
import com.nexustools.knode.promise.KNodePromise
import com.nexustools.knode.runtime.KNodeModuleId
import com.nexustools.knode.runtime.KNodeModuleRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.concurrent.Volatile

private data class CapturedHttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String>,
    val bodyText: String
)

private class Wave17LoopbackState {
    @Volatile var listenPort: Int = 0
    @Volatile var serverError: Throwable? = null
    val requests = ArrayList<CapturedHttpRequest>()
}

private class CapturingStubResponse(
    override val url: String,
    override val status: Int = 200,
    override val statusText: String = "OK",
    override val headers: KNodeFetchHeaders,
    private val payloadBytes: ByteArray = "{\"ok\":true}".encodeToByteArray()
) : KNodeFetchResponse {
    private var used = false
    override val ok: Boolean get() = status in 200..299
    override val redirected: Boolean get() = false
    override val body: KNodeReadable? get() = null
    override val bodyUsed: Boolean get() = used

    override fun arrayBuffer(): KNodePromise<KNodeBuffer> = bytes()

    override fun bytes(): KNodePromise<KNodeBuffer> {
        used = true
        return KNodePromise.resolve(KNodeBuffer.wrap(payloadBytes), KNodeEventLoop.currentOrNull())
    }

    override fun text(): KNodePromise<String> {
        used = true
        return KNodePromise.resolve(payloadBytes.decodeToString(), KNodeEventLoop.currentOrNull())
    }

    override fun clone(): KNodeFetchResponse =
        CapturingStubResponse(url, status, statusText, headers, payloadBytes.copyOf())
}

private class CapturingFetchModule(
    private val delegate: KNodeFetchModule
) : KNodeFetchModule {
    val captured = ArrayList<Pair<String, Map<String, String>>>()

    override fun fetch(url: String, init: KNodeFetchRequestInit): KNodePromise<KNodeFetchResponse> {
        captured.add(url to LinkedHashMap(init.headers))
        val headers = delegate.createHeaders(
            mapOf(
                "content-type" to "application/json",
                "access-control-allow-origin" to "*"
            )
        )
        return KNodePromise.resolve(
            CapturingStubResponse(url = url, headers = headers),
            KNodeEventLoop.currentOrNull()
        )
    }

    override fun createHeaders(init: Map<String, String>): KNodeFetchHeaders =
        delegate.createHeaders(init)
}

private fun createWave17Runtime(
    initialWidth: Int = 640,
    initialHeight: Int = 480,
    jsErrors: MutableList<String> = ArrayList(),
    consoleLogs: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = initialWidth,
        initialHeight = initialHeight,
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

@JestSuite
val webViewWave17FetchBodyRefererAndDynamicScriptBudgetSuite: JestSuiteNode =
    jestSuite("WebViewWave17FetchBodyRefererAndDynamicScriptBudgetTest") {

        it("fetchPostSerializesUrlSearchParamsAndCustomToStringBody", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave17Runtime(jsErrors = jsErrors)
            WebViewKNodeBootstrap.ensureDefaultModulesRegistered()

            val state = Wave17LoopbackState()
            val serverLoop = KNodeEventLoop()
            val server = KNodeHttp.createServer { req, res ->
                val chunks = ArrayList<Byte>()
                req.onData { buf ->
                    for (b in buf.toByteArray()) chunks.add(b)
                }
                req.onEnd {
                    val bodyStr = chunks.toByteArray().decodeToString()
                    state.requests.add(
                        CapturedHttpRequest(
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
                runBlocking {
                    var waitedMs = 0L
                    while (state.listenPort == 0 && state.serverError == null && waitedMs < 5_000L) {
                        delay(10L)
                        waitedMs += 10L
                    }
                }
                expect(state.serverError).toBeNull()
                val port = state.listenPort
                expect(port > 0).toBe(true)

                runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "http://127.0.0.1:$port/index.html")
                runtime.evaluateJavaScript(
                    """
                    window.__w17Body = { done: false };
                    (function () {
                      var usp = new URLSearchParams();
                      usp.append('a', '1');
                      usp.append('b', 'two');
                      var customObj = { toString: function () { return 'custom-body-value'; } };
                      Promise.all([
                        fetch('/submit-params', { method: 'POST', body: usp }).then(function (r) { return r.text(); }),
                        fetch('/submit-custom', { method: 'POST', body: customObj }).then(function (r) { return r.text(); })
                      ]).then(function (texts) {
                        window.__w17Body.paramsEcho = texts[0];
                        window.__w17Body.customEcho = texts[1];
                        window.__w17Body.done = true;
                      });
                    })();
                    """.trimIndent()
                )

                pumpUntilDone(runtime, "window.__w17Body.done")
                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w17Body.done").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w17Body.paramsEcho").second).toBe("a=1&b=two")
                expect(runtime.evaluateJavaScript("window.__w17Body.customEcho").second).toBe("custom-body-value")

                val paramsReq = state.requests.firstOrNull { it.url == "/submit-params" }
                expect(paramsReq != null).toBe(true)
                expect(paramsReq?.method).toBe("POST")
                expect(paramsReq?.bodyText).toBe("a=1&b=two")
                expect(headerIgnoreCase(paramsReq!!.headers, "content-type"))
                    .toBe("application/x-www-form-urlencoded;charset=UTF-8")

                val customReq = state.requests.firstOrNull { it.url == "/submit-custom" }
                expect(customReq != null).toBe(true)
                expect(customReq?.method).toBe("POST")
                expect(customReq?.bodyText).toBe("custom-body-value")
            } finally {
                try { server.close() } catch (_: Throwable) {}
                try { serverLoop.stop(0) } catch (_: Throwable) {}
                serverJob.cancel()
                runtime.dispose()
            }
        }

        it("fetchAppliesStrictOriginWhenCrossOriginRefererAndDowngradeGuard", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
            val capturingFetch = CapturingFetchModule(KNodeFetch)
            KNodeModuleRegistry.registerInstance(KNodeModuleId.FETCH, capturingFetch)
            val runtime = createWave17Runtime(jsErrors = jsErrors)
            try {
                runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://origin.test/page#section")
                runtime.evaluateJavaScript(
                    """
                    window.__w17RefSame = { done: false };
                    fetch('https://origin.test/api').then(function (r) {
                      window.__w17RefSame.status = r.status;
                      window.__w17RefSame.done = true;
                    });
                    """.trimIndent()
                )
                pumpUntilDone(runtime, "window.__w17RefSame.done")
                expect(runtime.evaluateJavaScript("window.__w17RefSame.done").second).toBe("true")

                runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://origin.test/dir/page")
                runtime.evaluateJavaScript(
                    """
                    window.__w17RefCross = { done: false };
                    Promise.all([
                      fetch('https://cdn.test/res'),
                      fetch('http://plain.test/res')
                    ]).then(function (rs) {
                      window.__w17RefCross.httpsStatus = rs[0].status;
                      window.__w17RefCross.httpStatus = rs[1].status;
                      window.__w17RefCross.done = true;
                    });
                    """.trimIndent()
                )
                pumpUntilDone(runtime, "window.__w17RefCross.done")
                expect(runtime.evaluateJavaScript("window.__w17RefCross.done").second).toBe("true")
                expect(jsErrors).toEqual(emptyList<String>())

                val sameCall = capturingFetch.captured.firstOrNull { it.first == "https://origin.test/api" }
                expect(sameCall != null).toBe(true)
                expect(headerIgnoreCase(sameCall!!.second, "referer")).toBe("https://origin.test/page")

                val crossHttpsCall = capturingFetch.captured.firstOrNull { it.first == "https://cdn.test/res" }
                expect(crossHttpsCall != null).toBe(true)
                expect(headerIgnoreCase(crossHttpsCall!!.second, "referer")).toBe("https://origin.test/")

                val downgradeCall = capturingFetch.captured.firstOrNull { it.first == "http://plain.test/res" }
                expect(downgradeCall != null).toBe(true)
                expect(headerIgnoreCase(downgradeCall!!.second, "referer")).toBeNull()
            } finally {
                KNodeModuleRegistry.registerProvider(KNodeFetchModuleProvider)
                runtime.dispose()
            }
        }

        it("fetchPostSerializesFormDataAsMultipartFormData", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave17Runtime(jsErrors = jsErrors)
            WebViewKNodeBootstrap.ensureDefaultModulesRegistered()

            val state = Wave17LoopbackState()
            val serverLoop = KNodeEventLoop()
            val server = KNodeHttp.createServer { req, res ->
                val chunks = ArrayList<Byte>()
                req.onData { buf ->
                    for (b in buf.toByteArray()) chunks.add(b)
                }
                req.onEnd {
                    val bodyStr = chunks.toByteArray().decodeToString()
                    state.requests.add(
                        CapturedHttpRequest(
                            method = req.method.orEmpty(),
                            url = req.url.orEmpty(),
                            headers = LinkedHashMap(req.headers),
                            bodyText = bodyStr
                        )
                    )
                    res.statusCode = 200
                    res.setHeader("content-type", "text/plain")
                    res.end(KNodeBuffer.from("ok"))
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
                runBlocking {
                    var waitedMs = 0L
                    while (state.listenPort == 0 && state.serverError == null && waitedMs < 5_000L) {
                        delay(10L)
                        waitedMs += 10L
                    }
                }
                expect(state.serverError).toBeNull()
                val port = state.listenPort
                expect(port > 0).toBe(true)

                runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "http://127.0.0.1:$port/index.html")
                runtime.evaluateJavaScript(
                    """
                    window.__w17Fd = { done: false };
                    (function () {
                      var fd = new FormData();
                      fd.append('username', 'alice');
                      fd.append('note', 'hello multipart');
                      fetch('/upload-fd', { method: 'POST', body: fd }).then(function (r) {
                        window.__w17Fd.status = r.status;
                        window.__w17Fd.done = true;
                      });
                    })();
                    """.trimIndent()
                )

                pumpUntilDone(runtime, "window.__w17Fd.done")
                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w17Fd.done").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w17Fd.status").second).toBe("200")

                val fdReq = state.requests.firstOrNull { it.url == "/upload-fd" }
                expect(fdReq != null).toBe(true)
                val ct = headerIgnoreCase(fdReq!!.headers, "content-type").orEmpty()
                expect(ct.startsWith("multipart/form-data; boundary=----GenericUIFormBoundary7MA4YWxkTrZu0gW")).toBe(true)
                expect(fdReq.bodyText.contains("name=\"username\"")).toBe(true)
                expect(fdReq.bodyText.contains("alice")).toBe(true)
                expect(fdReq.bodyText.contains("name=\"note\"")).toBe(true)
                expect(fdReq.bodyText.contains("hello multipart")).toBe(true)
                expect(fdReq.bodyText.contains("------GenericUIFormBoundary7MA4YWxkTrZu0gW--")).toBe(true)
            } finally {
                try { server.close() } catch (_: Throwable) {}
                try { serverLoop.stop(0) } catch (_: Throwable) {}
                serverJob.cancel()
                runtime.dispose()
            }
        }

        it("inspectPaintPathAtIncludesPixelChainAndRepaintTrace", timeoutMs = 15_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave17Runtime(initialWidth = 400, initialHeight = 300, jsErrors = jsErrors)
            try {
                val html = """
                    <!DOCTYPE html>
                    <html>
                    <head>
                      <style>
                        body { margin: 0; background-color: #102030; }
                        .outer { width: 200px; height: 150px; background-color: #224466; position: relative; }
                        .inner { width: 100px; height: 80px; background-color: #e11d48; position: absolute; left: 10px; top: 10px; }
                      </style>
                    </head>
                    <body>
                      <div class="outer">
                        <div class="inner"></div>
                      </div>
                    </body>
                    </html>
                """.trimIndent()

                runtime.loadHtml(html, "https://wave17-paint.test/index.html")
                val tiles = runtime.engine.renderAndConsumeDirtyTiles(fullFrame = true)
                expect(tiles.isNotEmpty()).toBe(true)

                val report = runtime.engine.inspectPaintPathAt(30, 30)
                expect(jsErrors).toEqual(emptyList<String>())
                expect(report.contains("pt=(30,30)")).toBe(true)
                expect(report.contains("px=rgba(225,29,72,255)")).toBe(true)
                expect(report.contains("cls=inner")).toBe(true)
                expect(report.contains("trace:")).toBe(true)
                expect(report.contains("PAINT")).toBe(true)
                expect(report.length <= 2000).toBe(true)
            } finally {
                runtime.dispose()
            }
        }
    }
