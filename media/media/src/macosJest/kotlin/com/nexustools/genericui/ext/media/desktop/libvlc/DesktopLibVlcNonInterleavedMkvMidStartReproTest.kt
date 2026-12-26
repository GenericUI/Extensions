@file:OptIn(
    kotlinx.cinterop.ExperimentalForeignApi::class,
    kotlin.experimental.ExperimentalNativeApi::class,
    kotlinx.coroutines.DelicateCoroutinesApi::class,
    kotlinx.coroutines.ExperimentalCoroutinesApi::class
)

package com.nexustools.genericui.ext.media.desktop.libvlc

import com.nexustools.genericui.ext.media.desktop.DesktopVlcMediaExtensionProvider
import com.nexustools.knode.KNode
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.loop.KNodeEventLoop
import com.nexustools.knode.modules.http.KNodeHttp
import com.nexustools.knode.modules.http.KNodeHttpModuleProvider
import com.nexustools.knode.runtime.KNodeModuleId
import com.nexustools.knode.runtime.KNodeModuleRegistry
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.get
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.staticCFunction
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import platform.posix.usleep
import kotlin.concurrent.Volatile
import kotlin.math.abs

private const val DRAGON_BALL_ORIG_S1E13_URL =
    "http://10.0.0.38:55522/v1/stream/RjpcU2hvd3NcQW5pbWVcRHJhZ29uIEJhbGxcT3JpZ2luYWw/1/13"

private const val BLEACH_S1E14_URL =
    "http://10.0.0.38:55522/v1/stream/RjpcU2hvd3NcQW5pbWVcQmxlYWNo/1/14"

private const val BLEACH_S1E15_URL =
    "http://10.0.0.38:55522/v1/stream/RjpcU2hvd3NcQW5pbWVcQmxlYWNo/1/15"

private const val BLEACH_S1E16_URL =
    "http://10.0.0.38:55522/v1/stream/RjpcU2hvd3NcQW5pbWVcQmxlYWNo/1/16"

private const val THE_EXPANSE_S2E8_URL =
    "http://10.0.0.38:55522/v1/stream/RjpcU2hvd3NcU2NpZmlcVGhlIEV4cGFuc2U/2/8"

private const val THE_EXPANSE_S2E9_URL =
    "http://10.0.0.38:55522/v1/stream/RjpcU2hvd3NcU2NpZmlcVGhlIEV4cGFuc2U/2/9"

private const val INUYASHA_S1E15_URL =
    "http://10.0.0.38:55522/v1/stream/RjpcU2hvd3NcQW5pbWVcSW51WWFzaGE/1/15"

private const val ATTACK_ON_TITAN_S1E1_URL =
    "http://10.0.0.38:55522/v1/stream/RjpcU2hvd3NcQW5pbWVcQXR0YWNrIG9uIFRpdGFu/1/1"

private const val UGLY_AMERICANS_S2E3_URL =
    "http://10.0.0.38:55522/v1/stream/RjpcU2hvd3NcQ2FydG9vbnNcVWdseSBBbWVyaWNhbnM/2/3"

private const val MARRIED_WITH_CHILDREN_S1E1_URL =
    "http://10.0.0.38:55522/v1/stream/RjpcU2hvd3NcQ29tZWR5XE1hcnJpZWQuLi4gd2l0aCBDaGlsZHJlbg/1/1"

private const val ARRESTED_DEVELOPMENT_S1E1_URL =
    "http://10.0.0.38:55522/v1/stream/RjpcU2hvd3NcU2l0Y29tXEFycmVzdGVkIERldmVsb3BtZW50/1/1"

private const val THE_FLINTSTONES_S1E1_URL =
    "http://10.0.0.38:55522/v1/stream/RjpcU2hvd3NcQ2FydG9vbnNcVGhlIEZsaW50c3RvbmVz/1/1"

private const val COMMUNITY_S1E1_URL =
    "http://10.0.0.38:55522/v1/stream/RjpcU2hvd3NcU2l0Y29tXENvbW11bml0eQ/1/1"

private const val LOST_S1E1_URL =
    "http://10.0.0.38:55522/v1/stream/RjpcU2hvd3NcRHJhbWFcTG9zdA/1/1"

private class ReproAudioStats {
    @Volatile
    var audioCalls: Int = 0

    @Volatile
    var nonZeroAudioCalls: Int = 0
}

private val reproAudioPlayCallback = staticCFunction {
    opaque: COpaquePointer?,
    samples: COpaquePointer?,
    count: UInt,
    _: Long ->
    if (opaque != null && samples != null && count > 0u) {
        val stats = opaque.asStableRef<ReproAudioStats>().get()
        stats.audioCalls += 1
        val pcmBytes = samples.reinterpret<ByteVar>()
        val framesToCheck = minOf(count.toInt(), 64)
        val byteLimit = framesToCheck * 4
        var nonZero = false
        var i = 0
        while (i + 1 < byteLimit) {
            val lo = pcmBytes[i].toInt() and 0xFF
            val hi = pcmBytes[i + 1].toInt()
            val sample = (hi shl 8) or lo
            if (abs(sample) > 0) {
                nonZero = true
                break
            }
            i += 2
        }
        if (nonZero) {
            stats.nonZeroAudioCalls += 1
        }
    }
    Unit
}

private data class ReproPlaybackResult(
    val finalState: Int,
    val finalTimeMs: Long,
    val audioCalls: Int,
    val nonZeroAudioCalls: Int,
    val audioTrack: Int
)

