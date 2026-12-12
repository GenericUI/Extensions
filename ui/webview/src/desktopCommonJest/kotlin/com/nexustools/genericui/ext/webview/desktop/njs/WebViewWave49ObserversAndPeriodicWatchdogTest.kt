package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave49Runtime(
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
val webViewWave49ObserversAndPeriodicWatchdogSuite: JestSuiteNode =
    jestSuite("WebViewWave49ObserversAndPeriodicWatchdogTest") {
        describe("Wave 49 coalesced observers and W3C IntersectionObserver spec") {

            test("intersectionObserverHonorsRootMarginSortedThresholdsZeroHeightSentinelDisplayNoneAndCoalescing", timeoutMs = 25_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave49Runtime(jsErrors = jsErrors)
                try {
                    val html = """
                        <!DOCTYPE html>
                        <html>
                        <body style="margin:0;">
                          <div id="sentinel" style="width:100px;height:0px;"></div>
                          <div id="hidden" style="display:none;width:100px;height:50px;"></div>
                          <div id="belowMargin" style="position:absolute;left:0;top:630px;width:100px;height:40px;"></div>
                          <div id="farBelow" style="position:absolute;left:0;top:900px;width:100px;height:40px;"></div>
                          <script>
                            window.__ioCalls = 0;
                            window.__ioResults = {};
                            var io = new IntersectionObserver(function(entries) {
                              window.__ioCalls++;
                              for (var i = 0; i < entries.length; i++) {
                                var e = entries[i];
                                window.__ioResults[e.target.id] = {
                                  isIntersecting: e.isIntersecting,
                                  ratio: e.intersectionRatio
                                };
                              }
                            }, {
                              rootMargin: '0px 0px 10% 0px',
                              threshold: [1.0, 0.25, 0.0, 0.25]
                            });
                            window.__ioMeta = {
                              rootMargin: io.rootMargin,
                              thresholds: io.thresholds.slice()
                            };
                            io.observe(document.getElementById('sentinel'));
                            io.observe(document.getElementById('hidden'));
                            io.observe(document.getElementById('belowMargin'));
                            io.observe(document.getElementById('farBelow'));
                          </script>
                        </body>
                        </html>
                    """.trimIndent()
                    runtime.loadHtml(html, "https://wave49.local/io")
                    runtime.stepPeriodicTick(16f)
                    val check = runtime.evaluateJavaScript(
                        """
                        JSON.stringify({
                          calls: window.__ioCalls,
                          meta: window.__ioMeta,
                          res: window.__ioResults
                        })
                        """.trimIndent()
                    ).second.orEmpty()
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(check).toContain("\"calls\":1")
                    expect(check).toContain("\"rootMargin\":\"0px 0px 10% 0px\"")
                    expect(check).toContain("\"thresholds\":[0,0.25,1]")
                    expect(check).toContain("\"sentinel\":{\"isIntersecting\":true,\"ratio\":1}")
                    expect(check).toContain("\"hidden\":{\"isIntersecting\":false,\"ratio\":0}")
                    expect(check).toContain("\"belowMargin\":{\"isIntersecting\":true")
                    expect(check).toContain("\"farBelow\":{\"isIntersecting\":false,\"ratio\":0}")
                } finally {
                    runtime.dispose()
                }
            }

            test("resizeObserverCoalescesObserveBatchAndOnlyDeliversNewTargetsLater", timeoutMs = 25_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave49Runtime(jsErrors = jsErrors)
                try {
                    val html = """
                        <!DOCTYPE html>
                        <html>
                        <body style="margin:0;">
                          <div id="a" style="width:120px;height:40px;"></div>
                          <div id="b" style="width:200px;height:50px;"></div>
                          <div id="c" style="width:80px;height:30px;"></div>
                          <script>
                            window.__roLog = [];
                            window.__ro = new ResizeObserver(function(entries) {
                              window.__roLog.push(entries.map(function(e) {
                                return e.target.id + ':' + Math.round(e.contentRect.width);
                              }).join(','));
                            });
                            window.__ro.observe(document.getElementById('a'));
                            window.__ro.observe(document.getElementById('b'));
                          </script>
                        </body>
                        </html>
                    """.trimIndent()
                    runtime.loadHtml(html, "https://wave49.local/ro")
                    runtime.stepPeriodicTick(16f)
                    runtime.evaluateJavaScript("window.__ro.observe(document.getElementById('c')); 'ok'")
                    runtime.stepPeriodicTick(16f)
                    val logJson = runtime.evaluateJavaScript("JSON.stringify(window.__roLog)").second
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(logJson).toEqual("[\"a:120,b:200\",\"c:80\"]")
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
