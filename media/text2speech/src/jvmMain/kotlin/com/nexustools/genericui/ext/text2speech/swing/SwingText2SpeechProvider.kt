package com.nexustools.genericui.ext.text2speech.swing

import com.nexustools.genericui.ext.text2speech.Text2Speech
import com.nexustools.genericui.ext.text2speech.Text2SpeechEngine
import com.nexustools.genericui.ext.text2speech.Text2SpeechRegistry

/**
 * Provider registering [SwingText2SpeechImpl] with [Text2SpeechRegistry] on JVM Swing.
 */
object SwingText2SpeechProvider {
    fun register() {
        Text2SpeechRegistry.factory = { SwingText2SpeechImpl() }
        Text2Speech.resetDefaultEngine()
    }

    fun createEngine(): Text2SpeechEngine {
        register()
        return Text2SpeechEngine(nativeImpl = SwingText2SpeechImpl())
    }
}
