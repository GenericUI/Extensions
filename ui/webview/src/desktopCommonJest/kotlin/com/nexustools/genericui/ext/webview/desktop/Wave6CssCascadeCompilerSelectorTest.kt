package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.css.WebCssStylesheetCompiler
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomSelectorMatcher
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave6CssRuntime(jsErrors: MutableList<String> = ArrayList()): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_SVG to true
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
val wave6CssCascadeCompilerSelectorSuite: JestSuiteNode = jestSuite("Wave6CssCascadeCompilerSelectorTest") {

    it("covers WebCssStylesheetCompiler HSL/turn/grad/rad/directional gradients, var()-deferred static declarations, and nth-of-filter escapes", timeoutMs = 15_000L) {
        val compiler = WebCssStylesheetCompiler
        val compiled = compiler.compileStyleSheet(
            """
            .g1 { background-image: linear-gradient(0.25turn, hsl(120deg, 100%, 50% / 0.5) 10%, hsla(0.5turn 50% none / 0.8) 90%); }
            .g2 { background-image: linear-gradient(100grad, red, blue); }
            .g3 { background-image: linear-gradient(1.57rad, red, blue); }
            .g4 { background-image: linear-gradient(to top, red, blue); }
            .g5 { background-image: linear-gradient(to top right, red, blue); }
            .g6 { background-image: linear-gradient(to right, red, blue); }
            .g7 { background-image: linear-gradient(to bottom, red, blue); }
            .g8 { background-image: linear-gradient(to bottom left, red, blue); }
            .g9 { background-image: linear-gradient(to left, red, blue); }
            .g10 { background-image: linear-gradient(to top left, red, blue); }
            .g11 { background-image: radial-gradient(red 0, blue 100%); box-shadow: 50% 10px 1rem 0 rgba(0,0,0,0.2); }
            li:nth-child(2n+1 of .pick\,one[data-x="a\ b"]) { color: red; }
            """.trimIndent(),
            baseUrl = "https://w6css.test/a.css"
        )
        expect(compiled.rules.size >= 12).toBe(true)

        val jsErrors = ArrayList<String>()
        val runtime = createWave6CssRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                    <style>
                        :root {
                            --bg-img: linear-gradient(to right, rgb(1,2,3), rgb(4,5,6));
                            --bg-sz: cover;
                            --bg-pos: center;
                            --bg-rep: no-repeat;
                            --bg-att: fixed;
                            --bg-clip: content-box;
                            --bg-org: padding-box;
                            --col: hsl(200grad, 80%, 40%);
                            --acc: hsl(3.14rad 50% 50%);
                            --op: 0.75;
                            --vis: hidden;
                            --pos: relative;
                            --t: 2px; --r: 3px; --b: 4px; --l: 5px;
                            --w: 120px; --h: 60px; --mw: 40px; --mh: 20px; --xw: 200px; --xh: 150px;
                            --mt: 1px; --mr: 2px; --mb: 3px; --ml: 4px;
                            --pt: 2px; --pr: 3px; --pb: 4px; --pl: 5px;
                            --bs: border-box;
                            --fl: left;
                            --cl: both;
                            --bw: 2px; --btw: 1px; --brw: 2px; --bbw: 3px; --blw: 4px;
                            --bst: solid dashed;
                        }
                        #box {
                            background-image: var(--bg-img);
                            background-size: var(--bg-sz);
                            background-position: var(--bg-pos);
                            background-repeat: var(--bg-rep);
                            background-attachment: var(--bg-att);
                            background-clip: var(--bg-clip);
                            background-origin: var(--bg-org);
                            color: var(--col);
                            accent-color: var(--acc);
                            opacity: var(--op);
                            visibility: var(--vis);
                            position: var(--pos);
                            top: var(--t); right: var(--r); bottom: var(--b); left: var(--l);
                            width: var(--w); height: var(--h);
                            min-width: var(--mw); min-height: var(--mh);
                            max-width: var(--xw); max-height: var(--xh);
                            margin-top: var(--mt); margin-right: var(--mr); margin-bottom: var(--mb); margin-left: var(--ml);
                            padding-top: var(--pt); padding-right: var(--pr); padding-bottom: var(--pb); padding-left: var(--pl);
                            box-sizing: var(--bs);
                            float: var(--fl);
                            clear: var(--cl);
                            border-width: var(--bw);
                            border-top-width: var(--btw); border-right-width: var(--brw);
                            border-bottom-width: var(--bbw); border-left-width: var(--blw);
                            border-style: var(--bst);
                        }
                    </style>
                </head>
                <body><div id="box">hi</div></body>
                </html>
                """.trimIndent(),
                "https://w6css.test/index.html"
            )
            runtime.engine.ensureLayoutSynced()
            val (_, out) = runtime.evaluateJavaScript(
                """
                (function() {
                    var cs = getComputedStyle(document.getElementById('box'));
                    return [cs.visibility, cs.position, cs.width, cs.height, cs.opacity, cs.borderLeftWidth].join('|');
                })()
                """.trimIndent()
            )
            expect(out).toEqual("hidden|relative|120px|60px|0.75|4px")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers WebCssCascadeResolver system colors in light and dark modes, range inputs, calc formatting, and color-scheme overrides", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave6CssRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html style="color-scheme: dark;">
                <head>
                    <style>
                        .s1 { color: FieldText; background-color: ButtonFace; border-top-color: ButtonText; }
                        .s2 { color: VisitedText; background-color: Highlight; border-top-color: HighlightText; }
                        .calcBox {
                            width: calc(min(100px, 80px) + max(5px, 10px) - clamp(1px, 2px, 3px) + 2px * 3 / 2);
                            line-height: calc(1 + 1);
                        }
                        input:in-range { outline-width: 2px; }
                        input:out-of-range { outline-width: 6px; }
                    </style>
                </head>
                <body>
                    <div id="s1" class="s1" style="color-scheme: light !important;">s1</div>
                    <div id="s2" class="s2">s2</div>
                    <div id="cb" class="calcBox">cb</div>
                    <input id="rngOk" type="range" min="0" max="10" value="5">
                    <input id="rngEmpty" type="range" min="0" max="10" value="">
                    <input id="dateOut" type="date" min="2022-01-01" max="2024-01-01" value="2026-01-01">
                </body>
                </html>
                """.trimIndent(),
                "https://w6-cascade.test/"
            )

            // Light mode check
            runtime.engine.prefersDarkColorScheme = false
            runtime.engine.ensureLayoutSynced()
            val (_, lightOut) = runtime.evaluateJavaScript(
                """
                (function() {
                    var s1 = getComputedStyle(document.getElementById('s1'));
                    var s2 = getComputedStyle(document.getElementById('s2'));
                    var rOk = getComputedStyle(document.getElementById('rngOk'));
                    var dOut = getComputedStyle(document.getElementById('dateOut'));
                    return [s1.color, s2.backgroundColor, rOk.outlineWidth, dOut.outlineWidth].join('|');
                })()
                """.trimIndent()
            )
            expect(lightOut?.contains("|2px|6px") == true).toBe(true)

            // Dark mode check
            runtime.engine.prefersDarkColorScheme = true
            runtime.engine.markStyleAndDomDirty()
            runtime.engine.ensureLayoutSynced()
            val resolver = runtime.engine.cssResolver
            val cbEl = runtime.engine.document.getElementById("cb")!!
            val cbComputed = resolver.resolveComputedMap(cbEl, 800, 600)
            expect(cbComputed["width"]?.endsWith("px") == true).toBe(true)

            val s2El = runtime.engine.document.getElementById("s2")!!
            val s2Dark = resolver.resolveComputedMap(s2El, 800, 600)
            expect(s2Dark["color"]).toEqual("rgb(197, 138, 249)")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers WebDomSelectorMatcher compiled attribute operators, UI/structural/shadow pseudo-classes, and nth formulas", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave6CssRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                    <style>
                        *#rootId { padding-left: 1px; }
                        [data-words~="beta"] { margin-top: 2px; }
                        [data-lang|="en"] { margin-right: 3px; }
                        [data-pre^="pre"] { margin-bottom: 4px; }
                        [data-suf$="suf"] { margin-left: 5px; }
                        [data-sub*="mid"] { padding-top: 6px; }
                        .wrap:focus-within { padding-right: 7px; }
                        .btn:active { padding-bottom: 8px; }
                        input:checked { border-top-width: 2px; }
                        input:indeterminate { border-right-width: 3px; }
                        button:disabled { border-bottom-width: 4px; }
                        button:enabled { border-left-width: 5px; }
                        input:required { outline-width: 1px; }
                        input:optional { outline-width: 2px; }
                        input:valid { opacity: 0.9; }
                        input:invalid { opacity: 0.4; }
                        a:link { letter-spacing: 1px; }
                        .onlyBox > b:only-of-type { font-weight: bold; }
                        .list > span:nth-last-child(2n+1) { text-indent: 3px; }
                        .list > span:nth-of-type(-n+2) { word-spacing: 2px; }
                        .list > span:nth-last-of-type(2) { z-index: 9; }
                    </style>
                </head>
                <body>
                    <div id="rootId" class="wrap"
                         data-words="alpha beta gamma"
                         data-lang="en-US"
                         data-pre="prefix-1"
                         data-suf="end-suf"
                         data-sub="x-mid-y">
                        <input id="reqIn" type="text" required value="">
                        <input id="optIn" type="checkbox" checked>
                        <input id="indIn" type="checkbox">
                        <button id="disBtn" disabled>dis</button>
                        <button id="enBtn" class="btn">en</button>
                        <a id="lnk" href="https://example.test">link</a>
                    </div>
                    <div class="onlyBox"><i>i</i><b>only-b</b></div>
                    <div class="list">
                        <span class="pick">1</span>
                        <span class="pick">2</span>
                        <span class="pick">3</span>
                    </div>
                    <div id="hostEl"><p class="slotItem">slotted</p></div>
                </body>
                </html>
                """.trimIndent(),
                "https://w6-sel.test/"
            )
            val doc = runtime.engine.document
            val reqIn = doc.getElementById("reqIn")!!
            val indIn = doc.getElementById("indIn")!!
            val enBtn = doc.getElementById("enBtn")!!
            val hostEl = doc.getElementById("hostEl")!!
            doc.activeElement = reqIn
            indIn.isIndeterminateState = true
            enBtn.isActiveState = true

            val sr = hostEl.attachShadow("open")
            sr.innerHTML = "<style>:host { display: block; } ::slotted(.slotItem) { color: green; }</style><slot></slot>"

            runtime.engine.ensureLayoutSynced()

            // Exercise direct WebDomSelectorMatcher.compileSelectorList and querySelectorAll with An+B variants & escapes
            val compiled = WebDomSelectorMatcher.compileSelectorList("*#rootId, [data-words~='beta'], .list > span:nth-last-child(even)")
            expect(compiled.idKeys.contains("rootId")).toBe(true)

            expect(WebDomSelectorMatcher.querySelectorAll(doc, ".list > span:nth-last-child(-n+2)").size).toEqual(2)
            expect(WebDomSelectorMatcher.querySelectorAll(doc, ".list > span:nth-of-type(2n)").size).toEqual(1)
            expect(WebDomSelectorMatcher.querySelectorAll(doc, ".list > span:nth-last-of-type(odd)").size).toEqual(2)
            expect(WebDomSelectorMatcher.querySelectorAll(doc, "input:invalid, input:valid").size).toEqual(3)
            expect(WebDomSelectorMatcher.querySelectorAll(doc, "input:read-write, a:link").size >= 2).toBe(true)

            val (_, computed) = runtime.evaluateJavaScript(
                """
                (function() {
                    var r = getComputedStyle(document.getElementById('rootId'));
                    var b = getComputedStyle(document.getElementById('enBtn'));
                    var d = getComputedStyle(document.getElementById('disBtn'));
                    var c = getComputedStyle(document.getElementById('optIn'));
                    return [r.marginTop, r.marginRight, r.marginBottom, r.marginLeft, r.paddingRight, b.borderLeftWidth, d.borderBottomWidth, c.borderTopWidth].join('|');
                })()
                """.trimIndent()
            )
            expect(computed).toEqual("2px|3px|4px|5px|7px|5px|4px|2px")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers WebAlienDocumentEngine inspectPaintPathAt null hit, SVG viewBox rect, mask-image, zero-area clip, and overflow root", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave6CssRuntime(jsErrors)
        try {
            // Minimal valid 1x1 RGBA PNG
            val png1x1 = byteArrayOf(
                0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
                0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
                0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, 0xC4.toByte(), 0x89.toByte(),
                0x00, 0x00, 0x00, 0x0A, 0x49, 0x44, 0x41, 0x54,
                0x78, 0x9C.toByte(), 0x63, 0x00, 0x01, 0x00, 0x00, 0x05,
                0x00, 0x01, 0x0D, 0x0A, 0x2D, 0xB4.toByte(),
                0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44,
                0xAE.toByte(), 0x42, 0x60, 0x82.toByte()
            )
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                if (reqUrl.endsWith("/mask.png")) {
                    WebResourceResult(reqUrl, 200, "OK", "image/png", bytes = png1x1)
                } else {
                    WebResourceResult(reqUrl, 404, "Not Found", "text/plain")
                }
            }
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html style="overflow: hidden;">
                <head>
                    <style>
                        .masked {
                            width: 40px; height: 40px;
                            background-color: red;
                            mask-image: url("mask.png");
                        }
                        .clipped {
                            position: absolute;
                            clip: rect(0px, 20px, 0px, 0px);
                        }
                        .wrapTxt { width: 60px; }
                    </style>
                </head>
                <body>
                    <div class="masked"></div>
                    <div class="clipped">hidden</div>
                    <div class="wrapTxt"><span>hello world wrapping inline text</span></div>
                    <svg id="svgRoot" viewBox="0 0 100 50" width="200" height="100" style="display:block;width:200px;height:100px;">
                        <rect id="svgRect" x="10" y="5" width="20" height="10" fill="blue"/>
                    </svg>
                </body>
                </html>
                """.trimIndent(),
                "https://w6-eng.test/index.html"
            )
            runtime.engine.ensureLayoutSynced()
            runtime.engine.renderAndConsumeDirtyTiles(deltaMs = 0f, fullFrame = true)

            val oobDiag = runtime.engine.inspectPaintPathAt(-5, -5)
            expect(oobDiag.contains("hit=null")).toBe(true)

            val (_, rectJson) = runtime.evaluateJavaScript(
                """
                (function() {
                    var r = document.getElementById('svgRect').getBoundingClientRect();
                    return Math.round(r.width) + 'x' + Math.round(r.height);
                })()
                """.trimIndent()
            )
            expect(rectJson).toEqual("40x20")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }
}
