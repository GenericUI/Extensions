@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.xr.mingw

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
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import kotlinx.cinterop.wcstr
import platform.posix.FILE
import platform.posix.SEEK_END
import platform.posix.SEEK_SET
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fseek
import platform.posix.ftell
import platform.posix.getenv
import platform.windows.FreeLibrary
import platform.windows.GetFileAttributesW
import platform.windows.GetProcAddress
import platform.windows.HKEY
import platform.windows.HKEYVar
import platform.windows.HKEY_LOCAL_MACHINE
import platform.windows.INVALID_FILE_ATTRIBUTES
import platform.windows.LoadLibraryW

/**
 * Windows (`mingwX64`) [XrProvider] probing `XR_RUNTIME_JSON`, Windows Registry
 * `HKLM\SOFTWARE\Khronos\OpenXR\1\ActiveRuntime`, `openxr_loader.dll`, and OpenXR
 * `xrCreateInstance` / `xrGetSystem` HMD availability.
 */
internal class WindowsOpenXrProvider : XrProvider {
    override val backendId: String = "windows-openxr"

    private companion object {
        const val KEY_READ: UInt = 0x20019u
        const val OPENXR_REG_SUBKEY = "SOFTWARE\\Khronos\\OpenXR\\1"
        const val OPENXR_ACTIVE_RUNTIME_VALUE = "ActiveRuntime"
    }

    override fun isRuntimeAvailable(): Boolean = probeRuntimeDetails().available

