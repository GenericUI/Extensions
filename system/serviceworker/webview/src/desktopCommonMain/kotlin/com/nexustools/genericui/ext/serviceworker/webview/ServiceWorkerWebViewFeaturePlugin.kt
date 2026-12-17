@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.serviceworker.webview

import com.nexustools.genericui.ext.serviceworker.ServiceWorkerExtension
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerModuleContext
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerModuleRegistry
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.njs.NjsOriginStoragePersistence
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePlugin
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.KNode
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.codecs.BinaryJson
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.exception.KNodeSystemException
import com.nexustools.knode.model.KNodeFsMkdirOptions
import com.nexustools.knode.runtime.KNodePlatformLock

/**
 * [WebViewFeaturePlugin] (`genericui.serviceworker`) managing origin-scoped W3C Service Worker
 * registrations, `CacheStorage` / `Cache` persistence, [WebViewServiceWorkerModule] integration,
 * and worker-side `navigator.serviceWorker` / `window.caches` NJS bindings.
 */
class ServiceWorkerWebViewFeaturePlugin(
    customStorageRootDir: String? = null
) : WebViewFeaturePlugin {

    override val pluginId: String = PLUGIN_ID
    override val capabilityKey: String = WebViewCapabilities.FEATURE_SERVICE_WORKER
    override val defaultEnabled: Boolean = false

    private data class HostRegistrationRecord(
        val origin: String,
        val scope: String,
        var scriptURL: String,
        var state: String,
        var updateViaCache: String
    )

    private data class CachedEntryKey(
        val url: String,
        val method: String
    )

    private data class CachedEntryRecord(
        val url: String,
        val method: String,
        val status: Int,
        val statusText: String,
        val headers: LinkedHashMap<String, String>,
        val body: ByteArray
    )

    private val lock = KNodePlatformLock()
    private val persistence = NjsOriginStoragePersistence(customStorageRootDir = customStorageRootDir)
    private var tmpWriteSeq: Long = 1L
    private val loadedRegistrationOrigins = LinkedHashSet<String>()
    private val loadedCacheOrigins = LinkedHashSet<String>()
    private val activeContextsByWebView = LinkedHashMap<String, WebViewHostPluginContext>()
    private val registrationsByOrigin = LinkedHashMap<String, LinkedHashMap<String, HostRegistrationRecord>>()
    private val cachesByOrigin = LinkedHashMap<String, LinkedHashMap<String, LinkedHashMap<CachedEntryKey, CachedEntryRecord>>>()
    private val bridgesByEngine = LinkedHashMap<WebAlienDocumentEngine, NjsServiceWorkerBridge>()
    private val bridgesByRuntime = LinkedHashMap<WebViewWorkerRuntime, NjsServiceWorkerBridge>()
    private var moduleRegistered = false
    private var activeModuleContext: ServiceWorkerModuleContext? = null

    private inline fun <T> withLock(block: () -> T): T =
        lock.withLock(block)

    override fun installWorkerApis(context: WebViewWorkerPluginContext) {
        if (!context.capabilities.isEnabled(capabilityKey, defaultEnabled)) return
        val bridge = NjsServiceWorkerBridge(context)
        withLock {
            bridgesByEngine[context.engine] = bridge
            bridgesByRuntime[context.runtime] = bridge
        }
        bridge.install()
    }

    override fun hasPendingAsyncWork(runtime: WebViewWorkerRuntime): Boolean {
        val bridge = withLock { bridgesByRuntime[runtime] } ?: return false
        return bridge.hasPendingRegistrations()
    }

    override fun pumpAsyncWork(runtime: WebViewWorkerRuntime) {
        val bridge = withLock { bridgesByRuntime[runtime] } ?: return
        bridge.pumpPendingRegistrations()
    }

    override fun onDocumentDisposed(engine: WebAlienDocumentEngine) {
        val bridge = withLock {
            bridgesByEngine[engine]
        } ?: return
        bridge.dispose()
    }

    override fun onHostSessionAttached(context: WebViewHostPluginContext) {
        withLock {
            activeContextsByWebView[context.webViewId] = context
        }
        ensureServiceWorkerModuleRegistered()
    }

    override fun onHostSessionDetached(context: WebViewHostPluginContext) {
        withLock {
            if (activeContextsByWebView[context.webViewId] === context) {
                activeContextsByWebView.remove(context.webViewId)
            }
        }
    }

    internal fun onHostServiceWorkerStarted(context: ServiceWorkerModuleContext) {
        withLock {
            activeModuleContext = context
        }
    }

    internal fun onHostServiceWorkerStopped() {
        withLock {
            activeModuleContext = null
        }
    }

    internal fun onHostServiceWorkerWake() {
        val contexts = withLock { activeContextsByWebView.values.toList() }
        for (ctx in contexts) {
            ctx.emitWorkerPluginEvent(PLUGIN_ID, EVT_PERIODIC_WAKE, null)
        }
    }

    fun activeRegistrationCount(origin: String): Int = withLock {
        registrationsByOrigin[origin]?.size ?: 0
    }

    fun isHostModuleRegistered(): Boolean =
        WebViewServiceWorkerModule.MODULE_ID in ServiceWorkerModuleRegistry.registeredModuleIds()

    private fun ensureServiceWorkerModuleRegistered() {
        if (!ServiceWorkerExtension.isSupported) return
        val shouldRegister = withLock {
            if (!moduleRegistered || !isHostModuleRegistered()) {
                moduleRegistered = true
                true
            } else {
                false
            }
        }
        if (shouldRegister) {
            ServiceWorkerModuleRegistry.registerFactory(WebViewServiceWorkerModule.MODULE_ID) {
                WebViewServiceWorkerModule(this)
            }
        }
    }

    override fun handleHostPluginRequest(
        requestId: String,
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue? = when (requestId) {
        CMD_SW_REGISTER -> handleSwRegister(payload, context)
        CMD_SW_UNREGISTER -> handleSwUnregister(payload, context)
        CMD_SW_UPDATE_STATE -> handleSwUpdateState(payload, context)
        CMD_SW_GET_REGISTRATION -> handleSwGetRegistration(payload, context)
        CMD_SW_GET_REGISTRATIONS -> handleSwGetRegistrations(payload, context)
        CMD_SW_SHOW_NOTIFICATION -> handleSwShowNotification(payload, context)
        CMD_CACHE_OPEN -> handleCacheOpen(payload, context)
        CMD_CACHE_HAS -> handleCacheHas(payload, context)
        CMD_CACHE_DELETE -> handleCacheDelete(payload, context)
        CMD_CACHE_KEYS -> handleCacheKeys(payload, context)
        CMD_CACHE_PUT -> handleCachePut(payload, context)
        CMD_CACHE_MATCH -> handleCacheMatch(payload, context)
        CMD_CACHE_MATCH_ALL -> handleCacheMatchAll(payload, context)
        CMD_CACHE_DELETE_ENTRY -> handleCacheDeleteEntry(payload, context)
        CMD_CACHE_ENTRY_KEYS -> handleCacheEntryKeys(payload, context)
        else -> null
    }

    private fun handleSwRegister(payload: BinaryValue?, context: WebViewHostPluginContext): BinaryValue {
        val origin = payload?.get("origin")?.asString()?.takeIf { it.isNotBlank() } ?: "null"
        val scope = payload?.get("scope")?.asString()?.takeIf { it.isNotBlank() }
            ?: return BinaryValue.Null
        val scriptURL = payload["scriptURL"]?.asString()?.takeIf { it.isNotBlank() }
            ?: return BinaryValue.Null
        val state = payload["state"]?.asString()?.takeIf { it.isNotBlank() } ?: "installing"
        val updateViaCache = payload["updateViaCache"]?.asString()?.takeIf { it.isNotBlank() } ?: "imports"
        val persist = context.config.domStorageEnabled

        val record = withLock {
            ensureRegistrationsLoadedLocked(origin, persist)
            val map = registrationsByOrigin.getOrPut(origin) { LinkedHashMap() }
            val rec = HostRegistrationRecord(
                origin = origin,
                scope = scope,
                scriptURL = scriptURL,
                state = state,
                updateViaCache = updateViaCache
            )
            map[scope] = rec
            persistRegistrationsLocked(origin, persist)
            rec
        }
        return encodeRegistration(record)
    }

    private fun handleSwUnregister(payload: BinaryValue?, context: WebViewHostPluginContext): BinaryValue {
        val origin = payload?.get("origin")?.asString()?.takeIf { it.isNotBlank() } ?: "null"
        val scope = payload?.get("scope")?.asString()?.takeIf { it.isNotBlank() } ?: return BinaryValue.ofBoolean(false)
        val persist = context.config.domStorageEnabled
        val removed = withLock {
            ensureRegistrationsLoadedLocked(origin, persist)
            val ok = registrationsByOrigin[origin]?.remove(scope) != null
            if (ok) {
                persistRegistrationsLocked(origin, persist)
            }
            ok
        }
        return BinaryValue.ofBoolean(removed)
    }

    private fun handleSwUpdateState(payload: BinaryValue?, context: WebViewHostPluginContext): BinaryValue {
        val origin = payload?.get("origin")?.asString()?.takeIf { it.isNotBlank() } ?: "null"
        val scope = payload?.get("scope")?.asString()?.takeIf { it.isNotBlank() } ?: return BinaryValue.ofBoolean(false)
        val state = payload["state"]?.asString()?.takeIf { it.isNotBlank() } ?: return BinaryValue.ofBoolean(false)
        val persist = context.config.domStorageEnabled
        val updated = withLock {
            ensureRegistrationsLoadedLocked(origin, persist)
            val rec = registrationsByOrigin[origin]?.get(scope) ?: return@withLock false
            rec.state = state
            persistRegistrationsLocked(origin, persist)
            true
        }
        return BinaryValue.ofBoolean(updated)
    }

    private fun handleSwGetRegistration(payload: BinaryValue?, context: WebViewHostPluginContext): BinaryValue {
        val origin = payload?.get("origin")?.asString()?.takeIf { it.isNotBlank() } ?: "null"
        val clientUrl = payload?.get("clientURL")?.asString().orEmpty()
        val persist = context.config.domStorageEnabled
        val match = withLock {
            ensureRegistrationsLoadedLocked(origin, persist)
            val map = registrationsByOrigin[origin] ?: return@withLock null
            if (clientUrl.isEmpty()) {
                map.values.firstOrNull()
            } else {
                map.values
                    .filter { clientUrl.startsWith(it.scope) }
                    .maxByOrNull { it.scope.length }
            }
        } ?: return BinaryValue.Null
        return encodeRegistration(match)
    }

    private fun handleSwGetRegistrations(payload: BinaryValue?, context: WebViewHostPluginContext): BinaryValue {
        val origin = payload?.get("origin")?.asString()?.takeIf { it.isNotBlank() } ?: "null"
        val persist = context.config.domStorageEnabled
        val list = withLock {
            ensureRegistrationsLoadedLocked(origin, persist)
            registrationsByOrigin[origin]?.values?.map { encodeRegistration(it) } ?: emptyList()
        }
        return BinaryValue.ofArray(list)
    }

    private fun handleSwShowNotification(
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue {
        val notifPlugin = WebViewFeaturePluginRegistry.find(NOTIFICATIONS_PLUGIN_ID)
            ?: return BinaryValue.ofObject(
                linkedMapOf(
                    "ok" to BinaryValue.ofBoolean(false),
                    "error" to BinaryValue.ofString("Notifications WebView plugin is not enabled")
                )
            )
        return notifPlugin.handleHostPluginRequest("show", payload, context)
            ?: BinaryValue.ofObject(
                linkedMapOf(
                    "ok" to BinaryValue.ofBoolean(false),
                    "error" to BinaryValue.ofString("Notification show request rejected")
                )
            )
    }

    private fun handleCacheOpen(payload: BinaryValue?, context: WebViewHostPluginContext): BinaryValue {
        val origin = payload?.get("origin")?.asString()?.takeIf { it.isNotBlank() } ?: "null"
        val cacheName = payload?.get("cacheName")?.asString() ?: return BinaryValue.ofBoolean(false)
        val persist = context.config.domStorageEnabled
        withLock {
            ensureCachesLoadedLocked(origin, persist)
            val originCaches = cachesByOrigin.getOrPut(origin) { LinkedHashMap() }
            if (!originCaches.containsKey(cacheName)) {
                originCaches[cacheName] = LinkedHashMap()
                persistCachesLocked(origin, persist)
            }
        }
        return BinaryValue.ofBoolean(true)
    }

    private fun handleCacheHas(payload: BinaryValue?, context: WebViewHostPluginContext): BinaryValue {
        val origin = payload?.get("origin")?.asString()?.takeIf { it.isNotBlank() } ?: "null"
        val cacheName = payload?.get("cacheName")?.asString() ?: return BinaryValue.ofBoolean(false)
        val persist = context.config.domStorageEnabled
        val exists = withLock {
            ensureCachesLoadedLocked(origin, persist)
            cachesByOrigin[origin]?.containsKey(cacheName) == true
        }
        return BinaryValue.ofBoolean(exists)
    }

    private fun handleCacheDelete(payload: BinaryValue?, context: WebViewHostPluginContext): BinaryValue {
        val origin = payload?.get("origin")?.asString()?.takeIf { it.isNotBlank() } ?: "null"
        val cacheName = payload?.get("cacheName")?.asString() ?: return BinaryValue.ofBoolean(false)
        val persist = context.config.domStorageEnabled
        val removed = withLock {
            ensureCachesLoadedLocked(origin, persist)
            val ok = cachesByOrigin[origin]?.remove(cacheName) != null
            if (ok) {
                persistCachesLocked(origin, persist)
            }
            ok
        }
        return BinaryValue.ofBoolean(removed)
    }

    private fun handleCacheKeys(payload: BinaryValue?, context: WebViewHostPluginContext): BinaryValue {
        val origin = payload?.get("origin")?.asString()?.takeIf { it.isNotBlank() } ?: "null"
        val persist = context.config.domStorageEnabled
        val keys = withLock {
            ensureCachesLoadedLocked(origin, persist)
            cachesByOrigin[origin]?.keys?.map { BinaryValue.ofString(it) } ?: emptyList()
        }
        return BinaryValue.ofArray(keys)
    }

    private fun handleCachePut(payload: BinaryValue?, context: WebViewHostPluginContext): BinaryValue {
        val origin = payload?.get("origin")?.asString()?.takeIf { it.isNotBlank() } ?: "null"
        val cacheName = payload?.get("cacheName")?.asString() ?: return BinaryValue.ofBoolean(false)
        val url = payload["url"]?.asString()?.takeIf { it.isNotBlank() } ?: return BinaryValue.ofBoolean(false)
        val method = payload["method"]?.asString()?.uppercase()?.ifBlank { "GET" } ?: "GET"
        val status = payload["status"]?.asInt() ?: 200
        val statusText = payload["statusText"]?.asString() ?: "OK"
        val headers = LinkedHashMap<String, String>()
        payload["headers"]?.mapEntries?.forEach { (k, v) ->
            v.asString()?.let { headers[k.lowercase()] = it }
        }
        val body = payload["body"]?.asBytes() ?: ByteArray(0)
        val persist = context.config.domStorageEnabled
        withLock {
            ensureCachesLoadedLocked(origin, persist)
            val cache = cachesByOrigin.getOrPut(origin) { LinkedHashMap() }
                .getOrPut(cacheName) { LinkedHashMap() }
            cache[CachedEntryKey(url = url, method = method)] = CachedEntryRecord(
                url = url,
                method = method,
                status = status,
                statusText = statusText,
                headers = headers,
                body = body
            )
            persistCachesLocked(origin, persist)
        }
        return BinaryValue.ofBoolean(true)
    }

    private fun handleCacheMatch(payload: BinaryValue?, context: WebViewHostPluginContext): BinaryValue {
        val origin = payload?.get("origin")?.asString()?.takeIf { it.isNotBlank() } ?: "null"
        val cacheName = payload?.get("cacheName")?.asString()?.takeIf { it.isNotEmpty() }
        val url = payload?.get("url")?.asString()?.takeIf { it.isNotBlank() } ?: return BinaryValue.Null
        val method = payload["method"]?.asString()?.uppercase()?.ifBlank { "GET" } ?: "GET"
        val ignoreSearch = payload["ignoreSearch"]?.asBoolean(false) == true
        val ignoreMethod = payload["ignoreMethod"]?.asBoolean(false) == true
        val persist = context.config.domStorageEnabled

        val matched = withLock {
            ensureCachesLoadedLocked(origin, persist)
            val originCaches = cachesByOrigin[origin] ?: return@withLock null
            val targetCaches = if (cacheName != null) {
                listOfNotNull(originCaches[cacheName])
            } else {
                originCaches.values.toList()
            }
            for (cache in targetCaches) {
                val found = cache.entries.firstOrNull { (k, _) ->
                    matchesCacheKey(k, url, method, ignoreSearch, ignoreMethod)
                }?.value
                if (found != null) return@withLock found
            }
            null
        } ?: return BinaryValue.Null
        return encodeCachedResponse(matched)
    }

    private fun handleCacheMatchAll(payload: BinaryValue?, context: WebViewHostPluginContext): BinaryValue {
        val origin = payload?.get("origin")?.asString()?.takeIf { it.isNotBlank() } ?: "null"
        val cacheName = payload?.get("cacheName")?.asString() ?: return BinaryValue.ofArray(emptyList())
        val url = payload["url"]?.asString()
        val method = payload["method"]?.asString()?.uppercase()?.ifBlank { "GET" } ?: "GET"
        val ignoreSearch = payload["ignoreSearch"]?.asBoolean(false) == true
        val ignoreMethod = payload["ignoreMethod"]?.asBoolean(false) == true
        val persist = context.config.domStorageEnabled

        val items = withLock {
            ensureCachesLoadedLocked(origin, persist)
            val cache = cachesByOrigin[origin]?.get(cacheName) ?: return@withLock emptyList()
            cache.entries
                .filter { (k, _) ->
                    url.isNullOrBlank() || matchesCacheKey(k, url, method, ignoreSearch, ignoreMethod)
                }
                .map { encodeCachedResponse(it.value) }
        }
        return BinaryValue.ofArray(items)
    }

    private fun handleCacheDeleteEntry(payload: BinaryValue?, context: WebViewHostPluginContext): BinaryValue {
        val origin = payload?.get("origin")?.asString()?.takeIf { it.isNotBlank() } ?: "null"
        val cacheName = payload?.get("cacheName")?.asString() ?: return BinaryValue.ofBoolean(false)
        val url = payload["url"]?.asString()?.takeIf { it.isNotBlank() } ?: return BinaryValue.ofBoolean(false)
        val method = payload["method"]?.asString()?.uppercase()?.ifBlank { "GET" } ?: "GET"
        val ignoreSearch = payload["ignoreSearch"]?.asBoolean(false) == true
        val ignoreMethod = payload["ignoreMethod"]?.asBoolean(false) == true
        val persist = context.config.domStorageEnabled

        val removed = withLock {
            ensureCachesLoadedLocked(origin, persist)
            val cache = cachesByOrigin[origin]?.get(cacheName) ?: return@withLock false
            val toRemove = cache.keys.filter { k ->
                matchesCacheKey(k, url, method, ignoreSearch, ignoreMethod)
            }
            for (k in toRemove) {
                cache.remove(k)
            }
            if (toRemove.isNotEmpty()) {
                persistCachesLocked(origin, persist)
            }
            toRemove.isNotEmpty()
        }
        return BinaryValue.ofBoolean(removed)
    }

    private fun handleCacheEntryKeys(payload: BinaryValue?, context: WebViewHostPluginContext): BinaryValue {
        val origin = payload?.get("origin")?.asString()?.takeIf { it.isNotBlank() } ?: "null"
        val cacheName = payload?.get("cacheName")?.asString() ?: return BinaryValue.ofArray(emptyList())
        val url = payload["url"]?.asString()
        val method = payload["method"]?.asString()?.uppercase()?.ifBlank { "GET" } ?: "GET"
        val ignoreSearch = payload["ignoreSearch"]?.asBoolean(false) == true
        val ignoreMethod = payload["ignoreMethod"]?.asBoolean(false) == true
        val persist = context.config.domStorageEnabled

        val entries = withLock {
            ensureCachesLoadedLocked(origin, persist)
            val cache = cachesByOrigin[origin]?.get(cacheName) ?: return@withLock emptyList()
            cache.values
                .filter { rec ->
                    url.isNullOrBlank() || matchesCacheKey(
                        CachedEntryKey(rec.url, rec.method),
                        url,
                        method,
                        ignoreSearch,
                        ignoreMethod
                    )
                }
                .map { rec ->
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "url" to BinaryValue.ofString(rec.url),
                            "method" to BinaryValue.ofString(rec.method)
                        )
                    )
                }
        }
        return BinaryValue.ofArray(entries)
    }

    internal fun clearOriginPersistence(origin: String) {
        withLock {
            registrationsByOrigin.remove(origin)
            cachesByOrigin.remove(origin)
            loadedRegistrationOrigins.remove(origin)
            loadedCacheOrigins.remove(origin)
            deleteFileIfExists(registrationsFilePath(origin))
            deleteFileIfExists(cachesFilePath(origin))
        }
    }

    private fun serviceWorkerOriginDir(origin: String): String {
        val originDir = persistence.originDirectoryPath(origin)
        val sep = if (originDir.contains('\\')) '\\' else '/'
        return "${originDir.trimEnd('/', '\\')}$sep$SW_SUBDIR"
    }

    private fun registrationsFilePath(origin: String): String {
        val dir = serviceWorkerOriginDir(origin)
        val sep = if (dir.contains('\\')) '\\' else '/'
        return "$dir${sep}registrations.btf1"
    }

    private fun cachesFilePath(origin: String): String {
        val dir = serviceWorkerOriginDir(origin)
        val sep = if (dir.contains('\\')) '\\' else '/'
        return "$dir${sep}caches.btf1"
    }

    private fun ensureRegistrationsLoadedLocked(origin: String, storageEnabled: Boolean) {
        if (!storageEnabled || origin in loadedRegistrationOrigins) return
        loadedRegistrationOrigins.add(origin)
        val bytes = readBytesIfExists(registrationsFilePath(origin)) ?: return
        val root = BinaryJson.decodeBtf1OrNull(bytes) ?: return
        val entries = root["registrations"]?.arrayElements ?: return
        val target = registrationsByOrigin.getOrPut(origin) { LinkedHashMap() }
        for (item in entries) {
            val scope = item["scope"]?.asString()?.takeIf { it.isNotBlank() } ?: continue
            val scriptURL = item["scriptURL"]?.asString()?.takeIf { it.isNotBlank() } ?: continue
            val recOrigin = item["origin"]?.asString()?.takeIf { it.isNotBlank() } ?: origin
            val state = item["state"]?.asString()?.takeIf { it.isNotBlank() } ?: "activated"
            val updateViaCache = item["updateViaCache"]?.asString()?.takeIf { it.isNotBlank() } ?: "imports"
            if (!target.containsKey(scope)) {
                target[scope] = HostRegistrationRecord(
                    origin = recOrigin,
                    scope = scope,
                    scriptURL = scriptURL,
                    state = state,
                    updateViaCache = updateViaCache
                )
            }
        }
    }

    private fun persistRegistrationsLocked(origin: String, storageEnabled: Boolean) {
        if (!storageEnabled) return
        val map = registrationsByOrigin[origin]
        val filePath = registrationsFilePath(origin)
        if (map.isNullOrEmpty()) {
            deleteFileIfExists(filePath)
            return
        }
        val dir = serviceWorkerOriginDir(origin)
        if (!ensureDirExists(dir)) return
        val envelope = BinaryValue.ofObject(
            linkedMapOf(
                "formatVersion" to BinaryValue.ofInt(1),
                "origin" to BinaryValue.ofString(origin),
                "registrations" to BinaryValue.ofArray(map.values.map { encodeRegistration(it) })
            )
        )
        writeAtomicBytes(filePath, BinaryJson.encodeBtf1Value(envelope))
    }

    private fun ensureCachesLoadedLocked(origin: String, storageEnabled: Boolean) {
        if (!storageEnabled || origin in loadedCacheOrigins) return
        loadedCacheOrigins.add(origin)
        val bytes = readBytesIfExists(cachesFilePath(origin)) ?: return
        val root = BinaryJson.decodeBtf1OrNull(bytes) ?: return
        val cachesMapBv = root["caches"] ?: return
        if (!cachesMapBv.isMap && !cachesMapBv.isObject) return
        val targetOrigin = cachesByOrigin.getOrPut(origin) { LinkedHashMap() }
        for ((cacheName, entriesBv) in cachesMapBv.mapEntries) {
            val cacheEntries = targetOrigin.getOrPut(cacheName) { LinkedHashMap() }
            for (item in entriesBv.arrayElements) {
                val url = item["url"]?.asString()?.takeIf { it.isNotBlank() } ?: continue
                val method = item["method"]?.asString()?.uppercase()?.ifBlank { "GET" } ?: "GET"
                val status = item["status"]?.asInt() ?: 200
                val statusText = item["statusText"]?.asString() ?: "OK"
                val headers = LinkedHashMap<String, String>()
                item["headers"]?.mapEntries?.forEach { (hk, hv) ->
                    hv.asString()?.let { headers[hk.lowercase()] = it }
                }
                val body = item["body"]?.asBytes() ?: ByteArray(0)
                val key = CachedEntryKey(url = url, method = method)
                if (!cacheEntries.containsKey(key)) {
                    cacheEntries[key] = CachedEntryRecord(
                        url = url,
                        method = method,
                        status = status,
                        statusText = statusText,
                        headers = headers,
                        body = body
                    )
                }
            }
        }
    }

    private fun persistCachesLocked(origin: String, storageEnabled: Boolean) {
        if (!storageEnabled) return
        val originCaches = cachesByOrigin[origin]
        val filePath = cachesFilePath(origin)
        if (originCaches.isNullOrEmpty()) {
            deleteFileIfExists(filePath)
            return
        }
        val dir = serviceWorkerOriginDir(origin)
        if (!ensureDirExists(dir)) return
        val cachesBv = LinkedHashMap<String, BinaryValue>(originCaches.size)
        for ((cacheName, entries) in originCaches) {
            cachesBv[cacheName] = BinaryValue.ofArray(
                entries.values.map { rec ->
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "url" to BinaryValue.ofString(rec.url),
                            "method" to BinaryValue.ofString(rec.method),
                            "status" to BinaryValue.ofInt(rec.status),
                            "statusText" to BinaryValue.ofString(rec.statusText),
                            "headers" to BinaryValue.ofObject(rec.headers.mapValues { BinaryValue.ofString(it.value) }),
                            "body" to BinaryValue.ofBytes(rec.body)
                        )
                    )
                }
            )
        }
        val envelope = BinaryValue.ofObject(
            linkedMapOf(
                "formatVersion" to BinaryValue.ofInt(1),
                "origin" to BinaryValue.ofString(origin),
                "caches" to BinaryValue.ofMap(cachesBv)
            )
        )
        writeAtomicBytes(filePath, BinaryJson.encodeBtf1Value(envelope))
    }

    private fun ensureDirExists(dir: String): Boolean = try {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        if (!KNode.fs.existsSync(dir)) {
            KNode.fs.mkdirSync(dir, KNodeFsMkdirOptions(recursive = true))
        }
        true
    } catch (_: KNodeSystemException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }

    private fun readBytesIfExists(path: String): ByteArray? = try {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        if (!KNode.fs.existsSync(path)) null else KNode.fs.readFileSync(path).toByteArray()
    } catch (_: KNodeSystemException) {
        null
    }

    private fun writeAtomicBytes(targetPath: String, bytes: ByteArray): Boolean {
        val seq = tmpWriteSeq++
        val tmpPath = "$targetPath.$seq.tmp"
        return try {
            SystemKNodeBootstrap.ensureDefaultModulesRegistered()
            KNode.fs.writeFileSync(tmpPath, KNodeBuffer.wrap(bytes))
            KNode.fs.renameSync(tmpPath, targetPath)
            true
        } catch (_: KNodeSystemException) {
            deleteFileIfExists(tmpPath)
            false
        }
    }

    private fun deleteFileIfExists(path: String): Boolean = try {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        if (KNode.fs.existsSync(path)) {
            KNode.fs.unlinkSync(path)
            true
        } else {
            false
        }
    } catch (_: KNodeSystemException) {
        false
    }

    private fun matchesCacheKey(
        entry: CachedEntryKey,
        queryUrl: String,
        queryMethod: String,
        ignoreSearch: Boolean,
        ignoreMethod: Boolean
    ): Boolean {
        if (!ignoreMethod && !entry.method.equals(queryMethod, ignoreCase = true)) {
            return false
        }
        val a = if (ignoreSearch) entry.url.substringBefore('?') else entry.url
        val b = if (ignoreSearch) queryUrl.substringBefore('?') else queryUrl
        return a == b
    }

    private fun encodeRegistration(rec: HostRegistrationRecord): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "origin" to BinaryValue.ofString(rec.origin),
            "scope" to BinaryValue.ofString(rec.scope),
            "scriptURL" to BinaryValue.ofString(rec.scriptURL),
            "state" to BinaryValue.ofString(rec.state),
            "updateViaCache" to BinaryValue.ofString(rec.updateViaCache)
        )
    )

    private fun encodeCachedResponse(rec: CachedEntryRecord): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "url" to BinaryValue.ofString(rec.url),
            "status" to BinaryValue.ofInt(rec.status),
            "statusText" to BinaryValue.ofString(rec.statusText),
            "headers" to BinaryValue.ofObject(rec.headers.mapValues { BinaryValue.ofString(it.value) }),
            "body" to BinaryValue.ofBytes(rec.body)
        )
    )

    companion object {
        const val PLUGIN_ID: String = "genericui.serviceworker"
        private const val NOTIFICATIONS_PLUGIN_ID: String = "genericui.notifications"
        private const val SW_SUBDIR: String = "serviceworker"

        const val CMD_SW_REGISTER: String = "sw.register"
        const val CMD_SW_UNREGISTER: String = "sw.unregister"
        const val CMD_SW_UPDATE_STATE: String = "sw.updateState"
        const val CMD_SW_GET_REGISTRATION: String = "sw.getRegistration"
        const val CMD_SW_GET_REGISTRATIONS: String = "sw.getRegistrations"
        const val CMD_SW_SHOW_NOTIFICATION: String = "sw.showNotification"

        const val CMD_CACHE_OPEN: String = "cache.open"
        const val CMD_CACHE_HAS: String = "cache.has"
        const val CMD_CACHE_DELETE: String = "cache.delete"
        const val CMD_CACHE_KEYS: String = "cache.keys"
        const val CMD_CACHE_PUT: String = "cache.put"
        const val CMD_CACHE_MATCH: String = "cache.match"
        const val CMD_CACHE_MATCH_ALL: String = "cache.matchAll"
        const val CMD_CACHE_DELETE_ENTRY: String = "cache.deleteEntry"
        const val CMD_CACHE_ENTRY_KEYS: String = "cache.entryKeys"

        const val EVT_PERIODIC_WAKE: String = "periodicWake"
    }
}
