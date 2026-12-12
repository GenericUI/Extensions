package com.nexustools.genericui.ext.svg.webview

import com.nexustools.genericui.ext.svg.alien.SvgAlienExtension
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry

/**
 * Registers the `:extensions:graphics:svg:webview` companion feature plugin ([SvgWebViewFeaturePlugin])
 * and its Alien SVG renderer ([SvgAlienExtension]) with `:extensions:ui:webview`.
 */
object SvgWebViewExtension {
    val isRegistered: Boolean
        get() = WebViewFeaturePluginRegistry.find(SvgWebViewFeaturePlugin.pluginId) === SvgWebViewFeaturePlugin

    fun register() {
        SvgAlienExtension.register()
        WebViewFeaturePluginRegistry.register(SvgWebViewFeaturePlugin)
    }

    fun unregister() {
        WebViewFeaturePluginRegistry.unregister(SvgWebViewFeaturePlugin.pluginId)
    }
}