    override fun probeRuntimeDetails(): XrRuntimeInfo {
        val envManifest = getenv("XR_RUNTIME_JSON")?.toKString()?.trim()?.takeIf { it.isNotEmpty() }
        val regManifest = readActiveRuntimeRegistry()
        val manifestPath = envManifest ?: regManifest

        val manifestText = manifestPath?.let(::readTextFile)
        val parsed = manifestText?.let { OpenXrManifestParser.parse(it) }
        val resolvedLibFromManifest = parsed?.libraryPath?.let { rawLib ->
            resolveLibraryPath(manifestPath, rawLib)
        }

        if (manifestPath == null && !canLoadLibrary("openxr_loader.dll")) {
            return XrRuntimeInfo(
                available = false,
                backendId = backendId,
                reason = "No OpenXR ActiveRuntime registry entry, XR_RUNTIME_JSON, or openxr_loader.dll found."
            )
        }

        val loaderModule = LoadLibraryW("openxr_loader.dll")
            ?: resolvedLibFromManifest?.let { LoadLibraryW(it) }
        if (loaderModule == null) {
            return XrRuntimeInfo(
                available = false,
                backendId = backendId,
                runtimeName = parsed?.runtimeName,
                manifestPath = manifestPath,
                libraryPath = resolvedLibFromManifest,
                reason = "OpenXR loader library (openxr_loader.dll) could not be loaded."
            )
        }

        return try {
            val probe = OpenXrNativeCProbe.probeHmdSystem { sym ->
                GetProcAddress(loaderModule, sym)
            }
            if (!probe.instanceCreated) {
                XrRuntimeInfo(
                    available = false,
                    backendId = backendId,
                    runtimeName = parsed?.runtimeName,
                    manifestPath = manifestPath,
                    libraryPath = resolvedLibFromManifest ?: "openxr_loader.dll",
                    reason = "OpenXR xrCreateInstance returned code ${probe.createResultCode}."
                )
            } else if (!probe.systemAvailable) {
                XrRuntimeInfo(
                    available = false,
                    backendId = backendId,
                    runtimeName = parsed?.runtimeName,
                    manifestPath = manifestPath,
                    libraryPath = resolvedLibFromManifest ?: "openxr_loader.dll",
                    reason = "OpenXR runtime loaded, but no HMD system is connected (xrGetSystem=${probe.systemResultCode})."
                )
            } else {
                XrRuntimeInfo(
                    available = true,
                    backendId = backendId,
                    runtimeName = parsed?.runtimeName ?: "OpenXR",
                    manifestPath = manifestPath,
                    libraryPath = resolvedLibFromManifest ?: "openxr_loader.dll",
                    reason = "OpenXR HMD system ready."
                )
            }
        } finally {
            FreeLibrary(loaderModule)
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
        if (!info.available || mode != XrSessionMode.IMMERSIVE_VR) {
            throw XrUnsupportedException(
                backendName = backendId,
                message = info.reason ?: "WebXR mode '${mode.webName}' is not supported without an active OpenXR HMD.",
                domErrorName = "NotSupportedError"
            )
        }
        throw XrUnsupportedException(
            backendName = backendId,
            message = "OpenXR graphics binding swapchain is not attached for '${mode.webName}'.",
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

    private fun canLoadLibrary(name: String): Boolean {
        val mod = LoadLibraryW(name) ?: return false
        FreeLibrary(mod)
        return true
    }

    private fun readActiveRuntimeRegistry(): String? {
        val advapi = LoadLibraryW("advapi32.dll") ?: return null
        return try {
            val fnOpen = GetProcAddress(advapi, "RegOpenKeyExW")
                ?.reinterpret<CFunction<(HKEY?, CPointer<UShortVar>?, UInt, UInt, CPointer<HKEYVar>?) -> Int>>()
                ?: return null
            val fnQuery = GetProcAddress(advapi, "RegQueryValueExW")
                ?.reinterpret<CFunction<(HKEY?, CPointer<UShortVar>?, CPointer<UIntVar>?, CPointer<UIntVar>?, CPointer<ByteVar>?, CPointer<UIntVar>?) -> Int>>()
                ?: return null
            val fnClose = GetProcAddress(advapi, "RegCloseKey")
                ?.reinterpret<CFunction<(HKEY?) -> Int>>()
                ?: return null

            memScoped {
                val hKeyVar = alloc<HKEYVar>()
                val rcOpen = fnOpen.invoke(
                    HKEY_LOCAL_MACHINE,
                    OPENXR_REG_SUBKEY.wcstr.ptr,
                    0u,
                    KEY_READ,
                    hKeyVar.ptr
                )
                if (rcOpen != 0) return@memScoped null
                val hKey = hKeyVar.value
                try {
                    val dataSize = alloc<UIntVar>()
                    dataSize.value = 1024u
                    val buf = allocArray<ByteVar>(1024)
                    val regType = alloc<UIntVar>()
                    val rcQuery = fnQuery.invoke(
                        hKey,
                        OPENXR_ACTIVE_RUNTIME_VALUE.wcstr.ptr,
                        null,
                        regType.ptr,
                        buf,
                        dataSize.ptr
                    )
                    if (rcQuery != 0 || dataSize.value < 2u) return@memScoped null
                    buf.reinterpret<UShortVar>().toKString().trim().takeIf { it.isNotEmpty() }
                } finally {
                    fnClose.invoke(hKey)
                }
            }
        } finally {
            FreeLibrary(advapi)
        }
    }

    private fun resolveLibraryPath(manifestPath: String, rawLib: String): String {
        val isAbsolute = rawLib.startsWith("/") ||
            rawLib.startsWith("\\") ||
            (rawLib.length >= 2 && rawLib[1] == ':')
        if (isAbsolute) return rawLib
        val slash = maxOf(manifestPath.lastIndexOf('/'), manifestPath.lastIndexOf('\\'))
        return if (slash >= 0) "${manifestPath.substring(0, slash + 1)}$rawLib" else rawLib
    }

    private fun fileExists(path: String): Boolean =
        GetFileAttributesW(path) != INVALID_FILE_ATTRIBUTES

    private fun readTextFile(path: String): String? {
        if (!fileExists(path)) return null
        val fp: CPointer<FILE> = fopen(path, "rb") ?: return null
        return try {
            if (fseek(fp, 0, SEEK_END) != 0) return null
            val size = ftell(fp).toInt()
            if (size <= 0 || size > 1_048_576) return null
            fseek(fp, 0, SEEK_SET)
            memScoped {
                val buf = allocArray<ByteVar>(size + 1)
                val readCount = fread(buf, 1u, size.toULong(), fp).toInt()
                if (readCount <= 0) return@memScoped null
                buf[readCount] = 0
                buf.toKString()
            }
        } finally {
            fclose(fp)
        }
    }
}
