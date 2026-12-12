package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay

private fun createWave63Runtime(jsErrors: MutableList<String> = ArrayList()): WebViewWorkerRuntime {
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
val webViewWave63PostRafDrainOnSubsequentIterationSuite: JestSuiteNode =
    jestSuite("WebViewWave63PostRafDrainOnSubsequentIterationTest") {
        describe("Wave 63 post-rAF zero-timer drain across subsequent pump iterations") {

            test("postRafZeroTimerScheduledOnSecondPumpIterationRunsBeforeNextTickObserverPreempts", timeoutMs = 15_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave63Runtime(jsErrors = jsErrors)
                try {
                    runtime.loadHtml(
                        "<!DOCTYPE html><html><body></body></html>",
                        "https://wave63.local/post-raf-iter2"
                    )
                    runtime.evaluateJavaScript(
                        """
                        window.__events = [];
                        window.__armed = false;
                        window.__drainId = 0;
                        const obs = document.createElement('div');
                        obs.style.width = '100px';
                        obs.style.height = '20px';
                        document.body.appendChild(obs);
                        new ResizeObserver(() => {
                            if (window.__armed && window.__drainId) {
                                clearTimeout(window.__drainId);
                                window.__drainId = 0;
                                window.__events.push('preempted');
                            }
                        }).observe(obs);
                        setTimeout(() => {
                            requestAnimationFrame(() => {
                                window.__events.push('raf1');
                                requestAnimationFrame(() => {
                                    window.__events.push('raf2');
                                    const t0 = performance.now();
                                    while (performance.now() - t0 < 1600) {}
                                    obs.style.width = '200px';
                                    window.__armed = true;
                                    window.__drainId = setTimeout(() => {
                                        window.__drainId = 0;
                                        window.__events.push('drained');
                                    }, 0);
                                });
                            });
                        }, 15);
                        """.trimIndent()
                    )
                    delay(30L)
                    // Iteration 0 fires the 15ms starter timer + raf1 (fast);
                    // Iteration 1 fires raf2, which crosses softYield (>1500ms) and schedules a 0ms drain timer.
                    runtime.stepPeriodicTick(16f)
                    // Second tick triggers ResizeObserver at start of iteration 0; drain must already have run.
                    runtime.stepPeriodicTick(16f)

                    val eventsJson = runtime.evaluateJavaScript("JSON.stringify(window.__events)").second
                    expect(eventsJson).toEqual("[\"raf1\",\"raf2\",\"drained\"]")
                    expect(jsErrors).toEqual(emptyList<String>())
                } finally {
                    runtime.dispose()
                }
            }

            test("preExistingTimerDeferredWhenPostRafSoftYieldExceeded", timeoutMs = 15_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave63Runtime(jsErrors = jsErrors)
                try {
                    runtime.loadHtml(
                        "<!DOCTYPE html><html><body></body></html>",
                        "https://wave63.local/post-raf-guard"
                    )
                    runtime.evaluateJavaScript(
                        """
                        window.__order = [];
                        setTimeout(() => {
                            window.__order.push('oldTimer');
                        }, 300);
                        setTimeout(() => {
                            requestAnimationFrame(() => {
                                window.__order.push('raf1');
                                requestAnimationFrame(() => {
                                    const t0 = performance.now();
                                    while (performance.now() - t0 < 1600) {}
                                    window.__order.push('raf2');
                                });
                            });
                        }, 15);
                        """.trimIndent()
                    )
                    delay(30L)
                    runtime.stepPeriodicTick(16f)
                    val afterFirstTick = runtime.evaluateJavaScript("JSON.stringify(window.__order)").second
                    expect(afterFirstTick).toEqual("[\"raf1\",\"raf2\"]")

                    runtime.stepPeriodicTick(16f)
                    val afterSecondTick = runtime.evaluateJavaScript("JSON.stringify(window.__order)").second
                    expect(afterSecondTick).toEqual("[\"raf1\",\"raf2\",\"oldTimer\"]")
                    expect(jsErrors).toEqual(emptyList<String>())
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
