package com.nexustools.genericui.ext.webview.desktop.css

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.bootstrap.TextOverflow
import com.nexustools.genericui.enums.bootstrap.TextTransform
import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.css.CssListStyleType
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.ext.webview.desktop.css.cache.WebCssBinaryCache
import com.nexustools.genericui.ext.webview.desktop.css.cache.WebCssBinaryCodec
import com.nexustools.genericui.ext.webview.desktop.css.cache.WebCssEnumSchemaHash
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.engine.WorkerPlatformServices
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssBackgroundImage
import com.nexustools.genericui.style.css.CssContentValue
import com.nexustools.genericui.style.css.CssCustomCursor
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.css.CssTransformOp
import com.nexustools.genericui.style.gradient.Gradient.GradientStop
import com.nexustools.genericui.style.gradient.Gradient.RadialGradient
import com.nexustools.genericui.style.gradient.Gradient.RadialGradientShape
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.KNode
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.model.KNodeFsRmOptions

@JestSuite
val webCssCompilerCascadeAndCodecDepthSuite: JestSuiteNode = jestSuite("WebCssCompilerCascadeAndCodecDepthTest") {

    fun withTempCssDir(block: (String) -> Unit) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val base = WorkerPlatformServices.createCacheDirectory("GenericUI", "webview-cache")
        base.ensureDirectoryExists()
        val prefix = "${base.directoryPath.trimEnd('/', '\\')}${base.fileSeparator}css-depth-"
        val tempDir = KNode.fs.mkdtempSync(prefix)
        try {
            block(tempDir)
        } finally {
            KNode.fs.rmSync(tempDir, KNodeFsRmOptions(recursive = true, force = true))
        }
    }

    it("compilesGradientsLogicalBordersFontSizesContentEscapesAndKeywordFallbacks") {
        val css = """
            > .leading-child { color: #112233; }
            .grad-variants {
                background:
                    repeating-linear-gradient(in oklch, 0.25turn, #ff0000 0%, #00ff00 50%),
                    radial-gradient(circle closest-side at top left, #111111, #eeeeee),
                    radial-gradient(ellipse closest-corner at right 10% bottom 20%, #222222, #dddddd),
                    radial-gradient(circle farthest-side at bottom, #333333, #cccccc),
                    linear-gradient(to bottom right, #444444, #bbbbbb)
                    no-repeat fixed / cover;
            }
            .grad-angles {
                background-image:
                    linear-gradient(100grad, #aa0000, #00aa00),
                    linear-gradient(1.5708rad, #0000aa, #aaaaaa),
                    linear-gradient(to top left, #123456, #654321),
                    repeating-radial-gradient(50% 50%, #ff00ff, #00ffff);
            }
            .bg-none { background: transparent; }
            .border-variants {
                border-style: solid dashed;
                border-color: #111111 #222222;
                border-inline-start: 2px solid #aa1111;
                border-inline-end: 3px dashed #11aa11;
                border-block-start: 4px dotted #1111aa;
                border-block-end: 5px double #aaaaaa;
                border-top: none;
                border-right: 1px solid #000000;
                border-bottom: 2px dashed #111111;
                border-left: 3px dotted #222222;
                outline: 1px solid #ff0000;
                list-style: decimal inside url("/bullet.png");
                z-index: auto;
                transition: none;
                width: min-content;
                min-width: max-content;
                max-width: fit-content;
                height: none;
                line-height: normal;
                opacity: calc(50% / 1);
            }
            .font-sizes {
                font-size: xx-small;
            }
            .font-xs { font-size: x-small; }
            .font-sm { font-size: small; }
            .font-md { font-size: medium; }
            .font-lg { font-size: large; }
            .font-xl { font-size: x-large; }
            .font-xxl { font-size: xx-large; }
            .font-smaller { font-size: smaller; }
            .font-larger { font-size: larger; }
            .content-attr::before {
                content: attr(data-badge) / "alt text";
            }
            .content-multi::after {
                content: "hello\20world" "!";
            }
            .place-single {
                place-items: center;
                place-self: stretch;
                place-content: space-between;
            }
            .mask-shorthand {
                mask: url("/mask.svg") no-repeat center;
                -webkit-mask: linear-gradient(to right, #000, transparent);
            }
        """.trimIndent()

        val sheet = WebCssStylesheetCompiler.compileStyleSheet(css, baseUrl = "https://css-depth.test/style.css")
        expect(sheet.rules.isNotEmpty()).toBe(true)

        val gradRule = sheet.rules.first { r -> r.selectors.any { it.rawSelectorText == ".grad-variants" } }
        expect(gradRule.staticStyle.backgroundImage?.layers?.size).toBe(5)

        val angleRule = sheet.rules.first { r -> r.selectors.any { it.rawSelectorText == ".grad-angles" } }
        expect(angleRule.staticStyle.backgroundImage?.layers?.size).toBe(4)

        val borderRule = sheet.rules.first { r -> r.selectors.any { it.rawSelectorText == ".border-variants" } }
        expect(borderRule.staticStyle.borderTopStyle).toBe(CssBorderStyle.NONE)
        expect(borderRule.staticStyle.borderRightStyle).toBe(CssBorderStyle.SOLID)
        expect(borderRule.staticStyle.borderBottomStyle).toBe(CssBorderStyle.DASHED)
        expect(borderRule.staticStyle.borderLeftStyle).toBe(CssBorderStyle.DOTTED)
        expect(borderRule.staticStyle.listStyleType).toBe(CssListStyleType.DECIMAL)
        expect(borderRule.staticStyle.zIndex).toBeNull()
        expect(borderRule.staticStyle.width).toBe(CssLength.MIN_CONTENT)
        expect(borderRule.staticStyle.minWidth).toBe(CssLength.MAX_CONTENT)
        expect(borderRule.staticStyle.maxWidth).toBe(CssLength.FIT_CONTENT)
        expect(borderRule.staticStyle.height).toBe(CssLength.NONE)

        val decodedEscape = WebCssStylesheetCompiler.decodeCssStringEscapes("a\\20 b\\000041c")
        expect(decodedEscape.contains("a b")).toBe(true)
        expect(WebCssStylesheetCompiler.stripContentAltText("\"ok\" / \"fallback\"")).toBe("\"ok\"")

        val withLeading = WebCssStylesheetCompiler.compileSelectorList("> span.item", allowLeadingCombinator = true)
        expect(withLeading.single().leadingCombinator).toBe('>')
    }

    it("cascadeResolverHandlesInitialUnsetRevertInheritLightDarkCurrentColorNonInheritedVarsAndComputedFormatting") {
        val prevFactory = GenericUI.activeFactory
        val engine = WebAlienDocumentEngine(800, 600, WebViewResolvedCapabilities())
        try {
            engine.prefersDarkColorScheme = true
            val html = """
                <!DOCTYPE html>
                <html>
                <head>
                  <style>
                    @property --local-accent {
                      syntax: "<color>";
                      inherits: false;
                      initial-value: #224466;
                    }
                    :root {
                      color-scheme: light dark;
                      --brand: #336699;
                      --local-accent: #991122;
                      font-size: 16px;
                    }
                    :is(#parent, .alt-parent) {
                      color: gold;
                      visibility: hidden;
                      opacity: 0.4;
                      background-color: coral;
                      border: 3px solid crimson;
                      font-family: "Inter", sans-serif;
                      font-weight: 600;
                      font-style: italic;
                      line-height: 1.5;
                      letter-spacing: 1px;
                      text-align: center;
                      text-decoration: underline;
                      text-transform: capitalize;
                      text-overflow: ellipsis;
                      white-space: nowrap;
                      word-break: break-word;
                      vertical-align: middle;
                      text-indent: 8px;
                      z-index: 7;
                      position: relative;
                      top: 4px; right: 6px; bottom: 8px; left: 10px;
                      min-width: 50px; max-width: 400px;
                      min-height: 20px; max-height: 300px;
                      margin: 5px 10px;
                      padding: 3px 6px;
                      border-radius: 6px;
                      background-image: linear-gradient(90deg, #111111, #eeeeee), url("/bg.png");
                    }
                    :where(.reset-all) {
                      visibility: initial;
                      opacity: initial;
                      background-color: initial;
                      background: initial;
                      border: initial;
                      border-style: initial;
                      border-top-style: initial;
                      border-right-style: initial;
                      border-bottom-style: initial;
                      border-left-style: initial;
                      border-top: initial;
                      border-right: initial;
                      border-bottom: initial;
                      border-left: initial;
                      border-width: initial;
                      border-top-width: initial;
                      border-right-width: initial;
                      border-bottom-width: initial;
                      border-left-width: initial;
                      color: unset;
                    }
                    .inherit-all {
                      background: inherit;
                      border: inherit;
                      border-top: inherit;
                      border-right: inherit;
                      border-bottom: inherit;
                      border-left: inherit;
                      border-radius: inherit;
                      color: light-dark(#111111, #fafafa);
                      border-color: currentColor;
                    }
                    .non-inherited-var {
                      color: var(--local-accent);
                    }
                    .empty-pseudo::after {
                      color: red;
                    }
                    .has-attr:where([data-tag]) {
                      display: block;
                    }
                  </style>
                </head>
                <body>
                  <div id="parent">
                    <div id="childReset" class="reset-all">reset</div>
                    <div id="childInherit" class="inherit-all">inherit</div>
                    <div id="childVar" class="non-inherited-var">var</div>
                    <div id="childPseudo" class="empty-pseudo has-attr" data-tag="x" style="border-color: currentColor; text-transform: lowercase; text-overflow: clip;">p</div>
                  </div>
                  <noscript id="ns">no script</noscript>
                </body>
                </html>
                """.trimIndent()
            engine.replaceDocument(
                WebDomHtmlParser.toWebDomDocument(
                    DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                    "https://cascade-depth.test/"
                )
            )
            engine.ensureLayoutSynced()

            val doc = engine.document
            val parentEl = doc.getElementById("parent")!!
            val resetEl = doc.getElementById("childReset")!!
            val inheritEl = doc.getElementById("childInherit")!!
            val varEl = doc.getElementById("childVar")!!
            val pseudoEl = doc.getElementById("childPseudo")!!
            val nsEl = doc.getElementById("ns")!!

            // Animated override deferral branch
            pseudoEl.animatedStyleOverrides["color"] = "var(--brand)"
            pseudoEl.animatedStyleOverrides["width"] = "calc(10px + 20px)"

            val parentComputed = engine.cssResolver.resolveComputedMap(parentEl, 800, 600)
            expect(parentComputed["z-index"]).toBe("7")
            expect(parentComputed["text-transform"]).toBe("capitalize")
            expect(parentComputed["text-overflow"]).toBe("ellipsis")
            expect(parentComputed["position"]).toBe(CssPosition.RELATIVE.cssValue)
            expect(parentComputed["background-image"]?.contains("url(")).toBe(true)

            val resetComputed = engine.cssResolver.resolveComputedMap(resetEl, 800, 600)
            expect(resetComputed["visibility"]).toBe("visible")
            expect(resetComputed["opacity"]).toBe("1")
            // color: unset is inherited -> inherits parent gold
            expect(resetComputed["color"]?.contains("255, 215, 0")).toBe(true)

            val inheritComputed = engine.cssResolver.resolveComputedMap(inheritEl, 800, 600)
            // light-dark(..., #fafafa) under prefersDarkColorScheme = true -> #fafafa (250, 250, 250)
            expect(inheritComputed["color"]?.contains("250, 250, 250")).toBe(true)

            val varComputed = engine.cssResolver.resolveComputedMap(varEl, 800, 600)
            // --local-accent has inherits:false so child gets initial-value #224466 (34, 68, 102)
            expect(varComputed["color"]?.contains("34, 68, 102")).toBe(true)

            val pseudoComputed = engine.cssResolver.resolveComputedMap(pseudoEl, 800, 600)
            expect(pseudoComputed["text-transform"]).toBe("lowercase")
            expect(pseudoComputed["text-overflow"]).toBe("clip")
            // Matching ::after without content produces a resolved style with null content;
            // an element with no matching ::after rule returns null from resolvePseudoElementStyleIfMatched and caches null.
            val emptyPseudoAfter = engine.cssResolver.resolvePseudoElementStyleIfMatched(pseudoEl, 800, 600, "after")
            expect(emptyPseudoAfter != null).toBe(true)
            expect(emptyPseudoAfter?.mergedStyle?.content).toBeNull()
            expect(engine.cssResolver.resolvePseudoElementStyleIfMatched(resetEl, 800, 600, "after")).toBeNull()
            expect(resetEl.cachedAfterPseudoValid).toBe(true)

            // <noscript> hidden when scriptingEnabled = true
            val nsStyle = engine.cssResolver.resolveElementStyle(nsEl, 800, 600)
            expect(nsStyle?.mergedStyle?.display?.cssValue).toBe("none")
        } finally {
            engine.dispose()
            GenericUI.activeFactory = prevFactory
        }
    }

    it("binaryCodecAndBinaryCacheCoverCustomCursorsRadialGradientsLayeredBgCountersAndEvictions") {
        val style = ComponentStyle().apply {
            backgroundImage = CssBackgroundImage.layered(
                listOf(
                    CssBackgroundImage(
                        gradient = RadialGradient(
                            centerX = 0.25f,
                            centerY = 0.75f,
                            radiusX = 0.5f,
                            radiusY = 0.4f,
                            shape = RadialGradientShape.CIRCLE,
                            stops = listOf(GradientStop(RgbaColor.RED, 0f), GradientStop(RgbaColor.GREEN, 1f)),
                            repeating = true
                        )
                    ),
                    CssBackgroundImage(urlOrPath = "https://cdn.test/overlay.png")
                )
            )
            transform = CssTransform(
                listOf(
                    CssTransformOp.Scale(1.25f, 0.75f),
                    CssTransformOp.Skew(CssLength.deg(10f), CssLength.deg(5f)),
                    CssTransformOp.Matrix(1f, 0.1f, 0.2f, 1f, 3f, 4f)
                )
            )
            cursor = CssCustomCursor(
                svgMarkup = "<svg/>",
                urlOrPath = "https://cdn.test/cur.svg",
                widthPx = 24,
                heightPx = 24,
                hotspotX = 2,
                hotspotY = 3,
                fallback = CssCursor.POINTER
            )
            content = CssContentValue.Counter("section", CssListStyleType.DECIMAL)
        }
        val sel = WebCssStylesheetCompiler.compileSelectorList("div.codec")
        val rule1 = WebCompiledRule(selectors = sel, staticStyle = style, layerName = "base", layerOrder = 1)
        val rule2 = WebCompiledRule(selectors = sel, staticStyle = style, layerName = "base", layerOrder = 1)
        val ruleDiff = WebCompiledRule(selectors = sel, staticStyle = style, layerName = "other", layerOrder = 2)
        expect(rule1 == rule2).toBe(true)
        expect(rule1.hashCode()).toBe(rule2.hashCode())
        expect(rule1 == ruleDiff).toBe(false)

        val sheet = WebCompiledStyleSheet(
            sourceUrl = "https://cdn.test/codec.css",
            sourceSha256Hex = WebCssEnumSchemaHash.sha256Hex("codec".encodeToByteArray()),
            rules = listOf(rule1)
        )
        val bytes = WebCssBinaryCodec.encode(sheet)
        val decoded = WebCssBinaryCodec.decode(bytes)
        expect(decoded.rules.single()).toEqual(rule1)
        expect(decoded.rules.single().staticStyle.backgroundImage?.layers?.size).toBe(2)

        // WebCssBinaryCache memory-only & disk L1 eviction + hash mismatch
        val memCache = WebCssBinaryCache(enableDiskPersistence = false, maxL1Entries = 1)
        expect(memCache.cacheDirectoryPath()).toBeNull()
        expect(memCache.getCachedHttpValidators("   ")).toBeNull()
        memCache.getOrCompile("https://mem.test/a.css", "a { color: red; }", etag = "\"e1\"")
        memCache.getOrCompile("https://mem.test/b.css", "b { color: blue; }")
        expect(memCache.evictions >= 1).toBe(true)
        memCache.resetStats()
        expect(memCache.l1Hits).toBe(0)
        expect(memCache.evictions).toBe(0)

        withTempCssDir { dir ->
            val diskCache = WebCssBinaryCache(customDiskCacheDir = dir, maxL1Entries = 1, maxDiskBytes = 4096L)
            diskCache.getOrCompile("https://disk.test/a.css", "a { color: red; }", etag = "\"e2\"")
            diskCache.clearMemoryCache()
            expect(diskCache.getCachedHttpValidators("https://disk.test/a.css")?.first).toBe("\"e2\"")
            // Changed CSS for same URL invalidates stale .guic on disk
            diskCache.getOrCompile("https://disk.test/a.css", "a { color: green; }")
            expect(diskCache.cssParseCount).toBe(2)
        }
    }
}
