package com.nexustools.genericui.ext.webview.websockets

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebViewKNodeBootstrap
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.runBlocking

private fun createWebSocketsTestRuntime(
    capabilities: WebViewResolvedCapabilities = WebViewResolvedCapabilities.withOverrides(
        WebViewCapabilities.FEATURE_WEB_SOCKETS to true
    ),
    jsErrors: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = capabilities,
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
val webSocketsWebViewCompanionSuite: JestSuiteNode = jestSuite("WebSocketsWebViewCompanionTest") {

    it("registers plugin idempotently and gates WebSocket when capability is disabled", timeoutMs = 20_000L) {
        WebSocketsWebViewExtension.register()
        WebSocketsWebViewExtension.register()

        expect(WebViewFeaturePluginRegistry.find("genericui.webview.websockets")).toBe(WebSocketsWebViewFeaturePlugin)
        expect(WebViewFeaturePluginRegistry.all().count { it.pluginId == "genericui.webview.websockets" }).toBe(1)
        expect(WebViewResolvedCapabilities().isEnabled(WebViewCapabilities.FEATURE_WEB_SOCKETS)).toBe(false)

        val jsErrors = ArrayList<String>()
        val runtime = createWebSocketsTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_WEB_SOCKETS to false),
            jsErrors = jsErrors
        )
        try {
            runtime.loadHtml("<html><body><p>no-ws</p></body></html>", "https://ws-gated.local/")
            val res = runtime.evaluateJavaScript(
                """
                (function () {
                  return [
                    typeof WebSocket === 'undefined',
                    typeof window.WebSocket === 'undefined',
                    'WebSocket' in window === false
                  ].join('|');
                })();
                """.trimIndent()
            )
            expect(jsErrors).toEqual(emptyList<String>())
            expect(res.second).toEqual("true|true|true")
            expect(WebSocketsWebViewFeaturePlugin.hasPendingAsyncWork(runtime)).toBe(false)
        } finally {
            runtime.dispose()
        }
    }

    it("installs WebSocket constructor, constants, prototype inheritance, and validation rules", timeoutMs = 20_000L) {
        WebSocketsWebViewExtension.register()
        val jsErrors = ArrayList<String>()
        val runtime = createWebSocketsTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_WEB_SOCKETS to true),
            jsErrors = jsErrors
        )
        try {
            runtime.loadHtml("<html><body><p>ws-validation</p></body></html>", "https://ws.local/")
            val res = runtime.evaluateJavaScript(
                """
                (function () {
                  var constantsOk = typeof WebSocket === 'function' &&
                    window.WebSocket === WebSocket &&
                    WebSocket.CONNECTING === 0 &&
                    WebSocket.OPEN === 1 &&
                    WebSocket.CLOSING === 2 &&
                    WebSocket.CLOSED === 3 &&
                    WebSocket.prototype.CONNECTING === 0 &&
                    WebSocket.prototype.OPEN === 1 &&
                    WebSocket.prototype.CLOSING === 2 &&
                    WebSocket.prototype.CLOSED === 3;

                  function catchName(fn) {
                    try {
                      fn();
                      return '';
                    } catch (e) {
                      return e && e.name ? e.name : 'Error';
                    }
                  }

                  var missingArgErr = catchName(function () { new WebSocket(); });
                  var httpSchemeErr = catchName(function () { new WebSocket('http://invalid.local'); });
                  var httpsSchemeErr = catchName(function () { new WebSocket('https://invalid.local'); });
                  var blankUrlErr = catchName(function () { new WebSocket(''); });
                  var dupProtoErr = catchName(function () { new WebSocket('ws://127.0.0.1:9', ['chat', 'chat']); });
                  var emptyProtoErr = catchName(function () { new WebSocket('ws://127.0.0.1:9', ['']); });
                  var spaceProtoErr = catchName(function () { new WebSocket('ws://127.0.0.1:9', ['bad proto']); });
                  var commaProtoErr = catchName(function () { new WebSocket('ws://127.0.0.1:9', ['a,b']); });

                  var ws = new WebSocket('ws://127.0.0.1:9', ['chat', 'v2']);
                  var protoOk = (ws instanceof WebSocket) &&
                    (ws instanceof EventTarget) &&
                    typeof ws.addEventListener === 'function' &&
                    ws.url === 'ws://127.0.0.1:9' &&
                    ws.readyState === WebSocket.CONNECTING &&
                    ws.bufferedAmount === 0 &&
                    ws.protocol === '' &&
                    ws.extensions === '' &&
                    ws.binaryType === 'blob';

                  ws.binaryType = 'arraybuffer';
                  var binTypeSet = ws.binaryType === 'arraybuffer';
                  ws.binaryType = 'invalid-type';
                  var binTypeIgnored = ws.binaryType === 'arraybuffer';

                  var sendWhileConnectingErr = catchName(function () { ws.send('early'); });
                  var badCode1005Err = catchName(function () { ws.close(1005); });
                  var badCode2999Err = catchName(function () { ws.close(2999); });
                  var badCode5000Err = catchName(function () { ws.close(5000); });
                  var badCode999Err = catchName(function () { ws.close(999); });
                  var longReason = '';
                  for (var i = 0; i < 124; i++) longReason += 'a';
                  var longReasonErr = catchName(function () { ws.close(1000, longReason); });

                  ws.close(3001, 'closing-cleanly');
                  var closingStateOk = ws.readyState === WebSocket.CLOSING;
                  ws.send('ignored-while-closing');

                  return [
                    constantsOk,
                    missingArgErr === 'TypeError',
                    httpSchemeErr === 'SyntaxError',
                    httpsSchemeErr === 'SyntaxError',
                    blankUrlErr === 'SyntaxError',
                    dupProtoErr === 'SyntaxError',
                    emptyProtoErr === 'SyntaxError',
                    spaceProtoErr === 'SyntaxError',
                    commaProtoErr === 'SyntaxError',
                    protoOk,
                    binTypeSet,
                    binTypeIgnored,
                    sendWhileConnectingErr === 'InvalidStateError',
                    badCode1005Err === 'InvalidAccessError',
                    badCode2999Err === 'InvalidAccessError',
                    badCode5000Err === 'InvalidAccessError',
                    badCode999Err === 'InvalidAccessError',
                    longReasonErr === 'SyntaxError',
                    closingStateOk
                  ].join('|');
                })();
                """.trimIndent()
            )
            expect(jsErrors).toEqual(emptyList<String>())
            expect(res.second).toEqual(List(19) { "true" }.joinToString("|"))
        } finally {
            WebSocketsWebViewFeaturePlugin.onDocumentDisposed(runtime.engine)
            runtime.dispose()
        }
    }

    it("closes active sockets on document disposal while keeping WebSocket usable on subsequent documents", timeoutMs = 20_000L) {
        WebSocketsWebViewExtension.register()
        val jsErrors = ArrayList<String>()
        val runtime = createWebSocketsTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_WEB_SOCKETS to true),
            jsErrors = jsErrors
        )
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                  <script>
                    window.__ws = new WebSocket('ws://127.0.0.1:9');
                    window.__initialState = window.__ws.readyState;
                  </script>
                </body></html>
                """.trimIndent(),
                "https://ws-lifecycle.local/page1"
            )
            expect(runtime.evaluateJavaScript("window.__initialState").second).toEqual("0")

            WebSocketsWebViewFeaturePlugin.onDocumentDisposed(runtime.engine)
            expect(WebSocketsWebViewFeaturePlugin.hasPendingAsyncWork(runtime)).toBe(false)

            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                  <script>
                    const ws2 = new WebSocket('wss://127.0.0.1:9');
                    window.__secondOk = (typeof WebSocket === 'function') && (ws2.readyState === 0);
                  </script>
                </body></html>
                """.trimIndent(),
                "https://ws-lifecycle.local/page2"
            )
            expect(runtime.evaluateJavaScript("window.__secondOk").second).toEqual("true")

            WebSocketsWebViewFeaturePlugin.onDocumentDisposed(runtime.engine)
            expect(WebSocketsWebViewFeaturePlugin.hasPendingAsyncWork(runtime)).toBe(false)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("enforces KNodeWebSocketNativeAdapter connection and disposal invariants", timeoutMs = 15_000L) {
        WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
        val adapter = KNodeWebSocketNativeAdapter()
        expect(adapter.isConnected).toBe(false)
        expect(adapter.isDisposed).toBe(false)
        expect(adapter.bufferedAmount).toBe(0L)
        expect(adapter.protocol).toEqual("")
        expect(adapter.extensions).toEqual("")
        expect(adapter.url).toBeNull()

        runBlocking {
            expect(adapter.sendText("not-open")).toBe(false)
            expect(adapter.sendBinary(byteArrayOf(1, 2, 3))).toBe(false)
            adapter.close(1000, "noop")
        }

        adapter.dispose()
        adapter.dispose()
        expect(adapter.isDisposed).toBe(true)
        expect(adapter.isConnected).toBe(false)

        runBlocking {
            expect(adapter.connect("ws://127.0.0.1:9")).toBe(false)
            expect(adapter.sendText("after-dispose")).toBe(false)
            expect(adapter.sendBinary(byteArrayOf(4, 5))).toBe(false)
        }
    }
}
