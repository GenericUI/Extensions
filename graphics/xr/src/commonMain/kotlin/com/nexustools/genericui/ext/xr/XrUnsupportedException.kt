package com.nexustools.genericui.ext.xr

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException

/**
 * Thrown when an XR mode, reference space, or runtime operation is unsupported or unavailable on
 * the active platform backend, mapping cleanly to WebXR `DOMException` names such as
 * `NotSupportedError`, `NotAllowedError`, or `InvalidStateError`.
 */
class XrUnsupportedException(
    backendName: String,
    message: String,
    val domErrorName: String = "NotSupportedError",
    cause: Throwable? = null
) : UnsupportedBackendCapabilityException(
    capability = "xr",
    backendName = backendName,
    message = message,
    cause = cause
)
