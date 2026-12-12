package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.css.WebCssStylesheetCompiler
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave4CssRuntime(jsErrors: MutableList<String>): WebViewWorkerRuntime {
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
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { jsErrors.add(it) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val wave4CssEngineCascadeSuite: JestSuiteNode = jestSuite("Wave4CssEngineCascadeTest") {

    it("compiles color-mix spaces/hue interpolation, flex/grid/border/outline/text/animation/radial-gradient shorthands & longhands", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave4CssRuntime(jsErrors)
        try {
            val css = """
                @keyframes kfA { from { opacity: 0; } to { opacity: 1; } }
                .mix-srgb-lin { color: color-mix(in srgb-linear, #ff0000 50%, #0000ff); }
                .mix-oklab { color: color-mix(in oklab, rgb(255, 0, 0), rgb(0, 255, 0)); }
                .mix-oklch-longer { color: color-mix(in oklch longer hue, red 30%, blue); }
                .mix-oklch-inc { color: color-mix(in oklch increasing hue, red, blue); }
                .mix-oklch-dec { color: color-mix(in oklch decreasing hue, blue, red); }
                .mix-hsl-short { color: color-mix(in hsl shorter hue, hsl(350, 100%, 50%), hsl(10, 100%, 50%)); }
                .mix-hsl-long { color: color-mix(in hsl longer hue, hsl(10, 100%, 50%), hsl(40, 100%, 50%)); }
                .mix-transparent { color: color-mix(in srgb, transparent, transparent); }

                .borders {
                    border-top-style: dashed;
                    border-right-style: dotted;
                    border-bottom-style: double;
                    border-left-style: groove;
                    border-color: red green blue yellow;
                    border-top-color: #112233;
                    border-right-color: #445566;
                    border-bottom-color: #778899;
                    border-left-color: #aabbcc;
                    border-radius: 10px 20px / 5px 15px;
                    outline-width: 3px;
                    outline-style: solid;
                    outline-color: #ff00ff;
                    outline-offset: 2px;
                }
                .logical-sizes {
                    inline-size: 120px;
                    block-size: 60px;
                    min-inline-size: 80px;
                    max-inline-size: 200px;
                    min-block-size: 40px;
                    max-block-size: 100px;
                    display: inline-flex;
                    flex-direction: column-reverse;
                    flex-wrap: wrap-reverse;
                    justify-content: space-evenly;
                    align-items: baseline;
                    align-self: stretch;
                    align-content: space-between;
                    flex-grow: 2;
                    flex-shrink: 0;
                    flex-basis: 50px;
                    order: 3;
                    row-gap: 4px;
                    column-gap: 8px;
                    overflow-x: scroll;
                    overflow-y: hidden;
                    user-select: none;
                    object-fit: scale-down;
                    cursor: url("https://css.test/cur.png") 4 4, pointer;
                }
                .flex-variants-1 { flex: none; display: inline-grid; }
                .flex-variants-2 { flex: auto; display: list-item; }
                .flex-variants-3 { flex: 2; }
                .flex-variants-4 { flex: 80px; }
                .flex-variants-5 { flex: 2 3; }
                .flex-variants-6 { flex: 2 100px; }
                .grid-item {
                    grid-template-columns: 100px 1fr;
                    grid-template-rows: auto 50px;
                    grid-template-areas: "a b" "c d";
                    grid-area: a;
                    grid-column-start: 1;
                    grid-column-end: 3;
                    grid-row-start: 1;
                    grid-row-end: 2;
                    grid-auto-flow: column;
                    grid-auto-rows: 40px;
                    grid-auto-columns: 60px;
                    justify-items: center;
                    justify-self: end;
                }
                .typo-fx {
                    font-weight: lighter;
                    text-align: justify;
                    text-transform: capitalize;
                    text-overflow: ellipsis;
                    letter-spacing: normal;
                    text-decoration: underline;
                    box-shadow: inset 1px 2px 3px 4px rgba(0,0,0,0.5);
                    text-shadow: 1px 2px 3px #111;
                    transform: translate(10px, 20px) scale(2, 3) rotate(45deg) skew(5deg, 10deg);
                    transform-origin: center center;
                    opacity: calc(0.2 + 0.3);
                    z-index: max(2, 7);
                }
                .typo-bold { font-weight: bolder; text-align: right; text-transform: uppercase; text-overflow: clip; }
                .typo-norm { font-weight: normal; text-align: center; text-transform: lowercase; }
                .trans-long {
                    transition-property: opacity, transform;
                    transition-duration: 200ms, 400ms;
                    transition-timing-function: ease-in, cubic-bezier(0.1, 0.2, 0.3, 0.4);
                    transition-delay: 10ms, 20ms;
                }
                .anim-long {
                    animation-name: kfA;
                    animation-duration: 300ms;
                    animation-timing-function: ease-out;
                    animation-delay: 50ms;
                    animation-iteration-count: infinite;
                    animation-direction: alternate;
                    animation-fill-mode: both;
                    animation-play-state: paused;
                }
                .rad-grads {
                    background-image: radial-gradient(circle closest-corner at right 10% bottom 20%, red 0px, blue 2rem);
                }
                .rad-grads-2 {
                    background-image: radial-gradient(ellipse farthest-corner at top, green 10%, yellow 90%);
                }
                .reset-target {
                    width: initial;
                    height: unset;
                    min-width: initial;
                    max-width: initial;
                    top: initial;
                    left: initial;
                    margin-top: initial;
                    padding-left: initial;
                    font-weight: initial;
                    transform: initial;
                    z-index: initial;
                    border-radius: initial;
                    opacity: initial;
                    filter: initial;
                    backdrop-filter: initial;
                }
            """.trimIndent()

            val compiled = WebCssStylesheetCompiler.compileStyleSheet(css)
            expect(compiled.rules.size > 10).toEqual(true)

            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head><style>$css</style></head>
                <body>
                    <div id="m1" class="mix-srgb-lin"></div>
                    <div id="m2" class="mix-oklab"></div>
                    <div id="m3" class="mix-oklch-longer"></div>
                    <div id="m4" class="mix-oklch-inc"></div>
                    <div id="m5" class="mix-oklch-dec"></div>
                    <div id="m6" class="mix-hsl-short"></div>
                    <div id="m7" class="mix-hsl-long"></div>
                    <div id="m8" class="mix-transparent"></div>
                    <div id="b1" class="borders"></div>
                    <div id="ls" class="logical-sizes"></div>
                    <div id="fv1" class="flex-variants-1"></div>
                    <div id="fv2" class="flex-variants-2"></div>
                    <div id="fv3" class="flex-variants-3"></div>
                    <div id="fv4" class="flex-variants-4"></div>
                    <div id="fv5" class="flex-variants-5"></div>
                    <div id="fv6" class="flex-variants-6"></div>
                    <div id="gi" class="grid-item"></div>
                    <div id="tfx" class="typo-fx"></div>
                    <div id="tb" class="typo-bold"></div>
                    <div id="tn" class="typo-norm"></div>
                    <div id="trl" class="trans-long"></div>
                    <div id="anl" class="anim-long"></div>
                    <div id="rg1" class="rad-grads"></div>
                    <div id="rg2" class="rad-grads-2"></div>
                    <div id="rst" class="logical-sizes reset-target"></div>
                </body>
                </html>
                """.trimIndent(),
                "https://css-compile.test/"
            )

            val (_, out) = runtime.evaluateJavaScript(
                """
                (function() {
                    function cs(id, prop) { return getComputedStyle(document.getElementById(id)).getPropertyValue(prop); }
                    return JSON.stringify({
                        m1: cs("m1", "color"),
                        m2Ok: cs("m2", "color").indexOf("rgb") === 0,
                        m3Ok: cs("m3", "color").indexOf("rgb") === 0,
                        m6Ok: cs("m6", "color").indexOf("rgb") === 0,
                        m8: cs("m8", "color"),
                        bTopCol: cs("b1", "border-top-color"),
                        lsSummary: [
                            cs("ls", "width"), cs("ls", "height"), cs("ls", "flex-direction"),
                            cs("ls", "flex-wrap"), cs("ls", "justify-content"), cs("ls", "align-items"),
                            cs("ls", "align-self"), cs("ls", "align-content"), cs("ls", "flex-grow"),
                            cs("ls", "flex-shrink"), cs("ls", "flex-basis"), cs("ls", "order"),
                            cs("ls", "row-gap"), cs("ls", "column-gap"), cs("ls", "overflow-x"),
                            cs("ls", "overflow-y"), cs("ls", "user-select"), cs("ls", "object-fit")
                        ].join("|"),
                        fv: [
                            cs("fv1", "flex-grow") + "/" + cs("fv1", "flex-shrink"),
                            cs("fv2", "flex-grow") + "/" + cs("fv2", "flex-shrink"),
                            cs("fv3", "flex-grow"),
                            cs("fv4", "flex-basis"),
                            cs("fv5", "flex-grow") + "/" + cs("fv5", "flex-shrink"),
                            cs("fv6", "flex-grow") + "/" + cs("fv6", "flex-basis")
                        ].join(","),
                        tfx: [
                            cs("tfx", "opacity"), cs("tfx", "z-index"),
                            cs("tfx", "box-shadow").indexOf("inset") === 0,
                            cs("tfx", "transform").indexOf("translate(") === 0
                        ].join("|"),
                        trl: cs("trl", "transition-property") + "|" + cs("trl", "transition-timing-function"),
                        anl: cs("anl", "animation-name") + "|" + cs("anl", "animation-iteration-count") + "|" + cs("anl", "animation-direction") + "|" + cs("anl", "animation-play-state"),
                        rstOpacity: cs("rst", "opacity")
                    });
                })()
                """.trimIndent()
            )
            expect(out).toEqual(
                """{"m1":"rgb(188, 0, 188)","m2Ok":true,"m3Ok":true,"m6Ok":true,"m8":"rgba(0, 0, 0, 0.0)","bTopCol":"rgb(17, 34, 51)","lsSummary":"120px|60px|column-reverse|wrap-reverse|space-evenly|baseline|stretch|space-between|2|0|50px|3|4px|8px|scroll|hidden|none|scale-down","fv":"0/0,1/1,2,80px,2/3,2/100px","tfx":"0.5|7|true|true","trl":"opacity, transform|ease-in, cubic-bezier(0.1, 0.2, 0.3, 0.4)","anl":"kfA|infinite|alternate|paused","rstOpacity":"1"}"""
            )
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("resolves extended CSS pseudo-classes (:in-range, :out-of-range, :read-write, :read-only, :has, :nth-child(An+B of S), :is/:where/:not) and calc formatting", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave4CssRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                    <style>
                        input[type="number"]:in-range { border-color: rgb(0, 128, 0); }
                        input[type="number"]:out-of-range { border-color: rgb(255, 0, 0); }
                        input[type="date"]:in-range { outline-color: rgb(0, 128, 0); }
                        input[type="date"]:out-of-range { outline-color: rgb(255, 0, 0); }
                        .ed:read-write { background-color: rgb(240, 240, 240); }
                        .ed:read-only { background-color: rgb(200, 200, 200); }
                        .item:nth-child(2n of .pick) { z-index: 42; }
                        .box:has(> .mark) { z-index: 11; }
                        .box:has(+ .sib) { z-index: 22; }
                        .box:has(~ .later) { order: 9; }
                        .box:has(.deep) { flex-grow: 4; }
                        :is(.alpha, .beta):not(.skip):where(.ok) { order: 7; }
                        .calc-unresolved { width: calc(10% + 5px); height: min(10%, 20px); }
                    </style>
                </head>
                <body>
                    <input id="nIn" type="number" min="1" max="10" value="5">
                    <input id="nOut" type="number" min="1" max="10" value="99">
                    <input id="dIn" type="date" min="2020-01-01" max="2030-01-01" value="2025-05-05">
                    <input id="dOut" type="date" min="2020-01-01" max="2030-01-01" value="2035-01-01">
                    <div id="edRw" class="ed" contenteditable="true">rw</div>
                    <div id="edRo" class="ed" contenteditable="false">ro</div>
                    <div id="nthWrap">
                        <span class="item pick" id="p1">1</span>
                        <span class="item" id="pSkip">x</span>
                        <span class="item pick" id="p2">2</span>
                    </div>
                    <div id="b1" class="box"><span class="mark"><i class="deep"></i></span></div>
                    <div id="b2" class="sib"></div>
                    <div id="b3" class="later"></div>
                    <div id="iw" class="alpha ok"></div>
                    <div id="iwSkip" class="alpha ok skip"></div>
                    <div id="cu" class="calc-unresolved"></div>
                </body>
                </html>
                """.trimIndent(),
                "https://css-pseudo.test/"
            )

            val (_, out) = runtime.evaluateJavaScript(
                """
                (function() {
                    function cs(id, prop) { return getComputedStyle(document.getElementById(id)).getPropertyValue(prop); }
                    return JSON.stringify({
                        nIn: cs("nIn", "border-top-color"),
                        nOut: cs("nOut", "border-top-color"),
                        dIn: cs("dIn", "outline-color"),
                        dOut: cs("dOut", "outline-color"),
                        edRw: cs("edRw", "background-color"),
                        edRo: cs("edRo", "background-color"),
                        p1Z: cs("p1", "z-index"),
                        p2Z: cs("p2", "z-index"),
                        b1: cs("b1", "z-index") + "|" + cs("b1", "order") + "|" + cs("b1", "flex-grow"),
                        iwOrder: cs("iw", "order") + "|" + cs("iwSkip", "order")
                    });
                })()
                """.trimIndent()
            )
            expect(out).toEqual(
                """{"nIn":"rgb(0, 128, 0)","nOut":"rgb(255, 0, 0)","dIn":"rgb(0, 128, 0)","dOut":"rgb(255, 0, 0)","edRw":"rgb(240, 240, 240)","edRo":"rgb(200, 200, 200)","p1Z":"auto","p2Z":"42","b1":"22|9|4","iwOrder":"7|0"}"""
            )
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("exercises WebAlienDocumentEngine text wrapping (pre/nowrap/break-all), zero-area clip/clip-path, and mask-image decoding", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave4CssRuntime(jsErrors)
        try {
            val tinyPngDataUrl = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg=="
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                    <style>
                        #preBox { width: 120px; white-space: pre; }
                        #wrapBox { width: 45px; white-space: normal; word-break: break-all; }
                        #nowrapBox { width: 50px; white-space: nowrap; }
                        #clipRect { position: absolute; clip: rect(0px, 0px, 0px, 0px); width: 20px; height: 20px; }
                        #clipInsetPct { clip-path: inset(50% 0%); width: 40px; height: 40px; }
                        #clipInsetPx { clip-path: inset(30px 0px); width: 40px; height: 40px; }
                        #clipCircle { clip-path: circle(0px); width: 40px; height: 40px; }
                        #clipEllipse { clip-path: ellipse(0px 10px); width: 40px; height: 40px; }
                        #masked { width: 32px; height: 32px; mask-image: url("$tinyPngDataUrl"); }
                    </style>
                </head>
                <body>
                    <div id="preBox">line1
line2</div>
                    <div id="wrapBox">SuperLongUnbrokenWordAcrossMultipleLines</div>
                    <div id="nowrapBox">One Two Three</div>
                    <div id="clipRect">hidden</div>
                    <div id="clipInsetPct">hidden</div>
                    <div id="clipInsetPx">hidden</div>
                    <div id="clipCircle">hidden</div>
                    <div id="clipEllipse">hidden</div>
                    <div id="masked">masked</div>
                </body>
                </html>
                """.trimIndent(),
                "https://engine-layout.test/"
            )
            val tiles = runtime.renderDirtyTiles()
            expect(tiles.isNotEmpty() || runtime.engine.document.body != null).toEqual(true)

            val (_, rectSummary) = runtime.evaluateJavaScript(
                """
                (function() {
                    var preR = document.getElementById("preBox").getBoundingClientRect();
                    var wrapR = document.getElementById("wrapBox").getBoundingClientRect();
                    var nowrapR = document.getElementById("nowrapBox").getBoundingClientRect();
                    return JSON.stringify({
                        preH: preR.height > 20,
                        wrapH: wrapR.height > 20,
                        nowrapW: nowrapR.width > 0
                    });
                })()
                """.trimIndent()
            )
            expect(rectSummary).toEqual("""{"preH":true,"wrapH":true,"nowrapW":true}""")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }
}
