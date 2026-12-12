package com.nexustools.genericui.ext.speech2text.jvm

import com.nexustools.genericui.ext.speech2text.Speech2TextException
import com.nexustools.genericui.ext.speech2text.Speech2TextExtension
import com.nexustools.genericui.ext.speech2text.Speech2TextListener
import com.nexustools.genericui.ext.speech2text.Speech2TextProvider
import com.nexustools.genericui.ext.speech2text.Speech2TextState
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionConfig
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionErrorCode
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEvent
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEventKind
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionResultItem
import com.nexustools.genericui.ext.speech2text.SpeechRecognizer
import com.nexustools.genericui.ext.speech2text.res.GeneratedResourceRegistry
import com.nexustools.genericui.ext.speech2text.res.R
import com.nexustools.genericui.ext.speech2text.res.RC
import com.nexustools.genericui.ext.speech2text.res.Resource
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private fun b64W11(value: String): String =
    Base64.getEncoder().encodeToString(value.toByteArray(StandardCharsets.UTF_8))

private class W11DefaultSpeech2TextProvider : Speech2TextProvider {
    override val isSupported: Boolean = true
    override val backendId: String = "w11-default-iface"
    override val unavailableReason: String? = null
    override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {}
    override fun stop(sessionId: String) {}
    override fun abort(sessionId: String) {}
}

private class W11FakeProcess(
    stdoutLines: List<String> = emptyList(),
    stderrText: String = "",
    private val exitCodeValue: Int = 0,
    private val waitForResult: Boolean = true,
    private val throwOnRead: Boolean = false,
    private val throwOnStderrRead: Boolean = false,
    private val throwNullMessage: Boolean = false,
    private val throwOnDestroy: Boolean = false,
    private val interactivePipe: Boolean = false,
    private val stayAliveUntilDestroy: Boolean = false,
    private val startThenBlockAndThrowOnRead: Boolean = false
) : Process() {

    private var aliveFlag: Boolean = stayAliveUntilDestroy || interactivePipe || startThenBlockAndThrowOnRead
    private val pipedOut = if (interactivePipe) PipedOutputStream() else null
    private val pipedIn = if (interactivePipe) PipedInputStream(pipedOut) else null
    private val readGate = CountDownLatch(1)

    private val stdoutBytes = stdoutLines.joinToString("\n").let {
        if (stdoutLines.isEmpty()) ByteArray(0) else "$it\n".toByteArray(StandardCharsets.UTF_8)
    }

    private val customInputStream: InputStream = when {
        startThenBlockAndThrowOnRead -> {
            val prefix = "S2T:START\n".toByteArray(StandardCharsets.UTF_8)
            var idx = 0
            object : InputStream() {
                override fun read(): Int {
                    if (idx < prefix.size) {
                        return prefix[idx++].toInt() and 0xFF
                    }
                    readGate.await(5L, TimeUnit.SECONDS)
                    throw IOException("aborted read")
                }

                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (off < 0 || len < 0 || len > b.size - off) {
                        throw IndexOutOfBoundsException()
                    }
                    if (len == 0) return 0
                    if (idx < prefix.size) {
                        val count = minOf(len, prefix.size - idx)
                        prefix.copyInto(b, off, idx, idx + count)
                        idx += count
                        return count
                    }
                    readGate.await(5L, TimeUnit.SECONDS)
                    throw IOException("aborted read")
                }

                override fun available(): Int = (prefix.size - idx).coerceAtLeast(0)
            }
        }
        throwOnRead -> object : InputStream() {
            override fun read(): Int = throw IOException(if (throwNullMessage) null else "simulated read failure")
        }
        interactivePipe && pipedIn != null -> pipedIn
        else -> ByteArrayInputStream(stdoutBytes)
    }

    private val customErrorStream: InputStream = if (throwOnStderrRead) {
        object : InputStream() {
            override fun read(): Int = throw IOException("simulated stderr read failure")
        }
    } else {
        ByteArrayInputStream(stderrText.toByteArray(StandardCharsets.UTF_8))
    }

    private val customOutputStream: OutputStream = object : FilterOutputStream(ByteArrayOutputStream()) {}

    fun pushStdoutLine(line: String) {
        val pOut = pipedOut ?: return
        pOut.write("$line\n".toByteArray(StandardCharsets.UTF_8))
        pOut.flush()
    }

    fun releaseReadGate() {
        readGate.countDown()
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
        aliveFlag = false
        return exitCodeValue
    }
    override fun waitFor(timeout: Long, unit: TimeUnit): Boolean {
        if (!waitForResult) return false
        aliveFlag = false
        return true
    }
    override fun exitValue(): Int = exitCodeValue
    override fun destroy() {
        if (throwOnDestroy) throw RuntimeException("destroy fail")
        aliveFlag = false
        closeStdoutPipe()
    }
    override fun destroyForcibly(): Process {
        if (throwOnDestroy) throw RuntimeException("destroyForcibly fail")
        aliveFlag = false
        closeStdoutPipe()
        return this
    }
    override fun isAlive(): Boolean = aliveFlag
}

