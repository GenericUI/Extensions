package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private data class QueuedWave61ImageReq(
    val imgEl: WebDomElement,
    val rawSrc: String,
    val resolvedUrl: String,
    val baseUrl: String
)

private fun buildWave61PngBytes(width: Int = 4, height: Int = 4): ByteArray {
    val rgba = ByteArray(width * height * 4) { i -> if (i % 4 == 3) 255.toByte() else 120.toByte() }
    val buffer = ImageBuffer(width, height, PixelFormat.RGBA_8888, ImageColorSpace.SRGB, rgba)
    return ImageLoader.encode(buffer, ImageEncodeOptions(format = ImageFormat.PNG))
}

private fun createWave61Runtime(jsErrors: MutableList<String> = ArrayList()): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities(),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = { },
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val webViewWave61AsyncRemoteImageLoadSuite: JestSuiteNode =
    jestSuite("WebViewWave61AsyncRemoteImageLoadTest") {
        describe("Wave 61 non-blocking async remote <img> loading and stale response guard") {

            test("remoteHttpImgDoesNotBlockEnsureLayoutSyncedAndFiresLoadWhenCompleted", timeoutMs = 15_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave61Runtime(jsErrors = jsErrors)
                val png4x4 = buildWave61PngBytes(4, 4)
                val png6x6 = buildWave61PngBytes(6, 6)
                try {
                    runtime.loadHtml(
                        "<!DOCTYPE html><html><body></body></html>",
                        "https://wave61.local/page"
                    )
                    val queued = ArrayList<QueuedWave61ImageReq>()
                    runtime.engine.onAsyncRemoteImageRequested = { imgEl, rawSrc, resolvedUrl, baseUrl ->
                        queued.add(QueuedWave61ImageReq(imgEl, rawSrc, resolvedUrl, baseUrl))
                    }

                    runtime.evaluateJavaScript(
                        """
                        window.__loadedWidths = [];
                        const img = document.createElement('img');
                        img.id = 'remote';
                        img.onload = () => { window.__loadedWidths.push(img.naturalWidth); };
                        img.src = 'https://wave61.invalid/thumb.png';
                        document.body.appendChild(img);
                        """.trimIndent()
                    )
                    // Clear any setTimeout('imgLoad') first or run layout sync cleanly
                    runtime.engine.ensureLayoutSynced()
                    expect(queued.size).toEqual(1)
                    expect(queued[0].resolvedUrl).toEqual("https://wave61.invalid/thumb.png")
                    val imgDom = runtime.engine.document.getElementById("remote")!!
                    expect(imgDom.imageLoadedComplete).toBe(false)

                    // Second ensureLayoutSynced() must not enqueue a duplicate download while in flight
                    runtime.engine.ensureLayoutSynced()
                    expect(queued.size).toEqual(1)

                    // Deliver response and pump timers so onload fires
                    runtime.engine.applyLoadedImageResponse(
                        queued[0].imgEl,
                        queued[0].rawSrc,
                        WebResourceResult(
                            url = queued[0].resolvedUrl,
                            status = 200,
                            statusText = "OK",
                            mimeType = "image/png",
                            bytes = png4x4
                        )
                    )
                    runtime.stepPeriodicTick(16f)

                    val afterFirst = runtime.evaluateJavaScript(
                        "(() => { const el = document.getElementById('remote'); return el.complete + '|' + el.naturalWidth + '|' + JSON.stringify(window.__loadedWidths); })()"
                    ).second
                    expect(afterFirst).toEqual("true|4|[4]")

                    // Mutate src to thumb2.png -> stale thumb.png completion must be ignored, thumb2.png must apply
                    runtime.evaluateJavaScript(
                        "document.getElementById('remote').src = 'https://wave61.invalid/thumb2.png';"
                    )
                    runtime.engine.ensureLayoutSynced()
                    expect(queued.size).toEqual(2)
                    expect(queued[1].resolvedUrl).toEqual("https://wave61.invalid/thumb2.png")

                    // Stale completion for thumb.png -> ignored
                    runtime.engine.applyLoadedImageResponse(
                        queued[0].imgEl,
                        queued[0].rawSrc,
                        WebResourceResult(
                            url = queued[0].resolvedUrl,
                            status = 200,
                            statusText = "OK",
                            mimeType = "image/png",
                            bytes = png4x4
                        )
                    )
                    runtime.stepPeriodicTick(16f)
                    expect(runtime.evaluateJavaScript("JSON.stringify(window.__loadedWidths)").second).toEqual("[4]")

                    // Valid completion for thumb2.png -> applied (6px width)
                    runtime.engine.applyLoadedImageResponse(
                        queued[1].imgEl,
                        queued[1].rawSrc,
                        WebResourceResult(
                            url = queued[1].resolvedUrl,
                            status = 200,
                            statusText = "OK",
                            mimeType = "image/png",
                            bytes = png6x6
                        )
                    )
                    runtime.stepPeriodicTick(16f)
                    val afterSecond = runtime.evaluateJavaScript(
                        "(() => { const el = document.getElementById('remote'); return el.complete + '|' + el.naturalWidth + '|' + JSON.stringify(window.__loadedWidths); })()"
                    ).second
                    expect(afterSecond).toEqual("true|6|[4,6]")
                    expect(jsErrors).toEqual(emptyList<String>())
                } finally {
                    runtime.dispose()
                }
            }

            test("dataUrlAndCachedRemoteImagesResolveSynchronously", timeoutMs = 15_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave61Runtime(jsErrors = jsErrors)
                val pngBytes = buildWave61PngBytes(4, 4)
                val dataUrl = DataUrlCodec.encodeBytes(pngBytes, "image/png")
                try {
                    runtime.loadHtml(
                        "<!DOCTYPE html><html><body></body></html>",
                        "https://wave61.local/sync-hit"
                    )
                    runtime.engine.resourceLoader.beginSubresourceSession()
                    val cachedUrl = "https://wave61.invalid/cached.png"
                    runtime.engine.resourceLoader.cacheSubresourceResult(
                        cachedUrl,
                        WebResourceResult(
                            url = cachedUrl,
                            status = 200,
                            statusText = "OK",
                            mimeType = "image/png",
                            bytes = pngBytes
                        )
                    )

                    val asyncCalls = ArrayList<String>()
                    runtime.engine.onAsyncRemoteImageRequested = { _, rawSrc, _, _ ->
                        asyncCalls.add(rawSrc)
                    }

                    runtime.evaluateJavaScript(
                        """
                        const imgData = document.createElement('img');
                        imgData.id = 'd';
                        imgData.src = '$dataUrl';
                        document.body.appendChild(imgData);

                        const imgCached = document.createElement('img');
                        imgCached.id = 'c';
                        imgCached.src = '$cachedUrl';
                        document.body.appendChild(imgCached);
                        """.trimIndent()
                    )
                    runtime.engine.ensureLayoutSynced()

                    expect(asyncCalls).toEqual(emptyList<String>())
                    val res = runtime.evaluateJavaScript(
                        "[document.getElementById('d').naturalWidth, document.getElementById('c').naturalWidth].join(',')"
                    ).second
                    expect(res).toEqual("4,4")
                    expect(jsErrors).toEqual(emptyList<String>())
                } finally {
                    runtime.engine.resourceLoader.endSubresourceSession()
                    runtime.dispose()
                }
            }
        }
    }
