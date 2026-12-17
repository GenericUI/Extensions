package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.engine.WebViewKNodeBootstrap
import com.nexustools.knode.KNode
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.buffer.KNodeBufferEncoding
import com.nexustools.knode.exception.KNodeException
import com.nexustools.knode.loop.KNodeEventLoop
import com.nexustools.knode.model.KNodeCryptoKeyPair
import com.nexustools.knode.model.KNodeKeyPairOptions
import com.nexustools.njs.runtime.AbstractArray
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.ArrayBuffer
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.Float32Array
import com.nexustools.njs.runtime.Float64Array
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.Int16Array
import com.nexustools.njs.runtime.Int32Array
import com.nexustools.njs.runtime.Int8Array
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.JSString
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Symbol
import com.nexustools.njs.runtime.Uint16Array
import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.njs.runtime.Uint32Array
import com.nexustools.njs.runtime.Uint8Array
import com.nexustools.njs.runtime.Uint8ClampedArray
import com.nexustools.njs.runtime.Undefined

/**
 * Full W3C Web Cryptography API (`window.crypto` + `crypto.subtle` + `Crypto` + `SubtleCrypto` +
 * `CryptoKey`) backed by genuine platform cryptography via `knode:crypto` ([KNode.crypto]).
 *
 * Supports:
 * - `crypto.getRandomValues(typedArray)` (CSPRNG via `KNode.crypto.randomBytes`, 65536-byte limit)
 * - `crypto.randomUUID()` (RFC 4122 v4 UUID via `KNode.crypto.randomUUID`)
 * - `crypto.subtle.digest(algorithm, data)` (`SHA-1`, `SHA-256`, `SHA-384`, `SHA-512`)
 * - `crypto.subtle.generateKey(algorithm, extractable, keyUsages)` (`AES-GCM`, `AES-CBC`,
 *   `AES-CTR`, `AES-KW`, `HMAC`, `RSASSA-PKCS1-v1_5`, `RSA-PSS`, `RSA-OAEP`, `ECDSA`, `ECDH`, `Ed25519`)
 * - `crypto.subtle.importKey` / `exportKey` (`raw`, `jwk`, `pkcs8`, `spki`)
 * - `crypto.subtle.encrypt` / `decrypt` (`AES-GCM`, `AES-CBC`, `AES-CTR`, `AES-KW`)
 * - `crypto.subtle.sign` / `verify` (`HMAC`, `RSASSA-PKCS1-v1_5`, `ECDSA`, `Ed25519`)
 * - `crypto.subtle.deriveBits` / `deriveKey` (`PBKDF2`, `HKDF`)
 * - `crypto.subtle.wrapKey` / `unwrapKey`
 */
