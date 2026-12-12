package com.nexustools.genericui.ext.text2speech.linux

import com.nexustools.genericui.ext.text2speech.Text2Speech
import com.nexustools.genericui.ext.text2speech.Text2SpeechEngine
import com.nexustools.genericui.ext.text2speech.Text2SpeechRegistry

/**
 * Provider registering [LinuxText2SpeechImpl] with [Text2SpeechRegistry] on Linux.
 */
object LinuxText2SpeechProvider {
    fun register() {
        Text2SpeechRegistry.factory = { LinuxText2SpeechImpl() }
        Text2Speech.resetDefaultEngine()
    }

    fun createEngine(): Text2SpeechEngine {
        register()
        return Text2SpeechEngine(nativeImpl = LinuxText2SpeechImpl())
    }
}
