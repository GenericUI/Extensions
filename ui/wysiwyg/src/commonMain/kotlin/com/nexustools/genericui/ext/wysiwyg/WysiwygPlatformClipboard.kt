package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.system.SystemClipboard
import kotlin.concurrent.Volatile

/**
 * Clipboard bridge for `:extensions:ui:wysiwyg` delegating directly to core [SystemClipboard],
 * with an in-memory fallback when no native clipboard service is active.
 */
internal object WysiwygPlatformClipboard {
    @Volatile
    private var inMemoryText: String? = null

    fun getText(): String? = if (SystemClipboard.isSupported) {
        SystemClipboard.getText() ?: inMemoryText
    } else {
        inMemoryText
    }

    fun setText(text: String) {
        inMemoryText = text
        if (SystemClipboard.isSupported) {
            SystemClipboard.setText(text)
        }
    }
}
