package com.nexustools.genericui.ext.webview.desktop.ipc

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.WebViewHttpCacheConfig
import com.nexustools.genericui.ext.webview.desktop.engine.WorkerPlatformServices
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewCoreFeaturePlugins
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.util.CacheDirectory

/**
 * Resolves Gradle-plugin extension registry properties (`webview.*`) and registered
 * [WebViewFeaturePlugin] capability defaults merged with instance-level [WebViewConfig]
 * overrides for launching and configuring isolated desktop worker processes.
 */
object WebViewRuntimeConfigResolver {
    const val KEY_DESKTOP_WORKER_BINARY_BASE_NAME: String = "webview.desktop.workerBinaryBaseName"
    const val KEY_SWING_WORKER_MAIN_CLASS: String = "webview.swing.workerMainClass"
    const val KEY_CAPABILITY_PREFIX: String = "webview.capability."

    const val KEY_CAP_CANVAS2D: String = "webview.capability.canvas2d"
    const val KEY_CAP_WEBGL: String = "webview.capability.webgl"
    const val KEY_CAP_MEDIA: String = "webview.capability.media"
    const val KEY_CAP_SVG: String = "webview.capability.svg"
    const val KEY_CAP_WEB_SOCKETS: String = "webview.capability.webSockets"
    const val KEY_CAP_NOTIFICATIONS: String = "webview.capability.notifications"
    const val KEY_CAP_STORAGE: String = "webview.capability.storage"
    const val KEY_CAP_SHADOW_DOM: String = "webview.capability.shadowDom"
    const val KEY_CAP_IFRAMES: String = "webview.capability.iframes"
    const val KEY_CAP_WORKERS: String = "webview.capability.workers"
    const val KEY_CAP_GAMEPAD: String = "webview.capability.gamepad"
    const val KEY_CAP_TEXT_TO_SPEECH: String = "webview.capability.text2Speech"
    const val KEY_CAP_SERVICE_WORKER: String = "webview.capability.serviceWorker"
    const val KEY_CAP_PUSH_NOTIFICATIONS: String = "webview.capability.pushNotifications"
    const val KEY_CAP_LOCATION: String = "webview.capability.location"
    const val KEY_CAP_BLUETOOTH: String = "webview.capability.bluetooth"
    const val KEY_CAP_USB: String = "webview.capability.usb"
    const val KEY_CAP_MEDIA_CAPTURE: String = "webview.capability.mediaCapture"
    const val KEY_CAP_SPEECH2TEXT: String = "webview.capability.speech2Text"
    const val KEY_CAP_WEBRTC: String = "webview.capability.webrtc"
    const val KEY_CAP_XR: String = "webview.capability.xr"
    const val KEY_CAP_WEBAUTHN: String = "webview.capability.webauthn"
    const val KEY_CAP_PAYMENTS: String = "webview.capability.payments"

    const val KEY_HTTP_CACHE_ENABLED: String = "webview.httpCache.enabled"
    const val KEY_HTTP_CACHE_SUBDIRECTORY: String = "webview.httpCache.subdirectory"
    const val KEY_HTTP_CACHE_MAX_TOTAL_BYTES: String = "webview.httpCache.maxTotalBytes"
    const val KEY_HTTP_CACHE_MAX_ENTRY_BYTES: String = "webview.httpCache.maxEntryBytes"
    const val KEY_HTTP_CACHE_MAX_ENTRIES: String = "webview.httpCache.maxEntries"
    const val KEY_HTTP_CACHE_HEURISTIC_FRESHNESS_PERCENT: String = "webview.httpCache.heuristicFreshnessPercent"
    const val KEY_HTTP_CACHE_MAX_HEURISTIC_FRESHNESS_SECONDS: String = "webview.httpCache.maxHeuristicFreshnessSeconds"
    const val KEY_HTTP_CACHE_STALE_WHILE_REVALIDATE: String = "webview.httpCache.staleWhileRevalidate"
    const val KEY_HTTP_CACHE_STALE_IF_ERROR: String = "webview.httpCache.staleIfError"

