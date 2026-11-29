package com.nexustools.genericui.ext.wysiwyg

import platform.UIKit.UIPasteboard

internal actual object WysiwygPlatformClipboard {
    private var inMemoryText: String? = null

    actual fun getText(): String? {
        val osText = try {
            UIPasteboard.generalPasteboard.string
        } catch (_: Throwable) {
            null
        }
        return osText ?: inMemoryText
    }

    actual fun setText(text: String) {
        inMemoryText = text
        try {
            UIPasteboard.generalPasteboard.string = text
        } catch (_: Throwable) {
            // Fallback already stored in inMemoryText.
        }
    }
}
