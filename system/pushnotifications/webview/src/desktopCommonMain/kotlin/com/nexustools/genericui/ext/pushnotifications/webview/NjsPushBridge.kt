package com.nexustools.genericui.ext.pushnotifications.webview

import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Uint8Array
import com.nexustools.njs.runtime.Uint8ClampedArray
import com.nexustools.njs.runtime.Undefined

/**
 * Installs the W3C Push API (`PushManager`, `PushSubscription`, `PushSubscriptionOptions`,
 * `PushMessageData`, `PushEvent`, and `ServiceWorkerRegistration.prototype.pushManager` when
 * `ServiceWorkerRegistration` is present) onto an isolated NJS WebView worker runtime.
 */
internal class NjsPushBridge(
    private val context: WebViewWorkerPluginContext
) {
    private val jsGlobal = context.jsGlobal

    private var storedUserVisibleOnly: Boolean = true
    private var storedApplicationServerKey: ByteArray? = null
    private var pushManagerAttachedToSwProto: Boolean = false

    private lateinit var pushManagerCtor: AbstractFunction
    private lateinit var pushSubscriptionCtor: AbstractFunction
    private lateinit var pushSubscriptionOptionsCtor: AbstractFunction
    private lateinit var pushMessageDataCtor: AbstractFunction
    private lateinit var pushEventCtor: AbstractFunction

    fun install() {
        val eventCtor = jsGlobal.get("Event", Scopable.OR_NULL) as? BaseFunction

        pushManagerCtor = illegalCtor("PushManager").apply {
            setHidden(
                "supportedContentEncodings",
                GenericArray(
                    jsGlobal,
                    jsGlobal.Array,
                    arrayOf(jsGlobal.wrap("aes128gcm"), jsGlobal.wrap("aesgcm"))
                )
            )
        }
        pushSubscriptionCtor = illegalCtor("PushSubscription")
        pushSubscriptionOptionsCtor = illegalCtor("PushSubscriptionOptions")

        pushMessageDataCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")

            override fun construct(vararg params: BaseObject): BaseObject {
                val raw = params.getOrNull(0)
                val bytes = when {
                    raw == null || raw === Undefined || raw === Null -> ByteArray(0)
                    raw is Uint8Array.Instance -> raw.arrayStorage ?: ByteArray(0)
                    else -> raw.toString().encodeToByteArray()
                }
                return createPushMessageDataObject(bytes)
            }

            override fun name(): String = "PushMessageData"
        }

        pushEventCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventCtor != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventCtor.prototype())
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Failed to construct 'PushEvent': Please use the 'new' operator.")

            override fun construct(vararg params: BaseObject): BaseObject {
                val type = params.getOrNull(0)?.toString().orEmpty()
                val initDict = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
                val rawData = initDict?.get("data", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
                val msgData: BaseObject = if (rawData != null) {
                    val bytes = when (rawData) {
                        is Uint8Array.Instance -> rawData.arrayStorage ?: ByteArray(0)
                        else -> rawData.toString().encodeToByteArray()
                    }
                    createPushMessageDataObject(bytes)
                } else {
                    Null
                }
                return GenericObject(this, jsGlobal).apply {
                    set("type", jsGlobal.wrap(type))
                    set("bubbles", jsGlobal.wrap(false))
                    set("cancelable", jsGlobal.wrap(false))
                    set("composed", jsGlobal.wrap(false))
                    set("defaultPrevented", jsGlobal.wrap(false))
                    set("eventPhase", jsGlobal.wrap(0.0))
                    set("target", Null)
                    set("currentTarget", Null)
                    set("timeStamp", jsGlobal.wrap(context.scheduler.nowMs()))
                    set("isTrusted", jsGlobal.wrap(false))
                    set("data", msgData)
                    setHidden("waitUntil", fn("waitUntil") { _, _ -> Undefined })
                }
            }

            override fun name(): String = "PushEvent"
        }

        for ((name, ctor) in listOf(
            "PushManager" to pushManagerCtor,
            "PushSubscription" to pushSubscriptionCtor,
            "PushSubscriptionOptions" to pushSubscriptionOptionsCtor,
            "PushMessageData" to pushMessageDataCtor,
            "PushEvent" to pushEventCtor
        )) {
            jsGlobal.setHidden(name, ctor)
            context.windowObj.setHidden(name, ctor)
        }

        attachToServiceWorkerRegistrationIfPresent()
        // If ServiceWorkerWebViewFeaturePlugin is registered after PushNotificationsWebViewFeaturePlugin,
        // attach onto ServiceWorkerRegistration.prototype right after all installWorkerApis() finish.
        context.scheduler.queueMicrotask {
            attachToServiceWorkerRegistrationIfPresent()
        }

        context.addHostEventListener(PushNotificationsWebViewFeaturePlugin.PLUGIN_ID) { eventName, payload ->
            if (eventName == PushNotificationsWebViewFeaturePlugin.EVT_PUSH_MESSAGE && payload != null) {
                val bytes = payload["bytes"]?.asBytes()
                    ?: payload["json"]?.asString()?.encodeToByteArray()
                    ?: ByteArray(0)
                val swDispatchHook = jsGlobal.get("__genericuiSwDispatchPush", Scopable.OR_NULL) as? BaseFunction
                if (swDispatchHook != null) {
                    val u8Ctor = jsGlobal.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array
                    swDispatchHook.call(jsGlobal, Uint8Array.Instance(jsGlobal, u8Ctor, bytes))
                }
                val msgData = createPushMessageDataObject(bytes)
                context.events.dispatchSimpleEvent(
                    targetKey = context.windowObj,
                    type = "push",
                    bubbles = false,
                    cancelable = false,
                    extraProps = { evt -> evt.set("data", msgData) }
                )
            }
        }
    }

    private fun attachToServiceWorkerRegistrationIfPresent() {
        if (pushManagerAttachedToSwProto) return
        val swRegCtor = jsGlobal.get("ServiceWorkerRegistration", Scopable.OR_NULL) as? BaseFunction ?: return
        val swRegProto = swRegCtor.prototype() as? GenericObject ?: return
        val managersByReg = LinkedHashMap<BaseObject, GenericObject>()
        swRegProto.defineProperty(
            "pushManager",
            fn("get_pushManager") { _this, _ ->
                managersByReg.getOrPut(_this) { createPushManagerObject() }
            },
            jsGlobal.NOOP
        )
        pushManagerAttachedToSwProto = true
    }

    private fun createPushManagerObject(): GenericObject {
        val pm = GenericObject(pushManagerCtor, jsGlobal)
        pm.setHidden("permissionState", fn("permissionState") { _, _ ->
            val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            val state = context.sendHostPluginRequest(
                pluginId = PushNotificationsWebViewFeaturePlugin.PLUGIN_ID,
                command = PushNotificationsWebViewFeaturePlugin.CMD_PERMISSION_STATE,
                payload = null
            )?.asString()?.takeIf { it.isNotBlank() } ?: "denied"
            promise.resolve(jsGlobal.wrap(state))
            promise
        })

        pm.setHidden("getSubscription", fn("getSubscription") { _, _ ->
            val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            val reply = context.sendHostPluginRequest(
                pluginId = PushNotificationsWebViewFeaturePlugin.PLUGIN_ID,
                command = PushNotificationsWebViewFeaturePlugin.CMD_GET_SUBSCRIPTION,
                payload = null
            )
            if (reply == null || reply.isNull) {
                promise.resolve(Null)
            } else {
                promise.resolve(createPushSubscriptionObject(reply))
            }
            promise
        })

        pm.setHidden("subscribe", fn("subscribe") { _, params ->
            val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            val opts = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }
            val userVisibleProp = opts?.get("userVisibleOnly", Scopable.OR_NULL)
            if (userVisibleProp != null && userVisibleProp !== Undefined && !userVisibleProp.toBool()) {
                promise.reject(
                    domException(
                        "NotAllowedError",
                        "PushManager.subscribe() requires userVisibleOnly to be true."
                    )
                )
                return@fn promise
            }
            val rawKey = opts?.get("applicationServerKey", Scopable.OR_NULL)
                ?.takeIf { it !== Undefined && it !== Null }
            storedUserVisibleOnly = true
            storedApplicationServerKey = rawKey?.let { extractKeyBytes(it) }

            val reply = context.sendHostPluginRequest(
                pluginId = PushNotificationsWebViewFeaturePlugin.PLUGIN_ID,
                command = PushNotificationsWebViewFeaturePlugin.CMD_SUBSCRIBE,
                payload = null
            )
            val ok = reply?.get("ok")?.asBoolean(false) == true
            val subData = reply?.get("subscription")
            if (ok && subData != null && !subData.isNull) {
                promise.resolve(createPushSubscriptionObject(subData))
            } else {
                val errName = reply?.get("errorName")?.asString()?.ifBlank { "NotAllowedError" } ?: "NotAllowedError"
                val errMsg = reply?.get("message")?.asString()?.ifBlank { "Push subscription failed" } ?: "Push subscription failed"
                promise.reject(domException(errName, errMsg))
            }
            promise
        })
        return pm
    }

    private fun createPushSubscriptionObject(subData: BinaryValue): GenericObject {
        val endpoint = subData["endpoint"]?.asString().orEmpty()
        val p256dhRaw = subData["p256dh"]?.asString().orEmpty()
        val authRaw = subData["auth"]?.asString().orEmpty()
        val appKeyBytes = storedApplicationServerKey

        val optionsObj = GenericObject(pushSubscriptionOptionsCtor, jsGlobal).apply {
            setHidden("userVisibleOnly", jsGlobal.wrap(storedUserVisibleOnly))
            setHidden(
                "applicationServerKey",
                if (appKeyBytes != null) createArrayBuffer(appKeyBytes) else Null
            )
        }

        val sub = GenericObject(pushSubscriptionCtor, jsGlobal)
        sub.setHidden("endpoint", jsGlobal.wrap(endpoint))
        sub.setHidden("expirationTime", Null)
        sub.setHidden("options", optionsObj)

        sub.setHidden("getKey", fn("getKey") { _, params ->
            val keyName = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            val rawVal = when (keyName) {
                "p256dh" -> p256dhRaw
                "auth" -> authRaw
                else -> ""
            }
            if (rawVal.isEmpty()) return@fn Null
            val decoded = decodeBase64UrlOrUtf8(rawVal)
            createArrayBuffer(decoded)
        })

        sub.setHidden("unsubscribe", fn("unsubscribe") { _, _ ->
            val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            val ok = context.sendHostPluginRequest(
                pluginId = PushNotificationsWebViewFeaturePlugin.PLUGIN_ID,
                command = PushNotificationsWebViewFeaturePlugin.CMD_UNSUBSCRIBE,
                payload = null
            )?.asBoolean(false) == true
            promise.resolve(jsGlobal.wrap(ok))
            promise
        })

        sub.setHidden("toJSON", fn("toJSON") { _, _ ->
            val keysObj = GenericObject(jsGlobal).apply {
                if (p256dhRaw.isNotEmpty()) set("p256dh", jsGlobal.wrap(p256dhRaw))
                if (authRaw.isNotEmpty()) set("auth", jsGlobal.wrap(authRaw))
            }
            GenericObject(jsGlobal).apply {
                set("endpoint", jsGlobal.wrap(endpoint))
                set("expirationTime", Null)
                set("keys", keysObj)
            }
        })

        return sub
    }

    private fun createPushMessageDataObject(bytes: ByteArray): GenericObject =
        GenericObject(pushMessageDataCtor, jsGlobal).apply {
            setHidden("arrayBuffer", fn("arrayBuffer") { _, _ -> createArrayBuffer(bytes) })
            setHidden("bytes", fn("bytes") { _, _ ->
                val u8Ctor = jsGlobal.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array
                Uint8Array.Instance(jsGlobal, u8Ctor, bytes)
            })
            setHidden("text", fn("text") { _, _ -> jsGlobal.wrap(bytes.decodeToString()) })
            setHidden("json", fn("json") { _, _ ->
                val jsonObj = jsGlobal.get("JSON", Scopable.OR_NULL)
                val parseFn = jsonObj?.get("parse", Scopable.OR_NULL) as? BaseFunction
                parseFn?.call(jsonObj, jsGlobal.wrap(bytes.decodeToString())) ?: Null
            })
            setHidden("blob", fn("blob") { _, _ ->
                val blobCtor = jsGlobal.get("Blob", Scopable.OR_NULL) as? BaseFunction
                val u8Ctor = jsGlobal.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array
                val u8 = Uint8Array.Instance(jsGlobal, u8Ctor, bytes)
                if (blobCtor != null) {
                    val parts = GenericArray(jsGlobal, jsGlobal.Array, arrayOf(u8))
                    blobCtor.construct(parts)
                } else {
                    GenericObject(jsGlobal).apply {
                        setHidden("size", jsGlobal.wrap(bytes.size.toDouble()))
                        setHidden("__bytes", u8)
                    }
                }
            })
        }

    private fun extractKeyBytes(rawKey: BaseObject): ByteArray {
        val backing = rawKey.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance
        if (backing?.arrayStorage != null) return backing.arrayStorage!!
        if (rawKey is Uint8Array.Instance && rawKey.arrayStorage != null) return rawKey.arrayStorage!!
        if (rawKey is Uint8ClampedArray.Instance && rawKey.arrayStorage != null) return rawKey.arrayStorage!!
        val bufferBacking = rawKey.get("buffer", Scopable.OR_NULL)?.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance
        if (bufferBacking?.arrayStorage != null) return bufferBacking.arrayStorage!!
        return decodeBase64UrlOrUtf8(rawKey.toString())
    }

    private fun decodeBase64UrlOrUtf8(input: String): ByteArray {
        val normalized = input.trim().replace('-', '+').replace('_', '/')
        val padded = when (normalized.length % 4) {
            2 -> "$normalized=="
            3 -> "$normalized="
            else -> normalized
        }
        val rev = IntArray(256) { -1 }
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        for (i in alphabet.indices) rev[alphabet[i].code] = i
        if (padded.isEmpty() || padded.length % 4 != 0) return input.encodeToByteArray()
        val out = ArrayList<Byte>((padded.length / 4) * 3)
        var i = 0
        while (i < padded.length) {
            val c0 = padded[i].code
            val c1 = padded[i + 1].code
            val c2 = padded[i + 2]
            val c3 = padded[i + 3]
            if (c0 >= 256 || c1 >= 256 || rev[c0] < 0 || rev[c1] < 0) {
                return input.encodeToByteArray()
            }
            val v0 = rev[c0]
            val v1 = rev[c1]
            out.add(((v0 shl 2) or (v1 ushr 4)).toByte())
            if (c2 != '=') {
                if (c2.code >= 256 || rev[c2.code] < 0) return input.encodeToByteArray()
                val v2 = rev[c2.code]
                out.add((((v1 and 0x0F) shl 4) or (v2 ushr 2)).toByte())
                if (c3 != '=') {
                    if (c3.code >= 256 || rev[c3.code] < 0) return input.encodeToByteArray()
                    val v3 = rev[c3.code]
                    out.add((((v2 and 0x03) shl 6) or v3).toByte())
                }
            }
            i += 4
        }
        return out.toByteArray()
    }

    private fun createArrayBuffer(bytes: ByteArray): BaseObject {
        val u8Ctor = jsGlobal.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array
        val u8 = Uint8Array.Instance(jsGlobal, u8Ctor, bytes)
        val abCtor = jsGlobal.get("ArrayBuffer", Scopable.OR_NULL) as? BaseFunction
        val ab = abCtor?.construct(jsGlobal.wrap(bytes.size.toDouble()))
        if (ab != null) {
            val abBytes = ab.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance
            if (abBytes?.arrayStorage != null) {
                bytes.copyInto(abBytes.arrayStorage!!)
                return ab
            }
        }
        return GenericObject(jsGlobal).apply {
            setHidden("byteLength", jsGlobal.wrap(bytes.size.toDouble()))
            setHidden("__bytes", u8)
        }
    }

    private fun illegalCtor(ctorName: String): AbstractFunction = object : AbstractFunction(jsGlobal) {
        override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
            throw JSError.JavaException("TypeError", "Illegal constructor")

        override fun construct(vararg params: BaseObject): BaseObject =
            throw JSError.JavaException("TypeError", "Illegal constructor")

        override fun name(): String = ctorName
    }

    private fun domException(name: String, message: String): BaseObject =
        (jsGlobal.get("DOMException", Scopable.OR_NULL) as? BaseFunction)
            ?.construct(jsGlobal.wrap(message), jsGlobal.wrap(name))
            ?: JSError.Instance(
                jsGlobal.String!!,
                jsGlobal.Error,
                jsGlobal.Symbol.iteratorSymbol,
                jsGlobal.Number!!,
                name,
                message,
                "$name: $message"
            )

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
