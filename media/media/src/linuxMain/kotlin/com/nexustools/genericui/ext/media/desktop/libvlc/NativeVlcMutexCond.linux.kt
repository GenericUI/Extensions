@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.media.desktop.libvlc

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.free
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import platform.posix.CLOCK_MONOTONIC
import platform.posix.ETIMEDOUT
import platform.posix.clock_gettime
import platform.posix.pthread_cond_broadcast
import platform.posix.pthread_cond_destroy
import platform.posix.pthread_cond_init
import platform.posix.pthread_cond_t
import platform.posix.pthread_cond_timedwait
import platform.posix.pthread_cond_wait
import platform.posix.pthread_condattr_destroy
import platform.posix.pthread_condattr_init
import platform.posix.pthread_condattr_setclock
import platform.posix.pthread_condattr_t
import platform.posix.pthread_mutex_destroy
import platform.posix.pthread_mutex_init
import platform.posix.pthread_mutex_lock
import platform.posix.pthread_mutex_t
import platform.posix.pthread_mutex_unlock
import platform.posix.timespec
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.createCleaner

private class LinuxVlcMutexCondResource(
    val mutex: CPointer<pthread_mutex_t>,
    val cond: CPointer<pthread_cond_t>
)

private fun allocateLinuxVlcMutexCondResource(): LinuxVlcMutexCondResource {
    val mutex = nativeHeap.alloc<pthread_mutex_t>()
    val mutexRc = pthread_mutex_init(mutex.ptr, null)
    if (mutexRc != 0) {
        nativeHeap.free(mutex)
        throw IllegalStateException("pthread_mutex_init failed: $mutexRc")
    }
    val cond = nativeHeap.alloc<pthread_cond_t>()
    val condRc = memScoped {
        val attr = alloc<pthread_condattr_t>()
        val attrRc = pthread_condattr_init(attr.ptr)
        if (attrRc != 0) {
            attrRc
        } else {
            try {
                pthread_condattr_setclock(attr.ptr, CLOCK_MONOTONIC)
                pthread_cond_init(cond.ptr, attr.ptr)
            } finally {
                pthread_condattr_destroy(attr.ptr)
            }
        }
    }
    if (condRc != 0) {
        pthread_mutex_destroy(mutex.ptr)
        nativeHeap.free(cond)
        nativeHeap.free(mutex)
        throw IllegalStateException("pthread_cond_init failed: $condRc")
    }
    return LinuxVlcMutexCondResource(mutex = mutex.ptr, cond = cond.ptr)
}

internal actual class NativeVlcMutexCond {
    private val resource = allocateLinuxVlcMutexCondResource()

    @OptIn(ExperimentalNativeApi::class)
    @Suppress("unused")
    private val cleaner = createCleaner(resource) { r ->
        pthread_cond_destroy(r.cond)
        pthread_mutex_destroy(r.mutex)
        nativeHeap.free(r.cond)
        nativeHeap.free(r.mutex)
    }

    actual fun lock() {
        pthread_mutex_lock(resource.mutex)
    }

    actual fun unlock() {
        pthread_mutex_unlock(resource.mutex)
    }

    actual fun wait() {
        pthread_cond_wait(resource.cond, resource.mutex)
    }

    actual fun waitTimed(timeoutMs: Long): Boolean = memScoped {
        val clampedMs = timeoutMs.coerceAtLeast(0L)
        val ts = alloc<timespec>()
        clock_gettime(CLOCK_MONOTONIC, ts.ptr)
        var sec = ts.tv_sec.toLong() + (clampedMs / 1_000L)
        var nsec = ts.tv_nsec.toLong() + ((clampedMs % 1_000L) * 1_000_000L)
        if (nsec >= 1_000_000_000L) {
            sec += nsec / 1_000_000_000L
            nsec %= 1_000_000_000L
        }
        ts.tv_sec = sec.convert()
        ts.tv_nsec = nsec.convert()
        pthread_cond_timedwait(resource.cond, resource.mutex, ts.ptr) != ETIMEDOUT
    }

    actual fun broadcast() {
        pthread_cond_broadcast(resource.cond)
    }
}
