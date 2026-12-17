@file:OptIn(
    kotlinx.cinterop.ExperimentalForeignApi::class,
    kotlin.uuid.ExperimentalUuidApi::class,
    kotlin.concurrent.atomics.ExperimentalAtomicApi::class
)

package com.nexustools.genericui.ext.serviceworker

import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.cstr
import kotlinx.cinterop.get
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.plus
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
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
import platform.linux.IN_CLOSE_WRITE
import platform.linux.IN_CREATE
import platform.linux.IN_MODIFY
import platform.linux.IN_MOVED_TO
import platform.linux.LOCK_EX
import platform.linux.LOCK_NB
import platform.linux.flock
import platform.linux.inotify_add_watch
import platform.linux.inotify_event
import platform.linux.inotify_init1
import platform.posix.EINTR
import platform.posix.ERANGE
import platform.posix.FD_CLOEXEC
import platform.posix.F_GETFD
import platform.posix.F_GETFL
import platform.posix.F_OK
import platform.posix.F_SETFD
import platform.posix.F_SETFL
import platform.posix.O_CREAT
import platform.posix.O_NONBLOCK
import platform.posix.O_RDWR
import platform.posix.POLLIN
import platform.posix.RTLD_GLOBAL
import platform.posix.RTLD_NOW
import platform.posix.SEEK_END
import platform.posix.SEEK_SET
import platform.posix.SIGINT
import platform.posix.SIGTERM
import platform.posix.SIG_DFL
import platform.posix.SIG_IGN
import platform.posix.S_IRUSR
import platform.posix.S_IWUSR
import platform.posix._SC_GETPW_R_SIZE_MAX
import platform.posix._exit
import platform.posix.access
import platform.posix.atexit
import platform.posix.chdir
import platform.posix.chmod
import platform.posix.close
import platform.posix.dlopen
import platform.posix.dlsym
import platform.posix.dup2
import platform.posix.execv
import platform.posix.fclose
import platform.posix.fcntl
import platform.posix.fopen
import platform.posix.fork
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
import platform.posix.poll
import platform.posix.pollfd
import platform.posix.posix_errno
import platform.posix.raise
import platform.posix.read
import platform.posix.readlink
import platform.posix.rename
import platform.posix.setsid
import platform.posix.signal
import platform.posix.sysconf
import platform.posix.unlink
import platform.posix.usleep
import platform.posix.waitpid
import platform.posix.write
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicInt
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlin.uuid.Uuid

// Async-signal-safe self-pipe state: only async-signal-safe write() with pre-allocated static bytes runs in signal context.
private val linuxSignalPipeWriteFd = AtomicInt(-1)
private val linuxSigTermByte = nativeHeap.alloc<ByteVar>().apply { value = SIGTERM.toByte() }.ptr
private val linuxSigIntByte = nativeHeap.alloc<ByteVar>().apply { value = SIGINT.toByte() }.ptr
private val linuxSigDefaultByte = nativeHeap.alloc<ByteVar>().apply { value = SIGTERM.toByte() }.ptr

private val linuxAtexitShutdownHandler = staticCFunction<Unit> {
    DesktopOsHelpers.runShutdownHooks()
}

private val linuxSignalShutdownHandler = staticCFunction { sig: Int ->
    val fd = linuxSignalPipeWriteFd.load()
    if (fd >= 0) {
        val ptr = when (sig) {
            SIGTERM -> linuxSigTermByte
            SIGINT -> linuxSigIntByte
            else -> linuxSigDefaultByte
        }
        write(fd, ptr, 1u)
    }
}

