@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.media.desktop.libvlc

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.AudioAnalyzerConfig
import com.nexustools.genericui.component.media.AudioFftSize
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.MediaSourceResolver
import com.nexustools.genericui.ext.media.ResolvedMediaSource
import com.nexustools.genericui.ext.media.desktop.DesktopVlcMediaExtensionProvider
import com.nexustools.genericui.ext.media.vlc.VlcConfiguration
import com.nexustools.genericui.ext.media.vlc.VlcPlatformCapabilities
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fseek
import platform.posix.ftell
import platform.posix.fwrite
import platform.posix.getenv
import platform.posix.remove
import platform.posix.SEEK_END
import platform.posix.SEEK_SET
import platform.posix.usleep
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Verifies [MediaSourceOptions] (`timelineOriginIsSeekOffset`, `byteRangeSeekable`) and
 * [MediaSourceResolver] integration alongside offline Matroska/Opus 21 ms BlockDuration playback
 * through [DesktopLibVlcAudioPlayerImpl].
 */

private fun ebmlId(id: Long): ByteArray {
    var bytesNeeded = 1
    while (bytesNeeded < 4 && (id ushr (8 * bytesNeeded)) != 0L) {
        bytesNeeded++
    }
    return ByteArray(bytesNeeded) { idx ->
        ((id ushr (8 * (bytesNeeded - 1 - idx))) and 0xFFL).toByte()
    }
}

private fun ebmlVint(value: Int): ByteArray {
    for (width in 1..4) {
        val max = (1 shl (7 * width)) - 2
        if (value <= max) {
            val encoded = value.toLong() or (1L shl (7 * width))
            return ByteArray(width) { idx ->
                ((encoded ushr (8 * (width - 1 - idx))) and 0xFFL).toByte()
            }
        }
    }
    error("EBML size too large: $value")
}

private fun ebmlElement(id: Long, payload: ByteArray): ByteArray =
    ebmlId(id) + ebmlVint(payload.size) + payload

private fun ebmlUInt(id: Long, value: Long): ByteArray {
    val bytes = if (value == 0L) {
        byteArrayOf(0)
    } else {
        val list = mutableListOf<Byte>()
        var rem = value
        while (rem > 0L) {
            list.add(0, (rem and 0xFFL).toByte())
            rem = rem ushr 8
        }
        list.toByteArray()
    }
    return ebmlElement(id, bytes)
}

private fun ebmlFloat64(id: Long, value: Double): ByteArray {
    val bits = value.toRawBits()
    return ebmlElement(id, ByteArray(8) { idx -> ((bits ushr (8 * (7 - idx))) and 0xFFL).toByte() })
}

