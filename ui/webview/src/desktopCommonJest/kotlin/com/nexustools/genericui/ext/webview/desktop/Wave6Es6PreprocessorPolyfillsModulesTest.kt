package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEs6Preprocessor
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEsModuleLoader
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.Scope
import com.nexustools.njs.runtime.Undefined

private fun createWave6Es6Runtime(jsErrors: MutableList<String> = ArrayList()): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities(),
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
val wave6Es6PreprocessorPolyfillsModulesSuite: JestSuiteNode = jestSuite("Wave6Es6PreprocessorPolyfillsModulesTest") {

    it("covers NjsEs6Preprocessor logical assignment, statement block boundaries, async/class comments, templates, and regex scanning", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave6Es6Runtime(jsErrors)
        try {
            val code = """
                // 1. Derived constructor with comments, template, regex, nested class, and early return
                class W6Base {
                    constructor(v) { this.base = v; }
                }
                class W6Derived extends W6Base {
                    constructor(v, early) {
                        var t = `tag-${'$'}{v}`;
                        class W6Inner extends W6Base {
                            constructor(k) { super(k + 2); }
                        }
                        super(v * 3);
                        this.tag = t;
                        this.inner = new W6Inner(5).base;
                        if (early) return;
                        this.done = true;
                    }
                }
                var d1 = new W6Derived(2, true);
                var d2 = new W6Derived(3, false);

                // 2. Logical assignment operators with comments, regex, templates, and ternary/multiline RHS
                var state = { a: null, b: 1, c: 0, nested: { x: 42 }, arr: [undefined, 10] };
                state.a ??= /* mid */ (state?.nested?.x ?? 99);
                state.b &&= (true ? `ok-${'$'}{state.a}` : 'no');
                state.c ||= /abc/i.test('ABC') ? 7 : 0;
                state.arr[0] ??= state.nested?.missing ?? 55;
                var multiLineAssign = null;
                multiLineAssign ??= state
                    .nested?.x;

                // 3. Statement block close braces before nullish coalescing and optional chaining
                var blkFlag = false;
                if (true) {
                    var tmpA = 'x}';
                    var tmpB = /y}/.test('y}');
                    blkFlag = tmpB;
                }
                var afterBlock = (null) ?? (blkFlag ? 'blk-ok' : 'blk-no');

                // 4. Async function containing nested async generator, async arrows, object methods, and nested class
                async function w6AsyncOuter(x, y) {
                    var argLen = arguments.length;
                    class LocalCls extends W6Base {
                        constructor(z) { super(z + arguments.length); }
                    }
                    var arrBlock = async (p) => { return await Promise.resolve(p + 1); };
                    var arrExpr = async p => await Promise.resolve(p + 2);
                    var singleId = async (a) => await Promise.resolve(a + 3);
                    var key = 'comp';
                    var obj = {
                        async m(v) { return await Promise.resolve(v * 2); },
                        async [key](v) { return await Promise.resolve(v * 3); }
                    };
                    var r1 = await arrBlock(x);
                    var r2 = await arrExpr(y);
                    var r3 = await singleId(1);
                    var r4 = await obj.m(4);
                    var r5 = await obj.comp(5);
                    return argLen + ':' + new LocalCls(10).base + ':' + r1 + ':' + r2 + ':' + r3 + ':' + r4 + ':' + r5;
                }

                // 5. Destructuring defaults with templates, comments, and regex
                var { p = /re/.test('re'), q = /* c */ `q-${'$'}{1 + 1}` } = {};

                window.__w6Pre = [
                    d1.base, d1.tag, d1.inner, Boolean(d1.done), d2.base, Boolean(d2.done),
                    state.a, state.b, state.c, state.arr[0], multiLineAssign, afterBlock, p, q
                ].join('|');
                window.__w6AsyncPre = '';
                w6AsyncOuter(2, 3).then(function(res) {
                    window.__w6AsyncPre = res;
                });
            """.trimIndent()

            val pre = NjsEs6Preprocessor.preprocess(code)
            expect(pre.contains("??=")).toBe(false)
            expect(pre.contains("&&=")).toBe(false)
            expect(pre.contains("||=")).toBe(false)

            runtime.loadHtml("<!DOCTYPE html><html><body><script>$code</script></body></html>", "https://w6-pre.test/")
            runtime.stepPeriodicTick(16f)
            expect(runtime.evaluateJavaScript("window.__w6Pre").second)
                .toEqual("6|tag-2|7|false|9|true|42|ok-42|7|55|42|blk-ok|true|q-2")
            expect(runtime.evaluateJavaScript("window.__w6AsyncPre").second)
                .toEqual("2:11:3:5:4:8:15")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsEs6Polyfills AggregateError, String/Array/Math/Promise/Map/Set/ArrayBuffer/DataView/TypedArray/Reflect/Proxy/URI", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave6Es6Runtime(jsErrors)
        try {
            val code = """
                // AggregateError (both with and without new)
                var ae1 = new AggregateError([new Error('e1'), 'e2'], 'agg1');
                var ae2 = AggregateError(['x'], 'agg2');
                var aeRes = ae1.name + ':' + ae1.message + ':' + ae1.errors.length + ':' + ae2.errors[0];

                // String padStart, padEnd, trimStart, trimEnd, lastIndexOf, replaceAll
                var sRes = [
                    '7'.padStart(3, '0'),
                    '7'.padStart(1, '0'),
                    '7'.padEnd(4, 'ab'),
                    '7'.padEnd(1, 'ab'),
                    '  hi  '.trimStart(),
                    '  hi  '.trimEnd(),
                    'ababa'.lastIndexOf('ba', 3),
                    'a-b-a'.replaceAll('-', ':')
                ].join(',');

                // Array.prototype.lastIndexOf
                var sparse = [10, 20, 30, 20];
                delete sparse[3];
                var aRes = [
                    [].lastIndexOf(1),
                    [1, 2, 3, 2, 1].lastIndexOf(2),
                    [1, 2, 3, 2, 1].lastIndexOf(2, -3),
                    sparse.lastIndexOf(20)
                ].join(',');

                // Math.trunc and Math.hypot + BigInt
                var mRes = [
                    Math.trunc(true),
                    Math.trunc(false),
                    Math.trunc(-42.9),
                    Math.trunc(3.9),
                    Math.hypot(3, 4, 12),
                    String(BigInt(true)),
                    String(BigInt(false)),
                    String(BigInt('')),
                    String(BigInt('0x1f')),
                    String(BigInt('0b101')),
                    String(BigInt('0o17')),
                    String(BigInt('1_23n'))
                ].join(',');

                // Promise.race with immediate non-promise value
                var raceVal = '';
                Promise.race([Promise.resolve('slow'), 'fast-sync']).then(function(v) {
                    raceVal = String(v);
                });

                // Map and Set with iterable & array-like
                var mapFromArr = new Map([['k1', 1], ['k2', 2]]);
                var setFromArr = new Set([5, 6, 5]);
                var colRes = mapFromArr.get('k2') + ':' + setFromArr.size;

                // ArrayBuffer.slice + SharedTypedArrayView + DataView (BE & LE float64)
                var rawAb = new ArrayBuffer(16);
                var dv = new DataView(rawAb);
                dv.setFloat64(0, 3.25, true);
                dv.setFloat64(8, -6.5, false);
                var dvSlice = rawAb.slice(0, 8);
                var dv2 = new DataView(dvSlice);
                var dvErr = '';
                try { new DataView(123); } catch (e) { dvErr += e.name; }
                try { new DataView(rawAb, -1); } catch (e) { dvErr += '|' + e.name; }

                // All TypedArray views with ArrayBuffer offset/length, iterable, SharedTypedArrayView, subarray, slice, set, iterator
                var buf32 = new ArrayBuffer(32);
                var i8 = new Int8Array(buf32, 1, 3); i8[0] = -5;
                var u16 = new Uint16Array(buf32, 2, 2); u16[0] = 500;
                var i16 = new Int16Array(buf32, 4, 2); i16[0] = -300;
                var u32 = new Uint32Array(buf32, 8, 2); u32[0] = 70000;
                var i32 = new Int32Array(buf32, 16, 2); i32[0] = -70000;
                var f32 = new Float32Array(buf32, 20, 1); f32[0] = 1.5;
                var f64 = new Float64Array(buf32, 24, 1); f64[0] = 2.75;
                var uc8 = new Uint8ClampedArray(buf32, 0, 2); uc8[0] = 300;

                // SharedTypedArrayView via ArrayBuffer.slice()
                var slicedAb = buf32.slice(0, 16);
                var sI32 = new Int32Array(slicedAb);
                sI32[0] = -123456;
                var sF32 = new Float32Array(slicedAb, 4, 1);
                sF32[0] = 2.5;
                var sF64 = new Float64Array(slicedAb, 8, 1);
                sF64[0] = 9.5;
                var sU16 = new Uint16Array(slicedAb, 0, 2);
                var sI16 = new Int16Array(slicedAb, 0, 2);
                var sU32 = new Uint32Array(slicedAb, 0, 2);
                var sI8 = new Int8Array(slicedAb, 0, 4);
                var sUC = new Uint8ClampedArray(slicedAb, 0, 2);

                // TypedArray from iterable (Set) + Symbol.iterator + subarray + slice + set + RangeErrors
                var fromIter = new Int16Array(new Set([11, 22, 33, 44]));
                var iterSum = 0;
                var it = fromIter[Symbol.iterator]();
                for (var step = it.next(); !step.done; step = it.next()) {
                    iterSum += step.value;
                }
                var sub = fromIter.subarray(1, -1);
                var slc = fromIter.slice(-2);
                fromIter.set([99], 2);
                var taErr = '';
                try { new Int16Array(buf32, 1); } catch (e) { taErr += e.name; }
                try { fromIter.set([1], -1); } catch (e) { taErr += '|' + e.name; }
                try { fromIter.set([1, 2, 3], 3); } catch (e) { taErr += '|' + e.name; }

                // Reflect & Proxy error paths & symbol property
                var rObj = { x: 1 };
                Reflect.set(rObj, 'x', 8, rObj);
                var rDesc = Reflect.getOwnPropertyDescriptor(rObj, 'x');
                var sym = Symbol('w6');
                var pTarget = {};
                var pRev = Proxy.revocable(pTarget, {});
                pRev.proxy[sym] = 'sym-ok';
                var pErr = '';
                try { Proxy({}, {}); } catch (e) { pErr += e.name; }
                try { new Proxy(1, {}); } catch (e) { pErr += '|' + e.name; }
                try { Proxy.revocable(null, {}); } catch (e) { pErr += '|' + e.name; }

                // encodeURI / encodeURIComponent with UTF-8 multi-byte chars
                var encRes = encodeURI('https://a.test/café?x=1&y=2') + '|' + encodeURIComponent('café=1');

                window.__w6Poly = {
                    aeRes: aeRes,
                    sRes: sRes,
                    aRes: aRes,
                    mRes: mRes,
                    colRes: colRes,
                    dvRes: dv2.getFloat64(0, true) + '|' + dv.getFloat64(8, false) + '|' + dvErr,
                    taRes: [
                        i8[0], u16[0], i16[0], u32[0], i32[0], f32[0], f64[0], uc8[0],
                        sI32[0], sF32[0], sF64[0], sI8.buffer === slicedAb, sU16.byteOffset, sI16.byteLength, sU32.BYTES_PER_ELEMENT, sUC.length,
                        iterSum, sub.length, sub[0], slc[0], fromIter[2], taErr
                    ].join('|'),
                    rpRes: rObj.x + '|' + rDesc.value + '|' + pTarget[sym] + '|' + pErr,
                    encRes: encRes
                };
                window.__w6Race = function() { return raceVal; };
            """.trimIndent()

            runtime.loadHtml("<!DOCTYPE html><html><body><script>$code</script></body></html>", "https://w6-poly.test/")
            runtime.stepPeriodicTick(16f)

            expect(runtime.evaluateJavaScript("window.__w6Poly.aeRes").second)
                .toEqual("AggregateError:agg1:2:x")
            expect(runtime.evaluateJavaScript("window.__w6Poly.sRes").second)
                .toEqual("007,7,7aba,7,hi  ,  hi,3,a:b:a")
            expect(runtime.evaluateJavaScript("window.__w6Poly.aRes").second)
                .toEqual("-1,3,1,1")
            expect(runtime.evaluateJavaScript("window.__w6Poly.mRes").second)
                .toEqual("1,0,-42,3,13,1,0,0,31,5,15,123")
            expect(runtime.evaluateJavaScript("window.__w6Poly.colRes").second)
                .toEqual("2:2")
            expect(runtime.evaluateJavaScript("window.__w6Poly.dvRes").second)
                .toEqual("3.25|-6.5|TypeError|RangeError")
            expect(runtime.evaluateJavaScript("window.__w6Poly.taRes").second)
                .toEqual("-5|500|-300|70000|-70000|1.5|2.75|255|-123456|2.5|9.5|true|0|4|4|2|110|2|22|33|99|RangeError|RangeError|RangeError")
            expect(runtime.evaluateJavaScript("window.__w6Poly.rpRes").second)
                .toEqual("8|8|sym-ok|TypeError|TypeError|TypeError")
            expect(runtime.evaluateJavaScript("window.__w6Poly.encRes").second)
                .toEqual("https://a.test/caf%C3%A9?x=1&y=2|caf%C3%A9%3D1")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsEsModuleLoader dynamicImport, importmap errors, relative resolution without engine, multiline exports, and events dispatch fallback", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave6Es6Runtime(jsErrors)
        try {
            val files = mapOf(
                "https://w6mod.test/pkg/util.js" to """
                    // line comment
                    /* block comment */
                    export default async function greet(name) {
                        return `hi-${'$'}{name}`;
                    }
                    export function add(a, b) {
                        return a + b;
                    }
                    export const quoted = "a\"b\\c\nd\te";
                    export var multiline =
                        1 +
                        2;
                """.trimIndent(),
                "https://w6mod.test/sub/entry.js" to """
                    import greet, { add, quoted, multiline } from "pkg/util.js";
                    window.__w6ModRes = add(multiline, 7) + '|' + quoted.length;
                    greet('world').then(function(g) { window.__w6Greet = g; });
                """.trimIndent()
            )
            val ctx = runtime.pluginContext
            val loader = NjsEsModuleLoader(
                jsGlobal = ctx.jsGlobal,
                engine = ctx.engine,
                scheduler = ctx.scheduler,
                events = ctx.events,
                windowObj = ctx.windowObj,
                moduleFetcher = { url, _ ->
                    val body = files[url]
                    if (body != null) WebResourceResult(url, 200, "OK", "application/javascript", bytes = body.encodeToByteArray())
                    else WebResourceResult(url, 404, "Not Found", "text/plain")
                },
                preprocessScript = { NjsEs6Preprocessor.preprocess(it) }
            ).also { it.install() }

            runtime.loadHtml("<!DOCTYPE html><html><head></head><body></body></html>", "https://w6mod.test/app/index.html")
            val doc = ctx.engine.document
            doc.onDynamicScriptInserted = null
            val head = doc.head!!

            // Importmap with valid prefix mapping and trailing invalid importmap JSON (to trigger error handler)
            val mapEl = doc.createElement("script")
            mapEl.setAttribute("type", "importmap")
            mapEl.appendChild(doc.createTextNode("""{"imports":{"pkg/":"/pkg/"}}"""))
            head.appendChild(mapEl)

            val badMapEl = doc.createElement("script")
            badMapEl.setAttribute("type", "importmap")
            badMapEl.appendChild(doc.createTextNode("""{"imports": bad}"""))
            head.appendChild(badMapEl)

            val modEl = doc.createElement("script")
            modEl.setAttribute("type", "module")
            modEl.setAttribute("src", "../sub/entry.js")
            head.appendChild(modEl)

            val executed = loader.processDocumentModuleScripts(doc)
            expect(executed).toEqual(1)
            runtime.stepPeriodicTick(16f)
            expect(runtime.evaluateJavaScript("window.__w6ModRes").second).toEqual("10|9")
            expect(runtime.evaluateJavaScript("window.__w6Greet").second).toEqual("hi-world")

            // dynamicImport success and rejection
            val okPromise = loader.dynamicImport("../pkg/util.js", "https://w6mod.test/sub/entry.js")
            expect(okPromise.state).toEqual(JSPromise.State.Fulfilled)
            val failPromise = loader.dynamicImport("bare-missing-specifier", "https://w6mod.test/sub/entry.js")
            expect(failPromise.state).toEqual(JSPromise.State.Rejected)

            // dispatchWindowError via events (without window.dispatchEvent) and relative resolution without engine
            val bareGlobal = Global(RuntimeCompiler()).apply { initStandards() }
            val bareScope = Scope(bareGlobal)
            bareScope.enter()
            try {
                val bareWin = GenericObject(bareGlobal)
                val bareLoader = NjsEsModuleLoader(
                    jsGlobal = bareGlobal,
                    engine = null,
                    scheduler = null,
                    events = ctx.events,
                    windowObj = bareWin
                )
                val resolvedRel = bareLoader.resolveModuleSpecifier("../lib/x.js", "https://no-engine.test/a/b/c.js")
                expect(resolvedRel).toEqual("https://no-engine.test/a/lib/x.js")
                val resolvedNoScheme = bareLoader.resolveModuleSpecifier("./m.js", "local/dir/file.js")
                expect(resolvedNoScheme).toEqual("/local/dir/m.js")

                val handledViaEvents = bareLoader.dispatchWindowError("evt-err", "https://no-engine.test/m.js", 12, 4, Undefined)
                expect(handledViaEvents).toBe(false)
            } finally {
                bareScope.exit()
            }
        } finally {
            runtime.dispose()
        }
    }
}
