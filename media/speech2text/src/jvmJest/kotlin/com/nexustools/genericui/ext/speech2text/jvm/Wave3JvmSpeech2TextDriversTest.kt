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

private fun b64Wave3(value: String): String =
    Base64.getEncoder().encodeToString(value.toByteArray(StandardCharsets.UTF_8))

private fun isWinHostWave3(): Boolean =
    System.getProperty("os.name").orEmpty().lowercase().contains("win")

private fun findWindowsCscExe(): File? {
    val windir = System.getenv("WINDIR")?.takeIf { it.isNotBlank() } ?: "C:\\Windows"
    val candidates = listOf(
        File(windir, "Microsoft.NET/Framework64/v4.0.30319/csc.exe"),
        File(windir, "Microsoft.NET/Framework/v4.0.30319/csc.exe")
    )
    return candidates.firstOrNull { it.isFile }
}

private fun compileWindowsMockPwshExe(dir: File): File? {
    val csc = findWindowsCscExe() ?: return null
    val csFile = File(dir, "mock-pwsh-template.cs")
    val exeFile = File(dir, "mock-pwsh-template.exe")
    val csSource = """
        using System;
        using System.IO;
        using System.Text;

        public static class MockPwsh {
            private static string B64(string s) {
                return Convert.ToBase64String(Encoding.UTF8.GetBytes(s));
            }

            public static int Main(string[] args) {
                string exePath = System.Reflection.Assembly.GetExecutingAssembly().Location;
                string modePath = Path.ChangeExtension(exePath, ".mode");
                string mode = File.Exists(modePath) ? File.ReadAllText(modePath, Encoding.UTF8).Trim() : "full_protocol";

                string decoded = "";
                for (int i = 0; i < args.Length - 1; i++) {
                    if (args[i] == "-EncodedCommand") {
                        try {
                            decoded = Encoding.Unicode.GetString(Convert.FromBase64String(args[i + 1]));
                        } catch {
                            decoded = "";
                        }
                        break;
                    }
                }

                if (decoded.Contains("S2T:PROBE_OK")) {
                    if (mode == "probe_empty_langs") {
                        Console.Out.WriteLine("S2T:PROBE_OK");
                    } else if (mode == "probe_no_output") {
                        Console.Out.WriteLine("unrelated");
                    } else {
                        Console.Out.WriteLine("S2T:LANG|" + B64("en-US"));
                        Console.Out.WriteLine("S2T:LANG|" + B64("ja-JP"));
                        Console.Out.WriteLine("S2T:PROBE_OK");
                    }
                    Console.Out.Flush();
                    return 0;
                }

                if (mode == "full_protocol") {
                    Console.Out.WriteLine("S2T:START");
                    Console.Out.WriteLine("S2T:AUDIOSTART");
                    Console.Out.WriteLine("S2T:SOUNDSTART");
                    Console.Out.WriteLine("S2T:SPEECHSTART");
                    Console.Out.WriteLine("S2T:HYPOTHESIS|" + B64("hel") + "|0.55");
                    Console.Out.WriteLine("S2T:RESULT|0.92:" + B64("hello") + ";0.35:" + B64("halo") + ";badentry");
                    Console.Out.WriteLine("S2T:NOMATCH");
                    Console.Out.WriteLine("S2T:SPEECHEND");
                    Console.Out.WriteLine("S2T:SOUNDEND");
                    Console.Out.WriteLine("S2T:AUDIOEND");
                    Console.Out.WriteLine("S2T:ERROR|no-speech|" + B64("quiet"));
                    Console.Out.WriteLine("S2T:END");
                } else if (mode == "wait_stdin_cmd") {
                    Console.Out.WriteLine("S2T:START");
                    Console.Out.Flush();
                    Console.In.ReadLine();
                    Console.Out.WriteLine("S2T:NOMATCH");
                    Console.Out.WriteLine("S2T:END");
                } else if (mode == "wait_stdin_hang") {
                    Console.Out.WriteLine("S2T:START");
                    Console.Out.Flush();
                    Console.In.ReadLine();
                    Console.Out.WriteLine("S2T:END");
                }
                Console.Out.Flush();
                return 0;
            }
        }
    """.trimIndent()
    csFile.writeText(csSource, StandardCharsets.UTF_8)
    val proc = ProcessBuilder(
        csc.absolutePath,
        "/nologo",
        "/target:exe",
        "/out:${exeFile.absolutePath}",
        csFile.absolutePath
    ).redirectErrorStream(true).start()
    val ok = proc.waitFor(20_000L, java.util.concurrent.TimeUnit.MILLISECONDS) && proc.exitValue() == 0 && exeFile.isFile
    return if (ok) exeFile else null
}

