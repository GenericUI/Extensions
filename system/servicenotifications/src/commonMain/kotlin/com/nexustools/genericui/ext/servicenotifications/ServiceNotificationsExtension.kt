package com.nexustools.genericui.ext.servicenotifications

import com.nexustools.genericui.component.system.PreferenceStore
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.ext.notifications.NotificationInteractionEvent
import com.nexustools.genericui.ext.notifications.NotificationInteractionKind
import com.nexustools.genericui.ext.notifications.NotificationsExtension
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerExtension
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerIpcException
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerModuleRegistry
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlin.concurrent.Volatile

/**
 * Public coordinator for `:extensions:system:servicenotifications` background polling notifications.
 *
 * Automatically registers [PollingNotificationServiceWorkerModule] with
 * [ServiceWorkerModuleRegistry] when supported (`Desktop`, `Android`, `Web`), delegates delivery
 * to `:extensions:system:notifications` (`NotificationsExtension.currentProvider()`), and fails
 * fast with [ServiceNotificationsUnsupportedException] on unsupported platforms (`iOS` / `iPadOS`,
 * zero simulation).
 */
object ServiceNotificationsExtension {

    private val lock = KNodePlatformLock()
    private var pollerFactory: (() -> NotificationPoller)? = null
    private var cachedPoller: NotificationPoller? = null
    private var customStateStore: PreferenceStore? = null
    private var defaultStateStore: PreferenceStore? = null

    @Volatile
    private var activeModule: PollingNotificationServiceWorkerModule? = null

    var policy: NotificationPollingPolicy = NotificationPollingPolicy()
        private set

    val isSupported: Boolean
        get() = ServiceWorkerExtension.isSupported && NotificationsExtension.isSupported

    fun install(configuredPolicy: NotificationPollingPolicy = NotificationPollingPolicy()) {
        ServiceNotificationsCodecRegistrar.ensureRegistered()
        lock.withLock {
            policy = configuredPolicy
        }
        if (!isSupported) return
        ensureModuleRegisteredIfPollerPresent()
    }

    fun install(
        poller: NotificationPoller,
        configuredPolicy: NotificationPollingPolicy = NotificationPollingPolicy()
    ) {
        ServiceNotificationsCodecRegistrar.ensureRegistered()
        lock.withLock {
            policy = configuredPolicy
            if (isSupported) {
                pollerFactory = { poller }
                cachedPoller = poller
            }
        }
        if (!isSupported) return
        registerPollingModule()
    }

    fun registerPoller(poller: NotificationPoller) {
        ServiceNotificationsCodecRegistrar.ensureRegistered()
        if (!isSupported) return
        lock.withLock {
            pollerFactory = { poller }
            cachedPoller = poller
        }
        registerPollingModule()
    }

    fun registerPollerFactory(factory: () -> NotificationPoller) {
        ServiceNotificationsCodecRegistrar.ensureRegistered()
        if (!isSupported) return
        lock.withLock {
            pollerFactory = factory
            cachedPoller = null
        }
        registerPollingModule()
    }

    suspend fun requestPollNow(): ServiceNotificationStatus {
        requireSupported()
        ServiceNotificationsCodecRegistrar.ensureRegistered()
        val module = resolveActiveModule()
        if (module != null) {
            return module.pollNow()
        }
        val channel = ensureChannelConnected()
        return channel.request(ServiceNotificationsPollNowRequest())
    }

    suspend fun pause(): ServiceNotificationStatus {
        requireSupported()
        ServiceNotificationsCodecRegistrar.ensureRegistered()
        val module = resolveActiveModule()
        if (module != null) {
            return module.pause()
        }
        val channel = ensureChannelConnected()
        return channel.request(ServiceNotificationsPauseRequest())
    }

    suspend fun resume(pollImmediately: Boolean = false): ServiceNotificationStatus {
        requireSupported()
        ServiceNotificationsCodecRegistrar.ensureRegistered()
        val module = resolveActiveModule()
        if (module != null) {
            return module.resume(pollImmediately = pollImmediately)
        }
        val channel = ensureChannelConnected()
        return channel.request(ServiceNotificationsResumeRequest(pollImmediately = pollImmediately))
    }

    suspend fun dismiss(notificationId: String) {
        requireSupported()
        ServiceNotificationsCodecRegistrar.ensureRegistered()
        val module = resolveActiveModule()
        if (module != null) {
            module.dismiss(notificationId)
            return
        }
        val channel = ensureChannelConnected()
        channel.request<Boolean>(ServiceNotificationsDismissRequest(notificationId))
    }

    suspend fun dismissAll(clearSeenIds: Boolean = false) {
        requireSupported()
        ServiceNotificationsCodecRegistrar.ensureRegistered()
        val module = resolveActiveModule()
        if (module != null) {
            module.dismissAll(clearSeenIds = clearSeenIds)
            return
        }
        val channel = ensureChannelConnected()
        channel.request<ServiceNotificationStatus>(
            ServiceNotificationsDismissAllRequest(clearSeenIds = clearSeenIds)
        )
    }

