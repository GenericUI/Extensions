@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.serviceworker.webview

import com.nexustools.genericui.ext.serviceworker.ServiceWorkerExtension
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerModuleContext
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerModuleRegistry
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePlugin
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.codecs.BinaryValue
import kotlin.concurrent.atomics.AtomicInt

/**
 * [WebViewFeaturePlugin] (`genericui.serviceworker`) managing origin-scoped W3C Service Worker
 * registrations, `CacheStorage` / `Cache` persistence, [WebViewServiceWorkerModule] integration,
 * and worker-side `navigator.serviceWorker` / `window.caches` NJS bindings.
 */
class ServiceWorkerWebViewFeaturePlugin : WebViewFeaturePlugin {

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

    private val lock = AtomicInt(0)
    private val activeContextsByWebView = LinkedHashMap<String, WebViewHostPluginContext>()
    private val registrationsByOrigin = LinkedHashMap<String, LinkedHashMap<String, HostRegistrationRecord>>()
    private val cachesByOrigin = LinkedHashMap<String, LinkedHashMap<String, LinkedHashMap<CachedEntryKey, CachedEntryRecord>>>()
    private val bridgesByEngine = LinkedHashMap<WebAlienDocumentEngine, NjsServiceWorkerBridge>()
    private val bridgesByRuntime = LinkedHashMap<WebViewWorkerRuntime, NjsServiceWorkerBridge>()
    private var moduleRegistered = false
    private var activeModuleContext: ServiceWorkerModuleContext? = null

