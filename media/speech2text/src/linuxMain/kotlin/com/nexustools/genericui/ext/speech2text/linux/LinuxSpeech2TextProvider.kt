@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.speech2text.linux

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
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toCStringArray
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.O_RDONLY
import platform.posix.SIGKILL
import platform.posix.SIGTERM
import platform.posix.STDERR_FILENO
import platform.posix.STDIN_FILENO
import platform.posix.STDOUT_FILENO
import platform.posix.WEXITSTATUS
import platform.posix.WIFEXITED
import platform.posix.WNOHANG
import platform.posix.X_OK
import platform.posix._exit
import platform.posix.access
import platform.posix.close
import platform.posix.dup2
import platform.posix.execvp
import platform.posix.fork
import platform.posix.getenv
import platform.posix.kill
import platform.posix.open
import platform.posix.pipe
import platform.posix.pthread_create
import platform.posix.pthread_detach
import platform.posix.pthread_tVar
import platform.posix.read
import platform.posix.usleep
import platform.posix.waitpid

/**
 * Linux native (`linuxX64` & `linuxArm64`) [Speech2TextProvider] probing offline recognition CLI
 * binaries (`vosk-transcriber`, `pocketsphinx_continuous`, `pocketsphinx`, `whisper-cli`) and
 * audio capture utilities (`arecord`, `parecord`, `pw-record`) on `PATH`.
 */