    suspend fun getStatus(): ServiceNotificationStatus {
        requireSupported()
        ServiceNotificationsCodecRegistrar.ensureRegistered()
        val module = resolveActiveModule()
        if (module != null) {
            return module.statusSnapshot()
        }
        val channel = ensureChannelConnected()
        return channel.request(ServiceNotificationsStatusRequest())
    }

    suspend fun dispatchInteraction(
        kind: NotificationInteractionKind,
        event: NotificationInteractionEvent
    ) {
        requireSupported()
        ServiceNotificationsCodecRegistrar.ensureRegistered()
        val module = resolveActiveModule()
        if (module != null) {
            module.dispatchInteraction(kind, event)
            return
        }
        val channel = ServiceWorkerExtension.channel
        if (channel.isConnected || channel.connect()) {
            channel.send(
                ServiceNotificationsInteractionMessage(
                    kind = kind,
                    notificationId = event.notificationId,
                    actionId = event.actionId,
                    payload = event.payload
                )
            )
            return
        }
        val poller = resolvePoller()
            ?: throw ServiceWorkerIpcException(
                "Cannot dispatch notification interaction '${event.notificationId}': no active worker module or channel connection."
            )
        when (kind) {
            NotificationInteractionKind.CLICKED -> poller.onNotificationClicked(event)
            NotificationInteractionKind.ACTION -> poller.onNotificationAction(event)
            NotificationInteractionKind.DISMISSED -> poller.onNotificationDismissed(event)
        }
    }

    internal fun resolvePoller(): NotificationPoller? {
        if (!isSupported) return null
        val (existing, factory) = lock.withLock {
            cachedPoller to pollerFactory
        }
        if (existing != null) return existing
        if (factory == null) return null
        val created = factory()
        return lock.withLock {
            cachedPoller ?: created.also { cachedPoller = it }
        }
    }

    internal fun stateStore(): PreferenceStore = lock.withLock {
        customStateStore ?: defaultStateStore ?: PreferenceStore(
            appName = ServiceWorkerExtension.options.appName.ifBlank {
                GenericUI.applicationName
            }
        ).also { defaultStateStore = it }
    }

    internal fun attachActiveModule(module: PollingNotificationServiceWorkerModule) {
        activeModule = module
    }

    internal fun detachActiveModule(module: PollingNotificationServiceWorkerModule) {
        if (activeModule === module) {
            activeModule = null
        }
    }

    internal fun installStateStoreForTests(store: PreferenceStore?) {
        lock.withLock {
            customStateStore = store
        }
    }

    fun resetForTesting() {
        val currentMod = activeModule
        currentMod?.clearPersistedStateForTests()
        activeModule = null
        ServiceWorkerModuleRegistry.unregister(PollingNotificationServiceWorkerModule.MODULE_ID)
        ServiceNotificationsCodecRegistrar.unregisterAll()
        lock.withLock {
            pollerFactory = null
            cachedPoller = null
            policy = NotificationPollingPolicy()
            customStateStore?.clear()
            customStateStore = null
            defaultStateStore?.clear()
            defaultStateStore = null
        }
    }

    private fun ensureModuleRegisteredIfPollerPresent() {
        val hasPoller = lock.withLock { pollerFactory != null || cachedPoller != null }
        if (hasPoller) {
            registerPollingModule()
        }
    }

    private fun registerPollingModule() {
        ServiceWorkerModuleRegistry.registerFactory(PollingNotificationServiceWorkerModule.MODULE_ID) {
            PollingNotificationServiceWorkerModule()
        }
    }

    private fun resolveActiveModule(): PollingNotificationServiceWorkerModule? {
        activeModule?.let { return it }
        val workerMod = ServiceWorkerExtension.activeWorker()
            ?.findModule(PollingNotificationServiceWorkerModule.MODULE_ID)
            as? PollingNotificationServiceWorkerModule
        if (workerMod != null) {
            activeModule = workerMod
        }
        return workerMod
    }

    private suspend fun ensureChannelConnected() = ServiceWorkerExtension.channel.also { channel ->
        if (!channel.isConnected && !channel.connect()) {
            throw ServiceWorkerIpcException(
                "Unable to connect ServiceWorkerChannel to PollingNotificationServiceWorkerModule."
            )
        }
    }

    private fun requireSupported() {
        if (!isSupported) {
            val backend = if (!ServiceWorkerExtension.isSupported) {
                ServiceWorkerExtension.currentBackendTarget()?.displayName
                    ?: NotificationsExtension.currentProvider().backendTarget?.displayName
                    ?: GenericUI.activeFactory?.backendTarget?.displayName
                    ?: "Unknown"
            } else {
                NotificationsExtension.currentProvider().backendTarget?.displayName
                    ?: ServiceWorkerExtension.currentBackendTarget()?.displayName
                    ?: GenericUI.activeFactory?.backendTarget?.displayName
                    ?: "Unknown"
            }
            throw ServiceNotificationsUnsupportedException(backend)
        }
    }
}
