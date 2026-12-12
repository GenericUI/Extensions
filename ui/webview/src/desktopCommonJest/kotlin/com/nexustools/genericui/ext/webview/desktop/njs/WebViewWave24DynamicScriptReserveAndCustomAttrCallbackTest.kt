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

private fun createWave24TestRuntime(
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
val webViewWave24DynamicScriptReserveAndCustomAttrCallbackSuite: JestSuiteNode =
    jestSuite("WebViewWave24DynamicScriptReserveAndCustomAttrCallbackTest") {

        it("connectedCallbackAttributeMutationsTriggerAttributeChangedCallbackDuringUpgrade", timeoutMs = 30_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave24TestRuntime(jsErrors = jsErrors)
            try {
                val html = """
                    <!DOCTYPE html>
                    <html><body>
                      <x-attr-elem disable-upgrade="1"></x-attr-elem>
                      <script>
                        window.__attrEvents = [];
                        class XAttrElem extends HTMLElement {
                          static get observedAttributes() {
                            return ['data-state', 'disable-upgrade'];
                          }
                          attributeChangedCallback(name, oldVal, newVal) {
                            window.__attrEvents.push(name + ':' + String(oldVal) + '->' + String(newVal));
                          }
                          connectedCallback() {
                            this.setAttribute('data-state', 'ready');
                            this.removeAttribute('disable-upgrade');
                          }
                        }
                        customElements.define('x-attr-elem', XAttrElem);
                      </script>
                    </body></html>
                """.trimIndent()
                runtime.loadHtml(html, "https://ce-wave24.test/attr-callback.html")
                runtime.stepPeriodicTick(16f)

                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__attrEvents.join('|')").second)
                    .toEqual("disable-upgrade:null->1|data-state:null->ready|disable-upgrade:1->null")
            } finally {
                runtime.dispose()
            }
        }

        it("throwingObservedAttributesGetterReportsErrorViaOnJavaScriptError", timeoutMs = 30_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave24TestRuntime(jsErrors = jsErrors)
            try {
                val html = """
                    <!DOCTYPE html>
                    <html><body>
                      <script>
                        class XBadObserved extends HTMLElement {
                          static get observedAttributes() {
                            throw new Error('observedAttributes-boom');
                          }
                        }
                        customElements.define('x-bad-observed', XBadObserved);
                        window.__badDefined = customElements.get('x-bad-observed') === XBadObserved;
                      </script>
                    </body></html>
                """.trimIndent()
                runtime.loadHtml(html, "https://ce-wave24.test/bad-observed.html")
                runtime.stepPeriodicTick(16f)

                expect(jsErrors.any { it.contains("observedAttributes-boom") }).toBe(true)
                expect(runtime.evaluateJavaScript("window.__badDefined").second).toEqual("true")
            } finally {
                runtime.dispose()
            }
        }

        it("preTimersDynamicExternalScriptYieldsAtReserveCapAllowingOnloadPostTimersAndDefersRemainder", timeoutMs = 45_000L) {
            val jsErrors = ArrayList<String>()
            val consoleMessages = ArrayList<Pair<String, String>>()
            val runtime = createWave24TestRuntime(jsErrors = jsErrors, consoleMessages = consoleMessages)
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
                          s.src = 'https://reserve-wave24.test/slow-dyn.js';
                          document.body.appendChild(s);
                        }, 0);
                      </script>
                    </body></html>
                """.trimIndent()

                val loadStart = TimeSource.Monotonic.markNow()
                runtime.loadHtml(html, "https://reserve-wave24.test/index.html")
                val loadElapsedMs = loadStart.elapsedNow().inWholeMilliseconds

                expect(jsErrors).toEqual(emptyList<String>())
                // DYNAMIC_SCRIPT_EXEC_BUDGET_MS is 24_000ms (with DEFAULT_PAGE_SCRIPT_BUDGET_MS = 60_000ms, PRE_TIMERS_RESERVE_MS = 14_000ms);
                // allow headroom above 24s for load/JaCoCo while verifying early abort well under the 60s page budget.
                expect(loadElapsedMs < 35_000L).toBe(true)
                expect(
                    consoleMessages.any {
                        it.first == "warn" && it.second.contains("Aborted script 'https://reserve-wave24.test/slow-dyn.js'")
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
