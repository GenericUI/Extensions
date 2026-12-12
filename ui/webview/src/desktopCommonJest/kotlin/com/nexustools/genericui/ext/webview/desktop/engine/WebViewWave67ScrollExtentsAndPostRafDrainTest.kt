package com.nexustools.genericui.ext.webview.desktop.engine

import com.nexustools.genericui.ext.alien.AlienScrollbarPainter
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEventScheduler
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.time.TimeSource

private fun createWave67Runtime(jsErrors: MutableList<String> = ArrayList()): WebViewWorkerRuntime {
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
val webViewWave67ScrollExtentsAndPostRafDrainSuite: JestSuiteNode =
    jestSuite("WebViewWave67ScrollExtentsAndPostRafDrainTest") {
        describe("Wave 67 W3C scroll extents, documentElement clientWidth, and post-rAF drain") {

            test("paddedRelativeContainerWithAbsoluteFullWidthChildHasZeroPhantomHorizontalOverflow", timeoutMs = 15_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave67Runtime(jsErrors = jsErrors)
                try {
                    runtime.loadHtml(
                        """
                        <!DOCTYPE html>
                        <html>
                        <head>
                          <style>
                            body { margin: 0; padding: 0; overflow-y: scroll; }
                            #wrap { position: relative; box-sizing: border-box; width: 100%; padding-right: 24px; height: 1200px; }
                            #abs { position: absolute; top: 0; left: 0; right: 0; height: 100px; }
                          </style>
                        </head>
                        <body><div id="wrap"><div id="abs">overlay</div></div></body>
                        </html>
                        """.trimIndent(),
                        "https://wave67.local/padded-rel-abs"
                    )
                    val engine = runtime.engine
                    engine.ensureLayoutSynced()

                    val expectedInnerW = 800 - AlienScrollbarPainter.DEFAULT_THICKNESS_PX
                    val rootNode = engine.session.rootNode
                    val metrics = AlienScrollbarPainter.shared.computeMetrics(
                        rootNode,
                        rootNode.resolveVisualStyle()
                    )
                    expect(metrics.showVertical).toBe(true)
                    expect(metrics.showHorizontal).toBe(false)
                    expect(metrics.gutterBottomPx).toEqual(0)
                    expect(rootNode.scrollWidth <= expectedInnerW).toBe(true)
                    expect(rootNode.scrollHeight >= 1200).toBe(true)

                    val clientW = runtime.evaluateJavaScript("document.documentElement.clientWidth").second!!.toInt()
                    val scrollW = runtime.evaluateJavaScript("document.documentElement.scrollWidth").second!!.toInt()
                    expect(clientW).toEqual(expectedInnerW)
                    expect(scrollW).toEqual(expectedInnerW)
                    expect(jsErrors).toEqual(emptyList<String>())
                } finally {
                    runtime.dispose()
                }
            }

            test("zeroWidthLeafAtRightEdgeDoesNotInflateScrollWidth", timeoutMs = 15_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave67Runtime(jsErrors = jsErrors)
                try {
                    runtime.loadHtml(
                        """
                        <!DOCTYPE html>
                        <html>
                        <head>
                          <style>
                            body { margin: 0; overflow-y: scroll; }
                            #tall { height: 1200px; }
                            #zero { position: absolute; left: 100%; top: 0; width: 0; height: 0; }
                          </style>
                        </head>
                        <body><div id="tall">content</div><div id="zero"></div></body>
                        </html>
                        """.trimIndent(),
                        "https://wave67.local/zero-width-edge"
                    )
                    val engine = runtime.engine
                    engine.ensureLayoutSynced()

                    val expectedInnerW = 800 - AlienScrollbarPainter.DEFAULT_THICKNESS_PX
                    val rootNode = engine.session.rootNode
                    val metrics = AlienScrollbarPainter.shared.computeMetrics(
                        rootNode,
                        rootNode.resolveVisualStyle()
                    )
                    expect(metrics.showVertical).toBe(true)
                    expect(metrics.showHorizontal).toBe(false)
                    expect(rootNode.scrollWidth <= expectedInnerW).toBe(true)
                    expect(jsErrors).toEqual(emptyList<String>())
                } finally {
                    runtime.dispose()
                }
            }

            test("postRafZeroTimerRunsEvenWhenRafExceedsPostTimersSoftBudget", timeoutMs = 15_000L) {
                val scheduler = NjsEventScheduler()
                val startMark = TimeSource.Monotonic.markNow()
                var postRafRan = false
                scheduler.requestAnimationFrame("slowRaf") {
                    val spinStart = TimeSource.Monotonic.markNow()
                    while (spinStart.elapsedNow().inWholeMilliseconds < 60L) {
                    }
                    scheduler.setTimeout(0.0, "postRafZero") {
                        postRafRan = true
                    }
                }
                scheduler.flushReadyTimersAndPump(
                    maxTimers = 32,
                    budgetMs = 40L,
                    shouldYield = { startMark.elapsedNow().inWholeMilliseconds >= 40L },
                    postRafShouldYield = { false },
                    ensureRafRunsBeforeFrame = true
                )
                expect(postRafRan).toBe(true)
            }
        }
    }
