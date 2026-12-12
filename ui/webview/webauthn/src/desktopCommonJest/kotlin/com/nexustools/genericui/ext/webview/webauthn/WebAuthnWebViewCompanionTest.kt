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

private class FakeWebViewWebAuthnProvider(
    override val isSupported: Boolean = true,
    var uvpaaAvailable: Boolean = true,
    var conditionalAvailable: Boolean = true
) : WebAuthnProvider {
    override val backendId: String = "fake-webview-webauthn"
    private val creds = linkedMapOf<String, ByteArray>()

    override suspend fun isUserVerifyingPlatformAuthenticatorAvailable(): Boolean = uvpaaAvailable

    override suspend fun isConditionalMediationAvailable(): Boolean = conditionalAvailable

    override suspend fun create(options: WebAuthnCreateOptions): WebAuthnCredential {
        val rawId = byteArrayOf(0x01, 0x23, 0x45, 0x67, 0x89.toByte(), 0xAB.toByte(), 0xCD.toByte(), 0xEF.toByte())
        val id = WebAuthnBase64Url.encode(rawId)
        creds[id] = options.user.id.copyOf()
        val clientData = WebAuthnClientDataBuilder.buildClientDataJson(
            type = "webauthn.create",
            challenge = options.challenge,
            origin = options.origin
        )
        return WebAuthnCredential(
            id = id,
            rawId = rawId,
            type = "public-key",
            authenticatorAttachment = options.authenticatorSelection?.authenticatorAttachment ?: "platform",
            response = WebAuthnAttestationResponse(
                clientDataJSON = clientData,
                attestationObject = byteArrayOf(0xA1.toByte(), 0x63, 0x66, 0x6D, 0x74),
                transports = listOf("internal"),
                authenticatorData = byteArrayOf(0x10, 0x20, 0x30),
                publicKey = byteArrayOf(0x30, 0x59),
                publicKeyAlgorithm = -7
            ),
            clientExtensionResults = mapOf("credProps" to mapOf("rk" to true))
        )
    }

    override suspend fun get(options: WebAuthnGetOptions): WebAuthnCredential {
        val rawId = options.allowCredentials.firstOrNull()?.id
            ?: throw WebAuthnUnsupportedException(WebAuthnUnsupportedException.NOT_ALLOWED_ERROR, backendId, "No allowCredentials provided")
        val id = WebAuthnBase64Url.encode(rawId)
        val userHandle = creds[id] ?: byteArrayOf(0x09, 0x08)
        val clientData = WebAuthnClientDataBuilder.buildClientDataJson(
            type = "webauthn.get",
            challenge = options.challenge,
            origin = options.origin
        )
        return WebAuthnCredential(
            id = id,
            rawId = rawId,
            type = "public-key",
            authenticatorAttachment = "platform",
            response = WebAuthnAssertionResponse(
                clientDataJSON = clientData,
                authenticatorData = byteArrayOf(0x40, 0x50, 0x60),
                signature = byteArrayOf(0xDE.toByte(), 0xAD.toByte(), 0xBE.toByte(), 0xEF.toByte()),
                userHandle = userHandle
            )
        )
    }
}

