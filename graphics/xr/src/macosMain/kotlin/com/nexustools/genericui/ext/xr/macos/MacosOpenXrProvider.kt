@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.xr.macos

import com.nexustools.genericui.ext.xr.XrFrameSnapshot
import com.nexustools.genericui.ext.xr.XrProvider
import com.nexustools.genericui.ext.xr.XrProviderSession
import com.nexustools.genericui.ext.xr.XrRenderState
import com.nexustools.genericui.ext.xr.XrRuntimeInfo
import com.nexustools.genericui.ext.xr.XrSessionMode
import com.nexustools.genericui.ext.xr.XrSessionOptions
import com.nexustools.genericui.ext.xr.XrUnsupportedException
import com.nexustools.genericui.ext.xr.internal.OpenXrManifestParser
import com.nexustools.genericui.ext.xr.internal.OpenXrNativeCProbe
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import platform.posix.F_OK
import platform.posix.O_RDONLY
import platform.posix.RTLD_LAZY
import platform.posix.access
import platform.posix.close
import platform.posix.dlclose
import platform.posix.dlopen
import platform.posix.dlsym
import platform.posix.getenv
import platform.posix.open
import platform.posix.read

/**
 * macOS (`macosArm64`) [XrProvider] probing `XR_RUNTIME_JSON`, OpenXR runtime manifests,
 * dynamic loader search paths (`DYLD_LIBRARY_PATH`, `/usr/local/lib/libopenxr_loader.dylib`,
 * system `libopenxr_loader.dylib`), and `xrCreateInstance` / `xrGetSystem`.
 */
internal class MacosOpenXrProvider : XrProvider {
    override val backendId: String = "macos-openxr"

    override fun isRuntimeAvailable(): Boolean = probeRuntimeDetails().available

    override fun probeRuntimeDetails(): XrRuntimeInfo {
        val manifestPath = findActiveRuntimeManifest()
        val parsed = manifestPath?.let(::readSmallTextFile)?.let { OpenXrManifestParser.parse(it) }
        val resolvedLibFromManifest = if (manifestPath != null && parsed?.libraryPath != null) {
            resolveRelativeToManifest(manifestPath, parsed.libraryPath)
        } else {
            null
        }

        val candidates = ArrayList<String>()
        if (resolvedLibFromManifest != null) {
            candidates.add(resolvedLibFromManifest)
        }
        getenv("DYLD_LIBRARY_PATH")?.toKString()?.split(':')?.forEach { dir ->
            val clean = dir.trim()
            if (clean.isNotEmpty()) {
                candidates.add("${clean.trimEnd('/')}/libopenxr_loader.dylib")
            }
        }
        getenv("HOMEBREW_PREFIX")?.toKString()?.trim()?.takeIf { it.isNotEmpty() }?.let { prefix ->
            candidates.add("${prefix.trimEnd('/')}/lib/libopenxr_loader.dylib")
        }
        candidates.add("/usr/local/lib/libopenxr_loader.dylib")
        candidates.add("libopenxr_loader.dylib")

        var handle: kotlinx.cinterop.COpaquePointer? = null
        var loadedPath: String? = null
        for (candidate in candidates) {
            val h = dlopen(candidate, RTLD_LAZY)
            if (h != null) {
                handle = h
                loadedPath = candidate
                break
            }
        }

        if (handle == null) {
            return XrRuntimeInfo(
                available = false,
                backendId = backendId,
                runtimeName = parsed?.runtimeName,
                manifestPath = manifestPath,
                libraryPath = resolvedLibFromManifest,
                reason = "libopenxr_loader.dylib / OpenXR runtime library not found on macOS host."
            )
        }

        return try {
            val probe = OpenXrNativeCProbe.probeHmdSystem { sym -> dlsym(handle, sym) }
            if (!probe.instanceCreated) {
                XrRuntimeInfo(
                    available = false,
                    backendId = backendId,
                    runtimeName = parsed?.runtimeName,
                    manifestPath = manifestPath,
                    libraryPath = loadedPath,
                    reason = "OpenXR xrCreateInstance returned code ${probe.createResultCode}."
                )
            } else if (!probe.systemAvailable) {
                XrRuntimeInfo(
                    available = false,
                    backendId = backendId,
                    runtimeName = parsed?.runtimeName,
                    manifestPath = manifestPath,
                    libraryPath = loadedPath,
                    reason = "OpenXR runtime loaded, but no HMD system is connected (xrGetSystem=${probe.systemResultCode})."
                )
            } else {
                XrRuntimeInfo(
                    available = true,
                    backendId = backendId,
                    runtimeName = parsed?.runtimeName ?: "OpenXR",
                    manifestPath = manifestPath,
                    libraryPath = loadedPath,
                    reason = "OpenXR HMD system ready."
                )
            }
        } finally {
            dlclose(handle)
        }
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
            message = "No active native OpenXR session '$sessionId'.",
            domErrorName = "InvalidStateError"
        )
    }

    override fun endSession(sessionId: String) {}

    private fun findActiveRuntimeManifest(): String? {
        val candidates = ArrayList<String>()
        getenv("XR_RUNTIME_JSON")?.toKString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            candidates.add(it)
        }
        getenv("HOME")?.toKString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            candidates.add("$it/.config/openxr/1/active_runtime.json")
        }
        candidates.add("/usr/local/share/openxr/1/active_runtime.json")
        getenv("HOMEBREW_PREFIX")?.toKString()?.trim()?.takeIf { it.isNotEmpty() }?.let { prefix ->
            candidates.add("${prefix.trimEnd('/')}/share/openxr/1/active_runtime.json")
        }
        return candidates.firstOrNull { access(it, F_OK) == 0 }
    }

    private fun resolveRelativeToManifest(manifestPath: String, rawLib: String): String {
        if (rawLib.startsWith("/")) return rawLib
        val slash = manifestPath.lastIndexOf('/')
        return if (slash >= 0) "${manifestPath.substring(0, slash + 1)}$rawLib" else rawLib
    }

    private fun readSmallTextFile(path: String): String? {
        val fd = open(path, O_RDONLY)
        if (fd < 0) return null
        return try {
            memScoped {
                val buf = allocArray<ByteVar>(8192)
                val n = read(fd, buf, 8191uL).toInt()
                if (n <= 0) return@memScoped null
                buf[n] = 0
                buf.toKString()
            }
        } finally {
            close(fd)
        }
    }
}
