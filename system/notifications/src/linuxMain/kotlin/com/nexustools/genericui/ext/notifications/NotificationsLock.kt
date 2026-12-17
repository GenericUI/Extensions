@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.notifications

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.alloc
import kotlinx.cinterop.free
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import platform.posix.PTHREAD_MUTEX_RECURSIVE
import platform.posix.pthread_mutex_destroy
import platform.posix.pthread_mutex_init
import platform.posix.pthread_mutex_lock
import platform.posix.pthread_mutex_t
import platform.posix.pthread_mutex_unlock
import platform.posix.pthread_mutexattr_destroy
import platform.posix.pthread_mutexattr_init
import platform.posix.pthread_mutexattr_settype
import platform.posix.pthread_mutexattr_t
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.createCleaner

private class LinuxMutexResource(
    val mutex: CPointer<pthread_mutex_t>
)

private fun allocateRecursivePosixMutex(): CPointer<pthread_mutex_t> {
    val mutex = nativeHeap.alloc<pthread_mutex_t>()
    var initialized = false
    try {
        memScoped {
            val attr = alloc<pthread_mutexattr_t>()
            check(pthread_mutexattr_init(attr.ptr) == 0) { "pthread_mutexattr_init failed" }
            try {
                check(pthread_mutexattr_settype(attr.ptr, PTHREAD_MUTEX_RECURSIVE.toInt()) == 0) {
                    "pthread_mutexattr_settype failed"
                }
                check(pthread_mutex_init(mutex.ptr, attr.ptr) == 0) {
                    "pthread_mutex_init failed"
                }
                initialized = true
            } finally {
                pthread_mutexattr_destroy(attr.ptr)
            }
        }
    } finally {
        if (!initialized) {
            nativeHeap.free(mutex)
        }
    }
    return mutex.ptr
}

internal actual class NotificationsLock actual constructor() {
    private val resource = LinuxMutexResource(allocateRecursivePosixMutex())

    @OptIn(ExperimentalNativeApi::class)
    @Suppress("unused")
    private val cleaner = createCleaner(resource) { res ->
        pthread_mutex_destroy(res.mutex)
        nativeHeap.free(res.mutex)
    }

    actual fun lock() {
        pthread_mutex_lock(resource.mutex)
    }

    actual fun unlock() {
        pthread_mutex_unlock(resource.mutex)
    }
}
