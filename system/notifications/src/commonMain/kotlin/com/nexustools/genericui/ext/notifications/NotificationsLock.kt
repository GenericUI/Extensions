package com.nexustools.genericui.ext.notifications

internal expect class NotificationsLock() {
    fun lock()
    fun unlock()
}

internal inline fun <T> NotificationsLock.withLock(block: () -> T): T {
    lock()
    try {
        return block()
    } finally {
        unlock()
    }
}
