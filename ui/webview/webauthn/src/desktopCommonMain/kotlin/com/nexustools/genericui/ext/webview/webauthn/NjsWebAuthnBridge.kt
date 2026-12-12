package com.nexustools.genericui.ext.webview.webauthn

import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.webauthn.WebAuthnBase64Url
import com.nexustools.njs.runtime.AbstractArray
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.ArrayBuffer
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.Float32Array
import com.nexustools.njs.runtime.Float64Array
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.JSBoolean
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSNumber
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.JSString
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Uint16Array
import com.nexustools.njs.runtime.Uint32Array
import com.nexustools.njs.runtime.Uint8Array
import com.nexustools.njs.runtime.Undefined

/**
 * Installs W3C WebAuthn & Credential Management APIs (`Credential`, `PublicKeyCredential`,
 * `AuthenticatorResponse`, `AuthenticatorAttestationResponse`, `AuthenticatorAssertionResponse`,
 * `CredentialsContainer`, and `navigator.credentials`) onto an isolated desktop WebView NJS worker runtime.
 */
internal class NjsWebAuthnBridge(
    private val context: WebViewWorkerPluginContext
) {
    private val jsGlobal = context.jsGlobal

    private lateinit var credentialCtor: AbstractFunction
    private lateinit var publicKeyCredentialCtor: AbstractFunction
    private lateinit var authResponseCtor: AbstractFunction
    private lateinit var attestationResponseCtor: AbstractFunction
    private lateinit var assertionResponseCtor: AbstractFunction
    private lateinit var credentialsContainerCtor: AbstractFunction

    private var docEpoch: Int = 0
    private var pendingAsyncOps: Int = 0

    fun install() {
        credentialCtor = illegalCtor("Credential")
        publicKeyCredentialCtor = illegalCtor("PublicKeyCredential", credentialCtor.prototype()).apply {
            attachPublicKeyCredentialStatics(this)
        }
        authResponseCtor = illegalCtor("AuthenticatorResponse")
        attestationResponseCtor = illegalCtor("AuthenticatorAttestationResponse", authResponseCtor.prototype())
        assertionResponseCtor = illegalCtor("AuthenticatorAssertionResponse", authResponseCtor.prototype())
        credentialsContainerCtor = illegalCtor("CredentialsContainer")

        for ((name, value) in listOf(
            "Credential" to credentialCtor,
            "PublicKeyCredential" to publicKeyCredentialCtor,
            "AuthenticatorResponse" to authResponseCtor,
            "AuthenticatorAttestationResponse" to attestationResponseCtor,
            "AuthenticatorAssertionResponse" to assertionResponseCtor,
            "CredentialsContainer" to credentialsContainerCtor
        )) {
            jsGlobal.setHidden(name, value)
            context.windowObj.setHidden(name, value)
        }

        val navObj = context.windowObj.get("navigator", Scopable.OR_NULL) as? GenericObject
        val existingCreds = navObj?.get("credentials", Scopable.OR_NULL) as? GenericObject
        val existingStoreFn = existingCreds?.get("store", Scopable.OR_NULL) as? BaseFunction
        val credsContainerObj = buildCredentialsContainer(existingStoreFn)
        navObj?.defineProperty(
            "credentials",
            fn("get_credentials") { _, _ -> credsContainerObj },
            jsGlobal.NOOP
        )
    }

    fun hasPendingAsyncWork(): Boolean = pendingAsyncOps > 0

    fun resetForNewDocument() {
        docEpoch++
        pendingAsyncOps = 0
    }

    private fun attachPublicKeyCredentialStatics(ctor: AbstractFunction) {
        ctor.setHidden(
            "isUserVerifyingPlatformAuthenticatorAvailable",
            fn("isUserVerifyingPlatformAuthenticatorAvailable") { _, _ ->
                asyncHostPromise {
                    val res = context.sendHostPluginRequest(
                        WebAuthnWebViewFeaturePlugin.PLUGIN_ID,
                        WebAuthnWebViewFeaturePlugin.CMD_UVPAA,
                        null
                    )
                    val avail = res?.takeIf { it["ok"]?.asBoolean(false) == true }
                        ?.get("data")?.asBoolean(false) ?: false
                    jsGlobal.wrap(avail)
                }
            }
        )

        ctor.setHidden(
            "isConditionalMediationAvailable",
            fn("isConditionalMediationAvailable") { _, _ ->
                asyncHostPromise {
                    val res = context.sendHostPluginRequest(
                        WebAuthnWebViewFeaturePlugin.PLUGIN_ID,
                        WebAuthnWebViewFeaturePlugin.CMD_CONDITIONAL,
                        null
                    )
                    val avail = res?.takeIf { it["ok"]?.asBoolean(false) == true }
                        ?.get("data")?.asBoolean(false) ?: false
                    jsGlobal.wrap(avail)
                }
            }
        )

        ctor.setHidden("parseCreationOptionsFromJSON", fn("parseCreationOptionsFromJSON") { _, params ->
            val raw = params.getOrNull(0).asPlainJsObject()
                ?: throwDomError("TypeError", "parseCreationOptionsFromJSON requires a JSON object.")
            parseCreationOptionsFromJson(raw)
        })

        ctor.setHidden("parseRequestOptionsFromJSON", fn("parseRequestOptionsFromJSON") { _, params ->
            val raw = params.getOrNull(0).asPlainJsObject()
                ?: throwDomError("TypeError", "parseRequestOptionsFromJSON requires a JSON object.")
            parseRequestOptionsFromJson(raw)
        })
    }

    private fun buildCredentialsContainer(existingStoreFn: BaseFunction?): GenericObject {
        val container = GenericObject(credentialsContainerCtor, jsGlobal)

        container.setHidden("create", fn("create") { _, params ->
            val optsArg = params.getOrNull(0)
            asyncHostPromise {
                val pkOpts = extractPublicKeySubOption(optsArg, "create")
                val payload = parseJsCreateOptions(pkOpts)
                val res = context.sendHostPluginRequest(
                    WebAuthnWebViewFeaturePlugin.PLUGIN_ID,
                    WebAuthnWebViewFeaturePlugin.CMD_CREATE,
                    payload
                )
                val credVal = unwrapOkOrThrow(res)
                buildJsCredential(credVal)
            }
        })

        container.setHidden("get", fn("get") { _, params ->
            val optsArg = params.getOrNull(0)
            asyncHostPromise {
                val pkOpts = extractPublicKeySubOption(optsArg, "get")
                val mediation = (optsArg as? GenericObject)?.get("mediation", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toString()
                val payload = parseJsGetOptions(pkOpts, mediation)
                val res = context.sendHostPluginRequest(
                    WebAuthnWebViewFeaturePlugin.PLUGIN_ID,
                    WebAuthnWebViewFeaturePlugin.CMD_GET,
                    payload
                )
                val credVal = unwrapOkOrThrow(res)
                buildJsCredential(credVal)
            }
        })

        container.setHidden("preventSilentAccess", fn("preventSilentAccess") { _, _ ->
            asyncHostPromise {
                context.sendHostPluginRequest(
                    WebAuthnWebViewFeaturePlugin.PLUGIN_ID,
                    WebAuthnWebViewFeaturePlugin.CMD_PREVENT_SILENT_ACCESS,
                    null
                )
                Undefined
            }
        })

        if (existingStoreFn != null) {
            container.setHidden("store", existingStoreFn)
        }
        return container
    }

    private fun extractPublicKeySubOption(optsArg: BaseObject?, opName: String): GenericObject {
        val obj = optsArg.asPlainJsObject()
            ?: throwDomError("NotSupportedError", "navigator.credentials.$opName requires an options object.")
        val pk = obj.get("publicKey", Scopable.OR_NULL).asPlainJsObject()
            ?: throwDomError("NotSupportedError", "Only 'publicKey' credentials are supported by navigator.credentials.$opName.")
        return pk
    }

    private fun parseJsCreateOptions(pk: GenericObject): BinaryValue {
        val rpRaw = pk.get("rp", Scopable.OR_NULL).asPlainJsObject()
            ?: throwDomError("TypeError", "publicKey.rp is required.")
        val rpName = rpRaw.get("name", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
        val rpId = rpRaw.get("id", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()

        val userRaw = pk.get("user", Scopable.OR_NULL).asPlainJsObject()
            ?: throwDomError("TypeError", "publicKey.user is required.")
        val userIdBytes = extractBufferSource(userRaw.get("id", Scopable.OR_NULL))
        val userName = userRaw.get("name", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
        val userDisplay = userRaw.get("displayName", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString() ?: userName

        val challengeBytes = extractBufferSource(pk.get("challenge", Scopable.OR_NULL))

        val paramsList = ArrayList<BinaryValue>()
        val rawParams = pk.get("pubKeyCredParams", Scopable.OR_NULL)
        if (rawParams != null && rawParams !== Undefined && rawParams !== Null) {
            val len = arrayLength(rawParams)
            for (i in 0 until len) {
                val elem = rawParams.get(i, Scopable.OR_NULL).asPlainJsObject() ?: continue
                val type = elem.get("type", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "public-key"
                val alg = elem.get("alg", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: continue
                paramsList.add(
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "type" to BinaryValue.ofString(type),
                            "alg" to BinaryValue.ofInt(alg)
                        )
                    )
                )
            }
        }

        val out = linkedMapOf<String, BinaryValue>(
            "rp" to BinaryValue.ofObject(
                linkedMapOf<String, BinaryValue>("name" to BinaryValue.ofString(rpName)).apply {
                    rpId?.let { put("id", BinaryValue.ofString(it)) }
                }
            ),
            "user" to BinaryValue.ofObject(
                linkedMapOf(
                    "id" to BinaryValue.ofBytes(userIdBytes),
                    "name" to BinaryValue.ofString(userName),
                    "displayName" to BinaryValue.ofString(userDisplay)
                )
            ),
            "challenge" to BinaryValue.ofBytes(challengeBytes),
            "pubKeyCredParams" to BinaryValue.ofArray(paramsList)
        )

        pk.get("timeout", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
            out["timeoutMs"] = BinaryValue.ofLong(it.toDouble().toLong())
        }
        pk.get("attestation", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
            out["attestation"] = BinaryValue.ofString(it.toString())
        }
        pk.get("excludeCredentials", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
            out["excludeCredentials"] = BinaryValue.ofArray(encodeJsDescriptors(it))
        }
        pk.get("authenticatorSelection", Scopable.OR_NULL).asPlainJsObject()?.let { sel ->
            val selMap = linkedMapOf<String, BinaryValue>()
            sel.get("authenticatorAttachment", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
                selMap["authenticatorAttachment"] = BinaryValue.ofString(it.toString())
            }
            sel.get("residentKey", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
                selMap["residentKey"] = BinaryValue.ofString(it.toString())
            }
            sel.get("requireResidentKey", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
                selMap["requireResidentKey"] = BinaryValue.ofBoolean(it.toBool())
            }
            sel.get("userVerification", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
                selMap["userVerification"] = BinaryValue.ofString(it.toString())
            }
            out["authenticatorSelection"] = BinaryValue.ofObject(selMap)
        }
        currentOrigin()?.let { out["origin"] = BinaryValue.ofString(it) }
        return BinaryValue.ofObject(out)
    }

    private fun parseJsGetOptions(pk: GenericObject, mediation: String?): BinaryValue {
        val challengeBytes = extractBufferSource(pk.get("challenge", Scopable.OR_NULL))
        val out = linkedMapOf<String, BinaryValue>(
            "challenge" to BinaryValue.ofBytes(challengeBytes)
        )
        pk.get("timeout", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
            out["timeoutMs"] = BinaryValue.ofLong(it.toDouble().toLong())
        }
        pk.get("rpId", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
            out["rpId"] = BinaryValue.ofString(it.toString())
        }
        pk.get("userVerification", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
            out["userVerification"] = BinaryValue.ofString(it.toString())
        }
        pk.get("allowCredentials", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
            out["allowCredentials"] = BinaryValue.ofArray(encodeJsDescriptors(it))
        }
        mediation?.let { out["mediation"] = BinaryValue.ofString(it) }
        currentOrigin()?.let { out["origin"] = BinaryValue.ofString(it) }
        return BinaryValue.ofObject(out)
    }

    private fun encodeJsDescriptors(rawList: BaseObject): List<BinaryValue> {
        val len = arrayLength(rawList)
        val out = ArrayList<BinaryValue>(len)
        for (i in 0 until len) {
            val item = rawList.get(i, Scopable.OR_NULL).asPlainJsObject() ?: continue
            val idBytes = extractBufferSource(item.get("id", Scopable.OR_NULL))
            val type = item.get("type", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "public-key"
            val transportsRaw = item.get("transports", Scopable.OR_NULL)
            val transports = ArrayList<BinaryValue>()
            if (transportsRaw != null && transportsRaw !== Undefined && transportsRaw !== Null) {
                val tLen = arrayLength(transportsRaw)
                for (j in 0 until tLen) {
                    transportsRaw.get(j, Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
                        transports.add(BinaryValue.ofString(it.toString()))
                    }
                }
            }
            out.add(
                BinaryValue.ofObject(
                    linkedMapOf(
                        "type" to BinaryValue.ofString(type),
                        "id" to BinaryValue.ofBytes(idBytes),
                        "transports" to BinaryValue.ofArray(transports)
                    )
                )
            )
        }
        return out
    }

    private fun parseCreationOptionsFromJson(raw: GenericObject): GenericObject {
        val out = GenericObject(jsGlobal)
        raw.get("rp", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let { out.set("rp", it) }
        val userObj = raw.get("user", Scopable.OR_NULL).asPlainJsObject()
            ?: throwDomError("TypeError", "Invalid creation options JSON: missing user.")
        val userOut = GenericObject(jsGlobal)
        for (k in userObj.keys()) {
            if (k == "id") {
                val idStr = userObj.get("id", Scopable.OR_NULL)?.toString().orEmpty()
                val bytes = WebAuthnBase64Url.decodeOrNull(idStr)
                    ?: throwDomError("EncodingError", "Invalid base64url in user.id")
                userOut.set("id", createArrayBufferFromBytes(bytes))
            } else {
                userOut.set(k, userObj.get(k, Scopable.OR_NULL) ?: Undefined)
            }
        }
        out.set("user", userOut)

        val chStr = raw.get("challenge", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
            ?: throwDomError("TypeError", "Invalid creation options JSON: missing challenge.")
        val chBytes = WebAuthnBase64Url.decodeOrNull(chStr)
            ?: throwDomError("EncodingError", "Invalid base64url in challenge.")
        out.set("challenge", createArrayBufferFromBytes(chBytes))

        raw.get("pubKeyCredParams", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
            out.set("pubKeyCredParams", it)
        }
        raw.get("timeout", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let { out.set("timeout", it) }
        raw.get("attestation", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let { out.set("attestation", it) }
        raw.get("authenticatorSelection", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
            out.set("authenticatorSelection", it)
        }
        raw.get("excludeCredentials", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
            out.set("excludeCredentials", decodeJsonDescriptorArray(it))
        }
        return out
    }

    private fun parseRequestOptionsFromJson(raw: GenericObject): GenericObject {
        val out = GenericObject(jsGlobal)
        val chStr = raw.get("challenge", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
            ?: throwDomError("TypeError", "Invalid request options JSON: missing challenge.")
        val chBytes = WebAuthnBase64Url.decodeOrNull(chStr)
            ?: throwDomError("EncodingError", "Invalid base64url in challenge.")
        out.set("challenge", createArrayBufferFromBytes(chBytes))
        raw.get("timeout", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let { out.set("timeout", it) }
        raw.get("rpId", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let { out.set("rpId", it) }
        raw.get("userVerification", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
            out.set("userVerification", it)
        }
        raw.get("allowCredentials", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
            out.set("allowCredentials", decodeJsonDescriptorArray(it))
        }
        return out
    }

    private fun decodeJsonDescriptorArray(rawArr: BaseObject): GenericArray {
        val len = arrayLength(rawArr)
        val out = ArrayList<BaseObject?>(len)
        for (i in 0 until len) {
            val d = rawArr.get(i, Scopable.OR_NULL).asPlainJsObject() ?: continue
            val dOut = GenericObject(jsGlobal)
            dOut.set("type", d.get("type", Scopable.OR_NULL) ?: jsGlobal.wrap("public-key"))
            val idStr = d.get("id", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            val idBytes = WebAuthnBase64Url.decodeOrNull(idStr)
                ?: throwDomError("EncodingError", "Invalid base64url in credential descriptor id.")
            dOut.set("id", createArrayBufferFromBytes(idBytes))
            d.get("transports", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
                dOut.set("transports", it)
            }
            out.add(dOut)
        }
        return GenericArray(jsGlobal, jsGlobal.Array, out.toTypedArray())
    }

    private fun buildJsCredential(credVal: BinaryValue): GenericObject {
        val id = credVal["id"]?.asString().orEmpty()
        val rawIdBytes = credVal["rawId"]?.bytesOrNull()
            ?: credVal["rawIdBase64Url"]?.asString()?.let { WebAuthnBase64Url.decodeOrNull(it) }
            ?: ByteArray(0)
        val type = credVal["type"]?.asString() ?: "public-key"
        val attachment = credVal["authenticatorAttachment"]?.takeIf { !it.isNull }?.asString()
        val kind = credVal["kind"]?.asString() ?: "attestation"
        val respVal = credVal["response"] ?: BinaryValue.Null
        val extResultsVal = credVal["clientExtensionResults"]

        val jsResponse = if (kind == "assertion") {
            buildJsAssertionResponse(respVal)
        } else {
            buildJsAttestationResponse(respVal)
        }

        val credObj = GenericObject(publicKeyCredentialCtor, jsGlobal)
        credObj.defineReadOnly("id", jsGlobal.wrap(id))
        credObj.defineReadOnly("rawId", createArrayBufferFromBytes(rawIdBytes))
        credObj.defineReadOnly("type", jsGlobal.wrap(type))
        credObj.defineReadOnly("authenticatorAttachment", attachment?.let { jsGlobal.wrap(it) } ?: Null)
        credObj.defineReadOnly("response", jsResponse)

        val extJsObj = binaryToJsObject(extResultsVal) as? GenericObject ?: GenericObject(jsGlobal)
        credObj.setHidden("getClientExtensionResults", fn("getClientExtensionResults") { _, _ -> extJsObj })

        credObj.setHidden("toJSON", fn("toJSON") { _, _ ->
            GenericObject(jsGlobal).apply {
                set("id", jsGlobal.wrap(id))
                set("rawId", jsGlobal.wrap(WebAuthnBase64Url.encode(rawIdBytes)))
                set("type", jsGlobal.wrap(type))
                if (attachment != null) set("authenticatorAttachment", jsGlobal.wrap(attachment))
                set("clientExtensionResults", extJsObj)
                set("response", buildResponseJson(kind, respVal))
            }
        })
        return credObj
    }

    private fun buildJsAttestationResponse(respVal: BinaryValue): GenericObject {
        val clientData = respVal["clientDataJSON"]?.bytesOrNull() ?: ByteArray(0)
        val attestationObj = respVal["attestationObject"]?.bytesOrNull() ?: ByteArray(0)
        val transports = respVal["transports"]?.arrayElements?.mapNotNull { it.asString() }.orEmpty()
        val authData = respVal["authenticatorData"]?.bytesOrNull()
        val publicKey = respVal["publicKey"]?.bytesOrNull()
        val publicKeyAlg = respVal["publicKeyAlgorithm"]?.takeIf { !it.isNull }?.asInt()

        return GenericObject(attestationResponseCtor, jsGlobal).apply {
            defineReadOnly("clientDataJSON", createArrayBufferFromBytes(clientData))
            defineReadOnly("attestationObject", createArrayBufferFromBytes(attestationObj))
            setHidden("getTransports", fn("getTransports") { _, _ ->
                GenericArray(jsGlobal, jsGlobal.Array, transports.map { jsGlobal.wrap(it) as BaseObject? }.toTypedArray())
            })
            setHidden("getAuthenticatorData", fn("getAuthenticatorData") { _, _ ->
                authData?.let { createArrayBufferFromBytes(it) } ?: Null
            })
            setHidden("getPublicKey", fn("getPublicKey") { _, _ ->
                publicKey?.let { createArrayBufferFromBytes(it) } ?: Null
            })
            setHidden("getPublicKeyAlgorithm", fn("getPublicKeyAlgorithm") { _, _ ->
                publicKeyAlg?.let { jsGlobal.wrap(it.toDouble()) } ?: Null
            })
        }
    }

    private fun buildJsAssertionResponse(respVal: BinaryValue): GenericObject {
        val clientData = respVal["clientDataJSON"]?.bytesOrNull() ?: ByteArray(0)
        val authData = respVal["authenticatorData"]?.bytesOrNull() ?: ByteArray(0)
        val signature = respVal["signature"]?.bytesOrNull() ?: ByteArray(0)
        val userHandle = respVal["userHandle"]?.bytesOrNull()

        return GenericObject(assertionResponseCtor, jsGlobal).apply {
            defineReadOnly("clientDataJSON", createArrayBufferFromBytes(clientData))
            defineReadOnly("authenticatorData", createArrayBufferFromBytes(authData))
            defineReadOnly("signature", createArrayBufferFromBytes(signature))
            defineReadOnly("userHandle", userHandle?.let { createArrayBufferFromBytes(it) } ?: Null)
        }
    }

    private fun buildResponseJson(kind: String, respVal: BinaryValue): GenericObject {
        val out = GenericObject(jsGlobal)
        val clientData = respVal["clientDataJSON"]?.bytesOrNull() ?: ByteArray(0)
        out.set("clientDataJSON", jsGlobal.wrap(WebAuthnBase64Url.encode(clientData)))
        if (kind == "assertion") {
            val authData = respVal["authenticatorData"]?.bytesOrNull() ?: ByteArray(0)
            val sig = respVal["signature"]?.bytesOrNull() ?: ByteArray(0)
            val uh = respVal["userHandle"]?.bytesOrNull()
            out.set("authenticatorData", jsGlobal.wrap(WebAuthnBase64Url.encode(authData)))
            out.set("signature", jsGlobal.wrap(WebAuthnBase64Url.encode(sig)))
            if (uh != null) out.set("userHandle", jsGlobal.wrap(WebAuthnBase64Url.encode(uh)))
        } else {
            val attObj = respVal["attestationObject"]?.bytesOrNull() ?: ByteArray(0)
            val transports = respVal["transports"]?.arrayElements?.mapNotNull { it.asString() }.orEmpty()
            out.set("attestationObject", jsGlobal.wrap(WebAuthnBase64Url.encode(attObj)))
            out.set("transports", GenericArray(jsGlobal, jsGlobal.Array, transports.map { jsGlobal.wrap(it) as BaseObject? }.toTypedArray()))
            respVal["authenticatorData"]?.bytesOrNull()?.let {
                out.set("authenticatorData", jsGlobal.wrap(WebAuthnBase64Url.encode(it)))
            }
            respVal["publicKey"]?.bytesOrNull()?.let {
                out.set("publicKey", jsGlobal.wrap(WebAuthnBase64Url.encode(it)))
            }
            respVal["publicKeyAlgorithm"]?.takeIf { !it.isNull }?.asInt()?.let {
                out.set("publicKeyAlgorithm", jsGlobal.wrap(it.toDouble()))
            }
        }
        return out
    }

    private fun currentOrigin(): String? {
        val loc = context.windowObj.get("location", Scopable.OR_NULL) as? GenericObject ?: return null
        val orig = loc.get("origin", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
        return orig?.takeIf { it.isNotBlank() && it != "null" }
    }

    private fun binaryToJsObject(value: BinaryValue?): BaseObject {
        if (value == null || value.isNull) return Undefined
        return plainToJsObject(value.toPlainValue())
    }

    private fun plainToJsObject(plain: Any?): BaseObject = when (plain) {
        null -> Undefined
        is Boolean -> jsGlobal.wrap(plain)
        is Number -> jsGlobal.wrap(plain.toDouble())
        is String -> jsGlobal.wrap(plain)
        is ByteArray -> createArrayBufferFromBytes(plain)
        is List<*> -> GenericArray(jsGlobal, jsGlobal.Array, Array(plain.size) { idx -> plainToJsObject(plain[idx]) })
        is Map<*, *> -> {
            val obj = GenericObject(jsGlobal)
            for ((k, v) in plain) {
                if (k != null) obj.set(k.toString(), plainToJsObject(v))
            }
            obj
        }
        else -> jsGlobal.wrap(plain.toString())
    }

    private fun unwrapOkOrThrow(res: BinaryValue?): BinaryValue {
        if (res == null) {
            throwDomError("NotSupportedError", "WebAuthn host plugin is unavailable.")
        }
        if (res["ok"]?.asBoolean(false) != true) {
            val errName = res["errorName"]?.asString() ?: "NotAllowedError"
            val msg = res["message"]?.asString() ?: "WebAuthn operation failed."
            throwDomError(errName, msg)
        }
        return res["data"] ?: BinaryValue.Null
    }

    private fun asyncHostPromise(work: () -> BaseObject): JSPromise.Instance {
        val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
        val scheduledEpoch = docEpoch
        pendingAsyncOps++
        context.scheduler.queueMicrotask {
            pendingAsyncOps = (pendingAsyncOps - 1).coerceAtLeast(0)
            if (scheduledEpoch != docEpoch) return@queueMicrotask
            try {
                promise.resolve(work())
            } catch (t: Throwable) {
                promise.reject(toJsError(t))
            }
        }
        return promise
    }

    private fun createArrayBufferFromBytes(bytes: ByteArray): BaseObject {
        val abCtor = jsGlobal.get("ArrayBuffer", Scopable.OR_NULL) as? BaseFunction
        val ab = abCtor?.construct(jsGlobal.wrap(bytes.size.toDouble()))
        if (ab != null) {
            if (ab is ArrayBuffer.Instance) {
                bytes.copyInto(ab.bytes)
                return ab
            }
            val u8 = ab.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance
            if (u8?.arrayStorage != null) {
                bytes.copyInto(u8.arrayStorage!!)
                return ab
            }
        }
        return ArrayBuffer.Instance(jsGlobal, jsGlobal.get("ArrayBuffer", Scopable.OR_NULL) as? ArrayBuffer, bytes.copyOf())
    }

    private fun extractBufferSource(arg: BaseObject?): ByteArray {
        if (arg == null || arg === Undefined || arg === Null) {
            throwDomError("TypeError", "BufferSource argument is required.")
        }
        if (arg is ArrayBuffer.Instance) {
            if (arg.isDetached) throwDomError("TypeError", "ArrayBuffer is detached.")
            return arg.bytes.copyOf()
        }
        val polyAb = arg.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance
        if (polyAb?.arrayStorage != null) {
            return polyAb.arrayStorage!!.copyOf()
        }
        when (arg) {
            is Uint8Array.Instance -> {
                val len = arg.length()
                val backing = arg.bufferBacking
                if (backing != null) {
                    if (backing.isDetached) throwDomError("TypeError", "Backing ArrayBuffer is detached.")
                    return backing.bytes.copyOfRange(arg.bufferByteOffset, arg.bufferByteOffset + len)
                }
                return arg.arrayStorage?.copyOf(len) ?: ByteArray(len) { i ->
                    (arg.get(i, Scopable.OR_NULL)?.toInt() ?: 0).toByte()
                }
            }
            is Uint16Array.Instance -> {
                val len = arg.length()
                val out = ByteArray(len * 2)
                for (i in 0 until len) {
                    val v = arg.get(i, Scopable.OR_NULL)?.toInt() ?: 0
                    out[i * 2] = (v and 0xFF).toByte()
                    out[i * 2 + 1] = ((v ushr 8) and 0xFF).toByte()
                }
                return out
            }
            is Uint32Array.Instance -> {
                val len = arg.length()
                val out = ByteArray(len * 4)
                for (i in 0 until len) {
                    val v = arg.get(i, Scopable.OR_NULL)?.toDouble()?.toLong() ?: 0L
                    out[i * 4] = (v and 0xFFL).toByte()
                    out[i * 4 + 1] = ((v ushr 8) and 0xFFL).toByte()
                    out[i * 4 + 2] = ((v ushr 16) and 0xFFL).toByte()
                    out[i * 4 + 3] = ((v ushr 24) and 0xFFL).toByte()
                }
                return out
            }
            is Float32Array.Instance -> {
                val len = arg.length()
                val out = ByteArray(len * 4)
                for (i in 0 until len) {
                    val bits = (arg.get(i, Scopable.OR_NULL)?.toFloat() ?: 0f).toRawBits()
                    out[i * 4] = (bits and 0xFF).toByte()
                    out[i * 4 + 1] = ((bits ushr 8) and 0xFF).toByte()
                    out[i * 4 + 2] = ((bits ushr 16) and 0xFF).toByte()
                    out[i * 4 + 3] = ((bits ushr 24) and 0xFF).toByte()
                }
                return out
            }
            is Float64Array.Instance -> {
                val len = arg.length()
                val out = ByteArray(len * 8)
                for (i in 0 until len) {
                    val bits = (arg.get(i, Scopable.OR_NULL)?.toDouble() ?: 0.0).toRawBits()
                    for (b in 0 until 8) {
                        out[i * 8 + b] = ((bits ushr (b * 8)) and 0xFFL).toByte()
                    }
                }
                return out
            }
        }
        val backedBuffer = arg.get("buffer", Scopable.OR_NULL)
        if (backedBuffer != null && backedBuffer !== Undefined && backedBuffer !== Null) {
            val raw = extractBufferSource(backedBuffer)
            val offset = (arg.get("byteOffset", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 0)
                .coerceIn(0, raw.size)
            val byteLen = (arg.get("byteLength", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()
                ?: (raw.size - offset)).coerceIn(0, raw.size - offset)
            return raw.copyOfRange(offset, offset + byteLen)
        }
        throwDomError("TypeError", "Expected ArrayBuffer or ArrayBufferView.")
    }

    private fun arrayLength(raw: BaseObject): Int = when (raw) {
        is AbstractArray<*> -> raw.get("length").toInt().coerceAtLeast(0)
        else -> raw.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()?.coerceAtLeast(0) ?: 0
    }

    private fun BaseObject?.asPlainJsObject(): GenericObject? =
        (this as? GenericObject)?.takeUnless {
            it is JSString.Instance ||
                it is JSNumber.Instance ||
                it is JSBoolean.Instance ||
                it is BaseFunction
        }

    private fun GenericObject.defineReadOnly(name: String, value: BaseObject) {
        defineProperty(name, fn("get_$name") { _, _ -> value }, jsGlobal.NOOP)
    }

    private fun illegalCtor(ctorName: String, superProto: BaseObject? = null): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            init {
                if (superProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(superProto)
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")

            override fun construct(vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")

            override fun name(): String = ctorName
        }

    private fun createDomException(message: String, name: String): BaseObject {
        if (name == "TypeError") {
            return JSError.Instance(
                jsGlobal.String!!,
                jsGlobal.Error,
                jsGlobal.Symbol.iteratorSymbol,
                jsGlobal.Number!!,
                "TypeError",
                message,
                "TypeError: $message"
            )
        }
        val ctor = jsGlobal.get("DOMException", Scopable.OR_NULL) as? BaseFunction
        return ctor?.construct(jsGlobal.wrap(message), jsGlobal.wrap(name))
            ?: JSError.Instance(
                jsGlobal.String!!,
                jsGlobal.Error,
                jsGlobal.Symbol.iteratorSymbol,
                jsGlobal.Number!!,
                name,
                message,
                "$name: $message"
            )
    }

    private fun throwDomError(name: String, message: String): Nothing {
        throw JSError.Thrown(createDomException(message, name))
    }

    private fun toJsError(t: Throwable): BaseObject = when (t) {
        is JSError.Thrown -> t.what
        else -> createDomException(t.message ?: (t::class.simpleName ?: "NotAllowedError"), "NotAllowedError")
    }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
