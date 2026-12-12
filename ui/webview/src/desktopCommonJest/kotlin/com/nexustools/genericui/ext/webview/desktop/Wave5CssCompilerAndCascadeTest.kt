package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.css.WebCssStylesheetCompiler
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave5CssRuntime(jsErrors: MutableList<String> = ArrayList()): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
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
val wave5CssCompilerAndCascadeSuite: JestSuiteNode = jestSuite("Wave5CssCompilerAndCascadeTest") {

    it("covers WebCssStylesheetCompiler content escapes, gradients, rgb percentages, nested media branches, and calc tokens", timeoutMs = 15_000L) {
        val compiler = WebCssStylesheetCompiler
        val compiled = compiler.compileStyleSheet(
            """
            /* leading comment */
            @media screen, print {
                @media (min-width: 100px), (hover: hover) {
                    .card {
                        color: rgb(50% 25% 100% / 50%);
                        background-color: rgb(none 120 200 / none);
                        background-image: radial-gradient(circle at right 10% bottom 20%, rgb(10, 20, 30) 10px, rgba(0,0,0,0) 2rem),
                                          radial-gradient(closest-side at top, red 1em, blue 50%);
                        font: italic 700 14px/1.5 "Inter", sans-serif;
                        align-items: baseline;
                        align-self: stretch;
                        object-fit: scale-down;
                    }
                    .card::before {
                        content: "\41\20\1F600" attr(data-tag, fallback) counter(item) / "alt";
                    }
                    .card::after {
                        content: "line1\
line2\000042";
                    }
                }
            }
            """.trimIndent(),
            baseUrl = "https://css5.test/main.css"
        )
        expect(compiled.rules.isNotEmpty()).toBe(true)

        val decoded = compiler.decodeCssStringEscapes("""\41\000042 \1F600\n\\""")
        expect(decoded.contains("AB")).toBe(true)
        val parsedContent = compiler.parseCssContentExpression(""" "hi" attr(data-x) / "alt" """) { a -> "[$a]" }
        expect(parsedContent.first != null).toBe(true)
    }

    it("covers WebCssCascadeResolver @import hash validation, light-dark, system colors, :has/:nth-of-type/range/read-write, and shadow :host()", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave5CssRuntime(jsErrors)
        try {
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                if (reqUrl == "https://css5-cascade.test/inc.css") {
                    WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "text/css",
                        bytes = ".imported { color: CanvasText; background-color: Field; }".encodeToByteArray()
                    )
                } else {
                    WebResourceResult(reqUrl, 404, "Not Found", "text/plain")
                }
            }

            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                    <meta name="color-scheme" content="light dark">
                    <style>
                        @import "inc.css";
                        :root { --accent: light-dark(rgb(10, 20, 30), rgb(200, 210, 220)); }
                        .themed {
                            color-scheme: dark only;
                            color: var(--accent) !important;
                            background-color: ButtonFace;
                            border-color: Highlight;
                            width: calc(min(100px, 80px) + 10px);
                            height: clamp(20px, 50%, 90px);
                        }
                        .sys {
                            color: LinkText;
                            background-color: Mark;
                            border-top-color: GrayText;
                            outline-color: ActiveText;
                        }
                        ul > li:nth-child(2n of .pick) { font-weight: bold; }
                        ul > li:nth-last-of-type(1) { font-style: italic; }
                        .parent:has(> .child) { padding-left: 12px; }
                        .parent:has(+ .adj) { padding-right: 14px; }
                        .parent:has(~ .sib) { margin-bottom: 8px; }
                        input:in-range { border-left-width: 4px; }
                        input:out-of-range { border-right-width: 5px; }
                        input:read-write { opacity: 0.9; }
                        input:read-only { opacity: 0.5; }
                    </style>
                </head>
                <body>
                    <div id="imp" class="imported">imp</div>
                    <div id="thm" class="themed" style="color: currentColor !important;">thm</div>
                    <div id="sys" class="sys">sys</div>
                    <ul>
                        <li class="pick">1</li>
                        <li>skip</li>
                        <li class="pick" id="pick2">2</li>
                    </ul>
                    <div class="parent" id="par"><span class="child">c</span></div>
                    <div class="adj"></div>
                    <div class="sib"></div>
                    <input id="numIn" type="number" min="1" max="10" value="5">
                    <input id="numOut" type="number" min="1" max="10" value="99" readonly>
                    <input id="dateIn" type="date" min="2020-01-01" max="2030-01-01" value="2025-05-05">
                    <div id="shHost"></div>
                    <script>
                        var sh = document.getElementById('shHost').attachShadow({ mode: 'open' });
                        sh.innerHTML = '<style>:host(.active) { margin-top: 9px; } :host { padding-top: 3px; } .in { color: VisitedText; }</style><span class="in">sh</span>';
                        document.getElementById('shHost').className = 'active';
                    </script>
                </body>
                </html>
                """.trimIndent(),
                "https://css5-cascade.test/index.html"
            )

            runtime.engine.prefersDarkColorScheme = true
            runtime.engine.ensureLayoutSynced()
            val resolver = runtime.engine.cssResolver
            expect(resolver.isDocumentDarkColorScheme(runtime.engine.document)).toBe(true)

            val (_, computedOut) = runtime.evaluateJavaScript(
                """
                (function() {
                    var thm = getComputedStyle(document.getElementById('thm'));
                    var par = getComputedStyle(document.getElementById('par'));
                    var numIn = getComputedStyle(document.getElementById('numIn'));
                    var numOut = getComputedStyle(document.getElementById('numOut'));
                    var pick2 = getComputedStyle(document.getElementById('pick2'));
                    return [
                        thm.width,
                        par.paddingLeft,
                        par.paddingRight,
                        par.marginBottom,
                        numIn.borderLeftWidth,
                        numOut.borderRightWidth,
                        pick2.fontStyle
                    ].join('|');
                })()
                """.trimIndent()
            )
            expect(computedOut).toEqual("90px|12px|14px|8px|4px|5px|italic")

            val parEl = runtime.engine.document.getElementById("par")!!
            val resolvedPar = resolver.resolveElementStyle(parEl, 800, 600)
            val resolvedVal = resolver.resolveCssValue(
                prop = "width",
                rawValue = "calc(50% + 10px)",
                scopeVars = resolvedPar.resolvedCustomProperties,
                viewportWidth = 800,
                viewportHeight = 600,
                parentElement = runtime.engine.document.body
            )
            expect(resolvedVal.endsWith("px")).toBe(true)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }
}
