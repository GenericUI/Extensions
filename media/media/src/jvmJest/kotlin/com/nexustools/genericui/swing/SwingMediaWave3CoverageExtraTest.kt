package com.nexustools.genericui.swing

import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.swing.SwingMediaExtensionProvider
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import java.awt.image.BufferedImage
import java.io.File

private fun resolveWave3TestMp4Path(): String {
    val candidates = listOf(
        "test.mp4",
        "extensions/media/media/test.mp4",
        "../extensions/media/media/test.mp4",
        "../../extensions/media/media/test.mp4",
        "../../../extensions/media/media/test.mp4"
    )
    val file = candidates.map { File(it) }.firstOrNull { it.isFile }
        ?: error("Could not locate test.mp4 from ${File(".").canonicalPath}")
    return file.canonicalPath
}

@JestSuite
val swingMediaWave3CoverageExtraSuite: JestSuiteNode = jestSuite("SwingMediaWave3CoverageExtraTest") {

    beforeEach {
        MediaExtension.resetProvidersForTest()
        SwingMediaExtensionProvider.install()
    }

    afterEach {
        MediaExtension.resetProvidersForTest()
    }

    it("covers SwingMediaExtensionProvider query/factory helpers and SwingVideoPlayerImpl real libvlcj MP4 playback lifecycle", timeoutMs = 15_000L) {
        SwingMediaExtensionProvider.isLibVlcRuntimeAvailable()
        val badFactory = SwingMediaExtensionProvider.createMediaPlayerFactorySafely(listOf("--nonexistent-vlc-opt-xyz"))
        badFactory?.release()

        val video = SwingVideoPlayerImpl()
        val audio = SwingAudioPlayerImpl()
        val prevVlcConfig = MediaExtension.vlcConfiguration
        try {
            // Updating vlcConfiguration triggers SwingMediaExtensionProvider.vlcConfigHandler.onVlcConfigurationChanged,
            // exercising snapshotActiveVideoPlayers/snapshotActiveAudioPlayers and applyVlcConfiguration.
            MediaExtension.vlcConfiguration = prevVlcConfig.copy(networkCachingMs = prevVlcConfig.networkCachingMs + 10)
            MediaExtension.listVlcAudioOutputModules()
            MediaExtension.listSupportedVlcHardwareDecodeModes()
            MediaExtension.listSupportedVlcVideoRenderers()

            // Blank source reset path
            video.setSource("", MediaSourceOptions())
            expect(video.getDurationSeconds()).toEqual(0.0)

            // Real test.mp4 playback via libvlcj with offscreen frame capture
            var lastError: String? = null
            video.setOnError { lastError = it }
            val mp4Path = resolveWave3TestMp4Path()
            video.enableOffscreenFrameCapture(true)
            video.setSource(mp4Path, MediaSourceOptions(seekOffsetSeconds = 0.0))
            video.play()
            if (SwingMediaExtensionProvider.isLibVlcRuntimeAvailable()) {
                var tries = 0
                while (tries < 200 && (!video.isMediaReady() || video.getNaturalVideoWidth() <= 0 || video.copyLatestVideoFrame() == null) && lastError == null) {
                    delay(25L)
                    tries++
                }
                expect(lastError).toBeNull()
                expect(video.isMediaReady()).toBe(true)
                expect(video.getNaturalVideoWidth() > 0).toBe(true)
                expect(video.getNaturalVideoHeight() > 0).toBe(true)
                expect(video.copyLatestVideoFrame()).toBeNotNull()
            }
            video.updateDurationOverride(8.0)
            expect(video.getDurationSeconds()).toEqual(8.0)
            video.seekTo(1.5)
            expect(video.getCurrentTimeSeconds() >= 1.5).toBe(true)
            video.pause()
            video.stop()

            for (mode in listOf(VideoResizeMode.FIT, VideoResizeMode.FILL, VideoResizeMode.STRETCH)) {
                video.setResizeMode(mode)
                val img = BufferedImage(80, 60, BufferedImage.TYPE_INT_ARGB)
                val g = img.createGraphics()
                try {
                    video.nativeWidget.setSize(80, 60)
                    video.nativeWidget.paint(g)
                } finally {
                    g.dispose()
                }
            }
        } finally {
            MediaExtension.vlcConfiguration = prevVlcConfig
            video.dispose()
            audio.dispose()
        }
    }
}
