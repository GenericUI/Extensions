package com.nexustools.genericui.ext.webview.desktop.ipc

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import java.awt.AWTError
import java.awt.GraphicsEnvironment
import java.awt.HeadlessException
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.UnsupportedFlavorException
import java.io.IOException

/**
 * JVM Swing/AWT clipboard implementation for [WebViewHostClipboardPlatform].
 * Throws [UnsupportedBackendCapabilityException] in headless/displayless JVM environments.
 */
internal actual object WebViewHostClipboardPlatform {
    private fun unsupportedHeadless(operation: String, cause: Throwable? = null): Nothing =
        throw UnsupportedBackendCapabilityException(
            capability = "Clipboard.$operation",
            backendName = "jvm",
            message = "JVM AWT system clipboard is unavailable in headless mode for '$operation'.",
            cause = cause
        )

    actual fun readOsClipboardText(): String? {
        if (GraphicsEnvironment.isHeadless()) {
            unsupportedHeadless("readText")
        }
        return try {
            val clipboard = Toolkit.getDefaultToolkit().systemClipboard
            val contents = clipboard.getContents(null) ?: return null
            if (contents.isDataFlavorSupported(DataFlavor.stringFlavor)) {
                contents.getTransferData(DataFlavor.stringFlavor) as? String
            } else {
                null
            }
        } catch (e: HeadlessException) {
            unsupportedHeadless("readText", e)
        } catch (e: AWTError) {
            unsupportedHeadless("readText", e)
        } catch (e: IllegalStateException) {
            println("[GenericUI WebView] Clipboard read unavailable: ${e.message}")
            null
        } catch (e: SecurityException) {
            println("[GenericUI WebView] Clipboard read denied: ${e.message}")
            null
        } catch (e: UnsupportedFlavorException) {
            println("[GenericUI WebView] Clipboard flavor unsupported: ${e.message}")
            null
        } catch (e: IOException) {
            println("[GenericUI WebView] Clipboard read I/O error: ${e.message}")
            null
        }
    }

    actual fun writeOsClipboardText(text: String): Boolean {
        if (GraphicsEnvironment.isHeadless()) {
            unsupportedHeadless("writeText")
        }
        return try {
            val clipboard = Toolkit.getDefaultToolkit().systemClipboard
            clipboard.setContents(StringSelection(text), null)
            true
        } catch (e: HeadlessException) {
            unsupportedHeadless("writeText", e)
        } catch (e: AWTError) {
            unsupportedHeadless("writeText", e)
        } catch (e: IllegalStateException) {
            println("[GenericUI WebView] Clipboard write unavailable: ${e.message}")
            false
        } catch (e: SecurityException) {
            println("[GenericUI WebView] Clipboard write denied: ${e.message}")
            false
        }
    }
}
