package com.nexustools.genericui.ext.overlay

import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.LayerAlignment
import com.nexustools.genericui.component.layout.LayerConstraint
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.UiTimerScheduler
import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.css.CssPointerEvents
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.overlay.res.R
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssFilter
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


    it("testAll9VectorIconsRegisteredInScopedRAndPureBezierZeroArc") {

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
        val allowedPathCommands = setOf('M', 'L', 'H', 'V', 'C', 'Q', 'Z')
        val pathAttrRegex = Regex("""d\s*=\s*"([^"]+)"""")

        for (type in OverlayIconType.entries) {
            val resId = OverlayIcons.resourceFor(type)
            expect(resId).toEqual(expectedMapping[type])
            expect(resId.canonicalRelativePath).toEqual("gui/ext/ui/overlay/drawable/${resId.name}.svg")
            expect(resId.flatName).toEqual("gui_ext_ui_overlay_drawable_${resId.name}")
            expect(resId.nativeLibraryGroupId).toEqual("genericui-ext-overlay")

            val drawable = Resources.getDrawable(resId)
            expect(drawable).toBeNotNull(); if (drawable == null) throw AssertionError("Expected drawable to be non-null")
            expect(drawable.format).toEqual("svg")
            expect(drawable.viewBoxWidth).toEqual(24f)
            expect(drawable.viewBoxHeight).toEqual(24f)

            val svg = drawable.svgSource
            expect(svg).toBeNotNull(); if (svg == null) throw AssertionError("Expected svg to be non-null")
            expect(svg.contains("<circle", ignoreCase = true)).toBe(false)
            expect(svg.contains("<rect", ignoreCase = true)).toBe(false)
            expect(svg.contains("<ellipse", ignoreCase = true)).toBe(false)
            expect(svg.contains("<polygon", ignoreCase = true)).toBe(false)
            expect(svg.contains("<polyline", ignoreCase = true)).toBe(false)
            expect(svg.contains("<line", ignoreCase = true)).toBe(false)

            val matches = pathAttrRegex.findAll(svg).toList()
            expect(matches.isNotEmpty()).toBe(true)
            for (match in matches) {
                val pathData = match.groupValues[1]
                for (ch in pathData) {
                    if (ch.isLetter()) {
                        expect(ch in allowedPathCommands).toBe(true)
                    }
                }
            }
        }

        val enterSvg = Resources.getDrawable(R.drawable.ic_fullscreen_enter)?.svgSource.orEmpty()
        val exitSvg = Resources.getDrawable(R.drawable.ic_fullscreen_exit)?.svgSource.orEmpty()
        expect(exitSvg).not.toEqual(enterSvg)

    }


    it("testOverlayControlButtonsZeroDefaultTooltipsAndVariants") {

        val sheet = OverlayExtension.defaultStyleSheet()
        val frostedFilter = CssFilter(blur = CssLength.px(16f), saturate = 1.2f)
        val buttons = listOf(
            OverlayControlButtons.play(),
            OverlayControlButtons.pause(),
            OverlayControlButtons.playPause(),
            OverlayControlButtons.rewind(),
            OverlayControlButtons.fastForward(),
            OverlayControlButtons.stop(),
            OverlayControlButtons.next(),
            OverlayControlButtons.previous(),
            OverlayControlButtons.fullscreenEnter(),
            OverlayControlButtons.fullscreenExit(),
            OverlayControlButtons.fullscreenToggle()
        )
        for (btn in buttons) {
            btn.applyStyleSheet(sheet)
            expect(btn.tooltipText).toBeNull()
            expect(btn.hasClass("player-btn")).toBe(true)
            expect(btn.hasClass("player-circle-btn")).toBe(true)
            expect(btn.style.width).toBeNull()
            expect(btn.style.backgroundColor).toBeNull()
            expect(btn.computedStyle?.width).toEqual(CssLength.px(40))
            expect(btn.computedStyle?.height).toEqual(CssLength.px(40))
        }

        val centerPrimary = OverlayControlButton(
            iconType = OverlayIconType.PLAY,
            variant = OverlayButtonVariant.CENTER_PRIMARY,
            backdropFilter = frostedFilter
        ).apply { applyStyleSheet(sheet) }
        expect(centerPrimary.tooltipText).toBeNull()
        expect(centerPrimary.hasClass("player-btn-center-primary")).toBe(true)
        expect(centerPrimary.hasClass("player-btn-frosted")).toBe(true)
        expect(centerPrimary.isFrosted).toBe(true)
        expect(centerPrimary.computedStyle?.width).toEqual(CssLength.px(64))
        expect(centerPrimary.computedStyle?.height).toEqual(CssLength.px(64))
        expect(centerPrimary.getAttribute("data-overlay-role")).toEqual("primary-center-action")
        expect(centerPrimary.computedStyle?.backdropFilter).toEqual(frostedFilter)
        expect(centerPrimary.computedStyle?.backgroundColor).toEqual(RgbaColor(20, 24, 32, 97))
        expect(centerPrimary.computedStyle?.borderColor).toEqual(RgbaColor(255, 255, 255, 56))

        val centerSecondary = OverlayControlButton(
            iconType = OverlayIconType.REWIND,
            variant = OverlayButtonVariant.CENTER_SECONDARY
        ).apply { applyStyleSheet(sheet) }
        expect(centerSecondary.tooltipText).toBeNull()
        expect(centerSecondary.hasClass("player-btn-center-secondary")).toBe(true)
        expect(centerSecondary.isFrosted).toBe(false)
        expect(centerSecondary.computedStyle?.width).toEqual(CssLength.px(56))
        expect(centerSecondary.computedStyle?.height).toEqual(CssLength.px(56))
        expect(centerSecondary.computedStyle?.backdropFilter).toBeNull()

        val innerPillBtn = OverlayControlButton(
            iconType = OverlayIconType.NEXT,
            variant = OverlayButtonVariant.INNER_PILL,
            tooltipText = "Explicit Tooltip"
        ).apply { applyStyleSheet(sheet) }
        expect(innerPillBtn.tooltipText).toEqual("Explicit Tooltip")
        expect(innerPillBtn.hasClass("player-pill-inner-btn")).toBe(true)
        expect(innerPillBtn.computedStyle?.width).toEqual(CssLength.px(32))
        expect(innerPillBtn.computedStyle?.height).toEqual(CssLength.px(32))
        expect(innerPillBtn.computedStyle?.borderWidth).toEqual(CssEdgeLengths.ZERO)
        expect(innerPillBtn.computedStyle?.borderStyle).toEqual(CssBorderStyle.NONE)
        expect(innerPillBtn.computedStyle?.backgroundColor).toEqual(RgbaColor.TRANSPARENT)

        val controlsPill = OverlayControlButtons.createControlsPill().apply { applyStyleSheet(sheet) }
        expect(controlsPill.getAttribute("data-overlay-role")).toEqual("controls-right")
        expect(controlsPill.hasClass("player-controls-pill")).toBe(true)
        expect(controlsPill.computedStyle?.height).toEqual(CssLength.px(40))

        val timePill = OverlayControlButtons.createTimePill("1:23 / 4:56").apply { applyStyleSheet(sheet) }
        expect(timePill.getAttribute("data-overlay-role")).toEqual("time-readout")
        expect(timePill.hasClass("player-time-pill")).toBe(true)
        expect(timePill.computedStyle?.height).toEqual(CssLength.px(40))

        val badge4k = OverlayControlButtons.createOutlinedBadge("4K", id = "badge-4k").apply { applyStyleSheet(sheet) }
        expect(badge4k.tooltipText).toBeNull()
        expect(badge4k.text).toEqual("4K")
        expect(badge4k.hasClass("overlay-active-feature-badge")).toBe(true)
        expect(badge4k.getAttribute("data-overlay-role")).toEqual("outlined-feature-badge")

    }


    it("testPlayPauseAndFullscreenButtonStateSwitching") {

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


    it("testYoutubePlayerOverlayLayersAutoHideCaptionsCursorPopoversAndTimelinePlacement") {

        val overlay = YoutubePlayerOverlay(
            config = YoutubeOverlayConfig(
                showPrevious = true,
                showStop = true,
                showRewind = true,
                showFastForward = true
            )
        )
        val host = OverlayHostBox(
            content = Container("player-stage"),
            initialOverlay = overlay
        )
        val sheet = OverlayExtension.defaultStyleSheet()
        host.applyStyleSheet(sheet)
        val cursorEvents = mutableListOf<Boolean>()
        overlay.onCursorVisibilityChanged = { cursorEvents.add(it) }

        val builtInButtons = listOf(
            overlay.previousButton,
            overlay.playPauseButton,
            overlay.stopButton,
            overlay.rewindButton,
            overlay.fastForwardButton,
            overlay.nextButton,
            overlay.fullscreenButton,
            overlay.centerPreviousButton,
            overlay.centerRewindButton,
            overlay.centerPlayPauseButton,
            overlay.centerStopButton,
            overlay.centerFastForwardButton,
            overlay.centerNextButton
        )
        for (btn in builtInButtons) {
            expect(btn.tooltipText).toBeNull()
        }

        // Layer structure
        val hudConstraint = overlay.getLayerConstraint(overlay.hudControlsContainer)
        val subConstraint = overlay.getEffectiveLayerConstraint(overlay.subtitleBanner)
        expect(hudConstraint?.zIndex).toEqual(10)
        expect(subConstraint?.zIndex).toEqual(15)
        expect(subConstraint?.alignment).toEqual(LayerAlignment.BOTTOM_CENTER)
        expect(subConstraint?.passThroughPointerEvents == true).toBe(true)
        expect(overlay.subtitleBanner.parent === host.persistentOverlayRoot).toBe(true)
        expect(overlay.loadingSpinner.parent === host.persistentOverlayRoot).toBe(true)
        expect(overlay.hudControlsContainer.getAttribute("data-overlay-role")).toEqual("controls-layer")
        expect(overlay.subtitleBanner.getAttribute("data-overlay-role")).toEqual("caption-banner")
        expect(overlay.topBar.getAttribute("data-overlay-role")).toEqual("top-bar")
        expect(overlay.centerZone.getAttribute("data-overlay-role")).toEqual("center-zone")
        expect(overlay.bottomBar.getAttribute("data-overlay-role")).toEqual("bottom-bar")
        expect(overlay.timelineContainer.getAttribute("data-overlay-role")).toEqual("seek-container")
        expect(overlay.seekHoverBubble.getAttribute("data-overlay-role")).toEqual("hover-bubble")
        expect(overlay.leftControlsRow.getAttribute("data-overlay-role")).toEqual("controls-left")
        expect(overlay.rightControlsRow.getAttribute("data-overlay-role")).toEqual("controls-right")
        expect(overlay.timePillContainer.getAttribute("data-overlay-role")).toEqual("time-readout")
        expect(overlay.autoHideController.targetComponent === overlay).toBe(true)
        expect(overlay.hasClass("overlay-fading-root")).toBe(true)

        // Persistent captions survive HUD auto-hide in persistentOverlayRoot while fading overlay uses .hidden
        overlay.setSubtitleCueText("Subtitles stay visible")
        expect(overlay.subtitleBanner.isVisible).toBe(true)
        expect(overlay.subtitleBannerLabel.text).toEqual("Subtitles stay visible")
        expect(overlay.subtitleBanner.getAttribute("data-overlay-role")).toEqual("caption-banner")
        expect(overlay.subtitleBanner.style.backgroundColor).toBeNull()
        expect(overlay.subtitleBanner.computedStyle?.backgroundColor).toEqual(RgbaColor(0, 0, 0, 148))
        expect(overlay.subtitleBanner.computedStyle?.backdropFilter).toEqual(CssFilter.blur(CssLength.px(12f)))
        expect(overlay.subtitleBanner.computedStyle?.borderRadius).toEqual(CssCornerRadii.px(8))
        expect(overlay.subtitleBanner.computedStyle?.pointerEventsEnabled).toEqual(false)

        overlay.hideHud(instant = true)
        expect(overlay.isHudVisible).toBe(false)
        expect(overlay.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(true)
        expect(overlay.hasClass(AutoHideController.INSTANT_FADE_CLASS)).toBe(true)
        expect(kotlin.math.abs((overlay.computedStyle?.opacity ?: -1f) - (0.0f)) <= (0.001f)).toBe(true)
        expect(overlay.computedStyle?.pointerEventsEnabled).toEqual(false)
        expect(overlay.computedStyle?.cursor).toEqual(CssCursor.NONE)
        expect(host.persistentOverlayRoot.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(false)
        expect(kotlin.math.abs((host.persistentOverlayRoot.computedStyle?.opacity ?: -1f) - (1.0f)) <= (0.001f)).toBe(true)
        expect(overlay.subtitleBanner.isVisible).toBe(true)
        expect(overlay.isCursorVisible).toBe(false)
        expect(overlay.hasClass("hud-cursor-hidden")).toBe(true)
        expect(cursorEvents).toEqual(listOf(false))

        overlay.notifyUserActivity()
        expect(overlay.isHudVisible).toBe(true)
        expect(overlay.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(false)
        expect(kotlin.math.abs((overlay.computedStyle?.opacity ?: -1f) - (1.0f)) <= (0.001f)).toBe(true)
        expect(overlay.computedStyle?.pointerEventsEnabled).toEqual(true)
        expect(overlay.isCursorVisible).toBe(true)
        expect(overlay.hasClass("hud-cursor-hidden")).toBe(false)
        expect(cursorEvents).toEqual(listOf(false, true))

        // Popover management pins autoHideController
        val settingsPanel = Container("settings-popover")
        overlay.registerPopoverLayer("settings", settingsPanel)
        expect(settingsPanel.isVisible).toBe(false)
        expect(overlay.autoHideController.isPinned).toBe(false)

        overlay.setPopoverOpen("settings", true)
        expect(settingsPanel.isVisible).toBe(true)
        expect(overlay.isPopoverOpen("settings")).toBe(true)
        expect(overlay.autoHideController.isPinned).toBe(true)
        expect(overlay.getAttribute("popupOpen")).toEqual("true")
        overlay.hideHud(instant = true)
        expect(overlay.isHudVisible).toBe(true)

        overlay.closeAllPopovers()
        expect(settingsPanel.isVisible).toBe(false)
        expect(overlay.isAnyPopoverOpen).toBe(false)
        expect(overlay.autoHideController.isPinned).toBe(false)
        expect(overlay.getAttribute("popupOpen")).toEqual("false")

        // Hover bubble clamping [2%..98%]
        overlay.showTimelineHover(0.0, "0:00")
        expect(overlay.seekHoverBubble.isVisible).toBe(true)
        expect(overlay.seekHoverLabel.text).toEqual("0:00")
        expect(overlay.seekHoverBubble.getAttribute("data-overlay-role")).toEqual("hover-bubble")
        expect(overlay.seekHoverBubble.style.backgroundColor).toBeNull()
        expect(overlay.seekHoverBubble.computedStyle?.backgroundColor).toEqual(RgbaColor(15, 18, 26, 171))
        expect(overlay.seekHoverBubble.computedStyle?.backdropFilter).toEqual(CssFilter.blur(CssLength.px(10f)))
        expect(overlay.seekHoverBubble.computedStyle?.borderWidth).toEqual(CssEdgeLengths.px(1))
        expect(overlay.seekHoverBubble.computedStyle?.borderRadius).toEqual(CssCornerRadii.px(8))
        expect(overlay.seekHoverBubble.computedStyle?.pointerEventsEnabled).toEqual(false)
        expect(overlay.seekHoverBubble.getAttribute("layerLeftPercent")).toEqual("2.0")

        overlay.showTimelineHover(1.0, "10:00")
        expect(overlay.seekHoverLabel.text).toEqual("10:00")
        expect(overlay.seekHoverBubble.getAttribute("layerLeftPercent")).toEqual("98.0")

        overlay.showTimelineHover(0.5, "5:00")
        expect(overlay.seekHoverBubble.getAttribute("layerLeftPercent")).toEqual("50.0")

        overlay.hideTimelineHover()
        expect(overlay.seekHoverBubble.isVisible).toBe(false)

        // Timeline placement ordering
        overlay.setTimelinePlacement(YoutubeTimelinePlacement.ABOVE_CONTROLS)
        expect(overlay.bottomBar.children.indexOf(overlay.timelineContainer) <
                overlay.bottomBar.children.indexOf(overlay.controlsRow)).toBe(true)
        overlay.setTimelinePlacement(YoutubeTimelinePlacement.BELOW_CONTROLS)
        expect(overlay.bottomBar.children.indexOf(overlay.controlsRow) <
                overlay.bottomBar.children.indexOf(overlay.timelineContainer)).toBe(true)

        // State synchronization
        overlay.updateState(
            OverlayState(
                title = "Episode 1",
                subtitle = "1080p",
                statusText = "Buffering...",
                isPlaying = true,
                isLoading = true,
                positionSec = 65.0,
                durationSec = 600.0,
                isFullscreen = true,
                subtitleCueText = "Updated cue"
            )
        )
        expect(overlay.titleLabel.text).toEqual("Episode 1")
        expect(overlay.subtitleLabel.text).toEqual("1080p")
        expect(overlay.statusLabel.text).toEqual("Buffering...")
        expect(overlay.loadingSpinner.isVisible).toBe(true)
        expect(overlay.centerPlayPauseButton.isVisible).toBe(false)
        expect(overlay.playPauseButton.iconRes).toEqual(R.drawable.ic_pause)
        expect(overlay.fullscreenButton.iconRes).toEqual(R.drawable.ic_fullscreen_exit)
        expect(overlay.timeReadoutLabel.text).toEqual("1:05 / 10:00")
        expect(overlay.subtitleBannerLabel.text).toEqual("Updated cue")

        host.dispose()

    }


    it("testHybridOverlayDifferenceControllerSmallMobilePortraitVsMediumLarge") {

        val overlay = YoutubePlayerOverlay()
        val sheet = OverlayExtension.defaultStyleSheet()
        overlay.applyStyleSheet(sheet)
        val modeHistory = mutableListOf<HybridOverlayLayoutMode>()
        val controller = HybridOverlayDifferenceController(
            overlay = overlay,
            initialMode = HybridOverlayLayoutMode.MEDIUM_LARGE,
            onLayoutModeChanged = { modeHistory.add(it) }
        )

        // Initial MEDIUM_LARGE state
        expect(controller.currentMode).toEqual(HybridOverlayLayoutMode.MEDIUM_LARGE)
        expect(controller.isCompactMode).toBe(false)
        expect(overlay.timelinePlacement).toEqual(YoutubeTimelinePlacement.ABOVE_CONTROLS)
        expect(overlay.playPauseButton.isVisible).toBe(true)
        expect(overlay.centerTransportRow.isVisible).toBe(false)
        expect(overlay.centerPlayPauseButton.isFrosted).toBe(false)
        expect(overlay.centerPlayPauseButton.computedStyle?.backdropFilter).toBeNull()

        // Switch to SMALL_MOBILE_PORTRAIT on mobile portrait
        controller.updateForSize(
            widthPx = 390,
            heightPx = 844,
            densityScale = 1.0f,
            backendTarget = BackendTarget.Android
        )
        expect(controller.currentMode).toEqual(HybridOverlayLayoutMode.SMALL_MOBILE_PORTRAIT)
        expect(controller.isCompactMode).toBe(true)
        expect(overlay.timelinePlacement).toEqual(YoutubeTimelinePlacement.BELOW_CONTROLS)
        expect(overlay.centerTransportRow.isVisible).toBe(true)
        expect(overlay.centerRewindButton.isVisible).toBe(true)
        expect(overlay.centerPlayPauseButton.isVisible).toBe(true)
        expect(overlay.centerFastForwardButton.isVisible).toBe(true)
        expect(overlay.centerRewindButton.computedStyle?.width).toEqual(CssLength.px(56))
        expect(overlay.centerPlayPauseButton.computedStyle?.width).toEqual(CssLength.px(64))
        expect(overlay.centerFastForwardButton.computedStyle?.width).toEqual(CssLength.px(56))

        val expectedBackdrop = CssFilter(blur = CssLength.px(16f), saturate = 1.2f)
        val expectedFill = RgbaColor(20, 24, 32, 97)
        val expectedBorder = RgbaColor(255, 255, 255, 56)
        for (centerBtn in listOf(
            overlay.centerRewindButton,
            overlay.centerPlayPauseButton,
            overlay.centerFastForwardButton
        )) {
            expect(centerBtn.isFrosted).toBe(true)
            expect(centerBtn.hasClass("player-btn-frosted")).toBe(true)
            expect(centerBtn.computedStyle?.backdropFilter).toEqual(expectedBackdrop)
            expect(centerBtn.computedStyle?.backgroundColor).toEqual(expectedFill)
            expect(centerBtn.computedStyle?.borderTopColor).toEqual(expectedBorder)
        }
        expect(overlay.playPauseButton.isVisible).toBe(false)
        expect(overlay.rewindButton.isVisible).toBe(false)
        expect(overlay.fastForwardButton.isVisible).toBe(false)

        // Resize via overlay.notifyTargetResize back to wide desktop/web
        overlay.notifyTargetResize(1280, 720)
        expect(controller.currentMode).toEqual(HybridOverlayLayoutMode.MEDIUM_LARGE)
        expect(overlay.timelinePlacement).toEqual(YoutubeTimelinePlacement.ABOVE_CONTROLS)
        expect(overlay.playPauseButton.isVisible).toBe(true)
        expect(overlay.centerTransportRow.isVisible).toBe(false)
        expect(overlay.centerRewindButton.isFrosted).toBe(false)
        expect(overlay.centerPlayPauseButton.isFrosted).toBe(false)
        expect(overlay.centerFastForwardButton.isFrosted).toBe(false)
        expect(overlay.centerRewindButton.computedStyle?.backdropFilter).toBeNull()
        expect(overlay.centerPlayPauseButton.computedStyle?.backdropFilter).toBeNull()
        expect(overlay.centerFastForwardButton.computedStyle?.backdropFilter).toBeNull()
        expect(modeHistory).toEqual(listOf(
                HybridOverlayLayoutMode.MEDIUM_LARGE,
                HybridOverlayLayoutMode.SMALL_MOBILE_PORTRAIT,
                HybridOverlayLayoutMode.MEDIUM_LARGE
            ))

        // Resize to narrow web/desktop portrait
        overlay.notifyTargetResize(480, 720)
        expect(controller.currentMode).toEqual(HybridOverlayLayoutMode.SMALL_MOBILE_PORTRAIT)
        expect(overlay.timelinePlacement).toEqual(YoutubeTimelinePlacement.BELOW_CONTROLS)

        overlay.dispose()

    }


    it("testOverlayFullscreenButton4ArrowSwitchingDrivenByOverlayStateAndWindowFullscreenCallbacks") {

        val enterSvg = Resources.getDrawable(R.drawable.ic_fullscreen_enter)?.svgSource.orEmpty()
        val exitSvg = Resources.getDrawable(R.drawable.ic_fullscreen_exit)?.svgSource.orEmpty()
        expect(enterSvg.contains("M4 4H9.5")).toBe(true)
        expect(exitSvg.contains("M3.5 4.9L4.9 3.5")).toBe(true)

        val sheet = OverlayExtension.defaultStyleSheet()
        val customBtnToggles = mutableListOf<Boolean>()
        val customFullscreenBtn = OverlayFullscreenButton(
            isFullscreen = false,
            variant = OverlayButtonVariant.CIRCLE_PILL
        ) { next ->
            customBtnToggles.add(next)
        }.apply {
            addClass("app-custom-fullscreen-btn")
        }

        val customOverlay = object : AbstractOverlay(tagName = "custom-fullscreen-overlay") {}
        customOverlay.addElement(customFullscreenBtn, LayerConstraint.float(alignment = LayerAlignment.BOTTOM_END))

        val ytOverlay = YoutubePlayerOverlay()
        val host = OverlayHostBox(
            content = Container("video-stage").apply {
                style.width = CssLength.px(1280)
                style.height = CssLength.px(720)
            },
            initialOverlay = customOverlay
        )
        host.applyStyleSheet(sheet)

        expect(customFullscreenBtn.hasClass("gui-overlay-control-btn")).toBe(true)
        expect(customFullscreenBtn.hasClass("app-custom-fullscreen-btn")).toBe(true)
        expect(customFullscreenBtn.computedStyle?.width).toEqual(CssLength.px(40))
        expect(customFullscreenBtn.computedStyle?.height).toEqual(CssLength.px(40))
        expect(customFullscreenBtn.iconRes).toEqual(R.drawable.ic_fullscreen_enter)
        expect(customFullscreenBtn.iconType).toEqual(OverlayIconType.FULLSCREEN_ENTER)
        expect(customFullscreenBtn.getAttribute("data-fullscreen")).toEqual("false")
        expect(customFullscreenBtn.getAttribute("aria-pressed")).toEqual("false")

        // Overlay state updates switch every descendant OverlayFullscreenButton without invoking onFullscreenToggle
        customOverlay.updateState(OverlayState(isFullscreen = true))
        expect(customFullscreenBtn.isFullscreen).toBe(true)
        expect(customFullscreenBtn.iconRes).toEqual(R.drawable.ic_fullscreen_exit)
        expect(customFullscreenBtn.iconType).toEqual(OverlayIconType.FULLSCREEN_EXIT)
        expect(customFullscreenBtn.getAttribute("data-fullscreen")).toEqual("true")
        expect(customFullscreenBtn.getAttribute("aria-pressed")).toEqual("true")
        expect(customBtnToggles.isEmpty()).toBe(true)

        customOverlay.updateState(OverlayState(isFullscreen = false))
        expect(customFullscreenBtn.isFullscreen).toBe(false)
        expect(customFullscreenBtn.iconRes).toEqual(R.drawable.ic_fullscreen_enter)
        expect(customFullscreenBtn.iconType).toEqual(OverlayIconType.FULLSCREEN_ENTER)
        expect(customBtnToggles.isEmpty()).toBe(true)

        // Attached Window fullscreen transitions drive AbstractOverlay.syncFullscreenButtons via onFullscreenChanged
        val window = Window("Fullscreen Sync Window")
        window.setContent(host)
        window.setFullscreen(true)
        expect(customOverlay.state.isFullscreen).toBe(true)
        expect(customFullscreenBtn.isFullscreen).toBe(true)
        expect(customFullscreenBtn.iconRes).toEqual(R.drawable.ic_fullscreen_exit)
        expect(customBtnToggles.isEmpty()).toBe(true)

        window.setFullscreen(false)
        expect(customOverlay.state.isFullscreen).toBe(false)
        expect(customFullscreenBtn.isFullscreen).toBe(false)
        expect(customFullscreenBtn.iconRes).toEqual(R.drawable.ic_fullscreen_enter)
        expect(customBtnToggles.isEmpty()).toBe(true)

        // Attaching YoutubePlayerOverlay while window is already fullscreen syncs its fullscreenButton immediately
        val ytToggles = mutableListOf<Boolean>()
        ytOverlay.onFullscreenToggle = { ytToggles.add(it) }
        window.setFullscreen(true)
        host.attachOverlay(ytOverlay)
        expect(ytOverlay.state.isFullscreen).toBe(true)
        expect(ytOverlay.fullscreenButton.isFullscreen).toBe(true)
        expect(ytOverlay.fullscreenButton.iconRes).toEqual(R.drawable.ic_fullscreen_exit)
        expect(ytToggles.isEmpty()).toBe(true)

        window.setFullscreen(false)
        expect(ytOverlay.state.isFullscreen).toBe(false)
        expect(ytOverlay.fullscreenButton.isFullscreen).toBe(false)
        expect(ytOverlay.fullscreenButton.iconRes).toEqual(R.drawable.ic_fullscreen_enter)
        expect(ytToggles.isEmpty()).toBe(true)

        window.dispose()
        host.dispose()

    }
}
