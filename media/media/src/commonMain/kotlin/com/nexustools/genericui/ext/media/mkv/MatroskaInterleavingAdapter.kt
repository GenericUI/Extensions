package com.nexustools.genericui.ext.media.mkv

/**
 * Virtual Matroska interleaver for non-interleaved MKV/WebM files (both Pattern 1 tail-block audio
 * and Pattern 2 multi-burst audio).
 *
 * When a file is properly interleaved (or not Matroska/WebM, or missing video/audio tracks/Cues),
 * [tryCreate] returns `null` with zero runtime overhead.
 */
class MatroskaInterleavingAdapter private constructor(
    private val source: SeekableMediaByteSource,
    private val headerBytes: ByteArray,
    private val segmentDataOffset: Long,
    private val timestampScale: Long,
    private val audioTracks: Set<Int>,
    private val cues: List<CuePoint>,
    private val audioSpans: List<AudioSpan>
) {
    /**
     * Virtual stream length covering the synthetic header plus all cue buckets spaced at
     * [CUE_STRIDE] so LibVLC's `libprefetch` ring buffer cannot swallow seek offsets.
     */
    val virtualLength: Long = CUE_BASE + cues.size.toLong() * CUE_STRIDE

    private var virtualPos: Long = 0L
    private var currentCluster: ByteArray = EMPTY_BYTES
    private var currentClusterStart: Long = -1L
    private var currentClusterEnd: Long = -1L
    private var nextClusterPos: Long = CUE_BASE

    private var videoCursor: ClusterBlockStream? = null
    private var audioCursor: ClusterBlockStream? = null
    private var pendingVideo: BlockItem? = null
    private var pendingAudio: BlockItem? = null
    private var streamEof: Boolean = false

    fun seek(offset: Long): Boolean {
        if (source.isCancelled() || offset < 0L || offset > virtualLength) return false
        virtualPos = offset
        if (offset < headerBytes.size.toLong()) {
            return true
        }
        if (offset >= currentClusterStart && offset < currentClusterEnd) {
            return true
        }
        resetCursorsForVirtualOffset(offset)
        return true
    }

    fun read(dst: ByteArray, dstOffset: Int, maxLen: Int): Int {
        if (source.isCancelled()) return -1
        if (maxLen <= 0) return 0
        if (virtualPos >= virtualLength) return 0

        if (virtualPos < headerBytes.size.toLong()) {
            val local = virtualPos.toInt()
            val toCopy = minOf(maxLen, headerBytes.size - local)
            headerBytes.copyInto(dst, destinationOffset = dstOffset, startIndex = local, endIndex = local + toCopy)
            virtualPos += toCopy.toLong()
            return toCopy
        }

        // Between end of headerBytes and CUE_BASE, start emitting from the first cue bucket.
        if (virtualPos < CUE_BASE) {
            virtualPos = CUE_BASE
            resetCursorsForVirtualOffset(CUE_BASE)
        }

        if (virtualPos < currentClusterStart || virtualPos >= currentClusterEnd) {
            if (streamEof) return 0
            val cluster = buildNextCluster() ?: return if (source.isCancelled()) -1 else 0
            currentClusterStart = nextClusterPos
            currentCluster = cluster
            currentClusterEnd = currentClusterStart + cluster.size.toLong()
            nextClusterPos = currentClusterEnd
            if (virtualPos < currentClusterStart || virtualPos >= currentClusterEnd) {
                virtualPos = currentClusterStart
            }
        }

        val local = (virtualPos - currentClusterStart).toInt()
        val available = currentCluster.size - local
        if (available <= 0) return 0
        val toCopy = minOf(maxLen, available)
        currentCluster.copyInto(dst, destinationOffset = dstOffset, startIndex = local, endIndex = local + toCopy)
        virtualPos += toCopy.toLong()
        return toCopy
    }

    private fun resetCursorsForVirtualOffset(offset: Long) {
        currentCluster = EMPTY_BYTES
        currentClusterStart = -1L
        currentClusterEnd = -1L
        streamEof = false
        pendingVideo = null
        pendingAudio = null

        val cueIdx = if (offset <= CUE_BASE || cues.isEmpty()) {
            0
        } else {
            ((offset - CUE_BASE) / CUE_STRIDE).toInt().coerceIn(0, cues.lastIndex)
        }
        val cue = cues.getOrNull(cueIdx)
        val bucketStart = CUE_BASE + cueIdx.toLong() * CUE_STRIDE
        nextClusterPos = bucketStart
        virtualPos = bucketStart

        if (cue == null) {
            streamEof = true
            return
        }

        val videoFilePos = segmentDataOffset + cue.clusterPos
        val audioStartPos = findAudioClusterPos(cue.timeUnits)

        videoCursor = ClusterBlockStream(
            source = source,
            spans = listOf(ByteSpan(videoFilePos, source.totalLength)),
            acceptTrack = { trackNum -> trackNum !in audioTracks },
            emitNonAudio = true
        )
        audioCursor = if (audioStartPos != null) {
            val activeSpans = buildAudioSpansFrom(audioStartPos)
            ClusterBlockStream(
                source = source,
                spans = activeSpans,
                acceptTrack = { trackNum -> trackNum in audioTracks },
                emitNonAudio = false
            )
        } else {
            null
        }
    }

    private fun buildAudioSpansFrom(startPos: Long): List<ByteSpan> {
        val result = ArrayList<ByteSpan>(audioSpans.size)
        var started = false
        for (span in audioSpans) {
            if (!started) {
                if (startPos in span.startPos until span.endPos) {
                    result.add(ByteSpan(startPos, span.endPos))
                    started = true
                }
            } else {
                result.add(ByteSpan(span.startPos, span.endPos))
            }
        }
        return result
    }

    private fun buildNextCluster(): ByteArray? {
        if (source.isCancelled()) return null
        val vCur = videoCursor
        val aCur = audioCursor
        if (pendingVideo == null && vCur != null) {
            pendingVideo = vCur.nextBlock()
        }
        if (pendingAudio == null && aCur != null) {
            pendingAudio = aCur.nextBlock()
        }

        val firstV = pendingVideo
        val firstA = pendingAudio
        if (firstV == null && firstA == null) {
            streamEof = true
            return null
        }

        val baseTs = when {
            firstV != null && firstA != null -> minOf(firstV.absTimeUnits, firstA.absTimeUnits)
            firstV != null -> firstV.absTimeUnits
            else -> firstA!!.absTimeUnits
        }
        val maxClusterDurationUnits = maxOf(1L, 1_000_000_000L / timestampScale.coerceAtLeast(1L))
        val clusterItems = ArrayList<ByteArray>(64)

        while (true) {
            if (source.isCancelled()) return null
            if (pendingVideo == null && vCur != null) pendingVideo = vCur.nextBlock()
            if (pendingAudio == null && aCur != null) pendingAudio = aCur.nextBlock()
            val pv = pendingVideo
            val pa = pendingAudio
            if (pv == null && pa == null) break

            val pickAudio = when {
                pv == null -> true
                pa == null -> false
                else -> pa.absTimeUnits < pv.absTimeUnits
            }
            val item = if (pickAudio) pa!! else pv!!
            val delta = item.absTimeUnits - baseTs
            if (clusterItems.isNotEmpty() && (delta > maxClusterDurationUnits || delta > MAX_REL_TS)) {
                break
            }
            if (pickAudio) pendingAudio = null else pendingVideo = null

            val clampedRel = delta.coerceIn(Short.MIN_VALUE.toLong(), Short.MAX_VALUE.toLong()).toInt()
            clusterItems.add(rewriteBlockTimestamp(item, clampedRel))
        }

        if (clusterItems.isEmpty()) {
            streamEof = true
            return null
        }

        val tsElem = EbmlCodec.encodeUInt(EbmlCodec.ID_CLUSTER_TIMESTAMP, baseTs)
        var bodyLen = tsElem.size
        for (b in clusterItems) bodyLen += b.size
        val idBytes = EbmlCodec.encodeId(EbmlCodec.ID_CLUSTER)
        val sizeBytes = EbmlCodec.encodeSize(bodyLen.toLong())
        val out = ByteArray(idBytes.size + sizeBytes.size + bodyLen)
        var p = 0
        idBytes.copyInto(out, p); p += idBytes.size
        sizeBytes.copyInto(out, p); p += sizeBytes.size
        tsElem.copyInto(out, p); p += tsElem.size
        for (b in clusterItems) {
            b.copyInto(out, p); p += b.size
        }
        return out
    }

    private fun rewriteBlockTimestamp(item: BlockItem, relTs: Int): ByteArray {
        val raw = item.rawElement
        val out = raw.copyOf()
        if (item.relTsOffsetInElement >= 0 && item.relTsOffsetInElement + 2 <= out.size) {
            EbmlCodec.writeInt16Be(out, item.relTsOffsetInElement, relTs)
        }
        return out
    }

    /**
     * O(log N) binary search across [audioSpans] to locate a cluster offset whose timestamp is
     * at or just before [targetTimeUnits] using lightweight [SeekableMediaByteSource.probeAt] calls.
     */
    internal fun findAudioClusterPos(targetTimeUnits: Long): Long? {
        if (audioSpans.isEmpty()) return null
        val span = audioSpans.firstOrNull { targetTimeUnits in it.firstTimeUnits..it.lastTimeUnits }
            ?: audioSpans.lastOrNull { it.firstTimeUnits <= targetTimeUnits }
            ?: audioSpans.first()

        var lo = span.startPos
        var hi = span.endPos
        var best = span.startPos
        var iterations = 0
        while (hi - lo > 16_384L && iterations < 28 && !source.isCancelled()) {
            iterations++
            val mid = lo + (hi - lo) / 2L
            val found = findNextClusterTimestamp(source, mid, hi, audioTracks) ?: break
            if (found.timestamp <= targetTimeUnits) {
                best = found.fileOffset
                lo = found.fileOffset + 16L
            } else {
                hi = mid
            }
        }
        return best
    }

    internal data class CuePoint(val timeUnits: Long, val clusterPos: Long)
    internal data class AudioSpan(
        val startPos: Long,
        val endPos: Long,
        val firstTimeUnits: Long,
        val lastTimeUnits: Long
    )
    private data class ByteSpan(val startPos: Long, val endPos: Long)
    private data class ClusterTimestampHit(val fileOffset: Long, val timestamp: Long)
    private data class BlockItem(
        val absTimeUnits: Long,
        val rawElement: ByteArray,
        val relTsOffsetInElement: Int
    )

    private class ClusterBlockStream(
        private val source: SeekableMediaByteSource,
        private val spans: List<ByteSpan>,
        private val acceptTrack: (Int) -> Boolean,
        private val emitNonAudio: Boolean
    ) {
        private var spanIdx = 0
        private var filePos = spans.firstOrNull()?.startPos ?: 0L
        private var currentClusterTs = 0L
        private var buffer = EMPTY_BYTES
        private var bufPos = 0
        private var bufEnd = 0
        private var clusterRemaining = -1L

        fun nextBlock(): BlockItem? {
            while (!source.isCancelled()) {
                if (spanIdx >= spans.size) return null
                val span = spans[spanIdx]
                if (filePos >= span.endPos && bufPos >= bufEnd) {
                    spanIdx++
                    if (spanIdx < spans.size) {
                        filePos = spans[spanIdx].startPos
                        bufPos = 0
                        bufEnd = 0
                        clusterRemaining = -1L
                    }
                    continue
                }
                if (!ensureBytes(16)) {
                    spanIdx++
                    if (spanIdx < spans.size) {
                        filePos = spans[spanIdx].startPos
                        bufPos = 0
                        bufEnd = 0
                        clusterRemaining = -1L
                    }
                    continue
                }

                val idRes = EbmlCodec.readId(buffer, bufPos, bufEnd)
                if (idRes == null) {
                    advanceBuffer(1)
                    continue
                }
                val sizeRes = EbmlCodec.readSize(buffer, idRes.nextPos, bufEnd)
                if (sizeRes == null) {
                    if (!ensureBytes(32)) return null
                    continue
                }
                val id = idRes.value
                val dataSize = sizeRes.value
                val headerLen = sizeRes.nextPos - bufPos

                if (id == EbmlCodec.ID_CLUSTER) {
                    clusterRemaining = dataSize
                    advanceBuffer(headerLen)
                    continue
                }
                if (id == EbmlCodec.ID_CUES || id == EbmlCodec.ID_SEEK_HEAD || id == EbmlCodec.ID_TAGS) {
                    if (emitNonAudio) return null
                    spanIdx++
                    if (spanIdx < spans.size) {
                        filePos = spans[spanIdx].startPos
                        bufPos = 0
                        bufEnd = 0
                        clusterRemaining = -1L
                    }
                    continue
                }

                if (dataSize < 0L || dataSize > MAX_BLOCK_BYTES.toLong()) {
                    advanceBuffer(headerLen)
                    continue
                }
                val totalElemSize = headerLen + dataSize.toInt()
                if (!ensureBytes(totalElemSize)) {
                    spanIdx++
                    if (spanIdx < spans.size) {
                        filePos = spans[spanIdx].startPos
                        bufPos = 0
                        bufEnd = 0
                        clusterRemaining = -1L
                    }
                    continue
                }

                val payloadStart = bufPos + headerLen
                when (id) {
                    EbmlCodec.ID_CLUSTER_TIMESTAMP -> {
                        currentClusterTs = EbmlCodec.readUInt(buffer, payloadStart, dataSize.toInt())
                        advanceBuffer(totalElemSize)
                    }
                    EbmlCodec.ID_SIMPLE_BLOCK -> {
                        val parsed = parseBlockHeader(buffer, payloadStart, dataSize.toInt())
                        if (parsed != null && acceptTrack(parsed.trackNumber)) {
                            val raw = buffer.copyOfRange(bufPos, bufPos + totalElemSize)
                            val relOffset = headerLen + parsed.relTsOffset
                            advanceBuffer(totalElemSize)
                            return BlockItem(currentClusterTs + parsed.relTs, raw, relOffset)
                        }
                        advanceBuffer(totalElemSize)
                    }
                    EbmlCodec.ID_BLOCK_GROUP -> {
                        val inner = findBlockInsideGroup(buffer, payloadStart, payloadStart + dataSize.toInt())
                        if (inner != null && acceptTrack(inner.trackNumber)) {
                            val raw = buffer.copyOfRange(bufPos, bufPos + totalElemSize)
                            val relOffset = inner.relTsOffsetInBuf - (payloadStart - headerLen)
                            advanceBuffer(totalElemSize)
                            return BlockItem(currentClusterTs + inner.relTs, raw, relOffset)
                        }
                        advanceBuffer(totalElemSize)
                    }
                    else -> {
                        advanceBuffer(totalElemSize)
                    }
                }
            }
            return null
        }

        private fun ensureBytes(needed: Int): Boolean {
            if (bufEnd - bufPos >= needed) return true
            val span = spans.getOrNull(spanIdx) ?: return false
            val remaining = bufEnd - bufPos
            val targetSize = maxOf(STREAM_READ_BYTES, needed)
            val newBuf = if (remaining > 0 && bufPos + targetSize <= buffer.size) {
                buffer
            } else {
                val next = ByteArray(maxOf(STREAM_READ_BYTES, needed))
                if (remaining > 0) {
                    buffer.copyInto(next, 0, bufPos, bufEnd)
                }
                bufPos = 0
                bufEnd = remaining
                next
            }
            buffer = newBuf
            while (bufEnd - bufPos < needed && filePos < span.endPos && !source.isCancelled()) {
                val toRead = minOf(newBuf.size - bufEnd, (span.endPos - filePos).coerceAtMost(STREAM_READ_BYTES.toLong()).toInt())
                if (toRead <= 0) break
                val chunk = source.readAt(filePos, toRead) ?: return false
                if (chunk.isEmpty()) break
                val copyLen = minOf(chunk.size, newBuf.size - bufEnd)
                chunk.copyInto(newBuf, bufEnd, 0, copyLen)
                bufEnd += copyLen
                filePos += copyLen.toLong()
            }
            return bufEnd - bufPos >= needed
        }

        private fun advanceBuffer(count: Int) {
            bufPos = minOf(bufPos + count, bufEnd)
            if (clusterRemaining > 0L) {
                clusterRemaining = (clusterRemaining - count.toLong()).coerceAtLeast(0L)
            }
        }
    }

    private data class ParsedBlock(val trackNumber: Int, val relTs: Int, val relTsOffset: Int)
    private data class GroupBlock(val trackNumber: Int, val relTs: Int, val relTsOffsetInBuf: Int)

    companion object {
        const val CUE_BASE: Long = 64L * 1024L * 1024L * 1024L // 64 GiB
        const val CUE_STRIDE: Long = 64L * 1024L * 1024L       // 64 MiB
        private const val MAX_REL_TS: Long = 30_000L
        private const val PROBE_CLUSTER_BYTES: Int = 256 * 1024
        private const val STREAM_READ_BYTES: Int = 256 * 1024
        private const val MAX_BLOCK_BYTES: Int = 16 * 1024 * 1024
        private const val CUES_MAX_READ_BYTES: Int = 4 * 1024 * 1024
        private val EMPTY_BYTES = ByteArray(0)

        /**
         * Inspects [initialProbeBytes] and returns a [MatroskaInterleavingAdapter] ONLY when the
         * source is a non-interleaved Matroska/WebM file with video track, audio track(s), and Cues.
         * Returns `null` immediately on non-MKV files or properly interleaved MKVs.
         */
        fun tryCreate(
            source: SeekableMediaByteSource,
            initialProbeBytes: ByteArray
        ): MatroskaInterleavingAdapter? {
            if (source.isCancelled() || initialProbeBytes.size < 32) return null
            val ebmlId = EbmlCodec.readId(initialProbeBytes, 0) ?: return null
            if (ebmlId.value != EbmlCodec.ID_EBML) return null
            val ebmlSize = EbmlCodec.readSize(initialProbeBytes, ebmlId.nextPos) ?: return null
            if (ebmlSize.value < 0L) return null
            val ebmlEnd = ebmlSize.nextPos + ebmlSize.value.toInt()
            if (ebmlEnd > initialProbeBytes.size) return null

            val docType = parseDocType(initialProbeBytes, ebmlSize.nextPos, ebmlEnd)
            if (docType != "matroska" && docType != "webm") return null

            val segId = EbmlCodec.readId(initialProbeBytes, ebmlEnd) ?: return null
            if (segId.value != EbmlCodec.ID_SEGMENT) return null
            val segSize = EbmlCodec.readSize(initialProbeBytes, segId.nextPos) ?: return null
            val segDataOffset = segSize.nextPos.toLong()

            val headerScan = parseTopLevelHeader(initialProbeBytes, segSize.nextPos, segDataOffset, source)
                ?: return null
            if (headerScan.videoTracks.isEmpty() || headerScan.audioTracks.isEmpty()) return null
            val cuesPos = headerScan.cuesPos ?: return null

            val cuesAbs = segDataOffset + cuesPos
            if (cuesAbs < 0L || cuesAbs >= source.totalLength) return null
            val cuesReadLen = minOf(CUES_MAX_READ_BYTES.toLong(), source.totalLength - cuesAbs).toInt()
            val cuesBuf = source.probeAt(cuesAbs, cuesReadLen) ?: return null
            val allCues = parseCues(cuesBuf)
            val videoTrack = headerScan.videoTracks.first()
            val videoCues = allCues.filter { it.track == videoTrack }.map { CuePoint(it.timeUnits, it.clusterPos) }
            if (videoCues.size < 2) return null

            // Probe 2 video cue clusters (~25% and ~50%, never Cluster 0). If both contain audio blocks, passthrough.
            val probeIndices = listOf(
                (videoCues.size / 4).coerceAtLeast(1),
                (videoCues.size / 2).coerceAtLeast(1)
            ).distinct()
            var allHaveAudio = true
            for (idx in probeIndices) {
                val cue = videoCues[idx]
                val absPos = segDataOffset + cue.clusterPos
                val probe = source.probeAt(absPos, PROBE_CLUSTER_BYTES) ?: return null
                if (!clusterContainsAudio(probe, headerScan.audioTracks)) {
                    allHaveAudio = false
                }
            }
            if (allHaveAudio) return null

            val durationUnits = headerScan.durationUnits
            val audioSpans = discoverAudioSpans(
                source = source,
                segDataOffset = segDataOffset,
                cuesAbs = cuesAbs,
                videoCues = videoCues,
                audioTracks = headerScan.audioTracks,
                durationUnits = durationUnits
            )
            if (audioSpans.isEmpty()) return null

            val headerBytes = buildSyntheticHeader(
                docType = docType,
                infoRaw = headerScan.infoRaw,
                tracksRaw = headerScan.tracksRaw,
                videoTrack = videoTrack,
                audioTracks = headerScan.audioTracks,
                cues = videoCues
            )
            return MatroskaInterleavingAdapter(
                source = source,
                headerBytes = headerBytes,
                segmentDataOffset = segDataOffset,
                timestampScale = headerScan.timestampScale,
                audioTracks = headerScan.audioTracks,
                cues = videoCues,
                audioSpans = audioSpans
            )
        }

        private fun parseDocType(buf: ByteArray, start: Int, end: Int): String {
            var p = start
            while (p < end) {
                val id = EbmlCodec.readId(buf, p, end) ?: break
                val sz = EbmlCodec.readSize(buf, id.nextPos, end) ?: break
                if (sz.value < 0L) break
                val next = sz.nextPos + sz.value.toInt()
                if (next > end) break
                if (id.value == EbmlCodec.ID_DOC_TYPE) {
                    return EbmlCodec.readAscii(buf, sz.nextPos, sz.value.toInt()).lowercase()
                }
                p = next
            }
            return ""
        }

        private data class HeaderScanResult(
            val infoRaw: ByteArray,
            val tracksRaw: ByteArray,
            val timestampScale: Long,
            val durationUnits: Long,
            val videoTracks: List<Int>,
            val audioTracks: Set<Int>,
            val cuesPos: Long?
        )

        private fun parseTopLevelHeader(
            buf: ByteArray,
            startOffset: Int,
            segDataOffset: Long,
            source: SeekableMediaByteSource
        ): HeaderScanResult? {
            var p = startOffset
            var infoRaw: ByteArray? = null
            var tracksRaw: ByteArray? = null
            var timestampScale = 1_000_000L
            var durationUnits = 0L
            val videoTracks = ArrayList<Int>()
            val audioTracks = LinkedHashSet<Int>()
            var cuesPos: Long? = null

            while (p < buf.size) {
                val id = EbmlCodec.readId(buf, p) ?: break
                val sz = EbmlCodec.readSize(buf, id.nextPos) ?: break
                if (id.value == EbmlCodec.ID_CLUSTER) break
                if (sz.value < 0L) break
                val elemEnd = sz.nextPos + sz.value.toInt()
                if (elemEnd > buf.size) break

                when (id.value) {
                    EbmlCodec.ID_SEEK_HEAD -> {
                        val found = parseSeekHeadCuesPos(buf, sz.nextPos, elemEnd)
                        if (found != null) cuesPos = found
                    }
                    EbmlCodec.ID_INFO -> {
                        infoRaw = buf.copyOfRange(p, elemEnd)
                        val infoMeta = parseInfo(buf, sz.nextPos, elemEnd)
                        timestampScale = infoMeta.first
                        durationUnits = infoMeta.second
                    }
                    EbmlCodec.ID_TRACKS -> {
                        tracksRaw = buf.copyOfRange(p, elemEnd)
                        parseTracks(buf, sz.nextPos, elemEnd, videoTracks, audioTracks)
                    }
                    EbmlCodec.ID_CUES -> {
                        cuesPos = p.toLong() - segDataOffset
                    }
                }
                p = elemEnd
            }

            if (infoRaw == null || tracksRaw == null) return null
            if (cuesPos == null && source.totalLength > 0L) return null
            return HeaderScanResult(
                infoRaw = infoRaw,
                tracksRaw = tracksRaw,
                timestampScale = timestampScale,
                durationUnits = durationUnits,
                videoTracks = videoTracks,
                audioTracks = audioTracks,
                cuesPos = cuesPos
            )
        }

        private fun parseSeekHeadCuesPos(buf: ByteArray, start: Int, end: Int): Long? {
            var p = start
            while (p < end) {
                val id = EbmlCodec.readId(buf, p, end) ?: break
                val sz = EbmlCodec.readSize(buf, id.nextPos, end) ?: break
                if (sz.value < 0L) break
                val next = sz.nextPos + sz.value.toInt()
                if (next > end) break
                if (id.value == EbmlCodec.ID_SEEK) {
                    var sp = sz.nextPos
                    var seekId = 0L
                    var seekPos = -1L
                    while (sp < next) {
                        val sid = EbmlCodec.readId(buf, sp, next) ?: break
                        val ssz = EbmlCodec.readSize(buf, sid.nextPos, next) ?: break
                        if (ssz.value < 0L) break
                        val snext = ssz.nextPos + ssz.value.toInt()
                        if (snext > next) break
                        when (sid.value) {
                            EbmlCodec.ID_SEEK_ID -> seekId = EbmlCodec.readUInt(buf, ssz.nextPos, ssz.value.toInt())
                            EbmlCodec.ID_SEEK_POSITION -> seekPos = EbmlCodec.readUInt(buf, ssz.nextPos, ssz.value.toInt())
                        }
                        sp = snext
                    }
                    if (seekId == EbmlCodec.ID_CUES && seekPos >= 0L) return seekPos
                }
                p = next
            }
            return null
        }

        private fun parseInfo(buf: ByteArray, start: Int, end: Int): Pair<Long, Long> {
            var scale = 1_000_000L
            var duration = 0.0
            var p = start
            while (p < end) {
                val id = EbmlCodec.readId(buf, p, end) ?: break
                val sz = EbmlCodec.readSize(buf, id.nextPos, end) ?: break
                if (sz.value < 0L) break
                val next = sz.nextPos + sz.value.toInt()
                if (next > end) break
                when (id.value) {
                    EbmlCodec.ID_TIMESTAMP_SCALE -> scale = EbmlCodec.readUInt(buf, sz.nextPos, sz.value.toInt()).coerceAtLeast(1L)
                    EbmlCodec.ID_DURATION -> duration = EbmlCodec.readFloat(buf, sz.nextPos, sz.value.toInt())
                }
                p = next
            }
            return scale to duration.toLong().coerceAtLeast(0L)
        }

        private fun parseTracks(
            buf: ByteArray,
            start: Int,
            end: Int,
            videoOut: MutableList<Int>,
            audioOut: MutableSet<Int>
        ) {
            var p = start
            while (p < end) {
                val id = EbmlCodec.readId(buf, p, end) ?: break
                val sz = EbmlCodec.readSize(buf, id.nextPos, end) ?: break
                if (sz.value < 0L) break
                val next = sz.nextPos + sz.value.toInt()
                if (next > end) break
                if (id.value == EbmlCodec.ID_TRACK_ENTRY) {
                    var tp = sz.nextPos
                    var num = -1
                    var type = -1
                    while (tp < next) {
                        val tid = EbmlCodec.readId(buf, tp, next) ?: break
                        val tsz = EbmlCodec.readSize(buf, tid.nextPos, next) ?: break
                        if (tsz.value < 0L) break
                        val tnext = tsz.nextPos + tsz.value.toInt()
                        if (tnext > next) break
                        when (tid.value) {
                            EbmlCodec.ID_TRACK_NUMBER -> num = EbmlCodec.readUInt(buf, tsz.nextPos, tsz.value.toInt()).toInt()
                            EbmlCodec.ID_TRACK_TYPE -> type = EbmlCodec.readUInt(buf, tsz.nextPos, tsz.value.toInt()).toInt()
                        }
                        tp = tnext
                    }
                    if (num >= 0) {
                        when (type) {
                            EbmlCodec.TRACK_TYPE_VIDEO -> videoOut.add(num)
                            EbmlCodec.TRACK_TYPE_AUDIO -> audioOut.add(num)
                        }
                    }
                }
                p = next
            }
        }

        private data class RawCueEntry(val timeUnits: Long, val track: Int, val clusterPos: Long)

        private fun parseCues(buf: ByteArray): List<RawCueEntry> {
            val out = ArrayList<RawCueEntry>()
            val id = EbmlCodec.readId(buf, 0) ?: return out
            if (id.value != EbmlCodec.ID_CUES) return out
            val sz = EbmlCodec.readSize(buf, id.nextPos) ?: return out
            val end = if (sz.value < 0L) buf.size else minOf(buf.size, sz.nextPos + sz.value.toInt())
            var p = sz.nextPos
            while (p < end) {
                val cid = EbmlCodec.readId(buf, p, end) ?: break
                val csz = EbmlCodec.readSize(buf, cid.nextPos, end) ?: break
                if (csz.value < 0L) break
                val cnext = csz.nextPos + csz.value.toInt()
                if (cnext > end) break
                if (cid.value == EbmlCodec.ID_CUE_POINT) {
                    var cp = csz.nextPos
                    var time = 0L
                    while (cp < cnext) {
                        val pid = EbmlCodec.readId(buf, cp, cnext) ?: break
                        val psz = EbmlCodec.readSize(buf, pid.nextPos, cnext) ?: break
                        if (psz.value < 0L) break
                        val pnext = psz.nextPos + psz.value.toInt()
                        if (pnext > cnext) break
                        when (pid.value) {
                            EbmlCodec.ID_CUE_TIME -> time = EbmlCodec.readUInt(buf, psz.nextPos, psz.value.toInt())
                            EbmlCodec.ID_CUE_TRACK_POSITIONS -> {
                                var tp = psz.nextPos
                                var track = -1
                                var pos = -1L
                                while (tp < pnext) {
                                    val tid = EbmlCodec.readId(buf, tp, pnext) ?: break
                                    val tsz = EbmlCodec.readSize(buf, tid.nextPos, pnext) ?: break
                                    if (tsz.value < 0L) break
                                    val tnext = tsz.nextPos + tsz.value.toInt()
                                    if (tnext > pnext) break
                                    when (tid.value) {
                                        EbmlCodec.ID_CUE_TRACK -> track = EbmlCodec.readUInt(buf, tsz.nextPos, tsz.value.toInt()).toInt()
                                        EbmlCodec.ID_CUE_CLUSTER_POSITION -> pos = EbmlCodec.readUInt(buf, tsz.nextPos, tsz.value.toInt())
                                    }
                                    tp = tnext
                                }
                                if (track >= 0 && pos >= 0L) {
                                    out.add(RawCueEntry(time, track, pos))
                                }
                            }
                        }
                        cp = pnext
                    }
                }
                p = cnext
            }
            return out
        }

        private fun clusterContainsAudio(buf: ByteArray, audioTracks: Set<Int>): Boolean {
            var p = 0
            val cid = EbmlCodec.readId(buf, p) ?: return false
            if (cid.value != EbmlCodec.ID_CLUSTER) return false
            val csz = EbmlCodec.readSize(buf, cid.nextPos) ?: return false
            p = csz.nextPos
            while (p < buf.size) {
                val id = EbmlCodec.readId(buf, p) ?: break
                val sz = EbmlCodec.readSize(buf, id.nextPos) ?: break
                if (id.value == EbmlCodec.ID_CLUSTER) break
                if (sz.value < 0L) break
                val next = sz.nextPos + sz.value.toInt()
                if (id.value == EbmlCodec.ID_SIMPLE_BLOCK && sz.nextPos < buf.size) {
                    val track = EbmlCodec.readSize(buf, sz.nextPos)?.value?.toInt()
                    if (track != null && track in audioTracks) return true
                } else if (id.value == EbmlCodec.ID_BLOCK_GROUP && next <= buf.size) {
                    val inner = findBlockInsideGroup(buf, sz.nextPos, next)
                    if (inner != null && inner.trackNumber in audioTracks) return true
                }
                if (next > buf.size) break
                p = next
            }
            return false
        }

        private data class GapCandidate(val start: Long, val end: Long)

        private fun discoverAudioSpans(
            source: SeekableMediaByteSource,
            segDataOffset: Long,
            cuesAbs: Long,
            videoCues: List<CuePoint>,
            audioTracks: Set<Int>,
            durationUnits: Long
        ): List<AudioSpan> {
            val candidates = ArrayList<GapCandidate>()
            for (i in 0 until videoCues.lastIndex) {
                val s = segDataOffset + videoCues[i].clusterPos
                val e = segDataOffset + videoCues[i + 1].clusterPos
                if (e - s > 16L) {
                    candidates.add(GapCandidate(s, e))
                }
            }
            val lastStart = segDataOffset + videoCues.last().clusterPos
            if (cuesAbs > lastStart) {
                candidates.add(GapCandidate(lastStart, cuesAbs))
            }
            candidates.sortByDescending { it.end - it.start }

            val targetCoverage = if (durationUnits > 0L) (durationUnits * 9L) / 10L else Long.MAX_VALUE
            var covered = 0L
            val found = ArrayList<AudioSpan>()
            var scannedGaps = 0
            for (gap in candidates) {
                if (source.isCancelled() || scannedGaps >= 24) break
                scannedGaps++
                val mid = gap.start + (gap.end - gap.start) / 2L
                val probe = source.probeAt(mid, PROBE_CLUSTER_BYTES) ?: continue
                val hit = findFirstAudioClusterInBuffer(probe, mid, audioTracks) ?: continue
                val endHit = findLastClusterTimestampNear(source, gap.end, gap.start, audioTracks)
                val firstHit = run {
                    // O(1) skip past the starting video cluster if its EBML size is known.
                    val startHdr = source.probeAt(gap.start, 32)
                    var afterVideo = gap.start
                    if (startHdr != null) {
                        val cid = EbmlCodec.readId(startHdr, 0)
                        if (cid != null && cid.value == EbmlCodec.ID_CLUSTER) {
                            val csz = EbmlCodec.readSize(startHdr, cid.nextPos)
                            if (csz != null && csz.value >= 0L) {
                                val nextPos = gap.start + csz.nextPos.toLong() + csz.value
                                if (nextPos in (gap.start + 1L) until gap.end) {
                                    afterVideo = nextPos
                                }
                            }
                        }
                    }
                    val directProbe = findNextClusterTimestamp(source, afterVideo, gap.end, audioTracks)
                    if (directProbe != null && directProbe.fileOffset <= hit.fileOffset) {
                        directProbe
                    } else {
                        findFirstAudioClusterForward(source, afterVideo, hit.fileOffset, audioTracks) ?: hit
                    }
                }
                val lastTs = maxOf(firstHit.timestamp, hit.timestamp, endHit ?: firstHit.timestamp)
                found.add(AudioSpan(firstHit.fileOffset, gap.end, firstHit.timestamp, lastTs))
                covered += (lastTs - firstHit.timestamp).coerceAtLeast(0L)
                if (covered >= targetCoverage) break
            }
            found.sortBy { it.firstTimeUnits }
            return found
        }

        private fun findFirstAudioClusterInBuffer(
            buf: ByteArray,
            baseOffset: Long,
            audioTracks: Set<Int>
        ): ClusterTimestampHit? {
            var i = 0
            val limit = buf.size - 16
            while (i < limit) {
                if (buf[i] == 0x1F.toByte() &&
                    buf[i + 1] == 0x43.toByte() &&
                    buf[i + 2] == 0xB6.toByte() &&
                    buf[i + 3] == 0x75.toByte()
                ) {
                    val slice = buf.copyOfRange(i, buf.size)
                    if (clusterContainsAudio(slice, audioTracks)) {
                        val ts = readClusterTimestamp(slice) ?: 0L
                        return ClusterTimestampHit(baseOffset + i.toLong(), ts)
                    }
                    i += 4
                } else {
                    i++
                }
            }
            return null
        }

        private fun findFirstAudioClusterForward(
            source: SeekableMediaByteSource,
            start: Long,
            end: Long,
            audioTracks: Set<Int>
        ): ClusterTimestampHit? {
            var pos = start
            var probes = 0
            while (pos < end && probes < 16 && !source.isCancelled()) {
                probes++
                val len = minOf(PROBE_CLUSTER_BYTES.toLong(), end - pos).toInt()
                val buf = source.probeAt(pos, len) ?: return null
                val hit = findFirstAudioClusterInBuffer(buf, pos, audioTracks)
                if (hit != null) return hit
                pos += (len - 16).coerceAtLeast(1)
            }
            return null
        }

        private fun findLastClusterTimestampNear(
            source: SeekableMediaByteSource,
            end: Long,
            floor: Long,
            audioTracks: Set<Int>
        ): Long? {
            val readLen = minOf(PROBE_CLUSTER_BYTES.toLong(), end - floor).toInt()
            if (readLen <= 32) return null
            val start = end - readLen.toLong()
            val buf = source.probeAt(start, readLen) ?: return null
            var lastTs: Long? = null
            var i = 0
            while (i < buf.size - 16) {
                if (buf[i] == 0x1F.toByte() &&
                    buf[i + 1] == 0x43.toByte() &&
                    buf[i + 2] == 0xB6.toByte() &&
                    buf[i + 3] == 0x75.toByte()
                ) {
                    val slice = buf.copyOfRange(i, buf.size)
                    if (clusterContainsAudio(slice, audioTracks)) {
                        readClusterTimestamp(slice)?.let { lastTs = it }
                    }
                    i += 4
                } else {
                    i++
                }
            }
            return lastTs
        }

        private fun findNextClusterTimestamp(
            source: SeekableMediaByteSource,
            fromOffset: Long,
            endOffset: Long,
            audioTracks: Set<Int>
        ): ClusterTimestampHit? {
            val len = minOf(PROBE_CLUSTER_BYTES.toLong(), endOffset - fromOffset).toInt()
            if (len <= 16) return null
            val buf = source.probeAt(fromOffset, len) ?: return null
            return findFirstAudioClusterInBuffer(buf, fromOffset, audioTracks)
        }

        private fun readClusterTimestamp(buf: ByteArray): Long? {
            val cid = EbmlCodec.readId(buf, 0) ?: return null
            if (cid.value != EbmlCodec.ID_CLUSTER) return null
            val csz = EbmlCodec.readSize(buf, cid.nextPos) ?: return null
            var p = csz.nextPos
            while (p < buf.size) {
                val id = EbmlCodec.readId(buf, p) ?: break
                val sz = EbmlCodec.readSize(buf, id.nextPos) ?: break
                if (sz.value < 0L) break
                val next = sz.nextPos + sz.value.toInt()
                if (id.value == EbmlCodec.ID_CLUSTER_TIMESTAMP && next <= buf.size) {
                    return EbmlCodec.readUInt(buf, sz.nextPos, sz.value.toInt())
                }
                if (id.value == EbmlCodec.ID_SIMPLE_BLOCK || id.value == EbmlCodec.ID_BLOCK_GROUP) break
                if (next > buf.size) break
                p = next
            }
            return null
        }

        private fun parseBlockHeader(buf: ByteArray, start: Int, len: Int): ParsedBlock? {
            val end = start + len
            val trackRes = EbmlCodec.readSize(buf, start, end) ?: return null
            if (trackRes.nextPos + 2 > end) return null
            val relTs = EbmlCodec.readInt16Be(buf, trackRes.nextPos)
            return ParsedBlock(trackRes.value.toInt(), relTs, trackRes.nextPos - start)
        }

        private fun findBlockInsideGroup(buf: ByteArray, start: Int, end: Int): GroupBlock? {
            var p = start
            while (p < end) {
                val id = EbmlCodec.readId(buf, p, end) ?: break
                val sz = EbmlCodec.readSize(buf, id.nextPos, end) ?: break
                if (sz.value < 0L) break
                val next = sz.nextPos + sz.value.toInt()
                if (next > end) break
                if (id.value == EbmlCodec.ID_BLOCK) {
                    val parsed = parseBlockHeader(buf, sz.nextPos, sz.value.toInt()) ?: return null
                    return GroupBlock(parsed.trackNumber, parsed.relTs, sz.nextPos + parsed.relTsOffset)
                }
                p = next
            }
            return null
        }

        private fun buildSyntheticHeader(
            docType: String,
            infoRaw: ByteArray,
            tracksRaw: ByteArray,
            videoTrack: Int,
            audioTracks: Set<Int>,
            cues: List<CuePoint>
        ): ByteArray {
            val ebmlHeader = EbmlCodec.encodeElement(
                EbmlCodec.ID_EBML,
                EbmlCodec.encodeElement(EbmlCodec.ID_DOC_TYPE, docType.encodeToByteArray()) +
                    EbmlCodec.encodeUInt(EbmlCodec.ID_DOC_TYPE_VERSION, 4L) +
                    EbmlCodec.encodeUInt(EbmlCodec.ID_DOC_TYPE_READ_VERSION, 2L)
            )
            val segId = EbmlCodec.encodeId(EbmlCodec.ID_SEGMENT)
            val virtualSegDataOffset = (ebmlHeader.size + segId.size + EbmlCodec.UNKNOWN_SIZE_8.size).toLong()
            val cuesBody = ArrayList<Byte>(cues.size * 48)
            for (idx in cues.indices) {
                val virtualClusterPos = (CUE_BASE - virtualSegDataOffset) + idx.toLong() * CUE_STRIDE
                val positions = ArrayList<Byte>()
                val vidPos = EbmlCodec.encodeElement(
                    EbmlCodec.ID_CUE_TRACK_POSITIONS,
                    EbmlCodec.encodeUInt(EbmlCodec.ID_CUE_TRACK, videoTrack.toLong()) +
                        EbmlCodec.encodeUInt64BeElement(EbmlCodec.ID_CUE_CLUSTER_POSITION, virtualClusterPos)
                )
                for (b in vidPos) positions.add(b)
                for (audTrack in audioTracks) {
                    val audPos = EbmlCodec.encodeElement(
                        EbmlCodec.ID_CUE_TRACK_POSITIONS,
                        EbmlCodec.encodeUInt(EbmlCodec.ID_CUE_TRACK, audTrack.toLong()) +
                            EbmlCodec.encodeUInt64BeElement(EbmlCodec.ID_CUE_CLUSTER_POSITION, virtualClusterPos)
                    )
                    for (b in audPos) positions.add(b)
                }
                val cp = EbmlCodec.encodeElement(
                    EbmlCodec.ID_CUE_POINT,
                    EbmlCodec.encodeUInt(EbmlCodec.ID_CUE_TIME, cues[idx].timeUnits) + positions.toByteArray()
                )
                for (b in cp) cuesBody.add(b)
            }
            val cuesElem = EbmlCodec.encodeElement(EbmlCodec.ID_CUES, cuesBody.toByteArray())

            fun makeSeekEntry(id: Long, pos: Long): ByteArray = EbmlCodec.encodeElement(
                EbmlCodec.ID_SEEK,
                EbmlCodec.encodeElement(EbmlCodec.ID_SEEK_ID, EbmlCodec.encodeId(id)) +
                    EbmlCodec.encodeUInt64BeElement(EbmlCodec.ID_SEEK_POSITION, pos)
            )

            val dummySh = EbmlCodec.encodeElement(
                EbmlCodec.ID_SEEK_HEAD,
                makeSeekEntry(EbmlCodec.ID_INFO, 0L) +
                    makeSeekEntry(EbmlCodec.ID_TRACKS, 0L) +
                    makeSeekEntry(EbmlCodec.ID_CUES, 0L)
            )
            val infoPos = dummySh.size.toLong()
            val tracksPos = infoPos + infoRaw.size.toLong()
            val cuesPos = tracksPos + tracksRaw.size.toLong()
            val realSh = EbmlCodec.encodeElement(
                EbmlCodec.ID_SEEK_HEAD,
                makeSeekEntry(EbmlCodec.ID_INFO, infoPos) +
                    makeSeekEntry(EbmlCodec.ID_TRACKS, tracksPos) +
                    makeSeekEntry(EbmlCodec.ID_CUES, cuesPos)
            )
            return ebmlHeader + segId + EbmlCodec.UNKNOWN_SIZE_8 + realSh + infoRaw + tracksRaw + cuesElem
        }
    }
}
