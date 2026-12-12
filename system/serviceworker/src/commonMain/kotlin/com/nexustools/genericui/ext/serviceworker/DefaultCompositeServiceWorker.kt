package com.nexustools.genericui.ext.serviceworker

/**
 * Default composite [ServiceWorker] instantiated automatically by [ServiceWorkerExtension] when
 * one or more [ServiceWorkerModule]s are registered in [ServiceWorkerModuleRegistry] and the
 * consumer application has not declared a custom `@MainServiceWorker`.
 */
open class DefaultCompositeServiceWorker : ServiceWorker()
