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
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerCodecRegistry
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerExtension
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerIpcException
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerModuleRegistry
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

private class DeepNotificationProvider(
    override var isSupported: Boolean = true,
    override val backendTarget: BackendTarget = BackendTarget.Swing
) : NotificationProvider {
    val channels = ArrayList<LocalNotificationChannel>()
    val shown = ArrayList<LocalNotification>()
    val dismissed = ArrayList<String>()
    var dismissAllCalls = 0

    override fun permissionStatus(): PermissionStatus = PermissionStatus.GRANTED
    override suspend fun requestPermission(): PermissionStatus = PermissionStatus.GRANTED
    override fun ensureChannel(channel: LocalNotificationChannel) {
        channels.add(channel)
    }

    override fun showNotification(
        notification: LocalNotification,
        onInteraction: ((NotificationInteractionKind, NotificationInteractionEvent) -> Unit)?
    ) {
        shown.add(notification)
    }

    override fun dismissNotification(notificationId: String) {
        dismissed.add(notificationId)
    }

    override fun dismissAllNotifications() {
        dismissAllCalls++
    }
}

private class MinimalDefaultPoller(
    private val items: List<PolledNotification> = emptyList()
) : NotificationPoller {
    var pollCount = 0
    override suspend fun poll(context: NotificationPollContext): List<PolledNotification> {
        pollCount++
        return items
    }
}

private class RecordingDeepPoller(
    private val itemsProvider: suspend (NotificationPollContext) -> List<PolledNotification>
) : NotificationPoller {
    val clicked = ArrayList<NotificationInteractionEvent>()
    val actions = ArrayList<NotificationInteractionEvent>()
    val dismissed = ArrayList<NotificationInteractionEvent>()

    override suspend fun poll(context: NotificationPollContext): List<PolledNotification> =
        itemsProvider(context)

    override suspend fun onNotificationClicked(event: NotificationInteractionEvent) {
        clicked.add(event)
    }

    override suspend fun onNotificationAction(event: NotificationInteractionEvent) {
        actions.add(event)
    }

    override suspend fun onNotificationDismissed(event: NotificationInteractionEvent) {
        dismissed.add(event)
    }
}

