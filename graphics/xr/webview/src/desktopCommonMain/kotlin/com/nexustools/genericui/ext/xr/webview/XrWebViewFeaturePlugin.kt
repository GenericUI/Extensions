package com.nexustools.genericui.ext.xr.webview

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePlugin
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.genericui.ext.xr.XrFrame
import com.nexustools.genericui.ext.xr.XrInputSource
import com.nexustools.genericui.ext.xr.XrPoint
import com.nexustools.genericui.ext.xr.XrPose
import com.nexustools.genericui.ext.xr.XrRigidTransform
import com.nexustools.genericui.ext.xr.XrSession
import com.nexustools.genericui.ext.xr.XrSessionManager
import com.nexustools.genericui.ext.xr.XrSessionMode
import com.nexustools.genericui.ext.xr.XrSessionOptions
import com.nexustools.genericui.ext.xr.XrUnsupportedException
import com.nexustools.genericui.ext.xr.XrView
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking

/**
 * [WebViewFeaturePlugin] (`genericui.xr`) bridging the W3C WebXR Device API (`navigator.xr`,
 * `XRSystem`, `XRSession`, `XRReferenceSpace`, `XRFrame`, `XRViewerPose`, `XRView`,
 * `XRRigidTransform`, `XRWebGLLayer`, `XRInputSource`, etc.) to [XrSessionManager].
 */
