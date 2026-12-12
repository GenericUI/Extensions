package com.nexustools.genericui.ext.serviceworker.webview

import com.nexustools.genericui.ext.serviceworker.ServiceWorkerModule
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerModuleContext

/**
 * [ServiceWorkerModule] bridging GenericUI's host [com.nexustools.genericui.ext.serviceworker.ServiceWorker]
 * lifecycle and periodic wakes into [ServiceWorkerWebViewFeaturePlugin].
 */
internal class WebViewServiceWorkerModule(
    private val plugin: ServiceWorkerWebViewFeaturePlugin
) : ServiceWorkerModule {

    override val moduleId: String = MODULE_ID

    override suspend fun onStart(context: ServiceWorkerModuleContext) {
        plugin.onHostServiceWorkerStarted(context)
    }

    override suspend fun onStop(context: ServiceWorkerModuleContext) {
        plugin.onHostServiceWorkerStopped()
    }

    override suspend fun onPeriodicWake(context: ServiceWorkerModuleContext) {
        plugin.onHostServiceWorkerWake()
    }

    companion object {
        const val MODULE_ID: String = "genericui.webview.serviceworker"
    }
}
