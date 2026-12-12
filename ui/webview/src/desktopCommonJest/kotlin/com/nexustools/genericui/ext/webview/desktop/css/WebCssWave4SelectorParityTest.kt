package com.nexustools.genericui.ext.webview.desktop.css

import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.ext.webview.desktop.css.cache.WebCssBinaryCodec
import com.nexustools.genericui.ext.webview.desktop.dom.WebCssStyleSheetModel
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomSelectorMatcher
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val webCssWave4SelectorParitySuite: JestSuiteNode = jestSuite("WebCssWave4SelectorParityTest") {

    it("emptyIsRuleMatchesNoElementsAcrossCompilerCascadeAndDomMatcher") {
        val primerIsCss = """
            :is() {
                width: 100%;
                height: 100%;
                position: absolute;
                top: 50%;
                left: 50%;
                transform: translate(-50%) translateY(-50%);
            }
        """.trimIndent()

        val compiled = WebCssStylesheetCompiler.compileStyleSheet(primerIsCss)
        expect(compiled.rules.size).toBe(1)
        val compiledCompound = compiled.rules.single().selectors.single().compounds.single()
        expect(compiledCompound.isSelectorGroups.isEmpty()).toBe(true)
        expect((compiledCompound.pseudoMask and WebCompiledCompound.PSEUDO_UNKNOWN_NEVER) != 0L).toBe(true)

        val html = """
            <!DOCTYPE html>
            <html>
            <head><style>$primerIsCss</style></head>
            <body id="doc-body">
              <div id="box" class="container">
                <span id="label">Hello</span>
              </div>
            </body>
            </html>
        """.trimIndent()

        val engine = WebAlienDocumentEngine(
            initialWidth = 1024,
            initialHeight = 768,
            capabilities = WebViewResolvedCapabilities(),
            allowFileAccess = false
        )
        try {
            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                "https://selectors-l4.test/"
            )
            engine.replaceDocument(doc)
            engine.ensureLayoutSynced()

            val bodyEl = doc.body!!
            val divEl = doc.getElementById("box")!!
            val spanEl = doc.getElementById("label")!!

            for (el in listOf(bodyEl, divEl, spanEl)) {
                expect(WebDomSelectorMatcher.matches(el, ":is()")).toBe(false)
                expect(WebDomSelectorMatcher.matches(el, ":is(   )")).toBe(false)
                expect(WebDomSelectorMatcher.matchesCompiled(el, compiled.rules.single().selectors.single())).toBe(false)

                val resolved = engine.cssResolver.resolveElementStyle(el, 1024, 768)
                expect(resolved.authorStyle.position).toBe(null)
                expect(resolved.authorStyle.width).toBe(null)
                expect(engine.getComputedStyleMap(el)["position"]).toBe("static")
            }

            expect(WebDomSelectorMatcher.querySelectorAll(doc, ":is()").isEmpty()).toBe(true)
        } finally {
            engine.dispose()
        }
    }

    it("emptyFunctionalPseudoClassesNeverMatchAnyElement") {
        val emptyRuleSelectors = listOf(
            ":where()",
            "div:is()",
            ":has()",
            ":not()",
            ":not(   )",
            ":not(,,,)",
            ":host()",
            ":host(   )",
            "::slotted()",
            "::slotted(   )"
        )
        val css = emptyRuleSelectors.joinToString("\n") { sel ->
            "$sel { color: #ff0000; position: absolute; }"
        }

        val compiled = WebCssStylesheetCompiler.compileStyleSheet(css)
        expect(compiled.rules.size).toBe(emptyRuleSelectors.size)
        for (rule in compiled.rules) {
            val sel = rule.selectors.single()
            expect(
                sel.compounds.any { (it.pseudoMask and WebCompiledCompound.PSEUDO_UNKNOWN_NEVER) != 0L }
            ).toBe(true)
        }

        val html = """
            <!DOCTYPE html>
            <html>
            <head><style>$css</style></head>
            <body id="root-body">
              <div id="plain-div" class="item">
                <span id="child-span">Child</span>
              </div>
              <div id="shadow-host"><span id="slotted-child" class="slot-child">Slotted</span></div>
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
            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                "https://empty-pseudos.test/"
            )
            val shadowHost = doc.getElementById("shadow-host")!!
            val slottedChild = doc.getElementById("slotted-child")!!
            val shadowRoot = shadowHost.attachShadow("open")
            shadowRoot.innerHTML = "<slot></slot>"
            shadowRoot.adoptedStyleSheets.add(
                WebCssStyleSheetModel(
                    href = "https://empty-pseudos.test/shadow.css",
                    initialCss = """
                        :host() { color: #ff0000; position: absolute; }
                        :host(   ) { color: #ff0000; position: absolute; }
                        ::slotted() { color: #ff0000; position: absolute; }
                        ::slotted(   ) { color: #ff0000; position: absolute; }
                    """.trimIndent()
                )
            )

            engine.replaceDocument(doc)
            engine.ensureLayoutSynced()

            val bodyEl = doc.body!!
            val plainDiv = doc.getElementById("plain-div")!!
            val childSpan = doc.getElementById("child-span")!!
            val allElements = listOf(bodyEl, plainDiv, childSpan, shadowHost, slottedChild)

            for (sel in emptyRuleSelectors) {
                expect(WebDomSelectorMatcher.querySelectorAll(doc, sel).isEmpty()).toBe(true)
                for (el in allElements) {
                    expect(WebDomSelectorMatcher.matches(el, sel, shadowRoot)).toBe(false)
                }
            }

            // Bare :host and valid ::slotted(.slot-child) continue to match shadow elements
            expect(WebDomSelectorMatcher.matches(shadowHost, ":host", shadowRoot)).toBe(true)
            expect(WebDomSelectorMatcher.matches(slottedChild, "::slotted(.slot-child)", shadowRoot)).toBe(true)

            for (el in allElements) {
                val resolved = engine.cssResolver.resolveElementStyle(el, 800, 600)
                expect(resolved.authorStyle.color).toBe(null)
                expect(resolved.authorStyle.position).toBe(null)
            }
        } finally {
            engine.dispose()
        }
    }

    it("validSelectorsL4PseudoClassesStillMatchWithProperSpecificityAndBinaryCodecV3") {
        val css = """
            .a.b { color: #111111; }
            :is(#hero, .a) { color: #22aa44; }
            :where(#where-target, .w) { color: #ff0000; }
            div { color: #3366cc; }
            .card:not(.disabled) { position: relative; }
            .card:has(> span.badge) { z-index: 7; }
        """.trimIndent()

        val compiled = WebCssStylesheetCompiler.compileStyleSheet(css)
        expect(compiled.rules.size).toBe(6)
        expect(WebCssBinaryCodec.FORMAT_VERSION).toBe(4)

        val roundTripBytes = WebCssBinaryCodec.encode(
            WebCssStylesheetCompiler.compileStyleSheet("$css\n:is() { position: absolute; }")
        )
        val v2Bytes = roundTripBytes.copyOf().also { it[4] = 2.toByte() }
        expect(WebCssBinaryCodec.decodeOrNull(v2Bytes)).toBe(null)
        val decoded = WebCssBinaryCodec.decode(roundTripBytes)
        expect(decoded.rules.size).toBe(7)
        val decodedEmptyIs = decoded.rules.last().selectors.single().compounds.single()
        expect((decodedEmptyIs.pseudoMask and WebCompiledCompound.PSEUDO_UNKNOWN_NEVER) != 0L).toBe(true)

        val html = """
            <!DOCTYPE html>
            <html>
            <head><style>$css</style></head>
            <body>
              <div id="is-win" class="a b">IS winner</div>
              <div id="where-target" class="w">WHERE loses to div</div>
              <div id="card-active" class="card"><span class="badge">New</span></div>
              <div id="card-disabled" class="card disabled"><span>Plain</span></div>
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
            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                "https://valid-l4.test/"
            )
            engine.replaceDocument(doc)
            engine.ensureLayoutSynced()

            val isWin = doc.getElementById("is-win")!!
            val whereTarget = doc.getElementById("where-target")!!
            val cardActive = doc.getElementById("card-active")!!
            val cardDisabled = doc.getElementById("card-disabled")!!

            expect(WebDomSelectorMatcher.matches(isWin, ":is(.a, .b)")).toBe(true)
            expect(WebDomSelectorMatcher.matches(whereTarget, ":where(.w)")).toBe(true)
            expect(WebDomSelectorMatcher.matches(cardActive, ".card:not(.disabled)")).toBe(true)
            expect(WebDomSelectorMatcher.matches(cardDisabled, ".card:not(.disabled)")).toBe(false)
            expect(WebDomSelectorMatcher.matches(cardActive, ".card:has(> span)")).toBe(true)
            expect(WebDomSelectorMatcher.matches(cardDisabled, ".card:has(> span.badge)")).toBe(false)

            // :is(#hero, .a) carries (1,0,0) specificity and beats .a.b (0,2,0)
            val isResolved = engine.cssResolver.resolveElementStyle(isWin, 800, 600)
            expect(isResolved.authorStyle.color).toEqual(RgbaColor(0x22, 0xAA, 0x44, 255))

            // :where(#where-target, .w) carries (0,0,0) specificity and loses to div (0,0,1)
            val whereResolved = engine.cssResolver.resolveElementStyle(whereTarget, 800, 600)
            expect(whereResolved.authorStyle.color).toEqual(RgbaColor(0x33, 0x66, 0xCC, 255))

            // :not(.disabled) and :has(> span.badge) match accurately in cascade
            val activeResolved = engine.cssResolver.resolveElementStyle(cardActive, 800, 600)
            expect(activeResolved.authorStyle.position).toBe(CssPosition.RELATIVE)
            expect(activeResolved.authorStyle.zIndex).toBe(7)

            val disabledResolved = engine.cssResolver.resolveElementStyle(cardDisabled, 800, 600)
            expect(disabledResolved.authorStyle.position).toBe(null)
            expect(disabledResolved.authorStyle.zIndex).toBe(null)
        } finally {
            engine.dispose()
        }
    }
}
