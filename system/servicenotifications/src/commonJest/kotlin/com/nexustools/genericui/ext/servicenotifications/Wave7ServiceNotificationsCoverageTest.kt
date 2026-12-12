package com.nexustools.genericui.ext.servicenotifications

import com.nexustools.genericui.component.system.PreferenceStore
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.ext.notifications.LocalNotification
import com.nexustools.genericui.ext.notifications.LocalNotificationChannel
import com.nexustools.genericui.ext.notifications.NotificationInteractionEvent
import com.nexustools.genericui.ext.notifications.NotificationInteractionKind
import com.nexustools.genericui.ext.notifications.NotificationProvider
import com.nexustools.genericui.ext.notifications.NotificationsExtension
import com.nexustools.genericui.ext.serviceworker.ServiceWorker
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerExtension
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerIpcException
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerModuleRegistry
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

private class W7NotificationProvider(
    override var isSupported: Boolean = true,
    override val backendTarget: BackendTarget = BackendTarget.Swing
) : NotificationProvider {
    val shown = ArrayList<LocalNotification>()
    val callbacks = linkedMapOf<String, (NotificationInteractionKind, NotificationInteractionEvent) -> Unit>()

    override fun permissionStatus(): PermissionStatus = PermissionStatus.GRANTED
    override suspend fun requestPermission(): PermissionStatus = PermissionStatus.GRANTED
    override fun ensureChannel(channel: LocalNotificationChannel) {}
    override fun showNotification(
        notification: LocalNotification,
        onInteraction: ((NotificationInteractionKind, NotificationInteractionEvent) -> Unit)?
    ) {
        shown.add(notification)
        if (onInteraction != null) {
            callbacks[notification.id] = onInteraction
        }
    }
    override fun dismissNotification(notificationId: String) {
        callbacks.remove(notificationId)
    }
    override fun dismissAllNotifications() {
        callbacks.clear()
    }
}

private class W7Poller(
    private val block: suspend (NotificationPollContext) -> List<PolledNotification> = { emptyList() }
) : NotificationPoller {
    val clicked = ArrayList<NotificationInteractionEvent>()
    override suspend fun poll(context: NotificationPollContext): List<PolledNotification> = block(context)
    override suspend fun onNotificationClicked(event: NotificationInteractionEvent) {
        clicked.add(event)
    }
}

private class W7RelayIpcServiceWorker : ServiceWorker() {
    var status = ServiceNotificationStatus(
        isSupported = true,
        isRunning = true,
        isPaused = false,
        lastCursor = "cur-ipc",
        pollSequence = 3L,
        lastSuccessfulPollEpochMs = 12345L,
        consecutiveFailures = 0,
        lastError = null,
        seenIdCount = 2,
        activeNotificationCount = 1
    )
    val dismissed = ArrayList<String>()
    val interactions = ArrayList<ServiceNotificationsInteractionMessage>()

    override fun onStart() {
        ServiceNotificationsCodecRegistrar.ensureRegistered()
        onRequest<ServiceNotificationsPollNowRequest> { _, _, reply ->
            status = status.copy(pollSequence = status.pollSequence + 1L)
            reply.send(status)
        }
        onRequest<ServiceNotificationsPauseRequest> { _, _, reply ->
            status = status.copy(isPaused = true)
            reply.send(status)
        }
        onRequest<ServiceNotificationsResumeRequest> { _, req, reply ->
            status = status.copy(
                isPaused = false,
                pollSequence = if (req.pollImmediately) status.pollSequence + 1L else status.pollSequence
            )
            reply.send(status)
        }
        onRequest<ServiceNotificationsDismissRequest> { _, req, reply ->
            dismissed.add(req.notificationId)
            reply.send(true)
        }
        onRequest<ServiceNotificationsDismissAllRequest> { _, req, reply ->
            status = status.copy(
                activeNotificationCount = 0,
                seenIdCount = if (req.clearSeenIds) 0 else status.seenIdCount
            )
            reply.send(status)
        }
        onRequest<ServiceNotificationsStatusRequest> { _, _, reply ->
            reply.send(status)
        }
        onMessage<ServiceNotificationsInteractionMessage> { _, msg ->
            interactions.add(msg)
        }
    }
}

