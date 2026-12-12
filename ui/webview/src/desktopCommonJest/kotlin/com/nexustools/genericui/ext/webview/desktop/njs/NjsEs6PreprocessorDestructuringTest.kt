package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.time.TimeSource

private fun createPreprocessorTestRuntime(
    jsErrors: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities(),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = { },
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val njsEs6PreprocessorDestructuringSuite: JestSuiteNode = jestSuite("NjsEs6PreprocessorDestructuringTest") {

    it("desugarsDestructuringParametersAndProloguesWithoutLeavingRawSyntax", timeoutMs = 15_000L) {
        expect(NjsEs6Preprocessor.PREPROCESSOR_VERSION >= 32).toBe(true)

        val cases = listOf(
            "var fn1 = function(e, {allowed: l, disallowed: i}) { return l + ':' + i; };",
            "var fn2 = function(e,{allowed:l,disallowed:i}={}){return l;};",
            "var fn3 = function(e,{initialFocus:S,initialFocusFallback:T,containers:F,features:C=15,...I}){return C;};",
            "let {ownerDocument: a = null, ...p} = obj;",
            "let{defaultContainers:e=[],portals:t,mainTreeNode:n}=obj;",
            "var fn4 = function({a:{b:c=1}}){return c;};",
            "const arr1 = ({a: b = 1, ...r}) => b + r.c;",
            "const arr2 = (e, {allowed: l, disallowed: i} = {}) => l;",
            "for (const {a: b, ...c} of items) { out.push(b); }",
            "for(const{a:b}of items){out.push(b);}",
            "async function fn5({a: b = 1, ...r}) { return await Promise.resolve(b + r.c); }",
            "class Panel { constructor({a: b = 1, ...r}) { this.b = b; this.r = r; } render({allowed: l, disallowed: i} = {}) { return l; } }"
        )

        for (src in cases) {
            val out = NjsEs6Preprocessor.preprocess(src)
            expect(out.contains("let {")).toBe(false)
            expect(out.contains("let{")).toBe(false)
            expect(out.contains("const {")).toBe(false)
            expect(out.contains("const{")).toBe(false)
            expect(out.contains("allowed:")).toBe(false)
            expect(out.contains("initialFocus:")).toBe(false)
            expect(out.contains("ownerDocument:")).toBe(false)
            expect(out.contains("defaultContainers:")).toBe(false)
            expect(out.contains("a:")).toBe(false)
            expect(out.contains("b:")).toBe(false)
            expect(out.contains("...I")).toBe(false)
            expect(out.contains("...p")).toBe(false)
            expect(out.contains("...r")).toBe(false)
            expect(out.contains("...c")).toBe(false)
        }
    }

    it("executesDesugaredFunctionArrowClassForOfAndAsyncDestructuringInNjs", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createPreprocessorTestRuntime(jsErrors = jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                <script>
                  // 1. Function params with object destructuring (no default, with default, with rest, nested)
                  const fnNoDefault = function(e, {allowed: l, disallowed: i}) {
                    return e + ':' + l + ':' + i;
                  };
                  const fnWithDefault = function(e,{allowed:l,disallowed:i}={}){
                    return e + ':' + (l || 'none') + ':' + (i || 'none');
                  };
                  const fnComplex = function(e,{initialFocus:S,initialFocusFallback:T,containers:F,features:C=15,...I}){
                    return e + ':' + S + ':' + T + ':' + F + ':' + C + ':' + I.extra + ':' + ('features' in I);
                  };
                  const fnNested = function({a:{b:c=1}}){
                    return c;
                  };
                  const fnNestedDefault = function({a:{b:c=7}={}}={}){
                    return c;
                  };

                  // 2. Minified & spaced destructuring declarations with renamed defaults and rest
                  const obj1 = { ownerDocument: undefined, keep: 10, extra: 20 };
                  let {ownerDocument: docVal = null, ...restObj1} = obj1;
                  const obj2 = { portals: 'P', mainTreeNode: 'M' };
                  let{defaultContainers:containers=[],portals:p,mainTreeNode:m}=obj2;

                  // 3. Arrow functions with destructuring params, renamed defaults, and rest
                  const arrowRest = ({a: b = 1, ...r}) => b + ':' + (r.c || 0) + ':' + ('a' in r);
                  const arrowDefault = (e, {allowed: l, disallowed: i} = {}) => e + '|' + (l || '-') + '|' + (i || '-');
                  const arrowNested = ({x: {y: z = 9}}) => z * 2;
                  const mapped = [{id: 1, label: 'one'}, {id: 2}].map(({id, label: lbl = 'def'}) => id + '=' + lbl);

                  // 4. for..of with destructuring & rest
                  const items = [{a: 1, x: 10}, {a: 2, y: 20}];
                  const forOfOut = [];
                  for (const {a: b, ...c} of items) {
                    forOfOut.push(b + ':' + (c.x || c.y) + ':' + ('a' in c));
                  }
                  const forOfMinOut = [];
                  for(const{a:val}of items){forOfMinOut.push(val);}

                  // 5. Class constructor & methods with destructuring params
                  class Box {
                    constructor({width: w = 10, ...rest}) {
                      this.w = w;
                      this.tag = rest.tag || '';
                    }
                    format({prefix: p = '[', suffix: s = ']'} = {}) {
                      return p + this.w + ':' + this.tag + s;
                    }
                  }
                  const box = new Box({width: 42, tag: 'ok'});

                  // 6. Async function & async arrow with destructuring params
                  async function asyncDestr({a: b = 5, ...r}) {
                    const v = await Promise.resolve(b + (r.c || 0));
                    return v;
                  }
                  const asyncArrowDestr = async ({k: v = 3, ...r}) => (await Promise.resolve(v)) + ':' + (r.z || 0);

                  window.__asyncDestrOut = '';
                  asyncDestr({c: 7}).then(r1 => {
                    return asyncArrowDestr({k: 8, z: 4}).then(r2 => {
                      window.__asyncDestrOut = r1 + '|' + r2;
                    });
                  });

                  window.__destrReport = {
                    f1: fnNoDefault('x', {allowed: 'A', disallowed: 'D'}),
                    f2: fnWithDefault('y') + '/' + fnWithDefault('y', {allowed: 'B'}),
                    f3: fnComplex('k', {initialFocus: 1, initialFocusFallback: 2, containers: 3, extra: 99}),
                    f4: fnNested({a: {}}) + ':' + fnNested({a: {b: 42}}) + ':' + fnNestedDefault(),
                    d1: String(docVal) + ':' + restObj1.keep + ':' + restObj1.extra + ':' + ('ownerDocument' in restObj1),
                    d2: containers.length + ':' + p + ':' + m,
                    a1: arrowRest({c: 5}) + '/' + arrowRest({a: 4, c: 9}),
                    a2: arrowDefault('E') + '/' + arrowDefault('E', {allowed: 'Y', disallowed: 'N'}),
                    a3: arrowNested({x: {}}) + ':' + arrowNested({x: {y: 5}}) + ':' + mapped.join(','),
                    fo: forOfOut.join('|') + '/' + forOfMinOut.join(','),
                    cls: box.format() + '/' + box.format({prefix: '<', suffix: '>'})
                  };
                </script>
                </body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://destructuring-test.local/index.html")
            for (step in 0 until 6) {
                runBlocking { delay(10L) }
                runtime.stepPeriodicTick(16f)
            }

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__destrReport.f1").second).toEqual("x:A:D")
            expect(runtime.evaluateJavaScript("window.__destrReport.f2").second).toEqual("y:none:none/y:B:none")
            expect(runtime.evaluateJavaScript("window.__destrReport.f3").second).toEqual("k:1:2:3:15:99:false")
            expect(runtime.evaluateJavaScript("window.__destrReport.f4").second).toEqual("1:42:7")
            expect(runtime.evaluateJavaScript("window.__destrReport.d1").second).toEqual("null:10:20:false")
            expect(runtime.evaluateJavaScript("window.__destrReport.d2").second).toEqual("0:P:M")
            expect(runtime.evaluateJavaScript("window.__destrReport.a1").second).toEqual("1:5:false/4:9:false")
            expect(runtime.evaluateJavaScript("window.__destrReport.a2").second).toEqual("E|-|-/E|Y|N")
            expect(runtime.evaluateJavaScript("window.__destrReport.a3").second).toEqual("18:10:1=one,2=def")
            expect(runtime.evaluateJavaScript("window.__destrReport.fo").second).toEqual("1:10:false|2:20:false/1,2")
            expect(runtime.evaluateJavaScript("window.__destrReport.cls").second).toEqual("[42:ok]/<42:ok>")
            expect(runtime.evaluateJavaScript("window.__asyncDestrOut").second).toEqual("12|8:4")
        } finally {
            runtime.dispose()
        }
    }

    it("desugarsAndExecutesArrowTernaryObjectLiteralAndDeepChainsInNjs", timeoutMs = 30_000L) {
        val ternaryOut = NjsEs6Preprocessor.preprocess("const fn = cond ? ({a = 1}) => a + 1 : ({b = 2}) => b + 2;")
        expect(ternaryOut.contains("=>")).toBe(false)
        expect(ternaryOut.contains("return a + 1 :")).toBe(false)

        val objRetOut = NjsEs6Preprocessor.preprocess("const mk = ({a: x = 3}) => ({v: x});")
        expect(objRetOut.contains("=>")).toBe(false)
        expect(objRetOut.contains("a: x")).toBe(false)

        val objPropOut = NjsEs6Preprocessor.preprocess("const holder = { f: ({a: b = 1, ...r}) => b + (r.c || 0), g: 9 };")
        expect(objPropOut.contains("=>")).toBe(false)
        expect(objPropOut.contains("...r")).toBe(false)
        expect(objPropOut.contains("g: 9")).toBe(true)

        val semiDefaultOut = NjsEs6Preprocessor.preprocess("const getMsg = ({msg = \"a;b\"}) => msg;")
        expect(semiDefaultOut.contains("=>")).toBe(false)
        expect(semiDefaultOut.contains("\"a;b\"")).toBe(true)

        // Deeply nested arrow chain (> MAX_PREPROCESS_DEPTH) must terminate cleanly without StackOverflowError
        val deepChain = buildString {
            append("const deep = ")
            for (k in 1..60) append("({p$k = $k}) => ")
            append("p1;")
        }
        val deepOut = NjsEs6Preprocessor.preprocess(deepChain)
        expect(deepOut.contains("function(__param")).toBe(true)

        val jsErrors = ArrayList<String>()
        val runtime = createPreprocessorTestRuntime(jsErrors = jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                <script>
                  var pick = function(cond) {
                    return cond ? ({a = 1}) => a + 1 : ({b = 2}) => b + 2;
                  };
                  const mkObj = ({a: x = 3}) => ({v: x});
                  const holder = {
                    f: ({a: b = 1, ...r}) => b + (r.c || 0),
                    t: true ? ({k = 4}) => (k > 2 ? k * 2 : k) : ({k = 5}) => k,
                    g: 9
                  };
                  const getMsg = ({msg = "a;b"}) => msg;
                  const getTplMsg = ({msg = `x;${'$'}{1 + 2}`}) => msg;
                  const chain = ({a = 1}) => ({b = 2}) => ({c = 3}) => ({d = 4}) => ({e = 5}) => ({f = 6}) => a + b + c + d + e + f;

                  window.__arrowReport = {
                    tTrue: pick(true)({}) + ':' + pick(true)({a: 10}),
                    tFalse: pick(false)({}) + ':' + pick(false)({b: 20}),
                    objRet: mkObj({}).v + ':' + mkObj({a: 9}).v,
                    holderF: holder.f({c: 5}) + ':' + holder.f({a: 4, c: 3}) + ':' + holder.g,
                    holderT: holder.t({}) + ':' + holder.t({k: 1}),
                    semi: getMsg({}) + '|' + getMsg({msg: 'ok;1'}) + '|' + getTplMsg({}),
                    chain: chain({})({})({})({})({})({}) + ':' + chain({a: 10})({b: 20})({})({})({})({f: 60})
                  };
                </script>
                </body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://arrow-ternary-test.local/index.html")
            for (step in 0 until 4) {
                runBlocking { delay(10L) }
                runtime.stepPeriodicTick(16f)
            }

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__arrowReport.tTrue").second).toEqual("2:11")
            expect(runtime.evaluateJavaScript("window.__arrowReport.tFalse").second).toEqual("4:22")
            expect(runtime.evaluateJavaScript("window.__arrowReport.objRet").second).toEqual("3:9")
            expect(runtime.evaluateJavaScript("window.__arrowReport.holderF").second).toEqual("6:7:9")
            expect(runtime.evaluateJavaScript("window.__arrowReport.holderT").second).toEqual("8:1")
            expect(runtime.evaluateJavaScript("window.__arrowReport.semi").second).toEqual("a;b|ok;1|x;3")
            expect(runtime.evaluateJavaScript("window.__arrowReport.chain").second).toEqual("21:102")
        } finally {
            runtime.dispose()
        }
    }

    it("preprocessesLargeMinifiedIifeWithNestedParensInLinearTime", timeoutMs = 15_000L) {
        val sb = StringBuilder(270_000)
        sb.append("(function(){")
        val chunk = "var r=f(g(h((1+2),(3+4)),(5*(6+7))),(function(x){return x+1;})(8));"
        while (sb.length < 255_000) {
            sb.append(chunk)
        }
        sb.append("var tail=({a=1})=>a;return tail({});")
        sb.append("})();")
        val source = sb.toString()
        expect(source.length >= 250_000).toBe(true)

        val start = TimeSource.Monotonic.markNow()
        val out = NjsEs6Preprocessor.preprocess(source)
        val elapsedMs = start.elapsedNow().inWholeMilliseconds

        expect(elapsedMs < 2_000L).toBe(true)
        expect(out.contains("({a=1})=>")).toBe(false)
        expect(out.contains("function(__param")).toBe(true)
    }
}
