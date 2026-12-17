package com.nexustools.genericui.ext.xr.jvm

import com.nexustools.genericui.ext.xr.XrFrameSnapshot
import com.nexustools.genericui.ext.xr.XrProvider
import com.nexustools.genericui.ext.xr.XrProviderSession
import com.nexustools.genericui.ext.xr.XrRenderState
import com.nexustools.genericui.ext.xr.XrRuntimeInfo
import com.nexustools.genericui.ext.xr.XrSessionMode
import com.nexustools.genericui.ext.xr.XrSessionOptions
import com.nexustools.genericui.ext.xr.XrUnsupportedException
import com.nexustools.genericui.ext.xr.internal.OpenXrManifestParser
import java.io.File
import java.io.IOException

/**
 * JVM desktop [XrProvider] probing OpenXR runtime manifests (`XR_RUNTIME_JSON`, Windows standard
 * Khronos manifest paths, Linux/macOS XDG manifests), loader shared libraries (`openxr_loader.dll`,
 * `libopenxr_loader.so.1`, `libopenxr_loader.dylib`), and active XR compositor processes via
 * [ProcessHandle].
 */
internal class JvmOpenXrProvider : XrProvider {
    private val osName = System.getProperty("os.name").orEmpty().lowercase()
    private val isWindows = "windows" in osName
    private val isMac = "mac" in osName || "darwin" in osName
    private val isLinux = "linux" in osName

    override val backendId: String = when {
        isWindows -> "jvm-windows-openxr"
        isMac -> "jvm-macos-openxr"
        isLinux -> "jvm-linux-openxr"
        else -> "jvm-generic-openxr"
    }

    override fun isRuntimeAvailable(): Boolean = probeRuntimeDetails().available

    override fun probeRuntimeDetails(): XrRuntimeInfo {
        val manifestPath = resolveManifestPath()
        val parsed = manifestPath?.let { path ->
            val f = File(path)
            if (f.isFile && f.canRead()) {
                try {
                    OpenXrManifestParser.parse(f.readText())
                } catch (_: IOException) {
                    null
                } catch (_: SecurityException) {
                    null
                }
            } else {
                null
            }
        }
        val runtimeLib = if (manifestPath != null && parsed?.libraryPath != null) {
            resolveRelativePath(manifestPath, parsed.libraryPath)
        } else {
            null
        }
        val loaderLib = findOpenXrLoaderLibrary() ?: runtimeLib?.takeIf { File(it).isFile }

        if (manifestPath == null && loaderLib == null) {
            return XrRuntimeInfo(
                available = false,
                backendId = backendId,
                reason = "No OpenXR runtime manifest or loader library found on $backendId."
            )
        }

        val activeDaemon = detectActiveXrRuntimeProcess()
        if (activeDaemon == null) {
            return XrRuntimeInfo(
                available = false,
                backendId = backendId,
                runtimeName = parsed?.runtimeName,
                manifestPath = manifestPath,
                libraryPath = loaderLib,
                reason = "OpenXR manifest/loader present, but no active XR runtime service or HMD session process is running."
            )
        }

        return XrRuntimeInfo(
            available = loaderLib != null,
            backendId = backendId,
            runtimeName = parsed?.runtimeName ?: activeDaemon,
            manifestPath = manifestPath,
            libraryPath = loaderLib,
            reason = if (loaderLib != null) {
                "Active OpenXR runtime process detected ($activeDaemon)."
            } else {
                "Active XR process detected ($activeDaemon), but OpenXR loader library is missing."
            }
        )
    }

    override suspend fun isSessionSupported(mode: XrSessionMode): Boolean = when (mode) {
        XrSessionMode.IMMERSIVE_VR -> probeRuntimeDetails().available
        XrSessionMode.IMMERSIVE_AR,
        XrSessionMode.INLINE -> false
    }

    override suspend fun requestSession(
        mode: XrSessionMode,
        options: XrSessionOptions
    ): XrProviderSession {
        val info = probeRuntimeDetails()
        throw XrUnsupportedException(
            backendName = backendId,
            message = info.reason ?: "WebXR mode '${mode.webName}' is not supported without an active OpenXR HMD.",
            domErrorName = "NotSupportedError"
        )
    }

    override fun stepFrame(
        sessionId: String,
        predictedDisplayTimeMs: Double,
        renderState: XrRenderState
    ): XrFrameSnapshot {
        throw XrUnsupportedException(
            backendName = backendId,
            message = "No active JVM OpenXR session '$sessionId'.",
            domErrorName = "InvalidStateError"
        )
    }

    override fun endSession(sessionId: String) {}

