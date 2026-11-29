package com.nexustools.genericui.component.media

import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.enums.media.AudioCodec
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val playerInterfaceSuite: JestSuiteNode = jestSuite("PlayerInterfaceTest") {

    it("testVideoPlayerAndAudioPlayerImplementPlayerInterfaceAndAudioPlayerIsNonComponent") {

        val videoPlayer = VideoPlayer()
        val audioPlayer = AudioPlayer()

        expect(videoPlayer is Player).toBe(true)
        expect(audioPlayer is Player).toBe(true)
        expect(videoPlayer is AbstractComponent).toBe(true)
        expect((audioPlayer as Any) is AbstractComponent).toBe(false)

        videoPlayer.dispose()
        audioPlayer.dispose()

    }


    it("testPolymorphicPlayerOperationsAcrossVideoPlayerAndAudioPlayer") {

        val players: List<Player> = listOf(VideoPlayer(), AudioPlayer())
        val analyzer = AudioAnalyzer(AudioAnalyzerConfig(fftSize = AudioFftSize.FFT_1024))

        for (player in players) {
            var lastTime = -1.0
            var lastBuffered: List<Pair<Double, Double>> = emptyList()
            player.onTimeUpdate = { lastTime = it }
            player.onBufferedRangesChanged = { lastBuffered = it }

            expect(player.preloadMode).toEqual(MediaPreloadMode.AUTO)
            expect(player.adaptivePreloadBufferingEnabled).toBe(true)

            player.preloadMode = MediaPreloadMode.METADATA
            expect(player.preloadMode).toEqual(MediaPreloadMode.METADATA)
            player.adaptivePreloadBufferingEnabled = false
            expect(player.adaptivePreloadBufferingEnabled).toBe(false)

            player.volume = 0.75f
            expect(kotlin.math.abs((player.volume) - (0.75f)) <= (0.001f)).toBe(true)

            player.setSource("https://example.com/media-stream.mp4", seekOffsetSeconds = 12.5)
            expect(player.sourceUrl).toEqual("https://example.com/media-stream.mp4")
            expect(player.seekOffsetSeconds).toEqual(12.5)
            expect(player.currentTimeSeconds).toEqual(12.5)

            player.play()
            expect(player.isPlaying).toBe(true)

            player.seekTo(42.0)
            expect(player.currentTimeSeconds).toEqual(42.0)
            expect(lastTime).toEqual(42.0)

            player.updateBufferedRanges(listOf(0.0 to 60.0))
            expect(player.bufferedRanges).toEqual(listOf(0.0 to 60.0))
            expect(player.bufferedEndSeconds).toEqual(60.0)
            expect(lastBuffered).toEqual(listOf(0.0 to 60.0))
            expect(player.getRequiredSafeBufferSeconds() >= 0.0).toBe(true)

            expect(MediaExtension.getSupportedAudioCodecs().isEmpty()).toBe(true)
            expect(MediaExtension.isAudioCodecSupported(AudioCodec.MP3)).toBe(false)

            player.attachAudioAnalyzer(analyzer)
            player.attachAudioAnalyzer(null)

            player.pause()
            expect(player.isPlaying).toBe(false)

            player.stop()
            expect(player.isPlaying).toBe(false)
            expect(player.currentTimeSeconds).toEqual(0.0)

            player.dispose()
        }

        analyzer.dispose()

    }


    it("testSeekBarAndExpandingVolumeSliderBindToAudioPlayer") {

        val audioPlayer = AudioPlayer()
        audioPlayer.setSource("https://example.com/podcast.mp3", durationOverrideSeconds = 180.0)
        val seekBar = SeekBar(value = 0.0, min = 0.0, max = 100.0)
        val volumeSlider = ExpandingVolumeSlider(value = 100.0)

        val seekBinding = seekBar.bindTo(audioPlayer)
        val volBinding = volumeSlider.bindTo(audioPlayer)

        expect(seekBar.max).toEqual(180.0)
        audioPlayer.seekTo(45.0)
        expect(seekBar.value).toEqual(45.0)

        seekBar.value = 90.0
        expect(audioPlayer.currentTimeSeconds).toEqual(90.0)

        audioPlayer.volume = 0.5f
        expect(kotlin.math.abs((volumeSlider.value) - (50.0)) <= (0.5)).toBe(true)

        seekBinding.dispose()
        volBinding.dispose()
        audioPlayer.dispose()

    }


    it("testVideoPlayerSelectAudioTrackByIndexAndWebVttOptionalHoursAndTagStripping") {

        val videoPlayer = VideoPlayer()
        expect(videoPlayer.internalSubtitlesEnabled).toBe(true)
        videoPlayer.internalSubtitlesEnabled = false
        expect(videoPlayer.internalSubtitlesEnabled).toBe(false)

        expect(videoPlayer.selectAudioTrackByIndex(0)).toBe(true)
        expect(videoPlayer.getSelectedAudioTrackId()).toEqual("index:0")
        expect(videoPlayer.selectAudioTrackByIndex(2)).toBe(true)
        expect(videoPlayer.getSelectedAudioTrackId()).toEqual("index:2")

        val vttContent = """
            WEBVTT

            00:05.000 --> 00:09.500 align:middle line:90%
            <i>Hello &amp; welcome</i> to <b>Episode Caster</b>!

            2
            01:02:03.250 --> 01:02:06.750
            <c.yellow>Line one</c>
            Line &lt;two&gt; &quot;quoted&quot; &#39;ok&#39;
        """.trimIndent()

        val cues = videoPlayer.loadSubtitleContent(vttContent)
        expect(cues.size).toEqual(2)
        expect(kotlin.math.abs((cues[0].startTimeSeconds) - (5.0)) <= (0.001)).toBe(true)
        expect(kotlin.math.abs((cues[0].endTimeSeconds) - (9.5)) <= (0.001)).toBe(true)
        expect(cues[0].text).toEqual("Hello & welcome to Episode Caster!")

        expect(kotlin.math.abs((cues[1].startTimeSeconds) - (3723.25)) <= (0.001)).toBe(true)
        expect(kotlin.math.abs((cues[1].endTimeSeconds) - (3726.75)) <= (0.001)).toBe(true)
        expect(cues[1].text).toEqual("Line one\nLine <two> \"quoted\" 'ok'")

        videoPlayer.dispose()

    }
}
