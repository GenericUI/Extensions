@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.desktop.ipc

import java.awt.AWTError
import java.awt.GraphicsEnvironment
import java.awt.HeadlessException
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import kotlin.concurrent.atomics.AtomicReference

/**
 * JVM Swing/AWT clipboard implementation for [WebViewHostClipboardPlatform] with deterministic
 * headless fallback storage when running without a display server.
 */
internal actual object WebViewHostClipboardPlatform {
    private val headlessBuffer = AtomicReference<String?>(null)

    actual fun readOsClipboardText(): String? {
        if (GraphicsEnvironment.isHeadless()) {
            return headlessBuffer.load()
        }
        return try {
            val clipboard = Toolkit.getDefaultToolkit().systemClipboard
            val contents = clipboard.getContents(null)
            if (contents != null && contents.isDataFlavorSupported(DataFlavor.stringFlavor)) {
                contents.getTransferData(DataFlavor.stringFlavor) as? String
            } else {
                headlessBuffer.load()
            }
        } catch (_: HeadlessException) {
            headlessBuffer.load()
        } catch (_: AWTError) {
            headlessBuffer.load()
        } catch (_: IllegalStateException) {
            headlessBuffer.load()
        } catch (_: SecurityException) {
            headlessBuffer.load()
        }
    }

    actual fun writeOsClipboardText(text: String): Boolean {
        if (GraphicsEnvironment.isHeadless()) {
            headlessBuffer.store(text)
            return true
        }
        return try {
            val clipboard = Toolkit.getDefaultToolkit().systemClipboard
            clipboard.setContents(StringSelection(text), null)
            headlessBuffer.store(text)
            true
        } catch (_: HeadlessException) {
            headlessBuffer.store(text)
            true
        } catch (_: AWTError) {
            headlessBuffer.store(text)
            true
        } catch (_: IllegalStateException) {
            headlessBuffer.store(text)
            true
        } catch (_: SecurityException) {
            headlessBuffer.store(text)
            true
        }
    }
}
