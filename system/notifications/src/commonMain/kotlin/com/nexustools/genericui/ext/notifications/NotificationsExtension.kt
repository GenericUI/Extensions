package com.nexustools.genericui.ext.notifications

import com.nexustools.genericui.core.Disposable

/**
 * Extension coordinator for `:extensions:system:notifications` managing configuration, active
 * [NotificationProvider] resolution, test provider overrides, and global interaction listeners.
 */
object NotificationsExtension {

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

    private val lock = NotificationsLock()
    private var providerOverride: NotificationProvider? = null
    private var defaultProvider: NotificationProvider? = null
    private val interactionListeners = mutableListOf<(NotificationInteractionKind, NotificationInteractionEvent) -> Unit>()

    var options: NotificationOptions = NotificationOptions()
        private set

    val isSupported: Boolean
        get() = currentProvider().isSupported

    fun install(configuredOptions: NotificationOptions = NotificationOptions()) {
        lock.withLock {
            options = configuredOptions
        }
        val provider = currentProvider()
        if (provider.isSupported) {
            provider.ensureChannel(
                LocalNotificationChannel(
                    id = configuredOptions.defaultChannelId,
                    name = configuredOptions.defaultChannelName
                )
            )
        }
    }

    fun currentProvider(): NotificationProvider = lock.withLock {
        providerOverride ?: defaultProvider ?: NotificationProviderFactory.createProvider().also {
            defaultProvider = it
        }
    }

    fun installProviderOverrideForTests(override: NotificationProvider?) {
        lock.withLock {
            providerOverride = override
        }
    }

    fun addInteractionListener(
        listener: (NotificationInteractionKind, NotificationInteractionEvent) -> Unit
    ): Disposable {
        lock.withLock {
            if (listener !in interactionListeners) {
                interactionListeners.add(listener)
            }
        }
        return ListenerDisposable { removeInteractionListener(listener) }
    }

    fun removeInteractionListener(
        listener: (NotificationInteractionKind, NotificationInteractionEvent) -> Unit
    ) {
        lock.withLock {
            interactionListeners.remove(listener)
        }
    }

    fun dispatchGlobalInteraction(
        kind: NotificationInteractionKind,
        event: NotificationInteractionEvent
    ) {
        val snapshot = lock.withLock { interactionListeners.toList() }
        for (listener in snapshot) {
            listener(kind, event)
        }
    }

    fun resetForTesting() {
        lock.withLock {
            providerOverride = null
            defaultProvider = null
            options = NotificationOptions()
            interactionListeners.clear()
        }
    }
}
