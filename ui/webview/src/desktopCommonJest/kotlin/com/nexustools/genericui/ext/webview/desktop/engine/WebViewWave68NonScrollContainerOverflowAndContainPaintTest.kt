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

private fun createWave68Runtime(jsErrors: MutableList<String> = ArrayList()): WebViewWorkerRuntime {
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
val webViewWave68NonScrollContainerOverflowAndContainPaintSuite: JestSuiteNode =
    jestSuite("WebViewWave68NonScrollContainerOverflowAndContainPaintTest") {
        describe("Wave 68 W3C non-scroll-container overflow extents and contain: paint/content clipping") {

            test("visibleOverflowContainerPaddingDoesNotInflateAncestorScrollWidth", timeoutMs = 15_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave68Runtime(jsErrors = jsErrors)
                try {
                    runtime.loadHtml(
                        """
                        <!DOCTYPE html>
                        <html>
                        <head>
                          <style>
                            body { margin: 0; padding: 0; overflow-y: scroll; }
                            #outer {
                              overflow: visible;
                              width: 100%;
                              padding-right: 16px;
                              box-sizing: border-box;
                              height: 1200px;
                            }
                            #inner {
                              position: relative;
                              left: 16px;
                              width: 100%;
                              height: 40px;
                            }
                            #scroller {
                              overflow-x: auto;
                              width: 200px;
                              padding-right: 16px;
                              box-sizing: border-box;
                              height: 60px;
                            }
                            #wide {
                              width: 300px;
                              height: 20px;
                            }
                          </style>
                        </head>
                        <body>
                          <div id="outer">
                            <div id="inner">edge</div>
                            <div id="scroller"><div id="wide">wide content</div></div>
                          </div>
                        </body>
                        </html>
                        """.trimIndent(),
                        "https://wave68.local/visible-padding-scroll-extents"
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

                    val scrollerNode = engine.document.getElementById("scroller")!!.alienNode!!
                    expect(scrollerNode.scrollWidth >= 316).toBe(true)
                    expect(jsErrors).toEqual(emptyList<String>())
                } finally {
                    runtime.dispose()
                }
            }

            test("containPaintAndContentClipDescendantOverflowFromViewport", timeoutMs = 15_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave68Runtime(jsErrors = jsErrors)
                try {
                    runtime.loadHtml(
                        """
                        <!DOCTYPE html>
                        <html>
                        <head>
                          <style>
                            body { margin: 0; overflow-y: scroll; }
                          </style>
                        </head>
                        <body>
                          <div id="c1" style="width: 300px; height: 100px; contain: layout style paint;">
                            <div style="width: 1200px; height: 40px;">w</div>
                          </div>
                          <div id="c2" style="width: 300px; height: 100px; contain: content;">
                            <div style="width: 1200px; height: 40px;">w2</div>
                          </div>
                          <div style="height: 1000px;">tall</div>
                        </body>
                        </html>
                        """.trimIndent(),
                        "https://wave68.local/contain-paint-content-clip"
                    )
                    val engine = runtime.engine
                    engine.ensureLayoutSynced()

                    val c1Style = engine.document.getElementById("c1")!!.alienNode!!.resolveVisualStyle()
                    val c2Style = engine.document.getElementById("c2")!!.alienNode!!.resolveVisualStyle()
                    expect(c1Style.overflowX).toEqual(OverflowBehavior.CLIP)
                    expect(c1Style.overflowY).toEqual(OverflowBehavior.CLIP)
                    expect(c2Style.overflowX).toEqual(OverflowBehavior.CLIP)
                    expect(c2Style.overflowY).toEqual(OverflowBehavior.CLIP)

                    val expectedInnerW = 800 - AlienScrollbarPainter.DEFAULT_THICKNESS_PX
                    val rootNode = engine.session.rootNode
                    val metrics = AlienScrollbarPainter.shared.computeMetrics(
                        rootNode,
                        rootNode.resolveVisualStyle()
                    )
                    expect(metrics.showHorizontal).toBe(false)
                    expect(rootNode.scrollWidth <= expectedInnerW).toBe(true)
                    expect(jsErrors).toEqual(emptyList<String>())
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
