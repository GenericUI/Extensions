package com.nexustools.genericui.ext.wysiwyg

/**
 * Platform-abstracted OS clipboard bridge for `:extensions:ui:wysiwyg`, with safe in-memory
 * fallback for headless tests and unsupported sandboxes.
 */
internal expect object WysiwygPlatformClipboard {
    fun getText(): String?
    fun setText(text: String)
}
