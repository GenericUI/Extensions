@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.webview.desktop.ipc

import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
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
import platform.windows.Sleep
import platform.windows.WCHARVar

/**
 * Windows Win32 (`OpenClipboard` / `CF_UNICODETEXT`) clipboard implementation for
 * [WebViewHostClipboardPlatform].
 */
internal actual object WebViewHostClipboardPlatform {
    private fun tryOpenClipboard(): Boolean {
        for (attempt in 0 until 5) {
            if (OpenClipboard(null) != 0) return true
            Sleep(4u)
        }
        return false
    }

    actual fun readOsClipboardText(): String? {
        if (!tryOpenClipboard()) {
            return null
        }
        return try {
            val handle = GetClipboardData(CF_UNICODETEXT.toUInt()) ?: return null
            val ptr = GlobalLock(handle) ?: return null
            try {
                ptr.reinterpret<WCHARVar>().toKString()
            } finally {
                GlobalUnlock(handle)
            }
        } finally {
            CloseClipboard()
        }
    }

    actual fun writeOsClipboardText(text: String): Boolean {
        if (!tryOpenClipboard()) {
            return false
        }
        return try {
            EmptyClipboard()
            val charCount = text.length + 1
            val byteSize = (charCount * 2).toULong()
            val hMem = GlobalAlloc(GMEM_MOVEABLE.toUInt(), byteSize) ?: return false
            val locked = GlobalLock(hMem)?.reinterpret<WCHARVar>()
            if (locked == null) {
                GlobalFree(hMem)
                return false
            }
            for (i in text.indices) {
                locked[i] = text[i].code.toUShort()
            }
            locked[text.length] = 0u
            GlobalUnlock(hMem)
            if (SetClipboardData(CF_UNICODETEXT.toUInt(), hMem) == null) {
                GlobalFree(hMem)
                false
            } else {
                true
            }
        } finally {
            CloseClipboard()
        }
    }
}
