@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.wysiwyg

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKStringFromUtf16
import kotlinx.cinterop.usePinned
import platform.posix.memcpy
import platform.windows.CF_UNICODETEXT
import platform.windows.CloseClipboard
import platform.windows.EmptyClipboard
import platform.windows.GMEM_MOVEABLE
import platform.windows.GetClipboardData
import platform.windows.GlobalAlloc
import platform.windows.GlobalFree
import platform.windows.GlobalLock
import platform.windows.GlobalUnlock
import platform.windows.OpenClipboard
import platform.windows.SetClipboardData

internal actual object WysiwygPlatformClipboard {
    private var inMemoryText: String? = null

    actual fun getText(): String? {
        val winText = tryReadWin32Clipboard()
        return winText ?: inMemoryText
    }

    actual fun setText(text: String) {
        inMemoryText = text
        tryWriteWin32Clipboard(text)
    }

    private fun tryReadWin32Clipboard(): String? {
        if (OpenClipboard(null) == 0) return null
        return try {
            val handle = GetClipboardData(CF_UNICODETEXT.convert()) ?: return null
            val locked = GlobalLock(handle) ?: return null
            try {
                val utf16Ptr: CPointer<UShortVar> = locked.reinterpret()
                utf16Ptr.toKStringFromUtf16()
            } finally {
                GlobalUnlock(handle)
            }
        } catch (_: Throwable) {
            null
        } finally {
            CloseClipboard()
        }
    }

    private fun tryWriteWin32Clipboard(text: String) {
        if (OpenClipboard(null) == 0) return
        try {
            EmptyClipboard()
            val utf16 = CharArray(text.length + 1)
            for (i in text.indices) {
                utf16[i] = text[i]
            }
            utf16[text.length] = '\u0000'
            val byteCount = utf16.size * 2
            val hGlobal = GlobalAlloc(GMEM_MOVEABLE.toUInt(), byteCount.toULong()) ?: return
            val locked = GlobalLock(hGlobal)
            if (locked == null) {
                GlobalFree(hGlobal)
                return
            }
            utf16.usePinned { pinned ->
                memcpy(locked, pinned.addressOf(0), byteCount.toULong())
            }
            GlobalUnlock(hGlobal)
            if (SetClipboardData(CF_UNICODETEXT.convert(), hGlobal) == null) {
                GlobalFree(hGlobal)
            }
        } catch (_: Throwable) {
            // Fallback already stored in inMemoryText.
        } finally {
            CloseClipboard()
        }
    }
}
