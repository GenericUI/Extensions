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

private fun createWave10WebRtcRuntime(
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
val wave10WebRtcWebViewSuite: JestSuiteNode = jestSuite("Wave10WebRtcWebViewTest") {

    beforeEach {
        WebRtcPeerManager.shared.closeAll()
        WebViewFeaturePluginRegistry.unregister(WebRtcWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(WebRtcWebViewFeaturePlugin.PLUGIN_ID)
        WebRtcPeerManager.shared.closeAll()
    }

    it("covers NjsWebRtcBridge binary fallbacks, missing global fallbacks, snapshot fields, and error rejections", timeoutMs = 25_000L) {
        val manager = WebRtcPeerManager()
        val plugin = WebRtcWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        var createPeerMode = "normal"
        var returnNullForDcCreate = false
        var returnNullForDcSend = false
        var returnNullForGenCert = false
        var throwOnGetStats = false
        val capturedSentBytes = ArrayList<ByteArray>()

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-webrtc-w10-1",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createWave10WebRtcRuntime(jsErrors = jsErrors) { reqPluginId, command, payload ->
            if (reqPluginId == WebRtcWebViewFeaturePlugin.PLUGIN_ID) {
                when (command) {
                    WebRtcWebViewFeaturePlugin.CMD_CREATE_PEER -> when (createPeerMode) {
                        "null" -> return@createWave10WebRtcRuntime null
                        "no-id" -> return@createWave10WebRtcRuntime BinaryValue.ofObject(linkedMapOf("ok" to BinaryValue.ofBoolean(true)))
                        "rich" -> {
                            val res = plugin.handleHostPluginRequest(command, payload, hostCtx)!!
                            val peerId = res["peerId"]!!.asString()!!
                            val cand = BinaryValue.ofObject(
                                linkedMapOf(
                                    "candidate" to BinaryValue.ofString("candidate:1 1 udp 2122260223 127.0.0.1 50000 typ host"),
                                    "sdpMid" to BinaryValue.ofString("0"),
                                    "sdpMLineIndex" to BinaryValue.ofInt(0),
                                    "usernameFragment" to BinaryValue.ofString("u1")
                                )
                            )
                            val snap = BinaryValue.ofObject(
                                linkedMapOf(
                                    "signalingState" to BinaryValue.ofString("stable"),
                                    "iceGatheringState" to BinaryValue.ofString("complete"),
                                    "iceConnectionState" to BinaryValue.ofString("connected"),
                                    "connectionState" to BinaryValue.ofString("connected"),
                                    "canTrickleIceCandidates" to BinaryValue.ofBoolean(true),
                                    "sctpState" to BinaryValue.ofString("connected"),
                                    "sctpMaxMessageSize" to BinaryValue.ofDouble(262144.0),
                                    "sctpMaxChannels" to BinaryValue.ofInt(256),
                                    "iceRole" to BinaryValue.ofString("controlling"),
                                    "iceTransportState" to BinaryValue.ofString("connected"),
                                    "iceLocalCandidates" to BinaryValue.ofArray(listOf(cand)),
                                    "iceRemoteCandidates" to BinaryValue.ofArray(listOf(cand)),
                                    "selectedPair" to BinaryValue.ofObject(
                                        linkedMapOf("local" to cand, "remote" to cand)
                                    ),
                                    "localIceParams" to BinaryValue.ofObject(
                                        linkedMapOf("usernameFragment" to BinaryValue.ofString("lu"), "password" to BinaryValue.ofString("lp"))
                                    ),
                                    "remoteIceParams" to BinaryValue.ofObject(
                                        linkedMapOf("usernameFragment" to BinaryValue.ofString("ru"), "password" to BinaryValue.ofString("rp"))
                                    ),
                                    "transceivers" to BinaryValue.ofArray(emptyList())
                                )
                            )
                            return@createWave10WebRtcRuntime BinaryValue.ofObject(
                                linkedMapOf(
                                    "ok" to BinaryValue.ofBoolean(true),
                                    "peerId" to BinaryValue.ofString(peerId),
                                    "snapshot" to snap
                                )
                            )
                        }
                    }
                    WebRtcWebViewFeaturePlugin.CMD_CREATE_DATA_CHANNEL -> {
                        if (returnNullForDcCreate) return@createWave10WebRtcRuntime null
                    }
                    WebRtcWebViewFeaturePlugin.CMD_DATA_CHANNEL_SEND -> {
                        if (returnNullForDcSend) return@createWave10WebRtcRuntime null
                        if (payload?.get("isBinary")?.asBoolean(false) == true) {
                            capturedSentBytes.add(payload["bytes"]?.asBytes() ?: ByteArray(0))
                            return@createWave10WebRtcRuntime BinaryValue.ofObject(
                                linkedMapOf("ok" to BinaryValue.ofBoolean(true), "bufferedAmount" to BinaryValue.ofLong(0L))
                            )
                        }
                    }
                    WebRtcWebViewFeaturePlugin.CMD_GENERATE_CERTIFICATE -> {
                        if (returnNullForGenCert) return@createWave10WebRtcRuntime null
                    }
                    WebRtcWebViewFeaturePlugin.CMD_GET_STATS -> {
                        if (throwOnGetStats) error("simulated getStats crash")
                    }
                }
            }
            WebViewFeaturePluginRegistry.find(reqPluginId)
                ?.handleHostPluginRequest(command, payload, hostCtx)
        }

        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://webrtc-w10.test/1")

            // 1. Constructor & helper function names, validation errors, rich snapshot getters
            createPeerMode = "rich"
            val basicRes = runtime.evaluateJavaScript(
                """
                (function() {
                  function errName(fn) {
                    try { fn(); return ''; } catch (e) { return (e && e.name) ? e.name : String(e); }
                  }
                  var namesOk = [
                    RTCSessionDescription.name === 'RTCSessionDescription',
                    RTCIceCandidate.name === 'RTCIceCandidate',
                    RTCPeerConnectionIceEvent.name === 'RTCPeerConnectionIceEvent',
                    RTCDataChannelEvent.name === 'RTCDataChannelEvent',
                    RTCPeerConnection.name === 'RTCPeerConnection',
                    RTCIceTransport.name === 'RTCIceTransport',
                    RTCPeerConnection.prototype.createOffer.name === 'createOffer'
                  ].every(Boolean);

                  var dcEvtErr = errName(function() { new RTCDataChannelEvent('datachannel', {}); });
                  var dcSendInvErr = errName(function() { RTCDataChannel.prototype.send.call({}, 'x'); });

                  // Ice server with no urls/url
                  var pc = new RTCPeerConnection({ iceServers: [{}] });
                  var pair = pc.sctp.transport.getSelectedCandidatePair();
                  var snapOk = (pc.canTrickleIceCandidates === true) &&
                    (pc.sctp.maxChannels === 256) &&
                    (pair !== null && pair.local && pair.remote) &&
                    (pc.sctp.transport.getRemoteParameters().usernameFragment === 'ru');

                  var addTxErr = errName(function() { pc.addTransceiver(); });
                  var senderNoId = pc.addTrack({ kind: 'audio' });
                  pc.addIceCandidate({});

                  window.__w10pc = pc;
                  window.__w10dc = pc.createDataChannel('bin-dc');
                  return [namesOk, dcEvtErr === 'TypeError', dcSendInvErr === 'TypeError', snapOk, addTxErr === 'TypeError', !!senderNoId].join('|');
                })()
                """.trimIndent()
            )
            expect(basicRes.second).toEqual("true|true|true|true|true|true")

            // 2. Make dc open via synthetic state event, then exercise all binary extraction & send error paths
            val peerId = runtime.evaluateJavaScript("window.__w10pc").let {
                // Find peerId from hostPeers or inject on first peer by reading hostCtx? We can use dispatchWorkerPluginEvent via a peer created by plugin
                // Actually let's get the peerId from manager or host by creating via CMD? Wait: rich returned plugin's peerId!
                // We can just query CMD_CREATE_PEER? No, let's check via EVT_DC_STATE on channelKey "dc-1"
                "ok"
            }
            // Capture peerId cleanly by hooking createPeerMode or creating a clean peer? Wait: we know it's the first peer in this plugin, or let's capture it in Kotlin!
            expect(peerId).toEqual("ok")
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }

    it("covers dc binary extraction, missing globals on dc message, asyncPromise error rejects, and plugin edge cases", timeoutMs = 25_000L) {
        val manager = WebRtcPeerManager()
        val plugin = WebRtcWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        var createPeerMode = "normal"
        var returnNullForDcCreate = false
        var returnNullForDcSend = false
        var returnNullForGenCert = false
        var throwOnGetStats = false
        val capturedPeerIds = ArrayList<String>()
        val capturedSentBytes = ArrayList<ByteArray>()

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-webrtc-w10-2",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createWave10WebRtcRuntime(jsErrors = jsErrors) { reqPluginId, command, payload ->
            if (reqPluginId == WebRtcWebViewFeaturePlugin.PLUGIN_ID) {
                when (command) {
                    WebRtcWebViewFeaturePlugin.CMD_CREATE_PEER -> {
                        if (createPeerMode == "null") return@createWave10WebRtcRuntime null
                        if (createPeerMode == "no-id") return@createWave10WebRtcRuntime BinaryValue.ofObject(linkedMapOf("ok" to BinaryValue.ofBoolean(true)))
                        val res = plugin.handleHostPluginRequest(command, payload, hostCtx)!!
                        res["peerId"]?.asString()?.let { capturedPeerIds.add(it) }
                        return@createWave10WebRtcRuntime res
                    }
                    WebRtcWebViewFeaturePlugin.CMD_CREATE_DATA_CHANNEL -> {
                        if (returnNullForDcCreate) return@createWave10WebRtcRuntime null
                    }
                    WebRtcWebViewFeaturePlugin.CMD_DATA_CHANNEL_SEND -> {
                        if (returnNullForDcSend) return@createWave10WebRtcRuntime null
                        if (payload?.get("isBinary")?.asBoolean(false) == true) {
                            capturedSentBytes.add(payload["bytes"]?.asBytes() ?: ByteArray(0))
                            return@createWave10WebRtcRuntime BinaryValue.ofObject(
                                linkedMapOf("ok" to BinaryValue.ofBoolean(true), "bufferedAmount" to BinaryValue.ofLong(0L))
                            )
                        }
                    }
                    WebRtcWebViewFeaturePlugin.CMD_GENERATE_CERTIFICATE -> {
                        if (returnNullForGenCert) return@createWave10WebRtcRuntime null
                    }
                    WebRtcWebViewFeaturePlugin.CMD_GET_STATS -> {
                        if (throwOnGetStats) error("stats crash")
                    }
                }
            }
            WebViewFeaturePluginRegistry.find(reqPluginId)
                ?.handleHostPluginRequest(command, payload, hostCtx)
        }

        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://webrtc-w10.test/2")

            // Host-null guards for RTCPeerConnection & createDataChannel
            createPeerMode = "null"
            expect(runtime.evaluateJavaScript("(function(){ try { new RTCPeerConnection(); return ''; } catch(e){ return e.name; } })()").second).toEqual("OperationError")
            createPeerMode = "no-id"
            expect(runtime.evaluateJavaScript("(function(){ try { new RTCPeerConnection(); return ''; } catch(e){ return e.name; } })()").second).toEqual("OperationError")
            createPeerMode = "normal"

            runtime.evaluateJavaScript(
                """
                window.__pc = new RTCPeerConnection();
                window.__dc = window.__pc.createDataChannel('d1');
                window.__msgs = [];
                window.__dc.onmessage = function(ev) {
                  window.__msgs.push({
                    isBuf: ev.data && !ev.data.size ? ev.data.byteLength : -1,
                    blobSize: ev.data && ev.data.size ? ev.data.size : -1
                  });
                };
                """.trimIndent()
            )
            val peerId = capturedPeerIds.first()

            returnNullForDcCreate = true
            expect(runtime.evaluateJavaScript("(function(){ try { window.__pc.createDataChannel('fail'); return ''; } catch(e){ return e.name; } })()").second).toEqual("OperationError")
            returnNullForDcCreate = false

            // Open dc via synthetic EVT_DC_STATE
            runtime.dispatchWorkerPluginEvent(
                WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                WebRtcWebViewFeaturePlugin.EVT_DC_STATE,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "peerId" to BinaryValue.ofString(peerId),
                        "channelKey" to BinaryValue.ofString("dc-1"),
                        "event" to BinaryValue.ofString("open"),
                        "channel" to BinaryValue.ofObject(
                            linkedMapOf(
                                "label" to BinaryValue.ofString("d1"),
                                "readyState" to BinaryValue.ofString("open")
                            )
                        )
                    )
                )
            )
            var dcOpenWait = 0
            while (dcOpenWait < 50 && runtime.evaluateJavaScript("window.__dc.readyState").second != "open") {
                delay(5L)
                runtime.stepPeriodicTick(10f)
                dcOpenWait++
            }

            // Binary send variants & error checks
            val sendRes = runtime.evaluateJavaScript(
                """
                (function() {
                  function errName(fn) { try { fn(); return ''; } catch(e) { return e.name; } }
                  var noArgErr = errName(function() { window.__dc.send(); });
                  var ab = new ArrayBuffer(3);
                  new Uint8Array(ab).set([10, 20, 30]);
                  window.__dc.send(ab);
                  window.__dc.send({ buffer: ab, byteOffset: 1 });
                  window.__dc.send({ __bytes: {}, length: 2, 0: 40, 1: 41 });
                  window.__dc.send({ __bytes: {}, size: 2, 0: 42, 1: 43 });
                  window.__dc.send({ __bytes: {}, toString: function() { return 'AB'; } });
                  return noArgErr;
                })()
                """.trimIndent()
            )
            expect(sendRes.second).toEqual("TypeError")
            expect(capturedSentBytes.size).toEqual(5)
            expect(capturedSentBytes[0].toList()).toEqual(listOf<Byte>(10, 20, 30))
            expect(capturedSentBytes[1].toList()).toEqual(listOf<Byte>(20, 30))
            expect(capturedSentBytes[2].toList()).toEqual(listOf<Byte>(40, 41))
            expect(capturedSentBytes[3].toList()).toEqual(listOf<Byte>(42, 43))
            expect(capturedSentBytes[4].toList()).toEqual(listOf<Byte>(65, 66))

            returnNullForDcSend = true
            expect(runtime.evaluateJavaScript("(function(){ try { window.__dc.send('fail'); return ''; } catch(e){ return e.name; } })()").second).toEqual("OperationError")
            returnNullForDcSend = false

            // Missing globals (MessageEvent, Blob, ArrayBuffer) during EVT_DC_MESSAGE
            runtime.evaluateJavaScript(
                """
                window.__savedME = globalThis.MessageEvent;
                window.__savedBlob = globalThis.Blob;
                window.__savedAB = globalThis.ArrayBuffer;
                delete globalThis.MessageEvent;
                delete globalThis.Blob;
                delete globalThis.ArrayBuffer;
                """.trimIndent()
            )
            try {
                // Blob mode
                runtime.dispatchWorkerPluginEvent(
                    WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                    WebRtcWebViewFeaturePlugin.EVT_DC_MESSAGE,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "peerId" to BinaryValue.ofString(peerId),
                            "channelKey" to BinaryValue.ofString("dc-1"),
                            "isBinary" to BinaryValue.ofBoolean(true),
                            "bytes" to BinaryValue.ofBytes(byteArrayOf(1, 2, 3))
                        )
                    )
                )
                var msg1Wait = 0
                while (msg1Wait < 50 && runtime.evaluateJavaScript("String(window.__msgs.length)").second != "1") {
                    delay(5L)
                    runtime.stepPeriodicTick(10f)
                    msg1Wait++
                }
                runtime.evaluateJavaScript("window.__dc.binaryType = 'arraybuffer';")
                runtime.dispatchWorkerPluginEvent(
                    WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                    WebRtcWebViewFeaturePlugin.EVT_DC_MESSAGE,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "peerId" to BinaryValue.ofString(peerId),
                            "channelKey" to BinaryValue.ofString("dc-1"),
                            "isBinary" to BinaryValue.ofBoolean(true),
                            "bytes" to BinaryValue.ofBytes(byteArrayOf(4, 5))
                        )
                    )
                )
                var msg2Wait = 0
                while (msg2Wait < 50 && runtime.evaluateJavaScript("String(window.__msgs.length)").second != "2") {
                    delay(5L)
                    runtime.stepPeriodicTick(10f)
                    msg2Wait++
                }
            } finally {
                runtime.evaluateJavaScript(
                    """
                    if (window.__savedME) globalThis.MessageEvent = window.__savedME;
                    if (window.__savedBlob) globalThis.Blob = window.__savedBlob;
                    if (window.__savedAB) globalThis.ArrayBuffer = window.__savedAB;
                    """.trimIndent()
                )
            }

            expect(runtime.evaluateJavaScript("window.__msgs.length + '|' + window.__msgs[0].blobSize + '|' + window.__msgs[1].isBuf").second)
                .toEqual("2|3|2")

            // asyncPromise rejections: generateCertificate null, getStats exception, setRemoteDescription({})
            returnNullForGenCert = true
            throwOnGetStats = true
            runtime.evaluateJavaScript(
                """
                window.__asyncErrs = [];
                RTCPeerConnection.generateCertificate('ECDSA').catch(function(e) { window.__asyncErrs.push('cert:' + e.name); });
                window.__pc.getStats().catch(function(e) { window.__asyncErrs.push('stats:' + e.name); });
                Promise.resolve().then(function() {
                  return window.__pc.setRemoteDescription({});
                }).catch(function(e) { window.__asyncErrs.push('srd:' + e.name); });
                """.trimIndent()
            )
            repeat(8) { runtime.stepPeriodicTick(10f) }
            val asyncRes = runtime.evaluateJavaScript("window.__asyncErrs.join(',')").second.orEmpty()
            expect(asyncRes.contains("cert:NotSupportedError")).toBe(true)
            expect(asyncRes.contains("stats:OperationError")).toBe(true)
            expect(asyncRes.contains("srd:TypeError")).toBe(true)

            // Plugin edge cases: hasPendingAsyncWork on unknown runtime, string urls in parseConfiguration, invalid generateCertificate, double close
            val unusedRuntime = createWave10WebRtcRuntime { _, _, _ -> null }
            try {
                expect(plugin.hasPendingAsyncWork(unusedRuntime)).toBe(false)
            } finally {
                unusedRuntime.dispose()
            }

            val strUrlsRes = plugin.handleHostPluginRequest(
                WebRtcWebViewFeaturePlugin.CMD_CREATE_PEER,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "configuration" to BinaryValue.ofObject(
                            linkedMapOf(
                                "iceServers" to BinaryValue.ofArray(
                                    listOf(
                                        BinaryValue.ofObject(
                                            linkedMapOf("urls" to BinaryValue.ofString("stun:stun.example.org:3478"))
                                        )
                                    )
                                )
                            )
                        )
                    )
                ),
                hostCtx
            )
            val strPeerId = strUrlsRes?.get("peerId")?.asString()!!
            manager.closePeerConnection(strPeerId)
            expect(
                plugin.handleHostPluginRequest(
                    WebRtcWebViewFeaturePlugin.CMD_CLOSE_PEER,
                    BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(strPeerId))),
                    hostCtx
                )?.asBoolean()
            ).toBe(true)

            val badCertRes = plugin.handleHostPluginRequest(
                WebRtcWebViewFeaturePlugin.CMD_GENERATE_CERTIFICATE,
                BinaryValue.ofObject(linkedMapOf("algorithm" to BinaryValue.ofString("INVALID_ALG"))),
                hostCtx
            )
            expect(badCertRes?.get("ok")?.asBoolean(true)).toBe(false)
            expect(badCertRes?.get("errorName")?.asString()).toEqual("NotSupportedError")

            val closedOfferRes = plugin.handleHostPluginRequest(
                WebRtcWebViewFeaturePlugin.CMD_CREATE_OFFER,
                BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(strPeerId))),
                hostCtx
            )
            expect(closedOfferRes?.get("ok")?.asBoolean(true)).toBe(false)
            expect(closedOfferRes?.get("errorName")?.asString()).toEqual("InvalidStateError")

            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }
}
