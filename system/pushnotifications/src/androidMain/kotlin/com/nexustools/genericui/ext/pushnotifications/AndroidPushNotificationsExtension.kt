package com.nexustools.genericui.ext.pushnotifications

/**
 * Android installer for `:extensions:system:pushnotifications`.
 *
 * Installs [AndroidPushNotificationsProvider] into [PushNotificationsExtension].
 */
object AndroidPushNotificationsExtension {

    fun install() {
        PushNotificationsExtension.install(AndroidPushNotificationsProvider)
    }
}
