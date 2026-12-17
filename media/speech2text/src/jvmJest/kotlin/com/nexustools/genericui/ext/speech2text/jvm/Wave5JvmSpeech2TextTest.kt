package com.nexustools.genericui.ext.speech2text.jvm

import com.nexustools.genericui.ext.speech2text.Speech2TextExtension
import com.nexustools.genericui.ext.speech2text.Speech2TextListener
import com.nexustools.genericui.ext.speech2text.Speech2TextProvider
import com.nexustools.genericui.ext.speech2text.SpeechGrammar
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
val wave5JvmSpeech2TextSuite: JestSuiteNode = jestSuite("Wave5JvmSpeech2TextTest") {

    afterEach {
        Speech2TextExtension.resetForTesting()
    }

    it("covers Speech2TextProvider defaults, SpeechGrammar default weight, Extension reset, and OS driver detection", timeoutMs = 15_000L) {
        val grammar = SpeechGrammar("hello")
        expect(grammar.weight).toEqual(1.0f)

        val customProvider = object : Speech2TextProvider {
            override val isSupported: Boolean = true
            override val backendId: String = "custom-wave5"
            override val unavailableReason: String? = null
            override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {}
            override fun stop(sessionId: String) {}
            override fun abort(sessionId: String) {}
        }
        expect(customProvider.supportedLanguages()).toEqual(emptyList<String>())
        customProvider.dispose()

        val rec = Speech2TextExtension.createRecognizer(customProvider)
        rec.dispose()

        Speech2TextExtension.installProviderOverrideForTests(null)
        Speech2TextExtension.currentProvider()
        Speech2TextExtension.resetForTesting()
        SpeechRecognizer.shared.resetSharedForTesting()

        val origOs = System.getProperty("os.name")
        try {
            System.setProperty("os.name", "Mac OS X")
            val mac = JvmSpeech2TextProvider.detectHostDriver()
            expect(mac?.backendId).toEqual("jvm-macos-speech")
            mac?.dispose()

            System.setProperty("os.name", "Linux")
            val linux = JvmSpeech2TextProvider.detectHostDriver()
            expect(linux?.backendId).toEqual("jvm-linux-native")
            linux?.dispose()

            System.setProperty("os.name", "Plan9")
            val unknown = JvmSpeech2TextProvider.detectHostDriver()
            expect(unknown).toBeNull()
        } finally {
            if (origOs != null) System.setProperty("os.name", origOs)
        }
    }

    it("covers Windows and Linux native host driver unsupported and dispose paths without CLI fallbacks", timeoutMs = 15_000L) {
        val winDriver = JvmWindowsSpeech2TextDriver()
        winDriver.stop("no-such-session")
        winDriver.abort("no-such-session")
        winDriver.dispose()
        expect(winDriver.isSupported).toBe(false)

        val winDone = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val winEvents = ArrayList<SpeechRecognitionEvent>()
        winDriver.start("miss-1", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            winEvents.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !winDone.isCompleted) {
                winDone.complete(winEvents.toList())
            }
        })
        val winRes = withTimeout(5_000L) { winDone.await() }
        expect(winRes[0].errorCode).toEqual(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
        winDriver.dispose()

        val linuxDriver = JvmLinuxSpeech2TextDriver()
        expect(linuxDriver.isSupported).toBe(false)
        expect(linuxDriver.unavailableReason?.isNotBlank()).toBe(true)
        expect(linuxDriver.supportedLanguages()).toEqual(emptyList<String>())
        linuxDriver.stop("missing")
        linuxDriver.abort("missing")
        val linuxDone = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val linuxEvents = ArrayList<SpeechRecognitionEvent>()
        linuxDriver.start("lx-1", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            linuxEvents.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !linuxDone.isCompleted) {
                linuxDone.complete(linuxEvents.toList())
            }
        })
        val lxRes = withTimeout(5_000L) { linuxDone.await() }
        expect(lxRes[0].errorCode).toEqual(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
        linuxDriver.dispose()
    }
}
