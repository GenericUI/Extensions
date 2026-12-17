package com.nexustools.genericui.ext.webview.desktop.plugin

import com.nexustools.genericui.ext.webview.desktop.njs.WebFileListBuilder
import com.nexustools.knode.codecs.BinaryValue

/**
 * Built-in core [WebViewFeaturePlugin] routing `genericui.core.filechooser` host IPC requests
 * through [WebViewFeaturePluginRegistry] to [WebFileListBuilder].
 */
object WebViewFileChooserPlugin : WebViewFeaturePlugin {
    override val pluginId: String = WebFileListBuilder.PLUGIN_ID
    override val capabilityKey: String = ""
    override val defaultEnabled: Boolean = true

    override fun handleHostPluginRequest(
        requestId: String,
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue? = WebFileListBuilder.handleHostFileChooserRequest(requestId, payload)

    override suspend fun handleHostPluginRequestSuspend(
        requestId: String,
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue? = WebFileListBuilder.handleHostFileChooserRequestSuspend(requestId, payload)
}
