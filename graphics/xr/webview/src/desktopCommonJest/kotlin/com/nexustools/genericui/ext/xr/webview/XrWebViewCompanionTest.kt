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
import com.nexustools.genericui.ext.xr.XrQuaternion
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
import kotlin.math.PI

private class CompanionTestXrProvider(
    private val supportedModes: Set<XrSessionMode> = setOf(XrSessionMode.IMMERSIVE_VR, XrSessionMode.INLINE)
) : XrProvider {
    override val backendId: String = "companion-test-xr"

    val endedSessions = ArrayList<String>()
    private var seq: Int = 1

    override fun isRuntimeAvailable(): Boolean = supportedModes.isNotEmpty()

    override fun probeRuntimeDetails(): XrRuntimeInfo = XrRuntimeInfo(
        available = isRuntimeAvailable(),
        backendId = backendId,
        runtimeName = "CompanionTestOpenXR",
        reason = if (isRuntimeAvailable()) "Test provider active." else "No modes supported."
    )

    override suspend fun isSessionSupported(mode: XrSessionMode): Boolean = mode in supportedModes

    override suspend fun requestSession(
        mode: XrSessionMode,
        options: XrSessionOptions
    ): XrProviderSession {
        if (mode !in supportedModes) {
            throw XrUnsupportedException(
                backendName = backendId,
                message = "Mode '${mode.webName}' is not supported by test provider.",
                domErrorName = "NotSupportedError"
            )
        }
        return XrProviderSession(
            sessionId = "wv-xr-${seq++}",
            mode = mode,
            environmentBlendMode = XrEnvironmentBlendMode.OPAQUE,
            visibilityState = XrVisibilityState.VISIBLE,
            enabledFeatures = (setOf("viewer", "local") + options.requiredFeatures + options.optionalFeatures),
            supportedReferenceSpaces = setOf(
                XrReferenceSpaceType.VIEWER,
                XrReferenceSpaceType.LOCAL,
                XrReferenceSpaceType.LOCAL_FLOOR,
                XrReferenceSpaceType.BOUNDED_FLOOR
            ),
            boundsGeometry = listOf(
                XrPoint(-2.0, 0.0, -2.0, 1.0),
                XrPoint(2.0, 0.0, -2.0, 1.0),
                XrPoint(2.0, 0.0, 2.0, 1.0),
                XrPoint(-2.0, 0.0, 2.0, 1.0)
            )
        )
    }

    override fun stepFrame(
        sessionId: String,
        predictedDisplayTimeMs: Double,
        renderState: XrRenderState
    ): XrFrameSnapshot {
        val aspect = (renderState.baseLayerWidth.coerceAtLeast(1).toDouble() * 0.5) /
            renderState.baseLayerHeight.coerceAtLeast(1).toDouble()
        val proj = XrView.symmetricPerspectiveMatrix(
            fovYRad = PI * 0.5,
            aspect = aspect,
            near = renderState.depthNear,
            far = renderState.depthFar
        )
        val left = XrView(
            eye = XrEye.LEFT,
            projectionMatrix = proj,
            transform = XrRigidTransform(position = XrPoint(-0.032, 1.6, 0.0, 1.0)),
            recommendedViewportScale = 1.0
        )
        val right = XrView(
            eye = XrEye.RIGHT,
            projectionMatrix = proj,
            transform = XrRigidTransform(position = XrPoint(0.032, 1.6, 0.0, 1.0)),
            recommendedViewportScale = 1.0
        )
        val controller = XrInputSource(
            id = "hand-left",
            handedness = XrHandedness.LEFT,
            targetRayMode = XrTargetRayMode.TRACKED_POINTER,
            profiles = listOf("generic-trigger"),
            targetRayPose = XrPose(
                transform = XrRigidTransform(position = XrPoint(-0.2, 1.1, -0.4, 1.0))
            ),
            gripPose = XrPose(
                transform = XrRigidTransform(position = XrPoint(-0.2, 1.05, -0.35, 1.0))
            ),
            selectPressed = false
        )
        return XrFrameSnapshot(
            predictedDisplayTimeMs = predictedDisplayTimeMs,
            viewerPose = XrViewerPose(
                transform = XrRigidTransform(
                    position = XrPoint(0.0, 1.6, 0.0, 1.0),
                    orientation = XrQuaternion.IDENTITY
                ),
                views = listOf(left, right),
                emulatedPosition = false
            ),
            inputSources = listOf(controller),
            visibilityState = XrVisibilityState.VISIBLE
        )
    }

    override fun endSession(sessionId: String) {
        endedSessions.add(sessionId)
    }
}

