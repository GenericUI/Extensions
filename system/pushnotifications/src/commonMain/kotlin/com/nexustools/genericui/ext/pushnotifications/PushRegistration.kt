package com.nexustools.genericui.ext.pushnotifications

/**
 * Active push notification registration token and metadata returned by [PushNotifications].
 */
data class PushRegistration(
    val provider: PushProvider,
    val token: String,
    val environment: PushEnvironment = PushEnvironment.PRODUCTION,
    val webPushKeys: WebPushKeys? = null
)
