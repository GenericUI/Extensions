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

private data class Wave18CapturedHttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String>,
    val bodyText: String
)

private class Wave18LoopbackState {
    @Volatile var listenPort: Int = 0
    @Volatile var serverError: Throwable? = null
    val requests = ArrayList<Wave18CapturedHttpRequest>()
}

private fun createWave18Runtime(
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
val webViewWave18TextEncoderRequestAndNetDiagSuite: JestSuiteNode =
    jestSuite("WebViewWave18TextEncoderRequestAndNetDiagTest") {

        it("textEncoderEncodeReturnsSharedBufferUint8ArrayAndFetchTransmitsUtf8", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave18Runtime(jsErrors = jsErrors)
            WebViewKNodeBootstrap.ensureDefaultModulesRegistered()

            val state = Wave18LoopbackState()
            val serverLoop = KNodeEventLoop()
            val server = KNodeHttp.createServer { req, res ->
                val chunks = ArrayList<Byte>()
                req.onData { buf ->
                    for (b in buf.toByteArray()) chunks.add(b)
                }
                req.onEnd {
                    val bodyStr = chunks.toByteArray().decodeToString()
                    state.requests.add(
                        Wave18CapturedHttpRequest(
                            method = req.method.orEmpty(),
                            url = req.url.orEmpty(),
                            headers = LinkedHashMap(req.headers),
                            bodyText = bodyStr
                        )
                    )
                    res.statusCode = 200
                    res.setHeader("content-type", "application/json")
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
                    window.__w18Te = { done: false };
                    (function () {
                      var enc = new TextEncoder();
                      var encoded = enc.encode('{"ok":false}');
                      var isU8 = encoded instanceof Uint8Array;
                      var hasBuffer = encoded.buffer instanceof ArrayBuffer;
                      var dv = new DataView(encoded.buffer);
                      var origByte0 = encoded[0];
                      dv.setUint8(0, 91);
                      var mutatedByte0 = encoded[0];
                      dv.setUint8(0, origByte0);

                      fetch('/te-post', {
                        method: 'POST',
                        body: enc.encode('{"ok":true}')
                      })
                        .then(function (r) { return r.text(); })
                        .then(function (txt) {
                          window.__w18Te.isU8 = isU8;
                          window.__w18Te.hasBuffer = hasBuffer;
                          window.__w18Te.origByte0 = origByte0;
                          window.__w18Te.mutatedByte0 = mutatedByte0;
                          window.__w18Te.restoredByte0 = encoded[0];
                          window.__w18Te.echo = txt;
                          window.__w18Te.done = true;
                        });
                    })();
                    """.trimIndent()
                )

                pumpUntilDone(runtime, "window.__w18Te.done")
                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w18Te.done").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w18Te.isU8").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w18Te.hasBuffer").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w18Te.origByte0").second).toBe("123")
                expect(runtime.evaluateJavaScript("window.__w18Te.mutatedByte0").second).toBe("91")
                expect(runtime.evaluateJavaScript("window.__w18Te.restoredByte0").second).toBe("123")
                expect(runtime.evaluateJavaScript("window.__w18Te.echo").second).toBe("{\"ok\":true}")

                val posted = state.requests.firstOrNull { it.url == "/te-post" }
                expect(posted != null).toBe(true)
                expect(posted?.method).toBe("POST")
                expect(posted?.bodyText).toBe("{\"ok\":true}")
            } finally {
                try { server.close() } catch (_: Throwable) {}
                try { serverLoop.stop(0) } catch (_: Throwable) {}
                serverJob.cancel()
                runtime.dispose()
            }
        }

        it("requestSupportsBodyConsumersCloneAndBodyUsed", timeoutMs = 15_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave18Runtime(jsErrors = jsErrors)
            try {
                runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://example.test/index.html")
                runtime.evaluateJavaScript(
                    """
                    window.__w18Req = { done: false };
                    (function () {
                      var req = new Request('https://example.test/api', {
                        method: 'POST',
                        headers: { 'content-type': 'application/json' },
                        body: '{"k":42}'
                      });
                      var initialUsed = req.bodyUsed;
                      var cloned = req.clone();
                      var clonedInitialUsed = cloned.bodyUsed;
                      var resp = new Response('{"r":7}', { headers: { 'content-type': 'application/json' } });

                      Promise.all([
                        req.text(),
                        cloned.json(),
                        req.clone().arrayBuffer(),
                        req.clone().blob().then(function (b) {
                          return b.text().then(function (bt) {
                            return { size: b.size, type: b.type, text: bt };
                          });
                        }),
                        req.clone().bytes(),
                        resp.bytes()
                      ]).then(function (res) {
                        window.__w18Req.initialUsed = initialUsed;
                        window.__w18Req.clonedInitialUsed = clonedInitialUsed;
                        window.__w18Req.afterUsed = req.bodyUsed;
                        window.__w18Req.clonedAfterUsed = cloned.bodyUsed;
                        window.__w18Req.textVal = res[0];
                        window.__w18Req.jsonK = res[1].k;
                        window.__w18Req.abByteLen = res[2].byteLength;
                        window.__w18Req.abFirstByte = new Uint8Array(res[2])[0];
                        window.__w18Req.blobSize = res[3].size;
                        window.__w18Req.blobType = res[3].type;
                        window.__w18Req.blobText = res[3].text;
                        window.__w18Req.bytesIsU8 = res[4] instanceof Uint8Array;
                        window.__w18Req.bytesLen = res[4].length;
                        window.__w18Req.bytesFirst = res[4][0];
                        window.__w18Req.respBytesLen = res[5].length;
                        window.__w18Req.respBytesFirst = res[5][0];
                        window.__w18Req.done = true;
                      });
                    })();
                    """.trimIndent()
                )

                pumpUntilDone(runtime, "window.__w18Req.done")
                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w18Req.done").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w18Req.initialUsed").second).toBe("false")
                expect(runtime.evaluateJavaScript("window.__w18Req.clonedInitialUsed").second).toBe("false")
                expect(runtime.evaluateJavaScript("window.__w18Req.afterUsed").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w18Req.clonedAfterUsed").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w18Req.textVal").second).toBe("{\"k\":42}")
                expect(runtime.evaluateJavaScript("window.__w18Req.jsonK").second).toBe("42")
                expect(runtime.evaluateJavaScript("window.__w18Req.abByteLen").second).toBe("8")
                expect(runtime.evaluateJavaScript("window.__w18Req.abFirstByte").second).toBe("123")
                expect(runtime.evaluateJavaScript("window.__w18Req.blobSize").second).toBe("8")
                expect(runtime.evaluateJavaScript("window.__w18Req.blobType").second).toBe("application/json")
                expect(runtime.evaluateJavaScript("window.__w18Req.blobText").second).toBe("{\"k\":42}")
                expect(runtime.evaluateJavaScript("window.__w18Req.bytesIsU8").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w18Req.bytesLen").second).toBe("8")
                expect(runtime.evaluateJavaScript("window.__w18Req.bytesFirst").second).toBe("123")
                expect(runtime.evaluateJavaScript("window.__w18Req.respBytesLen").second).toBe("7")
                expect(runtime.evaluateJavaScript("window.__w18Req.respBytesFirst").second).toBe("123")
            } finally {
                runtime.dispose()
            }
        }

        it("netDiagLogsBodyCtorBodyKeysAndRedactedReqHdrsOnHttp400", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val consoleLogs = ArrayList<String>()
            val runtime = createWave18Runtime(jsErrors = jsErrors, consoleLogs = consoleLogs)
            WebViewKNodeBootstrap.ensureDefaultModulesRegistered()

            val state = Wave18LoopbackState()
            val serverLoop = KNodeEventLoop()
            val server = KNodeHttp.createServer { req, res ->
                val chunks = ArrayList<Byte>()
                req.onData { buf ->
                    for (b in buf.toByteArray()) chunks.add(b)
                }
                req.onEnd {
                    state.requests.add(
                        Wave18CapturedHttpRequest(
                            method = req.method.orEmpty(),
                            url = req.url.orEmpty(),
                            headers = LinkedHashMap(req.headers),
                            bodyText = chunks.toByteArray().decodeToString()
                        )
                    )
                    res.statusCode = 400
                    res.setHeader("content-type", "text/plain")
                    res.end(KNodeBuffer.from("bad request payload"))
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
                    window.__w18Diag = { done: false };
                    (function () {
                      fetch('/err-400', {
                        method: 'POST',
                        headers: {
                          'X-Trace': 'trace-123',
                          'Authorization': 'Bearer super-secret-token',
                          'Cookie': 'session=secret-cookie-val',
                          'Content-Type': 'application/json'
                        },
                        body: { a: 1, b: 'two' }
                      }).then(function (r) {
                        window.__w18Diag.status = r.status;
                        window.__w18Diag.done = true;
                      });
                    })();
                    """.trimIndent()
                )

                pumpUntilDone(runtime, "window.__w18Diag.done")
                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w18Diag.done").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w18Diag.status").second).toBe("400")

                val diagLog = consoleLogs.firstOrNull {
                    it.contains("[NetDiag] fetch-ok") && it.contains("status=400")
                }
                expect(diagLog != null).toBe(true)
                expect(diagLog!!.contains("reqPreview=[object Object]")).toBe(true)
                expect(diagLog.contains("bodyCtor=Object")).toBe(true)
                expect(diagLog.contains("bodyKeys=a,b")).toBe(true)
                expect(diagLog.contains("reqHdrs=")).toBe(true)
                expect(diagLog.contains("x-trace=trace-123")).toBe(true)
                expect(diagLog.contains("authorization=<redacted>")).toBe(true)
                expect(diagLog.contains("cookie=<redacted>")).toBe(true)
                expect(diagLog.contains("super-secret-token")).toBe(false)
                expect(diagLog.contains("secret-cookie-val")).toBe(false)
            } finally {
                try { server.close() } catch (_: Throwable) {}
                try { serverLoop.stop(0) } catch (_: Throwable) {}
                serverJob.cancel()
                runtime.dispose()
            }
        }
    }
