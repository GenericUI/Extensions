package com.nexustools.genericui.ext.webview.desktop.security

/**
 * Full W3C Fetch Cross-Origin Resource Sharing (CORS) policy evaluator:
 * - Origin normalization and cross-origin detection ([normalizeOrigin], [isCrossOrigin])
 * - CORS-safelisted method & header validation and preflight requirement detection ([requiresPreflight])
 * - `OPTIONS` preflight header generation ([buildPreflightHeaders]) and response validation ([evaluatePreflightResponse])
 * - Response header exposure filtering via `Access-Control-Expose-Headers` ([filterExposedHeaders])
 * - Full `mode` (`cors`, `no-cors`, `same-origin`) and `credentials` (`omit`, `same-origin`, `include`) enforcement ([evaluateResponse])
 */
object WebCorsPolicyEvaluator {

    enum class RequestMode {
        CORS,
        NO_CORS,
        SAME_ORIGIN
    }

    enum class CredentialsMode {
        OMIT,
        SAME_ORIGIN,
        INCLUDE
    }

    data class CorsPreflightResult(
        val allowed: Boolean,
        val errorReason: String? = null,
        val maxAgeSeconds: Long? = null
    )

    data class CorsResponseResult(
        val allowed: Boolean,
        val responseType: String, // "basic" | "cors" | "opaque" | "error"
        val opaque: Boolean,
        val exposedHeaders: Map<String, String>,
        val includeCredentials: Boolean,
        val errorReason: String? = null
    )

    private val CORS_SAFELISTED_METHODS = setOf("GET", "HEAD", "POST")
    private val CORS_SAFELISTED_CONTENT_TYPES = setOf(
        "application/x-www-form-urlencoded",
        "multipart/form-data",
        "text/plain"
    )
    private val CORS_SAFELISTED_RESPONSE_HEADERS = setOf(
        "cache-control",
        "content-language",
        "content-length",
        "content-type",
        "expires",
        "last-modified",
        "pragma"
    )
    private val FORBIDDEN_RESPONSE_HEADERS = setOf("set-cookie", "set-cookie2")
    private val RANGE_HEADER_REGEX = Regex("^bytes=[0-9]+-[0-9]*$")
    private val CORS_UNSAFE_REQUEST_BYTES = setOf(
        '"', '(', ')', ':', '<', '>', '?', '@', '[', '\\', ']', '{', '}'
    )

    fun parseRequestMode(raw: String?): RequestMode = when (raw?.trim()?.lowercase()) {
        null, "", "cors" -> RequestMode.CORS
        "no-cors" -> RequestMode.NO_CORS
        "same-origin" -> RequestMode.SAME_ORIGIN
        else -> throw IllegalArgumentException("Invalid Fetch RequestMode '$raw'")
    }

    fun parseCredentialsMode(raw: String?): CredentialsMode = when (raw?.trim()?.lowercase()) {
        null, "", "same-origin" -> CredentialsMode.SAME_ORIGIN
        "omit" -> CredentialsMode.OMIT
        "include" -> CredentialsMode.INCLUDE
        else -> throw IllegalArgumentException("Invalid Fetch CredentialsMode '$raw'")
    }

    fun normalizeOrigin(urlOrOrigin: String): String {
        val trimmed = urlOrOrigin.trim()
        if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) return "null"
        if (trimmed.startsWith("blob:", ignoreCase = true)) {
            return normalizeOrigin(trimmed.substring(5))
        }
        val noFrag = trimmed.substringBefore('#')
        val noQuery = noFrag.substringBefore('?')
        val schemeSep = noQuery.indexOf("://")
        if (schemeSep <= 0) return "null"
        val scheme = noQuery.substring(0, schemeSep).lowercase()
        if (scheme !in setOf("http", "https", "ws", "wss")) {
            return "null"
        }
        val afterScheme = noQuery.substring(schemeSep + 3)
        val authority = afterScheme.substringBefore('/').substringAfterLast('@')
        if (authority.isEmpty()) return "null"

