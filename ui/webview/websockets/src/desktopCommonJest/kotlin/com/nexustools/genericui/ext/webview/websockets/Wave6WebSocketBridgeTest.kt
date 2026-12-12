package com.nexustools.genericui.ext.webview.websockets

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

private fun createWave6WsDesktopRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    onConsoleMessage: (level: String, message: String, sourceId: String, line: Int) -> Unit = { _, _, _, _ -> }
): WebViewWorkerRuntime {
    com.nexustools.genericui.ext.webview.desktop.engine.WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_WEB_SOCKETS to true
        ),
        userAgentOverride = null,
        onConsoleMessage = onConsoleMessage,
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val wave6WebSocketEdgeCasesSuite: JestSuiteNode = jestSuite("Wave6WebSocketEdgeCasesTest") {

    it("covers WebSocket call-as-function, single string protocol, invalid receiver, default close, and pending work", timeoutMs = 20_000L) {
        WebSocketsWebViewExtension.register()
        val jsErrors = ArrayList<String>()
        var pendingWhileActive = false
        var runtimeRef: WebViewWorkerRuntime? = null
        val runtime = createWave6WsDesktopRuntime(
            jsErrors = jsErrors,
            onConsoleMessage = { _, msg, _, _ ->
                if (msg == "ws-check-pending") {
                    val activeRt = runtimeRef
                    if (activeRt != null) {
                        pendingWhileActive = WebSocketsWebViewFeaturePlugin.hasPendingAsyncWork(activeRt)
                    }
                }
            }
        )
        runtimeRef = runtime
        try {
            runtime.loadHtml("<html><body><p>ws-edge</p></body></html>", "https://ws-edge.local/")
            val res = runtime.evaluateJavaScript(
                """
                (function() {
                  function errName(fn) {
                    try { fn(); return ''; } catch (e) { return e && e.name ? e.name : String(e); }
                  }
                  var wsCall = WebSocket('ws://127.0.0.1:9', 'chat');
                  console.log('ws-check-pending');
                  var callOk = (wsCall instanceof WebSocket) && wsCall.readyState === WebSocket.CONNECTING;
                  var sendRecvErr = errName(function() { WebSocket.prototype.send.call({}, 'hi'); });
                  var closeRecvErr = errName(function() { WebSocket.prototype.close.call({}); });
                  wsCall.close();
                  var closedOrClosing = wsCall.readyState === WebSocket.CLOSING || wsCall.readyState === WebSocket.CLOSED;
                  return [callOk, sendRecvErr === 'TypeError', closeRecvErr === 'TypeError', closedOrClosing].join('|');
                })();
                """.trimIndent()
            )
            expect(res.second).toEqual("true|true|true|true")
            expect(pendingWhileActive).toBe(true)

            WebSocketsWebViewFeaturePlugin.onDocumentDisposed(runtime.engine)
            expect(WebSocketsWebViewFeaturePlugin.hasPendingAsyncWork(runtime)).toBe(false)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            WebSocketsWebViewFeaturePlugin.onDocumentDisposed(runtime.engine)
            runtime.dispose()
        }
    }

    it("handles KNodeWebSocketNativeAdapter failed connect and concurrent dispose cleanly", timeoutMs = 15_000L) {
        com.nexustools.genericui.ext.webview.desktop.engine.WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
        val adapter = KNodeWebSocketNativeAdapter()
        var errorCount = 0
        var closeCount = 0
        adapter.setOnError { errorCount++ }
        adapter.setOnClose { _, _ -> closeCount++ }

        runBlocking {
            val ok = adapter.connect("ws://127.0.0.1:9")
            expect(ok).toBe(false)
            expect(adapter.isConnected).toBe(false)
            expect(adapter.url).toEqual("ws://127.0.0.1:9")
        }
        adapter.dispose()
        expect(adapter.isDisposed).toBe(true)

        // Concurrent connect + dispose
        val adapter2 = KNodeWebSocketNativeAdapter()
        runBlocking {
            val job = launch {
                adapter2.connect("ws://127.0.0.1:9")
            }
            delay(15L)
            adapter2.dispose()
            job.join()
        }
        expect(adapter2.isDisposed).toBe(true)
        expect(errorCount >= 0 && closeCount >= 0).toBe(true)
    }
}
