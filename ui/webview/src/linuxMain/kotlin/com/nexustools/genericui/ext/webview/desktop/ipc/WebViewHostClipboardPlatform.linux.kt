package com.nexustools.genericui.ext.webview.desktop.ipc

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException

/**
 * Linux [WebViewHostClipboardPlatform] fallback.
 *
 * Interactive Linux sessions delegate to [com.nexustools.genericui.system.SystemClipboard]
 * (`gdk_clipboard` / `QClipboard`); standalone headless environments without a display/toolkit
 * backend fail explicitly with [UnsupportedBackendCapabilityException].
 */
internal actual object WebViewHostClipboardPlatform {
    private fun unsupported(operation: String): Nothing =
        throw UnsupportedBackendCapabilityException(
            capability = "Clipboard.$operation",
            backendName = "linux",
            message = "Linux WebView clipboard '$operation' requires an active GTK (gdk_clipboard) or KDE (QClipboard) SystemClipboard backend."
        )

    actual fun readOsClipboardText(): String? = unsupported("readText")

    actual fun writeOsClipboardText(text: String): Boolean = unsupported("writeText")
}
