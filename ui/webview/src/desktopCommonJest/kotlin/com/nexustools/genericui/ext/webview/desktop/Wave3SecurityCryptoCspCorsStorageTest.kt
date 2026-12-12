package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebViewKNodeBootstrap
import com.nexustools.genericui.ext.webview.desktop.engine.WorkerPlatformServices
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsCspAndSriSecurityEngine
import com.nexustools.genericui.ext.webview.desktop.njs.NjsOriginStoragePersistence
import com.nexustools.genericui.ext.webview.desktop.njs.NjsWebCryptoBridge
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.security.WebCorsPolicyEvaluator
import com.nexustools.knode.KNode
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.buffer.KNodeBufferEncoding
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.model.KNodeFsRmOptions
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined

private fun createWave3Runtime(
    jsErrors: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities(),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

private fun withIsolatedTempDir(prefixName: String, block: (String) -> Unit) {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    val base = WorkerPlatformServices.createCacheDirectory("GenericUI", "webview-cache")
    base.ensureDirectoryExists()
    val prefix = "${base.directoryPath.trimEnd('/', '\\')}${base.fileSeparator}$prefixName-"
    val tempDir = KNode.fs.mkdtempSync(prefix)
    try {
        block(tempDir)
    } finally {
        KNode.fs.rmSync(tempDir, KNodeFsRmOptions(recursive = true, force = true))
    }
}

@JestSuite
val wave3SecurityCryptoCspCorsStorageSuite: JestSuiteNode = jestSuite("Wave3SecurityCryptoCspCorsStorageTest") {

    it("cryptoSubtleSupportsDigestAesGcmHmacImportExportAndKdfViaKNodeCrypto", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave3Runtime(jsErrors)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://crypto.test/")
            val ctx = runtime.pluginContext
            NjsWebCryptoBridge(ctx.jsGlobal, ctx.scheduler, ctx.windowObj).install()

            runtime.evaluateJavaScript(
                """
                (function() {
                  window.__res = { done: false };
                  var uuid = crypto.randomUUID();
                  var rnd = new Uint8Array(16);
                  crypto.getRandomValues(rnd);
                  var rndNonZero = false;
                  for (var i = 0; i < rnd.length; i++) {
                    if (rnd[i] !== 0) rndNonZero = true;
                  }
                  var quotaBlocked = false;
                  try {
                    crypto.getRandomValues(new Uint8Array(65537));
                  } catch (e) {
                    quotaBlocked = (e && e.name === 'QuotaExceededError');
                  }
                  window.__res.uuidOk = (uuid.length === 36 && uuid.charAt(14) === '4');
                  window.__res.rndOk = rndNonZero;
                  window.__res.quotaOk = quotaBlocked;

                  function toHex(ab) {
                    var u = new Uint8Array(ab);
                    var s = '';
                    for (var i = 0; i < u.length; i++) {
                      var h = u[i].toString(16);
                      s += (h.length < 2 ? '0' + h : h);
                    }
                    return s;
                  }

                  var enc = new TextEncoder();
                  var dec = new TextDecoder();

                  crypto.subtle.digest('SHA-256', enc.encode('abc')).then(function(digestBuf) {
                    window.__res.sha256Hex = toHex(digestBuf);
                    return crypto.subtle.generateKey({ name: 'AES-GCM', length: 256 }, true, ['encrypt', 'decrypt']);
                  }).then(function(aesKey) {
                    window.__aesKey = aesKey;
                    var iv = crypto.getRandomValues(new Uint8Array(12));
                    window.__aesIv = iv;
                    return crypto.subtle.encrypt(
                      { name: 'AES-GCM', iv: iv, additionalData: enc.encode('aad-v1') },
                      aesKey,
                      enc.encode('Top Secret Payload!')
                    );
                  }).then(function(ctBuf) {
                    window.__aesCt = ctBuf;
                    return crypto.subtle.decrypt(
                      { name: 'AES-GCM', iv: window.__aesIv, additionalData: enc.encode('aad-v1') },
                      window.__aesKey,
                      ctBuf
                    );
                  }).then(function(ptBuf) {
                    window.__res.aesPlain = dec.decode(new Uint8Array(ptBuf));
                    var tampered = new Uint8Array(window.__aesCt).slice();
                    tampered[0] = tampered[0] ^ 255;
                    return crypto.subtle.decrypt(
                      { name: 'AES-GCM', iv: window.__aesIv, additionalData: enc.encode('aad-v1') },
                      window.__aesKey,
                      tampered
                    ).then(function() {
                      window.__res.tamperRejected = false;
                    }, function() {
                      window.__res.tamperRejected = true;
                    });
                  }).then(function() {
                    return crypto.subtle.exportKey('raw', window.__aesKey);
                  }).then(function(rawAes) {
                    window.__res.rawAesLen = rawAes.byteLength;
                    return crypto.subtle.importKey('raw', rawAes, { name: 'AES-GCM' }, true, ['encrypt', 'decrypt']);
                  }).then(function(reimported) {
                    return crypto.subtle.decrypt(
                      { name: 'AES-GCM', iv: window.__aesIv, additionalData: enc.encode('aad-v1') },
                      reimported,
                      window.__aesCt
                    );
                  }).then(function(pt2) {
                    window.__res.reimportPlain = dec.decode(new Uint8Array(pt2));
                    return crypto.subtle.exportKey('jwk', window.__aesKey);
                  }).then(function(jwk) {
                    window.__res.jwkKty = jwk.kty;
                    window.__res.jwkAlg = jwk.alg;
                    return crypto.subtle.importKey('jwk', jwk, { name: 'AES-GCM' }, false, ['decrypt']);
                  }).then(function(nonExtractable) {
                    return crypto.subtle.exportKey('raw', nonExtractable).then(function() {
                      window.__res.nonExtBlocked = false;
                    }, function() {
                      window.__res.nonExtBlocked = true;
                    });
                  }).then(function() {
                    return crypto.subtle.generateKey({ name: 'HMAC', hash: 'SHA-256' }, true, ['sign', 'verify']);
                  }).then(function(hmacKey) {
                    window.__hmacKey = hmacKey;
                    return crypto.subtle.sign('HMAC', hmacKey, enc.encode('verify-me'));
                  }).then(function(sig) {
                    window.__hmacSig = sig;
                    return crypto.subtle.verify('HMAC', window.__hmacKey, sig, enc.encode('verify-me'));
                  }).then(function(ok) {
                    window.__res.hmacValid = ok;
                    return crypto.subtle.verify('HMAC', window.__hmacKey, window.__hmacSig, enc.encode('tampered'));
                  }).then(function(badOk) {
                    window.__res.hmacTampered = badOk;
                    return crypto.subtle.importKey('raw', enc.encode('password'), 'PBKDF2', false, ['deriveBits']);
                  }).then(function(pbkdfKey) {
                    return crypto.subtle.deriveBits(
                      { name: 'PBKDF2', salt: enc.encode('salt'), iterations: 1, hash: 'SHA-1' },
                      pbkdfKey,
                      160
                    );
                  }).then(function(derived) {
                    window.__res.pbkdf2Hex = toHex(derived);
                    window.__res.done = true;
                  });
                })();
                """.trimIndent()
            )

            for (i in 0 until 20) {
                runtime.stepPeriodicTick(16f)
                if (runtime.evaluateJavaScript("window.__res.done").second == "true") break
            }

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__res.done").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__res.uuidOk").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__res.rndOk").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__res.quotaOk").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__res.sha256Hex").second)
                .toBe("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
            expect(runtime.evaluateJavaScript("window.__res.aesPlain").second).toBe("Top Secret Payload!")
            expect(runtime.evaluateJavaScript("window.__res.tamperRejected").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__res.rawAesLen").second).toBe("32")
            expect(runtime.evaluateJavaScript("window.__res.reimportPlain").second).toBe("Top Secret Payload!")
            expect(runtime.evaluateJavaScript("window.__res.jwkKty").second).toBe("oct")
            expect(runtime.evaluateJavaScript("window.__res.jwkAlg").second).toBe("A256GCM")
            expect(runtime.evaluateJavaScript("window.__res.nonExtBlocked").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__res.hmacValid").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__res.hmacTampered").second).toBe("false")
            expect(runtime.evaluateJavaScript("window.__res.pbkdf2Hex").second)
                .toBe("0c60c80f961f0e71f3a9b524af6012062fe037a6")
        } finally {
            runtime.dispose()
        }
    }

    it("cspPoliciesSriDigestsIframeSandboxAndPostMessageOriginMatchEnforceW3CRules", timeoutMs = 15_000L) {
        WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
        val violations = ArrayList<NjsCspAndSriSecurityEngine.CspViolation>()
        val engine = NjsCspAndSriSecurityEngine(
            currentDocumentUrl = "https://app.example.com/index.html",
            onViolation = { violations.add(it) }
        )

        val inlineCode = "window.__cspOk = true;"
        val inlineSha256 = KNode.crypto.createHash("sha256")
            .update(inlineCode)
            .digest()
            .toString(KNodeBufferEncoding.BASE64)

        engine.resetForDocument(
            documentUrl = "https://app.example.com/index.html",
            headerValues = listOf(
                "default-src 'self'; script-src 'self' 'nonce-sec123' 'sha256-$inlineSha256' https://scripts.example.com; img-src 'self' data: https://*.cdn.example.com"
            )
        )

        // Script evaluation: 'self', external allowed host, blocked host, nonce, sha256, inline without nonce/hash
        expect(engine.allowsScript("https://app.example.com/main.js")).toBe(true)
        expect(engine.allowsScript("https://scripts.example.com/lib.js")).toBe(true)
        expect(engine.allowsScript("https://evil.example.net/xss.js")).toBe(false)
        expect(engine.allowsInlineScript("console.log(1);", nonce = "sec123")).toBe(true)
        expect(engine.allowsInlineScript("console.log(1);", nonce = "wrong")).toBe(false)
        expect(engine.allowsInlineScript(inlineCode, nonce = null)).toBe(true)
        expect(engine.allowsInlineScript("alert(1);", nonce = null)).toBe(false)
        expect(engine.allowsEval()).toBe(false)

        // Img & connect fallback to default-src
        expect(engine.allowsResource("img-src", "data:image/png;base64,AAAA")).toBe(true)
        expect(engine.allowsResource("img-src", "https://media.cdn.example.com/pic.png")).toBe(true)
        expect(engine.allowsResource("img-src", "https://other.example.org/pic.png")).toBe(false)
        expect(engine.allowsResource("connect-src", "https://app.example.com/api")).toBe(true)
        expect(engine.allowsResource("connect-src", "https://api.thirdparty.com/data")).toBe(false)

        expect(violations.size >= 4).toBe(true)
        expect(violations.any { it.effectiveDirective == "connect-src" && it.violatedDirective == "default-src" }).toBe(true)

        // Subresource Integrity (SRI) with real SHA-256 / SHA-384 / SHA-512 + highest-strength rule
        val payload = "console.log('integrity-verified');".encodeToByteArray()
        val sha256B64 = KNode.crypto.createHash("sha256").update(KNodeBuffer.from(payload)).digest().toString(KNodeBufferEncoding.BASE64)
        val sha384B64 = KNode.crypto.createHash("sha384").update(KNodeBuffer.from(payload)).digest().toString(KNodeBufferEncoding.BASE64)
        val sha512B64 = KNode.crypto.createHash("sha512").update(KNodeBuffer.from(payload)).digest().toString(KNodeBufferEncoding.BASE64)

        expect(engine.verifyIntegrity(null, payload)).toBe(true)
        expect(engine.verifyIntegrity("sha256-$sha256B64", payload)).toBe(true)
        expect(engine.verifyIntegrity("sha384-$sha384B64", payload)).toBe(true)
        expect(engine.verifyIntegrity("sha512-$sha512B64", payload)).toBe(true)
        expect(engine.verifyIntegrity("sha256-$sha256B64", "tampered".encodeToByteArray())).toBe(false)
        // Highest-strength algorithm (sha512) MUST govern: valid sha256 + wrong sha512 -> reject; wrong sha256 + valid sha512 -> accept
        expect(engine.verifyIntegrity("sha256-$sha256B64 sha512-AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA==", payload)).toBe(false)
        expect(engine.verifyIntegrity("sha256-AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA= sha512-$sha512B64", payload)).toBe(true)

        // iframe sandbox & srcdoc origin flags
        val noSandbox = engine.parseSandboxFlags(null)
        expect(noSandbox.enabled).toBe(false)
        expect(noSandbox.scriptsAllowed).toBe(true)
        expect(noSandbox.effectiveOrigin("about:srcdoc", "https://app.example.com")).toBe("https://app.example.com")

        val strictSandbox = engine.parseSandboxFlags("")
        expect(strictSandbox.enabled).toBe(true)
        expect(strictSandbox.scriptsAllowed).toBe(false)
        expect(strictSandbox.allowSameOrigin).toBe(false)
        expect(strictSandbox.effectiveOrigin("https://app.example.com/frame.html", "https://app.example.com")).toBe("null")

        val scriptsOnlySandbox = engine.parseSandboxFlags("allow-scripts allow-forms")
        expect(scriptsOnlySandbox.scriptsAllowed).toBe(true)
        expect(scriptsOnlySandbox.allowForms).toBe(true)
        expect(scriptsOnlySandbox.allowSameOrigin).toBe(false)
        expect(scriptsOnlySandbox.effectiveOrigin("about:srcdoc", "https://app.example.com")).toBe("null")

        val sameOriginSandbox = engine.parseSandboxFlags("allow-scripts allow-same-origin")
        expect(sameOriginSandbox.scriptsAllowed).toBe(true)
        expect(sameOriginSandbox.allowSameOrigin).toBe(true)
        expect(sameOriginSandbox.effectiveOrigin("about:srcdoc", "https://app.example.com")).toBe("https://app.example.com")

        // postMessage targetOrigin matcher
        expect(engine.originMatchesTarget("https://other.test", "*")).toBe(true)
        expect(engine.originMatchesTarget("null", "*")).toBe(true)
        expect(engine.originMatchesTarget("https://app.example.com", "/", "https://app.example.com:443")).toBe(true)
        expect(engine.originMatchesTarget("https://other.example.com", "/", "https://app.example.com")).toBe(false)
        expect(engine.originMatchesTarget("null", "/", "https://app.example.com")).toBe(false)
        expect(engine.originMatchesTarget("https://app.example.com:443", "https://app.example.com")).toBe(true)
        expect(engine.originMatchesTarget("http://app.example.com", "https://app.example.com")).toBe(false)

        // SecurityPolicyViolationEvent DOM dispatch
        val jsErrors = ArrayList<String>()
        val runtime = createWave3Runtime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                  <head>
                    <meta http-equiv="Content-Security-Policy" content="default-src 'self'; script-src 'unsafe-inline'">
                  </head>
                  <body>
                    <script>
                      window.__spvFired = false;
                      window.addEventListener('securitypolicyviolation', function(e) {
                        window.__spvFired = true;
                        window.__spvBlocked = e.blockedURI;
                        window.__spvDir = e.violatedDirective;
                      });
                    </script>
                  </body>
                </html>
                """.trimIndent(),
                "https://app.example.com/page.html"
            )
            val ctx = runtime.pluginContext
            val docCsp = NjsCspAndSriSecurityEngine(runtime.engine.document.url)
            docCsp.applyFromDocumentAndHeaders(runtime.engine.document)
            docCsp.installSecurityPolicyViolationEvent(ctx.jsGlobal, ctx.events, ctx.windowObj)
            expect(docCsp.allowsResource("img-src", "https://tracker.bad.example/pixel.gif")).toBe(false)
            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__spvFired").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__spvBlocked").second).toBe("https://tracker.bad.example/pixel.gif")
            expect(runtime.evaluateJavaScript("window.__spvDir").second).toBe("default-src")
        } finally {
            runtime.dispose()
        }
    }

    it("corsEvaluatorEnforcesPreflightCredentialsWildcardAndExposedHeaders", timeoutMs = 15_000L) {
        // Cross-origin & origin normalization
        expect(WebCorsPolicyEvaluator.normalizeOrigin("https://App.Example.com:443/path?x=1")).toBe("https://app.example.com")
        expect(WebCorsPolicyEvaluator.normalizeOrigin("http://localhost:8080/api")).toBe("http://localhost:8080")
        expect(WebCorsPolicyEvaluator.normalizeOrigin("file:///C:/test.html")).toBe("null")
        expect(WebCorsPolicyEvaluator.isCrossOrigin("https://a.test:443", "https://a.test/foo")).toBe(false)
        expect(WebCorsPolicyEvaluator.isCrossOrigin("https://a.test", "https://b.test")).toBe(true)
        expect(WebCorsPolicyEvaluator.isCrossOrigin("null", "null")).toBe(true)

        // Preflight detection
        expect(WebCorsPolicyEvaluator.requiresPreflight("GET", mapOf("Accept" to "application/json"))).toBe(false)
        expect(WebCorsPolicyEvaluator.requiresPreflight("POST", mapOf("Content-Type" to "text/plain; charset=utf-8"))).toBe(false)
        expect(WebCorsPolicyEvaluator.requiresPreflight("POST", mapOf("Content-Type" to "application/json"))).toBe(true)
        expect(WebCorsPolicyEvaluator.requiresPreflight("PUT", emptyMap())).toBe(true)
        expect(WebCorsPolicyEvaluator.requiresPreflight("GET", mapOf("Authorization" to "Bearer tok", "X-Trace" to "1"))).toBe(true)

        val preflightHdrs = WebCorsPolicyEvaluator.buildPreflightHeaders(
            requestOrigin = "https://client.test",
            method = "put",
            requestHeaders = mapOf("Content-Type" to "application/json", "X-Trace" to "abc")
        )
        expect(preflightHdrs["Origin"]).toBe("https://client.test")
        expect(preflightHdrs["Access-Control-Request-Method"]).toBe("PUT")
        expect(preflightHdrs["Access-Control-Request-Headers"]).toBe("content-type, x-trace")

        // Preflight validation
        val preflightOk = WebCorsPolicyEvaluator.evaluatePreflightResponse(
            requestOrigin = "https://client.test",
            method = "PUT",
            requestHeaders = mapOf("Content-Type" to "application/json", "X-Trace" to "abc"),
            credentialsMode = WebCorsPolicyEvaluator.CredentialsMode.INCLUDE,
            preflightStatus = 204,
            responseHeaders = mapOf(
                "Access-Control-Allow-Origin" to "https://client.test",
                "Access-Control-Allow-Credentials" to "true",
                "Access-Control-Allow-Methods" to "GET, PUT, DELETE",
                "Access-Control-Allow-Headers" to "Content-Type, X-Trace"
            )
        )
        expect(preflightOk.allowed).toBe(true)

        val preflightWildcardWithAuth = WebCorsPolicyEvaluator.evaluatePreflightResponse(
            requestOrigin = "https://client.test",
            method = "GET",
            requestHeaders = mapOf("Authorization" to "Bearer secret"),
            credentialsMode = WebCorsPolicyEvaluator.CredentialsMode.OMIT,
            preflightStatus = 200,
            responseHeaders = mapOf(
                "Access-Control-Allow-Origin" to "*",
                "Access-Control-Allow-Headers" to "*"
            )
        )
        expect(preflightWildcardWithAuth.allowed).toBe(false)

        // Response evaluation: wildcard rejected with credentials=include
        val wildcardCreds = WebCorsPolicyEvaluator.evaluateResponse(
            requestOrigin = "https://client.test",
            targetUrl = "https://api.test/data",
            method = "GET",
            mode = WebCorsPolicyEvaluator.RequestMode.CORS,
            credentialsMode = WebCorsPolicyEvaluator.CredentialsMode.INCLUDE,
            responseHeaders = mapOf(
                "Access-Control-Allow-Origin" to "*",
                "Access-Control-Allow-Credentials" to "true"
            )
        )
        expect(wildcardCreds.allowed).toBe(false)

        // Response evaluation: explicit origin + credentials + Access-Control-Expose-Headers
        val corsOk = WebCorsPolicyEvaluator.evaluateResponse(
            requestOrigin = "https://client.test",
            targetUrl = "https://api.test/data",
            method = "GET",
            mode = WebCorsPolicyEvaluator.RequestMode.CORS,
            credentialsMode = WebCorsPolicyEvaluator.CredentialsMode.INCLUDE,
            responseHeaders = mapOf(
                "Access-Control-Allow-Origin" to "https://client.test",
                "Access-Control-Allow-Credentials" to "true",
                "Access-Control-Expose-Headers" to "X-RateLimit-Remaining, X-Request-Id",
                "Content-Type" to "application/json",
                "X-RateLimit-Remaining" to "99",
                "X-Secret-Internal" to "hidden",
                "Set-Cookie" to "sid=123"
            )
        )
        expect(corsOk.allowed).toBe(true)
        expect(corsOk.responseType).toBe("cors")
        expect(corsOk.exposedHeaders["content-type"]).toBe("application/json")
        expect(corsOk.exposedHeaders["x-ratelimit-remaining"]).toBe("99")
        expect(corsOk.exposedHeaders.containsKey("x-secret-internal")).toBe(false)
        expect(corsOk.exposedHeaders.containsKey("set-cookie")).toBe(false)

        // same-origin & no-cors modes
        val sameOriginBlocked = WebCorsPolicyEvaluator.evaluateResponse(
            requestOrigin = "https://client.test",
            targetUrl = "https://api.test/data",
            method = "GET",
            mode = WebCorsPolicyEvaluator.RequestMode.SAME_ORIGIN
        )
        expect(sameOriginBlocked.allowed).toBe(false)

        val noCorsOpaque = WebCorsPolicyEvaluator.evaluateResponse(
            requestOrigin = "https://client.test",
            targetUrl = "https://api.test/image.png",
            method = "GET",
            mode = WebCorsPolicyEvaluator.RequestMode.NO_CORS,
            responseHeaders = mapOf("Content-Type" to "image/png", "X-Custom" to "secret")
        )
        expect(noCorsOpaque.allowed).toBe(true)
        expect(noCorsOpaque.opaque).toBe(true)
        expect(noCorsOpaque.responseType).toBe("opaque")
        expect(noCorsOpaque.exposedHeaders.isEmpty()).toBe(true)
    }

    it("originStoragePersistenceSavesAndReloadsLocalStorageAndIndexedDbIsolatedByOrigin", timeoutMs = 15_000L) {
        withIsolatedTempDir("wave3-storage") { tempDir ->
            val persistence1 = NjsOriginStoragePersistence(customStorageRootDir = tempDir, storageEnabled = true)

            // 1. localStorage save + origin isolation
            persistence1.setLocalStorageItem("https://app-one.test:443/home", "theme", "dark")
            persistence1.setLocalStorageItem("https://app-one.test/other", "token", "abc-123")
            persistence1.setLocalStorageItem("https://app-two.test/", "theme", "light")

            // 2. IndexedDB database save with BinaryValue + NJS round-trip
            val jsErrors = ArrayList<String>()
            val runtime1 = createWave3Runtime(jsErrors)
            val recordBv: BinaryValue
            try {
                runtime1.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://app-one.test/")
                runtime1.evaluateJavaScript(
                    """
                    window.__rec = {
                      id: 42,
                      title: 'Persisted Entry',
                      active: true,
                      tags: ['alpha', 'beta'],
                      payload: new Uint8Array([10, 20, 30, 40]),
                      created: new Date(1700000000000)
                    };
                    """.trimIndent()
                )
                val recJs = runtime1.pluginContext.jsGlobal.get("__rec", Scopable.OR_NULL) ?: Undefined
                recordBv = persistence1.jsValueToBinaryValue(recJs)
            } finally {
                runtime1.dispose()
            }

            val db = NjsOriginStoragePersistence.PersistedDatabase(
                name = "AppDatabase",
                version = 3L,
                stores = listOf(
                    NjsOriginStoragePersistence.PersistedObjectStore(
                        name = "items",
                        keyPath = NjsOriginStoragePersistence.PersistedKeyPath(
                            NjsOriginStoragePersistence.KeyPathKind.SINGLE,
                            listOf("id")
                        ),
                        autoIncrement = true,
                        autoIncrementSeq = 42L,
                        indexes = listOf(
                            NjsOriginStoragePersistence.PersistedIndex(
                                name = "byTitle",
                                keyPath = NjsOriginStoragePersistence.PersistedKeyPath(
                                    NjsOriginStoragePersistence.KeyPathKind.SINGLE,
                                    listOf("title")
                                ),
                                multiEntry = false,
                                unique = true
                            )
                        ),
                        records = listOf(
                            NjsOriginStoragePersistence.PersistedRecord(
                                key = NjsOriginStoragePersistence.PersistedKey.Num(42.0),
                                value = recordBv
                            )
                        )
                    )
                )
            )
            persistence1.saveIndexedDbDatabase("https://app-one.test/", db)

            // 3. Reload from a brand-new NjsOriginStoragePersistence instance
            val persistence2 = NjsOriginStoragePersistence(customStorageRootDir = tempDir, storageEnabled = true)
            val reloadedLs1 = persistence2.loadLocalStorage("https://app-one.test/")
            val reloadedLs2 = persistence2.loadLocalStorage("https://app-two.test/")
            expect(reloadedLs1["theme"]).toBe("dark")
            expect(reloadedLs1["token"]).toBe("abc-123")
            expect(reloadedLs2["theme"]).toBe("light")
            expect(reloadedLs2.containsKey("token")).toBe(false)

            val reloadedDbs1 = persistence2.loadAllIndexedDbDatabases("https://app-one.test/")
            val reloadedDbs2 = persistence2.loadAllIndexedDbDatabases("https://app-two.test/")
            expect(reloadedDbs1.size).toBe(1)
            expect(reloadedDbs2.size).toBe(0)

            val rDb = reloadedDbs1.first()
            expect(rDb.name).toBe("AppDatabase")
            expect(rDb.version).toBe(3L)
            expect(rDb.stores.size).toBe(1)
            val rStore = rDb.stores.first()
            expect(rStore.name).toBe("items")
            expect(rStore.autoIncrement).toBe(true)
            expect(rStore.autoIncrementSeq).toBe(42L)
            expect(rStore.indexes.first().name).toBe("byTitle")
            expect(rStore.indexes.first().unique).toBe(true)
            expect(rStore.records.size).toBe(1)
            expect(rStore.records.first().key).toEqual(NjsOriginStoragePersistence.PersistedKey.Num(42.0))

            // Verify restored BinaryValue -> JS object in a fresh runtime
            val runtime2 = createWave3Runtime(jsErrors)
            try {
                runtime2.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://app-one.test/")
                val restoredJs = persistence2.binaryValueToJsValue(
                    runtime2.pluginContext.jsGlobal,
                    rStore.records.first().value
                )
                runtime2.pluginContext.jsGlobal.setHidden("__restored", restoredJs)
                expect(runtime2.evaluateJavaScript("window.__restored.id + ':' + window.__restored.title + ':' + window.__restored.active").second)
                    .toBe("42:Persisted Entry:true")
                expect(runtime2.evaluateJavaScript("window.__restored.tags.join(',')").second).toBe("alpha,beta")
                expect(runtime2.evaluateJavaScript("window.__restored.payload.length + ':' + window.__restored.payload[2]").second)
                    .toBe("4:30")
                expect(runtime2.evaluateJavaScript("window.__restored.created.getTime()").second)
                    .toBe("1700000000000")
            } finally {
                runtime2.dispose()
            }

            // 4. Verify storageEnabled = false blocks reads & writes
            val disabledPersistence = NjsOriginStoragePersistence(customStorageRootDir = tempDir, storageEnabled = false)
            disabledPersistence.setLocalStorageItem("https://app-one.test/", "blocked", "val")
            expect(disabledPersistence.loadLocalStorage("https://app-one.test/").isEmpty()).toBe(true)
            expect(disabledPersistence.loadIndexedDbDatabase("https://app-one.test/", "AppDatabase")).toBe(null)
            expect(persistence2.loadLocalStorage("https://app-one.test/").containsKey("blocked")).toBe(false)

            // 5. Remove & delete mutations persist
            persistence2.removeLocalStorageItem("https://app-one.test/", "token")
            expect(persistence2.deleteIndexedDbDatabase("https://app-one.test/", "AppDatabase")).toBe(true)
            val persistence3 = NjsOriginStoragePersistence(customStorageRootDir = tempDir, storageEnabled = true)
            expect(persistence3.loadLocalStorage("https://app-one.test/").containsKey("token")).toBe(false)
            expect(persistence3.loadLocalStorage("https://app-one.test/")["theme"]).toBe("dark")
            expect(persistence3.loadAllIndexedDbDatabases("https://app-one.test/").isEmpty()).toBe(true)
            expect(jsErrors).toEqual(emptyList<String>())
        }
    }
}
