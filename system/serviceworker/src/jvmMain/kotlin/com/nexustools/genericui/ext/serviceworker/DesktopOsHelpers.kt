package com.nexustools.genericui.ext.serviceworker

import java.io.File
import java.io.IOException
import java.net.URISyntaxException
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermission
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

internal actual object DesktopOsHelpers {

    private val secureRandom = SecureRandom()
    private val lockSync = Any()
    private val heldLocks = linkedMapOf<String, Pair<FileChannel, FileLock>>()
    private val shutdownHooks = mutableListOf<() -> Unit>()
    private var shutdownHookRegistered: Boolean = false

    @Volatile
    internal var osNameOverrideForTests: String? = null

    @Volatile
    internal var userHomeOverrideForTests: String? = null

    @Volatile
    internal var envOverrideForTests: ((String) -> String?)? = null

    @Volatile
    internal var commandExitCodeRunnerForTests: ((List<String>, Long) -> Int)? = null

    @Volatile
    internal var posixUidResolverForTests: (() -> String?)? = null

    @Volatile
    internal var systemctlCandidatesForTests: List<String>? = null

    internal fun resetOverridesForTests() {
        osNameOverrideForTests = null
        userHomeOverrideForTests = null
        envOverrideForTests = null
        commandExitCodeRunnerForTests = null
        posixUidResolverForTests = null
        systemctlCandidatesForTests = null
    }

    private fun effectiveOsName(): String =
        (osNameOverrideForTests ?: System.getProperty("os.name")).orEmpty().lowercase()

    private fun effectiveUserHome(): String =
        userHomeOverrideForTests ?: System.getProperty("user.home").orEmpty()

    private fun effectiveEnv(name: String): String? {
        val override = envOverrideForTests
        return if (override != null) override(name) else System.getenv(name)
    }

    actual fun currentExecutablePath(): String? {
        val codeSource = try {
            DesktopOsHelpers::class.java.protectionDomain?.codeSource?.location?.toURI()?.let { File(it) }
        } catch (_: URISyntaxException) {
            null
        } catch (_: SecurityException) {
            null
        }
        if (codeSource != null && codeSource.exists()) {
            return codeSource.absolutePath
        }
        return ProcessHandle.current().info().command().orElse(null)
    }

    actual fun currentProcessId(): Long =
        try {
            ProcessHandle.current().pid()
        } catch (_: UnsupportedOperationException) {
            0L
        }

    actual fun runtimeDataDirectory(appId: String): String {
        val cleanId = sanitizeId(appId)
        val os = effectiveOsName()
        val home = effectiveUserHome()
        val base = when {
            os.contains("win") -> {
                effectiveEnv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }
                    ?: File(home, "AppData/Local").absolutePath
            }
            os.contains("mac") || os.contains("darwin") -> {
                File(home, "Library/Application Support").absolutePath
            }
            else -> {
                effectiveEnv("XDG_RUNTIME_DIR")?.takeIf { it.isNotBlank() }
                    ?: effectiveEnv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() }
                    ?: File(home, ".local/share").absolutePath
            }
        }
        return File(base, cleanId).absolutePath
    }

    actual fun ensureDirectoryExists(path: String): Boolean {
        val f = File(path)
        return f.isDirectory || f.mkdirs()
    }

    actual fun atomicWriteTextFile(
        path: String,
        content: String,
        ownerOnlyPermissions: Boolean
    ): Boolean {
        return try {
            val target = File(path)
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, ".${target.name}.${System.nanoTime()}.tmp")
            tmp.writeText(content, Charsets.UTF_8)
            if (ownerOnlyPermissions) {
                try {
                    val perms = setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)
                    Files.setPosixFilePermissions(tmp.toPath(), perms)
                } catch (_: UnsupportedOperationException) {
                    // Windows/non-POSIX filesystems do not support POSIX file permissions.
                }
            }
            try {
                Files.move(
                    tmp.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: IOException) {
                Files.move(
                    tmp.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
            }
            if (ownerOnlyPermissions) {
                try {
                    val perms = setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)
                    Files.setPosixFilePermissions(target.toPath(), perms)
                } catch (_: UnsupportedOperationException) {
                    // Windows/non-POSIX filesystems do not support POSIX file permissions.
                }
            }
            true
        } catch (_: IOException) {
            false
        }
    }

    actual fun readTextFileOrNull(path: String): String? =
        try {
            val f = File(path)
            if (f.isFile) f.readText(Charsets.UTF_8) else null
        } catch (_: IOException) {
            null
        }

    actual fun deleteFileIfExists(path: String): Boolean =
        try {
            File(path).delete()
        } catch (_: SecurityException) {
            false
        }

    actual fun acquireSingleInstanceLock(lockKey: String, lockFilePath: String): Boolean {
        synchronized(lockSync) {
            if (heldLocks.containsKey(lockKey)) {
                return false
            }
            return try {
                val file = File(lockFilePath)
                file.parentFile?.mkdirs()
                val channel = FileChannel.open(
                    file.toPath(),
                    StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE
                )
                val lock = try {
                    channel.tryLock()
                } catch (_: OverlappingFileLockException) {
                    channel.close()
                    return false
                }
                if (lock == null) {
                    channel.close()
                    false
                } else {
                    heldLocks[lockKey] = channel to lock
                    true
                }
            } catch (_: Throwable) {
                false
            }
        }
    }

    actual fun releaseSingleInstanceLock(lockKey: String) {
        synchronized(lockSync) {
            val pair = heldLocks.remove(lockKey) ?: return
            try {
                pair.second.release()
            } catch (_: IOException) {
                // Lock release during teardown.
            }
            try {
                pair.first.close()
            } catch (_: IOException) {
                // Channel close during teardown.
            }
        }
    }

    actual fun releaseSingleInstanceLock() {
        synchronized(lockSync) {
            for ((channel, lock) in heldLocks.values.toList()) {
                try {
                    lock.release()
                } catch (_: IOException) {
                    // Lock release during teardown.
                }
                try {
                    channel.close()
                } catch (_: IOException) {
                    // Channel close during teardown.
                }
            }
            heldLocks.clear()
        }
    }

    actual fun registerShutdownHook(hook: () -> Unit) {
        synchronized(lockSync) {
            if (!shutdownHooks.contains(hook)) {
                shutdownHooks.add(hook)
            }
            if (!shutdownHookRegistered) {
                shutdownHookRegistered = true
                try {
                    Runtime.getRuntime().addShutdownHook(
                        Thread(
                            {
                                val hooks = synchronized(lockSync) { shutdownHooks.toList() }
                                for (entry in hooks) {
                                    entry()
                                }
                            },
                            "GenericUI-ServiceWorker-Shutdown"
                        )
                    )
                } catch (_: IllegalStateException) {
                    // JVM shutdown already in progress.
                }
            }
        }
    }

    actual fun spawnDetachedProcess(
        executablePath: String,
        args: List<String>,
        workingDir: String?
    ): Boolean {
        return try {
            val command = ArrayList<String>(1 + args.size).apply {
                add(executablePath)
                addAll(args)
            }
            val pb = ProcessBuilder(command)
            if (!workingDir.isNullOrBlank()) {
                pb.directory(File(workingDir))
            }
            val nullDevice = if (System.getProperty("os.name").orEmpty().lowercase().contains("win")) {
                File("NUL")
            } else {
                File("/dev/null")
            }
            pb.redirectInput(ProcessBuilder.Redirect.from(nullDevice))
            pb.redirectOutput(ProcessBuilder.Redirect.DISCARD)
            pb.redirectError(ProcessBuilder.Redirect.DISCARD)
            pb.start()
            true
        } catch (_: Throwable) {
            false
        }
    }

    actual fun isAutostartEnabled(appId: String, appName: String): Boolean =
        autostartTargetFile(appId, appName).isFile

    actual fun setAutostartEnabled(
        appId: String,
        appName: String,
        targetExecutablePath: String,
        args: List<String>,
        enabled: Boolean
    ): Boolean {
        val file = autostartTargetFile(appId, appName)
        if (!enabled) {
            return !file.exists() || file.delete()
        }
        return try {
            file.parentFile?.mkdirs()
            val os = effectiveOsName()
            when {
                os.contains("win") -> {
                    val bytes = WindowsShortcutWriter.buildLnkBytes(
                        targetPath = targetExecutablePath,
                        arguments = args.joinToString(" "),
                        workingDirectory = File(targetExecutablePath).parentFile?.absolutePath.orEmpty(),
                        description = appName
                    )
                    file.writeBytes(bytes)
                }
                os.contains("mac") || os.contains("darwin") -> {
                    val progArgs = buildList {
                        add(targetExecutablePath)
                        addAll(args)
                    }.joinToString("\n        ") { "<string>${escapeXml(it)}</string>" }
                    val label = "${sanitizeId(appId)}.serviceworker"
                    file.writeText(
                        """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
    <key>Label</key>
    <string>${escapeXml(label)}</string>
    <key>ProgramArguments</key>
    <array>
        $progArgs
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
""",
                        Charsets.UTF_8
                    )
                }
                else -> {
                    val execLine = buildList {
                        add(quoteDesktopExecArg(targetExecutablePath))
                        args.forEach { add(quoteDesktopExecArg(it)) }
                    }.joinToString(" ")
                    file.writeText(
                        """[Desktop Entry]
Type=Application
Version=1.0
Name=$appName
Exec=$execLine
Terminal=false
X-GNOME-Autostart-enabled=true
""",
                        Charsets.UTF_8
                    )
                }
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    actual fun generateRandomHexToken(byteCount: Int): String {
        val bytes = ByteArray(byteCount.coerceAtLeast(16))
        secureRandom.nextBytes(bytes)
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append("0123456789abcdef"[v ushr 4])
            sb.append("0123456789abcdef"[v and 0x0F])
        }
        return sb.toString()
    }

    actual fun sleepMillis(ms: Long) {
        if (ms > 0) {
            try {
                Thread.sleep(ms)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    actual fun resolveSiblingBinaryCommand(
        siblingBaseName: String,
        jvmMainClassFqn: String
    ): Pair<String, List<String>>? {
        if (jvmMainClassFqn.isBlank()) return null
        val javaHome = System.getProperty("java.home").orEmpty()
        val os = effectiveOsName()
        val javaBin = if (os.contains("win")) {
            File(javaHome, "bin/javaw.exe").takeIf { it.isFile }
                ?: File(javaHome, "bin/java.exe")
        } else {
            File(javaHome, "bin/java")
        }
        val cp = System.getProperty("java.class.path").orEmpty()
        val args = buildList {
            if (cp.isNotBlank()) {
                add("-cp")
                add(cp)
            }
            add(jvmMainClassFqn)
        }
        return javaBin.absolutePath to args
    }

    actual fun tryWakeRegisteredBackgroundService(appId: String): Boolean {
        val os = effectiveOsName()
        return when {
            os.contains("win") -> tryWakeWindowsBackgroundService(appId)
            os.contains("mac") || os.contains("darwin") -> tryWakeMacosBackgroundService(appId)
            else -> tryWakeLinuxBackgroundService(appId)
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

    internal fun findRegisteredSystemdUserUnit(
        appId: String,
        searchDirs: List<File> = defaultSystemdUserDirs()
    ): String? {
        val cleanId = sanitizeId(appId)
        val unitNames = listOf(
            "$cleanId-serviceworker.service",
            "$cleanId.serviceworker.service",
            "$cleanId.service"
        )
        for (dir in searchDirs) {
            if (!dir.isDirectory) continue
            for (unitName in unitNames) {
                if (File(dir, unitName).isFile) {
                    return unitName
                }
            }
        }
        return null
    }

    private fun defaultSystemdUserDirs(): List<File> = buildList {
        val home = effectiveUserHome()
        val configHome = effectiveEnv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
            ?: if (home.isNotBlank()) File(home, ".config").absolutePath else ""
        if (configHome.isNotBlank()) {
            add(File(configHome, "systemd/user"))
        }
        add(File("/etc/systemd/user"))
        add(File("/usr/lib/systemd/user"))
    }

    private fun tryWakeLinuxBackgroundService(appId: String): Boolean {
        val unitName = findRegisteredSystemdUserUnit(appId) ?: return false
        val candidates = systemctlCandidatesForTests ?: listOf("/usr/bin/systemctl", "/bin/systemctl")
        val systemctl = candidates
            .firstOrNull { File(it).let { f -> f.isFile && f.canExecute() } }
            ?: return false
        return runCommandExitCode(listOf(systemctl, "--user", "start", unitName)) == 0
    }

    private fun tryWakeWindowsBackgroundService(appId: String): Boolean {
        val sysRoot = (effectiveEnv("SystemRoot")?.takeIf { it.isNotBlank() } ?: "C:\\Windows")
            .trimEnd('\\', '/')
        val scExe = File("$sysRoot\\System32\\sc.exe").let { if (it.isFile) it.absolutePath else "sc.exe" }
        val schtasksExe = File("$sysRoot\\System32\\schtasks.exe").let { if (it.isFile) it.absolutePath else "schtasks.exe" }
        val candidates = serviceNameCandidates(appId)
        for (name in candidates) {
            if (runCommandExitCode(listOf(scExe, "query", name)) == 0) {
                return runCommandExitCode(listOf(scExe, "start", name)) == 0
            }
        }
        for (name in candidates) {
            if (runCommandExitCode(listOf(schtasksExe, "/Query", "/TN", name)) == 0) {
                return runCommandExitCode(listOf(schtasksExe, "/Run", "/TN", name)) == 0
            }
        }
        return false
    }

    private fun tryWakeMacosBackgroundService(appId: String): Boolean {
        val cleanId = sanitizeId(appId)
        val home = effectiveUserHome()
        val plist = File(home, "Library/LaunchAgents/$cleanId.serviceworker.plist")
        if (!plist.isFile) {
            return false
        }
        val uid = posixUidResolverForTests?.invoke() ?: resolvePosixUid() ?: return false
        val label = "$cleanId.serviceworker"
        if (runCommandExitCode(listOf("/bin/launchctl", "kickstart", "gui/$uid/$label")) == 0) {
            return true
        }
        runCommandExitCode(listOf("/bin/launchctl", "bootstrap", "gui/$uid", plist.absolutePath))
        return runCommandExitCode(listOf("/bin/launchctl", "kickstart", "gui/$uid/$label")) == 0
    }

    internal fun resolvePosixUid(): String? =
        try {
            val proc = ProcessBuilder("/usr/bin/id", "-u")
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
            val out = proc.inputStream.bufferedReader(Charsets.UTF_8).readText().trim()
            if (proc.waitFor(2L, TimeUnit.SECONDS) && proc.exitValue() == 0 && out.isNotEmpty()) out else null
        } catch (_: Throwable) {
            null
        }

    internal fun runCommandExitCode(command: List<String>, timeoutMs: Long = 2_000L): Int {
        commandExitCodeRunnerForTests?.let { return it(command, timeoutMs) }
        return try {
            val nullDevice = if (System.getProperty("os.name").orEmpty().lowercase().contains("win")) {
                File("NUL")
            } else {
                File("/dev/null")
            }
            val proc = ProcessBuilder(command)
                .redirectInput(ProcessBuilder.Redirect.from(nullDevice))
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
            if (!proc.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                proc.destroyForcibly()
                -1
            } else {
                proc.exitValue()
            }
        } catch (_: Throwable) {
            -1
        }
    }

    private fun autostartTargetFile(appId: String, appName: String): File {
        val cleanId = sanitizeId(appId)
        val cleanName = appName.trim().ifEmpty { cleanId }.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val os = effectiveOsName()
        val home = effectiveUserHome()
        return when {
            os.contains("win") -> {
                val appData = effectiveEnv("APPDATA")?.takeIf { it.isNotBlank() }
                    ?: File(home, "AppData/Roaming").absolutePath
                File(appData, "Microsoft/Windows/Start Menu/Programs/Startup/$cleanName.lnk")
            }
            os.contains("mac") || os.contains("darwin") -> {
                File(home, "Library/LaunchAgents/$cleanId.serviceworker.plist")
            }
            else -> {
                val configHome = effectiveEnv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
                    ?: File(home, ".config").absolutePath
                File(configHome, "autostart/$cleanId-serviceworker.desktop")
            }
        }
    }

    private fun sanitizeId(raw: String): String =
        raw.trim().ifEmpty { "com.nexustools.genericui.app" }.replace(Regex("[^A-Za-z0-9_.-]"), "_")

    private fun quoteDesktopExecArg(arg: String): String =
        if (arg.any { it.isWhitespace() || it == '"' }) {
            "\"${arg.replace("\"", "\\\"")}\""
        } else {
            arg
        }

    private fun escapeXml(raw: String): String =
        raw.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
}
