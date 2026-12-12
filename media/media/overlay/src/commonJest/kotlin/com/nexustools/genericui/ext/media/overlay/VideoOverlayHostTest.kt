package com.nexustools.genericui.ext.media.overlay

import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.component.media.MediaTrackInfo
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.core.UiTimerScheduler
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.overlay.AbstractOverlay
import com.nexustools.genericui.ext.overlay.MediaOverlayActions
import com.nexustools.genericui.ext.overlay.MediaOverlayState
import com.nexustools.genericui.ext.overlay.YoutubePlayerOverlay
import com.nexustools.genericui.ext.pip.PipContentKind
import com.nexustools.genericui.ext.pip.PipTarget
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private fun resetSchedulers() {
    Animator.cancelAllAnimations()
    UiTimerScheduler.clearAllTimers()
}

@JestSuite
val videoOverlayHostSuite: JestSuiteNode = jestSuite("VideoOverlayHostTest") {
    beforeEach {
        resetSchedulers()
    }

    afterEach {
        resetSchedulers()
    }

    it("testVideoOverlayHostAndBinderSynchronization", timeoutMs = 10_000L) {

        UiTimerScheduler.clearAllTimers()
        val player = VideoPlayer()
        player.setSource(
            "https://example.com/movie.mp4",
            MediaSourceOptions(seekOffsetSeconds = 10.0, durationOverrideSeconds = 120.0)
        )
        player.setAudioTracks(
            listOf(
                MediaTrackInfo(id = "en", label = "English", language = "en", isSelected = true),
                MediaTrackInfo(id = "ja", label = "Japanese", language = "ja", isSelected = false)
            )
        )
        player.addExternalSubtitleTrack("English CC", "en", "https://example.com/en.vtt")
        player.loadSubtitleContent(
            """
            WEBVTT

            1
            00:00:05.000 --> 00:00:15.000
            Hello from subtitle cue!

            2
            00:00:20.000 --> 00:00:30.000
            Second subtitle cue
            """.trimIndent()
        )

        val overlay = object : AbstractOverlay("test-video-overlay") {}
        val host = player.attachVideoOverlay(overlay)

        expect(host.overlay === overlay).toBe(true)
        expect(host.contentComponent === player).toBe(true)
        expect(host.id).toBeNotNull()
        expect(player.fullscreenDelegate === host).toBe(true)
        expect((host as PipTarget).pipContentKind).toEqual(PipContentKind.VIDEO)

        // Initial state synchronized via MediaOverlayState facet
        val initialMedia = MediaOverlayState.from(host.state)
        expect(initialMedia.positionSec).toEqual(10.0)
        expect(initialMedia.durationSec).toEqual(120.0)
        expect(initialMedia.subtitleCueText).toEqual("Hello from subtitle cue!")
        expect(initialMedia.audioTracks.size).toEqual(2)
        expect(initialMedia.subtitleTracks.size).toEqual(1)
        expect(player.getSelectedAudioTrackId()).toEqual("en")

        // Play action via MediaOverlayActions starts 1000ms polling timer
        MediaOverlayActions.from(host.actions).onPlay?.invoke()
        expect(player.isPlaying).toBe(true)
        expect(MediaOverlayState.from(host.state).isPlaying).toBe(true)
        expect(host.binder.isPollingActive).toBe(true)

        // Seek and skip actions
        MediaOverlayActions.from(host.actions).onSeekToSec?.invoke(25.0)
        expect(player.currentTimeSeconds).toEqual(25.0)
        expect(MediaOverlayState.from(host.state).positionSec).toEqual(25.0)
        expect(MediaOverlayState.from(host.state).subtitleCueText).toEqual("Second subtitle cue")

        MediaOverlayActions.from(host.actions).onSkipDeltaSec?.invoke(-20.0)
        expect(player.currentTimeSeconds).toEqual(5.0)
        expect(MediaOverlayState.from(host.state).subtitleCueText).toEqual("Hello from subtitle cue!")

        // Volume, mute, and speed actions
        MediaOverlayActions.from(host.actions).onVolumeChange?.invoke(65)
        expect(MediaOverlayState.from(host.state).volumePercent).toEqual(65)
        MediaOverlayActions.from(host.actions).onMuteToggle?.invoke()
        expect(player.isMuted).toBe(true)
        expect(MediaOverlayState.from(host.state).isMuted).toBe(true)

        MediaOverlayActions.from(host.actions).onSpeedChange?.invoke(1.5)
        expect(MediaOverlayState.from(host.state).playbackSpeed).toEqual(1.5)

        // Audio and subtitle track selection (by ID and by 0-based index)
        expect(MediaExtension.supportsAudioTrackSelection()).toBe(false)
        expect(player.selectAudioTrackByIndex(1)).toBe(true)
        expect(player.getSelectedAudioTrackId()).toEqual("ja")
        expect(MediaOverlayState.from(host.state).audioTracks.first { it.id == "ja" }.selected).toBe(true)

        MediaOverlayActions.from(host.actions).onSelectSubtitleTrack?.invoke(null)
        expect(player.getSelectedSubtitleTrackId()).toEqual(null)
        expect(MediaOverlayState.from(host.state).subtitleCueText).toEqual("")

        expect(player.selectSubtitleTrackByIndex(0)).toBe(true)
        expect(player.getSelectedSubtitleTrackId()).toEqual("sub-0")
        expect(MediaOverlayState.from(host.state).subtitleCueText).toEqual("Hello from subtitle cue!")

        // Buffered ranges and buffering state
        player.setBufferingState(true)
        expect(host.state.isLoading).toBe(true)
        player.setBufferingState(false)
        expect(host.state.isLoading).toBe(false)

        player.updateBufferedRanges(listOf(0.0 to 45.0))
        expect(MediaOverlayState.from(host.state).bufferedRanges.size).toEqual(1)
        expect(MediaOverlayState.from(host.state).bufferedEndSec).toEqual(45.0)

        // Fullscreen toggle targets host and updates both player and host fullscreen state
        host.actions.onToggleFullscreen?.invoke()
        expect(player.isFullscreen()).toBe(true)
        expect(host.isFullscreen()).toBe(true)
        expect(host.state.isFullscreen).toBe(true)

        // Playing unlocks auto-hide (forcedVisibility = null)
        expect(host.forcedVisibility).toEqual(null)

        // forcedVisibility = false hides/disables overlay without clobbering on playback pause
        host.forcedVisibility = false
        expect(host.forcedVisibility).toBe(false)
        expect(overlay.forcedVisibility).toBe(false)
        expect(host.overlayRoot.isVisible).toBe(false)

        // Pausing while locked hidden keeps forcedVisibility = false
        MediaOverlayActions.from(host.actions).onPause?.invoke()
        expect(player.isPlaying).toBe(false)
        expect(MediaOverlayState.from(host.state).isPlaying).toBe(false)
        expect(host.binder.isPollingActive).toBe(false)
        expect(host.forcedVisibility).toBe(false)
        expect(host.overlayRoot.isVisible).toBe(false)

        // Exiting forced-hidden while paused locks overlay visible (forcedVisibility = true)
        host.forcedVisibility = null
        player.play()
        player.pause()
        expect(host.forcedVisibility).toBe(true)
        expect(host.overlayRoot.isVisible).toBe(true)

        host.dispose()

    }

    it("testMediaOverlayControlsBinderPlayPauseMuteRateFullscreenAndErrorStateSync", timeoutMs = 10_000L) {
        val player = VideoPlayer()
        player.setSource(
            "https://example.com/live.mp4",
            MediaSourceOptions(durationOverrideSeconds = 240.0)
        )
        val overlay = YoutubePlayerOverlay()
        val host = player.attachVideoOverlay(overlay)
        val binder = MediaOverlayControlsBinder(overlay, includeVolumeSlider = true)

        // Play/pause, mute, volume, speed, and fullscreen actions propagate bidirectionally
        MediaOverlayActions.from(host.actions).onPlayPause?.invoke()
        expect(player.isPlaying).toBe(true)
        expect(MediaOverlayState.from(overlay.state).isPlaying).toBe(true)

        MediaOverlayActions.from(host.actions).onSpeedChange?.invoke(1.75)
        expect(player.playbackSpeed).toEqual(1.75f)
        expect(MediaOverlayState.from(overlay.state).playbackSpeed).toEqual(1.75)

        binder.volumeSlider!!.onValueChanged?.invoke(55.0)
        expect(kotlin.math.abs(player.volume - 0.55f) < 0.01f).toBe(true)
        binder.volumeSlider!!.toggleMute()
        expect(player.isMuted).toBe(true)
        expect(MediaOverlayState.from(overlay.state).isMuted).toBe(true)

        host.actions.onToggleFullscreen?.invoke()
        expect(host.isFullscreen()).toBe(true)
        expect(overlay.state.isFullscreen).toBe(true)

        // Error and status text updates propagate onto overlay labels
        var capturedError: String? = null
        player.onError = { msg ->
            capturedError = msg
            host.updateState { current ->
                MediaOverlayState.applyTo(
                    current.copy(statusText = "Error: $msg"),
                    MediaOverlayState.from(current).copy(isPlaying = false)
                )
            }
        }
        player.onError?.invoke("Stream unavailable")
        expect(capturedError).toEqual("Stream unavailable")
        expect(overlay.state.statusText).toEqual("Error: Stream unavailable")
        expect(overlay.statusLabel.text).toEqual("Error: Stream unavailable")
        expect(overlay.statusLabel.isVisible).toBe(true)

        // SeekBar drag commit vs cancel
        var committedSeek = -1.0
        binder.seekBar.onSeekCommit = { committedSeek = it }
        binder.seekBar.beginKnobDrag(0.5)
        binder.seekBar.updateKnobDrag(0.75)
        binder.seekBar.endKnobDrag(commit = true)
        expect(kotlin.math.abs(committedSeek - 180.0) < 0.5).toBe(true)

        committedSeek = -1.0
        binder.seekBar.beginKnobDrag(0.25)
        binder.seekBar.endKnobDrag(commit = false)
        expect(committedSeek).toEqual(-1.0)

        binder.dispose()
        host.dispose()
        player.dispose()
    }
}
