package com.nexustools.genericui.ext.text2speech.web

import com.nexustools.genericui.ext.text2speech.Text2Speech
import com.nexustools.genericui.ext.text2speech.Text2SpeechEngine
import com.nexustools.genericui.ext.text2speech.Text2SpeechRegistry

/**
 * Provider registering [WebText2SpeechImpl] with [Text2SpeechRegistry] on Web (`js` / `wasmJs`).
 */
object WebText2SpeechProvider {
    fun register() {
        Text2SpeechRegistry.factory = { WebText2SpeechImpl() }
        Text2Speech.resetDefaultEngine()
    }

    fun createEngine(): Text2SpeechEngine {
        register()
        return Text2SpeechEngine(nativeImpl = WebText2SpeechImpl())
    }
}