    private fun resolveManifestPath(): String? {
        val envJson = System.getenv("XR_RUNTIME_JSON")?.trim()?.takeIf { it.isNotEmpty() }
        if (envJson != null && File(envJson).isFile) return envJson

        val candidates = ArrayList<String>()
        if (isWindows) {
            System.getenv("ProgramData")?.trim()?.takeIf { it.isNotEmpty() }?.let {
                candidates.add("$it\\Khronos\\OpenXR\\1\\active_runtime.json")
            }
            System.getenv("LOCALAPPDATA")?.trim()?.takeIf { it.isNotEmpty() }?.let {
                candidates.add("$it\\Khronos\\OpenXR\\1\\active_runtime.json")
            }
            return candidates.firstOrNull { File(it).isFile }
        }

        System.getenv("XDG_CONFIG_HOME")?.trim()?.takeIf { it.isNotEmpty() }?.let {
            candidates.add("$it/openxr/1/active_runtime.json")
        }
        System.getProperty("user.home")?.trim()?.takeIf { it.isNotEmpty() }?.let {
            candidates.add("$it/.config/openxr/1/active_runtime.json")
        }
        if (isLinux) {
            candidates.add("/etc/xdg/openxr/1/active_runtime.json")
            candidates.add("/usr/local/share/openxr/1/active_runtime.json")
        } else if (isMac) {
            candidates.add("/usr/local/share/openxr/1/active_runtime.json")
            System.getenv("HOMEBREW_PREFIX")?.trim()?.takeIf { it.isNotEmpty() }?.let {
                candidates.add("$it/share/openxr/1/active_runtime.json")
            }
        }
        return candidates.firstOrNull { File(it).isFile }
    }

    private fun findOpenXrLoaderLibrary(): String? {
        val names = when {
            isWindows -> listOf("openxr_loader.dll")
            isMac -> listOf("libopenxr_loader.dylib")
            else -> listOf("libopenxr_loader.so.1", "libopenxr_loader.so")
        }
        val searchDirs = LinkedHashSet<String>()
        System.getProperty("java.library.path").orEmpty()
            .split(File.pathSeparatorChar)
            .filter { it.isNotBlank() }
            .forEach { searchDirs.add(it) }
        if (isWindows) {
            System.getenv("PATH").orEmpty()
                .split(File.pathSeparatorChar)
                .filter { it.isNotBlank() }
                .forEach { searchDirs.add(it) }
            System.getenv("SystemRoot")?.let { root ->
                searchDirs.add("$root\\System32")
            }
        } else if (isMac) {
            System.getenv("DYLD_LIBRARY_PATH").orEmpty()
                .split(File.pathSeparatorChar)
                .filter { it.isNotBlank() }
                .forEach { searchDirs.add(it) }
            searchDirs.add("/usr/local/lib")
            System.getenv("HOMEBREW_PREFIX")?.trim()?.takeIf { it.isNotEmpty() }?.let {
                searchDirs.add("$it/lib")
            }
        } else {
            System.getenv("LD_LIBRARY_PATH").orEmpty()
                .split(File.pathSeparatorChar)
                .filter { it.isNotBlank() }
                .forEach { searchDirs.add(it) }
            searchDirs.add("/usr/lib")
            searchDirs.add("/usr/lib/x86_64-linux-gnu")
            searchDirs.add("/usr/lib/aarch64-linux-gnu")
            searchDirs.add("/usr/local/lib")
        }
        for (dir in searchDirs) {
            for (name in names) {
                val f = File(dir, name)
                if (f.isFile) return f.absolutePath
            }
        }
        return null
    }

    private fun detectActiveXrRuntimeProcess(): String? {
        val knownNames = listOf(
            "vrserver",
            "vrmonitor",
            "ovrserver",
            "monado-service",
            "wivrn-server",
            "alvr_launcher",
            "virtualdesktop"
        )
        return try {
            var matched: String? = null
            ProcessHandle.allProcesses().forEach { proc ->
                if (matched != null) return@forEach
                val cmd = proc.info().command().orElse("").lowercase()
                if (cmd.isEmpty()) return@forEach
                val hit = knownNames.firstOrNull { it in cmd }
                if (hit != null) {
                    matched = hit
                }
            }
            matched
        } catch (_: UnsupportedOperationException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    private fun resolveRelativePath(manifestPath: String, rawLib: String): String {
        val f = File(rawLib)
        if (f.isAbsolute) return rawLib
        val parent = File(manifestPath).parentFile
        return if (parent != null) File(parent, rawLib).absolutePath else rawLib
    }
}
