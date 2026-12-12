@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.text2speech.linux

import com.nexustools.genericui.ext.text2speech.EspeakVoiceParser
import com.nexustools.genericui.ext.text2speech.SpeechOptions
import com.nexustools.genericui.ext.text2speech.SpeechQueueMode
import com.nexustools.genericui.ext.text2speech.SpeechStatus
import com.nexustools.genericui.ext.text2speech.SpeechVoice
import com.nexustools.genericui.ext.text2speech.Text2SpeechErrorCode
import com.nexustools.genericui.ext.text2speech.Text2SpeechEvent
import com.nexustools.genericui.ext.text2speech.Text2SpeechEventType
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.cstr
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toCStringArray
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import platform.posix.O_RDWR
import platform.posix.SIGCONT
import platform.posix.SIGKILL
import platform.posix.SIGSTOP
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
import platform.posix.fgets
import platform.posix.fork
import platform.posix.getenv
import platform.posix.kill
import platform.posix.open
import platform.posix.pclose
import platform.posix.popen
import platform.posix.pthread_create
import platform.posix.pthread_detach
import platform.posix.pthread_tVar
import platform.posix.usleep
import platform.posix.waitpid

/**
 * POSIX `espeak-ng` / `espeak` subprocess driver supporting async queueing, flush,
 * `SIGSTOP`/`SIGCONT` pause/resume, cancellation, and `--voices` enumeration with zero
 * external runtime bootstrap dependencies.
 */
