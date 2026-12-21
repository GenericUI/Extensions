package com.nexustools.genericui.ext.media.desktop.libvlc

/**
 * Platform POSIX mutex + condition-variable wrapper handling structural (`pthread_mutex_t` struct on
 * Linux/macOS) vs handle-typed (`pthread_mutex_t` / `LongVar` on MinGW-w64) native definitions.
 */
internal expect class NativeVlcMutexCond() {
    fun lock()
    fun unlock()
    fun wait()
    fun waitTimed(timeoutMs: Long): Boolean
    fun broadcast()
}
