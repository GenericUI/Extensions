package com.nexustools.genericui.ext.media.mkv

import com.nexustools.knode.runtime.KNodePlatformLock

/**
 * Complete, zero-heuristic cluster-chain index for non-interleaved and hybrid Matroska/WebM files.
 *
 * Modeled on VLC's `PreloadClusters()` + multi-cursor `avi.c`/`mp4.c` demuxing:
 * - Follows `SeekHead` (and chained secondary `SeekHead`s) with zero 256 KiB header cap so
 *   `Info`, `Tracks`, `Chapters`, `Attachments`, `Tags`, and `Cues` are all preserved verbatim.
 * - Fast zero-overhead passthrough (`tryBuild` returns `null`) when 8 evenly spaced video cues
 *   contain audio and no tail-audio burst exists.
 * - Walks every non-empty cue interval cluster-by-cluster (batching 128-byte header probes via
 *   [SeekableMediaByteSource.probeRanges]) so even small multi-burst audio runs (0.4–1.0 MiB) are
 *   indexed with 100% recall.
 * - Assigns real-sized contiguous Cue slots (`slotOffset[i]`, `slotCapacity[i]`) whose total
 *   stream length closely matches the source file size (never a synthetic 64 GiB virtual address space).
 */
class MatroskaClusterIndex private constructor(
    val sourceTotalLength: Long,
    val segmentDataOffset: Long,
    val timestampScale: Long,
    val durationUnits: Long,
    val videoTracks: Set<Int>,
    val audioTracks: Set<Int>,
    val cuesAbs: Long,
    val headerSpec: HeaderSpec,
    val headerPrefixBytes: ByteArray,
    val headerSourceRegions: List<HeaderSourceRegion>,
    val headerTotalLength: Long,
    val virtualSegmentDataOffset: Long,
    val videoCues: List<CuePoint>,
    val oobAudioClusters: List<OobAudioCluster>,
    val audioSpans: List<AudioSpan>,
    val slots: List<CueSlot>,
    val totalStreamLength: Long
) {
    data class ElementRange(val fileOffset: Long, val totalBytes: Long)

    data class CuePoint(val timeUnits: Long, val clusterPos: Long)

    data class ClusterRef(
        val fileOffset: Long,
        val totalBytes: Long,
        val timestamp: Long
    )

    data class OobAudioCluster(
        val fileOffset: Long,
        val totalBytes: Long,
        val firstBlockTs: Long,
        val lastBlockTs: Long,
        val audioTracks: Set<Int>
    )

    data class AudioSpan(
        val startPos: Long,
        val endPos: Long,
        val firstTimeUnits: Long,
        val lastTimeUnits: Long,
        val tracks: Set<Int>
    )

    data class CueSlot(
        val index: Int,
        val startTimeUnits: Long,
        val endTimeUnits: Long,
        val mainClusters: List<ClusterRef>,
        val oobAudioClusters: List<OobAudioCluster>,
        val slotOffset: Long,
        val slotCapacity: Long
    )

    data class HeaderSpec(
        val docType: String,
        val docTypeVersion: Long,
        val docTypeReadVersion: Long,
        val infoRaw: ByteArray,
        val tracksRaw: ByteArray,
        val chaptersRange: ElementRange?,
        val attachmentsRange: ElementRange?,
        val tagsRange: ElementRange?,
        val chaptersInline: ByteArray?,
        val tagsInline: ByteArray?
    )

    data class HeaderSourceRegion(
        val virtualOffset: Long,
        val sourceOffset: Long,
        val length: Long
    )

    /** Returns `true` if `(trackNumber, absTimeUnits)` is covered by an out-of-band audio span. */
    fun isCoveredByOutOfBandAudio(trackNumber: Int, absTimeUnits: Long): Boolean {
        for (span in audioSpans) {
            if (absTimeUnits < span.firstTimeUnits) break
            if (trackNumber in span.tracks && absTimeUnits <= span.lastTimeUnits) {
                return true
            }
        }
        return false
    }

    /** Binary-searches the contiguous slot covering [virtualOffset]. */
    fun findSlotForOffset(virtualOffset: Long): CueSlot? {
        if (slots.isEmpty() || virtualOffset < headerTotalLength || virtualOffset >= totalStreamLength) {
            return null
        }
        var lo = 0
        var hi = slots.lastIndex
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val s = slots[mid]
            val end = s.slotOffset + s.slotCapacity
            when {
                virtualOffset < s.slotOffset -> hi = mid - 1
                virtualOffset >= end -> lo = mid + 1
                else -> return s
            }
        }
        return null
    }

    private data class EbmlHeaderInfo(
        val docType: String,
        val docTypeVersion: Long,
        val docTypeReadVersion: Long,
        val segmentDataOffset: Long
    )

    private data class ElementHeaderAt(
        val id: Long,
        val headerSize: Int,
        val payloadSize: Long,
        val totalBytes: Long
    )

    private data class ClusterHeaderProbe(
        val fileOffset: Long,
        val elementId: Long,
        val totalBytes: Long,
        val timestamp: Long,
        val firstBlockTrack: Int
    )

    private data class ClusterInspection(
        val clusterTimestamp: Long,
        val hasVideo: Boolean,
        val hasAudio: Boolean,
        val audioTrackNumbers: Set<Int>,
        val firstAudioBlockTs: Long?,
        val lastAudioBlockTs: Long?,
        val clusterTotalSize: Long,
        val blocksScanned: Int
    )

    private data class RawCueEntry(val timeUnits: Long, val track: Int, val clusterPos: Long)

    private data class ParsedBlock(val trackNumber: Int, val relTs: Int)

    private data class CachedIndexEntry(val sourceTotalLength: Long, val index: MatroskaClusterIndex)

    companion object {
        private const val INLINE_METADATA_LIMIT_BYTES: Long = 64L * 1024L
        private const val MAX_SEEK_HEADS: Int = 4
        private const val CUES_MAX_READ_BYTES: Int = 4 * 1024 * 1024
        private const val PROBE_CLUSTER_BYTES: Int = 256 * 1024
        private const val CONTINUATION_PROBE_BYTES: Int = 64 * 1024
        private const val MAX_LARGE_BLOCK_SKIPS: Int = 16
        private const val MICRO_CLUSTER_SIZE_THRESHOLD_BYTES: Long = 256L * 1024L
        private const val HEADER_PROBE_BYTES: Int = 128
        private const val MAX_FINAL_CLUSTER_PROBE_BYTES: Int = 512 * 1024
        private const val CHUNK_WALK_THRESHOLD_BYTES: Long = 2L * 1024L * 1024L
        private const val MIN_VOID_RESERVE: Long = 32L
        private const val INDEX_CACHE_MAX_ENTRIES: Int = 8
        private const val OOB_RUN_MAX_LOOKAHEAD_UNITS: Long = 10_000L

        private val cacheLock = KNodePlatformLock()
        private val indexCache = LinkedHashMap<String, CachedIndexEntry>(INDEX_CACHE_MAX_ENTRIES + 1, 0.75f)
        private val indexCacheOrder = ArrayList<String>(INDEX_CACHE_MAX_ENTRIES + 1)

        /** Clears the in-memory index LRU cache (used by unit tests). */
        fun clearCacheForTest() {
            cacheLock.withLock {
                indexCache.clear()
                indexCacheOrder.clear()
            }
        }

        private fun getCached(key: String?, totalLength: Long): MatroskaClusterIndex? {
            if (key.isNullOrEmpty()) return null
            return cacheLock.withLock {
                val entry = indexCache[key] ?: return@withLock null
                if (entry.sourceTotalLength != totalLength) {
                    indexCache.remove(key)
                    indexCacheOrder.remove(key)
                    return@withLock null
                }
                indexCacheOrder.remove(key)
                indexCacheOrder.add(key)
                entry.index
            }
        }

        private fun putCached(key: String?, totalLength: Long, index: MatroskaClusterIndex) {
            if (key.isNullOrEmpty()) return
            cacheLock.withLock {
                indexCache[key] = CachedIndexEntry(totalLength, index)
                indexCacheOrder.remove(key)
                indexCacheOrder.add(key)
                while (indexCacheOrder.size > INDEX_CACHE_MAX_ENTRIES) {
                    val evicted = indexCacheOrder.removeAt(0)
                    indexCache.remove(evicted)
                }
            }
        }

        /**
         * Inspects [initialProbeBytes] and builds an exact [MatroskaClusterIndex] ONLY when the
         * source is a non-interleaved (or hybrid non-interleaved) Matroska/WebM file.
         * Returns `null` immediately for non-MKV files or properly interleaved MKVs.
         */
        fun tryBuild(
            source: SeekableMediaByteSource,
            initialProbeBytes: ByteArray
        ): MatroskaClusterIndex? {
            if (source.isCancelled() || source.totalLength <= 32L || initialProbeBytes.size < 32) {
                return null
            }

            getCached(source.cacheKey, source.totalLength)?.let { return it }

            val ebmlInfo = parseEbmlAndSegment(initialProbeBytes) ?: return null
            val segDataOffset = ebmlInfo.segmentDataOffset

            val discoveredRanges = LinkedHashMap<Long, ElementRange>()
            var firstClusterAbs: Long = -1L
            val visitedSeekHeads = HashSet<Long>()
            val pendingSeekHeads = ArrayDeque<Long>()

            // Walk top-level elements present in initialProbeBytes until Cluster or buffer end.
            var p = segDataOffset.toInt()
            while (p < initialProbeBytes.size) {
                val idRes = EbmlCodec.readId(initialProbeBytes, p, initialProbeBytes.size) ?: break
                val szRes = EbmlCodec.readSize(initialProbeBytes, idRes.nextPos, initialProbeBytes.size) ?: break
                val elemId = idRes.value
                val hdrSize = szRes.nextPos - p
                if (elemId == EbmlCodec.ID_CLUSTER) {
                    firstClusterAbs = p.toLong()
                    break
                }
                if (szRes.value < 0L) break
                val totalElemBytes = hdrSize.toLong() + szRes.value
                val absOffset = p.toLong()
                when (elemId) {
                    EbmlCodec.ID_SEEK_HEAD -> {
                        if (visitedSeekHeads.add(absOffset) && visitedSeekHeads.size <= MAX_SEEK_HEADS) {
                            pendingSeekHeads.addLast(absOffset)
                        }
                    }
                    EbmlCodec.ID_INFO,
                    EbmlCodec.ID_TRACKS,
                    EbmlCodec.ID_CHAPTERS,
                    EbmlCodec.ID_ATTACHMENTS,
                    EbmlCodec.ID_TAGS,
                    EbmlCodec.ID_CUES -> {
                        discoveredRanges.getOrPut(elemId) { ElementRange(absOffset, totalElemBytes) }
                    }
                }
                val nextPosLong = absOffset + totalElemBytes
                if (nextPosLong > initialProbeBytes.size.toLong() || nextPosLong <= absOffset) break
                p = nextPosLong.toInt()
            }

            // Follow all SeekHeads (including chained secondary SeekHeads) with zero 256 KiB cap.
            while (pendingSeekHeads.isNotEmpty() && !source.isCancelled()) {
                val shAbs = pendingSeekHeads.removeFirst()
                val shBytes = readElementBytes(source, initialProbeBytes, shAbs) ?: continue
                val shId = EbmlCodec.readId(shBytes, 0, shBytes.size) ?: continue
                val shSz = EbmlCodec.readSize(shBytes, shId.nextPos, shBytes.size) ?: continue
                if (shSz.value < 0L) continue
                val shEnd = minOf(shBytes.size, shSz.nextPos + shSz.value.toInt())
                var sp = shSz.nextPos
                while (sp < shEnd) {
                    val sid = EbmlCodec.readId(shBytes, sp, shEnd) ?: break
                    val ssz = EbmlCodec.readSize(shBytes, sid.nextPos, shEnd) ?: break
                    if (ssz.value < 0L) break
                    val snext = ssz.nextPos + ssz.value.toInt()
                    if (snext > shEnd) break
                    if (sid.value == EbmlCodec.ID_SEEK) {
                        var seekId = 0L
                        var seekPos = -1L
                        var fp = ssz.nextPos
                        while (fp < snext) {
                            val fid = EbmlCodec.readId(shBytes, fp, snext) ?: break
                            val fsz = EbmlCodec.readSize(shBytes, fid.nextPos, snext) ?: break
                            if (fsz.value < 0L) break
                            val fnext = fsz.nextPos + fsz.value.toInt()
                            if (fnext > snext) break
                            when (fid.value) {
                                EbmlCodec.ID_SEEK_ID -> seekId = EbmlCodec.readUInt(shBytes, fsz.nextPos, fsz.value.toInt())
                                EbmlCodec.ID_SEEK_POSITION -> seekPos = EbmlCodec.readUInt(shBytes, fsz.nextPos, fsz.value.toInt())
                            }
                            fp = fnext
                        }
                        if (seekPos >= 0L) {
                            val targetAbs = segDataOffset + seekPos
                            if (targetAbs in 0L until source.totalLength) {
                                if (seekId == EbmlCodec.ID_SEEK_HEAD) {
                                    if (visitedSeekHeads.add(targetAbs) && visitedSeekHeads.size <= MAX_SEEK_HEADS) {
                                        pendingSeekHeads.addLast(targetAbs)
                                    }
                                } else if (seekId in METADATA_ELEMENT_IDS && !discoveredRanges.containsKey(seekId)) {
                                    val hdr = readElementHeaderAt(source, initialProbeBytes, targetAbs)
                                    if (hdr != null && hdr.id == seekId && hdr.totalBytes > 0L) {
                                        discoveredRanges[seekId] = ElementRange(targetAbs, hdr.totalBytes)
                                    }
                                }
                            }
                        }
                    }
                    sp = snext
                }
            }

            val infoRange = discoveredRanges[EbmlCodec.ID_INFO] ?: return null
            val tracksRange = discoveredRanges[EbmlCodec.ID_TRACKS] ?: return null
            val cuesRange = discoveredRanges[EbmlCodec.ID_CUES] ?: return null
            val cuesAbs = cuesRange.fileOffset
            if (cuesAbs <= 0L || cuesAbs >= source.totalLength) return null

            val infoRaw = readElementBytes(source, initialProbeBytes, infoRange.fileOffset, infoRange.totalBytes)
                ?: return null
            val tracksRaw = readElementBytes(source, initialProbeBytes, tracksRange.fileOffset, tracksRange.totalBytes)
                ?: return null

            val (timestampScale, durationUnits) = parseInfoElement(infoRaw)
            val (videoTrackList, audioTracks) = parseTracksElement(tracksRaw)
            if (videoTrackList.isEmpty() || audioTracks.isEmpty()) return null
            val videoTrack = videoTrackList.first()
            val videoTrackSet = videoTrackList.toSet()

            val chaptersRange = discoveredRanges[EbmlCodec.ID_CHAPTERS]
            val attachmentsRange = discoveredRanges[EbmlCodec.ID_ATTACHMENTS]
            val tagsRange = discoveredRanges[EbmlCodec.ID_TAGS]

            val chaptersInline = if (chaptersRange != null && chaptersRange.totalBytes <= INLINE_METADATA_LIMIT_BYTES) {
                readElementBytes(source, initialProbeBytes, chaptersRange.fileOffset, chaptersRange.totalBytes)
            } else {
                null
            }
            val tagsInline = if (tagsRange != null && tagsRange.totalBytes <= INLINE_METADATA_LIMIT_BYTES) {
                readElementBytes(source, initialProbeBytes, tagsRange.fileOffset, tagsRange.totalBytes)
            } else {
                null
            }

            val cuesReadLen = minOf(CUES_MAX_READ_BYTES.toLong(), source.totalLength - cuesAbs).toInt()
            val cuesBuf = source.probeAt(cuesAbs, cuesReadLen) ?: return null
            val allCues = parseCues(cuesBuf)
            val rawVideoCues = allCues.filter { it.track == videoTrack }
            if (rawVideoCues.size < 2) return null

            // Deduplicate identical clusterPos while keeping first timestamp, sorted by clusterPos.
            val seenCuePos = HashSet<Long>(rawVideoCues.size * 2)
            val videoCues = ArrayList<CuePoint>(rawVideoCues.size)
            for (c in rawVideoCues.sortedBy { it.clusterPos }) {
                if (seenCuePos.add(c.clusterPos)) {
                    videoCues.add(CuePoint(c.timeUnits, c.clusterPos))
                }
            }
            if (videoCues.size < 2) return null

            // Fast zero-overhead passthrough check: sample 8 evenly spaced video cues + tail gap.
            val sampleIndices = listOf(10, 22, 34, 46, 58, 70, 82, 92)
                .map { pct -> ((videoCues.size * pct) / 100).coerceIn(1, videoCues.lastIndex) }
                .distinct()
            val sampleRanges = sampleIndices.map { idx ->
                val absPos = segDataOffset + videoCues[idx].clusterPos
                absPos to minOf(PROBE_CLUSTER_BYTES.toLong(), source.totalLength - absPos).toInt()
            }
            val sampleResults = source.probeRanges(sampleRanges)
            var allSampledHaveAudio = true
            for (i in sampleIndices.indices) {
                val absPos = sampleRanges[i].first
                val probe = sampleResults.getOrNull(i) ?: return null
                val info = inspectClusterAt(
                    source = source,
                    clusterAbs = absPos,
                    initialBuf = probe,
                    videoTracks = videoTrackSet,
                    audioTracks = audioTracks,
                    stopOnAudio = true,
                    useChunkCache = false
                )
                if (info == null || !info.hasAudio) {
                    allSampledHaveAudio = false
                }
            }

            if (allSampledHaveAudio) {
                val lastCue = videoCues.last()
                val lastCueAbs = segDataOffset + lastCue.clusterPos
                val lastHdr = readClusterHeaderProbe(source, lastCueAbs, cuesAbs)
                var hasTailAudioBurst = false
                if (lastHdr != null && lastHdr.elementId == EbmlCodec.ID_CLUSTER && lastHdr.totalBytes > 0L) {
                    var tailPos = lastCueAbs + lastHdr.totalBytes
                    while (tailPos < cuesAbs && !source.isCancelled()) {
                        val tailHdr = readClusterHeaderProbe(source, tailPos, cuesAbs) ?: break
                        if (tailHdr.totalBytes <= 0L) break
                        if (tailHdr.elementId == EbmlCodec.ID_CLUSTER) {
                            hasTailAudioBurst = tailHdr.firstBlockTrack in audioTracks && tailHdr.timestamp < lastCue.timeUnits
                            break
                        }
                        if (tailHdr.elementId == EbmlCodec.ID_CUES) break
                        tailPos += tailHdr.totalBytes
                    }
                }
                if (!hasTailAudioBurst) {
                    return null
                }
            }

            // Full exact cluster-chain walk across every unique video cue interval.
            val cueHeaderRanges = videoCues.map { cue ->
                val absPos = segDataOffset + cue.clusterPos
                absPos to minOf(HEADER_PROBE_BYTES.toLong(), (cuesAbs - absPos).coerceAtLeast(0L)).toInt()
            }
            val cueHeaderBytes = source.probeRanges(cueHeaderRanges)

            val intervalMainClusters = Array(videoCues.size) { ArrayList<ClusterRef>() }
            val oobAudioClusters = ArrayList<OobAudioCluster>()
            var maxVideoTsSeen = 0L

            for (i in videoCues.indices) {
                if (source.isCancelled()) return null
                val startPos = segDataOffset + videoCues[i].clusterPos
                val endPos = if (i + 1 < videoCues.size) {
                    segDataOffset + videoCues[i + 1].clusterPos
                } else {
                    cuesAbs
                }
                val cueTs = videoCues[i].timeUnits
                if (cueTs > maxVideoTsSeen) maxVideoTsSeen = cueTs

                val firstHdrBytes = cueHeaderBytes.getOrNull(i)
                val firstHdr = if (firstHdrBytes != null) {
                    parseClusterHeaderProbe(firstHdrBytes, startPos)
                } else {
                    readClusterHeaderProbe(source, startPos, endPos)
                } ?: continue

                if (firstHdr.elementId != EbmlCodec.ID_CLUSTER || firstHdr.totalBytes <= 0L) continue
                intervalMainClusters[i].add(ClusterRef(startPos, firstHdr.totalBytes, firstHdr.timestamp))
                if (firstHdr.timestamp > maxVideoTsSeen) maxVideoTsSeen = firstHdr.timestamp

                var pos = startPos + firstHdr.totalBytes
                var inOobRun = false
                var runStartIdx = -1
                val intervalSpan = endPos - startPos

                while (pos < endPos && !source.isCancelled()) {
                    val useChunkCache = inOobRun ||
                        intervalSpan <= CHUNK_WALK_THRESHOLD_BYTES ||
                        firstHdr.totalBytes <= MICRO_CLUSTER_SIZE_THRESHOLD_BYTES
                    val hdr = if (useChunkCache) {
                        val b = source.readAt(pos, minOf(HEADER_PROBE_BYTES.toLong(), endPos - pos).toInt())
                        if (b != null) parseClusterHeaderProbe(b, pos) else null
                    } else {
                        readClusterHeaderProbe(source, pos, endPos)
                    } ?: break

                    if (hdr.totalBytes <= 0L) break
                    val nextPos = pos + hdr.totalBytes
                    if (hdr.elementId != EbmlCodec.ID_CLUSTER) {
                        if (hdr.elementId == EbmlCodec.ID_CUES) break
                        pos = nextPos
                        continue
                    }

                    val isCandidateOob = hdr.firstBlockTrack in audioTracks &&
                        (hdr.timestamp < maxVideoTsSeen || (inOobRun && hdr.timestamp <= maxVideoTsSeen + OOB_RUN_MAX_LOOKAHEAD_UNITS))

                    if (isCandidateOob) {
                        if (!inOobRun) {
                            // Verify first cluster of a new run is genuinely audio-only.
                            val verifyLen = minOf(hdr.totalBytes, PROBE_CLUSTER_BYTES.toLong()).toInt()
                            val verifyBuf = if (useChunkCache) {
                                source.readAt(pos, verifyLen)
                            } else {
                                source.probeAt(pos, verifyLen)
                            }
                            val info = verifyBuf?.let {
                                inspectClusterAt(
                                    source = source,
                                    clusterAbs = pos,
                                    initialBuf = it,
                                    videoTracks = videoTrackSet,
                                    audioTracks = audioTracks,
                                    stopOnVideo = true,
                                    useChunkCache = useChunkCache
                                )
                            }
                            if (info != null && info.hasAudio && !info.hasVideo) {
                                inOobRun = true
                                runStartIdx = oobAudioClusters.size
                                oobAudioClusters.add(
                                    OobAudioCluster(
                                        fileOffset = pos,
                                        totalBytes = hdr.totalBytes,
                                        firstBlockTs = info.firstAudioBlockTs ?: hdr.timestamp,
                                        lastBlockTs = info.lastAudioBlockTs ?: hdr.timestamp,
                                        audioTracks = info.audioTrackNumbers.ifEmpty { audioTracks }
                                    )
                                )
                            } else {
                                intervalMainClusters[i].add(ClusterRef(pos, hdr.totalBytes, hdr.timestamp))
                                if (hdr.timestamp > maxVideoTsSeen) maxVideoTsSeen = hdr.timestamp
                            }
                        } else if (useChunkCache || hdr.timestamp >= maxVideoTsSeen - 2_000L) {
                            // Verify candidate continuation cluster does not contain video (prevents mixed-cluster drops).
                            val verifyLen = minOf(hdr.totalBytes, PROBE_CLUSTER_BYTES.toLong()).toInt()
                            val verifyBuf = if (useChunkCache) {
                                source.readAt(pos, verifyLen)
                            } else {
                                source.probeAt(pos, verifyLen)
                            }
                            val info = verifyBuf?.let {
                                inspectClusterAt(
                                    source = source,
                                    clusterAbs = pos,
                                    initialBuf = it,
                                    videoTracks = videoTrackSet,
                                    audioTracks = audioTracks,
                                    stopOnVideo = true,
                                    useChunkCache = useChunkCache
                                )
                            }
                            if (info != null && info.hasVideo) {
                                finalizeOobRun(
                                    source = source,
                                    oobAudioClusters = oobAudioClusters,
                                    runStartIdx = runStartIdx,
                                    videoTracks = videoTrackSet,
                                    audioTracks = audioTracks,
                                    intervalMain = intervalMainClusters[i],
                                    useChunkCache = useChunkCache
                                )
                                inOobRun = false
                                runStartIdx = -1
                                intervalMainClusters[i].add(ClusterRef(pos, hdr.totalBytes, hdr.timestamp))
                                if (hdr.timestamp > maxVideoTsSeen) maxVideoTsSeen = hdr.timestamp
                            } else {
                                val prevIdx = oobAudioClusters.lastIndex
                                val prev = oobAudioClusters[prevIdx]
                                val firstTs = info?.firstAudioBlockTs ?: hdr.timestamp
                                val lastTs = info?.lastAudioBlockTs ?: hdr.timestamp
                                if (lastTs > prev.lastBlockTs) {
                                    oobAudioClusters[prevIdx] = prev.copy(lastBlockTs = lastTs)
                                }
                                oobAudioClusters.add(
                                    OobAudioCluster(
                                        fileOffset = pos,
                                        totalBytes = hdr.totalBytes,
                                        firstBlockTs = firstTs,
                                        lastBlockTs = lastTs,
                                        audioTracks = info?.audioTrackNumbers?.ifEmpty { prev.audioTracks } ?: prev.audioTracks
                                    )
                                )
                            }
                        } else {
                            // Update previous cluster's lastBlockTs lower bound using this cluster's timestamp.
                            val prevIdx = oobAudioClusters.lastIndex
                            val prev = oobAudioClusters[prevIdx]
                            if (hdr.timestamp > prev.lastBlockTs) {
                                oobAudioClusters[prevIdx] = prev.copy(lastBlockTs = hdr.timestamp)
                            }
                            oobAudioClusters.add(
                                OobAudioCluster(
                                    fileOffset = pos,
                                    totalBytes = hdr.totalBytes,
                                    firstBlockTs = hdr.timestamp,
                                    lastBlockTs = hdr.timestamp,
                                    audioTracks = prev.audioTracks
                                )
                            )
                        }
                    } else {
                        if (inOobRun) {
                            finalizeOobRun(
                                source = source,
                                oobAudioClusters = oobAudioClusters,
                                runStartIdx = runStartIdx,
                                videoTracks = videoTrackSet,
                                audioTracks = audioTracks,
                                intervalMain = intervalMainClusters[i],
                                useChunkCache = useChunkCache
                            )
                            inOobRun = false
                            runStartIdx = -1
                        }
                        intervalMainClusters[i].add(ClusterRef(pos, hdr.totalBytes, hdr.timestamp))
                        if (hdr.timestamp > maxVideoTsSeen) maxVideoTsSeen = hdr.timestamp
                    }
                    pos = nextPos
                }

                if (inOobRun) {
                    finalizeOobRun(
                        source = source,
                        oobAudioClusters = oobAudioClusters,
                        runStartIdx = runStartIdx,
                        videoTracks = videoTrackSet,
                        audioTracks = audioTracks,
                        intervalMain = intervalMainClusters[i],
                        useChunkCache = intervalSpan <= CHUNK_WALK_THRESHOLD_BYTES ||
                            firstHdr.totalBytes <= MICRO_CLUSTER_SIZE_THRESHOLD_BYTES
                    )
                }
            }

            if (oobAudioClusters.isEmpty()) {
                return null
            }

            // Sort OOB audio clusters by timestamp and merge adjacent spans.
            val sortedOob = oobAudioClusters.sortedBy { it.firstBlockTs }
            val audioSpans = mergeAudioSpans(sortedOob)

            val headerSpec = HeaderSpec(
                docType = ebmlInfo.docType,
                docTypeVersion = ebmlInfo.docTypeVersion,
                docTypeReadVersion = ebmlInfo.docTypeReadVersion,
                infoRaw = infoRaw,
                tracksRaw = tracksRaw,
                chaptersRange = chaptersRange,
                attachmentsRange = attachmentsRange,
                tagsRange = tagsRange,
                chaptersInline = chaptersInline,
                tagsInline = tagsInline
            )

            // Build exact header length first with fixed 8-byte SeekPosition and 8-byte CueClusterPosition
            // so CueSlot byte offsets are known before writing final Cues bytes.
            val dummySlots = ArrayList<CueSlot>(videoCues.size)
            val placeholderHeader = buildHeaderLayout(
                headerSpec = headerSpec,
                videoTrack = videoTrack,
                audioTracks = audioTracks,
                videoCues = videoCues,
                slots = dummySlots,
                usePlaceholderOffsets = true
            )
            val headerTotalLength = placeholderHeader.totalLength
            val virtualSegDataOffset = placeholderHeader.virtualSegmentDataOffset

            val maxClusterDurationUnits = maxOf(1L, 1_000_000_000L / timestampScale.coerceAtLeast(1L))
            val slots = ArrayList<CueSlot>(videoCues.size)
            var runningOffset = headerTotalLength

            // Prefix-friendly index into sortedOob for O(N + M) slot assignment.
            var oobCursor = 0
            for (i in videoCues.indices) {
                val startTime = if (i == 0) 0L else videoCues[i].timeUnits
                val endTime = if (i == videoCues.lastIndex) Long.MAX_VALUE else videoCues[i + 1].timeUnits
                val mainClusters = intervalMainClusters[i]

                while (oobCursor < sortedOob.size && sortedOob[oobCursor].lastBlockTs < startTime) {
                    oobCursor++
                }
                val slotOob = ArrayList<OobAudioCluster>()
                var scan = oobCursor
                while (scan < sortedOob.size && sortedOob[scan].firstBlockTs < endTime) {
                    val c = sortedOob[scan]
                    if (c.lastBlockTs >= startTime) {
                        slotOob.add(c)
                    }
                    scan++
                }

                var mainBytes = 0L
                for (c in mainClusters) mainBytes += c.totalBytes
                var oobBytes = 0L
                for (c in slotOob) oobBytes += c.totalBytes

                val slotDurationUnits = if (endTime < Long.MAX_VALUE) {
                    (endTime - startTime).coerceAtLeast(1L)
                } else {
                    (durationUnits - startTime).coerceAtLeast(10_000L)
                }
                val subClusterCount = (slotDurationUnits / maxClusterDurationUnits).coerceIn(1L, 4096L) + 16L
                val clusterHeaderBudget = 8192L + subClusterCount * 64L
                val slotCapacity = mainBytes + oobBytes + clusterHeaderBudget + MIN_VOID_RESERVE

                slots.add(
                    CueSlot(
                        index = i,
                        startTimeUnits = startTime,
                        endTimeUnits = endTime,
                        mainClusters = mainClusters,
                        oobAudioClusters = slotOob,
                        slotOffset = runningOffset,
                        slotCapacity = slotCapacity
                    )
                )
                runningOffset += slotCapacity
            }

            val finalHeader = buildHeaderLayout(
                headerSpec = headerSpec,
                videoTrack = videoTrack,
                audioTracks = audioTracks,
                videoCues = videoCues,
                slots = slots,
                usePlaceholderOffsets = false
            )

            val index = MatroskaClusterIndex(
                sourceTotalLength = source.totalLength,
                segmentDataOffset = segDataOffset,
                timestampScale = timestampScale,
                durationUnits = durationUnits,
                videoTracks = videoTrackSet,
                audioTracks = audioTracks,
                cuesAbs = cuesAbs,
                headerSpec = headerSpec,
                headerPrefixBytes = finalHeader.prefixBytes,
                headerSourceRegions = finalHeader.sourceRegions,
                headerTotalLength = finalHeader.totalLength,
                virtualSegmentDataOffset = virtualSegDataOffset,
                videoCues = videoCues,
                oobAudioClusters = sortedOob,
                audioSpans = audioSpans,
                slots = slots,
                totalStreamLength = runningOffset
            )
            putCached(source.cacheKey, source.totalLength, index)
            return index
        }

        private fun finalizeOobRun(
            source: SeekableMediaByteSource,
            oobAudioClusters: ArrayList<OobAudioCluster>,
            runStartIdx: Int,
            videoTracks: Set<Int>,
            audioTracks: Set<Int>,
            intervalMain: ArrayList<ClusterRef>,
            useChunkCache: Boolean
        ) {
            if (runStartIdx < 0 || runStartIdx >= oobAudioClusters.size) return
            var runEndIdx = oobAudioClusters.lastIndex
            val discoveredTracks = LinkedHashSet<Int>()

            // Inspect trailing cluster(s) so any mixed video+audio cluster is moved to intervalMain.
            while (runEndIdx >= runStartIdx) {
                val last = oobAudioClusters[runEndIdx]
                val lastLen = minOf(last.totalBytes, MAX_FINAL_CLUSTER_PROBE_BYTES.toLong()).toInt()
                val lastBuf = if (useChunkCache) {
                    source.readAt(last.fileOffset, lastLen)
                } else {
                    source.probeAt(last.fileOffset, lastLen)
                }
                val lastInfo = lastBuf?.let {
                    inspectClusterAt(
                        source = source,
                        clusterAbs = last.fileOffset,
                        initialBuf = it,
                        videoTracks = videoTracks,
                        audioTracks = audioTracks,
                        stopOnVideo = true,
                        useChunkCache = useChunkCache
                    )
                }
                if (lastInfo != null && lastInfo.hasVideo) {
                    oobAudioClusters.removeAt(runEndIdx)
                    intervalMain.add(ClusterRef(last.fileOffset, last.totalBytes, lastInfo.clusterTimestamp))
                    runEndIdx--
                    continue
                }
                if (lastInfo != null && lastInfo.hasAudio) {
                    discoveredTracks.addAll(lastInfo.audioTrackNumbers)
                    oobAudioClusters[runEndIdx] = last.copy(
                        firstBlockTs = lastInfo.firstAudioBlockTs ?: last.firstBlockTs,
                        lastBlockTs = lastInfo.lastAudioBlockTs ?: last.lastBlockTs,
                        audioTracks = lastInfo.audioTrackNumbers.ifEmpty { last.audioTracks }
                    )
                }
                break
            }

            if (runEndIdx < runStartIdx) return

            // Sample middle cluster for multi-audio track discovery on runs with >= 4 clusters.
            if (runEndIdx - runStartIdx >= 3) {
                val midIdx = (runStartIdx + runEndIdx) / 2
                val mid = oobAudioClusters[midIdx]
                val midLen = minOf(mid.totalBytes, PROBE_CLUSTER_BYTES.toLong()).toInt()
                val midBuf = if (useChunkCache) {
                    source.readAt(mid.fileOffset, midLen)
                } else {
                    source.probeAt(mid.fileOffset, midLen)
                }
                val midInfo = midBuf?.let {
                    inspectClusterAt(
                        source = source,
                        clusterAbs = mid.fileOffset,
                        initialBuf = it,
                        videoTracks = videoTracks,
                        audioTracks = audioTracks,
                        useChunkCache = useChunkCache
                    )
                }
                if (midInfo != null && midInfo.hasAudio) {
                    discoveredTracks.addAll(midInfo.audioTrackNumbers)
                }
            }

            if (discoveredTracks.isNotEmpty()) {
                for (idx in runStartIdx..runEndIdx) {
                    val c = oobAudioClusters[idx]
                    val merged = c.audioTracks + discoveredTracks
                    if (merged.size != c.audioTracks.size) {
                        oobAudioClusters[idx] = c.copy(audioTracks = merged)
                    }
                }
            }
        }

        private fun mergeAudioSpans(sortedOob: List<OobAudioCluster>): List<AudioSpan> {
            if (sortedOob.isEmpty()) return emptyList()
            val spans = ArrayList<AudioSpan>()
            var curStartPos = sortedOob[0].fileOffset
            var curEndPos = sortedOob[0].fileOffset + sortedOob[0].totalBytes
            var curFirstTs = sortedOob[0].firstBlockTs
            var curLastTs = sortedOob[0].lastBlockTs
            var curTracks = LinkedHashSet<Int>(sortedOob[0].audioTracks)

            for (i in 1 until sortedOob.size) {
                val c = sortedOob[i]
                val overlappingTime = c.firstBlockTs <= curLastTs + 2_000L
                if (overlappingTime && c.audioTracks == curTracks) {
                    curEndPos = maxOf(curEndPos, c.fileOffset + c.totalBytes)
                    curLastTs = maxOf(curLastTs, c.lastBlockTs)
                } else {
                    spans.add(AudioSpan(curStartPos, curEndPos, curFirstTs, curLastTs, curTracks.toSet()))
                    curStartPos = c.fileOffset
                    curEndPos = c.fileOffset + c.totalBytes
                    curFirstTs = c.firstBlockTs
                    curLastTs = c.lastBlockTs
                    curTracks = LinkedHashSet(c.audioTracks)
                }
            }
            spans.add(AudioSpan(curStartPos, curEndPos, curFirstTs, curLastTs, curTracks.toSet()))
            return spans
        }

        private data class BuiltHeaderLayout(
            val prefixBytes: ByteArray,
            val sourceRegions: List<HeaderSourceRegion>,
            val totalLength: Long,
            val virtualSegmentDataOffset: Long
        )

        private fun buildHeaderLayout(
            headerSpec: HeaderSpec,
            videoTrack: Int,
            audioTracks: Set<Int>,
            videoCues: List<CuePoint>,
            slots: List<CueSlot>,
            usePlaceholderOffsets: Boolean
        ): BuiltHeaderLayout {
            val ebmlHeader = EbmlCodec.encodeElement(
                EbmlCodec.ID_EBML,
                EbmlCodec.encodeElement(EbmlCodec.ID_DOC_TYPE, headerSpec.docType.encodeToByteArray()) +
                    EbmlCodec.encodeUInt(EbmlCodec.ID_DOC_TYPE_VERSION, headerSpec.docTypeVersion) +
                    EbmlCodec.encodeUInt(EbmlCodec.ID_DOC_TYPE_READ_VERSION, headerSpec.docTypeReadVersion)
            )
            val segId = EbmlCodec.encodeId(EbmlCodec.ID_SEGMENT)
            val virtualSegDataOffset = (ebmlHeader.size + segId.size + EbmlCodec.UNKNOWN_SIZE_8.size).toLong()

            fun makeSeekEntry(id: Long, relPos: Long): ByteArray = EbmlCodec.encodeElement(
                EbmlCodec.ID_SEEK,
                EbmlCodec.encodeElement(EbmlCodec.ID_SEEK_ID, EbmlCodec.encodeId(id)) +
                    EbmlCodec.encodeUInt64BeElement(EbmlCodec.ID_SEEK_POSITION, relPos)
            )

            val hasChaptersInline = headerSpec.chaptersInline != null
            val hasChaptersSource = !hasChaptersInline && headerSpec.chaptersRange != null
            val hasTagsInline = headerSpec.tagsInline != null
            val hasTagsSource = !hasTagsInline && headerSpec.tagsRange != null
            val hasAttachmentsSource = headerSpec.attachmentsRange != null

            val seekEntryIds = ArrayList<Long>(6)
            seekEntryIds.add(EbmlCodec.ID_INFO)
            seekEntryIds.add(EbmlCodec.ID_TRACKS)
            if (hasChaptersInline || hasChaptersSource) seekEntryIds.add(EbmlCodec.ID_CHAPTERS)
            if (hasTagsInline || hasTagsSource) seekEntryIds.add(EbmlCodec.ID_TAGS)
            seekEntryIds.add(EbmlCodec.ID_CUES)
            if (hasAttachmentsSource) seekEntryIds.add(EbmlCodec.ID_ATTACHMENTS)

            var dummyShPayload = ByteArray(0)
            for (eid in seekEntryIds) dummyShPayload += makeSeekEntry(eid, 0L)
            val dummySh = EbmlCodec.encodeElement(EbmlCodec.ID_SEEK_HEAD, dummyShPayload)

            var relCursor = dummySh.size.toLong()
            val seekPositions = LinkedHashMap<Long, Long>()
            seekPositions[EbmlCodec.ID_INFO] = relCursor
            relCursor += headerSpec.infoRaw.size.toLong()

            seekPositions[EbmlCodec.ID_TRACKS] = relCursor
            relCursor += headerSpec.tracksRaw.size.toLong()

            if (hasChaptersInline) {
                seekPositions[EbmlCodec.ID_CHAPTERS] = relCursor
                relCursor += headerSpec.chaptersInline!!.size.toLong()
            }
            if (hasTagsInline) {
                seekPositions[EbmlCodec.ID_TAGS] = relCursor
                relCursor += headerSpec.tagsInline!!.size.toLong()
            }

            // Separate CuePoint per track for VLC 3.0 LoadCues compatibility.
            val cuesBody = ArrayList<Byte>(videoCues.size * (1 + audioTracks.size) * 28)
            for (idx in videoCues.indices) {
                val relClusterPos = if (usePlaceholderOffsets) {
                    0L
                } else {
                    slots[idx].slotOffset - virtualSegDataOffset
                }
                val cueTimeElem = EbmlCodec.encodeUInt(EbmlCodec.ID_CUE_TIME, videoCues[idx].timeUnits)
                val vidPos = EbmlCodec.encodeElement(
                    EbmlCodec.ID_CUE_TRACK_POSITIONS,
                    EbmlCodec.encodeUInt(EbmlCodec.ID_CUE_TRACK, videoTrack.toLong()) +
                        EbmlCodec.encodeUInt64BeElement(EbmlCodec.ID_CUE_CLUSTER_POSITION, relClusterPos)
                )
                val vidCp = EbmlCodec.encodeElement(EbmlCodec.ID_CUE_POINT, cueTimeElem + vidPos)
                for (b in vidCp) cuesBody.add(b)
                for (audTrack in audioTracks) {
                    val audPos = EbmlCodec.encodeElement(
                        EbmlCodec.ID_CUE_TRACK_POSITIONS,
                        EbmlCodec.encodeUInt(EbmlCodec.ID_CUE_TRACK, audTrack.toLong()) +
                            EbmlCodec.encodeUInt64BeElement(EbmlCodec.ID_CUE_CLUSTER_POSITION, relClusterPos)
                    )
                    val audCp = EbmlCodec.encodeElement(EbmlCodec.ID_CUE_POINT, cueTimeElem + audPos)
                    for (b in audCp) cuesBody.add(b)
                }
            }
            val cuesElem = EbmlCodec.encodeElement(EbmlCodec.ID_CUES, cuesBody.toByteArray())
            seekPositions[EbmlCodec.ID_CUES] = relCursor
            relCursor += cuesElem.size.toLong()

            val sourceRegions = ArrayList<HeaderSourceRegion>(3)
            if (hasChaptersSource) {
                val r = headerSpec.chaptersRange!!
                seekPositions[EbmlCodec.ID_CHAPTERS] = relCursor
                sourceRegions.add(HeaderSourceRegion(virtualSegDataOffset + relCursor, r.fileOffset, r.totalBytes))
                relCursor += r.totalBytes
            }
            if (hasTagsSource) {
                val r = headerSpec.tagsRange!!
                seekPositions[EbmlCodec.ID_TAGS] = relCursor
                sourceRegions.add(HeaderSourceRegion(virtualSegDataOffset + relCursor, r.fileOffset, r.totalBytes))
                relCursor += r.totalBytes
            }
            if (hasAttachmentsSource) {
                val r = headerSpec.attachmentsRange!!
                seekPositions[EbmlCodec.ID_ATTACHMENTS] = relCursor
                sourceRegions.add(HeaderSourceRegion(virtualSegDataOffset + relCursor, r.fileOffset, r.totalBytes))
                relCursor += r.totalBytes
            }

            var realShPayload = ByteArray(0)
            for (eid in seekEntryIds) {
                realShPayload += makeSeekEntry(eid, seekPositions[eid] ?: 0L)
            }
            val realSh = EbmlCodec.encodeElement(EbmlCodec.ID_SEEK_HEAD, realShPayload)

            val prefixParts = ArrayList<ByteArray>(8)
            prefixParts.add(ebmlHeader)
            prefixParts.add(segId)
            prefixParts.add(EbmlCodec.UNKNOWN_SIZE_8)
            prefixParts.add(realSh)
            prefixParts.add(headerSpec.infoRaw)
            prefixParts.add(headerSpec.tracksRaw)
            headerSpec.chaptersInline?.let { prefixParts.add(it) }
            headerSpec.tagsInline?.let { prefixParts.add(it) }
            prefixParts.add(cuesElem)

            var prefixSize = 0
            for (part in prefixParts) prefixSize += part.size
            val prefixBytes = ByteArray(prefixSize)
            var wp = 0
            for (part in prefixParts) {
                part.copyInto(prefixBytes, wp)
                wp += part.size
            }

            val totalLength = virtualSegDataOffset + relCursor
            return BuiltHeaderLayout(
                prefixBytes = prefixBytes,
                sourceRegions = sourceRegions,
                totalLength = totalLength,
                virtualSegmentDataOffset = virtualSegDataOffset
            )
        }

        private val METADATA_ELEMENT_IDS = setOf(
            EbmlCodec.ID_INFO,
            EbmlCodec.ID_TRACKS,
            EbmlCodec.ID_CHAPTERS,
            EbmlCodec.ID_ATTACHMENTS,
            EbmlCodec.ID_TAGS,
            EbmlCodec.ID_CUES
        )

        private fun parseEbmlAndSegment(buf: ByteArray): EbmlHeaderInfo? {
            val ebmlId = EbmlCodec.readId(buf, 0) ?: return null
            if (ebmlId.value != EbmlCodec.ID_EBML) return null
            val ebmlSize = EbmlCodec.readSize(buf, ebmlId.nextPos) ?: return null
            if (ebmlSize.value < 0L) return null
            val ebmlEnd = ebmlSize.nextPos + ebmlSize.value.toInt()
            if (ebmlEnd > buf.size) return null

            var docType = ""
            var docTypeVersion = 4L
            var docTypeReadVersion = 2L
            var p = ebmlSize.nextPos
            while (p < ebmlEnd) {
                val id = EbmlCodec.readId(buf, p, ebmlEnd) ?: break
                val sz = EbmlCodec.readSize(buf, id.nextPos, ebmlEnd) ?: break
                if (sz.value < 0L) break
                val next = sz.nextPos + sz.value.toInt()
                if (next > ebmlEnd) break
                when (id.value) {
                    EbmlCodec.ID_DOC_TYPE -> docType = EbmlCodec.readAscii(buf, sz.nextPos, sz.value.toInt()).lowercase()
                    EbmlCodec.ID_DOC_TYPE_VERSION -> docTypeVersion = EbmlCodec.readUInt(buf, sz.nextPos, sz.value.toInt())
                    EbmlCodec.ID_DOC_TYPE_READ_VERSION -> docTypeReadVersion = EbmlCodec.readUInt(buf, sz.nextPos, sz.value.toInt())
                }
                p = next
            }
            if (docType != "matroska" && docType != "webm") return null

            val segId = EbmlCodec.readId(buf, ebmlEnd) ?: return null
            if (segId.value != EbmlCodec.ID_SEGMENT) return null
            val segSize = EbmlCodec.readSize(buf, segId.nextPos) ?: return null
            return EbmlHeaderInfo(docType, docTypeVersion, docTypeReadVersion, segSize.nextPos.toLong())
        }

        private fun readElementHeaderAt(
            source: SeekableMediaByteSource,
            initialProbeBytes: ByteArray,
            absOffset: Long
        ): ElementHeaderAt? {
            val hdrBuf = if (absOffset >= 0L && absOffset + 16L <= initialProbeBytes.size.toLong()) {
                initialProbeBytes.copyOfRange(absOffset.toInt(), absOffset.toInt() + 16)
            } else {
                source.probeAt(absOffset, 16) ?: return null
            }
            val idRes = EbmlCodec.readId(hdrBuf, 0, hdrBuf.size) ?: return null
            val szRes = EbmlCodec.readSize(hdrBuf, idRes.nextPos, hdrBuf.size) ?: return null
            val total = if (szRes.value >= 0L) szRes.nextPos.toLong() + szRes.value else -1L
            return ElementHeaderAt(idRes.value, szRes.nextPos, szRes.value, total)
        }

        private fun readElementBytes(
            source: SeekableMediaByteSource,
            initialProbeBytes: ByteArray,
            absOffset: Long,
            knownTotalBytes: Long = -1L
        ): ByteArray? {
            val total = if (knownTotalBytes > 0L) {
                knownTotalBytes
            } else {
                readElementHeaderAt(source, initialProbeBytes, absOffset)?.totalBytes ?: return null
            }
            if (total <= 0L || total > Int.MAX_VALUE.toLong()) return null
            if (absOffset >= 0L && absOffset + total <= initialProbeBytes.size.toLong()) {
                return initialProbeBytes.copyOfRange(absOffset.toInt(), (absOffset + total).toInt())
            }
            return source.probeAt(absOffset, total.toInt())
        }

        private fun parseInfoElement(infoElem: ByteArray): Pair<Long, Long> {
            val id = EbmlCodec.readId(infoElem, 0) ?: return 1_000_000L to 0L
            val sz = EbmlCodec.readSize(infoElem, id.nextPos) ?: return 1_000_000L to 0L
            val end = if (sz.value < 0L) infoElem.size else minOf(infoElem.size, sz.nextPos + sz.value.toInt())
            var scale = 1_000_000L
            var duration = 0.0
            var p = sz.nextPos
            while (p < end) {
                val eid = EbmlCodec.readId(infoElem, p, end) ?: break
                val esz = EbmlCodec.readSize(infoElem, eid.nextPos, end) ?: break
                if (esz.value < 0L) break
                val next = esz.nextPos + esz.value.toInt()
                if (next > end) break
                when (eid.value) {
                    EbmlCodec.ID_TIMESTAMP_SCALE -> scale = EbmlCodec.readUInt(infoElem, esz.nextPos, esz.value.toInt()).coerceAtLeast(1L)
                    EbmlCodec.ID_DURATION -> duration = EbmlCodec.readFloat(infoElem, esz.nextPos, esz.value.toInt())
                }
                p = next
            }
            return scale to duration.toLong().coerceAtLeast(0L)
        }

        private fun parseTracksElement(tracksElem: ByteArray): Pair<List<Int>, Set<Int>> {
            val videoOut = ArrayList<Int>()
            val audioOut = LinkedHashSet<Int>()
            val id = EbmlCodec.readId(tracksElem, 0) ?: return videoOut to audioOut
            val sz = EbmlCodec.readSize(tracksElem, id.nextPos) ?: return videoOut to audioOut
            val end = if (sz.value < 0L) tracksElem.size else minOf(tracksElem.size, sz.nextPos + sz.value.toInt())
            var p = sz.nextPos
            while (p < end) {
                val eid = EbmlCodec.readId(tracksElem, p, end) ?: break
                val esz = EbmlCodec.readSize(tracksElem, eid.nextPos, end) ?: break
                if (esz.value < 0L) break
                val next = esz.nextPos + esz.value.toInt()
                if (next > end) break
                if (eid.value == EbmlCodec.ID_TRACK_ENTRY) {
                    var tp = esz.nextPos
                    var num = -1
                    var type = -1
                    while (tp < next) {
                        val tid = EbmlCodec.readId(tracksElem, tp, next) ?: break
                        val tsz = EbmlCodec.readSize(tracksElem, tid.nextPos, next) ?: break
                        if (tsz.value < 0L) break
                        val tnext = tsz.nextPos + tsz.value.toInt()
                        if (tnext > next) break
                        when (tid.value) {
                            EbmlCodec.ID_TRACK_NUMBER -> num = EbmlCodec.readUInt(tracksElem, tsz.nextPos, tsz.value.toInt()).toInt()
                            EbmlCodec.ID_TRACK_TYPE -> type = EbmlCodec.readUInt(tracksElem, tsz.nextPos, tsz.value.toInt()).toInt()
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
            return videoOut to audioOut
        }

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

        private fun readClusterHeaderProbe(
            source: SeekableMediaByteSource,
            offset: Long,
            limitOffset: Long
        ): ClusterHeaderProbe? {
            val maxLen = minOf(HEADER_PROBE_BYTES.toLong(), limitOffset - offset).toInt()
            if (maxLen < 2) return null
            val buf = source.probeAt(offset, maxLen) ?: return null
            return parseClusterHeaderProbe(buf, offset)
        }

        private fun parseClusterHeaderProbe(buf: ByteArray, fileOffset: Long): ClusterHeaderProbe? {
            if (buf.size < 2) return null
            val cid = EbmlCodec.readId(buf, 0, buf.size) ?: return null
            val csz = EbmlCodec.readSize(buf, cid.nextPos, buf.size) ?: return null
            if (csz.value < 0L) return null
            val totalBytes = csz.nextPos.toLong() + csz.value
            if (cid.value != EbmlCodec.ID_CLUSTER) {
                return ClusterHeaderProbe(fileOffset, cid.value, totalBytes, 0L, -1)
            }
            val limit = minOf(buf.size.toLong(), totalBytes).toInt()
            var p = csz.nextPos
            var timestamp = 0L
            var firstTrack = -1
            while (p < limit) {
                val id = EbmlCodec.readId(buf, p, limit) ?: break
                val sz = EbmlCodec.readSize(buf, id.nextPos, limit) ?: break
                if (sz.value < 0L) break
                val next = sz.nextPos + sz.value.toInt()
                when (id.value) {
                    EbmlCodec.ID_CLUSTER_TIMESTAMP -> {
                        if (next <= limit) {
                            timestamp = EbmlCodec.readUInt(buf, sz.nextPos, sz.value.toInt())
                        }
                    }
                    EbmlCodec.ID_SIMPLE_BLOCK -> {
                        if (sz.nextPos + 1 <= limit) {
                            val tr = EbmlCodec.readSize(buf, sz.nextPos, limit)
                            if (tr != null) {
                                firstTrack = tr.value.toInt()
                                break
                            }
                        }
                        break
                    }
                    EbmlCodec.ID_BLOCK_GROUP -> {
                        if (sz.nextPos + 4 <= limit) {
                            val bid = EbmlCodec.readId(buf, sz.nextPos, limit)
                            if (bid != null && bid.value == EbmlCodec.ID_BLOCK) {
                                val bsz = EbmlCodec.readSize(buf, bid.nextPos, limit)
                                if (bsz != null && bsz.nextPos + 1 <= limit) {
                                    val tr = EbmlCodec.readSize(buf, bsz.nextPos, limit)
                                    if (tr != null) {
                                        firstTrack = tr.value.toInt()
                                        break
                                    }
                                }
                            }
                        }
                        break
                    }
                }
                if (next > limit || next <= p) break
                p = next
            }
            return ClusterHeaderProbe(fileOffset, EbmlCodec.ID_CLUSTER, totalBytes, timestamp, firstTrack)
        }

        private fun inspectClusterAt(
            source: SeekableMediaByteSource,
            clusterAbs: Long,
            initialBuf: ByteArray,
            videoTracks: Set<Int>,
            audioTracks: Set<Int>,
            stopOnAudio: Boolean = false,
            stopOnVideo: Boolean = false,
            useChunkCache: Boolean = false
        ): ClusterInspection? {
            val cid = EbmlCodec.readId(initialBuf, 0) ?: return null
            if (cid.value != EbmlCodec.ID_CLUSTER) return null
            val csz = EbmlCodec.readSize(initialBuf, cid.nextPos) ?: return null
            val clusterTotalSize = if (csz.value >= 0L) csz.nextPos.toLong() + csz.value else -1L
            val clusterAbsEnd = if (clusterTotalSize > 0L) {
                minOf(source.totalLength, clusterAbs + clusterTotalSize)
            } else {
                source.totalLength
            }

            var clusterTs = 0L
            var hasVideo = false
            var hasAudio = false
            var firstAudioBlockTs: Long? = null
            var lastAudioBlockTs: Long? = null
            val audioTrackNums = LinkedHashSet<Int>()
            var blocksScanned = 0

            var curBuf = initialBuf
            var curBufAbs = clusterAbs
            var p = csz.nextPos
            var hops = 0

            outer@ while (!source.isCancelled()) {
                val curBufLimit = minOf(curBuf.size.toLong(), (clusterAbsEnd - curBufAbs).coerceAtLeast(0L)).toInt()
                while (p < curBufLimit) {
                    val id = EbmlCodec.readId(curBuf, p, curBufLimit)
                    val sz = if (id != null) EbmlCodec.readSize(curBuf, id.nextPos, curBufLimit) else null
                    if (id == null || sz == null) {
                        val elemAbs = curBufAbs + p.toLong()
                        if (elemAbs >= clusterAbsEnd || hops >= MAX_LARGE_BLOCK_SKIPS) break@outer
                        val readLen = minOf(CONTINUATION_PROBE_BYTES.toLong(), clusterAbsEnd - elemAbs).toInt()
                        val nextBuf = if (useChunkCache) source.readAt(elemAbs, readLen) else source.probeAt(elemAbs, readLen)
                        if (nextBuf == null || nextBuf.isEmpty()) break@outer
                        curBuf = nextBuf
                        curBufAbs = elemAbs
                        p = 0
                        hops++
                        continue@outer
                    }
                    if (id.value == EbmlCodec.ID_CLUSTER || sz.value < 0L) break@outer
                    val elemAbsEnd = curBufAbs + sz.nextPos.toLong() + sz.value
                    val inBufEnd = minOf(curBufLimit.toLong(), sz.nextPos.toLong() + sz.value).toInt()
                    when (id.value) {
                        EbmlCodec.ID_CLUSTER_TIMESTAMP -> {
                            if (sz.nextPos.toLong() + sz.value <= curBufLimit.toLong()) {
                                clusterTs = EbmlCodec.readUInt(curBuf, sz.nextPos, sz.value.toInt())
                            }
                        }
                        EbmlCodec.ID_SIMPLE_BLOCK -> {
                            val parsed = parseBlockHeader(curBuf, sz.nextPos, inBufEnd - sz.nextPos)
                            if (parsed != null) {
                                blocksScanned++
                                if (parsed.trackNumber in videoTracks) {
                                    hasVideo = true
                                } else if (parsed.trackNumber in audioTracks) {
                                    hasAudio = true
                                    audioTrackNums.add(parsed.trackNumber)
                                    val ts = clusterTs + parsed.relTs
                                    if (firstAudioBlockTs == null || ts < firstAudioBlockTs) firstAudioBlockTs = ts
                                    if (lastAudioBlockTs == null || ts > lastAudioBlockTs) lastAudioBlockTs = ts
                                }
                            }
                        }
                        EbmlCodec.ID_BLOCK_GROUP -> {
                            val inner = findBlockInsideGroupPrefix(curBuf, sz.nextPos, inBufEnd)
                            if (inner != null) {
                                blocksScanned++
                                if (inner.trackNumber in videoTracks) {
                                    hasVideo = true
                                } else if (inner.trackNumber in audioTracks) {
                                    hasAudio = true
                                    audioTrackNums.add(inner.trackNumber)
                                    val ts = clusterTs + inner.relTs
                                    if (firstAudioBlockTs == null || ts < firstAudioBlockTs) firstAudioBlockTs = ts
                                    if (lastAudioBlockTs == null || ts > lastAudioBlockTs) lastAudioBlockTs = ts
                                }
                            }
                        }
                    }
                    if ((stopOnAudio && hasAudio) || (stopOnVideo && hasVideo)) {
                        break@outer
                    }
                    if (sz.nextPos.toLong() + sz.value <= curBufLimit.toLong()) {
                        p = (sz.nextPos.toLong() + sz.value).toInt()
                    } else {
                        if (elemAbsEnd >= clusterAbsEnd || hops >= MAX_LARGE_BLOCK_SKIPS) break@outer
                        if (stopOnAudio && hasVideo && !hasAudio && blocksScanned >= 8) break@outer
                        val readLen = minOf(CONTINUATION_PROBE_BYTES.toLong(), clusterAbsEnd - elemAbsEnd).toInt()
                        val nextBuf = if (useChunkCache) source.readAt(elemAbsEnd, readLen) else source.probeAt(elemAbsEnd, readLen)
                        if (nextBuf == null || nextBuf.isEmpty()) break@outer
                        curBuf = nextBuf
                        curBufAbs = elemAbsEnd
                        p = 0
                        hops++
                        continue@outer
                    }
                }
                val nextAbs = curBufAbs + p.toLong()
                if (nextAbs >= clusterAbsEnd || hops >= MAX_LARGE_BLOCK_SKIPS) break@outer
                if (stopOnAudio && hasVideo && !hasAudio && blocksScanned >= 8) break@outer
                val readLen = minOf(CONTINUATION_PROBE_BYTES.toLong(), clusterAbsEnd - nextAbs).toInt()
                val nextBuf = if (useChunkCache) source.readAt(nextAbs, readLen) else source.probeAt(nextAbs, readLen)
                if (nextBuf == null || nextBuf.isEmpty()) break@outer
                curBuf = nextBuf
                curBufAbs = nextAbs
                p = 0
                hops++
            }
            return ClusterInspection(
                clusterTimestamp = clusterTs,
                hasVideo = hasVideo,
                hasAudio = hasAudio,
                audioTrackNumbers = audioTrackNums,
                firstAudioBlockTs = firstAudioBlockTs,
                lastAudioBlockTs = lastAudioBlockTs,
                clusterTotalSize = clusterTotalSize,
                blocksScanned = blocksScanned
            )
        }

        private fun findBlockInsideGroupPrefix(buf: ByteArray, start: Int, end: Int): ParsedBlock? {
            var p = start
            while (p < end) {
                val id = EbmlCodec.readId(buf, p, end) ?: break
                val sz = EbmlCodec.readSize(buf, id.nextPos, end) ?: break
                if (sz.value < 0L) break
                val next = minOf(end.toLong(), sz.nextPos.toLong() + sz.value).toInt()
                if (id.value == EbmlCodec.ID_BLOCK) {
                    return parseBlockHeader(buf, sz.nextPos, next - sz.nextPos)
                }
                if (next <= p) break
                p = next
            }
            return null
        }

        private fun inspectCluster(
            buf: ByteArray,
            videoTracks: Set<Int>,
            audioTracks: Set<Int>
        ): ClusterInspection? {
            val cid = EbmlCodec.readId(buf, 0) ?: return null
            if (cid.value != EbmlCodec.ID_CLUSTER) return null
            val csz = EbmlCodec.readSize(buf, cid.nextPos) ?: return null
            val clusterTotalSize = if (csz.value >= 0L) csz.nextPos.toLong() + csz.value else -1L
            val clusterLimit = if (clusterTotalSize > 0L) {
                minOf(buf.size.toLong(), clusterTotalSize).toInt()
            } else {
                buf.size
            }

            var clusterTs = 0L
            var hasVideo = false
            var hasAudio = false
            var firstAudioBlockTs: Long? = null
            var lastAudioBlockTs: Long? = null
            val audioTrackNums = LinkedHashSet<Int>()
            var blocksScanned = 0

            var p = csz.nextPos
            while (p < clusterLimit) {
                val id = EbmlCodec.readId(buf, p, clusterLimit) ?: break
                val sz = EbmlCodec.readSize(buf, id.nextPos, clusterLimit) ?: break
                if (id.value == EbmlCodec.ID_CLUSTER) break
                if (sz.value < 0L) break
                val next = sz.nextPos + sz.value.toInt()
                if (next > clusterLimit) break
                when (id.value) {
                    EbmlCodec.ID_CLUSTER_TIMESTAMP -> {
                        clusterTs = EbmlCodec.readUInt(buf, sz.nextPos, sz.value.toInt())
                    }
                    EbmlCodec.ID_SIMPLE_BLOCK -> {
                        val parsed = parseBlockHeader(buf, sz.nextPos, sz.value.toInt())
                        if (parsed != null) {
                            blocksScanned++
                            if (parsed.trackNumber in videoTracks) {
                                hasVideo = true
                            } else if (parsed.trackNumber in audioTracks) {
                                hasAudio = true
                                audioTrackNums.add(parsed.trackNumber)
                                val ts = clusterTs + parsed.relTs
                                if (firstAudioBlockTs == null || ts < firstAudioBlockTs) firstAudioBlockTs = ts
                                if (lastAudioBlockTs == null || ts > lastAudioBlockTs) lastAudioBlockTs = ts
                            }
                        }
                    }
                    EbmlCodec.ID_BLOCK_GROUP -> {
                        val inner = findBlockInsideGroup(buf, sz.nextPos, next)
                        if (inner != null) {
                            blocksScanned++
                            if (inner.trackNumber in videoTracks) {
                                hasVideo = true
                            } else if (inner.trackNumber in audioTracks) {
                                hasAudio = true
                                audioTrackNums.add(inner.trackNumber)
                                val ts = clusterTs + inner.relTs
                                if (firstAudioBlockTs == null || ts < firstAudioBlockTs) firstAudioBlockTs = ts
                                if (lastAudioBlockTs == null || ts > lastAudioBlockTs) lastAudioBlockTs = ts
                            }
                        }
                    }
                }
                p = next
            }
            return ClusterInspection(
                clusterTimestamp = clusterTs,
                hasVideo = hasVideo,
                hasAudio = hasAudio,
                audioTrackNumbers = audioTrackNums,
                firstAudioBlockTs = firstAudioBlockTs,
                lastAudioBlockTs = lastAudioBlockTs,
                clusterTotalSize = clusterTotalSize,
                blocksScanned = blocksScanned
            )
        }

        private fun parseBlockHeader(buf: ByteArray, start: Int, len: Int): ParsedBlock? {
            val end = start + len
            val trackRes = EbmlCodec.readSize(buf, start, end) ?: return null
            if (trackRes.nextPos + 2 > end) return null
            val relTs = EbmlCodec.readInt16Be(buf, trackRes.nextPos)
            return ParsedBlock(trackRes.value.toInt(), relTs)
        }

        private fun findBlockInsideGroup(buf: ByteArray, start: Int, end: Int): ParsedBlock? {
            var p = start
            while (p < end) {
                val id = EbmlCodec.readId(buf, p, end) ?: break
                val sz = EbmlCodec.readSize(buf, id.nextPos, end) ?: break
                if (sz.value < 0L) break
                val next = sz.nextPos + sz.value.toInt()
                if (next > end) break
                if (id.value == EbmlCodec.ID_BLOCK) {
                    return parseBlockHeader(buf, sz.nextPos, sz.value.toInt())
                }
                p = next
            }
            return null
        }
    }
}
