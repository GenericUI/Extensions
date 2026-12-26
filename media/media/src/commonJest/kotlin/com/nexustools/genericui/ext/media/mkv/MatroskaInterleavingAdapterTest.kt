package com.nexustools.genericui.ext.media.mkv

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class ByteArraySeekableSource(private val data: ByteArray) : SeekableMediaByteSource {
    override val totalLength: Long = data.size.toLong()
    override fun readAt(offset: Long, maxBytes: Int): ByteArray? {
        if (offset < 0L || offset >= data.size || maxBytes <= 0) return null
        val start = offset.toInt()
        val end = minOf(data.size, start + maxBytes)
        return data.copyOfRange(start, end)
    }
}

private fun mkvBuildHeader(docType: String = "matroska"): ByteArray = EbmlCodec.encodeElement(
    EbmlCodec.ID_EBML,
    EbmlCodec.encodeElement(EbmlCodec.ID_DOC_TYPE, docType.encodeToByteArray()) +
        EbmlCodec.encodeUInt(EbmlCodec.ID_DOC_TYPE_VERSION, 4L) +
        EbmlCodec.encodeUInt(EbmlCodec.ID_DOC_TYPE_READ_VERSION, 2L)
)

private fun mkvBuildInfo(durationMs: Long): ByteArray = EbmlCodec.encodeElement(
    EbmlCodec.ID_INFO,
    EbmlCodec.encodeUInt(EbmlCodec.ID_TIMESTAMP_SCALE, 1_000_000L) +
        EbmlCodec.encodeElement(
            EbmlCodec.ID_DURATION,
            Float.fromBits(durationMs.toFloat().toRawBits()).let { f ->
                val bits = f.toRawBits()
                byteArrayOf(
                    ((bits ushr 24) and 0xFF).toByte(),
                    ((bits ushr 16) and 0xFF).toByte(),
                    ((bits ushr 8) and 0xFF).toByte(),
                    (bits and 0xFF).toByte()
                )
            }
        )
)

private fun mkvBuildTracks(audioTrackCount: Int = 1): ByteArray {
    val entries = ArrayList<ByteArray>()
    entries.add(
        EbmlCodec.encodeElement(
            EbmlCodec.ID_TRACK_ENTRY,
            EbmlCodec.encodeUInt(EbmlCodec.ID_TRACK_NUMBER, 1L) +
                EbmlCodec.encodeUInt(EbmlCodec.ID_TRACK_TYPE, EbmlCodec.TRACK_TYPE_VIDEO.toLong()) +
                EbmlCodec.encodeElement(0x86L, "V_MPEGH/ISO/HEVC".encodeToByteArray())
        )
    )
    for (i in 0 until audioTrackCount) {
        entries.add(
            EbmlCodec.encodeElement(
                EbmlCodec.ID_TRACK_ENTRY,
                EbmlCodec.encodeUInt(EbmlCodec.ID_TRACK_NUMBER, (2 + i).toLong()) +
                    EbmlCodec.encodeUInt(EbmlCodec.ID_TRACK_TYPE, EbmlCodec.TRACK_TYPE_AUDIO.toLong()) +
                    EbmlCodec.encodeElement(0x86L, if (i == 0) "A_EAC3".encodeToByteArray() else "A_OPUS".encodeToByteArray())
            )
        )
    }
    var body = ByteArray(0)
    for (e in entries) body += e
    return EbmlCodec.encodeElement(EbmlCodec.ID_TRACKS, body)
}

private fun mkvBuildSimpleBlock(trackNum: Int, relTs: Int, payloadSize: Int = 16): ByteArray {
    val body = ByteArray(4 + payloadSize)
    body[0] = (0x80 or trackNum).toByte()
    EbmlCodec.writeInt16Be(body, 1, relTs)
    body[3] = 0x80.toByte()
    for (i in 0 until payloadSize) body[4 + i] = trackNum.toByte()
    return EbmlCodec.encodeElement(EbmlCodec.ID_SIMPLE_BLOCK, body)
}

private fun mkvBuildSeekHead(infoPos: Long, tracksPos: Long, cuesPos: Long): ByteArray {
    fun se(id: Long, pos: Long) = EbmlCodec.encodeElement(
        EbmlCodec.ID_SEEK,
        EbmlCodec.encodeElement(EbmlCodec.ID_SEEK_ID, EbmlCodec.encodeId(id)) +
            EbmlCodec.encodeUInt64BeElement(EbmlCodec.ID_SEEK_POSITION, pos)
    )
    return EbmlCodec.encodeElement(
        EbmlCodec.ID_SEEK_HEAD,
        se(EbmlCodec.ID_INFO, infoPos) +
            se(EbmlCodec.ID_TRACKS, tracksPos) +
            se(EbmlCodec.ID_CUES, cuesPos)
    )
}

