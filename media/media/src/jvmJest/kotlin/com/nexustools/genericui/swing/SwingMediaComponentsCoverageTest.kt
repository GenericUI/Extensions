package com.nexustools.genericui.swing

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.AudioAnalyzerConfig
import com.nexustools.genericui.component.media.AudioFftSize
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.component.system.MediaSessionMetadata
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.swing.SwingMediaExtensionProvider
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import java.awt.image.BufferedImage
import java.io.File
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

private fun resolveJvmTestMp4Path(): String {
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

private fun buildTestWavBytes(): ByteArray {
    val sampleCount = 1024
    val pcmSize = sampleCount * 2
    val totalSize = 44 + pcmSize
    val out = ByteArray(totalSize)
    fun ascii(off: Int, s: String) {
        for (i in s.indices) out[off + i] = s[i].code.toByte()
    }
    fun le16(off: Int, v: Int) {
        out[off] = (v and 0xFF).toByte()
        out[off + 1] = ((v ushr 8) and 0xFF).toByte()
    }
    fun le32(off: Int, v: Int) {
        out[off] = (v and 0xFF).toByte()
        out[off + 1] = ((v ushr 8) and 0xFF).toByte()
        out[off + 2] = ((v ushr 16) and 0xFF).toByte()
        out[off + 3] = ((v ushr 24) and 0xFF).toByte()
    }
    ascii(0, "RIFF")
    le32(4, totalSize - 8)
    ascii(8, "WAVE")
    ascii(12, "fmt ")
    le32(16, 16)
    le16(20, 1)
    le16(22, 1)
    le32(24, 44100)
    le32(28, 44100 * 2)
    le16(32, 2)
    le16(34, 16)
    ascii(36, "data")
    le32(40, pcmSize)
    for (i in 0 until sampleCount) {
        val sample = (sin(2.0 * PI * 440.0 * i / 44100.0) * 18000.0).roundToInt().coerceIn(-32767, 32767)
        le16(44 + i * 2, sample)
    }
    return out
}

@JestSuite
val swingMediaComponentsCoverageSuite: JestSuiteNode = jestSuite("SwingMediaComponentsCoverageTest") {
    beforeEach {
        MediaExtension.resetProvidersForTest()
        SwingMediaExtensionProvider.install()
    }

    afterEach {
        MediaExtension.resetProvidersForTest()
    }

    it("covers SwingAudioAnalyzerImpl DSP buffers, clamping, FFT size, and disposal", timeoutMs = 15_000L) {
        val analyzer = SwingAudioAnalyzerImpl()
        analyzer.fftSize = 100000
        expect(analyzer.fftSize).toEqual(32768)
        analyzer.fftSize = 512
        expect(analyzer.fftSize).toEqual(512)
        expect(analyzer.frequencyBinCount).toEqual(256)

        val floats = FloatArray(512) { i -> sin(2.0 * PI * 440.0 * i / 44100.0).toFloat() }
        analyzer.pushPcmSamples(floats, channels = 1)
        val byteTime = ByteArray(512)
        val floatTime = FloatArray(512)
        val byteFreq = ByteArray(256)
        val floatFreq = FloatArray(256)
        analyzer.getByteTimeDomainData(byteTime)
        analyzer.getFloatTimeDomainData(floatTime)
        analyzer.getByteFrequencyData(byteFreq)
        analyzer.getFloatFrequencyData(floatFreq)
        expect(analyzer.computeEnergyBands().overallRms > 0f).toBe(true)

        val pcm = ByteArray(512 * 4) { i -> ((i * 17) and 0x7F).toByte() }
        analyzer.pushPcmS16Le(pcm, pcm.size, channels = 2, volumeScale = 1.0f)
        analyzer.dispose()
    }

    it("covers SwingMediaSessionManagerImpl metadata, state clamping, AWT media key codes, seek, and dispose", timeoutMs = 15_000L) {
        val manager = SwingMediaSessionManagerImpl()
        val meta = MediaSessionMetadata(title = "Track", artist = "Artist")
        manager.updateMetadata(meta)
        expect(manager.currentMetadata).toEqual(meta)

        var plays = 0
        var pauses = 0
        var nexts = 0
        var prevs = 0
        var sought = -1.0
        manager.setTransportCallbacks(
            onPlay = { plays++ },
            onPause = { pauses++ },
            onNext = { nexts++ },
            onPrevious = { prevs++ },
            onSeekTo = { sought = it }
        )

        manager.updatePlaybackState(isPlaying = false, positionSeconds = -3.0, durationSeconds = 120.0)
        expect(manager.positionSeconds).toEqual(0.0)
        expect(manager.handleAwtMediaKeyCodes(0xB3)).toBe(true)
        expect(plays).toEqual(1)

        manager.updatePlaybackState(isPlaying = true, positionSeconds = 10.0, durationSeconds = 120.0)
        expect(manager.handleAwtMediaKeyCodes(0x1008FF14)).toBe(true)
        expect(pauses).toEqual(1)
        expect(manager.handleAwtMediaKeyCodes(0x1008FF31)).toBe(true)
        expect(pauses).toEqual(2)
        expect(manager.handleAwtMediaKeyCodes(0xB0)).toBe(true)
        expect(nexts).toEqual(1)
        expect(manager.handleAwtMediaKeyCodes(0x1008FF16)).toBe(true)
        expect(prevs).toEqual(1)
        expect(manager.handleAwtMediaKeyCodes(0x1234)).toBe(false)
        expect(manager.dispatchSeekTo(45.5)).toBe(true)
        expect(sought).toEqual(45.5)
        manager.setTransportCallbacks(null, null, null, null, null)

        manager.dispose()
        expect(manager.isDisposed).toBe(true)
        expect(manager.handleAwtMediaKeyCodes(0xB3)).toBe(false)
        expect(manager.dispatchSeekTo(10.0)).toBe(false)
        manager.updateMetadata(meta)
        manager.updatePlaybackState(isPlaying = true, positionSeconds = 1.0, durationSeconds = 2.0)
    }

    it("covers SwingVideoPlayerImpl and SwingAudioPlayerImpl controls, listeners, resize modes, and headless data-URL playback", timeoutMs = 15_000L) {
        val video = SwingVideoPlayerImpl()
        val audio = SwingAudioPlayerImpl()
        val analyzer = AudioAnalyzer(AudioAnalyzerConfig(fftSize = AudioFftSize.FFT_512))
        var readyCount = 0
        var dur = 0.0
        var time = 0.0
        var endedCount = 0
        video.setOnTimeUpdate { time = it }
        video.setOnDurationChanged { dur = it }
        video.setOnEnded { endedCount++ }
        video.setOnBufferingChanged {}
        var lastError: String? = null
        video.setOnError { lastError = it }
        video.setOnPlayingStateChanged {}
        video.setOnBufferingStateChanged {}
        video.setOnBufferedRangesChanged {}
        video.setOnTracksChanged {}
        video.setOnMediaReady { readyCount++ }
        video.setOnBeforeFramePresent { _, _ -> }

        // Real libvlcj playback path with test.mp4 inside SwingVideoPlayerImpl
        val mp4Path = resolveJvmTestMp4Path()
        video.enableOffscreenFrameCapture(true)
        video.attachAudioAnalyzer(analyzer)
        video.setSource(mp4Path, MediaSourceOptions(seekOffsetSeconds = 0.0))
        video.setResizeMode(VideoResizeMode.FILL)
        expect(video.getResizeMode()).toEqual(VideoResizeMode.FILL)
        video.setPlaybackSpeed(1.25f)
        expect(video.getPlaybackSpeed()).toEqual(1.25f)
        video.setVolume(0.8f)
        expect(video.getVolume()).toEqual(0.8f)
        video.setMuted(true)
        expect(video.isMuted()).toBe(true)
        video.setAntialiasing(false)
        expect(video.isAntialiasing()).toBe(false)
        video.setKeepScreenOn(false)
        expect(video.isKeepScreenOn()).toBe(false)
        video.setLoop(true)
        expect(video.isLoop()).toBe(true)
        video.play()
        expect(video.isPlaying()).toBe(true)
        if (SwingMediaExtensionProvider.isLibVlcRuntimeAvailable()) {
            var tries = 0
            while (tries < 200 && (!video.isMediaReady() || video.getAudioTracks().isEmpty()) && lastError == null) {
                delay(25L)
                tries++
            }
            expect(lastError).toBeNull()
            expect(video.isMediaReady()).toBe(true)
            expect(readyCount >= 1).toBe(true)
            expect(video.getAudioTracks().isNotEmpty()).toBe(true)
            expect(video.selectAudioTrack(video.getAudioTracks().first().id)).toBe(true)
        }
        video.seekTo(0.25)
        video.addExternalSubtitleTrack("EN", "en", DataUrlCodec.encodeUtf8Text("1\n00:00:00,000 --> 00:00:01,000\nHi\n", "text/plain"))
        val subTracks = video.getSubtitleTracks()
        expect(subTracks.size).toEqual(1)
        expect(video.selectSubtitleTrack(subTracks.first().id)).toBe(true)
        video.pause()
        expect(video.isPlaying()).toBe(false)
        video.stop()

        // Valid and invalid data URLs route cleanly without fake headless player shims
        val wavUrl = DataUrlCodec.encodeBytes(buildTestWavBytes(), "audio/wav")
        video.setSource(wavUrl, MediaSourceOptions())
        var badDataError: String? = null
        video.setOnError { badDataError = it }
        video.setSource("data:not-valid", MediaSourceOptions())
        expect(badDataError).toBeNotNull()
        video.setOnError {}

        // Direct non-data URL branch + Swing component paint
        video.setSource("https://example.com/stream.mp4", MediaSourceOptions(seekOffsetSeconds = 2.0, durationOverrideSeconds = 30.0))
        expect(video.getDurationSeconds()).toEqual(30.0)
        video.setResizeMode(VideoResizeMode.FIT)
        video.setResizeMode(VideoResizeMode.STRETCH)
        video.setPreloadMode(MediaPreloadMode.METADATA)
        expect(video.getPreloadMode()).toEqual(MediaPreloadMode.METADATA)
        video.setAdaptivePreloadBufferingEnabled(false)
        expect(video.isAdaptivePreloadBufferingEnabled()).toBe(false)
        video.setInternalSubtitlesEnabled(false)
        expect(video.isInternalSubtitlesEnabled()).toBe(false)
        video.getNaturalVideoWidth()
        video.getNaturalVideoHeight()
        video.getAudioTracks()
        video.selectAudioTrack("0")
        video.getSubtitleTracks()
        video.addExternalSubtitleTrack("VLC Sub", "en", "https://example.com/sub.vtt")
        video.selectSubtitleTrack("index:0")
        video.selectSubtitleTrack(null)
        video.getPresentedFrameCount()
        video.videoFrameVersion
        video.copyLatestVideoFrame()
        video.attachAudioAnalyzer(null)

        val img = BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB)
        val g2 = img.createGraphics()
        try {
            video.nativeWidget.setSize(64, 64)
            video.nativeWidget.paint(g2)
        } finally {
            g2.dispose()
        }

        // SwingAudioPlayerImpl methods & callbacks
        audio.setOnTimeUpdate {}
        audio.setOnDurationChanged {}
        audio.setOnBufferedRangesChanged {}
        audio.setOnEnded {}
        audio.setOnError {}
        audio.setOnPlayingStateChanged {}
        audio.setOnMediaReady {}
        audio.setSource("https://example.com/audio.mp3", MediaSourceOptions(seekOffsetSeconds = 1.0))
        expect(audio.isMediaReady()).toBe(true)
        audio.setPreloadMode(MediaPreloadMode.NONE)
        expect(audio.getPreloadMode()).toEqual(MediaPreloadMode.NONE)
        audio.setAdaptivePreloadBufferingEnabled(false)
        expect(audio.isAdaptivePreloadBufferingEnabled()).toBe(false)
        audio.setKeepScreenOn(false)
        expect(audio.isKeepScreenOn()).toBe(false)
        audio.attachAudioAnalyzer(analyzer)
        audio.setVolume(0.5f)
        expect(audio.getVolume()).toEqual(0.5f)
        audio.seekTo(3.0)
        audio.getCurrentTimeSeconds()
        audio.getDurationSeconds()
        audio.pause()
        audio.stop()
        audio.attachAudioAnalyzer(null)

        video.dispose()
        audio.dispose()
        analyzer.dispose()
    }
}
