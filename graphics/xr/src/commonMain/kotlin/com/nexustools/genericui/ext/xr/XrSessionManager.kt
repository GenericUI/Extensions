package com.nexustools.genericui.ext.xr

import com.nexustools.genericui.ext.xr.internal.InlineXrSessionHelper
import com.nexustools.knode.runtime.KNodePlatformLock

/**
 * Thread-safe coordinator for XR runtime probing, [XrSession] lifecycle, and test [XrProvider]
 * overrides.
 */
class XrSessionManager(
    initialProvider: XrProvider? = null,
    initialInlineFallbackEnabled: Boolean = false
) {
    private data class ManagedSession(
        val session: XrSession,
        val isInlineFallback: Boolean,
        val ownerProvider: XrProvider?
    )

    private val lock = KNodePlatformLock()
    private var defaultProvider: XrProvider? = initialProvider
    private var providerOverride: XrProvider? = null
    private var inlineFallbackEnabled: Boolean = initialInlineFallbackEnabled
    private val activeSessions = LinkedHashMap<String, ManagedSession>()
    private val deviceChangeListeners = ArrayList<() -> Unit>()
    private var inlineSeq: Long = 1L

    fun activeProvider(): XrProvider = lock.withLock {
        providerOverride ?: defaultProvider ?: XrProviderFactory.createDefaultProvider().also {
            defaultProvider = it
        }
    }

    fun hasProviderOverride(): Boolean = lock.withLock { providerOverride != null }

    fun setProviderOverride(provider: XrProvider?) {
        val sessionsToEnd = lock.withLock {
            providerOverride = provider
            activeSessions.values.map { it.session }
        }
        for (session in sessionsToEnd) {
            session.endSync()
        }
        notifyDeviceChangeListeners()
    }

    fun resetProvider() {
        setProviderOverride(null)
    }

    fun isInlineFallbackEnabled(): Boolean = lock.withLock { inlineFallbackEnabled }

    fun setInlineFallbackEnabled(enabled: Boolean) {
        lock.withLock {
            inlineFallbackEnabled = enabled
        }
    }

    fun probeRuntime(): XrRuntimeInfo = activeProvider().probeRuntimeDetails()

    suspend fun isSessionSupported(mode: XrSessionMode): Boolean {
        val (overrideProv, inlineFallback) = lock.withLock {
            providerOverride to inlineFallbackEnabled
        }
        val provider = overrideProv ?: activeProvider()
        if (provider.isSessionSupported(mode)) {
            return true
        }
        return overrideProv == null && mode == XrSessionMode.INLINE && inlineFallback
    }

    suspend fun requestSession(
        mode: XrSessionMode,
        options: XrSessionOptions = XrSessionOptions()
    ): XrSession {
        val (overrideProv, inlineFallback) = lock.withLock {
            providerOverride to inlineFallbackEnabled
        }
        val provider = overrideProv ?: activeProvider()
        val useInlineFallback = overrideProv == null &&
            mode == XrSessionMode.INLINE &&
            inlineFallback &&
            !provider.isSessionSupported(mode)

        val descriptor = if (useInlineFallback) {
            val id = lock.withLock { "inline-xr-${inlineSeq++}" }
            InlineXrSessionHelper.createSessionDescriptor(id, options)
        } else {
            provider.requestSession(mode, options)
        }

        val session = XrSession(
            sessionId = descriptor.sessionId,
            mode = descriptor.mode,
            environmentBlendMode = descriptor.environmentBlendMode,
            initialVisibilityState = descriptor.visibilityState,
            enabledFeatures = descriptor.enabledFeatures,
            supportedReferenceSpaces = descriptor.supportedReferenceSpaces,
            boundsGeometry = descriptor.boundsGeometry,
            stepFrameHandler = { sid, timeMs, renderState ->
                if (useInlineFallback) {
                    InlineXrSessionHelper.stepFrame(timeMs, renderState)
                } else {
                    provider.stepFrame(sid, timeMs, renderState)
                }
            },
            updateRenderStateHandler = { sid, renderState ->
                if (!useInlineFallback) {
                    provider.updateRenderState(sid, renderState)
                }
            },
            endSessionHandler = { sid ->
                val removed = lock.withLock { activeSessions.remove(sid) }
                if (removed != null && !removed.isInlineFallback) {
                    removed.ownerProvider?.endSession(sid)
                }
            }
        )
        lock.withLock {
            activeSessions[session.sessionId] = ManagedSession(
                session = session,
                isInlineFallback = useInlineFallback,
                ownerProvider = if (useInlineFallback) null else provider
            )
        }
        return session
    }

    fun getSession(sessionId: String): XrSession? = lock.withLock {
        activeSessions[sessionId]?.session
    }

    fun activeSessions(): List<XrSession> = lock.withLock {
        activeSessions.values.map { it.session }
    }

    fun stepFrame(sessionId: String, predictedDisplayTimeMs: Double): XrFrame {
        val session = getSession(sessionId) ?: throw XrUnsupportedException(
            backendName = activeProvider().backendId,
            message = "No active XRSession found for id '$sessionId'.",
            domErrorName = "InvalidStateError"
        )
        return session.stepFrame(predictedDisplayTimeMs)
    }

    fun endSession(sessionId: String): Boolean {
        val session = getSession(sessionId) ?: return false
        session.endSync()
        return true
    }

    fun endAllSessions() {
        val snapshot = activeSessions()
        for (session in snapshot) {
            session.endSync()
        }
    }

    fun addDeviceChangeListener(listener: () -> Unit) {
        lock.withLock {
            if (listener !in deviceChangeListeners) {
                deviceChangeListeners.add(listener)
            }
        }
    }

    fun removeDeviceChangeListener(listener: () -> Unit) {
        lock.withLock {
            deviceChangeListeners.remove(listener)
        }
    }

    private fun notifyDeviceChangeListeners() {
        val snapshot = lock.withLock { deviceChangeListeners.toList() }
        for (listener in snapshot) {
            listener()
        }
    }

    companion object {
        val shared: XrSessionManager by lazy { XrSessionManager() }
    }
}