internal actual object DesktopOsHelpers {

    private val locksLock = KNodePlatformLock()
    private val heldLockFds = linkedMapOf<String, Int>()
    private val heldLockPaths = linkedMapOf<String, String>()
    private val shutdownLock = KNodePlatformLock()
    private val signalPipeLock = KNodePlatformLock()
    private val shutdownScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var signalPipeReadFd: Int = -1
    private val shutdownHooksRegistered = AtomicBoolean(false)
    private val shutdownHooksExecuted = AtomicBoolean(false)
    private val shutdownHooks = mutableListOf<() -> Unit>()

    actual fun currentExecutablePath(): String? = memScoped {
        val buf = allocArray<ByteVar>(4096)
        val n = readlink("/proc/self/exe", buf, 4095u).toInt()
        if (n > 0) {
            buf[n] = 0
            buf.toKString()
        } else {
            null
        }
    }

    actual fun currentProcessId(): Long = getpid().toLong()

    actual fun runtimeDataDirectory(appId: String): String {
        val base = getenv("XDG_RUNTIME_DIR")?.toKString()?.takeIf { it.isNotBlank() }
            ?: getenv("XDG_DATA_HOME")?.toKString()?.takeIf { it.isNotBlank() }
            ?: resolveUserHomeDir()?.let { "${it.trimEnd('/')}/.local/share" }
            ?: error("Unable to resolve XDG runtime, XDG data, or home directory for service worker runtime data")
        return "${base.trimEnd('/')}/${sanitizeId(appId)}"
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
        val alreadyHeld = locksLock.withLock {
            heldLockFds.containsKey(lockKey) || heldLockPaths.containsValue(lockFilePath)
        }
        if (alreadyHeld) {
            return false
        }
        val parent = lockFilePath.substringBeforeLast('/', "")
        if (parent.isNotEmpty()) {
            ensureDirectoryExists(parent)
        }
        val fd = open(lockFilePath, O_CREAT or O_RDWR, S_IRUSR or S_IWUSR)
        if (fd < 0) return false
        setCloseOnExec(fd)
        val lockOk = flock(fd, LOCK_EX or LOCK_NB) == 0
        if (!lockOk) {
            close(fd)
            return false
        }
        val stored = locksLock.withLock {
            if (heldLockFds.containsKey(lockKey) || heldLockPaths.containsValue(lockFilePath)) {
                false
            } else {
                heldLockFds[lockKey] = fd
                heldLockPaths[lockKey] = lockFilePath
                true
            }
        }
        if (!stored) {
            close(fd)
            return false
        }
        return true
    }

    actual fun releaseSingleInstanceLock(lockKey: String) {
        val fd = locksLock.withLock {
            heldLockPaths.remove(lockKey)
            heldLockFds.remove(lockKey)
        } ?: return
        if (fd >= 0) {
            close(fd)
        }
    }

    actual fun releaseSingleInstanceLock() {
        val fds = locksLock.withLock {
            val copy = heldLockFds.values.toList()
            heldLockFds.clear()
            heldLockPaths.clear()
            copy
        }
        for (fd in fds) {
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
            atexit(linuxAtexitShutdownHandler)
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
            linuxSignalPipeWriteFd.store(writeFd)
        }
        shutdownScope.launch {
            awaitTerminationSignalPipe(readFd)
        }
        val prevSigTerm = signal(SIGTERM, linuxSignalShutdownHandler)
        if (prevSigTerm == SIG_IGN) {
            signal(SIGTERM, SIG_IGN)
        }
        val prevSigInt = signal(SIGINT, linuxSignalShutdownHandler)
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
            val writeFd = linuxSignalPipeWriteFd.exchange(-1)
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
        val pid = fork()
        if (pid < 0) return false
        if (pid == 0) {
            setsid()
            val grandchild = fork()
            if (grandchild < 0) {
                _exit(1)
            }
            if (grandchild > 0) {
                _exit(0)
            }
            if (!workingDir.isNullOrBlank()) {
                chdir(workingDir)
            }
            val devNull = open("/dev/null", O_RDWR)
            if (devNull >= 0) {
                dup2(devNull, 0)
                dup2(devNull, 1)
                dup2(devNull, 2)
                if (devNull > 2) {
                    close(devNull)
                }
            }
            memScoped {
                val argv = allocArray<kotlinx.cinterop.CPointerVar<ByteVar>>(args.size + 2)
                argv[0] = executablePath.cstr.getPointer(this)
                for (i in args.indices) {
                    argv[i + 1] = args[i].cstr.getPointer(this)
                }
                argv[args.size + 1] = null
                execv(executablePath, argv)
            }
            _exit(127)
        }
        // Reap the short-lived intermediate fork child immediately so no zombie entry persists.
        memScoped {
            val statusVar = alloc<IntVar>()
            while (waitpid(pid, statusVar.ptr, 0) < 0 && posix_errno() == EINTR) {
                // Retry interrupted waitpid.
            }
        }
        return true
    }

    actual fun isAutostartEnabled(appId: String, appName: String): Boolean =
        access(desktopEntryPath(appId), F_OK) == 0

    actual fun setAutostartEnabled(
        appId: String,
        appName: String,
        targetExecutablePath: String,
        args: List<String>,
        enabled: Boolean
    ): Boolean {
        val path = desktopEntryPath(appId)
        if (!enabled) {
            unlink(path)
            return true
        }
        val execLine = buildList {
            add(quoteDesktopArg(targetExecutablePath))
            args.forEach { add(quoteDesktopArg(it)) }
        }.joinToString(" ")
        val desktopEntry = """[Desktop Entry]
Type=Application
Version=1.0
Name=$appName
Exec=$execLine
Terminal=false
X-GNOME-Autostart-enabled=true
"""
        return atomicWriteTextFile(path, desktopEntry, ownerOnlyPermissions = false)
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
        val isKdeSelf = self.endsWith("-kde") || self.endsWith("-kde.kexe")
        val isGtkSelf = self.endsWith("-gtk") || self.endsWith("-gtk.kexe")
        val candidates = buildList {
            add("$dir/$siblingBaseName")
            add("$dir/$siblingBaseName.kexe")
            if (isKdeSelf) {
                add("$dir/$siblingBaseName-kde")
                add("$dir/$siblingBaseName-kde.kexe")
            } else if (isGtkSelf) {
                add("$dir/$siblingBaseName-gtk")
                add("$dir/$siblingBaseName-gtk.kexe")
            }
            add("$dir/$siblingBaseName-gtk")
            add("$dir/$siblingBaseName-gtk.kexe")
            add("$dir/$siblingBaseName-kde")
            add("$dir/$siblingBaseName-kde.kexe")
        }.distinct()
        val resolved = candidates.firstOrNull { access(it, F_OK) == 0 } ?: "$dir/$siblingBaseName"
        return resolved to emptyList()
    }

    actual fun tryWakeRegisteredBackgroundService(appId: String): Boolean {
        val unitName = findRegisteredSystemdUserUnit(appId) ?: return false
        return SystemdDbusWakeBridge.startUserUnit(unitName)
    }

    actual fun waitForEndpointReady(
        endpointPath: String,
        timeoutMs: Long,
        isReady: () -> Boolean
    ): Boolean {
        if (isReady()) return true
        if (timeoutMs <= 0L) return false

        val parentDir = endpointPath.substringBeforeLast('/', "").ifEmpty { "." }
        ensureDirectoryExists(parentDir)

        val inotifyFd = inotify_init1(0x80000 /* IN_CLOEXEC */)
        if (inotifyFd < 0) {
            return isReady()
        }
        try {
            val watchMask = (IN_CREATE or IN_MOVED_TO or IN_MODIFY or IN_CLOSE_WRITE).toUInt()
            val wd = inotify_add_watch(inotifyFd, parentDir, watchMask)
            if (wd < 0) {
                return isReady()
            }
            if (isReady()) return true

            val start = TimeSource.Monotonic.markNow()
            val totalBudget = timeoutMs.milliseconds
            memScoped {
                val pfd = alloc<pollfd>()
                val buf = allocArray<ByteVar>(4096)
                while (true) {
                    val elapsed = start.elapsedNow()
                    if (elapsed >= totalBudget) break
                    val remainingMs = (totalBudget - elapsed).inWholeMilliseconds.coerceAtLeast(1L)
                    pfd.fd = inotifyFd
                    pfd.events = POLLIN.toShort()
                    pfd.revents = 0
                    val ready = poll(pfd.ptr, 1u, remainingMs.toInt())
                    if (ready < 0) {
                        if (posix_errno() == EINTR) continue
                        break
                    }
                    if (ready == 0) {
                        break
                    }
                    if ((pfd.revents.toInt() and POLLIN) != 0) {
                        // Drain queued inotify events before probing the endpoint descriptor.
                        read(inotifyFd, buf, 4096u)
                    }
                    if (isReady()) return true
                }
            }
            return isReady()
        } finally {
            close(inotifyFd)
        }
    }

    internal fun findRegisteredSystemdUserUnit(
        appId: String,
        searchDirs: List<String> = systemdUserUnitDirs()
    ): String? {
        val cleanId = sanitizeId(appId)
        val unitNames = listOf(
            "$cleanId-serviceworker.service",
            "$cleanId.serviceworker.service",
            "$cleanId.service"
        )
        for (dir in searchDirs) {
            val cleanDir = dir.trimEnd('/')
            if (cleanDir.isEmpty()) continue
            for (unitName in unitNames) {
                if (access("$cleanDir/$unitName", F_OK) == 0) {
                    return unitName
                }
            }
        }
        return null
    }

    private fun systemdUserUnitDirs(): List<String> = buildList {
        val configHome = getenv("XDG_CONFIG_HOME")?.toKString()?.takeIf { it.isNotBlank() }
            ?: resolveUserHomeDir()?.let { "${it.trimEnd('/')}/.config" }
        if (configHome != null) {
            add("${configHome.trimEnd('/')}/systemd/user")
        }
        add("/etc/systemd/user")
        add("/usr/lib/systemd/user")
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

    private fun desktopEntryPath(appId: String): String {
        val configHome = getenv("XDG_CONFIG_HOME")?.toKString()?.takeIf { it.isNotBlank() }
            ?: resolveUserHomeDir()?.let { "${it.trimEnd('/')}/.config" }
            ?: error("Unable to resolve XDG config or home directory for autostart desktop entry")
        return "${configHome.trimEnd('/')}/autostart/${sanitizeId(appId)}-serviceworker.desktop"
    }

    private fun resolveUserHomeDir(): String? {
        getenv("HOME")?.toKString()?.takeIf { it.isNotBlank() }?.let { return it }
        return memScoped {
            val pw = alloc<passwd>()
            val resultVar = alloc<CPointerVar<passwd>>()
            val initialSize = sysconf(_SC_GETPW_R_SIZE_MAX).let { if (it in 256L..16_384L) it.toInt() else 1024 }
            var bufSize = initialSize
            val uid = getuid()
            while (bufSize <= 65_536) {
                val buf = allocArray<ByteVar>(bufSize)
                val rc = getpwuid_r(uid, pw.ptr, buf, bufSize.convert(), resultVar.ptr)
                if (rc == 0) {
                    val dir = resultVar.value?.pointed?.pw_dir?.toKString()?.takeIf { it.isNotBlank() }
                    return@memScoped dir
                }
                if (rc != ERANGE) {
                    return@memScoped null
                }
                bufSize *= 2
            }
            null
        }
    }

    private fun sanitizeId(raw: String): String =
        raw.trim().ifEmpty { "com.nexustools.genericui.app" }.replace(Regex("[^A-Za-z0-9_.-]"), "_")

    private fun quoteDesktopArg(arg: String): String =
        if (arg.any { it.isWhitespace() || it == '"' }) {
            "\"${arg.replace("\"", "\\\"")}\""
        } else {
            arg
        }
}

