package com.nexustools.genericui.ext.text2speech.windows

import com.nexustools.genericui.ext.text2speech.SpeechOptions
import com.nexustools.genericui.ext.text2speech.SpeechStatus
import com.nexustools.genericui.ext.text2speech.SpeechUtteranceStatus
import com.nexustools.genericui.ext.text2speech.Text2SpeechRegistry
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@JestSuite
val windowsSapiText2SpeechSuite: JestSuiteNode = jestSuite("WindowsSapiText2SpeechTest") {
    afterEach {
        Text2SpeechRegistry.resetToPlatformDefault()
    }

    it("supports live Win32 COM SAPI voices, defaults, pause/resume, stop, and default restoration", timeoutMs = 15_000L) {
        val engine = WindowsText2SpeechProvider.createEngine()
        val impl = engine.nativeImpl as WindowsText2SpeechImpl
        try {
            expect(engine.isSupported).toBe(true)
            expect(engine.capabilities.isSupported).toBe(true)
            expect(engine.capabilities.obeysSystemDefaults).toBe(true)
            expect(engine.capabilities.supportsPauseResume).toBe(true)

            val voices = engine.listVoices()
            expect(voices.isNotEmpty()).toBe(true)
            val defVoice = engine.defaultVoice()
            expect(defVoice).toBeNotNull()

            val defaults = engine.defaultSettings()
            expect(defaults.defaultVoiceId).toBeNotNull()
            expect(defaults.rate > 0f).toBe(true)
            expect(defaults.volume in 0f..1f).toBe(true)

            // Speak silently with custom rate/volume and stop after pause/resume cycle
            val h1 = engine.speak(
                "Windows SAPI asynchronous synthesis pause and resume verification test",
                SpeechOptions(rate = 1.5f, volume = 0.0f)
            )
            delay(60L)
            engine.pause()
            delay(40L)
            engine.resume()
            delay(40L)
            engine.stop()
            val status1 = h1.awaitCompletion()
            expect(
                status1 == SpeechUtteranceStatus.CANCELLED || status1 == SpeechUtteranceStatus.COMPLETED
            ).toBe(true)
            expect(engine.status).toEqual(SpeechStatus.IDLE)

            // Speak with all-null SpeechOptions and confirm SAPI defaults are restored
            val h2 = engine.speak("Restored", SpeechOptions())
            delay(40L)
            engine.stop()
            val status2 = h2.awaitCompletion()
            expect(
                status2 == SpeechUtteranceStatus.CANCELLED || status2 == SpeechUtteranceStatus.COMPLETED
            ).toBe(true)
            expect(impl.lastAppliedVoiceId()).toEqual(defaults.defaultVoiceId)
            expect(impl.lastAppliedVolume()).toEqual((defaults.volume * 100f).roundToInt())
        } finally {
            engine.dispose()
        }
    }
}
