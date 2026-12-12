package com.nexustools.genericui.swing

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.swing.SwingMediaExtensionProvider
import com.nexustools.genericui.ext.media.vlc.VlcConfiguration
import com.nexustools.genericui.ext.media.vlc.VlcDeinterlaceMode
import com.nexustools.genericui.ext.media.vlc.VlcHardwareDecodeMode
import com.nexustools.genericui.ext.media.vlc.VlcVideoRendererMode
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.sun.jna.Platform
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files

@JestSuite
val wave9SwingMediaSuite: JestSuiteNode = jestSuite("Wave9SwingMediaTest") {

    beforeEach {
        MediaExtension.resetProvidersForTest()
        SwingMediaExtensionProvider.opusFixDirOverrideForTests = null
        SwingMediaExtensionProvider.install()
    }

    afterEach {
        SwingMediaExtensionProvider.opusFixDirOverrideForTests = null
        MediaExtension.resetProvidersForTest()
    }

    it("covers SwingVideoPlayerImpl bufferFormatCallback, renderCallback, paintComponent resize modes, vlcj event callbacks, and audio PCM tap", timeoutMs = 15_000L) {
        val video = SwingVideoPlayerImpl()
        val audio = SwingAudioPlayerImpl()
        val analyzer = AudioAnalyzer()
        try {
            var readyCount = 0
            var playingStates = mutableListOf<Boolean>()
            var lastTime = -1.0
            var lastDur = -1.0
            var endedCount = 0
            var bufStates = mutableListOf<Boolean>()
            var lastErr: String? = null
            var lastFramePresent: Pair<Long, Double>? = null

            video.setOnMediaReady { readyCount++ }
            video.setOnPlayingStateChanged { playingStates.add(it) }
            video.setOnTimeUpdate { lastTime = it }
            video.setOnDurationChanged { lastDur = it }
            video.setOnEnded { endedCount++ }
            video.setOnBufferingChanged { bufStates.add(it) }
            video.setOnBufferingStateChanged {}
            video.setOnBufferedRangesChanged {}
            video.setOnError { lastErr = it }
            video.setOnBeforeFramePresent { idx, ts -> lastFramePresent = idx to ts }
            video.attachAudioAnalyzer(analyzer)

            // Non-fallback HTTP source
            video.setSource(
                "https://example.com/movie.mp4",
                MediaSourceOptions(seekOffsetSeconds = 1.5, durationOverrideSeconds = 20.0, timelineOriginIsSeekOffset = true)
            )
            video.updateDurationOverride(24.0)
            expect(video.getDurationSeconds()).toEqual(24.0)

            // Simulate native RV32 buffer allocation + frame render (first 8x6, then resized 12x8)
            val frame1 = ByteArray(8 * 6 * 4) { (it and 0xFF).toByte() }
            video.simulateBufferAndRenderFrameForTests(8, 6, frame1)
            expect(video.getNaturalVideoWidth()).toEqual(8)
            expect(video.getNaturalVideoHeight()).toEqual(6)
            expect(video.getPresentedFrameCount()).toEqual(1L)
            expect(video.videoFrameVersion).toEqual(1L)
            expect(lastFramePresent?.first).toEqual(1L)

            val frame2 = ByteArray(12 * 8 * 4) { ((it * 3) and 0xFF).toByte() }
            video.simulateBufferAndRenderFrameForTests(12, 8, frame2)
            expect(video.getNaturalVideoWidth()).toEqual(12)
            expect(video.getNaturalVideoHeight()).toEqual(8)
            val copied = video.copyLatestVideoFrame()
            expect(copied).toBeNotNull()
            expect(copied!!.width).toEqual(12)
            expect(copied.height).toEqual(8)

            // Paint Swing surface across FIT, FILL, STRETCH and antialiasing true/false
            val canvas = BufferedImage(40, 30, BufferedImage.TYPE_INT_ARGB)
            val g2 = canvas.createGraphics()
            try {
                video.setAntialiasing(true)
                video.nativeWidget.setSize(40, 30)
                video.nativeWidget.paint(g2)
                video.setAntialiasing(false)
                video.nativeWidget.paint(g2)

                video.setResizeMode(VideoResizeMode.FIT)
                video.paintVideoSurfaceForTests(g2, 40, 30)
                video.setResizeMode(VideoResizeMode.FILL)
                video.paintVideoSurfaceForTests(g2, 40, 30)
                video.setResizeMode(VideoResizeMode.STRETCH)
                video.paintVideoSurfaceForTests(g2, 40, 30)
                video.paintVideoSurfaceForTests(g2, 0, 0)
            } finally {
                g2.dispose()
            }

            // Simulate vlcj events & analyzer PCM bytes
            video.handleVlcjPlaying()
            video.handleVlcjTimeChanged(3_500L)
            expect(lastTime).toEqual(3.5)
            video.handleVlcjLengthChanged(30_000L)
            video.handleVlcjBuffering(50f)
            video.handleVlcjBuffering(100f)
            expect(bufStates).toEqual(listOf(true, false))
            video.handleVlcjPaused()
            video.handleVlcjStopped()
            video.setLoop(false)
            video.handleVlcjFinished()
            expect(endedCount).toEqual(1)
            video.setLoop(true)
            video.handleVlcjFinished()
            video.handleVlcjError()
            expect(lastErr).toEqual("vlcj playback error")

            val pcm = ByteArray(256) { (it and 0x7F).toByte() }
            video.setMuted(false)
            video.handleAnalyzerPcmBytesForTests(pcm, 64)
            video.setMuted(true)
            video.handleAnalyzerPcmBytesForTests(pcm, 64)

            // Reset source to blank clears cached video image & dimensions
            video.setSource("", MediaSourceOptions())
            expect(video.getNaturalVideoWidth()).toEqual(0)
            expect(video.getNaturalVideoHeight()).toEqual(0)

            // SwingAudioPlayerImpl vlcj event handlers & PCM tap
            var audioReady = 0
            var audioDur = 0.0
            var audioTime = 0.0
            var audioEnded = 0
            var audioErr: String? = null
            audio.setOnMediaReady { audioReady++ }
            audio.setOnDurationChanged { audioDur = it }
            audio.setOnTimeUpdate { audioTime = it }
            audio.setOnPlayingStateChanged {}
            audio.setOnEnded { audioEnded++ }
            audio.setOnError { audioErr = it }
            audio.attachAudioAnalyzer(analyzer)
            audio.setSource("https://example.com/song.mp3", MediaSourceOptions(seekOffsetSeconds = 0.0))

            audio.handleVlcjMediaPlayerReady()
            audio.handleVlcjPlaying()
            audio.handleVlcjLengthChanged(18_000L)
            audio.handleVlcjTimeChanged(2_200L)
            audio.handleVlcjPaused()
            audio.handleVlcjStopped()
            audio.handleVlcjFinished()
            audio.handleVlcjError()
            audio.handleAnalyzerPcmBytesForTests(pcm, 64)
            expect(audioReady >= 1).toBe(true)
            expect(audioDur).toEqual(18.0)
            expect(audioTime).toEqual(2.2)
            expect(audioEnded).toEqual(1)
            expect(audioErr).toEqual("vlcj audio playback error")
        } finally {
            video.dispose()
            audio.dispose()
            analyzer.dispose()
        }
    }

    it("covers SwingMediaExtensionProvider opus fix discovery, vlcConfigHandler, and SwingMediaSessionManagerImpl key fallbacks", timeoutMs = 10_000L) {
        val tempDir = Files.createTempDirectory("w9-swing-opus").toFile()
        try {
            val pluginName = when {
                Platform.isMac() -> "libgenericui_opus_fix_plugin.dylib"
                Platform.isWindows() -> "libgenericui_opus_fix_plugin.dll"
                else -> "libgenericui_opus_fix_plugin.so"
            }
            File(tempDir, pluginName).writeText("stub", Charsets.UTF_8)
            SwingMediaExtensionProvider.opusFixDirOverrideForTests = tempDir.absolutePath

            val factory = SwingMediaExtensionProvider.createMediaPlayerFactorySafely(listOf("--quiet"))
            factory?.release()

            val handler = SwingMediaExtensionProvider.vlcConfigHandlerForTests
            expect(handler.listSupportedHardwareDecodeModes().isNotEmpty()).toBe(true)
            expect(handler.listSupportedVideoRenderers().isNotEmpty()).toBe(true)
            handler.onVlcConfigurationChanged(
                VlcConfiguration(
                    audioOutputModule = "any",
                    audioOutputDeviceId = "",
                    videoRenderer = VlcVideoRendererMode.AUTO,
                    hardwareDecode = VlcHardwareDecodeMode.ANY,
                    deinterlaceMode = VlcDeinterlaceMode.OFF
                )
            )
            handler.listAudioOutputModules()
            handler.listAudioOutputDevices("")
            handler.listAudioOutputDevices("nonexistent-aout")
            handler.onDetached()
        } finally {
            SwingMediaExtensionProvider.opusFixDirOverrideForTests = null
            tempDir.deleteRecursively()
        }

        // SwingMediaSessionManagerImpl extendedKeyCode fallbacks & null callbacks
        val mgr = SwingMediaSessionManagerImpl()
        try {
            var playCalls = 0
            var pauseCalls = 0
            var nextCalls = 0
            var prevCalls = 0
            mgr.setTransportCallbacks(
                onPlay = { playCalls++ },
                onPause = null,
                onNext = null,
                onPrevious = null,
                onSeekTo = null
            )
            expect(mgr.handleAwtMediaKeyCodes(0, 0x1008FF14)).toBe(true)
            expect(playCalls).toEqual(1)
            expect(mgr.handleAwtMediaKeyCodes(0, 0x1008FF31)).toBe(false)
            expect(mgr.handleAwtMediaKeyCodes(0xB0, 0)).toBe(false)
            expect(mgr.handleAwtMediaKeyCodes(0xB1, 0)).toBe(false)

            mgr.setTransportCallbacks(
                onPlay = { playCalls++ },
                onPause = { pauseCalls++ },
                onNext = { nextCalls++ },
                onPrevious = { prevCalls++ },
                onSeekTo = { }
            )
            expect(mgr.handleAwtMediaKeyCodes(0, 0x1008FF17)).toBe(true)
            expect(mgr.handleAwtMediaKeyCodes(0, 0x1008FF16)).toBe(true)
            expect(mgr.handleAwtMediaKeyCodes(0x1008FF31, 0)).toBe(true)
            expect(nextCalls).toEqual(1)
            expect(prevCalls).toEqual(1)
            expect(pauseCalls).toEqual(1)
        } finally {
            mgr.dispose()
        }
    }
}
