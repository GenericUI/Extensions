package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.time.TimeSource

private fun createWave25TestRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    consoleMessages: MutableList<Pair<String, String>> = ArrayList()
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities(),
        userAgentOverride = null,
        onConsoleMessage = { level, message, _, _ -> consoleMessages.add(level to message) },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = { },
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val webViewWave25PostTimersRafPumpSuite: JestSuiteNode =
    jestSuite("WebViewWave25PostTimersRafPumpTest") {

        it("loadListenerChainedRequestAnimationFramesCompleteDuringInitialLoad", timeoutMs = 30_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave25TestRuntime(jsErrors = jsErrors)
            try {
                val html = """
                    <!DOCTYPE html>
                    <html><body>
                      <script>
                        window.__rafFrames = 0;
                        window.__rafDone = false;
                        window.addEventListener('load', function () {
                          function step() {
                            window.__rafFrames += 1;
                            if (window.__rafFrames < 10) {
                              requestAnimationFrame(step);
                            } else {
                              window.__rafDone = true;
                            }
                          }
                          requestAnimationFrame(step);
                        });
                      </script>
                    </body></html>
                """.trimIndent()

                val loadStart = TimeSource.Monotonic.markNow()
                runtime.loadHtml(html, "https://raf-wave25.test/index.html")
                val loadElapsedMs = loadStart.elapsedNow().inWholeMilliseconds

                expect(jsErrors).toEqual(emptyList<String>())
                expect(loadElapsedMs < 5_000L).toBe(true)
                expect(
                    runtime.evaluateJavaScript("window.__rafFrames + '|' + window.__rafDone").second
                ).toEqual("10|true")
            } finally {
                runtime.dispose()
            }
        }

        it("initialInlineScriptTimeBurnLeavesReserveForPreTimersOnloadAndPostTimers", timeoutMs = 45_000L) {
            val jsErrors = ArrayList<String>()
            val consoleMessages = ArrayList<Pair<String, String>>()
            val runtime = createWave25TestRuntime(jsErrors = jsErrors, consoleMessages = consoleMessages)
            try {
                runtime.engine.resourceLoader.customFetcher = { rawUrl, _ ->
                    if (rawUrl.endsWith("/slow-dyn.js")) {
                        WebResourceResult(
                            url = rawUrl,
                            status = 200,
                            statusText = "OK",
                            mimeType = "application/javascript",
                            bytes = """
                                window.__dynAttemptCount = (window.__dynAttemptCount || 0) + 1;
                                if (window.__dynAttemptCount === 1) {
                                  var spinBudget = function () { return 1; };
                                  while (true) {
                                    spinBudget();
                                  }
                                }
                                window.__dynCompleted = true;
                            """.trimIndent().encodeToByteArray()
                        )
                    } else {
                        null
                    }
                }

                val html = """
                    <!DOCTYPE html>
                    <html><body>
                      <script>
                        window.__inlineBurned = false;
                        window.__preTimerRan = false;
                        window.__onloadRan = false;
                        window.__postTimerRan = false;
                        window.__postRafRan = false;
                        window.__dynAttemptCount = 0;
                        window.__dynCompleted = false;

                        var spinBudget = function () { return 1; };
                        var burnUntil = performance.now() + 1000;
                        while (performance.now() < burnUntil) {
                          spinBudget();
                        }
                        window.__inlineBurned = true;

                        setTimeout(function () {
                          window.__preTimerRan = true;
                        }, 0);

                        setTimeout(function () {
                          var s = document.createElement('script');
                          s.src = 'https://reserve-wave25.test/slow-dyn.js';
                          document.body.appendChild(s);
                        }, 0);

                        window.addEventListener('load', function () {
                          window.__onloadRan = true;
                          setTimeout(function () {
                            window.__postTimerRan = true;
                          }, 0);
                          requestAnimationFrame(function () {
                            window.__postRafRan = true;
                          });
                        });
                      </script>
                    </body></html>
                """.trimIndent()

                val loadStart = TimeSource.Monotonic.markNow()
                runtime.loadHtml(html, "https://reserve-wave25.test/index.html")
                val loadElapsedMs = loadStart.elapsedNow().inWholeMilliseconds

                expect(WebViewWorkerRuntime.DEFAULT_PAGE_SCRIPT_BUDGET_MS).toEqual(120_000L)
                expect(jsErrors).toEqual(emptyList<String>())
                // 1_000ms inline burn + DYNAMIC_SCRIPT_EXEC_BUDGET_MS (24_000ms) + preTimers/onload/postTimers under JaCoCo, still well below 60s page budget.
                expect(loadElapsedMs < 35_000L).toBe(true)
                expect(
                    consoleMessages.any {
                        it.first == "warn" && it.second.contains("Aborted script 'https://reserve-wave25.test/slow-dyn.js'")
                    }
                ).toBe(true)
                expect(
                    runtime.evaluateJavaScript(
                        "[window.__inlineBurned, window.__preTimerRan, window.__onloadRan, window.__postTimerRan, window.__postRafRan, window.__dynAttemptCount, window.__dynCompleted].join('|')"
                    ).second
                ).toEqual("true|true|true|true|true|1|false")

                runtime.stepPeriodicTick(16f)

                expect(jsErrors).toEqual(emptyList<String>())
                expect(
                    runtime.evaluateJavaScript(
                        "[window.__dynAttemptCount, window.__dynCompleted].join('|')"
                    ).second
                ).toEqual("2|true")
            } finally {
                runtime.dispose()
            }
        }
    }