private fun runVlcHttpAudioProbe(
    url: String,
    startTimeSeconds: Double,
    maxWaitMs: Long = 6_000L,
    earlyStopNonZeroCalls: Int = 10,
    liveSeekTimeMs: Long? = null,
    switchAudioTrack: Int? = null
): ReproPlaybackResult {
    val args = listOf(
        "--no-video-title-show",
        "--no-sub-autodetect-file",
        "--no-osd",
        "--avcodec-hw=any",
        "--network-caching=1000",
        "--file-caching=300",
        "--no-spdif",
        "--vout=dummy",
        "--quiet"
    )
    val inst = LibVlcBindings.libvlc_new(args)
        ?: throw AssertionError("libvlc_new returned null")
    val player = LibVlcBindings.libvlc_media_player_new(inst)
        ?: run {
            LibVlcBindings.libvlc_release(inst)
            throw AssertionError("libvlc_media_player_new returned null")
        }
    val stats = ReproAudioStats()
    val statsRef = StableRef.create(stats)
    val httpSource = VlcHttpMediaSource.create(url)
        ?: run {
            statsRef.dispose()
            LibVlcBindings.libvlc_media_player_release(player)
            LibVlcBindings.libvlc_release(inst)
            throw AssertionError("VlcHttpMediaSource.create returned null for $url")
        }
    var media: COpaquePointer? = null
    try {
        LibVlcBindings.libvlc_audio_set_format(player, "S16N", 48000, 2)
        LibVlcBindings.libvlc_audio_set_callbacks(
            player = player,
            playCb = reproAudioPlayCallback.reinterpret(),
            opaque = statsRef.asCPointer()
        )
        media = httpSource.createVlcMedia(inst)
            ?: throw AssertionError("httpSource.createVlcMedia returned null for $url")
        if (startTimeSeconds > 0.0) {
            LibVlcBindings.libvlc_media_add_option(media, ":start-time=$startTimeSeconds")
        }
        LibVlcBindings.libvlc_media_add_option(media, ":no-spu")
        LibVlcBindings.libvlc_media_player_set_media(player, media)
        val rc = LibVlcBindings.libvlc_media_player_play(player)
        if (rc < 0) {
            throw AssertionError("libvlc_media_player_play failed ($rc) for $url")
        }

        val targetTimeMs = (startTimeSeconds * 1000.0).toLong()
        var elapsedMs = 0L
        var didLiveSeek = false
        var didTrackSwitch = false
        while (elapsedMs < maxWaitMs) {
            usleep(100_000u)
            elapsedMs += 100L
            val st = LibVlcBindings.libvlc_media_player_get_state(player)
            val tm = LibVlcBindings.libvlc_media_player_get_time(player)
            if (st == 6 || st == 7) { // Ended or Error
                break
            }
            if (!didLiveSeek && liveSeekTimeMs != null && stats.nonZeroAudioCalls >= 5 && tm >= targetTimeMs + 300L) {
                LibVlcBindings.libvlc_media_player_set_time(player, liveSeekTimeMs)
                stats.audioCalls = 0
                stats.nonZeroAudioCalls = 0
                didLiveSeek = true
                elapsedMs = 0L
                continue
            }
            if (!didTrackSwitch && switchAudioTrack != null && (! (liveSeekTimeMs != null) || didLiveSeek) && stats.nonZeroAudioCalls >= 5) {
                LibVlcBindings.libvlc_audio_set_track(player, switchAudioTrack)
                stats.audioCalls = 0
                stats.nonZeroAudioCalls = 0
                didTrackSwitch = true
                elapsedMs = 0L
                continue
            }
            val effectiveTarget = if (didLiveSeek && liveSeekTimeMs != null) liveSeekTimeMs else targetTimeMs
            if (stats.nonZeroAudioCalls >= earlyStopNonZeroCalls && tm >= effectiveTarget + 500L) {
                if ((liveSeekTimeMs == null || didLiveSeek) && (switchAudioTrack == null || didTrackSwitch)) {
                    break
                }
            }
        }
        return ReproPlaybackResult(
            finalState = LibVlcBindings.libvlc_media_player_get_state(player),
            finalTimeMs = LibVlcBindings.libvlc_media_player_get_time(player),
            audioCalls = stats.audioCalls,
            nonZeroAudioCalls = stats.nonZeroAudioCalls,
            audioTrack = LibVlcBindings.libvlc_audio_get_track(player)
        )
    } finally {
        httpSource.markClosing()
        LibVlcBindings.libvlc_media_player_stop(player)
        LibVlcBindings.libvlc_media_player_set_media(player, null)
        LibVlcBindings.libvlc_media_release(media)
        httpSource.dispose()
        LibVlcBindings.libvlc_media_player_release(player)
        LibVlcBindings.libvlc_release(inst)
        statsRef.dispose()
    }
}

private fun mkvId(id: Long): ByteArray {
    var count = 1
    while (count < 4 && (id ushr (8 * count)) != 0L) count++
    return ByteArray(count) { idx -> ((id ushr (8 * (count - 1 - idx))) and 0xFFL).toByte() }
}

private fun mkvVint(size: Int): ByteArray {
    for (width in 1..4) {
        val max = (1 shl (7 * width)) - 2
        if (size <= max) {
            val encoded = size.toLong() or (1L shl (7 * width))
            return ByteArray(width) { idx -> ((encoded ushr (8 * (width - 1 - idx))) and 0xFFL).toByte() }
        }
    }
    error("EBML size too large: $size")
}

private fun mkvElem(id: Long, payload: ByteArray): ByteArray = mkvId(id) + mkvVint(payload.size) + payload

