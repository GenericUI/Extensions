package com.nexustools.genericui.ext.webview.webauthn

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.webauthn.WebAuthnAssertionResponse
import com.nexustools.knode.webauthn.WebAuthnAttestationResponse
import com.nexustools.knode.webauthn.WebAuthnBase64Url
import com.nexustools.knode.webauthn.WebAuthnCreateOptions
import com.nexustools.knode.webauthn.WebAuthnCredential
import com.nexustools.knode.webauthn.WebAuthnExtension
import com.nexustools.knode.webauthn.WebAuthnGetOptions
import com.nexustools.knode.webauthn.WebAuthnManager
import com.nexustools.knode.webauthn.WebAuthnProvider
import com.nexustools.knode.webauthn.WebAuthnUnsupportedException
import com.nexustools.knode.webauthn.internal.WebAuthnClientDataBuilder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

private class Wave6WebAuthnProvider(
    override val isSupported: Boolean = true
) : WebAuthnProvider {
    override val backendId: String = "wave6-webauthn"

    var lastCreateOptions: WebAuthnCreateOptions? = null
    var lastGetOptions: WebAuthnGetOptions? = null
    var createError: Throwable? = null
    var getError: Throwable? = null
    var includeOptionalAttestationFields: Boolean = false
    var includeAssertionUserHandle: Boolean = true
    var customExtensions: Map<String, Any?> = emptyMap()
    var onCreateEntered: CompletableDeferred<Unit>? = null
    var createGate: CompletableDeferred<Unit>? = null

    override suspend fun isUserVerifyingPlatformAuthenticatorAvailable(): Boolean = false

    override suspend fun isConditionalMediationAvailable(): Boolean = false

    override suspend fun create(options: WebAuthnCreateOptions): WebAuthnCredential {
        lastCreateOptions = options
        onCreateEntered?.complete(Unit)
        createGate?.await()
        createError?.let { throw it }

        val rawId = byteArrayOf(0x11, 0x22, 0x33, 0x44)
        val id = WebAuthnBase64Url.encode(rawId)
        val clientData = WebAuthnClientDataBuilder.buildClientDataJson(
            type = "webauthn.create",
            challenge = options.challenge,
            origin = options.origin
        )
        return WebAuthnCredential(
            id = id,
            rawId = rawId,
            type = "public-key",
            authenticatorAttachment = if (includeOptionalAttestationFields) "cross-platform" else null,
            response = WebAuthnAttestationResponse(
                clientDataJSON = clientData,
                attestationObject = byteArrayOf(0xA1.toByte(), 0x63, 0x66, 0x6D, 0x74),
                transports = if (includeOptionalAttestationFields) listOf("usb", "nfc") else emptyList(),
                authenticatorData = if (includeOptionalAttestationFields) byteArrayOf(0x01, 0x02) else null,
                publicKey = if (includeOptionalAttestationFields) byteArrayOf(0x03, 0x04) else null,
                publicKeyAlgorithm = if (includeOptionalAttestationFields) -257 else null
            ),
            clientExtensionResults = customExtensions
        )
    }

    override suspend fun get(options: WebAuthnGetOptions): WebAuthnCredential {
        lastGetOptions = options
        getError?.let { throw it }

        val rawId = options.allowCredentials.firstOrNull()?.id ?: byteArrayOf(0x55, 0x66)
        val id = WebAuthnBase64Url.encode(rawId)
        val clientData = WebAuthnClientDataBuilder.buildClientDataJson(
            type = "webauthn.get",
            challenge = options.challenge,
            origin = options.origin
        )
        return WebAuthnCredential(
            id = id,
            rawId = rawId,
            type = "public-key",
            authenticatorAttachment = null,
            response = WebAuthnAssertionResponse(
                clientDataJSON = clientData,
                authenticatorData = byteArrayOf(0x10, 0x20),
                signature = byteArrayOf(0xCA.toByte(), 0xFE.toByte()),
                userHandle = if (includeAssertionUserHandle) byteArrayOf(0x0A, 0x0B) else null
            ),
            clientExtensionResults = customExtensions
        )
    }
}

private fun createWave6WebAuthnRuntime(
    capabilities: WebViewResolvedCapabilities = WebViewResolvedCapabilities.withOverrides(
        WebViewCapabilities.FEATURE_WEBAUTHN to true
    ),
    jsErrors: MutableList<String> = ArrayList(),
    onHostPluginRequest: (pluginId: String, command: String, payload: BinaryValue?) -> BinaryValue?
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = capabilities,
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
        onHostPluginRequest = onHostPluginRequest
    )
}

