package com.nexustools.genericui.ext.webview.bluetooth

import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry

/**
 * Bootstrap entry point for `:extensions:ui:webview:bluetooth`.
 *
 * Registers [BluetoothWebViewFeaturePlugin] with [WebViewFeaturePluginRegistry] so desktop
 * `:extensions:ui:webview` workers expose W3C `navigator.bluetooth`, `Bluetooth`,
 * `BluetoothDevice`, `BluetoothRemoteGATTServer`, `BluetoothRemoteGATTService`,
 * `BluetoothRemoteGATTCharacteristic`, `BluetoothRemoteGATTDescriptor`, and
 * `BluetoothCharacteristicProperties` backed by [com.nexustools.knode.bluetooth.BluetoothManager].
 */
object BluetoothWebViewExtension {
    fun register() {
        WebViewFeaturePluginRegistry.register(BluetoothWebViewFeaturePlugin())
    }
}
