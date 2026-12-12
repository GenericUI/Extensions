package com.nexustools.genericui.ext.text2speech.windows

import com.nexustools.genericui.ext.text2speech.Text2Speech
import com.nexustools.genericui.ext.text2speech.Text2SpeechEngine
import com.nexustools.genericui.ext.text2speech.Text2SpeechRegistry

/**
 * Provider registering [WindowsText2SpeechImpl] with [Text2SpeechRegistry] on Windows (`mingwX64`).
 */
object WindowsText2SpeechProvider {
    fun register() {
        Text2SpeechRegistry.factory = { WindowsText2SpeechImpl() }
        Text2Speech.resetDefaultEngine()
    }

    fun createEngine(): Text2SpeechEngine {
        register()
        return Text2SpeechEngine(nativeImpl = WindowsText2SpeechImpl())
    }
}
