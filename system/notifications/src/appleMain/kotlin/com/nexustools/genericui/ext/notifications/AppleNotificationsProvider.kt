@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.notifications

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.system.PermissionStatus
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSBundle
import platform.Foundation.NSFileManager
import platform.Foundation.NSSelectorFromString
import platform.Foundation.NSThread
import platform.Foundation.NSURL
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionBadge
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNAuthorizationStatusAuthorized
import platform.UserNotifications.UNAuthorizationStatusDenied
import platform.UserNotifications.UNAuthorizationStatusProvisional
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotification
import platform.UserNotifications.UNNotificationAction
import platform.UserNotifications.UNNotificationActionOptionForeground
import platform.UserNotifications.UNNotificationActionOptions
import platform.UserNotifications.UNNotificationAttachment
import platform.UserNotifications.UNNotificationCategory
import platform.UserNotifications.UNNotificationPresentationOptionBanner
import platform.UserNotifications.UNNotificationPresentationOptionList
import platform.UserNotifications.UNNotificationPresentationOptionSound
import platform.UserNotifications.UNNotificationPresentationOptions
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationResponse
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNUserNotificationCenter
import platform.UserNotifications.UNUserNotificationCenterDelegateProtocol
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.NSObject
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.darwin.dispatch_time
import kotlin.coroutines.resume

/**
 * Apple (`macOS`, `iOS`, `iPadOS`) [NotificationProvider] backed directly by `UNUserNotificationCenter`.
 *
 * Chains any pre-existing `UNUserNotificationCenter.delegate` (for example from PushNotifications)
 * so local and remote notifications coexist without clobbering each other.
 */
