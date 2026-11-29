package com.nexustools.genericui.ext.wysiwyg

import platform.AppKit.NSPasteboard
import platform.AppKit.NSPasteboardTypeString

internal actual object WysiwygPlatformClipboard {
    private var inMemoryText: String? = null

    actual fun getText(): String? {
        val osText = try {
            NSPasteboard.generalPasteboard.stringForType(NSPasteboardTypeString)
        } catch (_: Throwable) {
            null
        }
        return osText ?: inMemoryText
    }

    actual fun setText(text: String) {
        inMemoryText = text
        try {
            val pb = NSPasteboard.generalPasteboard
            pb.clearContents()
            pb.setString(text, forType = NSPasteboardTypeString)
        } catch (_: Throwable) {
            // Fallback already stored in inMemoryText.
        }
    }
}