private fun buildSynthetic21MsOpusMkvBytes(): ByteArray {
    val ebmlHeader = ebmlElement(
        0x1A45DFA3L,
        ebmlUInt(0x4286L, 1L) +
            ebmlUInt(0x42F7L, 1L) +
            ebmlUInt(0x42F2L, 4L) +
            ebmlUInt(0x42F3L, 8L) +
            ebmlElement(0x4282L, "matroska".encodeToByteArray()) +
            ebmlUInt(0x4287L, 4L) +
            ebmlUInt(0x4285L, 2L)
    )
    val segmentInfo = ebmlElement(
        0x1549A966L,
        ebmlUInt(0x2AD7B1L, 1_000_000L) +
            ebmlFloat64(0x4489L, 1200.0)
    )
    val opusHead = "OpusHead".encodeToByteArray() + byteArrayOf(
        0x01, 0x02,
        0x38, 0x01,
        0x80.toByte(), 0xBB.toByte(), 0x00, 0x00,
        0x00, 0x00,
        0x00
    )
    val audioSettings = ebmlElement(
        0xE1L,
        ebmlFloat64(0xB5L, 48_000.0) + ebmlUInt(0x9FL, 2L)
    )
    val trackEntry = ebmlElement(
        0xAEL,
        ebmlUInt(0xD7L, 1L) +
            ebmlUInt(0x73C5L, 1L) +
            ebmlUInt(0x83L, 2L) +
            ebmlElement(0x86L, "A_OPUS".encodeToByteArray()) +
            ebmlElement(0x63A2L, opusHead) +
            audioSettings
    )
    val tracks = ebmlElement(0x1654AE6BL, trackEntry)

    val opusSilencePacket = byteArrayOf(0xF8.toByte(), 0xFF.toByte(), 0xFE.toByte())
    var clusterPayload = ebmlUInt(0xE7L, 0L)
    var ptsMs = 0
    for (idx in 0 until 30) {
        val durMs = if (idx % 3 == 2) 21 else 20
        val blockHeader = byteArrayOf(
            0x81.toByte(),
            ((ptsMs shr 8) and 0xFF).toByte(),
            (ptsMs and 0xFF).toByte(),
            0x00
        )
        clusterPayload += ebmlElement(
            0xA0L,
            ebmlElement(0xA1L, blockHeader + opusSilencePacket) +
                ebmlUInt(0x9BL, durMs.toLong())
        )
        ptsMs += durMs
    }
    val cluster = ebmlElement(0x1F43B675L, clusterPayload)
    val body = segmentInfo + tracks + cluster
    return ebmlHeader + ebmlId(0x18538067L) + ebmlVint(body.size) + body
}

private fun buildSyntheticSparseSubtitle51OpusMkvBytes(): ByteArray {
    val ebmlHeader = ebmlElement(
        0x1A45DFA3L,
        ebmlUInt(0x4286L, 1L) +
            ebmlUInt(0x42F7L, 1L) +
            ebmlUInt(0x42F2L, 4L) +
            ebmlUInt(0x42F3L, 8L) +
            ebmlElement(0x4282L, "matroska".encodeToByteArray()) +
            ebmlUInt(0x4287L, 4L) +
            ebmlUInt(0x4285L, 2L)
    )
    val segmentInfo = ebmlElement(
        0x1549A966L,
        ebmlUInt(0x2AD7B1L, 1_000_000L) +
            ebmlFloat64(0x4489L, 3000.0)
    )
    // RFC 7845 5.1 surround OpusHead (6 channels, mapping family 1, 4 streams, 2 coupled: [0, 4, 1, 2, 3, 5])
    val opusHead51 = "OpusHead".encodeToByteArray() + byteArrayOf(
        0x01, 0x06,
        0x38, 0x01,
        0x80.toByte(), 0xBB.toByte(), 0x00, 0x00,
        0x00, 0x00,
        0x01,
        0x04, 0x02,
        0x00, 0x04, 0x01, 0x02, 0x03, 0x05
    )
    val audioTrack = ebmlElement(
        0xAEL,
        ebmlUInt(0xD7L, 1L) +
            ebmlUInt(0x73C5L, 1L) +
            ebmlUInt(0x83L, 2L) +
            ebmlElement(0x86L, "A_OPUS".encodeToByteArray()) +
            ebmlElement(0x63A2L, opusHead51) +
            ebmlElement(0xE1L, ebmlFloat64(0xB5L, 48_000.0) + ebmlUInt(0x9FL, 6L))
    )
    val subtitleTrack = ebmlElement(
        0xAEL,
        ebmlUInt(0xD7L, 2L) +
            ebmlUInt(0x73C5L, 2L) +
            ebmlUInt(0x83L, 17L) +
            ebmlElement(0x86L, "S_TEXT/UTF8".encodeToByteArray())
    )
    val tracks = ebmlElement(0x1654AE6BL, audioTrack + subtitleTrack)

    // 4-stream multi-channel Opus silence packet (streams 0..2 self-delimited, stream 3 final)
    val multiStreamOpusSilence = byteArrayOf(
        0xFC.toByte(), 0x01, 0x00,
        0xFC.toByte(), 0x01, 0x00,
        0xFC.toByte(), 0x01, 0x00,
        0xF8.toByte(), 0xFF.toByte(), 0xFE.toByte()
    )
    var cluster1Payload = ebmlUInt(0xE7L, 0L)
    var ptsMs = 0
    for (idx in 0 until 60) {
        val durMs = if (idx % 3 == 2) 21 else 20
        val blockHeader = byteArrayOf(
            0x81.toByte(),
            ((ptsMs shr 8) and 0xFF).toByte(),
            (ptsMs and 0xFF).toByte(),
            0x00
        )
        cluster1Payload += ebmlElement(
            0xA0L,
            ebmlElement(0xA1L, blockHeader + multiStreamOpusSilence) +
                ebmlUInt(0x9BL, durMs.toLong())
        )
        if (idx == 0) {
            val subHeader = byteArrayOf(0x82.toByte(), 0x00, 0x00, 0x00)
            cluster1Payload += ebmlElement(
                0xA0L,
                ebmlElement(0xA1L, subHeader + "Opening line".encodeToByteArray()) +
                    ebmlUInt(0x9BL, 200L)
            )
        }
        ptsMs += durMs
    }
    var cluster2Payload = ebmlUInt(0xE7L, ptsMs.toLong())
    for (idx in 0 until 60) {
        val durMs = if (idx % 3 == 2) 21 else 20
        val relPts = idx * 20
        val blockHeader = byteArrayOf(
            0x81.toByte(),
            ((relPts shr 8) and 0xFF).toByte(),
            (relPts and 0xFF).toByte(),
            0x00
        )
        cluster2Payload += ebmlElement(
            0xA0L,
            ebmlElement(0xA1L, blockHeader + multiStreamOpusSilence) +
                ebmlUInt(0x9BL, durMs.toLong())
        )
    }
    val body = segmentInfo + tracks +
        ebmlElement(0x1F43B675L, cluster1Payload) +
        ebmlElement(0x1F43B675L, cluster2Payload)
    return ebmlHeader + ebmlId(0x18538067L) + ebmlVint(body.size) + body
}

