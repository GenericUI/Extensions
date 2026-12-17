package com.nexustools.genericui.ext.webview.desktop.engine

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.ext.webview.WebViewHttpCacheConfig
import com.nexustools.genericui.net.GenericUiHttpClient
import com.nexustools.genericui.net.HttpCacheConfig
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.knode.KNode
import com.nexustools.knode.api.KNodeFetchModule
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.events.KNodeAbortController
import com.nexustools.knode.exception.KNodeException
import com.nexustools.knode.fetchcache.FetchCache
import com.nexustools.knode.fetchcache.FetchCacheOptions
import com.nexustools.knode.fetchcache.FetchCacheResponseInfo
import com.nexustools.knode.fetchcache.FetchCacheStats
import com.nexustools.knode.fetchcache.FetchCacheStatus
import com.nexustools.knode.fetchcache.FsFetchCacheStore
import com.nexustools.knode.loop.KNodeEventLoop
import com.nexustools.knode.model.KNodeFetchRequestInit
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.TimeSource

/**
 * Resolves and fetches URLs (`data:`, `blob:`, `file://`, `http://`, `https://`, and relative
 * asset paths resolved against `baseUrl`) using `knode` (`KNode.fs`, `KNode.fetch`, `KNode.http`)
 * with explicit timeouts, subresource deduplication/budgets, and `allowFileAccess` / origin policy enforcement.
 */
