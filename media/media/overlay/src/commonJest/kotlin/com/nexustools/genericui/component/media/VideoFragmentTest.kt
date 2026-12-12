package com.nexustools.genericui.component.media

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.UiTimerScheduler
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.enums.window.TitleBarControlsPlacement
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.overlay.DefaultWindowTitleBarOverlay
import com.nexustools.genericui.ext.overlay.OverlayExtension
import com.nexustools.genericui.ext.overlay.OverlayHostBox
import com.nexustools.genericui.ext.overlay.OverlayWindowTitleBarConfig
import com.nexustools.genericui.window.WindowChromePreference
import com.nexustools.genericui.ext.overlay.YoutubePlayerOverlay
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.TitleCapabilities
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private fun createTestWindow(
    title: String = "Video Fragment Window",
    capabilities: TitleCapabilities = TitleCapabilities(
        isTitleBarRequired = true,
        defaultControlsPlacement = TitleBarControlsPlacement.LEADING,
        prefersTranslucentCustomTitleBarBackdrop = true
    )
): Window = object : Window(title = title) {
    override val titleCapabilities: TitleCapabilities = capabilities
}

@JestSuite
val videoFragmentSuite: JestSuiteNode = jestSuite("VideoFragmentTest") {
    beforeEach {

        UiTimerScheduler.clearAllTimers()

    }

    afterEach {

        UiTimerScheduler.clearAllTimers()

    }

    it("testVideoFragmentImplementsPlayerContractAndTrackDelegation", timeoutMs = 10_000L) {

        val fragment = VideoFragment(sourceUrl = "https://example.com/initial.mp4")
        val player: Player = fragment

        expect(player.sourceUrl).toEqual("https://example.com/initial.mp4")
        expect(fragment.windowChromePreference).toBe(WindowChromePreference.CUSTOM_OVERLAY_CHROME)
        expect(fragment.overlayHost is OverlayHostBox).toBe(true)
        expect(fragment.windowTitleBarEnabled).toBe(true)
        expect(fragment.getAttribute("borderRadiusPx")).toEqual("0")
        expect(fragment.overlayHost.getAttribute("borderRadiusPx")).toEqual("0")
        fragment.applyStyleSheet(MediaExtension.defaultStyleSheet())
        expect(fragment.computedStyle?.borderRadius?.topLeft?.resolvePx() ?: 0f).toEqual(0f)
        expect(fragment.overlayHost.computedStyle?.borderRadius?.topLeft?.resolvePx() ?: 0f).toEqual(0f)

        var playChanges = 0
        var lastPlaying: Boolean? = null
        var lastTimeUpdate: Double? = null
        var lastDuration: Double? = null
        var lastBuffering: Boolean? = null
        var lastEnded = false
        var lastError: String? = null

        player.onPlayingStateChanged = {
            playChanges++
            lastPlaying = it
        }
        player.onTimeUpdate = { lastTimeUpdate = it }
        player.onDurationChanged = { lastDuration = it }
        player.onBufferingChanged = { lastBuffering = it }
        player.onEnded = { lastEnded = true }
        player.onError = { lastError = it }

        player.setSource(
            "https://example.com/episode.mp4",
            MediaSourceOptions(seekOffsetSeconds = 12.0, durationOverrideSeconds = 300.0)
        )
        expect(player.sourceUrl).toEqual("https://example.com/episode.mp4")
        expect(player.seekOffsetSeconds).toEqual(12.0)
        expect(player.durationOverrideSeconds).toEqual(300.0)
        expect(fragment.positionMs).toEqual(12_000L)
        expect(fragment.durationMs).toEqual(300_000L)
        expect(lastDuration).toEqual(300.0)

        player.play()
        expect(player.isPlaying).toBe(true)
        expect(fragment.videoPlayer.isPlaying).toBe(true)
        expect(lastPlaying).toEqual(true)
        expect(playChanges >= 1).toBe(true)

        player.pause()
        expect(player.isPlaying).toBe(false)
        expect(lastPlaying).toEqual(false)

        player.togglePlayPause()
        expect(player.isPlaying).toBe(true)

        player.seekTo(45.5)
        expect(player.currentTimeSeconds).toEqual(45.5)
        expect(lastTimeUpdate).toEqual(45.5)
        expect(fragment.positionMs).toEqual(45_500L)

        player.skipDelta(4.5)
        expect(player.currentTimeSeconds).toEqual(50.0)
        expect(fragment.positionMs).toEqual(50_000L)

        player.volume = 0.45f
        expect(fragment.videoPlayer.volume).toEqual(0.45f)
        player.isMuted = true
        expect(fragment.videoPlayer.isMuted).toBe(true)
        player.playbackSpeed = 1.5f
        expect(fragment.videoPlayer.playbackSpeed).toEqual(1.5f)
        player.preloadMode = MediaPreloadMode.METADATA
        expect(fragment.videoPlayer.preloadMode).toEqual(MediaPreloadMode.METADATA)
        player.adaptivePreloadBufferingEnabled = false
        expect(fragment.videoPlayer.adaptivePreloadBufferingEnabled).toBe(false)
        player.keepScreenOn = false
        expect(fragment.videoPlayer.keepScreenOn).toBe(false)
        fragment.resizeMode = VideoResizeMode.FILL
        expect(fragment.videoPlayer.resizeMode).toEqual(VideoResizeMode.FILL)

        player.setBufferingState(true)
        expect(player.isBuffering).toBe(true)
        expect(lastBuffering).toEqual(true)
        player.updateBufferedRanges(listOf(0.0 to 90.0))
        expect(player.bufferedRanges).toEqual(listOf(0.0 to 90.0))
        expect(player.bufferedEndSeconds).toEqual(90.0)

        // Track & subtitle helpers delegate through VideoPlayer / VideoOverlayHost
        fragment.setAudioTracks(
            listOf(
                MediaTrackInfo(id = "en", label = "English", language = "en", isSelected = true),
                MediaTrackInfo(id = "es", label = "Spanish", language = "es", isSelected = false)
            )
        )
        expect(fragment.audioTracks.size).toEqual(2)
        expect(fragment.getSelectedAudioTrackId()).toEqual("en")
        expect(fragment.selectAudioTrack("es")).toBe(true)
        expect(fragment.getSelectedAudioTrackId()).toEqual("es")

        fragment.addExternalSubtitleTrack("English CC", "en", "https://example.com/en.vtt")
        expect(fragment.subtitleTracks.size).toEqual(1)
        fragment.loadSubtitleContent(
            """
            WEBVTT

            1
            00:00:40.000 --> 00:00:55.000
            Delegated caption cue
            """.trimIndent()
        )
        expect(fragment.getActiveSubtitleCueText()).toEqual("Delegated caption cue")
        expect(fragment.subtitleCues.isNotEmpty()).toBe(true)
        expect(fragment.selectSubtitleTrack(null)).toBe(true)
        expect(fragment.getSelectedSubtitleTrackId()).toBeNull()

        player.onEnded?.invoke()
        expect(lastEnded).toBe(true)
        player.onError?.invoke("network")
        expect(lastError).toEqual("network")

        player.stop()
        expect(player.isPlaying).toBe(false)
        expect(player.currentTimeSeconds).toEqual(0.0)

        fragment.dispose()
        expect(fragment.isDisposed).toBe(true)
        expect(fragment.overlayHost.isDisposed).toBe(true)
        expect(fragment.videoPlayer.isDisposed).toBe(true)

    }

    it("testUndecoratedWindowIntegrationDefaultAndCustomOverlaysAndWindowedVsFullscreenTitleBar", timeoutMs = 10_000L) {

        val window = createTestWindow(title = "Cinema Player").apply {
            setTitleBar(TitleBar())
        }
        val fragment = VideoFragment(sourceUrl = "https://example.com/cinema.mp4")

        // Detached: windowed titlebar remains hidden
        expect(fragment.windowTitleBar.isVisible).toBe(false)
        expect(fragment.windowTitleBar.effectiveHeightPx).toEqual(0)

        // Hosting VideoFragment sets undecorated=true and clears native TitleBar while embedding overlay titlebar
        window.setFragment(fragment)
        expect(window.isUndecorated).toBe(true)
        expect(window.getTitleBar()).toBeNull()
        expect(fragment.windowTitleBarEnabled).toBe(true)
        expect(fragment.windowTitleBar.isVisible).toBe(true)
        expect(fragment.windowTitleBar.effectiveHeightPx).toEqual(32)
        expect(fragment.windowTitleBar.titleLabel.text).toEqual("Cinema Player")
        fragment.applyStyleSheet(OverlayExtension.defaultStyleSheet())
        expect(fragment.windowTitleBar.hasClass("gui-overlay-titlebar-blurred")).toBe(true)
        expect(fragment.windowTitleBar.computedStyle?.backdropFilter?.blur).toEqual(CssLength.px(22f))
        expect(fragment.windowTitleBar.resolvedControlsPlacement).toEqual(TitleBarControlsPlacement.LEADING)
        expect(fragment.overlay).toBeNull()
        val mountedDefault = fragment.overlayHost.overlayRoot.children.firstOrNull() as? DefaultWindowTitleBarOverlay
        expect(mountedDefault).toBeNotNull(); if (mountedDefault == null) throw AssertionError("Expected mountedDefault to be non-null")

        // Attach YoutubePlayerOverlay via normal overlay API -> embeds same windowed titlebar and offsets topBar
        val ytOverlay = YoutubePlayerOverlay()
        val returnedHost = fragment.attachVideoOverlay(ytOverlay)
        expect(returnedHost === fragment.overlayHost).toBe(true)
        expect(fragment.overlay === ytOverlay).toBe(true)
        expect(fragment.windowTitleBar === ytOverlay.windowTitleBar).toBe(true)
        expect(ytOverlay.windowTitleBarEnabled).toBe(true)
        expect(ytOverlay.windowTitleBar.isVisible).toBe(true)
        expect(ytOverlay.topBar.getAttribute("data-titlebar-offset-px")).toEqual("32")
        expect(ytOverlay.topBar.style.marginTop).toEqual(CssLength.px(32))

        // Fullscreen via window.setFullscreen(true) hides embedded titlebar & collapses topBar offset to 0px
        window.setFullscreen(true)
        expect(fragment.windowTitleBar.isVisible).toBe(false)
        expect(fragment.windowTitleBar.effectiveHeightPx).toEqual(0)
        expect(ytOverlay.topBar.getAttribute("data-titlebar-offset-px")).toEqual("0")
        expect(ytOverlay.topBar.style.marginTop).toEqual(CssLength.px(0))

        // Exit fullscreen restores embedded titlebar & 32px topBar offset
        window.setFullscreen(false)
        expect(fragment.windowTitleBar.isVisible).toBe(true)
        expect(fragment.windowTitleBar.effectiveHeightPx).toEqual(32)
        expect(ytOverlay.topBar.getAttribute("data-titlebar-offset-px")).toEqual("32")
        expect(ytOverlay.topBar.style.marginTop).toEqual(CssLength.px(32))

        // Fragment.setFullscreen(true/false) and VideoPlayer.setFullscreen(true/false) also update cleanly
        fragment.setFullscreen(true)
        expect(fragment.windowTitleBar.isVisible).toBe(false)
        fragment.setFullscreen(false)
        expect(fragment.windowTitleBar.isVisible).toBe(true)

        fragment.videoPlayer.setFullscreen(true)
        expect(fragment.windowTitleBar.isVisible).toBe(false)
        expect(fragment.windowTitleBar.effectiveHeightPx).toEqual(0)
        fragment.setFullscreen(false)
        expect(fragment.windowTitleBar.isVisible).toBe(true)
        expect(fragment.windowTitleBar.effectiveHeightPx).toEqual(32)

        // WindowState.FULLSCREEN also hides the embedded titlebar
        window.setWindowState(WindowState.FULLSCREEN)
        expect(fragment.windowTitleBar.isVisible).toBe(false)
        window.setWindowState(WindowState.NORMAL)
        expect(fragment.windowTitleBar.isVisible).toBe(true)

        // Detaching overlay preserves DefaultWindowTitleBarOverlay in windowed mode
        fragment.detachVideoOverlay()
        expect(fragment.overlay).toBeNull()
        expect(fragment.windowTitleBar.isVisible).toBe(true)
        expect(fragment.windowTitleBar.effectiveHeightPx).toEqual(32)

        // withOverlay returns VideoFragment for fluent chaining & custom config updates live
        val chained = fragment.withOverlay(YoutubePlayerOverlay())
        expect(chained === fragment).toBe(true)
        fragment.windowTitleBarConfig = OverlayWindowTitleBarConfig(
            enabled = true,
            heightPx = 38,
            title = "Custom Stream Header"
        )
        expect(fragment.windowTitleBar.effectiveHeightPx).toEqual(38)
        expect(fragment.windowTitleBar.titleLabel.text).toEqual("Custom Stream Header")

        // Transitioning back to a normal Fragment restores decorated window state
        val regularFragment = Fragment()
        window.setFragment(regularFragment)
        expect(window.isUndecorated).toBe(false)

        window.close()

    }
}
