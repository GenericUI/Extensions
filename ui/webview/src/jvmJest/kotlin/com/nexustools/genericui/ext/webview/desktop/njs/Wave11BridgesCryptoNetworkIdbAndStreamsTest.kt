@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostClipboard
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostUiBridgeTestHooks
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.Undefined
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

private fun createWave11BridgesRuntime(jsErrors: MutableList<String> = ArrayList()): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_STORAGE to true,
            WebViewCapabilities.FEATURE_WORKERS to true
        ),
        userAgentOverride = "Wave11Agent/1.0",
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { jsErrors.add(it) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

private fun pumpWave11BridgesUntil(runtime: WebViewWorkerRuntime, expr: String, maxRounds: Int = 80) {
    for (i in 0 until maxRounds) {
        runtime.stepPeriodicTick(16f)
        runBlocking { delay(5L) }
        if (runtime.evaluateJavaScript(expr).second == "true") break
    }
}

private class Wave11DirectBridgeRig {
    val cache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    val global: Global
    val scheduler = NjsEventScheduler()
    val events: NjsDomEventSystem
    val engine = WebAlienDocumentEngine(
        initialWidth = 800,
        initialHeight = 600,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_STORAGE to true,
            WebViewCapabilities.FEATURE_WORKERS to true
        )
    )
    val registry: NjsDomNodeRegistry
    val bom: NjsBomApisBridge
    val network: NjsNetworkAndHostBridge
    val editing: NjsEditingAndSelectionBridge
    val clipboard: NjsClipboardAndDnDBridge
    val writableStreams: NjsWritableStreamBridge
    val resourceHints: NjsResourceHintsAndPerfBridge
    val fullscreenAndPointerLock: NjsFullscreenAndPointerLockBridge
    private var headlessClipText: String? = null

    init {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        global = Global(RuntimeCompiler(cache)).apply { initStandards() }
        val windowObj: GenericObject = global
        for (alias in listOf("window", "self", "globalThis", "top", "parent")) {
            windowObj.setHidden(alias, windowObj)
        }
        NjsEs6Polyfills.install(global, scheduler)
        events = NjsDomEventSystem(global, scheduler).apply {
            windowObject = windowObj
            attachEventTargetMethods(windowObj, windowObj)
            installConstructors()
        }
        registry = NjsDomNodeRegistry(global, engine, events).apply {
            windowObject = windowObj
            installConstructors()
        }
        bom = NjsBomApisBridge(
            jsGlobal = global,
            engine = engine,
            scheduler = scheduler,
            events = events,
            registry = registry,
            windowObj = windowObj,
            userAgentOverride = null,
            onNavigateRequest = {},
            onReloadRequest = {},
            onConsoleLog = { _, _ -> }
        ).apply {
            install()
            syncForNewDocument(engine.document.url, resetHistory = true)
        }
        windowObj.setHidden("document", registry.wrapNode(engine.document))
        network = NjsNetworkAndHostBridge(
            jsGlobal = global,
            engine = engine,
            scheduler = scheduler,
            events = events,
            registry = registry,
            bomBridge = bom,
            windowObj = windowObj,
            onConsoleLog = { _, _ -> },
            onPostMessageToHost = {},
            onHostBridgeCall = { _, _ -> "{}" }
        ).apply { install() }
        editing = NjsEditingAndSelectionBridge(
            jsGlobal = global,
            engine = engine,
            registry = registry,
            events = events,
            scheduler = scheduler,
            windowObj = windowObj
        ).apply { install() }
        clipboard = NjsClipboardAndDnDBridge(
            jsGlobal = global,
            engine = engine,
            registry = registry,
            events = events,
            scheduler = scheduler,
            windowObj = windowObj,
            editingBridge = editing,
            onHostPluginRequest = { pluginId, command, payload ->
                if (pluginId == WebViewHostClipboard.PLUGIN_ID) {
                    try {
                        WebViewHostClipboard.handleHostClipboardRequest(command, payload)
                    } catch (_: UnsupportedBackendCapabilityException) {
                        when (command) {
                            WebViewHostClipboard.CMD_WRITE_TEXT -> {
                                headlessClipText = payload?.get("text")?.takeIf { !it.isNull }?.asString() ?: ""
                                BinaryValue.ofObject(linkedMapOf("ok" to BinaryValue.ofBoolean(true)))
                            }
                            WebViewHostClipboard.CMD_READ_TEXT -> {
                                BinaryValue.ofObject(linkedMapOf("text" to (headlessClipText?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null)))
                            }
                            else -> null
                        }
                    }
                } else {
                    null
                }
            }
        ).apply { install() }
        writableStreams = NjsWritableStreamBridge(global, windowObj).apply { install() }
        resourceHints = NjsResourceHintsAndPerfBridge(
            jsGlobal = global,
            engine = engine,
            scheduler = scheduler,
            windowObj = windowObj
        ).apply { install() }
        fullscreenAndPointerLock = NjsFullscreenAndPointerLockBridge(
            jsGlobal = global,
            engine = engine,
            registry = registry,
            events = events,
            windowObj = windowObj
        ).apply { install() }
    }

    fun dispose() {
        scheduler.clearAll()
        fullscreenAndPointerLock.dispose()
        writableStreams.dispose()
        network.dispose()
        bom.clearTransientState()
        events.clearAll()
        engine.dispose()
    }
}

