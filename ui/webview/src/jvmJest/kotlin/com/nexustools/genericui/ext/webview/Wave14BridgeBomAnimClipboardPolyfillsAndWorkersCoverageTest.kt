package com.nexustools.genericui.ext.webview

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostClipboard
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

private fun createW14BomRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    consoleMsgs: MutableList<String> = ArrayList(),
    storageEnabled: Boolean = true,
    workersEnabled: Boolean = true,
    onHostPluginRequest: (String, String, BinaryValue?) -> BinaryValue? = { _, _, _ -> null }
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_STORAGE to storageEnabled,
            WebViewCapabilities.FEATURE_WORKERS to workersEnabled
        ),
        userAgentOverride = "Wave14BomAgent/1.0",
        onConsoleMessage = { lvl, msg, _, _ -> consoleMsgs.add("$lvl:$msg") },
        onJavaScriptError = { jsErrors.add(it) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        onHostPluginRequest = onHostPluginRequest,
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

private fun pumpW14Bom(runtime: WebViewWorkerRuntime, expr: String, maxRounds: Int = 150) {
    for (i in 0 until maxRounds) {
        runtime.stepPeriodicTick(20f)
        runBlocking { delay(10L) }
        if (runtime.evaluateJavaScript(expr).second == "true") break
    }
}

@JestSuite
val wave14BridgeBomAnimClipboardPolyfillsAndWorkersCoverageSuite: JestSuiteNode = jestSuite("Wave14BridgeBomAnimClipboardPolyfillsAndWorkersCoverageTest") {

    it("covers NjsBomApisBridge URL/History/Timers/Encoding/TrustedTypes/Observers and disabled storage", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createW14BomRuntime(jsErrors, storageEnabled = true)
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                    <div id="obsRoot"><span id="obsChild">A</span></div>
                    <script>
                        function runBomSync() {
                            var errs = 0;
                            function mustThrow(fn) { try { fn(); } catch (e) { errs++; } }
                            // Call constructors without new + illegal chars in atob/btoa
                            var sp = URLSearchParams("a=1&&b");
                            var u1 = URL("https://alice@example.org/p?q=hello%20world#h");
                            var uData = URL("data:text/plain,hi");
                            var uBlob = URL("blob:https://w14-bom.test/id1");
                            var te = TextEncoder();
                            var td = TextDecoder();
                            var dp = DOMParser();
                            var ac = AbortController();
                            var asig = AbortSignal();
                            var po = new PerformanceObserver(function() {});
                            var nf = Intl.NumberFormat("en-US");
                            var df = Intl.DateTimeFormat("en-US");
                            var pr = Intl.PluralRules("en-US");
                            var rtf = Intl.RelativeTimeFormat("en-US");
                            var lf = Intl.ListFormat("en-US");
                            var col = Intl.Collator("en-US");
                            Intl.NumberFormat.supportedLocalesOf(["en-US"]);

                            mustThrow(function() { atob("!!!"); });
                            mustThrow(function() { btoa("\u0100"); });
                            mustThrow(function() { PerformanceObserver(function() {}); });
                            mustThrow(function() { new IntersectionObserverEntry(); });
                            mustThrow(function() { new ResizeObserver("not-fn"); });
                            mustThrow(function() { new IntersectionObserver("not-fn"); });
                            mustThrow(function() { new MutationObserver("not-fn"); });

                            // TrustedTypes
                            var pol = trustedTypes.createPolicy("p14", {});
                            var th = pol.createHTML("<b>1</b>");
                            var ts = pol.createScript("1+1");
                            var tu = pol.createScriptURL("https://w14-bom.test/a.js");
                            var ttOk = trustedTypes.isHTML(th) && trustedTypes.isScript(ts) && trustedTypes.isScriptURL(tu) &&
                                trustedTypes.getAttributeType("script", "src") === "TrustedScriptURL" &&
                                trustedTypes.getPropertyType("div", "innerHTML") === "TrustedHTML" &&
                                trustedTypes.getPropertyType("div", "src") === "TrustedScriptURL" &&
                                trustedTypes.getPropertyType("div", "title") === null;

                            // Non-function timer args + history replaceState
                            var t0 = setTimeout("noop", 10);
                            var i0 = setInterval("noop", 10);
                            var r0 = requestAnimationFrame("noop");
                            var id0 = requestIdleCallback("noop", { timeout: 10 });
                            history.replaceState({ k: 1 }, "", "/rep");
                            var anc = document.createElement("a");
                            anc.href = "https://old.test:8080/p";
                            anc.host = "w14-bom.test";

                            // Observers with attributeFilter + subtree
                            var moRecords = 0;
                            var mo = MutationObserver(function(recs) { moRecords += recs.length; });
                            var root = document.getElementById("obsRoot");
                            mo.observe(root, { childList: true, attributes: true, subtree: true, attributeFilter: ["data-x"] });
                            document.getElementById("obsChild").setAttribute("data-x", "1");
                            moRecords += mo.takeRecords().length;

                            var ro = ResizeObserver(function() {});
                            ro.observe(root);
                            ro.disconnect();

                            var io = IntersectionObserver(function() {}, { rootMargin: "10px 5%" });
                            io.observe(root);
                            io.disconnect();

                            return [
                                errs, sp.get("a"), sp.get("b") === "", u1.username === "alice",
                                uData.origin === "null", uBlob.protocol === "blob:",
                                te.encoding === "utf-8", td.encoding === "utf-8",
                                dp !== null, ac.signal.aborted === false, asig.aborted === false,
                                PerformanceObserver.supportedEntryTypes.length > 0,
                                nf.format(5), df.format(0).length > 0, pr.select(1), rtf.format(1, "day").length > 0,
                                lf.format(["a", "b"]).length > 0, col.compare("a", "b"),
                                ttOk, t0 === 0 && i0 === 0 && r0 === 0 && id0 === 0,
                                history.state.k === 1 && anc.host === "w14-bom.test", moRecords >= 1
                            ].join("|");
                        }
                        window.__w14BomRes = runBomSync();
                    </script>
                </body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://w14-bom.test/index.html")
            val (_, out) = runtime.evaluateJavaScript("window.__w14BomRes")
            expect(out).toEqual("7|1|true|true|true|true|true|true|true|true|true|true|5|true|one|true|true|-1|true|true|true|true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }

        // Verify disabled storage SecurityError branch
        val disabledRuntime = createW14BomRuntime(storageEnabled = false)
        try {
            disabledRuntime.loadHtml(
                "<!DOCTYPE html><html><body><script>window.__stErr = false; try { localStorage.length; } catch(e) { window.__stErr = e.name === 'SecurityError'; }</script></body></html>",
                "https://w14-bom.test/disabled.html"
            )
            expect(disabledRuntime.evaluateJavaScript("window.__stErr").second).toEqual("true")
        } finally {
            disabledRuntime.dispose()
        }
    }

    it("covers NjsWebAnimationsBridge timelines, easing, transform/rgba interpolation, direction, commitStyles, and cancel", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createW14BomRuntime(jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                    <div id="animEl" style="opacity: 0;">Box</div>
                    <script>
                        window.__w14AnimDone = false;
                        var errs = 0;
                        function mustThrow(fn) { try { fn(); } catch (e) { errs++; } }
                        function runAnimSetup() {
                            mustThrow(function() { new AnimationTimeline(); });
                            mustThrow(function() { AnimationTimeline(); });
                            mustThrow(function() { document.body.animate.call({}, [{ opacity: 0 }, { opacity: 1 }], 50); });
                            var tl = DocumentTimeline({ originTime: 10 });
                            var el = document.getElementById("animEl");
                            var kf = KeyframeEffect(el, [
                                { opacity: 0, backgroundColor: "rgba(0, 0, 0, 0.2)", transform: "translateX(0px)" },
                                { opacity: 1, backgroundColor: "rgba(200, 100, 50, 0.8)", transform: "translateX(100px)" }
                            ], {
                                duration: "100",
                                easing: "cubic-bezier(0.2, 0.8, 0.2, 1.0)",
                                fill: "forwards",
                                direction: "alternate",
                                iterations: 2
                            });
                            var anim = Animation(kf, tl);
                            anim.play();
                            anim.currentTime = 25;
                            var ctMid = anim.currentTime;
                            anim.playbackRate = 0;
                            anim.playbackRate = 1;
                            anim.commitStyles();
                            anim.persist();

                            // Step easing + mismatched transform args + cancel AbortError
                            var kfStep = el.animate([
                                { transform: "translateX(0px)" },
                                { transform: "translateX(20px, 10px)" }
                            ], { duration: "auto", easing: "steps(4, start)" });
                            var kfEnd = el.animate([{ opacity: 0 }, { opacity: 1 }], { duration: 100, easing: "steps(4, end)", direction: "alternate-reverse" });
                            kfEnd.currentTime = 50;
                            var cancelReasonName = "none";
                            kfEnd.finished.catch(function(e) { cancelReasonName = e.name; window.__w14AnimDone = true; });
                            kfEnd.cancel();
                            kfEnd.currentTime = null;
                            window.__kfStep = kfStep;

                            return [errs, tl.currentTime !== null, ctMid >= 24, el.getAnimations().length >= 1].join("|");
                        }
                        window.__w14AnimPre = runAnimSetup();
                    </script>
                </body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://w14-anim.test/index.html")
            pumpW14Bom(runtime, "window.__w14AnimDone === true")
            val (_, out) = runtime.evaluateJavaScript("window.__w14AnimPre + '|' + (window.__kfStep.playState === 'finished')")
            expect(out).toEqual("3|true|true|true|true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsEs6Polyfills Error subtypes, sparse arrays, TypedArray.from, WeakMap/WeakSet, Reflect, and Proxy function traps", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createW14BomRuntime(jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html><body><script>
                    function runPolyfillBasics(mustThrow) {
                        var e1 = TypeError("t1");
                        var e2 = RangeError("r1");
                        var e3 = SyntaxError("s1");
                        var e4 = ReferenceError("ref1");
                        var e5 = URIError("u1");
                        var de = DOMException("d1", "NotFoundError");
                        var ae = AggregateError([e1], "agg");

                        var sparse = { length: 4, 1: 10, 3: 30 };
                        var fRes = Array.prototype.filter.call(sparse, function(x) { return x > 15; });
                        var findUndef = Array.prototype.find.call(sparse, function() { return false; });
                        var findIdx = Array.prototype.findIndex.call(sparse, function(x) { return x === 10; });
                        var findIdxMiss = Array.prototype.findIndex.call(sparse, function() { return false; });
                        var someFalse = Array.prototype.some.call(sparse, function() { return false; });
                        var redVal = Array.prototype.reduce.call(sparse, function(a, b) { return a + b; });

                        var u8From = Uint8Array.from({ length: 2, 0: 7, 1: 9 });
                        var u8Sub = u8From.subarray(1, 2);
                        var arrFromLike = Array.from({ length: 2, 0: "x", 1: "y" });

                        var wm = WeakMap();
                        var ws = WeakSet();
                        var objKey = {};
                        wm.set(objKey, 42);
                        ws.add(objKey);
                        mustThrow(function() { Reflect.apply(123, null, []); });
                        mustThrow(function() { Reflect.construct(123, []); });
                        var extObj = { a: 1 };
                        var defTrue = Reflect.defineProperty(extObj, "b", { value: 2 });
                        var sealed = Object.freeze({ a: 1 });
                        mustThrow(function() { Reflect.defineProperty(sealed, "b", { value: 2 }); });
                        var desc = Reflect.getOwnPropertyDescriptor(sealed, "a");
                        var clonedU8 = structuredClone(u8From);

                        return [
                            e1.name === "TypeError", de.name === "NotFoundError", ae.errors.length === 1,
                            fRes.length === 1 && fRes[0] === 30, findUndef === undefined, findIdx === 1, findIdxMiss === -1,
                            someFalse === false, redVal === 40, u8Sub[0] === 9, arrFromLike.join(",") === "x,y",
                            wm.get(objKey) === 42 && ws.has(objKey), defTrue === true && extObj.b === 2 && desc.value === 1,
                            clonedU8[1] === 9
                        ];
                    }

                    function runProxyChecks(mustThrow) {
                        mustThrow(function() { Proxy({}, {}); });
                        mustThrow(function() { new Proxy(1, {}); });
                        mustThrow(function() { Proxy.revocable({}, 1); });
                        function baseFn(x) { this.x = x; return x * 2; }
                        var fnProxy = new Proxy(baseFn, {
                            apply: function(t, thisArg, args) { return t.apply(thisArg, args) + 1; },
                            construct: function(t, args) { return { made: args[0] }; },
                            get: function(t, k) { return k === "tag" ? "fnTag" : t[k]; },
                            set: function(t, k, v) { t[k] = v; return true; },
                            deleteProperty: function(t, k) { return delete t[k]; },
                            has: function(t, k) { return k === "ghost" || (k in t); },
                            ownKeys: function(t) { return Object.keys(t); },
                            getPrototypeOf: function(t) { return Object.getPrototypeOf(t); },
                            setPrototypeOf: function(t, p) { return Object.setPrototypeOf(t, p); }
                        });
                        var pCall = fnProxy(5);
                        var pNew = new fnProxy(9);
                        fnProxy.prop = "p";
                        var pHas = "ghost" in fnProxy;
                        var pDel = delete fnProxy.prop;
                        var fnPass = new Proxy(function(v) { return v + 10; }, {});
                        var pPassCall = fnPass(3);
                        var pPassNew = new fnPass();
                        fnPass.k = 1;
                        return [
                            pCall === 11, pNew.made === 9, fnProxy.tag === "fnTag", pHas && pDel,
                            pPassCall === 13 && typeof pPassNew === "object"
                        ];
                    }

                    function runPolyfillChecks() {
                        var errs = 0;
                        function mustThrow(fn) { try { fn(); } catch (e) { errs++; } }
                        var b = runPolyfillBasics(mustThrow);
                        var p = runProxyChecks(mustThrow);
                        return [errs].concat(b, p).join("|");
                    }
                    window.__w14PolyRes = runPolyfillChecks();
                </script></body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://w14-poly.test/index.html")
            val (_, out) = runtime.evaluateJavaScript("window.__w14PolyRes")
            expect(out).toEqual("6|true|true|true|true|true|true|true|true|true|true|true|true|true|true|true|true|true|true|true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsClipboardAndDnDBridge clipboard IPC, DataTransfer, pointer DnD, and keyboard shortcuts", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        var hostClipText = "initial-clip"
        val runtime = createW14BomRuntime(jsErrors, onHostPluginRequest = { pluginId, cmd, payload ->
            if (pluginId == WebViewHostClipboard.PLUGIN_ID) {
                when (cmd) {
                    WebViewHostClipboard.CMD_WRITE_TEXT -> {
                        hostClipText = payload?.get("text")?.asString().orEmpty()
                        BinaryValue.ofObject(mapOf("ok" to BinaryValue.ofBoolean(true)))
                    }
                    WebViewHostClipboard.CMD_READ_TEXT -> {
                        BinaryValue.ofObject(mapOf("text" to BinaryValue.ofString(hostClipText)))
                    }
                    else -> null
                }
            } else null
        })
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                    <div id="dragSrc" draggable="true" style="position:absolute;left:10px;top:10px;width:60px;height:40px;">DragMe</div>
                    <div id="dragCancel" draggable="true" style="position:absolute;left:10px;top:70px;width:60px;height:40px;">CancelDrag</div>
                    <div id="dropZone" contenteditable="true" style="position:absolute;left:120px;top:10px;width:120px;height:80px;">Drop</div>
                    <input id="clipIn" value="hello" style="position:absolute;left:120px;top:120px;width:120px;height:30px;">
                    <script>
                        window.__w14ClipDone = false;
                        window.__dndEvents = [];
                        var dt = DataTransfer();
                        var nullItem = dt.items.add(null);
                        var emptyItem = dt.items.add();
                        var oobItem = dt.items[99];

                        var dragCancel = document.getElementById("dragCancel");
                        dragCancel.addEventListener("dragstart", function(e) { e.preventDefault(); window.__dndEvents.push("cancel"); });

                        var dragSrc = document.getElementById("dragSrc");
                        dragSrc.addEventListener("dragstart", function(e) {
                            e.dataTransfer.setData("text/plain", "dropped-14");
                            window.__dndEvents.push("start");
                        });
                        dragSrc.addEventListener("dragend", function() { window.__dndEvents.push("end"); });

                        var dropZone = document.getElementById("dropZone");
                        dropZone.addEventListener("dragenter", function(e) { e.preventDefault(); window.__dndEvents.push("enter"); });
                        dropZone.addEventListener("dragover", function(e) { e.preventDefault(); window.__dndEvents.push("over"); });
                        dropZone.addEventListener("drop", function(e) { window.__dndEvents.push("drop:" + e.dataTransfer.getData("text/plain")); });

                        var clipIn = document.getElementById("clipIn");
                        clipIn.addEventListener("copy", function(e) { e.clipboardData.setData("text/plain", "copied14"); e.preventDefault(); });
                        clipIn.addEventListener("paste", function(e) { window.__pasted = e.clipboardData.getData("text/plain"); });

                        // Clipboard write with Promise representation + read()
                        var ci = new ClipboardItem({
                            "text/plain": Promise.resolve("async-clip-14")
                        });
                        navigator.clipboard.write([ci]).then(function() {
                            return navigator.clipboard.read();
                        }).then(function(items) {
                            return items[0].getType("text/plain").then(function(b) { return b.text(); });
                        }).then(function(txt) {
                            window.__clipRoundTrip = txt;
                            window.__clipItemNull = (nullItem === null && emptyItem === null && oobItem === undefined);
                            window.__w14ClipDone = true;
                        });
                    </script>
                </body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://w14-clip.test/index.html")
            runtime.stepPeriodicTick(16f)
            pumpW14Bom(runtime, "window.__w14ClipDone === true")

            // Test canceled dragstart on #dragCancel (10..70, 70..110)
            runtime.handlePointerEvent("down", 25f, 85f, 0)
            runtime.handlePointerEvent("move", 45f, 85f, 0)
            runtime.handlePointerEvent("up", 45f, 85f, 0)

            // Test right-click reset + successful drag from #dragSrc (25, 25) to #dropZone (150, 40)
            runtime.handlePointerEvent("down", 25f, 25f, 2)
            runtime.handlePointerEvent("down", 25f, 25f, 0)
            runtime.handlePointerEvent("move", 60f, 30f, 0)
            runtime.handlePointerEvent("move", 150f, 40f, 0)
            runtime.handlePointerEvent("up", 150f, 40f, 0)

            // Test Ctrl+C / Ctrl+V shortcuts on #clipIn
            val clipEl = runtime.engine.document.getElementById("clipIn")!!
            runtime.engine.document.activeElement = clipEl
            runtime.handleKeyEvent("down", "c", "KeyC", 67, shift = false, ctrl = true, alt = false, meta = false, text = "")
            runtime.handleKeyEvent("down", "v", "KeyV", 86, shift = false, ctrl = true, alt = false, meta = false, text = "")

            val (_, clipRes) = runtime.evaluateJavaScript("[window.__clipRoundTrip, window.__clipItemNull, window.__dndEvents.join(','), window.__pasted].join('|')")
            expect(clipRes).toEqual("async-clip-14|true|cancel,start,enter,over,drop:dropped-14,end|copied14")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsWebWorkersBridge dedicated/shared workers, port transfers, string timers, error events, and disabled capability", timeoutMs = 25_000L) {
        val jsErrors = ArrayList<String>()
        val consoleMsgs = ArrayList<String>()
        val runtime = createW14BomRuntime(jsErrors, consoleMsgs, workersEnabled = true)
        try {
            val workerJs = """
                console.log("wk-start");
                console.assert(false, "wk-assert-fail");
                var te = new TextEncoder();
                var td = new TextDecoder();
                var decEmpty = td.decode(null);
                var enc = te.encode("hi");
                var b64 = btoa("abc");
                setTimeout("self.postMessage('str-timer:' + decEmpty + ':' + td.decode(enc) + ':' + atob(b64))", 0);
                self.onmessage = function(ev) {
                    if (ev.ports && ev.ports.length > 0) {
                        var p = ev.ports[0];
                        p.onmessage = function(pe) { p.postMessage("port-reply:" + pe.data); };
                        p.start();
                    } else if (ev.data === "boom") {
                        throw new Error("worker-boom");
                    }
                };
            """.trimIndent()

            val sharedJs = """
                self.onconnect = function(ev) {
                    var p = ev.ports[0];
                    p.onmessage = function(me) { p.postMessage("shared:" + me.data); };
                    p.start();
                };
            """.trimIndent()

            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                when {
                    reqUrl.endsWith("/wk14.js") -> WebResourceResult(reqUrl, 200, "OK", "application/javascript", bytes = workerJs.encodeToByteArray())
                    reqUrl.endsWith("/sw14.js") -> WebResourceResult(reqUrl, 200, "OK", "application/javascript", bytes = sharedJs.encodeToByteArray())
                    else -> WebResourceResult(reqUrl, 404, "Not Found", "text/plain", bytes = ByteArray(0))
                }
            }

            val html = """
                <!DOCTYPE html>
                <html><body><script>
                    window.__w14WkDone = false;
                    var errs = 0;
                    try { new MessagePort(); } catch (e) { errs++; }

                    var msgs = [];
                    var gotStr = false;
                    var gotPort = false;
                    var gotErr = false;
                    var gotShared = false;
                    function checkDone() {
                        if (gotStr && gotPort && gotErr && gotShared && !window.__w14WkDone) {
                            wk.terminate();
                            sw.port.close();
                            window.__w14WkDone = true;
                        }
                    }

                    var wk = Worker("/wk14.js");
                    var mc = MessageChannel();
                    wk.onmessage = function(ev) {
                        msgs.push(ev.data);
                        if (ev.data.indexOf("str-timer:") === 0) {
                            gotStr = true;
                            wk.postMessage({ kind: "port" }, [mc.port2]);
                            mc.port1.postMessage("ping14");
                        }
                        checkDone();
                    };
                    mc.port1.onmessage = function(ev) {
                        msgs.push(ev.data);
                        gotPort = true;
                        wk.postMessage("boom");
                        checkDone();
                    };
                    wk.onerror = function(ev) {
                        msgs.push("err:" + (ev.message || "caught"));
                        gotErr = true;
                        checkDone();
                    };

                    var sw = SharedWorker("/sw14.js");
                    sw.port.onmessage = function(ev) {
                        msgs.push(ev.data);
                        gotShared = true;
                        checkDone();
                    };
                    sw.port.start();
                    sw.port.postMessage("s14");

                    var badWk = new Worker("/missing-wk.js");
                    badWk.onerror = function() { window.__badWkErr = true; };

                    window.__w14WkPoll = function() {
                        return window.__w14WkDone === true && window.__badWkErr === true;
                    };
                    window.__w14WkSummary = function() {
                        return errs + "|" + msgs.join(",");
                    };
                </script></body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://w14-wk.test/index.html")
            pumpW14Bom(runtime, "window.__w14WkPoll() === true", maxRounds = 200)
            val (_, out) = runtime.evaluateJavaScript("window.__w14WkSummary()")
            expect(out?.contains("str-timer::hi:abc") == true).toBe(true)
            expect(out?.contains("port-reply:ping14") == true).toBe(true)
            expect(out?.contains("shared:s14") == true).toBe(true)
            expect(out?.contains("err:") == true).toBe(true)
            expect(consoleMsgs.any { it.contains("wk-assert-fail") }).toBe(true)
        } finally {
            runtime.dispose()
        }

        // Disabled workers capability throws SecurityError
        val noWorkers = createW14BomRuntime(workersEnabled = false)
        try {
            noWorkers.loadHtml(
                "<!DOCTYPE html><html><body><script>window.__wkSec = 0; try { new Worker('/a.js'); } catch(e) { if (e.name==='SecurityError') window.__wkSec++; } try { new SharedWorker('/b.js'); } catch(e) { if (e.name==='SecurityError') window.__wkSec++; }</script></body></html>",
                "https://w14-wk.test/off.html"
            )
            expect(noWorkers.evaluateJavaScript("window.__wkSec").second).toEqual("2")
        } finally {
            noWorkers.dispose()
        }
    }
}
