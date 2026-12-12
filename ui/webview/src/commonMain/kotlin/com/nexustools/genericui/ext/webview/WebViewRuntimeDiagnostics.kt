package com.nexustools.genericui.ext.webview

/**
 * Optional process/runtime diagnostics capability exposed by out-of-process worker [WebView]
 * instances through `webView.getCapability<WebViewRuntimeDiagnostics>()`.
 */
interface WebViewRuntimeDiagnostics : WebViewCapability {
    fun getWorkerProcessId(): Long?
}
