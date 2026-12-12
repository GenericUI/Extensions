package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebViewKNodeBootstrap
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave35Runtime(
    jsErrors: MutableList<String> = ArrayList(),
    consoleLogs: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities(),
        userAgentOverride = null,
        onConsoleMessage = { lvl, msg, _, _ -> consoleLogs.add("$lvl:$msg") },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val webViewWave35PumpCycleAndPeriodicTickSuite: JestSuiteNode =
    jestSuite("WebViewWave35PumpCycleAndPeriodicTickTest") {

        it("loadUrlCompletes20ChainedRafIdleTimeoutHydrationStagesWithinPostLoadPump", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val consoleLogs = ArrayList<String>()
            val runtime = createWave35Runtime(jsErrors = jsErrors, consoleLogs = consoleLogs)
            try {
                runtime.loadHtml(
                    """
                    <!DOCTYPE html>
                    <html><body>
                      <div id="out">0</div>
                      <script>
                        window.__stages = 0;
                        window.addEventListener('load', function() {
                          function step(n) {
                            window.__stages = n;
                            document.getElementById('out').textContent = String(n);
                            if (n >= 20) {
                              window.__hydrationDone = true;
                              return;
                            }
                            if (n % 3 === 0) {
                              requestAnimationFrame(function() { step(n + 1); });
                            } else if (n % 3 === 1) {
                              requestIdleCallback(function() { step(n + 1); });
                            } else {
                              setTimeout(function() { step(n + 1); }, 0);
                            }
                          }
                          step(1);
                        });
                      </script>
                    </body></html>
                    """.trimIndent(),
                    "https://wave35.test/multi-stage-hydration.html"
                )

                expect(jsErrors).toEqual(emptyList<String>())
                val res = runtime.evaluateJavaScript(
                    "JSON.stringify({ stages: window.__stages, done: !!window.__hydrationDone, text: document.getElementById('out').textContent })"
                ).second.orEmpty()
                expect(res).toContain(""""stages":20""")
                expect(res).toContain(""""done":true""")
                expect(res).toContain(""""text":"20"""")
            } finally {
                runtime.dispose()
            }
        }

        it("stepPeriodicTickRunsQueuedCallbacksWithoutDestructiveAbortAndExitsCleanlyWhenIdle", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val consoleLogs = ArrayList<String>()
            val runtime = createWave35Runtime(jsErrors = jsErrors, consoleLogs = consoleLogs)
            try {
                runtime.loadHtml(
                    """
                    <!DOCTYPE html>
                    <html><body>
                      <div id="status">init</div>
                      <script>
                        window.__tickCount = 0;
                        window.scheduleWork = function() {
                          setTimeout(function() {
                            window.__tickCount++;
                            requestAnimationFrame(function() {
                              window.__tickCount++;
                              document.getElementById('status').textContent = 'done:' + window.__tickCount;
                            });
                          }, 0);
                        };
                      </script>
                    </body></html>
                    """.trimIndent(),
                    "https://wave35.test/periodic-tick.html"
                )

                runtime.evaluateJavaScript("window.scheduleWork()")
                runtime.stepPeriodicTick(16f)
                runtime.stepPeriodicTick(16f)

                expect(jsErrors).toEqual(emptyList<String>())
                val res = runtime.evaluateJavaScript(
                    "JSON.stringify({ count: window.__tickCount, status: document.getElementById('status').textContent })"
                ).second.orEmpty()
                expect(res).toContain(""""count":2""")
                expect(res).toContain(""""status":"done:2"""")
                expect(consoleLogs.any { it.contains("[TimerDiag]") }).toBe(false)
            } finally {
                runtime.dispose()
            }
        }
    }
