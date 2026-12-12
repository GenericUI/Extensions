package com.nexustools.genericui.ext.pushnotifications

/**
 * ECDH public key (`p256dh`) and authentication secret (`auth`) for Web Push subscriptions.
 */
data class WebPushKeys(
    val p256dh: String,
    val auth: String
)
