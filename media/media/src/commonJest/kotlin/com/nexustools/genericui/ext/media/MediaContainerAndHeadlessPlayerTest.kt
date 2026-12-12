package com.nexustools.genericui.ext.media

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.AudioAnalyzerConfig
import com.nexustools.genericui.component.media.AudioFftSize
import com.nexustools.genericui.component.media.SubtitleCue
import com.nexustools.genericui.component.media.WebVttSrtParser
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

private fun box(type: String, payload: ByteArray): ByteArray {
    val out = ByteArray(8 + payload.size)
    writeInt32Be(out, 0, out.size)
    writeAscii(out, 4, type)
    payload.copyInto(out, 8)
    return out
}

private fun largeBox(type: String, payload: ByteArray): ByteArray {
    val total = 16 + payload.size
    val out = ByteArray(total)
    writeInt32Be(out, 0, 1)
    writeAscii(out, 4, type)
    writeInt64Be(out, 8, total.toLong())
    payload.copyInto(out, 16)
    return out
}

private fun writeAscii(dst: ByteArray, offset: Int, text: String) {
    for (i in text.indices) {
        dst[offset + i] = text[i].code.toByte()
    }
}

private fun writeInt16Be(dst: ByteArray, offset: Int, v: Int) {
    dst[offset] = ((v ushr 8) and 0xFF).toByte()
    dst[offset + 1] = (v and 0xFF).toByte()
}

private fun writeInt32Be(dst: ByteArray, offset: Int, v: Int) {
    dst[offset] = ((v ushr 24) and 0xFF).toByte()
    dst[offset + 1] = ((v ushr 16) and 0xFF).toByte()
    dst[offset + 2] = ((v ushr 8) and 0xFF).toByte()
    dst[offset + 3] = (v and 0xFF).toByte()
}

private fun writeInt64Be(dst: ByteArray, offset: Int, v: Long) {
    writeInt32Be(dst, offset, ((v ushr 32) and 0xFFFFFFFFL).toInt())
    writeInt32Be(dst, offset + 4, (v and 0xFFFFFFFFL).toInt())
}

private fun writeInt16Le(dst: ByteArray, offset: Int, v: Int) {
    dst[offset] = (v and 0xFF).toByte()
    dst[offset + 1] = ((v ushr 8) and 0xFF).toByte()
}

private fun writeInt32Le(dst: ByteArray, offset: Int, v: Int) {
    dst[offset] = (v and 0xFF).toByte()
    dst[offset + 1] = ((v ushr 8) and 0xFF).toByte()
    dst[offset + 2] = ((v ushr 16) and 0xFF).toByte()
    dst[offset + 3] = ((v ushr 24) and 0xFF).toByte()
}

private fun encodeIsoLang(lang: String): Int {
    val c1 = (lang[0].code - 0x60) and 0x1F
    val c2 = (lang[1].code - 0x60) and 0x1F
    val c3 = (lang[2].code - 0x60) and 0x1F
    return (c1 shl 10) or (c2 shl 5) or c3
}

