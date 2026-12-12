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

private class Wave6XrProvider : XrProvider {
    override val backendId: String = "wave6-xr"

    val endedSessions = ArrayList<String>()
    var seq: Int = 1
    var frameStep: Int = 0
    var throwOnSupported: Boolean = false
    var throwOnRequestGeneric: Boolean = false
    var throwOnStepFrame: Throwable? = null
    var nullViewerPose: Boolean = false
    var useMonoEye: Boolean = false

    override fun isRuntimeAvailable(): Boolean = true

    override fun probeRuntimeDetails(): XrRuntimeInfo = XrRuntimeInfo(
        available = true,
        backendId = backendId,
        runtimeName = "Wave6XR",
        reason = "Active"
    )

    override suspend fun isSessionSupported(mode: XrSessionMode): Boolean {
        if (throwOnSupported) throw IllegalStateException("Probe failed")
        return mode == XrSessionMode.IMMERSIVE_VR || mode == XrSessionMode.INLINE
    }

    override suspend fun requestSession(mode: XrSessionMode, options: XrSessionOptions): XrProviderSession {
        if (throwOnRequestGeneric) throw IllegalStateException("Unexpected request failure")
        return XrProviderSession(
            sessionId = "w6-xr-${seq++}",
            mode = mode,
            environmentBlendMode = XrEnvironmentBlendMode.OPAQUE,
            visibilityState = XrVisibilityState.VISIBLE,
            enabledFeatures = setOf("viewer", "local"),
            supportedReferenceSpaces = setOf(XrReferenceSpaceType.VIEWER, XrReferenceSpaceType.LOCAL),
            boundsGeometry = emptyList()
        )
    }

    override fun stepFrame(
        sessionId: String,
        predictedDisplayTimeMs: Double,
        renderState: XrRenderState
    ): XrFrameSnapshot {
        throwOnStepFrame?.let { throw it }
        frameStep++
        val proj = XrView.symmetricPerspectiveMatrix(PI * 0.5, 1.0, renderState.depthNear, renderState.depthFar)
        val viewerPose = if (nullViewerPose) {
            null
        } else {
            val views = if (useMonoEye) {
                listOf(XrView(XrEye.NONE, proj, XrRigidTransform.IDENTITY, recommendedViewportScale = null))
            } else {
                listOf(XrView(XrEye.LEFT, proj, XrRigidTransform.IDENTITY, recommendedViewportScale = 0.75))
            }
            XrViewerPose(XrRigidTransform.IDENTITY, views, emulatedPosition = true)
        }
        val sources = when (frameStep) {
            1 -> listOf(
                XrInputSource(
                    id = "ctrl-1",
                    handedness = XrHandedness.RIGHT,
                    targetRayMode = XrTargetRayMode.TRACKED_POINTER,
                    profiles = listOf("oculus-touch"),
                    targetRayPose = XrPose(XrRigidTransform(XrPoint(0.1, 1.2, -0.3, 1.0))),
                    gripPose = null,
                    selectPressed = false,
                    squeezePressed = false
                )
            )
            2 -> listOf(
                XrInputSource(
                    id = "ctrl-1",
                    handedness = XrHandedness.RIGHT,
                    targetRayMode = XrTargetRayMode.TRACKED_POINTER,
                    profiles = listOf("oculus-touch"),
                    targetRayPose = XrPose(XrRigidTransform(XrPoint(0.1, 1.2, -0.3, 1.0))),
                    gripPose = null,
                    selectPressed = true,
                    squeezePressed = true
                )
            )
            3 -> listOf(
                XrInputSource(
                    id = "ctrl-1",
                    handedness = XrHandedness.RIGHT,
                    targetRayMode = XrTargetRayMode.TRACKED_POINTER,
                    profiles = listOf("oculus-touch"),
                    targetRayPose = null,
                    gripPose = null,
                    selectPressed = false,
                    squeezePressed = false
                )
            )
            else -> emptyList()
        }
        return XrFrameSnapshot(
            predictedDisplayTimeMs = predictedDisplayTimeMs,
            viewerPose = viewerPose,
            inputSources = sources,
            visibilityState = XrVisibilityState.VISIBLE
        )
    }

    override fun updateRenderState(sessionId: String, renderState: XrRenderState) {
        if (renderState.depthNear <= 0.0) {
            throw XrUnsupportedException(
                backendName = backendId,
                message = "Invalid depthNear ${renderState.depthNear}",
                domErrorName = "RangeError"
            )
        }
    }

