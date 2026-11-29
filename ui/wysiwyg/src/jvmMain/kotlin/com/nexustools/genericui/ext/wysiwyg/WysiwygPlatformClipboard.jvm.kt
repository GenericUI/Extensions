package com.nexustools.genericui.ext.wysiwyg

import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection

internal actual object WysiwygPlatformClipboard {
    @Volatile
    private var inMemoryText: String? = null

    actual fun getText(): String? {
        val osText = try {
            val clipboard = Toolkit.getDefaultToolkit().systemClipboard
            if (clipboard.isDataFlavorAvailable(DataFlavor.stringFlavor)) {
                clipboard.getData(DataFlavor.stringFlavor) as? String
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
        return osText ?: inMemoryText
    }

    actual fun setText(text: String) {
        inMemoryText = text
        try {
            val clipboard = Toolkit.getDefaultToolkit().systemClipboard
            clipboard.setContents(StringSelection(text), null)
        } catch (_: Throwable) {
            // Headless JVM environments fall back to inMemoryText.
        }
    }
}