private fun buildMultiTrackMp4(
    useVersion1Boxes: Boolean,
    tkhdDimensionsZero: Boolean = false,
    mvhdDurationZero: Boolean = false
): ByteArray {
    val ftyp = box("ftyp", ByteArray(8).apply {
        writeAscii(this, 0, "isom")
        writeInt32Be(this, 4, 512)
    })
    val mvhdPayload = if (useVersion1Boxes) {
        ByteArray(112).apply {
            this[0] = 1
            writeInt32Be(this, 20, 1000)
            writeInt64Be(this, 24, if (mvhdDurationZero) 0L else 8500L)
        }
    } else {
        ByteArray(100).apply {
            this[0] = 0
            writeInt32Be(this, 12, 1000)
            writeInt32Be(this, 16, if (mvhdDurationZero) 0 else 8500)
        }
    }
    val mvhd = box("mvhd", mvhdPayload)

    // Video track
    val vidTkhd = if (useVersion1Boxes) {
        ByteArray(96).apply {
            this[0] = 1
            writeInt32Be(this, 88, if (tkhdDimensionsZero) 0 else (1280 shl 16))
            writeInt32Be(this, 92, if (tkhdDimensionsZero) 0 else (720 shl 16))
        }
    } else {
        ByteArray(84).apply {
            this[0] = 0
            writeInt32Be(this, 76, if (tkhdDimensionsZero) 0 else (1280 shl 16))
            writeInt32Be(this, 80, if (tkhdDimensionsZero) 0 else (720 shl 16))
        }
    }
    val vidMdhd = if (useVersion1Boxes) {
        ByteArray(36).apply {
            this[0] = 1
            writeInt32Be(this, 20, 1000)
            writeInt64Be(this, 24, 9000L)
            writeInt16Be(this, 32, encodeIsoLang("eng"))
        }
    } else {
        ByteArray(24).apply {
            writeInt32Be(this, 12, 1000)
            writeInt32Be(this, 16, 9000)
            writeInt16Be(this, 20, encodeIsoLang("eng"))
        }
    }
    val vidHdlr = box("hdlr", ByteArray(25).apply { writeAscii(this, 8, "vide") })
    val avc1 = box("avc1", ByteArray(78).apply {
        writeInt16Be(this, 24, 1920)
        writeInt16Be(this, 26, 1080)
    })
    val vidStsd = box("stsd", ByteArray(8 + avc1.size).apply {
        writeInt32Be(this, 4, 1)
        avc1.copyInto(this, 8)
    })
    val vidStsz = box("stsz", ByteArray(12).apply { writeInt32Be(this, 8, 240) })
    val vidTrak = box(
        "trak",
        box("tkhd", vidTkhd) + box("mdia", box("mdhd", vidMdhd) + vidHdlr + box("minf", box("stbl", vidStsd + vidStsz)))
    )

    // Audio track
    val audTkhd = ByteArray(84)
    val audMdhd = ByteArray(24).apply {
        writeInt32Be(this, 12, 48000)
        writeInt32Be(this, 16, 48000 * 9)
        writeInt16Be(this, 20, encodeIsoLang("spa"))
    }
    val audHdlrName = "Spanish Stereo\u0000".encodeToByteArray()
    val audHdlr = box("hdlr", ByteArray(24 + audHdlrName.size).apply {
        writeAscii(this, 8, "soun")
        audHdlrName.copyInto(this, 24)
    })
    val mp4a = box("mp4a", ByteArray(28).apply {
        writeInt16Be(this, 16, 6) // 5.1 channels
        writeInt32Be(this, 24, 48000 shl 16)
    })
    val audStsd = box("stsd", ByteArray(8 + mp4a.size).apply {
        writeInt32Be(this, 4, 1)
        mp4a.copyInto(this, 8)
    })
    val audTrak = box(
        "trak",
        box("tkhd", audTkhd) + box("mdia", box("mdhd", audMdhd) + audHdlr + box("minf", box("stbl", audStsd)))
    )

    // Subtitle track
    val subHdlrName = "English CC\u0000".encodeToByteArray()
    val subHdlr = box("hdlr", ByteArray(24 + subHdlrName.size).apply {
        writeAscii(this, 8, "sbtl")
        subHdlrName.copyInto(this, 24)
    })
    val subMdhd = ByteArray(24).apply {
        writeInt32Be(this, 12, 1000)
        writeInt32Be(this, 16, 8500)
        writeInt16Be(this, 20, encodeIsoLang("eng"))
    }
    val tx3g = box("tx3g", ByteArray(28))
    val subStsd = box("stsd", ByteArray(8 + tx3g.size).apply {
        writeInt32Be(this, 4, 1)
        tx3g.copyInto(this, 8)
    })
    val subTrak = box(
        "trak",
        box("tkhd", ByteArray(84)) + box("mdia", box("mdhd", subMdhd) + subHdlr + box("minf", box("stbl", subStsd)))
    )

    val moov = if (useVersion1Boxes) {
        largeBox("moov", mvhd + vidTrak + audTrak + subTrak)
    } else {
        box("moov", mvhd + vidTrak + audTrak + subTrak)
    }
    return ftyp + moov + box("mdat", ByteArray(8))
}

private fun buildWav(
    audioFormat: Int,
    channels: Int,
    sampleRate: Int,
    bitsPerSample: Int,
    pcmPayload: ByteArray,
    extensibleSubFormat: Int? = null
): ByteArray {
    val fmtChunkSize = if (extensibleSubFormat != null) 40 else 16
    val totalSize = 12 + (8 + fmtChunkSize) + (8 + pcmPayload.size)
    val out = ByteArray(totalSize)
    writeAscii(out, 0, "RIFF")
    writeInt32Le(out, 4, totalSize - 8)
    writeAscii(out, 8, "WAVE")
    writeAscii(out, 12, "fmt ")
    writeInt32Le(out, 16, fmtChunkSize)
    writeInt16Le(out, 20, if (extensibleSubFormat != null) 0xFFFE else audioFormat)
    writeInt16Le(out, 22, channels)
    writeInt32Le(out, 24, sampleRate)
    val blockAlign = channels * ((bitsPerSample + 7) / 8)
    writeInt32Le(out, 28, sampleRate * blockAlign)
    writeInt16Le(out, 32, blockAlign)
    writeInt16Le(out, 34, bitsPerSample)
    if (extensibleSubFormat != null) {
        writeInt16Le(out, 44, extensibleSubFormat)
    }
    val dataHeaderOff = 20 + fmtChunkSize
    writeAscii(out, dataHeaderOff, "data")
    writeInt32Le(out, dataHeaderOff + 4, pcmPayload.size)
    pcmPayload.copyInto(out, dataHeaderOff + 8)
    return out
}

