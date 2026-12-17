@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.media.desktop.libvlc

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.AudioAnalyzerConfig
import com.nexustools.genericui.component.media.AudioFftSize
import com.nexustools.genericui.component.media.AudioPlayer
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.component.media.Player
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.desktop.DesktopVlcMediaExtensionProvider
import com.nexustools.genericui.nativeimpl.media.AudioPlayerNativeImpl
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import platform.posix.SEEK_END
import platform.posix.SEEK_SET
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fseek
import platform.posix.ftell
import platform.posix.usleep
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

/**
 * Tests `:extensions:media` desktop LibVLC playback, BGRA frame pool acquisition, and
 * [AudioAnalyzer] attachment using the shared `extensions/media/test.mp4` asset.
 */

private fun resolveMediaExtensionTestMp4Path(): String {
    val candidates = listOf(
        "test.mp4",
        "extensions/media/media/test.mp4",
        "../extensions/media/media/test.mp4",
        "../../extensions/media/media/test.mp4",
        "../../../extensions/media/media/test.mp4",
        "extensions\\media\\media\\test.mp4",
        "..\\..\\test.mp4",
        "..\\..\\..\\test.mp4",
        "../test.mp4",
        "../../test.mp4",
        "../../../test.mp4"
    )
    for (path in candidates) {
        val fp = fopen(path, "rb")
        if (fp != null) {
            fclose(fp)
            return path
        }
    }
    return "extensions/media/media/test.mp4"
}

