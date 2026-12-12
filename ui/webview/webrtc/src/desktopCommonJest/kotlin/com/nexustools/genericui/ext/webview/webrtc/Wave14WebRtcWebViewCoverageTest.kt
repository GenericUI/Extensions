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

private fun createW14WebRtcRuntime(
    enabled: Boolean = true,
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
            WebViewCapabilities.FEATURE_WEBRTC to enabled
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
val wave14WebRtcWebViewCoverageSuite: JestSuiteNode = jestSuite("Wave14WebRtcWebViewCoverageTest") {

    beforeEach {
        WebRtcPeerManager.shared.closeAll()
        WebViewFeaturePluginRegistry.unregister(WebRtcWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(WebRtcWebViewFeaturePlugin.PLUGIN_ID)
        WebRtcPeerManager.shared.closeAll()
    }

    it("covers WebRtcWebViewFeaturePlugin error branches and NjsWebRtcBridge data channel, track, transceiver, and host event dispatch", timeoutMs = 20_000L) {
        val plugin = WebRtcWebViewFeaturePlugin()
        WebViewFeaturePluginRegistry.register(plugin)

        // Unregistered runtime -> hasPendingAsyncWork returns false
        val disabledRt = createW14WebRtcRuntime(enabled = false) { _, _, _ -> null }
        try {
            disabledRt.loadHtml("<html><body></body></html>", "https://rtc-off.test/")
            expect(plugin.hasPendingAsyncWork(disabledRt)).toBe(false)
        } finally {
            disabledRt.dispose()
        }

        val capturedPeerIds = ArrayList<String>()
        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-14-rtc",
            config = WebViewConfig(),
            workerEventEmitter = { pId, eName, payload ->
                runtime.dispatchWorkerPluginEvent(pId, eName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createW14WebRtcRuntime(enabled = true, jsErrors = jsErrors) { reqPluginId, command, payload ->
            val res = WebViewFeaturePluginRegistry.find(reqPluginId)
                ?.handleHostPluginRequest(command, payload, hostCtx)
            if (reqPluginId == WebRtcWebViewFeaturePlugin.PLUGIN_ID && command == WebRtcWebViewFeaturePlugin.CMD_CREATE_PEER) {
                res?.get("peerId")?.asString()?.let { capturedPeerIds.add(it) }
            }
            res
        }

        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://rtc-w14.test/")

            runtime.evaluateJavaScript(
                """
                window.__w14r = {
                  done: false,
                  iceErr: 0,
                  dcCount: 0,
                  trackCount: 0,
                  dcOpened: false,
                  dcErr: false,
                  dcMsgs: []
                };
                (async function() {
                  var pc = new RTCPeerConnection();
                  window.__w14pc = pc;
                  pc.onicecandidateerror = function(e) { window.__w14r.iceErr = e.errorCode; };
                  pc.ondatachannel = function(e) { window.__w14r.dcCount++; };
                  pc.ontrack = function(e) { window.__w14r.trackCount++; };

                  var dc = pc.createDataChannel('ctrl', {
                    ordered: false,
                    maxPacketLifeTime: 500,
                    protocol: 'v1',
                    negotiated: true,
                    id: 7
                  });
                  dc.binaryType = 'arraybuffer';
                  window.__w14dc = dc;
                  dc.onopen = function() { window.__w14r.dcOpened = true; };
                  dc.onerror = function() { window.__w14r.dcErr = true; };
                  dc.onmessage = function(ev) {
                    if (ev.data instanceof ArrayBuffer) {
                      window.__w14r.dcMsgs.push('ab:' + ev.data.byteLength);
                    } else if (typeof ev.data === 'string') {
                      window.__w14r.dcMsgs.push('txt:' + ev.data);
                    } else {
                      window.__w14r.dcMsgs.push('blob');
                    }
                  };

                  pc.addTransceiver('video', { direction: 'sendonly' });
                  var offer = await pc.createOffer();
                  await pc.setLocalDescription(offer);
                  await pc.addIceCandidate({ candidate: 'candidate:1 1 udp 1 127.0.0.1 9001 typ host', sdpMid: '0', sdpMLineIndex: 0, usernameFragment: 'u14' });
                  window.__w14r.done = true;
                })();
                """.trimIndent()
            )

            repeat(30) {
                runtime.stepPeriodicTick(10f)
                if (runtime.evaluateJavaScript("String(window.__w14r.done)").second == "true") return@repeat
            }
            expect(runtime.evaluateJavaScript("String(window.__w14r.done)").second).toEqual("true")
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(true)

            val peerId = capturedPeerIds.first()

            // Dispatch synthetic host events into NjsWebRtcBridge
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
                        "port" to BinaryValue.ofInt(3478)
                    )
                )
            )
            val remoteChanSnap = BinaryValue.ofObject(
                linkedMapOf(
                    "label" to BinaryValue.ofString("remote"),
                    "ordered" to BinaryValue.ofBoolean(true),
                    "protocol" to BinaryValue.ofString(""),
                    "negotiated" to BinaryValue.ofBoolean(false),
                    "readyState" to BinaryValue.ofString("open")
                )
            )
            runtime.dispatchWorkerPluginEvent(
                WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                WebRtcWebViewFeaturePlugin.EVT_DATA_CHANNEL,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "peerId" to BinaryValue.ofString(peerId),
                        "channelKey" to BinaryValue.ofString("$peerId:remote-1"),
                        "channel" to remoteChanSnap
                    )
                )
            )
            val trSnap = BinaryValue.ofObject(
                linkedMapOf(
                    "mid" to BinaryValue.ofString("0"),
                    "kind" to BinaryValue.ofString("audio"),
                    "direction" to BinaryValue.ofString("recvonly"),
                    "stopped" to BinaryValue.ofBoolean(false),
                    "senderId" to BinaryValue.ofString("snd-1"),
                    "senderTrack" to BinaryValue.Null,
                    "receiverId" to BinaryValue.ofString("rcv-1"),
                    "receiverTrack" to BinaryValue.ofObject(
                        linkedMapOf(
                            "id" to BinaryValue.ofString("trk-1"),
                            "kind" to BinaryValue.ofString("audio"),
                            "label" to BinaryValue.ofString("mic"),
                            "enabled" to BinaryValue.ofBoolean(true),
                            "muted" to BinaryValue.ofBoolean(false),
                            "readyState" to BinaryValue.ofString("live")
                        )
                    )
                )
            )
            runtime.dispatchWorkerPluginEvent(
                WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                WebRtcWebViewFeaturePlugin.EVT_TRACK,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "peerId" to BinaryValue.ofString(peerId),
                        "transceiver" to trSnap
                    )
                )
            )

            // Trigger local data channel key state + messages via open/error/text/binary
            val dcKey = "$peerId:dc-1"
            runtime.dispatchWorkerPluginEvent(
                WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                WebRtcWebViewFeaturePlugin.EVT_DC_STATE,
                BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(peerId), "channelKey" to BinaryValue.ofString(dcKey), "event" to BinaryValue.ofString("open")))
            )
            runtime.dispatchWorkerPluginEvent(
                WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                WebRtcWebViewFeaturePlugin.EVT_DC_STATE,
                BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(peerId), "channelKey" to BinaryValue.ofString(dcKey), "event" to BinaryValue.ofString("error"), "message" to BinaryValue.ofString("dc fail")))
            )
            runtime.dispatchWorkerPluginEvent(
                WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                WebRtcWebViewFeaturePlugin.EVT_DC_MESSAGE,
                BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(peerId), "channelKey" to BinaryValue.ofString(dcKey), "isBinary" to BinaryValue.ofBoolean(false), "text" to BinaryValue.ofString("hello")))
            )
            runtime.dispatchWorkerPluginEvent(
                WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                WebRtcWebViewFeaturePlugin.EVT_DC_MESSAGE,
                BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(peerId), "channelKey" to BinaryValue.ofString(dcKey), "isBinary" to BinaryValue.ofBoolean(true), "bytes" to BinaryValue.ofBytes(byteArrayOf(1, 2, 3))))
            )

            repeat(10) { runtime.stepPeriodicTick(10f) }

            expect(runtime.evaluateJavaScript("String(window.__w14r.iceErr)").second).toEqual("701")
            expect(runtime.evaluateJavaScript("String(window.__w14r.dcCount)").second).toEqual("1")
            expect(runtime.evaluateJavaScript("String(window.__w14r.trackCount)").second).toEqual("1")

            // Plugin error branches directly via handleHostPluginRequest
            val missingType = plugin.handleHostPluginRequest(
                WebRtcWebViewFeaturePlugin.CMD_SET_LOCAL_DESCRIPTION,
                BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(peerId), "description" to BinaryValue.ofObject(linkedMapOf("sdp" to BinaryValue.ofString(""))))),
                hostCtx
            )
            expect(missingType?.get("errorName")?.asString()).toEqual("TypeError")

            val addTrWithTrack = plugin.handleHostPluginRequest(
                WebRtcWebViewFeaturePlugin.CMD_ADD_TRANSCEIVER,
                BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(peerId), "kind" to BinaryValue.ofString("audio"), "direction" to BinaryValue.ofString("sendrecv"), "trackId" to BinaryValue.ofString("t-14"), "label" to BinaryValue.ofString("mic14"))),
                hostCtx
            )
            expect(addTrWithTrack?.get("ok")?.asBoolean(false)).toBe(true)

            val addTrackRes = plugin.handleHostPluginRequest(
                WebRtcWebViewFeaturePlugin.CMD_ADD_TRACK,
                BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(peerId), "trackId" to BinaryValue.ofString("trk-14"), "kind" to BinaryValue.ofString("video"), "label" to BinaryValue.ofString("cam"), "streamIds" to BinaryValue.ofArray(listOf(BinaryValue.ofString("s1"))))),
                hostCtx
            )
            expect(addTrackRes?.get("ok")?.asBoolean(false)).toBe(true)

            // Close peer via JS then hit InvalidStateError/InvalidModificationError/OperationError on closed peer
            runtime.evaluateJavaScript("window.__w14pc.close();")
            expect(plugin.handleHostPluginRequest(WebRtcWebViewFeaturePlugin.CMD_CREATE_OFFER, BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(peerId))), hostCtx)?.get("ok")?.asBoolean(true)).toBe(false)
            expect(plugin.handleHostPluginRequest(WebRtcWebViewFeaturePlugin.CMD_CREATE_ANSWER, BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(peerId))), hostCtx)?.get("ok")?.asBoolean(true)).toBe(false)
            expect(plugin.handleHostPluginRequest(WebRtcWebViewFeaturePlugin.CMD_SET_REMOTE_DESCRIPTION, BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(peerId), "description" to BinaryValue.ofObject(linkedMapOf("type" to BinaryValue.ofString("offer"), "sdp" to BinaryValue.ofString("v=0"))))), hostCtx)?.get("ok")?.asBoolean(true)).toBe(false)
            expect(plugin.handleHostPluginRequest(WebRtcWebViewFeaturePlugin.CMD_ADD_ICE_CANDIDATE, BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(peerId), "candidate" to BinaryValue.ofObject(linkedMapOf("candidate" to BinaryValue.ofString("c"))))), hostCtx)?.get("ok")?.asBoolean(true)).toBe(false)
            expect(plugin.handleHostPluginRequest(WebRtcWebViewFeaturePlugin.CMD_CREATE_DATA_CHANNEL, BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(peerId), "label" to BinaryValue.ofString("x"))), hostCtx)?.get("ok")?.asBoolean(true)).toBe(false)
            expect(plugin.handleHostPluginRequest(WebRtcWebViewFeaturePlugin.CMD_DATA_CHANNEL_SEND, BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(peerId), "channelKey" to BinaryValue.ofString(dcKey), "isBinary" to BinaryValue.ofBoolean(true), "bytes" to BinaryValue.ofBytes(byteArrayOf(1)))), hostCtx)?.get("ok")?.asBoolean(true)).toBe(false)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }
}
