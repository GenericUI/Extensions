package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.NjsPlatformCompilerBootstrap
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.engine.WebViewKNodeBootstrap
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.Scope

private fun createWave33Runtime(
    jsErrors: MutableList<String> = ArrayList(),
    consoleLogs: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities(),
        userAgentOverride = null,
        onConsoleMessage = { lvl, msg, _, _ -> consoleLogs.add("$lvl:$msg") },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val webViewWave33CssomPrototypeAndBeaconSuite: JestSuiteNode =
    jestSuite("WebViewWave33CssomPrototypeAndBeaconTest") {

        it("cssomGeometryAccessorsLiveOnPrototypesWithoutPollutingElementOwnKeys", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val consoleLogs = ArrayList<String>()
            val runtime = createWave33Runtime(jsErrors = jsErrors, consoleLogs = consoleLogs)
            try {
                runtime.loadHtml(
                    """
                    <!DOCTYPE html>
                    <html><body>
                      <div id="box" style="width: 120px; height: 60px; overflow: auto;"><div style="height: 200px;">Hello</div></div>
                      <script>
                        var freshDiv = document.createElement('div');
                        var box = document.getElementById('box');
                        box.scrollTop = 12;
                        var rect = box.getBoundingClientRect();
                        window.__w33 = JSON.stringify({
                          freshKeys: Object.keys(freshDiv),
                          boxKeys: Object.keys(box),
                          inHtmlProto: 'offsetWidth' in HTMLElement.prototype && 'offsetParent' in HTMLElement.prototype,
                          inElemProto: 'clientWidth' in Element.prototype && 'scrollTop' in Element.prototype,
                          ownDescOnDiv: Object.getOwnPropertyDescriptor(freshDiv, 'offsetWidth') === undefined,
                          protoDesc: !!(Object.getOwnPropertyDescriptor(HTMLElement.prototype, 'offsetWidth') || {}).configurable,
                          boxOffsetW: box.offsetWidth,
                          boxClientW: box.clientWidth,
                          boxScrollTop: box.scrollTop,
                          rectW: rect.width,
                          rectH: rect.height
                        });
                      </script>
                    </body></html>
                    """.trimIndent(),
                    "https://wave33.test/cssom-proto.html"
                )
                runtime.stepPeriodicTick(16f)

                expect(jsErrors).toEqual(emptyList<String>())
                val out = runtime.evaluateJavaScript("window.__w33").second.orEmpty()
                expect(out).toContain(""""freshKeys":[]""")
                expect(out).toContain(""""boxKeys":[]""")
                expect(out).toContain(""""inHtmlProto":true""")
                expect(out).toContain(""""inElemProto":true""")
                expect(out).toContain(""""ownDescOnDiv":true""")
                expect(out).toContain(""""protoDesc":true""")
                expect(out).toContain(""""boxScrollTop":12""")
                expect(out).toContain(""""rectW":120""")
                expect(out).toContain(""""rectH":60""")
            } finally {
                runtime.dispose()
            }
        }

        it("navigatorSendBeaconInvokesTransportAndEmitsNetDiagBeaconLog", timeoutMs = 20_000L) {
            SystemKNodeBootstrap.ensureDefaultModulesRegistered()
            val cache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
            NjsPlatformCompilerBootstrap.ensureInitialized(cache)
            val consoleLogs = ArrayList<String>()
            val engine = WebAlienDocumentEngine(640, 480, WebViewResolvedCapabilities()).apply {
                onDiagnosticMessage = { lvl, msg -> consoleLogs.add("$lvl:$msg") }
            }
            val global = Global(RuntimeCompiler(cache)).apply { initStandards() }
            val scheduler = NjsEventScheduler()
            val events = NjsDomEventSystem(global, scheduler).apply {
                windowObject = global
                attachEventTargetMethods(global, global)
                installConstructors()
            }
            val registry = NjsDomNodeRegistry(global, engine, events).apply {
                windowObject = global
                installConstructors()
            }
            val bom = NjsBomApisBridge(
                jsGlobal = global,
                engine = engine,
                scheduler = scheduler,
                events = events,
                registry = registry,
                windowObj = global,
                userAgentOverride = null,
                onNavigateRequest = {},
                onReloadRequest = {},
                onConsoleLog = { lvl, msg -> consoleLogs.add("$lvl:$msg") }
            ).apply { install() }

            val captured = ArrayList<Triple<String, String?, String>>()
            val sseAndBeacon = NjsEventSourceAndBeaconBridge(
                jsGlobal = global,
                engine = engine,
                scheduler = scheduler,
                events = events,
                bomBridge = bom,
                windowObj = global,
                beaconTransport = { url, ctype, bytes ->
                    captured.add(Triple(url, ctype, bytes.decodeToString()))
                    true
                }
            ).apply { install() }
            try {
                engine.document.url = "https://example.test/watch"
                val script = global.compiler!!.compile(
                    "navigator.sendBeacon('https://example.test/beacon', 'payload=1');",
                    "wave33_beacon.js",
                    false
                )
                val res = script.exec(global, Scope(global))?.toBool() ?: false
                expect(res).toBe(true)
                expect(captured.size).toEqual(1)
                expect(captured[0].first).toBe("https://example.test/beacon")
                expect(captured[0].third).toBe("payload=1")
                expect(consoleLogs.any {
                    it.contains("[NetDiag] beacon") &&
                        it.contains("bytes=9") &&
                        it.contains("https://example.test/beacon") &&
                        it.contains("preview=payload=1")
                }).toBe(true)
            } finally {
                sseAndBeacon.dispose()
                global.close()
            }
        }
    }
