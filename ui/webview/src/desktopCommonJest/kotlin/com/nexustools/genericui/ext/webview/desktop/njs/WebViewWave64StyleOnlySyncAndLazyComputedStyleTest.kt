package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave64Runtime(jsErrors: MutableList<String> = ArrayList()): WebViewWorkerRuntime {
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
val webViewWave64StyleOnlySyncAndLazyComputedStyleSuite: JestSuiteNode =
    jestSuite("WebViewWave64StyleOnlySyncAndLazyComputedStyleTest") {
        describe("Wave 64 style-only sync, lazy getComputedStyle, disconnected geometry, and keyframe step") {

            test("styleSheetAccessAndNonLayoutGetComputedStyleAvoidFullLayoutSync", timeoutMs = 15_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave64Runtime(jsErrors = jsErrors)
                try {
                    runtime.loadHtml(
                        """
                        <!DOCTYPE html><html><head></head><body>
                        <div id="box" style="width: 120px; height: 40px; color: rgb(10, 20, 30); --accent: #ff00aa;"></div>
                        </body></html>
                        """.trimIndent(),
                        "https://wave64.local/lazy-computed"
                    )
                    runtime.engine.ensureLayoutSynced()
                    val rev0 = runtime.engine.layoutSyncRevision

                    val nonLayoutJson = runtime.evaluateJavaScript(
                        """
                        (() => {
                            const s2 = document.createElement('style');
                            s2.id = 's2';
                            s2.textContent = '#box { display: flex; visibility: visible; }';
                            document.head.appendChild(s2);
                            const sheetNotNull = !!s2.sheet;
                            const sheetsLen = document.styleSheets.length;
                            const cs = getComputedStyle(document.getElementById('box'));
                            return JSON.stringify({
                                sheetNotNull,
                                sheetsLen,
                                display: cs.display,
                                color: cs.color,
                                accent: cs.getPropertyValue('--accent'),
                                visibility: cs.visibility
                            });
                        })()
                        """.trimIndent()
                    ).second
                    expect(runtime.engine.layoutSyncRevision).toEqual(rev0)
                    expect(nonLayoutJson).toContain("\"sheetNotNull\":true")
                    expect(nonLayoutJson).toContain("\"sheetsLen\":1")
                    expect(nonLayoutJson).toContain("\"display\":\"flex\"")
                    expect(nonLayoutJson).toContain("\"color\":\"rgb(10, 20, 30)\"")
                    expect(nonLayoutJson).toContain("\"accent\":\"#ff00aa\"")
                    expect(nonLayoutJson).toContain("\"visibility\":\"visible\"")

                    val widthVal = runtime.evaluateJavaScript(
                        "getComputedStyle(document.getElementById('box')).width"
                    ).second
                    expect(widthVal).toEqual("120px")
                    expect(runtime.engine.layoutSyncRevision > rev0).toBe(true)
                    expect(jsErrors).toEqual(emptyList<String>())
                } finally {
                    runtime.dispose()
                }
            }

            test("disconnectedElementGeometryReadsAvoidFullLayoutSync", timeoutMs = 15_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave64Runtime(jsErrors = jsErrors)
                try {
                    runtime.loadHtml(
                        "<!DOCTYPE html><html><body><div id='a'>hello</div></body></html>",
                        "https://wave64.local/disconnected-geometry"
                    )
                    runtime.engine.ensureLayoutSynced()
                    val rev0 = runtime.engine.layoutSyncRevision

                    val resultJson = runtime.evaluateJavaScript(
                        """
                        (() => {
                            document.body.setAttribute('data-dirty', '1');
                            const d = document.createElement('div');
                            d.style.width = '80px';
                            d.style.height = '40px';
                            return JSON.stringify({
                                ow: d.offsetWidth,
                                oh: d.offsetHeight,
                                cw: d.clientWidth,
                                ch: d.clientHeight,
                                sw: d.scrollWidth,
                                sh: d.scrollHeight,
                                op: d.offsetParent,
                                bw: d.getBoundingClientRect().width,
                                rects: d.getClientRects().length
                            });
                        })()
                        """.trimIndent()
                    ).second
                    expect(runtime.engine.layoutSyncRevision).toEqual(rev0)
                    expect(resultJson).toEqual(
                        "{\"ow\":0,\"oh\":0,\"cw\":0,\"ch\":0,\"sw\":0,\"sh\":0,\"op\":null,\"bw\":0,\"rects\":0}"
                    )
                    expect(jsErrors).toEqual(emptyList<String>())
                } finally {
                    runtime.dispose()
                }
            }

            test("keyframeStepMarksDomDirtyWithoutForcingStylesheetOrSyncLayout", timeoutMs = 15_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave64Runtime(jsErrors = jsErrors)
                try {
                    runtime.loadHtml(
                        """
                        <!DOCTYPE html><html><head><style>
                        @keyframes fade { from { opacity: 0; } to { opacity: 1; } }
                        #k { width: 50px; height: 50px; animation: fade 1s linear forwards; }
                        </style></head><body><div id="k"></div></body></html>
                        """.trimIndent(),
                        "https://wave64.local/keyframes"
                    )
                    runtime.engine.ensureLayoutSynced()
                    val epoch0 = runtime.engine.cssResolver.sheetEpoch

                    runtime.stepPeriodicTick(500f)
                    expect(runtime.engine.cssResolver.sheetEpoch).toEqual(epoch0)
                    expect(runtime.engine.isStylesheetDirty()).toBe(false)
                    val opacityMid = runtime.evaluateJavaScript(
                        "getComputedStyle(document.getElementById('k')).opacity"
                    ).second
                    expect(opacityMid).toEqual("0.5")

                    runtime.stepPeriodicTick(600f)
                    expect(runtime.engine.cssResolver.sheetEpoch).toEqual(epoch0)
                    val opacityEnd = runtime.evaluateJavaScript(
                        "getComputedStyle(document.getElementById('k')).opacity"
                    ).second
                    expect(opacityEnd).toEqual("1")
                    expect(jsErrors).toEqual(emptyList<String>())
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
