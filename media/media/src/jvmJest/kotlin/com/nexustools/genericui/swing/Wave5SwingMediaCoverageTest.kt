package com.nexustools.genericui.swing

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.swing.SwingMediaExtensionProvider
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import java.io.File

private fun resolveW5TestMp4Path(): String {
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

private fun buildW5SwingWav(): ByteArray {
    val samples = 400
    val dataBytes = samples * 2
    val total = 44 + dataBytes
    val out = ByteArray(total)
    fun le32(off: Int, v: Int) {
        out[off] = (v and 0xFF).toByte()
        out[off + 1] = ((v ushr 8) and 0xFF).toByte()
        out[off + 2] = ((v ushr 16) and 0xFF).toByte()
        out[off + 3] = ((v ushr 24) and 0xFF).toByte()
    }
    "RIFF".forEachIndexed { i, c -> out[i] = c.code.toByte() }
    le32(4, total - 8)
    "WAVE".forEachIndexed { i, c -> out[8 + i] = c.code.toByte() }
    "fmt ".forEachIndexed { i, c -> out[12 + i] = c.code.toByte() }
    le32(16, 16)
    out[20] = 1; out[22] = 1
    le32(24, 8000)
    le32(28, 16000)
    out[32] = 2; out[34] = 16
    "data".forEachIndexed { i, c -> out[36 + i] = c.code.toByte() }
    le32(40, dataBytes)
    return out
}

@JestSuite
val wave5SwingMediaCoverageSuite: JestSuiteNode = jestSuite("Wave5SwingMediaCoverageTest") {

    beforeEach {
        MediaExtension.resetProvidersForTest()
        SwingMediaExtensionProvider.install()
    }

    afterEach {
        MediaExtension.resetProvidersForTest()
    }

    it("covers SwingVideoPlayerImpl & SwingAudioPlayerImpl real libvlcj controls, listeners, and track/analyzer APIs", timeoutMs = 15_000L) {
        val mp4Path = resolveW5TestMp4Path()
        val wavUrl = DataUrlCodec.encodeBytes(buildW5SwingWav(), "audio/wav")
        val vttUrl = DataUrlCodec.encodeUtf8Text("WEBVTT\n\n00:00:00.000 --> 00:00:01.000\nLine\n", "text/vtt")
        val video = SwingVideoPlayerImpl()
        val audio = SwingAudioPlayerImpl()
        val analyzer = AudioAnalyzer()
        try {
            var videoReady = false
            var audioReady = false
            var audioEnded = false
            var lastError: String? = null
            video.setOnMediaReady { videoReady = true }
            video.setOnPlayingStateChanged {}
            video.setOnBufferingStateChanged {}
            video.setOnBufferedRangesChanged {}
            video.setOnTracksChanged {}
            video.setOnBeforeFramePresent { _, _ -> }
            video.setOnEnded {}
            video.setOnError { lastError = it }
            video.setPreloadMode(MediaPreloadMode.METADATA)
            video.setAdaptivePreloadBufferingEnabled(false)
            video.setKeepScreenOn(false)
            video.setAntialiasing(false)
            video.setInternalSubtitlesEnabled(true)
            video.setPlaybackSpeed(1.25f)
            video.setVolume(0.6f)
            video.setMuted(true)
            video.setLoop(false)
            video.attachAudioAnalyzer(analyzer)

            video.setSource(mp4Path, MediaSourceOptions())
            video.play()
            if (SwingMediaExtensionProvider.isLibVlcRuntimeAvailable()) {
                var tries = 0
                while (tries < 200 && (!videoReady || !video.isMediaReady() || video.getAudioTracks().isEmpty()) && lastError == null) {
                    delay(25L)
                    tries++
                }
                expect(lastError).toBeNull()
                expect(videoReady).toBe(true)
                expect(video.isMediaReady()).toBe(true)
                expect(video.getAudioTracks().isNotEmpty()).toBe(true)
                video.selectAudioTrack(video.getAudioTracks().first().id)
            }
            video.addExternalSubtitleTrack("EN", "en", vttUrl)
            expect(video.getSubtitleTracks().isNotEmpty()).toBe(true)
            video.selectSubtitleTrack(video.getSubtitleTracks().first().id)
            video.pause()
            video.stop()

            audio.setOnMediaReady { audioReady = true }
            audio.setOnPlayingStateChanged {}
            audio.setOnBufferedRangesChanged {}
            audio.setOnTimeUpdate {}
            audio.setOnDurationChanged {}
            audio.setOnEnded { audioEnded = true }
            audio.setOnError {}
            audio.setPreloadMode(MediaPreloadMode.AUTO)
            audio.setAdaptivePreloadBufferingEnabled(true)
            audio.setKeepScreenOn(true)
            audio.setVolume(0.8f)
            audio.attachAudioAnalyzer(analyzer)
            audio.setSource(mp4Path, MediaSourceOptions(durationOverrideSeconds = 1.5))
            expect(audioReady).toBe(true)
            expect(audio.isMediaReady()).toBe(true)
            audio.play()
            audio.seekTo(0.5)
            expect(audio.getCurrentTimeSeconds()).toEqual(0.5)
            audio.pause()
            audio.stop()
            expect(audioEnded).toBe(false)

            // Verify data URL audio source is accepted cleanly via KNodeReadable stream
            audio.setSource(wavUrl, MediaSourceOptions(durationOverrideSeconds = 0.25))
            expect(audio.getDurationSeconds()).toEqual(0.25)
        } finally {
            video.dispose()
            audio.dispose()
            analyzer.dispose()
        }
    }
}
