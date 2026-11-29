package com.nexustools.genericui.ext.wysiwyg

internal actual object WysiwygPlatformClipboard {
    private var inMemoryText: String? = null

    actual fun getText(): String? = inMemoryText

    actual fun setText(text: String) {
        inMemoryText = text
    }
}
