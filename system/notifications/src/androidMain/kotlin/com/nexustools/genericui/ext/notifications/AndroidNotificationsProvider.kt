package com.nexustools.genericui.ext.notifications

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.nexustools.genericui.android.AndroidActivityRegistry
import com.nexustools.genericui.android.AndroidExtensionRuntimeBridge
import com.nexustools.genericui.android.AndroidPermissionManagerImpl
import com.nexustools.genericui.android.AndroidPreferenceStoreImpl
import com.nexustools.genericui.android.AndroidViewHandle
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.exception.NativeUninitializedException
import com.nexustools.genericui.permission.PermissionId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Android [NotificationProvider] dispatching notifications via [NotificationManagerCompat] and
 * `NotificationChannel` (Android O+), checking Android 13+ `POST_NOTIFICATIONS` permission,
 * and routing click/action/dismiss [PendingIntent]s through [AndroidNotificationActionReceiver].
 */
internal class AndroidNotificationsProvider : NotificationProvider {

    private val lock = NotificationsLock()
    private val channels = linkedMapOf<String, LocalNotificationChannel>()
    private val activeTagById = linkedMapOf<String, String>()
    private val activeIdByTag = linkedMapOf<String, String>()

    override val isSupported: Boolean = true

    override val backendTarget: BackendTarget = BackendTarget.Android