private fun buildSyntheticMkv(
    clusterCount: Int = 12,
    interleaved: Boolean = false,
    multiBurst: Boolean = false,
    audioTrackCount: Int = 1
): ByteArray {
    val header = mkvBuildHeader()
    val info = mkvBuildInfo(clusterCount * 1000L)
    val tracks = mkvBuildTracks(audioTrackCount)
    val voidPad = EbmlCodec.encodeElement(EbmlCodec.ID_VOID, ByteArray(1024))

    val clusters = ArrayList<ByteArray>()
    val videoCuePositions = ArrayList<Pair<Long, Long>>()
    val dummySh = mkvBuildSeekHead(0L, 0L, 0L)
    val infoOff = dummySh.size.toLong()
    val tracksOff = infoOff + info.size.toLong()
    var cursor = tracksOff + tracks.size.toLong()

    if (interleaved) {
        for (i in 0 until clusterCount) {
            val tc = i * 1000L
            var body = EbmlCodec.encodeUInt(EbmlCodec.ID_CLUSTER_TIMESTAMP, tc) + mkvBuildSimpleBlock(1, 0)
            for (t in 0 until audioTrackCount) body += mkvBuildSimpleBlock(2 + t, 0)
            val c = EbmlCodec.encodeElement(EbmlCodec.ID_CLUSTER, body)
            videoCuePositions.add(tc to cursor)
            clusters.add(c)
            cursor += c.size.toLong()
        }
    } else if (multiBurst) {
        // Pattern 2: video burst -> big void gap -> audio burst -> video burst
        val half = clusterCount / 2
        for (i in 0 until half) {
            val tc = i * 1000L
            val c = EbmlCodec.encodeElement(
                EbmlCodec.ID_CLUSTER,
                EbmlCodec.encodeUInt(EbmlCodec.ID_CLUSTER_TIMESTAMP, tc) + mkvBuildSimpleBlock(1, 0) + voidPad
            )
            videoCuePositions.add(tc to cursor)
            clusters.add(c)
            cursor += c.size.toLong()
        }
        val gapPad = EbmlCodec.encodeElement(EbmlCodec.ID_VOID, ByteArray(300 * 1024))
        clusters.add(gapPad)
        cursor += gapPad.size.toLong()
        for (i in 0 until clusterCount) {
            val tc = i * 1000L
            var body = EbmlCodec.encodeUInt(EbmlCodec.ID_CLUSTER_TIMESTAMP, tc)
            for (t in 0 until audioTrackCount) body += mkvBuildSimpleBlock(2 + t, 0, payloadSize = 64)
            val c = EbmlCodec.encodeElement(EbmlCodec.ID_CLUSTER, body)
            clusters.add(c)
            cursor += c.size.toLong()
        }
        for (i in half until clusterCount) {
            val tc = i * 1000L
            val c = EbmlCodec.encodeElement(
                EbmlCodec.ID_CLUSTER,
                EbmlCodec.encodeUInt(EbmlCodec.ID_CLUSTER_TIMESTAMP, tc) + mkvBuildSimpleBlock(1, 0) + voidPad
            )
            videoCuePositions.add(tc to cursor)
            clusters.add(c)
            cursor += c.size.toLong()
        }
    } else {
        // Pattern 1: video-only first, then tail audio block
        for (i in 0 until clusterCount) {
            val tc = i * 1000L
            val body = EbmlCodec.encodeUInt(EbmlCodec.ID_CLUSTER_TIMESTAMP, tc) +
                mkvBuildSimpleBlock(1, 0) +
                (if (i == 0) mkvBuildSimpleBlock(2, 0) else ByteArray(0)) +
                voidPad
            val c = EbmlCodec.encodeElement(EbmlCodec.ID_CLUSTER, body)
            videoCuePositions.add(tc to cursor)
            clusters.add(c)
            cursor += c.size.toLong()
        }
        for (i in 0 until clusterCount) {
            val tc = i * 1000L
            var body = EbmlCodec.encodeUInt(EbmlCodec.ID_CLUSTER_TIMESTAMP, tc)
            for (t in 0 until audioTrackCount) body += mkvBuildSimpleBlock(2 + t, 0, payloadSize = 64)
            val c = EbmlCodec.encodeElement(EbmlCodec.ID_CLUSTER, body)
            clusters.add(c)
            cursor += c.size.toLong()
        }
    }

    val cuesOff = cursor
    var cuesBody = ByteArray(0)
    for ((tc, pos) in videoCuePositions) {
        cuesBody += EbmlCodec.encodeElement(
            EbmlCodec.ID_CUE_POINT,
            EbmlCodec.encodeUInt(EbmlCodec.ID_CUE_TIME, tc) +
                EbmlCodec.encodeElement(
                    EbmlCodec.ID_CUE_TRACK_POSITIONS,
                    EbmlCodec.encodeUInt(EbmlCodec.ID_CUE_TRACK, 1L) +
                        EbmlCodec.encodeUInt64BeElement(EbmlCodec.ID_CUE_CLUSTER_POSITION, pos)
                )
        )
    }
    val cues = EbmlCodec.encodeElement(EbmlCodec.ID_CUES, cuesBody)
    val realSh = mkvBuildSeekHead(infoOff, tracksOff, cuesOff)

    var segBody = realSh + info + tracks
    for (c in clusters) segBody += c
    segBody += cues
    return header + EbmlCodec.encodeElement(EbmlCodec.ID_SEGMENT, segBody)
}

/**
 * Builds a synthetic Pattern 3 hybrid MKV mirroring Bleach S1E14:
 * - Opening (0..3999ms): interleaved video (Track 1) + audio (Track 2)
 * - Middle (4000..11999ms): video-only with Void padding
 * - Mid-file audio-only burst (between cue 12s and 13s): two 4s audio-only clusters (4000..11980ms, 20ms spacing)
 * - Closing (12000..15999ms): interleaved video + audio with large Void padding (must NOT be misclassified as out-of-band)
 */
