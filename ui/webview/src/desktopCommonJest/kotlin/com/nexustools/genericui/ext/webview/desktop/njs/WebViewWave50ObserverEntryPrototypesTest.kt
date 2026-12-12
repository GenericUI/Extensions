package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave50Runtime(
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
val webViewWave50ObserverEntryPrototypesSuite: JestSuiteNode =
    jestSuite("WebViewWave50ObserverEntryPrototypesTest") {
        describe("Wave 50 IntersectionObserverEntry and ResizeObserverEntry prototypes") {

            test("observerEntryConstructorsPrototypesInstanceofAndW3cGuardWork", timeoutMs = 25_000L) {
                val jsErrors = ArrayList<String>()
                val runtime = createWave50Runtime(jsErrors = jsErrors)
                try {
                    val html = """
                        <!DOCTYPE html>
                        <html>
                        <body style="margin:0;">
                          <div id="target" style="width:120px;height:60px;"></div>
                          <script>
                            var nativeIo = window.IntersectionObserver;
                            var w3cNativeSupported =
                              'IntersectionObserver' in window &&
                              'IntersectionObserverEntry' in window &&
                              'intersectionRatio' in window.IntersectionObserverEntry.prototype;
                            if (!w3cNativeSupported) {
                              window.IntersectionObserver = function HijackedPolyfill() {};
                            }

                            var ioCtorThrows = '';
                            try { new IntersectionObserverEntry(); } catch (e) { ioCtorThrows = e.name; }
                            var roCtorThrows = '';
                            try { new ResizeObserverEntry(); } catch (e) { roCtorThrows = e.name; }

                            window.__ioInstanceOf = false;
                            window.__roInstanceOf = false;
                            var target = document.getElementById('target');
                            var io = new IntersectionObserver(function(entries) {
                              if (entries.length > 0) {
                                window.__ioInstanceOf = (entries[0] instanceof IntersectionObserverEntry);
                              }
                            });
                            var ro = new ResizeObserver(function(entries) {
                              if (entries.length > 0) {
                                window.__roInstanceOf = (entries[0] instanceof ResizeObserverEntry);
                              }
                            });
                            io.observe(target);
                            ro.observe(target);

                            window.__protoCheck = {
                              hasIoEntryWin: typeof window.IntersectionObserverEntry === 'function',
                              hasIoEntryGlobal: typeof globalThis.IntersectionObserverEntry === 'function',
                              hasRoEntryWin: typeof window.ResizeObserverEntry === 'function',
                              hasRoEntryGlobal: typeof globalThis.ResizeObserverEntry === 'function',
                              ioRatioInProto: 'intersectionRatio' in IntersectionObserverEntry.prototype,
                              ioIntersectingInProto: 'isIntersecting' in IntersectionObserverEntry.prototype,
                              ioTargetInProto: 'target' in IntersectionObserverEntry.prototype,
                              roContentRectInProto: 'contentRect' in ResizeObserverEntry.prototype,
                              roTargetInProto: 'target' in ResizeObserverEntry.prototype,
                              ioProtoObserve: typeof IntersectionObserver.prototype.observe,
                              ioProtoTakeRecords: typeof IntersectionObserver.prototype.takeRecords,
                              roProtoObserve: typeof ResizeObserver.prototype.observe,
                              roProtoDisconnect: typeof ResizeObserver.prototype.disconnect,
                              w3cNativeSupported: w3cNativeSupported,
                              notOverwritten: window.IntersectionObserver === nativeIo,
                              ioCtorThrows: ioCtorThrows,
                              roCtorThrows: roCtorThrows
                            };
                          </script>
                        </body>
                        </html>
                    """.trimIndent()
                    runtime.loadHtml(html, "https://wave50.local/entries")
                    runtime.stepPeriodicTick(16f)
                    val out = runtime.evaluateJavaScript(
                        """
                        JSON.stringify({
                          meta: window.__protoCheck,
                          ioInstanceOf: window.__ioInstanceOf,
                          roInstanceOf: window.__roInstanceOf
                        })
                        """.trimIndent()
                    ).second.orEmpty()
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(out).toContain("\"hasIoEntryWin\":true")
                    expect(out).toContain("\"hasIoEntryGlobal\":true")
                    expect(out).toContain("\"hasRoEntryWin\":true")
                    expect(out).toContain("\"hasRoEntryGlobal\":true")
                    expect(out).toContain("\"ioRatioInProto\":true")
                    expect(out).toContain("\"ioIntersectingInProto\":true")
                    expect(out).toContain("\"ioTargetInProto\":true")
                    expect(out).toContain("\"roContentRectInProto\":true")
                    expect(out).toContain("\"roTargetInProto\":true")
                    expect(out).toContain("\"ioProtoObserve\":\"function\"")
                    expect(out).toContain("\"ioProtoTakeRecords\":\"function\"")
                    expect(out).toContain("\"roProtoObserve\":\"function\"")
                    expect(out).toContain("\"roProtoDisconnect\":\"function\"")
                    expect(out).toContain("\"w3cNativeSupported\":true")
                    expect(out).toContain("\"notOverwritten\":true")
                    expect(out).toContain("\"ioCtorThrows\":\"TypeError\"")
                    expect(out).toContain("\"roCtorThrows\":\"TypeError\"")
                    expect(out).toContain("\"ioInstanceOf\":true")
                    expect(out).toContain("\"roInstanceOf\":true")
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
