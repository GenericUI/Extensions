package com.nexustools.genericui.ext.speech2text.jvm

import com.nexustools.genericui.ext.speech2text.Speech2TextExtension
import com.nexustools.genericui.ext.speech2text.Speech2TextListener
import com.nexustools.genericui.ext.speech2text.Speech2TextProvider
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionConfig
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionErrorCode
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEvent
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEventKind
import com.nexustools.genericui.ext.speech2text.SpeechRecognizer
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout

@JestSuite
val wave8JvmSpeech2TextSuite: JestSuiteNode = jestSuite("Wave8JvmSpeech2TextTest") {

    afterEach {
        Speech2TextExtension.resetForTesting()
    }

    it("covers JvmWindowsSpeech2TextDriver, JvmLinuxSpeech2TextDriver, and JvmMacosSpeech2TextDriver FFM host guards", timeoutMs = 15_000L) {
        val linuxDriver = JvmLinuxSpeech2TextDriver()
        expect(linuxDriver.backendId).toEqual("jvm-linux-native")
        expect(linuxDriver.isSupported).toBe(false)
        expect(linuxDriver.supportedLanguages()).toEqual(emptyList<String>())
        linuxDriver.dispose()

        val macDriver = JvmMacosSpeech2TextDriver()
        expect(macDriver.backendId).toEqual("jvm-macos-speech")
        macDriver.dispose()
        expect(macDriver.isSupported).toBe(false)

        val winDriver = JvmWindowsSpeech2TextDriver()
        expect(winDriver.backendId).toEqual("jvm-windows-sapi5")
        winDriver.dispose()
        expect(winDriver.isSupported).toBe(false)

        val disposedDone = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val disposedEvents = ArrayList<SpeechRecognitionEvent>()
        winDriver.start("win-disposed", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            disposedEvents.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !disposedDone.isCompleted) {
                disposedDone.complete(disposedEvents.toList())
            }
        })
        val disposedRes = withTimeout(5_000L) { disposedDone.await() }
        expect(disposedRes[0].errorCode).toEqual(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
        expect(disposedRes.last().kind).toEqual(SpeechRecognitionEventKind.END)
    }

    it("covers SpeechRecognizer abort-throw on dispose/reset and Speech2TextProvider defaults", timeoutMs = 15_000L) {
        val defaultImplProvider = object : Speech2TextProvider {
            override val isSupported: Boolean = true
            override val backendId: String = "default-impl"
            override val unavailableReason: String? = null
            override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {}
            override fun stop(sessionId: String) {}
            override fun abort(sessionId: String) {}
        }
        expect(defaultImplProvider.supportedLanguages()).toEqual(emptyList<String>())
        defaultImplProvider.dispose()

        val abortThrowsProvider = object : Speech2TextProvider {
            override val isSupported: Boolean = true
            override val backendId: String = "abort-throws"
            override val unavailableReason: String? = null
            override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.START))
            }
            override fun stop(sessionId: String) {}
            override fun abort(sessionId: String) {
                throw IllegalStateException("abort failed")
            }
        }
        val rec = SpeechRecognizer(injectedProvider = abortThrowsProvider)
        rec.start()
        rec.dispose()
        expect(rec.isDisposed).toBe(true)

        Speech2TextExtension.installProviderOverrideForTests(abortThrowsProvider)
        Speech2TextExtension.start()
        Speech2TextExtension.resetForTesting()
    }
}
