package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave57Runtime(
    jsErrors: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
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
val webViewWave57StackingAndPostRafBudgetSuite: JestSuiteNode =
    jestSuite("WebViewWave57StackingAndPostRafBudgetTest") {
        describe("Wave 57 Appendix E Step 8/9 stacking order & post-rAF ready-timer budget") {

            test("zIndexZeroStackingContextFollowsDomOrderWithAutoPositionedOverlayWhileZIndexOneStaysAbove", timeoutMs = 15_000L) {
                val html = """
                    <!DOCTYPE html>
                    <html>
                      <head>
                        <style>
                          html, body { margin: 0; padding: 0; }
                          #pair0 { position: absolute; left: 0px; top: 0px; width: 100px; height: 100px; }
                          #pair1 { position: absolute; left: 100px; top: 0px; width: 100px; height: 100px; }
                          #z0-sc { position: relative; z-index: 0; width: 100px; height: 100px; background: rgb(255, 0, 0); }
                          #z0-overlay { position: absolute; left: 0px; top: 0px; width: 100px; height: 100px; background: rgb(0, 0, 255); }
                          #z1-sc { position: relative; z-index: 1; width: 100px; height: 100px; background: rgb(255, 0, 0); }
                          #z1-overlay { position: absolute; left: 0px; top: 0px; width: 100px; height: 100px; background: rgb(0, 0, 255); }
                        </style>
                      </head>
                      <body>
                        <div id="pair0">
                          <div id="z0-sc"></div>
                          <div id="z0-overlay"></div>
                        </div>
                        <div id="pair1">
                          <div id="z1-sc"></div>
                          <div id="z1-overlay"></div>
                        </div>
                      </body>
                    </html>
                """.trimIndent()

                val engine = WebAlienDocumentEngine(
                    initialWidth = 200,
                    initialHeight = 100,
                    capabilities = WebViewResolvedCapabilities(),
                    allowFileAccess = false
                )
                try {
                    val doc = WebDomHtmlParser.toWebDomDocument(
                        DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                        "https://wave57.local/stacking"
                    )
                    engine.replaceDocument(doc)
                    engine.renderAndConsumeDirtyTiles(fullFrame = true)

                    val buf = engine.session.offscreenBuffer
                    // Pair 0 (z-index: 0 vs z-index: auto later in DOM): Appendix E Step 8 tree order -> blue wins
                    val pair0Px = buf.getPixel(50, 50)
                    expect(pair0Px.r).toEqual(0)
                    expect(pair0Px.g).toEqual(0)
                    expect(pair0Px.b).toEqual(255)

                    // Pair 1 (z-index: 1 vs z-index: auto): Appendix E Step 9 positive stacking context -> red wins
                    val pair1Px = buf.getPixel(150, 50)
                    expect(pair1Px.r).toEqual(255)
                    expect(pair1Px.g).toEqual(0)
                    expect(pair1Px.b).toEqual(0)
                } finally {
                    engine.dispose()
                }
            }

            test("postRafZeroDelayTimerIsNotStarvedBehindOlderSlowReadyTimer", timeoutMs = 25_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave57Runtime(jsErrors = jsErrors)
                try {
                    val html = """
                        <!DOCTYPE html>
                        <html><body>
                          <div id="obs"></div>
                          <script>
                            window.__w57Events = [];
                            window.__w57DrainId = 0;
                            window.__w57Armed = false;

                            var el = document.getElementById('obs');
                            new ResizeObserver(function() {
                              if (window.__w57Armed && window.__w57DrainId) {
                                clearTimeout(window.__w57DrainId);
                                window.__w57Events.push('preemptedByObserver');
                              }
                            }).observe(el);

                            window.__armWave57 = function() {
                              setTimeout(function() {
                                requestAnimationFrame(function() {
                                  window.__w57Events.push('raf1_scheduleSlow');
                                  // Older ready timer scheduled during rAF turn, taking ~300ms (> old 250ms cap)
                                  setTimeout(function() {
                                    var t0 = Date.now();
                                    while (Date.now() - t0 < 300) {}
                                    window.__w57Events.push('olderSlowTimer');
                                  }, 0);
                                });
                                requestAnimationFrame(function() {
                                  window.__w57Events.push('raf2_scheduleDrain');
                                  window.__w57Armed = true;
                                  el.style.width = '180px';
                                  window.__w57DrainId = setTimeout(function() {
                                    window.__w57DrainId = 0;
                                    window.__w57Events.push('postRafDrainTimer');
                                  }, 0);
                                });
                              }, 0);
                            };
                          </script>
                        </body></html>
                    """.trimIndent()

                    runtime.loadHtml(html, "https://wave57.local/post-raf-budget")
                    runtime.evaluateJavaScript("window.__armWave57();")
                    runtime.stepPeriodicTick(16f)

                    val log = runtime.evaluateJavaScript("JSON.stringify(window.__w57Events)").second.orEmpty()
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(log).toEqual("""["raf1_scheduleSlow","raf2_scheduleDrain","olderSlowTimer","postRafDrainTimer"]""")
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
