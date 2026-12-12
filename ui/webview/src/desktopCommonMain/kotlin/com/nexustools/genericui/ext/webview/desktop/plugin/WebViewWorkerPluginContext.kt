package com.nexustools.genericui.ext.webview.desktop.plugin

import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomEventSystem
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomNodeRegistry
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEventScheduler
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global

/**
 * Safe typed context passed to [WebViewFeaturePlugin.installWorkerApis] inside the isolated
 * desktop WebView worker process.
 */
class WebViewWorkerPluginContext internal constructor(
    val jsGlobal: Global,
    val runtime: WebViewWorkerRuntime,
    val registry: NjsDomNodeRegistry,
    val scheduler: NjsEventScheduler,
    val capabilities: WebViewResolvedCapabilities,
    val events: NjsDomEventSystem,
    val windowObj: GenericObject,
    val engine: WebAlienDocumentEngine,
    val consoleLogger: (level: String, message: String) -> Unit,
    private val hostRequestSender: (pluginId: String, command: String, payload: BinaryValue?) -> BinaryValue?
) {
    private val hostEventListeners = LinkedHashMap<String, MutableList<(eventName: String, payload: BinaryValue?) -> Unit>>()

    fun evalAsync(
        script: String,
        onResult: ((Pair<Boolean, String?>) -> Unit)? = null
    ) {
        scheduler.setTimeout(0.0) {
            val result = runtime.evaluateJavaScript(script)
            onResult?.invoke(result)
        }
    }

    fun dispatchWindowEvent(
        type: String,
        bubbles: Boolean = false,
        cancelable: Boolean = false,
        composed: Boolean = false,
        extraProps: ((GenericObject) -> Unit)? = null
    ): Boolean = events.dispatchSimpleEvent(
        targetKey = windowObj,
        type = type,
        bubbles = bubbles,
        cancelable = cancelable,
        composed = composed,
        extraProps = extraProps
    )

    fun sendHostPluginRequest(
        pluginId: String,
        command: String,
        payload: BinaryValue? = null
    ): BinaryValue? {
        require(pluginId.isNotBlank()) { "pluginId must not be blank" }
        require(command.isNotBlank()) { "command must not be blank" }
        return hostRequestSender(pluginId, command, payload)
    }

    fun addHostEventListener(
        pluginId: String,
        listener: (eventName: String, payload: BinaryValue?) -> Unit
    ) {
        require(pluginId.isNotBlank()) { "pluginId must not be blank" }
        val list = hostEventListeners.getOrPut(pluginId) { ArrayList() }
        if (listener !in list) {
            list.add(listener)
        }
    }

    fun removeHostEventListener(
        pluginId: String,
        listener: (eventName: String, payload: BinaryValue?) -> Unit
    ) {
        hostEventListeners[pluginId]?.remove(listener)
    }

    internal fun dispatchHostPluginEvent(
        pluginId: String,
        eventName: String,
        payload: BinaryValue?
    ) {
        val listeners = hostEventListeners[pluginId]?.toList().orEmpty()
        for (listener in listeners) {
            listener(eventName, payload)
        }
    }
}