class XrWebViewFeaturePlugin(
    private val sessionManager: XrSessionManager = XrSessionManager.shared
) : WebViewFeaturePlugin {

    override val pluginId: String = PLUGIN_ID
    override val capabilityKey: String = WebViewCapabilities.FEATURE_XR
    override val defaultEnabled: Boolean = false

    private val lock = KNodePlatformLock()
    private val activeContextsByWebView = LinkedHashMap<String, WebViewHostPluginContext>()
    private val bridgesByRuntime = LinkedHashMap<WebViewWorkerRuntime, NjsXrBridge>()
    private val bridgesByEngine = LinkedHashMap<WebAlienDocumentEngine, NjsXrBridge>()
    private val sessionIdsByWebView = LinkedHashMap<String, MutableSet<String>>()
    private var deviceChangeListenerInstalled = false

    override fun installWorkerApis(context: WebViewWorkerPluginContext) {
        if (!context.capabilities.isEnabled(capabilityKey, defaultEnabled)) return
        val bridge = NjsXrBridge(context)
        lock.withLock {
            bridgesByRuntime[context.runtime] = bridge
            bridgesByEngine[context.engine] = bridge
        }
        bridge.install()
    }

    override fun hasPendingAsyncWork(runtime: WebViewWorkerRuntime): Boolean {
        val bridge = lock.withLock {
            bridgesByRuntime[runtime] ?: bridgesByEngine[runtime.engine]
        } ?: return false
        return bridge.hasPendingAsyncWork()
    }

    override fun onDocumentDisposed(engine: WebAlienDocumentEngine) {
        // CRITICAL: Never remove bridges or permanently dispose the plugin on navigation because
        // WebAlienDocumentEngine.replaceDocument calls onDocumentDisposed on every loadHtml().
        val bridge = lock.withLock {
            bridgesByEngine[engine]
        } ?: return
        bridge.resetForNewDocument()
    }

    override fun onHostSessionAttached(context: WebViewHostPluginContext) {
        val needListener = lock.withLock {
            activeContextsByWebView[context.webViewId] = context
            sessionIdsByWebView.getOrPut(context.webViewId) { LinkedHashSet() }
            if (!deviceChangeListenerInstalled) {
                deviceChangeListenerInstalled = true
                true
            } else {
                false
            }
        }
        if (needListener) {
            sessionManager.addDeviceChangeListener {
                emitDeviceChange()
            }
        }
    }

    override fun onHostSessionDetached(context: WebViewHostPluginContext) {
        val sessionsToEnd = lock.withLock {
            if (activeContextsByWebView[context.webViewId] === context) {
                activeContextsByWebView.remove(context.webViewId)
            }
            sessionIdsByWebView.remove(context.webViewId)?.toList().orEmpty()
        }
        for (sid in sessionsToEnd) {
            sessionManager.endSession(sid)
        }
    }

    override fun handleHostPluginRequest(
        requestId: String,
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue? = when (requestId) {
        CMD_IS_SUPPORTED -> handleIsSupported(payload)
        CMD_REQUEST_SESSION -> handleRequestSession(payload, context)
        CMD_STEP_FRAME -> handleStepFrame(payload)
        CMD_UPDATE_RENDER_STATE -> handleUpdateRenderState(payload)
        CMD_END_SESSION -> handleEndSession(payload, context)
        else -> null
    }

    /**
     * Emits a `devicechange` event to all attached desktop WebView worker sessions.
     */
    fun emitDeviceChange() {
        val contexts = lock.withLock { activeContextsByWebView.values.toList() }
        for (ctx in contexts) {
            ctx.emitWorkerPluginEvent(PLUGIN_ID, EVT_DEVICE_CHANGE, BinaryValue.ofObject(emptyMap()))
        }
    }

    private fun handleIsSupported(payload: BinaryValue?): BinaryValue {
        val modeName = payload?.get("mode")?.asString().orEmpty()
        val mode = XrSessionMode.fromWebName(modeName)
            ?: return BinaryValue.ofObject(
                linkedMapOf(
                    "ok" to BinaryValue.ofBoolean(false),
                    "errorName" to BinaryValue.ofString("TypeError"),
                    "message" to BinaryValue.ofString("Unknown XRSessionMode '$modeName'.")
                )
            )
        val supported = try {
            runBlocking { sessionManager.isSessionSupported(mode) }
        } catch (e: CancellationException) {
            throw e
        } catch (err: Error) {
            throw err
        } catch (_: XrUnsupportedException) {
            false
        } catch (_: Exception) {
            false
        }
        return BinaryValue.ofObject(
            linkedMapOf(
                "ok" to BinaryValue.ofBoolean(true),
                "supported" to BinaryValue.ofBoolean(supported)
            )
        )
    }

    private fun handleRequestSession(
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue {
        val modeName = payload?.get("mode")?.asString().orEmpty()
        val mode = XrSessionMode.fromWebName(modeName)
            ?: return encodeError("TypeError", "Invalid XRSessionMode '$modeName'.")
        val required = payload?.get("requiredFeatures")?.arrayElements
            ?.mapNotNull { it.asString() }
            .orEmpty()
        val optional = payload?.get("optionalFeatures")?.arrayElements
            ?.mapNotNull { it.asString() }
            .orEmpty()

        return try {
            val session = runBlocking {
                sessionManager.requestSession(
                    mode = mode,
                    options = XrSessionOptions(requiredFeatures = required, optionalFeatures = optional)
                )
            }
            lock.withLock {
                sessionIdsByWebView.getOrPut(context.webViewId) { LinkedHashSet() }.add(session.sessionId)
            }
            session.addEndListener { endedSession ->
                lock.withLock {
                    sessionIdsByWebView[context.webViewId]?.remove(endedSession.sessionId)
                }
                context.emitWorkerPluginEvent(
                    PLUGIN_ID,
                    EVT_SESSION_ENDED,
                    BinaryValue.ofObject(linkedMapOf("sessionId" to BinaryValue.ofString(endedSession.sessionId)))
                )
            }
            encodeSessionDescriptor(session)
        } catch (e: CancellationException) {
            throw e
        } catch (err: Error) {
            throw err
        } catch (ex: XrUnsupportedException) {
            encodeError(ex.domErrorName, ex.message ?: "XR session request rejected.")
        } catch (t: Exception) {
            encodeError("NotSupportedError", t.message ?: "XR session request failed.")
        }
    }

    private fun handleStepFrame(payload: BinaryValue?): BinaryValue {
        val sessionId = payload?.get("sessionId")?.asString()
            ?: return encodeError("InvalidStateError", "Missing sessionId in stepFrame.")
        val predictedTimeMs = payload["predictedDisplayTimeMs"]?.asDouble() ?: 0.0
        val session = sessionManager.getSession(sessionId)
            ?: return encodeError("InvalidStateError", "XRSession '$sessionId' is not active.")
        if (session.isEnded) {
            return encodeError("InvalidStateError", "XRSession '$sessionId' has ended.")
        }

        val depthNear = payload["depthNear"]?.asDouble()
        val depthFar = payload["depthFar"]?.asDouble()
        val fov = payload["inlineVerticalFieldOfView"]?.takeIf { !it.isNull }?.asDouble()
        val layerW = payload["baseLayerWidth"]?.asInt()
        val layerH = payload["baseLayerHeight"]?.asInt()
        if (depthNear != null || depthFar != null || fov != null || layerW != null || layerH != null) {
            session.updateRenderState(
                depthNear = depthNear,
                depthFar = depthFar,
                inlineVerticalFieldOfView = fov,
                baseLayerWidth = layerW,
                baseLayerHeight = layerH
            )
        }

        return try {
            val frame = session.stepFrame(predictedTimeMs)
            encodeFrameResult(session, frame)
        } catch (e: CancellationException) {
            throw e
        } catch (err: Error) {
            throw err
        } catch (ex: XrUnsupportedException) {
            encodeError(ex.domErrorName, ex.message ?: "Failed stepping XR frame.")
        } catch (t: Exception) {
            encodeError("InvalidStateError", t.message ?: "Failed stepping XR frame.")
        }
    }

    private fun handleUpdateRenderState(payload: BinaryValue?): BinaryValue {
        val sessionId = payload?.get("sessionId")?.asString()
            ?: return encodeError("InvalidStateError", "Missing sessionId in updateRenderState.")
        val session = sessionManager.getSession(sessionId)
            ?: return encodeError("InvalidStateError", "XRSession '$sessionId' is not active.")
        return try {
            session.updateRenderState(
                depthNear = payload["depthNear"]?.takeIf { !it.isNull }?.asDouble(),
                depthFar = payload["depthFar"]?.takeIf { !it.isNull }?.asDouble(),
                inlineVerticalFieldOfView = payload["inlineVerticalFieldOfView"]?.takeIf { !it.isNull }?.asDouble(),
                baseLayerWidth = payload["baseLayerWidth"]?.takeIf { !it.isNull }?.asInt(),
                baseLayerHeight = payload["baseLayerHeight"]?.takeIf { !it.isNull }?.asInt()
            )
            BinaryValue.ofObject(linkedMapOf("ok" to BinaryValue.ofBoolean(true)))
        } catch (ex: XrUnsupportedException) {
            encodeError(ex.domErrorName, ex.message ?: "Failed updating XR renderState.")
        }
    }

    private fun handleEndSession(
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue {
        val sessionId = payload?.get("sessionId")?.asString()
            ?: return BinaryValue.ofObject(linkedMapOf("ok" to BinaryValue.ofBoolean(false)))
        lock.withLock {
            sessionIdsByWebView[context.webViewId]?.remove(sessionId)
        }
        val ended = sessionManager.endSession(sessionId)
        return BinaryValue.ofObject(linkedMapOf("ok" to BinaryValue.ofBoolean(ended)))
    }

    private fun encodeSessionDescriptor(session: XrSession): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "ok" to BinaryValue.ofBoolean(true),
            "sessionId" to BinaryValue.ofString(session.sessionId),
            "mode" to BinaryValue.ofString(session.mode.webName),
            "environmentBlendMode" to BinaryValue.ofString(session.environmentBlendMode.webName),
            "visibilityState" to BinaryValue.ofString(session.visibilityState.webName),
            "enabledFeatures" to BinaryValue.ofArray(session.enabledFeatures.map { BinaryValue.ofString(it) }),
            "supportedReferenceSpaces" to BinaryValue.ofArray(
                session.supportedReferenceSpaces.map { BinaryValue.ofString(it.webName) }
            ),
            "boundsGeometry" to BinaryValue.ofArray(session.boundsGeometry.map(::encodePoint)),
            "renderState" to BinaryValue.ofObject(
                linkedMapOf(
                    "depthNear" to BinaryValue.ofDouble(session.renderState.depthNear),
                    "depthFar" to BinaryValue.ofDouble(session.renderState.depthFar),
                    "inlineVerticalFieldOfView" to (
                        session.renderState.inlineVerticalFieldOfView?.let { BinaryValue.ofDouble(it) }
                            ?: BinaryValue.Null
                        )
                )
            )
        )
    )

    private fun encodeFrameResult(session: XrSession, frame: XrFrame): BinaryValue {
        val viewerPose = frame.getViewerPose()
        val out = linkedMapOf<String, BinaryValue>(
            "ok" to BinaryValue.ofBoolean(true),
            "predictedDisplayTimeMs" to BinaryValue.ofDouble(frame.predictedDisplayTimeMs),
            "visibilityState" to BinaryValue.ofString(session.visibilityState.webName),
            "inputSources" to BinaryValue.ofArray(frame.inputSources.map(::encodeInputSource))
        )
        if (viewerPose != null) {
            out["viewerPose"] = BinaryValue.ofObject(
                linkedMapOf(
                    "transform" to encodeTransform(viewerPose.transform),
                    "emulatedPosition" to BinaryValue.ofBoolean(viewerPose.emulatedPosition),
                    "views" to BinaryValue.ofArray(viewerPose.views.map(::encodeView))
                )
            )
        } else {
            out["viewerPose"] = BinaryValue.Null
        }
        return BinaryValue.ofObject(out)
    }

    private fun encodeView(view: XrView): BinaryValue {
        val proj = view.projectionMatrix
        val map = linkedMapOf<String, BinaryValue>(
            "eye" to BinaryValue.ofString(view.eye.webName),
            "transform" to encodeTransform(view.transform),
            "projectionMatrix" to BinaryValue.ofArray(proj.map { BinaryValue.ofDouble(it.toDouble()) })
        )
        view.recommendedViewportScale?.let {
            map["recommendedViewportScale"] = BinaryValue.ofDouble(it)
        }
        return BinaryValue.ofObject(map)
    }

    private fun encodeInputSource(src: XrInputSource): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "id" to BinaryValue.ofString(src.id),
            "handedness" to BinaryValue.ofString(src.handedness.webName),
            "targetRayMode" to BinaryValue.ofString(src.targetRayMode.webName),
            "profiles" to BinaryValue.ofArray(src.profiles.map { BinaryValue.ofString(it) }),
            "targetRayPose" to (src.targetRayPose?.let(::encodePose) ?: BinaryValue.Null),
            "gripPose" to (src.gripPose?.let(::encodePose) ?: BinaryValue.Null),
            "selectPressed" to BinaryValue.ofBoolean(src.selectPressed),
            "squeezePressed" to BinaryValue.ofBoolean(src.squeezePressed)
        )
    )

    private fun encodePose(pose: XrPose): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "transform" to encodeTransform(pose.transform),
            "emulatedPosition" to BinaryValue.ofBoolean(pose.emulatedPosition)
        )
    )

    private fun encodeTransform(tf: XrRigidTransform): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "position" to encodePoint(tf.position),
            "orientation" to BinaryValue.ofObject(
                linkedMapOf(
                    "x" to BinaryValue.ofDouble(tf.orientation.x),
                    "y" to BinaryValue.ofDouble(tf.orientation.y),
                    "z" to BinaryValue.ofDouble(tf.orientation.z),
                    "w" to BinaryValue.ofDouble(tf.orientation.w)
                )
            )
        )
    )

    private fun encodePoint(pt: XrPoint): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "x" to BinaryValue.ofDouble(pt.x),
            "y" to BinaryValue.ofDouble(pt.y),
            "z" to BinaryValue.ofDouble(pt.z),
            "w" to BinaryValue.ofDouble(pt.w)
        )
    )

    private fun encodeError(errorName: String, message: String): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "ok" to BinaryValue.ofBoolean(false),
            "errorName" to BinaryValue.ofString(errorName),
            "message" to BinaryValue.ofString(message)
        )
    )

    companion object {
        const val PLUGIN_ID: String = "genericui.xr"
        const val CMD_IS_SUPPORTED: String = "isSupported"
        const val CMD_REQUEST_SESSION: String = "requestSession"
        const val CMD_STEP_FRAME: String = "stepFrame"
        const val CMD_UPDATE_RENDER_STATE: String = "updateRenderState"
        const val CMD_END_SESSION: String = "endSession"
        const val EVT_DEVICE_CHANGE: String = "devicechange"
        const val EVT_SESSION_ENDED: String = "sessionended"
    }
}
