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
import com.nexustools.knode.webrtc.WebRtcPeerManager
import kotlinx.coroutines.delay

private fun createDeepWebRtcRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    onHostPluginRequest: (pluginId: String, command: String, payload: BinaryValue?) -> BinaryValue?
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_WEBRTC to true),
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
val wave2WebRtcWebViewDeepSuite: JestSuiteNode = jestSuite("Wave2WebRtcWebViewDeepTest") {

    beforeEach {
        WebRtcPeerManager.shared.closeAll()
        WebViewFeaturePluginRegistry.unregister(WebRtcWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(WebRtcWebViewFeaturePlugin.PLUGIN_ID)
        WebRtcPeerManager.shared.closeAll()
    }

    it("covers value constructors, illegal constructors, configuration, iceTransport, and SDP/candidate validation", timeoutMs = 20_000L) {
        val manager = WebRtcPeerManager()
        val plugin = WebRtcWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-webrtc-deep-1",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createDeepWebRtcRuntime(jsErrors = jsErrors) { reqPluginId, command, payload ->
            WebViewFeaturePluginRegistry.find(reqPluginId)
                ?.handleHostPluginRequest(command, payload, hostCtx)
        }
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://webrtc-deep.test/1")
            val check = runtime.evaluateJavaScript(
                """
                (function() {
                  function throwsTypeError(fn) {
                    try { fn(); return false; } catch (e) { return e instanceof TypeError || e.name === 'TypeError'; }
                  }

                  var sdp = new RTCSessionDescription({ type: 'offer', sdp: 'v=0\r\n' });
                  var sdpJson = sdp.toJSON();
                  var cand = new RTCIceCandidate({
                    candidate: 'candidate:1 1 udp 2122260223 192.168.1.2 50000 typ host',
                    sdpMid: '0',
                    sdpMLineIndex: 0
                  });
                  var candEmpty = new RTCIceCandidate({});
                  var candJson = cand.toJSON();

                  var iceEvt = new RTCPeerConnectionIceEvent('icecandidate', {
                    candidate: cand,
                    url: 'stun:stun.test',
                    bubbles: true,
                    cancelable: true
                  });
                  iceEvt.preventDefault();
                  iceEvt.stopPropagation();
                  iceEvt.stopImmediatePropagation();

                  var pc = new RTCPeerConnection({
                    iceServers: [
                      { urls: ['stun:s1.test', 'turn:t1.test'], username: 'u', credential: 'p' },
                      { url: 'stun:s2.test' }
                    ],
                    iceTransportPolicy: 'relay',
                    bundlePolicy: 'max-bundle',
                    rtcpMuxPolicy: 'require',
                    iceCandidatePoolSize: 2
                  });
                  var cfg1 = pc.getConfiguration();
                  pc.setConfiguration({ iceTransportPolicy: 'all', iceCandidatePoolSize: 1 });
                  var cfg2 = pc.getConfiguration();

                  var dcInit = pc.createDataChannel('cfg-dc', {
                    ordered: false,
                    maxPacketLifeTime: 500,
                    protocol: 'proto-x',
                    negotiated: true,
                    id: 7
                  });
                  var dcEvt = new RTCDataChannelEvent('datachannel', { channel: dcInit });

                  var illegalOk = [
                    throwsTypeError(function() { RTCPeerConnection(); }),
                    throwsTypeError(function() { RTCSessionDescription({ type: 'offer' }); }),
                    throwsTypeError(function() { new RTCSessionDescription({}); }),
                    throwsTypeError(function() { RTCIceCandidate({}); }),
                    throwsTypeError(function() { new RTCIceCandidate({ candidate: 'candidate:1 1 udp 1 127.0.0.1 9 typ host' }); }),
                    throwsTypeError(function() { RTCPeerConnectionIceEvent('icecandidate'); }),
                    throwsTypeError(function() { new RTCPeerConnectionIceEvent(); }),
                    throwsTypeError(function() { RTCDataChannelEvent('datachannel', { channel: dcInit }); }),
                    throwsTypeError(function() { new RTCDataChannelEvent('datachannel'); }),
                    throwsTypeError(function() { new RTCDataChannel(); }),
                    throwsTypeError(function() { new RTCSctpTransport(); }),
                    throwsTypeError(function() { new RTCIceTransport(); }),
                    throwsTypeError(function() { new RTCRtpSender(); }),
                    throwsTypeError(function() { new RTCRtpReceiver(); }),
                    throwsTypeError(function() { new RTCRtpTransceiver(); }),
                    throwsTypeError(function() { new RTCCertificate(); }),
                    throwsTypeError(function() { new RTCStatsReport(); })
                  ].every(Boolean);

                  var capsOk = [
                    RTCRtpSender.getCapabilities('video').codecs[0].mimeType === 'video/VP8',
                    RTCRtpSender.getCapabilities('data') === null,
                    RTCRtpReceiver.getCapabilities('audio').codecs[0].mimeType === 'audio/opus',
                    RTCRtpReceiver.getCapabilities('unknown') === null
                  ].every(Boolean);

                  return [
                    illegalOk,
                    capsOk,
                    sdpJson.type === 'offer' && sdpJson.sdp === 'v=0\r\n',
                    cand.component === 'rtp' && cand.protocol === 'udp' && cand.type === 'host' && candJson.sdpMid === '0',
                    candEmpty.candidate === '',
                    iceEvt.defaultPrevented && iceEvt.url === 'stun:stun.test',
                    dcEvt.channel === dcInit,
                    cfg1.iceServers.length === 2 && cfg1.iceTransportPolicy === 'relay' && cfg2.iceTransportPolicy === 'all',
                    dcInit.ordered === false && dcInit.maxPacketLifeTime === 500 && dcInit.protocol === 'proto-x' && dcInit.negotiated === true && dcInit.id === 7
                  ].join('|');
                })();
                """.trimIndent()
            ).second
            expect(check).toEqual("true|true|true|true|true|true|true|true|true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }

    it("covers tracks, transceivers, ontrack, Blob binaryType, DataChannel close, legacy callbacks, and stats iteration", timeoutMs = 25_000L) {
        val manager = WebRtcPeerManager()
        val plugin = WebRtcWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-webrtc-deep-2",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createDeepWebRtcRuntime(jsErrors = jsErrors) { reqPluginId, command, payload ->
            WebViewFeaturePluginRegistry.find(reqPluginId)
                ?.handleHostPluginRequest(command, payload, hostCtx)
        }
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__deepDone = false;
                  window.__deepErr = '';
                  var pc1 = new RTCPeerConnection();
                  var pc2 = new RTCPeerConnection();

                  var fakeStream = { id: 'media-stream-1' };
                  var audioSender = pc1.addTrack({ id: 'aud-1', kind: 'audio', label: 'Mic' }, fakeStream);
                  var videoTr = pc1.addTransceiver('video', { direction: 'sendonly' });
                  var trackTr = pc1.addTransceiver({ id: 'vid-2', kind: 'video', label: 'Cam' }, { direction: 'sendrecv' });

                  window.__rtpInitOk = [
                    audioSender instanceof RTCRtpSender,
                    videoTr instanceof RTCRtpTransceiver,
                    trackTr instanceof RTCRtpTransceiver,
                    pc1.getSenders().length >= 2,
                    pc1.getReceivers().length >= 2,
                    pc1.getTransceivers().length >= 2,
                    typeof audioSender.getParameters() === 'object'
                  ].join('|');

                  var dc1 = pc1.createDataChannel('blob-ch', { maxRetransmits: 2 });
                  dc1.bufferedAmountLowThreshold = 64;
                  dc1.binaryType = 'invalid-ignored';
                  var preOpenSendErr = false;
                  try { dc1.send('too-early'); } catch (e) { preOpenSendErr = (e.name === 'InvalidStateError'); }
                  window.__dcPropOk = [
                    dc1.bufferedAmountLowThreshold === 64,
                    dc1.binaryType === 'blob',
                    dc1.maxRetransmits === 2,
                    preOpenSendErr
                  ].join('|');

                  window.__trackEvents = 0;
                  pc2.ontrack = function(ev) {
                    if (ev.track && ev.receiver instanceof RTCRtpReceiver && ev.transceiver instanceof RTCRtpTransceiver) {
                      window.__trackEvents++;
                    }
                  };

                  pc1.onicecandidate = function(e) { pc2.addIceCandidate(e.candidate); };
                  pc2.onicecandidate = function(e) { pc1.addIceCandidate(e.candidate); };

                  window.__blobReceived = '';
                  window.__dcClosed = false;
                  dc1.onclose = function() { window.__dcClosed = true; };
                  dc1.onopen = function() {
                    var view = new Int8Array([11, 22, 33, 44]);
                    dc1.send(view);
                  };

                  pc2.ondatachannel = function(ev) {
                    var dc2 = ev.channel;
                    // Leave dc2.binaryType as default 'blob'
                    dc2.onmessage = function(m) {
                      var isBlob = (m.data instanceof Blob);
                      m.data.arrayBuffer().then(function(buf) {
                        var u8 = new Uint8Array(buf);
                        window.__blobReceived = isBlob + ':' + Array.prototype.join.call(u8, ',');
                        dc1.close();
                      }).then(function() {
                        return Promise.all([
                          audioSender.replaceTrack({ id: 'aud-2', kind: 'audio' }),
                          audioSender.setParameters({}),
                          audioSender.getStats(),
                          pc1.getStats(),
                          RTCPeerConnection.generateCertificate('ECDSA')
                        ]);
                      }).then(function(results) {
                        var report = results[3];
                        var keys = Array.from(report.keys());
                        var values = Array.from(report.values());
                        var entries = Array.from(report.entries());
                        var iterPairs = Array.from(report);
                        var eachCount = 0;
                        report.forEach(function(val, key) {
                          if (report.has(key) && report.get(key) === val) eachCount++;
                        });
                        window.__statsOk = [
                          report instanceof RTCStatsReport,
                          report.size === keys.length && values.length === report.size && entries.length === report.size,
                          iterPairs.length === report.size,
                          eachCount === report.size,
                          results[4].getFingerprints().length > 0
                        ].join('|');

                        pc1.removeTrack(audioSender);
                        pc1.restartIce();
                        pc1.close();
                        pc1.close();
                        window.__afterCloseOk = [
                          pc1.signalingState,
                          pc1.sctp === null
                        ].join('|');
                        window.__deepDone = true;
                      }).catch(function(err) {
                        window.__deepErr = String(err && err.message ? err.message : err);
                      });
                    };
                  };

                  // Exercise legacy callback overload on createOffer / setLocalDescription / setRemoteDescription / createAnswer
                  pc1.createOffer(function(offer) {
                    pc1.setLocalDescription(offer, function() {
                      pc2.setRemoteDescription(offer, function() {
                        pc2.createAnswer(function(answer) {
                          pc2.setLocalDescription(answer, function() {
                            pc1.setRemoteDescription(answer, function() {}, function(e) { window.__deepErr = String(e); });
                          }, function(e) { window.__deepErr = String(e); });
                        }, function(e) { window.__deepErr = String(e); });
                      }, function(e) { window.__deepErr = String(e); });
                    }, function(e) { window.__deepErr = String(e); });
                  }, function(e) { window.__deepErr = String(e); }, { iceRestart: true });
                </script></body></html>
                """.trimIndent(),
                "https://webrtc-deep.test/2"
            )

            var ticks = 0
            while (ticks < 400) {
                runtime.stepPeriodicTick(10f)
                val err = runtime.evaluateJavaScript("window.__deepErr").second
                if (!err.isNullOrEmpty()) {
                    throw AssertionError("WebRTC deep JS error: $err")
                }
                if (runtime.evaluateJavaScript("String(window.__deepDone)").second == "true") {
                    break
                }
                delay(10)
                ticks++
            }

            expect(runtime.evaluateJavaScript("String(window.__deepDone)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__rtpInitOk").second).toEqual(List(7) { "true" }.joinToString("|"))
            expect(runtime.evaluateJavaScript("window.__dcPropOk").second).toEqual("true|true|true|true")
            expect(runtime.evaluateJavaScript("window.__blobReceived").second).toEqual("true:11,22,33,44")
            expect(runtime.evaluateJavaScript("String(window.__dcClosed)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__statsOk").second).toEqual("true|true|true|true|true")
            expect(runtime.evaluateJavaScript("window.__afterCloseOk").second).toEqual("closed|true")
            expect((runtime.evaluateJavaScript("String(window.__trackEvents)").second?.toIntOrNull() ?: 0) >= 1).toBe(true)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }

    it("covers WebRtcWebViewFeaturePlugin negative host command guards and error responses", timeoutMs = 15_000L) {
        val manager = WebRtcPeerManager()
        val plugin = WebRtcWebViewFeaturePlugin(manager)
        val ctx = WebViewHostPluginContext(
            webViewId = "wv-webrtc-neg",
            config = WebViewConfig(),
            workerEventEmitter = { _, _, _ -> true }
        )
        plugin.onHostSessionAttached(ctx)
        try {
            expect(plugin.handleHostPluginRequest("webrtc.unknown", null, ctx)).toBeNull()
            expect(plugin.handleHostPluginRequest(WebRtcWebViewFeaturePlugin.CMD_CLOSE_PEER, null, ctx)?.asBoolean()).toBe(false)
            expect(plugin.handleHostPluginRequest(WebRtcWebViewFeaturePlugin.CMD_RESTART_ICE, null, ctx)?.asBoolean()).toBe(false)
            expect(plugin.handleHostPluginRequest(WebRtcWebViewFeaturePlugin.CMD_DATA_CHANNEL_CLOSE, null, ctx)?.asBoolean()).toBe(false)

            val missingPeerPayload = BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString("missing")))
            for (cmd in listOf(
                WebRtcWebViewFeaturePlugin.CMD_CREATE_OFFER,
                WebRtcWebViewFeaturePlugin.CMD_CREATE_ANSWER,
                WebRtcWebViewFeaturePlugin.CMD_SET_LOCAL_DESCRIPTION,
                WebRtcWebViewFeaturePlugin.CMD_SET_REMOTE_DESCRIPTION,
                WebRtcWebViewFeaturePlugin.CMD_ADD_ICE_CANDIDATE,
                WebRtcWebViewFeaturePlugin.CMD_CREATE_DATA_CHANNEL,
                WebRtcWebViewFeaturePlugin.CMD_DATA_CHANNEL_SEND,
                WebRtcWebViewFeaturePlugin.CMD_ADD_TRACK,
                WebRtcWebViewFeaturePlugin.CMD_REMOVE_TRACK,
                WebRtcWebViewFeaturePlugin.CMD_ADD_TRANSCEIVER,
                WebRtcWebViewFeaturePlugin.CMD_GET_STATS
            )) {
                val res = plugin.handleHostPluginRequest(cmd, missingPeerPayload, ctx)
                expect(res?.get("ok")?.asBoolean(true)).toBe(false)
            }

            // Create real peer and verify missing description / unknown channel / invalid createAnswer guards
            val created = plugin.handleHostPluginRequest(WebRtcWebViewFeaturePlugin.CMD_CREATE_PEER, null, ctx)!!
            val peerId = created["peerId"]!!.asString()!!

            val ansErr = plugin.handleHostPluginRequest(
                WebRtcWebViewFeaturePlugin.CMD_CREATE_ANSWER,
                BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(peerId))),
                ctx
            )
            expect(ansErr?.get("ok")?.asBoolean(true)).toBe(false)

            val remoteMissing = plugin.handleHostPluginRequest(
                WebRtcWebViewFeaturePlugin.CMD_SET_REMOTE_DESCRIPTION,
                BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(peerId))),
                ctx
            )
            expect(remoteMissing?.get("errorName")?.asString()).toEqual("TypeError")

            val sendMissingCh = plugin.handleHostPluginRequest(
                WebRtcWebViewFeaturePlugin.CMD_DATA_CHANNEL_SEND,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "peerId" to BinaryValue.ofString(peerId),
                        "channelKey" to BinaryValue.ofString("no-such-dc")
                    )
                ),
                ctx
            )
            expect(sendMissingCh?.get("ok")?.asBoolean(true)).toBe(false)

            val removeMissingSender = plugin.handleHostPluginRequest(
                WebRtcWebViewFeaturePlugin.CMD_REMOVE_TRACK,
                BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(peerId))),
                ctx
            )
            expect(removeMissingSender?.get("errorName")?.asString()).toEqual("InvalidAccessError")

            expect(
                plugin.handleHostPluginRequest(
                    WebRtcWebViewFeaturePlugin.CMD_CLOSE_PEER,
                    BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(peerId))),
                    ctx
                )?.asBoolean()
            ).toBe(true)
        } finally {
            plugin.onHostSessionDetached(ctx)
        }
    }
}
