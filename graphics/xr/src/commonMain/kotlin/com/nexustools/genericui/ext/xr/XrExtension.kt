package com.nexustools.genericui.ext.xr

/**
 * Top-level facade for `:extensions:graphics:xr`, delegating to [XrSessionManager.shared].
 */
object XrExtension {
    val manager: XrSessionManager
        get() = XrSessionManager.shared

    fun probeRuntime(): XrRuntimeInfo = manager.probeRuntime()

    suspend fun isSessionSupported(mode: XrSessionMode): Boolean = manager.isSessionSupported(mode)

    suspend fun requestSession(
        mode: XrSessionMode,
        options: XrSessionOptions = XrSessionOptions()
    ): XrSession = manager.requestSession(mode, options)

    fun setProviderOverride(provider: XrProvider?) = manager.setProviderOverride(provider)

    fun resetProvider() = manager.resetProvider()

    fun endAllSessions() = manager.endAllSessions()
}
