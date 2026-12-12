package com.nexustools.genericui.ext.mediacontrols

/**
 * Capabilities reported by a platform's [MediaControlsNativeImpl].
 */
data class MediaControlsCapabilities(
    val supportedSurfaces: Set<MediaControlSurface> = emptySet()
) {
    fun supports(surface: MediaControlSurface): Boolean = surface in supportedSurfaces
}
