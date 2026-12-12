package com.nexustools.genericui.ext.overlay

import com.nexustools.genericui.core.AbstractContainer

/**
 * Generic media overlay controls surface contract exposing mounting slots and scrubber/time feedback
 * without binding media consumers to a single concrete overlay class.
 */
interface MediaOverlayControlsSurface {
    val timelineSlot: AbstractContainer
    val leftAccessorySlot: AbstractContainer
    val isScrubbing: Boolean
        get() = false
    var onCursorVisibilityChanged: ((Boolean) -> Unit)?
        get() = null
        set(_) {}

    fun showScrubPreview(fraction: Double, label: String)
    fun hideScrubPreview()
    fun setFormattedTime(text: String)

    fun setMediaPlaybackState(playing: Boolean) {}
    fun notifyUserActivity() {}
    fun notifyPointerLeftStage() {}
}
