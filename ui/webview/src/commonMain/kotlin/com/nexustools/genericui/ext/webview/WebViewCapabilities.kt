package com.nexustools.genericui.ext.webview

/**
 * Open feature capability overrides for a [WebView] runtime.
 *
 * Keys omitted from [featureFlags] (or mapped to `null`) inherit the active setting from
 * [com.nexustools.genericui.core.GenericUiExtensionRegistry] (`webview.capability.<key>`) and
 * the built-in or registered `WebViewFeaturePlugin` default. Non-null boolean entries override
 * the registry and plugin default for this [WebView] instance.
 */
data class WebViewCapabilities(
    val featureFlags: Map<String, Boolean?> = emptyMap()
) {
    operator fun get(capabilityKey: String): Boolean? = featureFlags[capabilityKey]

    fun withFeature(capabilityKey: String, enabled: Boolean?): WebViewCapabilities {
        val next = LinkedHashMap(featureFlags)
        next[capabilityKey] = enabled
        return copy(featureFlags = next)
    }

    companion object {
        const val FEATURE_CANVAS2D: String = "canvas2d"
        const val FEATURE_SVG: String = "svg"
        const val FEATURE_STORAGE: String = "storage"
        const val FEATURE_SHADOW_DOM: String = "shadowDom"
        const val FEATURE_IFRAMES: String = "iframes"
        const val FEATURE_WORKERS: String = "workers"

        const val FEATURE_WEBGL: String = "webgl"
        const val FEATURE_MEDIA: String = "media"
        const val FEATURE_WEB_SOCKETS: String = "webSockets"
        const val FEATURE_NOTIFICATIONS: String = "notifications"
        const val FEATURE_GAMEPAD: String = "gamepad"
        const val FEATURE_TEXT_TO_SPEECH: String = "text2Speech"
        const val FEATURE_SERVICE_WORKER: String = "serviceWorker"
        const val FEATURE_PUSH_NOTIFICATIONS: String = "pushNotifications"
        const val FEATURE_LOCATION: String = "location"
        const val FEATURE_BLUETOOTH: String = "bluetooth"
        const val FEATURE_USB: String = "usb"
        const val FEATURE_MEDIA_CAPTURE: String = "mediaCapture"
        const val FEATURE_SPEECH2TEXT: String = "speech2Text"
        const val FEATURE_WEBRTC: String = "webRtc"
        const val FEATURE_XR: String = "xr"
        const val FEATURE_WEBAUTHN: String = "webAuthn"
        const val FEATURE_PAYMENTS: String = "payments"

        fun of(vararg entries: Pair<String, Boolean?>): WebViewCapabilities {
            val map = LinkedHashMap<String, Boolean?>(entries.size)
            for ((k, v) in entries) {
                map[k] = v
            }
            return WebViewCapabilities(map)
        }
    }
}
