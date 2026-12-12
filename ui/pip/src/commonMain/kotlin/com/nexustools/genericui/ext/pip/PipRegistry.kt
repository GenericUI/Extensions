package com.nexustools.genericui.ext.pip

import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.Disposable

/**
 * Global registry supplying the active platform [PipBackend] factory and extensible
 * target classifiers for mapping domain components (such as video players or canvases)
 * into [PipContentKind] without hard dependencies.
 */
object PipRegistry {

    private var factory: (() -> PipBackend)? = null
    private var cachedProbeBackend: PipBackend? = null
    private var bootstrapAttempted: Boolean = false
    private val targetClassifiers = mutableListOf<(AbstractComponent) -> PipContentKind?>()

    fun registerBackendFactory(factory: () -> PipBackend) {
        this.factory = factory
        this.cachedProbeBackend = null
        this.bootstrapAttempted = true
    }

    fun hasRegisteredFactory(): Boolean = factory != null

    fun createBackend(): PipBackend? {
        ensureBootstrappedIfNeeded()
        return factory?.invoke()
    }

    fun capabilities(): PipCapabilities =
        probeBackend()?.capabilities ?: PipCapabilities.UNSUPPORTED

    fun supportsComponent(component: AbstractComponent): Boolean =
        probeBackend()?.supportsComponent(component) == true

    /**
     * Registers a target [classifier] returning a [PipContentKind] when [AbstractComponent]
     * belongs to a domain (such as `:extensions:media:media` or `:extensions:graphics:*`),
     * or `null` if unhandled.
     */
    fun registerTargetClassifier(classifier: (AbstractComponent) -> PipContentKind?): Disposable {
        if (!targetClassifiers.contains(classifier)) {
            targetClassifiers.add(classifier)
        }
        return object : Disposable {
            override var isDisposed: Boolean = false
                private set

            override fun dispose() {
                if (isDisposed) return
                isDisposed = true
                unregisterTargetClassifier(classifier)
            }
        }
    }

    fun unregisterTargetClassifier(classifier: (AbstractComponent) -> PipContentKind?) {
        targetClassifiers.remove(classifier)
    }

    fun classifyTarget(component: AbstractComponent): PipContentKind? {
        for (classifier in targetClassifiers.asReversed()) {
            classifier(component)?.let { return it }
        }
        return null
    }

    fun resetForTest() {
        factory = null
        cachedProbeBackend = null
        bootstrapAttempted = false
        targetClassifiers.clear()
    }

    private fun ensureBootstrappedIfNeeded() {
        PipExtension.ensureStyleSheetRegistered()
        if (factory == null && !bootstrapAttempted) {
            bootstrapAttempted = true
            PlatformPipBootstrap.ensureDefaultRegistered()
        }
    }

    private fun probeBackend(): PipBackend? {
        ensureBootstrappedIfNeeded()
        val currentFactory = factory ?: return null
        val existing = cachedProbeBackend
        if (existing != null) return existing
        return currentFactory.invoke().also { created ->
            cachedProbeBackend = created
        }
    }
}
