package com.nexustools.genericui.ext.media.mkv

/**
 * Stateless, deterministic Matroska interleaver for non-interleaved and hybrid MKV/WebM files.
 *
 * Built on [MatroskaClusterIndex]:
 * - Preserves `Info`, `Tracks`, `Chapters`, `Tags`, and zero-copy `Attachments` (ASS/SSA fonts)
 *   verbatim with an exact fast-start `SeekHead` and separate per-track `CuePoint` entries.
 * - Uses real-sized contiguous Cue slots padded with RFC 8794 `EbmlVoid` (`0xEC`) elements so
 *   sequential playback and random seeks produce bit-for-bit identical bytes with zero 64 GiB
 *   virtual offset collisions.
 * - Returns `null` from [tryCreate] for non-MKV or properly interleaved files (zero overhead).
 */
class MatroskaInterleavingAdapter private constructor(
    private val source: SeekableMediaByteSource,
    private val index: MatroskaClusterIndex
) {
    /** Total real-sized virtual stream length covering header + all contiguous Cue slots. */
    val virtualLength: Long
        get() = index.totalStreamLength

    internal val indexForTest: MatroskaClusterIndex
        get() = index

    internal val discoveredAudioSpansForTest: List<MatroskaClusterIndex.AudioSpan>
        get() = index.audioSpans

    internal fun slotOffsetForTest(cueIndex: Int): Long = index.slots[cueIndex].slotOffset

    private var virtualPos: Long = 0L

    // 2-slot LRU cache (current + previous slot) to avoid re-materializing across sequential reads.
    private var slotCachePrimary: MaterializedSlot? = null
    private var slotCacheSecondary: MaterializedSlot? = null

    fun seek(offset: Long): Boolean {
        if (source.isCancelled() || offset < 0L || offset > virtualLength) return false
        virtualPos = offset
        return true
    }

    fun read(dst: ByteArray, dstOffset: Int, maxLen: Int): Int {
        if (source.isCancelled()) return -1
        if (maxLen <= 0) return 0
        if (virtualPos >= virtualLength) return 0
        val n = readAt(virtualPos, dst, dstOffset, maxLen)
        if (n > 0) {
            virtualPos += n.toLong()
        }
        return n
    }

    /**
     * Statelessly reads up to [maxLen] bytes at [offset] into [dst] starting at [dstOffset].
     * Output depends strictly on [offset], guaranteeing bit-for-bit parity between sequential
     * playback and random seeks.
     */
    fun readAt(offset: Long, dst: ByteArray, dstOffset: Int, maxLen: Int): Int {
        if (source.isCancelled()) return -1
        if (maxLen <= 0) return 0
        if (offset < 0L || offset >= virtualLength) return 0

        if (offset < index.headerTotalLength) {
            return readHeaderAt(offset, dst, dstOffset, maxLen)
        }

        val slot = index.findSlotForOffset(offset) ?: return 0
        val materialized = getOrMaterializeSlot(slot) ?: return -1
        val localOffset = offset - slot.slotOffset
        val slotEnd = slot.slotCapacity
        val maxFromSlot = minOf(maxLen.toLong(), slotEnd - localOffset).toInt()
        if (maxFromSlot <= 0) return 0

        val clustersEnd = materialized.clustersBytes.size.toLong()
        val voidHdrEnd = clustersEnd + materialized.voidHeader.size.toLong()

        var written = 0
        var cur = localOffset
        while (written < maxFromSlot) {
            val remaining = maxFromSlot - written
            when {
                cur < clustersEnd -> {
                    val srcPos = cur.toInt()
                    val toCopy = minOf(remaining, materialized.clustersBytes.size - srcPos)
                    materialized.clustersBytes.copyInto(
                        destination = dst,
                        destinationOffset = dstOffset + written,
                        startIndex = srcPos,
                        endIndex = srcPos + toCopy
                    )
                    written += toCopy
                    cur += toCopy.toLong()
                }
                cur < voidHdrEnd -> {
                    val srcPos = (cur - clustersEnd).toInt()
                    val toCopy = minOf(remaining, materialized.voidHeader.size - srcPos)
                    materialized.voidHeader.copyInto(
                        destination = dst,
                        destinationOffset = dstOffset + written,
                        startIndex = srcPos,
                        endIndex = srcPos + toCopy
                    )
                    written += toCopy
                    cur += toCopy.toLong()
                }
                else -> {
                    val toZero = minOf(remaining.toLong(), slotEnd - cur).toInt()
                    if (toZero <= 0) break
                    dst.fill(0.toByte(), dstOffset + written, dstOffset + written + toZero)
                    written += toZero
                    cur += toZero.toLong()
                }
            }
        }
        return written
    }

    private fun readHeaderAt(offset: Long, dst: ByteArray, dstOffset: Int, maxLen: Int): Int {
        val prefix = index.headerPrefixBytes
        val prefixLen = prefix.size.toLong()
        if (offset < prefixLen) {
            val srcPos = offset.toInt()
            val toCopy = minOf(maxLen, prefix.size - srcPos)
            prefix.copyInto(dst, destinationOffset = dstOffset, startIndex = srcPos, endIndex = srcPos + toCopy)
            return toCopy
        }

        // Zero-copy streaming for source-backed metadata (e.g., large Attachments / ASS fonts).
        for (region in index.headerSourceRegions) {
            val regionEnd = region.virtualOffset + region.length
            if (offset >= region.virtualOffset && offset < regionEnd) {
                val rel = offset - region.virtualOffset
                val toRead = minOf(maxLen.toLong(), region.length - rel).toInt()
                val bytes = source.readAt(region.sourceOffset + rel, toRead) ?: return -1
                if (bytes.isEmpty()) return 0
                val copyLen = minOf(toRead, bytes.size)
                bytes.copyInto(dst, destinationOffset = dstOffset, startIndex = 0, endIndex = copyLen)
                return copyLen
            }
        }
        return 0
    }

    private fun getOrMaterializeSlot(slot: MatroskaClusterIndex.CueSlot): MaterializedSlot? {
        slotCachePrimary?.let { if (it.slotIndex == slot.index) return it }
        slotCacheSecondary?.let {
            if (it.slotIndex == slot.index) {
                slotCacheSecondary = slotCachePrimary
                slotCachePrimary = it
                return it
            }
        }
        val built = materializeSlot(slot) ?: return null
        slotCacheSecondary = slotCachePrimary
        slotCachePrimary = built
        return built
    }

    private fun materializeSlot(slot: MatroskaClusterIndex.CueSlot): MaterializedSlot? {
        if (source.isCancelled()) return null
        val mainBlocks = ArrayList<BlockItem>(128)
        val oobBlocks = ArrayList<BlockItem>(128)
        val audioTracks = index.audioTracks
        val videoTracks = index.videoTracks

        // 1. Read main-timeline clusters in exact source decode order (DTS) — NEVER sort mainBlocks!
        for (ref in slot.mainClusters) {
            if (source.isCancelled()) return null
            if (!readClusterBlocksInto(
                    fileOffset = ref.fileOffset,
                    totalBytes = ref.totalBytes,
                    acceptBlock = { trackNum, absTs ->
                        trackNum !in audioTracks || !index.isCoveredByOutOfBandAudio(trackNum, absTs)
                    },
                    trackOrderOf = { trackNum ->
                        when (trackNum) {
                            in videoTracks -> 0
                            in audioTracks -> 1
                            else -> 2
                        }
                    },
                    out = mainBlocks
                )
            ) {
                return null
            }
        }

        // 2. Read out-of-band audio clusters overlapping [slot.startTimeUnits, slot.endTimeUnits).
        for (ref in slot.oobAudioClusters) {
            if (source.isCancelled()) return null
            if (!readClusterBlocksInto(
                    fileOffset = ref.fileOffset,
                    totalBytes = ref.totalBytes,
                    acceptBlock = { trackNum, absTs ->
                        if (trackNum !in audioTracks) return@readClusterBlocksInto false
                        if (slot.index == 0) {
                            absTs < slot.endTimeUnits
                        } else {
                            absTs >= slot.startTimeUnits && absTs < slot.endTimeUnits
                        }
                    },
                    trackOrderOf = { 1 },
                    out = oobBlocks
                )
            ) {
                return null
            }
        }

        // 3. Stably sort ONLY audio blocks (PTS == DTS), then do an order-preserving two-way merge
        // so video/subtitle blocks retain 100% exact decode order (DTS) for B-frame codecs (HEVC/H.264/AV1).
        oobBlocks.sortWith { a, b -> a.absTimeUnits.compareTo(b.absTimeUnits) }
        val merged = ArrayList<BlockItem>(mainBlocks.size + oobBlocks.size)
        var mi = 0
        var ai = 0
        while (mi < mainBlocks.size && ai < oobBlocks.size) {
            if (mainBlocks[mi].absTimeUnits <= oobBlocks[ai].absTimeUnits) {
                merged.add(mainBlocks[mi++])
            } else {
                merged.add(oobBlocks[ai++])
            }
        }
        while (mi < mainBlocks.size) merged.add(mainBlocks[mi++])
        while (ai < oobBlocks.size) merged.add(oobBlocks[ai++])

        // 4. Pack into ~1-second B-frame-safe Cluster elements, preserving full SimpleBlock/BlockGroup bytes.
        val maxClusterDurationUnits = maxOf(1L, 1_000_000_000L / index.timestampScale.coerceAtLeast(1L))
        var packed = packClusters(merged, maxClusterDurationUnits)
        if (packed.totalClustersBytes.toLong() > slot.slotCapacity && maxClusterDurationUnits < MAX_REL_TS) {
            packed = packClusters(merged, MAX_REL_TS)
        }

        val clusterBuffers = packed.clusterBuffers
        var totalClustersBytes = packed.totalClustersBytes

        // 5. Eliminate invalid 1-byte gap by expanding the last Cluster's EBML size VINT via RFC 8794 non-shortest encoding.
        var voidBytes = slot.slotCapacity - totalClustersBytes.toLong()
        if (voidBytes == 1L && clusterBuffers.isNotEmpty()) {
            val lastIdx = clusterBuffers.lastIndex
            val lastFrom = packed.lastClusterFrom
            val lastBaseTs = packed.lastClusterBaseTs
            val prevBytes = clusterBuffers[lastIdx]
            val cid = EbmlCodec.readId(prevBytes, 0, prevBytes.size)
            val csz = if (cid != null) EbmlCodec.readSize(prevBytes, cid.nextPos, prevBytes.size) else null
            if (cid != null && csz != null) {
                val shortestSizeWidth = csz.nextPos - cid.nextPos
                if (shortestSizeWidth < 8) {
                    val widened = encodeCluster(
                        baseTs = lastBaseTs,
                        blocks = merged,
                        from = lastFrom,
                        to = merged.size,
                        minSizeVintBytes = shortestSizeWidth + 1
                    )
                    totalClustersBytes = totalClustersBytes - prevBytes.size + widened.size
                    clusterBuffers[lastIdx] = widened
                    voidBytes = slot.slotCapacity - totalClustersBytes.toLong()
                }
            }
        }

        val clustersBytes = ByteArray(totalClustersBytes)
        var wp = 0
        for (c in clusterBuffers) {
            c.copyInto(clustersBytes, wp)
            wp += c.size
        }

        // 6. Pad slot tail with RFC 8794 EbmlVoid (0xEC) header + zero-allocation zero-fill.
        val voidHeader = when {
            voidBytes <= 1L -> EMPTY_BYTES
            else -> EbmlCodec.encodeVoidHeader(voidBytes)
        }
        return MaterializedSlot(
            slotIndex = slot.index,
            clustersBytes = clustersBytes,
            voidHeader = voidHeader,
            slotCapacity = slot.slotCapacity
        )
    }

    private data class PackedClusters(
        val clusterBuffers: ArrayList<ByteArray>,
        val totalClustersBytes: Int,
        val lastClusterFrom: Int,
        val lastClusterBaseTs: Long
    )

    private fun packClusters(merged: List<BlockItem>, targetClusterDurationUnits: Long): PackedClusters {
        val clusterBuffers = ArrayList<ByteArray>(16)
        var totalClustersBytes = 0
        var lastFrom = 0
        var lastBaseTs = 0L
        var i = 0
        while (i < merged.size) {
            var minTs = merged[i].absTimeUnits
            var maxTs = minTs
            var end = i + 1
            while (end < merged.size) {
                val ts = merged[end].absTimeUnits
                val candMin = minOf(minTs, ts)
                val candMax = maxOf(maxTs, ts)
                val candBase = candMin.coerceAtLeast(0L)
                val candSpan = candMax - candBase
                val minRel = candMin - candBase
                val fitsRelTs = candSpan <= MAX_REL_TS && minRel >= Short.MIN_VALUE.toLong()
                val inBFrameReorder = ts < maxTs
                if (!fitsRelTs) break
                if (!inBFrameReorder && (ts - candBase) > targetClusterDurationUnits) break
                minTs = candMin
                maxTs = candMax
                end++
            }
            val baseTs = minTs.coerceAtLeast(0L)
            val clusterBytes = encodeCluster(baseTs, merged, i, end, minSizeVintBytes = 1)
            clusterBuffers.add(clusterBytes)
            totalClustersBytes += clusterBytes.size
            lastFrom = i
            lastBaseTs = baseTs
            i = end
        }
        return PackedClusters(clusterBuffers, totalClustersBytes, lastFrom, lastBaseTs)
    }

    private fun readClusterBlocksInto(
        fileOffset: Long,
        totalBytes: Long,
        acceptBlock: (trackNum: Int, absTimeUnits: Long) -> Boolean,
        trackOrderOf: (trackNum: Int) -> Int,
        out: MutableList<BlockItem>
    ): Boolean {
        if (totalBytes <= 0L) return true
        val clusterEnd = fileOffset + totalBytes
        val buf = readExactRange(fileOffset, totalBytes.toInt()) ?: return false
        val cid = EbmlCodec.readId(buf, 0, buf.size) ?: return true
        if (cid.value != EbmlCodec.ID_CLUSTER) return true
        val csz = EbmlCodec.readSize(buf, cid.nextPos, buf.size) ?: return true
        val limit = if (csz.value >= 0L) minOf(buf.size.toLong(), csz.nextPos.toLong() + csz.value).toInt() else buf.size

        var clusterTs = 0L
        var p = csz.nextPos
        while (p < limit) {
            val idRes = EbmlCodec.readId(buf, p, limit) ?: break
            val szRes = EbmlCodec.readSize(buf, idRes.nextPos, limit) ?: break
            if (idRes.value == EbmlCodec.ID_CLUSTER) break
            if (szRes.value < 0L) break
            val elemEnd = szRes.nextPos + szRes.value.toInt()
            if (elemEnd > limit) break

            val id = idRes.value
            val payloadStart = szRes.nextPos
            val payloadLen = szRes.value.toInt()
            when (id) {
                EbmlCodec.ID_CLUSTER_TIMESTAMP -> {
                    clusterTs = EbmlCodec.readUInt(buf, payloadStart, payloadLen)
                }
                EbmlCodec.ID_SIMPLE_BLOCK -> {
                    val parsed = parseBlockHeader(buf, payloadStart, payloadLen)
                    if (parsed != null) {
                        val absTs = clusterTs + parsed.relTs
                        if (acceptBlock(parsed.trackNumber, absTs)) {
                            val raw = buf.copyOfRange(p, elemEnd)
                            val relOff = (payloadStart - p) + parsed.relTsOffset
                            out.add(BlockItem(absTs, raw, relOff, trackOrderOf(parsed.trackNumber)))
                        }
                    }
                }
                EbmlCodec.ID_BLOCK_GROUP -> {
                    val inner = findBlockInsideGroup(buf, payloadStart, elemEnd)
                    if (inner != null) {
                        val absTs = clusterTs + inner.relTs
                        if (acceptBlock(inner.trackNumber, absTs)) {
                            val raw = buf.copyOfRange(p, elemEnd)
                            val relOff = inner.relTsOffsetInBuf - p
                            out.add(BlockItem(absTs, raw, relOff, trackOrderOf(inner.trackNumber)))
                        }
                    }
                }
            }
            p = elemEnd
        }
        return fileOffset + buf.size.toLong() <= clusterEnd + 1L
    }

    private fun readExactRange(fileOffset: Long, length: Int): ByteArray? {
        if (length <= 0) return EMPTY_BYTES
        val out = ByteArray(length)
        var filled = 0
        while (filled < length && !source.isCancelled()) {
            val chunk = source.readAt(fileOffset + filled.toLong(), length - filled) ?: return null
            if (chunk.isEmpty()) break
            val copyLen = minOf(chunk.size, length - filled)
            chunk.copyInto(out, filled, 0, copyLen)
            filled += copyLen
        }
        if (source.isCancelled()) return null
        return if (filled == length) out else out.copyOf(filled)
    }

    private fun encodeCluster(
        baseTs: Long,
        blocks: List<BlockItem>,
        from: Int,
        to: Int,
        minSizeVintBytes: Int = 1
    ): ByteArray {
        val tsElem = EbmlCodec.encodeUInt(EbmlCodec.ID_CLUSTER_TIMESTAMP, baseTs)
        var bodyLen = tsElem.size
        for (idx in from until to) {
            bodyLen += blocks[idx].rawElement.size
        }
        val idBytes = EbmlCodec.encodeId(EbmlCodec.ID_CLUSTER)
        val sizeBytes = EbmlCodec.encodeSizeWithMinLength(bodyLen.toLong(), minSizeVintBytes)
        val out = ByteArray(idBytes.size + sizeBytes.size + bodyLen)
        var p = 0
        idBytes.copyInto(out, p); p += idBytes.size
        sizeBytes.copyInto(out, p); p += sizeBytes.size
        tsElem.copyInto(out, p); p += tsElem.size
        for (idx in from until to) {
            val item = blocks[idx]
            val delta = (item.absTimeUnits - baseTs).coerceIn(Short.MIN_VALUE.toLong(), Short.MAX_VALUE.toLong()).toInt()
            val elemStart = p
            item.rawElement.copyInto(out, p)
            if (item.relTsOffsetInElement >= 0 && item.relTsOffsetInElement + 2 <= item.rawElement.size) {
                EbmlCodec.writeInt16Be(out, elemStart + item.relTsOffsetInElement, delta)
            }
            p += item.rawElement.size
        }
        return out
    }

    private data class BlockItem(
        val absTimeUnits: Long,
        val rawElement: ByteArray,
        val relTsOffsetInElement: Int,
        val trackSortOrder: Int
    )

    private data class MaterializedSlot(
        val slotIndex: Int,
        val clustersBytes: ByteArray,
        val voidHeader: ByteArray,
        val slotCapacity: Long
    )

    private data class ParsedBlock(val trackNumber: Int, val relTs: Int, val relTsOffset: Int)
    private data class GroupBlock(val trackNumber: Int, val relTs: Int, val relTsOffsetInBuf: Int)

    companion object {
        private const val MAX_REL_TS: Long = 30_000L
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
            val index = MatroskaClusterIndex.tryBuild(source, initialProbeBytes) ?: return null
            return MatroskaInterleavingAdapter(source, index)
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
    }
}
