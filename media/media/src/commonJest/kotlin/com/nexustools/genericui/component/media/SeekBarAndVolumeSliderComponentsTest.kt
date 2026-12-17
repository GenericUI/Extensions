package com.nexustools.genericui.component.media

import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.component.composite.Composite
import com.nexustools.genericui.component.form.styled.StyledSlider
import com.nexustools.genericui.core.AbstractContainer
import com.nexustools.genericui.core.UiTimerScheduler
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssProperty
import com.nexustools.genericui.style.css.CssTransitionProperty
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private fun resetSchedulers() {
    Animator.cancelAllAnimations()
    UiTimerScheduler.clearAllTimers()
}

@JestSuite
val seekBarAndVolumeSliderComponentsSuite: JestSuiteNode = jestSuite("SeekBarAndVolumeSliderComponentsTest") {
    beforeEach {
        resetSchedulers()
    }

    afterEach {
        resetSchedulers()
    }

    it("testSeekBarAndVideoPlayerPreloadingDefaults", timeoutMs = 10_000L) {

        val player = VideoPlayer()
        expect(player.preloadMode).toEqual(MediaPreloadMode.AUTO)
        expect(player.adaptivePreloadBufferingEnabled).toBe(true)

        val seekBar = SeekBar(value = 15.0, min = 0.0, max = 100.0, step = 0.5)
        expect(seekBar is StyledSlider).toBe(true)
        expect(seekBar is Composite).toBe(true)
        expect((seekBar as Any) is AbstractContainer).toBe(false)
        expect(seekBar.htmlTag).toEqual("genericui:seekbar")
        expect(seekBar.hasClass("seek-bar")).toBe(true)
        expect(seekBar.hasClass("styled-slider")).toBe(true)
        expect(seekBar.mediaCompositeChildren().last() === seekBar.internalPreloadSegment()).toBe(true)
        expect(seekBar.min).toEqual(0.0)
        expect(seekBar.max).toEqual(100.0)
        expect(seekBar.step).toEqual(0.5)
        expect(seekBar.value).toEqual(15.0)
        expect(kotlin.math.abs((seekBar.playedFraction) - (0.15f)) <= (0.001f)).toBe(true)
        expect(seekBar.bufferedValue).toEqual(0.0)
        expect(kotlin.math.abs((seekBar.bufferedFraction) - (0.0f)) <= (0.001f)).toBe(true)
        expect(seekBar.internalPreloadSegment().style.width).toEqual(CssLength.percent(0f))

        seekBar.bufferedValue = 60.0
        expect(seekBar.bufferedValue).toEqual(60.0)
        expect(seekBar.bufferedRanges).toEqual(listOf(0.0 to 60.0))
        expect(kotlin.math.abs((seekBar.bufferedFraction) - (0.60f)) <= (0.001f)).toBe(true)
        expect(seekBar.internalPreloadSegment().style.width).toEqual(CssLength.percent(60f))

        seekBar.bufferedRanges = listOf(0.0 to 30.0, 40.0 to 80.0)
        expect(seekBar.bufferedValue).toEqual(80.0)
        expect(kotlin.math.abs((seekBar.bufferedFraction) - (0.80f)) <= (0.001f)).toBe(true)
        expect(seekBar.internalPreloadSegment().style.width).toEqual(CssLength.percent(80f))

        // Zero static/theme inline style overrides on SeekBar
        expect(seekBar.style.isEmpty()).toBe(true)
        expect(seekBar.mediaTrackButton().style.isEmpty()).toBe(true)
        expect(seekBar.mediaProgressSegment().style.hasProperty(CssProperty.BACKGROUND_COLOR)).toBe(false)
        expect(seekBar.internalPreloadSegment().style.hasProperty(CssProperty.BACKGROUND_COLOR)).toBe(false)
        expect(seekBar.mediaProgressSegment().style.width).toEqual(CssLength.percent(15f))
        expect(seekBar.mediaKnobButton().style.left).toEqual(CssLength.percent(15f))

        // Bidirectional binding with VideoPlayer
        player.setSource(
            "https://example.com/episode.mp4",
            MediaSourceOptions(seekOffsetSeconds = 20.0, durationOverrideSeconds = 200.0)
        )
        player.updateBufferedRanges(listOf(0.0 to 90.0))
        expect(player.bufferedEndSeconds).toEqual(90.0)

        val binding = seekBar.bindTo(player)
        expect(seekBar.max).toEqual(200.0)
        expect(seekBar.value).toEqual(20.0)
        expect(seekBar.bufferedValue).toEqual(90.0)
        expect(kotlin.math.abs((seekBar.playedFraction) - (0.10f)) <= (0.001f)).toBe(true)
        expect(kotlin.math.abs((seekBar.bufferedFraction) - (0.45f)) <= (0.001f)).toBe(true)
        expect(seekBar.internalPreloadSegment().style.width).toEqual(CssLength.percent(45f))

        player.seekTo(50.0)
        expect(seekBar.value).toEqual(50.0)
        expect(kotlin.math.abs((seekBar.playedFraction) - (0.25f)) <= (0.001f)).toBe(true)

        seekBar.value = 110.0
        expect(player.currentTimeSeconds).toEqual(110.0)

        // SeekBar applies MediaExtension structural z-index ordering (track=1 < preload=2 < progress=3 < knob=4)
        // and inherits StyledSlider theme colors (no hardcoded background-color overriding StyledSlider's theme).
        val mediaCssForSeek = MediaExtension.defaultStyleSheet()
        seekBar.applyStyleSheet(mediaCssForSeek)
        expect(seekBar.mediaTrackButton().computedStyle?.zIndex).toEqual(1)
        expect(seekBar.internalPreloadSegment().computedStyle?.zIndex).toEqual(2)
        expect(seekBar.mediaProgressSegment().computedStyle?.zIndex).toEqual(3)
        expect(seekBar.mediaKnobButton().computedStyle?.zIndex).toEqual(4)

        binding.dispose()
        player.dispose()

    }

    it("testExpandingVolumeSliderAnimationAndDimensions", timeoutMs = 10_000L) {

        val vol = ExpandingVolumeSlider(value = 100.0, muted = false, expandedSliderWidthPx = 92)
        expect(vol is Composite).toBe(true)
        expect((vol as Any) is AbstractContainer).toBe(false)
        val innerSlider = vol.internalVolumeSlider()
        expect(innerSlider is StyledSlider).toBe(true)
        expect((innerSlider as Any) is SeekBar).toBe(false)
        expect(vol.style.isEmpty()).toBe(true)
        expect(vol.internalMuteButton().style.isEmpty()).toBe(true)

        val mediaCss = MediaExtension.defaultStyleSheet()
        vol.applyStyleSheet(mediaCss)

        expect(vol.isExpanded).toBe(false)
        expect(kotlin.math.abs((vol.expansionProgress) - (0f)) <= (0.001f)).toBe(true)
        expect(vol.currentSliderWidthPx).toEqual(0)
        expect(innerSlider.computedStyle?.width).toEqual(CssLength.px(0))
        expect(innerSlider.computedStyle?.opacity).toEqual(0f)
        expect(innerSlider.computedStyle?.overflow).toEqual(OverflowBehavior.HIDDEN)
        expect(innerSlider.computedStyle?.pointerEventsEnabled).toEqual(false)
        expect(mediaCss.keyframes.containsKey("volumeSliderExpand")).toBe(true)
        expect(mediaCss.keyframes.containsKey("volumeSliderCollapse")).toBe(false)
        expect(innerSlider.computedStyle?.transitions?.any { it.property == CssTransitionProperty.Property(CssProperty.WIDTH) } == true).toBe(true)
        expect(innerSlider.computedStyle?.animations.isNullOrEmpty()).toBe(true)

        // Immediate non-animated expand/collapse check via semantic class + stylesheet cascade
        vol.setExpanded(true, animate = false)
        Animator.flushAll()
        expect(vol.isExpanded).toBe(true)
        expect(vol.hasClass(ExpandingVolumeSlider.EXPANDED_CLASS)).toBe(true)
        expect(kotlin.math.abs((vol.expansionProgress) - (1f)) <= (0.001f)).toBe(true)
        expect(vol.currentSliderWidthPx).toEqual(92)
        expect(innerSlider.computedStyle?.width).toEqual(CssLength.px(92))
        expect(innerSlider.computedStyle?.opacity).toEqual(1f)
        expect(innerSlider.computedStyle?.overflow).toEqual(OverflowBehavior.VISIBLE)
        expect(innerSlider.computedStyle?.pointerEventsEnabled).toEqual(true)
        expect(innerSlider.computedStyle?.animations?.any { it.name == "volumeSliderExpand" } == true).toBe(true)
        expect(vol.getAttribute("data-animated-slider-width-px")).toEqual("92")

        vol.setExpanded(false, animate = false)
        Animator.flushAll()
        expect(vol.isExpanded).toBe(false)
        expect(vol.hasClass(ExpandingVolumeSlider.EXPANDED_CLASS)).toBe(false)
        expect(kotlin.math.abs((vol.expansionProgress) - (0f)) <= (0.001f)).toBe(true)
        expect(vol.currentSliderWidthPx).toEqual(0)
        expect(innerSlider.computedStyle?.width).toEqual(CssLength.px(0))
        expect(innerSlider.computedStyle?.opacity).toEqual(0f)
        expect(innerSlider.computedStyle?.overflow).toEqual(OverflowBehavior.HIDDEN)
        expect(innerSlider.computedStyle?.transitions?.any { it.property == CssTransitionProperty.Property(CssProperty.WIDTH) } == true).toBe(true)

        // alwaysExpanded clears overflow clipping on inner slider
        vol.alwaysExpanded = true
        expect(innerSlider.computedStyle?.overflow).toEqual(OverflowBehavior.VISIBLE)
        vol.alwaysExpanded = false
        expect(innerSlider.computedStyle?.overflow).toEqual(OverflowBehavior.HIDDEN)

        // Pure CSS :hover interaction expands without toggling EXPANDED_CLASS and collapses cleanly via transition
        vol.dispatchPointerEnter()
        Animator.flushAll()
        expect(vol.isHovered).toBe(true)
        expect(vol.isExpanded).toBe(true)
        expect(vol.hasClass(ExpandingVolumeSlider.EXPANDED_CLASS)).toBe(false)
        expect(innerSlider.computedStyle?.width).toEqual(CssLength.px(92))
        expect(innerSlider.computedStyle?.overflow).toEqual(OverflowBehavior.VISIBLE)
        expect(innerSlider.computedStyle?.animations?.any { it.name == "volumeSliderExpand" } == true).toBe(true)
        vol.dispatchPointerLeave()
        Animator.flushAll()
        expect(vol.isHovered).toBe(false)
        expect(vol.isExpanded).toBe(false)
        expect(vol.hasClass(ExpandingVolumeSlider.EXPANDED_CLASS)).toBe(false)
        expect(innerSlider.computedStyle?.width).toEqual(CssLength.px(0))
        expect(innerSlider.computedStyle?.overflow).toEqual(OverflowBehavior.HIDDEN)
        expect(innerSlider.computedStyle?.transitions?.any { it.property == CssTransitionProperty.Property(CssProperty.WIDTH) } == true).toBe(true)

        vol.beginScrub()
        expect(vol.isScrubbing).toBe(true)
        expect(vol.isExpanded).toBe(true)
        expect(vol.hasClass(ExpandingVolumeSlider.SCRUBBING_CLASS)).toBe(true)
        vol.endScrub()
        expect(vol.isScrubbing).toBe(false)
        expect(vol.isExpanded).toBe(false)
        expect(vol.hasClass(ExpandingVolumeSlider.SCRUBBING_CLASS)).toBe(false)
        vol.dispose()

    }

    it("testSeekBarAestheticSkinningOptInAndBaselineAttributes", timeoutMs = 10_000L) {

        val seekBar = SeekBar(value = 25.0, min = 0.0, max = 100.0)
        expect(seekBar.acceptsAestheticSkinComponentStyles).toBe(true)
        expect(seekBar.style.isEmpty()).toBe(true)
        expect(seekBar.getAttribute("data-surface-contrast")).toBeNull()
        expect(seekBar.getAttribute("data-track-color")).toBeNull()
        expect(seekBar.getAttribute("data-buffered-color")).toBeNull()
        expect(kotlin.math.abs((seekBar.getAttribute("data-value")?.toDoubleOrNull() ?: -1.0) - (25.0)) <= (0.001)).toBe(true)
        expect(kotlin.math.abs((seekBar.getAttribute("data-played-fraction")?.toDoubleOrNull() ?: -1.0) - (0.25)) <= (0.001)).toBe(true)
        expect(kotlin.math.abs((seekBar.getAttribute("data-buffered-fraction")?.toDoubleOrNull() ?: -1.0) - (0.0)) <= (0.001)).toBe(true)

    }
}