    override fun endSession(sessionId: String) {
        endedSessions.add(sessionId)
    }
}

private fun createWave6XrRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    onHostPluginRequest: (pluginId: String, command: String, payload: BinaryValue?) -> BinaryValue?
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_XR to true),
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
val wave6XrBridgeSuite: JestSuiteNode = jestSuite("Wave6XrBridgeTest") {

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

    it("covers plugin error branches, null viewerPose encoding, devicechange, and session cleanup on detach", timeoutMs = 15_000L) {
        val provider = Wave6XrProvider()
        val manager = XrSessionManager(initialProvider = provider)
        val plugin = XrWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        val emittedEvents = ArrayList<String>()
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-xr-host-1",
            config = WebViewConfig(),
            workerEventEmitter = { _, eventName, _ ->
                emittedEvents.add(eventName)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)
        try {
            expect(plugin.handleHostPluginRequest("xr.unknown", null, hostCtx)).toBeNull()

            // isSupported invalid mode & exception
            val badMode = plugin.handleHostPluginRequest(
                XrWebViewFeaturePlugin.CMD_IS_SUPPORTED,
                BinaryValue.ofObject(linkedMapOf("mode" to BinaryValue.ofString("bogus"))),
                hostCtx
            )!!
            expect(badMode["ok"]?.asBoolean(true)).toBe(false)
            expect(badMode["errorName"]?.asString()).toEqual("TypeError")

            provider.throwOnSupported = true
            val excSupported = plugin.handleHostPluginRequest(
                XrWebViewFeaturePlugin.CMD_IS_SUPPORTED,
                BinaryValue.ofObject(linkedMapOf("mode" to BinaryValue.ofString("inline"))),
                hostCtx
            )!!
            expect(excSupported["supported"]?.asBoolean(true)).toBe(false)
            provider.throwOnSupported = false

            // requestSession invalid mode & generic exception
            expect(
                plugin.handleHostPluginRequest(
                    XrWebViewFeaturePlugin.CMD_REQUEST_SESSION,
                    BinaryValue.ofObject(linkedMapOf("mode" to BinaryValue.ofString("invalid"))),
                    hostCtx
                )?.get("errorName")?.asString()
            ).toEqual("TypeError")

            provider.throwOnRequestGeneric = true
            expect(
                plugin.handleHostPluginRequest(
                    XrWebViewFeaturePlugin.CMD_REQUEST_SESSION,
                    BinaryValue.ofObject(linkedMapOf("mode" to BinaryValue.ofString("inline"))),
                    hostCtx
                )?.get("errorName")?.asString()
            ).toEqual("NotSupportedError")
            provider.throwOnRequestGeneric = false

            // Missing sessionId / unknown sessionId for stepFrame, updateRenderState, endSession
            expect(plugin.handleHostPluginRequest(XrWebViewFeaturePlugin.CMD_STEP_FRAME, null, hostCtx)?.get("ok")?.asBoolean(true)).toBe(false)
            expect(
                plugin.handleHostPluginRequest(
                    XrWebViewFeaturePlugin.CMD_STEP_FRAME,
                    BinaryValue.ofObject(linkedMapOf("sessionId" to BinaryValue.ofString("missing"))),
                    hostCtx
                )?.get("errorName")?.asString()
            ).toEqual("InvalidStateError")
            expect(plugin.handleHostPluginRequest(XrWebViewFeaturePlugin.CMD_UPDATE_RENDER_STATE, null, hostCtx)?.get("ok")?.asBoolean(true)).toBe(false)
            expect(
                plugin.handleHostPluginRequest(
                    XrWebViewFeaturePlugin.CMD_UPDATE_RENDER_STATE,
                    BinaryValue.ofObject(linkedMapOf("sessionId" to BinaryValue.ofString("missing"))),
                    hostCtx
                )?.get("errorName")?.asString()
            ).toEqual("InvalidStateError")
            expect(plugin.handleHostPluginRequest(XrWebViewFeaturePlugin.CMD_END_SESSION, null, hostCtx)?.get("ok")?.asBoolean(true)).toBe(false)

            // Request real session, step with null viewerPose, step with XrUnsupportedException, updateRenderState error, detach ends session
            val sessRes = plugin.handleHostPluginRequest(
                XrWebViewFeaturePlugin.CMD_REQUEST_SESSION,
                BinaryValue.ofObject(linkedMapOf("mode" to BinaryValue.ofString("inline"))),
                hostCtx
            )!!
            val sid = sessRes["sessionId"]?.asString()!!

            provider.nullViewerPose = true
            val nullPoseFrame = plugin.handleHostPluginRequest(
                XrWebViewFeaturePlugin.CMD_STEP_FRAME,
                BinaryValue.ofObject(linkedMapOf("sessionId" to BinaryValue.ofString(sid))),
                hostCtx
            )!!
            expect(nullPoseFrame["ok"]?.asBoolean(false)).toBe(true)
            expect(nullPoseFrame["viewerPose"]?.isNull).toBe(true)
            provider.nullViewerPose = false

            provider.throwOnStepFrame = XrUnsupportedException("wave6", "Frame failed", "InvalidStateError")
            expect(
                plugin.handleHostPluginRequest(
                    XrWebViewFeaturePlugin.CMD_STEP_FRAME,
                    BinaryValue.ofObject(linkedMapOf("sessionId" to BinaryValue.ofString(sid))),
                    hostCtx
                )?.get("ok")?.asBoolean(true)
            ).toBe(false)
            provider.throwOnStepFrame = null

            // Invalid depthNear > depthFar triggers XrUnsupportedException in updateRenderState
            expect(
                plugin.handleHostPluginRequest(
                    XrWebViewFeaturePlugin.CMD_UPDATE_RENDER_STATE,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "sessionId" to BinaryValue.ofString(sid),
                            "depthNear" to BinaryValue.ofDouble(-1.0)
                        )
                    ),
                    hostCtx
                )?.get("ok")?.asBoolean(true)
            ).toBe(false)

            plugin.emitDeviceChange()
            expect(XrWebViewFeaturePlugin.EVT_DEVICE_CHANGE in emittedEvents).toBe(true)

            plugin.onHostSessionDetached(hostCtx)
            expect(sid in provider.endedSessions).toBe(true)
            expect(XrWebViewFeaturePlugin.EVT_SESSION_ENDED in emittedEvents).toBe(true)
        } finally {
            plugin.onHostSessionDetached(hostCtx)
        }
    }

    it("exercises WebXR constructors, input source select/squeeze/change events, offset spaces, cancelAnimationFrame, and validation errors", timeoutMs = 15_000L) {
        val provider = Wave6XrProvider()
        val manager = XrSessionManager(initialProvider = provider)
        val plugin = XrWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-xr-js-1",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        var sawPendingDuringStepFrame = false
        runtime = createWave6XrRuntime(jsErrors = jsErrors) { reqPluginId, command, payload ->
            if (command == XrWebViewFeaturePlugin.CMD_STEP_FRAME && plugin.hasPendingAsyncWork(runtime)) {
                sawPendingDuringStepFrame = true
            }
            WebViewFeaturePluginRegistry.find(reqPluginId)
                ?.handleHostPluginRequest(command, payload, hostCtx)
        }
        try {
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(false)

            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__xr6 = { evts: [], inputLog: [] };
                  function syncErr(fn) {
                    try { fn(); return ''; } catch (e) { return (e && e.name) ? e.name : String(e); }
                  }

                  navigator.xr.ondevicechange = function() { window.__xr6.deviceChanged = true; };

                  var pt = new DOMPointReadOnly(1, 2, 3, 4);
                  var pt2 = DOMPointReadOnly.fromPoint({ x: 5, y: 6 });
                  var ptJson = pt.toJSON();
                  var idTf = new XRRigidTransform();
                  window.__xr6.ptsOk = (ptJson.x === 1 && ptJson.w === 4 && pt2.x === 5 && pt2.w === 1 && idTf.position.z === 0);

                  window.__xr6.ctorErrs = [
                    syncErr(function() { DOMPointReadOnly(); }),
                    syncErr(function() { XRRigidTransform(); }),
                    syncErr(function() { XRSession(); }),
                    syncErr(function() { new XRSession(); }),
                    syncErr(function() { XRWebGLLayer({}, {}); }),
                    syncErr(function() { new XRWebGLLayer({}, {}); }),
                    syncErr(function() { XRWebGLLayer.getNativeFramebufferScaleFactor({}); }),
                    syncErr(function() { XRSessionEvent('end', {}); }),
                    syncErr(function() { new XRSessionEvent('end'); }),
                    syncErr(function() { new XRSessionEvent('end', {}); }),
                    syncErr(function() { new XRInputSourceEvent('select', {}); }),
                    syncErr(function() { new XRReferenceSpaceEvent('reset', {}); }),
                    syncErr(function() { XRReferenceSpace.prototype.getOffsetReferenceSpace.call({}, idTf); }),
                    syncErr(function() { XRFrame.prototype.getViewerPose.call({}, {}); }),
                    syncErr(function() { XRFrame.prototype.getPose.call({}, {}, {}); }),
                    syncErr(function() { XRSession.prototype.updateRenderState.call({}, {}); }),
                    syncErr(function() { XRSession.prototype.requestAnimationFrame.call({}, function(){}); }),
                    syncErr(function() { XRSession.prototype.cancelAnimationFrame.call({}, 1); }),
                    syncErr(function() { XRSession.prototype.end.call({}); })
                  ].join('|');

                  Promise.all([
                    navigator.xr.isSessionSupported().catch(function(e) { return e.name; }),
                    navigator.xr.isSessionSupported('bad-mode').catch(function(e) { return e.name; }),
                    navigator.xr.requestSession().catch(function(e) { return e.name; }),
                    navigator.xr.requestSession('bad-mode').catch(function(e) { return e.name; })
                  ]).then(function(list) {
                    window.__xr6.sysErrs = list.join('|');
                  });

                  navigator.xr.requestSession('immersive-vr').then(function(session) {
                    window.__xr6.session = session;
                    var layerCanvas = new XRWebGLLayer(session, { canvas: { width: 800, height: 600 } }, {
                      antialias: false, ignoreDepthValues: true, framebufferScaleFactor: 0.5
                    });
                    window.__xr6.scaleFactor = XRWebGLLayer.getNativeFramebufferScaleFactor(session);
                    window.__xr6.layerDims = layerCanvas.framebufferWidth + 'x' + layerCanvas.framebufferHeight;
                    session.updateRenderState({ inlineVerticalFieldOfView: 1.2, baseLayer: layerCanvas });
                    session.updateRenderState({ baseLayer: null, inlineVerticalFieldOfView: null });
                    session.updateRenderState({ baseLayer: layerCanvas });

                    session.oninputsourceschange = function(e) {
                      window.__xr6.evts.push('change:' + e.added.length + ':' + e.removed.length);
                    };
                    session.onselectstart = function(e) { window.__xr6.evts.push('selectstart:' + (e instanceof XRInputSourceEvent)); };
                    session.onselect = function() { window.__xr6.evts.push('select'); };
                    session.onselectend = function() { window.__xr6.evts.push('selectend'); };
                    session.onsqueezestart = function() { window.__xr6.evts.push('squeezestart'); };
                    session.onsqueeze = function() { window.__xr6.evts.push('squeeze'); };
                    session.onsqueezeend = function() { window.__xr6.evts.push('squeezeend'); };

                    return Promise.all([
                      session.requestReferenceSpace('bad-space').catch(function(e) { return e.name; }),
                      session.requestReferenceSpace('bounded-floor').catch(function(e) { return e.name; }),
                      session.requestReferenceSpace('local')
                    ]);
                  }).then(function(res) {
                    window.__xr6.spaceErrs = res[0] + '|' + res[1];
                    var localSpace = res[2];
                    var offsetSpace = localSpace.getOffsetReferenceSpace(new XRRigidTransform({ x: 1, y: 0, z: 0 }));
                    window.__xr6.offsetErr = syncErr(function() { localSpace.getOffsetReferenceSpace({}); });

                    var s = window.__xr6.session;
                    var cancelId = s.requestAnimationFrame(function() { window.__xr6.cancelledRan = true; });
                    s.cancelAnimationFrame(cancelId);

                    // Frame 1: ctrl-1 added with selectPressed=true, squeezePressed=true
                    s.requestAnimationFrame(function(t, frame) {
                      window.__xr6.staleFrame = frame;
                      window.__xr6.staleSpace = localSpace;
                      var refPose = frame.getPose(offsetSpace, localSpace);
                      var vp = frame.getViewerPose(localSpace);
                      vp.views[0].requestViewportScale(0.5);
                      var ev1 = new XRInputSourceEvent('select', {
                        frame: frame, inputSource: s.inputSources[0], bubbles: true, cancelable: true, composed: true
                      });
                      ev1.preventDefault(); ev1.stopPropagation(); ev1.stopImmediatePropagation();
                      var ev2 = new XRReferenceSpaceEvent('reset', { referenceSpace: localSpace, transform: idTf });
                      window.__xr6.frame1Ok = (refPose !== null && refPose.transform.position.x === 1) &&
                        (ev1.defaultPrevented === true) && (ev2.referenceSpace === localSpace);
                      s.inputSources.forEach(function(src, idx) {
                        window.__xr6.inputLog.push(idx + ':' + src.handedness);
                      });

                      // Frame 2: ctrl-1 presses select and squeeze (selectstart, squeezestart)
                      s.requestAnimationFrame(function(t2, frame2) {
                        // Frame 3: select/squeeze released, rayPose becomes null
                        s.requestAnimationFrame(function(t3, frame3) {
                          var nullRayPose = frame3.getPose(s.inputSources[0].targetRaySpace, localSpace);
                          window.__xr6.nullRayPose = (nullRayPose === null);
                          // Frame 4: input source removed
                          s.requestAnimationFrame(function() {
                            window.__xr6.frame3Done = true;
                          });
                        });
                      });
                    });
                  }).catch(function(e) {
                    window.__xr6.unexpected = e.name + ':' + e.message;
                  });
                </script></body></html>
                """.trimIndent(),
                "https://xr-wave6.test/"
            )
            repeat(8) { runtime.stepPeriodicTick(16f) }

            plugin.emitDeviceChange()
            runtime.stepPeriodicTick(16f)
            expect(sawPendingDuringStepFrame).toBe(true)
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(false)

            expect(runtime.evaluateJavaScript("window.__xr6.unexpected || ''").second).toEqual("")
            expect(runtime.evaluateJavaScript("String(window.__xr6.deviceChanged)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__xr6.ptsOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__xr6.ctorErrs").second).toEqual(List(19) { "TypeError" }.joinToString("|"))
            expect(runtime.evaluateJavaScript("window.__xr6.sysErrs").second).toEqual("TypeError|TypeError|TypeError|TypeError")
            expect(runtime.evaluateJavaScript("window.__xr6.layerDims + '|' + window.__xr6.scaleFactor").second).toEqual("400x300|1")
            expect(runtime.evaluateJavaScript("window.__xr6.spaceErrs + '|' + window.__xr6.offsetErr").second).toEqual("TypeError|NotSupportedError|TypeError")
            expect(runtime.evaluateJavaScript("String(window.__xr6.cancelledRan || false)").second).toEqual("false")
            expect(runtime.evaluateJavaScript("String(window.__xr6.frame1Ok)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__xr6.inputLog.join(',')").second).toEqual("0:right")
            expect(runtime.evaluateJavaScript("String(window.__xr6.nullRayPose)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__xr6.frame3Done)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__xr6.evts.join(',')").second).toEqual(
                "change:1:0,selectstart:true,squeezestart,select,selectend,squeeze,squeezeend,change:0:1"
            )

            // Outside active rAF: staleFrame.getViewerPose/getPose throw InvalidStateError
            // Also end session from host and verify EVT_SESSION_ENDED fires session.onend and post-end errors
            runtime.evaluateJavaScript(
                """
                window.__xr6.endedEvt = false;
                window.__xr6.session.onend = function() { window.__xr6.endedEvt = true; };
                """.trimIndent()
            )
            val activeSid = manager.activeSessions().first().sessionId
            manager.endSession(activeSid)
            runtime.stepPeriodicTick(16f)

            val postEnd = runtime.evaluateJavaScript(
                """
                (function() {
                  function errName(fn) { try { fn(); return ''; } catch (e) { return e.name; } }
                  var s = window.__xr6.session;
                  var stale1 = errName(function() { window.__xr6.staleFrame.getViewerPose(window.__xr6.staleSpace); });
                  var stale2 = errName(function() { window.__xr6.staleFrame.getPose(window.__xr6.staleSpace, window.__xr6.staleSpace); });
                  var endedLayer = errName(function() { new XRWebGLLayer(s, { drawingBufferWidth: 100, drawingBufferHeight: 100 }); });
                  var endedRs = errName(function() { s.updateRenderState({}); });
                  var endedRaf = s.requestAnimationFrame(function(){});
                  return [window.__xr6.endedEvt, stale1, stale2, endedLayer, endedRs, endedRaf].join('|');
                })();
                """.trimIndent()
            ).second
            expect(postEnd).toEqual("true|InvalidStateError|InvalidStateError|InvalidStateError|InvalidStateError|0")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }
}
