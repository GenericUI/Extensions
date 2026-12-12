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
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.NjsExecutionBudgetExceededException
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined

private fun createWave10Es6Runtime(
    jsErrors: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_WORKERS to true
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

private fun pumpWave10Es6UntilDone(runtime: WebViewWorkerRuntime, checkExpr: String, maxRounds: Int = 30) {
    for (i in 0 until maxRounds) {
        runtime.stepPeriodicTick(16f)
        val (_, doneStr) = runtime.evaluateJavaScript(checkExpr)
        if (doneStr == "true") break
    }
}

@JestSuite
val wave10Es6PreprocessorAndModuleLoaderSuite: JestSuiteNode = jestSuite("Wave10Es6PreprocessorAndModuleLoaderTest") {

    it("covers NjsEs6Preprocessor budget check, class edge cases, optional delete/chaining, nullish, and template escapes", timeoutMs = 20_000L) {
        // 1. Deadline check throwing NjsExecutionBudgetExceededException inside PreprocessSession
        val hugeSource = buildString {
            append("class Huge {\n")
            for (k in 0 until 260) {
                append("  f$k = `v\${$k}`;\n")
            }
            append("}\n")
        }
        var budgetCalls = 0
        var budgetThrown = false
        try {
            NjsEs6Preprocessor.preprocess(hugeSource) {
                budgetCalls++
                true
            }
        } catch (_: NjsExecutionBudgetExceededException) {
            budgetThrown = true
        }
        expect(budgetThrown).toBe(true)
        expect(budgetCalls >= 1).toBe(true)

        // 2. Class members, derived constructors without explicit ctor/super, super(...spread), and keyword member names
        val jsErrors = ArrayList<String>()
        val runtime = createWave10Es6Runtime(jsErrors)
        try {
            val code = buildString {
                // Base class returning custom object from constructor + spread super args + implicit ctor with computed fields
                append(
                    """
                    class CustomRetBase {
                        constructor(a, b) {
                            return { sum: a + b, custom: true };
                        }
                    }
                    var cfKey = "dynField";
                    class DerivedNoCtor extends CustomRetBase {
                        [cfKey] = 99;
                        plain = (1 + 2);
                        emptyField;
                    }
                    var dnc = new DerivedNoCtor(10, 20);

                    class SpreadBase {
                        constructor(x, y, z) { this.total = x + y + z; }
                    }
                    class DerivedSpread extends SpreadBase {
                        constructor() {
                            var args = [3, 4, 5];
                            super(...args);
                            var helperObj = { this: 7 };
                            function* nestedGen() {
                                this.ignored = 1;
                                yield 42;
                            }
                            var arrowRet = () => { return; };
                            arrowRet();
                            this.helperVal = helperObj.this + nestedGen().next().value;
                            if (this.total > 0) return;
                        }
                    }
                    var ds = new DerivedSpread();

                    // Derived class with explicit constructor omitting super()
                    class DerivedImplicitSuper extends SpreadBase {
                        extra = 5;
                        constructor() {
                            this.tagged = "ok";
                        }
                    }
                    var dis = new DerivedImplicitSuper(1, 2, 3);

                    // Class with keyword member names (static/get/set/async as field/method) + field initializers with ()[]{}''""``
                    var compGetSet = "dynAcc";
                    var compMethod = "dynMeth";
                    class KeywordMembers {
                        static = 11
                        get = 22
                        set = 33
                        async = 44
                        complexField = ({ a: [1, (2 + 3)], b: "s", c: `t${'$'}{1}` })
                        uninitField
                        static [compMethod](x) { return x * 2; }
                        get [compGetSet]() { return this._acc || 0; }
                        set [compGetSet](v) { this._acc = v + 1; }
                        async asyncWithArgs(a, b = 10) {
                            var sum = await Promise.resolve(arguments[0] + b);
                            return sum + this.static;
                        }
                    }
                    var km = new KeywordMembers();
                    km.dynAcc = 7;
                    var kmStaticMeth = KeywordMembers.dynMeth(6);

                    // Template literal with raw CR/LF/backslash/quotes
                    var tplCr = `line1\r\nline2\\end\"q`;
                    var rawTag = (function(s, x) { return s.raw[0].length + ":" + x; })`raw\r\n\t\"\\${'$'}{5}`;
                    """.trimIndent()
                )
                append("\n")
                // 3. Optional chaining, delete obj?.prop, delete obj?.[k], delete fn()?.p, logical assign, nullish coalescing edge cases
                append(
                    """
                    var optObj = {
                        a: { b: 10, c: 20, m: function(k) { return this.b + k; } },
                        arr: [{ v: 55 }],
                        s: "hello"
                    };
                    function getOpt(o) { return o; }
                    var delDot = delete optObj?.a.c;
                    var delIdx = delete getOpt(optObj)?.["a"]?.["b"];
                    var delNull = delete (null)?.missing;
                    var delStr = delete ("abc"?.missing);
                    var delCallTail = delete optObj?.a?.m?.(1);
                    var optComment = optObj /* c */ ?.arr?.[0]?.v;
                    var optRegex = (/ab/i)?.source;
                    var optStr = ("xyz")?.length;
                    var optIf = 0;
                    if (true) optIf = optObj?.arr?.length ?? 0;
                    var la = { x: 0, y: 1, z: null };
                    la.x ||= (10 + 5);
                    la["y"] &&= 42;
                    la.z ??= /* c */ "fallback";
                    var nc1 = null ?? `tpl${'$'}{1}`;
                    var nc2 = undefined ?? /rx/i.source;
                    var nc3 = undefined ?? // comment
                        (1 ? 77 : 88);
                    var incObj = { n: 3 };
                    var ncInc = incObj.n++ ?? 99;
                    function ncRet(v) { return v ?? 123; }
                    var ncRetVal = ncRet(null);
                    """.trimIndent()
                )
                append("\n")
                // 4. For-of destructuring + statement boundaries (`for await` syntax check via preprocess, labeled, do..while, switch, try..catch..finally)
                append(
                    """
                    var sumPairs = 0;
                    var pairs = [[1, 2], [3, 4]];
                    for (var [pa, pb] of pairs) {
                        sumPairs += pa + pb;
                    }
                    lblLoop: do {
                        sumPairs += 1;
                    } while (false);
                    switch (sumPairs) {
                        case 11: sumPairs += 100; break;
                        default: break;
                    }
                    var __res = JSON.stringify({
                        dncCustom: dnc.custom,
                        dncSum: dnc.sum,
                        dncDyn: dnc.dynField,
                        dncPlain: dnc.plain,
                        dsTotal: ds.total,
                        dsHelper: ds.helperVal,
                        disTotal: dis.total,
                        disExtra: dis.extra,
                        kmFields: [km.static, km.get, km.set, km.async, km.dynAcc, kmStaticMeth, km.complexField.a[1]],
                        tplHasCr: tplCr.indexOf("\r") >= 0,
                        rawTag: rawTag,
                        dels: [delDot, delIdx, delNull, delStr, delCallTail],
                        opts: [optComment, optRegex, optStr, optIf, la.x, la.y, la.z, nc1, nc2, nc3, ncInc, ncRetVal, sumPairs]
                    });
                    """.trimIndent()
                )
            }
            val jsonOut = runtime.evaluateJavaScript(code + "\n__res;").second.orEmpty()
            expect(jsErrors).toEqual(emptyList<String>())
            expect(jsonOut.contains("\"dncCustom\":true")).toBe(true)
            expect(jsonOut.contains("\"dncDyn\":99")).toBe(true)
            expect(jsonOut.contains("\"dsHelper\":49")).toBe(true)
            expect(jsonOut.contains("\"kmFields\":[11,22,33,44,8,12,5]")).toBe(true)
            expect(jsonOut.contains("\"opts\":[55,\"ab\",3,1,15,42,\"fallback\",\"tpl1\",\"rx\",77,3,123,111]")).toBe(true)

            // Async class method with arguments + default param + await
            runtime.evaluateJavaScript(
                """
                window.__kmAsync = null;
                km.asyncWithArgs(5).then(function(v) { window.__kmAsync = v; });
                """.trimIndent()
            )
            pumpWave10Es6UntilDone(runtime, "window.__kmAsync !== null")
            val (_, kmAsyncVal) = runtime.evaluateJavaScript("String(window.__kmAsync)")
            expect(kmAsyncVal).toEqual("26")
        } finally {
            runtime.dispose()
        }

        // 3. Direct preprocessor checks for control-flow constructs, depth limit, and async nested scopes
        val controlFlowSrc = """
            async function cfAsync(flag, arr) {
                var a = 's', b = `t`, c = /re/i, d = (1 + 2),
                    e = { x: 1 }, f = [1, 2]
                var z = 0;
                {
                    var blk = await Promise.resolve(1);
                    z += blk;
                }
                z += 1;
                if (await Promise.resolve(flag)) {
                    z += await Promise.resolve(2);
                } else {
                    z += await Promise.resolve(3);
                }
                z += 4;
                var i = 0;
                while (i < 2) {
                    z += await Promise.resolve(i);
                    i++;
                }
                for (var j = 0; j < 2; j++) {
                    z += await Promise.resolve(j);
                }
                try {
                    z += await Promise.resolve(5);
                } catch (err) {
                    z += await Promise.resolve(6);
                } finally {
                    z += 1;
                }
                z += 2;
                (flag && await Promise.resolve(7));
                (flag || await Promise.resolve(8));
                (flag ? await Promise.resolve(9) : await Promise.resolve(10));
                var nested = await (flag ? Promise.resolve(1) : Promise.resolve(2));
                var dblAwait = await (await Promise.resolve(Promise.resolve(11)));
                var skipFn = function* g() { yield 1; };
                var skipCls = class Inner { m() { return 1; } };
                var skipArrow = async (x) => x;
                var skipArrow1 = async x => x;
                var skipObj = { async m() { return 1; }, async ["k"]() { return 2; } };
                return await Promise.resolve(z + nested + dblAwait);
            }
            async function tryOnlyTail() {
                try {
                    return await Promise.resolve(1);
                } catch (e) {
                    return 2;
                }
            }
            for await (const item of stream) { log(item); }
            lbl: while (false) { break lbl; }
            with (obj) { a = 1; }
            class ExtWithParen extends (Base /* c */) { m() {} }
        """.trimIndent()
        val transformed = NjsEs6Preprocessor.preprocess(controlFlowSrc)
        expect(transformed.contains("function cfAsync")).toBe(true)
        expect(transformed.contains("Promise.resolve")).toBe(true)

        // Deeply nested async blocks > MAX_PREPROCESS_DEPTH (48)
        val deepAsync = buildString {
            append("async function deep() { ")
            repeat(55) { append("{ ") }
            append("return await Promise.resolve(1); ")
            repeat(55) { append("} ") }
            append("}")
        }
        val deepTransformed = NjsEs6Preprocessor.preprocess(deepAsync)
        expect(deepTransformed.contains("function deep")).toBe(true)
    }

    it("covers NjsEsModuleLoader importmap JSON errors, scoped longest-prefix resolution, circular/re-export modules, budget expiry, and Window error fallbacks", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave10Es6Runtime(jsErrors)
        try {
            val ctx = runtime.pluginContext

            // 1. Standalone NjsEsModuleLoader without dispatchEvent / without events to hit fallback Window.onerror path & fallback ErrorEvent
            val standaloneGlobal = Global(RuntimeCompiler(runtime.activeNjsCompilationCache)).apply { initStandards() }
            val fallbackWindow = GenericObject(standaloneGlobal)
            var onerrorCalledMsg: String? = null
            standaloneGlobal.wrap(Unit)
            val loaderNoEvents = NjsEsModuleLoader(
                jsGlobal = standaloneGlobal,
                engine = null,
                scheduler = null,
                events = null,
                windowObj = fallbackWindow,
                moduleFetcher = null
            )
            loaderNoEvents.install()
            // Direct createErrorEvent without global ErrorEvent constructor
            val fallbackEvt = loaderNoEvents.createErrorEvent("boom", "https://ex.test/m.js", 7, 9, Undefined)
            expect(fallbackEvt.get("message").toString()).toEqual("boom")
            val preventFn = fallbackEvt.get("preventDefault", Scopable.OR_NULL) as com.nexustools.njs.runtime.BaseFunction
            preventFn.call(fallbackEvt)
            expect(fallbackEvt.get("defaultPrevented").toBool()).toBe(true)

            // Fallback window.onerror handler returning true
            fallbackWindow.set("onerror", object : com.nexustools.njs.runtime.AbstractFunction(standaloneGlobal) {
                override fun call(_this: com.nexustools.njs.runtime.BaseObject, vararg params: com.nexustools.njs.runtime.BaseObject): com.nexustools.njs.runtime.BaseObject {
                    onerrorCalledMsg = params.getOrNull(0)?.toString()
                    return standaloneGlobal.wrap(true)
                }
            })
            expect(loaderNoEvents.dispatchWindowError("fallback err", "https://ex.test/a.js", 1, 2)).toBe(true)
            expect(onerrorCalledMsg).toEqual("fallback err")

            // Missing fetcher & empty specifier errors
            var emptySpecThrew = false
            try {
                loaderNoEvents.resolveModuleSpecifier("   ", "https://ex.test/")
            } catch (_: JSError.JavaException) {
                emptySpecThrew = true
            }
            expect(emptySpecThrew).toBe(true)

            var noFetcherThrew = false
            try {
                loaderNoEvents.executeModuleUrl("https://ex.test/missing.js")
            } catch (_: JSError.JavaException) {
                noFetcherThrew = true
            }
            expect(noFetcherThrew).toBe(true)

            // Null/undefined specifier passed to __njsDynamicImport returns rejected promise
            val dynHelper = fallbackWindow.get("__njsDynamicImport") as com.nexustools.njs.runtime.BaseFunction
            val rejPromise = dynHelper.call(fallbackWindow, Null)
            expect(rejPromise is com.nexustools.njs.runtime.JSPromise.Instance).toBe(true)

            // ImportMap JSON parser edge cases (escapes \b \f \u0041, arrays, booleans, numbers with exponent, syntax errors)
            loaderNoEvents.registerImportMap(
                """
                {
                  "imports": {
                    "x": "/dir/x.js",
                    "prefix/": "/p/"
                  },
                  "scopes": {
                    "/app/sub/": { "x": "/sub/x.js" },
                    "/app/": { "x": "/app/x.js" }
                  },
                  "extra": [true, false, null, 1.5e2, "\b\f\n\r\t\u0041\"\\\/"]
                }
                """.trimIndent(),
                "https://ex.test/index.html"
            )
            expect(loaderNoEvents.resolveModuleSpecifier("x", "https://ex.test/app/sub/page.js")).toEqual("https://ex.test/sub/x.js")
            expect(loaderNoEvents.resolveModuleSpecifier("x", "https://ex.test/app/page.js")).toEqual("https://ex.test/app/x.js")
            expect(loaderNoEvents.resolveModuleSpecifier("prefix/mod.js", "https://ex.test/other.js")).toEqual("https://ex.test/p/mod.js")
            expect(loaderNoEvents.resolveModuleSpecifier("../up.js", "https://ex.test/a/b/c.js")).toEqual("https://ex.test/a/up.js")

            val invalidImportMaps = listOf(
                "[]",
                "{\"unterminated",
                "{\"a\" 1}",
                "{\"a\": 1 \"b\": 2}",
                "[1, 2",
                "{\"a\": [1 2]}",
                "{\"a\": tru}",
                "{\"a\": fal}",
                "{\"a\": nul}",
                "{\"a\": @}"
            )
            var jsonErrCount = 0
            for (badJson in invalidImportMaps) {
                try {
                    loaderNoEvents.registerImportMap(badJson, "https://ex.test/")
                } catch (_: JSError.JavaException) {
                    jsonErrCount++
                }
            }
            expect(jsonErrCount).toEqual(invalidImportMaps.size)

            // 2. Full loader with re-export *, re-export named, import.meta.resolve, require, circular deps, and budget check
            val files = mapOf(
                "https://m.test/lib/base.js" to """
                    export const baseA = 10;
                    export const baseB = 20;
                    export default "baseDef";
                """.trimIndent(),
                "https://m.test/lib/reexport.js" to """
                    export * from "./base.js";
                    export { baseB as renamedB } from "./base.js";
                    export const metaUrl = import.meta.url;
                    export const resolved = import.meta.resolve("../main.js");
                """.trimIndent(),
                "https://m.test/circA.js" to """
                    import { bVal } from "./circB.js";
                    export const aVal = 1 + (bVal || 0);
                """.trimIndent(),
                "https://m.test/circB.js" to """
                    import { aVal } from "./circA.js";
                    export const bVal = 2 + (aVal || 0);
                """.trimIndent(),
                "https://m.test/main.js" to """
                    import { baseA, renamedB, metaUrl, resolved } from "./lib/reexport.js";
                    import { aVal } from "./circA.js";
                    window.__m10 = { baseA: baseA, renamedB: renamedB, metaUrl: metaUrl, resolved: resolved, aVal: aVal };
                """.trimIndent()
            )
            val loader = NjsEsModuleLoader(
                jsGlobal = ctx.jsGlobal,
                engine = ctx.engine,
                scheduler = ctx.scheduler,
                events = ctx.events,
                windowObj = ctx.windowObj,
                moduleFetcher = { url, _ ->
                    val content = files[url]
                    if (content != null) {
                        WebResourceResult(url, 200, "OK", "application/javascript", bytes = content.encodeToByteArray())
                    } else {
                        WebResourceResult(url, 404, "Not Found", "text/plain")
                    }
                }
            ).also { it.install() }

            runtime.loadHtml("<!DOCTYPE html><html><head></head><body></body></html>", "https://m.test/")
            val doc = ctx.engine.document
            doc.onDynamicScriptInserted = null
            val elMain = doc.createElement("script").apply {
                setAttribute("type", "module")
                setAttribute("src", "main.js")
            }
            val elNoMod = doc.createElement("script").apply {
                setAttribute("nomodule", "")
            }
            expect(loader.shouldSkipClassicScriptForNoModule(elNoMod)).toBe(true)
            expect(loader.isModuleScript(elMain)).toBe(true)
            expect(loader.isImportMapScript(elMain)).toBe(false)

            doc.head!!.appendChild(elMain)
            val executed = loader.processDocumentModuleScripts(doc)
            expect(executed).toEqual(1)
            val (_, m10Json) = runtime.evaluateJavaScript("JSON.stringify(window.__m10)")
            expect(m10Json).toEqual(
                """{"baseA":10,"renamedB":20,"metaUrl":"https://m.test/lib/reexport.js","resolved":"https://m.test/main.js","aVal":3}"""
            )

            // Budget check on executeModuleElement
            val elBudget = doc.createElement("script").apply {
                setAttribute("type", "module")
                appendChild(doc.createTextNode("export const z = 1;"))
            }
            var budgetExpired = false
            try {
                loader.executeModuleElement(elBudget, "https://m.test/") { true }
            } catch (_: NjsEsModuleLoader.ModuleLoadBudgetExpiredException) {
                budgetExpired = true
            }
            expect(budgetExpired).toBe(true)

            loader.clearModuleCache()
            loader.clear()
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsEs6Polyfills Reflect, Proxy traps, revocable Proxy, Map/Set boolean keys, DataView/TypedArray errors, and structuredClone", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave10Es6Runtime(jsErrors)
        try {
            val out = runtime.evaluateJavaScript(
                """
                (function() {
                    var target = { a: 1, b: 2 };
                    var hasA = Reflect.has(target, "a");
                    var hasMissing = Reflect.has(target, "missing");
                    var applied = Reflect.apply(function(x, y) { return this.a + x + y; }, target, [10, 20]);
                    function BaseCtor(v) { this.v = v; }
                    function SubCtor() {}
                    var constructed = Reflect.construct(BaseCtor, [7], SubCtor);
                    var desc = Reflect.getOwnPropertyDescriptor(target, "a");

                    var log = [];
                    var p = new Proxy(target, {
                        set: function(t, k, v) { log.push("set:" + k); t[k] = v; return true; },
                        has: function(t, k) { log.push("has:" + k); return k in t; },
                        deleteProperty: function(t, k) { log.push("del:" + k); delete t[k]; return true; },
                        getPrototypeOf: function(t) { log.push("getProto"); return Object.getPrototypeOf(t); },
                        setPrototypeOf: function(t, proto) { log.push("setProto"); return Object.setPrototypeOf(t, proto); },
                        ownKeys: function(t) { log.push("ownKeys"); return Object.keys(t); }
                    });
                    p.c = 3;
                    var inP = ("a" in p);
                    var delP = delete p.b;
                    var keysP = Object.keys(p);
                    var protoP = Object.getPrototypeOf(p);
                    Object.setPrototypeOf(p, { inherited: 99 });

                    var fnProxy = new Proxy(function namedFn(x) { return x * 3; }, {});
                    var fnProxyRes = fnProxy(4);

                    var rev = Proxy.revocable({ x: 5 }, {});
                    var revBefore = rev.proxy.x;
                    rev.revoke();
                    var revThrew = false;
                    try { var tmp = rev.proxy.x; } catch (e) { revThrew = true; }

                    var m = new Map([[true, "T"], [false, "F"]]);
                    var s = new Set([true, false, true]);

                    var dvErr = false;
                    try { new DataView({}); } catch (e) { dvErr = true; }
                    var taLenErr = false;
                    try { new Int32Array(-1); } catch (e) { taLenErr = true; }
                    var taMultErr = false;
                    try { new Int32Array(new ArrayBuffer(6)); } catch (e) { taMultErr = true; }

                    var domEx = new DOMException("bad", "SyntaxError");
                    var aggEx = new AggregateError([new Error("e1")], "agg");
                    var cloned = structuredClone({ ok: true, arr: new Uint8Array([1, 2, 3]) });

                    return JSON.stringify({
                        hasA: hasA,
                        hasMissing: hasMissing,
                        applied: applied,
                        constructedV: constructed.v,
                        descVal: desc && desc.value,
                        inP: inP,
                        delP: delP,
                        keysP: keysP,
                        fnProxyRes: fnProxyRes,
                        revBefore: revBefore,
                        revThrew: revThrew,
                        mapBool: [m.get(true), m.get(false)],
                        setSize: s.size,
                        dvErr: dvErr,
                        taLenErr: taLenErr,
                        taMultErr: taMultErr,
                        mathSign: [Math.sign(-5), Math.sign(0), Math.sign(5)],
                        numInt: [Number.isInteger(4), Number.isInteger(4.5)],
                        domName: domEx.name,
                        aggMsg: aggEx.message,
                        clonedOk: cloned.ok,
                        clonedLen: cloned.arr.length,
                        logLen: log.length >= 4
                    });
                })();
                """.trimIndent()
            ).second
            expect(jsErrors).toEqual(emptyList<String>())
            val outStr = out.orEmpty()
            expect(outStr.contains("\"hasA\":true")).toBe(true)
            expect(outStr.contains("\"hasMissing\":false")).toBe(true)
            expect(outStr.contains("\"applied\":31")).toBe(true)
            expect(outStr.contains("\"constructedV\":7")).toBe(true)
            expect(outStr.contains("\"fnProxyRes\":12")).toBe(true)
            expect(outStr.contains("\"revBefore\":5")).toBe(true)
            expect(outStr.contains("\"revThrew\":true")).toBe(true)
            expect(outStr.contains("\"mapBool\":[\"T\",\"F\"]")).toBe(true)
            expect(outStr.contains("\"setSize\":2")).toBe(true)
            expect(outStr.contains("\"dvErr\":true")).toBe(true)
            expect(outStr.contains("\"taLenErr\":true")).toBe(true)
            expect(outStr.contains("\"taMultErr\":true")).toBe(true)
            expect(outStr.contains("\"mathSign\":[-1,0,1]")).toBe(true)
            expect(outStr.contains("\"numInt\":[true,false]")).toBe(true)
        } finally {
            runtime.dispose()
        }
    }
}
