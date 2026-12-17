@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.media.desktop.libvlc

import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.alloc
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.staticCFunction
import platform.Foundation.NSThread
import platform.posix.PTHREAD_CREATE_DETACHED
import platform.posix.pthread_attr_destroy
import platform.posix.pthread_attr_init
import platform.posix.pthread_attr_setdetachstate
import platform.posix.pthread_attr_t
import platform.posix.pthread_create
import platform.posix.pthread_tVar

internal actual fun isAppleMainThread(): Boolean = NSThread.isMainThread

private val macosDaemonThreadEntry = staticCFunction<COpaquePointer?, COpaquePointer?> { param ->
    val fn = param?.asStableRef<() -> Unit>()?.let { ref ->
        val action = ref.get()
        ref.dispose()
        action
    }
    fn?.invoke()
    null
}

internal actual fun startLibVlcDaemonThread(name: String, block: () -> Unit): Boolean {
    val ref = StableRef.create(block)
    val rc = memScoped {
        val attr = alloc<pthread_attr_t>()
        if (pthread_attr_init(attr.ptr) != 0) {
            return@memScoped -1
        }
        try {
            pthread_attr_setdetachstate(attr.ptr, PTHREAD_CREATE_DETACHED)
            val tid = alloc<pthread_tVar>()
            pthread_create(tid.ptr, attr.ptr, macosDaemonThreadEntry, ref.asCPointer())
        } finally {
            pthread_attr_destroy(attr.ptr)
        }
    }
    if (rc != 0) {
        ref.dispose()
        return false
    }
    return true
}
