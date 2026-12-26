package com.nexustools.genericui.ext.webview.desktop.engine

import com.nexustools.genericui.ext.webview.desktop.engine.WebViewKNodeBootstrap
import com.nexustools.knode.KNode
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.codecs.BinaryJson
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.model.KNodeFsMkdirOptions
import com.nexustools.njs.runtime.currentTimeMillis
import kotlin.coroutines.cancellation.CancellationException

/**
 * RFC 6265 HTTP Cookie Jar shared between [WebResourceLoader] HTTP/HTTPS requests and
 * DOM `document.cookie` scripts.
 *
 * Enforces host-only vs. domain suffix matching, path-prefix matching, `Secure` transport
 * checks, `HttpOnly` visibility to `document.cookie`, and `Expires` / `Max-Age` eviction.
 * Optionally persists cookies atomically to `<profileDir>/cookies.btf1` using `KNode.fs`
 * and `BinaryJson` with `mtimeMs` cross-worker reload/merge.
 */
class WebCookieJar(
    private val nowMillisProvider: () -> Long = { currentTimeMillis() },
    private val persistencePath: String? = null
) {
    private data class CookieEntry(
        val name: String,
        var value: String,
        val domain: String,
        val hostOnly: Boolean,
        val path: String,
        val secure: Boolean,
        val httpOnly: Boolean,
        val sameSite: String?,
        val expiresAtMs: Long?,
        val createdAtSeq: Long
    )

    private val entries = ArrayList<CookieEntry>()
    private var nextSeq: Long = 1L
    private var activePersistencePath: String? = persistencePath?.trim()?.takeIf { it.isNotEmpty() }
    private var lastLoadedMtimeMs: Double = -1.0
    private var tmpWriteSeq: Long = 1L

    init {
        if (activePersistencePath != null) {
            WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
            reloadFromDiskIfNewer()
        }
    }

    fun configurePersistence(profileDirectory: String?, persistCookies: Boolean = true) {
        if (!persistCookies || profileDirectory.isNullOrBlank()) {
            activePersistencePath = null
            lastLoadedMtimeMs = -1.0
            return
        }
        WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
        val normalized = profileDirectory.trim().trimEnd('/', '\\')
        val newPath = "$normalized/cookies.btf1"
        if (newPath != activePersistencePath) {
            activePersistencePath = newPath
            lastLoadedMtimeMs = -1.0
            reloadFromDiskIfNewer()
        }
    }

    fun clear() {
        entries.clear()
        persistToDisk()
    }

    fun size(): Int {
        reloadFromDiskIfNewer()
        pruneExpired(nowMillisProvider())
        return entries.size
    }

    fun serializeToBinaryValue(): BinaryValue {
        val now = nowMillisProvider()
        pruneExpired(now)
        val arr = entries.map { entry ->
            BinaryValue.ofObject(
                linkedMapOf(
                    "name" to BinaryValue.ofString(entry.name),
                    "value" to BinaryValue.ofString(entry.value),
                    "domain" to BinaryValue.ofString(entry.domain),
                    "hostOnly" to BinaryValue.ofBoolean(entry.hostOnly),
                    "path" to BinaryValue.ofString(entry.path),
                    "secure" to BinaryValue.ofBoolean(entry.secure),
                    "httpOnly" to BinaryValue.ofBoolean(entry.httpOnly),
                    "sameSite" to if (entry.sameSite != null) BinaryValue.ofString(entry.sameSite) else BinaryValue.Null,
                    "expiresAtMs" to if (entry.expiresAtMs != null) BinaryValue.ofLong(entry.expiresAtMs) else BinaryValue.Null,
                    "createdAtSeq" to BinaryValue.ofLong(entry.createdAtSeq)
                )
            )
        }
        return BinaryValue.ofObject(mapOf("cookies" to BinaryValue.ofArray(arr)))
    }

    fun mergeFromBinaryValue(value: BinaryValue) {
        val items = value["cookies"]?.takeIf { it.isArray }?.arrayElements ?: return
        val now = nowMillisProvider()
        for (item in items) {
            val name = item["name"]?.asString()?.takeIf { it.isNotEmpty() } ?: continue
            val cookieVal = item["value"]?.asString().orEmpty()
            val domain = item["domain"]?.asString()?.takeIf { it.isNotEmpty() } ?: continue
            val hostOnly = item["hostOnly"]?.asBoolean() ?: true
            val path = item["path"]?.asString()?.takeIf { it.startsWith("/") } ?: "/"
            val secure = item["secure"]?.asBoolean() ?: false
            val httpOnly = item["httpOnly"]?.asBoolean() ?: false
            val sameSite = item["sameSite"]?.asString()?.takeIf { it.isNotEmpty() }
            val expiresAtMs = item["expiresAtMs"]?.asLong()
            val seq = item["createdAtSeq"]?.asLong() ?: nextSeq++
            if (seq >= nextSeq) nextSeq = seq + 1L
            if (expiresAtMs != null && expiresAtMs <= now) continue
            val existingIdx = entries.indexOfFirst {
                it.name == name && it.domain == domain && it.path == path && it.hostOnly == hostOnly
            }
            val merged = CookieEntry(
                name = name,
                value = cookieVal,
                domain = domain,
                hostOnly = hostOnly,
                path = path,
                secure = secure,
                httpOnly = httpOnly,
                sameSite = sameSite,
                expiresAtMs = expiresAtMs,
                createdAtSeq = if (existingIdx >= 0) entries[existingIdx].createdAtSeq else seq
            )
            if (existingIdx >= 0) {
                entries[existingIdx] = merged
            } else {
                entries.add(merged)
            }
        }
    }

    fun reloadFromDiskIfNewer() {
        val path = activePersistencePath ?: return
        try {
            if (!KNode.fs.existsSync(path)) return
            val stat = KNode.fs.statSync(path)
            if (stat.mtimeMs <= lastLoadedMtimeMs) return
            val buf = KNode.fs.readFileSync(path)
            val decoded = BinaryJson.decodeValueOrNull(buf.toByteArray()) ?: return
            mergeFromBinaryValue(decoded)
            lastLoadedMtimeMs = stat.mtimeMs
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            // Keep in-memory cookies intact on transient read error
        }
    }

    fun persistToDisk() {
        val path = activePersistencePath ?: return
        try {
            val slashIdx = path.lastIndexOfAny(charArrayOf('/', '\\'))
            if (slashIdx > 0) {
                val dir = path.substring(0, slashIdx)
                if (!KNode.fs.existsSync(dir)) {
                    KNode.fs.mkdirSync(dir, KNodeFsMkdirOptions(recursive = true))
                }
            }
            val encoded = BinaryJson.encode(serializeToBinaryValue())
            val tmpPath = "$path.tmp.${tmpWriteSeq++}"
            KNode.fs.writeFileSync(tmpPath, KNodeBuffer.from(encoded))
            KNode.fs.renameSync(tmpPath, path)
            lastLoadedMtimeMs = KNode.fs.statSync(path).mtimeMs
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            // Ignore write errors in sandboxed/read-only environments
        }
    }

    /**
     * Parses a raw `Set-Cookie` header value (or comma-joined multiple `Set-Cookie` values)
     * received for [requestUrl] and updates the jar per RFC 6265.
     */
    fun storeFromSetCookieHeader(requestUrl: String, rawHeader: String) {
        if (rawHeader.isBlank()) return
        reloadFromDiskIfNewer()
        for (single in splitSetCookieHeaders(rawHeader)) {
            storeSingleCookie(requestUrl, single, fromHttpHeader = true)
        }
        persistToDisk()
    }

    /**
     * Applies a JS `document.cookie = "..."` assignment scoped to [documentUrl].
     * Per RFC 6265 §5.3, `HttpOnly` cookies cannot be created or overwritten by non-HTTP APIs.
     */
    fun setDocumentCookie(documentUrl: String, assignment: String) {
        if (assignment.isBlank()) return
        reloadFromDiskIfNewer()
        storeSingleCookie(documentUrl, assignment, fromHttpHeader = false)
        persistToDisk()
    }

    /**
     * Formats the HTTP `Cookie` request header for [requestUrl], or `""` if no cookies match.
     */
    fun cookieHeaderForUrl(requestUrl: String, isCrossSite: Boolean = false): String =
        formatMatchingCookies(requestUrl, includeHttpOnly = true, isCrossSite = isCrossSite)

    /**
     * Formats non-`HttpOnly` cookies visible to `document.cookie` for [documentUrl].
     */
    fun documentCookieString(documentUrl: String): String =
        formatMatchingCookies(documentUrl, includeHttpOnly = false, isCrossSite = false)

    private fun formatMatchingCookies(
        url: String,
        includeHttpOnly: Boolean,
        isCrossSite: Boolean
    ): String {
        reloadFromDiskIfNewer()
        val parts = parseUrl(url) ?: return ""
        val now = nowMillisProvider()
        pruneExpired(now)
        val matched = entries.filter { entry ->
            if (!includeHttpOnly && entry.httpOnly) return@filter false
            if (entry.secure && !parts.isSecure) return@filter false
            if (!domainMatches(parts.host, entry.domain, entry.hostOnly)) return@filter false
            if (!pathMatches(parts.path, entry.path)) return@filter false
            if (isCrossSite && entry.sameSite == "strict") return@filter false
            true
        }.sortedWith(
            compareByDescending<CookieEntry> { it.path.length }
                .thenBy { it.createdAtSeq }
        )
        return matched.joinToString("; ") { "${it.name}=${it.value}" }
    }

    private fun storeSingleCookie(url: String, rawSetCookie: String, fromHttpHeader: Boolean) {
        val parts = parseUrl(url) ?: return
        val segments = rawSetCookie.split(';')
        val nv = segments.firstOrNull()?.trim().orEmpty()
        val eqIdx = nv.indexOf('=')
        if (eqIdx <= 0) return
        val name = nv.substring(0, eqIdx).trim()
        val value = nv.substring(eqIdx + 1).trim()
        if (name.isEmpty()) return

        var attrDomain: String? = null
        var attrPath: String? = null
        var expiresAtMs: Long? = null
        var hasMaxAge = false
        var secure = false
        var httpOnly = false
        var sameSite: String? = null

        for (i in 1 until segments.size) {
            val seg = segments[i].trim()
            if (seg.isEmpty()) continue
            val aEq = seg.indexOf('=')
            val attrName = (if (aEq >= 0) seg.substring(0, aEq) else seg).trim().lowercase()
            val attrVal = if (aEq >= 0) seg.substring(aEq + 1).trim() else ""
            when (attrName) {
                "domain" -> attrDomain = attrVal.trimStart('.').lowercase().takeIf { it.isNotEmpty() }
                "path" -> attrPath = if (attrVal.startsWith("/")) attrVal else null
                "max-age" -> {
                    val secs = attrVal.toLongOrNull()
                    if (secs != null) {
                        hasMaxAge = true
                        expiresAtMs = if (secs <= 0L) 0L else nowMillisProvider() + secs * 1000L
                    }
                }
                "expires" -> {
                    if (!hasMaxAge) {
                        parseHttpDateEpochMs(attrVal)?.let { expiresAtMs = it }
                    }
                }
                "secure" -> secure = true
                "httponly" -> httpOnly = true
                "samesite" -> sameSite = attrVal.lowercase()
            }
        }

        if (!fromHttpHeader && httpOnly) {
            return
        }

        val hostOnly: Boolean
        val effectiveDomain: String
        if (attrDomain == null) {
            hostOnly = true
            effectiveDomain = parts.host
        } else {
            if (!domainMatches(parts.host, attrDomain, hostOnly = false)) return
            // Reject trivial single-label TLD cookies unless exact host match (e.g. localhost)
            if (!attrDomain.contains('.') && attrDomain != parts.host) return
            hostOnly = false
            effectiveDomain = attrDomain
        }

        val effectivePath = attrPath ?: defaultCookiePath(parts.path)
        val now = nowMillisProvider()

        if (!fromHttpHeader && entries.any {
                it.httpOnly &&
                    it.name == name &&
                    domainMatches(parts.host, it.domain, it.hostOnly) &&
                    pathMatches(effectivePath, it.path)
            }
        ) {
            return
        }

        val existingIdx = entries.indexOfFirst {
            it.name == name && it.domain == effectiveDomain && it.path == effectivePath && it.hostOnly == hostOnly
        }
        if (existingIdx >= 0 && !fromHttpHeader && entries[existingIdx].httpOnly) {
            return
        }

        if (expiresAtMs != null && expiresAtMs <= now) {
            if (existingIdx >= 0) {
                entries.removeAt(existingIdx)
            }
            return
        }

        if (existingIdx >= 0) {
            val prev = entries[existingIdx]
            entries[existingIdx] = CookieEntry(
                name = name,
                value = value,
                domain = effectiveDomain,
                hostOnly = hostOnly,
                path = effectivePath,
                secure = secure,
                httpOnly = httpOnly,
                sameSite = sameSite,
                expiresAtMs = expiresAtMs,
                createdAtSeq = prev.createdAtSeq
            )
        } else {
            entries.add(
                CookieEntry(
                    name = name,
                    value = value,
                    domain = effectiveDomain,
                    hostOnly = hostOnly,
                    path = effectivePath,
                    secure = secure,
                    httpOnly = httpOnly,
                    sameSite = sameSite,
                    expiresAtMs = expiresAtMs,
                    createdAtSeq = nextSeq++
                )
            )
        }
    }

    private fun pruneExpired(nowMs: Long) {
        entries.removeAll { it.expiresAtMs != null && it.expiresAtMs <= nowMs }
    }

    private data class ParsedCookieUrl(
        val isSecure: Boolean,
        val host: String,
        val path: String
    )

    private fun parseUrl(rawUrl: String): ParsedCookieUrl? {
        val schemeIdx = rawUrl.indexOf("://")
        if (schemeIdx <= 0) return null
        val scheme = rawUrl.substring(0, schemeIdx).lowercase()
        if (scheme != "http" && scheme != "https") return null
        val afterScheme = rawUrl.substring(schemeIdx + 3)
        val slashIdx = afterScheme.indexOf('/')
        val queryIdx = afterScheme.indexOf('?')
        val fragIdx = afterScheme.indexOf('#')
        val authEnd = listOf(slashIdx, queryIdx, fragIdx).filter { it >= 0 }.minOrNull() ?: afterScheme.length
        val authority = afterScheme.substring(0, authEnd).substringAfter('@')
        val host = if (authority.startsWith('[')) {
            authority.substringAfter('[').substringBefore(']').lowercase()
        } else {
            authority.substringBefore(':').lowercase()
        }
        if (host.isEmpty()) return null
        val rawPath = if (slashIdx >= 0) {
            val endP = listOf(queryIdx, fragIdx).filter { it > slashIdx }.minOrNull() ?: afterScheme.length
            afterScheme.substring(slashIdx, endP)
        } else {
            "/"
        }
        return ParsedCookieUrl(
            isSecure = scheme == "https",
            host = host,
            path = rawPath.ifEmpty { "/" }
        )
    }

    private fun domainMatches(requestHost: String, cookieDomain: String, hostOnly: Boolean): Boolean {
        if (requestHost == cookieDomain) return true
        if (hostOnly) return false
        return requestHost.endsWith(".$cookieDomain")
    }

    private fun defaultCookiePath(requestPath: String): String {
        if (requestPath.isEmpty() || !requestPath.startsWith("/")) return "/"
        val lastSlash = requestPath.lastIndexOf('/')
        if (lastSlash <= 0) return "/"
        return requestPath.substring(0, lastSlash)
    }

    private fun pathMatches(requestPath: String, cookiePath: String): Boolean {
        if (requestPath == cookiePath) return true
        if (!requestPath.startsWith(cookiePath)) return false
        if (cookiePath.endsWith('/')) return true
        return requestPath.getOrNull(cookiePath.length) == '/'
    }

    private fun splitSetCookieHeaders(raw: String): List<String> {
        val out = ArrayList<String>()
        var start = 0
        var i = 0
        while (i < raw.length) {
            if (raw[i] == ',') {
                // Only split when the comma is NOT inside an Expires=Day, DD-Mon-YYYY ... attribute
                val prevSlice = raw.substring(start, i)
                val lastSemi = prevSlice.lastIndexOf(';')
                val currentAttr = if (lastSemi >= 0) prevSlice.substring(lastSemi + 1).trim().lowercase() else ""
                val isExpiresDateComma = currentAttr.startsWith("expires=") && !prevSlice.substring(lastSemi + 1).contains("gmt", ignoreCase = true)
                if (!isExpiresDateComma) {
                    var j = i + 1
                    while (j < raw.length && raw[j] == ' ') j++
                    val nextSemiOrComma = raw.indexOfAny(charArrayOf(';', ','), j).let { if (it < 0) raw.length else it }
                    val eqPos = raw.indexOf('=', j)
                    if (eqPos in (j + 1) until nextSemiOrComma) {
                        val segment = raw.substring(start, i).trim()
                        if (segment.isNotEmpty()) out.add(segment)
                        start = j
                        i = j
                        continue
                    }
                }
            }
            i++
        }
        val tail = raw.substring(start).trim()
        if (tail.isNotEmpty()) out.add(tail)
        return out
    }

    private fun parseHttpDateEpochMs(raw: String): Long? {
        // Parses IMF-fixdate / RFC 1123 e.g. "Wed, 21 Oct 2015 07:28:00 GMT" or RFC 850 "21-Oct-2015"
        val cleaned = raw.trim().replace('-', ' ').replace(',', ' ')
        val tokens = cleaned.split(' ').filter { it.isNotEmpty() }
        if (tokens.size < 4) return null
        val monthIdx = tokens.indexOfFirst { monthNumber(it) != null }
        if (monthIdx < 1 || monthIdx + 2 >= tokens.size) return null
        val day = tokens[monthIdx - 1].toIntOrNull() ?: return null
        val month = monthNumber(tokens[monthIdx]) ?: return null
        var year = tokens[monthIdx + 1].toIntOrNull() ?: return null
        if (year in 0..69) year += 2000 else if (year in 70..99) year += 1900
        val timeParts = tokens[monthIdx + 2].split(':')
        if (timeParts.size != 3) return null
        val hour = timeParts[0].toIntOrNull() ?: return null
        val min = timeParts[1].toIntOrNull() ?: return null
        val sec = timeParts[2].toIntOrNull() ?: return null
        if (month !in 1..12 || day !in 1..31 || hour !in 0..23 || min !in 0..59 || sec !in 0..59) return null
        val daysSinceEpoch = daysFromCivil(year, month, day)
        return ((daysSinceEpoch * 86400L + hour * 3600L + min * 60L + sec) * 1000L)
    }

    private fun monthNumber(token: String): Int? = when (token.lowercase().take(3)) {
        "jan" -> 1
        "feb" -> 2
        "mar" -> 3
        "apr" -> 4
        "may" -> 5
        "jun" -> 6
        "jul" -> 7
        "aug" -> 8
        "sep" -> 9
        "oct" -> 10
        "nov" -> 11
        "dec" -> 12
        else -> null
    }

    // Howard Hinnant civil-from-days algorithm in pure Kotlin (days since 1970-01-01)
    private fun daysFromCivil(yIn: Int, mIn: Int, d: Int): Long {
        val y = (if (mIn <= 2) yIn - 1 else yIn).toLong()
        val era = (if (y >= 0) y else y - 399L) / 400L
        val yoe = y - era * 400L
        val doy = (153L * (mIn + (if (mIn > 2) -3 else 9)) + 2L) / 5L + d - 1L
        val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy
        return era * 146097L + doe - 719468L
    }
}
