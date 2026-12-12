package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay

private fun createWave73Runtime(jsErrors: MutableList<String> = ArrayList()): WebViewWorkerRuntime {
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
val webViewWave73PostRafObserversAndPseudoCacheSuite: JestSuiteNode =
    jestSuite("WebViewWave73PostRafObserversAndPseudoCacheTest") {
        describe("Wave 73 W3C post-rAF observer scheduling and pseudo-element cache") {

            test("requestAnimationFrameRunsBeforeResizeObserverWithinPeriodicTick", timeoutMs = 15_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave73Runtime(jsErrors = jsErrors)
                try {
                    runtime.loadHtml(
                        """
                        <!DOCTYPE html>
                        <html>
                        <body style="margin:0;">
                          <div id="box" style="width:100px;height:40px;"></div>
                          <script>
                            window.__log = [];
                            var box = document.getElementById('box');
                            var ro = new ResizeObserver(function(entries) {
                              for (var i = 0; i < entries.length; i++) {
                                window.__log.push('ro:' + Math.round(entries[i].contentRect.width));
                              }
                            });
                            ro.observe(box);
                          </script>
                        </body>
                        </html>
                        """.trimIndent(),
                        "https://wave73.local/raf-then-ro"
                    )

                    runtime.evaluateJavaScript(
                        """
                        setTimeout(function() {
                          window.__log = [];
                          box.style.width = '180px';
                          requestAnimationFrame(function() {
                            window.__log.push('raf');
                            box.style.width = '240px';
                          });
                        }, 15);
                        """.trimIndent()
                    )

                    delay(30L)
                    runtime.stepPeriodicTick(16f)

                    val logJson = runtime.evaluateJavaScript("JSON.stringify(window.__log);").second.orEmpty()
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(logJson).toEqual("""["raf","ro:240"]""")
                } finally {
                    runtime.dispose()
                }
            }

            test("pseudoElementBeforeAfterCacheInvalidatesOnClassAndInlineStyleChange", timeoutMs = 15_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave73Runtime(jsErrors = jsErrors)
                try {
                    runtime.loadHtml(
                        """
                        <!DOCTYPE html>
                        <html>
                        <head>
                          <style>
                            #target::before { content: "A"; color: inherit; }
                            #target.alt::before { content: "B"; color: inherit; }
                            #target::after { content: "X"; }
                          </style>
                        </head>
                        <body style="margin:0;">
                          <div id="target" style="color: rgb(10, 20, 30);">Hello</div>
                          <div id="plain">Plain</div>
                        </body>
                        </html>
                        """.trimIndent(),
                        "https://wave73.local/pseudo-cache"
                    )

                    runtime.engine.ensureLayoutSynced()
                    val doc = runtime.engine.document
                    val target = doc.getElementById("target")!!
                    val plain = doc.getElementById("plain")!!
                    val resolver = runtime.engine.cssResolver

                    val beforeInitial1 = resolver.resolvePseudoElementStyleIfMatched(target, 800, 600, "before")
                    val beforeInitial2 = resolver.resolvePseudoElementStyleIfMatched(target, 800, 600, "before")
                    val afterInitial = resolver.resolvePseudoElementStyleIfMatched(target, 800, 600, "after")
                    val plainBefore = resolver.resolvePseudoElementStyleIfMatched(plain, 800, 600, "before")

                    expect(beforeInitial1).toBeNotNull()
                    expect(beforeInitial1 === beforeInitial2).toBe(true)
                    expect(beforeInitial1?.resolvedExtraProperties?.get("content")).toEqual("\"A\"")
                    expect(afterInitial?.resolvedExtraProperties?.get("content")).toEqual("\"X\"")
                    expect(plainBefore).toBeNull()
                    expect(plain.cachedBeforePseudoValid).toBe(true)
                    expect(plain.cachedBeforePseudoStyle).toBeNull()

                    runtime.evaluateJavaScript(
                        """
                        var t = document.getElementById('target');
                        t.className = 'alt';
                        t.style.color = 'rgb(200, 10, 20)';
                        """.trimIndent()
                    )
                    expect(target.cachedBeforePseudoValid).toBe(false)
                    expect(target.cachedAfterPseudoValid).toBe(false)

                    runtime.engine.ensureLayoutSynced()
                    val beforeUpdated = resolver.resolvePseudoElementStyleIfMatched(target, 800, 600, "before")
                    expect(beforeUpdated).toBeNotNull()
                    expect(beforeUpdated?.resolvedExtraProperties?.get("content")).toEqual("\"B\"")
                    val updatedColor = beforeUpdated?.mergedStyle?.color
                    expect(updatedColor?.r).toEqual(200)
                    expect(updatedColor?.g).toEqual(10)
                    expect(updatedColor?.b).toEqual(20)
                    expect(jsErrors).toEqual(emptyList<String>())
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
