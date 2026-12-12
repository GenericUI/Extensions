package com.nexustools.genericui.ext.webview.desktop.ipc

import com.nexustools.genericui.system.SystemClipboard
import com.nexustools.knode.codecs.BinaryValue

/**
 * Host-side OS clipboard RPC handler (`genericui.core.clipboard`) bridging desktop WebView
 * worker clipboard requests (`readText` / `writeText`) to [SystemClipboard] when active,
 * falling back to [WebViewHostClipboardPlatform] in standalone headless environments.
 */
object WebViewHostClipboard {
    const val PLUGIN_ID: String = "genericui.core.clipboard"
    const val CMD_READ_TEXT: String = "readText"
    const val CMD_WRITE_TEXT: String = "writeText"

    fun readText(): String? {
        if (SystemClipboard.isSupported) {
            return SystemClipboard.getText()
        }
        return WebViewHostClipboardPlatform.readOsClipboardText()
    }

    fun writeText(text: String): Boolean {
        if (SystemClipboard.isSupported) {
            SystemClipboard.setText(text)
            return true
        }
        return WebViewHostClipboardPlatform.writeOsClipboardText(text)
    }

    fun handleHostClipboardRequest(command: String, payload: BinaryValue?): BinaryValue? {
        return when (command) {
            CMD_READ_TEXT -> {
                val text = readText()
                BinaryValue.ofObject(
                    linkedMapOf(
                        "text" to (if (text != null) BinaryValue.ofString(text) else BinaryValue.Null)
                    )
                )
            }
            CMD_WRITE_TEXT -> {
                val text = payload?.get("text")?.takeIf { !it.isNull }?.asString()
                    ?: payload?.takeIf { !it.isNull }?.asString()
                    ?: ""
                val ok = writeText(text)
                BinaryValue.ofObject(
                    linkedMapOf(
                        "ok" to BinaryValue.ofBoolean(ok)
                    )
                )
            }
            else -> throw IllegalArgumentException("Unsupported clipboard command '$command'")
        }
    }
}
