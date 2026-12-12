package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.imageprocessing.codec.WebpLosslessEncoder
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.engine.WebMathMlLayoutBridge
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsOffscreenAndBitmapBridge
import com.nexustools.genericui.ext.webview.desktop.njs.NjsWebAnimationsBridge
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Uint8Array
import kotlin.math.abs

private fun createWave2Runtime(jsErrors: MutableList<String>): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_CANVAS2D to true),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { jsErrors.add(it) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val wave2OffscreenMathMlWaapiSuite: JestSuiteNode = jestSuite("Wave2OffscreenMathMlWaapiTest") {

    it("supports OffscreenCanvas, ImageBitmap, createImageBitmap, ImageBitmapRenderingContext, convertToBlob(image/webp), and toDataURL(image/webp)") {
        val jsErrors = ArrayList<String>()
        val runtime = createWave2Runtime(jsErrors)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body><canvas id='c1' width='16' height='12'></canvas><canvas id='c2' width='16' height='12'></canvas></body></html>", "https://offscreen.test/")
            val ctx = runtime.pluginContext
            val offscreenBridge = NjsOffscreenAndBitmapBridge(ctx.jsGlobal, ctx.engine, ctx.registry).also {
                it.install()
            }

            // Paint on OffscreenCanvas, export to WebP Blob, create ImageBitmap from Blob, transfer via ImageBitmapRenderingContext
            runtime.evaluateJavaScript(
                """
                (function() {
                  window.__res = { ready: false };
                  var oc = new OffscreenCanvas(16, 12);
                  var octx = oc.getContext('2d');
                  octx.fillStyle = '#22c55e';
                  octx.fillRect(0, 0, 16, 12);
                  oc.convertToBlob({ type: 'image/webp' }).then(function(blob) {
                    window.__webpBlob = blob;
                    return createImageBitmap(blob);
                  }).then(function(bmp) {
                    window.__bmpW = bmp.width;
                    window.__bmpH = bmp.height;
                    var oc2 = new OffscreenCanvas(16, 12);
                    var bctx = oc2.getContext('bitmaprenderer');
                    bctx.transferFromImageBitmap(bmp);
                    window.__bmpClosedW = bmp.width;
                    var bmp2 = oc2.transferToImageBitmap();
                    window.__bmp2W = bmp2.width;
                    var c1 = document.getElementById('c1');
                    var ocFromDom = c1.transferControlToOffscreen();
                    var c1ctx = ocFromDom.getContext('2d');
                    c1ctx.fillStyle = '#2563eb';
                    c1ctx.fillRect(0, 0, 16, 12);
                    window.__res.ready = true;
                  });
                })();
                """.trimIndent()
            )
            for (i in 0 until 10) {
                runtime.stepPeriodicTick(16f)
            }

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__res.ready").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__webpBlob.type").second).toBe("image/webp")
            expect(runtime.evaluateJavaScript("window.__bmpW + 'x' + window.__bmpH + ':' + window.__bmpClosedW + ':' + window.__bmp2W").second)
                .toBe("16x12:0:16")

            // Decode generated WebP Blob bytes directly through ImageLoader.loadFromBytes
            val blobJs = ctx.jsGlobal.get("__webpBlob", Scopable.OR_NULL)
            val blobBytes = (blobJs?.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance)?.arrayStorage
            expect(blobBytes).toBeNotNull()
            val decodedWebp = ImageLoader.loadFromBytes(blobBytes!!)
            expect(decodedWebp.width).toBe(16)
            expect(decodedWebp.height).toBe(12)
            val greenPx = decodedWebp.getPixel(8, 6)
            expect(greenPx.r == 34 && greenPx.g == 197 && greenPx.b == 94 && greenPx.a == 255).toBe(true)

            // Verify transferControlToOffscreen painted onto onscreen <canvas id="c1">
            val c1El = runtime.engine.document.getElementById("c1")!!
            val c1Buf = runtime.engine.resolveCanvasBackingBuffer(c1El)
            expect(c1Buf).toBeNotNull()
            val bluePx = c1Buf!!.getPixel(4, 4)
            expect(bluePx.r == 37 && bluePx.g == 99 && bluePx.b == 235 && bluePx.a == 255).toBe(true)

            // Verify c1.toDataURL('image/webp') round-trips cleanly
            val dataUrl = runtime.evaluateJavaScript("document.getElementById('c1').toDataURL('image/webp');").second.orEmpty()
            expect(dataUrl.startsWith("data:image/webp;base64,")).toBe(true)
            val dataDecoded = ImageLoader.loadFromBytes(DataUrlCodec.decodeBytes(dataUrl)!!)
            expect(dataDecoded.getPixel(4, 4)).toEqual(bluePx)

            // Verify getOrCreateBitmapRendererContext on onscreen <canvas id="c2">
            val c2El = runtime.engine.document.getElementById("c2")!!
            val bctx2 = offscreenBridge.getOrCreateBitmapRendererContext(c2El)
            ctx.jsGlobal.setHidden("__bctx2", bctx2)
            runtime.evaluateJavaScript(
                """
                (function() {
                  var oc = new OffscreenCanvas(16, 12);
                  var c = oc.getContext('2d');
                  c.fillStyle = '#ef4444';
                  c.fillRect(0, 0, 16, 12);
                  window.__bctx2.transferFromImageBitmap(oc.transferToImageBitmap());
                })();
                """.trimIndent()
            )
            val c2Buf = runtime.engine.resolveCanvasBackingBuffer(c2El)!!
            val redPx = c2Buf.getPixel(3, 3)
            expect(redPx.r == 239 && redPx.g == 68 && redPx.b == 68 && redPx.a == 255).toBe(true)
            @Suppress("UNUSED_VARIABLE")
            val encRef = WebpLosslessEncoder
        } finally {
            runtime.dispose()
        }
    }

    it("lays out and paints MathML <math>, <mfrac>, and <mspace> with exact non-zero child bounds") {
        val html = """
            <!DOCTYPE html>
            <html>
            <body style="margin:0;padding:8px;background:#ffffff;color:#0f172a;">
              <math id="eq" display="block" style="font-size:24px;color:#0f172a;">
                <mfrac id="frac"><mi>a</mi><mi>b</mi></mfrac>
                <mo>+</mo>
                <mspace id="sp" width="20px" height="10px"></mspace>
                <msup><mi>x</mi><mn>2</mn></msup>
              </math>
            </body>
            </html>
        """.trimIndent()

        val engine = WebAlienDocumentEngine(
            initialWidth = 320,
            initialHeight = 160,
            capabilities = WebViewResolvedCapabilities(),
            allowFileAccess = false
        )
        try {
            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                "https://mathml.test/"
            )
            engine.replaceDocument(doc)
            engine.ensureLayoutSynced()

            val mathEl = doc.getElementById("eq")!!
            val resolved = engine.cssResolver.resolveElementStyle(mathEl, 320, 160)
            val mathNode = WebMathMlLayoutBridge.tryCreateOrUpdateAlienNode(mathEl, engine, resolved)
            expect(mathNode).toBeNotNull()
            mathNode!!.clearChildren()
            engine.session.isLayoutDirty = true
            engine.renderAndConsumeDirtyTiles(fullFrame = true)

            val spEl = doc.getElementById("sp")!!
            val spRect = WebMathMlLayoutBridge.computeChildRect(spEl, engine)
            expect(spRect).toBeNotNull()
            expect(abs(spRect!!.width - 20.0) < 0.5).toBe(true)
            expect(abs(spRect.height - 10.0) < 0.5).toBe(true)

            val fracRect = WebMathMlLayoutBridge.computeChildRect(doc.getElementById("frac")!!, engine)
            expect(fracRect).toBeNotNull()
            expect(fracRect!!.width > 4.0 && fracRect.height > 20.0).toBe(true)

            // Verify dark ink pixels were painted inside the <math> box on the white background
            val mb = mathNode.bounds
            var inkCount = 0
            for (py in mb.y until (mb.y + mb.height).coerceAtMost(160)) {
                for (px in mb.x until (mb.x + mb.width).coerceAtMost(320)) {
                    val c = engine.session.offscreenBuffer.getPixel(px, py)
                    if (c.r < 120 && c.g < 120 && c.b < 120) {
                        inkCount++
                    }
                }
            }
            expect(inkCount > 15).toBe(true)
        } finally {
            engine.dispose()
        }
    }

    it("interpolates Web Animations API (WAAPI) keyframes mid-flight and resolves finished promise") {
        val jsErrors = ArrayList<String>()
        val runtime = createWave2Runtime(jsErrors)
        try {
            runtime.loadHtml(
                "<!DOCTYPE html><html><body style='margin:0;'><div id='box' style='width:100px;height:40px;opacity:0;background:#3b82f6;'></div></body></html>",
                "https://waapi.test/"
            )
            val ctx = runtime.pluginContext
            val waapi = NjsWebAnimationsBridge(ctx.jsGlobal, ctx.engine, ctx.scheduler, ctx.events).also {
                it.install()
            }

            runtime.evaluateJavaScript(
                """
                (function() {
                  var box = document.getElementById('box');
                  window.__finishedCalled = false;
                  window.__anim = box.animate(
                    [
                      { opacity: 0, width: '100px' },
                      { opacity: 1, width: '200px' }
                    ],
                    { duration: 1000, easing: 'linear', fill: 'forwards' }
                  );
                  window.__t0 = window.__anim.startTime;
                  window.__anim.finished.then(function(a) {
                    window.__finishedCalled = (a === window.__anim);
                  });
                })();
                """.trimIndent()
            )
            val t0 = runtime.evaluateJavaScript("window.__t0").second!!.toDouble()
            expect(runtime.evaluateJavaScript("window.__anim instanceof Animation && window.__anim.effect instanceof KeyframeEffect").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__anim.playState").second).toBe("running")
            expect(runtime.evaluateJavaScript("document.getElementById('box').getAnimations().length + ':' + document.getAnimations().length").second).toBe("1:1")

            // Step to 50% (t0 + 500ms)
            waapi.stepAnimations(t0 + 500.0)
            runtime.evaluateJavaScript("") // pump microtasks
            val midOpacity = runtime.evaluateJavaScript("document.getElementById('box').style.opacity").second!!.toDouble()
            val midWidth = runtime.evaluateJavaScript("getComputedStyle(document.getElementById('box')).width").second
            expect(abs(midOpacity - 0.5) < 0.05).toBe(true)
            expect(midWidth).toBe("150px")
            expect(runtime.evaluateJavaScript("window.__anim.playState").second).toBe("running")
            expect(runtime.evaluateJavaScript("window.__finishedCalled").second).toBe("false")

            // Step to 100% (t0 + 1000ms)
            waapi.stepAnimations(t0 + 1000.0)
            runtime.stepPeriodicTick(0f)
            expect(runtime.evaluateJavaScript("window.__anim.playState").second).toBe("finished")
            expect(runtime.evaluateJavaScript("document.getElementById('box').style.width").second).toBe("200px")
            expect(runtime.evaluateJavaScript("window.__finishedCalled").second).toBe("true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }
}