private fun buildSyntheticHybridMkv(): ByteArray {
    val header = mkvBuildHeader()
    val info = mkvBuildInfo(16_000L)
    val tracks = mkvBuildTracks(audioTrackCount = 1)
    val voidPad = EbmlCodec.encodeElement(EbmlCodec.ID_VOID, ByteArray(1024))
    val largeClosingVoid = EbmlCodec.encodeElement(EbmlCodec.ID_VOID, ByteArray(40 * 1024))

    val clusters = ArrayList<ByteArray>()
    val videoCuePositions = ArrayList<Pair<Long, Long>>()
    val dummySh = mkvBuildSeekHead(0L, 0L, 0L)
    val infoOff = dummySh.size.toLong()
    val tracksOff = infoOff + info.size.toLong()
    var cursor = tracksOff + tracks.size.toLong()

    // Opening interleaved: 0s..3s
    for (i in 0 until 4) {
        val tc = i * 1000L
        var body = EbmlCodec.encodeUInt(EbmlCodec.ID_CLUSTER_TIMESTAMP, tc) + mkvBuildSimpleBlock(1, 0)
        for (step in 0 until 10) {
            body += mkvBuildSimpleBlock(2, step * 100, payloadSize = 12)
        }
        val c = EbmlCodec.encodeElement(EbmlCodec.ID_CLUSTER, body)
        videoCuePositions.add(tc to cursor)
        clusters.add(c)
        cursor += c.size.toLong()
    }

    // Middle video-only: 4s..11s
    for (i in 4 until 12) {
        val tc = i * 1000L
        val c = EbmlCodec.encodeElement(
            EbmlCodec.ID_CLUSTER,
            EbmlCodec.encodeUInt(EbmlCodec.ID_CLUSTER_TIMESTAMP, tc) + mkvBuildSimpleBlock(1, 0) + voidPad
        )
        videoCuePositions.add(tc to cursor)
        clusters.add(c)
        cursor += c.size.toLong()
    }

    // Cue 12s (last cluster before the mid-file audio-only burst)
    run {
        val tc = 12_000L
        var body = EbmlCodec.encodeUInt(EbmlCodec.ID_CLUSTER_TIMESTAMP, tc) + mkvBuildSimpleBlock(1, 0)
        for (step in 0 until 10) {
            body += mkvBuildSimpleBlock(2, step * 100, payloadSize = 12)
        }
        val c = EbmlCodec.encodeElement(EbmlCodec.ID_CLUSTER, body)
        videoCuePositions.add(tc to cursor)
        clusters.add(c)
        cursor += c.size.toLong()
    }

    // Mid-file audio-only burst: two 4s clusters covering 4000..11980ms (20ms block spacing)
    for (burstBase in listOf(4_000L, 8_000L)) {
        var body = EbmlCodec.encodeUInt(EbmlCodec.ID_CLUSTER_TIMESTAMP, burstBase)
        for (rel in 0 until 4_000 step 20) {
            body += mkvBuildSimpleBlock(2, rel, payloadSize = 8)
        }
        val c = EbmlCodec.encodeElement(EbmlCodec.ID_CLUSTER, body)
        clusters.add(c)
        cursor += c.size.toLong()
    }

    // Closing interleaved: 13s..15s with large Void padding to test false-positive suppression
    for (i in 13 until 16) {
        val tc = i * 1000L
        var body = EbmlCodec.encodeUInt(EbmlCodec.ID_CLUSTER_TIMESTAMP, tc) + mkvBuildSimpleBlock(1, 0)
        for (step in 0 until 10) {
            body += mkvBuildSimpleBlock(2, step * 100, payloadSize = 12)
        }
        body += largeClosingVoid
        val c = EbmlCodec.encodeElement(EbmlCodec.ID_CLUSTER, body)
        videoCuePositions.add(tc to cursor)
        clusters.add(c)
        cursor += c.size.toLong()
    }

    val cuesOff = cursor
    var cuesBody = ByteArray(0)
    for ((tc, pos) in videoCuePositions) {
        cuesBody += EbmlCodec.encodeElement(
            EbmlCodec.ID_CUE_POINT,
            EbmlCodec.encodeUInt(EbmlCodec.ID_CUE_TIME, tc) +
                EbmlCodec.encodeElement(
                    EbmlCodec.ID_CUE_TRACK_POSITIONS,
                    EbmlCodec.encodeUInt(EbmlCodec.ID_CUE_TRACK, 1L) +
                        EbmlCodec.encodeUInt64BeElement(EbmlCodec.ID_CUE_CLUSTER_POSITION, pos)
                )
        )
    }
    val cues = EbmlCodec.encodeElement(EbmlCodec.ID_CUES, cuesBody)
    val realSh = mkvBuildSeekHead(infoOff, tracksOff, cuesOff)

    var segBody = realSh + info + tracks
    for (c in clusters) segBody += c
    segBody += cues
    return header + EbmlCodec.encodeElement(EbmlCodec.ID_SEGMENT, segBody)
}

