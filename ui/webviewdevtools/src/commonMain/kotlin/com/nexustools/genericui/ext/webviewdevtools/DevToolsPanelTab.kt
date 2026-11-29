package com.nexustools.genericui.ext.webviewdevtools

/**
 * Built-in inspector panels hosted by [WebViewDevToolsFragment].
 */
enum class DevToolsPanelTab(val title: String) {
    ELEMENTS("Elements"),
    CONSOLE("Console"),
    NETWORK("Network"),
    SOURCES("Sources"),
    APPLICATION("Application"),
    PERFORMANCE("Performance")
}
