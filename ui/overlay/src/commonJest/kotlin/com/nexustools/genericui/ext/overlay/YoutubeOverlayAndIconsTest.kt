package com.nexustools.genericui.ext.overlay

import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.core.UiTimerScheduler
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.overlay.res.R
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val youtubeOverlayAndIconsSuite: JestSuiteNode = jestSuite("YoutubeOverlayAndIconsTest") {
    beforeEach {
        Animator.cancelAllAnimations()
        UiTimerScheduler.clearAllTimers()
    }

    afterEach {
        Animator.cancelAllAnimations()
        UiTimerScheduler.clearAllTimers()
    }

    it("testAll9VectorIconsRegisteredInScopedRMetadata", timeoutMs = 10_000L) {
        val expectedMapping = mapOf(
            OverlayIconType.PLAY to R.drawable.ic_play,
            OverlayIconType.PAUSE to R.drawable.ic_pause,
            OverlayIconType.REWIND to R.drawable.ic_rewind,
            OverlayIconType.FAST_FORWARD to R.drawable.ic_fast_forward,
            OverlayIconType.STOP to R.drawable.ic_stop,
            OverlayIconType.NEXT to R.drawable.ic_next,
            OverlayIconType.PREVIOUS to R.drawable.ic_previous,
            OverlayIconType.FULLSCREEN_ENTER to R.drawable.ic_fullscreen_enter,
            OverlayIconType.FULLSCREEN_EXIT to R.drawable.ic_fullscreen_exit
        )
        expect(OverlayIconType.entries.size).toEqual(9)

        for (type in OverlayIconType.entries) {
            val resId = OverlayIcons.resourceFor(type)
            expect(resId).toEqual(expectedMapping[type])
            expect(resId.canonicalRelativePath).toEqual("gui/ext/ui/overlay/drawable/${resId.name}.svg")
            expect(resId.flatName).toEqual("gui_ext_ui_overlay_drawable_${resId.name}")
            expect(resId.nativeLibraryGroupId).toEqual("genericui-ext-overlay")

            val drawable = Resources.getDrawable(resId)
            expect(drawable).toBeNotNull()
            if (drawable == null) throw AssertionError("Expected drawable to be non-null")
            expect(drawable.format).toEqual("svg")
            expect(drawable.viewBoxWidth).toEqual(24f)
            expect(drawable.viewBoxHeight).toEqual(24f)
        }
    }

    it("testPlayPauseAndFullscreenButtonStateSwitching", timeoutMs = 10_000L) {
        var playPauseClicks = 0
        val playPauseBtn = OverlayPlayPauseButton(isPlaying = false) {
            playPauseClicks++
        }
        expect(playPauseBtn.tooltipText).toBeNull()
        expect(playPauseBtn.iconRes).toEqual(R.drawable.ic_play)
        playPauseBtn.isPlaying = true
        expect(playPauseBtn.iconRes).toEqual(R.drawable.ic_pause)
        playPauseBtn.triggerClick()
        expect(playPauseClicks).toEqual(1)

        val toggleEvents = mutableListOf<Boolean>()
        val fullscreenBtn = OverlayFullscreenButton(isFullscreen = false) { next ->
            toggleEvents.add(next)
        }
        expect(fullscreenBtn.tooltipText).toBeNull()
        expect(fullscreenBtn.iconRes).toEqual(R.drawable.ic_fullscreen_enter)
        expect(fullscreenBtn.isFullscreen).toBe(false)

        fullscreenBtn.triggerClick()
        expect(fullscreenBtn.isFullscreen).toBe(true)
        expect(fullscreenBtn.iconRes).toEqual(R.drawable.ic_fullscreen_exit)
        expect(toggleEvents).toEqual(listOf(true))

        fullscreenBtn.triggerClick()
        expect(fullscreenBtn.isFullscreen).toBe(false)
        expect(fullscreenBtn.iconRes).toEqual(R.drawable.ic_fullscreen_enter)
        expect(toggleEvents).toEqual(listOf(true, false))

        fullscreenBtn.isFullscreen = true
        expect(fullscreenBtn.iconRes).toEqual(R.drawable.ic_fullscreen_exit)
        expect(toggleEvents).toEqual(listOf(true, false))
    }

    it("testCenterPrimarySlotAndLoadingSpinnerShareScaledSizeAcrossLoadingStates", timeoutMs = 10_000L) {
        val overlay = YoutubePlayerOverlay(
            config = YoutubeOverlayConfig(
                showCenterTransport = true,
                showCenterPlayPause = true,
                showCenterRewindFastForward = true
            )
        )
        val host = OverlayHostBox(
            content = Container("player-stage"),
            initialOverlay = overlay
        )
        val sheet = OverlayExtension.defaultStyleSheet()
        host.applyStyleSheet(sheet)

        expect(overlay.centerTransportRow.children.contains(overlay.centerPrimarySlot)).toBe(true)
        expect(overlay.centerPrimarySlot.children.contains(overlay.centerPlayPauseButton)).toBe(true)
        expect(overlay.loadingSpinner.parent === host.persistentOverlayRoot).toBe(true)
        expect(overlay.centerPrimarySlot.style.width).toEqual(CssLength.px(64))
        expect(overlay.centerPrimarySlot.style.height).toEqual(CssLength.px(64))
        expect(overlay.loadingSpinner.style.width).toEqual(CssLength.px(64))
        expect(overlay.loadingSpinner.style.height).toEqual(CssLength.px(64))

        overlay.notifyTargetResize(1280, 720)
        val expectedDp = overlay.currentScaledMetrics?.primaryButtonDp ?: -1
        expect(expectedDp > 64).toBe(true)
        expect(overlay.centerPlayPauseButton.style.width).toEqual(CssLength.px(expectedDp))
        expect(overlay.centerPrimarySlot.style.width).toEqual(CssLength.px(expectedDp))
        expect(overlay.centerPrimarySlot.style.height).toEqual(CssLength.px(expectedDp))
        expect(overlay.loadingSpinner.style.width).toEqual(CssLength.px(expectedDp))
        expect(overlay.loadingSpinner.style.height).toEqual(CssLength.px(expectedDp))

        overlay.setLoadingState(true, "Loading...")
        expect(overlay.loadingSpinner.isVisible).toBe(true)
        expect(overlay.centerPlayPauseButton.isVisible).toBe(false)
        expect(overlay.centerPrimarySlot.isVisible).toBe(true)

        overlay.setLoadingState(false)
        expect(overlay.loadingSpinner.isVisible).toBe(false)
        expect(overlay.centerPlayPauseButton.isVisible).toBe(true)
        expect(overlay.centerPrimarySlot.isVisible).toBe(true)

        val controller = HybridOverlayDifferenceController(
            target = overlay,
            initialMode = HybridOverlayLayoutMode.MEDIUM_LARGE
        )
        controller.updateForSize(widthPx = 390, heightPx = 844, densityScale = 1.0f, backendTarget = BackendTarget.Android)
        expect(overlay.centerPrimarySlot.isVisible).toBe(true)
        controller.updateForSize(widthPx = 1280, heightPx = 720, densityScale = 1.0f, backendTarget = BackendTarget.Android)
        expect(overlay.centerPrimarySlot.isVisible).toBe(true)

        overlay.setMediaPlaybackState(true)
        expect(overlay.playPauseButton.isPlaying).toBe(true)
        expect(MediaOverlayState.from(overlay.state).isPlaying).toBe(true)
        overlay.notifyPointerLeftStage()

        host.dispose()
    }
}
