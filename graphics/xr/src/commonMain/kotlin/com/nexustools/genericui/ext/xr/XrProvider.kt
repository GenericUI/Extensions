package com.nexustools.genericui.ext.xr

/**
 * Platform backend contract for OpenXR / WebXR runtime probing, session creation, frame
 * stepping, and teardown.
 */
interface XrProvider {
    val backendId: String

    fun isRuntimeAvailable(): Boolean

    fun probeRuntimeDetails(): XrRuntimeInfo

    suspend fun isSessionSupported(mode: XrSessionMode): Boolean

    suspend fun requestSession(
        mode: XrSessionMode,
        options: XrSessionOptions = XrSessionOptions()
    ): XrProviderSession

    fun stepFrame(
        sessionId: String,
        predictedDisplayTimeMs: Double,
        renderState: XrRenderState
    ): XrFrameSnapshot

    fun updateRenderState(sessionId: String, renderState: XrRenderState) {}

    fun endSession(sessionId: String)
}
