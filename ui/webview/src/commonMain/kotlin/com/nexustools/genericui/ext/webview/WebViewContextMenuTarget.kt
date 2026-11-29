package com.nexustools.genericui.ext.webview

/**
 * Hit-test metadata captured at a page coordinate for WebView context menus and element inspection.
 */
data class WebViewContextMenuTarget(
    val nodeId: Int = 0,
    val linkUrl: String? = null,
    val imageUrl: String? = null,
    val selectedText: String? = null,
    val isEditable: Boolean = false,
    val tagName: String = "",
    val selector: String = "",
    val x: Float = 0f,
    val y: Float = 0f
)
