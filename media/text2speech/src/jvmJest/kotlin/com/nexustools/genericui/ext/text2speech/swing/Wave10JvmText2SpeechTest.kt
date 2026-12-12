package com.nexustools.genericui.ext.text2speech.swing

import com.nexustools.genericui.ext.text2speech.SpeechOptions
import com.nexustools.genericui.ext.text2speech.SpeechQueueMode
import com.nexustools.genericui.ext.text2speech.SpeechStatus
import com.nexustools.genericui.ext.text2speech.SpeechVoiceGender
import com.nexustools.genericui.ext.text2speech.Text2SpeechErrorCode
import com.nexustools.genericui.ext.text2speech.Text2SpeechEventType
import com.nexustools.genericui.ext.text2speech.Text2SpeechException
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.Volatile

private class W10StreamingInputStream : InputStream() {
    private val queue = LinkedBlockingQueue<Int>()

    fun pushLine(line: String) {
        for (b in (line + "\n").toByteArray(StandardCharsets.UTF_8)) {
            queue.offer(b.toInt() and 0xFF)
        }
    }

    fun closeEof() {
        queue.offer(-1)
    }

    override fun read(): Int {
        val next = queue.take()
        if (next == -1) {
            queue.offer(-1)
            return -1
        }
        return next
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        val first = read()
        if (first == -1) return -1
        b[off] = first.toByte()
        var count = 1
        while (count < len) {
            val peeked = queue.peek() ?: break
            if (peeked == -1) break
            val polled = queue.poll() ?: break
            b[off + count] = polled.toByte()
            count++
        }
        return count
    }
}

private class W10FakeSapiProcess(
    lines: List<String>,
    closeImmediately: Boolean,
    private val forceTimeoutBeforeForcibly: Boolean = false
) : Process() {
    private val stdoutStream = W10StreamingInputStream()
    private val stdinBuffer = ByteArrayOutputStream()
    private val stderrStream = ByteArrayInputStream(ByteArray(0))
    private val exitLatch = CountDownLatch(1)

    @Volatile
    private var terminated = false

    @Volatile
    var destroyForciblyCalled = false
        private set

    init {
        for (line in lines) {
            stdoutStream.pushLine(line)
        }
        if (closeImmediately) {
            terminated = true
            stdoutStream.closeEof()
            exitLatch.countDown()
        }
    }

    fun capturedStdin(): String = synchronized(stdinBuffer) {
        stdinBuffer.toString(StandardCharsets.UTF_8.name())
    }

    fun emitLine(line: String) {
        stdoutStream.pushLine(line)
    }

    override fun getOutputStream(): OutputStream = object : OutputStream() {
        override fun write(b: Int) {
            synchronized(stdinBuffer) { stdinBuffer.write(b) }
        }
        override fun write(b: ByteArray, off: Int, len: Int) {
            synchronized(stdinBuffer) { stdinBuffer.write(b, off, len) }
        }
    }

    override fun getInputStream(): InputStream = stdoutStream
    override fun getErrorStream(): InputStream = stderrStream
    override fun isAlive(): Boolean = !terminated

    override fun waitFor(): Int {
        exitLatch.await()
        return 0
    }

    override fun waitFor(timeout: Long, unit: TimeUnit): Boolean {
        if (forceTimeoutBeforeForcibly && !terminated) {
            return false
        }
        return exitLatch.await(timeout, unit)
    }

    override fun exitValue(): Int {
        if (!terminated) throw IllegalThreadStateException("Process still running")
        return 0
    }

    override fun destroy() {
        terminated = true
        stdoutStream.closeEof()
        exitLatch.countDown()
    }

    override fun destroyForcibly(): Process {
        destroyForciblyCalled = true
        destroy()
        return this
    }
}

