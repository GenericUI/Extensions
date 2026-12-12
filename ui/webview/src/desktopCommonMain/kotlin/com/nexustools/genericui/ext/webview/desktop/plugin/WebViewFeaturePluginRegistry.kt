@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.desktop.plugin

import kotlin.concurrent.atomics.AtomicInt

/**
 * Thread-safe singleton registry for desktop [WebViewFeaturePlugin] implementations.
 *
 * Companion `:webview` modules register themselves here during host and worker bootstrap so
 * [com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime] and
 * [com.nexustools.genericui.ext.webview.desktop.ipc.WebViewWorkerHostSession] discover them
 * without hardcoding extension dependencies in core WebView code.
 */
object WebViewFeaturePluginRegistry {
    private val lock = AtomicInt(0)
    private val pluginsById = LinkedHashMap<String, WebViewFeaturePlugin>()

    private inline fun <T> withLock(block: () -> T): T {
        while (!lock.compareAndSet(0, 1)) {
            // Brief spin protecting plugin map across host/worker bootstrap and runtime lookups.
        }
        return try {
            block()
        } finally {
            lock.store(0)
        }
    }

    fun register(plugin: WebViewFeaturePlugin) {
        val id = plugin.pluginId.trim()
        require(id.isNotEmpty()) { "WebViewFeaturePlugin.pluginId must not be blank" }
        withLock {
            if (!pluginsById.containsKey(id)) {
                pluginsById[id] = plugin
            }
        }
    }

    fun unregister(pluginId: String): WebViewFeaturePlugin? {
        val id = pluginId.trim()
        if (id.isEmpty()) return null
        return withLock { pluginsById.remove(id) }
    }

    fun find(pluginId: String): WebViewFeaturePlugin? {
        val id = pluginId.trim()
        if (id.isEmpty()) return null
        return withLock { pluginsById[id] }
    }

    fun all(): List<WebViewFeaturePlugin> = withLock { pluginsById.values.toList() }

    fun clear() {
        withLock { pluginsById.clear() }
    }
}
