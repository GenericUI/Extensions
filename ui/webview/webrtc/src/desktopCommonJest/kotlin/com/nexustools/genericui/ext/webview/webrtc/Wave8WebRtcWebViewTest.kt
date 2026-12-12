package com.nexustools.genericui.ext.webview.webrtc

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay

private fun createWave8WebRtcRuntime(
    capabilities: WebViewResolvedCapabilities = WebViewResolvedCapabilities.withOverrides(
        WebViewCapabilities.FEATURE_WEBRTC to true
    ),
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
val wave8WebRtcWebViewSuite: JestSuiteNode = jestSuite("Wave8WebRtcWebViewTest") {

    beforeEach {
        WebViewFeaturePluginRegistry.unregister(WebRtcWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(WebRtcWebViewFeaturePlugin.PLUGIN_ID)
    }

    it("covers RTCPeerConnection/SCTP/ICE transport getters, binaryType arraybuffer, error rejections, and document reset", timeoutMs = 25_000L) {
        val manager = com.nexustools.knode.webrtc.WebRtcPeerManager()
        val plugin = WebRtcWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-webrtc-w8-1",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        val createdPeerIds = ArrayList<String>()
        runtime = createWave8WebRtcRuntime(jsErrors = jsErrors) { reqPluginId, command, payload ->
            val res = WebViewFeaturePluginRegistry.find(reqPluginId)
                ?.handleHostPluginRequest(command, payload, hostCtx)
            if (command == WebRtcWebViewFeaturePlugin.CMD_CREATE_PEER) {
                res?.get("peerId")?.asString()?.let { createdPeerIds.add(it) }
            }
            res
        }
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__w8rtc = {};
                  function syncErr(fn) {
                    try { fn(); return ''; } catch (e) { return (e && e.name) ? e.name : String(e); }
                  }

                  window.__w8rtc.ctorCallErrs = [
                    syncErr(function() { RTCDataChannel(); }),
                    syncErr(function() { RTCSctpTransport(); }),
                    syncErr(function() { RTCIceTransport(); }),
                    syncErr(function() { RTCRtpSender(); }),
                    syncErr(function() { RTCRtpReceiver(); }),
                    syncErr(function() { RTCRtpTransceiver(); }),
                    syncErr(function() { RTCCertificate(); }),
                    syncErr(function() { RTCStatsReport(); })
                  ].join('|');

                  var pc = new RTCPeerConnection();
                  var pc2 = new RTCPeerConnection();
                  window.__w8rtc.illegalInv = syncErr(function() { pc.createOffer.call({}); });
                  window.__w8rtc.badSrd = syncErr(function() { pc.setRemoteDescription(null); });
                  window.__w8rtc.badAddTrack = syncErr(function() { pc.addTrack(); });
                  window.__w8rtc.badDcArg = syncErr(function() { pc.createDataChannel(); });

                  // Inspect description/sctp/iceTransport getters before negotiation
                  var ice = pc.sctp.transport;
                  window.__w8rtc.initGetters = [
                    pc.localDescription === null,
                    pc.currentLocalDescription === null,
                    pc.pendingLocalDescription === null,
                    pc.remoteDescription === null,
                    pc.currentRemoteDescription === null,
                    pc.pendingRemoteDescription === null,
                    pc.iceGatheringState,
                    pc.iceConnectionState,
                    pc.connectionState,
                    ice.component,
                    ice.role,
                    ice.state,
                    ice.gatheringState,
                    Array.isArray(ice.getLocalCandidates()),
                    Array.isArray(ice.getRemoteCandidates()),
                    ice.getSelectedCandidatePair() === null || typeof ice.getSelectedCandidatePair() === 'object',
                    ice.getLocalParameters() === null || typeof ice.getLocalParameters() === 'object',
                    ice.getRemoteParameters() === null || typeof ice.getRemoteParameters() === 'object',
                    pc.sctp.state,
                    pc.sctp.maxMessageSize > 0
                  ].join('|');

                  // DataChannel with arraybuffer binaryType & DataView / subarray payloads
                  var dc1 = pc.createDataChannel('ab-ch');
                  dc1.binaryType = 'arraybuffer';
                  window.__w8rtc.dcMeta = [
                    dc1.readyState,
                    dc1.bufferedAmount === 0,
                    dc1.binaryType,
                    dc1.id === null || typeof dc1.id === 'number'
                  ].join('|');

                  window.__w8rtc.iceErrSeen = false;
                  window.__w8rtc.dcErrSeen = false;
                  pc.onicecandidateerror = function(e) {
                    window.__w8rtc.iceErrSeen = (e.errorCode === 701 && e.errorText === 'stun timeout');
                  };
                  dc1.onerror = function(e) {
                    window.__w8rtc.dcErrSeen = !!(e && e.error);
                  };

                  pc.onicecandidate = function(e) { pc2.addIceCandidate(e.candidate); };
                  pc2.onicecandidate = function(e) { pc.addIceCandidate(e.candidate); };

                  window.__w8rtc.abMsg = '';
                  pc2.ondatachannel = function(ev) {
                    var dc2 = ev.channel;
                    dc2.binaryType = 'arraybuffer';
                    dc2.onmessage = function(m) {
                      var view = new Uint8Array(m.data);
                      window.__w8rtc.abMsg = (m.data instanceof ArrayBuffer) + ':' + Array.prototype.join.call(view, ',');
                    };
                  };
                  dc1.onopen = function() {
                    var raw = new Uint8Array([9, 1, 2, 3, 9]);
                    var sub = raw.subarray(1, 4);
                    dc1.send(sub);
                  };

                  // Legacy error callback path on createAnswer before remote offer
                  window.__w8rtc.legacyAnsErr = '';
                  pc2.createAnswer(
                    function() {},
                    function(err) { window.__w8rtc.legacyAnsErr = err && err.name ? err.name : 'err'; }
                  );

                  pc.createOffer().then(function(offer) {
                    return pc.setLocalDescription(offer).then(function() {
                      return pc2.setRemoteDescription(offer);
                    });
                  }).then(function() {
                    return pc2.createAnswer();
                  }).then(function(answer) {
                    return pc2.setLocalDescription(answer).then(function() {
                      return pc.setRemoteDescription(answer);
                    });
                  }).then(function() {
                    window.__w8rtc.hasDescs = (pc.localDescription !== null && pc.remoteDescription !== null);
                    window.__w8rtc.icePairAfter = (ice.getSelectedCandidatePair() !== null || ice.getLocalCandidates().length >= 0);
                    window.__w8rtc.done = true;
                  }).catch(function(e) {
                    window.__w8rtc.err = String(e && e.message ? e.message : e);
                  });
                </script></body></html>
                """.trimIndent(),
                "https://webrtc-wave8.test/1"
            )

            // Wait for handshake + datachannel delivery
            var ticks = 0
            while (ticks < 250) {
                runtime.stepPeriodicTick(10f)
                val done = runtime.evaluateJavaScript("String(window.__w8rtc.done)").second
                val ab = runtime.evaluateJavaScript("window.__w8rtc.abMsg").second
                if (done == "true" && !ab.isNullOrEmpty()) break
                delay(10)
                ticks++
            }

            expect(plugin.hasPendingAsyncWork(runtime)).toBe(true)

            // Inject synthetic icecandidateerror and datachannel error events via dispatchWorkerPluginEvent
            val peerIdRes = plugin.handleHostPluginRequest(
                WebRtcWebViewFeaturePlugin.CMD_CREATE_PEER,
                null,
                hostCtx
            )
            val extraPeerId = peerIdRes?.get("peerId")?.asString()
            expect(extraPeerId).toBeNotNull()

            val firstPeerId = createdPeerIds.first()
            runtime.dispatchWorkerPluginEvent(
                WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                WebRtcWebViewFeaturePlugin.EVT_PEER_EVENT,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "peerId" to BinaryValue.ofString(firstPeerId),
                        "event" to BinaryValue.ofString("icecandidateerror"),
                        "errorCode" to BinaryValue.ofInt(701),
                        "errorText" to BinaryValue.ofString("stun timeout"),
                        "address" to BinaryValue.ofString("127.0.0.1"),
                        "port" to BinaryValue.ofInt(3478)
                    )
                )
            )
            runtime.dispatchWorkerPluginEvent(
                WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                WebRtcWebViewFeaturePlugin.EVT_DC_STATE,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "peerId" to BinaryValue.ofString(firstPeerId),
                        "channelKey" to BinaryValue.ofString("dc-1"),
                        "event" to BinaryValue.ofString("error"),
                        "message" to BinaryValue.ofString("channel error simulated")
                    )
                )
            )
            repeat(6) { runtime.stepPeriodicTick(10f) }

            expect(runtime.evaluateJavaScript("window.__w8rtc.ctorCallErrs").second).toEqual(
                List(8) { "TypeError" }.joinToString("|")
            )
            expect(runtime.evaluateJavaScript("window.__w8rtc.illegalInv").second).toEqual("TypeError")
            expect(runtime.evaluateJavaScript("window.__w8rtc.badSrd").second).toEqual("TypeError")
            expect(runtime.evaluateJavaScript("window.__w8rtc.badAddTrack").second).toEqual("TypeError")
            expect(runtime.evaluateJavaScript("window.__w8rtc.badDcArg").second).toEqual("TypeError")
            expect(runtime.evaluateJavaScript("window.__w8rtc.abMsg").second).toEqual("true:1,2,3")
            expect(runtime.evaluateJavaScript("String(window.__w8rtc.hasDescs)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w8rtc.iceErrSeen)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w8rtc.dcErrSeen)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__w8rtc.legacyAnsErr").second?.isNotEmpty()).toBe(true)

            // Test closed RTCPeerConnection createDataChannel error + document navigation resetForNewDocument()
            val closedDcErr = runtime.evaluateJavaScript(
                "(function(){ pc.close(); try { pc.createDataChannel('x'); return ''; } catch(e){ return e.name; } })()"
            ).second
            expect(closedDcErr).toEqual("InvalidStateError")

            // Navigate to new document to trigger resetForNewDocument() closing remaining active peers
            runtime.loadHtml("<!DOCTYPE html><html><body>done</body></html>", "https://webrtc-wave8.test/2")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }

    it("covers WebRtcWebViewFeaturePlugin closed-peer exceptions, null local description, and session detach cleanup", timeoutMs = 15_000L) {
        val manager = com.nexustools.knode.webrtc.WebRtcPeerManager()
        val plugin = WebRtcWebViewFeaturePlugin(manager)
        val ctx = WebViewHostPluginContext(
            webViewId = "wv-webrtc-w8-plugin",
            config = WebViewConfig(),
            workerEventEmitter = { _, _, _ -> true }
        )
        plugin.onHostSessionAttached(ctx)
        try {
            val created = plugin.handleHostPluginRequest(WebRtcWebViewFeaturePlugin.CMD_CREATE_PEER, null, ctx)!!
            val peerId = created["peerId"]!!.asString()!!

            // setLocalDescription with null description
            val nullSld = plugin.handleHostPluginRequest(
                WebRtcWebViewFeaturePlugin.CMD_SET_LOCAL_DESCRIPTION,
                BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(peerId), "description" to BinaryValue.Null)),
                ctx
            )
            expect(nullSld?.get("ok")?.asBoolean(false)).toBe(true)

            // setRemoteDescription without 'type' field -> TypeError
            val noTypeSrd = plugin.handleHostPluginRequest(
                WebRtcWebViewFeaturePlugin.CMD_SET_REMOTE_DESCRIPTION,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "peerId" to BinaryValue.ofString(peerId),
                        "description" to BinaryValue.ofObject(linkedMapOf("sdp" to BinaryValue.ofString("v=0")))
                    )
                ),
                ctx
            )
            expect(noTypeSrd?.get("errorName")?.asString()).toEqual("TypeError")

            // Generate certificate with RSA algorithm
            val rsaCert = plugin.handleHostPluginRequest(
                WebRtcWebViewFeaturePlugin.CMD_GENERATE_CERTIFICATE,
                BinaryValue.ofObject(linkedMapOf("algorithm" to BinaryValue.ofString("RSASSA-PKCS1-v1_5"))),
                ctx
            )
            expect(rsaCert?.get("ok")?.asBoolean(false)).toBe(true)

            // Create a DataChannel, close it, then try sending on closed channel -> catch error
            val dcRes = plugin.handleHostPluginRequest(
                WebRtcWebViewFeaturePlugin.CMD_CREATE_DATA_CHANNEL,
                BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(peerId), "label" to BinaryValue.ofString("ch"))),
                ctx
            )!!
            val chKey = dcRes["channelKey"]!!.asString()!!
            expect(
                plugin.handleHostPluginRequest(
                    WebRtcWebViewFeaturePlugin.CMD_DATA_CHANNEL_CLOSE,
                    BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(peerId))),
                    ctx
                )?.asBoolean()
            ).toBe(false)
            expect(
                plugin.handleHostPluginRequest(
                    WebRtcWebViewFeaturePlugin.CMD_DATA_CHANNEL_CLOSE,
                    BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(peerId), "channelKey" to BinaryValue.ofString(chKey))),
                    ctx
                )?.asBoolean()
            ).toBe(true)
            val sendClosedCh = plugin.handleHostPluginRequest(
                WebRtcWebViewFeaturePlugin.CMD_DATA_CHANNEL_SEND,
                BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(peerId), "channelKey" to BinaryValue.ofString(chKey), "text" to BinaryValue.ofString("hi"))),
                ctx
            )
            expect(sendClosedCh?.get("ok")?.asBoolean(true)).toBe(false)

            // Close peer via manager directly while still in hostPeersById so plugin calls hit closed-peer catch blocks
            manager.closePeerConnection(peerId)
            val peerOnly = BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(peerId)))
            expect(plugin.handleHostPluginRequest(WebRtcWebViewFeaturePlugin.CMD_CREATE_OFFER, peerOnly, ctx)?.get("ok")?.asBoolean(true)).toBe(false)
            expect(plugin.handleHostPluginRequest(WebRtcWebViewFeaturePlugin.CMD_SET_LOCAL_DESCRIPTION, peerOnly, ctx)?.get("ok")?.asBoolean(true)).toBe(false)
            expect(
                plugin.handleHostPluginRequest(
                    WebRtcWebViewFeaturePlugin.CMD_SET_REMOTE_DESCRIPTION,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "peerId" to BinaryValue.ofString(peerId),
                            "description" to BinaryValue.ofObject(linkedMapOf("type" to BinaryValue.ofString("offer"), "sdp" to BinaryValue.ofString("v=0")))
                        )
                    ),
                    ctx
                )?.get("ok")?.asBoolean(true)
            ).toBe(false)
            expect(
                plugin.handleHostPluginRequest(
                    WebRtcWebViewFeaturePlugin.CMD_ADD_ICE_CANDIDATE,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "peerId" to BinaryValue.ofString(peerId),
                            "candidate" to BinaryValue.ofObject(linkedMapOf("candidate" to BinaryValue.ofString("not-a-valid-candidate")))
                        )
                    ),
                    ctx
                )?.get("ok")?.asBoolean(true)
            ).toBe(false)
            expect(
                plugin.handleHostPluginRequest(
                    WebRtcWebViewFeaturePlugin.CMD_CREATE_DATA_CHANNEL,
                    BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(peerId), "label" to BinaryValue.ofString("x"))),
                    ctx
                )?.get("ok")?.asBoolean(true)
            ).toBe(false)

            // Create another peer and leave it open so onHostSessionDetached closes it
            plugin.handleHostPluginRequest(WebRtcWebViewFeaturePlugin.CMD_CREATE_PEER, null, ctx)
        } finally {
            plugin.onHostSessionDetached(ctx)
        }
    }
}
