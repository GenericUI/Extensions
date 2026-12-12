package com.nexustools.genericui.ext.speech2text

/**
 * Listener receiving [SpeechRecognitionEvent] callbacks from a [SpeechRecognizer] or [Speech2TextProvider].
 */
fun interface Speech2TextListener {
    fun onSpeechRecognitionEvent(event: SpeechRecognitionEvent)
}