@JestSuite
val wave11JvmSpeech2TextSuite: JestSuiteNode = jestSuite("Wave11JvmSpeech2TextTest") {

    afterEach {
        Speech2TextExtension.resetForTesting()
    }

    it("covers Speech2TextProvider defaults, Speech2TextException/Event models, Speech2TextExtension, and SpeechRecognizer branches", timeoutMs = 15_000L) {
        // Speech2TextProvider default interface methods
        val defaultProv: Speech2TextProvider = W11DefaultSpeech2TextProvider()
        expect(defaultProv.supportedLanguages()).toEqual(emptyList<String>())
        defaultProv.dispose()

        // Speech2TextException default args & getter
        val exDefault = Speech2TextException("boom")
        expect(exDefault.errorCode).toBe(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
        val exFull = Speech2TextException("boom2", SpeechRecognitionErrorCode.NETWORK, RuntimeException("root"))
        expect(exFull.errorCode).toBe(SpeechRecognitionErrorCode.NETWORK)

        // SpeechRecognitionEvent.resultIndex and SpeechRecognitionEventKind.w3cName
        val ev = SpeechRecognitionEvent(SpeechRecognitionEventKind.RESULT, resultIndex = 2)
        expect(ev.resultIndex).toBe(2)
        for (kind in SpeechRecognitionEventKind.entries) {
            expect(kind.w3cName.isNotEmpty()).toBe(true)
        }

        // Speech2TextExtension.currentProvider() caching & idle resetForTesting
        val pA = Speech2TextExtension.currentProvider()
        val pB = Speech2TextExtension.currentProvider()
        expect(pA === pB).toBe(true)
        Speech2TextExtension.resetForTesting()

        // SpeechRecognizer: unsupported provider, duplicate listener, double disposable.dispose(), idle stop/abort/dispose
        val unsupProv = object : Speech2TextProvider {
            override val isSupported: Boolean = false
            override val backendId: String = "w11-unsup"
            override val unavailableReason: String = "nope"
            override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {}
            override fun stop(sessionId: String) {}
            override fun abort(sessionId: String) {}
        }
        val unsupRec = SpeechRecognizer(injectedProvider = unsupProv)
        expect(unsupRec.isSupported).toBe(false)
        unsupRec.stop()
        unsupRec.abort()
        val dupListener = Speech2TextListener {}
        val d1 = unsupRec.addListener(dupListener)
        val d2 = unsupRec.addListener(dupListener)
        d1.dispose()
        d1.dispose()
        d2.dispose()
        unsupRec.dispose()
        expect(unsupRec.isSupported).toBe(false)
        unsupRec.stop()
        unsupRec.abort()
        val postDisposeDisp = unsupRec.addListener(dupListener)
        postDisposeDisp.dispose()
        unsupRec.dispose()

        // SpeechRecognizer.shared dispose when IDLE
        SpeechRecognizer.shared.dispose()
        expect(SpeechRecognizer.shared.state).toBe(Speech2TextState.IDLE)

        // start() synchronously emits END then throws (activeRunToken != runToken branch), plus start() throwing null-message Throwable
        val syncEndThenThrowProv = object : Speech2TextProvider {
            override val isSupported: Boolean = true
            override val backendId: String = "w11-sync-end-throw"
            override val unavailableReason: String? = null
            override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
                throw RuntimeException(null as String?)
            }
            override fun stop(sessionId: String) {}
            override fun abort(sessionId: String) {}
        }
        val recSync = SpeechRecognizer(injectedProvider = syncEndThenThrowProv)
        val syncEvents = ArrayList<SpeechRecognitionEvent>()
        recSync.addListener { syncEvents.add(it) }
        recSync.start()
        expect(recSync.state).toBe(Speech2TextState.IDLE)
        expect(syncEvents.any { it.kind == SpeechRecognitionEventKind.ERROR }).toBe(true)
        recSync.dispose()

        // stop() and abort() throwing null-message RuntimeException and Speech2TextException, plus STOPPING guard
        var throwSpeechExOnStop = false
        val stopAbortThrowProv = object : Speech2TextProvider {
            override val isSupported: Boolean = true
            override val backendId: String = "w11-stop-abort-throw"
            override val unavailableReason: String? = null
            override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.START))
            }
            override fun stop(sessionId: String) {
                if (throwSpeechExOnStop) {
                    throw Speech2TextException("stop-typed", SpeechRecognitionErrorCode.NETWORK)
                }
                throw RuntimeException(null as String?)
            }
            override fun abort(sessionId: String) {
                throw RuntimeException(null as String?)
            }
        }
        val recThrow = SpeechRecognizer(injectedProvider = stopAbortThrowProv)
        val throwEvents = ArrayList<SpeechRecognitionEvent>()
        recThrow.addListener { throwEvents.add(it) }
        recThrow.start()
        recThrow.stop()
        expect(throwEvents.any { it.errorCode == SpeechRecognitionErrorCode.ABORTED }).toBe(true)

        throwEvents.clear()
        throwSpeechExOnStop = true
        recThrow.start()
        recThrow.stop()
        expect(throwEvents.any { it.errorCode == SpeechRecognitionErrorCode.NETWORK }).toBe(true)

        throwEvents.clear()
        recThrow.start()
        recThrow.abort()
        expect(throwEvents.any { it.errorCode == SpeechRecognitionErrorCode.ABORTED }).toBe(true)

        // STOPPING guard on stop()
        val holdProv = object : Speech2TextProvider {
            override val isSupported: Boolean = true
            override val backendId: String = "w11-hold"
            override val unavailableReason: String? = null
            var lastListener: Speech2TextListener? = null
            override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {
                lastListener = listener
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.START))
            }
            override fun stop(sessionId: String) {}
            override fun abort(sessionId: String) {}
        }
        val recHold = SpeechRecognizer(injectedProvider = holdProv)
        recHold.start()
        recHold.stop()
        expect(recHold.state).toBe(Speech2TextState.STOPPING)
        recHold.stop()
        holdProv.lastListener?.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
        recHold.dispose()

        // recognizeOnce() default args + interim result + post-completion RESULT/NOMATCH/ERROR
        val multiEventProv = object : Speech2TextProvider {
            override val isSupported: Boolean = true
            override val backendId: String = "w11-multi"
            override val unavailableReason: String? = null
            override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.START))
                listener.onSpeechRecognitionEvent(
                    SpeechRecognitionEvent(
                        kind = SpeechRecognitionEventKind.RESULT,
                        results = listOf(SpeechRecognitionResultItem(isFinal = false, alternatives = emptyList()))
                    )
                )
                listener.onSpeechRecognitionEvent(
                    SpeechRecognitionEvent(
                        kind = SpeechRecognitionEventKind.RESULT,
                        results = listOf(SpeechRecognitionResultItem(isFinal = true, alternatives = emptyList()))
                    )
                )
                listener.onSpeechRecognitionEvent(
                    SpeechRecognitionEvent(
                        kind = SpeechRecognitionEventKind.RESULT,
                        results = listOf(SpeechRecognitionResultItem(isFinal = true, alternatives = emptyList()))
                    )
                )
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.NOMATCH))
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.ERROR))
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
            }
            override fun stop(sessionId: String) {}
            override fun abort(sessionId: String) {}
        }
        val recMulti = SpeechRecognizer(injectedProvider = multiEventProv)
        val onceItem = recMulti.recognizeOnce()
        expect(onceItem.isFinal).toBe(true)
        recMulti.dispose()

        // recognizeOnce() NOMATCH with null errorMessage & ERROR with null errorCode/errorMessage
        val nullNomatchProv = object : Speech2TextProvider {
            override val isSupported: Boolean = true
            override val backendId: String = "w11-nomatch"
            override val unavailableReason: String? = null
            override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.NOMATCH, errorMessage = null))
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
            }
            override fun stop(sessionId: String) {}
            override fun abort(sessionId: String) {}
        }
        val recNm = SpeechRecognizer(injectedProvider = nullNomatchProv)
        var nmErr: Speech2TextException? = null
        try {
            recNm.recognizeOnce()
        } catch (e: Speech2TextException) {
            nmErr = e
        }
        expect(nmErr?.errorCode).toBe(SpeechRecognitionErrorCode.NO_SPEECH)
        recNm.dispose()

        val nullErrProv = object : Speech2TextProvider {
            override val isSupported: Boolean = true
            override val backendId: String = "w11-nullerr"
            override val unavailableReason: String? = null
            override fun start(sessionId: String, config: SpeechRecognitionConfig, listener: Speech2TextListener) {
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.ERROR, errorCode = null, errorMessage = null))
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
            }
            override fun stop(sessionId: String) {}
            override fun abort(sessionId: String) {}
        }
        val recNe = SpeechRecognizer(injectedProvider = nullErrProv)
        var neErr: Speech2TextException? = null
        try {
            recNe.recognizeOnce()
        } catch (e: Speech2TextException) {
            neErr = e
        }
        expect(neErr?.errorCode).toBe(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
        recNe.dispose()
    }

    it("covers JvmSpeech2TextProvider null driver and detectHostDriver OS branches", timeoutMs = 10_000L) {
        val nullDriverProv = JvmSpeech2TextProvider(driver = null)
        expect(nullDriverProv.isSupported).toBe(false)
        expect(nullDriverProv.supportedLanguages()).toEqual(emptyList<String>())
        val events = ArrayList<SpeechRecognitionEvent>()
        nullDriverProv.start("s-null", SpeechRecognitionConfig(), Speech2TextListener { events.add(it) })
        expect(events.size).toBe(2)
        expect(events[0].kind).toBe(SpeechRecognitionEventKind.ERROR)
        expect(events[1].kind).toBe(SpeechRecognitionEventKind.END)
        nullDriverProv.stop("s-null")
        nullDriverProv.abort("s-null")
        nullDriverProv.dispose()

        val prevOs = System.getProperty("os.name")
        try {
            System.setProperty("os.name", "Mac OS X")
            expect(JvmSpeech2TextProvider.detectHostDriver() is JvmMacosSpeech2TextDriver).toBe(true)

            System.setProperty("os.name", "Darwin")
            expect(JvmSpeech2TextProvider.detectHostDriver() is JvmMacosSpeech2TextDriver).toBe(true)

            System.setProperty("os.name", "Linux")
            expect(JvmSpeech2TextProvider.detectHostDriver() is JvmLinuxSpeech2TextDriver).toBe(true)

            System.setProperty("os.name", "AIX")
            expect(JvmSpeech2TextProvider.detectHostDriver() is JvmLinuxSpeech2TextDriver).toBe(true)

            System.setProperty("os.name", "SunOS")
            expect(JvmSpeech2TextProvider.detectHostDriver()).toBeNull()

            System.clearProperty("os.name")
            expect(JvmSpeech2TextProvider.detectHostDriver()).toBeNull()
        } finally {
            if (prevOs != null) {
                System.setProperty("os.name", prevOs)
            } else {
                System.clearProperty("os.name")
            }
        }
    }

    it("covers JvmLinuxSpeech2TextDriver executable resolution, default processStarter catch, stderr/read error branches, and active stop/abort/dispose", timeoutMs = 20_000L) {
        // Default pathOverride = null resolution
        val defaultPathDriver = JvmLinuxSpeech2TextDriver(
            engineCandidates = listOf("nonexistent-w11-s2t-bin"),
            captureCandidates = listOf("nonexistent-w11-cap-bin")
        )
        expect(defaultPathDriver.resolvedEngineBinary).toBeNull()
        expect(defaultPathDriver.resolvedCaptureBinary).toBeNull()
        defaultPathDriver.dispose()

        val tempDir = Files.createTempDirectory("w11-linux-s2t").toFile()
        try {
            val engineFile = File(tempDir, "pocketsphinx_continuous").apply {
                writeText("dummy")
                setExecutable(true)
            }

            // Absolute candidate + default processStarter (fails to exec dummy text file, hits catch & line 33)
            val realSpawnDriver = JvmLinuxSpeech2TextDriver(
                engineCandidates = listOf(engineFile.absolutePath),
                captureCandidates = emptyList(),
                pathOverride = ""
            )
            expect(realSpawnDriver.resolvedEngineBinary).toEqual(engineFile.absolutePath)
            val dSpawn = CompletableDeferred<List<SpeechRecognitionEvent>>()
            val eSpawn = ArrayList<SpeechRecognitionEvent>()
            realSpawnDriver.start("lin-real", SpeechRecognitionConfig(), Speech2TextListener { ev ->
                eSpawn.add(ev)
                if (ev.kind == SpeechRecognitionEventKind.END && !dSpawn.isCompleted) dSpawn.complete(eSpawn.toList())
            })
            val rSpawn = withTimeout(5_000L) { dSpawn.await() }
            expect(rSpawn[0].errorCode).toBe(SpeechRecognitionErrorCode.AUDIO_CAPTURE)
            realSpawnDriver.dispose()

            // Relative candidate in pathOverride + null-message processStarter throw + stderr/read branches + active stop/abort/dispose
            var mode = 0
            val interactiveLin = W11FakeProcess(interactivePipe = true, throwOnDestroy = true)
            val linDriver = JvmLinuxSpeech2TextDriver(
                engineCandidates = listOf("pocketsphinx_continuous"),
                captureCandidates = emptyList(),
                pathOverride = tempDir.absolutePath,
                processStarter = {
                    mode++
                    when (mode) {
                        1 -> throw RuntimeException(null as String?)
                        2 -> W11FakeProcess(exitCodeValue = 0, waitForResult = false, stayAliveUntilDestroy = true)
                        3 -> W11FakeProcess(exitCodeValue = 2, throwOnStderrRead = true)
                        4 -> W11FakeProcess(exitCodeValue = 2, stderrText = "alsa failure")
                        5 -> W11FakeProcess(exitCodeValue = 2, stderrText = "pulse failure")
                        6 -> W11FakeProcess(exitCodeValue = 2, stderrText = "device busy")
                        7 -> W11FakeProcess(exitCodeValue = 2, stderrText = "generic engine crash")
                        8 -> W11FakeProcess(throwOnRead = true, throwNullMessage = true)
                        else -> interactiveLin
                    }
                }
            )
            expect(linDriver.isSupported).toBe(true)

            suspend fun runOne(sid: String): List<SpeechRecognitionEvent> {
                val df = CompletableDeferred<List<SpeechRecognitionEvent>>()
                val evs = ArrayList<SpeechRecognitionEvent>()
                linDriver.start(sid, SpeechRecognitionConfig(), Speech2TextListener { ev ->
                    evs.add(ev)
                    if (ev.kind == SpeechRecognitionEventKind.END && !df.isCompleted) df.complete(evs.toList())
                })
                return withTimeout(5_000L) { df.await() }
            }

            val r1 = runOne("l1")
            expect(r1[0].errorCode).toBe(SpeechRecognitionErrorCode.AUDIO_CAPTURE)
            val r2 = runOne("l2")
            expect(r2.any { it.errorCode == SpeechRecognitionErrorCode.NO_SPEECH }).toBe(true)
            val r3 = runOne("l3")
            expect(r3.any { it.errorCode == SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED }).toBe(true)
            val r4 = runOne("l4")
            expect(r4.any { it.errorCode == SpeechRecognitionErrorCode.AUDIO_CAPTURE }).toBe(true)
            val r5 = runOne("l5")
            expect(r5.any { it.errorCode == SpeechRecognitionErrorCode.AUDIO_CAPTURE }).toBe(true)
            val r6 = runOne("l6")
            expect(r6.any { it.errorCode == SpeechRecognitionErrorCode.AUDIO_CAPTURE }).toBe(true)
            val r7 = runOne("l7")
            expect(r7.any { it.errorCode == SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED }).toBe(true)
            val r8 = runOne("l8")
            expect(r8.any { it.errorCode == SpeechRecognitionErrorCode.AUDIO_CAPTURE }).toBe(true)

            // Active session stop/abort with throwOnDestroy = true
            val s9 = CompletableDeferred<Unit>()
            val d9 = CompletableDeferred<List<SpeechRecognitionEvent>>()
            val e9 = ArrayList<SpeechRecognitionEvent>()
            linDriver.start("l9", SpeechRecognitionConfig(), Speech2TextListener { ev ->
                e9.add(ev)
                if (ev.kind == SpeechRecognitionEventKind.START && !s9.isCompleted) s9.complete(Unit)
                if (ev.kind == SpeechRecognitionEventKind.END && !d9.isCompleted) d9.complete(e9.toList())
            })
            withTimeout(5_000L) { s9.await() }
            linDriver.stop("l9")
            linDriver.abort("l9")
            linDriver.dispose()
            interactiveLin.closeStdoutPipe()
            withTimeout(5_000L) { d9.await() }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    it("covers JvmWindowsSpeech2TextDriver defaults, probe edge lines, protocol variants, and error/dispose paths", timeoutMs = 20_000L) {
        // Default constructor + executableChecker paths
        val defWin = JvmWindowsSpeech2TextDriver()
        defWin.dispose()
        val namedExeWin = JvmWindowsSpeech2TextDriver(
            powershellExecutable = "powershell.exe",
            processStarter = { throw RuntimeException(null as String?) }
        )
        expect(namedExeWin.isSupported).toBe(false)
        // Start when unsupported hits !supportedCached branch
        val dUnsup = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val eUnsup = ArrayList<SpeechRecognitionEvent>()
        namedExeWin.start("w-unsup", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            eUnsup.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !dUnsup.isCompleted) dUnsup.complete(eUnsup.toList())
        })
        val rUnsup = withTimeout(5_000L) { dUnsup.await() }
        expect(rUnsup[0].errorCode).toBe(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
        namedExeWin.dispose()

        val missingExeWin = JvmWindowsSpeech2TextDriver(powershellExecutable = "Z:\\nonexistent\\w11\\powershell.exe")
        expect(missingExeWin.isSupported).toBe(false)
        missingExeWin.dispose()

        // Probe with empty LANG, duplicate LANG, empty PROBE_ERR, PROBE_OK with empty langs
        val probeEmptyLangWin = JvmWindowsSpeech2TextDriver(
            powershellExecutable = "powershell.exe",
            executableChecker = { true },
            processStarter = {
                W11FakeProcess(
                    stdoutLines = listOf(
                        "S2T:LANG|",
                        "S2T:PROBE_ERR|",
                        "S2T:PROBE_OK"
                    )
                )
            }
        )
        expect(probeEmptyLangWin.isSupported).toBe(false)
        probeEmptyLangWin.dispose()

        val probeNonEmptyErrWin = JvmWindowsSpeech2TextDriver(
            powershellExecutable = "powershell.exe",
            executableChecker = { true },
            processStarter = {
                W11FakeProcess(stdoutLines = listOf("S2T:PROBE_ERR|${b64W11("probe failed")}"))
            }
        )
        expect(probeNonEmptyErrWin.isSupported).toBe(false)
        expect(probeNonEmptyErrWin.unavailableReason).toEqual("probe failed")
        probeNonEmptyErrWin.dispose()

        // Full protocol + read error (aborted vs non-aborted, null message) + dispose waitFor=false destroyForcibly
        var winMode = 0
        val winAbortProc = W11FakeProcess(startThenBlockAndThrowOnRead = true)
        val interactiveWin = W11FakeProcess(interactivePipe = true, waitForResult = false, stayAliveUntilDestroy = true)
        val winDriver = JvmWindowsSpeech2TextDriver(
            powershellExecutable = "powershell.exe",
            executableChecker = { true },
            processStarter = {
                winMode++
                when (winMode) {
                    1 -> W11FakeProcess(
                        stdoutLines = listOf(
                            "S2T:LANG|${b64W11("en-US")}",
                            "S2T:LANG|${b64W11("en-US")}",
                            "S2T:PROBE_OK"
                        )
                    )
                    2 -> W11FakeProcess(
                        stdoutLines = listOf(
                            "noise-line",
                            "S2T:START",
                            "S2T:AUDIOSTART",
                            "S2T:SOUNDSTART",
                            "S2T:SPEECHSTART",
                            "S2T:HYPOTHESIS|${b64W11("maybe")}|badfloat",
                            "S2T:RESULT",
                            "S2T:RESULT|badfloat:${b64W11("ok")};0.8:${b64W11("")}",
                            "S2T:SPEECHEND",
                            "S2T:SOUNDEND",
                            "S2T:AUDIOEND",
                            "S2T:NOMATCH",
                            "S2T:UNKNOWN",
                            "S2T:END"
                        )
                    )
                    3 -> W11FakeProcess(throwOnRead = true, throwNullMessage = true)
                    4 -> throw RuntimeException(null as String?)
                    5 -> winAbortProc
                    else -> interactiveWin
                }
            }
        )
        expect(winDriver.isSupported).toBe(true)

        val dProto = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val eProto = ArrayList<SpeechRecognitionEvent>()
        winDriver.start("win-proto", SpeechRecognitionConfig(interimResults = true, maxAlternatives = 2), Speech2TextListener { ev ->
            eProto.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !dProto.isCompleted) dProto.complete(eProto.toList())
        })
        val rProto = withTimeout(5_000L) { dProto.await() }
        expect(rProto.any { it.kind == SpeechRecognitionEventKind.NOMATCH }).toBe(true)
        expect(rProto.any { it.kind == SpeechRecognitionEventKind.RESULT }).toBe(true)

        val dReadErr = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val eReadErr = ArrayList<SpeechRecognitionEvent>()
        winDriver.start("win-rerr", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            eReadErr.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !dReadErr.isCompleted) dReadErr.complete(eReadErr.toList())
        })
        val rReadErr = withTimeout(5_000L) { dReadErr.await() }
        expect(rReadErr.any { it.errorCode == SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED }).toBe(true)

        val dStartErr = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val eStartErr = ArrayList<SpeechRecognitionEvent>()
        winDriver.start("win-serr", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            eStartErr.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !dStartErr.isCompleted) dStartErr.complete(eStartErr.toList())
        })
        val rStartErr = withTimeout(5_000L) { dStartErr.await() }
        expect(rStartErr[0].errorCode).toBe(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)

        // Aborted read error (abortedByCaller == true)
        val sAbortWin = CompletableDeferred<Unit>()
        val dAbortWin = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val eAbortWin = ArrayList<SpeechRecognitionEvent>()
        winDriver.start("win-abort-read", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            eAbortWin.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.START && !sAbortWin.isCompleted) sAbortWin.complete(Unit)
            if (ev.kind == SpeechRecognitionEventKind.END && !dAbortWin.isCompleted) dAbortWin.complete(eAbortWin.toList())
        })
        withTimeout(5_000L) { sAbortWin.await() }
        winDriver.abort("win-abort-read")
        winAbortProc.releaseReadGate()
        val rAbortWin = withTimeout(5_000L) { dAbortWin.await() }
        expect(rAbortWin.any { it.errorCode == SpeechRecognitionErrorCode.ABORTED }).toBe(true)

        // Interactive session + dispose when waitForResult=false
        val sInter = CompletableDeferred<Unit>()
        val dInter = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val eInter = ArrayList<SpeechRecognitionEvent>()
        winDriver.start("win-inter", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            eInter.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.START && !sInter.isCompleted) sInter.complete(Unit)
            if (ev.kind == SpeechRecognitionEventKind.END && !dInter.isCompleted) dInter.complete(eInter.toList())
        })
        interactiveWin.pushStdoutLine("S2T:START")
        withTimeout(5_000L) { sInter.await() }
        winDriver.dispose()
        interactiveWin.closeStdoutPipe()
        withTimeout(5_000L) { dInter.await() }
    }

    it("covers JvmMacosSpeech2TextDriver defaults, probe catches, protocol variants, and error/dispose paths", timeoutMs = 20_000L) {
        // Default swiftExecutableExists & throwing speechFrameworkExists
        val fwThrowMac = JvmMacosSpeech2TextDriver(
            swiftExecutable = "Z:\\nonexistent\\w11\\swift",
            speechFrameworkExists = { throw RuntimeException("fw boom") }
        )
        expect(fwThrowMac.isSupported).toBe(false)
        fwThrowMac.dispose()

        val defCheckMac = JvmMacosSpeech2TextDriver(
            swiftExecutable = "Z:\\nonexistent\\w11\\swift",
            speechFrameworkExists = { true }
        )
        expect(defCheckMac.isSupported).toBe(false)
        defCheckMac.dispose()

        // Default processStarter failing on nonexistent swift
        val defProcMac = JvmMacosSpeech2TextDriver(
            swiftExecutable = "Z:\\nonexistent\\w11\\swift",
            speechFrameworkExists = { true },
            swiftExecutableExists = { true }
        )
        expect(defProcMac.isSupported).toBe(false)
        // start() when !supportedCached
        val dMacUnsup = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val eMacUnsup = ArrayList<SpeechRecognitionEvent>()
        defProcMac.start("mac-unsup", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            eMacUnsup.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !dMacUnsup.isCompleted) dMacUnsup.complete(eMacUnsup.toList())
        })
        val rMacUnsup = withTimeout(5_000L) { dMacUnsup.await() }
        expect(rMacUnsup[0].errorCode).toBe(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)
        defProcMac.dispose()

        // Probe throwing null-message RuntimeException
        val probeNullThrowMac = JvmMacosSpeech2TextDriver(
            swiftExecutable = "/mock/swift",
            speechFrameworkExists = { true },
            swiftExecutableExists = { true },
            processStarter = { throw RuntimeException(null as String?) }
        )
        expect(probeNullThrowMac.isSupported).toBe(false)
        probeNullThrowMac.dispose()

        // Full protocol + read errors + start throw + active stop/abort/dispose with throwOnDestroy
        var macMode = 0
        val macAbortProc = W11FakeProcess(startThenBlockAndThrowOnRead = true)
        val interactiveMac = W11FakeProcess(interactivePipe = true, throwOnDestroy = true)
        val macDriver = JvmMacosSpeech2TextDriver(
            swiftExecutable = "/mock/swift",
            speechFrameworkExists = { true },
            swiftExecutableExists = { true },
            processStarter = {
                macMode++
                when (macMode) {
                    1 -> W11FakeProcess(
                        stdoutLines = listOf(
                            "S2T:LANG|",
                            "S2T:LANG|${b64W11("en-US")}",
                            "S2T:LANG|${b64W11("en-US")}",
                            "S2T:PROBE_ERR|err",
                            "S2T:PROBE_OK"
                        )
                    )
                    2 -> W11FakeProcess(
                        stdoutLines = listOf(
                            "ignored",
                            "S2T:START",
                            "S2T:AUDIOSTART",
                            "S2T:SPEECHSTART",
                            "S2T:RESULT|short",
                            "S2T:RESULT|0|0.5|${b64W11("interim")}",
                            "S2T:RESULT|1|bad|${b64W11("")}",
                            "S2T:RESULT|1|0.9|${b64W11("final")}",
                            "S2T:UNKNOWN",
                            "S2T:ERROR|aborted|${b64W11("err")}",
                            "S2T:END"
                        )
                    )
                    3 -> W11FakeProcess(throwOnRead = true, throwNullMessage = true)
                    4 -> throw RuntimeException(null as String?)
                    5 -> macAbortProc
                    else -> interactiveMac
                }
            }
        )
        expect(macDriver.isSupported).toBe(true)

        val dMacProto = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val eMacProto = ArrayList<SpeechRecognitionEvent>()
        macDriver.start("mac-proto", SpeechRecognitionConfig(interimResults = true), Speech2TextListener { ev ->
            eMacProto.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !dMacProto.isCompleted) dMacProto.complete(eMacProto.toList())
        })
        val rMacProto = withTimeout(5_000L) { dMacProto.await() }
        expect(rMacProto.any { it.kind == SpeechRecognitionEventKind.RESULT }).toBe(true)

        val dMacReadErr = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val eMacReadErr = ArrayList<SpeechRecognitionEvent>()
        macDriver.start("mac-rerr", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            eMacReadErr.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !dMacReadErr.isCompleted) dMacReadErr.complete(eMacReadErr.toList())
        })
        val rMacReadErr = withTimeout(5_000L) { dMacReadErr.await() }
        expect(rMacReadErr.any { it.errorCode == SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED }).toBe(true)

        val dMacStartErr = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val eMacStartErr = ArrayList<SpeechRecognitionEvent>()
        macDriver.start("mac-serr", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            eMacStartErr.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.END && !dMacStartErr.isCompleted) dMacStartErr.complete(eMacStartErr.toList())
        })
        val rMacStartErr = withTimeout(5_000L) { dMacStartErr.await() }
        expect(rMacStartErr[0].errorCode).toBe(SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED)

        val sAbortMac = CompletableDeferred<Unit>()
        val dAbortMac = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val eAbortMac = ArrayList<SpeechRecognitionEvent>()
        macDriver.start("mac-abort-read", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            eAbortMac.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.START && !sAbortMac.isCompleted) sAbortMac.complete(Unit)
            if (ev.kind == SpeechRecognitionEventKind.END && !dAbortMac.isCompleted) dAbortMac.complete(eAbortMac.toList())
        })
        withTimeout(5_000L) { sAbortMac.await() }
        macDriver.abort("mac-abort-read")
        macAbortProc.releaseReadGate()
        val rAbortMac = withTimeout(5_000L) { dAbortMac.await() }
        expect(rAbortMac.any { it.errorCode == SpeechRecognitionErrorCode.ABORTED }).toBe(true)

        val sMacInter = CompletableDeferred<Unit>()
        val dMacInter = CompletableDeferred<List<SpeechRecognitionEvent>>()
        val eMacInter = ArrayList<SpeechRecognitionEvent>()
        macDriver.start("mac-inter", SpeechRecognitionConfig(), Speech2TextListener { ev ->
            eMacInter.add(ev)
            if (ev.kind == SpeechRecognitionEventKind.START && !sMacInter.isCompleted) sMacInter.complete(Unit)
            if (ev.kind == SpeechRecognitionEventKind.END && !dMacInter.isCompleted) dMacInter.complete(eMacInter.toList())
        })
        interactiveMac.pushStdoutLine("S2T:START")
        withTimeout(5_000L) { sMacInter.await() }
        macDriver.stop("mac-inter")
        macDriver.abort("mac-inter")
        macDriver.dispose()
        interactiveMac.closeStdoutPipe()
        withTimeout(5_000L) { dMacInter.await() }
    }

    it("covers generated R, RC, Resource, and GeneratedResourceRegistry for speech2text", timeoutMs = 10_000L) {
        GeneratedResourceRegistry.ensureInitialized()
        expect(R === Resource).toBe(true)
        expect(RC.drawable === Resource.drawable).toBe(true)
        expect(RC.string === Resource.string).toBe(true)
        expect(RC.color === Resource.color).toBe(true)
        expect(RC.dimen === Resource.dimen).toBe(true)
        expect(RC.integer === Resource.integer).toBe(true)
        expect(RC.bool === Resource.bool).toBe(true)
        expect(RC.raw === Resource.raw).toBe(true)
        expect(RC.font === Resource.font).toBe(true)
        expect(RC.xml === Resource.xml).toBe(true)
        expect(RC.style === Resource.style).toBe(true)

        val strId = ResourceID(0x709F0921, ResourceType.STRING, "w11_s2t_str")
        val rawId = ResourceID(0x709F0922, ResourceType.RAW, "w11_s2t_raw")
        expect(Resource.getString(strId)).toEqual("w11_s2t_str")
        expect(Resource.getString(strId, "arg1")).toEqual("w11_s2t_str")
        expect(RC.getString(strId)).toEqual("w11_s2t_str")
        expect(RC.getString(strId, "arg1")).toEqual("w11_s2t_str")
        expect(Resource.getColor(strId)).toEqual(RC.getColor(strId))
        expect(Resource.getDimenPx(strId)).toBe(RC.getDimen(strId))
        expect(Resource.getInteger(strId)).toBe(0)
        expect(Resource.getBool(strId)).toBe(false)
        expect(Resource.getUrl(rawId).isNotEmpty()).toBe(true)
        expect(RC.icon(rawId).startsWith("res://")).toBe(true)
        expect(RC.getDrawable(rawId)).toBeNull()
        expect(Resource.getBytes(rawId)).toBeNull()
        expect(Resource.openReadable(rawId)).toBeNull()
        expect(Resource.openStream(rawId)).toBeNull()
        expect(Resource.getImageBuffer(rawId)).toBeNotNull()
    }
}
