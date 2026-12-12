package com.nexustools.genericui.ext.overlay

/**
 * Media playback facet stored inside [OverlayState] via [MediaOverlayState.Key].
 */
data class MediaOverlayState(
    val isPlaying: Boolean = false,
    val positionSec: Double = 0.0,
    val durationSec: Double = 0.0,
    val bufferedRanges: List<OverlayBufferedRange> = emptyList(),
    val volumePercent: Int = 100,
    val isMuted: Boolean = false,
    val playbackSpeed: Double = 1.0,
    val availableSpeeds: List<Double> = DEFAULT_PLAYBACK_SPEEDS,
    val subtitleCueText: String = "",
    val audioTracks: List<OverlayTrackItem> = emptyList(),
    val subtitleTracks: List<OverlayTrackItem> = emptyList()
) {
    /** Normalized playback progress in `[0.0, 1.0]`. */
    val progressFraction: Double
        get() = if (durationSec > 0.0 && positionSec.isFinite()) {
            (positionSec / durationSec).coerceIn(0.0, 1.0)
        } else {
            0.0
        }

    /** End of the furthest buffered range in seconds, or `0.0` if none. */
    val bufferedEndSec: Double
        get() = bufferedRanges.maxOfOrNull { it.endSec }?.coerceAtLeast(0.0) ?: 0.0

    /** Normalized buffered progress in `[0.0, 1.0]`. */
    val bufferedFraction: Double
        get() = if (durationSec > 0.0) {
            (bufferedEndSec / durationSec).coerceIn(0.0, 1.0)
        } else {
            0.0
        }

    val formattedPosition: String
        get() = OverlayTimeFormatter.formatPosition(positionSec, durationSec)

    val formattedDuration: String
        get() = OverlayTimeFormatter.formatDuration(positionSec, durationSec)

    val formattedTimePair: String
        get() = OverlayTimeFormatter.formatPositionAndDuration(positionSec, durationSec)

    companion object Key : OverlayFacetKey<MediaOverlayState> {
        val DEFAULT_PLAYBACK_SPEEDS: List<Double> = listOf(0.5, 0.75, 1.0, 1.25, 1.5, 2.0)

        fun from(state: OverlayState): MediaOverlayState = state.getFacet(this) ?: MediaOverlayState()

        fun applyTo(state: OverlayState, media: MediaOverlayState): OverlayState =
            state.withFacet(this, media)

        override fun merge(existing: MediaOverlayState, incoming: MediaOverlayState): MediaOverlayState =
            incoming.copy(
                isPlaying = incoming.isPlaying || existing.isPlaying,
                positionSec = if (incoming.positionSec > 0.0) incoming.positionSec else existing.positionSec,
                durationSec = if (incoming.durationSec > 0.0) incoming.durationSec else existing.durationSec,
                bufferedRanges = incoming.bufferedRanges.ifEmpty { existing.bufferedRanges },
                availableSpeeds = incoming.availableSpeeds.ifEmpty { existing.availableSpeeds },
                subtitleCueText = incoming.subtitleCueText.ifBlank { existing.subtitleCueText },
                audioTracks = incoming.audioTracks.ifEmpty { existing.audioTracks },
                subtitleTracks = incoming.subtitleTracks.ifEmpty { existing.subtitleTracks }
            )
    }
}