@JestSuite
val serviceNotificationsDeepCoverageSuite: JestSuiteNode = jestSuite("ServiceNotificationsDeepCoverageTest") {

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

    it("covers ServiceNotificationsExtension direct methods, poller fallbacks, and IPC codecs", timeoutMs = 15_000L) {
        val provider = DeepNotificationProvider(isSupported = true, backendTarget = BackendTarget.Swing)
        val store = PreferenceStore(appName = "ServiceNotificationsDeepExt")
        store.clear()
        try {
            ServiceWorkerExtension.installLoopbackRuntimeForTests(isSupported = true, backendTarget = BackendTarget.Swing)
            NotificationsExtension.installProviderOverrideForTests(provider)
            ServiceNotificationsExtension.installStateStoreForTests(store)

            // registerPoller + install(policy) when poller already present
            val minimalPoller = MinimalDefaultPoller(
                listOf(
                    PolledNotification(
                        id = "custom-ch-1",
                        title = "Custom Channel",
                        body = "Alert",
                        channelId = "custom-alerts",
                        cursorToken = "cur-1",
                        actions = listOf(PolledNotificationAction(id = "view", title = "View", opensApp = true)),
                        payload = mapOf("k" to "v")
                    )
                )
            )
            ServiceNotificationsExtension.registerPoller(minimalPoller)
            ServiceNotificationsExtension.install(NotificationPollingPolicy(intervalMs = 60_000L, autoStart = false))
            expect(ServiceWorkerModuleRegistry.registeredModuleIds()).toEqual(listOf(PollingNotificationServiceWorkerModule.MODULE_ID))

            // When no active module and no channel connected, dispatchInteraction falls back to resolvePoller()
            ServiceNotificationsExtension.dispatchInteraction(
                NotificationInteractionKind.CLICKED,
                NotificationInteractionEvent("orphan-1")
            )
            ServiceNotificationsExtension.dispatchInteraction(
                NotificationInteractionKind.ACTION,
                NotificationInteractionEvent("orphan-1", actionId = "act")
            )
            ServiceNotificationsExtension.dispatchInteraction(
                NotificationInteractionKind.DISMISSED,
                NotificationInteractionEvent("orphan-1")
            )

            // Start worker and invoke direct extension APIs (resume, dismiss, dismissAll, dispatchInteraction)
            expect(ServiceWorkerExtension.ensureStarted()).toBe(true)
            val polled = ServiceNotificationsExtension.requestPollNow()
            expect(polled.seenIdCount).toEqual(1)
            expect(provider.channels.any { it.id == "custom-alerts" && it.name == "custom-alerts" }).toBe(true)

            val resumed = ServiceNotificationsExtension.resume(pollImmediately = true)
            expect(resumed.isPaused).toBe(false)
            expect(resumed.pollSequence).toEqual(2L)

            ServiceNotificationsExtension.dispatchInteraction(
                NotificationInteractionKind.ACTION,
                NotificationInteractionEvent("custom-ch-1", actionId = "view", payload = mapOf("extra" to "1"))
            )
            ServiceNotificationsExtension.dispatchInteraction(
                NotificationInteractionKind.DISMISSED,
                NotificationInteractionEvent("custom-ch-1")
            )

            ServiceNotificationsExtension.dismiss("custom-ch-1")
            expect(provider.dismissed).toEqual(listOf("custom-ch-1"))

            ServiceNotificationsExtension.dismissAll(clearSeenIds = true)
            expect(provider.dismissAllCalls).toEqual(1)
            expect(ServiceNotificationsExtension.getStatus().seenIdCount).toEqual(0)

            // Codec round-trips including null/edge values
            ServiceNotificationsCodecRegistrar.ensureRegistered()
            val pauseEncoded = ServiceWorkerCodecRegistry.encodePayload(ServiceNotificationsPauseRequest(reason = "quiet")).second
            val pauseDecoded = ServiceWorkerCodecRegistry.decodeAs(
                ServiceNotificationsIpcIds.PAUSE,
                pauseEncoded,
                ServiceNotificationsPauseRequest::class
            )
            expect(pauseDecoded.reason).toEqual("quiet")

            val dismissAllEncoded = ServiceWorkerCodecRegistry.encodePayload(ServiceNotificationsDismissAllRequest(clearSeenIds = true)).second
            val dismissAllDecoded = ServiceWorkerCodecRegistry.decodeAs(
                ServiceNotificationsIpcIds.DISMISS_ALL,
                dismissAllEncoded,
                ServiceNotificationsDismissAllRequest::class
            )
            expect(dismissAllDecoded.clearSeenIds).toBe(true)

            val interEncoded = ServiceWorkerCodecRegistry.encodePayload(
                ServiceNotificationsInteractionMessage(
                    kind = NotificationInteractionKind.ACTION,
                    notificationId = "n9",
                    actionId = "go",
                    payload = mapOf("a" to "b")
                )
            ).second
            val interDecoded = ServiceWorkerCodecRegistry.decodeAs(
                ServiceNotificationsIpcIds.INTERACTION,
                interEncoded,
                ServiceNotificationsInteractionMessage::class
            )
            expect(interDecoded.kind).toEqual(NotificationInteractionKind.ACTION)
            expect(interDecoded.actionId).toEqual("go")
            expect(interDecoded.payload["a"]).toEqual("b")

            // Invalid kind fallback in InteractionCodec
            val fallbackInter = ServiceWorkerCodecRegistry.decodeAs(
                ServiceNotificationsIpcIds.INTERACTION,
                BinaryValue.ofObject(mapOf("kind" to BinaryValue.ofString("UNKNOWN"), "notificationId" to BinaryValue.ofString("n0"))),
                ServiceNotificationsInteractionMessage::class
            )
            expect(fallbackInter.kind).toEqual(NotificationInteractionKind.CLICKED)
            expect(fallbackInter.actionId).toBeNull()

            // Unsupported channel/poller error when no poller and no active module
            ServiceNotificationsExtension.resetForTesting()
            ServiceWorkerExtension.installLoopbackRuntimeForTests(isSupported = true, backendTarget = BackendTarget.Swing)
            var ipcErr: ServiceWorkerIpcException? = null
            try {
                ServiceNotificationsExtension.dispatchInteraction(
                    NotificationInteractionKind.CLICKED,
                    NotificationInteractionEvent("missing")
                )
            } catch (e: ServiceWorkerIpcException) {
                ipcErr = e
            }
            expect(ipcErr).toBeNotNull()
        } finally {
            ServiceWorkerExtension.resetForTests()
            ServiceNotificationsExtension.resetForTesting()
            store.clear()
        }
    }

    it("covers PollingNotificationServiceWorkerModule secondary constructor, global interactions, paused wake, and null poller errors", timeoutMs = 15_000L) {
        val provider = DeepNotificationProvider(isSupported = true, backendTarget = BackendTarget.Swing)
        val store = PreferenceStore(appName = "ServiceNotificationsDeepMod")
        store.clear()
        try {
            ServiceWorkerExtension.installLoopbackRuntimeForTests(isSupported = true, backendTarget = BackendTarget.Swing)
            NotificationsExtension.installProviderOverrideForTests(provider)
            ServiceNotificationsExtension.installStateStoreForTests(store)

            val deepPoller = RecordingDeepPoller { ctx ->
                if (ctx.pollSequence == 1L) {
                    listOf(
                        PolledNotification(
                            id = "g-1",
                            title = "Global 1",
                            body = "Body",
                            actions = listOf(PolledNotificationAction("act1", "Act 1", opensApp = true)),
                            payload = mapOf("origin" to "poll")
                        )
                    )
                } else {
                    emptyList()
                }
            }

            // Secondary convenience constructor
            val module = PollingNotificationServiceWorkerModule(
                poller = deepPoller,
                policy = NotificationPollingPolicy(intervalMs = 60_000L, initialDelayMs = 20L, autoStart = false),
                provider = provider,
                stateStore = store,
                storageNamespace = "deep.test.ns"
            )
            ServiceWorkerModuleRegistry.registerFactory(PollingNotificationServiceWorkerModule.MODULE_ID) { module }
            expect(ServiceWorkerExtension.ensureStarted()).toBe(true)

            val worker = ServiceWorkerExtension.activeWorker()!!
            // Paused periodic wake does NOT trigger poll
            worker.notifyPeriodicWake()
            delay(30L)
            expect(module.statusSnapshot().pollSequence).toEqual(0L)

            // Resume & poll manually
            module.resume(pollImmediately = true)
            expect(module.statusSnapshot().pollSequence).toEqual(1L)

            // Global interaction listener forwards interactions for seen/active notifications
            NotificationsExtension.dispatchGlobalInteraction(
                NotificationInteractionKind.CLICKED,
                NotificationInteractionEvent("untracked-id")
            )
            NotificationsExtension.dispatchGlobalInteraction(
                NotificationInteractionKind.CLICKED,
                NotificationInteractionEvent("g-1")
            )
            NotificationsExtension.dispatchGlobalInteraction(
                NotificationInteractionKind.ACTION,
                NotificationInteractionEvent("g-1", actionId = "act1", payload = mapOf("btn" to "1"))
            )
            withTimeout(3_000L) {
                while (deepPoller.clicked.isEmpty() || deepPoller.actions.isEmpty()) {
                    delay(10L)
                }
            }
            expect(deepPoller.clicked.single().payload["origin"]).toEqual("poll")
            expect(deepPoller.actions.single().payload["btn"]).toEqual("1")

            // Manual poll with null poller throws IllegalStateException
            val nullPollerMod = PollingNotificationServiceWorkerModule(
                pollerProvider = { null },
                policyProvider = { NotificationPollingPolicy(autoStart = false) },
                providerProvider = { provider },
                stateStoreProvider = { store }
            )
            var nullPollerErr: IllegalStateException? = null
            try {
                nullPollerMod.pollNow()
            } catch (e: IllegalStateException) {
                nullPollerErr = e
            }
            expect(nullPollerErr).toBeNotNull()

            // Unsupported provider inside module throws ServiceNotificationsUnsupportedException
            provider.isSupported = false
            var unsupErr: ServiceNotificationsUnsupportedException? = null
            try {
                module.pause()
            } catch (e: ServiceNotificationsUnsupportedException) {
                unsupErr = e
            }
            expect(unsupErr).toBeNotNull()
        } finally {
            ServiceWorkerExtension.resetForTests()
            ServiceNotificationsExtension.resetForTesting()
            store.clear()
        }
    }
}
