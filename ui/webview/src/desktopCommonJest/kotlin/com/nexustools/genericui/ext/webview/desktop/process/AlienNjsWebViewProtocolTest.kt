package com.nexustools.genericui.ext.webview.desktop.process

import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomSelectorMatcher
import com.nexustools.genericui.ext.webview.desktop.engine.WebCssCascadeResolver
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceLoader
import com.nexustools.genericui.ext.webview.desktop.engine.WorkerPlatformServices
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostFramebuffer
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewRuntimeConfigResolver
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val alienNjsWebViewProtocolSuite: JestSuiteNode = jestSuite("AlienNjsWebViewProtocolTest") {

    it("testHtml5ParserAndSelectorsAndCssCascade") {

        val html = """
            <!DOCTYPE html>
            <html>
            <head>
              <style>
                :root { --accent: rgb(16, 185, 129); }
                .card[data-kind^="pri"] > span.label:first-child {
                  color: var(--accent) !important;
                  width: calc(100px + 20px);
                }
                span.label { color: rgb(255, 0, 0); }
              </style>
            </head>
            <body>
              <div class="card" data-kind="primary">
                <span class="label">A &amp; B &lt;ok&gt;</span>
                <script>var rawCheck = 1 < 2 && 3 > 1;</script>
              </div>
              <svg width="20" height="20"><circle cx="10" cy="10" r="8" fill="#38bdf8"/></svg>
            </body>
            </html>
        """.trimIndent()
        val doc = WebDomHtmlParser.toWebDomDocument(DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS), "https://test.local/")
        expect(doc.doctype).toBeNotNull()
        val span = WebDomSelectorMatcher.querySelector(doc, ".card[data-kind^=\"pri\"] > span.label:first-child")
        expect(span).toBeNotNull(); if (span == null) throw AssertionError("Expected span to be non-null")
        expect(span.textContent).toEqual("A & B <ok>")
        val script = WebDomSelectorMatcher.querySelector(doc, "script")
        expect(script).toBeNotNull(); if (script == null) throw AssertionError("Expected script to be non-null")
        expect(script.textContent.contains("1 < 2 && 3 > 1")).toBe(true)
        val circle = WebDomSelectorMatcher.querySelector(doc, "circle")
        expect(circle).toBeNotNull(); if (circle == null) throw AssertionError("Expected circle to be non-null")
        expect(circle.namespaceURI).toEqual("http://www.w3.org/2000/svg")

        val resolver = WebCssCascadeResolver(
            WebResourceLoader(allowFileAccess = false)
        )
        resolver.rebuildFromDocument(doc, 1024, 768)
        val computed = resolver.computeStyle(span, doc, 1024, 768)
        expect(computed["color"]).toEqual("rgb(16, 185, 129)")
        expect(computed["width"]).toEqual("120px")

    }


    it("testRuntimeConfigResolverAndCapabilitiesPrecedence") {

        val prevBin = GenericUiExtensionRegistry.getExtensionProperty(
            WebViewRuntimeConfigResolver.KEY_DESKTOP_WORKER_BINARY_BASE_NAME
        )
        val prevWebgl = GenericUiExtensionRegistry.getExtensionProperty(
            WebViewRuntimeConfigResolver.KEY_CAP_WEBGL
        )
        val prevSvg = GenericUiExtensionRegistry.getExtensionProperty(
            WebViewRuntimeConfigResolver.KEY_CAP_SVG
        )
        GenericUiExtensionRegistry.setExtensionProperty(
            WebViewRuntimeConfigResolver.KEY_DESKTOP_WORKER_BINARY_BASE_NAME,
            "custom-wv-worker"
        )
        GenericUiExtensionRegistry.setExtensionProperty(
            WebViewRuntimeConfigResolver.KEY_CAP_WEBGL,
            false
        )
        GenericUiExtensionRegistry.setExtensionProperty(
            WebViewRuntimeConfigResolver.KEY_CAP_SVG,
            true
        )
        try {
            val resolvedDefault = WebViewRuntimeConfigResolver.resolve(WebViewConfig())
            expect(resolvedDefault.workerBinaryBaseName).toEqual("custom-wv-worker")
            expect(resolvedDefault.capabilities.isEnabled(WebViewCapabilities.FEATURE_WEBGL)).toBe(false)
            expect(resolvedDefault.capabilities.isEnabled(WebViewCapabilities.FEATURE_SVG)).toBe(true)

            val resolvedOverride = WebViewRuntimeConfigResolver.resolve(
                WebViewConfig(
                    capabilities = WebViewCapabilities.of(
                        WebViewCapabilities.FEATURE_WEBGL to true,
                        WebViewCapabilities.FEATURE_CANVAS2D to false
                    )
                )
            )
            expect(resolvedOverride.capabilities.isEnabled(WebViewCapabilities.FEATURE_WEBGL)).toBe(true)
            expect(resolvedOverride.capabilities.isEnabled(WebViewCapabilities.FEATURE_CANVAS2D)).toBe(false)
        } finally {
            GenericUiExtensionRegistry.setExtensionProperty(
                WebViewRuntimeConfigResolver.KEY_DESKTOP_WORKER_BINARY_BASE_NAME,
                prevBin
            )
            GenericUiExtensionRegistry.setExtensionProperty(WebViewRuntimeConfigResolver.KEY_CAP_WEBGL, prevWebgl)
            GenericUiExtensionRegistry.setExtensionProperty(WebViewRuntimeConfigResolver.KEY_CAP_SVG, prevSvg)
        }

    }


    it("resolves plugin-driven feature capability defaults and overrides", timeoutMs = 15_000L) {
        val plugin = object : com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePlugin {
            override val pluginId: String = "test.custom.plugin.cap"
            override val capabilityKey: String = "customExperimentalApi"
            override val defaultEnabled: Boolean = true
        }
        com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry.register(plugin)
        try {
            val resolvedDefault = WebViewRuntimeConfigResolver.resolve(WebViewConfig())
            expect(resolvedDefault.capabilities.isEnabled("customExperimentalApi")).toBe(true)
            expect(com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry.find("genericui.core.window")).toBeNotNull()
            expect(com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry.find("genericui.core.clipboard")).toBeNotNull()
            expect(com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry.find("genericui.core.filechooser")).toBeNotNull()

            val overridden = WebViewRuntimeConfigResolver.resolve(
                WebViewConfig(capabilities = WebViewCapabilities.of("customExperimentalApi" to false))
            )
            expect(overridden.capabilities.isEnabled("customExperimentalApi")).toBe(false)
        } finally {
            com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry.unregister("test.custom.plugin.cap")
        }
    }

    it("testFramebufferBinaryJsonTileCompositingAndResize", timeoutMs = 15_000L) {

        val fb = WebViewHostFramebuffer(initialWidth = 64, initialHeight = 64)
        expect(fb.frameSequence).toEqual(0L)
        val initialBgra = fb.copyBgraSnapshot()
        expect(initialBgra[3]).toEqual(0xFF.toByte())

        // Deliberately write non-opaque source alpha (0x44) to verify persistent BGRA forces opaque 0xFF
        val redTileBytes = ByteArray(16 * 16 * 4) { idx ->
            when (idx % 4) {
                0 -> 0xE0.toByte()
                1 -> 0x20.toByte()
                2 -> 0x40.toByte()
                else -> 0x44.toByte()
            }
        }
        val tile = BinaryValue.ofObject(
            linkedMapOf(
                "x" to BinaryValue.ofInt(8),
                "y" to BinaryValue.ofInt(8),
                "w" to BinaryValue.ofInt(16),
                "h" to BinaryValue.ofInt(16),
                "rgba" to BinaryValue.ofBytes(redTileBytes)
            )
        )
        fb.applyDirtyTiles(64, 64, 1L, listOf(tile))
        val seqAfterTile1 = fb.frameSequence
        expect(seqAfterTile1 > 0L).toBe(true)

        val rgba = fb.copyRgbaSnapshot()
        val off = (10 * 64 + 10) * 4
        expect(rgba[off]).toEqual(0xE0.toByte())
        expect(rgba[off + 1]).toEqual(0x20.toByte())
        expect(rgba[off + 2]).toEqual(0x40.toByte())
        expect(rgba[off + 3]).toEqual(0x44.toByte())

        val bgra = fb.copyBgraSnapshot()
        expect(bgra[off]).toEqual(0x40.toByte())
        expect(bgra[off + 1]).toEqual(0x20.toByte())
        expect(bgra[off + 2]).toEqual(0xE0.toByte())
        expect(bgra[off + 3]).toEqual(0xFF.toByte())

        val intoDst = ByteArray(64 * 64 * 4)
        expect(fb.copyBgraInto(intoDst)).toEqual(64 * 64 * 4)
        expect(intoDst[off]).toEqual(bgra[off])
        expect(intoDst[off + 3]).toEqual(0xFF.toByte())

        // Same or smaller frameSeq with non-empty tiles must still advance sequenceCounter
        fb.applyDirtyTiles(64, 64, 1L, listOf(tile))
        val seqAfterTile2 = fb.frameSequence
        expect(seqAfterTile2 > seqAfterTile1).toBe(true)

        fb.resize(128, 96)
        expect(fb.copySize()).toEqual(128 to 96)
        expect(fb.frameSequence > seqAfterTile2).toBe(true)
        val resized = fb.copyRgbaSnapshot()
        val offAfterResize = (10 * 128 + 10) * 4
        expect(resized[offAfterResize]).toEqual(0xE0.toByte())
        val resizedBgra = fb.copyBgraSnapshot()
        expect(resizedBgra[offAfterResize]).toEqual(0x40.toByte())
        expect(resizedBgra[offAfterResize + 3]).toEqual(0xFF.toByte())
        // Newly expanded blank pixel outside old bounds must be white opaque
        val expandedOff = (90 * 128 + 120) * 4
        expect(resizedBgra[expandedOff]).toEqual(0xFF.toByte())
        expect(resizedBgra[expandedOff + 3]).toEqual(0xFF.toByte())

    }
}
