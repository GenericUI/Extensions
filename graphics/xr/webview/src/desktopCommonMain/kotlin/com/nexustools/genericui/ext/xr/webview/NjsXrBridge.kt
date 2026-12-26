package com.nexustools.genericui.ext.xr.webview

import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.genericui.ext.xr.XrEye
import com.nexustools.genericui.ext.xr.XrFrame
import com.nexustools.genericui.ext.xr.XrFrameSnapshot
import com.nexustools.genericui.ext.xr.XrHandedness
import com.nexustools.genericui.ext.xr.XrInputSource
import com.nexustools.genericui.ext.xr.XrPoint
import com.nexustools.genericui.ext.xr.XrPose
import com.nexustools.genericui.ext.xr.XrQuaternion
import com.nexustools.genericui.ext.xr.XrReferenceSpace
import com.nexustools.genericui.ext.xr.XrReferenceSpaceType
import com.nexustools.genericui.ext.xr.XrRenderState
import com.nexustools.genericui.ext.xr.XrRigidTransform
import com.nexustools.genericui.ext.xr.XrSession
import com.nexustools.genericui.ext.xr.XrSessionMode
import com.nexustools.genericui.ext.xr.XrTargetRayMode
import com.nexustools.genericui.ext.xr.XrView
import com.nexustools.genericui.ext.xr.XrViewerPose
import com.nexustools.genericui.ext.xr.XrVisibilityState
import com.nexustools.genericui.ext.xr.XrEnvironmentBlendMode
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.Float32Array
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined
import kotlinx.coroutines.CancellationException

/**
 * Installs the W3C WebXR Device API (`navigator.xr`, `XRSystem`, `XRSession`, `XRRenderState`,
 * `XRSpace`, `XRReferenceSpace`, `XRBoundedReferenceSpace`, `XRFrame`, `XRPose`, `XRViewerPose`,
 * `XRView`, `XRRigidTransform`, `XRViewport`, `XRWebGLLayer`, `XRInputSource`, `XRInputSourceArray`,
 * `XRSessionEvent`, `XRInputSourceEvent`, `XRReferenceSpaceEvent`, and `DOMPointReadOnly`) onto
 * an isolated desktop WebView NJS worker runtime.
 */
