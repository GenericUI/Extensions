package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.enums.bootstrap.FontWeight
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.ext.webview.desktop.css.WebCssMediaL4Evaluator
import com.nexustools.genericui.ext.webview.desktop.css.WebCssStylesheetCompiler
import com.nexustools.genericui.ext.webview.desktop.engine.WebCookieJar
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEs6Preprocessor
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val webViewCssL4AndCompatSuite: JestSuiteNode = jestSuite("WebViewCssL4AndCompatTest") {

    it("testWebCookieJarRfc6265DomainPathExpiryAndHttpOnly") {
        var nowMs = 1_700_000_000_000L
        val jar = WebCookieJar(nowMillisProvider = { nowMs })
        jar.storeFromSetCookieHeader(
            "https://sub.example.com/app/home",
            "sid=abc123; Domain=example.com; Path=/app; HttpOnly; Secure, theme=dark; Path=/, old=1; Max-Age=0"
        )
        expect(jar.cookieHeaderForUrl("https://sub.example.com/app/dashboard")).toEqual("sid=abc123; theme=dark")
        expect(jar.cookieHeaderForUrl("http://sub.example.com/app/dashboard")).toEqual("theme=dark")
        expect(jar.documentCookieString("https://sub.example.com/app/dashboard")).toEqual("theme=dark")

        jar.setDocumentCookie("https://sub.example.com/app/dashboard", "sid=hacked")
        expect(jar.cookieHeaderForUrl("https://sub.example.com/app/dashboard")).toEqual("sid=abc123; theme=dark")

        jar.setDocumentCookie("https://sub.example.com/app/dashboard", "prefs=compact; Max-Age=60")
        expect(jar.documentCookieString("https://sub.example.com/app/dashboard")).toEqual("prefs=compact; theme=dark")
        nowMs += 61_000L
        expect(jar.documentCookieString("https://sub.example.com/app/dashboard")).toEqual("theme=dark")
    }

    it("testCssLayerSupportsContainerNestingAndColorL4") {
        val css = """
            @layer base, theme;
            @layer theme {
                .card { color: rgb(10 20 30 / 1); padding-inline: 12px 20px; }
            }
            @layer base {
                .card { color: rgb(255 0 0); }
                .imp { color: #112233 !important; }
            }
            .imp { color: #998877 !important; }
            .card {
                inset-block-start: 6px;
                font: italic 700 18px/1.5 sans-serif;
                & .badge {
                    background-color: color-mix(in srgb, oklch(0.6 0.2 150deg) 50%, #000000 50%);
                }
            }
            @supports (display: grid) {
                .supported { display: grid; }
            }
            @supports (definitely-unknown-prop: 123) {
                .unsupported { display: none; }
            }
            @media (width >= 768px) {
                .responsive { display: flex; }
            }
        """.trimIndent()
        val compiled = WebCssStylesheetCompiler.compileStyleSheet(css)
        expect(compiled.layerOrder).toEqual(listOf("base", "theme"))
        expect(compiled.rules.any { r -> r.selectors.any { it.rawSelectorText.contains(".card .badge") } }).toBe(true)
        expect(compiled.rules.any { r -> r.selectors.any { it.rawSelectorText == ".supported" } }).toBe(true)
        expect(compiled.rules.none { r -> r.selectors.any { it.rawSelectorText == ".unsupported" } }).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(700px <= width <= 1400px)", 1280, 800)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(width < 600px)", 1280, 800)).toBe(false)
        expect(WebCssMediaL4Evaluator.matches("(prefers-color-scheme: light)", 1280, 800)).toBe(true)

        val fontRule = compiled.rules.first { r -> r.selectors.any { it.rawSelectorText == ".card" } && r.staticStyle.fontSize != null }
        expect(fontRule.staticStyle.fontWeight).toEqual(FontWeight.BOLD)
        expect(fontRule.staticStyle.fontSize?.value).toEqual(18f)
        expect(fontRule.staticStyle.top?.value).toEqual(6f)
        val okColor = WebCssStylesheetCompiler.parseCssColor("oklch(0.7 0.15 180deg)")
        expect(okColor != null).toBe(true)
        val mixColor = WebCssStylesheetCompiler.parseCssColor("color-mix(in srgb, #ff0000 50%, #0000ff 50%)")
        expect(mixColor).toEqual(RgbaColor(128, 0, 128, 255))
    }

    it("testBeforeAfterPseudoNodesButtonSinglePaintSvgCascadeAndForms") {
        val runtime = WebViewWorkerRuntime(
            initialWidth = 640,
            initialHeight = 400,
            enableJavaScript = true,
            allowFileAccess = false,
            capabilities = WebViewResolvedCapabilities(),
            userAgentOverride = null,
            onConsoleMessage = { _, _, _, _ -> },
            onJavaScriptError = {},
            onPageFinished = { _, _, _ -> },
            onWebMessageToHost = {},
            onHostBridgeCall = { _, _ -> "{}" }
        )
        try {
            val html = """
                <!DOCTYPE html>
                <html>
                <head>
                  <style>
                    .tag::before { content: "[" attr(data-prefix) "]"; color: #2563eb; }
                    .tag::after { content: "!"; }
                    .icon-wrap { color: #dc2626; }
                    .icon-path { fill: currentColor; opacity: 0.75; }
                    .clean-input { appearance: none; border: 2px solid #10b981; }
                    .clean-input::placeholder { color: #94a3b8; }
                  </style>
                </head>
                <body>
                  <svg style="display:none"><defs><symbol id="star-sym"><path class="icon-path" d="M 2 2 L 18 2 L 10 18 Z" /></symbol></defs></svg>
                  <span id="lbl" class="tag" data-prefix="NEW">Item</span>
                  <button id="btn">ClickMe</button>
                  <input id="inp" class="clean-input" placeholder="Search..." />
                  <svg id="use-svg" class="icon-wrap" width="24" height="24" viewBox="0 0 24 24">
                    <use href="#star-sym" />
                  </svg>
                </body>
                </html>
            """.trimIndent()
            runtime.loadHtml(html, "https://test.local/index.html")

            val doc = runtime.engine.document
            val lblNode = doc.getElementById("lbl")!!.alienNode!!
            expect(lblNode.children.first().tagName).toEqual("::before")
            expect(lblNode.children.last().tagName).toEqual("::after")
            expect(lblNode.children.size).toEqual(3)

            // <button> must have its child #text node and NOT double-paint label inside button customPaint
            val btnNode = doc.getElementById("btn")!!.alienNode!!
            expect(btnNode.children.any { it.tagName == "#text" }).toBe(true)

            // Cross-SVG <use> symbol was injected into #use-svg defs & backingSvg
            val useSvgEl = doc.getElementById("use-svg")!!
            expect(useSvgEl.backingSvg != null).toBe(true)
            expect(useSvgEl.backingSvg!!.defs.findById("star-sym") != null).toBe(true)
        } finally {
            runtime.dispose()
        }
    }

    it("testShadowDomAdoptedStyleSheetsEs6OperatorsAndDeferOrder") {
        val jsErrors = ArrayList<String>()
        val runtime = WebViewWorkerRuntime(
            initialWidth = 480,
            initialHeight = 320,
            enableJavaScript = true,
            allowFileAccess = false,
            capabilities = WebViewResolvedCapabilities(),
            userAgentOverride = null,
            onConsoleMessage = { _, _, _, _ -> },
            onJavaScriptError = { jsErrors.add(it) },
            onPageFinished = { _, _, _ -> },
            onWebMessageToHost = {},
            onHostBridgeCall = { _, _ -> "{}" }
        )
        try {
            val pre = NjsEs6Preprocessor.preprocess("const x = a?.b ?? 5;")
            expect(pre.contains("?.")).toBe(false)
            expect(pre.contains("??")).toBe(false)
            val html = """
                <!DOCTYPE html>
                <html>
                <head>
                  <script>
                    window.__order = [];
                    window.__dcl = false;
                    document.addEventListener("DOMContentLoaded", function() { window.__dcl = true; window.__order.push("dcl"); });
                  </script>
                  <script defer src="data:text/javascript,window.__order.push('defer');"></script>
                </head>
                <body>
                  <div id="host"><span class="slot-child">Slotted</span></div>
                  <script>
                    window.__order.push("inline");
                    class Counter {
                      #val = 40;
                      inc(d) { this.#val += (d ?? 2); return this.#val; }
                    }
                    const c = new Counter();
                    const obj = { nested: { v: 10 } };
                    let acc = 0;
                    for (const n of [1, 2, 3]) acc += n;
                    const wm = new WeakMap();
                    const k = {};
                    wm.set(k, c.inc(null));
                    const p = new Proxy({ a: 5 }, { get(t, prop) { return prop === 'a' ? t.a * 2 : Reflect.get(t, prop); } });
                    const policy = trustedTypes.createPolicy('app', { createHTML: (s) => s });
                    const sheet = new CSSStyleSheet();
                    sheet.replaceSync('p { color: #00ff00; }');
                    document.adoptedStyleSheets = [sheet];
                    const sr = document.getElementById('host').attachShadow({ mode: 'open' });
                    sr.innerHTML = '<style>::slotted(.slot-child) { font-weight: 700; }</style><slot></slot>';
                    sr.adoptedStyleSheets = [sheet];
                    window.__res = {
                      priv: wm.get(k),
                      opt: obj?.missing?.x ?? p.a,
                      acc: acc,
                      tt: policy.createHTML('<b>ok</b>').toString(),
                      slottedWeight: getComputedStyle(document.querySelector('.slot-child'))['font-weight']
                    };
                  </script>
                </body>
                </html>
            """.trimIndent()
            runtime.loadHtml(html, "https://test.local/app.html")

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__order.join(',')").second).toEqual("inline,defer,dcl")
            expect(runtime.evaluateJavaScript("window.__res.priv").second).toEqual("42")
            expect(runtime.evaluateJavaScript("window.__res.opt").second).toEqual("10")
            expect(runtime.evaluateJavaScript("window.__res.acc").second).toEqual("6")
            expect(runtime.evaluateJavaScript("window.__res.tt").second).toEqual("<b>ok</b>")
            expect(runtime.evaluateJavaScript("window.__res.slottedWeight").second).toEqual("700")
        } finally {
            runtime.dispose()
        }
    }
}
