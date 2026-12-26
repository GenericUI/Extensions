package com.nexustools.genericui.ext.media.swing

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Platform
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Extracts GenericUI's AudioToolbox-backed replacement Opus VLC decoder plugin
 * (`libgenericui_opus_plugin.dylib`) from JVM classpath resources on macOS and
 * prepends its directory to `VLC_PLUGIN_PATH` before `vlcj` initializes `libvlc`.
 */
internal object SwingMacosOpusVlcPluginInstaller {
    private const val PLUGIN_FILENAME = "libgenericui_opus_plugin.dylib"
    private const val RESOURCE_PREFIX = "META-INF/genericui/vlc-plugins/macos"

    @Volatile
    private var installed = false

    private interface LibC : Library {
        fun setenv(name: String, value: String, overwrite: Int): Int

        companion object {
            val INSTANCE: LibC? by lazy {
                try {
                    Native.load("c", LibC::class.java)
                } catch (_: Throwable) {
                    null
                }
            }
        }
    }

    fun ensureInstalled() {
        if (!Platform.isMac() || installed) return
        synchronized(this) {
            if (installed) return
            installed = true
            try {
                installLocked()
            } catch (_: Throwable) {
                // Non-fatal: VLC falls back to upstream libopus_plugin.dylib.
            }
        }
    }

    private fun installLocked() {
        val currentEnv = System.getenv("VLC_PLUGIN_PATH")?.trim().orEmpty()
        val firstDir = currentEnv.split(':').firstOrNull { it.isNotBlank() }
        if (firstDir != null && File(firstDir, PLUGIN_FILENAME).isFile) {
            return
        }

        val cl = SwingMacosOpusVlcPluginInstaller::class.java.classLoader ?: return
        val sha = cl.getResourceAsStream("$RESOURCE_PREFIX/$PLUGIN_FILENAME.sha256")
            ?.bufferedReader(Charsets.UTF_8)
            ?.use { it.readText().trim() }
            .orEmpty()
        if (sha.isEmpty()) return

        val home = System.getProperty("user.home")?.trim()?.trimEnd('/') ?: return
        val cacheDir = File("$home/Library/Caches/com.nexustools.genericui/vlc-plugins/${sha.take(16)}")
        if (!cacheDir.isDirectory && !cacheDir.mkdirs()) return

        val target = File(cacheDir, PLUGIN_FILENAME)
        if (!target.isFile || target.length() == 0L) {
            val stream = cl.getResourceAsStream("$RESOURCE_PREFIX/$PLUGIN_FILENAME") ?: return
            val tmp = File(cacheDir, "$PLUGIN_FILENAME.tmp.${ProcessHandle.current().pid()}")
            stream.use { input ->
                tmp.outputStream().use { output -> input.copyTo(output) }
            }
            tmp.setExecutable(true, false)
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }

        val baseDirs = if (currentEnv.isNotEmpty()) {
            currentEnv
        } else {
            listOf(
                "/Applications/VLC.app/Contents/MacOS/plugins",
                "/opt/homebrew/lib/vlc/plugins",
                "/usr/local/lib/vlc/plugins"
            ).firstOrNull { File(it).isDirectory } ?: return
        }

        val effective = "${cacheDir.absolutePath}:$baseDirs"
        LibC.INSTANCE?.setenv("VLC_PLUGIN_PATH", effective, 1)
    }
}
