package com.nexustools.genericui.ext.text2speech

/**
 * Listener invoked when a [Text2SpeechEngine] emits speech lifecycle or boundary events.
 */
fun interface Text2SpeechListener {
    fun onText2SpeechEvent(event: Text2SpeechEvent)
}
