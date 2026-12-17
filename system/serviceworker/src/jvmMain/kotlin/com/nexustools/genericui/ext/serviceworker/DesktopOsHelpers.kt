package com.nexustools.genericui.ext.serviceworker

import java.io.File
import java.io.IOException
import java.net.URISyntaxException
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.StandardWatchEventKinds
import java.nio.file.attribute.PosixFilePermission
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

internal actual object DesktopOsHelpers {

    private val secureRandom = SecureRandom()
    private val lockSync = Any()
    private val heldLocks = linkedMapOf<String, Pair<FileChannel, FileLock>>()
    private val shutdownHooks = mutableListOf<() -> Unit>()
    private var shutdownHookRegistered: Boolean = false

    private fun hostOsName(): String =
        System.getProperty("os.name").orEmpty().lowercase()

    private fun hostUserHome(): String =
        System.getProperty("user.home").orEmpty()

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

    actual fun runtimeDataDirectory(appId: String): String =
        runtimeDataDirectoryFor(
            appId = appId,
            osName = hostOsName(),
            userHome = hostUserHome(),
            env = System::getenv
        )

    internal fun runtimeDataDirectoryFor(
        appId: String,
        osName: String,
        userHome: String,
        env: (String) -> String?
    ): String {
        val cleanId = sanitizeId(appId)
        val os = osName.lowercase()
        val base = when {
            os.contains("win") -> {
                env("LOCALAPPDATA")?.takeIf { it.isNotBlank() }
                    ?: File(userHome, "AppData/Local").absolutePath
            }
            os.contains("mac") || os.contains("darwin") -> {
                File(userHome, "Library/Application Support").absolutePath
            }
            else -> {
                env("XDG_RUNTIME_DIR")?.takeIf { it.isNotBlank() }
                    ?: env("XDG_DATA_HOME")?.takeIf { it.isNotBlank() }
                    ?: File(userHome, ".local/share").absolutePath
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
            } catch (_: IOException) {
                false
            } catch (_: SecurityException) {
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
            val nullDevice = if (hostOsName().contains("win")) {
                File("NUL")
            } else {
                File("/dev/null")
            }
            pb.redirectInput(ProcessBuilder.Redirect.from(nullDevice))
            pb.redirectOutput(ProcessBuilder.Redirect.DISCARD)
            pb.redirectError(ProcessBuilder.Redirect.DISCARD)
            pb.start()
            true
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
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
    ): Boolean = writeAutostartConfigFor(
        file = autostartTargetFile(appId, appName),
        osName = hostOsName(),
        appId = appId,
        appName = appName,
        targetExecutablePath = targetExecutablePath,
        args = args,
        enabled = enabled
    )

    internal fun writeAutostartConfigFor(
        file: File,
        osName: String,
        appId: String,
        appName: String,
        targetExecutablePath: String,
        args: List<String>,
        enabled: Boolean
    ): Boolean {
        if (!enabled) {
            return !file.exists() || file.delete()
        }
        return try {
            file.parentFile?.mkdirs()
            val os = osName.lowercase()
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
                    file.writeText(
                        buildLaunchAgentPlistXml(appId, targetExecutablePath, args),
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
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    internal fun buildLaunchAgentPlistXml(
        appId: String,
        targetExecutablePath: String,
        args: List<String>
    ): String {
        val progArgs = buildList {
            add(targetExecutablePath)
            addAll(args)
        }.joinToString("\n        ") { "<string>${escapeXml(it)}</string>" }
        val label = "${sanitizeId(appId)}.serviceworker"
        return """<?xml version="1.0" encoding="UTF-8"?>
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
"""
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
        val os = hostOsName()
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

    actual fun tryWakeRegisteredBackgroundService(appId: String): Boolean =
        // JVM host does not shell out to external OS service CLI tools; caller falls back to direct sibling launch.
        false

    actual fun waitForEndpointReady(
        endpointPath: String,
        timeoutMs: Long,
        isReady: () -> Boolean
    ): Boolean {
        if (isReady()) return true
        if (timeoutMs <= 0L) return false

        val targetFile = File(endpointPath)
        val parentDir = targetFile.parentFile ?: File(".")
        parentDir.mkdirs()

        val watchService = try {
            FileSystems.getDefault().newWatchService()
        } catch (_: IOException) {
            return isReady()
        } catch (_: UnsupportedOperationException) {
            return isReady()
        }
        return try {
            parentDir.toPath().register(
                watchService,
                StandardWatchEventKinds.ENTRY_CREATE,
                StandardWatchEventKinds.ENTRY_MODIFY
            )
            if (isReady()) return true

            val start = TimeSource.Monotonic.markNow()
            val totalBudget = timeoutMs.milliseconds
            while (true) {
                val elapsed = start.elapsedNow()
                if (elapsed >= totalBudget) break
                val remainingMs = (totalBudget - elapsed).inWholeMilliseconds.coerceAtLeast(1L)
                val key = try {
                    watchService.poll(remainingMs, TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                } ?: break
                key.pollEvents()
                key.reset()
                if (isReady()) return true
            }
            isReady()
        } catch (_: IOException) {
            isReady()
        } finally {
            try {
                watchService.close()
            } catch (_: IOException) {
                // Closing watch service on exit.
            }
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
        val home = hostUserHome()
        val configHome = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
            ?: if (home.isNotBlank()) File(home, ".config").absolutePath else ""
        if (configHome.isNotBlank()) {
            add(File(configHome, "systemd/user"))
        }
        add(File("/etc/systemd/user"))
        add(File("/usr/lib/systemd/user"))
    }

    private fun autostartTargetFile(appId: String, appName: String): File =
        autostartTargetFileFor(
            appId = appId,
            appName = appName,
            osName = hostOsName(),
            userHome = hostUserHome(),
            env = System::getenv
        )

    internal fun autostartTargetFileFor(
        appId: String,
        appName: String,
        osName: String,
        userHome: String,
        env: (String) -> String?
    ): File {
        val cleanId = sanitizeId(appId)
        val cleanName = appName.trim().ifEmpty { cleanId }.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val os = osName.lowercase()
        return when {
            os.contains("win") -> {
                val appData = env("APPDATA")?.takeIf { it.isNotBlank() }
                    ?: File(userHome, "AppData/Roaming").absolutePath
                File(appData, "Microsoft/Windows/Start Menu/Programs/Startup/$cleanName.lnk")
            }
            os.contains("mac") || os.contains("darwin") -> {
                File(userHome, "Library/LaunchAgents/$cleanId.serviceworker.plist")
            }
            else -> {
                val configHome = env("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
                    ?: File(userHome, ".config").absolutePath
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