class WebResourceLoader(
    var allowFileAccess: Boolean = false,
    var httpCacheConfig: WebViewHttpCacheConfig = WebViewHttpCacheConfig(),
    private val httpCacheDirectoryPath: String = ""
) {
    companion object {
        const val DEFAULT_MAIN_TIMEOUT_MS: Long = 20_000L
        const val DEFAULT_SUBRESOURCE_TIMEOUT_MS: Long = 10_000L
        const val DEFAULT_PAGE_SUBRESOURCE_BUDGET_MS: Long = 45_000L
        const val DEFAULT_CHROME_USER_AGENT: String =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }

    val cookieJar: WebCookieJar = WebCookieJar()
    var defaultUserAgent: String = DEFAULT_CHROME_USER_AGENT

    private val httpStateLock = KNodePlatformLock()
    private val blobRegistry = LinkedHashMap<String, Pair<String, ByteArray>>()
    private val subresourceCache = LinkedHashMap<String, WebResourceResult>()
    private var backingFetchCache: FetchCache? = null
    private var nextBlobId: Long = 1L
    private var subresourceNetworkElapsedMs: Long = 0L
    private var subresourceBudgetMs: Long = DEFAULT_PAGE_SUBRESOURCE_BUDGET_MS
    private var subresourceSessionActive: Boolean = false

    val fetchCacheStats: FetchCacheStats
        get() = httpStateLock.withLock { backingFetchCache?.stats ?: FetchCacheStats() }

    private fun resolveCacheDirectoryPath(): String {
        val explicit = httpCacheDirectoryPath.trim()
        if (explicit.isNotEmpty()) return explicit
        val appName = GenericUI.applicationName.ifBlank { "genericui-webview" }
        return WorkerPlatformServices.createCacheDirectory(appName, httpCacheConfig.subdirectory).directoryPath
    }

    private fun ensureFetchCache(): FetchCache = httpStateLock.withLock {
        val existing = backingFetchCache
        if (existing != null) {
            existing
        } else {
            val created = GenericUiHttpClient.createFetchCache(
                store = FsFetchCacheStore(resolveCacheDirectoryPath()),
                config = HttpCacheConfig(
                    enabled = httpCacheConfig.enabled,
                    subdirectory = httpCacheConfig.subdirectory,
                    maxTotalBytes = httpCacheConfig.maxTotalBytes,
                    maxEntryBytes = httpCacheConfig.maxEntryBytes,
                    maxEntries = httpCacheConfig.maxEntries,
                    heuristicFreshnessPercent = httpCacheConfig.heuristicFreshnessPercent,
                    maxHeuristicFreshnessSeconds = httpCacheConfig.maxHeuristicFreshnessSeconds,
                    staleWhileRevalidate = httpCacheConfig.staleWhileRevalidate,
                    staleIfError = httpCacheConfig.staleIfError
                ),
                upstream = KNode.fetch
            )
            backingFetchCache = created
            created
        }
    }

    suspend fun clearHttpCache() {
        val existing = httpStateLock.withLock {
            subresourceCache.clear()
            backingFetchCache
        }
        if (existing != null) {
            existing.clear()
        } else if (httpCacheConfig.enabled) {
            FsFetchCacheStore(resolveCacheDirectoryPath()).clear()
        }
    }

    var isAbortedProvider: (() -> Boolean)? = null
    var customFetcher: ((rawUrl: String, baseUrl: String?) -> WebResourceResult?)? = null

    fun beginSubresourceSession(budgetMs: Long = DEFAULT_PAGE_SUBRESOURCE_BUDGET_MS) {
        httpStateLock.withLock {
            subresourceCache.clear()
            subresourceBudgetMs = budgetMs.coerceAtLeast(1L)
            subresourceNetworkElapsedMs = 0L
            subresourceSessionActive = true
        }
    }

    fun capRemainingSubresourceBudget(maxRemainingMs: Long) {
        httpStateLock.withLock {
            if (subresourceSessionActive) {
                val allowedTotal = subresourceNetworkElapsedMs + maxRemainingMs.coerceAtLeast(0L)
                if (subresourceBudgetMs > allowedTotal) {
                    subresourceBudgetMs = allowedTotal
                }
            }
        }
    }

    fun endSubresourceSession() {
        httpStateLock.withLock {
            subresourceSessionActive = false
            subresourceNetworkElapsedMs = 0L
            subresourceCache.clear()
        }
    }

    fun getCachedSubresourceOrNull(rawUrl: String, baseUrl: String? = null): WebResourceResult? {
        val resolved = resolveUrl(rawUrl, baseUrl)
        return httpStateLock.withLock {
            if (subresourceSessionActive) subresourceCache[resolved] else null
        }
    }

    fun cacheSubresourceResult(resolvedUrl: String, result: WebResourceResult) {
        httpStateLock.withLock {
            if (subresourceSessionActive) {
                subresourceCache[resolvedUrl] = result
            }
        }
    }

    fun registerBlob(mimeType: String, bytes: ByteArray): String {
        val id = nextBlobId++
        val url = "blob:null/$id"
        blobRegistry[url] = (mimeType.ifBlank { "application/octet-stream" } to bytes.copyOf())
        return url
    }

    fun revokeBlob(url: String) {
        blobRegistry.remove(url)
    }

    fun resolveUrl(rawUrl: String, baseUrl: String?): String {
        val target = rawUrl.trim()
        if (target.isEmpty()) return baseUrl ?: "about:blank"
        if (target.startsWith("data:", ignoreCase = true) ||
            target.startsWith("blob:", ignoreCase = true) ||
            target.startsWith("http://", ignoreCase = true) ||
            target.startsWith("https://", ignoreCase = true) ||
            target.startsWith("file://", ignoreCase = true) ||
            target.startsWith("about:", ignoreCase = true)
        ) {
            return target
        }
        if (hasExplicitNonFileScheme(target)) {
            return target
        }

        val cleanBase = baseUrl?.trim()?.takeIf { it.isNotEmpty() && !it.startsWith("about:", ignoreCase = true) }
        if (cleanBase != null) {
            if (cleanBase.startsWith("http://", ignoreCase = true) ||
                cleanBase.startsWith("https://", ignoreCase = true) ||
                cleanBase.startsWith("file://", ignoreCase = true)
            ) {
                return resolveRelativeUri(target, cleanBase)
            }
            // Local filesystem directory or file path base
            val normalizedBase = cleanBase.replace('\\', '/')
            val baseDir = if (normalizedBase.endsWith("/")) normalizedBase.dropLast(1)
            else if (normalizedBase.substringAfterLast('/').contains('.')) normalizedBase.substringBeforeLast('/', "")
            else normalizedBase
            val cleanTarget = target.replace('\\', '/').trimStart('/')
            return if (baseDir.isEmpty()) cleanTarget else normalizePosixSegments("$baseDir/$cleanTarget")
        }
        return target
    }

    /**
     * Fetches a page subresource (`<script src>`, `<link rel="stylesheet">`, `@import`, `<img>`,
     * `<track>`, `<iframe>`) with URL deduplication, per-resource timeout, total page network budget,
     * cooperative abort checks, and safe error results without throwing exceptions.
     */
    fun loadSubresourceSync(
        rawUrl: String,
        baseUrl: String? = null,
        timeoutMs: Long = DEFAULT_SUBRESOURCE_TIMEOUT_MS
    ): WebResourceResult {
        val resolved = resolveUrl(rawUrl, baseUrl)
        if (isAbortedProvider?.invoke() == true) {
            return WebResourceResult(resolved, 499, "Loading Aborted", "text/plain")
        }
        val cachedHit = httpStateLock.withLock {
            if (subresourceSessionActive) subresourceCache[resolved] else null
        }
        if (cachedHit != null) return cachedHit
        val sessionActive = httpStateLock.withLock { subresourceSessionActive }
        val isNetwork = resolved.startsWith("http://", ignoreCase = true) ||
            resolved.startsWith("https://", ignoreCase = true)
        val effectiveTimeout = if (isNetwork && sessionActive) {
            val remaining = httpStateLock.withLock { subresourceBudgetMs - subresourceNetworkElapsedMs }
            if (remaining <= 0L) {
                val exhausted = WebResourceResult(
                    url = resolved,
                    status = 408,
                    statusText = "Page Subresource Budget Exhausted",
                    mimeType = "text/plain"
                )
                httpStateLock.withLock {
                    if (subresourceSessionActive) subresourceCache[resolved] = exhausted
                }
                return exhausted
            }
            minOf(timeoutMs.coerceAtLeast(1L), remaining).coerceAtLeast(1L)
        } else {
            timeoutMs.coerceAtLeast(1L)
        }

        val fetchStart = if (isNetwork && sessionActive) TimeSource.Monotonic.markNow() else null
        val result = try {
            loadSync(
                rawUrl = resolved,
                baseUrl = baseUrl,
                timeoutMs = effectiveTimeout
            )
        } catch (t: Throwable) {
            WebResourceResult(
                url = resolved,
                status = 504,
                statusText = t.message ?: t::class.simpleName ?: "Subresource Fetch Error",
                mimeType = "text/plain"
            )
        } finally {
            if (fetchStart != null) {
                val elapsed = fetchStart.elapsedNow().inWholeMilliseconds
                httpStateLock.withLock {
                    subresourceNetworkElapsedMs += elapsed
                }
            }
        }
        httpStateLock.withLock {
            if (subresourceSessionActive) {
                subresourceCache[resolved] = result
            }
        }
        return result
    }

    internal fun ingestResponseHeaders(
        finalUrl: String,
        entries: Iterable<Pair<String, String>>
    ): LinkedHashMap<String, String> {
        val headerMap = LinkedHashMap<String, String>()
        for ((k, v) in entries) {
            val lowerKey = k.lowercase()
            if (lowerKey == "set-cookie") {
                httpStateLock.withLock {
                    cookieJar.storeFromSetCookieHeader(finalUrl, v)
                }
                val existing = headerMap["set-cookie"]
                headerMap["set-cookie"] = if (existing == null) v else "$existing, $v"
            } else {
                headerMap[lowerKey] = v
            }
        }
        return headerMap
    }

    private fun normalizeResponseHeadersWithoutCookieIngest(
        rawHeaders: List<Pair<String, String>>
    ): Map<String, String> {
        val headerMap = LinkedHashMap<String, String>(rawHeaders.size)
        for ((k, v) in rawHeaders) {
            val lowerKey = k.lowercase()
            if (lowerKey == "set-cookie") {
                val existing = headerMap["set-cookie"]
                headerMap["set-cookie"] = if (existing == null) v else "$existing, $v"
            } else {
                headerMap[lowerKey] = v
            }
        }
        return headerMap
    }

    fun loadSync(
        rawUrl: String,
        baseUrl: String? = null,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        bodyBytes: ByteArray? = null,
        timeoutMs: Long = DEFAULT_MAIN_TIMEOUT_MS
    ): WebResourceResult {
        val resolved = resolveUrl(rawUrl, baseUrl)

        if (isAbortedProvider?.invoke() == true) {
            return WebResourceResult(resolved, 499, "Loading Aborted", "text/plain")
        }

        customFetcher?.invoke(resolved, baseUrl)?.let { return it }

        if (DataUrlCodec.isDataUrl(resolved)) {
            val bytes = DataUrlCodec.decodeBytes(resolved)
                ?: return WebResourceResult(resolved, 400, "Bad Data URL", "text/plain")
            val mime = DataUrlCodec.extractMimeType(resolved) ?: "text/plain"
            return WebResourceResult(
                url = resolved,
                status = 200,
                statusText = "OK",
                mimeType = mime,
                headers = mapOf("content-type" to mime),
                bytes = bytes
            )
        }

        if (resolved.startsWith("blob:", ignoreCase = true)) {
            val entry = blobRegistry[resolved]
                ?: return WebResourceResult(resolved, 404, "Not Found", "text/plain")
            return WebResourceResult(
                url = resolved,
                status = 200,
                statusText = "OK",
                mimeType = entry.first,
                headers = mapOf("content-type" to entry.first),
                bytes = entry.second.copyOf()
            )
        }

        if (resolved.startsWith("about:", ignoreCase = true)) {
            return WebResourceResult(resolved, 200, "OK", "text/html", bytes = ByteArray(0))
        }

        if (hasExplicitNonFileScheme(resolved) &&
            !resolved.startsWith("http://", ignoreCase = true) &&
            !resolved.startsWith("https://", ignoreCase = true) &&
            !resolved.startsWith("file://", ignoreCase = true)
        ) {
            return WebResourceResult(resolved, 400, "Unsupported URI Scheme", "text/plain")
        }

        if (resolved.startsWith("http://", ignoreCase = true) || resolved.startsWith("https://", ignoreCase = true)) {
            ensureKNodeIoProvidersRegistered()
            val effectiveTimeoutMs = timeoutMs.coerceAtLeast(1L)
            val loop = KNodeEventLoop()
            val abortController = KNodeAbortController()
            var responseResult: WebResourceResult? = null
            var requestError: Throwable? = null
            var timedOut = false
            val upperMethod = method.trim().uppercase().ifEmpty { "GET" }
            val requestHeaders = LinkedHashMap<String, String>(headers.size + 4).apply {
                putAll(headers)
                if (keys.none { it.equals("user-agent", ignoreCase = true) } && defaultUserAgent.isNotBlank()) {
                    put("user-agent", defaultUserAgent)
                }
                if (keys.none { it.equals("accept-encoding", ignoreCase = true) }) {
                    put("accept-encoding", "gzip, deflate")
                }
                val jarCookie = httpStateLock.withLock { cookieJar.cookieHeaderForUrl(resolved) }
                if (jarCookie.isNotEmpty()) {
                    val existingCookieKey = keys.firstOrNull { it.equals("cookie", ignoreCase = true) }
                    val existingVal = existingCookieKey?.let { get(it) }?.trim().orEmpty()
                    put(existingCookieKey ?: "cookie", if (existingVal.isEmpty()) jarCookie else "$existingVal; $jarCookie")
                }
            }

            val fetchModule: KNodeFetchModule = if (httpCacheConfig.enabled) ensureFetchCache() else KNode.fetch
            loop.withCurrent {
                val timeoutHandle = loop.setTimeout(effectiveTimeoutMs) {
                    timedOut = true
                    abortController.abort(KNodeException("HTTP request timed out after ${effectiveTimeoutMs}ms", code = "ETIMEDOUT"))
                    loop.stop(0)
                }
                val effectiveBodyBytes = bodyBytes ?: if (upperMethod == "POST" || upperMethod == "PUT" || upperMethod == "PATCH") {
                    ByteArray(0)
                } else {
                    null
                }
                val init = KNodeFetchRequestInit(
                    method = upperMethod,
                    headers = requestHeaders,
                    body = effectiveBodyBytes?.let { KNodeBuffer.wrap(it) },
                    redirect = "follow",
                    signal = abortController.signal
                )
                fetchModule.fetch(resolved, init).thenCompose { resp ->
                    resp.bytes().then { buf ->
                        val finalUrl = resp.url.ifBlank { resolved }
                        val cacheStatus = (resp as? FetchCacheResponseInfo)?.cacheStatus ?: FetchCacheStatus.BYPASS
                        val rawEntries = resp.headers.entries().map { (k, v) -> k to v }
                        val headerMap = if (cacheStatus == FetchCacheStatus.MISS ||
                            cacheStatus == FetchCacheStatus.REVALIDATED ||
                            cacheStatus == FetchCacheStatus.BYPASS
                        ) {
                            ingestResponseHeaders(finalUrl, rawEntries)
                        } else {
                            normalizeResponseHeadersWithoutCookieIngest(rawEntries)
                        }
                        val ct = resp.headers.get("content-type") ?: DataUrlCodec.guessMimeType(resolved)
                        val decodedBytes = decodeCompressedBytesIfNeeded(
                            rawBytes = buf.toByteArray(),
                            contentEncoding = headerMap["content-encoding"]
                        )
                        responseResult = WebResourceResult(
                            url = finalUrl,
                            status = resp.status,
                            statusText = resp.statusText.ifBlank { if (resp.ok) "OK" else "HTTP ${resp.status}" },
                            mimeType = ct,
                            headers = headerMap,
                            bytes = decodedBytes
                        )
                        timeoutHandle.cancel()
                        loop.stop(0)
                    }
                }.catchError { err ->
                    requestError = err
                    timeoutHandle.cancel()
                    loop.stop(0)
                }
            }
            loop.run()
            if (timedOut) {
                throw IllegalStateException("HTTP request timed out after ${effectiveTimeoutMs}ms: $resolved")
            }
            requestError?.let { err ->
                throw IllegalStateException("HTTP request failed for $resolved: ${err.message ?: err::class.simpleName}", err)
            }
            return responseResult ?: throw IllegalStateException("HTTP request completed without response: $resolved")
        }

        // Local file resolution (file:// URI or relative/local asset path)
        val localPath = fileUrlToLocalPath(resolved)
        val sameBaseLocal = baseUrl != null && !baseUrl.startsWith("http://", ignoreCase = true) && !baseUrl.startsWith("https://", ignoreCase = true)
        if (!allowFileAccess && !sameBaseLocal) {
            return WebResourceResult(resolved, 403, "File Access Disallowed", "text/plain")
        }

        val bytes = readLocalFileBytesOrNull(localPath)
            ?: return WebResourceResult(resolved, 404, "Not Found", "text/plain")

        val mime = DataUrlCodec.guessMimeType(localPath)
        return WebResourceResult(
            url = resolved,
            status = 200,
            statusText = "OK",
            mimeType = mime,
            headers = mapOf("content-type" to mime),
            bytes = bytes
        )
    }

    fun resolveLocalFilePathIfAccessible(rawUrl: String, baseUrl: String?): String? {
        val resolved = resolveUrl(rawUrl, baseUrl)
        if (DataUrlCodec.isDataUrl(resolved) ||
            resolved.startsWith("http://", ignoreCase = true) ||
            resolved.startsWith("https://", ignoreCase = true) ||
            resolved.startsWith("blob:", ignoreCase = true)
        ) {
            return null
        }
        val path = fileUrlToLocalPath(resolved)
        ensureKNodeIoProvidersRegistered()
        val exists = try {
            KNode.fs.existsSync(path)
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            false
        }
        return if (exists) path else null
    }

    private fun readLocalFileBytesOrNull(localPath: String): ByteArray? {
        ensureKNodeIoProvidersRegistered()
        return try {
            val fs = KNode.fs
            if (!fs.existsSync(localPath)) return null
            if (fs.statSync(localPath).isDirectory) return null
            fs.readFileSync(localPath).toByteArray()
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            println("[GenericUI WebView] Local resource read error '$localPath': ${t.message}")
            null
        }
    }

    private fun decodeCompressedBytesIfNeeded(rawBytes: ByteArray, contentEncoding: String?): ByteArray {
        val enc = contentEncoding?.trim()?.lowercase().orEmpty()
        if (enc.isEmpty() || rawBytes.size < 2) return rawBytes
        return try {
            when {
                enc.contains("gzip") && rawBytes[0] == 0x1f.toByte() && rawBytes[1] == 0x8b.toByte() ->
                    KNode.zlib.gunzipSync(KNodeBuffer.wrap(rawBytes)).toByteArray()
                enc.contains("deflate") && rawBytes[0] == 0x78.toByte() ->
                    KNode.zlib.inflateSync(KNodeBuffer.wrap(rawBytes)).toByteArray()
                else -> rawBytes
            }
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            println("[GenericUI WebView] Failed to decompress '$enc' response body: ${t.message}")
            rawBytes
        }
    }

    private fun ensureKNodeIoProvidersRegistered() {
        WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    }

    private fun fileUrlToLocalPath(urlOrPath: String): String {
        if (!urlOrPath.startsWith("file://", ignoreCase = true)) {
            return urlOrPath.substringBefore('?').substringBefore('#')
        }
        var rest = urlOrPath.substring(7).substringBefore('?').substringBefore('#')
        if (rest.startsWith("localhost/", ignoreCase = true)) {
            rest = rest.substring("localhost".length)
        }
        // Handle Windows file:///C:/... -> C:/...
        if (rest.length >= 3 && rest[0] == '/' && rest[2] == ':') {
            rest = rest.substring(1)
        }
        return decodePercentSimple(rest)
    }

    private fun resolveRelativeUri(target: String, base: String): String {
        val schemeEnd = base.indexOf("://")
        val scheme = base.substring(0, schemeEnd)
        val afterScheme = base.substring(schemeEnd + 3)
        val slashIdx = afterScheme.indexOf('/')
        val queryIdx = afterScheme.indexOf('?')
        val fragIdx = afterScheme.indexOf('#')
        val authorityEnd = listOf(slashIdx, queryIdx, fragIdx).filter { it >= 0 }.minOrNull() ?: afterScheme.length
        val authority = afterScheme.substring(0, authorityEnd)
        val basePath = if (slashIdx in 0 until authorityEnd + 1) {
            afterScheme.substring(slashIdx).substringBefore('?').substringBefore('#')
        } else {
            "/"
        }

        if (target.startsWith("//")) return "$scheme:$target"
        if (target.startsWith("/")) return "$scheme://$authority${normalizePosixSegments(target)}"
        if (target.startsWith("?") || target.startsWith("#")) {
            return "${base.substringBefore('#').substringBefore('?')}$target"
        }

        val dir = basePath.substringBeforeLast('/', "")
        val combined = if (dir.isEmpty()) "/$target" else "$dir/$target"
        return "$scheme://$authority${normalizePosixSegments(combined)}"
    }

    private fun hasExplicitNonFileScheme(uri: String): Boolean {
        val colon = uri.indexOf(':')
        if (colon <= 0) return false
        // Ignore Windows drive letters like C:\foo or C:/foo
        if (colon == 1 && uri[0].isLetter()) return false
        val first = uri[0]
        if (!first.isLetter()) return false
        for (i in 1 until colon) {
            val ch = uri[i]
            if (!ch.isLetterOrDigit() && ch != '+' && ch != '-' && ch != '.') {
                return false
            }
        }
        return true
    }

    private fun normalizePosixSegments(rawPath: String): String {
        val qIdx = rawPath.indexOf('?')
        val query = if (qIdx >= 0) rawPath.substring(qIdx) else ""
        val clean = if (qIdx >= 0) rawPath.substring(0, qIdx) else rawPath
        val leadingSlash = clean.startsWith('/')
        val drivePrefix = if (!leadingSlash && clean.length >= 2 && clean[1] == ':') clean.substring(0, 2) else ""
        val pathBody = if (drivePrefix.isNotEmpty()) clean.substring(2) else clean

        val stack = ArrayList<String>()
        for (seg in pathBody.split('/')) {
            when {
                seg.isEmpty() || seg == "." -> Unit
                seg == ".." -> if (stack.isNotEmpty() && stack.last() != "..") stack.removeAt(stack.lastIndex)
                else -> stack.add(seg)
            }
        }
        val joined = stack.joinToString("/")
        return when {
            drivePrefix.isNotEmpty() -> "$drivePrefix/$joined$query"
            leadingSlash -> "/$joined$query"
            else -> "$joined$query"
        }
    }

    private fun decodePercentSimple(s: String): String {
        if ('%' !in s) return s
        val bytes = ArrayList<Byte>(s.length)
        var i = 0
        while (i < s.length) {
            if (s[i] == '%' && i + 2 < s.length) {
                val hex = s.substring(i + 1, i + 3).toIntOrNull(16)
                if (hex != null) {
                    bytes.add(hex.toByte())
                    i += 3
                    continue
                }
            }
            for (b in s[i].toString().encodeToByteArray()) {
                bytes.add(b)
            }
            i++
        }
        return bytes.toByteArray().decodeToString()
    }
}
