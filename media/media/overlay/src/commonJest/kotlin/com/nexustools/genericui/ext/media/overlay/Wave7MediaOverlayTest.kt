package com.nexustools.genericui.ext.media.overlay

import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.component.fragment.FragmentBundle
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.AudioAnalyzerConfig
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.component.media.MediaTrackInfo
import com.nexustools.genericui.component.media.SubtitleCue
import com.nexustools.genericui.component.media.VideoFragment
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.AbstractContainer
import com.nexustools.genericui.core.UiTimerScheduler
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.ext.overlay.AbstractOverlay
import com.nexustools.genericui.ext.overlay.MediaOverlayActions
import com.nexustools.genericui.ext.overlay.MediaOverlayControlsSurface
import com.nexustools.genericui.ext.overlay.MediaOverlayState
import com.nexustools.genericui.ext.overlay.OverlayWindowTitleBarConfig
import com.nexustools.genericui.ext.overlay.YoutubeOverlayConfig
import com.nexustools.genericui.ext.overlay.YoutubePlayerOverlay
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.window.WindowConfiguration
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.it
import com.nexustools.knode.jest.dsl.jestSuite

private class StandaloneSurface : MediaOverlayControlsSurface {
    override val timelineSlot: AbstractContainer = Container()
    override val leftAccessorySlot: AbstractContainer = Container()
    override fun setFormattedTime(text: String) {}
    override fun showScrubPreview(fraction: Double, formattedTime: String) {}
    override fun hideScrubPreview() {}
}

