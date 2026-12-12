@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.notifications

import kotlin.concurrent.atomics.AtomicInt
import kotlin.native.concurrent.ThreadLocal

private val linuxTokenAllocLock = AtomicInt(0)
private var nextLinuxToken: Int = 1

@ThreadLocal
private var currentLinuxToken: Int = 0

private fun currentLinuxThreadToken(): Int {
    val existing = currentLinuxToken
    if (existing != 0) return existing
    while (!linuxTokenAllocLock.compareAndSet(0, 1)) {
        // Spin briefly for unique thread token allocation.
    }
    val allocated = try {
        val tok = nextLinuxToken
        nextLinuxToken = if (tok == Int.MAX_VALUE) 1 else tok + 1
        tok
    } finally {
        linuxTokenAllocLock.store(0)
    }
    currentLinuxToken = allocated
    return allocated
}

internal actual class NotificationsLock actual constructor() {
    private val ownerToken = AtomicInt(0)
    private var recursionDepth: Int = 0

    actual fun lock() {
        val me = currentLinuxThreadToken()
        if (ownerToken.load() == me) {
            recursionDepth++
            return
        }
        while (!ownerToken.compareAndSet(0, me)) {
            // Brief spin while peer thread completes notification dispatch.
        }
        recursionDepth = 1
    }

    actual fun unlock() {
        val me = currentLinuxThreadToken()
        if (ownerToken.load() != me) return
        recursionDepth--
        if (recursionDepth <= 0) {
            recursionDepth = 0
            ownerToken.store(0)
        }
    }
}
