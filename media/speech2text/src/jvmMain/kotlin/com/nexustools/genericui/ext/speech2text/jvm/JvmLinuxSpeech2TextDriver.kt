package com.nexustools.genericui.ext.speech2text.jvm

import com.nexustools.genericui.ext.speech2text.Speech2TextEventSupport
import com.nexustools.genericui.ext.speech2text.Speech2TextListener
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionAlternative
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionConfig
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionErrorCode
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEvent
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEventKind
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionResultItem
import com.nexustools.genericui.threading.GenericUiThreading
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

/**
 * JVM Linux host driver probing offline speech recognition CLI binaries (`vosk-transcriber`,
 * `pocketsphinx_continuous`, `pocketsphinx`, `whisper-cli`) and audio capture tools (`arecord`,
 * `parecord`, `pw-record`) on `PATH`.
 */
internal class JvmLinuxSpeech2TextDriver(
    private val engineCandidates: List<String> = listOf(
        "vosk-transcriber",
        "pocketsphinx_continuous",
        "pocketsphinx",
        "whisper-cli"
    ),
    private val captureCandidates: List<String> = listOf("arecord", "parecord", "pw-record"),
    private val pathOverride: String? = null,
    private val processStarter: (List<String>) -> Process = { cmd ->
        ProcessBuilder(cmd).redirectErrorStream(false).start()
    }
) : JvmHostSpeech2TextDriver {

    private data class ActiveSession(
        val sessionId: String,
        val config: SpeechRecognitionConfig,
        val listener: Speech2TextListener,
        val process: Process,
        val accumulatedResults: MutableList<SpeechRecognitionResultItem> = ArrayList(),
        var stoppedByCaller: Boolean = false,
        var abortedByCaller: Boolean = false,
        var ended: Boolean = false
    )

    override val backendId: String = "jvm-linux-cli"

    private val lock = Any()
    private val activeSessions = LinkedHashMap<String, ActiveSession>()
    private var disposed: Boolean = false

    val resolvedEngineBinary: String? = resolveExecutable(engineCandidates)
    val resolvedCaptureBinary: String? = resolveExecutable(captureCandidates)

    override val isSupported: Boolean
        get() = !disposed && resolvedEngineBinary != null

    override val unavailableReason: String?
        get() = if (resolvedEngineBinary != null) {
            null
        } else {
            "No offline Linux speech recognition engine (vosk-transcriber, pocketsphinx_continuous, pocketsphinx, whisper-cli) found on PATH."
        }

    override fun supportedLanguages(): List<String> =
        if (isSupported) listOf("en-US") else emptyList()

    override fun start(
        sessionId: String,
        config: SpeechRecognitionConfig,
        listener: Speech2TextListener
    ) {
        val engineBin = resolvedEngineBinary
        if (disposed || engineBin == null) {
            GenericUiThreading.runOnLogic {
                Speech2TextEventSupport.emitErrorAndEnd(
                    listener = listener,
                    errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                    errorMessage = unavailableReason ?: "Linux speech recognition engine unavailable."
                )
            }
            return
        }

        val engineName = File(engineBin).name.lowercase()
        val captureBin = resolvedCaptureBinary
        if (engineName != "pocketsphinx_continuous" && captureBin == null) {
            GenericUiThreading.runOnLogic {
                Speech2TextEventSupport.emitErrorAndEnd(
                    listener = listener,
                    errorCode = SpeechRecognitionErrorCode.AUDIO_CAPTURE,
                    errorMessage = "No Linux audio capture utility (arecord, parecord, pw-record) found on PATH."
                )
            }
            return
        }

        val cmd = buildRecognitionCommand(engineBin, engineName, captureBin, config)
        try {
            val proc = processStarter(cmd)
            val session = ActiveSession(
                sessionId = sessionId,
                config = config,
                listener = listener,
                process = proc
            )
            synchronized(lock) {
                activeSessions[sessionId] = session
            }
            val reader = BufferedReader(InputStreamReader(proc.inputStream, StandardCharsets.UTF_8))
            val thread = Thread({
                readLoop(session, reader, engineName)
            }, "GenericUI-JvmLinuxS2T-$sessionId")
            thread.isDaemon = true
            thread.start()
        } catch (t: Throwable) {
            GenericUiThreading.runOnLogic {
                Speech2TextEventSupport.emitErrorAndEnd(
                    listener = listener,
                    errorCode = SpeechRecognitionErrorCode.AUDIO_CAPTURE,
                    errorMessage = t.message ?: "Failed to spawn Linux speech recognition pipeline."
                )
            }
        }
    }

    override fun stop(sessionId: String) {
        val session = synchronized(lock) {
            activeSessions[sessionId]?.also { it.stoppedByCaller = true }
        } ?: return
        try {
            session.process.destroy()
        } catch (_: Throwable) {
        }
    }

    override fun abort(sessionId: String) {
        val session = synchronized(lock) {
            activeSessions[sessionId]?.also { it.abortedByCaller = true }
        } ?: return
        try {
            session.process.destroyForcibly()
        } catch (_: Throwable) {
        }
    }

    override fun dispose() {
        val sessions = synchronized(lock) {
            if (disposed) return
            disposed = true
            activeSessions.values.toList()
        }
        for (s in sessions) {
            s.abortedByCaller = true
            try {
                s.process.destroyForcibly()
            } catch (_: Throwable) {
            }
        }
    }

    private fun readLoop(session: ActiveSession, reader: BufferedReader, engineName: String) {
        emitEvent(session, SpeechRecognitionEvent(SpeechRecognitionEventKind.START))
        emitEvent(session, SpeechRecognitionEvent(SpeechRecognitionEventKind.AUDIO_START))
        var emittedAnyResult = false
        try {
            while (true) {
                val line = reader.readLine() ?: break
                val text = line.trim()
                if (text.isEmpty() || text.startsWith("INFO:") || text.startsWith("WARN:")) continue
                emittedAnyResult = true
                val item = SpeechRecognitionResultItem(
                    isFinal = true,
                    alternatives = listOf(SpeechRecognitionAlternative(text, 1.0f))
                )
                val (idx, snapshot) = synchronized(lock) {
                    val rIdx = session.accumulatedResults.size
                    session.accumulatedResults.add(item)
                    rIdx to session.accumulatedResults.toList()
                }
                emitEvent(
                    session,
                    SpeechRecognitionEvent(
                        kind = SpeechRecognitionEventKind.RESULT,
                        resultIndex = idx,
                        results = snapshot
                    )
                )
                if (!session.config.continuous) {
                    session.process.destroy()
                    break
                }
            }
            session.process.waitFor(500L, TimeUnit.MILLISECONDS)
            val exitCode = if (session.process.isAlive) 0 else session.process.exitValue()
            if (session.abortedByCaller) {
                emitEvent(
                    session,
                    SpeechRecognitionEvent(
                        kind = SpeechRecognitionEventKind.ERROR,
                        errorCode = SpeechRecognitionErrorCode.ABORTED,
                        errorMessage = "Speech recognition aborted."
                    )
                )
            } else if (!emittedAnyResult && exitCode != 0 && !session.stoppedByCaller) {
                val errOut = try {
                    BufferedReader(InputStreamReader(session.process.errorStream, StandardCharsets.UTF_8)).readText().trim()
                } catch (_: Throwable) {
                    ""
                }
                val code = if ("audio" in errOut.lowercase() || "alsa" in errOut.lowercase() || "pulse" in errOut.lowercase() || "device" in errOut.lowercase()) {
                    SpeechRecognitionErrorCode.AUDIO_CAPTURE
                } else {
                    SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED
                }
                emitEvent(
                    session,
                    SpeechRecognitionEvent(
                        kind = SpeechRecognitionEventKind.ERROR,
                        errorCode = code,
                        errorMessage = errOut.ifBlank { "'$engineName' exited with status $exitCode." }
                    )
                )
            } else if (!emittedAnyResult && !session.stoppedByCaller) {
                emitEvent(
                    session,
                    SpeechRecognitionEvent(
                        kind = SpeechRecognitionEventKind.ERROR,
                        errorCode = SpeechRecognitionErrorCode.NO_SPEECH,
                        errorMessage = "No speech recognized."
                    )
                )
            }
        } catch (t: Throwable) {
            emitEvent(
                session,
                SpeechRecognitionEvent(
                    kind = SpeechRecognitionEventKind.ERROR,
                    errorCode = SpeechRecognitionErrorCode.AUDIO_CAPTURE,
                    errorMessage = t.message ?: "Linux speech recognition failed."
                )
            )
        } finally {
            val shouldEnd = synchronized(lock) {
                activeSessions.remove(session.sessionId)
                if (session.ended) false else {
                    session.ended = true
                    true
                }
            }
            if (shouldEnd) {
                emitEvent(session, SpeechRecognitionEvent(SpeechRecognitionEventKind.AUDIO_END))
                emitEvent(session, SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
            }
            if (session.process.isAlive) {
                session.process.destroyForcibly()
            }
        }
    }

    private fun emitEvent(session: ActiveSession, event: SpeechRecognitionEvent) {
        GenericUiThreading.runOnLogic {
            session.listener.onSpeechRecognitionEvent(event)
        }
    }

    private fun buildRecognitionCommand(
        engineBin: String,
        engineName: String,
        captureBin: String?,
        config: SpeechRecognitionConfig
    ): List<String> {
        val lang = config.lang.trim().lowercase()
        val langShort = lang.substringBefore('-').ifBlank { "en" }
        return when {
            engineName == "pocketsphinx_continuous" -> listOf(engineBin, "-inmic", "yes", "-logfn", "/dev/null")
            engineName == "vosk-transcriber" -> {
                val capCmd = buildCapturePipelineShell(captureBin!!, "${shellQuote(engineBin)} -i - -l ${shellQuote(langShort)}")
                listOf("sh", "-c", capCmd)
            }
            engineName == "pocketsphinx" -> {
                val capCmd = buildCapturePipelineShell(captureBin!!, "${shellQuote(engineBin)} live")
                listOf("sh", "-c", capCmd)
            }
            else -> {
                val capCmd = buildCapturePipelineShell(captureBin!!, "${shellQuote(engineBin)} -l ${shellQuote(langShort)} -")
                listOf("sh", "-c", capCmd)
            }
        }
    }

    private fun buildCapturePipelineShell(captureBin: String, engineCmd: String): String {
        val capName = File(captureBin).name.lowercase()
        val recordCmd = when (capName) {
            "arecord" -> "${shellQuote(captureBin)} -q -f S16_LE -r 16000 -c 1 -t wav -"
            "parecord" -> "${shellQuote(captureBin)} --rate=16000 --channels=1 --format=s16le --file-format=wav"
            else -> "${shellQuote(captureBin)} --rate=16000 --channels=1 -"
        }
        return "$recordCmd | $engineCmd"
    }

    private fun shellQuote(arg: String): String = "'" + arg.replace("'", "'\"'\"'") + "'"

    private fun resolveExecutable(candidates: List<String>): String? {
        val pathEnv = pathOverride ?: System.getenv("PATH").orEmpty()
        val dirs = pathEnv.split(File.pathSeparatorChar).filter { it.isNotBlank() }
        for (candidate in candidates) {
            val direct = File(candidate)
            if (direct.isAbsolute && direct.isFile && direct.canExecute()) return direct.absolutePath
            for (dir in dirs) {
                val f = File(dir, candidate)
                if (f.isFile && f.canExecute()) return f.absolutePath
            }
        }
        return null
    }
}
