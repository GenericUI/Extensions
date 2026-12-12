package com.nexustools.genericui.ext.pushnotifications

import com.nexustools.genericui.enums.system.PermissionStatus

/**
 * Platform-specific push notification backend contract installed into [PushNotificationsExtension].
 */
interface PushNotificationsProvider {
    fun isSupported(): Boolean
    fun permissionStatus(): PermissionStatus
    suspend fun requestPermissionAndRegister(): PushRegistration
    suspend fun getCurrentRegistration(): PushRegistration?
    suspend fun unregister()
    fun registerCategories(categories: List<PushNotificationCategory>)
}
