package com.nexustools.genericui.ext.media.overlay

import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.core.UiTimerScheduler
import com.nexustools.genericui.ext.overlay.MediaOverlayActions
import com.nexustools.genericui.ext.overlay.MediaOverlayControlsSurface
import com.nexustools.genericui.ext.overlay.MediaOverlayState
import com.nexustools.genericui.ext.overlay.OverlayActions
import com.nexustools.genericui.ext.overlay.OverlayBufferedRange
import com.nexustools.genericui.ext.overlay.OverlayState
import com.nexustools.genericui.ext.overlay.YoutubeOverlayConfig
import com.nexustools.genericui.ext.overlay.YoutubePlayerOverlay
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val mediaOverlayControlsBinderSuite: JestSuiteNode = jestSuite("MediaOverlayControlsBinderTest") {
    beforeEach {
        Animator.cancelAllAnimations()
        UiTimerScheduler.clearAllTimers()
    }

    afterEach {
        Animator.cancelAllAnimations()
        UiTimerScheduler.clearAllTimers()
    }

    it("testMediaOverlayControlsBinderMountsSeekBarHoverPreviewAndVolumeSlider", timeoutMs = 10_000L) {

        val overlay = YoutubePlayerOverlay(YoutubeOverlayConfig())
        val surface: MediaOverlayControlsSurface = overlay
        var lastSeekSec = -1.0
        var lastVolumePct = -1
        var muteToggleCount = 0
        overlay.updateActions(
            MediaOverlayActions.applyTo(
                OverlayActions(),
                MediaOverlayActions(
                    onSeekToSec = { lastSeekSec = it },
                    onVolumeChange = { lastVolumePct = it },
                    onMuteToggle = { muteToggleCount++ }
                )
            )
        )

        val binder = MediaOverlayControlsBinder(surface = surface, overlay = overlay, includeVolumeSlider = true)
        expect(binder.seekBar in surface.timelineSlot.children).toBe(true)
        val volumeSlider = binder.volumeSlider
        expect(volumeSlider).toBeNotNull(); if (volumeSlider == null) throw AssertionError("Expected volumeSlider to be non-null")
        expect(volumeSlider in surface.leftAccessorySlot.children).toBe(true)
        expect(binder.seekBar.tooltipText).toBeNull()
        expect(volumeSlider.tooltipText).toBeNull()
        expect(volumeSlider.internalMuteButton().tooltipText).toBeNull()

        overlay.updateState(
            MediaOverlayState.applyTo(
                OverlayState(),
                MediaOverlayState(
                    positionSec = 30.0,
                    durationSec = 120.0,
                    bufferedRanges = listOf(OverlayBufferedRange(0.0, 60.0)),
                    volumePercent = 40,
                    isMuted = false
                )
            )
        )
        expect(kotlin.math.abs((binder.seekBar.max) - (120.0)) <= (0.001)).toBe(true)
        expect(kotlin.math.abs((binder.seekBar.value) - (30.0)) <= (0.001)).toBe(true)
        expect(kotlin.math.abs((binder.seekBar.bufferedValue) - (60.0)) <= (0.001)).toBe(true)
        expect(kotlin.math.abs((volumeSlider.value) - (40.0)) <= (0.001)).toBe(true)

        binder.seekBar.notifyTrackHover(0.5, isOverKnob = false)
        expect(overlay.seekHoverBubble.isVisible).toBe(true)
        expect(overlay.seekHoverLabel.text).toEqual("1:00")
        expect(kotlin.math.abs((overlay.seekHoverBubble.getAttribute("layerLeftPercent")?.toDoubleOrNull() ?: -1.0) - (50.0)) <= (0.001)).toBe(true)

        binder.seekBar.notifyTrackHover(0.0, isOverKnob = false)
        expect(kotlin.math.abs((overlay.seekHoverBubble.getAttribute("layerLeftPercent")?.toDoubleOrNull() ?: -1.0) - (2.0)) <= (0.001)).toBe(true)
        binder.seekBar.notifyTrackHover(1.0, isOverKnob = false)
        expect(kotlin.math.abs((overlay.seekHoverBubble.getAttribute("layerLeftPercent")?.toDoubleOrNull() ?: -1.0) - (98.0)) <= (0.001)).toBe(true)

        binder.seekBar.notifyTrackHoverExit()
        expect(overlay.seekHoverBubble.isVisible).toBe(false)

        volumeSlider.toggleMute()
        expect(muteToggleCount).toEqual(1)

        binder.seekBar.beginKnobDrag(0.625)
        expect(kotlin.math.abs((lastSeekSec) - (75.0)) <= (0.001)).toBe(true)
        expect(overlay.seekHoverBubble.isVisible).toBe(true)
        expect(overlay.seekHoverLabel.text).toEqual("1:15")
        binder.seekBar.endKnobDrag(commit = true)
        expect(overlay.seekHoverBubble.isVisible).toBe(false)

        binder.dispose()
        expect(binder.seekBar in overlay.timelineContainer.children).toBe(false)
        expect(volumeSlider in overlay.leftAccessoryContainer.children).toBe(false)

        val mobileOverlay = YoutubePlayerOverlay(YoutubeOverlayConfig())
        val mobileBinder = MediaOverlayControlsBinder(mobileOverlay, includeVolumeSlider = false)
        expect(mobileBinder.seekBar in mobileOverlay.timelineContainer.children).toBe(true)
        expect(mobileBinder.volumeSlider).toBeNull()
        mobileBinder.dispose()
        mobileOverlay.dispose()
        overlay.dispose()

    }
}
