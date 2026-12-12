package com.nexustools.genericui.ext.text2speech

import com.nexustools.genericui.exception.GenericUiException

/**
 * Exception thrown when a text-to-speech operation fails or receives invalid options.
 */
open class Text2SpeechException(
    message: String,
    val errorCode: Text2SpeechErrorCode = Text2SpeechErrorCode.ENGINE_FAILURE,
    cause: Throwable? = null
) : GenericUiException(message, cause)
