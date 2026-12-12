package com.nexustools.genericui.ext.servicenotifications

import com.nexustools.genericui.enums.system.AppTarget

/**
 * Marks a [NotificationPoller] implementation for build-time discovery and automatic wiring into
 * [ServiceNotificationsExtension] by the GenericUI Gradle plugin on [targets].
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class MainNotificationPoller(
    vararg val targets: AppTarget = [AppTarget.COMMON]
)
