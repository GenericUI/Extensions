package com.nexustools.genericui.ext.webview.desktop.css

import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.AlignSelf
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.bootstrap.FontWeight
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.bootstrap.TextOverflow
import com.nexustools.genericui.enums.bootstrap.TextTransform
import com.nexustools.genericui.enums.css.CssFloat
import com.nexustools.genericui.enums.css.CssVisibility
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.ext.webview.desktop.dom.WebCssStyleSheetModel
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomSelectorMatcher
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.engine.WebCssMathEvaluator
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.abs

@JestSuite
val webCssCompilerAndCascadeDepthSuite: JestSuiteNode = jestSuite("WebCssCompilerAndCascadeDepthTest") {

    it("testMediaL4QueriesAndCssMathEvaluatorDepth") {
        // Media Queries L4: empty/null, media types, not/only, nested parens, range syntax, prefers-color-scheme
        expect(WebCssMediaL4Evaluator.matches(null, 1024, 768)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("   ", 1024, 768)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("all", 1024, 768)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("screen", 1024, 768)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("print", 1024, 768)).toBe(false)
        expect(WebCssMediaL4Evaluator.matches("not all", 1024, 768)).toBe(false)
        expect(WebCssMediaL4Evaluator.matches("not print", 1024, 768)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("only screen and (min-width: 800px) and (max-width: 1200px)", 1024, 768)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("print, screen and (width: 1024px)", 1024, 768)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(height: 768px) and (min-height: 40rem) and (max-height: 50em)", 1024, 768)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("((not (max-width: 500px)) and (min-width: 800px))", 1024, 768)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(orientation: landscape)", 1024, 768)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(orientation: portrait)", 768, 1024)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(prefers-color-scheme: dark)", 1024, 768, prefersDark = true)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(prefers-color-scheme: dark)", 1024, 768, prefersDark = false)).toBe(false)
        expect(WebCssMediaL4Evaluator.matches("(prefers-reduced-motion: no-preference) and (hover: hover) and (any-hover: hover) and (pointer: fine) and (any-pointer: fine) and (display-mode: browser) and (color: 8) and (min-resolution: 2dppx)", 1024, 768)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(color) and (hover) and (scripting)", 1024, 768)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(monochrome)", 1024, 768)).toBe(false)
        expect(WebCssMediaL4Evaluator.matches("(grid)", 1024, 768)).toBe(false)
        expect(WebCssMediaL4Evaluator.matches("(400px < height < 900px) and (1000px <= width <= 1100px)", 1024, 768)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(aspect-ratio >= 4/3) and (width = 1024px)", 1024, 768)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(aspect-ratio > 2/1)", 1024, 768)).toBe(false)

        // WebCssMathEvaluator: calc, min, max, clamp, unary ops, units (px, em, rem, vw, vh, vmin, vmax, pt, %)
        expect(WebCssMathEvaluator.evaluateLengthPx("0")).toEqual(0f)
        expect(WebCssMathEvaluator.evaluateLengthPx("auto")).toBeNull()
        expect(WebCssMathEvaluator.evaluateLengthPx("inherit")).toBeNull()
        val calcMixed = WebCssMathEvaluator.evaluateLengthPx(
            "calc(10px + 2em + 1rem - 12pt)",
            fontSizePx = 15f,
            rootFontSizePx = 20f
        )!!
        // 10 + 30 + 20 - 16 = 44
        expect(abs(calcMixed - 44f) < 0.01f).toBe(true)

        val calcViewport = WebCssMathEvaluator.evaluateLengthPx(
            "calc(50% + 10vw - 5vh + 2vmin + 1vmax)",
            percentBasePx = 200f,
            viewportWidthPx = 1000f,
            viewportHeightPx = 500f
        )!!
        // 100 + 100 - 25 + 10 + 10 = 195
        expect(abs(calcViewport - 195f) < 0.01f).toBe(true)

        val calcParens = WebCssMathEvaluator.evaluateLengthPx("calc((100px + 20px) * 2 / 3 - -4px + +6px)")!!
        expect(abs(calcParens - 90f) < 0.01f).toBe(true)
        expect(WebCssMathEvaluator.evaluateLengthPx("calc(10px / 0)")).toBeNull()

        val minVal = WebCssMathEvaluator.evaluateLengthPx("min(80px, 2em, 50%)", fontSizePx = 16f, percentBasePx = 100f)!!
        expect(abs(minVal - 32f) < 0.01f).toBe(true)
        val maxVal = WebCssMathEvaluator.evaluateLengthPx("max(10px, 2rem, 5vw)", rootFontSizePx = 16f, viewportWidthPx = 1000f)!!
        expect(abs(maxVal - 50f) < 0.01f).toBe(true)
        val clampVal = WebCssMathEvaluator.evaluateLengthPx("clamp(20px, calc(10vw + 5px), 120px)", viewportWidthPx = 800f)!!
        expect(abs(clampVal - 85f) < 0.01f).toBe(true)
        val nestedFunc = WebCssMathEvaluator.evaluateLengthPx("calc(min(20px, 40px) + max(5px, 15px))")!!
        expect(abs(nestedFunc - 35f) < 0.01f).toBe(true)
    }

    it("testStylesheetCompilerAtRulesImportsColorsLogicalAndShorthandProps") {
        val importedCss = ".from-import { color: hsl(120deg 100% 50%); opacity: 50%; }"
        val mainCss = """
            @import url("https://cdn.test/base.css") screen and (min-width: 400px);
            @layer { .anon-layer { color: rebeccapurple; } }
            @layer outer {
                @layer inner {
                    .nested-layer { background-color: hsla(0.5turn, 100%, 50%, 0.5); }
                }
            }
            @font-face {
                font-family: "CustomSans";
                src: url("/fonts/custom.woff2");
                font-weight: 600;
                font-style: italic;
            }
            @property --accent {
                syntax: "<color>";
                inherits: true;
                initial-value: #3b82f6;
            }
            @container card (min-width: 200px) {
                @container (max-width: 900px) {
                    .c-box { padding-inline: 8px 16px; }
                }
            }
            @supports (not (bogus-prop: 1)) and ((display: flex) or (display: block)) and (--my-var: 1px) and selector(:has(> span)) {
                .sup-ok { display: inline-flex; }
            }
            @supports selector(:not-a-real-pseudo) {
                .sup-bad { display: none; }
            }
            @-webkit-keyframes pulse {
                0%, 100% { opacity: 0.25; }
                50% { opacity: 1; }
            }
            .logical-and-borders {
                inset: 1px 2px 3px 4px;
                inset-inline: 5px 6px;
                inset-block: 7px 8px;
                inset-inline-end: 9px;
                inset-block-end: 10px;
                margin-inline: 11px 12px;
                margin-block: 13px 14px;
                margin-inline-start: 15px;
                margin-inline-end: 16px;
                margin-block-start: 17px;
                margin-block-end: 18px;
                padding-inline: 1px 2px;
                padding-block: 3px 4px;
                padding-inline-start: 5px;
                padding-inline-end: 6px;
                padding-block-start: 7px;
                padding-block-end: 8px;
                inline-size: 220px;
                block-size: 140px;
                min-inline-size: 100px;
                max-inline-size: 400px;
                min-block-size: 50px;
                max-block-size: 300px;
                border-width: thin;
                border-top-width: medium;
                border-right-width: thick;
                border-bottom-width: 4px;
                border-left-width: 2px;
                border-style: solid dashed dotted double;
                border-color: #111111 #222222 #333333 #444444;
                border-top: 2px solid #aa0000;
                border-right: 3px dashed #00aa00;
                border-bottom: 4px dotted #0000aa;
                border-left: 5px double #aaaaaa;
                border-inline: 2px solid #123456;
                border-block: 3px solid #654321;
                border-radius: 10px 20px / 5px 15px;
                outline: 2px solid #ff00ff;
                outline-offset: 3px;
                visibility: hidden;
                float: left;
                clear: both;
                accent-color: rgb(100% 50% 0% / 50%);
                background: #abcdef no-repeat fixed;
                background-attachment: local;
                background-clip: content-box;
                background-origin: padding-box;
                font: 600 large / 1.4 monospace;
                text-transform: uppercase;
                text-overflow: ellipsis;
                word-break: break-all;
                vertical-align: middle;
                text-indent: 12px;
                overflow: hidden auto;
                object-fit: cover;
                aspect-ratio: 16/9;
                z-index: 42;
                transform: translate(10px, 20px) scale(1.5, 2) rotate(45deg);
                transform-origin: center center;
                transition: opacity 200ms ease-in 50ms, transform 300ms linear;
                animation: pulse 1s ease-in-out 0s infinite alternate both running;
                list-style: square;
                cursor: pointer;
                flex: 2 1 120px;
                flex-direction: row-reverse;
                flex-wrap: wrap-reverse;
                justify-content: space-evenly;
                align-items: baseline;
                align-self: flex-end;
                align-content: space-between;
                order: 3;
                row-gap: 6px;
                column-gap: 12px;
                grid-template-columns: 100px 1fr;
                grid-template-rows: auto 50px;
                grid-template-areas: "a b";
                grid-area: a;
                grid-column: 1 / 3;
                grid-row: 1 / 2;
                grid-auto-flow: dense;
                grid-auto-rows: 40px;
                grid-auto-columns: 80px;
                justify-items: center;
                justify-self: end;
            }
            .place-shorthands {
                display: flex;
                place-items: center stretch;
                place-self: flex-start end;
                place-content: center space-around;
            }
        """.trimIndent()

        val compiled = WebCssStylesheetCompiler.compileStyleSheet(
            cssText = mainCss,
            baseUrl = "https://cdn.test/app.css",
            importResolver = { raw, _ ->
                WebCompiledImportRef(resolvedUrl = raw, contentSha256Hex = "abc") to importedCss
            }
        )
        expect(compiled.imports.size).toEqual(1)
        expect(compiled.fontFaces.size).toEqual(1)
        expect(compiled.fontFaces[0]["font-family"]).toEqual("\"CustomSans\"")
        expect(compiled.registeredProperties.size).toEqual(1)
        expect(compiled.registeredProperties[0]["name"]).toEqual("--accent")
        expect(compiled.layerOrder.contains("__anon_1")).toBe(true)
        expect(compiled.layerOrder.contains("outer.inner")).toBe(true)
        expect(compiled.keyframes.any { it.name == "pulse" }).toBe(true)
        expect(compiled.rules.any { r -> r.selectors.any { it.rawSelectorText == ".from-import" } }).toBe(true)
        expect(compiled.rules.any { r -> r.selectors.any { it.rawSelectorText == ".sup-ok" } }).toBe(true)
        expect(compiled.rules.none { r -> r.selectors.any { it.rawSelectorText == ".sup-bad" } }).toBe(true)

        val bigRule = compiled.rules.first { r -> r.selectors.any { it.rawSelectorText == ".logical-and-borders" } }
        val st = bigRule.staticStyle
        expect(st.width?.value).toEqual(220f)
        expect(st.height?.value).toEqual(140f)
        expect(st.minWidth?.value).toEqual(100f)
        expect(st.maxWidth?.value).toEqual(400f)
        expect(st.minHeight?.value).toEqual(50f)
        expect(st.maxHeight?.value).toEqual(300f)
        expect(st.visibility).toEqual(CssVisibility.HIDDEN)
        expect(st.floatSide).toEqual(CssFloat.LEFT)
        expect(st.textTransform).toEqual(TextTransform.UPPERCASE)
        expect(st.textOverflow).toEqual(TextOverflow.ELLIPSIS)
        expect(st.overflowX).toEqual(OverflowBehavior.HIDDEN)
        expect(st.overflowY).toEqual(OverflowBehavior.AUTO)
        expect(st.objectFit).toEqual(ObjectFit.COVER)
        expect(st.zIndex).toEqual(42)
        expect(st.flexDirection).toEqual(FlexDirection.ROW_REVERSE)
        expect(st.flexWrap).toEqual(FlexWrap.WRAP_REVERSE)
        expect(st.justifyContent).toEqual(JustifyContent.EVENLY)
        expect(st.alignItems).toEqual(AlignItems.BASELINE)
        expect(st.alignSelf).toEqual(AlignSelf.END)
        expect(st.flexGrow).toEqual(2f)
        expect(st.flexShrink).toEqual(1f)
        expect(st.flexBasis?.value).toEqual(120f)
        expect(st.order).toEqual(3)
        expect(st.fontWeight).toEqual(FontWeight.SEMIBOLD)
        expect(st.fontSize?.value).toEqual(18f) // "large" = 18px

        val placeRule = compiled.rules.first { r -> r.selectors.any { it.rawSelectorText == ".place-shorthands" } }
        expect(placeRule.staticStyle.justifyContent).toEqual(JustifyContent.AROUND)
        expect(placeRule.staticStyle.alignItems).toEqual(AlignItems.CENTER)

        // Color parsing variants
        expect(WebCssStylesheetCompiler.parseCssColor("rebeccapurple")).toEqual(RgbaColor(102, 51, 153, 255))
        expect(WebCssStylesheetCompiler.parseCssColor("hsl(120deg 100% 50%)")).toEqual(RgbaColor(0, 255, 0, 255))
        expect(WebCssStylesheetCompiler.parseCssColor("hsla(240deg, 100%, 50%, 50%)")?.b).toEqual(255)
        expect(WebCssStylesheetCompiler.parseCssColor("hsl(200grad 100% 50%)") != null).toBe(true)
        expect(WebCssStylesheetCompiler.parseCssColor("hsl(3.14159rad 100% 50%)") != null).toBe(true)
        expect(WebCssStylesheetCompiler.parseCssColor("oklab(0.6 0.1 -0.1 / 80%)")?.a).toEqual(204)
        expect(WebCssStylesheetCompiler.parseCssColor("oklch(65% 50% 180deg / 0.5)") != null).toBe(true)
        val mixPartial = WebCssStylesheetCompiler.parseCssColor("color-mix(in srgb, #ff0000 20%, #0000ff 20%)")!!
        expect(mixPartial.a).toEqual(102) // sum = 0.4 * 255 = 102
        expect(WebCssStylesheetCompiler.parseCssColor("color-mix(in srgb, #ff0000 25%, #0000ff)") != null).toBe(true)
        expect(WebCssStylesheetCompiler.parseCssColor("color-mix(in srgb, #ff0000, #0000ff 25%)") != null).toBe(true)
    }

    it("testSelectorMatcherOperatorsPseudoClassesHasNthAndSpecificity") {
        val html = """
            <!DOCTYPE html>
            <html lang="en-US">
            <body>
              <section id="root-sec" data-tags="alpha beta gamma" data-code="PRE-mid-SUF">
                <a id="nav-link" href="https://example.org" class="btn primary">Home</a>
                <button id="btn-ok" type="button">OK</button>
                <button id="btn-dis" type="button" disabled>Disabled</button>
                <input id="chk" type="checkbox" checked required />
                <input id="opt" type="text" value="abc" />
                <div id="empty-box"></div>
                <ul id="list">
                  <li class="item special">One</li>
                  <li class="item">Two</li>
                  <span class="sep">-</span>
                  <li class="item special">Three</li>
                  <li class="item">Four</li>
                </ul>
                <div id="only-wrap"><p id="only-p">Solo</p></div>
              </section>
            </body>
            </html>
        """.trimIndent()

        val doc = WebDomHtmlParser.toWebDomDocument(DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS), "https://sel.test/")
        val htmlEl = doc.documentElement!!
        val sec = doc.getElementById("root-sec")!!
        val link = doc.getElementById("nav-link")!!
        val btnOk = doc.getElementById("btn-ok")!!
        val btnDis = doc.getElementById("btn-dis")!!
        val chk = doc.getElementById("chk")!!
        val opt = doc.getElementById("opt")!!
        val emptyBox = doc.getElementById("empty-box")!!
        val list = doc.getElementById("list")!!
        val onlyP = doc.getElementById("only-p")!!

        // Attribute operators (=, ~=, |=, ^=, $=, *=, case flags i/s)
        expect(WebDomSelectorMatcher.matches(htmlEl, "[lang|=\"en\"]")).toBe(true)
        expect(WebDomSelectorMatcher.matches(sec, "[data-tags~=\"beta\"]")).toBe(true)
        expect(WebDomSelectorMatcher.matches(sec, "[data-code^=\"pre-\" i]")).toBe(true)
        expect(WebDomSelectorMatcher.matches(sec, "[data-code$=\"-SUF\" s]")).toBe(true)
        expect(WebDomSelectorMatcher.matches(sec, "[data-code$=\"-suf\" s]")).toBe(false)
        expect(WebDomSelectorMatcher.matches(sec, "[data-code*=\"mid\"]")).toBe(true)
        expect(WebDomSelectorMatcher.matches(link, "[href]")).toBe(true)

        // Combinators: >, +, ~, descendant
        expect(WebDomSelectorMatcher.matches(btnOk, "section#root-sec > a + button")).toBe(true)
        expect(WebDomSelectorMatcher.matches(btnDis, "a ~ button#btn-dis")).toBe(true)
        expect(WebDomSelectorMatcher.matches(onlyP, "section div p")).toBe(true)

        // Structural & UI pseudo-classes
        expect(WebDomSelectorMatcher.matches(htmlEl, ":root")).toBe(true)
        expect(WebDomSelectorMatcher.matches(sec, ":scope", scopeRoot = sec)).toBe(true)
        expect(WebDomSelectorMatcher.matches(emptyBox, ":empty")).toBe(true)
        expect(WebDomSelectorMatcher.matches(list, ":empty")).toBe(false)
        expect(WebDomSelectorMatcher.matches(link, ":link:first-child")).toBe(true)
        expect(WebDomSelectorMatcher.matches(onlyP, ":only-child:only-of-type")).toBe(true)
        expect(WebDomSelectorMatcher.matches(btnOk, ":enabled")).toBe(true)
        expect(WebDomSelectorMatcher.matches(btnDis, ":disabled")).toBe(true)
        expect(WebDomSelectorMatcher.matches(chk, ":checked:required")).toBe(true)
        expect(WebDomSelectorMatcher.matches(opt, ":optional:valid")).toBe(true)

        // Hover / focus / focus-within / active / indeterminate states
        btnOk.isHoveredState = true
        btnOk.isActiveState = true
        chk.isIndeterminateState = true
        doc.activeElement = opt
        expect(WebDomSelectorMatcher.matches(btnOk, ":hover:active")).toBe(true)
        expect(WebDomSelectorMatcher.matches(chk, ":indeterminate")).toBe(true)
        expect(WebDomSelectorMatcher.matches(opt, ":focus:focus-visible")).toBe(true)
        expect(WebDomSelectorMatcher.matches(sec, ":focus-within")).toBe(true)

        // :nth-child / :nth-last-child / :nth-of-type / :nth-last-of-type / of S
        val oddItems = WebDomSelectorMatcher.querySelectorAll(list, "li:nth-of-type(odd)")
        expect(oddItems.map { it.textContent }).toEqual(listOf("One", "Three"))
        val evenItems = WebDomSelectorMatcher.querySelectorAll(list, "li:nth-of-type(even)")
        expect(evenItems.map { it.textContent }).toEqual(listOf("Two", "Four"))
        val secondLastLi = WebDomSelectorMatcher.querySelector(list, "li:nth-last-of-type(2)")
        expect(secondLastLi?.textContent).toEqual("Three")
        val secondSpecial = WebDomSelectorMatcher.querySelector(list, ":nth-child(2 of .special)")
        expect(secondSpecial?.textContent).toEqual("Three")

        // :is, :where, :not, :has
        expect(WebDomSelectorMatcher.matches(sec, ":has(> #list)")).toBe(true)
        expect(WebDomSelectorMatcher.matches(link, ":has(+ #btn-ok)")).toBe(true)
        expect(WebDomSelectorMatcher.matches(link, ":has(~ #empty-box)")).toBe(true)
        expect(WebDomSelectorMatcher.matches(sec, ":has(.sep)")).toBe(true)
        expect(WebDomSelectorMatcher.matches(btnOk, ":is(button, a):not(:disabled)")).toBe(true)
        expect(WebDomSelectorMatcher.matches(btnDis, ":where(button):not(:disabled)")).toBe(false)

        // Specificity ordering (:where contributes 0, :is/:not/:has take max)
        val sWhere = WebDomSelectorMatcher.computeSpecificity(":where(#root-sec .btn)")
        val sIs = WebDomSelectorMatcher.computeSpecificity(":is(#root-sec, .btn)")
        val sAttr = WebDomSelectorMatcher.computeSpecificity("a.btn[href]")
        expect(sWhere).toEqual(WebDomSelectorMatcher.Specificity(0, 0, 0))
        expect(sIs).toEqual(WebDomSelectorMatcher.Specificity(1, 0, 0))
        expect(sAttr).toEqual(WebDomSelectorMatcher.Specificity(0, 2, 1))
        expect(sIs > sAttr).toBe(true)
        expect(sAttr > sWhere).toBe(true)
    }

    it("testCascadeVariablesInheritanceImportantLayersKeyframesAndCssomModel") {
        // Test WebCssStyleSheetModel insertRule / deleteRule / disabled / replaceCss / validation errors
        val model = WebCssStyleSheetModel(initialCss = "/* header */ .a { color: red; }")
        expect(model.rules.size).toEqual(1)
        model.insertRule(".b { color: blue; }", index = 1)
        expect(model.rules.size).toEqual(2)
        expect(model.serializeCssText().contains(".b { color: blue; }")).toBe(true)
        model.deleteRule(0)
        expect(model.rules).toEqual(listOf(".b { color: blue; }"))
        model.disabled = true
        expect(model.serializeCssText()).toEqual("")
        model.disabled = false
        model.replaceCss(".c { width: 10px; }", newEtag = "v2", newLastModified = "Mon")
        expect(model.etag).toEqual("v2")
        expect(model.lastModified).toEqual("Mon")

        var threwEmpty = false
        try { model.insertRule("   ", 0) } catch (_: IllegalArgumentException) { threwEmpty = true }
        expect(threwEmpty).toBe(true)
        var threwBounds = false
        try { model.deleteRule(99) } catch (_: IndexOutOfBoundsException) { threwBounds = true }
        expect(threwBounds).toBe(true)

        val html = """
            <!DOCTYPE html>
            <html>
            <head>
              <style>
                @layer reset, theme;
                @layer reset {
                    .imp-box { color: #ff0000 !important; }
                }
                @layer theme {
                    .imp-box { color: #00ff00 !important; }
                }
                .imp-box { color: #0000ff !important; }

                :root {
                    --gap-base: 12px;
                    --accent: #0ea5e9;
                    font-size: 20px;
                }
                .parent {
                    color: #334455;
                    --local-pad: var(--missing, var(--gap-base, 8px));
                    container-type: inline-size;
                    container-name: panel;
                }
                @container panel (min-width: 100px) {
                    .child {
                        padding-left: calc(var(--local-pad) * 2);
                        border-top-left-radius: 6px;
                        border-bottom-right-radius: 10px;
                        border-color: currentcolor;
                        border-style: solid;
                        border-width: 2px;
                        width: calc(50% + 1rem);
                        opacity: calc(0.25 + 0.5);
                        transform: translate(4px, 8px);
                        box-shadow: inset 1px 2px 3px 4px #112233;
                    }
                }
                .inherit-box {
                    color: inherit;
                    background-color: #111111;
                }
                .unset-box {
                    color: unset;
                    background-color: initial;
                }
                @keyframes slide {
                    0% { left: 0px; opacity: 0; display: block; }
                    100% { left: 100px; opacity: 1; display: none; }
                }
                .tag::before {
                    content: "[" attr(data-badge) "]";
                }
              </style>
            </head>
            <body>
              <div id="imp" class="imp-box">Imp</div>
              <div id="par" class="parent" style="width: 200px; height: 100px;">
                <div id="ch" class="child" style="--inline-x: var(--accent);">Child</div>
                <div id="inh" class="inherit-box">Inh</div>
                <div id="uns" class="unset-box">Uns</div>
              </div>
              <span id="tag" class="tag" data-badge="OK">Item</span>
            </body>
            </html>
        """.trimIndent()

        val engine = WebAlienDocumentEngine(
            initialWidth = 800,
            initialHeight = 600,
            capabilities = WebViewResolvedCapabilities(),
            allowFileAccess = false
        )
        try {
            val doc = WebDomHtmlParser.toWebDomDocument(DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS), "https://cascade.test/")
            val ch = doc.getElementById("ch")!!
            val par = doc.getElementById("par")!!
            par.cachedLayoutWidth = 200.0
            par.cachedLayoutHeight = 100.0
            engine.replaceDocument(doc)
            engine.ensureLayoutSynced()

            // CSS Cascade L5: for !important, earlier @layer beats later @layer and unlayered !important
            val impStyle = engine.getComputedStyleMap(doc.getElementById("imp")!!)
            expect(impStyle["color"]).toEqual("rgb(255, 0, 0)")

            val chMap = engine.getComputedStyleMap(ch)
            expect(chMap["padding-left"]).toEqual("24px")
            expect(chMap["width"]).toEqual("120px") // 50% of 200px + 1rem (20px) = 120px
            expect(chMap["opacity"]).toEqual("0.75")
            expect(chMap["border-top-color"]).toEqual("rgb(51, 68, 85)") // currentcolor inherited from .parent
            expect(chMap["transform"]?.contains("translate") == true).toBe(true)
            expect(chMap["box-shadow"]?.contains("inset") == true).toBe(true)

            // Inherit / unset / initial
            val inhMap = engine.getComputedStyleMap(doc.getElementById("inh")!!)
            expect(inhMap["color"]).toEqual("rgb(51, 68, 85)")
            val unsMap = engine.getComputedStyleMap(doc.getElementById("uns")!!)
            expect(unsMap["color"]).toEqual("rgb(51, 68, 85)")

            // Keyframe sampling at 0, 0.5, 1
            expect(engine.cssResolver.hasKeyframe("slide")).toBe(true)
            val midKf = engine.cssResolver.sampleKeyframeDeclarations("slide", 0.5f)
            expect(midKf["left"]).toEqual("50px")
            expect(midKf["opacity"]).toEqual("0.5")
            val endKf = engine.cssResolver.sampleKeyframeDeclarations("slide", 1f)
            expect(endKf["left"]).toEqual("100px")

            // Inline style var resolution
            val resolvedInline = engine.cssResolver.getResolvedInlineStyleWithVars(ch)
            expect(resolvedInline.contains("--inline-x")).toBe(true)

            // ::before attr(...) expansion
            val beforeStyle = engine.cssResolver.resolveElementStyle(
                element = doc.getElementById("tag")!!,
                pseudoElement = "::before",
                viewportWidth = 800,
                viewportHeight = 600
            )
            expect(beforeStyle.resolvedExtraProperties["content"]).toEqual("\"[OK]\"")
        } finally {
            engine.dispose()
        }
    }
}
