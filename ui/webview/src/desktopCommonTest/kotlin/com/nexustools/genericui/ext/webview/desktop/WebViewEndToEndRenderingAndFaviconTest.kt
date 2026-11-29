package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.WebView
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.nativeimpl.media.WebViewNativeImpl
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val webViewEndToEndRenderingAndFaviconSuite: JestSuiteNode = jestSuite("WebViewEndToEndRenderingAndFaviconTest") {

    it("testCssVarsCalcAndBodyCanvasBackgroundRenderRealColoredPixels") {

        val html = """
            <!DOCTYPE html>
            <html>
            <head>
              <style>
                :root {
                  --page-bg: #0f172a;
                  --card-bg: #e11d48;
                  --box-w: calc(100px + 80px);
                  --box-h: calc(50px * 2);
                }
                body {
                  margin: 0;
                  background-color: var(--page-bg);
                }
                .panel {
                  width: var(--box-w);
                  height: var(--box-h);
                  background-color: var(--card-bg);
                }
              </style>
            </head>
            <body>
              <div class="panel"></div>
            </body>
            </html>
        """.trimIndent()

        val engine = WebAlienDocumentEngine(
            initialWidth = 320,
            initialHeight = 240,
            capabilities = WebViewResolvedCapabilities(),
            allowFileAccess = false
        )
        try {
            val doc = WebDomHtmlParser.toWebDomDocument(DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS), "https://css-vars.test/")
            engine.replaceDocument(doc)
            val tiles = engine.renderAndConsumeDirtyTiles(fullFrame = true)
            expect(tiles.isNotEmpty()).toBe(true)

            val buf = engine.session.offscreenBuffer
            // Pixel at (40, 40) inside .panel (#e11d48 = 225, 29, 72)
            val panelPx = buf.getPixel(40, 40)
            expect(panelPx.r).toEqual(225)
            expect(panelPx.g).toEqual(29)
            expect(panelPx.b).toEqual(72)

            // Pixel at (260, 200) on <body> canvas background (#0f172a = 15, 23, 42)
            val bgPx = buf.getPixel(260, 200)
            expect(bgPx.r).toEqual(15)
            expect(bgPx.g).toEqual(23)
            expect(bgPx.b).toEqual(42)
        } finally {
            engine.dispose()
        }

        // Also verify across isolated worker process IPC -> host framebuffer
        DesktopWebViewTestHarness.installProvider()
        val impl: WebViewNativeImpl<*> = DesktopWebViewTestHarness.createDirectWebViewImpl(
            WebViewConfig(enableJavaScript = true)
        )
        try {
            impl.resizeViewport(320, 240)
            impl.loadHtml(html, "https://css-vars-ipc.test/")
            val rgba = impl.captureViewportRgba()
            expect(rgba).toBeNotNull(); if (rgba == null) throw AssertionError("Expected rgba to be non-null")
            val (w, _) = impl.captureViewportSize()!!
            val panelOff = (40 * w + 40) * 4
            expect(rgba[panelOff].toInt() and 0xFF).toEqual(225)
            expect(rgba[panelOff + 1].toInt() and 0xFF).toEqual(29)
            expect(rgba[panelOff + 2].toInt() and 0xFF).toEqual(72)

            val bgOff = (200 * w + 260) * 4
            expect(rgba[bgOff].toInt() and 0xFF).toEqual(15)
            expect(rgba[bgOff + 1].toInt() and 0xFF).toEqual(23)
            expect(rgba[bgOff + 2].toInt() and 0xFF).toEqual(42)
        } finally {
            impl.dispose()
        }

    }


    it("testFaviconExtractionAndWebViewFaviconChangedCallback") {

        val engine = WebAlienDocumentEngine(
            initialWidth = 320,
            initialHeight = 240,
            capabilities = WebViewResolvedCapabilities(),
            allowFileAccess = false
        )
        try {
            // Prefers standard icon over apple-touch-icon and resolves against <base href>
            val docWithBase = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(
                    """
                    <html><head>
                      <base href="https://cdn.example.org/assets/">
                      <link rel="apple-touch-icon" href="touch.png">
                      <link rel="shortcut icon" href="favicon-32.png">
                    </head><body></body></html>
                    """.trimIndent(),
                    WebDomHtmlParser.HTML_OPTIONS
                ),
                "https://app.example.org/index.html"
            )
            engine.replaceDocument(docWithBase)
            expect(engine.extractFaviconUrl("https://app.example.org/index.html")).toEqual("https://cdn.example.org/assets/favicon-32.png")

            // Falls back to /favicon.ico for http(s) without <link>
            val docNoLink = WebDomHtmlParser.toWebDomDocument(DomHandler.parseDocument("<html><head><title>Plain</title></head><body>Hi</body></html>", WebDomHtmlParser.HTML_OPTIONS), "https://plain.example.com/sub/page?q=1")
            engine.replaceDocument(docNoLink)
            expect(engine.extractFaviconUrl("https://plain.example.com/sub/page?q=1")).toEqual("https://plain.example.com/favicon.ico")

            // Returns null for about:blank without <link>
            val docBlank = WebDomHtmlParser.toWebDomDocument(DomHandler.parseDocument("<html><head></head><body>Blank</body></html>", WebDomHtmlParser.HTML_OPTIONS), "about:blank")
            engine.replaceDocument(docBlank)
            expect(engine.extractFaviconUrl("about:blank")).toBeNull()
        } finally {
            engine.dispose()
        }

        // End-to-end WebView + worker process favicon pipeline including DOM <head> mutation
        DesktopWebViewTestHarness.installProvider()
        val webView = WebView(config = WebViewConfig(enableJavaScript = true))
        try {
            val faviconHistory = ArrayList<String?>()
            webView.onFaviconChanged = { url -> faviconHistory.add(url) }

            webView.loadHtml(
                "<html><head><link id='fav' rel='icon' href='/static/app.ico'></head><body>Hello</body></html>",
                "https://fav.example.org/home"
            )
            expect(webView.currentFaviconUrl).toEqual("https://fav.example.org/static/app.ico")
            expect(faviconHistory.lastOrNull()).toEqual("https://fav.example.org/static/app.ico")

            // Mutate <link href> dynamically via DOM JS
            var mutatedHref: String? = null
            webView.evaluateJavascript(
                "document.getElementById('fav').setAttribute('href', 'https://cdn.example.net/v2.png'); document.getElementById('fav').getAttribute('href');"
            ) { mutatedHref = it }
            expect(mutatedHref).toEqual("https://cdn.example.net/v2.png")
            expect(webView.currentFaviconUrl).toEqual("https://cdn.example.net/v2.png")
            expect(faviconHistory.lastOrNull()).toEqual("https://cdn.example.net/v2.png")

            // Fallback to /favicon.ico when no <link> exists
            webView.loadHtml("<html><head><title>NoIcon</title></head><body>Ok</body></html>", "https://nofav.example.com/docs/a")
            expect(webView.currentFaviconUrl).toEqual("https://nofav.example.com/favicon.ico")
            expect(faviconHistory.lastOrNull()).toEqual("https://nofav.example.com/favicon.ico")
        } finally {
            webView.dispose()
        }

    }


    it("testSpaCustomElementsTemplateHydrationNoscriptHidingAndErrorPage") {

        val progressiveFrames = ArrayList<Int>()
        val jsErrors = ArrayList<String>()
        val runtime = WebViewWorkerRuntime(
            initialWidth = 400,
            initialHeight = 300,
            enableJavaScript = true,
            allowFileAccess = false,
            capabilities = WebViewResolvedCapabilities(),
            userAgentOverride = null,
            onConsoleMessage = { _, _, _, _ -> },
            onJavaScriptError = { err -> jsErrors.add(err) },
            onPageFinished = { _, _, _ -> },
            onWebMessageToHost = {},
            onHostBridgeCall = { _, _ -> "{}" }
        )
        runtime.onProgressiveFrame = { tiles -> progressiveFrames.add(tiles.size) }

        try {
            val spaHtml = """
                <!DOCTYPE html>
                <html>
                <head>
                  <title>SPA App</title>
                  <style>
                    :root { --surface: #111827; --accent: #22c55e; }
                    body { margin: 0; background-color: var(--surface); }
                  </style>
                </head>
                <body>
                  <noscript><div id="ns" style="width:400px;height:300px;background-color:#ff0000;">Enable JS</div></noscript>
                  <template id="card-tpl">
                    <div class="banner" style="width:200px;height:100px;background-color:#22c55e;color:#052e16;">Hydrated</div>
                  </template>
                  <ytd-shell title="Initial"></ytd-shell>
                  <script id="boot-script">
                    window.__currentScriptId = document.currentScript ? document.currentScript.id : "";
                    window.__connectedCount = 0;
                    window.__attrChanges = [];
                    class YtdShell extends HTMLElement {
                      static get observedAttributes() { return ['title']; }
                      constructor() {
                        super();
                      }
                      connectedCallback() {
                        window.__connectedCount++;
                        var tpl = document.getElementById('card-tpl');
                        var frag = document.importNode(tpl.content, true);
                        this.appendChild(frag);
                      }
                      attributeChangedCallback(name, oldVal, newVal) {
                        window.__attrChanges.push(name + ':' + (oldVal || '') + '->' + (newVal || ''));
                      }
                    }
                    customElements.define('ytd-shell', YtdShell);
                    var el = document.querySelector('ytd-shell');
                    el.setAttribute('title', 'Updated');
                  </script>
                </body>
                </html>
            """.trimIndent()

            runtime.loadHtml(spaHtml, "https://spa.example/")
            expect(jsErrors.isEmpty()).toBe(true)
            expect(runtime.evaluateJavaScript("window.__currentScriptId").second).toEqual("boot-script")
            expect(runtime.evaluateJavaScript("String(window.__connectedCount)").second).toEqual("1")
            expect(runtime.evaluateJavaScript("window.__attrChanges.join(',')").second?.contains("title:Initial->Updated") == true).toBe(true)
            // Verify customElements.get & instantiated element
            expect(runtime.evaluateJavaScript("typeof customElements.get('ytd-shell') === 'function'").second).toEqual("true")
            expect(runtime.evaluateJavaScript("getComputedStyle(document.querySelector('noscript')).display").second).toEqual("none")

            val buf = runtime.engine.session.offscreenBuffer
            // Top-left (40, 40) was hydrated from <template> inside <ytd-shell>, NOT hidden by red <noscript> (#ff0000)
            val cardPx = buf.getPixel(40, 40)
            expect(cardPx.r).toEqual(34)
            expect(cardPx.g).toEqual(197)
            expect(cardPx.b).toEqual(94)

            // Outside card at (320, 220) shows dark surface #111827 (17, 24, 39)
            val bgPx = buf.getPixel(320, 220)
            expect(bgPx.r).toEqual(17)
            expect(bgPx.g).toEqual(24)
            expect(bgPx.b).toEqual(39)

            // Verify diagnostic error fallback page when loading missing local/invalid URL renders cleanly (not white)
            runtime.loadUrl("file:///nonexistent_genericui_webview_missing_12345.html")
            expect(runtime.currentTitle).toEqual("Page Load Error")
            expect(runtime.evaluateJavaScript("document.getElementById('gui-retry-btn').textContent").second).toEqual("Retry")
            val errRgba = runtime.engine.session.offscreenBuffer.bytes
            expect(errRgba.all { it == (-1).toByte() }).toBe(false)
        } finally {
            runtime.dispose()
        }

    }
}
