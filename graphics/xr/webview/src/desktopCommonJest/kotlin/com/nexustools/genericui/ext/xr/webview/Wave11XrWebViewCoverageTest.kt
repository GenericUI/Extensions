package com.nexustools.genericui.ext.xr.webview

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.ext.xr.XrEnvironmentBlendMode
import com.nexustools.genericui.ext.xr.XrEye
import com.nexustools.genericui.ext.xr.XrFrameSnapshot
import com.nexustools.genericui.ext.xr.XrHandedness
import com.nexustools.genericui.ext.xr.XrInputSource
import com.nexustools.genericui.ext.xr.XrPoint
import com.nexustools.genericui.ext.xr.XrPose
import com.nexustools.genericui.ext.xr.XrProvider
import com.nexustools.genericui.ext.xr.XrProviderSession
import com.nexustools.genericui.ext.xr.XrReferenceSpaceType
import com.nexustools.genericui.ext.xr.XrRenderState
import com.nexustools.genericui.ext.xr.XrRigidTransform
import com.nexustools.genericui.ext.xr.XrRuntimeInfo
import com.nexustools.genericui.ext.xr.XrSessionManager
import com.nexustools.genericui.ext.xr.XrSessionMode
import com.nexustools.genericui.ext.xr.XrSessionOptions
import com.nexustools.genericui.ext.xr.XrTargetRayMode
import com.nexustools.genericui.ext.xr.XrUnsupportedException
import com.nexustools.genericui.ext.xr.XrView
import com.nexustools.genericui.ext.xr.XrViewerPose
import com.nexustools.genericui.ext.xr.XrVisibilityState
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined
import kotlin.math.PI

private class Wave11XrProvider(
    private val supportedModes: Set<XrSessionMode> = setOf(XrSessionMode.IMMERSIVE_VR, XrSessionMode.INLINE)
) : XrProvider {
    override val backendId: String = "wave11-xr"

    val endedSessions = ArrayList<String>()
    var seq: Int = 1
    var throwOnRequest: Throwable? = null
    var throwOnStepFrame: Throwable? = null
    var throwOnUpdateRenderState: Throwable? = null
    var useMonoNullScale: Boolean = false
    var useNullViewerPose: Boolean = false
    var emitGripInput: Boolean = false

    override fun isRuntimeAvailable(): Boolean = supportedModes.isNotEmpty()

    override fun probeRuntimeDetails(): XrRuntimeInfo = XrRuntimeInfo(
        available = isRuntimeAvailable(),
        backendId = backendId,
        runtimeName = "Wave11XR",
        reason = "Wave11 test provider"
    )

    override suspend fun isSessionSupported(mode: XrSessionMode): Boolean = mode in supportedModes

    override suspend fun requestSession(
        mode: XrSessionMode,
        options: XrSessionOptions
    ): XrProviderSession {
        throwOnRequest?.let { throw it }
        if (mode !in supportedModes) {
            throw XrUnsupportedException(
                backendName = backendId,
                message = "Unsupported mode ${mode.webName}",
                domErrorName = "NotSupportedError"
            )
        }
        return XrProviderSession(
            sessionId = "w11-xr-${seq++}",
            mode = mode,
            environmentBlendMode = XrEnvironmentBlendMode.ADDITIVE,
            visibilityState = XrVisibilityState.VISIBLE_BLURRED,
            enabledFeatures = setOf("viewer", "local"),
            supportedReferenceSpaces = setOf(
                XrReferenceSpaceType.VIEWER,
                XrReferenceSpaceType.LOCAL
            ),
            boundsGeometry = emptyList()
        )
    }

    override fun stepFrame(
        sessionId: String,
        predictedDisplayTimeMs: Double,
        renderState: XrRenderState
    ): XrFrameSnapshot {
        throwOnStepFrame?.let { throw it }
        val proj = XrView.symmetricPerspectiveMatrix(
            fovYRad = PI * 0.5,
            aspect = 1.0,
            near = renderState.depthNear,
            far = renderState.depthFar
        )
        val viewerPose = if (useNullViewerPose) {
            null
        } else {
            val view = if (useMonoNullScale) {
                XrView(
                    eye = XrEye.NONE,
                    projectionMatrix = proj,
                    transform = XrRigidTransform.IDENTITY,
                    recommendedViewportScale = null
                )
            } else {
                XrView(
                    eye = XrEye.LEFT,
                    projectionMatrix = proj,
                    transform = XrRigidTransform.IDENTITY,
                    recommendedViewportScale = 0.8
                )
            }
            XrViewerPose(
                transform = XrRigidTransform.IDENTITY,
                views = listOf(view),
                emulatedPosition = false
            )
        }
        val sources = if (emitGripInput) {
            listOf(
                XrInputSource(
                    id = "grip-1",
                    handedness = XrHandedness.LEFT,
                    targetRayMode = XrTargetRayMode.TRACKED_POINTER,
                    profiles = listOf("generic-hand"),
                    targetRayPose = null,
                    gripPose = XrPose(
                        transform = XrRigidTransform(XrPoint(0.25, 1.0, -0.5, 1.0)),
                        emulatedPosition = true
                    ),
                    selectPressed = false,
                    squeezePressed = false
                )
            )
        } else {
            emptyList()
        }
        return XrFrameSnapshot(
            predictedDisplayTimeMs = predictedDisplayTimeMs,
            viewerPose = viewerPose,
            inputSources = sources,
            visibilityState = XrVisibilityState.VISIBLE
        )
    }

    override fun updateRenderState(sessionId: String, renderState: XrRenderState) {
        throwOnUpdateRenderState?.let { throw it }
    }

    override fun endSession(sessionId: String) {
        endedSessions.add(sessionId)
    }
}

