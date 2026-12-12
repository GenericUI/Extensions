package com.nexustools.genericui.ext.webview.desktop.ipc

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.knode.codecs.BinaryValue

/**
 * Open, map-driven resolved feature capability flags transmitted to a worker OS process during
 * `webview.init` and exposed to guest content via feature inspection APIs.
 */
data class WebViewResolvedCapabilities(
    val enabledFeatures: Map<String, Boolean> = DEFAULT_FEATURES
) {
    fun isEnabled(
        capabilityKey: String,
        defaultValue: Boolean = DEFAULT_FEATURES[capabilityKey] ?: false
    ): Boolean = enabledFeatures[capabilityKey] ?: defaultValue

    operator fun get(capabilityKey: String): Boolean = isEnabled(capabilityKey)

    fun withFeature(capabilityKey: String, enabled: Boolean): WebViewResolvedCapabilities {
        val next = LinkedHashMap(enabledFeatures)
        next[capabilityKey] = enabled
        return copy(enabledFeatures = next)
    }

    fun toBinaryValue(): BinaryValue {
        val obj = LinkedHashMap<String, BinaryValue>(enabledFeatures.size)
        for ((key, value) in enabledFeatures) {
            obj[key] = BinaryValue.ofBoolean(value)
        }
        return BinaryValue.ofObject(obj)
    }

    companion object {
        val DEFAULT_FEATURES: Map<String, Boolean> = linkedMapOf(
            WebViewCapabilities.FEATURE_CANVAS2D to true,
            WebViewCapabilities.FEATURE_WEBGL to false,
            WebViewCapabilities.FEATURE_MEDIA to false,
            WebViewCapabilities.FEATURE_SVG to true,
            WebViewCapabilities.FEATURE_WEB_SOCKETS to false,
            WebViewCapabilities.FEATURE_NOTIFICATIONS to false,
            WebViewCapabilities.FEATURE_STORAGE to true,
            WebViewCapabilities.FEATURE_SHADOW_DOM to true,
            WebViewCapabilities.FEATURE_IFRAMES to true,
            WebViewCapabilities.FEATURE_WORKERS to true,
            WebViewCapabilities.FEATURE_GAMEPAD to false,
            WebViewCapabilities.FEATURE_TEXT_TO_SPEECH to false,
            WebViewCapabilities.FEATURE_SERVICE_WORKER to false,
            WebViewCapabilities.FEATURE_PUSH_NOTIFICATIONS to false,
            WebViewCapabilities.FEATURE_LOCATION to false,
            WebViewCapabilities.FEATURE_BLUETOOTH to false,
            WebViewCapabilities.FEATURE_USB to false,
            WebViewCapabilities.FEATURE_MEDIA_CAPTURE to false,
            WebViewCapabilities.FEATURE_SPEECH2TEXT to false,
            WebViewCapabilities.FEATURE_WEBRTC to false,
            WebViewCapabilities.FEATURE_XR to false,
            WebViewCapabilities.FEATURE_WEBAUTHN to false,
            WebViewCapabilities.FEATURE_PAYMENTS to false
        )

        fun withOverrides(vararg overrides: Pair<String, Boolean>): WebViewResolvedCapabilities {
            val map = LinkedHashMap(DEFAULT_FEATURES)
            for ((key, value) in overrides) {
                map[key] = value
            }
            return WebViewResolvedCapabilities(map)
        }

        fun fromBinaryValue(element: BinaryValue?): WebViewResolvedCapabilities {
            if (element == null || element.isNull) return WebViewResolvedCapabilities()
            val merged = LinkedHashMap(DEFAULT_FEATURES)
            if (element.isObject || element.isMap) {
                for ((key, value) in element.mapEntries) {
                    if (!value.isNull) {
                        merged[key] = value.asBoolean(merged[key] ?: false)
                    }
                }
            } else {
                for ((key, fallback) in DEFAULT_FEATURES) {
                    val value = element[key]
                    if (value != null && !value.isNull) {
                        merged[key] = value.asBoolean(fallback)
                    }
                }
            }
            return WebViewResolvedCapabilities(merged)
        }
    }
}
