package com.nexustools.genericui.ext.webview.desktop.css

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomDocument
import com.nexustools.genericui.ext.webview.desktop.engine.WebCssCascadeResolver
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceLoader
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave10CssRuntime(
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
            WebViewCapabilities.FEATURE_SHADOW_DOM to true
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

@JestSuite
val wave10CssCompilerAndCascadeSuite: JestSuiteNode = jestSuite("Wave10CssCompilerAndCascadeTest") {

    it("covers WebCssMediaL4Evaluator boolean/negation/range/resolution/units/features matrix", timeoutMs = 15_000L) {
        // Basic & empty & media types
        expect(WebCssMediaL4Evaluator.matches(null, 800, 600)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("@media ", 800, 600)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("only screen and (min-width: 600px)", 800, 600)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("not all", 800, 600)).toBe(false)
        expect(WebCssMediaL4Evaluator.matches("print, speech", 800, 600)).toBe(false)
        expect(WebCssMediaL4Evaluator.matches("not (min-width: 1200px)", 800, 600)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("((not (max-width: 500px)) and (min-height: 400px))", 800, 600)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(width: 900px) or (height: 600px)", 800, 600)).toBe(true)

        // Exact width/height/device-width/device-height/orientation/color-scheme
        expect(WebCssMediaL4Evaluator.matches("(width: 800px) and (height: 600px)", 800, 600)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(min-device-width: 700px) and (max-device-width: 900px)", 800, 600)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(min-device-height: 500px) and (max-device-height: 700px)", 800, 600)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(orientation: landscape)", 800, 600)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(orientation: portrait)", 600, 800)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(orientation: diagonal)", 800, 600)).toBe(false)
        expect(WebCssMediaL4Evaluator.matches("(prefers-color-scheme: dark)", 800, 600, prefersDark = true)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(prefers-color-scheme: light)", 800, 600, prefersDark = false)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(prefers-color-scheme: custom)", 800, 600)).toBe(false)

        // Preference & capability features + bare feature queries
        val trueFeatures = listOf(
            "(prefers-reduced-motion: no-preference)",
            "(prefers-contrast: no-preference)",
            "(prefers-reduced-transparency: no-preference)",
            "(forced-colors: none)",
            "(-ms-high-contrast: none)",
            "(inverted-colors: none)",
            "(dynamic-range: standard)",
            "(color-gamut: srgb)",
            "(update: fast)",
            "(overflow-block: scroll)",
            "(overflow-inline: scroll)",
            "(scripting: enabled)",
            "(hover: hover)",
            "(any-hover: hover)",
            "(pointer: fine)",
            "(any-pointer: fine)",
            "(display-mode: browser)",
            "(color: 8)",
            "(color)",
            "(hover)",
            "(pointer)",
            "(scripting)"
        )
        for (f in trueFeatures) {
            expect(WebCssMediaL4Evaluator.matches(f, 800, 600)).toBe(true)
        }
        val falseFeatures = listOf("(monochrome)", "(grid)", "(forced-colors)", "(unknown-feature)", "(unknown-feature: yes)")
        for (f in falseFeatures) {
            expect(WebCssMediaL4Evaluator.matches(f, 800, 600)).toBe(false)
        }

        // Resolution & pixel ratio units (dppx, dpi, dpcm, x, bare)
        expect(WebCssMediaL4Evaluator.matches("(min-resolution: 192dpi) and (max-resolution: 2dppx)", 800, 600, devicePixelRatio = 2.0)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(resolution: 2x)", 800, 600, devicePixelRatio = 2.0)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(min-resolution: 37.795dpcm)", 800, 600, devicePixelRatio = 2.0)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(-webkit-min-device-pixel-ratio: 1.5) and (-webkit-max-device-pixel-ratio: 3) and (-webkit-device-pixel-ratio: 2)", 800, 600, devicePixelRatio = 2.0)).toBe(true)

        // L4 range syntax, aspect-ratio, calc(), and physical/viewport length units
        expect(WebCssMediaL4Evaluator.matches("(40rem <= width <= 60rem)", 800, 600)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(50em = width)", 800, 600)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(width > 700px) and (height < 700px)", 800, 600)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(aspect-ratio >= 4/3) and (device-aspect-ratio < 2/1)", 800, 600)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(resolution >= 1.5dppx)", 800, 600, devicePixelRatio = 2.0)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(width >= calc(400px + 400px))", 800, 600)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(min-width: 72pt) and (min-width: 6pc) and (min-width: 1in) and (min-width: 2cm) and (min-width: 10mm)", 800, 600)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(min-width: 50vw) and (min-height: 50vh) and (min-width: 0)", 800, 600)).toBe(true)
    }

    it("covers WebCssStylesheetCompiler nesting, oklab/oklch/color-mix, gradients, font shorthands, escaped selectors, and @keyframes", timeoutMs = 15_000L) {
        val css = """
            /* top comment */
            @layer base, theme;
            @property --anim-alpha {
                syntax: "<number>";
                inherits: false;
                initial-value: 0.5;
            }
            @font-face {
                font-family: "WaveFont";
                src: url("/fonts/wave.woff2");
                font-weight: 600;
            }
            .card {
                font: italic bold 14px/20px "Inter", sans-serif;
                font: oblique 500 1.25rem / 1.5 monospace;
                font: small-caps 700 12px/ serif;
                color: oklab(0.6 0.1 -0.1);
                border-color: oklch(0.7 0.15 120deg / 0.8);
                background-color: color-mix(in oklch longer hue, red 30%, blue 70%);
                background-image:
                    linear-gradient(to bottom right, red 0%, blue 100%),
                    radial-gradient(circle 40px at right 10% bottom 20%, #112233 10%, #445566 90%),
                    radial-gradient(ellipse closest-side at top left, rgba(1,2,3,0.5), transparent),
                    url("/bg.png");
                mask-image: linear-gradient(black, transparent);
                display: inline-flex;
                text-align: justify;
                text-transform: capitalize;
                text-overflow: ellipsis;
                flex-direction: row-reverse;
                flex-wrap: wrap-reverse;
                justify-content: space-evenly;
                align-items: baseline;
                align-self: stretch;
                object-fit: scale-down;
                border-radius: 4px 8px 12px 16px;
                outline: 2px dashed rgb(10, 20, 30);
                outline-offset: 3px;
                transform: translate(10px, 20px) scale(1.5, 2) rotate(45deg) skew(5deg, 10deg) matrix(1, 0, 0, 1, 2, 3);
                box-shadow: inset 1px 2px 3px 4px rgba(0, 0, 0, 0.5);
                text-shadow: 1px 1px 2px rgb(10, 10, 10);
                transition: opacity 0.2s cubic-bezier(0.2, 0.4, 0.6, 0.8) 50ms;
                animation: fadeMove 1s ease-in-out 100ms infinite alternate both running;
                & > .child, &:hover {
                    align-items: flex-end;
                    align-self: flex-start;
                    object-fit: contain;
                    text-overflow: clip;
                }
            }
            .escaped\:id\#1 {
                align-items: stretch;
                align-self: center;
                object-fit: cover;
                text-transform: uppercase;
            }
            @container (min-width: 300px) {
                .c-child { opacity: 0.75; }
            }
            @keyframes fadeMove {
                from { opacity: 0; transform: translateX(0px); left: 0px; }
                50% { opacity: 0.5; left: 50px; }
                to { opacity: 1; transform: translateX(100px); left: 100px; }
            }
        """.trimIndent()

        val compiled = WebCssStylesheetCompiler.compileStyleSheet(
            cssText = css,
            baseUrl = "https://css.test/app.css"
        )
        expect(compiled.rules.isNotEmpty()).toBe(true)
        expect(compiled.keyframes.size).toEqual(1)
        expect(compiled.fontFaces.size).toEqual(1)
        expect(compiled.registeredProperties.size).toEqual(1)
        expect(compiled.layerOrder.contains("base")).toBe(true)

        // Direct color parser checks for oklab, oklch, color-mix, 4/8-digit hex
        expect(WebCssStylesheetCompiler.parseCssColor("oklab(60% 0.1 -0.1)") != null).toBe(true)
        expect(WebCssStylesheetCompiler.parseCssColor("oklch(0.65 0.12 240 / 50%)") != null).toBe(true)
        expect(WebCssStylesheetCompiler.parseCssColor("color-mix(in hsl shorter hue, #ff0000 40%, #00ff00)") != null).toBe(true)
        expect(WebCssStylesheetCompiler.parseCssColor("#1234abcd") != null).toBe(true)
    }

    it("covers WebCssCascadeResolver computed map formatting, inline style collection, keyframe sampling, container queries, light-dark/color-scheme, and inherit/unset/revert", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave10CssRuntime(jsErrors, prefersDark = true)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                    <meta name="color-scheme" content="light dark">
                    <style>
                        :root {
                            --pad: 12px;
                            --accent: light-dark(rgb(10, 20, 30), rgb(200, 210, 220));
                            color-scheme: dark;
                            color: rgb(30, 40, 50);
                        }
                        @layer low, high;
                        @layer low {
                            .layered-imp { color: rgb(11, 22, 33) !important; background-color: rgb(1, 1, 1); }
                        }
                        @layer high {
                            .layered-imp { color: rgb(44, 55, 66) !important; }
                        }
                        .box {
                            display: flex;
                            position: relative;
                            visibility: visible;
                            opacity: calc(0.5 + 0.25);
                            z-index: calc(2 + 3);
                            color: currentcolor;
                            background-color: var(--accent);
                            background-image: linear-gradient(red, blue), url("/tile.png");
                            background-repeat: no-repeat;
                            background-attachment: fixed;
                            background-clip: padding-box;
                            background-origin: content-box;
                            box-sizing: border-box;
                            font-family: "Inter";
                            font-weight: 600;
                            font-style: italic;
                            line-height: calc(1 + 0.5);
                            letter-spacing: 1px;
                            text-align: center;
                            text-decoration: underline;
                            text-transform: uppercase;
                            text-overflow: ellipsis;
                            white-space: nowrap;
                            word-break: break-all;
                            vertical-align: middle;
                            text-indent: 8px;
                            width: 240px;
                            height: 120px;
                            min-width: 100px;
                            min-height: 50px;
                            max-width: 500px;
                            max-height: 400px;
                            top: 4px;
                            right: 6px;
                            bottom: 8px;
                            left: 10px;
                            margin: 5px 6px 7px 8px;
                            padding: var(--pad);
                            border: 2px solid currentcolor;
                            border-top-left-radius: 6px;
                            border-bottom-right-radius: 10px;
                            outline: 1px dotted rgb(100, 100, 100);
                            outline-offset: 2px;
                            flex-direction: column;
                            flex-wrap: wrap;
                            justify-content: space-between;
                            align-items: center;
                            align-self: flex-end;
                            align-content: center;
                            flex-grow: 2;
                            flex-shrink: 0;
                            flex-basis: 80px;
                            order: 3;
                            gap: 12px 16px;
                            overflow: hidden;
                            pointer-events: none;
                            user-select: none;
                            object-fit: cover;
                            list-style-type: square;
                            border-collapse: collapse;
                            border-spacing: 4px;
                            transform: translate(5px, 10px) scale(2, 2) rotate(15deg) skew(2deg, 3deg) matrix(1, 0, 0, 1, 0, 0);
                            box-shadow: inset 1px 2px 3px 4px rgba(0, 0, 0, 0.5);
                            text-shadow: 1px 1px 2px rgb(0, 0, 0);
                            transition: opacity 0.5s ease-in 100ms;
                            animation: kfPulse 2s ease-out 50ms infinite alternate forwards running;
                        }
                        .box::before {
                            content: attr(data-badge) "\2022";
                        }
                        .parent-ctx {
                            container-type: inline-size;
                            container-name: card;
                            width: 500px;
                            height: 300px;
                            color: rgb(70, 80, 90);
                        }
                        @container card (min-width: 400px) {
                            .c-target { opacity: 0.4; }
                        }
                        .reset-child {
                            color: inherit;
                            opacity: initial;
                            visibility: unset;
                            display: revert;
                        }
                        @keyframes kfPulse {
                            0% { opacity: 0; left: 0px; }
                            100% { opacity: 1; left: 200px; }
                        }
                    </style>
                </head>
                <body>
                    <div id="box" class="box layered-imp" data-badge="NEW">
                        <div id="reset" class="reset-child">child</div>
                    </div>
                    <div id="cwrap" class="parent-ctx">
                        <div id="ctgt" class="c-target">container</div>
                    </div>
                    <input id="rng" type="range" min="0" max="10" value="5" />
                    <input id="dt" type="date" min="2020-01-01" max="2030-01-01" value="2025-05-05" />
                    <div id="ce" contenteditable="true">editable</div>
                    <noscript id="ns">fallback</noscript>
                </body>
                </html>
                """.trimIndent(),
                "https://cascade.test/"
            )

            // Query getComputedStyle for box, box::before, reset, ctgt
            val summary = runtime.evaluateJavaScript(
                """
                (function() {
                    var b = document.getElementById("box");
                    var cs = window.getComputedStyle(b);
                    var csBefore = window.getComputedStyle(b, "::before");
                    var r = document.getElementById("reset");
                    var csR = window.getComputedStyle(r);
                    var ct = document.getElementById("ctgt");
                    var csCt = window.getComputedStyle(ct);
                    return JSON.stringify({
                        bg: cs.getPropertyValue("background-color"),
                        bgImg: cs.getPropertyValue("background-image"),
                        op: cs.getPropertyValue("opacity"),
                        zi: cs.getPropertyValue("z-index"),
                        jc: cs.getPropertyValue("justify-content"),
                        ai: cs.getPropertyValue("align-items"),
                        as: cs.getPropertyValue("align-self"),
                        of: cs.getPropertyValue("object-fit"),
                        tr: cs.getPropertyValue("transform"),
                        anim: cs.getPropertyValue("animation"),
                        trans: cs.getPropertyValue("transition"),
                        beforeContent: csBefore.getPropertyValue("content"),
                        resetOpacity: csR.getPropertyValue("opacity"),
                        resetVis: csR.getPropertyValue("visibility"),
                        ctOp: csCt.getPropertyValue("opacity")
                    });
                })();
                """.trimIndent()
            ).second.orEmpty()
            expect(jsErrors).toEqual(emptyList<String>())
            expect(summary.contains("rgb(200, 210, 220)")).toBe(true)
            expect(summary.contains("\"op\":\"0.75\"")).toBe(true)
            expect(summary.contains("\"zi\":\"5\"")).toBe(true)
            expect(summary.contains("\"jc\":\"space-between\"")).toBe(true)
            expect(summary.contains("\"ai\":\"center\"")).toBe(true)
            expect(summary.contains("\"of\":\"cover\"")).toBe(true)

            // Direct cascade resolver APIs: sampleKeyframeDeclarations, hasKeyframe, resolveCssValue, normalizeColorToCss, isDocumentDarkColorScheme
            val cascade = runtime.engine.cssResolver
            expect(cascade.hasKeyframe("kfPulse")).toBe(true)
            val mid = cascade.sampleKeyframeDeclarations("kfPulse", 0.5f)
            expect(mid["opacity"]).toEqual("0.5")
            expect(mid["left"]).toEqual("100px")
            expect(cascade.sampleKeyframeDeclarations("missingKf", 0.5f).isEmpty()).toBe(true)

            expect(cascade.normalizeColorToCss("#ff000080").startsWith("rgba(255, 0, 0,")).toBe(true)
            expect(cascade.normalizeColorToCss("rgba(10, 20, 30, 0.5)").startsWith("rgba(10, 20, 30,")).toBe(true)
            expect(cascade.resolveCssValue("width", "calc(50% + 10px)", emptyMap(), viewportWidth = 800, viewportHeight = 600)).toEqual("410px")
            expect(cascade.resolveCssValue("opacity", "calc(0.2 + 0.3)", emptyMap())).toEqual("0.5")
            expect(cascade.isDocumentDarkColorScheme(runtime.engine.document)).toBe(true)

            // Standalone WebDomDocument with empty styleSheets to cover collectInlineStyleElements
            val standaloneDoc = WebDomDocument("https://standalone.test/")
            val htmlEl = standaloneDoc.createElement("html")
            val bodyEl = standaloneDoc.createElement("body")
            val styleEl = standaloneDoc.createElement("style").apply {
                appendChild(standaloneDoc.createTextNode(".solo { color: rgb(1, 2, 3); }"))
            }
            val divEl = standaloneDoc.createElement("div").apply {
                setAttribute("class", "solo")
                setAttribute("style", "padding: var(--p, 4px);")
            }
            bodyEl.appendChild(styleEl)
            bodyEl.appendChild(divEl)
            htmlEl.appendChild(bodyEl)
            standaloneDoc.appendChild(htmlEl)
            standaloneDoc.documentElement = htmlEl

            val standaloneCascade = WebCssCascadeResolver(WebResourceLoader(allowFileAccess = false))
            standaloneCascade.rebuildFromDocument(standaloneDoc, 800, 600)
            val divMap = standaloneCascade.resolveComputedMap(divEl, 800, 600)
            expect(divMap["color"]).toEqual("rgb(1, 2, 3)")
            expect(standaloneCascade.getResolvedInlineStyleWithVars(divEl).contains("padding")).toBe(true)

            // DesignMode toggle
            standaloneCascade.setDocumentDesignMode(standaloneDoc, true)
            expect(standaloneCascade.isDocumentInDesignMode(standaloneDoc)).toBe(true)
            standaloneCascade.clearDesignMode()
            expect(standaloneCascade.isDocumentInDesignMode(standaloneDoc)).toBe(false)
        } finally {
            runtime.dispose()
        }
    }
}