private object SystemdDbusWakeBridge {
    private const val G_BUS_TYPE_SESSION = 2
    private const val G_DBUS_CALL_FLAGS_NONE = 0

    private val lock = KNodePlatformLock()
    private var loaded = false
    private var available = false

    private var fnErrorFree: CPointer<CFunction<(COpaquePointer?) -> Unit>>? = null
    private var fnObjectUnref: CPointer<CFunction<(COpaquePointer?) -> Unit>>? = null
    private var fnBusGetSync: CPointer<CFunction<(Int, COpaquePointer?, CPointer<COpaquePointerVar>?) -> COpaquePointer?>>? = null
    private var fnDbusCallSync: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>?, CPointer<ByteVar>?, CPointer<ByteVar>?, CPointer<ByteVar>?, COpaquePointer?, COpaquePointer?, Int, Int, COpaquePointer?, CPointer<COpaquePointerVar>?) -> COpaquePointer?>>? = null
    private var fnVariantNewString: CPointer<CFunction<(CPointer<ByteVar>?) -> COpaquePointer?>>? = null
    private var fnVariantNewTuple: CPointer<CFunction<(CPointer<COpaquePointerVar>?, ULong) -> COpaquePointer?>>? = null
    private var fnVariantUnref: CPointer<CFunction<(COpaquePointer?) -> Unit>>? = null

    private fun openFirst(vararg names: String): COpaquePointer? {
        for (name in names) {
            val handle = dlopen(name, RTLD_NOW or RTLD_GLOBAL)
            if (handle != null) return handle
        }
        return null
    }

    private fun ensureLoaded(): Boolean = lock.withLock {
        if (loaded) return available
        loaded = true
        val glib = openFirst("libglib-2.0.so.0", "libglib-2.0.so")
        val gobject = openFirst("libgobject-2.0.so.0", "libgobject-2.0.so")
        val gio = openFirst("libgio-2.0.so.0", "libgio-2.0.so")
        if (glib != null) {
            fnErrorFree = dlsym(glib, "g_error_free")?.reinterpret()
            fnVariantNewString = dlsym(glib, "g_variant_new_string")?.reinterpret()
            fnVariantNewTuple = dlsym(glib, "g_variant_new_tuple")?.reinterpret()
            fnVariantUnref = dlsym(glib, "g_variant_unref")?.reinterpret()
        }
        if (gobject != null) {
            fnObjectUnref = dlsym(gobject, "g_object_unref")?.reinterpret()
        }
        if (gio != null) {
            fnBusGetSync = dlsym(gio, "g_bus_get_sync")?.reinterpret()
            fnDbusCallSync = dlsym(gio, "g_dbus_connection_call_sync")?.reinterpret()
        }
        available = fnBusGetSync != null &&
            fnDbusCallSync != null &&
            fnVariantNewString != null &&
            fnVariantNewTuple != null &&
            fnVariantUnref != null &&
            fnObjectUnref != null
        available
    }

    fun startUserUnit(unitName: String): Boolean = memScoped {
        if (!ensureLoaded()) return@memScoped false
        val busErr = alloc<COpaquePointerVar>().apply { value = null }
        val bus = fnBusGetSync?.invoke(G_BUS_TYPE_SESSION, null, busErr.ptr)
        busErr.value?.let { fnErrorFree?.invoke(it) }
        if (bus == null) return@memScoped false
        try {
            val unitVariant = fnVariantNewString?.invoke(unitName.cstr.ptr) ?: return@memScoped false
            val modeVariant = fnVariantNewString?.invoke("replace".cstr.ptr) ?: run {
                fnVariantUnref?.invoke(unitVariant)
                return@memScoped false
            }
            val tupleItems = allocArray<COpaquePointerVar>(2)
            tupleItems[0] = unitVariant
            tupleItems[1] = modeVariant
            val params = fnVariantNewTuple?.invoke(tupleItems, 2u) ?: run {
                fnVariantUnref?.invoke(unitVariant)
                fnVariantUnref?.invoke(modeVariant)
                return@memScoped false
            }
            val callErr = alloc<COpaquePointerVar>().apply { value = null }
            val result = fnDbusCallSync?.invoke(
                bus,
                "org.freedesktop.systemd1".cstr.ptr,
                "/org/freedesktop/systemd1".cstr.ptr,
                "org.freedesktop.systemd1.Manager".cstr.ptr,
                "StartUnit".cstr.ptr,
                params,
                null,
                G_DBUS_CALL_FLAGS_NONE,
                2_000,
                null,
                callErr.ptr
            )
            val errPtr = callErr.value
            if (errPtr != null) {
                fnErrorFree?.invoke(errPtr)
            }
            if (result != null) {
                fnVariantUnref?.invoke(result)
                true
            } else {
                false
            }
        } finally {
            fnObjectUnref?.invoke(bus)
        }
    }
}
