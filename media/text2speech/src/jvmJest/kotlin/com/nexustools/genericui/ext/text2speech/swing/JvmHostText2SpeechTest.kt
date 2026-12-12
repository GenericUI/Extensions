package com.nexustools.genericui.ext.text2speech.swing

import com.nexustools.genericui.ext.text2speech.EspeakVoiceParser
import com.nexustools.genericui.ext.text2speech.SpeechOptions
import com.nexustools.genericui.ext.text2speech.SpeechQueueMode
import com.nexustools.genericui.ext.text2speech.SpeechStatus
import com.nexustools.genericui.ext.text2speech.SpeechUtteranceStatus
import com.nexustools.genericui.ext.text2speech.SpeechVoiceGender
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
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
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

    it("fails fast with Text2SpeechUnsupportedException when Linux eSpeak binary is missing") {
        val missingDriver = JvmLinuxEspeakDriver(binaryCandidates = emptyList(), pathOverride = "")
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

    it("builds JvmWindowsSapiDriver commands and parses SAPI voice, ready, and event protocol lines") {
        val driver = JvmWindowsSapiDriver(powershellExecutable = "/nonexistent/powershell.exe")
        expect(driver.probeSupport()).toBe(false)
        expect(driver.capabilities.isSupported).toBe(false)

        val cmd = driver.buildSpeakCommand(
            utteranceId = "utt-42",
            text = "Hello & <world>",
            options = SpeechOptions(
                voiceId = "Microsoft Zira Desktop",
                languageTag = "en-US",
                rate = 1.5f,
                pitch = 1.1f,
                volume = 0.75f,
                queueMode = SpeechQueueMode.FLUSH
            )
        )
        val cmdParts = cmd.split('|')
        expect(cmdParts.size).toEqual(9)
        expect(cmdParts[0]).toEqual("SPEAK")
        expect(cmdParts[1]).toEqual("utt-42")
        expect(cmdParts[2]).toEqual("FLUSH")
        expect(String(Base64.getDecoder().decode(cmdParts[3]), StandardCharsets.UTF_8)).toEqual("Microsoft Zira Desktop")
        expect(String(Base64.getDecoder().decode(cmdParts[4]), StandardCharsets.UTF_8)).toEqual("en-US")
        expect(cmdParts[5]).toEqual("1.5")
        expect(cmdParts[6]).toEqual("1.1")
        expect(cmdParts[7]).toEqual("0.75")
        expect(String(Base64.getDecoder().decode(cmdParts[8]), StandardCharsets.UTF_8)).toEqual("Hello & <world>")

        val defaultCmd = driver.buildSpeakCommand("utt-43", "Default", SpeechOptions())
        val defaultParts = defaultCmd.split('|')
        expect(defaultParts[2]).toEqual("QUEUE")
        expect(defaultParts[3]).toEqual("")
        expect(defaultParts[4]).toEqual("")
        expect(defaultParts[5]).toEqual("")
        expect(defaultParts[6]).toEqual("")
        expect(defaultParts[7]).toEqual("")

        fun b64(s: String): String = Base64.getEncoder().encodeToString(s.toByteArray(StandardCharsets.UTF_8))

        val femaleVoice = driver.parseVoiceLine(
            listOf("TTS:VOICE", b64("id-zira"), b64("Microsoft Zira"), b64("en-US"), "Female", "1")
        )
        expect(femaleVoice).toBeNotNull()
        expect(femaleVoice?.gender).toEqual(SpeechVoiceGender.FEMALE)
        expect(femaleVoice?.isDefault).toBe(true)

        val maleVoice = driver.parseVoiceLine(
            listOf("TTS:VOICE", b64("id-david"), b64("Microsoft David"), b64("en-US"), "Male", "0")
        )
        expect(maleVoice?.gender).toEqual(SpeechVoiceGender.MALE)
        expect(maleVoice?.isDefault).toBe(false)

        val neutralVoice = driver.parseVoiceLine(
            listOf("TTS:VOICE", b64("id-neutral"), b64("Neutral"), b64(""), "Neutral", "0")
        )
        expect(neutralVoice?.languageTag).toEqual("und")
        expect(neutralVoice?.gender).toEqual(SpeechVoiceGender.NEUTRAL)
        expect(driver.parseVoiceLine(listOf("TTS:VOICE", "short"))).toBeNull()

        val startedEv = driver.parseProtocolEvent(listOf("TTS:EVENT", "STARTED", "utt-42"))
        expect(startedEv?.status).toEqual(SpeechStatus.SPEAKING)
        val boundaryEv = driver.parseProtocolEvent(listOf("TTS:EVENT", "BOUNDARY", "utt-42", "6", "5"))
        expect(boundaryEv?.charIndex).toEqual(6)
        expect(boundaryEv?.charLength).toEqual(5)
        val pausedEv = driver.parseProtocolEvent(listOf("TTS:EVENT", "PAUSED", "utt-42"))
        expect(pausedEv?.status).toEqual(SpeechStatus.PAUSED)
        val resumedEv = driver.parseProtocolEvent(listOf("TTS:EVENT", "RESUMED", "utt-42"))
        expect(resumedEv?.status).toEqual(SpeechStatus.SPEAKING)
        val completedEv = driver.parseProtocolEvent(listOf("TTS:EVENT", "COMPLETED", "utt-42"))
        expect(completedEv?.status).toEqual(SpeechStatus.IDLE)
        val cancelledEv = driver.parseProtocolEvent(listOf("TTS:EVENT", "CANCELLED", "utt-42"))
        expect(cancelledEv?.status).toEqual(SpeechStatus.IDLE)
        val voiceNotFoundEv = driver.parseProtocolEvent(
            listOf("TTS:EVENT", "ERROR", "utt-42", "VOICE_NOT_FOUND", b64("Missing Zira"))
        )
        expect(voiceNotFoundEv?.errorCode).toEqual(Text2SpeechErrorCode.VOICE_NOT_FOUND)
        expect(voiceNotFoundEv?.errorMessage).toEqual("Missing Zira")
        val engineErrEv = driver.parseProtocolEvent(
            listOf("TTS:EVENT", "ERROR", "utt-42", "ENGINE_FAILURE", b64("Synth error"))
        )
        expect(engineErrEv?.errorCode).toEqual(Text2SpeechErrorCode.ENGINE_FAILURE)
        expect(driver.parseProtocolEvent(listOf("TTS:EVENT", "UNKNOWN", "utt-42"))).toBeNull()
        driver.dispose()
    }

    it("fails fast on missing macOS say binary, Swing null driver, and unsupported Linux eSpeak pause/resume") {
        val missingMacDriver = JvmMacosSayDriver(sayExecutable = "/nonexistent/genericui_say_binary")
        expect(missingMacDriver.probeSupport()).toBe(false)
        expect(missingMacDriver.capabilities.isSupported).toBe(false)

        val macEngine = Text2SpeechEngine(SwingText2SpeechImpl(driver = missingMacDriver))
        var macSpeakThrew = false
        try { macEngine.speak("hello") } catch (_: Text2SpeechUnsupportedException) { macSpeakThrew = true }
        expect(macSpeakThrew).toBe(true)

        var macPauseThrew = false
        try { missingMacDriver.pause() } catch (_: Text2SpeechUnsupportedException) { macPauseThrew = true }
        expect(macPauseThrew).toBe(true)

        var macResumeThrew = false
        try { missingMacDriver.resume() } catch (_: Text2SpeechUnsupportedException) { macResumeThrew = true }
        expect(macResumeThrew).toBe(true)
        macEngine.dispose()

        val missingEspeak = JvmLinuxEspeakDriver(binaryCandidates = emptyList(), pathOverride = "")
        var linuxPauseThrew = false
        try { missingEspeak.pause() } catch (_: Text2SpeechUnsupportedException) { linuxPauseThrew = true }
        expect(linuxPauseThrew).toBe(true)
        var linuxResumeThrew = false
        try { missingEspeak.resume() } catch (_: Text2SpeechUnsupportedException) { linuxResumeThrew = true }
        expect(linuxResumeThrew).toBe(true)
        missingEspeak.dispose()

        val nullDriverEngine = Text2SpeechEngine(SwingText2SpeechImpl(driver = null))
        expect(nullDriverEngine.isSupported).toBe(false)
        expect(nullDriverEngine.status).toEqual(SpeechStatus.UNSUPPORTED)
        var nullSpeakThrew = false
        try { nullDriverEngine.speak("hello") } catch (_: Text2SpeechUnsupportedException) { nullSpeakThrew = true }
        expect(nullSpeakThrew).toBe(true)
        nullDriverEngine.dispose()
    }

    it("exercises SwingText2SpeechImpl delegation, JvmMacosSayDriver CLI paths, JvmLinuxEspeakDriver CLI paths, and SAPI ready/error events") {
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

        // 2. JvmMacosSayDriver & JvmLinuxEspeakDriver subprocess execution with portable temp script
        val isWin = "win" in System.getProperty("os.name").orEmpty().lowercase()
        val ext = if (isWin) ".bat" else ".sh"
        val sayScript = File.createTempFile("genericui_say_", ext)
        val espeakScript = File.createTempFile("genericui_espeak_", ext)
        try {
            if (isWin) {
                sayScript.writeText(
                    "@echo off\r\nif \"%1\"==\"-v\" if \"%2\"==\"?\" (\r\n  echo Alex en_US # US Voice\r\n  echo Amelie fr_CA # FR Voice\r\n  exit /b 0\r\n)\r\nexit /b 0\r\n"
                )
                espeakScript.writeText(
                    "@echo off\r\nif \"%1\"==\"--voices\" (\r\n  echo Pty Language Age/Gender VoiceName File\r\n  echo  2 en-us 30/F English_US gmw/en-us\r\n  exit /b 0\r\n)\r\nexit /b 0\r\n"
                )
            } else {
                sayScript.writeText(
                    "#!/bin/sh\nif [ \"$1\" = \"-v\" ] && [ \"$2\" = \"?\" ]; then\n  echo \"Alex en_US # US Voice\"\n  echo \"Amelie fr_CA # FR Voice\"\n  exit 0\nfi\nexit 0\n"
                )
                espeakScript.writeText(
                    "#!/bin/sh\nif [ \"$1\" = \"--voices\" ]; then\n  echo \"Pty Language Age/Gender VoiceName File\"\n  echo \" 2 en-us 30/F English_US gmw/en-us\"\n  exit 0\nfi\nexit 0\n"
                )
                sayScript.setExecutable(true)
                espeakScript.setExecutable(true)
            }

            val macDriver = JvmMacosSayDriver(sayExecutable = sayScript.absolutePath)
            expect(macDriver.probeSupport()).toBe(true)
            expect(macDriver.capabilities.isSupported).toBe(true)
            val macVoices = macDriver.listVoices()
            expect(macVoices.size).toEqual(2)
            expect(macDriver.defaultVoice()?.id).toEqual("Alex")
            expect(macDriver.defaultSettings().defaultLanguageTag).toEqual("en-US")

            val macLatch = CountDownLatch(1)
            val macTypes = mutableListOf<Text2SpeechEventType>()
            macDriver.speak(
                "mac-1",
                "Hello Mac",
                SpeechOptions(languageTag = "fr-CA", rate = 1.2f, queueMode = SpeechQueueMode.FLUSH)
            ) { ev ->
                macTypes.add(ev.type)
                if (ev.type == Text2SpeechEventType.COMPLETED || ev.type == Text2SpeechEventType.ERROR || ev.type == Text2SpeechEventType.CANCELLED) {
                    macLatch.countDown()
                }
            }
            expect(macLatch.await(5L, TimeUnit.SECONDS)).toBe(true)
            expect(macTypes.contains(Text2SpeechEventType.STARTED)).toBe(true)
            expect(macTypes.contains(Text2SpeechEventType.COMPLETED)).toBe(true)
            macDriver.cancelUtterance("mac-1")
            macDriver.stop()
            macDriver.dispose()

            val espeakDriver = JvmLinuxEspeakDriver(binaryCandidates = listOf(espeakScript.absolutePath))
            expect(espeakDriver.probeSupport()).toBe(true)
            expect(espeakDriver.capabilities.isSupported).toBe(true)
            val espeakVoices = espeakDriver.listVoices()
            expect(espeakVoices.size).toEqual(1)
            expect(espeakDriver.defaultVoice()?.id).toEqual("gmw/en-us")
            expect(espeakDriver.defaultSettings().defaultVoiceId).toEqual("gmw/en-us")

            val espeakLatch = CountDownLatch(1)
            val espeakTypes = mutableListOf<Text2SpeechEventType>()
            espeakDriver.speak(
                "esp-1",
                "Hello Linux",
                SpeechOptions(voiceId = "gmw/en-us", rate = 1.1f, pitch = 1.0f, volume = 0.8f, queueMode = SpeechQueueMode.FLUSH)
            ) { ev ->
                espeakTypes.add(ev.type)
                if (ev.type == Text2SpeechEventType.COMPLETED || ev.type == Text2SpeechEventType.ERROR || ev.type == Text2SpeechEventType.CANCELLED) {
                    espeakLatch.countDown()
                }
            }
            expect(espeakLatch.await(5L, TimeUnit.SECONDS)).toBe(true)
            expect(espeakTypes.contains(Text2SpeechEventType.STARTED)).toBe(true)
            expect(espeakTypes.contains(Text2SpeechEventType.COMPLETED)).toBe(true)
            espeakDriver.cancelUtterance("esp-1")
            espeakDriver.stop()
            espeakDriver.dispose()
        } finally {
            sayScript.delete()
            espeakScript.delete()
        }

        // 3. JvmWindowsSapiDriver missing exe fail-fast + mock SAPI protocol handshake
        fun b64(s: String): String = Base64.getEncoder().encodeToString(s.toByteArray(StandardCharsets.UTF_8))
        val badSapi = JvmWindowsSapiDriver(powershellExecutable = "/nonexistent/genericui_missing_pwsh.exe")
        var initFailed = false
        try {
            badSapi.listVoices()
        } catch (ex: Text2SpeechException) {
            initFailed = ex.errorCode == Text2SpeechErrorCode.NOT_INITIALIZED
        }
        expect(initFailed).toBe(true)
        badSapi.dispose()

        // Direct SAPI wire protocol parsing (voice lines, ready metadata, and lifecycle events) across all host OSes.
        val parsedDriver = JvmWindowsSapiDriver(powershellExecutable = "/nonexistent/genericui_unused_pwsh.exe")
        val voiceLine = "TTS:VOICE|${b64("v-id")}|${b64("V Name")}|${b64("en-US")}|Female|1"
        val readyLine = "TTS:READY|${b64("v-id")}|${b64("V Name")}|${b64("en-US")}|2|80"
        val parsedVoice = parsedDriver.parseVoiceLine(voiceLine.split('|'))
        expect(parsedVoice).toBeNotNull()
        expect(parsedVoice!!.id).toEqual("v-id")
        expect(parsedVoice.name).toEqual("V Name")
        expect(parsedVoice.languageTag).toEqual("en-US")
        expect(parsedVoice.gender).toEqual(SpeechVoiceGender.FEMALE)
        expect(parsedVoice.isDefault).toBe(true)
        parsedDriver.applyReadyLine(readyLine.split('|'), listOf(parsedVoice))
        expect(parsedDriver.listVoices().size).toEqual(1)
        expect(parsedDriver.defaultVoice()?.id).toEqual("v-id")
        expect(abs(parsedDriver.defaultSettings().volume - 0.8f) < 0.01f).toBe(true)
        val startedEv = parsedDriver.parseProtocolEvent("TTS:EVENT|STARTED|utt-1".split('|'))
        expect(startedEv?.type).toEqual(Text2SpeechEventType.STARTED)
        expect(startedEv?.status).toEqual(SpeechStatus.SPEAKING)
        val boundaryEv = parsedDriver.parseProtocolEvent("TTS:EVENT|BOUNDARY|utt-1|2|5".split('|'))
        expect(boundaryEv?.type).toEqual(Text2SpeechEventType.BOUNDARY)
        expect(boundaryEv?.charIndex).toEqual(2)
        expect(boundaryEv?.charLength).toEqual(5)
        parsedDriver.dispose()

        // Unix / bin/sh mock process handshake (cmd.exe on Windows truncates >8KB CLI args for -EncodedCommand).
        if (!isWin) {
            val sapiMock = File.createTempFile("genericui_sapi_", ext)
            try {
                sapiMock.writeText(
                    "#!/bin/sh\necho \"$voiceLine\"\necho \"$readyLine\"\nread _\n"
                )
                sapiMock.setExecutable(true)
                val mockSapi = JvmWindowsSapiDriver(powershellExecutable = sapiMock.absolutePath)
                expect(mockSapi.probeSupport()).toBe(true)
                expect(mockSapi.listVoices().size).toEqual(1)
                expect(mockSapi.defaultVoice()?.id).toEqual("v-id")
                expect(abs(mockSapi.defaultSettings().volume - 0.8f) < 0.01f).toBe(true)
                mockSapi.dispose()
            } finally {
                sapiMock.delete()
            }
        }
    }
}