private var cachedTemplateExe: File? = null

private fun createWindowsInteractiveMockPwsh(
    dir: File,
    name: String,
    mode: String
): File {
    val probePrefix = Base64.getEncoder().encodeToString("try {".toByteArray(StandardCharsets.UTF_16LE)).take(6)
    return if (isWinHostWave3()) {
        val template = cachedTemplateExe?.takeIf { it.isFile }
            ?: compileWindowsMockPwshExe(dir)?.also { cachedTemplateExe = it }
        if (template != null) {
            val exeTarget = File(dir, "$name.exe")
            template.copyTo(exeTarget, overwrite = true)
            File(dir, "$name.mode").writeText(mode, StandardCharsets.UTF_8)
            return exeTarget
        }
        val script = File(dir, "$name.bat")
        val content = buildString {
            appendLine("@echo off")
            appendLine("echo %* | findstr /C:\"$probePrefix\" >nul")
            appendLine("if %errorlevel%==0 (")
            when (mode) {
                "probe_empty_langs" -> {
                    appendLine("  echo S2T:PROBE_OK")
                }
                "probe_no_output" -> {
                    appendLine("  echo unrelated")
                }
                else -> {
                    appendLine("  echo S2T:LANG^|${b64Wave3("en-US")}")
                    appendLine("  echo S2T:LANG^|${b64Wave3("ja-JP")}")
                    appendLine("  echo S2T:PROBE_OK")
                }
            }
            appendLine("  exit /b 0")
            appendLine(")")
            when (mode) {
                "full_protocol" -> {
                    appendLine("echo S2T:START")
                    appendLine("echo S2T:AUDIOSTART")
                    appendLine("echo S2T:SOUNDSTART")
                    appendLine("echo S2T:SPEECHSTART")
                    appendLine("echo S2T:HYPOTHESIS^|${b64Wave3("hel")}^|0.55")
                    appendLine("echo S2T:RESULT^|0.92:${b64Wave3("hello")};0.35:${b64Wave3("halo")};badentry")
                    appendLine("echo S2T:NOMATCH")
                    appendLine("echo S2T:SPEECHEND")
                    appendLine("echo S2T:SOUNDEND")
                    appendLine("echo S2T:AUDIOEND")
                    appendLine("echo S2T:ERROR^|no-speech^|${b64Wave3("quiet")}")
                    appendLine("echo S2T:END")
                }
                "wait_stdin_cmd" -> {
                    appendLine("echo S2T:START")
                    appendLine("set /p cmd=")
                    appendLine("echo S2T:NOMATCH")
                    appendLine("echo S2T:END")
                }
                "wait_stdin_hang" -> {
                    appendLine("echo S2T:START")
                    appendLine("set /p cmd=")
                    appendLine("echo S2T:END")
                }
            }
        }
        script.writeText(content, StandardCharsets.UTF_8)
        script
    } else {
        val script = File(dir, "$name.sh")
        val content = buildString {
            appendLine("#!/bin/sh")
            appendLine("case \"$*\" in")
            appendLine("  *$probePrefix*)")
            when (mode) {
                "probe_empty_langs" -> appendLine("    echo \"S2T:PROBE_OK\"")
                "probe_no_output" -> appendLine("    echo \"unrelated\"")
                else -> {
                    appendLine("    echo \"S2T:LANG|${b64Wave3("en-US")}\"")
                    appendLine("    echo \"S2T:LANG|${b64Wave3("ja-JP")}\"")
                    appendLine("    echo \"S2T:PROBE_OK\"")
                }
            }
            appendLine("    exit 0")
            appendLine("    ;;")
            appendLine("esac")
            when (mode) {
                "full_protocol" -> {
                    appendLine("echo \"S2T:START\"")
                    appendLine("echo \"S2T:AUDIOSTART\"")
                    appendLine("echo \"S2T:SOUNDSTART\"")
                    appendLine("echo \"S2T:SPEECHSTART\"")
                    appendLine("echo \"S2T:HYPOTHESIS|${b64Wave3("hel")}|0.55\"")
                    appendLine("echo \"S2T:RESULT|0.92:${b64Wave3("hello")};0.35:${b64Wave3("halo")};badentry\"")
                    appendLine("echo \"S2T:NOMATCH\"")
                    appendLine("echo \"S2T:SPEECHEND\"")
                    appendLine("echo \"S2T:SOUNDEND\"")
                    appendLine("echo \"S2T:AUDIOEND\"")
                    appendLine("echo \"S2T:ERROR|no-speech|${b64Wave3("quiet")}\"")
                    appendLine("echo \"S2T:END\"")
                }
                "wait_stdin_cmd", "wait_stdin_hang" -> {
                    appendLine("echo \"S2T:START\"")
                    appendLine("read cmd")
                    appendLine("echo \"S2T:NOMATCH\"")
                    appendLine("echo \"S2T:END\"")
                }
            }
        }
        script.writeText(content, StandardCharsets.UTF_8)
        script.setExecutable(true)
        script
    }
}

