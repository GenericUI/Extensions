@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.media.desktop.libvlc

import kotlinx.cinterop.alloc
import kotlinx.cinterop.free
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import platform.posix.pthread_cond_broadcast
import platform.posix.pthread_cond_destroy
import platform.posix.pthread_cond_init
import platform.posix.pthread_cond_tVar
import platform.posix.pthread_cond_wait
import platform.posix.pthread_mutex_destroy
import platform.posix.pthread_mutex_init
import platform.posix.pthread_mutex_lock
import platform.posix.pthread_mutex_tVar
import platform.posix.pthread_mutex_unlock

internal actual class NativeVlcMutexCond {
    private val mutexVar: pthread_mutex_tVar = nativeHeap.alloc<pthread_mutex_tVar>().also {
        pthread_mutex_init(it.ptr, null)
    }
    private val condVar: pthread_cond_tVar = nativeHeap.alloc<pthread_cond_tVar>().also {
        pthread_cond_init(it.ptr, null)
    }

    actual fun lock() {
        pthread_mutex_lock(mutexVar.ptr)
    }

    actual fun unlock() {
        pthread_mutex_unlock(mutexVar.ptr)
    }

    actual fun wait() {
        pthread_cond_wait(condVar.ptr, mutexVar.ptr)
    }

    actual fun broadcast() {
        pthread_cond_broadcast(condVar.ptr)
    }

    actual fun dispose() {
        pthread_cond_destroy(condVar.ptr)
        pthread_mutex_destroy(mutexVar.ptr)
        nativeHeap.free(condVar)
        nativeHeap.free(mutexVar)
    }
}
