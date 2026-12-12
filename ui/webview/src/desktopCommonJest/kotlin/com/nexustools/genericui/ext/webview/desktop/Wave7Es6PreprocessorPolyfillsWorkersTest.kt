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
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

private fun createWave7Es6Runtime(
    jsErrors: MutableList<String> = ArrayList(),
    workersEnabled: Boolean = true
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_WORKERS to workersEnabled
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

@JestSuite
val wave7Es6PreprocessorPolyfillsWorkersSuite: JestSuiteNode = jestSuite("Wave7Es6PreprocessorPolyfillsWorkersTest") {

    it("covers NjsEs6Preprocessor optional delete, logical assignment members, rest patterns, statement blocks, and async nested scopes", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave7Es6Runtime(jsErrors)
        try {
            val code = """
                // 1. Optional chaining inside delete and member logical assignment
                var objA = { sub: { dropMe: 1, keep: 2 }, arr: [null, 5], deep: { x: null } };
                var del1 = delete objA?.sub?.dropMe;
                var del2 = delete objA?.missing?.prop;
                var keyName = 'keep';
                var del3 = delete objA?.sub?.[keyName];
                var delNull = delete (function() { return null; })()?.x;

                function getTarget() { return objA; }
                getTarget().deep.x ??= 77;
                objA.arr[0] ??= 33;
                objA.arr[1] &&= 99;
                objA.missingProp ||= 'fallback';

                // 2. Statement block close braces before nullish/optional expressions (else, try/finally, do/while)
                var blk1 = false;
                if (false) {
                    blk1 = false;
                } else {
                    var r = /}/.test('}');
                    blk1 = r;
                }
                var afterElse = (null) ?? (blk1 ? 'else-ok' : 'else-no');

                var blk2 = '';
                try {
                    blk2 += 't';
                } finally {
                    blk2 += 'f';
                }
                var afterFinally = (undefined) ?? blk2;

                var doCount = 0;
                do {
                    doCount++;
                } while (false);
                var afterDo = (null) ?? doCount;

                // 3. Rest destructuring patterns (array & object) + template escape chars
                function restArray(first, ...[second, third]) {
                    return first + ':' + second + ':' + third;
                }
                function restObj(first, ...{ length }) {
                    return first + ':' + length;
                }
                var escTpl = "q\"line1\nline2\r\t\\end";
                var tplWithEsc = `pre-${'$'}{escTpl.length}`;

                // 4. Async function with nested class, line-broken async arrow, computed async method, arrow block in loop
                class W7Base {
                    constructor(v) { this.v = v; }
                }
                async function w7AsyncEdge(p) {
                    class InnerNoAwait extends W7Base {
                        constructor() { super(arguments.length + 10); }
                    }
                    class InnerWithArg extends W7Base {
                        constructor(k) { super(k + arguments.length); }
                    }
                    var nlArrow = async
                        (a) => await Promise.resolve(a + 2);
                    var cmtArrow = async /* mid */ b => await Promise.resolve(b + 3);
                    var mk = 'dyn';
                    var holder = {
                        async [mk](z) {
                            return await Promise.resolve(z * 4);
                        }
                    };
                    var sum = 0;
                    for (var i = 0; i < 2; i++) {
                        var fnBlock = (x) => { return x + 1; };
                        sum += fnBlock(i);
                    }
                    var a1 = await nlArrow(p);
                    var a2 = await cmtArrow(p);
                    var a3 = await holder.dyn(p);
                    return [
                        arguments.length,
                        new InnerNoAwait().v,
                        new InnerWithArg(5).v,
                        a1, a2, a3, sum
                    ].join(':');
                }

                window.__w7Pre = [
                    del1, ('dropMe' in objA.sub), del2, del3, ('keep' in objA.sub), delNull,
                    objA.deep.x, objA.arr[0], objA.arr[1], objA.missingProp,
                    afterElse, afterFinally, afterDo,
                    restArray('a', 'b', 'c'), restObj('x', 1, 2, 3), tplWithEsc
                ].join('|');

                window.__w7AsyncRes = '';
                w7AsyncEdge(5).then(function(v) {
                    window.__w7AsyncRes = v;
                });
            """.trimIndent()

            val preprocessed = NjsEs6Preprocessor.preprocess(code)
            expect(preprocessed.contains("??=")).toBe(false)
            expect(preprocessed.contains("&&=")).toBe(false)
            expect(preprocessed.contains("||=")).toBe(false)

            runtime.loadHtml("<!DOCTYPE html><html><body><script>$code</script></body></html>", "https://w7-pre.test/")
            runtime.stepPeriodicTick(16f)

            expect(runtime.evaluateJavaScript("window.__w7Pre").second)
                .toEqual("true|false|true|true|false|true|77|33|99|fallback|else-ok|tf|1|a:b:c|x:3|pre-19")
            expect(runtime.evaluateJavaScript("window.__w7AsyncRes").second)
                .toEqual("1:10:6:7:8:20:3")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsEs6Polyfills String prototype direct calls, Map/Set array-like init, SharedTypedArrayView, Proxy Symbol/revoked traps, Math.hypot, and URI encoders", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave7Es6Runtime(jsErrors)
        try {
            val code = """
                // 1. Bypass NjsPureIntrinsicRegistry constant folding with runtime variables + String.prototype.*.call
                window.__dynSeed = String(Date.now()).slice(0, 0);
                var s7 = window.__dynSeed + '7';
                var sPad = window.__dynSeed + 'ab';
                var sSpace = window.__dynSeed + '  hi  ';
                var sAb = window.__dynSeed + 'ababa';
                var sDash = window.__dynSeed + 'a-b-a';

                var strDirect = [
                    String.prototype.padStart.call(s7, 3, '0'),
                    String.prototype.padStart.call(s7, 1, '0'),
                    String.prototype.padEnd.call(s7, 4, sPad),
                    String.prototype.padEnd.call(s7, 1, sPad),
                    String.prototype.trimStart.call(sSpace),
                    String.prototype.trimLeft.call(sSpace),
                    String.prototype.trimEnd.call(sSpace),
                    String.prototype.trimRight.call(sSpace),
                    String.prototype.charCodeAt.call(s7, 0),
                    String.prototype.charCodeAt.call(s7, 9),
                    String.prototype.lastIndexOf.call(sAb, 'ba', 3),
                    String.prototype.replaceAll.call(sDash, '-', ':'),
                    String.prototype.concat.call(s7, '-', sPad)
                ].join(',');

                // Dynamic Math.hypot and URI encode/decode
                var nA = Number(window.__dynSeed + '3');
                var nB = Number(window.__dynSeed + '4');
                var nC = Number(window.__dynSeed + '12');
                var dynHypot = Math.hypot(nA, nB, nC);
                var rawUri = window.__dynSeed + 'https://a.test/café?x=1&y=2';
                var rawComp = window.__dynSeed + 'café=1';
                var dynUri = encodeURI(rawUri) + '|' + encodeURIComponent(rawComp);

                // 2. Map & Set initialized from non-iterable array-like objects
                var arrayLikePairs = { length: 2, 0: ['k1', 10], 1: ['k2', 20] };
                var mapFromLike = new Map(arrayLikePairs);
                var arrayLikeVals = { length: 3, 0: 'a', 1: 'b', 2: 'a' };
                var setFromLike = new Set(arrayLikeVals);

                // 3. SharedTypedArrayView via custom { __bytes, byteLength } object (non-ArrayBuffer.Instance)
                var rawU8 = new Uint8Array(32);
                var customBuf = { __bytes: rawU8, byteLength: 32 };
                var vI8 = new Int8Array(customBuf, 0, 2); vI8[0] = -7;
                var vU8 = new Uint8Array(customBuf, 1, 2); vU8[0] = 200;
                var vUC = new Uint8ClampedArray(customBuf, 2, 2); vUC[0] = 300;
                var vI16 = new Int16Array(customBuf, 4, 1); vI16[0] = -1234;
                var vU16 = new Uint16Array(customBuf, 6, 1); vU16[0] = 45000;
                var vI32 = new Int32Array(customBuf, 8, 1); vI32[0] = -987654;
                var vU32 = new Uint32Array(customBuf, 12, 1); vU32[0] = 3000000000;
                var vF32 = new Float32Array(customBuf, 16, 1); vF32[0] = 3.5;
                var vF64 = new Float64Array(customBuf, 24, 1); vF64[0] = 12.25;
                var sharedMeta = [
                    vI8[0], vU8[0], vUC[0], vI16[0], vU16[0], vI32[0], vU32[0], vF32[0], vF64[0],
                    vI16.buffer === customBuf, vI16.byteOffset, vI16.byteLength, vI16.BYTES_PER_ELEMENT,
                    vF64.byteOffset, vF64.byteLength, vF64.BYTES_PER_ELEMENT
                ].join('|');

                // 4. Proxy Symbol trap & revoked proxy TypeErrors
                var sym = Symbol('w7s');
                var rev = Proxy.revocable({ a: 1 }, {});
                rev.proxy[sym] = 's-val';
                var beforeSym = rev.proxy[sym];
                rev.revoke();
                var revErrs = [];
                try { rev.proxy.a; } catch (e) { revErrs.push(e.name); }
                try { rev.proxy.a = 2; } catch (e) { revErrs.push(e.name); }
                try { delete rev.proxy.a; } catch (e) { revErrs.push(e.name); }
                try { 'a' in rev.proxy; } catch (e) { revErrs.push(e.name); }
                try { Object.keys(rev.proxy); } catch (e) { revErrs.push(e.name); }
                try { rev.proxy[sym] = 'x'; } catch (e) { revErrs.push(e.name); }

                window.__w7Poly = {
                    strDirect: strDirect,
                    dynHypot: dynHypot,
                    dynUri: dynUri,
                    colRes: mapFromLike.get('k1') + ':' + mapFromLike.get('k2') + ':' + setFromLike.size,
                    sharedMeta: sharedMeta,
                    proxyRes: beforeSym + '|' + revErrs.join(',')
                };
            """.trimIndent()

            runtime.loadHtml("<!DOCTYPE html><html><body><script>$code</script></body></html>", "https://w7-poly.test/")
            runtime.stepPeriodicTick(16f)

            expect(runtime.evaluateJavaScript("window.__w7Poly.strDirect").second)
                .toEqual("007,7,7aba,7,hi  ,hi  ,  hi,  hi,55,NaN,3,a:b:a,7-ab")
            expect(runtime.evaluateJavaScript("window.__w7Poly.dynHypot").second?.toDoubleOrNull())
                .toEqual(13.0)
            expect(runtime.evaluateJavaScript("window.__w7Poly.dynUri").second)
                .toEqual("https://a.test/caf%C3%A9?x=1&y=2|caf%C3%A9%3D1")
            expect(runtime.evaluateJavaScript("window.__w7Poly.colRes").second)
                .toEqual("10:20:2")
            expect(runtime.evaluateJavaScript("window.__w7Poly.sharedMeta").second)
                .toEqual("-7|200|255|-1234|45000|-987654|3000000000|3.5|12.25|true|4|2|2|24|8|8")
            expect(runtime.evaluateJavaScript("window.__w7Poly.proxyRes").second)
                .toEqual("s-val|TypeError,TypeError,TypeError,TypeError,TypeError,TypeError")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsWebWorkersBridge worker fetch, atob, MessageChannel inside worker, Uint8ClampedArray/Int16Array, and WorkerError paths", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave7Es6Runtime(jsErrors, workersEnabled = true)
        try {
            val resources = mapOf(
                "https://w7-wrk.test/data.json" to WebResourceResult(
                    url = "https://w7-wrk.test/data.json",
                    status = 200,
                    statusText = "OK",
                    mimeType = "application/json",
                    bytes = """{"ok":true,"n":42}""".encodeToByteArray()
                ),
                "https://w7-wrk.test/bad.json" to WebResourceResult(
                    url = "https://w7-wrk.test/bad.json",
                    status = 200,
                    statusText = "OK",
                    mimeType = "application/json",
                    bytes = "{not-json".encodeToByteArray()
                ),
                "https://w7-wrk.test/worker-ok.js" to WebResourceResult(
                    url = "https://w7-wrk.test/worker-ok.js",
                    status = 200,
                    statusText = "OK",
                    mimeType = "application/javascript",
                    bytes = """
                        self.onmessage = function(e) {
                            if (e.data && e.data.kind === 'pingPort' && e.ports && e.ports[0]) {
                                var p = e.ports[0];
                                p.onmessage = function(pe) {
                                    p.postMessage({ echoed: pe.data, arr: [1, true, null, undefined] });
                                };
                                p.start();
                                return;
                            }
                            var decoded = atob('aGVsbG8=');
                            var badB64 = '';
                            try { atob('!bad'); } catch (err) { badB64 = err.name || 'err'; }
                            var clamped = new Uint8ClampedArray([65, 66]);
                            var td = new TextDecoder().decode(clamped);
                            var i16 = new Int16Array([0x4443]);
                            var tdI16 = new TextDecoder().decode(i16);
                            var tdArr = new TextDecoder().decode([67, 68]);
                            crypto.getRandomValues(i16);

                            // Internal MessageChannel inside worker
                            var mc = new MessageChannel();
                            mc.port1.onmessage = function(me) {
                                fetch('/data.json').then(function(resp) {
                                    return resp.json().then(function(j) {
                                        return resp.text().then(function(txt) {
                                            return resp.arrayBuffer().then(function(ab) {
                                                return fetch('/bad.json').then(function(badR) {
                                                    return badR.json().catch(function(je) {
                                                        return fetch('/throw-net').catch(function(ne) {
                                                            self.postMessage({
                                                                decoded: decoded,
                                                                badB64: badB64,
                                                                td: td + ':' + tdI16 + ':' + tdArr,
                                                                mcOk: me.data.tag,
                                                                jsonN: j.n,
                                                                txtLen: txt.length,
                                                                abLen: ab.byteLength,
                                                                badJsonErr: je.name || 'err',
                                                                netErr: ne.name || 'err',
                                                                dtMs: me.data.dt instanceof Date ? me.data.dt.getTime() : -1
                                                            });
                                                        });
                                                    });
                                                });
                                            });
                                        });
                                    });
                                });
                            };
                            mc.port1.start();
                            mc.port2.postMessage({ tag: 'inner-ch', dt: new Date(1234), buf: new Uint8ClampedArray([9, 8]) });
                        };
                    """.trimIndent().encodeToByteArray()
                ),
                "https://w7-wrk.test/worker-sync-throw.js" to WebResourceResult(
                    url = "https://w7-wrk.test/worker-sync-throw.js",
                    status = 200,
                    statusText = "OK",
                    mimeType = "application/javascript",
                    bytes = "throw new Error('sync-boom');".encodeToByteArray()
                ),
                "https://w7-wrk.test/worker-async-throw.js" to WebResourceResult(
                    url = "https://w7-wrk.test/worker-async-throw.js",
                    status = 200,
                    statusText = "OK",
                    mimeType = "application/javascript",
                    bytes = "setTimeout(function() { throw new Error('async-boom'); }, 5);".encodeToByteArray()
                )
            )
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                if (reqUrl.contains("throw-net")) {
                    throw RuntimeException("worker-net-fail")
                }
                resources[reqUrl] ?: WebResourceResult(reqUrl, 404, "Not Found", "text/plain")
            }

            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://w7-wrk.test/index.html")
            runtime.evaluateJavaScript(
                """
                window.__wrkRes = null;
                window.__portRes = null;
                window.__wrkErrs = [];

                var w = new Worker('/worker-ok.js', { name: 'w7' });
                w.onmessage = function(e) { window.__wrkRes = e.data; };
                var ch = new MessageChannel();
                ch.port1.onmessage = function(e) { window.__portRes = e.data; };
                ch.port1.start();
                w.postMessage({ kind: 'pingPort' }, [ch.port2]);
                ch.port1.postMessage('via-port');
                w.postMessage({ kind: 'runAll' });

                var w404 = new Worker('/missing.js');
                w404.onerror = function(e) { window.__wrkErrs.push('404:' + (e.message || 'err')); };

                var wSync = new Worker('/worker-sync-throw.js');
                wSync.onerror = function(e) { window.__wrkErrs.push('sync:' + (e.message || 'err')); };

                var wAsync = new Worker('/worker-async-throw.js');
                wAsync.onerror = function(e) { window.__wrkErrs.push('async:' + (e.message || 'err')); };
                """.trimIndent()
            )

            runBlocking {
                val mark = TimeSource.Monotonic.markNow()
                while (mark.elapsedNow() < 10_000.milliseconds) {
                    runtime.stepPeriodicTick(16f)
                    val done = runtime.evaluateJavaScript(
                        "Boolean(window.__wrkRes && window.__portRes && window.__wrkErrs.length >= 3)"
                    ).second == "true"
                    if (done) break
                    delay(20L)
                }
            }

            expect(runtime.evaluateJavaScript("window.__wrkRes.decoded").second).toEqual("hello")
            expect(runtime.evaluateJavaScript("window.__wrkRes.badB64").second).toEqual("InvalidCharacterError")
            expect(runtime.evaluateJavaScript("window.__wrkRes.td").second).toEqual("AB:CD:CD")
            expect(runtime.evaluateJavaScript("window.__wrkRes.mcOk").second).toEqual("inner-ch")
            expect(runtime.evaluateJavaScript("window.__wrkRes.jsonN").second).toEqual("42")
            expect(runtime.evaluateJavaScript("window.__wrkRes.badJsonErr").second).toEqual("SyntaxError")
            expect(runtime.evaluateJavaScript("window.__wrkRes.netErr").second).toEqual("TypeError")
            expect(runtime.evaluateJavaScript("window.__wrkRes.dtMs").second).toEqual("1234")
            expect(runtime.evaluateJavaScript("window.__portRes.echoed").second).toEqual("via-port")
            expect(runtime.evaluateJavaScript("window.__portRes.arr.length").second).toEqual("4")
            val errs = runtime.evaluateJavaScript("window.__wrkErrs.join('|')").second.orEmpty()
            expect(errs.contains("404:")).toBe(true)
            expect(errs.contains("sync:")).toBe(true)
            expect(errs.contains("async:")).toBe(true)
        } finally {
            runtime.dispose()
        }
    }
}