private fun createXrTestRuntime(
    capabilities: WebViewResolvedCapabilities,
    jsErrors: MutableList<String> = ArrayList(),
    onHostPluginRequest: (pluginId: String, command: String, payload: BinaryValue?) -> BinaryValue?
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = capabilities,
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
val xrWebViewCompanionSuite: JestSuiteNode = jestSuite("XrWebViewCompanionTest") {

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

    it("gates navigator.xr and all WebXR constructors when capabilities.xr is false", timeoutMs = 15_000L) {
        XrWebViewExtension.register()
        XrWebViewExtension.register()
        expect(WebViewFeaturePluginRegistry.find(XrWebViewFeaturePlugin.PLUGIN_ID)).toBeNotNull()
        expect(WebViewFeaturePluginRegistry.all().count { it.pluginId == XrWebViewFeaturePlugin.PLUGIN_ID }).toEqual(1)

        val jsErrors = ArrayList<String>()
        val runtime = createXrTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_XR to false),
            jsErrors = jsErrors,
            onHostPluginRequest = { _, _, _ -> null }
        )
        try {
            val res = runtime.evaluateJavaScript(
                listOf(
                    "typeof navigator.xr",
                    "typeof XRSystem",
                    "typeof XRSession",
                    "typeof XRRenderState",
                    "typeof XRReferenceSpace",
                    "typeof XRBoundedReferenceSpace",
                    "typeof XRFrame",
                    "typeof XRSpace",
                    "typeof XRPose",
                    "typeof XRViewerPose",
                    "typeof XRView",
                    "typeof XRRigidTransform",
                    "typeof XRViewport",
                    "typeof XRWebGLLayer",
                    "typeof XRInputSource",
                    "typeof XRInputSourceArray",
                    "typeof XRSessionEvent",
                    "typeof XRInputSourceEvent",
                    "typeof XRReferenceSpaceEvent"
                ).joinToString(" + '|' + ")
            ).second
            expect(res).toEqual(List(19) { "undefined" }.joinToString("|"))
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("exposes WebXR constructors and rejects unsupported immersive-vr with NotSupportedError", timeoutMs = 15_000L) {
        val manager = XrSessionManager(initialProvider = CompanionTestXrProvider(supportedModes = emptySet()))
        val plugin = XrWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-xr-unsup",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createXrTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_XR to true),
            jsErrors = jsErrors,
            onHostPluginRequest = { reqPluginId, command, payload ->
                WebViewFeaturePluginRegistry.find(reqPluginId)
                    ?.handleHostPluginRequest(command, payload, hostCtx)
            }
        )
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__xrCtorsOk = [
                    navigator.xr instanceof XRSystem,
                    navigator.xr instanceof EventTarget,
                    typeof XRSession === 'function',
                    typeof XRRenderState === 'function',
                    typeof XRReferenceSpace === 'function',
                    typeof XRBoundedReferenceSpace === 'function',
                    typeof XRFrame === 'function',
                    typeof XRSpace === 'function',
                    typeof XRPose === 'function',
                    typeof XRViewerPose === 'function',
                    typeof XRView === 'function',
                    typeof XRRigidTransform === 'function',
                    typeof XRViewport === 'function',
                    typeof XRWebGLLayer === 'function',
                    typeof XRInputSource === 'function',
                    typeof XRInputSourceArray === 'function',
                    typeof XRSessionEvent === 'function',
                    typeof XRInputSourceEvent === 'function',
                    typeof XRReferenceSpaceEvent === 'function',
                    typeof DOMPointReadOnly === 'function'
                  ].every(Boolean);

                  var tf = new XRRigidTransform({ x: 1, y: 2, z: 3 }, { x: 0, y: 0, z: 0, w: 1 });
                  window.__tfOk = (tf.position instanceof DOMPointReadOnly) + '|' + tf.position.x + '|' + tf.inverse.position.x + '|' + tf.matrix.length;

                  window.__xrUnsupRes = '';
                  navigator.xr.isSessionSupported('immersive-vr').then(function(supported) {
                    navigator.xr.requestSession('immersive-vr').then(
                      function() { window.__xrUnsupRes = 'unexpected-resolve'; },
                      function(err) { window.__xrUnsupRes = supported + '|' + err.name; }
                    );
                  });
                </script></body></html>
                """.trimIndent(),
                "https://xr-unsup.test/"
            )
            runtime.stepPeriodicTick(16f)

            expect(runtime.evaluateJavaScript("String(window.__xrCtorsOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__tfOk").second).toEqual("true|1| -1|16".replace(" ", ""))
            expect(runtime.evaluateJavaScript("window.__xrUnsupRes").second).toEqual("false|NotSupportedError")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }

    it("completes XRSession + XRReferenceSpace + rAF + getViewerPose + XRWebGLLayer + end() across navigations", timeoutMs = 15_000L) {
        val provider = CompanionTestXrProvider()
        val manager = XrSessionManager(initialProvider = provider)
        val plugin = XrWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-xr-roundtrip",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createXrTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_XR to true),
            jsErrors = jsErrors,
            onHostPluginRequest = { reqPluginId, command, payload ->
                WebViewFeaturePluginRegistry.find(reqPluginId)
                    ?.handleHostPluginRequest(command, payload, hostCtx)
            }
        )
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__xrLog = '';
                  window.__xrEnded = false;
                  var fakeGl = { drawingBufferWidth: 1600, drawingBufferHeight: 900 };

                  navigator.xr.requestSession('immersive-vr', {
                    requiredFeatures: ['local-floor'],
                    optionalFeatures: ['bounded-floor']
                  }).then(function(session) {
                    var layer = new XRWebGLLayer(session, fakeGl);
                    session.updateRenderState({ depthNear: 0.05, depthFar: 250.0, baseLayer: layer });
                    session.onend = function(ev) {
                      window.__xrEnded = (ev instanceof XRSessionEvent) && ev.session === session;
                    };
                    Promise.all([
                      session.requestReferenceSpace('local'),
                      session.requestReferenceSpace('bounded-floor')
                    ]).then(function(spaces) {
                      var localSpace = spaces[0];
                      var boundedSpace = spaces[1];
                      session.requestAnimationFrame(function(t, frame) {
                        var pose = frame.getViewerPose(localSpace);
                        var leftView = pose.views[0];
                        var rightView = pose.views[1];
                        var vpLeft = layer.getViewport(leftView);
                        var vpRight = layer.getViewport(rightView);
                        var rayPose = frame.getPose(session.inputSources[0].targetRaySpace, localSpace);
                        window.__xrLog = [
                          session instanceof XRSession,
                          frame instanceof XRFrame,
                          pose instanceof XRViewerPose,
                          pose instanceof XRPose,
                          leftView instanceof XRView,
                          vpLeft instanceof XRViewport,
                          boundedSpace instanceof XRBoundedReferenceSpace,
                          boundedSpace.boundsGeometry.length,
                          pose.transform.position.y,
                          pose.views.length,
                          leftView.eye + ':' + rightView.eye,
                          vpLeft.x + ',' + vpLeft.width + ':' + vpRight.x + ',' + vpRight.width,
                          leftView.projectionMatrix.length,
                          session.inputSources.length,
                          session.inputSources[0].handedness,
                          rayPose !== null && rayPose.transform.position.x === -0.2
                        ].join('|');
                        session.end();
                      });
                    });
                  });
                </script></body></html>
                """.trimIndent(),
                "https://xr-page1.test/"
            )

            for (i in 0 until 6) {
                runtime.stepPeriodicTick(16f)
            }

            expect(runtime.evaluateJavaScript("window.__xrLog").second).toEqual(
                "true|true|true|true|true|true|true|4|1.6|2|left:right|0,800:800,800|16|1|left|true"
            )
            expect(runtime.evaluateJavaScript("String(window.__xrEnded)").second).toEqual("true")
            expect(provider.endedSessions.size).toEqual(1)

            // Second navigation: start a session without calling end() first, then navigate again
            // to verify onDocumentDisposed resets active XR sessions cleanly without breaking navigator.xr
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__xrNav2Active = false;
                  navigator.xr.requestSession('inline').then(function(s) {
                    window.__xrNav2Active = (s instanceof XRSession);
                    s.requestAnimationFrame(function() {});
                  });
                </script></body></html>
                """.trimIndent(),
                "https://xr-page2.test/"
            )
            runtime.stepPeriodicTick(16f)
            expect(runtime.evaluateJavaScript("String(window.__xrNav2Active)").second).toEqual("true")

            // Third navigation: previous active session must be ended cleanly, and new session works
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__xrNav3Ok = '';
                  navigator.xr.requestSession('immersive-vr').then(function(s3) {
                    s3.requestReferenceSpace('viewer').then(function(vs) {
                      s3.requestAnimationFrame(function(t, f) {
                        var p = f.getViewerPose(vs);
                        window.__xrNav3Ok = (p !== null && p.transform.position.y === 0) + '|' + p.views.length;
                        s3.end();
                      });
                    });
                  });
                </script></body></html>
                """.trimIndent(),
                "https://xr-page3.test/"
            )
            for (i in 0 until 6) {
                runtime.stepPeriodicTick(16f)
            }
            expect(runtime.evaluateJavaScript("window.__xrNav3Ok").second).toEqual("true|2")
            expect(provider.endedSessions.size).toEqual(3)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }
}
