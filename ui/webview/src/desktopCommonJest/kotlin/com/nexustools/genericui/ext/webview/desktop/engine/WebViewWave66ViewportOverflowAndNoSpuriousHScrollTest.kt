package com.nexustools.genericui.ext.webview.desktop.engine

import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.ext.alien.AlienScrollbarPainter
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave66Runtime(jsErrors: MutableList<String> = ArrayList()): WebViewWorkerRuntime {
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
val webViewWave66ViewportOverflowAndNoSpuriousHScrollSuite: JestSuiteNode =
    jestSuite("WebViewWave66ViewportOverflowAndNoSpuriousHScrollTest") {
        describe("Wave 66 CSS Overflow L3 viewport propagation and scrollbar gutter exclusion") {

            test("bodyOverflowYScrollWithAbsoluteFullWidthAppShowsOnlyVerticalScrollbar", timeoutMs = 15_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave66Runtime(jsErrors = jsErrors)
                try {
                    runtime.loadHtml(
                        """
                        <!DOCTYPE html>
                        <html>
                        <head>
                          <style>
                            body { margin: 0; padding: 0; overflow-y: scroll; }
                            #app { position: absolute; top: 0; left: 0; right: 0; height: 1200px; }
                          </style>
                        </head>
                        <body><div id="app">tall content</div></body>
                        </html>
                        """.trimIndent(),
                        "https://wave66.local/body-overflow-y-scroll"
                    )
                    val engine = runtime.engine
                    engine.ensureLayoutSynced()

                    val rootNode = engine.session.rootNode
                    val metrics = AlienScrollbarPainter.shared.computeMetrics(
                        rootNode,
                        rootNode.resolveVisualStyle()
                    )
                    expect(metrics.showVertical).toBe(true)
                    expect(metrics.showHorizontal).toBe(false)
                    expect(metrics.gutterBottomPx).toEqual(0)
                    expect(rootNode.scrollHeight >= 1200).toBe(true)

                    val appEl = engine.document.getElementById("app")!!
                    val expectedInnerW = (800 - AlienScrollbarPainter.DEFAULT_THICKNESS_PX).toDouble()
                    expect(appEl.cachedLayoutWidth).toEqual(expectedInnerW)

                    val bodyNode = engine.document.body!!.alienNode!!
                    val bodyStyle = bodyNode.resolveVisualStyle()
                    expect(bodyStyle.overflowX).toEqual(OverflowBehavior.VISIBLE)
                    expect(bodyStyle.overflowY).toEqual(OverflowBehavior.VISIBLE)
                    expect(jsErrors).toEqual(emptyList<String>())
                } finally {
                    runtime.dispose()
                }
            }

            test("autoViewportVerticalOverflowConvergesWithoutSpuriousHorizontalScrollbar", timeoutMs = 15_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave66Runtime(jsErrors = jsErrors)
                try {
                    runtime.loadHtml(
                        """
                        <!DOCTYPE html>
                        <html>
                        <head>
                          <style>
                            body { margin: 0; }
                            #app { position: absolute; top: 0; left: 0; right: 0; height: 1200px; }
                          </style>
                        </head>
                        <body><div id="app">tall</div></body>
                        </html>
                        """.trimIndent(),
                        "https://wave66.local/auto-overflow-converge"
                    )
                    val engine = runtime.engine
                    engine.ensureLayoutSynced()

                    val rootNode = engine.session.rootNode
                    val metrics = AlienScrollbarPainter.shared.computeMetrics(
                        rootNode,
                        rootNode.resolveVisualStyle()
                    )
                    expect(metrics.showVertical).toBe(true)
                    expect(metrics.showHorizontal).toBe(false)
                    expect(metrics.gutterBottomPx).toEqual(0)
                    expect(rootNode.scrollWidth <= 800 - AlienScrollbarPainter.DEFAULT_THICKNESS_PX).toBe(true)
                    expect(rootNode.scrollHeight >= 1200).toBe(true)
                    expect(jsErrors).toEqual(emptyList<String>())
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