@JestSuite
val wave6WebAuthnBridgeSuite: JestSuiteNode = jestSuite("Wave6WebAuthnBridgeTest") {

    beforeEach {
        WebAuthnExtension.resetForTesting()
        WebViewFeaturePluginRegistry.unregister(WebAuthnWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(WebAuthnWebViewFeaturePlugin.PLUGIN_ID)
        WebAuthnExtension.resetForTesting()
    }

    it("covers plugin payload validation, extension encoding, error mapping, and session-detach cancellation", timeoutMs = 15_000L) {
        val provider = Wave6WebAuthnProvider()
        val manager = WebAuthnManager(provider)
        val plugin = WebAuthnWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-wa-host-1",
            config = WebViewConfig(),
            workerEventEmitter = { _, _, _ -> false }
        )
        plugin.onHostSessionAttached(hostCtx)

        try {
            // Unknown command returns null
            expect(plugin.handleHostPluginRequest("webauthn.unknown", null, hostCtx)).toBeNull()

            // Null payloads return TypeError error objects
            val nullCreateRes = plugin.handleHostPluginRequest(WebAuthnWebViewFeaturePlugin.CMD_CREATE, null, hostCtx)!!
            expect(nullCreateRes["ok"]?.asBoolean(true)).toBe(false)
            expect(nullCreateRes["errorName"]?.asString()).toEqual(WebAuthnUnsupportedException.TYPE_ERROR)

            val nullGetRes = plugin.handleHostPluginRequest(WebAuthnWebViewFeaturePlugin.CMD_GET, null, hostCtx)!!
            expect(nullGetRes["ok"]?.asBoolean(true)).toBe(false)
            expect(nullGetRes["errorName"]?.asString()).toEqual(WebAuthnUnsupportedException.TYPE_ERROR)

            // Base64url string bytes decoding + empty pubKeyCredParams fallback + diverse extension value types
            provider.customExtensions = linkedMapOf(
                "flag" to true,
                "count" to 7,
                "bigCount" to 1234567890123L,
                "ratio" to 1.25,
                "floatVal" to 2.5f,
                "label" to "ok",
                "raw" to byteArrayOf(1, 2),
                "nested" to linkedMapOf("inner" to "v", "empty" to null),
                "items" to listOf(1, "two", null),
                "other" to StringBuilder("sb")
            )
            val createPayload = BinaryValue.ofObject(
                linkedMapOf(
                    "rp" to BinaryValue.ofObject(linkedMapOf("name" to BinaryValue.ofString("RP"))),
                    "user" to BinaryValue.ofObject(
                        linkedMapOf(
                            "id" to BinaryValue.ofString("AQID"),
                            "name" to BinaryValue.ofString("u"),
                            "displayName" to BinaryValue.ofString("U")
                        )
                    ),
                    "challenge" to BinaryValue.ofString("BAUG"),
                    "pubKeyCredParams" to BinaryValue.ofArray(emptyList())
                )
            )
            val okCreate = plugin.handleHostPluginRequest(WebAuthnWebViewFeaturePlugin.CMD_CREATE, createPayload, hostCtx)!!
            expect(okCreate["ok"]?.asBoolean(false)).toBe(true)
            expect(provider.lastCreateOptions?.pubKeyCredParams?.size).toBe(2)
            expect(provider.lastCreateOptions?.challenge?.contentEquals(byteArrayOf(4, 5, 6))).toBe(true)
            val extOut = okCreate["data"]?.get("clientExtensionResults")
            expect(extOut?.get("bigCount")?.asLong()).toEqual(1234567890123L)
            expect(extOut?.get("other")?.asString()).toEqual("sb")

            // WebAuthnUnsupportedException & generic Throwable error mapping
            provider.getError = WebAuthnUnsupportedException(
                WebAuthnUnsupportedException.SECURITY_ERROR,
                "wave6",
                "RP ID mismatch"
            )
            val secErr = plugin.handleHostPluginRequest(
                WebAuthnWebViewFeaturePlugin.CMD_GET,
                BinaryValue.ofObject(linkedMapOf("challenge" to BinaryValue.ofBytes(byteArrayOf(1, 2)))),
                hostCtx
            )!!
            expect(secErr["ok"]?.asBoolean(true)).toBe(false)
            expect(secErr["errorName"]?.asString()).toEqual(WebAuthnUnsupportedException.SECURITY_ERROR)

            provider.getError = null
            provider.createError = IllegalStateException("Unexpected failure")
            val genericErr = plugin.handleHostPluginRequest(
                WebAuthnWebViewFeaturePlugin.CMD_CREATE,
                createPayload,
                hostCtx
            )!!
            expect(genericErr["ok"]?.asBoolean(true)).toBe(false)
            expect(genericErr["errorName"]?.asString()).toEqual(WebAuthnUnsupportedException.NOT_ALLOWED_ERROR)

            // Active job cancellation on onHostSessionDetached
            provider.createError = null
            val entered = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            provider.onCreateEntered = entered
            provider.createGate = gate
            var capturedCancel: Boolean = false
            runBlocking {
                val job = CoroutineScope(Dispatchers.Default).launch {
                    val res = plugin.handleHostPluginRequest(
                        WebAuthnWebViewFeaturePlugin.CMD_CREATE,
                        createPayload,
                        hostCtx
                    )
                    if (res?.get("ok")?.asBoolean(true) == false) {
                        capturedCancel = true
                    }
                }
                entered.await()
                plugin.onHostSessionDetached(hostCtx)
                job.join()
            }
            expect(capturedCancel).toBe(true)
        } finally {
            plugin.onHostSessionDetached(hostCtx)
        }
    }

    it("exercises JS error paths, typed-array BufferSources, JSON parsing failures, assertion toJSON, and illegal constructors", timeoutMs = 15_000L) {
        val provider = Wave6WebAuthnProvider()
        val manager = WebAuthnManager(provider)
        val plugin = WebAuthnWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-wa-js-1",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        var sawPendingInsideHook = false
        var checkPendingHook = false
        runtime = createWave6WebAuthnRuntime(jsErrors = jsErrors) { reqPluginId, command, payload ->
            if (checkPendingHook && command == WebAuthnWebViewFeaturePlugin.CMD_UVPAA && plugin.hasPendingAsyncWork(runtime)) {
                sawPendingInsideHook = true
            }
            WebViewFeaturePluginRegistry.find(reqPluginId)
                ?.handleHostPluginRequest(command, payload, hostCtx)
        }
        try {
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(false)

            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__wa6 = { errs: {} };
                  function syncErr(fn) {
                    try { fn(); return ''; } catch (e) { return (e && e.name) ? e.name : String(e); }
                  }
                  window.__wa6.illegal = [
                    syncErr(function() { Credential(); }),
                    syncErr(function() { new Credential(); }),
                    syncErr(function() { PublicKeyCredential(); }),
                    syncErr(function() { new PublicKeyCredential(); }),
                    syncErr(function() { new AuthenticatorResponse(); }),
                    syncErr(function() { new AuthenticatorAttestationResponse(); }),
                    syncErr(function() { new AuthenticatorAssertionResponse(); }),
                    syncErr(function() { new CredentialsContainer(); })
                  ].join('|');

                  window.__wa6.jsonErrs = [
                    syncErr(function() { PublicKeyCredential.parseCreationOptionsFromJSON('bad'); }),
                    syncErr(function() { PublicKeyCredential.parseCreationOptionsFromJSON({ rp: { name: 'x' }, challenge: 'AQID' }); }),
                    syncErr(function() { PublicKeyCredential.parseCreationOptionsFromJSON({ user: { id: '!!!' }, challenge: 'AQID' }); }),
                    syncErr(function() { PublicKeyCredential.parseCreationOptionsFromJSON({ user: { id: 'AQID' } }); }),
                    syncErr(function() { PublicKeyCredential.parseCreationOptionsFromJSON({ user: { id: 'AQID' }, challenge: '@@@' }); }),
                    syncErr(function() { PublicKeyCredential.parseRequestOptionsFromJSON(123); }),
                    syncErr(function() { PublicKeyCredential.parseRequestOptionsFromJSON({}); }),
                    syncErr(function() { PublicKeyCredential.parseRequestOptionsFromJSON({ challenge: '***' }); }),
                    syncErr(function() { PublicKeyCredential.parseRequestOptionsFromJSON({ challenge: 'AQID', allowCredentials: [{ id: '%%%' }] }); })
                  ].join('|');

                  var parsedCreateFull = PublicKeyCredential.parseCreationOptionsFromJSON({
                    rp: { name: 'Full RP', id: 'example.test' },
                    user: { id: 'AQID', name: 'alice', displayName: 'Alice' },
                    challenge: 'BAUG',
                    pubKeyCredParams: [{ type: 'public-key', alg: -7 }],
                    timeout: 5000,
                    attestation: 'direct',
                    authenticatorSelection: { requireResidentKey: true, userVerification: 'discouraged' },
                    excludeCredentials: [{ type: 'public-key', id: 'AQID', transports: ['usb'] }]
                  });
                  var parsedReqFull = PublicKeyCredential.parseRequestOptionsFromJSON({
                    challenge: 'BAUG',
                    timeout: 4500,
                    rpId: 'example.test',
                    userVerification: 'required',
                    allowCredentials: [{ id: 'AQID', transports: ['internal'] }]
                  });
                  window.__wa6.parsedFullOk = (parsedCreateFull.excludeCredentials[0].id instanceof ArrayBuffer) &&
                    (parsedReqFull.allowCredentials[0].id instanceof ArrayBuffer) &&
                    parsedCreateFull.timeout === 5000 &&
                    parsedReqFull.userVerification === 'required';

                  Promise.all([
                    navigator.credentials.create().catch(function(e) { return e.name; }),
                    navigator.credentials.create({}).catch(function(e) { return e.name; }),
                    navigator.credentials.create({ publicKey: {} }).catch(function(e) { return e.name; }),
                    navigator.credentials.create({ publicKey: { rp: { name: 'R' } } }).catch(function(e) { return e.name; }),
                    navigator.credentials.create({ publicKey: { rp: { name: 'R' }, user: { id: new Uint8Array([1]) } } }).catch(function(e) { return e.name; }),
                    navigator.credentials.create({ publicKey: { rp: { name: 'R' }, user: { id: new Uint8Array([1]) }, challenge: 'not-buf' } }).catch(function(e) { return e.name; })
                  ]).then(function(list) {
                    window.__wa6.createErrs = list.join('|');
                  });

                  navigator.credentials.create({
                    publicKey: parsedCreateFull
                  }).then(function(cred) {
                    window.__wa6.nullAttest = [
                      cred.authenticatorAttachment === null,
                      cred.response.getAuthenticatorData() === null,
                      cred.response.getPublicKey() === null,
                      cred.response.getPublicKeyAlgorithm() === null
                    ].join('|');
                    return navigator.credentials.get({
                      mediation: 'optional',
                      publicKey: {
                        challenge: new Uint16Array([0x0102, 0x0304]),
                        timeout: 1500,
                        userVerification: 'preferred',
                        allowCredentials: [
                          { type: 'public-key', id: new Uint32Array([0x04030201]) }
                        ]
                      }
                    });
                  }).then(function(assertion) {
                    var j = assertion.toJSON();
                    window.__wa6.assertJsonOk = (typeof j.response.authenticatorData === 'string') &&
                      (typeof j.response.signature === 'string') &&
                      (typeof j.response.userHandle === 'string') &&
                      (assertion.response.userHandle instanceof ArrayBuffer);
                    return navigator.credentials.create({
                      publicKey: {
                        rp: { name: 'R2' },
                        user: { id: new Float32Array([1.0]), name: 'f32' },
                        challenge: new DataView(new Uint8Array([9, 8, 7, 6]).buffer, 1, 2),
                        excludeCredentials: [
                          { id: new Float64Array([2.0]), transports: ['ble'] }
                        ]
                      }
                    });
                  }).then(function(c2) {
                    window.__wa6.typedOk = (c2 instanceof PublicKeyCredential);
                  }).catch(function(e) {
                    window.__wa6.unexpectedErr = e.name + ':' + e.message;
                  });
                </script></body></html>
                """.trimIndent(),
                "https://example.test/wave6"
            )
            repeat(8) { runtime.stepPeriodicTick(5f) }
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(false)

            // Queue two async WebAuthn calls back-to-back so pendingAsyncOps is > 0 during the first host request
            checkPendingHook = true
            runtime.evaluateJavaScript(
                "PublicKeyCredential.isUserVerifyingPlatformAuthenticatorAvailable(); PublicKeyCredential.isConditionalMediationAvailable();"
            )
            checkPendingHook = false
            expect(sawPendingInsideHook).toBe(true)
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(false)

            expect(runtime.evaluateJavaScript("window.__wa6.unexpectedErr || ''").second).toEqual("")
            expect(runtime.evaluateJavaScript("window.__wa6.illegal").second).toEqual(
                List(8) { "TypeError" }.joinToString("|")
            )
            expect(runtime.evaluateJavaScript("window.__wa6.jsonErrs").second).toEqual(
                "TypeError|TypeError|EncodingError|TypeError|EncodingError|TypeError|TypeError|EncodingError|EncodingError"
            )
            expect(runtime.evaluateJavaScript("String(window.__wa6.parsedFullOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__wa6.createErrs").second).toEqual(
                "NotSupportedError|NotSupportedError|TypeError|TypeError|TypeError|TypeError"
            )
            expect(runtime.evaluateJavaScript("window.__wa6.nullAttest").second).toEqual("true|true|true|true")
            expect(runtime.evaluateJavaScript("String(window.__wa6.assertJsonOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__wa6.typedOk)").second).toEqual("true")
            expect(provider.lastCreateOptions?.challenge?.contentEquals(byteArrayOf(8, 7))).toBe(true)
            expect(provider.lastGetOptions?.challenge?.contentEquals(byteArrayOf(2, 1, 4, 3))).toBe(true)
            expect(provider.lastGetOptions?.mediation).toEqual("optional")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }

    it("handles rawIdBase64Url fallback, null userHandle, unavailable host plugin, and rejected host response", timeoutMs = 15_000L) {
        WebAuthnWebViewExtension.register()
        var mode = "rawIdBase64Url"
        val runtime = createWave6WebAuthnRuntime { _, command, _ ->
            when {
                mode == "nullHost" -> null
                mode == "errHost" -> BinaryValue.ofObject(
                    linkedMapOf(
                        "ok" to BinaryValue.ofBoolean(false),
                        "errorName" to BinaryValue.ofString("InvalidStateError"),
                        "message" to BinaryValue.ofString("Host rejected")
                    )
                )
                command == WebAuthnWebViewFeaturePlugin.CMD_GET -> BinaryValue.ofObject(
                    linkedMapOf(
                        "ok" to BinaryValue.ofBoolean(true),
                        "data" to BinaryValue.ofObject(
                            linkedMapOf(
                                "id" to BinaryValue.ofString("AQID"),
                                "rawIdBase64Url" to BinaryValue.ofString("AQID"),
                                "type" to BinaryValue.ofString("public-key"),
                                "kind" to BinaryValue.ofString("assertion"),
                                "response" to BinaryValue.ofObject(
                                    linkedMapOf(
                                        "clientDataJSON" to BinaryValue.ofBytes(byteArrayOf(1)),
                                        "authenticatorData" to BinaryValue.ofBytes(byteArrayOf(2)),
                                        "signature" to BinaryValue.ofBytes(byteArrayOf(3))
                                    )
                                )
                            )
                        )
                    )
                )
                else -> BinaryValue.ofObject(linkedMapOf("ok" to BinaryValue.ofBoolean(false)))
            }
        }
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__wa6b = {};
                  navigator.credentials.get({
                    publicKey: { challenge: new Uint8Array([1, 2]) }
                  }).then(function(a) {
                    var j = a.toJSON();
                    window.__wa6b.ok = (new Uint8Array(a.rawId).length === 3) &&
                      (a.response.userHandle === null) &&
                      (j.response.userHandle === undefined);
                  }).catch(function(e) {
                    window.__wa6b.err1 = e.name;
                  });
                </script></body></html>
                """.trimIndent(),
                "https://example.test/fallback"
            )
            repeat(4) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("String(window.__wa6b.ok)").second).toEqual("true")

            mode = "nullHost"
            runtime.evaluateJavaScript(
                "navigator.credentials.get({ publicKey: { challenge: new Uint8Array([1]) } }).catch(function(e) { window.__wa6b.nullHostErr = e.name; });"
            )
            repeat(3) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__wa6b.nullHostErr").second).toEqual("NotSupportedError")

            mode = "errHost"
            runtime.evaluateJavaScript(
                "navigator.credentials.get({ publicKey: { challenge: new Uint8Array([1]) } }).catch(function(e) { window.__wa6b.errHostName = e.name + ':' + e.message; });"
            )
            repeat(3) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__wa6b.errHostName").second).toEqual("InvalidStateError:Host rejected")
        } finally {
            runtime.dispose()
        }
    }
}
