package com.nexustools.genericui.ext.text2speech.ios

import com.nexustools.genericui.ext.text2speech.Text2Speech
import com.nexustools.genericui.ext.text2speech.Text2SpeechEngine
import com.nexustools.genericui.ext.text2speech.Text2SpeechRegistry

/**
 * Provider registering [IosText2SpeechImpl] with [Text2SpeechRegistry] on iOS/iPadOS.
 */
object IosText2SpeechProvider {
    fun register() {
        Text2SpeechRegistry.factory = { IosText2SpeechImpl() }
        Text2Speech.resetDefaultEngine()
    }

    fun createEngine(): Text2SpeechEngine {
        register()
        return Text2SpeechEngine(nativeImpl = IosText2SpeechImpl())
    }
}
