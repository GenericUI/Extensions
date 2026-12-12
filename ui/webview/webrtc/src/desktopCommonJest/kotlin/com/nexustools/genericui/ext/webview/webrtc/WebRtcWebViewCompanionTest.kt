package com.nexustools.genericui.ext.webview.webrtc

import com.nexustools.knode.webrtc.WebRtcPeerManager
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

private fun createWebRtcTestRuntime(
    capabilities: WebViewResolvedCapabilities = WebViewResolvedCapabilities(),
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
val webRtcWebViewCompanionSuite: JestSuiteNode = jestSuite("WebRtcWebViewCompanionTest") {

    beforeEach {
        WebRtcPeerManager.shared.closeAll()
        WebViewFeaturePluginRegistry.unregister(WebRtcWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(WebRtcWebViewFeaturePlugin.PLUGIN_ID)
        WebRtcPeerManager.shared.closeAll()
    }

    it("gates all WebRTC constructors when capabilities.webRtc is false", timeoutMs = 15_000L) {
        WebRtcWebViewExtension.register()
        expect(WebViewFeaturePluginRegistry.find(WebRtcWebViewFeaturePlugin.PLUGIN_ID)).toBeNotNull()

        val jsErrors = ArrayList<String>()
        val runtime = createWebRtcTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_WEBRTC to false),
            jsErrors = jsErrors,
            onHostPluginRequest = { _, _, _ -> null }
        )
        try {
            val res = runtime.evaluateJavaScript(
                listOf(
                    "typeof RTCPeerConnection",
                    "typeof webkitRTCPeerConnection",
                    "typeof RTCDataChannel",
                    "typeof RTCSessionDescription",
                    "typeof RTCIceCandidate",
                    "typeof RTCPeerConnectionIceEvent",
                    "typeof RTCDataChannelEvent",
                    "typeof RTCSctpTransport",
                    "typeof RTCIceTransport",
                    "typeof RTCRtpSender",
                    "typeof RTCRtpReceiver",
                    "typeof RTCRtpTransceiver",
                    "typeof RTCCertificate",
                    "typeof RTCStatsReport"
                ).joinToString(" + '|' + ")
            ).second
            expect(res).toEqual(List(14) { "undefined" }.joinToString("|"))
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("exposes all W3C WebRTC APIs, completes 2-peer DataChannel text+binary exchange, and survives multiple navigations", timeoutMs = 30_000L) {
        val manager = WebRtcPeerManager()
        val plugin = WebRtcWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-webrtc-test",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createWebRtcTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_WEBRTC to true),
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
                  window.__webrtcDone = 'false';
                  window.__webrtcErr = '';
                  window.__ctorCheck = [
                    typeof RTCPeerConnection,
                    typeof webkitRTCPeerConnection,
                    typeof RTCDataChannel,
                    typeof RTCSessionDescription,
                    typeof RTCIceCandidate,
                    typeof RTCPeerConnectionIceEvent,
                    typeof RTCDataChannelEvent,
                    typeof RTCSctpTransport,
                    typeof RTCIceTransport,
                    typeof RTCRtpSender,
                    typeof RTCRtpReceiver,
                    typeof RTCRtpTransceiver,
                    typeof RTCCertificate,
                    typeof RTCStatsReport
                  ].join('|');

                  var pc1 = new RTCPeerConnection();
                  var pc2 = new RTCPeerConnection();
                  var dc1 = pc1.createDataChannel('njs-channel', { ordered: true, protocol: 'p1' });
                  dc1.binaryType = 'arraybuffer';

                  window.__protoCheck = [
                    pc1 instanceof EventTarget,
                    pc1 instanceof RTCPeerConnection,
                    dc1 instanceof EventTarget,
                    dc1 instanceof RTCDataChannel,
                    pc1.sctp instanceof RTCSctpTransport,
                    pc1.sctp.transport instanceof RTCIceTransport
                  ].join('|');

                  var audioCaps = RTCRtpSender.getCapabilities('audio');
                  window.__capsOk = !!(audioCaps && audioCaps.codecs && audioCaps.codecs.length > 0);

                  window.__receivedOnPc2 = [];
                  window.__receivedBinaryBytes = '';
                  window.__receivedOnPc1 = '';

                  pc1.onicecandidate = function(e) {
                    if (e.candidate) {
                      pc2.addIceCandidate(e.candidate);
                    }
                  };
                  pc2.onicecandidate = function(e) {
                    if (e.candidate) {
                      pc1.addIceCandidate(e.candidate);
                    }
                  };

                  dc1.onopen = function() {
                    dc1.send('hello-from-njs-pc1');
                    var bin = new Uint8Array([10, 20, 30, 250]);
                    dc1.send(bin);
                  };

                  dc1.onmessage = function(e) {
                    window.__receivedOnPc1 = e.data;
                    pc1.getStats().then(function(report) {
                      window.__statsSize = report.size;
                      window.__webrtcDone = 'true';
                    });
                  };

                  pc2.ondatachannel = function(ev) {
                    var dc2 = ev.channel;
                    dc2.binaryType = 'arraybuffer';
                    dc2.onmessage = function(m) {
                      if (typeof m.data === 'string') {
                        window.__receivedOnPc2.push(m.data);
                      } else {
                        var view = new Uint8Array(m.data);
                        window.__receivedBinaryBytes = Array.prototype.join.call(view, ',');
                        dc2.send('pong-from-njs-pc2');
                      }
                    };
                  };

                  pc1.createOffer().then(function(offer) {
                    return pc1.setLocalDescription(offer).then(function() {
                      return pc2.setRemoteDescription(offer);
                    });
                  }).then(function() {
                    return pc2.createAnswer();
                  }).then(function(answer) {
                    return pc2.setLocalDescription(answer).then(function() {
                      return pc1.setRemoteDescription(answer);
                    });
                  }).catch(function(err) {
                    window.__webrtcErr = String(err && err.message ? err.message : err);
                  });

                  RTCPeerConnection.generateCertificate({ name: 'ECDSA', namedCurve: 'P-256' }).then(function(cert) {
                    var fps = cert.getFingerprints();
                    window.__certOk = !!(fps && fps.length > 0 && fps[0].algorithm === 'sha-256');
                  });
                </script></body></html>
                """.trimIndent(),
                "https://webrtc.test/"
            )

            expect(runtime.evaluateJavaScript("window.__ctorCheck").second)
                .toEqual(List(14) { "function" }.joinToString("|"))
            expect(runtime.evaluateJavaScript("window.__protoCheck").second)
                .toEqual("true|true|true|true|true|true")
            expect(runtime.evaluateJavaScript("window.__capsOk").second).toEqual("true")

            var ticks = 0
            while (ticks < 400) {
                runtime.stepPeriodicTick(10f)
                val err = runtime.evaluateJavaScript("window.__webrtcErr").second
                if (!err.isNullOrEmpty()) {
                    throw AssertionError("WebRTC JS error: $err")
                }
                if (runtime.evaluateJavaScript("window.__webrtcDone").second == "true") {
                    break
                }
                delay(10)
                ticks++
            }

            expect(runtime.evaluateJavaScript("window.__webrtcDone").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__certOk").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__receivedOnPc2.join('|')").second)
                .toEqual("hello-from-njs-pc1")
            expect(runtime.evaluateJavaScript("window.__receivedBinaryBytes").second)
                .toEqual("10,20,30,250")
            expect(runtime.evaluateJavaScript("window.__receivedOnPc1").second)
                .toEqual("pong-from-njs-pc2")
            expect((runtime.evaluateJavaScript("window.__statsSize").second?.toIntOrNull() ?: 0) >= 3)
                .toBe(true)

            // Verify second loadHtml() navigation cleanly resets old peers without permanently disposing bridge
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__nav2Ok = 'false';
                  var p2 = new RTCPeerConnection();
                  var ch2 = p2.createDataChannel('after-nav');
                  p2.createOffer().then(function(desc) {
                    return p2.setLocalDescription(desc);
                  }).then(function() {
                    window.__nav2Ok = [
                      typeof RTCPeerConnection,
                      p2.signalingState,
                      ch2.label,
                      p2.localDescription && p2.localDescription.type
                    ].join('|');
                  });
                </script></body></html>
                """.trimIndent(),
                "https://webrtc.test/page2"
            )
            runtime.stepPeriodicTick(10f)
            expect(runtime.evaluateJavaScript("window.__nav2Ok").second)
                .toEqual("function|have-local-offer|after-nav|offer")

            // After navigation, old peers from page 1 were closed cleanly (only p2 remains active)
            expect(manager.activePeerCount()).toEqual(1)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            expect(manager.activePeerCount()).toEqual(0)
            runtime.dispose()
        }
    }
}
