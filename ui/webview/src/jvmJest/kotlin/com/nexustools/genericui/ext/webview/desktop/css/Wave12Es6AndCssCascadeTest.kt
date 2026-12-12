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

private fun createWave12CssRuntime(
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

private fun pumpWave12Es6(runtime: WebViewWorkerRuntime, checkExpr: String, maxRounds: Int = 50) {
    for (i in 0 until maxRounds) {
        runtime.stepPeriodicTick(16f)
        val (_, v) = runtime.evaluateJavaScript(checkExpr)
        if (v == "true") break
    }
}

@JestSuite
val wave12Es6AndCssCascadeSuite: JestSuiteNode = jestSuite("Wave12Es6AndCssCascadeTest") {

    it("covers WebCssStylesheetCompiler selectors, escapes, gradients, fonts, colors, var fallbacks, and keyframes", timeoutMs = 15_000L) {
        val css = """
            div {
                p-& { color: rgb(1, 2, 3); }
                color: light-dark(rgb(10, 20, 30), rgb(200, 210, 220));
            }
            .w12-esc[data-k='v\'a\\b'] > span + em ~ i {
                content: "line1\00000a line2\r\ncont\r\nnext\110000 ";
                border-style: solid bogus;
                border-color: red notacolor;
                border-width: thin medium thick 2px;
                inset-inline-start: 4px;
                inset-inline-end: 8px;
                line-height: normal;
                display: inline-flex;
                text-align: left;
                text-transform: none;
                text-overflow: bogus;
                flex-direction: bogus;
                flex-wrap: nowrap;
                justify-content: flex-start;
                align-items: flex-start;
                align-self: auto;
                object-fit: contain;
                font: bold 14px /1.5 "Helvetica", sans-serif;
                font-weight: bolder;
                animation: ;
                background: none;
            }
            .w12-b {
                display: inline-grid;
                justify-content: flex-end;
                align-items: stretch;
                object-fit: fill;
                font-weight: lighter;
                background-image: radial-gradient(circle at left 10px top 20px, #112233 0, #445566 2rem, #778899 0.8);
            }
            .w12-c {
                justify-content: space-around;
                object-fit: none;
                font-weight: 900;
                background-image: repeating-linear-gradient(in oklch longer hue to right, rgb(50%, 25%, 0%) calc(10px + 10%), hsl(260deg 50% 50% / 0.5), hsl(320deg 60% 40% / 0.8));
                background-position: right center;
                color: oklab(0.5 0.1 -0.1 / 0.75);
                border-color: color-mix(in bogus, red, blue);
                outline-color: oklab(bad 0.1 0.1);
                fill: oklab(0.5 0.1 bad);
                stroke: hsl(120deg bad 50%);
                caret-color: hsl(120deg 50% bad);
            }
            .w12-d {
                background: bogus-token;
                background-image: conic-gradient(from 45deg at center, red, blue);
                --empty: ;
                --ref: var(--empty, fallbackVal);
                color: var(--ref);
                opacity: var(--unclosed;
            }
            input:read-write, input:read-only, li:first-child, li:last-child, li:only-child,
            li:nth-child(n+1 of .item), li:nth-child(-n+3) {
                opacity: 0.9;
            }
            :bad(unclosed { color: red; }
            .bad-decl { : missing-name; empty-val: ; only-imp: !important; }
            @keyframes w12Anim {
                0 { --kf-custom: 1; opacity: 0; line-height: 1; width: 10px; }
                0.5 { opacity: var(--kf-op, 0.5); }
                1 { opacity: 1; line-height: 2; width: 110px; transform: translateX(10px); }
            }
        """.trimIndent()

        val compiled = WebCssStylesheetCompiler.compileStyleSheet(
            cssText = css,
            baseUrl = "https://w12-css.test/main.css"
        )
        expect(compiled.rules.isNotEmpty()).toBe(true)
        expect(compiled.keyframes.size).toBe(1)
        expect(WebCssStylesheetCompiler.requiresDynamicThemeEvaluation("light-dark(black, white)")).toBe(true)
        expect(WebCssStylesheetCompiler.requiresDynamicThemeEvaluation("rgb(1,2,3)")).toBe(false)

        val decodedCrLf = WebCssStylesheetCompiler.decodeCssStringEscapes("a\\\r\nb\\\rc\\0 \\110000 \\41\r\nd")
        expect(decodedCrLf.contains('\uFFFD')).toBe(true)
        expect(decodedCrLf.contains('A')).toBe(true)

        // Malformed CSS selector list checks
        expect(WebCssStylesheetCompiler.compileSelectorList("div >").isEmpty()).toBe(true)
        val invalidNth = WebCssStylesheetCompiler.compileSelectorList(":nth-child(badn+1)")
        expect(invalidNth.isNotEmpty() && invalidNth.all { sel -> sel.compounds.any { (it.pseudoMask and WebCompiledCompound.PSEUDO_UNKNOWN_NEVER) != 0L } }).toBe(true)
        expect(WebCssStylesheetCompiler.compileSelectorList("div[data-x='a\\\'b']").isNotEmpty()).toBe(true)
    }

    it("covers WebCssCascadeResolver @import abort/404, Shadow DOM, @container, @layer !important, dark anchors, calc/min/max/clamp, and keyframe sampling", timeoutMs = 25_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave12CssRuntime(jsErrors, prefersDark = true)
        try {
            var abortFlag = false
            runtime.engine.resourceLoader.isAbortedProvider = { abortFlag }
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                when {
                    reqUrl.endsWith("/ok-import.css") -> WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "text/css",
                        headers = mapOf("etag" to "\"e1\""),
                        bytes = ".imported-ok { color: rgb(20, 40, 60); }".encodeToByteArray()
                    )
                    else -> WebResourceResult(reqUrl, 404, "Not Found", "text/css")
                }
            }

            val html = """
                <!DOCTYPE html>
                <html>
                <head>
                    <meta name="color-scheme" content="light dark">
                    <style>
                        @import url("/ok-import.css");
                        @import url("/missing-import.css");
                        @font-face { font-family: "W12Font"; src: url("/w12.woff2"); }
                        @property --w12-prop { syntax: "<number>"; inherits: true; initial-value: 1; }
                        @layer base, theme;
                        @layer base {
                            .imp-tie { color: rgb(1, 1, 1) !important; outline-color: currentColor !important; border-radius: 4px !important; }
                        }
                        @layer theme {
                            .imp-tie { color: rgb(2, 2, 2) !important; }
                            .imp-tie { color: rgb(3, 3, 3) !important; }
                        }
                        .box-parent {
                            width: 200px;
                            height: 100px;
                            color: rgb(11, 22, 33);
                            outline-color: rgb(55, 66, 77);
                            --scheme: only dark;
                            --extra-inh: 7px;
                            container-type: inline-size;
                            container-name: card;
                        }
                        .box-child {
                            width: calc(50% + 10px);
                            height: min(50%, 60px);
                            min-width: max(10px, 20px);
                            max-width: clamp(50px, 80%, 150px);
                            opacity: calc(0.2 + 0.3);
                            color-scheme: var(--scheme);
                            background-color: light-dark(rgb(240, 240, 240), rgb(30, 40, 50)) !important;
                            border-top: 1px light-dark(white, black) solid;
                            outline-color: marktext;
                            caret-color: graytext;
                            text-decoration-color: light-dark(red);
                            display: inline-flex;
                            justify-content: space-around;
                            align-items: flex-end;
                            object-fit: scale-down;
                            text-transform: none;
                            transition: opacity 0.2s ease-in 0.1s;
                            animation: w12Kf 1s linear 0s infinite alternate both running;
                        }
                        @container card (min-width: 100px) {
                            .c-item { color: rgb(77, 88, 99); }
                        }
                        @container missing-name (min-width: 10px) {
                            .c-item { opacity: 0.1; }
                        }
                        .has-host:has(> .c-item) {
                            z-index: 9;
                        }
                        .text-start { text-align: start; }
                        .text-end { text-align: end; }
                        @keyframes w12Kf {
                            from { opacity: 0; line-height: 1; width: 20px; }
                            to { opacity: 1; line-height: 2; width: 120px; color: rgb(90, 90, 90); }
                        }
                    </style>
                </head>
                <body>
                    <a id="darkLink" href="https://example.com">Link</a>
                    <div id="p" class="box-parent">
                        <div id="inhEl" style="outline-color: inherit;">Inh</div>
                        <div id="ldUnclosed" style="accent-color: light-dark(red, blue;">L</div>
                        <div id="c" class="box-child imp-tie has-host" style="outline-color: inherit; color-scheme: dark; background-image: linear-gradient(to right, red, blue);">
                            <span id="ci" class="c-item text-start">A</span>
                            <span id="ce" class="text-end">B</span>
                        </div>
                    </div>
                    <div id="shadowHost"></div>
                    <textarea id="ta" readonly>ro</textarea>
                    <textarea id="taRw">rw</textarea>
                    <script>
                        var sh = document.getElementById("shadowHost");
                        var sr = sh.attachShadow({ mode: "open" });
                        sr.innerHTML = '<style>:host(:hover) { opacity: 0.8; } :host { display: block; } .s-btn:hover { color: rgb(1, 2, 3); } ::slotted(span:hover) { opacity: 0.7; }</style><span class="s-btn">S</span><slot></slot>';
                        var sl = document.createElement("span");
                        sl.textContent = "slotted";
                        sh.appendChild(sl);
                    </script>
                </body>
                </html>
            """.trimIndent()

            runtime.loadHtml(html, "https://w12-cascade.test/index.html")
            val resolver = runtime.engine.cssResolver
            expect(resolver.getRegisteredFontFaces().size).toBe(1)
            expect(resolver.getRegisteredCustomProperties().containsKey("--w12-prop")).toBe(true)

            val doc = runtime.engine.document
            val linkEl = doc.getElementById("darkLink")!!
            val childEl = doc.getElementById("c")!!
            val cItemEl = doc.getElementById("ci")!!
            val linkComputed = resolver.resolveComputedMap(linkEl, 800, 600)
            expect(linkComputed["color"]).toEqual("rgb(138, 180, 248)")

            val childComputed = resolver.resolveComputedMap(childEl, 800, 600)
            expect(childComputed["justify-content"]).toEqual("space-around")
            expect(childComputed["align-items"]).toEqual("flex-end")
            expect(childComputed["object-fit"]).toEqual("scale-down")
            expect(childComputed["text-transform"]).toEqual("none")
            expect(childComputed["transition-property"]).toEqual("opacity")
            expect(childComputed["animation-name"]).toEqual("w12Kf")
            expect(childComputed["background-color"]).toEqual("rgb(30, 40, 50)")
            expect(childComputed["outline-color"]).toEqual("rgb(1, 1, 1)")
            val inhEl = doc.getElementById("inhEl")!!
            val inhComputed = resolver.resolveComputedMap(inhEl, 800, 600)
            expect(inhComputed["outline-color"]).toEqual("rgb(55, 66, 77)")
            resolver.resolveComputedMap(doc.getElementById("ldUnclosed")!!, 800, 600)

            val ciComputed = resolver.resolveComputedMap(cItemEl, 800, 600)
            expect(ciComputed["color"]).toEqual("rgb(77, 88, 99)")

            // Keyframe sampling mid-way (line-height resolved relative to 16px + px width + missing key)
            val sampled = resolver.sampleKeyframeDeclarations("w12Kf", 0.5f)
            expect(sampled["line-height"]).toEqual("24px")
            expect(sampled["width"]).toEqual("70px")
            expect(sampled["color"]).toEqual("rgb(90, 90, 90)")

            // Abort flag true path during rebuild
            abortFlag = true
            resolver.rebuildFromDocument(doc, 800, 600)
            abortFlag = false

            // Shadow DOM + >512 projection cache eviction coverage
            val hostEl = doc.getElementById("shadowHost")!!
            val sRoot = hostEl.shadowRoot!!
            val sSpan = sRoot.childNodes.filterIsInstance<WebDomElement>().first { it.lowerTagName == "span" }
            val sComputed = resolver.resolveComputedMap(sSpan, 800, 600)
            expect(sComputed["display"] != null).toBe(true)

            expect(jsErrors.isEmpty()).toBe(true)
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsEs6Preprocessor derived ctor nested classes, async loops/try/switch/labels, optional chaining, and private identifiers", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave12CssRuntime(jsErrors)
        try {
            val script = """
                class W12Base {
                    constructor(v) { this.v = v; }
                }
                class W12Derived extends W12Base {
                    #secret = 7;
                    #readSecret() { return this.#secret; }
                    constructor(v) {
                        super(v);
                        class W12Local extends W12Base {
                            constructor(x) { super(x + 1); }
                        }
                        var loc = new W12Local(4);
                        var t = `a\tb\r\\${'$'}{loc.v}`;
                        this.info = t + ":" + this.#readSecret();
                    }
                }
                var d12 = new W12Derived(3);

                async function w12ComplexAsync(items, obj) {
                    var total = 0;
                    lblOuter: {
                        total += 1;
                    }
                    for (var i = 0; i < 2; i++) {
                        total += await Promise.resolve(i + 1);
                    }
                    var w = 0;
                    while (w < 1) {
                        w++;
                        total += await Promise.resolve(1);
                    }
                    do {
                        total += 1;
                    } while (false);
                    switch (total) {
                        case 6:
                            total += 4;
                            break;
                        default:
                            break;
                    }
                    try {
                        for (var x of items) {
                            total += await Promise.resolve(x);
                        }
                        throw new Error("w12");
                    } catch (err) {
                        total += await Promise.resolve(1);
                    } finally {
                        total += 1;
                    }
                    var { a, b = 5, ...restObj } = obj;
                    var [f0, ...restArr] = items;
                    var a1, a2;
                    a1 = await Promise.resolve(2), a2 = await Promise.resolve(3);

                    // Nested scopes & classes inside async using arguments + template + comments
                    class AsyncInner extends W12Base {
                        constructor(z) { super(z); }
                    }
                    var ai = new AsyncInner(arguments.length);
                    var helper = {
                        async m(p) { return await Promise.resolve(p + 1); },
                        async ['comp'](p) { return await Promise.resolve(p + 2); }
                    };
                    var fn1 = async (p) => await Promise.resolve(p);
                    var fn2 = async p => { return await Promise.resolve(p + 1); };
                    var h1 = await helper.m(1);
                    var h2 = await helper.comp(1);
                    var f1 = await fn1(2);
                    var f2 = await fn2(2);
                    var tpl = `sum:${'$'}{total + a + b + f0 + a1 + a2 + ai.v + h1 + h2 + f1 + f2}:${'$'}{restObj.z}:${'$'}{restArr.length}`;
                    return tpl;
                }

                // Optional chaining, nullish coalescing, delete, comments, regex & ternary
                var holder = {
                    sub: { val: 42, rem: 99, fn: function(k) { return k * 2; } },
                    arr: [10, 20]
                };
                var opt1 = holder /*gap*/ ?.sub /*gap2*/ ?.val;
                var opt2 = holder?.['sub'] /*gap*/ ?.fn(3);
                var delOk = delete holder?.sub?.rem;
                var nCnt = 1;
                var optInc = (nCnt++)?.toString();
                var nul1 = (null ?? holder?.missing ?? /abc/i.source);
                var nul2 = (undefined ?? (true ? "yes" : "no")) && "ok";
                var nul3 = (null ?? `tpl\r\n`);
                if (holder) holder?.sub?.fn(1);

                window.__w12AsyncOut = "";
                w12ComplexAsync([3, 4], { a: 1, z: 9 }).then(function(res) {
                    window.__w12AsyncOut = res;
                });
            """.trimIndent()

            // Also directly exercise NjsEs6Preprocessor edge cases (comments, unclosed/multiline)
            val pre1 = NjsEs6Preprocessor.preprocess("var x = a /* c */ ?.b; var y = null ?? /* c */ 'ok';")
            expect(pre1.contains("null")).toBe(true)

            runtime.loadHtml("<!DOCTYPE html><html><body><script>$script</script></body></html>", "https://w12-es6.test/index.html")
            pumpWave12Es6(runtime, "window.__w12AsyncOut.length > 0")

            val (_, dInfo) = runtime.evaluateJavaScript("d12.info")
            val (_, asyncOut) = runtime.evaluateJavaScript("window.__w12AsyncOut")
            val (_, optRes) = runtime.evaluateJavaScript("[opt1, opt2, delOk, optInc, nul1, nul2, nul3.indexOf('tpl') >= 0].join('|')")

            expect(dInfo).toEqual("a\tb\r\\5:7")
            // total=6+4+3+4+1+1=19, a=1, b=5, f0=3, a1=2, a2=3, ai.v=2, h1=2, h2=3, f1=2, f2=3 -> 45
            expect(asyncOut).toEqual("sum:45:9:1")
            expect(optRes).toEqual("42|6|true|1|abc|ok|true")
            expect(jsErrors.isEmpty()).toBe(true)
        } finally {
            runtime.dispose()
        }
    }
}
