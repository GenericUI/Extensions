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
import com.nexustools.njs.runtime.ArrayBuffer
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined

private class Wave11WebAuthnProvider(
    override val isSupported: Boolean = true
) : WebAuthnProvider {
    override val backendId: String = "wave11-webauthn"

    var lastCreateOptions: WebAuthnCreateOptions? = null
    var lastGetOptions: WebAuthnGetOptions? = null
    var createError: Throwable? = null
    var getError: Throwable? = null
    var includeOptionalAttestationFields: Boolean = true
    var includeAssertionUserHandle: Boolean = true
    var customExtensions: Map<String, Any?> = emptyMap()

    override suspend fun isUserVerifyingPlatformAuthenticatorAvailable(): Boolean = true

    override suspend fun isConditionalMediationAvailable(): Boolean = true

    override suspend fun create(options: WebAuthnCreateOptions): WebAuthnCredential {
        lastCreateOptions = options
        createError?.let { throw it }

        val rawId = byteArrayOf(0x21, 0x22, 0x23, 0x24)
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
            authenticatorAttachment = if (includeOptionalAttestationFields) "platform" else null,
            response = WebAuthnAttestationResponse(
                clientDataJSON = clientData,
                attestationObject = byteArrayOf(0xA1.toByte(), 0x63, 0x66, 0x6D, 0x74),
                transports = if (includeOptionalAttestationFields) listOf("internal", "usb") else emptyList(),
                authenticatorData = if (includeOptionalAttestationFields) byteArrayOf(0x01, 0x02, 0x03) else null,
                publicKey = if (includeOptionalAttestationFields) byteArrayOf(0x04, 0x05, 0x06) else null,
                publicKeyAlgorithm = if (includeOptionalAttestationFields) -7 else null
            ),
            clientExtensionResults = customExtensions
        )
    }

    override suspend fun get(options: WebAuthnGetOptions): WebAuthnCredential {
        lastGetOptions = options
        getError?.let { throw it }

        val rawId = options.allowCredentials.firstOrNull()?.id ?: byteArrayOf(0x31, 0x32)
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
            authenticatorAttachment = "cross-platform",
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

private fun createWave11WebAuthnRuntime(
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
val wave11WebAuthnBridgeSuite: JestSuiteNode = jestSuite("Wave11WebAuthnBridgeTest") {

    beforeEach {
        WebAuthnExtension.resetForTesting()
        WebViewFeaturePluginRegistry.unregister(WebAuthnWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(WebAuthnWebViewFeaturePlugin.PLUGIN_ID)
        WebAuthnExtension.resetForTesting()
    }

    it("covers plugin decode/encode edge cases, null fields, null userHandle, null-key extension maps, and unregistered runtime", timeoutMs = 15_000L) {
        val provider = Wave11WebAuthnProvider()
        val manager = WebAuthnManager(provider)
        val plugin = WebAuthnWebViewFeaturePlugin(manager)

        val unregRuntime = createWave11WebAuthnRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_WEBAUTHN to false)
        ) { _, _, _ -> null }
        try {
            expect(plugin.hasPendingAsyncWork(unregRuntime)).toBe(false)
        } finally {
            unregRuntime.dispose()
        }

        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-11-wa-host",
            config = WebViewConfig(),
            workerEventEmitter = { _, _, _ -> false }
        )
        plugin.onHostSessionAttached(hostCtx)
        try {
            // BinaryValue.Null payloads
            val nullValCreate = plugin.handleHostPluginRequest(WebAuthnWebViewFeaturePlugin.CMD_CREATE, BinaryValue.Null, hostCtx)!!
            expect(nullValCreate["ok"]?.asBoolean(true)).toBe(false)
            expect(nullValCreate["errorName"]?.asString()).toEqual(WebAuthnUnsupportedException.TYPE_ERROR)

            val nullValGet = plugin.handleHostPluginRequest(WebAuthnWebViewFeaturePlugin.CMD_GET, BinaryValue.Null, hostCtx)!!
            expect(nullValGet["ok"]?.asBoolean(true)).toBe(false)
            expect(nullValGet["errorName"]?.asString()).toEqual(WebAuthnUnsupportedException.TYPE_ERROR)

            // Empty create payload -> fails WebAuthnCreateOptions.validate() with TypeError
            val emptyCreateErr = plugin.handleHostPluginRequest(
                WebAuthnWebViewFeaturePlugin.CMD_CREATE,
                BinaryValue.ofObject(emptyMap()),
                hostCtx
            )!!
            expect(emptyCreateErr["ok"]?.asBoolean(true)).toBe(false)
            expect(emptyCreateErr["errorName"]?.asString()).toEqual(WebAuthnUnsupportedException.TYPE_ERROR)

            // Minimal valid create payload -> omitted optional fields (rp.id/user.displayName/pubKeyCredParams/selection/attestation/origin)
            val minCreate = plugin.handleHostPluginRequest(
                WebAuthnWebViewFeaturePlugin.CMD_CREATE,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "rp" to BinaryValue.ofObject(linkedMapOf("name" to BinaryValue.ofString("MinRP"))),
                        "user" to BinaryValue.ofObject(
                            linkedMapOf(
                                "id" to BinaryValue.ofBytes(byteArrayOf(1)),
                                "name" to BinaryValue.ofString("min-user")
                            )
                        ),
                        "challenge" to BinaryValue.ofBytes(byteArrayOf(9, 8))
                    )
                ),
                hostCtx
            )!!
            expect(minCreate["ok"]?.asBoolean(false)).toBe(true)
            expect(provider.lastCreateOptions?.rp?.name).toEqual("MinRP")
            expect(provider.lastCreateOptions?.rp?.id).toBeNull()
            expect(provider.lastCreateOptions?.user?.displayName).toEqual("")
            expect(provider.lastCreateOptions?.challenge?.size).toBe(2)
            expect(provider.lastCreateOptions?.pubKeyCredParams?.size).toBe(2)
            expect(provider.lastCreateOptions?.attestation).toEqual("none")
            expect(provider.lastCreateOptions?.origin).toBeNull()

            // Non-bytes/non-string challenge -> fails validation with TypeError
            val badChallengeCreate = plugin.handleHostPluginRequest(
                WebAuthnWebViewFeaturePlugin.CMD_CREATE,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "rp" to BinaryValue.ofObject(linkedMapOf("name" to BinaryValue.ofString("RP"))),
                        "user" to BinaryValue.ofObject(
                            linkedMapOf(
                                "id" to BinaryValue.ofBytes(byteArrayOf(1)),
                                "name" to BinaryValue.ofString("u")
                            )
                        ),
                        "challenge" to BinaryValue.ofObject(emptyMap())
                    )
                ),
                hostCtx
            )!!
            expect(badChallengeCreate["ok"]?.asBoolean(true)).toBe(false)
            expect(badChallengeCreate["errorName"]?.asString()).toEqual(WebAuthnUnsupportedException.TYPE_ERROR)

            // Explicit BinaryValue.Null optional fields, partial pubKeyCredParams/descriptors, null-key map in extensions
            val mapWithNullKey = linkedMapOf<Any?, Any?>(null to "ignored", "kept" to 9)
            provider.customExtensions = linkedMapOf("nestedNullKey" to mapWithNullKey)
            val nullFieldsCreatePayload = BinaryValue.ofObject(
                linkedMapOf(
                    "rp" to BinaryValue.ofObject(
                        linkedMapOf(
                            "name" to BinaryValue.ofString("NullFieldRP"),
                            "id" to BinaryValue.Null
                        )
                    ),
                    "user" to BinaryValue.ofObject(
                        linkedMapOf(
                            "id" to BinaryValue.ofBytes(byteArrayOf(5, 6)),
                            "name" to BinaryValue.ofString("null-field-user"),
                            "displayName" to BinaryValue.Null
                        )
                    ),
                    "challenge" to BinaryValue.ofBytes(byteArrayOf(10, 20)),
                    "pubKeyCredParams" to BinaryValue.ofArray(
                        listOf(
                            BinaryValue.ofObject(emptyMap()),
                            BinaryValue.ofObject(linkedMapOf("alg" to BinaryValue.ofInt(-7)))
                        )
                    ),
                    "timeoutMs" to BinaryValue.Null,
                    "excludeCredentials" to BinaryValue.ofArray(
                        listOf(
                            BinaryValue.ofObject(linkedMapOf("type" to BinaryValue.ofString("public-key"))),
                            BinaryValue.ofObject(
                                linkedMapOf(
                                    "id" to BinaryValue.ofBytes(byteArrayOf(1, 2)),
                                    "transports" to BinaryValue.ofArray(
                                        listOf(BinaryValue.ofString(""), BinaryValue.Null, BinaryValue.ofString("usb"))
                                    )
                                )
                            )
                        )
                    ),
                    "authenticatorSelection" to BinaryValue.ofObject(
                        linkedMapOf(
                            "authenticatorAttachment" to BinaryValue.Null,
                            "residentKey" to BinaryValue.Null,
                            "userVerification" to BinaryValue.Null
                        )
                    ),
                    "attestation" to BinaryValue.Null,
                    "origin" to BinaryValue.Null
                )
            )
            val nullFieldsCreateRes = plugin.handleHostPluginRequest(
                WebAuthnWebViewFeaturePlugin.CMD_CREATE,
                nullFieldsCreatePayload,
                hostCtx
            )!!
            expect(nullFieldsCreateRes["ok"]?.asBoolean(false)).toBe(true)
            expect(provider.lastCreateOptions?.pubKeyCredParams?.size).toBe(1)
            expect(provider.lastCreateOptions?.excludeCredentials?.size).toBe(1)
            expect(provider.lastCreateOptions?.excludeCredentials?.firstOrNull()?.type).toEqual("public-key")
            expect(provider.lastCreateOptions?.excludeCredentials?.firstOrNull()?.transports).toEqual(listOf("usb"))
            expect(provider.lastCreateOptions?.authenticatorSelection?.userVerification).toEqual("preferred")
            expect(
                nullFieldsCreateRes["data"]?.get("clientExtensionResults")?.get("nestedNullKey")?.get("kept")?.asInt()
            ).toBe(9)

            // authenticatorSelection: BinaryValue.Null
            val nullSelCreate = plugin.handleHostPluginRequest(
                WebAuthnWebViewFeaturePlugin.CMD_CREATE,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "rp" to BinaryValue.ofObject(linkedMapOf("name" to BinaryValue.ofString("SelRP"))),
                        "user" to BinaryValue.ofObject(
                            linkedMapOf(
                                "id" to BinaryValue.ofBytes(byteArrayOf(3)),
                                "name" to BinaryValue.ofString("sel-user")
                            )
                        ),
                        "challenge" to BinaryValue.ofBytes(byteArrayOf(4)),
                        "authenticatorSelection" to BinaryValue.Null
                    )
                ),
                hostCtx
            )!!
            expect(nullSelCreate["ok"]?.asBoolean(false)).toBe(true)
            expect(provider.lastCreateOptions?.authenticatorSelection).toBeNull()

            // Empty get payload -> TypeError; minimal valid get payload & null userHandle assertion encoding
            val emptyGetErr = plugin.handleHostPluginRequest(
                WebAuthnWebViewFeaturePlugin.CMD_GET,
                BinaryValue.ofObject(emptyMap()),
                hostCtx
            )!!
            expect(emptyGetErr["ok"]?.asBoolean(true)).toBe(false)
            expect(emptyGetErr["errorName"]?.asString()).toEqual(WebAuthnUnsupportedException.TYPE_ERROR)

            provider.includeAssertionUserHandle = false
            provider.customExtensions = emptyMap()
            val minGet = plugin.handleHostPluginRequest(
                WebAuthnWebViewFeaturePlugin.CMD_GET,
                BinaryValue.ofObject(linkedMapOf("challenge" to BinaryValue.ofBytes(byteArrayOf(11)))),
                hostCtx
            )!!
            expect(minGet["ok"]?.asBoolean(false)).toBe(true)
            expect(minGet["data"]?.get("response")?.get("userHandle")).toBeNull()

            // Get payload with BinaryValue.Null optional fields and allowCredentials missing transports
            val nullFieldsGet = plugin.handleHostPluginRequest(
                WebAuthnWebViewFeaturePlugin.CMD_GET,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "challenge" to BinaryValue.ofBytes(byteArrayOf(12)),
                        "timeoutMs" to BinaryValue.Null,
                        "rpId" to BinaryValue.Null,
                        "userVerification" to BinaryValue.Null,
                        "mediation" to BinaryValue.Null,
                        "origin" to BinaryValue.Null,
                        "allowCredentials" to BinaryValue.ofArray(
                            listOf(BinaryValue.ofObject(linkedMapOf("id" to BinaryValue.ofBytes(byteArrayOf(7)))))
                        )
                    )
                ),
                hostCtx
            )!!
            expect(nullFieldsGet["ok"]?.asBoolean(false)).toBe(true)
            expect(provider.lastGetOptions?.allowCredentials?.firstOrNull()?.transports).toEqual(emptyList<String>())

            // WebAuthnUnsupportedException & generic Throwable fallback message
            val validErrCreatePayload = BinaryValue.ofObject(
                linkedMapOf(
                    "rp" to BinaryValue.ofObject(linkedMapOf("name" to BinaryValue.ofString("ErrRP"))),
                    "user" to BinaryValue.ofObject(
                        linkedMapOf(
                            "id" to BinaryValue.ofBytes(byteArrayOf(1)),
                            "name" to BinaryValue.ofString("err-user")
                        )
                    ),
                    "challenge" to BinaryValue.ofBytes(byteArrayOf(2))
                )
            )
            provider.createError = WebAuthnUnsupportedException(
                WebAuthnUnsupportedException.ABORT_ERROR,
                "wave11",
                "Aborted"
            )
            val abortExRes = plugin.handleHostPluginRequest(
                WebAuthnWebViewFeaturePlugin.CMD_CREATE,
                validErrCreatePayload,
                hostCtx
            )!!
            expect(abortExRes["ok"]?.asBoolean(true)).toBe(false)
            expect(abortExRes["errorName"]?.asString()).toEqual(WebAuthnUnsupportedException.ABORT_ERROR)
            expect(abortExRes["message"]?.asString()).toEqual("Aborted")

            provider.createError = IllegalStateException()
            val nullThrowRes = plugin.handleHostPluginRequest(
                WebAuthnWebViewFeaturePlugin.CMD_CREATE,
                validErrCreatePayload,
                hostCtx
            )!!
            expect(nullThrowRes["ok"]?.asBoolean(true)).toBe(false)
            expect(nullThrowRes["message"]?.asString()).toEqual("WebAuthn ceremony aborted.")
            provider.createError = null
        } finally {
            plugin.onHostSessionDetached(hostCtx)
        }
    }

    it("covers JS bridge plainToJsObject, existing store preservation, about:blank origin, array-like objects, BufferSources, epoch cancellation, and raw host errors", timeoutMs = 15_000L) {
        val provider = Wave11WebAuthnProvider()
        val manager = WebAuthnManager(provider)

        // Verify existing navigator.credentials.store preservation when plugin is not pre-registered
        val storeRuntime = createWave11WebAuthnRuntime { _, _, _ -> null }
        try {
            storeRuntime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  navigator.credentials = {
                    store: function(cred) { return 'stored:' + cred.id; }
                  };
                </script></body></html>
                """.trimIndent(),
                "https://store.test/"
            )
            val storePlugin = WebAuthnWebViewFeaturePlugin(manager)
            storePlugin.installWorkerApis(storeRuntime.pluginContext)
            expect(
                storeRuntime.evaluateJavaScript("navigator.credentials.store({ id: 'c1' })").second
            ).toEqual("stored:c1")
        } finally {
            storeRuntime.dispose()
        }

        val plugin = WebAuthnWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-11-wa-js",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        var mode = "real"
        val jsErrors = ArrayList<String>()
        runtime = createWave11WebAuthnRuntime(jsErrors = jsErrors) { reqPluginId, command, payload ->
            when (mode) {
                "minimal" -> when (command) {
                    WebAuthnWebViewFeaturePlugin.CMD_CREATE -> BinaryValue.ofObject(
                        linkedMapOf("ok" to BinaryValue.ofBoolean(true), "data" to BinaryValue.ofObject(emptyMap()))
                    )
                    WebAuthnWebViewFeaturePlugin.CMD_GET -> BinaryValue.ofObject(
                        linkedMapOf(
                            "ok" to BinaryValue.ofBoolean(true),
                            "data" to BinaryValue.ofObject(linkedMapOf("kind" to BinaryValue.ofString("assertion")))
                        )
                    )
                    else -> WebViewFeaturePluginRegistry.find(reqPluginId)?.handleHostPluginRequest(command, payload, hostCtx)
                }
                "errDefault" -> BinaryValue.ofObject(emptyMap())
                "okNoData" -> BinaryValue.ofObject(linkedMapOf("ok" to BinaryValue.ofBoolean(true)))
                "nullHost" -> null
                "throwMsg" -> throw IllegalStateException("Raw WebAuthn host failure")
                "throwNull" -> throw IllegalStateException()
                else -> WebViewFeaturePluginRegistry.find(reqPluginId)?.handleHostPluginRequest(command, payload, hostCtx)
            }
        }

        try {
            // 1. about:blank origin ("null") + non-null authenticatorData/publicKey + plainToJsObject all types + ArrayBuffer/sliced Uint8Array/array-like
            provider.includeOptionalAttestationFields = true
            provider.customExtensions = linkedMapOf(
                "flag" to true,
                "num" to 42,
                "str" to "hello",
                "bytes" to byteArrayOf(9, 8, 7),
                "list" to listOf(1, "two", null),
                "nested" to linkedMapOf("k" to "v", "n" to null),
                "other" to StringBuilder("extObj")
            )
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__wa11 = {};
                  window.__wa11.fnNames = [
                    PublicKeyCredential.name,
                    PublicKeyCredential.isUserVerifyingPlatformAuthenticatorAvailable.name,
                    navigator.credentials.create.name
                  ].join('|');

                  var abUser = new ArrayBuffer(3);
                  new Uint8Array(abUser).set([1, 2, 3]);
                  var chU8 = new Uint8Array(new Uint8Array([10, 20, 30, 40, 50]).buffer, 1, 3);

                  navigator.credentials.create({
                    publicKey: {
                      rp: { name: 'BlankRP', id: null },
                      user: { id: abUser, name: 'blankUser', displayName: undefined },
                      challenge: chU8,
                      pubKeyCredParams: { length: 3, 0: 'not-obj', 1: { type: null, alg: -7 }, 2: { type: 'public-key' } },
                      timeout: null,
                      attestation: undefined,
                      excludeCredentials: [
                        'skip-me',
                        { id: { __bytes: new Uint8Array([4, 5]) }, type: null, transports: [null, undefined, 'usb'] }
                      ],
                      authenticatorSelection: {
                        authenticatorAttachment: null,
                        residentKey: undefined,
                        requireResidentKey: false,
                        userVerification: null
                      }
                    }
                  }).then(function(cred) {
                    var ext = cred.getClientExtensionResults();
                    window.__wa11.extOk = (ext.flag === true) && (ext.num === 42) && (ext.str === 'hello') &&
                      (ext.bytes instanceof ArrayBuffer) && (new Uint8Array(ext.bytes).length === 3) &&
                      (ext.list[0] === 1) && (ext.list[1] === 'two') && (ext.list[2] === undefined) &&
                      (ext.nested.k === 'v') && (ext.nested.n === undefined) && (ext.other === 'extObj');
                    window.__wa11.attMethodsOk = (cred.response.getAuthenticatorData() instanceof ArrayBuffer) &&
                      (new Uint8Array(cred.response.getAuthenticatorData()).length === 3) &&
                      (cred.response.getPublicKey() instanceof ArrayBuffer) &&
                      (new Uint8Array(cred.response.getPublicKey()).length === 3);
                  }).catch(function(e) {
                    window.__wa11.blankErr = e.name + ':' + e.message;
                  });
                </script></body></html>
                """.trimIndent(),
                "about:blank"
            )
            repeat(6) { runtime.stepPeriodicTick(5f) }

            expect(runtime.evaluateJavaScript("window.__wa11.blankErr || ''").second).toEqual("")
            expect(runtime.evaluateJavaScript("window.__wa11.fnNames").second).toEqual(
                "PublicKeyCredential|isUserVerifyingPlatformAuthenticatorAvailable|create"
            )
            expect(runtime.evaluateJavaScript("String(window.__wa11.extOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__wa11.attMethodsOk)").second).toEqual("true")
            expect(provider.lastCreateOptions?.origin).toBeNull()
            expect(provider.lastCreateOptions?.challenge?.contentEquals(byteArrayOf(20, 30, 40))).toBe(true)

            // 2. https origin: JSON parsing edge cases, get() edge cases, detached buffers, polyAb, minimal payloads, host errors
            provider.customExtensions = emptyMap()
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__wa11b = {};
                  function syncErr(fn) {
                    try { fn(); return ''; } catch (e) { return (e && e.name) ? e.name : String(e); }
                  }

                  window.__wa11b.syncJsonErrs = [
                    syncErr(function() { PublicKeyCredential.parseCreationOptionsFromJSON(); }),
                    syncErr(function() { PublicKeyCredential.parseRequestOptionsFromJSON(); })
                  ].join('|');

                  var parsedC = PublicKeyCredential.parseCreationOptionsFromJSON({
                    rp: null,
                    user: { name: 'u1', extra: undefined },
                    challenge: 'AQID',
                    pubKeyCredParams: null,
                    timeout: null,
                    attestation: null,
                    authenticatorSelection: null,
                    excludeCredentials: null
                  });
                  var parsedR1 = PublicKeyCredential.parseRequestOptionsFromJSON({
                    challenge: 'AQID',
                    timeout: null,
                    rpId: null,
                    userVerification: null,
                    allowCredentials: null
                  });
                  var parsedR2 = PublicKeyCredential.parseRequestOptionsFromJSON({
                    challenge: 'AQID',
                    allowCredentials: ['skip', { id: 'AQID', type: 'public-key', transports: null }]
                  });
                  window.__wa11b.jsonOk = (parsedC.rp === undefined) && (parsedC.user.name === 'u1') &&
                    (parsedR1.allowCredentials === undefined) &&
                    (parsedR2.allowCredentials.length === 1) && (parsedR2.allowCredentials[0].type === 'public-key');

                  window.__wa11b.detAb = new ArrayBuffer(4);
                  window.__wa11b.detU8 = new Uint8Array(window.__wa11b.detAb, 1, 2);
                </script></body></html>
                """.trimIndent(),
                "https://webauthn11.test/"
            )

            val wa11bObj = runtime.pluginContext.windowObj.get("__wa11b", Scopable.OR_NULL) as GenericObject
            (wa11bObj.get("detAb", Scopable.OR_NULL) as ArrayBuffer.Instance).detach()

            runtime.evaluateJavaScript(
                """
                Promise.all([
                  navigator.credentials.get().catch(function(e) { return e.name; }),
                  navigator.credentials.get(null).catch(function(e) { return e.name; }),
                  navigator.credentials.get({}).catch(function(e) { return e.name; }),
                  navigator.credentials.get({ publicKey: null }).catch(function(e) { return e.name; }),
                  navigator.credentials.get({ publicKey: { challenge: window.__wa11b.detAb } }).catch(function(e) { return e.name; }),
                  navigator.credentials.get({ publicKey: { challenge: window.__wa11b.detU8 } }).catch(function(e) { return e.name; }),
                  navigator.credentials.create({
                    publicKey: {
                      rp: {},
                      user: { id: { __bytes: new Uint8Array(new ArrayBuffer(2)) } },
                      challenge: new Uint8Array([1]),
                      pubKeyCredParams: null,
                      authenticatorSelection: {}
                    }
                  }).catch(function(e) { return e.name; }),
                  navigator.credentials.create({
                    publicKey: {
                      rp: {},
                      user: { id: new Uint8Array([1]) },
                      challenge: { buffer: null }
                    }
                  }).catch(function(e) { return e.name; }),
                  navigator.credentials.create({
                    publicKey: {
                      rp: {},
                      user: { id: new Uint8Array([1]) },
                      challenge: { buffer: undefined }
                    }
                  }).catch(function(e) { return e.name; })
                ]).then(function(errs) {
                  window.__wa11b.asyncErrs = errs.join('|');
                  return navigator.credentials.get({
                    mediation: null,
                    publicKey: {
                      challenge: { buffer: new ArrayBuffer(4) },
                      timeout: undefined,
                      rpId: null,
                      userVerification: undefined,
                      allowCredentials: {}
                    }
                  });
                }).then(function(assertion) {
                  window.__wa11b.getOk = (assertion instanceof PublicKeyCredential);
                }).catch(function(e) {
                  window.__wa11b.unexpected = e.name + ':' + e.message;
                });
                """.trimIndent()
            )
            repeat(6) { runtime.stepPeriodicTick(5f) }

            expect(runtime.evaluateJavaScript("window.__wa11b.unexpected || ''").second).toEqual("")
            expect(runtime.evaluateJavaScript("window.__wa11b.syncJsonErrs").second).toEqual("TypeError|TypeError")
            expect(runtime.evaluateJavaScript("String(window.__wa11b.jsonOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__wa11b.asyncErrs").second).toEqual(
                "NotSupportedError|NotSupportedError|NotSupportedError|NotSupportedError|TypeError|TypeError|TypeError|TypeError|TypeError"
            )
            expect(runtime.evaluateJavaScript("String(window.__wa11b.getOk)").second).toEqual("true")

            // 3. Minimal BinaryValue responses in buildJsCredential / buildJsAttestationResponse / buildJsAssertionResponse / buildResponseJson
            mode = "minimal"
            runtime.evaluateJavaScript(
                """
                Promise.all([
                  navigator.credentials.create({
                    publicKey: { rp: { name: 'M' }, user: { id: new Uint8Array([1]) }, challenge: new Uint8Array([2]) }
                  }).then(function(c) {
                    var j = c.toJSON();
                    return (c.id === '') && (new Uint8Array(c.rawId).length === 0) &&
                      (c.response.getAuthenticatorData() === null) && (j.response.attestationObject === '');
                  }),
                  navigator.credentials.get({
                    publicKey: { challenge: new Uint8Array([3]) }
                  }).then(function(a) {
                    var j = a.toJSON();
                    return (a.id === '') && (new Uint8Array(a.rawId).length === 0) &&
                      (a.response.userHandle === null) && (j.response.signature === '');
                  })
                ]).then(function(res) {
                  window.__wa11b.minRes = res.join('|');
                });
                """.trimIndent()
            )
            repeat(5) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__wa11b.minRes").second).toEqual("true|true")

            // 4. errDefault, okNoData, nullHost (UVPAA/Conditional -> false), throwMsg, throwNull, DOMException-absent fallback
            mode = "errDefault"
            runtime.evaluateJavaScript(
                "navigator.credentials.get({ publicKey: { challenge: new Uint8Array([1]) } }).catch(function(e) { window.__wa11b.errDef = e.name; });"
            )
            repeat(3) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__wa11b.errDef").second).toEqual("NotAllowedError")

            mode = "okNoData"
            runtime.evaluateJavaScript(
                """
                Promise.all([
                  PublicKeyCredential.isUserVerifyingPlatformAuthenticatorAvailable(),
                  PublicKeyCredential.isConditionalMediationAvailable(),
                  navigator.credentials.create({
                    publicKey: { rp: { name: 'R' }, user: { id: new Uint8Array([1]) }, challenge: new Uint8Array([2]) }
                  }).then(function(c) { return c.id; })
                ]).then(function(r) {
                  window.__wa11b.okNoData = r.join('|');
                });
                """.trimIndent()
            )
            repeat(4) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__wa11b.okNoData").second).toEqual("false|false|")

            mode = "nullHost"
            runtime.evaluateJavaScript(
                """
                Promise.all([
                  PublicKeyCredential.isUserVerifyingPlatformAuthenticatorAvailable(),
                  PublicKeyCredential.isConditionalMediationAvailable()
                ]).then(function(r) {
                  window.__wa11b.nullAvail = r.join('|');
                });
                """.trimIndent()
            )
            repeat(3) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__wa11b.nullAvail").second).toEqual("false|false")

            mode = "throwMsg"
            runtime.evaluateJavaScript(
                "navigator.credentials.get({ publicKey: { challenge: new Uint8Array([1]) } }).catch(function(e) { window.__wa11b.throwMsg = e.name + ':' + e.message; });"
            )
            repeat(3) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__wa11b.throwMsg").second).toEqual("NotAllowedError:Raw WebAuthn host failure")

            mode = "throwNull"
            runtime.evaluateJavaScript(
                "navigator.credentials.get({ publicKey: { challenge: new Uint8Array([1]) } }).catch(function(e) { window.__wa11b.throwNull = e.name; });"
            )
            repeat(3) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__wa11b.throwNull").second).toEqual("NotAllowedError")

            // createDomException fallback when DOMException constructor is unavailable
            runtime.pluginContext.jsGlobal.setHidden("DOMException", Undefined)
            mode = "nullHost"
            runtime.evaluateJavaScript(
                "navigator.credentials.get({ publicKey: { challenge: new Uint8Array([1]) } }).catch(function(e) { window.__wa11b.noDomEx = e.name + ':' + e.message; });"
            )
            repeat(3) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__wa11b.noDomEx").second).toEqual("NotSupportedError:WebAuthn host plugin is unavailable.")

            // 5. Epoch mismatch in asyncHostPromise
            val navObj = runtime.pluginContext.windowObj.get("navigator", Scopable.OR_NULL) as GenericObject
            val credsObj = navObj.get("credentials", Scopable.OR_NULL) as GenericObject
            val preventFn = credsObj.get("preventSilentAccess", Scopable.OR_NULL) as BaseFunction
            preventFn.call(credsObj)
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(true)
            plugin.onDocumentDisposed(runtime.engine)
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(false)
            runtime.stepPeriodicTick(5f)

            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }
}
