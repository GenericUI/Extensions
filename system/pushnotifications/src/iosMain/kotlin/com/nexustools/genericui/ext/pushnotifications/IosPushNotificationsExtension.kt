package com.nexustools.genericui.ext.pushnotifications

import com.nexustools.genericui.ios.IosRemoteNotificationHooks
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationState

/**
 * iOS / iPadOS installer for `:extensions:system:pushnotifications`.
 *
 * Installs [IosPushNotificationsProvider], installs the `UNUserNotificationCenter` delegate,
 * and wires [IosRemoteNotificationHooks] callbacks (`onDidRegisterForRemoteNotifications`,
 * `onDidFailToRegisterForRemoteNotifications`, `onDidReceiveRemoteNotification`).
 */
object IosPushNotificationsExtension {

    fun install() {
        ApplePushNotificationsSupport.ensureDelegateInstalled()
        IosRemoteNotificationHooks.onDidRegisterForRemoteNotifications = { tokenBytes ->
            ApplePushNotificationsSupport.handleDeviceToken(tokenBytes)
        }
        IosRemoteNotificationHooks.onDidFailToRegisterForRemoteNotifications = { errorMessage ->
            ApplePushNotificationsSupport.handleRegistrationError(errorMessage)
        }
        IosRemoteNotificationHooks.onDidReceiveRemoteNotification = { userInfo, completionHandler ->
            val isForeground =
                UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateActive
            ApplePushNotificationsSupport.handleRemoteNotificationUserInfo(
                userInfo = userInfo,
                receivedInForeground = isForeground
            )
            completionHandler(true)
        }
        PushNotificationsExtension.install(IosPushNotificationsProvider)
    }
}
