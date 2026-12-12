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
import com.nexustools.genericui.ext.servicenotifications.res.GeneratedResourceRegistry
import com.nexustools.genericui.ext.servicenotifications.res.R
import com.nexustools.genericui.ext.servicenotifications.res.RC
import com.nexustools.genericui.ext.servicenotifications.res.Resource
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerCodecRegistry
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerExtension
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerIpcException
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerModule
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerModuleContext
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerModuleRegistry
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerOptions
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay

private class W10NotifProvider(
    override var isSupported: Boolean = true,
    override val backendTarget: BackendTarget? = BackendTarget.Swing
) : NotificationProvider {
    val shown = ArrayList<LocalNotification>()
    override fun permissionStatus(): PermissionStatus = PermissionStatus.GRANTED
    override suspend fun requestPermission(): PermissionStatus = PermissionStatus.GRANTED
    override fun ensureChannel(channel: LocalNotificationChannel) {}
    override fun showNotification(
        notification: LocalNotification,
        onInteraction: ((NotificationInteractionKind, NotificationInteractionEvent) -> Unit)?
    ) {
        shown.add(notification)
    }
    override fun dismissNotification(notificationId: String) {}
    override fun dismissAllNotifications() {}
}

private class W10Poller : NotificationPoller {
    val clicks = ArrayList<NotificationInteractionEvent>()
    val actions = ArrayList<NotificationInteractionEvent>()
    val dismissals = ArrayList<NotificationInteractionEvent>()
    var batch: List<PolledNotification> = emptyList()

    override suspend fun poll(context: NotificationPollContext): List<PolledNotification> = batch

    override suspend fun onNotificationClicked(event: NotificationInteractionEvent) {
        clicks.add(event)
    }

    override suspend fun onNotificationAction(event: NotificationInteractionEvent) {
        actions.add(event)
    }

    override suspend fun onNotificationDismissed(event: NotificationInteractionEvent) {
        dismissals.add(event)
    }
}

private class W10ContextCaptureModule : ServiceWorkerModule {
    override val moduleId: String = "w10.capture.context"
    var captured: ServiceWorkerModuleContext? = null
    override suspend fun onAttach(context: ServiceWorkerModuleContext) {
        captured = context
    }
}

