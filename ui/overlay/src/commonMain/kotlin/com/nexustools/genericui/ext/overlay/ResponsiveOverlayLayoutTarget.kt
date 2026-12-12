package com.nexustools.genericui.ext.overlay

/**
 * Capability interface for overlay containers or controllers that apply responsive
 * [HybridOverlayLayoutMode] transitions orchestrated by [HybridOverlayDifferenceController].
 */
interface ResponsiveOverlayLayoutTarget {
    fun applyResponsiveLayoutMode(mode: HybridOverlayLayoutMode)
}
