package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsBomApisBridge
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomEventSystem
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomNodeRegistry
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEs6Polyfills
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEventScheduler
import com.nexustools.genericui.ext.webview.desktop.njs.WebFileListBuilder
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.Scope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

private fun createWave7NetRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    storageEnabled: Boolean = true
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_STORAGE to storageEnabled
        ),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { jsErrors.add(it) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

private fun pumpWave7Until(runtime: WebViewWorkerRuntime, expr: String, maxRounds: Int = 60) {
    for (i in 0 until maxRounds) {
        runtime.stepPeriodicTick(16f)
        runBlocking { delay(5L) }
        if (runtime.evaluateJavaScript(expr).second == "true") break
    }
}

@JestSuite
val wave7BomIdbCryptoNetworkSuite: JestSuiteNode = jestSuite("Wave7BomIdbCryptoNetworkTest") {

    it("covers standalone NjsBomApisBridge crypto.getRandomValues/randomUUID, performance.measure, PerformanceObserver, location.replace, and 3-token rootMargin", timeoutMs = 15_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val g = Global(RuntimeCompiler()).apply { initStandards() }
        val scope = Scope(g)
        scope.enter()
        val engine = WebAlienDocumentEngine(640, 480, WebViewResolvedCapabilities())
        val navTargets = ArrayList<String>()
        try {
            val sched = NjsEventScheduler()
            NjsEs6Polyfills.install(g, sched)
            val evts = NjsDomEventSystem(g, sched).apply {
                windowObject = g
                attachEventTargetMethods(g, g)
                installConstructors()
            }
            val reg = NjsDomNodeRegistry(g, engine, evts).apply {
                windowObject = g
                installConstructors()
            }
            engine.replaceDocument(
                WebDomHtmlParser.toWebDomDocument(
                    DomHandler.parseDocument("<!DOCTYPE html><html><body></body></html>", WebDomHtmlParser.HTML_OPTIONS),
                    "https://start.test/"
                )
            )
            g.setHidden("document", reg.wrapNode(engine.document))
            val bom = NjsBomApisBridge(
                jsGlobal = g,
                engine = engine,
                scheduler = sched,
                events = evts,
                registry = reg,
                windowObj = g,
                userAgentOverride = null,
                onNavigateRequest = { navTargets.add(it) },
                onReloadRequest = {},
                onConsoleLog = { _, _ -> }
            ).also { it.install() }

            val code = """
                var u8 = crypto.getRandomValues(new Uint8Array(4));
                var uc = crypto.getRandomValues(new Uint8ClampedArray(4));
                var i8 = crypto.getRandomValues(new Int8Array(4));
                var u16 = crypto.getRandomValues(new Uint16Array(2));
                var i16 = crypto.getRandomValues(new Int16Array(2));
                var u32 = crypto.getRandomValues(new Uint32Array(2));
                var i32 = crypto.getRandomValues(new Int32Array(2));
                var arr = crypto.getRandomValues([0, 0, 0]);
                var randErr = '';
                try { crypto.getRandomValues(); } catch (e) { randErr = e.name; }
                var uuid = crypto.randomUUID();

                performance.mark('a');
                performance.mark('b');
                var m1 = performance.measure('m1', 'a', 'b');
                var m2 = performance.measure('m2');
                var po = new PerformanceObserver(function() {});
                po.observe({ entryTypes: ['mark'] });
                var poLen = po.takeRecords().length;
                po.disconnect();

                var div = document.createElement('div');
                document.body.appendChild(div);
                var io3 = new IntersectionObserver(function() {}, { rootMargin: '10px 20px 30px' });
                io3.observe(div);
                var ro = new ResizeObserver(function() {});
                ro.observe(div);

                location.href = 'https://start.test/p';
                location.replace('/replaced');

                __w7BomOut = [
                    u8.length, uc.length, i8.length, u16.length, i16.length, u32.length, i32.length, arr.length,
                    randErr, uuid.length, m1.name, m2.name, poLen
                ].join('|');
            """.trimIndent()
            g.compiler!!.compile(code, "w7-bom.js", false).exec(g, scope)
            expect(g.get("__w7BomOut").toString()).toEqual("4|4|4|2|2|2|2|3|TypeMismatchError|36|m1|m2|0")
            expect(navTargets.lastOrNull()).toEqual("https://start.test/replaced")
            bom.clearTransientState()
        } finally {
            engine.dispose()
            scope.exit()
        }
    }

    it("covers NjsIndexedDbBridge Blob/File/ArrayBuffer/Date/Uint8ClampedArray/AbstractArray/circular cloning, autoIncrement, nested keyPath creation, and cursor errors", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave7NetRuntime(jsErrors, storageEnabled = true)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://w7-idb.test/")
            WebFileListBuilder.installConstructors(runtime.pluginContext.jsGlobal)
            runtime.evaluateJavaScript(
                """
                (function() {
                    window.__w7Idb = { done: false };
                    var delReq = indexedDB.deleteDatabase('w7db');
                    delReq.onsuccess = function() {
                    var req = indexedDB.open('w7db', 1);
                    req.onupgradeneeded = function(e) {
                        var db = e.target.result;
                        db.createObjectStore('autoStore', { autoIncrement: true });
                        db.createObjectStore('pathStore', { keyPath: 'meta.nested.id', autoIncrement: true });
                    };
                    req.onsuccess = function(e) {
                        var db = e.target.result;
                        var tx = db.transaction(['autoStore', 'pathStore'], 'readwrite');
                        var sAuto = tx.objectStore('autoStore');
                        var sPath = tx.objectStore('pathStore');

                        var ab = new ArrayBuffer(4);
                        new Uint8Array(ab).set([1, 2, 3, 4]);
                        var subKey = new Uint8Array(ab, 1, 2);
                        var f = new File(['file-body'], 'doc.txt', { type: 'text/plain', lastModified: 555 });
                        var b = new Blob(['blob-body'], { type: 'application/octet-stream' });
                        var circ = { tag: 'circ' };
                        circ.self = circ;
                        var rec = {
                            f: f,
                            b: b,
                            ab: ab,
                            dt: new Date(9999),
                            cl: new Uint8ClampedArray([5, 6]),
                            i16: new Int16Array([10, -20]),
                            circ: circ
                        };

                        var k1 = null, k2 = null;
                        sAuto.put(rec).onsuccess = function(pe) { k1 = pe.target.result; };
                        sAuto.put({ raw: 'binary-key' }, subKey).onsuccess = function(pe) { k2 = pe.target.result; };
                        sPath.add({ val: 'nested-auto' }).onsuccess = function(pe) {
                            window.__w7Idb.pathKey = pe.target.result;
                        };

                        tx.oncomplete = function() {
                            var tx2 = db.transaction(['autoStore', 'pathStore'], 'readonly');
                            var rAuto = tx2.objectStore('autoStore');
                            var rPath = tx2.objectStore('pathStore');
                            var got1 = null, got2 = null, gotPath = null;
                            rAuto.get(k1).onsuccess = function(ge) { got1 = ge.target.result; };
                            rAuto.get(subKey).onsuccess = function(ge) { got2 = ge.target.result; };
                            rPath.get(window.__w7Idb.pathKey).onsuccess = function(ge) { gotPath = ge.target.result; };

                            tx2.oncomplete = function() {
                                var tx3 = db.transaction(['autoStore'], 'readonly');
                                var curReq = tx3.objectStore('autoStore').openCursor();
                                var curErr = '';
                                curReq.onerror = function(ce) { curErr = ce.target.error.name; };
                                tx3.onabort = function() {
                                    window.__w7Idb.summary = [
                                        k1,
                                        got1 && got1.f && got1.f.name,
                                        got1 && got1.b && got1.b.size,
                                        got1 && got1.ab && got1.ab.byteLength,
                                        got1 && got1.dt && got1.dt.getTime(),
                                        got1 && got1.cl && got1.cl[1],
                                        got1 && got1.i16 && got1.i16[1],
                                        got1 && got1.circ && got1.circ.self === got1.circ,
                                        got2 && got2.raw,
                                        gotPath && gotPath.meta && gotPath.meta.nested && gotPath.meta.nested.id,
                                        db.objectStoreNames.length,
                                        curErr
                                    ].join('|');
                                    window.__w7Idb.done = true;
                                };
                                tx3.abort();
                            };
                        };
                    };
                    };
                })();
                """.trimIndent()
            )
            pumpWave7Until(runtime, "window.__w7Idb.done", maxRounds = 80)
            expect(runtime.evaluateJavaScript("window.__w7Idb.done").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__w7Idb.summary").second)
                .toEqual("1|doc.txt|9|4|9999|6|-20|true|binary-key|1|2|AbortError")
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsWebCryptoBridge lowercase SHA aliases, ECDSA P-256 PKCS8 0xA1 roundtrip, and TypeError rejection", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave7NetRuntime(jsErrors)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://w7-wc.test/")
            runtime.evaluateJavaScript(
                """
                (function() {
                    window.__w7Wc = { done: false };
                    var msg = new TextEncoder().encode('hello');
                    Promise.all([
                        crypto.subtle.digest('sha-1', msg),
                        crypto.subtle.digest('sha-256', msg),
                        crypto.subtle.digest('sha-384', msg),
                        crypto.subtle.digest('sha-512', msg),
                        crypto.subtle.digest('sha-256', null).then(function() { return 'OK'; }, function(e) { return e.name; }),
                        crypto.subtle.importKey('raw', msg, 'sha1', false, ['sign']).then(function() { return 'OK'; }, function(e) { return e.name; }),
                        crypto.subtle.importKey('raw', msg, 'sha256', false, ['sign']).then(function() { return 'OK'; }, function(e) { return e.name; }),
                        crypto.subtle.importKey('raw', msg, 'sha384', false, ['sign']).then(function() { return 'OK'; }, function(e) { return e.name; }),
                        crypto.subtle.importKey('raw', msg, 'sha512', false, ['sign']).then(function() { return 'OK'; }, function(e) { return e.name; })
                    ]).then(function(digs) {
                        var lens = [digs[0].byteLength, digs[1].byteLength, digs[2].byteLength, digs[3].byteLength, digs[4], digs[5]].join(',');
                        return crypto.subtle.generateKey({ name: 'ECDSA', namedCurve: 'P-256' }, true, ['sign', 'verify']).then(function(pair) {
                            return crypto.subtle.exportKey('pkcs8', pair.privateKey).then(function(pkcs8) {
                                return crypto.subtle.importKey('pkcs8', pkcs8, { name: 'ECDSA', namedCurve: 'P-256' }, true, ['sign']).then(function(priv) {
                                    return crypto.subtle.sign({ name: 'ECDSA', hash: 'SHA-256' }, priv, msg).then(function(sig) {
                                        return crypto.subtle.verify({ name: 'ECDSA', hash: 'SHA-256' }, pair.publicKey, sig, msg).then(function(ok) {
                                            window.__w7Wc.summary = lens + '|' + ok;
                                            window.__w7Wc.done = true;
                                        });
                                    });
                                });
                            });
                        });
                    });
                })();
                """.trimIndent()
            )
            pumpWave7Until(runtime, "window.__w7Wc.done", maxRounds = 80)
            expect(runtime.evaluateJavaScript("window.__w7Wc.done").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__w7Wc.summary").second).toEqual("20,32,48,64,TypeError,NotSupportedError|true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsNetworkAndHostBridge ReadableStream cancel/tee error/pipeTo error and fetch failure diagnostics", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave7NetRuntime(jsErrors)
        try {
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                if (reqUrl.contains("/throw-sync")) {
                    throw RuntimeException("boom-network")
                }
                WebResourceResult(reqUrl, 200, "OK", "text/plain", bytes = "ok".encodeToByteArray())
            }
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://w7-net.test/")
            runtime.evaluateJavaScript(
                """
                (function() {
                    window.__w7Net = { done: false };
                    var cancelReasons = [];
                    var rs1 = new ReadableStream({
                        cancel: function(r) { cancelReasons.push(String(r)); }
                    });
                    var rdr1 = rs1.getReader();
                    rdr1.cancel('user-stop').then(function() {
                        return rdr1.cancel('after-release').then(function() { return 'OK'; }, function(e) { return e.name; });
                    }).then(function(relCancelErr) {
                        // tee() error propagation
                        var errStream = new ReadableStream({
                            pull: function(ctrl) { ctrl.error(new Error('pull-fail')); }
                        });
                        var branches = errStream.tee();
                        var br0 = branches[0].getReader();
                        var br1 = branches[1].getReader();
                        br0.closed.catch(function() {});
                        br1.closed.catch(function() {});
                        var b1Err = br0.read().then(function() { return 'OK'; }, function(e) { return e.message; });
                        var b2Err = br1.read().then(function() { return 'OK'; }, function(e) { return e.message; });

                        // pipeTo() error propagation
                        var errStream2 = new ReadableStream({
                            pull: function() { throw new Error('pipe-boom'); }
                        });
                        var ws = new WritableStream({ write: function() {} });
                        var pipeErr = errStream2.pipeTo(ws).then(function() { return 'OK'; }, function(e) { return e.message; });

                        // Throwing fetch + custom body constructor
                        function CustomBody() { this.k = 1; }
                        var fetchErr = fetch('/throw-sync', { method: 'POST', body: new CustomBody() })
                            .then(function() { return 'OK'; }, function(e) { return e.name; });

                        return Promise.all([b1Err, b2Err, pipeErr, fetchErr]).then(function(arr) {
                            window.__w7Net.summary = [cancelReasons.join(','), relCancelErr, arr[0], arr[1], arr[2], arr[3]].join('|');
                            window.__w7Net.done = true;
                        });
                    });
                })();
                """.trimIndent()
            )
            pumpWave7Until(runtime, "window.__w7Net.done", maxRounds = 60)
            expect(runtime.evaluateJavaScript("window.__w7Net.done").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__w7Net.summary").second)
                .toEqual("user-stop|TypeError|pull-fail|pull-fail|pipe-boom|TypeError")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }
}
