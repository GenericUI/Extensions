package com.nexustools.genericui.ext.pushnotifications

/**
 * Underlying native push notification transport backing a [PushRegistration].
 */
enum class PushProvider {
    APNS,
    FCM,
    WEB_PUSH
}
