package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.dom.WebDomDocument
import com.nexustools.genericui.ext.webview.desktop.engine.WebViewKNodeBootstrap
import com.nexustools.knode.KNode
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.buffer.KNodeBufferEncoding
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined

/**
 * W3C Content Security Policy (CSP Level 3), Subresource Integrity (SRI), `<iframe sandbox>` /
 * `srcdoc` origin isolation, and HTML5 `postMessage` targetOrigin matching engine.
 *
 * Uses genuine cryptographic digests via `knode:crypto` ([KNode.crypto]) for CSP `'sha256-...'`/
 * `'sha384-...'`/`'sha512-...'` source expressions and SRI integrity verification.
 */
class NjsCspAndSriSecurityEngine(
    var currentDocumentUrl: String = "about:blank",
    var onViolation: ((CspViolation) -> Unit)? = null
) {
    enum class PolicySource {
        HEADER,
        META
    }

    data class CspPolicy(
        val rawPolicy: String,
        val source: PolicySource,
        val directives: Map<String, List<String>>
    )

    data class CspViolation(
        val documentUri: String,
        val blockedUri: String,
        val violatedDirective: String,
        val effectiveDirective: String,
        val originalPolicy: String,
        val disposition: String = "enforce",
        val sourceFile: String = "",
        val lineNumber: Int = 0,
        val columnNumber: Int = 0,
        val statusCode: Int = 200
    )

    data class SandboxPolicy(
        val enabled: Boolean,
        val allowScripts: Boolean = false,
        val allowSameOrigin: Boolean = false,
        val allowForms: Boolean = false,
        val allowPopups: Boolean = false,
        val allowModals: Boolean = false,
        val allowTopNavigation: Boolean = false,
        val allowTopNavigationByUserActivation: Boolean = false,
        val allowPointerLock: Boolean = false,
        val allowDownloads: Boolean = false,
        val rawTokens: Set<String> = emptySet()
    ) {
        val scriptsAllowed: Boolean get() = !enabled || allowScripts

        fun effectiveOrigin(documentUrl: String, parentOrigin: String? = null): String {
            if (enabled && !allowSameOrigin) return "null"
            val trimmed = documentUrl.trim()
            if (trimmed.equals("about:srcdoc", ignoreCase = true) || trimmed.equals("about:blank", ignoreCase = true)) {
                return parentOrigin?.takeIf { it.isNotBlank() }?.let(::normalizeOriginString) ?: "null"
            }
            return normalizeOriginString(trimmed)
        }
    }

    private data class UriComponents(
        val scheme: String,
        val host: String,
        val port: Int?,
        val path: String
    ) {
        val normalizedOrigin: String
            get() {
                if (scheme == "http" || scheme == "https" || scheme == "ws" || scheme == "wss") {
                    if (host.isEmpty()) return "null"
                    val defPort = defaultPortForScheme(scheme)
                    val portSuffix = if (port != null && port != defPort) ":$port" else ""
                    return "$scheme://$host$portSuffix"
                }
                return "null"
            }
    }

    private data class SriCandidate(
        val algorithm: String,
        val strength: Int,
        val expectedBase64: String
    )

    private val policies = ArrayList<CspPolicy>()
    private var violationDispatcher: ((CspViolation) -> Unit)? = null

    init {
        WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    }

    fun getPolicies(): List<CspPolicy> = policies.toList()

    fun clearPolicies() {
        policies.clear()
    }

    fun addPolicy(policyString: String, source: PolicySource = PolicySource.HEADER) {
        val parts = if (source == PolicySource.HEADER) {
            splitHeaderPolicies(policyString)
        } else {
            listOf(policyString)
        }
        for (part in parts) {
            val trimmed = part.trim()
            if (trimmed.isNotEmpty()) {
                policies.add(parsePolicy(trimmed, source))
            }
        }
    }

    fun resetForDocument(
        documentUrl: String,
        headerValues: List<String> = emptyList(),
        metaContents: List<String> = emptyList()
    ) {
        currentDocumentUrl = documentUrl
        policies.clear()
        for (hdr in headerValues) {
            addPolicy(hdr, PolicySource.HEADER)
        }
        for (meta in metaContents) {
            addPolicy(meta, PolicySource.META)
        }
    }

    fun applyFromDocumentAndHeaders(
        document: WebDomDocument,
        responseHeaders: Map<String, String> = emptyMap()
    ) {
        val headerVals = responseHeaders.entries
            .filter { it.key.equals("content-security-policy", ignoreCase = true) }
            .map { it.value }
        val metaVals = extractMetaCspPolicies(document)
        resetForDocument(document.url, headerVals, metaVals)
    }

    fun extractMetaCspPolicies(document: WebDomDocument): List<String> {
        val out = ArrayList<String>()
        for (meta in document.getElementsByTagName("meta")) {
            val httpEquiv = meta.getAttribute("http-equiv")?.trim() ?: continue
            if (httpEquiv.equals("content-security-policy", ignoreCase = true)) {
                val content = meta.getAttribute("content")?.trim()
                if (!content.isNullOrEmpty()) {
                    out.add(content)
                }
            }
        }
        return out
    }

    fun parsePolicy(policyString: String, source: PolicySource = PolicySource.HEADER): CspPolicy {
        val directives = LinkedHashMap<String, List<String>>()
        for (rawDirective in policyString.split(';')) {
            val trimmed = rawDirective.trim()
            if (trimmed.isEmpty()) continue
            val tokens = trimmed.split(WHITESPACE_REGEX).filter { it.isNotEmpty() }
            if (tokens.isEmpty()) continue
            val name = tokens[0].lowercase()
            if (source == PolicySource.META && name in META_IGNORED_DIRECTIVES) {
                continue
            }
            // Per W3C CSP3 §2.2.1: duplicate directive names in the same policy are ignored
            if (!directives.containsKey(name)) {
                directives[name] = tokens.drop(1)
            }
        }
        return CspPolicy(rawPolicy = policyString, source = source, directives = directives)
    }

    fun effectiveSandboxFlags(): SandboxPolicy? {
        var combined: SandboxPolicy? = null
        for (policy in policies) {
            if (policy.source == PolicySource.META) continue
            val tokens = policy.directives["sandbox"] ?: continue
            val parsed = parseSandboxTokens(tokens)
            combined = if (combined == null) parsed else intersectSandbox(combined, parsed)
        }
        return combined
    }

    fun allowsInlineScript(
        scriptText: String,
        nonce: String? = null,
        documentUrl: String = currentDocumentUrl
    ): Boolean = allowsInline("script-src", scriptText, nonce, documentUrl)

    fun allowsInlineStyle(
        styleText: String,
        nonce: String? = null,
        documentUrl: String = currentDocumentUrl
    ): Boolean = allowsInline("style-src", styleText, nonce, documentUrl)

    fun allowsScript(
        targetUrl: String?,
        inlineText: String? = null,
        nonce: String? = null,
        documentUrl: String = currentDocumentUrl,
        parserInserted: Boolean = true
    ): Boolean {
        if (!targetUrl.isNullOrBlank()) {
            return allowsExternalScriptOrStyle("script-src", targetUrl, nonce, documentUrl, parserInserted)
        }
        return allowsInlineScript(inlineText.orEmpty(), nonce, documentUrl)
    }

    fun allowsStyle(
        targetUrl: String?,
        inlineText: String? = null,
        nonce: String? = null,
        documentUrl: String = currentDocumentUrl,
        parserInserted: Boolean = true
    ): Boolean {
        if (!targetUrl.isNullOrBlank()) {
            return allowsExternalScriptOrStyle("style-src", targetUrl, nonce, documentUrl, parserInserted)
        }
        return allowsInlineStyle(inlineText.orEmpty(), nonce, documentUrl)
    }

    private fun allowsExternalScriptOrStyle(
        directiveName: String,
        targetUrl: String,
        nonce: String?,
        documentUrl: String,
        parserInserted: Boolean
    ): Boolean {
        if (policies.isEmpty()) return true
        val trimmedNonce = nonce?.trim().orEmpty()
        for (policy in policies) {
            val (effectiveDir, sourceList) = resolveEffectiveDirective(policy, directiveName) ?: continue
            val hasStrictDynamic = directiveName == "script-src" &&
                sourceListContainsKeyword(sourceList, "'strict-dynamic'")
            val matchedNonce = trimmedNonce.isNotEmpty() && sourceList.any { raw ->
                val expr = raw.trim()
                expr.startsWith("'nonce-", ignoreCase = true) &&
                    expr.endsWith("'") &&
                    expr.length > 8 &&
                    expr.substring(7, expr.length - 1) == trimmedNonce
            }
            if (matchedNonce) continue
            if (hasStrictDynamic) {
                if (!parserInserted) continue
                emitViolation(
                    documentUri = documentUrl,
                    blockedUri = targetUrl,
                    violatedDirective = effectiveDir,
                    effectiveDirective = directiveName,
                    originalPolicy = policy.rawPolicy
                )
                return false
            }
            if (!sourceListMatchesUrl(sourceList, targetUrl, documentUrl)) {
                emitViolation(
                    documentUri = documentUrl,
                    blockedUri = targetUrl,
                    violatedDirective = effectiveDir,
                    effectiveDirective = directiveName,
                    originalPolicy = policy.rawPolicy
                )
                return false
            }
        }
        return true
    }

    fun allowsEval(documentUrl: String = currentDocumentUrl): Boolean {
        if (policies.isEmpty()) return true
        for (policy in policies) {
            val (effectiveDir, sourceList) = resolveEffectiveDirective(policy, "script-src") ?: continue
            if (!sourceListContainsKeyword(sourceList, "'unsafe-eval'")) {
                emitViolation(
                    documentUri = documentUrl,
                    blockedUri = "eval",
                    violatedDirective = effectiveDir,
                    effectiveDirective = "script-src",
                    originalPolicy = policy.rawPolicy
                )
                return false
            }
        }
        return true
    }

    fun allowsBaseUri(baseUrl: String, documentUrl: String = currentDocumentUrl): Boolean {
        if (policies.isEmpty()) return true
        for (policy in policies) {
            val sourceList = policy.directives["base-uri"] ?: continue
            if (!sourceListMatchesUrl(sourceList, baseUrl, documentUrl)) {
                emitViolation(
                    documentUri = documentUrl,
                    blockedUri = baseUrl,
                    violatedDirective = "base-uri",
                    effectiveDirective = "base-uri",
                    originalPolicy = policy.rawPolicy
                )
                return false
            }
        }
        return true
    }

    fun allowsResource(
        directive: String,
        targetUrl: String,
        documentUrl: String = currentDocumentUrl
    ): Boolean {
        if (policies.isEmpty()) return true
        val normDir = directive.trim().lowercase()
        for (policy in policies) {
            val (violatedDir, sourceList) = resolveEffectiveDirective(policy, normDir) ?: continue
            if (!sourceListMatchesUrl(sourceList, targetUrl, documentUrl)) {
                emitViolation(
                    documentUri = documentUrl,
                    blockedUri = targetUrl,
                    violatedDirective = violatedDir,
                    effectiveDirective = normDir,
                    originalPolicy = policy.rawPolicy
                )
                return false
            }
        }
        return true
    }

    fun verifyIntegrity(integrityAttr: String?, contentBytes: ByteArray): Boolean {
        if (integrityAttr.isNullOrBlank()) return true
        val candidates = ArrayList<SriCandidate>()
        for (rawToken in integrityAttr.trim().split(WHITESPACE_REGEX)) {
            if (rawToken.isEmpty()) continue
            val cleanToken = rawToken.substringBefore('?')
            val dashIdx = cleanToken.indexOf('-')
            if (dashIdx <= 0 || dashIdx >= cleanToken.length - 1) continue
            val alg = cleanToken.substring(0, dashIdx).lowercase()
            val strength = when (alg) {
                "sha256" -> 1
                "sha384" -> 2
                "sha512" -> 3
                else -> 0
            }
            if (strength == 0) continue
            val b64 = cleanToken.substring(dashIdx + 1)
            candidates.add(SriCandidate(alg, strength, b64))
        }
        // Per W3C SRI §3.3.3: if no valid metadata tokens are recognized, ignore attribute and allow
        if (candidates.isEmpty()) return true

        val maxStrength = candidates.maxOf { it.strength }
        val strongest = candidates.filter { it.strength == maxStrength }
        val alg = strongest.first().algorithm
        val actualDigest = KNode.crypto.createHash(alg).update(KNodeBuffer.from(contentBytes)).digest()
        val actualStdB64 = actualDigest.toString(KNodeBufferEncoding.BASE64)
        val actualUrlB64 = actualStdB64.replace('+', '-').replace('/', '_').trimEnd('=')

        return strongest.any { candidate ->
            val trimmed = candidate.expectedBase64.trim()
            trimmed == actualStdB64 || trimmed.trimEnd('=') == actualUrlB64
        }
    }

    fun parseSandboxFlags(sandboxAttr: String?): SandboxPolicy {
        if (sandboxAttr == null) {
            return SandboxPolicy(enabled = false)
        }
        val tokens = sandboxAttr.trim().split(WHITESPACE_REGEX).filter { it.isNotEmpty() }
        return parseSandboxTokens(tokens)
    }

    fun originMatchesTarget(
        actualOrigin: String,
        targetOrigin: String,
        currentOrigin: String = currentDocumentOrigin()
    ): Boolean {
        val targetTrimmed = targetOrigin.trim()
        if (targetTrimmed.isEmpty()) return false
        if (targetTrimmed == "*") {
            return actualOrigin.isNotBlank()
        }
        val actualNorm = normalizeOriginString(actualOrigin)
        if (targetTrimmed == "/") {
            val curNorm = normalizeOriginString(currentOrigin)
            return actualNorm != "null" && curNorm != "null" && actualNorm == curNorm
        }
        val targetNorm = normalizeOriginString(targetTrimmed)
        return actualNorm != "null" && targetNorm != "null" && actualNorm == targetNorm
    }

    fun currentDocumentOrigin(): String = normalizeOriginString(currentDocumentUrl)

    fun installSecurityPolicyViolationEvent(
        jsGlobal: Global,
        events: NjsDomEventSystem,
        windowObj: GenericObject = jsGlobal,
        documentTargetProvider: (() -> Any?)? = null
    ) {
        val eventCtor = jsGlobal.get("Event", Scopable.OR_NULL) as? BaseFunction
        val spvCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventCtor != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventCtor.prototype())
                }
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val type = params.getOrNull(0)?.toString() ?: "securitypolicyviolation"
                val initDict = params.getOrNull(1)
                val evt = events.createSimpleEvent(
                    type = type,
                    bubbles = initDict?.get("bubbles", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: true,
                    cancelable = initDict?.get("cancelable", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false,
                    composed = initDict?.get("composed", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: true
                )
                evt.setPrototypeOf(prototype())
                evt.setHidden("constructor", this)
                fun strField(key: String, def: String = "") {
                    val v = initDict?.get(key, Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString() ?: def
                    evt.set(key, jsGlobal.wrap(v))
                }
                fun numField(key: String, def: Double = 0.0) {
                    val v = initDict?.get(key, Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toDouble() ?: def
                    evt.set(key, jsGlobal.wrap(v))
                }
                strField("documentURI")
                strField("referrer")
                strField("blockedURI")
                strField("violatedDirective")
                strField("effectiveDirective")
                strField("originalPolicy")
                strField("sourceFile")
                strField("sample")
                strField("disposition", "enforce")
                numField("statusCode", 200.0)
                numField("lineNumber", 0.0)
                numField("columnNumber", 0.0)
                return evt
            }
            override fun name(): String = "SecurityPolicyViolationEvent"
        }
        windowObj.setHidden("SecurityPolicyViolationEvent", spvCtor)
        jsGlobal.setHidden("SecurityPolicyViolationEvent", spvCtor)

        violationDispatcher = { violation ->
            val init = GenericObject(jsGlobal).apply {
                set("bubbles", jsGlobal.wrap(true))
                set("cancelable", jsGlobal.wrap(false))
                set("composed", jsGlobal.wrap(true))
                set("documentURI", jsGlobal.wrap(violation.documentUri))
                set("blockedURI", jsGlobal.wrap(violation.blockedUri))
                set("violatedDirective", jsGlobal.wrap(violation.violatedDirective))
                set("effectiveDirective", jsGlobal.wrap(violation.effectiveDirective))
                set("originalPolicy", jsGlobal.wrap(violation.originalPolicy))
                set("disposition", jsGlobal.wrap(violation.disposition))
                set("sourceFile", jsGlobal.wrap(violation.sourceFile))
                set("lineNumber", jsGlobal.wrap(violation.lineNumber.toDouble()))
                set("columnNumber", jsGlobal.wrap(violation.columnNumber.toDouble()))
                set("statusCode", jsGlobal.wrap(violation.statusCode.toDouble()))
            }
            val evt = spvCtor.construct(jsGlobal.wrap("securitypolicyviolation"), init) as GenericObject
            val target = documentTargetProvider?.invoke() ?: windowObj
            events.dispatchEventObject(target, evt)
        }
    }

    private fun allowsInline(
        directive: String,
        inlineText: String,
        nonce: String?,
        documentUrl: String
    ): Boolean {
        if (policies.isEmpty()) return true
        for (policy in policies) {
            val (violatedDir, sourceList) = resolveEffectiveDirective(policy, directive) ?: continue
            if (!sourceListAllowsInline(sourceList, inlineText, nonce)) {
                emitViolation(
                    documentUri = documentUrl,
                    blockedUri = "inline",
                    violatedDirective = violatedDir,
                    effectiveDirective = directive,
                    originalPolicy = policy.rawPolicy
                )
                return false
            }
        }
        return true
    }

    private fun sourceListAllowsInline(sourceList: List<String>, inlineText: String, nonce: String?): Boolean {
        if (sourceList.isEmpty() || sourceList.all { it.equals("'none'", ignoreCase = true) }) {
            return false
        }
        var hasNonceOrHash = false
        var hasUnsafeInline = false
        var hasStrictDynamic = false

        val cleanNonce = nonce?.trim()?.takeIf { it.isNotEmpty() }
        val inlineBytes = lazy { inlineText.encodeToByteArray() }

        for (rawExpr in sourceList) {
            val expr = rawExpr.trim()
            if (expr.equals("'none'", ignoreCase = true)) continue
            if (expr.equals("'unsafe-inline'", ignoreCase = true)) {
                hasUnsafeInline = true
                continue
            }
            if (expr.equals("'strict-dynamic'", ignoreCase = true)) {
                hasStrictDynamic = true
                continue
            }
            if (expr.startsWith("'nonce-", ignoreCase = true) && expr.endsWith("'")) {
                hasNonceOrHash = true
                val expectedNonce = expr.substring(7, expr.length - 1)
                if (cleanNonce != null && cleanNonce == expectedNonce) {
                    return true
                }
                continue
            }
            val hashAlg = when {
                expr.startsWith("'sha256-", ignoreCase = true) && expr.endsWith("'") -> "sha256"
                expr.startsWith("'sha384-", ignoreCase = true) && expr.endsWith("'") -> "sha384"
                expr.startsWith("'sha512-", ignoreCase = true) && expr.endsWith("'") -> "sha512"
                else -> null
            }
            if (hashAlg != null) {
                hasNonceOrHash = true
                val expectedB64 = expr.substring(8, expr.length - 1)
                val actualB64 = KNode.crypto.createHash(hashAlg)
                    .update(KNodeBuffer.from(inlineBytes.value))
                    .digest()
                    .toString(KNodeBufferEncoding.BASE64)
                if (actualB64 == expectedB64) {
                    return true
                }
            }
        }
        // Per W3C CSP3: 'unsafe-inline' is ignored when a nonce, hash, or 'strict-dynamic' is present
        return hasUnsafeInline && !hasNonceOrHash && !hasStrictDynamic
    }

    private fun sourceListMatchesUrl(
        sourceList: List<String>,
        targetUrl: String,
        documentUrl: String
    ): Boolean {
        if (sourceList.isEmpty() || sourceList.all { it.equals("'none'", ignoreCase = true) }) {
            return false
        }
        val targetParts = parseUri(targetUrl) ?: return false
        val docParts = parseUri(documentUrl)

        for (rawExpr in sourceList) {
            val expr = rawExpr.trim()
            if (expr.isEmpty() || expr.equals("'none'", ignoreCase = true)) continue
            if (expr.startsWith("'") && expr.endsWith("'")) {
                if (expr.equals("'self'", ignoreCase = true)) {
                    if (docParts != null && isSelfMatch(docParts, targetParts)) return true
                }
                continue
            }
            if (expr == "*") {
                if (targetParts.scheme !in OPAQUE_WILDCARD_EXCLUDED_SCHEMES) return true
                continue
            }
            // Scheme source: e.g. "https:", "data:", "blob:", "ws:", "wss:"
            if (expr.endsWith(":") && !expr.contains('/')) {
                val schemeSrc = expr.dropLast(1).lowercase()
                if (schemeMatches(schemeSrc, targetParts.scheme)) return true
                continue
            }
            // Host source (with optional scheme://, port, path)
            if (hostSourceMatches(expr, targetParts, docParts)) {
                return true
            }
        }
        return false
    }

    private fun isSelfMatch(doc: UriComponents, target: UriComponents): Boolean {
        if (doc.scheme == "file" && target.scheme == "file") return true
        if (doc.host.isEmpty() || target.host.isEmpty()) return false
        if (!schemeMatches(doc.scheme, target.scheme)) return false
        if (!doc.host.equals(target.host, ignoreCase = true)) return false
        val docPort = doc.port ?: defaultPortForScheme(doc.scheme)
        val targetPort = target.port ?: defaultPortForScheme(target.scheme)
        return docPort == targetPort
    }

    private fun schemeMatches(sourceScheme: String, targetScheme: String): Boolean = when (sourceScheme) {
        "http" -> targetScheme == "http" || targetScheme == "https"
        "ws" -> targetScheme == "ws" || targetScheme == "wss"
        else -> sourceScheme == targetScheme
    }

    private fun hostSourceMatches(
        expr: String,
        target: UriComponents,
        doc: UriComponents?
    ): Boolean {
        var rem = expr.trim()
        var srcScheme: String? = null
        val schemeSep = rem.indexOf("://")
        if (schemeSep > 0) {
            srcScheme = rem.substring(0, schemeSep).lowercase()
            rem = rem.substring(schemeSep + 3)
        }
        val slashIdx = rem.indexOf('/')
        val hostPort = if (slashIdx >= 0) rem.substring(0, slashIdx) else rem
        val srcPath = if (slashIdx >= 0) rem.substring(slashIdx) else null

        val effectiveScheme = srcScheme ?: doc?.scheme
        if (effectiveScheme != null && !schemeMatches(effectiveScheme, target.scheme)) {
            return false
        }

        val srcHost: String
        val srcPortSpec: String?
        if (hostPort.startsWith("[")) {
            val closeBracket = hostPort.indexOf(']')
            if (closeBracket < 0) return false
            val colon = hostPort.indexOf(':', closeBracket)
            if (colon > 0) {
                srcHost = hostPort.substring(0, colon)
                srcPortSpec = hostPort.substring(colon + 1)
            } else {
                srcHost = hostPort
                srcPortSpec = null
            }
        } else {
            val colon = hostPort.lastIndexOf(':')
            if (colon > 0) {
                srcHost = hostPort.substring(0, colon)
                srcPortSpec = hostPort.substring(colon + 1)
            } else {
                srcHost = hostPort
                srcPortSpec = null
            }
        }

        if (!hostMatches(srcHost.lowercase(), target.host.lowercase())) return false

        if (srcPortSpec != null) {
            if (srcPortSpec != "*") {
                val expectedPort = srcPortSpec.toIntOrNull() ?: return false
                val targetPort = target.port ?: defaultPortForScheme(target.scheme)
                if (expectedPort != targetPort) return false
            }
        } else {
            val defaultTargetPort = defaultPortForScheme(target.scheme)
            val actualPort = target.port ?: defaultTargetPort
            if (actualPort != defaultTargetPort) return false
        }

        if (srcPath != null && srcPath.isNotEmpty() && srcPath != "/") {
            if (srcPath.endsWith("/")) {
                if (!target.path.startsWith(srcPath)) return false
            } else {
                if (target.path != srcPath) return false
            }
        }
        return true
    }

    private fun hostMatches(pattern: String, actualHost: String): Boolean {
        if (actualHost.isEmpty()) return false
        if (pattern == "*") return true
        if (pattern.startsWith("*.")) {
            val suffix = pattern.substring(1) // ".example.com"
            return actualHost.length > suffix.length && actualHost.endsWith(suffix)
        }
        return pattern == actualHost
    }

    private fun resolveEffectiveDirective(
        policy: CspPolicy,
        directive: String
    ): Pair<String, List<String>>? {
        policy.directives[directive]?.let { return directive to it }
        val fallbackChain = when (directive) {
            "script-src-elem", "script-src-attr" -> listOf("script-src", "default-src")
            "style-src-elem", "style-src-attr" -> listOf("style-src", "default-src")
            "worker-src" -> listOf("child-src", "script-src", "default-src")
            "frame-src" -> listOf("child-src", "default-src")
            in FETCH_DIRECTIVES -> listOf("default-src")
            else -> emptyList()
        }
        for (cand in fallbackChain) {
            policy.directives[cand]?.let { return cand to it }
        }
        return null
    }

    private fun sourceListContainsKeyword(sourceList: List<String>, keyword: String): Boolean =
        sourceList.any { it.equals(keyword, ignoreCase = true) }

    private fun emitViolation(
        documentUri: String,
        blockedUri: String,
        violatedDirective: String,
        effectiveDirective: String,
        originalPolicy: String
    ) {
        val violation = CspViolation(
            documentUri = documentUri,
            blockedUri = blockedUri,
            violatedDirective = violatedDirective,
            effectiveDirective = effectiveDirective,
            originalPolicy = originalPolicy
        )
        onViolation?.invoke(violation)
        violationDispatcher?.invoke(violation)
    }

    private fun parseSandboxTokens(tokens: List<String>): SandboxPolicy {
        val lowerSet = tokens.map { it.lowercase() }.toSet()
        return SandboxPolicy(
            enabled = true,
            allowScripts = "allow-scripts" in lowerSet,
            allowSameOrigin = "allow-same-origin" in lowerSet,
            allowForms = "allow-forms" in lowerSet,
            allowPopups = "allow-popups" in lowerSet,
            allowModals = "allow-modals" in lowerSet,
            allowTopNavigation = "allow-top-navigation" in lowerSet,
            allowTopNavigationByUserActivation = "allow-top-navigation-by-user-activation" in lowerSet,
            allowPointerLock = "allow-pointer-lock" in lowerSet,
            allowDownloads = "allow-downloads" in lowerSet,
            rawTokens = lowerSet
        )
    }

    private fun intersectSandbox(a: SandboxPolicy, b: SandboxPolicy): SandboxPolicy {
        if (!a.enabled) return b
        if (!b.enabled) return a
        return SandboxPolicy(
            enabled = true,
            allowScripts = a.allowScripts && b.allowScripts,
            allowSameOrigin = a.allowSameOrigin && b.allowSameOrigin,
            allowForms = a.allowForms && b.allowForms,
            allowPopups = a.allowPopups && b.allowPopups,
            allowModals = a.allowModals && b.allowModals,
            allowTopNavigation = a.allowTopNavigation && b.allowTopNavigation,
            allowTopNavigationByUserActivation = a.allowTopNavigationByUserActivation && b.allowTopNavigationByUserActivation,
            allowPointerLock = a.allowPointerLock && b.allowPointerLock,
            allowDownloads = a.allowDownloads && b.allowDownloads,
            rawTokens = a.rawTokens.intersect(b.rawTokens)
        )
    }

    private fun splitHeaderPolicies(raw: String): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var inSingleQuote = false
        for (ch in raw) {
            if (ch == '\'') {
                inSingleQuote = !inSingleQuote
                cur.append(ch)
            } else if (ch == ',' && !inSingleQuote) {
                out.add(cur.toString())
                cur.setLength(0)
            } else {
                cur.append(ch)
            }
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }

    companion object {
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val META_IGNORED_DIRECTIVES = setOf("frame-ancestors", "report-uri", "sandbox")
        private val OPAQUE_WILDCARD_EXCLUDED_SCHEMES = setOf("data", "blob", "filesystem", "mediastream")
        private val FETCH_DIRECTIVES = setOf(
            "script-src", "style-src", "img-src", "connect-src", "font-src",
            "object-src", "media-src", "frame-src", "worker-src", "child-src",
            "manifest-src", "prefetch-src"
        )

        private fun defaultPortForScheme(scheme: String): Int? = when (scheme) {
            "http", "ws" -> 80
            "https", "wss" -> 443
            "ftp" -> 21
            else -> null
        }

        private fun parseUri(rawUrl: String): UriComponents? {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty()) return null
            val noFrag = trimmed.substringBefore('#')
            val noQuery = noFrag.substringBefore('?')
            val colonIdx = noQuery.indexOf(':')
            if (colonIdx <= 0) return null
            val scheme = noQuery.substring(0, colonIdx).lowercase()
            var rest = noQuery.substring(colonIdx + 1)
            if (scheme == "blob") {
                val innerOrigin = normalizeOriginString(rest)
                if (innerOrigin != "null") {
                    val innerParts = parseUri(innerOrigin)
                    if (innerParts != null) {
                        return UriComponents("blob", innerParts.host, innerParts.port, "/")
                    }
                }
                return UriComponents("blob", "", null, rest)
            }
            if (!rest.startsWith("//")) {
                return UriComponents(scheme, "", null, rest)
            }
            rest = rest.substring(2)
            val slashIdx = rest.indexOf('/')
            val authority = (if (slashIdx >= 0) rest.substring(0, slashIdx) else rest).substringAfterLast('@')
            val path = if (slashIdx >= 0) rest.substring(slashIdx) else "/"
            if (authority.isEmpty()) {
                return UriComponents(scheme, "", null, path)
            }
            val host: String
            val port: Int?
            if (authority.startsWith("[")) {
                val close = authority.indexOf(']')
                if (close < 0) return null
                val colon = authority.indexOf(':', close)
                if (colon > 0) {
                    host = authority.substring(0, colon).lowercase()
                    port = authority.substring(colon + 1).toIntOrNull()
                } else {
                    host = authority.lowercase()
                    port = null
                }
            } else {
                val colon = authority.lastIndexOf(':')
                if (colon > 0) {
                    host = authority.substring(0, colon).lowercase()
                    port = authority.substring(colon + 1).toIntOrNull()
                } else {
                    host = authority.lowercase()
                    port = null
                }
            }
            return UriComponents(scheme, host, port, path)
        }

        fun normalizeOriginString(urlOrOrigin: String): String {
            val trimmed = urlOrOrigin.trim()
            if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) return "null"
            if (trimmed.startsWith("blob:", ignoreCase = true)) {
                val inner = trimmed.substring(5)
                val innerOrigin = parseUri(inner)?.normalizedOrigin ?: "null"
                return innerOrigin
            }
            return parseUri(trimmed)?.normalizedOrigin ?: "null"
        }
    }
}
