package com.nexustools.genericui.ext.pushnotifications

import com.nexustools.genericui.enums.system.PermissionStatus
import platform.AppKit.NSApplication
import platform.AppKit.registerForRemoteNotifications
import platform.AppKit.unregisterForRemoteNotifications
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * macOS AppKit APNs implementation of [PushNotificationsProvider].
 */
object MacosPushNotificationsProvider : PushNotificationsProvider {

    override fun isSupported(): Boolean = true

    override fun permissionStatus(): PermissionStatus =
        ApplePushNotificationsSupport.permissionStatus()

    override suspend fun requestPermissionAndRegister(): PushRegistration {
        ApplePushNotificationsSupport.requestAuthorization()
        val pending = ApplePushNotificationsSupport.beginPendingRegistration()
        dispatch_async(dispatch_get_main_queue()) {
            NSApplication.sharedApplication.registerForRemoteNotifications()
        }
        return pending.await()
    }

    override suspend fun getCurrentRegistration(): PushRegistration? =
        ApplePushNotificationsSupport.currentRegistration()

    override suspend fun unregister() {
        dispatch_async(dispatch_get_main_queue()) {
            NSApplication.sharedApplication.unregisterForRemoteNotifications()
        }
        ApplePushNotificationsSupport.clearRegistration()
    }

    override fun registerCategories(categories: List<PushNotificationCategory>) {
        ApplePushNotificationsSupport.registerCategories(categories)
    }
}
