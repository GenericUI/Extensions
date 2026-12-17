package com.nexustools.genericui.ext.overlay.dsl

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.ext.overlay.HybridOverlayLayoutMode
import com.nexustools.genericui.ext.overlay.MediaOverlayActions
import com.nexustools.genericui.ext.overlay.MediaOverlayState
import com.nexustools.genericui.ext.overlay.OverlayActions
import com.nexustools.genericui.ext.overlay.OverlayButtonVariant
import com.nexustools.genericui.ext.overlay.OverlayExtension
import com.nexustools.genericui.ext.overlay.OverlayHostBox
import com.nexustools.genericui.ext.overlay.OverlayIconType
import com.nexustools.genericui.ext.overlay.OverlayState
import com.nexustools.genericui.ext.overlay.OverlayWindowTitleBarConfig
import com.nexustools.genericui.ext.overlay.YoutubeTimelinePlacement
import com.nexustools.genericui.ext.overlay.res.R
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val youtubeOverlayDslSuite: JestSuiteNode = jestSuite("YoutubeOverlayDslTest") {

    it("testYoutubePlayerOverlayAndButtonDslBuilders", timeoutMs = 10_000L) {

        val root = Container("root")
        var toggledFs: Boolean? = null
        var playPauseCount = 0

        val playBtn = root.overlayPlayPauseButton(
            isPlaying = false,
            variant = OverlayButtonVariant.CENTER_PRIMARY,
            id = "dsl-play"
        ) {
            onPlayPauseToggle = { playPauseCount++ }
        }
        val fsBtn = root.overlayFullscreenButton(
            isFullscreen = false,
            variant = OverlayButtonVariant.CIRCLE_PILL,
            id = "dsl-fs",
            onFullscreenToggle = { toggledFs = it }
        )
        val nextBtn = root.overlayControlButton(
            iconType = OverlayIconType.NEXT,
            variant = OverlayButtonVariant.INNER_PILL,
            id = "dsl-next"
        )

        expect(playBtn.tooltipText).toBeNull()
        expect(fsBtn.tooltipText).toBeNull()
        expect(nextBtn.tooltipText).toBeNull()
        expect(playBtn.iconRes).toEqual(R.drawable.ic_play)
        expect(fsBtn.iconRes).toEqual(R.drawable.ic_fullscreen_enter)
        expect(nextBtn.iconRes).toEqual(R.drawable.ic_next)

        playBtn.triggerClick()
        expect(playPauseCount).toEqual(1)

        fsBtn.triggerClick()
        expect(toggledFs).toEqual(true)
        expect(fsBtn.iconRes).toEqual(R.drawable.ic_fullscreen_exit)

        val standalone = buildYoutubePlayerOverlay(
            state = MediaOverlayState.applyTo(
                OverlayState(title = "DSL Video"),
                MediaOverlayState(durationSec = 180.0)
            ),
            id = "standalone-yt"
        ) {
            val controller = hybridOverlayDifference(
                initialMode = HybridOverlayLayoutMode.SMALL_MOBILE_PORTRAIT
            )
            expect(controller.isCompactMode).toBe(true)
        }
        expect(standalone.titleLabel.text).toEqual("DSL Video")
        expect(standalone.timelinePlacement).toEqual(YoutubeTimelinePlacement.BELOW_CONTROLS)
        standalone.applyStyleSheet(OverlayExtension.defaultStyleSheet())
        expect(standalone.centerPlayPauseButton.isFrosted).toBe(true)
        expect(standalone.centerPlayPauseButton.computedStyle?.backdropFilter).toEqual(CssFilter(blur = CssLength.px(16f), saturate = 1.25f))
        expect(standalone.playPauseButton.isVisible).toBe(false)

        val mounted = root.youtubePlayerOverlay(
            actions = MediaOverlayActions.applyTo(
                OverlayActions(),
                MediaOverlayActions(onPlayPause = { playPauseCount++ })
            ),
            id = "mounted-yt"
        )
        expect(root.children.size).toEqual(4)

        val host = OverlayHostBox(content = Container("video-surface"))
        val attached = host.attachYoutubePlayerOverlay(
            windowTitleBarEnabled = true,
            windowTitleBarConfig = OverlayWindowTitleBarConfig(enabled = true, heightPx = 32, title = "Attached YT"),
            id = "host-yt"
        )
        expect(host.overlay === attached).toBe(true)
        expect(attached.windowTitleBarEnabled).toBe(true)
        expect(host.windowTitleBarEnabled).toBe(true)
        expect(attached.windowTitleBarConfig.title).toEqual("Attached YT")
        expect(attached.timeReadoutLabel.text).toEqual("0:00 / --:--")

        standalone.dispose()
        mounted.dispose()
        host.dispose()
    }
}
