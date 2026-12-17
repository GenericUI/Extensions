package com.nexustools.genericui.ext.pushnotifications

import com.nexustools.genericui.enums.system.PermissionStatus
import platform.UIKit.UIApplication
import platform.UIKit.registerForRemoteNotifications
import platform.UIKit.unregisterForRemoteNotifications
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * iOS / iPadOS APNs implementation of [PushNotificationsProvider].
 */
object IosPushNotificationsProvider : PushNotificationsProvider {

    override fun isSupported(): Boolean = true

    override fun permissionStatus(): PermissionStatus =
        ApplePushNotificationsSupport.permissionStatus()

    override suspend fun requestPermissionAndRegister(): PushRegistration {
        ApplePushNotificationsSupport.requestAuthorization()
        val pending = ApplePushNotificationsSupport.beginPendingRegistration()
        dispatch_async(dispatch_get_main_queue()) {
            UIApplication.sharedApplication.registerForRemoteNotifications()
        }
        return pending.await()
    }

    override suspend fun getCurrentRegistration(): PushRegistration? =
        ApplePushNotificationsSupport.currentRegistration()

    override suspend fun unregister() {
        dispatch_async(dispatch_get_main_queue()) {
            UIApplication.sharedApplication.unregisterForRemoteNotifications()
        }
        ApplePushNotificationsSupport.clearRegistration()
    }

    override fun registerCategories(categories: List<PushNotificationCategory>) {
        ApplePushNotificationsSupport.registerCategories(categories)
    }
}
