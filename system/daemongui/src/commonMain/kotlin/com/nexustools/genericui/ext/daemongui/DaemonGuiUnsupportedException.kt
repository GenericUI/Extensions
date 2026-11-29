package com.nexustools.genericui.ext.daemongui

/**
 * Base exception for unsupported or invalid `daemongui` operations.
 */
open class DaemonGuiUnsupportedException(
    message: String,
    cause: Throwable? = null
) : RuntimeException(message, cause)
