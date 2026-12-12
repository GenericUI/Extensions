package com.nexustools.genericui.ext.pushnotifications

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException

/**
 * Honest fallback [PushNotificationsProvider] for platforms that do not support remote push
 * notifications (JVM desktop, Linux, Windows). Fails fast with [UnsupportedBackendCapabilityException]
 * on registration and unregistration attempts.
 */
object UnsupportedPushNotificationsProvider : PushNotificationsProvider {

    override fun isSupported(): Boolean = false

    override fun permissionStatus(): PermissionStatus = PermissionStatus.DENIED

    override suspend fun requestPermissionAndRegister(): PushRegistration {
        throw UnsupportedBackendCapabilityException(
            capability = "pushNotifications",
            backendName = currentBackendName(),
            message = "Remote push notifications are not supported on backend '${currentBackendName()}'."
        )
    }

    override suspend fun getCurrentRegistration(): PushRegistration? = null

    override suspend fun unregister() {
        throw UnsupportedBackendCapabilityException(
            capability = "pushNotifications",
            backendName = currentBackendName(),
            message = "Remote push notifications are not supported on backend '${currentBackendName()}'."
        )
    }

    override fun registerCategories(categories: List<PushNotificationCategory>) {
        // No-op when remote push notifications are unsupported on this platform.
    }

    private fun currentBackendName(): String =
        GenericUI.activeFactory?.backendTarget?.displayName ?: "Unknown"
}
