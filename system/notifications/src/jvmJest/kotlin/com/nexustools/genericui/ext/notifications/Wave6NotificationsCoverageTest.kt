package com.nexustools.genericui.ext.notifications

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.GraphicsEnvironment
import java.awt.SystemTray

private class MinimalDesktopNotificationsProvider(
    defaultBackendTarget: BackendTarget = BackendTarget.Windows,
    supportChecker: () -> Boolean = { true }
) : DesktopNotificationsProvider(
    defaultBackendTarget = defaultBackendTarget,
    supportChecker = supportChecker
) {
    val shownCalls = mutableListOf<Triple<LocalNotification, String?, (NotificationCallbackEvent) -> Unit>>()
    val dismissedIds = mutableListOf<String>()

    override fun onShowNotification(
        notification: LocalNotification,
        resolvedIcon: String?,
        channel: LocalNotificationChannel?,
        onCallback: (NotificationCallbackEvent) -> Unit
    ) {
        shownCalls.add(Triple(notification, resolvedIcon, onCallback))
    }

    override fun onDismissNotification(notificationId: String) {
        dismissedIds.add(notificationId)
    }
}

private class NullTargetUnsupportedProvider : NotificationProvider {
    override val isSupported: Boolean = false
    override val backendTarget: BackendTarget? = null
    override fun permissionStatus(): PermissionStatus = PermissionStatus.NOT_APPLICABLE
    override suspend fun requestPermission(): PermissionStatus = PermissionStatus.NOT_APPLICABLE
    override fun ensureChannel(channel: LocalNotificationChannel) {}
    override fun showNotification(
        notification: LocalNotification,
        onInteraction: ((NotificationInteractionKind, NotificationInteractionEvent) -> Unit)?
    ) {}
    override fun dismissNotification(notificationId: String) {}
    override fun dismissAllNotifications() {}
}

