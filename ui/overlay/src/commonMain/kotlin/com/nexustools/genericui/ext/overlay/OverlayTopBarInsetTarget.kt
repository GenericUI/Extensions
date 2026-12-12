package com.nexustools.genericui.ext.overlay

/**
 * Capability interface for overlay regions that adjust their top inset when an embedded
 * [OverlayWindowTitleBar] changes visibility or height.
 */
interface OverlayTopBarInsetTarget {
    fun onWindowTitleBarInsetChanged(heightPx: Int)
}
