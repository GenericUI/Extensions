package com.nexustools.genericui.ext.webview

/**
 * Persistent HTTP response cache configuration for desktop [WebView] instances backed by
 * `knode:extensions:fetchcache`.
 */
data class WebViewHttpCacheConfig(
    val enabled: Boolean = true,
    val subdirectory: String = DEFAULT_SUBDIRECTORY,
    val maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
    val maxEntryBytes: Long = DEFAULT_MAX_ENTRY_BYTES,
    val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    val heuristicFreshnessPercent: Int = DEFAULT_HEURISTIC_FRESHNESS_PERCENT,
    val maxHeuristicFreshnessSeconds: Long = DEFAULT_MAX_HEURISTIC_FRESHNESS_SECONDS,
    val staleWhileRevalidate: Boolean = true,
    val staleIfError: Boolean = true
) {
    companion object {
        const val DEFAULT_SUBDIRECTORY: String = "webview-http"
        const val DEFAULT_MAX_TOTAL_BYTES: Long = 512L * 1024L * 1024L
        const val DEFAULT_MAX_ENTRY_BYTES: Long = 64L * 1024L * 1024L
        const val DEFAULT_MAX_ENTRIES: Int = 4096
        const val DEFAULT_HEURISTIC_FRESHNESS_PERCENT: Int = 10
        const val DEFAULT_MAX_HEURISTIC_FRESHNESS_SECONDS: Long = 604_800L
    }
}
