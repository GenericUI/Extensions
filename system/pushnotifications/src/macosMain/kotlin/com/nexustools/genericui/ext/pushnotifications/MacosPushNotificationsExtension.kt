@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.nexustools.genericui.ext.pushnotifications

import platform.AppKit.NSApplication
import platform.AppKit.NSApplicationDelegateProtocol
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.darwin.NSObject

/**
 * macOS installer for `:extensions:system:pushnotifications`.
 *
 * Installs [MacosPushNotificationsProvider], installs the `UNUserNotificationCenter` delegate,
 * and registers an `NSApplicationDelegateProtocol` receiver if none is currently assigned on
 * [NSApplication.sharedApplication].
 */
object MacosPushNotificationsExtension {

    private val appDelegate = MacosRemoteNotificationDelegate()

    fun install() {
        ApplePushNotificationsSupport.ensureDelegateInstalled()
        if (NSApplication.sharedApplication.delegate == null) {
            NSApplication.sharedApplication.setDelegate(appDelegate)
        }
        PushNotificationsExtension.install(MacosPushNotificationsProvider)
    }

    private class MacosRemoteNotificationDelegate : NSObject(), NSApplicationDelegateProtocol {
        override fun application(
            application: NSApplication,
            didRegisterForRemoteNotificationsWithDeviceToken: NSData
        ) {
            ApplePushNotificationsSupport.handleDeviceToken(didRegisterForRemoteNotificationsWithDeviceToken)
        }

        override fun application(
            application: NSApplication,
            didFailToRegisterForRemoteNotificationsWithError: NSError
        ) {
            ApplePushNotificationsSupport.handleRegistrationError(
                didFailToRegisterForRemoteNotificationsWithError.localizedDescription
            )
        }

        override fun application(
            application: NSApplication,
            didReceiveRemoteNotification: Map<Any?, *>
        ) {
            val isActive = application.isActive()
            ApplePushNotificationsSupport.handleRemoteNotificationUserInfo(
                userInfo = didReceiveRemoteNotification,
                receivedInForeground = isActive
            )
        }
    }
}