@JestSuite
val wave7MediaOverlaySuite: JestSuiteNode = jestSuite("Wave7MediaOverlayTest") {
    beforeEach {
        Animator.cancelAllAnimations()
        UiTimerScheduler.clearAllTimers()
    }

    afterEach {
        Animator.cancelAllAnimations()
        UiTimerScheduler.clearAllTimers()
    }

    it("testMediaOverlayControlsBinderEdgeCasesAndPostDisposeGuards", timeoutMs = 10_000L) {
        // Standalone non-AbstractOverlay surface without explicit overlay throws IAE
        var threwIae = false
        try {
            MediaOverlayControlsBinder(surface = StandaloneSurface())
        } catch (_: IllegalArgumentException) {
            threwIae = true
        }
        expect(threwIae).toBe(true)

        val overlay = YoutubePlayerOverlay(YoutubeOverlayConfig())
        val binder = MediaOverlayControlsBinder(surface = overlay, includeVolumeSlider = true)
        try {
            expect(binder.isDisposed).toBe(false)

            // Hover when duration == 0.0 hides scrub preview
            binder.seekBar.notifyTrackHover(0.5, isOverKnob = false)
            expect(overlay.seekHoverBubble.isVisible).toBe(false)

            // VolumeSlider onExpandedChanged notifies autoHideController
            binder.volumeSlider!!.onExpandedChanged?.invoke(true)

            // Direct updateVolumeState + no-op repeat call
            binder.updateVolumeState(72, muted = true)
            expect(kotlin.math.abs(binder.volumeSlider!!.value - 72.0) < 0.01).toBe(true)
            expect(binder.volumeSlider!!.isMuted).toBe(true)
            binder.updateVolumeState(72, muted = true)

            // Dispose and verify idempotency and post-dispose guards
            binder.dispose()
            binder.dispose()
            expect(binder.isDisposed).toBe(true)

            binder.updateVolumeState(25, muted = false)
            binder.syncState(overlay.state)
            binder.seekBar.onSeekStart?.invoke(0.0)
            binder.seekBar.onValueChanged?.invoke(10.0)
            binder.seekBar.onSeekCommit?.invoke(10.0)
            binder.seekBar.onTrackHoverMove?.invoke(0.5, false)
            binder.seekBar.onTrackHoverExit?.invoke()
            binder.volumeSlider!!.onValueChanged?.invoke(10.0)
            binder.volumeSlider!!.onMuteToggle?.invoke(true)
            binder.volumeSlider!!.onExpandedChanged?.invoke(false)
        } finally {
            binder.dispose()
            overlay.dispose()
        }
    }

    it("testVideoOverlayHostAndBinderSubtitleAndPollingTicks", timeoutMs = 10_000L) {
        val player = VideoPlayer()
        player.setSource(
            "https://example.com/clip.mp4",
            MediaSourceOptions(durationOverrideSeconds = 60.0)
        )
        player.setAudioTracks(
            listOf(
                MediaTrackInfo("a1", "English", "en", isSelected = true),
                MediaTrackInfo("a2", "Spanish", "es", isSelected = false)
            )
        )
        val overlay = object : AbstractOverlay("wave7-overlay") {}
        val host = VideoOverlayHost(videoPlayer = player, initialOverlay = overlay)
        try {
            // Host subtitle helpers (lines 51, 57-59)
            val parsed = host.loadSubtitleContent(
                """
                WEBVTT

                1
                00:00:00.000 --> 00:00:05.000
                Line One
                """.trimIndent()
            )
            expect(parsed.size).toEqual(1)

            host.attachSubtitleCues(
                listOf(SubtitleCue(id = "sub-1", startTimeSeconds = 0.0, endTimeSeconds = 10.0, text = "Direct Cue")),
                trackId = "sub-direct"
            )
            player.selectSubtitleTrack("sub-direct")
            expect(MediaOverlayState.from(host.state).subtitleCueText).toEqual("Direct Cue")

            // Binder audio track selection action (lines 109-111)
            MediaOverlayActions.from(host.actions).onSelectAudioTrack?.invoke("a2")
            expect(player.getSelectedAudioTrackId()).toEqual("a2")

            // Binder bind/unbind idempotency & event-driven observer sync (zero polling timers)
            host.binder.bind() // already bound -> no-op
            player.play()
            expect(host.binder.isObserverBound).toBe(true)
            player.seekTo(4.0)
            expect(MediaOverlayState.from(host.state).positionSec).toEqual(4.0)
            expect(MediaOverlayState.from(host.state).subtitleCueText).toEqual("Direct Cue")

            // Pause and unbind detach observer cleanly
            player.pause()
            host.binder.unbind()
            expect(host.binder.isObserverBound).toBe(false)
            host.binder.unbind() // already unbound -> no-op
            host.binder.dispose()
            host.binder.dispose() // already disposed -> no-op
            host.binder.syncStateFromPlayer() // disposed -> no-op
            host.binder.bind() // disposed -> no-op
        } finally {
            host.dispose()
            player.dispose()
        }
    }

    it("testVideoFragmentCompleteLifecycleAndDelegatedProperties", timeoutMs = 10_000L) {
        val overlay1 = YoutubePlayerOverlay(YoutubeOverlayConfig())
        val overlay2 = YoutubePlayerOverlay(YoutubeOverlayConfig())
        val fragment = VideoFragment(
            sourceUrl = "https://example.com/v1.mp4",
            initialOverlay = overlay1
        )
        try {
            // Lifecycle callbacks
            fragment.onCreate(FragmentBundle())
            fragment.onStart()
            fragment.onResume()
            fragment.onResize(1280, 720)
            fragment.onConfigurationChanged(WindowConfiguration(widthPx = 1280, heightPx = 720))

            // Overlay & titlebar property getters/setters
            fragment.overlay = overlay2
            expect(fragment.overlay === overlay2).toBe(true)
            fragment.windowTitleBarConfig = OverlayWindowTitleBarConfig(title = "Wave7 Title")
            expect(fragment.windowTitleBarConfig.title).toEqual("Wave7 Title")
            fragment.windowDragEnabled = false
            expect(fragment.windowDragEnabled).toBe(false)
            var dragCalled = 0
            fragment.onWindowDragMove = { dragCalled++ }
            fragment.onWindowDragMove?.invoke()
            expect(dragCalled).toEqual(1)

            // Pip getters/actions
            expect(fragment.pipTitle).toEqual("")
            fragment.pageTitle = "Wave7 Video Page"
            expect(fragment.pipTitle).toEqual("Wave7 Video Page")
            val actions = fragment.pipActions
            expect(actions.size).toEqual(1)
            actions[0].onTrigger()
            expect(fragment.isPlaying).toBe(true)
            fragment.onPipDoubleClickRequested()

            // Delegated properties & methods
            fragment.volume = 0.6f
            expect(kotlin.math.abs(fragment.volume - 0.6f) < 0.01f).toBe(true)
            fragment.isMuted = true
            expect(fragment.isMuted).toBe(true)
            fragment.playbackSpeed = 1.25f
            expect(fragment.playbackSpeed).toEqual(1.25f)
            fragment.preloadMode = MediaPreloadMode.METADATA
            expect(fragment.preloadMode).toEqual(MediaPreloadMode.METADATA)
            fragment.adaptivePreloadBufferingEnabled = false
            expect(fragment.adaptivePreloadBufferingEnabled).toBe(false)
            fragment.keepScreenOn = false
            expect(fragment.keepScreenOn).toBe(false)
            expect(fragment.estimatedNetworkSpeedRatio >= 0.0).toBe(true)
            expect(fragment.isMediaReady).toBe(false)

            // Event callbacks
            val readyCb: () -> Unit = {}
            val timeCb: (Double) -> Unit = {}
            val durCb: (Double) -> Unit = {}
            val playCb: (Boolean) -> Unit = {}
            val bufCb: (Boolean) -> Unit = {}
            val rangesCb: (List<Pair<Double, Double>>) -> Unit = {}
            val endCb: () -> Unit = {}
            val errCb: (String) -> Unit = {}
            val bufStateCb: (Boolean) -> Unit = {}
            val tracksCb: () -> Unit = {}

            fragment.onMediaReady = readyCb
            expect(fragment.onMediaReady === readyCb).toBe(true)
            fragment.onTimeUpdate = timeCb
            expect(fragment.onTimeUpdate === timeCb).toBe(true)
            fragment.onDurationChanged = durCb
            expect(fragment.onDurationChanged === durCb).toBe(true)
            fragment.onPlayingStateChanged = playCb
            expect(fragment.onPlayingStateChanged === playCb).toBe(true)
            fragment.onBufferingChanged = bufCb
            expect(fragment.onBufferingChanged === bufCb).toBe(true)
            fragment.onBufferedRangesChanged = rangesCb
            expect(fragment.onBufferedRangesChanged === rangesCb).toBe(true)
            fragment.onEnded = endCb
            expect(fragment.onEnded === endCb).toBe(true)
            fragment.onError = errCb
            expect(fragment.onError === errCb).toBe(true)
            fragment.onBufferingStateChanged = bufStateCb
            expect(fragment.onBufferingStateChanged === bufStateCb).toBe(true)
            fragment.onTracksChanged = tracksCb
            expect(fragment.onTracksChanged === tracksCb).toBe(true)

            expect(fragment.awaitMediaReady(timeoutMs = 5L)).toBe(false)
            expect(fragment.getRequiredSafeBufferSeconds() >= 0.0).toBe(true)
            val analyzer = AudioAnalyzer(AudioAnalyzerConfig())
            fragment.attachAudioAnalyzer(analyzer)

            fragment.resizeMode = VideoResizeMode.FILL
            expect(fragment.resizeMode).toEqual(VideoResizeMode.FILL)
            fragment.antialiasing = false
            expect(fragment.antialiasing).toBe(false)
            expect(fragment.presentedFrameCount >= 0L).toBe(true)
            fragment.internalSubtitlesEnabled = false
            expect(fragment.internalSubtitlesEnabled).toBe(false)

            fragment.attachSubtitleCues(listOf(SubtitleCue("c1", 0.0, 5.0, "Cue A")))
            expect(fragment.getActiveSubtitleCue(1.0)?.text).toEqual("Cue A")
            expect(fragment.getActiveSubtitleCueText(1.0)).toEqual("Cue A")

            // Fullscreen sync + resolveStageAspectRatio fallback branches
            fragment.videoPlayer.style.width = CssLength.px(640)
            fragment.videoPlayer.style.height = CssLength.px(360)
            expect(fragment.pipAspectRatio).toEqual(640 to 360)
            fragment.setFullscreen(true)
            expect(fragment.isFullscreen()).toBe(true)
            fragment.setFullscreen(false)
            expect(fragment.isFullscreen()).toBe(false)

            fragment.onDestroy()
            expect(fragment.isDisposed).toBe(true)
        } finally {
            fragment.dispose()
            overlay1.dispose()
            overlay2.dispose()
        }
    }
}
