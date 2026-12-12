package com.nexustools.genericui.ext.text2speech

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.ext.text2speech.spi.Text2SpeechDriver
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class FakeText2SpeechNativeImpl(
    supportsPauseResume: Boolean = true
) : Text2SpeechNativeImpl {
    private val state = Text2SpeechStateSupport()
    private val initialVoice = SpeechVoice(
        id = "sys-default",
        name = "System Default Voice",
        languageTag = "en-US",
        gender = SpeechVoiceGender.FEMALE,
        quality = SpeechVoiceQuality.DEFAULT,
        isDefault = true
    )
    private val secondaryVoice = SpeechVoice(
        id = "alt-voice",
        name = "Alternate Voice",
        languageTag = "fr-FR",
        gender = SpeechVoiceGender.MALE,
        quality = SpeechVoiceQuality.ENHANCED,
        isDefault = false
    )

    val recordedAppliedVoiceIds = mutableListOf<String>()
    val recordedAppliedRates = mutableListOf<Float>()
    val recordedAppliedPitches = mutableListOf<Float>()
    val recordedAppliedVolumes = mutableListOf<Float>()
    val activeIds = mutableListOf<String>()
    var autoCompleteOnSpeak: Boolean = true
    var emitErrorOnNextSpeak: Boolean = false
    var throwOnSpeak: Throwable? = null
    var paused: Boolean = false

    override val capabilities: Text2SpeechCapabilities = Text2SpeechCapabilities(
        isSupported = true,
        backendId = "fake-tts",
        supportsVoiceSelection = true,
        supportsLanguageSelection = true,
        supportsRate = true,
        supportsPitch = true,
        supportsVolume = true,
        supportsPauseResume = supportsPauseResume,
        supportsQueueFlush = true,
        obeysSystemDefaults = true
    )

    override val status: SpeechStatus
        get() = state.status

    override val isDisposed: Boolean
        get() = state.isDisposed

    override fun setListener(listener: Text2SpeechListener?) {
        state.setListener(listener)
    }

    override fun speak(utteranceId: String, text: String, options: SpeechOptions) {
        throwOnSpeak?.let { err ->
            throwOnSpeak = null
            throw err
        }
        if (options.queueMode == SpeechQueueMode.FLUSH) {
            val prev = activeIds.toList()
            activeIds.clear()
            for (pid in prev) {
                state.emitNativeEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.CANCELLED,
                        utteranceId = pid,
                        status = SpeechStatus.IDLE
                    )
                )
            }
        }
        val resolvedVoice = options.voiceId ?: initialVoice.id
        val resolvedRate = options.rate ?: 1.0f
        val resolvedPitch = options.pitch ?: 1.0f
        val resolvedVolume = options.volume ?: 1.0f
        recordedAppliedVoiceIds.add(resolvedVoice)
        recordedAppliedRates.add(resolvedRate)
        recordedAppliedPitches.add(resolvedPitch)
        recordedAppliedVolumes.add(resolvedVolume)

        if (emitErrorOnNextSpeak) {
            emitErrorOnNextSpeak = false
            state.emitNativeEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.ERROR,
                    utteranceId = utteranceId,
                    text = text,
                    status = SpeechStatus.ERROR,
                    errorCode = Text2SpeechErrorCode.ENGINE_FAILURE,
                    errorMessage = "Simulated failure"
                )
            )
            return
        }

        activeIds.add(utteranceId)
        state.emitNativeEvent(
            Text2SpeechEvent(
                type = Text2SpeechEventType.STARTED,
                utteranceId = utteranceId,
                text = text,
                status = SpeechStatus.SPEAKING
            )
        )
        if (autoCompleteOnSpeak) {
            activeIds.remove(utteranceId)
            state.emitNativeEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.BOUNDARY,
                    utteranceId = utteranceId,
                    text = text,
                    charIndex = 0,
                    charLength = text.length,
                    status = SpeechStatus.SPEAKING
                )
            )
            state.emitNativeEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.COMPLETED,
                    utteranceId = utteranceId,
                    text = text,
                    status = SpeechStatus.IDLE
                )
            )
        }
    }

    override fun cancelUtterance(utteranceId: String) {
        if (activeIds.remove(utteranceId)) {
            state.emitNativeEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.CANCELLED,
                    utteranceId = utteranceId,
                    status = if (activeIds.isEmpty()) SpeechStatus.IDLE else SpeechStatus.SPEAKING
                )
            )
        }
    }

    override fun pause() {
        if (activeIds.isNotEmpty() && !paused) {
            paused = true
            state.emitNativeEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.PAUSED,
                    utteranceId = activeIds.first(),
                    status = SpeechStatus.PAUSED
                )
            )
        }
    }

    override fun resume() {
        if (paused) {
            paused = false
            state.emitNativeEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.RESUMED,
                    utteranceId = activeIds.firstOrNull(),
                    status = SpeechStatus.SPEAKING
                )
            )
        }
    }

    override fun stop() {
        paused = false
        val remaining = activeIds.toList()
        activeIds.clear()
        for (id in remaining) {
            state.emitNativeEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.CANCELLED,
                    utteranceId = id,
                    status = SpeechStatus.IDLE
                )
            )
        }
    }

    override fun listVoices(): List<SpeechVoice> = listOf(initialVoice, secondaryVoice)

    override fun defaultVoice(): SpeechVoice = initialVoice

    override fun defaultSettings(): SpeechDefaultSettings = SpeechDefaultSettings(
        defaultVoiceId = initialVoice.id,
        defaultLanguageTag = initialVoice.languageTag,
        rate = 1.0f,
        pitch = 1.0f,
        volume = 1.0f
    )

    fun completeUtterance(utteranceId: String, text: String = "") {
        if (activeIds.remove(utteranceId)) {
            state.emitNativeEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.COMPLETED,
                    utteranceId = utteranceId,
                    text = text,
                    status = if (activeIds.isEmpty()) SpeechStatus.IDLE else SpeechStatus.SPEAKING
                )
            )
        }
    }

    fun emit(event: Text2SpeechEvent) {
        state.emitNativeEvent(event)
    }

    override fun dispose() {
        activeIds.clear()
        state.markDisposed()
    }
}

