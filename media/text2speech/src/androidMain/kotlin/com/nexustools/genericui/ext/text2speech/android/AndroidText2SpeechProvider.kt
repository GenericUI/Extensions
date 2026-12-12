package com.nexustools.genericui.ext.text2speech.android

import com.nexustools.genericui.ext.text2speech.Text2Speech
import com.nexustools.genericui.ext.text2speech.Text2SpeechEngine
import com.nexustools.genericui.ext.text2speech.Text2SpeechRegistry

/**
 * Provider registering [AndroidText2SpeechImpl] with [Text2SpeechRegistry] on Android.
 */
object AndroidText2SpeechProvider {
    fun register() {
        Text2SpeechRegistry.factory = { AndroidText2SpeechImpl() }
        Text2Speech.resetDefaultEngine()
    }

    fun createEngine(): Text2SpeechEngine {
        register()
        return Text2SpeechEngine(nativeImpl = AndroidText2SpeechImpl())
    }
}
