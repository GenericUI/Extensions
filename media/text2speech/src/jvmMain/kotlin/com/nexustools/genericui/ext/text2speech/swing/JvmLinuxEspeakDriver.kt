package com.nexustools.genericui.ext.text2speech.swing

import com.nexustools.genericui.ext.text2speech.EspeakVoiceParser
import com.nexustools.genericui.ext.text2speech.SpeechDefaultSettings
import com.nexustools.genericui.ext.text2speech.SpeechOptions
import com.nexustools.genericui.ext.text2speech.SpeechQueueMode
import com.nexustools.genericui.ext.text2speech.SpeechStatus
import com.nexustools.genericui.ext.text2speech.SpeechVoice
import com.nexustools.genericui.ext.text2speech.Text2SpeechCapabilities
import com.nexustools.genericui.ext.text2speech.Text2SpeechErrorCode
import com.nexustools.genericui.ext.text2speech.Text2SpeechEvent
import com.nexustools.genericui.ext.text2speech.Text2SpeechEventType
import com.nexustools.genericui.ext.text2speech.Text2SpeechException
import com.nexustools.genericui.ext.text2speech.Text2SpeechStateSupport
import com.nexustools.genericui.ext.text2speech.Text2SpeechUnsupportedException
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * JVM Linux host driver delegating to `espeak-ng` or `espeak` on `PATH`.
 *
 * When neither binary is installed on the host, [probeSupport] returns `false` and every
 * operational call fails fast with [Text2SpeechUnsupportedException].
 */
