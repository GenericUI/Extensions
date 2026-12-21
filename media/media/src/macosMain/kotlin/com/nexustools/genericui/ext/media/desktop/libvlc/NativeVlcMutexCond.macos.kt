@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.media.desktop.libvlc

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.free
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import platform.posix.ETIMEDOUT
import platform.posix.pthread_cond_broadcast
import platform.posix.pthread_cond_destroy
import platform.posix.pthread_cond_init
import platform.posix.pthread_cond_t
import platform.posix.pthread_cond_timedwait_relative_np
import platform.posix.pthread_cond_wait
import platform.posix.pthread_mutex_destroy
import platform.posix.pthread_mutex_init
import platform.posix.pthread_mutex_lock
import platform.posix.pthread_mutex_t
import platform.posix.pthread_mutex_unlock
import platform.posix.timespec
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.createCleaner
import kotlin.time.TimeSource

private class MacosVlcMutexCondResource(
    val mutex: CPointer<pthread_mutex_t>,
    val cond: CPointer<pthread_cond_t>
)

private fun allocateMacosVlcMutexCondResource(): MacosVlcMutexCondResource {
    val mutex = nativeHeap.alloc<pthread_mutex_t>()
    val mutexRc = pthread_mutex_init(mutex.ptr, null)
    if (mutexRc != 0) {
        nativeHeap.free(mutex)
        throw IllegalStateException("pthread_mutex_init failed: $mutexRc")
    }
    val cond = nativeHeap.alloc<pthread_cond_t>()
    val condRc = pthread_cond_init(cond.ptr, null)
    if (condRc != 0) {
        pthread_mutex_destroy(mutex.ptr)
        nativeHeap.free(cond)
        nativeHeap.free(mutex)
        throw IllegalStateException("pthread_cond_init failed: $condRc")
    }
    return MacosVlcMutexCondResource(mutex = mutex.ptr, cond = cond.ptr)
}

internal actual class NativeVlcMutexCond {
    private val resource = allocateMacosVlcMutexCondResource()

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
        val deadline = TimeSource.Monotonic.markNow()
        val remainingMs = (clampedMs - deadline.elapsedNow().inWholeMilliseconds).coerceAtLeast(0L)
        val ts = alloc<timespec>()
        ts.tv_sec = (remainingMs / 1_000L).convert()
        ts.tv_nsec = ((remainingMs % 1_000L) * 1_000_000L).convert()
        pthread_cond_timedwait_relative_np(resource.cond, resource.mutex, ts.ptr) != ETIMEDOUT
    }

    actual fun broadcast() {
        pthread_cond_broadcast(resource.cond)
    }
}
