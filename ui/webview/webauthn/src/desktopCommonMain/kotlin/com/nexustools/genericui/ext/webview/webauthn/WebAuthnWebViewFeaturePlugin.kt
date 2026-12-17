@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.webauthn

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePlugin
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.runtime.KNodePlatformLock
import com.nexustools.knode.webauthn.WebAuthnAssertionResponse
import com.nexustools.knode.webauthn.WebAuthnAttestationResponse
import com.nexustools.knode.webauthn.WebAuthnAuthenticatorSelection
import com.nexustools.knode.webauthn.WebAuthnBase64Url
import com.nexustools.knode.webauthn.WebAuthnCreateOptions
import com.nexustools.knode.webauthn.WebAuthnCredential
import com.nexustools.knode.webauthn.WebAuthnCredentialDescriptor
import com.nexustools.knode.webauthn.WebAuthnGetOptions
import com.nexustools.knode.webauthn.WebAuthnManager
import com.nexustools.knode.webauthn.WebAuthnPubKeyCredParam
import com.nexustools.knode.webauthn.WebAuthnRpEntity
import com.nexustools.knode.webauthn.WebAuthnUnsupportedException
import com.nexustools.knode.webauthn.WebAuthnUserEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException

/**
 * [WebViewFeaturePlugin] (`genericui.webauthn`) bridging W3C WebAuthn / Credential Management
 * (`navigator.credentials`, `PublicKeyCredential`) to [WebAuthnManager] over host IPC.
 */
