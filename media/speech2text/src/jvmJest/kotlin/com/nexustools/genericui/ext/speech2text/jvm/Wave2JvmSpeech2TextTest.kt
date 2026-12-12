package com.nexustools.genericui.ext.speech2text.jvm

import com.nexustools.genericui.ext.speech2text.Speech2TextListener
import com.nexustools.genericui.ext.speech2text.SpeechGrammar
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionConfig
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionErrorCode
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEvent
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEventKind
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.Base64

private class MockJvmHostSpeech2TextDriver(
    override val backendId: String = "mock-host-driver",
    override val isSupported: Boolean = true,
    override val unavailableReason: String? = null
) : JvmHostSpeech2TextDriver {
    val started = ArrayList<String>()
    val stopped = ArrayList<String>()
    val aborted = ArrayList<String>()
    var disposedCount: Int = 0

    override fun supportedLanguages(): List<String> = if (isSupported) listOf("en-US", "de-DE") else emptyList()

    override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {
        started.add(sessionId)
        listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.START))
        listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
    }

    override fun stop(sessionId: String) {
        stopped.add(sessionId)
    }

    override fun abort(sessionId: String) {
        aborted.add(sessionId)
    }

    override fun dispose() {
        disposedCount++
    }
}

private fun b64Utf8(value: String): String =
    Base64.getEncoder().encodeToString(value.toByteArray(StandardCharsets.UTF_8))

private fun isWindowsHost(): Boolean =
    System.getProperty("os.name").orEmpty().lowercase().contains("win")

private fun probePrefixUtf16LeB64(): String =
    Base64.getEncoder().encodeToString("try {".toByteArray(StandardCharsets.UTF_16LE)).take(6)

private fun createMockPowershellScript(dir: File, probeOk: Boolean, probeErrMsg: String = "No SAPI"): File {
    val probePrefix = probePrefixUtf16LeB64()
    return if (isWindowsHost()) {
        val script = File(dir, "mock-pwsh.bat")
        val content = buildString {
            appendLine("@echo off")
            appendLine("echo %* | findstr /C:\"$probePrefix\" >nul")
            appendLine("if %errorlevel%==0 (")
            if (probeOk) {
                appendLine("  echo S2T:LANG^|${b64Utf8("en-US")}")
                appendLine("  echo S2T:LANG^|${b64Utf8("fr-FR")}")
                appendLine("  echo S2T:PROBE_OK")
            } else {
                appendLine("  echo S2T:PROBE_ERR^|${b64Utf8(probeErrMsg)}")
            }
            appendLine("  exit /b 0")
            appendLine(")")
            appendLine("echo S2T:END")
        }
        script.writeText(content, StandardCharsets.UTF_8)
        script
    } else {
        val script = File(dir, "mock-pwsh.sh")
        val content = buildString {
            appendLine("#!/bin/sh")
            appendLine("case \"$*\" in")
            appendLine("  *$probePrefix*)")
            if (probeOk) {
                appendLine("    echo \"S2T:LANG|${b64Utf8("en-US")}\"")
                appendLine("    echo \"S2T:LANG|${b64Utf8("fr-FR")}\"")
                appendLine("    echo \"S2T:PROBE_OK\"")
            } else {
                appendLine("    echo \"S2T:PROBE_ERR|${b64Utf8(probeErrMsg)}\"")
            }
            appendLine("    exit 0")
            appendLine("    ;;")
            appendLine("esac")
            appendLine("echo \"S2T:START\"")
            appendLine("echo \"S2T:AUDIOSTART\"")
            appendLine("echo \"S2T:SOUNDSTART\"")
            appendLine("echo \"S2T:SPEECHSTART\"")
            appendLine("echo \"S2T:HYPOTHESIS|${b64Utf8("hel")}|0.55\"")
            appendLine("echo \"S2T:RESULT|0.92:${b64Utf8("hello")};0.35:${b64Utf8("halo")}\"")
            appendLine("echo \"S2T:NOMATCH\"")
            appendLine("echo \"S2T:SPEECHEND\"")
            appendLine("echo \"S2T:SOUNDEND\"")
            appendLine("echo \"S2T:AUDIOEND\"")
            appendLine("echo \"S2T:ERROR|no-speech|${b64Utf8("quiet")}\"")
            appendLine("echo \"S2T:END\"")
        }
        script.writeText(content, StandardCharsets.UTF_8)
        script.setExecutable(true)
        script
    }
}

