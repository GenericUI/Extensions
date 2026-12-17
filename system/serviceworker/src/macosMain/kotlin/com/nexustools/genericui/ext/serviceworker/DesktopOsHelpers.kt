@file:OptIn(
    kotlinx.cinterop.ExperimentalForeignApi::class,
    kotlin.uuid.ExperimentalUuidApi::class,
    kotlin.concurrent.atomics.ExperimentalAtomicApi::class
)

package com.nexustools.genericui.ext.serviceworker

import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import platform.Foundation.NSBundle
import platform.Foundation.NSFileHandle
import platform.Foundation.NSFileManager
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSLock
import platform.Foundation.NSTask
import platform.Foundation.NSURL
import platform.Foundation.fileHandleWithNullDevice
import platform.darwin.EVFILT_VNODE
import platform.darwin.EV_ADD
import platform.darwin.EV_CLEAR
import platform.darwin.EV_ENABLE
import platform.darwin.NOTE_ATTRIB
import platform.darwin.NOTE_DELETE
import platform.darwin.NOTE_EXTEND
import platform.darwin.NOTE_RENAME
import platform.darwin.NOTE_WRITE
import platform.darwin.kevent
import platform.darwin.kqueue
import platform.posix.EINTR
import platform.posix.ERANGE
import platform.posix.FD_CLOEXEC
import platform.posix.F_GETFD
import platform.posix.F_GETFL
import platform.posix.F_OK
import platform.posix.F_SETFD
import platform.posix.F_SETFL
import platform.posix.LOCK_EX
import platform.posix.LOCK_NB
import platform.posix.O_CREAT
import platform.posix.O_EVTONLY
import platform.posix.O_NONBLOCK
import platform.posix.O_RDWR
import platform.posix.SEEK_END
import platform.posix.SEEK_SET
import platform.posix.SIGINT
import platform.posix.SIGTERM
import platform.posix.SIG_DFL
import platform.posix.SIG_IGN
import platform.posix.S_IRUSR
import platform.posix.S_IWUSR
import platform.posix.X_OK
import platform.posix._SC_GETPW_R_SIZE_MAX
import platform.posix.access
import platform.posix.atexit
import platform.posix.chmod
import platform.posix.close
import platform.posix.fclose
import platform.posix.fcntl
import platform.posix.flock
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fseek
import platform.posix.ftell
import platform.posix.fwrite
import platform.posix.getenv
import platform.posix.getpid
import platform.posix.getpwuid_r
import platform.posix.getuid
import platform.posix.mkdir
import platform.posix.open
import platform.posix.passwd
import platform.posix.pipe
import platform.posix.posix_errno
import platform.posix.raise
import platform.posix.read
import platform.posix.rename
import platform.posix.signal
import platform.posix.sysconf
import platform.posix.timespec
import platform.posix.unlink
import platform.posix.usleep
import platform.posix.write
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicInt
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlin.uuid.Uuid

// Async-signal-safe self-pipe state: only async-signal-safe write() with pre-allocated static bytes runs in signal context.
private val macosSignalPipeWriteFd = AtomicInt(-1)
private val macosSigTermByte = nativeHeap.alloc<ByteVar>().apply { value = SIGTERM.toByte() }.ptr
private val macosSigIntByte = nativeHeap.alloc<ByteVar>().apply { value = SIGINT.toByte() }.ptr
private val macosSigDefaultByte = nativeHeap.alloc<ByteVar>().apply { value = SIGTERM.toByte() }.ptr

private val macosAtexitShutdownHandler = staticCFunction<Unit> {
    DesktopOsHelpers.runShutdownHooks()
}

private val macosSignalShutdownHandler = staticCFunction { sig: Int ->
    val fd = macosSignalPipeWriteFd.load()
    if (fd >= 0) {
        val ptr = when (sig) {
            SIGTERM -> macosSigTermByte
            SIGINT -> macosSigIntByte
            else -> macosSigDefaultByte
        }
        write(fd, ptr, 1u)
    }
}

