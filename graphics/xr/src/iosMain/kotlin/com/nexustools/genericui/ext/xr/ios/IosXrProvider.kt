@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.xr.ios

import com.nexustools.genericui.ext.xr.XrFrameSnapshot
import com.nexustools.genericui.ext.xr.XrProvider
import com.nexustools.genericui.ext.xr.XrProviderSession
import com.nexustools.genericui.ext.xr.XrRenderState
import com.nexustools.genericui.ext.xr.XrRuntimeInfo
import com.nexustools.genericui.ext.xr.XrSessionMode
import com.nexustools.genericui.ext.xr.XrSessionOptions
import com.nexustools.genericui.ext.xr.XrUnsupportedException
import platform.CoreMotion.CMMotionManager
import platform.Foundation.NSClassFromString
import platform.posix.RTLD_LAZY
import platform.posix.dlclose
import platform.posix.dlopen

/**
 * iOS (`iosArm64` / `iosSimulatorArm64`) [XrProvider] probing `ARKit.framework` and
 * `CoreMotion.CMMotionManager` availability.
 */
internal class IosXrProvider : XrProvider {
    override val backendId: String = "ios-arkit"

    private val motionManager = CMMotionManager()

    override fun isRuntimeAvailable(): Boolean = probeRuntimeDetails().available

    override fun probeRuntimeDetails(): XrRuntimeInfo {
        val arKitHandle = dlopen("/System/Library/Frameworks/ARKit.framework/ARKit", RTLD_LAZY)
        val hasArKitClass = NSClassFromString("ARWorldTrackingConfiguration") != null
        val hasDeviceMotion = motionManager.deviceMotionAvailable
        if (arKitHandle != null) {
            dlclose(arKitHandle)
        }
        val arAvailable = hasArKitClass && hasDeviceMotion
        return XrRuntimeInfo(
            available = arAvailable,
            backendId = backendId,
            runtimeName = if (arAvailable) "ARKit" else null,
            libraryPath = if (arKitHandle != null) "/System/Library/Frameworks/ARKit.framework/ARKit" else null,
            reason = if (arAvailable) {
                "ARKit and CoreMotion device motion available."
            } else {
                "ARKit world tracking requires physical iOS hardware with CoreMotion."
            }
        )
    }

    override suspend fun isSessionSupported(mode: XrSessionMode): Boolean = when (mode) {
        XrSessionMode.IMMERSIVE_AR -> probeRuntimeDetails().available
        XrSessionMode.IMMERSIVE_VR,
        XrSessionMode.INLINE -> false
    }

    override suspend fun requestSession(
        mode: XrSessionMode,
        options: XrSessionOptions
    ): XrProviderSession {
        val info = probeRuntimeDetails()
        throw XrUnsupportedException(
            backendName = backendId,
            message = info.reason ?: "iOS XR mode '${mode.webName}' is not supported without an active ARKit view session.",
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
            message = "No active iOS XR session '$sessionId'.",
            domErrorName = "InvalidStateError"
        )
    }

    override fun endSession(sessionId: String) {}
}
