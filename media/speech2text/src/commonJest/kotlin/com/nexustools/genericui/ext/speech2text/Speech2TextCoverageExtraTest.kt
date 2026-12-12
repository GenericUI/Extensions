package com.nexustools.genericui.ext.speech2text

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout

private class ThrowingSpeech2TextProvider : Speech2TextProvider {
    override val isSupported: Boolean
        get() = throw IllegalStateException("probe failure")
    override val backendId: String = "throwing-s2t"
    override val unavailableReason: String? = "boom"

    override fun supportedLanguages(): List<String> = throw IllegalStateException("langs failure")

    override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {
        throw Speech2TextException("start boom", SpeechRecognitionErrorCode.AUDIO_CAPTURE)
    }

    override fun stop(sessionId: String) {
        throw IllegalStateException("stop boom")
    }

    override fun abort(sessionId: String) {
        throw IllegalStateException("abort boom")
    }

    override fun dispose() = Unit
}

private class InteractiveDummyProvider : Speech2TextProvider {
    override val isSupported: Boolean = true
    override val backendId: String = "interactive-dummy"
    override val unavailableReason: String? = null

    val startedConfigs = ArrayList<SpeechRecognitionConfig>()
    var lastSessionId: String? = null
    var lastListener: Speech2TextListener? = null
    var stopCount: Int = 0
    var abortCount: Int = 0

    override fun supportedLanguages(): List<String> = listOf("en-US")

    override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {
        startedConfigs.add(config)
        lastSessionId = sessionId
        lastListener = listener
        listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.START))
    }

    override fun stop(sessionId: String) {
        stopCount++
        lastListener?.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
    }

    override fun abort(sessionId: String) {
        abortCount++
        lastListener?.onSpeechRecognitionEvent(
            SpeechRecognitionEvent(
                kind = SpeechRecognitionEventKind.ERROR,
                errorCode = SpeechRecognitionErrorCode.ABORTED,
                errorMessage = "aborted"
            )
        )
        lastListener?.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
    }

    fun emitFinalAndEnd(text: String) {
        lastListener?.onSpeechRecognitionEvent(
            SpeechRecognitionEvent(
                kind = SpeechRecognitionEventKind.RESULT,
                resultIndex = 0,
                results = listOf(
                    SpeechRecognitionResultItem(
                        isFinal = true,
                        alternatives = listOf(SpeechRecognitionAlternative(text, 0.99f))
                    )
                )
            )
        )
        lastListener?.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
    }

    override fun dispose() = Unit
}

@JestSuite
val speech2TextCoverageExtraSuite: JestSuiteNode = jestSuite("Speech2TextCoverageExtraTest") {

    beforeEach {
        Speech2TextExtension.resetForTesting()
    }

    afterEach {
        Speech2TextExtension.resetForTesting()
    }

    it("exercises Speech2TextExtension default args, throwing provider guards, and shared dispose", timeoutMs = 15_000L) {
        val throwing = ThrowingSpeech2TextProvider()
        Speech2TextExtension.installProviderOverrideForTests(throwing)
        expect(Speech2TextExtension.isSupported).toBe(false)
        expect(Speech2TextExtension.supportedLanguages()).toEqual(emptyList<String>())

        val dummy = InteractiveDummyProvider()
        Speech2TextExtension.installProviderOverrideForTests(dummy)
        expect(Speech2TextExtension.isSupported).toBe(true)
        expect(Speech2TextExtension.supportedLanguages()).toEqual(listOf("en-US"))

        val customCfg = SpeechRecognitionConfig(
            lang = "en-US",
            continuous = true,
            interimResults = true,
            maxAlternatives = 3,
            grammars = listOf(SpeechGrammar("play", 0.9f))
        )
        Speech2TextExtension.shared.config = customCfg
        expect(Speech2TextExtension.shared.config).toEqual(customCfg)

        val seen = ArrayList<SpeechRecognitionEvent>()
        val ended = CompletableDeferred<Unit>()
        val sub = Speech2TextExtension.addListener { ev ->
            seen.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !ended.isCompleted) {
                ended.complete(Unit)
            }
        }
        try {
            Speech2TextExtension.start()
            expect(dummy.startedConfigs.single()).toEqual(customCfg)
            expect(Speech2TextExtension.shared.isListening).toBe(true)

            // Disposing the shared singleton aborts active session without permanently disposing shared.
            Speech2TextExtension.shared.dispose()
            withTimeout(5_000L) { ended.await() }
            expect(dummy.abortCount).toEqual(1)
            expect(Speech2TextExtension.shared.isDisposed).toBe(false)
            expect(Speech2TextExtension.shared.state).toEqual(Speech2TextState.IDLE)

            // Also cover shared.dispose() while already IDLE.
            Speech2TextExtension.shared.dispose()
            expect(Speech2TextExtension.shared.state).toEqual(Speech2TextState.IDLE)
        } finally {
            sub.dispose()
        }

        // Cover default-arg recognizeOnce() on Speech2TextExtension.
        val doneOnce = CompletableDeferred<SpeechRecognitionResultItem>()
        val listenerDisposable = Speech2TextExtension.addListener { ev ->
            if (ev.kind == SpeechRecognitionEventKind.START) {
                dummy.emitFinalAndEnd("hello world")
            }
        }
        try {
            val result = withTimeout(5_000L) {
                val res = Speech2TextExtension.recognizeOnce()
                doneOnce.complete(res)
                res
            }
            expect(result.bestTranscript).toEqual("hello world")
        } finally {
            listenerDisposable.dispose()
        }
    }
}