private fun parseEmittedBlocks(stream: ByteArray): Pair<List<Long>, List<Long>> {
    val videoTs = ArrayList<Long>()
    val audioTs = ArrayList<Long>()
    var p = 0
    while (p < stream.size - 1) {
        val id = EbmlCodec.readId(stream, p, stream.size) ?: break
        val sz = EbmlCodec.readSize(stream, id.nextPos, stream.size) ?: break
        if (sz.value < 0L) break
        if (id.value == EbmlCodec.ID_VOID) {
            val next = sz.nextPos + sz.value.toInt()
            if (next <= p || next > stream.size) break
            p = next
            continue
        }
        if (id.value != EbmlCodec.ID_CLUSTER) break
        val clusterEnd = minOf(stream.size, sz.nextPos + sz.value.toInt())
        var q = sz.nextPos
        var clusterTs = 0L
        while (q < clusterEnd) {
            val eid = EbmlCodec.readId(stream, q, clusterEnd) ?: break
            val esz = EbmlCodec.readSize(stream, eid.nextPos, clusterEnd) ?: break
            if (esz.value < 0L) break
            val enext = esz.nextPos + esz.value.toInt()
            if (enext > clusterEnd) break
            when (eid.value) {
                EbmlCodec.ID_CLUSTER_TIMESTAMP -> clusterTs = EbmlCodec.readUInt(stream, esz.nextPos, esz.value.toInt())
                EbmlCodec.ID_SIMPLE_BLOCK -> {
                    val trk = EbmlCodec.readSize(stream, esz.nextPos, enext)
                    if (trk != null && trk.nextPos + 2 <= enext) {
                        val rel = EbmlCodec.readInt16Be(stream, trk.nextPos)
                        val absTs = clusterTs + rel
                        when (trk.value.toInt()) {
                            1 -> videoTs.add(absTs)
                            2 -> audioTs.add(absTs)
                        }
                    }
                }
            }
            q = enext
        }
        p = clusterEnd
    }
    return videoTs to audioTs
}

private fun readAllFromVirtualOffset(adapter: MatroskaInterleavingAdapter, offset: Long): ByteArray {
    adapter.seek(offset)
    val chunks = ArrayList<ByteArray>()
    var total = 0
    val buf = ByteArray(16 * 1024)
    while (true) {
        val n = adapter.read(buf, 0, buf.size)
        if (n <= 0) break
        chunks.add(buf.copyOf(n))
        total += n
    }
    val out = ByteArray(total)
    var p = 0
    for (c in chunks) {
        c.copyInto(out, p)
        p += c.size
    }
    return out
}

