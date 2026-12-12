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
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay

private fun createWave62Runtime(jsErrors: MutableList<String> = ArrayList()): WebViewWorkerRuntime {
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
val webViewWave62PumpAsyncTaskClockAndOffThreadDecodeSuite: JestSuiteNode =
    jestSuite("WebViewWave62PumpAsyncTaskClockAndOffThreadDecodeTest") {
        describe("Wave 62 predecoded image response & pumpAsyncFetches task-clock propagation") {

            test("applyLoadedImageResponseUsesPredecodedBufferWithoutReDecodingAndFiresLoad", timeoutMs = 15_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave62Runtime(jsErrors = jsErrors)
                try {
                    runtime.loadHtml(
                        "<!DOCTYPE html><html><body></body></html>",
                        "https://wave62.local/predecode"
                    )
                    var capturedEl: WebDomElement? = null
                    var capturedRawSrc = ""
                    var capturedResolved = ""
                    runtime.engine.onAsyncRemoteImageRequested = { imgEl, rawSrc, resolvedUrl, _ ->
                        capturedEl = imgEl
                        capturedRawSrc = rawSrc
                        capturedResolved = resolvedUrl
                    }

                    runtime.evaluateJavaScript(
                        """
                        window.__w62Loaded = null;
                        const img = document.createElement('img');
                        img.id = 'p';
                        img.onload = () => { window.__w62Loaded = img.naturalWidth + 'x' + img.naturalHeight; };
                        img.src = 'https://wave62.invalid/pre.png';
                        document.body.appendChild(img);
                        """.trimIndent()
                    )
                    runtime.engine.ensureLayoutSynced()
                    expect(capturedEl).toBeNotNull()

                    val rgba = ByteArray(5 * 3 * 4) { 255.toByte() }
                    val preBuf = ImageBuffer(5, 3, PixelFormat.RGBA_8888, ImageColorSpace.SRGB, rgba)
                    runtime.engine.applyLoadedImageResponse(
                        capturedEl!!,
                        capturedRawSrc,
                        WebResourceResult(
                            url = capturedResolved,
                            status = 200,
                            statusText = "OK",
                            mimeType = "image/png",
                            bytes = ByteArray(0)
                        ),
                        predecodedBuffer = preBuf
                    )
                    runtime.stepPeriodicTick(16f)

                    val result = runtime.evaluateJavaScript(
                        "(() => { const el = document.getElementById('p'); return el.complete + '|' + el.naturalWidth + 'x' + el.naturalHeight + '|' + window.__w62Loaded; })()"
                    ).second
                    expect(result).toEqual("true|5x3|5x3")
                    expect(jsErrors).toEqual(emptyList<String>())
                } finally {
                    runtime.dispose()
                }
            }

            test("pumpAsyncFetchesPropagatesOnTaskStartToMicrotaskDrain", timeoutMs = 15_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave62Runtime(jsErrors = jsErrors)
                try {
                    val rgba = ByteArray(4 * 4 * 4) { 255.toByte() }
                    val pngBytes = ImageLoader.encode(
                        ImageBuffer(4, 4, PixelFormat.RGBA_8888, ImageColorSpace.SRGB, rgba),
                        ImageEncodeOptions(format = ImageFormat.PNG)
                    )
                    runtime.loadHtml(
                        "<!DOCTYPE html><html><body></body></html>",
                        "https://wave62.local/task-clock"
                    )
                    runtime.engine.resourceLoader.customFetcher = { rawUrl, _ ->
                        if (rawUrl == "https://wave62.invalid/offthread.png") {
                            WebResourceResult(
                                url = rawUrl,
                                status = 200,
                                statusText = "OK",
                                mimeType = "image/png",
                                bytes = pngBytes
                            )
                        } else null
                    }
                    runtime.evaluateJavaScript(
                        """
                        window.__w62Micro = 0;
                        window.__w62ImgEl = document.createElement('img');
                        window.__w62ImgEl.onload = () => {
                          Promise.resolve().then(() => { window.__w62Micro = window.__w62ImgEl.naturalWidth; });
                        };
                        window.__w62ImgEl.src = 'https://wave62.invalid/offthread.png';
                        document.body.appendChild(window.__w62ImgEl);
                        """.trimIndent()
                    )
                    // Reset complete/record and trigger scheduleAsyncImageFetch directly to test Dispatchers.IO decode + onTaskStart
                    val imgDom = runtime.engine.document.getElementsByTagName("img").first()
                    imgDom.imageLoadedComplete = false
                    imgDom.imageNaturalWidth = 0
                    imgDom.imageNaturalHeight = 0
                    imgDom.backingImageBuffer = null
                    runtime.networkAndBridge.scheduleAsyncImageFetch(
                        imgEl = imgDom,
                        rawSrc = "https://wave62.invalid/offthread.png",
                        resolvedUrl = "https://wave62.invalid/offthread.png",
                        baseUrl = "https://wave62.local/task-clock"
                    )
                    var settled = 0
                    var taskStartCalls = 0
                    for (attempt in 0 until 60) {
                        settled += runtime.networkAndBridge.pumpAsyncFetches { taskStartCalls++ }
                        if (settled > 0 && imgDom.imageLoadedComplete) break
                        delay(20L)
                    }
                    expect(settled > 0).toBe(true)
                    expect(taskStartCalls >= 2).toBe(true)
                    expect(imgDom.imageNaturalWidth).toEqual(4)
                    expect(runtime.evaluateJavaScript("window.__w62Micro").second).toEqual("4")
                    expect(jsErrors).toEqual(emptyList<String>())
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
