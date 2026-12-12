package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave51Runtime(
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
val webViewWave51DeferredScriptSrcAndImageOnloadSuite: JestSuiteNode =
    jestSuite("WebViewWave51DeferredScriptSrcAndImageOnloadTest") {
        describe("Wave 51 HTML5 deferred script src preparation and img onload / connected load") {

            test("imgOnloadPropertyFiresOnSrcAssignmentAndConnectedTemplateImgLoads", timeoutMs = 25_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave51Runtime(jsErrors = jsErrors)
                try {
                    val html = """
                        <!DOCTYPE html>
                        <html><body>
                          <canvas id="gen" width="4" height="4"></canvas>
                          <template id="tpl"><img id="tplImg" /></template>
                          <script>
                            var c = document.getElementById('gen');
                            var ctx = c.getContext('2d');
                            ctx.fillStyle = '#00ff00';
                            ctx.fillRect(0, 0, 4, 4);
                            var pngDataUrl = c.toDataURL('image/png');

                            window.__onloadCount = 0;
                            window.__tplOnloadCount = 0;

                            var directImg = document.createElement('img');
                            directImg.id = 'directImg';
                            directImg.onload = function(e) {
                              e.target.classList.add('ytCoreImageLoaded');
                              window.__onloadCount++;
                            };
                            document.body.appendChild(directImg);
                            directImg.src = pngDataUrl;

                            var tpl = document.getElementById('tpl');
                            var frag = tpl.content.cloneNode(true);
                            var tplImg = frag.querySelector('img');
                            tplImg.setAttribute('src', pngDataUrl);
                            tplImg.onload = function(e) {
                              e.target.classList.add('ytCoreImageLoaded');
                              window.__tplOnloadCount++;
                            };
                            document.body.appendChild(frag);
                          </script>
                        </body></html>
                    """.trimIndent()

                    runtime.loadHtml(html, "https://wave51.local/img-onload")
                    runtime.stepPeriodicTick(16f)

                    val direct = runtime.evaluateJavaScript(
                        """
                        JSON.stringify({
                          onloadCount: window.__onloadCount,
                          tplOnloadCount: window.__tplOnloadCount,
                          dClass: document.getElementById('directImg').classList.contains('ytCoreImageLoaded'),
                          dComplete: document.getElementById('directImg').complete,
                          dNw: document.getElementById('directImg').naturalWidth,
                          tClass: document.getElementById('tplImg').classList.contains('ytCoreImageLoaded'),
                          tComplete: document.getElementById('tplImg').complete,
                          tNw: document.getElementById('tplImg').naturalWidth
                        })
                        """.trimIndent()
                    ).second.orEmpty()
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(direct).toContain("\"onloadCount\":1")
                    expect(direct).toContain("\"tplOnloadCount\":1")
                    expect(direct).toContain("\"dClass\":true")
                    expect(direct).toContain("\"dComplete\":true")
                    expect(direct).toContain("\"dNw\":4")
                    expect(direct).toContain("\"tClass\":true")
                    expect(direct).toContain("\"tComplete\":true")
                    expect(direct).toContain("\"tNw\":4")
                } finally {
                    runtime.dispose()
                }
            }

            test("connectedEmptyScriptExecutesWhenSrcAttributeSetLater", timeoutMs = 25_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave51Runtime(jsErrors = jsErrors)
                try {
                    val html = """
                        <!DOCTYPE html>
                        <html><head>
                          <script>
                            window.__deferredScriptRan = 0;
                            window.__scriptOnloadCount = 0;
                            var s = document.createElement('script');
                            s.onload = function() { window.__scriptOnloadCount++; };
                            document.head.appendChild(s);
                            s.src = 'data:text/javascript,window.__deferredScriptRan=42;';
                          </script>
                        </head><body></body></html>
                    """.trimIndent()

                    runtime.loadHtml(html, "https://wave51.local/deferred-script")
                    runtime.stepPeriodicTick(16f)

                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(runtime.evaluateJavaScript("window.__deferredScriptRan").second).toEqual("42")
                    expect(runtime.evaluateJavaScript("window.__scriptOnloadCount").second).toEqual("1")
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