@JestSuite
val desktopLibVlcTestMp4PlaybackSuite: JestSuiteNode = jestSuite("DesktopLibVlcTestMp4PlaybackTest") {
    afterEach {
        MediaExtension.resetProvidersForTest()
    }

    it("testMediaExtensionTestMp4AssetExistsAndHasValidIsoBmffHeader", timeoutMs = 20_000L) {
        memScoped {
                val path = resolveMediaExtensionTestMp4Path()
                val fp = fopen(path, "rb")
                expect(fp).toBeNotNull(); if (fp == null) throw AssertionError("Expected fp to be non-null")
                try {
                    fseek(fp, 0, SEEK_END)
                    val fileSize = ftell(fp)
                    expect(fileSize > 100_000L).toBe(true)

                    fseek(fp, 0, SEEK_SET)
                    val header = allocArray<ByteVar>(12)
                    val readCount = fread(header, 1u, 12u, fp)
                    expect(readCount.toLong()).toEqual(12L)
                    // Bytes 4..7 must be 'ftyp'
                    expect(header[4]).toEqual('f'.code.toByte())
                    expect(header[5]).toEqual('t'.code.toByte())
                    expect(header[6]).toEqual('y'.code.toByte())
                    expect(header[7]).toEqual('p'.code.toByte())
                } finally {
                    fclose(fp)
                }
            }
    }


    it("testDesktopVlcProviderHasNoClassOrTagFastPathsAndVideoWidgetMarksStageRoot", timeoutMs = 20_000L) {

        DesktopVlcMediaExtensionProvider.install("Desktop")
        val genericControlWidget = DesktopNativeWidget("Desktop", "div").apply {
            attributes["htmlTag"] = "genericui:expanding-volume-slider"
            rebuildClassTokensCache("seek-bar expanding-volume-slider expanding-volume-pill desktop-web-video-overlay")
        }
        expect(genericControlWidget.isInsideIsolatedStageSubtree()).toBe(false)

        val videoWidget = DesktopNativeWidget("Desktop", "libvlc-video")
        val videoImpl = DesktopLibVlcVideoPlayerImpl(nativeWidget = videoWidget, platformName = "Desktop")
        try {
            expect(videoWidget.isIsolatedStageSubtreeRoot).toBe(true)
            expect(videoWidget.isInsideIsolatedStageSubtree()).toBe(true)
        } finally {
            videoImpl.dispose()
        }

    }


    it("testDesktopLibVlcVideoPlayerDecodesFramesAndPopulatesBgraSurfaceFromTestMp4", timeoutMs = 20_000L) {

        DesktopVlcMediaExtensionProvider.install("Desktop")
        val path = resolveMediaExtensionTestMp4Path()
        val widget = DesktopNativeWidget("Desktop", "libvlc-video")
        val playerImpl = DesktopLibVlcVideoPlayerImpl(nativeWidget = widget, platformName = "Desktop")
        val analyzer = AudioAnalyzer(AudioAnalyzerConfig(fftSize = AudioFftSize.FFT_1024))
        try {
            playerImpl.setMuted(true)
            playerImpl.attachAudioAnalyzer(analyzer)
            playerImpl.setSource(path, MediaSourceOptions(seekOffsetSeconds = 0.0))
            playerImpl.play()

            var attempts = 0
            while (attempts < 120 && playerImpl.frameSwapCounter <= 0L) {
                usleep(25_000u)
                val vblank = widget.attributes["vblankDispatch"] as? ((Double?) -> Unit)
                vblank?.invoke(attempts * 25.0)
                attempts++
            }

            expect(playerImpl.frameSwapCounter > 0L).toBe(true)

            val surfaceSpec = widget.interactiveSurfaceSpec
            expect(surfaceSpec).toBeNotNull(); if (surfaceSpec == null) throw AssertionError("Expected surfaceSpec to be non-null")
            expect(surfaceSpec.surfaceWidth() > 0 && surfaceSpec.surfaceHeight() > 0).toBe(true)
            expect(surfaceSpec.swapCount() > 0L).toBe(true)

            val bgraPtr = surfaceSpec.acquireBgraPtr?.invoke()
            expect(bgraPtr).toBeNotNull(); if (bgraPtr == null) throw AssertionError("Expected bgraPtr to be non-null")

            val freqBytes = ByteArray(analyzer.frequencyBinCount)
            val timeBytes = ByteArray(analyzer.fftSize)
            analyzer.getByteFrequencyData(freqBytes)
            analyzer.getByteTimeDomainData(timeBytes)
            expect(freqBytes.size).toEqual(512)
            expect(timeBytes.size).toEqual(1024)
        } finally {
            playerImpl.pause()
            playerImpl.dispose()
            analyzer.dispose()
        }

    }


    it("testDesktopLibVlcVideoPlayerSetSourceWithoutPlayPrerollsFirstFrameWhilePaused", timeoutMs = 20_000L) {

        DesktopVlcMediaExtensionProvider.install("Desktop")
        val path = resolveMediaExtensionTestMp4Path()
        val widget = DesktopNativeWidget("Desktop", "libvlc-video")
        val playerImpl = DesktopLibVlcVideoPlayerImpl(nativeWidget = widget, platformName = "Desktop")
        try {
            var mediaReadyCalled = false
            playerImpl.setOnMediaReady { mediaReadyCalled = true }

            // Call setSource WITH durationOverrideSeconds but WITHOUT calling play()
            playerImpl.setSource(path, MediaSourceOptions(seekOffsetSeconds = 0.0, durationOverrideSeconds = 10.0))
            expect(playerImpl.isPlaying()).toBe(false)

            var attempts = 0
            while (attempts < 120 && !playerImpl.isMediaReady()) {
                usleep(25_000u)
                playerImpl.tickVBlank()
                expect(playerImpl.isPlaying()).toBe(false)
                attempts++
            }

            expect(playerImpl.isMediaReady()).toBe(true)
            expect(mediaReadyCalled).toBe(true)
            expect(playerImpl.isPlaying()).toBe(false)

            // Resuming from :start-paused starts frame delivery and dirties VBlank
            playerImpl.play()
            var playAttempts = 0
            while (playAttempts < 120 && playerImpl.frameSwapCounter <= 0L) {
                usleep(25_000u)
                // Even if acquireReadFrameBgraPtr() is called before tickVBlank(), tickVBlank() must still dirty vblank
                playerImpl.acquireReadFrameBgraPtr()
                playerImpl.tickVBlank()
                playAttempts++
            }
            if (LibVlcBindings.isAvailable) {
                expect(playerImpl.frameSwapCounter >= 1L).toBe(true)
                expect(widget.attributes["vblankDirtied"]).toEqual(true)
            }
            expect(playerImpl.isPlaying()).toBe(true)
        } finally {
            playerImpl.dispose()
        }

    }


    it("testDesktopLibVlcVideoPlayerPlaysFromZeroAfterPrerollAndAcrossSetSourceReloadsWithoutSeeking", timeoutMs = 20_000L) {

        DesktopVlcMediaExtensionProvider.install("Desktop")
        val path = resolveMediaExtensionTestMp4Path()
        val widget = DesktopNativeWidget("Desktop", "libvlc-video")
        val playerImpl = DesktopLibVlcVideoPlayerImpl(nativeWidget = widget, platformName = "Desktop")
        try {
            playerImpl.setMuted(false)
            playerImpl.setVolume(0.0f)
            playerImpl.setSource(path, MediaSourceOptions(seekOffsetSeconds = 0.0, durationOverrideSeconds = 10.0))
            // Internal preroll mute must never leak through isMuted()
            expect(playerImpl.isMuted()).toBe(false)

            var prerollTicks = 0
            while (prerollTicks < 120 && !playerImpl.isMediaReady()) {
                usleep(25_000u)
                playerImpl.tickVBlank()
                expect(playerImpl.isMuted()).toBe(false)
                prerollTicks++
            }
            val swapAfterPreroll = playerImpl.frameSwapCounter

            // Start playback at 0:00 without calling seekTo()
            playerImpl.play()
            expect(playerImpl.isPlaying()).toBe(true)

            var playTicks = 0
            while (playTicks < 120 && playerImpl.frameSwapCounter <= swapAfterPreroll + 3L) {
                usleep(25_000u)
                playerImpl.tickVBlank()
                playTicks++
            }
            if (LibVlcBindings.isAvailable) {
                expect(playerImpl.frameSwapCounter > swapAfterPreroll + 2L).toBe(true)
            }
            expect(playerImpl.isPlaying()).toBe(true)
            expect(playerImpl.isMuted()).toBe(false)

            // Reloading a new/next item at 0:00 while already playing must auto-start without requiring seekTo()
            playerImpl.stop()
            playerImpl.play()
            playerImpl.setSource(path, MediaSourceOptions(seekOffsetSeconds = 0.0, durationOverrideSeconds = 10.0))
            var reloadTicks = 0
            while (reloadTicks < 120 && playerImpl.frameSwapCounter < 3L) {
                usleep(25_000u)
                playerImpl.tickVBlank()
                reloadTicks++
            }
            if (LibVlcBindings.isAvailable) {
                expect(playerImpl.frameSwapCounter >= 3L).toBe(true)
            }
            expect(playerImpl.isPlaying()).toBe(true)
        } finally {
            playerImpl.dispose()
        }

    }


    it("testDesktopLibVlcAudioPlayerWorksWithoutDesktopNativeWidgetAndPlaysTestMp4AsPlayer", timeoutMs = 20_000L) {

        DesktopVlcMediaExtensionProvider.install("Desktop")
        val path = resolveMediaExtensionTestMp4Path()
        val audioImpl = DesktopLibVlcAudioPlayerImpl()
        expect(audioImpl is AudioPlayerNativeImpl).toBe(true)
        val audioPlayer = AudioPlayer()
        expect(audioPlayer is Player).toBe(true)
        expect((audioPlayer as Any) is AbstractComponent).toBe(false)

        try {
            audioPlayer.volume = 0.0f
            audioPlayer.setSource(path, MediaSourceOptions(seekOffsetSeconds = 0.0))
            expect(audioPlayer.isMediaReady).toBe(true)
            audioPlayer.play()
            usleep(50_000u)
            audioPlayer.pause()
            expect(audioPlayer.isPlaying).toBe(false)
            audioPlayer.stop()
            expect(audioPlayer.currentTimeSeconds).toEqual(0.0)
        } finally {
            audioPlayer.dispose()
            audioImpl.dispose()
        }

    }


    it("testDesktopLibVlcVideoPlayerWiresResizeModeObjectFitBackdropAndDetectedAspectRatio", timeoutMs = 20_000L) {

        DesktopVlcMediaExtensionProvider.install("Desktop")
        val path = resolveMediaExtensionTestMp4Path()
        val widget = DesktopNativeWidget("Desktop", "libvlc-video")
        val playerImpl = DesktopLibVlcVideoPlayerImpl(nativeWidget = widget, platformName = "Desktop")
        try {
            val surfaceSpec = widget.interactiveSurfaceSpec
            expect(surfaceSpec).toBeNotNull(); if (surfaceSpec == null) throw AssertionError("Expected surfaceSpec to be non-null")
            expect(surfaceSpec.preferHardwareStretchBlit).toBe(false)
            expect(surfaceSpec.resolveContentFitMode()).toEqual(ObjectFit.CONTAIN)
            expect(surfaceSpec.shouldPaintBlackBackdrop()).toBe(true)

            playerImpl.setResizeMode(VideoResizeMode.FILL)
            expect(surfaceSpec.resolveContentFitMode()).toEqual(ObjectFit.COVER)

            playerImpl.setResizeMode(VideoResizeMode.STRETCH)
            expect(surfaceSpec.resolveContentFitMode()).toEqual(ObjectFit.FILL)

            playerImpl.setResizeMode(VideoResizeMode.FIT)
            expect(surfaceSpec.resolveContentFitMode()).toEqual(ObjectFit.CONTAIN)

            playerImpl.setMuted(true)
            playerImpl.setSource(path, MediaSourceOptions(seekOffsetSeconds = 0.0))
            playerImpl.play()

            var attempts = 0
            while (attempts < 120 && playerImpl.frameSwapCounter <= 0L) {
                usleep(25_000u)
                playerImpl.tickVBlank(attempts * 25.0)
                attempts++
            }
            playerImpl.tickVBlank((attempts + 1) * 25.0)

            expect(playerImpl.frameSwapCounter > 0L).toBe(true)

            val resolvedAspectRatio = surfaceSpec.resolveContentAspectRatio(1920, 1080)
            expect(resolvedAspectRatio.isFinite() && resolvedAspectRatio > 0.5f).toBe(true)
            if (LibVlcBindings.isAvailable) {
                val detected = playerImpl.detectedVideoAspectRatio
                expect(detected).toBeNotNull(); if (detected == null) throw AssertionError("Expected detected to be non-null")
                expect(resolvedAspectRatio).toEqual(detected)
            }
        } finally {
            playerImpl.pause()
            playerImpl.dispose()
        }

    }


    it("testDesktopLibVlcPreferredFrameRateUsesFullVBlankWhilePlayingAndThrottlesWhenPausedOrIdle", timeoutMs = 20_000L) {

        DesktopVlcMediaExtensionProvider.install("Desktop")
        val path = resolveMediaExtensionTestMp4Path()
        val widget = DesktopNativeWidget("Desktop", "libvlc-video")
        val playerImpl = DesktopLibVlcVideoPlayerImpl(nativeWidget = widget, platformName = "Desktop")
        try {
            val spec = (widget.interactiveSurfaceSpec).also { expect(it).toBeNotNull() }!!
            val rateProvider = (spec.preferredFrameRateHz).also { expect(it).toBeNotNull() }!!

            // Idle (no source): throttle to 0.0
            expect(rateProvider()).toEqual(0.0)

            playerImpl.setMuted(true)
            playerImpl.setSource(path, MediaSourceOptions(seekOffsetSeconds = 0.0))
            playerImpl.play()

            var attempts = 0
            while (attempts < 120 && playerImpl.frameSwapCounter < 3L) {
                usleep(25_000u)
                playerImpl.tickVBlank(attempts * 25.0)
                attempts++
            }
            playerImpl.tickVBlank((attempts + 1) * 25.0)

            // Active playback must return null (full native display VSync rate) rather than throttling to sub-refresh source FPS
            expect(rateProvider()).toEqual(null)

            // Paused after media ready: throttle down to 2.0 Hz
            playerImpl.pause()
            playerImpl.tickVBlank((attempts + 2) * 25.0)
            expect(rateProvider()).toEqual(2.0)
        } finally {
            playerImpl.pause()
            playerImpl.dispose()
        }

    }
}
