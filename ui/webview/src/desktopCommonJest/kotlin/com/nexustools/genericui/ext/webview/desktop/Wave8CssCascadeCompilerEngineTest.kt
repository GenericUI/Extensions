package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebMathMlLayoutBridge
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave8CssRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    consoleMsgs: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_SHADOW_DOM to true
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
val wave8CssCascadeCompilerEngineSuite: JestSuiteNode = jestSuite("Wave8CssCascadeCompilerEngineTest") {

    it("covers WebCssCascadeResolver extended pseudos (:in-range/:out-of-range/:read-write/:read-only + combinators + :has/:nth/:is/:where/:not), formatCalcExpression, shadow interactive scope, @import, @layer !important, and animation shorthand serialization", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave8CssRuntime(jsErrors)
        try {
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                when {
                    reqUrl.endsWith("/imported.css") -> WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "text/css",
                        bytes = """
                            @layer base, override;
                            @layer base {
                                .lay { color: rgb(1, 2, 3) !important; }
                            }
                            @layer override {
                                .lay { color: rgb(4, 5, 6) !important; }
                            }
                            .imp-box { border-left-width: 7px; }
                        """.trimIndent().encodeToByteArray()
                    )
                    reqUrl.endsWith("/missing.css") -> WebResourceResult(reqUrl, 404, "Not Found", "text/plain")
                    else -> WebResourceResult(reqUrl, 404, "Not Found", "text/plain")
                }
            }

            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                    <style>
                        @import url("/imported.css");
                        @import url("/missing.css");

                        /* Extended pseudos + combinators (> ' ' + ~) + :is/:where/:not/:nth-child(of)/:has */
                        .wrap > .mid .tgt:read-only { padding-top: 11px; }
                        .sib1:read-write + .sib2:read-only { padding-right: 13px; }
                        .sib1:read-write ~ .sib3:read-only { padding-bottom: 15px; }
                        .list > .li:nth-child(1 of .pick:read-only) { padding-left: 17px; }
                        .list > .li:nth-last-of-type(1):read-only { margin-top: 9px; }
                        .box:is(.a:read-write, .b):where(.w:read-write):not(.skip:out-of-range) { margin-bottom: 19px; }
                        .has-child:has(> input:in-range):read-only { border-top-width: 3px; }
                        .has-adj:has(+ input:out-of-range):read-only { border-right-width: 4px; }
                        .has-gen:has(~ input:in-range):read-only { border-bottom-width: 5px; }
                        .has-desc:has(input:out-of-range):read-only { outline-width: 6px; }

                        /* Compiler pseudo-classes, nesting, align/object-fit/font-weight keywords, escapes */
                        .nest-parent {
                            div& { margin-left: 8px; }
                        }
                        #cb:checked { margin-right: 6px; }
                        #cb2:indeterminate { margin-right: 7px; }
                        #btn:focus-visible { outline-width: 2px; }
                        .flex-a { display: flex; align-items: flex-start; }
                        .flex-b { display: flex; align-items: flex-end; }
                        .flex-c { display: flex; align-items: stretch; }
                        .flex-d { display: flex; align-items: bogus-val; }
                        .self-a { align-self: auto; }
                        .self-b { align-self: center; }
                        .self-c { align-self: baseline; }
                        .self-d { align-self: invalid-self; }
                        .fit-a { object-fit: contain; }
                        .fit-b { object-fit: fill; }
                        .fit-c { object-fit: none; }
                        .fit-d { object-fit: bogus-fit; }
                        .fw-bold { font-weight: bold; }
                        .fw-bolder { font-weight: bolder; }
                        .fw-lighter { font-weight: lighter; }

                        /* Unresolved calc() inside transform translate() triggers formatCalcExpression */
                        .calc-tr {
                            transform: translate(calc(10px + 20% - min(5px, 2%) * 2 / 1), calc(max(4px, 1%) + clamp(1px, 2vw, 10px)));
                        }

                        /* Animation shorthand triggers animation-* serialization when longhands aren't explicitly set */
                        @keyframes w8spin { from { opacity: 0; } to { opacity: 1; } }
                        .anim-el {
                            animation: w8spin 2s ease-in 0.5s 3 alternate both paused;
                        }

                        /* Linear gradient with px/rem/em/0 stop positions + CSS escape in selector/content */
                        .grad-el {
                            background-image: linear-gradient(90deg, red 0, blue 10px, green 1rem, yellow 50%);
                        }
                        .esc\31::after { content: "hi\41 "; }
                    </style>
                </head>
                <body>
                    <div id="lay" class="lay imp-box">layer</div>
                    <div class="wrap">
                        <div class="mid">
                            <div id="tgt" class="tgt">ro</div>
                            <input id="sib1" class="sib1" type="text" value="rw">
                            <span id="sib2" class="sib2">ro2</span>
                            <span id="sib3" class="sib3">ro3</span>
                        </div>
                    </div>
                    <div class="list">
                        <div class="li">skip</div>
                        <div id="pick1" class="li pick">p1</div>
                        <div id="pick2" class="li pick">p2</div>
                    </div>
                    <div id="extBox" class="box a w" contenteditable="true">extBox</div>
                    <div>
                        <div id="hc" class="has-child"><input type="number" min="1" max="10" value="5"></div>
                        <div id="ha" class="has-adj">ha</div><input type="number" min="1" max="10" value="99">
                        <div id="hg" class="has-gen">hg</div><span>x</span><input type="number" min="1" max="10" value="5">
                        <div id="hd" class="has-desc"><span><input type="number" min="1" max="10" value="99"></span></div>
                    </div>
                    <div id="nestDiv" class="nest-parent">nest</div>
                    <input id="cb" type="checkbox" checked>
                    <input id="cb2" type="checkbox">
                    <button id="btn">btn</button>
                    <div id="calcEl" class="calc-tr" style="width:200px;height:100px;">c</div>
                    <div id="animEl" class="anim-el">anim</div>
                    <div id="gradEl" class="grad-el fw-bold">g</div>
                    <div id="escEl" class="esc1">e</div>
                    <div id="hostWrap">
                        <template shadowrootmode="open">
                            <style>
                                :host:hover { color: red; }
                                :host(.active):focus { color: blue; }
                                .sh-inner:hover { background-color: yellow; }
                            </style>
                            <div class="sh-inner">shadow</div>
                        </template>
                    </div>
                </body>
                </html>
                """.trimIndent(),
                "https://w8-css.test/index.html"
            )

            val (_, res) = runtime.evaluateJavaScript(
                """
                (function() {
                    document.getElementById('cb2').indeterminate = true;
                    var lay = getComputedStyle(document.getElementById('lay'));
                    var tgt = getComputedStyle(document.getElementById('tgt'));
                    var s2 = getComputedStyle(document.getElementById('sib2'));
                    var s3 = getComputedStyle(document.getElementById('sib3'));
                    var p1 = getComputedStyle(document.getElementById('pick1'));
                    var p2 = getComputedStyle(document.getElementById('pick2'));
                    var eb = getComputedStyle(document.getElementById('extBox'));
                    var hc = getComputedStyle(document.getElementById('hc'));
                    var ha = getComputedStyle(document.getElementById('ha'));
                    var hg = getComputedStyle(document.getElementById('hg'));
                    var hd = getComputedStyle(document.getElementById('hd'));
                    var nd = getComputedStyle(document.getElementById('nestDiv'));
                    var calcTr = getComputedStyle(document.getElementById('calcEl')).transform;
                    var animCs = getComputedStyle(document.getElementById('animEl'));
                    var fw = getComputedStyle(document.getElementById('gradEl')).fontWeight;
                    return [
                        lay.color,
                        lay.borderLeftWidth,
                        tgt.paddingTop,
                        s2.paddingRight,
                        s3.paddingBottom,
                        p1.paddingLeft,
                        p2.marginTop,
                        eb.marginBottom,
                        hc.borderTopWidth,
                        ha.borderRightWidth,
                        hg.borderBottomWidth,
                        hd.outlineWidth,
                        nd.marginLeft,
                        calcTr.indexOf('calc(') >= 0,
                        animCs.animationName,
                        animCs.animationDuration,
                        animCs.animationIterationCount,
                        animCs.animationDirection,
                        animCs.animationFillMode,
                        animCs.animationPlayState,
                        fw
                    ].join('|');
                })()
                """.trimIndent()
            )
            expect(jsErrors).toEqual(emptyList<String>())
            expect(res).toEqual("rgb(1, 2, 3)|7px|11px|13px|15px|17px|9px|19px|3px|4px|5px|6px|8px|true|w8spin|2s|3|alternate|both|paused|700")
        } finally {
            runtime.dispose()
        }
    }

    it("covers WebAlienDocumentEngine inline text fragments, attr() pseudo content, pre whitespace, object-fit/position, picture reload, image/mask decode failures, and WebMathMlLayoutBridge msub/msubsup/msqrt/mroot/empty-mrow/measureElementRect", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val diagMsgs = ArrayList<String>()
        val runtime = createWave8CssRuntime(jsErrors, diagMsgs)
        try {
            val valid1x1Png = byteArrayOf(
                0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
                0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
                0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, 0xC4.toByte(), 0x89.toByte(),
                0x00, 0x00, 0x00, 0x0A, 0x49, 0x44, 0x41, 0x54,
                0x78, 0x9C.toByte(), 0x63, 0x00, 0x01, 0x00, 0x00, 0x05, 0x00, 0x01,
                0x0D, 0x0A, 0x2D, 0xB4.toByte(),
                0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44,
                0xAE.toByte(), 0x42, 0x60, 0x82.toByte()
            )
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                when {
                    reqUrl.endsWith("/px.png") -> WebResourceResult(reqUrl, 200, "OK", "image/png", bytes = valid1x1Png)
                    reqUrl.endsWith("/bad-mask.png") -> throw RuntimeException("mask-fetch-fail")
                    reqUrl.endsWith("/boom-img.png") -> throw RuntimeException("img-fetch-fail")
                    else -> WebResourceResult(reqUrl, 404, "Not Found", "text/plain")
                }
            }

            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                    <style>
                        .pseudo-attr::before { content: attr(data-tag); }
                        .pseudo-mix::after { content: "pre-" attr(data-tag); }
                        .pre-box { white-space: pre; width: 300px; }
                        .wrap-inline { width: 80px; font-size: 14px; }
                        .dc { display: contents; color: rgb(10, 20, 30); }
                        .img-contain { width: 40px; height: 20px; object-fit: contain; object-position: center right; }
                        .img-scale { width: 40px; height: 20px; object-fit: scale-down; object-position: bottom left; }
                        .masked { width: 30px; height: 30px; mask-image: url("/bad-mask.png"); }
                        .pill { width: 40px; height: 20px; border-radius: 30px; }
                    </style>
                </head>
                <body>
                    <div id="pa" class="pseudo-attr" data-tag="TAG1">body</div>
                    <div id="pm" class="pseudo-mix" data-tag="TAG2">body</div>
                    <div class="pre-box">short1
short2</div>
                    <div class="wrap-inline"><span class="dc">alpha beta gamma delta epsilon</span></div>
                    <img id="imgC" class="img-contain" src="/px.png">
                    <img id="imgS" class="img-scale" src="/px.png">
                    <img id="imgBoom" src="/boom-img.png" style="width:10px;height:10px;">
                    <picture><source srcset="/px.png" media="(min-width: 100px)"><img src="/px.png" style="width:10px;height:10px;"></picture>
                    <div class="masked">m</div>
                    <div class="pill">p</div>
                    <math id="mrootEl" style="font-size:18px;">
                        <msub><mi id="msubBase">x</mi><mn>1</mn></msub>
                        <msubsup><mi>y</mi><mn>2</mn><mn>3</mn></msubsup>
                        <msqrt><mi>a</mi></msqrt>
                        <mroot><mrow><mi id="mrootChild">b</mi></mrow><mn>3</mn></mroot>
                        <mrow></mrow>
                        <mfrac></mfrac>
                        <mtext>t</mtext>
                    </math>
                </body>
                </html>
                """.trimIndent(),
                "https://w8-eng.test/index.html"
            )

            // Render & resize viewport to trigger picture reload and paint paths
            runtime.renderDirtyTiles()
            runtime.resizeViewport(500, 400)
            runtime.renderDirtyTiles()

            val (_, rectOut) = runtime.evaluateJavaScript(
                """
                (function() {
                    var mr = document.getElementById('mrootEl').getBoundingClientRect();
                    var mc = document.getElementById('mrootChild').getBoundingClientRect();
                    var mb = document.getElementById('msubBase').getBoundingClientRect();
                    return [
                        mr.width > 0 && mr.height > 0,
                        mc.width > 0 && mc.height > 0,
                        mb.width > 0 && mb.height > 0
                    ].join('|');
                })()
                """.trimIndent()
            )
            expect(jsErrors).toEqual(emptyList<String>())
            expect(rectOut).toEqual("true|true|true")
            val mathRootEl = runtime.engine.document.getElementById("mrootEl")!!
            val mrootChildEl = runtime.engine.document.getElementById("mrootChild")!!
            val paEl = runtime.engine.document.getElementById("pa")!!
            expect(WebMathMlLayoutBridge.isSelfRenderedMathRoot(mathRootEl)).toBe(true)
            expect(WebMathMlLayoutBridge.computeChildRect(mrootChildEl, runtime.engine) != null).toBe(true)
            expect(WebMathMlLayoutBridge.computeChildRect(paEl, runtime.engine) == null).toBe(true)
            // Also hit computeChildRect when ATTACHMENT_BOX_MAP_KEY is null on an unlaid-out math node
            mathRootEl.removePluginAttachment("genericui.mathml.boxmap")
            mathRootEl.alienNode = null
            expect(WebMathMlLayoutBridge.computeChildRect(mrootChildEl, runtime.engine) != null).toBe(true)
        } finally {
            runtime.dispose()
        }
    }
}
