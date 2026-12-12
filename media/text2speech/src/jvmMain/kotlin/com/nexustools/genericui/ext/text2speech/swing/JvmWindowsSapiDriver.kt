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
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.pow

/**
 * JVM Windows host driver running a persistent hidden `powershell.exe` process backed by
 * `.NET System.Speech.Synthesis.SpeechSynthesizer` over a UTF-8 Base64 stdin/stdout protocol.
 */
internal class JvmWindowsSapiDriver(
    private val powershellExecutable: String = resolvePowershellPath(),
    private val processStarter: (List<String>) -> Process = { cmd ->
        ProcessBuilder(cmd).redirectErrorStream(true).start()
    }
) : SwingHostTtsDriver {

    override val backendId: String = "swing-windows-sapi"

    private val lock = Any()
    private val activeListeners = linkedMapOf<String, (Text2SpeechEvent) -> Unit>()
    private val voices = mutableListOf<SpeechVoice>()
    private var defaultVoiceSnapshot: SpeechVoice? = null
    private var defaultSettingsSnapshot: SpeechDefaultSettings = SpeechDefaultSettings()

    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private var readerThread: Thread? = null
    private var readyLatch: CountDownLatch? = null
    private var started: Boolean = false
    private var readySuccess: Boolean = false
    private var failureReason: String? = null
    private var disposed: Boolean = false

    private val executableExists: Boolean = try {
        val f = File(powershellExecutable)
        f.isFile || powershellExecutable.equals("powershell.exe", ignoreCase = true)
    } catch (_: Throwable) {
        false
    }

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
                supportsPauseResume = supported,
                supportsQueueFlush = supported,
                obeysSystemDefaults = true,
                unavailableReason = if (supported) null else (failureReason ?: "PowerShell / System.Speech unavailable.")
            )
        }

    override fun probeSupport(): Boolean {
        if (disposed) return false
        if (!executableExists) return false
        synchronized(lock) {
            if (started && readyLatch?.count == 0L) {
                return readySuccess
            }
        }
        return true
    }

    override fun listVoices(): List<SpeechVoice> {
        ensureBridgeReady()
        return synchronized(lock) { voices.toList() }
    }

    override fun defaultVoice(): SpeechVoice? {
        ensureBridgeReady()
        return synchronized(lock) { defaultVoiceSnapshot ?: voices.firstOrNull { it.isDefault } ?: voices.firstOrNull() }
    }

    override fun defaultSettings(): SpeechDefaultSettings {
        ensureBridgeReady()
        return synchronized(lock) { defaultSettingsSnapshot }
    }

    override fun speak(
        utteranceId: String,
        text: String,
        options: SpeechOptions,
        onEvent: (Text2SpeechEvent) -> Unit
    ) {
        ensureBridgeReady()
        synchronized(lock) {
            if (options.queueMode == SpeechQueueMode.FLUSH) {
                activeListeners.clear()
            }
            activeListeners[utteranceId] = onEvent
        }
        val command = buildSpeakCommand(utteranceId, text, options)
        sendCommand(command)
    }

    internal fun buildSpeakCommand(utteranceId: String, text: String, options: SpeechOptions): String {
        val queueStr = if (options.queueMode == SpeechQueueMode.FLUSH) "FLUSH" else "QUEUE"
        val voiceB64 = options.voiceId?.trim()?.takeIf { it.isNotEmpty() }?.let(::encodeB64).orEmpty()
        val langB64 = options.languageTag?.trim()?.takeIf { it.isNotEmpty() }?.let(::encodeB64).orEmpty()
        val rateStr = options.rate?.toString().orEmpty()
        val pitchStr = options.pitch?.toString().orEmpty()
        val volStr = options.volume?.toString().orEmpty()
        val textB64 = encodeB64(text)
        return "SPEAK|$utteranceId|$queueStr|$voiceB64|$langB64|$rateStr|$pitchStr|$volStr|$textB64"
    }

    override fun cancelUtterance(utteranceId: String) {
        if (!isRunning()) return
        sendCommand("CANCEL|$utteranceId")
    }

    override fun pause() {
        ensureBridgeReady()
        sendCommand("PAUSE")
    }

    override fun resume() {
        ensureBridgeReady()
        sendCommand("RESUME")
    }

    override fun stop() {
        if (!isRunning()) return
        sendCommand("STOP")
    }

    override fun dispose() {
        val proc: Process?
        val out: BufferedWriter?
        synchronized(lock) {
            if (disposed) return
            disposed = true
            proc = process
            out = writer
            process = null
            writer = null
            activeListeners.clear()
        }
        try {
            out?.write("QUIT\n")
            out?.flush()
            out?.close()
        } catch (_: Throwable) {
        }
        try {
            if (proc != null && proc.isAlive) {
                proc.waitFor(500L, TimeUnit.MILLISECONDS)
                if (proc.isAlive) {
                    proc.destroyForcibly()
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun isRunning(): Boolean = synchronized(lock) {
        !disposed && started && readySuccess && process?.isAlive == true
    }

    private fun ensureBridgeReady() {
        val latch: CountDownLatch
        synchronized(lock) {
            if (disposed) {
                throw Text2SpeechException("JvmWindowsSapiDriver has been disposed.", Text2SpeechErrorCode.DISPOSED)
            }
            if (!started) {
                started = true
                readyLatch = CountDownLatch(1)
                startPersistentPowerShell()
            }
            latch = readyLatch!!
        }
        if (!latch.await(15_000L, TimeUnit.MILLISECONDS)) {
            throw Text2SpeechException(
                message = "Timed out initializing Windows System.Speech host bridge.",
                errorCode = Text2SpeechErrorCode.NOT_INITIALIZED
            )
        }
        synchronized(lock) {
            if (!readySuccess) {
                throw Text2SpeechException(
                    message = failureReason ?: "Windows System.Speech host bridge failed to initialize.",
                    errorCode = Text2SpeechErrorCode.NOT_INITIALIZED
                )
            }
        }
    }

    private fun startPersistentPowerShell() {
        try {
            val encodedCmd = Base64.getEncoder().encodeToString(
                POWERSHELL_BRIDGE_SCRIPT.toByteArray(StandardCharsets.UTF_16LE)
            )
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
            val out = BufferedWriter(OutputStreamWriter(proc.outputStream, StandardCharsets.UTF_8))
            val reader = BufferedReader(InputStreamReader(proc.inputStream, StandardCharsets.UTF_8))
            process = proc
            writer = out

            val thread = Thread({
                readLoop(reader)
            }, "GenericUI-JvmWindowsSapiReader")
            thread.isDaemon = true
            readerThread = thread
            thread.start()
        } catch (t: Throwable) {
            readySuccess = false
            failureReason = t.message ?: "Failed to spawn PowerShell System.Speech host."
            readyLatch?.countDown()
        }
    }

    private fun readLoop(reader: BufferedReader) {
        val tempVoices = mutableListOf<SpeechVoice>()
        try {
            while (true) {
                val line = reader.readLine() ?: break
                if (!line.startsWith("TTS:")) continue
                val parts = line.split('|')
                when (parts[0]) {
                    "TTS:VOICE" -> parseVoiceLine(parts)?.let(tempVoices::add)
                    "TTS:READY" -> applyReadyLine(parts, tempVoices)
                    "TTS:INIT_ERROR" -> {
                        val msg = if (parts.size > 1) decodeB64(parts[1]) else "System.Speech init failed."
                        synchronized(lock) {
                            readySuccess = false
                            failureReason = msg
                            readyLatch?.countDown()
                        }
                    }
                    "TTS:EVENT" -> handleProtocolEvent(parts)
                }
            }
        } catch (t: Throwable) {
            synchronized(lock) {
                if (!readySuccess) {
                    failureReason = t.message ?: "PowerShell SAPI reader terminated unexpectedly."
                    readyLatch?.countDown()
                }
            }
        } finally {
            synchronized(lock) {
                if (readyLatch?.count != 0L) {
                    readySuccess = false
                    failureReason = failureReason ?: "PowerShell SAPI process exited before becoming ready."
                    readyLatch?.countDown()
                }
            }
        }
    }

    internal fun parseVoiceLine(parts: List<String>): SpeechVoice? {
        if (parts.size < 6) return null
        val id = decodeB64(parts[1])
        val name = decodeB64(parts[2])
        val lang = decodeB64(parts[3]).ifBlank { "und" }
        val gender = when (parts[4].trim().lowercase()) {
            "male" -> SpeechVoiceGender.MALE
            "female" -> SpeechVoiceGender.FEMALE
            "neutral" -> SpeechVoiceGender.NEUTRAL
            else -> SpeechVoiceGender.UNSPECIFIED
        }
        val isDef = parts[5] == "1"
        return SpeechVoice(
            id = id,
            name = name,
            languageTag = lang,
            gender = gender,
            quality = SpeechVoiceQuality.DEFAULT,
            isDefault = isDef,
            isNetworkRequired = false
        )
    }

    internal fun applyReadyLine(parts: List<String>, parsedVoices: List<SpeechVoice>) {
        val defId = if (parts.size > 1) decodeB64(parts[1]) else ""
        val defLang = if (parts.size > 3) decodeB64(parts[3]).ifBlank { null } else null
        val initRate = if (parts.size > 4) parts[4].toIntOrNull() ?: 0 else 0
        val initVol = if (parts.size > 5) parts[5].toIntOrNull() ?: 100 else 100
        synchronized(lock) {
            voices.clear()
            voices.addAll(parsedVoices)
            defaultVoiceSnapshot = voices.firstOrNull { it.isDefault }
                ?: voices.firstOrNull { it.id.equals(defId, ignoreCase = true) }
                ?: voices.firstOrNull()
            defaultSettingsSnapshot = SpeechDefaultSettings(
                defaultVoiceId = defaultVoiceSnapshot?.id ?: defId.ifBlank { null },
                defaultLanguageTag = defaultVoiceSnapshot?.languageTag ?: defLang,
                rate = 3.0.pow(initRate / 10.0).toFloat(),
                pitch = 1.0f,
                volume = (initVol / 100f).coerceIn(0f, 1f)
            )
            started = true
            readySuccess = true
            failureReason = null
            if (readyLatch == null) {
                readyLatch = CountDownLatch(0)
            } else {
                readyLatch?.countDown()
            }
        }
    }

    internal fun parseProtocolEvent(parts: List<String>): Text2SpeechEvent? {
        if (parts.size < 3) return null
        val kind = parts[1]
        val uid = parts[2]
        return when (kind) {
            "STARTED" -> Text2SpeechEvent(
                type = Text2SpeechEventType.STARTED,
                utteranceId = uid,
                status = SpeechStatus.SPEAKING
            )
            "PAUSED" -> Text2SpeechEvent(
                type = Text2SpeechEventType.PAUSED,
                utteranceId = uid,
                status = SpeechStatus.PAUSED
            )
            "RESUMED" -> Text2SpeechEvent(
                type = Text2SpeechEventType.RESUMED,
                utteranceId = uid,
                status = SpeechStatus.SPEAKING
            )
            "COMPLETED" -> Text2SpeechEvent(
                type = Text2SpeechEventType.COMPLETED,
                utteranceId = uid,
                status = SpeechStatus.IDLE
            )
            "CANCELLED" -> Text2SpeechEvent(
                type = Text2SpeechEventType.CANCELLED,
                utteranceId = uid,
                status = SpeechStatus.IDLE
            )
            "BOUNDARY" -> {
                val pos = parts.getOrNull(3)?.toIntOrNull()
                val len = parts.getOrNull(4)?.toIntOrNull()
                Text2SpeechEvent(
                    type = Text2SpeechEventType.BOUNDARY,
                    utteranceId = uid,
                    charIndex = pos,
                    charLength = len,
                    status = SpeechStatus.SPEAKING
                )
            }
            "ERROR" -> {
                val codeName = parts.getOrNull(3).orEmpty()
                val msg = parts.getOrNull(4)?.let(::decodeB64) ?: "Windows SpeechSynthesizer error."
                val code = if (codeName == "VOICE_NOT_FOUND") {
                    Text2SpeechErrorCode.VOICE_NOT_FOUND
                } else {
                    Text2SpeechErrorCode.ENGINE_FAILURE
                }
                Text2SpeechEvent(
                    type = Text2SpeechEventType.ERROR,
                    utteranceId = uid,
                    status = SpeechStatus.ERROR,
                    errorCode = code,
                    errorMessage = msg
                )
            }
            else -> null
        }
    }

    private fun handleProtocolEvent(parts: List<String>) {
        val event = parseProtocolEvent(parts) ?: return
        val uid = event.utteranceId ?: return
        val kind = parts[1]
        val listener = synchronized(lock) {
            when (kind) {
                "COMPLETED", "CANCELLED", "ERROR" -> activeListeners.remove(uid)
                else -> activeListeners[uid]
            }
        } ?: return
        listener(event)
    }

    private fun sendCommand(line: String) {
        synchronized(lock) {
            val out = writer ?: return
            try {
                out.write(line)
                out.newLine()
                out.flush()
            } catch (_: Throwable) {
            }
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

        private const val POWERSHELL_BRIDGE_SCRIPT: String =
            "Add-Type -AssemblyName System.Speech\n" +
                "Add-Type -ReferencedAssemblies System.Speech -TypeDefinition @'\n" +
                "using System;\n" +
                "using System.Collections.Generic;\n" +
                "using System.Globalization;\n" +
                "using System.Security;\n" +
                "using System.Speech.Synthesis;\n" +
                "using System.Text;\n" +
                "public static class GenericUiJvmTtsHost {\n" +
                "  private static readonly object OutLock = new object();\n" +
                "  private static readonly object MapLock = new object();\n" +
                "  private static string B64(string s) { return Convert.ToBase64String(Encoding.UTF8.GetBytes(s ?? \"\")); }\n" +
                "  private static string UnB64(string b) { return string.IsNullOrEmpty(b) ? \"\" : Encoding.UTF8.GetString(Convert.FromBase64String(b)); }\n" +
                "  private static void Emit(string line) { lock (OutLock) { Console.Out.WriteLine(line); Console.Out.Flush(); } }\n" +
                "  public static void Run() {\n" +
                "    Console.InputEncoding = Encoding.UTF8;\n" +
                "    Console.OutputEncoding = Encoding.UTF8;\n" +
                "    SpeechSynthesizer synth = null;\n" +
                "    try {\n" +
                "      synth = new SpeechSynthesizer();\n" +
                "      synth.SetOutputToDefaultAudioDevice();\n" +
                "      string initVoiceName = synth.Voice != null ? synth.Voice.Name : \"\";\n" +
                "      string initVoiceId = synth.Voice != null ? synth.Voice.Id : \"\";\n" +
                "      string initLang = (synth.Voice != null && synth.Voice.Culture != null) ? synth.Voice.Culture.Name : \"und\";\n" +
                "      int initRate = synth.Rate;\n" +
                "      int initVol = synth.Volume;\n" +
                "      var voices = new List<VoiceInfo>();\n" +
                "      foreach (var iv in synth.GetInstalledVoices()) {\n" +
                "        if (!iv.Enabled) continue;\n" +
                "        var vi = iv.VoiceInfo;\n" +
                "        voices.Add(vi);\n" +
                "        string isDef = (vi.Id == initVoiceId || vi.Name == initVoiceName) ? \"1\" : \"0\";\n" +
                "        string cult = vi.Culture != null ? vi.Culture.Name : \"und\";\n" +
                "        Emit(\"TTS:VOICE|\" + B64(vi.Id) + \"|\" + B64(vi.Name) + \"|\" + B64(cult) + \"|\" + vi.Gender.ToString() + \"|\" + isDef);\n" +
                "      }\n" +
                "      var promptMap = new Dictionary<Prompt, string>();\n" +
                "      var idToPrompt = new Dictionary<string, Prompt>();\n" +
                "      var activeIds = new List<string>();\n" +
                "      synth.SpeakStarted += (s, e) => {\n" +
                "        string uid = null;\n" +
                "        lock (MapLock) { if (e.Prompt != null) promptMap.TryGetValue(e.Prompt, out uid); }\n" +
                "        if (uid != null) Emit(\"TTS:EVENT|STARTED|\" + uid);\n" +
                "      };\n" +
                "      synth.SpeakProgress += (s, e) => {\n" +
                "        string uid = null;\n" +
                "        lock (MapLock) { if (e.Prompt != null) promptMap.TryGetValue(e.Prompt, out uid); }\n" +
                "        if (uid != null) Emit(\"TTS:EVENT|BOUNDARY|\" + uid + \"|\" + e.CharacterPosition + \"|\" + e.CharacterCount);\n" +
                "      };\n" +
                "      synth.SpeakCompleted += (s, e) => {\n" +
                "        string uid = null;\n" +
                "        lock (MapLock) {\n" +
                "          if (e.Prompt != null && promptMap.TryGetValue(e.Prompt, out uid)) {\n" +
                "            promptMap.Remove(e.Prompt);\n" +
                "            idToPrompt.Remove(uid);\n" +
                "            activeIds.Remove(uid);\n" +
                "          }\n" +
                "        }\n" +
                "        if (uid == null) return;\n" +
                "        if (e.Cancelled) Emit(\"TTS:EVENT|CANCELLED|\" + uid);\n" +
                "        else if (e.Error != null) Emit(\"TTS:EVENT|ERROR|\" + uid + \"|ENGINE_FAILURE|\" + B64(e.Error.Message));\n" +
                "        else Emit(\"TTS:EVENT|COMPLETED|\" + uid);\n" +
                "      };\n" +
                "      Emit(\"TTS:READY|\" + B64(initVoiceId) + \"|\" + B64(initVoiceName) + \"|\" + B64(initLang) + \"|\" + initRate + \"|\" + initVol);\n" +
                "      string line;\n" +
                "      bool isPaused = false;\n" +
                "      while ((line = Console.In.ReadLine()) != null) {\n" +
                "        if (line == \"QUIT\") break;\n" +
                "        var p = line.Split('|');\n" +
                "        var cmd = p[0];\n" +
                "        if (cmd == \"STOP\") {\n" +
                "          if (isPaused) { synth.Resume(); isPaused = false; }\n" +
                "          synth.SpeakAsyncCancelAll();\n" +
                "        } else if (cmd == \"PAUSE\") {\n" +
                "          if (!isPaused) {\n" +
                "            synth.Pause(); isPaused = true;\n" +
                "            string cur = null; lock (MapLock) { if (activeIds.Count > 0) cur = activeIds[0]; }\n" +
                "            if (cur != null) Emit(\"TTS:EVENT|PAUSED|\" + cur);\n" +
                "          }\n" +
                "        } else if (cmd == \"RESUME\") {\n" +
                "          if (isPaused) {\n" +
                "            synth.Resume(); isPaused = false;\n" +
                "            string cur = null; lock (MapLock) { if (activeIds.Count > 0) cur = activeIds[0]; }\n" +
                "            if (cur != null) Emit(\"TTS:EVENT|RESUMED|\" + cur);\n" +
                "          }\n" +
                "        } else if (cmd == \"CANCEL\" && p.Length >= 2) {\n" +
                "          Prompt pr = null;\n" +
                "          lock (MapLock) { idToPrompt.TryGetValue(p[1], out pr); }\n" +
                "          if (pr != null) synth.SpeakAsyncCancel(pr);\n" +
                "        } else if (cmd == \"SPEAK\" && p.Length >= 9) {\n" +
                "          string uid = p[1];\n" +
                "          bool flush = p[2] == \"FLUSH\";\n" +
                "          string voiceId = UnB64(p[3]);\n" +
                "          string lang = UnB64(p[4]);\n" +
                "          string rateStr = p[5];\n" +
                "          string pitchStr = p[6];\n" +
                "          string volStr = p[7];\n" +
                "          string text = UnB64(p[8]);\n" +
                "          if (flush) {\n" +
                "            if (isPaused) { synth.Resume(); isPaused = false; }\n" +
                "            synth.SpeakAsyncCancelAll();\n" +
                "          }\n" +
                "          if (!string.IsNullOrEmpty(voiceId)) {\n" +
                "            VoiceInfo match = null;\n" +
                "            foreach (var vi in voices) {\n" +
                "              if (string.Equals(vi.Id, voiceId, StringComparison.OrdinalIgnoreCase) || string.Equals(vi.Name, voiceId, StringComparison.OrdinalIgnoreCase)) { match = vi; break; }\n" +
                "            }\n" +
                "            if (match == null) { Emit(\"TTS:EVENT|ERROR|\" + uid + \"|VOICE_NOT_FOUND|\" + B64(\"Voice not found: \" + voiceId)); continue; }\n" +
                "            synth.SelectVoice(match.Name);\n" +
                "          } else if (!string.IsNullOrEmpty(lang)) {\n" +
                "            VoiceInfo match = null;\n" +
                "            var norm = lang.Replace('_', '-');\n" +
                "            foreach (var vi in voices) {\n" +
                "              if (vi.Culture != null && string.Equals(vi.Culture.Name, norm, StringComparison.OrdinalIgnoreCase)) { match = vi; break; }\n" +
                "            }\n" +
                "            if (match == null) {\n" +
                "              var prim = norm.Split('-')[0];\n" +
                "              foreach (var vi in voices) {\n" +
                "                if (vi.Culture != null && vi.Culture.TwoLetterISOLanguageName.Equals(prim, StringComparison.OrdinalIgnoreCase)) { match = vi; break; }\n" +
                "              }\n" +
                "            }\n" +
                "            if (match != null) synth.SelectVoice(match.Name);\n" +
                "          } else if (!string.IsNullOrEmpty(initVoiceName)) {\n" +
                "            synth.SelectVoice(initVoiceName);\n" +
                "          }\n" +
                "          if (!string.IsNullOrEmpty(rateStr)) {\n" +
                "            double r = double.Parse(rateStr, CultureInfo.InvariantCulture);\n" +
                "            int mapped = (int)Math.Round((Math.Log(r) / Math.Log(3.0)) * 10.0);\n" +
                "            synth.Rate = Math.Max(-10, Math.Min(10, mapped));\n" +
                "          } else { synth.Rate = initRate; }\n" +
                "          if (!string.IsNullOrEmpty(volStr)) {\n" +
                "            double v = double.Parse(volStr, CultureInfo.InvariantCulture);\n" +
                "            synth.Volume = Math.Max(0, Math.Min(100, (int)Math.Round(v * 100.0)));\n" +
                "          } else { synth.Volume = initVol; }\n" +
                "          lock (MapLock) {\n" +
                "            Prompt pr;\n" +
                "            if (!string.IsNullOrEmpty(pitchStr)) {\n" +
                "              double pv = double.Parse(pitchStr, CultureInfo.InvariantCulture);\n" +
                "              int pct = (int)Math.Round((pv - 1.0) * 50.0);\n" +
                "              string pctStr = (pct >= 0 ? \"+\" : \"\") + pct.ToString(CultureInfo.InvariantCulture) + \"%\";\n" +
                "              string curLang = (synth.Voice != null && synth.Voice.Culture != null) ? synth.Voice.Culture.Name : \"en-US\";\n" +
                "              string ssml = \"<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='\" + SecurityElement.Escape(curLang) + \"'><prosody pitch='\" + pctStr + \"'>\" + SecurityElement.Escape(text) + \"</prosody></speak>\";\n" +
                "              pr = synth.SpeakSsmlAsync(ssml);\n" +
                "            } else {\n" +
                "              pr = synth.SpeakAsync(text);\n" +
                "            }\n" +
                "            promptMap[pr] = uid;\n" +
                "            idToPrompt[uid] = pr;\n" +
                "            activeIds.Add(uid);\n" +
                "          }\n" +
                "        }\n" +
                "      }\n" +
                "    } catch (Exception ex) {\n" +
                "      Emit(\"TTS:INIT_ERROR|\" + B64(ex.Message));\n" +
                "    } finally {\n" +
                "      if (synth != null) synth.Dispose();\n" +
                "    }\n" +
                "  }\n" +
                "}\n" +
                "'@\n" +
                "[GenericUiJvmTtsHost]::Run()\n"
    }
}
