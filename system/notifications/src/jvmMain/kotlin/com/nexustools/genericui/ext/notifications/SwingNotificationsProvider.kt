package com.nexustools.genericui.ext.notifications

import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.net.GenericUiHttpClient
import com.nexustools.genericui.threading.GenericUiThreading
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.awt.BasicStroke
import java.awt.Color
import java.awt.GraphicsEnvironment
import java.awt.Image
import java.awt.RenderingHints
import java.awt.SystemTray
import java.awt.Toolkit
import java.awt.TrayIcon
import java.awt.event.ActionListener
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.URI
import javax.imageio.ImageIO

internal interface SwingTrayIconHandle {
    fun addActionListener(listener: ActionListener)
    fun removeActionListener(listener: ActionListener)
    fun setImage(image: Image)
    fun displayMessage(caption: String, text: String, messageType: TrayIcon.MessageType)
}

internal interface SwingTrayBridge {
    fun isSupported(): Boolean
    fun trayIcons(): List<SwingTrayIconHandle>
    fun createAndAddTrayIcon(image: Image, tooltip: String): SwingTrayIconHandle
    fun removeTrayIcon(icon: SwingTrayIconHandle)
}

private class AwtTrayIconHandle(
    val trayIcon: TrayIcon
) : SwingTrayIconHandle {
    override fun addActionListener(listener: ActionListener) {
        trayIcon.addActionListener(listener)
    }

    override fun removeActionListener(listener: ActionListener) {
        trayIcon.removeActionListener(listener)
    }

    override fun setImage(image: Image) {
        trayIcon.image = image
    }

    override fun displayMessage(caption: String, text: String, messageType: TrayIcon.MessageType) {
        trayIcon.displayMessage(caption, text, messageType)
    }
}

private object AwtSystemTrayBridge : SwingTrayBridge {
    override fun isSupported(): Boolean =
        !GraphicsEnvironment.isHeadless() && SystemTray.isSupported()

    override fun trayIcons(): List<SwingTrayIconHandle> =
        SystemTray.getSystemTray().trayIcons.map { AwtTrayIconHandle(it) }

    override fun createAndAddTrayIcon(image: Image, tooltip: String): SwingTrayIconHandle {
        val created = TrayIcon(image, tooltip).apply {
            isImageAutoSize = true
        }
        SystemTray.getSystemTray().add(created)
        return AwtTrayIconHandle(created)
    }

    override fun removeTrayIcon(icon: SwingTrayIconHandle) {
        val awt = (icon as? AwtTrayIconHandle)?.trayIcon ?: return
        SystemTray.getSystemTray().remove(awt)
    }
}

/**
 * Self-contained Java AWT `TrayIcon.displayMessage` [NotificationProvider] for JVM Swing
 * desktops, managing its own [TrayIcon] lifecycle when no application tray icon is registered.
 */
