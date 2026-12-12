package com.nexustools.genericui.ext.capture

import com.nexustools.genericui.exception.GenericUiException

/**
 * Typed exception thrown by `:extensions:media:capture` operations, carrying a W3C-aligned
 * [errorName] (`NotFoundError`, `NotAllowedError`, `NotSupportedError`, `OverconstrainedError`,
 * `InvalidStateError`, `NotReadableError`, or `AbortError`).
 */
open class MediaCaptureException(
    val errorName: String,
    message: String,
    val constraintName: String? = null,
    cause: Throwable? = null
) : GenericUiException(message, cause) {
    companion object {
        const val NOT_FOUND_ERROR: String = "NotFoundError"
        const val NOT_ALLOWED_ERROR: String = "NotAllowedError"
        const val NOT_SUPPORTED_ERROR: String = "NotSupportedError"
        const val OVERCONSTRAINED_ERROR: String = "OverconstrainedError"
        const val INVALID_STATE_ERROR: String = "InvalidStateError"
        const val NOT_READABLE_ERROR: String = "NotReadableError"
        const val ABORT_ERROR: String = "AbortError"

        fun notFound(message: String, cause: Throwable? = null): MediaCaptureException =
            MediaCaptureException(NOT_FOUND_ERROR, message, cause = cause)

        fun notAllowed(message: String, cause: Throwable? = null): MediaCaptureException =
            MediaCaptureException(NOT_ALLOWED_ERROR, message, cause = cause)

        fun notSupported(message: String, cause: Throwable? = null): MediaCaptureException =
            MediaCaptureException(NOT_SUPPORTED_ERROR, message, cause = cause)

        fun overconstrained(constraintName: String, message: String, cause: Throwable? = null): MediaCaptureException =
            MediaCaptureException(OVERCONSTRAINED_ERROR, message, constraintName = constraintName, cause = cause)

        fun invalidState(message: String, cause: Throwable? = null): MediaCaptureException =
            MediaCaptureException(INVALID_STATE_ERROR, message, cause = cause)

        fun notReadable(message: String, cause: Throwable? = null): MediaCaptureException =
            MediaCaptureException(NOT_READABLE_ERROR, message, cause = cause)
    }
}
