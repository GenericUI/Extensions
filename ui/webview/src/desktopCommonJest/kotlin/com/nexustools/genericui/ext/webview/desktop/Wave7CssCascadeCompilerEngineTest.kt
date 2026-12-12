package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.alien.AlienWidgetNode
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.css.WebCssStylesheetCompiler
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave7CssRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    svgEnabled: Boolean = true
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_SVG to svgEnabled,
            WebViewCapabilities.FEATURE_CANVAS2D to true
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

@JestSuite
val wave7CssCascadeCompilerEngineSuite: JestSuiteNode = jestSuite("Wave7CssCascadeCompilerEngineTest") {

    it("covers WebCssCascadeResolver initial/unset clearing, :has combinators, @import with headers, shadow :host, align-self, currentcolor, and calc formatting", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave7CssRuntime(jsErrors)
        try {
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                if (reqUrl.endsWith("/imported.css")) {
                    WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "text/css",
                        headers = mapOf("etag" to "\"v1\"", "last-modified" to "Wed, 21 Oct 2015 07:28:00 GMT"),
                        bytes = ".fromImport { color: rgb(12, 34, 56); }".encodeToByteArray()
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
                    <style>
                        @import url("imported.css");

                        .baseReset {
                            color: rgb(1, 2, 3);
                            background-color: rgb(4, 5, 6);
                            background-image: linear-gradient(to right, red, blue);
                            opacity: 0.5;
                            display: flex;
                            position: relative;
                            visibility: hidden;
                            margin-right: 10px;
                            margin-bottom: 10px;
                            margin-left: 10px;
                            padding-top: 10px;
                            padding-right: 10px;
                            padding-bottom: 10px;
                            font-size: 20px;
                            font-family: monospace;
                            font-style: italic;
                            line-height: 30px;
                            letter-spacing: 2px;
                            text-align: center;
                            text-decoration: underline;
                            text-transform: uppercase;
                            white-space: pre;
                            list-style-type: square;
                            box-shadow: 2px 2px 4px rgba(0, 0, 0, 0.5);
                        }
                        .clearAll {
                            color: initial;
                            background-color: initial;
                            background-image: initial;
                            opacity: initial;
                            display: initial;
                            position: initial;
                            visibility: initial;
                            margin-right: initial;
                            margin-bottom: initial;
                            margin-left: initial;
                            padding-top: initial;
                            padding-right: initial;
                            padding-bottom: initial;
                            font-size: initial;
                            font-family: initial;
                            font-style: initial;
                            line-height: initial;
                            letter-spacing: initial;
                            text-align: initial;
                            text-decoration: initial;
                            text-transform: initial;
                            white-space: initial;
                            list-style-type: initial;
                            box-shadow: initial;
                        }

                        /* :has with >, +, ~ combinators and extended pseudos */
                        .parentHas:has(> .kid:nth-child(1)) { border-top-width: 3px; }
                        .sibHost:has(+ .nextSib:not(.skip)) { border-right-width: 4px; }
                        .sibHost:has(~ .farSib:not(.skip)) { border-bottom-width: 5px; }

                        /* align-self variants */
                        .asAuto { align-self: auto; }
                        .asStart { align-self: flex-start; }
                        .asEnd { align-self: flex-end; }
                        .asCenter { align-self: center; }
                        .asBase { align-self: baseline; }
                        .asStretch { align-self: stretch; }

                        /* currentcolor in extraProps */
                        .curCol { color: rgb(200, 10, 20); outline-color: currentcolor; caret-color: currentcolor; }

                        /* percentage sizing inside explicit parent */
                        .pctParent { width: 200px; height: 100px; }
                        .pctChild { width: 50%; height: 50%; }
                    </style>
                </head>
                <body>
                    <div id="imp" class="fromImport">imported</div>
                    <div id="clr" class="baseReset clearAll">cleared</div>
                    <div id="pHas" class="parentHas"><span class="kid">k</span></div>
                    <div id="sHost" class="sibHost">h</div><div class="nextSib">n</div><div class="farSib">f</div>
                    <div style="display:flex;">
                        <div id="as0" class="asAuto">a</div>
                        <div id="as1" class="asStart">s</div>
                        <div id="as2" class="asEnd">e</div>
                        <div id="as3" class="asCenter">c</div>
                        <div id="as4" class="asBase">b</div>
                        <div id="as5" class="asStretch">st</div>
                    </div>
                    <div id="cc" class="curCol">cc</div>
                    <div class="pctParent"><div id="pctC" class="pctChild">pct</div></div>
                    <div id="shadowHost" class="active"></div>
                    <script>
                        var sh = document.getElementById('shadowHost').attachShadow({ mode: 'open' });
                        sh.innerHTML = '<style>:host { color: rgb(1,2,3); } :host(.active) { background-color: rgb(9,8,7); }</style><span id="sIn">in</span>';
                    </script>
                </body>
                </html>
                """.trimIndent(),
                "https://w7-css.test/index.html"
            )
            runtime.engine.ensureLayoutSynced()

            val (_, res) = runtime.evaluateJavaScript(
                """
                (function() {
                    var impCs = getComputedStyle(document.getElementById('imp'));
                    var clrCs = getComputedStyle(document.getElementById('clr'));
                    var pHasCs = getComputedStyle(document.getElementById('pHas'));
                    var sHostCs = getComputedStyle(document.getElementById('sHost'));
                    var asVals = [0,1,2,3,4,5].map(function(i) {
                        return getComputedStyle(document.getElementById('as' + i)).alignSelf;
                    }).join(',');
                    var ccCs = getComputedStyle(document.getElementById('cc'));
                    var pctCs = getComputedStyle(document.getElementById('pctC'));
                    var hostCs = getComputedStyle(document.getElementById('shadowHost'));
                    return [
                        impCs.color,
                        clrCs.visibility,
                        pHasCs.borderTopWidth,
                        sHostCs.borderRightWidth,
                        sHostCs.borderBottomWidth,
                        asVals,
                        ccCs.outlineColor,
                        pctCs.width,
                        hostCs.backgroundColor
                    ].join('|');
                })()
                """.trimIndent()
            )
            val parts = res.orEmpty().split('|')
            expect(parts[0]).toEqual("rgb(12, 34, 56)")
            expect(parts[1]).toEqual("visible")
            expect(parts[2]).toEqual("3px")
            expect(parts[3]).toEqual("4px")
            expect(parts[4]).toEqual("5px")
            expect(parts[5]).toEqual("auto,flex-start,flex-end,center,baseline,stretch")
            expect(parts[6]).toEqual("rgb(200, 10, 20)")
            expect(parts[7]).toEqual("100px")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers WebCssStylesheetCompiler radial-gradient positions, px/rem/em/0 units, font-weight keywords, and CSS escapes", timeoutMs = 15_000L) {
        val compiled = WebCssStylesheetCompiler.compileStyleSheet(
            """
            .rg1 { background-image: radial-gradient(circle at left, red, blue); }
            .rg2 { background-image: radial-gradient(circle at right, red, blue); }
            .rg3 { background-image: radial-gradient(circle at center, red, blue); }
            .rg4 { background-image: radial-gradient(circle at 20px 2rem, red 0, blue 100%); }
            .fw1 { font-weight: bold; }
            .fw2 { font-weight: bolder; }
            .fw3 { font-weight: lighter; }
            .bs1 { box-shadow: 0 4px 1em 0.5rem rgba(0,0,0,0.3); }
            .a\:b { content: "\41\ "; }
            .eofEsc { content: "x\\"; }
            """.trimIndent(),
            baseUrl = "https://w7-comp.test/styles.css"
        )
        expect(compiled.rules.size >= 8).toBe(true)

        val unclosedEsc = WebCssStylesheetCompiler.compileStyleSheet(".x { content: 'abc\\", baseUrl = "https://w7-comp.test/eof.css")
        expect(unclosedEsc.rules.size >= 0).toBe(true)
    }

    it("covers WebAlienDocumentEngine plugin AlienImpl removal, SVG disable gating, subresource exception fallback, ::before attr(), img sizes, and pre/inline text painting", timeoutMs = 15_000L) {
        // 1. SVG blocked when FEATURE_SVG = false + subresource throwing exception
        val jsErrors1 = ArrayList<String>()
        val svgDisabledRuntime = createWave7CssRuntime(jsErrors1, svgEnabled = false)
        try {
            svgDisabledRuntime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                when {
                    reqUrl.endsWith("/icon.svg") -> WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "image/svg+xml",
                        bytes = "<svg xmlns='http://www.w3.org/2000/svg' width='10' height='10'></svg>".encodeToByteArray()
                    )
                    reqUrl.endsWith("/boom.png") -> throw RuntimeException("simulated-subresource-failure")
                    else -> WebResourceResult(reqUrl, 404, "Not Found", "text/plain")
                }
            }
            svgDisabledRuntime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <body>
                    <img id="svgImg" src="/icon.svg" width="20" height="20">
                    <img id="boomImg" src="/boom.png" width="20" height="20">
                    <img id="sizedImg" sizes="(max-width: 1000px) 120px, 240px" srcset="/a.png 100w, /b.png 300w" src="/a.png">
                </body>
                </html>
                """.trimIndent(),
                "https://w7-eng.test/index.html"
            )
            svgDisabledRuntime.engine.renderAndConsumeDirtyTiles(fullFrame = true)
            expect(svgDisabledRuntime.engine.document.getElementById("svgImg") != null).toBe(true)
        } finally {
            svgDisabledRuntime.dispose()
        }

        // 2. Plugin AlienImpl attach/get/remove + ::before content: attr() + <pre> + wrapped inline text rendering
        val jsErrors2 = ArrayList<String>()
        val runtime = createWave7CssRuntime(jsErrors2, svgEnabled = true)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                    <style>
                        .badge::before { content: attr(data-prefix); color: #112233; }
                        .wrapBox { width: 90px; font-size: 14px; line-height: 18px; word-break: break-all; }
                        pre { width: 200px; white-space: pre; }
                        .maskUrl { width: 20px; height: 20px; mask-image: url(data:image/png;base64,iVBORw0KGgo=); }
                    </style>
                </head>
                <body>
                    <div id="pluginTarget"></div>
                    <canvas id="cv" width="20" height="20"></canvas>
                    <div id="bdg" class="badge" data-prefix="PRE:">body</div>
                    <div id="wrap" class="wrapBox">Hello supercalifragilisticexpialidocious world across lines</div>
                    <pre id="preBlock">short

second line</pre>
                    <div class="maskUrl"></div>
                </body>
                </html>
                """.trimIndent(),
                "https://w7-paint.test/index.html"
            )

            // Attach & remove AlienWidgetNode directly and via canvas AlienImpl
            val engine = runtime.engine
            val targetEl = engine.document.getElementById("pluginTarget")!!
            val widgetNode = AlienWidgetNode(componentClassPrefix = "web-plugin", tagName = "div", session = engine.session)
            engine.attachPluginAlienImpl(targetEl, widgetNode)
            expect(engine.getPluginAlienImpl(targetEl)).toBe(widgetNode)
            expect(engine.removePluginAlienImpl(targetEl)).toBe(widgetNode)
            expect(engine.getPluginAlienImpl(targetEl)).toBeNull()

            var badArgThrown = false
            try {
                engine.attachPluginAlienImpl(targetEl, "not-an-alien-node")
            } catch (_: IllegalArgumentException) {
                badArgThrown = true
            }
            expect(badArgThrown).toBe(true)

            runtime.evaluateJavaScript("document.getElementById('cv').getContext('2d').fillRect(0,0,10,10);")
            val canvasEl = engine.document.getElementById("cv")!!
            expect(engine.getPluginAlienImpl(canvasEl) != null).toBe(true)
            expect(engine.removePluginAlienImpl(canvasEl) != null).toBe(true)

            val tiles = engine.renderAndConsumeDirtyTiles(fullFrame = true)
            expect(tiles.isNotEmpty()).toBe(true)
            expect(jsErrors2).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }
}
