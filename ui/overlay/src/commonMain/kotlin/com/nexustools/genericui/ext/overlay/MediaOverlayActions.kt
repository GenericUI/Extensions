package com.nexustools.genericui.ext.overlay

/**
 * Media transport & track action callbacks stored inside [OverlayActions] via
 * [MediaOverlayActions.Key].
 */
data class MediaOverlayActions(
    val onPlayPause: (() -> Unit)? = null,
    val onPlay: (() -> Unit)? = null,
    val onPause: (() -> Unit)? = null,
    val onSeekToSec: ((Double) -> Unit)? = null,
    val onSkipDeltaSec: ((Double) -> Unit)? = null,
    val onNext: (() -> Unit)? = null,
    val onPrevious: (() -> Unit)? = null,
    val onStop: (() -> Unit)? = null,
    val onVolumeChange: ((Int) -> Unit)? = null,
    val onMuteToggle: (() -> Unit)? = null,
    val onSpeedChange: ((Double) -> Unit)? = null,
    val onSelectAudioTrack: ((String) -> Unit)? = null,
    val onSelectSubtitleTrack: ((String?) -> Unit)? = null,
    val onBadgeClick: ((String) -> Unit)? = null
) {
    val hasPlayPauseHandler: Boolean
        get() = onPlayPause != null || onPlay != null || onPause != null

    /**
     * Triggers play/pause based on [isPlaying], preferring [onPlayPause] and falling back
     * to [onPause] or [onPlay].
     */
    fun triggerPlayPause(isPlaying: Boolean) {
        when {
            onPlayPause != null -> onPlayPause.invoke()
            isPlaying -> onPause?.invoke()
            else -> onPlay?.invoke()
        }
    }

    companion object Key : OverlayActionFacetKey<MediaOverlayActions> {
        fun from(actions: OverlayActions): MediaOverlayActions =
            actions.getFacet(this) ?: MediaOverlayActions()

        fun applyTo(actions: OverlayActions, media: MediaOverlayActions): OverlayActions =
            actions.withFacet(this, media)

        override fun merge(existing: MediaOverlayActions, incoming: MediaOverlayActions): MediaOverlayActions =
            MediaOverlayActions(
                onPlayPause = incoming.onPlayPause ?: existing.onPlayPause,
                onPlay = incoming.onPlay ?: existing.onPlay,
                onPause = incoming.onPause ?: existing.onPause,
                onSeekToSec = incoming.onSeekToSec ?: existing.onSeekToSec,
                onSkipDeltaSec = incoming.onSkipDeltaSec ?: existing.onSkipDeltaSec,
                onNext = incoming.onNext ?: existing.onNext,
                onPrevious = incoming.onPrevious ?: existing.onPrevious,
                onStop = incoming.onStop ?: existing.onStop,
                onVolumeChange = incoming.onVolumeChange ?: existing.onVolumeChange,
                onMuteToggle = incoming.onMuteToggle ?: existing.onMuteToggle,
                onSpeedChange = incoming.onSpeedChange ?: existing.onSpeedChange,
                onSelectAudioTrack = incoming.onSelectAudioTrack ?: existing.onSelectAudioTrack,
                onSelectSubtitleTrack = incoming.onSelectSubtitleTrack ?: existing.onSelectSubtitleTrack,
                onBadgeClick = incoming.onBadgeClick ?: existing.onBadgeClick
            )
    }
}
