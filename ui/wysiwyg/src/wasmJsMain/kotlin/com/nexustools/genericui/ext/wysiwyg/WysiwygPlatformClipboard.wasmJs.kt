@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.nexustools.genericui.ext.wysiwyg

@JsFun(
    "(text) => { try { if (typeof navigator !== 'undefined' && navigator.clipboard && navigator.clipboard.writeText) { navigator.clipboard.writeText(text).catch(() => {}); } } catch (e) {} }"
)
private external fun writeBrowserClipboardAsync(text: String)

internal actual object WysiwygPlatformClipboard {
    private var inMemoryText: String? = null

    actual fun getText(): String? = inMemoryText

    actual fun setText(text: String) {
        inMemoryText = text
        try {
            writeBrowserClipboardAsync(text)
        } catch (_: Throwable) {
            // Fallback already stored in inMemoryText.
        }
    }
}
