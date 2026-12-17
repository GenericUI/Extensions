@file:OptIn(
    kotlinx.cinterop.ExperimentalForeignApi::class,
    kotlin.uuid.ExperimentalUuidApi::class,
    kotlin.concurrent.atomics.ExperimentalAtomicApi::class
)

package com.nexustools.genericui.ext.serviceworker

import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.wcstr
import kotlinx.coroutines.CancellationException
import platform.posix.SEEK_END
import platform.posix.SEEK_SET
import platform.posix._wfopen
import platform.posix.atexit
import platform.posix.fclose
import platform.posix.fread
import platform.posix.fseek
import platform.posix.ftell
import platform.posix.fwrite
import platform.posix.getenv
import platform.posix.memset
import platform.windows.CTRL_BREAK_EVENT
import platform.windows.CTRL_CLOSE_EVENT
import platform.windows.CTRL_C_EVENT
import platform.windows.CTRL_LOGOFF_EVENT
import platform.windows.CTRL_SHUTDOWN_EVENT
import platform.windows.CloseHandle
import platform.windows.CreateDirectoryW
import platform.windows.CreateMutexW
import platform.windows.CreateProcessW
import platform.windows.DETACHED_PROCESS
import platform.windows.DeleteFileW
import platform.windows.ERROR_ALREADY_EXISTS
import platform.windows.FILE_NOTIFY_CHANGE_FILE_NAME
import platform.windows.FILE_NOTIFY_CHANGE_LAST_WRITE
import platform.windows.FILE_NOTIFY_CHANGE_SIZE
import platform.windows.FindCloseChangeNotification
import platform.windows.FindFirstChangeNotificationW
import platform.windows.FindNextChangeNotification
import platform.windows.GetCurrentProcessId
import platform.windows.GetLastError
import platform.windows.GetModuleFileNameW
import platform.windows.GetModuleHandleW
import platform.windows.GetProcAddress
import platform.windows.HANDLE
import platform.windows.INVALID_HANDLE_VALUE
import platform.windows.LoadLibraryW
import platform.windows.MAX_PATH
import platform.windows.MOVEFILE_COPY_ALLOWED
import platform.windows.MOVEFILE_REPLACE_EXISTING
import platform.windows.MoveFileExW
import platform.windows.PROCESS_INFORMATION
import platform.windows.STARTUPINFOW
import platform.windows.SetConsoleCtrlHandler
import platform.windows.Sleep
import platform.windows.WAIT_OBJECT_0
import platform.windows.WaitForSingleObject
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlin.uuid.Uuid

private val mingwAtexitShutdownHandler = staticCFunction<Unit> {
    DesktopOsHelpers.runShutdownHooks()
}

private val mingwConsoleCtrlShutdownHandler = staticCFunction { ctrlType: UInt ->
    when (ctrlType.toInt()) {
        CTRL_C_EVENT,
        CTRL_BREAK_EVENT,
        CTRL_CLOSE_EVENT,
        CTRL_LOGOFF_EVENT,
        CTRL_SHUTDOWN_EVENT -> DesktopOsHelpers.runShutdownHooks()
    }
    0
}