    const val DEFAULT_DESKTOP_WORKER_BINARY_BASE_NAME: String = "genericui-webview-process"
    const val DEFAULT_SWING_WORKER_MAIN_CLASS: String =
        "com.nexustools.genericui.ext.webview.desktop.process.WebViewWorkerMain"

    fun resolve(config: WebViewConfig): WebViewResolvedRuntimeConfig {
        WebViewCoreFeaturePlugins.ensureRegistered()
        val binaryBase = readStringProperty(
            key = KEY_DESKTOP_WORKER_BINARY_BASE_NAME,
            fallback = DEFAULT_DESKTOP_WORKER_BINARY_BASE_NAME
        )
        val swingMain = readStringProperty(
            key = KEY_SWING_WORKER_MAIN_CLASS,
            fallback = DEFAULT_SWING_WORKER_MAIN_CLASS
        )

        val defaultMap = LinkedHashMap(WebViewResolvedCapabilities.DEFAULT_FEATURES)
        for (plugin in WebViewFeaturePluginRegistry.all()) {
            val capKey = plugin.capabilityKey.trim()
            if (capKey.isNotEmpty() && !defaultMap.containsKey(capKey)) {
                defaultMap[capKey] = plugin.defaultEnabled
            }
        }
        for (overrideKey in config.capabilities.featureFlags.keys) {
            if (overrideKey.isNotBlank() && !defaultMap.containsKey(overrideKey)) {
                defaultMap[overrideKey] = false
            }
        }

        val resolvedMap = LinkedHashMap<String, Boolean>(defaultMap.size)
        for ((capKey, fallbackDefault) in defaultMap) {
            val registryFallback = findPluginDefault(capKey) ?: fallbackDefault
            val resolvedFlag = resolveCapability(
                overrideValue = config.capabilities[capKey],
                capabilityKey = capKey,
                defaultValue = registryFallback
            )
            resolvedMap[capKey] = if (capKey == WebViewCapabilities.FEATURE_STORAGE) {
                config.domStorageEnabled && resolvedFlag
            } else {
                resolvedFlag
            }
        }

        val resolvedHttpCache = resolveHttpCacheConfig(config.httpCache)
        val cacheDirPath = if (resolvedHttpCache.enabled) {
            val appName = GenericUI.applicationName.ifBlank { "genericui-webview" }
            val cacheDir = CacheDirectory(appName = appName, subdirectory = resolvedHttpCache.subdirectory)
            val resolvedPath = cacheDir.directoryPath
            if (resolvedPath.isNotBlank() && !resolvedPath.contains("://")) {
                resolvedPath
            } else {
                WorkerPlatformServices.createCacheDirectory(appName, resolvedHttpCache.subdirectory).directoryPath
            }
        } else {
            ""
        }

        return WebViewResolvedRuntimeConfig(
            workerBinaryBaseName = binaryBase,
            swingWorkerMainClass = swingMain,
            capabilities = WebViewResolvedCapabilities(resolvedMap),
            httpCache = resolvedHttpCache,
            httpCacheDirectoryPath = cacheDirPath
        )
    }

