package com.nexustools.genericui.ext.payments

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException

/**
 * Typed exception thrown when a Payment Request operation is unsupported, invalid, or aborted.
 */
open class PaymentsUnsupportedException(
    val errorName: String = NOT_SUPPORTED_ERROR,
    backendName: String = "payments",
    message: String = "Payment operation failed ($errorName) on '$backendName'.",
    cause: Throwable? = null
) : UnsupportedBackendCapabilityException(
    capability = "payments",
    backendName = backendName,
    message = message,
    cause = cause
) {
    companion object {
        const val NOT_SUPPORTED_ERROR: String = "NotSupportedError"
        const val ABORT_ERROR: String = "AbortError"
        const val INVALID_STATE_ERROR: String = "InvalidStateError"
        const val NOT_ALLOWED_ERROR: String = "NotAllowedError"
        const val SECURITY_ERROR: String = "SecurityError"
        const val TYPE_ERROR: String = "TypeError"
        const val RANGE_ERROR: String = "RangeError"
        const val UNKNOWN_ERROR: String = "UnknownError"
    }
}
