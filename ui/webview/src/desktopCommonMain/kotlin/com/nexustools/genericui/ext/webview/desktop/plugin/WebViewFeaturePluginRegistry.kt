package com.nexustools.genericui.ext.webview.desktop.plugin

import com.nexustools.knode.runtime.KNodePlatformLock

/**
 * Thread-safe singleton registry for desktop [WebViewFeaturePlugin] implementations.
 *
 * Companion `:webview` modules register themselves here during host and worker bootstrap so
 * [com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime] and
 * [com.nexustools.genericui.ext.webview.desktop.ipc.WebViewWorkerHostSession] discover them
 * without hardcoding extension dependencies in core WebView code.
 */
object WebViewFeaturePluginRegistry {
    private val lock = KNodePlatformLock()
    private val pluginsById = LinkedHashMap<String, WebViewFeaturePlugin>()

    fun register(plugin: WebViewFeaturePlugin) {
        val id = plugin.pluginId.trim()
        require(id.isNotEmpty()) { "WebViewFeaturePlugin.pluginId must not be blank" }
        lock.withLock {
            if (!pluginsById.containsKey(id)) {
                pluginsById[id] = plugin
            }
        }
    }

    fun unregister(pluginId: String): WebViewFeaturePlugin? {
        val id = pluginId.trim()
        if (id.isEmpty()) return null
        return lock.withLock { pluginsById.remove(id) }
    }

    fun find(pluginId: String): WebViewFeaturePlugin? {
        val id = pluginId.trim()
        if (id.isEmpty()) return null
        return lock.withLock { pluginsById[id] }
    }

    fun all(): List<WebViewFeaturePlugin> = lock.withLock { pluginsById.values.toList() }

    fun clear() {
        lock.withLock { pluginsById.clear() }
    }
}
