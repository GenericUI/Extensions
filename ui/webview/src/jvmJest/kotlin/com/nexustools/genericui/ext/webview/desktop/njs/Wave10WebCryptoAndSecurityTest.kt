package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomDocument
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.security.WebCorsPolicyEvaluator
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

private fun createWave10CryptoRuntime(jsErrors: MutableList<String> = ArrayList()): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_STORAGE to true
        ),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { jsErrors.add(it) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

private fun pumpWave10CryptoUntil(runtime: WebViewWorkerRuntime, expr: String, maxRounds: Int = 80) {
    for (i in 0 until maxRounds) {
        runtime.stepPeriodicTick(16f)
        runBlocking { delay(5L) }
        if (runtime.evaluateJavaScript(expr).second == "true") break
    }
}

@JestSuite
val wave10WebCryptoAndSecuritySuite: JestSuiteNode = jestSuite("Wave10WebCryptoAndSecurityTest") {

    it("covers NjsWebCryptoBridge RSA/EC/OKP/oct JWK & raw/spki/pkcs8 export/import, AES-GCM AAD, AES-CTR bit-width, AES-KW wrap/unwrap, and error branches", timeoutMs = 25_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave10CryptoRuntime(jsErrors)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://w10-crypto.test/")
            runtime.evaluateJavaScript(
                """
                window.__w10Crypto = { done: false };
                (function() {
                    var msg = new Uint8Array([1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16]);
                    Promise.all([
                        crypto.subtle.generateKey({ name: "RSA-OAEP", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" }, true, ["encrypt", "decrypt", "wrapKey", "unwrapKey"]),
                        crypto.subtle.generateKey({ name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" }, true, ["sign", "verify"]),
                        crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-256" }, true, ["sign", "verify"]),
                        crypto.subtle.generateKey({ name: "Ed25519" }, true, ["sign", "verify"]),
                        crypto.subtle.generateKey({ name: "AES-GCM", length: 256 }, true, ["encrypt", "decrypt"]),
                        crypto.subtle.generateKey({ name: "AES-CBC", length: 128 }, true, ["encrypt", "decrypt"]),
                        crypto.subtle.generateKey({ name: "AES-CTR", length: 128 }, true, ["encrypt", "decrypt"]),
                        crypto.subtle.generateKey({ name: "AES-KW", length: 128 }, true, ["wrapKey", "unwrapKey"]),
                        crypto.subtle.generateKey({ name: "HMAC", hash: "SHA-256" }, true, ["sign", "verify"])
                    ]).then(function(keys) {
                        var rsaOaep = keys[0];
                        var rsaSign = keys[1];
                        var ecKp = keys[2];
                        var edKp = keys[3];
                        var aesGcm = keys[4];
                        var aesCbc = keys[5];
                        var aesCtr = keys[6];
                        var aesKw = keys[7];
                        var hmacKey = keys[8];

                        var gcmIv = new Uint8Array(12); gcmIv[0] = 7;
                        var aad = new Uint8Array([9, 8, 7]);
                        var cbcIv = new Uint8Array(16); cbcIv[0] = 3;
                        var ctrCounter = new Uint8Array(16); ctrCounter[15] = 1;

                        return Promise.all([
                            // 1. JWK roundtrips: RSA private/public, Ed25519 private/public, EC public raw, Ed25519 public raw, HMAC JWK, AES-KW JWK
                            crypto.subtle.exportKey("jwk", rsaOaep.privateKey).then(function(jwk) {
                                return crypto.subtle.importKey("jwk", jwk, { name: "RSA-OAEP", hash: "SHA-256" }, true, ["decrypt"]);
                            }),
                            crypto.subtle.exportKey("jwk", rsaSign.publicKey).then(function(jwk) {
                                return crypto.subtle.importKey("jwk", jwk, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, true, ["verify"]);
                            }),
                            crypto.subtle.exportKey("jwk", edKp.privateKey).then(function(jwk) {
                                return crypto.subtle.importKey("jwk", jwk, { name: "Ed25519" }, true, ["sign"]);
                            }),
                            crypto.subtle.exportKey("jwk", edKp.publicKey).then(function(jwk) {
                                return crypto.subtle.importKey("jwk", jwk, { name: "Ed25519" }, true, ["verify"]);
                            }),
                            crypto.subtle.exportKey("raw", ecKp.publicKey),
                            crypto.subtle.exportKey("raw", edKp.publicKey),
                            crypto.subtle.exportKey("jwk", hmacKey).then(function(jwk) {
                                return crypto.subtle.importKey("jwk", jwk, { name: "HMAC", hash: "SHA-256" }, true, ["sign"]);
                            }),
                            crypto.subtle.exportKey("jwk", aesKw).then(function(jwk) {
                                return crypto.subtle.importKey("jwk", jwk, { name: "AES-KW" }, true, ["wrapKey", "unwrapKey"]);
                            }),
                            // 2. AES-GCM with AAD & tagLength 96 + auth failure
                            crypto.subtle.encrypt({ name: "AES-GCM", iv: gcmIv, additionalData: aad, tagLength: 96 }, aesGcm, msg).then(function(ct) {
                                return Promise.all([
                                    crypto.subtle.decrypt({ name: "AES-GCM", iv: gcmIv, additionalData: aad, tagLength: 96 }, aesGcm, ct),
                                    crypto.subtle.decrypt({ name: "AES-GCM", iv: gcmIv, tagLength: 96 }, aesGcm, ct).catch(function(e) { return "gcmFail:" + e.name; })
                                ]);
                            }),
                            // 3. AES-CTR 64-bit counter + AES-CBC + AES-KW wrap/unwrap
                            crypto.subtle.encrypt({ name: "AES-CTR", counter: ctrCounter, length: 64 }, aesCtr, msg).then(function(ct) {
                                return crypto.subtle.decrypt({ name: "AES-CTR", counter: ctrCounter, length: 64 }, aesCtr, ct);
                            }),
                            crypto.subtle.encrypt({ name: "AES-CBC", iv: cbcIv }, aesCbc, msg).then(function(ct) {
                                return crypto.subtle.decrypt({ name: "AES-CBC", iv: cbcIv }, aesCbc, ct);
                            }),
                            crypto.subtle.wrapKey("raw", aesGcm, aesKw, "AES-KW").then(function(wrapped) {
                                return crypto.subtle.unwrapKey("raw", wrapped, aesKw, "AES-KW", { name: "AES-GCM", length: 256 }, true, ["encrypt"]);
                            }),
                            // 4. Error branches across export/import/encrypt/decrypt/sign/verify/deriveBits/deriveKey
                            crypto.subtle.exportKey("spki", ecKp.privateKey).catch(function(e) { return "spkiPriv:" + e.name; }),
                            crypto.subtle.exportKey("pkcs8", ecKp.publicKey).catch(function(e) { return "pk8Pub:" + e.name; }),
                            crypto.subtle.exportKey("raw", rsaSign.publicKey).catch(function(e) { return "rawRsa:" + e.name; }),
                            crypto.subtle.exportKey("spki", hmacKey).catch(function(e) { return "spkiSym:" + e.name; }),
                            crypto.subtle.exportKey("bogus", aesGcm).catch(function(e) { return "expBogus:" + e.name; }),
                            crypto.subtle.importKey("jwk", { kty: "oct", k: "AAAAAAAAAAAAAAAAAAAAAA", ext: false }, { name: "AES-GCM" }, true, ["encrypt"]).catch(function(e) { return "extFalse:" + e.name; }),
                            crypto.subtle.importKey("jwk", { kty: "oct", k: "AA" }, { name: "AES-GCM" }, true, ["encrypt"]).catch(function(e) { return "badLen:" + e.name; }),
                            crypto.subtle.importKey("jwk", { kty: "BOGUS" }, { name: "AES-GCM" }, true, ["encrypt"]).catch(function(e) { return "badKty:" + e.name; }),
                            crypto.subtle.encrypt({ name: "AES-GCM", iv: gcmIv, tagLength: 55 }, aesGcm, msg).catch(function(e) { return "badTag:" + e.name; }),
                            crypto.subtle.encrypt({ name: "AES-CBC", iv: new Uint8Array(4) }, aesCbc, msg).catch(function(e) { return "badCbcIv:" + e.name; }),
                            crypto.subtle.encrypt({ name: "AES-KW" }, aesKw, new Uint8Array(7)).catch(function(e) { return "badKwLen:" + e.name; }),
                            crypto.subtle.sign({ name: "RSASSA-PKCS1-v1_5" }, rsaSign.publicKey, msg).catch(function(e) { return "rsaSignPub:" + e.name; }),
                            crypto.subtle.verify({ name: "RSASSA-PKCS1-v1_5" }, rsaSign.privateKey, new Uint8Array(256), msg).catch(function(e) { return "rsaVerPriv:" + e.name; }),
                            crypto.subtle.verify({ name: "ECDSA", hash: "SHA-256" }, ecKp.publicKey, new Uint8Array(4), msg),
                            crypto.subtle.importKey("raw", new Uint8Array(16), "PBKDF2", false, ["deriveBits", "deriveKey"]).then(function(pk) {
                                return Promise.all([
                                    crypto.subtle.deriveBits({ name: "PBKDF2", salt: new Uint8Array(8), iterations: 0, hash: "SHA-256" }, pk, 64).catch(function(e) { return "pbIter:" + e.name; }),
                                    crypto.subtle.deriveBits({ name: "PBKDF2", salt: new Uint8Array(8), iterations: 1, hash: "SHA-256" }, pk, 7).catch(function(e) { return "pbBits:" + e.name; }),
                                    crypto.subtle.deriveKey({ name: "PBKDF2", salt: new Uint8Array(8), iterations: 2, hash: "SHA-256" }, pk, { name: "HMAC", hash: "SHA-256" }, true, ["sign"])
                                ]);
                            })
                        ]);
                    }).then(function(sub) {
                        var gcmPair = sub[8];
                        var pbArr = sub[26];
                        window.__w10Crypto = {
                            done: true,
                            rsaType: sub[0].type,
                            rsaPubType: sub[1].type,
                            edPrivType: sub[2].type,
                            edPubType: sub[3].type,
                            ecRawByte0: new Uint8Array(sub[4])[0],
                            edRawLen: sub[5].byteLength,
                            hmacType: sub[6].type,
                            kwType: sub[7].type,
                            gcmDecLen: gcmPair[0].byteLength,
                            gcmFail: gcmPair[1],
                            ctrDecLen: sub[9].byteLength,
                            cbcDecLen: sub[10].byteLength,
                            unwrappedAlg: sub[11].algorithm.name,
                            errs: sub.slice(12, 25).join(","),
                            ecShortVer: sub[25],
                            pbErrs: pbArr[0] + "," + pbArr[1],
                            pbHmacBits: pbArr[2].algorithm.length
                        };
                    });
                })();
                """.trimIndent()
            )
            pumpWave10CryptoUntil(runtime, "Boolean(window.__w10Crypto && window.__w10Crypto.done)")
            val out = runtime.evaluateJavaScript("JSON.stringify(window.__w10Crypto)").second.orEmpty()
            expect(jsErrors).toEqual(emptyList<String>())
            expect(out.contains("\"done\":true")).toBe(true)
            expect(out.contains("\"rsaType\":\"private\"")).toBe(true)
            expect(out.contains("\"rsaPubType\":\"public\"")).toBe(true)
            expect(out.contains("\"ecRawByte0\":4")).toBe(true)
            expect(out.contains("\"edRawLen\":32")).toBe(true)
            expect(out.contains("\"gcmDecLen\":16")).toBe(true)
            expect(out.contains("\"gcmFail\":\"gcmFail:OperationError\"")).toBe(true)
            expect(out.contains("\"ctrDecLen\":16")).toBe(true)
            expect(out.contains("\"cbcDecLen\":16")).toBe(true)
            expect(out.contains("\"unwrappedAlg\":\"AES-GCM\"")).toBe(true)
            expect(out.contains("\"ecShortVer\":false")).toBe(true)
            expect(out.contains("\"pbErrs\":\"pbIter:OperationError,pbBits:OperationError\"")).toBe(true)
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsCspAndSriSecurityEngine sandbox intersection, effectiveOrigin, allowsStyle/BaseUri/Eval, hostSourceMatches, and SRI verification", timeoutMs = 15_000L) {
        val violations = ArrayList<NjsCspAndSriSecurityEngine.CspViolation>()
        val csp = NjsCspAndSriSecurityEngine("https://app.example.com/sub/index.html") { v ->
            violations.add(v)
        }

        // Empty policies allow everything
        expect(csp.allowsBaseUri("https://other.test/")).toBe(true)
        expect(csp.allowsStyle("https://cdn.example.com/a.css")).toBe(true)
        expect(csp.allowsInlineStyle("body{color:red}")).toBe(true)
        expect(csp.allowsEval()).toBe(true)

        // Parse header policies including sandbox intersection and meta ignored directives
        val doc = WebDomDocument("https://app.example.com/sub/index.html")
        val html = doc.createElement("html")
        val head = doc.createElement("head")
        val meta = doc.createElement("meta").apply {
            setAttribute("http-equiv", "Content-Security-Policy")
            setAttribute("content", "base-uri 'self'; sandbox allow-forms; style-src 'self' 'nonce-s1' https://*.cdn.example.com:*/assets/")
        }
        head.appendChild(meta)
        html.appendChild(head)
        doc.appendChild(html)
        doc.documentElement = html

        csp.applyFromDocumentAndHeaders(
            doc,
            mapOf(
                "Content-Security-Policy" to "default-src 'self'; script-src 'self' 'unsafe-eval' https://[::1]:8443/app.js; style-src 'self' 'nonce-s1' https://*.cdn.example.com:*/assets/; sandbox allow-scripts allow-same-origin, sandbox allow-scripts"
            )
        )
        expect(csp.getPolicies().size).toEqual(3)

        val sb = csp.effectiveSandboxFlags()
        expect(sb != null).toBe(true)
        expect(sb!!.scriptsAllowed).toBe(true)
        expect(sb.allowSameOrigin).toBe(false)
        expect(sb.effectiveOrigin("https://app.example.com/page.html")).toEqual("null")

        // Unsandboxed origin helper checks
        val openSb = NjsCspAndSriSecurityEngine.SandboxPolicy(enabled = false)
        expect(openSb.effectiveOrigin("about:srcdoc", "https://parent.example.com:443/x")).toEqual("https://parent.example.com")
        expect(openSb.effectiveOrigin("about:blank", null)).toEqual("null")
        expect(openSb.effectiveOrigin("ftp://example.com/a")).toEqual("null")

        expect(csp.allowsEval()).toBe(true)
        expect(csp.allowsBaseUri("https://app.example.com/other")).toBe(true)
        expect(csp.allowsBaseUri("https://evil.test/")).toBe(false)
        expect(csp.allowsStyle("https://sub.cdn.example.com:9000/assets/main.css")).toBe(true)
        expect(csp.allowsStyle("https://evil.test/main.css")).toBe(false)
        expect(csp.allowsStyle(null, "body{}", nonce = "s1")).toBe(true)
        expect(csp.allowsInlineStyle("body{}", nonce = "wrong")).toBe(false)
        expect(csp.allowsScript("https://[::1]:8443/app.js")).toBe(true)
        expect(csp.allowsScript("https://[::1]:9999/app.js")).toBe(false)
        expect(violations.isNotEmpty()).toBe(true)

        // SRI integrity checks: empty attr allows, invalid/mismatched rejects
        expect(csp.verifyIntegrity(null, "abc".encodeToByteArray())).toBe(true)
        expect(csp.verifyIntegrity("   ", "abc".encodeToByteArray())).toBe(true)
        expect(csp.verifyIntegrity("sha256-AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=", "abc".encodeToByteArray())).toBe(false)
        expect(csp.verifyIntegrity("md5-abc", "abc".encodeToByteArray())).toBe(true)

        csp.clearPolicies()
        expect(csp.getPolicies().isEmpty()).toBe(true)
    }

    it("covers WebCorsPolicyEvaluator origin normalization, safelisted headers, preflight & response modes", timeoutMs = 15_000L) {
        expect(WebCorsPolicyEvaluator.parseRequestMode("no-cors")).toEqual(WebCorsPolicyEvaluator.RequestMode.NO_CORS)
        expect(WebCorsPolicyEvaluator.parseRequestMode("same-origin")).toEqual(WebCorsPolicyEvaluator.RequestMode.SAME_ORIGIN)
        expect(WebCorsPolicyEvaluator.parseCredentialsMode("include")).toEqual(WebCorsPolicyEvaluator.CredentialsMode.INCLUDE)
        expect(WebCorsPolicyEvaluator.parseCredentialsMode("omit")).toEqual(WebCorsPolicyEvaluator.CredentialsMode.OMIT)

        expect(WebCorsPolicyEvaluator.normalizeOrigin("blob:https://user:pass@Example.COM:443/path?q=1#h")).toEqual("https://example.com")
        expect(WebCorsPolicyEvaluator.normalizeOrigin("http://[::1]:8080/a")).toEqual("http://[::1]:8080")
        expect(WebCorsPolicyEvaluator.normalizeOrigin("http://[::1")).toEqual("null")
        expect(WebCorsPolicyEvaluator.normalizeOrigin("ftp://example.com")).toEqual("null")

        // Safelisted header checks
        expect(WebCorsPolicyEvaluator.isCorsSafelistedRequestHeader("Accept", "application/json")).toBe(true)
        expect(WebCorsPolicyEvaluator.isCorsSafelistedRequestHeader("Accept", "\"unsafe\"")).toBe(false)
        expect(WebCorsPolicyEvaluator.isCorsSafelistedRequestHeader("Accept-Language", "en-US,en;q=0.9")).toBe(true)
        expect(WebCorsPolicyEvaluator.isCorsSafelistedRequestHeader("Content-Type", "text/plain; charset=utf-8")).toBe(true)
        expect(WebCorsPolicyEvaluator.isCorsSafelistedRequestHeader("Content-Type", "application/json")).toBe(false)
        expect(WebCorsPolicyEvaluator.isCorsSafelistedRequestHeader("Range", "bytes=0-100")).toBe(true)
        expect(WebCorsPolicyEvaluator.isCorsSafelistedRequestHeader("Accept", "a".repeat(130))).toBe(false)

        val preflightHdrs = WebCorsPolicyEvaluator.buildPreflightHeaders(
            "https://app.test",
            "put",
            mapOf("X-Custom" to "1", "Authorization" to "Bearer x")
        )
        expect(preflightHdrs["Access-Control-Request-Method"]).toEqual("PUT")
        expect(preflightHdrs["Access-Control-Request-Headers"]).toEqual("authorization, x-custom")

        val pfBadStatus = WebCorsPolicyEvaluator.evaluatePreflightResponse(
            "https://app.test", "PUT", emptyMap(), WebCorsPolicyEvaluator.CredentialsMode.OMIT, 403, emptyMap()
        )
        expect(pfBadStatus.allowed).toBe(false)

        val pfAuthWildcardFail = WebCorsPolicyEvaluator.evaluatePreflightResponse(
            "https://app.test",
            "PUT",
            mapOf("Authorization" to "Bearer t"),
            WebCorsPolicyEvaluator.CredentialsMode.OMIT,
            204,
            mapOf(
                "Access-Control-Allow-Origin" to "*",
                "Access-Control-Allow-Methods" to "PUT",
                "Access-Control-Allow-Headers" to "*"
            )
        )
        expect(pfAuthWildcardFail.allowed).toBe(false)

        val pfOk = WebCorsPolicyEvaluator.evaluatePreflightResponse(
            "https://app.test",
            "PUT",
            mapOf("Authorization" to "Bearer t"),
            WebCorsPolicyEvaluator.CredentialsMode.INCLUDE,
            200,
            mapOf(
                "Access-Control-Allow-Origin" to "https://app.test",
                "Access-Control-Allow-Credentials" to "true",
                "Access-Control-Allow-Methods" to "PUT",
                "Access-Control-Allow-Headers" to "authorization",
                "Access-Control-Max-Age" to "600"
            )
        )
        expect(pfOk.allowed).toBe(true)
        expect(pfOk.maxAgeSeconds).toEqual(600L)

        // Response evaluation across modes
        val sameOriginBlocked = WebCorsPolicyEvaluator.evaluateResponse(
            "https://a.test", "https://b.test/api", "GET",
            mode = WebCorsPolicyEvaluator.RequestMode.SAME_ORIGIN
        )
        expect(sameOriginBlocked.allowed).toBe(false)

        val noCorsBlocked = WebCorsPolicyEvaluator.evaluateResponse(
            "https://a.test", "https://b.test/api", "DELETE",
            mode = WebCorsPolicyEvaluator.RequestMode.NO_CORS
        )
        expect(noCorsBlocked.allowed).toBe(false)

        val noCorsOpaque = WebCorsPolicyEvaluator.evaluateResponse(
            "https://a.test", "https://b.test/api", "GET",
            mode = WebCorsPolicyEvaluator.RequestMode.NO_CORS
        )
        expect(noCorsOpaque.opaque).toBe(true)

        val corsWildcardCredFail = WebCorsPolicyEvaluator.evaluateResponse(
            "https://a.test", "https://b.test/api", "GET",
            mode = WebCorsPolicyEvaluator.RequestMode.CORS,
            credentialsMode = WebCorsPolicyEvaluator.CredentialsMode.INCLUDE,
            responseHeaders = mapOf("Access-Control-Allow-Origin" to "*")
        )
        expect(corsWildcardCredFail.allowed).toBe(false)

        val corsOk = WebCorsPolicyEvaluator.evaluateResponse(
            "https://a.test", "https://b.test/api", "GET",
            mode = WebCorsPolicyEvaluator.RequestMode.CORS,
            credentialsMode = WebCorsPolicyEvaluator.CredentialsMode.OMIT,
            responseHeaders = mapOf(
                "Access-Control-Allow-Origin" to "*",
                "Access-Control-Expose-Headers" to "X-RateLimit",
                "X-RateLimit" to "99",
                "Set-Cookie" to "secret=1",
                "X-Hidden" to "no"
            )
        )
        expect(corsOk.allowed).toBe(true)
        expect(corsOk.exposedHeaders["x-ratelimit"]).toEqual("99")
        expect(corsOk.exposedHeaders.containsKey("set-cookie")).toBe(false)
        expect(corsOk.exposedHeaders.containsKey("x-hidden")).toBe(false)
    }
}
