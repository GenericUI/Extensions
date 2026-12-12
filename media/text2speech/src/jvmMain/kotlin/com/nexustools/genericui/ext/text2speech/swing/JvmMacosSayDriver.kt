package com.nexustools.genericui.ext.text2speech.swing

import com.nexustools.genericui.ext.text2speech.SpeechDefaultSettings
import com.nexustools.genericui.ext.text2speech.SpeechOptions
import com.nexustools.genericui.ext.text2speech.SpeechQueueMode
import com.nexustools.genericui.ext.text2speech.SpeechStatus
import com.nexustools.genericui.ext.text2speech.SpeechVoice
import com.nexustools.genericui.ext.text2speech.SpeechVoiceGender
import com.nexustools.genericui.ext.text2speech.SpeechVoiceQuality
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
import kotlin.math.roundToInt

/**
 * JVM macOS host driver delegating to the native `/usr/bin/say` command-line synthesizer.
 */
internal class JvmMacosSayDriver(
    private val sayExecutable: String = "/usr/bin/say"
) : SwingHostTtsDriver {

    override val backendId: String = "swing-macos-say"

    private val lock = Any()
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "GenericUI-JvmMacosSay").apply { isDaemon = true }
    }
    private val activeProcesses = linkedMapOf<String, Process>()
    private val queuedFutures = linkedMapOf<String, Future<*>>()
    private var disposed: Boolean = false

    override val capabilities: Text2SpeechCapabilities
        get() {
            val supported = probeSupport()
            return Text2SpeechCapabilities(
                isSupported = supported,
                backendId = backendId,
                supportsVoiceSelection = supported,
                supportsLanguageSelection = supported,
                supportsRate = supported,
                supportsPitch = false,
                supportsVolume = false,
                supportsPauseResume = false,
                supportsQueueFlush = supported,
                obeysSystemDefaults = true,
                unavailableReason = if (supported) null else "macOS 'say' executable ($sayExecutable) is unavailable."
            )
        }

    override fun probeSupport(): Boolean {
        if (disposed) return false
        return try {
            File(sayExecutable).canExecute()
        } catch (_: Throwable) {
            false
        }
    }

    override fun listVoices(): List<SpeechVoice> {
        ensureAvailable()
        val voices = mutableListOf<SpeechVoice>()
        try {
            val proc = ProcessBuilder(sayExecutable, "-v", "?").redirectErrorStream(true).start()
            BufferedReader(InputStreamReader(proc.inputStream, StandardCharsets.UTF_8)).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    val hashIdx = line.indexOf('#')
                    val left = (if (hashIdx >= 0) line.substring(0, hashIdx) else line).trim()
                    if (left.isEmpty()) continue
                    val lastSpace = left.lastIndexOf(' ')
                    if (lastSpace <= 0) continue
                    val name = left.substring(0, lastSpace).trim()
                    val lang = left.substring(lastSpace + 1).trim().replace('_', '-')
                    if (name.isNotEmpty()) {
                        voices.add(
                            SpeechVoice(
                                id = name,
                                name = name,
                                languageTag = lang.ifBlank { "und" },
                                gender = SpeechVoiceGender.UNSPECIFIED,
                                quality = SpeechVoiceQuality.DEFAULT,
                                isDefault = false,
                                isNetworkRequired = false
                            )
                        )
                    }
                }
            }
            proc.waitFor()
        } catch (_: Throwable) {
        }
        return voices
    }

    override fun defaultVoice(): SpeechVoice? {
        ensureAvailable()
        val voices = listVoices()
        return voices.firstOrNull { it.languageTag.startsWith("en", ignoreCase = true) } ?: voices.firstOrNull()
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
        ensureAvailable()
        if (options.queueMode == SpeechQueueMode.FLUSH) {
            stop()
        }
        val future = executor.submit {
            runUtterance(utteranceId, text, options, onEvent)
        }
        synchronized(lock) {
            queuedFutures[utteranceId] = future
        }
    }

    override fun cancelUtterance(utteranceId: String) {
        val (proc, future) = synchronized(lock) {
            activeProcesses.remove(utteranceId) to queuedFutures.remove(utteranceId)
        }
        future?.cancel(true)
        proc?.destroyForcibly()
    }

    override fun pause(): Unit = throw Text2SpeechUnsupportedException(
        capability = "text2speech.pause",
        backendName = backendId,
        message = "macOS 'say' CLI driver does not support pause/resume."
    )

    override fun resume(): Unit = throw Text2SpeechUnsupportedException(
        capability = "text2speech.resume",
        backendName = backendId,
        message = "macOS 'say' CLI driver does not support pause/resume."
    )

    override fun stop() {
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
        stop()
        executor.shutdownNow()
    }

    private fun runUtterance(
        utteranceId: String,
        text: String,
        options: SpeechOptions,
        onEvent: (Text2SpeechEvent) -> Unit
    ) {
        val cmd = mutableListOf(sayExecutable)
        val voiceArg = if (!options.voiceId.isNullOrBlank()) {
            options.voiceId.trim()
        } else if (!options.languageTag.isNullOrBlank()) {
            Text2SpeechStateSupport.matchVoice(listVoices(), null, options.languageTag)?.id
        } else {
            null
        }
        if (voiceArg != null) {
            cmd.add("-v")
            cmd.add(voiceArg)
        }
        options.rate?.let { rate ->
            val wpm = (175f * rate).roundToInt().coerceIn(60, 500)
            cmd.add("-r")
            cmd.add(wpm.toString())
        }
        cmd.add(text)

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
            val wasTracked = synchronized(lock) {
                queuedFutures.remove(utteranceId)
                activeProcesses.remove(utteranceId) != null
            }
            if (!wasTracked) {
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
                        errorMessage = "macOS 'say' exited with code $exitCode."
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

    private fun ensureAvailable() {
        Text2SpeechStateSupport.ensureSupported(capabilities)
        if (disposed) {
            throw Text2SpeechException("JvmMacosSayDriver has been disposed.", Text2SpeechErrorCode.DISPOSED)
        }
    }
}
