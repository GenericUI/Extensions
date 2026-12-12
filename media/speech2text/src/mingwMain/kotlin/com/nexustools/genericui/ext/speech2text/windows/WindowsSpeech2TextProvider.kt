@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.speech2text.windows

import com.nexustools.genericui.ext.speech2text.Speech2TextEventSupport
import com.nexustools.genericui.ext.speech2text.Speech2TextListener
import com.nexustools.genericui.ext.speech2text.Speech2TextProvider
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionAlternative
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionConfig
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionErrorCode
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEvent
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEventKind
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionResultItem
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.convert
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toKString
import platform.posix.getenv
import platform.windows.CloseHandle
import platform.windows.CreateThread

/**
 * Windows native (`mingwMain`) [Speech2TextProvider] probing and driving Windows SAPI5
 * `System.Speech.Recognition.SpeechRecognitionEngine` via PowerShell piped processes.
 */
internal class WindowsSpeech2TextProvider(
    private val powershellExecutable: String = resolvePowershellPath()
) : Speech2TextProvider {

    private data class ActiveSession(
        val owner: WindowsSpeech2TextProvider,
        val sessionId: String,
        val config: SpeechRecognitionConfig,
        val listener: Speech2TextListener,
        val process: WindowsPipedProcess,
        val accumulatedResults: MutableList<SpeechRecognitionResultItem> = ArrayList(),
        var abortedByCaller: Boolean = false,
        var ended: Boolean = false
    )

    override val backendId: String = "windows-sapi5"

    private val lock = KNodePlatformLock()
    private val activeSessions = LinkedHashMap<String, ActiveSession>()
    private var probed: Boolean = false
    private var supportedCached: Boolean = false
    private var unavailableReasonCached: String? = null
    private var languagesCached: List<String> = emptyList()
    private var disposed: Boolean = false

    private val executableExists: Boolean =
        WindowsPipedProcess.fileExists(powershellExecutable) ||
            powershellExecutable.equals("powershell.exe", ignoreCase = true)

    override val isSupported: Boolean
        get() {
            ensureProbed()
            return lock.withLock { !disposed && supportedCached }
        }

    override val unavailableReason: String?
        get() {
            ensureProbed()
            return lock.withLock { unavailableReasonCached }
        }

    override fun supportedLanguages(): List<String> {
        ensureProbed()
        return lock.withLock { languagesCached }
    }

    override fun start(
        sessionId: String,
        config: SpeechRecognitionConfig,
        listener: Speech2TextListener
    ) {
        ensureProbed()
        val (canRun, reason) = lock.withLock {
            when {
                disposed -> false to "Windows Speech2TextProvider has been disposed."
                !supportedCached -> false to (unavailableReasonCached ?: "Windows SpeechRecognitionEngine is unavailable.")
                else -> true to null
            }
        }
        if (!canRun) {
            GenericUiThreading.runOnLogic {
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
            grammarsPayloadB64 = encodeBase64(grammarArgs.encodeToByteArray())
        )
        val encodedCmd = encodePowershellUtf16LeBase64(script)
        val proc = WindowsPipedProcess.spawn(
            powershellExecutable,
            listOf("-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-EncodedCommand", encodedCmd)
        )
        if (proc == null) {
            GenericUiThreading.runOnLogic {
                Speech2TextEventSupport.emitErrorAndEnd(
                    listener = listener,
                    errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                    errorMessage = "Failed to spawn Windows PowerShell SpeechRecognitionEngine process."
                )
            }
            return
        }

        val session = ActiveSession(
            owner = this,
            sessionId = sessionId,
            config = config,
            listener = listener,
            process = proc
        )
        lock.withLock {
            activeSessions[sessionId] = session
        }

        val ref = StableRef.create(session)
        val threadProc = staticCFunction { param: COpaquePointer? ->
            val stable = param?.asStableRef<ActiveSession>()
            val s = stable?.get()
            try {
                s?.owner?.runSessionReaderLoop(s)
            } finally {
                stable?.dispose()
            }
            0u
        }
        val hThread = CreateThread(null, 0.convert(), threadProc, ref.asCPointer(), 0u, null)
        if (hThread == null) {
            ref.dispose()
            lock.withLock { activeSessions.remove(sessionId) }
            proc.destroyForcibly()
            GenericUiThreading.runOnLogic {
                Speech2TextEventSupport.emitErrorAndEnd(
                    listener = listener,
                    errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                    errorMessage = "Failed to create Windows SAPI5 reader thread."
                )
            }
        } else {
            CloseHandle(hThread)
        }
    }

    override fun stop(sessionId: String) {
        val session = lock.withLock { activeSessions[sessionId] } ?: return
        session.process.writeLine("STOP")
    }

    override fun abort(sessionId: String) {
        val session = lock.withLock {
            activeSessions[sessionId]?.also { it.abortedByCaller = true }
        } ?: return
        session.process.writeLine("ABORT")
    }

    override fun dispose() {
        val sessions = lock.withLock {
            if (disposed) return@withLock emptyList()
            disposed = true
            activeSessions.values.toList()
        }
        for (s in sessions) {
            s.abortedByCaller = true
            s.process.writeLine("ABORT")
            s.process.destroyForcibly()
        }
    }

    private fun runSessionReaderLoop(session: ActiveSession) {
        try {
            while (true) {
                val line = session.process.readLine() ?: break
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
                        val text = decodeBase64Utf8(parts[1])
                        val conf = (parts[2].toFloatOrNull() ?: 0f).coerceIn(0f, 1f)
                        val interimItem = SpeechRecognitionResultItem(
                            isFinal = false,
                            alternatives = listOf(SpeechRecognitionAlternative(text, conf))
                        )
                        val snapshot = lock.withLock { session.accumulatedResults + interimItem }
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
                            val (idx, snapshot) = lock.withLock {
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
                        val msg = parts.getOrNull(2)?.let(::decodeBase64Utf8).orEmpty()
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
            session.process.destroyForcibly()
        }
    }

    private fun finishSession(session: ActiveSession) {
        val shouldEmitEnd = lock.withLock {
            activeSessions.remove(session.sessionId)
            if (session.ended) false else {
                session.ended = true
                true
            }
        }
        if (shouldEmitEnd) {
            emitEvent(session, SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
        }
    }

    private fun emitEvent(session: ActiveSession, event: SpeechRecognitionEvent) {
        GenericUiThreading.runOnLogic {
            session.listener.onSpeechRecognitionEvent(event)
        }
    }

    private fun parseAlternatives(rawList: String, maxAlternatives: Int): List<SpeechRecognitionAlternative> {
        if (rawList.isBlank()) return emptyList()
        return rawList.split(';').take(maxAlternatives).mapNotNull { entry ->
            val sep = entry.indexOf(':')
            if (sep <= 0) return@mapNotNull null
            val conf = (entry.substring(0, sep).toFloatOrNull() ?: 0f).coerceIn(0f, 1f)
            val text = decodeBase64Utf8(entry.substring(sep + 1))
            if (text.isEmpty()) null else SpeechRecognitionAlternative(text, conf)
        }
    }

    private fun ensureProbed() {
        val alreadyProbed = lock.withLock { probed }
        if (alreadyProbed) return
        if (!executableExists) {
            lock.withLock {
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
        val encodedCmd = encodePowershellUtf16LeBase64(PROBE_SCRIPT)
        val proc = WindowsPipedProcess.spawn(
            powershellExecutable,
            listOf("-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-EncodedCommand", encodedCmd)
        )
        if (proc == null) {
            errMsg = "Failed to spawn PowerShell to probe System.Speech.Recognition."
        } else {
            try {
                while (true) {
                    val line = proc.readLine() ?: break
                    if (line.startsWith("S2T:LANG|")) {
                        val tag = decodeBase64Utf8(line.removePrefix("S2T:LANG|")).trim()
                        if (tag.isNotEmpty() && tag !in langs) langs.add(tag)
                    } else if (line.startsWith("S2T:PROBE_OK")) {
                        ok = langs.isNotEmpty()
                    } else if (line.startsWith("S2T:PROBE_ERR|")) {
                        errMsg = decodeBase64Utf8(line.removePrefix("S2T:PROBE_ERR|")).ifBlank { null }
                    }
                }
                proc.waitForExit(2_000u)
                if (ok && langs.isEmpty()) {
                    ok = false
                    errMsg = "No Windows SAPI5 speech recognition languages installed."
                }
                if (!ok && errMsg == null) {
                    errMsg = "No System.Speech.Recognition.SpeechRecognitionEngine recognizers installed on this host."
                }
            } finally {
                proc.destroyForcibly()
            }
        }

        lock.withLock {
            probed = true
            supportedCached = ok
            languagesCached = langs
            unavailableReasonCached = if (ok) null else errMsg
        }
    }

    companion object {
        private const val B64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

        private fun resolvePowershellPath(): String {
            val sysRoot = getenv("SystemRoot")?.toKString()
                ?: getenv("WINDIR")?.toKString()
                ?: "C:\\Windows"
            val candidate = "$sysRoot\\System32\\WindowsPowerShell\\v1.0\\powershell.exe"
            return if (WindowsPipedProcess.fileExists(candidate)) candidate else "powershell.exe"
        }

        private fun encodePowershellUtf16LeBase64(script: String): String {
            val utf16 = ByteArray(script.length * 2)
            for (i in script.indices) {
                val code = script[i].code
                utf16[i * 2] = (code and 0xFF).toByte()
                utf16[i * 2 + 1] = ((code ushr 8) and 0xFF).toByte()
            }
            return encodeBase64(utf16)
        }

        private fun encodeBase64(bytes: ByteArray): String {
            if (bytes.isEmpty()) return ""
            val sb = StringBuilder(((bytes.size + 2) / 3) * 4)
            var i = 0
            while (i < bytes.size) {
                val b0 = bytes[i].toInt() and 0xFF
                val has1 = i + 1 < bytes.size
                val has2 = i + 2 < bytes.size
                val b1 = if (has1) bytes[i + 1].toInt() and 0xFF else 0
                val b2 = if (has2) bytes[i + 2].toInt() and 0xFF else 0
                val triple = (b0 shl 16) or (b1 shl 8) or b2
                sb.append(B64_ALPHABET[(triple ushr 18) and 0x3F])
                sb.append(B64_ALPHABET[(triple ushr 12) and 0x3F])
                sb.append(if (has1) B64_ALPHABET[(triple ushr 6) and 0x3F] else '=')
                sb.append(if (has2) B64_ALPHABET[triple and 0x3F] else '=')
                i += 3
            }
            return sb.toString()
        }

        private fun decodeBase64Utf8(b64: String): String {
            if (b64.isEmpty()) return ""
            val clean = b64.filter { it != '\r' && it != '\n' && it != ' ' }
            val out = ArrayList<Byte>((clean.length * 3) / 4)
            var buf = 0
            var bits = 0
            for (ch in clean) {
                if (ch == '=') break
                val v = B64_ALPHABET.indexOf(ch)
                if (v < 0) continue
                buf = (buf shl 6) or v
                bits += 6
                if (bits >= 8) {
                    bits -= 8
                    out.add(((buf ushr bits) and 0xFF).toByte())
                }
            }
            return out.toByteArray().decodeToString()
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
            val langB64 = encodeBase64(lang.encodeToByteArray())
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