internal actual object DesktopOsHelpers {

    private val lockMutex = NSLock()
    private val heldLockFds = linkedMapOf<String, Int>()
    private val shutdownLock = KNodePlatformLock()
    private val signalPipeLock = KNodePlatformLock()
    private val shutdownScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var signalPipeReadFd: Int = -1
    private val shutdownHooksRegistered = AtomicBoolean(false)
    private val shutdownHooksExecuted = AtomicBoolean(false)
    private val shutdownHooks = mutableListOf<() -> Unit>()

    actual fun currentExecutablePath(): String? =
        NSBundle.mainBundle.executablePath

    actual fun currentProcessId(): Long = getpid().toLong()

    actual fun runtimeDataDirectory(appId: String): String {
        val home = resolveUserHomeDir()
            ?: error("Unable to resolve home directory for macOS service worker runtime data")
        return "${home.trimEnd('/')}/Library/Application Support/${sanitizeId(appId)}"
    }

    actual fun ensureDirectoryExists(path: String): Boolean {
        val clean = path.trimEnd('/')
        if (clean.isEmpty()) return false
        var current = if (clean.startsWith('/')) "/" else ""
        for (part in clean.split('/')) {
            if (part.isEmpty()) continue
            current = if (current == "/" || current.isEmpty()) "$current$part" else "$current/$part"
            mkdir(current, 493u) // 0755
        }
        return true
    }

    actual fun atomicWriteTextFile(
        path: String,
        content: String,
        ownerOnlyPermissions: Boolean
    ): Boolean {
        val parent = path.substringBeforeLast('/', "")
        if (parent.isNotEmpty()) {
            ensureDirectoryExists(parent)
        }
        val tmp = "$path.${currentProcessId()}.tmp"
        val bytes = content.encodeToByteArray()
        val fp = fopen(tmp, "wb") ?: return false
        val wrote = try {
            if (bytes.isEmpty()) {
                true
            } else {
                bytes.usePinned { pinned ->
                    fwrite(pinned.addressOf(0), 1u, bytes.size.convert(), fp).toInt() == bytes.size
                }
            }
        } finally {
            fclose(fp)
        }
        if (!wrote) {
            unlink(tmp)
            return false
        }
        if (ownerOnlyPermissions) {
            chmod(tmp, (S_IRUSR or S_IWUSR).convert())
        }
        if (rename(tmp, path) != 0) {
            unlink(tmp)
            return false
        }
        if (ownerOnlyPermissions) {
            chmod(path, (S_IRUSR or S_IWUSR).convert())
        }
        return true
    }

    actual fun readTextFileOrNull(path: String): String? {
        val fp = fopen(path, "rb") ?: return null
        return try {
            fseek(fp, 0, SEEK_END)
            val size = ftell(fp).toInt()
            if (size <= 0) return ""
            fseek(fp, 0, SEEK_SET)
            val bytes = ByteArray(size)
            val n = bytes.usePinned { pinned ->
                fread(pinned.addressOf(0), 1u, size.convert(), fp).toInt()
            }
            if (n <= 0) "" else bytes.decodeToString(0, n)
        } finally {
            fclose(fp)
        }
    }

    actual fun deleteFileIfExists(path: String): Boolean =
        unlink(path) == 0

    actual fun acquireSingleInstanceLock(lockKey: String, lockFilePath: String): Boolean {
        lockMutex.lock()
        try {
            if (heldLockFds.containsKey(lockKey)) {
                return false
            }
            val parent = lockFilePath.substringBeforeLast('/', "")
            if (parent.isNotEmpty()) {
                ensureDirectoryExists(parent)
            }
            val fd = open(lockFilePath, O_CREAT or O_RDWR, S_IRUSR or S_IWUSR)
            if (fd < 0) return false
            setCloseOnExec(fd)
            if (flock(fd, LOCK_EX or LOCK_NB) != 0) {
                close(fd)
                return false
            }
            heldLockFds[lockKey] = fd
            return true
        } finally {
            lockMutex.unlock()
        }
    }

    actual fun releaseSingleInstanceLock(lockKey: String) {
        lockMutex.lock()
        val fd = try {
            heldLockFds.remove(lockKey) ?: -1
        } finally {
            lockMutex.unlock()
        }
        if (fd >= 0) {
            close(fd)
        }
    }

    actual fun releaseSingleInstanceLock() {
        val fdsToClose: List<Int>
        lockMutex.lock()
        try {
            fdsToClose = heldLockFds.values.toList()
            heldLockFds.clear()
        } finally {
            lockMutex.unlock()
        }
        for (fd in fdsToClose) {
            if (fd >= 0) {
                close(fd)
            }
        }
    }

    actual fun registerShutdownHook(hook: () -> Unit) {
        shutdownLock.withLock {
            if (!shutdownHooks.contains(hook)) {
                shutdownHooks.add(hook)
            }
        }
        if (shutdownHooksRegistered.compareAndSet(expectedValue = false, newValue = true)) {
            atexit(macosAtexitShutdownHandler)
            installSignalSelfPipe()
        }
    }

    private fun installSignalSelfPipe() {
        val (readFd, writeFd) = memScoped {
            val fds = allocArray<IntVar>(2)
            if (pipe(fds) != 0) return
            fds[0] to fds[1]
        }
        setCloseOnExec(readFd)
        setCloseOnExec(writeFd)
        val writeFlags = fcntl(writeFd, F_GETFL, 0)
        if (writeFlags >= 0) {
            fcntl(writeFd, F_SETFL, writeFlags or O_NONBLOCK)
        }
        signalPipeLock.withLock {
            signalPipeReadFd = readFd
            macosSignalPipeWriteFd.store(writeFd)
        }
        shutdownScope.launch {
            awaitTerminationSignalPipe(readFd)
        }
        val prevSigTerm = signal(SIGTERM, macosSignalShutdownHandler)
        if (prevSigTerm == SIG_IGN) {
            signal(SIGTERM, SIG_IGN)
        }
        val prevSigInt = signal(SIGINT, macosSignalShutdownHandler)
        if (prevSigInt == SIG_IGN) {
            signal(SIGINT, SIG_IGN)
        }
    }

    private fun awaitTerminationSignalPipe(readFd: Int) {
        memScoped {
            val buf = allocArray<ByteVar>(1)
            while (true) {
                val n = read(readFd, buf, 1u)
                if (n < 0L) {
                    if (posix_errno() == EINTR) continue
                    break
                }
                if (n == 0L) {
                    break
                }
                val sig = (buf[0].toInt() and 0xFF).let { if (it == 0) SIGTERM else it }
                closeSignalPipe()
                runShutdownHooks()
                signal(sig, SIG_DFL)
                raise(sig)
                break
            }
        }
    }

    private fun closeSignalPipe() {
        signalPipeLock.withLock {
            val writeFd = macosSignalPipeWriteFd.exchange(-1)
            if (writeFd >= 0) {
                close(writeFd)
            }
            val readFd = signalPipeReadFd
            signalPipeReadFd = -1
            if (readFd >= 0) {
                close(readFd)
            }
        }
    }

    internal fun runShutdownHooks() {
        closeSignalPipe()
        if (!shutdownHooksExecuted.compareAndSet(expectedValue = false, newValue = true)) {
            return
        }
        val hooks = shutdownLock.withLock { shutdownHooks.toList() }
        for (entry in hooks) {
            try {
                entry()
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Error) {
                throw err
            } catch (_: Exception) {
                // Best-effort shutdown hook failure must not prevent subsequent cleanup hooks.
            }
        }
    }

    actual fun spawnDetachedProcess(
        executablePath: String,
        args: List<String>,
        workingDir: String?
    ): Boolean {
        val task = NSTask()
        task.executableURL = NSURL.fileURLWithPath(executablePath)
        task.arguments = args
        if (!workingDir.isNullOrBlank()) {
            task.currentDirectoryURL = NSURL.fileURLWithPath(workingDir)
        }
        task.standardInput = NSFileHandle.fileHandleWithNullDevice
        task.standardOutput = NSFileHandle.fileHandleWithNullDevice
        task.standardError = NSFileHandle.fileHandleWithNullDevice
        return task.launchAndReturnError(null)
    }

    private fun setCloseOnExec(fd: Int) {
        if (fd < 0) return
        val flags = fcntl(fd, F_GETFD)
        if (flags >= 0) {
            fcntl(fd, F_SETFD, flags or FD_CLOEXEC)
        } else {
            fcntl(fd, F_SETFD, FD_CLOEXEC)
        }
    }

    actual fun isAutostartEnabled(appId: String, appName: String): Boolean =
        access(launchAgentPlistPath(appId), F_OK) == 0

    actual fun setAutostartEnabled(
        appId: String,
        appName: String,
        targetExecutablePath: String,
        args: List<String>,
        enabled: Boolean
    ): Boolean {
        val path = launchAgentPlistPath(appId)
        if (!enabled) {
            unlink(path)
            return true
        }
        val plist = buildLaunchAgentPlistXml(
            appId = appId,
            targetExecutablePath = targetExecutablePath,
            args = args
        )
        return atomicWriteTextFile(path, plist, ownerOnlyPermissions = true)
    }

    actual fun tryWakeRegisteredBackgroundService(appId: String): Boolean =
        // Arbitrary user LaunchAgents cannot be bootstrapped/kickstarted without CLI /bin/launchctl;
        // return false so DesktopServiceWorkerRuntime spawns the bundled sibling binary directly.
        false

    actual fun waitForEndpointReady(
        endpointPath: String,
        timeoutMs: Long,
        isReady: () -> Boolean
    ): Boolean {
        if (isReady()) return true
        if (timeoutMs <= 0L) return false

        val parentDir = endpointPath.substringBeforeLast('/', "").ifEmpty { "." }
        ensureDirectoryExists(parentDir)

        val kq = kqueue()
        if (kq < 0) return isReady()
        val vnodeFd = open(parentDir, O_EVTONLY)
        if (vnodeFd < 0) {
            close(kq)
            return isReady()
        }
        try {
            val registered = memScoped {
                val change = alloc<kevent>()
                change.ident = vnodeFd.convert()
                change.filter = EVFILT_VNODE.convert()
                change.flags = (EV_ADD or EV_ENABLE or EV_CLEAR).convert()
                change.fflags = (NOTE_WRITE or NOTE_EXTEND or NOTE_ATTRIB or NOTE_RENAME or NOTE_DELETE).convert()
                change.data = 0
                change.udata = null
                kevent(kq, change.ptr, 1, null, 0, null) >= 0
            }
            if (!registered || isReady()) {
                return isReady()
            }

            val start = TimeSource.Monotonic.markNow()
            val totalBudget = timeoutMs.milliseconds
            memScoped {
                val outEvent = alloc<kevent>()
                val ts = alloc<timespec>()
                while (true) {
                    val elapsed = start.elapsedNow()
                    if (elapsed >= totalBudget) break
                    val remainingMs = (totalBudget - elapsed).inWholeMilliseconds.coerceAtLeast(1L)
                    ts.tv_sec = remainingMs / 1_000L
                    ts.tv_nsec = (remainingMs % 1_000L) * 1_000_000L
                    val count = kevent(kq, null, 0, outEvent.ptr, 1, ts.ptr)
                    if (count < 0) {
                        if (posix_errno() == EINTR) continue
                        break
                    }
                    if (count == 0) {
                        break
                    }
                    if (isReady()) return true
                }
            }
            return isReady()
        } finally {
            close(vnodeFd)
            close(kq)
        }
    }

    internal fun buildLaunchAgentPlistXml(
        appId: String,
        targetExecutablePath: String,
        args: List<String>
    ): String {
        val label = "${sanitizeId(appId)}.serviceworker"
        val argXml = buildList {
            add(targetExecutablePath)
            addAll(args)
        }.joinToString("\n        ") { "<string>${escapeXml(it)}</string>" }
        return """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
    <key>Label</key>
    <string>${escapeXml(label)}</string>
    <key>ProgramArguments</key>
    <array>
        $argXml
    </array>
    <key>MachServices</key>
    <dict>
        <key>${escapeXml(label)}</key>
        <true/>
    </dict>
    <key>RunAtLoad</key>
    <true/>
</dict>
</plist>
"""
    }

    actual fun generateRandomHexToken(byteCount: Int): String {
        val needed = byteCount.coerceAtLeast(16)
        val out = StringBuilder(needed * 2)
        while (out.length < needed * 2) {
            val bytes = Uuid.random().toByteArray()
            for (b in bytes) {
                val v = b.toInt() and 0xFF
                out.append("0123456789abcdef"[v ushr 4])
                out.append("0123456789abcdef"[v and 0x0F])
            }
        }
        return out.substring(0, needed * 2)
    }

    actual fun sleepMillis(ms: Long) {
        if (ms > 0) {
            usleep((ms * 1000L).toUInt())
        }
    }

    actual fun resolveSiblingBinaryCommand(
        siblingBaseName: String,
        jvmMainClassFqn: String
    ): Pair<String, List<String>>? {
        val self = currentExecutablePath() ?: return null
        val dir = self.substringBeforeLast('/', "")
        if (dir.isEmpty()) return null

        val directCandidate = "$dir/$siblingBaseName"
        if (access(directCandidate, X_OK) == 0) {
            return directCandidate to emptyList()
        }

        // Main bundle (Contents/MacOS/<main>) locating helper bundle under Contents/Helpers/*.app/Contents/MacOS/<sibling>
        val parentDir = dir.substringBeforeLast('/', "")
        if (dir.endsWith("/MacOS") && parentDir.endsWith("/Contents")) {
            findExecutableInHelperBundles("$parentDir/Helpers", siblingBaseName)?.let { helperExe ->
                return helperExe to emptyList()
            }
        }

        // Helper bundle (Contents/Helpers/<AppName> Service Worker.app/Contents/MacOS/<worker>)
        // locating outer Contents/MacOS/<sibling>
        val helperAppDir = parentDir.substringBeforeLast('/', "")
        val helpersContainerDir = helperAppDir.substringBeforeLast('/', "")
        if (dir.endsWith("/MacOS") &&
            parentDir.endsWith("/Contents") &&
            helpersContainerDir.endsWith("/Contents/Helpers")
        ) {
            val outerContentsDir = helpersContainerDir.substringBeforeLast('/', "")
            val outerMainCandidate = "$outerContentsDir/MacOS/$siblingBaseName"
            if (access(outerMainCandidate, X_OK) == 0) {
                return outerMainCandidate to emptyList()
            }
        }

        return directCandidate to emptyList()
    }

    private fun findExecutableInHelperBundles(helpersDir: String, siblingBaseName: String): String? {
        val rawNames = NSFileManager.defaultManager.contentsOfDirectoryAtPath(helpersDir, error = null)
            ?: return null
        val helperBundles = rawNames.mapNotNull { it as? String }
            .filter { it.endsWith(".app") }
            .sortedWith(
                compareBy<String>(
                    { !it.endsWith(" Service Worker.app") && it != "$siblingBaseName.app" },
                    { it }
                )
            )
        for (bundleName in helperBundles) {
            val candidate = "$helpersDir/$bundleName/Contents/MacOS/$siblingBaseName"
            if (access(candidate, X_OK) == 0) {
                return candidate
            }
        }
        return null
    }

    private fun launchAgentPlistPath(appId: String): String {
        val home = resolveUserHomeDir()
            ?: error("Unable to resolve home directory for macOS LaunchAgent path")
        return "${home.trimEnd('/')}/Library/LaunchAgents/${sanitizeId(appId)}.serviceworker.plist"
    }

    private fun resolveUserHomeDir(): String? {
        getenv("HOME")?.toKString()?.takeIf { it.isNotBlank() }?.let { return it }
        val pwDir = memScoped {
            val pw = alloc<passwd>()
            val resultVar = alloc<CPointerVar<passwd>>()
            val initialSize = sysconf(_SC_GETPW_R_SIZE_MAX).let { if (it in 256L..16_384L) it.toInt() else 1024 }
            var bufSize = initialSize
            val uid = getuid()
            while (bufSize <= 65_536) {
                val buf = allocArray<ByteVar>(bufSize)
                val rc = getpwuid_r(uid, pw.ptr, buf, bufSize.convert(), resultVar.ptr)
                if (rc == 0) {
                    return@memScoped resultVar.value?.pointed?.pw_dir?.toKString()?.takeIf { it.isNotBlank() }
                }
                if (rc != ERANGE) {
                    return@memScoped null
                }
                bufSize *= 2
            }
            null
        }
        return pwDir ?: NSHomeDirectory().takeIf { it.isNotBlank() }
    }

    private fun sanitizeId(raw: String): String =
        raw.trim().ifEmpty { "com.nexustools.genericui.app" }.replace(Regex("[^A-Za-z0-9_.-]"), "_")

    private fun escapeXml(raw: String): String =
        raw.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
}
