package com.nexustools.genericui.ext.speech2text

import com.nexustools.genericui.exception.GenericUiException

/**
 * Exception thrown when a speech-to-text recognition operation fails or receives invalid state/config.
 */
open class Speech2TextException(
    message: String,
    val errorCode: SpeechRecognitionErrorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
    cause: Throwable? = null
) : GenericUiException(message, cause)
