package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave48Runtime(
    pageScriptBudgetMs: Long = WebViewWorkerRuntime.DEFAULT_PAGE_SCRIPT_BUDGET_MS,
    jsErrors: MutableList<String> = ArrayList(),
    consoleLogs: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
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
        onWebMessageToHost = { },
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
        pageScriptBudgetMs = pageScriptBudgetMs
    )
}

@JestSuite
val webViewWave48SetAttributeImageLoadAndPerTaskWatchdogSuite: JestSuiteNode =
    jestSuite("WebViewWave48SetAttributeImageLoadAndPerTaskWatchdogTest") {
        describe("Wave 48 setAttribute image loading and per-task watchdog clock resets") {

            test("imgSetAttributeSrcAndPictureSourceSetAttributeSrcsetTriggerLoadEventAndDecode", timeoutMs = 25_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave48Runtime(jsErrors = jsErrors)
                try {
                    val html = """
                        <!DOCTYPE html>
                        <html><body>
                          <canvas id="png-gen" width="4" height="4"></canvas>
                          <img id="a" />
                          <picture>
                            <source id="s" />
                            <img id="b" />
                          </picture>
                          <script>
                            var gen = document.getElementById('png-gen');
                            var gctx = gen.getContext('2d');
                            gctx.fillStyle = '#ff0000';
                            gctx.fillRect(0, 0, 4, 4);
                            var pngDataUrl = gen.toDataURL('image/png');

                            var a = document.getElementById('a');
                            var s = document.getElementById('s');
                            var b = document.getElementById('b');
                            window.__loadCountA = 0;
                            window.__loadCountB = 0;
                            a.addEventListener('load', function() {
                              window.__loadCountA++;
                              a.classList.add('loaded');
                            });
                            b.addEventListener('load', function() {
                              window.__loadCountB++;
                              b.classList.add('loaded');
                            });

                            a.setAttribute('src', pngDataUrl);
                            s.setAttribute('srcset', pngDataUrl);
                          </script>
                        </body></html>
                    """.trimIndent()

                    runtime.loadHtml(html, "https://wave48-img-attr.local/")
                    runtime.stepPeriodicTick(16f)

                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(runtime.evaluateJavaScript("window.__loadCountA").second).toEqual("1")
                    expect(runtime.evaluateJavaScript("window.__loadCountB").second).toEqual("1")
                    expect(runtime.evaluateJavaScript("document.getElementById('a').classList.contains('loaded')").second).toEqual("true")
                    expect(runtime.evaluateJavaScript("document.getElementById('b').classList.contains('loaded')").second).toEqual("true")
                    expect(runtime.evaluateJavaScript("document.getElementById('a').complete").second).toEqual("true")
                    expect(runtime.evaluateJavaScript("document.getElementById('b').complete").second).toEqual("true")
                    expect(runtime.evaluateJavaScript("document.getElementById('a').naturalWidth").second).toEqual("4")
                    expect(runtime.evaluateJavaScript("document.getElementById('b').naturalWidth").second).toEqual("4")
                } finally {
                    runtime.dispose()
                }
            }

            test("perTaskHardWatchdogDoesNotCumulativelyAbortSequentialSlowTasks", timeoutMs = 25_000L) {
                val jsErrors = ArrayList<String>()
                val consoleLogs = ArrayList<String>()
                val runtime = createWave48Runtime(
                    pageScriptBudgetMs = 4_000L,
                    jsErrors = jsErrors,
                    consoleLogs = consoleLogs
                )
                try {
                    val html = """
                        <!DOCTYPE html>
                        <html><body>
                          <div id="status">init</div>
                          <script>
                            function busySpinMs(ms) {
                              var t0 = Date.now();
                              while (Date.now() - t0 < ms) {}
                            }
                            window.__wave48FinallyOk = true;
                            window.__wave48Steps = [];

                            window.addEventListener('load', function() {
                              setTimeout(function() {
                                try {
                                  busySpinMs(250);
                                  window.__wave48Steps.push('t1');
                                } catch (e) {
                                  window.__wave48FinallyOk = false;
                                }
                                Promise.resolve().then(function() {
                                  busySpinMs(250);
                                  window.__wave48Steps.push('m1');
                                  requestAnimationFrame(function() {
                                    busySpinMs(250);
                                    window.__wave48Steps.push('raf');
                                    Promise.resolve().then(function() {
                                      busySpinMs(250);
                                      window.__wave48Steps.push('m2');
                                      document.getElementById('status').textContent = window.__wave48Steps.join(',');
                                    });
                                  });
                                });
                              }, 0);
                            });
                          </script>
                        </body></html>
                    """.trimIndent()

                    runtime.loadHtml(html, "https://wave48-watchdog.local/")
                    runtime.stepPeriodicTick(16f)

                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(consoleLogs.any { it.contains("aborted=true") }).toBe(false)
                    expect(runtime.evaluateJavaScript("window.__wave48FinallyOk").second).toEqual("true")
                    expect(runtime.evaluateJavaScript("window.__wave48Steps.join(',')").second).toEqual("t1,m1,raf,m2")
                    expect(runtime.evaluateJavaScript("document.getElementById('status').textContent").second).toEqual("t1,m1,raf,m2")
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
