package com.nexustools.genericui.ext.webview.desktop.engine

import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.abs

@JestSuite
val webAlienDocumentEngineDepthSuite: JestSuiteNode = jestSuite("WebAlienDocumentEngineDepthTest") {

    it("testLayoutFlexGridPositioningZIndexOverflowScrollAndDirtyTiles") {
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
              <style>
                body { margin: 0; background: linear-gradient(to bottom, #000000, #111111); }
                .flex-row {
                  display: flex;
                  width: 300px;
                  height: 60px;
                  justify-content: space-between;
                  align-items: center;
                }
                .flex-item {
                  width: 80px;
                  height: 40px;
                  background-color: #ef4444;
                  border: 2px solid #ffffff;
                }
                .grid-box {
                  display: grid;
                  grid-template-columns: 100px 100px;
                  gap: 10px;
                  width: 210px;
                  height: 50px;
                }
                .grid-cell {
                  height: 50px;
                  background-color: #22c55e;
                }
                .stack-wrap {
                  position: relative;
                  width: 120px;
                  height: 80px;
                }
                .layer-low {
                  position: absolute;
                  left: 0; top: 0;
                  width: 80px; height: 80px;
                  z-index: 1;
                  background-color: #3b82f6;
                }
                .layer-high {
                  position: absolute;
                  left: 10px; top: 10px;
                  width: 60px; height: 60px;
                  z-index: 10;
                  background-color: #eab308;
                }
                .scroll-box {
                  width: 100px;
                  height: 40px;
                  overflow: auto;
                }
                .scroll-inner {
                  width: 240px;
                  height: 120px;
                  background-color: #a855f7;
                }
                .hidden-box {
                  display: none;
                  width: 50px;
                  height: 50px;
                }
                .pre-text {
                  white-space: pre;
                }
              </style>
            </head>
            <body>
              <div id="flex" class="flex-row">
                <div id="f1" class="flex-item">A</div>
                <div id="f2" class="flex-item">B</div>
              </div>
              <div id="grid" class="grid-box">
                <div id="g1" class="grid-cell">1</div>
                <div id="g2" class="grid-cell">2</div>
              </div>
              <div id="stack" class="stack-wrap">
                <div id="low" class="layer-low"></div>
                <div id="high" class="layer-high"></div>
              </div>
              <div id="scroller" class="scroll-box">
                <div id="s-in" class="scroll-inner"></div>
              </div>
              <div id="gone" class="hidden-box"></div>
              <pre id="pre" class="pre-text">line1
line2</pre>
            </body>
            </html>
        """.trimIndent()

        val engine = WebAlienDocumentEngine(
            initialWidth = 400,
            initialHeight = 320,
            capabilities = WebViewResolvedCapabilities(),
            allowFileAccess = false
        )
        try {
            val doc = WebDomHtmlParser.toWebDomDocument(DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS), "https://layout.test/")
            engine.replaceDocument(doc)
            val tiles = engine.renderAndConsumeDirtyTiles(fullFrame = true)
            expect(tiles.isNotEmpty()).toBe(true)
            expect(engine.frameSequence > 0L).toBe(true)

            val f1Rect = engine.computeDomRect(doc.getElementById("f1")!!)
            val f2Rect = engine.computeDomRect(doc.getElementById("f2")!!)
            expect(f1Rect.width).toEqual(84.0)
            expect(f2Rect.x > f1Rect.x).toBe(true)

            val g1Rect = engine.computeDomRect(doc.getElementById("g1")!!)
            val g2Rect = engine.computeDomRect(doc.getElementById("g2")!!)
            expect(g2Rect.x > g1Rect.x).toBe(true)

            val goneRect = engine.computeDomRect(doc.getElementById("gone")!!)
            expect(goneRect.width).toEqual(0.0)
            expect(goneRect.height).toEqual(0.0)

            // z-index paint & hitTest: (30, 140) hits .layer-high (#eab308 = 234, 179, 8)
            val highEl = doc.getElementById("high")!!
            val highRect = engine.computeDomRect(highEl)
            val hitX = highRect.x + highRect.width * 0.5
            val hitY = highRect.y + highRect.height * 0.5
            val hitTop = engine.hitTestElement(hitX, hitY)
            expect(hitTop === highEl).toBe(true)
            val hitChain = engine.hitTestElements(hitX, hitY)
            expect(hitChain.first() === highEl).toBe(true)
            expect(hitChain.any { it.id == "stack" }).toBe(true)

            val buf = engine.session.offscreenBuffer
            val px = buf.getPixel(hitX.toInt(), hitY.toInt())
            expect(px.r).toEqual(234)
            expect(px.g).toEqual(179)
            expect(px.b).toEqual(8)

            // Scroll offset propagation & viewport resize invalidation
            val scroller = doc.getElementById("scroller")!!
            scroller.scrollLeftPx = 25.0
            scroller.scrollTopPx = 15.0
            engine.markStyleAndDomDirty()
            engine.ensureLayoutSynced()
            expect(scroller.alienNode?.scrollOffsetX).toEqual(25)
            expect(scroller.alienNode?.scrollOffsetY).toEqual(15)

            engine.resizeViewport(500, 360)
            val resizedTiles = engine.renderAndConsumeDirtyTiles(deltaMs = 16f)
            expect(resizedTiles.isNotEmpty()).toBe(true)
            expect(engine.session.viewportWidth).toEqual(500)
            expect(engine.session.viewportHeight).toEqual(360)
        } finally {
            engine.dispose()
        }
    }

    it("testTransformsCanvas2DAndDataUrlExport") {
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
              <style>
                body { margin: 0; }
                .xform {
                  width: 100px;
                  height: 40px;
                  transform: translate(20px, 10px) scale(2, 1.5);
                }
              </style>
            </head>
            <body>
              <div id="xf" class="xform"></div>
              <canvas id="c2d" width="64" height="32"></canvas>
            </body>
            </html>
        """.trimIndent()

        val diagnostics = ArrayList<Pair<String, String>>()
        val engine = WebAlienDocumentEngine(
            initialWidth = 400,
            initialHeight = 300,
            capabilities = WebViewResolvedCapabilities(),
            allowFileAccess = false
        )
        engine.onDiagnosticMessage = { lvl, msg -> diagnostics.add(lvl to msg) }

        try {
            val doc = WebDomHtmlParser.toWebDomDocument(DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS), "https://svg-canvas.test/")
            engine.replaceDocument(doc)
            engine.ensureLayoutSynced()

            // CSS transform bounding rect (scale 2x1.5 on 100x40 -> 200x60)
            val xfRect = engine.computeDomRect(doc.getElementById("xf")!!)
            expect(abs(xfRect.width - 200.0) < 0.5).toBe(true)
            expect(abs(xfRect.height - 60.0) < 0.5).toBe(true)

            // Canvas2D context, drawing, backing buffer, and toDataURL (PNG + JPEG)
            val canvasEl = doc.getElementById("c2d")!!
            val ctx2d = engine.ensureCanvas2DContext(canvasEl)!!
            ctx2d.fillRect(0f, 0f, 64f, 32f)
            expect(engine.resolveCanvasBackingBuffer(canvasEl)?.width).toEqual(64)
            val pngUrl = engine.canvasToDataUrl(canvasEl, "image/png")
            expect(pngUrl.startsWith("data:image/png;base64,")).toBe(true)
            val jpgUrl = engine.canvasToDataUrl(canvasEl, "image/jpeg", 0.8f)
            expect(jpgUrl.startsWith("data:image/jpeg;base64,")).toBe(true)

            // Resize canvas element & verify surface resize
            canvasEl.setAttribute("width", "80")
            canvasEl.setAttribute("height", "40")
            engine.markStyleAndDomDirty()
            engine.ensureLayoutSynced()
            expect(engine.resolveCanvasBackingBuffer(canvasEl)?.width).toEqual(80)
        } finally {
            engine.dispose()
        }
    }

    it("testFormControlsPaintingImagesPictureSrcsetAndNoscript") {
        val greenPixels = ByteArray(24 * 24 * 4) { idx ->
            when (idx % 4) {
                0 -> 0
                1 -> 255.toByte()
                2 -> 0
                else -> 255.toByte()
            }
        }
        val pngDataUri = DataUrlCodec.encodeBytes(
            ImageLoader.encode(
                ImageBuffer(24, 24, PixelFormat.RGBA_8888, ImageColorSpace.SRGB, greenPixels),
                ImageEncodeOptions(format = ImageFormat.PNG)
            ),
            "image/png"
        )
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
              <base href="https://media.test/base/">
              <style>
                body { margin: 8px; }
                .img-cover { width: 48px; height: 48px; object-fit: cover; object-position: left top; }
              </style>
            </head>
            <body>
              <noscript><div id="ns-box">No JS</div></noscript>
              <form>
                <input id="chk-on" type="checkbox" checked />
                <input id="chk-off" type="checkbox" />
                <input id="rad-on" type="radio" name="r" checked />
                <input id="pwd" type="password" value="secret" />
                <input id="txt-ph" type="text" placeholder="Type here" />
                <textarea id="ta">Multi</textarea>
                <select id="sel">
                  <option value="1">One</option>
                  <option value="2" selected>Two</option>
                </select>
                <button id="btn-img">Submit</button>
              </form>
              <picture>
                <source media="(min-width: 100px)" type="image/png" srcset="$pngDataUri 2x" sizes="(min-width: 200px) 48px, 24px" />
                <img id="pic-img" class="img-cover" alt="Fallback Alt" src="https://invalid.invalid/missing.png" />
              </picture>
              <img id="broken-img" alt="Missing" src="data:image/png;base64,AAAA" />
            </body>
            </html>
        """.trimIndent()

        val imageEvents = ArrayList<Pair<String, String>>()
        val engine = WebAlienDocumentEngine(
            initialWidth = 480,
            initialHeight = 360,
            capabilities = WebViewResolvedCapabilities(),
            allowFileAccess = false
        )
        engine.onImageEvent = { el, evt -> imageEvents.add(el.id to evt) }
        try {
            val doc = WebDomHtmlParser.toWebDomDocument(DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS), "https://media.test/page.html")
            engine.replaceDocument(doc)
            val tiles = engine.renderAndConsumeDirtyTiles(fullFrame = true)
            expect(tiles.isNotEmpty()).toBe(true)

            expect(engine.resolveDocumentBaseUrl()).toEqual("https://media.test/base/")
            expect(imageEvents.any { it.first == "pic-img" && it.second == "load" }).toBe(true)
            expect(imageEvents.any { it.first == "broken-img" && it.second == "error" }).toBe(true)

            val picImg = doc.getElementById("pic-img")!!
            expect(picImg.imageNaturalWidth).toEqual(24)
            expect(picImg.imageNaturalHeight).toEqual(24)

            // noscript hidden when scriptingEnabled = true, visible when false
            expect(doc.getElementById("ns-box")?.alienNode).toBeNull()
            engine.scriptingEnabled = false
            engine.markStyleAndDomDirty()
            engine.ensureLayoutSynced()
            expect(doc.getElementById("ns-box")?.alienNode != null).toBe(true)
        } finally {
            engine.dispose()
        }
    }
}
