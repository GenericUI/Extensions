package com.nexustools.genericui.swing

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.component.media.MediaTrackInfo
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.swing.SwingMediaExtensionProvider
import com.nexustools.genericui.ext.media.vlc.VlcConfiguration
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.it
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.GraphicsEnvironment
import java.awt.KeyboardFocusManager
import java.awt.event.KeyEvent
import javax.swing.JPanel

@JestSuite
val wave7SwingMediaSuite: JestSuiteNode = jestSuite("Wave7SwingMediaTest") {
    beforeEach {
        MediaExtension.resetProvidersForTest()
        SwingMediaExtensionProvider.install()
    }

    afterEach {
        MediaExtension.resetProvidersForTest()
    }

    it("testSwingVideoPlayerAndAudioPlayerNonFallbackBranches", timeoutMs = 15_000L) {
        val video = SwingVideoPlayerImpl()
        val audio = SwingAudioPlayerImpl()
        val analyzer = AudioAnalyzer()
        try {
            // Blank source keeps useHeadlessFallbackForCurrentSource = false so all non-fallback branches execute safely
            video.setSource("", MediaSourceOptions())
            video.attachAudioAnalyzer(analyzer)
            video.play()
            video.pause()
            video.seekTo(2.5)
            expect(video.getCurrentTimeSeconds()).toEqual(2.5)
            expect(video.getDurationSeconds()).toEqual(0.0)
            expect(video.isPlaying()).toBe(false)
            video.setPlaybackSpeed(1.5f)
            expect(video.getPlaybackSpeed()).toEqual(1.5f)
            video.setVolume(0.75f)
            expect(video.getVolume()).toEqual(0.75f)
            video.setMuted(true)
            expect(video.isMuted()).toBe(true)
            video.setResizeMode(VideoResizeMode.FIT)
            video.setResizeMode(VideoResizeMode.FILL)
            video.setResizeMode(VideoResizeMode.STRETCH)
            expect(video.getAudioTracks()).toEqual(emptyList<MediaTrackInfo>())
            expect(video.selectAudioTrack("index:0")).toBe(true)
            expect(video.selectAudioTrack("0")).toBe(true)
            expect(video.selectAudioTrack("invalid")).toBe(true)
            video.addExternalSubtitleTrack("EN", "en", "https://example.com/en.vtt")
            video.addExternalSubtitleTrack("FR", "fr", "https://example.com/fr.vtt")
            expect(video.getSubtitleTracks().size).toEqual(2)
            expect(video.selectSubtitleTrack("index:1")).toBe(true)
            expect(video.selectSubtitleTrack("0")).toBe(true)
            expect(video.selectSubtitleTrack(null)).toBe(true)
            expect(video.isMediaReady()).toBe(false)
            expect(video.getPresentedFrameCount()).toEqual(0L)
            expect(video.videoFrameVersion).toEqual(0L)
            expect(video.copyLatestVideoFrame()).toBeNull()
            expect(video.getNaturalVideoWidth()).toEqual(0)
            expect(video.getNaturalVideoHeight()).toEqual(0)
            video.stepHeadlessPlaybackIfNeeded(0.016)
            video.attachAudioAnalyzer(null)
            video.stop()

            // SwingAudioPlayerImpl non-fallback and fallback branches
            audio.setSource("", MediaSourceOptions())
            audio.attachAudioAnalyzer(analyzer)
            audio.play()
            audio.pause()
            audio.seekTo(1.25)
            expect(audio.getCurrentTimeSeconds()).toEqual(1.25)
            expect(audio.getDurationSeconds()).toEqual(0.0)
            audio.setVolume(0.6f)
            audio.attachAudioAnalyzer(null)
            audio.stop()

            // Fallback mode getDurationSeconds & attachAudioAnalyzer
            audio.setSource("https://example.com/fallback.mp3", MediaSourceOptions())
            expect(audio.getDurationSeconds()).toEqual(0.0)
            audio.attachAudioAnalyzer(analyzer)
        } finally {
            video.dispose()
            audio.dispose()
            analyzer.dispose()
        }
    }

    it("testSwingAudioAnalyzerJnaCallbackSwingMediaSessionDispatcherAndProviderHelpers", timeoutMs = 10_000L) {
        val swingAnalyzer = SwingAudioAnalyzerImpl()
        try {
            swingAnalyzer.pushPcmS16Le(ByteArray(64) { 10 }, 64, 2, 1.0f)
            expect(swingAnalyzer.computeEnergyBands().overallRms >= 0f).toBe(true)
        } finally {
            swingAnalyzer.dispose()
        }

        // SwingMediaSessionManagerImpl getters & AWT KeyEventDispatcher
        val sessionMgr = SwingMediaSessionManagerImpl()
        try {
            var playCalls = 0
            sessionMgr.setTransportCallbacks(
                onPlay = { playCalls++ },
                onPause = {},
                onNext = {},
                onPrevious = {},
                onSeekTo = {}
            )
            expect(sessionMgr.isPlaying).toBe(false)
            expect(sessionMgr.durationSeconds).toEqual(0.0)
            if (!GraphicsEnvironment.isHeadless()) {
                val panel = JPanel()
                val kfm = KeyboardFocusManager.getCurrentKeyboardFocusManager()
                kfm.dispatchKeyEvent(
                    KeyEvent(panel, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, 0xB3, KeyEvent.CHAR_UNDEFINED)
                )
                kfm.dispatchKeyEvent(
                    KeyEvent(panel, KeyEvent.KEY_RELEASED, System.currentTimeMillis(), 0, 0xB3, KeyEvent.CHAR_UNDEFINED)
                )
            }
        } finally {
            sessionMgr.dispose()
            sessionMgr.dispose()
        }

        // SwingMediaExtensionProvider null mediaPlayer audio config & empty args factory
        val pair = SwingMediaExtensionProvider.applyAudioConfiguration(
            mediaPlayer = null,
            config = VlcConfiguration(audioOutputModule = "wasapi", audioOutputDeviceId = "dev1"),
            previousModule = "prev",
            previousDeviceId = "prevDev"
        )
        expect(pair).toEqual("prev" to "prevDev")
        val emptyArgsFactory = SwingMediaExtensionProvider.createMediaPlayerFactorySafely(emptyList())
        emptyArgsFactory?.release()
    }
}