    override fun permissionStatus(): PermissionStatus {
        val ctx = resolveContext() ?: return PermissionStatus.DENIED
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = try {
                ContextCompat.checkSelfPermission(ctx, POST_NOTIFICATIONS_PERMISSION) ==
                    PackageManager.PERMISSION_GRANTED
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Error) {
                throw err
            } catch (_: Exception) {
                false
            }
            if (granted) return PermissionStatus.GRANTED
            val permManager = AndroidPermissionManagerImpl(ctx)
            return try {
                permManager.checkPermission(PermissionId("notifications"))
            } finally {
                permManager.dispose()
            }
        }
        val enabled = try {
            NotificationManagerCompat.from(ctx).areNotificationsEnabled()
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Error) {
            throw err
        } catch (_: Exception) {
            false
        }
        return if (enabled) PermissionStatus.GRANTED else PermissionStatus.DENIED
    }

    override suspend fun requestPermission(): PermissionStatus {
        val ctx = resolveContext() ?: return PermissionStatus.DENIED
        if (Build.VERSION.SDK_INT < 33) {
            return permissionStatus()
        }
        val current = permissionStatus()
        if (current == PermissionStatus.GRANTED) {
            return PermissionStatus.GRANTED
        }
        if (AndroidActivityRegistry.resolveActiveActivity() == null) {
            return current
        }
        val permManager = AndroidPermissionManagerImpl(ctx)
        return try {
            suspendCancellableCoroutine { cont ->
                permManager.requestPermission(PermissionId("notifications")) { status ->
                    if (cont.isActive) {
                        cont.resume(status)
                    }
                }
            }
        } finally {
            permManager.dispose()
        }
    }

    override fun ensureChannel(channel: LocalNotificationChannel) {
        lock.withLock {
            channels[channel.id] = channel
        }
        val ctx = resolveContext() ?: return
        ensurePlatformChannel(ctx, channel)
    }

    override fun showNotification(
        notification: LocalNotification,
        onInteraction: ((NotificationInteractionKind, NotificationInteractionEvent) -> Unit)?
    ) {
        val ctx = resolveContext()
            ?: throw NativeUninitializedException("AndroidNotificationsProvider", "showNotification")

        val resolvedChannel = lock.withLock {
            channels[notification.channelId] ?: LocalNotificationChannel(
                id = notification.channelId,
                name = notification.channelId
            )
        }
        ensurePlatformChannel(ctx, resolvedChannel)

        val notifyTag = notification.tag?.takeIf { it.isNotBlank() } ?: notification.id
        var replacedPrevId: String? = null
        lock.withLock {
            val explicitTag = notification.tag?.takeIf { it.isNotBlank() }
            if (explicitTag != null) {
                val prevId = activeIdByTag.put(explicitTag, notification.id)
                if (prevId != null && prevId != notification.id) {
                    activeTagById.remove(prevId)
                    replacedPrevId = prevId
                }
            }
            activeTagById[notification.id] = notifyTag
        }
        replacedPrevId?.let { prevId ->
            AndroidNotificationDispatcher.register(prevId, null)
        }

        val callbackToRegister: (NotificationInteractionKind, NotificationInteractionEvent) -> Unit =
            onInteraction ?: { kind, event ->
                NotificationsExtension.dispatchGlobalInteraction(kind, event)
            }
        AndroidNotificationDispatcher.register(notification.id, callbackToRegister)

        val payloadBundle = Bundle().apply {
            for ((k, v) in notification.payload) {
                putString(k, v)
            }
        }
        val flags = AndroidExtensionRuntimeBridge.defaultPendingIntentFlags()

        val clickIntent = buildReceiverIntent(
            context = ctx,
            action = AndroidNotificationActionReceiver.ACTION_CLICK,
            notificationId = notification.id,
            kind = NotificationInteractionKind.CLICKED,
            actionId = null,
            opensApp = true,
            payloadBundle = payloadBundle
        )
        val contentPendingIntent = PendingIntent.getBroadcast(
            ctx,
            requestCode(notification.id, "__click__"),
            clickIntent,
            flags
        )

        val deleteIntent = buildReceiverIntent(
            context = ctx,
            action = AndroidNotificationActionReceiver.ACTION_DISMISS,
            notificationId = notification.id,
            kind = NotificationInteractionKind.DISMISSED,
            actionId = null,
            opensApp = false,
            payloadBundle = payloadBundle
        )
        val deletePendingIntent = PendingIntent.getBroadcast(
            ctx,
            requestCode(notification.id, "__dismiss__"),
            deleteIntent,
            flags
        )

        val smallIconRes = AndroidExtensionRuntimeBridge.resolveSmallIconResource(
            context = ctx,
            iconHint = notification.icon?.flatName ?: notification.iconUrl
        )

        val priority = if (resolvedChannel.highImportance) {
            NotificationCompat.PRIORITY_HIGH
        } else {
            NotificationCompat.PRIORITY_DEFAULT
        }

        val builder = NotificationCompat.Builder(ctx, notification.channelId)
            .setSmallIcon(smallIconRes)
            .setContentTitle(notification.title)
            .setContentText(notification.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(notification.body))
            .setPriority(priority)
            .setSilent(notification.silent)
            .setOnlyAlertOnce(!notification.renotify)
            .setOngoing(notification.requireInteraction)
            .setAutoCancel(!notification.requireInteraction)
            .setContentIntent(contentPendingIntent)
            .setDeleteIntent(deletePendingIntent)
            .setWhen(notification.timestampEpochMs ?: System.currentTimeMillis())

        notification.groupKey?.takeIf { it.isNotBlank() }?.let { group ->
            builder.setGroup(group)
        }

        for (action in notification.actions) {
            val actionIntent = buildReceiverIntent(
                context = ctx,
                action = AndroidNotificationActionReceiver.ACTION_BUTTON,
                notificationId = notification.id,
                kind = NotificationInteractionKind.ACTION,
                actionId = action.id,
                opensApp = action.opensApp,
                payloadBundle = payloadBundle
            )
            val actionPendingIntent = PendingIntent.getBroadcast(
                ctx,
                requestCode(notification.id, "action:${action.id}"),
                actionIntent,
                flags
            )
            builder.addAction(
                NotificationCompat.Action.Builder(0, action.title, actionPendingIntent).build()
            )
        }

        NotificationManagerCompat.from(ctx).notify(notifyTag, LOCAL_NOTIFICATION_ID, builder.build())
    }

    override fun dismissNotification(notificationId: String) {
        val ctx = resolveContext()
            ?: throw NativeUninitializedException("AndroidNotificationsProvider", "dismissNotification")
        val tagToCancel = lock.withLock {
            val removedTag = activeTagById.remove(notificationId) ?: notificationId
            activeIdByTag.entries.removeAll { it.value == notificationId }
            removedTag
        }
        AndroidNotificationDispatcher.register(notificationId, null)
        NotificationManagerCompat.from(ctx).cancel(tagToCancel, LOCAL_NOTIFICATION_ID)
    }

    override fun dismissAllNotifications() {
        val snapshot = lock.withLock {
            val entries = activeTagById.entries.map { it.key to it.value }
            activeTagById.clear()
            activeIdByTag.clear()
            entries
        }
        val ctx = resolveContext() ?: return
        val nm = NotificationManagerCompat.from(ctx)
        for ((id, tag) in snapshot) {
            AndroidNotificationDispatcher.register(id, null)
            nm.cancel(tag, LOCAL_NOTIFICATION_ID)
        }
    }

    private fun ensurePlatformChannel(context: Context, channel: LocalNotificationChannel) {
        val importance = if (channel.highImportance) {
            NotificationManagerCompat.IMPORTANCE_HIGH
        } else {
            NotificationManagerCompat.IMPORTANCE_DEFAULT
        }
        AndroidExtensionRuntimeBridge.ensureNotificationChannel(
            context = context,
            channelId = channel.id,
            channelName = channel.name,
            description = channel.description,
            importance = importance,
            showBadge = channel.showBadge,
            enableVibration = channel.enableVibration
        )
    }

    private fun resolveContext(): Context? =
        AndroidExtensionRuntimeBridge.resolveApplicationContext()
            ?: AndroidActivityRegistry.resolveActiveActivity()
            ?: AndroidPreferenceStoreImpl.applicationContext
            ?: AndroidViewHandle.activeContext

    private fun buildReceiverIntent(
        context: Context,
        action: String,
        notificationId: String,
        kind: NotificationInteractionKind,
        actionId: String?,
        opensApp: Boolean,
        payloadBundle: Bundle
    ): Intent = Intent(context, AndroidNotificationActionReceiver::class.java).apply {
        this.action = action
        putExtra(AndroidNotificationActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        putExtra(AndroidNotificationActionReceiver.EXTRA_INTERACTION_KIND, kind.name)
        if (actionId != null) {
            putExtra(AndroidNotificationActionReceiver.EXTRA_ACTION_ID, actionId)
        }
        putExtra(AndroidNotificationActionReceiver.EXTRA_OPENS_APP, opensApp)
        putExtra(AndroidNotificationActionReceiver.EXTRA_PAYLOAD_BUNDLE, payloadBundle)
    }

    private fun requestCode(notificationId: String, discriminator: String): Int =
        (31 * notificationId.hashCode() + discriminator.hashCode()) xor 0x4C4F434C

    private companion object {
        const val POST_NOTIFICATIONS_PERMISSION: String = "android.permission.POST_NOTIFICATIONS"
        const val LOCAL_NOTIFICATION_ID: Int = 7501
    }
}