@JestSuite("MatroskaInterleavingAdapterTest")
fun matroskaInterleavingAdapterTest(): JestSuiteNode = jestSuite("MatroskaInterleavingAdapterTest") {
    it("round-trips EbmlCodec IDs, VINT sizes, fixed 8-byte sizes, Void headers, and int16 helpers") {
        val idBytes = EbmlCodec.encodeId(EbmlCodec.ID_CLUSTER)
        val idRes = EbmlCodec.readId(idBytes, 0)!!
        expect(idRes.value).toBe(EbmlCodec.ID_CLUSTER)
        expect(idRes.nextPos).toBe(4)

        val sizeBytes = EbmlCodec.encodeSize(123_456L)
        val sizeRes = EbmlCodec.readSize(sizeBytes, 0)!!
        expect(sizeRes.value).toBe(123_456L)

        val fixed8 = EbmlCodec.encodeFixedSize8(98_765_432L)
        expect(fixed8.size).toBe(8)
        val fixed8Res = EbmlCodec.readSize(fixed8, 0)!!
        expect(fixed8Res.value).toBe(98_765_432L)
        expect(fixed8Res.nextPos).toBe(8)

        val smallVoid = EbmlCodec.encodeVoidHeader(5L)
        expect(smallVoid.size).toBe(2)
        expect(EbmlCodec.readId(smallVoid, 0)!!.value).toBe(EbmlCodec.ID_VOID)
        expect(EbmlCodec.readSize(smallVoid, 1)!!.value).toBe(3L)

        val largeVoid = EbmlCodec.encodeVoidHeader(10_000L)
        expect(largeVoid.size).toBe(9)
        expect(EbmlCodec.readId(largeVoid, 0)!!.value).toBe(EbmlCodec.ID_VOID)
        expect(EbmlCodec.readSize(largeVoid, 1)!!.value).toBe(9_991L)

        val buf = ByteArray(2)
        EbmlCodec.writeInt16Be(buf, 0, -512)
        expect(EbmlCodec.readInt16Be(buf, 0)).toBe(-512)
        EbmlCodec.writeInt16Be(buf, 0, 12_345)
        expect(EbmlCodec.readInt16Be(buf, 0)).toBe(12_345)
    }

    it("returns null for non-MKV (MP4 ftyp) and properly interleaved MKVs") {
        val mp4Probe = ByteArray(64)
        "ftypisom".encodeToByteArray().copyInto(mp4Probe, 4)
        expect(MatroskaInterleavingAdapter.tryCreate(ByteArraySeekableSource(mp4Probe), mp4Probe) == null).toBe(true)

        val interleaved = buildSyntheticMkv(clusterCount = 8, interleaved = true)
        val probeLen = minOf(interleaved.size, 64 * 1024)
        expect(
            MatroskaInterleavingAdapter.tryCreate(
                ByteArraySeekableSource(interleaved),
                interleaved.copyOf(probeLen)
            ) == null
        ).toBe(true)
    }

    it("detects Pattern 1 tail-audio MKV and supports forward/backward seek with multi-audio and real size") {
        val mkv = buildSyntheticMkv(clusterCount = 12, interleaved = false, audioTrackCount = 2)
        val probe = mkv.copyOf(minOf(mkv.size, 64 * 1024))
        val adapter = MatroskaInterleavingAdapter.tryCreate(ByteArraySeekableSource(mkv), probe)
        expect(adapter != null).toBe(true)
        adapter!!
        // Real-sized contiguous EbmlVoid slots, never a 64 GiB virtual address space.
        expect(adapter.virtualLength > mkv.size.toLong() / 2L).toBe(true)
        expect(adapter.virtualLength < 64L * 1024L * 1024L * 1024L).toBe(true)

        val hdrBuf = ByteArray(1024)
        val hdrRead = adapter.read(hdrBuf, 0, hdrBuf.size)
        expect(hdrRead > 0).toBe(true)
        expect(hdrBuf[0]).toBe(0x1A.toByte())

        expect(adapter.seek(adapter.slotOffsetForTest(5))).toBe(true)
        val fwdBuf = ByteArray(4096)
        val fwdRead = adapter.read(fwdBuf, 0, fwdBuf.size)
        expect(fwdRead > 0).toBe(true)

        expect(adapter.seek(adapter.slotOffsetForTest(1))).toBe(true)
        val backBuf = ByteArray(4096)
        val backRead = adapter.read(backBuf, 0, backBuf.size)
        expect(backRead > 0).toBe(true)
    }

    it("detects Pattern 2 multi-burst audio MKV") {
        val mkv = buildSyntheticMkv(clusterCount = 10, multiBurst = true, audioTrackCount = 2)
        val probe = mkv.copyOf(minOf(mkv.size, 64 * 1024))
        val adapter = MatroskaInterleavingAdapter.tryCreate(ByteArraySeekableSource(mkv), probe)
        expect(adapter != null).toBe(true)
        adapter!!
        expect(adapter.seek(adapter.slotOffsetForTest(2))).toBe(true)
        val out = ByteArray(4096)
        expect(adapter.read(out, 0, out.size) > 0).toBe(true)
    }

    it("handles Pattern 3 hybrid interleaved + mid-file audio burst + interleaved MKV (Bleach S1E14 pattern)") {
        val mkv = buildSyntheticHybridMkv()
        val probe = mkv.copyOf(minOf(mkv.size, 64 * 1024))
        val adapter = MatroskaInterleavingAdapter.tryCreate(ByteArraySeekableSource(mkv), probe)
        expect(adapter != null).toBe(true)
        adapter!!

        // Only the true mid-file audio-only burst should be classified as an out-of-band span.
        val spans = adapter.discoveredAudioSpansForTest
        expect(spans.size).toBe(1)
        expect(spans[0].firstTimeUnits).toBe(4_000L)
        expect(spans[0].lastTimeUnits >= 11_900L).toBe(true)

        // Full sequential playback from slot 0 must preserve opening, middle, and closing audio with zero duplicates.
        val fullStream = readAllFromVirtualOffset(adapter, adapter.slotOffsetForTest(0))
        val (videoTs, audioTs) = parseEmittedBlocks(fullStream)
        expect(videoTs.any { it in 0L..3_999L }).toBe(true)
        expect(audioTs.any { it in 0L..3_999L }).toBe(true)
        expect(videoTs.any { it in 4_000L..11_999L }).toBe(true)
        expect(audioTs.any { it in 4_000L..11_999L }).toBe(true)
        expect(videoTs.any { it in 12_000L..15_999L }).toBe(true)
        expect(audioTs.any { it in 12_000L..15_999L }).toBe(true)
        for (i in 1 until audioTs.size) {
            expect(audioTs[i] > audioTs[i - 1]).toBe(true)
        }

        // Seek into middle of a 4s audio-only cluster (cue 6 = 6000ms): pre-seek audio must be pruned tightly.
        val midStream = readAllFromVirtualOffset(adapter, adapter.slotOffsetForTest(6))
        val (midVideo, midAudio) = parseEmittedBlocks(midStream)
        expect(midVideo.isNotEmpty()).toBe(true)
        expect(midAudio.isNotEmpty()).toBe(true)
        expect(midAudio.first() >= 5_800L).toBe(true)
        expect(midAudio.first() <= 6_100L).toBe(true)

        // Seek into closing interleaved region (cue 14 = 14000ms): must emit closing video + audio immediately.
        val closeStream = readAllFromVirtualOffset(adapter, adapter.slotOffsetForTest(14))
        val (closeVideo, closeAudio) = parseEmittedBlocks(closeStream)
        expect(closeVideo.isNotEmpty()).toBe(true)
        expect(closeAudio.isNotEmpty()).toBe(true)
        expect(closeAudio.first() >= 14_000L).toBe(true)
    }

    it("guarantees stateless bit-for-bit determinism between sequential read and Cue slot seeks") {
        val mkv = buildSyntheticHybridMkv()
        val probe = mkv.copyOf(minOf(mkv.size, 64 * 1024))
        val adapter = MatroskaInterleavingAdapter.tryCreate(ByteArraySeekableSource(mkv), probe)!!
        val full = readAllFromVirtualOffset(adapter, 0L)
        expect(full.size.toLong()).toBe(adapter.virtualLength)

        val index = adapter.indexForTest
        for (slot in index.slots) {
            val slotLen = slot.slotCapacity.toInt()
            val seeked = ByteArray(slotLen)
            expect(adapter.seek(slot.slotOffset)).toBe(true)
            var got = 0
            while (got < slotLen) {
                val n = adapter.read(seeked, got, slotLen - got)
                if (n <= 0) break
                got += n
            }
            expect(got).toBe(slotLen)
            // First element in every Cue slot must be a valid Cluster (0x1F43B675).
            expect(EbmlCodec.readId(seeked, 0, seeked.size)?.value).toBe(EbmlCodec.ID_CLUSTER)
            for (i in 0 until slotLen) {
                expect(seeked[i]).toBe(full[slot.slotOffset.toInt() + i])
            }
        }
    }

    it("emits a separate CuePoint per track in synthetic header for VLC 3.0 LoadCues compatibility") {
        val mkv = buildSyntheticHybridMkv()
        val probe = mkv.copyOf(minOf(mkv.size, 64 * 1024))
        val adapter = MatroskaInterleavingAdapter.tryCreate(ByteArraySeekableSource(mkv), probe)
        expect(adapter != null).toBe(true)
        adapter!!

        // Read the synthetic header from offset 0
        expect(adapter.seek(0L)).toBe(true)
        val hdrChunks = ArrayList<ByteArray>()
        val tmp = ByteArray(16 * 1024)
        var totalHdr = 0
        while (totalHdr < 1024 * 1024) {
            val n = adapter.read(tmp, 0, tmp.size)
            if (n <= 0) break
            // Stop once we pass into virtual clusters (header is much smaller than 1 MiB)
            hdrChunks.add(tmp.copyOf(n))
            totalHdr += n
            if (n < tmp.size) break
        }
        val hdr = ByteArray(totalHdr)
        var hp = 0
        for (c in hdrChunks) {
            c.copyInto(hdr, hp)
            hp += c.size
        }

        val ebmlId = EbmlCodec.readId(hdr, 0, hdr.size)!!
        val ebmlSz = EbmlCodec.readSize(hdr, ebmlId.nextPos, hdr.size)!!
        val segStart = ebmlSz.nextPos + ebmlSz.value.toInt()
        val segId = EbmlCodec.readId(hdr, segStart, hdr.size)!!
        val segSz = EbmlCodec.readSize(hdr, segId.nextPos, hdr.size)!!
        val segDataOffset = segSz.nextPos.toLong()

        var p = segSz.nextPos
        var cuesStart = -1
        var cuesEnd = -1
        while (p < hdr.size) {
            val eid = EbmlCodec.readId(hdr, p, hdr.size) ?: break
            val esz = EbmlCodec.readSize(hdr, eid.nextPos, hdr.size) ?: break
            if (eid.value == EbmlCodec.ID_CLUSTER || esz.value < 0L) break
            val enext = esz.nextPos + esz.value.toInt()
            if (eid.value == EbmlCodec.ID_CUES) {
                cuesStart = esz.nextPos
                cuesEnd = enext
                break
            }
            p = enext
        }
        expect(cuesStart >= 0).toBe(true)

        val videoTimes = HashSet<Long>()
        val audioTimes = HashSet<Long>()
        var cp = cuesStart
        while (cp < cuesEnd) {
            val cid = EbmlCodec.readId(hdr, cp, cuesEnd)!!
            val csz = EbmlCodec.readSize(hdr, cid.nextPos, cuesEnd)!!
            val cnext = csz.nextPos + csz.value.toInt()
            if (cid.value == EbmlCodec.ID_CUE_POINT) {
                var qp = csz.nextPos
                var cueTime = -1L
                var trackPosCount = 0
                while (qp < cnext) {
                    val qid = EbmlCodec.readId(hdr, qp, cnext)!!
                    val qsz = EbmlCodec.readSize(hdr, qid.nextPos, cnext)!!
                    val qnext = qsz.nextPos + qsz.value.toInt()
                    when (qid.value) {
                        EbmlCodec.ID_CUE_TIME -> cueTime = EbmlCodec.readUInt(hdr, qsz.nextPos, qsz.value.toInt())
                        EbmlCodec.ID_CUE_TRACK_POSITIONS -> {
                            trackPosCount++
                            var tp = qsz.nextPos
                            var track = -1
                            var clusterPos = -1L
                            while (tp < qnext) {
                                val tid = EbmlCodec.readId(hdr, tp, qnext)!!
                                val tsz = EbmlCodec.readSize(hdr, tid.nextPos, qnext)!!
                                val tnext = tsz.nextPos + tsz.value.toInt()
                                when (tid.value) {
                                    EbmlCodec.ID_CUE_TRACK -> track = EbmlCodec.readUInt(hdr, tsz.nextPos, tsz.value.toInt()).toInt()
                                    EbmlCodec.ID_CUE_CLUSTER_POSITION -> clusterPos = EbmlCodec.readUInt(hdr, tsz.nextPos, tsz.value.toInt())
                                }
                                tp = tnext
                            }
                            expect(segDataOffset + clusterPos >= adapter.indexForTest.headerTotalLength).toBe(true)
                            when (track) {
                                1 -> videoTimes.add(cueTime)
                                2 -> audioTimes.add(cueTime)
                            }
                        }
                    }
                    qp = qnext
                }
                // VLC 3.0 LoadCues only keeps the last CueTrackPositions per CuePoint.
                expect(trackPosCount).toBe(1)
            }
            cp = cnext
        }
        expect(videoTimes.isNotEmpty()).toBe(true)
        expect(videoTimes == audioTimes).toBe(true)
    }

    it("passes through high-bitrate interleaved MKV with >512 KiB keyframes (The Expanse S2E8 pattern)") {
        val header = mkvBuildHeader()
        val info = mkvBuildInfo(4_000L)
        val tracks = mkvBuildTracks(audioTrackCount = 1)
        val dummySh = mkvBuildSeekHead(0L, 0L, 0L)
        val infoOff = dummySh.size.toLong()
        val tracksOff = infoOff + info.size.toLong()
        var cursor = tracksOff + tracks.size.toLong()

        val clusters = ArrayList<ByteArray>()
        val cuesList = ArrayList<Pair<Long, Long>>()
        for (i in 0 until 4) {
            val tc = i * 1000L
            // Block #0 is a 650 KiB HEVC keyframe (> 512 KiB), immediately followed by Track 2 audio.
            val body = EbmlCodec.encodeUInt(EbmlCodec.ID_CLUSTER_TIMESTAMP, tc) +
                mkvBuildSimpleBlock(1, 0, payloadSize = 650 * 1024) +
                mkvBuildSimpleBlock(2, 19, payloadSize = 512)
            val c = EbmlCodec.encodeElement(EbmlCodec.ID_CLUSTER, body)
            cuesList.add(tc to cursor)
            clusters.add(c)
            cursor += c.size.toLong()
        }
        val cuesOff = cursor
        var cuesBody = ByteArray(0)
        for ((tc, pos) in cuesList) {
            cuesBody += EbmlCodec.encodeElement(
                EbmlCodec.ID_CUE_POINT,
                EbmlCodec.encodeUInt(EbmlCodec.ID_CUE_TIME, tc) +
                    EbmlCodec.encodeElement(
                        EbmlCodec.ID_CUE_TRACK_POSITIONS,
                        EbmlCodec.encodeUInt(EbmlCodec.ID_CUE_TRACK, 1L) +
                            EbmlCodec.encodeUInt64BeElement(EbmlCodec.ID_CUE_CLUSTER_POSITION, pos)
                    )
            )
        }
        val cues = EbmlCodec.encodeElement(EbmlCodec.ID_CUES, cuesBody)
        val realSh = mkvBuildSeekHead(infoOff, tracksOff, cuesOff)
        var segBody = realSh + info + tracks
        for (c in clusters) segBody += c
        segBody += cues
        val mkv = header + EbmlCodec.encodeElement(EbmlCodec.ID_SEGMENT, segBody)

        val probe = mkv.copyOf(minOf(mkv.size, 64 * 1024))
        expect(MatroskaInterleavingAdapter.tryCreate(ByteArraySeekableSource(mkv), probe)).toBe(null)
    }

    it("preserves exact HEVC B-frame decode order (DTS) and negative relTs (InuYasha S1E15 pattern)") {
        val header = mkvBuildHeader()
        val info = mkvBuildInfo(3_000L)
        val tracks = mkvBuildTracks(audioTrackCount = 1)
        val voidPad = EbmlCodec.encodeElement(EbmlCodec.ID_VOID, ByteArray(1024))
        val dummySh = mkvBuildSeekHead(0L, 0L, 0L)
        val infoOff = dummySh.size.toLong()
        val tracksOff = infoOff + info.size.toLong()
        var cursor = tracksOff + tracks.size.toLong()

        val expectedVideoOrder = listOf(0L, 42L, 167L, 125L, 83L, 334L, 250L, 209L)
        val clusters = ArrayList<ByteArray>()
        val cuesList = ArrayList<Pair<Long, Long>>()

        // Cluster 0: video-only with explicit HEVC B-frame PTS reorder
        run {
            var body = EbmlCodec.encodeUInt(EbmlCodec.ID_CLUSTER_TIMESTAMP, 0L)
            for (rel in expectedVideoOrder) {
                body += mkvBuildSimpleBlock(1, rel.toInt(), payloadSize = 24)
            }
            body += voidPad
            val c = EbmlCodec.encodeElement(EbmlCodec.ID_CLUSTER, body)
            cuesList.add(0L to cursor)
            clusters.add(c)
            cursor += c.size.toLong()
        }
        // Cluster 1: video-only with negative relTs (-41ms -> 959ms)
        run {
            val body = EbmlCodec.encodeUInt(EbmlCodec.ID_CLUSTER_TIMESTAMP, 1000L) +
                mkvBuildSimpleBlock(1, -41, payloadSize = 24) +
                mkvBuildSimpleBlock(1, 0, payloadSize = 24) +
                voidPad
            val c = EbmlCodec.encodeElement(EbmlCodec.ID_CLUSTER, body)
            cuesList.add(1000L to cursor)
            clusters.add(c)
            cursor += c.size.toLong()
        }
        // Cluster 2: OOB audio covering 0..1000ms
        run {
            var body = EbmlCodec.encodeUInt(EbmlCodec.ID_CLUSTER_TIMESTAMP, 0L)
            for (a in 0 until 10) {
                body += mkvBuildSimpleBlock(2, a * 100, payloadSize = 16)
            }
            val c = EbmlCodec.encodeElement(EbmlCodec.ID_CLUSTER, body)
            clusters.add(c)
            cursor += c.size.toLong()
        }

        val cuesOff = cursor
        var cuesBody = ByteArray(0)
        for ((tc, pos) in cuesList) {
            cuesBody += EbmlCodec.encodeElement(
                EbmlCodec.ID_CUE_POINT,
                EbmlCodec.encodeUInt(EbmlCodec.ID_CUE_TIME, tc) +
                    EbmlCodec.encodeElement(
                        EbmlCodec.ID_CUE_TRACK_POSITIONS,
                        EbmlCodec.encodeUInt(EbmlCodec.ID_CUE_TRACK, 1L) +
                            EbmlCodec.encodeUInt64BeElement(EbmlCodec.ID_CUE_CLUSTER_POSITION, pos)
                    )
            )
        }
        val cues = EbmlCodec.encodeElement(EbmlCodec.ID_CUES, cuesBody)
        val realSh = mkvBuildSeekHead(infoOff, tracksOff, cuesOff)
        var segBody = realSh + info + tracks
        for (c in clusters) segBody += c
        segBody += cues
        val mkv = header + EbmlCodec.encodeElement(EbmlCodec.ID_SEGMENT, segBody)

        val probe = mkv.copyOf(minOf(mkv.size, 64 * 1024))
        val adapter = MatroskaInterleavingAdapter.tryCreate(ByteArraySeekableSource(mkv), probe)
        expect(adapter != null).toBe(true)
        adapter!!

        val stream = readAllFromVirtualOffset(adapter, adapter.slotOffsetForTest(0))
        val (videoTs, audioTs) = parseEmittedBlocks(stream)
        expect(videoTs).toEqual(expectedVideoOrder + listOf(959L, 1000L))
        expect(audioTs.isNotEmpty()).toBe(true)
        for (i in 1 until audioTs.size) {
            expect(audioTs[i] >= audioTs[i - 1]).toBe(true)
        }
    }

    it("preserves video frames in mixed closing cluster immediately after OOB audio run") {
        val header = mkvBuildHeader()
        val info = mkvBuildInfo(5_000L)
        val tracks = mkvBuildTracks(audioTrackCount = 1)
        val voidPad = EbmlCodec.encodeElement(EbmlCodec.ID_VOID, ByteArray(1024))
        val dummySh = mkvBuildSeekHead(0L, 0L, 0L)
        val infoOff = dummySh.size.toLong()
        val tracksOff = infoOff + info.size.toLong()
        var cursor = tracksOff + tracks.size.toLong()

        val clusters = ArrayList<ByteArray>()
        val cuesList = ArrayList<Pair<Long, Long>>()
        for (i in 0 until 3) {
            val tc = i * 1000L
            val c = EbmlCodec.encodeElement(
                EbmlCodec.ID_CLUSTER,
                EbmlCodec.encodeUInt(EbmlCodec.ID_CLUSTER_TIMESTAMP, tc) + mkvBuildSimpleBlock(1, 0) + voidPad
            )
            cuesList.add(tc to cursor)
            clusters.add(c)
            cursor += c.size.toLong()
        }
        // OOB audio-only cluster covering 0..2000ms
        run {
            var body = EbmlCodec.encodeUInt(EbmlCodec.ID_CLUSTER_TIMESTAMP, 0L)
            for (step in 0 until 10) body += mkvBuildSimpleBlock(2, step * 200, payloadSize = 12)
            val c = EbmlCodec.encodeElement(EbmlCodec.ID_CLUSTER, body)
            clusters.add(c)
            cursor += c.size.toLong()
        }
        // Mixed closing cluster starting with Track 2 audio immediately after the OOB audio run
        run {
            val body = EbmlCodec.encodeUInt(EbmlCodec.ID_CLUSTER_TIMESTAMP, 2500L) +
                mkvBuildSimpleBlock(2, 0, payloadSize = 12) +
                mkvBuildSimpleBlock(1, 40, payloadSize = 24) +
                mkvBuildSimpleBlock(1, 80, payloadSize = 24)
            val c = EbmlCodec.encodeElement(EbmlCodec.ID_CLUSTER, body)
            clusters.add(c)
            cursor += c.size.toLong()
        }

        val cuesOff = cursor
        var cuesBody = ByteArray(0)
        for ((tc, pos) in cuesList) {
            cuesBody += EbmlCodec.encodeElement(
                EbmlCodec.ID_CUE_POINT,
                EbmlCodec.encodeUInt(EbmlCodec.ID_CUE_TIME, tc) +
                    EbmlCodec.encodeElement(
                        EbmlCodec.ID_CUE_TRACK_POSITIONS,
                        EbmlCodec.encodeUInt(EbmlCodec.ID_CUE_TRACK, 1L) +
                            EbmlCodec.encodeUInt64BeElement(EbmlCodec.ID_CUE_CLUSTER_POSITION, pos)
                    )
            )
        }
        val cues = EbmlCodec.encodeElement(EbmlCodec.ID_CUES, cuesBody)
        val realSh = mkvBuildSeekHead(infoOff, tracksOff, cuesOff)
        var segBody = realSh + info + tracks
        for (c in clusters) segBody += c
        segBody += cues
        val mkv = header + EbmlCodec.encodeElement(EbmlCodec.ID_SEGMENT, segBody)

        val probe = mkv.copyOf(minOf(mkv.size, 64 * 1024))
        val adapter = MatroskaInterleavingAdapter.tryCreate(ByteArraySeekableSource(mkv), probe)
        expect(adapter != null).toBe(true)
        adapter!!
        val stream = readAllFromVirtualOffset(adapter, adapter.slotOffsetForTest(0))
        val (videoTs, _) = parseEmittedBlocks(stream)
        expect(videoTs.contains(2540L)).toBe(true)
        expect(videoTs.contains(2580L)).toBe(true)
    }

    it("encodes non-shortest EBML VINT sizes cleanly") {
        for (minWidth in 1..8) {
            val encoded = EbmlCodec.encodeSizeWithMinLength(42L, minWidth)
            expect(encoded.size).toBe(minWidth)
            val decoded = EbmlCodec.readSize(encoded, 0, encoded.size)
            expect(decoded != null).toBe(true)
            expect(decoded!!.value).toBe(42L)
            expect(decoded.nextPos).toBe(minWidth)
        }
    }
}
