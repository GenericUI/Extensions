package com.nexustools.genericui.ext.xr

import com.nexustools.knode.runtime.KNodePlatformLock

/**
 * Active WebXR / OpenXR presentation session (`XRSession`).
 */
class XrSession internal constructor(
    val sessionId: String,
    val mode: XrSessionMode,
    val environmentBlendMode: XrEnvironmentBlendMode,
    initialVisibilityState: XrVisibilityState,
    val enabledFeatures: Set<String>,
    val supportedReferenceSpaces: Set<XrReferenceSpaceType>,
    val boundsGeometry: List<XrPoint>,
    private val stepFrameHandler: (sessionId: String, predictedDisplayTimeMs: Double, renderState: XrRenderState) -> XrFrameSnapshot,
    private val updateRenderStateHandler: (sessionId: String, renderState: XrRenderState) -> Unit,
    private val endSessionHandler: (sessionId: String) -> Unit
) {
    private val lock = KNodePlatformLock()
    private var currentVisibilityState: XrVisibilityState = initialVisibilityState
    private var currentRenderState: XrRenderState = XrRenderState()
    private var currentInputSources: List<XrInputSource> = emptyList()
    private var ended: Boolean = false
    private val endListeners = ArrayList<(XrSession) -> Unit>()

    val visibilityState: XrVisibilityState
        get() = lock.withLock { currentVisibilityState }

    val renderState: XrRenderState
        get() = lock.withLock { currentRenderState }

    val inputSources: List<XrInputSource>
        get() = lock.withLock { currentInputSources }

    val isEnded: Boolean
        get() = lock.withLock { ended }

    /**
     * Updates active clip planes, inline FOV, or base layer dimensions (`updateRenderState`).
     */
    fun updateRenderState(
        depthNear: Double? = null,
        depthFar: Double? = null,
        inlineVerticalFieldOfView: Double? = null,
        baseLayerWidth: Int? = null,
        baseLayerHeight: Int? = null
    ) {
        val updated = lock.withLock {
            if (ended) {
                throw XrUnsupportedException(
                    backendName = "xr-session",
                    message = "Cannot updateRenderState on an ended XRSession.",
                    domErrorName = "InvalidStateError"
                )
            }
            val next = currentRenderState.copy(
                depthNear = depthNear ?: currentRenderState.depthNear,
                depthFar = depthFar ?: currentRenderState.depthFar,
                inlineVerticalFieldOfView = inlineVerticalFieldOfView ?: currentRenderState.inlineVerticalFieldOfView,
                baseLayerWidth = baseLayerWidth ?: currentRenderState.baseLayerWidth,
                baseLayerHeight = baseLayerHeight ?: currentRenderState.baseLayerHeight
            )
            currentRenderState = next
            next
        }
        updateRenderStateHandler(sessionId, updated)
    }

    /**
     * Requests a coordinate [XrReferenceSpace] supported by this session (`requestReferenceSpace`).
     */
    suspend fun requestReferenceSpace(type: XrReferenceSpaceType): XrReferenceSpace =
        requestReferenceSpaceSync(type)

    /**
     * Synchronously resolves a coordinate [XrReferenceSpace] supported by this session.
     */
    fun requestReferenceSpaceSync(type: XrReferenceSpaceType): XrReferenceSpace {
        if (isEnded) {
            throw XrUnsupportedException(
                backendName = "xr-session",
                message = "Cannot requestReferenceSpace on an ended XRSession.",
                domErrorName = "InvalidStateError"
            )
        }
        if (type !in supportedReferenceSpaces) {
            throw XrUnsupportedException(
                backendName = "xr-session",
                message = "Reference space '${type.webName}' is not supported by this XRSession.",
                domErrorName = "NotSupportedError"
            )
        }
        val bounds = if (type == XrReferenceSpaceType.BOUNDED_FLOOR) boundsGeometry else emptyList()
        return XrReferenceSpace(type = type, originOffset = XrRigidTransform.IDENTITY, boundsGeometry = bounds)
    }

    /**
     * Advances the session by one display frame and returns an [XrFrame] snapshot.
     */
    fun stepFrame(predictedDisplayTimeMs: Double): XrFrame {
        val state = lock.withLock {
            if (ended) {
                throw XrUnsupportedException(
                    backendName = "xr-session",
                    message = "Cannot stepFrame on an ended XRSession.",
                    domErrorName = "InvalidStateError"
                )
            }
            currentRenderState
        }
        val snapshot = stepFrameHandler(sessionId, predictedDisplayTimeMs, state)
        lock.withLock {
            currentVisibilityState = snapshot.visibilityState
            currentInputSources = snapshot.inputSources
        }
        return XrFrame(this, snapshot.predictedDisplayTimeMs, snapshot)
    }

    /**
     * Ends this XR session and notifies registered end listeners (`XRSession.end()`).
     */
    suspend fun end() {
        endSync()
    }

    /**
     * Synchronously ends this XR session and notifies registered end listeners.
     */
    fun endSync() {
        val listeners = lock.withLock {
            if (ended) {
                null
            } else {
                ended = true
                endListeners.toList()
            }
        } ?: return
        endSessionHandler(sessionId)
        for (listener in listeners) {
            listener(this)
        }
    }

    fun addEndListener(listener: (XrSession) -> Unit) {
        lock.withLock {
            if (listener !in endListeners) {
                endListeners.add(listener)
            }
        }
    }

    fun removeEndListener(listener: (XrSession) -> Unit) {
        lock.withLock {
            endListeners.remove(listener)
        }
    }
}