@JestSuite
val wave6NotificationsCoverageSuite: JestSuiteNode = jestSuite("Wave6NotificationsCoverageTest") {

    beforeEach {
        NotificationsExtension.resetForTesting()
    }

    afterEach {
        NotificationsExtension.resetForTesting()
    }

    it("exercises Notifications blank channel fallback, default interaction listener removal, and Unknown backend error") {
        val savedFactory = GenericUI.activeFactory
        GenericUI.activeFactory = null
        try {
            val provider = MinimalDesktopNotificationsProvider()
            NotificationsExtension.installProviderOverrideForTests(provider)
            NotificationsExtension.install()

            val globalEvents = mutableListOf<Pair<NotificationInteractionKind, NotificationInteractionEvent>>()
            val listener: (NotificationInteractionKind, NotificationInteractionEvent) -> Unit = { kind, evt ->
                globalEvents.add(kind to evt)
            }
            val disposable = Notifications.addInteractionListener(listener)
            // Duplicate add is ignored, second dispose is idempotent
            val duplicateDisposable = Notifications.addInteractionListener(listener)

            Notifications.ensureChannel(LocalNotificationChannel(id = "custom", name = "Custom"))
            Notifications.show(
                LocalNotification(
                    id = "blank-ch-1",
                    title = "Hello",
                    body = "World",
                    channelId = "   ",
                    iconUrl = "https://example.test/icon.png"
                )
            )
            expect(provider.shownCalls.size).toEqual(1)
            expect(provider.shownCalls[0].first.channelId).toEqual(NotificationOptions().defaultChannelId)
            expect(provider.shownCalls[0].second).toEqual("https://example.test/icon.png")

            // Callback without onInteraction triggers global dispatch; ACTION with null actionId falls back to CLICKED
            provider.shownCalls[0].third(NotificationCallbackEvent(NotificationInteractionKind.ACTION, actionId = null))
            expect(globalEvents.size).toEqual(1)
            expect(globalEvents[0].first).toEqual(NotificationInteractionKind.CLICKED)
            expect(globalEvents[0].second).toEqual(
                NotificationInteractionEvent(notificationId = "blank-ch-1")
            )

            Notifications.removeInteractionListener(listener)
            duplicateDisposable.dispose()
            disposable.dispose()
            disposable.dispose()

            provider.shownCalls[0].third(NotificationCallbackEvent(NotificationInteractionKind.CLICKED))
            expect(globalEvents.size).toEqual(1)

            // Test NullTargetUnsupportedProvider -> "Unknown" backendName
            NotificationsExtension.installProviderOverrideForTests(NullTargetUnsupportedProvider())
            var caught: NotificationsUnsupportedException? = null
            try {
                Notifications.dismissAll()
            } catch (e: NotificationsUnsupportedException) {
                caught = e
            }
            expect(caught?.backendName).toEqual("Unknown")
        } finally {
            GenericUI.activeFactory = savedFactory
        }
    }

    it("exercises DesktopNotificationsProvider unsupported branches, requestPermission, dismissNotification, and non-empty dismissAll") {
        val savedFactory = GenericUI.activeFactory
        GenericUI.activeFactory = null
        try {
            val supported = MinimalDesktopNotificationsProvider(BackendTarget.Gtk) { true }
            expect(supported.requestPermission()).toEqual(PermissionStatus.GRANTED)
            supported.ensureChannel(LocalNotificationChannel(id = "c1", name = "C1"))

            // Default onInteraction parameter on NotificationProvider
            val directProvider: NotificationProvider = supported
            directProvider.showNotification(
                LocalNotification(
                    id = "d-1",
                    title = "T1",
                    body = "B1",
                    tag = "tag-1",
                    iconUrl = "   "
                )
            )
            directProvider.showNotification(
                LocalNotification(
                    id = "d-2",
                    title = "T2",
                    body = "B2",
                    tag = "tag-2"
                )
            )
            expect(supported.shownCalls[0].second).toBeNull()

            // Dispatch via global listener when onInteraction is null
            val globalKinds = mutableListOf<NotificationInteractionKind>()
            val d = Notifications.addInteractionListener { kind, _ -> globalKinds.add(kind) }
            supported.shownCalls[0].third(NotificationCallbackEvent(NotificationInteractionKind.ACTION, actionId = "ok"))
            expect(globalKinds).toEqual(listOf(NotificationInteractionKind.ACTION))
            d.dispose()

            supported.dismissNotification("d-1")
            expect(supported.dismissedIds).toEqual(listOf("d-1"))

            // d-2 is still active so dismissAllNotifications iterates non-empty snapshot
            supported.dismissAllNotifications()
            expect(supported.dismissedIds).toEqual(listOf("d-1", "d-2"))

            // Unsupported desktop provider branches
            val unsupported = MinimalDesktopNotificationsProvider(BackendTarget.Windows) { false }
            expect(unsupported.isSupported).toBe(false)
            expect(unsupported.permissionStatus()).toEqual(PermissionStatus.NOT_APPLICABLE)
            expect(unsupported.requestPermission()).toEqual(PermissionStatus.NOT_APPLICABLE)

            var showErr: NotificationsUnsupportedException? = null
            try {
                unsupported.showNotification(LocalNotification(id = "u1", title = "U", body = "B"))
            } catch (e: NotificationsUnsupportedException) {
                showErr = e
            }
            expect(showErr?.backendName).toEqual(BackendTarget.Windows.displayName)

            var dismissErr: NotificationsUnsupportedException? = null
            try {
                unsupported.dismissNotification("u1")
            } catch (e: NotificationsUnsupportedException) {
                dismissErr = e
            }
            expect(dismissErr?.backendName).toEqual(BackendTarget.Windows.displayName)

            var dismissAllErr: NotificationsUnsupportedException? = null
            try {
                unsupported.dismissAllNotifications()
            } catch (e: NotificationsUnsupportedException) {
                dismissAllErr = e
            }
            expect(dismissAllErr?.backendName).toEqual(BackendTarget.Windows.displayName)
        } finally {
            GenericUI.activeFactory = savedFactory
        }
    }

    it("exercises SwingNotificationsProvider and NotificationProviderFactory on JVM") {
        val savedFactory = GenericUI.activeFactory
        GenericUI.activeFactory = null
        try {
            val resolvedProvider = NotificationsExtension.currentProvider()
            expect(resolvedProvider is SwingNotificationsProvider).toBe(true)

            val swing = SwingNotificationsProvider()
            val traySupported = !GraphicsEnvironment.isHeadless() && SystemTray.isSupported()
            expect(swing.isSupported).toBe(traySupported)
            expect(swing.backendTarget).toEqual(BackendTarget.Swing)
            expect(swing.permissionStatus()).toEqual(
                if (traySupported) PermissionStatus.GRANTED else PermissionStatus.NOT_APPLICABLE
            )
            expect(swing.requestPermission()).toEqual(
                if (traySupported) PermissionStatus.GRANTED else PermissionStatus.NOT_APPLICABLE
            )

            swing.ensureChannel(LocalNotificationChannel(id = "swing", name = "Swing", highImportance = true))

            if (!traySupported) {
                var err: NotificationsUnsupportedException? = null
                try {
                    swing.showNotification(LocalNotification(id = "sw-1", title = "Swing", body = "Test"))
                } catch (e: NotificationsUnsupportedException) {
                    err = e
                }
                expect(err?.backendName).toEqual(BackendTarget.Swing.displayName)

                var dismissErr: NotificationsUnsupportedException? = null
                try {
                    swing.dismissNotification("sw-1")
                } catch (e: NotificationsUnsupportedException) {
                    dismissErr = e
                }
                expect(dismissErr?.backendName).toEqual(BackendTarget.Swing.displayName)

                var dismissAllErr: NotificationsUnsupportedException? = null
                try {
                    swing.dismissAllNotifications()
                } catch (e: NotificationsUnsupportedException) {
                    dismissAllErr = e
                }
                expect(dismissAllErr?.backendName).toEqual(BackendTarget.Swing.displayName)
            } else {
                swing.showNotification(
                    LocalNotification(
                        id = "sw-1",
                        title = "Swing",
                        body = "Test",
                        channelId = "swing",
                        actions = listOf(NotificationAction(id = "open", title = "Open"))
                    )
                )
                swing.dismissNotification("sw-1")
                swing.dismissAllNotifications()
            }
        } finally {
            GenericUI.activeFactory = savedFactory
        }
    }
}
