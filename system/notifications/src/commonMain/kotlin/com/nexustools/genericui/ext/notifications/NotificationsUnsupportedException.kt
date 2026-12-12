package com.nexustools.genericui.ext.notifications

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException

/**
 * Thrown when local notifications are invoked on a backend or runtime environment where native
 * notification delivery is unavailable (for example headless Swing or browsers without `Notification`).
 */
open class NotificationsUnsupportedException(
    backendName: String,
    message: String = "Notifications are not supported on backend '$backendName'.",
    cause: Throwable? = null
) : UnsupportedBackendCapabilityException("notifications", backendName, message, cause)
