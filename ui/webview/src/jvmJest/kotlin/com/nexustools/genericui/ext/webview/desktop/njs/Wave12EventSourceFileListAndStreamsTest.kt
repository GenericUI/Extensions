package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

private fun createWave12NetRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    storageEnabled: Boolean = true,
    workersEnabled: Boolean = true
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_STORAGE to storageEnabled,
            WebViewCapabilities.FEATURE_WORKERS to workersEnabled
        ),
        userAgentOverride = "Wave12Agent/1.0",
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { jsErrors.add(it) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

private fun pumpWave12Net(runtime: WebViewWorkerRuntime, expr: String, maxRounds: Int = 120) {
    for (i in 0 until maxRounds) {
        runtime.stepPeriodicTick(20f)
        runBlocking { delay(10L) }
        if (runtime.evaluateJavaScript(expr).second == "true") break
    }
}

@JestSuite
val wave12EventSourceFileListAndStreamsSuite: JestSuiteNode = jestSuite("Wave12EventSourceFileListAndStreamsTest") {

    it("covers NjsEventSourceAndBeaconBridge over live loopback HTTP SSE + sendBeacon + data URLs and error paths", timeoutMs = 25_000L) {
        val serverRunning = AtomicBoolean(true)
        val sseAttempts = AtomicInteger(0)
        val beaconCount = AtomicInteger(0)
        val receivedPaths = CopyOnWriteArrayList<String>()
        val lastEventHeaders = CopyOnWriteArrayList<String>()
        val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val port = server.localPort

        val serverThread = Thread {
            while (serverRunning.get()) {
                val sock = try {
                    server.accept()
                } catch (_: SocketException) {
                    break
                } catch (_: Throwable) {
                    break
                }
                try {
                    sock.soTimeout = 3_000
                    val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
                    val reqLine = reader.readLine() ?: continue
                    val headers = LinkedHashMap<String, String>()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        val colon = line.indexOf(':')
                        if (colon > 0) {
                            headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                        }
                    }
                    val contentLen = headers["content-length"]?.toIntOrNull() ?: 0
                    if (contentLen > 0) {
                        val buf = CharArray(contentLen)
                        var read = 0
                        while (read < contentLen) {
                            val r = reader.read(buf, read, contentLen - read)
                            if (r <= 0) break
                            read += r
                        }
                    }
                    val parts = reqLine.split(' ')
                    val path = parts.getOrNull(1).orEmpty()
                    receivedPaths.add("${parts.getOrNull(0)} $path")
                    headers["last-event-id"]?.let { lastEventHeaders.add(it) }

                    val out = sock.getOutputStream()
                    when {
                        path.startsWith("/sse-404") -> {
                            out.write("HTTP/1.1 404 Not Found\r\nContent-Type: text/plain\r\nContent-Length: 3\r\nConnection: close\r\n\r\nerr".toByteArray())
                            out.flush()
                        }
                        path.startsWith("/sse") -> {
                            val attempt = sseAttempts.incrementAndGet()
                            if (attempt == 1) {
                                out.write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nCache-Control: no-cache\r\nConnection: close\r\n\r\n".toByteArray())
                                out.flush()
                                // Chunk 1 ends with \r; Chunk 2 starts with \n to exercise lastEndedWithCr + BOM stripping
                                out.write("\uFEFF: comment\nid: 7\revent: custom\rdata: hello\r".toByteArray())
                                out.flush()
                                Thread.sleep(15)
                                out.write("\ndata: world\n\nno-colon-line\nretry: 15\n\n".toByteArray())
                                out.flush()
                            } else {
                                out.write("HTTP/1.1 404 Not Found\r\nContent-Type: text/event-stream\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                                out.flush()
                            }
                        }
                        path.startsWith("/beacon") -> {
                            beaconCount.incrementAndGet()
                            out.write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok".toByteArray())
                            out.flush()
                        }
                        else -> {
                            out.write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok".toByteArray())
                            out.flush()
                        }
                    }
                } catch (_: Throwable) {
                } finally {
                    try { sock.close() } catch (_: Throwable) {}
                }
            }
        }.apply { isDaemon = true; start() }

        val jsErrors = ArrayList<String>()
        val runtime = createWave12NetRuntime(jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html><body><script>
                    window.__w12SseDone = false;
                    window.__w12SseRes = {
                        ctorErrs: 0,
                        dataMsg: "",
                        dataErr: false,
                        schemeErr: false,
                        openCount: 0,
                        customData: "",
                        customId: "",
                        fatal404Closed: false,
                        beaconTrue: false,
                        beaconEmptyTrue: false,
                        beaconBadScheme: false,
                        beaconRsThrew: false,
                        beaconNoArgThrew: false
                    };
                    try { new EventSource(); } catch (e) { window.__w12SseRes.ctorErrs++; }
                    try { new EventSource("ftp://invalid.test/s"); } catch (e) { window.__w12SseRes.ctorErrs++; }

                    var esData = new EventSource("data:text/event-stream,data:%20fromdata%0A%0A");
                    esData.onmessage = function(ev) {
                        window.__w12SseRes.dataMsg = ev.data;
                    };
                    esData.addEventListener("message", function(ev) {
                        window.__w12SseRes.dataMsg = ev.data;
                        esData.close();
                    });

                    var esBadData = new EventSource("data:invalid_no_comma");
                    esBadData.addEventListener("error", function() {
                        window.__w12SseRes.dataErr = esBadData.readyState === 2;
                    });

                    var es404 = new EventSource("http://127.0.0.1:$port/sse-404");
                    es404.addEventListener("error", function() {
                        if (es404.readyState === EventSource.CLOSED) {
                            window.__w12SseRes.fatal404Closed = true;
                        }
                    });

                    var esLive = new EventSource("http://127.0.0.1:$port/sse", { withCredentials: true });
                    esLive.onopen = function() {};
                    esLive.addEventListener("open", function() { window.__w12SseRes.openCount++; });
                    esLive.addEventListener("custom", function(ev) {
                        window.__w12SseRes.customData = ev.data;
                        window.__w12SseRes.customId = ev.lastEventId;
                    });
                    esLive.addEventListener("error", function() {
                        if (esLive.readyState === EventSource.CLOSED) {
                            window.__w12SseDone = true;
                        }
                    });

                    var fd = new FormData();
                    fd.append("f", new File(["abc"], "b.txt", { type: "text/plain" }));
                    fd.append("k", "v");
                    window.__w12SseRes.beaconTrue = navigator.sendBeacon("http://127.0.0.1:$port/beacon", fd);
                    window.__w12SseRes.beaconEmptyTrue = navigator.sendBeacon("http://127.0.0.1:$port/beacon", null);
                    window.__w12SseRes.beaconBadScheme = navigator.sendBeacon("ftp://127.0.0.1:$port/beacon", "x");
                    try { navigator.sendBeacon(); } catch (e) { window.__w12SseRes.beaconNoArgThrew = true; }
                    try { navigator.sendBeacon("http://127.0.0.1:$port/beacon", new ReadableStream()); } catch (e) { window.__w12SseRes.beaconRsThrew = true; }
                </script></body></html>
            """.trimIndent()

            runtime.loadHtml(html, "http://127.0.0.1:$port/index.html")
            pumpWave12Net(runtime, "window.__w12SseDone && window.__w12SseRes.fatal404Closed && window.__w12SseRes.dataErr")
            // Give async sendBeacon a brief moment to complete
            for (i in 0 until 25) {
                if (beaconCount.get() >= 2) break
                runBlocking { delay(20L) }
            }

            val (_, summary) = runtime.evaluateJavaScript(
                "[__w12SseRes.ctorErrs, __w12SseRes.dataMsg, __w12SseRes.dataErr, __w12SseRes.openCount > 0, __w12SseRes.customData.replace('\\n', '/'), __w12SseRes.customId, __w12SseRes.fatal404Closed, __w12SseRes.beaconTrue, __w12SseRes.beaconEmptyTrue, __w12SseRes.beaconBadScheme, __w12SseRes.beaconNoArgThrew, __w12SseRes.beaconRsThrew].join('|')"
            )
            expect(summary).toEqual("2|fromdata|true|true|hello/world|7|true|true|true|false|true|true")
            expect(lastEventHeaders.contains("7")).toBe(true)
            expect(beaconCount.get() >= 2).toBe(true)
            expect(jsErrors.isEmpty()).toBe(true)
        } finally {
            serverRunning.set(false)
            try { server.close() } catch (_: Throwable) {}
            try { serverThread.join(2_000L) } catch (_: Throwable) {}
            runtime.dispose()
        }
    }

    it("covers WebFileListBuilder, NjsWritableStreamBridge, and NjsNetworkAndHostBridge error and stream paths", timeoutMs = 20_000L) {
        val tempFile = Files.createTempFile("w12-blob-", ".txt")
        Files.writeString(tempFile, "file-bytes")
        val jsErrors = ArrayList<String>()
        val runtime = createWave12NetRuntime(jsErrors)
        try {
            // WebFileListBuilder direct checks (when UI loop inactive -> empty array, non-open -> null)
            expect(WebFileListBuilder.handleHostFileChooserRequest("other", null) == null).toBe(true)
            val emptyChoice = WebFileListBuilder.handleHostFileChooserRequest(WebFileListBuilder.CMD_OPEN, null)
            expect(emptyChoice?.arrayElements?.isEmpty() == true).toBe(true)

            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                if (reqUrl.endsWith("/throws")) throw RuntimeException("net boom")
                WebResourceResult(reqUrl, 200, "OK", "text/plain", bytes = "hello-net".encodeToByteArray())
            }

            val html = """
                <!DOCTYPE html>
                <html><body><script>
                    window.__w12StreamDone = false;
                    var errs = 0;
                    var asyncErrs = 0;
                    function mustThrow(fn) { try { fn(); } catch (e) { errs++; } }

                    // WritableStream & TransformStream error paths
                    mustThrow(function() { new CountQueuingStrategy(); });
                    mustThrow(function() { new CountQueuingStrategy({}); });
                    mustThrow(function() { new ByteLengthQueuingStrategy(); });
                    mustThrow(function() { new ByteLengthQueuingStrategy({}); });
                    var bls = new ByteLengthQueuingStrategy({ highWaterMark: 4 });
                    var bl1 = bls.size({ byteLength: 3 });
                    var blUndef = bls.size({});
                    mustThrow(function() { new WritableStreamDefaultController(); });
                    mustThrow(function() { new WritableStreamDefaultWriter({}); });
                    mustThrow(function() { new WritableStream({ type: "bytes" }); });
                    mustThrow(function() { new WritableStream({}, { highWaterMark: -1 }); });
                    mustThrow(function() { new TransformStreamDefaultController(); });
                    mustThrow(function() { new TransformStream({ readableType: "bytes" }); });
                    mustThrow(function() { new TransformStream({ writableType: "bytes" }); });

                    var ws0 = new WritableStream({}, { highWaterMark: 0 });
                    var w0 = ws0.getWriter();
                    mustThrow(function() { ws0.getWriter(); });
                    var lockRejCount = 0;
                    ws0.close().catch(function() { lockRejCount++; });
                    ws0.abort("x").catch(function() { lockRejCount++; });
                    w0.releaseLock();
                    mustThrow(function() { return w0.desiredSize; });
                    w0.ready.catch(function() { lockRejCount++; });
                    w0.closed.catch(function() { lockRejCount++; });
                    w0.write("a").catch(function() { lockRejCount++; });
                    w0.close().catch(function() { lockRejCount++; });
                    w0.abort("a").catch(function() { lockRejCount++; });

                    // Write reject + close reject + start error + bad size
                    var wsBadStart = new WritableStream({ start() { throw new Error("startBoom"); } });
                    var wBad = wsBadStart.getWriter();
                    wBad.ready.catch(function() { lockRejCount++; });
                    wBad.closed.catch(function() { lockRejCount++; });
                    wBad.write("x").catch(function() { lockRejCount++; });
                    wBad.close().catch(function() { lockRejCount++; });

                    var wsFailWrite = new WritableStream({
                        write() { return Promise.reject(new Error("wFail")); },
                        abort() { return Promise.reject(new Error("aFail")); }
                    });
                    var wFail = wsFailWrite.getWriter();
                    wFail.ready.catch(function() { lockRejCount++; });
                    wFail.closed.catch(function() { lockRejCount++; });
                    wFail.write("y").catch(function() { lockRejCount++; });

                    var wsFailClose = new WritableStream({
                        close() { throw new Error("cFail"); }
                    });
                    var wFailClose = wsFailClose.getWriter();
                    wFailClose.ready.catch(function() { lockRejCount++; });
                    wFailClose.closed.catch(function() { lockRejCount++; });
                    wFailClose.close().catch(function() { lockRejCount++; });

                    var wsBadSize = new WritableStream({}, { highWaterMark: 1, size() { return -5; } });
                    var wBadSize = wsBadSize.getWriter();
                    wBadSize.ready.catch(function() { lockRejCount++; });
                    wBadSize.closed.catch(function() { lockRejCount++; });
                    wBadSize.write("z").catch(function() { lockRejCount++; });

                    // TransformStream controller + error paths
                    var ts = new TransformStream({
                        start(c) { window.__tsDs = c.desiredSize; },
                        transform(chunk, c) {
                            if (chunk === "term") { c.terminate(); return; }
                            if (chunk === "err") { c.error("tsErr"); return; }
                            c.enqueue(chunk);
                        },
                        flush() { return Promise.reject("flushErr"); }
                    });
                    var tw = ts.writable.getWriter();
                    var tr = ts.readable.getReader();
                    tw.ready.catch(function() { lockRejCount++; });
                    tw.closed.catch(function() { lockRejCount++; });
                    tr.closed.catch(function() { lockRejCount++; });
                    tw.write("ok").catch(function() {});
                    tr.read().then(function(r) { window.__tsReadVal = r.value; }).catch(function() {});
                    tw.write("term").catch(function() { lockRejCount++; });
                    tw.close().catch(function() { lockRejCount++; });

                    // Blob array-like parts
                    var blb = new Blob({ length: 1, 0: new Uint8Array([65, 66]) }, { type: "text/plain" });

                    // Fetch / Request / Response / XHR error paths
                    var lockedRs = new ReadableStream({ start() {} });
                    lockedRs.getReader();
                    fetch("https://w12-net.test/a", { method: "POST", body: lockedRs }).catch(function() { lockRejCount++; });
                    var usedReq = new Request("https://w12-net.test/a", {
                        method: "POST",
                        body: new ReadableStream({ start(c) { c.enqueue("hi"); c.close(); } })
                    });
                    usedReq.text().then(function() {
                        try { usedReq.clone(); } catch (e) { asyncErrs++; }
                    });
                    var respC = new Response(new ReadableStream({ start(c) { c.enqueue("resp-body"); c.close(); } }));
                    respC.text().then(function() {
                        try { respC.clone(); } catch (e) { asyncErrs++; }
                    });
                    var respCancel = new Response(new ReadableStream({ start(c) { c.enqueue("a"); } }));
                    respCancel.body.cancel().catch(function() {});

                    var ac = new AbortController();
                    ac.abort();
                    fetch("https://w12-net.test/ok", { signal: ac.signal }).catch(function() { lockRejCount++; });
                    fetch("https://other.test/ok", { mode: "same-origin" }).catch(function() { lockRejCount++; });
                    fetch("https://w12-net.test/throws").catch(function() { lockRejCount++; });
                    mustThrow(function() { new XMLHttpRequestUpload(); });

                    var xhr = new XMLHttpRequest();
                    xhr.open("GET", "https://w12-net.test/ok");
                    xhr.responseType = "arraybuffer";
                    xhr.onload = function() {
                        window.__xhrAbLen = xhr.response ? xhr.response.byteLength : -1;
                        window.__w12StreamDone = true;
                    };
                    xhr.send();
                    window.postMessage("msg", "https://mismatch.test");

                    window.__w12StreamRes = { errs: errs, bl1: bl1, blUndef: blUndef === undefined, blbSize: blb.size };
                    window.__asyncErrs = function() { return asyncErrs; };
                    window.__lockRej = function() { return lockRejCount; };
                </script></body></html>
            """.trimIndent()

            runtime.loadHtml(html, "https://w12-net.test/index.html")
            pumpWave12Net(runtime, "window.__w12StreamDone && window.__lockRej() >= 10 && window.__asyncErrs() === 2")

            // Direct FileList payload test with tempFile
            val payload = BinaryValue.ofArray(
                listOf(
                    BinaryValue.ofObject(
                        mapOf(
                            "path" to BinaryValue.ofString(tempFile.toAbsolutePath().toString()),
                            "name" to BinaryValue.ofString("sample.txt"),
                            "size" to BinaryValue.ofLong(10L),
                            "mimeType" to BinaryValue.ofString("text/plain")
                        )
                    )
                )
            )
            val bridgeRigCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
            val tmpGlobal = com.nexustools.njs.runtime.Global(com.nexustools.njs.compiler.RuntimeCompiler(bridgeRigCache)).apply { initStandards() }
            WebFileListBuilder.installConstructors(tmpGlobal)
            val fl = WebFileListBuilder.createFileListFromPayload(tmpGlobal, payload)
            expect(WebFileListBuilder.unwrapFileList(fl).size).toBe(1)

            val (_, sOut) = runtime.evaluateJavaScript(
                "[__w12StreamRes.errs, __asyncErrs(), __w12StreamRes.bl1, __w12StreamRes.blUndef, __w12StreamRes.blbSize, window.__tsReadVal, window.__xhrAbLen, window.__lockRej() >= 10].join('|')"
            )
            expect(sOut).toEqual("14|2|3|true|2|ok|9|true")
            // NjsWritableStreamBridge.finishErroring produces internal unreferenced readyPromise rejections for errored streams
            expect(jsErrors.isNotEmpty()).toBe(true)
            expect(
                jsErrors.all { msg ->
                    msg.contains("startBoom") ||
                        msg.contains("wFail") ||
                        msg.contains("cFail") ||
                        msg.contains("Invalid chunk size") ||
                        msg.contains("TransformStream has been terminated")
                }
            ).toBe(true)
        } finally {
            try { Files.deleteIfExists(tempFile) } catch (_: Throwable) {}
            runtime.dispose()
        }
    }

    it("covers NjsWebCryptoBridge, NjsBomApisBridge, and NjsIndexedDbBridge validation/error/edge branches", timeoutMs = 25_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave12NetRuntime(jsErrors, storageEnabled = false, workersEnabled = false)
        try {
            val html = """
                <!DOCTYPE html>
                <html><body><div id="ioRoot" style="width:100px;height:100px;"><div id="ioTgt" style="width:20px;height:20px;">T</div></div><script>
                    window.__w12BomDone = false;
                    var bomErrs = 0;
                    function catchSync(fn) { try { fn(); } catch (e) { bomErrs++; } }

                    // BOM error & edge branches (storage=false, workers=false)
                    catchSync(function() { atob("!!!"); });
                    catchSync(function() { btoa("\u0100"); });
                    catchSync(function() { localStorage.getItem("k"); });
                    catchSync(function() { new Worker("https://w12-bom.test/w.js"); });
                    catchSync(function() { new ResizeObserverEntry(); });
                    catchSync(function() { new IntersectionObserverEntry(); });
                    catchSync(function() { new ResizeObserver("nope"); });
                    catchSync(function() { new IntersectionObserver("nope"); });
                    catchSync(function() { new MessagePort(); });
                    catchSync(function() { crypto.getRandomValues(); });
                    catchSync(function() { crypto.getRandomValues(new Float32Array(2)); });
                    catchSync(function() { crypto.getRandomValues(new Uint8Array(70000)); });

                    var u8c = new Uint8ClampedArray(4);
                    crypto.getRandomValues(u8c);

                    var u = new URL("https://alice:secret@example.com:8443/p?a=1");
                    u.host = "newhost.org";
                    u.hostname = "onlyhost.org";
                    u.port = "9000";
                    var sp1 = new URLSearchParams([["k1", "v1"], ["k2", "v2"]]);
                    var sp2 = new URLSearchParams({ a: "1", b: "2" });
                    var td = new TextDecoder();
                    var tdNull = td.decode(null);

                    history.pushState({ p: 1 }, "", "/one");
                    history.pushState({ p: 2 }, "", "/two");
                    history.back();
                    history.pushState({ p: 3 }, "", "/three");
                    history.forward();

                    var pol = trustedTypes ? trustedTypes.createPolicy("p1", { createScript: function(s) { return s; } }) : null;
                    var ttCheck = pol ? (trustedTypes.isScript(pol.createScript("1")) + ":" + trustedTypes.getAttributeType("iframe", "srcdoc") + ":" + trustedTypes.getPropertyType("script", "src")) : "skip";

                    var mc = new MessageChannel();
                    mc.port1.close();
                    var bc = new BroadcastChannel("w12-bc");
                    bc.close();
                    var io = new IntersectionObserver(function() {}, { root: document.getElementById("ioRoot"), rootMargin: "10px", threshold: 0.5 });
                    io.observe(document.getElementById("ioTgt"));
                    var supTypes = PerformanceObserver.supportedEntryTypes;
                    var nfLocs = Intl.NumberFormat.supportedLocalesOf(["en-US"]);

                    // WebCrypto error paths
                    var cryptoErrs = 0;
                    function cCatch(p) { return p.catch(function() { cryptoErrs++; }); }
                    Promise.all([
                        cCatch(crypto.subtle.generateKey({ name: "AES-GCM" }, true, ["encrypt"])),
                        cCatch(crypto.subtle.generateKey({ name: "HMAC", hash: "SHA-256", length: 7 }, true, ["sign"])),
                        cCatch(crypto.subtle.generateKey({ name: "RSASSA-PKCS1-v1_5", modulusLength: 512, hash: "SHA-256" }, true, ["sign"])),
                        cCatch(crypto.subtle.generateKey({ name: "ECDSA" }, true, ["sign"])),
                        cCatch(crypto.subtle.generateKey({ name: "NOPE" }, true, ["sign"])),
                        cCatch(crypto.subtle.importKey("raw", new Uint8Array(10), "Ed25519", true, ["verify"])),
                        cCatch(crypto.subtle.importKey("raw", new Uint8Array(65), { name: "ECDSA" }, true, ["verify"])),
                        cCatch(crypto.subtle.importKey("raw", new Uint8Array(65), { name: "ECDSA", namedCurve: "P-256" }, true, ["verify"])),
                        cCatch(crypto.subtle.importKey("jwk", "notobj", "HMAC", true, ["sign"])),
                        cCatch(crypto.subtle.importKey("jwk", { kty: "oct", k: "!!!" }, { name: "HMAC", hash: "SHA-256" }, true, ["sign"])),
                        cCatch(crypto.subtle.importKey("jwk", { kty: "oct", k: "AAAA" }, { name: "ECDSA", namedCurve: "P-256" }, true, ["verify"])),
                        cCatch(crypto.subtle.importKey("jwk", { kty: "EC", crv: "P-256" }, { name: "ECDSA", namedCurve: "P-256" }, true, ["verify"])),
                        cCatch(crypto.subtle.importKey("jwk", { kty: "RSA" }, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, true, ["verify"])),
                        crypto.subtle.generateKey({ name: "AES-KW", length: 128 }, false, ["wrapKey", "unwrapKey"]).then(function(k) {
                            return crypto.subtle.importKey("raw", new Uint8Array(8), { name: "HMAC", hash: "SHA-256" }, true, ["sign"]).then(function(shortHmac) {
                                return Promise.all([
                                    cCatch(crypto.subtle.wrapKey("raw", k, k, "AES-KW")),
                                    cCatch(crypto.subtle.wrapKey("raw", shortHmac, k, "AES-KW")),
                                    cCatch(crypto.subtle.unwrapKey("raw", new Uint8Array(16), k, "AES-KW", "AES-GCM", true, ["encrypt"])),
                                    cCatch(crypto.subtle.unwrapKey("raw", new Uint8Array(24), k, "AES-KW", "AES-GCM", true, ["encrypt"]))
                                ]);
                            });
                        }),
                        cCatch(crypto.subtle.generateKey({ name: "AES-GCM", length: 128 }, true, ["encrypt", "decrypt"]).then(function(k) {
                            return Promise.all([
                                cCatch(crypto.subtle.decrypt({ name: "AES-GCM", iv: new Uint8Array(12), tagLength: 10 }, k, new Uint8Array(16))),
                                cCatch(crypto.subtle.decrypt({ name: "AES-GCM", iv: new Uint8Array(12), tagLength: 128 }, k, new Uint8Array(4))),
                                cCatch(crypto.subtle.exportKey("bogus", k))
                            ]);
                        })),
                        cCatch(crypto.subtle.importKey("raw", new Uint8Array(16), "PBKDF2", false, ["deriveBits"]).then(function(bk) {
                            return Promise.all([
                                cCatch(crypto.subtle.deriveBits({ name: "PBKDF2", salt: new Uint8Array(8), hash: "SHA-256" }, bk, 128)),
                                cCatch(crypto.subtle.deriveBits({ name: "PBKDF2", salt: new Uint8Array(8), iterations: 10, hash: "SHA-256" }, bk)),
                                cCatch(crypto.subtle.deriveKey({ name: "PBKDF2", salt: new Uint8Array(8), iterations: 10, hash: "SHA-256" }, bk, { name: "UNKNOWN" }, false, ["sign"]))
                            ]);
                        }))
                    ]).then(function() {
                        // IndexedDB error & edge paths
                        var idbErrs = 0;
                        catchSync(function() { indexedDB.open(); });
                        catchSync(function() { indexedDB.open("bad", 0); });
                        catchSync(function() { indexedDB.deleteDatabase(); });
                        catchSync(function() { IDBKeyRange.only(1).includes.call({}, 1); });

                        var openReq = indexedDB.open("w12Idb", 1);
                        openReq.onupgradeneeded = function(ev) {
                            var db = ev.target.result;
                            var st = db.createObjectStore("items", { keyPath: "id" });
                            st.createIndex("byTag", "tag");
                            st.createIndex("byPair", ["a", "b"]);
                            catchSync(function() { st.createIndex("bad", null); });
                        };
                        openReq.onsuccess = function(ev) {
                            var db = ev.target.result;
                            catchSync(function() { db.transaction([]); });
                            catchSync(function() { db.transaction("missing"); });
                            catchSync(function() { db.transaction("items", "badmode"); });

                            var tx = db.transaction("items", "readwrite");
                            catchSync(function() { tx.objectStore(); });
                            catchSync(function() { tx.objectStore("other"); });
                            var st = tx.objectStore("items");
                            catchSync(function() { st.deleteIndex("byTag"); });
                            catchSync(function() { st.index("nope"); });
                            catchSync(function() { st.get(); });
                            catchSync(function() { st.getKey(); });
                            catchSync(function() { st.add({ id: 1, tag: "t", a: 1, b: 2 }, "extraKey"); });
                            catchSync(function() { st.add({ tag: "noId", a: 1, b: 2 }); });
                            catchSync(function() { st.openCursor(null, "badDir"); });

                            var binKey = new Uint8ClampedArray([1, 2, 3]);
                            st.put({ id: 1, tag: "t1", a: 1, b: 2, buf: new ArrayBuffer(4), cl: binKey });
                            st.put({ id: 2, tag: "t2", a: 2, b: 3 });
                            var idx = st.index("byTag");
                            catchSync(function() { idx.get(); });
                            catchSync(function() { idx.getKey(); });

                            var dupReq = st.add({ id: 1, tag: "dup", a: 1, b: 2 });
                            dupReq.onerror = function(e) { e.preventDefault(); idbErrs++; };

                            var curReq = idx.openCursor(null, "prev");
                            var curKeys = [];
                            curReq.onsuccess = function(cev) {
                                var c = cev.target.result;
                                if (c) {
                                    curKeys.push(c.primaryKey);
                                    c.continue();
                                } else {
                                    db.close();
                                    catchSync(function() { db.transaction("items"); });
                                    window.__w12BomRes = {
                                        bomErrs: bomErrs,
                                        cryptoErrs: cryptoErrs,
                                        idbErrs: idbErrs,
                                        curKeys: curKeys.join(","),
                                        uUrl: u.hostname + ":" + u.port,
                                        spLen: sp1.toString() + "|" + sp2.get("b"),
                                        tdNull: tdNull === "",
                                        ttCheck: ttCheck,
                                        supOk: supTypes.length > 0 && nfLocs.length > 0
                                    };
                                    window.__w12BomDone = true;
                                }
                            };
                        };
                    });
                </script></body></html>
            """.trimIndent()

            runtime.loadHtml(html, "https://w12-bom.test/index.html")
            pumpWave12Net(runtime, "window.__w12BomDone === true", maxRounds = 140)

            val (_, resStr) = runtime.evaluateJavaScript(
                "[__w12BomRes.bomErrs, __w12BomRes.cryptoErrs, __w12BomRes.idbErrs, __w12BomRes.curKeys, __w12BomRes.uUrl, __w12BomRes.spLen, __w12BomRes.tdNull, __w12BomRes.supOk].join('|')"
            )
            expect(resStr).toEqual("32|23|1|2,1|onlyhost.org:9000|k1=v1&k2=v2|2|true|true")
            expect(jsErrors.isEmpty()).toBe(true)
        } finally {
            runtime.dispose()
        }
    }
}
