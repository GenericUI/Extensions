package com.nexustools.genericui.ext.speech2text

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred

private class DeepFakeSpeech2TextProvider(
    override var isSupported: Boolean = true,
    override val backendId: String = "deep-fake-s2t",
    override val unavailableReason: String? = null,
    private val languages: List<String> = listOf("en-US", "ja-JP")
) : Speech2TextProvider {

    var startException: Throwable? = null
    var stopException: Throwable? = null
    var abortException: Throwable? = null
    var throwOnSupportedLanguages: Boolean = false
    var autoCompleteOnStop: Boolean = true
    var autoCompleteOnAbort: Boolean = true
    var disposeCount: Int = 0

    var lastSessionId: String? = null
    var lastConfig: SpeechRecognitionConfig? = null
    var lastListener: Speech2TextListener? = null
    val stoppedSessions = ArrayList<String>()
    val abortedSessions = ArrayList<String>()

    override fun supportedLanguages(): List<String> {
        if (throwOnSupportedLanguages) throw IllegalStateException("languages probe failed")
        return languages
    }

    override fun start(
        sessionId: String,
        config: SpeechRecognitionConfig,
        listener: Speech2TextListener
    ) {
        lastSessionId = sessionId
        lastConfig = config
        lastListener = listener
        startException?.let { throw it }
    }

    override fun stop(sessionId: String) {
        stoppedSessions.add(sessionId)
        stopException?.let { throw it }
        if (autoCompleteOnStop) {
            lastListener?.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
        }
    }

    override fun abort(sessionId: String) {
        abortedSessions.add(sessionId)
        abortException?.let { throw it }
        if (autoCompleteOnAbort) {
            lastListener?.onSpeechRecognitionEvent(
                SpeechRecognitionEvent(
                    kind = SpeechRecognitionEventKind.ERROR,
                    errorCode = SpeechRecognitionErrorCode.ABORTED,
                    errorMessage = "aborted"
                )
            )
            lastListener?.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
        }
    }

    override fun dispose() {
        disposeCount++
    }
}

