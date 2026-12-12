package com.nexustools.genericui.ext.gamepad.webview

import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry

/**
 * Bootstrap entry point for `:extensions:game:gamepad:webview`.
 *
 * Registers [GamepadWebViewFeaturePlugin] with [WebViewFeaturePluginRegistry] so desktop
 * `:extensions:ui:webview` workers expose W3C `navigator.getGamepads()`, `Gamepad`,
 * `GamepadButton`, `GamepadEvent`, and `vibrationActuator` backed by [com.nexustools.knode.gamepad.GamepadManager].
 */
object GamepadWebViewExtension {
    fun register() {
        WebViewFeaturePluginRegistry.register(GamepadWebViewFeaturePlugin())
    }
}
