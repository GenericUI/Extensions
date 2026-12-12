package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave71Runtime(jsErrors: MutableList<String> = ArrayList()): WebViewWorkerRuntime {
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
val webViewWave71ObserverTwoPhaseBatchingSuite: JestSuiteNode =
    jestSuite("WebViewWave71ObserverTwoPhaseBatchingTest") {
        describe("Wave 71 W3C two-phase gather-then-broadcast for IntersectionObserver and ResizeObserver") {

            test("intersectionObserversGatherAllBeforeInvokingCallbacks", timeoutMs = 15_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave71Runtime(jsErrors = jsErrors)
                try {
                    runtime.loadHtml(
                        """
                        <!DOCTYPE html>
                        <html>
                        <body style="margin:0;">
                          <div id="io1" style="width:100px;height:50px;"></div>
                          <div id="io2" style="width:100px;height:50px;"></div>
                        </body>
                        </html>
                        """.trimIndent(),
                        "https://wave71.local/io-batch"
                    )
                    runtime.evaluateJavaScript(
                        """
                        window.__io1Calls = 0;
                        window.__io2Seen = [];
                        const el1 = document.getElementById('io1');
                        const el2 = document.getElementById('io2');
                        const io1 = new IntersectionObserver((entries) => {
                          window.__io1Calls++;
                          el2.style.display = 'none';
                          const extra = document.createElement('div');
                          extra.style.width = '10px';
                          extra.style.height = '10px';
                          document.body.appendChild(extra);
                        });
                        const io2 = new IntersectionObserver((entries) => {
                          for (const e of entries) {
                            window.__io2Seen.push(e.isIntersecting);
                          }
                        });
                        io1.observe(el1);
                        io2.observe(el2);
                        """.trimIndent()
                    )
                    // evaluateJavaScript runs observe() microtask (gather both -> [true], io1 hides el2) and then
                    // pumpCycle's syncLayoutAndEvaluateObservers() (gather -> [false]).
                    // Without two-phase batching, io2 would already see el2 hidden on the very first pass ([false]).
                    val result = runtime.evaluateJavaScript(
                        "JSON.stringify({ io1: window.__io1Calls, io2Seen: window.__io2Seen })"
                    ).second.orEmpty()
                    expect(result).toContain("\"io1\":1")
                    expect(result).toContain("\"io2Seen\":[true,false]")
                    expect(jsErrors).toEqual(emptyList<String>())
                } finally {
                    runtime.dispose()
                }
            }

            test("resizeObserversGatherAllBeforeInvokingCallbacks", timeoutMs = 15_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave71Runtime(jsErrors = jsErrors)
                try {
                    runtime.loadHtml(
                        """
                        <!DOCTYPE html>
                        <html>
                        <body style="margin:0;">
                          <div id="ro1" style="width:100px;height:50px;"></div>
                          <div id="ro2" style="width:120px;height:60px;"></div>
                        </body>
                        </html>
                        """.trimIndent(),
                        "https://wave71.local/ro-batch"
                    )
                    runtime.evaluateJavaScript(
                        """
                        window.__ro2Widths = [];
                        const r1 = document.getElementById('ro1');
                        const r2 = document.getElementById('ro2');
                        const ro1 = new ResizeObserver(() => {
                          r2.style.width = '220px';
                        });
                        const ro2 = new ResizeObserver((entries) => {
                          for (const e of entries) {
                            window.__ro2Widths.push(Math.round(e.contentRect.width));
                          }
                        });
                        ro1.observe(r1);
                        ro2.observe(r2);
                        """.trimIndent()
                    )
                    // evaluateJavaScript runs observe() microtask (gather both -> [120], ro1 widens r2 to 220px) and
                    // then pumpCycle's syncLayoutAndEvaluateObservers() (gather -> [220]).
                    // Without two-phase batching, ro2 would only ever observe [220].
                    val widths = runtime.evaluateJavaScript("JSON.stringify(window.__ro2Widths)").second.orEmpty()
                    expect(widths).toEqual("[120,220]")
                    expect(jsErrors).toEqual(emptyList<String>())
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
