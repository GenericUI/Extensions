package com.nexustools.genericui.ext.pushnotifications

/**
 * Normalized remote push notification payload delivered to foreground listeners or [PushBackgroundHandler].
 */
data class PushMessage(
    val messageId: String?,
    val title: String?,
    val body: String?,
    val data: Map<String, String>,
    val receivedInForeground: Boolean,
    val categoryId: String? = null
)
