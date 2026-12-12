package com.nexustools.genericui.ext.text2speech.android

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.ext.text2speech.SpeechOptions
import com.nexustools.genericui.ext.text2speech.SpeechStatus
import com.nexustools.genericui.ext.text2speech.Text2Speech
import com.nexustools.genericui.ext.text2speech.Text2SpeechEngine
import com.nexustools.genericui.ext.text2speech.Text2SpeechErrorCode
import com.nexustools.genericui.ext.text2speech.Text2SpeechException
import com.nexustools.genericui.ext.text2speech.Text2SpeechRegistry
import com.nexustools.genericui.ext.text2speech.Text2SpeechUnsupportedException
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private inline fun expectUnsupportedCapability(
    expectedCapability: String? = null,
    block: () -> Unit
) {
    var caught: Throwable? = null
    try {
        block()
    } catch (t: Throwable) {
        caught = t
    }
    val ex = caught as? UnsupportedBackendCapabilityException
        ?: throw AssertionError("Expected UnsupportedBackendCapabilityException but caught: $caught")
    if (expectedCapability != null) {
        expect(ex.capability).toEqual(expectedCapability)
    }
}

@JestSuite
val androidText2SpeechSuite: JestSuiteNode = jestSuite("AndroidText2SpeechTest") {
    afterEach {
        Text2SpeechRegistry.resetToPlatformDefault()
    }

    it("fails fast with UnsupportedBackendCapabilityException when Android Context is unavailable") {
        AndroidText2SpeechProvider.register()
        expect(Text2Speech.capabilities().backendId).toEqual("android-tts")
        expect(Text2Speech.isSupported()).toBe(false)

        val impl = AndroidText2SpeechImpl(contextProvider = { null })
        val engine = Text2SpeechEngine(impl)
        try {
            expect(engine.isSupported).toBe(false)
            expect(engine.capabilities.isSupported).toBe(false)
            expect(engine.capabilities.backendId).toEqual("android-tts")
            expect(engine.capabilities.supportsPauseResume).toBe(false)
            expect(engine.capabilities.unavailableReason).toEqual("Android Context is unavailable.")
            expect(engine.status).toEqual(SpeechStatus.UNSUPPORTED)

            expectUnsupportedCapability("text2speech") { engine.speak("Hello Android") }
            expectUnsupportedCapability("text2speech") { engine.pause() }
            expectUnsupportedCapability("text2speech") { engine.resume() }
            expectUnsupportedCapability("text2speech") { engine.stop() }
            expectUnsupportedCapability("text2speech") { engine.listVoices() }
            expectUnsupportedCapability("text2speech") { engine.defaultVoice() }
            expectUnsupportedCapability("text2speech") { engine.defaultSettings() }

            expectUnsupportedCapability("text2speech.pause") { impl.pause() }
            expectUnsupportedCapability("text2speech.resume") { impl.resume() }
            expectUnsupportedCapability("text2speech") { impl.cancelUtterance("utt-1") }
        } finally {
            engine.dispose()
        }
        expect(engine.isDisposed).toBe(true)
        expect(impl.isDisposed).toBe(true)

        var disposedError: Text2SpeechException? = null
        try {
            engine.speak("After dispose", SpeechOptions())
        } catch (e: Text2SpeechException) {
            disposedError = e
        }
        expect(disposedError?.errorCode).toEqual(Text2SpeechErrorCode.DISPOSED)
    }

    it("AndroidText2SpeechProvider.createEngine probes cleanly without throwing when no Android Context is active") {
        val engine = AndroidText2SpeechProvider.createEngine()
        try {
            expect(engine.capabilities.backendId).toEqual("android-tts")
            expect(engine.isSupported).toBe(false)
            var threwUnsupported = false
            try {
                engine.speak("No context")
            } catch (_: Text2SpeechUnsupportedException) {
                threwUnsupported = true
            }
            expect(threwUnsupported).toBe(true)
        } finally {
            engine.dispose()
        }
    }
}
