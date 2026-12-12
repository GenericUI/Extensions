package com.nexustools.genericui.ext.webview.desktop.css

import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.ext.webview.desktop.css.cache.WebCssBinaryCodec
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
val webCssWave8MultiFunctionalPseudoConjunctionSuite: JestSuiteNode =
    jestSuite("WebCssWave8MultiFunctionalPseudoConjunctionTest") {

        it("multipleWhereGroupsRequireAndAcrossGroupsAndOrWithinCommas") {
            val css = """
                .btn:where(.icon-only):where([data-size="small"]) {
                    color: #22aa44;
                    z-index: 12;
                }
                .btn:where(.a, .b):where([data-size="small"]) {
                    position: relative;
                }
            """.trimIndent()

            val compiled = WebCssStylesheetCompiler.compileStyleSheet(css)
            expect(compiled.rules.size).toBe(2)

            val firstCompound = compiled.rules[0].selectors.single().compounds.single()
            expect(firstCompound.whereSelectorGroups.size).toBe(2)
            expect(firstCompound.whereSelectorGroups[0].size).toBe(1)
            expect(firstCompound.whereSelectorGroups[1].size).toBe(1)

            val secondCompound = compiled.rules[1].selectors.single().compounds.single()
            expect(secondCompound.whereSelectorGroups.size).toBe(2)
            expect(secondCompound.whereSelectorGroups[0].size).toBe(2)
            expect(secondCompound.whereSelectorGroups[1].size).toBe(1)

            val html = """
                <!DOCTYPE html>
                <html>
                <head><style>$css</style></head>
                <body>
                  <a id="plain-small" class="btn" data-size="small">Plain</a>
                  <a id="icon-large" class="btn icon-only" data-size="large">Large</a>
                  <a id="icon-small" class="btn icon-only" data-size="small">Small</a>
                  <a id="branch-a" class="btn a" data-size="small">A</a>
                  <a id="branch-b" class="btn b" data-size="small">B</a>
                  <a id="branch-a-large" class="btn a" data-size="large">A Large</a>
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
                    "https://selectors-l4-conjunction.test/"
                )
                engine.replaceDocument(doc)
                engine.ensureLayoutSynced()

                val plainSmall = doc.getElementById("plain-small")!!
                val iconLarge = doc.getElementById("icon-large")!!
                val iconSmall = doc.getElementById("icon-small")!!
                val branchA = doc.getElementById("branch-a")!!
                val branchB = doc.getElementById("branch-b")!!
                val branchALarge = doc.getElementById("branch-a-large")!!

                val sel1 = compiled.rules[0].selectors.single()
                expect(WebDomSelectorMatcher.matches(plainSmall, ".btn:where(.icon-only):where([data-size=\"small\"])")).toBe(false)
                expect(WebDomSelectorMatcher.matches(iconLarge, ".btn:where(.icon-only):where([data-size=\"small\"])")).toBe(false)
                expect(WebDomSelectorMatcher.matches(iconSmall, ".btn:where(.icon-only):where([data-size=\"small\"])")).toBe(true)

                expect(WebDomSelectorMatcher.matchesCompiled(plainSmall, sel1)).toBe(false)
                expect(WebDomSelectorMatcher.matchesCompiled(iconLarge, sel1)).toBe(false)
                expect(WebDomSelectorMatcher.matchesCompiled(iconSmall, sel1)).toBe(true)

                val sel2 = compiled.rules[1].selectors.single()
                expect(WebDomSelectorMatcher.matchesCompiled(plainSmall, sel2)).toBe(false)
                expect(WebDomSelectorMatcher.matchesCompiled(branchALarge, sel2)).toBe(false)
                expect(WebDomSelectorMatcher.matchesCompiled(branchA, sel2)).toBe(true)
                expect(WebDomSelectorMatcher.matchesCompiled(branchB, sel2)).toBe(true)

                expect(engine.cssResolver.resolveElementStyle(plainSmall, 1024, 768).authorStyle.color).toBe(null)
                expect(engine.cssResolver.resolveElementStyle(iconLarge, 1024, 768).authorStyle.color).toBe(null)

                val iconSmallResolved = engine.cssResolver.resolveElementStyle(iconSmall, 1024, 768).authorStyle
                expect(iconSmallResolved.color).toEqual(RgbaColor(0x22, 0xAA, 0x44, 255))
                expect(iconSmallResolved.zIndex).toBe(12)

                expect(engine.cssResolver.resolveElementStyle(branchALarge, 1024, 768).authorStyle.position).toBe(null)
                expect(engine.cssResolver.resolveElementStyle(branchA, 1024, 768).authorStyle.position).toBe(CssPosition.RELATIVE)
                expect(engine.cssResolver.resolveElementStyle(branchB, 1024, 768).authorStyle.position).toBe(CssPosition.RELATIVE)
            } finally {
                engine.dispose()
            }
        }

        it("multipleIsAndHasGroupsEnforceAndAcrossGroupsAndOrWithinCommas") {
            val css = """
                :is(.a, .b):is([data-x="1"]) {
                    color: #3366cc;
                    z-index: 9;
                }
                :is(.a, .b):is(.c, .d) {
                    opacity: 0.5;
                }
                .card:has(> .a):has(> .b) {
                    position: relative;
                }
                .card:has(> .x, > .y):has(> .z) {
                    z-index: 21;
                }
            """.trimIndent()

            val compiled = WebCssStylesheetCompiler.compileStyleSheet(css)
            expect(compiled.rules.size).toBe(4)

            val isRule = compiled.rules[0].selectors.single()
            expect(isRule.compounds.single().isSelectorGroups.size).toBe(2)
            expect(isRule.specificityAttrs).toBe(2)

            val hasRule = compiled.rules[2].selectors.single()
            expect(hasRule.compounds.single().hasSelectorGroups.size).toBe(2)

            val html = """
                <!DOCTYPE html>
                <html>
                <head><style>$css</style></head>
                <body>
                  <div id="only-a" class="a">only a</div>
                  <div id="only-x" data-x="1">only x</div>
                  <div id="a-and-x" class="a" data-x="1">a and x</div>
                  <div id="b-and-x" class="b" data-x="1">b and x</div>
                  <div id="b-and-d" class="b d">b and d</div>

                  <div id="card-only-a" class="card"><span class="a">A</span></div>
                  <div id="card-a-b" class="card"><span class="a">A</span><span class="b">B</span></div>
                  <div id="card-y-only" class="card"><span class="y">Y</span></div>
                  <div id="card-y-z" class="card"><span class="y">Y</span><span class="z">Z</span></div>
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
                    "https://is-has-conjunction.test/"
                )
                engine.replaceDocument(doc)
                engine.ensureLayoutSynced()

                val onlyA = doc.getElementById("only-a")!!
                val onlyX = doc.getElementById("only-x")!!
                val aAndX = doc.getElementById("a-and-x")!!
                val bAndX = doc.getElementById("b-and-x")!!
                val bAndD = doc.getElementById("b-and-d")!!

                expect(WebDomSelectorMatcher.matchesCompiled(onlyA, isRule)).toBe(false)
                expect(WebDomSelectorMatcher.matchesCompiled(onlyX, isRule)).toBe(false)
                expect(WebDomSelectorMatcher.matchesCompiled(aAndX, isRule)).toBe(true)
                expect(WebDomSelectorMatcher.matchesCompiled(bAndX, isRule)).toBe(true)

                expect(engine.cssResolver.resolveElementStyle(onlyA, 800, 600).authorStyle.color).toBe(null)
                expect(engine.cssResolver.resolveElementStyle(onlyX, 800, 600).authorStyle.color).toBe(null)
                expect(engine.cssResolver.resolveElementStyle(aAndX, 800, 600).authorStyle.color)
                    .toEqual(RgbaColor(0x33, 0x66, 0xCC, 255))
                expect(engine.cssResolver.resolveElementStyle(bAndX, 800, 600).authorStyle.zIndex).toBe(9)
                expect(engine.cssResolver.resolveElementStyle(bAndD, 800, 600).authorStyle.opacity).toBe(0.5f)
                expect(engine.cssResolver.resolveElementStyle(bAndD, 800, 600).authorStyle.color).toBe(null)

                val cardOnlyA = doc.getElementById("card-only-a")!!
                val cardAB = doc.getElementById("card-a-b")!!
                val cardYOnly = doc.getElementById("card-y-only")!!
                val cardYZ = doc.getElementById("card-y-z")!!

                expect(WebDomSelectorMatcher.matchesCompiled(cardOnlyA, hasRule)).toBe(false)
                expect(WebDomSelectorMatcher.matchesCompiled(cardAB, hasRule)).toBe(true)

                expect(engine.cssResolver.resolveElementStyle(cardOnlyA, 800, 600).authorStyle.position).toBe(null)
                expect(engine.cssResolver.resolveElementStyle(cardAB, 800, 600).authorStyle.position).toBe(CssPosition.RELATIVE)

                expect(engine.cssResolver.resolveElementStyle(cardYOnly, 800, 600).authorStyle.zIndex).toBe(null)
                expect(engine.cssResolver.resolveElementStyle(cardYZ, 800, 600).authorStyle.zIndex).toBe(21)
            } finally {
                engine.dispose()
            }
        }

        it("binaryCodecLosslesslyRoundTripsMultiGroupIsWhereHasCompounds") {
            val css = """
                .item:is(.alpha, .beta):is([data-state="active"]):where(.tile, .row):where([data-size="small"]):has(> .icon):has(> .label, > .badge) {
                    position: relative;
                    z-index: 33;
                }
            """.trimIndent()

            val compiled = WebCssStylesheetCompiler.compileStyleSheet(css)
            expect(compiled.rules.size).toBe(1)

            val originalCompound = compiled.rules.single().selectors.single().compounds.single()
            expect(originalCompound.isSelectorGroups.size).toBe(2)
            expect(originalCompound.whereSelectorGroups.size).toBe(2)
            expect(originalCompound.hasSelectorGroups.size).toBe(2)

            val encoded = WebCssBinaryCodec.encode(compiled)
            val decoded = WebCssBinaryCodec.decode(encoded)
            expect(decoded.rules).toEqual(compiled.rules)

            val decodedSelector = decoded.rules.single().selectors.single()
            val decodedCompound = decodedSelector.compounds.single()
            expect(decodedCompound.isSelectorGroups.size).toBe(2)
            expect(decodedCompound.isSelectorGroups[0].size).toBe(2)
            expect(decodedCompound.isSelectorGroups[1].size).toBe(1)
            expect(decodedCompound.whereSelectorGroups.size).toBe(2)
            expect(decodedCompound.whereSelectorGroups[0].size).toBe(2)
            expect(decodedCompound.whereSelectorGroups[1].size).toBe(1)
            expect(decodedCompound.hasSelectorGroups.size).toBe(2)
            expect(decodedCompound.hasSelectorGroups[0].size).toBe(1)
            expect(decodedCompound.hasSelectorGroups[1].size).toBe(2)

            val html = """
                <!DOCTYPE html>
                <html>
                <body>
                  <div id="match" class="item alpha row" data-state="active" data-size="small">
                    <span class="icon"></span><span class="badge">1</span>
                  </div>
                  <div id="missing-has-second" class="item alpha row" data-state="active" data-size="small">
                    <span class="icon"></span>
                  </div>
                  <div id="missing-where-second" class="item alpha row" data-state="active" data-size="large">
                    <span class="icon"></span><span class="label">L</span>
                  </div>
                </body>
                </html>
            """.trimIndent()
            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                "https://codec-conjunction.test/"
            )
            expect(WebDomSelectorMatcher.matchesCompiled(doc.getElementById("match")!!, decodedSelector)).toBe(true)
            expect(WebDomSelectorMatcher.matchesCompiled(doc.getElementById("missing-has-second")!!, decodedSelector)).toBe(false)
            expect(WebDomSelectorMatcher.matchesCompiled(doc.getElementById("missing-where-second")!!, decodedSelector)).toBe(false)
        }
    }
