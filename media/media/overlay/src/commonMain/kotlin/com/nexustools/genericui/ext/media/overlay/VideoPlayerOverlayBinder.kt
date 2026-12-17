package com.nexustools.genericui.ext.media.overlay

import com.nexustools.genericui.component.media.SubtitleCue
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.component.media.VideoPlayerShortcutHandler
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.ext.overlay.AbstractOverlay
import com.nexustools.genericui.ext.overlay.MediaOverlayActions
import com.nexustools.genericui.ext.overlay.MediaOverlayState
import com.nexustools.genericui.ext.overlay.OverlayActions
import com.nexustools.genericui.ext.overlay.OverlayBufferedRange
import com.nexustools.genericui.ext.overlay.OverlayHost
import com.nexustools.genericui.ext.overlay.OverlayHostBox
import com.nexustools.genericui.ext.overlay.OverlayState
import com.nexustools.genericui.ext.overlay.OverlayTrackItem
import kotlin.math.roundToInt

/**
 * Synchronizes a [VideoPlayer] with an [OverlayHost],
 * pushing playback state, buffered ranges, tracks, and active WebVTT/SRT subtitle cues into
 * [MediaOverlayState] facets via [OverlayHost.updateState] on player state/time/frame-present
 * events, and wiring [MediaOverlayActions] back to the [VideoPlayer].
 */
class VideoPlayerOverlayBinder(
    val videoPlayer: VideoPlayer,
    val host: OverlayHost
) : Disposable {

    private var bound: Boolean = false
    private var syncingState: Boolean = false
    private var stateObserverDisposable: Disposable? = null

    override var isDisposed: Boolean = false
        private set

    val isObserverBound: Boolean
        get() = bound && !isDisposed && stateObserverDisposable?.isDisposed == false

    private val playerStateObserver: () -> Unit = {
        if (!isDisposed && bound && !syncingState) {
            syncStateFromPlayer()
        }
    }

    private val suppressionProvider: () -> Boolean = {
        !isDisposed && bound && hostOverlayOwnsMediaShortcuts()
    }

    private val binderShortcutHandler: VideoPlayerShortcutHandler = object : VideoPlayerShortcutHandler {
        override fun onTogglePlayPause(): Boolean {
            if (isDisposed || !bound) return false
            val effectiveActions = resolveEffectiveActions()
            val effectiveState = resolveEffectiveState()
            val mediaActions = MediaOverlayActions.from(effectiveActions)
            val mediaState = MediaOverlayState.from(effectiveState)
            when {
                mediaActions.hasPlayPauseHandler -> mediaActions.triggerPlayPause(mediaState.isPlaying)
                effectiveActions.onPrimaryAction != null -> effectiveActions.onPrimaryAction.invoke()
                else -> videoPlayer.togglePlayPause()
            }
            return true
        }

        override fun onSeekRelative(deltaSeconds: Double): Boolean {
            if (isDisposed || !bound) return false
            val effectiveActions = resolveEffectiveActions()
            val effectiveState = resolveEffectiveState()
            val mediaActions = MediaOverlayActions.from(effectiveActions)
            val mediaState = MediaOverlayState.from(effectiveState)
            when {
                mediaActions.onSkipDeltaSec != null -> mediaActions.onSkipDeltaSec.invoke(deltaSeconds)
                mediaActions.onSeekToSec != null -> {
                    val rawTarget = (mediaState.positionSec + deltaSeconds).coerceAtLeast(0.0)
                    val clamped = if (mediaState.durationSec > 0.0) rawTarget.coerceAtMost(mediaState.durationSec) else rawTarget
                    mediaActions.onSeekToSec.invoke(clamped)
                }
                else -> videoPlayer.skipDelta(deltaSeconds)
            }
            return true
        }

        override fun onAdjustVolume(deltaFraction: Float): Boolean {
            if (isDisposed || !bound) return false
            val effectiveActions = resolveEffectiveActions()
            val effectiveState = resolveEffectiveState()
            val mediaActions = MediaOverlayActions.from(effectiveActions)
            val mediaState = MediaOverlayState.from(effectiveState)
            val deltaPct = (deltaFraction * 100f).roundToInt()
            val nextPct = (mediaState.volumePercent.coerceIn(0, 100) + deltaPct).coerceIn(0, 100)
            if (mediaActions.onVolumeChange != null) {
                mediaActions.onVolumeChange.invoke(nextPct)
            } else {
                videoPlayer.defaultAdjustVolume(deltaFraction)
            }
            return true
        }

        override fun onToggleMute(): Boolean {
            if (isDisposed || !bound) return false
            val effectiveActions = resolveEffectiveActions()
            val mediaActions = MediaOverlayActions.from(effectiveActions)
            if (mediaActions.onMuteToggle != null) {
                mediaActions.onMuteToggle.invoke()
            } else {
                videoPlayer.defaultToggleMute()
            }
            return true
        }

        override fun onToggleFullscreen(): Boolean {
            if (isDisposed || !bound) return false
            val effectiveActions = resolveEffectiveActions()
            if (effectiveActions.onToggleFullscreen != null) {
                effectiveActions.onToggleFullscreen.invoke()
            } else {
                (host.fullscreenTarget ?: videoPlayer).toggleFullscreen()
                syncStateFromPlayer()
            }
            return true
        }

        override fun onWakeOverlay() {
            wakeActiveOverlay()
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
        if (videoPlayer.shortcutHandler == null) {
            videoPlayer.shortcutHandler = binderShortcutHandler
        }
        videoPlayer.builtInShortcutsSuppressionProvider = suppressionProvider
        wireActionsToHost()
        syncStateFromPlayer()
    }

    /**
     * Detaches the binder from [videoPlayer] and stops observing player state events.
     */
    fun unbind() {
        if (!bound) return
        bound = false
        stateObserverDisposable?.dispose()
        stateObserverDisposable = null
        if (videoPlayer.shortcutHandler === binderShortcutHandler) {
            videoPlayer.shortcutHandler = null
        }
        if (videoPlayer.builtInShortcutsSuppressionProvider === suppressionProvider) {
            videoPlayer.builtInShortcutsSuppressionProvider = null
        }
    }

    private fun resolveEffectiveActions(): OverlayActions = host.overlay?.actions ?: host.actions

    private fun resolveEffectiveState(): OverlayState = host.overlay?.state ?: host.state

    private fun wakeActiveOverlay() {
        val active = host.overlay
            ?: (host as? OverlayHostBox)?.overlayRoot?.layers?.firstOrNull() as? AbstractOverlay
        active?.autoHideController?.notifyUserActivity()
    }

    private fun hostOverlayOwnsMediaShortcuts(): Boolean {
        if (videoPlayer.shortcutHandler !== binderShortcutHandler) return false
        val overlay = host.overlay ?: return false
        if (overlay.isDisposed) return false
        return overlay.inputRouter.registeredShortcuts.any { it.id in MEDIA_OVERLAY_SHORTCUT_IDS }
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
                    } else if (clamped <= 0 && !videoPlayer.isMuted) {
                        videoPlayer.isMuted = true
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
        } finally {
            syncingState = false
        }
    }

    override fun dispose() {
        if (isDisposed) return
        isDisposed = true
        unbind()
    }

    private companion object {
        val MEDIA_OVERLAY_SHORTCUT_IDS: Set<String> = setOf(
            "play_pause_space",
            "play_pause_k",
            "seek_backward_left",
            "seek_backward_j",
            "seek_forward_right",
            "seek_forward_l",
            "volume_up",
            "volume_down",
            "mute_toggle",
            "fullscreen_toggle"
        )
    }
}