private fun createWave11XrRuntime(
    xrEnabled: Boolean = true,
    jsErrors: MutableList<String> = ArrayList(),
    onHostPluginRequest: (pluginId: String, command: String, payload: BinaryValue?) -> BinaryValue?
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_XR to xrEnabled),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
        onHostPluginRequest = onHostPluginRequest
    )
}

@JestSuite
val wave11XrWebViewCoverageSuite: JestSuiteNode = jestSuite("Wave11XrWebViewCoverageTest") {

    beforeEach {
        WebViewFeaturePluginRegistry.unregister(XrWebViewFeaturePlugin.PLUGIN_ID)
        XrSessionManager.shared.setInlineFallbackEnabled(false)
        XrSessionManager.shared.resetProvider()
        XrSessionManager.shared.endAllSessions()
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(XrWebViewFeaturePlugin.PLUGIN_ID)
        XrSessionManager.shared.endAllSessions()
        XrSessionManager.shared.resetProvider()
        XrSessionManager.shared.setInlineFallbackEnabled(false)
    }

    it("covers XrWebViewFeaturePlugin unregistered lookups, multi-context attach/detach, devicechange listener, and step/request error fallbacks", timeoutMs = 15_000L) {
        val provider = Wave11XrProvider(supportedModes = setOf(XrSessionMode.INLINE))
        val manager = XrSessionManager(initialProvider = provider)
        val plugin = XrWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        val emitted1 = ArrayList<String>()
        val emitted2 = ArrayList<String>()
        val ctx1 = WebViewHostPluginContext(
            webViewId = "w11-wv-1",
            config = WebViewConfig(),
            workerEventEmitter = { _, evt, _ -> emitted1.add(evt); true }
        )
        val ctx1Replacement = WebViewHostPluginContext(
            webViewId = "w11-wv-1",
            config = WebViewConfig(),
            workerEventEmitter = { _, evt, _ -> emitted1.add("rep:$evt"); true }
        )
        val ctx2 = WebViewHostPluginContext(
            webViewId = "w11-wv-2",
            config = WebViewConfig(),
            workerEventEmitter = { _, evt, _ -> emitted2.add(evt); true }
        )

        // Unregistered runtime / engine lookups
        val unregisteredRt = createWave11XrRuntime(xrEnabled = false) { _, _, _ -> null }
        try {
            expect(plugin.hasPendingAsyncWork(unregisteredRt)).toBe(false)
            plugin.onDocumentDisposed(unregisteredRt.engine)
        } finally {
            unregisteredRt.dispose()
        }

        // Multiple attach/detach & stale context detach guard
        plugin.onHostSessionAttached(ctx1)
        plugin.onHostSessionAttached(ctx2)
        plugin.onHostSessionAttached(ctx1Replacement)
        plugin.onHostSessionDetached(ctx1) // ctx1 !== ctx1Replacement -> keeps ctx1Replacement

        // Trigger XrSessionManager deviceChangeListener -> emitDeviceChange()
        val provider2 = Wave11XrProvider(supportedModes = setOf(XrSessionMode.INLINE, XrSessionMode.IMMERSIVE_VR))
        manager.setProviderOverride(provider2)
        expect(emitted2.contains(XrWebViewFeaturePlugin.EVT_DEVICE_CHANGE)).toBe(true)
        expect(emitted1.contains("rep:${XrWebViewFeaturePlugin.EVT_DEVICE_CHANGE}")).toBe(true)

        // isSupported with null payload and unsupported mode
        val nullSup = plugin.handleHostPluginRequest(XrWebViewFeaturePlugin.CMD_IS_SUPPORTED, null, ctx2)!!
        expect(nullSup["ok"]?.asBoolean(true)).toBe(false)
        expect(nullSup["errorName"]?.asString()).toEqual("TypeError")

        val arSup = plugin.handleHostPluginRequest(
            XrWebViewFeaturePlugin.CMD_IS_SUPPORTED,
            BinaryValue.ofObject(linkedMapOf("mode" to BinaryValue.ofString("immersive-ar"))),
            ctx2
        )!!
        expect(arSup["ok"]?.asBoolean(false)).toBe(true)
        expect(arSup["supported"]?.asBoolean(true)).toBe(false)

        // requestSession with null payload & non-string arrays & generic null-message exception
        expect(
            plugin.handleHostPluginRequest(XrWebViewFeaturePlugin.CMD_REQUEST_SESSION, null, ctx2)
                ?.get("errorName")?.asString()
        ).toEqual("TypeError")

        provider2.throwOnRequest = RuntimeException()
        val reqNullMsgErr = plugin.handleHostPluginRequest(
            XrWebViewFeaturePlugin.CMD_REQUEST_SESSION,
            BinaryValue.ofObject(
                linkedMapOf(
                    "mode" to BinaryValue.ofString("inline"),
                    "requiredFeatures" to BinaryValue.ofArray(listOf(BinaryValue.ofInt(1))),
                    "optionalFeatures" to BinaryValue.ofArray(listOf(BinaryValue.Null))
                )
            ),
            ctx2
        )!!
        expect(reqNullMsgErr["ok"]?.asBoolean(true)).toBe(false)
        expect(reqNullMsgErr["errorName"]?.asString()).toEqual("NotSupportedError")
        provider2.throwOnRequest = null

        val sessRes = plugin.handleHostPluginRequest(
            XrWebViewFeaturePlugin.CMD_REQUEST_SESSION,
            BinaryValue.ofObject(linkedMapOf("mode" to BinaryValue.ofString("inline"))),
            ctx2
        )!!
        val sid = sessRes["sessionId"]?.asString()!!

        // stepFrame with omitted optional fields, then non-null renderState fields + mono view (recommendedViewportScale = null)
        provider2.useMonoNullScale = true
        provider2.emitGripInput = true
        val stepMinimal = plugin.handleHostPluginRequest(
            XrWebViewFeaturePlugin.CMD_STEP_FRAME,
            BinaryValue.ofObject(linkedMapOf("sessionId" to BinaryValue.ofString(sid))),
            ctx2
        )!!
        expect(stepMinimal["ok"]?.asBoolean(false)).toBe(true)

        val stepFull = plugin.handleHostPluginRequest(
            XrWebViewFeaturePlugin.CMD_STEP_FRAME,
            BinaryValue.ofObject(
                linkedMapOf(
                    "sessionId" to BinaryValue.ofString(sid),
                    "predictedDisplayTimeMs" to BinaryValue.ofDouble(32.0),
                    "depthNear" to BinaryValue.ofDouble(0.2),
                    "depthFar" to BinaryValue.ofDouble(500.0),
                    "inlineVerticalFieldOfView" to BinaryValue.ofDouble(1.1),
                    "baseLayerWidth" to BinaryValue.ofInt(800),
                    "baseLayerHeight" to BinaryValue.ofInt(600)
                )
            ),
            ctx2
        )!!
        expect(stepFull["ok"]?.asBoolean(false)).toBe(true)

        // stepFrame catching non-XrUnsupportedException Throwable (with message and null message)
        provider2.throwOnStepFrame = IllegalStateException("Generic step crash")
        val stepGenericErr = plugin.handleHostPluginRequest(
            XrWebViewFeaturePlugin.CMD_STEP_FRAME,
            BinaryValue.ofObject(linkedMapOf("sessionId" to BinaryValue.ofString(sid))),
            ctx2
        )!!
        expect(stepGenericErr["ok"]?.asBoolean(true)).toBe(false)
        expect(stepGenericErr["errorName"]?.asString()).toEqual("InvalidStateError")
        expect(stepGenericErr["message"]?.asString()).toEqual("Generic step crash")

        provider2.throwOnStepFrame = RuntimeException()
        val stepNullMsgErr = plugin.handleHostPluginRequest(
            XrWebViewFeaturePlugin.CMD_STEP_FRAME,
            BinaryValue.ofObject(linkedMapOf("sessionId" to BinaryValue.ofString(sid))),
            ctx2
        )!!
        expect(stepNullMsgErr["message"]?.asString()).toEqual("Failed stepping XR frame.")
        provider2.throwOnStepFrame = null

        // updateRenderState with BinaryValue.Null values and non-null values
        val updNulls = plugin.handleHostPluginRequest(
            XrWebViewFeaturePlugin.CMD_UPDATE_RENDER_STATE,
            BinaryValue.ofObject(
                linkedMapOf(
                    "sessionId" to BinaryValue.ofString(sid),
                    "depthNear" to BinaryValue.Null,
                    "depthFar" to BinaryValue.Null,
                    "inlineVerticalFieldOfView" to BinaryValue.Null,
                    "baseLayerWidth" to BinaryValue.Null,
                    "baseLayerHeight" to BinaryValue.Null
                )
            ),
            ctx2
        )!!
        expect(updNulls["ok"]?.asBoolean(false)).toBe(true)

        val updNonNulls = plugin.handleHostPluginRequest(
            XrWebViewFeaturePlugin.CMD_UPDATE_RENDER_STATE,
            BinaryValue.ofObject(
                linkedMapOf(
                    "sessionId" to BinaryValue.ofString(sid),
                    "depthNear" to BinaryValue.ofDouble(0.15),
                    "depthFar" to BinaryValue.ofDouble(300.0),
                    "inlineVerticalFieldOfView" to BinaryValue.ofDouble(1.0),
                    "baseLayerWidth" to BinaryValue.ofInt(1024),
                    "baseLayerHeight" to BinaryValue.ofInt(768)
                )
            ),
            ctx2
        )!!
        expect(updNonNulls["ok"]?.asBoolean(false)).toBe(true)

        // endSession unknown id
        val endUnknown = plugin.handleHostPluginRequest(
            XrWebViewFeaturePlugin.CMD_END_SESSION,
            BinaryValue.ofObject(linkedMapOf("sessionId" to BinaryValue.ofString("does-not-exist"))),
            ctx2
        )!!
        expect(endUnknown["ok"]?.asBoolean(true)).toBe(false)

        plugin.onHostSessionDetached(ctx1Replacement)
        plugin.onHostSessionDetached(ctx2)
    }

    it("covers NjsXrBridge validation branches, getters, gripSpace, event constructors, mono viewport, and host exception fallbacks", timeoutMs = 15_000L) {
        val provider = Wave11XrProvider()
        val manager = XrSessionManager(initialProvider = provider)
        val plugin = XrWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "w11-wv-js",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        var throwOnIsSupported = false
        var throwOnRequestSession = false
        var requestThrowNullMsg = false
        var throwOnUpdateRenderState = false
        var throwOnStepFrame = false
        var returnNullOnStepFrame = false
        var returnFailOnStepFrame = false
        var customStepSnapshot: BinaryValue? = null
        var customMinimalSessionResponse = false
        var throwOnEndSession = false

        runtime = createWave11XrRuntime(xrEnabled = true, jsErrors = jsErrors) { reqPluginId, command, payload ->
            when (command) {
                XrWebViewFeaturePlugin.CMD_IS_SUPPORTED -> {
                    if (throwOnIsSupported) throw IllegalStateException("Host isSupported boom")
                }
                XrWebViewFeaturePlugin.CMD_REQUEST_SESSION -> {
                    if (throwOnRequestSession) {
                        if (requestThrowNullMsg) throw RuntimeException() else throw IllegalStateException("Host request boom")
                    }
                    if (customMinimalSessionResponse) {
                        return@createWave11XrRuntime BinaryValue.ofObject(
                            linkedMapOf("ok" to BinaryValue.ofBoolean(true))
                        )
                    }
                }
                XrWebViewFeaturePlugin.CMD_UPDATE_RENDER_STATE -> {
                    if (throwOnUpdateRenderState) throw IllegalStateException("Host updateRenderState boom")
                }
                XrWebViewFeaturePlugin.CMD_STEP_FRAME -> {
                    if (throwOnStepFrame) throw IllegalStateException("Host stepFrame boom")
                    if (returnNullOnStepFrame) return@createWave11XrRuntime null
                    if (returnFailOnStepFrame) {
                        return@createWave11XrRuntime BinaryValue.ofObject(linkedMapOf("ok" to BinaryValue.ofBoolean(false)))
                    }
                    customStepSnapshot?.let { return@createWave11XrRuntime it }
                }
                XrWebViewFeaturePlugin.CMD_END_SESSION -> {
                    if (throwOnEndSession) throw IllegalStateException("Host endSession boom")
                }
            }
            WebViewFeaturePluginRegistry.find(reqPluginId)
                ?.handleHostPluginRequest(command, payload, hostCtx)
        }

        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://xr-w11.test/")

            // Verify AbstractFunction.name() across installed XR constructors and methods
            val jsGlobal = runtime.pluginContext.jsGlobal
            val ctorNames = listOf(
                "DOMPointReadOnly",
                "XRRigidTransform",
                "XRViewport",
                "XRPose",
                "XRViewerPose",
                "XRView",
                "XRSpace",
                "XRReferenceSpace",
                "XRBoundedReferenceSpace",
                "XRRenderState",
                "XRInputSource",
                "XRInputSourceArray",
                "XRWebGLLayer",
                "XRSessionEvent",
                "XRInputSourceEvent",
                "XRReferenceSpaceEvent",
                "XRSystem",
                "XRSession",
                "XRFrame"
            ).map { key ->
                (jsGlobal.get(key, Scopable.OR_NULL) as? AbstractFunction)?.name().orEmpty()
            }
            expect(ctorNames).toEqual(
                listOf(
                    "DOMPointReadOnly",
                    "XRRigidTransform",
                    "XRViewport",
                    "XRPose",
                    "XRViewerPose",
                    "XRView",
                    "XRSpace",
                    "XRReferenceSpace",
                    "XRBoundedReferenceSpace",
                    "XRRenderState",
                    "XRInputSource",
                    "XRInputSourceArray",
                    "XRWebGLLayer",
                    "XRSessionEvent",
                    "XRInputSourceEvent",
                    "XRReferenceSpaceEvent",
                    "XRSystem",
                    "XRSession",
                    "XRFrame"
                )
            )
            val isSupFn = ((jsGlobal.get("XRSystem", Scopable.OR_NULL) as AbstractFunction)
                .prototype().get("isSessionSupported", Scopable.OR_NULL) as? AbstractFunction)
            expect(isSupFn?.name()).toEqual("isSessionSupported")

            // Host exception fallbacks for isSessionSupported & requestSession
            throwOnIsSupported = true
            runtime.evaluateJavaScript(
                "window.__w11SupThrow = null; navigator.xr.isSessionSupported('inline').then(function(v) { window.__w11SupThrow = v; });"
            )
            runtime.stepPeriodicTick(16f)
            expect(runtime.evaluateJavaScript("String(window.__w11SupThrow)").second).toEqual("false")
            throwOnIsSupported = false

            throwOnRequestSession = true
            runtime.evaluateJavaScript(
                "window.__w11ReqThrow = ''; navigator.xr.requestSession('inline').catch(function(e) { window.__w11ReqThrow = e.name + ':' + e.message; });"
            )
            runtime.stepPeriodicTick(16f)
            expect(runtime.evaluateJavaScript("window.__w11ReqThrow").second).toEqual("NotSupportedError:Host request boom")

            requestThrowNullMsg = true
            runtime.evaluateJavaScript(
                "window.__w11ReqNullMsg = ''; navigator.xr.requestSession('inline').catch(function(e) { window.__w11ReqNullMsg = e.name + ':' + e.message; });"
            )
            runtime.stepPeriodicTick(16f)
            expect(runtime.evaluateJavaScript("window.__w11ReqNullMsg").second).toEqual("NotSupportedError:Host XR request failed.")
            throwOnRequestSession = false
            requestThrowNullMsg = false

            // DOMPointReadOnly, XRRigidTransform inverse caching, XRSession/RenderState getters, event ctors, layer & frame errors
            provider.useMonoNullScale = true
            provider.emitGripInput = true
            runtime.evaluateJavaScript(
                """
                window.__w11 = { errs: [] };
                function catchName(fn) { try { fn(); return 'ok'; } catch (e) { return e.name; } }

                var dpEmpty = new DOMPointReadOnly();
                var dpNaN = new DOMPointReadOnly(NaN, Infinity, undefined, null);
                var dpFromNull = DOMPointReadOnly.fromPoint(null);
                var dpFromNone = DOMPointReadOnly.fromPoint();
                window.__w11.pts = [
                  dpEmpty.x, dpEmpty.w, dpNaN.x, dpNaN.y, dpNaN.w,
                  dpFromNull.x, dpFromNull.w, dpFromNone.y, dpFromNone.w
                ].join('|');

                var tf = new XRRigidTransform(null, undefined);
                var inv1 = tf.inverse;
                var inv2 = tf.inverse;
                window.__w11.invCached = (inv1 === inv2) && (inv1.inverse === tf);

                window.__w11.protoErrs = [
                  catchName(function() { XRSession.prototype.requestReferenceSpace.call({}, 'local'); })
                ].join('|');

                navigator.xr.requestSession('immersive-vr', {
                  requiredFeatures: 123,
                  optionalFeatures: [null, undefined, 'local']
                }).then(function(s1) {
                  window.__w11.s1 = s1;
                  return navigator.xr.requestSession('inline').then(function(s2) {
                    window.__w11.s2 = s2;
                    return Promise.all([
                      s1.requestReferenceSpace('local'),
                      s2.requestReferenceSpace('viewer')
                    ]).then(function(spaces) {
                      var sp1 = spaces[0];
                      var sp2 = spaces[1];
                      window.__w11.sp1 = sp1;
                      window.__w11.sp2 = sp2;

                      // Session & renderState getters
                      s1.updateRenderState();
                      s1.updateRenderState(null);
                      s1.updateRenderState({ depthNear: -1, depthFar: 0.01, inlineVerticalFieldOfView: -2 });
                      s1.updateRenderState({ depthNear: NaN, depthFar: Infinity, inlineVerticalFieldOfView: NaN });
                      s1.updateRenderState({ inlineVerticalFieldOfView: 1.25 });
                      var rs = s1.renderState;
                      window.__w11.getters = [
                        rs.depthNear,
                        rs.depthFar,
                        rs.inlineVerticalFieldOfView,
                        rs.baseLayer === null,
                        s1.visibilityState,
                        s1.environmentBlendMode,
                        s1.enabledFeatures.length
                      ].join('|');

                      // Layer validation & default fallback dimensions
                      window.__w11.layerErrs = [
                        catchName(function() { new XRWebGLLayer(s1); }),
                        catchName(function() { new XRWebGLLayer(s1, null); }),
                        catchName(function() { s1.updateRenderState({ baseLayer: {} }); }),
                        catchName(function() { s2.updateRenderState({ baseLayer: new XRWebGLLayer(s1, { drawingBufferWidth: 200, drawingBufferHeight: 100 }) }); }),
                        catchName(function() { s1.requestAnimationFrame(); }),
                        catchName(function() { s1.requestAnimationFrame('not-fn'); })
                      ].join('|');

                      var fallbackLayer = new XRWebGLLayer(s1, { drawingBufferWidth: 0, drawingBufferHeight: -5, canvas: { width: 0, height: -2 } }, null);
                      var undefOptsLayer = new XRWebGLLayer(s1, { drawingBufferWidth: 300, drawingBufferHeight: 200 }, {
                        antialias: undefined, ignoreDepthValues: undefined, framebufferScaleFactor: null
                      });
                      window.__w11.layerSizes = fallbackLayer.framebufferWidth + 'x' + fallbackLayer.framebufferHeight + ',' +
                        undefOptsLayer.framebufferWidth + 'x' + undefOptsLayer.framebufferHeight;
                      s1.updateRenderState({ baseLayer: undefOptsLayer });

                      // SessionEvent, InputSourceEvent, ReferenceSpaceEvent valid & missing fields
                      var se = new XRSessionEvent('end', { session: s1 });
                      se.preventDefault(); // cancelable is false -> defaultPrevented stays false
                      var rseNoTf = new XRReferenceSpaceEvent('reset', { referenceSpace: sp1 });
                      window.__w11.evtsOk = (se.session === s1) + '|' + se.defaultPrevented + '|' + (rseNoTf.transform === null) + '|' +
                        catchName(function() { new XRSessionEvent('end', { session: null }); }) + '|' +
                        catchName(function() { new XRReferenceSpaceEvent('reset', { referenceSpace: null }); });

                      // cancelAnimationFrame edge cases & active rAF validation
                      s1.cancelAnimationFrame();
                      s1.cancelAnimationFrame(null);

                      s1.requestAnimationFrame(function(t, frame) {
                        var raySpace = s1.inputSources[0].targetRaySpace;
                        var gripSpace = s1.inputSources[0].gripSpace;
                        var vp = frame.getViewerPose(sp1);
                        var monoView = vp.views[0];
                        var monoVp = undefOptsLayer.getViewport(monoView);
                        var gripPose = frame.getPose(gripSpace, sp1);
                        var nullRayPose = frame.getPose(raySpace, sp1);

                        window.__w11.frameChecks = [
                          monoView.eye,
                          monoView.recommendedViewportScale === null,
                          monoVp.x + ',' + monoVp.width + ',' + monoVp.height,
                          gripPose !== null && gripPose.emulatedPosition === true && gripPose.linearVelocity === null && gripPose.angularVelocity === null,
                          nullRayPose === null,
                          catchName(function() { undefOptsLayer.getViewport({}); }),
                          catchName(function() { frame.getViewerPose({}); }),
                          catchName(function() { frame.getViewerPose(sp2); }),
                          catchName(function() { frame.getPose({}, sp1); }),
                          catchName(function() { frame.getPose(sp1, {}); }),
                          catchName(function() { new XRInputSourceEvent('select', { frame: frame }); }),
                          catchName(function() { new XRInputSourceEvent('select', { frame: null, inputSource: s1.inputSources[0] }); })
                        ].join('|');

                        var iseOk = new XRInputSourceEvent('select', { frame: frame, inputSource: s1.inputSources[0] });
                        window.__w11.iseOk = (iseOk.frame === frame && iseOk.inputSource === s1.inputSources[0]);

                        // Queue two callbacks in same rAF tick: 1st ends session so 2nd sees state.ended == true
                        s1.requestAnimationFrame(function() {
                          s1.end();
                        });
                        s1.requestAnimationFrame(function() {
                          window.__w11.secondRafRan = true;
                        });
                      });
                    });
                  });
                }).catch(function(e) {
                  window.__w11.fatal = e.name + ':' + e.message;
                });
                """.trimIndent()
            )
            repeat(8) { runtime.stepPeriodicTick(16f) }

            expect(runtime.evaluateJavaScript("window.__w11.fatal || ''").second).toEqual("")
            expect(runtime.evaluateJavaScript("window.__w11.pts").second).toEqual("0|1|0|0|1|0|1|0|1")
            expect(runtime.evaluateJavaScript("String(window.__w11.invCached)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__w11.protoErrs").second).toEqual("TypeError")
            expect(runtime.evaluateJavaScript("window.__w11.getters").second).toEqual("0.1|1000|1.25|true|visible-blurred|additive|2")
            expect(runtime.evaluateJavaScript("window.__w11.layerErrs").second).toEqual(
                "TypeError|TypeError|TypeError|InvalidStateError|TypeError|TypeError"
            )
            expect(runtime.evaluateJavaScript("window.__w11.layerSizes").second).toEqual("1024x1024,300x200")
            expect(runtime.evaluateJavaScript("window.__w11.evtsOk").second).toEqual("true|false|true|TypeError|TypeError")
            expect(runtime.evaluateJavaScript("window.__w11.frameChecks").second).toEqual(
                "none|true|0,300,200|true|true|TypeError|TypeError|InvalidStateError|TypeError|TypeError|TypeError|TypeError"
            )
            expect(runtime.evaluateJavaScript("String(window.__w11.iseOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w11.secondRafRan || false)").second).toEqual("false")

            // Ended session requestReferenceSpace -> InvalidStateError; updateRenderState when host throws
            throwOnUpdateRenderState = true
            runtime.evaluateJavaScript(
                """
                window.__w11.endedSpaceErr = '';
                window.__w11.s1.requestReferenceSpace('local').catch(function(e) {
                  window.__w11.endedSpaceErr = e.name;
                });
                window.__w11.s2.updateRenderState({ depthNear: 0.2 });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(16f)
            expect(runtime.evaluateJavaScript("window.__w11.endedSpaceErr").second).toEqual("InvalidStateError")
            throwOnUpdateRenderState = false

            // decodeFrameSnapshot fallbacks: short projectionMatrix (< 16), null orientation, null position, null viewerPose, invalid enums
            customStepSnapshot = BinaryValue.ofObject(
                linkedMapOf(
                    "ok" to BinaryValue.ofBoolean(true),
                    "visibilityState" to BinaryValue.ofString("unknown-vis"),
                    "viewerPose" to BinaryValue.ofObject(
                        linkedMapOf(
                            "transform" to BinaryValue.ofObject(
                                linkedMapOf(
                                    "position" to BinaryValue.Null,
                                    "orientation" to BinaryValue.Null
                                )
                            ),
                            "views" to BinaryValue.ofArray(
                                listOf(
                                    BinaryValue.ofObject(
                                        linkedMapOf(
                                            "eye" to BinaryValue.ofString("invalid-eye"),
                                            "projectionMatrix" to BinaryValue.ofArray(listOf(BinaryValue.ofDouble(1.0)))
                                        )
                                    )
                                )
                            )
                        )
                    ),
                    "inputSources" to BinaryValue.ofArray(
                        listOf(
                            BinaryValue.ofObject(
                                linkedMapOf(
                                    "handedness" to BinaryValue.ofString("invalid-hand"),
                                    "targetRayMode" to BinaryValue.ofString("invalid-ray"),
                                    "profiles" to BinaryValue.ofArray(listOf(BinaryValue.Null))
                                )
                            )
                        )
                    )
                )
            )
            runtime.evaluateJavaScript(
                """
                window.__w11.decSnap = '';
                window.__w11.s2.requestAnimationFrame(function(t, f) {
                  var p = f.getViewerPose(window.__w11.sp2);
                  window.__w11.decSnap = p.views[0].eye + '|' + p.views[0].projectionMatrix.length + '|' +
                    window.__w11.s2.inputSources[0].handedness + '|' + window.__w11.s2.inputSources[0].targetRayMode;
                });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(16f)
            expect(runtime.evaluateJavaScript("window.__w11.decSnap").second).toEqual("none|16|none|gaze")

            // Null viewerPose in JS rAF
            customStepSnapshot = BinaryValue.ofObject(
                linkedMapOf(
                    "ok" to BinaryValue.ofBoolean(true),
                    "viewerPose" to BinaryValue.Null
                )
            )
            runtime.evaluateJavaScript(
                """
                window.__w11.nullPoseJs = false;
                window.__w11.s2.requestAnimationFrame(function(t, f) {
                  window.__w11.nullPoseJs = (f.getViewerPose(window.__w11.sp2) === null);
                });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(16f)
            expect(runtime.evaluateJavaScript("String(window.__w11.nullPoseJs)").second).toEqual("true")
            customStepSnapshot = null

            // stepSessionFrame host throw, null response, and ok=false (ends session)
            throwOnStepFrame = true
            runtime.evaluateJavaScript("window.__w11.s2.requestAnimationFrame(function() {});")
            runtime.stepPeriodicTick(16f)
            throwOnStepFrame = false

            returnNullOnStepFrame = true
            runtime.evaluateJavaScript("window.__w11.s2.requestAnimationFrame(function() {});")
            runtime.stepPeriodicTick(16f)
            returnNullOnStepFrame = false

            returnFailOnStepFrame = true
            runtime.evaluateJavaScript(
                """
                window.__w11.s2EndedByStep = false;
                window.__w11.s2.onend = function() { window.__w11.s2EndedByStep = true; };
                window.__w11.s2.requestAnimationFrame(function() {});
                """.trimIndent()
            )
            runtime.stepPeriodicTick(16f)
            expect(runtime.evaluateJavaScript("String(window.__w11.s2EndedByStep)").second).toEqual("true")
            returnFailOnStepFrame = false

            // Minimal session response defaults + endSession host throw during finalizeSessionEnd and resetForNewDocument
            customMinimalSessionResponse = true
            throwOnEndSession = true
            runtime.evaluateJavaScript(
                """
                window.__w11.minSessOk = false;
                navigator.xr.requestSession('inline').then(function(sm) {
                  window.__w11.minSessOk = (sm.enabledFeatures.length === 0) && (sm.environmentBlendMode === 'opaque');
                  return sm.end();
                });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(16f)
            expect(runtime.evaluateJavaScript("String(window.__w11.minSessOk)").second).toEqual("true")
            customMinimalSessionResponse = false

            // Active session + queued rAF interrupted by loadHtml (covers docEpoch check and resetForNewDocument catch)
            runtime.evaluateJavaScript(
                """
                navigator.xr.requestSession('inline').then(function(s3) {
                  s3.requestAnimationFrame(function() {});
                });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(16f)
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://xr-w11.test/nav2")
            runtime.stepPeriodicTick(16f)
            throwOnEndSession = false

            // EVT_SESSION_ENDED edge cases (null payload, unknown sessionId, already ended)
            runtime.dispatchWorkerPluginEvent(XrWebViewFeaturePlugin.PLUGIN_ID, XrWebViewFeaturePlugin.EVT_SESSION_ENDED, null)
            runtime.dispatchWorkerPluginEvent(
                XrWebViewFeaturePlugin.PLUGIN_ID,
                XrWebViewFeaturePlugin.EVT_SESSION_ENDED,
                BinaryValue.ofObject(linkedMapOf("sessionId" to BinaryValue.ofString("missing-id")))
            )
            runtime.dispatchWorkerPluginEvent(XrWebViewFeaturePlugin.PLUGIN_ID, "unknown.xr.event", null)

            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }

    it("covers NjsXrBridge existing DOMPointReadOnly reuse and createDomException fallback without DOMException global", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave11XrRuntime(xrEnabled = false, jsErrors = jsErrors) { _, _, _ -> null }
        try {
            val ctx = runtime.pluginContext
            val jsGlobal = ctx.jsGlobal

            // Install a custom DOMPointReadOnly before NjsXrBridge.install() to exercise the early-return path
            val customPointCtor = object : AbstractFunction(jsGlobal) {
                override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = Undefined
                override fun construct(vararg params: BaseObject): BaseObject = GenericObject(this, jsGlobal)
                override fun name(): String = "CustomDOMPointReadOnly"
            }
            jsGlobal.setHidden("DOMPointReadOnly", customPointCtor)
            jsGlobal.setHidden("DOMException", Undefined)

            val bridge = NjsXrBridge(ctx)
            bridge.install()

            runtime.evaluateJavaScript(
                """
                window.__w11FallbackErr = '';
                navigator.xr.requestSession('immersive-vr').catch(function(e) {
                  window.__w11FallbackErr = e.name + ':' + e.message;
                });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(16f)
            expect(runtime.evaluateJavaScript("window.__w11FallbackErr").second)
                .toEqual("NotSupportedError:XRSession mode 'immersive-vr' is not supported.")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }
}
