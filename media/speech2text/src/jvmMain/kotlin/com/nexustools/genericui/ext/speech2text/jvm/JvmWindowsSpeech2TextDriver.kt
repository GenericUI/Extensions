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
 * JVM Windows driver probing and running `.NET System.Speech.Recognition.SpeechRecognitionEngine`
 * inside a hidden PowerShell process over a UTF-8 Base64 line protocol.
 */
internal class JvmWindowsSpeech2TextDriver(
    private val powershellExecutable: String = resolvePowershellPath(),
    private val executableChecker: (String) -> Boolean = { path ->
        try {
            val f = File(path)
            f.isFile || path.equals("powershell.exe", ignoreCase = true)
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

    override val backendId: String = "jvm-windows-sapi5"

    private val lock = Any()
    private val activeSessions = LinkedHashMap<String, ActiveSession>()
    private var probed: Boolean = false
    private var supportedCached: Boolean = false
    private var unavailableReasonCached: String? = null
    private var languagesCached: List<String> = emptyList()
    private var disposed: Boolean = false

    private val executableExists: Boolean = try {
        executableChecker(powershellExecutable)
    } catch (_: Throwable) {
        false
    }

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
                disposed -> false to "Windows Speech2Text driver has been disposed."
                !supportedCached -> false to (unavailableReasonCached ?: "Windows SpeechRecognitionEngine is unavailable.")
                else -> true to null
            }
        }
        if (!canRun) {
            emitOnLogic(listener) {
                Speech2TextEventSupport.emitErrorAndEnd(
                    listener = listener,
                    errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                    errorMessage = reason ?: "Windows speech recognition service unavailable."
                )
            }
            return
        }

        val grammarArgs = config.grammars.joinToString("\n") { "${it.weight}\t${it.src}" }
        val script = buildRecognitionScript(
            lang = config.lang.trim(),
            continuous = config.continuous,
            interimResults = config.interimResults,
            maxAlternatives = config.maxAlternatives,
            grammarsPayloadB64 = encodeB64(grammarArgs)
        )
        try {
            val encodedCmd = Base64.getEncoder().encodeToString(script.toByteArray(StandardCharsets.UTF_16LE))
            val proc = processStarter(
                listOf(
                    powershellExecutable,
                    "-NoProfile",
                    "-NonInteractive",
                    "-WindowStyle",
                    "Hidden",
                    "-EncodedCommand",
                    encodedCmd
                )
            )
            val writer = BufferedWriter(OutputStreamWriter(proc.outputStream, StandardCharsets.UTF_8))
            val reader = BufferedReader(InputStreamReader(proc.inputStream, StandardCharsets.UTF_8))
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
                readSessionLoop(session, reader)
            }, "GenericUI-JvmWinS2T-$sessionId")
            thread.isDaemon = true
            thread.start()
        } catch (t: Throwable) {
            emitOnLogic(listener) {
                Speech2TextEventSupport.emitErrorAndEnd(
                    listener = listener,
                    errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                    errorMessage = t.message ?: "Failed to launch Windows SpeechRecognitionEngine host."
                )
            }
        }
    }

    override fun stop(sessionId: String) {
        val session = synchronized(lock) { activeSessions[sessionId] } ?: return
        sendLine(session, "STOP")
    }

    override fun abort(sessionId: String) {
        val session = synchronized(lock) {
            activeSessions[sessionId]?.also { it.abortedByCaller = true }
        } ?: return
        sendLine(session, "ABORT")
    }

    override fun dispose() {
        val sessions = synchronized(lock) {
            if (disposed) return
            disposed = true
            activeSessions.values.toList()
        }
        for (s in sessions) {
            s.abortedByCaller = true
            sendLine(s, "ABORT")
            try {
                if (s.process.isAlive) {
                    s.process.waitFor(300L, TimeUnit.MILLISECONDS)
                    if (s.process.isAlive) s.process.destroyForcibly()
                }
            } catch (_: Throwable) {
            }
        }
    }

    private fun readSessionLoop(session: ActiveSession, reader: BufferedReader) {
        try {
            while (true) {
                val line = reader.readLine() ?: break
                if (!line.startsWith("S2T:")) continue
                val parts = line.split('|')
                when (parts[0]) {
                    "S2T:START" -> emitEvent(session, SpeechRecognitionEvent(SpeechRecognitionEventKind.START))
                    "S2T:AUDIOSTART" -> emitEvent(session, SpeechRecognitionEvent(SpeechRecognitionEventKind.AUDIO_START))
                    "S2T:SOUNDSTART" -> emitEvent(session, SpeechRecognitionEvent(SpeechRecognitionEventKind.SOUND_START))
                    "S2T:SPEECHSTART" -> emitEvent(session, SpeechRecognitionEvent(SpeechRecognitionEventKind.SPEECH_START))
                    "S2T:SPEECHEND" -> emitEvent(session, SpeechRecognitionEvent(SpeechRecognitionEventKind.SPEECH_END))
                    "S2T:SOUNDEND" -> emitEvent(session, SpeechRecognitionEvent(SpeechRecognitionEventKind.SOUND_END))
                    "S2T:AUDIOEND" -> emitEvent(session, SpeechRecognitionEvent(SpeechRecognitionEventKind.AUDIO_END))
                    "S2T:NOMATCH" -> emitEvent(session, SpeechRecognitionEvent(SpeechRecognitionEventKind.NOMATCH))
                    "S2T:HYPOTHESIS" -> if (session.config.interimResults && parts.size >= 3) {
                        val text = decodeB64(parts[1])
                        val conf = (parts[2].toFloatOrNull() ?: 0f).coerceIn(0f, 1f)
                        val interimItem = SpeechRecognitionResultItem(
                            isFinal = false,
                            alternatives = listOf(SpeechRecognitionAlternative(text, conf))
                        )
                        val snapshot = synchronized(lock) {
                            session.accumulatedResults + interimItem
                        }
                        emitEvent(
                            session,
                            SpeechRecognitionEvent(
                                kind = SpeechRecognitionEventKind.RESULT,
                                resultIndex = (snapshot.size - 1).coerceAtLeast(0),
                                results = snapshot
                            )
                        )
                    }
                    "S2T:RESULT" -> if (parts.size >= 2) {
                        val alts = parseAlternatives(parts[1], session.config.maxAlternatives)
                        if (alts.isNotEmpty()) {
                            val finalItem = SpeechRecognitionResultItem(isFinal = true, alternatives = alts)
                            val (idx, snapshot) = synchronized(lock) {
                                val rIdx = session.accumulatedResults.size
                                session.accumulatedResults.add(finalItem)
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
                        }
                    }
                    "S2T:ERROR" -> {
                        val code = SpeechRecognitionErrorCode.fromW3cName(parts.getOrNull(1))
                            ?: SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED
                        val msg = parts.getOrNull(2)?.let(::decodeB64).orEmpty()
                        emitEvent(
                            session,
                            SpeechRecognitionEvent(
                                kind = SpeechRecognitionEventKind.ERROR,
                                errorCode = code,
                                errorMessage = msg
                            )
                        )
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
                        errorCode = if (session.abortedByCaller) {
                            SpeechRecognitionErrorCode.ABORTED
                        } else {
                            SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED
                        },
                        errorMessage = t.message ?: "Windows speech recognition bridge terminated unexpectedly."
                    )
                )
            }
        } finally {
            finishSession(session)
            try {
                session.writer.close()
            } catch (_: Throwable) {
            }
            try {
                if (session.process.isAlive) session.process.destroyForcibly()
            } catch (_: Throwable) {
            }
        }
    }

    private fun finishSession(session: ActiveSession) {
        val shouldEmitEnd = synchronized(lock) {
            activeSessions.remove(session.sessionId)
            if (session.ended) {
                false
            } else {
                session.ended = true
                true
            }
        }
        if (shouldEmitEnd) {
            emitEvent(session, SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
        }
    }

    private fun parseAlternatives(rawB64List: String, maxAlternatives: Int): List<SpeechRecognitionAlternative> {
        if (rawB64List.isBlank()) return emptyList()
        return rawB64List.split(';').take(maxAlternatives).mapNotNull { entry ->
            val sep = entry.indexOf(':')
            if (sep <= 0) return@mapNotNull null
            val conf = (entry.substring(0, sep).toFloatOrNull() ?: 0f).coerceIn(0f, 1f)
            val text = decodeB64(entry.substring(sep + 1))
            if (text.isEmpty()) null else SpeechRecognitionAlternative(text, conf)
        }
    }

    private fun emitEvent(session: ActiveSession, event: SpeechRecognitionEvent) {
        emitOnLogic(session.listener) {
            session.listener.onSpeechRecognitionEvent(event)
        }
    }

    private fun emitOnLogic(listener: Speech2TextListener, block: () -> Unit) {
        @Suppress("UNUSED_VARIABLE")
        val unused = listener
        GenericUiThreading.runOnLogic(block)
    }

    private fun sendLine(session: ActiveSession, cmd: String) {
        try {
            session.writer.write(cmd)
            session.writer.newLine()
            session.writer.flush()
        } catch (_: Throwable) {
        }
    }

    private fun ensureProbed() {
        synchronized(lock) {
            if (probed) return
        }
        if (!executableExists) {
            synchronized(lock) {
                probed = true
                supportedCached = false
                languagesCached = emptyList()
                unavailableReasonCached = "Windows PowerShell executable ($powershellExecutable) not found."
            }
            return
        }
        val langs = ArrayList<String>()
        var ok = false
        var errMsg: String? = null
        try {
            val encodedCmd = Base64.getEncoder().encodeToString(PROBE_SCRIPT.toByteArray(StandardCharsets.UTF_16LE))
            val proc = processStarter(
                listOf(
                    powershellExecutable,
                    "-NoProfile",
                    "-NonInteractive",
                    "-WindowStyle",
                    "Hidden",
                    "-EncodedCommand",
                    encodedCmd
                )
            )
            val finished = proc.waitFor(8_000L, TimeUnit.MILLISECONDS)
            if (!finished) {
                proc.destroyForcibly()
                errMsg = "Timed out probing Windows System.Speech.Recognition.SpeechRecognitionEngine."
            } else {
                BufferedReader(InputStreamReader(proc.inputStream, StandardCharsets.UTF_8)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.startsWith("S2T:LANG|")) {
                            val tag = decodeB64(line.removePrefix("S2T:LANG|")).trim()
                            if (tag.isNotEmpty() && tag !in langs) langs.add(tag)
                        } else if (line.startsWith("S2T:PROBE_OK")) {
                            ok = langs.isNotEmpty()
                        } else if (line.startsWith("S2T:PROBE_ERR|")) {
                            errMsg = decodeB64(line.removePrefix("S2T:PROBE_ERR|")).ifBlank { null }
                        }
                    }
                }
                if (ok && langs.isEmpty()) {
                    ok = false
                    errMsg = "No Windows SAPI5 speech recognition languages installed."
                }
                if (!ok && errMsg == null) {
                    errMsg = "No System.Speech.Recognition.SpeechRecognitionEngine recognizers installed on this host."
                }
            }
        } catch (t: Throwable) {
            ok = false
            errMsg = t.message ?: "Failed to probe System.Speech.Recognition."
        }
        synchronized(lock) {
            probed = true
            supportedCached = ok
            languagesCached = langs
            unavailableReasonCached = if (ok) null else errMsg
        }
    }

    private fun encodeB64(value: String): String =
        Base64.getEncoder().encodeToString(value.toByteArray(StandardCharsets.UTF_8))

    private fun decodeB64(b64: String): String {
        if (b64.isEmpty()) return ""
        return try {
            String(Base64.getDecoder().decode(b64), StandardCharsets.UTF_8)
        } catch (_: Throwable) {
            ""
        }
    }

    companion object {
        private fun resolvePowershellPath(): String {
            val sysRoot = System.getenv("SystemRoot") ?: System.getenv("WINDIR") ?: "C:\\Windows"
            val candidate = File("$sysRoot\\System32\\WindowsPowerShell\\v1.0\\powershell.exe")
            return if (candidate.isFile) candidate.absolutePath else "powershell.exe"
        }

        private const val PROBE_SCRIPT: String =
            "try {\n" +
                "  Add-Type -AssemblyName System.Speech -ErrorAction Stop\n" +
                "  \$recs = [System.Speech.Recognition.SpeechRecognitionEngine]::InstalledRecognizers()\n" +
                "  foreach (\$r in \$recs) {\n" +
                "    \$name = if (\$r.Culture -ne \$null) { \$r.Culture.Name } else { '' }\n" +
                "    if (\$name) {\n" +
                "      \$b64 = [Convert]::ToBase64String([System.Text.Encoding]::UTF8.GetBytes(\$name))\n" +
                "      Write-Output ('S2T:LANG|' + \$b64)\n" +
                "    }\n" +
                "  }\n" +
                "  Write-Output 'S2T:PROBE_OK'\n" +
                "} catch {\n" +
                "  \$b64 = [Convert]::ToBase64String([System.Text.Encoding]::UTF8.GetBytes(\$_.Exception.Message))\n" +
                "  Write-Output ('S2T:PROBE_ERR|' + \$b64)\n" +
                "}\n"

        private fun buildRecognitionScript(
            lang: String,
            continuous: Boolean,
            interimResults: Boolean,
            maxAlternatives: Int,
            grammarsPayloadB64: String
        ): String {
            val langB64 = Base64.getEncoder().encodeToString(lang.toByteArray(StandardCharsets.UTF_8))
            return """
                [Console]::InputEncoding = [System.Text.Encoding]::UTF8
                [Console]::OutputEncoding = [System.Text.Encoding]::UTF8
                function B64([string]${'$'}s) { return [Convert]::ToBase64String([System.Text.Encoding]::UTF8.GetBytes(${'$'}s)) }
                function UnB64([string]${'$'}b) { if ([string]::IsNullOrEmpty(${'$'}b)) { return '' }; return [System.Text.Encoding]::UTF8.GetString([Convert]::FromBase64String(${'$'}b)) }
                function Emit([string]${'$'}line) { [Console]::Out.WriteLine(${'$'}line); [Console]::Out.Flush() }
                try {
                  Add-Type -AssemblyName System.Speech -ErrorAction Stop
                  ${'$'}reqLang = (UnB64 '$langB64').Replace('_', '-').Trim()
                  ${'$'}recs = [System.Speech.Recognition.SpeechRecognitionEngine]::InstalledRecognizers()
                  if (${'$'}recs -eq ${'$'}null -or ${'$'}recs.Count -eq 0) {
                    Emit ('S2T:ERROR|service-not-allowed|' + (B64 'No Windows SpeechRecognitionEngine recognizers are installed.'))
                    Emit 'S2T:END'
                    exit 0
                  }
                  ${'$'}chosen = ${'$'}null
                  if (${'$'}reqLang) {
                    foreach (${'$'}r in ${'$'}recs) {
                      if (${'$'}r.Culture -ne ${'$'}null -and ${'$'}r.Culture.Name.Equals(${'$'}reqLang, [StringComparison]::OrdinalIgnoreCase)) { ${'$'}chosen = ${'$'}r; break }
                    }
                    if (${'$'}chosen -eq ${'$'}null) {
                      ${'$'}prim = ${'$'}reqLang.Split('-')[0]
                      foreach (${'$'}r in ${'$'}recs) {
                        if (${'$'}r.Culture -ne ${'$'}null -and ${'$'}r.Culture.TwoLetterISOLanguageName.Equals(${'$'}prim, [StringComparison]::OrdinalIgnoreCase)) { ${'$'}chosen = ${'$'}r; break }
                      }
                    }
                    if (${'$'}chosen -eq ${'$'}null) {
                      Emit ('S2T:ERROR|language-not-supported|' + (B64 ('Speech recognition language not supported: ' + ${'$'}reqLang)))
                      Emit 'S2T:END'
                      exit 0
                    }
                  } else {
                    ${'$'}chosen = ${'$'}recs[0]
                  }
                  ${'$'}engine = New-Object System.Speech.Recognition.SpeechRecognitionEngine(${'$'}chosen.Culture)
                  try {
                    ${'$'}engine.SetInputToDefaultAudioDevice()
                  } catch {
                    Emit ('S2T:ERROR|audio-capture|' + (B64 ('Audio capture device unavailable: ' + ${'$'}_.Exception.Message)))
                    Emit 'S2T:END'
                    ${'$'}engine.Dispose()
                    exit 0
                  }
                  ${'$'}rawGrammars = UnB64 '$grammarsPayloadB64'
                  ${'$'}phraseList = New-Object System.Collections.Generic.List[string]
                  foreach (${'$'}gline in ${'$'}rawGrammars.Split("`n")) {
                    if ([string]::IsNullOrWhiteSpace(${'$'}gline)) { continue }
                    ${'$'}tab = ${'$'}gline.IndexOf("`t")
                    ${'$'}src = if (${'$'}tab -ge 0) { ${'$'}gline.Substring(${'$'}tab + 1).Trim() } else { ${'$'}gline.Trim() }
                    if (${'$'}src) { ${'$'}phraseList.Add(${'$'}src) }
                  }
                  if (${'$'}phraseList.Count -gt 0) {
                    ${'$'}choices = New-Object System.Speech.Recognition.Choices([string[]]${'$'}phraseList.ToArray())
                    ${'$'}gb = New-Object System.Speech.Recognition.GrammarBuilder(${'$'}choices)
                    ${'$'}gb.Culture = ${'$'}chosen.Culture
                    ${'$'}engine.LoadGrammar((New-Object System.Speech.Recognition.Grammar(${'$'}gb)))
                  } else {
                    ${'$'}engine.LoadGrammar((New-Object System.Speech.Recognition.DictationGrammar()))
                  }
                  ${'$'}doneFlag = ${'$'}false
                  ${'$'}hadResult = ${'$'}false
                  ${'$'}aborted = ${'$'}false
                  Register-ObjectEvent -InputObject ${'$'}engine -EventName SpeechDetected -Action {
                    Emit 'S2T:SOUNDSTART'
                    Emit 'S2T:SPEECHSTART'
                  } | Out-Null
                  if (${if (interimResults) "\$true" else "\$false"}) {
                    Register-ObjectEvent -InputObject ${'$'}engine -EventName SpeechHypothesized -Action {
                      if (${'$'}EventArgs.Result -ne ${'$'}null -and ${'$'}EventArgs.Result.Text) {
                        ${'$'}c = [Math]::Max(0.0, [Math]::Min(1.0, [double]${'$'}EventArgs.Result.Confidence))
                        Emit ('S2T:HYPOTHESIS|' + (B64 ${'$'}EventArgs.Result.Text) + '|' + ${'$'}c.ToString([System.Globalization.CultureInfo]::InvariantCulture))
                      }
                    } | Out-Null
                  }
                  Register-ObjectEvent -InputObject ${'$'}engine -EventName SpeechRecognized -Action {
                    ${'$'}script:hadResult = ${'$'}true
                    ${'$'}items = New-Object System.Collections.Generic.List[string]
                    if (${'$'}EventArgs.Result -ne ${'$'}null) {
                      ${'$'}alts = ${'$'}EventArgs.Result.Alternates
                      ${'$'}limit = [Math]::Min($maxAlternatives, ${'$'}alts.Count)
                      for (${'$'}i = 0; ${'$'}i -lt ${'$'}limit; ${'$'}i++) {
                        ${'$'}a = ${'$'}alts[${'$'}i]
                        ${'$'}c = [Math]::Max(0.0, [Math]::Min(1.0, [double]${'$'}a.Confidence))
                        ${'$'}items.Add(${'$'}c.ToString([System.Globalization.CultureInfo]::InvariantCulture) + ':' + (B64 ${'$'}a.Text))
                      }
                      if (${'$'}items.Count -eq 0 -and ${'$'}EventArgs.Result.Text) {
                        ${'$'}c = [Math]::Max(0.0, [Math]::Min(1.0, [double]${'$'}EventArgs.Result.Confidence))
                        ${'$'}items.Add(${'$'}c.ToString([System.Globalization.CultureInfo]::InvariantCulture) + ':' + (B64 ${'$'}EventArgs.Result.Text))
                      }
                    }
                    Emit ('S2T:RESULT|' + [string]::Join(';', ${'$'}items.ToArray()))
                  } | Out-Null
                  Register-ObjectEvent -InputObject ${'$'}engine -EventName SpeechRecognitionRejected -Action {
                    Emit 'S2T:NOMATCH'
                  } | Out-Null
                  Register-ObjectEvent -InputObject ${'$'}engine -EventName RecognizeCompleted -Action {
                    if (${'$'}EventArgs.Error -ne ${'$'}null) {
                      Emit ('S2T:ERROR|audio-capture|' + (B64 ${'$'}EventArgs.Error.Message))
                    } elseif (${'$'}EventArgs.Cancelled -and ${'$'}script:aborted) {
                      Emit ('S2T:ERROR|aborted|' + (B64 'Speech recognition aborted.'))
                    } elseif (-not ${'$'}script:hadResult -and -not ${'$'}EventArgs.Cancelled) {
                      Emit ('S2T:ERROR|no-speech|' + (B64 'No speech was detected.'))
                    }
                    Emit 'S2T:SPEECHEND'
                    Emit 'S2T:SOUNDEND'
                    Emit 'S2T:AUDIOEND'
                    ${'$'}script:doneFlag = ${'$'}true
                  } | Out-Null
                  Emit 'S2T:START'
                  Emit 'S2T:AUDIOSTART'
                  ${'$'}mode = if (${if (continuous) "\$true" else "\$false"}) { [System.Speech.Recognition.RecognizeMode]::Multiple } else { [System.Speech.Recognition.RecognizeMode]::Single }
                  ${'$'}engine.RecognizeAsync(${'$'}mode)
                  while (-not ${'$'}doneFlag) {
                    if ([Console]::In.Peek() -ge 0) {
                      ${'$'}cmd = [Console]::In.ReadLine()
                      if (${'$'}cmd -eq 'STOP') { ${'$'}engine.RecognizeAsyncStop() }
                      elseif (${'$'}cmd -eq 'ABORT') { ${'$'}aborted = ${'$'}true; ${'$'}engine.RecognizeAsyncCancel() }
                    }
                    Start-Sleep -Milliseconds 30
                  }
                  Emit 'S2T:END'
                  ${'$'}engine.Dispose()
                } catch {
                  Emit ('S2T:ERROR|service-not-allowed|' + (B64 ${'$'}_.Exception.Message))
                  Emit 'S2T:END'
                }
            """.trimIndent()
        }
    }
}
