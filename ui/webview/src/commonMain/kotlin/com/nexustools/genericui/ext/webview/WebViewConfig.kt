package com.nexustools.genericui.ext.webview

import com.nexustools.genericui.enums.ui.ThemeMode

/**
 * Configuration options for a [WebView] instance in `:extensions:webview`.
 *
 * When [themeMode] is `null` (default), the WebView inherits and dynamically tracks the hosting
 * GenericUI [com.nexustools.genericui.component.shell.Application]'s theme mode (including
 * [ThemeMode.AUTO] live OS dark/light switches).
 */
data class WebViewConfig(
    val enableJavaScript: Boolean = true,
    val domStorageEnabled: Boolean = true,
    val enableDevTools: Boolean = false,
    val userAgentOverride: String? = null,
    val allowFileAccess: Boolean = false,
    val capabilities: WebViewCapabilities = WebViewCapabilities(),
    val initialViewportWidth: Int = 1024,
    val initialViewportHeight: Int = 768,
    val themeMode: ThemeMode? = null,
    val httpCache: WebViewHttpCacheConfig = WebViewHttpCacheConfig(),
    val profileDirectory: String? = null,
    val persistCookies: Boolean = true
)
