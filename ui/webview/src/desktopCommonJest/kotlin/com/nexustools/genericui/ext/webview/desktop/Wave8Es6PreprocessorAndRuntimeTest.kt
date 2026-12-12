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

private fun createWave8Es6Runtime(
    jsErrors: MutableList<String> = ArrayList(),
    consoleMsgs: MutableList<String> = ArrayList(),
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
        onConsoleMessage = { lvl, msg, _, _ -> consoleMsgs.add("$lvl:$msg") },
        onJavaScriptError = { jsErrors.add(it) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val wave8Es6PreprocessorAndRuntimeSuite: JestSuiteNode = jestSuite("Wave8Es6PreprocessorAndRuntimeTest") {

    it("covers NjsEs6Preprocessor templates, derived super bracket/member calls, class generators, async nested scopes, for-of destructuring, and nullish/optional edge cases", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave8Es6Runtime(jsErrors)
        try {
            val nl = "\n"
            val cr = "\r"
            val code = buildString {
                // 1. Template literals & String.raw with escaped backtick, dollar, double quote, newline, CR, tab, backslash
                append("function tagFn(strings, v) { return strings.raw[0].length + ':' + strings[0].indexOf('`') + ':' + (v || 0); }\n")
                append("var tpl1 = `a\\\"b${nl}c\\r\\t\\\\\\`\\$${'$'}{10 + 2}`;\n")
                append("var tpl2 = `raw${nl}line${cr}end\t\"quote\\`\\$${'$'}{5}`;\n")
                append("var tagged = tagFn`hi\\`\"${nl}\t\\\\\\$${'$'}{9}`;\n")
                append("var taggedNoArg = tagFn`plain`;\n")

                // 2. Class generator methods, computed static field, nested class in derived ctor, super property & super['method']
                append(
                    """
                    class W8Base {
                        constructor(v) { this.baseVal = v; }
                        compute(x) { return x + 10; }
                    }
                    W8Base.prototype.baseProp = 42;
                    var statKey = 'stField';
                    class W8Sub extends W8Base {
                        static [statKey] = 77;
                        constructor(v) {
                            class InnerHelper extends W8Base {
                                constructor(k) { super(k * 2); }
                            }
                            super(v + new InnerHelper(3).baseVal);
                        }
                        *genSeq() {
                            yield 1;
                            yield 2;
                        }
                        readSuper() {
                            return super.baseProp + ':' + super['compute'](5) + ':' + (typeof super['missing']);
                        }
                    }
                    var subInst = new W8Sub(4);
                    var genIter = subInst.genSeq();
                    var genRes = genIter.next().value + ',' + genIter.next().value;
                    var superRes = subInst.readSuper() + ':' + W8Sub.stField;
                    """.trimIndent()
                )
                append("\n")

                // 3. Object rest destructuring with computed, string, numeric keys + for-of destructuring & bare-var target
                append(
                    """
                    var dynK = 'alpha';
                    var srcObj = { alpha: 1, 'beta-k': 2, 0: 3, keepA: 4, keepB: 5 };
                    const { [dynK]: vAlpha, 'beta-k': vBeta = 9, 0: vZero, ...restObj } = srcObj;
                    var pairSum = 0;
                    for (const [pk, pv] of [['x', 10], ['y', 20]]) {
                        pairSum += pv;
                    }
                    var bareItem;
                    var bareOut = '';
                    for (bareItem of ['p', 'q']) {
                        bareOut += bareItem;
                    }
                    """.trimIndent()
                )
                append("\n")

                // 4. Async functions: nested class inside async, conditional || await with templates/comments/regex/brackets,
                // inline await with regex/comments/arrow-blocks/ternary, and async object literal methods
                append(
                    """
                    async function w8AsyncComplex(flag) {
                        class AsyncLocal extends W8Base {
                            constructor(z) { super(z + 1); }
                        }
                        var al = new AsyncLocal(8);
                        var objM = {
                            async runM(v) { return await Promise.resolve(v + 3); },
                            async ['dynM'](v) { return await Promise.resolve(v + 4); }
                        };
                        var condOut = false;
                        // Conditional || await with template, comment, regex, brackets on LHS
                        (flag && `t${'$'}{1}`.length > 99 && /abc/.test('z') /* c */ && [1][0] === 9) || (condOut = await objM.runM(10));
                        var inlineVal = [
                            's',
                            `tpl`,
                            // line comment
                            /* block comment */
                            /reg/,
                            (x) => { return x + 1; },
                            flag ? await objM.dynM(20) : 0
                        ][4];
                        var arrowExpr = async (n) => await Promise.resolve(n * 2);
                        var arrowRes = await arrowExpr(6);
                        return al.baseVal + ':' + condOut + ':' + inlineVal + ':' + arrowRes;
                    }
                    var w8AsyncDone = '';
                    w8AsyncComplex(true).then(function(r) { w8AsyncDone = r; });
                    """.trimIndent()
                )
                append("\n")

                // 5. Optional chaining, logical assignment with complex targets, statement-block close braces before ??, and comment around '.'
                append(
                    """
                    var cObj = { sub: { a: { b: 55 } }, arr: [null, 2], box: { val: null } };
                    function getBox(s, t, r) { return cObj; }
                    (getBox('s', `tpl`, /*cmt*/ /rg/)).box.val ??= 88;
                    cObj.arr[0 + 1] &&= 19;
                    ({ ref: cObj }.ref).arr[0] ||= 31;
                    var cmtChain = cObj /* c1 */ . /* c2 */ sub?.a?.b;
                    var optBracket = cObj?.['sub']?.['a']?.b;

                    var blkRes1 = 'none';
                    if (true) { var rgx = /}/; var s2 = "a\nb"; } blkRes1 = null ?? 'if-ok';
                    var w8Probe = null;
                    if (true) { var rgx2 = /}/; var s3 = "a\nb"; } w8Probe ?? (blkRes1 = 'if-ok');
                    var blkRes2 = 'none';
                    if (false) {
                    } else { /* c */ } w8Probe ?? (blkRes2 = 'else-ok');
                    var blkRes3 = 'none';
                    try { 1; } finally { 2; } w8Probe ?? (blkRes3 = 'fin-ok');
                    var objNullish = { a: 1 } ?? 2;
                    var arrAfterBrace = [9][0] ?? 10;
                    var rightTpl = null ?? `r-${'$'}{1}` // eol
                        ;
                    var rightArr = [null ?? 4][0];
                    var andStop = (null ?? 7) && 8;
                    """.trimIndent()
                )
            }

            val (_, syncOut) = runtime.evaluateJavaScript(
                code + "\n" +
                    "[tpl1.length > 0, tpl2.length > 0, tagged, taggedNoArg, genRes, superRes, vAlpha, vBeta, vZero, Object.keys(restObj).sort().join(','), pairSum, bareOut, cObj.box.val, cObj.arr[1], cObj.arr[0], cmtChain, optBracket, blkRes1, blkRes2, blkRes3, typeof objNullish, arrAfterBrace, rightTpl, rightArr, andStop].join('|');"
            )
            for (i in 0 until 20) {
                runtime.stepPeriodicTick(16f)
            }
            val (_, asyncOut) = runtime.evaluateJavaScript("w8AsyncDone")

            expect(jsErrors).toEqual(emptyList<String>())
            expect(syncOut).toEqual("true|true|11:2:9|5:-1:0|1,2|42:15:undefined:77|1|2|3|keepA,keepB|30|pq|88|19|31|55|55|if-ok|else-ok|fin-ok|object|9|r-1|4|8")
            expect(asyncOut).toEqual("9:13:24:12")

            // Direct NjsEs6Preprocessor calls for edge syntax (escaped newline in string backward scan, unclosed EOF, arrow newline continuation, ?? right-hand EOF)
            val edge1 = NjsEs6Preprocessor.preprocess("if (true) { var s = \"a\\\nb\"; } z ?? 'ok'")
            expect(edge1.contains("?")).toBe(true)
            val edge2 = NjsEs6Preprocessor.preprocess("var f = (x = 1) => x ?? /* c */\n 5")
            expect(edge2.contains("=>")).toBe(false)
            val edge3 = NjsEs6Preprocessor.preprocess("var u = a ?? b")
            expect(edge3.contains("!== undefined")).toBe(true)
            val edge4 = NjsEs6Preprocessor.preprocess("var unclosed = `abc")
            expect(edge4.isNotEmpty()).toBe(true)
            val edge5 = NjsEs6Preprocessor.preprocess("var unclosedRx = /abc")
            expect(edge5.isNotEmpty()).toBe(true)
            val edge6 = NjsEs6Preprocessor.preprocess("async function f() { var fn = async (a) => /* c */ a?.b ?? [1]; return await fn({b: 2}); }")
            expect(edge6.contains("Promise")).toBe(true)
            val edge7 = NjsEs6Preprocessor.preprocess("if (true) { } !x ?? y")
            expect(edge7.contains("!== undefined")).toBe(true)
            val edge8 = NjsEs6Preprocessor.preprocess("var o = { a: 1 }\n[0] ?? 2")
            expect(edge8.contains("!== undefined")).toBe(true)
        } finally {
            runtime.dispose()
        }
    }

    it("covers WebViewWorkerRuntime reload before load, invalid loadUrl, location reload/assign, checkbox pointer click, script fetch throw, 250KB script trace, onload error, module error, and jsStackTrace", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val consoleMsgs = ArrayList<String>()
        val runtime = createWave8Es6Runtime(jsErrors, consoleMsgs)
        try {
            // 1. Reload before anything loaded (hits else renderDirtyTiles() branch)
            val seqBefore = runtime.engine.frameSequence
            val preReloadTiles = runtime.reload()
            expect(runtime.engine.document.url).toEqual("about:blank")
            expect(runtime.engine.layoutSyncRevision >= 1L).toBe(true)
            expect(runtime.engine.frameSequence).toEqual(seqBefore + if (preReloadTiles.isNotEmpty()) 1L else 0L)

            // 2. Navigation error via loadUrl (hits loadSync catch -> fallback error page)
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                if (reqUrl.endsWith("/boom-nav")) throw RuntimeException("nav-fetch-boom")
                WebResourceResult(reqUrl, 404, "Not Found", "text/plain")
            }
            runtime.loadUrl("https://w8-rt.test/boom-nav")
            expect(consoleMsgs.any { it.contains("Navigation error") }).toBe(true)

            // 3. Custom fetcher covering: main page, 250KB script, throwing subresource, onload-throwing script, throwing module
            val largeScript = "window.__w8BigLoaded = 1;\n" + " ".repeat(250_050)
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                when {
                    reqUrl.endsWith("/page.html") -> WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "text/html",
                        bytes = """
                            <!DOCTYPE html>
                            <html>
                            <head>
                                <script src="/big.js"></script>
                                <script src="/throw-fetch.js" onerror="window.__w8FetchErrEvt = true;"></script>
                                <script src="/ok.js" onload="throw new Error('w8-onload-boom');"></script>
                                <script type="module" src="/bad-mod.js" onerror="window.__w8BadModEvt = true;"></script>
                            </head>
                            <body style="margin:0;padding:0;">
                                <input id="cb" type="checkbox" style="width:40px;height:40px;display:block;">
                            </body>
                            </html>
                        """.trimIndent().encodeToByteArray()
                    )
                    reqUrl.endsWith("/next.html") -> WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "text/html",
                        bytes = "<!DOCTYPE html><html><body><div id='nxt'>next-ok</div></body></html>".encodeToByteArray()
                    )
                    reqUrl.endsWith("/big.js") -> WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "application/javascript",
                        bytes = largeScript.encodeToByteArray()
                    )
                    reqUrl.endsWith("/throw-fetch.js") -> throw RuntimeException("simulated-network-boom")
                    reqUrl.endsWith("/ok.js") -> WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "application/javascript",
                        bytes = "window.__w8OkLoaded = true;".encodeToByteArray()
                    )
                    reqUrl.endsWith("/bad-mod.js") -> WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "application/javascript",
                        bytes = "throw new Error('mod-exec-boom');".encodeToByteArray()
                    )
                    else -> WebResourceResult(reqUrl, 404, "Not Found", "text/plain")
                }
            }

            runtime.loadUrl("https://w8-rt.test/page.html")
            runtime.stepPeriodicTick(16f)

            expect(runtime.evaluateJavaScript("window.__w8BigLoaded").second).toEqual("1")
            expect(runtime.evaluateJavaScript("Boolean(window.__w8OkLoaded)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("Boolean(window.__w8FetchErrEvt)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("Boolean(window.__w8BadModEvt)").second).toEqual("true")
            expect(consoleMsgs.any { it.contains("[ScriptTrace]") }).toBe(true)
            expect(jsErrors.any { it.contains("w8-onload-boom") }).toBe(true)

            // 4. Click checkbox via handlePointerEvent down + up (hits WebFormControlPainter.handleControlClick input/change dispatch)
            runtime.renderDirtyTiles()
            runtime.evaluateJavaScript(
                """
                window.__cbEvents = [];
                var cb = document.getElementById('cb');
                cb.addEventListener('input', function() { window.__cbEvents.push('input:' + cb.checked); });
                cb.addEventListener('change', function() { window.__cbEvents.push('change:' + cb.checked); });
                """.trimIndent()
            )
            runtime.handlePointerEvent("down", 15f, 15f, 0)
            runtime.handlePointerEvent("up", 15f, 15f, 0)
            expect(runtime.evaluateJavaScript("window.__cbEvents.join(',')").second).toEqual("input:true,change:true")

            // 5. Reload via reload() when lastWasHtml == false (hits reload() loadUrl branch) and location.reload() / location.assign()
            runtime.reload()
            expect(runtime.evaluateJavaScript("window.__w8BigLoaded").second).toEqual("1")
            runtime.evaluateJavaScript("location.reload();")
            expect(runtime.evaluateJavaScript("window.__w8BigLoaded").second).toEqual("1")
            runtime.evaluateJavaScript("location.assign('/next.html');")
            expect(runtime.evaluateJavaScript("document.getElementById('nxt').textContent").second).toEqual("next-ok")

            // 6. JS error with deep call stack -> formatJsThrowable jsStackTrace formatting
            var caught = ""
            try {
                runtime.evaluateJavaScript("function a1(){ return a2(); } function a2(){ return JSON.parse('{bad'); } a1();")
            } catch (e: IllegalStateException) {
                caught = e.message.orEmpty()
            }
            expect(caught.isNotEmpty()).toBe(true)
        } finally {
            runtime.dispose()
        }
    }
}
