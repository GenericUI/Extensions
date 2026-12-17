package com.nexustools.genericui.ext.webview.desktop.ipc

import platform.AppKit.NSPasteboard
import platform.AppKit.NSPasteboardTypeString

/**
 * macOS AppKit (`NSPasteboard`) clipboard implementation for [WebViewHostClipboardPlatform].
 */
internal actual object WebViewHostClipboardPlatform {
    actual fun readOsClipboardText(): String? {
        val pb = NSPasteboard.generalPasteboard
        return pb.stringForType(NSPasteboardTypeString)
    }

    actual fun writeOsClipboardText(text: String): Boolean {
        val pb = NSPasteboard.generalPasteboard
        pb.clearContents()
        return pb.setString(text, forType = NSPasteboardTypeString)
    }
}
