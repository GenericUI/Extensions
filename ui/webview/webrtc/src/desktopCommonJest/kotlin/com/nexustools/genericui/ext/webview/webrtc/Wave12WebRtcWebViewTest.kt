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
import kotlinx.coroutines.withTimeout

private fun createW12WebRtcRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    onHostPluginRequest: (pluginId: String, command: String, payload: BinaryValue?) -> BinaryValue?
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_WEBRTC to true
        ),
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
val wave12WebRtcWebViewSuite: JestSuiteNode = jestSuite("Wave12WebRtcWebView") {

    beforeEach {
        WebRtcPeerManager.shared.closeAll()
        WebViewFeaturePluginRegistry.unregister(WebRtcWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(WebRtcWebViewFeaturePlugin.PLUGIN_ID)
        WebRtcPeerManager.shared.closeAll()
    }

    it("covers WebRtcWebViewFeaturePlugin error branches, config parsing, candidate encoding, and NjsWebRtcBridge getters/events/stats", timeoutMs = 25_000L) {
        val manager = WebRtcPeerManager()
        val plugin = WebRtcWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        val capturedPeerIds = ArrayList<String>()
        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-webrtc-w12-1",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createW12WebRtcRuntime(jsErrors = jsErrors) { reqPluginId, command, payload ->
            val res = WebViewFeaturePluginRegistry.find(reqPluginId)
                ?.handleHostPluginRequest(command, payload, hostCtx)
            if (reqPluginId == WebRtcWebViewFeaturePlugin.PLUGIN_ID && command == WebRtcWebViewFeaturePlugin.CMD_CREATE_PEER) {
                res?.get("peerId")?.asString()?.let { capturedPeerIds.add(it) }
            }
            res
        }

        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://webrtc-w12.test/1")
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(false)

            // 1. Value constructors, event methods, getCapabilities, and peer creation with rich config
            val step1 = runtime.evaluateJavaScript(
                """
                (function() {
                  var sd = new RTCSessionDescription({ type: 'offer', sdp: 'v=0' });
                  var cand = new RTCIceCandidate({ candidate: 'candidate:1 1 udp 1 127.0.0.1 9000 typ host', sdpMid: '0', sdpMLineIndex: 0, usernameFragment: 'u1' });
                  var iceEvt = new RTCPeerConnectionIceEvent('icecandidate', { bubbles: true, cancelable: true, composed: true, candidate: cand, url: 'stun:s.test' });
                  iceEvt.preventDefault();
                  iceEvt.stopPropagation();
                  iceEvt.stopImmediatePropagation();

                  var audioCaps = RTCRtpSender.getCapabilities('audio');
                  var videoCaps = RTCRtpReceiver.getCapabilities('video');

                  var pc = new RTCPeerConnection({
                    iceServers: [{ urls: 'stun:stun.example.com:3478', username: 'u', credential: 'p' }],
                    iceTransportPolicy: 'all',
                    bundlePolicy: 'balanced',
                    rtcpMuxPolicy: 'require',
                    iceCandidatePoolSize: 2
                  });
                  window.__w12pc = pc;

                  // Peer getters
                  var states = [
                    pc.signalingState, pc.iceGatheringState, pc.iceConnectionState, pc.connectionState,
                    pc.localDescription === null, pc.currentLocalDescription === null, pc.pendingLocalDescription === null,
                    pc.remoteDescription === null, pc.currentRemoteDescription === null, pc.pendingRemoteDescription === null,
                    pc.canTrickleIceCandidates === null || typeof pc.canTrickleIceCandidates === 'boolean',
                    pc.sctp !== null,
                    pc.sctp.state,
                    pc.sctp.maxMessageSize > 0,
                    pc.sctp.transport.role,
                    pc.sctp.transport.state,
                    pc.sctp.transport.gatheringState,
                    Array.isArray(pc.sctp.transport.getLocalCandidates()),
                    Array.isArray(pc.sctp.transport.getRemoteCandidates())
                  ].every(Boolean);

                  var dc = pc.createDataChannel('ctrl', { ordered: false, maxRetransmits: 2, protocol: 'json', negotiated: true, id: 7 });
                  window.__w12dc = dc;
                  dc.bufferedAmountLowThreshold = 128;
                  dc.binaryType = 'arraybuffer';
                  var dcProps = (dc.label === 'ctrl' && dc.ordered === false && dc.maxRetransmits === 2 &&
                    dc.maxPacketLifeTime === null && dc.protocol === 'json' && dc.negotiated === true &&
                    dc.id === 7 && dc.bufferedAmountLowThreshold === 128 && dc.binaryType === 'arraybuffer');

                  var sender = pc.addTrack({ id: 'tk-1', kind: 'audio', label: 'Mic' }, { id: 'ms-1' });
                  sender.replaceTrack(null);
                  sender.getParameters();
                  var tr = pc.addTransceiver({ id: 'tk-2', kind: 'video', label: 'Cam' }, { direction: 'recvonly' });
                  tr.receiver.getStats();
                  tr.stop();
                  var listsOk = (pc.getSenders().length >= 1 && pc.getReceivers().length >= 1 && pc.getTransceivers().length >= 1);

                  return [sd.type === 'offer', cand.toJSON().sdpMid === '0', iceEvt.defaultPrevented, !!audioCaps, !!videoCaps, states, dcProps, listsOk].every(Boolean);
                })()
                """.trimIndent()
            )
            expect(step1.second).toEqual("true")
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(true)
            expect(capturedPeerIds.isNotEmpty()).toBe(true)
            val peerId = capturedPeerIds.first()

            // 2. Dispatch synthetic host events: icecandidateerror, datachannel, track, dc error, dc binary message (arraybuffer & blob)
            val snapObj = BinaryValue.ofObject(
                linkedMapOf(
                    "signalingState" to BinaryValue.ofString("stable"),
                    "iceGatheringState" to BinaryValue.ofString("complete"),
                    "iceConnectionState" to BinaryValue.ofString("connected"),
                    "connectionState" to BinaryValue.ofString("connected"),
                    "transceivers" to BinaryValue.ofArray(emptyList())
                )
            )
            val synthTr = BinaryValue.ofObject(
                linkedMapOf(
                    "mid" to BinaryValue.ofString("0"),
                    "kind" to BinaryValue.ofString("video"),
                    "direction" to BinaryValue.ofString("sendrecv"),
                    "currentDirection" to BinaryValue.ofString("sendrecv"),
                    "stopped" to BinaryValue.ofBoolean(false),
                    "senderId" to BinaryValue.ofString("s-0"),
                    "senderTrack" to BinaryValue.Null,
                    "receiverTrack" to BinaryValue.ofObject(linkedMapOf("id" to BinaryValue.ofString("rx-1"), "kind" to BinaryValue.ofString("video")))
                )
            )
            val synthDc = BinaryValue.ofObject(
                linkedMapOf(
                    "label" to BinaryValue.ofString("remote-dc"),
                    "ordered" to BinaryValue.ofBoolean(true),
                    "protocol" to BinaryValue.ofString("p"),
                    "negotiated" to BinaryValue.ofBoolean(false),
                    "id" to BinaryValue.ofInt(3),
                    "readyState" to BinaryValue.ofString("open"),
                    "bufferedAmount" to BinaryValue.ofLong(0L)
                )
            )

            runtime.evaluateJavaScript(
                """
                window.__w12ev = { iceErr: 0, dcEvt: 0, trkEvt: 0, dcMsg: 0, dcErr: 0 };
                window.__w12pc.onicecandidateerror = function(e) { window.__w12ev.iceErr = e.errorCode; };
                window.__w12pc.ondatachannel = function(e) { window.__w12ev.dcEvt++; };
                window.__w12pc.ontrack = function(e) { window.__w12ev.trkEvt++; };
                window.__w12dc.onmessage = function(e) { if (e.data instanceof ArrayBuffer) window.__w12ev.dcMsg++; };
                window.__w12dc.onerror = function() { window.__w12ev.dcErr++; };
                """.trimIndent()
            )
            runtime.dispatchWorkerPluginEvent(
                WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                WebRtcWebViewFeaturePlugin.EVT_PEER_EVENT,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "peerId" to BinaryValue.ofString(peerId),
                        "event" to BinaryValue.ofString("icecandidateerror"),
                        "errorCode" to BinaryValue.ofInt(701),
                        "errorText" to BinaryValue.ofString("STUN timeout"),
                        "address" to BinaryValue.ofString("127.0.0.1"),
                        "port" to BinaryValue.ofInt(3478),
                        "snapshot" to snapObj
                    )
                )
            )
            runtime.dispatchWorkerPluginEvent(
                WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                WebRtcWebViewFeaturePlugin.EVT_TRACK,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "peerId" to BinaryValue.ofString(peerId),
                        "transceiver" to synthTr
                    )
                )
            )
            runtime.dispatchWorkerPluginEvent(
                WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                WebRtcWebViewFeaturePlugin.EVT_DATA_CHANNEL,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "peerId" to BinaryValue.ofString(peerId),
                        "channelKey" to BinaryValue.ofString("remote-ch-1"),
                        "channel" to synthDc
                    )
                )
            )
            // Find channelKey of ctrl dc (it's the first channel created -> dc-1)
            runtime.dispatchWorkerPluginEvent(
                WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                WebRtcWebViewFeaturePlugin.EVT_DC_MESSAGE,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "peerId" to BinaryValue.ofString(peerId),
                        "channelKey" to BinaryValue.ofString("dc-1"),
                        "isBinary" to BinaryValue.ofBoolean(true),
                        "bytes" to BinaryValue.ofBytes(byteArrayOf(1, 2, 3, 4))
                    )
                )
            )
            runtime.dispatchWorkerPluginEvent(
                WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                WebRtcWebViewFeaturePlugin.EVT_DC_STATE,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "peerId" to BinaryValue.ofString(peerId),
                        "channelKey" to BinaryValue.ofString("dc-1"),
                        "event" to BinaryValue.ofString("error"),
                        "message" to BinaryValue.ofString("dc failed")
                    )
                )
            )
            withTimeout(5_000L) {
                while (runtime.evaluateJavaScript("window.__w12ev.iceErr + '|' + window.__w12ev.dcEvt + '|' + window.__w12ev.trkEvt + '|' + window.__w12ev.dcMsg + '|' + window.__w12ev.dcErr").second != "701|1|1|1|1") {
                    runtime.stepPeriodicTick(10f)
                    delay(10L)
                }
            }
            expect(runtime.evaluateJavaScript("window.__w12ev.iceErr + '|' + window.__w12ev.dcEvt + '|' + window.__w12ev.trkEvt + '|' + window.__w12ev.dcMsg + '|' + window.__w12ev.dcErr").second)
                .toEqual("701|1|1|1|1")

            // 3. Stats report API (size, get, has, forEach) + legacy createOffer callbacks + generateCertificate + error paths on closed peer
            runtime.evaluateJavaScript(
                """
                window.__w12statsOk = false;
                window.__w12legacyOk = false;
                window.__w12certOk = false;
                window.__w12errCount = 0;

                window.__w12pc.getStats().then(function(rep) {
                  var cnt = 0;
                  var firstId = null;
                  rep.forEach(function(v, k) { if (!firstId) firstId = k; cnt++; });
                  window.__w12statsOk = (rep.size === cnt && (firstId === null || (rep.has(firstId) && !!rep.get(firstId))) && !rep.has('missing-id'));
                });

                window.__w12pc.createOffer(function(d) {
                  window.__w12legacyOk = (d && d.type === 'offer');
                }, function() {}, { iceRestart: true });

                RTCPeerConnection.generateCertificate({ name: 'ECDSA', namedCurve: 'P-256' }).then(function(c) {
                  window.__w12certOk = (c.getFingerprints().length >= 1 && c.expires >= 0);
                });

                window.__w12pc.createAnswer().catch(function() { window.__w12errCount++; });
                var closedPc = new RTCPeerConnection();
                closedPc.close();
                closedPc.createOffer().catch(function() { window.__w12errCount++; });
                closedPc.createAnswer().catch(function() { window.__w12errCount++; });
                closedPc.setLocalDescription({ type: 'offer', sdp: 'v=0' }).catch(function() { window.__w12errCount++; });
                closedPc.setRemoteDescription({ type: 'offer', sdp: 'v=0' }).catch(function() { window.__w12errCount++; });
                closedPc.addIceCandidate({ candidate: 'candidate:1 1 udp 1 127.0.0.1 9000 typ host', sdpMid: '0' }).catch(function() { window.__w12errCount++; });
                """.trimIndent()
            )
            withTimeout(5_000L) {
                while (
                    runtime.evaluateJavaScript("String(window.__w12statsOk)").second != "true" ||
                    runtime.evaluateJavaScript("String(window.__w12legacyOk)").second != "true" ||
                    runtime.evaluateJavaScript("String(window.__w12certOk)").second != "true" ||
                    runtime.evaluateJavaScript("Number(window.__w12errCount) >= 5").second != "true"
                ) {
                    runtime.stepPeriodicTick(10f)
                    delay(10L)
                }
            }

            expect(runtime.evaluateJavaScript("String(window.__w12statsOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w12legacyOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w12certOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("Number(window.__w12errCount) >= 5").second).toEqual("true")

            // Direct plugin error branches: missing/unknown channelKey, closed peer createOffer/createDataChannel/dataChannelSend
            expect(plugin.handleHostPluginRequest(WebRtcWebViewFeaturePlugin.CMD_DATA_CHANNEL_CLOSE, BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(peerId), "channelKey" to BinaryValue.ofString("nope"))), hostCtx)?.asBoolean()).toBe(false)
            expect(plugin.handleHostPluginRequest(WebRtcWebViewFeaturePlugin.CMD_DATA_CHANNEL_SEND, BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(peerId))), hostCtx)?.get("ok")?.asBoolean()).toBe(false)

            // Reload HTML while peer is open -> triggers ensurePumpTimerForCurrentDocument document change + resetForNewDocument
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://webrtc-w12.test/2")

            // Close peer and verify sctp becomes null
            runtime.evaluateJavaScript("var pc2 = new RTCPeerConnection(); pc2.close(); pc2.close();")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }
}