@JestSuite
val wave11BridgesCryptoNetworkIdbAndStreamsSuite: JestSuiteNode = jestSuite("Wave11BridgesCryptoNetworkIdbAndStreamsTest") {

    afterEach {
        WebViewHostUiBridgeTestHooks.reset()
    }

    it("covers NjsNetworkAndHostBridge CORS preflight pass/fail, File ctor, iterable Headers, and NjsBomApisBridge Worker/MessageChannel/Anchor/Observers", timeoutMs = 25_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave11BridgesRuntime(jsErrors)
        try {
            val corsOkCalls = java.util.concurrent.atomic.AtomicInteger(0)
            val fetchedUrls = java.util.concurrent.CopyOnWriteArrayList<String>()
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                fetchedUrls.add(reqUrl)
                when {
                    reqUrl == "https://cors-ok.test/api" && corsOkCalls.getAndIncrement() == 0 -> WebResourceResult(
                        url = reqUrl,
                        status = 204,
                        statusText = "No Content",
                        mimeType = "text/plain",
                        headers = mapOf(
                            "access-control-allow-origin" to "*",
                            "access-control-allow-methods" to "GET, POST, OPTIONS",
                            "access-control-allow-headers" to "x-custom"
                        )
                    )
                    reqUrl == "https://cors-ok.test/api" -> WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "application/json",
                        headers = mapOf("access-control-allow-origin" to "*", "content-type" to "application/json"),
                        bytes = """{"cors":"ok"}""".encodeToByteArray()
                    )
                    reqUrl == "https://cors-fail.test/api" -> WebResourceResult(
                        url = reqUrl,
                        status = 403,
                        statusText = "Forbidden",
                        mimeType = "text/plain"
                    )
                    reqUrl == "https://origin-a.test/bad-worker.js" -> WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "application/javascript",
                        bytes = "throw new Error('workerboom');".encodeToByteArray()
                    )
                    else -> WebResourceResult(reqUrl, 404, "Not Found", "text/plain")
                }
            }

            // First document with ResizeObserver & IntersectionObserver so second loadHtml resets them
            runtime.loadHtml("<!DOCTYPE html><html><body><div id='obs1'>a</div></body></html>", "https://origin-a.test/first")
            runtime.evaluateJavaScript(
                """
                var ro = new ResizeObserver(function() {});
                ro.observe(document.getElementById("obs1"));
                var io = new IntersectionObserver(function() {});
                io.observe(document.getElementById("obs1"));
                """.trimIndent()
            )

            runtime.loadHtml(
                "<!DOCTYPE html><html><body><a id='anc' href='https://sub.host.test:8443/path/x?a=1#h'>L</a></body></html>",
                "https://origin-a.test/"
            )

            runtime.evaluateJavaScript(
                """
                window.__w11NetDone = false;
                window.__w11NetRes = null;
                (function() {
                    var anc = document.getElementById("anc");
                    var h1 = anc.hostname;
                    var p1 = anc.port;
                    anc.hostname = "changed.host.test";
                    anc.port = "9090";

                    var f = new File(["abc"], "hello.txt", { type: "TEXT/PLAIN", lastModified: 12345 });
                    var hdrMap = new Headers(new Map([["x-one", "1"], ["x-two", "2"]]));
                    var hdrNested = new Headers(new Set([new Set(["x-set", "9"])]));
                    var badHdr = false;
                    try { new Headers(new Set([["onlyOne"]])); } catch (e) { badHdr = true; }

                    var mc = new MessageChannel();
                    var mcP = new Promise(function(resolve) {
                        mc.port2.addEventListener("message", function(ev) { resolve(ev.data); });
                        mc.port2.start();
                        mc.port1.postMessage("ping-mc");
                    });

                    var wErrCount = 0;
                    var w = new Worker("https://origin-a.test/bad-worker.js");
                    w.addEventListener("error", function() { wErrCount++; });

                    Promise.all([
                        fetch("https://cors-ok.test/api", {
                            method: "POST",
                            headers: { "X-Custom": "yes" },
                            body: "body=1"
                        }).then(function(r) { return r.json(); }),
                        fetch("https://cors-fail.test/api", {
                            method: "POST",
                            headers: { "X-Custom": "no" },
                            body: "body=2"
                        }).catch(function(e) { return "corsFail:" + (e.name || "Error"); }),
                        mcP
                    ]).then(function(results) {
                        window.__w11NetRes = {
                            ancBefore: [h1, p1],
                            ancAfter: [anc.hostname, anc.port],
                            fileInfo: [f.name, f.type, f.lastModified, f.size],
                            hdrTwo: hdrMap.get("x-two"),
                            hdrSet: hdrNested.get("x-set"),
                            badHdr: badHdr,
                            mcMsg: results[2],
                            wErrCount: wErrCount,
                            corsOk: results[0].cors,
                            corsFail: results[1]
                        };
                        window.__w11NetDone = true;
                    });
                })();
                """.trimIndent()
            )
            pumpWave11BridgesUntil(runtime, "window.__w11NetDone === true")
            val (_, netJson) = runtime.evaluateJavaScript("JSON.stringify(window.__w11NetRes)")
            val netOut = netJson.orEmpty()
            expect(corsOkCalls.get()).toBe(2)
            expect(fetchedUrls.contains("https://cors-fail.test/api")).toBe(true)
            expect(netOut.contains("\"ancBefore\":[\"sub.host.test\",\"8443\"]")).toBe(true)
            expect(netOut.contains("\"ancAfter\":[\"changed.host.test\",\"9090\"]")).toBe(true)
            expect(netOut.contains("\"fileInfo\":[\"hello.txt\",\"text/plain\",12345,3]")).toBe(true)
            expect(netOut.contains("\"hdrTwo\":\"2\"")).toBe(true)
            expect(netOut.contains("\"hdrSet\":\"9\"")).toBe(true)
            expect(netOut.contains("\"badHdr\":true")).toBe(true)
            expect(netOut.contains("\"mcMsg\":\"ping-mc\"")).toBe(true)
            expect(netOut.contains("\"corsOk\":\"ok\"")).toBe(true)
            expect(netOut.contains("\"corsFail\":\"corsFail:")).toBe(true)
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsWebCryptoBridge ECDSA PKCS8 DER public-key tag & AES-CTR invalid length, NjsIndexedDbBridge binary keys, and NjsWebAnimationsBridge cubic-bezier/kebab-case", timeoutMs = 25_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave11BridgesRuntime(jsErrors)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body><div id='animEl'>A</div></body></html>", "https://w11-crypto-idb.test/")
            runtime.evaluateJavaScript(
                """
                window.__w11CidDone = false;
                window.__w11CidRes = null;
                (function() {
                    var animEl = document.getElementById("animEl");
                    var anim = animEl.animate(
                        [{ "background-color": "rgb(0, 0, 0)", opacity: 0 }, { "background-color": "rgb(255, 255, 255)", opacity: 1 }],
                        { duration: 60, fill: "forwards", easing: "cubic-bezier(0.05, 0.95, 0.15, 0.99)" }
                    );
                    anim.finish();

                    var ecP = crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-256" }, true, ["sign", "verify"]).then(function(kp) {
                        return crypto.subtle.exportKey("pkcs8", kp.privateKey).then(function(pk8) {
                            return crypto.subtle.importKey("pkcs8", pk8, { name: "ECDSA", namedCurve: "P-256" }, true, ["sign"]);
                        }).then(function(imp) {
                            return crypto.subtle.exportKey("jwk", imp);
                        });
                    });

                    var ctrErrP = crypto.subtle.generateKey({ name: "AES-CTR", length: 128 }, true, ["encrypt"]).then(function(k) {
                        var iv = new Uint8Array(16);
                        return Promise.all([
                            crypto.subtle.encrypt({ name: "AES-CTR", counter: iv }, k, new Uint8Array(4)).catch(function(e) { return e.name; }),
                            crypto.subtle.encrypt({ name: "AES-CTR", counter: iv, length: 0 }, k, new Uint8Array(4)).catch(function(e) { return e.name; })
                        ]);
                    });

                    var idbP = new Promise(function(resolve) {
                        var req = indexedDB.open("w11binDb", 1);
                        req.onupgradeneeded = function(ev) {
                            var db = ev.target.result;
                            db.createObjectStore("binStore");
                        };
                        req.onsuccess = function(ev) {
                            var db = ev.target.result;
                            var tx = db.transaction("binStore", "readwrite");
                            var store = tx.objectStore("binStore");
                            var rawKey = new Uint8Array([1, 2, 3, 4]);
                            var buf = new ArrayBuffer(8);
                            var view = new Uint8Array(buf, 2, 3);
                            view[0] = 9; view[1] = 8; view[2] = 7;
                            store.put("v1", rawKey);
                            store.put("v2", new DataView(buf, 2, 3));
                            var g1 = store.get(rawKey);
                            var g2 = store.get(new Uint8Array([9, 8, 7]));
                            tx.oncomplete = function() {
                                resolve([g1.result, g2.result]);
                            };
                        };
                    });

                    Promise.all([ecP, ctrErrP, idbP]).then(function(all) {
                        window.__w11CidRes = {
                            ecKty: all[0].kty,
                            ecCrv: all[0].crv,
                            ctrErrs: all[1],
                            idbVals: all[2],
                            animState: anim.playState
                        };
                        window.__w11CidDone = true;
                    });
                })();
                """.trimIndent()
            )
            pumpWave11BridgesUntil(runtime, "window.__w11CidDone === true")
            val (_, cidJson) = runtime.evaluateJavaScript("JSON.stringify(window.__w11CidRes)")
            val cidOut = cidJson.orEmpty()
            expect(jsErrors).toEqual(emptyList<String>())
            expect(cidOut.contains("\"ecKty\":\"EC\"")).toBe(true)
            expect(cidOut.contains("\"ecCrv\":\"P-256\"")).toBe(true)
            expect(cidOut.contains("\"ctrErrs\":[\"OperationError\",\"OperationError\"]")).toBe(true)
            expect(cidOut.contains("\"idbVals\":[\"v1\",\"v2\"]")).toBe(true)
            expect(cidOut.contains("\"animState\":\"finished\"")).toBe(true)
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsWritableStreamBridge, NjsClipboardAndDnDBridge, NjsFullscreenAndPointerLockBridge, NjsResourceHintsAndPerfBridge, and WebFileListBuilder", timeoutMs = 20_000L) {
        val rig = Wave11DirectBridgeRig()
        try {
            val doc = rig.engine.document
            val html = doc.createElement("html")
            val body = doc.createElement("body")
            html.appendChild(body)
            doc.appendChild(html)
            doc.documentElement = html

            val dragSrc = doc.createElement("div").apply { setAttribute("id", "dragSrc"); setAttribute("draggable", "true") }
            val dropZone = doc.createElement("div").apply { setAttribute("id", "dropZone") }
            val otherEl = doc.createElement("div").apply { setAttribute("id", "otherEl") }
            val lnk = doc.createElement("link").apply { setAttribute("id", "hintLnk"); setAttribute("rel", "preload canonical") }
            body.appendChild(dragSrc)
            body.appendChild(dropZone)
            body.appendChild(otherEl)
            body.appendChild(lnk)

            // NjsWritableStreamBridge ctor getters & JS writer/async-start/transform cancel/abort
            expect(rig.writableStreams.getWritableStreamCtor().name()).toEqual("WritableStream")
            expect(rig.writableStreams.getTransformStreamCtor().name()).toEqual("TransformStream")
            expect(rig.writableStreams.getCountQueuingStrategyCtor().name()).toEqual("CountQueuingStrategy")
            expect(rig.writableStreams.getByteLengthQueuingStrategyCtor().name()).toEqual("ByteLengthQueuingStrategy")

            val compiler = rig.global.compiler
            val scope = com.nexustools.njs.runtime.Scope(rig.global)
            fun evalDirect(js: String): String {
                val src = NjsEs6Preprocessor.preprocess(js)
                val compiled = compiler?.compile(src, "wave11-direct.js", false)
                return compiled?.exec(rig.global, scope)?.toString().orEmpty()
            }

            // Test WritableStreamDefaultWriter, async start fulfill/reject, empty sink write, TransformStream cancel/abort, Clipboard/DataTransfer illegal ctors, Performance marks/measures/relList
            val directSetup = evalDirect(
                """
                (function() {
                    var wsEmpty = new WritableStream({});
                    var directWriter = new WritableStreamDefaultWriter(wsEmpty);
                    var lockErr = false;
                    try { new WritableStreamDefaultWriter(wsEmpty); } catch (e) { lockErr = true; }
                    directWriter.write("chunk1");
                    directWriter.close();

                    var wsAsyncOk = new WritableStream({
                        start: function() { return Promise.resolve(); },
                        write: function(c) {}
                    });
                    var w2 = wsAsyncOk.getWriter();
                    w2.write("a");

                    var wsAsyncFail = new WritableStream({
                        start: function() { return Promise.reject(new Error("boomStart")); }
                    });
                    wsAsyncFail.getWriter().closed.catch(function(e) { window.__wsFailErr = String(e); });

                    var tsCanceled = false;
                    var tsAborted = false;
                    var ts1 = new TransformStream({ cancel: function() { tsCanceled = true; } });
                    ts1.readable.cancel("stop");
                    var ts2 = new TransformStream({ cancel: function() { tsAborted = true; } });
                    ts2.writable.abort("abortReason");

                    // Clipboard / DataTransfer illegal constructors + ClipboardItem + DragEvent
                    var illegalCount = 0;
                    try { new DataTransferItem(); } catch (e) { illegalCount++; }
                    try { new DataTransferItemList(); } catch (e) { illegalCount++; }
                    try { new Clipboard(); } catch (e) { illegalCount++; }
                    var ci = new ClipboardItem({ "text/plain": "hello" });
                    var de = new DragEvent("dragover", { bubbles: true, cancelable: true });
                    var ce = new ClipboardEvent("copy", { bubbles: true, cancelable: true });

                    // Performance mark/measure/clearMarks/clearMeasures + missing mark error + link relList.supports
                    performance.mark("mA");
                    performance.mark("mB");
                    performance.measure("mAB", "mA", "mB");
                    var badMeasure = false;
                    try { performance.measure("badM", "missingMarkName"); } catch (e) { badMeasure = true; }
                    var byName = performance.getEntriesByName("mA", "mark").length;
                    performance.clearMarks("mA");
                    performance.clearMarks();
                    performance.clearMeasures();
                    var lnk = document.getElementById("hintLnk");
                    var supPreload = lnk.relList.supports("preload");
                    var hasCanon = lnk.relList.contains("canonical");
                    lnk.relList.value = "prefetch";

                    // Fullscreen & PointerLock disconnected error + connected enter
                    var detached = document.createElement("div");
                    var fsErrCount = 0;
                    detached.addEventListener("fullscreenerror", function() { fsErrCount++; });
                    detached.requestFullscreen().catch(function() {});
                    var plErrCount = 0;
                    document.addEventListener("pointerlockerror", function() { plErrCount++; });
                    detached.requestPointerLock().catch(function() {});

                    var dz = document.getElementById("dropZone");
                    dz.addEventListener("dragover", function(ev) { ev.preventDefault(); });
                    dz.requestFullscreen();
                    dz.requestPointerLock();

                    return JSON.stringify({
                        lockErr: lockErr,
                        tsCanceled: tsCanceled,
                        tsAborted: tsAborted,
                        illegalCount: illegalCount,
                        ciTypes: ci.types.length,
                        deType: de.type,
                        ceType: ce.type,
                        badMeasure: badMeasure,
                        byName: byName,
                        supPreload: supPreload,
                        hasCanon: hasCanon,
                        lnkVal: lnk.relList.value,
                        fsErrCount: fsErrCount,
                        plErrCount: plErrCount
                    });
                })();
                """.trimIndent()
            )
            rig.scheduler.drainMicrotasks()
            rig.scheduler.flushReadyTimersAndPump()
            rig.scheduler.drainMicrotasks()

            expect(directSetup.contains("\"lockErr\":true")).toBe(true)
            expect(directSetup.contains("\"tsCanceled\":true")).toBe(true)
            expect(directSetup.contains("\"tsAborted\":true")).toBe(true)
            expect(directSetup.contains("\"illegalCount\":3")).toBe(true)
            expect(directSetup.contains("\"ciTypes\":1")).toBe(true)
            expect(directSetup.contains("\"deType\":\"dragover\"")).toBe(true)
            expect(directSetup.contains("\"ceType\":\"copy\"")).toBe(true)
            expect(directSetup.contains("\"badMeasure\":true")).toBe(true)
            expect(directSetup.contains("\"byName\":1")).toBe(true)
            expect(directSetup.contains("\"supPreload\":true")).toBe(true)
            expect(directSetup.contains("\"hasCanon\":true")).toBe(true)
            expect(directSetup.contains("\"lnkVal\":\"prefetch\"")).toBe(true)
            expect(directSetup.contains("\"fsErrCount\":1")).toBe(true)
            expect(directSetup.contains("\"plErrCount\":1")).toBe(true)

            // Kotlin-side Fullscreen / PointerLock state & host exit
            expect(rig.fullscreenAndPointerLock.isElementFullscreen(dropZone)).toBe(true)
            expect(rig.fullscreenAndPointerLock.currentFullscreenElement() === dropZone).toBe(true)
            expect(rig.fullscreenAndPointerLock.currentPointerLockElement() === dropZone).toBe(true)
            expect(rig.fullscreenAndPointerLock.isPointerLocked()).toBe(true)
            rig.fullscreenAndPointerLock.exitFullscreenFromHost()
            rig.fullscreenAndPointerLock.exitPointerLockFromHost()
            expect(rig.fullscreenAndPointerLock.currentFullscreenElement() == null).toBe(true)
            expect(rig.fullscreenAndPointerLock.isPointerLocked()).toBe(false)

            // Kotlin-side DnD pointer transitions (dragleave on target change and on leaving droppable target)
            rig.clipboard.onPointerDown(10.0, 10.0, 0, dragSrc)
            rig.clipboard.onPointerMove(25.0, 10.0, 0, dropZone)
            rig.clipboard.onPointerMove(35.0, 10.0, 0, otherEl)
            rig.clipboard.onPointerMove(45.0, 10.0, 0, null)
            rig.clipboard.onPointerUp(45.0, 10.0, 0, null)

            // ResourceHints resetEntries
            expect(rig.resourceHints.isSupportedLinkRel("preload")).toBe(true)
            rig.resourceHints.resetEntries()
            expect(rig.resourceHints.getDispatchedHints().isEmpty()).toBe(true)

            // WebFileListBuilder payload & fresh global install + headless chooser guard
            val freshGlobal = Global(RuntimeCompiler(rig.cache)).apply { initStandards() }
            val builtFile = WebFileListBuilder.createFileObject(freshGlobal, "sample.txt", "hello".encodeToByteArray(), "text/plain")
            val builtList = WebFileListBuilder.createFileListFromFiles(freshGlobal, listOf(builtFile))
            expect(WebFileListBuilder.isFileList(builtList)).toBe(true)
            expect(WebFileListBuilder.unwrapFileList(builtList).size).toBe(1)

            val payloadObj = BinaryValue.ofObject(
                mapOf(
                    "files" to BinaryValue.ofArray(
                        listOf(
                            BinaryValue.ofObject(
                                mapOf(
                                    "name" to BinaryValue.ofString("inline.bin"),
                                    "mimeType" to BinaryValue.ofString("application/octet-stream"),
                                    "bytes" to BinaryValue.ofBytes(byteArrayOf(1, 2, 3))
                                )
                            )
                        )
                    )
                )
            )
            val fromPayload = WebFileListBuilder.createFileListFromPayload(freshGlobal, payloadObj)
            expect(WebFileListBuilder.unwrapFileList(fromPayload).size).toBe(1)

            expect(WebFileListBuilder.handleHostFileChooserRequest("unknown.cmd", null) == null).toBe(true)
            WebViewHostUiBridgeTestHooks.uiLoopActiveOverride.store(false)
            val emptyChooser = WebFileListBuilder.handleHostFileChooserRequest(WebFileListBuilder.CMD_OPEN, null)
            expect(emptyChooser != null && emptyChooser.arrayElements.isEmpty()).toBe(true)
        } finally {
            rig.dispose()
        }
    }
}
