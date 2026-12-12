package com.nexustools.genericui.ext.media.overlay

import com.nexustools.genericui.component.media.SubtitleCue
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.ext.overlay.MediaOverlayActions
import com.nexustools.genericui.ext.overlay.MediaOverlayState
import com.nexustools.genericui.ext.overlay.OverlayBufferedRange
import com.nexustools.genericui.ext.overlay.OverlayHost
import com.nexustools.genericui.ext.overlay.OverlayTrackItem
import kotlin.math.roundToInt

/**
 * Synchronizes a [VideoPlayer] with an [OverlayHost],
 * pushing playback state, buffered ranges, tracks, and active WebVTT/SRT subtitle cues into
 * [MediaOverlayState] facets via [OverlayHost.updateState], maintaining a 1000ms repeating UI timer
 * while playing, and wiring [MediaOverlayActions] back to the [VideoPlayer].
 */
class VideoPlayerOverlayBinder(
    val videoPlayer: VideoPlayer,
    val host: OverlayHost
) : Disposable {

    private var pollTimerId: Int = -1
    private var bound: Boolean = false
    private var syncingState: Boolean = false
    private var stateObserverDisposable: Disposable? = null

    override var isDisposed: Boolean = false
        private set

    val isPollingActive: Boolean
        get() = pollTimerId > 0

    private val playerStateObserver: () -> Unit = {
        if (!isDisposed && bound && !syncingState) {
            syncStateFromPlayer()
        }
    }

    init {
        bind()
    }

    /**
     * Attaches the binder to [videoPlayer] and [host], wiring [OverlayHost.actions] and performing
     * an initial state synchronization.
     */
    fun bind() {
        if (isDisposed || bound) return
        bound = true
        host.bindToFramePresentTarget(videoPlayer)
        stateObserverDisposable = videoPlayer.addStateChangeObserver(playerStateObserver)
        wireActionsToHost()
        syncStateFromPlayer()
    }

    /**
     * Detaches the binder from [videoPlayer] and stops the 1000ms playback polling timer.
     */
    fun unbind() {
        if (!bound) return
        bound = false
        stopPollingTimer()
        stateObserverDisposable?.dispose()
        stateObserverDisposable = null
    }

    private fun wireActionsToHost() {
        host.updateActions { existing ->
            val updatedMedia = MediaOverlayActions.from(existing).copy(
                onPlayPause = {
                    videoPlayer.togglePlayPause()
                    syncStateFromPlayer()
                },
                onPlay = {
                    videoPlayer.play()
                    syncStateFromPlayer()
                },
                onPause = {
                    videoPlayer.pause()
                    syncStateFromPlayer()
                },
                onSeekToSec = { targetSec ->
                    videoPlayer.seekTo(targetSec)
                    syncStateFromPlayer()
                },
                onSkipDeltaSec = { deltaSec ->
                    videoPlayer.skipDelta(deltaSec)
                    syncStateFromPlayer()
                },
                onVolumeChange = { percent ->
                    val clamped = percent.coerceIn(0, 200)
                    videoPlayer.volume = clamped / 100f
                    if (clamped > 0 && videoPlayer.isMuted) {
                        videoPlayer.isMuted = false
                    }
                    syncStateFromPlayer()
                },
                onMuteToggle = {
                    videoPlayer.isMuted = !videoPlayer.isMuted
                    syncStateFromPlayer()
                },
                onSpeedChange = { speed ->
                    videoPlayer.playbackSpeed = speed.toFloat()
                    syncStateFromPlayer()
                },
                onSelectAudioTrack = { trackId ->
                    videoPlayer.selectAudioTrack(trackId)
                    syncStateFromPlayer()
                },
                onSelectSubtitleTrack = { trackId ->
                    videoPlayer.selectSubtitleTrack(trackId)
                    syncStateFromPlayer()
                }
            )
            MediaOverlayActions.applyTo(
                existing.copy(
                    onPrimaryAction = existing.onPrimaryAction ?: updatedMedia.onPlayPause,
                    onToggleFullscreen = {
                        val target = host.fullscreenTarget ?: videoPlayer
                        target.toggleFullscreen()
                        syncStateFromPlayer()
                    }
                ),
                updatedMedia
            )
        }
    }

    /**
     * Parses WebVTT (`.vtt`) or SubRip (`.srt`) content via [com.nexustools.genericui.component.media.WebVttSrtParser],
     * attaches the cues to [videoPlayer], and refreshes [host]'s [MediaOverlayState.subtitleCueText].
     */
    fun loadSubtitleContent(vttOrSrtContent: String, trackId: String? = null): List<SubtitleCue> =
        videoPlayer.loadSubtitleContent(vttOrSrtContent, trackId)

    /**
     * Attaches pre-parsed [SubtitleCue]s to [videoPlayer] and refreshes [host]'s subtitle cue state.
     */
    fun attachSubtitleCues(cues: List<SubtitleCue>, trackId: String? = null) {
        videoPlayer.attachSubtitleCues(cues, trackId)
    }

    /**
     * Synchronizes all playback, buffering, track, and subtitle state from [videoPlayer] into [host].
     */
    fun syncStateFromPlayer() {
        if (isDisposed) return
        syncingState = true
        try {
            val posSec = videoPlayer.currentTimeSeconds
            val durSec = videoPlayer.durationSeconds
            val playing = videoPlayer.isPlaying
            val loading = videoPlayer.isBuffering
            val ranges = videoPlayer.bufferedRanges.map { (start, end) ->
                OverlayBufferedRange(startSec = start, endSec = end)
            }
            val volPercent = (videoPlayer.volume * 100f).roundToInt().coerceIn(0, 200)
            val muted = videoPlayer.isMuted
            val speed = (videoPlayer.playbackSpeed * 100f).roundToInt() / 100.0
            val fullscreen = host.fullscreenTarget?.isFullscreen() ?: videoPlayer.isFullscreen()
            val audioItems = videoPlayer.getAudioTracks().map { track ->
                OverlayTrackItem(
                    id = track.id,
                    label = track.label,
                    language = track.language,
                    selected = track.isSelected
                )
            }
            val subtitleItems = videoPlayer.getSubtitleTracks().map { track ->
                OverlayTrackItem(
                    id = track.id,
                    label = track.label,
                    language = track.language,
                    selected = track.isSelected
                )
            }
            val cueText = videoPlayer.getActiveSubtitleCueText(posSec)

            host.updateState { current ->
                val updatedMedia = MediaOverlayState.from(current).copy(
                    isPlaying = playing,
                    positionSec = posSec,
                    durationSec = durSec,
                    bufferedRanges = ranges,
                    volumePercent = volPercent,
                    isMuted = muted,
                    playbackSpeed = speed,
                    subtitleCueText = cueText,
                    audioTracks = audioItems,
                    subtitleTracks = subtitleItems
                )
                MediaOverlayState.applyTo(
                    current.copy(
                        isLoading = loading,
                        isFullscreen = fullscreen
                    ),
                    updatedMedia
                )
            }
            if (host.forcedVisibility != false) {
                host.forcedVisibility = if (!playing) true else null
            }

            host.syncWithTargetRender((posSec * 1000.0).toLong().coerceAtLeast(0L))
            updatePollingTimer(playing)
        } finally {
            syncingState = false
        }
    }

    private fun updatePollingTimer(playing: Boolean) {
        if (playing && !isDisposed && bound) {
            if (pollTimerId <= 0) {
                pollTimerId = videoPlayer.setInterval(POLL_INTERVAL_MS) {
                    if (isDisposed || !bound || !videoPlayer.isPlaying) {
                        stopPollingTimer()
                    } else {
                        syncStateFromPlayer()
                    }
                }
            }
        } else {
            stopPollingTimer()
        }
    }

    private fun stopPollingTimer() {
        val id = pollTimerId
        pollTimerId = -1
        if (id > 0) {
            videoPlayer.clearInterval(id)
        }
    }

    override fun dispose() {
        if (isDisposed) return
        isDisposed = true
        unbind()
    }

    companion object {
        const val POLL_INTERVAL_MS: Int = 1000
    }
}
