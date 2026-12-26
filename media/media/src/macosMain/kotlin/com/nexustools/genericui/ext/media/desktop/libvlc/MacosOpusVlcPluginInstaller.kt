@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.media.desktop.libvlc

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.posix.F_OK
import platform.posix.S_IRGRP
import platform.posix.S_IROTH
import platform.posix.S_IRWXU
import platform.posix.S_IXGRP
import platform.posix.S_IXOTH
import platform.posix.access
import platform.posix.chmod
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fwrite
import platform.posix.getenv
import platform.posix.getpid
import platform.posix.mkdir
import platform.posix.rename
import platform.posix.stat
import platform.posix.unlink

/**
 * Ensures GenericUI's AudioToolbox-backed replacement Opus VLC decoder plugin
 * (`libgenericui_opus_plugin.dylib`, score 150) is discoverable via `VLC_PLUGIN_PATH`.
 *
 * - For packaged `.app` bundles that already ship the plugin inside `basePluginsDir`,
 *   returns `basePluginsDir` directly with zero disk writes.
 * - For unbundled binaries / tests / `/Applications/VLC.app`, atomically materializes
 *   the embedded dylib into `~/Library/Caches/com.nexustools.genericui/vlc-plugins/<sha256-16>/`
 *   and prepends that directory to `basePluginsDir`.
 */
internal object MacosOpusVlcPluginInstaller {
    const val PLUGIN_FILENAME = "libgenericui_opus_plugin.dylib"

    fun resolvePluginPath(basePluginsDir: String): String {
        val trimmedBase = basePluginsDir.trim().trimEnd('/')
        if (trimmedBase.isEmpty()) return basePluginsDir

        val bundledPath = "$trimmedBase/$PLUGIN_FILENAME"
        if (access(bundledPath, F_OK) == 0) {
            return trimmedBase
        }

        val sha = GeneratedMacosOpusVlcPlugin.sha256
        if (sha.isEmpty()) {
            return trimmedBase
        }

        val bytes = GeneratedMacosOpusVlcPlugin.loadBytes()
        if (bytes.isEmpty()) {
            return trimmedBase
        }

        val home = getenv("HOME")?.toKString()?.trim()?.trimEnd('/')
        if (home.isNullOrEmpty()) {
            return trimmedBase
        }

        val shortHash = sha.take(16)
        val cacheDir = "$home/Library/Caches/com.nexustools.genericui/vlc-plugins/$shortHash"
        if (!ensureDirectories(cacheDir)) {
            return trimmedBase
        }

        val targetPath = "$cacheDir/$PLUGIN_FILENAME"
        if (!fileMatchesSize(targetPath, bytes.size.toLong())) {
            val tmpPath = "$targetPath.tmp.${getpid()}"
            if (!writeExecutableAtomic(tmpPath, targetPath, bytes)) {
                return trimmedBase
            }
        }
        return "$cacheDir:$trimmedBase"
    }

    private fun ensureDirectories(path: String): Boolean {
        if (access(path, F_OK) == 0) return true
        val parts = path.split('/').filter { it.isNotEmpty() }
        var current = if (path.startsWith("/")) "" else "."
        for (part in parts) {
            current = "$current/$part"
            if (access(current, F_OK) != 0) {
                if (mkdir(current, 0x1EDu) != 0 && access(current, F_OK) != 0) {
                    return false
                }
            }
        }
        return access(path, F_OK) == 0
    }

    private fun fileMatchesSize(path: String, expectedSize: Long): Boolean {
        return memScoped {
            val st = alloc<stat>()
            if (stat(path, st.ptr) == 0) {
                st.st_size == expectedSize
            } else {
                false
            }
        }
    }

    private fun writeExecutableAtomic(tmpPath: String, targetPath: String, bytes: ByteArray): Boolean {
        val fp = fopen(tmpPath, "wb") ?: return false
        val written = bytes.usePinned { pinned ->
            fwrite(pinned.addressOf(0), 1u, bytes.size.toULong(), fp)
        }
        val closeRc = fclose(fp)
        if (written != bytes.size.toULong() || closeRc != 0) {
            unlink(tmpPath)
            return false
        }
        chmod(tmpPath, (S_IRWXU or S_IRGRP or S_IXGRP or S_IROTH or S_IXOTH).toUShort())
        if (rename(tmpPath, targetPath) != 0) {
            unlink(tmpPath)
            return false
        }
        return true
    }
}
