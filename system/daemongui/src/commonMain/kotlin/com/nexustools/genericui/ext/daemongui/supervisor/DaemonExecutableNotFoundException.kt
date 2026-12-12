package com.nexustools.genericui.ext.daemongui.supervisor

import com.nexustools.genericui.exception.GenericUiException

/**
 * Thrown when a co-bundled daemon bundle descriptor or executable/main-class cannot be located.
 */
class DaemonExecutableNotFoundException(
    message: String,
    cause: Throwable? = null
) : GenericUiException(message, cause)