@JestSuite
val wave10ServiceNotificationsSuite: JestSuiteNode = jestSuite("Wave10ServiceNotificationsTest") {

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

    it("covers ServiceNotificationsExtension direct dispatch, module resolution, IPC defaults, module lifecycle branches, and generated resources", timeoutMs = 15_000L) {
        val provider = W10NotifProvider(isSupported = true, backendTarget = BackendTarget.Swing)
        NotificationsExtension.installProviderOverrideForTests(provider)
        ServiceWorkerExtension.installLoopbackRuntimeForTests(isSupported = true, backendTarget = BackendTarget.Swing)

        // stateStore() when ServiceWorkerExtension.options.appName is blank
        ServiceWorkerExtension.install(ServiceWorkerOptions(appName = ""))
        expect(ServiceNotificationsExtension.stateStore()).toBeNotNull()

        // dispatchInteraction direct poller fallback when channel.connect() returns false (no worker/module registered)
        val poller = W10Poller()
        ServiceNotificationsExtension.install(poller)
        ServiceWorkerModuleRegistry.unregister(PollingNotificationServiceWorkerModule.MODULE_ID)
        ServiceNotificationsExtension.dispatchInteraction(
            NotificationInteractionKind.CLICKED,
            NotificationInteractionEvent("n-click")
        )
        ServiceNotificationsExtension.dispatchInteraction(
            NotificationInteractionKind.ACTION,
            NotificationInteractionEvent("n-act", actionId = "open")
        )
        ServiceNotificationsExtension.dispatchInteraction(
            NotificationInteractionKind.DISMISSED,
            NotificationInteractionEvent("n-dis")
        )
        expect(poller.clicks.size).toEqual(1)
        expect(poller.actions.size).toEqual(1)
        expect(poller.dismissals.size).toEqual(1)

        // dispatchInteraction throws ServiceWorkerIpcException when neither channel nor poller is available
        ServiceNotificationsExtension.resetForTesting()
        var missingPollerErr = false
        try {
            ServiceNotificationsExtension.dispatchInteraction(
                NotificationInteractionKind.CLICKED,
                NotificationInteractionEvent("n-none")
            )
        } catch (_: ServiceWorkerIpcException) {
            missingPollerErr = true
        }
        expect(missingPollerErr).toBe(true)

        // ServiceNotificationsIpcMessages defaults & InteractionCodec decode missing kind
        ServiceNotificationsCodecRegistrar.ensureRegistered()
        val resumeReq = ServiceNotificationsResumeRequest()
        expect(resumeReq.pollImmediately).toBe(false)
        val dismissAllReq = ServiceNotificationsDismissAllRequest()
        expect(dismissAllReq.clearSeenIds).toBe(false)
        val defaultStatus = ServiceNotificationStatus(isSupported = true, isRunning = false, isPaused = false)
        expect(defaultStatus.pollSequence).toEqual(0L)

        val decodedInteraction = ServiceWorkerCodecRegistry.decodeAs(
            ServiceNotificationsIpcIds.INTERACTION,
            BinaryValue.ofObject(mapOf("notificationId" to BinaryValue.ofString("dec-1"))),
            ServiceNotificationsInteractionMessage::class
        )
        expect(decodedInteraction.kind).toEqual(NotificationInteractionKind.CLICKED)
        expect(decodedInteraction.notificationId).toEqual("dec-1")

        // PollingNotificationServiceWorkerModule: reset runtime so worker starts fresh with our test modules
        ServiceWorkerExtension.resetForTests()
        ServiceNotificationsExtension.resetForTesting()
        ServiceWorkerModuleRegistry.clearForTesting()
        NotificationsExtension.installProviderOverrideForTests(provider)
        ServiceWorkerExtension.installLoopbackRuntimeForTests(isSupported = true, backendTarget = BackendTarget.Swing)

        val store = PreferenceStore(appName = "W10ServiceNotif")
        store.clear()
        val mod = PollingNotificationServiceWorkerModule(
            pollerProvider = { poller },
            policyProvider = {
                NotificationPollingPolicy(
                    intervalMs = 60_000L,
                    initialDelayMs = 40L,
                    maxRetainedIds = 5,
                    autoStart = false
                )
            },
            providerProvider = { provider },
            stateStoreProvider = { store },
            storageNamespace = "w10.ns"
        )
        val captureMod = W10ContextCaptureModule()
        ServiceWorkerModuleRegistry.registerFactory(captureMod.moduleId) { captureMod }
        ServiceWorkerModuleRegistry.registerFactory(PollingNotificationServiceWorkerModule.MODULE_ID) { mod }
        expect(ServiceWorkerExtension.ensureStarted()).toBe(true)

        // Detach activeModule so ServiceNotificationsExtension.getStatus() resolves it via activeWorker().findModule(...)
        ServiceNotificationsExtension.detachActiveModule(mod)
        val resolvedStatus = ServiceNotificationsExtension.getStatus()
        expect(resolvedStatus.isPaused).toBe(true)

        // onPeriodicWake while paused is a no-op
        val worker = ServiceWorkerExtension.activeWorker()!!
        worker.notifyPeriodicWake()
        expect(mod.statusSnapshot().pollSequence).toEqual(0L)

        // Duplicate notification id re-recorded in recordSeenIdLocked (seenIds.remove(id) branch)
        poller.batch = listOf(PolledNotification(id = "dup-1", title = "A", body = "B"))
        mod.pollNow()
        poller.batch = listOf(PolledNotification(id = "dup-1", title = "A2", body = "B2"))
        mod.pollNow()
        expect(provider.shown.size).toEqual(1)

        // Unsupported provider error paths on onAttach, onStart, onPeriodicWake, and direct module calls
        val workerCtx = captureMod.captured!!
        // onStart without onAttach (fresh module where stateLoaded == false)
        val freshMod = PollingNotificationServiceWorkerModule(
            pollerProvider = { poller },
            policyProvider = { NotificationPollingPolicy(intervalMs = 60_000L, initialDelayMs = 50L, autoStart = true) },
            providerProvider = { provider },
            stateStoreProvider = { store },
            storageNamespace = "w10.fresh"
        )
        freshMod.onStart(workerCtx)
        delay(20L)
        freshMod.onStop(workerCtx)

        provider.isSupported = false
        var attachErr = false
        try { freshMod.onAttach(workerCtx) } catch (_: ServiceNotificationsUnsupportedException) { attachErr = true }
        expect(attachErr).toBe(true)

        var startErr = false
        try { freshMod.onStart(workerCtx) } catch (_: ServiceNotificationsUnsupportedException) { startErr = true }
        expect(startErr).toBe(true)

        var wakeErr = false
        try { freshMod.onPeriodicWake(workerCtx) } catch (_: ServiceNotificationsUnsupportedException) { wakeErr = true }
        expect(wakeErr).toBe(true)

        var pauseErr = false
        try { freshMod.pause() } catch (_: ServiceNotificationsUnsupportedException) { pauseErr = true }
        expect(pauseErr).toBe(true)

        store.clear()

        // Generated R / RC / Resource / GeneratedResourceRegistry
        GeneratedResourceRegistry.ensureInitialized()
        expect(R === Resource).toBe(true)
        expect(RC.drawable === Resource.drawable).toBe(true)
        expect(RC.string === Resource.string).toBe(true)
        expect(RC.color === Resource.color).toBe(true)
        expect(RC.dimen === Resource.dimen).toBe(true)
        expect(RC.integer === Resource.integer).toBe(true)
        expect(RC.bool === Resource.bool).toBe(true)
        expect(RC.raw === Resource.raw).toBe(true)
        expect(RC.font === Resource.font).toBe(true)
        expect(RC.xml === Resource.xml).toBe(true)
        expect(RC.style === Resource.style).toBe(true)

        val strId = ResourceID(0x709F0801, ResourceType.STRING, "w10_sn_str")
        val rawId = ResourceID(0x709F0802, ResourceType.RAW, "w10_sn_raw")
        expect(Resource.getString(strId)).toEqual("w10_sn_str")
        expect(RC.getString(strId)).toEqual("w10_sn_str")
        expect(RC.getString(strId, "arg1")).toEqual("w10_sn_str")
        expect(Resource.getColor(strId)).toEqual(RC.getColor(strId))
        expect(Resource.getDimenPx(strId)).toEqual(RC.getDimen(strId))
        expect(Resource.getInteger(strId)).toEqual(0)
        expect(Resource.getBool(strId)).toBe(false)
        expect(Resource.getUrl(rawId).isNotEmpty()).toBe(true)
        expect(rawId.getUrl()).toEqual(Resource.getUrl(rawId))
        expect(RC.getDrawable(rawId)).toBeNull()
        expect(Resource.getBytes(rawId)).toBeNull()
        expect(Resource.openReadable(rawId)).toBeNull()
        expect(Resource.openStream(rawId)).toBeNull()
        expect(Resource.getImageBuffer(rawId)).toBeNotNull()
    }
}