internal actual object DesktopOsHelpers {

    private const val CREATE_NEW_PROCESS_GROUP_FLAG: UInt = 0x00000200u
    private const val CREATE_BREAKAWAY_FROM_JOB_FLAG: UInt = 0x01000000u
    private const val CSIDL_APPDATA: Int = 0x001a
    private const val CSIDL_LOCAL_APPDATA: Int = 0x001c
    private const val SC_MANAGER_CONNECT: UInt = 0x0001u
    private const val SERVICE_START: UInt = 0x0010u
    private const val ERROR_SERVICE_ALREADY_RUNNING: UInt = 1056u

    private val locksLock = KNodePlatformLock()
    private val heldMutexHandles = linkedMapOf<String, HANDLE>()
    private val shutdownLock = KNodePlatformLock()
    private val shutdownHooksRegistered = AtomicBoolean(false)
    private val shutdownHooksExecuted = AtomicBoolean(false)
    private val shutdownHooks = mutableListOf<() -> Unit>()

    actual fun currentExecutablePath(): String? = memScoped {
        val buf = allocArray<UShortVar>(MAX_PATH * 2)
        val len = GetModuleFileNameW(null, buf, (MAX_PATH * 2).toUInt()).toInt()
        if (len > 0) buf.toKString() else null
    }

    actual fun currentProcessId(): Long = GetCurrentProcessId().toLong()

    actual fun runtimeDataDirectory(appId: String): String {
        val cleanId = sanitizeId(appId)
        val localAppData = getenv("LOCALAPPDATA")?.toKString()?.takeIf { it.isNotBlank() }
            ?: getenv("USERPROFILE")?.toKString()?.takeIf { it.isNotBlank() }?.let { "$it\\AppData\\Local" }
            ?: resolveShellFolderPath(CSIDL_LOCAL_APPDATA)
            ?: error("Unable to resolve LOCALAPPDATA or Windows shell folder for service worker runtime data")
        return "${localAppData.trimEnd('\\', '/')}\\$cleanId"
    }

    actual fun ensureDirectoryExists(path: String): Boolean {
        val normalized = path.replace('/', '\\').trimEnd('\\')
        if (normalized.isEmpty()) return false
        val parts = normalized.split('\\')
        var current = ""
        for (part in parts) {
            if (part.isEmpty()) continue
            current = if (current.isEmpty()) part else "$current\\$part"
            if (part.endsWith(':')) continue
            CreateDirectoryW(current, null)
        }
        return true
    }

    actual fun atomicWriteTextFile(
        path: String,
        content: String,
        ownerOnlyPermissions: Boolean
    ): Boolean = writeBytesAtomic(path, content.encodeToByteArray())

    actual fun readTextFileOrNull(path: String): String? = memScoped {
        val normalized = path.replace('/', '\\')
        val fp = _wfopen(normalized.wcstr, "rb".wcstr) ?: return null
        return try {
            fseek(fp, 0, SEEK_END)
            val size = ftell(fp)
            if (size <= 0) return ""
            fseek(fp, 0, SEEK_SET)
            val bytes = ByteArray(size)
            val read = bytes.usePinned { pinned ->
                fread(pinned.addressOf(0), 1u, size.convert(), fp).toInt()
            }
            if (read <= 0) "" else bytes.decodeToString(0, read)
        } finally {
            fclose(fp)
        }
    }

    actual fun deleteFileIfExists(path: String): Boolean =
        DeleteFileW(path.replace('/', '\\')) != 0

    actual fun acquireSingleInstanceLock(lockKey: String, lockFilePath: String): Boolean {
        val alreadyHeld = locksLock.withLock { heldMutexHandles.containsKey(lockKey) }
        if (alreadyHeld) {
            return false
        }
        val mutexName = "Local\\$lockKey"
        val handle = CreateMutexW(null, 0, mutexName) ?: return false
        if (GetLastError().toInt() == ERROR_ALREADY_EXISTS) {
            CloseHandle(handle)
            return false
        }
        val stored = locksLock.withLock {
            if (heldMutexHandles.containsKey(lockKey)) {
                false
            } else {
                heldMutexHandles[lockKey] = handle
                true
            }
        }
        if (!stored) {
            CloseHandle(handle)
            return false
        }
        return true
    }

    actual fun releaseSingleInstanceLock(lockKey: String) {
        val h = locksLock.withLock { heldMutexHandles.remove(lockKey) } ?: return
        CloseHandle(h)
    }

    actual fun releaseSingleInstanceLock() {
        val handles = locksLock.withLock {
            val copy = heldMutexHandles.values.toList()
            heldMutexHandles.clear()
            copy
        }
        for (h in handles) {
            CloseHandle(h)
        }
    }

    actual fun registerShutdownHook(hook: () -> Unit) {
        shutdownLock.withLock {
            if (!shutdownHooks.contains(hook)) {
                shutdownHooks.add(hook)
            }
        }
        if (shutdownHooksRegistered.compareAndSet(expectedValue = false, newValue = true)) {
            atexit(mingwAtexitShutdownHandler)
            SetConsoleCtrlHandler(mingwConsoleCtrlShutdownHandler, 1)
        }
    }

    internal fun runShutdownHooks() {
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
    ): Boolean = memScoped {
        val exeWin = executablePath.replace('/', '\\')
        val cmdLine = buildString {
            append('"').append(exeWin).append('"')
            for (arg in args) {
                append(' ')
                if (arg.any { it.isWhitespace() || it == '"' }) {
                    append('"').append(arg.replace("\"", "\\\"")).append('"')
                } else {
                    append(arg)
                }
            }
        }
        val winWorkingDir = workingDir?.replace('/', '\\')
        val si = alloc<STARTUPINFOW>()
        val pi = alloc<PROCESS_INFORMATION>()
        val creationFlagAttempts = listOf(
            DETACHED_PROCESS.toUInt() or CREATE_NEW_PROCESS_GROUP_FLAG or CREATE_BREAKAWAY_FROM_JOB_FLAG,
            DETACHED_PROCESS.toUInt() or CREATE_NEW_PROCESS_GROUP_FLAG
        )
        for (creationFlags in creationFlagAttempts) {
            memset(si.ptr, 0, sizeOf<STARTUPINFOW>().convert())
            si.cb = sizeOf<STARTUPINFOW>().toUInt()
            memset(pi.ptr, 0, sizeOf<PROCESS_INFORMATION>().convert())
            // CreateProcessW mutates lpCommandLine in place, so allocate a fresh mutable buffer per attempt.
            val cmdBuf = cmdLine.wcstr.getPointer(this)
            val ok = CreateProcessW(
                null,
                cmdBuf,
                null,
                null,
                0,
                creationFlags,
                null,
                winWorkingDir,
                si.ptr,
                pi.ptr
            ) != 0
            if (ok) {
                pi.hProcess?.let { CloseHandle(it) }
                pi.hThread?.let { CloseHandle(it) }
                return@memScoped true
            }
        }
        false
    }

    actual fun isAutostartEnabled(appId: String, appName: String): Boolean = memScoped {
        val path = autostartLnkPath(appId, appName)
        val fp = _wfopen(path.wcstr, "rb".wcstr) ?: return false
        fclose(fp)
        return true
    }

    actual fun setAutostartEnabled(
        appId: String,
        appName: String,
        targetExecutablePath: String,
        args: List<String>,
        enabled: Boolean
    ): Boolean {
        val path = autostartLnkPath(appId, appName)
        if (!enabled) {
            DeleteFileW(path)
            return true
        }
        val exeWin = targetExecutablePath.replace('/', '\\')
        val workDir = exeWin.substringBeforeLast('\\', "")
        val lnkBytes = WindowsShortcutWriter.buildLnkBytes(
            targetPath = exeWin,
            arguments = args.joinToString(" "),
            workingDirectory = workDir,
            description = appName
        )
        return writeBytesAtomic(path, lnkBytes)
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
            Sleep(ms.toUInt())
        }
    }

    actual fun resolveSiblingBinaryCommand(
        siblingBaseName: String,
        jvmMainClassFqn: String
    ): Pair<String, List<String>>? {
        val self = currentExecutablePath() ?: return null
        val dir = self.replace('/', '\\').substringBeforeLast('\\', "")
        if (dir.isEmpty()) return null
        val candidate = "$dir\\$siblingBaseName.exe"
        return candidate to emptyList()
    }

    actual fun tryWakeRegisteredBackgroundService(appId: String): Boolean = memScoped {
        val advapi = GetModuleHandleW("advapi32.dll") ?: LoadLibraryW("advapi32.dll") ?: return@memScoped false
        val fnOpenScm = GetProcAddress(advapi, "OpenSCManagerW")
            ?.reinterpret<CFunction<(CPointer<UShortVar>?, CPointer<UShortVar>?, UInt) -> COpaquePointer?>>()
            ?: return@memScoped false
        val fnOpenService = GetProcAddress(advapi, "OpenServiceW")
            ?.reinterpret<CFunction<(COpaquePointer?, CPointer<UShortVar>?, UInt) -> COpaquePointer?>>()
            ?: return@memScoped false
        val fnStartService = GetProcAddress(advapi, "StartServiceW")
            ?.reinterpret<CFunction<(COpaquePointer?, UInt, COpaquePointer?) -> Int>>()
            ?: return@memScoped false
        val fnCloseServiceHandle = GetProcAddress(advapi, "CloseServiceHandle")
            ?.reinterpret<CFunction<(COpaquePointer?) -> Int>>()
            ?: return@memScoped false

        val scm = fnOpenScm(null, null, SC_MANAGER_CONNECT) ?: return@memScoped false
        try {
            for (name in serviceNameCandidates(appId)) {
                val svc = fnOpenService(scm, name.wcstr.ptr, SERVICE_START) ?: continue
                try {
                    if (fnStartService(svc, 0u, null) != 0) {
                        return@memScoped true
                    }
                    if (GetLastError() == ERROR_SERVICE_ALREADY_RUNNING) {
                        return@memScoped true
                    }
                } finally {
                    fnCloseServiceHandle(svc)
                }
            }
            false
        } finally {
            fnCloseServiceHandle(scm)
        }
    }

    actual fun waitForEndpointReady(
        endpointPath: String,
        timeoutMs: Long,
        isReady: () -> Boolean
    ): Boolean {
        if (isReady()) return true
        if (timeoutMs <= 0L) return false

        val normalized = endpointPath.replace('/', '\\')
        val parentDir = normalized.substringBeforeLast('\\', "").ifEmpty { "." }
        ensureDirectoryExists(parentDir)

        val notifyFilter = (FILE_NOTIFY_CHANGE_FILE_NAME or FILE_NOTIFY_CHANGE_SIZE or FILE_NOTIFY_CHANGE_LAST_WRITE).toUInt()
        val changeHandle = FindFirstChangeNotificationW(parentDir, 0, notifyFilter)
        if (changeHandle == null || changeHandle == INVALID_HANDLE_VALUE) {
            return isReady()
        }
        try {
            if (isReady()) return true
            val start = TimeSource.Monotonic.markNow()
            val totalBudget = timeoutMs.milliseconds
            while (true) {
                val elapsed = start.elapsedNow()
                if (elapsed >= totalBudget) break
                val remainingMs = (totalBudget - elapsed).inWholeMilliseconds.coerceAtLeast(1L)
                val waitRes = WaitForSingleObject(changeHandle, remainingMs.toUInt())
                if (waitRes != WAIT_OBJECT_0.toUInt()) {
                    break
                }
                if (isReady()) return true
                if (FindNextChangeNotification(changeHandle) == 0) {
                    break
                }
            }
            return isReady()
        } finally {
            FindCloseChangeNotification(changeHandle)
        }
    }

    internal fun serviceNameCandidates(appId: String): List<String> {
        val cleanId = sanitizeId(appId)
        return listOf(
            "$cleanId.serviceworker",
            "$cleanId-serviceworker",
            cleanId
        ).distinct()
    }

    private fun resolveShellFolderPath(csidl: Int): String? = memScoped {
        val shell32 = GetModuleHandleW("shell32.dll") ?: LoadLibraryW("shell32.dll") ?: return@memScoped null
        val fnSHGetFolderPathW = GetProcAddress(shell32, "SHGetFolderPathW")
            ?.reinterpret<CFunction<(COpaquePointer?, Int, COpaquePointer?, UInt, CPointer<UShortVar>) -> Int>>()
            ?: return@memScoped null
        val buf = allocArray<UShortVar>(MAX_PATH + 1)
        if (fnSHGetFolderPathW(null, csidl, null, 0u, buf) == 0) {
            buf.toKString().takeIf { it.isNotBlank() }
        } else {
            null
        }
    }

    private fun writeBytesAtomic(path: String, bytes: ByteArray): Boolean = memScoped {
        val normalized = path.replace('/', '\\')
        val parent = normalized.substringBeforeLast('\\', "")
        if (parent.isNotEmpty()) {
            ensureDirectoryExists(parent)
        }
        val tmp = "$normalized.${currentProcessId()}.tmp"
        val fp = _wfopen(tmp.wcstr, "wb".wcstr) ?: return false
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
            DeleteFileW(tmp)
            return false
        }
        return MoveFileExW(tmp, normalized, (MOVEFILE_REPLACE_EXISTING or MOVEFILE_COPY_ALLOWED).toUInt()) != 0
    }

    private fun autostartLnkPath(appId: String, appName: String): String {
        val cleanName = appName.trim().ifEmpty { sanitizeId(appId) }
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val appData = getenv("APPDATA")?.toKString()?.takeIf { it.isNotBlank() }
            ?: getenv("USERPROFILE")?.toKString()?.takeIf { it.isNotBlank() }?.let { "$it\\AppData\\Roaming" }
            ?: resolveShellFolderPath(CSIDL_APPDATA)
            ?: error("Unable to resolve APPDATA or Windows shell folder for autostart shortcut")
        return "${appData.trimEnd('\\', '/')}\\Microsoft\\Windows\\Start Menu\\Programs\\Startup\\$cleanName.lnk"
    }

    private fun sanitizeId(raw: String): String =
        raw.trim().ifEmpty { "com.nexustools.genericui.app" }.replace(Regex("[^A-Za-z0-9_.-]"), "_")
}