@JestSuite
val wave2JvmSpeech2TextSuite: JestSuiteNode = jestSuite("Wave2JvmSpeech2TextTest") {

    it("covers JvmSpeech2TextProvider with null and mock drivers", timeoutMs = 15_000L) {
        val unsupported = JvmSpeech2TextProvider(driver = null)
        expect(unsupported.backendId).toEqual("jvm-unsupported")
        expect(unsupported.isSupported).toBe(false)
        expect(unsupported.unavailableReason?.contains("No supported host speech-to-text driver")).toBe(true)
        expect(unsupported.supportedLanguages()).toEqual(emptyList<String>())

        val events = ArrayList<SpeechRecognitionEvent>()
        unsupported.start(
            sessionId = "s-null",
            config = SpeechRecognitionConfig(),
            listener = Speech2TextListener { events.add(it) }
        )
        expect(events.map { it.kind }).toEqual(listOf(SpeechRecognitionEventKind.ERROR, SpeechRecognitionEventKind.END))
        expect(events[0].errorCode).toEqual(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
        unsupported.stop("s-null")
        unsupported.abort("s-null")
        unsupported.dispose()

        val mockDriver = MockJvmHostSpeech2TextDriver()
        val provider = JvmSpeech2TextProvider(driver = mockDriver)
        expect(provider.backendId).toEqual("mock-host-driver")
        expect(provider.isSupported).toBe(true)
        expect(provider.unavailableReason).toBeNull()
        expect(provider.supportedLanguages()).toEqual(listOf("en-US", "de-DE"))

        val mockEvents = ArrayList<SpeechRecognitionEvent>()
        provider.start("s-1", SpeechRecognitionConfig(), Speech2TextListener { mockEvents.add(it) })
        provider.stop("s-1")
        provider.abort("s-1")
        provider.dispose()
        expect(mockDriver.started).toEqual(listOf("s-1"))
        expect(mockDriver.stopped).toEqual(listOf("s-1"))
        expect(mockDriver.aborted).toEqual(listOf("s-1"))
        expect(mockDriver.disposedCount).toEqual(1)

        expect(JvmSpeech2TextProvider.detectHostDriver()).toBeNotNull()
    }

    it("covers JvmWindowsSpeech2TextDriver missing executable, failed probe, and mock recognition protocol", timeoutMs = 20_000L) {
        val missingDriver = JvmWindowsSpeech2TextDriver(powershellExecutable = "C:/nonexistent-s2t/missing-powershell.exe")
        expect(missingDriver.backendId).toEqual("jvm-windows-sapi5")
        expect(missingDriver.isSupported).toBe(false)
        expect(missingDriver.unavailableReason?.contains("not found")).toBe(true)
        expect(missingDriver.supportedLanguages()).toEqual(emptyList<String>())

        val missingDone = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val missingEvents = ArrayList<SpeechRecognitionEvent>()
        missingDriver.start(
            sessionId = "win-missing",
            config = SpeechRecognitionConfig(),
            listener = Speech2TextListener { ev ->
                missingEvents.add(ev)
                if (ev.kind == SpeechRecognitionEventKind.END && !missingDone.isCompleted) {
                    missingDone.complete(missingEvents.toList())
                }
            }
        )
        val missingRes = withTimeout(5_000L) { missingDone.await() }
        expect(missingRes.map { it.kind }).toEqual(listOf(SpeechRecognitionEventKind.ERROR, SpeechRecognitionEventKind.END))
        expect(missingRes[0].errorCode).toEqual(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
        missingDriver.stop("win-missing")
        missingDriver.abort("win-missing")
        missingDriver.dispose()

        val tempDir = Files.createTempDirectory("s2t-win-mock").toFile()
        try {
            val failProbeScript = createMockPowershellScript(tempDir, probeOk = false, probeErrMsg = "SAPI disabled in mock")
            val failProbeDriver = JvmWindowsSpeech2TextDriver(powershellExecutable = failProbeScript.absolutePath)
            expect(failProbeDriver.isSupported).toBe(false)
            expect(failProbeDriver.unavailableReason).toEqual("SAPI disabled in mock")
            failProbeDriver.dispose()

            val okScript = createMockPowershellScript(tempDir, probeOk = true)
            val driver = JvmWindowsSpeech2TextDriver(powershellExecutable = okScript.absolutePath)
            expect(driver.isSupported).toBe(true)
            expect(driver.unavailableReason).toBeNull()
            expect(driver.supportedLanguages()).toEqual(listOf("en-US", "fr-FR"))

            if (!isWindowsHost()) {
                val events = ArrayList<SpeechRecognitionEvent>()
                val done = CompletableDeferred<List<SpeechRecognitionEvent>>()
                driver.start(
                    sessionId = "win-ok",
                    config = SpeechRecognitionConfig(
                        lang = "en-US",
                        continuous = true,
                        interimResults = true,
                        maxAlternatives = 2,
                        grammars = listOf(SpeechGrammar("hello", 0.8f))
                    ),
                    listener = Speech2TextListener { ev ->
                        events.add(ev)
                        if (ev.kind == SpeechRecognitionEventKind.END && !done.isCompleted) {
                            done.complete(events.toList())
                        }
                    }
                )
                val allEvents = withTimeout(8_000L) { done.await() }
                expect(allEvents.any { it.kind == SpeechRecognitionEventKind.START }).toBe(true)
                expect(allEvents.any { it.kind == SpeechRecognitionEventKind.AUDIO_START }).toBe(true)
                expect(allEvents.any { it.kind == SpeechRecognitionEventKind.SOUND_START }).toBe(true)
                expect(allEvents.any { it.kind == SpeechRecognitionEventKind.SPEECH_START }).toBe(true)
                expect(allEvents.any { it.kind == SpeechRecognitionEventKind.NOMATCH }).toBe(true)
                expect(allEvents.any { it.kind == SpeechRecognitionEventKind.SPEECH_END }).toBe(true)
                expect(allEvents.any { it.kind == SpeechRecognitionEventKind.SOUND_END }).toBe(true)
                expect(allEvents.any { it.kind == SpeechRecognitionEventKind.AUDIO_END }).toBe(true)

                val resultEvents = allEvents.filter { it.kind == SpeechRecognitionEventKind.RESULT }
                expect(resultEvents.size).toEqual(2)
                expect(resultEvents[0].results.single().isFinal).toBe(false)
                expect(resultEvents[0].results.single().bestTranscript).toEqual("hel")
                expect(resultEvents[1].results.single().isFinal).toBe(true)
                expect(resultEvents[1].results.single().alternatives.map { it.transcript }).toEqual(listOf("hello", "halo"))

                val errorEv = allEvents.first { it.kind == SpeechRecognitionEventKind.ERROR }
                expect(errorEv.errorCode).toEqual(SpeechRecognitionErrorCode.NO_SPEECH)
                expect(errorEv.errorMessage).toEqual("quiet")
                expect(allEvents.last().kind).toEqual(SpeechRecognitionEventKind.END)
            }

            driver.dispose()
            expect(driver.isSupported).toBe(false)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    it("covers JvmLinuxSpeech2TextDriver and JvmMacosSpeech2TextDriver offline guard paths", timeoutMs = 15_000L) {
        val linuxMissing = JvmLinuxSpeech2TextDriver(
            engineCandidates = listOf("missing-vosk-bin"),
            captureCandidates = listOf("missing-arecord-bin"),
            pathOverride = ""
        )
        expect(linuxMissing.backendId).toEqual("jvm-linux-cli")
        expect(linuxMissing.isSupported).toBe(false)
        expect(linuxMissing.unavailableReason?.contains("vosk-transcriber")).toBe(true)
        expect(linuxMissing.supportedLanguages()).toEqual(emptyList<String>())

        val linuxMissingDone = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val linuxMissingEvents = ArrayList<SpeechRecognitionEvent>()
        linuxMissing.start("lx-1", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            linuxMissingEvents.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !linuxMissingDone.isCompleted) {
                linuxMissingDone.complete(linuxMissingEvents.toList())
            }
        })
        val lx1Res = withTimeout(5_000L) { linuxMissingDone.await() }
        expect(lx1Res.map { it.kind }).toEqual(listOf(SpeechRecognitionEventKind.ERROR, SpeechRecognitionEventKind.END))
        expect(lx1Res[0].errorCode).toEqual(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
        linuxMissing.stop("lx-1")
        linuxMissing.abort("lx-1")
        linuxMissing.dispose()

        // Engine present on PATH without capture tool emits AUDIO_CAPTURE
        val tempDir = Files.createTempDirectory("s2t-linux-mock").toFile()
        try {
            val fakeEngine = File(tempDir, "vosk-transcriber")
            fakeEngine.writeText("#!/bin/sh\necho hi\n", StandardCharsets.UTF_8)
            fakeEngine.setExecutable(true)

            val linuxNoCapture = JvmLinuxSpeech2TextDriver(
                engineCandidates = listOf("vosk-transcriber"),
                captureCandidates = listOf("missing-arecord"),
                pathOverride = tempDir.absolutePath
            )
            expect(linuxNoCapture.isSupported).toBe(true)
            expect(linuxNoCapture.unavailableReason).toBeNull()
            expect(linuxNoCapture.supportedLanguages()).toEqual(listOf("en-US"))

            val noCapDone = CompletableDeferred<List<SpeechRecognitionEvent>>()
            val noCapEvents = ArrayList<SpeechRecognitionEvent>()
            linuxNoCapture.start("lx-2", SpeechRecognitionConfig(), Speech2TextListener { ev ->
                noCapEvents.add(ev)
                if (ev.kind == SpeechRecognitionEventKind.END && !noCapDone.isCompleted) {
                    noCapDone.complete(noCapEvents.toList())
                }
            })
            val lx2Res = withTimeout(5_000L) { noCapDone.await() }
            expect(lx2Res[0].errorCode).toEqual(SpeechRecognitionErrorCode.AUDIO_CAPTURE)
            expect(lx2Res.last().kind).toEqual(SpeechRecognitionEventKind.END)
            linuxNoCapture.dispose()
        } finally {
            tempDir.deleteRecursively()
        }

        val macMissing = JvmMacosSpeech2TextDriver(swiftExecutable = "/nonexistent/swift")
        expect(macMissing.backendId).toEqual("jvm-macos-speech")
        expect(macMissing.isSupported).toBe(false)
        expect(macMissing.unavailableReason?.contains("unavailable")).toBe(true)
        expect(macMissing.supportedLanguages()).toEqual(emptyList<String>())

        val macDone = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val macEvents = ArrayList<SpeechRecognitionEvent>()
        macMissing.start("mac-1", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            macEvents.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !macDone.isCompleted) {
                macDone.complete(macEvents.toList())
            }
        })
        val macRes = withTimeout(5_000L) { macDone.await() }
        expect(macRes.map { it.kind }).toEqual(listOf(SpeechRecognitionEventKind.ERROR, SpeechRecognitionEventKind.END))
        expect(macRes[0].errorCode).toEqual(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
        macMissing.stop("mac-1")
        macMissing.abort("mac-1")
        macMissing.dispose()
    }
}
