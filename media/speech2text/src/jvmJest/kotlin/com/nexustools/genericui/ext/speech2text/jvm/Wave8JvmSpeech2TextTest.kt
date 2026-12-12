package com.nexustools.genericui.ext.speech2text.jvm

import com.nexustools.genericui.ext.speech2text.Speech2TextExtension
import com.nexustools.genericui.ext.speech2text.Speech2TextListener
import com.nexustools.genericui.ext.speech2text.Speech2TextProvider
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
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.Base64
import java.util.concurrent.TimeUnit

private fun b64Wave8(value: String): String =
    Base64.getEncoder().encodeToString(value.toByteArray(StandardCharsets.UTF_8))

private class FakeS2tProcess(
    stdoutLines: List<String> = emptyList(),
    stderrText: String = "",
    private val exitCodeValue: Int = 0,
    private val waitForResult: Boolean = true,
    private val throwOnRead: Boolean = false,
    private val throwOnWrite: Boolean = false,
    private val throwOnCloseOut: Boolean = false,
    private val throwOnDestroy: Boolean = false,
    private val throwOnWaitFor: Boolean = false,
    private val interactivePipe: Boolean = false,
    private val stayAliveUntilDestroy: Boolean = false
) : Process() {

    private var aliveFlag: Boolean = stayAliveUntilDestroy || interactivePipe
    var destroyedCount: Int = 0
    var forciblyDestroyedCount: Int = 0

    private val pipedOut = if (interactivePipe) PipedOutputStream() else null
    private val pipedIn = if (interactivePipe) PipedInputStream(pipedOut) else null

    private val stdoutBytes = stdoutLines.joinToString("\n").let {
        if (stdoutLines.isEmpty()) ByteArray(0) else "$it\n".toByteArray(StandardCharsets.UTF_8)
    }

    private val customInputStream: InputStream = when {
        throwOnRead -> object : InputStream() {
            override fun read(): Int = throw IOException("simulated read failure")
        }
        interactivePipe && pipedIn != null -> pipedIn
        else -> ByteArrayInputStream(stdoutBytes)
    }

    private val customErrorStream: InputStream =
        ByteArrayInputStream(stderrText.toByteArray(StandardCharsets.UTF_8))

    private val customOutputStream: OutputStream = object : FilterOutputStream(ByteArrayOutputStream()) {
        override fun write(b: Int) {
            if (throwOnWrite) throw IOException("simulated write failure")
            super.write(b)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (throwOnWrite) throw IOException("simulated write failure")
            out.write(b, off, len)
        }

        override fun flush() {
            if (throwOnWrite) throw IOException("simulated flush failure")
            super.flush()
        }

        override fun close() {
            if (throwOnCloseOut) throw IOException("simulated close failure")
            super.close()
        }
    }

    fun pushStdoutLine(line: String) {
        val pOut = pipedOut ?: return
        pOut.write("$line\n".toByteArray(StandardCharsets.UTF_8))
        pOut.flush()
    }

    fun closeStdoutPipe() {
        try {
            pipedOut?.close()
        } catch (_: Throwable) {
        }
    }

    override fun getOutputStream(): OutputStream = customOutputStream

    override fun getInputStream(): InputStream = customInputStream

    override fun getErrorStream(): InputStream = customErrorStream

    override fun waitFor(): Int {
        if (throwOnWaitFor) throw InterruptedException("simulated wait failure")
        aliveFlag = false
        return exitCodeValue
    }

    override fun waitFor(timeout: Long, unit: TimeUnit): Boolean {
        if (throwOnWaitFor) throw InterruptedException("simulated wait timeout failure")
        if (!waitForResult) return false
        aliveFlag = false
        return true
    }

    override fun exitValue(): Int = exitCodeValue

    override fun destroy() {
        destroyedCount++
        if (throwOnDestroy) throw RuntimeException("simulated destroy failure")
        aliveFlag = false
        closeStdoutPipe()
    }

    override fun destroyForcibly(): Process {
        forciblyDestroyedCount++
        if (throwOnDestroy) throw RuntimeException("simulated destroyForcibly failure")
        aliveFlag = false
        closeStdoutPipe()
        return this
    }

    override fun isAlive(): Boolean = aliveFlag
}