class NjsWebCryptoBridge(
    private val jsGlobal: Global,
    private val scheduler: NjsEventScheduler,
    private val windowObj: GenericObject = jsGlobal
) {
    private sealed class KeyMaterial {
        class Symmetric(val bytes: ByteArray) : KeyMaterial()
        class Asymmetric(
            val keyKind: String, // "RSA", "EC", "Ed25519"
            val isPrivate: Boolean,
            val publicPem: String?,
            val privatePem: String?,
            val namedCurve: String? = null,
            val modulusLength: Int? = null,
            val publicExponent: ByteArray? = null,
            val hashName: String? = null
        ) : KeyMaterial()
    }

    private class CryptoKeyEntry(
        val type: String, // "secret" | "public" | "private"
        val extractable: Boolean,
        val algorithmObj: GenericObject,
        val algorithmName: String,
        val usages: List<String>,
        val material: KeyMaterial
    )

    private data class AlgorithmSpec(
        val name: String,
        val rawObj: GenericObject?
    )

    private class WebCryptoException(
        val domName: String,
        message: String,
        cause: Throwable? = null
    ) : RuntimeException(message, cause)

    private val cryptoKeyMap = ArrayList<Pair<GenericObject, CryptoKeyEntry>>()
    private lateinit var cryptoCtor: AbstractFunction
    private lateinit var subtleCryptoCtor: AbstractFunction
    private lateinit var cryptoKeyCtor: AbstractFunction

    fun install() {
        WebViewKNodeBootstrap.ensureDefaultModulesRegistered()

        cryptoCtor = illegalConstructor("Crypto")
        subtleCryptoCtor = illegalConstructor("SubtleCrypto")
        cryptoKeyCtor = illegalConstructor("CryptoKey")

        val toStringTag = jsGlobal.Symbol.get("toStringTag", Scopable.OR_NULL) as? Symbol.Instance
        if (toStringTag != null) {
            (cryptoCtor.prototype() as? GenericObject)?.set(toStringTag, jsGlobal.wrap("Crypto"))
            (subtleCryptoCtor.prototype() as? GenericObject)?.set(toStringTag, jsGlobal.wrap("SubtleCrypto"))
            (cryptoKeyCtor.prototype() as? GenericObject)?.set(toStringTag, jsGlobal.wrap("CryptoKey"))
        }

        val subtleObj = buildSubtleCryptoObject()
        val cryptoObj = buildCryptoObject(subtleObj)

        for ((name, value) in listOf(
            "Crypto" to cryptoCtor,
            "SubtleCrypto" to subtleCryptoCtor,
            "CryptoKey" to cryptoKeyCtor,
            "crypto" to cryptoObj
        )) {
            windowObj.setHidden(name, value)
            jsGlobal.setHidden(name, value)
        }
    }

    fun clearTransientState() {
        cryptoKeyMap.clear()
    }

    private fun buildCryptoObject(subtleObj: GenericObject): GenericObject {
        val cryptoObj = GenericObject(cryptoCtor, jsGlobal)
        cryptoObj.defineProperty("subtle", fn("get_subtle") { _, _ -> subtleObj }, jsGlobal.NOOP)

        cryptoObj.setHidden("getRandomValues", fn("getRandomValues") { _, params ->
            val target = params.getOrNull(0)
                ?: throwDomError("TypeMismatchError", "Failed to execute 'getRandomValues' on 'Crypto': 1 argument required.")
            fillRandomValues(target)
            target
        })

        cryptoObj.setHidden("randomUUID", fn("randomUUID") { _, _ ->
            jsGlobal.wrap(KNode.crypto.randomUUID())
        })
        return cryptoObj
    }

    private fun fillRandomValues(target: BaseObject) {
        if (target === Undefined || target === Null || target is Float32Array.Instance || target is Float64Array.Instance) {
            throwDomError("TypeMismatchError", "getRandomValues requires an integer TypedArray.")
        }
        val elemBytes = when (target) {
            is Uint8Array.Instance -> 1 // covers Uint8Array, Int8Array, Uint8ClampedArray
            is Uint16Array.Instance -> 2 // covers Uint16Array, Int16Array
            is Uint32Array.Instance -> 4 // covers Uint32Array, Int32Array
            else -> throwDomError("TypeMismatchError", "Argument to Crypto.getRandomValues must be an integer ArrayBufferView.")
        }
        val len = target.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()
            ?: throwDomError("TypeMismatchError", "Invalid TypedArray length.")
        val byteLen = len * elemBytes
        if (byteLen > 65_536) {
            throwDomError("QuotaExceededError", "The ArrayBufferView's byte length ($byteLen) exceeds the number of bytes of entropy available via this API (65536).")
        }
        if (byteLen == 0) return

        val random = KNode.crypto.randomBytes(byteLen).toByteArray()
        when (target) {
            is Uint8Array.Instance -> {
                val backing = target.bufferBacking
                if (backing != null) {
                    if (!backing.isDetached) {
                        random.copyInto(backing.bytes, target.bufferByteOffset, 0, byteLen)
                    }
                } else {
                    val storage = target.arrayStorage
                    if (storage != null) {
                        random.copyInto(storage, 0, 0, minOf(byteLen, storage.size))
                    }
                }
            }
            is Uint16Array.Instance -> {
                val signed = target is Int16Array.Instance
                for (i in 0 until len) {
                    val b0 = random[i * 2].toInt() and 0xFF
                    val b1 = random[i * 2 + 1].toInt() and 0xFF
                    val raw = b0 or (b1 shl 8)
                    val v = if (signed) raw.toShort().toDouble() else raw.toDouble()
                    target.set(i, jsGlobal.wrap(v))
                }
            }
            is Uint32Array.Instance -> {
                val signed = target is Int32Array.Instance
                for (i in 0 until len) {
                    val o = i * 4
                    val raw = (random[o].toInt() and 0xFF) or
                        ((random[o + 1].toInt() and 0xFF) shl 8) or
                        ((random[o + 2].toInt() and 0xFF) shl 16) or
                        ((random[o + 3].toInt() and 0xFF) shl 24)
                    val v = if (signed) raw.toDouble() else (raw.toLong() and 0xFFFFFFFFL).toDouble()
                    target.set(i, jsGlobal.wrap(v))
                }
            }
        }
        val sourceBuf = target.get("__sourceBuffer", Scopable.OR_NULL)
        val sourceBytes = (sourceBuf?.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance)?.arrayStorage
        if (sourceBytes != null && target is Uint8Array.Instance) {
            val offset = (target.get("byteOffset", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 0)
                .coerceIn(0, sourceBytes.size)
            val copyLen = minOf(byteLen, sourceBytes.size - offset)
            random.copyInto(sourceBytes, offset, 0, copyLen)
        }
    }

    private fun buildSubtleCryptoObject(): GenericObject {
        val subtle = GenericObject(subtleCryptoCtor, jsGlobal)

        subtle.setHidden("digest", fn("digest") { _, args ->
            val algArg = args.getOrNull(0)
            val dataArg = args.getOrNull(1)
            val dataSnapshot = trySnapshotBufferSource(dataArg)
            asyncPromise {
                val spec = parseAlgorithmSpec(algArg)
                val digestAlg = normalizeWebDigest(spec.name)
                val bytes = dataSnapshot.getOrThrow()
                val hash = KNode.crypto.createHash(digestAlg).update(KNodeBuffer.from(bytes)).digest().toByteArray()
                createArrayBufferFromBytes(hash)
            }
        })

        subtle.setHidden("generateKey", fn("generateKey") { _, args ->
            val algArg = args.getOrNull(0)
            val extractable = args.getOrNull(1)?.toBool() ?: false
            val usagesArg = args.getOrNull(2)
            asyncPromise {
                val spec = parseAlgorithmSpec(algArg)
                val usages = parseUsages(usagesArg)
                executeGenerateKey(spec, extractable, usages)
            }
        })

        subtle.setHidden("importKey", fn("importKey") { _, args ->
            val format = args.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            val keyDataArg = args.getOrNull(1)
            val algArg = args.getOrNull(2)
            val extractable = args.getOrNull(3)?.toBool() ?: false
            val usagesArg = args.getOrNull(4)
            val rawSnapshot = if (!format.equals("jwk", ignoreCase = true)) trySnapshotBufferSource(keyDataArg) else null
            asyncPromise {
                val spec = parseAlgorithmSpec(algArg)
                val usages = parseUsages(usagesArg)
                executeImportKey(format, rawSnapshot, keyDataArg, spec, extractable, usages)
            }
        })

        subtle.setHidden("exportKey", fn("exportKey") { _, args ->
            val format = args.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            val keyArg = args.getOrNull(1)
            asyncPromise {
                val entry = requireCryptoKey(keyArg)
                if (!entry.extractable) {
                    throw WebCryptoException("InvalidAccessError", "Key is not extractable.")
                }
                executeExportKey(format, entry)
            }
        })

        subtle.setHidden("encrypt", fn("encrypt") { _, args ->
            val algArg = args.getOrNull(0)
            val keyArg = args.getOrNull(1)
            val dataArg = args.getOrNull(2)
            val dataSnapshot = trySnapshotBufferSource(dataArg)
            asyncPromise {
                val spec = parseAlgorithmSpec(algArg)
                val entry = requireCryptoKey(keyArg)
                requireKeyUsage(entry, "encrypt")
                executeEncrypt(spec, entry, dataSnapshot.getOrThrow())
            }
        })

        subtle.setHidden("decrypt", fn("decrypt") { _, args ->
            val algArg = args.getOrNull(0)
            val keyArg = args.getOrNull(1)
            val dataArg = args.getOrNull(2)
            val dataSnapshot = trySnapshotBufferSource(dataArg)
            asyncPromise {
                val spec = parseAlgorithmSpec(algArg)
                val entry = requireCryptoKey(keyArg)
                requireKeyUsage(entry, "decrypt")
                executeDecrypt(spec, entry, dataSnapshot.getOrThrow())
            }
        })

        subtle.setHidden("sign", fn("sign") { _, args ->
            val algArg = args.getOrNull(0)
            val keyArg = args.getOrNull(1)
            val dataArg = args.getOrNull(2)
            val dataSnapshot = trySnapshotBufferSource(dataArg)
            asyncPromise {
                val spec = parseAlgorithmSpec(algArg)
                val entry = requireCryptoKey(keyArg)
                requireKeyUsage(entry, "sign")
                executeSign(spec, entry, dataSnapshot.getOrThrow())
            }
        })

        subtle.setHidden("verify", fn("verify") { _, args ->
            val algArg = args.getOrNull(0)
            val keyArg = args.getOrNull(1)
            val sigArg = args.getOrNull(2)
            val dataArg = args.getOrNull(3)
            val sigSnapshot = trySnapshotBufferSource(sigArg)
            val dataSnapshot = trySnapshotBufferSource(dataArg)
            asyncPromise {
                val spec = parseAlgorithmSpec(algArg)
                val entry = requireCryptoKey(keyArg)
                requireKeyUsage(entry, "verify")
                jsGlobal.wrap(executeVerify(spec, entry, sigSnapshot.getOrThrow(), dataSnapshot.getOrThrow()))
            }
        })

        subtle.setHidden("deriveBits", fn("deriveBits") { _, args ->
            val algArg = args.getOrNull(0)
            val baseKeyArg = args.getOrNull(1)
            val lengthBits = args.getOrNull(2)?.takeIf { it !== Undefined && it !== Null }?.toInt()
            asyncPromise {
                val spec = parseAlgorithmSpec(algArg)
                val baseEntry = requireCryptoKey(baseKeyArg)
                requireKeyUsage(baseEntry, "deriveBits")
                val bits = lengthBits
                    ?: throw WebCryptoException("TypeError", "deriveBits requires a numeric bit length.")
                val derived = executeDeriveBits(spec, baseEntry, bits)
                createArrayBufferFromBytes(derived)
            }
        })

        subtle.setHidden("deriveKey", fn("deriveKey") { _, args ->
            val algArg = args.getOrNull(0)
            val baseKeyArg = args.getOrNull(1)
            val derivedAlgArg = args.getOrNull(2)
            val extractable = args.getOrNull(3)?.toBool() ?: false
            val usagesArg = args.getOrNull(4)
            asyncPromise {
                val spec = parseAlgorithmSpec(algArg)
                val baseEntry = requireCryptoKey(baseKeyArg)
                requireKeyUsage(baseEntry, "deriveKey")
                val derivedSpec = parseAlgorithmSpec(derivedAlgArg)
                val usages = parseUsages(usagesArg)
                executeDeriveKey(spec, baseEntry, derivedSpec, extractable, usages)
            }
        })

        subtle.setHidden("wrapKey", fn("wrapKey") { _, args ->
            val format = args.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            val keyArg = args.getOrNull(1)
            val wrappingKeyArg = args.getOrNull(2)
            val wrapAlgArg = args.getOrNull(3)
            asyncPromise {
                val keyEntry = requireCryptoKey(keyArg)
                if (!keyEntry.extractable) {
                    throw WebCryptoException("InvalidAccessError", "Key to wrap is not extractable.")
                }
                val wrappingEntry = requireCryptoKey(wrappingKeyArg)
                requireKeyUsage(wrappingEntry, "wrapKey")
                val wrapSpec = parseAlgorithmSpec(wrapAlgArg)
                val exported = executeExportKey(format, keyEntry)
                val plainBytes = if (format.equals("jwk", ignoreCase = true)) {
                    val jsonMod = jsGlobal.get("JSON", Scopable.OR_NULL)
                    val stringify = jsonMod?.get("stringify", Scopable.OR_NULL) as? BaseFunction
                    (stringify?.call(jsonMod, exported)?.toString() ?: "{}").encodeToByteArray()
                } else {
                    extractBufferSource(exported)
                }
                executeEncrypt(wrapSpec, wrappingEntry, plainBytes)
            }
        })

        subtle.setHidden("unwrapKey", fn("unwrapKey") { _, args ->
            val format = args.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            val wrappedKeyArg = args.getOrNull(1)
            val unwrappingKeyArg = args.getOrNull(2)
            val unwrapAlgArg = args.getOrNull(3)
            val unwrappedKeyAlgArg = args.getOrNull(4)
            val extractable = args.getOrNull(5)?.toBool() ?: false
            val usagesArg = args.getOrNull(6)
            val wrappedSnapshot = trySnapshotBufferSource(wrappedKeyArg)
            asyncPromise {
                val unwrappingEntry = requireCryptoKey(unwrappingKeyArg)
                requireKeyUsage(unwrappingEntry, "unwrapKey")
                val unwrapSpec = parseAlgorithmSpec(unwrapAlgArg)
                val unwrappedSpec = parseAlgorithmSpec(unwrappedKeyAlgArg)
                val usages = parseUsages(usagesArg)
                val plainObj = executeDecrypt(unwrapSpec, unwrappingEntry, wrappedSnapshot.getOrThrow())
                val plainBytes = extractBufferSource(plainObj)
                if (format.equals("jwk", ignoreCase = true)) {
                    val jsonMod = jsGlobal.get("JSON", Scopable.OR_NULL)
                    val parseFn = jsonMod?.get("parse", Scopable.OR_NULL) as? BaseFunction
                    val jwkObj = parseFn?.call(jsonMod, jsGlobal.wrap(plainBytes.decodeToString()))
                        ?: throw WebCryptoException("DataError", "Invalid unwrapped JWK JSON.")
                    executeImportKey("jwk", null, jwkObj, unwrappedSpec, extractable, usages)
                } else {
                    executeImportKey(format, Result.success(plainBytes), null, unwrappedSpec, extractable, usages)
                }
            }
        })

        return subtle
    }

    private fun executeGenerateKey(
        spec: AlgorithmSpec,
        extractable: Boolean,
        usages: List<String>
    ): BaseObject {
        val canonical = canonicalAlgorithmName(spec.name)
        return when (canonical) {
            "AES-GCM", "AES-CBC", "AES-CTR", "AES-KW" -> {
                validateUsagesNonEmpty(usages)
                val allowed = when (canonical) {
                    "AES-KW" -> setOf("wrapKey", "unwrapKey")
                    else -> setOf("encrypt", "decrypt", "wrapKey", "unwrapKey")
                }
                validateAllowedUsages(usages, allowed, canonical)
                val lengthBits = spec.rawObj?.get("length", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toInt()
                    ?: throw WebCryptoException("OperationError", "$canonical generateKey requires algorithm.length (128, 192, or 256).")
                if (lengthBits !in setOf(128, 192, 256)) {
                    throw WebCryptoException("OperationError", "Unsupported AES key length: $lengthBits bits.")
                }
                val keyBytes = KNode.crypto.randomBytes(lengthBits / 8).toByteArray()
                val algObj = GenericObject(jsGlobal).apply {
                    setHidden("name", jsGlobal.wrap(canonical))
                    setHidden("length", jsGlobal.wrap(lengthBits.toDouble()))
                }
                createCryptoKeyWrapper(
                    CryptoKeyEntry(
                        type = "secret",
                        extractable = extractable,
                        algorithmObj = algObj,
                        algorithmName = canonical,
                        usages = usages,
                        material = KeyMaterial.Symmetric(keyBytes)
                    )
                )
            }
            "HMAC" -> {
                validateUsagesNonEmpty(usages)
                validateAllowedUsages(usages, setOf("sign", "verify"), "HMAC")
                val hashSpec = resolveRequiredHashName(spec.rawObj)
                val defaultBits = hmacBlockSizeBits(hashSpec)
                val lengthBits = spec.rawObj?.get("length", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toInt()
                    ?: defaultBits
                if (lengthBits <= 0 || lengthBits % 8 != 0) {
                    throw WebCryptoException("OperationError", "Invalid HMAC key length: $lengthBits bits.")
                }
                val keyBytes = KNode.crypto.randomBytes(lengthBits / 8).toByteArray()
                val algObj = buildHmacAlgorithmObj(lengthBits, hashSpec)
                createCryptoKeyWrapper(
                    CryptoKeyEntry(
                        type = "secret",
                        extractable = extractable,
                        algorithmObj = algObj,
                        algorithmName = "HMAC",
                        usages = usages,
                        material = KeyMaterial.Symmetric(keyBytes)
                    )
                )
            }
            "RSASSA-PKCS1-v1_5", "RSA-PSS", "RSA-OAEP" -> {
                validateUsagesNonEmpty(usages)
                val allowed = when (canonical) {
                    "RSA-OAEP" -> setOf("encrypt", "decrypt", "wrapKey", "unwrapKey")
                    else -> setOf("sign", "verify")
                }
                validateAllowedUsages(usages, allowed, canonical)
                val modulusLength = spec.rawObj?.get("modulusLength", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 2048
                if (modulusLength < 1024 || modulusLength > 16384) {
                    throw WebCryptoException("OperationError", "Unsupported RSA modulusLength: $modulusLength.")
                }
                val pubExpBytes = spec.rawObj?.get("publicExponent", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }
                    ?.let { extractBufferSource(it) }
                    ?: byteArrayOf(0x01, 0x00, 0x01)
                val hashSpec = resolveRequiredHashName(spec.rawObj)
                val pair = generateKeyPairBlocking("rsa", KNodeKeyPairOptions(modulusLength = modulusLength))
                val algObj = buildRsaAlgorithmObj(canonical, modulusLength, pubExpBytes, hashSpec)
                val pubUsages = usages.filter { it == "verify" || it == "encrypt" || it == "wrapKey" }
                val privUsages = usages.filter { it == "sign" || it == "decrypt" || it == "unwrapKey" }
                val pubKey = createCryptoKeyWrapper(
                    CryptoKeyEntry(
                        type = "public",
                        extractable = true,
                        algorithmObj = algObj,
                        algorithmName = canonical,
                        usages = pubUsages,
                        material = KeyMaterial.Asymmetric(
                            keyKind = "RSA",
                            isPrivate = false,
                            publicPem = pair.publicKeyPem,
                            privatePem = null,
                            modulusLength = modulusLength,
                            publicExponent = pubExpBytes,
                            hashName = hashSpec
                        )
                    )
                )
                val privKey = createCryptoKeyWrapper(
                    CryptoKeyEntry(
                        type = "private",
                        extractable = extractable,
                        algorithmObj = algObj,
                        algorithmName = canonical,
                        usages = privUsages,
                        material = KeyMaterial.Asymmetric(
                            keyKind = "RSA",
                            isPrivate = true,
                            publicPem = pair.publicKeyPem,
                            privatePem = pair.privateKeyPem,
                            modulusLength = modulusLength,
                            publicExponent = pubExpBytes,
                            hashName = hashSpec
                        )
                    )
                )
                GenericObject(jsGlobal).apply {
                    set("publicKey", pubKey)
                    set("privateKey", privKey)
                }
            }
            "ECDSA", "ECDH" -> {
                validateUsagesNonEmpty(usages)
                val allowed = if (canonical == "ECDSA") setOf("sign", "verify") else setOf("deriveKey", "deriveBits")
                validateAllowedUsages(usages, allowed, canonical)
                val curveRaw = spec.rawObj?.get("namedCurve", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toString()
                    ?: throw WebCryptoException("OperationError", "$canonical requires namedCurve.")
                val webCurve = normalizeWebCurveName(curveRaw)
                val knodeCurve = webCurveToKNodeCurve(webCurve)
                val pair = generateKeyPairBlocking("ec", KNodeKeyPairOptions(namedCurve = knodeCurve))
                val algObj = GenericObject(jsGlobal).apply {
                    setHidden("name", jsGlobal.wrap(canonical))
                    setHidden("namedCurve", jsGlobal.wrap(webCurve))
                }
                val pubUsages = if (canonical == "ECDSA") usages.filter { it == "verify" } else emptyList()
                val privUsages = if (canonical == "ECDSA") usages.filter { it == "sign" } else usages
                val pubKey = createCryptoKeyWrapper(
                    CryptoKeyEntry(
                        type = "public",
                        extractable = true,
                        algorithmObj = algObj,
                        algorithmName = canonical,
                        usages = pubUsages,
                        material = KeyMaterial.Asymmetric(
                            keyKind = "EC",
                            isPrivate = false,
                            publicPem = pair.publicKeyPem,
                            privatePem = null,
                            namedCurve = webCurve
                        )
                    )
                )
                val privKey = createCryptoKeyWrapper(
                    CryptoKeyEntry(
                        type = "private",
                        extractable = extractable,
                        algorithmObj = algObj,
                        algorithmName = canonical,
                        usages = privUsages,
                        material = KeyMaterial.Asymmetric(
                            keyKind = "EC",
                            isPrivate = true,
                            publicPem = pair.publicKeyPem,
                            privatePem = pair.privateKeyPem,
                            namedCurve = webCurve
                        )
                    )
                )
                GenericObject(jsGlobal).apply {
                    set("publicKey", pubKey)
                    set("privateKey", privKey)
                }
            }
            "Ed25519" -> {
                validateUsagesNonEmpty(usages)
                validateAllowedUsages(usages, setOf("sign", "verify"), "Ed25519")
                val pair = try {
                    generateKeyPairBlocking("ed25519", KNodeKeyPairOptions())
                } catch (err: KNodeException) {
                    if (err.code == "ERR_CRYPTO_INVALID_KEYTYPE") {
                        throw WebCryptoException("NotSupportedError", "Ed25519 key generation is not supported on this platform.", err)
                    }
                    throw err
                }
                val algObj = GenericObject(jsGlobal).apply {
                    setHidden("name", jsGlobal.wrap("Ed25519"))
                }
                val pubKey = createCryptoKeyWrapper(
                    CryptoKeyEntry(
                        type = "public",
                        extractable = true,
                        algorithmObj = algObj,
                        algorithmName = "Ed25519",
                        usages = usages.filter { it == "verify" },
                        material = KeyMaterial.Asymmetric("Ed25519", isPrivate = false, publicPem = pair.publicKeyPem, privatePem = null)
                    )
                )
                val privKey = createCryptoKeyWrapper(
                    CryptoKeyEntry(
                        type = "private",
                        extractable = extractable,
                        algorithmObj = algObj,
                        algorithmName = "Ed25519",
                        usages = usages.filter { it == "sign" },
                        material = KeyMaterial.Asymmetric("Ed25519", isPrivate = true, publicPem = pair.publicKeyPem, privatePem = pair.privateKeyPem)
                    )
                )
                GenericObject(jsGlobal).apply {
                    set("publicKey", pubKey)
                    set("privateKey", privKey)
                }
            }
            else -> throw WebCryptoException("NotSupportedError", "Unsupported generateKey algorithm '${spec.name}'.")
        }
    }

    private fun executeImportKey(
        formatRaw: String,
        rawSnapshot: Result<ByteArray>?,
        keyDataObj: BaseObject?,
        spec: AlgorithmSpec,
        extractable: Boolean,
        usages: List<String>
    ): GenericObject {
        val format = formatRaw.lowercase()
        val canonical = canonicalAlgorithmName(spec.name)
        if ((canonical == "PBKDF2" || canonical == "HKDF") && extractable) {
            throw WebCryptoException("SyntaxError", "$canonical keys cannot be extractable.")
        }

        return when (format) {
            "raw" -> {
                val bytes = rawSnapshot?.getOrThrow()
                    ?: throw WebCryptoException("DataError", "Invalid raw keyData.")
                when (canonical) {
                    "AES-GCM", "AES-CBC", "AES-CTR", "AES-KW" -> {
                        validateUsagesNonEmpty(usages)
                        val allowed = if (canonical == "AES-KW") setOf("wrapKey", "unwrapKey") else setOf("encrypt", "decrypt", "wrapKey", "unwrapKey")
                        validateAllowedUsages(usages, allowed, canonical)
                        if (bytes.size !in setOf(16, 24, 32)) {
                            throw WebCryptoException("DataError", "Invalid AES key length: ${bytes.size * 8} bits.")
                        }
                        val algObj = GenericObject(jsGlobal).apply {
                            setHidden("name", jsGlobal.wrap(canonical))
                            setHidden("length", jsGlobal.wrap((bytes.size * 8).toDouble()))
                        }
                        createCryptoKeyWrapper(
                            CryptoKeyEntry("secret", extractable, algObj, canonical, usages, KeyMaterial.Symmetric(bytes.copyOf()))
                        )
                    }
                    "HMAC" -> {
                        validateUsagesNonEmpty(usages)
                        validateAllowedUsages(usages, setOf("sign", "verify"), "HMAC")
                        if (bytes.isEmpty()) throw WebCryptoException("DataError", "HMAC key must not be empty.")
                        val hashSpec = resolveRequiredHashName(spec.rawObj)
                        val bitLen = spec.rawObj?.get("length", Scopable.OR_NULL)
                            ?.takeIf { it !== Undefined && it !== Null }?.toInt()
                            ?: (bytes.size * 8)
                        val usedBytes = if (bitLen / 8 <= bytes.size) bytes.copyOf(bitLen / 8) else bytes.copyOf()
                        val algObj = buildHmacAlgorithmObj(usedBytes.size * 8, hashSpec)
                        createCryptoKeyWrapper(
                            CryptoKeyEntry("secret", extractable, algObj, "HMAC", usages, KeyMaterial.Symmetric(usedBytes))
                        )
                    }
                    "PBKDF2", "HKDF" -> {
                        validateUsagesNonEmpty(usages)
                        validateAllowedUsages(usages, setOf("deriveKey", "deriveBits"), canonical)
                        val algObj = GenericObject(jsGlobal).apply { setHidden("name", jsGlobal.wrap(canonical)) }
                        createCryptoKeyWrapper(
                            CryptoKeyEntry("secret", false, algObj, canonical, usages, KeyMaterial.Symmetric(bytes.copyOf()))
                        )
                    }
                    "Ed25519" -> {
                        validateAllowedUsages(usages, setOf("verify"), "Ed25519")
                        if (bytes.size != 32) {
                            throw WebCryptoException("DataError", "Raw Ed25519 public key must be 32 bytes.")
                        }
                        val spkiDer = ED25519_SPKI_PREFIX + bytes
                        val pem = formatPem("PUBLIC KEY", spkiDer)
                        val algObj = GenericObject(jsGlobal).apply { setHidden("name", jsGlobal.wrap("Ed25519")) }
                        createCryptoKeyWrapper(
                            CryptoKeyEntry(
                                "public",
                                extractable,
                                algObj,
                                "Ed25519",
                                usages,
                                KeyMaterial.Asymmetric("Ed25519", false, pem, null)
                            )
                        )
                    }
                    "ECDSA", "ECDH" -> {
                        val allowed = if (canonical == "ECDSA") setOf("verify") else emptySet()
                        validateAllowedUsages(usages, allowed, canonical)
                        val curveRaw = spec.rawObj?.get("namedCurve", Scopable.OR_NULL)
                            ?.takeIf { it !== Undefined && it !== Null }?.toString()
                            ?: throw WebCryptoException("DataError", "$canonical raw import requires namedCurve.")
                        val webCurve = normalizeWebCurveName(curveRaw)
                        val coordLen = ecCoordSize(webCurve)
                        if (bytes.size != 1 + coordLen * 2 || bytes[0].toInt() != 0x04) {
                            throw WebCryptoException("DataError", "Invalid uncompressed EC raw public key for $webCurve.")
                        }
                        val x = bytes.copyOfRange(1, 1 + coordLen)
                        val y = bytes.copyOfRange(1 + coordLen, 1 + coordLen * 2)
                        val pem = formatPem("PUBLIC KEY", buildEcSpkiDer(webCurve, x, y))
                        val algObj = GenericObject(jsGlobal).apply {
                            setHidden("name", jsGlobal.wrap(canonical))
                            setHidden("namedCurve", jsGlobal.wrap(webCurve))
                        }
                        createCryptoKeyWrapper(
                            CryptoKeyEntry(
                                "public",
                                extractable,
                                algObj,
                                canonical,
                                usages,
                                KeyMaterial.Asymmetric("EC", false, pem, null, namedCurve = webCurve)
                            )
                        )
                    }
                    else -> throw WebCryptoException("NotSupportedError", "Raw import not supported for '$canonical'.")
                }
            }
            "spki", "pkcs8" -> {
                val der = rawSnapshot?.getOrThrow()
                    ?: throw WebCryptoException("DataError", "Invalid $format keyData.")
                val isPrivate = format == "pkcs8"
                val pemLabel = if (isPrivate) "PRIVATE KEY" else "PUBLIC KEY"
                val pem = formatPem(pemLabel, der)
                importAsymmetricPem(canonical, isPrivate, pem, spec, extractable, usages)
            }
            "jwk" -> {
                val jwk = keyDataObj as? GenericObject
                    ?: throw WebCryptoException("DataError", "JWK keyData must be an object.")
                importJwkKey(jwk, spec, canonical, extractable, usages)
            }
            else -> throw WebCryptoException("NotSupportedError", "Unsupported key import format '$formatRaw'.")
        }
    }

    private fun importAsymmetricPem(
        canonical: String,
        isPrivate: Boolean,
        pem: String,
        spec: AlgorithmSpec,
        extractable: Boolean,
        usages: List<String>
    ): GenericObject {
        val keyTypeStr = if (isPrivate) "private" else "public"
        return when (canonical) {
            "RSASSA-PKCS1-v1_5", "RSA-PSS", "RSA-OAEP" -> {
                val allowed = when (canonical) {
                    "RSA-OAEP" -> if (isPrivate) setOf("decrypt", "unwrapKey") else setOf("encrypt", "wrapKey")
                    else -> if (isPrivate) setOf("sign") else setOf("verify")
                }
                validateAllowedUsages(usages, allowed, canonical)
                if (isPrivate && usages.isEmpty()) throw WebCryptoException("SyntaxError", "Usages cannot be empty for private key.")
                val hashSpec = resolveRequiredHashName(spec.rawObj)
                val (n, e) = extractRsaPublicModExpFromDer(parsePemDer(pem))
                val algObj = buildRsaAlgorithmObj(canonical, n.size * 8, e, hashSpec)
                createCryptoKeyWrapper(
                    CryptoKeyEntry(
                        type = keyTypeStr,
                        extractable = extractable,
                        algorithmObj = algObj,
                        algorithmName = canonical,
                        usages = usages,
                        material = KeyMaterial.Asymmetric(
                            keyKind = "RSA",
                            isPrivate = isPrivate,
                            publicPem = if (!isPrivate) pem else formatPem("PUBLIC KEY", buildRsaSpkiDer(n, e)),
                            privatePem = if (isPrivate) pem else null,
                            modulusLength = n.size * 8,
                            publicExponent = e,
                            hashName = hashSpec
                        )
                    )
                )
            }
            "ECDSA", "ECDH" -> {
                val allowed = when (canonical) {
                    "ECDSA" -> if (isPrivate) setOf("sign") else setOf("verify")
                    else -> if (isPrivate) setOf("deriveKey", "deriveBits") else emptySet()
                }
                validateAllowedUsages(usages, allowed, canonical)
                val curveRaw = spec.rawObj?.get("namedCurve", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toString()
                    ?: throw WebCryptoException("DataError", "$canonical import requires namedCurve.")
                val webCurve = normalizeWebCurveName(curveRaw)
                val algObj = GenericObject(jsGlobal).apply {
                    setHidden("name", jsGlobal.wrap(canonical))
                    setHidden("namedCurve", jsGlobal.wrap(webCurve))
                }
                createCryptoKeyWrapper(
                    CryptoKeyEntry(
                        type = keyTypeStr,
                        extractable = extractable,
                        algorithmObj = algObj,
                        algorithmName = canonical,
                        usages = usages,
                        material = KeyMaterial.Asymmetric(
                            keyKind = "EC",
                            isPrivate = isPrivate,
                            publicPem = if (!isPrivate) pem else null,
                            privatePem = if (isPrivate) pem else null,
                            namedCurve = webCurve
                        )
                    )
                )
            }
            "Ed25519" -> {
                val allowed = if (isPrivate) setOf("sign") else setOf("verify")
                validateAllowedUsages(usages, allowed, "Ed25519")
                val algObj = GenericObject(jsGlobal).apply { setHidden("name", jsGlobal.wrap("Ed25519")) }
                createCryptoKeyWrapper(
                    CryptoKeyEntry(
                        type = keyTypeStr,
                        extractable = extractable,
                        algorithmObj = algObj,
                        algorithmName = "Ed25519",
                        usages = usages,
                        material = KeyMaterial.Asymmetric(
                            keyKind = "Ed25519",
                            isPrivate = isPrivate,
                            publicPem = if (!isPrivate) pem else null,
                            privatePem = if (isPrivate) pem else null
                        )
                    )
                )
            }
            else -> throw WebCryptoException("NotSupportedError", "Unsupported SPKI/PKCS8 algorithm '$canonical'.")
        }
    }

    private fun importJwkKey(
        jwk: GenericObject,
        spec: AlgorithmSpec,
        canonical: String,
        extractable: Boolean,
        usages: List<String>
    ): GenericObject {
        val kty = jwk.get("kty", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
            ?: throw WebCryptoException("DataError", "JWK missing required 'kty' property.")
        val jwkExt = jwk.get("ext", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
        if (jwkExt != null && !jwkExt.toBool() && extractable) {
            throw WebCryptoException("DataError", "JWK 'ext' is false, cannot import with extractable=true.")
        }
        return when (kty) {
            "oct" -> {
                val kStr = jwk.get("k", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
                    ?: throw WebCryptoException("DataError", "Symmetric JWK missing 'k'.")
                val keyBytes = base64UrlDecode(kStr)
                    ?: throw WebCryptoException("DataError", "Invalid base64url in JWK 'k'.")
                when (canonical) {
                    "AES-GCM", "AES-CBC", "AES-CTR", "AES-KW" -> {
                        validateUsagesNonEmpty(usages)
                        val allowed = if (canonical == "AES-KW") setOf("wrapKey", "unwrapKey") else setOf("encrypt", "decrypt", "wrapKey", "unwrapKey")
                        validateAllowedUsages(usages, allowed, canonical)
                        if (keyBytes.size !in setOf(16, 24, 32)) {
                            throw WebCryptoException("DataError", "Invalid AES JWK key length.")
                        }
                        val algObj = GenericObject(jsGlobal).apply {
                            setHidden("name", jsGlobal.wrap(canonical))
                            setHidden("length", jsGlobal.wrap((keyBytes.size * 8).toDouble()))
                        }
                        createCryptoKeyWrapper(
                            CryptoKeyEntry("secret", extractable, algObj, canonical, usages, KeyMaterial.Symmetric(keyBytes))
                        )
                    }
                    "HMAC" -> {
                        validateUsagesNonEmpty(usages)
                        validateAllowedUsages(usages, setOf("sign", "verify"), "HMAC")
                        val hashSpec = resolveRequiredHashName(spec.rawObj)
                        val algObj = buildHmacAlgorithmObj(keyBytes.size * 8, hashSpec)
                        createCryptoKeyWrapper(
                            CryptoKeyEntry("secret", extractable, algObj, "HMAC", usages, KeyMaterial.Symmetric(keyBytes))
                        )
                    }
                    else -> throw WebCryptoException("DataError", "Cannot import 'oct' JWK for '$canonical'.")
                }
            }
            "EC" -> {
                val crv = normalizeWebCurveName(
                    jwk.get("crv", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
                        ?: throw WebCryptoException("DataError", "EC JWK missing 'crv'.")
                )
                val x = base64UrlDecode(jwk.get("x", Scopable.OR_NULL)?.toString().orEmpty())
                    ?: throw WebCryptoException("DataError", "EC JWK missing/invalid 'x'.")
                val y = base64UrlDecode(jwk.get("y", Scopable.OR_NULL)?.toString().orEmpty())
                    ?: throw WebCryptoException("DataError", "EC JWK missing/invalid 'y'.")
                val d = jwk.get("d", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
                    ?.let { base64UrlDecode(it) ?: throw WebCryptoException("DataError", "EC JWK invalid 'd'.") }
                val isPrivate = d != null
                val pem = if (isPrivate) {
                    formatPem("PRIVATE KEY", buildEcPkcs8Der(crv, x, y, d!!))
                } else {
                    formatPem("PUBLIC KEY", buildEcSpkiDer(crv, x, y))
                }
                val spkiPem = formatPem("PUBLIC KEY", buildEcSpkiDer(crv, x, y))
                val allowed = when (canonical) {
                    "ECDSA" -> if (isPrivate) setOf("sign") else setOf("verify")
                    "ECDH" -> if (isPrivate) setOf("deriveKey", "deriveBits") else emptySet()
                    else -> throw WebCryptoException("DataError", "Cannot import EC JWK for '$canonical'.")
                }
                validateAllowedUsages(usages, allowed, canonical)
                val algObj = GenericObject(jsGlobal).apply {
                    setHidden("name", jsGlobal.wrap(canonical))
                    setHidden("namedCurve", jsGlobal.wrap(crv))
                }
                createCryptoKeyWrapper(
                    CryptoKeyEntry(
                        type = if (isPrivate) "private" else "public",
                        extractable = extractable,
                        algorithmObj = algObj,
                        algorithmName = canonical,
                        usages = usages,
                        material = KeyMaterial.Asymmetric("EC", isPrivate, spkiPem, if (isPrivate) pem else null, namedCurve = crv)
                    )
                )
            }
            "RSA" -> {
                val n = base64UrlDecode(jwk.get("n", Scopable.OR_NULL)?.toString().orEmpty())
                    ?: throw WebCryptoException("DataError", "RSA JWK missing 'n'.")
                val e = base64UrlDecode(jwk.get("e", Scopable.OR_NULL)?.toString().orEmpty())
                    ?: throw WebCryptoException("DataError", "RSA JWK missing 'e'.")
                val d = jwk.get("d", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
                    ?.let { base64UrlDecode(it) }
                val isPrivate = d != null
                val spkiPem = formatPem("PUBLIC KEY", buildRsaSpkiDer(n, e))
                val privPem = if (isPrivate) {
                    val p = base64UrlDecode(jwk.get("p", Scopable.OR_NULL)?.toString().orEmpty())
                        ?: throw WebCryptoException("DataError", "RSA private JWK missing 'p'.")
                    val q = base64UrlDecode(jwk.get("q", Scopable.OR_NULL)?.toString().orEmpty())
                        ?: throw WebCryptoException("DataError", "RSA private JWK missing 'q'.")
                    val dp = base64UrlDecode(jwk.get("dp", Scopable.OR_NULL)?.toString().orEmpty()) ?: ByteArray(1)
                    val dq = base64UrlDecode(jwk.get("dq", Scopable.OR_NULL)?.toString().orEmpty()) ?: ByteArray(1)
                    val qi = base64UrlDecode(jwk.get("qi", Scopable.OR_NULL)?.toString().orEmpty()) ?: ByteArray(1)
                    formatPem("PRIVATE KEY", buildRsaPkcs8Der(n, e, p, q, d!!, dp, dq, qi))
                } else null
                val hashSpec = resolveRequiredHashName(spec.rawObj)
                val allowed = if (canonical == "RSA-OAEP") {
                    if (isPrivate) setOf("decrypt", "unwrapKey") else setOf("encrypt", "wrapKey")
                } else {
                    if (isPrivate) setOf("sign") else setOf("verify")
                }
                validateAllowedUsages(usages, allowed, canonical)
                val algObj = buildRsaAlgorithmObj(canonical, n.size * 8, e, hashSpec)
                createCryptoKeyWrapper(
                    CryptoKeyEntry(
                        type = if (isPrivate) "private" else "public",
                        extractable = extractable,
                        algorithmObj = algObj,
                        algorithmName = canonical,
                        usages = usages,
                        material = KeyMaterial.Asymmetric("RSA", isPrivate, spkiPem, privPem, modulusLength = n.size * 8, publicExponent = e, hashName = hashSpec)
                    )
                )
            }
            "OKP" -> {
                val crv = jwk.get("crv", Scopable.OR_NULL)?.toString()
                if (crv != "Ed25519") throw WebCryptoException("DataError", "Unsupported OKP curve '$crv'.")
                val x = base64UrlDecode(jwk.get("x", Scopable.OR_NULL)?.toString().orEmpty())
                    ?: throw WebCryptoException("DataError", "OKP JWK missing 'x'.")
                val d = jwk.get("d", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
                    ?.let { base64UrlDecode(it) }
                if (x.size != 32 || (d != null && d.size != 32)) {
                    throw WebCryptoException("DataError", "Invalid Ed25519 JWK key component length.")
                }
                val isPrivate = d != null
                val spkiPem = formatPem("PUBLIC KEY", ED25519_SPKI_PREFIX + x)
                val privPem = if (isPrivate) formatPem("PRIVATE KEY", ED25519_PKCS8_PREFIX + d!!) else null
                val allowed = if (isPrivate) setOf("sign") else setOf("verify")
                validateAllowedUsages(usages, allowed, "Ed25519")
                val algObj = GenericObject(jsGlobal).apply { setHidden("name", jsGlobal.wrap("Ed25519")) }
                createCryptoKeyWrapper(
                    CryptoKeyEntry(
                        type = if (isPrivate) "private" else "public",
                        extractable = extractable,
                        algorithmObj = algObj,
                        algorithmName = "Ed25519",
                        usages = usages,
                        material = KeyMaterial.Asymmetric("Ed25519", isPrivate, spkiPem, privPem)
                    )
                )
            }
            else -> throw WebCryptoException("NotSupportedError", "Unsupported JWK kty '$kty'.")
        }
    }

    private fun executeExportKey(formatRaw: String, entry: CryptoKeyEntry): BaseObject {
        val format = formatRaw.lowercase()
        return when (val mat = entry.material) {
            is KeyMaterial.Symmetric -> when (format) {
                "raw" -> createArrayBufferFromBytes(mat.bytes)
                "jwk" -> GenericObject(jsGlobal).apply {
                    set("kty", jsGlobal.wrap("oct"))
                    set("k", jsGlobal.wrap(base64UrlEncode(mat.bytes)))
                    set("ext", jsGlobal.wrap(entry.extractable))
                    set("key_ops", GenericArray(jsGlobal, jsGlobal.Array, entry.usages.map { jsGlobal.wrap(it) as BaseObject? }.toTypedArray()))
                    jwkAlgorithmId(entry)?.let { set("alg", jsGlobal.wrap(it)) }
                }
                else -> throw WebCryptoException("InvalidAccessError", "Secret keys cannot be exported as '$formatRaw'.")
            }
            is KeyMaterial.Asymmetric -> when (format) {
                "spki" -> {
                    if (entry.type != "public") {
                        throw WebCryptoException("InvalidAccessError", "spki export requires a public CryptoKey.")
                    }
                    val pem = mat.publicPem ?: throw WebCryptoException("OperationError", "Public SPKI material unavailable.")
                    createArrayBufferFromBytes(parsePemDer(pem))
                }
                "pkcs8" -> {
                    if (entry.type != "private") {
                        throw WebCryptoException("InvalidAccessError", "pkcs8 export requires a private CryptoKey.")
                    }
                    val pem = mat.privatePem ?: throw WebCryptoException("OperationError", "Private PKCS#8 material unavailable.")
                    createArrayBufferFromBytes(parsePemDer(pem))
                }
                "raw" -> {
                    if (entry.type != "public") {
                        throw WebCryptoException("InvalidAccessError", "raw export requires a public key.")
                    }
                    val pem = mat.publicPem ?: throw WebCryptoException("OperationError", "Public key material unavailable.")
                    val der = parsePemDer(pem)
                    when (mat.keyKind) {
                        "Ed25519" -> createArrayBufferFromBytes(der.copyOfRange(der.size - 32, der.size))
                        "EC" -> {
                            val (_, x, y) = extractEcPointFromSpkiDer(der, ecCoordSize(mat.namedCurve ?: "P-256"))
                            createArrayBufferFromBytes(byteArrayOf(0x04) + x + y)
                        }
                        else -> throw WebCryptoException("NotSupportedError", "raw export not supported for ${mat.keyKind}.")
                    }
                }
                "jwk" -> exportAsymmetricJwk(entry, mat)
                else -> throw WebCryptoException("NotSupportedError", "Unsupported export format '$formatRaw'.")
            }
        }
    }

    private fun exportAsymmetricJwk(entry: CryptoKeyEntry, mat: KeyMaterial.Asymmetric): GenericObject {
        val opsArr = GenericArray(jsGlobal, jsGlobal.Array, entry.usages.map { jsGlobal.wrap(it) as BaseObject? }.toTypedArray())
        return when (mat.keyKind) {
            "EC" -> {
                val curve = mat.namedCurve ?: "P-256"
                val coordSize = ecCoordSize(curve)
                if (mat.isPrivate) {
                    val der = parsePemDer(mat.privatePem!!)
                    val (d, x, y) = extractEcFromPkcs8Der(der, coordSize)
                    GenericObject(jsGlobal).apply {
                        set("kty", jsGlobal.wrap("EC"))
                        set("crv", jsGlobal.wrap(curve))
                        set("x", jsGlobal.wrap(base64UrlEncode(x)))
                        set("y", jsGlobal.wrap(base64UrlEncode(y)))
                        set("d", jsGlobal.wrap(base64UrlEncode(d)))
                        set("ext", jsGlobal.wrap(entry.extractable))
                        set("key_ops", opsArr)
                    }
                } else {
                    val der = parsePemDer(mat.publicPem!!)
                    val (_, x, y) = extractEcPointFromSpkiDer(der, coordSize)
                    GenericObject(jsGlobal).apply {
                        set("kty", jsGlobal.wrap("EC"))
                        set("crv", jsGlobal.wrap(curve))
                        set("x", jsGlobal.wrap(base64UrlEncode(x)))
                        set("y", jsGlobal.wrap(base64UrlEncode(y)))
                        set("ext", jsGlobal.wrap(entry.extractable))
                        set("key_ops", opsArr)
                    }
                }
            }
            "RSA" -> {
                val (n, e) = extractRsaPublicModExpFromDer(parsePemDer(mat.publicPem ?: mat.privatePem!!))
                GenericObject(jsGlobal).apply {
                    set("kty", jsGlobal.wrap("RSA"))
                    set("n", jsGlobal.wrap(base64UrlEncode(n)))
                    set("e", jsGlobal.wrap(base64UrlEncode(e)))
                    if (mat.isPrivate && mat.privatePem != null) {
                        val priv = extractRsaPrivateFieldsFromPkcs8Der(parsePemDer(mat.privatePem))
                        set("d", jsGlobal.wrap(base64UrlEncode(priv.d)))
                        set("p", jsGlobal.wrap(base64UrlEncode(priv.p)))
                        set("q", jsGlobal.wrap(base64UrlEncode(priv.q)))
                        set("dp", jsGlobal.wrap(base64UrlEncode(priv.dp)))
                        set("dq", jsGlobal.wrap(base64UrlEncode(priv.dq)))
                        set("qi", jsGlobal.wrap(base64UrlEncode(priv.qi)))
                    }
                    jwkAlgorithmId(entry)?.let { set("alg", jsGlobal.wrap(it)) }
                    set("ext", jsGlobal.wrap(entry.extractable))
                    set("key_ops", opsArr)
                }
            }
            "Ed25519" -> {
                val pubDer = mat.publicPem?.let { parsePemDer(it) }
                val x = pubDer?.let { it.copyOfRange(it.size - 32, it.size) } ?: ByteArray(32)
                GenericObject(jsGlobal).apply {
                    set("kty", jsGlobal.wrap("OKP"))
                    set("crv", jsGlobal.wrap("Ed25519"))
                    set("x", jsGlobal.wrap(base64UrlEncode(x)))
                    if (mat.isPrivate && mat.privatePem != null) {
                        val privDer = parsePemDer(mat.privatePem)
                        set("d", jsGlobal.wrap(base64UrlEncode(privDer.copyOfRange(privDer.size - 32, privDer.size))))
                    }
                    set("ext", jsGlobal.wrap(entry.extractable))
                    set("key_ops", opsArr)
                }
            }
            else -> throw WebCryptoException("NotSupportedError", "JWK export unsupported for ${mat.keyKind}.")
        }
    }

    private fun executeEncrypt(spec: AlgorithmSpec, entry: CryptoKeyEntry, plaintext: ByteArray): BaseObject {
        val canonical = canonicalAlgorithmName(spec.name)
        if (canonical != entry.algorithmName) {
            throw WebCryptoException("InvalidAccessError", "Algorithm '$canonical' does not match key algorithm '${entry.algorithmName}'.")
        }
        val sym = entry.material as? KeyMaterial.Symmetric
            ?: throw WebCryptoException("NotSupportedError", "Encryption with '$canonical' requires a symmetric CryptoKey.")
        val bits = sym.bytes.size * 8
        val keyBuf = KNodeBuffer.from(sym.bytes)

        return when (canonical) {
            "AES-GCM" -> {
                val iv = extractRequiredBufferParam(spec.rawObj, "iv", canonical)
                if (iv.isEmpty()) throw WebCryptoException("OperationError", "AES-GCM iv must not be empty.")
                val tagLengthBits = spec.rawObj?.get("tagLength", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 128
                if (tagLengthBits !in setOf(32, 64, 96, 104, 112, 120, 128)) {
                    throw WebCryptoException("OperationError", "Invalid AES-GCM tagLength: $tagLengthBits.")
                }
                val tagBytes = tagLengthBits / 8
                val aad = spec.rawObj?.get("additionalData", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }
                    ?.let { extractBufferSource(it) }
                val cipher = KNode.crypto.createCipheriv("aes-$bits-gcm", keyBuf, KNodeBuffer.from(iv), authTagLength = tagBytes)
                if (aad != null && aad.isNotEmpty()) cipher.setAAD(KNodeBuffer.from(aad))
                val c1 = cipher.update(KNodeBuffer.from(plaintext)).toByteArray()
                val c2 = cipher.final().toByteArray()
                val tag = cipher.getAuthTag().toByteArray()
                val combined = ByteArray(c1.size + c2.size + tag.size)
                c1.copyInto(combined, 0)
                c2.copyInto(combined, c1.size)
                tag.copyInto(combined, c1.size + c2.size)
                createArrayBufferFromBytes(combined)
            }
            "AES-CBC" -> {
                val iv = extractRequiredBufferParam(spec.rawObj, "iv", canonical)
                if (iv.size != 16) throw WebCryptoException("OperationError", "AES-CBC iv must be 16 bytes.")
                val cipher = KNode.crypto.createCipheriv("aes-$bits-cbc", keyBuf, KNodeBuffer.from(iv))
                val c1 = cipher.update(KNodeBuffer.from(plaintext)).toByteArray()
                val c2 = cipher.final().toByteArray()
                createArrayBufferFromBytes(c1 + c2)
            }
            "AES-CTR" -> {
                val counter = extractRequiredBufferParam(spec.rawObj, "counter", canonical)
                if (counter.size != 16) throw WebCryptoException("OperationError", "AES-CTR counter must be 16 bytes.")
                val lengthBits = spec.rawObj?.get("length", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toInt()
                    ?: throw WebCryptoException("OperationError", "AES-CTR requires algorithm.length (1..128).")
                if (lengthBits !in 1..128) {
                    throw WebCryptoException("OperationError", "AES-CTR length must be between 1 and 128.")
                }
                val out = if (lengthBits == 128) {
                    val cipher = KNode.crypto.createCipheriv("aes-$bits-ctr", keyBuf, KNodeBuffer.from(counter))
                    cipher.update(KNodeBuffer.from(plaintext)).toByteArray() + cipher.final().toByteArray()
                } else {
                    runAesCtrWithBitWidth(bits, keyBuf, counter, lengthBits, plaintext)
                }
                createArrayBufferFromBytes(out)
            }
            "AES-KW" -> {
                if (plaintext.isEmpty() || plaintext.size % 8 != 0 || plaintext.size < 16) {
                    throw WebCryptoException("OperationError", "AES-KW input length must be a multiple of 8 bytes (>= 16 bytes).")
                }
                createArrayBufferFromBytes(aesKeyWrapRfc3394(bits, keyBuf, plaintext))
            }
            else -> throw WebCryptoException("NotSupportedError", "Unsupported encrypt algorithm '$canonical'.")
        }
    }

    private fun executeDecrypt(spec: AlgorithmSpec, entry: CryptoKeyEntry, ciphertext: ByteArray): BaseObject {
        val canonical = canonicalAlgorithmName(spec.name)
        if (canonical != entry.algorithmName) {
            throw WebCryptoException("InvalidAccessError", "Algorithm '$canonical' does not match key algorithm '${entry.algorithmName}'.")
        }
        val sym = entry.material as? KeyMaterial.Symmetric
            ?: throw WebCryptoException("NotSupportedError", "Decryption with '$canonical' requires a symmetric CryptoKey.")
        val bits = sym.bytes.size * 8
        val keyBuf = KNodeBuffer.from(sym.bytes)

        return when (canonical) {
            "AES-GCM" -> {
                val iv = extractRequiredBufferParam(spec.rawObj, "iv", canonical)
                if (iv.isEmpty()) throw WebCryptoException("OperationError", "AES-GCM iv must not be empty.")
                val tagLengthBits = spec.rawObj?.get("tagLength", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 128
                if (tagLengthBits !in setOf(32, 64, 96, 104, 112, 120, 128)) {
                    throw WebCryptoException("OperationError", "Invalid AES-GCM tagLength: $tagLengthBits.")
                }
                val tagBytes = tagLengthBits / 8
                if (ciphertext.size < tagBytes) {
                    throw WebCryptoException("OperationError", "AES-GCM ciphertext shorter than auth tag.")
                }
                val aad = spec.rawObj?.get("additionalData", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }
                    ?.let { extractBufferSource(it) }
                val body = ciphertext.copyOfRange(0, ciphertext.size - tagBytes)
                val tag = ciphertext.copyOfRange(ciphertext.size - tagBytes, ciphertext.size)
                val decipher = KNode.crypto.createDecipheriv("aes-$bits-gcm", keyBuf, KNodeBuffer.from(iv), authTagLength = tagBytes)
                if (aad != null && aad.isNotEmpty()) decipher.setAAD(KNodeBuffer.from(aad))
                decipher.setAuthTag(KNodeBuffer.from(tag))
                try {
                    val p1 = decipher.update(KNodeBuffer.from(body)).toByteArray()
                    val p2 = decipher.final().toByteArray()
                    createArrayBufferFromBytes(p1 + p2)
                } catch (err: Throwable) {
                    throw WebCryptoException("OperationError", "AES-GCM decryption/authentication failed.", err)
                }
            }
            "AES-CBC" -> {
                val iv = extractRequiredBufferParam(spec.rawObj, "iv", canonical)
                if (iv.size != 16) throw WebCryptoException("OperationError", "AES-CBC iv must be 16 bytes.")
                try {
                    val decipher = KNode.crypto.createDecipheriv("aes-$bits-cbc", keyBuf, KNodeBuffer.from(iv))
                    val p1 = decipher.update(KNodeBuffer.from(ciphertext)).toByteArray()
                    val p2 = decipher.final().toByteArray()
                    createArrayBufferFromBytes(p1 + p2)
                } catch (err: Throwable) {
                    throw WebCryptoException("OperationError", "AES-CBC decryption failed.", err)
                }
            }
            "AES-CTR" -> {
                val counter = extractRequiredBufferParam(spec.rawObj, "counter", canonical)
                if (counter.size != 16) throw WebCryptoException("OperationError", "AES-CTR counter must be 16 bytes.")
                val lengthBits = spec.rawObj?.get("length", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toInt()
                    ?: throw WebCryptoException("OperationError", "AES-CTR requires algorithm.length (1..128).")
                if (lengthBits !in 1..128) {
                    throw WebCryptoException("OperationError", "AES-CTR length must be between 1 and 128.")
                }
                val out = if (lengthBits == 128) {
                    val decipher = KNode.crypto.createDecipheriv("aes-$bits-ctr", keyBuf, KNodeBuffer.from(counter))
                    decipher.update(KNodeBuffer.from(ciphertext)).toByteArray() + decipher.final().toByteArray()
                } else {
                    runAesCtrWithBitWidth(bits, keyBuf, counter, lengthBits, ciphertext)
                }
                createArrayBufferFromBytes(out)
            }
            "AES-KW" -> {
                if (ciphertext.size < 24 || ciphertext.size % 8 != 0) {
                    throw WebCryptoException("OperationError", "AES-KW wrapped key length invalid.")
                }
                createArrayBufferFromBytes(aesKeyUnwrapRfc3394(bits, keyBuf, ciphertext))
            }
            else -> throw WebCryptoException("NotSupportedError", "Unsupported decrypt algorithm '$canonical'.")
        }
    }

    private fun executeSign(spec: AlgorithmSpec, entry: CryptoKeyEntry, data: ByteArray): BaseObject {
        val canonical = canonicalAlgorithmName(spec.name)
        if (canonical != entry.algorithmName) {
            throw WebCryptoException("InvalidAccessError", "Algorithm '$canonical' does not match key algorithm '${entry.algorithmName}'.")
        }
        return when (canonical) {
            "HMAC" -> {
                val sym = entry.material as KeyMaterial.Symmetric
                val hashName = resolveKeyHashName(entry)
                val sig = KNode.crypto.createHmac(hashName, KNodeBuffer.from(sym.bytes))
                    .update(KNodeBuffer.from(data))
                    .digest()
                    .toByteArray()
                createArrayBufferFromBytes(sig)
            }
            "RSASSA-PKCS1-v1_5" -> {
                val asym = entry.material as KeyMaterial.Asymmetric
                val privPem = asym.privatePem
                    ?: throw WebCryptoException("InvalidAccessError", "RSASSA-PKCS1-v1_5 sign requires a private key.")
                val hashName = asym.hashName ?: "sha256"
                val sig = KNode.crypto.sign(hashName, KNodeBuffer.from(data), privPem).toByteArray()
                createArrayBufferFromBytes(sig)
            }
            "ECDSA" -> {
                val asym = entry.material as KeyMaterial.Asymmetric
                val privPem = asym.privatePem
                    ?: throw WebCryptoException("InvalidAccessError", "ECDSA sign requires a private key.")
                val hashName = normalizeWebDigest(resolveRequiredHashName(spec.rawObj))
                val derSig = KNode.crypto.sign(hashName, KNodeBuffer.from(data), privPem).toByteArray()
                val coordSize = ecCoordSize(asym.namedCurve ?: "P-256")
                val p1363 = ecdsaDerToP1363(derSig, coordSize)
                createArrayBufferFromBytes(p1363)
            }
            "Ed25519" -> {
                val asym = entry.material as KeyMaterial.Asymmetric
                val privPem = asym.privatePem
                    ?: throw WebCryptoException("InvalidAccessError", "Ed25519 sign requires a private key.")
                val sig = KNode.crypto.sign(null, KNodeBuffer.from(data), privPem).toByteArray()
                createArrayBufferFromBytes(sig)
            }
            else -> throw WebCryptoException("NotSupportedError", "Unsupported sign algorithm '$canonical'.")
        }
    }

    private fun executeVerify(
        spec: AlgorithmSpec,
        entry: CryptoKeyEntry,
        signature: ByteArray,
        data: ByteArray
    ): Boolean {
        val canonical = canonicalAlgorithmName(spec.name)
        if (canonical != entry.algorithmName) {
            throw WebCryptoException("InvalidAccessError", "Algorithm '$canonical' does not match key algorithm '${entry.algorithmName}'.")
        }
        return when (canonical) {
            "HMAC" -> {
                val sym = entry.material as KeyMaterial.Symmetric
                val hashName = resolveKeyHashName(entry)
                val expected = KNode.crypto.createHmac(hashName, KNodeBuffer.from(sym.bytes))
                    .update(KNodeBuffer.from(data))
                    .digest()
                val sigBuf = KNodeBuffer.from(signature)
                expected.length == sigBuf.length && KNode.crypto.timingSafeEqual(expected, sigBuf)
            }
            "RSASSA-PKCS1-v1_5" -> {
                val asym = entry.material as KeyMaterial.Asymmetric
                val pubPem = asym.publicPem
                    ?: throw WebCryptoException("InvalidAccessError", "RSASSA-PKCS1-v1_5 verify requires a public key.")
                val hashName = asym.hashName ?: "sha256"
                KNode.crypto.verify(hashName, KNodeBuffer.from(data), pubPem, KNodeBuffer.from(signature))
            }
            "ECDSA" -> {
                val asym = entry.material as KeyMaterial.Asymmetric
                val pubPem = asym.publicPem
                    ?: throw WebCryptoException("InvalidAccessError", "ECDSA verify requires a public key.")
                val coordSize = ecCoordSize(asym.namedCurve ?: "P-256")
                if (signature.size != coordSize * 2) return false
                val derSig = ecdsaP1363ToDer(signature)
                val hashName = normalizeWebDigest(resolveRequiredHashName(spec.rawObj))
                KNode.crypto.verify(hashName, KNodeBuffer.from(data), pubPem, KNodeBuffer.from(derSig))
            }
            "Ed25519" -> {
                val asym = entry.material as KeyMaterial.Asymmetric
                val pubPem = asym.publicPem
                    ?: throw WebCryptoException("InvalidAccessError", "Ed25519 verify requires a public key.")
                KNode.crypto.verify(null, KNodeBuffer.from(data), pubPem, KNodeBuffer.from(signature))
            }
            else -> throw WebCryptoException("NotSupportedError", "Unsupported verify algorithm '$canonical'.")
        }
    }

    private fun executeDeriveBits(
        spec: AlgorithmSpec,
        baseEntry: CryptoKeyEntry,
        lengthBits: Int
    ): ByteArray {
        if (lengthBits < 0 || lengthBits % 8 != 0) {
            throw WebCryptoException("OperationError", "deriveBits length must be a non-negative multiple of 8.")
        }
        val canonical = canonicalAlgorithmName(spec.name)
        if (canonical != baseEntry.algorithmName) {
            throw WebCryptoException("InvalidAccessError", "Algorithm '$canonical' does not match baseKey algorithm '${baseEntry.algorithmName}'.")
        }
        val sym = baseEntry.material as? KeyMaterial.Symmetric
            ?: throw WebCryptoException("NotSupportedError", "$canonical deriveBits requires symmetric baseKey.")
        val byteLen = lengthBits / 8
        return when (canonical) {
            "PBKDF2" -> {
                val salt = extractRequiredBufferParam(spec.rawObj, "salt", "PBKDF2")
                val iterations = spec.rawObj?.get("iterations", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toInt()
                    ?: throw WebCryptoException("OperationError", "PBKDF2 requires iterations.")
                if (iterations < 1) throw WebCryptoException("OperationError", "PBKDF2 iterations must be >= 1.")
                val hashName = normalizeWebDigest(resolveRequiredHashName(spec.rawObj))
                KNode.crypto.pbkdf2Sync(
                    KNodeBuffer.from(sym.bytes),
                    KNodeBuffer.from(salt),
                    iterations,
                    byteLen,
                    hashName
                ).toByteArray()
            }
            "HKDF" -> {
                val salt = extractRequiredBufferParam(spec.rawObj, "salt", "HKDF")
                val info = extractRequiredBufferParam(spec.rawObj, "info", "HKDF")
                val hashName = normalizeWebDigest(resolveRequiredHashName(spec.rawObj))
                KNode.crypto.hkdfSync(
                    hashName,
                    KNodeBuffer.from(sym.bytes),
                    KNodeBuffer.from(salt),
                    KNodeBuffer.from(info),
                    byteLen
                ).toByteArray()
            }
            else -> throw WebCryptoException("NotSupportedError", "Unsupported deriveBits algorithm '$canonical'.")
        }
    }

    private fun executeDeriveKey(
        spec: AlgorithmSpec,
        baseEntry: CryptoKeyEntry,
        derivedSpec: AlgorithmSpec,
        extractable: Boolean,
        usages: List<String>
    ): GenericObject {
        val derivedCanonical = canonicalAlgorithmName(derivedSpec.name)
        val lengthBits = when (derivedCanonical) {
            "AES-GCM", "AES-CBC", "AES-CTR", "AES-KW" -> {
                val l = derivedSpec.rawObj?.get("length", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toInt()
                    ?: throw WebCryptoException("OperationError", "$derivedCanonical derivedKeyType requires length.")
                if (l !in setOf(128, 192, 256)) {
                    throw WebCryptoException("OperationError", "Unsupported AES derived key length: $l.")
                }
                l
            }
            "HMAC" -> {
                val h = resolveRequiredHashName(derivedSpec.rawObj)
                derivedSpec.rawObj?.get("length", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toInt()
                    ?: hmacBlockSizeBits(h)
            }
            else -> throw WebCryptoException("NotSupportedError", "Unsupported derivedKeyType '$derivedCanonical'.")
        }
        val derivedBytes = executeDeriveBits(spec, baseEntry, lengthBits)
        return executeImportKey("raw", Result.success(derivedBytes), null, derivedSpec, extractable, usages)
    }

    private fun generateKeyPairBlocking(type: String, options: KNodeKeyPairOptions): KNodeCryptoKeyPair {
        val loop = KNodeEventLoop()
        var pair: KNodeCryptoKeyPair? = null
        var err: Throwable? = null
        loop.withCurrent {
            KNode.crypto.generateKeyPair(type, options)
                .then {
                    pair = it
                    loop.stop(0)
                }
                .catchError {
                    err = it
                    loop.stop(0)
                }
        }
        loop.run()
        err?.let { throw it }
        return pair ?: throw WebCryptoException("OperationError", "Key pair generation did not complete.")
    }

    private fun runAesCtrWithBitWidth(
        keyBits: Int,
        keyBuf: KNodeBuffer,
        initialCounter: ByteArray,
        counterWidthBits: Int,
        input: ByteArray
    ): ByteArray {
        val out = ByteArray(input.size)
        val counterBlock = initialCounter.copyOf(16)
        var offset = 0
        while (offset < input.size) {
            val ecb = KNode.crypto.createCipheriv("aes-$keyBits-ecb", keyBuf, KNodeBuffer.EMPTY).setAutoPadding(false)
            val keystream = (ecb.update(KNodeBuffer.from(counterBlock)).toByteArray() + ecb.final().toByteArray())
            val blockLen = minOf(16, input.size - offset)
            for (i in 0 until blockLen) {
                out[offset + i] = (input[offset + i].toInt() xor keystream[i].toInt()).toByte()
            }
            offset += blockLen
            incrementRightmostBitsBE(counterBlock, counterWidthBits)
        }
        return out
    }

    private fun incrementRightmostBitsBE(counter: ByteArray, widthBits: Int) {
        val fullBytes = widthBits / 8
        val remBits = widthBits % 8
        var carry = 1
        val startByte = 16 - fullBytes
        for (i in 15 downTo startByte) {
            if (carry == 0) break
            val sum = (counter[i].toInt() and 0xFF) + carry
            counter[i] = (sum and 0xFF).toByte()
            carry = sum ushr 8
        }
        if (carry != 0 && remBits > 0 && startByte > 0) {
            val idx = startByte - 1
            val mask = (1 shl remBits) - 1
            val preserved = counter[idx].toInt() and mask.inv()
            val incremented = ((counter[idx].toInt() and mask) + carry) and mask
            counter[idx] = (preserved or incremented).toByte()
        }
    }

    private fun aesKeyWrapRfc3394(keyBits: Int, kek: KNodeBuffer, plaintext: ByteArray): ByteArray {
        val n = plaintext.size / 8
        val r = Array(n) { i -> plaintext.copyOfRange(i * 8, (i + 1) * 8) }
        var a = ByteArray(8) { 0xA6.toByte() }
        val block = ByteArray(16)
        for (j in 0 until 6) {
            for (i in 0 until n) {
                a.copyInto(block, 0)
                r[i].copyInto(block, 8)
                val ecb = KNode.crypto.createCipheriv("aes-$keyBits-ecb", kek, KNodeBuffer.EMPTY).setAutoPadding(false)
                val b = ecb.update(KNodeBuffer.from(block)).toByteArray() + ecb.final().toByteArray()
                val t = (n * j + (i + 1)).toLong()
                a = b.copyOfRange(0, 8)
                for (k in 0 until 8) {
                    val tByte = ((t ushr ((7 - k) * 8)) and 0xFFL).toInt()
                    a[k] = ((a[k].toInt() and 0xFF) xor tByte).toByte()
                }
                r[i] = b.copyOfRange(8, 16)
            }
        }
        val out = ByteArray((n + 1) * 8)
        a.copyInto(out, 0)
        for (i in 0 until n) r[i].copyInto(out, (i + 1) * 8)
        return out
    }

    private fun aesKeyUnwrapRfc3394(keyBits: Int, kek: KNodeBuffer, wrapped: ByteArray): ByteArray {
        val n = (wrapped.size / 8) - 1
        var a = wrapped.copyOfRange(0, 8)
        val r = Array(n) { i -> wrapped.copyOfRange((i + 1) * 8, (i + 2) * 8) }
        val block = ByteArray(16)
        for (j in 5 downTo 0) {
            for (i in n - 1 downTo 0) {
                val t = (n * j + (i + 1)).toLong()
                val aXor = a.copyOf()
                for (k in 0 until 8) {
                    val tByte = ((t ushr ((7 - k) * 8)) and 0xFFL).toInt()
                    aXor[k] = ((aXor[k].toInt() and 0xFF) xor tByte).toByte()
                }
                aXor.copyInto(block, 0)
                r[i].copyInto(block, 8)
                val ecb = KNode.crypto.createDecipheriv("aes-$keyBits-ecb", kek, KNodeBuffer.EMPTY).setAutoPadding(false)
                val b = ecb.update(KNodeBuffer.from(block)).toByteArray() + ecb.final().toByteArray()
                a = b.copyOfRange(0, 8)
                r[i] = b.copyOfRange(8, 16)
            }
        }
        for (b in a) {
            if ((b.toInt() and 0xFF) != 0xA6) {
                throw WebCryptoException("OperationError", "AES-KW integrity check failed.")
            }
        }
        val out = ByteArray(n * 8)
        for (i in 0 until n) r[i].copyInto(out, i * 8)
        return out
    }

    private fun createCryptoKeyWrapper(entry: CryptoKeyEntry): GenericObject {
        val keyObj = GenericObject(cryptoKeyCtor, jsGlobal)
        keyObj.defineProperty("type", fn("get_type") { _, _ -> jsGlobal.wrap(entry.type) }, jsGlobal.NOOP)
        keyObj.defineProperty("extractable", fn("get_extractable") { _, _ -> jsGlobal.wrap(entry.extractable) }, jsGlobal.NOOP)
        keyObj.defineProperty("algorithm", fn("get_algorithm") { _, _ -> entry.algorithmObj }, jsGlobal.NOOP)
        keyObj.defineProperty("usages", fn("get_usages") { _, _ ->
            GenericArray(jsGlobal, jsGlobal.Array, entry.usages.map { jsGlobal.wrap(it) as BaseObject? }.toTypedArray())
        }, jsGlobal.NOOP)
        cryptoKeyMap.add(keyObj to entry)
        return keyObj
    }

    private fun requireCryptoKey(obj: BaseObject?): CryptoKeyEntry {
        if (obj == null || obj === Undefined || obj === Null) {
            throw WebCryptoException("TypeError", "CryptoKey argument is required.")
        }
        for (i in cryptoKeyMap.lastIndex downTo 0) {
            if (cryptoKeyMap[i].first === obj) return cryptoKeyMap[i].second
        }
        throw WebCryptoException("TypeError", "Argument is not a valid CryptoKey.")
    }

    private fun requireKeyUsage(entry: CryptoKeyEntry, usage: String) {
        if (usage !in entry.usages) {
            throw WebCryptoException("InvalidAccessError", "CryptoKey does not support '$usage' usage.")
        }
    }

    private fun validateUsagesNonEmpty(usages: List<String>) {
        if (usages.isEmpty()) {
            throw WebCryptoException("SyntaxError", "Key usages cannot be empty.")
        }
    }

    private fun validateAllowedUsages(usages: List<String>, allowed: Set<String>, algName: String) {
        for (u in usages) {
            if (u !in allowed) {
                throw WebCryptoException("SyntaxError", "Usage '$u' is not valid for $algName.")
            }
        }
    }

    private fun parseUsages(arg: BaseObject?): List<String> {
        if (arg == null || arg === Undefined || arg === Null) return emptyList()
        if (arg is AbstractArray<*>) {
            val out = ArrayList<String>(arg.length())
            for (i in 0 until arg.length()) {
                val item = arg.get(i, Scopable.OR_NULL)
                if (item != null && item !== Undefined && item !== Null) {
                    out.add(item.toString())
                }
            }
            return out.distinct()
        }
        val len = arg.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 0
        val out = ArrayList<String>(len)
        for (i in 0 until len) {
            val item = arg.get(i, Scopable.OR_NULL)
            if (item != null && item !== Undefined && item !== Null) {
                out.add(item.toString())
            }
        }
        return out.distinct()
    }

    private fun parseAlgorithmSpec(arg: BaseObject?): AlgorithmSpec {
        if (arg == null || arg === Undefined || arg === Null) {
            throw WebCryptoException("TypeError", "Algorithm parameter is required.")
        }
        if (arg is JSString.Instance) {
            return AlgorithmSpec(arg.string.trim(), null)
        }
        val obj = arg as? GenericObject
            ?: return AlgorithmSpec(arg.toString().trim(), null)
        val nameVal = obj.get("name", Scopable.OR_NULL)
            ?.takeIf { it !== Undefined && it !== Null }?.toString()?.trim()
            ?: throw WebCryptoException("TypeError", "Algorithm object missing 'name' property.")
        return AlgorithmSpec(nameVal, obj)
    }

    private fun canonicalAlgorithmName(raw: String): String = when (raw.trim().lowercase()) {
        "sha-1", "sha1" -> "SHA-1"
        "sha-256", "sha256" -> "SHA-256"
        "sha-384", "sha384" -> "SHA-384"
        "sha-512", "sha512" -> "SHA-512"
        "aes-gcm" -> "AES-GCM"
        "aes-cbc" -> "AES-CBC"
        "aes-ctr" -> "AES-CTR"
        "aes-kw" -> "AES-KW"
        "hmac" -> "HMAC"
        "rsassa-pkcs1-v1_5" -> "RSASSA-PKCS1-v1_5"
        "rsa-pss" -> "RSA-PSS"
        "rsa-oaep" -> "RSA-OAEP"
        "ecdsa" -> "ECDSA"
        "ecdh" -> "ECDH"
        "ed25519" -> "Ed25519"
        "pbkdf2" -> "PBKDF2"
        "hkdf" -> "HKDF"
        else -> throw WebCryptoException("NotSupportedError", "Unrecognized algorithm '$raw'.")
    }

    private fun normalizeWebDigest(raw: String): String = when (raw.trim().lowercase()) {
        "sha-1", "sha1" -> "sha1"
        "sha-256", "sha256" -> "sha256"
        "sha-384", "sha384" -> "sha384"
        "sha-512", "sha512" -> "sha512"
        else -> throw WebCryptoException("NotSupportedError", "Unsupported digest algorithm '$raw'.")
    }

    private fun canonicalWebDigestName(raw: String): String = when (normalizeWebDigest(raw)) {
        "sha1" -> "SHA-1"
        "sha256" -> "SHA-256"
        "sha384" -> "SHA-384"
        "sha512" -> "SHA-512"
        else -> "SHA-256"
    }

    private fun resolveRequiredHashName(algObj: GenericObject?): String {
        val hashArg = algObj?.get("hash", Scopable.OR_NULL)
            ?.takeIf { it !== Undefined && it !== Null }
            ?: throw WebCryptoException("NotSupportedError", "Algorithm requires 'hash' parameter.")
        val hashSpec = parseAlgorithmSpec(hashArg)
        return canonicalWebDigestName(hashSpec.name)
    }

    private fun resolveKeyHashName(entry: CryptoKeyEntry): String {
        val hashObj = entry.algorithmObj.get("hash", Scopable.OR_NULL)
        val name = hashObj?.get("name", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
            ?: "SHA-256"
        return normalizeWebDigest(name)
    }

    private fun hmacBlockSizeBits(webHashName: String): Int = when (normalizeWebDigest(webHashName)) {
        "sha1", "sha256" -> 512
        "sha384", "sha512" -> 1024
        else -> 512
    }

    private fun buildHmacAlgorithmObj(lengthBits: Int, hashWebName: String): GenericObject =
        GenericObject(jsGlobal).apply {
            setHidden("name", jsGlobal.wrap("HMAC"))
            setHidden("length", jsGlobal.wrap(lengthBits.toDouble()))
            setHidden("hash", GenericObject(jsGlobal).apply {
                setHidden("name", jsGlobal.wrap(hashWebName))
            })
        }

    private fun buildRsaAlgorithmObj(
        canonical: String,
        modulusLength: Int,
        pubExpBytes: ByteArray,
        hashWebName: String
    ): GenericObject = GenericObject(jsGlobal).apply {
        setHidden("name", jsGlobal.wrap(canonical))
        setHidden("modulusLength", jsGlobal.wrap(modulusLength.toDouble()))
        val u8Ctor = jsGlobal.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array
        setHidden("publicExponent", Uint8Array.Instance(jsGlobal, u8Ctor, pubExpBytes.copyOf()))
        setHidden("hash", GenericObject(jsGlobal).apply {
            setHidden("name", jsGlobal.wrap(hashWebName))
        })
    }

    private fun jwkAlgorithmId(entry: CryptoKeyEntry): String? = when (entry.algorithmName) {
        "AES-GCM" -> {
            val bits = (entry.material as? KeyMaterial.Symmetric)?.bytes?.size?.times(8) ?: 256
            "A${bits}GCM"
        }
        "AES-CBC" -> {
            val bits = (entry.material as? KeyMaterial.Symmetric)?.bytes?.size?.times(8) ?: 256
            "A${bits}CBC"
        }
        "AES-CTR" -> {
            val bits = (entry.material as? KeyMaterial.Symmetric)?.bytes?.size?.times(8) ?: 256
            "A${bits}CTR"
        }
        "AES-KW" -> {
            val bits = (entry.material as? KeyMaterial.Symmetric)?.bytes?.size?.times(8) ?: 256
            "A${bits}KW"
        }
        "HMAC" -> when (resolveKeyHashName(entry)) {
            "sha1" -> "HS1"
            "sha256" -> "HS256"
            "sha384" -> "HS384"
            "sha512" -> "HS512"
            else -> null
        }
        "RSASSA-PKCS1-v1_5" -> when ((entry.material as? KeyMaterial.Asymmetric)?.hashName?.lowercase()) {
            "sha-1", "sha1" -> "RS1"
            "sha-256", "sha256" -> "RS256"
            "sha-384", "sha384" -> "RS384"
            "sha-512", "sha512" -> "RS512"
            else -> "RS256"
        }
        else -> null
    }

    private fun normalizeWebCurveName(raw: String): String = when (raw.trim().lowercase()) {
        "p-256", "p256", "prime256v1", "secp256r1" -> "P-256"
        "p-384", "p384", "secp384r1" -> "P-384"
        "p-521", "p521", "secp521r1" -> "P-521"
        else -> throw WebCryptoException("NotSupportedError", "Unsupported namedCurve '$raw'.")
    }

    private fun webCurveToKNodeCurve(webCurve: String): String = when (webCurve) {
        "P-256" -> "prime256v1"
        "P-384" -> "secp384r1"
        "P-521" -> "secp521r1"
        else -> "prime256v1"
    }

    private fun ecCoordSize(webCurve: String): Int = when (webCurve) {
        "P-256" -> 32
        "P-384" -> 48
        "P-521" -> 66
        else -> 32
    }

    private fun extractRequiredBufferParam(algObj: GenericObject?, prop: String, algName: String): ByteArray {
        val raw = algObj?.get(prop, Scopable.OR_NULL)
            ?.takeIf { it !== Undefined && it !== Null }
            ?: throw WebCryptoException("TypeError", "$algName requires '$prop' BufferSource.")
        return extractBufferSource(raw)
    }

    private fun trySnapshotBufferSource(arg: BaseObject?): Result<ByteArray> =
        try {
            Result.success(extractBufferSource(arg))
        } catch (t: Throwable) {
            Result.failure(t)
        }

    private fun extractBufferSource(arg: BaseObject?): ByteArray {
        if (arg == null || arg === Undefined || arg === Null) {
            throw WebCryptoException("TypeError", "BufferSource argument is required.")
        }
        if (arg is ArrayBuffer.Instance) {
            if (arg.isDetached) throw WebCryptoException("TypeError", "ArrayBuffer is detached.")
            return arg.bytes.copyOf()
        }
        val polyAb = arg.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance
        if (polyAb != null) {
            val storage = polyAb.arrayStorage
            if (storage != null) return storage.copyOf()
        }
        when (arg) {
            is Uint8Array.Instance -> {
                val len = arg.length()
                val backing = arg.bufferBacking
                if (backing != null) {
                    if (backing.isDetached) throw WebCryptoException("TypeError", "Backing ArrayBuffer is detached.")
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
        throw WebCryptoException("TypeError", "Expected ArrayBuffer or ArrayBufferView.")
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

    private fun asyncPromise(work: () -> BaseObject): JSPromise.Instance {
        val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
        scheduler.queueMicrotask {
            try {
                promise.resolve(work())
            } catch (t: Throwable) {
                promise.reject(toJsError(t))
            }
        }
        return promise
    }

    private fun toJsError(t: Throwable): BaseObject {
        return when (t) {
            is WebCryptoException -> {
                if (t.domName == "TypeError") {
                    JSError.Instance(
                        jsGlobal.String!!, jsGlobal.Error, jsGlobal.Symbol.iteratorSymbol, jsGlobal.Number!!,
                        "TypeError", t.message ?: "TypeError", t.message ?: "TypeError"
                    )
                } else {
                    createDomException(t.message ?: t.domName, t.domName)
                }
            }
            is JSError.Thrown -> t.what
            is KNodeException -> createDomException(t.message ?: "Crypto operation failed", "OperationError")
            else -> createDomException(t.message ?: (t::class.simpleName ?: "OperationError"), "OperationError")
        }
    }

    private fun createDomException(message: String, name: String): BaseObject {
        val ctor = jsGlobal.get("DOMException", Scopable.OR_NULL) as? BaseFunction
        return ctor?.construct(jsGlobal.wrap(message), jsGlobal.wrap(name))
            ?: JSError.Instance(
                jsGlobal.String!!, jsGlobal.Error, jsGlobal.Symbol.iteratorSymbol, jsGlobal.Number!!,
                name, message, "$name: $message"
            )
    }

    private fun throwDomError(name: String, message: String): Nothing {
        throw JSError.Thrown(createDomException(message, name))
    }

    private fun illegalConstructor(name: String): AbstractFunction = object : AbstractFunction(jsGlobal) {
        override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
            throw JSError.JavaException("TypeError", "Illegal constructor")
        override fun construct(vararg params: BaseObject): BaseObject =
            throw JSError.JavaException("TypeError", "Illegal constructor")
        override fun name(): String = name
    }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }

    // --- ASN.1 DER / PEM / Base64URL helpers for JWK <-> SPKI/PKCS8 & ECDSA P1363 <-> DER ---

    private data class DerEl(val tag: Int, val start: Int, val len: Int, val next: Int)
    private data class RsaPrivFields(
        val n: ByteArray,
        val e: ByteArray,
        val d: ByteArray,
        val p: ByteArray,
        val q: ByteArray,
        val dp: ByteArray,
        val dq: ByteArray,
        val qi: ByteArray
    )

    private fun formatPem(label: String, der: ByteArray): String {
        val b64 = KNodeBuffer.from(der).toString(KNodeBufferEncoding.BASE64)
        return buildString {
            append("-----BEGIN ").append(label).append("-----\n")
            var i = 0
            while (i < b64.length) {
                val end = minOf(i + 64, b64.length)
                append(b64, i, end).append('\n')
                i = end
            }
            append("-----END ").append(label).append("-----")
        }
    }

    private fun parsePemDer(pem: String): ByteArray {
        val b64 = pem.replace("\r\n", "\n").lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("-----") }
            .joinToString("")
        return KNodeBuffer.from(b64, KNodeBufferEncoding.BASE64).toByteArray()
    }

    private fun readDerEl(data: ByteArray, offset: Int): DerEl {
        if (offset + 2 > data.size) throw WebCryptoException("DataError", "Truncated DER structure.")
        val tag = data[offset].toInt() and 0xFF
        val lb = data[offset + 1].toInt() and 0xFF
        val start: Int
        val len: Int
        if (lb < 0x80) {
            len = lb
            start = offset + 2
        } else {
            val count = lb and 0x7F
            var acc = 0
            for (i in 0 until count) {
                acc = (acc shl 8) or (data[offset + 2 + i].toInt() and 0xFF)
            }
            len = acc
            start = offset + 2 + count
        }
        return DerEl(tag, start, len, start + len)
    }

    private fun derTlv(tag: Int, content: ByteArray): ByteArray {
        val len = content.size
        val lb = when {
            len < 0x80 -> byteArrayOf(len.toByte())
            len <= 0xFF -> byteArrayOf(0x81.toByte(), len.toByte())
            len <= 0xFFFF -> byteArrayOf(0x82.toByte(), (len ushr 8).toByte(), len.toByte())
            else -> byteArrayOf(0x83.toByte(), (len ushr 16).toByte(), (len ushr 8).toByte(), len.toByte())
        }
        return byteArrayOf(tag.toByte()) + lb + content
    }

    private fun derIntUnsigned(bytes: ByteArray): ByteArray {
        val trimmed = stripLeadingZero(bytes)
        val prefixed = if (trimmed.isEmpty()) byteArrayOf(0)
        else if ((trimmed[0].toInt() and 0x80) != 0) byteArrayOf(0) + trimmed
        else trimmed
        return derTlv(0x02, prefixed)
    }

    private fun stripLeadingZero(bytes: ByteArray): ByteArray {
        var idx = 0
        while (idx < bytes.size - 1 && bytes[idx].toInt() == 0) idx++
        return if (idx == 0) bytes else bytes.copyOfRange(idx, bytes.size)
    }

    private fun padLeft(bytes: ByteArray, size: Int): ByteArray {
        val clean = stripLeadingZero(bytes)
        if (clean.size == size) return clean
        if (clean.size > size) return clean.copyOfRange(clean.size - size, clean.size)
        return ByteArray(size).also { clean.copyInto(it, size - clean.size) }
    }

    private fun ecdsaDerToP1363(der: ByteArray, coordSize: Int): ByteArray {
        val seq = readDerEl(der, 0)
        val rEl = readDerEl(der, seq.start)
        val sEl = readDerEl(der, rEl.next)
        val r = padLeft(der.copyOfRange(rEl.start, rEl.next), coordSize)
        val s = padLeft(der.copyOfRange(sEl.start, sEl.next), coordSize)
        return r + s
    }

    private fun ecdsaP1363ToDer(sig: ByteArray): ByteArray {
        val half = sig.size / 2
        val r = derIntUnsigned(sig.copyOfRange(0, half))
        val s = derIntUnsigned(sig.copyOfRange(half, sig.size))
        return derTlv(0x30, r + s)
    }

    private fun curveOid(webCurve: String): ByteArray = when (webCurve) {
        "P-256" -> byteArrayOf(0x2A, 0x86.toByte(), 0x48, 0xCE.toByte(), 0x3D, 0x03, 0x01, 0x07)
        "P-384" -> byteArrayOf(0x2B, 0x81.toByte(), 0x04, 0x00, 0x22)
        "P-521" -> byteArrayOf(0x2B, 0x81.toByte(), 0x04, 0x00, 0x23)
        else -> throw WebCryptoException("NotSupportedError", "Unsupported curve $webCurve")
    }

    private fun buildEcSpkiDer(webCurve: String, x: ByteArray, y: ByteArray): ByteArray {
        val cLen = ecCoordSize(webCurve)
        val alg = derTlv(0x30, derTlv(0x06, EC_PUB_OID) + derTlv(0x06, curveOid(webCurve)))
        val point = byteArrayOf(0x04) + padLeft(x, cLen) + padLeft(y, cLen)
        return derTlv(0x30, alg + derTlv(0x03, byteArrayOf(0x00) + point))
    }

    private fun buildEcPkcs8Der(webCurve: String, x: ByteArray, y: ByteArray, d: ByteArray): ByteArray {
        val cLen = ecCoordSize(webCurve)
        val point = byteArrayOf(0x04) + padLeft(x, cLen) + padLeft(y, cLen)
        val ecPriv = derTlv(
            0x30,
            derTlv(0x02, byteArrayOf(1)) +
                derTlv(0x04, padLeft(d, cLen)) +
                derTlv(0xA1, derTlv(0x03, byteArrayOf(0x00) + point))
        )
        val alg = derTlv(0x30, derTlv(0x06, EC_PUB_OID) + derTlv(0x06, curveOid(webCurve)))
        return derTlv(0x30, derTlv(0x02, byteArrayOf(0)) + alg + derTlv(0x04, ecPriv))
    }

    private fun extractEcPointFromSpkiDer(der: ByteArray, coordSize: Int): Triple<ByteArray, ByteArray, ByteArray> {
        val outer = readDerEl(der, 0)
        val alg = readDerEl(der, outer.start)
        val bitStr = readDerEl(der, alg.next)
        val pt = der.copyOfRange(bitStr.start + 1, bitStr.next)
        if (pt.size != 1 + coordSize * 2 || pt[0].toInt() != 0x04) {
            throw WebCryptoException("DataError", "Invalid EC SPKI point encoding.")
        }
        return Triple(ByteArray(0), pt.copyOfRange(1, 1 + coordSize), pt.copyOfRange(1 + coordSize, 1 + coordSize * 2))
    }

    private fun extractEcFromPkcs8Der(der: ByteArray, coordSize: Int): Triple<ByteArray, ByteArray, ByteArray> {
        val outer = readDerEl(der, 0)
        val ver = readDerEl(der, outer.start)
        val alg = readDerEl(der, ver.next)
        val privOctet = readDerEl(der, alg.next)
        val inner = der.copyOfRange(privOctet.start, privOctet.next)
        val seq = readDerEl(inner, 0)
        val innerVer = readDerEl(inner, seq.start)
        val dEl = readDerEl(inner, innerVer.next)
        val d = padLeft(inner.copyOfRange(dEl.start, dEl.next), coordSize)
        var x = ByteArray(coordSize)
        var y = ByteArray(coordSize)
        var off = dEl.next
        while (off < seq.next) {
            val f = readDerEl(inner, off)
            if (f.tag == 0xA1) {
                val bs = readDerEl(inner, f.start)
                val pt = inner.copyOfRange(bs.start + 1, bs.next)
                if (pt.size == 1 + coordSize * 2 && pt[0].toInt() == 0x04) {
                    x = pt.copyOfRange(1, 1 + coordSize)
                    y = pt.copyOfRange(1 + coordSize, 1 + coordSize * 2)
                }
            }
            off = f.next
        }
        return Triple(d, x, y)
    }

    private fun buildRsaSpkiDer(n: ByteArray, e: ByteArray): ByteArray {
        val pubSeq = derTlv(0x30, derIntUnsigned(n) + derIntUnsigned(e))
        val alg = derTlv(0x30, RSA_OID_SEQ)
        return derTlv(0x30, alg + derTlv(0x03, byteArrayOf(0x00) + pubSeq))
    }

    private fun buildRsaPkcs8Der(
        n: ByteArray,
        e: ByteArray,
        p: ByteArray,
        q: ByteArray,
        d: ByteArray,
        dp: ByteArray,
        dq: ByteArray,
        qi: ByteArray
    ): ByteArray {
        val pkcs1 = derTlv(
            0x30,
            derTlv(0x02, byteArrayOf(0)) +
                derIntUnsigned(n) + derIntUnsigned(e) + derIntUnsigned(d) +
                derIntUnsigned(p) + derIntUnsigned(q) +
                derIntUnsigned(dp) + derIntUnsigned(dq) + derIntUnsigned(qi)
        )
        return derTlv(0x30, derTlv(0x02, byteArrayOf(0)) + derTlv(0x30, RSA_OID_SEQ) + derTlv(0x04, pkcs1))
    }

    private fun extractRsaPublicModExpFromDer(der: ByteArray): Pair<ByteArray, ByteArray> {
        val outer = readDerEl(der, 0)
        val first = readDerEl(der, outer.start)
        return if (first.tag == 0x30) {
            // SPKI
            val bitStr = readDerEl(der, first.next)
            val inner = der.copyOfRange(bitStr.start + 1, bitStr.next)
            val seq = readDerEl(inner, 0)
            val nEl = readDerEl(inner, seq.start)
            val eEl = readDerEl(inner, nEl.next)
            stripLeadingZero(inner.copyOfRange(nEl.start, nEl.next)) to
                stripLeadingZero(inner.copyOfRange(eEl.start, eEl.next))
        } else {
            // PKCS#8
            val alg = readDerEl(der, first.next)
            val oct = readDerEl(der, alg.next)
            val pkcs1 = der.copyOfRange(oct.start, oct.next)
            val seq = readDerEl(pkcs1, 0)
            val ver = readDerEl(pkcs1, seq.start)
            val nEl = readDerEl(pkcs1, ver.next)
            val eEl = readDerEl(pkcs1, nEl.next)
            stripLeadingZero(pkcs1.copyOfRange(nEl.start, nEl.next)) to
                stripLeadingZero(pkcs1.copyOfRange(eEl.start, eEl.next))
        }
    }

    private fun extractRsaPrivateFieldsFromPkcs8Der(der: ByteArray): RsaPrivFields {
        val outer = readDerEl(der, 0)
        val ver = readDerEl(der, outer.start)
        val alg = readDerEl(der, ver.next)
        val oct = readDerEl(der, alg.next)
        val pkcs1 = der.copyOfRange(oct.start, oct.next)
        val seq = readDerEl(pkcs1, 0)
        val vEl = readDerEl(pkcs1, seq.start)
        val nEl = readDerEl(pkcs1, vEl.next)
        val eEl = readDerEl(pkcs1, nEl.next)
        val dEl = readDerEl(pkcs1, eEl.next)
        val pEl = readDerEl(pkcs1, dEl.next)
        val qEl = readDerEl(pkcs1, pEl.next)
        val dpEl = readDerEl(pkcs1, qEl.next)
        val dqEl = readDerEl(pkcs1, dpEl.next)
        val qiEl = readDerEl(pkcs1, dqEl.next)
        return RsaPrivFields(
            n = stripLeadingZero(pkcs1.copyOfRange(nEl.start, nEl.next)),
            e = stripLeadingZero(pkcs1.copyOfRange(eEl.start, eEl.next)),
            d = stripLeadingZero(pkcs1.copyOfRange(dEl.start, dEl.next)),
            p = stripLeadingZero(pkcs1.copyOfRange(pEl.start, pEl.next)),
            q = stripLeadingZero(pkcs1.copyOfRange(qEl.start, qEl.next)),
            dp = stripLeadingZero(pkcs1.copyOfRange(dpEl.start, dpEl.next)),
            dq = stripLeadingZero(pkcs1.copyOfRange(dqEl.start, dqEl.next)),
            qi = stripLeadingZero(pkcs1.copyOfRange(qiEl.start, qiEl.next))
        )
    }

    private fun base64UrlEncode(bytes: ByteArray): String =
        KNodeBuffer.from(bytes).toString(KNodeBufferEncoding.BASE64)
            .replace('+', '-')
            .replace('/', '_')
            .trimEnd('=')

    private fun base64UrlDecode(input: String): ByteArray? {
        if (input.isEmpty()) return null
        var paddingSeen = false
        val standard = buildString(input.length + 4) {
            for (ch in input) {
                when {
                    ch == '=' -> {
                        paddingSeen = true
                    }
                    paddingSeen -> return null
                    ch == '-' -> append('+')
                    ch == '_' -> append('/')
                    ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' -> append(ch)
                    else -> return null
                }
            }
            while (length % 4 != 0) append('=')
        }
        return try {
            KNodeBuffer.from(standard, KNodeBufferEncoding.BASE64).toByteArray()
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            null
        }
    }

    private companion object {
        private val RSA_OID_SEQ = byteArrayOf(
            0x06, 0x09, 0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 0x0D, 0x01, 0x01, 0x01,
            0x05, 0x00
        )
        private val EC_PUB_OID = byteArrayOf(0x2A, 0x86.toByte(), 0x48, 0xCE.toByte(), 0x3D, 0x02, 0x01)
        private val ED25519_SPKI_PREFIX = byteArrayOf(
            0x30, 0x2A, 0x30, 0x05, 0x06, 0x03, 0x2B, 0x65, 0x70, 0x03, 0x21, 0x00
        )
        private val ED25519_PKCS8_PREFIX = byteArrayOf(
            0x30, 0x2E, 0x02, 0x01, 0x00, 0x30, 0x05, 0x06, 0x03, 0x2B, 0x65, 0x70, 0x04, 0x22, 0x04, 0x20
        )
    }
}
