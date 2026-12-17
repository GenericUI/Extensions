package com.nexustools.genericui.ext.xr.android

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.nexustools.genericui.android.AndroidPreferenceStoreImpl
import com.nexustools.genericui.android.AndroidViewHandle
import com.nexustools.genericui.ext.xr.XrFrameSnapshot
import com.nexustools.genericui.ext.xr.XrProvider
import com.nexustools.genericui.ext.xr.XrProviderSession
import com.nexustools.genericui.ext.xr.XrRenderState
import com.nexustools.genericui.ext.xr.XrRuntimeInfo
import com.nexustools.genericui.ext.xr.XrSessionMode
import com.nexustools.genericui.ext.xr.XrSessionOptions
import com.nexustools.genericui.ext.xr.XrUnsupportedException
import kotlinx.coroutines.CancellationException
import java.io.File

/**
 * Android (`androidMain`) [XrProvider] inspecting `PackageManager` XR/VR/AR system features,
 * ARCore service presence, and OpenXR loader shared libraries (`libopenxr_loader.so`).
 */
internal class AndroidXrProvider(
    private val contextProvider: () -> Context? = {
        AndroidViewHandle.activeContext?.applicationContext
            ?: AndroidPreferenceStoreImpl.applicationContext
            ?: AndroidViewHandle.activeContext
    }
) : XrProvider {
    override val backendId: String = "android-openxr-arcore"

    private fun resolveContext(): Context? = try {
        contextProvider()?.let { it.applicationContext ?: it }
    } catch (e: CancellationException) {
        throw e
    } catch (err: Error) {
        throw err
    } catch (_: Exception) {
        null
    }

    override fun isRuntimeAvailable(): Boolean = probeRuntimeDetails().available

    override fun probeRuntimeDetails(): XrRuntimeInfo {
        val ctx = resolveContext() ?: return XrRuntimeInfo(
            available = false,
            backendId = backendId,
            reason = "Android Context is unavailable."
        )
        val pm = ctx.packageManager
        val hasVrHeadTracking = safeHasFeature(pm, "android.hardware.vr.headtracking")
        val hasVrHighPerf = safeHasFeature(pm, PackageManager.FEATURE_VR_MODE_HIGH_PERFORMANCE)
        val hasArCamera = safeHasFeature(pm, "android.hardware.camera.ar")
        val hasOpenXrLib = findOpenXrLibrary(ctx) != null

        val available = hasVrHeadTracking || hasVrHighPerf || hasArCamera || hasOpenXrLib
        val reason = when {
            hasVrHeadTracking || hasVrHighPerf -> "Android VR/OpenXR head-tracking hardware feature detected."
            hasOpenXrLib -> "Android OpenXR loader library detected."
            hasArCamera -> "Android AR camera tracking feature detected."
            else -> "No Android XR/OpenXR/ARCore hardware feature or loader found."
        }
        return XrRuntimeInfo(
            available = available,
            backendId = backendId,
            runtimeName = when {
                hasVrHeadTracking || hasOpenXrLib -> "Android OpenXR"
                hasArCamera -> "ARCore"
                else -> null
            },
            libraryPath = findOpenXrLibrary(ctx),
            reason = reason
        )
    }

    override suspend fun isSessionSupported(mode: XrSessionMode): Boolean {
        val ctx = resolveContext() ?: return false
        val pm = ctx.packageManager
        return when (mode) {
            XrSessionMode.IMMERSIVE_VR ->
                safeHasFeature(pm, "android.hardware.vr.headtracking") ||
                    safeHasFeature(pm, PackageManager.FEATURE_VR_MODE_HIGH_PERFORMANCE) ||
                    findOpenXrLibrary(ctx) != null
            XrSessionMode.IMMERSIVE_AR ->
                safeHasFeature(pm, "android.hardware.camera.ar") && isPackageInstalled(pm, "com.google.ar.core")
            XrSessionMode.INLINE -> false
        }
    }

    override suspend fun requestSession(
        mode: XrSessionMode,
        options: XrSessionOptions
    ): XrProviderSession {
        val info = probeRuntimeDetails()
        throw XrUnsupportedException(
            backendName = backendId,
            message = info.reason ?: "Android XR mode '${mode.webName}' requires an active OpenXR/ARCore surface session.",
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
            message = "No active Android XR session '$sessionId'.",
            domErrorName = "InvalidStateError"
        )
    }

    override fun endSession(sessionId: String) {}

    private fun safeHasFeature(pm: PackageManager, feature: String): Boolean = try {
        pm.hasSystemFeature(feature)
    } catch (_: RuntimeException) {
        false
    }

    private fun isPackageInstalled(pm: PackageManager, pkg: String): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, 0)
        }
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    } catch (_: RuntimeException) {
        false
    }

    private fun findOpenXrLibrary(ctx: Context): String? {
        val nativeDir = ctx.applicationInfo?.nativeLibraryDir
        val candidates = listOfNotNull(
            nativeDir?.let { "$it/libopenxr_loader.so" },
            "/vendor/lib64/libopenxr_loader.so",
            "/system/lib64/libopenxr_loader.so",
            "/vendor/lib/libopenxr_loader.so",
            "/system/lib/libopenxr_loader.so"
        )
        return candidates.firstOrNull { File(it).isFile }
    }
}
