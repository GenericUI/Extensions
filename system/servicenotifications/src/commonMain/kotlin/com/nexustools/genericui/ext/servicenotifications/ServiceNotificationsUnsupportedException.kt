package com.nexustools.genericui.ext.servicenotifications

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException

/**
 * Thrown when background polling notifications are invoked on an unsupported platform
 * (such as iOS and iPadOS, where Service Workers are unsupported and never simulated).
 */
open class ServiceNotificationsUnsupportedException(
    backendName: String,
    message: String = "Service polling notifications are not supported on backend '$backendName'.",
    cause: Throwable? = null
) : UnsupportedBackendCapabilityException("servicenotifications", backendName, message, cause)