internal class LinuxSpeech2TextProvider(
    engineCandidates: List<String> = listOf(
        "vosk-transcriber",
        "pocketsphinx_continuous",
        "pocketsphinx",
        "whisper-cli"
    ),
    captureCandidates: List<String> = listOf("arecord", "parecord", "pw-record")
) : Speech2TextProvider {

    private data class ActiveSession(
        val owner: LinuxSpeech2TextProvider,
        val sessionId: String,
        val engineBin: String,
        val engineName: String,
        val captureBin: String?,
        val config: SpeechRecognitionConfig,
        val listener: Speech2TextListener,
        val accumulatedResults: MutableList<SpeechRecognitionResultItem> = ArrayList(),
        var childPid: Int = -1,
        var stoppedByCaller: Boolean = false,
        var abortedByCaller: Boolean = false,
        var ended: Boolean = false
    )

    override val backendId: String = "linux-cli"

    private val lock = KNodePlatformLock()
    private val activeSessions = LinkedHashMap<String, ActiveSession>()
    private var disposed: Boolean = false

    val resolvedEngineBinary: String? = resolveExecutable(engineCandidates)
    val resolvedCaptureBinary: String? = resolveExecutable(captureCandidates)

    override val isSupported: Boolean
        get() = lock.withLock { !disposed && resolvedEngineBinary != null }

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
        if (lock.withLock { disposed } || engineBin == null) {
            GenericUiThreading.runOnLogic {
                Speech2TextEventSupport.emitErrorAndEnd(
                    listener = listener,
                    errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                    errorMessage = unavailableReason ?: "Linux speech recognition engine unavailable."
                )
            }
            return
        }

        val engineName = engineBin.substringAfterLast('/').lowercase()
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

        val session = ActiveSession(
            owner = this,
            sessionId = sessionId,
            engineBin = engineBin,
            engineName = engineName,
            captureBin = captureBin,
            config = config,
            listener = listener
        )
        lock.withLock {
            activeSessions[sessionId] = session
        }

        val ref = StableRef.create(session)
        val ok = memScoped {
            val tid = alloc<pthread_tVar>()
            val proc = staticCFunction { arg: COpaquePointer? ->
                val sRef = arg?.asStableRef<ActiveSession>()
                val s = sRef?.get()
                try {
                    s?.owner?.runSessionWorker(s)
                } finally {
                    sRef?.dispose()
                }
                null
            }
            val rc = pthread_create(tid.ptr, null, proc, ref.asCPointer())
            if (rc == 0) {
                pthread_detach(tid.value)
                true
            } else {
                false
            }
        }
        if (!ok) {
            ref.dispose()
            lock.withLock { activeSessions.remove(sessionId) }
            GenericUiThreading.runOnLogic {
                Speech2TextEventSupport.emitErrorAndEnd(
                    listener = listener,
                    errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                    errorMessage = "pthread_create failed starting Linux speech recognition worker."
                )
            }
        }
    }

    override fun stop(sessionId: String) {
        val pid = lock.withLock {
            activeSessions[sessionId]?.let {
                it.stoppedByCaller = true
                it.childPid
            } ?: -1
        }
        if (pid > 0) {
            kill(pid, SIGTERM)
        }
    }

    override fun abort(sessionId: String) {
        val pid = lock.withLock {
            activeSessions[sessionId]?.let {
                it.abortedByCaller = true
                it.childPid
            } ?: -1
        }
        if (pid > 0) {
            kill(pid, SIGKILL)
        }
    }

    override fun dispose() {
        val sessions = lock.withLock {
            if (disposed) return@withLock emptyList()
            disposed = true
            activeSessions.values.toList()
        }
        for (s in sessions) {
            val pid = lock.withLock {
                s.abortedByCaller = true
                s.childPid
            }
            if (pid > 0) {
                kill(pid, SIGKILL)
            }
        }
    }

    private fun runSessionWorker(session: ActiveSession) {
        val argvStrings = buildCommandArgs(
            engineBin = session.engineBin,
            engineName = session.engineName,
            captureBin = session.captureBin,
            config = session.config
        )
        var readFd = -1
        val childPid = memScoped {
            val pipeFds = allocArray<IntVar>(2)
            if (pipe(pipeFds) != 0) {
                -1
            } else {
                val rFd = pipeFds[0]
                val wFd = pipeFds[1]
                val argv = argvStrings.toCStringArray(this)
                val pid = fork()
                if (pid == 0) {
                    close(rFd)
                    val devNull = open("/dev/null", O_RDONLY)
                    if (devNull >= 0) {
                        dup2(devNull, STDIN_FILENO)
                        if (devNull > 2) close(devNull)
                    }
                    dup2(wFd, STDOUT_FILENO)
                    dup2(wFd, STDERR_FILENO)
                    if (wFd > 2) close(wFd)
                    execvp(argvStrings[0], argv)
                    _exit(127)
                    0
                } else {
                    close(wFd)
                    if (pid < 0) {
                        close(rFd)
                    } else {
                        readFd = rFd
                    }
                    pid
                }
            }
        }

        if (childPid <= 0 || readFd < 0) {
            lock.withLock { activeSessions.remove(session.sessionId) }
            emitEvent(
                session,
                SpeechRecognitionEvent(
                    kind = SpeechRecognitionEventKind.ERROR,
                    errorCode = SpeechRecognitionErrorCode.AUDIO_CAPTURE,
                    errorMessage = "Failed to spawn Linux speech recognition process '${session.engineName}'."
                )
            )
            emitEvent(session, SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
            return
        }

        lock.withLock { session.childPid = childPid }
        emitEvent(session, SpeechRecognitionEvent(SpeechRecognitionEventKind.START))
        emitEvent(session, SpeechRecognitionEvent(SpeechRecognitionEventKind.AUDIO_START))

        var emittedAnyResult = false
        val readBuffer = ByteArray(4096)
        val lineBuilder = StringBuilder()
        try {
            while (true) {
                val n = readBuffer.usePinned { pinned ->
                    read(readFd, pinned.addressOf(0), readBuffer.size.toULong()).toInt()
                }
                if (n <= 0) break
                lineBuilder.append(readBuffer.decodeToString(0, n))
                while (true) {
                    val nl = lineBuilder.indexOf('\n')
                    if (nl < 0) break
                    val line = lineBuilder.substring(0, nl).trim()
                    lineBuilder.deleteRange(0, nl + 1)
                    if (line.isEmpty() || line.startsWith("INFO:") || line.startsWith("WARN:")) continue
                    emittedAnyResult = true
                    val item = SpeechRecognitionResultItem(
                        isFinal = true,
                        alternatives = listOf(SpeechRecognitionAlternative(line, 1.0f))
                    )
                    val (idx, snapshot) = lock.withLock {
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
                        kill(childPid, SIGTERM)
                        break
                    }
                }
            }
        } finally {
            close(readFd)
        }

        var exitStatus = 0
        memScoped {
            val st = alloc<IntVar>()
            for (attempt in 0 until 25) {
                val rc = waitpid(childPid, st.ptr, WNOHANG)
                if (rc == childPid) {
                    exitStatus = st.value
                    break
                } else if (rc < 0) {
                    exitStatus = -1
                    break
                }
                usleep(20_000u)
                if (attempt == 24) {
                    kill(childPid, SIGKILL)
                    waitpid(childPid, st.ptr, 0)
                    exitStatus = st.value
                }
            }
        }

        val (aborted, stopped) = lock.withLock {
            session.childPid = -1
            activeSessions.remove(session.sessionId)
            session.abortedByCaller to session.stoppedByCaller
        }
        if (aborted) {
            emitEvent(
                session,
                SpeechRecognitionEvent(
                    kind = SpeechRecognitionEventKind.ERROR,
                    errorCode = SpeechRecognitionErrorCode.ABORTED,
                    errorMessage = "Speech recognition aborted."
                )
            )
        } else if (!emittedAnyResult && (!WIFEXITED(exitStatus) || WEXITSTATUS(exitStatus) != 0) && !stopped) {
            emitEvent(
                session,
                SpeechRecognitionEvent(
                    kind = SpeechRecognitionEventKind.ERROR,
                    errorCode = SpeechRecognitionErrorCode.AUDIO_CAPTURE,
                    errorMessage = "'${session.engineName}' failed with exit status ${WEXITSTATUS(exitStatus)}."
                )
            )
        } else if (!emittedAnyResult && !stopped) {
            emitEvent(
                session,
                SpeechRecognitionEvent(
                    kind = SpeechRecognitionEventKind.ERROR,
                    errorCode = SpeechRecognitionErrorCode.NO_SPEECH,
                    errorMessage = "No speech was recognized."
                )
            )
        }

        val shouldEmitEnd = lock.withLock {
            if (session.ended) false else {
                session.ended = true
                true
            }
        }
        if (shouldEmitEnd) {
            emitEvent(session, SpeechRecognitionEvent(SpeechRecognitionEventKind.AUDIO_END))
            emitEvent(session, SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
        }
    }

    private fun emitEvent(session: ActiveSession, event: SpeechRecognitionEvent) {
        GenericUiThreading.runOnLogic {
            session.listener.onSpeechRecognitionEvent(event)
        }
    }

    private fun buildCommandArgs(
        engineBin: String,
        engineName: String,
        captureBin: String?,
        config: SpeechRecognitionConfig
    ): List<String> {
        val langShort = config.lang.trim().lowercase().substringBefore('-').ifBlank { "en" }
        return when (engineName) {
            "pocketsphinx_continuous" -> listOf(engineBin, "-inmic", "yes", "-logfn", "/dev/null")
            "vosk-transcriber" -> listOf("sh", "-c", buildPipeline(captureBin!!, "${shellQuote(engineBin)} -i - -l ${shellQuote(langShort)}"))
            "pocketsphinx" -> listOf("sh", "-c", buildPipeline(captureBin!!, "${shellQuote(engineBin)} live"))
            else -> listOf("sh", "-c", buildPipeline(captureBin!!, "${shellQuote(engineBin)} -l ${shellQuote(langShort)} -"))
        }
    }

    private fun buildPipeline(captureBin: String, engineCmd: String): String {
        val capName = captureBin.substringAfterLast('/').lowercase()
        val recordCmd = when (capName) {
            "arecord" -> "${shellQuote(captureBin)} -q -f S16_LE -r 16000 -c 1 -t wav -"
            "parecord" -> "${shellQuote(captureBin)} --rate=16000 --channels=1 --format=s16le --file-format=wav"
            else -> "${shellQuote(captureBin)} --rate=16000 --channels=1 -"
        }
        return "$recordCmd | $engineCmd"
    }

    private fun shellQuote(arg: String): String = "'" + arg.replace("'", "'\"'\"'") + "'"

    private fun resolveExecutable(candidates: List<String>): String? {
        val pathEnv = getenv("PATH")?.toKString().orEmpty()
        val dirs = pathEnv.split(':').filter { it.isNotBlank() }
        for (candidate in candidates) {
            if ('/' in candidate) {
                if (access(candidate, X_OK) == 0) return candidate
                continue
            }
            for (dir in dirs) {
                val full = "${dir.trimEnd('/')}/$candidate"
                if (access(full, X_OK) == 0) return full
            }
        }
        return null
    }
}
