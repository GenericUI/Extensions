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
import kotlin.time.TimeSource

private fun createWave4TestRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    consoleWarnings: MutableList<String> = ArrayList(),
    pageScriptBudgetMs: Long = WebViewWorkerRuntime.DEFAULT_PAGE_SCRIPT_BUDGET_MS
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities(),
        userAgentOverride = null,
        onConsoleMessage = { level, message, _, _ ->
            if (level.equals("warn", ignoreCase = true)) {
                consoleWarnings.add(message)
            }
        },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = { },
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
        pageScriptBudgetMs = pageScriptBudgetMs
    )
}

@JestSuite
val njsEs6PreprocessorWave4Suite: JestSuiteNode = jestSuite("NjsEs6PreprocessorWave4Test") {
    describe("Wave 4 Tailwind JS Fixes, Linear Scaling, and Cooperative Execution Budget") {
        test("preservesObjectDestructuringAssignmentParensWhenExpandingAsyncCommaExpressions", timeoutMs = 30_000L) {
            expect(NjsEs6Preprocessor.PREPROCESSOR_VERSION >= 33).toBe(true)

            val snippet = """
                let y = async (e, t, n) => {
                    let b = { placement: "top", rects: true };
                    let a = { x: 1, y: 2 }, d = "bottom", s = false, c = 0, f = 0;
                    let g = (rect, place) => ({ x: rect.x + 10, y: place === "top" ? 20 : 5 });
                    b && ("object" == typeof b && (b.placement && (d = b.placement), b.rects && (a = !0 === b.rects ? await Promise.resolve({ x: 3, y: 4 }) : b.rects), ({ x: c, y: f } = g(a, d, s))));
                    return { x: c, y: f, placement: d };
                };
            """.trimIndent()
            val preprocessed = NjsEs6Preprocessor.preprocess(snippet)
            expect(preprocessed.contains("({ x: c, y: f } = g(a, d, s));")).toBe(true)

            val jsErrors = ArrayList<String>()
            val runtime = createWave4TestRuntime(jsErrors = jsErrors)
            try {
                val html = """
                    <!DOCTYPE html>
                    <html><body>
                    <script>
                      window.__twAsyncRes = "";
                      $snippet
                      y(null, null, null).then(function(res) {
                        window.__twAsyncRes = res.x + ":" + res.y + ":" + res.placement;
                      });
                    </script>
                    </body></html>
                """.trimIndent()
                runtime.loadHtml(html, "https://tailwind-async-destr.local/index.html")
                for (step in 0 until 6) {
                    runBlocking { delay(10L) }
                    runtime.stepPeriodicTick(16f)
                }
                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__twAsyncRes").second).toEqual("13:20:top")
            } finally {
                runtime.dispose()
            }
        }

        test("executesTrailingDotNumericLiteralsAndNestedTryFinallyWithReturnInWebView", timeoutMs = 30_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave4TestRuntime(jsErrors = jsErrors)
            try {
                val html = """
                    <!DOCTYPE html>
                    <html><body>
                    <script>
                      var ft = Function.prototype.call.bind(1..toString);
                      function sliced(e, t) {
                        var r = e && e[Symbol.iterator] ? e[Symbol.iterator]() : null;
                        if (r != null) {
                          var n, a, i, c = [], u = true, l = false, o;
                          try {
                            if (a = (r = r).next, 0 === t) {
                              if (Object(r) !== r) return c;
                              u = false;
                            } else {
                              for (; !(u = (n = a.call(r)).done) && (c.push(n.value), c.length !== t); u = true);
                            }
                          } catch (err) {
                            l = true;
                            o = err;
                          } finally {
                            try {
                              if (!u && null != r.return && (i = r.return(), Object(i) !== i)) return c;
                            } finally {
                              if (l) throw o;
                            }
                          }
                          return c;
                        }
                        return [];
                      }
                      window.__twWave4Out = ft(42, 36) + "|" + sliced([7, 8, 9], 2).join(",");
                    </script>
                    </body></html>
                """.trimIndent()
                runtime.loadHtml(html, "https://tailwind-corejs-babel.local/index.html")
                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__twWave4Out").second).toEqual("16|7,8")
            } finally {
                runtime.dispose()
            }
        }

        test("skipsMemberAsyncAndHandlesClassExtendsObjectLiteralInLinearTime", timeoutMs = 15_000L) {
            val sb = StringBuilder(400_000)
            sb.append("function makeBase(cfg) { return function() { this.cfg = cfg; }; }\n")
            sb.append("class Derived extends makeBase({ flag: true }) { getFlag() { return this.cfg.flag; } }\n")
            val unit = "this.async(function(){ var a=1; const b=a?.x?.y ?? 2; return b; });\n"
            while (sb.length < 360_000) {
                sb.append(unit)
            }
            val source = sb.toString()

            val start = TimeSource.Monotonic.markNow()
            val out = NjsEs6Preprocessor.preprocess(source)
            val elapsedMs = start.elapsedNow().inWholeMilliseconds

            expect(elapsedMs < 3_000L).toBe(true)
            expect(out.contains("class Derived")).toBe(false)
            expect(out.contains("this.async(function()")).toBe(true)
        }

        test("abortsInfinitePeriodicScriptViaCooperativeExecutionDeadline", timeoutMs = 45_000L) {
            val jsErrors = ArrayList<String>()
            val warnings = ArrayList<String>()
            val runtime = createWave4TestRuntime(
                jsErrors = jsErrors,
                consoleWarnings = warnings,
                pageScriptBudgetMs = 3_000L
            )
            try {
                // Verify deferred/dynamic script aborts within DYNAMIC_SCRIPT_POST_LOAD_BUDGET_MS / PERIODIC_TICK_HARD_BUDGET_MS (25s) and does not hang
                val html = """
                    <!DOCTYPE html>
                    <html><body>
                    <div id="status">ok</div>
                    <script>
                      window.__beforeLoop = "ready";
                      setTimeout(function() {
                        var s = document.createElement("script");
                        s.textContent = "try { var k = 0; while (true) { k++; Math.abs(k); } } catch (e) {}";
                        document.body.appendChild(s);
                      }, 100);
                    </script>
                    </body></html>
                """.trimIndent()
                val start = TimeSource.Monotonic.markNow()
                runtime.loadHtml(html, "https://budget-abort-test.local/index.html")
                for (step in 0 until 6) {
                    runBlocking { delay(60L) }
                    runtime.stepPeriodicTick(120f)
                }
                val totalMs = start.elapsedNow().inWholeMilliseconds
                expect(totalMs < 35_000L).toBe(true)
                expect(runtime.evaluateJavaScript("window.__beforeLoop").second).toEqual("ready")
                expect(jsErrors).toEqual(emptyList<String>())
            } finally {
                runtime.dispose()
            }
        }
    }
}
