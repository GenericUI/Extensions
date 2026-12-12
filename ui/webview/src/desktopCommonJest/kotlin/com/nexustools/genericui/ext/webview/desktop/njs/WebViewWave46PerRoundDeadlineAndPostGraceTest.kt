package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave46WorkerRuntime(
    pageScriptBudgetMs: Long,
    jsErrors: MutableList<String>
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
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
        pageScriptBudgetMs = pageScriptBudgetMs
    )
}

@JestSuite
val webViewWave46PerRoundDeadlineAndPostGraceSuite: JestSuiteNode =
    jestSuite("WebViewWave46PerRoundDeadlineAndPostGraceTest") {
        describe("Wave 46 per-round watchdog & post-onload grace budget") {

            test("postOnloadChainedTimersMicrotasksAndRafCompleteDuringPostGraceBudget", timeoutMs = 25_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave46WorkerRuntime(pageScriptBudgetMs = 250L, jsErrors = jsErrors)
                try {
                    val html = """
                        <!DOCTYPE html>
                        <html><body>
                          <div id="target">initial</div>
                          <script>
                            window.__wave46PreFinallyIntact = false;
                            window.__wave46PostSteps = [];

                            // Consume ~300ms inside preTimers timer while still protecting JS try/finally with per-round deadline.
                            setTimeout(function() {
                              var guard = true;
                              try {
                                var start = Date.now();
                                while (Date.now() - start < 300) {
                                  // Exhaust pageScriptBudgetMs (250ms) inside preTimers so postTimers runs the grace branch.
                                }
                              } finally {
                                window.__wave46PreFinallyIntact = guard;
                              }
                            }, 0);

                            window.addEventListener("load", function() {
                              setTimeout(function() {
                                window.__wave46PostSteps.push("t1");
                                Promise.resolve("m1").then(function(tag) {
                                  window.__wave46PostSteps.push(tag);
                                  requestAnimationFrame(function() {
                                    window.__wave46PostSteps.push("raf");
                                    setTimeout(function() {
                                      window.__wave46PostSteps.push("t2");
                                      document.getElementById("target").textContent = window.__wave46PostSteps.join(",");
                                    }, 0);
                                  });
                                });
                              }, 0);
                            });
                          </script>
                        </body></html>
                    """.trimIndent()
                    runtime.loadHtml(html, "https://wave46-postgrace.test/")

                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(runtime.evaluateJavaScript("window.__wave46PreFinallyIntact").second).toEqual("true")
                    expect(runtime.evaluateJavaScript("window.__wave46PostSteps.join(',')").second).toEqual("t1,m1,raf,t2")
                    expect(runtime.evaluateJavaScript("document.getElementById('target').textContent").second).toEqual("t1,m1,raf,t2")
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