internal class SwingNotificationsProvider(
    private val trayBridge: SwingTrayBridge = AwtSystemTrayBridge
) : DesktopNotificationsProvider(
    defaultBackendTarget = BackendTarget.Swing,
    supportChecker = { trayBridge.isSupported() }
) {
    private val iconFetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val trackedIds = linkedSetOf<String>()
    private var ownedTrayIcon: SwingTrayIconHandle? = null
    private var lastBoundTrayIcon: SwingTrayIconHandle? = null
    private var activeActionListener: ActionListener? = null

    override fun onShowNotification(
        notification: LocalNotification,
        resolvedIcon: String?,
        channel: LocalNotificationChannel?,
        onCallback: (NotificationCallbackEvent) -> Unit
    ) {
        val trayIcon = resolveOrCreateTrayIcon(notification, resolvedIcon)
        val newListener = ActionListener {
            val primaryAction = notification.actions.firstOrNull()
            val event = if (primaryAction != null) {
                NotificationCallbackEvent(NotificationInteractionKind.ACTION, primaryAction.id)
            } else {
                NotificationCallbackEvent(NotificationInteractionKind.CLICKED)
            }
            onCallback(event)
        }

        lock.withLock {
            activeActionListener?.let { prev ->
                lastBoundTrayIcon?.removeActionListener(prev)
                trayIcon.removeActionListener(prev)
            }
            trayIcon.addActionListener(newListener)
            lastBoundTrayIcon = trayIcon
            activeActionListener = newListener
            trackedIds.add(notification.id)
        }

        val messageType = if (channel?.highImportance == true) {
            TrayIcon.MessageType.WARNING
        } else {
            TrayIcon.MessageType.INFO
        }
        trayIcon.displayMessage(notification.title, notification.body, messageType)
    }

    override fun onDismissNotification(notificationId: String) {
        var iconToRemove: SwingTrayIconHandle? = null
        lock.withLock {
            trackedIds.remove(notificationId)
            if (trackedIds.isEmpty()) {
                activeActionListener?.let { prev ->
                    lastBoundTrayIcon?.removeActionListener(prev)
                }
                activeActionListener = null
                lastBoundTrayIcon = null
                iconToRemove = ownedTrayIcon
                ownedTrayIcon = null
            }
        }
        iconToRemove?.let { icon ->
            if (trayBridge.isSupported()) {
                trayBridge.removeTrayIcon(icon)
            }
        }
    }

    private fun resolveOrCreateTrayIcon(
        notification: LocalNotification,
        resolvedIcon: String?
    ): SwingTrayIconHandle {
        trayBridge.trayIcons().lastOrNull()?.let { existing ->
            return existing
        }
        val localImage = loadLocalOrCachedTrayImage(resolvedIcon)
        val existingOwned = lock.withLock { ownedTrayIcon }
        if (existingOwned != null) {
            if (localImage != null) {
                existingOwned.setImage(localImage)
            } else {
                scheduleAsyncRemoteIconUpdate(resolvedIcon, existingOwned)
            }
            return existingOwned
        }
        val initialImage = localImage ?: createDefaultTrayImage()
        val target = lock.withLock {
            ownedTrayIcon?.also { current ->
                if (localImage != null) current.setImage(localImage)
            } ?: trayBridge.createAndAddTrayIcon(initialImage, notification.title).also { created ->
                ownedTrayIcon = created
            }
        }
        if (localImage == null) {
            scheduleAsyncRemoteIconUpdate(resolvedIcon, target)
        }
        return target
    }

    private fun isRemoteHttpUrl(value: String): Boolean =
        value.startsWith("http://", ignoreCase = true) || value.startsWith("https://", ignoreCase = true)

    private fun loadLocalOrCachedTrayImage(iconPathOrUrl: String?): Image? {
        val trimmed = iconPathOrUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val directFile = File(trimmed)
        if (directFile.isFile && directFile.exists()) {
            return ImageIO.read(directFile)
                ?: Toolkit.getDefaultToolkit().getImage(directFile.absolutePath)
        }
        if (trimmed.startsWith("file:", ignoreCase = true)) {
            val file = try {
                File(URI.create(trimmed))
            } catch (_: IllegalArgumentException) {
                null
            }
            if (file != null && file.isFile) {
                return ImageIO.read(file)
                    ?: Toolkit.getDefaultToolkit().getImage(file.absolutePath)
            }
            return null
        }
        if (isRemoteHttpUrl(trimmed)) {
            val cachedBytes = GenericUiHttpClient.peekFreshBytes(trimmed) ?: return null
            return decodeImageBytes(cachedBytes)
        }
        val clean = trimmed.trimStart('/')
        val cl = SwingNotificationsProvider::class.java.classLoader
        val candidates = listOf(clean, "app/$clean", "gui/$clean", "app/drawable/$clean", "gui/drawable/$clean")
        for (candidate in candidates) {
            val url = cl?.getResource(candidate) ?: continue
            ImageIO.read(url)?.let { return it }
        }
        return null
    }

    private fun scheduleAsyncRemoteIconUpdate(iconPathOrUrl: String?, trayIcon: SwingTrayIconHandle) {
        val url = iconPathOrUrl?.trim()?.takeIf { isRemoteHttpUrl(it) } ?: return
        iconFetchScope.launch {
            val bytes = try {
                GenericUiHttpClient.fetchBytes(url)
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Error) {
                throw err
            } catch (_: Exception) {
                return@launch
            }
            val decoded = decodeImageBytes(bytes) ?: return@launch
            val stillOwned = lock.withLock { ownedTrayIcon === trayIcon }
            if (!stillOwned) return@launch
            GenericUiThreading.runOnUi {
                val active = lock.withLock { ownedTrayIcon === trayIcon }
                if (active) {
                    trayIcon.setImage(decoded)
                }
            }
        }
    }

    private fun decodeImageBytes(bytes: ByteArray): Image? = try {
        if (bytes.isEmpty()) null else ImageIO.read(ByteArrayInputStream(bytes))
    } catch (_: IOException) {
        null
    }

    private fun createDefaultTrayImage(): BufferedImage {
        val img = BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.color = Color(0x0D, 0x6E, 0xFD)
            g.fillOval(2, 2, 12, 12)
            g.color = Color.WHITE
            g.stroke = BasicStroke(1.5f)
            g.drawOval(3, 3, 10, 10)
        } finally {
            g.dispose()
        }
        return img
    }
}
