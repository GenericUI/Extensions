@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostUiBridgeTestHooks
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewWorkerHostSession
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

private fun createWave4NetRuntime(
    jsErrors: MutableList<String>,
    hostMessages: MutableList<String> = ArrayList(),
    enableJavaScript: Boolean = true
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = enableJavaScript,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_CANVAS2D to true,
            WebViewCapabilities.FEATURE_STORAGE to true,
            WebViewCapabilities.FEATURE_WORKERS to true
        ),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { jsErrors.add(it) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = { hostMessages.add(it) },
        onHostBridgeCall = { fnName, arg -> """{"fn":"$fnName","arg":"$arg"}""" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

private fun pumpUntilNetDone(runtime: WebViewWorkerRuntime, expr: String, maxRounds: Int = 35) {
    for (i in 0 until maxRounds) {
        runtime.stepPeriodicTick(16f)
        val (_, v) = runtime.evaluateJavaScript(expr)
        if (v == "true") break
    }
}

@JestSuite
val wave4RuntimeNetworkCryptoIdbSuite: JestSuiteNode = jestSuite("Wave4RuntimeNetworkCryptoIdbTest") {

    afterEach {
        WebViewHostUiBridgeTestHooks.reset()
    }

    it("exercises WebViewWorkerRuntime pointer/wheel/focus/history/bridge/contextmenu and JS-disabled retry fallback", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val hostMsgs = ArrayList<String>()
        val runtime = createWave4NetRuntime(jsErrors, hostMsgs, enableJavaScript = true)
        try {
            runtime.registerHostBridgeName("customHostFn")
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                    <style>
                        #btn { position: absolute; left: 10px; top: 10px; width: 100px; height: 40px; }
                        #scroller { position: absolute; left: 10px; top: 60px; width: 120px; height: 80px; overflow: auto; }
                        #tall { width: 200px; height: 300px; }
                    </style>
                </head>
                <body>
                    <button id="btn">ClickMe</button>
                    <div id="scroller"><div id="tall"><a href="https://ctx.test/">Link</a></div></div>
                    <script>
                        window.__evts = [];
                        var btn = document.getElementById("btn");
                        btn.addEventListener("pointerover", function() { window.__evts.push("over"); });
                        btn.addEventListener("pointerout", function() { window.__evts.push("out"); });
                        btn.addEventListener("click", function() { window.__evts.push("click"); });
                        btn.addEventListener("contextmenu", function(e) { e.preventDefault(); window.__evts.push("ctx"); });
                        window.addEventListener("focus", function() { window.__evts.push("wfocus"); });
                        window.addEventListener("blur", function() { window.__evts.push("wblur"); });
                        window.addEventListener("message", function(e) { window.__evts.push("msg:" + e.data); });
                        window.genericUi.registerCommunicationFunction("pingGuest", function(p) { return "pong:" + p; });
                    </script>
                </body>
                </html>
                """.trimIndent(),
                "https://rt.test/page1"
            )
            runtime.renderDirtyTiles()
            runtime.handlePointerEvent("move", 25f, 25f, 0)
            runtime.handlePointerEvent("down", 25f, 25f, 0)
            runtime.handlePointerEvent("up", 25f, 25f, 0)
            runtime.handlePointerEvent("down", 25f, 25f, 2)
            runtime.handlePointerEvent("up", 25f, 25f, 2)
            runtime.handlePointerEvent("move", 5f, 5f, 0)
            runtime.handlePointerEvent("cancel", 5f, 5f, 0)
            runtime.handleWheelEvent(30f, 80f, 0f, 25f)
            runtime.handleFocusEvent(false)
            runtime.handleFocusEvent(true)

            val ctxTarget = runtime.hitTestContextMenu(25f, 80f)
            expect(ctxTarget.linkUrl != null || ctxTarget.isEditable || ctxTarget.tagName.isNotEmpty()).toEqual(true)

            val (called, commOut) = runtime.callGuestCommunicationFunction("pingGuest", "42")
            expect(called).toEqual(true)
            expect(commOut).toEqual("pong:42")
            runtime.deliverHostMessage("hello-rt")
            runtime.unregisterHostBridgeName("customHostFn")

            // Same-document hash history back/forward + cross-page history back/forward
            runtime.evaluateJavaScript("history.pushState({a:1}, '', '#sec1');")
            runtime.loadHtml("<!DOCTYPE html><html><body>Page 2</body></html>", "https://rt.test/page2")
            runtime.goBack()
            runtime.goForward()
            runtime.goBack()
            runtime.goBack()
            runtime.goForward()

            val (_, bridgeRes) = runtime.evaluateJavaScript(
                """
                (function() {
                    var hostReply = window.customHostFn ? "present" : "gone";
                    return JSON.stringify({
                        evts: window.__evts,
                        hostReply: hostReply
                    });
                })()
                """.trimIndent()
            )
            expect(bridgeRes != null).toEqual(true)
            expect(runtime.needsPeriodicTick()).toEqual(false)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }

        // JS-disabled retry button path
        val noJsRuntime = createWave4NetRuntime(jsErrors, enableJavaScript = false)
        try {
            noJsRuntime.loadHtml(
                """<html><body><button id="r" data-gui-retry="1" style="position:absolute;left:0;top:0;width:80px;height:40px;">Retry</button></body></html>""",
                "https://nojs.test/"
            )
            noJsRuntime.renderDirtyTiles()
            noJsRuntime.handlePointerEvent("down", 20f, 20f, 0)
            noJsRuntime.handlePointerEvent("up", 20f, 20f, 0)
            val (evalDisabled, _) = noJsRuntime.evaluateJavaScript("1 + 1")
            expect(evalDisabled).toEqual(false)
        } finally {
            noJsRuntime.dispose()
        }
    }

    it("exercises NjsNetworkAndHostBridge ReadableStream error/cancel/pull/desiredSize, XHR sync/data-url/abort/CSP, and fetch with FormData/Request", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave4NetRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                    <meta http-equiv="Content-Security-Policy" content="default-src 'self'; connect-src https://net.test data:;">
                </head>
                <body></body>
                </html>
                """.trimIndent(),
                "https://net.test/app"
            )

            val (_, started) = runtime.evaluateJavaScript(
                """
                (function() {
                    window.__netOut = {
                        done: false,
                        dsOpen: null,
                        dsClosed: null,
                        enqueueAfterClose: false,
                        lockedThrew: false,
                        syncStatus: 0,
                        syncResp: "",
                        syncCt: "",
                        abortedState: -1,
                        c1: null,
                        cDone: false,
                        cancelCalled: false,
                        pullErrored: false,
                        closedRejected: false,
                        fetchTxt: "",
                        fetchCspBlocked: false,
                        cspBlocked: false
                    };

                    // ReadableStream start/pull/error/cancel/locked/desiredSize
                    var sErr = new ReadableStream({
                        start: function(c) {
                            window.__netOut.dsOpen = c.desiredSize;
                            c.enqueue("c1");
                            c.close();
                            window.__netOut.dsClosed = c.desiredSize;
                            try { c.enqueue("bad"); } catch (e) { window.__netOut.enqueueAfterClose = true; }
                        }
                    });
                    var r1 = sErr.getReader();
                    var lockedThrew = false;
                    try { sErr.getReader(); } catch (e) { lockedThrew = true; }
                    window.__netOut.lockedThrew = lockedThrew;

                    var sPullErr = new ReadableStream({
                        pull: function() { throw new Error("pull-boom"); }
                    });
                    var r2 = sPullErr.getReader();
                    r2.closed.catch(function() {
                        window.__netOut.closedRejected = true;
                    });

                    var cancelCalled = false;
                    var sCancel = new ReadableStream({
                        cancel: function() { cancelCalled = true; }
                    });

                    // Sync XHR to data: URL + headers
                    var xhrSync = new XMLHttpRequest();
                    xhrSync.open("GET", "data:application/json,{\"k\":7}", false);
                    xhrSync.setRequestHeader("X-Test", "1");
                    xhrSync.send();
                    window.__netOut.syncStatus = xhrSync.status;
                    window.__netOut.syncResp = xhrSync.responseText;
                    window.__netOut.syncCt = xhrSync.getResponseHeader("content-type") || "";

                    // XHR abort + CSP block
                    var xhrAbort = new XMLHttpRequest();
                    xhrAbort.open("GET", "data:text/plain,hello", true);
                    xhrAbort.abort();
                    window.__netOut.abortedState = xhrAbort.readyState;

                    var xhrCsp = new XMLHttpRequest();
                    window.__netOut.cspBlocked = false;
                    xhrCsp.addEventListener("error", function() { window.__netOut.cspBlocked = true; });
                    xhrCsp.open("GET", "https://blocked.evil/api", true);
                    xhrCsp.send();

                    // FormData + Request + fetch to data: URL & CSP blocked fetch
                    var fd = new FormData();
                    fd.append("a", "1");
                    var req = new Request("data:text/plain,fetched-ok", { method: "GET" });

                    r1.read().then(function(chunk1) {
                        window.__netOut.c1 = chunk1.value;
                        return r1.read();
                    }).then(function(chunkDone) {
                        window.__netOut.cDone = chunkDone.done;
                        r1.releaseLock();
                        return sCancel.cancel("stop");
                    }).then(function() {
                        window.__netOut.cancelCalled = cancelCalled;
                        return r2.read().then(function() {
                            window.__netOut.pullErrored = false;
                        }, function() {
                            window.__netOut.pullErrored = true;
                        });
                    }).then(function() {
                        return fetch(req);
                    }).then(function(resp) {
                        return resp.text();
                    }).then(function(txt) {
                        window.__netOut.fetchTxt = txt;
                        return fetch("https://blocked.evil/x").then(function() {
                            window.__netOut.fetchCspBlocked = false;
                        }, function() {
                            window.__netOut.fetchCspBlocked = true;
                        });
                    }).then(function() {
                        window.__netOut.done = true;
                    });

                    return "ok";
                })()
                """.trimIndent()
            )
            expect(started).toEqual("ok")
            pumpUntilNetDone(runtime, "window.__netOut && window.__netOut.done")

            val (_, netJson) = runtime.evaluateJavaScript("JSON.stringify(window.__netOut)")
            expect(netJson).toEqual(
                """{"done":true,"dsOpen":1,"dsClosed":0,"enqueueAfterClose":true,"lockedThrew":true,"syncStatus":200,"syncResp":"{\"k\":7}","syncCt":"application/json","abortedState":0,"c1":"c1","cDone":true,"cancelCalled":true,"pullErrored":true,"closedRejected":true,"fetchTxt":"fetched-ok","fetchCspBlocked":true,"cspBlocked":true}"""
            )
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("exercises NjsWebCryptoBridge TypedArray buffer sources, HMAC/AES-CTR/AES-KW JWK & wrap/unwrap, and ECDSA curves", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave4NetRuntime(jsErrors)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://crypto.test/")
            val (_, started) = runtime.evaluateJavaScript(
                """
                (function() {
                    window.__cryOut = { done: false };
                    var u16 = new Uint16Array([1, 2]);
                    var u32 = new Uint32Array([3, 4]);
                    var f32 = new Float32Array([1.5]);
                    var f64 = new Float64Array([2.5]);
                    var ab = new ArrayBuffer(4);
                    var dv = new DataView(ab, 1, 2);

                    Promise.all([
                        crypto.subtle.digest("SHA-256", u16),
                        crypto.subtle.digest("SHA-256", u32),
                        crypto.subtle.digest("SHA-256", f32),
                        crypto.subtle.digest("SHA-256", f64),
                        crypto.subtle.digest("SHA-256", dv)
                    ]).then(function(digs) {
                        window.__cryOut.digestLens = digs.map(function(d) { return d.byteLength; }).join(",");
                        return Promise.all([
                            crypto.subtle.generateKey({ name: "HMAC", hash: "SHA-1" }, true, ["sign", "verify"]),
                            crypto.subtle.generateKey({ name: "HMAC", hash: "SHA-384" }, true, ["sign", "verify"]),
                            crypto.subtle.generateKey({ name: "HMAC", hash: "SHA-512" }, true, ["sign", "verify"]),
                            crypto.subtle.generateKey({ name: "AES-CTR", length: 128 }, true, ["encrypt", "decrypt"]),
                            crypto.subtle.generateKey({ name: "AES-KW", length: 256 }, true, ["wrapKey", "unwrapKey"]),
                            crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-384" }, true, ["sign", "verify"]),
                            crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-521" }, true, ["sign", "verify"])
                        ]);
                    }).then(function(keys) {
                        return Promise.all([
                            crypto.subtle.exportKey("jwk", keys[0]),
                            crypto.subtle.exportKey("jwk", keys[1]),
                            crypto.subtle.exportKey("jwk", keys[2]),
                            crypto.subtle.exportKey("jwk", keys[3]),
                            crypto.subtle.exportKey("jwk", keys[4]),
                            crypto.subtle.wrapKey("raw", keys[3], keys[4], "AES-KW"),
                            crypto.subtle.sign({ name: "ECDSA", hash: "SHA-384" }, keys[5].privateKey, new Uint8Array([9, 8, 7]))
                                .then(function(sig) {
                                    return crypto.subtle.verify({ name: "ECDSA", hash: "SHA-384" }, keys[5].publicKey, sig, new Uint8Array([9, 8, 7]));
                                }),
                            crypto.subtle.sign({ name: "ECDSA", hash: "SHA-512" }, keys[6].privateKey, new Uint8Array([1, 2]))
                                .then(function(sig) {
                                    return crypto.subtle.verify({ name: "ECDSA", hash: "SHA-512" }, keys[6].publicKey, sig, new Uint8Array([1, 2]));
                                })
                        ]).then(function(exps) {
                            window.__cryOut.jwks = [exps[0].alg, exps[1].alg, exps[2].alg, exps[3].alg, exps[4].alg].join(",");
                            window.__cryOut.ecVerify = exps[6] && exps[7];
                            return crypto.subtle.unwrapKey(
                                "raw", exps[5], keys[4], "AES-KW",
                                { name: "AES-CTR", length: 128 }, true, ["encrypt", "decrypt"]
                            );
                        });
                    }).then(function(unwrapped) {
                        window.__cryOut.unwrappedOk = unwrapped && unwrapped.algorithm.name === "AES-CTR";
                        return crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-192" }, true, ["sign"])
                            .then(function() { window.__cryOut.badCurveRejected = false; }, function() { window.__cryOut.badCurveRejected = true; });
                    }).then(function() {
                        window.__cryOut.done = true;
                    });
                    return "ok";
                })()
                """.trimIndent()
            )
            expect(started).toEqual("ok")
            pumpUntilNetDone(runtime, "window.__cryOut && window.__cryOut.done")

            val (_, cryJson) = runtime.evaluateJavaScript("JSON.stringify(window.__cryOut)")
            expect(cryJson).toEqual(
                """{"done":true,"digestLens":"32,32,32,32,32","jwks":"HS1,HS384,HS512,A128CTR,A256KW","ecVerify":true,"unwrappedOk":true,"badCurveRejected":true}"""
            )
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("exercises NjsIndexedDbBridge compound/binary/Date keys, IDBKeyRange bounds, and structured clone for Date/TypedArray/Blob/File/ArrayBuffer", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave4NetRuntime(jsErrors)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://idb.test/")
            val (_, started) = runtime.evaluateJavaScript(
                """
                (function() {
                    window.__idbOut = { done: false };
                    var req = indexedDB.open("Wave4Db", 1);
                    req.onupgradeneeded = function(e) {
                        var db = e.target.result;
                        var store = db.createObjectStore("items");
                        store.createIndex("byTag", "tag");
                    };
                    req.onsuccess = function(e) {
                        var db = e.target.result;
                        var tx = db.transaction(["items"], "readwrite");
                        var st = tx.objectStore("items");
                        var fileObj = new File(["fcontent"], "doc.txt", { type: "text/plain", lastModified: 1234 });
                        var blobObj = new Blob(["bcontent"], { type: "text/plain" });
                        var ab = new ArrayBuffer(3);
                        new Uint8Array(ab).set([7, 8, 9]);
                        var clamped = new Uint8ClampedArray([10, 20]);

                        st.put({
                            tag: "b",
                            dt: new Date(5000),
                            u8: new Uint8Array([1, 2]),
                            u8c: clamped,
                            f: fileObj,
                            b: blobObj,
                            ab: ab,
                            nested: [{ ok: true }]
                        }, [1, "alpha", new Date(1000)]);
                        st.put({ tag: "a" }, new Uint8Array([1, 2, 3]));
                        st.put({ tag: "c" }, new Uint8Array([1, 2, 4]));
                        st.put({ tag: "d" }, new Date(2000));

                        tx.oncomplete = function() {
                            var rtx = db.transaction(["items"], "readonly");
                            var rst = rtx.objectStore("items");
                            var getCompound = rst.get([1, "alpha", new Date(1000)]);
                            var rangeBin = IDBKeyRange.bound(new Uint8Array([1, 2, 3]), new Uint8Array([1, 2, 4]), false, true);
                            var getAllBin = rst.getAll(rangeBin, 5);
                            getCompound.onsuccess = function() {
                                var v = getCompound.result;
                                window.__idbOut.compoundOk = !!(v && v.dt instanceof Date && v.u8.length === 2 && v.u8c.length === 2 && v.f.name === "doc.txt" && v.ab.byteLength === 3 && v.nested[0].ok);
                            };
                            getAllBin.onsuccess = function() {
                                window.__idbOut.binCount = getAllBin.result.length;
                                window.__idbOut.binTag = getAllBin.result[0].tag;
                            };
                            rtx.oncomplete = function() {
                                db.close();
                                window.__idbOut.done = true;
                            };
                        };
                    };
                    return "ok";
                })()
                """.trimIndent()
            )
            expect(started).toEqual("ok")
            pumpUntilNetDone(runtime, "window.__idbOut && window.__idbOut.done")

            val (_, idbJson) = runtime.evaluateJavaScript("JSON.stringify(window.__idbOut)")
            expect(idbJson).toEqual("""{"done":true,"compoundOk":true,"binCount":1,"binTag":"a"}""")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("exercises WebViewWorkerHostSession setColorSchemeSmart, loadHtmlSmart, error evalSmart, missing commSmart, and async nav callbacks", timeoutMs = 15_000L) {
        DesktopWebViewTestHarness.installProvider()
        val session = WebViewWorkerHostSession(
            WebViewConfig(enableJavaScript = true, enableDevTools = true),
            initialWidth = 320,
            initialHeight = 240
        )
        try {
            session.ensureStartedSmart()
            val uiQueue = Channel<() -> Unit>(Channel.UNLIMITED)
            WebViewHostUiBridgeTestHooks.uiLoopActiveOverride.store(true)
            WebViewHostUiBridgeTestHooks.onUiThreadOverride.store(false)
            WebViewHostUiBridgeTestHooks.postToUiOverride.store { block -> uiQueue.trySend(block) }

            val titles = ArrayList<String>()
            val favicons = ArrayList<String?>()
            val jsErrors = ArrayList<String>()
            val finishedUrls = ArrayList<String>()
            session.onTitleChanged = { titles.add(it) }
            session.onFaviconChanged = { favicons.add(it) }
            session.onJavaScriptError = { jsErrors.add(it) }
            session.onPageFinished = { finishedUrls.add(it) }

            val tinyFavicon = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg=="
            session.setColorSchemeSmart(true)
            session.loadHtmlSmart(
                """<!DOCTYPE html><html><head><title>Smart Page</title><link rel="icon" href="$tinyFavicon"></head><body>Hi</body></html>""",
                "https://host-smart.test/p1"
            )
            session.evaluateJavascriptSmart("history.pushState({p:2}, '', '#p2')")
            session.goBackSmart()
            var afterBackCanFwd = false
            session.evaluateJavascriptSmart("location.hash") { afterBackCanFwd = session.canGoForward() }
            session.goForwardSmart()

            var errEvalRes: String? = "sentinel"
            session.evaluateJavascriptSmart("throw new Error('smart-boom')") { errEvalRes = it }
            var missingCommRes: String? = "sentinel"
            session.callCommunicationFunctionSmart("doesNotExist", "x") { missingCommRes = it }
            session.unregisterCommunicationFunctionSmart("   ")
            session.setColorSchemeSmart(false)
            var tailEvalRes: String? = null
            session.evaluateJavascriptSmart("'tail-ok'") { tailEvalRes = it }

            runBlocking {
                withTimeout(15_000L) {
                    while (finishedUrls.isEmpty() || errEvalRes != null || missingCommRes != null || tailEvalRes != "tail-ok") {
                        uiQueue.receive().invoke()
                    }
                    while (true) {
                        val trailing = uiQueue.tryReceive().getOrNull() ?: break
                        trailing()
                    }
                }
            }
            expect(titles.contains("Smart Page")).toEqual(true)
            expect(favicons.any { it == tinyFavicon }).toEqual(true)
            expect(errEvalRes).toBeNull()
            expect(missingCommRes).toBeNull()
            expect(jsErrors.any { it.contains("smart-boom") }).toEqual(true)
            expect(afterBackCanFwd && session.canGoBack()).toEqual(true)
        } finally {
            WebViewHostUiBridgeTestHooks.reset()
            session.dispose()
        }
    }
}
