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

private class Wave20CapturedHttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String>,
    val bodyBytes: ByteArray
) {
    val bodyText: String get() = bodyBytes.decodeToString()
}

private class Wave20LoopbackState {
    @Volatile var listenPort: Int = 0
    @Volatile var serverError: Throwable? = null
    val requests = ArrayList<Wave20CapturedHttpRequest>()
}

private fun createWave20Runtime(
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

private fun headerIgnoreCaseWave20(headers: Map<String, String>, name: String): String? =
    headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

private fun pumpUntilDoneWave20(runtime: WebViewWorkerRuntime, doneExpr: String) {
    runBlocking {
        for (i in 0 until 150) {
            runtime.stepPeriodicTick(16f)
            if (runtime.evaluateJavaScript(doneExpr).second == "true") break
            delay(15L)
        }
    }
}

private fun awaitServerReadyWave20(state: Wave20LoopbackState) {
    runBlocking {
        var waitedMs = 0L
        while (state.listenPort == 0 && state.serverError == null && waitedMs < 5_000L) {
            delay(10L)
            waitedMs += 10L
        }
    }
}

private inline fun withWave20LoopbackServer(
    block: (port: Int, state: Wave20LoopbackState) -> Unit
) {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    val state = Wave20LoopbackState()
    val serverLoop = KNodeEventLoop()
    val server = KNodeHttp.createServer { req, res ->
        val chunks = ArrayList<Byte>()
        req.onData { buf ->
            for (b in buf.toByteArray()) chunks.add(b)
        }
        req.onEnd {
            val rawBytes = chunks.toByteArray()
            state.requests.add(
                Wave20CapturedHttpRequest(
                    method = req.method.orEmpty(),
                    url = req.url.orEmpty(),
                    headers = LinkedHashMap(req.headers),
                    bodyBytes = rawBytes
                )
            )
            res.statusCode = 200
            res.setHeader("content-type", "application/octet-stream")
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
        awaitServerReadyWave20(state)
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
val webViewWave20ReadableStreamBodyAndHeadersIterableSuite: JestSuiteNode =
    jestSuite("WebViewWave20ReadableStreamBodyAndHeadersIterableTest") {

        it("fetchPostWithReadableStreamBodyTransmitsDrainedUtf8AndBinaryChunks", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave20Runtime(jsErrors = jsErrors)
            withWave20LoopbackServer { port, state ->
                try {
                    runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "http://127.0.0.1:$port/index.html")
                    runtime.evaluateJavaScript(
                        """
                        window.__w20StreamFetch = { done: false };
                        (function () {
                          var te = new TextEncoder();
                          var startStream = new ReadableStream({
                            start: function (controller) {
                              controller.enqueue(te.encode('{"kind":"start",'));
                              controller.enqueue(te.encode('"ok":true}'));
                              controller.close();
                            }
                          });

                          var pullStep = 0;
                          var pullStream = new ReadableStream({
                            pull: function (controller) {
                              return new Promise(function (resolve) {
                                setTimeout(function () {
                                  if (pullStep === 0) {
                                    controller.enqueue(te.encode('pull-utf8|'));
                                  } else if (pullStep === 1) {
                                    controller.enqueue(new Uint8Array([0x41, 0x42, 0x00, 0x7F, 0x80, 0xFF]));
                                  } else {
                                    controller.close();
                                  }
                                  pullStep++;
                                  resolve();
                                }, 10);
                              });
                            }
                          });

                          Promise.all([
                            fetch('/w20-start', {
                              method: 'POST',
                              headers: { 'Content-Type': 'application/json' },
                              body: startStream
                            }).then(function (r) {
                              window.__w20StreamFetch.startStatus = r.status;
                              return r.text();
                            }),
                            fetch('/w20-pull', {
                              method: 'POST',
                              headers: { 'Content-Type': 'application/octet-stream' },
                              body: pullStream
                            }).then(function (r) {
                              window.__w20StreamFetch.pullStatus = r.status;
                              return r.bytes();
                            })
                          ]).then(function (res) {
                            window.__w20StreamFetch.startEcho = res[0];
                            window.__w20StreamFetch.pullEchoLen = res[1].length;
                            window.__w20StreamFetch.done = true;
                          });
                        })();
                        """.trimIndent()
                    )

                    pumpUntilDoneWave20(runtime, "window.__w20StreamFetch.done")
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(runtime.evaluateJavaScript("window.__w20StreamFetch.done").second).toBe("true")
                    expect(runtime.evaluateJavaScript("window.__w20StreamFetch.startStatus").second).toBe("200")
                    expect(runtime.evaluateJavaScript("window.__w20StreamFetch.pullStatus").second).toBe("200")
                    expect(runtime.evaluateJavaScript("window.__w20StreamFetch.startEcho").second)
                        .toBe("{\"kind\":\"start\",\"ok\":true}")
                    expect(runtime.evaluateJavaScript("window.__w20StreamFetch.pullEchoLen").second).toBe("16")

                    val startReq = state.requests.firstOrNull { it.url == "/w20-start" }
                    expect(startReq != null).toBe(true)
                    expect(startReq?.method).toBe("POST")
                    expect(startReq?.bodyText).toBe("{\"kind\":\"start\",\"ok\":true}")
                    expect(startReq?.bodyText?.contains("[object Object]")).toBe(false)

                    val pullReq = state.requests.firstOrNull { it.url == "/w20-pull" }
                    expect(pullReq != null).toBe(true)
                    expect(pullReq?.method).toBe("POST")
                    val expectedPullBytes = "pull-utf8|".encodeToByteArray() +
                        byteArrayOf(0x41, 0x42, 0x00, 0x7F, 0x80.toByte(), 0xFF.toByte())
                    expect(pullReq?.bodyBytes?.toList()).toEqual(expectedPullBytes.toList())
                } finally {
                    runtime.dispose()
                }
            }
        }

        it("fetchWithRequestWrappingReadableStreamAndRequestConsumers", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave20Runtime(jsErrors = jsErrors)
            withWave20LoopbackServer { port, state ->
                try {
                    runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "http://127.0.0.1:$port/index.html")
                    runtime.evaluateJavaScript(
                        """
                        window.__w20ReqStream = { done: false };
                        (function () {
                          var te = new TextEncoder();
                          var fetchStream = new ReadableStream({
                            start: function (ctrl) {
                              ctrl.enqueue(te.encode('req-stream-'));
                              ctrl.enqueue(te.encode('payload'));
                              ctrl.close();
                            }
                          });
                          var reqForFetch = new Request('/w20-req-fetch', {
                            method: 'POST',
                            headers: { 'Content-Type': 'text/plain' },
                            body: fetchStream
                          });

                          var jsonStream = new ReadableStream({
                            start: function (ctrl) {
                              ctrl.enqueue(te.encode('{"msg":"ok","n":42}'));
                              ctrl.close();
                            }
                          });
                          var reqJson = new Request('/w20-req-json', {
                            method: 'POST',
                            body: jsonStream
                          });

                          var bytesStream = new ReadableStream({
                            start: function (ctrl) {
                              ctrl.enqueue(new Uint8Array([10, 20]));
                              ctrl.enqueue(new Uint8Array([30, 40]));
                              ctrl.close();
                            }
                          });
                          var reqBytes = new Request('/w20-req-bytes', {
                            method: 'POST',
                            body: bytesStream
                          });

                          var badJsonStream = new ReadableStream({
                            start: function (ctrl) {
                              ctrl.enqueue(te.encode('{not-valid-json'));
                              ctrl.close();
                            }
                          });
                          var reqBadJson = new Request('/w20-req-bad-json', {
                            method: 'POST',
                            body: badJsonStream
                          });

                          Promise.all([
                            fetch(reqForFetch).then(function (r) {
                              window.__w20ReqStream.fetchStatus = r.status;
                              return r.text();
                            }),
                            reqJson.json(),
                            reqBytes.bytes(),
                            reqBadJson.json().then(
                              function () { return 'unexpected-resolve'; },
                              function (err) { return err && err.name ? err.name : 'rejected'; }
                            )
                          ]).then(function (res) {
                            window.__w20ReqStream.fetchEcho = res[0];
                            window.__w20ReqStream.jsonMsg = res[1].msg;
                            window.__w20ReqStream.jsonN = res[1].n;
                            window.__w20ReqStream.jsonBodyUsed = reqJson.bodyUsed;
                            window.__w20ReqStream.bytesList = Array.from(res[2]).join(',');
                            window.__w20ReqStream.bytesBodyUsed = reqBytes.bodyUsed;
                            window.__w20ReqStream.badJsonErr = res[3];
                            window.__w20ReqStream.done = true;
                          });
                        })();
                        """.trimIndent()
                    )

                    pumpUntilDoneWave20(runtime, "window.__w20ReqStream.done")
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(runtime.evaluateJavaScript("window.__w20ReqStream.done").second).toBe("true")
                    expect(runtime.evaluateJavaScript("window.__w20ReqStream.fetchStatus").second).toBe("200")
                    expect(runtime.evaluateJavaScript("window.__w20ReqStream.fetchEcho").second).toBe("req-stream-payload")
                    expect(runtime.evaluateJavaScript("window.__w20ReqStream.jsonMsg").second).toBe("ok")
                    expect(runtime.evaluateJavaScript("window.__w20ReqStream.jsonN").second).toBe("42")
                    expect(runtime.evaluateJavaScript("window.__w20ReqStream.jsonBodyUsed").second).toBe("true")
                    expect(runtime.evaluateJavaScript("window.__w20ReqStream.bytesList").second).toBe("10,20,30,40")
                    expect(runtime.evaluateJavaScript("window.__w20ReqStream.bytesBodyUsed").second).toBe("true")
                    expect(runtime.evaluateJavaScript("window.__w20ReqStream.badJsonErr").second).toBe("SyntaxError")

                    val captured = state.requests.firstOrNull { it.url == "/w20-req-fetch" }
                    expect(captured != null).toBe(true)
                    expect(captured?.method).toBe("POST")
                    expect(captured?.bodyText).toBe("req-stream-payload")
                } finally {
                    runtime.dispose()
                }
            }
        }

        it("responseConstructedFromReadableStreamExposesBodyAndDrainsConsumers", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave20Runtime(jsErrors = jsErrors)
            try {
                runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://example.test/resp-stream.html")
                runtime.evaluateJavaScript(
                    """
                    window.__w20RespStream = { done: false };
                    (function () {
                      var te = new TextEncoder();
                      var stream1 = new ReadableStream({
                        start: function (ctrl) {
                          ctrl.enqueue(te.encode('{"hello":'));
                          ctrl.enqueue(te.encode('"stream-resp"}'));
                          ctrl.close();
                        }
                      });
                      var resp1 = new Response(stream1, {
                        status: 201,
                        headers: { 'Content-Type': 'application/json' }
                      });
                      window.__w20RespStream.sameBodyRef = (resp1.body === stream1);
                      var cloned1 = resp1.clone();

                      var stream2 = new ReadableStream({
                        pull: function (ctrl) {
                          return new Promise(function (resolve) {
                            setTimeout(function () {
                              ctrl.enqueue(te.encode('async-text-body'));
                              ctrl.close();
                              resolve();
                            }, 10);
                          });
                        }
                      });
                      var resp2 = new Response(stream2);

                      Promise.all([
                        resp1.json(),
                        cloned1.bytes(),
                        resp2.text()
                      ]).then(function (res) {
                        window.__w20RespStream.jsonHello = res[0].hello;
                        window.__w20RespStream.clonedLen = res[1].length;
                        window.__w20RespStream.clonedStr = new TextDecoder().decode(res[1]);
                        window.__w20RespStream.resp1Used = resp1.bodyUsed;
                        window.__w20RespStream.clonedUsed = cloned1.bodyUsed;
                        window.__w20RespStream.resp2Text = res[2];
                        window.__w20RespStream.resp1Status = resp1.status;
                        window.__w20RespStream.done = true;
                      });
                    })();
                    """.trimIndent()
                )

                pumpUntilDoneWave20(runtime, "window.__w20RespStream.done")
                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w20RespStream.done").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w20RespStream.sameBodyRef").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w20RespStream.resp1Status").second).toBe("201")
                expect(runtime.evaluateJavaScript("window.__w20RespStream.jsonHello").second).toBe("stream-resp")
                expect(runtime.evaluateJavaScript("window.__w20RespStream.clonedStr").second)
                    .toBe("{\"hello\":\"stream-resp\"}")
                expect(runtime.evaluateJavaScript("window.__w20RespStream.clonedLen").second).toBe("23")
                expect(runtime.evaluateJavaScript("window.__w20RespStream.resp1Used").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w20RespStream.clonedUsed").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w20RespStream.resp2Text").second).toBe("async-text-body")
            } finally {
                runtime.dispose()
            }
        }

        it("headersConstructorAcceptsMapAndIterableEntries", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave20Runtime(jsErrors = jsErrors)
            withWave20LoopbackServer { port, state ->
                try {
                    runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "http://127.0.0.1:$port/index.html")
                    runtime.evaluateJavaScript(
                        """
                        window.__w20Headers = { done: false };
                        (function () {
                          var m = new Map([
                            ['X-One', '1'],
                            ['Content-Type', 'application/json']
                          ]);
                          var h1 = new Headers(m);
                          var h2 = new Headers(h1.entries());

                          window.__w20Headers.h1XOne = h1.get('x-one');
                          window.__w20Headers.h1Ct = h1.get('content-type');
                          window.__w20Headers.h2XOne = h2.get('x-one');
                          window.__w20Headers.h2Ct = h2.get('content-type');

                          Promise.all([
                            fetch('/w20-hdrs-map', { method: 'GET', headers: h1 }),
                            fetch('/w20-hdrs-entries', { method: 'GET', headers: h2 })
                          ]).then(function (res) {
                            window.__w20Headers.s1 = res[0].status;
                            window.__w20Headers.s2 = res[1].status;
                            window.__w20Headers.done = true;
                          });
                        })();
                        """.trimIndent()
                    )

                    pumpUntilDoneWave20(runtime, "window.__w20Headers.done")
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(runtime.evaluateJavaScript("window.__w20Headers.done").second).toBe("true")
                    expect(runtime.evaluateJavaScript("window.__w20Headers.h1XOne").second).toBe("1")
                    expect(runtime.evaluateJavaScript("window.__w20Headers.h1Ct").second).toBe("application/json")
                    expect(runtime.evaluateJavaScript("window.__w20Headers.h2XOne").second).toBe("1")
                    expect(runtime.evaluateJavaScript("window.__w20Headers.h2Ct").second).toBe("application/json")
                    expect(runtime.evaluateJavaScript("window.__w20Headers.s1").second).toBe("200")
                    expect(runtime.evaluateJavaScript("window.__w20Headers.s2").second).toBe("200")

                    val reqMap = state.requests.firstOrNull { it.url == "/w20-hdrs-map" }
                    expect(reqMap != null).toBe(true)
                    expect(headerIgnoreCaseWave20(reqMap!!.headers, "x-one")).toBe("1")
                    expect(headerIgnoreCaseWave20(reqMap.headers, "content-type")).toBe("application/json")

                    val reqEntries = state.requests.firstOrNull { it.url == "/w20-hdrs-entries" }
                    expect(reqEntries != null).toBe(true)
                    expect(headerIgnoreCaseWave20(reqEntries!!.headers, "x-one")).toBe("1")
                    expect(headerIgnoreCaseWave20(reqEntries.headers, "content-type")).toBe("application/json")
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
