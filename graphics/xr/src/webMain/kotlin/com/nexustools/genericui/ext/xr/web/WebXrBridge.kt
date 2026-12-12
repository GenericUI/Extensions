package com.nexustools.genericui.ext.xr.web

import com.nexustools.genericui.ext.xr.XrFrameSnapshot
import com.nexustools.genericui.ext.xr.XrProviderSession
import com.nexustools.genericui.ext.xr.XrRenderState
import com.nexustools.genericui.ext.xr.XrSessionMode
import com.nexustools.genericui.ext.xr.XrSessionOptions

internal expect object WebXrBridge {
    fun hasNavigatorXr(): Boolean

    suspend fun isSessionSupported(mode: XrSessionMode): Boolean

    suspend fun requestSession(
        mode: XrSessionMode,
        options: XrSessionOptions
    ): XrProviderSession

    fun stepFrame(
        sessionId: String,
        predictedDisplayTimeMs: Double,
        renderState: XrRenderState
    ): XrFrameSnapshot

    fun endSession(sessionId: String)
}
