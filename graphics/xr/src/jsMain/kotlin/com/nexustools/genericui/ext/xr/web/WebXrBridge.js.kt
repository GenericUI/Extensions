package com.nexustools.genericui.ext.xr.web

import com.nexustools.genericui.ext.xr.XrEnvironmentBlendMode
import com.nexustools.genericui.ext.xr.XrFrameSnapshot
import com.nexustools.genericui.ext.xr.XrProviderSession
import com.nexustools.genericui.ext.xr.XrReferenceSpaceType
import com.nexustools.genericui.ext.xr.XrRenderState
import com.nexustools.genericui.ext.xr.XrSessionMode
import com.nexustools.genericui.ext.xr.XrSessionOptions
import com.nexustools.genericui.ext.xr.XrUnsupportedException
import com.nexustools.genericui.ext.xr.XrVisibilityState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal actual object WebXrBridge {
    private val sessions = LinkedHashMap<String, dynamic>()
    private var nextSessionSeq: Int = 1

    actual fun hasNavigatorXr(): Boolean =
        js("typeof navigator !== 'undefined' && navigator !== null && typeof navigator.xr !== 'undefined' && navigator.xr !== null") as Boolean

    actual suspend fun isSessionSupported(mode: XrSessionMode): Boolean {
        if (!hasNavigatorXr()) return false
        return suspendCancellableCoroutine { cont ->
            val xr: dynamic = js("navigator.xr")
            val promise: dynamic = xr.isSessionSupported(mode.webName)
            promise.then(
                { supported: dynamic ->
                    if (cont.isActive) cont.resume((supported as? Boolean) == true)
                },
                { _: dynamic ->
                    if (cont.isActive) cont.resume(false)
                }
            )
        }
    }

    actual suspend fun requestSession(
        mode: XrSessionMode,
        options: XrSessionOptions
    ): XrProviderSession {
        if (!hasNavigatorXr()) {
            throw XrUnsupportedException(
                backendName = "web-navigator-xr",
                message = "Browser navigator.xr is unavailable.",
                domErrorName = "NotSupportedError"
            )
        }
        return suspendCancellableCoroutine { cont ->
            val xr: dynamic = js("navigator.xr")
            val jsOpts: dynamic = js("({})")
            if (options.requiredFeatures.isNotEmpty()) {
                val reqArr: dynamic = js("([])")
                for (f in options.requiredFeatures) reqArr.push(f)
                jsOpts.requiredFeatures = reqArr
            }
            if (options.optionalFeatures.isNotEmpty()) {
                val optArr: dynamic = js("([])")
                for (f in options.optionalFeatures) optArr.push(f)
                jsOpts.optionalFeatures = optArr
            }
            val promise: dynamic = xr.requestSession(mode.webName, jsOpts)
            promise.then(
                { session: dynamic ->
                    val sid = "webxr-${nextSessionSeq++}"
                    sessions[sid] = session
                    val blendStr = (session.environmentBlendMode as? String) ?: "opaque"
                    val visStr = (session.visibilityState as? String) ?: "visible"
                    val descriptor = XrProviderSession(
                        sessionId = sid,
                        mode = mode,
                        environmentBlendMode = XrEnvironmentBlendMode.fromWebName(blendStr) ?: XrEnvironmentBlendMode.OPAQUE,
                        visibilityState = XrVisibilityState.fromWebName(visStr) ?: XrVisibilityState.VISIBLE,
                        enabledFeatures = (options.requiredFeatures + options.optionalFeatures).toSet(),
                        supportedReferenceSpaces = setOf(
                            XrReferenceSpaceType.VIEWER,
                            XrReferenceSpaceType.LOCAL,
                            XrReferenceSpaceType.LOCAL_FLOOR
                        )
                    )
                    if (cont.isActive) cont.resume(descriptor)
                },
                { err: dynamic ->
                    val errName = (err?.name as? String) ?: "NotSupportedError"
                    val msg = (err?.message as? String) ?: "navigator.xr.requestSession rejected."
                    if (cont.isActive) {
                        cont.resumeWithException(
                            XrUnsupportedException(
                                backendName = "web-navigator-xr",
                                message = msg,
                                domErrorName = errName
                            )
                        )
                    }
                }
            )
        }
    }

    actual fun stepFrame(
        sessionId: String,
        predictedDisplayTimeMs: Double,
        renderState: XrRenderState
    ): XrFrameSnapshot {
        val session = sessions[sessionId] ?: throw XrUnsupportedException(
            backendName = "web-navigator-xr",
            message = "WebXR session '$sessionId' is no longer active.",
            domErrorName = "InvalidStateError"
        )
        val visStr = (session.visibilityState as? String) ?: "visible"
        return XrFrameSnapshot(
            predictedDisplayTimeMs = predictedDisplayTimeMs,
            viewerPose = null,
            inputSources = emptyList(),
            visibilityState = XrVisibilityState.fromWebName(visStr) ?: XrVisibilityState.VISIBLE
        )
    }

    actual fun endSession(sessionId: String) {
        val session = sessions.remove(sessionId) ?: return
        try {
            session.end()
        } catch (e: CancellationException) {
            throw e
        } catch (err: Error) {
            throw err
        } catch (t: Throwable) {
            // Browser XRSession.end() may reject when the session already closed.
            val consoleObj: dynamic = js("typeof console !== 'undefined' ? console : null")
            if (consoleObj != null && jsTypeOf(consoleObj.warn) == "function") {
                consoleObj.warn("[WebXrBridge] endSession failed:", t)
            }
        }
    }
}
