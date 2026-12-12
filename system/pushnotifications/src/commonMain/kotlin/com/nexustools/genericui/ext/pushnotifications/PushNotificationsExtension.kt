package com.nexustools.genericui.ext.pushnotifications

import com.nexustools.genericui.core.Disposable
import com.nexustools.knode.runtime.KNodePlatformLock

/**
 * Central extension registry and event dispatcher for `:extensions:system:pushnotifications`.
 *
 * Platform entry points install their native [PushNotificationsProvider] via [install] and
 * forward incoming remote messages, token refreshes, and notification action events to both
 * active foreground listeners and the registered [PushBackgroundHandler].
 */
object PushNotificationsExtension {

    private class ListenerDisposable(
        private val onDisposeAction: () -> Unit
    ) : Disposable {
        override var isDisposed: Boolean = false
            private set

        override fun dispose() {
            if (isDisposed) return
            isDisposed = true
            onDisposeAction()
        }
    }

    private val lock = KNodePlatformLock()
    private var installedProvider: PushNotificationsProvider = UnsupportedPushNotificationsProvider
    private var backgroundHandlerFactory: (() -> PushBackgroundHandler)? = null
    private var cachedBackgroundHandler: PushBackgroundHandler? = null
    private val tokenRefreshListeners = mutableListOf<(PushRegistration) -> Unit>()
    private val messageListeners = mutableListOf<(PushMessage) -> Unit>()
    private val actionListeners = mutableListOf<(PushActionEvent) -> Unit>()

    fun install(provider: PushNotificationsProvider) {
        lock.withLock {
            installedProvider = provider
        }
    }

    fun currentProvider(): PushNotificationsProvider = lock.withLock { installedProvider }

    fun registerBackgroundHandlerFactory(factory: () -> PushBackgroundHandler) {
        lock.withLock {
            backgroundHandlerFactory = factory
            cachedBackgroundHandler = null
        }
    }

    fun resolveBackgroundHandler(): PushBackgroundHandler? {
        val (existing, factory) = lock.withLock {
            cachedBackgroundHandler to backgroundHandlerFactory
        }
        if (existing != null) return existing
        if (factory == null) return null
        val created = factory()
        return lock.withLock {
            cachedBackgroundHandler ?: created.also { cachedBackgroundHandler = it }
        }
    }

    fun addTokenRefreshListener(listener: (PushRegistration) -> Unit): Disposable {
        lock.withLock {
            if (listener !in tokenRefreshListeners) {
                tokenRefreshListeners.add(listener)
            }
        }
        return ListenerDisposable { removeTokenRefreshListener(listener) }
    }

    fun removeTokenRefreshListener(listener: (PushRegistration) -> Unit) {
        lock.withLock {
            tokenRefreshListeners.remove(listener)
        }
    }

    fun addMessageListener(listener: (PushMessage) -> Unit): Disposable {
        lock.withLock {
            if (listener !in messageListeners) {
                messageListeners.add(listener)
            }
        }
        return ListenerDisposable { removeMessageListener(listener) }
    }

    fun removeMessageListener(listener: (PushMessage) -> Unit) {
        lock.withLock {
            messageListeners.remove(listener)
        }
    }

    fun addActionListener(listener: (PushActionEvent) -> Unit): Disposable {
        lock.withLock {
            if (listener !in actionListeners) {
                actionListeners.add(listener)
            }
        }
        return ListenerDisposable { removeActionListener(listener) }
    }

    fun removeActionListener(listener: (PushActionEvent) -> Unit) {
        lock.withLock {
            actionListeners.remove(listener)
        }
    }

    fun dispatchTokenRefresh(registration: PushRegistration) {
        val snapshot = lock.withLock { tokenRefreshListeners.toList() }
        resolveBackgroundHandler()?.onTokenRefreshed(registration)
        for (listener in snapshot) {
            listener(registration)
        }
    }

    fun dispatchMessage(message: PushMessage) {
        val snapshot = lock.withLock { messageListeners.toList() }
        resolveBackgroundHandler()?.onPushReceived(message)
        for (listener in snapshot) {
            listener(message)
        }
    }

    fun dispatchAction(event: PushActionEvent) {
        val snapshot = lock.withLock { actionListeners.toList() }
        resolveBackgroundHandler()?.onNotificationAction(event)
        for (listener in snapshot) {
            listener(event)
        }
    }

    fun resetForTesting() {
        lock.withLock {
            installedProvider = UnsupportedPushNotificationsProvider
            backgroundHandlerFactory = null
            cachedBackgroundHandler = null
            tokenRefreshListeners.clear()
            messageListeners.clear()
            actionListeners.clear()
        }
    }
}
