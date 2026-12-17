@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEs6Preprocessor
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.time.TimeSource

private fun createWave5RegRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    consoleErrors: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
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
        userAgentOverride = null,
        onConsoleMessage = { lvl, msg, _, _ ->
            if (lvl.equals("error", ignoreCase = true)) {
                consoleErrors.add(msg)
            }
        },
        onJavaScriptError = { jsErrors.add(it) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

private fun pumpWave5Until(runtime: WebViewWorkerRuntime, expr: String, timeoutMs: Long = 10_000L) {
    val start = TimeSource.Monotonic.markNow()
    while (start.elapsedNow().inWholeMilliseconds < timeoutMs) {
        runtime.stepPeriodicTick(16f)
        if (runtime.evaluateJavaScript(expr).second == "true") return
        runBlocking { delay(10L) }
    }
}

@JestSuite
val wave5RegressionBugfixesSuite: JestSuiteNode = jestSuite("Wave5RegressionBugfixesTest") {

    it("unifies keydown/keyup and normalizes legacy down/up in WebViewWorkerRuntime.handleKeyEvent", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave5RegRuntime(jsErrors = jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                    <input id="inp" type="text" value="ab">
                    <script>
                        window.__klog = [];
                        var inp = document.getElementById('inp');
                        inp.addEventListener('keydown', function(e) { window.__klog.push('kd:' + e.key); });
                        inp.addEventListener('keyup', function(e) { window.__klog.push('ku:' + e.key); });
                        inp.focus();
                    </script>
                </body></html>
                """.trimIndent(),
                "https://wave5-keys.test/"
            )

            // Both canonical "keydown"/"keyup" and legacy "down"/"up" normalize to DOM keydown/keyup
            runtime.handleKeyEvent("down", "c", "KeyC", 67, shift = false, ctrl = false, alt = false, meta = false, text = "c")
            runtime.handleKeyEvent("up", "c", "KeyC", 67, shift = false, ctrl = false, alt = false, meta = false, text = "")
            runtime.handleKeyEvent("keydown", "d", "KeyD", 68, shift = false, ctrl = false, alt = false, meta = false, text = "d")
            runtime.handleKeyEvent("keyup", "d", "KeyD", 68, shift = false, ctrl = false, alt = false, meta = false, text = "")
            runtime.handleKeyEvent("down", "Backspace", "Backspace", 8, shift = false, ctrl = false, alt = false, meta = false, text = "")

            val (_, out) = runtime.evaluateJavaScript(
                "document.getElementById('inp').value + '|' + window.__klog.join(',')"
            )
            expect(out).toEqual("abc|kd:c,ku:c,kd:d,ku:d,kd:Backspace")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("routes Proxy delete operator through delete(key, or) trap in sloppy and strict mode", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave5RegRuntime(jsErrors = jsErrors)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://wave5-proxy-del.test/")
            val (_, res) = runtime.evaluateJavaScript(
                """
                (function() {
                    var target = { a: 1, b: 2, keep: 3 };
                    var trapped = [];
                    var p = new Proxy(target, {
                        deleteProperty: function(t, k) {
                            trapped.push(k);
                            if (k === 'keep') return false;
                            return delete t[k];
                        }
                    });
                    var delA = delete p.a;
                    var delKeepSloppy = delete p.keep;
                    var strictThrew = false;
                    try {
                        (function() { 'use strict'; delete p.keep; })();
                    } catch (e) {
                        strictThrew = (e && e.name === 'TypeError');
                    }

                    // Proxy without deleteProperty trap falls back to target.delete(key, or)
                    var plainTarget = { x: 10 };
                    var plainProxy = new Proxy(plainTarget, {});
                    var delX = delete plainProxy.x;
                    var delMissing = delete plainProxy.missing;

                    // Function target Proxy deleteProperty trap
                    var fnTarget = function() { return 1; };
                    fnTarget.tag = 'ok';
                    var fnDelCalls = 0;
                    var fnProxy = new Proxy(fnTarget, {
                        deleteProperty: function(t, k) {
                            fnDelCalls++;
                            return delete t[k];
                        }
                    });
                    var fnDelOk = delete fnProxy.tag;

                    return JSON.stringify({
                        delA: delA,
                        hasA: 'a' in target,
                        delKeepSloppy: delKeepSloppy,
                        hasKeep: 'keep' in target,
                        strictThrew: strictThrew,
                        trapped: trapped.join(','),
                        delX: delX,
                        hasX: 'x' in plainTarget,
                        delMissing: delMissing,
                        fnDelOk: fnDelOk,
                        fnDelCalls: fnDelCalls,
                        hasTag: 'tag' in fnTarget
                    });
                })()
                """.trimIndent()
            )
            expect(res).toEqual(
                """{"delA":true,"hasA":false,"delKeepSloppy":false,"hasKeep":true,"strictThrew":true,"trapped":"a,keep,keep","delX":true,"hasX":false,"delMissing":true,"fnDelOk":true,"fnDelCalls":1,"hasTag":false}"""
            )
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("syncs URL.search with searchParams and preserves URL setters across repeated mutations", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave5RegRuntime(jsErrors = jsErrors)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://wave5-url.test/")
            val (_, res) = runtime.evaluateJavaScript(
                """
                (function() {
                    var u = new URL('https://example.test/start?x=1');
                    u.search = 'foo=bar&num=7';
                    var fooAfterSearch = u.searchParams.get('foo');
                    var numAfterSearch = u.searchParams.get('num');
                    var hasXAfterSearch = u.searchParams.has('x');

                    // Subsequent setter calls must still invoke accessor setters (not overwritten by BasicProperty)
                    u.hash = 'sec1';
                    u.pathname = 'next/path';
                    u.searchParams.append('extra', 'yes');
                    u.hash = 'sec2';
                    var afterParamsAndHash = u.href;

                    u.href = 'https://other.test:9090/replaced?k=v1#end';
                    var kAfterHref = u.searchParams.get('k');
                    u.protocol = 'http';
                    u.host = 'final.test:8080';
                    u.username = 'usr';
                    u.password = 'pw';

                    return JSON.stringify({
                        fooAfterSearch: fooAfterSearch,
                        numAfterSearch: numAfterSearch,
                        hasXAfterSearch: hasXAfterSearch,
                        afterParamsAndHash: afterParamsAndHash,
                        kAfterHref: kAfterHref,
                        finalHref: u.href
                    });
                })()
                """.trimIndent()
            )
            expect(res).toEqual(
                """{"fooAfterSearch":"bar","numAfterSearch":"7","hasXAfterSearch":false,"afterParamsAndHash":"https://example.test/next/path?foo=bar&num=7&extra=yes#sec2","kAfterHref":"v1","finalHref":"http://usr:pw@final.test:8080/replaced?k=v1#end"}"""
            )
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("supports IDBCursor.update(value) on object stores with single and compound keyPaths", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave5RegRuntime(jsErrors = jsErrors)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://wave5-idb.test/")
            runtime.evaluateJavaScript(
                """
                (function() {
                    window.__idbUpd = { done: false };
                    var req = indexedDB.open('Wave5CursorUpdDb', 1);
                    req.onupgradeneeded = function(e) {
                        var db = e.target.result;
                        db.createObjectStore('items', { keyPath: 'meta.id' });
                        db.createObjectStore('comp', { keyPath: ['grp', 'seq'] });
                    };
                    req.onsuccess = function(e) {
                        var db = e.target.result;
                        var tx = db.transaction(['items', 'comp'], 'readwrite');
                        var items = tx.objectStore('items');
                        var comp = tx.objectStore('comp');
                        items.put({ meta: { id: 10 }, label: 'before' });
                        comp.put({ grp: 'g1', seq: 2, note: 'old' });

                        tx.oncomplete = function() {
                            var tx2 = db.transaction(['items', 'comp'], 'readwrite');
                            var i2 = tx2.objectStore('items');
                            var c2 = tx2.objectStore('comp');

                            i2.openCursor().onsuccess = function(ev) {
                                var cur = ev.target.result;
                                if (cur) {
                                    var keyMismatchErr = 'NONE';
                                    try {
                                        cur.update({ meta: { id: 99 }, label: 'bad' });
                                    } catch (err) {
                                        keyMismatchErr = err && err.name ? err.name : 'ERR';
                                    }
                                    window.__idbUpd.mismatchErr = keyMismatchErr;
                                    cur.update({ meta: { id: 10 }, label: 'after' });
                                }
                            };
                            c2.openCursor().onsuccess = function(ev) {
                                var cur = ev.target.result;
                                if (cur) {
                                    cur.update({ grp: 'g1', seq: 2, note: 'new' });
                                }
                            };
                            tx2.oncomplete = function() {
                                var tx3 = db.transaction(['items', 'comp'], 'readonly');
                                tx3.objectStore('items').get(10).onsuccess = function(ev) {
                                    window.__idbUpd.itemLabel = ev.target.result.label;
                                };
                                tx3.objectStore('comp').get(['g1', 2]).onsuccess = function(ev) {
                                    window.__idbUpd.compNote = ev.target.result.note;
                                };
                                tx3.oncomplete = function() {
                                    db.close();
                                    window.__idbUpd.done = true;
                                };
                            };
                        };
                    };
                })()
                """.trimIndent()
            )
            pumpWave5Until(runtime, "window.__idbUpd && window.__idbUpd.done === true")
            val (_, res) = runtime.evaluateJavaScript("JSON.stringify(window.__idbUpd)")
            expect(res).toEqual("""{"done":true,"mismatchErr":"DataError","itemLabel":"after","compNote":"new"}""")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("transfers cross-thread MessageChannel ports to Worker inside full WebViewWorkerRuntime", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val consoleErrors = ArrayList<String>()
        val runtime = createWave5RegRuntime(jsErrors = jsErrors, consoleErrors = consoleErrors)
        try {
            val workerCode = """
                self.onmessage = function(e) {
                    var port = e.data.port;
                    port.onmessage = function(pe) {
                        port.postMessage('echo:' + pe.data);
                    };
                    port.postMessage('worker-ready');
                };
            """.trimIndent()
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                if (reqUrl == "https://wave5-worker.test/w.js") {
                    WebResourceResult(reqUrl, 200, "OK", "application/javascript", bytes = workerCode.encodeToByteArray())
                } else {
                    WebResourceResult(reqUrl, 404, "Not Found", "text/plain")
                }
            }
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://wave5-worker.test/index.html")
            runtime.evaluateJavaScript(
                """
                (function() {
                    window.__mcTest = { done: false, msgs: [], localMsg: '' };
                    var localMc = new MessageChannel();
                    localMc.port1.onmessage = function(e) { window.__mcTest.localMsg = e.data; };
                    localMc.port2.postMessage('local-ok');

                    var mc = new MessageChannel();
                    mc.port1.onmessage = function(e) {
                        window.__mcTest.msgs.push(e.data);
                        if (e.data === 'worker-ready') {
                            mc.port1.postMessage('ping');
                        } else if (e.data === 'echo:ping') {
                            window.__mcTest.done = true;
                        }
                    };
                    var w = new Worker('/w.js');
                    w.postMessage({ port: mc.port2 }, [mc.port2]);
                    window.__mcWorker = w;
                })()
                """.trimIndent()
            )
            pumpWave5Until(runtime, "window.__mcTest && window.__mcTest.done === true")
            val (_, out) = runtime.evaluateJavaScript(
                "JSON.stringify({ done: window.__mcTest.done, msgs: window.__mcTest.msgs, localMsg: window.__mcTest.localMsg })"
            )
            expect(out).toEqual("""{"done":true,"msgs":["worker-ready","echo:ping"],"localMsg":"local-ok"}""")
            expect(jsErrors).toEqual(emptyList<String>())
            expect(consoleErrors).toEqual(emptyList<String>())
        } finally {
            try {
                runtime.evaluateJavaScript("window.__mcWorker && window.__mcWorker.terminate();")
            } catch (t: Exception) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                println("Cleanup warning (terminate __mcWorker): ${t.message}")
            }
            runtime.dispose()
        }
    }

    it("handles delete a?.b?.c optional chaining and await-prefixed identifiers in NjsEs6Preprocessor", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave5RegRuntime(jsErrors = jsErrors)
        try {
            val pre = NjsEs6Preprocessor.preprocess(
                """
                async function testAwaitIdent(awaitValue) {
                    const x = awaitValue;
                    let y = 0;
                    y = awaitValue + 1;
                    return x + y;
                }
                """.trimIndent()
            )
            expect(pre.contains("Promise.resolve((Value))")).toBe(false)

            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://wave5-preproc.test/")
            runtime.evaluateJavaScript(
                """
                window.__ppRes = null;
                async function runWave5Preproc(awaitResult) {
                    const direct = awaitResult;
                    let reassigned = 0;
                    reassigned = awaitResult + 2;
                    var awaited = await Promise.resolve(5);

                    var obj = { b: { c: 11, arr: [10, 20], fn: function() { return 7; } }, keep: 1 };
                    var missing = null;
                    var del1 = delete obj?.b?.c;
                    var del2 = delete obj?.b?.arr?.[1];
                    var del3 = delete missing?.b?.c;
                    var del4 = delete obj?.missing?.deep;
                    var del5 = delete obj?.b?.fn?.();

                    window.__ppRes = JSON.stringify({
                        sum: direct + reassigned + awaited,
                        del1: del1,
                        hasC: 'c' in obj.b,
                        del2: del2,
                        arr1Missing: !(1 in obj.b.arr),
                        del3: del3,
                        del4: del4,
                        del5: del5
                    });
                }
                runWave5Preproc(10);
                """.trimIndent()
            )
            pumpWave5Until(runtime, "window.__ppRes !== null")
            val (_, out) = runtime.evaluateJavaScript("window.__ppRes")
            expect(out).toEqual("""{"sum":27,"del1":true,"hasC":false,"del2":true,"arr1Missing":true,"del3":true,"del4":true,"del5":true}""")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }
}
