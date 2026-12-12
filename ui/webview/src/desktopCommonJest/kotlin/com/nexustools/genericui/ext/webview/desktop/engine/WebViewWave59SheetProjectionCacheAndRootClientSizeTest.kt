package com.nexustools.genericui.ext.webview.desktop.engine

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave59Runtime(
    width: Int = 800,
    height: Int = 600,
    jsErrors: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = width,
        initialHeight = height,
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
val webViewWave59SheetProjectionCacheAndRootClientSizeSuite: JestSuiteNode =
    jestSuite("WebViewWave59SheetProjectionCacheAndRootClientSizeTest") {
        describe("Wave 59 Alien sheet projection cache and root clientWidth/clientHeight fast path") {

            test("reusesCachedAlienSheetProjectionAcrossStyleInsertionsAndInvalidatesOnResizeOrCssomMutation", timeoutMs = 15_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave59Runtime(width = 800, height = 600, jsErrors = jsErrors)
                try {
                    val html = """
                        <!DOCTYPE html>
                        <html>
                          <head>
                            <style id="s0">
                              @keyframes pulseW59 {
                                from { opacity: 0.25; }
                                to { opacity: 1; }
                              }
                              #target {
                                width: 120px;
                                color: rgb(10, 20, 30);
                              }
                              #target:hover {
                                background-color: rgb(255, 0, 0);
                              }
                              @media (min-width: 700px) {
                                #target {
                                  height: 80px;
                                }
                              }
                            </style>
                          </head>
                          <body>
                            <div id="target">Hello</div>
                          </body>
                        </html>
                    """.trimIndent()

                    runtime.loadHtml(html, "https://wave59.local/cache")
                    val resolver = runtime.engine.cssResolver
                    expect(resolver.alienSheetProjectionCacheMisses >= 1).toBe(true)
                    expect(resolver.alienSheetProjectionCacheHits).toEqual(0)

                    val missesAfterInitial = resolver.alienSheetProjectionCacheMisses
                    // Append a second <style> element -> triggers document sheet rebuild, reusing cached projection for #s0
                    runtime.evaluateJavaScript(
                        """
                        const s1 = document.createElement('style');
                        s1.textContent = '#target { margin-left: 14px; }';
                        document.head.appendChild(s1);
                        """.trimIndent()
                    )
                    runtime.engine.ensureLayoutSynced()

                    expect(resolver.alienSheetProjectionCacheHits >= 1).toBe(true)
                    expect(resolver.alienSheetProjectionCacheMisses).toEqual(missesAfterInitial + 1)
                    val styleBeforeResize = runtime.evaluateJavaScript(
                        "(() => { const cs = getComputedStyle(document.getElementById('target')); return cs.width + '|' + cs.height + '|' + cs.marginLeft; })()"
                    ).second
                    expect(styleBeforeResize).toEqual("120px|80px|14px")

                    // Cross @media (min-width: 700px) breakpoint on resize -> key changes, height should no longer be 80px
                    runtime.resizeViewport(500, 600)
                    val heightAfterNarrow = runtime.evaluateJavaScript(
                        "getComputedStyle(document.getElementById('target')).height"
                    ).second
                    expect(heightAfterNarrow != "80px").toBe(true)

                    // Mutate sheet 0 via CSSOM insertRule -> sourceSha256Hex changes and updated rule takes effect
                    runtime.evaluateJavaScript(
                        "document.styleSheets[0].insertRule('#target { padding-top: 9px; }', document.styleSheets[0].cssRules.length);"
                    )
                    runtime.engine.ensureLayoutSynced()
                    val padAfterInsert = runtime.evaluateJavaScript(
                        "getComputedStyle(document.getElementById('target')).paddingTop"
                    ).second
                    expect(padAfterInsert).toEqual("9px")
                    expect(jsErrors).toEqual(emptyList<String>())
                } finally {
                    runtime.dispose()
                }
            }

            test("rootDocumentElementClientWidthHeightAvoidsForcedLayoutWhileNonRootFlushes", timeoutMs = 15_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave59Runtime(width = 1024, height = 768, jsErrors = jsErrors)
                try {
                    runtime.loadHtml(
                        "<!DOCTYPE html><html><body style='margin:0'><div id='box'>hi</div></body></html>",
                        "https://wave59.local/client-size"
                    )
                    val resolver = runtime.engine.cssResolver
                    val missesBefore = resolver.alienSheetProjectionCacheMisses

                    val rootSize = runtime.evaluateJavaScript(
                        """
                        const s = document.createElement('style');
                        s.textContent = 'body { width: 320px; }';
                        document.head.appendChild(s);
                        [document.documentElement.clientWidth, document.documentElement.clientHeight].join(',');
                        """.trimIndent()
                    ).second
                    expect(rootSize).toEqual("1024,768")
                    // Wave 66/67 parity: documentElement.clientWidth/Height syncs layout for scrollbar viewport bounds,
                    // rebuilding the projection cache once, and subsequent body.clientWidth reuses that cached projection.
                    val missesAfterRoot = resolver.alienSheetProjectionCacheMisses
                    expect(missesAfterRoot).toEqual(missesBefore + 1)

                    val bodyWidth = runtime.evaluateJavaScript("document.body.clientWidth").second
                    expect(bodyWidth).toEqual("320")
                    expect(resolver.alienSheetProjectionCacheMisses).toEqual(missesAfterRoot)
                    expect(jsErrors).toEqual(emptyList<String>())
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
