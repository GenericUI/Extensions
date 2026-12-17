@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.desktop.ipc

import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.cstr
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import platform.posix.ECHILD
import platform.posix.EEXIST
import platform.posix.EINTR
import platform.posix.FD_CLOEXEC
import platform.posix.F_OK
import platform.posix.F_SETFD
import platform.posix.POLLHUP
import platform.posix.POLLIN
import platform.posix.SIGKILL
import platform.posix.WNOHANG
import platform.posix._exit
import platform.posix.access
import platform.posix.close
import platform.posix.errno
import platform.posix.execv
import platform.posix.fcntl
import platform.posix.fork
import platform.posix.getcwd
import platform.posix.getenv
import platform.posix.getpid
import platform.posix.gettimeofday
import platform.posix.kill
import platform.posix.mkdir
import platform.posix.pipe
import platform.posix.poll
import platform.posix.pollfd
import platform.posix.readlink
import platform.posix.stat
import platform.posix.timeval
import platform.posix.waitpid
import kotlin.concurrent.atomics.AtomicBoolean

internal actual object NativeWorkerPlatformSupport {
    actual fun currentPid(): Long = getpid().toLong()

    actual fun resolveExecutableDirectory(): String? = memScoped {
        val buf = allocArray<ByteVar>(4096)
        val n = readlink("/proc/self/exe", buf, 4095.convert()).toInt()
        if (n <= 0) return@memScoped null
        buf[n] = 0
        val exePath = buf.toKString()
        val sepIdx = exePath.lastIndexOf('/')
        if (sepIdx < 0) return@memScoped null
        if (sepIdx == 0) "/" else exePath.substring(0, sepIdx)
    }

    actual fun resolveHelperCandidates(exeDir: String, exeNames: List<String>): List<String> = emptyList()

    actual fun resolveCurrentWorkingDirectory(): String? = memScoped {
        val buf = allocArray<ByteVar>(4096)
        getcwd(buf, 4095.convert())?.toKString()
    }

    actual fun resolveTempBaseDir(): String =
        getenv("TMPDIR")?.toKString()?.trim()?.takeIf { it.isNotEmpty() } ?: "/tmp"

    actual fun fileExists(path: String): Boolean = memScoped {
        if (access(path, F_OK) != 0) return@memScoped false
        val st = alloc<stat>()
        if (stat(path, st.ptr) != 0) return@memScoped false
        (st.st_mode.toInt() and 0xF000) == 0x8000
    }

    actual fun ensureDirectoryExists(path: String): Boolean {
        val clean = path.trimEnd('/')
        if (clean.isEmpty()) return false
        var current = if (clean.startsWith('/')) "/" else ""
        for (segment in clean.split('/')) {
            if (segment.isEmpty()) continue
            current = if (current == "/") "/$segment" else if (current.isEmpty()) segment else "$current/$segment"
            val rc = mkdir(current, 0x1ED.convert())
            if (rc != 0 && errno != EEXIST) {
                return false
            }
        }
        return true
    }

    actual fun spawnExecutable(executablePath: String, args: List<String>): WebViewWorkerProcessHandle {
        return memScoped {
            val allArgs = listOf(executablePath) + args
            val argv = allocArray<CPointerVar<ByteVar>>(allArgs.size + 1)
            for (i in allArgs.indices) {
                argv[i] = allArgs[i].cstr.ptr
            }
            argv[allArgs.size] = null
            val exeC = executablePath.cstr.ptr

            val exitPipeFds = allocArray<IntVar>(2)
            if (pipe(exitPipeFds) != 0) {
                throw IllegalStateException("pipe() failed for '$executablePath' with errno=$errno")
            }
            val exitPipeReadFd = exitPipeFds[0]
            val exitPipeWriteFd = exitPipeFds[1]
            // Read end must not leak into child execs or other forks; write end intentionally survives execv
            // so the kernel delivers POLLHUP on exitPipeReadFd the instant the worker exits.
            fcntl(exitPipeReadFd, F_SETFD, FD_CLOEXEC)

            val childPid = fork()
            if (childPid < 0) {
                val forkErr = errno
                close(exitPipeReadFd)
                close(exitPipeWriteFd)
                throw IllegalStateException("fork() failed for '$executablePath' with errno=$forkErr")
            }
            if (childPid == 0) {
                close(exitPipeReadFd)
                execv(exeC, argv)
                _exit(127)
            }
            close(exitPipeWriteFd)
            LinuxWorkerProcessHandle(childPid, executablePath, exitPipeReadFd)
        }
    }

    private fun monotonicNowMs(): Long = memScoped {
        val tv = alloc<timeval>()
        gettimeofday(tv.ptr, null)
        tv.tv_sec * 1_000L + (tv.tv_usec / 1_000L)
    }

    private class LinuxWorkerProcessHandle(
        private val osPid: Int,
        private val executablePath: String,
        private var exitPipeReadFd: Int
    ) : WebViewWorkerProcessHandle {
        override val pid: Long = osPid.toLong()
        private val lock = KNodePlatformLock()
        private var reaped: Boolean = false
        private var cachedExitCode: Int? = null

        private fun closeExitPipeLocked() {
            val fd = exitPipeReadFd
            if (fd >= 0) {
                exitPipeReadFd = -1
                close(fd)
            }
        }

        private fun pollReapLocked(): Boolean {
            if (reaped) return true
            return memScoped {
                val status = alloc<IntVar>()
                val rc = waitpid(osPid, status.ptr, WNOHANG)
                if (rc == osPid) {
                    val s = status.value
                    cachedExitCode = if ((s and 0x7F) == 0) (s shr 8) and 0xFF else 128 + (s and 0x7F)
                    reaped = true
                    true
                } else if (rc < 0 && errno == ECHILD) {
                    reaped = true
                    true
                } else {
                    false
                }
            }
        }

        private fun pollReap(): Boolean = lock.withLock { pollReapLocked() }

        override fun isAlive(): Boolean = !pollReap()

        override fun killForcibly() {
            if (pollReap()) return
            kill(osPid, SIGKILL)
            lock.withLock {
                if (!reaped) {
                    memScoped {
                        val status = alloc<IntVar>()
                        while (true) {
                            val rc = waitpid(osPid, status.ptr, 0)
                            if (rc == osPid) {
                                val s = status.value
                                cachedExitCode = if ((s and 0x7F) == 0) (s shr 8) and 0xFF else 128 + (s and 0x7F)
                                reaped = true
                                break
                            }
                            if (rc < 0 && errno == EINTR) continue
                            reaped = true
                            break
                        }
                    }
                }
            }
        }

        override fun waitForExit(timeoutMs: Int): Boolean {
            if (pollReap()) return true
            val readFd = lock.withLock {
                if (pollReapLocked()) -1 else exitPipeReadFd
            }
            if (readFd < 0) return pollReap()

            val boundedTimeout = timeoutMs.coerceAtLeast(0)
            val deadlineMs = monotonicNowMs() + boundedTimeout.toLong()
            memScoped {
                val pfd = alloc<pollfd>()
                pfd.fd = readFd
                pfd.events = POLLHUP.convert()
                while (true) {
                    val remaining = (deadlineMs - monotonicNowMs()).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
                    val rc = poll(pfd.ptr, 1.convert(), remaining)
                    if (rc < 0 && errno == EINTR) {
                        if (monotonicNowMs() >= deadlineMs) break
                        continue
                    }
                    break
                }
            }
            return pollReap()
        }

        override fun watchExit(scope: CoroutineScope, onExit: () -> Unit): () -> Unit {
            val readFd = lock.withLock {
                if (pollReapLocked()) -1 else exitPipeReadFd
            }
            if (readFd < 0) {
                onExit()
                return {}
            }
            val wakeFds = memScoped {
                val fds = allocArray<IntVar>(2)
                if (pipe(fds) != 0) null else {
                    fcntl(fds[0], F_SETFD, FD_CLOEXEC)
                    fcntl(fds[1], F_SETFD, FD_CLOEXEC)
                    fds[0] to fds[1]
                }
            } ?: return {}

            val pipeLock = KNodePlatformLock()
            val cancelled = AtomicBoolean(false)
            var wakeReadFd = wakeFds.first
            var wakeWriteFd = wakeFds.second

            scope.launch(Dispatchers.IO) {
                try {
                    memScoped {
                        val pfds = allocArray<pollfd>(2)
                        pfds[0].fd = readFd
                        pfds[0].events = POLLHUP.convert()
                        pfds[1].fd = wakeReadFd
                        pfds[1].events = POLLIN.convert()
                        while (!cancelled.load()) {
                            val rc = poll(pfds, 2.convert(), -1)
                            if (rc < 0 && errno == EINTR) continue
                            break
                        }
                        if (!cancelled.load() && pfds[0].revents.toInt() != 0) {
                            pollReap()
                            onExit()
                        }
                    }
                } finally {
                    pipeLock.withLock {
                        if (wakeWriteFd >= 0) {
                            close(wakeWriteFd)
                            wakeWriteFd = -1
                        }
                        if (wakeReadFd >= 0) {
                            close(wakeReadFd)
                            wakeReadFd = -1
                        }
                    }
                }
            }

            return {
                cancelled.store(true)
                pipeLock.withLock {
                    if (wakeWriteFd >= 0) {
                        close(wakeWriteFd)
                        wakeWriteFd = -1
                    }
                }
            }
        }

        override fun exitCodeOrNull(): Int? = lock.withLock {
            pollReapLocked()
            cachedExitCode
        }

        override fun closeHandle() {
            lock.withLock {
                closeExitPipeLocked()
            }
        }

        override fun diagnosticsSummary(): String =
            "pid=$pid exe=$executablePath alive=${isAlive()} exitCode=${exitCodeOrNull()}"
    }
}