@JestSuite
val wave8JvmSpeech2TextSuite: JestSuiteNode = jestSuite("Wave8JvmSpeech2TextTest") {

    afterEach {
        Speech2TextExtension.resetForTesting()
    }

    it("covers JvmMacosSpeech2TextDriver probe edges, protocol stream, stop, abort, and dispose via injectable probes", timeoutMs = 20_000L) {
        // Framework present, swift not executable
        val noSwiftDriver = JvmMacosSpeech2TextDriver(
            swiftExecutable = "/mock/swift",
            speechFrameworkExists = { true },
            swiftExecutableExists = { false }
        )
        expect(noSwiftDriver.isSupported).toBe(false)
        expect(noSwiftDriver.unavailableReason?.contains("unavailable")).toBe(true)
        noSwiftDriver.dispose()

        // swiftExecutableExists throwing
        val throwingSwiftCheckDriver = JvmMacosSpeech2TextDriver(
            swiftExecutable = "/mock/swift",
            speechFrameworkExists = { true },
            swiftExecutableExists = { throw SecurityException("denied") }
        )
        expect(throwingSwiftCheckDriver.isSupported).toBe(false)
        throwingSwiftCheckDriver.dispose()

        // Probe timeout
        val timeoutProbeDriver = JvmMacosSpeech2TextDriver(
            swiftExecutable = "/mock/swift",
            speechFrameworkExists = { true },
            swiftExecutableExists = { true },
            processStarter = { FakeS2tProcess(waitForResult = false) }
        )
        expect(timeoutProbeDriver.isSupported).toBe(false)
        expect(timeoutProbeDriver.unavailableReason?.contains("Timed out")).toBe(true)
        timeoutProbeDriver.dispose()

        // Probe throws
        val throwProbeDriver = JvmMacosSpeech2TextDriver(
            swiftExecutable = "/mock/swift",
            speechFrameworkExists = { true },
            swiftExecutableExists = { true },
            processStarter = { throw IOException("probe spawn failed") }
        )
        expect(throwProbeDriver.isSupported).toBe(false)
        expect(throwProbeDriver.unavailableReason).toEqual("probe spawn failed")
        throwProbeDriver.dispose()

        // Probe PROBE_ERR
        val probeErrDriver = JvmMacosSpeech2TextDriver(
            swiftExecutable = "/mock/swift",
            speechFrameworkExists = { true },
            swiftExecutableExists = { true },
            processStarter = { FakeS2tProcess(stdoutLines = listOf("S2T:PROBE_ERR|unavailable")) }
        )
        expect(probeErrDriver.isSupported).toBe(false)
        expect(probeErrDriver.unavailableReason?.contains("unavailable")).toBe(true)
        probeErrDriver.dispose()

        // Probe PROBE_OK with empty locales
        val emptyLocaleDriver = JvmMacosSpeech2TextDriver(
            swiftExecutable = "/mock/swift",
            speechFrameworkExists = { true },
            swiftExecutableExists = { true },
            processStarter = { FakeS2tProcess(stdoutLines = listOf("S2T:LANG|", "S2T:PROBE_OK")) }
        )
        expect(emptyLocaleDriver.isSupported).toBe(false)
        expect(emptyLocaleDriver.supportedLanguages()).toEqual(emptyList<String>())
        emptyLocaleDriver.dispose()

        // Full protocol run with interimResults = false then true, malformed lines, errors, and end
        var macCallIndex = 0
        val macFullDriver = JvmMacosSpeech2TextDriver(
            swiftExecutable = "/mock/swift",
            speechFrameworkExists = { true },
            swiftExecutableExists = { true },
            processStarter = { cmd ->
                macCallIndex++
                if (cmd.contains("-e")) {
                    FakeS2tProcess(
                        stdoutLines = listOf(
                            "noise-line",
                            "S2T:LANG|${b64Wave8("en-US")}",
                            "S2T:LANG|${b64Wave8("en-US")}",
                            "S2T:LANG|${b64Wave8("fr-FR")}",
                            "S2T:PROBE_OK"
                        )
                    )
                } else if (macCallIndex == 2) {
                    FakeS2tProcess(
                        stdoutLines = listOf(
                            "ignored-line",
                            "S2T:START",
                            "S2T:AUDIOSTART",
                            "S2T:SPEECHSTART",
                            "S2T:RESULT|0|0.4|${b64Wave8("ignored interim")}",
                            "S2T:RESULT|bad-short",
                            "S2T:RESULT|1|bad-float|${b64Wave8("")}",
                            "S2T:RESULT|1|0.91|${b64Wave8("final hello")}",
                            "S2T:ERROR|not-allowed|${b64Wave8("mic blocked")}",
                            "S2T:ERROR|unknown-code",
                            "S2T:END"
                        )
                    )
                } else {
                    FakeS2tProcess(
                        stdoutLines = listOf(
                            "S2T:START",
                            "S2T:RESULT|0|0.55|${b64Wave8("interim hi")}",
                            "S2T:RESULT|1|0.95|${b64Wave8("final hi")}",
                            "S2T:ERROR|invalid-b64|!!!bad!!!"
                        )
                    )
                }
            }
        )
        expect(macFullDriver.isSupported).toBe(true)
        expect(macFullDriver.unavailableReason).toBeNull()
        expect(macFullDriver.supportedLanguages()).toEqual(listOf("en-US", "fr-FR"))

        val done1 = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val events1 = ArrayList<SpeechRecognitionEvent>()
        macFullDriver.start(
            sessionId = "mac-full-1",
            config = SpeechRecognitionConfig(lang = "en-\"US\"", interimResults = false),
            listener = Speech2TextListener { ev ->
                events1.add(ev)
                if (ev.kind == SpeechRecognitionEventKind.END && !done1.isCompleted) {
                    done1.complete(events1.toList())
                }
            }
        )
        val res1 = withTimeout(5_000L) { done1.await() }
        expect(res1.any { it.kind == SpeechRecognitionEventKind.START }).toBe(true)
        expect(res1.any { it.kind == SpeechRecognitionEventKind.AUDIO_START }).toBe(true)
        expect(res1.any { it.kind == SpeechRecognitionEventKind.SPEECH_START }).toBe(true)
        val res1Items = res1.filter { it.kind == SpeechRecognitionEventKind.RESULT }
        expect(res1Items.size).toEqual(1)
        expect(res1Items[0].results.single().bestTranscript).toEqual("final hello")

        val done2 = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val events2 = ArrayList<SpeechRecognitionEvent>()
        macFullDriver.start(
            sessionId = "mac-full-2",
            config = SpeechRecognitionConfig(lang = "en-US", interimResults = true),
            listener = Speech2TextListener { ev ->
                events2.add(ev)
                if (ev.kind == SpeechRecognitionEventKind.END && !done2.isCompleted) {
                    done2.complete(events2.toList())
                }
            }
        )
        val res2 = withTimeout(5_000L) { done2.await() }
        val res2Items = res2.filter { it.kind == SpeechRecognitionEventKind.RESULT }
        expect(res2Items.size).toEqual(2)
        expect(res2Items[0].results.single().isFinal).toBe(false)
        expect(res2Items[1].results.single().isFinal).toBe(true)
        macFullDriver.dispose()

        // Interactive stop, abort, read failure, and dispose with throwing process
        val interactiveProc = FakeS2tProcess(interactivePipe = true, throwOnCloseOut = true)
        val failReadProc = FakeS2tProcess(throwOnRead = true, throwOnDestroy = true, throwOnCloseOut = true)
        val abortProc = FakeS2tProcess(interactivePipe = true, throwOnDestroy = true)
        var sessionMode = 0
        val interactiveDriver = JvmMacosSpeech2TextDriver(
            swiftExecutable = "/mock/swift",
            speechFrameworkExists = { true },
            swiftExecutableExists = { true },
            processStarter = { cmd ->
                if (cmd.contains("-e")) {
                    FakeS2tProcess(stdoutLines = listOf("S2T:LANG|${b64Wave8("en-US")}", "S2T:PROBE_OK"))
                } else {
                    sessionMode++
                    when (sessionMode) {
                        1 -> interactiveProc
                        2 -> failReadProc
                        3 -> abortProc
                        else -> throw IOException("spawn session failed")
                    }
                }
            }
        )
        expect(interactiveDriver.isSupported).toBe(true)

        val started1 = CompletableDeferred<Unit>()
        val ended1 = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val evList1 = ArrayList<SpeechRecognitionEvent>()
        interactiveDriver.start("mac-stop", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            evList1.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.START && !started1.isCompleted) started1.complete(Unit)
            if (ev.kind == SpeechRecognitionEventKind.END && !ended1.isCompleted) ended1.complete(evList1.toList())
        })
        interactiveProc.pushStdoutLine("S2T:START")
        withTimeout(5_000L) { started1.await() }
        interactiveDriver.stop("mac-stop")
        withTimeout(5_000L) { ended1.await() }
        expect(interactiveProc.destroyedCount).toEqual(1)

        // Read failure without abort
        val errEnded = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val errEvents = ArrayList<SpeechRecognitionEvent>()
        interactiveDriver.start("mac-read-fail", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            errEvents.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !errEnded.isCompleted) errEnded.complete(errEvents.toList())
        })
        val errRes = withTimeout(5_000L) { errEnded.await() }
        expect(errRes[0].kind).toEqual(SpeechRecognitionEventKind.ERROR)
        expect(errRes[0].errorCode).toEqual(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)

        // Abort + dispose with throwing destroyForcibly
        val started3 = CompletableDeferred<Unit>()
        val ended3 = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val evList3 = ArrayList<SpeechRecognitionEvent>()
        interactiveDriver.start("mac-abort", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            evList3.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.START && !started3.isCompleted) started3.complete(Unit)
            if (ev.kind == SpeechRecognitionEventKind.END && !ended3.isCompleted) ended3.complete(evList3.toList())
        })
        abortProc.pushStdoutLine("S2T:START")
        withTimeout(5_000L) { started3.await() }
        interactiveDriver.abort("mac-abort")
        interactiveDriver.dispose()
        abortProc.closeStdoutPipe()
        withTimeout(5_000L) { ended3.await() }

        // Spawn failure when starting new driver
        val spawnFailDriver = JvmMacosSpeech2TextDriver(
            swiftExecutable = "/mock/swift",
            speechFrameworkExists = { true },
            swiftExecutableExists = { true },
            processStarter = { cmd ->
                if (cmd.contains("-e")) {
                    FakeS2tProcess(stdoutLines = listOf("S2T:LANG|${b64Wave8("en-US")}", "S2T:PROBE_OK"))
                } else {
                    throw IOException("cannot launch swift")
                }
            }
        )
        val spawnFailDone = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val spawnFailEvents = ArrayList<SpeechRecognitionEvent>()
        spawnFailDriver.start("mac-spawn-fail", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            spawnFailEvents.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !spawnFailDone.isCompleted) {
                spawnFailDone.complete(spawnFailEvents.toList())
            }
        })
        val spawnRes = withTimeout(5_000L) { spawnFailDone.await() }
        expect(spawnRes[0].errorCode).toEqual(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
        spawnFailDriver.dispose()
    }

    it("covers JvmLinuxSpeech2TextDriver command building, readLoop branches, stop, abort, and dispose on headless Windows", timeoutMs = 20_000L) {
        val tempDir = Files.createTempDirectory("s2t-linux-wave8").toFile()
        try {
            val capturedCmds = ArrayList<List<String>>()
            val engines = listOf("pocketsphinx_continuous", "vosk-transcriber", "pocketsphinx", "whisper-cli")
            val captures = listOf("arecord", "parecord", "pw-record", "arecord")
            for (i in engines.indices) {
                val engFile = File(tempDir, engines[i])
                engFile.writeText("stub", StandardCharsets.UTF_8)
                engFile.setExecutable(true)
                val capFile = File(tempDir, captures[i])
                capFile.writeText("stub", StandardCharsets.UTF_8)
                capFile.setExecutable(true)

                val driver = JvmLinuxSpeech2TextDriver(
                    engineCandidates = listOf(engFile.absolutePath),
                    captureCandidates = listOf(capFile.absolutePath),
                    pathOverride = tempDir.absolutePath,
                    processStarter = { cmd ->
                        capturedCmds.add(cmd)
                        FakeS2tProcess(
                            stdoutLines = listOf("", "INFO: init", "WARN: low gain", "hello linux $i", "second line"),
                            stayAliveUntilDestroy = true
                        )
                    }
                )
                val done = CompletableDeferred<List<SpeechRecognitionEvent>>()
                val events = ArrayList<SpeechRecognitionEvent>()
                driver.start(
                    sessionId = "lx-ok-$i",
                    config = SpeechRecognitionConfig(lang = if (i == 0) "" else "de-DE", continuous = (i % 2 == 1)),
                    listener = Speech2TextListener { ev ->
                        events.add(ev)
                        if (ev.kind == SpeechRecognitionEventKind.END && !done.isCompleted) {
                            done.complete(events.toList())
                        }
                    }
                )
                val res = withTimeout(5_000L) { done.await() }
                val resultEvents = res.filter { it.kind == SpeechRecognitionEventKind.RESULT }
                if (i % 2 == 0) {
                    expect(resultEvents.size).toEqual(1)
                } else {
                    expect(resultEvents.size).toEqual(2)
                }
                expect(res.last().kind).toEqual(SpeechRecognitionEventKind.END)
                driver.dispose()
            }
            expect(capturedCmds[0]).toContain("-inmic")
            expect(capturedCmds[1].last()).toContain("-i - -l 'de'")
            expect(capturedCmds[2].last()).toContain("live")
            expect(capturedCmds[3].last()).toContain("-l 'de' -")

            // Error cases: non-zero exit with audio stderr, non-audio stderr, blank stderr, zero exit no-speech, read throw, spawn throw
            val voskFile = File(tempDir, "vosk-transcriber")
            val arecordFile = File(tempDir, "arecord")
            var caseIdx = 0
            val edgeDriver = JvmLinuxSpeech2TextDriver(
                engineCandidates = listOf("vosk-transcriber"),
                captureCandidates = listOf("arecord"),
                pathOverride = tempDir.absolutePath,
                processStarter = {
                    caseIdx++
                    when (caseIdx) {
                        1 -> FakeS2tProcess(stderrText = "ALSA audio device busy", exitCodeValue = 2)
                        2 -> FakeS2tProcess(stderrText = "model corrupted", exitCodeValue = 3)
                        3 -> FakeS2tProcess(stderrText = "", exitCodeValue = 4)
                        4 -> FakeS2tProcess(stdoutLines = emptyList(), exitCodeValue = 0)
                        5 -> FakeS2tProcess(throwOnRead = true, stayAliveUntilDestroy = true)
                        else -> throw IOException("exec failed")
                    }
                }
            )
            expect(voskFile.exists()).toBe(true)
            expect(arecordFile.exists()).toBe(true)

            suspend fun runCase(sid: String): List<SpeechRecognitionEvent> {
                val d = CompletableDeferred<List<SpeechRecognitionEvent>>()
                val evs = ArrayList<SpeechRecognitionEvent>()
                edgeDriver.start(sid, SpeechRecognitionConfig(), Speech2TextListener { ev ->
                    evs.add(ev)
                    if (ev.kind == SpeechRecognitionEventKind.END && !d.isCompleted) d.complete(evs.toList())
                })
                return withTimeout(5_000L) { d.await() }
            }

            val c1 = runCase("lx-e1")
            expect(c1.first { it.kind == SpeechRecognitionEventKind.ERROR }.errorCode).toEqual(SpeechRecognitionErrorCode.AUDIO_CAPTURE)
            val c2 = runCase("lx-e2")
            expect(c2.first { it.kind == SpeechRecognitionEventKind.ERROR }.errorCode).toEqual(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
            val c3 = runCase("lx-e3")
            expect(c3.first { it.kind == SpeechRecognitionEventKind.ERROR }.errorMessage?.contains("exited with status 4")).toBe(true)
            val c4 = runCase("lx-e4")
            expect(c4.first { it.kind == SpeechRecognitionEventKind.ERROR }.errorCode).toEqual(SpeechRecognitionErrorCode.NO_SPEECH)
            val c5 = runCase("lx-e5")
            expect(c5.first { it.kind == SpeechRecognitionEventKind.ERROR }.errorCode).toEqual(SpeechRecognitionErrorCode.AUDIO_CAPTURE)
            val c6 = runCase("lx-e6")
            expect(c6.first { it.kind == SpeechRecognitionEventKind.ERROR }.errorCode).toEqual(SpeechRecognitionErrorCode.AUDIO_CAPTURE)
            edgeDriver.dispose()

            // Interactive stop, abort, and dispose with active sessions & throwing destroy
            val stopProc = FakeS2tProcess(interactivePipe = true, throwOnDestroy = true)
            val abortProc = FakeS2tProcess(interactivePipe = true, throwOnDestroy = true)
            val dispProc = FakeS2tProcess(interactivePipe = true, throwOnDestroy = true)
            var intIdx = 0
            val intDriver = JvmLinuxSpeech2TextDriver(
                engineCandidates = listOf("vosk-transcriber"),
                captureCandidates = listOf("arecord"),
                pathOverride = tempDir.absolutePath,
                processStarter = {
                    intIdx++
                    when (intIdx) {
                        1 -> stopProc
                        2 -> abortProc
                        else -> dispProc
                    }
                }
            )
            val dStop = CompletableDeferred<List<SpeechRecognitionEvent>>()
            val sEvs = ArrayList<SpeechRecognitionEvent>()
            val sStarted = CompletableDeferred<Unit>()
            intDriver.start("lx-stop", SpeechRecognitionConfig(), Speech2TextListener { ev ->
                sEvs.add(ev)
                if (ev.kind == SpeechRecognitionEventKind.AUDIO_START && !sStarted.isCompleted) sStarted.complete(Unit)
                if (ev.kind == SpeechRecognitionEventKind.END && !dStop.isCompleted) dStop.complete(sEvs.toList())
            })
            withTimeout(5_000L) { sStarted.await() }
            intDriver.stop("lx-stop")
            stopProc.closeStdoutPipe()
            val stopRes = withTimeout(5_000L) { dStop.await() }
            expect(stopRes.any { it.kind == SpeechRecognitionEventKind.ERROR }).toBe(false)

            val dAbort = CompletableDeferred<List<SpeechRecognitionEvent>>()
            val aEvs = ArrayList<SpeechRecognitionEvent>()
            val aStarted = CompletableDeferred<Unit>()
            intDriver.start("lx-abort", SpeechRecognitionConfig(), Speech2TextListener { ev ->
                aEvs.add(ev)
                if (ev.kind == SpeechRecognitionEventKind.AUDIO_START && !aStarted.isCompleted) aStarted.complete(Unit)
                if (ev.kind == SpeechRecognitionEventKind.END && !dAbort.isCompleted) dAbort.complete(aEvs.toList())
            })
            withTimeout(5_000L) { aStarted.await() }
            intDriver.abort("lx-abort")
            abortProc.closeStdoutPipe()
            val abortRes = withTimeout(5_000L) { dAbort.await() }
            expect(abortRes.any { it.errorCode == SpeechRecognitionErrorCode.ABORTED }).toBe(true)

            val dDisp = CompletableDeferred<List<SpeechRecognitionEvent>>()
            val dEvs = ArrayList<SpeechRecognitionEvent>()
            val dStarted = CompletableDeferred<Unit>()
            intDriver.start("lx-disp", SpeechRecognitionConfig(), Speech2TextListener { ev ->
                dEvs.add(ev)
                if (ev.kind == SpeechRecognitionEventKind.AUDIO_START && !dStarted.isCompleted) dStarted.complete(Unit)
                if (ev.kind == SpeechRecognitionEventKind.END && !dDisp.isCompleted) dDisp.complete(dEvs.toList())
            })
            withTimeout(5_000L) { dStarted.await() }
            intDriver.dispose()
            dispProc.closeStdoutPipe()
            withTimeout(5_000L) { dDisp.await() }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    it("covers JvmWindowsSpeech2TextDriver timeout, read errors, malformed base64, and dispose failures", timeoutMs = 20_000L) {
        // executableChecker throws
        val throwCheckDriver = JvmWindowsSpeech2TextDriver(
            powershellExecutable = "C:/bad",
            executableChecker = { throw SecurityException("denied") }
        )
        expect(throwCheckDriver.isSupported).toBe(false)
        throwCheckDriver.dispose()

        // Probe timeout
        val timeoutDriver = JvmWindowsSpeech2TextDriver(
            powershellExecutable = "mock-pwsh.exe",
            executableChecker = { true },
            processStarter = { FakeS2tProcess(waitForResult = false) }
        )
        expect(timeoutDriver.isSupported).toBe(false)
        expect(timeoutDriver.unavailableReason?.contains("Timed out")).toBe(true)
        timeoutDriver.dispose()

        // Probe throws
        val probeThrowDriver = JvmWindowsSpeech2TextDriver(
            powershellExecutable = "mock-pwsh.exe",
            executableChecker = { true },
            processStarter = { throw IOException("win probe spawn failed") }
        )
        expect(probeThrowDriver.isSupported).toBe(false)
        expect(probeThrowDriver.unavailableReason).toEqual("win probe spawn failed")
        probeThrowDriver.dispose()

        // Session edges: bad base64, interimResults=false, read throw, write/close/destroy throw, start throw
        var winMode = 0
        val interactiveWinProc = FakeS2tProcess(
            interactivePipe = true,
            throwOnWrite = true,
            throwOnCloseOut = true,
            throwOnDestroy = true,
            throwOnWaitFor = true
        )
        val winDriver = JvmWindowsSpeech2TextDriver(
            powershellExecutable = "mock-pwsh.exe",
            executableChecker = { true },
            processStarter = { cmd ->
                val isProbe = cmd.any { it.length > 80 } && winMode == 0
                if (isProbe) {
                    winMode = 1
                    FakeS2tProcess(stdoutLines = listOf("S2T:LANG|${b64Wave8("en-US")}", "S2T:PROBE_OK"))
                } else {
                    winMode++
                    when (winMode) {
                        2 -> FakeS2tProcess(
                            stdoutLines = listOf(
                                "S2T:START",
                                "S2T:HYPOTHESIS|${b64Wave8("ignored")}|0.5",
                                "S2T:HYPOTHESIS|!!!bad-b64!!!|bad-float",
                                "S2T:RESULT|0.9:!!!bad!!!;bad;:ok",
                                "S2T:RESULT|",
                                "S2T:ERROR",
                                "S2T:END"
                            ),
                            throwOnCloseOut = true,
                            throwOnDestroy = true,
                            stayAliveUntilDestroy = true
                        )
                        3 -> FakeS2tProcess(throwOnRead = true, throwOnCloseOut = true, throwOnDestroy = true)
                        4 -> interactiveWinProc
                        else -> throw IOException("win start failed")
                    }
                }
            }
        )
        expect(winDriver.isSupported).toBe(true)

        val d1 = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val e1 = ArrayList<SpeechRecognitionEvent>()
        winDriver.start("w-edge-1", SpeechRecognitionConfig(interimResults = false), Speech2TextListener { ev ->
            e1.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !d1.isCompleted) d1.complete(e1.toList())
        })
        val r1 = withTimeout(5_000L) { d1.await() }
        expect(r1.any { it.kind == SpeechRecognitionEventKind.ERROR }).toBe(true)
        expect(r1.last().kind).toEqual(SpeechRecognitionEventKind.END)

        val d2 = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val e2 = ArrayList<SpeechRecognitionEvent>()
        winDriver.start("w-edge-2", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            e2.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !d2.isCompleted) d2.complete(e2.toList())
        })
        val r2 = withTimeout(5_000L) { d2.await() }
        expect(r2[0].errorCode).toEqual(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)

        val d3 = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val e3 = ArrayList<SpeechRecognitionEvent>()
        val s3 = CompletableDeferred<Unit>()
        winDriver.start("w-edge-3", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            e3.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.START && !s3.isCompleted) s3.complete(Unit)
            if (ev.kind == SpeechRecognitionEventKind.END && !d3.isCompleted) d3.complete(e3.toList())
        })
        interactiveWinProc.pushStdoutLine("S2T:START")
        interactiveWinProc.pushStdoutLine("S2T:HYPOTHESIS|short")
        interactiveWinProc.pushStdoutLine("S2T:HYPOTHESIS|!!!bad-b64!!!|bad-float")
        interactiveWinProc.pushStdoutLine("S2T:RESULT|bad-no-colon")
        withTimeout(5_000L) { s3.await() }
        winDriver.stop("w-edge-3")
        winDriver.abort("w-edge-3")

        val d4 = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val e4 = ArrayList<SpeechRecognitionEvent>()
        winDriver.start("w-edge-4", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            e4.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !d4.isCompleted) d4.complete(e4.toList())
        })
        val r4 = withTimeout(5_000L) { d4.await() }
        expect(r4[0].errorCode).toEqual(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)

        winDriver.dispose()
        interactiveWinProc.closeStdoutPipe()
        withTimeout(5_000L) { d3.await() }
    }

    it("covers SpeechRecognizer abort-throw on dispose/reset and Speech2TextProvider defaults", timeoutMs = 15_000L) {
        val defaultImplProvider = object : Speech2TextProvider {
            override val isSupported: Boolean = true
            override val backendId: String = "default-impl"
            override val unavailableReason: String? = null
            override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {}
            override fun stop(sessionId: String) {}
            override fun abort(sessionId: String) {}
        }
        expect(defaultImplProvider.supportedLanguages()).toEqual(emptyList<String>())
        defaultImplProvider.dispose()

        val abortThrowsProvider = object : Speech2TextProvider {
            override val isSupported: Boolean = true
            override val backendId: String = "abort-throws"
            override val unavailableReason: String? = null
            override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.START))
            }
            override fun stop(sessionId: String) {}
            override fun abort(sessionId: String) {
                throw IllegalStateException("abort failed")
            }
        }
        val rec = SpeechRecognizer(injectedProvider = abortThrowsProvider)
        rec.start()
        rec.dispose()
        expect(rec.isDisposed).toBe(true)

        Speech2TextExtension.installProviderOverrideForTests(abortThrowsProvider)
        Speech2TextExtension.start()
        Speech2TextExtension.resetForTesting()
    }
}