class WebAuthnWebViewFeaturePlugin(
    private val manager: WebAuthnManager = WebAuthnManager.shared
) : WebViewFeaturePlugin {

    override val pluginId: String = PLUGIN_ID
    override val capabilityKey: String = WebViewCapabilities.FEATURE_WEBAUTHN
    override val defaultEnabled: Boolean = false

    private class TrackedJob(
        val job: Job,
        val cancelledByDetach: AtomicBoolean = AtomicBoolean(false)
    )

    private val lock = KNodePlatformLock()
    private val activeContextsByWebView = LinkedHashMap<String, WebViewHostPluginContext>()
    private val activeJobsByWebView = LinkedHashMap<String, MutableSet<TrackedJob>>()
    private val bridgesByRuntime = LinkedHashMap<WebViewWorkerRuntime, NjsWebAuthnBridge>()
    private val bridgesByEngine = LinkedHashMap<WebAlienDocumentEngine, NjsWebAuthnBridge>()

    private inline fun <T> withLock(block: () -> T): T =
        lock.withLock(block)

    override fun installWorkerApis(context: WebViewWorkerPluginContext) {
        if (!context.capabilities.isEnabled(capabilityKey, defaultEnabled)) return
        val bridge = NjsWebAuthnBridge(context)
        withLock {
            bridgesByRuntime[context.runtime] = bridge
            bridgesByEngine[context.engine] = bridge
        }
        bridge.install()
    }

    override fun hasPendingAsyncWork(runtime: WebViewWorkerRuntime): Boolean {
        val bridge = withLock {
            bridgesByRuntime[runtime] ?: bridgesByEngine[runtime.engine]
        } ?: return false
        return bridge.hasPendingAsyncWork()
    }

    override fun onDocumentDisposed(engine: WebAlienDocumentEngine) {
        // Never remove or permanently dispose the bridge here because onDocumentDisposed runs
        // on every navigation (including about:blank); reset document-scoped promises cleanly.
        val bridge = withLock {
            bridgesByEngine[engine]
        } ?: return
        bridge.resetForNewDocument()
    }

    override fun onWorkerDisposed(runtime: WebViewWorkerRuntime) {
        val bridge = withLock {
            val fromRt = bridgesByRuntime.remove(runtime)
            val fromEng = bridgesByEngine.remove(runtime.engine)
            fromRt ?: fromEng
        } ?: return
        bridge.resetForNewDocument()
    }

    override fun onHostSessionAttached(context: WebViewHostPluginContext) {
        withLock {
            activeContextsByWebView[context.webViewId] = context
            if (context.webViewId !in activeJobsByWebView) {
                activeJobsByWebView[context.webViewId] = LinkedHashSet()
            }
        }
    }

    override fun onHostSessionDetached(context: WebViewHostPluginContext) {
        val jobsToCancel = withLock {
            if (activeContextsByWebView[context.webViewId] === context) {
                activeContextsByWebView.remove(context.webViewId)
            }
            activeJobsByWebView.remove(context.webViewId)?.toList().orEmpty()
        }
        for (tracked in jobsToCancel) {
            tracked.cancelledByDetach.store(true)
            tracked.job.cancel(CancellationException("WebView WebAuthn session detached."))
        }
    }

    override fun handleHostPluginRequest(
        requestId: String,
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue? = runBlocking(Dispatchers.IO) {
        handleHostPluginRequestSuspend(requestId, payload, context)
    }

    override suspend fun handleHostPluginRequestSuspend(
        requestId: String,
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue? = when (requestId) {
        CMD_UVPAA -> runTrackedSuspend(context) {
            okResult(BinaryValue.ofBoolean(manager.isUserVerifyingPlatformAuthenticatorAvailable()))
        }
        CMD_CONDITIONAL -> runTrackedSuspend(context) {
            okResult(BinaryValue.ofBoolean(manager.isConditionalMediationAvailable()))
        }
        CMD_CREATE -> runTrackedSuspend(context) {
            val opts = decodeCreateOptions(payload)
            val cred = manager.create(opts)
            okResult(encodeCredential(cred))
        }
        CMD_GET -> runTrackedSuspend(context) {
            val opts = decodeGetOptions(payload)
            val cred = manager.get(opts)
            okResult(encodeCredential(cred))
        }
        CMD_PREVENT_SILENT_ACCESS -> okResult(BinaryValue.ofBoolean(true))
        else -> null
    }

    private suspend fun runTrackedSuspend(
        context: WebViewHostPluginContext,
        block: suspend () -> BinaryValue
    ): BinaryValue {
        val ceremonyJob = Job(currentCoroutineContext()[Job])
        val tracked = TrackedJob(ceremonyJob)
        withLock {
            activeJobsByWebView.getOrPut(context.webViewId) { LinkedHashSet() }.add(tracked)
        }
        return try {
            withContext(ceremonyJob) {
                block()
            }
        } catch (e: WebAuthnUnsupportedException) {
            errResult(e.errorName, e.message)
        } catch (ce: CancellationException) {
            if (tracked.cancelledByDetach.load()) {
                errResult(WebAuthnUnsupportedException.NOT_ALLOWED_ERROR, "WebAuthn session detached.")
            } else {
                throw ce
            }
        } catch (e: Exception) {
            errResult(WebAuthnUnsupportedException.NOT_ALLOWED_ERROR, e.message ?: "WebAuthn ceremony aborted.")
        } finally {
            ceremonyJob.complete()
            withLock {
                activeJobsByWebView[context.webViewId]?.remove(tracked)
            }
        }
    }

    private fun decodeCreateOptions(payload: BinaryValue?): WebAuthnCreateOptions {
        if (payload == null || payload.isNull) {
            throw WebAuthnUnsupportedException(
                WebAuthnUnsupportedException.TYPE_ERROR,
                "webauthn-webview",
                "Missing WebAuthn create options payload."
            )
        }
        val rpVal = payload["rp"]
        val rpName = rpVal?.get("name")?.asString().orEmpty()
        val rpId = rpVal?.get("id")?.takeIf { !it.isNull }?.asString()

        val userVal = payload["user"]
        val userId = decodeBytesField(userVal?.get("id")) ?: ByteArray(0)
        val userName = userVal?.get("name")?.asString().orEmpty()
        val userDisplay = userVal?.get("displayName")?.asString().orEmpty()

        val challenge = decodeBytesField(payload["challenge"]) ?: ByteArray(0)
        val params = payload["pubKeyCredParams"]?.arrayElements?.mapNotNull { p ->
            val alg = p["alg"]?.asInt() ?: return@mapNotNull null
            val type = p["type"]?.asString() ?: "public-key"
            WebAuthnPubKeyCredParam(type = type, alg = alg)
        }.orEmpty().ifEmpty {
            listOf(WebAuthnPubKeyCredParam(alg = -7), WebAuthnPubKeyCredParam(alg = -257))
        }
        val timeoutMs = payload["timeoutMs"]?.takeIf { !it.isNull }?.asLong()
        val excludeCreds = decodeDescriptors(payload["excludeCredentials"])
        val selVal = payload["authenticatorSelection"]?.takeIf { !it.isNull }
        val sel = selVal?.let {
            WebAuthnAuthenticatorSelection(
                authenticatorAttachment = it["authenticatorAttachment"]?.takeIf { v -> !v.isNull }?.asString(),
                residentKey = it["residentKey"]?.takeIf { v -> !v.isNull }?.asString(),
                requireResidentKey = it["requireResidentKey"]?.asBoolean(false) == true,
                userVerification = it["userVerification"]?.takeIf { v -> !v.isNull }?.asString() ?: "preferred"
            )
        }
        val attestation = payload["attestation"]?.takeIf { !it.isNull }?.asString() ?: "none"
        val origin = payload["origin"]?.takeIf { !it.isNull }?.asString()

        return WebAuthnCreateOptions(
            rp = WebAuthnRpEntity(name = rpName, id = rpId),
            user = WebAuthnUserEntity(id = userId, name = userName, displayName = userDisplay),
            challenge = challenge,
            pubKeyCredParams = params,
            timeoutMs = timeoutMs,
            excludeCredentials = excludeCreds,
            authenticatorSelection = sel,
            attestation = attestation,
            origin = origin
        )
    }

    private fun decodeGetOptions(payload: BinaryValue?): WebAuthnGetOptions {
        if (payload == null || payload.isNull) {
            throw WebAuthnUnsupportedException(
                WebAuthnUnsupportedException.TYPE_ERROR,
                "webauthn-webview",
                "Missing WebAuthn get options payload."
            )
        }
        val challenge = decodeBytesField(payload["challenge"]) ?: ByteArray(0)
        val timeoutMs = payload["timeoutMs"]?.takeIf { !it.isNull }?.asLong()
        val rpId = payload["rpId"]?.takeIf { !it.isNull }?.asString()
        val allowCreds = decodeDescriptors(payload["allowCredentials"])
        val uv = payload["userVerification"]?.takeIf { !it.isNull }?.asString() ?: "preferred"
        val mediation = payload["mediation"]?.takeIf { !it.isNull }?.asString()
        val origin = payload["origin"]?.takeIf { !it.isNull }?.asString()

        return WebAuthnGetOptions(
            challenge = challenge,
            timeoutMs = timeoutMs,
            rpId = rpId,
            allowCredentials = allowCreds,
            userVerification = uv,
            mediation = mediation,
            origin = origin
        )
    }

    private fun decodeDescriptors(valArr: BinaryValue?): List<WebAuthnCredentialDescriptor> =
        valArr?.arrayElements?.mapNotNull { item ->
            val idBytes = decodeBytesField(item["id"]) ?: return@mapNotNull null
            val type = item["type"]?.asString() ?: "public-key"
            val transports = item["transports"]?.arrayElements
                ?.mapNotNull { it.asString()?.takeIf { s -> s.isNotEmpty() } }
                .orEmpty()
            WebAuthnCredentialDescriptor(type = type, id = idBytes, transports = transports)
        }.orEmpty()

    private fun decodeBytesField(value: BinaryValue?): ByteArray? {
        if (value == null || value.isNull) return null
        val bytes = value.bytesOrNull()
        if (bytes != null) return bytes
        val b64 = value.asString() ?: return null
        return WebAuthnBase64Url.decodeOrNull(b64)
    }

    private fun encodeCredential(cred: WebAuthnCredential): BinaryValue {
        val map = linkedMapOf<String, BinaryValue>(
            "id" to BinaryValue.ofString(cred.id),
            "rawId" to BinaryValue.ofBytes(cred.rawId),
            "rawIdBase64Url" to BinaryValue.ofString(WebAuthnBase64Url.encode(cred.rawId)),
            "type" to BinaryValue.ofString(cred.type)
        )
        cred.authenticatorAttachment?.let {
            map["authenticatorAttachment"] = BinaryValue.ofString(it)
        }
        when (val r = cred.response) {
            is WebAuthnAttestationResponse -> {
                map["kind"] = BinaryValue.ofString("attestation")
                val respMap = linkedMapOf<String, BinaryValue>(
                    "clientDataJSON" to BinaryValue.ofBytes(r.clientDataJSON),
                    "attestationObject" to BinaryValue.ofBytes(r.attestationObject),
                    "transports" to BinaryValue.ofArray(r.transports.map { BinaryValue.ofString(it) })
                )
                r.authenticatorData?.let { respMap["authenticatorData"] = BinaryValue.ofBytes(it) }
                r.publicKey?.let { respMap["publicKey"] = BinaryValue.ofBytes(it) }
                r.publicKeyAlgorithm?.let { respMap["publicKeyAlgorithm"] = BinaryValue.ofInt(it) }
                map["response"] = BinaryValue.ofObject(respMap)
            }
            is WebAuthnAssertionResponse -> {
                map["kind"] = BinaryValue.ofString("assertion")
                val respMap = linkedMapOf<String, BinaryValue>(
                    "clientDataJSON" to BinaryValue.ofBytes(r.clientDataJSON),
                    "authenticatorData" to BinaryValue.ofBytes(r.authenticatorData),
                    "signature" to BinaryValue.ofBytes(r.signature)
                )
                r.userHandle?.let { respMap["userHandle"] = BinaryValue.ofBytes(it) }
                map["response"] = BinaryValue.ofObject(respMap)
            }
        }
        if (cred.clientExtensionResults.isNotEmpty()) {
            map["clientExtensionResults"] = encodeAnyMap(cred.clientExtensionResults)
        }
        return BinaryValue.ofObject(map)
    }

    private fun encodeAnyMap(map: Map<String, Any?>): BinaryValue {
        val out = linkedMapOf<String, BinaryValue>()
        for ((k, v) in map) {
            out[k] = encodeAnyValue(v)
        }
        return BinaryValue.ofObject(out)
    }

    private fun encodeAnyValue(v: Any?): BinaryValue = when (v) {
        null -> BinaryValue.Null
        is Boolean -> BinaryValue.ofBoolean(v)
        is Int -> BinaryValue.ofInt(v)
        is Long -> BinaryValue.ofLong(v)
        is Double -> BinaryValue.ofDouble(v)
        is Float -> BinaryValue.ofDouble(v.toDouble())
        is String -> BinaryValue.ofString(v)
        is ByteArray -> BinaryValue.ofBytes(v)
        is Map<*, *> -> {
            val sub = linkedMapOf<String, BinaryValue>()
            for ((mk, mv) in v) {
                if (mk != null) sub[mk.toString()] = encodeAnyValue(mv)
            }
            BinaryValue.ofObject(sub)
        }
        is Iterable<*> -> BinaryValue.ofArray(v.map { encodeAnyValue(it) })
        else -> BinaryValue.ofString(v.toString())
    }

    private fun okResult(data: BinaryValue): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "ok" to BinaryValue.ofBoolean(true),
            "data" to data
        )
    )

    private fun errResult(errorName: String, message: String): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "ok" to BinaryValue.ofBoolean(false),
            "errorName" to BinaryValue.ofString(errorName),
            "message" to BinaryValue.ofString(message)
        )
    )

    companion object {
        const val PLUGIN_ID: String = "genericui.webauthn"
        const val CMD_UVPAA: String = "webauthn.isUserVerifyingPlatformAuthenticatorAvailable"
        const val CMD_CONDITIONAL: String = "webauthn.isConditionalMediationAvailable"
        const val CMD_CREATE: String = "webauthn.create"
        const val CMD_GET: String = "webauthn.get"
        const val CMD_PREVENT_SILENT_ACCESS: String = "webauthn.preventSilentAccess"
    }
}
