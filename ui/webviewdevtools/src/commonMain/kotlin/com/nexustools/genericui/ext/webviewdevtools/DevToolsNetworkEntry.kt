package com.nexustools.genericui.ext.webviewdevtools

/**
 * Captured HTTP/fetch/XHR/document/subresource network record for the DevTools Network waterfall.
 */
data class DevToolsNetworkEntry(
    val requestId: String,
    val url: String,
    val method: String = "GET",
    val resourceType: String = "Document",
    val status: Int = 0,
    val statusText: String = "",
    val mimeType: String = "",
    val requestHeaders: Map<String, String> = emptyMap(),
    val responseHeaders: Map<String, String> = emptyMap(),
    val responseBody: String = "",
    val encodedDataLength: Long = 0L,
    val fromDiskCache: Boolean = false,
    val fromMemoryCache: Boolean = false,
    val dnsMs: Double = 0.0,
    val connectMs: Double = 0.0,
    val tlsMs: Double = 0.0,
    val ttfbMs: Double = 0.0,
    val downloadMs: Double = 0.0,
    val totalMs: Double = 0.0,
    val failed: Boolean = false,
    val errorText: String = ""
) {
    fun cacheLabel(): String = when {
        fromMemoryCache -> "memory cache"
        fromDiskCache -> "disk cache"
        else -> "network"
    }
}
