package com.nexustools.genericui.ext.webview

/**
 * Optional CDP-compatible DevTools protocol capability exposed by desktop worker [WebView]
 * instances through `webView.getCapability<WebViewDevToolsSession>()`.
 */
interface WebViewDevToolsSession : WebViewCapability {
    suspend fun sendCommand(method: String, paramsJson: String = "{}"): String
    fun setAttached(attached: Boolean)
    fun addEventListener(listener: (method: String, paramsJson: String) -> Unit)
    fun removeEventListener(listener: (method: String, paramsJson: String) -> Unit)
}