private fun mkvUInt(id: Long, value: Long): ByteArray {
    val body = if (value == 0L) {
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
    return mkvElem(id, body)
}

private fun mkvUInt32Be(id: Long, value: Long): ByteArray = mkvElem(
    id,
    byteArrayOf(
        ((value ushr 24) and 0xFFL).toByte(),
        ((value ushr 16) and 0xFFL).toByte(),
        ((value ushr 8) and 0xFFL).toByte(),
        (value and 0xFFL).toByte()
    )
)

private fun mkvFloat32(id: Long, value: Float): ByteArray {
    val bits = value.toRawBits()
    return mkvElem(
        id,
        byteArrayOf(
            ((bits ushr 24) and 0xFF).toByte(),
            ((bits ushr 16) and 0xFF).toByte(),
            ((bits ushr 8) and 0xFF).toByte(),
            (bits and 0xFF).toByte()
        )
    )
}

/**
 * Builds a deterministic offline Pattern-1 non-interleaved MKV mirroring Dragon Ball Original S1E13:
 * - Cluster 0 contains 1 video frame + 1 audio frame (so `start = 0.0` produces audio).
 * - First half (~15 MiB): video-only clusters spanning 0..60s with 480 KiB Void padding per cluster.
 * - Second half: audio-only clusters spanning 0..60s with non-zero 8 kHz 16-bit PCM square wave.
 * - `Cues` indexes Track 1 (video) ONLY, zero CuePoints for Track 2 (audio).
 */
private fun buildSyntheticNonInterleavedTailAudioMkv(
    clusterCount: Int = 30,
    voidPadBytesPerVideoCluster: Int = 480_000
): ByteArray {
    val header = mkvElem(
        0x1A45DFA3L,
        mkvElem(0x4282L, "matroska".encodeToByteArray()) +
            mkvUInt(0x4287L, 4L) +
            mkvUInt(0x4285L, 2L)
    )
    val durationMs = (clusterCount * 2000).toFloat()
    val info = mkvElem(0x1549A966L, mkvUInt(0x2AD7B1L, 1_000_000L) + mkvFloat32(0x4489L, durationMs))

    val bmpHdr = ByteArray(40)
    fun putInt32Le(buf: ByteArray, off: Int, v: Int) {
        buf[off] = (v and 0xFF).toByte()
        buf[off + 1] = ((v ushr 8) and 0xFF).toByte()
        buf[off + 2] = ((v ushr 16) and 0xFF).toByte()
        buf[off + 3] = ((v ushr 24) and 0xFF).toByte()
    }
    putInt32Le(bmpHdr, 0, 40)
    putInt32Le(bmpHdr, 4, 16)
    putInt32Le(bmpHdr, 8, 16)
    bmpHdr[12] = 1
    bmpHdr[14] = 24
    putInt32Le(bmpHdr, 20, 16 * 16 * 3)
    val vidFrame = ByteArray(16 * 16 * 3) { 0x60.toByte() }
    val audFrame = ByteArray(16_000) { idx ->
        val sampleIdx = idx / 2
        val sample = if ((sampleIdx / 16) % 2 == 0) 6000 else -6000
        if (idx % 2 == 0) (sample and 0xFF).toByte() else ((sample ushr 8) and 0xFF).toByte()
    }
    val voidPad = mkvElem(0xECL, ByteArray(voidPadBytesPerVideoCluster))

    val t1 = mkvElem(
        0xAEL,
        mkvUInt(0xD7L, 1L) +
            mkvUInt(0x73C5L, 1L) +
            mkvUInt(0x83L, 1L) +
            mkvElem(0x86L, "V_MS/VFW/FOURCC".encodeToByteArray()) +
            mkvElem(0x63A2L, bmpHdr) +
            mkvElem(0xE0L, mkvUInt(0xB0L, 16L) + mkvUInt(0xBAL, 16L))
    )
    val t2 = mkvElem(
        0xAEL,
        mkvUInt(0xD7L, 2L) +
            mkvUInt(0x73C5L, 2L) +
            mkvUInt(0x83L, 2L) +
            mkvElem(0x86L, "A_PCM/INT/LIT".encodeToByteArray()) +
            mkvElem(
                0xE1L,
                mkvFloat32(0xB5L, 8000f) +
                    mkvUInt(0x9FL, 1L) +
                    mkvUInt(0x6264L, 16L)
            )
    )
    val tracks = mkvElem(0x1654AE6BL, t1 + t2)

    fun makeSeekHead(infoPos: Long, tracksPos: Long, cuesPos: Long): ByteArray {
        fun se(idBytes: ByteArray, pos: Long) =
            mkvElem(0x4DBBL, mkvElem(0x53ABL, idBytes) + mkvUInt32Be(0x53ACL, pos))
        return mkvElem(
            0x114D9B74L,
            se(mkvId(0x1549A966L), infoPos) +
                se(mkvId(0x1654AE6BL), tracksPos) +
                se(mkvId(0x1C53BB6BL), cuesPos)
        )
    }

    val videoClusters = ArrayList<ByteArray>(clusterCount)
    val audioClusters = ArrayList<ByteArray>(clusterCount)
    for (ci in 0 until clusterCount) {
        val tc = (ci * 2000).toLong()
        val sbVid = mkvElem(0xA3L, byteArrayOf(0x81.toByte(), 0x00, 0x00, 0x80.toByte()) + vidFrame)
        val sbVid2 = mkvElem(0xA3L, byteArrayOf(0x81.toByte(), 0x03, 0xE8.toByte(), 0x80.toByte()) + vidFrame)
        val sbAud = mkvElem(0xA3L, byteArrayOf(0x82.toByte(), 0x00, 0x00, 0x80.toByte()) + audFrame)
        val sbAud2 = mkvElem(0xA3L, byteArrayOf(0x82.toByte(), 0x03, 0xE8.toByte(), 0x80.toByte()) + audFrame)
        if (ci == 0) {
            videoClusters.add(mkvElem(0x1F43B675L, mkvUInt(0xE7L, tc) + sbVid + sbAud + sbVid2 + voidPad))
        } else {
            videoClusters.add(mkvElem(0x1F43B675L, mkvUInt(0xE7L, tc) + sbVid + sbVid2 + voidPad))
        }
        audioClusters.add(mkvElem(0x1F43B675L, mkvUInt(0xE7L, tc) + sbAud + sbAud2))
    }

    val dummySh = makeSeekHead(0L, 0L, 0L)
    val infoOffset = dummySh.size.toLong()
    val tracksOffset = infoOffset + info.size.toLong()
    var cursor = tracksOffset + tracks.size.toLong()
    val cuesBody = mutableListOf<Byte>()
    for (ci in 0 until clusterCount) {
        val tc = (ci * 2000).toLong()
        val cp = mkvElem(
            0xBBL,
            mkvUInt(0xB3L, tc) +
                mkvElem(0xB7L, mkvUInt(0xF7L, 1L) + mkvUInt32Be(0xF1L, cursor))
        )
        for (b in cp) cuesBody.add(b)
        cursor += videoClusters[ci].size.toLong()
    }
    for (ac in audioClusters) {
        cursor += ac.size.toLong()
    }
    val cuesOffset = cursor
    val cues = mkvElem(0x1C53BB6BL, cuesBody.toByteArray())
    val realSh = makeSeekHead(infoOffset, tracksOffset, cuesOffset)

    val segBody = realSh + info + tracks +
        videoClusters.reduce { a, b -> a + b } +
        audioClusters.reduce { a, b -> a + b } +
        cues
    val segment = mkvElem(0x18538067L, segBody)
    return header + segment
}

/**
 * Builds a deterministic offline Pattern 3 hybrid MKV mirroring Bleach S1E14:
 * - Clusters 0..5 (0..12s): interleaved video + audio
 * - Clusters 6..19 (12..40s): video-only with Void padding
 * - Mid-file audio-only burst (right after cluster 19): multi-second audio-only clusters covering 12..40s
 * - Clusters 20..25 (40..52s): interleaved video + audio again
 */
private fun buildSyntheticHybridInterleavedAndMidBurstMkv(
    voidPadBytesPerVideoCluster: Int = 480_000
): ByteArray {
    val totalClusters = 26
    val header = mkvElem(
        0x1A45DFA3L,
        mkvElem(0x4282L, "matroska".encodeToByteArray()) +
            mkvUInt(0x4287L, 4L) +
            mkvUInt(0x4285L, 2L)
    )
    val durationMs = (totalClusters * 2000).toFloat()
    val info = mkvElem(0x1549A966L, mkvUInt(0x2AD7B1L, 1_000_000L) + mkvFloat32(0x4489L, durationMs))

    val bmpHdr = ByteArray(40)
    fun putInt32Le(buf: ByteArray, off: Int, v: Int) {
        buf[off] = (v and 0xFF).toByte()
        buf[off + 1] = ((v ushr 8) and 0xFF).toByte()
        buf[off + 2] = ((v ushr 16) and 0xFF).toByte()
        buf[off + 3] = ((v ushr 24) and 0xFF).toByte()
    }
    putInt32Le(bmpHdr, 0, 40)
    putInt32Le(bmpHdr, 4, 16)
    putInt32Le(bmpHdr, 8, 16)
    bmpHdr[12] = 1
    bmpHdr[14] = 24
    putInt32Le(bmpHdr, 20, 16 * 16 * 3)
    val vidFrame = ByteArray(16 * 16 * 3) { 0x60.toByte() }
    val audFrame = ByteArray(16_000) { idx ->
        val sampleIdx = idx / 2
        val sample = if ((sampleIdx / 16) % 2 == 0) 6000 else -6000
        if (idx % 2 == 0) (sample and 0xFF).toByte() else ((sample ushr 8) and 0xFF).toByte()
    }
    val voidPad = mkvElem(0xECL, ByteArray(voidPadBytesPerVideoCluster))

    val t1 = mkvElem(
        0xAEL,
        mkvUInt(0xD7L, 1L) +
            mkvUInt(0x73C5L, 1L) +
            mkvUInt(0x83L, 1L) +
            mkvElem(0x86L, "V_MS/VFW/FOURCC".encodeToByteArray()) +
            mkvElem(0x63A2L, bmpHdr) +
            mkvElem(0xE0L, mkvUInt(0xB0L, 16L) + mkvUInt(0xBAL, 16L))
    )
    val t2 = mkvElem(
        0xAEL,
        mkvUInt(0xD7L, 2L) +
            mkvUInt(0x73C5L, 2L) +
            mkvUInt(0x83L, 2L) +
            mkvElem(0x86L, "A_PCM/INT/LIT".encodeToByteArray()) +
            mkvElem(
                0xE1L,
                mkvFloat32(0xB5L, 8000f) +
                    mkvUInt(0x9FL, 1L) +
                    mkvUInt(0x6264L, 16L)
            )
    )
    val tracks = mkvElem(0x1654AE6BL, t1 + t2)

    fun makeSeekHead(infoPos: Long, tracksPos: Long, cuesPos: Long): ByteArray {
        fun se(idBytes: ByteArray, pos: Long) =
            mkvElem(0x4DBBL, mkvElem(0x53ABL, idBytes) + mkvUInt32Be(0x53ACL, pos))
        return mkvElem(
            0x114D9B74L,
            se(mkvId(0x1549A966L), infoPos) +
                se(mkvId(0x1654AE6BL), tracksPos) +
                se(mkvId(0x1C53BB6BL), cuesPos)
        )
    }

    val sbVid = mkvElem(0xA3L, byteArrayOf(0x81.toByte(), 0x00, 0x00, 0x80.toByte()) + vidFrame)
    val sbVid2 = mkvElem(0xA3L, byteArrayOf(0x81.toByte(), 0x03, 0xE8.toByte(), 0x80.toByte()) + vidFrame)
    val sbAud = mkvElem(0xA3L, byteArrayOf(0x82.toByte(), 0x00, 0x00, 0x80.toByte()) + audFrame)
    val sbAud2 = mkvElem(0xA3L, byteArrayOf(0x82.toByte(), 0x03, 0xE8.toByte(), 0x80.toByte()) + audFrame)

    val allChunks = ArrayList<ByteArray>()
    val videoCueEntries = ArrayList<Pair<Long, Long>>()
    val dummySh = makeSeekHead(0L, 0L, 0L)
    val infoOffset = dummySh.size.toLong()
    val tracksOffset = infoOffset + info.size.toLong()
    var cursor = tracksOffset + tracks.size.toLong()

    // Clusters 0..5: opening interleaved (0..12s)
    for (ci in 0..5) {
        val tc = (ci * 2000).toLong()
        val c = mkvElem(0x1F43B675L, mkvUInt(0xE7L, tc) + sbVid + sbAud + sbVid2 + sbAud2)
        videoCueEntries.add(tc to cursor)
        allChunks.add(c)
        cursor += c.size.toLong()
    }
    // Clusters 6..19: middle video-only (12..40s)
    for (ci in 6..19) {
        val tc = (ci * 2000).toLong()
        val c = mkvElem(0x1F43B675L, mkvUInt(0xE7L, tc) + sbVid + sbVid2 + voidPad)
        videoCueEntries.add(tc to cursor)
        allChunks.add(c)
        cursor += c.size.toLong()
    }
    // Mid-file audio-only burst covering 12..40s
    for (ci in 6..19) {
        val tc = (ci * 2000).toLong()
        val c = mkvElem(0x1F43B675L, mkvUInt(0xE7L, tc) + sbAud + sbAud2)
        allChunks.add(c)
        cursor += c.size.toLong()
    }
    // Clusters 20..25: closing interleaved (40..52s)
    for (ci in 20..25) {
        val tc = (ci * 2000).toLong()
        val c = mkvElem(0x1F43B675L, mkvUInt(0xE7L, tc) + sbVid + sbAud + sbVid2 + sbAud2)
        videoCueEntries.add(tc to cursor)
        allChunks.add(c)
        cursor += c.size.toLong()
    }

    val cuesBody = mutableListOf<Byte>()
    for ((tc, pos) in videoCueEntries) {
        val cp = mkvElem(
            0xBBL,
            mkvUInt(0xB3L, tc) +
                mkvElem(0xB7L, mkvUInt(0xF7L, 1L) + mkvUInt32Be(0xF1L, pos))
        )
        for (b in cp) cuesBody.add(b)
    }
    val cuesOffset = cursor
    val cues = mkvElem(0x1C53BB6BL, cuesBody.toByteArray())
    val realSh = makeSeekHead(infoOffset, tracksOffset, cuesOffset)

    val segBody = realSh + info + tracks + allChunks.reduce { a, b -> a + b } + cues
    val segment = mkvElem(0x18538067L, segBody)
    return header + segment
}

private fun withLocalRangeServer(
    payload: ByteArray,
    contentType: String = "video/x-matroska",
    block: (url: String) -> Unit
) {
    val wasHttpLoaded = KNode.isModuleLoaded(KNodeModuleId.HTTP)
    if (!wasHttpLoaded) {
        KNodeModuleRegistry.registerProvider(KNodeHttpModuleProvider)
    }
    val dispatcher = newSingleThreadContext("NonInterleavedMkvReproHttp")
    val scope = CoroutineScope(dispatcher + SupervisorJob())
    val readyPort = CompletableDeferred<Int>()
    var loopRef: KNodeEventLoop? = null
    var serverRef: com.nexustools.knode.api.KNodeHttpServer? = null

    scope.launch {
        val loop = KNodeEventLoop.current()
        loopRef = loop
        val server = KNodeHttp.createServer { req, res ->
            var closed = false
            req.onError { closed = true }
            res.onError { closed = true }
            res.onClose { closed = true }
            req.onData {}
            req.onEnd {
                if (closed || res.isDisposed) return@onEnd
                val rangeHeader = req.headers["range"]
                res.setHeader("Content-Type", contentType)
                res.setHeader("Accept-Ranges", "bytes")
                if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                    val spec = rangeHeader.removePrefix("bytes=").substringBefore(',').trim()
                    val start = spec.substringBefore('-').toIntOrNull()?.coerceIn(0, payload.size - 1) ?: 0
                    val end = spec.substringAfter('-', "").toIntOrNull()?.coerceIn(start, payload.size - 1) ?: (payload.size - 1)
                    val slice = payload.copyOfRange(start, end + 1)
                    res.statusCode = 206
                    res.setHeader("Content-Range", "bytes $start-$end/${payload.size}")
                    res.setHeader("Content-Length", slice.size.toString())
                    res.end(KNodeBuffer.from(slice)).catchError { }
                } else {
                    res.statusCode = 200
                    res.setHeader("Content-Length", payload.size.toString())
                    res.end(KNodeBuffer.from(payload)).catchError { }
                }
            }
        }
        serverRef = server
        server.listen(0, "127.0.0.1") {
            readyPort.complete(server.address()?.port ?: -1)
        }
        loop.run()
    }

    try {
        val port = runBlocking { withTimeoutOrNull(5_000L) { readyPort.await() } ?: -1 }
        if (port <= 0) throw AssertionError("Failed to bind local Range server")
        block("http://127.0.0.1:$port/non_interleaved.mkv")
    } finally {
        val loop = loopRef
        val server = serverRef
        if (loop != null) {
            loop.setImmediate {
                server?.close()?.catchError { }
                loop.stop()
            }
        }
        usleep(40_000u)
        scope.cancel()
        dispatcher.close()
        if (!wasHttpLoaded) {
            KNodeModuleRegistry.clear()
        }
    }
}