@JestSuite
val wave7ServiceNotificationsCoverageSuite: JestSuiteNode = jestSuite("Wave7ServiceNotificationsCoverageTest") {

    beforeEach {
        ServiceWorkerExtension.resetForTests()
        ServiceNotificationsExtension.resetForTesting()
        NotificationsExtension.resetForTesting()
        ServiceWorkerModuleRegistry.clearForTesting()
    }

    afterEach {
        ServiceWorkerExtension.resetForTests()
        ServiceNotificationsExtension.resetForTesting()
        NotificationsExtension.resetForTesting()
        ServiceWorkerModuleRegistry.clearForTesting()
    }

    it("covers ServiceNotificationsExtension channel IPC routes, lazy poller factory, default stateStore, and unsupported checks", timeoutMs = 15_000L) {
        val provider = W7NotificationProvider(isSupported = true, backendTarget = BackendTarget.Swing)
        NotificationsExtension.installProviderOverrideForTests(provider)
        ServiceWorkerExtension.installLoopbackRuntimeForTests(isSupported = true, backendTarget = BackendTarget.Swing)

        // Default install() and install(poller) + registerPollerFactory + lazy resolvePoller()
        ServiceNotificationsExtension.install()
        var factoryCalls = 0
        ServiceNotificationsExtension.registerPollerFactory {
            factoryCalls++
            W7Poller()
        }
        expect(factoryCalls).toEqual(0)
        expect(ServiceNotificationsExtension.resolvePoller()).toBeNotNull()
        expect(ServiceNotificationsExtension.resolvePoller()).toBeNotNull()
        expect(factoryCalls).toEqual(1)

        // Reset and exercise default stateStore() without custom test override
        ServiceNotificationsExtension.resetForTesting()
        expect(ServiceNotificationsExtension.stateStore()).toBeNotNull()
        ServiceNotificationsExtension.install(W7Poller())
        expect(ServiceWorkerModuleRegistry.registeredModuleIds()).toEqual(listOf(PollingNotificationServiceWorkerModule.MODULE_ID))

        // Reset module registry and attach relay ServiceWorker (no activeModule -> exercises channel IPC paths)
        ServiceNotificationsExtension.resetForTesting()
        ServiceWorkerModuleRegistry.clearForTesting()
        val relayWorker = W7RelayIpcServiceWorker()
        ServiceWorkerExtension.registerWorkerFactory { relayWorker }
        expect(ServiceWorkerExtension.ensureStarted()).toBe(true)

        val pollRes = ServiceNotificationsExtension.requestPollNow()
        expect(pollRes.pollSequence).toEqual(4L)
        expect(pollRes.lastCursor).toEqual("cur-ipc")
        expect(pollRes.lastSuccessfulPollEpochMs).toEqual(12345L)

        val pauseRes = ServiceNotificationsExtension.pause()
        expect(pauseRes.isPaused).toBe(true)

        val resumeRes = ServiceNotificationsExtension.resume()
        expect(resumeRes.isPaused).toBe(false)
        expect(resumeRes.pollSequence).toEqual(4L)

        ServiceNotificationsExtension.dismiss("ipc-n1")
        expect(relayWorker.dismissed).toEqual(listOf("ipc-n1"))

        ServiceNotificationsExtension.dismissAll()
        expect(ServiceNotificationsExtension.getStatus().activeNotificationCount).toEqual(0)

        ServiceNotificationsExtension.dispatchInteraction(
            NotificationInteractionKind.CLICKED,
            NotificationInteractionEvent("ipc-n2", payload = mapOf("k" to "v"))
        )
        withTimeout(2_000L) {
            while (relayWorker.interactions.isEmpty()) delay(10L)
        }
        expect(relayWorker.interactions.single().notificationId).toEqual("ipc-n2")

        // Disconnected channel with no worker -> ensureChannelConnected throws ServiceWorkerIpcException
        ServiceWorkerExtension.resetForTests()
        ServiceNotificationsExtension.resetForTesting()
        ServiceWorkerExtension.installLoopbackRuntimeForTests(isSupported = true, backendTarget = BackendTarget.Swing)
        var ipcError: ServiceWorkerIpcException? = null
        try {
            ServiceNotificationsExtension.getStatus()
        } catch (e: ServiceWorkerIpcException) {
            ipcError = e
        }
        expect(ipcError).toBeNotNull()

        // Unsupported branches: !ServiceWorkerExtension.isSupported and !NotificationsExtension.isSupported
        ServiceWorkerExtension.installLoopbackRuntimeForTests(isSupported = false, backendTarget = BackendTarget.IOS)
        ServiceNotificationsExtension.install()
        ServiceNotificationsExtension.install(W7Poller())
        ServiceNotificationsExtension.registerPollerFactory { W7Poller() }
        expect(ServiceNotificationsExtension.resolvePoller()).toBeNull()

        var unsupSwErr: ServiceNotificationsUnsupportedException? = null
        try {
            ServiceNotificationsExtension.pause()
        } catch (e: ServiceNotificationsUnsupportedException) {
            unsupSwErr = e
        }
        expect(unsupSwErr).toBeNotNull()

        ServiceWorkerExtension.installLoopbackRuntimeForTests(isSupported = true, backendTarget = BackendTarget.Swing)
        provider.isSupported = false
        var unsupNotifErr: ServiceNotificationsUnsupportedException? = null
        try {
            ServiceNotificationsExtension.resume()
        } catch (e: ServiceNotificationsUnsupportedException) {
            unsupNotifErr = e
        }
        expect(unsupNotifErr).toBeNotNull()
    }

    it("covers NotificationPollingPolicy validation, PollingNotificationServiceWorkerModule edge paths, and showNotification callback", timeoutMs = 15_000L) {
        // NotificationPollingPolicy init require() branches
        val invalidBuilders: List<() -> NotificationPollingPolicy> = listOf(
            { NotificationPollingPolicy(intervalMs = 0L) },
            { NotificationPollingPolicy(initialDelayMs = -1L) },
            { NotificationPollingPolicy(minBackoffMs = 0L) },
            { NotificationPollingPolicy(minBackoffMs = 200L, maxBackoffMs = 100L) },
            { NotificationPollingPolicy(maxRetainedIds = 0) },
            { NotificationPollingPolicy(defaultChannelId = " ") },
            { NotificationPollingPolicy(defaultChannelName = "") }
        )
        for (builder in invalidBuilders) {
            var threw = false
            try {
                builder()
            } catch (_: IllegalArgumentException) {
                threw = true
            }
            expect(threw).toBe(true)
        }

        // Pre-seed store with more seenIds than maxRetainedIds to cover loadPersistedState trimming
        val store = PreferenceStore(appName = "W7ServiceNotificationsMod")
        store.clear()
        store.putStringList("w7.ns.seenIds", listOf("old-1", "old-2", "old-3"))
        store.flush()

        val provider = W7NotificationProvider(isSupported = true, backendTarget = BackendTarget.Swing)
        NotificationsExtension.installProviderOverrideForTests(provider)
        ServiceWorkerExtension.installLoopbackRuntimeForTests(isSupported = true, backendTarget = BackendTarget.Swing)
        ServiceNotificationsExtension.installStateStoreForTests(store)

        var mode = "deliver"
        val poller = W7Poller { _ ->
            when (mode) {
                "deliver" -> listOf(PolledNotification(id = "live-1", title = "Live", body = "Body", cursorToken = "c1"))
                "cancel" -> throw CancellationException("test-cancel")
                "unsupported" -> throw ServiceNotificationsUnsupportedException("Swing")
                "nullmsg" -> throw RuntimeException()
                else -> emptyList()
            }
        }

        // Secondary constructor with defaults
        val defaultCtorMod = PollingNotificationServiceWorkerModule(poller)
        expect(defaultCtorMod.moduleId).toEqual(PollingNotificationServiceWorkerModule.MODULE_ID)

        val mod = PollingNotificationServiceWorkerModule(
            pollerProvider = { poller },
            policyProvider = {
                NotificationPollingPolicy(
                    intervalMs = 60_000L,
                    initialDelayMs = 0L,
                    maxRetainedIds = 2,
                    autoStart = true
                )
            },
            providerProvider = { provider },
            stateStoreProvider = { store },
            storageNamespace = "w7.ns"
        )
        ServiceWorkerModuleRegistry.registerFactory(PollingNotificationServiceWorkerModule.MODULE_ID) { mod }
        expect(ServiceWorkerExtension.ensureStarted()).toBe(true)

        val worker = ServiceWorkerExtension.activeWorker()!!
        // onPeriodicWake when not paused triggers pollNow()
        worker.notifyPeriodicWake()
        withTimeout(2_000L) {
            while (provider.shown.isEmpty()) delay(10L)
        }
        expect(provider.shown.single().id).toEqual("live-1")
        // Trigger provider showNotification callback -> dispatches interaction via moduleContext.workerScope
        provider.callbacks["live-1"]?.invoke(
            NotificationInteractionKind.CLICKED,
            NotificationInteractionEvent("live-1")
        )
        withTimeout(2_000L) {
            while (poller.clicked.isEmpty()) delay(10L)
        }
        expect(poller.clicked.single().notificationId).toEqual("live-1")

        // dismissAll with default clearSeenIds = false keeps seenIds
        val afterDismissAll = mod.dismissAll()
        expect(afterDismissAll.activeNotificationCount).toEqual(0)
        expect(afterDismissAll.seenIdCount).toEqual(2)

        // Exception branches inside executePollCycle
        mode = "nullmsg"
        val errStatus = mod.pollNow()
        expect(errStatus.consecutiveFailures).toEqual(1)
        expect(errStatus.lastError?.isNotBlank()).toBe(true)

        mode = "unsupported"
        var threwUnsupported = false
        try {
            mod.pollNow()
        } catch (_: ServiceNotificationsUnsupportedException) {
            threwUnsupported = true
        }
        expect(threwUnsupported).toBe(true)

        mode = "cancel"
        var threwCancel = false
        try {
            mod.pollNow()
        } catch (_: CancellationException) {
            threwCancel = true
        }
        expect(threwCancel).toBe(true)

        // Unsupported ServiceWorkerExtension inside ensureSupportedOrThrow
        ServiceWorkerExtension.installLoopbackRuntimeForTests(isSupported = false, backendTarget = BackendTarget.IOS)
        var swUnsup = false
        try {
            mod.resume()
        } catch (_: ServiceNotificationsUnsupportedException) {
            swUnsup = true
        }
        expect(swUnsup).toBe(true)

        store.clear()
    }
}