internal class JvmLinuxEspeakDriver(
    private val binaryCandidates: List<String> = listOf("espeak-ng", "espeak"),
    private val pathOverride: String? = null
) : SwingHostTtsDriver {

    override val backendId: String = "swing-linux-espeak"

    private val lock = Any()
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "GenericUI-JvmLinuxEspeak").apply { isDaemon = true }
    }
    private val activeProcesses = linkedMapOf<String, Process>()
    private val queuedFutures = linkedMapOf<String, Future<*>>()
    private var disposed: Boolean = false

    val resolvedBinary: String? = resolveExecutable()

    override val capabilities: Text2SpeechCapabilities
        get() {
            val supported = probeSupport()
            return Text2SpeechCapabilities(
                isSupported = supported,
                backendId = backendId,
                supportsVoiceSelection = supported,
                supportsLanguageSelection = supported,
                supportsRate = supported,
                supportsPitch = supported,
                supportsVolume = supported,
                supportsPauseResume = false,
                supportsQueueFlush = supported,
                obeysSystemDefaults = true,
                unavailableReason = if (supported) {
                    null
                } else {
                    "Neither espeak-ng nor espeak binary was found on PATH."
                }
            )
        }

    override fun probeSupport(): Boolean = !disposed && resolvedBinary != null

    override fun listVoices(): List<SpeechVoice> {
        val bin = ensureAvailable()
        return try {
            val proc = ProcessBuilder(bin, "--voices").redirectErrorStream(true).start()
            val output = BufferedReader(InputStreamReader(proc.inputStream, StandardCharsets.UTF_8)).use {
                it.readText()
            }
            proc.waitFor()
            EspeakVoiceParser.parseVoicesOutput(output)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    override fun defaultVoice(): SpeechVoice? {
        ensureAvailable()
        val voices = listVoices()
        return voices.firstOrNull { it.isDefault } ?: voices.firstOrNull()
    }

    override fun defaultSettings(): SpeechDefaultSettings {
        ensureAvailable()
        val def = defaultVoice()
        return SpeechDefaultSettings(
            defaultVoiceId = def?.id,
            defaultLanguageTag = def?.languageTag,
            rate = 1.0f,
            pitch = 1.0f,
            volume = 1.0f
        )
    }

    override fun speak(
        utteranceId: String,
        text: String,
        options: SpeechOptions,
        onEvent: (Text2SpeechEvent) -> Unit
    ) {
        val bin = ensureAvailable()
        if (options.queueMode == SpeechQueueMode.FLUSH) {
            stop()
        }
        val future = executor.submit {
            runUtterance(bin, utteranceId, text, options, onEvent)
        }
        synchronized(lock) {
            queuedFutures[utteranceId] = future
        }
    }

    override fun cancelUtterance(utteranceId: String) {
        ensureAvailable()
        val (proc, future) = synchronized(lock) {
            activeProcesses.remove(utteranceId) to queuedFutures.remove(utteranceId)
        }
        future?.cancel(true)
        proc?.destroyForcibly()
    }

    override fun pause(): Unit = throw Text2SpeechUnsupportedException(
        capability = "text2speech.pause",
        backendName = backendId,
        message = "JVM Linux eSpeak driver does not support pause/resume."
    )

    override fun resume(): Unit = throw Text2SpeechUnsupportedException(
        capability = "text2speech.resume",
        backendName = backendId,
        message = "JVM Linux eSpeak driver does not support pause/resume."
    )

    override fun stop() {
        ensureAvailable()
        val procs: List<Process>
        val futures: List<Future<*>>
        synchronized(lock) {
            procs = activeProcesses.values.toList()
            futures = queuedFutures.values.toList()
            activeProcesses.clear()
            queuedFutures.clear()
        }
        for (f in futures) f.cancel(true)
        for (p in procs) p.destroyForcibly()
    }

    override fun dispose() {
        synchronized(lock) {
            if (disposed) return
            disposed = true
        }
        val procs: List<Process>
        val futures: List<Future<*>>
        synchronized(lock) {
            procs = activeProcesses.values.toList()
            futures = queuedFutures.values.toList()
            activeProcesses.clear()
            queuedFutures.clear()
        }
        for (f in futures) f.cancel(true)
        for (p in procs) p.destroyForcibly()
        executor.shutdownNow()
    }

    private fun runUtterance(
        bin: String,
        utteranceId: String,
        text: String,
        options: SpeechOptions,
        onEvent: (Text2SpeechEvent) -> Unit
    ) {
        val args = EspeakVoiceParser.buildCliArgs(options, text)
        val cmd = ArrayList<String>(1 + args.size)
        cmd.add(bin)
        cmd.addAll(args)
        try {
            val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
            synchronized(lock) {
                activeProcesses[utteranceId] = proc
            }
            onEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.STARTED,
                    utteranceId = utteranceId,
                    text = text,
                    status = SpeechStatus.SPEAKING
                )
            )
            val exitCode = proc.waitFor()
            val stillTracked = synchronized(lock) {
                queuedFutures.remove(utteranceId)
                activeProcesses.remove(utteranceId) != null
            }
            if (!stillTracked) {
                onEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.CANCELLED,
                        utteranceId = utteranceId,
                        text = text,
                        status = SpeechStatus.IDLE
                    )
                )
            } else if (exitCode == 0) {
                onEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.COMPLETED,
                        utteranceId = utteranceId,
                        text = text,
                        status = SpeechStatus.IDLE
                    )
                )
            } else {
                onEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.ERROR,
                        utteranceId = utteranceId,
                        text = text,
                        status = SpeechStatus.ERROR,
                        errorCode = Text2SpeechErrorCode.ENGINE_FAILURE,
                        errorMessage = "'$bin' exited with status $exitCode."
                    )
                )
            }
        } catch (t: Throwable) {
            synchronized(lock) {
                queuedFutures.remove(utteranceId)
                activeProcesses.remove(utteranceId)
            }
            onEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.CANCELLED,
                    utteranceId = utteranceId,
                    text = text,
                    status = SpeechStatus.IDLE,
                    errorMessage = t.message
                )
            )
        }
    }

    private fun ensureAvailable(): String {
        Text2SpeechStateSupport.ensureSupported(capabilities)
        if (disposed) {
            throw Text2SpeechException("JvmLinuxEspeakDriver has been disposed.", Text2SpeechErrorCode.DISPOSED)
        }
        return resolvedBinary!!
    }

    private fun resolveExecutable(): String? {
        if (binaryCandidates.isEmpty()) return null
        val pathEnv = pathOverride ?: System.getenv("PATH").orEmpty()
        val dirs = pathEnv.split(File.pathSeparatorChar).filter { it.isNotBlank() }
        for (candidate in binaryCandidates) {
            val direct = File(candidate)
            if (direct.isAbsolute && direct.isFile && direct.canExecute()) {
                return direct.absolutePath
            }
            for (dir in dirs) {
                val file = File(dir, candidate)
                if (file.isFile && file.canExecute()) {
                    return file.absolutePath
                }
            }
        }
        return null
    }
}