@JestSuite
val desktopLibVlcOpusAndSourceOptionsSuite: JestSuiteNode = jestSuite("DesktopLibVlcOpusAndSourceOptionsTest") {

    afterEach {
        MediaExtension.registerMediaSourceResolver(null)
        MediaExtension.resetProvidersForTest()
    }

    it("testMediaSourceResolverAndTimelineOriginOptionsWithoutUrlHeuristics", timeoutMs = 15_000L) {
        DesktopVlcMediaExtensionProvider.install("macOS")
        val resolvedUrls = mutableListOf<String>()
        MediaExtension.registerMediaSourceResolver(
            MediaSourceResolver { url, options ->
                resolvedUrls.add(url)
                if (url.startsWith("synth://")) {
                    ResolvedMediaSource(
                        resolvedUrl = null,
                        options = options.copy(
                            durationOverrideSeconds = options.durationOverrideSeconds ?: 90.0
                        )
                    )
                } else {
                    ResolvedMediaSource(url, options)
                }
            }
        )
        val widget = DesktopNativeWidget("macOS", "libvlc-video")
        val player = DesktopLibVlcVideoPlayerImpl(nativeWidget = widget, platformName = "macOS")
        try {
            player.setSource(
                "synth://offset-stream",
                MediaSourceOptions(
                    seekOffsetSeconds = 45.5,
                    durationOverrideSeconds = 120.0,
                    timelineOriginIsSeekOffset = true,
                    byteRangeSeekable = false
                )
            )
            expect(resolvedUrls).toEqual(listOf("synth://offset-stream"))
            expect(player.isMediaReady()).toBe(true)
            expect(player.getCurrentTimeSeconds()).toEqual(45.5)
            expect(player.getDurationSeconds()).toEqual(120.0)
        } finally {
            player.dispose()
        }
    }

    it("testDesktopLibVlcAudioPlayerDecodesSynthetic21MsOpusMkvWithAnalyzer", timeoutMs = 15_000L) {
        DesktopVlcMediaExtensionProvider.install("macOS")
        val tmpDir = getenv("TMPDIR")?.toKString()?.trimEnd('/') ?: "/tmp"
        val mkvPath = "$tmpDir/genericui_opus_21ms_test.mkv"
        val data = buildSynthetic21MsOpusMkvBytes()
        val fp = fopen(mkvPath, "wb")
        expect(fp != null).toBe(true)
        try {
            memScoped {
                val pinned = allocArray<ByteVar>(data.size)
                for (i in data.indices) {
                    pinned[i] = data[i]
                }
                fwrite(pinned, 1u, data.size.toULong(), fp)
            }
        } finally {
            fclose(fp)
        }

        val audioImpl = DesktopLibVlcAudioPlayerImpl()
        val analyzer = AudioAnalyzer(AudioAnalyzerConfig(fftSize = AudioFftSize.FFT_1024))
        var errorMessage: String? = null
        try {
            audioImpl.setOnError { msg -> errorMessage = msg }
            audioImpl.attachAudioAnalyzer(analyzer)
            audioImpl.setVolume(0.0f)
            audioImpl.setSource(mkvPath, MediaSourceOptions(seekOffsetSeconds = 0.0))
            audioImpl.play()
            var ticks = 0
            while (ticks < 40) {
                usleep(25_000u)
                ticks++
            }
            expect(errorMessage == null).toBe(true)
        } finally {
            audioImpl.stop()
            audioImpl.dispose()
            analyzer.dispose()
            remove(mkvPath)
        }
    }

    it("testSparseSubtitle51OpusMkvUsesStockDemuxWithoutResetPcrMuting", timeoutMs = 15_000L) {
        DesktopVlcMediaExtensionProvider.install("macOS")
        val mediaOptions = VlcPlatformCapabilities.buildMediaOptions(
            config = VlcConfiguration(),
            seekOffsetSeconds = 0.0,
            includeVideoOptions = true,
            allowWindowVoutOption = true,
            includeHttpReconnect = true,
            isMacOs = true
        )
        expect(mediaOptions.none { it.contains("avformat") || it.contains("demux=mp4") }).toBe(true)

        val tmpDir = getenv("TMPDIR")?.toKString()?.trimEnd('/') ?: "/tmp"
        val mkvPath = "$tmpDir/genericui_opus_51_sparse_sub_test.mkv"
        val data = buildSyntheticSparseSubtitle51OpusMkvBytes()
        val fp = fopen(mkvPath, "wb")
        expect(fp != null).toBe(true)
        try {
            memScoped {
                val pinned = allocArray<ByteVar>(data.size)
                for (i in data.indices) {
                    pinned[i] = data[i]
                }
                fwrite(pinned, 1u, data.size.toULong(), fp)
            }
        } finally {
            fclose(fp)
        }

        val widget = DesktopNativeWidget("macOS", "libvlc-video")
        val videoImpl = DesktopLibVlcVideoPlayerImpl(nativeWidget = widget, platformName = "macOS")
        val analyzer = AudioAnalyzer(AudioAnalyzerConfig(fftSize = AudioFftSize.FFT_1024))
        var errorMessage: String? = null
        try {
            videoImpl.setOnError { msg -> errorMessage = msg }
            videoImpl.attachAudioAnalyzer(analyzer)
            videoImpl.setMuted(false)
            videoImpl.setVolume(0.0f)
            videoImpl.setSource(mkvPath, MediaSourceOptions(seekOffsetSeconds = 0.0))
            videoImpl.play()
            var ticks = 0
            while (ticks < 60) {
                usleep(25_000u)
                videoImpl.tickVBlank()
                expect(videoImpl.audioMutedForTest() != true).toBe(true)
                ticks++
            }
            expect(errorMessage == null).toBe(true)
            expect(videoImpl.isMuted()).toBe(false)
        } finally {
            videoImpl.stop()
            videoImpl.dispose()
            analyzer.dispose()
            remove(mkvPath)
        }
    }

    it("testMacosNetworkMonitorIgnoresOnlineToOnlineInterfaceTransitionsAndEmitsOfflineOnlineTransitions", timeoutMs = 10_000L) {
        // Seed initial online state before attaching listener so order-independent transitions are verified.
        DesktopVlcNetworkMonitor.onNativeConnectivityUpdate(true)
        val observed = mutableListOf<Boolean>()
        val disposable = MediaExtension.addNetworkConnectivityListener { isOnline ->
            observed.add(isOnline)
        }
        try {
            // Repeated true (e.g. awdl0/llw0/utun auxiliary interface changes) must not emit.
            DesktopVlcNetworkMonitor.onNativeConnectivityUpdate(true)
            DesktopVlcNetworkMonitor.onNativeConnectivityUpdate(true)
            expect(observed).toEqual(emptyList<Boolean>())

            // Genuine offline -> online transition emits false then true; subsequent online stays quiet.
            DesktopVlcNetworkMonitor.onNativeConnectivityUpdate(false)
            DesktopVlcNetworkMonitor.onNativeConnectivityUpdate(false)
            DesktopVlcNetworkMonitor.onNativeConnectivityUpdate(true)
            DesktopVlcNetworkMonitor.onNativeConnectivityUpdate(true)
            expect(observed).toEqual(listOf(false, true))
        } finally {
            disposable.dispose()
        }
    }

    it("testMacosReplacementOpusDecoderEliminatesBlockDuration21MsClicksAndOverread", timeoutMs = 20_000L) {
        val basePluginsDir = "/Applications/VLC.app/Contents/MacOS/plugins"
        val resolved = MacosOpusVlcPluginInstaller.resolvePluginPath(basePluginsDir)
        expect(resolved.contains(basePluginsDir)).toBe(true)
        expect(GeneratedMacosOpusVlcPlugin.sha256.isNotEmpty()).toBe(true)
        expect(LibVlcBindings.isAvailable).toBe(true)

        val tonePackets = listOf(
            "7c8801c46bbd08e73be8000039cf144a70b2668a7ecf58d495158475bf236c1d87b28e53d57cb834e66b7a0cb3e46cd6a6381370491536a8f73e1f5f7b5781ce39cc1ce39ffa379c92751d37196045dd3291198bd33158c31776b6d23fd51e636ef8a8d9b1483e5a406014c57ed0",
            "7c8802a847291ef1dcf9ea1e1d61f83ad5a49c622ac5fee2e0cac6b1cc92468572fc400aa657f482d5bfdf3f9be7f2d4fdbe12a53d9523972400d8d03f2826d21eadc156acbedf",
            "7c880277528d35db9c38e355193e15e8dca3a1d6b6a69974cec8f7f9d5a5d13669c7947b59799d683b1b169a37a2ea7373da63406837ece42a6ffaebd6f401767f6d0a0eaac535c42ddede9503ff",
            "7c880277528d35db9c38e34f6c7aa0e77010094fce5dc104bcdede8cc19a1e2fe9755cc8b10a5557359dbe3473da81edb420b9a79203879b64b82e157f0030cdddddfb361a9909ac5e71ba",
            "7c880277528d35db9c38e34f70111a838a6f74d16bf37190dbef5c2aaf0515f98bdfcb6c2317350d598e458a35f128fd5655ead0f60abe8a8e91b6d90c39bdce7404168fea6e0316f9e00f9d955582df",
            "7c880277528d468abd20e355ceca4cf1f4d586f768cdfa827cefaa337096feaffb7bd3dce6260efad3b1a4d37dcb3ff0b67ecb36fa05b6ff6e75614221c3b2f0784b8203055581dd3dc0826103ae3c1613f4f2df",
            "7c880277528d35db9c38e355193df98257aa6a93f1904b25a2a2307262521f560370d1c45c64605ba1905f06c5910abbe0ec8dfe90f7b51e2826340a3a5a8874b9c229fffbddc072436fb956bfb0cc95",
            "7c880277528d35db9c38e34c9a3d278c543ab90c374a86555a3177f9ecde4c40722f6aba9b7204a13d16604508e6a19d162e38aeb3fc051b6d2c69d41cb0ab8b895e86974d585cd941f43d64ce4a",
            "7c880277528d468abd20e352f4eb7bcb0d1f66ce101c239f2975ffdea23f096eae6b499f7dcc8771390fdd35162867a2ed49c90116a20f949edd47b122bb535ff9a00f2e1a765d0562439786df666ebc13c1bf",
            "7c880277528d35db9c38e34edeaa58844d869e3bd642c05bbc916907954bd83343cc4affba9b525a6d9ffb8eaac69e42aa7e8bf23f9635369ea074d61c35bc1335069d468ff9d30f785ecff8bed5",
            "7c880277528d468abd20e35510f733be0d8281949459b0fe7c5a5bdc4e225d6211fdb61c6e77ec80f7d6148158edbc50c965e1243b2258bd8c2cd5eb0919eab53e635c280df496cc2fea958f72d5",
            "7c880277528d35db9c38e355193ec8fd97905b46dc75158f05497a788386a5fa17ca15852bb281bbc9e56cd2f06a5521cb1efeb5cc3e4737dcb8b1ed05123e8013880edd4c206375b2b81acf0f65"
        ).map { hex ->
            ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        }

        val ebmlHeader = ebmlElement(
            0x1A45DFA3L,
            ebmlUInt(0x4286L, 1L) + ebmlUInt(0x42F7L, 1L) + ebmlUInt(0x42F2L, 4L) +
                ebmlUInt(0x42F3L, 8L) + ebmlElement(0x4282L, "matroska".encodeToByteArray()) +
                ebmlUInt(0x4287L, 4L) + ebmlUInt(0x4285L, 2L)
        )
        val segmentInfo = ebmlElement(0x1549A966L, ebmlUInt(0x2AD7B1L, 1_000_000L) + ebmlFloat64(0x4489L, 720.0))
        val opusHead = "OpusHead".encodeToByteArray() + byteArrayOf(
            0x01, 0x02, 0x38, 0x01, 0x80.toByte(), 0xBB.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00
        )
        val trackEntry = ebmlElement(
            0xAEL,
            ebmlUInt(0xD7L, 1L) + ebmlUInt(0x73C5L, 1L) + ebmlUInt(0x83L, 2L) +
                ebmlElement(0x86L, "A_OPUS".encodeToByteArray()) +
                ebmlElement(0x63A2L, opusHead) +
                ebmlElement(0xE1L, ebmlFloat64(0xB5L, 48_000.0) + ebmlUInt(0x9FL, 2L))
        )
        val tracks = ebmlElement(0x1654AE6BL, trackEntry)

        var clusterPayload = ebmlUInt(0xE7L, 0L)
        var ptsMs = 0
        val totalPackets = 36
        for (idx in 0 until totalPackets) {
            val durMs = if (idx % 3 == 2) 21 else 20
            val blockHeader = byteArrayOf(
                0x81.toByte(),
                ((ptsMs shr 8) and 0xFF).toByte(),
                (ptsMs and 0xFF).toByte(),
                0x00
            )
            clusterPayload += ebmlElement(
                0xA0L,
                ebmlElement(0xA1L, blockHeader + tonePackets[idx % tonePackets.size]) +
                    ebmlUInt(0x9BL, durMs.toLong())
            )
            ptsMs += durMs
        }
        val body = segmentInfo + tracks + ebmlElement(0x1F43B675L, clusterPayload)
        val mkvBytes = ebmlHeader + ebmlId(0x18538067L) + ebmlVint(body.size) + body

        val tmpDir = getenv("TMPDIR")?.toKString()?.trimEnd('/') ?: "/tmp"
        val mkvPath = "$tmpDir/genericui_opus_21ms_overread_repro.mkv"
        val rawPath = "$tmpDir/genericui_opus_21ms_overread_repro.raw"
        remove(rawPath)
        val fpOut = fopen(mkvPath, "wb")
        expect(fpOut != null).toBe(true)
        try {
            mkvBytes.usePinned { pinned ->
                fwrite(pinned.addressOf(0), 1u, mkvBytes.size.toULong(), fpOut)
            }
        } finally {
            fclose(fpOut)
        }

        val inst = LibVlcBindings.libvlc_new(
            listOf(
                "--no-video",
                "--vout=dummy",
                "--aout=afile",
                "--audiofile-format=float32",
                "--no-audiofile-wav",
                "--audiofile-file=$rawPath",
                "--quiet"
            )
        )
        expect(inst != null).toBe(true)
        val player = LibVlcBindings.libvlc_media_player_new(inst)
        val media = LibVlcBindings.libvlc_media_new_path(inst, mkvPath)
        try {
            expect(player != null && media != null).toBe(true)
            LibVlcBindings.libvlc_media_player_set_media(player, media)
            expect(LibVlcBindings.libvlc_media_player_play(player) == 0).toBe(true)
            var waited = 0
            while (waited < 400) {
                val st = LibVlcBindings.libvlc_media_player_get_state(player)
                if (st == 6 || st == 7) break
                usleep(25_000u)
                waited++
            }
            LibVlcBindings.libvlc_media_player_stop(player)
        } finally {
            LibVlcBindings.libvlc_media_release(media)
            LibVlcBindings.libvlc_media_player_release(player)
            LibVlcBindings.libvlc_release(inst)
        }

        try {
            val fpIn = fopen(rawPath, "rb")
            expect(fpIn != null).toBe(true)
            val byteSize: Int
            val rawBytes: ByteArray
            try {
                fseek(fpIn, 0, SEEK_END)
                byteSize = ftell(fpIn).toInt()
                fseek(fpIn, 0, SEEK_SET)
                rawBytes = ByteArray(byteSize)
                if (byteSize > 0) {
                    rawBytes.usePinned { pinned ->
                        fread(pinned.addressOf(0), 1u, byteSize.toULong(), fpIn)
                    }
                }
            } finally {
                fclose(fpIn)
            }
            val floatCount = byteSize / 4
            val frameCount = floatCount / 2
            var nanOrInf = 0
            var maxAbs = 0.0f
            var sumSq = 0.0
            for (i in 0 until floatCount) {
                val b0 = rawBytes[i * 4].toInt() and 0xFF
                val b1 = rawBytes[i * 4 + 1].toInt() and 0xFF
                val b2 = rawBytes[i * 4 + 2].toInt() and 0xFF
                val b3 = rawBytes[i * 4 + 3].toInt() and 0xFF
                val bits = b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
                val v = Float.fromBits(bits)
                if (!v.isFinite()) {
                    nanOrInf++
                } else {
                    val av = abs(v)
                    if (av > maxAbs) maxAbs = av
                    sumSq += (v.toDouble() * v.toDouble())
                }
            }
            val rms = if (floatCount > 0) sqrt(sumSq / floatCount) else 0.0
            expect(frameCount >= 30 * 960).toBe(true)
            expect(frameCount <= totalPackets * 960).toBe(true)
            expect(nanOrInf).toEqual(0)
            expect(maxAbs <= 1.0f).toBe(true)
            expect(rms > 0.01).toBe(true)
        } finally {
            remove(mkvPath)
            remove(rawPath)
        }
    }
}
