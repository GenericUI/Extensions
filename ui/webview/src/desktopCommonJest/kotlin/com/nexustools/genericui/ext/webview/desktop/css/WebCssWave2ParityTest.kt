package com.nexustools.genericui.ext.webview.desktop.css

import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssListStyleType
import com.nexustools.genericui.ext.webview.desktop.css.cache.WebCssBinaryCodec
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomSelectorMatcher
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssGridTrackSize
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.abs
import kotlin.time.TimeSource

@JestSuite
val webCssWave2ParitySuite: JestSuiteNode = jestSuite("WebCssWave2ParityTest") {

    it("matchesCssSyntaxL3EscapedIdentifiersAcrossCompilerMatcherAndBinaryCodec") {
        val css = """
            .\32 xl\:container { max-width: 1536px; }
            .md\:flex-row { display: flex; flex-direction: row; }
            .lg\:d-none { display: none; }
            .sm\:hidden { visibility: hidden; }
            .dark\:block:where(.dark, .dark *) { display: block; }
            .\@container\/main { container-type: inline-size; }
            .lg\:grid-cols-\[2\.5rem_auto\] { display: grid; grid-template-columns: 40px auto; }
            .\[\&_svg\]\:pointer-events-none { pointer-events: none; }
            .w-\[calc\(100\%-2rem\)\] { width: calc(100% - 2rem); }
            .before\:\{ { opacity: 0.5; }
        """.trimIndent()

        val compiled = WebCssStylesheetCompiler.compileStyleSheet(css)
        expect(compiled.rules.size).toBe(10)

        // Binary codec round-trip and rejection of v1 payload
        val encoded = WebCssBinaryCodec.encode(compiled)
        expect(WebCssBinaryCodec.FORMAT_VERSION >= 2).toBe(true)
        val decoded = WebCssBinaryCodec.decode(encoded)
        expect(decoded.rules.size).toBe(10)
        val v1Bytes = encoded.copyOf().also { it[4] = 1.toByte() }
        expect(WebCssBinaryCodec.decodeOrNull(v1Bytes)).toBe(null)

        val html = """
            <!DOCTYPE html>
            <html class="dark">
            <head><style>$css</style></head>
            <body>
              <div id="el-2xl" class="2xl:container"></div>
              <div id="el-md" class="md:flex-row"></div>
              <div id="el-lg" class="lg:d-none"></div>
              <div id="el-sm" class="sm:hidden"></div>
              <div id="el-dark" class="dark:block"></div>
              <div id="el-at" class="@container/main"></div>
              <div id="el-grid" class="lg:grid-cols-[2.5rem_auto]"></div>
              <div id="el-svg" class="[&_svg]:pointer-events-none"></div>
              <div id="el-calc" class="w-[calc(100%-2rem)]"></div>
              <div id="el-brace" class="before:{"></div>
            </body>
            </html>
        """.trimIndent()

        val engine = WebAlienDocumentEngine(
            initialWidth = 1280,
            initialHeight = 800,
            capabilities = WebViewResolvedCapabilities(),
            allowFileAccess = false
        )
        try {
            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                "https://escaped.test/"
            )
            engine.replaceDocument(doc)
            engine.ensureLayoutSynced()

            expect(WebDomSelectorMatcher.matches(doc.getElementById("el-2xl")!!, """.\32 xl\:container""")).toBe(true)
            expect(WebDomSelectorMatcher.matches(doc.getElementById("el-md")!!, """.md\:flex-row""")).toBe(true)
            expect(WebDomSelectorMatcher.matches(doc.getElementById("el-lg")!!, """.lg\:d-none""")).toBe(true)
            expect(WebDomSelectorMatcher.matches(doc.getElementById("el-sm")!!, """.sm\:hidden""")).toBe(true)
            expect(WebDomSelectorMatcher.matches(doc.getElementById("el-dark")!!, """.dark\:block:where(.dark, .dark *)""")).toBe(true)
            expect(WebDomSelectorMatcher.matches(doc.getElementById("el-at")!!, """.\@container\/main""")).toBe(true)
            expect(WebDomSelectorMatcher.matches(doc.getElementById("el-grid")!!, """.lg\:grid-cols-\[2\.5rem_auto\]""")).toBe(true)
            expect(WebDomSelectorMatcher.matches(doc.getElementById("el-svg")!!, """.\[\&_svg\]\:pointer-events-none""")).toBe(true)
            expect(WebDomSelectorMatcher.matches(doc.getElementById("el-calc")!!, """.w-\[calc\(100\%-2rem\)\]""")).toBe(true)
            expect(WebDomSelectorMatcher.matches(doc.getElementById("el-brace")!!, """.before\:\{""")).toBe(true)

            expect(engine.getComputedStyleMap(doc.getElementById("el-2xl")!!)["max-width"]).toBe("1536px")
            expect(engine.getComputedStyleMap(doc.getElementById("el-md")!!)["display"]).toBe("flex")
            expect(engine.getComputedStyleMap(doc.getElementById("el-md")!!)["flex-direction"]).toBe("row")
            expect(engine.getComputedStyleMap(doc.getElementById("el-lg")!!)["display"]).toBe("none")
            expect(engine.getComputedStyleMap(doc.getElementById("el-sm")!!)["visibility"]).toBe("hidden")
            expect(engine.getComputedStyleMap(doc.getElementById("el-dark")!!)["display"]).toBe("block")
            expect(engine.getComputedStyleMap(doc.getElementById("el-at")!!)["container-type"]).toBe("inline-size")
            expect(engine.getComputedStyleMap(doc.getElementById("el-svg")!!)["pointer-events"]).toBe("none")
            expect(engine.getComputedStyleMap(doc.getElementById("el-brace")!!)["opacity"]).toBe("0.5")
            val gridResolved = engine.cssResolver.resolveElementStyle(doc.getElementById("el-grid")!!, 1280, 800)
            expect(gridResolved.mergedStyle.gridTemplateColumns?.tracks?.size).toBe(2)
        } finally {
            engine.dispose()
        }
    }

    it("resolvesInitialUnsetInheritTransparentBackgroundAndBorderNoneOnButtons") {
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
              <style>
                .menu__tab-button {
                  background-color: initial;
                  border: none;
                }
                .inherited-btn {
                  background-color: inherit;
                  border: inherit;
                }
                .unset-btn {
                  background-color: unset;
                  border-style: initial;
                }
              </style>
            </head>
            <body>
              <div id="wrap">
                <button id="btn-initial" class="menu__tab-button">Docs</button>
                <button id="btn-inherit" class="inherited-btn">API</button>
                <button id="btn-unset" class="unset-btn">Blog</button>
                <button id="btn-inline" style="background-color: initial; border: 0;">Inline</button>
              </div>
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
                "https://buttons.test/"
            )
            engine.replaceDocument(doc)
            engine.ensureLayoutSynced()

            val btnInitial = engine.cssResolver.resolveElementStyle(doc.getElementById("btn-initial")!!, 800, 600)
            expect(btnInitial.authorStyle.backgroundColor).toEqual(RgbaColor(0, 0, 0, 0))
            expect(btnInitial.mergedStyle.backgroundColor).toEqual(RgbaColor(0, 0, 0, 0))
            expect(btnInitial.authorStyle.borderStyle).toBe(CssBorderStyle.NONE)

            val btnInherit = engine.cssResolver.resolveElementStyle(doc.getElementById("btn-inherit")!!, 800, 600)
            expect(btnInherit.authorStyle.backgroundColor).toEqual(RgbaColor(0, 0, 0, 0))
            expect(btnInherit.mergedStyle.backgroundColor).toEqual(RgbaColor(0, 0, 0, 0))
            expect(btnInherit.authorStyle.borderStyle).toBe(CssBorderStyle.NONE)

            val btnUnset = engine.cssResolver.resolveElementStyle(doc.getElementById("btn-unset")!!, 800, 600)
            expect(btnUnset.authorStyle.backgroundColor).toEqual(RgbaColor(0, 0, 0, 0))
            expect(btnUnset.authorStyle.borderStyle).toBe(CssBorderStyle.NONE)

            val btnInline = engine.cssResolver.resolveElementStyle(doc.getElementById("btn-inline")!!, 800, 600)
            expect(btnInline.inlineStyle.backgroundColor).toEqual(RgbaColor(0, 0, 0, 0))
            expect(btnInline.inlineStyle.borderStyle).toBe(CssBorderStyle.NONE)
        } finally {
            engine.dispose()
        }
    }

    it("parsesEmptyStringListStyleTypeAsNone") {
        val css = """
            ul.empty-dq { list-style-type: ""; }
            ul.empty-sq { list-style-type: ''; }
            ol.shorthand-dq { list-style: ""; }
        """.trimIndent()
        val compiled = WebCssStylesheetCompiler.compileStyleSheet(css)
        expect(compiled.rules.size).toBe(3)
        expect(compiled.rules[0].staticStyle.listStyleType).toBe(CssListStyleType.NONE)
        expect(compiled.rules[1].staticStyle.listStyleType).toBe(CssListStyleType.NONE)
        expect(compiled.rules[2].staticStyle.listStyleType).toBe(CssListStyleType.NONE)
    }

    it("flattensDisplayContentsBoxesWhilePreservingCssInheritanceAndGridPlacement") {
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
              <style>
                .layout {
                  display: grid;
                  width: 600px;
                  grid-template-columns: 150px 1fr;
                  grid-template-rows: 40px 100px;
                  grid-template-areas: "header header" "nav body";
                }
                .layout__content {
                  display: contents;
                  color: #118844;
                }
                .layout__header { grid-area: header; }
                .layout__nav { grid-area: nav; }
                .layout__body { grid-area: body; }
              </style>
            </head>
            <body>
              <div id="grid" class="layout">
                <aside id="nav" class="layout__nav">Nav</aside>
                <div id="contents-wrap" class="layout__content">
                  <header id="hdr" class="layout__header">Header</header>
                  <main id="main" class="layout__body">Body</main>
                </div>
              </div>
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
                "https://contents.test/"
            )
            engine.replaceDocument(doc)
            engine.ensureLayoutSynced()

            val gridEl = doc.getElementById("grid")!!
            val wrapEl = doc.getElementById("contents-wrap")!!
            val hdrEl = doc.getElementById("hdr")!!
            val mainEl = doc.getElementById("main")!!

            expect(wrapEl.alienNode).toBe(null)
            val gridAlien = gridEl.alienNode!!
            expect(hdrEl.alienNode != null).toBe(true)
            expect(mainEl.alienNode != null).toBe(true)
            expect(gridAlien.children.any { it === hdrEl.alienNode }).toBe(true)
            expect(gridAlien.children.any { it === mainEl.alienNode }).toBe(true)

            // CSS color inherited through display: contents wrapper
            expect(engine.getComputedStyleMap(wrapEl)["display"]).toBe("contents")
            expect(engine.getComputedStyleMap(mainEl)["color"]).toBe("rgb(17, 136, 68)")

            // Grid children positioned into header & body rows
            val hdrRect = engine.computeDomRect(hdrEl)
            val mainRect = engine.computeDomRect(mainEl)
            expect(abs(hdrRect.width - 600.0) < 2.0).toBe(true)
            expect(mainRect.y >= hdrRect.bottom - 1.0).toBe(true)
            expect(mainRect.x >= 149.0).toBe(true)
        } finally {
            engine.dispose()
        }
    }

    it("evaluatesEmbeddedMathInMinmaxGridTracksAndMediaL4RangeCalcQueries") {
        val mediaExpr = "@media (width < calc(1rem * 2 + (15rem + 2rem) * 2 + 31rem))"
        // 2rem + 34rem + 31rem = 67rem = 1072px
        expect(WebCssMediaL4Evaluator.matches(mediaExpr, 1000, 800)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches(mediaExpr, 1280, 800)).toBe(false)

        val html = """
            <!DOCTYPE html>
            <html>
            <head>
              <style>
                :root {
                  --sidebar-w: 15rem;
                  --body-max: 52rem;
                  --layout-cols: minmax(0, 1fr) [left-start] minmax(0, var(--sidebar-w)) [left-end body-start] minmax(0, calc(var(--body-max) - 2 * 1rem)) [body-end] minmax(0, 1fr);
                }
                .grid-var {
                  display: grid;
                  grid-template-columns: var(--layout-cols);
                }
                .grid-direct {
                  display: grid;
                  grid-template-columns: minmax(0, calc(1rem * 2)) 1fr;
                }
                $mediaExpr {
                  .narrow-only { display: none; }
                }
              </style>
            </head>
            <body>
              <div id="gv" class="grid-var"></div>
              <div id="gd" class="grid-direct"></div>
              <div id="mq" class="narrow-only">MQ</div>
            </body>
            </html>
        """.trimIndent()

        val engine = WebAlienDocumentEngine(
            initialWidth = 1000,
            initialHeight = 800,
            capabilities = WebViewResolvedCapabilities(),
            allowFileAccess = false
        )
        try {
            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                "https://mathgrid.test/"
            )
            engine.replaceDocument(doc)
            engine.ensureLayoutSynced()

            val gvStyle = engine.cssResolver.resolveElementStyle(doc.getElementById("gv")!!, 1000, 800)
            val gvTracks = gvStyle.mergedStyle.gridTemplateColumns?.tracks.orEmpty()
            expect(gvTracks.size).toBe(4)
            val bodyTrack = gvTracks[2] as CssGridTrackSize.MinMax
            expect(bodyTrack.max.resolvePx()).toBe(800f)

            val gdStyle = engine.cssResolver.resolveElementStyle(doc.getElementById("gd")!!, 1000, 800)
            val gdTracks = gdStyle.mergedStyle.gridTemplateColumns?.tracks.orEmpty()
            expect(gdTracks.size).toBe(2)
            expect((gdTracks[0] as CssGridTrackSize.MinMax).max.resolvePx()).toBe(32f)

            expect(engine.getComputedStyleMap(doc.getElementById("mq")!!)["display"]).toBe("none")

            engine.resizeViewport(1280, 800)
            engine.ensureLayoutSynced()
            expect(engine.getComputedStyleMap(doc.getElementById("mq")!!)["display"]).toBe("block")
        } finally {
            engine.dispose()
        }
    }

    it("sharesInheritedCustomPropertiesZeroCopyAcrossLargeDomTrees") {
        val varsCss = buildString {
            append("@property --non-inherited-x { syntax: \"<length>\"; inherits: false; initial-value: 4px; }\n")
            append(":root {\n")
            for (i in 0 until 1500) {
                append("  --p-$i: ${i}px;\n")
            }
            append("  --p-alias: var(--p-42);\n")
            append("}\n")
            append(".override { --non-inherited-x: 99px; }\n")
        }
        val bodyHtml = buildString {
            append("<div id=\"ov\" class=\"override\">")
            var closing = 0
            for (i in 0 until 200) {
                append("<div class=\"wrap-$i\">")
                closing++
                for (j in 0 until 9) {
                    append("<span id=\"leaf-${i}_$j\">x</span>")
                }
            }
            repeat(closing) { append("</div>") }
            append("</div>")
        }
        val html = "<!DOCTYPE html><html><head><style>$varsCss</style></head><body>$bodyHtml</body></html>"

        val engine = WebAlienDocumentEngine(
            initialWidth = 1024,
            initialHeight = 768,
            capabilities = WebViewResolvedCapabilities(),
            allowFileAccess = false
        )
        try {
            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                "https://perf.test/"
            )
            val start = TimeSource.Monotonic.markNow()
            engine.replaceDocument(doc)
            engine.ensureLayoutSynced()
            val elapsedMs = start.elapsedNow().inWholeMilliseconds

            expect(elapsedMs < 5000L).toBe(true)

            val ovEl = doc.getElementById("ov")!!
            val leaf0 = doc.getElementById("leaf-0_0")!!
            val leafLast = doc.getElementById("leaf-199_8")!!
            val ovResolved = engine.cssResolver.resolveElementStyle(ovEl, 1024, 768)
            val leaf0Resolved = engine.cssResolver.resolveElementStyle(leaf0, 1024, 768)
            val leafLastResolved = engine.cssResolver.resolveElementStyle(leafLast, 1024, 768)

            expect(ovResolved.resolvedCustomProperties["--p-alias"]).toBe("42px")
            expect(ovResolved.resolvedCustomProperties["--non-inherited-x"]).toBe("99px")
            expect(leaf0Resolved.resolvedCustomProperties["--p-1499"]).toBe("1499px")
            expect(leaf0Resolved.resolvedCustomProperties["--non-inherited-x"]).toBe("4px")
            expect(leafLastResolved.resolvedCustomProperties["--p-alias"]).toBe("42px")
            // Unmodified descendants share the exact same custom property map instance (zero-copy)
            expect(leaf0Resolved.resolvedCustomProperties === leafLastResolved.resolvedCustomProperties).toBe(true)
        } finally {
            engine.dispose()
        }
    }
}
