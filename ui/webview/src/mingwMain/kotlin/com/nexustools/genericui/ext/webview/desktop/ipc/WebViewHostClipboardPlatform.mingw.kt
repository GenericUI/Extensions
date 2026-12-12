@file:OptIn(
    kotlin.concurrent.atomics.ExperimentalAtomicApi::class,
    kotlinx.cinterop.ExperimentalForeignApi::class
)

package com.nexustools.genericui.ext.webview.desktop.ipc

import kotlinx.cinterop.get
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
import kotlin.concurrent.atomics.AtomicReference

/**
 * Windows Win32 (`OpenClipboard` / `CF_UNICODETEXT`) clipboard implementation for
 * [WebViewHostClipboardPlatform].
 */
internal actual object WebViewHostClipboardPlatform {
    private val fallbackBuffer = AtomicReference<String?>(null)

    private fun tryOpenClipboard(): Boolean {
        for (attempt in 0 until 5) {
            if (OpenClipboard(null) != 0) return true
            Sleep(4u)
        }
        return false
    }

    actual fun readOsClipboardText(): String? {
        if (!tryOpenClipboard()) {
            return fallbackBuffer.load()
        }
        return try {
            val handle = GetClipboardData(CF_UNICODETEXT.toUInt()) ?: return fallbackBuffer.load()
            val ptr = GlobalLock(handle) ?: return fallbackBuffer.load()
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
        fallbackBuffer.store(text)
        if (!tryOpenClipboard()) {
            return true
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
