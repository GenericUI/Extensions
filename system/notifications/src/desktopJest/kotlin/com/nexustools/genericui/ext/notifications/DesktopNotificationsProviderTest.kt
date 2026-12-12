package com.nexustools.genericui.ext.notifications

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class TestDesktopNotificationsProvider(
    defaultBackendTarget: BackendTarget = BackendTarget.Gtk
) : DesktopNotificationsProvider(defaultBackendTarget = defaultBackendTarget) {
    val ensuredChannels = mutableListOf<LocalNotificationChannel>()
    val shownCalls = mutableListOf<Pair<LocalNotification, (NotificationCallbackEvent) -> Unit>>()
    val dismissedIds = mutableListOf<String>()

    override fun onEnsureChannel(channel: LocalNotificationChannel) {
        ensuredChannels.add(channel)
    }

    override fun onShowNotification(
        notification: LocalNotification,
        resolvedIcon: String?,
        channel: LocalNotificationChannel?,
        onCallback: (NotificationCallbackEvent) -> Unit
    ) {
        shownCalls.add(notification to onCallback)
    }

    override fun onDismissNotification(notificationId: String) {
        dismissedIds.add(notificationId)
    }

    fun emitCallback(notificationId: String, callbackEvent: NotificationCallbackEvent) {
        shownCalls.lastOrNull { it.first.id == notificationId }?.second?.invoke(callbackEvent)
    }
}

@JestSuite
val desktopNotificationsProviderSuite: JestSuiteNode = jestSuite("DesktopNotificationsProviderTest") {

    it("DesktopNotificationsProvider operates independently without GenericUI.activeFactory and dispatches typed NotificationCallbackEvent", timeoutMs = 5000L) {
        val savedFactory = GenericUI.activeFactory
        GenericUI.activeFactory = null
        try {
            val provider = TestDesktopNotificationsProvider(BackendTarget.Windows)
            expect(provider.isSupported).toBe(true)
            expect(provider.backendTarget).toEqual(BackendTarget.Windows)
            expect(provider.permissionStatus()).toEqual(PermissionStatus.GRANTED)

            val channel = LocalNotificationChannel(id = "sync", name = "Sync", highImportance = true)
            provider.ensureChannel(channel)
            expect(provider.ensuredChannels).toEqual(listOf(channel))

            val events = mutableListOf<Pair<NotificationInteractionKind, NotificationInteractionEvent>>()
            val first = LocalNotification(
                id = "n-1",
                title = "Upload 1",
                body = "50%",
                channelId = "sync",
                tag = "upload-progress",
                actions = listOf(NotificationAction(id = "retry", title = "Retry")),
                payload = mapOf("item" to "a")
            )
            provider.showNotification(first) { kind, evt ->
                events.add(kind to evt)
            }

            // Replacing same tag dismisses previous notification without calling activeFactory
            val replacement = LocalNotification(
                id = "n-2",
                title = "Upload 2",
                body = "Complete",
                channelId = "sync",
                tag = "upload-progress",
                actions = listOf(NotificationAction(id = "open", title = "Open")),
                payload = mapOf("item" to "b")
            )
            provider.showNotification(replacement) { kind, evt ->
                events.add(kind to evt)
            }
            expect(provider.dismissedIds).toEqual(listOf("n-1"))

            provider.emitCallback("n-2", NotificationCallbackEvent(NotificationInteractionKind.CLICKED))
            provider.emitCallback("n-2", NotificationCallbackEvent(NotificationInteractionKind.ACTION, "open"))
            provider.emitCallback("n-2", NotificationCallbackEvent(NotificationInteractionKind.DISMISSED))

            expect(events.size).toEqual(3)
            expect(events[0].first).toEqual(NotificationInteractionKind.CLICKED)
            expect(events[0].second.actionId).toBeNull()
            expect(events[1].first).toEqual(NotificationInteractionKind.ACTION)
            expect(events[1].second.actionId).toEqual("open")
            expect(events[2].first).toEqual(NotificationInteractionKind.DISMISSED)

            provider.dismissAllNotifications()
            expect(provider.dismissedIds).toEqual(listOf("n-1"))
        } finally {
            GenericUI.activeFactory = savedFactory
        }
    }
}
