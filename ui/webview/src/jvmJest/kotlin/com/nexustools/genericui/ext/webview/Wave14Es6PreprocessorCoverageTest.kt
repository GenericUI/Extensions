package com.nexustools.genericui.ext.webview

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEs6Preprocessor
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.runtime.NjsExecutionBudgetExceededException

private fun createWave14Es6Runtime(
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

private fun pumpWave14Es6(runtime: WebViewWorkerRuntime, checkExpr: String, maxRounds: Int = 80) {
    for (i in 0 until maxRounds) {
        runtime.stepPeriodicTick(16f)
        val (_, v) = runtime.evaluateJavaScript(checkExpr)
        if (v == "true") break
    }
}

@JestSuite
val wave14Es6PreprocessorCoverageSuite: JestSuiteNode = jestSuite("Wave14Es6PreprocessorCoverageTest") {

    describe("NjsEs6Preprocessor direct transforms, edge scanners, and limits") {

        test("handles function defaults without other keywords, comments, escapes, and tagged templates") {
            val fnOnly = NjsEs6Preprocessor.preprocess("function f(a = 1) { return a; }")
            expect(fnOnly.contains("a === undefined")).toBe(true)

            val eofComment = NjsEs6Preprocessor.preprocess("var x = `hi`; // trailing eof")
            expect(eofComment.contains("\"hi\"")).toBe(true)
            expect(eofComment.contains("// trailing eof")).toBe(true)

            val unclosedBlock = NjsEs6Preprocessor.preprocess("var x = `hi`; /* unclosed")
            expect(unclosedBlock.contains("\"hi\"")).toBe(true)

            val tplEscapes = NjsEs6Preprocessor.preprocess(
                "var t = `line1\n\r\t\"\\\$\\\${1}`; var tagOut = myTag`raw\\n\n\r\t\"\${1 + 1}\\\\`;"
            )
            expect(tplEscapes.contains("__t.raw=")).toBe(true)
            expect(tplEscapes.contains("\\n")).toBe(true)
            expect(tplEscapes.contains("\\r")).toBe(true)
            expect(tplEscapes.contains("\\t")).toBe(true)

            val trailingBackslashTpl = NjsEs6Preprocessor.preprocess("var s = `abc\\")
            expect(trailingBackslashTpl.contains("\"abc\"")).toBe(true)

            val oddTrailingBackslashTpl = NjsEs6Preprocessor.preprocess("var s = `abc\\\\")
            expect(oddTrailingBackslashTpl.contains("abc\\\\")).toBe(true)
        }

        test("handles class edge syntax, uninitialized fields, malformed members, and super variations") {
            val anonClass = NjsEs6Preprocessor.preprocess("var C = class { m() { return 1; } };")
            expect(anonClass.contains("__Class")).toBe(true)

            val badExtends = NjsEs6Preprocessor.preprocess("class Broken extends ;")
            expect(badExtends.contains("class Broken extends")).toBe(true)

            val classEdgeMembers = NjsEs6Preprocessor.preprocess(
                """
                class Edge extends Base {
                    plainNoInit
                    ['compNoInit']
                    ['compInit'] = "hi" + `a` + { k: 1 }.k;
                    static() { return 1; }
                    get() { return 2; }
                    set() { return 3; }
                    async() { return 4; }
                    static get sp() { return 5; }
                    static set sp(v) { this._s = v; }
                    get ['compAcc']() { return 6; }
                    set ['compAcc'](v) { this._c = v; }
                    constructor(x) {
                        var s = "super()";
                        // super()
                        /* super() */
                        var t = `ctor:${'$'}{x}`;
                        function* genInner() { this.a = 1; yield 2; }
                        class NestedExt extends this.BaseCls { m() { return this.x; } }
                        super(super.makeArg());
                        super['dynCall'](1, 2);
                        var p = super['dynProp'];
                        if (x === 0) return
                        if (x === 1) { return }
                        // eof line comment
                    }
                    badMember(a, b)
                }
                """.trimIndent()
            )
            expect(classEdgeMembers.contains("__njs_super_construct")).toBe(true)
            expect(classEdgeMembers.contains("Object.defineProperty")).toBe(true)
            expect(classEdgeMembers.contains("return __self;")).toBe(true)
        }

        test("handles arrow probe boundaries, destructuring edge errors, and MAX_PREPROCESS_DEPTH") {
            val longParam = "a".repeat(1030)
            val tooLongArrow = NjsEs6Preprocessor.preprocess("var f = ($longParam) => 1;")
            expect(tooLongArrow.contains("=>")).toBe(true)

            val abortKwArrow = NjsEs6Preprocessor.preprocess("var g = (return 1); var h = (a = `t\${1}\\`\\\\x`) => a; var r = (a = /abc/) => a;")
            expect(abortKwArrow.contains("function(")).toBe(true)

            val badArrowDelims = NjsEs6Preprocessor.preprocess("var x = (a; b); var y = (a]); var z = (a});")
            expect(badArrowDelims.contains("var x")).toBe(true)

            val multilineDestr = NjsEs6Preprocessor.preprocess(
                "function outer() { let { a } =\n  getObj(),\n  b = 2\n  return a + b }"
            )
            expect(multilineDestr.contains("__destr")).toBe(true)

            val invalidDestr = NjsEs6Preprocessor.preprocess("let [123] = [1];")
            expect(invalidDestr.contains("let [123]")).toBe(true)

            // Exceed MAX_PREPROCESS_DEPTH (48) in nested destructuring
            var deepPattern = "x"
            for (i in 0 until 52) {
                deepPattern = "[$deepPattern]"
            }
            val deepDestr = NjsEs6Preprocessor.preprocess("const $deepPattern = val;")
            expect(deepDestr.contains("const ")).toBe(true)

            // Exceed MAX_PREPROCESS_DEPTH (48) in CPS async statements
            val deepAsync = buildString {
                append("async function deep() { ")
                for (i in 0 until 52) append("if (true) { ")
                append("await Promise.resolve(1);")
                for (i in 0 until 52) append(" }")
                append(" }")
            }
            val deepAsyncOut = NjsEs6Preprocessor.preprocess(deepAsync)
            expect(deepAsyncOut.contains("Promise.resolve")).toBe(true)
        }

        test("handles private ids, for-of single-stmt control-flow bodies, optional chaining, nullish, and budget checks") {
            val privWithComments = NjsEs6Preprocessor.preprocess(
                """
                class P {
                    #x = 1;
                    m() {
                        var a = "#notPriv";
                        var b = `#alsoNotPriv`;
                        // #comment
                        /* #block */
                        return this.#x;
                    }
                }
                """.trimIndent()
            )
            expect(privWithComments.contains("__priv_P_x")).toBe(true)
            expect(privWithComments.contains("\"#notPriv\"")).toBe(true)

            val forOfControlBodies = NjsEs6Preprocessor.preprocess(
                """
                for (const item of [1, 2])
                    if (item > 0) do { item++; } while (false); else switch (item) { case 1: break; }
                for (const item of [1])
                    try { throw item; } catch (e) {} finally {}
                for (const item of [1])
                    lbl: while (false) {}
                for (const item of [1])
                    async function innerA() { return 1; }
                for (const item of [1])
                    class InnerC {}
                """.trimIndent()
            )
            expect(forOfControlBodies.contains("__njsToArray")).toBe(true)

            val optAndNullish = NjsEs6Preprocessor.preprocess(
                """
                var v1 = new Box()?.prop;
                var v2 = obj /* c1 */ ?. /* c2 */ ['k']?.(1, 2);
                var v3 = delete obj?.fn?.();
                { var blk = 1; } null ?? "ok";
                if (true) null ?? "if";
                else null ?? "else";
                var v4 = "a\"b" ?? "c";
                var v5 = /abc/ ?? /def/;
                var v6 = (?? 1);
                var v7 = a ?? b // comment
                .prop;
                var v8 = a ?? b ? 1 : 2;
                var v9 = a ?? b && c;
                obj.x ||= cond ? 1 : 2;
                obj.y ??= b?.c ?? 3;
                var v10 = x++ ?? y--;
                """.trimIndent()
            )
            expect(optAndNullish.contains("__opt")).toBe(true)
            expect(optAndNullish.contains("__nc")).toBe(true)

            var tripped = false
            try {
                val many = (1..2600).joinToString("\n") { "let a$it = `x\${b?.c ?? $it}`;" }
                NjsEs6Preprocessor.preprocess(many) { true }
            } catch (_: NjsExecutionBudgetExceededException) {
                tripped = true
            }
            expect(tripped).toBe(true)
        }
    }

    describe("Runtime execution of transformed ES6+ constructs") {

        test("executes derived classes, super spread/computed, accessors, private fields, and default/rest params", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave14Es6Runtime(jsErrors)
            try {
                val script = """
                    class Base {
                        constructor(a, b) { this.sum = a + b; }
                        calc(x, y) { return x * 10 + y; }
                        static ['sCalc'](x) { return x + 50; }
                        get baseProp() { return 7; }
                    }
                    class Child extends Base {
                        #secret = 11;
                        ['instField'] = 22;
                        #readSecret() { return this.#secret; }
                        static _sv = 0;
                        static get sv() { return this._sv; }
                        static set sv(v) { this._sv = v + 1; }
                        get ['dynAcc']() { return this._da || 0; }
                        set ['dynAcc'](v) { this._da = v * 3; }
                        constructor(a, b, early) {
                            super(a, b);
                            var lbl = `sum=${'$'}{this.sum}`;
                            function nestedFn() { return typeof this; }
                            class LocalSub extends Base {
                                constructor(v) { super(v, 1); }
                            }
                            this.info = lbl + "|" + (new LocalSub(4)).sum + "|" + nestedFn();
                            if (early === 1) return
                            if (early === 2) { return }
                            this.afterEarly = true;
                        }
                        runSuper(args) {
                            return super.calc(...args) + "|" + super['calc'](2, 3) + "|" + super['baseProp'] + "|" + this.#readSecret() + "|" + this.instField;
                        }
                        static runStaticSuper() {
                            return super['sCalc'](5);
                        }
                    }
                    Child.sv = 9;
                    var c1 = new Child(3, 4, 0);
                    c1.dynAcc = 4;
                    var cEarly1 = new Child(1, 2, 1);
                    var cEarly2 = new Child(2, 3, 2);

                    function fnRest([a, ...rest] = [1, 2, 3], { ['k']: kv = 9 } = {}, ...tail) {
                        return a + rest.length + kv + tail.length;
                    }
                    var arrowTpl = (a = `t:${'$'}{1 + 2}`, ...r) => a + ":" + r.length;

                    window.__w14Cls = [
                        c1.info,
                        c1.afterEarly,
                        c1.runSuper([1, 2]),
                        Child.runStaticSuper(),
                        Child.sv,
                        c1.dynAcc,
                        String(cEarly1.afterEarly),
                        String(cEarly2.afterEarly),
                        fnRest(),
                        fnRest([5, 6], { k: 2 }, "x", "y"),
                        arrowTpl(undefined, 10, 20)
                    ].join("#");
                """.trimIndent()
                runtime.loadHtml("<!DOCTYPE html><html><body><script>$script</script></body></html>", "https://w14-cls.test/index.html")
                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w14Cls").second)
                    .toEqual("sum=7|5|object#true#12|23|7|11|22#55#10#12#undefined#undefined#12#10#t:3:2")
            } finally {
                runtime.dispose()
            }
        }

        test("executes async CPS blocks, if-await cond, while/for, try/finally, var hoisting, and conditional awaits", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave14Es6Runtime(jsErrors)
            try {
                val script = """
                    async function runAsyncEdges(flag) {
                        var hoisted = 1, tplH = `h${'$'}{2}`, rxH = /z/;
                        var objKeyVar = { var: 4, arguments: 5 };
                        var blockSum = 0;
                        {
                            var b1 = await Promise.resolve(10);
                            var b2 = await Promise.resolve(20);
                            blockSum = b1 + b2;
                        }
                        if (await Promise.resolve(flag)) {
                            blockSum += 1;
                        } else {
                            blockSum += 2;
                        }
                        if (flag) await Promise.resolve(0);
                        var w = 0, wSum = 0;
                        while (w < 2) {
                            wSum += await Promise.resolve(w + 1);
                            w++;
                        }
                        var fSum = 0;
                        for (var fi = 0; fi < 2; fi++) {
                            fSum += await Promise.resolve(fi + 2);
                        }
                        var finHits = 0;
                        try {
                            await Promise.reject("err14");
                        } catch (e) {
                            finHits += await Promise.resolve(10);
                        } finally {
                            finHits += 1;
                        }
                        try {
                            finHits += await Promise.resolve(2);
                        } finally {
                            finHits += 3;
                        }
                        const d1 = await Promise.resolve(3), d2 = await Promise.resolve(4);
                        var cOut = 0;
                        (cOut = await Promise.resolve(5), cOut += await Promise.resolve(6));
                        var tOut = 0;
                        flag ? (tOut = await Promise.resolve(7)) : (tOut = await Promise.resolve(8));
                        false || (tOut += await Promise.resolve(9));
                        true && (tOut += await Promise.resolve(1));
                        var inlineNested = (function(n) { return n + 1; })(await Promise.resolve(await Promise.resolve(12)));
                        var argSum = arguments.length + objKeyVar.var + objKeyVar.arguments;
                        return [hoisted, tplH, rxH.source, blockSum, wSum, fSum, finHits, d1 + d2, cOut, tOut, inlineNested, argSum].join("|");
                    }
                    var objMethods = {
                        async ['compM'](x = await Promise.resolve(3)) { return await Promise.resolve(x + 4); },
                        async: 12
                    };
                    var aSingle = async x => await Promise.resolve(x * 2);
                    var aBlock = async x => { return await Promise.resolve(x * 3); };

                    window.__w14AsyncDone = false;
                    window.__w14AsyncOut = "";
                    Promise.all([runAsyncEdges(true), objMethods.compM(), aSingle(5), aBlock(5)]).then(function(r) {
                        window.__w14AsyncOut = [r[0], r[1], objMethods.async, r[2], r[3]].join("#");
                        window.__w14AsyncDone = true;
                    });
                """.trimIndent()
                runtime.loadHtml("<!DOCTYPE html><html><body><script>$script</script></body></html>", "https://w14-async.test/index.html")
                pumpWave14Es6(runtime, "window.__w14AsyncDone === true")
                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w14AsyncOut").second)
                    .toEqual("1|h2|z|31|3|5|16|7|11|17|13|10#7#12#10#15")
            } finally {
                runtime.dispose()
            }
        }

        test("executes destructuring keys/rest, for-of targets, optional chaining, nullish, and logical assign", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave14Es6Runtime(jsErrors)
            try {
                val script = """
                    var dynKey = "dk";
                    const { [dynKey]: dv = 5, "str-k": sk, 0: zk, ...restObj } = { dk: 11, "str-k": 22, 0: 33, extra: 44 };
                    var existingTarget = 0;
                    var existingSum = 0;
                    for (existingTarget of [2, 4, 6]) existingSum += existingTarget;
                    var varForSum = 0;
                    for (var vf of [1, 3]) varForSum += vf;
                    var compForSum = 0;
                    for (const { ['v']: cv } of [{ v: 5 }, { v: 7 }]) compForSum += cv;

                    function Box(n) { this.n = n; this.mul = function(k) { return this.n * k; }; }
                    var b = new Box(6);
                    var opt1 = new Box(5)?.n;
                    var opt2 = b?.['mul']?.(3);
                    var opt3 = ({ fn: function(x) { return x + 9; } }).fn?.(1);
                    var del1 = delete b?.['mul']?.(2);
                    var del2 = delete b?.n;
                    var nul1 = ({ a: 1 }).a ?? 9;
                    var nul2 = "x\"y" ?? "z";
                    var nul3 = (null ?? 4) ? "yes" : "no";
                    var la = { a: 0, b: 1, c: null };
                    la.a ||= (true ? 8 : 9);
                    la.b &&= (false ? 1 : 7);
                    la.c ??= b?.n ?? 55;

                    window.__w14Ops = [
                        dv, sk, zk, restObj.extra,
                        existingSum, varForSum, compForSum,
                        opt1, opt2, opt3, del1, del2, String(b.n),
                        nul1, nul2, nul3, la.a, la.b, la.c
                    ].join("|");
                """.trimIndent()
                runtime.loadHtml("<!DOCTYPE html><html><body><script>$script</script></body></html>", "https://w14-ops.test/index.html")
                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w14Ops").second)
                    .toEqual("11|22|33|44|12|4|12|5|18|10|true|true|undefined|1|x\"y|yes|8|7|55")
            } finally {
                runtime.dispose()
            }
        }
    }
}
