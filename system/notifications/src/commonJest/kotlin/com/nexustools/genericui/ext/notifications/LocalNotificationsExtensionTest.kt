package com.nexustools.genericui.ext.notifications

import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class RecordingNotificationProvider(
    override val isSupported: Boolean = true,
    override val backendTarget: BackendTarget = BackendTarget.MacOS,
    var permission: PermissionStatus = PermissionStatus.PROMPT_REQUIRED,
    var permissionOnRequest: PermissionStatus = PermissionStatus.GRANTED
) : NotificationProvider {
    private val lock = NotificationsLock()
    val ensuredChannels = mutableListOf<LocalNotificationChannel>()
    val shownNotifications = mutableListOf<LocalNotification>()
    val dismissedIds = mutableListOf<String>()
    var dismissAllCount: Int = 0
    var requestPermissionCalls: Int = 0
    private val callbacks = linkedMapOf<String, (NotificationInteractionKind, NotificationInteractionEvent) -> Unit>()

    override fun permissionStatus(): PermissionStatus = permission

    override suspend fun requestPermission(): PermissionStatus {
        requestPermissionCalls++
        permission = permissionOnRequest
        return permission
    }

    override fun ensureChannel(channel: LocalNotificationChannel) {
        lock.withLock {
            ensuredChannels.add(channel)
        }
    }

    override fun showNotification(
        notification: LocalNotification,
        onInteraction: ((NotificationInteractionKind, NotificationInteractionEvent) -> Unit)?
    ) {
        lock.withLock {
            shownNotifications.add(notification)
            if (onInteraction != null) {
                callbacks[notification.id] = onInteraction
            } else {
                callbacks.remove(notification.id)
            }
        }
    }

    override fun dismissNotification(notificationId: String) {
        lock.withLock {
            dismissedIds.add(notificationId)
            callbacks.remove(notificationId)
        }
    }

    override fun dismissAllNotifications() {
        lock.withLock {
            dismissAllCount++
            callbacks.clear()
        }
    }

    fun triggerInteraction(
        notificationId: String,
        kind: NotificationInteractionKind,
        actionId: String? = null
    ) {
        val (cb, notif) = lock.withLock {
            callbacks[notificationId] to shownNotifications.lastOrNull { it.id == notificationId }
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
}

@JestSuite
val localNotificationsExtensionSuite: JestSuiteNode = jestSuite("LocalNotificationsExtensionTest") {

    beforeEach {
        NotificationsExtension.resetForTesting()
    }

    afterEach {
        NotificationsExtension.resetForTesting()
    }

    it("installs options, ensures default channel, queries and requests permission, and shows/dismisses notifications", timeoutMs = 5000L) {
        val provider = RecordingNotificationProvider(
            isSupported = true,
            backendTarget = BackendTarget.IOS,
            permission = PermissionStatus.PROMPT_REQUIRED,
            permissionOnRequest = PermissionStatus.GRANTED
        )
        NotificationsExtension.installProviderOverrideForTests(provider)
        NotificationsExtension.install(
            NotificationOptions(
                defaultChannelId = "app.alerts",
                defaultChannelName = "App Alerts"
            )
        )

        expect(Notifications.isSupported).toBe(true)
        expect(provider.ensuredChannels.any { it.id == "app.alerts" && it.name == "App Alerts" }).toBe(true)
        expect(Notifications.permissionStatus()).toEqual(PermissionStatus.PROMPT_REQUIRED)
        expect(Notifications.requestPermission()).toEqual(PermissionStatus.GRANTED)
        expect(provider.requestPermissionCalls).toEqual(1)
        expect(Notifications.permissionStatus()).toEqual(PermissionStatus.GRANTED)

        Notifications.ensureChannel(channelId = "builds", channelName = "Builds", highImportance = true)
        expect(provider.ensuredChannels.last()).toEqual(
            LocalNotificationChannel(id = "builds", name = "Builds", highImportance = true)
        )

        val localEvents = mutableListOf<Pair<NotificationInteractionKind, NotificationInteractionEvent>>()
        val globalEvents = mutableListOf<Pair<NotificationInteractionKind, NotificationInteractionEvent>>()
        val globalDisposable = Notifications.addInteractionListener { kind, evt ->
            globalEvents.add(kind to evt)
        }

        val notif = LocalNotification(
            id = "build-1",
            title = "Build Ready",
            body = "Artifacts published",
            channelId = "builds",
            tag = "build-status",
            groupKey = "ci",
            silent = true,
            actions = listOf(NotificationAction(id = "open", title = "Open", opensApp = true)),
            payload = mapOf("job" to "42")
        )
        Notifications.show(notif) { kind, evt ->
            localEvents.add(kind to evt)
        }

        expect(provider.shownNotifications).toEqual(listOf(notif))

        provider.triggerInteraction("build-1", NotificationInteractionKind.CLICKED)
        provider.triggerInteraction("build-1", NotificationInteractionKind.ACTION, actionId = "open")
        expect(localEvents.size).toEqual(2)
        expect(globalEvents.size).toEqual(2)
        expect(localEvents[0].first).toEqual(NotificationInteractionKind.CLICKED)
        expect(localEvents[1].first).toEqual(NotificationInteractionKind.ACTION)
        expect(localEvents[1].second.actionId).toEqual("open")
        expect(localEvents[1].second.payload["job"]).toEqual("42")

        globalDisposable.dispose()
        expect(globalDisposable.isDisposed).toBe(true)

        provider.triggerInteraction("build-1", NotificationInteractionKind.DISMISSED)
        expect(localEvents.size).toEqual(3)
        expect(globalEvents.size).toEqual(2)

        Notifications.dismiss("build-1")
        Notifications.dismissAll()
        expect(provider.dismissedIds).toEqual(listOf("build-1"))
        expect(provider.dismissAllCount).toEqual(1)
    }

    it("fails fast with NotificationsUnsupportedException when provider is unsupported", timeoutMs = 5000L) {
        val unsupported = RecordingNotificationProvider(
            isSupported = false,
            backendTarget = BackendTarget.Swing,
            permission = PermissionStatus.NOT_APPLICABLE
        )
        NotificationsExtension.installProviderOverrideForTests(unsupported)
        NotificationsExtension.install(NotificationOptions())

        expect(Notifications.isSupported).toBe(false)
        expect(Notifications.permissionStatus()).toEqual(PermissionStatus.NOT_APPLICABLE)
        expect(unsupported.ensuredChannels.isEmpty()).toBe(true)

        val operations: List<suspend () -> Unit> = listOf(
            { Notifications.requestPermission() },
            { Notifications.ensureChannel("alerts", "Alerts") },
            { Notifications.show(LocalNotification(id = "n1", title = "T", body = "B")) },
            { Notifications.dismiss("n1") },
            { Notifications.dismissAll() }
        )

        for (op in operations) {
            var caught: Throwable? = null
            try {
                op()
            } catch (t: Throwable) {
                caught = t
            }
            val ex = caught as? NotificationsUnsupportedException
                ?: throw AssertionError("Expected NotificationsUnsupportedException, got $caught")
            expect(ex.capability).toEqual("notifications")
            expect(ex.backendName).toEqual(BackendTarget.Swing.displayName)
        }
    }
}