@JestSuite
val wave2Speech2TextDeepSuite: JestSuiteNode = jestSuite("Wave2Speech2TextDeepTest") {

    beforeEach {
        Speech2TextExtension.resetForTesting()
    }

    afterEach {
        Speech2TextExtension.resetForTesting()
    }

    it("covers Speech2TextEventSupport, model validation edges, and error code mappings", timeoutMs = 15_000L) {
        expect(Speech2TextEventSupport.normalizeLanguageTag(null)).toEqual("")
        expect(Speech2TextEventSupport.normalizeLanguageTag("   ")).toEqual("")
        expect(Speech2TextEventSupport.normalizeLanguageTag(" en_US ")).toEqual("en-US")
        expect(Speech2TextEventSupport.normalizeLanguageTag("fr_CA")).toEqual("fr-CA")

        val emptyResult = SpeechRecognitionResultItem(isFinal = true, alternatives = emptyList())
        expect(emptyResult.bestTranscript).toEqual("")

        val defaultAlt = SpeechRecognitionAlternative(transcript = "ok")
        expect(defaultAlt.confidence).toEqual(1.0f)

        val boundaryLow = SpeechRecognitionAlternative(transcript = "low", confidence = 0.0f)
        val boundaryHigh = SpeechRecognitionAlternative(transcript = "high", confidence = 1.0f)
        expect(boundaryLow.confidence).toEqual(0.0f)
        expect(boundaryHigh.confidence).toEqual(1.0f)

        for (badConf in listOf(-0.01f, 1.01f, Float.NaN, Float.POSITIVE_INFINITY)) {
            var caught: Speech2TextException? = null
            try {
                SpeechRecognitionAlternative("bad", badConf)
            } catch (e: Speech2TextException) {
                caught = e
            }
            expect(caught?.errorCode).toEqual(SpeechRecognitionErrorCode.ABORTED)
        }

        for (badWeight in listOf(-0.1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            var caught: Speech2TextException? = null
            try {
                SpeechGrammar("grammar", badWeight)
            } catch (e: Speech2TextException) {
                caught = e
            }
            expect(caught?.errorCode).toEqual(SpeechRecognitionErrorCode.BAD_GRAMMAR)
        }

        val cause = IllegalArgumentException("root")
        val ex = Speech2TextException("failed", SpeechRecognitionErrorCode.NETWORK, cause)
        expect(ex.message).toEqual("failed")
        expect(ex.errorCode).toEqual(SpeechRecognitionErrorCode.NETWORK)
        expect(ex.cause).toBe(cause)

        for (code in SpeechRecognitionErrorCode.entries) {
            expect(SpeechRecognitionErrorCode.fromW3cName(" ${code.w3cName.uppercase()} ")).toEqual(code)
        }
        expect(SpeechRecognitionErrorCode.fromW3cName(null)).toBeNull()
        expect(SpeechRecognitionErrorCode.fromW3cName("   ")).toBeNull()

        val emitted = ArrayList<SpeechRecognitionEvent>()
        Speech2TextEventSupport.emitErrorAndEnd(
            listener = Speech2TextListener { emitted.add(it) },
            errorCode = SpeechRecognitionErrorCode.AUDIO_CAPTURE,
            errorMessage = "mic disconnected"
        )
        expect(emitted.map { it.kind }).toEqual(listOf(SpeechRecognitionEventKind.ERROR, SpeechRecognitionEventKind.END))
        expect(emitted[0].errorCode).toEqual(SpeechRecognitionErrorCode.AUDIO_CAPTURE)
        expect(emitted[0].errorMessage).toEqual("mic disconnected")
    }

    it("covers SpeechRecognizer property accessors, state transitions, stale token filtering, and error recovery", timeoutMs = 15_000L) {
        val provider = DeepFakeSpeech2TextProvider()
        val recognizer = SpeechRecognizer(injectedProvider = provider)
        try {
            expect(recognizer.backendId).toEqual("deep-fake-s2t")
            expect(recognizer.unavailableReason).toBeNull()
            expect(recognizer.isListening).toBe(false)

            recognizer.lang = "ja-JP"
            recognizer.continuous = true
            recognizer.interimResults = true
            recognizer.maxAlternatives = 3
            val grammars = listOf(SpeechGrammar("digits", 0.5f))
            recognizer.grammars = grammars
            expect(recognizer.lang).toEqual("ja-JP")
            expect(recognizer.continuous).toBe(true)
            expect(recognizer.interimResults).toBe(true)
            expect(recognizer.maxAlternatives).toEqual(3)
            expect(recognizer.grammars).toEqual(grammars)

            val events = ArrayList<SpeechRecognitionEvent>()
            val listener = Speech2TextListener { events.add(it) }
            recognizer.addListener(listener)

            // Idle stop/abort are safe no-ops
            recognizer.stop()
            recognizer.abort()
            expect(provider.stoppedSessions.isEmpty()).toBe(true)
            expect(provider.abortedSessions.isEmpty()).toBe(true)

            // Start enters STARTING (isListening=true) before START event arrives
            provider.autoCompleteOnStop = false
            recognizer.start()
            expect(recognizer.state).toEqual(Speech2TextState.STARTING)
            expect(recognizer.isListening).toBe(true)

            val firstRunListener = provider.lastListener!!
            firstRunListener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.START))
            expect(recognizer.state).toEqual(Speech2TextState.LISTENING)
            expect(recognizer.isListening).toBe(true)

            // Stopping transitions to STOPPING (isListening=false); repeated stop() is ignored
            recognizer.stop()
            expect(recognizer.state).toEqual(Speech2TextState.STOPPING)
            expect(recognizer.isListening).toBe(false)
            recognizer.stop()
            expect(provider.stoppedSessions.size).toEqual(1)

            // Complete first run
            firstRunListener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.SPEECH_END))
            firstRunListener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.SOUND_END))
            firstRunListener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.AUDIO_END))
            firstRunListener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
            expect(recognizer.state).toEqual(Speech2TextState.IDLE)

            // Stale events emitted on old run listener after END must be ignored
            val countAfterEnd = events.size
            firstRunListener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.NOMATCH))
            expect(events.size).toEqual(countAfterEnd)

            // Provider throwing Speech2TextException on start recovers to IDLE and emits ERROR + END
            events.clear()
            provider.startException = Speech2TextException("no audio", SpeechRecognitionErrorCode.AUDIO_CAPTURE)
            recognizer.start()
            expect(recognizer.state).toEqual(Speech2TextState.IDLE)
            expect(events.map { it.kind }).toEqual(listOf(SpeechRecognitionEventKind.ERROR, SpeechRecognitionEventKind.END))
            expect(events[0].errorCode).toEqual(SpeechRecognitionErrorCode.AUDIO_CAPTURE)

            // Provider throwing generic Throwable on start maps to SERVICE_NOT_ALLOWED
            events.clear()
            provider.startException = IllegalStateException("boom")
            recognizer.start()
            expect(recognizer.state).toEqual(Speech2TextState.IDLE)
            expect(events[0].errorCode).toEqual(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
            provider.startException = null

            // Provider throwing on stop() and abort() recovers cleanly
            events.clear()
            provider.stopException = Speech2TextException("stop fail", SpeechRecognitionErrorCode.NETWORK)
            recognizer.start()
            recognizer.stop()
            expect(recognizer.state).toEqual(Speech2TextState.IDLE)
            expect(events.any { it.kind == SpeechRecognitionEventKind.ERROR && it.errorCode == SpeechRecognitionErrorCode.NETWORK }).toBe(true)
            expect(events.last().kind).toEqual(SpeechRecognitionEventKind.END)
            provider.stopException = null

            events.clear()
            provider.abortException = RuntimeException("abort fail")
            recognizer.start()
            recognizer.abort()
            expect(recognizer.state).toEqual(Speech2TextState.IDLE)
            expect(events.any { it.kind == SpeechRecognitionEventKind.ERROR && it.errorCode == SpeechRecognitionErrorCode.ABORTED }).toBe(true)
            expect(events.last().kind).toEqual(SpeechRecognitionEventKind.END)
            provider.abortException = null

            // removeListener stops delivery
            recognizer.removeListener(listener)
            val beforeRemoved = events.size
            recognizer.start()
            provider.lastListener?.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
            expect(events.size).toEqual(beforeRemoved)

            // Disposing while active aborts provider; second dispose is idempotent; start after dispose throws ABORTED
            provider.autoCompleteOnAbort = false
            recognizer.start()
            recognizer.dispose()
            expect(recognizer.isDisposed).toBe(true)
            expect(recognizer.isSupported).toBe(false)
            expect(provider.abortedSessions.size).toEqual(2)
            recognizer.dispose()

            var disposedErr: Speech2TextException? = null
            try {
                recognizer.start()
            } catch (e: Speech2TextException) {
                disposedErr = e
            }
            expect(disposedErr?.errorCode).toEqual(SpeechRecognitionErrorCode.ABORTED)
        } finally {
            recognizer.dispose()
        }
    }

    it("covers recognizeOnce error/empty-end paths and Speech2TextExtension singleton delegation", timeoutMs = 15_000L) {
        val provider = DeepFakeSpeech2TextProvider()
        Speech2TextExtension.installProviderOverrideForTests(provider)

        // recognizeOnce rejects with provider ERROR code
        val errProvider = object : Speech2TextProvider by provider {
            override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {
                Speech2TextEventSupport.emitErrorAndEnd(listener, SpeechRecognitionErrorCode.NOT_ALLOWED, "permission denied")
            }
        }
        val errRec = SpeechRecognizer(injectedProvider = errProvider)
        var errCaught: Speech2TextException? = null
        try {
            errRec.recognizeOnce()
        } catch (e: Speech2TextException) {
            errCaught = e
        }
        expect(errCaught?.errorCode).toEqual(SpeechRecognitionErrorCode.NOT_ALLOWED)
        errRec.dispose()

        // recognizeOnce rejects with NO_SPEECH when provider emits END without final result
        val emptyProvider = object : Speech2TextProvider by provider {
            override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.START))
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
            }
        }
        val emptyRec = SpeechRecognizer(injectedProvider = emptyProvider)
        var emptyCaught: Speech2TextException? = null
        try {
            emptyRec.recognizeOnce()
        } catch (e: Speech2TextException) {
            emptyCaught = e
        }
        expect(emptyCaught?.errorCode).toEqual(SpeechRecognitionErrorCode.NO_SPEECH)
        emptyRec.dispose()

        // Speech2TextExtension singleton start/stop/abort/dispose/supportedLanguages error resilience
        val singletonEvents = ArrayList<SpeechRecognitionEvent>()
        val disp = Speech2TextExtension.addListener { singletonEvents.add(it) }
        try {
            provider.autoCompleteOnStop = true
            provider.autoCompleteOnAbort = true
            Speech2TextExtension.start(SpeechRecognitionConfig(lang = "en-US"))
            Speech2TextExtension.stop()
            expect(provider.stoppedSessions.size).toEqual(1)

            Speech2TextExtension.start(SpeechRecognitionConfig(lang = "fr-FR"))
            Speech2TextExtension.abort()
            expect(provider.abortedSessions.size).toEqual(1)

            // Calling dispose() on shared recognizer does not permanently dispose it
            Speech2TextExtension.shared.dispose()
            expect(Speech2TextExtension.shared.isDisposed).toBe(false)

            // supportedLanguages() returns emptyList when provider throws
            provider.throwOnSupportedLanguages = true
            expect(Speech2TextExtension.supportedLanguages()).toEqual(emptyList<String>())
            provider.throwOnSupportedLanguages = false

            // recognizeOnce via Speech2TextExtension singleton
            val onceProvider = object : Speech2TextProvider by provider {
                override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {
                    listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.START))
                    listener.onSpeechRecognitionEvent(
                        SpeechRecognitionEvent(
                            kind = SpeechRecognitionEventKind.RESULT,
                            resultIndex = 0,
                            results = listOf(
                                SpeechRecognitionResultItem(
                                    isFinal = true,
                                    alternatives = listOf(SpeechRecognitionAlternative("singleton ok", 0.99f))
                                )
                            )
                        )
                    )
                    listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
                }
            }
            Speech2TextExtension.installProviderOverrideForTests(onceProvider)
            val onceRes = Speech2TextExtension.recognizeOnce(SpeechRecognitionConfig(lang = "en-US"))
            expect(onceRes.bestTranscript).toEqual("singleton ok")
        } finally {
            disp.dispose()
        }

        // Calling resetForTesting while shared recognizer is active aborts the active run
        provider.autoCompleteOnAbort = false
        Speech2TextExtension.installProviderOverrideForTests(provider)
        Speech2TextExtension.start(SpeechRecognitionConfig(lang = "en-US"))
        Speech2TextExtension.resetForTesting()
        expect(Speech2TextExtension.shared.state).toEqual(Speech2TextState.IDLE)
        expect(provider.abortedSessions.size >= 2).toBe(true)
    }
}