    private fun resolveHttpCacheConfig(instance: WebViewHttpCacheConfig): WebViewHttpCacheConfig {
        val defaults = WebViewHttpCacheConfig()
        val enabled = if (instance.enabled != defaults.enabled) {
            instance.enabled
        } else {
            readBooleanProperty(KEY_HTTP_CACHE_ENABLED) ?: instance.enabled
        }
        val subdirectory = if (instance.subdirectory != defaults.subdirectory) {
            instance.subdirectory
        } else {
            readStringProperty(KEY_HTTP_CACHE_SUBDIRECTORY, instance.subdirectory)
        }
        val maxTotalBytes = if (instance.maxTotalBytes != defaults.maxTotalBytes) {
            instance.maxTotalBytes
        } else {
            readLongProperty(KEY_HTTP_CACHE_MAX_TOTAL_BYTES) ?: instance.maxTotalBytes
        }
        val maxEntryBytes = if (instance.maxEntryBytes != defaults.maxEntryBytes) {
            instance.maxEntryBytes
        } else {
            readLongProperty(KEY_HTTP_CACHE_MAX_ENTRY_BYTES) ?: instance.maxEntryBytes
        }
        val maxEntries = if (instance.maxEntries != defaults.maxEntries) {
            instance.maxEntries
        } else {
            readLongProperty(KEY_HTTP_CACHE_MAX_ENTRIES)?.toInt() ?: instance.maxEntries
        }
        val heuristicPct = if (instance.heuristicFreshnessPercent != defaults.heuristicFreshnessPercent) {
            instance.heuristicFreshnessPercent
        } else {
            readLongProperty(KEY_HTTP_CACHE_HEURISTIC_FRESHNESS_PERCENT)?.toInt()
                ?: instance.heuristicFreshnessPercent
        }
        val maxHeuristicSecs = if (instance.maxHeuristicFreshnessSeconds != defaults.maxHeuristicFreshnessSeconds) {
            instance.maxHeuristicFreshnessSeconds
        } else {
            readLongProperty(KEY_HTTP_CACHE_MAX_HEURISTIC_FRESHNESS_SECONDS)
                ?: instance.maxHeuristicFreshnessSeconds
        }
        val swr = if (instance.staleWhileRevalidate != defaults.staleWhileRevalidate) {
            instance.staleWhileRevalidate
        } else {
            readBooleanProperty(KEY_HTTP_CACHE_STALE_WHILE_REVALIDATE) ?: instance.staleWhileRevalidate
        }
        val sie = if (instance.staleIfError != defaults.staleIfError) {
            instance.staleIfError
        } else {
            readBooleanProperty(KEY_HTTP_CACHE_STALE_IF_ERROR) ?: instance.staleIfError
        }
        return WebViewHttpCacheConfig(
            enabled = enabled,
            subdirectory = subdirectory,
            maxTotalBytes = maxTotalBytes,
            maxEntryBytes = maxEntryBytes,
            maxEntries = maxEntries,
            heuristicFreshnessPercent = heuristicPct,
            maxHeuristicFreshnessSeconds = maxHeuristicSecs,
            staleWhileRevalidate = swr,
            staleIfError = sie
        )
    }

    private fun readBooleanProperty(key: String): Boolean? =
        when (val raw = GenericUiExtensionRegistry.getExtensionProperty(key)) {
            is Boolean -> raw
            is String -> raw.trim().lowercase().toBooleanStrictOrNull()
            is Number -> raw.toInt() != 0
            else -> null
        }

    private fun readLongProperty(key: String): Long? =
        when (val raw = GenericUiExtensionRegistry.getExtensionProperty(key)) {
            is Number -> raw.toLong()
            is String -> raw.trim().toLongOrNull()
            else -> null
        }

    private fun findPluginDefault(capabilityKey: String): Boolean? {
        for (plugin in WebViewFeaturePluginRegistry.all()) {
            if (plugin.capabilityKey == capabilityKey) {
                return plugin.defaultEnabled
            }
        }
        return null
    }

    private fun readStringProperty(key: String, fallback: String): String {
        val raw = GenericUiExtensionRegistry.getExtensionProperty(key)?.toString()?.trim().orEmpty()
        return raw.ifEmpty { fallback }
    }

    private fun resolveCapability(overrideValue: Boolean?, capabilityKey: String, defaultValue: Boolean): Boolean {
        if (overrideValue != null) return overrideValue
        val raw = GenericUiExtensionRegistry.getExtensionProperty("$KEY_CAPABILITY_PREFIX$capabilityKey")
            ?: fallbackRegistryKey(capabilityKey)?.let { GenericUiExtensionRegistry.getExtensionProperty(it) }
        return when (raw) {
            is Boolean -> raw
            is String -> raw.trim().lowercase().toBooleanStrictOrNull() ?: defaultValue
            is Number -> raw.toInt() != 0
            else -> defaultValue
        }
    }

    private fun fallbackRegistryKey(capabilityKey: String): String? = when (capabilityKey) {
        WebViewCapabilities.FEATURE_WEBRTC -> KEY_CAP_WEBRTC
        WebViewCapabilities.FEATURE_WEBAUTHN -> KEY_CAP_WEBAUTHN
        else -> null
    }
}
