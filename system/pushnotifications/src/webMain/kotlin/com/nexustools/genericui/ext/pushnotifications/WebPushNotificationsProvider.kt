package com.nexustools.genericui.ext.pushnotifications

import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Browser Web Push (`Notification` + `ServiceWorkerRegistration.pushManager`) implementation
 * of [PushNotificationsProvider].
 */
object WebPushNotificationsProvider : PushNotificationsProvider {

    private val lock = KNodePlatformLock()
    private val categoriesById = LinkedHashMap<String, PushNotificationCategory>()

    override fun isSupported(): Boolean = WebPushBridge.isPushSupported()

    override fun permissionStatus(): PermissionStatus {
        if (!isSupported()) {
            return PermissionStatus.DENIED
        }
        return when (WebPushBridge.getNotificationPermission().trim().lowercase()) {
            "granted" -> PermissionStatus.GRANTED
            "denied" -> PermissionStatus.DENIED
            "default", "prompt" -> PermissionStatus.PROMPT_REQUIRED
            else -> PermissionStatus.DENIED
        }
    }

    override suspend fun requestPermissionAndRegister(): PushRegistration {
        if (!isSupported()) {
            throw UnsupportedBackendCapabilityException(
                capability = "pushNotifications",
                backendName = BackendTarget.Web.displayName,
                message = "Web Push (ServiceWorker + PushManager + Notification) is not supported in this browser environment."
            )
        }
        val vapidKey = WebPushNotificationsExtension.vapidPublicKey?.trim()
        if (vapidKey.isNullOrEmpty()) {
            throw IllegalStateException(
                "WebPushNotificationsExtension.vapidPublicKey must be configured before subscribing to Web Push."
            )
        }

        val permission = suspendCancellableCoroutine<String> { cont ->
            WebPushBridge.requestNotificationPermission { resolved ->
                if (cont.isActive) {
                    cont.resume(resolved)
                }
            }
        }
        if (permission.trim().lowercase() != "granted") {
            throw IllegalStateException("Browser Notification permission was not granted (status=$permission).")
        }

        return suspendCancellableCoroutine { cont ->
            WebPushBridge.subscribeWebPush(
                vapidPublicKey = vapidKey,
                onSuccess = { endpoint, p256dh, auth ->
                    if (cont.isActive) {
                        cont.resume(
                            PushRegistration(
                                provider = PushProvider.WEB_PUSH,
                                token = endpoint,
                                environment = PushEnvironment.PRODUCTION,
                                webPushKeys = WebPushKeys(p256dh = p256dh, auth = auth)
                            )
                        )
                    }
                },
                onError = { err ->
                    if (cont.isActive) {
                        cont.resumeWithException(IllegalStateException(err))
                    }
                }
            )
        }
    }

    override suspend fun getCurrentRegistration(): PushRegistration? {
        if (!isSupported()) {
            return null
        }
        return suspendCancellableCoroutine { cont ->
            WebPushBridge.getCurrentSubscription(
                onResult = { endpoint, p256dh, auth ->
                    if (!cont.isActive) return@getCurrentSubscription
                    if (endpoint.isNullOrEmpty()) {
                        cont.resume(null)
                    } else {
                        cont.resume(
                            PushRegistration(
                                provider = PushProvider.WEB_PUSH,
                                token = endpoint,
                                environment = PushEnvironment.PRODUCTION,
                                webPushKeys = WebPushKeys(
                                    p256dh = p256dh.orEmpty(),
                                    auth = auth.orEmpty()
                                )
                            )
                        )
                    }
                },
                onError = { err ->
                    if (cont.isActive) {
                        cont.resumeWithException(IllegalStateException(err))
                    }
                }
            )
        }
    }

    override suspend fun unregister() {
        if (!isSupported()) {
            throw UnsupportedBackendCapabilityException(
                capability = "pushNotifications",
                backendName = BackendTarget.Web.displayName,
                message = "Web Push is not supported in this browser environment."
            )
        }
        suspendCancellableCoroutine<Unit> { cont ->
            WebPushBridge.unsubscribeWebPush(
                onResult = { _ ->
                    if (cont.isActive) {
                        cont.resume(Unit)
                    }
                },
                onError = { err ->
                    if (cont.isActive) {
                        cont.resumeWithException(IllegalStateException(err))
                    }
                }
            )
        }
    }

    override fun registerCategories(categories: List<PushNotificationCategory>) {
        lock.withLock {
            for (category in categories) {
                categoriesById[category.id] = category
            }
        }
    }

    fun registeredCategory(categoryId: String): PushNotificationCategory? =
        lock.withLock { categoriesById[categoryId] }
}
