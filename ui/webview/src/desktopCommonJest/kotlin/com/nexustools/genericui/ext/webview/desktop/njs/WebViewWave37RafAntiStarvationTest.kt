package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebViewKNodeBootstrap
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave37Runtime(
    jsErrors: MutableList<String> = ArrayList(),
    consoleLogs: MutableList<String> = ArrayList(),
    pageScriptBudgetMs: Long = WebViewWorkerRuntime.DEFAULT_PAGE_SCRIPT_BUDGET_MS
): WebViewWorkerRuntime {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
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
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
        pageScriptBudgetMs = pageScriptBudgetMs
    )
}

@JestSuite
val webViewWave37RafAntiStarvationSuite: JestSuiteNode =
    jestSuite("WebViewWave37RafAntiStarvationTest") {

        it("does not starve requestAnimationFrame when ready timers exceed flush budget", timeoutMs = 15_000L) {
            val scheduler = NjsEventScheduler()
            val order = ArrayList<String>()
            var yieldNow = false

            scheduler.requestAnimationFrame {
                order.add("raf")
            }
            expect(scheduler.pendingAnimationFrameCount()).toEqual(1)

            scheduler.setTimeout(0.0) {
                order.add("timer1")
                yieldNow = true
            }
            scheduler.setTimeout(0.0) {
                order.add("timer2")
            }

            // Tight frame budget (<= 500ms) prioritizes pending rAF first, then flushPostRafReadyTimers runs timer1 until yieldNow.
            val firstCount = scheduler.flushReadyTimersAndPump(
                maxTimers = 16,
                budgetMs = 500L,
                shouldYield = { yieldNow }
            )
            expect(firstCount).toEqual(2)
            expect(order).toEqual(listOf("raf", "timer1"))
            expect(scheduler.pendingAnimationFrameCount()).toEqual(0)

            // Second flush runs remaining ready timers (timer2, timer3).
            yieldNow = false
            scheduler.setTimeout(0.0) {
                order.add("timer3")
            }
            val secondCount = scheduler.flushReadyTimersAndPump(
                maxTimers = 16,
                budgetMs = 500L,
                shouldYield = { yieldNow }
            )
            expect(secondCount).toEqual(2)
            expect(order).toEqual(listOf("raf", "timer1", "timer2", "timer3"))
            expect(scheduler.pendingAnimationFrameCount()).toEqual(0)

            // Larger budget (> 500ms) runs timers first; if timer yields before post-timer rAF, rafStarvedOnPreviousFlush runs rAF FIRST on next flush.
            val starvedScheduler = NjsEventScheduler()
            val starvedOrder = ArrayList<String>()
            var starvedYield = false
            starvedScheduler.requestAnimationFrame { starvedOrder.add("raf") }
            starvedScheduler.setTimeout(0.0) {
                starvedOrder.add("timer1")
                starvedYield = true
            }
            starvedScheduler.setTimeout(0.0) { starvedOrder.add("timer2") }

            val starvedFirst = starvedScheduler.flushReadyTimersAndPump(
                maxTimers = 16,
                budgetMs = 600L,
                shouldYield = { starvedYield }
            )
            expect(starvedFirst).toEqual(1)
            expect(starvedOrder).toEqual(listOf("timer1"))
            expect(starvedScheduler.pendingAnimationFrameCount()).toEqual(1)

            starvedYield = false
            starvedScheduler.setTimeout(0.0) { starvedOrder.add("timer3") }
            val starvedSecond = starvedScheduler.flushReadyTimersAndPump(
                maxTimers = 16,
                budgetMs = 600L,
                shouldYield = { starvedYield }
            )
            expect(starvedSecond).toEqual(3)
            expect(starvedOrder).toEqual(listOf("timer1", "raf", "timer2", "timer3"))
            expect(starvedScheduler.pendingAnimationFrameCount()).toEqual(0)
        }

        it("drains chained rAF and requestIdleCallback SPA scheduler jobs within stepPeriodicTick", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val consoleLogs = ArrayList<String>()
            val runtime = createWave37Runtime(jsErrors = jsErrors, consoleLogs = consoleLogs)
            try {
                runtime.loadHtml(
                    """
                    <!DOCTYPE html>
                    <html><body>
                      <div id="stage">0</div>
                      <script>
                        window.__chain = [];
                        window.__done = false;
                        window.__timerSpamCount = 0;
                        window.startPipeline = function() {
                          function kickTimerSpam() {
                            if (window.__done || window.__timerSpamCount >= 12) return;
                            window.__timerSpamCount++;
                            setTimeout(kickTimerSpam, 0);
                          }
                          kickTimerSpam();
                          requestAnimationFrame(function() {
                            window.__chain.push('raf1');
                            requestIdleCallback(function() {
                              window.__chain.push('idle1');
                              requestAnimationFrame(function() {
                                window.__chain.push('raf2');
                                requestIdleCallback(function() {
                                  window.__chain.push('idle2');
                                  window.__done = true;
                                  document.getElementById('stage').textContent = window.__chain.join(',');
                                });
                              });
                            });
                          });
                        };
                      </script>
                    </body></html>
                    """.trimIndent(),
                    "https://wave37.test/raf-idle-chain.html"
                )

                runtime.evaluateJavaScript("window.startPipeline()")
                runtime.stepPeriodicTick(16f)
                runtime.stepPeriodicTick(16f)

                expect(jsErrors).toEqual(emptyList<String>())
                val res = runtime.evaluateJavaScript(
                    "JSON.stringify({ done: !!window.__done, chain: window.__chain.join(','), text: document.getElementById('stage').textContent })"
                ).second.orEmpty()
                expect(res).toContain(""""done":true""")
                expect(res).toContain(""""chain":"raf1,idle1,raf2,idle2"""")
                expect(res).toContain(""""text":"raf1,idle1,raf2,idle2"""")
            } finally {
                runtime.dispose()
            }
        }

        it("requeues unstarted rAF callbacks instead of dropping them when shouldYield flips mid-frame", timeoutMs = 15_000L) {
            val scheduler = NjsEventScheduler()
            val ran = ArrayList<String>()
            var yieldNow = false

            scheduler.requestAnimationFrame {
                ran.add("raf1")
                yieldNow = true
            }
            scheduler.requestAnimationFrame {
                ran.add("raf2")
            }
            scheduler.requestAnimationFrame {
                ran.add("raf3")
            }

            // Tight budget (<= 500ms) runs rAF first and guarantees idx=0 (raf1) runs before shouldYield() requeues raf2 & raf3.
            yieldNow = true
            val firstSkip = scheduler.flushReadyTimersAndPump(maxTimers = 16, budgetMs = 500L, shouldYield = { yieldNow })
            expect(firstSkip).toEqual(1)
            expect(ran).toEqual(listOf("raf1"))
            expect(scheduler.pendingAnimationFrameCount()).toEqual(2)

            yieldNow = false
            val remainingCount = scheduler.flushReadyTimersAndPump(maxTimers = 16, budgetMs = 500L, shouldYield = { yieldNow })
            expect(remainingCount).toEqual(2)
            expect(ran).toEqual(listOf("raf1", "raf2", "raf3"))
            expect(scheduler.pendingAnimationFrameCount()).toEqual(0)
        }

        it("preTimers soft yield does not abort an in-flight callback mid-execution before onload", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val consoleLogs = ArrayList<String>()
            val runtime = createWave37Runtime(
                jsErrors = jsErrors,
                consoleLogs = consoleLogs,
                pageScriptBudgetMs = 9_000L
            )
            try {
                runtime.loadHtml(
                    """
                    <!DOCTYPE html>
                    <html><body>
                      <script>
                        window.__preState = 'init';
                        window.__loadFired = false;
                        window.__rafRan = false;
                        document.addEventListener('DOMContentLoaded', function() {
                          setTimeout(function() {
                            window.__preState = 'entering';
                            var end = Date.now() + 1150;
                            while (Date.now() < end) {}
                            window.__preState = 'clean-exit';
                            requestAnimationFrame(function() {
                              window.__rafRan = true;
                            });
                          }, 0);
                        });
                        window.addEventListener('load', function() {
                          window.__loadFired = true;
                        });
                      </script>
                    </body></html>
                    """.trimIndent(),
                    "https://wave38.test/pretimers-soft-yield.html"
                )
                runtime.stepPeriodicTick(16f)

                expect(jsErrors).toEqual(emptyList<String>())
                val res = runtime.evaluateJavaScript(
                    "JSON.stringify({ state: window.__preState, loadFired: !!window.__loadFired, rafRan: !!window.__rafRan })"
                ).second.orEmpty()
                expect(res).toContain(""""state":"clean-exit"""")
                expect(res).toContain(""""loadFired":true""")
                expect(res).toContain(""""rafRan":true""")
            } finally {
                runtime.dispose()
            }
        }
    }
