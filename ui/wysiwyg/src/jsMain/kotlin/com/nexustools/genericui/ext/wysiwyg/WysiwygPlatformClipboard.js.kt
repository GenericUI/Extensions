package com.nexustools.genericui.ext.wysiwyg

internal actual object WysiwygPlatformClipboard {
    private var inMemoryText: String? = null

    actual fun getText(): String? = inMemoryText

    actual fun setText(text: String) {
        inMemoryText = text
        try {
            js(
                "if (typeof navigator !== 'undefined' && navigator.clipboard && navigator.clipboard.writeText) { navigator.clipboard.writeText(text).catch(function(){}); }"
            )
        } catch (_: Throwable) {
            // Fallback already stored in inMemoryText.
        }
    }
}
