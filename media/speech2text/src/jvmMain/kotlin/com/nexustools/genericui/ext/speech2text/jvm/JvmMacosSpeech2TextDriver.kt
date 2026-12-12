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
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * JVM macOS host driver probing `Speech.framework` / `AppKit` (`SFSpeechRecognizer`) via
 * `/usr/bin/swift` and running live microphone recognition when authorized.
 */
internal class JvmMacosSpeech2TextDriver(
    private val swiftExecutable: String = "/usr/bin/swift",
    private val speechFrameworkExists: () -> Boolean = {
        File("/System/Library/Frameworks/Speech.framework").exists()
    },
    private val swiftExecutableExists: (String) -> Boolean = { path ->
        try {
            File(path).canExecute()
        } catch (_: Throwable) {
            false
        }
    },
    private val processStarter: (List<String>) -> Process = { cmd ->
        ProcessBuilder(cmd).redirectErrorStream(true).start()
    }
) : JvmHostSpeech2TextDriver {

    private data class ActiveSession(
        val sessionId: String,
        val config: SpeechRecognitionConfig,
        val listener: Speech2TextListener,
        val process: Process,
        val writer: BufferedWriter,
        val accumulatedResults: MutableList<SpeechRecognitionResultItem> = ArrayList(),
        var abortedByCaller: Boolean = false,
        var ended: Boolean = false
    )

    override val backendId: String = "jvm-macos-speech"

    private val lock = Any()
    private val activeSessions = LinkedHashMap<String, ActiveSession>()
    private var probed: Boolean = false
    private var supportedCached: Boolean = false
    private var unavailableReasonCached: String? = null
    private var languagesCached: List<String> = emptyList()
    private var disposed: Boolean = false

    override val isSupported: Boolean
        get() {
            ensureProbed()
            return synchronized(lock) { !disposed && supportedCached }
        }

    override val unavailableReason: String?
        get() {
            ensureProbed()
            return synchronized(lock) { unavailableReasonCached }
        }

    override fun supportedLanguages(): List<String> {
        ensureProbed()
        return synchronized(lock) { languagesCached }
    }

    override fun start(
        sessionId: String,
        config: SpeechRecognitionConfig,
        listener: Speech2TextListener
    ) {
        ensureProbed()
        val (canRun, reason) = synchronized(lock) {
            when {
                disposed -> false to "macOS Speech2Text driver has been disposed."
                !supportedCached -> false to (unavailableReasonCached ?: "Apple Speech framework is unavailable.")
                else -> true to null
            }
        }
        if (!canRun) {
            GenericUiThreading.runOnLogic {
                Speech2TextEventSupport.emitErrorAndEnd(
                    listener = listener,
                    errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                    errorMessage = reason ?: "macOS Speech recognition unavailable."
                )
            }
            return
        }

        val script = buildSwiftScript(config)
        try {
            val proc = processStarter(listOf(swiftExecutable, "-"))
            val writer = BufferedWriter(OutputStreamWriter(proc.outputStream, StandardCharsets.UTF_8))
            val reader = BufferedReader(InputStreamReader(proc.inputStream, StandardCharsets.UTF_8))
            writer.write(script)
            writer.newLine()
            writer.flush()
            val session = ActiveSession(
                sessionId = sessionId,
                config = config,
                listener = listener,
                process = proc,
                writer = writer
            )
            synchronized(lock) {
                activeSessions[sessionId] = session
            }
            val thread = Thread({
                readLoop(session, reader)
            }, "GenericUI-JvmMacosS2T-$sessionId")
            thread.isDaemon = true
            thread.start()
        } catch (t: Throwable) {
            GenericUiThreading.runOnLogic {
                Speech2TextEventSupport.emitErrorAndEnd(
                    listener = listener,
                    errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                    errorMessage = t.message ?: "Failed to start macOS Speech helper."
                )
            }
        }
    }

    override fun stop(sessionId: String) {
        val session = synchronized(lock) { activeSessions[sessionId] } ?: return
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

    private fun readLoop(session: ActiveSession, reader: BufferedReader) {
        try {
            while (true) {
                val line = reader.readLine() ?: break
                if (!line.startsWith("S2T:")) continue
                val parts = line.split('|')
                when (parts[0]) {
                    "S2T:START" -> emitEvent(session, SpeechRecognitionEvent(SpeechRecognitionEventKind.START))
                    "S2T:AUDIOSTART" -> emitEvent(session, SpeechRecognitionEvent(SpeechRecognitionEventKind.AUDIO_START))
                    "S2T:SPEECHSTART" -> emitEvent(session, SpeechRecognitionEvent(SpeechRecognitionEventKind.SPEECH_START))
                    "S2T:RESULT" -> if (parts.size >= 4) {
                        val isFinal = parts[1] == "1"
                        if (!isFinal && !session.config.interimResults) continue
                        val conf = (parts[2].toFloatOrNull() ?: 0f).coerceIn(0f, 1f)
                        val text = decodeB64(parts[3])
                        if (text.isNotEmpty()) {
                            val item = SpeechRecognitionResultItem(
                                isFinal = isFinal,
                                alternatives = listOf(SpeechRecognitionAlternative(text, conf))
                            )
                            val (idx, snapshot) = synchronized(lock) {
                                if (isFinal) {
                                    val rIdx = session.accumulatedResults.size
                                    session.accumulatedResults.add(item)
                                    rIdx to session.accumulatedResults.toList()
                                } else {
                                    val combined = session.accumulatedResults + item
                                    (combined.size - 1).coerceAtLeast(0) to combined
                                }
                            }
                            emitEvent(
                                session,
                                SpeechRecognitionEvent(
                                    kind = SpeechRecognitionEventKind.RESULT,
                                    resultIndex = idx,
                                    results = snapshot
                                )
                            )
                        }
                    }
                    "S2T:ERROR" -> {
                        val code = SpeechRecognitionErrorCode.fromW3cName(parts.getOrNull(1))
                            ?: SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED
                        val msg = parts.getOrNull(2)?.let(::decodeB64).orEmpty()
                        emitEvent(session, SpeechRecognitionEvent(SpeechRecognitionEventKind.ERROR, errorCode = code, errorMessage = msg))
                    }
                    "S2T:END" -> {
                        finishSession(session)
                        break
                    }
                }
            }
        } catch (t: Throwable) {
            if (!session.ended) {
                emitEvent(
                    session,
                    SpeechRecognitionEvent(
                        kind = SpeechRecognitionEventKind.ERROR,
                        errorCode = if (session.abortedByCaller) SpeechRecognitionErrorCode.ABORTED else SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                        errorMessage = t.message ?: "macOS Speech process exited unexpectedly."
                    )
                )
            }
        } finally {
            finishSession(session)
            try {
                session.writer.close()
            } catch (_: Throwable) {
            }
        }
    }

    private fun finishSession(session: ActiveSession) {
        val shouldEmit = synchronized(lock) {
            activeSessions.remove(session.sessionId)
            if (session.ended) false else {
                session.ended = true
                true
            }
        }
        if (shouldEmit) {
            emitEvent(session, SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
        }
    }

    private fun emitEvent(session: ActiveSession, event: SpeechRecognitionEvent) {
        GenericUiThreading.runOnLogic {
            session.listener.onSpeechRecognitionEvent(event)
        }
    }

    private fun ensureProbed() {
        synchronized(lock) {
            if (probed) return
        }
        val speechFrameworkAvailable = try {
            speechFrameworkExists()
        } catch (_: Throwable) {
            false
        }
        val swiftReady = try {
            swiftExecutableExists(swiftExecutable)
        } catch (_: Throwable) {
            false
        }
        if (!speechFrameworkAvailable || !swiftReady) {
            synchronized(lock) {
                probed = true
                supportedCached = false
                languagesCached = emptyList()
                unavailableReasonCached = "macOS Speech.framework or $swiftExecutable is unavailable."
            }
            return
        }

        val langs = ArrayList<String>()
        var ok = false
        var errMsg: String? = null
        try {
            val probeCode = """
                import Foundation
                import Speech
                let locales = SFSpeechRecognizer.supportedLocales()
                for loc in locales {
                    let b64 = Data(loc.identifier.replacingOccurrences(of: "_", with: "-").utf8).base64EncodedString()
                    print("S2T:LANG|" + b64)
                }
                let rec = SFSpeechRecognizer()
                if rec != nil {
                    print("S2T:PROBE_OK")
                } else {
                    print("S2T:PROBE_ERR|unavailable")
                }
            """.trimIndent()
            val proc = processStarter(listOf(swiftExecutable, "-e", probeCode))
            if (!proc.waitFor(8_000L, TimeUnit.MILLISECONDS)) {
                proc.destroyForcibly()
                errMsg = "Timed out probing macOS SFSpeechRecognizer."
            } else {
                BufferedReader(InputStreamReader(proc.inputStream, StandardCharsets.UTF_8)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.startsWith("S2T:LANG|")) {
                            val tag = decodeB64(line.removePrefix("S2T:LANG|")).trim()
                            if (tag.isNotEmpty() && tag !in langs) langs.add(tag)
                        } else if (line == "S2T:PROBE_OK") {
                            ok = true
                        } else if (line.startsWith("S2T:PROBE_ERR|")) {
                            errMsg = "SFSpeechRecognizer is unavailable on this macOS host."
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            ok = false
            errMsg = t.message ?: "Failed to probe macOS SFSpeechRecognizer."
        }
        synchronized(lock) {
            probed = true
            supportedCached = ok && langs.isNotEmpty()
            languagesCached = langs
            unavailableReasonCached = if (supportedCached) null else (errMsg ?: "No SFSpeechRecognizer locales available.")
        }
    }

    private fun decodeB64(b64: String): String {
        if (b64.isEmpty()) return ""
        return try {
            String(Base64.getDecoder().decode(b64), StandardCharsets.UTF_8)
        } catch (_: Throwable) {
            ""
        }
    }

    private fun buildSwiftScript(config: SpeechRecognitionConfig): String {
        val lang = config.lang.trim().replace("\"", "\\\"")
        val interim = if (config.interimResults) "true" else "false"
        return """
            import Foundation
            import Speech
            import AVFoundation
            func b64(_ s: String) -> String { return Data(s.utf8).base64EncodedString() }
            func emit(_ line: String) { print(line); fflush(stdout) }
            let auth = SFSpeechRecognizer.authorizationStatus()
            if auth == .denied || auth == .restricted {
                emit("S2T:ERROR|not-allowed|" + b64("Speech recognition authorization denied or restricted."))
                emit("S2T:END")
                exit(0)
            }
            let localeId = "$lang"
            let rec = localeId.isEmpty ? SFSpeechRecognizer() : SFSpeechRecognizer(locale: Locale(identifier: localeId))
            guard let recognizer = rec else {
                emit("S2T:ERROR|language-not-supported|" + b64("Unsupported locale: " + localeId))
                emit("S2T:END")
                exit(0)
            }
            if !recognizer.isAvailable {
                emit("S2T:ERROR|service-not-allowed|" + b64("SFSpeechRecognizer is currently unavailable."))
                emit("S2T:END")
                exit(0)
            }
            let engine = AVAudioEngine()
            let request = SFSpeechAudioBufferRecognitionRequest()
            request.shouldReportPartialResults = $interim
            let inputNode = engine.inputNode
            let format = inputNode.outputFormat(forBus: 0)
            if format.channelCount == 0 {
                emit("S2T:ERROR|audio-capture|" + b64("No audio input channels available."))
                emit("S2T:END")
                exit(0)
            }
            inputNode.installTap(onBus: 0, bufferSize: 1024, format: format) { buf, _ in
                request.append(buf)
            }
            engine.prepare()
            do {
                try engine.start()
            } catch {
                emit("S2T:ERROR|audio-capture|" + b64(error.localizedDescription))
                emit("S2T:END")
                exit(0)
            }
            emit("S2T:START")
            emit("S2T:AUDIOSTART")
            let _ = recognizer.recognitionTask(with: request) { result, error in
                if let res = result {
                    let txt = res.bestTranscription.formattedString
                    let segs = res.bestTranscription.segments
                    let conf = segs.isEmpty ? 1.0 : Double(segs.map { Double(${'$'}0.confidence) }.reduce(0.0, +)) / Double(segs.count)
                    emit("S2T:RESULT|" + (res.isFinal ? "1" : "0") + "|" + String(conf) + "|" + b64(txt))
                    if res.isFinal {
                        engine.stop()
                        inputNode.removeTap(onBus: 0)
                        emit("S2T:END")
                        exit(0)
                    }
                }
                if let err = error {
                    engine.stop()
                    inputNode.removeTap(onBus: 0)
                    emit("S2T:ERROR|no-speech|" + b64(err.localizedDescription))
                    emit("S2T:END")
                    exit(0)
                }
            }
            RunLoop.current.run()
        """.trimIndent()
    }
}
