package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.time.TimeSource
import kotlinx.coroutines.delay

private fun createWave65Runtime(jsErrors: MutableList<String> = ArrayList()): WebViewWorkerRuntime {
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
val webViewWave65RafFrameGuaranteeAndPostRafIsolationSuite: JestSuiteNode =
    jestSuite("WebViewWave65RafFrameGuaranteeAndPostRafIsolationTest") {
        describe("Wave 65 frame rAF guarantee and post-rAF timer isolation") {

            test("frameRafRunsEvenWhenSlowTimerExceedsTightTickBudget", timeoutMs = 15_000L) {
                // Subcase A: rAF already pending on a clamped tight frame budget (budgetMs <= 500) runs first.
                val schedulerA = NjsEventScheduler()
                val orderA = ArrayList<String>()
                schedulerA.requestAnimationFrame("rafA") { orderA.add("rafA") }
                schedulerA.setTimeout(0.0, "slowA") {
                    val m = TimeSource.Monotonic.markNow()
                    while (m.elapsedNow().inWholeMilliseconds < 300L) { }
                    orderA.add("slowA")
                }
                delay(5L)
                schedulerA.flushReadyTimersAndPump(
                    maxTimers = 16,
                    budgetMs = 250L,
                    ensureRafRunsBeforeFrame = true
                )
                expect(orderA.firstOrNull()).toEqual("rafA")

                // Subcase B: rAF queued during runReadyTimers still runs before frame end even after a slow timer exceeds budgetMs.
                val schedulerB = NjsEventScheduler()
                val orderB = ArrayList<String>()
                var postRafRan = false
                schedulerB.setTimeout(0.0, "queueRaf") {
                    orderB.add("queueRaf")
                    schedulerB.requestAnimationFrame("rafB") {
                        orderB.add("rafB")
                        schedulerB.setTimeout(0.0, "postRafZero") {
                            postRafRan = true
                            orderB.add("postRafZero")
                        }
                    }
                }
                schedulerB.setTimeout(1.0, "slowTimerB") {
                    val m = TimeSource.Monotonic.markNow()
                    while (m.elapsedNow().inWholeMilliseconds < 350L) { }
                    orderB.add("slowTimerB")
                }
                delay(10L)
                schedulerB.flushReadyTimersAndPump(
                    maxTimers = 16,
                    budgetMs = 300L,
                    ensureRafRunsBeforeFrame = true
                )
                expect(orderB).toEqual(listOf("queueRaf", "slowTimerB", "rafB", "postRafZero"))
                expect(postRafRan).toBe(true)

                // Subcase C: even when ensureRafRunsBeforeFrame is false (e.g. iterationIndex > 0 in stepPeriodicTick),
                // a tight remaining slice (budgetMs <= 500L) prioritizes pending rAF ahead of an overdue slow timer.
                val schedulerC = NjsEventScheduler()
                val orderC = ArrayList<String>()
                schedulerC.requestAnimationFrame("rafC") { orderC.add("rafC") }
                schedulerC.setTimeout(0.0, "slowC") {
                    val m = TimeSource.Monotonic.markNow()
                    while (m.elapsedNow().inWholeMilliseconds < 300L) { }
                    orderC.add("slowC")
                }
                delay(5L)
                schedulerC.flushReadyTimersAndPump(
                    maxTimers = 16,
                    budgetMs = 250L,
                    ensureRafRunsBeforeFrame = false
                )
                expect(orderC.firstOrNull()).toEqual("rafC")
            }

            test("postRafZeroTimerRunsBeforeOverduePreRafIntervalWhenRafExceedsBudget", timeoutMs = 15_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave65Runtime(jsErrors = jsErrors)
                try {
                    runtime.loadHtml(
                        "<!DOCTYPE html><html><body></body></html>",
                        "https://wave65.local/post-raf-isolation"
                    )
                    runtime.evaluateJavaScript(
                        """
                        window.__events = [];
                        window.__postRafId = 0;
                        setTimeout(() => {
                            if (window.__postRafId) {
                                clearTimeout(window.__postRafId);
                                window.__postRafId = 0;
                                window.__events.push('preemptedByOldTimer');
                            } else {
                                window.__events.push('oldTimerAfter');
                            }
                        }, 200);
                        setTimeout(() => {
                            requestAnimationFrame(() => {
                                window.__events.push('raf');
                                const t0 = performance.now();
                                while (performance.now() - t0 < 1600) {}
                                window.__postRafId = setTimeout(() => {
                                    window.__postRafId = 0;
                                    window.__events.push('postRafRanFirst');
                                }, 0);
                            });
                        }, 15);
                        """.trimIndent()
                    )
                    delay(30L)
                    runtime.stepPeriodicTick(16f)
                    runtime.stepPeriodicTick(16f)

                    val eventsJson = runtime.evaluateJavaScript("JSON.stringify(window.__events)").second
                    expect(eventsJson).toEqual("[\"raf\",\"postRafRanFirst\",\"oldTimerAfter\"]")
                    expect(jsErrors).toEqual(emptyList<String>())
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
