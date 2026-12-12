package com.nexustools.genericui.ext.notifications

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.Image
import java.awt.TrayIcon
import java.awt.event.ActionEvent
import java.awt.event.ActionListener
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO

private class FakeSwingTrayIconHandle : SwingTrayIconHandle {
    val listeners = ArrayList<ActionListener>()
    val images = ArrayList<Image>()
    val messages = ArrayList<Triple<String, String, TrayIcon.MessageType>>()

    override fun addActionListener(listener: ActionListener) {
        listeners.add(listener)
    }

    override fun removeActionListener(listener: ActionListener) {
        listeners.remove(listener)
    }

    override fun setImage(image: Image) {
        images.add(image)
    }

    override fun displayMessage(caption: String, text: String, messageType: TrayIcon.MessageType) {
        messages.add(Triple(caption, text, messageType))
    }

    fun fireAction() {
        val evt = ActionEvent(this, ActionEvent.ACTION_PERFORMED, "click")
        for (l in listeners.toList()) {
            l.actionPerformed(evt)
        }
    }
}

private class FakeSwingTrayBridge(
    var supported: Boolean = true
) : SwingTrayBridge {
    val preExistingIcons = ArrayList<FakeSwingTrayIconHandle>()
    val createdIcons = ArrayList<FakeSwingTrayIconHandle>()
    val removedIcons = ArrayList<SwingTrayIconHandle>()
    var remainingTrueChecksBeforeFlip: Int = -1

    override fun isSupported(): Boolean {
        if (remainingTrueChecksBeforeFlip > 0) {
            remainingTrueChecksBeforeFlip--
            return true
        }
        if (remainingTrueChecksBeforeFlip == 0) {
            remainingTrueChecksBeforeFlip = -1
            supported = false
            return false
        }
        return supported
    }

    override fun trayIcons(): List<SwingTrayIconHandle> = preExistingIcons.toList()

    override fun createAndAddTrayIcon(image: Image, tooltip: String): SwingTrayIconHandle {
        val handle = FakeSwingTrayIconHandle()
        handle.setImage(image)
        createdIcons.add(handle)
        return handle
    }

    override fun removeTrayIcon(icon: SwingTrayIconHandle) {
        removedIcons.add(icon)
    }
}

private class DefaultArgTestNotificationProvider : NotificationProvider {
    override val isSupported: Boolean = true
    override val backendTarget: BackendTarget = BackendTarget.Windows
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

private class Wave8DesktopNotificationsProvider : DesktopNotificationsProvider(
    defaultBackendTarget = BackendTarget.Windows,
    supportChecker = { true }
) {
    val shown = ArrayList<Triple<LocalNotification, String?, (NotificationCallbackEvent) -> Unit>>()
    val dismissed = ArrayList<String>()

    override fun onShowNotification(
        notification: LocalNotification,
        resolvedIcon: String?,
        channel: LocalNotificationChannel?,
        onCallback: (NotificationCallbackEvent) -> Unit
    ) {
        shown.add(Triple(notification, resolvedIcon, onCallback))
    }

    override fun onDismissNotification(notificationId: String) {
        dismissed.add(notificationId)
    }
}

@JestSuite
val wave8NotificationsSuite: JestSuiteNode = jestSuite("Wave8NotificationsTest") {

    beforeEach {
        NotificationsExtension.resetForTesting()
    }

    afterEach {
        NotificationsExtension.resetForTesting()
    }

    it("covers SwingNotificationsProvider tray icon creation, File/URI/classpath icon loading, ActionListener, and dismiss lifecycle", timeoutMs = 15_000L) {
        val savedFactory = GenericUI.activeFactory
        GenericUI.activeFactory = null
        val tempDir = Files.createTempDirectory("notif-swing-w8").toFile()
        try {
            val pngFile = File(tempDir, "icon.png")
            val bmp = BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB)
            ImageIO.write(bmp, "png", pngFile)

            val bridge = FakeSwingTrayBridge(supported = true)
            val swing = SwingNotificationsProvider(bridge)
            swing.ensureChannel(LocalNotificationChannel(id = "hi", name = "High", highImportance = true))

            val interactions = ArrayList<Pair<NotificationInteractionKind, NotificationInteractionEvent>>()

            // 1. First notification: no channel (INFO), no actions, File path icon
            swing.showNotification(
                LocalNotification(
                    id = "s-1",
                    title = "Title 1",
                    body = "Body 1",
                    channelId = "default",
                    iconUrl = pngFile.absolutePath
                )
            ) { kind, ev -> interactions.add(kind to ev) }

            expect(bridge.createdIcons.size).toEqual(1)
            val owned = bridge.createdIcons[0]
            expect(owned.messages[0]).toEqual(Triple("Title 1", "Body 1", TrayIcon.MessageType.INFO))
            owned.fireAction()
            expect(interactions.last().first).toEqual(NotificationInteractionKind.CLICKED)

            // 2. Second notification: ownedTrayIcon reused, file: URI icon updates image, WARNING + ACTION
            swing.showNotification(
                LocalNotification(
                    id = "s-2",
                    title = "Title 2",
                    body = "Body 2",
                    channelId = "hi",
                    iconUrl = pngFile.toURI().toString(),
                    actions = listOf(NotificationAction(id = "reply", title = "Reply"))
                )
            ) { kind, ev -> interactions.add(kind to ev) }

            expect(bridge.createdIcons.size).toEqual(1)
            expect(owned.images.size).toEqual(2)
            expect(owned.messages[1]).toEqual(Triple("Title 2", "Body 2", TrayIcon.MessageType.WARNING))
            owned.fireAction()
            expect(interactions.last().first).toEqual(NotificationInteractionKind.ACTION)
            expect(interactions.last().second.actionId).toEqual("reply")

            // 3. Dismiss first while second remains active -> owned icon NOT removed yet
            swing.dismissNotification("s-1")
            expect(bridge.removedIcons.size).toEqual(0)

            // 4. Dismiss second -> owned icon removed
            swing.dismissNotification("s-2")
            expect(bridge.removedIcons).toEqual(listOf<SwingTrayIconHandle>(owned))

            // 5. Missing classpath icon falls back to createDefaultTrayImage, and dismiss when supported flips false
            swing.showNotification(
                LocalNotification(
                    id = "s-3",
                    title = "Title 3",
                    body = "Body 3",
                    iconUrl = "/missing/resource/icon.png"
                )
            )
            expect(bridge.createdIcons.size).toEqual(2)
            bridge.remainingTrueChecksBeforeFlip = 1
            swing.dismissNotification("s-3")
            expect(bridge.removedIcons.size).toEqual(1)

            // 6. Pre-existing tray icon reused
            val bridge2 = FakeSwingTrayBridge(supported = true)
            val preExisting = FakeSwingTrayIconHandle()
            bridge2.preExistingIcons.add(preExisting)
            val swing2 = SwingNotificationsProvider(bridge2)
            swing2.showNotification(LocalNotification(id = "s-4", title = "T4", body = "B4"))
            expect(bridge2.createdIcons.size).toEqual(0)
            expect(preExisting.messages.size).toEqual(1)
            swing2.dismissNotification("s-4")
            expect(bridge2.removedIcons.size).toEqual(0)
        } finally {
            GenericUI.activeFactory = savedFactory
            tempDir.deleteRecursively()
        }
    }

