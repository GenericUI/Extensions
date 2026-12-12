package com.nexustools.genericui.component.media

/**
 * Configures source-level playback behavior for [Player.setSource] without relying on
 * URL regex heuristics.
 */
data class MediaSourceOptions(
    val seekOffsetSeconds: Double = 0.0,
    val durationOverrideSeconds: Double? = null,
    val timelineOriginIsSeekOffset: Boolean = false,
    val byteRangeSeekable: Boolean = true,
    val primeInitialFrame: Boolean = false
)
