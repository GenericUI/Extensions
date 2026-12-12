package com.nexustools.genericui.ext.xr.web

import com.nexustools.genericui.ext.xr.XrFrameSnapshot
import com.nexustools.genericui.ext.xr.XrProvider
import com.nexustools.genericui.ext.xr.XrProviderSession
import com.nexustools.genericui.ext.xr.XrRenderState
import com.nexustools.genericui.ext.xr.XrRuntimeInfo
import com.nexustools.genericui.ext.xr.XrSessionMode
import com.nexustools.genericui.ext.xr.XrSessionOptions

/**
 * Browser (`jsMain` & `wasmJsMain`) [XrProvider] delegating directly to `navigator.xr`.
 */
internal class WebXrProvider : XrProvider {
    override val backendId: String = "web-navigator-xr"

    override fun isRuntimeAvailable(): Boolean = WebXrBridge.hasNavigatorXr()

    override fun probeRuntimeDetails(): XrRuntimeInfo {
        val available = WebXrBridge.hasNavigatorXr()
        return XrRuntimeInfo(
            available = available,
            backendId = backendId,
            runtimeName = if (available) "navigator.xr" else null,
            reason = if (available) "Browser navigator.xr is available." else "Browser navigator.xr is undefined."
        )
    }

    override suspend fun isSessionSupported(mode: XrSessionMode): Boolean =
        WebXrBridge.isSessionSupported(mode)

    override suspend fun requestSession(
        mode: XrSessionMode,
        options: XrSessionOptions
    ): XrProviderSession = WebXrBridge.requestSession(mode, options)

    override fun stepFrame(
        sessionId: String,
        predictedDisplayTimeMs: Double,
        renderState: XrRenderState
    ): XrFrameSnapshot = WebXrBridge.stepFrame(sessionId, predictedDisplayTimeMs, renderState)

    override fun endSession(sessionId: String) {
        WebXrBridge.endSession(sessionId)
    }
}
