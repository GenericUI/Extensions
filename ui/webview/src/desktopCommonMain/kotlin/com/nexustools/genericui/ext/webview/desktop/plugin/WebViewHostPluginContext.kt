package com.nexustools.genericui.ext.webview.desktop.plugin

import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.knode.codecs.BinaryValue

/**
 * Host-side context passed to [WebViewFeaturePlugin] lifecycle and IPC request handlers inside
 * the desktop application process.
 */
class WebViewHostPluginContext internal constructor(
    val webViewId: String,
    val config: WebViewConfig,
    private val workerEventEmitter: (pluginId: String, eventName: String, payload: BinaryValue?) -> Boolean,
    private val fullscreenRequester: ((Boolean) -> Unit)? = null,
    private val pointerLockRequester: ((Boolean) -> Unit)? = null
) {
    fun emitWorkerPluginEvent(
        pluginId: String,
        eventName: String,
        payload: BinaryValue? = null
    ): Boolean {
        require(pluginId.isNotBlank()) { "pluginId must not be blank" }
        require(eventName.isNotBlank()) { "eventName must not be blank" }
        return workerEventEmitter(pluginId, eventName, payload)
    }

    fun requestFullscreen(fullscreen: Boolean) {
        fullscreenRequester?.invoke(fullscreen)
    }

    fun requestPointerLock(locked: Boolean) {
        pointerLockRequester?.invoke(locked)
    }
}