private inline fun expectUnsupported(block: () -> Unit) {
    var caught: Throwable? = null
    try {
        block()
    } catch (t: Throwable) {
        caught = t
    }
    if (caught !is Text2SpeechUnsupportedException) {
        throw AssertionError("Expected Text2SpeechUnsupportedException but caught: $caught")
    }
}

@JestSuite
val text2SpeechEngineSuite: JestSuiteNode = jestSuite("Text2SpeechEngineTest") {
    afterEach {
        Text2SpeechRegistry.resetToPlatformDefault()
    }

    it("preserves null defaults in SpeechOptions and validates ranges") {
        val defaults = SpeechOptions()
        expect(defaults.voiceId).toBeNull()
        expect(defaults.languageTag).toBeNull()
        expect(defaults.rate).toBeNull()
        expect(defaults.pitch).toBeNull()
        expect(defaults.volume).toBeNull()
        expect(defaults.queueMode).toEqual(SpeechQueueMode.QUEUE)

        var rateErr: Text2SpeechException? = null
        try {
            SpeechOptions(rate = 0f)
        } catch (e: Text2SpeechException) {
            rateErr = e
        }
        expect(rateErr?.errorCode).toEqual(Text2SpeechErrorCode.INVALID_OPTIONS)

        var pitchErr: Text2SpeechException? = null
        try {
            SpeechOptions(pitch = -0.5f)
        } catch (e: Text2SpeechException) {
            pitchErr = e
        }
        expect(pitchErr?.errorCode).toEqual(Text2SpeechErrorCode.INVALID_OPTIONS)

        var volErr: Text2SpeechException? = null
        try {
            SpeechOptions(volume = 1.5f)
        } catch (e: Text2SpeechException) {
            volErr = e
        }
        expect(volErr?.errorCode).toEqual(Text2SpeechErrorCode.INVALID_OPTIONS)
    }

    it("restores platform defaults when null options follow custom overrides") {
        val fake = FakeText2SpeechNativeImpl()
        val engine = Text2SpeechEngine(fake)

        val status1 = engine.speakAsync(
            "Custom",
            SpeechOptions(voiceId = "alt-voice", rate = 1.6f, pitch = 1.25f, volume = 0.4f)
        )
        expect(status1).toEqual(SpeechUtteranceStatus.COMPLETED)

        val status2 = engine.speakAsync("Default again")
        expect(status2).toEqual(SpeechUtteranceStatus.COMPLETED)

        expect(fake.recordedAppliedVoiceIds).toEqual(listOf("alt-voice", "sys-default"))
        expect(fake.recordedAppliedRates).toEqual(listOf(1.6f, 1.0f))
        expect(fake.recordedAppliedPitches).toEqual(listOf(1.25f, 1.0f))
        expect(fake.recordedAppliedVolumes).toEqual(listOf(0.4f, 1.0f))
        engine.dispose()
    }

    it("handles QUEUE, FLUSH, pause, resume, error, and listener disposal") {
        val fake = FakeText2SpeechNativeImpl()
        fake.autoCompleteOnSpeak = false
        val engine = Text2SpeechEngine(fake)

        val events = mutableListOf<Text2SpeechEvent>()
        val sub = engine.addListener { events.add(it) }

        val first = engine.speak("First utterance")
        expect(first.status).toEqual(SpeechUtteranceStatus.SPEAKING)
        expect(engine.isSpeaking).toBe(true)

        engine.pause()
        expect(engine.isPaused).toBe(true)
        expect(first.status).toEqual(SpeechUtteranceStatus.PAUSED)

        engine.resume()
        expect(engine.isSpeaking).toBe(true)
        expect(first.status).toEqual(SpeechUtteranceStatus.SPEAKING)

        // FLUSH cancels the previous utterance and starts the new one
        val second = engine.speak("Interrupting", SpeechOptions(queueMode = SpeechQueueMode.FLUSH))
        expect(first.awaitCompletion()).toEqual(SpeechUtteranceStatus.CANCELLED)
        expect(first.isDone).toBe(true)
        expect(second.status).toEqual(SpeechUtteranceStatus.SPEAKING)

        engine.stop()
        expect(second.awaitCompletion()).toEqual(SpeechUtteranceStatus.CANCELLED)
        expect(engine.status).toEqual(SpeechStatus.IDLE)

        // Error resolves speakAsync cleanly with ERROR status
        fake.emitErrorOnNextSpeak = true
        val errHandle = engine.speak("Will fail")
        expect(errHandle.awaitCompletion()).toEqual(SpeechUtteranceStatus.ERROR)
        expect(errHandle.errorCode).toEqual(Text2SpeechErrorCode.ENGINE_FAILURE)

        sub.dispose()
        val countAfterSubDispose = events.size
        fake.autoCompleteOnSpeak = true
        expect(engine.speakAsync("After unsubscribe")).toEqual(SpeechUtteranceStatus.COMPLETED)
        expect(events.size).toEqual(countAfterSubDispose)

        engine.dispose()
        expect(engine.isDisposed).toBe(true)
    }

    it("throws Text2SpeechUnsupportedException on all operational APIs when unsupported") {
        val unsupportedEngine = UnsupportedText2SpeechProvider.createEngine(
            backendId = "curses",
            reason = "Terminal Curses backend does not support audio text-to-speech."
        )
        expect(unsupportedEngine.isSupported).toBe(false)
        expect(unsupportedEngine.capabilities.isSupported).toBe(false)
        expect(unsupportedEngine.capabilities.backendId).toEqual("curses")
        expect(unsupportedEngine.status).toEqual(SpeechStatus.UNSUPPORTED)

        expect(Text2Speech.isSupported()).toBe(false)
        expect(Text2Speech.capabilities().isSupported).toBe(false)

        expectUnsupported { Text2Speech.requireSupported() }
        expectUnsupported { unsupportedEngine.speak("hello") }
        expectUnsupported { unsupportedEngine.pause() }
        expectUnsupported { unsupportedEngine.resume() }
        expectUnsupported { unsupportedEngine.stop() }
        expectUnsupported { unsupportedEngine.listVoices() }
        expectUnsupported { unsupportedEngine.defaultVoice() }
        expectUnsupported { unsupportedEngine.defaultSettings() }

        var asyncFailedUnsupported = false
        try {
            unsupportedEngine.speakAsync("hello")
        } catch (_: Text2SpeechUnsupportedException) {
            asyncFailedUnsupported = true
        }
        expect(asyncFailedUnsupported).toBe(true)

        expectUnsupported { Text2Speech.speak("hello") }
        expectUnsupported { Text2Speech.stop() }
        expectUnsupported { Text2Speech.listVoices() }
        expectUnsupported { Text2Speech.defaultVoice() }
        expectUnsupported { Text2Speech.defaultSettings() }

        unsupportedEngine.dispose()
        expect(unsupportedEngine.isDisposed).toBe(true)
    }

    it("parses espeak voices and omits CLI overrides for null SpeechOptions") {
        val sample = """
            Pty Language       Age/Gender VoiceName          File                 Other Languages
             5  af              --/M      Afrikaans          gmw/af
             2  en-gb           --/M      English_(Great_Britain) gmw/en          (en-uk 2)(en 2)
             2  en-us           30/F      English_(America)  gmw/en-us            (en 3)
        """.trimIndent()
        val voices = EspeakVoiceParser.parseVoicesOutput(sample)
        expect(voices.size).toEqual(3)
        expect(voices[1].id).toEqual("gmw/en")
        expect(voices[1].languageTag).toEqual("en-GB")
        expect(voices[1].gender).toEqual(SpeechVoiceGender.MALE)
        expect(voices[2].name).toEqual("English (America)")
        expect(voices[2].languageTag).toEqual("en-US")
        expect(voices[2].gender).toEqual(SpeechVoiceGender.FEMALE)
        expect(voices[2].isDefault).toBe(true)

        val defaultArgs = EspeakVoiceParser.buildCliArgs(SpeechOptions(), "Hello world")
        expect(defaultArgs).toEqual(listOf("--", "Hello world"))

        val customArgs = EspeakVoiceParser.buildCliArgs(
            SpeechOptions(voiceId = "gmw/en-us", rate = 1.5f, pitch = 1.2f, volume = 0.5f),
            "Custom"
        )
        expect(customArgs).toEqual(listOf("-v", "gmw/en-us", "-s", "263", "-p", "60", "-a", "50", "--", "Custom"))
    }

    it("validates SpeechOptions non-finite and boundary rate, pitch, and volume values") {
        val validBoundary = SpeechOptions(rate = 0.01f, pitch = 0.01f, volume = 0.0f)
        expect(validBoundary.volume).toEqual(0.0f)
        val fullVolume = SpeechOptions(rate = 4.0f, pitch = 2.0f, volume = 1.0f)
        expect(fullVolume.volume).toEqual(1.0f)

        val invalidConfigs = listOf(
            { SpeechOptions(rate = Float.NaN) },
            { SpeechOptions(rate = Float.POSITIVE_INFINITY) },
            { SpeechOptions(rate = -1.0f) },
            { SpeechOptions(pitch = Float.NaN) },
            { SpeechOptions(pitch = Float.NEGATIVE_INFINITY) },
            { SpeechOptions(pitch = 0.0f) },
            { SpeechOptions(volume = Float.NaN) },
            { SpeechOptions(volume = Float.POSITIVE_INFINITY) },
            { SpeechOptions(volume = -0.01f) },
            { SpeechOptions(volume = 1.01f) }
        )
        for (builder in invalidConfigs) {
            var caught: Text2SpeechException? = null
            try {
                builder()
            } catch (e: Text2SpeechException) {
                caught = e
            }
            expect(caught?.errorCode).toEqual(Text2SpeechErrorCode.INVALID_OPTIONS)
        }
    }

    it("parses eSpeak voice catalog edge cases and clamps CLI rate, pitch, and volume") {
        expect(EspeakVoiceParser.parseVoicesOutput("")).toEqual(emptyList<SpeechVoice>())
        expect(EspeakVoiceParser.parseVoicesOutput("Pty Language Age/Gender VoiceName File\nbad line\nnotnum en --/M Bad")).toEqual(emptyList<SpeechVoice>())

        val noDefaultEnglishSample = """
            Pty Language       Age/Gender VoiceName          File                 Other Languages
             5  de_de           40/FEMALE  German_Voice
             4  fr-fr           --/-       French_Voice       roa/fr               (fr 5)
             6  pt_br           25/M       Portuguese_Brazil  roa/pt-br
        """.trimIndent()
        val parsed = EspeakVoiceParser.parseVoicesOutput(noDefaultEnglishSample)
        expect(parsed.size).toEqual(3)
        expect(parsed[0].id).toEqual("de_de")
        expect(parsed[0].name).toEqual("German Voice")
        expect(parsed[0].languageTag).toEqual("de-DE")
        expect(parsed[0].gender).toEqual(SpeechVoiceGender.FEMALE)
        expect(parsed[0].isDefault).toBe(true) // fallback to index 0 when no English voice exists
        expect(parsed[1].id).toEqual("roa/fr")
        expect(parsed[1].gender).toEqual(SpeechVoiceGender.UNSPECIFIED)
        expect(parsed[2].languageTag).toEqual("pt-BR")
        expect(parsed[2].gender).toEqual(SpeechVoiceGender.MALE)

        // Priority fallback picks first en* voice when priority != 2
        val enFallback = EspeakVoiceParser.parseVoicesOutput(
            " 5 es --/F Spanish es\n 5 en_au --/M Australian gmw/en-au\n"
        )
        expect(enFallback[0].isDefault).toBe(false)
        expect(enFallback[1].isDefault).toBe(true)
        expect(enFallback[1].languageTag).toEqual("en-AU")

        // Clamping lower and upper bounds in buildCliArgs and languageTag fallback when voiceId is blank
        val lowArgs = EspeakVoiceParser.buildCliArgs(
            SpeechOptions(voiceId = "   ", languageTag = "en-US", rate = 0.1f, pitch = 0.001f, volume = 0.0f),
            "Quiet"
        )
        expect(lowArgs).toEqual(listOf("-v", "en-US", "-s", "80", "-p", "0", "-a", "0", "--", "Quiet"))

        val highArgs = EspeakVoiceParser.buildCliArgs(
            SpeechOptions(rate = 10.0f, pitch = 5.0f, volume = 1.0f),
            "Fast"
        )
        expect(highArgs).toEqual(listOf("-s", "450", "-p", "99", "-a", "100", "--", "Fast"))
    }

    it("enforces FIFO utterance queue, single-handle cancel, pause/resume capability checks, and speak throw cleanup") {
        val fake = FakeText2SpeechNativeImpl(supportsPauseResume = false)
        fake.autoCompleteOnSpeak = false
        val engine = Text2SpeechEngine(fake)

        val h1 = engine.speak("One")
        val h2 = engine.speak("Two")
        val h3 = engine.speak("Three")
        expect(fake.activeIds).toEqual(listOf(h1.id, h2.id, h3.id))
        expect(h1.status).toEqual(SpeechUtteranceStatus.SPEAKING)
        expect(h2.status).toEqual(SpeechUtteranceStatus.SPEAKING)

        // Unsupported pause/resume throws UnsupportedBackendCapabilityException
        var pauseEx: UnsupportedBackendCapabilityException? = null
        try {
            engine.pause()
        } catch (e: UnsupportedBackendCapabilityException) {
            pauseEx = e
        }
        expect(pauseEx?.capability).toEqual("text2speech.pause")
        expect(pauseEx?.backendName).toEqual("fake-tts")

        var resumeEx: UnsupportedBackendCapabilityException? = null
        try {
            engine.resume()
        } catch (e: UnsupportedBackendCapabilityException) {
            resumeEx = e
        }
        expect(resumeEx?.capability).toEqual("text2speech.resume")

        // Cancelling h2 only cancels h2 while keeping h1 and h3 queued/speaking
        h2.cancel()
        expect(h2.awaitCompletion()).toEqual(SpeechUtteranceStatus.CANCELLED)
        expect(h2.isDone).toBe(true)
        expect(fake.activeIds).toEqual(listOf(h1.id, h3.id))

        // Complete h1 then h3 in FIFO order
        fake.completeUtterance(h1.id, "One")
        expect(h1.awaitCompletion()).toEqual(SpeechUtteranceStatus.COMPLETED)
        expect(h3.isDone).toBe(false)
        fake.completeUtterance(h3.id, "Three")
        expect(h3.awaitCompletion()).toEqual(SpeechUtteranceStatus.COMPLETED)
        expect(engine.status).toEqual(SpeechStatus.IDLE)

        // Exception thrown synchronously from nativeImpl.speak fails fast and cleans up
        fake.throwOnSpeak = IllegalStateException("Driver crashed")
        var thrown: Throwable? = null
        try {
            engine.speak("Boom")
        } catch (t: Throwable) {
            thrown = t
        }
        expect(thrown is IllegalStateException).toBe(true)

        // Disposed engine throws Text2SpeechErrorCode.DISPOSED across all operations
        engine.dispose()
        expect(engine.isSupported).toBe(false)
        expect(engine.status).toEqual(SpeechStatus.IDLE)
        var disposedErr: Text2SpeechException? = null
        try {
            engine.speak("After dispose")
        } catch (e: Text2SpeechException) {
            disposedErr = e
        }
        expect(disposedErr?.errorCode).toEqual(Text2SpeechErrorCode.DISPOSED)
    }

    it("covers Text2SpeechStateSupport voice matching, Text2SpeechRegistry driver wrapping, and Text2Speech global APIs") {
        val voices = listOf(
            SpeechVoice("v1", "Samantha", "en_us"),
            SpeechVoice("v2", "Thomas", "fr-FR"),
            SpeechVoice("v3", "Karen", "en-AU")
        )
        expect(Text2SpeechStateSupport.matchVoice(voices, "V1", null)?.id).toEqual("v1")
        expect(Text2SpeechStateSupport.matchVoice(voices, "thomas", null)?.id).toEqual("v2")
        expect(Text2SpeechStateSupport.matchVoice(voices, "missing", "en-US")).toBeNull()
        expect(Text2SpeechStateSupport.matchVoice(voices, null, "en-US")?.id).toEqual("v1")
        expect(Text2SpeechStateSupport.matchVoice(voices, null, "en-GB")?.id).toEqual("v1")
        expect(Text2SpeechStateSupport.matchVoice(voices, null, "ja-JP")).toBeNull()
        expect(Text2SpeechStateSupport.normalizeLanguageTag("  EN_us ")).toEqual("en-us")

        // UnsupportedText2SpeechNativeImpl covers every throwing method
        val unsupported = UnsupportedText2SpeechNativeImpl("test-unsupported", "Not available")
        expectUnsupported { unsupported.speak("u1", "hi", SpeechOptions()) }
        expectUnsupported { unsupported.cancelUtterance("u1") }
        expectUnsupported { unsupported.pause() }
        expectUnsupported { unsupported.resume() }
        expectUnsupported { unsupported.stop() }
        expectUnsupported { unsupported.listVoices() }
        expectUnsupported { unsupported.defaultVoice() }
        expectUnsupported { unsupported.defaultSettings() }
        unsupported.dispose()
        expect(unsupported.isDisposed).toBe(true)

        // Text2Speech global singleton and Text2SpeechRegistry wrapper
        val fakeDriver = FakeText2SpeechNativeImpl()
        Text2SpeechRegistry.registerDriverFactory { _ -> { fakeDriver } }
        try {
            expect(Text2Speech.isSupported()).toBe(true)
            expect(Text2Speech.capabilities().backendId).toEqual("fake-tts")
            Text2Speech.requireSupported()
            expect(Text2Speech.listVoices().size).toEqual(2)
            expect(Text2Speech.defaultVoice()?.id).toEqual("sys-default")
            expect(Text2Speech.defaultSettings().rate).toEqual(1.0f)

            val status = Text2Speech.speakAsync("Global speak")
            expect(status).toEqual(SpeechUtteranceStatus.COMPLETED)
            val handle = Text2Speech.speak("Global sync")
            expect(handle.status).toEqual(SpeechUtteranceStatus.COMPLETED)
            Text2Speech.stop()

            val wrappedEngine = Text2SpeechRegistry.createEngine(fakeDriver as Text2SpeechDriver)
            expect(wrappedEngine.isSupported).toBe(true)
            wrappedEngine.dispose()
        } finally {
            Text2SpeechRegistry.resetAll()
        }
    }

    it("covers DriverNativeAdapter delegation, nested wrappers, UnsupportedText2SpeechProvider, and StateSupport edge cases") {
        // Pure Text2SpeechDriver (not Text2SpeechNativeImpl) exercises DriverNativeAdapter completely
        val delegate = FakeText2SpeechNativeImpl()
        var driverListener: Text2SpeechListener? = null
        val plainDriver = object : Text2SpeechDriver {
            override val capabilities: Text2SpeechCapabilities get() = delegate.capabilities
            override val status: SpeechStatus get() = delegate.status
            override val isDisposed: Boolean get() = delegate.isDisposed
            override fun setListener(listener: Text2SpeechListener?) {
                driverListener = listener
                delegate.setListener(listener)
            }
            override fun speak(utteranceId: String, text: String, options: SpeechOptions) =
                delegate.speak(utteranceId, text, options)
            override fun cancelUtterance(utteranceId: String) = delegate.cancelUtterance(utteranceId)
            override fun pause() = delegate.pause()
            override fun resume() = delegate.resume()
            override fun stop() = delegate.stop()
            override fun listVoices(): List<SpeechVoice> = delegate.listVoices()
            override fun defaultVoice(): SpeechVoice? = delegate.defaultVoice()
            override fun defaultSettings(): SpeechDefaultSettings = delegate.defaultSettings()
            override fun dispose() = delegate.dispose()
        }

        // Chained registerDriverFactory + clearDriverWrapper
        Text2SpeechRegistry.registerDriverFactory { _ -> { plainDriver } }
        Text2SpeechRegistry.registerDriverFactory { prev -> { prev() } }
        try {
            val engine = Text2Speech.createEngine()
            val seenEvents = mutableListOf<Text2SpeechEvent>()
            val disp = engine.addListener(Text2SpeechListener { seenEvents.add(it) })
            expect(driverListener).toBeNotNull()
            expect(engine.listVoices().size).toEqual(2)
            expect(engine.defaultVoice()?.id).toEqual("sys-default")
            expect(engine.defaultSettings().rate).toEqual(1.0f)

            delegate.autoCompleteOnSpeak = false
            val h1 = engine.speak("First")
            val h2 = engine.speak("Second")
            // Null-id PAUSED & RESUMED broadcast transitions active handles
            delegate.emit(Text2SpeechEvent(Text2SpeechEventType.PAUSED, null, status = SpeechStatus.PAUSED))
            expect(h1.status).toEqual(SpeechUtteranceStatus.PAUSED)
            expect(h2.status).toEqual(SpeechUtteranceStatus.PAUSED)
            delegate.emit(Text2SpeechEvent(Text2SpeechEventType.RESUMED, null, status = SpeechStatus.SPEAKING))
            expect(h1.status).toEqual(SpeechUtteranceStatus.SPEAKING)
            expect(h2.status).toEqual(SpeechUtteranceStatus.SPEAKING)
            delegate.emit(Text2SpeechEvent(Text2SpeechEventType.STATUS_CHANGED, null, status = SpeechStatus.SPEAKING))

            engine.pause()
            engine.resume()
            h1.cancel()
            expect(h1.awaitCompletion()).toEqual(SpeechUtteranceStatus.CANCELLED)

            // Disposing engine while h2 is still pending cancels pending handles
            engine.dispose()
            expect(h2.status).toEqual(SpeechUtteranceStatus.CANCELLED)
            disp.dispose()
            expect(seenEvents.isNotEmpty()).toBe(true)

            Text2SpeechRegistry.clearDriverWrapper()
        } finally {
            Text2SpeechRegistry.resetAll()
        }

        // UnsupportedText2SpeechProvider & throwing Text2Speech.capabilities() fallback
        val unsupportedEngine = UnsupportedText2SpeechProvider.createEngine("headless-test", "Headless mode")
        expect(unsupportedEngine.isSupported).toBe(false)
        expect(Text2Speech.isSupported()).toBe(false)
        unsupportedEngine.dispose()

        Text2SpeechRegistry.factory = { throw IllegalStateException("Probe boom") }
        try {
            expect(Text2Speech.isSupported()).toBe(false)
            expect(Text2Speech.capabilities().unavailableReason).toEqual("Probe boom")
        } finally {
            Text2SpeechRegistry.resetAll()
        }
    }
}
