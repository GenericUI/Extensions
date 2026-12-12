package com.nexustools.genericui.ext.media

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.component.media.SubtitleCue
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.ext.media.vlc.VlcAudioOutputDevice
import com.nexustools.genericui.ext.media.vlc.VlcAudioOutputModule
import com.nexustools.genericui.ext.media.vlc.VlcBackendConfigHandler
import com.nexustools.genericui.ext.media.vlc.VlcConfiguration
import com.nexustools.genericui.ext.media.vlc.VlcDeinterlaceMode
import com.nexustools.genericui.ext.media.vlc.VlcHardwareDecodeMode
import com.nexustools.genericui.ext.media.vlc.VlcVideoRendererMode
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.schema.SchemaEvalContext
import com.nexustools.knode.schema.SchemaOption
import com.nexustools.knode.schema.SelectFieldSpec

private fun w9BuildWav(
    audioFormat: Int,
    channels: Int,
    sampleRate: Int,
    bitsPerSample: Int,
    payload: ByteArray,
    extensible: Boolean = false
): ByteArray {
    val fmtChunkSize = if (extensible) 40 else 16
    val fmtPadded = fmtChunkSize + (fmtChunkSize and 1)
    val dataPadded = payload.size + (payload.size and 1)
    val total = 12 + 8 + fmtPadded + 8 + dataPadded
    val out = ByteArray(total)
    fun putAscii(off: Int, s: String) {
        for (i in s.indices) out[off + i] = s[i].code.toByte()
    }
    fun put16(off: Int, v: Int) {
        out[off] = (v and 0xFF).toByte()
        out[off + 1] = ((v ushr 8) and 0xFF).toByte()
    }
    fun put32(off: Int, v: Int) {
        out[off] = (v and 0xFF).toByte()
        out[off + 1] = ((v ushr 8) and 0xFF).toByte()
        out[off + 2] = ((v ushr 16) and 0xFF).toByte()
        out[off + 3] = ((v ushr 24) and 0xFF).toByte()
    }
    val blockAlign = channels * ((bitsPerSample + 7) / 8)
    putAscii(0, "RIFF")
    put32(4, total - 8)
    putAscii(8, "WAVE")
    putAscii(12, "fmt ")
    put32(16, fmtChunkSize)
    put16(20, if (extensible) 0xFFFE else audioFormat)
    put16(22, channels)
    put32(24, sampleRate)
    put32(28, sampleRate * blockAlign)
    put16(32, blockAlign)
    put16(34, bitsPerSample)
    if (extensible) {
        put16(44, audioFormat)
    }
    val dataOff = 12 + 8 + fmtPadded
    putAscii(dataOff, "data")
    put32(dataOff + 4, payload.size)
    payload.copyInto(out, dataOff + 8)
    return out
}

