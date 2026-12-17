@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.media.desktop.libvlc

import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.staticCFunction
import platform.windows.CloseHandle
import platform.windows.CreateThread
import platform.windows.INVALID_HANDLE_VALUE

internal actual fun isAppleMainThread(): Boolean = false

private val winDaemonThreadEntry = staticCFunction { param: COpaquePointer? ->
    val fn = param?.asStableRef<() -> Unit>()?.let { ref ->
        val action = ref.get()
        ref.dispose()
        action
    }
    fn?.invoke()
    0u
}

internal actual fun startLibVlcDaemonThread(name: String, block: () -> Unit): Boolean {
    val ref = StableRef.create(block)
    val handle = CreateThread(null, 0uL, winDaemonThreadEntry, ref.asCPointer(), 0u, null)
    if (handle == null || handle == INVALID_HANDLE_VALUE) {
        ref.dispose()
        return false
    }
    CloseHandle(handle)
    return true
}
