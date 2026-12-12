@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.media.desktop.libvlc

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.alloc
import kotlinx.cinterop.free
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import platform.posix.pthread_cond_broadcast
import platform.posix.pthread_cond_destroy
import platform.posix.pthread_cond_init
import platform.posix.pthread_cond_t
import platform.posix.pthread_cond_wait
import platform.posix.pthread_mutex_destroy
import platform.posix.pthread_mutex_init
import platform.posix.pthread_mutex_lock
import platform.posix.pthread_mutex_t
import platform.posix.pthread_mutex_unlock

internal actual class NativeVlcMutexCond {
    private val mutex: CPointer<pthread_mutex_t> = nativeHeap.alloc<pthread_mutex_t>().also {
        pthread_mutex_init(it.ptr, null)
    }.ptr
    private val cond: CPointer<pthread_cond_t> = nativeHeap.alloc<pthread_cond_t>().also {
        pthread_cond_init(it.ptr, null)
    }.ptr

    actual fun lock() {
        pthread_mutex_lock(mutex)
    }

    actual fun unlock() {
        pthread_mutex_unlock(mutex)
    }

    actual fun wait() {
        pthread_cond_wait(cond, mutex)
    }

    actual fun broadcast() {
        pthread_cond_broadcast(cond)
    }

    actual fun dispose() {
        pthread_cond_destroy(cond)
        pthread_mutex_destroy(mutex)
        nativeHeap.free(cond)
        nativeHeap.free(mutex)
    }
}
