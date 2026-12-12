package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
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

private fun buildWave70PngBytes(width: Int = 4, height: Int = 4): ByteArray {
    val rgba = ByteArray(width * height * 4) { i -> if (i % 4 == 3) 255.toByte() else 90.toByte() }
    val buffer = ImageBuffer(width, height, PixelFormat.RGBA_8888, ImageColorSpace.SRGB, rgba)
    return ImageLoader.encode(buffer, ImageEncodeOptions(format = ImageFormat.PNG))
}

private fun createWave70Runtime(jsErrors: MutableList<String> = ArrayList()): WebViewWorkerRuntime {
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
val webViewWave70AsyncImageAtomicLoadDecodeAndLiveAttrSuite: JestSuiteNode =
    jestSuite("WebViewWave70AsyncImageAtomicLoadDecodeAndLiveAttrTest") {
        describe("Wave 70 atomic async image load events, async img.decode(), and live Attr.value") {

            test("asyncRemoteImageCompletionFiresOnloadAtomicallyWithoutExtraTimerHop", timeoutMs = 15_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave70Runtime(jsErrors = jsErrors)
                val png4x4 = buildWave70PngBytes(4, 4)
                try {
                    runtime.loadHtml(
                        """
                        <!DOCTYPE html>
                        <html>
                        <head>
                          <style>
                            .thumb { visibility: hidden; display: inline-block; width: 24px; height: 24px; }
                            .thumb.loaded { visibility: inherit; }
                          </style>
                        </head>
                        <body></body>
                        </html>
                        """.trimIndent(),
                        "https://wave70.local/atomic-load"
                    )
                    runtime.engine.onAsyncRemoteImageRequested = { imgEl, rawSrc, resolvedUrl, baseUrl ->
                        runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                            if (reqUrl == "https://wave70.invalid/atomic.png") {
                                WebResourceResult(
                                    url = reqUrl,
                                    status = 200,
                                    statusText = "OK",
                                    mimeType = "image/png",
                                    bytes = png4x4
                                )
                            } else {
                                null
                            }
                        }
                        runtime.networkAndBridge.scheduleAsyncImageFetch(imgEl, rawSrc, resolvedUrl, baseUrl)
                    }

                    runtime.evaluateJavaScript(
                        """
                        window.__w70LoadCount = 0;
                        const img = document.createElement('img');
                        img.id = 'atomicImg';
                        img.className = 'thumb';
                        img.onload = (ev) => {
                          ev.target.classList.add('loaded');
                          window.__w70LoadCount++;
                        };
                        img.src = 'https://wave70.invalid/atomic.png';
                        document.body.appendChild(img);
                        """.trimIndent()
                    )

                    // Trigger async image request during layout sync without ticking subsequent setTimeout hops.
                    runtime.engine.ensureLayoutSynced()

                    var settled = 0
                    for (attempt in 0 until 60) {
                        settled += runtime.networkAndBridge.pumpAsyncFetches()
                        if (settled > 0) break
                        delay(20L)
                    }
                    expect(settled > 0).toBe(true)

                    // Immediately after pumpAsyncFetches (with zero extra stepPeriodicTick timer hops),
                    // complete===true and onload/classList/visibility must already be applied atomically.
                    val state = runtime.evaluateJavaScript(
                        """
                        (() => {
                          const el = document.getElementById('atomicImg');
                          return JSON.stringify({
                            complete: el.complete,
                            nw: el.naturalWidth,
                            loads: window.__w70LoadCount,
                            loadedClass: el.classList.contains('loaded'),
                            vis: getComputedStyle(el).visibility
                          });
                        })()
                        """.trimIndent()
                    ).second.orEmpty()

                    expect(state).toContain("\"complete\":true")
                    expect(state).toContain("\"nw\":4")
                    expect(state).toContain("\"loads\":1")
                    expect(state).toContain("\"loadedClass\":true")
                    expect(state).toContain("\"vis\":\"visible\"")
                    expect(jsErrors).toEqual(emptyList<String>())
                } finally {
                    runtime.dispose()
                }
            }

            test("htmlImageElementPrototypeDecodeWaitsForAsyncFetchAndHandlesMutationOrError", timeoutMs = 15_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave70Runtime(jsErrors = jsErrors)
                val png4x4 = buildWave70PngBytes(4, 4)
                val png6x6 = buildWave70PngBytes(6, 6)
                try {
                    runtime.loadHtml(
                        "<!DOCTYPE html><html><body></body></html>",
                        "https://wave70.local/decode"
                    )
                    val deferredFetches = ArrayList<Triple<String, String, com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement>>()
                    runtime.engine.onAsyncRemoteImageRequested = { imgEl, rawSrc, resolvedUrl, _ ->
                        deferredFetches.add(Triple(rawSrc, resolvedUrl, imgEl))
                    }

                    val protoAndEmpty = runtime.evaluateJavaScript(
                        """
                        (() => {
                          window.__w70EmptyState = 'pending';
                          const emptyImg = document.createElement('img');
                          emptyImg.decode().then(
                            () => { window.__w70EmptyState = 'resolved'; },
                            (e) => { window.__w70EmptyState = 'rejected:' + e; }
                          );

                          window.__w70OkState = 'pending';
                          window.__w70OkWidth = 0;
                          const okImg = document.createElement('img');
                          okImg.id = 'okImg';
                          okImg.src = 'https://wave70.invalid/ok.png';
                          document.body.appendChild(okImg);
                          const isProtoFn = typeof HTMLImageElement.prototype.decode === 'function' &&
                            okImg.decode === HTMLImageElement.prototype.decode &&
                            !Object.prototype.hasOwnProperty.call(okImg, 'decode');
                          okImg.decode().then(
                            () => { window.__w70OkState = 'resolved'; window.__w70OkWidth = okImg.naturalWidth; },
                            (e) => { window.__w70OkState = 'rejected:' + e; }
                          );

                          window.__w70MutatedState = 'pending';
                          const mutImg = document.createElement('img');
                          mutImg.id = 'mutImg';
                          mutImg.src = 'https://wave70.invalid/first.png';
                          document.body.appendChild(mutImg);
                          mutImg.decode().then(
                            () => { window.__w70MutatedState = 'resolved'; },
                            (e) => { window.__w70MutatedState = 'rejected:' + e; }
                          );

                          window.__w70ErrState = 'pending';
                          const errImg = document.createElement('img');
                          errImg.id = 'errImg';
                          errImg.src = 'https://wave70.invalid/missing.png';
                          document.body.appendChild(errImg);
                          errImg.decode().then(
                            () => { window.__w70ErrState = 'resolved'; },
                            (e) => { window.__w70ErrState = 'rejected:' + e; }
                          );

                          return JSON.stringify({ isProtoFn: isProtoFn, okStateImmediate: window.__w70OkState });
                        })()
                        """.trimIndent()
                    ).second.orEmpty()

                    expect(protoAndEmpty).toContain("\"isProtoFn\":true")
                    expect(protoAndEmpty).toContain("\"okStateImmediate\":\"pending\"")
                    // Empty image must reject once microtasks run, while async okImg remains pending!
                    expect(runtime.evaluateJavaScript("window.__w70EmptyState").second.orEmpty()).toContain("rejected:")
                    expect(runtime.evaluateJavaScript("window.__w70OkState").second).toEqual("pending")
                    expect(runtime.evaluateJavaScript("window.__w70MutatedState").second).toEqual("pending")
                    expect(runtime.evaluateJavaScript("window.__w70ErrState").second).toEqual("pending")

                    // Trigger async queueing via layout sync
                    runtime.engine.ensureLayoutSynced()
                    expect(deferredFetches.size >= 3).toBe(true)

                    // Mutate mutImg.src while first.png decode is still in flight -> first decode must reject
                    runtime.evaluateJavaScript("document.getElementById('mutImg').src = 'https://wave70.invalid/second.png';")
                    expect(runtime.evaluateJavaScript("window.__w70MutatedState").second.orEmpty()).toContain("rejected:")
                    runtime.engine.ensureLayoutSynced()

                    // Deliver responses via the same in-async-task wrapper used by pumpAsyncFetches
                    for ((rawSrc, resolvedUrl, imgEl) in deferredFetches) {
                        val res = when (resolvedUrl) {
                            "https://wave70.invalid/ok.png" -> WebResourceResult(resolvedUrl, 200, "OK", "image/png", bytes = png4x4)
                            "https://wave70.invalid/second.png" -> WebResourceResult(resolvedUrl, 200, "OK", "image/png", bytes = png6x6)
                            "https://wave70.invalid/missing.png" -> WebResourceResult(resolvedUrl, 404, "Not Found", "text/plain", bytes = ByteArray(0))
                            else -> continue
                        }
                        runtime.networkAndBridge.wrapAsyncImageApply!!.invoke {
                            runtime.engine.applyLoadedImageResponse(imgEl, rawSrc, res)
                        }
                    }
                    runtime.stepPeriodicTick(16f)

                    val finalStates = runtime.evaluateJavaScript(
                        """
                        (() => JSON.stringify({
                          okState: window.__w70OkState,
                          okWidth: window.__w70OkWidth,
                          errState: window.__w70ErrState,
                          mutWidth: document.getElementById('mutImg').naturalWidth
                        }))()
                        """.trimIndent()
                    ).second.orEmpty()

                    expect(finalStates).toContain("\"okState\":\"resolved\"")
                    expect(finalStates).toContain("\"okWidth\":4")
                    expect(finalStates).toContain("\"errState\":\"rejected:")
                    expect(finalStates).toContain("\"mutWidth\":6")
                    expect(jsErrors).toEqual(emptyList<String>())
                } finally {
                    runtime.dispose()
                }
            }

            test("liveAttrValueSetterUpdatesOwningElementAttributesAndDetachedAttrRemainsSafe", timeoutMs = 15_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave70Runtime(jsErrors = jsErrors)
                try {
                    runtime.loadHtml(
                        "<!DOCTYPE html><html><body></body></html>",
                        "https://wave70.local/live-attr"
                    )
                    val out = runtime.evaluateJavaScript(
                        """
                        (() => {
                          const el = document.createElement('div');
                          el.setAttribute('id', 'grad1');
                          el.setAttribute('fill', 'url(#grad1)');
                          el.setAttribute('mask', 'url(#m1)');
                          const ownerMatches = el.attributes.getNamedItem('id').ownerElement === el;
                          const localNameOk = el.attributes.getNamedItem('id').localName === 'id';
                          const specifiedOk = el.attributes.getNamedItem('id').specified === true;
                          for (const attr of el.attributes) {
                            if (attr.name === 'id') attr.value += '_yt1';
                            if (attr.name === 'fill') attr.value = attr.value.replace('#grad1', '#grad1_yt1');
                          }
                          const removed = el.attributes.removeNamedItem('mask');
                          const detachedOwnerNull = removed.ownerElement === null;
                          removed.value = 'mutated_after_remove';
                          return JSON.stringify({
                            ownerMatches: ownerMatches,
                            localNameOk: localNameOk,
                            specifiedOk: specifiedOk,
                            idAfter: el.getAttribute('id'),
                            fillAfter: el.getAttribute('fill'),
                            maskAfter: el.getAttribute('mask'),
                            detachedOwnerNull: detachedOwnerNull,
                            detachedValue: removed.value
                          });
                        })()
                        """.trimIndent()
                    ).second.orEmpty()

                    expect(out).toContain("\"ownerMatches\":true")
                    expect(out).toContain("\"localNameOk\":true")
                    expect(out).toContain("\"specifiedOk\":true")
                    expect(out).toContain("\"idAfter\":\"grad1_yt1\"")
                    expect(out).toContain("\"fillAfter\":\"url(#grad1_yt1)\"")
                    expect(out).toContain("\"maskAfter\":null")
                    expect(out).toContain("\"detachedOwnerNull\":true")
                    expect(out).toContain("\"detachedValue\":\"mutated_after_remove\"")
                    expect(jsErrors).toEqual(emptyList<String>())
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
