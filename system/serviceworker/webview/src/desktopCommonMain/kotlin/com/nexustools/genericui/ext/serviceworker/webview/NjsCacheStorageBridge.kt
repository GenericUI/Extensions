package com.nexustools.genericui.ext.serviceworker.webview

import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.njs.runtime.AbstractArray
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Uint8Array
import com.nexustools.njs.runtime.Uint8ClampedArray
import com.nexustools.njs.runtime.Undefined

/**
 * Installs W3C `CacheStorage` (`caches`) and `Cache` APIs onto [targetGlobal] and [targetSelfObj],
 * backed by origin-scoped host storage via [ServiceWorkerWebViewFeaturePlugin].
 */
internal class NjsCacheStorageBridge(
    private val targetGlobal: Global,
    private val targetSelfObj: GenericObject,
    private val context: WebViewWorkerPluginContext,
    private val originProvider: () -> String,
    private val baseUrlProvider: () -> String
) {
    private lateinit var cacheCtor: AbstractFunction
    private lateinit var cacheStorageCtor: AbstractFunction

    fun install() {
        cacheCtor = illegalCtor("Cache")
        cacheStorageCtor = illegalCtor("CacheStorage")

        val cachesObj = GenericObject(cacheStorageCtor, targetGlobal).apply {
            setHidden("open", fn("open") { _, params ->
                val promise = JSPromise.Instance(targetGlobal, targetGlobal.Promise)
                val cacheName = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString()
                if (cacheName == null) {
                    promise.reject(typeError("Failed to execute 'open' on 'CacheStorage': 1 argument required."))
                    return@fn promise
                }
                context.sendHostPluginRequest(
                    pluginId = ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID,
                    command = ServiceWorkerWebViewFeaturePlugin.CMD_CACHE_OPEN,
                    payload = BinaryValue.ofObject(
                        linkedMapOf(
                            "origin" to BinaryValue.ofString(originProvider()),
                            "cacheName" to BinaryValue.ofString(cacheName)
                        )
                    )
                )
                promise.resolve(createCacheObject(cacheName))
                promise
            })
            setHidden("has", fn("has") { _, params ->
                val promise = JSPromise.Instance(targetGlobal, targetGlobal.Promise)
                val cacheName = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                val res = context.sendHostPluginRequest(
                    pluginId = ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID,
                    command = ServiceWorkerWebViewFeaturePlugin.CMD_CACHE_HAS,
                    payload = BinaryValue.ofObject(
                        linkedMapOf(
                            "origin" to BinaryValue.ofString(originProvider()),
                            "cacheName" to BinaryValue.ofString(cacheName)
                        )
                    )
                )?.asBoolean(false) == true
                promise.resolve(targetGlobal.wrap(res))
                promise
            })
            setHidden("delete", fn("delete") { _, params ->
                val promise = JSPromise.Instance(targetGlobal, targetGlobal.Promise)
                val cacheName = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                val res = context.sendHostPluginRequest(
                    pluginId = ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID,
                    command = ServiceWorkerWebViewFeaturePlugin.CMD_CACHE_DELETE,
                    payload = BinaryValue.ofObject(
                        linkedMapOf(
                            "origin" to BinaryValue.ofString(originProvider()),
                            "cacheName" to BinaryValue.ofString(cacheName)
                        )
                    )
                )?.asBoolean(false) == true
                promise.resolve(targetGlobal.wrap(res))
                promise
            })
            setHidden("keys", fn("keys") { _, _ ->
                val promise = JSPromise.Instance(targetGlobal, targetGlobal.Promise)
                val res = context.sendHostPluginRequest(
                    pluginId = ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID,
                    command = ServiceWorkerWebViewFeaturePlugin.CMD_CACHE_KEYS,
                    payload = BinaryValue.ofObject(
                        linkedMapOf("origin" to BinaryValue.ofString(originProvider()))
                    )
                )
                val arr = res?.arrayElements.orEmpty().map { targetGlobal.wrap(it.asString().orEmpty()) as BaseObject? }
                promise.resolve(GenericArray(targetGlobal, targetGlobal.Array, arr.toTypedArray()))
                promise
            })
            setHidden("match", fn("match") { _, params ->
                val promise = JSPromise.Instance(targetGlobal, targetGlobal.Promise)
                val reqArg = params.getOrNull(0)
                if (reqArg == null || reqArg === Undefined || reqArg === Null) {
                    promise.reject(typeError("Failed to execute 'match' on 'CacheStorage': 1 argument required."))
                    return@fn promise
                }
                val (url, method) = resolveRequestKey(reqArg)
                val opts = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
                val cacheName = opts?.get("cacheName", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                val ignoreSearch = opts?.get("ignoreSearch", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
                val ignoreMethod = opts?.get("ignoreMethod", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false

                val matched = context.sendHostPluginRequest(
                    pluginId = ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID,
                    command = ServiceWorkerWebViewFeaturePlugin.CMD_CACHE_MATCH,
                    payload = BinaryValue.ofObject(
                        linkedMapOf(
                            "origin" to BinaryValue.ofString(originProvider()),
                            "cacheName" to BinaryValue.ofString(cacheName),
                            "url" to BinaryValue.ofString(url),
                            "method" to BinaryValue.ofString(method),
                            "ignoreSearch" to BinaryValue.ofBoolean(ignoreSearch),
                            "ignoreMethod" to BinaryValue.ofBoolean(ignoreMethod)
                        )
                    )
                )
                if (matched == null || matched.isNull) {
                    promise.resolve(Undefined)
                } else {
                    promise.resolve(decodeCachedResponse(matched))
                }
                promise
            })
        }

        targetGlobal.setHidden("Cache", cacheCtor)
        targetGlobal.setHidden("CacheStorage", cacheStorageCtor)
        targetGlobal.setHidden("caches", cachesObj)
        if (targetSelfObj !== targetGlobal) {
            targetSelfObj.setHidden("Cache", cacheCtor)
            targetSelfObj.setHidden("CacheStorage", cacheStorageCtor)
            targetSelfObj.setHidden("caches", cachesObj)
        }
    }

    private fun createCacheObject(cacheName: String): GenericObject {
        val cache = GenericObject(cacheCtor, targetGlobal)
        cache.setHidden("match", fn("match") { _, params ->
            val promise = JSPromise.Instance(targetGlobal, targetGlobal.Promise)
            val reqArg = params.getOrNull(0)
            if (reqArg == null || reqArg === Undefined || reqArg === Null) {
                promise.reject(typeError("Failed to execute 'match' on 'Cache': 1 argument required."))
                return@fn promise
            }
            val (url, method) = resolveRequestKey(reqArg)
            val opts = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
            val ignoreSearch = opts?.get("ignoreSearch", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
            val ignoreMethod = opts?.get("ignoreMethod", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
            val matched = context.sendHostPluginRequest(
                pluginId = ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID,
                command = ServiceWorkerWebViewFeaturePlugin.CMD_CACHE_MATCH,
                payload = BinaryValue.ofObject(
                    linkedMapOf(
                        "origin" to BinaryValue.ofString(originProvider()),
                        "cacheName" to BinaryValue.ofString(cacheName),
                        "url" to BinaryValue.ofString(url),
                        "method" to BinaryValue.ofString(method),
                        "ignoreSearch" to BinaryValue.ofBoolean(ignoreSearch),
                        "ignoreMethod" to BinaryValue.ofBoolean(ignoreMethod)
                    )
                )
            )
            if (matched == null || matched.isNull) {
                promise.resolve(Undefined)
            } else {
                promise.resolve(decodeCachedResponse(matched))
            }
            promise
        })

        cache.setHidden("matchAll", fn("matchAll") { _, params ->
            val promise = JSPromise.Instance(targetGlobal, targetGlobal.Promise)
            val reqArg = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }
            val (url, method) = if (reqArg != null) resolveRequestKey(reqArg) else ("" to "GET")
            val opts = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
            val ignoreSearch = opts?.get("ignoreSearch", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
            val ignoreMethod = opts?.get("ignoreMethod", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
            val res = context.sendHostPluginRequest(
                pluginId = ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID,
                command = ServiceWorkerWebViewFeaturePlugin.CMD_CACHE_MATCH_ALL,
                payload = BinaryValue.ofObject(
                    linkedMapOf(
                        "origin" to BinaryValue.ofString(originProvider()),
                        "cacheName" to BinaryValue.ofString(cacheName),
                        "url" to BinaryValue.ofString(url),
                        "method" to BinaryValue.ofString(method),
                        "ignoreSearch" to BinaryValue.ofBoolean(ignoreSearch),
                        "ignoreMethod" to BinaryValue.ofBoolean(ignoreMethod)
                    )
                )
            )
            val arr = res?.arrayElements.orEmpty().map { decodeCachedResponse(it) as BaseObject? }
            promise.resolve(GenericArray(targetGlobal, targetGlobal.Array, arr.toTypedArray()))
            promise
        })

        cache.setHidden("put", fn("put") { _, params ->
            val promise = JSPromise.Instance(targetGlobal, targetGlobal.Promise)
            val reqArg = params.getOrNull(0)
            val respArg = params.getOrNull(1)
            if (reqArg == null || reqArg === Undefined || reqArg === Null ||
                respArg == null || respArg === Undefined || respArg === Null
            ) {
                promise.reject(typeError("Failed to execute 'put' on 'Cache': 2 arguments required."))
                return@fn promise
            }
            putIntoCache(cacheName, reqArg, respArg, promise)
            promise
        })

        cache.setHidden("add", fn("add") { _, params ->
            val promise = JSPromise.Instance(targetGlobal, targetGlobal.Promise)
            val reqArg = params.getOrNull(0)
            if (reqArg == null || reqArg === Undefined || reqArg === Null) {
                promise.reject(typeError("Failed to execute 'add' on 'Cache': 1 argument required."))
                return@fn promise
            }
            fetchAndPut(cacheName, reqArg, promise)
            promise
        })

        cache.setHidden("addAll", fn("addAll") { _, params ->
            val promise = JSPromise.Instance(targetGlobal, targetGlobal.Promise)
            val listArg = params.getOrNull(0)
            if (listArg !is AbstractArray<*>) {
                promise.reject(typeError("Failed to execute 'addAll' on 'Cache': argument must be an array."))
                return@fn promise
            }
            val count = listArg.length()
            if (count == 0) {
                promise.resolve(Undefined)
                return@fn promise
            }
            var remaining = count
            var failed = false
            for (i in 0 until count) {
                val reqItem = listArg.get(i, Scopable.OR_NULL) ?: Undefined
                val sub = JSPromise.Instance(targetGlobal, targetGlobal.Promise)
                fetchAndPut(cacheName, reqItem, sub)
                val thenFn = sub.get("then", Scopable.OR_NULL) as? BaseFunction
                thenFn?.call(
                    sub,
                    fn("onAddOk") { _, _ ->
                        if (!failed) {
                            remaining--
                            if (remaining == 0) promise.resolve(Undefined)
                        }
                        Undefined
                    },
                    fn("onAddErr") { _, errArgs ->
                        if (!failed) {
                            failed = true
                            promise.reject(errArgs.getOrNull(0) ?: typeError("Cache.addAll failed"))
                        }
                        Undefined
                    }
                )
            }
            promise
        })

        cache.setHidden("delete", fn("delete") { _, params ->
            val promise = JSPromise.Instance(targetGlobal, targetGlobal.Promise)
            val reqArg = params.getOrNull(0)
            if (reqArg == null || reqArg === Undefined || reqArg === Null) {
                promise.reject(typeError("Failed to execute 'delete' on 'Cache': 1 argument required."))
                return@fn promise
            }
            val (url, method) = resolveRequestKey(reqArg)
            val opts = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
            val ignoreSearch = opts?.get("ignoreSearch", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
            val ignoreMethod = opts?.get("ignoreMethod", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
            val removed = context.sendHostPluginRequest(
                pluginId = ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID,
                command = ServiceWorkerWebViewFeaturePlugin.CMD_CACHE_DELETE_ENTRY,
                payload = BinaryValue.ofObject(
                    linkedMapOf(
                        "origin" to BinaryValue.ofString(originProvider()),
                        "cacheName" to BinaryValue.ofString(cacheName),
                        "url" to BinaryValue.ofString(url),
                        "method" to BinaryValue.ofString(method),
                        "ignoreSearch" to BinaryValue.ofBoolean(ignoreSearch),
                        "ignoreMethod" to BinaryValue.ofBoolean(ignoreMethod)
                    )
                )
            )?.asBoolean(false) == true
            promise.resolve(targetGlobal.wrap(removed))
            promise
        })

        cache.setHidden("keys", fn("keys") { _, params ->
            val promise = JSPromise.Instance(targetGlobal, targetGlobal.Promise)
            val reqArg = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }
            val (url, method) = if (reqArg != null) resolveRequestKey(reqArg) else ("" to "GET")
            val opts = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
            val ignoreSearch = opts?.get("ignoreSearch", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
            val ignoreMethod = opts?.get("ignoreMethod", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
            val res = context.sendHostPluginRequest(
                pluginId = ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID,
                command = ServiceWorkerWebViewFeaturePlugin.CMD_CACHE_ENTRY_KEYS,
                payload = BinaryValue.ofObject(
                    linkedMapOf(
                        "origin" to BinaryValue.ofString(originProvider()),
                        "cacheName" to BinaryValue.ofString(cacheName),
                        "url" to BinaryValue.ofString(url),
                        "method" to BinaryValue.ofString(method),
                        "ignoreSearch" to BinaryValue.ofBoolean(ignoreSearch),
                        "ignoreMethod" to BinaryValue.ofBoolean(ignoreMethod)
                    )
                )
            )
            val reqCtor = targetGlobal.get("Request", Scopable.OR_NULL) as? BaseFunction
            val items = res?.arrayElements.orEmpty().map { entry ->
                val eUrl = entry["url"]?.asString().orEmpty()
                val eMethod = entry["method"]?.asString() ?: "GET"
                val built: BaseObject = if (reqCtor != null) {
                    val initObj = GenericObject(targetGlobal).apply {
                        set("method", targetGlobal.wrap(eMethod))
                    }
                    reqCtor.construct(targetGlobal.wrap(eUrl), initObj)
                } else {
                    GenericObject(targetGlobal).apply {
                        set("url", targetGlobal.wrap(eUrl))
                        set("method", targetGlobal.wrap(eMethod))
                    }
                }
                built as BaseObject?
            }
            promise.resolve(GenericArray(targetGlobal, targetGlobal.Array, items.toTypedArray()))
            promise
        })

        return cache
    }

    private fun fetchAndPut(
        cacheName: String,
        reqArg: BaseObject,
        outPromise: JSPromise.Instance
    ) {
        val fetchFn = targetGlobal.get("fetch", Scopable.OR_NULL) as? BaseFunction
        if (fetchFn == null) {
            outPromise.reject(typeError("fetch() is not available in this context"))
            return
        }
        val fetchPromise = fetchFn.call(targetGlobal, reqArg)
        val thenFn = fetchPromise.get("then", Scopable.OR_NULL) as? BaseFunction
        if (thenFn == null) {
            outPromise.reject(typeError("fetch() did not return a Promise"))
            return
        }
        thenFn.call(
            fetchPromise,
            fn("onFetchResp") { _, args ->
                val resp = args.getOrNull(0)
                val ok = resp?.get("ok", Scopable.OR_NULL)?.toBool() == true
                if (!ok) {
                    outPromise.reject(typeError("Request failed during Cache.add()"))
                } else {
                    putIntoCache(cacheName, reqArg, resp!!, outPromise)
                }
                Undefined
            },
            fn("onFetchErr") { _, args ->
                outPromise.reject(args.getOrNull(0) ?: typeError("Network error during Cache.add()"))
                Undefined
            }
        )
    }

    private fun putIntoCache(
        cacheName: String,
        reqArg: BaseObject,
        respArg: BaseObject,
        outPromise: JSPromise.Instance
    ) {
        val (url, method) = resolveRequestKey(reqArg)
        val status = respArg.get("status", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 200
        val statusText = respArg.get("statusText", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "OK"
        val headersMap = extractHeadersMap(respArg.get("headers", Scopable.OR_NULL))

        fun commit(bodyBytes: ByteArray) {
            context.sendHostPluginRequest(
                pluginId = ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID,
                command = ServiceWorkerWebViewFeaturePlugin.CMD_CACHE_PUT,
                payload = BinaryValue.ofObject(
                    linkedMapOf(
                        "origin" to BinaryValue.ofString(originProvider()),
                        "cacheName" to BinaryValue.ofString(cacheName),
                        "url" to BinaryValue.ofString(url),
                        "method" to BinaryValue.ofString(method),
                        "status" to BinaryValue.ofInt(status),
                        "statusText" to BinaryValue.ofString(statusText),
                        "headers" to BinaryValue.ofObject(headersMap.mapValues { BinaryValue.ofString(it.value) }),
                        "body" to BinaryValue.ofBytes(bodyBytes)
                    )
                )
            )
            outPromise.resolve(Undefined)
        }

        val abFn = respArg.get("arrayBuffer", Scopable.OR_NULL) as? BaseFunction
        if (abFn != null) {
            val abPromise = abFn.call(respArg)
            val thenFn = abPromise.get("then", Scopable.OR_NULL) as? BaseFunction
            if (thenFn != null) {
                thenFn.call(
                    abPromise,
                    fn("onBodyBytes") { _, args ->
                        val ab = args.getOrNull(0)
                        val bytes = extractBytesFromBuffer(ab)
                        commit(bytes)
                        Undefined
                    },
                    fn("onBodyErr") { _, args ->
                        outPromise.reject(args.getOrNull(0) ?: typeError("Failed reading response body"))
                        Undefined
                    }
                )
                return
            }
        }
        commit(ByteArray(0))
    }

    private fun resolveRequestKey(reqArg: BaseObject): Pair<String, String> {
        val urlObj = reqArg.get("url", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
        val rawUrl = urlObj?.toString() ?: reqArg.toString()
        val method = reqArg.get("method", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()?.uppercase()
            ?: "GET"
        val resolved = context.engine.resourceLoader.resolveUrl(rawUrl, baseUrlProvider())
        return resolved to method
    }

    private fun extractHeadersMap(headersObj: BaseObject?): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        if (headersObj == null || headersObj === Undefined || headersObj === Null) return out
        val shadow = headersObj.get("__headerMap", Scopable.OR_NULL) as? GenericObject
        if (shadow != null) {
            for (k in shadow.keys()) {
                out[k.lowercase()] = shadow.get(k).toString()
            }
            return out
        }
        val forEachFn = headersObj.get("forEach", Scopable.OR_NULL) as? BaseFunction
        if (forEachFn != null) {
            forEachFn.call(headersObj, fn("collectHdr") { _, args ->
                val v = args.getOrNull(0)?.toString().orEmpty()
                val k = args.getOrNull(1)?.toString()?.lowercase().orEmpty()
                if (k.isNotEmpty()) out[k] = v
                Undefined
            })
            return out
        }
        if (headersObj is GenericObject) {
            for (k in headersObj.keys()) {
                out[k.lowercase()] = headersObj.get(k).toString()
            }
        }
        return out
    }

    private fun extractBytesFromBuffer(ab: BaseObject?): ByteArray {
        if (ab == null || ab === Undefined || ab === Null) return ByteArray(0)
        val rawBytes = ab.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance
        if (rawBytes?.arrayStorage != null) return rawBytes.arrayStorage!!
        if (ab is Uint8Array.Instance && ab.arrayStorage != null) return ab.arrayStorage!!
        if (ab is Uint8ClampedArray.Instance && ab.arrayStorage != null) return ab.arrayStorage!!
        return ab.toString().encodeToByteArray()
    }

    private fun decodeCachedResponse(entry: BinaryValue): BaseObject {
        val url = entry["url"]?.asString().orEmpty()
        val status = entry["status"]?.asInt() ?: 200
        val statusText = entry["statusText"]?.asString() ?: "OK"
        val body = entry["body"]?.asBytes() ?: ByteArray(0)
        val headersObj = GenericObject(targetGlobal)
        entry["headers"]?.mapEntries?.forEach { (k, v) ->
            v.asString()?.let { headersObj.set(k, targetGlobal.wrap(it)) }
        }

        val respCtor = targetGlobal.get("Response", Scopable.OR_NULL) as? BaseFunction
        if (respCtor != null) {
            val u8Ctor = targetGlobal.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array
            val bodyU8 = Uint8Array.Instance(targetGlobal, u8Ctor, body)
            val initObj = GenericObject(targetGlobal).apply {
                set("status", targetGlobal.wrap(status.toDouble()))
                set("statusText", targetGlobal.wrap(statusText))
                set("headers", headersObj)
            }
            val resp = respCtor.construct(bodyU8, initObj)
            (resp as? GenericObject)?.setHidden("url", targetGlobal.wrap(url))
            return resp
        }
        return GenericObject(targetGlobal).apply {
            set("url", targetGlobal.wrap(url))
            set("status", targetGlobal.wrap(status.toDouble()))
            set("statusText", targetGlobal.wrap(statusText))
            set("ok", targetGlobal.wrap(status in 200..299))
            set("headers", headersObj)
            setHidden("text", fn("text") { _, _ ->
                JSPromise.Instance(targetGlobal, targetGlobal.Promise).apply {
                    resolve(targetGlobal.wrap(body.decodeToString()))
                }
            })
        }
    }

    private fun illegalCtor(ctorName: String): AbstractFunction = object : AbstractFunction(targetGlobal) {
        override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
            throw JSError.JavaException("TypeError", "Illegal constructor")

        override fun construct(vararg params: BaseObject): BaseObject =
            throw JSError.JavaException("TypeError", "Illegal constructor")

        override fun name(): String = ctorName
    }

    private fun typeError(message: String): BaseObject = JSError.Instance(
        targetGlobal.String!!,
        targetGlobal.Error,
        targetGlobal.Symbol.iteratorSymbol,
        targetGlobal.Number!!,
        "TypeError",
        message,
        "TypeError: $message"
    )

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(targetGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
