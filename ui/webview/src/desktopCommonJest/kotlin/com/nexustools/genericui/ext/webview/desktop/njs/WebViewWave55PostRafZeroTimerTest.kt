package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay

private fun createWave55Runtime(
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
val webViewWave55PostRafZeroTimerSuite: JestSuiteNode =
    jestSuite("WebViewWave55PostRafZeroTimerTest") {
        describe("Wave 55 post-rAF ready-timer turn") {

            test("zeroDelayTimerScheduledInsideRafRunsBeforeNextTickOrObserverPreemption", timeoutMs = 25_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave55Runtime(jsErrors = jsErrors)
                try {
                    val html = """
                        <!DOCTYPE html>
                        <html><body>
                          <div id="obs"></div>
                          <script>
                            window.__events = [];
                            window.__drainTimerId = 0;
                            window.__cancelIfDeferred = false;

                            var target = document.getElementById('obs');
                            var ro = new ResizeObserver(function() {
                              if (window.__cancelIfDeferred && window.__drainTimerId) {
                                clearTimeout(window.__drainTimerId);
                                window.__events.push('cancelledByObserver');
                              }
                            });
                            ro.observe(target);

                            window.__armPostRafChain = function() {
                              requestAnimationFrame(function() {
                                window.__events.push('raf');
                                window.__cancelIfDeferred = true;
                                target.style.width = '120px';
                                window.__drainTimerId = setTimeout(function() {
                                  window.__drainTimerId = 0;
                                  window.__events.push('postRafZeroTimer');
                                }, 0);
                              });
                            };
                          </script>
                        </body></html>
                    """.trimIndent()

                    runtime.loadHtml(html, "https://wave55.local/post-raf-timer")
                    runtime.evaluateJavaScript("window.__armPostRafChain();")
                    runtime.stepPeriodicTick(16f)

                    val log = runtime.evaluateJavaScript("JSON.stringify(window.__events)").second.orEmpty()
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(log).toEqual("""["raf","postRafZeroTimer"]""")
                } finally {
                    runtime.dispose()
                }
            }

            test("postRafZeroDelayTimerStillRunsWhenRafExceedsSoftPeriodicBudget", timeoutMs = 25_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave55Runtime(jsErrors = jsErrors)
                try {
                    val html = """
                        <!DOCTYPE html>
                        <html><body>
                          <div id="obs2"></div>
                          <script>
                            window.__w55Events = [];
                            window.__w55DrainId = 0;
                            window.__w55Armed = false;

                            var el = document.getElementById('obs2');
                            new ResizeObserver(function() {
                              if (window.__w55Armed && window.__w55DrainId) {
                                clearTimeout(window.__w55DrainId);
                                window.__w55Events.push('preemptedBetweenTicks');
                              }
                            }).observe(el);

                            window.__armHeavyRaf = function() {
                              // Schedule rAF behind a slight timer so it executes inside stepPeriodicTick (not evaluateJavaScript)
                              setTimeout(function() {
                                requestAnimationFrame(function() {
                                  // Busy-wait past 1500ms PERIODIC_TICK_BUDGET_MS to trigger softYield = true
                                  var start = Date.now();
                                  while (Date.now() - start < 1600) {}
                                  window.__w55Events.push('heavyRaf');
                                  window.__w55Armed = true;
                                  el.style.width = '200px';
                                  window.__w55DrainId = setTimeout(function() {
                                    window.__w55DrainId = 0;
                                    window.__w55Events.push('postHeavyRafZeroTimer');
                                  }, 0);
                                });
                              }, 40);
                            };
                          </script>
                        </body></html>
                    """.trimIndent()

                    runtime.loadHtml(html, "https://wave55.local/heavy-raf-zero-timer")
                    runtime.evaluateJavaScript("window.__armHeavyRaf();")
                    delay(55L)
                    runtime.stepPeriodicTick(16f)

                    val log = runtime.evaluateJavaScript("JSON.stringify(window.__w55Events)").second.orEmpty()
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(log).toEqual("""["heavyRaf","postHeavyRafZeroTimer"]""")
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
