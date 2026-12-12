package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.WebViewCapabilities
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
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined

private fun createWave4Es6Runtime(jsErrors: MutableList<String>): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_CANVAS2D to true,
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

private fun pumpUntilDone(runtime: WebViewWorkerRuntime, checkExpr: String, maxRounds: Int = 30) {
    for (i in 0 until maxRounds) {
        runtime.stepPeriodicTick(16f)
        val (_, doneStr) = runtime.evaluateJavaScript(checkExpr)
        if (doneStr == "true") break
    }
}

@JestSuite
val wave4Es6ModulesPolyfillsSuite: JestSuiteNode = jestSuite("Wave4Es6ModulesPolyfillsTest") {

    it("desugars complex async/await control flow, arguments rewriting, nested scopes, and multiline continuations", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave4Es6Runtime(jsErrors)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://es6.test/")
            val (_, started) = runtime.evaluateJavaScript(
                """
                (function() {
                    window.__asyncRes = { done: false };
                    async function complexAsync(base) {
                        var argCount = arguments.length;
                        var firstArg = arguments[0];
                        // nested scopes that must keep their own arguments/scopes
                        function innerFn(x) { return arguments.length + x; }
                        function* innerGen() { yield 1; }
                        class InnerCls {
                            method(z) { return z + 1; }
                        }
                        var objWithAsync = {
                            async m1() { return 10; },
                            async ['m' + '2']() { return 20; },
                            asyncFn1: async () => 30,
                            asyncFn2: async v => v + 1,
                            arguments: 99
                        };
                        var tpl = `base=${'$'}{base},len=${'$'}{argCount}`;
                        var rx = /abc\/def/i;
                        /* block comment */
                        var sum = 0;
                        {
                            var b1 = await Promise.resolve(3);
                            sum += b1;
                        }
                        if (await Promise.resolve(true)) {
                            sum += await Promise.resolve(4);
                        } else {
                            sum += 1000;
                        }
                        if (await Promise.resolve(false)) {
                            sum += 2000;
                        }
                        var i = 0;
                        while (i < 2) {
                            sum += await Promise.resolve(i + 1);
                            i++;
                        }
                        var inlineNested = await (await Promise.resolve(Promise.resolve(5)));
                        var inlineTern = (await Promise.resolve(1))
                            ? await Promise.resolve(6)
                            : 0;
                        var pTen = await Promise.resolve(10);
                        var multiLine = pTen +
                            2 +
                            (true && 3);
                        var multiMethod = Promise.resolve("ok")
                            .then(function(s) { return s.toUpperCase(); });
                        var mRes = await multiMethod;
                        var tr = 0;
                        try {
                            await Promise.reject("boom");
                        } catch (e) {
                            tr += 7;
                        } finally {
                            tr += 2;
                        }
                        return {
                            tpl: tpl,
                            rxOk: rx.test("ABC/DEF"),
                            innerSum: innerFn(4),
                            clsVal: new InnerCls().method(5),
                            objArgs: objWithAsync.arguments,
                            sum: sum,
                            inlineNested: inlineNested,
                            inlineTern: inlineTern,
                            multiLine: multiLine,
                            mRes: mRes,
                            tr: tr,
                            firstArg: firstArg
                        };
                    }
                    complexAsync(42, "extra").then(function(v) {
                        window.__asyncRes = Object.assign({ done: true }, v);
                    });
                    return "ok";
                })()
                """.trimIndent()
            )
            expect(started).toEqual("ok")
            pumpUntilDone(runtime, "window.__asyncRes && window.__asyncRes.done")

            val (_, summary) = runtime.evaluateJavaScript(
                """
                JSON.stringify({
                    done: window.__asyncRes.done,
                    tpl: window.__asyncRes.tpl,
                    rxOk: window.__asyncRes.rxOk,
                    innerSum: window.__asyncRes.innerSum,
                    clsVal: window.__asyncRes.clsVal,
                    objArgs: window.__asyncRes.objArgs,
                    sum: window.__asyncRes.sum,
                    inlineNested: window.__asyncRes.inlineNested,
                    inlineTern: window.__asyncRes.inlineTern,
                    multiLine: window.__asyncRes.multiLine,
                    mRes: window.__asyncRes.mRes,
                    tr: window.__asyncRes.tr,
                    firstArg: window.__asyncRes.firstArg
                })
                """.trimIndent()
            )
            expect(summary).toEqual(
                """{"done":true,"tpl":"base=42,len=2","rxOk":true,"innerSum":5,"clsVal":6,"objArgs":99,"sum":10,"inlineNested":5,"inlineTern":6,"multiLine":15,"mRes":"OK","tr":9,"firstArg":42}"""
            )
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("handles optional chaining, nullish coalescing, logical assignment, delete member split, and arrow this edge cases", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave4Es6Runtime(jsErrors)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://es6-ops.test/")
            val (_, out) = runtime.evaluateJavaScript(
                """
                (function() {
                    var strLen = "ab\"cd"?.length;
                    var holder = {
                        a: { b: 10, fn: function(x) { return this.b + x; } },
                        arr: [{ v: 7 }]
                    };
                    var methodCall = holder /* c1 */ ?.a /* c2 */ .fn?.(5);
                    var bracketCall = holder?.['arr']?.[0]?.['v'];
                    var missCall = holder?.missing?.fn?.(1);
                    var del1 = delete holder.a.b;
                    var afterDel = holder?.a?.b;
                    holder.x = null;
                    holder.y = undefined;
                    holder.z = 0;
                    holder.w = "";
                    var n1 = holder.x ?? "fallback";
                    var n2 = holder.z ?? 99;
                    var la1 = null;
                    la1 ??= (true ? "assigned" : "no");
                    var la2 = 0;
                    la2 ||= (1 + 2);
                    var la3 = 5;
                    la3 &&= (2 * 3);

                    var ctxObj = {
                        val: 11,
                        make: function() {
                            return () => {
                                function nested() { return 1; }
                                class C { getVal() { return 2; } }
                                var s = `v=${'$'}{this.val}`;
                                var rx = /foo\/bar/.test("foo/bar");
                                return this.val + nested() + new C().getVal() + (rx ? 1 : 0) + (s === "v=11" ? 1 : 0);
                            };
                        }
                    };
                    var arrowOut = ctxObj.make()();
                    return JSON.stringify({
                        strLen: strLen,
                        methodCall: methodCall,
                        bracketCall: bracketCall,
                        missCall: missCall === undefined,
                        del1: del1,
                        afterDel: afterDel === undefined,
                        n1: n1,
                        n2: n2,
                        la1: la1,
                        la2: la2,
                        la3: la3,
                        arrowOut: arrowOut
                    });
                })()
                """.trimIndent()
            )
            expect(out).toEqual(
                """{"strLen":5,"methodCall":15,"bracketCall":7,"missCall":true,"del1":true,"afterDel":true,"n1":"fallback","n2":0,"la1":"assigned","la2":3,"la3":6,"arrowOut":16}"""
            )

            // Also directly exercise preprocessor statement boundary helpers (switch, do-while, try-catch-finally, labeled, with)
            val pre1 = NjsEs6Preprocessor.preprocess(
                """
                async function stmtTest(x) {
                    var r = 0;
                    do { r += await Promise.resolve(1); } while (r < 2);
                    switch (x) {
                        case 1: r += 10; break;
                        default: r += 20;
                    }
                    lbl: {
                        r += 3;
                        break lbl;
                    }
                    var opt = ({ k: 1 })?.k ?? 0;
                    var del2 = delete ({ m: 2 })?.['m'];
                    return r + opt + (del2 ? 1 : 0);
                }
                """.trimIndent()
            )
            expect(pre1.contains("Promise")).toEqual(true)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("exercises ES6 polyfills: Proxy traps, Proxy.revocable, Reflect, SharedArrayBuffer typed views, String/Array/Object/Number/Math/Promise/URI helpers", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave4Es6Runtime(jsErrors)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://polyfills.test/")
            val (_, resJson) = runtime.evaluateJavaScript(
                """
                (function() {
                    // String helpers
                    var sPad = "5".padStart(3, "0") + "-" + "5".padEnd(3, "x");
                    var sTrim = "  hi  ".trimStart() + "|" + "  hi  ".trimEnd();
                    var sChars = "ABC".charAt(1) + ":" + "ABC".charCodeAt(1) + ":" + "ABC".codePointAt(2) + ":" + "ababa".lastIndexOf("ba") + ":" + "a-b-a".replaceAll("a", "z") + ":" + "x".concat("y", "z");
                    var sIterArr = [];
                    for (var ch1 of "hi") sIterArr.push(ch1);
                    var sIter = sIterArr.join(",");

                    // Array helpers
                    var arr = [10, 20];
                    var ent = [...arr.entries()].map(function(e) { return e[0] + ":" + e[1]; }).join(",");
                    var ks = [...arr.keys()].join(",");
                    var vs = [...arr.values()].join(",");
                    var spreadAlArr = [];
                    for (var ch2 of { length: 2, 0: "p", 1: "q" }) spreadAlArr.push(ch2);
                    var spreadArrayLike = spreadAlArr.join("");
                    var spreadValArr = [];
                    for (var ch3 of { values: function() { return [7, 8]; } }) spreadValArr.push(ch3);
                    var spreadValues = spreadValArr.join(",");
                    var flatRes = [1, [2, [3]]].flat(2).join(",");

                    // Object / Number / Math / BigInt
                    var objVals = Object.values({ a: 1, b: 2 }).join(",");
                    var objEnt = Object.entries({ a: 1 }).map(function(e) { return e[0] + "=" + e[1]; }).join(",");
                    var objFromEnt1 = Object.fromEntries([["k", 9]]);
                    var objFromEnt2 = Object.fromEntries({ length: 1, 0: ["m", 4] });
                    var hasOwn = Object.hasOwn({ a: 1 }, "a") && !Object.hasOwn({ a: 1 }, "toString");
                    var objIs = Object.is(NaN, NaN) && !Object.is(1, 2);
                    var numChecks = Number.isFinite(42) && !Number.isFinite(Infinity) && Number.isNaN(NaN) && Number.isInteger(5.0);
                    var bi = BigInt("0xff") + BigInt("0b101") + BigInt("0o10") + BigInt(true) + BigInt(3.9);
                    var mathRes = Math.hypot(3, 4) + Math.trunc(-4.9) + Math.sign(-9);

                    // SharedArrayBuffer + SharedTypedArrayView across all widths (non-overlapping offsets)
                    var sab = new SharedArrayBuffer(32);
                    var i8 = new Int8Array(sab, 0, 2); i8[0] = -5;
                    var u8 = new Uint8Array(sab, 2, 2); u8[0] = 250;
                    var u8c = new Uint8ClampedArray(sab, 4, 2); u8c[0] = 300;
                    var i16 = new Int16Array(sab, 6, 1); i16[0] = -120;
                    var u16 = new Uint16Array(sab, 8, 1); u16[0] = 500;
                    var i32 = new Int32Array(sab, 8, 2); i32[1] = -123456;
                    var u32 = new Uint32Array(sab, 16, 1); u32[0] = 3000000000;
                    var f32 = new Float32Array(sab, 20, 1); f32[0] = 1.5;
                    var f64 = new Float64Array(sab, 24, 1); f64[0] = 3.25;
                    var sabOk = (i8[0] === -5) && (u8[0] === 250) && (u8c[0] === 255) &&
                        (i32[1] === -123456) && (u32[0] === 3000000000) && (f32[0] === 1.5) && (f64[0] === 3.25) &&
                        (f64.buffer === sab) && (f64.byteOffset === 24) && (f64.byteLength === 8) && (f64.BYTES_PER_ELEMENT === 8);

                    // Proxy on function target & object target + Proxy.revocable + Reflect
                    var trapCalls = [];
                    function BaseFn(x) { this.x = x; }
                    BaseFn.prototype.tag = "base";
                    var fnProxy = new Proxy(BaseFn, {
                        apply: function(t, thisArg, args) { trapCalls.push("apply"); return args[0] * 2; },
                        construct: function(t, args) { trapCalls.push("construct"); return { x: args[0] + 1 }; },
                        get: function(t, k) { trapCalls.push("get:" + k); return t[k]; },
                        set: function(t, k, v) { trapCalls.push("set:" + k); t[k] = v; return true; },
                        deleteProperty: function(t, k) { trapCalls.push("del:" + k); return delete t[k]; },
                        has: function(t, k) { trapCalls.push("has:" + k); return k in t; },
                        ownKeys: function(t) { trapCalls.push("ownKeys"); return Object.keys(t); },
                        getPrototypeOf: function(t) { trapCalls.push("getProto"); return Object.getPrototypeOf(t); },
                        setPrototypeOf: function(t, p) { trapCalls.push("setProto"); return true; }
                    });
                    var fnApplied = fnProxy(21);
                    var fnConstructed = new fnProxy(10);
                    fnProxy.extra = 99;
                    var fnExtra = fnProxy.extra;
                    var fnHas = "extra" in fnProxy;
                    var fnKeys = Object.keys(fnProxy);
                    var fnProto = Reflect.getPrototypeOf(fnProxy);
                    var fnSetProto = Reflect.setPrototypeOf(fnProxy, Object.prototype);
                    // delete fnProxy.extra invokes Proxy deleteProperty trap (+1 trapCalls)
                    var fnDel = delete fnProxy.extra;

                    var objTarget = { a: 1, b: 2 };
                    var objProxy = new Proxy(objTarget, {
                        getPrototypeOf: function(t) { return { custom: true }; },
                        setPrototypeOf: function(t, p) { return true; },
                        deleteProperty: function(t, k) { return delete t[k]; },
                        has: function(t, k) { return k in t; },
                        ownKeys: function(t) { return ["a"]; }
                    });
                    var opHas = ("a" in objProxy);
                    var opProto = Reflect.getPrototypeOf(objProxy).custom === true;
                    Reflect.setPrototypeOf(objProxy, {});
                    Reflect.defineProperty(objTarget, "c", { value: 3, enumerable: true });
                    var opDesc = Reflect.getOwnPropertyDescriptor(objTarget, "c");
                    var opKeys = Object.keys(objProxy).join(",");
                    delete objProxy.b;

                    var rev = Proxy.revocable({ v: 1 }, {});
                    var beforeRevoke = rev.proxy.v;
                    rev.revoke();
                    var revokedThrew = false;
                    try { var _x = rev.proxy.v; } catch (e) { revokedThrew = true; }

                    // URI encode/decode
                    var rawUri = "https://ex.test/a b?x=1&y=안녕%ZZ";
                    var encComp = encodeURIComponent("a b/안녕");
                    var decComp = decodeURIComponent(encComp);
                    var encUri = encodeURI("https://ex.test/a b");
                    var decUri = decodeURI(encUri);
                    var decMalformed = decodeURIComponent("%ZZ");

                    // structuredClone
                    var cloned = structuredClone({ a: [1, 2], m: new Map([["k", 3]]), s: new Set([4]) });

                    return JSON.stringify({
                        sPad: sPad,
                        sTrim: sTrim,
                        sChars: sChars,
                        sIter: sIter,
                        ent: ent,
                        ks: ks,
                        vs: vs,
                        spreadArrayLike: spreadArrayLike,
                        spreadValues: spreadValues,
                        flatRes: flatRes,
                        objVals: objVals,
                        objEnt: objEnt,
                        fromEnt: objFromEnt1.k + objFromEnt2.m,
                        hasOwn: hasOwn,
                        objIs: objIs,
                        numChecks: numChecks,
                        bi: bi,
                        mathRes: mathRes,
                        sabOk: sabOk,
                        fnApplied: fnApplied,
                        fnConstructed: fnConstructed.x,
                        fnExtra: fnExtra,
                        fnHas: fnHas,
                        fnDel: fnDel,
                        fnSetProto: fnSetProto,
                        trapCount: trapCalls.length,
                        opHas: opHas,
                        opProto: opProto,
                        opDescVal: opDesc && opDesc.value,
                        opKeys: opKeys,
                        beforeRevoke: beforeRevoke,
                        revokedThrew: revokedThrew,
                        decComp: decComp,
                        decUri: decUri,
                        decMalformed: decMalformed,
                        clonedLen: cloned.a.length
                    });
                })()
                """.trimIndent()
            )
            expect(resJson).toEqual(
                """{"sPad":"005-5xx","sTrim":"hi  |  hi","sChars":"B:66:67:3:z-b-z:xyz","sIter":"h,i","ent":"0:10,1:20","ks":"0,1","vs":"10,20","spreadArrayLike":"pq","spreadValues":"7,8","flatRes":"1,2,3","objVals":"1,2","objEnt":"a=1","fromEnt":13,"hasOwn":true,"objIs":true,"numChecks":true,"bi":272,"mathRes":0,"sabOk":true,"fnApplied":42,"fnConstructed":11,"fnExtra":99,"fnHas":true,"fnDel":true,"fnSetProto":true,"trapCount":10,"opHas":true,"opProto":true,"opDescVal":3,"opKeys":"a","beforeRevoke":1,"revokedThrew":true,"decComp":"a b/안녕","decUri":"https://ex.test/a b","decMalformed":"%ZZ","clonedLen":2}"""
            )

            // Promise.finally (resolve + reject) & Promise.race
            val (_, promStarted) = runtime.evaluateJavaScript(
                """
                (function() {
                    window.__promOut = { done: false, finOk: false, finErr: false, raceVal: 0 };
                    var p1 = Promise.resolve(11).finally(function() { window.__promOut.finOk = true; });
                    var p2 = Promise.reject("e").finally(function() { window.__promOut.finErr = true; }).catch(function(e) { return e; });
                    var p3 = Promise.race([Promise.resolve(77), Promise.resolve(88)]);
                    Promise.all([p1, p2, p3]).then(function(vals) {
                        window.__promOut.raceVal = vals[2];
                        window.__promOut.p1Val = vals[0];
                        window.__promOut.p2Val = vals[1];
                        window.__promOut.done = true;
                    });
                    return "ok";
                })()
                """.trimIndent()
            )
            expect(promStarted).toEqual("ok")
            pumpUntilDone(runtime, "window.__promOut && window.__promOut.done")
            val (_, promOut) = runtime.evaluateJavaScript(
                "JSON.stringify(window.__promOut)"
            )
            expect(promOut).toEqual("""{"done":true,"finOk":true,"finErr":true,"raceVal":77,"p1Val":11,"p2Val":"e"}""")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("exercises NjsEsModuleLoader import maps, document module scripts, dynamicImport, export variants, and error events", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave4Es6Runtime(jsErrors)
        try {
            val moduleFiles = mapOf(
                "https://mod.test/pkg/math.js" to """
                    // line comment with import/export words
                    /* block comment */
                    const str = "export const fake = 1;";
                    const tpl = `template ${'$'}{1 + 2}`;
                    const rx = /abc\/def/g;
                    export function add(a, b) { return a + b; }
                    export default class Calc {
                        mul(a, b) { return a * b; }
                    }
                    const hidden = 7;
                    export { hidden as lucky };
                """.trimIndent(),
                "https://mod.test/app/entry.js" to """
                    import Calc, {
                        add,
                        lucky
                    } from "@pkg/math.js";
                    import { add as addRel } from "../pkg/math.js";
                    window.__modResults = {
                        sum: add(2, 3),
                        mul: new Calc().mul(4, 5),
                        lucky: lucky,
                        rel: addRel(10, 1)
                    };
                    export const ready = true;
                """.trimIndent(),
                "https://mod.test/app/dyn.js" to """
                    export default function greet(name) { return "hi " + name; }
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
                    val body = moduleFiles[url]
                    if (body != null) {
                        WebResourceResult(url, 200, "OK", "application/javascript", bytes = body.encodeToByteArray())
                    } else {
                        WebResourceResult(url, 404, "Not Found", "text/plain")
                    }
                },
                preprocessScript = { src -> NjsEs6Preprocessor.preprocess(src) }
            ).also { it.install() }

            runtime.loadHtml("<!DOCTYPE html><html><head></head><body></body></html>", "https://mod.test/")
            val doc = ctx.engine.document
            doc.onDynamicScriptInserted = null
            val head = doc.head!!
            fun addScript(type: String, srcAttr: String? = null, text: String = "") {
                val el = doc.createElement("script")
                el.setAttribute("type", type)
                if (srcAttr != null) el.setAttribute("src", srcAttr)
                if (text.isNotEmpty()) el.appendChild(doc.createTextNode(text))
                head.appendChild(el)
            }
            addScript(
                "importmap",
                text = """
                    {
                        "imports": {
                            "@pkg/": "/pkg/",
                            "dyn": "/app/dyn.js"
                        },
                        "scopes": {
                            "/app/": {
                                "@scoped": "/pkg/math.js"
                            }
                        }
                    }
                """.trimIndent()
            )
            addScript("importmap", text = "{ invalid json ")
            addScript("module", srcAttr = "app/entry.js")
            addScript("module", srcAttr = "app/missing.js")
            addScript(
                "module",
                text = """
                    import { add } from "@pkg/math.js";
                    window.__inlineModVal = add(100, 23);
                """.trimIndent()
            )

            runtime.evaluateJavaScript(
                """
                window.__winErrors = [];
                window.addEventListener("error", function(e) {
                    window.__winErrors.push(e.message || "err");
                });
                """.trimIndent()
            )

            val count = loader.processDocumentModuleScripts(ctx.engine.document)
            expect(count).toEqual(3)

            val (_, modSummary) = runtime.evaluateJavaScript(
                "JSON.stringify({ r: window.__modResults, inline: window.__inlineModVal, errCount: window.__winErrors.length })"
            )
            expect(modSummary).toEqual("""{"r":{"sum":5,"mul":20,"lucky":7,"rel":11},"inline":123,"errCount":2}""")

            // Dynamic import success & failure
            val dynPromise = loader.dynamicImport("dyn", "https://mod.test/app/entry.js")
            val badPromise = loader.dynamicImport("bare-unmapped", "https://mod.test/app/entry.js")
            ctx.jsGlobal.set("dynP", dynPromise)
            ctx.jsGlobal.set("badP", badPromise)
            runtime.evaluateJavaScript(
                """
                window.__dynOut = { done: false };
                dynP.then(function(ns) {
                    window.__dynOut.greet = ns.default("world");
                    return badP.then(function() {
                        window.__dynOut.badRejected = false;
                    }, function(err) {
                        window.__dynOut.badRejected = true;
                    });
                }).then(function() {
                    window.__dynOut.done = true;
                });
                """.trimIndent()
            )
            pumpUntilDone(runtime, "window.__dynOut && window.__dynOut.done")
            val (_, dynOut) = runtime.evaluateJavaScript("JSON.stringify(window.__dynOut)")
            expect(dynOut).toEqual("""{"done":true,"greet":"hi world","badRejected":true}""")

            // ErrorEvent & dispatchWindowError direct test
            val handled = loader.dispatchWindowError("synthetic error", "https://mod.test/app.js", 12, 4, Undefined)
            expect(handled).toEqual(false)
            val errEvt = loader.createErrorEvent("err2", "https://mod.test/app.js", 5, 2)
            expect(errEvt.get("message", Scopable.OR_NULL)?.toString()).toEqual("err2")
        } finally {
            runtime.dispose()
        }
    }
}
