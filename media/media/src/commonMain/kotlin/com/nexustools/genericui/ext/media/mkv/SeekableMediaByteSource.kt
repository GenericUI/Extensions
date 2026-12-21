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
     * Reads up to [maxBytes] starting at [offset]. May use an aligned chunk cache.
     * Returns `null` on I/O error or cancellation; returns a shorter (or empty) array on EOF.
     */
    fun readAt(offset: Long, maxBytes: Int): ByteArray?

    /**
     * Lightweight probe read that defaults to [readAt]. Implementations may bypass large chunk
     * caches for tiny probe reads (e.g. during open-time Cues scanning or binary search).
     */
    fun probeAt(offset: Long, maxBytes: Int): ByteArray? = readAt(offset, maxBytes)

    /** Returns `true` when the caller has closed, disposed, or cancelled this source. */
    fun isCancelled(): Boolean = false
}
