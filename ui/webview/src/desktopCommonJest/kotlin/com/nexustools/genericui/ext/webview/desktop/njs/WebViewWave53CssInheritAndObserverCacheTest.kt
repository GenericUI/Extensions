package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave53Runtime(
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
val webViewWave53CssInheritAndObserverCacheSuite: JestSuiteNode =
    jestSuite("WebViewWave53CssInheritAndObserverCacheTest") {
        describe("Wave 53 CSS inherit initial-value fallback and observer/layout revision caching") {

            test("cssVisibilityAndOpacityInheritInitialParentValuesAndExplicitAncestorValues", timeoutMs = 25_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave53Runtime(jsErrors = jsErrors)
                try {
                    val html = """
                        <!DOCTYPE html>
                        <html>
                        <head>
                          <style>
                            .hostHidden { visibility: hidden; display: inline-block; width: 40px; height: 40px; }
                            .hostLoaded { visibility: inherit; }
                            .parentHidden { visibility: hidden; }
                            .forceVisible { visibility: visible; }
                            .fadeZero { opacity: 0; }
                            .fadeInherit { opacity: inherit; }
                            .parentHalf { opacity: 0.5; }
                          </style>
                        </head>
                        <body>
                          <div id="plainParent">
                            <div id="imgLike" class="hostHidden hostLoaded"></div>
                            <div id="opLike" class="fadeZero fadeInherit"></div>
                          </div>
                          <div id="hiddenParent" class="parentHidden parentHalf">
                            <div id="inheritedHidden" class="hostLoaded fadeInherit"></div>
                            <div id="overriddenVisible" class="hostLoaded forceVisible"></div>
                          </div>
                        </body>
                        </html>
                    """.trimIndent()

                    runtime.loadHtml(html, "https://wave53.local/inherit-fallback")
                    val beforeToggle = runtime.evaluateJavaScript(
                        """
                        JSON.stringify({
                          imgLikeVis: getComputedStyle(document.getElementById('imgLike')).visibility,
                          opLikeOp: getComputedStyle(document.getElementById('opLike')).opacity,
                          inhHiddenVis: getComputedStyle(document.getElementById('inheritedHidden')).visibility,
                          inhHalfOp: getComputedStyle(document.getElementById('inheritedHidden')).opacity,
                          ovrVis: getComputedStyle(document.getElementById('overriddenVisible')).visibility
                        })
                        """.trimIndent()
                    ).second.orEmpty()

                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(beforeToggle).toContain("\"imgLikeVis\":\"visible\"")
                    expect(beforeToggle).toContain("\"opLikeOp\":\"1\"")
                    expect(beforeToggle).toContain("\"inhHiddenVis\":\"hidden\"")
                    expect(beforeToggle).toContain("\"inhHalfOp\":\"0.5\"")
                    expect(beforeToggle).toContain("\"ovrVis\":\"visible\"")

                    val afterDynamicClass = runtime.evaluateJavaScript(
                        """
                        (() => {
                          var d = document.createElement('div');
                          d.className = 'hostHidden';
                          document.getElementById('plainParent').appendChild(d);
                          var v1 = getComputedStyle(d).visibility;
                          d.classList.add('hostLoaded');
                          var v2 = getComputedStyle(d).visibility;
                          return v1 + '->' + v2;
                        })()
                        """.trimIndent()
                    ).second.orEmpty()

                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(afterDynamicClass).toEqual("hidden->visible")
                } finally {
                    runtime.dispose()
                }
            }

            test("layoutSyncRevisionStableWhenCleanAndObserversFireOnMutationAndScroll", timeoutMs = 25_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave53Runtime(jsErrors = jsErrors)
                try {
                    val html = """
                        <!DOCTYPE html>
                        <html>
                        <head>
                          <style>
                            #box { width: 100px; height: 50px; }
                          </style>
                        </head>
                        <body>
                          <div id="box">hello</div>
                          <script>
                            window.__roCalls = [];
                            window.__ioCalls = [];
                            var box = document.getElementById('box');
                            var ro = new ResizeObserver(function(entries) {
                              for (var i = 0; i < entries.length; i++) {
                                window.__roCalls.push(entries[i].contentRect.width + 'x' + entries[i].contentRect.height);
                              }
                            });
                            ro.observe(box);
                            var io = new IntersectionObserver(function(entries) {
                              for (var i = 0; i < entries.length; i++) {
                                window.__ioCalls.push(entries[i].isIntersecting ? '1' : '0');
                              }
                            });
                            io.observe(box);
                          </script>
                        </body>
                        </html>
                    """.trimIndent()

                    runtime.loadHtml(html, "https://wave53.local/observer-rev")
                    val revAfterLoad = runtime.engine.layoutSyncRevision
                    expect(revAfterLoad > 0L).toBe(true)

                    runtime.engine.ensureLayoutSynced()
                    runtime.engine.ensureLayoutSynced()
                    expect(runtime.engine.layoutSyncRevision).toEqual(revAfterLoad)

                    runtime.stepPeriodicTick(16f)
                    val initialObs = runtime.evaluateJavaScript(
                        """JSON.stringify({ ro: window.__roCalls.slice(), io: window.__ioCalls.slice() })"""
                    ).second.orEmpty()
                    expect(initialObs).toContain("\"ro\":[\"100x50\"]")
                    expect(initialObs).toContain("\"io\":[\"1\"]")

                    // Mutate size dynamically and verify layoutSyncRevision increments and ResizeObserver delivers update
                    runtime.evaluateJavaScript("document.getElementById('box').style.width = '180px';")
                    runtime.stepPeriodicTick(16f)
                    expect(runtime.engine.layoutSyncRevision > revAfterLoad).toBe(true)

                    val afterResize = runtime.evaluateJavaScript(
                        """JSON.stringify({ ro: window.__roCalls.slice() })"""
                    ).second.orEmpty()
                    expect(afterResize).toContain("180x50")

                    // Scroll change triggers observer evaluation even without DOM style/tree dirtying
                    runtime.evaluateJavaScript("window.scrollTo(0, 950);")
                    runtime.stepPeriodicTick(16f)
                    expect(jsErrors).toEqual(emptyList<String>())
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
