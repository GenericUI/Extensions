package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.runtime.EventLoop
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

private fun createWave54Runtime(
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
val webViewWave54ImageOnloadSingleHopAndTimerFairnessSuite: JestSuiteNode =
    jestSuite("WebViewWave54ImageOnloadSingleHopAndTimerFairnessTest") {
        describe("Wave 54 single-hop async img onload and periodic timer/rAF starvation protection") {

            test("imgOnloadFiresAsyncInSingleTimerHopAndAppliesVisibilityInherit", timeoutMs = 25_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave54Runtime(jsErrors = jsErrors)
                try {
                    val html = """
                        <!DOCTYPE html>
                        <html>
                        <head>
                          <style>
                            .ytCoreImageHost { visibility: hidden; display: inline-block; width: 20px; height: 20px; }
                            .ytCoreImageLoaded { visibility: inherit; }
                          </style>
                        </head>
                        <body>
                          <canvas id="gen" width="4" height="4"></canvas>
                          <script>
                            var c = document.getElementById('gen');
                            var ctx = c.getContext('2d');
                            ctx.fillStyle = '#336699';
                            ctx.fillRect(0, 0, 4, 4);
                            window.__wave54Png = c.toDataURL('image/png');
                            window.__wave54OnloadSync = false;
                            window.__wave54OnloadCount = 0;

                            window.__armWave54Img = function() {
                              var img = document.createElement('img');
                              img.id = 'targetImg';
                              img.className = 'ytCoreImageHost';
                              img.onload = function(e) {
                                e.target.classList.add('ytCoreImageLoaded');
                                window.__wave54OnloadCount++;
                              };
                              document.body.appendChild(img);
                              img.src = window.__wave54Png;
                              window.__wave54OnloadSync = window.__wave54OnloadCount > 0;
                            };
                          </script>
                        </body>
                        </html>
                    """.trimIndent()

                    runtime.loadHtml(html, "https://wave54.local/single-hop-onload")
                    // Schedule the arming callback with a delay so we control the exact single timer turn via stepPeriodicTick
                    runtime.evaluateJavaScript("window.__armWave54Img();")
                    // evaluateJavaScript pumps 1 iteration which already executes the single-hop timer (imgLoad + onload in one hop)
                    val afterOneHop = runtime.evaluateJavaScript(
                        """
                        JSON.stringify({
                          sync: window.__wave54OnloadSync,
                          count: window.__wave54OnloadCount,
                          vis: getComputedStyle(document.getElementById('targetImg')).visibility,
                          loaded: document.getElementById('targetImg').classList.contains('ytCoreImageLoaded')
                        })
                        """.trimIndent()
                    ).second.orEmpty()

                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(afterOneHop).toContain("\"sync\":false")
                    expect(afterOneHop).toContain("\"count\":1")
                    expect(afterOneHop).toContain("\"vis\":\"visible\"")
                    expect(afterOneHop).toContain("\"loaded\":true")
                } finally {
                    runtime.dispose()
                }
            }

            test("heavyMicrotaskInPeriodicTickDoesNotStarveReadyTimerOrRaf", timeoutMs = 25_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave54Runtime(jsErrors = jsErrors)
                try {
                    val html = """
                        <!DOCTYPE html>
                        <html><body>
                          <script>
                            window.__wave54TimerRan = 0;
                            window.__wave54RafRan = 0;
                          </script>
                        </body></html>
                    """.trimIndent()

                    runtime.loadHtml(html, "https://wave54.local/timer-fairness")
                    // Arm a delayed timer that also schedules a rAF callback so evaluateJavaScript does not fire it early
                    runtime.evaluateJavaScript(
                        """
                        window.__wave54TimerRan = 0;
                        window.__wave54RafRan = 0;
                        setTimeout(function() {
                          window.__wave54TimerRan++;
                          requestAnimationFrame(function() {
                            window.__wave54RafRan++;
                          });
                        }, 60);
                        """
                    )
                    delay(75L)
                    // Queue a heavy microtask (>1500ms PERIODIC_TICK_BUDGET_MS) right before stepPeriodicTick.
                    EventLoop.queueMicrotask {
                        runBlocking { delay(1_600L) }
                    }
                    // On stepPeriodicTick(16f), drainMicrotasks exceeds budgetMs (softYield becomes true),
                    // yet iterationIndex == 0 must STILL flush the ready timer and its queued rAF.
                    runtime.stepPeriodicTick(16f)

                    val counts = runtime.evaluateJavaScript(
                        """JSON.stringify({ timer: window.__wave54TimerRan, raf: window.__wave54RafRan })"""
                    ).second.orEmpty()
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(counts).toEqual("""{"timer":1,"raf":1}""")
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
