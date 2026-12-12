package com.nexustools.genericui.android

import android.app.Service
import com.nexustools.genericui.component.system.MediaNotification

/**
 * Android-specific host adapter binding a platform-neutral [MediaNotification] to an Android
 * foreground [Service].
 */
object AndroidMediaNotificationHost {
    fun attachToService(
        notification: MediaNotification,
        service: Service,
        notificationId: Int = notification.activeNotificationId,
        foregroundServiceType: Int? = null
    ): Boolean {
        val attached = (notification.internalNativeImpl() as? AndroidMediaNotificationImpl)
            ?.attachToService(service, notificationId, foregroundServiceType) == true
        if (attached) {
            notification.markForegroundAttached(notificationId)
        }
        return attached
    }
}