@JestSuite("DesktopLibVlcNonInterleavedMkvMidStartReproTest")
fun desktopLibVlcNonInterleavedMkvMidStartReproTest(): JestSuiteNode = jestSuite("DesktopLibVlcNonInterleavedMkvMidStartReproTest") {
    it("testDragonBallOriginalS1E13MidStartProducesAudio", timeoutMs = 30_000L) {
        DesktopVlcMediaExtensionProvider.install("macOS")
        if (!LibVlcBindings.isAvailable) {
            println("[SKIP] libvlc unavailable")
            return@it
        }
        val wasHttpLoaded = KNode.isModuleLoaded(KNodeModuleId.HTTP)
        if (!wasHttpLoaded) {
            KNodeModuleRegistry.registerProvider(KNodeHttpModuleProvider)
        }
        try {
            val startZero = runVlcHttpAudioProbe(
                url = DRAGON_BALL_ORIG_S1E13_URL,
                startTimeSeconds = 0.0,
                maxWaitMs = 6_000L
            )
            if (startZero.audioCalls == 0 && startZero.finalTimeMs <= 0L && startZero.finalState == 7) {
                println("[SKIP] Live server $DRAGON_BALL_ORIG_S1E13_URL unreachable (state=${startZero.finalState})")
                return@it
            }
            println("[REPRO] Dragon Ball Original S1E13 start=0.0 -> $startZero")
            expect(startZero.audioCalls > 0).toBe(true)
            expect(startZero.nonZeroAudioCalls > 0).toBe(true)

            val midStart = runVlcHttpAudioProbe(
                url = DRAGON_BALL_ORIG_S1E13_URL,
                startTimeSeconds = 600.0,
                maxWaitMs = 8_000L,
                liveSeekTimeMs = 300_000L,
                switchAudioTrack = 2
            )
            println("[REPRO] Dragon Ball Original S1E13 :start-time=600.0 + set_time(300000) + track(2) -> $midStart")
            expect(midStart.finalTimeMs >= 300_000L).toBe(true)
            expect(midStart.audioCalls > 0).toBe(true)
            expect(midStart.nonZeroAudioCalls > 0).toBe(true)
        } finally {
            if (!wasHttpLoaded) {
                KNodeModuleRegistry.clear()
            }
        }
    }

    it("testOfflineSyntheticNonInterleavedMkvMidStartProducesAudio", timeoutMs = 25_000L) {
        DesktopVlcMediaExtensionProvider.install("macOS")
        if (!LibVlcBindings.isAvailable) {
            println("[SKIP] libvlc unavailable")
            return@it
        }
        val payload = buildSyntheticNonInterleavedTailAudioMkv(
            clusterCount = 30,
            voidPadBytesPerVideoCluster = 960_000
        )
        withLocalRangeServer(payload) { url ->
            val startZero = runVlcHttpAudioProbe(
                url = url,
                startTimeSeconds = 0.0,
                maxWaitMs = 5_000L
            )
            println("[REPRO] Offline non-interleaved MKV start=0.0 -> $startZero")
            expect(startZero.audioCalls > 0).toBe(true)
            expect(startZero.nonZeroAudioCalls > 0).toBe(true)

            val midStart = runVlcHttpAudioProbe(
                url = url,
                startTimeSeconds = 20.0,
                maxWaitMs = 5_000L
            )
            println("[REPRO] Offline non-interleaved MKV :start-time=20.0 -> $midStart")
            expect(midStart.finalTimeMs >= 20_000L).toBe(true)
            expect(midStart.audioCalls > 0).toBe(true)
            expect(midStart.nonZeroAudioCalls > 0).toBe(true)
        }
    }

    it("testOfflineSyntheticHybridBleachPatternMkvProducesAudioAcrossAllRegions", timeoutMs = 30_000L) {
        DesktopVlcMediaExtensionProvider.install("macOS")
        if (!LibVlcBindings.isAvailable) {
            println("[SKIP] libvlc unavailable")
            return@it
        }
        val payload = buildSyntheticHybridInterleavedAndMidBurstMkv(
            voidPadBytesPerVideoCluster = 480_000
        )
        withLocalRangeServer(payload, contentType = "video/webm") { url ->
            val startZero = runVlcHttpAudioProbe(
                url = url,
                startTimeSeconds = 0.0,
                maxWaitMs = 5_000L
            )
            println("[REPRO] Offline hybrid Pattern-3 MKV start=0.0 -> $startZero")
            expect(startZero.audioCalls > 0).toBe(true)
            expect(startZero.nonZeroAudioCalls > 0).toBe(true)

            val midStart = runVlcHttpAudioProbe(
                url = url,
                startTimeSeconds = 22.0,
                maxWaitMs = 5_000L
            )
            println("[REPRO] Offline hybrid Pattern-3 MKV :start-time=22.0 -> $midStart")
            expect(midStart.finalTimeMs >= 20_000L).toBe(true)
            expect(midStart.audioCalls > 0).toBe(true)
            expect(midStart.nonZeroAudioCalls > 0).toBe(true)

            val forwardSeek = runVlcHttpAudioProbe(
                url = url,
                startTimeSeconds = 12.0,
                maxWaitMs = 6_000L,
                liveSeekTimeMs = 28_000L
            )
            println("[REPRO] Offline hybrid Pattern-3 MKV :start-time=12.0 + seek(28s) -> $forwardSeek")
            expect(forwardSeek.finalTimeMs >= 26_000L).toBe(true)
            expect(forwardSeek.audioCalls > 0).toBe(true)
            expect(forwardSeek.nonZeroAudioCalls > 0).toBe(true)

            val closingSeek = runVlcHttpAudioProbe(
                url = url,
                startTimeSeconds = 42.0,
                maxWaitMs = 6_000L,
                liveSeekTimeMs = 18_000L
            )
            println("[REPRO] Offline hybrid Pattern-3 MKV :start-time=42.0 + seek(18s) -> $closingSeek")
            expect(closingSeek.audioCalls > 0).toBe(true)
            expect(closingSeek.nonZeroAudioCalls > 0).toBe(true)
        }
    }

    it("testBleachS1E14LiveProducesAudioAtStartMidAndClosing", timeoutMs = 35_000L) {
        DesktopVlcMediaExtensionProvider.install("macOS")
        if (!LibVlcBindings.isAvailable) {
            println("[SKIP] libvlc unavailable")
            return@it
        }
        val wasHttpLoaded = KNode.isModuleLoaded(KNodeModuleId.HTTP)
        if (!wasHttpLoaded) {
            KNodeModuleRegistry.registerProvider(KNodeHttpModuleProvider)
        }
        try {
            val startZero = runVlcHttpAudioProbe(
                url = BLEACH_S1E14_URL,
                startTimeSeconds = 0.0,
                maxWaitMs = 6_000L
            )
            if (startZero.audioCalls == 0 && startZero.finalTimeMs <= 0L && startZero.finalState == 7) {
                println("[SKIP] Live server $BLEACH_S1E14_URL unreachable (state=${startZero.finalState})")
                return@it
            }
            println("[REPRO] Bleach S1E14 start=0.0 -> $startZero")
            expect(startZero.audioCalls > 0).toBe(true)
            expect(startZero.nonZeroAudioCalls > 0).toBe(true)

            val midSeek = runVlcHttpAudioProbe(
                url = BLEACH_S1E14_URL,
                startTimeSeconds = 120.0,
                maxWaitMs = 8_000L,
                liveSeekTimeMs = 600_000L
            )
            println("[REPRO] Bleach S1E14 :start-time=120.0 + set_time(600000) -> $midSeek")
            expect(midSeek.finalTimeMs >= 600_000L).toBe(true)
            expect(midSeek.audioCalls > 0).toBe(true)
            expect(midSeek.nonZeroAudioCalls > 0).toBe(true)

            val closing = runVlcHttpAudioProbe(
                url = BLEACH_S1E14_URL,
                startTimeSeconds = 1330.0,
                maxWaitMs = 8_000L
            )
            println("[REPRO] Bleach S1E14 :start-time=1330.0 -> $closing")
            expect(closing.finalTimeMs >= 1_325_000L).toBe(true)
            expect(closing.audioCalls > 0).toBe(true)
            expect(closing.nonZeroAudioCalls > 0).toBe(true)
        } finally {
            if (!wasHttpLoaded) {
                KNodeModuleRegistry.clear()
            }
        }
    }

    it("testTheExpanseS2E8AndS2E9LiveFastPassthroughAndPlayback", timeoutMs = 45_000L) {
        DesktopVlcMediaExtensionProvider.install("macOS")
        if (!LibVlcBindings.isAvailable) {
            println("[SKIP] libvlc unavailable")
            return@it
        }
        val wasHttpLoaded = KNode.isModuleLoaded(KNodeModuleId.HTTP)
        if (!wasHttpLoaded) {
            KNodeModuleRegistry.registerProvider(KNodeHttpModuleProvider)
        }
        try {
            val s2e8Start = runVlcHttpAudioProbe(
                url = THE_EXPANSE_S2E8_URL,
                startTimeSeconds = 0.0,
                maxWaitMs = 8_000L
            )
            if (s2e8Start.audioCalls == 0 && s2e8Start.finalTimeMs <= 0L && s2e8Start.finalState == 7) {
                println("[SKIP] Live server $THE_EXPANSE_S2E8_URL unreachable (state=${s2e8Start.finalState})")
                return@it
            }
            println("[REPRO] The Expanse S2E8 start=0.0 -> $s2e8Start")
            expect(s2e8Start.finalState).toBe(3)
            expect(s2e8Start.audioCalls > 0).toBe(true)
            expect(s2e8Start.nonZeroAudioCalls > 0).toBe(true)

            val s2e8Mid = runVlcHttpAudioProbe(
                url = THE_EXPANSE_S2E8_URL,
                startTimeSeconds = 600.0,
                maxWaitMs = 8_000L
            )
            println("[REPRO] The Expanse S2E8 start=600.0 -> $s2e8Mid")
            expect(s2e8Mid.finalState).toBe(3)
            expect(s2e8Mid.audioCalls > 0).toBe(true)
            expect(s2e8Mid.nonZeroAudioCalls > 0).toBe(true)

            val s2e9Start = runVlcHttpAudioProbe(
                url = THE_EXPANSE_S2E9_URL,
                startTimeSeconds = 0.0,
                maxWaitMs = 8_000L
            )
            println("[REPRO] The Expanse S2E9 start=0.0 -> $s2e9Start")
            expect(s2e9Start.finalState).toBe(3)
            expect(s2e9Start.audioCalls > 0).toBe(true)
            expect(s2e9Start.nonZeroAudioCalls > 0).toBe(true)
        } finally {
            if (!wasHttpLoaded) {
                KNodeModuleRegistry.clear()
            }
        }
    }

    it("testInuYashaS1E15LivePlaysCleanlyAtStartMidAndMixedClosing", timeoutMs = 60_000L) {
        DesktopVlcMediaExtensionProvider.install("macOS")
        if (!LibVlcBindings.isAvailable) {
            println("[SKIP] libvlc unavailable")
            return@it
        }
        val wasHttpLoaded = KNode.isModuleLoaded(KNodeModuleId.HTTP)
        if (!wasHttpLoaded) {
            KNodeModuleRegistry.registerProvider(KNodeHttpModuleProvider)
        }
        try {
            val startZero = runVlcHttpAudioProbe(
                url = INUYASHA_S1E15_URL,
                startTimeSeconds = 0.0,
                maxWaitMs = 15_000L
            )
            if (startZero.audioCalls == 0 && startZero.finalTimeMs <= 0L && startZero.finalState == 7) {
                println("[SKIP] Live server $INUYASHA_S1E15_URL unreachable (state=${startZero.finalState})")
                return@it
            }
            println("[REPRO] InuYasha S1E15 start=0.0 -> $startZero")
            expect(startZero.finalState).toBe(3)
            expect(startZero.audioCalls > 0).toBe(true)
            expect(startZero.nonZeroAudioCalls > 0).toBe(true)

            val mid = runVlcHttpAudioProbe(
                url = INUYASHA_S1E15_URL,
                startTimeSeconds = 120.0,
                maxWaitMs = 15_000L
            )
            println("[REPRO] InuYasha S1E15 start=120.0 -> $mid")
            expect(mid.finalState).toBe(3)
            expect(mid.audioCalls > 0).toBe(true)
            expect(mid.nonZeroAudioCalls > 0).toBe(true)

            val closing = runVlcHttpAudioProbe(
                url = INUYASHA_S1E15_URL,
                startTimeSeconds = 1445.0,
                maxWaitMs = 15_000L
            )
            println("[REPRO] InuYasha S1E15 start=1445.0 -> $closing")
            expect(closing.finalState).toBe(3)
            expect(closing.audioCalls > 0).toBe(true)
            expect(closing.nonZeroAudioCalls > 0).toBe(true)
        } finally {
            if (!wasHttpLoaded) {
                KNodeModuleRegistry.clear()
            }
        }
    }

    it("testAllPreviouslyRegressedMediaPlayCleanly", timeoutMs = 120_000L) {
        DesktopVlcMediaExtensionProvider.install("macOS")
        if (!LibVlcBindings.isAvailable) {
            println("[SKIP] libvlc unavailable")
            return@it
        }
        val wasHttpLoaded = KNode.isModuleLoaded(KNodeModuleId.HTTP)
        if (!wasHttpLoaded) {
            KNodeModuleRegistry.registerProvider(KNodeHttpModuleProvider)
        }
        try {
            val cases = listOf(
                Triple("Bleach S1E15", BLEACH_S1E15_URL, 200.0),
                Triple("Bleach S1E16", BLEACH_S1E16_URL, 200.0),
                Triple("Attack on Titan S1E1 @0s", ATTACK_ON_TITAN_S1E1_URL, 0.0),
                Triple("Attack on Titan S1E1 @300s", ATTACK_ON_TITAN_S1E1_URL, 300.0),
                Triple("Ugly Americans S2E3", UGLY_AMERICANS_S2E3_URL, 0.0),
                Triple("Married with Children S1E1 @0s", MARRIED_WITH_CHILDREN_S1E1_URL, 0.0),
                Triple("Married with Children S1E1 @120s", MARRIED_WITH_CHILDREN_S1E1_URL, 120.0),
                Triple("Arrested Development S1E1", ARRESTED_DEVELOPMENT_S1E1_URL, 0.0),
                Triple("The Flintstones S1E1", THE_FLINTSTONES_S1E1_URL, 0.0),
                Triple("Community S1E1", COMMUNITY_S1E1_URL, 0.0),
                Triple("Lost S1E1", LOST_S1E1_URL, 0.0)
            )
            var checked = 0
            for ((label, url, startSec) in cases) {
                val res = runVlcHttpAudioProbe(
                    url = url,
                    startTimeSeconds = startSec,
                    maxWaitMs = 10_000L
                )
                if (checked == 0 && res.audioCalls == 0 && res.finalTimeMs <= 0L && res.finalState == 7) {
                    println("[SKIP] Live server unreachable ($label)")
                    return@it
                }
                checked++
                println("[REPRO] $label -> $res")
                expect(res.finalState).toBe(3)
                expect(res.audioCalls > 0).toBe(true)
                expect(res.nonZeroAudioCalls > 0).toBe(true)
            }
        } finally {
            if (!wasHttpLoaded) {
                KNodeModuleRegistry.clear()
            }
        }
    }
}