@JestSuite
val mediaContainerAndHeadlessPlayerSuite: JestSuiteNode = jestSuite("MediaContainerAndHeadlessPlayerTest") {

    it("parses ISO-BMFF MP4 v0, v1 64-bit boxes, stsd dimension fallbacks, audio, and subtitle tracks", timeoutMs = 10_000L) {
        expect(MediaMp4HeaderParser.isIsoBmffHeader(ByteArray(4))).toBe(false)
        expect(MediaMp4HeaderParser.isIsoBmffHeader(byteArrayOf(0, 0, 0, 12, 'x'.code.toByte(), 'y'.code.toByte(), 'z'.code.toByte(), 'w'.code.toByte()))).toBe(false)
        expect(MediaMp4HeaderParser.parse(ByteArray(8))).toBeNull()
        expect(MediaMp4HeaderParser.parse(box("ftyp", ByteArray(8)))).toBeNull()

        val v0Mp4 = buildMultiTrackMp4(useVersion1Boxes = false)
        expect(MediaMp4HeaderParser.isIsoBmffHeader(v0Mp4)).toBe(true)
        val v0Meta = MediaMp4HeaderParser.parse(v0Mp4)
        expect(v0Meta).toBeNotNull()
        expect(abs((v0Meta?.durationSeconds ?: 0.0) - 8.5) < 0.01).toBe(true)
        expect(v0Meta?.naturalWidth).toEqual(1280)
        expect(v0Meta?.naturalHeight).toEqual(720)
        expect(v0Meta?.frameCount).toEqual(240)
        expect(v0Meta?.videoCodec).toEqual("avc1")
        expect(v0Meta?.audioTracks?.size).toEqual(1)
        expect(v0Meta?.audioTracks?.first()?.label).toEqual("Spanish Stereo")
        expect(v0Meta?.audioTracks?.first()?.language).toEqual("spa")
        expect(v0Meta?.audioTracks?.first()?.channels).toEqual(6)
        expect(v0Meta?.audioTracks?.first()?.sampleRateHz).toEqual(48000)
        expect(v0Meta?.subtitleTracks?.size).toEqual(1)
        expect(v0Meta?.subtitleTracks?.first()?.label).toEqual("English CC")
        expect(v0Meta?.subtitleTracks?.first()?.format).toEqual("tx3g")

        val v1Mp4 = buildMultiTrackMp4(useVersion1Boxes = true, tkhdDimensionsZero = true, mvhdDurationZero = true)
        val v1Meta = MediaMp4HeaderParser.parse(v1Mp4)
        expect(v1Meta).toBeNotNull()
        expect(v1Meta?.naturalWidth).toEqual(1920)
        expect(v1Meta?.naturalHeight).toEqual(1080)
        expect(abs((v1Meta?.durationSeconds ?: 0.0) - 9.0) < 0.01).toBe(true)
    }

    it("decodes 8/16/24/32-bit PCM, 32/64-bit IEEE float, and WAVE_FORMAT_EXTENSIBLE streams", timeoutMs = 10_000L) {
        expect(MediaWavDecoder.isWavHeader(ByteArray(4))).toBe(false)
        expect(MediaWavDecoder.decode(ByteArray(20))).toBeNull()

        // 8-bit unsigned PCM
        val pcm8 = buildWav(1, 1, 8000, 8, byteArrayOf(128.toByte(), 255.toByte(), 0.toByte()))
        val wav8 = MediaWavDecoder.decode(pcm8)
        expect(wav8?.bitsPerSample).toEqual(8)
        expect(abs((wav8?.monoSamples?.get(0) ?: 1f) - 0f) < 0.01f).toBe(true)
        expect((wav8?.monoSamples?.get(1) ?: 0f) > 0.9f).toBe(true)
        expect((wav8?.monoSamples?.get(2) ?: 0f) < -0.9f).toBe(true)

        // 24-bit PCM stereo
        val pcm24Payload = byteArrayOf(
            0x00, 0x00, 0x40, // +0.5
            0x00, 0x00, 0x40  // +0.5
        )
        val wav24 = MediaWavDecoder.decode(buildWav(1, 2, 44100, 24, pcm24Payload))
        expect(wav24?.channels).toEqual(2)
        expect(abs((wav24?.monoSamples?.get(0) ?: 0f) - 0.5f) < 0.01f).toBe(true)

        // 32-bit PCM
        val pcm32Payload = ByteArray(4)
        writeInt32Le(pcm32Payload, 0, Int.MAX_VALUE / 2)
        val wav32 = MediaWavDecoder.decode(buildWav(1, 1, 48000, 32, pcm32Payload))
        expect(abs((wav32?.monoSamples?.get(0) ?: 0f) - 0.5f) < 0.01f).toBe(true)

        // 32-bit IEEE float
        val f32Payload = ByteArray(4)
        writeInt32Le(f32Payload, 0, (-0.75f).toBits())
        val wavF32 = MediaWavDecoder.decode(buildWav(3, 1, 48000, 32, f32Payload))
        expect(abs((wavF32?.monoSamples?.get(0) ?: 0f) - (-0.75f)) < 0.01f).toBe(true)

        // 64-bit IEEE float with EXTENSIBLE header
        val f64Payload = ByteArray(8)
        val bits64 = 0.25.toBits()
        writeInt32Le(f64Payload, 0, (bits64 and 0xFFFFFFFFL).toInt())
        writeInt32Le(f64Payload, 4, ((bits64 ushr 32) and 0xFFFFFFFFL).toInt())
        val wavF64 = MediaWavDecoder.decode(buildWav(1, 1, 96000, 64, f64Payload, extensibleSubFormat = 3))
        expect(abs((wavF64?.monoSamples?.get(0) ?: 0f) - 0.25f) < 0.01f).toBe(true)
    }

    it("drives MediaHeadlessBufferPlayer state machine, offscreen frames, loop, WAV analyzer, and error paths", timeoutMs = 10_000L) {
        val player = MediaHeadlessBufferPlayer()
        val errors = mutableListOf<String>()
        var endedCount = 0
        var readyCount = 0
        val presentedFrames = mutableListOf<Long>()
        player.setOnError { errors.add(it) }
        player.setOnEnded { endedCount++ }
        player.setOnMediaReady { readyCount++ }
        player.setOnBeforeFramePresent { idx, _ -> presentedFrames.add(idx) }

        // Invalid and unsupported data URLs emit error callbacks
        player.setSource("data:video/mp4;base64,!!!invalid!!!")
        expect(errors.size).toEqual(1)
        player.setSource("data:video/mp4;base64,AAAA")
        expect(errors.size).toEqual(2)

        // Valid MP4 data URL with offscreen frame capture
        val mp4Url = DataUrlCodec.encodeBytes(buildMultiTrackMp4(useVersion1Boxes = false), "video/mp4")
        player.enableOffscreenFrameCapture(true)
        player.setSource(mp4Url, MediaSourceOptions(seekOffsetSeconds = 1.0))
        expect(player.isMediaReady()).toBe(true)
        expect(readyCount).toEqual(1)
        expect(player.getNaturalVideoWidth()).toEqual(1280)
        expect(player.getNaturalVideoHeight()).toEqual(720)
        expect(player.videoFrameVersion >= 1L).toBe(true)
        expect(player.copyLatestVideoFrame()).toBeNotNull()
        expect(player.getPresentedFrameCount() >= 1L).toBe(true)
        expect(presentedFrames.isNotEmpty()).toBe(true)
        player.enableOffscreenFrameCapture(false)

        // Class and property controls
        player.setClass("a b")
        player.addClass("c")
        expect(player.hasClass("c")).toBe(true)
        player.removeClass("b")
        expect(player.getClass()).toEqual("a c")
        player.setVisible(false)
        expect(player.isVisible()).toBe(false)
        player.setEnabled(false)
        expect(player.isEnabled()).toBe(false)
        player.setTooltipText("tip")
        expect(player.getTooltipText()).toEqual("tip")
        player.setPreloadMode(MediaPreloadMode.NONE)
        expect(player.getPreloadMode()).toEqual(MediaPreloadMode.NONE)
        player.setAdaptivePreloadBufferingEnabled(false)
        expect(player.isAdaptivePreloadBufferingEnabled()).toBe(false)
        player.setAntialiasing(false)
        expect(player.isAntialiasing()).toBe(false)
        player.setInternalSubtitlesEnabled(false)
        expect(player.isInternalSubtitlesEnabled()).toBe(false)
        player.setKeepScreenOn(false)
        expect(player.isKeepScreenOn()).toBe(false)
        player.setResizeMode(VideoResizeMode.FILL)
        expect(player.getResizeMode()).toEqual(VideoResizeMode.FILL)
        player.setVolume(5.0f)
        expect(player.getVolume()).toEqual(2.0f)
        player.setPlaybackSpeed(20.0f)
        expect(player.getPlaybackSpeed()).toEqual(8.0f)

        // Tracks and external SRT subtitles
        expect(player.selectAudioTrack("index:0")).toBe(true)
        expect(player.selectAudioTrack("missing")).toBe(false)
        val srtUrl = DataUrlCodec.encodeUtf8Text("1\n00:00:01,000 --> 00:00:03,000\nSub line\n", "text/plain")
        player.addExternalSubtitleTrack("SRT", "en", srtUrl)
        expect(player.selectSubtitleTrack("sub-1")).toBe(true)
        expect(player.getSubtitleCues("sub-1").size).toEqual(1)
        expect(player.selectSubtitleTrack(null)).toBe(true)
        expect(player.getSubtitleCues().isEmpty()).toBe(true)

        // Loop wrap-around then non-loop end
        player.setPlaybackSpeed(1.0f)
        player.setLoop(true)
        player.seekTo(8.0)
        player.play()
        player.stepHeadlessPlaybackIfNeeded(1.0)
        expect(player.isPlaying()).toBe(true)
        expect(player.getCurrentTimeSeconds() < 2.0).toBe(true)

        player.setLoop(false)
        player.seekTo(8.0)
        player.stepHeadlessPlaybackIfNeeded(1.0)
        expect(player.isPlaying()).toBe(false)
        expect(endedCount).toEqual(1)
        expect(abs(player.getCurrentTimeSeconds() - 8.5) < 0.01).toBe(true)

        // WAV playback + AudioAnalyzer feeding
        val sampleCount = 4410
        val wavPayload = ByteArray(sampleCount * 2)
        for (i in 0 until sampleCount) {
            val s = (sin(2.0 * PI * 440.0 * i / 44100.0) * 20000.0).roundToInt().coerceIn(-32767, 32767)
            writeInt16Le(wavPayload, i * 2, s)
        }
        val wavUrl = DataUrlCodec.encodeBytes(buildWav(1, 1, 44100, 16, wavPayload), "audio/wav")
        val analyzer = AudioAnalyzer(AudioAnalyzerConfig(fftSize = AudioFftSize.FFT_512))
        player.attachAudioAnalyzer(analyzer)
        player.setSource(wavUrl)
        player.setMuted(false)
        player.setVolume(1.0f)
        player.play()
        player.stepHeadlessPlaybackIfNeeded(0.05)
        expect(analyzer.computeEnergyBands().overallRms > 0f).toBe(true)

        player.stop()
        expect(player.getCurrentTimeSeconds()).toEqual(0.0)
        player.setSource("")
        expect(player.getDurationSeconds()).toEqual(0.0)

        analyzer.dispose()
        player.dispose()
        expect(player.copyLatestVideoFrame()).toBeNull()
    }

    it("parses WebVTT and SRT edge cases in WebVttSrtParser", timeoutMs = 10_000L) {
        expect(WebVttSrtParser.parse("   ")).toEqual(emptyList<SubtitleCue>())
        val content = "\uFEFFWEBVTT\r\n\r\nNOTE ignored comment\r\n\r\nSTYLE\r\n::cue { color: red; }\r\n\r\n1\r\n00:00:01,500 --> 00:00:03,250\r\n<b>Hello</b>&nbsp;world\r\n\r\ninvalid block\r\n\r\n00:10.000 --> bad_ts\r\nSkipped"
        val cues = WebVttSrtParser.parse(content)
        expect(cues.size).toEqual(1)
        expect(cues[0].text).toEqual("Hello world")
        expect(abs(cues[0].startTimeSeconds - 1.5) < 0.001).toBe(true)
        expect(abs(cues[0].endTimeSeconds - 3.25) < 0.001).toBe(true)
        expect(WebVttSrtParser.parseTimestampSeconds("1:2:3:4")).toBeNull()
        expect(WebVttSrtParser.parseTimestampSeconds("12.5")).toEqual(12.5)
    }
}