@JestSuite
val wave9MediaCommonSuite: JestSuiteNode = jestSuite("Wave9MediaCommonTest") {

    afterEach {
        MediaExtension.resetProvidersForTest()
    }

    it("covers MediaWavDecoder 8/16/24/32 PCM, 32/64 IEEE float, extensible headers, and invalid inputs", timeoutMs = 10_000L) {
        expect(MediaWavDecoder.isWavHeader(ByteArray(4))).toBe(false)
        expect(MediaWavDecoder.isWavHeader("NOPE0000WAVE".encodeToByteArray())).toBe(false)
        expect(MediaWavDecoder.decode("RIFF0000WAVE".encodeToByteArray())).toBeNull()

        // 8-bit PCM stereo (0 -> -1.0, 255 -> ~+1.0)
        val wav8 = w9BuildWav(1, 2, 8000, 8, byteArrayOf(0, 255.toByte(), 128.toByte(), 128.toByte()))
        val d8 = MediaWavDecoder.decode(wav8)!!
        expect(d8.channels).toEqual(2)
        expect(d8.bitsPerSample).toEqual(8)
        expect(d8.monoSamples.size).toEqual(2)

        // 24-bit PCM mono
        val wav24 = w9BuildWav(1, 1, 16000, 24, byteArrayOf(0, 0, 0x40, 0, 0, (-0x40).toByte()))
        val d24 = MediaWavDecoder.decode(wav24)!!
        expect(d24.bitsPerSample).toEqual(24)
        expect(d24.monoSamples[0] > 0f).toBe(true)
        expect(d24.monoSamples[1] < 0f).toBe(true)

        // 32-bit PCM mono
        val p32 = byteArrayOf(0, 0, 0, 0x40)
        val wav32 = w9BuildWav(1, 1, 16000, 32, p32)
        val d32 = MediaWavDecoder.decode(wav32)!!
        expect(d32.bitsPerSample).toEqual(32)
        expect(d32.monoSamples[0] > 0f).toBe(true)

        // 32-bit IEEE float (0.5f) + extensible header
        val fBits = (0.5f).toBits()
        val f32Payload = byteArrayOf(
            (fBits and 0xFF).toByte(),
            ((fBits ushr 8) and 0xFF).toByte(),
            ((fBits ushr 16) and 0xFF).toByte(),
            ((fBits ushr 24) and 0xFF).toByte()
        )
        val wavF32 = w9BuildWav(3, 1, 22050, 32, f32Payload, extensible = true)
        val dF32 = MediaWavDecoder.decode(wavF32)!!
        expect(dF32.monoSamples[0]).toEqual(0.5f)

        // 64-bit IEEE float (-0.25)
        val dBits = (-0.25).toBits()
        val f64Payload = ByteArray(8) { idx -> ((dBits ushr (idx * 8)) and 0xFFL).toByte() }
        val wavF64 = w9BuildWav(3, 1, 44100, 64, f64Payload)
        val dF64 = MediaWavDecoder.decode(wavF64)!!
        expect(dF64.monoSamples[0]).toEqual(-0.25f)

        // Unknown format code & unsupported bit depth still decode safely to 0f
        val wavUnk = w9BuildWav(99, 1, 8000, 16, byteArrayOf(1, 2))
        expect(MediaWavDecoder.decode(wavUnk)!!.monoSamples[0]).toEqual(0f)
    }

    it("covers MediaPlayerSettingsSchemaFactory target variants, reactive options, and value map coercion", timeoutMs = 10_000L) {
        val handler = object : VlcBackendConfigHandler {
            override fun onVlcConfigurationChanged(configuration: VlcConfiguration) {}
            override fun listAudioOutputModules(): List<VlcAudioOutputModule> = listOf(
                VlcAudioOutputModule("wasapi", "WASAPI"),
                VlcAudioOutputModule(" ", "Blank")
            )
            override fun listAudioOutputDevices(audioOutputModule: String): List<VlcAudioOutputDevice> =
                if (audioOutputModule == "wasapi") {
                    listOf(VlcAudioOutputDevice("dev1", "Speakers"), VlcAudioOutputDevice("", "Ignore"))
                } else {
                    emptyList()
                }
            override fun listSupportedHardwareDecodeModes(): List<VlcHardwareDecodeMode> =
                listOf(VlcHardwareDecodeMode.NONE, VlcHardwareDecodeMode.ANY)
            override fun listSupportedVideoRenderers(): List<VlcVideoRendererMode> =
                listOf(VlcVideoRendererMode.AUTO)
        }
        MediaExtension.registerVlcConfigHandler(handler)

        val audioOnly = MediaPlayerSettingsSchemaFactory.buildVlcSettingsSchema(MediaPlayerSettingsTarget.AUDIO)
        expect(audioOnly.nodes.any { it.key == "videoRenderer" }).toBe(false)

        val both = MediaPlayerSettingsSchemaFactory.buildVlcSettingsSchema(MediaPlayerSettingsTarget.BOTH)
        expect(both.nodes.any { it.key == "videoRenderer" }).toBe(true)

        val modField = both.nodes.first { it.key == "audioOutputModule" } as SelectFieldSpec
        val modOpts = modField.optionsProvider?.invoke(SchemaEvalContext(values = emptyMap()))
        expect(modOpts?.any { it.value == "wasapi" }).toBe(true)

        val devField = both.nodes.first { it.key == "audioOutputDeviceId" } as SelectFieldSpec
        val devOpts = devField.optionsProvider?.invoke(SchemaEvalContext(values = mapOf("audioOutputModule" to "wasapi")))
        expect(devOpts?.any { it.value == "dev1" }).toBe(true)

        val rendererField = both.nodes.first { it.key == "videoRenderer" } as SelectFieldSpec
        expect(rendererField.optionsProvider?.invoke(SchemaEvalContext(values = emptyMap()))?.size).toEqual(1)
        val hwField = both.nodes.first { it.key == "hardwareDecode" } as SelectFieldSpec
        expect(hwField.optionsProvider?.invoke(SchemaEvalContext(values = emptyMap()))?.size).toEqual(2)

        val ruleOpts = both.reactiveRules.single().syncEvaluator?.invoke(SchemaEvalContext(values = mapOf("audioOutputModule" to "wasapi"))) as? List<*>
        expect(ruleOpts?.any { (it as? SchemaOption)?.value == "dev1" }).toBe(true)

        val emptySchema = MediaPlayerSettingsSchemaFactory.emptySettingsSchema(MediaPlayerSettingsTarget.VIDEO)
        expect(emptySchema.id).toEqual("media_player_settings_video")
        expect(emptySchema.nodes.isEmpty()).toBe(true)

        val baseCfg = VlcConfiguration(
            audioOutputModule = "pulse",
            audioOutputDeviceId = "default",
            videoRenderer = VlcVideoRendererMode.AUTO,
            hardwareDecode = VlcHardwareDecodeMode.ANY,
            deinterlaceMode = VlcDeinterlaceMode.YADIF,
            spdifPassthrough = true,
            networkCachingMs = 500,
            fileCachingMs = 200
        )
        val map = MediaPlayerSettingsSchemaFactory.toValueMap(baseCfg)
        expect(map["audioOutputModule"]).toEqual("pulse")
        expect(map["spdifPassthrough"]).toEqual(true)

        val parsed = MediaPlayerSettingsSchemaFactory.fromValueMap(
            mapOf(
                "audioOutputModule" to " wasapi ",
                "audioOutputDeviceId" to " dev1 ",
                "videoRenderer" to VlcVideoRendererMode.OPENGL,
                "hardwareDecode" to "none",
                "deinterlaceMode" to VlcDeinterlaceMode.OFF,
                "spdifPassthrough" to "false",
                "networkCachingMs" to "999999",
                "fileCachingMs" to -50
            ),
            baseCfg
        )
        expect(parsed.audioOutputModule).toEqual("wasapi")
        expect(parsed.audioOutputDeviceId).toEqual("dev1")
        expect(parsed.videoRenderer).toEqual(VlcVideoRendererMode.OPENGL)
        expect(parsed.hardwareDecode).toEqual(VlcHardwareDecodeMode.NONE)
        expect(parsed.deinterlaceMode).toEqual(VlcDeinterlaceMode.OFF)
        expect(parsed.spdifPassthrough).toBe(false)
        expect(parsed.networkCachingMs).toEqual(60000)
        expect(parsed.fileCachingMs).toEqual(0)

        val fallbackParsed = MediaPlayerSettingsSchemaFactory.fromValueMap(emptyMap(), baseCfg)
        expect(fallbackParsed).toEqual(baseCfg)
    }

    it("covers MediaHeadlessBufferPlayer UI surface properties, error paths, subtitles, loop, and end-of-stream playback", timeoutMs = 10_000L) {
        val player = MediaHeadlessBufferPlayer()
        val analyzer = AudioAnalyzer()
        try {
            player.setClass(" a b ")
            player.addClass("c")
            player.addClass("b")
            expect(player.hasClass("b")).toBe(true)
            expect(player.hasClass("c")).toBe(true)
            player.removeClass("b")
            expect(player.hasClass("b")).toBe(false)
            expect(player.getClass()).toEqual("a c")
            player.setVisible(false)
            expect(player.isVisible()).toBe(false)
            player.setEnabled(false)
            expect(player.isEnabled()).toBe(false)
            player.setTooltipText("Player Tip")
            expect(player.getTooltipText()).toEqual("Player Tip")
            expect(player.getBounds()).toEqual(Rect(0, 0, 0, 0))
            player.applyComputedStyle(ComputedStyle())
            player.setPreloadMode(MediaPreloadMode.NONE)
            expect(player.getPreloadMode()).toEqual(MediaPreloadMode.NONE)
            player.setAdaptivePreloadBufferingEnabled(false)
            expect(player.isAdaptivePreloadBufferingEnabled()).toBe(false)
            player.setAntialiasing(false)
            expect(player.isAntialiasing()).toBe(false)
            player.setKeepScreenOn(false)
            expect(player.isKeepScreenOn()).toBe(false)
            player.setInternalSubtitlesEnabled(true)
            expect(player.isInternalSubtitlesEnabled()).toBe(true)
            player.setResizeMode(VideoResizeMode.FILL)
            expect(player.getResizeMode()).toEqual(VideoResizeMode.FILL)
            player.setOnClick(null); player.setOnDoubleClick(null); player.setOnContextMenu(null)
            player.setOnPointerDown(null); player.setOnPointerMove(null); player.setOnPointerUp(null)
            player.setOnWheel(null); player.setOnKeyDown(null); player.setOnKeyUp(null)

            val errors = mutableListOf<String>()
            var endedCount = 0
            player.setOnError { errors.add(it) }
            player.setOnEnded { endedCount++ }
            player.setOnDurationChanged {}
            player.setOnTimeUpdate {}
            player.setOnPlayingStateChanged {}
            player.setOnBufferingChanged {}
            player.setOnBufferingStateChanged {}
            player.setOnBufferedRangesChanged {}
            player.setOnTracksChanged {}
            player.setOnMediaReady {}
            player.setOnBeforeFramePresent { _, _ -> }

            // Error branches: malformed data URL, unsupported data container, missing local file
            player.setSource("data:audio/wav;base64,!!!not-base64!!!", MediaSourceOptions())
            player.setSource(DataUrlCodec.encodeUtf8Text("not a wav", "text/plain"), MediaSourceOptions())
            player.setSource("file:///nonexistent_w9_missing_file_12345.mp4", MediaSourceOptions())
            expect(errors.size).toEqual(3)

            // Valid WAV data URL playback -> subtitles -> loop -> end-of-stream
            val wavBytes = w9BuildWav(1, 1, 8000, 16, ByteArray(1600) { (it and 0x3F).toByte() })
            val wavUrl = DataUrlCodec.encodeBytes(wavBytes, "audio/wav")
            player.setSource(wavUrl, MediaSourceOptions())
            expect(player.isMediaReady()).toBe(true)
            player.updateDurationOverride(0.5)
            expect(player.getDurationSeconds()).toEqual(0.5)
            expect(player.selectAudioTrack("index:0")).toBe(true)
            expect(player.selectAudioTrack("missing")).toBe(false)

            val vtt = DataUrlCodec.encodeUtf8Text("WEBVTT\n\n00:00:00.000 --> 00:00:00.400\nSub1\n", "text/vtt")
            player.addExternalSubtitleTrack("EN", "en", vtt)
            expect(player.getSubtitleCues().size).toEqual(1)
            expect(player.selectSubtitleTrack("index:0")).toBe(true)
            expect(player.selectSubtitleTrack(null)).toBe(true)
            expect(player.getSubtitleCues()).toEqual(emptyList<SubtitleCue>())

            player.attachAudioAnalyzer(analyzer)
            player.setVolume(0.8f)
            player.setPlaybackSpeed(1.0f)
            player.setLoop(true)
            player.play()
            player.stepHeadlessPlaybackIfNeeded(0.6)
            expect(player.isPlaying()).toBe(true)
            expect(endedCount).toEqual(0)

            player.setLoop(false)
            player.seekTo(0.4)
            player.stepHeadlessPlaybackIfNeeded(0.2)
            expect(player.isPlaying()).toBe(false)
            expect(endedCount).toEqual(1)
            player.stop()
        } finally {
            player.dispose()
            analyzer.dispose()
        }
    }
}
