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
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.Base64
import java.util.concurrent.TimeUnit

private fun b64Wave5(value: String): String =
    Base64.getEncoder().encodeToString(value.toByteArray(StandardCharsets.UTF_8))

private fun isWinWave5(): Boolean =
    System.getProperty("os.name").orEmpty().lowercase().contains("win")

private fun findWinCscWave5(): File? {
    val windir = System.getenv("WINDIR")?.takeIf { it.isNotBlank() } ?: "C:\\Windows"
    return listOf(
        File(windir, "Microsoft.NET/Framework64/v4.0.30319/csc.exe"),
        File(windir, "Microsoft.NET/Framework/v4.0.30319/csc.exe")
    ).firstOrNull { it.isFile }
}

private var cachedWave5TemplateExe: File? = null

private fun compileWave5MockPwshExe(dir: File): File? {
    val csc = findWinCscWave5() ?: return null
    val csFile = File(dir, "mock-pwsh-w5.cs")
    val exeFile = File(dir, "mock-pwsh-w5.exe")
    val csSource = """
        using System;
        using System.IO;
        using System.Text;

        public static class MockPwshW5 {
            private static string B64(string s) {
                return Convert.ToBase64String(Encoding.UTF8.GetBytes(s));
            }

            public static int Main(string[] args) {
                string exePath = System.Reflection.Assembly.GetExecutingAssembly().Location;
                string modePath = Path.ChangeExtension(exePath, ".mode");
                string mode = File.Exists(modePath) ? File.ReadAllText(modePath, Encoding.UTF8).Trim() : "filtered_protocol";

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
                    if (mode == "probe_err") {
                        Console.Out.WriteLine("S2T:PROBE_ERR|" + B64("probe failed"));
                    } else {
                        Console.Out.WriteLine("S2T:LANG|" + B64("en-US"));
                        Console.Out.WriteLine("S2T:PROBE_OK");
                    }
                    Console.Out.Flush();
                    return 0;
                }

                if (mode == "filtered_protocol") {
                    Console.Out.WriteLine("ignored-non-s2t-line");
                    Console.Out.WriteLine("S2T:START");
                    Console.Out.WriteLine("S2T:HYPOTHESIS|" + B64("ignored interim") + "|0.5");
                    Console.Out.WriteLine("S2T:RESULT|0.88:" + B64("alpha") + ";0.44:" + B64("beta"));
                    Console.Out.WriteLine("S2T:ERROR|unknown-code|" + B64("fallback err"));
                    Console.Out.WriteLine("S2T:END");
                } else if (mode == "probe_err") {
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
    val ok = proc.waitFor(20_000L, TimeUnit.MILLISECONDS) && proc.exitValue() == 0 && exeFile.isFile
    return if (ok) exeFile else null
}

private fun createWave5MockPwshScript(
    dir: File,
    name: String,
    mode: String
): File {
    if (isWinWave5()) {
        val template = cachedWave5TemplateExe?.takeIf { it.isFile }
            ?: compileWave5MockPwshExe(dir)?.also { cachedWave5TemplateExe = it }
        if (template != null) {
            val exeTarget = File(dir, "$name.exe")
            template.copyTo(exeTarget, overwrite = true)
            File(dir, "$name.mode").writeText(mode, StandardCharsets.UTF_8)
            return exeTarget
        }
    }
    val probeMarker = "S2T:PROBE_OK"
    val script = File(dir, if (isWinWave5()) "$name.bat" else "$name.sh")
    val content = if (isWinWave5()) {
        buildString {
            appendLine("@echo off")
            if (mode == "probe_err") {
                appendLine("echo S2T:PROBE_ERR^|${b64Wave5("probe failed")}")
            } else {
                appendLine("echo ignored-non-s2t-line")
                appendLine("echo S2T:START")
                appendLine("echo S2T:HYPOTHESIS^|${b64Wave5("ignored interim")}^|0.5")
                appendLine("echo S2T:RESULT^|0.88:${b64Wave5("alpha")};0.44:${b64Wave5("beta")}")
                appendLine("echo S2T:ERROR^|unknown-code^|${b64Wave5("fallback err")}")
                appendLine("echo S2T:END")
            }
        }
    } else {
        buildString {
            appendLine("#!/bin/sh")
            appendLine("if printf '%s' \"$*\" | grep -q \"-EncodedCommand dAByAH\"; then")
            if (mode == "probe_err") {
                appendLine("  echo \"S2T:PROBE_ERR|${b64Wave5("probe failed")}\"")
            } else {
                appendLine("  echo \"S2T:LANG|${b64Wave5("en-US")}\"")
                appendLine("  echo \"S2T:PROBE_OK\"")
            }
            appendLine("  exit 0")
            appendLine("fi")
            if (mode == "filtered_protocol") {
                appendLine("echo \"ignored-non-s2t-line\"")
                appendLine("echo \"S2T:START\"")
                appendLine("echo \"S2T:HYPOTHESIS|${b64Wave5("ignored interim")}|0.5\"")
                appendLine("echo \"S2T:RESULT|0.88:${b64Wave5("alpha")};0.44:${b64Wave5("beta")}\"")
                appendLine("echo \"S2T:ERROR|unknown-code|${b64Wave5("fallback err")}\"")
                appendLine("echo \"S2T:END\"")
            } else {
                appendLine("echo \"S2T:END\"")
            }
        }
    }
    script.writeText(content, StandardCharsets.UTF_8)
    script.setExecutable(true)
    return script
}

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
            expect(linux?.backendId).toEqual("jvm-linux-cli")
            linux?.dispose()

            System.setProperty("os.name", "Plan9")
            val unknown = JvmSpeech2TextProvider.detectHostDriver()
            expect(unknown).toBeNull()
        } finally {
            if (origOs != null) System.setProperty("os.name", origOs)
        }
    }

    it("covers JvmWindowsSpeech2TextDriver PROBE_ERR, interimResults=false, unknown error code, and missing capture in JvmLinuxSpeech2TextDriver", timeoutMs = 20_000L) {
        val tempDir = Files.createTempDirectory("s2t-wave5").toFile()
        try {
            // 1. Missing powershell executable -> unsupported + start error
            val missingDriver = JvmWindowsSpeech2TextDriver(powershellExecutable = File(tempDir, "missing-pwsh.exe").absolutePath)
            expect(missingDriver.isSupported).toBe(false)
            expect(missingDriver.unavailableReason?.isNotBlank()).toBe(true)
            missingDriver.stop("no-such-session")
            missingDriver.abort("no-such-session")
            val missingDone = CompletableDeferred<List<SpeechRecognitionEvent>>()
            val missingEvents = ArrayList<SpeechRecognitionEvent>()
            missingDriver.start("miss-1", SpeechRecognitionConfig(), Speech2TextListener { ev ->
                missingEvents.add(ev)
                if (ev.kind == SpeechRecognitionEventKind.END && !missingDone.isCompleted) {
                    missingDone.complete(missingEvents.toList())
                }
            })
            val missRes = withTimeout(5_000L) { missingDone.await() }
            expect(missRes[0].errorCode).toEqual(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
            missingDriver.dispose()

            // 2. PROBE_ERR branch
            val errProbeScript = createWave5MockPwshScript(tempDir, "pwsh-probe-err", "probe_err")
            val errProbeDriver = JvmWindowsSpeech2TextDriver(powershellExecutable = errProbeScript.absolutePath)
            expect(errProbeDriver.isSupported).toBe(false)
            expect(errProbeDriver.unavailableReason).toEqual("probe failed")
            errProbeDriver.dispose()

            // 3. filtered_protocol with interimResults=false, maxAlternatives=1, unknown error code, non-S2T line
            val filteredScript = createWave5MockPwshScript(tempDir, "pwsh-filtered", "filtered_protocol")
            val filteredDriver = JvmWindowsSpeech2TextDriver(powershellExecutable = filteredScript.absolutePath)
            expect(filteredDriver.isSupported).toBe(true)
            val filtDone = CompletableDeferred<List<SpeechRecognitionEvent>>()
            val filtEvents = ArrayList<SpeechRecognitionEvent>()
            filteredDriver.start(
                sessionId = "win-filt-1",
                config = SpeechRecognitionConfig(
                    lang = "en-US",
                    interimResults = false,
                    maxAlternatives = 1
                ),
                listener = Speech2TextListener { ev ->
                    filtEvents.add(ev)
                    if (ev.kind == SpeechRecognitionEventKind.END && !filtDone.isCompleted) {
                        filtDone.complete(filtEvents.toList())
                    }
                }
            )
            val filtRes = withTimeout(10_000L) { filtDone.await() }
            val resultEvents = filtRes.filter { it.kind == SpeechRecognitionEventKind.RESULT }
            expect(resultEvents.size).toEqual(1)
            expect(resultEvents[0].results.single().alternatives.size).toEqual(1)
            expect(resultEvents[0].results.single().bestTranscript).toEqual("alpha")
            val errEv = filtRes.first { it.kind == SpeechRecognitionEventKind.ERROR }
            expect(errEv.errorCode).toEqual(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
            expect(errEv.errorMessage).toEqual("fallback err")
            filteredDriver.dispose()

            // 4. JvmLinuxSpeech2TextDriver: engine found via absolute path, missing capture utility -> AUDIO_CAPTURE
            val fakeEngine = File(tempDir, "vosk-transcriber")
            fakeEngine.writeText("#!/bin/sh\nexit 0\n", StandardCharsets.UTF_8)
            fakeEngine.setExecutable(true)
            val noCapDriver = JvmLinuxSpeech2TextDriver(
                engineCandidates = listOf(fakeEngine.absolutePath),
                captureCandidates = listOf("nonexistent-arecord-tool"),
                pathOverride = tempDir.absolutePath
            )
            expect(noCapDriver.isSupported).toBe(true)
            val noCapDone = CompletableDeferred<List<SpeechRecognitionEvent>>()
            val noCapEvents = ArrayList<SpeechRecognitionEvent>()
            noCapDriver.start("lx-nocap", SpeechRecognitionConfig(), Speech2TextListener { ev ->
                noCapEvents.add(ev)
                if (ev.kind == SpeechRecognitionEventKind.END && !noCapDone.isCompleted) {
                    noCapDone.complete(noCapEvents.toList())
                }
            })
            val noCapRes = withTimeout(5_000L) { noCapDone.await() }
            expect(noCapRes[0].errorCode).toEqual(SpeechRecognitionErrorCode.AUDIO_CAPTURE)
            noCapDriver.stop("missing")
            noCapDriver.abort("missing")
            noCapDriver.dispose()

            // 5. JvmLinuxSpeech2TextDriver: no engine on PATH
            val noEngineDriver = JvmLinuxSpeech2TextDriver(
                engineCandidates = listOf("nonexistent-engine-bin"),
                captureCandidates = listOf("nonexistent-cap-bin"),
                pathOverride = tempDir.absolutePath
            )
            expect(noEngineDriver.isSupported).toBe(false)
            expect(noEngineDriver.unavailableReason?.isNotBlank()).toBe(true)
            expect(noEngineDriver.supportedLanguages()).toEqual(emptyList<String>())
            noEngineDriver.dispose()
        } finally {
            cachedWave5TemplateExe = null
            tempDir.deleteRecursively()
        }
    }
}
