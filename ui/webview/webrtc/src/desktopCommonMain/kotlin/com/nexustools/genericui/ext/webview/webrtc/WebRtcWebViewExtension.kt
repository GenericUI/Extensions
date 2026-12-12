package com.nexustools.genericui.ext.webview.webrtc

import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry

/**
 * Bootstrap entry point for `:extensions:ui:webview:webrtc`.
 *
 * Registers [WebRtcWebViewFeaturePlugin] with [WebViewFeaturePluginRegistry] so desktop
 * `:extensions:ui:webview` workers expose W3C `RTCPeerConnection`, `RTCDataChannel`,
 * `RTCSessionDescription`, `RTCIceCandidate`, `RTCSctpTransport`, `RTCIceTransport`, and
 * RTP transceiver/stats globals backed by [com.nexustools.knode.webrtc.WebRtcPeerManager].
 */
object WebRtcWebViewExtension {
    fun register() {
        WebViewFeaturePluginRegistry.register(WebRtcWebViewFeaturePlugin())
    }
}
