package com.nexustools.genericui.ext.text2speech.swing

import com.nexustools.genericui.ext.text2speech.EspeakVoiceParser
import com.nexustools.genericui.ext.text2speech.SpeechOptions
import com.nexustools.genericui.ext.text2speech.SpeechQueueMode
import com.nexustools.genericui.ext.text2speech.SpeechStatus
import com.nexustools.genericui.ext.text2speech.SpeechUtteranceStatus
import com.nexustools.genericui.ext.text2speech.Text2SpeechErrorCode
import com.nexustools.genericui.ext.text2speech.Text2SpeechEngine
import com.nexustools.genericui.ext.text2speech.Text2SpeechRegistry
import com.nexustools.genericui.ext.text2speech.Text2SpeechUnsupportedException
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.genericui.ext.text2speech.SpeechDefaultSettings
import com.nexustools.genericui.ext.text2speech.SpeechVoice
import com.nexustools.genericui.ext.text2speech.Text2SpeechCapabilities
import com.nexustools.genericui.ext.text2speech.Text2SpeechEvent
import com.nexustools.genericui.ext.text2speech.Text2SpeechEventType
import com.nexustools.genericui.ext.text2speech.Text2SpeechException
import kotlin.math.abs

@JestSuite
val jvmHostText2SpeechSuite: JestSuiteNode = jestSuite("JvmHostText2SpeechTest") {
    afterEach {
        Text2SpeechRegistry.resetToPlatformDefault()
    }

    it("probes live JVM host text-to-speech capabilities and speaks on Windows host", timeoutMs = 20_000L) {
        val osName = System.getProperty("os.name").orEmpty().lowercase()
        val engine = SwingText2SpeechProvider.createEngine()
        try {
            if ("win" in osName) {
                expect(engine.isSupported).toBe(true)
                expect(engine.capabilities.isSupported).toBe(true)
                expect(engine.capabilities.obeysSystemDefaults).toBe(true)
                expect(engine.capabilities.supportsPauseResume).toBe(true)

                val voices = engine.listVoices()
                expect(voices.isNotEmpty()).toBe(true)
                expect(engine.defaultVoice()).toBeNotNull()

                val defaults = engine.defaultSettings()
                expect(defaults.rate > 0f).toBe(true)
                expect(defaults.volume in 0f..1f).toBe(true)

                val handle = engine.speak(
                    "Generic U I Swing host synthesis verification",
                    SpeechOptions(volume = 0.0f)
                )
                engine.stop()
                val terminal = handle.awaitCompletion()
                expect(
                    terminal == SpeechUtteranceStatus.CANCELLED || terminal == SpeechUtteranceStatus.COMPLETED
                ).toBe(true)
            } else {
                // Non-Windows hosts still probe cleanly without throwing.
                expect(engine.capabilities).toBeNotNull()
            }
        } finally {
            engine.dispose()
        }
    }

    it("fails fast with Text2SpeechUnsupportedException when Linux eSpeak library is missing") {
        val missingDriver = JvmLinuxEspeakDriver(libraryCandidates = emptyList())
        val engine = Text2SpeechEngine(SwingText2SpeechImpl(driver = missingDriver))
        try {
            expect(engine.isSupported).toBe(false)
            expect(engine.capabilities.isSupported).toBe(false)
            expect(engine.status).toEqual(SpeechStatus.UNSUPPORTED)

            var caughtSpeak: Throwable? = null
            try {
                engine.speak("Hello")
            } catch (t: Throwable) {
                caughtSpeak = t
            }
            expect(caughtSpeak is Text2SpeechUnsupportedException).toBe(true)

            var caughtVoices: Throwable? = null
            try {
                engine.listVoices()
            } catch (t: Throwable) {
                caughtVoices = t
            }
            expect(caughtVoices is Text2SpeechUnsupportedException).toBe(true)

            var caughtDefaults: Throwable? = null
            try {
                engine.defaultSettings()
            } catch (t: Throwable) {
                caughtDefaults = t
            }
            expect(caughtDefaults is Text2SpeechUnsupportedException).toBe(true)
        } finally {
            engine.dispose()
        }
    }

    it("parses eSpeak voice output and preserves null defaults in CLI args") {
        val voices = EspeakVoiceParser.parseVoicesOutput(
            " 2 en-us --/M English_(America) gmw/en-us\n"
        )
        expect(voices.size).toEqual(1)
        expect(voices[0].id).toEqual("gmw/en-us")
        expect(voices[0].isDefault).toBe(true)
        expect(EspeakVoiceParser.buildCliArgs(SpeechOptions(), "hi")).toEqual(listOf("--", "hi"))
    }

    it("converts normalized speech rates for SAPI5 and probes host FFM drivers without CLI fallbacks") {
        expect(JvmWindowsSapiDriver.normalizedToSapiRate(1.0f)).toEqual(0)
        expect(JvmWindowsSapiDriver.normalizedToSapiRate(0.25f)).toEqual(-10)
        expect(JvmWindowsSapiDriver.normalizedToSapiRate(4.0f)).toEqual(10)
        expect(abs(JvmWindowsSapiDriver.sapiRateToNormalized(0) - 1.0f) < 0.001f).toBe(true)
        expect(abs(JvmWindowsSapiDriver.sapiRateToNormalized(5) - 2.0f) < 0.001f).toBe(true)
        expect(abs(JvmWindowsSapiDriver.sapiRateToNormalized(-5) - 0.5f) < 0.001f).toBe(true)

        val driver = JvmWindowsSapiDriver()
        val osName = System.getProperty("os.name").orEmpty().lowercase()
        if ("win" !in osName) {
            expect(driver.probeSupport()).toBe(false)
            expect(driver.capabilities.isSupported).toBe(false)
        } else {
            expect(driver.capabilities).toBeNotNull()
        }
        driver.dispose()
    }

    it("fails fast on Swing null driver and unsupported Linux eSpeak pause/resume") {
        val missingEspeak = JvmLinuxEspeakDriver(libraryCandidates = emptyList())
        expect(missingEspeak.probeSupport()).toBe(false)
        expect(missingEspeak.capabilities.isSupported).toBe(false)
        expect(missingEspeak.capabilities.supportsPauseResume).toBe(false)

        var linuxPauseThrew = false
        try { missingEspeak.pause() } catch (_: Text2SpeechUnsupportedException) { linuxPauseThrew = true }
        expect(linuxPauseThrew).toBe(true)
        var linuxResumeThrew = false
        try { missingEspeak.resume() } catch (_: Text2SpeechUnsupportedException) { linuxResumeThrew = true }
        expect(linuxResumeThrew).toBe(true)
        missingEspeak.dispose()

        val macDriver = JvmMacosSayDriver()
        val macEngine = Text2SpeechEngine(SwingText2SpeechImpl(driver = macDriver))
        if (!macDriver.probeSupport()) {
            expect(macDriver.capabilities.isSupported).toBe(false)
            var macSpeakThrew = false
            try { macEngine.speak("hello") } catch (_: Text2SpeechUnsupportedException) { macSpeakThrew = true }
            expect(macSpeakThrew).toBe(true)
        }
        macEngine.dispose()

        val nullDriverEngine = Text2SpeechEngine(SwingText2SpeechImpl(driver = null))
        expect(nullDriverEngine.isSupported).toBe(false)
        expect(nullDriverEngine.status).toEqual(SpeechStatus.UNSUPPORTED)
        var nullSpeakThrew = false
        try { nullDriverEngine.speak("hello") } catch (_: Text2SpeechUnsupportedException) { nullSpeakThrew = true }
        expect(nullSpeakThrew).toBe(true)
        nullDriverEngine.dispose()
    }

    it("exercises SwingText2SpeechImpl delegation and disposed FFM host drivers") {
        // 1. SwingText2SpeechImpl full delegation + pause/resume capability checks
        val events = mutableListOf<Text2SpeechEvent>()
        var stopped = false
        var pausedCount = 0
        var resumedCount = 0
        val cancelledIds = mutableListOf<String>()
        val fakeDriver = object : SwingHostTtsDriver {
            override val backendId: String = "fake-swing-driver"
            override val capabilities: Text2SpeechCapabilities = Text2SpeechCapabilities(
                isSupported = true,
                backendId = "fake-swing-driver",
                supportsVoiceSelection = true,
                supportsLanguageSelection = true,
                supportsRate = true,
                supportsPitch = true,
                supportsVolume = true,
                supportsPauseResume = true,
                supportsQueueFlush = true
            )
            override fun probeSupport(): Boolean = true
            override fun listVoices(): List<SpeechVoice> = listOf(SpeechVoice("v1", "Voice 1", "en-US", isDefault = true))
            override fun defaultVoice(): SpeechVoice? = listVoices().first()
            override fun defaultSettings(): SpeechDefaultSettings = SpeechDefaultSettings("v1", "en-US", 1.0f, 1.0f, 1.0f)
            override fun speak(utteranceId: String, text: String, options: SpeechOptions, onEvent: (Text2SpeechEvent) -> Unit) {
                onEvent(Text2SpeechEvent(Text2SpeechEventType.STARTED, utteranceId, text, status = SpeechStatus.SPEAKING))
                onEvent(Text2SpeechEvent(Text2SpeechEventType.COMPLETED, utteranceId, text, status = SpeechStatus.IDLE))
            }
            override fun cancelUtterance(utteranceId: String) { cancelledIds.add(utteranceId) }
            override fun pause() { pausedCount++ }
            override fun resume() { resumedCount++ }
            override fun stop() { stopped = true }
            override fun dispose() {}
        }
        val swingImpl = SwingText2SpeechImpl(driver = fakeDriver)
        swingImpl.setListener { events.add(it) }
        expect(swingImpl.listVoices().size).toEqual(1)
        expect(swingImpl.defaultVoice()?.id).toEqual("v1")
        expect(swingImpl.defaultSettings().defaultVoiceId).toEqual("v1")
        swingImpl.speak("u-1", "Test", SpeechOptions())
        swingImpl.pause()
        swingImpl.resume()
        swingImpl.cancelUtterance("u-1")
        swingImpl.stop()
        expect(pausedCount).toEqual(1)
        expect(resumedCount).toEqual(1)
        expect(stopped).toBe(true)
        expect(cancelledIds).toEqual(listOf("u-1"))
        swingImpl.dispose()
        expect(swingImpl.isDisposed).toBe(true)
        var disposedThrew = false
        try { swingImpl.stop() } catch (e: Text2SpeechException) {
            disposedThrew = e.errorCode == Text2SpeechErrorCode.DISPOSED
        }
        expect(disposedThrew).toBe(true)

        // 2. Disposed guards on native FFM drivers without spawning external processes
        val espeakDriver = JvmLinuxEspeakDriver(libraryCandidates = emptyList())
        expect(espeakDriver.capabilities.unavailableReason).toBeNotNull()
        espeakDriver.dispose()
        espeakDriver.dispose()
        expect(espeakDriver.probeSupport()).toBe(false)

        val sapiDriver = JvmWindowsSapiDriver()
        sapiDriver.dispose()
        sapiDriver.dispose()
        expect(sapiDriver.probeSupport()).toBe(false)
        var sapiDisposedErr = false
        try {
            sapiDriver.listVoices()
        } catch (ex: Text2SpeechException) {
            sapiDisposedErr = ex.errorCode == Text2SpeechErrorCode.DISPOSED
        }
        expect(sapiDisposedErr).toBe(true)
    }
}
