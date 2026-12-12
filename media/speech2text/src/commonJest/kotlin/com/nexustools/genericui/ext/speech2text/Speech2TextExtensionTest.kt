package com.nexustools.genericui.ext.speech2text

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout

private class FakeSpeech2TextProvider(
    override val isSupported: Boolean = true,
    override val backendId: String = "fake-s2t",
    override val unavailableReason: String? = null,
    private val languages: List<String> = listOf("en-US", "fr-FR")
) : Speech2TextProvider {

    data class StartCall(
        val sessionId: String,
        val config: SpeechRecognitionConfig,
        val listener: Speech2TextListener
    )

    val startCalls = ArrayList<StartCall>()
    val stopCalls = ArrayList<String>()
    val abortCalls = ArrayList<String>()
    var autoEmitStartEvents: Boolean = true

    override fun supportedLanguages(): List<String> = if (isSupported) languages else emptyList()

    override fun start(
        sessionId: String,
        config: SpeechRecognitionConfig,
        listener: Speech2TextListener
    ) {
        startCalls.add(StartCall(sessionId, config, listener))
        if (!isSupported) {
            Speech2TextEventSupport.emitErrorAndEnd(
                listener = listener,
                errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                errorMessage = unavailableReason ?: "Speech recognition service unavailable."
            )
            return
        }
        if (autoEmitStartEvents) {
            listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.START))
            listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.AUDIO_START))
            listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.SOUND_START))
            listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.SPEECH_START))
        }
    }

    override fun stop(sessionId: String) {
        stopCalls.add(sessionId)
        val call = startCalls.lastOrNull { it.sessionId == sessionId } ?: return
        call.listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.SPEECH_END))
        call.listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.SOUND_END))
        call.listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.AUDIO_END))
        call.listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
    }

    override fun abort(sessionId: String) {
        abortCalls.add(sessionId)
        val call = startCalls.lastOrNull { it.sessionId == sessionId } ?: return
        call.listener.onSpeechRecognitionEvent(
            SpeechRecognitionEvent(
                kind = SpeechRecognitionEventKind.ERROR,
                errorCode = SpeechRecognitionErrorCode.ABORTED,
                errorMessage = "Aborted by caller"
            )
        )
        call.listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
    }

    fun emitResult(
        sessionId: String,
        resultIndex: Int,
        results: List<SpeechRecognitionResultItem>,
        interpretation: Any? = null
    ) {
        val call = startCalls.lastOrNull { it.sessionId == sessionId } ?: return
        call.listener.onSpeechRecognitionEvent(
            SpeechRecognitionEvent(
                kind = SpeechRecognitionEventKind.RESULT,
                resultIndex = resultIndex,
                results = results,
                interpretation = interpretation
            )
        )
    }

    fun emitError(
        sessionId: String,
        code: SpeechRecognitionErrorCode,
        message: String
    ) {
        val call = startCalls.lastOrNull { it.sessionId == sessionId } ?: return
        Speech2TextEventSupport.emitErrorAndEnd(call.listener, code, message)
    }

    fun emitNoMatch(sessionId: String) {
        val call = startCalls.lastOrNull { it.sessionId == sessionId } ?: return
        call.listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.NOMATCH))
        call.listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
    }
}