private fun createWebAuthnTestRuntime(
    capabilities: WebViewResolvedCapabilities = WebViewResolvedCapabilities(),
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
val webAuthnWebViewCompanionSuite: JestSuiteNode = jestSuite("WebAuthnWebViewCompanionTest") {

    beforeEach {
        WebAuthnExtension.resetForTesting()
        WebViewFeaturePluginRegistry.unregister(WebAuthnWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(WebAuthnWebViewFeaturePlugin.PLUGIN_ID)
        WebAuthnExtension.resetForTesting()
    }

    it("gates navigator.credentials and PublicKeyCredential APIs when capabilities.webAuthn is false", timeoutMs = 15_000L) {
        WebAuthnWebViewExtension.register()
        expect(WebViewFeaturePluginRegistry.find(WebAuthnWebViewFeaturePlugin.PLUGIN_ID)).toBeNotNull()

        val jsErrors = ArrayList<String>()
        val runtime = createWebAuthnTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_WEBAUTHN to false),
            jsErrors = jsErrors,
            onHostPluginRequest = { _, _, _ -> null }
        )
        try {
            val res = runtime.evaluateJavaScript(
                listOf(
                    "typeof navigator.credentials",
                    "typeof PublicKeyCredential",
                    "typeof Credential",
                    "typeof AuthenticatorAttestationResponse",
                    "typeof AuthenticatorAssertionResponse"
                ).joinToString(" + '|' + ")
            ).second
            expect(res).toEqual("undefined|undefined|undefined|undefined|undefined")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("bridges UVPAA, navigator.credentials.create/get, JSON parsing, toJSON, and multi-navigation loadHtml resilience", timeoutMs = 15_000L) {
        val manager = WebAuthnManager(FakeWebViewWebAuthnProvider())
        val plugin = WebAuthnWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-webauthn-1",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createWebAuthnTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_WEBAUTHN to true),
            jsErrors = jsErrors,
            onHostPluginRequest = { reqPluginId, command, payload ->
                WebViewFeaturePluginRegistry.find(reqPluginId)
                    ?.handleHostPluginRequest(command, payload, hostCtx)
            }
        )
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__wa = {};
                  PublicKeyCredential.isUserVerifyingPlatformAuthenticatorAvailable().then(function(v) {
                    window.__wa.uvpaa = v;
                  });
                  PublicKeyCredential.isConditionalMediationAvailable().then(function(c) {
                    window.__wa.cond = c;
                  });
                  var parsedCreate = PublicKeyCredential.parseCreationOptionsFromJSON({
                    rp: { name: 'Example RP', id: 'example.test' },
                    user: { id: 'AQIDBA', name: 'alice', displayName: 'Alice' },
                    challenge: 'ChQeKA',
                    pubKeyCredParams: [{ type: 'public-key', alg: -7 }],
                    authenticatorSelection: { authenticatorAttachment: 'platform', residentKey: 'required', userVerification: 'required' }
                  });
                  window.__wa.parsedChallengeOk = (parsedCreate.challenge instanceof ArrayBuffer) && (new Uint8Array(parsedCreate.challenge).length === 4);

                  navigator.credentials.create({ publicKey: parsedCreate }).then(function(cred) {
                    window.__wa.createdCred = cred;
                    window.__wa.createTypes = [
                      cred instanceof Credential,
                      cred instanceof PublicKeyCredential,
                      cred.response instanceof AuthenticatorResponse,
                      cred.response instanceof AuthenticatorAttestationResponse,
                      cred.rawId instanceof ArrayBuffer,
                      cred.type,
                      cred.authenticatorAttachment,
                      cred.response.getTransports().join(','),
                      cred.response.getPublicKeyAlgorithm(),
                      cred.getClientExtensionResults().credProps.rk,
                      cred.toJSON().id === cred.id
                    ].join('|');

                    var reqOpts = PublicKeyCredential.parseRequestOptionsFromJSON({
                      challenge: 'AQIDBA',
                      rpId: 'example.test',
                      allowCredentials: [{ type: 'public-key', id: cred.id, transports: ['internal'] }]
                    });
                    return navigator.credentials.get({ publicKey: reqOpts });
                  }).then(function(assertion) {
                    var sig = new Uint8Array(assertion.response.signature);
                    window.__wa.getTypes = [
                      assertion instanceof PublicKeyCredential,
                      assertion.response instanceof AuthenticatorAssertionResponse,
                      assertion.response.authenticatorData instanceof ArrayBuffer,
                      assertion.response.userHandle instanceof ArrayBuffer,
                      sig[0],
                      sig[3],
                      assertion.id === window.__wa.createdCred.id
                    ].join('|');
                    return navigator.credentials.preventSilentAccess();
                  }).then(function() {
                    window.__wa.done = true;
                  }).catch(function(e) {
                    window.__wa.err = e.name + ':' + e.message;
                  });
                </script></body></html>
                """.trimIndent(),
                "https://example.test/login"
            )
            repeat(6) { runtime.stepPeriodicTick(5f) }

            expect(runtime.evaluateJavaScript("window.__wa.err || ''").second).toEqual("")
            expect(runtime.evaluateJavaScript("String(window.__wa.uvpaa)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__wa.cond)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__wa.parsedChallengeOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__wa.createTypes").second).toEqual(
                "true|true|true|true|true|public-key|platform|internal|-7|true|true"
            )
            expect(runtime.evaluateJavaScript("window.__wa.getTypes").second).toEqual(
                "true|true|true|true|222|239|true"
            )
            expect(runtime.evaluateJavaScript("String(window.__wa.done)").second).toEqual("true")

            // Multi-navigation resilience: load a second page and ensure bridge stays active
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__wa2 = {};
                  PublicKeyCredential.isUserVerifyingPlatformAuthenticatorAvailable().then(function(v) {
                    window.__wa2.uvpaa = v;
                  });
                  navigator.credentials.create({
                    publicKey: {
                      rp: { name: 'Page2 RP', id: 'example.test' },
                      user: { id: new Uint8Array([1, 2, 3, 4]), name: 'bob', displayName: 'Bob' },
                      challenge: new Uint8Array([5, 6, 7, 8]),
                      pubKeyCredParams: [{ type: 'public-key', alg: -7 }]
                    }
                  }).then(function(c) {
                    window.__wa2.id = c.id;
                  });
                </script></body></html>
                """.trimIndent(),
                "https://example.test/page2"
            )
            repeat(4) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("String(window.__wa2.uvpaa)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("typeof window.__wa2.id + ':' + (window.__wa2.id.length > 0)").second).toEqual("string:true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }
}
