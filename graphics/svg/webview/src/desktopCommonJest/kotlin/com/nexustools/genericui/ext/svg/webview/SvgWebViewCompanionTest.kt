package com.nexustools.genericui.ext.svg.webview

import com.nexustools.genericui.ext.svg.alien.SvgAlienExtension
import com.nexustools.genericui.ext.svg.alien.SvgAlienImpl
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.engine.WorkerPlatformServices
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.KNode
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.model.KNodeFsRmOptions
import kotlin.math.abs

private fun resolveSuite16HtmlPath(): String {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    val relativeCandidates = listOf(
        "src/desktopCommonJest/resources/webview-suite/16-images-svg-and-data-uris.html",
        "extensions/graphics/svg/webview/src/desktopCommonJest/resources/webview-suite/16-images-svg-and-data-uris.html",
        "build/processedResources/jvm/test/webview-suite/16-images-svg-and-data-uris.html"
    )
    var prefix = ""
    for (depth in 0 until 8) {
        for (rel in relativeCandidates) {
            val candidate = "$prefix$rel"
            if (KNode.fs.existsSync(candidate)) {
                return candidate
            }
        }
        prefix += "../"
    }
    error("Could not locate 16-images-svg-and-data-uris.html in desktopCommonTest resources")
}

private fun createTestWorkerRuntime(
    capabilities: WebViewResolvedCapabilities = WebViewResolvedCapabilities(),
    allowFileAccess: Boolean = false,
    jsErrors: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 1024,
        initialHeight = 768,
        enableJavaScript = true,
        allowFileAccess = allowFileAccess,
        capabilities = capabilities,
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val svgWebViewCompanionSuite: JestSuiteNode = jestSuite("SvgWebViewCompanionTest") {

    beforeEach {
        SvgWebViewExtension.register()
    }

    it("registers SvgWebViewFeaturePlugin and SvgAlienExtension idempotently") {
        expect(SvgWebViewExtension.isRegistered).toBe(true)
        expect(SvgAlienExtension.isRegistered).toBe(true)
        expect(WebViewFeaturePluginRegistry.find("genericui.svg")).toBe(SvgWebViewFeaturePlugin)

        SvgWebViewExtension.register()
        expect(WebViewFeaturePluginRegistry.all().count { it.pluginId == "genericui.svg" }).toBe(1)

        SvgWebViewFeaturePlugin.registerAlienExtensions()
        expect(SvgAlienExtension.isRegistered).toBe(true)
    }

    it("renders inline svg with CSS currentColor, cross-SVG use/symbol resolution, live mutation sync, and disposal") {
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
              <style>
                body { margin: 0; background: #ffffff; }
                .icon-host { color: #dc2626; }
                .icon-path { fill: currentColor; opacity: 0.9; }
              </style>
            </head>
            <body>
              <svg style="display:none"><defs><symbol id="tri-sym" viewBox="0 0 24 24"><path class="icon-path" d="M 0 0 L 24 0 L 24 24 L 0 24 Z" /></symbol></defs></svg>
              <svg id="inline-svg" class="icon-host" width="120" height="60" viewBox="0 0 120 60" xmlns="http://www.w3.org/2000/svg">
                <rect id="r1" x="0" y="0" width="60" height="60" fill="#22c55e" />
                <use id="u1" href="#tri-sym" x="60" y="0" width="60" height="60" />
              </svg>
            </body>
            </html>
        """.trimIndent()

        val engine = WebAlienDocumentEngine(
            initialWidth = 320,
            initialHeight = 200,
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_SVG to true),
            allowFileAccess = false
        )
        try {
            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                "https://svg-inline.test/"
            )
            engine.replaceDocument(doc)
            val tiles = engine.renderAndConsumeDirtyTiles(fullFrame = true)
            expect(tiles.isNotEmpty()).toBe(true)

            val svgEl = doc.getElementById("inline-svg")!!
            val impl = engine.getPluginAlienImpl(svgEl) as? SvgAlienImpl
            expect(impl).toBeNotNull()
            val backingSvg = WebSvgElementController.getBackingSvg(svgEl)
            expect(backingSvg).toBeNotNull()
            expect(backingSvg!!.defs.findById("tri-sym") != null).toBe(true)

            val svgRect = engine.computeDomRect(svgEl)
            expect(abs(svgRect.width - 120.0) < 0.5).toBe(true)
            expect(abs(svgRect.height - 60.0) < 0.5).toBe(true)

            val r1Rect = engine.computeDomRect(doc.getElementById("r1")!!)
            expect(abs(r1Rect.width - 60.0) < 0.5).toBe(true)

            // Green rect pixel at (20, 20) inside #inline-svg (#22c55e = 34, 197, 94)
            val greenPx = engine.session.offscreenBuffer.getPixel(
                svgRect.x.toInt() + 20,
                svgRect.y.toInt() + 20
            )
            expect(greenPx.g > 180 && greenPx.r < 60 && greenPx.b < 120).toBe(true)

            // Live mutation updates SVG scene & re-rasterizes on the same SvgAlienImpl instance
            doc.getElementById("r1")!!.setAttribute("fill", "#2563eb")
            engine.markDomTreeDirty()
            engine.renderAndConsumeDirtyTiles(fullFrame = true)
            expect(engine.getPluginAlienImpl(svgEl)).toBe(impl)
            val bluePx = engine.session.offscreenBuffer.getPixel(
                svgRect.x.toInt() + 20,
                svgRect.y.toInt() + 20
            )
            expect(bluePx.b > 200 && bluePx.r < 60).toBe(true)

            // Document disposal tears down SvgAlienImpl and clears element attachments
            engine.disposeDocumentResources()
            expect(impl!!.isDisposed).toBe(true)
            expect(WebSvgElementController.getBackingSvg(svgEl)).toBeNull()
            expect(engine.getPluginAlienImpl(svgEl)).toBeNull()
        } finally {
            engine.dispose()
        }
    }

    it("preserves HTML width/height attributes under display:block and resolves light-dark/var() CSS fill on inline svg") {
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
              <style>
                :root { --accent: rgb(110, 168, 254); color-scheme: dark; }
                body { margin: 0; background: #121212; }
                svg { display: block; }
                .letter { fill: light-dark(rgb(0, 0, 255), var(--accent)); }
              </style>
            </head>
            <body>
              <svg id="mdn-logo" width="83" height="24" viewBox="0 0 83 24" xmlns="http://www.w3.org/2000/svg">
                <title>MDN</title>
                <path class="letter" d="M0 0 H40 V24 H0 Z" />
              </svg>
            </body>
            </html>
        """.trimIndent()

        val engine = WebAlienDocumentEngine(
            initialWidth = 320,
            initialHeight = 120,
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_SVG to true),
            allowFileAccess = false
        )
        try {
            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                "https://svg-lightdark.test/"
            )
            engine.replaceDocument(doc)
            engine.renderAndConsumeDirtyTiles(fullFrame = true)

            val svgEl = doc.getElementById("mdn-logo")!!
            val impl = engine.getPluginAlienImpl(svgEl) as? SvgAlienImpl
            expect(impl).toBeNotNull()

            val svgRect = engine.computeDomRect(svgEl)
            expect(abs(svgRect.width - 83.0) < 0.5).toBe(true)
            expect(abs(svgRect.height - 24.0) < 0.5).toBe(true)
            expect(impl!!.renderedWidthPx).toEqual(83)
            expect(impl.renderedHeightPx).toEqual(24)

            val rasterBuf = impl.renderedBuffer
            expect(rasterBuf).toBeNotNull()
            val filledPx = rasterBuf!!.getPixel(20, 12)
            expect(filledPx.a > 240).toBe(true)
            expect(filledPx.r in 100..120 && filledPx.g in 158..178 && filledPx.b >= 244).toBe(true)
            expect(rasterBuf.getPixel(60, 12).a).toEqual(0)

            val canvasPx = engine.session.offscreenBuffer.getPixel(
                svgRect.x.toInt() + 20,
                svgRect.y.toInt() + 12
            )
            expect(canvasPx.r in 100..120 && canvasPx.g in 158..178 && canvasPx.b >= 244).toBe(true)
        } finally {
            engine.dispose()
        }
    }

    it("decodes img src=*.svg and SVG data URIs via decodeCustomImageBytes and renders pixels") {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val base = WorkerPlatformServices.createCacheDirectory("GenericUI", "svg-webview-test")
        base.ensureDirectoryExists()
        val tempDir = KNode.fs.mkdtempSync("${base.directoryPath.trimEnd('/', '\\')}${base.fileSeparator}svgimg-")
        val svgFilePath = "${tempDir.trimEnd('/', '\\')}${base.fileSeparator}sample-icon.svg"
        val svgMarkup = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"32\" height=\"24\"><rect width=\"32\" height=\"24\" fill=\"#22c55e\"/></svg>"
        KNode.fs.writeFileSync(svgFilePath, KNodeBuffer.wrap(svgMarkup.encodeToByteArray()))

        val svgDataUri = DataUrlCodec.encodeUtf8Text(
            "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"20\" height=\"10\"><rect width=\"20\" height=\"10\" fill=\"#ef4444\"/></svg>",
            "image/svg+xml"
        )
        val fileUri = if (svgFilePath.startsWith("/")) {
            "file://$svgFilePath"
        } else {
            "file:///${svgFilePath.replace('\\', '/')}"
        }

        val imageEvents = ArrayList<Pair<String, String>>()
        val engine = WebAlienDocumentEngine(
            initialWidth = 320,
            initialHeight = 200,
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_SVG to true),
            allowFileAccess = true
        )
        engine.onImageEvent = { el, evt -> imageEvents.add(el.id to evt) }
        try {
            // Direct SPI decode checks (mime, .svg extension, raw bytes sniffing, and non-SVG rejection)
            val decodedByMime = SvgWebViewFeaturePlugin.decodeCustomImageBytes(
                bytes = svgMarkup.encodeToByteArray(),
                mimeType = "image/svg+xml",
                src = "data:image/svg+xml,...",
                engine = engine
            )
            expect(decodedByMime).toBeNotNull()
            expect(decodedByMime!!.width).toEqual(32)
            expect(decodedByMime.height).toEqual(24)

            val decodedByExt = SvgWebViewFeaturePlugin.decodeCustomImageBytes(
                bytes = svgMarkup.encodeToByteArray(),
                mimeType = "application/octet-stream",
                src = "https://cdn.test/icon.svg?v=2",
                engine = engine
            )
            expect(decodedByExt).toBeNotNull()
            expect(decodedByExt!!.width).toEqual(32)

            val decodedXmlBytes = SvgWebViewFeaturePlugin.decodeCustomImageBytes(
                bytes = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>$svgMarkup".encodeToByteArray(),
                mimeType = "application/octet-stream",
                src = "https://cdn.test/asset",
                engine = engine
            )
            expect(decodedXmlBytes).toBeNotNull()
            expect(decodedXmlBytes!!.height).toEqual(24)

            val nonSvg = SvgWebViewFeaturePlugin.decodeCustomImageBytes(
                bytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47),
                mimeType = "image/png",
                src = "photo.png",
                engine = engine
            )
            expect(nonSvg).toBeNull()

            // Full DOM <img> loading for both *.svg file URI and SVG data URI
            val html = """
                <!DOCTYPE html>
                <html>
                <body style="margin:0;">
                  <img id="file-svg-img" src="$fileUri" style="width:32px;height:24px;display:block;" />
                  <img id="data-svg-img" src="$svgDataUri" style="width:20px;height:10px;display:block;" />
                </body>
                </html>
            """.trimIndent()
            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                "https://img-svg.test/"
            )
            engine.replaceDocument(doc)
            engine.renderAndConsumeDirtyTiles(fullFrame = true)

            expect(imageEvents.any { it.first == "file-svg-img" && it.second == "load" }).toBe(true)
            expect(imageEvents.any { it.first == "data-svg-img" && it.second == "load" }).toBe(true)

            val fileBuf = engine.resolveCanvasBackingBuffer(doc.getElementById("file-svg-img")!!)
            expect(fileBuf).toBeNotNull()
            expect(fileBuf!!.width).toEqual(32)
            expect(fileBuf.height).toEqual(24)

            val dataBuf = engine.resolveCanvasBackingBuffer(doc.getElementById("data-svg-img")!!)
            expect(dataBuf).toBeNotNull()
            expect(dataBuf!!.width).toEqual(20)
            expect(dataBuf.height).toEqual(10)

            val greenPx = engine.session.offscreenBuffer.getPixel(16, 12)
            expect(greenPx.g > 180 && greenPx.r < 60).toBe(true)
            val redPx = engine.session.offscreenBuffer.getPixel(10, 29)
            expect(redPx.r > 200 && redPx.g < 80).toBe(true)
        } finally {
            engine.dispose()
            KNode.fs.rmSync(tempDir, KNodeFsRmOptions(recursive = true, force = true))
        }
    }

    it("gates inline svg and img svg decoding when capabilities.svg is false") {
        val svgDataUri = DataUrlCodec.encodeUtf8Text(
            "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"24\" height=\"24\"><rect width=\"24\" height=\"24\" fill=\"#22c55e\"/></svg>",
            "image/svg+xml"
        )
        val html = """
            <!DOCTYPE html>
            <html>
            <body>
              <svg id="blocked-svg" width="80" height="40"><rect width="80" height="40" fill="#ef4444" /></svg>
              <img id="blocked-img" src="$svgDataUri" />
            </body>
            </html>
        """.trimIndent()

        val imageEvents = ArrayList<Pair<String, String>>()
        val engine = WebAlienDocumentEngine(
            initialWidth = 320,
            initialHeight = 200,
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_SVG to false),
            allowFileAccess = false
        )
        engine.onImageEvent = { el, evt -> imageEvents.add(el.id to evt) }
        try {
            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                "https://svg-gated.test/"
            )
            engine.replaceDocument(doc)
            engine.renderAndConsumeDirtyTiles(fullFrame = true)

            val svgEl = doc.getElementById("blocked-svg")!!
            expect(engine.getPluginAlienImpl(svgEl)).toBeNull()
            expect(WebSvgElementController.getBackingSvg(svgEl)).toBeNull()

            val decoded = SvgWebViewFeaturePlugin.decodeCustomImageBytes(
                bytes = "<svg width=\"10\" height=\"10\"></svg>".encodeToByteArray(),
                mimeType = "image/svg+xml",
                src = "blocked.svg",
                engine = engine
            )
            expect(decoded).toBeNull()
            expect(engine.resolveCanvasBackingBuffer(doc.getElementById("blocked-img")!!)).toBeNull()
            expect(imageEvents.any { it.first == "blocked-img" && it.second == "error" }).toBe(true)
        } finally {
            engine.dispose()
        }
    }

    it("passes webview suite 16-images-svg-and-data-uris.html end-to-end with SvgWebViewExtension registered", timeoutMs = 60_000L) {
        val suitePath = resolveSuite16HtmlPath()
        val html = KNode.fs.readFileSync(suitePath).toByteArray().decodeToString()
        val jsErrors = ArrayList<String>()
        val runtime = createTestWorkerRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_SVG to true),
            allowFileAccess = false,
            jsErrors = jsErrors
        )
        try {
            runtime.loadHtml(html, "https://suite16.test/16-images-svg-and-data-uris.html")

            var summaryLine: String? = null
            val probeExpr =
                "(function () {" +
                    " var s = window.__suiteSummary;" +
                    " if (!s) return '';" +
                    " return s.passed + '|' + s.total + '|' + s.failed + '|' + JSON.stringify(s.failures || []);" +
                    "})();"

            for (attempt in 0 until 80) {
                val out = runtime.evaluateJavaScript(probeExpr).second
                if (!out.isNullOrBlank()) {
                    summaryLine = out
                    break
                }
                runtime.stepPeriodicTick(50f)
            }

            expect(jsErrors).toEqual(emptyList<String>())
            expect(summaryLine).toBeNotNull()
            val parts = summaryLine!!.split('|', limit = 4)
            expect(parts.size >= 3).toBe(true)
            val passed = parts[0].toInt()
            val total = parts[1].toInt()
            val failed = parts[2].toInt()
            val failures = parts.getOrElse(3) { "[]" }
            expect(total).toEqual(3)
            if (failed != 0) {
                throw AssertionError("Suite 16 had $failed/$total failure(s): $failures")
            }
            expect(passed).toEqual(total)

            val svgStage = runtime.engine.document.getElementById("svg-stage")!!
            expect(runtime.engine.getPluginAlienImpl(svgStage) is SvgAlienImpl).toBe(true)
            expect(WebSvgElementController.getBackingSvg(svgStage)).toBeNotNull()
        } finally {
            runtime.dispose()
        }
    }
}
