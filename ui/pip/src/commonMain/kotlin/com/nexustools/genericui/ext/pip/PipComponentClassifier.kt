package com.nexustools.genericui.ext.pip

import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.ComponentWrapper
import com.nexustools.genericui.core.FramePresentTarget

/**
 * Classifies [AbstractComponent] instances into [PipContentKind] without requiring
 * compile-time dependencies on media or graphics extension modules.
 */
internal object PipComponentClassifier {

    internal var platformCompatibleDetector: ((AbstractComponent) -> Boolean)? = null

    fun classify(component: AbstractComponent): PipContentKind {
        val chain = collectInspectionChain(component)
        for (node in chain) {
            if (node is PipTarget && node.isPipEligible) {
                return node.pipContentKind
            }
            PipRegistry.classifyTarget(node)?.let { return it }
        }
        for (node in chain) {
            if (node is FramePresentTarget) {
                return PipContentKind.CANVAS
            }
        }
        return PipContentKind.GENERIC
    }

    fun hasExplicitPipCompatibleMarker(component: AbstractComponent): Boolean {
        val chain = collectInspectionChain(component)
        for (node in chain) {
            if (node is PipTarget && node.isPipEligible) return true
            if (node is PipEligible) return true
            if (node is FramePresentTarget) return true
            if (PipRegistry.classifyTarget(node) != null) return true
            if (platformCompatibleDetector?.invoke(node) == true) return true
        }
        return false
    }

    fun isSupportedForCapabilities(
        component: AbstractComponent,
        capabilities: PipCapabilities
    ): Boolean {
        if (!capabilities.isSupported) return false
        val chain = collectInspectionChain(component)
        for (node in chain) {
            if (node is PipTarget && !node.isPipEligible) {
                return false
            }
        }
        if (PipContentKind.GENERIC in capabilities.supportedContentKinds) {
            return true
        }
        val kind = classify(component)
        if (kind in capabilities.supportedContentKinds) {
            return true
        }
        for (node in chain) {
            if (node is PipEligible || platformCompatibleDetector?.invoke(node) == true) {
                return true
            }
        }
        return false
    }

    private fun collectInspectionChain(root: AbstractComponent): List<AbstractComponent> {
        val result = mutableListOf<AbstractComponent>()
        var current: AbstractComponent? = root
        while (current != null && result.none { it === current }) {
            result.add(current)
            current = (current as? ComponentWrapper)?.wrappedComponent
        }
        return result
    }
}