@JestSuite
val speech2TextExtensionSuite: JestSuiteNode = jestSuite("Speech2TextExtensionTest") {

    beforeEach {
        Speech2TextExtension.resetForTesting()
    }

    afterEach {
        Speech2TextExtension.resetForTesting()
    }

    it("validates SpeechRecognitionConfig, SpeechGrammar, SpeechRecognitionAlternative, and error code mappings", timeoutMs = 15_000L) {
        val defaultConfig = SpeechRecognitionConfig()
        expect(defaultConfig.lang).toEqual("")
        expect(defaultConfig.continuous).toBe(false)
        expect(defaultConfig.interimResults).toBe(false)
        expect(defaultConfig.maxAlternatives).toEqual(1)
        expect(defaultConfig.grammars).toEqual(emptyList<SpeechGrammar>())

        var invalidMaxErr: Speech2TextException? = null
        try {
            SpeechRecognitionConfig(maxAlternatives = 0)
        } catch (e: Speech2TextException) {
            invalidMaxErr = e
        }
        expect(invalidMaxErr).toBeNotNull()

        var invalidWeightErr: Speech2TextException? = null
        try {
            SpeechGrammar(src = "#JSGF V1.0;", weight = -0.5f)
        } catch (e: Speech2TextException) {
            invalidWeightErr = e
        }
        expect(invalidWeightErr?.errorCode).toEqual(SpeechRecognitionErrorCode.BAD_GRAMMAR)

        var invalidConfidenceErr: Speech2TextException? = null
        try {
            SpeechRecognitionAlternative(transcript = "hi", confidence = 1.5f)
        } catch (e: Speech2TextException) {
            invalidConfidenceErr = e
        }
        expect(invalidConfidenceErr).toBeNotNull()

        expect(SpeechRecognitionErrorCode.fromW3cName("no-speech")).toEqual(SpeechRecognitionErrorCode.NO_SPEECH)
        expect(SpeechRecognitionErrorCode.fromW3cName("SERVICE-NOT-ALLOWED")).toEqual(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
        expect(SpeechRecognitionErrorCode.fromW3cName("audio-capture")).toEqual(SpeechRecognitionErrorCode.AUDIO_CAPTURE)
        expect(SpeechRecognitionErrorCode.fromW3cName("unknown-code")).toBeNull()
    }

    it("drives SpeechRecognizer lifecycle, interim and final results, stop/abort, and duplicate start rejection", timeoutMs = 15_000L) {
        val fake = FakeSpeech2TextProvider()
        val recognizer = SpeechRecognizer(injectedProvider = fake)
        expect(recognizer.isSupported).toBe(true)
        expect(recognizer.state).toEqual(Speech2TextState.IDLE)
        expect(recognizer.supportedLanguages()).toEqual(listOf("en-US", "fr-FR"))

        recognizer.lang = "en-US"
        recognizer.continuous = true
        recognizer.interimResults = true
        recognizer.maxAlternatives = 2
        recognizer.grammars = listOf(SpeechGrammar("#JSGF V1.0; grammar test;", 0.75f))

        val events = ArrayList<SpeechRecognitionEvent>()
        val sub = recognizer.addListener { events.add(it) }

        recognizer.start()
        expect(recognizer.state).toEqual(Speech2TextState.LISTENING)
        expect(recognizer.isListening).toBe(true)
        expect(fake.startCalls.size).toEqual(1)
        expect(fake.startCalls.single().config.lang).toEqual("en-US")
        expect(fake.startCalls.single().config.maxAlternatives).toEqual(2)

        // Starting while already active fails fast
        var duplicateErr: Speech2TextException? = null
        try {
            recognizer.start()
        } catch (e: Speech2TextException) {
            duplicateErr = e
        }
        expect(duplicateErr?.errorCode).toEqual(SpeechRecognitionErrorCode.ABORTED)

        // Interim result followed by final result
        fake.emitResult(
            sessionId = recognizer.sessionId,
            resultIndex = 0,
            results = listOf(
                SpeechRecognitionResultItem(
                    isFinal = false,
                    alternatives = listOf(SpeechRecognitionAlternative("hel", 0.5f))
                )
            )
        )
        fake.emitResult(
            sessionId = recognizer.sessionId,
            resultIndex = 0,
            results = listOf(
                SpeechRecognitionResultItem(
                    isFinal = true,
                    alternatives = listOf(
                        SpeechRecognitionAlternative("hello world", 0.94f),
                        SpeechRecognitionAlternative("halo world", 0.41f)
                    )
                )
            ),
            interpretation = "greeting"
        )

        val resultEvents = events.filter { it.kind == SpeechRecognitionEventKind.RESULT }
        expect(resultEvents.size).toEqual(2)
        expect(resultEvents[0].results.single().isFinal).toBe(false)
        expect(resultEvents[1].results.single().isFinal).toBe(true)
        expect(resultEvents[1].results.single().bestTranscript).toEqual("hello world")
        expect(resultEvents[1].results.single().alternatives.size).toEqual(2)
        expect(resultEvents[1].interpretation).toEqual("greeting")

        recognizer.stop()
        expect(fake.stopCalls).toEqual(listOf(recognizer.sessionId))
        expect(recognizer.state).toEqual(Speech2TextState.IDLE)
        expect(events.last().kind).toEqual(SpeechRecognitionEventKind.END)

        // Abort emits ABORTED error and END, returning state to IDLE
        recognizer.start()
        expect(recognizer.state).toEqual(Speech2TextState.LISTENING)
        recognizer.abort()
        expect(fake.abortCalls).toEqual(listOf(recognizer.sessionId))
        expect(recognizer.state).toEqual(Speech2TextState.IDLE)
        expect(events.any { it.kind == SpeechRecognitionEventKind.ERROR && it.errorCode == SpeechRecognitionErrorCode.ABORTED }).toBe(true)

        // Unsubscribed listener no longer receives events
        sub.dispose()
        val countBefore = events.size
        recognizer.start()
        recognizer.stop()
        expect(events.size).toEqual(countBefore)

        recognizer.dispose()
        expect(recognizer.isDisposed).toBe(true)
    }

    it("supports Speech2TextExtension singleton override, recognizeOnce(), and error handling", timeoutMs = 15_000L) {
        val fake = FakeSpeech2TextProvider()
        Speech2TextExtension.installProviderOverrideForTests(fake)
        expect(Speech2TextExtension.isSupported).toBe(true)
        expect(Speech2TextExtension.supportedLanguages()).toEqual(listOf("en-US", "fr-FR"))

        fake.autoEmitStartEvents = false
        val onceListenerReady = CompletableDeferred<Unit>()
        val listenerDisp = Speech2TextExtension.addListener { ev ->
            if (ev.kind == SpeechRecognitionEventKind.START) {
                onceListenerReady.complete(Unit)
            }
        }
        try {
            // Emit final result as soon as start() is called via an injected recognizer
            val session = Speech2TextExtension.createRecognizer()
            val sawResults = ArrayList<SpeechRecognitionResultItem>()
            session.addListener { ev ->
                if (ev.kind == SpeechRecognitionEventKind.RESULT) {
                    sawResults.addAll(ev.results)
                }
            }
            session.start(SpeechRecognitionConfig(lang = "en-US"))
            fake.emitResult(
                sessionId = session.sessionId,
                resultIndex = 0,
                results = listOf(
                    SpeechRecognitionResultItem(
                        isFinal = true,
                        alternatives = listOf(SpeechRecognitionAlternative("recognized phrase", 0.88f))
                    )
                )
            )
            fake.stop(session.sessionId)
            expect(sawResults.single().bestTranscript).toEqual("recognized phrase")
            session.dispose()

            // Unsupported provider emits honest SERVICE_NOT_ALLOWED + END
            val unsupported = FakeSpeech2TextProvider(
                isSupported = false,
                backendId = "fake-unsupported",
                unavailableReason = "Microphone and speech engine unavailable."
            )
            Speech2TextExtension.installProviderOverrideForTests(unsupported)
            expect(Speech2TextExtension.isSupported).toBe(false)

            val errEvents = ArrayList<SpeechRecognitionEvent>()
            val errDisp = Speech2TextExtension.addListener { errEvents.add(it) }
            try {
                Speech2TextExtension.start(SpeechRecognitionConfig(lang = "en-US"))
                expect(Speech2TextExtension.shared.state).toEqual(Speech2TextState.IDLE)
                expect(errEvents.map { it.kind }).toEqual(
                    listOf(SpeechRecognitionEventKind.ERROR, SpeechRecognitionEventKind.END)
                )
                expect(errEvents[0].errorCode).toEqual(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
            } finally {
                errDisp.dispose()
            }

            // recognizeOnce rejects cleanly when no-match occurs
            val nomatchProvider = FakeSpeech2TextProvider()
            val nomatchRecognizer = SpeechRecognizer(injectedProvider = nomatchProvider)
            var caughtNoMatch: Speech2TextException? = null
            val testProvider = object : Speech2TextProvider by nomatchProvider {
                override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {
                    nomatchProvider.start(sessionId, config, listener)
                    nomatchProvider.emitNoMatch(sessionId)
                }
            }
            val onceRec = SpeechRecognizer(injectedProvider = testProvider)
            try {
                onceRec.recognizeOnce()
            } catch (e: Speech2TextException) {
                caughtNoMatch = e
            }
            expect(caughtNoMatch?.errorCode).toEqual(SpeechRecognitionErrorCode.NO_SPEECH)
            nomatchRecognizer.dispose()
            onceRec.dispose()
        } finally {
            listenerDisp.dispose()
        }
    }

    it("probes the genuine platform Speech2TextProviderFactory and reports honest state", timeoutMs = 15_000L) {
        val platformProvider = Speech2TextProviderFactory.createProvider()
        expect(platformProvider.backendId.isNotBlank()).toBe(true)
        if (!platformProvider.isSupported) {
            expect(platformProvider.unavailableReason?.isNotBlank() == true).toBe(true)
            val endDeferred = CompletableDeferred<List<SpeechRecognitionEvent>>()
            val captured = ArrayList<SpeechRecognitionEvent>()
            val rec = SpeechRecognizer(injectedProvider = platformProvider)
            rec.addListener { ev ->
                captured.add(ev)
                if (ev.kind == SpeechRecognitionEventKind.END && !endDeferred.isCompleted) {
                    endDeferred.complete(captured.toList())
                }
            }
            rec.start()
            val events = withTimeout(10_000L) { endDeferred.await() }
            expect(events.any { it.kind == SpeechRecognitionEventKind.ERROR }).toBe(true)
            expect(events.last().kind).toEqual(SpeechRecognitionEventKind.END)
            expect(rec.state).toEqual(Speech2TextState.IDLE)
            rec.dispose()
        } else {
            expect(platformProvider.unavailableReason).toBeNull()
        }
    }
}