@JestSuite
val wave10JvmText2SpeechSuite: JestSuiteNode = jestSuite("Wave10JvmText2SpeechTest") {

    it("covers JvmWindowsSapiDriver protocol lifecycle, init error, early exit, spawn failure, and SwingText2SpeechImpl null driver", timeoutMs = 15_000L) {
        fun b64(s: String): String = Base64.getEncoder().encodeToString(s.toByteArray(StandardCharsets.UTF_8))

        val voiceLine = "TTS:VOICE|${b64("v1")}|${b64("Voice One")}|${b64("en-US")}|Neutral|0"
        val readyLine = "TTS:READY|${b64("missing-id")}|${b64("Missing")}|${b64("en-US")}|0|100"
        val startedLine = "TTS:EVENT|STARTED|u-sapi"
        val completedLine = "TTS:EVENT|COMPLETED|u-sapi"
        val errLine = "TTS:INIT_ERROR|${b64("init failed")}"

        // 1. Live fake process protocol: voice fallback (line 318), speak, cancel, pause, resume, stop, destroyForcibly
        val okProc = W10FakeSapiProcess(
            lines = listOf(voiceLine, readyLine),
            closeImmediately = false,
            forceTimeoutBeforeForcibly = true
        )
        val okDriver = JvmWindowsSapiDriver(
            powershellExecutable = "powershell.exe",
            processStarter = { okProc }
        )
        val voices = okDriver.listVoices()
        expect(voices.size).toEqual(1)
        expect(voices[0].gender).toEqual(SpeechVoiceGender.NEUTRAL)
        expect(okDriver.defaultVoice()?.id).toEqual("v1")
        expect(okDriver.defaultSettings().defaultVoiceId).toEqual("v1")

        val gotDone = CountDownLatch(1)
        okDriver.speak("u-sapi", "Hello SAPI", SpeechOptions(queueMode = SpeechQueueMode.FLUSH)) { ev ->
            if (ev.type == Text2SpeechEventType.COMPLETED) gotDone.countDown()
        }
        okProc.emitLine(startedLine)
        okProc.emitLine(completedLine)
        expect(gotDone.await(3L, TimeUnit.SECONDS)).toBe(true)
        okDriver.cancelUtterance("u-sapi")
        okDriver.pause()
        okDriver.resume()
        okDriver.stop()
        okDriver.dispose()
        expect(okProc.destroyForciblyCalled).toBe(true)
        expect(okProc.capturedStdin()).toContain("SPEAK|u-sapi|FLUSH|")
        expect(okProc.capturedStdin()).toContain("CANCEL|u-sapi")
        expect(okProc.capturedStdin()).toContain("PAUSE")
        expect(okProc.capturedStdin()).toContain("RESUME")
        expect(okProc.capturedStdin()).toContain("STOP")
        expect(okProc.capturedStdin()).toContain("QUIT")
        expect(okDriver.probeSupport()).toBe(false)

        // 2. TTS:INIT_ERROR branch
        val errDriver = JvmWindowsSapiDriver(
            powershellExecutable = "powershell.exe",
            processStarter = { W10FakeSapiProcess(lines = listOf(errLine), closeImmediately = true) }
        )
        var initErr: Text2SpeechException? = null
        try {
            errDriver.listVoices()
        } catch (e: Text2SpeechException) {
            initErr = e
        }
        expect(initErr?.errorCode).toEqual(Text2SpeechErrorCode.NOT_INITIALIZED)
        expect(initErr?.message).toEqual("init failed")
        errDriver.dispose()

        // 3. Process exits early without TTS:READY
        val earlyDriver = JvmWindowsSapiDriver(
            powershellExecutable = "powershell.exe",
            processStarter = { W10FakeSapiProcess(lines = emptyList(), closeImmediately = true) }
        )
        var earlyErr: Text2SpeechException? = null
        try {
            earlyDriver.defaultSettings()
        } catch (e: Text2SpeechException) {
            earlyErr = e
        }
        expect(earlyErr?.errorCode).toEqual(Text2SpeechErrorCode.NOT_INITIALIZED)
        earlyDriver.dispose()

        // 4. processStarter throws IOException -> startPersistentPowerShell catch block
        val spawnFailDriver = JvmWindowsSapiDriver(
            powershellExecutable = "powershell.exe",
            processStarter = { throw IOException("spawn failed") }
        )
        var spawnErr: Text2SpeechException? = null
        try {
            spawnFailDriver.listVoices()
        } catch (e: Text2SpeechException) {
            spawnErr = e
        }
        expect(spawnErr?.errorCode).toEqual(Text2SpeechErrorCode.NOT_INITIALIZED)
        expect(spawnErr?.message).toEqual("spawn failed")
        spawnFailDriver.dispose()

        // 5. Protocol parser coverage for all event kinds
        expect(okDriver.parseProtocolEvent(listOf("TTS:EVENT", "STARTED"))).toBeNull()
        expect(okDriver.parseProtocolEvent(listOf("TTS:EVENT", "PAUSED", "u1"))?.type).toEqual(Text2SpeechEventType.PAUSED)
        expect(okDriver.parseProtocolEvent(listOf("TTS:EVENT", "RESUMED", "u1"))?.type).toEqual(Text2SpeechEventType.RESUMED)
        expect(okDriver.parseProtocolEvent(listOf("TTS:EVENT", "CANCELLED", "u1"))?.type).toEqual(Text2SpeechEventType.CANCELLED)
        expect(okDriver.parseProtocolEvent(listOf("TTS:EVENT", "BOUNDARY", "u1", "2", "4"))?.charLength).toEqual(4)
        expect(okDriver.parseProtocolEvent(listOf("TTS:EVENT", "ERROR", "u1", "VOICE_NOT_FOUND", b64("missing")))?.errorCode)
            .toEqual(Text2SpeechErrorCode.VOICE_NOT_FOUND)
        expect(okDriver.parseProtocolEvent(listOf("TTS:EVENT", "ERROR", "u1", "OTHER", b64("oops")))?.errorCode)
            .toEqual(Text2SpeechErrorCode.ENGINE_FAILURE)
        expect(okDriver.parseProtocolEvent(listOf("TTS:EVENT", "UNKNOWN", "u1"))).toBeNull()

        // 6. SwingText2SpeechImpl(driver = null) -> UNSUPPORTED status
        val nullDriverImpl = SwingText2SpeechImpl(driver = null)
        expect(nullDriverImpl.status).toEqual(SpeechStatus.UNSUPPORTED)
        nullDriverImpl.dispose()
    }
}
