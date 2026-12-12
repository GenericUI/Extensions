package com.nexustools.genericui.ext.webview.desktop.css

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEs6Preprocessor
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.runtime.NjsExecutionBudgetExceededException

private fun createWave13CssRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    prefersDark: Boolean = false
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_SHADOW_DOM to true,
            WebViewCapabilities.FEATURE_SVG to true
        ),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { jsErrors.add(it) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
        initialPrefersDark = prefersDark
    )
}

private fun pumpWave13Es6(runtime: WebViewWorkerRuntime, checkExpr: String, maxRounds: Int = 60) {
    for (i in 0 until maxRounds) {
        runtime.stepPeriodicTick(16f)
        val (_, v) = runtime.evaluateJavaScript(checkExpr)
        if (v == "true") break
    }
}

@JestSuite
val wave13Es6AndCssCascadeAndCompilerSuite: JestSuiteNode = jestSuite("Wave13Es6AndCssCascadeAndCompilerTest") {

    it("covers NjsEs6Preprocessor classes, accessors, derived ctors, async CPS, destructuring, logical assign, optional chaining, and budget check", timeoutMs = 25_000L) {
        // 1. Direct NjsEs6Preprocessor edge syntax + budget cancellation
        val hugeParams = (1..260).joinToString(",") { "p$it" }
        val overLimitArrow = "var fn = ($hugeParams) => 1;"
        val preLarge = NjsEs6Preprocessor.preprocess(overLimitArrow)
        expect(preLarge.contains("=>") || preLarge.contains("function")).toBe(true)

        val unclosedProbe = NjsEs6Preprocessor.preprocess("var x = (a /* comment */ + // line\n b); var y = a?.b;")
        expect(unclosedProbe.contains("__opt")).toBe(true)

        var budgetTripped = false
        try {
            val bigCode = (1..2500).joinToString("\n") { "let v$it = `item_${'$'}{x?.y ?? $it}`;" }
            NjsEs6Preprocessor.preprocess(bigCode) { true }
        } catch (_: NjsExecutionBudgetExceededException) {
            budgetTripped = true
        }
        expect(budgetTripped).toBe(true)

        val jsErrors = ArrayList<String>()
        val runtime = createWave13CssRuntime(jsErrors)
        try {
            val script = """
                class W13Base {
                    constructor(a, b) {
                        this.baseVal = a + (b || 0);
                    }
                    greet(x) { return "base:" + x; }
                    static sGreet() { return "sbase"; }
                }

                class W13Child extends W13Base {
                    static sField = 12;
                    static ['compStatic'] = 34;
                    static emptyStatic;
                    #priv = 9;
                    #privAdd(n) { return this.#priv + n; }
                    ;
                    constructor(x, y = 2) {
                        super(x, y);
                        // derived ctor comment
                        /* block comment inside derived ctor */
                        var lbl = `tpl_${'$'}{this.baseVal}\r\n\\`;
                        var innerArrow = (k) => { return k + 1; };
                        var exprArrow = k => k * 2;
                        class LocalSub extends W13Base {
                            constructor(z) {
                                super(z, 1);
                                if (z < 0) return;
                            }
                        }
                        var ls = new LocalSub(3);
                        this.summary = lbl + "|" + innerArrow(1) + "|" + exprArrow(3) + "|" + ls.baseVal + "|" + this.#privAdd(5);
                        if (x < 0) {
                            return;
                        }
                        if (x === 999)
                            return
                    }
                    get propVal() { return this._pv || 0; }
                    set propVal(v) { this._pv = v * 2; }
                    static get sProp() { return 77; }
                    static ['compMethod']() { return super.sGreet(); }
                    ['dynMethod'](k) { return super.greet(k); }
                    async asyncMethod(a = await Promise.resolve(3)) {
                        return await Promise.resolve(a + this.#priv);
                    }
                }

                var child13 = new W13Child(10, 5);
                child13.propVal = 6;
                var early13 = new W13Child(-1);

                // Default params + destructuring + rest + for..of destructuring
                function fnDefaults({ a = 1, b: [c, ...d] = [2, 3, 4] } = {}, [e, , ...f] = [10, 20, 30, 40]) {
                    return a + c + d.length + e + f.length;
                }
                var defSum = fnDefaults() + fnDefaults({ a: 5, b: [6, 7] }, [8, 9, 10]);

                let { x1: mappedX = 4, nested: { ny } = { ny: 5 }, ...restObj13 } = { nested: { ny: 9 }, extra: 11 },
                    [arrA, , ...arrRest] = [100, 200, 300, 400];

                var forOfSum = 0;
                for (const [k, v] of [["a", 2], ["b", 3]]) {
                    forOfSum += v;
                }
                for (let { p } of [{ p: 4 }, { p: 5 }]) {
                    forOfSum += p;
                }

                // Async CPS: empty init/step for loop, try/catch without var, empty return, if/else await, ternary await, comma await, nested non-await scopes & regex
                async function asyncCpsStress(flag) {
                    var count = 0;
                    for (; count < 2; ) {
                        count += await Promise.resolve(1);
                    }
                    try {
                        throw new Error("boom13");
                    } catch {
                        count += await Promise.resolve(2);
                    }
                    if (!flag) {
                        return;
                    }
                    var ifOut = 0;
                    if (flag) {
                        ifOut = await Promise.resolve(10);
                    } else {
                        ifOut = await Promise.resolve(20);
                    }
                    var tern = flag ? await Promise.resolve(5) : await Promise.resolve(6);
                    var c1 = 0, c2 = 0;
                    c1 = await Promise.resolve(1), c2 = await Promise.resolve(2);
                    // Nested sync class & async arrow/method inside async body
                    class InnerSync { val() { return 3; } }
                    var objMethods = {
                        async m1(z) { return await Promise.resolve(z + 1); },
                        async ['m2'](z) { return await Promise.resolve(z + 2); },
                        syncFn: (z) => z + 3
                    };
                    var m1v = await objMethods.m1(1);
                    var m2v = await objMethods.m2(1);
                    var argLen = arguments.length;
                    var rx = /abc/i;
                    var tplA = `ok:${'$'}{count + ifOut + tern + c1 + c2 + (new InnerSync()).val() + m1v + m2v + argLen}:${'$'}{rx.source}`;
                    return tplA;
                }

                // Optional chaining, delete, logical assignment, nullish coalescing, regex after block/if
                var laObj = { a: 0, b: 1, c: null, d: { e: 7, f: 8 }, arr: [11, 22], fn: function(x) { return this.a + x; } };
                laObj.a ||= 5;
                laObj.b &&= 9;
                laObj.c ??= 12;
                var optBracket = laObj?.['arr']?.[1];
                var optFnCall = laObj?.fn?.(4);
                var optNum = (1 + 2)?.toString();
                var optStr = "hi"?.toUpperCase();
                var optReg = /xyz/i?.source;
                var optTpl = `ab`?.length;
                var delBracket = delete laObj?.d?.['f'];
                var delCall = delete laObj?.fn?.(1);
                var nulChain = (null ?? undefined ?? (false ? 1 : 2));
                var regexAfterBlock = false;
                if (true) /pat/.test("pat") && (regexAfterBlock = true);
                { /pat2/.test("pat2"); }
                var divVal = (10 + 2) / 3;

                window.__w13Done = false;
                window.__w13Out = "";
                Promise.all([asyncCpsStress(true), asyncCpsStress(false), child13.asyncMethod()]).then(function(arr) {
                    window.__w13Out = [
                        arr[0],
                        String(arr[1]),
                        arr[2],
                        child13.propVal,
                        W13Child.sField,
                        W13Child.compStatic,
                        String(W13Child.emptyStatic),
                        W13Child.sProp,
                        W13Child.compMethod(),
                        child13.dynMethod("ok"),
                        early13.baseVal,
                        defSum,
                        mappedX + ny + restObj13.extra + arrA + arrRest.length,
                        forOfSum,
                        laObj.a, laObj.b, laObj.c,
                        optBracket, optFnCall, optNum, optStr, optReg, optTpl,
                        delBracket, delCall, String(laObj.d.f),
                        nulChain, regexAfterBlock, divVal
                    ].join("|");
                    window.__w13Done = true;
                });
            """.trimIndent()

            runtime.loadHtml("<!DOCTYPE html><html><body><script>$script</script></body></html>", "https://w13-es6.test/index.html")
            pumpWave13Es6(runtime, "window.__w13Done === true")

            val (_, done) = runtime.evaluateJavaScript("window.__w13Done")
            expect(done).toEqual("true")
            val (_, out) = runtime.evaluateJavaScript("window.__w13Out")
            val parts = (out ?: "").split("|")
            expect(parts[0]).toEqual("ok:31:abc")
            expect(parts[1]).toEqual("undefined")
            expect(parts[2]).toEqual("12")
            expect(parts[3]).toEqual("12")
            expect(parts[4]).toEqual("12")
            expect(parts[5]).toEqual("34")
            expect(parts[6]).toEqual("undefined")
            expect(parts[7]).toEqual("77")
            expect(parts[8]).toEqual("sbase")
            expect(parts[9]).toEqual("base:ok")
            expect(parts[10]).toEqual("1")
            // defSum: (1+2+2+10+2=17) + (5+6+1+8+1=21) = 38
            expect(parts[11]).toEqual("38")
            // 4 + 9 + 11 + 100 + 2 = 126
            expect(parts[12]).toEqual("126")
            // forOfSum = 2 + 3 + 4 + 5 = 14
            expect(parts[13]).toEqual("14")
            expect(parts[14]).toEqual("5")
            expect(parts[15]).toEqual("9")
            expect(parts[16]).toEqual("12")
            expect(parts[17]).toEqual("22")
            expect(parts[18]).toEqual("9")
            expect(parts[19]).toEqual("3")
            expect(parts[20]).toEqual("HI")
            expect(parts[21]).toEqual("xyz")
            expect(parts[22]).toEqual("2")
            expect(parts[23]).toEqual("true")
            expect(parts[24]).toEqual("true")
            expect(parts[25]).toEqual("undefined")
            expect(parts[26]).toEqual("2")
            expect(parts[27]).toEqual("true")
            expect(parts[28]).toEqual("4")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers WebCssStylesheetCompiler @import, nested @layer, @supports, nested selectors, gradients, oklab/oklch/color-mix, logical props, and functional pseudos", timeoutMs = 25_000L) {
        val importCss = """
            .imported-rule { color: rgb(10, 20, 30); }
        """.trimIndent()
        val css = """
            @import url("sub/imported.css") screen;
            @layer { .anon-layer { opacity: 50%; } }
            @layer outer {
                @layer inner {
                    .nested-layer { visibility: hidden; }
                }
            }
            @supports (display: flex) and (not (unknown-prop: 1)) {
                .sup-ok { display: inline-flex; }
            }
            @supports (--custom-ok: 1) or selector(div > span) {
                .sup-or { opacity: calc(0.2 + 0.3); }
            }
            @supports (bogus-prop: 1) {
                .sup-no { opacity: 0.1; }
            }
            @supports selector(:unknown-pseudo-xyz) {
                .sup-bad-sel { opacity: 0.2; }
            }
            .parent-nest {
                color: rgb(1, 2, 3);
                & > .child-nest { color: rgb(4, 5, 6); }
                div& { opacity: 0.9; }
                .desc-nest { opacity: 0.8; }
            }
            .colors-and-grads {
                color: oklab(50% 25% -25% / 50%);
                background-color: oklch(none 50% 0.5turn / 80%);
                border-top-color: hsl(180grad 50% 50% / 50%);
                outline-color: color-mix(in srgb, red 30%, blue 40%);
                fill: color-mix(in srgb-linear, white 25%, black);
                stroke: color-mix(in oklab, red, blue 60%);
                caret-color: color-mix(in oklch increasing hue, red, blue);
                accent-color: color-mix(in hsl decreasing hue, #ff0000, #00ff00);
                background-image: linear-gradient(0.25turn, red 0%, blue 100%), radial-gradient(50px 30px at left 20% bottom 10px, red, blue);
                mask: url("mask.png"), linear-gradient(to right, black, white), none;
            }
            .logical-and-shorthands {
                inset: 1px 2px 3px 4px;
                inset-inline: 5px 6px;
                inset-block: 7px 8px;
                inset-block-start: 9px;
                inset-block-end: 10px;
                margin-inline: 1px 2px;
                margin-inline-start: 3px;
                margin-inline-end: 4px;
                margin-block: 5px 6px;
                margin-block-start: 7px;
                margin-block-end: 8px;
                padding-inline: 1px 2px;
                padding-inline-start: 3px;
                padding-inline-end: 4px;
                padding-block: 5px 6px;
                padding-block-start: 7px;
                padding-block-end: 8px;
                border-inline-start: 1px solid red;
                border-inline-end: 2px dashed blue;
                border-block-start: 3px dotted green;
                border-block-end: 4px double black;
                border-inline: 1px solid white;
                border-block: 2px solid gray;
                border-width: 1px 2px 3px 4px;
                border-style: solid dashed dotted double;
                border-color: red green blue black;
                border-top: 1px solid red;
                border-right: 2px dashed green;
                border-bottom: 3px dotted blue;
                border-left: 4px double black;
                border-radius: 4px 8px / 2px 6px;
                outline: 2px solid orange;
                outline-offset: 3px;
                inline-size: 120px;
                block-size: 80px;
                place-items: center stretch;
                place-self: start end;
                place-content: space-between center;
                list-style: disc inside url("bullet.png");
                flex: 1 2 50px;
                overflow: hidden auto;
                gap: 4px 8px;
                font: 350 14px/1.4 'Arial', sans-serif;
                font-style: italic;
                letter-spacing: 1px;
                text-align: justify;
                text-decoration: underline;
                text-transform: uppercase;
                white-space: pre-wrap;
                flex-wrap: wrap;
                justify-content: space-evenly;
                align-items: baseline;
                align-self: stretch;
                object-fit: cover;
                border-collapse: collapse;
                filter: blur(2px);
                backdrop-filter: blur(3px);
                transition-property: opacity, transform;
                transition-duration: 100ms, 200ms;
                transition-timing-function: ease-in, cubic-bezier(0.1, 0.2, 0.3, 0.4);
                transition-delay: 10ms, 20ms;
                animation-name: animA, animB;
                animation-duration: 1s, 2s;
                animation-timing-function: ease, linear;
                animation-delay: 0s, 50ms;
                animation-iteration-count: infinite, 2;
                animation-direction: alternate, reverse;
                animation-fill-mode: forwards, both;
                animation-play-state: running, paused;
            }
            .pseudo-all:is(div, #myId, .myCls, [data-x='1']):where(:not(.bad)):nth-last-child(2n+1 of .item):nth-of-type(odd):nth-last-of-type(even) {
                content: "pre" attr(data-tag) "post" / "alt-desc";
            }
            @keyframes animA {
                from { opacity: 0; }
                50% { opacity: 0.5; }
                to { opacity: 1; }
            }
        """.trimIndent()

        val compiled = WebCssStylesheetCompiler.compileStyleSheet(
            cssText = css,
            baseUrl = "https://w13-css.test/base.css",
            importResolver = { rawSpec, base ->
                if (rawSpec == "sub/imported.css" && base == "https://w13-css.test/base.css") {
                    WebCompiledImportRef(rawSpec, "https://w13-css.test/sub/imported.css", "abc") to importCss
                } else null
            }
        )
        expect(compiled.imports.size).toEqual(1)
        expect(compiled.layerOrder.contains("outer.inner")).toBe(true)
        expect(compiled.rules.any { it.selectors.any { s -> s.rawSelectorText.contains(".sup-ok") } }).toBe(true)
        expect(compiled.rules.none { it.selectors.any { s -> s.rawSelectorText.contains(".sup-no") } }).toBe(true)
        expect(compiled.rules.none { it.selectors.any { s -> s.rawSelectorText.contains(".sup-bad-sel") } }).toBe(true)
        expect(compiled.keyframes.size).toEqual(1)

        // Direct helpers: parseCssColor edge inputs, content parser, selector list
        expect(WebCssStylesheetCompiler.parseCssColor("color-mix(in bogus, red, blue)") == null).toBe(true)
        expect(WebCssStylesheetCompiler.parseCssColor("rgb(50%, 25%, 0% / 50%)") != null).toBe(true)
        expect(WebCssStylesheetCompiler.parseCssColor("oklch(0.5 0.1 180deg)") != null).toBe(true)
        val (contentNoAttr, strippedNoAttr) = WebCssStylesheetCompiler.parseCssContentExpression("\"a\" attr(data-v) / \"alt\"")
        expect(contentNoAttr == null).toBe(true)
        expect(strippedNoAttr.contains("alt")).toBe(false)
        val (contentVal, stripped) = WebCssStylesheetCompiler.parseCssContentExpression("\"a\" attr(data-v) / \"alt\"") { attr ->
            if (attr == "data-v") "V" else ""
        }
        expect(contentVal != null).toBe(true)
        expect(stripped.contains("alt")).toBe(false)
        expect(WebCssStylesheetCompiler.parseCssContentExpression("none").first != null).toBe(true)
        expect(WebCssStylesheetCompiler.parseCssContentExpression("normal").first != null).toBe(true)
        expect(WebCssStylesheetCompiler.compileSelectorList(":is(div, span)[data-a=\"x\"]").size).toEqual(1)
    }

    it("covers WebCssCascadeResolver @container, shadow :host/::slotted, SVG attrs, inheritance, range/read-write pseudos, and computed styles", timeoutMs = 25_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave13CssRuntime(jsErrors, prefersDark = true)
        try {
            val html = """
                <!DOCTYPE html>
                <html>
                <head>
                    <meta name="color-scheme" content="light dark">
                    <style>
                        @property --w13-noinh { syntax: "<length>"; inherits: false; initial-value: 12px; }
                        .host-box {
                            width: 300px;
                            height: 200px;
                            color: rgb(20, 30, 40);
                            background-color: rgb(200, 210, 220);
                            container-type: size;
                            container-name: panel;
                            border-radius: 4px;
                            --dyn: 10px;
                        }
                        @container panel (min-width: 200px) and (min-height: 150px) {
                            .c-target {
                                color: currentColor;
                                border-top-right-radius: 12px;
                                border-bottom-left-radius: 16px;
                                transition: opacity 0.2s cubic-bezier(0.2, 0.4, 0.6, 0.8) 0.1s;
                                animation: w13Anim 1s ease-in-out 0s 3 reverse forwards paused;
                                transform: translate(5px, 10px) scale(2, 3) rotate(45deg);
                                box-shadow: inset 1px 2px 3px 4px rgb(10, 20, 30);
                                text-shadow: 1px 2px 3px rgb(40, 50, 60);
                                text-overflow: ellipsis;
                                opacity: calc(0.5 + 0.25);
                                z-index: calc(2 + 3);
                            }
                        }
                        .inh-child {
                            background: inherit;
                            border-top: inherit;
                            color: inherit;
                            --w13-noinh: inherit;
                        }
                        input:in-range { outline-color: rgb(0, 128, 0); }
                        input:out-of-range { outline-color: rgb(255, 0, 0); }
                        .ce-box:read-write { caret-color: rgb(1, 2, 3); }
                        .ce-false:read-only { caret-color: rgb(4, 5, 6); }
                        @keyframes w13Anim {
                            from { width: 10px; opacity: 0; color: rgb(0, 0, 0); }
                            to { width: 50px; opacity: 1; color: rgb(100, 100, 100); }
                        }
                    </style>
                </head>
                <body>
                    <div id="hb" class="host-box" style="border-top: 2px solid rgb(5, 6, 7);">
                        <div id="ct" class="c-target">CT</div>
                        <div id="ic" class="inh-child" style="outline-color: fieldtext; accent-color: buttontext; caret-color: highlight;">IC</div>
                    </div>
                    <svg id="svg1" width="40" height="40"><rect id="r1" x="0" y="0" width="20" height="20" fill="#112233" stroke="#445566" opacity="0.5"/></svg>
                    <input id="numIn" type="number" min="1" max="10" value="5">
                    <input id="numOut" type="number" min="1" max="10" value="99">
                    <input id="dateOut" type="date" min="2025-01-01" max="2025-12-31" value="2024-01-01">
                    <div id="ceRw" class="ce-box" contenteditable="true">edit</div>
                    <div id="ceRo" class="ce-false" contenteditable="false">ro</div>
                    <div id="sh"></div>
                    <script>
                        var sh = document.getElementById("sh");
                        var sr = sh.attachShadow({ mode: "open" });
                        sr.innerHTML = '<style>:host(.active) { opacity: 0.7; } ::slotted(.sl-item) { color: rgb(9, 8, 7); }</style><slot></slot>';
                        sh.className = "active";
                        var sp = document.createElement("span");
                        sp.className = "sl-item";
                        sh.appendChild(sp);
                    </script>
                </body>
                </html>
            """.trimIndent()

            runtime.loadHtml(html, "https://w13-cascade.test/index.html")
            val doc = runtime.engine.document
            val resolver = runtime.engine.cssResolver

            val ct = doc.getElementById("ct")!!
            val ctMap = resolver.resolveComputedMap(ct, 800, 600)
            expect(ctMap["color"]).toEqual("rgb(20, 30, 40)")
            expect(ctMap["text-overflow"]).toEqual("ellipsis")
            expect(ctMap["opacity"]).toEqual("0.75")
            expect(ctMap["z-index"]).toEqual("5")
            expect(ctMap["transition-property"]).toEqual("opacity")
            expect(ctMap["animation-name"]).toEqual("w13Anim")
            expect(ctMap["animation-direction"]).toEqual("reverse")
            expect(ctMap["animation-play-state"]).toEqual("paused")
            expect(ctMap["transform"]?.contains("translate(") == true).toBe(true)
            expect(ctMap["box-shadow"]?.contains("inset") == true).toBe(true)
            expect(ctMap["text-shadow"] != null).toBe(true)

            val ic = doc.getElementById("ic")!!
            val icMap = resolver.resolveComputedMap(ic, 800, 600)
            expect(icMap["background-color"]).toEqual("rgb(200, 210, 220)")
            expect(icMap["outline-color"]).toEqual("rgb(255, 255, 255)")
            expect(icMap["caret-color"]).toEqual("rgb(51, 144, 255)")

            val r1 = doc.getElementById("r1")!!
            val r1Map = resolver.resolveComputedMap(r1, 800, 600)
            expect(r1Map["opacity"]).toEqual("0.5")

            val numInMap = resolver.resolveComputedMap(doc.getElementById("numIn")!!, 800, 600)
            val numOutMap = resolver.resolveComputedMap(doc.getElementById("numOut")!!, 800, 600)
            val dateOutMap = resolver.resolveComputedMap(doc.getElementById("dateOut")!!, 800, 600)
            expect(numInMap["outline-color"]).toEqual("rgb(0, 128, 0)")
            expect(numOutMap["outline-color"]).toEqual("rgb(255, 0, 0)")
            expect(dateOutMap["outline-color"]).toEqual("rgb(255, 0, 0)")

            val ceRwMap = resolver.resolveComputedMap(doc.getElementById("ceRw")!!, 800, 600)
            val ceRoMap = resolver.resolveComputedMap(doc.getElementById("ceRo")!!, 800, 600)
            expect(ceRwMap["caret-color"]).toEqual("rgb(1, 2, 3)")
            expect(ceRoMap["caret-color"]).toEqual("rgb(4, 5, 6)")

            // Projection cache eviction (>512 distinct stylesheets)
            for (i in 0 until 520) {
                val styleEl = doc.createElement("style")
                styleEl.textContent = ".evict-$i { z-index: $i; }"
                doc.head?.appendChild(styleEl)
                resolver.rebuildFromDocument(doc, 800, 600)
                doc.head?.removeChild(styleEl)
            }
            expect(resolver.resolveComputedMap(ct, 800, 600)["color"]).toEqual("rgb(20, 30, 40)")

            // Keyframe sampling at boundaries & midpoints
            expect(resolver.sampleKeyframeDeclarations("missingAnim", 0.5f).isEmpty()).toBe(true)
            val mid = resolver.sampleKeyframeDeclarations("w13Anim", 0.5f)
            expect(mid["width"]).toEqual("30px")
            expect(mid["opacity"]).toEqual("0.5")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }
}