    private inline fun <T> withLock(block: () -> T): T {
        while (!lock.compareAndSet(0, 1)) {
            // Brief spin protecting host registration & cache tables across IPC threads.
        }
        return try {
            block()
        } finally {
            lock.store(0)
        }
    }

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
        CMD_SW_REGISTER -> handleSwRegister(payload)
        CMD_SW_UNREGISTER -> handleSwUnregister(payload)
        CMD_SW_UPDATE_STATE -> handleSwUpdateState(payload)
        CMD_SW_GET_REGISTRATION -> handleSwGetRegistration(payload)
        CMD_SW_GET_REGISTRATIONS -> handleSwGetRegistrations(payload)
        CMD_SW_SHOW_NOTIFICATION -> handleSwShowNotification(payload, context)
        CMD_CACHE_OPEN -> handleCacheOpen(payload)
        CMD_CACHE_HAS -> handleCacheHas(payload)
        CMD_CACHE_DELETE -> handleCacheDelete(payload)
        CMD_CACHE_KEYS -> handleCacheKeys(payload)
        CMD_CACHE_PUT -> handleCachePut(payload)
        CMD_CACHE_MATCH -> handleCacheMatch(payload)
        CMD_CACHE_MATCH_ALL -> handleCacheMatchAll(payload)
        CMD_CACHE_DELETE_ENTRY -> handleCacheDeleteEntry(payload)
        CMD_CACHE_ENTRY_KEYS -> handleCacheEntryKeys(payload)
        else -> null
    }

    private fun handleSwRegister(payload: BinaryValue?): BinaryValue {
        val origin = payload?.get("origin")?.asString()?.takeIf { it.isNotBlank() } ?: "null"
        val scope = payload?.get("scope")?.asString()?.takeIf { it.isNotBlank() }
            ?: return BinaryValue.Null
        val scriptURL = payload["scriptURL"]?.asString()?.takeIf { it.isNotBlank() }
            ?: return BinaryValue.Null
        val state = payload["state"]?.asString()?.takeIf { it.isNotBlank() } ?: "installing"
        val updateViaCache = payload["updateViaCache"]?.asString()?.takeIf { it.isNotBlank() } ?: "imports"

        val record = withLock {
            val map = registrationsByOrigin.getOrPut(origin) { LinkedHashMap() }
            val rec = HostRegistrationRecord(
                origin = origin,
                scope = scope,
                scriptURL = scriptURL,
                state = state,
                updateViaCache = updateViaCache
            )
            map[scope] = rec
            rec
        }
        return encodeRegistration(record)
    }

    private fun handleSwUnregister(payload: BinaryValue?): BinaryValue {
        val origin = payload?.get("origin")?.asString()?.takeIf { it.isNotBlank() } ?: "null"
        val scope = payload?.get("scope")?.asString()?.takeIf { it.isNotBlank() } ?: return BinaryValue.ofBoolean(false)
        val removed = withLock {
            registrationsByOrigin[origin]?.remove(scope) != null
        }
        return BinaryValue.ofBoolean(removed)
    }

    private fun handleSwUpdateState(payload: BinaryValue?): BinaryValue {
        val origin = payload?.get("origin")?.asString()?.takeIf { it.isNotBlank() } ?: "null"
        val scope = payload?.get("scope")?.asString()?.takeIf { it.isNotBlank() } ?: return BinaryValue.ofBoolean(false)
        val state = payload["state"]?.asString()?.takeIf { it.isNotBlank() } ?: return BinaryValue.ofBoolean(false)
        val updated = withLock {
            val rec = registrationsByOrigin[origin]?.get(scope) ?: return@withLock false
            rec.state = state
            true
        }
        return BinaryValue.ofBoolean(updated)
    }

    private fun handleSwGetRegistration(payload: BinaryValue?): BinaryValue {
        val origin = payload?.get("origin")?.asString()?.takeIf { it.isNotBlank() } ?: "null"
        val clientUrl = payload?.get("clientURL")?.asString().orEmpty()
        val match = withLock {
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

    private fun handleSwGetRegistrations(payload: BinaryValue?): BinaryValue {
        val origin = payload?.get("origin")?.asString()?.takeIf { it.isNotBlank() } ?: "null"
        val list = withLock {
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

    private fun handleCacheOpen(payload: BinaryValue?): BinaryValue {
        val origin = payload?.get("origin")?.asString()?.takeIf { it.isNotBlank() } ?: "null"
        val cacheName = payload?.get("cacheName")?.asString() ?: return BinaryValue.ofBoolean(false)
        withLock {
            cachesByOrigin.getOrPut(origin) { LinkedHashMap() }
                .getOrPut(cacheName) { LinkedHashMap() }
        }
        return BinaryValue.ofBoolean(true)
    }

    private fun handleCacheHas(payload: BinaryValue?): BinaryValue {
        val origin = payload?.get("origin")?.asString()?.takeIf { it.isNotBlank() } ?: "null"
        val cacheName = payload?.get("cacheName")?.asString() ?: return BinaryValue.ofBoolean(false)
        val exists = withLock {
            cachesByOrigin[origin]?.containsKey(cacheName) == true
        }
        return BinaryValue.ofBoolean(exists)
    }

    private fun handleCacheDelete(payload: BinaryValue?): BinaryValue {
        val origin = payload?.get("origin")?.asString()?.takeIf { it.isNotBlank() } ?: "null"
        val cacheName = payload?.get("cacheName")?.asString() ?: return BinaryValue.ofBoolean(false)
        val removed = withLock {
            cachesByOrigin[origin]?.remove(cacheName) != null
        }
        return BinaryValue.ofBoolean(removed)
    }

    private fun handleCacheKeys(payload: BinaryValue?): BinaryValue {
        val origin = payload?.get("origin")?.asString()?.takeIf { it.isNotBlank() } ?: "null"
        val keys = withLock {
            cachesByOrigin[origin]?.keys?.map { BinaryValue.ofString(it) } ?: emptyList()
        }
        return BinaryValue.ofArray(keys)
    }

    private fun handleCachePut(payload: BinaryValue?): BinaryValue {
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
        withLock {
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
        }
        return BinaryValue.ofBoolean(true)
    }

    private fun handleCacheMatch(payload: BinaryValue?): BinaryValue {
        val origin = payload?.get("origin")?.asString()?.takeIf { it.isNotBlank() } ?: "null"
        val cacheName = payload?.get("cacheName")?.asString()?.takeIf { it.isNotEmpty() }
        val url = payload?.get("url")?.asString()?.takeIf { it.isNotBlank() } ?: return BinaryValue.Null
        val method = payload["method"]?.asString()?.uppercase()?.ifBlank { "GET" } ?: "GET"
        val ignoreSearch = payload["ignoreSearch"]?.asBoolean(false) == true
        val ignoreMethod = payload["ignoreMethod"]?.asBoolean(false) == true

        val matched = withLock {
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

    private fun handleCacheMatchAll(payload: BinaryValue?): BinaryValue {
        val origin = payload?.get("origin")?.asString()?.takeIf { it.isNotBlank() } ?: "null"
        val cacheName = payload?.get("cacheName")?.asString() ?: return BinaryValue.ofArray(emptyList())
        val url = payload["url"]?.asString()
        val method = payload["method"]?.asString()?.uppercase()?.ifBlank { "GET" } ?: "GET"
        val ignoreSearch = payload["ignoreSearch"]?.asBoolean(false) == true
        val ignoreMethod = payload["ignoreMethod"]?.asBoolean(false) == true

        val items = withLock {
            val cache = cachesByOrigin[origin]?.get(cacheName) ?: return@withLock emptyList()
            cache.entries
                .filter { (k, _) ->
                    url.isNullOrBlank() || matchesCacheKey(k, url, method, ignoreSearch, ignoreMethod)
                }
                .map { encodeCachedResponse(it.value) }
        }
        return BinaryValue.ofArray(items)
    }

    private fun handleCacheDeleteEntry(payload: BinaryValue?): BinaryValue {
        val origin = payload?.get("origin")?.asString()?.takeIf { it.isNotBlank() } ?: "null"
        val cacheName = payload?.get("cacheName")?.asString() ?: return BinaryValue.ofBoolean(false)
        val url = payload["url"]?.asString()?.takeIf { it.isNotBlank() } ?: return BinaryValue.ofBoolean(false)
        val method = payload["method"]?.asString()?.uppercase()?.ifBlank { "GET" } ?: "GET"
        val ignoreSearch = payload["ignoreSearch"]?.asBoolean(false) == true
        val ignoreMethod = payload["ignoreMethod"]?.asBoolean(false) == true

        val removed = withLock {
            val cache = cachesByOrigin[origin]?.get(cacheName) ?: return@withLock false
            val toRemove = cache.keys.filter { k ->
                matchesCacheKey(k, url, method, ignoreSearch, ignoreMethod)
            }
            for (k in toRemove) {
                cache.remove(k)
            }
            toRemove.isNotEmpty()
        }
        return BinaryValue.ofBoolean(removed)
    }

    private fun handleCacheEntryKeys(payload: BinaryValue?): BinaryValue {
        val origin = payload?.get("origin")?.asString()?.takeIf { it.isNotBlank() } ?: "null"
        val cacheName = payload?.get("cacheName")?.asString() ?: return BinaryValue.ofArray(emptyList())
        val url = payload["url"]?.asString()
        val method = payload["method"]?.asString()?.uppercase()?.ifBlank { "GET" } ?: "GET"
        val ignoreSearch = payload["ignoreSearch"]?.asBoolean(false) == true
        val ignoreMethod = payload["ignoreMethod"]?.asBoolean(false) == true

        val entries = withLock {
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
