package com.nexustools.genericui.ext.notifications

internal expect object WebNotificationInterop {
    fun isNotificationApiAvailable(): Boolean
    fun getPermissionState(): String
    fun requestPermission(onResult: (String) -> Unit)
    fun showNotification(
        id: String,
        title: String,
        body: String,
        tag: String,
        iconUrl: String,
        badgeUrl: String,
        silent: Boolean,
        requireInteraction: Boolean,
        renotify: Boolean,
        dir: String,
        lang: String,
        channelId: String,
        actionsJson: String,
        onClicked: () -> Unit,
        onActionClicked: (String) -> Unit,
        onDismissed: () -> Unit,
        onError: (String) -> Unit
    ): Boolean
    fun dismissNotification(notificationId: String)
    fun dismissAllNotifications()
}