    it("covers DesktopNotificationsProvider tag/dismissed branches, NotificationProvider defaults, and Notifications input validation", timeoutMs = 15_000L) {
        val savedFactory = GenericUI.activeFactory
        GenericUI.activeFactory = null
        try {
            // Cover NotificationProvider.DefaultImpls (showNotification without explicit onInteraction)
            val ifaceProvider: NotificationProvider = DefaultArgTestNotificationProvider()
            ifaceProvider.showNotification(LocalNotification(id = "def-1", title = "T", body = "B"))
            expect((ifaceProvider as DefaultArgTestNotificationProvider).shown.size).toEqual(1)

            // Cover DesktopNotificationsProvider blank tag, same-id tag reuse, and DISMISSED callback
            val dp = Wave8DesktopNotificationsProvider()
            dp.showNotification(LocalNotification(id = "n-blank", title = "T", body = "B", tag = "   "))
            dp.showNotification(LocalNotification(id = "n-tag", title = "T", body = "B", tag = "tagA"))
            // Re-showing with same id and same tag
            dp.showNotification(LocalNotification(id = "n-tag", title = "T2", body = "B2", tag = "tagA"))
            // Replacing tagA with new id
            dp.showNotification(LocalNotification(id = "n-tag-2", title = "T3", body = "B3", tag = "tagA"))
            expect(dp.dismissed).toEqual(listOf("n-tag"))

            // DISMISSED callback on blank-tag and tagged notifications
            dp.shown[0].third(NotificationCallbackEvent(NotificationInteractionKind.DISMISSED))
            dp.shown[3].third(NotificationCallbackEvent(NotificationInteractionKind.DISMISSED))
            // DISMISSED callback after tag already reassigned
            dp.showNotification(LocalNotification(id = "n-a", title = "A", body = "A", tag = "tagB"))
            dp.showNotification(LocalNotification(id = "n-b", title = "B", body = "B", tag = "tagB"))
            dp.shown[4].third(NotificationCallbackEvent(NotificationInteractionKind.DISMISSED))

            // Notifications validation guards
            NotificationsExtension.installProviderOverrideForTests(dp)
            var badCh = false
            try {
                Notifications.ensureChannel(LocalNotificationChannel(id = "   ", name = "Bad"))
            } catch (_: IllegalArgumentException) {
                badCh = true
            }
            expect(badCh).toBe(true)

            var badShow = false
            try {
                Notifications.show(LocalNotification(id = "   ", title = "T", body = "B"))
            } catch (_: IllegalArgumentException) {
                badShow = true
            }
            expect(badShow).toBe(true)

            var badDismiss = false
            try {
                Notifications.dismiss("   ")
            } catch (_: IllegalArgumentException) {
                badDismiss = true
            }
            expect(badDismiss).toBe(true)

            // NotificationsExtension.currentProvider() cached defaultProvider branch
            NotificationsExtension.resetForTesting()
            val p1 = NotificationsExtension.currentProvider()
            val p2 = NotificationsExtension.currentProvider()
            expect(p1).toBe(p2)
        } finally {
            GenericUI.activeFactory = savedFactory
        }
    }
}
