package com.nexustools.genericui.ext.webview.websockets

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePlugin
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.runtime.KNodePlatformLock

/**
 * [WebViewFeaturePlugin] implementation installing and managing `window.WebSocket` bindings
 * backed by [KNodeWebSocketNativeAdapter] across isolated desktop WebView worker runtimes.
 */
object WebSocketsWebViewFeaturePlugin : WebViewFeaturePlugin {
    override val pluginId: String = "genericui.webview.websockets"
    override val capabilityKey: String = WebViewCapabilities.FEATURE_WEB_SOCKETS
    override val defaultEnabled: Boolean = false

    private val lock = KNodePlatformLock()
    private val bridgesByEngine = LinkedHashMap<WebAlienDocumentEngine, NjsWebSocketBridge>()
    private val bridgesByRuntime = LinkedHashMap<WebViewWorkerRuntime, NjsWebSocketBridge>()

    override fun installWorkerApis(context: WebViewWorkerPluginContext) {
        if (!context.capabilities.isEnabled(capabilityKey, defaultEnabled)) return

        val (previous, bridge) = lock.withLock {
            val prev = bridgesByEngine[context.engine]
            val created = NjsWebSocketBridge(
                jsGlobal = context.jsGlobal,
                windowObj = context.windowObj,
                scheduler = context.scheduler,
                events = context.events,
                engine = context.engine
            )
            bridgesByEngine[context.engine] = created
            bridgesByRuntime[context.runtime] = created
            prev to created
        }

        previous?.dispose()
        bridge.install()
    }

    override fun hasPendingAsyncWork(runtime: WebViewWorkerRuntime): Boolean {
        val bridge = lock.withLock {
            bridgesByRuntime[runtime] ?: bridgesByEngine[runtime.engine]
        } ?: return false
        return bridge.hasPendingAsyncWork()
    }

    override fun onDocumentDisposed(engine: WebAlienDocumentEngine) {
        val bridge = lock.withLock {
            bridgesByEngine[engine]
        } ?: return
        bridge.closeAllSockets()
    }

    override fun onWorkerDisposed(runtime: WebViewWorkerRuntime) {
        val bridge = lock.withLock {
            val fromRt = bridgesByRuntime.remove(runtime)
            val fromEng = bridgesByEngine.remove(runtime.engine)
            fromRt ?: fromEng
        } ?: return
        bridge.dispose()
    }
}
