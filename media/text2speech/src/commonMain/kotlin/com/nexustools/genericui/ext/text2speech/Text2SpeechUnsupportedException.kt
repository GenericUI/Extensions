package com.nexustools.genericui.ext.text2speech

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException

/**
 * Thrown when text-to-speech is invoked on a backend or runtime environment without TTS support.
 */
open class Text2SpeechUnsupportedException(
    capability: String = "text2speech",
    backendName: String,
    message: String = "Capability '$capability' is not supported on backend '$backendName'.",
    cause: Throwable? = null
) : UnsupportedBackendCapabilityException(capability, backendName, message, cause)
