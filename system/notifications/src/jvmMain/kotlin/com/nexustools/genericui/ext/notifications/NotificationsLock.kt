package com.nexustools.genericui.ext.notifications

import java.util.concurrent.locks.ReentrantLock

internal actual class NotificationsLock actual constructor() {
    private val delegate = ReentrantLock()

    actual fun lock() {
        delegate.lock()
    }

    actual fun unlock() {
        delegate.unlock()
    }
}