internal class LinuxEspeakCliDriver(
    binaryCandidates: List<String> = listOf("espeak-ng", "espeak"),
    private val onEvent: (Text2SpeechEvent) -> Unit
) {
    private data class QueuedSpeech(
        val utteranceId: String,
        val text: String,
        val options: SpeechOptions
    )

    val resolvedBinary: String? = resolveExecutable(binaryCandidates)
    val isAvailable: Boolean
        get() = resolvedBinary != null

    private val lock = KNodePlatformLock()
    private val queue = ArrayDeque<QueuedSpeech>()
    private var workerRunning: Boolean = false
    private var disposed: Boolean = false
    private var paused: Boolean = false
    private var activeUtteranceId: String? = null
    private var activeUtteranceText: String? = null
    private var activeChildPid: Int = -1
    private var activeCancelled: Boolean = false

    fun listVoices(): List<SpeechVoice> {
        val bin = resolvedBinary ?: return emptyList()
        val output = readCommandOutput("$bin --voices") ?: return emptyList()
        return EspeakVoiceParser.parseVoicesOutput(output)
    }

    fun enqueueSpeak(utteranceId: String, text: String, options: SpeechOptions) {
        val cancelledDuringFlush = mutableListOf<Pair<String, String>>()
        var pidToKill = -1
        var shouldStartWorker = false

        lock.withLock {
            if (disposed) return
            if (options.queueMode == SpeechQueueMode.FLUSH) {
                while (queue.isNotEmpty()) {
                    val item = queue.removeFirst()
                    cancelledDuringFlush.add(item.utteranceId to item.text)
                }
                if (activeChildPid > 0) {
                    activeCancelled = true
                    pidToKill = activeChildPid
                }
                paused = false
            }
            queue.addLast(QueuedSpeech(utteranceId, text, options))
            if (!workerRunning) {
                workerRunning = true
                shouldStartWorker = true
            }
        }

        if (pidToKill > 0) {
            kill(pidToKill, SIGCONT)
            kill(pidToKill, SIGTERM)
        }
        for ((cid, ctext) in cancelledDuringFlush) {
            dispatchEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.CANCELLED,
                    utteranceId = cid,
                    text = ctext,
                    status = SpeechStatus.IDLE
                )
            )
        }
        if (shouldStartWorker) {
            spawnWorkerThread()
        }
    }

    fun cancelUtterance(utteranceId: String) {
        var removedQueued: QueuedSpeech? = null
        var pidToKill = -1
        lock.withLock {
            val iter = queue.iterator()
            while (iter.hasNext()) {
                val item = iter.next()
                if (item.utteranceId == utteranceId) {
                    removedQueued = item
                    iter.remove()
                    break
                }
            }
            if (removedQueued == null && activeUtteranceId == utteranceId && activeChildPid > 0) {
                activeCancelled = true
                pidToKill = activeChildPid
                paused = false
            }
        }
        removedQueued?.let { item ->
            dispatchEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.CANCELLED,
                    utteranceId = item.utteranceId,
                    text = item.text,
                    status = SpeechStatus.IDLE
                )
            )
        }
        if (pidToKill > 0) {
            kill(pidToKill, SIGCONT)
            kill(pidToKill, SIGTERM)
        }
    }

    fun pause() {
        var pidToStop = -1
        var uid: String? = null
        var txt: String? = null
        lock.withLock {
            if (activeChildPid > 0 && !paused && !activeCancelled) {
                paused = true
                pidToStop = activeChildPid
                uid = activeUtteranceId
                txt = activeUtteranceText
            }
        }
        if (pidToStop > 0) {
            kill(pidToStop, SIGSTOP)
            dispatchEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.PAUSED,
                    utteranceId = uid,
                    text = txt,
                    status = SpeechStatus.PAUSED
                )
            )
        }
    }

    fun resume() {
        var pidToResume = -1
        var uid: String? = null
        var txt: String? = null
        lock.withLock {
            if (activeChildPid > 0 && paused && !activeCancelled) {
                paused = false
                pidToResume = activeChildPid
                uid = activeUtteranceId
                txt = activeUtteranceText
            }
        }
        if (pidToResume > 0) {
            kill(pidToResume, SIGCONT)
            dispatchEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.RESUMED,
                    utteranceId = uid,
                    text = txt,
                    status = SpeechStatus.SPEAKING
                )
            )
        }
    }

    fun stop() {
        val cleared = mutableListOf<Pair<String, String>>()
        var pidToKill = -1
        lock.withLock {
            while (queue.isNotEmpty()) {
                val item = queue.removeFirst()
                cleared.add(item.utteranceId to item.text)
            }
            if (activeChildPid > 0) {
                activeCancelled = true
                pidToKill = activeChildPid
            }
            paused = false
        }
        if (pidToKill > 0) {
            kill(pidToKill, SIGCONT)
            kill(pidToKill, SIGTERM)
        }
        for ((cid, ctext) in cleared) {
            dispatchEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.CANCELLED,
                    utteranceId = cid,
                    text = ctext,
                    status = SpeechStatus.IDLE
                )
            )
        }
    }

    fun dispose() {
        lock.withLock {
            if (disposed) return
            disposed = true
        }
        stop()
    }

    private fun spawnWorkerThread() {
        val ref = StableRef.create(this)
        val ok = memScoped {
            val tid = alloc<pthread_tVar>()
            val proc = staticCFunction { arg: COpaquePointer? ->
                val sRef = arg?.asStableRef<LinuxEspeakCliDriver>()
                val driver = sRef?.get()
                try {
                    driver?.runWorkerLoop()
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
            lock.withLock {
                workerRunning = false
            }
        }
    }

    private fun runWorkerLoop() {
        val bin = resolvedBinary ?: run {
            lock.withLock { workerRunning = false }
            return
        }
        while (true) {
            val next = lock.withLock {
                if (disposed || queue.isEmpty()) {
                    workerRunning = false
                    null
                } else {
                    val item = queue.removeFirst()
                    activeUtteranceId = item.utteranceId
                    activeUtteranceText = item.text
                    activeCancelled = false
                    paused = false
                    item
                }
            } ?: break

            runSingleUtterance(bin, next)
        }
    }

    private fun runSingleUtterance(bin: String, item: QueuedSpeech) {
        val args = EspeakVoiceParser.buildCliArgs(item.options, item.text)
        val childPid = memScoped {
            val argvStrings = ArrayList<String>(args.size + 1)
            argvStrings.add(bin)
            argvStrings.addAll(args)
            val argv = argvStrings.toCStringArray(this)
            val pid = fork()
            if (pid == 0) {
                val devNull = open("/dev/null", O_RDWR)
                if (devNull >= 0) {
                    dup2(devNull, STDIN_FILENO)
                    dup2(devNull, STDOUT_FILENO)
                    dup2(devNull, STDERR_FILENO)
                    if (devNull > 2) close(devNull)
                }
                execvp(bin, argv)
                _exit(127)
            }
            pid
        }

        if (childPid < 0) {
            lock.withLock {
                activeUtteranceId = null
                activeUtteranceText = null
                activeChildPid = -1
            }
            dispatchEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.ERROR,
                    utteranceId = item.utteranceId,
                    text = item.text,
                    status = SpeechStatus.ERROR,
                    errorCode = Text2SpeechErrorCode.ENGINE_FAILURE,
                    errorMessage = "fork() failed while launching '$bin'."
                )
            )
            return
        }

        lock.withLock {
            activeChildPid = childPid
        }
        dispatchEvent(
            Text2SpeechEvent(
                type = Text2SpeechEventType.STARTED,
                utteranceId = item.utteranceId,
                text = item.text,
                status = SpeechStatus.SPEAKING
            )
        )

        var exitStatus = 0
        var waited = false
        memScoped {
            val statusVar = alloc<IntVar>()
            while (true) {
                val rc = waitpid(childPid, statusVar.ptr, WNOHANG)
                if (rc == childPid) {
                    exitStatus = statusVar.value
                    waited = true
                    break
                } else if (rc < 0) {
                    waited = true
                    exitStatus = -1
                    break
                }
                val needForceKill = lock.withLock { activeCancelled || disposed }
                if (needForceKill) {
                    kill(childPid, SIGCONT)
                    kill(childPid, SIGTERM)
                    usleep(20_000u)
                    val rc2 = waitpid(childPid, statusVar.ptr, WNOHANG)
                    if (rc2 == 0) {
                        kill(childPid, SIGKILL)
                        waitpid(childPid, statusVar.ptr, 0)
                    }
                    waited = true
                    break
                }
                usleep(20_000u)
            }
        }
        if (!waited) {
            memScoped {
                val statusVar = alloc<IntVar>()
                waitpid(childPid, statusVar.ptr, 0)
                exitStatus = statusVar.value
            }
        }

        val (wasCancelled, hasMore) = lock.withLock {
            val c = activeCancelled || disposed
            activeChildPid = -1
            activeUtteranceId = null
            activeUtteranceText = null
            activeCancelled = false
            paused = false
            c to queue.isNotEmpty()
        }

        val nextStatus = if (hasMore) SpeechStatus.SPEAKING else SpeechStatus.IDLE
        if (wasCancelled) {
            dispatchEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.CANCELLED,
                    utteranceId = item.utteranceId,
                    text = item.text,
                    status = nextStatus
                )
            )
        } else if (WIFEXITED(exitStatus) && WEXITSTATUS(exitStatus) == 0) {
            dispatchEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.COMPLETED,
                    utteranceId = item.utteranceId,
                    text = item.text,
                    status = nextStatus
                )
            )
        } else {
            dispatchEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.ERROR,
                    utteranceId = item.utteranceId,
                    text = item.text,
                    status = SpeechStatus.ERROR,
                    errorCode = Text2SpeechErrorCode.ENGINE_FAILURE,
                    errorMessage = "'$bin' exited with status ${WEXITSTATUS(exitStatus)}."
                )
            )
        }
    }

    private fun dispatchEvent(event: Text2SpeechEvent) {
        GenericUiThreading.runOnLogic {
            onEvent(event)
        }
    }

    private fun readCommandOutput(command: String): String? = memScoped {
        val fp = popen(command, "r") ?: return@memScoped null
        try {
            val sb = StringBuilder()
            val buf = allocArray<ByteVar>(4096)
            while (fgets(buf, 4096, fp) != null) {
                sb.append(buf.toKString())
            }
            sb.toString()
        } finally {
            pclose(fp)
        }
    }

    private fun resolveExecutable(candidates: List<String>): String? {
        if (candidates.isEmpty()) return null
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
