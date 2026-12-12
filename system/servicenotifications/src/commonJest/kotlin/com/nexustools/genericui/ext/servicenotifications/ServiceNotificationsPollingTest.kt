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
import com.nexustools.genericui.ext.serviceworker.DefaultCompositeServiceWorker
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerExtension
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerModuleRegistry
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

private class RecordingNotificationProvider(
    override val isSupported: Boolean = true,
    override val backendTarget: BackendTarget = BackendTarget.Swing,
    private val permission: PermissionStatus = PermissionStatus.GRANTED
) : NotificationProvider {
    private val lock = KNodePlatformLock()
    val ensuredChannels = mutableListOf<LocalNotificationChannel>()
    val shownNotifications = mutableListOf<LocalNotification>()
    val dismissedIds = mutableListOf<String>()
    var dismissAllCount: Int = 0
    private val interactionCallbacks =
        linkedMapOf<String, (NotificationInteractionKind, NotificationInteractionEvent) -> Unit>()

    override fun permissionStatus(): PermissionStatus = permission

    override suspend fun requestPermission(): PermissionStatus = permission

    override fun ensureChannel(channel: LocalNotificationChannel) {
        if (!isSupported) {
            throw ServiceNotificationsUnsupportedException(backendTarget.displayName)
        }
        lock.withLock {
            ensuredChannels.add(channel)
        }
    }

    override fun showNotification(
        notification: LocalNotification,
        onInteraction: ((NotificationInteractionKind, NotificationInteractionEvent) -> Unit)?
    ) {
        if (!isSupported) {
            throw ServiceNotificationsUnsupportedException(backendTarget.displayName)
        }
        lock.withLock {
            shownNotifications.add(notification)
            if (onInteraction != null) {
                interactionCallbacks[notification.id] = onInteraction
            } else {
                interactionCallbacks.remove(notification.id)
            }
        }
    }

    override fun dismissNotification(notificationId: String) {
        if (!isSupported) {
            throw ServiceNotificationsUnsupportedException(backendTarget.displayName)
        }
        lock.withLock {
            dismissedIds.add(notificationId)
            interactionCallbacks.remove(notificationId)
        }
    }

    override fun dismissAllNotifications() {
        if (!isSupported) {
            throw ServiceNotificationsUnsupportedException(backendTarget.displayName)
        }
        lock.withLock {
            dismissAllCount++
            interactionCallbacks.clear()
        }
    }

    fun triggerInteraction(
        notificationId: String,
        kind: NotificationInteractionKind,
        actionId: String? = null
    ) {
        val (cb, notif) = lock.withLock {
            interactionCallbacks[notificationId] to shownNotifications.lastOrNull { it.id == notificationId }
        }
        cb?.invoke(
            kind,
            NotificationInteractionEvent(
                notificationId = notificationId,
                actionId = actionId,
                payload = notif?.payload ?: emptyMap()
            )
        )
    }

    fun snapshotChannels(): List<LocalNotificationChannel> = lock.withLock { ensuredChannels.toList() }
    fun snapshotShown(): List<LocalNotification> = lock.withLock { shownNotifications.toList() }
    fun snapshotDismissed(): List<String> = lock.withLock { dismissedIds.toList() }
}

private class ScriptedPoller(
    private val handler: suspend (NotificationPollContext) -> List<PolledNotification>
) : NotificationPoller {
    private val lock = KNodePlatformLock()
    val contexts = mutableListOf<NotificationPollContext>()
    val clickedEvents = mutableListOf<NotificationInteractionEvent>()
    val actionEvents = mutableListOf<NotificationInteractionEvent>()
    val dismissedEvents = mutableListOf<NotificationInteractionEvent>()

    override suspend fun poll(context: NotificationPollContext): List<PolledNotification> {
        lock.withLock {
            contexts.add(context)
        }
        return handler(context)
    }

    override suspend fun onNotificationClicked(event: NotificationInteractionEvent) {
        lock.withLock { clickedEvents.add(event) }
    }

    override suspend fun onNotificationAction(event: NotificationInteractionEvent) {
        lock.withLock { actionEvents.add(event) }
    }

    override suspend fun onNotificationDismissed(event: NotificationInteractionEvent) {
        lock.withLock { dismissedEvents.add(event) }
    }

    fun snapshotContexts(): List<NotificationPollContext> = lock.withLock { contexts.toList() }
    fun snapshotClicked(): List<NotificationInteractionEvent> = lock.withLock { clickedEvents.toList() }
    fun snapshotActions(): List<NotificationInteractionEvent> = lock.withLock { actionEvents.toList() }
    fun snapshotDismissed(): List<NotificationInteractionEvent> = lock.withLock { dismissedEvents.toList() }
}

