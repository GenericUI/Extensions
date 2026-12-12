package com.nexustools.genericui.ext.webview.desktop.plugin

import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostClipboard
import com.nexustools.knode.codecs.BinaryValue

/**
 * Built-in core [WebViewFeaturePlugin] routing `genericui.core.clipboard` host IPC requests
 * through [WebViewFeaturePluginRegistry] to [WebViewHostClipboard].
 */
object WebViewHostClipboardPlugin : WebViewFeaturePlugin {
    override val pluginId: String = WebViewHostClipboard.PLUGIN_ID
    override val capabilityKey: String = ""
    override val defaultEnabled: Boolean = true

    override fun handleHostPluginRequest(
        requestId: String,
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue? = WebViewHostClipboard.handleHostClipboardRequest(requestId, payload)
}
