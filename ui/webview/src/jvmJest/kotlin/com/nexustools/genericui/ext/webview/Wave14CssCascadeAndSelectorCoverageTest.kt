package com.nexustools.genericui.ext.webview

import com.nexustools.genericui.ext.alien.AlienRenderSession
import com.nexustools.genericui.ext.webview.desktop.css.WebCssStylesheetCompiler
import com.nexustools.genericui.ext.webview.desktop.css.cache.WebCssBinaryCache
import com.nexustools.genericui.ext.webview.desktop.dom.WebCssStyleSheetModel
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomDocument
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomSelectorMatcher
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.engine.WebCssCascadeResolver
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceLoader
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.engine.WorkerAlienHostFactory
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import java.util.Base64

@JestSuite
val wave14CssCascadeAndSelectorCoverageSuite: JestSuiteNode = jestSuite("Wave14CssCascadeAndSelectorCoverageTest") {

    describe("WebCssStylesheetCompiler rules, nesting, colors, gradients, and shorthands") {

        test("compiles @layer, nested @media/@container, @supports edge conditions, @keyframes, @property, and nested selectors") {
            val css = """
                @layer base, theme;
                @property --accent {
                    syntax: "<color>";
                    inherits: false;
                    initial-value: #336699;
                }
                @font-face {
                    font-family: "W14\\Font";
                    src: url("f(1).woff2") format("woff2");
                }
                @media screen {
                    @media (min-width: 200px) {
                        @container card (min-width: 100px) {
                            @container (max-width: 900px) {
                                .inner-cq { opacity: 0.75; }
                            }
                        }
                    }
                }
                @supports (display: grid) and (not (unknown-prop: 1)) {
                    .sup-grid { display: inline-grid; }
                }
                @supports selector(div > span) or (--x: 1) {
                    .sup-sel { display: list-item; }
                }
                @supports selector(:not-a-real-pseudo) {
                    .sup-bad { opacity: 0.1; }
                }
                @supports () {
                    .sup-empty { opacity: 0.2; }
                }
                @supports (bad) {
                    .sup-malformed { opacity: 0.3; }
                }
                .a, .b {
                    color: #112233;
                    & > .c { color: #445566; }
                    span& { opacity: 0.9; }
                    content: "x;y{z}" 'a\'b';
                }
                div::before {
                    & .nested-in-pseudo { opacity: 0.5; }
                }
                @keyframes animW14 {
                    from { opacity: 0; left: 0px; }
                    0.5 { opacity: 0.5; left: 50px; }
                    50% { opacity: 0.6; }
                    to { opacity: 1; left: 100px; }
                    75% {}
                }
            """.trimIndent()

            val sheet = WebCssStylesheetCompiler.compileStyleSheet(
                cssText = "\uFEFF$css",
                baseUrl = "https://w14-comp.test/a.css"
            )
            expect(sheet.layerOrder).toEqual(listOf("base", "theme"))
            expect(sheet.registeredProperties.size).toBe(1)
            expect(sheet.fontFaces.size).toBe(1)
            expect(sheet.keyframes.size).toBe(1)
            expect(sheet.rules.any { it.selectors.any { s -> s.rawSelectorText.contains(":is(.a, .b)") } }).toBe(true)
            expect(sheet.rules.any { it.containerQuery?.contains("&&") == true }).toBe(true)
            expect(sheet.rules.any { it.selectors.any { s -> s.rawSelectorText.contains(".sup-bad") } }).toBe(false)
        }

        test("compiles oklab, oklch, color-mix, hsl, gradients, logical props, grid, flex, transition, animation, and content") {
            val css = """
                .colors-and-grads {
                    color: oklab(50% 50% -20% / 50%);
                    background-color: oklch(0.6 0.2 0.5turn / 0.8);
                    border-top-color: oklch(50% 50% 100grad);
                    border-right-color: oklch(0.5 0.1 1rad);
                    border-bottom-color: hsl(120deg 50% 50% / 50%);
                    border-left-color: rgb(100% 0% 50% / 50%);
                    outline-color: oklab(none none none / none);
                    accent-color: color-mix(in srgb, red 20%, blue 30%);
                    fill: color-mix(in srgb-linear, #ff0000, #0000ff 40%);
                    stroke: color-mix(in oklab, red 25%, blue);
                    background:
                        linear-gradient(in oklch longer hue, to bottom left, color-mix(in oklch increasing hue, red, blue) 10px, color-mix(in oklch decreasing hue, red, blue) 2rem),
                        repeating-radial-gradient(circle closest-side at right 10% bottom 20%, color-mix(in hsl, white, black), #0000ff),
                        radial-gradient(ellipse closest-corner at top, #111, #222),
                        radial-gradient(50% 50%, #333, #444),
                        radial-gradient(farthest-side at left, #555, #666) fixed no-repeat / cover;
                }
                .borders-and-logical {
                    border-top-width: 1px;
                    border-right-width: 2px;
                    border-bottom-width: 3px;
                    border-left-width: 4px;
                    border-style: solid dashed dotted double;
                    border-color: red green blue yellow;
                    border-top-style: solid;
                    border-right-style: dashed;
                    border-bottom-style: dotted;
                    border-left-style: double;
                    border-top: 1px solid #111;
                    border-right: 2px dashed #222;
                    border-bottom: 3px dotted #333;
                    border-left: 4px double #444;
                    outline: 2px solid #555;
                    outline-offset: 3px;
                    inline-size: 120px;
                    block-size: 80px;
                    min-inline-size: 50px;
                    max-inline-size: 200px;
                    min-block-size: 40px;
                    max-block-size: 150px;
                    inset: 1px 2px 3px 4px;
                    inset-inline: 5px 6px;
                    inset-inline-start: 7px;
                    inset-inline-end: 8px;
                    inset-block: 9px 10px;
                    inset-block-start: 11px;
                    inset-block-end: 12px;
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
                    border-inline: 1px solid #aaa;
                    border-inline-start: 2px solid #bbb;
                    border-inline-end: 3px solid #ccc;
                    border-block: 1px dashed #ddd;
                    border-block-start: 2px dashed #eee;
                    border-block-end: 3px dashed #fff;
                }
                .layout-grid-anim {
                    place-items: center start;
                    place-self: end center;
                    place-content: space-between center;
                    gap: 4px 8px;
                    overflow: hidden scroll;
                    flex: 2 1 10px;
                    grid-template-columns: 1fr 2fr;
                    grid-template-rows: 40px auto;
                    grid-template-areas: "a b" "c d";
                    grid-area: a;
                    grid-column: 1 / 3;
                    grid-column-start: 1;
                    grid-column-end: 3;
                    grid-row: 1 / 2;
                    grid-row-start: 1;
                    grid-row-end: 2;
                    grid-auto-flow: dense;
                    grid-auto-rows: 20px;
                    grid-auto-columns: 30px;
                    justify-items: stretch;
                    justify-self: center;
                    transition: opacity 200ms ease-in 50ms;
                    transition-property: opacity, transform;
                    transition-duration: 100ms, 200ms;
                    transition-timing-function: linear, ease-out;
                    transition-delay: 0ms, 10ms;
                    animation: animW14 1s linear 0s infinite alternate forwards paused;
                    animation-name: animW14;
                    animation-duration: 500ms;
                    animation-timing-function: ease-in-out;
                    animation-delay: 25ms;
                    animation-iteration-count: 3;
                    animation-direction: reverse;
                    animation-fill-mode: both;
                    animation-play-state: running;
                    list-style: inside square url("bullet.png");
                    mask: url("mask.png") no-repeat;
                    mask-image: linear-gradient(#000, transparent);
                    border-collapse: collapse;
                    border-spacing: 4px;
                    font: italic bold 14px/1.5 sans-serif;
                    transform: translate(4px, 6px) scale(1.5, 2) rotate(30deg) skew(5deg, 2deg);
                    transform-origin: 50% 50%;
                    box-shadow: inset 1px 2px 3px 4px rgba(0, 0, 0, 0.5);
                    text-shadow: 1px 1px 2px #000;
                    filter: blur(2px);
                    backdrop-filter: blur(4px);
                    aspect-ratio: 16 / 9;
                }
                .content-tests::before {
                    content: "pre-" "post" / "alt";
                }
                .content-attr::after {
                    content: attr(data-tag, "fb") / "alt";
                }
                .flex-variants { flex: none; }
                .flex-auto { flex: auto; }
                .flex-grow-basis { flex: 2 50px; }
                .flex-basis-only { flex: 100px; }
                .row:nth-child(2n+1 of .item[data-k="a\\ b"]) { opacity: 0.8; }
            """.trimIndent()

            val sheet = WebCssStylesheetCompiler.compileStyleSheet(css, "https://w14-comp.test/b.css")
            expect(sheet.rules.size >= 8).toBe(true)

            val parsedMix = WebCssStylesheetCompiler.parseCssColor("color-mix(in oklch longer hue, red, blue)")
            expect(parsedMix != null).toBe(true)
            val parsedHsl = WebCssStylesheetCompiler.parseCssColor("hsl(none none none / none)")
            expect(parsedHsl?.a).toBe(0)
            expect(WebCssStylesheetCompiler.decodeCssStringEscapes("a\\41 b")).toEqual("aAb")
            expect(WebCssStylesheetCompiler.stripContentAltText("\"hello\" / \"world\"")).toEqual("\"hello\"")
        }
    }

    describe("WebDomSelectorMatcher attribute flags, pseudos, ranges, and editable states") {

        test("matches attribute operators with i/s flags, structural pseudos, :has, :nth of S, range, and read-write/editable") {
            val doc = WebDomDocument("https://w14-sel.test/", true)
            val html = doc.createElement("html")
            val body = doc.createElement("body")
            html.appendChild(body)
            doc.appendChild(html)
            doc.documentElement = html
            expect(doc.body).toBe(body)

            val container = doc.createElement("div").apply { setAttribute("id", "box") }
            val aLink = doc.createElement("a").apply {
                setAttribute("href", "https://Example.COM/doc.PDF")
                setAttribute("lang", "EN-US")
                setAttribute("data-tags", "alpha Beta gamma")
                setAttribute("title", "MiddlePart")
            }
            val areaLink = doc.createElement("area").apply { setAttribute("href", "#top") }
            val emptyEl = doc.createElement("span").apply { setAttribute("class", "item") }
            val nonEmptyEl = doc.createElement("span").apply {
                setAttribute("class", "item")
                appendChild(doc.createTextNode("hi"))
            }
            val onlyWrap = doc.createElement("div")
            val onlyChild = doc.createElement("em")
            onlyWrap.appendChild(onlyChild)

            val numInRange = doc.createElement("input").apply {
                setAttribute("type", "number")
                setAttribute("min", "1")
                setAttribute("max", "10")
                value = "5"
            }
            val numOutRange = doc.createElement("input").apply {
                setAttribute("type", "number")
                setAttribute("min", "1")
                setAttribute("max", "10")
                value = "99"
            }
            val rangeEmpty = doc.createElement("input").apply {
                setAttribute("type", "range")
                value = ""
            }
            val dateOutRange = doc.createElement("input").apply {
                setAttribute("type", "date")
                setAttribute("min", "2020-01-01")
                setAttribute("max", "2025-12-31")
                value = "2030-01-01"
            }
            val reqSelect = doc.createElement("select").apply { setAttribute("required", "") }
            val optTextArea = doc.createElement("textarea").apply { setAttribute("readonly", "") }
            val hiddenInp = doc.createElement("input").apply { setAttribute("type", "hidden") }
            val btn = doc.createElement("button")
            val editDiv = doc.createElement("div").apply { setAttribute("contenteditable", "plaintext-only") }
            val nonEditChild = doc.createElement("span").apply { setAttribute("contenteditable", "false") }
            editDiv.appendChild(nonEditChild)

            container.appendChild(aLink)
            container.appendChild(areaLink)
            container.appendChild(emptyEl)
            container.appendChild(nonEmptyEl)
            container.appendChild(onlyWrap)
            container.appendChild(numInRange)
            container.appendChild(numOutRange)
            container.appendChild(rangeEmpty)
            container.appendChild(dateOutRange)
            container.appendChild(reqSelect)
            container.appendChild(optTextArea)
            container.appendChild(hiddenInp)
            container.appendChild(btn)
            container.appendChild(editDiv)
            body.appendChild(container)

            // Shadow host + slotted
            val host = doc.createElement("div").apply { setAttribute("id", "shHost") }
            val sr = host.attachShadow("open")
            val slotChild = doc.createElement("p")
            host.appendChild(slotChild)
            body.appendChild(host)

            // Attribute operators with case-insensitivity (i) and case-sensitivity (s)
            expect(WebDomSelectorMatcher.matches(aLink, """a[href^="https://example" i]""")).toBe(true)
            expect(WebDomSelectorMatcher.matches(aLink, """a[href$=".pdf" i]""")).toBe(true)
            expect(WebDomSelectorMatcher.matches(aLink, """a[title*="dlepa" i]""")).toBe(true)
            expect(WebDomSelectorMatcher.matches(aLink, """a[lang|="en" i]""")).toBe(true)
            expect(WebDomSelectorMatcher.matches(aLink, """a[data-tags~="beta" i]""")).toBe(true)
            expect(WebDomSelectorMatcher.matches(aLink, """a[data-tags~="beta" s]""")).toBe(false)

            // Structural, UI, link, scope, root, focus-within
            doc.activeElement = emptyEl
            expect(WebDomSelectorMatcher.matches(html, ":root")).toBe(true)
            expect(WebDomSelectorMatcher.matches(container, ":scope", container)).toBe(true)
            expect(WebDomSelectorMatcher.matches(container, ":focus-within")).toBe(true)
            expect(WebDomSelectorMatcher.matches(emptyEl, ":empty")).toBe(true)
            expect(WebDomSelectorMatcher.matches(nonEmptyEl, ":empty")).toBe(false)
            expect(WebDomSelectorMatcher.matches(aLink, ":link")).toBe(true)
            expect(WebDomSelectorMatcher.matches(areaLink, ":link")).toBe(true)
            expect(WebDomSelectorMatcher.matches(onlyChild, ":only-child:only-of-type:first-child:last-child:first-of-type:last-of-type")).toBe(true)
            expect(WebDomSelectorMatcher.matches(nonEmptyEl, ":nth-child(2 of .item)")).toBe(true)
            expect(WebDomSelectorMatcher.matches(emptyEl, ":nth-last-child(2 of .item)")).toBe(true)
            expect(WebDomSelectorMatcher.matches(nonEmptyEl, ":nth-of-type(even)")).toBe(true)
            expect(WebDomSelectorMatcher.matches(emptyEl, ":nth-last-of-type(even)")).toBe(true)

            // :has combinators
            expect(WebDomSelectorMatcher.matches(container, ":has(> a)")).toBe(true)
            expect(WebDomSelectorMatcher.matches(aLink, ":has(+ area)")).toBe(true)
            expect(WebDomSelectorMatcher.matches(aLink, ":has(~ button)")).toBe(true)

            // Form constraints, range, read-write, editable
            expect(WebDomSelectorMatcher.matches(reqSelect, ":required:enabled")).toBe(true)
            expect(WebDomSelectorMatcher.matches(optTextArea, ":optional:read-only")).toBe(true)
            expect(WebDomSelectorMatcher.matches(hiddenInp, ":optional")).toBe(false)
            expect(WebDomSelectorMatcher.matches(hiddenInp, ":required")).toBe(false)
            expect(WebDomSelectorMatcher.matches(btn, ":enabled")).toBe(true)
            expect(WebDomSelectorMatcher.matches(numInRange, ":in-range:read-write")).toBe(true)
            expect(WebDomSelectorMatcher.matches(numOutRange, ":out-of-range")).toBe(true)
            expect(WebDomSelectorMatcher.matches(rangeEmpty, ":in-range")).toBe(true)
            expect(WebDomSelectorMatcher.matches(dateOutRange, ":out-of-range")).toBe(true)
            expect(WebDomSelectorMatcher.matches(editDiv, ":read-write")).toBe(true)
            expect(WebDomSelectorMatcher.matches(nonEditChild, ":read-only")).toBe(true)

            doc.designMode = "on"
            expect(WebDomSelectorMatcher.matches(nonEditChild, ":read-write")).toBe(true)
            doc.designMode = "off"

            // Shadow :host
            expect(WebDomSelectorMatcher.matches(host, ":host(#shHost)", sr)).toBe(true)
            expect(WebDomSelectorMatcher.matches(host, ":host()", sr)).toBe(false)

            // Specificity + compiled selectors
            val spec = WebDomSelectorMatcher.maxMatchingSpecificity(nonEmptyEl, "span.item, :where(#box) > span:nth-child(2 of .item)")
            expect(spec != null && spec.attrsAndClasses >= 2).toBe(true)
            val compiledList = WebCssStylesheetCompiler.compileSelectorList(
                """[data-tags~="beta" i], :is(span.item), :where(.item), :has(> em), :nth-child(2 of .item), :host(#shHost), ::slotted(p)"""
            )
            expect(compiledList.any { WebDomSelectorMatcher.matchesCompiled(nonEmptyEl, it, container) }).toBe(true)
            expect(compiledList.any { WebDomSelectorMatcher.matchesCompiled(slotChild, it, sr) }).toBe(true)
            expect(WebDomSelectorMatcher.querySelector(container, "a[href$=\".pdf\" i]") === aLink).toBe(true)
            expect(WebDomSelectorMatcher.querySelectorAll(container, "span.item").size).toBe(2)
        }
    }

    describe("WebCssCascadeResolver and WebAlienDocumentEngine lifecycle, layout, SVG, and visual paths") {

        test("covers WebCssCascadeResolver inline collection, shadow diagnostics, @layer !important, inherit/unset/revert, container queries, computed formatting, and dark scheme") {
            val diags = ArrayList<String>()
            val loader = WebResourceLoader(allowFileAccess = false)
            val resolver = WebCssCascadeResolver(loader, WebCssBinaryCache()) { lvl, msg -> diags.add("$lvl:$msg") }
            val session = AlienRenderSession(WorkerAlienHostFactory(), 800, 600, offscreenOnly = true)
            try {
                val doc = WebDomDocument("https://w14-cas.test/", true)
                val html = doc.createElement("html")
                val head = doc.createElement("head")
                val metaScheme = doc.createElement("meta").apply {
                    setAttribute("name", "color-scheme")
                    setAttribute("content", "only dark")
                }
                val styleEl = doc.createElement("style").apply {
                    textContent = """
                        @layer low, high;
                        @layer low {
                            .imp-box { color: #ff0000 !important; --c: #00ff00; border-color: #123456 !important; }
                        }
                        @layer high {
                            .imp-box { color: #0000ff !important; border-color: #654321 !important; }
                        }
                        :where(.where-target) { z-index: 5; }
                        [data-attr-bucket] { order: 2; }
                        .parent-inh {
                            color: rgb(10, 20, 30);
                            background: rgb(40, 50, 60);
                            border: 2px solid rgb(70, 80, 90);
                            border-top: 3px dashed rgb(1, 2, 3);
                            --custom-extra: hello;
                        }
                        .child-inh {
                            color: inherit;
                            background: inherit;
                            border: inherit;
                            border-top: inherit;
                            border-right: inherit;
                            border-bottom: inherit;
                            border-left: inherit;
                            opacity: revert;
                            display: unset;
                            border-color: currentColor;
                            background-color: light-dark(rgb(1, 1, 1), Canvas);
                            outline-color: Highlight;
                        }
                        .fmt-box {
                            display: block;
                            box-sizing: border-box;
                            float: left;
                            clear: both;
                            font-style: italic;
                            line-height: calc(1 + 0.5);
                            letter-spacing: 2px;
                            text-align: center;
                            text-decoration: underline;
                            text-transform: uppercase;
                            text-overflow: ellipsis;
                            white-space: nowrap;
                            word-break: break-all;
                            vertical-align: middle;
                            text-indent: 10px;
                            align-content: center;
                            object-fit: scale-down;
                            list-style-type: disc;
                            border-collapse: collapse;
                            border-spacing: 3px;
                            transform: translate(2px, 4px) scale(2, 2) rotate(45deg) skew(1deg, 2deg);
                            box-shadow: 1px 2px 3px 4px rgba(10, 20, 30, 0.5);
                            text-shadow: 1px 1px 2px #112233;
                            transition: opacity 200ms ease-in 10ms;
                            animation: kfW14 400ms linear 0ms 2 alternate forwards paused;
                            background-image: linear-gradient(to right, #111, #222), url("bg.png");
                            width: calc(100% - 20px);
                            height: calc(50% + 10px);
                        }
                        @keyframes kfW14 {
                            from { opacity: 0; left: 0px; }
                            to { opacity: 1; left: 100px; }
                        }
                        @container card (min-width: 200px) {
                            .cq-child { opacity: 0.4; }
                        }
                        .ext-pseudos:is(input):in-range:read-write { opacity: 0.7; }
                        .ext-pseudos-out:out-of-range:read-only { opacity: 0.3; }
                        .ext-has:has(> .ext-pseudos) { opacity: 0.6; }
                        .ext-nth:nth-child(1 of .where-target) { opacity: 0.8; }
                    """.trimIndent()
                }
                head.appendChild(metaScheme)
                head.appendChild(styleEl)
                val body = doc.createElement("body")
                html.appendChild(head)
                html.appendChild(body)
                doc.appendChild(html)
                doc.documentElement = html
                expect(doc.body).toBe(body)

                val parentInh = doc.createElement("div").apply {
                    setAttribute("class", "parent-inh where-target ext-has")
                    setAttribute("data-attr-bucket", "1")
                    setAttribute("style", "container-type: inline-size; container-name: card;")
                }
                parentInh.cachedLayoutWidth = 300.0
                parentInh.cachedLayoutHeight = 200.0

                val childInh = doc.createElement("div").apply {
                    setAttribute("class", "child-inh imp-box fmt-box cq-child")
                    setAttribute("style", "margin-top: calc(10px + 5%); --local: 4px;")
                }
                val inRangeInp = doc.createElement("input").apply {
                    setAttribute("class", "ext-pseudos")
                    setAttribute("type", "number")
                    setAttribute("min", "1")
                    setAttribute("max", "10")
                    value = "4"
                }
                val outRangeInp = doc.createElement("input").apply {
                    setAttribute("class", "ext-pseudos-out")
                    setAttribute("type", "number")
                    setAttribute("min", "1")
                    setAttribute("max", "10")
                    setAttribute("readonly", "")
                    value = "99"
                }
                val pseudoHost = doc.createElement("div").apply {
                    setAttribute("class", "sh")
                }
                val sr = pseudoHost.attachShadow("open")
                sr.adoptedStyleSheets.add(WebCssStyleSheetModel(initialCss = ":host(.sh):hover { opacity: 0.55; } :host:hover { color: white; } .sr-inner:hover { color: cyan; }"))
                val badSrHost = doc.createElement("div")
                val badSr = badSrHost.attachShadow("open")
                badSr.adoptedStyleSheets.add(WebCssStyleSheetModel(initialCss = ".ok { color: red; }"))

                parentInh.appendChild(childInh)
                parentInh.appendChild(inRangeInp)
                parentInh.appendChild(outRangeInp)
                body.appendChild(parentInh)
                body.appendChild(pseudoHost)
                body.appendChild(badSrHost)

                // doc.styleSheets is empty -> exercises collectInlineStyleElements
                resolver.syncDocumentStyleSheets(doc, session, 800, 600)
                expect(session.styleSheets.isNotEmpty()).toBe(true)
                expect(resolver.isDocumentDarkColorScheme(doc)).toBe(true)

                val childMap = resolver.resolveComputedMap(childInh, 800, 600)
                expect(childMap["color"]).toEqual("rgb(255, 0, 0)")
                expect(childMap["text-transform"]).toEqual("uppercase")
                expect(childMap["object-fit"]).toEqual("scale-down")
                expect(childMap["opacity"]).toEqual("0.4")
                expect(childMap["outline-color"]).toEqual("rgb(51, 144, 255)")

                val inRangeMap = resolver.resolveComputedMap(inRangeInp, 800, 600)
                expect(inRangeMap["opacity"]).toEqual("0.7")
                val outRangeMap = resolver.resolveComputedMap(outRangeInp, 800, 600)
                expect(outRangeMap["opacity"]).toEqual("0.3")

                // Direct resolveCssValue, getResolvedInlineStyleWithVars, sampleKeyframeDeclarations, normalizeColorToCss
                val v1 = resolver.resolveCssValue("height", "calc(50% + 10px)", emptyMap(), 16f, 16f, 800, 600, parentInh)
                expect(v1).toEqual("110px")
                val v2 = resolver.resolveCssValue("width", "calc(50% + 25%)", emptyMap(), 16f, 16f, 800, 600, parentInh)
                expect(v2).toEqual("75%")
                val v3 = resolver.resolveCssValue("opacity", "calc(0.2 + 0.3)", emptyMap())
                expect(v3).toEqual("0.5")
                val v4 = resolver.resolveCssValue("background-position", "min(10px, 20px) max(5px, 15px)", emptyMap())
                expect(v4).toEqual("10px 15px")

                expect(resolver.getResolvedInlineStyleWithVars(childInh).contains("margin-top")).toBe(true)
                expect(resolver.sampleKeyframeDeclarations("missing", 0.5f)).toEqual(emptyMap<String, String>())
                val sampled = resolver.sampleKeyframeDeclarations("kfW14", 0.5f)
                expect(sampled["opacity"]).toEqual("0.5")
                expect(sampled["left"]).toEqual("50px")
                expect(resolver.normalizeColorToCss("#11223380").startsWith("rgba(17, 34, 51,")).toBe(true)
                expect(resolver.normalizeColorToCss("red")).toEqual("rgb(255, 0, 0)")
            } finally {
                session.canvas2D.dispose()
            }
        }

        test("covers WebAlienDocumentEngine SVG bounds, canvas encoding, picture/srcset, media stylesheets, display:contents, masks, and clip paths") {
            val tinyPngBase64 = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
            val tinyPngBytes = Base64.getDecoder().decode(tinyPngBase64)
            val diags = ArrayList<String>()

            val engine = WebAlienDocumentEngine(
                initialWidth = 480,
                initialHeight = 360,
                capabilities = WebViewResolvedCapabilities.withOverrides(
                    WebViewCapabilities.FEATURE_SHADOW_DOM to true,
                    WebViewCapabilities.FEATURE_SVG to true
                ),
                allowFileAccess = false
            )
            engine.onDiagnosticMessage = { lvl, msg -> diags.add("$lvl:$msg") }
            engine.resourceLoader.customFetcher = { reqUrl, _ ->
                when {
                    reqUrl.endsWith("/ext.css") -> WebResourceResult(reqUrl, 200, "OK", "text/css", bytes = ".ext-c { opacity: 0.9; }".encodeToByteArray())
                    reqUrl.endsWith("/missing.css") -> WebResourceResult(reqUrl, 404, "Not Found", "text/css")
                    reqUrl.endsWith("/pic-1x.png") || reqUrl.endsWith("/pic-2x.png") || reqUrl.endsWith("/mask.png") ->
                        WebResourceResult(reqUrl, 200, "OK", "image/png", bytes = tinyPngBytes)
                    else -> WebResourceResult(reqUrl, 404, "Not Found", "text/plain")
                }
            }
            try {
                val html = """
                    <!DOCTYPE html>
                    <html>
                    <head>
                        <base href="https://cdn.w14.test/app/">
                        <link rel="apple-touch-icon" href="touch.png">
                        <link rel="icon" href="fav.png">
                        <link rel="stylesheet" href="ext.css" media="screen">
                        <link rel="stylesheet" href="ext.css" media="screen">
                        <link rel="stylesheet" href="missing.css">
                        <style media="print">.only-print { display: none; }</style>
                        <style>
                            html { background-image: linear-gradient(#111, #222); overflow-x: hidden; }
                            .contents-wrap { display: contents; color: #123456; white-space: pre-wrap; word-break: break-all; }
                            .contents-wrap::before { content: attr(data-pre); }
                            .contents-wrap::after { content: "!"; }
                            .clipped-rect { width: 40px; height: 40px; clip: rect(10px, 10px, 5px, 10px); }
                            .clipped-inset { width: 40px; height: 40px; clip-path: inset(60% 10% 50% 10% round 4px); }
                            .clipped-circle { width: 40px; height: 40px; clip-path: circle(0px at 50% 50%); }
                            .clipped-ellipse { width: 40px; height: 40px; clip-path: ellipse(0px 10px at center); }
                            .masked-box { width: 20px; height: 20px; mask-image: url("mask.png"); }
                            .tx-box { width: 40px; height: 20px; transform: translate(10px, 5px) scale(2, 2) rotate(90deg); }
                        </style>
                    </head>
                    <body>
                        <div id="cw" class="contents-wrap" data-pre="PRE">line1
line2 wrapwordlongpiece</div>
                        <div id="c1" class="clipped-rect"></div>
                        <div id="c2" class="clipped-inset"></div>
                        <div id="c3" class="clipped-circle"></div>
                        <div id="c4" class="clipped-ellipse"></div>
                        <div id="mb" class="masked-box"></div>
                        <div id="tx" class="tx-box"></div>
                        <details id="det"><summary>S</summary><div id="hiddenChild" style="width:30px;height:30px;">H</div></details>
                        <picture>
                            <source media="(min-width: 100px)" type="image/png" srcset="pic-1x.png 1x, pic-2x.png 2x">
                            <img id="picImg" srcset="pic-1x.png 200w, pic-2x.png 800w" sizes="(max-width: 500px) 200px, 400px" style="width:40px;height:40px;object-fit:cover;object-position:right 10% bottom 20%;" alt="pic">
                        </picture>
                        <canvas id="cnv" width="10" height="8"></canvas>
                        <svg id="svgRoot" width="100" height="100" viewBox="0 0 100 100" style="display:block;width:100px;height:100px;">
                            <g id="svgG">
                                <circle id="svgC" cx="20" cy="20" r="10"/>
                                <ellipse id="svgE" cx="50" cy="50" rx="15" ry="5"/>
                                <rect id="svgR" x="10" y="10" width="30" height="20"/>
                                <line id="svgL" x1="0" y1="0" x2="10" y2="20"/>
                                <polygon id="svgPg" points="0,0 20,0 20,10"/>
                                <polyline id="svgPl" points="1 2 5 8"/>
                                <path id="svgP" d="M 5 5 L 25 15"/>
                                <text id="svgT" x="10" y="30" font-size="10">ABC</text>
                            </g>
                        </svg>
                    </body>
                    </html>
                """.trimIndent()

                val doc = WebDomHtmlParser.toWebDomDocument(DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS), "https://origin.w14.test/page.html")
                engine.replaceDocument(doc)
                val tiles = engine.renderAndConsumeDirtyTiles(fullFrame = true)
                expect(tiles.isNotEmpty()).toBe(true)

                expect(engine.resolveDocumentBaseUrl()).toEqual("https://cdn.w14.test/app/")
                expect(engine.extractFaviconUrl()).toEqual("https://cdn.w14.test/app/fav.png")
                expect(diags.any { it.contains("missing.css") }).toBe(true)

                // Paint path inspection (both in-bounds and out-of-bounds)
                val pathIn = engine.inspectPaintPathAt(10, 10)
                expect(pathIn.contains("pt=(10,10)")).toBe(true)
                val pathOob = engine.inspectPaintPathAt(9999, 9999)
                expect(pathOob.contains("oob(")).toBe(true)

                // DOM rects: closed details, transformed element, disconnected, and all SVG primitives
                expect(engine.computeDomRect(doc.getElementById("hiddenChild")!!).width).toEqual(0.0)
                expect(engine.computeDomRect(doc.createElement("div")).width).toEqual(0.0)
                val txRect = engine.computeDomRect(doc.getElementById("tx")!!)
                expect(txRect.width > 0.0).toBe(true)

                val circleRect = engine.computeDomRect(doc.getElementById("svgC")!!)
                expect(circleRect.width).toEqual(20.0)
                expect(engine.computeDomRect(doc.getElementById("svgE")!!).width).toEqual(30.0)
                expect(engine.computeDomRect(doc.getElementById("svgR")!!).width).toEqual(30.0)
                expect(engine.computeDomRect(doc.getElementById("svgL")!!).height).toEqual(20.0)
                expect(engine.computeDomRect(doc.getElementById("svgPg")!!).width).toEqual(20.0)
                expect(engine.computeDomRect(doc.getElementById("svgPl")!!).height).toEqual(6.0)
                expect(engine.computeDomRect(doc.getElementById("svgP")!!).width).toEqual(20.0)
                expect(engine.computeDomRect(doc.getElementById("svgT")!!).width > 0.0).toBe(true)
                expect(engine.computeDomRect(doc.getElementById("svgG")!!).width > 0.0).toBe(true)

                // Canvas encoding across PNG, JPEG, WEBP
                val cnv = doc.getElementById("cnv")!!
                expect(engine.encodeCanvasBytes(cnv, "image/png").second).toEqual("image/png")
                expect(engine.encodeCanvasBytes(cnv, "image/jpeg", 0.8f).second).toEqual("image/jpeg")
                expect(engine.encodeCanvasBytes(cnv, "image/webp").second).toEqual("image/webp")

                // Image loaded from <picture><source>
                val picImg = doc.getElementById("picImg")!!
                engine.loadImageElementIfNeeded(picImg, allowAsync = false)
                expect(picImg.backingImageBuffer != null).toBe(true)
            } finally {
                engine.dispose()
            }
        }
    }
}
