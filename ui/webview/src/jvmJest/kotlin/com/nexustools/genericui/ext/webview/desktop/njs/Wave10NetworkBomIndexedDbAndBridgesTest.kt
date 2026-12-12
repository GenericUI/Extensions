package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.random.Random

private fun createWave10BridgesRuntime(jsErrors: MutableList<String> = ArrayList()): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_STORAGE to true
        ),
        userAgentOverride = "Wave10Agent/1.0",
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { jsErrors.add(it) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

private fun pumpWave10BridgesUntil(runtime: WebViewWorkerRuntime, expr: String, maxRounds: Int = 60) {
    for (i in 0 until maxRounds) {
        runtime.stepPeriodicTick(16f)
        runBlocking { delay(5L) }
        if (runtime.evaluateJavaScript(expr).second == "true") break
    }
}

@JestSuite
val wave10NetworkBomIndexedDbAndBridgesSuite: JestSuiteNode = jestSuite("Wave10NetworkBomIndexedDbAndBridgesTest") {

    it("covers NjsNetworkAndHostBridge Headers/Request/Response/ReadableStream/XHR/fetch with customFetcher", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave10BridgesRuntime(jsErrors)
        try {
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                when {
                    reqUrl.endsWith("/api/data.json") -> WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "application/json",
                        headers = mapOf("content-type" to "application/json", "x-custom" to "val1"),
                        bytes = """{"hello":"world","n":42}""".encodeToByteArray()
                    )
                    reqUrl.endsWith("/api/xml") -> WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "text/html",
                        headers = mapOf("content-type" to "text/html", "set-cookie" to "a=1"),
                        bytes = "<!DOCTYPE html><html><body><p id='xp'>DocOk</p></body></html>".encodeToByteArray()
                    )
                    else -> WebResourceResult(reqUrl, 404, "Not Found", "text/plain", bytes = "missing".encodeToByteArray())
                }
            }
            runtime.loadHtml("<!DOCTYPE html><html><body><iframe id='fr'></iframe></body></html>", "https://net.test/")

            runtime.evaluateJavaScript(
                """
                window.__w10Net = { done: false };
                (function() {
                    var h = new Headers([["X-A", "1"], ["X-A", "2"], ["Set-Cookie", "c1=v1"]]);
                    h.append("X-B", "3");
                    h.set("X-C", "4");
                    var hHas = h.has("x-a");
                    var hGet = h.get("x-a");
                    var hCookies = typeof h.getSetCookie === "function" ? h.getSetCookie().length : 0;
                    h.delete("X-B");
                    var entriesCount = 0;
                    h.forEach(function() { entriesCount++; });

                    var req = new Request("https://net.test/api/data.json", {
                        method: "POST",
                        headers: h,
                        body: "payload=123"
                    });
                    var reqClone = req.clone();

                    var respJson = Response.json({ ok: true, num: 7 }, { status: 201 });
                    var respCustom = new Response("redir-body", { status: 302, statusText: "Found", headers: { "location": "https://net.test/next" } });
                    var respEmpty = new Response("", { status: 204 });

                    // ReadableStream controller enqueue/read/cancel
                    var rs = new ReadableStream({
                        start: function(ctrl) {
                            ctrl.enqueue(new Uint8Array([65, 66]));
                            ctrl.enqueue(new Uint8Array([67]));
                            ctrl.close();
                        }
                    });
                    var reader = rs.getReader();

                    // XHR sync & responseType = json / document
                    var xhr1 = new XMLHttpRequest();
                    xhr1.open("GET", "/api/data.json", false);
                    xhr1.setRequestHeader("X-Test", "1");
                    xhr1.send();
                    var xhrHdr = xhr1.getResponseHeader("x-custom");
                    var xhrAllHdrs = xhr1.getAllResponseHeaders();

                    var xhrDoc = new XMLHttpRequest();
                    xhrDoc.open("GET", "/api/xml", false);
                    xhrDoc.responseType = "document";
                    xhrDoc.send();

                    Promise.all([
                        reqClone.text(),
                        respJson.json(),
                        reader.read().then(function(r1) {
                            return reader.read().then(function(r2) {
                                return reader.read().then(function(r3) {
                                    return [r1.value.length, r2.value[0], r3.done];
                                });
                            });
                        }),
                        fetch("/api/data.json").then(function(r) { return r.json(); })
                    ]).then(function(res) {
                        window.__w10Net = {
                            done: true,
                            hHas: hHas,
                            hGet: hGet,
                            hCookies: hCookies,
                            entriesCount: entriesCount,
                            reqText: res[0],
                            respJsonNum: res[1].num,
                            respRedirStatus: respCustom.status,
                            respEmptyOk: respEmpty.ok,
                            rsChunks: res[2],
                            fetchHello: res[3].hello,
                            xhrHdr: xhrHdr,
                            xhrHasCustom: xhrAllHdrs.indexOf("x-custom") >= 0,
                            xhrDocText: xhrDoc.responseText.indexOf("DocOk") >= 0 && xhrDoc.responseXML !== null
                        };
                    });
                })();
                """.trimIndent()
            )
            pumpWave10BridgesUntil(runtime, "Boolean(window.__w10Net && window.__w10Net.done)")
            val out = runtime.evaluateJavaScript("JSON.stringify(window.__w10Net)").second.orEmpty()
            expect(jsErrors).toEqual(emptyList<String>())
            expect(out.contains("\"done\":true")).toBe(true)
            expect(out.contains("\"hHas\":true")).toBe(true)
            expect(out.contains("\"reqText\":\"payload=123\"")).toBe(true)
            expect(out.contains("\"respJsonNum\":7")).toBe(true)
            expect(out.contains("\"respRedirStatus\":302")).toBe(true)
            expect(out.contains("\"respEmptyOk\":true")).toBe(true)
            expect(out.contains("\"rsChunks\":[2,67,true]")).toBe(true)
            expect(out.contains("\"fetchHello\":\"world\"")).toBe(true)
            expect(out.contains("\"xhrHdr\":\"val1\"")).toBe(true)
            expect(out.contains("\"xhrDocText\":true")).toBe(true)
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsBomApisBridge URL/URLSearchParams/History/Location/TrustedTypes & NjsCssomAndGeometryBridge DOMMatrix/DOMRect/Animation", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave10BridgesRuntime(jsErrors)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body><div id='g' style='width:120px;height:60px'>Box</div></body></html>", "https://bom.test/a/b?x=1#top")
            val out = runtime.evaluateJavaScript(
                """
                (function() {
                    var sp = new URLSearchParams("b=2&a=1&a=3");
                    var allA = sp.getAll("a").join(",");
                    var hasB = sp.has("b");
                    var keys = [];
                    sp.forEach(function(v, k) { keys.push(k + "=" + v); });
                    sp.set("c", "9");
                    sp.delete("b");
                    var u = new URL("https://user:pw@bom.test:8443/path/p?k=1#sec");
                    u.pathname = "/next";
                    u.search = "?z=5";
                    u.hash = "#end";
                    var objUrl = URL.createObjectURL(new Blob(["hi"], { type: "text/plain" }));
                    var hasBlobScheme = objUrl.indexOf("blob:") === 0;
                    URL.revokeObjectURL(objUrl);

                    history.pushState({ p: 1 }, "", "/state1");
                    history.replaceState({ p: 2 }, "", "/state2");
                    var hLen = history.length;

                    var policy = window.trustedTypes ? trustedTypes.createPolicy("p1", {
                        createHTML: function(s) { return s; },
                        createScript: function(s) { return s; },
                        createScriptURL: function(s) { return s; }
                    }) : null;
                    var th = policy ? String(policy.createHTML("<b>hi</b>")) : "<b>hi</b>";

                    // DOMRect & DOMMatrix & WebKitCSSMatrix
                    var rect = DOMRectReadOnly.fromRect({ x: 5, y: 6, width: 100, height: 50 });
                    var m1 = new DOMMatrix([1, 0, 0, 1, 10, 20]);
                    var m2 = m1.translate(5, -5).scale(2, 3).rotate(0).multiply(new WebKitCSSMatrix());
                    var inv = m2.inverse();
                    var singInv = new DOMMatrix([0, 0, 0, 0, 0, 0]).inverse();
                    var pt = m2.transformPoint({ x: 1, y: 2 });

                    // KeyframeEffect & Animation constructor direct
                    var g = document.getElementById("g");
                    var kf = new KeyframeEffect(g, [{ opacity: 0 }, { opacity: 1 }], 250);
                    var anim = new Animation(kf, document.timeline);
                    anim.pause();
                    var ps1 = anim.playState;
                    anim.play();
                    anim.reverse();
                    anim.updatePlaybackRate(2);
                    var rate = anim.playbackRate;
                    anim.finish();
                    var psFin = anim.playState;
                    anim.cancel();
                    var psCan = anim.playState;

                    return JSON.stringify({
                        spSorted: allA + "|" + hasB + "|" + keys.join(","),
                        spStr: sp.toString(),
                        uHref: u.href,
                        canParse: [hasBlobScheme, typeof URL.revokeObjectURL === "function"],
                        hLen: hLen >= 2,
                        locPath: location.pathname,
                        th: th,
                        rectRight: rect.right,
                        mStr: m2.toString().indexOf("matrix(") === 0,
                        invA: inv.a,
                        singNaN: isNaN(singInv.a),
                        ptX: pt.x,
                        animStates: [ps1, rate, psFin, psCan]
                    });
                })();
                """.trimIndent()
            ).second
            expect(jsErrors).toEqual(emptyList<String>())
            val outStr = out.orEmpty()
            expect(outStr.contains("\"spSorted\":\"1,3|true|b=2,a=1,a=3\"")).toBe(true)
            expect(outStr.contains("\"spStr\":\"a=1&a=3&c=9\"")).toBe(true)
            expect(outStr.contains("\"canParse\":[true,true]")).toBe(true)
            expect(outStr.contains("\"rectRight\":105")).toBe(true)
            expect(outStr.contains("\"invA\":0.5")).toBe(true)
            expect(outStr.contains("\"singNaN\":true")).toBe(true)
            expect(outStr.contains("\"animStates\":[\"paused\",2,\"finished\",\"idle\"]")).toBe(true)
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsIndexedDbBridge IDBKeyRange, cursors (continue/advance/update/delete), index queries, and deleteObjectStore/deleteIndex", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave10BridgesRuntime(jsErrors)
        val dbName = "w10_idb_${Random.nextInt(100_000, 999_999)}"
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://idb10.test/")
            runtime.evaluateJavaScript(
                """
                window.__w10Idb = { done: false };
                (function() {
                    var req = indexedDB.open("$dbName", 1);
                    req.onupgradeneeded = function(e) {
                        var db = e.target.result;
                        var st = db.createObjectStore("docs", { keyPath: "id" });
                        st.createIndex("byKind", "kind", { unique: false });
                        var tmp = db.createObjectStore("temp");
                        tmp.createIndex("tmpIdx", "k");
                        tmp.deleteIndex("tmpIdx");
                        db.deleteObjectStore("temp");
                    };
                    req.onsuccess = function(e) {
                        var db = e.target.result;
                        var tx = db.transaction(["docs"], "readwrite");
                        var st = tx.objectStore("docs");
                        st.put({ id: 1, kind: "a", val: 10 });
                        st.put({ id: 2, kind: "a", val: 20 });
                        st.put({ id: 3, kind: "b", val: 30 });
                        st.put({ id: 4, kind: "b", val: 40 });

                        var kr = IDBKeyRange.bound(1, 3, false, false);
                        var krLow = IDBKeyRange.lowerBound(2, true);
                        var krUp = IDBKeyRange.upperBound(3, true);
                        var krOnly = IDBKeyRange.only(2);
                        var krInc = [kr.includes(2), krLow.includes(2), krUp.includes(3), krOnly.includes(2)];

                        var idx = st.index("byKind");
                        var collected = [];
                        var curReq = st.openCursor(kr);
                        curReq.onsuccess = function(ce) {
                            var cur = ce.target.result;
                            if (cur) {
                                collected.push(cur.value.id);
                                if (cur.value.id === 1) {
                                    cur.update({ id: 1, kind: "a", val: 15 });
                                    cur.advance(1);
                                } else if (cur.value.id === 2) {
                                    cur.delete();
                                    cur.continue();
                                } else {
                                    cur.continue();
                                }
                            } else {
                                var rGet = idx.get("b");
                                var rGetKey = idx.getKey("b");
                                var rAll = idx.getAll("b");
                                var rAllKeys = idx.getAllKeys("b");
                                var rCount = idx.count("b");
                                var keyOnly = [];
                                var kcReq = st.openKeyCursor();
                                kcReq.onsuccess = function(ke) {
                                    var kc = ke.target.result;
                                    if (kc) {
                                        keyOnly.push(kc.key);
                                        kc.continue();
                                    } else {
                                        window.__w10Idb = {
                                            done: true,
                                            krInc: krInc,
                                            collected: collected,
                                            idxGetId: rGet.result && rGet.result.id,
                                            idxGetKey: rGetKey.result,
                                            idxAllLen: rAll.result && rAll.result.length,
                                            idxAllKeysLen: rAllKeys.result && rAllKeys.result.length,
                                            idxCount: rCount.result,
                                            keyOnly: keyOnly
                                        };
                                    }
                                };
                            }
                        };
                    };
                })();
                """.trimIndent()
            )
            pumpWave10BridgesUntil(runtime, "Boolean(window.__w10Idb && window.__w10Idb.done)")
            val out = runtime.evaluateJavaScript("JSON.stringify(window.__w10Idb)").second.orEmpty()
            expect(jsErrors).toEqual(emptyList<String>())
            expect(out.contains("\"done\":true")).toBe(true)
            expect(out.contains("\"krInc\":[true,false,false,true]")).toBe(true)
            expect(out.contains("\"collected\":[1,2,3]")).toBe(true)
            expect(out.contains("\"idxCount\":2")).toBe(true)
            expect(out.contains("\"keyOnly\":[1,3,4]")).toBe(true)
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsClipboardAndDnDBridge DnD/ClipboardItem, NjsResourceHintsAndPerfBridge PerformanceObserver, and NjsWebAnimationsBridge timing/easing", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave10BridgesRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                    <link id="lnkPre" rel="preload" href="/app.js" as="script" crossorigin="anonymous" />
                </head>
                <body style="margin:0;">
                    <div id="dragSrc" draggable="true" style="width:100px;height:50px;">Drag</div>
                    <div id="dropTgt" contenteditable="true" style="width:100px;height:50px;">Drop</div>
                    <div id="animBox" style="width:50px;height:50px;opacity:0;">A</div>
                </body>
                </html>
                """.trimIndent(),
                "https://bridges10.test/"
            )

            runtime.evaluateJavaScript(
                """
                window.__w10Br = { done: false, dndLog: [], obsEntries: [] };
                (function() {
                    var src = document.getElementById("dragSrc");
                    var tgt = document.getElementById("dropTgt");
                    src.addEventListener("dragstart", function(e) {
                        e.dataTransfer.setData("text/plain", "dropped-hi");
                        e.dataTransfer.effectAllowed = "copyMove";
                        window.__w10Br.dndLog.push("dragstart");
                    });
                    tgt.addEventListener("dragenter", function() { window.__w10Br.dndLog.push("dragenter"); });
                    tgt.addEventListener("dragover", function(e) { e.preventDefault(); window.__w10Br.dndLog.push("dragover"); });
                    tgt.addEventListener("drop", function(e) { window.__w10Br.dndLog.push("drop:" + e.dataTransfer.getData("text/plain")); });
                    src.addEventListener("dragend", function() { window.__w10Br.dndLog.push("dragend"); });

                    // PerformanceObserver + mark/measure/clear
                    var obs = new PerformanceObserver(function(list) {
                        var entries = list.getEntries();
                        for (var i = 0; i < entries.length; i++) {
                            window.__w10Br.obsEntries.push(entries[i].name + ":" + entries[i].entryType);
                        }
                    });
                    obs.observe({ entryTypes: ["mark", "measure"] });
                    performance.mark("m1", { startTime: 10, detail: { k: 1 } });
                    performance.mark("m2", { startTime: 30 });
                    performance.measure("meas1", { start: "m1", end: "m2", detail: "d" });
                    performance.measure("meas2", { start: "m1", duration: 15 });
                    performance.measure("meas3", { end: "m2", duration: 5 });
                    var perfJson = performance.toJSON();
                    var markCount = performance.getEntriesByType("mark").length;
                    var byNameCount = performance.getEntriesByName("meas1", "measure").length;
                    var lnkPre = document.getElementById("lnkPre");
                    var relSup = lnkPre.relList && typeof lnkPre.relList.supports === "function" ? lnkPre.relList.supports("preload") : false;

                    // Web Animations with cubic-bezier & steps & keyframes
                    var animBox = document.getElementById("animBox");
                    var wa = animBox.animate(
                        [{ opacity: 0, offset: 0 }, { opacity: 0.5, offset: 0.5, easing: "steps(2, end)" }, { opacity: 1, offset: 1 }],
                        { duration: 200, delay: 0, endDelay: 10, iterations: 2, direction: "alternate", fill: "both", easing: "cubic-bezier(0.25, 0.1, 0.25, 1)" }
                    );
                    wa.pause();
                    wa.play();

                    // Clipboard writeText/readText & ClipboardItem write/read
                    var ci = new ClipboardItem({ "text/plain": new Blob(["clip-item-text"], { type: "text/plain" }) });
                    navigator.clipboard.writeText("clip-hello").then(function() {
                        return navigator.clipboard.readText();
                    }).then(function(txt) {
                        window.__w10Br.clipText = txt;
                        return navigator.clipboard.write([ci]);
                    }).then(function() {
                        return navigator.clipboard.read();
                    }).then(function(items) {
                        window.__w10Br.clipItemsCount = items.length;
                        return items[0].getType("text/plain").then(function(b) { return b.text(); });
                    }).then(function(bTxt) {
                        window.__w10Br.clipItemText = bTxt;
                        window.__w10Br.perfOk = typeof perfJson.timeOrigin === "number" && markCount === 2 && byNameCount === 1;
                        window.__w10Br.relSup = relSup;
                        window.__w10Br.done = true;
                    });
                })();
                """.trimIndent()
            )
            // Render & drive DnD pointer events from dragSrc center to dropTgt center
            runtime.renderDirtyTiles()
            val (_, coordsRaw) = runtime.evaluateJavaScript(
                "(function(){var s=document.getElementById('dragSrc').getBoundingClientRect(),t=document.getElementById('dropTgt').getBoundingClientRect();return [s.left+s.width/2,s.top+s.height/2,t.left+t.width/2,t.top+t.height/2].join(',');})()"
            )
            val coords = coordsRaw.orEmpty().split(",").mapNotNull { it.toFloatOrNull() }
            val sx = coords.getOrElse(0) { 20f }
            val sy = coords.getOrElse(1) { 20f }
            val tx = coords.getOrElse(2) { 20f }
            val ty = coords.getOrElse(3) { 75f }
            runtime.handlePointerEvent("down", sx, sy, 0)
            runtime.handlePointerEvent("move", tx, ty, 0)
            runtime.handlePointerEvent("up", tx, ty, 0)
            runtime.stepPeriodicTick(100f)

            pumpWave10BridgesUntil(runtime, "Boolean(window.__w10Br && window.__w10Br.done)")
            val out = runtime.evaluateJavaScript("JSON.stringify(window.__w10Br)").second.orEmpty()
            expect(jsErrors).toEqual(emptyList<String>())
            expect(out.contains("\"done\":true")).toBe(true)
            expect(out.contains("\"clipText\":\"clip-hello\"")).toBe(true)
            expect(out.contains("\"clipItemText\":\"clip-item-text\"")).toBe(true)
            expect(out.contains("\"perfOk\":true")).toBe(true)
            expect(out.contains("dragstart")).toBe(true)
            expect(out.contains("drop:dropped-hi")).toBe(true)
            expect(out.contains("dragend")).toBe(true)
        } finally {
            runtime.dispose()
        }
    }
}