        val host: String
        val port: Int?
        if (authority.startsWith("[")) {
            val closeIdx = authority.indexOf(']')
            if (closeIdx < 0) return "null"
            val colonIdx = authority.indexOf(':', closeIdx)
            if (colonIdx > 0) {
                host = authority.substring(0, colonIdx).lowercase()
                port = authority.substring(colonIdx + 1).toIntOrNull() ?: return "null"
            } else {
                host = authority.lowercase()
                port = null
            }
        } else {
            val colonIdx = authority.lastIndexOf(':')
            if (colonIdx > 0) {
                host = authority.substring(0, colonIdx).lowercase()
                port = authority.substring(colonIdx + 1).toIntOrNull() ?: return "null"
            } else {
                host = authority.lowercase()
                port = null
            }
        }
        if (host.isEmpty()) return "null"
        val defaultPort = when (scheme) {
            "http", "ws" -> 80
            "https", "wss" -> 443
            else -> null
        }
        val portPart = if (port != null && port != defaultPort) ":$port" else ""
        return "$scheme://$host$portPart"
    }

    fun isCrossOrigin(originOrUrlA: String, originOrUrlB: String): Boolean {
        val normA = normalizeOrigin(originOrUrlA)
        val normB = normalizeOrigin(originOrUrlB)
        if (normA == "null" || normB == "null") return true
        return normA != normB
    }

    fun shouldSendCredentials(
        requestOrigin: String,
        targetUrl: String,
        credentialsMode: CredentialsMode
    ): Boolean = when (credentialsMode) {
        CredentialsMode.OMIT -> false
        CredentialsMode.SAME_ORIGIN -> !isCrossOrigin(requestOrigin, targetUrl)
        CredentialsMode.INCLUDE -> true
    }

    fun isCorsSafelistedMethod(method: String): Boolean =
        method.trim().uppercase() in CORS_SAFELISTED_METHODS

    fun isCorsSafelistedRequestHeader(name: String, value: String): Boolean {
        val lower = name.trim().lowercase()
        val trimmedVal = value.trim()
        if (trimmedVal.length > 128) return false
        return when (lower) {
            "accept" -> !hasUnsafeCorsRequestHeaderBytes(trimmedVal)
            "accept-language", "content-language" -> trimmedVal.all { ch ->
                ch in '0'..'9' || ch in 'A'..'Z' || ch in 'a'..'z' ||
                    ch == ' ' || ch == '*' || ch == ',' || ch == '-' ||
                    ch == '.' || ch == ';' || ch == '='
            }
            "content-type" -> {
                if (hasUnsafeCorsRequestHeaderBytes(trimmedVal)) return false
                val essence = trimmedVal.substringBefore(';').trim().lowercase()
                essence in CORS_SAFELISTED_CONTENT_TYPES
            }
            "range" -> RANGE_HEADER_REGEX.matches(trimmedVal)
            else -> false
        }
    }

    fun nonSafelistedRequestHeaders(headers: Map<String, String>): List<String> {
        val out = LinkedHashSet<String>()
        for ((k, v) in headers) {
            val lower = k.trim().lowercase()
            if (lower.isEmpty()) continue
            if (!isCorsSafelistedRequestHeader(lower, v)) {
                out.add(lower)
            }
        }
        return out.sorted()
    }

    fun requiresPreflight(method: String, headers: Map<String, String>): Boolean {
        if (!isCorsSafelistedMethod(method)) return true
        return nonSafelistedRequestHeaders(headers).isNotEmpty()
    }

    fun buildPreflightHeaders(
        requestOrigin: String,
        method: String,
        requestHeaders: Map<String, String> = emptyMap()
    ): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        out["Origin"] = normalizeOrigin(requestOrigin)
        out["Access-Control-Request-Method"] = method.trim().uppercase().ifEmpty { "GET" }
        val nonSafelisted = nonSafelistedRequestHeaders(requestHeaders)
        if (nonSafelisted.isNotEmpty()) {
            out["Access-Control-Request-Headers"] = nonSafelisted.joinToString(", ")
        }
        return out
    }

    fun evaluatePreflightResponse(
        requestOrigin: String,
        method: String,
        requestHeaders: Map<String, String>,
        credentialsMode: CredentialsMode,
        preflightStatus: Int,
        responseHeaders: Map<String, String>
    ): CorsPreflightResult {
        if (preflightStatus !in 200..299) {
            return CorsPreflightResult(false, "CORS preflight HTTP status $preflightStatus is not ok.")
        }
        val originCheck = checkOriginAndCredentials(requestOrigin, credentialsMode, responseHeaders)
        if (originCheck != null) {
            return CorsPreflightResult(false, originCheck)
        }

        val normMethod = method.trim().uppercase().ifEmpty { "GET" }
        val allowMethodsRaw = findHeader(responseHeaders, "access-control-allow-methods")
        val allowMethods = parseCommaHeaderTokens(allowMethodsRaw)
        val methodAllowed = isCorsSafelistedMethod(normMethod) ||
            allowMethods.any { it.equals(normMethod, ignoreCase = false) } ||
            (credentialsMode != CredentialsMode.INCLUDE && "*" in allowMethods)
        if (!methodAllowed) {
            return CorsPreflightResult(
                false,
                "Method '$normMethod' is not allowed by Access-Control-Allow-Methods."
            )
        }

        val neededHeaders = nonSafelistedRequestHeaders(requestHeaders)
        if (neededHeaders.isNotEmpty()) {
            val allowHeadersRaw = findHeader(responseHeaders, "access-control-allow-headers")
            val allowHeaders = parseCommaHeaderTokens(allowHeadersRaw).map { it.lowercase() }.toSet()
            val hasWildcard = "*" in allowHeaders && credentialsMode != CredentialsMode.INCLUDE
            for (h in neededHeaders) {
                // Per Fetch spec §4.6: Authorization is never covered by wildcard '*'
                val permitted = (h in allowHeaders) || (hasWildcard && h != "authorization")
                if (!permitted) {
                    return CorsPreflightResult(
                        false,
                        "Request header '$h' is not allowed by Access-Control-Allow-Headers."
                    )
                }
            }
        }

        val maxAge = findHeader(responseHeaders, "access-control-max-age")?.trim()?.toLongOrNull()
        return CorsPreflightResult(allowed = true, maxAgeSeconds = maxAge)
    }

    fun evaluateResponse(
        requestOrigin: String,
        targetUrl: String,
        method: String,
        requestHeaders: Map<String, String> = emptyMap(),
        mode: RequestMode = RequestMode.CORS,
        credentialsMode: CredentialsMode = CredentialsMode.SAME_ORIGIN,
        responseStatus: Int = 200,
        responseHeaders: Map<String, String> = emptyMap()
    ): CorsResponseResult {
        val crossOrigin = isCrossOrigin(requestOrigin, targetUrl)
        val sendCreds = shouldSendCredentials(requestOrigin, targetUrl, credentialsMode)

        if (!crossOrigin) {
            val cleaned = LinkedHashMap<String, String>()
            for ((k, v) in responseHeaders) {
                val lower = k.trim().lowercase()
                if (lower !in FORBIDDEN_RESPONSE_HEADERS) {
                    cleaned[lower] = v
                }
            }
            return CorsResponseResult(
                allowed = true,
                responseType = "basic",
                opaque = false,
                exposedHeaders = cleaned,
                includeCredentials = sendCreds
            )
        }

        return when (mode) {
            RequestMode.SAME_ORIGIN -> CorsResponseResult(
                allowed = false,
                responseType = "error",
                opaque = false,
                exposedHeaders = emptyMap(),
                includeCredentials = false,
                errorReason = "Cross-origin request to '$targetUrl' blocked by 'same-origin' request mode."
            )
            RequestMode.NO_CORS -> {
                if (!isCorsSafelistedMethod(method) || nonSafelistedRequestHeaders(requestHeaders).isNotEmpty()) {
                    CorsResponseResult(
                        allowed = false,
                        responseType = "error",
                        opaque = false,
                        exposedHeaders = emptyMap(),
                        includeCredentials = false,
                        errorReason = "Non-safelisted method or header disallowed in 'no-cors' mode."
                    )
                } else {
                    CorsResponseResult(
                        allowed = true,
                        responseType = "opaque",
                        opaque = true,
                        exposedHeaders = emptyMap(),
                        includeCredentials = sendCreds
                    )
                }
            }
            RequestMode.CORS -> {
                val originError = checkOriginAndCredentials(requestOrigin, credentialsMode, responseHeaders)
                if (originError != null) {
                    CorsResponseResult(
                        allowed = false,
                        responseType = "error",
                        opaque = false,
                        exposedHeaders = emptyMap(),
                        includeCredentials = false,
                        errorReason = originError
                    )
                } else {
                    CorsResponseResult(
                        allowed = true,
                        responseType = "cors",
                        opaque = false,
                        exposedHeaders = filterExposedHeaders(
                            responseHeaders = responseHeaders,
                            includeCredentials = (credentialsMode == CredentialsMode.INCLUDE)
                        ),
                        includeCredentials = sendCreds
                    )
                }
            }
        }
    }

    fun filterExposedHeaders(
        responseHeaders: Map<String, String>,
        includeCredentials: Boolean
    ): Map<String, String> {
        val exposeRaw = findHeader(responseHeaders, "access-control-expose-headers")
        val exposeTokens = parseCommaHeaderTokens(exposeRaw).map { it.lowercase() }.toSet()
        val wildcardExpose = "*" in exposeTokens && !includeCredentials

        val out = LinkedHashMap<String, String>()
        for ((k, v) in responseHeaders) {
            val lower = k.trim().lowercase()
            if (lower.isEmpty() || lower in FORBIDDEN_RESPONSE_HEADERS) continue
            if (lower in CORS_SAFELISTED_RESPONSE_HEADERS || wildcardExpose || lower in exposeTokens) {
                out[lower] = v
            }
        }
        return out
    }

    private fun checkOriginAndCredentials(
        requestOrigin: String,
        credentialsMode: CredentialsMode,
        responseHeaders: Map<String, String>
    ): String? {
        val acao = findHeader(responseHeaders, "access-control-allow-origin")?.trim()
            ?: return "Missing 'Access-Control-Allow-Origin' header on cross-origin CORS response."
        val normReqOrigin = normalizeOrigin(requestOrigin)

        if (credentialsMode == CredentialsMode.INCLUDE) {
            if (acao == "*") {
                return "Wildcard '*' in 'Access-Control-Allow-Origin' is forbidden when credentials mode is 'include'."
            }
            if (normReqOrigin == "null" || acao != normReqOrigin) {
                return "'Access-Control-Allow-Origin' ('$acao') does not match request origin '$normReqOrigin'."
            }
            val acac = findHeader(responseHeaders, "access-control-allow-credentials")?.trim()
            if (acac != "true") {
                return "Missing or non-'true' 'Access-Control-Allow-Credentials' header when credentials mode is 'include'."
            }
            return null
        }

        if (acao == "*") return null
        if (normReqOrigin != "null" && acao == normReqOrigin) return null
        return "'Access-Control-Allow-Origin' ('$acao') does not allow request origin '$normReqOrigin'."
    }

    private fun findHeader(headers: Map<String, String>, lowerName: String): String? =
        headers.entries.firstOrNull { it.key.trim().lowercase() == lowerName }?.value

    private fun parseCommaHeaderTokens(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun hasUnsafeCorsRequestHeaderBytes(value: String): Boolean {
        for (ch in value) {
            val code = ch.code
            if ((code < 0x20 && code != 0x09) || code == 0x7F || ch in CORS_UNSAFE_REQUEST_BYTES) {
                return true
            }
        }
        return false
    }
}
