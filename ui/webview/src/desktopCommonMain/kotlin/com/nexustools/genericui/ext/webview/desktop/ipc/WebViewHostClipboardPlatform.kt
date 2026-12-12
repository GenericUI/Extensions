package com.nexustools.genericui.ext.webview.desktop.ipc

/**
 * Platform-specific OS clipboard primitives backing [WebViewHostClipboard].
 */
internal expect object WebViewHostClipboardPlatform {
    fun readOsClipboardText(): String?
    fun writeOsClipboardText(text: String): Boolean
}
