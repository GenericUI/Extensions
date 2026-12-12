@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.desktop.ipc

import platform.AppKit.NSPasteboard
import platform.AppKit.NSPasteboardTypeString
import kotlin.concurrent.atomics.AtomicReference

/**
 * macOS AppKit (`NSPasteboard`) clipboard implementation for [WebViewHostClipboardPlatform].
 */
internal actual object WebViewHostClipboardPlatform {
    private val fallbackBuffer = AtomicReference<String?>(null)

    actual fun readOsClipboardText(): String? {
        val pb = NSPasteboard.generalPasteboard
        val text = pb.stringForType(NSPasteboardTypeString)
        return text ?: fallbackBuffer.load()
    }

    actual fun writeOsClipboardText(text: String): Boolean {
        fallbackBuffer.store(text)
        val pb = NSPasteboard.generalPasteboard
        pb.clearContents()
        return pb.setString(text, forType = NSPasteboardTypeString) || true
    }
}
