package com.nexustools.genericui.ext.capture.webview

import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry

/**
 * Bootstrap entry point for `:extensions:media:capture:webview`.
 *
 * Registers [MediaCaptureWebViewFeaturePlugin] with [WebViewFeaturePluginRegistry] so desktop
 * `:extensions:ui:webview` workers expose W3C `navigator.mediaDevices`, `MediaDevices`,
 * `MediaDeviceInfo`, `InputDeviceInfo`, `MediaStream`, `MediaStreamTrack`, `MediaStreamTrackEvent`,
 * `MediaRecorder`, and `BlobEvent` backed by [com.nexustools.genericui.ext.capture.MediaCaptureManager].
 */
object MediaCaptureWebViewExtension {
    fun register() {
        WebViewFeaturePluginRegistry.register(MediaCaptureWebViewFeaturePlugin())
    }
}
