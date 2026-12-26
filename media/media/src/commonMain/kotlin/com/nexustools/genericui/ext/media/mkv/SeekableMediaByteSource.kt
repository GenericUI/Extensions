package com.nexustools.genericui.ext.media.mkv

/**
 * Random-access byte source abstraction used by [MatroskaInterleavingAdapter] so the same
 * virtual Matroska interleaver works identically across native desktop HTTP Range sources,
 * local POSIX files, and JVM/Swing `vlcj` callback media.
 */
interface SeekableMediaByteSource {
    /** Total byte length of the underlying media file/stream. */
    val totalLength: Long

    /**
     * Optional cache key (e.g. URL/path + totalLength + ETag/Last-Modified) enabling
     * [MatroskaClusterIndex] reuse across reopens and reconnects.
     */
    val cacheKey: String?
        get() = null

    /**
     * Reads up to [maxBytes] starting at [offset]. May use an aligned chunk cache.
     * Returns `null` on I/O error or cancellation; returns a shorter (or empty) array on EOF.
     */
    fun readAt(offset: Long, maxBytes: Int): ByteArray?

    /**
     * Lightweight probe read that defaults to [readAt]. Implementations may bypass large chunk
     * caches for tiny probe reads (e.g. during open-time Cues scanning or binary search).
     */
    fun probeAt(offset: Long, maxBytes: Int): ByteArray? = readAt(offset, maxBytes)

    /**
     * Batch probe for multiple `(offset, maxBytes)` ranges. HTTP sources may execute these
     * concurrently with bounded parallelism over keep-alive connections.
     */
    fun probeRanges(ranges: List<Pair<Long, Int>>): List<ByteArray?> =
        ranges.map { (offset, maxBytes) -> probeAt(offset, maxBytes) }

    /** Returns `true` when the caller has closed, disposed, or cancelled this source. */
    fun isCancelled(): Boolean = false
}
