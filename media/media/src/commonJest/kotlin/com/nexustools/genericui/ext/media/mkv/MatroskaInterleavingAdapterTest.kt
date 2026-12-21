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

@JestSuite("MatroskaInterleavingAdapterTest")
fun matroskaInterleavingAdapterTest(): JestSuiteNode = jestSuite("MatroskaInterleavingAdapterTest") {
    it("round-trips EbmlCodec IDs, VINT sizes, and int16 helpers") {
        val idBytes = EbmlCodec.encodeId(EbmlCodec.ID_CLUSTER)
        val idRes = EbmlCodec.readId(idBytes, 0)!!
        expect(idRes.value).toBe(EbmlCodec.ID_CLUSTER)
        expect(idRes.nextPos).toBe(4)

        val sizeBytes = EbmlCodec.encodeSize(123_456L)
        val sizeRes = EbmlCodec.readSize(sizeBytes, 0)!!
        expect(sizeRes.value).toBe(123_456L)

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

    it("detects Pattern 1 tail-audio MKV and supports forward/backward seek with multi-audio") {
        val mkv = buildSyntheticMkv(clusterCount = 12, interleaved = false, audioTrackCount = 2)
        val probe = mkv.copyOf(minOf(mkv.size, 64 * 1024))
        val adapter = MatroskaInterleavingAdapter.tryCreate(ByteArraySeekableSource(mkv), probe)
        expect(adapter != null).toBe(true)
        adapter!!
        expect(adapter.virtualLength > MatroskaInterleavingAdapter.CUE_BASE).toBe(true)

        // Read header and verify CUE_BASE virtual cluster seek forward & backward
        val hdrBuf = ByteArray(1024)
        val hdrRead = adapter.read(hdrBuf, 0, hdrBuf.size)
        expect(hdrRead > 0).toBe(true)
        expect(hdrBuf[0]).toBe(0x1A.toByte())

        expect(adapter.seek(MatroskaInterleavingAdapter.CUE_BASE + 5L * MatroskaInterleavingAdapter.CUE_STRIDE)).toBe(true)
        val fwdBuf = ByteArray(4096)
        val fwdRead = adapter.read(fwdBuf, 0, fwdBuf.size)
        expect(fwdRead > 0).toBe(true)

        expect(adapter.seek(MatroskaInterleavingAdapter.CUE_BASE + 1L * MatroskaInterleavingAdapter.CUE_STRIDE)).toBe(true)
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
        expect(adapter.seek(MatroskaInterleavingAdapter.CUE_BASE + 2L * MatroskaInterleavingAdapter.CUE_STRIDE)).toBe(true)
        val out = ByteArray(4096)
        expect(adapter.read(out, 0, out.size) > 0).toBe(true)
    }
}
