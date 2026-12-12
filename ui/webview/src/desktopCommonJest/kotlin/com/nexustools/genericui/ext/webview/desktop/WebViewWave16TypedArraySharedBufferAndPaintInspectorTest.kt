package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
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

private class LoopbackCaptureState {
    @Volatile var listenPort: Int = 0
    @Volatile var capturedPostBytes: ByteArray? = null
    @Volatile var serverError: Throwable? = null
}

private fun createWave16Runtime(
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

@JestSuite
val webViewWave16TypedArraySharedBufferAndPaintInspectorSuite: JestSuiteNode =
    jestSuite("WebViewWave16TypedArraySharedBufferAndPaintInspectorTest") {

        it("sharedArrayBufferIdentityAndAliasedDataViewTypedArrayViewsStayInSync", timeoutMs = 15_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave16Runtime(jsErrors = jsErrors)
            try {
                runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://wave16-buf.test/index.html")
                val res = runtime.evaluateJavaScript(
                    """
                    (function () {
                      var u8 = new Uint8Array(8);
                      var sameBuf = (u8.buffer === u8.buffer);
                      var isViewU8 = ArrayBuffer.isView(u8);
                      var isViewAb = ArrayBuffer.isView(u8.buffer);
                      var dv = new DataView(u8.buffer);
                      var isViewDv = ArrayBuffer.isView(dv);

                      dv.setUint32(0, 0x11223344, true);
                      var dvMutatedU8 = (u8[0] === 0x44 && u8[1] === 0x33 && u8[2] === 0x22 && u8[3] === 0x11);

                      var u32 = new Uint32Array(u8.buffer);
                      u32[1] = 0xDEADBEEF;
                      var u32MutatedU8 = (u8[4] === 0xEF && u8[5] === 0xBE && u8[6] === 0xAD && u8[7] === 0xDE);
                      var u32MutatedDv = (dv.getUint32(4, true) === 0xDEADBEEF);
                      var sharedBufAlias = (u32.buffer === u8.buffer);

                      var iterVals = [];
                      for (var v of u32) iterVals.push(v);
                      var arrFromU32 = Array.from(u32);

                      // Overlap .set() test via live subarray
                      var s = new Uint8Array([10, 20, 30, 40]);
                      s.set(s.subarray(0, 3), 1);
                      var setOverlapOk = (s[0] === 10 && s[1] === 10 && s[2] === 20 && s[3] === 30);

                      return [
                        sameBuf,
                        isViewU8,
                        !isViewAb,
                        isViewDv,
                        (u8 instanceof Uint8Array),
                        (u32 instanceof Uint32Array),
                        dvMutatedU8,
                        u32MutatedU8,
                        u32MutatedDv,
                        sharedBufAlias,
                        iterVals.length === 2 && iterVals[0] === 0x11223344 && iterVals[1] === 0xDEADBEEF,
                        arrFromU32.length === 2 && arrFromU32[1] === 0xDEADBEEF,
                        setOverlapOk
                      ].join('|');
                    })();
                    """.trimIndent()
                )
                expect(jsErrors).toEqual(emptyList<String>())
                expect(res.second).toEqual("true|true|true|true|true|true|true|true|true|true|true|true|true")
            } finally {
                runtime.dispose()
            }
        }

        it("subarraySharesBufferAndFetchPostSendsOnlySubarrayByteRange", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val consoleLogs = ArrayList<String>()
            val runtime = createWave16Runtime(jsErrors = jsErrors, consoleLogs = consoleLogs)
            WebViewKNodeBootstrap.ensureDefaultModulesRegistered()

            val state = LoopbackCaptureState()
            val serverLoop = KNodeEventLoop()
            val server = KNodeHttp.createServer { req, res ->
                val chunks = ArrayList<Byte>()
                req.onData { buf ->
                    for (b in buf.toByteArray()) chunks.add(b)
                }
                req.onEnd {
                    val received = chunks.toByteArray()
                    state.capturedPostBytes = received
                    res.statusCode = 200
                    res.setHeader("content-type", "application/octet-stream")
                    res.end(KNodeBuffer.wrap(received))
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

                val baseUrl = "http://127.0.0.1:$port/index.html"
                runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", baseUrl)

                val jsRes = runtime.evaluateJavaScript(
                    """
                    window.__subPost = { done: false };
                    (function () {
                      var u8 = new Uint8Array([0x10, 0x20, 0x30, 0x40, 0x50, 0x60, 0x70, 0x80]);
                      var sub = u8.subarray(2, 6);
                      var sliceCopy = u8.slice(2, 6);

                      var subMetaOk = (sub.byteOffset === 2 && sub.byteLength === 4 && sub.length === 4 &&
                        sub.buffer === u8.buffer && (sub instanceof Uint8Array));

                      sub[0] = 0xAA;
                      var liveMutateOk = (u8[2] === 0xAA && sub[0] === 0xAA);

                      sliceCopy[0] = 0xFF;
                      var sliceDetachedOk = (u8[2] === 0xAA && sliceCopy[0] === 0xFF && sliceCopy.buffer !== u8.buffer);

                      window.__subPost.viewChecksOk = (subMetaOk && liveMutateOk && sliceDetachedOk);

                      fetch('http://127.0.0.1:$port/upload', {
                        method: 'POST',
                        headers: { 'Content-Type': 'application/octet-stream' },
                        body: sub
                      }).then(function (resp) {
                        return resp.arrayBuffer();
                      }).then(function (ab) {
                        var echoed = new Uint8Array(ab);
                        window.__subPost.echoLen = echoed.length;
                        window.__subPost.echoBytes = Array.from(echoed).join(',');
                        window.__subPost.done = true;
                      });
                      return 'started';
                    })();
                    """.trimIndent()
                )
                expect(jsErrors).toEqual(emptyList<String>())
                expect(jsRes.first).toBe(true)
                expect(jsRes.second).toBe("started")

                runBlocking {
                    for (i in 0 until 100) {
                        runtime.stepPeriodicTick(16f)
                        if (runtime.evaluateJavaScript("window.__subPost.done").second == "true") break
                        delay(15L)
                    }
                }

                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__subPost.viewChecksOk").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__subPost.done").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__subPost.echoLen").second).toBe("4")
                expect(runtime.evaluateJavaScript("window.__subPost.echoBytes").second).toBe("170,64,80,96")
                expect(state.capturedPostBytes?.toList()).toEqual(listOf(0xAA.toByte(), 0x40.toByte(), 0x50.toByte(), 0x60.toByte()))
            } finally {
                try {
                    server.close()
                } catch (_: Throwable) {
                }
                try {
                    serverLoop.stop(0)
                } catch (_: Throwable) {
                }
                serverJob.cancel()
                runtime.dispose()
            }
        }

        it("fetchStreamReaderYieldsFullUint8ArrayWithProtoAndSubarray", timeoutMs = 15_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave16Runtime(jsErrors = jsErrors)
            try {
                val payload = byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x05)
                runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://wave16-stream.test/index.html")
                runtime.engine.resourceLoader.customFetcher = { rawUrl, _ ->
                    if (rawUrl == "https://wave16-stream.test/bin") {
                        WebResourceResult(
                            url = rawUrl,
                            status = 200,
                            statusText = "OK",
                            mimeType = "application/octet-stream",
                            headers = mapOf("content-type" to "application/octet-stream"),
                            bytes = payload
                        )
                    } else null
                }

                runtime.evaluateJavaScript(
                    """
                    window.__streamRes = { done: false };
                    fetch('https://wave16-stream.test/bin').then(function (resp) {
                      var reader = resp.body.getReader();
                      return reader.read();
                    }).then(function (chunk) {
                      var v = chunk.value;
                      var sub = v.subarray(1, 3);
                      window.__streamRes.isU8 = (v instanceof Uint8Array);
                      window.__streamRes.byteLen = v.byteLength;
                      window.__streamRes.byteOffset = v.byteOffset;
                      window.__streamRes.bufByteLen = v.buffer.byteLength;
                      window.__streamRes.isView = ArrayBuffer.isView(v);
                      window.__streamRes.subOk = (sub.byteOffset === 1 && sub.byteLength === 2 && sub[0] === 2 && sub[1] === 3);
                      window.__streamRes.done = true;
                    });
                    """.trimIndent()
                )

                for (i in 0 until 20) {
                    runtime.stepPeriodicTick(16f)
                    if (runtime.evaluateJavaScript("window.__streamRes.done").second == "true") break
                }

                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__streamRes.done").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__streamRes.isU8").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__streamRes.byteLen").second).toBe(payload.size.toString())
                expect(runtime.evaluateJavaScript("window.__streamRes.byteOffset").second).toBe("0")
                expect(runtime.evaluateJavaScript("window.__streamRes.bufByteLen").second).toBe(payload.size.toString())
                expect(runtime.evaluateJavaScript("window.__streamRes.isView").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__streamRes.subOk").second).toBe("true")
            } finally {
                runtime.dispose()
            }
        }

        it("inspectPaintPathAtReportsRenderedPixelAndAncestorChain", timeoutMs = 15_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave16Runtime(initialWidth = 400, initialHeight = 300, jsErrors = jsErrors)
            try {
                val html = """
                    <!DOCTYPE html>
                    <html>
                    <head>
                      <style>
                        body { margin: 0; background-color: #102030; }
                        .outer { width: 200px; height: 150px; background-color: #224466; position: relative; }
                        .inner { width: 100px; height: 80px; background-color: #e11d48; position: absolute; left: 10px; top: 10px; }
                        .sibling-under { width: 100px; height: 80px; background-color: #16a34a; position: absolute; left: 10px; top: 10px; }
                      </style>
                    </head>
                    <body>
                      <div class="outer">
                        <div class="sibling-under"></div>
                        <div class="inner"></div>
                      </div>
                    </body>
                    </html>
                """.trimIndent()

                runtime.loadHtml(html, "https://wave16-paint.test/index.html")
                val tiles = runtime.engine.renderAndConsumeDirtyTiles(fullFrame = true)
                expect(tiles.isNotEmpty()).toBe(true)

                val directReport = runtime.engine.inspectPaintPathAt(30, 30)
                expect(directReport.contains("pt=(30,30)")).toBe(true)
                expect(directReport.contains("px=rgba(225,29,72,255)")).toBe(true)
                expect(directReport.contains("cls=inner")).toBe(true)
                expect(directReport.contains("cls=outer")).toBe(true)
                expect(directReport.contains("sib[1]")).toBe(true)
                expect(directReport.contains("cls=sibling-under")).toBe(true)
                expect(directReport.length <= 2000).toBe(true)

                val jsReport = runtime.evaluateJavaScript("window.__genericuiInspectPaintAt(30, 30)")
                expect(jsErrors).toEqual(emptyList<String>())
                expect(jsReport.first).toBe(true)
                expect(jsReport.second).toEqual(directReport)
            } finally {
                runtime.dispose()
            }
        }
    }
