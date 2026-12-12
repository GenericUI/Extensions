package com.nexustools.genericui.ext.notifications

import platform.Foundation.NSRecursiveLock

internal actual class NotificationsLock actual constructor() {
    private val delegate = NSRecursiveLock()

    actual fun lock() {
        delegate.lock()
    }

    actual fun unlock() {
        delegate.unlock()
    }
}
