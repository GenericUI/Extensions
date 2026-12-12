@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@JsFun("() => typeof navigator !== 'undefined' && navigator !== null && typeof navigator.xr !== 'undefined' && navigator.xr !== null")
private external fun wasmHasNavigatorXr(): Boolean

@JsFun("(modeName, onResult) => { " +
    "if (typeof navigator === 'undefined' || !navigator || !navigator.xr || typeof navigator.xr.isSessionSupported !== 'function') { onResult(false); return; } " +
    "navigator.xr.isSessionSupported(modeName).then(v => onResult(!!v), () => onResult(false)); " +
    "}")
private external fun wasmIsSessionSupported(modeName: String, onResult: (Boolean) -> Unit)

@JsFun("(modeName, reqCsv, optCsv, onOk, onErr) => { " +
    "if (typeof navigator === 'undefined' || !navigator || !navigator.xr || typeof navigator.xr.requestSession !== 'function') { " +
    "  onErr('NotSupportedError', 'Browser navigator.xr is unavailable.'); return; " +
    "} " +
    "const opts = {}; " +
    "if (reqCsv.length > 0) opts.requiredFeatures = reqCsv.split(','); " +
    "if (optCsv.length > 0) opts.optionalFeatures = optCsv.split(','); " +
    "if (!globalThis.__genericUiXrSessions) globalThis.__genericUiXrSessions = {}; " +
    "navigator.xr.requestSession(modeName, opts).then(s => { " +
    "  const sid = 'webxr-wasm-' + (Object.keys(globalThis.__genericUiXrSessions).length + 1); " +
    "  globalThis.__genericUiXrSessions[sid] = s; " +
    "  onOk(sid, String(s.environmentBlendMode || 'opaque'), String(s.visibilityState || 'visible')); " +
    "}, e => { " +
    "  const n = (e && e.name) ? String(e.name) : 'NotSupportedError'; " +
    "  const m = (e && e.message) ? String(e.message) : 'navigator.xr.requestSession rejected.'; " +
    "  onErr(n, m); " +
    "}); " +
    "}")
private external fun wasmRequestSession(
    modeName: String,
    reqCsv: String,
    optCsv: String,
    onOk: (String, String, String) -> Unit,
    onErr: (String, String) -> Unit
)

@JsFun("(sid) => { " +
    "const map = typeof globalThis !== 'undefined' && globalThis.__genericUiXrSessions; " +
    "const s = map && map[sid]; " +
    "return s ? String(s.visibilityState || 'visible') : ''; " +
    "}")
private external fun wasmSessionVisibilityState(sid: String): String

@JsFun("(sid) => { " +
    "const map = typeof globalThis !== 'undefined' && globalThis.__genericUiXrSessions; " +
    "const s = map && map[sid]; " +
    "if (s) { delete map[sid]; try { s.end(); } catch (_) {} } " +
    "}")
private external fun wasmEndSession(sid: String)

internal actual object WebXrBridge {
    actual fun hasNavigatorXr(): Boolean = wasmHasNavigatorXr()

    actual suspend fun isSessionSupported(mode: XrSessionMode): Boolean {
        if (!wasmHasNavigatorXr()) return false
        return suspendCancellableCoroutine { cont ->
            wasmIsSessionSupported(mode.webName) { supported ->
                if (cont.isActive) cont.resume(supported)
            }
        }
    }

    actual suspend fun requestSession(
        mode: XrSessionMode,
        options: XrSessionOptions
    ): XrProviderSession {
        if (!wasmHasNavigatorXr()) {
            throw XrUnsupportedException(
                backendName = "web-navigator-xr",
                message = "Browser navigator.xr is unavailable.",
                domErrorName = "NotSupportedError"
            )
        }
        return suspendCancellableCoroutine { cont ->
            wasmRequestSession(
                mode.webName,
                options.requiredFeatures.joinToString(","),
                options.optionalFeatures.joinToString(","),
                onOk = { sid, blendStr, visStr ->
                    if (cont.isActive) {
                        cont.resume(
                            XrProviderSession(
                                sessionId = sid,
                                mode = mode,
                                environmentBlendMode = XrEnvironmentBlendMode.fromWebName(blendStr)
                                    ?: XrEnvironmentBlendMode.OPAQUE,
                                visibilityState = XrVisibilityState.fromWebName(visStr)
                                    ?: XrVisibilityState.VISIBLE,
                                enabledFeatures = (options.requiredFeatures + options.optionalFeatures).toSet(),
                                supportedReferenceSpaces = setOf(
                                    XrReferenceSpaceType.VIEWER,
                                    XrReferenceSpaceType.LOCAL,
                                    XrReferenceSpaceType.LOCAL_FLOOR
                                )
                            )
                        )
                    }
                },
                onErr = { errName, msg ->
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
        val visStr = wasmSessionVisibilityState(sessionId)
        if (visStr.isEmpty()) {
            throw XrUnsupportedException(
                backendName = "web-navigator-xr",
                message = "WebXR session '$sessionId' is no longer active.",
                domErrorName = "InvalidStateError"
            )
        }
        return XrFrameSnapshot(
            predictedDisplayTimeMs = predictedDisplayTimeMs,
            viewerPose = null,
            inputSources = emptyList(),
            visibilityState = XrVisibilityState.fromWebName(visStr) ?: XrVisibilityState.VISIBLE
        )
    }

    actual fun endSession(sessionId: String) {
        wasmEndSession(sessionId)
    }
}
