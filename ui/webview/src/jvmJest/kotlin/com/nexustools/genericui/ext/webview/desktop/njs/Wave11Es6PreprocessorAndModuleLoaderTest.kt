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

private fun createWave11Es6Runtime(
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

private fun pumpWave11Es6UntilDone(runtime: WebViewWorkerRuntime, checkExpr: String, maxRounds: Int = 40) {
    for (i in 0 until maxRounds) {
        runtime.stepPeriodicTick(16f)
        val (_, doneStr) = runtime.evaluateJavaScript(checkExpr)
        if (doneStr == "true") break
    }
}

@JestSuite
val wave11Es6PreprocessorAndModuleLoaderSuite: JestSuiteNode = jestSuite("Wave11Es6PreprocessorAndModuleLoaderTest") {

    it("covers NjsEs6Preprocessor derived ctor nested classes, async free arguments, nested async scopes, and optional member call chains", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave11Es6Runtime(jsErrors)
        try {
            val code = """
                // 1. Derived class constructor containing nested class & template literals
                class W11Base {
                    constructor(n) { this.baseN = n; }
                }
                class W11Derived extends W11Base {
                    constructor(n) {
                        super(n);
                        class LocalInner extends W11Base {
                            constructor(m) { super(m * 2); }
                        }
                        var li = new LocalInner(3);
                        var lbl = `d:${'$'}{li.baseN}`;
                        this.combined = this.baseN + ":" + lbl;
                    }
                }
                var w11D = new W11Derived(5);

                // 2. Optional chaining member calls covering splitTrailingMemberAccess & comment gaps
                function makeHolder(x) {
                    return {
                        val: x,
                        fn: function(a) { return this.val + a; },
                        arr: [{ step: function(b) { return b * 3; } }],
                        makeNested: function() { return { sub: function(k) { return k + 10; } }; }
                    };
                }
                var h1 = makeHolder(20);
                var callBracket = (makeHolder(10))["fn"]?.(5);
                var callLitMethod = ({ val: 4, m: function(k) { return this.val + k; } }).m?.(6);
                var callChain = h1.makeNested().sub?.(2);
                var callSpread = Math.max?.(...[3, 9, 4]);
                var propAfterComment = h1 /* comment */ .arr?.[0]?.step(4);
                var propAfterAssignComment = /* before */ h1?.val;
                var idxAfterOpt = h1?.arr[0].step(2);
                var tplOpt = `t:${'$'}{h1?.val ?? 0}`;
                var logAssignTpl = { a: null, b: 1, c: 2 };
                logAssignTpl.a ??= `fallback-${'$'}{1}`;
                var postInc = 1;
                var postIncRes = (postInc++ === 1) && /abc/.test("abc");
                var postDec = 2;
                var postDecRes = (postDec-- === 2) && /xyz/.test("xyz");

                // 3. Async functions with free `arguments`, nested class, nested async arrows/methods, ternaries & arrow blocks in statements
                async function w11AsyncArgs(x, y) {
                    var argCount = arguments.length;
                    var objWithArgKey = { arguments: 77 };
                    class InnerAsyncCls extends W11Base {
                        constructor(v) { super(v); }
                    }
                    var inst = new InnerAsyncCls(arguments[0] + arguments[1]);
                    var tplArg = `a=${'$'}{arguments[0]}`;
                    var nObj = {
                        async m1(z) { return await Promise.resolve(z + 1); },
                        async ["m2"](z) { return await Promise.resolve(z + 2); }
                    };
                    var aArrowBlk = async (v) => { return await Promise.resolve(v + 3); };
                    var aArrowExpr = async (v) => await Promise.resolve(v + 4);
                    var aArrowSingle = async v => await Promise.resolve(v + 5);
                    var aArrowSingleBlk = async v => { return await Promise.resolve(v + 6); };
                    var syncArrowInStmt = (u) => { return u * 2; };
                    var ternInStmt = true ? syncArrowInStmt(3) : 0;
                    var a1 = await nObj.m1(1);
                    var a2 = await nObj.m2(1);
                    var a3 = await aArrowBlk(1);
                    var a4 = await aArrowExpr(1);
                    var a5 = await aArrowSingle(1);
                    var a6 = await aArrowSingleBlk(1);
                    return argCount + objWithArgKey.arguments + inst.baseN + ternInStmt + a1 + a2 + a3 + a4 + a5 + a6 + tplArg.length;
                }

                // 4. Multi-var declarations & for-of/destructuring edge cases
                var mv1 = 1, mv2 = 2, mv3 = 3;
                var dSum = 0;
                for (var [da, db = 10] of [[1], [2, 3]]) {
                    dSum += da + db;
                }

                window.__w11PreDone = false;
                window.__w11PreRes = null;
                w11AsyncArgs(10, 20).then(function(asyncTotal) {
                    window.__w11PreRes = {
                        combined: w11D.combined,
                        callBracket: callBracket,
                        callLitMethod: callLitMethod,
                        callChain: callChain,
                        callSpread: callSpread,
                        propAfterComment: propAfterComment,
                        propAfterAssignComment: propAfterAssignComment,
                        idxAfterOpt: idxAfterOpt,
                        tplOpt: tplOpt,
                        logA: logAssignTpl.a,
                        postOps: [postIncRes, postDecRes],
                        mvSum: mv1 + mv2 + mv3,
                        dSum: dSum,
                        asyncTotal: asyncTotal
                    };
                    window.__w11PreDone = true;
                });
            """.trimIndent()

            runtime.evaluateJavaScript(code)
            pumpWave11Es6UntilDone(runtime, "window.__w11PreDone === true")
            val (_, jsonStr) = runtime.evaluateJavaScript("JSON.stringify(window.__w11PreRes)")
            expect(jsErrors).toEqual(emptyList<String>())
            val out = jsonStr.orEmpty()
            expect(out.contains("\"combined\":\"5:d:6\"")).toBe(true)
            expect(out.contains("\"callBracket\":15")).toBe(true)
            expect(out.contains("\"callLitMethod\":10")).toBe(true)
            expect(out.contains("\"callChain\":12")).toBe(true)
            expect(out.contains("\"callSpread\":9")).toBe(true)
            expect(out.contains("\"propAfterComment\":12")).toBe(true)
            expect(out.contains("\"propAfterAssignComment\":20")).toBe(true)
            expect(out.contains("\"idxAfterOpt\":6")).toBe(true)
            expect(out.contains("\"tplOpt\":\"t:20\"")).toBe(true)
            expect(out.contains("\"logA\":\"fallback-1\"")).toBe(true)
            expect(out.contains("\"postOps\":[true,true]")).toBe(true)
            expect(out.contains("\"dSum\":16")).toBe(true)
            expect(out.contains("\"asyncTotal\":146")).toBe(true)

            // Direct preprocess assertions for `class extends (await ...)` and destructuring / class bracket expressions
            val directSrc = """
                class ExtBracket extends (getBaseArr()[0]) {
                    ["computed"](a, b) { return a + b; }
                }
                async function nestedAwaitExt() {
                    var C = class extends (await getBase()) { m() { return 1; } };
                    return new C();
                }
            """.trimIndent()
            val pre = NjsEs6Preprocessor.preprocess(directSrc)
            expect(pre.contains("ExtBracket")).toBe(true)
            expect(pre.contains("nestedAwaitExt")).toBe(true)
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsEsModuleLoader default-only imports, newline/comment export forms, import.meta escapes, malformed src, and budget expiry", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave11Es6Runtime(jsErrors)
        try {
            val ctx = runtime.pluginContext
            val files = mapOf(
                "https://mod11.test/dir/dep.js" to """
                    // line comment in module
                    /* block comment */
                    const hidden = "esc\\\"line\n\r\t";
                    export const val = /* val comment */ 41 // eol comment
                    ;
                    export default function defFn(x) {
                        // inner line comment
                        /* inner block comment */
                        return x + val;
                    }
                    export {
                        hidden as escapedStr
                    };
                """.trimIndent(),
                "https://mod11.test/dir/reexp.js" to """
                    export {
                        val
                    }
                    from "./dep.js";
                    export { escapedStr } from './dep.js';
                """.trimIndent(),
                "https://mod11.test/entry.js" to """
                    import defFn from "./dir/dep.js";
                    import { val, escapedStr } from "./dir/reexp.js";
                    // import inside comment/string should not be rewritten: "import x from 'y'"
                    const dynUrl = import.meta.resolve("./dir/dep.js");
                    export default function runEntry() {
                        return { sum: defFn(1), val: val, hasTab: escapedStr.indexOf("\t") >= 0, dynUrl: dynUrl };
                    }
                    window.__w11ModRes = runEntry();
                """.trimIndent()
            )
            val loader = NjsEsModuleLoader(
                jsGlobal = ctx.jsGlobal,
                engine = ctx.engine,
                scheduler = ctx.scheduler,
                events = ctx.events,
                windowObj = ctx.windowObj,
                moduleFetcher = { url, _ ->
                    val body = files[url]
                    if (body != null) {
                        WebResourceResult(url, 200, "OK", "application/javascript", bytes = body.encodeToByteArray())
                    } else {
                        WebResourceResult(url, 404, "Not Found", "text/plain")
                    }
                }
            ).also { it.install() }

            runtime.loadHtml("<!DOCTYPE html><html><head></head><body></body></html>", "https://mod11.test/")
            val doc = ctx.engine.document
            doc.onDynamicScriptInserted = null

            // Malformed src URL on module script triggers catch in executeModuleElement
            val badSrcScript = doc.createElement("script").apply {
                setAttribute("type", "module")
                setAttribute("src", "http://[invalid-ipv6")
            }
            doc.head!!.appendChild(badSrcScript)

            // Valid module entry script
            val entryScript = doc.createElement("script").apply {
                setAttribute("type", "module")
                setAttribute("src", "entry.js")
            }
            doc.head!!.appendChild(entryScript)

            // Budget-expired module script during processDocumentModuleScripts
            val inlineBudgetScript = doc.createElement("script").apply {
                setAttribute("type", "module")
                appendChild(doc.createTextNode("export const b = 99;"))
            }
            doc.head!!.appendChild(inlineBudgetScript)

            // Execute importmap/module scripts in document
            val executed = loader.processDocumentModuleScripts(doc)
            expect(executed >= 2).toBe(true)

            val (_, modJson) = runtime.evaluateJavaScript("JSON.stringify(window.__w11ModRes)")
            val modOut = modJson.orEmpty()
            expect(modOut.contains("\"sum\":42")).toBe(true)
            expect(modOut.contains("\"val\":41")).toBe(true)
            expect(modOut.contains("\"hasTab\":true")).toBe(true)
            expect(modOut.contains("\"dynUrl\":\"https://mod11.test/dir/dep.js\"")).toBe(true)

            // Also verify budget abort inside executeModuleElement preserves unexecuted state
            val lateScript = doc.createElement("script").apply {
                setAttribute("type", "module")
                appendChild(doc.createTextNode("window.__w11LateRan = true;"))
            }
            doc.head!!.appendChild(lateScript)
            var lateExpired = false
            try {
                loader.executeModuleElement(lateScript, "https://mod11.test/") { true }
            } catch (_: NjsEsModuleLoader.ModuleLoadBudgetExpiredException) {
                lateExpired = true
            }
            expect(lateExpired).toBe(true)
            expect(runtime.evaluateJavaScript("Boolean(window.__w11LateRan)").second).toEqual("false")
        } finally {
            runtime.dispose()
        }
    }
}