internal class NjsXrBridge(
    private val context: WebViewWorkerPluginContext
) {
    private sealed class SpaceBinding {
        class Reference(
            val sessionState: SessionState,
            val space: XrReferenceSpace
        ) : SpaceBinding()

        class InputRay(
            val sessionState: SessionState,
            val sourceId: String,
            val isGrip: Boolean
        ) : SpaceBinding()
    }

    private class InputSourceBinding(
        val id: String,
        val jsObject: GenericObject,
        val raySpaceJs: GenericObject,
        val gripSpaceJs: GenericObject?,
        var selectPressed: Boolean = false,
        var squeezePressed: Boolean = false
    )

    private class LayerBinding(
        val sessionState: SessionState,
        val framebufferWidth: Int,
        val framebufferHeight: Int,
        val antialias: Boolean,
        val ignoreDepthValues: Boolean,
        val fixedFoveation: Double
    )

    private class FrameState(
        val sessionState: SessionState,
        val domainFrame: XrFrame,
        var active: Boolean = true
    )

    private class SessionState(
        val sessionId: String,
        val mode: XrSessionMode,
        val environmentBlendMode: XrEnvironmentBlendMode,
        var visibilityState: XrVisibilityState,
        val enabledFeatures: Set<String>,
        val supportedReferenceSpaces: Set<XrReferenceSpaceType>,
        val boundsGeometry: List<XrPoint>,
        val jsObject: GenericObject,
        val renderStateJs: GenericObject,
        val inputSourcesJs: GenericObject
    ) {
        var ended: Boolean = false
        var endFinalized: Boolean = false
        var depthNear: Double = 0.1
        var depthFar: Double = 1000.0
        var inlineVerticalFov: Double? = null
        var baseLayerJs: BaseObject = Null
        var baseLayerWidth: Int = 1024
        var baseLayerHeight: Int = 1024

        val rafCallbacks = LinkedHashMap<Int, BaseFunction>()
        val cancelledHandlesInTick = HashSet<Int>()
        var nextRafHandle: Int = 1
        var rafScheduledWithScheduler: Boolean = false
        var schedulerRafId: Int? = null

        val inputBindingsById = LinkedHashMap<String, InputSourceBinding>()
        var lastSnapshot: XrFrameSnapshot? = null

        val domainSession: XrSession by lazy {
            XrSession(
                sessionId = sessionId,
                mode = mode,
                environmentBlendMode = environmentBlendMode,
                initialVisibilityState = visibilityState,
                enabledFeatures = enabledFeatures,
                supportedReferenceSpaces = supportedReferenceSpaces,
                boundsGeometry = boundsGeometry,
                stepFrameHandler = { _, timeMs, _ ->
                    lastSnapshot ?: XrFrameSnapshot(timeMs, null)
                },
                updateRenderStateHandler = { _, _ -> },
                endSessionHandler = {}
            )
        }
    }

    private val jsGlobal = context.jsGlobal

    private lateinit var domPointReadOnlyCtor: AbstractFunction
    private lateinit var xrSystemCtor: AbstractFunction
    private lateinit var xrSessionCtor: AbstractFunction
    private lateinit var xrRenderStateCtor: AbstractFunction
    private lateinit var xrSpaceCtor: AbstractFunction
    private lateinit var xrReferenceSpaceCtor: AbstractFunction
    private lateinit var xrBoundedReferenceSpaceCtor: AbstractFunction
    private lateinit var xrFrameCtor: AbstractFunction
    private lateinit var xrPoseCtor: AbstractFunction
    private lateinit var xrViewerPoseCtor: AbstractFunction
    private lateinit var xrViewCtor: AbstractFunction
    private lateinit var xrRigidTransformCtor: AbstractFunction
    private lateinit var xrViewportCtor: AbstractFunction
    private lateinit var xrWebGlLayerCtor: AbstractFunction
    private lateinit var xrInputSourceCtor: AbstractFunction
    private lateinit var xrInputSourceArrayCtor: AbstractFunction
    private lateinit var xrSessionEventCtor: AbstractFunction
    private lateinit var xrInputSourceEventCtor: AbstractFunction
    private lateinit var xrReferenceSpaceEventCtor: AbstractFunction

    private lateinit var xrSystemObj: GenericObject

    private val sessionsById = LinkedHashMap<String, SessionState>()
    private val sessionsByJs = LinkedHashMap<BaseObject, SessionState>()
    private val transformsByJs = LinkedHashMap<BaseObject, XrRigidTransform>()
    private val spacesByJs = LinkedHashMap<BaseObject, SpaceBinding>()
    private val framesByJs = LinkedHashMap<BaseObject, FrameState>()
    private val viewsByJs = LinkedHashMap<BaseObject, XrView>()
    private val layersByJs = LinkedHashMap<BaseObject, LayerBinding>()
    private var docEpoch: Int = 0

    fun install() {
        val eventCtor = jsGlobal.get("Event", Scopable.OR_NULL) as? BaseFunction
        val eventTargetCtor = jsGlobal.get("EventTarget", Scopable.OR_NULL) as? BaseFunction
        val eventProto = eventCtor?.prototype()
        val eventTargetProto = eventTargetCtor?.prototype()

        installDomPointReadOnly()
        installRigidTransformAndViewport()
        installPosesAndViews()
        installSpacesAndEvents(eventProto, eventTargetProto)
        installInputAndRenderStateAndLayer()
        installSessionAndFrameAndSystem(eventTargetProto)

        val navObj = context.windowObj.get("navigator", Scopable.OR_NULL) as? GenericObject
        navObj?.defineProperty(
            "xr",
            fn("get_xr") { _, _ -> xrSystemObj },
            jsGlobal.NOOP
        )

        context.addHostEventListener(XrWebViewFeaturePlugin.PLUGIN_ID) { eventName, payload ->
            when (eventName) {
                XrWebViewFeaturePlugin.EVT_DEVICE_CHANGE -> {
                    context.scheduler.queueMicrotask {
                        val evt = context.events.createSimpleEvent("devicechange", bubbles = false, cancelable = false)
                        evt.setHidden("isTrusted", jsGlobal.wrap(true))
                        context.events.dispatchEventObject(xrSystemObj, evt)
                    }
                }
                XrWebViewFeaturePlugin.EVT_SESSION_ENDED -> {
                    val sid = payload?.get("sessionId")?.asString() ?: return@addHostEventListener
                    val state = sessionsById[sid] ?: return@addHostEventListener
                    if (!state.endFinalized) {
                        state.ended = true
                        val epoch = docEpoch
                        context.scheduler.queueMicrotask {
                            if (docEpoch == epoch) {
                                finalizeSessionEnd(state, notifyHost = false)
                            }
                        }
                    }
                }
            }
        }
    }

    fun hasPendingAsyncWork(): Boolean =
        sessionsById.values.any { !it.ended && it.rafCallbacks.isNotEmpty() }

    fun resetForNewDocument() {
        docEpoch++
        val active = sessionsById.values.toList()
        for (state in active) {
            state.schedulerRafId?.let { context.scheduler.cancelAnimationFrame(it) }
            state.schedulerRafId = null
            state.rafScheduledWithScheduler = false
            state.rafCallbacks.clear()
            state.ended = true
            state.endFinalized = true
            try {
                context.sendHostPluginRequest(
                    XrWebViewFeaturePlugin.PLUGIN_ID,
                    XrWebViewFeaturePlugin.CMD_END_SESSION,
                    BinaryValue.ofObject(linkedMapOf("sessionId" to BinaryValue.ofString(state.sessionId)))
                )
            } catch (e: CancellationException) {
                throw e
            } catch (err: Error) {
                throw err
            } catch (t: Exception) {
                context.consoleLogger("warn", "Failed ending XR session '${state.sessionId}': ${t.message}")
            }
        }
        sessionsById.clear()
        sessionsByJs.clear()
        transformsByJs.clear()
        spacesByJs.clear()
        framesByJs.clear()
        viewsByJs.clear()
        layersByJs.clear()
    }

    private fun installDomPointReadOnly() {
        val existing = jsGlobal.get("DOMPointReadOnly", Scopable.OR_NULL) as? AbstractFunction
        if (existing != null) {
            domPointReadOnlyCtor = existing
            return
        }
        domPointReadOnlyCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Failed to construct 'DOMPointReadOnly': Please use the 'new' operator.")

            override fun construct(vararg params: BaseObject): BaseObject {
                val x = readNum(params.getOrNull(0), 0.0)
                val y = readNum(params.getOrNull(1), 0.0)
                val z = readNum(params.getOrNull(2), 0.0)
                val w = readNum(params.getOrNull(3), 1.0)
                return buildDomPointObject(XrPoint(x, y, z, w))
            }

            override fun name(): String = "DOMPointReadOnly"
        }
        domPointReadOnlyCtor.setHidden("fromPoint", fn("fromPoint") { _, params ->
            val p = params.getOrNull(0)
            val pt = readPointInit(p, defaultW = 1.0)
            buildDomPointObject(pt)
        })
        registerGlobal("DOMPointReadOnly", domPointReadOnlyCtor)
    }

    private fun installRigidTransformAndViewport() {
        xrRigidTransformCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Failed to construct 'XRRigidTransform': Please use the 'new' operator.")

            override fun construct(vararg params: BaseObject): BaseObject {
                val posInit = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }
                val oriInit = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
                val pos = if (posInit != null) readPointInit(posInit, defaultW = 1.0) else XrPoint(0.0, 0.0, 0.0, 1.0)
                val oriPt = if (oriInit != null) readPointInit(oriInit, defaultW = 1.0) else XrPoint(0.0, 0.0, 0.0, 1.0)
                val tf = XrRigidTransform(
                    position = XrPoint(pos.x, pos.y, pos.z, 1.0),
                    orientation = XrQuaternion(oriPt.x, oriPt.y, oriPt.z, oriPt.w)
                )
                return buildRigidTransformObject(tf)
            }

            override fun name(): String = "XRRigidTransform"
        }
        xrViewportCtor = illegalCtor("XRViewport")

        registerGlobal("XRRigidTransform", xrRigidTransformCtor)
        registerGlobal("XRViewport", xrViewportCtor)
    }

    private fun installPosesAndViews() {
        xrPoseCtor = illegalCtor("XRPose")
        xrViewerPoseCtor = illegalCtor("XRViewerPose", xrPoseCtor.prototype())
        xrViewCtor = illegalCtor("XRView")

        registerGlobal("XRPose", xrPoseCtor)
        registerGlobal("XRViewerPose", xrViewerPoseCtor)
        registerGlobal("XRView", xrViewCtor)
    }

    private fun installSpacesAndEvents(eventProto: BaseObject?, eventTargetProto: BaseObject?) {
        xrSpaceCtor = illegalCtor("XRSpace", eventTargetProto)
        xrReferenceSpaceCtor = illegalCtor("XRReferenceSpace", xrSpaceCtor.prototype())
        (xrReferenceSpaceCtor.prototype() as? GenericObject)?.let { proto ->
            proto.setHidden("getOffsetReferenceSpace", fn("getOffsetReferenceSpace") { _this, params ->
                val binding = spacesByJs[_this] as? SpaceBinding.Reference
                    ?: throw JSError.JavaException("TypeError", "Illegal invocation in XRReferenceSpace.getOffsetReferenceSpace()")
                val rawTf = params.getOrNull(0)
                val offsetTf = transformsByJs[rawTf]
                    ?: throw JSError.JavaException("TypeError", "Expected XRRigidTransform in getOffsetReferenceSpace().")
                val derived = binding.space.getOffsetReferenceSpace(offsetTf)
                buildReferenceSpaceObject(binding.sessionState, derived)
            })
        }
        xrBoundedReferenceSpaceCtor = illegalCtor("XRBoundedReferenceSpace", xrReferenceSpaceCtor.prototype())

        xrSessionEventCtor = makeEventSubclassCtor("XRSessionEvent", eventProto) { evt, initDict ->
            val sessionVal = initDict?.get("session", Scopable.OR_NULL)
                ?.takeIf { it !== Undefined && it !== Null }
                ?: throw JSError.JavaException("TypeError", "XRSessionEventInit.session is required.")
            evt.set("session", sessionVal)
        }
        xrInputSourceEventCtor = makeEventSubclassCtor("XRInputSourceEvent", eventProto) { evt, initDict ->
            val frameVal = initDict?.get("frame", Scopable.OR_NULL)
                ?.takeIf { it !== Undefined && it !== Null }
                ?: throw JSError.JavaException("TypeError", "XRInputSourceEventInit.frame is required.")
            val srcVal = initDict.get("inputSource", Scopable.OR_NULL)
                ?.takeIf { it !== Undefined && it !== Null }
                ?: throw JSError.JavaException("TypeError", "XRInputSourceEventInit.inputSource is required.")
            evt.set("frame", frameVal)
            evt.set("inputSource", srcVal)
        }
        xrReferenceSpaceEventCtor = makeEventSubclassCtor("XRReferenceSpaceEvent", eventProto) { evt, initDict ->
            val spaceVal = initDict?.get("referenceSpace", Scopable.OR_NULL)
                ?.takeIf { it !== Undefined && it !== Null }
                ?: throw JSError.JavaException("TypeError", "XRReferenceSpaceEventInit.referenceSpace is required.")
            val tfVal = initDict.get("transform", Scopable.OR_NULL)?.takeIf { it !== Undefined } ?: Null
            evt.set("referenceSpace", spaceVal)
            evt.set("transform", tfVal)
        }

        registerGlobal("XRSpace", xrSpaceCtor)
        registerGlobal("XRReferenceSpace", xrReferenceSpaceCtor)
        registerGlobal("XRBoundedReferenceSpace", xrBoundedReferenceSpaceCtor)
        registerGlobal("XRSessionEvent", xrSessionEventCtor)
        registerGlobal("XRInputSourceEvent", xrInputSourceEventCtor)
        registerGlobal("XRReferenceSpaceEvent", xrReferenceSpaceEventCtor)
    }

    private fun installInputAndRenderStateAndLayer() {
        xrRenderStateCtor = illegalCtor("XRRenderState")
        xrInputSourceCtor = illegalCtor("XRInputSource")
        xrInputSourceArrayCtor = illegalCtor("XRInputSourceArray")

        xrWebGlLayerCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Failed to construct 'XRWebGLLayer': Please use the 'new' operator.")

            override fun construct(vararg params: BaseObject): BaseObject {
                val sessionObj = params.getOrNull(0)
                val sessionState = sessionsByJs[sessionObj]
                    ?: throw JSError.JavaException("TypeError", "Failed to construct 'XRWebGLLayer': parameter 1 is not of type 'XRSession'.")
                if (sessionState.ended) {
                    throwDomError("InvalidStateError", "Cannot create XRWebGLLayer for an ended XRSession.")
                }
                val glCtx = params.getOrNull(1)
                if (glCtx == null || glCtx === Undefined || glCtx === Null) {
                    throw JSError.JavaException("TypeError", "Failed to construct 'XRWebGLLayer': parameter 2 is not a WebGL context.")
                }
                val initObj = params.getOrNull(2)?.takeIf { it !== Undefined && it !== Null }
                val antialias = initObj?.get("antialias", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: true
                val ignoreDepth = initObj?.get("ignoreDepthValues", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
                val fbScale = initObj?.get("framebufferScaleFactor", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toDouble()?.coerceIn(0.25, 2.0) ?: 1.0

                val baseW = readContextDimension(glCtx, "drawingBufferWidth", 1024)
                val baseH = readContextDimension(glCtx, "drawingBufferHeight", 1024)
                val fbW = (baseW * fbScale).toInt().coerceAtLeast(1)
                val fbH = (baseH * fbScale).toInt().coerceAtLeast(1)

                val layerBinding = LayerBinding(
                    sessionState = sessionState,
                    framebufferWidth = fbW,
                    framebufferHeight = fbH,
                    antialias = antialias,
                    ignoreDepthValues = ignoreDepth,
                    fixedFoveation = 0.0
                )
                return buildWebGlLayerObject(layerBinding)
            }

            override fun name(): String = "XRWebGLLayer"
        }
        xrWebGlLayerCtor.setHidden("getNativeFramebufferScaleFactor", fn("getNativeFramebufferScaleFactor") { _, params ->
            val sessionObj = params.getOrNull(0)
            if (sessionsByJs[sessionObj] == null) {
                throw JSError.JavaException("TypeError", "Expected XRSession in XRWebGLLayer.getNativeFramebufferScaleFactor().")
            }
            jsGlobal.wrap(1.0)
        })

        registerGlobal("XRRenderState", xrRenderStateCtor)
        registerGlobal("XRInputSource", xrInputSourceCtor)
        registerGlobal("XRInputSourceArray", xrInputSourceArrayCtor)
        registerGlobal("XRWebGLLayer", xrWebGlLayerCtor)
    }

    private fun installSessionAndFrameAndSystem(eventTargetProto: BaseObject?) {
        xrFrameCtor = illegalCtor("XRFrame")
        (xrFrameCtor.prototype() as? GenericObject)?.let { proto ->
            proto.setHidden("getViewerPose", fn("getViewerPose") { _this, params ->
                val frameState = framesByJs[_this]
                    ?: throw JSError.JavaException("TypeError", "Illegal invocation in XRFrame.getViewerPose()")
                if (!frameState.active) {
                    throwDomError("InvalidStateError", "XRFrame.getViewerPose() called outside an active animation frame callback.")
                }
                val refSpaceObj = params.getOrNull(0)
                val binding = spacesByJs[refSpaceObj] as? SpaceBinding.Reference
                    ?: throw JSError.JavaException("TypeError", "XRFrame.getViewerPose() requires an XRReferenceSpace.")
                if (binding.sessionState !== frameState.sessionState) {
                    throwDomError("InvalidStateError", "XRReferenceSpace belongs to a different XRSession.")
                }
                val pose = frameState.domainFrame.getViewerPose(binding.space) ?: return@fn Null
                buildViewerPoseObject(pose)
            })
            proto.setHidden("getPose", fn("getPose") { _this, params ->
                val frameState = framesByJs[_this]
                    ?: throw JSError.JavaException("TypeError", "Illegal invocation in XRFrame.getPose()")
                if (!frameState.active) {
                    throwDomError("InvalidStateError", "XRFrame.getPose() called outside an active animation frame callback.")
                }
                val spaceObj = params.getOrNull(0)
                val baseObj = params.getOrNull(1)
                val targetBinding = spacesByJs[spaceObj]
                    ?: throw JSError.JavaException("TypeError", "Parameter 1 to XRFrame.getPose() is not an XRSpace.")
                val baseBinding = spacesByJs[baseObj] as? SpaceBinding.Reference
                    ?: throw JSError.JavaException("TypeError", "Parameter 2 to XRFrame.getPose() must be an XRReferenceSpace.")

                when (targetBinding) {
                    is SpaceBinding.Reference -> {
                        val refPose = frameState.domainFrame.getPose(targetBinding.space.originOffset, baseBinding.space)
                        buildPoseObject(refPose)
                    }
                    is SpaceBinding.InputRay -> {
                        val src = frameState.domainFrame.inputSources.firstOrNull { it.id == targetBinding.sourceId }
                        val inputPose = (if (targetBinding.isGrip) src?.gripPose else src?.targetRayPose)
                            ?: return@fn Null
                        val relative = frameState.domainFrame.getPose(inputPose.transform, baseBinding.space)
                        buildPoseObject(
                            XrPose(
                                transform = relative.transform,
                                emulatedPosition = inputPose.emulatedPosition || relative.emulatedPosition,
                                linearVelocity = inputPose.linearVelocity,
                                angularVelocity = inputPose.angularVelocity
                            )
                        )
                    }
                }
            })
        }

        xrSessionCtor = illegalCtor("XRSession", eventTargetProto)
        (xrSessionCtor.prototype() as? GenericObject)?.let { proto ->
            proto.setHidden("updateRenderState", fn("updateRenderState") { _this, params ->
                val state = sessionsByJs[_this]
                    ?: throw JSError.JavaException("TypeError", "Illegal invocation in XRSession.updateRenderState()")
                handleUpdateRenderState(state, params.getOrNull(0))
                Undefined
            })
            proto.setHidden("requestReferenceSpace", fn("requestReferenceSpace") { _this, params ->
                val state = sessionsByJs[_this]
                    ?: throw JSError.JavaException("TypeError", "Illegal invocation in XRSession.requestReferenceSpace()")
                handleRequestReferenceSpace(state, params.getOrNull(0))
            })
            proto.setHidden("requestAnimationFrame", fn("requestAnimationFrame") { _this, params ->
                val state = sessionsByJs[_this]
                    ?: throw JSError.JavaException("TypeError", "Illegal invocation in XRSession.requestAnimationFrame()")
                val cb = params.getOrNull(0) as? BaseFunction
                    ?: throw JSError.JavaException("TypeError", "Failed to execute 'requestAnimationFrame' on 'XRSession': parameter 1 is not of type 'Function'.")
                if (state.ended) {
                    return@fn jsGlobal.wrap(0.0)
                }
                val handle = state.nextRafHandle++
                state.rafCallbacks[handle] = cb
                scheduleNextXrFrame(state)
                jsGlobal.wrap(handle.toDouble())
            })
            proto.setHidden("cancelAnimationFrame", fn("cancelAnimationFrame") { _this, params ->
                val state = sessionsByJs[_this]
                    ?: throw JSError.JavaException("TypeError", "Illegal invocation in XRSession.cancelAnimationFrame()")
                val handle = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: return@fn Undefined
                state.rafCallbacks.remove(handle)
                state.cancelledHandlesInTick.add(handle)
                Undefined
            })
            proto.setHidden("end", fn("end") { _this, _ ->
                val state = sessionsByJs[_this]
                    ?: throw JSError.JavaException("TypeError", "Illegal invocation in XRSession.end()")
                val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
                val epoch = docEpoch
                state.ended = true
                context.scheduler.queueMicrotask {
                    if (docEpoch == epoch) {
                        finalizeSessionEnd(state, notifyHost = true)
                        promise.resolve(Undefined)
                    }
                }
                promise
            })
        }

        xrSystemCtor = illegalCtor("XRSystem", eventTargetProto)
        (xrSystemCtor.prototype() as? GenericObject)?.let { proto ->
            proto.setHidden("isSessionSupported", fn("isSessionSupported") { _, params ->
                handleIsSessionSupported(params.getOrNull(0))
            })
            proto.setHidden("requestSession", fn("requestSession") { _, params ->
                handleRequestSession(params.getOrNull(0), params.getOrNull(1))
            })
        }

        xrSystemObj = GenericObject(xrSystemCtor, jsGlobal).apply {
            context.events.attachEventTargetMethods(this, this)
            setHidden("ondevicechange", Null)
        }

        registerGlobal("XRFrame", xrFrameCtor)
        registerGlobal("XRSession", xrSessionCtor)
        registerGlobal("XRSystem", xrSystemCtor)
    }

    private fun handleIsSessionSupported(modeArg: BaseObject?): JSPromise.Instance {
        val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
        val epoch = docEpoch
        if (modeArg == null || modeArg === Undefined || modeArg === Null) {
            context.scheduler.queueMicrotask {
                if (docEpoch == epoch) {
                    promise.reject(createDomException("TypeError", "XRSessionMode argument is required."))
                }
            }
            return promise
        }
        val modeStr = modeArg.toString()
        val mode = XrSessionMode.fromWebName(modeStr)
        if (mode == null) {
            context.scheduler.queueMicrotask {
                if (docEpoch == epoch) {
                    promise.reject(createDomException("TypeError", "Invalid XRSessionMode '$modeStr'."))
                }
            }
            return promise
        }

        val supported = try {
            val res = context.sendHostPluginRequest(
                XrWebViewFeaturePlugin.PLUGIN_ID,
                XrWebViewFeaturePlugin.CMD_IS_SUPPORTED,
                BinaryValue.ofObject(linkedMapOf("mode" to BinaryValue.ofString(mode.webName)))
            )
            res?.get("ok")?.asBoolean(false) == true && res["supported"]?.asBoolean(false) == true
        } catch (e: CancellationException) {
            throw e
        } catch (err: Error) {
            throw err
        } catch (t: Exception) {
            context.consoleLogger("warn", "XR isSessionSupported host check failed: ${t.message}")
            false
        }
        context.scheduler.queueMicrotask {
            if (docEpoch == epoch) {
                promise.resolve(jsGlobal.wrap(supported))
            }
        }
        return promise
    }

    private fun handleRequestSession(modeArg: BaseObject?, optsArg: BaseObject?): JSPromise.Instance {
        val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
        val epoch = docEpoch
        if (modeArg == null || modeArg === Undefined || modeArg === Null) {
            context.scheduler.queueMicrotask {
                if (docEpoch == epoch) {
                    promise.reject(createDomException("TypeError", "XRSessionMode argument is required."))
                }
            }
            return promise
        }
        val modeStr = modeArg.toString()
        val mode = XrSessionMode.fromWebName(modeStr)
        if (mode == null) {
            context.scheduler.queueMicrotask {
                if (docEpoch == epoch) {
                    promise.reject(createDomException("TypeError", "Invalid XRSessionMode '$modeStr'."))
                }
            }
            return promise
        }

        val reqFeatures = readStringArrayProperty(optsArg, "requiredFeatures")
        val optFeatures = readStringArrayProperty(optsArg, "optionalFeatures")
        val payload = BinaryValue.ofObject(
            linkedMapOf(
                "mode" to BinaryValue.ofString(mode.webName),
                "requiredFeatures" to BinaryValue.ofArray(reqFeatures.map { BinaryValue.ofString(it) }),
                "optionalFeatures" to BinaryValue.ofArray(optFeatures.map { BinaryValue.ofString(it) })
            )
        )

        val response = try {
            context.sendHostPluginRequest(
                XrWebViewFeaturePlugin.PLUGIN_ID,
                XrWebViewFeaturePlugin.CMD_REQUEST_SESSION,
                payload
            )
        } catch (e: CancellationException) {
            throw e
        } catch (err: Error) {
            throw err
        } catch (t: Exception) {
            context.scheduler.queueMicrotask {
                if (docEpoch == epoch) {
                    promise.reject(createDomException("NotSupportedError", t.message ?: "Host XR request failed."))
                }
            }
            return promise
        }

        if (response == null || response["ok"]?.asBoolean(false) != true) {
            val errName = response?.get("errorName")?.asString() ?: "NotSupportedError"
            val msg = response?.get("message")?.asString() ?: "XRSession mode '${mode.webName}' is not supported."
            context.scheduler.queueMicrotask {
                if (docEpoch == epoch) {
                    promise.reject(createDomException(errName, msg))
                }
            }
            return promise
        }

        val state = createSessionStateFromResponse(response, mode)
        sessionsById[state.sessionId] = state
        sessionsByJs[state.jsObject] = state
        context.scheduler.queueMicrotask {
            if (docEpoch == epoch) {
                promise.resolve(state.jsObject)
            }
        }
        return promise
    }

    private fun handleUpdateRenderState(state: SessionState, initObj: BaseObject?) {
        if (state.ended) {
            throwDomError("InvalidStateError", "Cannot call updateRenderState on an ended XRSession.")
        }
        if (initObj == null || initObj === Undefined || initObj === Null) return

        initObj.get("depthNear", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let { raw ->
            val v = raw.toDouble()
            if (v.isFinite() && v > 0.0) state.depthNear = v
        }
        initObj.get("depthFar", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let { raw ->
            val v = raw.toDouble()
            if (v.isFinite() && v > state.depthNear) state.depthFar = v
        }
        initObj.get("inlineVerticalFieldOfView", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.let { raw ->
            state.inlineVerticalFov = if (raw === Null) null else raw.toDouble().takeIf { it.isFinite() && it > 0.0 }
        }
        initObj.get("baseLayer", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.let { raw ->
            if (raw === Null) {
                state.baseLayerJs = Null
            } else {
                val layer = layersByJs[raw]
                    ?: throw JSError.JavaException("TypeError", "XRRenderStateInit.baseLayer must be an XRWebGLLayer or null.")
                if (layer.sessionState !== state) {
                    throwDomError("InvalidStateError", "XRWebGLLayer belongs to a different XRSession.")
                }
                state.baseLayerJs = raw
                state.baseLayerWidth = layer.framebufferWidth
                state.baseLayerHeight = layer.framebufferHeight
            }
        }

        try {
            val map = linkedMapOf<String, BinaryValue>(
                "sessionId" to BinaryValue.ofString(state.sessionId),
                "depthNear" to BinaryValue.ofDouble(state.depthNear),
                "depthFar" to BinaryValue.ofDouble(state.depthFar),
                "baseLayerWidth" to BinaryValue.ofInt(state.baseLayerWidth),
                "baseLayerHeight" to BinaryValue.ofInt(state.baseLayerHeight)
            )
            state.inlineVerticalFov?.let { map["inlineVerticalFieldOfView"] = BinaryValue.ofDouble(it) }
            context.sendHostPluginRequest(
                XrWebViewFeaturePlugin.PLUGIN_ID,
                XrWebViewFeaturePlugin.CMD_UPDATE_RENDER_STATE,
                BinaryValue.ofObject(map)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (err: Error) {
            throw err
        } catch (t: Exception) {
            context.consoleLogger("warn", "Failed updating XR render state: ${t.message}")
        }
    }

    private fun handleRequestReferenceSpace(state: SessionState, typeArg: BaseObject?): JSPromise.Instance {
        val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
        val epoch = docEpoch
        if (state.ended) {
            context.scheduler.queueMicrotask {
                if (docEpoch == epoch) {
                    promise.reject(createDomException("InvalidStateError", "Cannot requestReferenceSpace on an ended XRSession."))
                }
            }
            return promise
        }
        val typeStr = typeArg?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
        val refType = XrReferenceSpaceType.fromWebName(typeStr)
        if (refType == null) {
            context.scheduler.queueMicrotask {
                if (docEpoch == epoch) {
                    promise.reject(createDomException("TypeError", "Invalid XRReferenceSpaceType '$typeStr'."))
                }
            }
            return promise
        }
        if (refType !in state.supportedReferenceSpaces) {
            context.scheduler.queueMicrotask {
                if (docEpoch == epoch) {
                    promise.reject(
                        createDomException(
                            "NotSupportedError",
                            "Reference space '${refType.webName}' is not supported by this XRSession."
                        )
                    )
                }
            }
            return promise
        }

        val bounds = if (refType == XrReferenceSpaceType.BOUNDED_FLOOR) state.boundsGeometry else emptyList()
        val space = XrReferenceSpace(type = refType, originOffset = XrRigidTransform.IDENTITY, boundsGeometry = bounds)
        val spaceJs = buildReferenceSpaceObject(state, space)
        context.scheduler.queueMicrotask {
            if (docEpoch == epoch) {
                promise.resolve(spaceJs)
            }
        }
        return promise
    }

    private fun scheduleNextXrFrame(state: SessionState) {
        if (state.ended || state.rafScheduledWithScheduler || state.rafCallbacks.isEmpty()) return
        state.rafScheduledWithScheduler = true
        val epoch = docEpoch
        state.schedulerRafId = context.scheduler.requestAnimationFrame { timestamp ->
            if (docEpoch != epoch) return@requestAnimationFrame
            state.rafScheduledWithScheduler = false
            state.schedulerRafId = null
            stepSessionFrame(state, timestamp)
        }
    }

    private fun stepSessionFrame(state: SessionState, timestampMs: Double) {
        if (state.ended || state.rafCallbacks.isEmpty()) return

        val reqMap = linkedMapOf<String, BinaryValue>(
            "sessionId" to BinaryValue.ofString(state.sessionId),
            "predictedDisplayTimeMs" to BinaryValue.ofDouble(timestampMs),
            "depthNear" to BinaryValue.ofDouble(state.depthNear),
            "depthFar" to BinaryValue.ofDouble(state.depthFar),
            "baseLayerWidth" to BinaryValue.ofInt(state.baseLayerWidth),
            "baseLayerHeight" to BinaryValue.ofInt(state.baseLayerHeight)
        )
        state.inlineVerticalFov?.let { reqMap["inlineVerticalFieldOfView"] = BinaryValue.ofDouble(it) }

        val res = try {
            context.sendHostPluginRequest(
                XrWebViewFeaturePlugin.PLUGIN_ID,
                XrWebViewFeaturePlugin.CMD_STEP_FRAME,
                BinaryValue.ofObject(reqMap)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (err: Error) {
            throw err
        } catch (t: Exception) {
            context.consoleLogger("warn", "XR stepFrame host request failed: ${t.message}")
            null
        } ?: return

        if (res["ok"]?.asBoolean(false) != true) {
            finalizeSessionEnd(state, notifyHost = false)
            return
        }

        val snapshot = decodeFrameSnapshot(res, timestampMs)
        state.visibilityState = snapshot.visibilityState
        state.lastSnapshot = snapshot

        val domainFrame = XrFrame(state.domainSession, snapshot.predictedDisplayTimeMs, snapshot)
        val frameState = FrameState(state, domainFrame, active = true)
        val frameJs = GenericObject(xrFrameCtor, jsGlobal).apply {
            defineReadOnly("session", state.jsObject)
            defineReadOnly("predictedDisplayTime", jsGlobal.wrap(snapshot.predictedDisplayTimeMs))
        }
        framesByJs[frameJs] = frameState

        syncInputSourcesAndDispatchEvents(state, snapshot.inputSources, frameJs)

        val callbacks = state.rafCallbacks.entries.map { it.key to it.value }
        state.rafCallbacks.clear()
        state.cancelledHandlesInTick.clear()

        try {
            for ((handle, cb) in callbacks) {
                if (state.ended) break
                if (handle in state.cancelledHandlesInTick) continue
                context.scheduler.invokeJsCallbackSafely(cb, state.jsObject, jsGlobal.wrap(snapshot.predictedDisplayTimeMs), frameJs)
            }
        } finally {
            frameState.active = false
        }
    }

    private fun syncInputSourcesAndDispatchEvents(
        state: SessionState,
        sources: List<XrInputSource>,
        frameJs: GenericObject
    ) {
        val prevIds = state.inputBindingsById.keys.toSet()
        val nextIds = sources.map { it.id }.toSet()
        val addedBindings = ArrayList<GenericObject>()
        val removedBindings = ArrayList<GenericObject>()

        for (oldId in prevIds) {
            if (oldId !in nextIds) {
                state.inputBindingsById.remove(oldId)?.let { removedBindings.add(it.jsObject) }
            }
        }

        val activeList = ArrayList<InputSourceBinding>(sources.size)
        for (src in sources) {
            val existing = state.inputBindingsById[src.id]
            val binding = if (existing != null) {
                existing
            } else {
                val created = buildInputSourceBinding(state, src)
                state.inputBindingsById[src.id] = created
                addedBindings.add(created.jsObject)
                created
            }
            activeList.add(binding)

            val prevSel = binding.selectPressed
            val prevSq = binding.squeezePressed
            binding.selectPressed = src.selectPressed
            binding.squeezePressed = src.squeezePressed

            if (!prevSel && src.selectPressed) {
                dispatchInputSourceEvent(state, "selectstart", frameJs, binding.jsObject)
            } else if (prevSel && !src.selectPressed) {
                dispatchInputSourceEvent(state, "select", frameJs, binding.jsObject)
                dispatchInputSourceEvent(state, "selectend", frameJs, binding.jsObject)
            }
            if (!prevSq && src.squeezePressed) {
                dispatchInputSourceEvent(state, "squeezestart", frameJs, binding.jsObject)
            } else if (prevSq && !src.squeezePressed) {
                dispatchInputSourceEvent(state, "squeeze", frameJs, binding.jsObject)
                dispatchInputSourceEvent(state, "squeezeend", frameJs, binding.jsObject)
            }
        }

        updateInputSourceArray(state.inputSourcesJs, activeList)

        if (addedBindings.isNotEmpty() || removedBindings.isNotEmpty()) {
            val addedArr = toJsArray(addedBindings)
            val removedArr = toJsArray(removedBindings)
            val evt = buildSessionEventObject("inputsourceschange", state.jsObject).apply {
                set("added", addedArr)
                set("removed", removedArr)
                setHidden("isTrusted", jsGlobal.wrap(true))
            }
            context.events.dispatchEventObject(state.jsObject, evt)
        }
    }

    private fun dispatchInputSourceEvent(
        state: SessionState,
        type: String,
        frameJs: GenericObject,
        inputSourceJs: GenericObject
    ) {
        val evt = GenericObject(xrInputSourceEventCtor, jsGlobal).apply {
            populateEventFields(this, type)
            set("frame", frameJs)
            set("inputSource", inputSourceJs)
            setHidden("isTrusted", jsGlobal.wrap(true))
        }
        context.events.dispatchEventObject(state.jsObject, evt)
    }

    private fun finalizeSessionEnd(state: SessionState, notifyHost: Boolean) {
        if (state.endFinalized) return
        state.endFinalized = true
        state.ended = true
        state.schedulerRafId?.let { context.scheduler.cancelAnimationFrame(it) }
        state.schedulerRafId = null
        state.rafScheduledWithScheduler = false
        state.rafCallbacks.clear()
        sessionsById.remove(state.sessionId)
        if (notifyHost) {
            try {
                context.sendHostPluginRequest(
                    XrWebViewFeaturePlugin.PLUGIN_ID,
                    XrWebViewFeaturePlugin.CMD_END_SESSION,
                    BinaryValue.ofObject(linkedMapOf("sessionId" to BinaryValue.ofString(state.sessionId)))
                )
            } catch (e: CancellationException) {
                throw e
            } catch (err: Error) {
                throw err
            } catch (t: Exception) {
                context.consoleLogger("warn", "Failed notifying host of XR session end '${state.sessionId}': ${t.message}")
            }
        }
        val endEvt = buildSessionEventObject("end", state.jsObject).apply {
            setHidden("isTrusted", jsGlobal.wrap(true))
        }
        context.events.dispatchEventObject(state.jsObject, endEvt)
    }

    private fun createSessionStateFromResponse(
        response: BinaryValue,
        mode: XrSessionMode
    ): SessionState {
        val sid = response["sessionId"]?.asString() ?: "xr-session"
        val blendStr = response["environmentBlendMode"]?.asString().orEmpty()
        val blend = XrEnvironmentBlendMode.fromWebName(blendStr) ?: XrEnvironmentBlendMode.OPAQUE
        val visStr = response["visibilityState"]?.asString().orEmpty()
        val vis = XrVisibilityState.fromWebName(visStr) ?: XrVisibilityState.VISIBLE
        val enabledFeatures = response["enabledFeatures"]?.arrayElements
            ?.mapNotNull { it.asString() }
            ?.toSet()
            ?: emptySet()
        val supportedSpaces = response["supportedReferenceSpaces"]?.arrayElements
            ?.mapNotNull { it.asString()?.let { s -> XrReferenceSpaceType.fromWebName(s) } }
            ?.toSet()
            ?: setOf(XrReferenceSpaceType.VIEWER, XrReferenceSpaceType.LOCAL)
        val boundsGeometry = response["boundsGeometry"]?.arrayElements
            ?.map { decodePoint(it) }
            .orEmpty()

        val rsVal = response["renderState"]
        val initialDepthNear = rsVal?.get("depthNear")?.asDouble() ?: 0.1
        val initialDepthFar = rsVal?.get("depthFar")?.asDouble() ?: 1000.0
        val initialFov = rsVal?.get("inlineVerticalFieldOfView")?.takeIf { !it.isNull }?.asDouble()

        val renderStateJs = GenericObject(xrRenderStateCtor, jsGlobal)
        val inputSourcesJs = GenericObject(xrInputSourceArrayCtor, jsGlobal)
        val sessionJs = GenericObject(xrSessionCtor, jsGlobal)
        context.events.attachEventTargetMethods(sessionJs, sessionJs)

        val state = SessionState(
            sessionId = sid,
            mode = mode,
            environmentBlendMode = blend,
            visibilityState = vis,
            enabledFeatures = enabledFeatures,
            supportedReferenceSpaces = supportedSpaces,
            boundsGeometry = boundsGeometry,
            jsObject = sessionJs,
            renderStateJs = renderStateJs,
            inputSourcesJs = inputSourcesJs
        ).apply {
            depthNear = initialDepthNear
            depthFar = initialDepthFar
            inlineVerticalFov = initialFov
        }

        renderStateJs.apply {
            defineProperty("depthNear", fn("get_depthNear") { _, _ -> jsGlobal.wrap(state.depthNear) }, jsGlobal.NOOP)
            defineProperty("depthFar", fn("get_depthFar") { _, _ -> jsGlobal.wrap(state.depthFar) }, jsGlobal.NOOP)
            defineProperty(
                "inlineVerticalFieldOfView",
                fn("get_inlineVerticalFieldOfView") { _, _ ->
                    state.inlineVerticalFov?.let { jsGlobal.wrap(it) } ?: Null
                },
                jsGlobal.NOOP
            )
            defineProperty("baseLayer", fn("get_baseLayer") { _, _ -> state.baseLayerJs }, jsGlobal.NOOP)
        }

        updateInputSourceArray(inputSourcesJs, emptyList())

        val featuresArr = toJsArray(enabledFeatures.map { jsGlobal.wrap(it) })

        sessionJs.apply {
            defineProperty("renderState", fn("get_renderState") { _, _ -> renderStateJs }, jsGlobal.NOOP)
            defineProperty("inputSources", fn("get_inputSources") { _, _ -> inputSourcesJs }, jsGlobal.NOOP)
            defineProperty(
                "visibilityState",
                fn("get_visibilityState") { _, _ -> jsGlobal.wrap(state.visibilityState.webName) },
                jsGlobal.NOOP
            )
            defineProperty(
                "environmentBlendMode",
                fn("get_environmentBlendMode") { _, _ -> jsGlobal.wrap(state.environmentBlendMode.webName) },
                jsGlobal.NOOP
            )
            defineProperty("enabledFeatures", fn("get_enabledFeatures") { _, _ -> featuresArr }, jsGlobal.NOOP)
            setHidden("onend", Null)
            setHidden("onselect", Null)
            setHidden("onselectstart", Null)
            setHidden("onselectend", Null)
            setHidden("onsqueeze", Null)
            setHidden("onsqueezestart", Null)
            setHidden("onsqueezeend", Null)
            setHidden("oninputsourceschange", Null)
            setHidden("onvisibilitychange", Null)
        }

        return state
    }

    private fun buildInputSourceBinding(state: SessionState, src: XrInputSource): InputSourceBinding {
        val raySpaceJs = GenericObject(xrSpaceCtor, jsGlobal).also {
            context.events.attachEventTargetMethods(it, it)
            spacesByJs[it] = SpaceBinding.InputRay(state, src.id, isGrip = false)
        }
        val gripSpaceJs = if (src.gripPose != null) {
            GenericObject(xrSpaceCtor, jsGlobal).also {
                context.events.attachEventTargetMethods(it, it)
                spacesByJs[it] = SpaceBinding.InputRay(state, src.id, isGrip = true)
            }
        } else {
            null
        }
        val profilesArr = toJsArray(src.profiles.map { jsGlobal.wrap(it) })
        val srcJs = GenericObject(xrInputSourceCtor, jsGlobal).apply {
            defineReadOnly("handedness", jsGlobal.wrap(src.handedness.webName))
            defineReadOnly("targetRayMode", jsGlobal.wrap(src.targetRayMode.webName))
            defineReadOnly("targetRaySpace", raySpaceJs)
            defineReadOnly("gripSpace", gripSpaceJs ?: Null)
            defineReadOnly("profiles", profilesArr)
            defineReadOnly("gamepad", Null)
        }
        return InputSourceBinding(
            id = src.id,
            jsObject = srcJs,
            raySpaceJs = raySpaceJs,
            gripSpaceJs = gripSpaceJs,
            selectPressed = src.selectPressed,
            squeezePressed = src.squeezePressed
        )
    }

    private fun updateInputSourceArray(arrObj: GenericObject, items: List<InputSourceBinding>) {
        val oldLen = arrObj.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 0
        for (i in items.size until oldLen) {
            arrObj.set(i, Undefined)
        }
        for ((idx, item) in items.withIndex()) {
            arrObj.set(idx, item.jsObject)
        }
        arrObj.defineProperty("length", fn("get_length") { _, _ -> jsGlobal.wrap(items.size.toDouble()) }, jsGlobal.NOOP)
        arrObj.setHidden("forEach", fn("forEach") { _this, params ->
            val cb = params.getOrNull(0) as? BaseFunction ?: return@fn Undefined
            val thisArg = params.getOrNull(1) ?: Undefined
            for ((idx, item) in items.withIndex()) {
                cb.call(thisArg, item.jsObject, jsGlobal.wrap(idx.toDouble()), _this)
            }
            Undefined
        })
    }

    private fun buildWebGlLayerObject(binding: LayerBinding): GenericObject {
        val obj = GenericObject(xrWebGlLayerCtor, jsGlobal).apply {
            defineReadOnly("antialias", jsGlobal.wrap(binding.antialias))
            defineReadOnly("ignoreDepthValues", jsGlobal.wrap(binding.ignoreDepthValues))
            defineReadOnly("fixedFoveation", jsGlobal.wrap(binding.fixedFoveation))
            defineReadOnly("framebuffer", Null)
            defineReadOnly("framebufferWidth", jsGlobal.wrap(binding.framebufferWidth.toDouble()))
            defineReadOnly("framebufferHeight", jsGlobal.wrap(binding.framebufferHeight.toDouble()))
            setHidden("getViewport", fn("getViewport") { _, params ->
                val viewObj = params.getOrNull(0)
                val xrView = viewsByJs[viewObj]
                    ?: throw JSError.JavaException("TypeError", "XRWebGLLayer.getViewport() requires an XRView.")
                val w = binding.framebufferWidth
                val h = binding.framebufferHeight
                val (vx, vw) = when (xrView.eye) {
                    XrEye.NONE -> 0 to w
                    XrEye.LEFT -> 0 to (w / 2).coerceAtLeast(1)
                    XrEye.RIGHT -> (w / 2) to (w - (w / 2)).coerceAtLeast(1)
                }
                GenericObject(xrViewportCtor, jsGlobal).apply {
                    defineReadOnly("x", jsGlobal.wrap(vx.toDouble()))
                    defineReadOnly("y", jsGlobal.wrap(0.0))
                    defineReadOnly("width", jsGlobal.wrap(vw.toDouble()))
                    defineReadOnly("height", jsGlobal.wrap(h.toDouble()))
                }
            })
        }
        layersByJs[obj] = binding
        return obj
    }

    private fun buildReferenceSpaceObject(state: SessionState, space: XrReferenceSpace): GenericObject {
        val isBounded = space.type == XrReferenceSpaceType.BOUNDED_FLOOR
        val ctor = if (isBounded) xrBoundedReferenceSpaceCtor else xrReferenceSpaceCtor
        val obj = GenericObject(ctor, jsGlobal).apply {
            context.events.attachEventTargetMethods(this, this)
            setHidden("onreset", Null)
            if (isBounded) {
                val boundsArr = toJsArray(space.boundsGeometry.map { buildDomPointObject(it) })
                defineReadOnly("boundsGeometry", boundsArr)
            }
        }
        spacesByJs[obj] = SpaceBinding.Reference(state, space)
        return obj
    }

    private fun buildViewerPoseObject(pose: XrViewerPose): GenericObject {
        val viewsArr = toJsArray(pose.views.map { view -> buildViewObject(view) })
        val obj = GenericObject(xrViewerPoseCtor, jsGlobal).apply {
            populatePoseFields(this, pose)
            defineReadOnly("views", viewsArr)
        }
        return obj
    }

    private fun buildPoseObject(pose: XrPose): GenericObject =
        GenericObject(xrPoseCtor, jsGlobal).apply {
            populatePoseFields(this, pose)
        }

    private fun populatePoseFields(obj: GenericObject, pose: XrPose) {
        obj.defineReadOnly("transform", buildRigidTransformObject(pose.transform))
        obj.defineReadOnly("emulatedPosition", jsGlobal.wrap(pose.emulatedPosition))
        obj.defineReadOnly("linearVelocity", pose.linearVelocity?.let { buildDomPointObject(it) } ?: Null)
        obj.defineReadOnly("angularVelocity", pose.angularVelocity?.let { buildDomPointObject(it) } ?: Null)
    }

    private fun buildViewObject(view: XrView): GenericObject {
        val projArr = buildFloat32Array(view.projectionMatrix)
        val tfJs = buildRigidTransformObject(view.transform)
        val obj = GenericObject(xrViewCtor, jsGlobal).apply {
            defineReadOnly("eye", jsGlobal.wrap(view.eye.webName))
            defineReadOnly("projectionMatrix", projArr)
            defineReadOnly("transform", tfJs)
            defineReadOnly(
                "recommendedViewportScale",
                view.recommendedViewportScale?.let { jsGlobal.wrap(it) } ?: Null
            )
            setHidden("requestViewportScale", fn("requestViewportScale") { _, _ -> Undefined })
        }
        viewsByJs[obj] = view
        return obj
    }

    private fun buildRigidTransformObject(
        tf: XrRigidTransform,
        cachedInverseObj: GenericObject? = null
    ): GenericObject {
        val posJs = buildDomPointObject(tf.position)
        val oriJs = buildDomPointObject(XrPoint(tf.orientation.x, tf.orientation.y, tf.orientation.z, tf.orientation.w))
        val matJs = buildFloat32Array(tf.matrix)
        var lazyInverseObj: GenericObject? = cachedInverseObj
        val obj = GenericObject(xrRigidTransformCtor, jsGlobal).apply {
            defineReadOnly("position", posJs)
            defineReadOnly("orientation", oriJs)
            defineReadOnly("matrix", matJs)
        }
        obj.defineProperty(
            "inverse",
            fn("get_inverse") { _, _ ->
                lazyInverseObj ?: buildRigidTransformObject(tf.inverse(), cachedInverseObj = obj).also {
                    lazyInverseObj = it
                }
            },
            jsGlobal.NOOP
        )
        transformsByJs[obj] = tf
        return obj
    }

    private fun buildDomPointObject(pt: XrPoint): GenericObject =
        GenericObject(domPointReadOnlyCtor, jsGlobal).apply {
            defineReadOnly("x", jsGlobal.wrap(pt.x))
            defineReadOnly("y", jsGlobal.wrap(pt.y))
            defineReadOnly("z", jsGlobal.wrap(pt.z))
            defineReadOnly("w", jsGlobal.wrap(pt.w))
            setHidden("toJSON", fn("toJSON") { _, _ ->
                GenericObject(jsGlobal).apply {
                    set("x", jsGlobal.wrap(pt.x))
                    set("y", jsGlobal.wrap(pt.y))
                    set("z", jsGlobal.wrap(pt.z))
                    set("w", jsGlobal.wrap(pt.w))
                }
            })
        }

    private fun buildFloat32Array(values: FloatArray): Float32Array.Instance =
        Float32Array.Instance(jsGlobal, values.size).apply {
            for (idx in values.indices) {
                set(idx, jsGlobal.wrap(values[idx].toDouble()))
            }
        }

    private fun decodeFrameSnapshot(res: BinaryValue, fallbackTimeMs: Double): XrFrameSnapshot {
        val timeMs = res["predictedDisplayTimeMs"]?.asDouble() ?: fallbackTimeMs
        val visStr = res["visibilityState"]?.asString().orEmpty()
        val vis = XrVisibilityState.fromWebName(visStr) ?: XrVisibilityState.VISIBLE

        val vpVal = res["viewerPose"]?.takeIf { !it.isNull }
        val viewerPose = if (vpVal != null) {
            val tf = decodeTransform(vpVal["transform"])
            val emulated = vpVal["emulatedPosition"]?.asBoolean(false) == true
            val views = vpVal["views"]?.arrayElements?.map { vVal ->
                val eye = vVal["eye"]?.asString()?.let { XrEye.fromWebName(it) } ?: XrEye.NONE
                val vTf = decodeTransform(vVal["transform"])
                val projList = vVal["projectionMatrix"]?.arrayElements.orEmpty()
                val proj = if (projList.size >= 16) {
                    FloatArray(16) { idx -> projList[idx].asDouble().toFloat() }
                } else {
                    XrView.symmetricPerspectiveMatrix(1.5707963, 1.0, 0.1, 1000.0)
                }
                val recScale = vVal["recommendedViewportScale"]?.takeIf { !it.isNull }?.asDouble()
                XrView(eye = eye, projectionMatrix = proj, transform = vTf, recommendedViewportScale = recScale)
            }.orEmpty()
            XrViewerPose(transform = tf, views = views, emulatedPosition = emulated)
        } else {
            null
        }

        val inputSources = res["inputSources"]?.arrayElements?.map { sVal ->
            val id = sVal["id"]?.asString().orEmpty()
            val hand = sVal["handedness"]?.asString()?.let { XrHandedness.fromWebName(it) } ?: XrHandedness.NONE
            val rayMode = sVal["targetRayMode"]?.asString()?.let { XrTargetRayMode.fromWebName(it) } ?: XrTargetRayMode.GAZE
            val profiles = sVal["profiles"]?.arrayElements?.mapNotNull { it.asString() }.orEmpty()
            val rayPose = sVal["targetRayPose"]?.takeIf { !it.isNull }?.let(::decodePose)
            val gripPose = sVal["gripPose"]?.takeIf { !it.isNull }?.let(::decodePose)
            val sel = sVal["selectPressed"]?.asBoolean(false) == true
            val sq = sVal["squeezePressed"]?.asBoolean(false) == true
            XrInputSource(
                id = id,
                handedness = hand,
                targetRayMode = rayMode,
                profiles = profiles,
                targetRayPose = rayPose,
                gripPose = gripPose,
                selectPressed = sel,
                squeezePressed = sq
            )
        }.orEmpty()

        return XrFrameSnapshot(
            predictedDisplayTimeMs = timeMs,
            viewerPose = viewerPose,
            inputSources = inputSources,
            visibilityState = vis
        )
    }

    private fun decodePose(v: BinaryValue): XrPose = XrPose(
        transform = decodeTransform(v["transform"]),
        emulatedPosition = v["emulatedPosition"]?.asBoolean(false) == true
    )

    private fun decodeTransform(v: BinaryValue?): XrRigidTransform {
        if (v == null || v.isNull) return XrRigidTransform.IDENTITY
        val pos = decodePoint(v["position"])
        val oVal = v["orientation"]
        val ori = if (oVal != null && !oVal.isNull) {
            XrQuaternion(
                x = oVal["x"]?.asDouble() ?: 0.0,
                y = oVal["y"]?.asDouble() ?: 0.0,
                z = oVal["z"]?.asDouble() ?: 0.0,
                w = oVal["w"]?.asDouble() ?: 1.0
            )
        } else {
            XrQuaternion.IDENTITY
        }
        return XrRigidTransform(pos, ori)
    }

    private fun decodePoint(v: BinaryValue?): XrPoint {
        if (v == null || v.isNull) return XrPoint()
        return XrPoint(
            x = v["x"]?.asDouble() ?: 0.0,
            y = v["y"]?.asDouble() ?: 0.0,
            z = v["z"]?.asDouble() ?: 0.0,
            w = v["w"]?.asDouble() ?: 1.0
        )
    }

    private fun buildSessionEventObject(type: String, sessionJs: GenericObject): GenericObject =
        GenericObject(xrSessionEventCtor, jsGlobal).apply {
            populateEventFields(this, type)
            set("session", sessionJs)
        }

    private fun makeEventSubclassCtor(
        ctorName: String,
        eventProto: BaseObject?,
        onInit: (GenericObject, BaseObject?) -> Unit
    ): AbstractFunction = object : AbstractFunction(jsGlobal) {
        init {
            if (eventProto != null) {
                (prototype() as? GenericObject)?.setPrototypeOf(eventProto)
            }
        }

        override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
            throw JSError.JavaException("TypeError", "Failed to construct '$ctorName': Please use the 'new' operator.")

        override fun construct(vararg params: BaseObject): BaseObject {
            if (params.size < 2 || params[0] === Undefined || params[1] === Undefined || params[1] === Null) {
                throw JSError.JavaException("TypeError", "Failed to construct '$ctorName': 2 arguments required.")
            }
            val type = params[0].toString()
            val initDict = params[1]
            val evt = GenericObject(this, jsGlobal)
            populateEventFields(evt, type, initDict)
            onInit(evt, initDict)
            return evt
        }

        override fun name(): String = ctorName
    }

    private fun populateEventFields(evt: GenericObject, type: String, initDict: BaseObject? = null) {
        val bubbles = initDict?.get("bubbles", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
        val cancelable = initDict?.get("cancelable", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
        val composed = initDict?.get("composed", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
        evt.set("type", jsGlobal.wrap(type))
        evt.set("bubbles", jsGlobal.wrap(bubbles))
        evt.set("cancelable", jsGlobal.wrap(cancelable))
        evt.set("composed", jsGlobal.wrap(composed))
        evt.set("defaultPrevented", jsGlobal.wrap(false))
        evt.set("eventPhase", jsGlobal.wrap(0.0))
        evt.set("target", Null)
        evt.set("currentTarget", Null)
        evt.set("timeStamp", jsGlobal.wrap(context.scheduler.nowMs()))
        evt.set("isTrusted", jsGlobal.wrap(false))
        evt.setHidden("__stopProp", jsGlobal.wrap(false))
        evt.setHidden("__stopImm", jsGlobal.wrap(false))
        evt.setHidden("__inPassive", jsGlobal.wrap(false))
        evt.setHidden("preventDefault", fn("preventDefault") { _this, _ ->
            if (_this.get("cancelable").toBool() && !_this.get("__inPassive").toBool()) {
                (_this as? GenericObject)?.setHidden("defaultPrevented", jsGlobal.wrap(true))
            }
            Undefined
        })
        evt.setHidden("stopPropagation", fn("stopPropagation") { _this, _ ->
            (_this as? GenericObject)?.setHidden("__stopProp", jsGlobal.wrap(true))
            Undefined
        })
        evt.setHidden("stopImmediatePropagation", fn("stopImmediatePropagation") { _this, _ ->
            (_this as? GenericObject)?.setHidden("__stopProp", jsGlobal.wrap(true))
            (_this as? GenericObject)?.setHidden("__stopImm", jsGlobal.wrap(true))
            Undefined
        })
    }

    private fun readPointInit(obj: BaseObject?, defaultW: Double): XrPoint {
        if (obj == null || obj === Undefined || obj === Null) return XrPoint(0.0, 0.0, 0.0, defaultW)
        val x = readNum(obj.get("x", Scopable.OR_NULL), 0.0)
        val y = readNum(obj.get("y", Scopable.OR_NULL), 0.0)
        val z = readNum(obj.get("z", Scopable.OR_NULL), 0.0)
        val w = readNum(obj.get("w", Scopable.OR_NULL), defaultW)
        return XrPoint(x, y, z, w)
    }

    private fun readNum(v: BaseObject?, defaultVal: Double): Double {
        if (v == null || v === Undefined || v === Null) return defaultVal
        val d = v.toDouble()
        return if (d.isFinite()) d else defaultVal
    }

    private fun readContextDimension(glCtx: BaseObject, key: String, fallback: Int): Int {
        val direct = glCtx.get(key, Scopable.OR_NULL)
            ?.takeIf { it !== Undefined && it !== Null }
            ?.toInt()
        if (direct != null && direct > 0) return direct
        val canvasKey = if (key == "drawingBufferWidth") "width" else "height"
        val canvas = glCtx.get("canvas", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
        val fromCanvas = canvas?.get(canvasKey, Scopable.OR_NULL)
            ?.takeIf { it !== Undefined && it !== Null }
            ?.toInt()
        return if (fromCanvas != null && fromCanvas > 0) fromCanvas else fallback
    }

    private fun readStringArrayProperty(obj: BaseObject?, key: String): List<String> {
        if (obj == null || obj === Undefined || obj === Null) return emptyList()
        val arr = obj.get(key, Scopable.OR_NULL) ?: return emptyList()
        if (arr === Undefined || arr === Null) return emptyList()
        val len = arr.get("length", Scopable.OR_NULL)
            ?.takeIf { it !== Undefined && it !== Null }
            ?.toInt()
            ?: return emptyList()
        val out = ArrayList<String>(len.coerceAtLeast(0))
        for (i in 0 until len) {
            val item = arr.get(i)
            if (item !== Undefined && item !== Null) {
                out.add(item.toString())
            }
        }
        return out
    }

    private fun toJsArray(items: List<BaseObject?>): GenericArray =
        GenericArray(jsGlobal, jsGlobal.Array, Array(items.size) { idx -> items[idx] })

    private fun createDomException(name: String, message: String): BaseObject {
        if (name == "TypeError") {
            return JSError.Instance(
                jsGlobal.String!!,
                jsGlobal.Error,
                jsGlobal.Symbol.iteratorSymbol,
                jsGlobal.Number!!,
                "TypeError",
                message,
                "TypeError: $message"
            )
        }
        val ctor = jsGlobal.get("DOMException", Scopable.OR_NULL) as? BaseFunction
        return ctor?.construct(jsGlobal.wrap(message), jsGlobal.wrap(name))
            ?: JSError.Instance(
                jsGlobal.String!!,
                jsGlobal.Error,
                jsGlobal.Symbol.iteratorSymbol,
                jsGlobal.Number!!,
                name,
                message,
                "$name: $message"
            )
    }

    private fun throwDomError(name: String, message: String): Nothing {
        throw JSError.Thrown(createDomException(name, message))
    }

    private fun registerGlobal(name: String, value: BaseObject) {
        jsGlobal.setHidden(name, value)
        context.windowObj.setHidden(name, value)
    }

    private fun GenericObject.defineReadOnly(name: String, value: BaseObject) {
        defineProperty(name, fn("get_$name") { _, _ -> value }, jsGlobal.NOOP)
    }

    private fun illegalCtor(ctorName: String, parentProto: BaseObject? = null): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            init {
                if (parentProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(parentProto)
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")

            override fun construct(vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")

            override fun name(): String = ctorName
        }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
