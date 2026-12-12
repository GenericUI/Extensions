package com.nexustools.genericui.ext.webview.desktop.plugin

import com.nexustools.knode.codecs.BinaryValue

/**
 * Built-in core [WebViewFeaturePlugin] routing `genericui.core.window` host IPC requests
 * (`setFullscreen`, `setPointerLock`) uniformly through [WebViewFeaturePluginRegistry].
 */
object WebViewHostWindowPlugin : WebViewFeaturePlugin {
    const val PLUGIN_ID: String = "genericui.core.window"

    override val pluginId: String = PLUGIN_ID
    override val capabilityKey: String = ""
    override val defaultEnabled: Boolean = true

    override fun handleHostPluginRequest(
        requestId: String,
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue? = when (requestId) {
        "setFullscreen" -> {
            val fs = payload?.get("fullscreen")?.asBoolean(false) ?: false
            context.requestFullscreen(fs)
            BinaryValue.ofObject(mapOf("fullscreen" to BinaryValue.ofBoolean(fs)))
        }
        "setPointerLock" -> {
            val locked = payload?.get("locked")?.asBoolean(false) ?: false
            context.requestPointerLock(locked)
            BinaryValue.ofObject(mapOf("locked" to BinaryValue.ofBoolean(locked)))
        }
        else -> throw IllegalArgumentException("Unsupported genericui.core.window request '$requestId'")
    }
}
