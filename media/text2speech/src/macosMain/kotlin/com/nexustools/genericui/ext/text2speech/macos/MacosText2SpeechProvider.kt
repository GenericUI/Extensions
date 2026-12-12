package com.nexustools.genericui.ext.text2speech.macos

import com.nexustools.genericui.ext.text2speech.Text2Speech
import com.nexustools.genericui.ext.text2speech.Text2SpeechEngine
import com.nexustools.genericui.ext.text2speech.Text2SpeechRegistry

/**
 * Provider registering [MacosText2SpeechImpl] with [Text2SpeechRegistry] on macOS (`macosArm64`).
 */
object MacosText2SpeechProvider {
    fun register() {
        Text2SpeechRegistry.factory = { MacosText2SpeechImpl() }
        Text2Speech.resetDefaultEngine()
    }

    fun createEngine(): Text2SpeechEngine {
        register()
        return Text2SpeechEngine(nativeImpl = MacosText2SpeechImpl())
    }
}
