package com.nexustools.genericui.component.system

import com.nexustools.genericui.ext.mediacontrols.MediaControlAction
import com.nexustools.genericui.image.ImageSource

/**
 * Represents a transport or custom action button displayed in a [MediaNotification].
 */
data class MediaNotificationAction(
    val id: String,
    val title: String,
    val icon: ImageSource? = null,
    val showInCompactView: Boolean = true,
    val standardAction: MediaControlAction? = null
)
