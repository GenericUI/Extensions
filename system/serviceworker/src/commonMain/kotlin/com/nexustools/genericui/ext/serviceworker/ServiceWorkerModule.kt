package com.nexustools.genericui.ext.serviceworker

/**
 * Composable background module hosted inside a [ServiceWorker] (either a consumer's
 * `@MainServiceWorker` subclass or [DefaultCompositeServiceWorker]).
 *
 * Extensions such as `:extensions:system:notifications` register modules with
 * [ServiceWorkerModuleRegistry] so background loops, periodic wakes, and typed IPC handlers
 * share the active Service Worker process cleanly without requiring a custom `@MainServiceWorker`.
 */
interface ServiceWorkerModule {
    val moduleId: String

    /**
     * Invoked when this module is attached to [context] prior to [onStart].
     */
    suspend fun onAttach(context: ServiceWorkerModuleContext) {}

    /**
     * Invoked when the hosting [ServiceWorker] starts and is ready to register IPC handlers and
     * launch background work on [ServiceWorkerModuleContext.workerScope].
     */
    suspend fun onStart(context: ServiceWorkerModuleContext) {}

    /**
     * Invoked when the hosting [ServiceWorker] is stopping and this module should release resources.
     */
    suspend fun onStop(context: ServiceWorkerModuleContext) {}

    /**
     * Invoked when a UI [ServiceWorkerClient] connects to the hosting [ServiceWorker].
     */
    suspend fun onClientConnected(context: ServiceWorkerModuleContext, client: ServiceWorkerClient) {}

    /**
     * Invoked when an existing UI [ServiceWorkerClient] disconnects from the hosting [ServiceWorker].
     */
    suspend fun onClientDisconnected(context: ServiceWorkerModuleContext, client: ServiceWorkerClient) {}

    /**
     * Invoked when the hosting platform triggers a periodic background wake on [ServiceWorker].
     */
    suspend fun onPeriodicWake(context: ServiceWorkerModuleContext) {}
}
