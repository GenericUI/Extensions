package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.math.abs

private fun createWave44TestRuntime(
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

private fun pumpWave44Runtime(runtime: WebViewWorkerRuntime, steps: Int = 12) {
    for (step in 0 until steps) {
        runBlocking { delay(10L) }
        runtime.stepPeriodicTick(16f)
    }
}

@JestSuite
val webViewWave44EventTargetAndAsyncVarHoistSuite: JestSuiteNode =
    jestSuite("WebViewWave44EventTargetAndAsyncVarHoistTest") {
        describe("Wave 44 EventTarget.prototype dispatch, handleEvent, clock alignment, and async var hoisting") {

            test("eventTargetPrototypeCallRoutesToReceiverElementAndDoesNotLeak", timeoutMs = 30_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave44TestRuntime(jsErrors)
                try {
                    val html = """
                        <!DOCTYPE html>
                        <html><body>
                          <div id="el1"></div>
                          <div id="el2"></div>
                          <script>
                            var el1 = document.getElementById("el1");
                            var el2 = document.getElementById("el2");
                            var log1 = [];
                            var log2 = [];
                            el1.addEventListener("query-matches-changed", function(e) {
                              log1.push("direct:" + (e.detail && e.detail.value));
                            });
                            EventTarget.prototype.addEventListener.call(el2, "query-matches-changed", function(e) {
                              log2.push("proto:" + (e.detail && e.detail.value));
                            });
                            EventTarget.prototype.dispatchEvent.call(
                              el1,
                              new CustomEvent("query-matches-changed", { detail: { value: true } })
                            );
                            el2.dispatchEvent(
                              new CustomEvent("query-matches-changed", { detail: { value: false } })
                            );
                            window.__etProtoResult = log1.join(",") + "|" + log2.join(",");
                          </script>
                        </body></html>
                    """.trimIndent()
                    runtime.loadHtml(html, "https://wave44-etproto.test/")
                    pumpWave44Runtime(runtime, steps = 4)
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(runtime.evaluateJavaScript("window.__etProtoResult").second)
                        .toEqual("direct:true|proto:false")
                } finally {
                    runtime.dispose()
                }
            }

            test("eventTargetSupportsHandleEventListenerObject", timeoutMs = 30_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave44TestRuntime(jsErrors)
                try {
                    val html = """
                        <!DOCTYPE html>
                        <html><body>
                          <div id="target"></div>
                          <script>
                            var target = document.getElementById("target");
                            var listenerObj = {
                              count: 0,
                              selfOk: false,
                              handleEvent: function(e) {
                                this.selfOk = (this === listenerObj);
                                this.count += (e.detail && e.detail.n) || 0;
                              }
                            };
                            target.addEventListener("inc", listenerObj);
                            target.dispatchEvent(new CustomEvent("inc", { detail: { n: 3 } }));
                            target.dispatchEvent(new CustomEvent("inc", { detail: { n: 4 } }));
                            target.removeEventListener("inc", listenerObj);
                            target.dispatchEvent(new CustomEvent("inc", { detail: { n: 100 } }));
                            window.__handleEventResult = listenerObj.selfOk + ":" + listenerObj.count;
                          </script>
                        </body></html>
                    """.trimIndent()
                    runtime.loadHtml(html, "https://wave44-handleevent.test/")
                    pumpWave44Runtime(runtime, steps = 4)
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(runtime.evaluateJavaScript("window.__handleEventResult").second)
                        .toEqual("true:7")
                } finally {
                    runtime.dispose()
                }
            }

            test("asyncFunctionHoistsVarDeclarationsAcrossAwaitIfTryAndForBlocks", timeoutMs = 30_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave44TestRuntime(jsErrors)
                try {
                    val html = """
                        <!DOCTYPE html>
                        <html><body>
                        <script>
                          window.__w44VarHoist = "";
                          async function computeValues(cond) {
                            function inner() {
                              var Y = 99;
                              return Y;
                            }
                            if (cond) {
                              var Y = await Promise.resolve(10);
                            }
                            var innerVal = inner();
                            try {
                              var Z = await Promise.resolve(Y + 5);
                            } catch (e) {
                              Z = -1;
                            }
                            for (var i = 0; i < 2; i++) {
                              var loopAcc = (loopAcc || 0) + await Promise.resolve(i + 1);
                            }
                            var tail = await Promise.resolve(Z + i + loopAcc + innerVal);
                            return Y + ":" + Z + ":" + i + ":" + loopAcc + ":" + tail;
                          }
                          computeValues(true).then(function(res) {
                            window.__w44VarHoist = res;
                          });
                        </script>
                        </body></html>
                    """.trimIndent()
                    runtime.loadHtml(html, "https://wave44-varhoist.test/")
                    pumpWave44Runtime(runtime, steps = 16)
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(runtime.evaluateJavaScript("window.__w44VarHoist").second)
                        .toEqual("10:15:2:3:119")
                } finally {
                    runtime.dispose()
                }
            }

            test("performanceNowAndRequestAnimationFrameShareTimeOrigin", timeoutMs = 30_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave44TestRuntime(jsErrors)
                try {
                    val html = """
                        <!DOCTYPE html>
                        <html><body>
                        <script>
                          window.__w44ClockDiff = -1;
                          window.requestAnimationFrame(function(rafTs) {
                            var perfNow = window.performance.now();
                            window.__w44ClockDiff = Math.abs(rafTs - perfNow);
                          });
                        </script>
                        </body></html>
                    """.trimIndent()
                    runtime.loadHtml(html, "https://wave44-clock.test/")
                    pumpWave44Runtime(runtime, steps = 8)
                    expect(jsErrors).toEqual(emptyList<String>())
                    val diff = runtime.evaluateJavaScript("String(window.__w44ClockDiff)").second!!.toDouble()
                    expect(diff >= 0.0 && diff < 50.0).toBe(true)
                    expect(abs(diff) < 50.0).toBe(true)
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