internal class AppleNotificationsProvider(
    private val defaultBackendTarget: BackendTarget = resolveAppleNotificationBackendTarget()
) : NotificationProvider {

    private data class TrackedNotification(
        val notification: LocalNotification,
        val callback: ((NotificationInteractionKind, NotificationInteractionEvent) -> Unit)?
    )

    private val lock = NotificationsLock()
    private val channels = LinkedHashMap<String, LocalNotificationChannel>()
    private val trackedById = LinkedHashMap<String, TrackedNotification>()
    private val activeIdByTag = LinkedHashMap<String, String>()
    private val categoriesById = LinkedHashMap<String, UNNotificationCategory>()

    private var cachedPermissionStatus: PermissionStatus = PermissionStatus.PROMPT_REQUIRED
    private var delegateInstalled: Boolean = false
    private var previousDelegate: UNUserNotificationCenterDelegateProtocol? = null
    private val delegate = CenterDelegate()

    override val isSupported: Boolean = true

    override val backendTarget: BackendTarget
        get() = GenericUI.activeFactory?.backendTarget ?: defaultBackendTarget

    private fun isBundleNotificationCenterAvailable(): Boolean =
        !NSBundle.mainBundle.bundleIdentifier.isNullOrBlank()

    private fun currentCenterOrNull(): UNUserNotificationCenter? =
        if (isBundleNotificationCenterAvailable()) {
            UNUserNotificationCenter.currentNotificationCenter()
        } else {
            null
        }

    override fun permissionStatus(): PermissionStatus {
        val center = currentCenterOrNull() ?: return PermissionStatus.DENIED
        if (!NSThread.isMainThread) {
            val semaphore = dispatch_semaphore_create(0)
            var resolved = lock.withLock { cachedPermissionStatus }
            center.getNotificationSettingsWithCompletionHandler { settings ->
                if (settings != null) {
                    resolved = mapAuthStatus(settings.authorizationStatus)
                    lock.withLock { cachedPermissionStatus = resolved }
                }
                dispatch_semaphore_signal(semaphore)
            }
            dispatch_semaphore_wait(semaphore, dispatch_time(DISPATCH_TIME_NOW, 500_000_000L))
            return resolved
        }
        center.getNotificationSettingsWithCompletionHandler { settings ->
            if (settings != null) {
                val mapped = mapAuthStatus(settings.authorizationStatus)
                lock.withLock { cachedPermissionStatus = mapped }
            }
        }
        return lock.withLock { cachedPermissionStatus }
    }

    override suspend fun requestPermission(): PermissionStatus {
        val center = currentCenterOrNull() ?: return PermissionStatus.DENIED
        ensureDelegateInstalled(center)
        val options = UNAuthorizationOptionAlert or UNAuthorizationOptionBadge or UNAuthorizationOptionSound
        return suspendCancellableCoroutine { cont ->
            center.requestAuthorizationWithOptions(options) { granted, _ ->
                if (granted) {
                    lock.withLock { cachedPermissionStatus = PermissionStatus.GRANTED }
                    if (cont.isActive) {
                        cont.resume(PermissionStatus.GRANTED)
                    }
                } else {
                    center.getNotificationSettingsWithCompletionHandler { settings ->
                        val resolved = if (settings != null) {
                            mapAuthStatus(settings.authorizationStatus)
                        } else {
                            PermissionStatus.DENIED
                        }
                        lock.withLock { cachedPermissionStatus = resolved }
                        if (cont.isActive) {
                            cont.resume(resolved)
                        }
                    }
                }
            }
        }
    }

    override fun ensureChannel(channel: LocalNotificationChannel) {
        lock.withLock {
            channels[channel.id] = channel
        }
    }

    override fun showNotification(
        notification: LocalNotification,
        onInteraction: ((NotificationInteractionKind, NotificationInteractionEvent) -> Unit)?
    ) {
        var replacedPrevId: String? = null
        val channel = lock.withLock {
            val tag = notification.tag?.takeIf { it.isNotBlank() }
            if (tag != null) {
                val prevId = activeIdByTag.put(tag, notification.id)
                if (prevId != null && prevId != notification.id) {
                    trackedById.remove(prevId)
                    replacedPrevId = prevId
                }
            }
            trackedById[notification.id] = TrackedNotification(notification, onInteraction)
            channels[notification.channelId]
        }

        val center = currentCenterOrNull() ?: return
        ensureDelegateInstalled(center)

        replacedPrevId?.let { oldId ->
            center.removePendingNotificationRequestsWithIdentifiers(listOf(oldId))
            center.removeDeliveredNotificationsWithIdentifiers(listOf(oldId))
        }

        val content = UNMutableNotificationContent()
        content.setTitle(notification.title)
        content.setBody(notification.body)
        val threadId = notification.groupKey?.takeIf { it.isNotBlank() } ?: notification.channelId
        content.setThreadIdentifier(threadId)

        if (!notification.silent) {
            content.setSound(UNNotificationSound.defaultSound)
        } else {
            content.setSound(null)
        }

        val userInfoMap = LinkedHashMap<Any?, Any?>()
        for ((k, v) in notification.payload) {
            userInfoMap[k] = v
        }
        userInfoMap[KEY_LOCAL_MARKER] = "1"
        userInfoMap[KEY_SILENT_MARKER] = if (notification.silent) "1" else "0"
        content.setUserInfo(userInfoMap)

        val iconSource = notification.iconUrl?.takeIf { it.isNotBlank() }
            ?: notification.icon?.getUrl()?.takeIf { it.isNotBlank() }
        if (iconSource != null) {
            val fileUrl = when {
                iconSource.startsWith("file://", ignoreCase = true) -> NSURL.URLWithString(iconSource)
                NSFileManager.defaultManager.fileExistsAtPath(iconSource) -> NSURL.fileURLWithPath(iconSource)
                else -> null
            }
            if (fileUrl != null) {
                val attachment = UNNotificationAttachment.attachmentWithIdentifier(
                    identifier = "${notification.id}_icon",
                    URL = fileUrl,
                    options = null,
                    error = null
                )
                if (attachment != null) {
                    content.setAttachments(listOf(attachment))
                }
            }
        }

        if (notification.actions.isNotEmpty()) {
            val categoryId = "genericui.local.${notification.channelId}.${notification.id}"
            val unActions = notification.actions.map { action ->
                var opts: UNNotificationActionOptions = 0uL
                if (action.opensApp) {
                    opts = opts or UNNotificationActionOptionForeground
                }
                UNNotificationAction.actionWithIdentifier(
                    identifier = action.id,
                    title = action.title,
                    options = opts
                )
            }
            val category = UNNotificationCategory.categoryWithIdentifier(
                identifier = categoryId,
                actions = unActions,
                intentIdentifiers = emptyList<Any>(),
                options = 0uL
            )
            val allCategories = lock.withLock {
                categoriesById[categoryId] = category
                categoriesById.values.toSet()
            }
            center.setNotificationCategories(allCategories)
            content.setCategoryIdentifier(categoryId)
        }

        val request = UNNotificationRequest.requestWithIdentifier(
            identifier = notification.id,
            content = content,
            trigger = null
        )
        center.addNotificationRequest(request) { _ -> }
    }

    override fun dismissNotification(notificationId: String) {
        lock.withLock {
            val removed = trackedById.remove(notificationId)
            val tag = removed?.notification?.tag?.takeIf { it.isNotBlank() }
            if (tag != null && activeIdByTag[tag] == notificationId) {
                activeIdByTag.remove(tag)
            }
        }
        val center = currentCenterOrNull() ?: return
        center.removePendingNotificationRequestsWithIdentifiers(listOf(notificationId))
        center.removeDeliveredNotificationsWithIdentifiers(listOf(notificationId))
    }

    override fun dismissAllNotifications() {
        val ids = lock.withLock {
            val snapshot = trackedById.keys.toList()
            trackedById.clear()
            activeIdByTag.clear()
            snapshot
        }
        val center = currentCenterOrNull() ?: return
        if (ids.isNotEmpty()) {
            center.removePendingNotificationRequestsWithIdentifiers(ids)
            center.removeDeliveredNotificationsWithIdentifiers(ids)
        }
        center.removeAllPendingNotificationRequests()
        center.removeAllDeliveredNotifications()
    }

    private fun ensureDelegateInstalled(center: UNUserNotificationCenter) {
        val shouldInstall = lock.withLock {
            if (delegateInstalled && center.delegate === delegate) {
                false
            } else {
                val existing = center.delegate
                if (existing != null && existing !== delegate) {
                    previousDelegate = existing
                }
                delegateInstalled = true
                true
            }
        }
        if (shouldInstall) {
            center.setDelegate(delegate)
        }
    }

    private fun mapAuthStatus(status: Long): PermissionStatus = when (status) {
        UNAuthorizationStatusAuthorized, UNAuthorizationStatusProvisional -> PermissionStatus.GRANTED
        UNAuthorizationStatusDenied -> PermissionStatus.PERMANENTLY_DENIED
        else -> PermissionStatus.PROMPT_REQUIRED
    }

    private fun extractPayload(userInfo: Map<Any?, *>?): Map<String, String> {
        if (userInfo == null) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for ((k, v) in userInfo) {
            val key = k?.toString() ?: continue
            if (key == KEY_LOCAL_MARKER || key == KEY_SILENT_MARKER || key == "aps") continue
            if (v != null) {
                out[key] = v.toString()
            }
        }
        return out
    }

    private inner class CenterDelegate : NSObject(), UNUserNotificationCenterDelegateProtocol {
        override fun userNotificationCenter(
            center: UNUserNotificationCenter,
            willPresentNotification: UNNotification,
            withCompletionHandler: (UNNotificationPresentationOptions) -> Unit
        ) {
            val request = willPresentNotification.request
            val userInfo = request.content.userInfo
            val isLocal = lock.withLock { trackedById.containsKey(request.identifier) } ||
                userInfo[KEY_LOCAL_MARKER]?.toString() == "1"

            if (!isLocal) {
                val prev = lock.withLock { previousDelegate }
                val prevNs = prev as? NSObject
                if (prev != null && prevNs?.respondsToSelector(SEL_WILL_PRESENT) == true) {
                    prev.userNotificationCenter(
                        center,
                        willPresentNotification = willPresentNotification,
                        withCompletionHandler = withCompletionHandler
                    )
                    return
                }
            }

            val isSilent = userInfo[KEY_SILENT_MARKER]?.toString() == "1"
            val opts = if (isSilent) {
                UNNotificationPresentationOptionBanner or UNNotificationPresentationOptionList
            } else {
                UNNotificationPresentationOptionBanner or
                    UNNotificationPresentationOptionList or
                    UNNotificationPresentationOptionSound
            }
            withCompletionHandler(opts)
        }

        override fun userNotificationCenter(
            center: UNUserNotificationCenter,
            didReceiveNotificationResponse: UNNotificationResponse,
            withCompletionHandler: () -> Unit
        ) {
            val request = didReceiveNotificationResponse.notification.request
            val notifId = request.identifier
            val userInfo = request.content.userInfo
            val tracked = lock.withLock { trackedById[notifId] }
            val isLocal = tracked != null || userInfo[KEY_LOCAL_MARKER]?.toString() == "1"

            if (!isLocal) {
                val prev = lock.withLock { previousDelegate }
                val prevNs = prev as? NSObject
                if (prev != null && prevNs?.respondsToSelector(SEL_DID_RECEIVE) == true) {
                    prev.userNotificationCenter(
                        center,
                        didReceiveNotificationResponse = didReceiveNotificationResponse,
                        withCompletionHandler = withCompletionHandler
                    )
                    return
                }
                withCompletionHandler()
                return
            }

            val rawAction = didReceiveNotificationResponse.actionIdentifier
            val (kind, resolvedActionId) = when (rawAction) {
                APPLE_DISMISS_ACTION_ID -> NotificationInteractionKind.DISMISSED to null
                APPLE_DEFAULT_ACTION_ID -> NotificationInteractionKind.CLICKED to null
                else -> NotificationInteractionKind.ACTION to rawAction
            }
            if (kind == NotificationInteractionKind.DISMISSED) {
                lock.withLock {
                    val removed = trackedById.remove(notifId)
                    val tag = removed?.notification?.tag?.takeIf { it.isNotBlank() }
                    if (tag != null && activeIdByTag[tag] == notifId) {
                        activeIdByTag.remove(tag)
                    }
                }
            }
            val event = NotificationInteractionEvent(
                notificationId = notifId,
                actionId = resolvedActionId,
                payload = tracked?.notification?.payload ?: extractPayload(userInfo)
            )
            val callback = tracked?.callback
            if (callback != null) {
                callback(kind, event)
            } else {
                NotificationsExtension.dispatchGlobalInteraction(kind, event)
            }
            withCompletionHandler()
        }
    }

    private companion object {
        const val KEY_LOCAL_MARKER = "__genericuiLocal"
        const val KEY_SILENT_MARKER = "__genericuiSilent"
        const val APPLE_DEFAULT_ACTION_ID = "com.apple.UNNotificationDefaultActionIdentifier"
        const val APPLE_DISMISS_ACTION_ID = "com.apple.UNNotificationDismissActionIdentifier"
        val SEL_WILL_PRESENT = NSSelectorFromString("userNotificationCenter:willPresentNotification:withCompletionHandler:")
        val SEL_DID_RECEIVE = NSSelectorFromString("userNotificationCenter:didReceiveNotificationResponse:withCompletionHandler:")
    }
}
