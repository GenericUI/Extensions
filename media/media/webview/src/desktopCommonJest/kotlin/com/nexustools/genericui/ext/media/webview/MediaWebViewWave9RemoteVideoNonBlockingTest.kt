package com.nexustools.genericui.ext.media.webview

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.time.TimeSource

private fun createWave9RemoteMediaRuntime(
    jsErrors: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    MediaWebViewExtension.register()
    MediaWebViewFeaturePlugin.registerAlienExtensions()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_MEDIA to true),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = { },
        onHostBridgeCall = { _, _ -> "" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val mediaWebViewWave9RemoteVideoNonBlockingSuite: JestSuiteNode =
    jestSuite("MediaWebViewWave9RemoteVideoNonBlockingTest") {

        it("remoteVideoHttpsUrlPassesDirectlyWithoutSynchronousDownloadOrTimeout", timeoutMs = 15_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave9RemoteMediaRuntime(jsErrors = jsErrors)
            try {
                val fetchedUrls = ArrayList<String>()
                runtime.engine.resourceLoader.customFetcher = { rawUrl, baseUrl ->
                    val resolved = runtime.engine.resourceLoader.resolveUrl(rawUrl, baseUrl)
                    fetchedUrls.add(resolved)
                    error("Unexpected synchronous subresource fetch for remote media URL: $resolved")
                }

                runtime.loadHtml(
                    """
                    <!DOCTYPE html>
                    <html><body>
                      <video id="vid" src="https://example.invalid/stream.mp4" width="320" height="180"></video>
                    </body></html>
                    """.trimIndent(),
                    "https://media.example.invalid/watch.html"
                )
                val vidEl = runtime.engine.document.getElementById("vid")!!

                val mark = TimeSource.Monotonic.markNow()
                val (resolvedUrl, decodedAudio) = WebMediaElementController.loadMediaElementSource(vidEl, runtime.engine)
                val elapsedMs = mark.elapsedNow().inWholeMilliseconds

                expect(resolvedUrl).toEqual("https://example.invalid/stream.mp4")
                expect(decodedAudio).toBeNull()
                expect(elapsedMs < 500L).toBe(true)
                expect(fetchedUrls).toEqual(emptyList<String>())
                expect(WebMediaElementController.getAttachedVideoPlayerImpl(vidEl)).toBeNotNull()
                expect(jsErrors).toEqual(emptyList<String>())
            } finally {
                runtime.dispose()
            }
        }

        it("remoteVideoSrcAssignmentAndLayoutSyncFinishQuicklyWithoutRealNetworkBlock", timeoutMs = 15_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave9RemoteMediaRuntime(jsErrors = jsErrors)
            try {
                runtime.loadHtml(
                    """
                    <!DOCTYPE html>
                    <html><body>
                      <video id="vid" width="320" height="180"></video>
                    </body></html>
                    """.trimIndent(),
                    "https://media.example.invalid/player.html"
                )

                val mark = TimeSource.Monotonic.markNow()
                runtime.evaluateJavaScript(
                    """
                    const v = document.getElementById('vid');
                    v.src = 'https://example.invalid/stream.mp4';
                    """.trimIndent()
                )
                runtime.engine.ensureLayoutSynced()
                val elapsedMs = mark.elapsedNow().inWholeMilliseconds

                val currentSrc = runtime.evaluateJavaScript(
                    "document.getElementById('vid').currentSrc"
                ).second
                expect(currentSrc).toEqual("https://example.invalid/stream.mp4")
                expect(elapsedMs < 500L).toBe(true)
                expect(jsErrors).toEqual(emptyList<String>())
            } finally {
                runtime.dispose()
            }
        }
    }
