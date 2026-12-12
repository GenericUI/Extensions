package com.nexustools.genericui.ext.notifications

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.ext.notifications.res.GeneratedResourceRegistry
import com.nexustools.genericui.ext.notifications.res.R
import com.nexustools.genericui.ext.notifications.res.RC
import com.nexustools.genericui.ext.notifications.res.Resource
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceResolver
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.Image
import java.awt.TrayIcon
import java.awt.event.ActionListener
import java.io.File
import java.nio.file.Files

private class Wave10FakeTrayIcon : SwingTrayIconHandle {
    val listeners = ArrayList<ActionListener>()
    val images = ArrayList<Image>()
    val messages = ArrayList<Triple<String, String, TrayIcon.MessageType>>()
    override fun addActionListener(listener: ActionListener) { listeners.add(listener) }
    override fun removeActionListener(listener: ActionListener) { listeners.remove(listener) }
    override fun setImage(image: Image) { images.add(image) }
    override fun displayMessage(caption: String, text: String, messageType: TrayIcon.MessageType) {
        messages.add(Triple(caption, text, messageType))
    }
}

private class Wave10FakeTrayBridge : SwingTrayBridge {
    val created = ArrayList<Wave10FakeTrayIcon>()
    override fun isSupported(): Boolean = true
    override fun trayIcons(): List<SwingTrayIconHandle> = emptyList()
    override fun createAndAddTrayIcon(image: Image, tooltip: String): SwingTrayIconHandle {
        val icon = Wave10FakeTrayIcon()
        icon.setImage(image)
        created.add(icon)
        return icon
    }
    override fun removeTrayIcon(icon: SwingTrayIconHandle) {}
}

private class Wave10DefaultArgProvider : NotificationProvider {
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

private class Wave10DesktopProvider : DesktopNotificationsProvider(
    defaultBackendTarget = BackendTarget.Gtk,
    supportChecker = { true }
) {
    val callbacks = ArrayList<(NotificationCallbackEvent) -> Unit>()
    val icons = ArrayList<String?>()
    override fun onShowNotification(
        notification: LocalNotification,
        resolvedIcon: String?,
        channel: LocalNotificationChannel?,
        onCallback: (NotificationCallbackEvent) -> Unit
    ) {
        icons.add(resolvedIcon)
        callbacks.add(onCallback)
    }
    override fun onDismissNotification(notificationId: String) {}
}

@JestSuite
val wave10NotificationsSuite: JestSuiteNode = jestSuite("Wave10NotificationsTest") {

    beforeEach {
        NotificationsExtension.resetForTesting()
    }

    afterEach {
        NotificationsExtension.resetForTesting()
    }

    it("covers SwingNotificationsProvider non-image file fallback, DesktopNotificationsProvider icon/dismiss branches, and generated resources", timeoutMs = 15_000L) {
        val savedFactory = GenericUI.activeFactory
        GenericUI.activeFactory = null
        val tempDir = Files.createTempDirectory("notif-w10").toFile()
        try {
            val nonImageFile = File(tempDir, "not_an_image.txt")
            nonImageFile.writeText("plain-text")

            val bridge = Wave10FakeTrayBridge()
            val swing = SwingNotificationsProvider(bridge)
            // Direct file where ImageIO.read returns null -> Toolkit.getDefaultToolkit().getImage(...) fallback
            swing.showNotification(
                LocalNotification(
                    id = "w10-s1",
                    title = "Non-Image File",
                    body = "Body",
                    iconUrl = nonImageFile.absolutePath
                )
            )
            // file: URI where ImageIO.read(stream) returns null
            swing.showNotification(
                LocalNotification(
                    id = "w10-s2",
                    title = "Non-Image URI",
                    body = "Body 2",
                    iconUrl = nonImageFile.toURI().toString()
                )
            )
            expect(bridge.created.size).toEqual(1)
            expect(bridge.created[0].messages.size).toEqual(2)

            // NotificationProvider interface default argument
            val iface: NotificationProvider = Wave10DefaultArgProvider()
            iface.showNotification(LocalNotification(id = "w10-def", title = "T", body = "B"))
            expect((iface as Wave10DefaultArgProvider).shown.size).toEqual(1)

            // DesktopNotificationsProvider icon ResourceID vs blank iconUrl and non-DISMISSED callback
            val dp = Wave10DesktopProvider()
            val iconRes = ResourceID(0x709F0301, ResourceType.DRAWABLE, "w10_notif_ic")
            dp.showNotification(LocalNotification(id = "w10-d1", title = "T1", body = "B1", icon = iconRes))
            dp.showNotification(LocalNotification(id = "w10-d2", title = "T2", body = "B2", iconUrl = "   "))
            expect(dp.icons[0]).toEqual(ResourceResolver.getUrl(iconRes).ifBlank { iconRes.canonicalRelativePath })
            expect(dp.icons[1]).toBeNull()
            dp.callbacks[0](NotificationCallbackEvent(NotificationInteractionKind.CLICKED))
            dp.callbacks[1](NotificationCallbackEvent(NotificationInteractionKind.DISMISSED))

            // Generated resources R / RC / Resource / GeneratedResourceRegistry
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

            val strId = ResourceID(0x709F0302, ResourceType.STRING, "w10_notif_str")
            val rawId = ResourceID(0x709F0303, ResourceType.RAW, "w10_notif_raw")
            expect(Resource.getString(strId)).toEqual("w10_notif_str")
            expect(RC.getString(strId)).toEqual("w10_notif_str")
            expect(RC.getString(strId, "arg1")).toEqual("w10_notif_str")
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
        } finally {
            GenericUI.activeFactory = savedFactory
            tempDir.deleteRecursively()
        }
    }
}
