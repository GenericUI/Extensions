package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.enums.css.CssListStyleType
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.css.WebCssMediaL4Evaluator
import com.nexustools.genericui.ext.webview.desktop.css.WebCssStylesheetCompiler
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssContentValue
import com.nexustools.genericui.style.gradient.Gradient.LinearGradient
import com.nexustools.genericui.style.gradient.Gradient.RadialGradient
import com.nexustools.genericui.style.gradient.Gradient.RadialGradientShape
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val webViewCssLevel3To5AndEngineSuite: JestSuiteNode = jestSuite("WebViewCssLevel3To5AndEngineTest") {

    it("strips CSS content alt text, decodes backslash hex escapes, and concatenates multi-string content", timeoutMs = 30_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val compiled = WebCssStylesheetCompiler.compileStyleSheet(
            """
            .zwsp::before { content: "\200b" / "(external)"; }
            .arrow::after { content: "\00a0\2192 " / "arrow"; }
            .escaped::before { content: "a\"b\\c" "d"; }
            """.trimIndent()
        )
        val zwspRule = compiled.rules.first { r -> r.selectors.any { it.rawSelectorText == ".zwsp::before" } }
        expect(zwspRule.staticStyle.content).toEqual(CssContentValue.Text("\u200B"))

        val arrowRule = compiled.rules.first { r -> r.selectors.any { it.rawSelectorText == ".arrow::after" } }
        expect(arrowRule.staticStyle.content).toEqual(CssContentValue.Text("\u00A0\u2192"))

        val escapedRule = compiled.rules.first { r -> r.selectors.any { it.rawSelectorText == ".escaped::before" } }
        expect(escapedRule.staticStyle.content).toEqual(CssContentValue.Text("a\"b\\cd"))

        val rt = WebViewWorkerRuntime(
            initialWidth = 480,
            initialHeight = 320,
            enableJavaScript = true,
            allowFileAccess = false,
            capabilities = WebViewResolvedCapabilities(),
            userAgentOverride = null,
            onConsoleMessage = { _, _, _, _ -> },
            onJavaScriptError = { err -> throw AssertionError("Unexpected JS error: $err") },
            onPageFinished = { _, _, _ -> },
            onWebMessageToHost = {},
            onHostBridgeCall = { _, _ -> "{}" },
            njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
        )
        try {
            rt.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                  <style>
                    a.ext::before { content: "\200b" / "(external)"; }
                    a.ext::after { content: " [" attr(href) "]" / "(link)"; }
                  </style>
                </head>
                <body><a id="lnk" class="ext" href="https://example.test">Go</a></body>
                </html>
                """.trimIndent(),
                "https://content.example.test/"
            )
            rt.renderDirtyTiles()
            val doc = rt.engine.document
            val lnk = doc.getElementById("lnk")!!
            val beforeResolved = rt.engine.cssResolver.resolveElementStyle(lnk, 480, 320, pseudoElement = "before")
            val afterResolved = rt.engine.cssResolver.resolveElementStyle(lnk, 480, 320, pseudoElement = "after")
            expect(beforeResolved.mergedStyle.content).toEqual(CssContentValue.Text("\u200B"))
            expect(afterResolved.mergedStyle.content).toEqual(CssContentValue.Text(" [https://example.test]"))
        } finally {
            rt.dispose()
        }
    }

    it("evaluates CSS Color 4/5 oklch, oklab, color-mix across color spaces, currentColor, vars, and light-dark", timeoutMs = 30_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        expect(WebCssStylesheetCompiler.parseCssColor("oklab(0 0 0)")).toEqual(RgbaColor(0, 0, 0, 255))
        expect(WebCssStylesheetCompiler.parseCssColor("oklab(1 0 0)")).toEqual(RgbaColor(255, 255, 255, 255))
        expect(WebCssStylesheetCompiler.parseCssColor("rgb(10 20 30 / 50%)")).toEqual(RgbaColor(10, 20, 30, 128))
        expect(WebCssStylesheetCompiler.parseCssColor("hsl(120deg 100% 50% / 0.5)")).toEqual(RgbaColor(0, 255, 0, 128))

        val oklabMix = WebCssStylesheetCompiler.parseCssColor("color-mix(in oklab, #ff0000 50%, #0000ff 50%)")
        val srgbMix = WebCssStylesheetCompiler.parseCssColor("color-mix(in srgb, #ff0000 50%, #0000ff 50%)")
        val oklchMix = WebCssStylesheetCompiler.parseCssColor("color-mix(in oklch, oklch(0.6 0.2 30deg) 60%, transparent)")
        expect(oklabMix != null).toBe(true)
        expect(srgbMix).toEqual(RgbaColor(128, 0, 128, 255))
        expect(oklabMix != srgbMix).toBe(true)
        expect(oklchMix != null && oklchMix.a in 150..156).toBe(true)

        val rt = WebViewWorkerRuntime(
            initialWidth = 400,
            initialHeight = 300,
            enableJavaScript = true,
            allowFileAccess = false,
            capabilities = WebViewResolvedCapabilities(),
            userAgentOverride = null,
            onConsoleMessage = { _, _, _, _ -> },
            onJavaScriptError = { err -> throw AssertionError("Unexpected JS error: $err") },
            onPageFinished = { _, _, _ -> },
            onWebMessageToHost = {},
            onHostBridgeCall = { _, _ -> "{}" },
            njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
            initialPrefersDark = true
        )
        try {
            rt.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                  <style>
                    :root {
                      color-scheme: light dark;
                      --light-accent: oklch(0.5 0.2 250deg);
                      --dark-accent: oklch(0.8 0.15 200deg);
                    }
                    #box {
                      color: rgb(200 40 40);
                      background-color: color-mix(in srgb, currentColor 50%, transparent);
                      border-color: light-dark(var(--light-accent), var(--dark-accent));
                    }
                  </style>
                </head>
                <body><div id="box">Color</div></body>
                </html>
                """.trimIndent(),
                "https://color.example.test/"
            )
            rt.renderDirtyTiles()
            val box = rt.engine.document.getElementById("box")!!
            val resolvedDark = rt.engine.cssResolver.resolveElementStyle(box, 400, 300)
            expect(resolvedDark.mergedStyle.backgroundColor).toEqual(RgbaColor(200, 40, 40, 128))
            expect(resolvedDark.mergedStyle.borderColor)
                .toEqual(WebCssStylesheetCompiler.parseCssColor("oklch(0.8 0.15 200deg)"))

            rt.setPrefersDarkColorScheme(false)
            val resolvedLight = rt.engine.cssResolver.resolveElementStyle(box, 400, 300)
            expect(resolvedLight.mergedStyle.borderColor)
                .toEqual(WebCssStylesheetCompiler.parseCssColor("oklch(0.5 0.2 250deg)"))
        } finally {
            rt.dispose()
        }
    }

    it("flattens CSS Nesting L1 with nested @media and evaluates @media rem/em range queries") {
        expect(WebCssMediaL4Evaluator.matches("(width >= 40rem)", 640, 480)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(width >= 40rem)", 639, 480)).toBe(false)
        expect(WebCssMediaL4Evaluator.matches("(40rem <= width <= 80rem)", 960, 600)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(40rem <= width <= 80rem)", 1400, 600)).toBe(false)
        expect(WebCssMediaL4Evaluator.matches("(width < 30em)", 400, 300)).toBe(true)
        expect(WebCssMediaL4Evaluator.matches("(width > 30em)", 480, 300)).toBe(false)
        expect(WebCssMediaL4Evaluator.matches("((width >= 100rem) or (height >= 25rem))", 800, 400)).toBe(true)

        val compiled = WebCssStylesheetCompiler.compileStyleSheet(
            """
            #panel, .card {
              color: #111111;
              & .title { font-size: 20px; }
              &:hover { opacity: 0.9; }
              @media (40rem <= width <= 80rem) {
                background-color: #223344;
                & .badge { color: #ffffff; }
              }
            }
            """.trimIndent()
        )
        val nestedBadgeRule = compiled.rules.firstOrNull { r ->
            r.selectors.any { it.rawSelectorText.contains(".badge") }
        }
        expect(nestedBadgeRule != null).toBe(true)
        expect(nestedBadgeRule!!.mediaQuery?.rawHeader).toEqual("(40rem <= width <= 80rem)")
        // :is(#panel, .card) .badge retains #panel's ID specificity (1, 1, 0)
        expect(nestedBadgeRule.selectors.first().specificityIds).toEqual(1)
        expect(nestedBadgeRule.selectors.first().specificityAttrs).toEqual(1)

        val directMediaInRule = compiled.rules.firstOrNull { r ->
            r.mediaQuery?.rawHeader == "(40rem <= width <= 80rem)" &&
                r.staticStyle.backgroundColor == RgbaColor(0x22, 0x33, 0x44, 0xFF)
        }
        expect(directMediaInRule != null).toBe(true)
    }

    it("parses multi-layer background gradients, mask-image, zero-area clip, list-style none, and media/url link dedup", timeoutMs = 30_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val pngBytes = ImageLoader.encode(
            ImageBuffer(2, 2, PixelFormat.RGBA_8888, ImageColorSpace.SRGB, ByteArray(16) { 0xFF.toByte() }),
            ImageEncodeOptions(format = ImageFormat.PNG)
        )
        val maskDataUrl = DataUrlCodec.encodeBytes(pngBytes, "image/png")

        val engine = WebAlienDocumentEngine(initialWidth = 960, initialHeight = 640)
        val fetchedUrls = ArrayList<String>()
        engine.resourceLoader.customFetcher = { rawUrl, _ ->
            fetchedUrls.add(rawUrl)
            when {
                rawUrl.endsWith("/shared.css") -> WebResourceResult(
                    url = rawUrl,
                    status = 200,
                    statusText = "OK",
                    mimeType = "text/css",
                    bytes = ".dedup { padding-left: 14px; }".encodeToByteArray()
                )
                rawUrl.endsWith("/print.css") -> WebResourceResult(
                    url = rawUrl,
                    status = 200,
                    statusText = "OK",
                    mimeType = "text/css",
                    bytes = "body { color: red; }".encodeToByteArray()
                )
                else -> null
            }
        }
        try {
            val doc = engine.document
            doc.url = "https://site.example.test/page"
            val html = doc.createElement("html")
            val head = doc.createElement("head")
            val linkPrint = doc.createElement("link").apply {
                setAttribute("rel", "stylesheet")
                setAttribute("media", "print")
                setAttribute("href", "/print.css")
            }
            val linkShared1 = doc.createElement("link").apply {
                setAttribute("rel", "stylesheet")
                setAttribute("href", "/shared.css")
            }
            val linkShared2 = doc.createElement("link").apply {
                setAttribute("rel", "stylesheet")
                setAttribute("href", "https://site.example.test/shared.css")
            }
            val styleEl = doc.createElement("style").apply {
                textContent = """
                    :root { --accent: oklch(0.6 0.2 150deg); }
                    #multi {
                      background-image:
                        radial-gradient(circle closest-side at 20% 80%, var(--accent) 0%, transparent 100%),
                        linear-gradient(135deg, color-mix(in srgb, #ff0000 50%, #0000ff 50%), #000000),
                        repeating-linear-gradient(45deg, #111111 0px, #111111 10px, #222222 10px, #222222 20px);
                    }
                    #masked { mask-image: url("$maskDataUrl"); width: 24px; height: 24px; }
                    #pseudoHost::before { content: ""; -webkit-mask-image: url("$maskDataUrl"); width: 16px; height: 16px; }
                    #rectClip { position: absolute; clip: rect(0px, 0px, 0px, 0px); }
                    #insetClip { clip-path: inset(50%); }
                    #inset100 { clip-path: inset(100%); }
                    #visibleClip { clip-path: inset(10%); clip: rect(0px, 20px, 20px, 0px); }
                    ul.clean { list-style: outside none; }
                    li.direct { list-style: none; }
                """.trimIndent()
            }
            head.appendChild(linkPrint)
            head.appendChild(linkShared1)
            head.appendChild(linkShared2)
            head.appendChild(styleEl)

            val body = doc.createElement("body")
            val multi = doc.createElement("div").apply { id = "multi" }
            val masked = doc.createElement("div").apply { id = "masked" }
            val pseudoHost = doc.createElement("div").apply { id = "pseudoHost" }
            val rectClip = doc.createElement("span").apply { id = "rectClip" }
            val insetClip = doc.createElement("span").apply { id = "insetClip" }
            val inset100 = doc.createElement("span").apply { id = "inset100" }
            val visibleClip = doc.createElement("span").apply { id = "visibleClip" }
            val ulClean = doc.createElement("ul").apply { className = "clean" }
            val liInherited = doc.createElement("li").apply { id = "liInherited" }
            ulClean.appendChild(liInherited)
            val ulDefault = doc.createElement("ul")
            val liDirect = doc.createElement("li").apply { id = "liDirect"; className = "direct" }
            ulDefault.appendChild(liDirect)

            body.appendChild(multi)
            body.appendChild(masked)
            body.appendChild(pseudoHost)
            body.appendChild(rectClip)
            body.appendChild(insetClip)
            body.appendChild(inset100)
            body.appendChild(visibleClip)
            body.appendChild(ulClean)
            body.appendChild(ulDefault)
            html.appendChild(head)
            html.appendChild(body)
            doc.appendChild(html)

            engine.renderAndConsumeDirtyTiles(fullFrame = true)

            // 1. Stylesheet media="print" skipped & duplicate URL fetched only once
            expect(fetchedUrls.count { it.endsWith("/print.css") }).toEqual(0)
            expect(fetchedUrls.count { it.endsWith("/shared.css") }).toEqual(1)

            // 2. Multi-layer background gradients: primary preserved + extraBackgroundGradients in W3C order
            val multiNode = multi.alienNode!!
            val primaryGrad = multiNode.authorComputedStyle?.backgroundImage?.gradient as? RadialGradient
            expect(primaryGrad != null).toBe(true)
            expect(primaryGrad!!.shape).toEqual(RadialGradientShape.CIRCLE)
            expect(primaryGrad.centerX).toEqual(0.2f)
            expect(primaryGrad.centerY).toEqual(0.8f)
            expect(multiNode.extraBackgroundGradients.size).toEqual(2)
            expect((multiNode.extraBackgroundGradients[0] as LinearGradient).angleDegrees).toEqual(135f)
            expect((multiNode.extraBackgroundGradients[1] as LinearGradient).repeating).toBe(true)

            // 3. mask-image on both regular element and ::before pseudo-element
            expect(masked.alienNode!!.maskImageBuffer != null).toBe(true)
            val beforeNode = pseudoHost.alienNode!!.children.first { it.tagName == "::before" }
            expect(beforeNode.maskImageBuffer != null).toBe(true)

            // 4. Zero-area clipping detection
            expect(rectClip.alienNode!!.suppressVisualPaintForZeroClip).toBe(true)
            expect(insetClip.alienNode!!.suppressVisualPaintForZeroClip).toBe(true)
            expect(inset100.alienNode!!.suppressVisualPaintForZeroClip).toBe(true)
            expect(visibleClip.alienNode!!.suppressVisualPaintForZeroClip).toBe(false)

            // 5. list-style: none (both direct and inherited from ul)
            expect(liInherited.alienNode!!.authorComputedStyle?.listStyleType).toEqual(CssListStyleType.NONE)
            expect(liDirect.alienNode!!.authorComputedStyle?.listStyleType).toEqual(CssListStyleType.NONE)
        } finally {
            engine.dispose()
        }
    }
}