@JestSuite
val serviceNotificationsPollingSuite: JestSuiteNode = jestSuite("ServiceNotificationsPollingTest") {

    beforeEach {
        ServiceNotificationsExtension.resetForTesting()
        NotificationsExtension.resetForTesting()
        ServiceWorkerExtension.resetForTests()
        ServiceWorkerModuleRegistry.clearForTesting()
    }

    afterEach {
        ServiceNotificationsExtension.resetForTesting()
        NotificationsExtension.resetForTesting()
        ServiceWorkerExtension.resetForTests()
        ServiceWorkerModuleRegistry.clearForTesting()
    }

    it("delivers polled notifications through NotificationProvider, deduplicates seen IDs, and persists cursor across restarts") {
        val provider = RecordingNotificationProvider(isSupported = true, backendTarget = BackendTarget.Gtk)
        val store = PreferenceStore(appName = "ServiceNotificationsTestDedupCursor")
        store.clear()

        ServiceWorkerExtension.installLoopbackRuntimeForTests(isSupported = true, backendTarget = BackendTarget.Gtk)
        NotificationsExtension.installProviderOverrideForTests(provider)
        ServiceNotificationsExtension.installStateStoreForTests(store)

        var batchIndex = 0
        val poller = ScriptedPoller { _ ->
            batchIndex++
            when (batchIndex) {
                1 -> listOf(
                    PolledNotification(
                        id = "n-1",
                        title = "First",
                        body = "Hello 1",
                        cursorToken = "cursor-1",
                        payload = mapOf("item" to "1")
                    ),
                    PolledNotification(
                        id = "n-2",
                        title = "Second",
                        body = "Hello 2",
                        cursorToken = "cursor-2",
                        actions = listOf(PolledNotificationAction(id = "open", title = "Open", opensApp = true)),
                        payload = mapOf("item" to "2")
                    )
                )
                2 -> listOf(
                    // Duplicate n-2 must be suppressed; n-3 is new; cursor advances to cursor-3.
                    PolledNotification(
                        id = "n-2",
                        title = "Second Duplicate",
                        body = "Duplicate body",
                        cursorToken = "cursor-2"
                    ),
                    PolledNotification(
                        id = "n-3",
                        title = "Third",
                        body = "Hello 3",
                        cursorToken = "cursor-3"
                    )
                )
                else -> emptyList()
            }
        }

        val policy = NotificationPollingPolicy(
            intervalMs = 60_000L,
            autoStart = false,
            defaultChannelId = "updates",
            defaultChannelName = "Updates"
        )
        ServiceNotificationsExtension.install(poller, policy)

        expect(ServiceNotificationsExtension.isSupported).toBe(true)
        expect(ServiceWorkerModuleRegistry.registeredModuleIds()).toEqual(
            listOf(PollingNotificationServiceWorkerModule.MODULE_ID)
        )
        expect(ServiceWorkerExtension.ensureStarted()).toBe(true)
        expect(ServiceWorkerExtension.activeWorker() is DefaultCompositeServiceWorker).toBe(true)

        val status1 = ServiceNotificationsExtension.requestPollNow()
        expect(status1.lastCursor).toEqual("cursor-2")
        expect(status1.pollSequence).toEqual(1L)
        expect(status1.seenIdCount).toEqual(2)
        expect(status1.activeNotificationCount).toEqual(2)

        val shown1 = provider.snapshotShown()
        expect(shown1.map { it.id }).toEqual(listOf("n-1", "n-2"))
        expect(shown1[1].actions.single().id).toEqual("open")
        expect(shown1[1].actions.single().opensApp).toBe(true)
        expect(provider.snapshotChannels().any { it.id == "updates" && it.name == "Updates" }).toBe(true)

        val status2 = ServiceNotificationsExtension.requestPollNow()
        expect(status2.lastCursor).toEqual("cursor-3")
        expect(status2.pollSequence).toEqual(2L)
        expect(status2.seenIdCount).toEqual(3)
        expect(provider.snapshotShown().map { it.id }).toEqual(listOf("n-1", "n-2", "n-3"))

        val contexts = poller.snapshotContexts()
        expect(contexts[0].lastCursor).toBeNull()
        expect(contexts[0].isManualTrigger).toBe(true)
        expect(contexts[0].hasSeenId("n-1")).toBe(false)
        expect(contexts[1].lastCursor).toEqual("cursor-2")
        expect(contexts[1].hasSeenId("n-1")).toBe(true)
        expect(contexts[1].hasSeenId("n-2")).toBe(true)

        // Empty poll preserves cursor-3
        val status3 = ServiceNotificationsExtension.requestPollNow()
        expect(status3.lastCursor).toEqual("cursor-3")
        expect(provider.snapshotShown().size).toEqual(3)

        // Restart worker while keeping persisted PreferenceStore: cursor-3 and seen IDs survive.
        val worker = ServiceWorkerExtension.activeWorker()
            ?: throw AssertionError("Expected active DefaultCompositeServiceWorker")
        ServiceWorkerExtension.resetForTests()
        ServiceWorkerExtension.installLoopbackRuntimeForTests(isSupported = true, backendTarget = BackendTarget.Gtk)
        NotificationsExtension.installProviderOverrideForTests(provider)
        ServiceNotificationsExtension.installStateStoreForTests(store)
        ServiceNotificationsExtension.install(
            ScriptedPoller { _ ->
                listOf(
                    PolledNotification(
                        id = "n-3",
                        title = "Dup after restart",
                        body = "ignored",
                        cursorToken = "cursor-3"
                    ),
                    PolledNotification(
                        id = "n-4",
                        title = "Fourth",
                        body = "after restart",
                        cursorToken = "cursor-4"
                    )
                )
            },
            policy
        )
        expect(ServiceWorkerExtension.ensureStarted()).toBe(true)
        val statusAfterRestart = ServiceNotificationsExtension.requestPollNow()
        expect(statusAfterRestart.lastCursor).toEqual("cursor-4")
        expect(provider.snapshotShown().map { it.id }).toEqual(listOf("n-1", "n-2", "n-3", "n-4"))
        expect(worker.isRunning).toBe(false)
        store.clear()
    }

    it("enforces bounded seen ID retention and exponential backoff with recovery on success") {
        val policy = NotificationPollingPolicy(
            intervalMs = 25L,
            initialDelayMs = 0L,
            minBackoffMs = 40L,
            maxBackoffMs = 150L,
            maxRetainedIds = 2,
            autoStart = true
        )
        expect(PollingNotificationServiceWorkerModule.computeBackoffDelayMs(0, policy)).toEqual(25L)
        expect(PollingNotificationServiceWorkerModule.computeBackoffDelayMs(1, policy)).toEqual(40L)
        expect(PollingNotificationServiceWorkerModule.computeBackoffDelayMs(2, policy)).toEqual(80L)
        expect(PollingNotificationServiceWorkerModule.computeBackoffDelayMs(3, policy)).toEqual(150L)
        expect(PollingNotificationServiceWorkerModule.computeBackoffDelayMs(10, policy)).toEqual(150L)

        val provider = RecordingNotificationProvider(isSupported = true, backendTarget = BackendTarget.Windows)
        val store = PreferenceStore(appName = "ServiceNotificationsTestBackoff")
        store.clear()
        ServiceWorkerExtension.installLoopbackRuntimeForTests(isSupported = true, backendTarget = BackendTarget.Windows)
        NotificationsExtension.installProviderOverrideForTests(provider)
        ServiceNotificationsExtension.installStateStoreForTests(store)

        val recoveredDeferred = CompletableDeferred<Unit>()
        var attempts = 0
        val poller = ScriptedPoller {
            attempts++
            when (attempts) {
                1, 2 -> throw IllegalStateException("Transient backend outage #$attempts")
                else -> {
                    if (!recoveredDeferred.isCompleted) {
                        recoveredDeferred.complete(Unit)
                    }
                    listOf(
                        PolledNotification(id = "r-1", title = "R1", body = "1"),
                        PolledNotification(id = "r-2", title = "R2", body = "2"),
                        PolledNotification(id = "r-3", title = "R3", body = "3", cursorToken = "cur-r3")
                    )
                }
            }
        }

        ServiceNotificationsExtension.install(poller, policy)
        expect(ServiceWorkerExtension.ensureStarted()).toBe(true)

        withTimeout(5_000) {
            recoveredDeferred.await()
            while (ServiceNotificationsExtension.getStatus().lastCursor != "cur-r3") {
                delay(10L)
            }
        }

        val status = ServiceNotificationsExtension.getStatus()
        expect(status.consecutiveFailures).toEqual(0)
        expect(status.lastError).toBeNull()
        expect(status.lastCursor).toEqual("cur-r3")
        expect(status.seenIdCount).toEqual(2) // maxRetainedIds = 2 evicted r-1, keeping r-2 & r-3

        val paused = ServiceNotificationsExtension.pause()
        expect(paused.isPaused).toBe(true)
        store.clear()
    }

    it("supports pause, resume, dismiss, dismissAll, periodicWake, and ServiceWorkerChannel IPC routing") {
        val provider = RecordingNotificationProvider(isSupported = true, backendTarget = BackendTarget.Swing)
        val store = PreferenceStore(appName = "ServiceNotificationsTestIpc")
        store.clear()
        ServiceWorkerExtension.installLoopbackRuntimeForTests(isSupported = true, backendTarget = BackendTarget.Swing)
        NotificationsExtension.installProviderOverrideForTests(provider)
        ServiceNotificationsExtension.installStateStoreForTests(store)

        var counter = 0
        val poller = ScriptedPoller {
            counter++
            listOf(
                PolledNotification(
                    id = "ipc-$counter",
                    title = "Alert $counter",
                    body = "Body $counter",
                    cursorToken = "c-$counter",
                    actions = listOf(PolledNotificationAction(id = "ack", title = "Acknowledge", opensApp = true)),
                    payload = mapOf("seq" to counter.toString())
                )
            )
        }

        ServiceNotificationsExtension.install(
            poller,
            NotificationPollingPolicy(intervalMs = 60_000L, autoStart = false)
        )
        expect(ServiceWorkerExtension.ensureStarted()).toBe(true)
        expect(ServiceWorkerExtension.channel.connect()).toBe(true)

        // Exercise real ServiceWorkerChannel IPC endpoints (servicenotifications.*)
        val ipcStatus0 = ServiceWorkerExtension.channel.request<ServiceNotificationStatus>(
            ServiceNotificationsStatusRequest(),
            timeoutMs = 5_000
        )
        expect(ipcStatus0.isRunning).toBe(true)
        expect(ipcStatus0.isPaused).toBe(true)
        expect(ipcStatus0.pollSequence).toEqual(0L)

        val ipcPoll1 = ServiceWorkerExtension.channel.request<ServiceNotificationStatus>(
            ServiceNotificationsPollNowRequest(),
            timeoutMs = 5_000
        )
        expect(ipcPoll1.pollSequence).toEqual(1L)
        expect(ipcPoll1.lastCursor).toEqual("c-1")
        expect(ipcPoll1.activeNotificationCount).toEqual(1)

        val ipcResumed = ServiceWorkerExtension.channel.request<ServiceNotificationStatus>(
            ServiceNotificationsResumeRequest(pollImmediately = true),
            timeoutMs = 5_000
        )
        expect(ipcResumed.isPaused).toBe(false)
        expect(ipcResumed.pollSequence).toEqual(2L)
        expect(ipcResumed.lastCursor).toEqual("c-2")

        // Periodic wake triggers another poll while unpaused
        val worker = ServiceWorkerExtension.activeWorker()
            ?: throw AssertionError("Expected active DefaultCompositeServiceWorker")
        worker.notifyPeriodicWake()
        withTimeout(5_000) {
            while (ServiceNotificationsExtension.getStatus().pollSequence < 3L) {
                delay(10L)
            }
        }
        expect(ServiceNotificationsExtension.getStatus().lastCursor).toEqual("c-3")

        val ipcPaused = ServiceWorkerExtension.channel.request<ServiceNotificationStatus>(
            ServiceNotificationsPauseRequest(),
            timeoutMs = 5_000
        )
        expect(ipcPaused.isPaused).toBe(true)

        // Dismiss single notification via IPC
        val dismissedOk = ServiceWorkerExtension.channel.request<Boolean>(
            ServiceNotificationsDismissRequest("ipc-1"),
            timeoutMs = 5_000
        )
        expect(dismissedOk).toBe(true)
        expect(provider.snapshotDismissed()).toEqual(listOf("ipc-1"))
        expect(ServiceNotificationsExtension.getStatus().activeNotificationCount).toEqual(2)

        // Route interaction events via NotificationProvider callbacks AND via ServiceWorkerChannel IPC
        provider.triggerInteraction("ipc-2", NotificationInteractionKind.CLICKED)
        provider.triggerInteraction("ipc-2", NotificationInteractionKind.ACTION, actionId = "ack")
        ServiceWorkerExtension.channel.send(
            ServiceNotificationsInteractionMessage(
                kind = NotificationInteractionKind.DISMISSED,
                notificationId = "ipc-3"
            )
        )

        withTimeout(5_000) {
            while (poller.snapshotClicked().isEmpty() ||
                poller.snapshotActions().isEmpty() ||
                poller.snapshotDismissed().isEmpty()
            ) {
                delay(10L)
            }
        }
        expect(poller.snapshotClicked().single().notificationId).toEqual("ipc-2")
        expect(poller.snapshotClicked().single().payload["seq"]).toEqual("2")
        expect(poller.snapshotActions().single().actionId).toEqual("ack")
        expect(poller.snapshotDismissed().single().notificationId).toEqual("ipc-3")
        expect(poller.snapshotDismissed().single().payload["seq"]).toEqual("3")

        val afterDismissAll = ServiceWorkerExtension.channel.request<ServiceNotificationStatus>(
            ServiceNotificationsDismissAllRequest(clearSeenIds = false),
            timeoutMs = 5_000
        )
        expect(afterDismissAll.activeNotificationCount).toEqual(0)
        expect(provider.dismissAllCount).toEqual(1)
        store.clear()
    }

    it("is unsupported and fails fast on iOS even when NotificationProvider.isSupported is true") {
        ServiceWorkerExtension.installLoopbackRuntimeForTests(isSupported = false, backendTarget = BackendTarget.IOS)
        val iosLocalProvider = RecordingNotificationProvider(isSupported = true, backendTarget = BackendTarget.IOS)
        NotificationsExtension.installProviderOverrideForTests(iosLocalProvider)

        var pollerFactoryInvoked = false
        ServiceNotificationsExtension.install(NotificationPollingPolicy())
        ServiceNotificationsExtension.registerPollerFactory {
            pollerFactoryInvoked = true
            ScriptedPoller { emptyList() }
        }

        expect(NotificationsExtension.isSupported).toBe(true)
        expect(ServiceWorkerExtension.isSupported).toBe(false)
        expect(ServiceNotificationsExtension.isSupported).toBe(false)
        expect(pollerFactoryInvoked).toBe(false)
        expect(ServiceWorkerModuleRegistry.registeredModuleIds()).toEqual(emptyList<String>())

        val operations: List<suspend () -> Unit> = listOf(
            { ServiceNotificationsExtension.requestPollNow() },
            { ServiceNotificationsExtension.pause() },
            { ServiceNotificationsExtension.resume() },
            { ServiceNotificationsExtension.dismiss("any") },
            { ServiceNotificationsExtension.dismissAll() },
            { ServiceNotificationsExtension.getStatus() },
            {
                ServiceNotificationsExtension.dispatchInteraction(
                    NotificationInteractionKind.CLICKED,
                    NotificationInteractionEvent("any")
                )
            }
        )
        for (op in operations) {
            var caught: Throwable? = null
            try {
                op()
            } catch (t: Throwable) {
                caught = t
            }
            val ex = caught as? ServiceNotificationsUnsupportedException
                ?: throw AssertionError("Expected ServiceNotificationsUnsupportedException, got $caught")
            expect(ex.capability).toEqual("servicenotifications")
            expect(ex.backendName).toEqual(BackendTarget.IOS.displayName)
        }
        expect(pollerFactoryInvoked).toBe(false)
    }

    it("is unsupported when NotificationProvider.isSupported is false even if ServiceWorker is supported") {
        ServiceWorkerExtension.installLoopbackRuntimeForTests(isSupported = true, backendTarget = BackendTarget.Swing)
        val unsupportedProvider = RecordingNotificationProvider(
            isSupported = false,
            backendTarget = BackendTarget.Curses
        )
        NotificationsExtension.installProviderOverrideForTests(unsupportedProvider)

        expect(ServiceNotificationsExtension.isSupported).toBe(false)

        var caught: Throwable? = null
        try {
            ServiceNotificationsExtension.requestPollNow()
        } catch (t: Throwable) {
            caught = t
        }
        val ex = caught as? ServiceNotificationsUnsupportedException
            ?: throw AssertionError("Expected ServiceNotificationsUnsupportedException, got $caught")
        expect(ex.capability).toEqual("servicenotifications")
        expect(ex.backendName).toEqual(BackendTarget.Curses.displayName)
    }
}
