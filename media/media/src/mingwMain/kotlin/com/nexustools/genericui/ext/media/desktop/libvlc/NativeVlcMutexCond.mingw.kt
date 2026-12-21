@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.media.desktop.libvlc

import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.free
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import platform.posix.ETIMEDOUT
import platform.posix.gettimeofday
import platform.posix.pthread_cond_broadcast
import platform.posix.pthread_cond_destroy
import platform.posix.pthread_cond_init
import platform.posix.pthread_cond_tVar
import platform.posix.pthread_cond_timedwait
import platform.posix.pthread_cond_wait
import platform.posix.pthread_mutex_destroy
import platform.posix.pthread_mutex_init
import platform.posix.pthread_mutex_lock
import platform.posix.pthread_mutex_tVar
import platform.posix.pthread_mutex_unlock
import platform.posix.timespec
import platform.posix.timeval
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.createCleaner

private class MingwVlcMutexCondResource(
    val mutexVar: pthread_mutex_tVar,
    val condVar: pthread_cond_tVar
)

private fun allocateMingwVlcMutexCondResource(): MingwVlcMutexCondResource {
    val mutexVar = nativeHeap.alloc<pthread_mutex_tVar>()
    val mutexRc = pthread_mutex_init(mutexVar.ptr, null)
    if (mutexRc != 0) {
        nativeHeap.free(mutexVar)
        throw IllegalStateException("pthread_mutex_init failed: $mutexRc")
    }
    val condVar = nativeHeap.alloc<pthread_cond_tVar>()
    val condRc = pthread_cond_init(condVar.ptr, null)
    if (condRc != 0) {
        pthread_mutex_destroy(mutexVar.ptr)
        nativeHeap.free(condVar)
        nativeHeap.free(mutexVar)
        throw IllegalStateException("pthread_cond_init failed: $condRc")
    }
    return MingwVlcMutexCondResource(mutexVar = mutexVar, condVar = condVar)
}

internal actual class NativeVlcMutexCond {
    private val resource = allocateMingwVlcMutexCondResource()

    @OptIn(ExperimentalNativeApi::class)
    @Suppress("unused")
    private val cleaner = createCleaner(resource) { r ->
        pthread_cond_destroy(r.condVar.ptr)
        pthread_mutex_destroy(r.mutexVar.ptr)
        nativeHeap.free(r.condVar)
        nativeHeap.free(r.mutexVar)
    }

    actual fun lock() {
        pthread_mutex_lock(resource.mutexVar.ptr)
    }

    actual fun unlock() {
        pthread_mutex_unlock(resource.mutexVar.ptr)
    }

    actual fun wait() {
        pthread_cond_wait(resource.condVar.ptr, resource.mutexVar.ptr)
    }

    actual fun waitTimed(timeoutMs: Long): Boolean = memScoped {
        val clampedMs = timeoutMs.coerceAtLeast(0L)
        val tv = alloc<timeval>()
        gettimeofday(tv.ptr, null)
        var sec = tv.tv_sec.toLong() + (clampedMs / 1_000L)
        var nsec = (tv.tv_usec.toLong() * 1_000L) + ((clampedMs % 1_000L) * 1_000_000L)
        if (nsec >= 1_000_000_000L) {
            sec += nsec / 1_000_000_000L
            nsec %= 1_000_000_000L
        }
        val ts = alloc<timespec>()
        ts.tv_sec = sec.convert()
        ts.tv_nsec = nsec.convert()
        pthread_cond_timedwait(resource.condVar.ptr, resource.mutexVar.ptr, ts.ptr) != ETIMEDOUT
    }

    actual fun broadcast() {
        pthread_cond_broadcast(resource.condVar.ptr)
    }
}
