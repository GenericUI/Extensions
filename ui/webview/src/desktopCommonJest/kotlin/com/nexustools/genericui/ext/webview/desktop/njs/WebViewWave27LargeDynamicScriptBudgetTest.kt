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

private fun createWave27TestRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    consoleMessages: MutableList<Pair<String, String>> = ArrayList(),
    pageScriptBudgetMs: Long = WebViewWorkerRuntime.DEFAULT_PAGE_SCRIPT_BUDGET_MS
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
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
        pageScriptBudgetMs = pageScriptBudgetMs
    )
}

@JestSuite
val webViewWave27LargeDynamicScriptBudgetSuite: JestSuiteNode =
    jestSuite("WebViewWave27LargeDynamicScriptBudgetTest") {

        it("largeDynamicScriptReceivesMoreThan4sBudgetWhenPageBudgetAllows", timeoutMs = 30_000L) {
            val jsErrors = ArrayList<String>()
            val consoleMessages = ArrayList<Pair<String, String>>()
            val runtime = createWave27TestRuntime(
                jsErrors = jsErrors,
                consoleMessages = consoleMessages,
                pageScriptBudgetMs = 25_000L
            )
            try {
                runtime.engine.resourceLoader.customFetcher = { rawUrl, _ ->
                    if (rawUrl.endsWith("/large-dyn.js")) {
                        WebResourceResult(
                            url = rawUrl,
                            status = 200,
                            statusText = "OK",
                            mimeType = "application/javascript",
                            bytes = """
                                var dynStart = Date.now();
                                var spinStep = function () { return Date.now(); };
                                while ((spinStep() - dynStart) < 4200) {
                                }
                                window.__dynElapsedMs = Date.now() - dynStart;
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
                        window.__onloadRan = false;
                        window.__postTimerRan = false;
                        window.__dynScriptLoadRan = false;
                        window.__dynCompleted = false;
                        window.__dynElapsedMs = 0;

                        window.addEventListener('load', function () {
                          window.__onloadRan = true;
                          setTimeout(function () {
                            window.__postTimerRan = true;
                          }, 0);
                        });

                        setTimeout(function () {
                          var s = document.createElement('script');
                          s.src = 'https://wave27.test/large-dyn.js';
                          s.addEventListener('load', function () {
                            window.__dynScriptLoadRan = true;
                          });
                          document.body.appendChild(s);
                        }, 0);
                      </script>
                    </body></html>
                """.trimIndent()

                runtime.loadHtml(html, "https://wave27.test/index.html")

                expect(jsErrors).toEqual(emptyList<String>())
                expect(
                    consoleMessages.any {
                        it.first == "warn" && it.second.contains("Aborted script 'https://wave27.test/large-dyn.js'")
                    }
                ).toBe(false)
                expect(
                    runtime.evaluateJavaScript(
                        "[window.__onloadRan, window.__postTimerRan, window.__dynScriptLoadRan, window.__dynCompleted].join('|')"
                    ).second
                ).toEqual("true|true|true|true")
                val dynElapsedMs = runtime.evaluateJavaScript("window.__dynElapsedMs").second?.toDoubleOrNull() ?: 0.0
                expect(dynElapsedMs >= 4200.0).toBe(true)
            } finally {
                runtime.dispose()
            }
        }

        it("infiniteLoopDynamicScriptStillPreservesReserveForOnloadAndPostTimers", timeoutMs = 30_000L) {
            val jsErrors = ArrayList<String>()
            val consoleMessages = ArrayList<Pair<String, String>>()
            val runtime = createWave27TestRuntime(
                jsErrors = jsErrors,
                consoleMessages = consoleMessages,
                pageScriptBudgetMs = 14_000L
            )
            try {
                runtime.engine.resourceLoader.customFetcher = { rawUrl, _ ->
                    if (rawUrl.endsWith("/infinite-dyn.js")) {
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
                        window.__onloadRan = false;
                        window.__postTimerRan = false;
                        window.__dynAttemptCount = 0;
                        window.__dynCompleted = false;

                        window.addEventListener('load', function () {
                          window.__onloadRan = true;
                          setTimeout(function () {
                            window.__postTimerRan = true;
                          }, 0);
                        });

                        setTimeout(function () {
                          var s = document.createElement('script');
                          s.src = 'https://reserve-wave27.test/infinite-dyn.js';
                          document.body.appendChild(s);
                        }, 0);
                      </script>
                    </body></html>
                """.trimIndent()

                val loadStart = TimeSource.Monotonic.markNow()
                runtime.loadHtml(html, "https://reserve-wave27.test/index.html")
                val loadElapsedMs = loadStart.elapsedNow().inWholeMilliseconds

                expect(jsErrors).toEqual(emptyList<String>())
                expect(loadElapsedMs < 11_000L).toBe(true)
                expect(
                    consoleMessages.any {
                        it.first == "warn" && it.second.contains("Aborted script 'https://reserve-wave27.test/infinite-dyn.js'")
                    }
                ).toBe(true)
                expect(
                    runtime.evaluateJavaScript(
                        "[window.__onloadRan, window.__postTimerRan, window.__dynAttemptCount, window.__dynCompleted].join('|')"
                    ).second
                ).toEqual("true|true|1|false")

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
