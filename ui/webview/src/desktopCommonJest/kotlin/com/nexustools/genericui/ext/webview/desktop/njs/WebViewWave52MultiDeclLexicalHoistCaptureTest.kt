package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave52Runtime(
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
val webViewWave52MultiDeclLexicalHoistCaptureSuite: JestSuiteNode =
    jestSuite("WebViewWave52MultiDeclLexicalHoistCaptureTest") {
        describe("Wave 52 multi-declarator let/const capture preallocation for hoisted closures") {

            test("multiDeclaratorLetAndConstCapturedByHoistedFunctionAndNestedClosure", timeoutMs = 25_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave52Runtime(jsErrors = jsErrors)
                try {
                    val html = """
                        <!DOCTYPE html>
                        <html><body>
                          <script>
                            function makeLetCapture(payload) {
                              let box = payload || {}, M = box.fn, bias = box.bias;
                              function u() {
                                return (function() { return M() + bias; }).call(this);
                              }
                              return {
                                direct: u(),
                                delayed: function() { return u(); }
                              };
                            }

                            function makeConstCapture(payload) {
                              const box = payload || {}, M = box.fn, bias = box.bias;
                              function u() {
                                return (function() { return M() * bias; }).call(this);
                              }
                              return {
                                direct: u(),
                                delayed: function() { return u(); }
                              };
                            }

                            var rLet = makeLetCapture({ fn: function() { return 40; }, bias: 2 });
                            var rConst = makeConstCapture({ fn: function() { return 6; }, bias: 7 });
                            window.__wave52A = JSON.stringify({
                              letDirect: rLet.direct,
                              letDelayed: rLet.delayed(),
                              constDirect: rConst.direct,
                              constDelayed: rConst.delayed()
                            });
                          </script>
                        </body></html>
                    """.trimIndent()

                    runtime.loadHtml(html, "https://wave52.local/let-const-hoist")
                    val res = runtime.evaluateJavaScript("window.__wave52A").second.orEmpty()
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(res).toEqual("""{"letDirect":42,"letDelayed":42,"constDirect":42,"constDelayed":42}""")
                } finally {
                    runtime.dispose()
                }
            }

            test("es6DestructuredObjectParamsArrowWithHoistedFunctionAndOptionalChaining", timeoutMs = 25_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave52Runtime(jsErrors = jsErrors)
                try {
                    val html = """
                        <!DOCTYPE html>
                        <html><body>
                          <script>
                            const wizComponent = ({ data: M, extra: l }) => {
                              function F() {
                                return l?.() ?? 'none';
                              }
                              function u() {
                                const t = M()?.inlinePlayerData?.maxPlaybackLengthSec;
                                let n = t !== void 0 ? t * 1000 : -1;
                                return F() + ':' + n;
                              }
                              return () => u();
                            };

                            const runner = wizComponent({
                              data: () => ({ inlinePlayerData: { maxPlaybackLengthSec: 12 } }),
                              extra: () => 'sec'
                            });
                            window.__wave52B = runner();
                          </script>
                        </body></html>
                    """.trimIndent()

                    runtime.loadHtml(html, "https://wave52.local/destructured-arrow-hoist")
                    val res = runtime.evaluateJavaScript("window.__wave52B").second.orEmpty()
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(res).toEqual("sec:12000")
                } finally {
                    runtime.dispose()
                }
            }

            test("multiDeclaratorLetWithArrayRestDestructuringCapturedByHoistedFunction", timeoutMs = 25_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave52Runtime(jsErrors = jsErrors)
                try {
                    val html = """
                        <!DOCTYPE html>
                        <html><body>
                          <script>
                            function computeRest() {
                              let a = 10, [first, ...rest] = [1, 2, 3, 4];
                              function inner() {
                                return a + first + rest.length;
                              }
                              return inner();
                            }
                            window.__wave52C = computeRest();
                          </script>
                        </body></html>
                    """.trimIndent()

                    runtime.loadHtml(html, "https://wave52.local/multi-destr-rest")
                    val res = runtime.evaluateJavaScript("window.__wave52C").second.orEmpty()
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(res).toEqual("14")
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
