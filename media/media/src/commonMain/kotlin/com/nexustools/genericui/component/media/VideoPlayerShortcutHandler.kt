package com.nexustools.genericui.component.media

/**
 * Delegate for handling standard media playback keyboard shortcuts dispatched on a [VideoPlayer].
 *
 * Implementations return `true` when an action was handled and the key event should be consumed,
 * or `false` to leave the shortcut unhandled so enclosing scopes may process it.
 */
interface VideoPlayerShortcutHandler {
    fun onTogglePlayPause(): Boolean = false
    fun onSeekRelative(deltaSeconds: Double): Boolean = false
    fun onAdjustVolume(deltaFraction: Float): Boolean = false
    fun onToggleMute(): Boolean = false
    fun onToggleFullscreen(): Boolean = false
    fun onWakeOverlay() {}
}