@JestSuite
val wave3JvmSpeech2TextDriversSuite: JestSuiteNode = jestSuite("Wave3JvmSpeech2TextDriversTest") {

    it("covers JvmWindowsSpeech2TextDriver full protocol, stop, abort, dispose, and probe edge cases", timeoutMs = 25_000L) {
        val tempDir = Files.createTempDirectory("s2t-win-wave3").toFile()
        try {
            // Probe edge case: PROBE_OK with zero languages
            val emptyLangScript = createWindowsInteractiveMockPwsh(tempDir, "pwsh-empty-langs", "probe_empty_langs")
            val emptyLangDriver = JvmWindowsSpeech2TextDriver(powershellExecutable = emptyLangScript.absolutePath)
            expect(emptyLangDriver.isSupported).toBe(false)
            expect(emptyLangDriver.unavailableReason?.contains("No")).toBe(true)
            emptyLangDriver.dispose()

            // Probe edge case: no PROBE_OK or PROBE_ERR
            val noOutScript = createWindowsInteractiveMockPwsh(tempDir, "pwsh-no-out", "probe_no_output")
            val noOutDriver = JvmWindowsSpeech2TextDriver(powershellExecutable = noOutScript.absolutePath)
            expect(noOutDriver.isSupported).toBe(false)
            expect(noOutDriver.unavailableReason?.contains("No System.Speech")).toBe(true)
            noOutDriver.dispose()

            // Full protocol run (runs on Windows AND POSIX hosts)
            val fullScript = createWindowsInteractiveMockPwsh(tempDir, "pwsh-full", "full_protocol")
            val fullDriver = JvmWindowsSpeech2TextDriver(powershellExecutable = fullScript.absolutePath)
            expect(fullDriver.isSupported).toBe(true)
            expect(fullDriver.supportedLanguages()).toEqual(listOf("en-US", "ja-JP"))

            val events = ArrayList<SpeechRecognitionEvent>()
            val done = CompletableDeferred<List<SpeechRecognitionEvent>>()
            fullDriver.start(
                sessionId = "win-full-1",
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
            val fullEvents = withTimeout(10_000L) { done.await() }
            expect(fullEvents.any { it.kind == SpeechRecognitionEventKind.START }).toBe(true)
            expect(fullEvents.any { it.kind == SpeechRecognitionEventKind.AUDIO_START }).toBe(true)
            expect(fullEvents.any { it.kind == SpeechRecognitionEventKind.SOUND_START }).toBe(true)
            expect(fullEvents.any { it.kind == SpeechRecognitionEventKind.SPEECH_START }).toBe(true)
            expect(fullEvents.any { it.kind == SpeechRecognitionEventKind.NOMATCH }).toBe(true)
            expect(fullEvents.any { it.kind == SpeechRecognitionEventKind.SPEECH_END }).toBe(true)
            expect(fullEvents.any { it.kind == SpeechRecognitionEventKind.SOUND_END }).toBe(true)
            expect(fullEvents.any { it.kind == SpeechRecognitionEventKind.AUDIO_END }).toBe(true)

            val results = fullEvents.filter { it.kind == SpeechRecognitionEventKind.RESULT }
            expect(results.size).toEqual(2)
            expect(results[0].results.single().isFinal).toBe(false)
            expect(results[0].results.single().bestTranscript).toEqual("hel")
            expect(results[1].results.single().isFinal).toBe(true)
            expect(results[1].results.single().alternatives.map { it.transcript }).toEqual(listOf("hello", "halo"))

            val errEv = fullEvents.first { it.kind == SpeechRecognitionEventKind.ERROR }
            expect(errEv.errorCode).toEqual(SpeechRecognitionErrorCode.NO_SPEECH)
            expect(errEv.errorMessage).toEqual("quiet")
            expect(fullEvents.last().kind).toEqual(SpeechRecognitionEventKind.END)
            fullDriver.dispose()

            // Start after dispose emits error and end
            val disposedDone = CompletableDeferred<List<SpeechRecognitionEvent>>()
            val disposedEvents = ArrayList<SpeechRecognitionEvent>()
            fullDriver.start("win-disposed", SpeechRecognitionConfig(), Speech2TextListener { ev ->
                disposedEvents.add(ev)
                if (ev.kind == SpeechRecognitionEventKind.END && !disposedDone.isCompleted) {
                    disposedDone.complete(disposedEvents.toList())
                }
            })
            val dispRes = withTimeout(5_000L) { disposedDone.await() }
            expect(dispRes[0].errorCode).toEqual(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
            expect(dispRes.last().kind).toEqual(SpeechRecognitionEventKind.END)

            // Interactive stop() & abort()
            val stdinScript = createWindowsInteractiveMockPwsh(tempDir, "pwsh-stdin", "wait_stdin_cmd")
            val stopDriver = JvmWindowsSpeech2TextDriver(powershellExecutable = stdinScript.absolutePath)
            val startedStop = CompletableDeferred<Unit>()
            val stoppedDone = CompletableDeferred<List<SpeechRecognitionEvent>>()
            val stopEvents = ArrayList<SpeechRecognitionEvent>()
            stopDriver.start("win-stop", SpeechRecognitionConfig(), Speech2TextListener { ev ->
                stopEvents.add(ev)
                if (ev.kind == SpeechRecognitionEventKind.START && !startedStop.isCompleted) {
                    startedStop.complete(Unit)
                }
                if (ev.kind == SpeechRecognitionEventKind.END && !stoppedDone.isCompleted) {
                    stoppedDone.complete(stopEvents.toList())
                }
            })
            withTimeout(8_000L) { startedStop.await() }
            stopDriver.stop("win-stop")
            val stopRes = withTimeout(8_000L) { stoppedDone.await() }
            expect(stopRes.any { it.kind == SpeechRecognitionEventKind.NOMATCH }).toBe(true)
            expect(stopRes.last().kind).toEqual(SpeechRecognitionEventKind.END)

            // Interactive abort() & dispose() while active
            val abortDone = CompletableDeferred<List<SpeechRecognitionEvent>>()
            val abortEvents = ArrayList<SpeechRecognitionEvent>()
            val startedAbort = CompletableDeferred<Unit>()
            stopDriver.start("win-abort", SpeechRecognitionConfig(), Speech2TextListener { ev ->
                abortEvents.add(ev)
                if (ev.kind == SpeechRecognitionEventKind.START && !startedAbort.isCompleted) {
                    startedAbort.complete(Unit)
                }
                if (ev.kind == SpeechRecognitionEventKind.END && !abortDone.isCompleted) {
                    abortDone.complete(abortEvents.toList())
                }
            })
            withTimeout(8_000L) { startedAbort.await() }
            stopDriver.abort("win-abort")
            withTimeout(8_000L) { abortDone.await() }

            // Dispose with an active session forces cleanup
            val startedDisp = CompletableDeferred<Unit>()
            val dispActiveDone = CompletableDeferred<List<SpeechRecognitionEvent>>()
            val dispActiveEvents = ArrayList<SpeechRecognitionEvent>()
            stopDriver.start("win-active-disp", SpeechRecognitionConfig(), Speech2TextListener { ev ->
                dispActiveEvents.add(ev)
                if (ev.kind == SpeechRecognitionEventKind.START && !startedDisp.isCompleted) {
                    startedDisp.complete(Unit)
                }
                if (ev.kind == SpeechRecognitionEventKind.END && !dispActiveDone.isCompleted) {
                    dispActiveDone.complete(dispActiveEvents.toList())
                }
            })
            withTimeout(8_000L) { startedDisp.await() }
            stopDriver.dispose()
            withTimeout(8_000L) { dispActiveDone.await() }
            // Idempotent second dispose
            stopDriver.dispose()
        } finally {
            cachedTemplateExe = null
            tempDir.deleteRecursively()
        }
    }

    it("covers JvmLinuxSpeech2TextDriver engine variants, capture variants, and disposed guard", timeoutMs = 15_000L) {
        val tempDir = Files.createTempDirectory("s2t-linux-wave3").toFile()
        try {
            val engines = listOf("pocketsphinx_continuous", "vosk-transcriber", "pocketsphinx", "whisper-cli")
            val captures = listOf("arecord", "parecord", "pw-record", "arecord")
            for (i in engines.indices) {
                val engFile = File(tempDir, engines[i])
                engFile.writeText("#!/bin/sh\necho \"hello from ${engines[i]}\"\n", StandardCharsets.UTF_8)
                engFile.setExecutable(true)
                val capFile = File(tempDir, captures[i])
                capFile.writeText("#!/bin/sh\nexit 0\n", StandardCharsets.UTF_8)
                capFile.setExecutable(true)

                val driver = JvmLinuxSpeech2TextDriver(
                    engineCandidates = listOf(engines[i]),
                    captureCandidates = listOf(captures[i]),
                    pathOverride = tempDir.absolutePath
                )
                expect(driver.isSupported).toBe(true)
                expect(driver.supportedLanguages()).toEqual(listOf("en-US"))

                val done = CompletableDeferred<List<SpeechRecognitionEvent>>()
                val events = ArrayList<SpeechRecognitionEvent>()
                driver.start("lx-var-$i", SpeechRecognitionConfig(lang = "fr-FR", continuous = false), Speech2TextListener { ev ->
                    events.add(ev)
                    if (ev.kind == SpeechRecognitionEventKind.END && !done.isCompleted) {
                        done.complete(events.toList())
                    }
                })
                val res = withTimeout(5_000L) { done.await() }
                expect(res.last().kind).toEqual(SpeechRecognitionEventKind.END)

                driver.stop("lx-var-$i")
                driver.abort("lx-var-$i")
                driver.dispose()
                driver.dispose()
                expect(driver.isSupported).toBe(false)
                expect(driver.supportedLanguages()).toEqual(emptyList<String>())

                // Start after dispose emits SERVICE_NOT_ALLOWED + END
                val afterDispDone = CompletableDeferred<List<SpeechRecognitionEvent>>()
                val afterDispEvents = ArrayList<SpeechRecognitionEvent>()
                driver.start("lx-after-$i", SpeechRecognitionConfig(), Speech2TextListener { ev ->
                    afterDispEvents.add(ev)
                    if (ev.kind == SpeechRecognitionEventKind.END && !afterDispDone.isCompleted) {
                        afterDispDone.complete(afterDispEvents.toList())
                    }
                })
                val afterRes = withTimeout(5_000L) { afterDispDone.await() }
                expect(afterRes[0].errorCode).toEqual(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
                expect(afterRes.last().kind).toEqual(SpeechRecognitionEventKind.END)
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    it("covers JvmMacosSpeech2TextDriver disposed and no-op lifecycle paths", timeoutMs = 15_000L) {
        val macDriver = JvmMacosSpeech2TextDriver(swiftExecutable = "/nonexistent-s2t/swift")
        expect(macDriver.backendId).toEqual("jvm-macos-speech")
        expect(macDriver.isSupported).toBe(false)
        expect(macDriver.unavailableReason?.isNotBlank()).toBe(true)
        expect(macDriver.supportedLanguages()).toEqual(emptyList<String>())
        macDriver.stop("mac-missing")
        macDriver.abort("mac-missing")
        macDriver.dispose()
        macDriver.dispose()

        val done = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val events = ArrayList<SpeechRecognitionEvent>()
        macDriver.start("mac-disposed", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            events.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !done.isCompleted) {
                done.complete(events.toList())
            }
        })
        val res = withTimeout(5_000L) { done.await() }
        expect(res[0].errorCode).toEqual(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
        expect(res.last().kind).toEqual(SpeechRecognitionEventKind.END)
    }
}
