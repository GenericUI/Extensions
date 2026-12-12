package com.nexustools.genericui.ext.overlay

/**
 * Capability interface for overlay controls or views that reflect fullscreen state changes.
 */
interface OverlayFullscreenTarget {
    fun onOverlayFullscreenChanged(isFullscreen: Boolean)
}
